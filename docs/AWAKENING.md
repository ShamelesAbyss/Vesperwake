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
Every playback route centers the full 16:9 frame inside the current safe pane.
Any remaining space shows dimmed Moonrise art. Playback follows the user's rotation preference. Resizing keeps the same
player whenever possible. Backgrounding remembers the position and releases playback.
Skip and Back also release playback and return to the menu. A valid previously chosen
slot moves Continue above New expedition without opening a save.

The illustrated Lanternfen title and Skip button remain visible while the film
prepares. The cover and the menu share one image. Seeing the cover establishes
only that the launcher drew its first screen. Only a fresh texture timestamp or a decoded buffer
can dismiss it. If no fresh texture arrives within
2.5 seconds of automatic startup or the decoder fails, the launcher releases
the Surface player. A single worker then tries Android's AVC decoder with flexible
YUV output directly from the same master. It samples a 640 × 360 display image,
preserves presentation timestamps, drops late frames and allows one pending frame.
The separate score follows displayed picture time and stops on Skip.
On automatic playback the worker allows 1.8 seconds without an initial output.
The launcher sets a 5.5 s
first-frame deadline and goes straight to the menu on failure. A deliberate replay
from Settings allows 3.5 seconds for the primary path and twelve seconds overall.
Neither path changes the autoplay preference. The film has no hooks in the running
game's update or rendering loops.

The VesperAwakening log distinguishes preparation, texture and buffer first frames.
For recovery verification, confirm changing frames on the affected device, skip,
replay, background and resume, whole-film fit across pane changes, and natural completion at 30.16 s.
Host timing and color checks in `tests/OpeningRecoveryChecks.kt` cover conversion and
seek arithmetic only. Device playback and decoder selection require separate evidence.
