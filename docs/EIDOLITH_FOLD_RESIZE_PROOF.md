# EIDOLITH display reconfiguration proof

The debug-only `verifyEidolithFoldResize(Instrumentation, MainActivity)` helper
exercises compact → expanded → compact in one running Android game activity.
It requires a **disposable emulator** and is intended to run with fresh debug
data; do not point it at a physical device or an emulator running other work.
Set the emulator to density 160 before starting the game (`adb shell wm
density 160`; restore the original override in the launcher). The helper
changes only display size and restores its prior override in `finally`.
Changing density inside the scenario could recreate the Activity.

The fixture holds a real Android motion event in the attached field view during
the first resize and demands a neutral rendered gameplay frame before it sends
its own cancellation. A stale move must not reclaim the grip, while a fresh
grip has to work at the new geometry. It
checks continued simulation, the same attached game view, the existing Canvas
renderer and unchanged audio settings with the audio manager in foreground.
It does not claim Android InputDispatcher coverage, physical hinge behavior,
actual sound output, frame pacing or Pixel Fold performance.

To wire the helper, route the opt-in `eidolithFoldResize` scenario in
`GenesisSmoke.onStart()` before its default control profile override and
normal flow:

```kt
if (scenario == "eidolithFoldResize") {
    launch(); button("Jump"); waitForStableDock()
    verifyEidolithFoldResize(this, checkNotNull(resumed as? MainActivity))
    result.putString("stream", "\nEIDOLITH_FOLD_RESIZE_PASS\n")
    finish(Activity.RESULT_OK, result); return
}
```
