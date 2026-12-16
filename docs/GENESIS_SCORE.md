# Moonwake: the first field score

Vesperwake's short instrumental loops are synthesized locally from original
oscillators. They contain no recorded voices, instruments, or third-party
samples. With sound enabled, the game selects one atmosphere from actual
simulation state: clear dawn uses **First Color**, clear Lanternfen nights use
**Clear Night**, and clear Vitrial Steppe nights answer with **Vitrial Hush**.
Rain takes precedence over either biome. A proved roof selects
the softer **Under Stone** version of the rain score. Other phases are quiet.
Sound remains optional, with Android audio focus and the existing mute setting.

| Theme | Trigger | Peak PCM sample | Generated WAV SHA-256 |
| --- | --- | ---: | --- |
| First Color | Clear day phase [0, 0.14) | 2,203 | `bde35ab90fd5c78cd40a63472b00e07ad837e5bbcabe3b14f371a3d3fe6819a4` |
| Clear Night | Lanternfen, clear phase [0.55, 0.93) | 3,887 | `3b06302b3fa49d2b154387019135e0bba5932a25076f10a8701d4bf086cfe08f` |
| Vitrial Hush | Vitrial Steppe, clear phase [0.55, 0.93) | 2,141 | `99a78ae1e9555b74574a80957385e78fc71307490501b90616fa528c3ac56d3b` |
| Rain | Active rain under open sky | 2,803 | `93c1ecca5e733f994420cbfedaf64fc71ccffcc3a9e0670bfe11cfbffea5e896` |
| Under Stone | Active rain beneath real cover | 2,035 | `0f28461c356d4ef7b2d4813e80b2c93a77217e1780ff27e0799cadb4df302501` |

All five are exactly four seconds at 22,050 Hz, mono PCM16. The Kotlin host
tests check repeated output, periodic seams, and bounded amplitude. Open
readers can keep the previous complete cache file if the app verifies and
atomically replaces it; incomplete cache writes are never used as cues.
Under Stone and open rain require 24 consecutive completed gameplay-tick
observations before swapping while rain persists. Repeated or skipped clocks
cannot add evidence, and a quick doorway crossing does not restart the cue.
A clear-night transition between biomes likewise needs 24 completed
observations on the other side; rain, dusk silence and dawn keep precedence.
The active ambience does not stop solely because its replacement needs
to load. The app waits for readiness and current SCORE audio focus before
replacing the single stream; mute, pause, quiet requests and focus loss
still stop it immediately. This is not overlapping playback or a crossfade.
The measured peak is the generated data before Android playback gain.
These checks do not measure actual speakers, latency, or looping on a device.

The [Vitrial Hush WAV](evidence/genesis/vitrial-hush-generated.wav) is the direct
original oscillator output, not captured from Android. Render a new local
copy with:

```sh
gradle --offline :core:renderMoonwakeSample --args="VITRIAL_HUSH /tmp/vitrial-hush-new.wav"
```

A separate host regression actually walks from pristine seed −8 to the
Fen/Steppe boundary, using regular movement and jumps and no terrain or
inventory edits. It waits for clear night in both adjacent columns and
crosses each direction. The sound proposal changes at the exact boundary;
the admitted cue changes only after 24 completed ticks on that side. These
checks establish simulation timing and the unchanged save, not audio output
on Android.

A real clear-night trip that settles into the Steppe cue and then settles
back into the Fen cue earns the **Vitrial Road** Journal page during that
play session. It records observed travel and terrain, not whether a person
heard the score. Muting is not a penalty or a requirement. An unfinished
attempt resets on rain, daylight, a missing observed tick, or world
replacement. The route grants no item and does not change the save format.

### Read the same roof the score uses

Survey now reports dry, raining and exposed, or raining with overhead
terrain shelter. The panel reuses the exact weather/roof observation
already sampled for sound. It does not run a second sky query, infer a
forecast, or imply that a lamp or camp creates shelter or stops a strike.
It says the reading is not ready if the player cell, terrain revision,
world or fixed tick no longer matches the sample.

On actual seed 6, the existing earned route verified cover, exposure
one column away, and cover again in the same rain episode. Removing the
roof made the stale reading invalid at the same tick. A fresh read then
reported exposure; later clear weather was reported as dry. Copied
world, wrong cell and advanced-tick samples were rejected. This is a host
test and a packaged Android test, not an emulator or phone run.

### Source-sample headroom, final app checkpoint

The latest five original 4-second loops regenerated at 22,050 Hz mono PCM16
with their established hashes. The largest absolute sample was 3,887 in
Clear Night. Comparing each loop's last sample to its first gave wrap steps
of 157, 93, 48, 50, and 124 for Clear Night, Rain, First Color, Under Stone,
and Vitrial Hush respectively; each was no larger than that loop's biggest
interior adjacent-sample change. Silence is the Quiet state, not a WAV.

The offline `tests/host/AudioMixBound.kt` additionally checked the nine
cues and five loops against the actual configured four-stream limit and
same-channel effect gain (0.42). Using linear addition of source sample
peaks, four maximal effect streams or three effects plus one admitted
ambient stream stay at or below 0.686 of full scale. This bound assumes the
declared application gains and source samples; it is not a measurement of
Android mixing, resampling, hardware gain, focus behavior, other apps,
speaker output, or audibility.

Run the Kotlin/JVM fixture against the verified core classes with the
`app/src/main/java/com/shamelessabyss/vesperwake/GlassSound.kt` path
as its argument. The fixture reads the active stream count and gain from
that source rather than treating copied constants as new evidence.
