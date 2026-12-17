# Genesis reconciliation — engineering review record

The 11-file reconciliation is committed and incorporated into the pushed PR #65 head, `3d12e36999a7abdb60ab6ba6ec08bfe99404bb1d`. It combines PRISMA presentation, controls and audio with Genesis gameplay and save behavior. All eight Genesis workflow blobs are unchanged.

## Commit identity and ancestry

| Role | Exact commit |
|---|---|
| Genesis baseline | `e675c789413b652d4f16a1c7d3c0bec114a38472` |
| Original 11-conflict reconciliation | `73d9675639361fda10296315d337fe93006970a2` |
| Incoming PRISMA renderer/native-test corrections | `ad722f7aeee6d9e819cffebfda0a5aca3f1fbe6e` |
| Pushed reconciliation with final corrections | `3d12e36999a7abdb60ab6ba6ec08bfe99404bb1d` |

The original reconciliation has parents `ffee366b7b3741dd168d6cf6d4c5c32a6263d9d0` and the Genesis baseline. The pushed merge has parents `73d9675639361fda10296315d337fe93006970a2` and `ad722f7aeee6d9e819cffebfda0a5aca3f1fbe6e`. Read-only Git checks confirm that both Genesis and the incoming corrections are ancestors of the pushed head. At the reconciliation checkpoint the remote contribution ref pointed to that head and there were no unmerged paths. Subsequent Ashlan review corrections are recorded below and in PR #65.

## Original 11 conflicts and resolutions

| Conflicted file | Meaningful resolution |
|---|---|
| `app/build.gradle.kts` | Retained the distinct PRISMA preview identity/version and Genesis default version `0.0.1`. Release variants remain disabled for all four experimental flags, including the Genesis Vulkan probe. |
| `app/src/androidTest/java/com/shamelessabyss/vesperwake/GenesisSmoke.kt` | Combined PRISMA dispatch and runtime checks with the incoming Genesis scenarios. Kept explicit legacy manual-input setup. The final compact-HUD check requires the retained Tool control rather than rejecting it as obsolete chrome. |
| `app/src/main/java/com/shamelessabyss/vesperwake/ControlStore.kt` | Persisted stick-jump, hold-build-aim and reduced-weather settings together. Retained PRISMA opt-out wording and the Genesis visibility preset UI. |
| `app/src/main/java/com/shamelessabyss/vesperwake/FieldArt.kt` | Kept animated PRISMA atlas rendering with Genesis stride/vector fallback and held-gear presentation. Held gear also overlays the atlas player. |
| `app/src/main/java/com/shamelessabyss/vesperwake/GlassSound.kt` | Kept one native playback/focus owner, channel settings and the route-consent latch. Integrated Genesis one-time effect warmup and atomic effect-cache publication. Original Moonwake modes remain available through `score`. |
| `app/src/main/java/com/shamelessabyss/vesperwake/Hotbar.kt` | Combined Genesis independent focus treatment with PRISMA non-depleted pick treatment. |
| `app/src/main/java/com/shamelessabyss/vesperwake/MainActivity.kt` | Preserved Genesis menus, world/save/import handling, worker-owned menu/viewport gates, Workshop receipts and collision-aware encounters. Retained held-build targeting, Switchback, camp previews, Wisp leases, mining notices, wildlife and stride snapshots. Integrated PRISMA compact controls, panels, opt-outs, effect hooks, atlas batching and proof snapshots. Camp and Switchback arming reveal Use even with automatic mining enabled. The native Tool retains Genesis hold-build accessibility behavior. |
| `app/src/main/res/values/vesper_proof_ids.xml` | Retained PRISMA, build-target and Switchback proof IDs. |
| `core/src/main/kotlin/com/shamelessabyss/vesperwake/core/ChimeSynthesis.kt` | Combined cue sets while preserving the first five compatibility ordinals. Genesis CRAFT wins the overlapping definition, including its exact waveform and 7938-frame contract. Added Genesis lamp/home/way cues alongside PRISMA effects; original Genesis PCM hash checks pass. |
| `core/src/main/kotlin/com/shamelessabyss/vesperwake/core/ControlProfile.kt` | Kept PRISMA auto-mine and stick-jump defaults with Genesis hold-build-aim and weather-motion fields. |
| `core/src/test/kotlin/com/shamelessabyss/vesperwake/core/SandboxChecks.kt` | Runs both branches’ checks, including PRISMA input/atlas/audio and Genesis save, portable-save and Workshop checks. |

