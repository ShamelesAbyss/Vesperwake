# Prisma native audio

`GlassSound` is the sole native playback/focus authority. It owns six bounded SoundPool effect voices and separate music/ambience streaming layers. Each layer owns at most two MediaPlayer instances, including asynchronous preparation. Music never enters SoundPool.

All material is original deterministic synthesis, generated offline into the private app cache. There are no downloaded samples, paid services, network permissions or third-party recordings. Genesis’s pinned compatibility waveforms and Moonwake PCM remain unchanged; its exact CRAFT waveform wins the overlapping cue definition. Original project source and synthesis remain under the repository’s Apache-2.0 license.

## Activity ownership and settings

Construct one `GlassSound(this)` on main. Use `resume()` in `onResume`, `pause()` in `onPause`, and `close()` in `onDestroy`. Pause stops effects, releases stream voices and abandons focus. Route observation stays registered through pause and unregisters on close. No service, wake lock or background playback is added.

```kotlin
val initial = glass.readSettings()
glass.updateSettings(initial.copy(master=80, music=70, ambience=60, sfx=85))
glass.setVolume(AudioChannel.MUSIC, 50)
val enabled = glass.toggle()
```

`AudioSettings` contains an enable flag and integer Master/Music/Ambience/SFX percentages. Values clamp to 0–100 and channel gains multiply Master. The private `vesper_audio` preferences retain legacy `cues_enabled`. New installs default enabled at 80/70/60/85; an explicitly saved false remains false. Updates persist immediately and ramp native gain without reloading the world.

## Worker admission reaches the mixer

The real Field worker computes `Moonwake.atColumn(...)`, including rain shelter, then passes it through Genesis `ShelterScoreStability`. It captures that admitted enum with the environment callback. The audio/UI thread must not recompute admission from instantaneous weather or depth.

```kotlin
// Capture on the world lane; dispatch immutable values to the single native owner.
post { glass.environment(day, weather, underground, biome, admittedCue) }
// environment(Double, Weather, Boolean=false, Biome?=null, Moonwake?=null)
```

`AudioEnvironment` is immutable. Effective-environment dedup includes special admitted cues, so First Color dawn cannot be discarded merely because the coarse day theme stayed unchanged. `AudioMusic` describes one music key, gain and PCM encoder shared by selection and the native stream target.

| Admitted cue | Music | Ambience |
|---|---|---|
| FIRST_COLOR | Exact original Moonwake dawn PCM/gain | Field or cave, according to depth |
| UNDER_STONE | Exact original sheltered-rain PCM/gain | Cave |
| VITRIAL_HUSH | Exact original Steppe night PCM/gain | Night |
| RAIN | Original PRISMA rain, incorporating the Moonwake rain bed | Rain |
| CLEAR_NIGHT | Original PRISMA night, incorporating the Moonwake clear-night bed, regardless of depth | Night above ground; cave underground |
| QUIET | Original PRISMA day or cave music according to depth | Matching field or cave ambience |

An admitted clear-night cue never switches the music to an unrelated cave score solely because raw depth changed. Music and ambience are tested independently. Stabilized roof/open-rain admissions take precedence over raw depth flicker.

Four-argument callers without an admission retain the original PRISMA context API: underground takes priority, then rain, then day/night. Invalid phase selects silence. `score(Moonwake)` remains a compatible exact-original music API. Do not alternate legacy and environment dispatches; the most recent call owns the desired scene. Biome is accepted for compatibility; its admitted VITRIAL_HUSH carries the original distinct score, not a newly composed biome catalog.

## Confirmed events and bounded streams

Gameplay sends effects on confirmed jump/land/footstep, material mining, placement, crafting, UI, creature and Guard/encounter edges. `glass.mine(tile)` chooses the material cue. `event(AudioEvent)` is an optional mapping wrapper. Footsteps have a native 110-ms minimum; UI 70 ms; other effects 45 ms. Effects not yet loaded are skipped, never replayed later. Old effect handles are stopped at the six-voice bound.

PRISMA music phrases last sixteen seconds and ambience beds eight seconds. Original Moonwake phrases remain four seconds. Incoming/outgoing streams crossfade over roughly 800 ms; channel gains ramp over roughly 250 ms. Rapid scene changes invalidate stale preparation callbacks and release superseded voices. Platform WAV loops are not guaranteed sample-gapless on every decoder.

## Focus and route consent

Focus is requested only while foreground and enabled. Transient loss pauses streams at position and stops effects; foreground gain may resume them. Duck reduces active channels to 25%. Permanent loss prevents automatic focus reacquisition until a new foreground session or explicit resume action.

`ACTION_AUDIO_BECOMING_NOISY`, or removal of a wired/Bluetooth/BLE/USB private output, stops playback and latches the route gate even while paused. Pause/resume, stale focus gain, focus abandonment, volume changes, enable toggles and adding another output do not acknowledge the latch.

Only explicit foreground **Resume audio output** calls `resumeAudio()`. Background acknowledgement is ignored. This grants app playback consent, not selection of a physical output. Native instrumentation calls the actual internal `onPrivateOutputRemoved()` handler in both lifecycle orders. It checks the persistent block and explicit acknowledgement; it does not emulate physical Android route callback delivery or prove speaker silence.

## Tests and observed output

The full integrated core check runs `PrismaAudioChecks` with existing Moonwake/Genesis PCM pins. Regressions cover settings isolation, legacy mute, focus/routes, ramp bounds, voice policy, deterministic PCM and admitted stream key/gain/encoder contracts. They test dawn transitions within the same coarse day theme, exact 24-tick rain/roof admission, duplicate ticks and clear-night music/ambience separation under depth flicker.

Hosted checkpoint `2571d2b` passed APK/lint/test-APK and both compact/wide native traces in [run 49981737886](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49981737886). Its injected admitted-cue callback test waits for the existing MediaPlayer’s current key and `playing=true`, not just a requested target. It is a callback/preparation/player-state check, not actual shelter traversal or listening proof. Later review refinements require their own native cycle.

Intermediate `3d12e36` host monitor PCM was entirely silent. The emulator log reports `Failed to initialize PA context`. The next disposable runner explicitly shares the host PulseAudio server and selects the PA backend; that routing attempt is not an audible-output result. It neither exposes TCP audio nor relaxes authentication. PulseAudio’s documented [PULSE_SERVER override](https://manpages.ubuntu.com/manpages/noble/man5/pulse-client.conf.5.html) and the emulator’s captured `-help-audio` define the setup.

Physical listening is still required for balance, decoder loop seams, headset/Bluetooth disconnection, notification/call focus, clipping, latency and underruns. No physical Tensor, speaker-silence or audible-handset claim is made. Generated listening examples outside the APK are original synthesis samples, not device recordings.
