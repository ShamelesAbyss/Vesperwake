# Isolated EIDOLITH Field terrain native contract

This is an opt-in engineering path, not a release build or an Android/GPU verification claim. Build the isolated Strata lab as usual and add `-PvesperEidolithFieldTerrain=true`. The separate one-shot AHB witness flag cannot be combined with it. Load `vesper_wsi`; in Field mode its old WSI initializer refuses to open. The Field factory shares the Vulkan 1.1 and Android hardware-buffer capability probes, but does not create a Vulkan surface, swapchain, or window. The gameplay Canvas path remains the fallback.

Owner for JNI: `com.shamelessabyss.vesperwake.eidolith.EidolithFieldNativeTerrain`, with static methods:

- `nativeOpen(artEpoch: Long, surfaceEpoch: Long): Long` — positive monotonic owner token on the dedicated worker only; requires API 29+, nonzero epochs.
- `nativeSubmit(token: Long, bank: ByteBuffer?, descriptors: IntArray): Int` — first accepted job supplies a position-zero, exact-capacity, direct read-only premultiplied sRGB RGBA bank (384×360, 552,960 bytes). Every later accepted job in this lease uses null bank. Snapshot exactly 64 descriptors, each -1 or 0–239. With one job in flight, returns 0 and does not queue another.
- `nativePoll(token: Long): Int` — 0 means pending; 1 means this exact AHB may be taken once. No waits.
- `nativeTake(token: Long): HardwareBuffer?` — one independent Java ref; worker retains its Vulkan source atlas for reuse. Caller owns Java resource closure; immutable Android Bitmaps can continue to reference their own backing.
- `nativeClose(token: Long): Int` — 0 means continue closing on the same worker; 2 means the job, atlas and device have been retired. Do not close or replace the worker while native work is pending. A known fence/device loss opts out of the feature for the remainder of the current process.
- `nativeQuarantine(token: Long): Int` — only owner uses after a bounded drain watchdog. At most one stuck resource chain survives to process exit, and no other Vulkan context can start in this Field-mode process.

Negative status values are -1 unsupported, -2 invalid request, -3 wrong owner, -4 device lost (this token is consumed), -5 driver error (drain with close), -6 admission unavailable or quarantined. Any rejection leaves the visual authority with Canvas. Java must discard late or mismatched results and use exact snapshot generation/crop/descriptor keys; this native chunk method accepts validated arrays, not a claim of current game visibility. All JNI work is serialized on one worker and no wait or Vulkan call is made on UI.

Qualification still requires a dedicated GPU-capable Android run of actual Field snapshots, byte/geometry matching, fallback on lack of capability, and timing/device-loss evidence. The sentinel and canonical transfer tests remain separate build modes.
