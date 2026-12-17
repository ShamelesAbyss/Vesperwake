# Prisma audio

`GlassSound` is the sole native playback authority. It owns six bounded `SoundPool` effect voices and two streaming layers: music and ambience. Each layer owns at most two `MediaPlayer` instances, including asynchronous preparation. Music never enters `SoundPool`.

All material is original deterministic synthesis, generated offline into the private app cache. There are no downloaded samples, paid services, network permissions, recordings, or third-party audio licenses. Existing STONE/LUMEN/PLACE/ECHO/ARCH ordinals and waveforms remain unchanged. Existing Moonwake enum, selection, gains, four-second compositions, and PCM remain unchanged.

## Activity integration

Construct one `GlassSound(this)` on the main thread. Keep existing `resume()` in `onResume`, `pause()` in `onPause`, and `close()` in `onDestroy`. `pause()` immediately stops effects, releases streams, and abandons focus. Route monitoring stays registered for this owner's lifetime, including while paused, and unregisters on `close()`. No service, wake lock, or background playback is used.

The settings API matches integer `SeekBar` percentages:

```kotlin
val initial: AudioSettings = glass.readSettings()
glass.updateSettings(initial.copy(master = 80, music = 70, ambience = 60, sfx = 85))
glass.setVolume(AudioChannel.MUSIC, 50)
// Global legacy enable button remains compatible:
val enabled: Boolean = glass.toggle()
```

`AudioSettings` fields are `enabled: Boolean` and `master/music/ambience/sfx: Int` (0–100). Inputs clamp to this range. Each channel multiplies master; muting music does not mute ambience or effects. The private `vesper_audio` preferences store `cues_enabled` and integer `master`, `music`, `ambience`, `sfx`. New installs default enabled with 80/70/60/85. An existing explicit `cues_enabled=false` stays false. Updates persist immediately through `SharedPreferences.apply()` and adjust native gains without reloading the world.

Send environment changes, including the initial environment after creating the field:

```kotlin
// day is normalized 0..<1. Cave takes priority over outdoor weather.
glass.environment(day, weather, underground, biome)
// Signature: environment(day: Double, weather: Weather,
//                        underground: Boolean = false, biome: Biome? = null)
// Alternative for a directly selected scene:
glass.setEnvironment(AudioEnvironment.from(day, weather, underground))
```

Replace the old `Moonwake.from`/`lastScore` dispatch with the environment dispatch, or retain `score(Moonwake)` for the exact old music only. Do not drive both APIs in alternating callbacks: the most recent one owns the desired scene. Biome is accepted for caller compatibility but currently does not alter the score. CLEAR weather selects day or night; RAIN selects an original weather score. Underground selects cave music and ambience. An invalid day value selects silence. Environment calls are idempotent and can safely be sent whenever the scene changes.

All public calls must run on main. Game-thread events should use the existing `post { ... }` pattern. A cue that is not yet loaded is skipped, never queued for later replay.

## Action cues

The first five enum values are retained in order. Appended values are EARTH, MOSS, STEP, JUMP, LAND, CRAFT, UI, UI_BACK, CREATURE, ATTACK, HIT, GUARD, DEFEAT.

| Confirmed gameplay event | API |
| --- | --- |
| Successful material mining | `glass.mine(tile)` or `play(EARTH/MOSS/STONE/LUMEN)` |
| Step while grounded and moving | `play(STEP)`; caller sets cadence, native minimum is 110 ms |
| Accepted jump, touchdown | `play(JUMP)`, `play(LAND)` |
| Successful crafting | `play(CRAFT)` |
| Confirm/open UI; back/close | `play(UI)`, `play(UI_BACK)` |
| Placement | Existing `play(PLACE)` |
| Creature proximity or vocalization | `play(CREATURE)` on a discrete event, not every update |
| Accepted attack, damage taken, successful guard | `play(ATTACK)`, `play(HIT)`, `play(GUARD)` |
| Defeat | `play(DEFEAT)` |
| Existing echo/chamber reveal | Existing `echo(tone)` / `play(ARCH)` |

The optional `event(AudioEvent)` wrapper maps FOOTSTEP, JUMP, LAND, CRAFT, UI_CONFIRM, UI_BACK, CREATURE, ATTACK, HURT, GUARD, DEFEAT and PLACE to those cues. The native effect cap is six. Other repeats are limited to 45 ms, with 70 ms for UI. Older live effects are stopped when the cap is reached. SFX are never resumed after a focus interruption.

## Streams and interruptions

