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

The manifest lists all 23 TRL1 regions and geological variants. Their entries describe the existing native music parts in [night.rs](../engine/eidolith/src/resonance/night.rs), including base phrase lengths. Tempo, register, rests, accompaniment and combat vary during play. The regional observer governs both the sky and the score. The nine destinations currently inherit their regional music. Separate long-form arrangements, boss themes and additional location cues remain open.

Use **Settings → Sound and music** or the in-game audio editor. The movie has an independent level, the title shares the music level and creature calls have a separate native level. Existing players inherit their prior effects level for calls. None of these preferences changes world data.
