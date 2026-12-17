# Pixel 10 Pro Fold: compare EIDOLITH without changing the release installation

This procedure is opt-in. It does not install, update, start or stop either app;
clear data; inject touch events; change display settings; or upload anything.
It resets **only Android's transient HWUI profiling counters** for the selected
app before each sample. No ADB calls occur in `plan` or `assemble`.
Only run `capture` on a separately authorized USB-connected test Fold. Do not use
a production player world: loading a game can itself trigger its normal saves.

## Set up the comparison

- Use the official signed **v0.0.2** APK as baseline and a separately packaged
  candidate (one standalone APK per side). The candidate must use an application
  ID under `com.shamelessabyss.vesperwake.preview.`, not the production ID.
  Use comparable builds and settings, not debug vs. release to infer a renderer gain.
  Obtain actual artifact hashes and source commits from trusted build records.
- Manually prepare equivalent disposable seed/save, graphics settings, orientation
  and camera position in both apps. Do not overwrite/import into a production save.
- Record a workload text file with the exact seed or fixture identity, viewport,
  controls and scene, warm-up behavior, route, lighting/weather conditions, and
  cooldown between runs. For the first pass, use a repeatable stationary scene;
  for moving-view cases match the same route and scene conditions in each pair.
- Use separate campaigns for inside and cover displays. Hold refresh setting,
  brightness, ambient temperature, charge state, background activity and cooldown
  constant. Record those conditions in the workload notes. The tool verifies the
  current internal default display at sample boundaries; it does not attest
  continuous display mode, power or thermal conditions.
- On the authorized test device get `ro.build.fingerprint` and active display info
  (`adb -s SERIAL shell getprop ro.build.fingerprint` and
  `adb -s SERIAL shell cmd display get-displays`). Record the active `real` width
  and height **in orientation order**, `density` and `renderFrameRate`.
  Capture uses existing ADB authorization, never changes Android settings, and
  stops if the expected diagnostics are unavailable.
- Set the exact fully qualified foreground window identifier from the window
  line and its corresponding HWUI `Window:` section (normally
  `package/package.MainActivity`). Do not measure the cinematic, settings, a
  permission dialog, or a Vulkan surface with this HWUI procedure.

Write a plan with these keys (angle-bracket values and sizes are examples to
replace; no real measurements are shown):

```json
{
  "baseline": {
    "source_commit": "<40-character v0.0.2 commit>",
    "apk_sha256": "<64-character official APK SHA-256>",
    "renderer": "canvas",
    "package": "com.shamelessabyss.vesperwake",
    "window": "com.shamelessabyss.vesperwake/com.shamelessabyss.vesperwake.MainActivity"
  },
  "candidate": {
    "source_commit": "<40-character candidate commit>",
    "apk_sha256": "<64-character candidate APK SHA-256>",
    "renderer": "canvas",
    "package": "com.shamelessabyss.vesperwake.preview.eidolith",
    "window": "com.shamelessabyss.vesperwake.preview.eidolith/com.shamelessabyss.vesperwake.MainActivity"
  },
  "procedure": {
    "device_class": "physical",
    "device_model": "Pixel 10 Pro Fold",
    "build_fingerprint": "<exact test OS build fingerprint>",
    "render_width_px": 2076,
    "render_height_px": 2152,
    "density_dpi": 420,
    "refresh_hz": 60,
    "scene": "disposable fixed-seed entry scene; unfolded",
    "workload_sha256": "<64-character SHA-256 of workload.txt>",
    "capture_seconds": 5,
    "capture_lifecycle": "warmup-reset-sample",
    "warmup_seconds": 10
  }
}
```

From the repository, with Python 3.10+:

```sh
python tools/capture_eidolith_fold.py plan --plan plan.json --workload workload.txt --out fold-inner
python tools/capture_eidolith_fold.py capture --plan plan.json --workload workload.txt --out fold-inner --serial SERIAL --confirm-hwui-reset
python tools/capture_eidolith_fold.py assemble --plan plan.json --workload workload.txt --out fold-inner
```

Use `plan` to see the next slot; bring that app manually to the prescribed
scene, then run `capture` once per slot in AB/BA/AB/BA order. Allow the scheduled
cooldown before each run. After eight successful runs, `assemble` produces
`baseline.json`, `candidate.json` and `comparison.json`, with checksummed exact-window
traces. If interrupted while writing a slot, preserve the old directory and
start a new campaign; do not hand-edit records or reuse captures for both arms.

## Interpretation

HWUI is a bounded ring buffer. The retained rows can be only the tail of the
requested period; do not present this as continuous capture or a full-lap profile.
The comparator measures **FrameCompleted minus IntendedVsync**, rather than
actual presented FPS, CPU time, GPU time, input latency, battery, or thermal
performance. It reports descriptive paired deltas, not significance or a
performance gate. Compare per-pair results, and confirm controls, footsteps,
jump, landing sounds and ambience separately by playing each matched build.
Use Perfetto FrameTimeline or equivalent for actual frame presentation, and
use separately validated native timing for Vulkan. Neither the capture tooling
nor its simulated tests establish a measured physical device result.

References: [Google's Pixel factory images identify the Fold as rango](https://developers.google.com/android/images#rango);
[Android graphics performance diagnostics](https://developer.android.com/topic/performance/vitals/render);
[AOSP DisplayInfo](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/view/DisplayInfo.java).
