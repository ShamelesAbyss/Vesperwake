# Landing impact dynamics

A short drop now has a quieter landing sound than a fast fall. The original LAND waveform and pitch are unchanged. This is a presentation gain profile, not a fall-damage or impact-force model.

## Authoritative capture and playback

`Sandbox.verticalVelocity` is a read-only view of the existing private physics value, in tiles per tick. It adds no setter, serialized field, equation or simulation branch. The world worker captures it before `tick`, because the collision tick can reset velocity to zero. It then uses the existing airborne-to-grounded landing edge.

The posted callback holds only that captured number. It requires current activity, window focus, matching worker lifecycle, a playable matching viewport, and the original closed menu gate. It never queries the world on the UI thread and cannot replay a stale landing across those contexts.

`LandingAudio.gains` produces centered immutable weights. The quiet floor is 0.25 and the full-scale reference is 0.42 tiles/tick. A bounded quadratic profile makes the gain monotone between them. Negative or nonfinite observations are silent; finite speeds above the reference clamp to unity. No landing can exceed the previous fixed gain.

`GlassSound.land` reuses the #67 weighted-effect path. Its stored weights survive subsequent volume, focus-duck, route and fader updates. GlassSound remains the sole playback owner. Saved mute, persistent channel controls, the private-output consent latch, effect readiness, voice limit, cadence, original PCM and music are unchanged.

## Regression coverage

The new core checks cover centered finite bounds, monotonicity, zero/signed-zero, terminal and oversized speeds, invalid silence, volume/focus changes and a real seed-6 jump/landing trace. The getter is compared with the exact existing velocity bytes in the save. Observing it does not change the save, and the full trace remains byte-identical to an untouched control world. Existing assertions are retained.

Local validation uses the full 19-task isolated core graph, actual app and instrumentation Kotlin source compilation, the existing 41 Python tests and diff checks. Source compilation uses cached public Android classes and generated resource/build stubs; it is not APK assembly, lint or native execution. Audible playback is not qualified here.

## Files and integration

Native files are `MainActivity.kt` and `GlassSound.kt`. Core changes are the read-only query in `Sandbox.kt`, new `LandingAudio.kt` and `LandingAudioChecks.kt`, and registration beside the positional-audio checks in `SandboxChecks.kt`.

This branch starts from PR #67 at `66479402d78cf7a927d13cbaa4ec58931f602ea0` and targets `manus/prisma-positional-cues`. Integrate #65 and #67 first, or port this focused delta with the weighted-effect path to Ashlan's reconciled baseline. The flight-sprite contribution is independent. When combining with #72, retain both its material-footstep hook and this landing hook; the shared neighborhood may need text reconciliation.

No package, save schema, tile ID, original asset, dependency, setting default, workflow, signing or publication change is included. Revert this focused contribution to restore the fixed landing gain. No migration or settings reset is needed. Ashlan retains integration and production release authority.
