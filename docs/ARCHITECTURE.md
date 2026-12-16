# Architecture decisions

The Android application owns touch, window insets, accessibility controls, lifecycle events, and private atomic save files. A single simulation thread owns mutable world state at 60 ticks/s. Render code consumes immutable viewport snapshots; interpolation works on the last two poses. Input has a bounded queue and the clock drops catch-up after four ticks, rather than stalling the UI indefinitely.

The current generator samples coordinates from a seed on demand. Rendering never queries the whole world. Only changed tiles are serialized, sorted into a versioned snapshot with bounds, checksum and corruption validation. CRC detects accidental corruption, not malicious tampering. The first build has one save slot, a v1→v2 migration, and no import/export support. V2 appends the fixed-tick world clock before the checksum without changing terrain IDs.

## Rendering and language boundary

Android Canvas is the first installable baseline. Production Vulkan is a separate backend. Evaluate surface lifecycle, memory types, actual device features, swapchain recovery and an offscreen reference scene before moving the game to the new backend. Consult [Android Vulkan guidance](https://developer.android.com/games/develop/vulkan) and [Frame Pacing](https://developer.android.com/games/sdk/frame-pacing); no device ranking or timing promise is inferred from support flags. Any JNI renderer should consume bounded batches per frame, not one call per tile. Native code must not read personal files, accept arbitrary shader code from saves, or own gameplay persistence.

Keep Kotlin simulation as the reference. A Rust implementation is justified only by repeatable profiling and a better end-to-end result after transfer and scheduling costs. Compare identical seeds, action traces, buffer sizes, timings, memory and numerical agreement. Vulkan, Rust, C++, Java and shaders are available tools, not requirements to rewrite healthy code.

## Qualification

Record commit, build, OS, GPU/driver, display mode, folded state, seed, duration, frame-time distribution, memory growth and thermal state. Start with emulator smoke/recreate evidence; it is not Tensor performance evidence. On Pixel 10 Pro Fold test both postures, standing mine/build, traversal, save/reopen, and sustained runs before claiming device-specific support.
