# Android release-fence probe support (not wired)

These sources are not part of the app target. The Kotlin ledger is an
Android-free test subject. The adapter typechecked against installed public
Android APIs; the link, compositor callbacks, and timing were not run on a
phone. The adapter requires API 33 or newer and a dedicated child surface
whose ownership and exact blending geometry must be established by the caller.

For a device probe, submit two exact-sized translucent buffers A then B
and then clear the surface. Before submission, independently verify GPU
completion and queue ownership transfer. Only a matching compositor callback
with a valid, successfully awaited release fence unlocks a slot. The first
probe deliberately quarantines an invalid fence rather than assuming anything
about continuous presentation. Missing, invalid, late and unsignalled
callbacks are distinguishable. Never substitute a draw, latch, or transaction
return for a release fence.

The host test entry point is
`com.shamelessabyss.vesperwake.eidolith.EidolithReleaseFenceLedgerHostKt`.
Compile with the repo Kotlin toolchain. The ledger and host alone need no Android
SDK; compiling the experimental adapter also needs public Android API stubs.

The Android allocator is a separate control, not a source of Vulkan exports.
A separate API 34+ adoption path validates both distinct public buffer backing
IDs, exact RGBA8888 extent/format/usage, and a current trusted recorder receipt
before taking ownership of either handle. Failed checks leave both original
handles with the caller. No device has run this path yet.
