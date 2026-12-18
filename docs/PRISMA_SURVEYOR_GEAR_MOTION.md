# PRISMA — Surveyor held-gear motion

## Scope

This contribution animates the already-equipped pick or building material with the Surveyor's rendered stride and jump tuck. It is presentation-only: the existing viewport snapshot supplies the admitted movement/mining state, and no input, mining cadence, inventory, physics or save data changes.

`SurveyorGearMotion` is a small Android-free policy in `core`. It returns bounded local-space translation and rotation scalars, with no clock, retained phase, random source or per-frame pose allocation. The current Canvas painter applies those values around the hand anchor. Mining pose, reduced-motion/unadmitted animation and invalid numeric inputs remain static; handedness mirrors through the actor transform.

## Verification

- `:core:check` passed on the v0.0.2 baseline `ac78ab186a250c5e454f94292793ff145c5417d3`.
- The regression checks cover left/right stride symmetry, jumping tuck, the mining and reduced-motion gates, input bounds and malformed floats.
- `git diff --check` passed.

Android app compilation, instrumentation and handset rendering were not run locally because this sandbox has no Android SDK/device. Hosted PR checks should qualify Android compilation. The policy is portable to the future EIDOLITH renderer; it does not alter Ashlan's engine branches or claim that the renderer has migrated.
