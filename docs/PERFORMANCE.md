# Genesis host baseline

This is a **desktop JVM microbenchmark**, not mobile frame timing. Linux 6.18.64 x86_64; the guest reports AMD EPYC 9V74; JDK 21.0.13.1; Kotlin 2.1.21. Core observed at commit `e5d85fd`. Three fresh JVMs with 256 MiB heap, eight warmups and 21 measured batches per fork. All checksums matched.

| Workload | Median of fork p50 | Range of fork p95 |
|---|---:|---:|
| 256 distinct 48×28 views | 7.314 ms | 7.689–16.174 ms |
| 256 repeat visits | 4.402 ms | 4.839–6.341 ms |
| 256 repeat visits with 30 terrain edits | 4.807 ms | 5.172–5.346 ms |
| 32 bounded cave light fields | 2.194 ms | 2.327–2.746 ms |

Reproduce with the pinned toolchain and `gradle :core:benchmarkSandbox` in three fresh executions. Compare identical seeds, exact checksums and workload sizes. Record JDK, compiler, CPU and workload rather than extrapolating to display FPS.

No GPU, sustained Pixel 10 Pro Fold, render thread or JNI throughput measurements are represented here.
