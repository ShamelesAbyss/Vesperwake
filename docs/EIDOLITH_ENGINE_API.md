# EIDOLITH Engine API (`v2` — OMEGA)

> *From mathematics, worlds emerge.*

EIDOLITH is a deterministic, `#![forbid(unsafe_code)]` Rust simulation/audio/telemetry core paired with a panic-safe C ABI v2 boundary (`libeidolith_ffi.a`) and an Android Direct Vulkan + AAudio host bridge (`libvesper_eidolith.so`). It is engineered to power **Vesperwake** and future 2D/2.5D offline-first games without game-specific coupling in the core runtime.

## 1. Architecture & Reusable Pillars

| Pillar | Crate / File | Game-Agnostic Responsibility |
| --- | --- | --- |
| **STRATA** | `engine/eidolith/src/strata.rs` | 7 world presets (`Tiny`–`Titanic`, 268M+ logical tiles), bounded LRU chunk residency, 8 vertical strata, East/West oceans, `EST1` sparse edit snapshots |
| **LUMEN** | `app/src/main/cpp/eidolith_lumen_staging.hpp`, `eidolith_lumen_vk.{hpp,cpp}` | Session-scoped 2-slot dual-completion staging ring (non-copyable, fail-closed exhaustion) + persistent `VK_KHR_android_surface` Direct Vulkan renderer with nearest-neighbor `vkCmdBlitImage` and explicit `DIRECT_VULKAN` vs `CANVAS_FALLBACK` reporting |
| **KINETIC** | `engine/eidolith/src/kinetic.rs` | Fixed-step 60 Hz accumulator, `i64` world coordinates, swept AABB collision (64-substep anti-tunneling clamp + `NaN`/`Inf` sanitization), deterministic `SpatialGrid` |
| **RESONANCE** | `engine/eidolith/src/resonance.rs` | Wait-free atomic SPSC ring (`[AtomicU64; 4]`) + out-of-band atomic `AudioChannel<N>` control registers (guaranteed focus/pause/stop-all/shutdown), 32-voice stereo mixer, AAudio low-latency output |
| **VELOCITY** | `engine/eidolith/src/velocity.rs` | Zero-alloc `FrameArena`, generational `ObjectPool`, capless thermal-aware `RefreshGovernor` (60/90/120 Hz + fold-posture awareness) |
| **AEGIS** | `engine/eidolith/src/aegis.rs` | Rotating/encoded protected counters, reach validation, decoys, monotonic clock guard, simulation invariants, pure-Rust RFC HMAC-SHA256 save sealing |
| **NEXUS** | `engine/eidolith-ffi/src/runtime_v2.rs`, `app/src/main/cpp/eidolith_nexus_jni.cpp` | Split-ownership C ABI v2 host bridge: `EidolithRuntime` on main/sim thread, single-use `EidolithAudioStream` on AAudio realtime callback thread |
| **SENTINEL** | `engine/eidolith/src/sentinel.rs` | Zero-alloc ring-buffer pacing/jitter/stall telemetry with explicit workload provenance and no-ADB JSON export |

## 2. C ABI v2 Export Surface & Thread-Affinity Table

All 15 exported global symbols in `libeidolith_ffi.a` (`engine/eidolith-ffi`):

| Symbol | Thread Affinity | Panic-Safe | Purpose |
| --- | --- | --- | --- |
| `eidolith_frame_v1` | Any (stateless/legacy) | Yes | Preserved v1 frame compatibility symbol (untouched) |
| `eidolith_transport_frame_v2` | Any (pure transform) | Yes | Pack/validate C ABI v2 `PrismaAtlas` transport frame |
| `eidolith_runtime_create_v2` | Main / Sim thread | Yes | Allocate and initialize `EidolithRuntime` for a world seed, preset, display Hz, and sample rate |
| `eidolith_runtime_destroy_v2` | Main / Sim thread | Yes | Destroy `EidolithRuntime` after audio stream teardown |
| `eidolith_runtime_take_audio_stream_v2` | Main / Sim thread (once) | Yes | Transfer exclusive ownership of `EidolithAudioStream` for the AAudio thread |
| `eidolith_audio_stream_render_v2` | AAudio realtime thread | Yes | Zero-alloc, lock-free stereo float render into caller buffer |
| `eidolith_audio_stream_destroy_v2` | Teardown thread (post-stop) | Yes | Destroy `EidolithAudioStream` after `AAudioStream_requestStop` / `close` |
| `eidolith_runtime_step_v2` | Main / Sim thread | Yes | Step fixed-tick simulation, refresh governor, fold posture, and SENTINEL ring |
| `eidolith_runtime_set_audio_paused_v2` | Main / Sim thread | Yes | Out-of-band atomic pause/resume signal to RESONANCE |
| `eidolith_runtime_sync_world_v2` | Main / Sim thread | Yes | Synchronize authoritative world seed, player coordinates, HP/resolve, and inventory count |
| `eidolith_runtime_apply_tile_edit_v2` | Main / Sim thread | Yes | AEGIS reach-checked STRATA sparse edit + protected edit counter + RESONANCE audio event |
| `eidolith_runtime_play_sound_v2` | Main / Sim thread | Yes | Enqueue wait-free spatialized sound event (`SOUND_FOOTSTEP`..`SOUND_CAVE_AMBIENCE`) |
| `eidolith_runtime_seal_save_v2` | Main / Sim thread | Yes | Seal save payload bytes with pure-Rust RFC HMAC-SHA256 |
| `eidolith_runtime_verify_save_v2` | Main / Sim thread | Yes | Verify sealed save bytes (`SaveSealStatus`, fail-closed on mismatch) |
| `eidolith_runtime_export_sentinel_json_v2` | Main / Sim thread | Yes | Export live SENTINEL pacing & provenance JSON (no ADB required) |

