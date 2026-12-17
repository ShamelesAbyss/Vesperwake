# PRISMA material footsteps

The existing 12-tick grounded horizontal tread now captures its material cue on the world lane immediately after physics. `FootstepAudio.cue(world)` reads the existing `Sandbox.groundedCell()` packed key, with signed x in the high word and y in the low word. It never edits world state, saves, terrain generation or physics.

Confirmed Moss and Earth contacts use `STEP_MOSS` and `STEP_EARTH`. Stone, natural ore, installed Lumen and Bedrock all use `STEP_STONE`; footsteps never identify hidden ore. Airborne queries return null. Ambiguous multi-column contact uses legacy `STEP` without guessing. The material mapping retains legacy `STEP` for AIR, although the contact API normally rejects AIR first.

All three appended cues have 2425 frames of original deterministic noise and damped low resonance. Existing enum ordinals, frame counts and synthesis branches are unchanged. No mining PCM is reused.

`GlassSound` remains the only native playback owner. All four tread cues share its existing STEP timestamp and 110 ms interval while loading and playing their actual cue IDs. Automatic all-cue warmup, PCM cache, six-effect limit, focus handling, private-output latch, saved mute and music remain unchanged. The posted tread callback reads only its captured cue and active/menu/viewport fences. Jump, landing and encounter fallbacks are untouched.

## Checks

`checkFootstepAudio()` is registered beside `checkAudio()`. It checks every tile mapping, negative packed coordinates, real seeded save fixtures, natural ore parity, post-physics contact, ambiguous contact, jumping, unchanged saves, append-only cue layout and the shared cooldown group. Existing audio checks still require deterministic distinct WAVs, bounded peaks, zero endpoints and pinned legacy PCM.

Validation uses an isolated offline core harness pointing only at this worktree's core. The native source harness compiles all app and instrumentation Kotlin with cached Android classes and generated R/BuildConfig stubs. Python host tests and `git diff --check` are also run. Evidence is under `/home/ubuntu/prisma-evidence/prisma-footsteps-*.log`.

Completed: the full 19-task core graph passed, including `MATERIAL_FOOTSTEPS_PASS` and unchanged all-cue/pinned PCM checks. Both native Kotlin source modules compiled. All 41 Python host tests passed, and `git diff --check` passed.

An independent comparison against the compiled baseline core matched every existing cue's WAV SHA-256 hash and length: all 21 legacy cues are byte-identical. Three new original WAV samples and their [fingerprint manifest](evidence/prisma-material-footsteps/manifest.json) are committed under `docs/evidence/prisma-material-footsteps/`. They are the exact output of `ChimeSynthesis.encode` for the three appended cues, not captured Android playback. The manifest records the synthesis-source fingerprint and all legacy WAV fingerprints. The procedural source and samples are original Apache-2.0 project work; no external recordings or codecs are used.

These are host checks, not an APK build or audible device proof. No ADB, SDK installation, license changes or production signing/workflow changes were performed. Ashlan retains independent integration and production release authority.

## Review and rollback

Base: PR #65 at `213c89b545f65a2b4b4bc54b8c2a120218317ed8`, branch `manus/prisma-material-footsteps`. Dependencies are the existing grounded-cell contact query and GlassSound; no new library or mixer is added. Integrate #65 first or port only this delta onto Ashlan's reconciled baseline. The implementation and regressions span:

- `app/src/main/java/com/shamelessabyss/vesperwake/GlassSound.kt`
- `app/src/main/java/com/shamelessabyss/vesperwake/MainActivity.kt`
- `core/src/main/kotlin/com/shamelessabyss/vesperwake/core/ChimeSynthesis.kt`
- `core/src/main/kotlin/com/shamelessabyss/vesperwake/core/FootstepAudio.kt`
- `core/src/test/kotlin/com/shamelessabyss/vesperwake/core/FootstepAudioChecks.kt`
- `core/src/test/kotlin/com/shamelessabyss/vesperwake/core/SandboxChecks.kt`
- `docs/PRISMA_MATERIAL_FOOTSTEPS.md`
- `docs/evidence/prisma-material-footsteps/`: three original cue WAVs and one JSON manifest.

The posted tread additionally checks window focus, current viewport playback and the captured worker lifecycle, preventing replay after rapid pause/resume. It never reads the worker world inside the post.

The GlassSound imports and `playWithRate` timestamp area overlap the positional-audio PR (#67). When combining them, retain #67's stereo weights, silent-offset rejection and weighted live-effect updates; use this PR's `group` for the interval and both `lastCue` accesses, while `sound` remains indexed by the actual cue. Neither PR is a runtime dependency of the other. Read-only `git apply --check` passes for #68, #69, #70 and #71 against this worktree; #67 requires text reconciliation. No other PR was applied or merged for these checks.

Rollback: revert this PR's commit as a unit. Legacy STEP then resumes at the original hook. No save migration or settings reset is required; unused generated cue cache files are harmless.
