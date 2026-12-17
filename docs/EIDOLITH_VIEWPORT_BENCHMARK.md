# EIDOLITH native viewport lab benchmark

From the repository root on Linux with Cargo, Rust and a C++17 compiler:

```sh
tools/benchmark_eidolith_viewport.sh --self-test
for run in 1 2 3; do tools/benchmark_eidolith_viewport.sh | tee "viewport-$run.txt"; done
```

All code builds locally with Cargo's offline locked release build. The script does
not access ADB, Android, the network, production signatures, or saved worlds.
The benchmark links the same Rust static FFI library used at the native viewport
boundary and calls its public `eidolith_frame_v1` function on valid EDL1 data.
It times validation, material conversion, batch construction, serialization and
copy-out. It does not time caller-side packet construction, JNI, Android view
logic, scheduling, resource upload, GPU execution, display presentation, saves,
or playback/audio. This is an engine-component diagnostic, not a Vesperwake game
benchmark and not a comparator against Android Canvas or v0.0.2.

### Workloads and sampling

| Case | Inputs |
|---|---|
| Fixed surface | One 48×28 near-surface tile window with air, moss, earth and lumen. |
| Panning surface | Sixteen sequential overlapping 48×28 positions, each shifted one tile along a deterministic surface. Packet origins start negative. |
| Dense maximum | One fully populated 128×128 viewport at the FFI protocol's input/output size limits. |

Every case prints dimensions, number of viewport positions in the predetermined rotation,
byte sizes and deterministic input fingerprint. Workload packets and output buffers
are allocated before timing. The FFI output is checked after **every** sample for
the expected length and stable content fingerprint; nonmatching output fails the
run. These are repeatability checks, not a substitute for the ABI golden tests.

- **Thread-cold** is the first native call on each of 128 fresh threads in a running
  process. It captures first thread-local setup, not process startup or guaranteed
  cold CPU caches. Thread creation, teardown, and output verification are untimed.
- **Warmed** uses one dedicated thread per workload with 256 untimed calls and
  1,024 timed calls. The same caller buffer is reused; this represents steady
  buffer reuse, not a warmed whole game.

Reported percentiles use nearest-rank p50/p95/p99 in microseconds; for p99,
128 samples give only two observations at or above that rank, so treat tail results
cautiously. Repeat runs on the same host/toolchain, retain all observations and
report variability. Shared-host contention, core migration, power settings,
and clock frequency can materially affect timings. No fixed threshold decides
whether to ship. Timing differences do not establish preserved game feel or
device improvement. Use the separate Fold capture protocol and paired play
checks for those questions.
