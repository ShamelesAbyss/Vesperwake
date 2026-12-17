# Camp footprint host budget

The two-site Camp forecast performs one existing target ray and one
`campBuildCheck` only while Camp placement is armed. Rendering uses the
result and does not re-query terrain. This experiment measures that narrow
Kotlin change, not the player input pipeline, Canvas, GPU, frame rate,
battery use, or an Android device.

Tested on x86_64 AMD EPYC 9V74 / Temurin OpenJDK 21.0.13.1, with three
fresh JVM processes, a fixed 96 MiB heap, 12 warmed pairs, 25 timed pairs
per process, and alternating order. Every timed pass consists of
46,080 public function calls, with matching target checksums. Each
process audited 1,152 distinct aim/strength cases from nine real worlds
before timing, checking all results against the independent ray and
existing camp placement method. No result mutated world bytes.

| Fresh JVM | Ray only p50 (ns/call) | Ray plus verdict p50 | Ray only p95 | Ray plus verdict p95 |
| --- | ---: | ---: | ---: | ---: |
| 1 | 108.1 | 124.4 | 135.0 | 173.7 |
| 2 | 104.2 | 121.0 | 144.4 | 174.5 |
| 3 | 101.9 | 121.6 | 124.5 | 144.7 |

These are percentiles of whole-pass means, not single-call latency
percentiles. The added correctness check cost roughly 16–20 ns per call
at the median on this mix; it is not an optimization claim. There were
225 no-anchor cases and 927 forecasts: 16 ready, 69 unsupported, 32
out of reach, 10 body overlaps, four excavated, and 796 missing
materials. This distribution is a fixed test mix, not player
statistics or a worst-case bound.

See the [raw paired measurements](evidence/genesis/camp-preview-cost/)
and `tests/host/CampPreviewCost.kt`. Compile that fixture against the
core module with Kotlin 2.1.21 and JVM target 17, then run its main
with `-Xms96m -Xmx96m`. Numerical readiness checks and deterministic
save bytes are the intended reproducible results; timings depend on
hardware and load.
