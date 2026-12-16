# Vesperwake lighting: local CPU comparison

Measured on December 16 in an x86-64 Linux workspace reporting AMD EPYC
9V74, with OpenJDK 21.0.13.1 and the pinned Kotlin compiler. The source was
`c4ffb14a0eb12aed00f29429068598af5a5a494d`. Three fresh JVMs for each
benchmark used two reported Java processors and a fixed 256 MiB Java
heap. CPUs were not reserved. These are host workloads with reference
outputs, **not Android frame rates or physical GPU benchmarks**.

## Repeated cave windows

Each observation runs 240 fixed gameplay ticks and samples a 48×28 light
window. The controlled cave fixture shifts between two columns and mines
one ceiling tile. The trace includes 211 repeated cache keys. The
uncached and cached runs matched the light digest and exact final save.
After eight paired warmups, each fork ranks 21 pairs of measurements.

| Fork | Uncached p50 | Cached p50 | Uncached p95 | Cached p95 |
| ---: | ---: | ---: | ---: | ---: |
| 1 | 13.689 ms | 1.770 ms | 15.281 ms | 2.291 ms |
| 2 | 15.128 ms | 2.045 ms | 16.244 ms | 3.865 ms |
| 3 | 13.964 ms | 1.930 ms | 16.651 ms | 2.863 ms |

These are totals for the whole 240-tick comparison, including simulation
and result sampling. Digest: `7461081758328340875`. This fixture deliberately
includes repeated windows; it does not predict the benefit for a constantly
moving camera.

## Moving frontier versus sweep

A timing sample collects light values from 128 moving 48×28 windows, using
the same 16 generated worlds. Every measured frontier/sweep pair matched
the sampled checksum, 3,264. The ordinary correctness suite separately
checks per-cell output. The test uses seven warmups and 25 timed pairs in
alternating order.

| Fork | Sweep p50 | Frontier p50 | Sweep p95 | Frontier p95 |
| ---: | ---: | ---: | ---: | ---: |
| 1 | 9.708 ms | 7.186 ms | 12.270 ms | 11.267 ms |
| 2 | 10.322 ms | 6.978 ms | 44.495 ms | 56.317 ms |
| 3 | 9.542 ms | 7.363 ms | 12.878 ms | 10.812 ms |

Frontier p50 improved in all three forks. Fork 2 had a worse frontier
tail. This test doesn't identify the cause of shared-host timing spikes
and makes no guarantee about a device's worst frame.

## Reproduce

With the repository's pinned Gradle, JDK and configured SDK:

```sh
gradle --offline :core:benchmarkLightWindow :core:benchmarkLightFrontier
```

Run in fresh JVMs for timing comparison. Exact fixture outputs should
match; distribution values depend on host load and JVM behavior.
See [the verification ledger](GENESIS_VERIFICATION_LEDGER.md) for the
separate APK, renderer and device validation boundaries.
