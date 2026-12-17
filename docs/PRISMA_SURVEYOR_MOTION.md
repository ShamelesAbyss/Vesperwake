# Surveyor atlas motion admission

The player atlas now uses the same animation admission gate as the existing vector stride. Previously `FieldArt.surveyorAnimation` advanced its atlas frame on every draw even when the surrounding renderer had disabled cosmetic motion.

## Runtime behavior

`MainActivity` passes `canAnimateField` into `FieldArt`. That existing gate checks foreground activity, a playable viewport, window focus, a closed menu, system reduced motion, a non-saturated simulation clock, and matching menu/viewport/lifecycle snapshot revisions. No second lifecycle policy or simulation is introduced.

`SurveyorAnimation.frame` is a stateless core selector. With admission, it preserves the existing mining > airborne > walking > idle priority and exact `PrismaAtlas.animationFrame` cadence. Without admission, it selects the first existing frame of the actual pose: idle 0, walk 4, air 12, or mine 14. It does not retain a pose frame from an earlier context. The native entry point defaults to static unless its caller explicitly permits animation.

Actual player position, facing and gameplay continue to update normally. The change stops cosmetic atlas cycling; it does not freeze movement or replace the authoritative physics. Existing vector stride gating, held-gear rendering, atlas pixels, bounds, anchors, point filtering and terrain caches are unchanged.

## Files

- `MainActivity.kt`: pass the existing gate at the actual player draw call.
- `FieldArt.kt`: delegate frame selection and default to static.
- `SurveyorAnimation.kt`: pure, allocation-free frame policy.
- `SurveyorAnimationChecks.kt` and `PrismaAtlasChecks.kt`: regressions registered within the existing atlas checks.

The regression checks cover every movement/air/mining combination, stable static poses, exact legacy enabled timing, negative and extreme signed ticks, context-style enable/disable/re-enable sequences, valid atlas regions and unchanged saved worlds during a real seed-6 movement/jump trace. Original atlas assertions remain intact.

## Qualification

Local validation uses the full core check graph, compilation of the actual app and instrumentation Kotlin sources against cached API-35-compatible public Android classes with generated `R`/`BuildConfig` stubs, and the existing Python suite. Source compilation is not APK assembly, Android lint or instrumentation execution. No new Android runtime capture or physical-device qualification is included.

## Integration and rollback

This is a focused branch from PR #65 at `213c89b545f65a2b4b4bc54b8c2a120218317ed8`. Its PR targets `manus/operation-prisma-ascension` to keep the review diff small. Integrate the #65 foundation first, or apply only this focused patch to Ashlan's reconciled PRISMA baseline. It does not depend on the positional-audio, Glassback warning, terrain-buffer, controller-range or material-footstep follow-ons.

No package, save, tile ID, gameplay rule, original asset, dependency, workflow, signing or publication setting changes. Reverting this contribution restores the old atlas behavior without migration. Ashlan retains integration and production release authority.