Original music phrases last sixteen seconds and ambience beds eight seconds. The old Moonwake API streams its exact four-second WAV. Incoming and outgoing streams crossfade over roughly 800 ms. Channel changes ramp over roughly 250 ms. Rapid scene changes cancel stale preparation callbacks and release superseded voices.

The authority requests game audio focus only while foreground and enabled. A transient loss pauses streams at their playback position and stops effects. Focus gain resumes only while foreground. Duck requests reduce every active channel to 25%; gain restores the selected channel levels. Permanent loss prevents automatic reacquisition until a new foreground session or explicit `resumeAudio()`.

`ACTION_AUDIO_BECOMING_NOISY` stops playback and latches the route gate. Removal of a wired, Bluetooth, BLE, or USB private output conservatively applies the same block, even while the Activity is paused. Both disconnect-then-pause and pause-then-disconnect remain blocked after lifecycle `resume()`. Focus gain, focus abandonment, volume changes, and toggling enabled never acknowledge that latch. Adding another output does not acknowledge it either.

Only the explicit **Resume audio output** user action should call `resumeAudio()`. This acknowledges the route only while foreground, then allows normal focus acquisition if settings and the desired scene permit playback. A background acknowledgement is ignored. The policy gates app playback; it neither selects a physical output nor proves that a device speaker stayed silent. Receiver and device callbacks register at construction, retry registration on resume if needed, and unregister only on close.

## Checks and remaining device validation

`PrismaAudioChecks.run()` is a standalone core check object for the parent to wire into the shared check entry point. It verifies new-install/legacy-disabled preference policy, channel isolation, focus and noisy-route gates, ramp bounds, scene precedence, deterministic PCM, headers, loop endpoints, DC/peak bounds, appended ordinal compatibility, and the existing `checkAudio()` / `checkMoonwake()` contracts. Its top-level main is `com.shamelessabyss.vesperwake.core.PrismaAudioChecksKt`.

The route regressions cover disconnect → pause → resume and pause → disconnect → resume. Each verifies that abandonment, stale focus gain, a background acknowledgement, and repeated lifecycle transitions preserve the block. Only a foreground explicit acknowledgement permits a fresh focus request; playback still requires focus gain.

For native instrumentation without physical headphones, `GlassSound.onPrivateOutputRemoved()` is an internal main-thread entry point used by the real removal callback. A test can invoke it before or after `pause()`, call lifecycle `resume()`, and assert `diagnostics()` still reports `route blocked: true`. Change volume and toggle enabled off/on; the block must remain. Invoke `resumeAudio()` explicitly and assert the flag clears, then close the owner. This exercises the native event handler and policy wiring, not Android callback delivery, a physical disconnect, speaker silence, or audible playback. Registration delivery and actual output still need the device checks below.

Native Android compilation and core test outcomes are reported with the PR task. These checks do not prove audible device behavior. Physical-device listening is still needed for balance, seam quality, platform WAV loop gaps, Bluetooth/headphone route changes, focus interruptions, lifecycle pause/resume, and slider persistence. `MediaPlayer` looping is not guaranteed sample-gapless on every Android decoder. The melodies are deliberately short procedural phrases, not a studio soundtrack. The current world weather enum has CLEAR and RAIN; there is no invented snow/storm event. Gameplay cues require the parent-owned Activity wiring described above.

### Implementation validation

The route-latch review passed an isolated Kotlin 2.1.21 compile of the changed `AudioSettings.kt` and `PrismaAudioChecks.kt`, followed by `PrismaAudioChecksKt`. This used existing core main/test classes with test friend-path access. Both lifecycle event orderings and the existing PCM checks passed. No Gradle task, native instrumentation, or device listening was run for this scoped review; the merged Android build remains the parent's validation step.

The standalone `PrismaAudioChecksKt` run passed, including all eighteen distinct effects and the existing Moonwake checks. `:core:checkSandbox` also passed the existing sandbox regression suite. `GlassSound.kt` compiled with Kotlin 2.1.21 against the real Android 15 API jar supplied by the parent, after correcting nullable `AudioManager` registration. The full `:app:compileDebugKotlin` task was blocked by an unconfigured SDK location at this stage, so this is an API/source compile result rather than a packaged Android build. No emulator or physical-device audible verification was performed.

Four original sixteen-second WAV listening samples were generated outside the repository under `/home/ubuntu/prisma-evidence/audio/`: `prisma-day.wav`, `prisma-night.wav`, `prisma-cave.wav`, and `prisma-rain.wav`. These are the same synthesized music PCM used by the authority; they are not bundled APK assets.
