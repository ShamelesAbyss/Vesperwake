# PRISMA — Rain surface impacts

This contribution adds a restrained splash mark to the existing native Canvas world renderer when rain reaches an exposed solid tile. It augments the existing rain streak and front shading; it does not add weather state, change rain simulation, or modify saved worlds.

## Admission and behavior

The renderer uses its already sampled `RainWindow` and `RasterIndex`: a splash is considered only for a tile whose top is exposed, whose viewport column is raining, and whose raster proves sky reach to that tile. The effect is further limited to the full cosmetic tier and disabled when reduced weather motion is enabled. Covered surfaces and caves do not receive rain impacts.

`RainSurfaceImpact` is an Android-free deterministic policy. It selects a sparse subset of world-coordinate tiles, phases their short splash over a 24-tick cycle, and returns one of five frames or `-1`. It uses no wall clock, retained state, random generator, per-event allocation, world reads, or simulation mutations. `RainSurfaceImpactPainter` draws three small strokes with a reusable `Paint`.

## Checks and limits

The existing weather motion check now verifies stable period, sparse selection, allowed frame range, explicit ineligibility, and extreme tick handling. Run `:core:check` from the repository root. `git diff --check` should also pass.

This is visual-only and does not claim a device performance or screenshot qualification. No Android SDK/device is available in this environment. The animation is intentionally omitted at lower cosmetic tiers and when reduced weather motion is requested; it does not create splash sounds or gameplay effects.
