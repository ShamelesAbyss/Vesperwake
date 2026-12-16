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

## Stationary cave-light reuse

The simulation retains a single viewport light field. Its exact cache key includes the world instance, the terrain generation, the viewport bounds, and the player's integer tile. A real mine, placement, or moss regrowth invalidates the terrain generation; a rejected attempt does not. The generation is transient and adds no save bytes.

Reproduce with `gradle :core:benchmarkLightWindow`. Same host and JDK as above, Kotlin 2.1.21. Each fork compares five warmups and 19 paired batches: 128 identical 48×28 view requests with 50 varying light reads each. The uncached path deliberately recomputes every request to isolate reuse, rather than model the former Android sampling interval. Identical checksums: 1,153. Three fork medians: 8.949, 8.971, and 8.712 ms uncached; 0.0228, 0.0258, and 0.0227 ms cached. This is a stationary synthetic case, not Android FPS or a claim about moving views, the whole game, battery, or Tensor hardware.
