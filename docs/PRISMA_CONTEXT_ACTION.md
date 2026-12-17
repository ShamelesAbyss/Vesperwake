# PRISMA: contextual right-stick mining default

## Scope and dependency

This focused follow-up builds on PR #76 (`manus/prisma-anywhere-sticks`, head `14631de41303b445f748d7f6c8ca289b18b6fa82`) and is intentionally separate. It targets that branch so the action behavior is reviewed only after full-half movement/aim ownership and UI touch precedence.

## Behavior change

New `ControlProfile` instances enable `autoMine` by default. When the player deliberately deflects the right stick beyond the existing aim dead zone, in Mine mode, that already-existing gameplay path now continuously requests the current legal mine target without requiring a separate Use-button hold. Settings retain an explicit aim-only/manual option via the existing auto-mine checkbox, now named "Auto-mine on right-stick deflection in Mine mode".

`ControlStore` uses the profile default only when the `auto_mine` preference is absent. A previously persisted `false` or `true` remains authoritative. Control settings remain separate from the world-save format.

This is not new combat and does not create a new weapon/tool registry. Build mode remains a different action path. The current `ToolRay` target selection and authoritative `Sandbox.workMine`/`reachable`/per-tick mining progression continue to govern legal target, reach, cadence, inventory capacity, edit limits, and terrain mutation. Existing dispatch guards still exclude a busy step action and require active aim at the player camera; gesture cancellation stops the aim signal.

## Validation and limitations

A core regression verifies the new-profile default, explicit manual override, and neutral touch/aim state. Run the core Gradle test graph and report the actual result in the PR description. App source compilation is also useful as a regression check for the persistence and settings-label change. No instrumentation or Android runtime behavior is claimed unless separately executed.
