# Resonance

[The Well of Stars](runtime/well-of-stars.ogg) opens on a falling fourth, E to B. D and F♯ answer. The first two notes return in the title music above a suspended ninth. Both recordings use the same felt-piano voicing, but one follows the picture and the other breathes in time with the rain.

## The Well of Stars

The original silent H.264 movie remains unchanged. Its 754 frames at 25 fps span 30.16 seconds. The 48 kHz stereo recording contains 1,447,680 sample frames. The opening controller starts it from the displayed picture position on both playback paths, including a resume. A persistent discrepancy across two checks prompts a seek to the picture. Skipping the film retires its sound.

| Picture | Time in seconds | Sound |
| --- | --- | --- |
| Dawn and the waterfall | 0–8 | Felt melody, bowed D, glass answer, broad running water |
| Root curtain | 8–11 | Low air closes in, the top octave rests |
| Quartz and buried rooms | 11–18 | Panned celesta, a second rising branch of the theme |
| The descent | 18–21.5 | F♯ bass, narrow vocal resonances, reversed glass |
| The eyes open | 21.5–23.7 | Paired impacts, breath and a submerged horn |
| Eclipse and wordmark | 23.7–30.16 | Dominant pedal, the four-note answer at 24.98 seconds and a warm resolution |

## House at the Rainline

[Listen to the menu piece](runtime/house-at-the-rainline.ogg). Four 16-bar movements cover 192 seconds at 80 BPM. A cedar pluck answers the opening piano. The walking rhythm arrives after the introduction, the middle section drops into a lower register, and the last bars leave the piano exposed. The final chord, wind bed and stereo room tails wrap across the first sample. The recording contains 9,216,000 stereo sample frames. The adjacent decoded samples at the join differed by at most 0.00242 of full scale. Android device playback still needs a listening check at the join.

## Production and rights

The original arrangements, voices and sound design are written in [compose.py](compose.py). The source models stretched string partials, plucked strings, bowed ensembles, formants, resonators and shaped noise. It uses no imported recordings, soundfonts, sample libraries or stock music. The masters were rendered with Python, NumPy and the Vorbis encoder supplied by imageio-ffmpeg. Those tools are not in the APK. The recordings are original Vesperwake project assets. The movie retains its original provenance and hash.

From the repository root, run `python soundtrack/compose.py` to render both pieces. Encoder changes can alter compressed bytes. Check every new master and update [manifest.json](manifest.json) before packaging. Run `python tools/verify_soundtrack.py` with the APK path to check the package, sample counts and exact master checksums.

## Regional music

The Long Crossing brings the opening four notes into 23 regional pieces. [The cue sheet](manifest.json) lists the setting, root, tempo, title and complete daytime and slower durations. A piece lasts three to six minutes. A local figure opens the piece. The four-note theme enters in the second passage and returns in the last. Two resonating strings answer in stereo. Desert strokes fall in groups of three, three and two. Coastal strings rock on the half bar and glass notes arrive off the beat. A lower voice answers, the music falls away for three bars, and the final bar lets the local ambience come through.

[The native mixer](../engine/eidolith/src/resonance/night.rs) counts each step in sample frames. The oscillator phases and fractional time carry across the seam. Two banks exchange the score at crossings, and a quick reversal brings back the earlier phrase. Surf, leaves and running water can enter in proportion to a neighboring region before the score hands over. The nine destinations use their regional pieces. Their shared instrument palette, separate location cues and more individual boss music remain areas for development.

To hear the daytime forms offline, run `python soundtrack/render_regions.py PATH` with Cargo and imageio-ffmpeg installed and the Rust dependencies cached. Use an empty output folder or specify `--region 7` for a single track. The exporter records the stereo game mixer at 48 kHz, including a quiet weather bed, then adds gain and edge fades for standalone listening. The Android game synthesizes the regions as you travel. Only the opening and menu recordings ship as Vorbis files.

Use **Settings → Sound and music** or the in-game audio editor. The movie has an independent level, the title shares the music level and creature calls have a separate native level. Existing players inherit their prior effects level for calls. None of these preferences changes world data.
