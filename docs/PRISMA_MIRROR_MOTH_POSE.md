# PRISMA — Mirror Moth wing pose

## Scope

The existing Mirror Moth still uses the authoritative `MirrorMoths` world positions and shelter/orbit behavior. This change adds a stateless, renderer-neutral pose policy in `core`: paired wing spread/fold, slight body bank, and a restrained phase-driven vein shimmer. The current native painter consumes those scalars; it does not create new entities, affect visibility, alter weather behavior, or write saves.

Pose inputs are the existing normalized simulation-tick phase and resting/shelter state. Non-finite phase is normalized to the stable zero pose. Resting moths retain their original compact wing spread and -18-degree body posture. The policy uses scalar queries rather than per-frame pose objects so another renderer can reuse it without allocation per visible actor.

## Verification

- Baseline: v0.0.2 / `ac78ab186a250c5e454f94292793ff145c5417d3`.
- `:core:check` exercises pose periodicity, asymmetry, fold/tilt bounds, resting invariance and malformed phases, plus existing real-world moth placement, shelter and save/replay checks.
- `git diff --check` passed.

Android painter compilation and raster/device inspection were unavailable locally because the sandbox has no Android SDK/device. Hosted Android checks remain necessary. The shared pose policy is suitable for EIDOLITH adoption; this PR does not change Ashlan's engine branches or claim engine-rendered moths.
