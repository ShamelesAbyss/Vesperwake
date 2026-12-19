# EIDOLITH live Expedition producer performance

This change adds a bounded descriptor cache to the canonical live scene producer and opts the actual WorldLane publication into reuse only for unchanged immutable frame snapshots. On the same Seed 8 route, the latest host run measured canonical scene preparation 28.4% faster at p50 and 41.2% faster at p95. End-to-end source publish/take improved modestly; allocations did not fall.

## Candidate and change scope

The work is based on the Expedition candidate branch `astra/ews-expedition`, pinned at `ffe2c6c7327e0494b5674b2172db30c418369905` (PR [#149](https://github.com/ShamelesAbyss/Vesperwake/pull/149)). The isolated work branch is `manus/eidolith-expedition-liveperf`. This PR must target `astra/ews-expedition` and remains dependent on PR #149.

`PrismaChunkDescriptorCache` retains 32 exact 8×8 descriptors. For ordinary callers, it compares a byte-exact 12×12 input signature containing effective material and light visibility. A changed input triggers recomputation only within the two-cell dependency radius; cold entries and evictions use the unchanged full descriptor builder. No hash-based equality is used.

The live `MainActivity` producer opts into reference reuse only for its immutable `Frame.cells`, ore-appearance array, and visibility mask. The token also requires the same request and raster geometry. The public publisher defaults this option off, so callers that mutate arrays in place retain exact content validation. The EWS1 packet, Expedition companion, observed-target checks, save path, renderer policy, and one-slot latest-frame transport are unchanged.

## Same-route host measurements

Both runs replayed the same 27 Seed 8 scene publications. The route includes the surface seam mine/restore, compact-to-zoomed viewport change, movement and jump, shaft mining, cave traversal, Lumen placement, equipment, and concealed-ore masking. The primary view is 192×128 at pitch 8. The route's single zoom view is 160×112 at pitch 10.

The profile repeats each fixed scene publication 20 times for timing samples. It records 522 simulation ticks, 27 raster/chunk lookups, 10,800 canonical scene builds, and 540 source publish/take samples. The per-thread allocation reading is recorded for each source publication.

| Stage | Samples | Before p50 / p95 | After p50 / p95 | Result |
|---|---:|---:|---:|---|
| Simulation tick | 522 | 1,682 / 15,976 ns | 1,699 / 13,982 ns | p50 +1.0%; p95 −12.5% |
| Raster/chunk lookup | 27 | 377,613 / 793,955 ns | 398,077 / 995,607 ns | Not improved; p50 +5.4%, p95 +25.4% |
| Canonical scene preparation | 10,800 | 19,668 / 81,150 ns | 14,080 / 47,697 ns | p50 −28.4%; p95 −41.2% |
| Live source publish + take | 540 | 48,271 / 216,996 ns | 46,335 / 193,791 ns | p50 −4.0%; p95 −10.7% |
| Source-thread allocation | 540 | p50 12,736 B / p95 12,792 B | p50 12,736 B / p95 12,808 B | No allocation reduction; p95 +16 B |

Raster lookup is measured separately from canonical scene preparation. The Android frame producer already reuses its raster for an unchanged world terrain epoch and viewport; the profiling helper deliberately times the underlying route raster extraction each scene. This PR does not alter that upstream extraction. The latest raster lookup sample was slower at both percentiles, and this change does not claim to improve it. The measurable improvement is in descriptor preparation on the live publisher path; end-to-end publish/take improved 4.0% at p50 and 10.7% at p95. Host scheduling adds noise to individual measurements.

The C++ Expedition adapter processed the same 13,500 frame preparations. Its p50/p95 changed from 6,539/7,065 ns to 6,490/6,991 ns. All 27 native rows and all 27 CPU-reference RGBA outputs were byte-identical to the before-run.

The host Vulkan check ran 540 exact route frames on llvmpipe. Submit-to-fence median/p95 changed from 737,273/805,336 ns to 734,672/843,728 ns. The median was 0.4% lower while p95 was 4.8% higher in this run. This is a software-renderer host result, not Android timing or Fold FPS. The descriptor optimization does not change the Vulkan consumer.

## Correctness and regression coverage

`:core:checkExpeditionLivePath` runs the real Seed 8 world. It compares every cached descriptor with `PrismaAtlas.chunkDescriptor` through movement and repeated seam mining/placing. It proves both chunks at the x=0 seam change, the next verified frame shows the edit, inventory changes exactly once, and a duplicate placement is rejected. It also checks a 128-publication slow-consumer run and rejects a pending frame after request/world/viewport rebinding.

The test separately verifies the trusted identity fast path and confirms that default content-verified callers detect in-place cell mutations. The 27-frame profile substitutes Stone for every concealed Lumen cell and requires the complete EWS1 packet and Expedition companion to remain byte-identical. Before and after `.ews` and `.exp` fixtures are byte-identical.

The final `tests/profile_expedition_host.sh` run passed `:core:checkExpeditionLivePath`, the 27-frame profile, all 13,500 native preparations, byte-identical native/reference output checks, and 540 exact llvmpipe readbacks. The Android compile task could not run because this host has no Android SDK (`ANDROID_HOME` and `sdk.dir` are unset). No Android runtime or hardware GPU result is claimed.

## Reproducing the checks

Run the focused correctness check with `gradle :core:checkExpeditionLivePath --no-daemon`. Run the route profile with `gradle :core:profileExpeditionLivePath --no-daemon`. `tests/profile_expedition_host.sh` runs both, rebuilds the native adapter, and runs the optional llvmpipe readback (`RUN_VULKAN=0` skips Vulkan).

PR #149's candidate head omits `eidolith_vulkan_ews1.hpp`, which the host adapter test includes. The host script obtains that test-only decoder header from pinned commit `6d83953408be9104bbfea49b185689578e161a66` at `app/src/main/cpp/eidolith_vulkan_ews1.hpp`. It does not copy the header into the candidate or change the EWS1 contract. Vulkan profiling requires `glslc`, Pillow, and the Python `vulkan` package.

## Review boundary

This is a producer-side performance change only. It does not alter Astra's art or shaders, Android surface code, Canvas/ANGLE policy, signing, releases, saves, or gameplay rules. Android compilation and device qualification remain outstanding for an environment with an Android SDK and eligible target device.
