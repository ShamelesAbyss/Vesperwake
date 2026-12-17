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

A separate launcher activity owns the Android MediaPlayer and TextureView Surface.
Android chooses the available AVC decoder; seeing frames on an emulator is not proof of
hardware decoding on a physical device. Video always fits a centered 16:9 frame inside
the safe drawing area; no crop, stretch, redundant overlay logo, or forced screen
orientation. Active configuration changes resize the same video surface; when the
surface is lost or the app backgrounds, remember position, release the decoder, and seek
on reopen. Completion, skipping, or a playback error releases the player and surface
before world initialization. Startup with no frame for twelve seconds also falls back
to the usable menu. Film playback has no hooks in the running game's update or rendering
loops. Platform, device, display, and playback verification belongs in the release results.
