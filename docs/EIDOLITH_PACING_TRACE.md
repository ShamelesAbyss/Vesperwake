# EIDOLITH matched pacing trace

The comparator rejects synchronized Strata correctness transactions as
performance evidence. A debug-only Kotlin recorder and native readback-free
submission smoke exercise pieces of the pipeline separately. They do not
yet supply a matched Android trace. The checked-in timings are synthetic,
not benchmark results.

```sh
node --test tests/eidolith_pacing_compare.test.mjs
node tools/eidolith_pacing_compare.mjs capture.json > summary.json
```

Requires Node.js 20 or later; no runtime dependencies. Input is a UTF-8 JSON
regular file up to 16 MiB. The command exits nonzero for an invalid capture.

## Recording protocol

- Run the **same precomputed route** against reference A and candidate B from
  one build, without image readback, screenshots, or `TextureView.getBitmap`.
  If needed, verify pixel correctness in a separate run.
- Alternate adjacent pairs in **AB, BA** order on the same device with one
  monotonic clock. Use repeated balanced ABBA blocks for evidence; do not
  conclude anything causal from one pair. Digest exact route coordinates and
  fixture/material data; use the same render target dimensions, refresh,
  driver and surface in all four runs. Keep equivalent capture instrumentation.
- Begin each run at its declared monotonic time. Use the same relative
  scheduled time for each slot, including warmup and missing frames. Timestamp
  the actual stages separately. Keep poor or missing frames in the trace; do
  not insert the last good frame, reconstruct an event from another clock, or
  silently drop inconvenient samples.
- Record as close to the events as possible and account for instrumentation
  overhead. Hold device/thermal policy constant and verify thermal conditions
  before and after runs. Replace a block if the capture environment changes;
  do not edit metadata to make incompatible runs pass.
- `texture_observed` is the Android consumer notification, not frame scanout.
  `display_presented` exists only when an unambiguous matching Android
  FrameTimeline actual present timestamp has been normalized to the same
  Android elapsed-realtime clock. If translation or unique matching is
  uncertain, report null; do not derive it from a callback.
- This compares diagnostic workload variants on the recorded environment.
  An emulator result is not physical Fold performance or proof of gameplay
  frame pacing. Capture metadata and the no-readback assertion are producer
  declarations; the comparison tool does not independently attest them.

## Schema: eidolith-pacing-1

All timestamp fields (including intervals) are **decimal strings of integer
nanoseconds**, not floating-point JSON numbers. Null means no observed event.

Top-level fields:

| Key | Meaning |
|---|---|
| `schema` | `eidolith-pacing-1` |
| `clock` | `android-elapsed-realtime-ns` |
| `reference`, `candidate` | Distinct labels for A and B |
| `warmup`, `samples` | Warmup slots (1–600), measured slots (5–3000); count set before capture |
| `budget_ns` | Planned completion budget from slot schedule, e.g. `"16666667"` for 60 Hz |
| `runs` | 4–20 runs, in complete ABBA blocks and strictly chronological |

Run fields: `variant`, `begin_ns`, `end_ns`, `context`, `mode`
(`steady-state`), `readback` (false), and `frames`. Runs must not overlap and
each is bounded to ten minutes. The frame array must contain exactly
`warmup + samples` slots. The context is the same in every run:

- `build_sha256`, `route_sha256`, `material_sha256`: exact lowercase SHA-256.
- `device_profile`, `driver`, `surface`, `thermal_status`: short labels.
- `width`, `height`: render target size in pixels; `refresh_millihz`: requested
  or fixed effective display refresh (e.g. 60000).
- `presentation_source`: `none` or `android-frame-timeline`.

Each frame has consecutive zero-based `id` and planned `scheduled_ns`. Every
other timestamp is nullable:

| Timestamp | Capture point |
|---|---|
| `start_ns` | Worker begins the frame |
| `prepared_ns` | CPU frame data ready |
| `submitted_ns` | Submission starts; stamp before enqueueing work |
| `gpu_fence_ns` | Host observes the matching GPU completion fence |
| `consumer_ns` | Matching frame appears in Android consumer notification |
| `present_ns` | Matching OS-reported actual FrameTimeline presentation |

Timestamps are ordered within the CPU chain and each later event must not
precede submission; no relative ordering is assumed between fence, consumer,
and system presentation observations.

## Interpreting the summary

Each pair reports nearest-rank p50/p95/p99 in milliseconds and missing
counts, with warmup excluded. Candidate-minus-reference deltas compare the
same slot with evidence on both sides and show how many slots were excluded.
Compare missing counts alongside the deltas to notice selection bias.
`budget_misses_observed` is a threshold count for measured texture/display
events only; null means not applicable or no timestamp evidence. It does
not establish total missed display frames. Small sample counts make tail
percentiles descriptive only; preserve raw traces and investigate outliers.
