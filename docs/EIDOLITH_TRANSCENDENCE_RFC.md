# EIDOLITH Transcendence RFC — Reconciled Subsystems & Shared-Interface Proposal

**Status:** Section 4 design decisions resolved by Ashlan (implementation remains isolated & off by default; release gates unchanged)  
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

## 4. Shared Interfaces — Design Decisions Resolved by Ashlan

> **Important:** Ashlan resolved all four Section 4 design questions on PR #125. These resolve the design contract only — **not** the release gate. Existing `eidolith_frame_v1.h`, `EDL1`/`EDF1`, and Canvas recovery remain pinned and default throughout `v0.0.3`. Stage B ABI v2 and `LUMEN` staging land on isolated branches, off by default.

### 4.1 Resolved Decisions

1. **ABI placement:** Keep the additive C ABI v2 inside the existing `eidolith-ffi` staticlib, in a separate module (`src/engine_v2.rs`) and header (`include/eidolith_engine_v2.h`). Version and size all input/output structs, use fixed-width types and explicit status codes, and add Rust/C/C++ layout and v1-link compatibility tests. **First slice is frame transport only** (audio and save-integrity hooks are separate reviews).
2. **`AHardwareBuffer` ownership:** `NEXUS` owns Android lifecycle and surface generations. The native renderer owns `AHardwareBuffer` references, Vulkan imports, and retirement. `LUMEN` consumes an opaque, generation-scoped lease and does not own or free the underlying buffer. Reuse/destroy only after **both** exact GPU work AND presentation/consumer release are proven complete (a graphics-submit fence alone is not presentation-release evidence). Surface loss or ambiguous timeout invalidates the generation and quarantines uncertain slots without recycling them.
3. **Shared 16-byte instance:** Share one resolved atlas-index contract with Astra using **four explicit 32-bit GPU words** (`uint32_t word0, word1, word2, word3`) with a documented pack/unpack convention rather than assuming GLSL 8/16-bit storage support. Keep atlas indexing, art epoch, and hidden/revealed Lumen resolution identical across Canvas and Vulkan. Require C++ size/offset assertions, Rust byte fixtures, and shader readback/parity against the same atlas revision.
4. **Staging depth:** Start with **two** preallocated staging slots (`EIDOLITH_LUMEN_STAGING_SLOTS = 2`), keeping the recurring lab at **one** outstanding frame until reuse/retirement is proven. Never overwrite a pending slot; coalesce superseded render snapshots or skip an upload under backpressure (never simulation, input, or saves). Revisit three slots only after an opt-in, matched Fold test proves a frame-pacing gain without unacceptable memory or thermal cost.

### 4.2 Coarse C ABI v2 Transport Contract (`engine/eidolith-ffi/include/eidolith_engine_v2.h`)

- `EIDOLITH_ENGINE_V2_ABI_VERSION = 2`
- `EIDOLITH_LUMEN_STAGING_SLOTS = 2`
- `EIDOLITH_LUMEN_DEFAULT_IN_FLIGHT = 1`
- Frame transport only: `eidolith_transport_frame_v2(input, instances_out, instances_cap, summary_out)`
- Validates `abi_version`, exact `struct_size`, non-null disjoint buffers, `lease.surface_generation == input.surface_generation`, `lease.slot_index < 2`, and `EDL1` packets via `eidolith::frame::FrameBuilder`.
- Hidden Lumen resolves to `Stone`, identical to `eidolith::frame::Material`.

### 4.3 Shared 16-byte `GpuTileInstanceV2` Bit Packing

| Word | Bits | Field |
| --- | --- | --- |
| `word0` | `0..16` / `16..32` | `tile_x` (i16) / `tile_y` (i16) |
| `word1` | `0..16` / `16..24` / `24..32` | `atlas_index` (u16) / `light_level` (u8) / `flags` (u8) |
| `word2` | `0..32` | `tint_rgba` (`R \| (G << 8) \| (B << 16) \| (A << 24)`) |
| `word3` | `0..16` / `16..32` | `art_epoch` (u16) / `anim_phase` (u16) |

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
