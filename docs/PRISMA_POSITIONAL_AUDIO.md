# Positional Glassback warning cues

This focused contribution extends PR #65's existing native audio owner. Its PR is stacked on `manus/operation-prisma-ascension`, starting at `b8a861d0260aedcbd1844429ea8ab69629b749d9` and rebased onto the parent inventory fix `22cb5d7c3018d6dc83a4c62e7253bda8434635d7`. It does not replace Genesis's encounter, alter saves, or introduce a second mixer. Ashlan controls qualification, port order, integration and release.

## Confirmed encounter to one-shot sound

`Field` calls the existing authoritative `GlassbackEncounter.step` on `WorldLane`. Only its admitted `TELEGRAPH` event selects a spatial creature cue. `GlassbackAudio.telegraph` matches the warning's `enemyId` to the actual Glassback `Sighting`. The sound source is the creature's center, `(x + .5, ground - .5)`. `StrikeWarning.x/y` describe the player's attack-target cell and are deliberately not used as the source.

The worker captures source-minus-listener offsets before posting to the UI lane. The posted callback checks the existing active, menu and viewport fences. Missing sources are silent rather than assigned a fabricated position. Existing spoken warning/dodge/cover guidance remains. Guard, hit, exhaustion, player, UI and Echo cues keep their centered legacy APIs. Encounter cover/line-of-sight admission remains authoritative; no additional acoustic-occlusion or offscreen-creature system is claimed.

## Bounded balance and distance

`PositionalAudio.gains(dx, dy)` accepts world-tile offsets. Radial attenuation is `1 - hypot(dx, dy) / 12`; sounds at or beyond 12 tiles are silent. Horizontal balance reaches its full left/right extent at four tiles. Vertical displacement affects distance only. At the listener, the result is legacy unity `(1, 1)`. Mirrored horizontal positions swap the channels.

This is balance panning, not equal-power panning. Neither channel is boosted above its legacy level. Invalid or nonfinite offsets are silent, including a finite-input distance that overflows. Silent cues return before claiming focus, a SoundPool voice or a throttle slot. There is no HRTF, Doppler, ongoing emitter tracking or new audio asset.

`GlassSound.playAt` uses the existing SoundPool admission, cue throttle, six-effect limit, focus ownership, persisted SFX settings and noisy-route consent latch. Each live effect retains immutable left/right weights. Both initial playback and later fader/duck/route volume updates multiply those weights, so an update cannot recenter a playing positional effect. Existing `play` and `echo` use unity weights. Music and ambience are unchanged.

## Files and local regressions

| File | Responsibility |
|---|---|
| `core/.../PositionalAudio.kt` | Deterministic finite, bounded stereo weights and shared channel-gain multiplication. |
| `core/.../GlassbackAudio.kt` | Actual admitted warning-to-creature source lookup and immutable offsets. |
| `app/.../GlassSound.kt` | Existing native owner's spatial API and retained per-voice weights. |
| `app/.../MainActivity.kt` | Confirmed world-event callback and current-context admission. |
| `core/.../PositionalAudioChecks.kt` | Center, symmetry, cutoff, full pan, bounds, invalid values and gain-update math. |
| `core/.../GlassbackAudioChecks.kt` | Real encounter admission, target/source distinction, both sides, captured offsets and missing-source silence. |
| `core/.../SandboxChecks.kt` | Registers both checks in the existing regression entry point. |

Run the existing `:core:check` graph with the repository's supported JDK/Gradle/Kotlin versions. A core-only external Gradle settings harness can point at this worktree's `core` without configuring the Android app when the SDK is unavailable. It must not point at a sibling branch's core output.

App and instrumentation sources can be checked against the cached Android 15/API35-compatible classes with generated `R`/`BuildConfig` stubs. That check is source compilation, not an APK, lint result or device execution. The PR body records completed results for this contribution.

## Qualification and rollback

No ADB, handset access, CI completion or review wait is required to continue development. This milestone has no new audible emulator/device recording; the earlier host audio captures were silent. The unit tests establish source selection and gain math, not listening quality, stereo hardware routing or latency. No physical Tensor/foldable, sustained frame-rate or Unity claim is added.

Rollback removes the `Field` spatial callback and its confirmed-telegraph branch, then reverts `GlassSound`'s weights/API and the two core helpers/tests. The prior centered `CREATURE` mapping can be restored. There is no save, package, tile-ID, settings-schema, PCM or music migration. Production signing and publication workflows are untouched.
