# EIDOLITH Engine

*From mathematics, worlds emerge.*

A Shameless Abyss Technology. EIDOLITH starts by lifting render preparation out of Vesperwake without changing the rules of its worlds. This checkpoint is not an engine replacement or a release.

| Lane | Implemented in the Genesis checkpoint | Boundary |
| --- | --- | --- |
| Android | Live Canvas frames cross a synchronous submission adapter. The optional Vulkan surface lab cannot select the production renderer. | Android owns the UI and lifecycle; game simulation and saves still belong to Vesperwake. |
| Native frame preparation | Rust validates bounded windows and groups material instances without growing warmed buffers. Hidden Lumen maps to stone, while visible natural and placed Lumen retain different render classifications. | The Rust core and one-call C interface are host-qualified. A coarse JNI bridge is not present yet, and the app does not pay to encode a packet each frame before a native consumer exists. |
| Procedural rendering | The Canvas terrain path composes deterministic lantern-moss details over existing exposed moss. Glassback's existing scuttle drives a reusable two-bone gait. | The original atlases, reduced-motion controls, creature state, and terrain identities remain authoritative. |
| Vulkan | Strata synthesizes banded rock, exposed edges, moss, faceted Lumen, and bounded nearby light with the existing WSI compute input layout. | This is the isolated native lab. Software Vulkan readback is not mobile gameplay or physical GPU performance. |
| Performance evidence | A paired-run tool checks trace integrity, matched device/workload and display profiles, and counterbalanced repetitions before reporting latency deltas. | End-to-end Tensor, battery and thermal measurements remain unverified. |

## Native viewport contract

EDL1 is a renderer message, **not** a persistence format. Each byte sequence is exactly `16 + 2 × width × height` bytes. Coordinates are signed i32, axes range from 1 to 128, and exclusive edges must fit i32.

| Byte offset | Value |
| --- | --- |
| 0 | ASCII `EDL1` |
| 4, 6 | u16 little-endian width, height |
| 8, 12 | i32 little-endian left, top |
| 16 onward | Row-major pairs: material byte and ore-appearance byte |

Stable materials are air 0, moss 1, earth 2, stone 3, lumen 4, bedrock 5. Appearance 0 means nonluminous or hidden, 1 exposed natural ore, and 2 installed emission; only Lumen can use 1 or 2. There is no arbitrary resource reference, mutable save state, or input execution in a packet. Reject unexpected length, invalid bytes, or out-of-range geometry before replacing a valid frame. The committed hex fixture is shared by Kotlin and Rust; `cargo test --offline --locked` tests the native reader, and Gradle `:core:check` tests the matching Kotlin writer and gameplay replay. `bash engine/eidolith-ffi/tests/run_linux.sh` links a real C++ consumer against the optimized Rust library. The versioned EDF1 output in the public C header keeps buffer ownership with the caller and never becomes a save format.

## Promotion gates

Continue with a coarse one-call Android submission only after matching real scene output, allocation and pacing measurements, and lifecycle/cancellation evidence. Keep Canvas selectable and default until the native backend passes an actual integrated Android run and physical hardware checks. The opening film stays byte-for-byte; startup still prepares only the bounded assets the chosen renderer needs, and no engine change should create or reload a world while the film runs.
