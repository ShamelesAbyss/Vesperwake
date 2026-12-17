# Vesperwake — Operation PRISMA: Ascension contribution protocol

## Owners of the work

- **Manus:** Original art and animation, rendering and engine experiments, adaptive audio, and mobile control improvements. Work on an isolated `prisma/...` branch or a fork branch; submit independent, reviewable pull requests. Do not push to `main`, edit the Genesis release branch, merge, tag, publish, change visibility, or touch production signing. No maintainer access or signing secrets are needed.
- **Ash:** Architecture, review, Android qualification, integration, and release management. Only reviewed, tested changes can enter main. The owner alone approves production signing through the protected GitHub Actions release environment.
- **Genesis v0.0.1:** [PR #64](https://github.com/ShamelesAbyss/Vesperwake/pull/64) is a separate qualification track. It does not accept PRISMA features. Use current `main` as the initial contribution base, pin its SHA in the PR, and reconcile after the qualified release. Do not overwrite changes from the other track.

## Independent deliverables

1. **Look and atmosphere:** Bring one biome to life with original assets, fluid silhouettes, depth, lighting and reduced-motion alternatives. Submit actual before/after Android captures, asset provenance and frame-cost evidence.
2. **Thumb-first interaction:** Make upward movement-stick input an intentional, configurable jump and aiming-triggered mining deliberate and immediately cancelable. Test simultaneous thumbs, thresholds and hysteresis, menu/focus cancellation, folded/unfolded layouts, manual precision, and accidental-use prevention. Keep input and simulation changes separate from renderer migration.
3. **Sound and motion:** Submit original music/cues or properly attributed assets, scene-driven transitions, volume/mute behavior and in-device playback evidence. Check offline startup and memory/cpu impact. Never recreate a real person's voice.
4. **Engine comparison:** Unity/C#/IL2CPP and mesh-based sprites may be evaluated in an isolated, reversible prototype. Keep the working Kotlin/Canvas path, terrain generator and saves intact. Compare equivalent scenes and input on a fixed Android matrix. Do not present emulation as physical Tensor performance. No new paid services, asset-kit rights assumptions, or permanent engine switch without a verified benefit and approval where required.

## What every PR must show

- One clear scope, exact base/head IDs, changed boundaries, and commands to reproduce. Label theoretical, emulator and physical evidence separately. Report failures honestly.
- Exact APK and device/run identity, supported Android ABI/API, and real install/run tests for behavior. Include compact and wide/resized mode coverage; distinguish real hinge posture and physical Tensor G5/PowerVR tests from emulation.
- For rendering/engine changes, report frame-time distribution and sustained behavior rather than headline FPS, memory, APK size, startup, thermal/power measurements where available, dependency/license/asset notices, rollback and save compatibility. Do not claim gains without a matched baseline.
- Preserve the original memorial, authorship, Apache 2.0 license, offline functionality, and existing saves. Use copies for migration validation. Do not request or include private signing material, credentials, user data, unrelated work, or executable assets of unknown origin.
- CI and owner-signing remain distinct. A successful PR build is never a published release.

Open separate PRs for independent tracks rather than a single engine-conversion branch. Review comments may request smaller diffs, better evidence, or rejection where a change damages compatibility or architecture.
