# AION landscapes · measurement notes

This is the renderer on `astra/apotheosis-vista32`. The APK on the Twinroot release page predates these changes. All numbers below are host results. No Fold thermal, power, battery, GPU throughput or game frame rate is inferred.

## Repeat the scene

Open **Pause → Graphics & performance**. Use a power mode and a scenery preset, then change **Vista detail** to set a custom ceiling. Overdrive needs both the Overdrive power mode and the Overdrive vista choice. In the Field report look for the most recent successfully presented scenery counts. Defaults restore the current display profile. Compact and unfolded preferences inherit the original keys until written. A window with a shortest edge of at least 600 dp uses the wide profile.

The same seed, camera and time show what additional records buy. Each image is a four-region offscreen Vulkan readback with production shaders on SwiftShader. Seed 138, horizontal camera 121, tick 145, daylight 0.65, rain 0.1. Each panel shows the top 336 rows of a 640 × 580 background. A sheet is one instanced draw. These fixtures exclude the expedition, actors and controls. They cannot establish Android gameplay performance.

| Per landscape | Surface | Caverns | Peak emitted | Host CPU µs, p50 / p95 / p99 / worst |
| --- | --- | --- | ---: | --- |
| Original 800 | Same Low geometry | Same Low geometry | 799 | 24.7 / 66.2 / 74.0 / 232.3 |
| Low 800 | [Surface](vista/surface-800.png) | [Caves](vista/cavern-800.png) | 799 | 24.0 / 58.0 / 70.9 / 1558.5 |
| Medium 1,600 | [Surface](vista/surface-1600.png) | [Caves](vista/cavern-1600.png) | 1,241 | 33.7 / 70.3 / 75.5 / 197.0 |
| High 2,048 | [Surface](vista/surface-2048.png) | [Caves](vista/cavern-2048.png) | 1,614 | 45.2 / 83.7 / 88.4 / 468.3 |
| Intense 4,096 | [Surface](vista/surface-4096.png) | [Caves](vista/cavern-4096.png) | 2,000 | 56.7 / 98.4 / 116.1 / 1800.5 |
| Overdrive 8,192 | [Surface](vista/surface-8192.png) | [Caves](vista/cavern-8192.png) | 2,398 | 67.6 / 119.4 / 132.4 / 2787.2 |

The 767 peak in the earlier route was not a safety proof. The larger sweep hit 799. The old 292-record cave gate and smaller internal limits suppressed optional geometry before the final count. The instrumented Low run kept the original 235,527 emitted records, digest `a6f5ea01`, across 480 samples. It counted 319,043 attempts, 77,063 offscreen rejects and 6,453 deferred records. No tested tier dropped a record. Medium and above had zero deferrals in this sample. Deferrals count omitted detail in this frame. They do not accumulate in a queue.

The lightweight pass merges compatible adjacent spans on Intense and Overdrive. Across 480 scenes, Intense emissions fell from 595,717 to 587,065 and Overdrive from 734,243 to 698,077. Ten standard pixel readbacks and 58,060,800 additional A/B pixels agreed. Median batch preparation time per landscape in 31 interleaved trials moved from 63.04 to 62.57 µs and 81.46 to 78.72 µs, respectively. This describes those inputs only. Single-frame host outliers include OS scheduling.

## Memory and order

