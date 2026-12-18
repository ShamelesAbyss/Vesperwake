// SPDX-License-Identifier: Apache-2.0
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, rmSync, truncateSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import test from 'node:test';
import { comparePacing } from '../tools/eidolith_pacing_compare.mjs';

function fixture() {
  const metadata = { build_sha256: 'a'.repeat(64), device_profile: 'emulator', driver: 'swiftshader',
    surface: 'texture-view', route_sha256: 'b'.repeat(64), material_sha256: 'c'.repeat(64),
    presentation_source: 'none', thermal_status: 'nominal', width: 128, height: 128, refresh_millihz: 60_000 };
  // Absolute times beyond Number.MAX_SAFE_INTEGER prove comparisons retain ns precision.
  const epoch = 90_000_000_000_000_000n;
  return { schema: 'eidolith-pacing-1', clock: 'android-elapsed-realtime-ns',
    reference: 'A', candidate: 'B', warmup: 1, samples: 5, budget_ns: '16666667',
    runs: ['A', 'B', 'B', 'A'].map((variant, index) => {
      const begin = epoch + BigInt(index) * 1_000_000_000n;
      const stamp = BigInt(variant === 'A' ? 10_000_000 : 8_000_000);
      return {
        variant, begin_ns: String(begin), end_ns: String(begin + 900_000_000n), context: { ...metadata },
        mode: 'steady-state', readback: false,
        frames: Array.from({ length: 6 }, (_, id) => {
          const t = begin + BigInt(id) * 20_000_000n;
          return { id, scheduled_ns: String(t), start_ns: String(t + (id ? 100_000n : 30_000_000n)),
            prepared_ns: String(t + (id ? 1_000_000n : 31_000_000n)),
            submitted_ns: String(t + (id ? 2_000_000n : 32_000_000n)),
            gpu_fence_ns: String(t + (id ? 11_000_000n : 39_000_000n)),
            consumer_ns: String(t + (id ? stamp : 38_000_000n)), present_ns: null };
        }),
      };
    }),
  };
}
test('balanced comparisons exclude warmup and do not invent unavailable presentation', () => {
  const result = comparePacing(fixture());
  assert.deepEqual(result.pairs.map(p => p.order), ['AB', 'BA']);
  for (const p of result.pairs) {
    assert.equal(p.a.texture_observed.p50_ms, 10);
    assert.equal(p.b.texture_observed.p99_ms, 8);
    assert.equal(p.b_minus_a.texture_observed.p50_ms, -2);
    assert.equal(p.b_minus_a.texture_observed.count, 5);
    assert.deepEqual(p.a.display_presented, {
      count: 0, p50_ms: null, p95_ms: null, p99_ms: null, missing: 5, budget_misses_observed: null,
    });
  }
});
test('lost samples remain missing and paired comparisons omit the same slot', () => {
  const f = fixture();
  f.runs[0].frames[2].consumer_ns = null;
  const p = comparePacing(f).pairs[0];
  assert.equal(p.a.texture_observed.missing, 1);
  assert.equal(p.b_minus_a.texture_observed.unmatched, 1);
  assert.equal(p.b_minus_a.texture_observed.count, 4);
  assert.equal(p.b_minus_a.texture_observed.p50_ms, -2);
});
test('budget checks count only observed misses independently of missing slots', () => {
  const f = fixture();
  const frame = f.runs[2].frames[3];
  frame.consumer_ns = String(BigInt(frame.scheduled_ns) + 16_666_668n);
  const result = comparePacing(f).pairs[1];
  assert.equal(result.b.texture_observed.budget_misses_observed, 1);
});
test('distinct frame presentation clock evidence, not inferred from texture observations', () => {
  const f = fixture();
  for (const r of f.runs) {
    r.context.presentation_source = 'android-frame-timeline';
    r.frames[2].present_ns = String(BigInt(r.frames[2].scheduled_ns) + 9_000_000n);
  }
  const p = comparePacing(f).pairs[0];
  // Consumer callback and fence observation have no fixed order relative to display presentation.
  assert.equal(p.a.display_presented.p50_ms, 9);
  assert.equal(p.a.display_presented.missing, 4);
});
test('rejects mixed workload metadata, fabricated presentation, and invalid event order', () => {
  for (const [modify, message] of [
    [f => f.runs[0].variant = 'B', /AB\/BA order/],
    [f => f.runs[1].readback = true, /without readback/],
    [f => f.runs[1].context.width = 256, /unmatched capture context/],
    [f => f.runs[1].context.thermal_status = 'hot', /unmatched capture context/],
    [f => f.runs[1].begin_ns = f.runs[0].begin_ns, /overlapping run bounds/],
    [f => f.runs[0].frames[4].id = 3, /frame IDs must be consecutive/],
    [f => f.runs[0].frames.pop(), /missing scheduled frame slots/],
    [f => f.runs[1].frames[1].scheduled_ns = String(BigInt(f.runs[1].frames[1].scheduled_ns) + 1n), /matched route schedule/],
    [f => f.runs[0].frames[2].present_ns = f.runs[0].frames[2].consumer_ns, /cannot claim display presentation/],
    [f => f.runs[0].frames[2].submitted_ns = null, /invalid stage order/],
    [f => f.runs[0].frames[2].start_ns = Number(f.runs[0].frames[2].start_ns), /decimal nanoseconds/],
  ]) {
    const f = fixture();
    modify(f);
    assert.throws(() => comparePacing(f), message);
  }
});
test('CLI reads a real file, rejects too-large inputs and corrupt encoding', () => {
  const dir = mkdtempSync(join(tmpdir(), 'eidolith-pacing-'));
  try {
    const path = join(dir, 'trace.json');
    const call = p => spawnSync(process.execPath, [new URL('../tools/eidolith_pacing_compare.mjs', import.meta.url).pathname, p],
      { encoding: 'utf-8' });
    writeFileSync(path, JSON.stringify(fixture()));
    const good = call(path);
    assert.equal(good.status, 0, good.stderr);
    assert.equal(JSON.parse(good.stdout).pairs.length, 2);
    // A copy of a valid prior callback cannot serve as the next submitted slot.
    const stale = fixture();
    const prior = stale.runs[0].frames[1];
    const next = stale.runs[0].frames[2];
    prior.consumer_ns = String(BigInt(next.submitted_ns) - 1n);
    next.consumer_ns = prior.consumer_ns;
    writeFileSync(path, JSON.stringify(stale));
    const rejected = call(path);
    assert.equal(rejected.status, 1);
    assert.equal(rejected.stdout, '');
    assert.match(rejected.stderr, /run 0 frame 2 invalid stage order: submitted_ns → consumer_ns/);
    truncateSync(path, 16 * 1024 * 1024 + 1);
    assert.match(call(path).stderr, /at most 16 MiB/);
    writeFileSync(path, Buffer.from([0xff, 0xfe]));
    assert.notEqual(call(path).status, 0);
    assert.notEqual(call(dir).status, 0);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});
