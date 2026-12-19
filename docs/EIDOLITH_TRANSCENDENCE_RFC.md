# EIDOLITH Transcendence RFC — Reconciled Subsystems & Shared-Interface Proposal

**Status:** Proposal (pending Ashlan's review before freezing any shared C ABI or Vulkan contract)  
**Baseline:** `integration/eidolith-v0.0.3-convergence` (`e6d7463`)  
**Scope:** Architecture audit, 8-subsystem reconciliation, proposed (unimplemented) ABI/Vulkan interfaces, and decoupled staged delivery into playable Android builds.

---

## 1. Executive Summary

This RFC documents the **Operation Transcendence** roadmap for maturing **EIDOLITH** (*From mathematics, worlds emerge.*) into a reusable, production-grade procedural game engine without disrupting active `v0.0.3` convergence gates, breaking existing callers, or duplicating Astra's graphics/UI/art work.

Key commitments:
1. **No unilateral shared ABI or Vulkan changes.** `eidolith_frame_v1` (`EDL1`/`EDF1`), `app/src/main/cpp/*`, and `shaders/*` remain unchanged until Ashlan reviews and approves the proposals in Sections 4 and 5.
2. **Keep `v0.0.3` moving.** Convergence release gates do **not** wait on all eight subsystems. New engine modules land as additive, zero-external-dependency, `#![forbid(unsafe_code)]` Rust modules in independent PRs.
3. **Preserve existing lanes and callers.**
   - `eidolith::frame`, `eidolith::chunk`, `eidolith::visibility`, `eidolith::render_cache`, and `eidolith_frame_v1` remain 100% intact.
   - Astra's art, painter, shader-facing visuals, and menu/layout lanes (e.g., #109, #114–#117, #123–#124) are not touched or duplicated.
   - Canonical `README.md` memorial, `LICENSE`, `assets/cinematics/`, v0.0.2 save compatibility, stock controls/audio, and v0.0.2 signing identity remain untouched.
4. **Honest evidence discipline.** Host CPU benchmarks are always labeled host-only and never conflated with physical Pixel 10 Pro Fold (Tensor G5 / GrapheneOS) hardware evidence.

---

## 2. Audit of the `v0.0.3` Baseline (`e6d7463`)

| Layer | Existing implementation | Strengths | Gaps for production engine |
| --- | --- | --- | --- |
| Rust core (`engine/eidolith`) | `chunk.rs` (32×32 chunk admission planner), `frame.rs` (`EDL1` bounded viewport validator & counting-sort material batcher), `visibility.rs` (chunk/viewport clipping), `render_cache.rs` (generation-tagged resident metadata cache). `#![forbid(unsafe_code)]`, zero external deps, 29 passing tests. | Deterministic, allocation-bounded, strict Clippy clean, offline `--locked` build. | No reusable frame arena/pool, adaptive 120Hz+ governor, telemetry histogram, or AEGIS integrity core yet. |
| Rust C ABI (`engine/eidolith-ffi`) | Single `eidolith_frame_v1(packet, len, out, cap)` staticlib entry point (`EDL1` → `EDF1`), panic-safe `catch_unwind`, `#![deny(unsafe_op_in_unsafe_fn)]`. | Narrow, safe, endian-independent, zero retained caller pointers. | Per-frame byte serialization only; no coarse stateful engine session handle yet (proposed below, pending Ash's approval). |
| Native C++ / Vulkan (`app/src/main/cpp`) | `eidolith_field_terrain.cpp`, `eidolith_chunk_copy_vk.hpp`, `eidolith_retained_atlas_vk.hpp`, `eidolith_field_ahb_export_vk.hpp`, `wsi_preview.cpp`. | Real Vulkan + `AHardwareBuffer` interop, 16 KiB ELF alignment, strict `-Wall -Wextra -Werror`, host mock coverage. | Still isolated/diagnostic; not yet promoted over Canvas for production gameplay; no instanced tile lighting pass yet. |
| GLSL compute (`shaders/`) | `eidolith_strata.comp`, `eidolith_viewport_proof.comp`, `lumen_loom.comp`, `terrain_atlas*.comp`. | Deterministic 4×4 push-constant synthesis, verified against CPU references on software Vulkan. | Fixed 4×4 push ABI suitable for bounded atlas synthesis, not yet a dynamic lit viewport batch pass. |
| Diagnostics (`EIDOLITH-Diagnostics`) | Standalone offline Android app (zero `INTERNET`/storage permissions, no ADB/root required) with `EidolithDiagnosticTelemetry.kt`, AHB interop proof, document-picker export, byte-identity checks (`UPSTREAM-BYTE-IDENTITY.tsv`). | Privacy-first, GrapheneOS-friendly physical-device instrument. | Needs richer 120Hz / 5.5 ms pacing percentiles, thermal-transition logging, and foldable posture/recovery witnesses. |

---

## 3. Reconciled 8-Subsystem Architecture

Each subsystem builds directly on existing `v0.0.3` primitives rather than duplicating working code:

```mermaid
flowchart TD
    NEXUS["NEXUS: Android Lifecycle, Surface, Foldable & Coarse JNI"]
    VELOCITY["VELOCITY: FrameArena, ObjectPool, RefreshGovernor (120Hz+ / Thermal)"]
    STRATA["STRATA: World Gen, Sparse Deltas & 100M+ Tile Streaming"]
    KINETIC["KINETIC: Decoupled Fixed-Timestep Physics, Liquids, Particles, IK"]
    LUMEN["LUMEN: Vulkan Batching, Culling, Dynamic Lighting & Atmosphere"]
    RESONANCE["RESONANCE: Lock-Free Procedural & Spatial Audio DSP"]
    AEGIS["AEGIS: Protected State, Invariants, Save HMAC, Reversible Responses"]
    SENTINEL["SENTINEL: Zero-Alloc Telemetry, Percentiles & Diagnostics Export"]

    NEXUS --> VELOCITY
    VELOCITY --> STRATA
    VELOCITY --> KINETIC
    STRATA --> LUMEN
    KINETIC --> LUMEN
    KINETIC --> RESONANCE
    STRATA -.->|"Delta HMAC & Bounds"| AEGIS
    KINETIC -.->|"Invariant Checks (Async)"| AEGIS
    AEGIS -.->|"Overhead Timing"| SENTINEL
    VELOCITY -.-> SENTINEL
    LUMEN -.-> SENTINEL
    NEXUS -.->|"Fold / Thermal / Lifecycle"| SENTINEL
```

| Subsystem | Builds on (existing code) | Status / Delivery PR |
| --- | --- | --- |
| **VELOCITY** | New additive `engine/eidolith/src/velocity.rs` | **Stage A — Focused PR** (`engine/velocity-sentinel-pacing`) |
| **SENTINEL** | New additive `engine/eidolith/src/sentinel.rs` + `EIDOLITH-Diagnostics` Kotlin telemetry | **Stage A — Focused PRs** (`engine/velocity-sentinel-pacing`, `sentinel/fold-pacing-telemetry`) |
| **AEGIS** | New additive `engine/eidolith/src/aegis.rs` | **Stage A — Focused PR** (`engine/aegis-integrity-core`) |
| **LUMEN** | Existing `frame.rs`, `eidolith_chunk_copy_vk.hpp`, `shaders/eidolith_strata.comp` | **Stage B — Pending Ash ABI/Vulkan sign-off** |
| **NEXUS** | Existing `eidolith_field_terrain.cpp`, Android lifecycle / fold hooks | **Stage B — Pending Ash ABI/Vulkan sign-off** |
| **STRATA** | Existing `chunk.rs`, `visibility.rs`, `render_cache.rs` | **Stage C — Post-v0.0.3** (reuses existing `Chunk`, `Viewport`, `Plan`, `Cache`) |
| **KINETIC** | Existing Kotlin physics/IK/weather reference rules (ported incrementally with parity tests) | **Stage C — Post-v0.0.3** |
| **RESONANCE** | Existing Kotlin audio synthesis & spatial cue tests | **Stage C — Post-v0.0.3** |

---

## 4. Proposed Shared Interfaces (NOT YET IMPLEMENTED — For Ashlan's Review)

> **Important:** None of the symbols, headers, or shaders in this section are added to code in this RFC. Existing `eidolith_frame_v1.h` and `app/src/main/cpp/*` remain completely untouched pending Ashlan's approval.

### 4.1 Coarse C ABI v2 Proposal (`engine/eidolith-ffi/include/eidolith_engine_v2.h`)

Goal: Collapse per-frame Kotlin↔Native crossings to a single coarse call without altering or removing `eidolith_frame_v1`.

Proposed shape:
- Opaque handle: `typedef struct EidolithEngine EidolithEngine;`
- Lifecycle: `eidolith_engine_create(config)`, `eidolith_engine_destroy(engine)`
- Single per-frame tick: `eidolith_engine_step(engine, const EidolithFrameInputV2*, EidolithFrameSummaryV2*)`
  - Inputs: display refresh rate (Hz), viewport rect, fold posture (`Closed`, `HalfOpened`, `Flat`), Android thermal severity (`0..=4`), monotonic timestamp (ns), bit-packed controls.
  - Outputs: recommended frame budget (µs), quality scale factor, interpolation alpha, simulation ticks executed, AEGIS async overhead (ns), active warning flags.
- Audio block render (optional, off-UI thread): `eidolith_engine_render_audio(engine, float *interleaved_stereo, size_t frames)`
- Save integrity seal/verify: `eidolith_aegis_seal_save(...)` / `eidolith_aegis_verify_save(...)`
- Diagnostics JSON export: `eidolith_engine_export_sentinel_json(engine, char *out, size_t cap)`

Open questions for Ashlan:
1. Should `eidolith_engine_v2` live inside the existing `eidolith-ffi` staticlib (with additive symbol exports) or a separate crate?
2. Preferred ownership boundary for `AHardwareBuffer` swap/lease handles across `NEXUS` and `LUMEN` when moving from diagnostic interop to playable gameplay?
3. Should the `eidolith_frame_v1` `EDL1`/`EDF1` path remain pinned as the rollback/fallback transport through all of `v0.0.3`?

### 4.2 Vulkan `LUMEN` Batch & Lighting Proposal

Goal: Prepare for sustained 120 FPS (8.33 ms period, 5–6 ms processing budget target) on tile-based mobile GPUs (specifically Google Tensor G5) while keeping software Vulkan (`lvp`) reference parity testable in CI.

Proposed `GpuTileInstance` (16 bytes, `std430` / vertex-instance aligned):
```c
struct EidolithGpuTileInstance {
    int16_t  tile_x;      // Frame-local or chunk-relative X
    int16_t  tile_y;      // Frame-local or chunk-relative Y
    uint16_t atlas_index; // Material + autotile variant index
    uint8_t  light_level; // 0..255 combined ambient + emitter light
    uint8_t  flags;       // Emissive, wet, exposed, wind-sway bits
    uint32_t tint_rgba;   // Packed biome/weather/AO modulation
    uint32_t anim_phase;  // Deterministic phase/seed bits
};
```
Proposed compute lighting pass (`shaders/eidolith_lumen_lighting.comp`):
- Workgroup size: `8×8` (matches existing `eidolith_strata.comp` convention and tile-based GPU locality).
- Shared-memory tile cache for neighborhood attenuation with single-pass border halo (avoiding global memory thrashing).
- Optional, feature-gated behind runtime device capability checks; Canvas remains selectable fallback until physical-device validation passes.

Open questions for Ashlan:
1. Do we want to share the `16`-byte instance layout with Astra's atlas/moss/shale bank (`#109`/`#116`) so both direct Canvas and Vulkan resolve identical variant indices?
2. Preferred staging ring buffer depth (2 vs. 3 frames in flight) for Pixel 10 Pro Fold thermals and memory bandwidth?

### 4.3 `NEXUS` Android Lifecycle & Foldable Transition Contract

Proposed invariants:
- Display refresh rate changes (e.g., 60 ↔ 120 Hz, or future 144+ Hz) update `RefreshGovernor` without resetting simulation state or triggering AEGIS clock false positives.
- Fold/unfold transitions record posture change timestamps and suspend AEGIS clock-delta scoring during the transition grace window.
- Surface loss/recreation drains in-flight Vulkan fences cleanly and never drops pending save writes.
- Zero root, bootloader, or custom-OS (GrapheneOS) checks anywhere in `NEXUS` or `AEGIS`.

---

## 5. AEGIS Integrity Principles

- **Privacy & non-discrimination:** Zero checks for root, unlocked bootloaders, or custom operating systems (including GrapheneOS).
- **Corroborating evidence required:** Enforcement requires independent corroborating signal categories (`>= 2`), never a single transient timing spike.
- **Reversible & save-safe:** Responses (`ObserveOnly`, `DelayedRandomizedEffect`, `HollowGodManifestation`, `IsolatedSession`) are 100% reversible. Legitimate saves are never deleted; failed HMAC checks trigger quarantine/recovery reporting.
- **Asynchronous & measured:** Integrity verification runs outside critical render paths with built-in nanosecond overhead reporting to `SENTINEL`.

---

## 6. Decoupled Path to Playable Android Builds

1. **Stage A (Unblocked now — parallel PRs):**
   - `docs/eidolith-transcendence-rfc`: This proposal for Ashlan's review.
   - `engine/velocity-sentinel-pacing`: Additive `VELOCITY` & `SENTINEL` Rust modules + tests + host benchmark.
   - `engine/aegis-integrity-core`: Additive `AEGIS` Rust module + tests + overhead benchmark.
   - `EIDOLITH-Diagnostics` (`sentinel/fold-pacing-telemetry`): Offline foldable/120Hz/thermal telemetry helpers + contract tests.
   - **`v0.0.3` convergence is NOT blocked on Stage B or Stage C.**
2. **Stage B (After Ashlan approves Section 4):**
   - Land additive `eidolith_engine_v2.h` + coarse JNI bridge + ARM64 NEON / x86_64 SSE2 SIMD kernels.
   - Land `LUMEN` instanced Vulkan batching & lighting shader, validated on software Vulkan first.
   - Run standalone playable physical-device test on Pixel 10 Pro Fold (GrapheneOS) via `EIDOLITH-Diagnostics` without ADB/USB debugging.
   - Promote native Vulkan rendering over Canvas only after passing all physical-device parity, save/reopen, fold-transition, sustained FPS, and thermal gates.
3. **Stage C (Post-v0.0.3 engine maturation):**
   - Expand `STRATA` (`100M+` coordinate streaming + sparse delta overlay) on top of existing `chunk.rs`/`render_cache.rs`.
   - Port `KINETIC` fixed-timestep physics, cellular liquids, particles, weather, and 2-bone IK with Kotlin parity tests.
   - Port `RESONANCE` zero-allocation procedural & spatial audio DSP.

---

## 7. Verification Scope & Non-Claims

- This RFC changes documentation only.
- No physical Pixel 10 Pro Fold (Tensor G5) FPS, GPU timing, battery, or thermal claim is made here.
- Existing `v0.0.3` CI, signing, and Canvas default behavior are completely unchanged.