Two compatibility edits accompany the original resolution. `HomeToneChecks.kt` checks duration-derived focus hold across the combined cue set instead of assuming every non-home cue is shorter than 400 ms. It still pins the eight short Genesis cues to 400 ms and HOME_TONE to 465 ms, with its PCM hash unchanged. `AttachedAccessibilityFixture.kt` applies `checkNotNull` to the activity content root for the cached Android API classpath; attachment requirements are unchanged.

## Final renderer, accessibility and tooling corrections

Genesis `oreAppearance` is authoritative. MainActivity converts Genesis-hidden Lumen to Stone before atlas policy and cache processing. Vector material and ore glints obey the same decision. A separate immutable PRISMA visibility mask records actual `LightField` values and reaches the terrain cache without inventing light.

Genesis may show surface ore or installed lamps without PRISMA’s in-viewport lit-air witness. A direct visible-Lumen atlas overlay restores that material after the cached terrain pass, including at viewport cuts. It allocates no temporary bitmap and does not weaken the actual-light mask. PRISMA adjacency/light policy can neither reveal Genesis-hidden ore nor suppress Genesis-shown ore.

`TerrainSpritePainter.kt` is byte-identical to `ad722f7`. Its bounded bitmap builds and direct-atlas overflow fallback remain intact. The retained native Tool supports the opted-in long-press/accessibility hold-build action. Instrumentation permits and requires that control while preserving the `DrawnPrisma` contract, craft selectors, native audio service-hook test and complete 96×80 offscreen stress test.

The pushed merge also contains two explicit tooling fixes:

- `tools/run_prisma_emulator.sh` sets `ANDROID_AVD_HOME` to `${RUNNER_TEMP:?Hosted runner temporary directory required}/prisma-avd`. It creates the AVD with `--path "$avd_path"` and edits that same path’s `config.ini`, avoiding an assumed home-directory location. Hosted disposable-runner guards and refusal to accept SDK licenses remain intact.
- `tools/test_verify_apk.py` supplies the real `LAUNCHER` manifest fixture to PRISMA preview assertions. It preserves Genesis’s strict manifest/component validation rather than allowing an empty manifest or weakening production checks.

## Subsequent Ashlan review corrections

Ashlan’s review of `3d12e36` found that three integration paths still ORed the authorized touch request with `autoMine`. The correction removes that bypass from mutation, targeting/progress and refusal feedback. Controllers keep explicit trigger/Use authorization. Context synchronization disarms mining during camp/Switchback selection; returning to Mine under a held aim requires neutral/replant. The strengthened attached test uses a real second touchscreen pointer, then checks inventory, terrain epoch and mining progress over 24 simulation ticks. It repeats the boundary after a camp interaction and verifies deliberate re-aim changes terrain.

Spoken control hints use `TouchRoomNotice.worldHint`, preserving the low-dock warning across profile/focus refreshes. Attached native callback-order coverage is added. The worker’s stabilized admitted Moonwake cue is passed as a fifth callback argument into the sole native mixer. Original special-cue PCM, gains and stream keys are regression-tested; a native callback-to-current-MediaPlayer check observes preparation/playback without claiming audible output.

All 19 core tasks and 32 Python tool tests passed after these corrections. Root app/instrumentation source compilation passed. New hosted native qualification is still required for these later changes.

## Protected Genesis workflows

Git blob IDs match exactly between Genesis and the pushed head for all eight files below. The only workflow delta relative to Genesis is the separate added `.github/workflows/prisma-debug.yml`.