- `eidolith_lumen_vk.cpp` maps two persistent, independently fenced coherent buffers. Each 68-byte instance retains 16 floats and one integer. JNI already rejects more than 4,096 records on either input plane. The old 16,384 background allowance could never be reached. Reusing the surplus offsets most of the new sky capacity.
- One slot reserves one gradient, two records per terrain cell for 128 × 128 cells, 4,096 background and 4,096 foreground entries, 161 tree envelopes of 60, 16 visitors of 224, one 400-record landmark and three 88-record hearths. Two independent vistas reserve 8,192 each, including the legacy deep alternative. This gives 54,869 fixed and 71,253 total instances. No shader binding or instance stride change.
- The full pair needs 9,690,408 bytes before driver alignment, up 339,456 bytes from 68,757 per slot. The reduced pair needs 7,679,784 bytes. If even the second full slot fails under memory pressure, discard both unsubmitted allocations and retry the pair with 800 per vista. Other failures retain the existing Vulkan recovery path. No growth or remapping during a frame. The report reads the actual memory requirements for both slots. Atlas, swapchain, driver and OS memory are additional.
- Kotlin uses 2,048 background and 4,096 foreground input entries. The extra arrays cost 243,712 payload bytes per Field. A 1,024-entry critical reserve matches the native foreground filter. Decoration leaves 1,536 more for encounters. Those leave 448 for equipment and weather, with the last 32 held for the cursor and placement preview. These are ordered phases within 3,072 ordinary records. Earlier painters cannot consume a later reservation. The Field report separates Kotlin losses from native admission losses.
- The Rust AION adapter consumes each optional cost word once. Missing timers stay unknown. No change to upstream EIDOLITH, saves or gameplay authority. Profile, pressure and presentation ceilings combine by minimum. A new size begins at Low. Allowances decrease immediately on pressure and recover one step per three seconds of sustained headroom. Two consecutive slow windows are needed for additional callback or world-load reductions. An overrun on speculative terrain work can cap extra detail during its existing cooldown. Display callbacks and GPU pass durations are distinct.
- The Field report identifies the current request, the allowance of the last presented frame, attempts, emitted, rejected, deferred and dropped records, combined peaks, instance counts, native preparation and actual draw count. GPU time belongs to a previously completed slot. Timestamp wrap uses valid queue bits. A successful present without a completed query invalidates the old reading.

## Reproduction and limits

1. Build `tests/eidolith_lumen_vista_tiers.cpp` with C++17, optimization and `app/src/main/cpp` on the include path. Run without flags for assertions, then with `--bench`. The CPU values above use MSVC /O2, five timed rounds of 480 shots, 20 scene styles, three display shapes, multiple cameras, zoom and weather. The two highest rows include span coalescing. Lower tiers use the identical geometry path from the first measurement.
2. Build `tests/vulkan_lumen_materials.cpp` against Vulkan and that include path. Run with `--vista-tier 800 surface.ppm`, then with `--vista-tier 800 cavern.ppm --grotto`. Repeat for the four other ceilings. The software Vulkan workflow checks five distinct images in each group.
3. From the repository root run `python tests/host/vista_stress.py caps.cpp` in a scratch checkout. Compile the generated fixture using the same include path. It extracts the production instance builder and saturates both input planes, with two landscape slots, invalid lengths, guard records, a critical tail sentinel, smaller allocations and wraparound timing. The synthetic full-plane CPU results below exclude presentation, simulation, Android UI and GPU wait.

| Limit | Peak instances | Host CPU µs, p50 / p95 / p99 / worst |
| --- | ---: | --- |
| 800 | 37,563 | 658.5 / 779.4 / 854.5 / 962.7 |
| 1,600 | 38,329 | 664.1 / 788.2 / 860.1 / 1078.8 |
| 2,048 | 39,102 | 711.8 / 817.0 / 855.5 / 1381.2 |
| 4,096 | 39,880 | 729.2 / 909.0 / 1199.3 / 2039.9 |
| 8,192 | 40,717 | 760.3 / 949.4 / 1131.8 / 1837.9 |

The 30, 60, 90 and 120 Hz reference intervals are 33.33, 16.67, 11.11 and 8.33 ms. Full Android frame cost is still unknown. Open work includes large settlements and houses under battle effects, every affliction during region crossings, actual device loss and simultaneous display changes. Synthetic fault injection verifies the allocation policy only. The limits on submitted visitors, world page dimensions, sky pair, atlas sizes and critical HUD remain explicit. No MSAA, texture replacement or internal resolution selector was added.
