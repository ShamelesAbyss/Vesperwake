# Checking play across both Fold screens

Use the installed official app and a separate test expedition. Record the app version, device, Android version, initial thermal status and whether charging or battery saver was active. Keep the starting conditions consistent. The hosted Android tests establish the upgrade and route behavior. They cannot establish thermal stability on physical hardware.

## A repeatable route

1. Start with the cover screen. In a new Tiny Continental world with seed 50, stay near spawn for the first 15 seconds of play. Look for the owl heading toward Windgrass. Open **Pack → Field report** and scroll to **Display and pacing**. Read the recent intervals, then choose **Show performance details** for the longer totals.
2. Return to play and walk across the habitat edge in both directions. Try moving and aiming together. Unfold with both thumbs off the screen. Verify that the same Hero, inventory and terrain return. Push the movement stick up, then test the dedicated jump control. Verify that no attack or mining input carries across.
3. Play on the inner screen, then examine the two display readings. Repeat the crossing in reverse. Try a size change with World Forge open and a landscape pinned. Recall it and verify the selected terrain and sample. Cancel the creation.
4. For sustained testing, repeat the same path for 15 minutes per screen. Take readings after the first minute and at the end of each run. Note rain, overheating, backgrounding, a lost surface or a refresh-rate switch. Repeat with the screens in reverse order on the same build. Save, close and reopen. Check the same world, Hero, control layout and inventory.

## Optional local capture

With the report visible on a connected and authorized device, the following command prints only typed counters. Use a serial from `adb devices`. The program requires a single focused window in the Vesperwake package before and after one hierarchy read. It cannot verify the installed build or signature. Check the official APK and its [checksum](https://github.com/ShamelesAbyss/Vesperwake/releases/download/v0.0.24/SHA256SUMS.txt) separately. It never installs an APK, selects an expedition, drives input, writes a dump to storage or uploads data. If Android restricts the inspection, read the values from the open report.

```sh
python tools/fold_snapshot.py --serial DEVICE_SERIAL
```

To read an existing Android evidence file locally, run `python tools/fold_snapshot.py --xml latest-hierarchy.xml`. A clipped card can omit part of the report. Verify that the output contains the intended fields. Run `python -m unittest discover -s tools -p test_fold_snapshot.py` for offline parser checks.

## Reading the result

- **Recent** covers up to 240 adjacent callbacks. The intervals are 1 ms buckets and 250+ is the last bucket. Refresh rate is the integer rate Android reported, with a 60 Hz fallback. Both the longest duration and the percentiles round down. A 50.9 ms interval reads as 50 ms and counts as over 50 ms.
- **Latest** and **Previous** count active intervals within each view. A size or rate change starts a new view. Pauses do not add a gap. Short transient layouts may be skipped. After a paused resize the latest reading can still be from the old layout, or only the previous reading may be available. Resume play for several seconds and reopen the report to collect the new view. Neither different dimensions nor a refresh-rate change proves a fold.
- **Terrain** counts optional surveys and overruns including foreground work. **Biome** counts crossings and gaps above 50 ms within the following 400 ms, including the crossing itself. These counters can span several views. A single crossing may contain several gaps. Missing rows mean the value was unavailable.
- An unchanged Vulkan counter means two callbacks saw the same commit. It cannot establish dropped frames. Check long gaps alongside the terrain counters and the in-game observations. Native and JVM heap values are allocation readings at menu open. Neither heap measures the whole process or the GPU.
- Keep real-device reports distinct from emulators and synthetic tests. Do not infer a sustained frame rate from these readings.
