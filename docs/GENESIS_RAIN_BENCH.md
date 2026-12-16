# Rain index: correctness and CPU cost

The earlier viewport index could mistake air at the camera crop's top edge
for open sky. The new index uses actual terrain above the crop. This measure
isolates the index. It does not include Canvas, the weather renderer, app
frame pacing, speakers, mobile thermals, or graphics hardware.

## Reproduce

With the pinned Gradle 8.11.1, Java 21 and the configured Android SDK:

```sh
gradle --offline --no-build-cache :core:benchmarkRainSky
```

The fixture is 24 deterministic 78×62 viewports from four seeds and six
crop geometries, with 48 top-band queries per viewport. One world has a roof
built with actually mined stock. The benchmark prepares world/raster data and
checks an independent vertical oracle outside timed samples. In each JVM,
warmup and 51 cold-rebuild or 71 cached-query pairs alternate which path runs
first. The reported difference ranks per-pair deltas; it is not the difference
of the two separately ranked p50 values.

## Host evidence

On an x86-64 EPYC 9V74 host using OpenJDK 21.0.13.1 and Kotlin 2.1.21,
three fresh runs agreed on the exact results. The crop-local baseline allowed
17,875 of 116,064 cells as wet; the sky-aware index allowed 17,429 and removed
**446 false positives**, with no false negatives against the oracle in this
fixture. Stable signed checksums: legacy `-1187627989137929988`, sky-aware
`3815235177572001933`.

The three per-fork p50 added times were **54.58, 48.26 and 40.07 µs per entire
24-viewport cold suite**, and **0.351, 0.259 and 0.436 µs per 1,152-query
cached suite**. A later Gradle-wired run matched the checksums and measured
13.96 µs cold and 0.436 µs cached added per suite. Timing varies with JVM/JIT
and host load; the correct result matters more than any individual timing.
The fix has a measured CPU cost in these runs, not a measured speedup.
No figure is a Pixel, Tensor, Android, GPU, or frame-rate result.
