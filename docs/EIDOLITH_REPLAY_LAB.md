# EIDOLITH Replay Lab

This headless qualification drives the production Rust `FrameBuilder`, `Visibility`, chunk planner and render-cache generation API, then sends the same generated EDL1 snapshots through the production Rust C ABI from a C++17 consumer. The C++ side also executes the existing `eidolith::chunk_copy::plan` interface. Terrain is a deterministic synthetic fixture; expected material IDs are calculated by a separate scalar oracle in Rust and independently again in C++ from the raw tile/ore packet.

It does not replace or emulate gameplay, invoke Android/JNI, modify the save format, or render screenshots. It is a CPU replay of the real frame/chunk interfaces, not a Vulkan draw or Fold FPS qualification.

## Scenario and checks

`engine/eidolith/fixtures/replay-lab-v1.txt` pins seed `0x0e1d0117` and the action order. The 12 frames enter cold, pan through signed 32-tile chunk boundaries, mine world tile `(30, 12)`, place Moss at `(33, 12)`, observe concealed Lumen at `(40, 9)`, reveal it, resize compact → unfolded → compact, revisit edited chunks, and finish with a dense 128×128 unaligned scene. The fixture generator is test-only input construction; the engine receives ordinary EDL1 snapshots.

The runner compares every dense material and draw-batch index against the independent oracle and reports the first mismatch with frame, world coordinate, 32-tile chunk and expected/actual material. Hidden Lumen must resolve to Stone and contribute no emissive material until the ore flag is set; the reveal must then resolve as Natural Lumen. For each view, engine visibility spans and drawable/emissive counts are compared to the independent material grid. Complete 32×32 expected chunk fingerprints are checked against the actual generation-aware cache after admissions and revisits. Each edit advances the fixture generation, invalidates all resident chunks, rejects an old admission, and rebuilds current visible payload summaries.

A deterministic negative regression injects the exact stale condition by deliberately skipping invalidation after revealing `(40, 9)`: the first divergence must be `world=(40, 9)`, `chunk=(1, 0)`, expected `NaturalLumen`, stale `Stone`. It then uses the real cache API to invalidate and reload the corrected chunk. The replay currently finds no engine defect; the stale path is test-injected, not a production failure.

## Run

From the repository root:

```sh
bash tools/run_eidolith_replay_lab.sh
bash tools/run_eidolith_replay_lab.sh --warm-reps 128 --soak-rounds 4
```

The default route is short and the longer soak is opt-in. `--soak-rounds` is capped at 64, and each round replays the same bounded 12-frame route with a fresh frame builder and cache. The tool builds offline with the repository's locked Rust dependencies, writes EDL1 packets into a temporary directory, and removes them on exit. The native-frame CI job runs the short route with `--soak-rounds 0`; no long soak is run in CI.

## Measured host baseline

Captured in the Manus Linux sandbox on AArch64 (`Linux 6.18.38+`, `rustc 1.97.1`, `g++ 13.3.0`), with the release build, 128 warm repetitions, and four bounded soak rounds. The wide frame independently contained 11,163 non-air material cells out of 16,384. Timings are local host measurements, not portable budgets:

| CPU host metric | Result |
|---|---:|
| First cold 36×24 `FrameBuilder::prepare_packet` | 9.896 µs |
| Cold allocator events / requested bytes / retained delta | 2 / 1,866 B / 1,866 B |
| Warm preparation, 128 samples: mean / p50 / p95 | 5.745 / 5.580 / 6.014 µs |
| Warm allocator events / requested bytes | 0 / 0 B |
| `FrameBuilder` retained high-water delta through 128×128 | 38,710 B |
| 12-frame route elapsed, including checks and warm samples | 1.446 ms |
| Four bounded Rust replay rounds | 2.680 ms |
| C++ ABI verification | 12 frames; 490 actual chunk-copy plans passed |

The allocator wrapper counts requested `System` allocation sizes and live bytes in the isolated single-thread replay process; it does not include allocator-internal metadata or claim Android/device memory. The retained high-water value is the process allocator live-byte delta after the engine builder grows through the route, with fixture/oracle storage constructed before that measurement.

## Backend labels and limits

- **CPU host:** the metrics above are CPU-side Rust frame preparation/cache checks and C++ ABI/chunk-copy planning. The sandbox exposed no `/dev/dri` render device.
- **Software Vulkan:** this sandbox enumerated `llvmpipe` as `PHYSICAL_DEVICE_TYPE_CPU`, but the replay lab does not issue Vulkan draws. The existing engine workflow has a separate Lavapipe readback lane; this sandbox lacked `glslangValidator` and `spirv-val`, so no software-Vulkan replay or timing is claimed here.
- **Real GPU:** none was available or measured. Software Vulkan and CPU host timings must not be relabeled as real-GPU performance.
- **Fold FPS:** not measured; no Android device, Fold, or on-device runtime is involved.

The Rust render cache stores chunk metadata/fingerprints rather than rendered pixels, so the replay proves generation invalidation and current material summaries—not pixel-cache contents or GPU presentation. Pixel and Vulkan correctness remain with the existing reference/readback harnesses.
