# Moonwake: the first field score

Vesperwake's short instrumental loops are synthesized locally from original
oscillators. They contain no recorded voices, instruments, or third-party
samples. With sound enabled, the game selects one atmosphere from actual
simulation state: clear dawn uses **First Color**, clear late night uses its
lower register, and rain takes precedence over either. A proved roof selects
the softer **Under Stone** version of the rain score. Other phases are quiet.
Sound remains optional, with Android audio focus and the existing mute setting.

| Theme | Trigger | Peak PCM sample | Generated WAV SHA-256 |
| --- | --- | ---: | --- |
| First Color | Clear day phase [0, 0.14) | 2,203 | `bde35ab90fd5c78cd40a63472b00e07ad837e5bbcabe3b14f371a3d3fe6819a4` |
| Clear night | Clear day phase [0.55, 0.93) | 3,887 | `3b06302b3fa49d2b154387019135e0bba5932a25076f10a8701d4bf086cfe08f` |
| Rain | Active rain under open sky | 2,803 | `93c1ecca5e733f994420cbfedaf64fc71ccffcc3a9e0670bfe11cfbffea5e896` |
| Under Stone | Active rain beneath real cover | 2,035 | `0f28461c356d4ef7b2d4813e80b2c93a77217e1780ff27e0799cadb4df302501` |

All four are exactly four seconds at 22,050 Hz, mono PCM16. The Kotlin host
tests check repeated output, periodic seams, and bounded amplitude. Open
readers can keep the previous complete cache file if the app verifies and
atomically replaces it; incomplete cache writes are never used as cues.
Under Stone and open rain require 24 consecutive completed gameplay-tick
observations before swapping while rain persists. Repeated or skipped clocks
cannot add evidence, and a quick doorway crossing does not restart the cue.
The measured peak is the generated data before Android playback gain.
These checks do not measure actual speakers, latency, or looping on a device.