## 3. Direct Vulkan (`LUMEN`) & Fallback Contract

1. **Swapchain Lifecycle:** `EidolithVulkanSurfaceView` attaches, resizes, and detaches `ANativeWindow` directly on `DirectVulkanRenderer`. `VkInstance` / `VkDevice` persist across surface loss and fold posture changes.
2. **Steady-State Frame Loop:** Strictly zero `vkDeviceWaitIdle()` calls in `renderFrame()`; synchronizes strictly per-slot `VkFence` with `StagingRing` dual-completion tracking (`markGpuFenceSignaled` + `markPresentationReleased`).
3. **Explicit Image Barriers:** `UNDEFINED -> TRANSFER_DST -> TRANSFER_SRC -> PRESENT_SRC_KHR` with `VK_FILTER_NEAREST` blit scaling to keep pixel art sharp across compact, unfolded, and rotated displays.
4. **Honest Backend Reporting:** `backendInfoJson()` reports `"active_backend":"DIRECT_VULKAN"` **only** when a real Vulkan swapchain is active and presenting. On failure or unsupported surface it reports `"CANVAS_FALLBACK"` with the exact `fallback_reason`, and `MainActivity` transparently renders the complete Android Canvas world path.
5. **16 KB Page Alignment:** `libvesper_eidolith.so` is linked with `-Wl,-z,max-page-size=16384` and verified via `zipalign -c -P 16 -v 4` and `llvm-readelf -l` (`LOAD` align `0x4000`).

## 4. Adopting EIDOLITH in a Future Game

1. Link `libeidolith_ffi.a` (`engine/eidolith-ffi`) against your platform host (Android JNI, desktop C/C++, or WebAssembly wrapper).
2. Create one `EidolithRuntime` per active play session and transfer the single-use `EidolithAudioStream` to your realtime audio callback (AAudio / CoreAudio / WASAPI / ALSA).
3. Drive `step_v2` from your frame callback (e.g., `Choreographer.FrameCallback` on Android) with display Hz, thermal severity, input axes, and posture-change signals.
4. Feed tile edits through `apply_tile_edit_v2`, gameplay audio through `play_sound_v2`, and save verification through `seal_save_v2` / `verify_save_v2`.
5. Expose `export_sentinel_json_v2` + renderer `backendInfoJson()` through an in-game diagnostics export (`ACTION_CREATE_DOCUMENT` on Android) for zero-ADB field telemetry.

## 5. Canonical Material IDs (`LUMEN` Raster Interface)

| ID | Material | Rendering Behavior |
| --- | --- | --- |
| `0` | Air | Sky / ambient gradient modulated by `daylight` |
| `1` | Moss | Terrain green modulated by `ambient_light` |
| `2` | Earth | Terrain earth tone modulated by `ambient_light` |
| `3` | Stone | Terrain stone tone (also hides unrevealed Lumen ore) |
| `4` | Natural Lumen | Cool emissive mineral light (ignores ambient dimming) |
| `5` | Installed Lumen | Warm emissive player-placed lamp (ignores ambient dimming) |
| `6` | Bedrock | Deep violet structural floor modulated by `ambient_light` |

## 6. Audio Event IDs (`EidolithNativeRuntime`)

| Constant | ID | Typical Priority |
| --- | --- | --- |
| `SOUND_FOOTSTEP` | `0` | `3` |
| `SOUND_JUMP` | `1` | `6` |
| `SOUND_LANDING` | `2` | `7` |
| `SOUND_MINING_IMPACT` | `3` | `5` (working) / `8` (mined) |
| `SOUND_CAVE_AMBIENCE` | `4` | `2` |
