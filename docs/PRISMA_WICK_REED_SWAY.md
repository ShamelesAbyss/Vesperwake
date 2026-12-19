# PRISMA — Lanternfen wick-reed sway

This contribution gives the existing decorative Lanternfen wick reeds a restrained breeze response in the real native Canvas renderer. It reuses the current generated natural reed candidates and mirrored artwork; it adds no new plant, item, hazard, light source, climate rule, or world state.

## Behavior and boundaries

`WickReedSway` is a pure core policy keyed by authoritative world ticks, tile coordinates, and existing reed variant. It produces a smooth periodic lean bounded to 5.5 degrees. The renderer passes the existing `canAnimateField` admission, so inactive/menu/reduced-motion contexts render the exact static pose. `WickReedPainter` rotates the existing silhouette around its base and keeps its current shape, palette, and scale.

The policy does not read or mutate simulation, weather, climate, saves, or inventory. Placement eligibility and visual selection remain owned by `FenSurface.reed` and the existing terrain/snapshot path.

## Verification and limits

The existing `checkWickReeds()` coverage now verifies the policy on naturally generated reed candidates, period repeatability, angle bounds, disabled/invalid-time static output, and unchanged encoded world bytes. Run `:core:check` and `git diff --check`.

This change is a native presentation contribution; no Android SDK, APK, instrumentation, physical-device animation, or frame-time qualification is claimed here. Ashlan retains integration and release authority.
