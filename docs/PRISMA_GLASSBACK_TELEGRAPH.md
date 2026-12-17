# Admitted Glassback warning animation

This independent graphics delta builds on PR #65 at `22cb5d7c3018d6dc83a4c62e7253bda8434635d7`. It does not depend on the positional-audio contribution in PR #67. Both are small stacked PRs against `manus/operation-prisma-ascension`; Ashlan controls port order, qualification, integration and release.

## Actual countdown, original silhouette

The existing Glassback painter already distinguishes warning from rest through three separate crest plates and a warm palette. This contribution keeps that original art, the fixed floor, body, feet and eye. During an admitted encounter warning, its matching creature's crest rises smoothly toward the actual strike. The extension changes only crest height, up to 18 percent. There is no blink, flashing color, shell translation or invented attack state.

`GlassbackTelegraph.extension` reads the published `StrikeWarning`, the current creature ID, simulation tick and interpolation fraction. It accepts only the matching warning inside the real `GlassbackEncounter.TELL` interval. A smoothstep curve maps elapsed warning time to a bounded 0–1 crest extension. There is no wall clock, new timer, mutable animation history or encounter advancement. Missing, expired, wrong-ID, pre-admission and invalid inputs return the original static silhouette. Extreme tick arithmetic is checked without overflowing.

`MainActivity` uses its existing `canAnimateField` admission. Reduced ambient motion, pause/menu, focus loss, stale lifecycle and viewport/menu revisions all select static geometry. Nonwarning art remains unchanged. Static warning crests and the existing spoken warning/target display remain visible, so reduced motion does not remove the warning signal. Motion is cosmetic; Guard, collision, release time, resolve and cover behavior are untouched.

## Native rendering and regression boundaries

`GlassbackPainter.draw` adds an optional `crestExtension = 0f`. Legacy callers and zero use the exact previous crest draw path. Only a nonzero warning crest enters a balanced save/scale/restore block. The original path is reused; no bitmap, path or geometry collection is allocated during live drawing. The body is drawn after restoring the transform.

`GlassbackTelegraphChecks` runs in the existing core graph. It starts an actual encounter and checks monotonic countdown progress, subframes, static/reduced-motion fallback, source identity, expiration, invalid values and extreme ticks. It also verifies that the observed encounter remains unchanged by presentation calls.

The existing detached `GlassbackPainterProof` retains every original assertion. New cases compare legacy/default, explicit zero, invalid extension and nonwarning pixel output; check clamp behavior and upward-only growth; retain body/floor/palette masks; and check save count, matrix and clip restoration. Those Android Bitmap assertions are source-compiled here, not executed in this SDK-free environment. No native screenshot or display-quality result is claimed.

Completed core and native source-check results are recorded in the PR body. Source checking uses this worktree's own core classes, cached Android 15/API35-compatible classes and generated R/BuildConfig stubs; it is not APK packaging, lint or device execution. No ADB, CI or review wait is requested.

## Integration and rollback

Changed production files are the core envelope, one painter and the existing wildlife render call. Tests add one core suite, one registration and additional detached painter assertions. No art asset, dependency, network service, package, setting, save, resource ID or workflow changes are needed.

Rollback restores the single original `glassbackPainter.draw` call, removes the optional crest branch, and removes the core helper/registration and added proof cases. No migration is required. The delta is separate from #67's encounter-audio hook; their MainActivity edits are in different sections, while their core checks are registered in separate encounter/audio sections to avoid an artificial registration conflict. Production signing and publication remain unchanged.
