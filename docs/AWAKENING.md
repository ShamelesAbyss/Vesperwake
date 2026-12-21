# The Awakening · Opening cinematic

The Android launcher enters the offline opening cinematic by default. Skip, the system Back
action, or natural completion lead to the title menu. From the menu, enter the expedition,
replay the same master, or turn off automatic playback on later cold launches. Returning
from a running world goes back to the menu, rather than restarting the cinematic.

There is one archived master in `assets/cinematics`; Gradle packages it uncompressed
directly from that directory so Android opens the correct APK file region as a seekable
file descriptor without an extraction copy. See [asset provenance](ASSET_PROVENANCE.md)
for the pinned source and media properties. The app never fetches the film or requests
network permission. The canonical master has no audio stream; no replacement or
soundtrack-enhanced derivative is included in this package.

A separate launcher activity owns Android MediaPlayer and the TextureView Surface.
The default Fit mode centers a full 16:9 picture inside the safe pane. Fill crops the
edges on request. Both follow the user's rotation preference. Resizing keeps the same
player whenever possible. Backgrounding remembers the position and releases playback.
Skip and Back also release playback and return to the menu. A valid previously chosen
slot moves Continue above New expedition without opening a save.

The launcher accepts either the platform rendering notification or a fresh texture
timestamp. If neither arrives within 3.5 seconds or the decoder fails, it releases
the Surface player. A single worker then tries Android's AVC decoder with flexible
YUV output directly from the same master. It samples a 640 × 360 display image,
preserves presentation timestamps, drops late frames and allows one pending frame.
There is no second film, disk cache or audio track. A missing asset, failed retry or
twelve seconds without a first frame returns to the usable menu. The film has no
hooks in the running game's update or rendering loops.

The VesperAwakening log distinguishes player, texture and buffer first frames.
For recovery verification, confirm changing frames on the affected device, skip,
replay, background and resume, Fit and Fill, and natural completion at 30.16 s.
Host timing and color checks in `tests/OpeningRecoveryChecks.kt` cover conversion and
seek arithmetic only. Device playback and decoder selection require separate evidence.
