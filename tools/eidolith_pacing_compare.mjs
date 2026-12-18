// SPDX-License-Identifier: Apache-2.0
import { constants, fstatSync, openSync, readSync, closeSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

const MAX_BYTES = 16 * 1024 * 1024;
const MAX_RUN_NS = 600_000_000_000n;
const TIMESTAMPS = ['start_ns', 'prepared_ns', 'submitted_ns', 'gpu_fence_ns', 'consumer_ns', 'present_ns'];
const STAGES = {
  worker_start: ['scheduled_ns', 'start_ns'],
  prepare: ['start_ns', 'prepared_ns'],
  prepare_to_submit: ['prepared_ns', 'submitted_ns'],
  gpu_fence_observed: ['submitted_ns', 'gpu_fence_ns'],
  texture_observed: ['scheduled_ns', 'consumer_ns'],
  display_presented: ['scheduled_ns', 'present_ns'],
};
const CONTEXT_KEYS = ['build_sha256', 'device_profile', 'driver', 'surface', 'route_sha256',
  'material_sha256', 'presentation_source', 'thermal_status', 'width', 'height', 'refresh_millihz'];

function demand(yes, why) {
  if (!yes) throw new Error(why);
}
function exact(value, keys, where) {
  demand(value && typeof value === 'object' && !Array.isArray(value), where + ' must be an object');
  const actual = Object.keys(value).sort();
  demand(actual.length === keys.length && [...keys].sort().every((k, i) => actual[i] === k),
    where + ' has missing or extra fields');
}
function identifier(value, where) {
  demand(typeof value === 'string' && /^[\w +.:@/()-]{1,96}$/.test(value), where + ' is invalid');
}
function hash(value, where) {
  demand(typeof value === 'string' && /^[0-9a-f]{64}$/.test(value), where + ' must be lowercase SHA-256');
}
function int(value, min, max, where) {
  demand(Number.isInteger(value) && value >= min && value <= max, where + ' is out of range');
}
function ns(value, where) {
  demand(typeof value === 'string' && /^(0|[1-9][0-9]{0,18})$/.test(value), where + ' is not decimal nanoseconds');
  const parsed = BigInt(value);
  demand(parsed <= 9_223_372_036_854_775_807n, where + ' exceeds signed 64-bit');
  return parsed;
}
function context(value, where) {
  exact(value, CONTEXT_KEYS, where);
  for (const k of ['build_sha256', 'route_sha256', 'material_sha256']) hash(value[k], where + '.' + k);
  for (const k of ['device_profile', 'driver', 'surface', 'thermal_status']) identifier(value[k], where + '.' + k);
  demand(['none', 'android-frame-timeline'].includes(value.presentation_source), where + '.presentation_source invalid');
  int(value.width, 1, 8192, where + ".width");
  int(value.height, 1, 8192, where + ".height");
  int(value.refresh_millihz, 1000, 500000, where + ".refresh_millihz");
  return CONTEXT_KEYS.map(k => value[k]).join('\u0000');
}
function nearestRank(values, q) {
  return values[Math.ceil(values.length * q) - 1];
}
function summarize(values) {
  if (!values.length) return { count: 0, p50_ms: null, p95_ms: null, p99_ms: null };
  const sorted = values.toSorted((a, b) => a < b ? -1 : a > b ? 1 : 0);
  const ms = q => Number(nearestRank(sorted, q)) / 1e6;
  return { count: sorted.length, p50_ms: ms(0.5), p95_ms: ms(0.95), p99_ms: ms(0.99) };
}

export function comparePacing(input) {
  exact(input, ['schema', 'clock', 'reference', 'candidate', 'warmup', 'samples', 'budget_ns', 'runs'], 'trace');
  demand(input.schema === 'eidolith-pacing-1', 'unsupported schema');
  demand(input.clock === 'android-elapsed-realtime-ns', 'trace needs one normalized Android monotonic clock');
  identifier(input.reference, 'reference');
  identifier(input.candidate, 'candidate');
  demand(input.reference !== input.candidate, 'variant names must differ');
  int(input.warmup, 1, 600, 'warmup');
  int(input.samples, 5, 3000, 'samples');
  const budget = ns(input.budget_ns, 'budget_ns');
  demand(budget >= 1_000_000n && budget <= 1_000_000_000n, 'budget outside 1..1000 ms');
  demand(Array.isArray(input.runs) && input.runs.length >= 4 &&
    input.runs.length <= 20 && input.runs.length % 4 === 0, 'need balanced AB/BA blocks of four runs');
  let previousEnd = -1n;
  let referenceContext;
  let referenceSchedule;
  const snapshots = input.runs.map((run, index) => {
    const where = 'run ' + index;
    exact(run, ['variant', 'begin_ns', 'end_ns', 'context', 'mode', 'readback', 'frames'], where);
    demand(run.mode === 'steady-state' && run.readback === false, where + ' must be steady-state without readback');
    demand(run.variant === ([0, 3].includes(index % 4) ? input.reference : input.candidate),
      where + ' out of AB/BA order');
    const unchanged = context(run.context, where + '.context');
    referenceContext ??= unchanged;
    demand(referenceContext === unchanged, where + ' has unmatched capture context');
    const begin = ns(run.begin_ns, where + '.begin_ns');
    const end = ns(run.end_ns, where + '.end_ns');
    demand(begin > previousEnd && end > begin && end - begin <= MAX_RUN_NS, where + ' invalid or overlapping run bounds');
    previousEnd = end;
    demand(Array.isArray(run.frames) && run.frames.length === input.warmup + input.samples,
      where + ' missing scheduled frame slots');
    let priorSchedule = -1n;
    const frames = run.frames.map((f, i) => {
      const point = where + ' frame ' + i;
      exact(f, ['id', 'scheduled_ns', ...TIMESTAMPS], point);
      demand(f.id === i, point + ' frame IDs must be consecutive, including lost slots');
      const scheduled = ns(f.scheduled_ns, point + '.scheduled_ns');
      demand(scheduled > priorSchedule && scheduled >= begin && scheduled <= end, point + ' invalid schedule');
      priorSchedule = scheduled;
      const events = { scheduled_ns: scheduled };
      for (const k of TIMESTAMPS) {
        const value = f[k] === null ? null : ns(f[k], point + '.' + k);
        demand(value === null || (scheduled <= value && value <= end), point + ' invalid ' + k);
        events[k] = value;
      }
      for (const [earlier, later] of [['start_ns', 'prepared_ns'], ['prepared_ns', 'submitted_ns'],
        ['submitted_ns', 'gpu_fence_ns'], ['submitted_ns', 'consumer_ns'], ['submitted_ns', 'present_ns']]) {
        demand(events[later] === null || (events[earlier] !== null && events[earlier] <= events[later]),
          point + ' invalid stage order: ' + earlier + ' → ' + later);
      }
      demand(run.context.presentation_source !== 'none' || events.present_ns === null,
        point + ' cannot claim display presentation without a source');
      return { offset: scheduled - begin, events };
    });
    referenceSchedule ??= frames.map(x => x.offset);
    demand(frames.every((f, i) => f.offset === referenceSchedule[i]), where + ' differs from the matched route schedule');
    return frames.slice(input.warmup).map(x => x.events);
  });

  const metrics = (frames) => Object.fromEntries(Object.entries(STAGES).map(([name, [first, last]]) => {
    const recorded = frames.filter(f => f[last] !== null).map(f => f[last] - f[first]);
    const isDeadlineStage = name === 'texture_observed' || name === 'display_presented';
    return [name, { ...summarize(recorded), missing: frames.length - recorded.length,
      budget_misses_observed: isDeadlineStage && recorded.length ? recorded.filter(x => x > budget).length : null }];
  }));
  const pairs = [];
  for (let j = 0; j < snapshots.length; j += 2) {
    const forward = j % 4 === 0;
    const [a, b] = forward ? [snapshots[j], snapshots[j + 1]] : [snapshots[j + 1], snapshots[j]];
    const delta = Object.fromEntries(Object.entries(STAGES).map(([name, [first, last]]) => {
      const matching = a.flatMap((x, i) => x[last] !== null && b[i][last] !== null ?
        [b[i][last] - b[i][first] - (x[last] - x[first])] : []);
      return [name, { ...summarize(matching), unmatched: a.length - matching.length }];
    }));
    pairs.push({ order: forward ? 'AB' : 'BA', a: metrics(a), b: metrics(b), b_minus_a: delta });
  }
  return { schema: 'eidolith-pacing-summary-1', reference: input.reference, candidate: input.candidate,
    budget_ms: Number(budget) / 1e6, measured_slots_per_run: input.samples, pairs,
    note: 'Missing stages are not durations or FPS. Texture consumption is not physical presentation.' };
}
function readBounded(path) {
  // NONBLOCK means a pipe/device cannot stall before the regular-file check.
  const fd = openSync(path, constants.O_RDONLY | constants.O_NONBLOCK);
  try {
    const info = fstatSync(fd);
    demand(info.isFile() && info.size > 0 && info.size <= MAX_BYTES, 'trace must be a nonempty regular file of at most 16 MiB');
    const bytes = Buffer.allocUnsafe(info.size + 1);
    let used = 0;
    while (used < bytes.length) {
      const n = readSync(fd, bytes, used, bytes.length - used, null);
      if (!n) break;
      used += n;
    }
    demand(used === info.size, 'trace changed while being read');
    return JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytes.subarray(0, used)));
  } finally {
    closeSync(fd);
  }
}
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    demand(process.argv.length === 3, 'usage: node tools/eidolith_pacing_compare.mjs trace.json');
    console.log(JSON.stringify(comparePacing(readBounded(process.argv[2])), null, 2));
  } catch (error) {
    console.error('eidolith pacing: ' + error.message);
    process.exitCode = 1;
  }
}