| Workflow under `.github/workflows/` | Unchanged Git blob ID |
|---|---|
| `android-field-pack.yml` | `a455d90fb9610175bb3679294a2fa7046779f93b` |
| `android-official.yml` | `8b8590f94bfeb9b21b428f9b12815742cd7fbe5b` |
| `android-side-preview.yml` | `c4900ce183a99b73374d9c2333e444f36669ffb0` |
| `android-steppe-pixels.yml` | `a77802137ca3368ad82aa8d109af13cba9bf7417` |
| `android-vulkan-probe.yml` | `7ec1d7faa9a4f474801f99a554b5543f36c12573` |
| `android-wsi-preview.yml` | `d494b45ec7d259daa665f8c4bc9ea1ce637aa4b7` |
| `android.yml` | `3160cd40d813f617ccb88d007eb1dde6fe86913a` |
| `vulkan-software.yml` | `7aa1813d68183751466d7e540f207b8f339b67ef` |

## Validation and qualification boundary

| Integrated evidence | Result and scope |
|---|---|
| Full core task graph | **PASS** — all 19 actionable tasks executed through `:core:check` using a core-only external settings harness pointing at the unchanged integrated core project. Includes LivingWorld, region/cave witnesses, ore visibility, collision, save/import/export, Workshop, pinned Genesis audio and PRISMA checks. |
| App and instrumentation Kotlin sources | **PASS** — both source modules compiled against cached Android 15/API35-compatible classes and AndroidX jars, with generated `R`/`BuildConfig` stubs. Compiler logs contain no diagnostics. This is source compilation, not APK packaging or device execution. |
| Python tools tests | **PASS** — all 32 integrated tests, including strict Genesis manifest/component validation and the PRISMA launcher-fixture correction. |
| Hosted CI at reconciliation `3d12e36` | **PASS** — APK/lint/test APK and compact/wide traces in [run 49980585397](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49980585397). The subsequent corrections need a new run. |
| Subsequent corrected native/device, performance and audible output | New native run pending; physical-device and audible-output qualification unavailable. |

Local validation records are `genesis-core-followup-check.log`, `genesis-source-followup-check.log` and `genesis-source-check/`, alongside this record. The source artifacts are `genesis-source-check/app.jar` and `genesis-source-check/test.jar`. These are recorded results; this document review did not rerun builds or tests.

The added stress test measures offscreen software-Canvas CPU submission time and process native heap, not display frame time or GPU duration. Qualification still requires revised compact/wide traces, valid live HWUI rows, sustained physical-device and thermal runs, actual headset/Bluetooth disconnect listening, mixed-stream audio checks and accessibility transitions. An integrated intermediate APK/runtime pass exists at `3d12e36`; it does not qualify the later review corrections. No sustained-FPS or audible-output success is claimed.

## Review relative to Genesis

Run these read-only commands from the repository root. The two-endpoint diff isolates the candidate’s changes relative to the selected Genesis baseline rather than comparing against older main:

```sh
GENESIS=e675c789413b652d4f16a1c7d3c0bec114a38472
RECONCILED=3d12e36999a7abdb60ab6ba6ec08bfe99404bb1d

git merge-base --is-ancestor "$GENESIS" "$RECONCILED"
git merge-base --is-ancestor ad722f7aeee6d9e819cffebfda0a5aca3f1fbe6e "$RECONCILED"
git show --no-patch --format=fuller 73d9675639361fda10296315d337fe93006970a2 "$RECONCILED"
git diff --stat "$GENESIS" "$RECONCILED"
git diff "$GENESIS" "$RECONCILED" -- app core tools
git diff --name-status "$GENESIS" "$RECONCILED" -- .github/workflows

# Every workflow already present in Genesis must have the same blob ID.
for path in $(git ls-tree -r --name-only "$GENESIS" -- .github/workflows); do
  test "$(git rev-parse "$GENESIS:$path")" = \
       "$(git rev-parse "$RECONCILED:$path")" || exit 1
done
```

## Rollback and authorization

Scope any rollback to PRISMA presentation, input and audio deltas relative to the owner-selected Genesis baseline. Do not blanket-revert these merges or remove Genesis gameplay, saves, resources or workflows. Atlas removal can restore vector rendering; audio cache files are disposable private data. No tile-ID or world-save migration needs reversing. Preserve explicit stored mute and valuable official installs.

The contribution-branch reconciliation does not authorize merging PR #65 or #66, enabling auto-merge, changing main, production signing, publication or releases. Ashlan retains integration and official qualification authority. Changes are delivered only through the contributor branch and PR; no production credentials or release jobs are used.
