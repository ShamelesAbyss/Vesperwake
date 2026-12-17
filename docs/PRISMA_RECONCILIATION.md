# Genesis reconciliation — engineering review record

The 11-file reconciliation is committed at `3d12e36999a7abdb60ab6ba6ec08bfe99404bb1d` and retained in PR #65. `2571d2ba1f075b20014e9a17480953ebcaceddf9` remains the latest all-pass native checkpoint. Later corrections isolated the Switchback pixel exception, passed the unchanged Canvas proof at `c2b8cea`, and corrected the stale Use text selector at `b8a861d`. Current code is `22cb5d7c3018d6dc83a4c62e7253bda8434635d7`: fail-closed package inventory, all 41 Python tests PASS, latest unchanged app/test source compile PASS at `b8a861d`; native qualification of the latest corrections is outstanding. The reconciliation combines PRISMA presentation, controls and audio with Genesis gameplay and save behavior. All eight workflow comparisons below are against the selected Genesis `e675c78` baseline, not a claim to incorporate newer Genesis work.

At the 06:25 UTC checkpoint, Genesis head was `89f6875498b9d6a08e8fb8f5311145858a1a2f87`. Its five commits after `e675c78` change native tests, runner diagnostics and two Genesis workflow files, not runtime/core gameplay. Ashlan's branch is untouched. These incoming test and workflow changes are not silently copied into this contribution; Ashlan retains port/integration authority. The owner requires sequential focused PRs without waiting for ADB, CI or review. Positional effects are separately delivered in [PR #67](https://github.com/ShamelesAbyss/Vesperwake/pull/67), head `66479402d78cf7a927d13cbaa4ec58931f602ea0`, stacked on the PR #65 audio foundation.

## Commit identity and ancestry

| Role | Exact commit |
|---|---|
| Genesis baseline | `e675c789413b652d4f16a1c7d3c0bec114a38472` |
| Original 11-conflict reconciliation | `73d9675639361fda10296315d337fe93006970a2` |
| Incoming PRISMA renderer/native-test corrections | `ad722f7aeee6d9e819cffebfda0a5aca3f1fbe6e` |
| Pushed reconciliation checkpoint | `3d12e36999a7abdb60ab6ba6ec08bfe99404bb1d` |
| Latest all-pass review checkpoint | `2571d2ba1f075b20014e9a17480953ebcaceddf9` |
| Review-code checkpoint; overall native run failed | `ff298207a5df398187277b4fbca4c7140a439478` |
| Latest code checkpoint; native qualification outstanding | `22cb5d7c3018d6dc83a4c62e7253bda8434635d7` |
| Independent PR #66 analyzer and real-capture worked example | `e2271e5bba9d805a2419fda3ad8e36a5f8e8dd4b` |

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

These corrections are committed at `2571d2ba1f075b20014e9a17480953ebcaceddf9`. All 19 core tasks and 32 Python tool tests passed, and root app/instrumentation source compilation passed. Hosted [run 49981737886](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49981737886) is ALL PASS for APK, lint, test APK and compact/wide native traces at that exact SHA.

### Review code at `ff298207a5df398187277b4fbca4c7140a439478`

Ashlan's next review identified gaps beyond the passing `2571d2b` trace. The following changes are committed in the review code at `ff29820` and retained in latest source `773d1c0`:

- **Switchback state and Use rearming:** Completion and cancellation refresh actions, synchronize HUD mining mode and restore contextual Use visibility. Mining admission follows an engaged Switchback lease rather than merely a preview.
- **Real Switchback regression:** The new `prismaSwitchback` scenario performs a paid step and preserves the legacy fixture's exact canonical paid-save journal assertion. It holds aim for 24 ticks after the observed transition, then releases/reacquires and requires actual mining of `placedStone`. It runs separately after the original PRISMA evidence/save copy, clearing only the verified disposable preview package; standard-package saves remain protected.
- **Timing and accessibility assertions:** Held-input fences start after actual Mine-mode admission or the completed camp transition. Tool is selected by content description rather than label text. Reset retains dynamic hints immediately, and focus/reset checks no longer depend on a helper refresh masking stale descriptions.
- **Admitted CLEAR_NIGHT:** Music remains on PRISMA NIGHT even when raw depth enters a cave; cave ambience changes independently. The regression failed before the fix, then the full 19-task core graph passed. App and instrumentation source compilation also passed.
- **Audio-routing attempt:** The emulator wrapper explicitly passes the existing `PULSE_SERVER`, selects `-audio pa` and records host-audio diagnostics. The attempt ran at `ff29820`, but logs still reported `Could not init pa` and failure to initialize the PA context. Routing is not fixed, and no audible-output success is claimed. No authentication relaxation, TCP exposure, cookie access or license acceptance is introduced.

Hosted [run 49983053906](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49983053906) passed APK/lint/test-APK builds. Compact and wide primary traces both emitted `PRISMA_NATIVE_SMOKE_PASS`. The new secondary `prismaSwitchback` immediately reported `Process crashed` with instrumentation code `0`; the overall run **FAILED**. Downloaded APK checksums passed. The old runner did not collect post-secondary logcat, so the exact Canvas assertion is not known. `SwitchbackCanvasProof.kt:30`, the exact foreground-pixel check, is an unproven suspect, not an established cause. No assertion should be relaxed on that suspicion.

The admitted-cue native test observes current-key/playing state through the actual MediaPlayer owner. It checks callback wiring, not real shelter/clock admission or audibility.

### Three-file correction at `773d1c0cc00ca9077ea2481bf9b41cb6115d52a2`

The latest source changes only `GlassSound.kt`, `GenesisSmoke.kt` and `smoke_prisma.sh` relative to `ff29820`. Its native cycle is **PENDING** as of 05:34 UTC. Local app and instrumentation source compilation passed against API35-compatible classes; this is not APK packaging or device execution. All 32 Python tests passed, as did shell syntax and diff checks. The 19-task core and atlas checks retain their prior **PASS** at `ff29820`; core and atlas are unchanged by this correction.

- **Restore the diagnostics producer:** `GlassSound.kt` restores `Sound:` for native SoundPool/MediaPlayer diagnostics. The existing clipboard test still requires `Sound:` and is unchanged.
- **Transport the exact Switchback exception:** Every Canvas proof assertion and its execution remain on the main thread. `runOnMainSync` now captures a `Result`; `getOrThrow()` on the instrumentation thread lets the outer catch report the exact exception instead of main-process death. Entry, before-painter and after-painter checkpoints are added. The completed wide job now identifies the exact failing assertion at `SwitchbackCanvasProof.kt:30`; see the following correction record.
- **Preserve strict independent cases:** `smoke_prisma.sh` preserves primary evidence and the save copy before clearing only the verified owned preview package. Switchback, clipboard and FieldPack run independently, each with fresh `pm clear` and crash-buffer clear (`-b crash -c`). Each case is followed by crash (`-b crash -d`) and all-buffer (`-b all -d`) dumps. Each must have its own pass marker, instrumentation code `-1` and command status `0`. Failures aggregate after all cases and audio JSON rather than short-circuiting. Standard-package byte comparison remains unchanged.
- **Expose dock state without changing gates:** All focus, attachment, inset and geometry predicates remain, including 1.5 seconds of stability and the 100-sample bound at 70-ms intervals. Timeout output adds surface/window focus, attachment, insets, size, pane and tray-top state.

FieldPack run [49981738475](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49981738475) at `2571d2b` failed the initial launch's `waitForStableDock`, before any modal. That is the only known historical FieldPack failure. The older `ff29820` FieldPack run [49983053739](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49983053739) was still running when last checked at 05:34 UTC; no pass/fail result is assigned. No production dock or modal fault is proven. Immediate work remains limited to `Sound:` diagnostics, the exact secondary Switchback crash and FieldPack focus/insets/geometry.

### Exact secondary exception and glyph correction

The `773d1c0` wide invocation reached instrumentation startup and earned the canonical fixture before failing at `SwitchbackCanvasProof.kt:30`. The fresh crash buffer is empty because the assertion is now transported into the instrumentation result; the result preserves the full main-thread stack. Application initialization and save-fixture creation completed. The failed gate requires the blocked-X center to equal the exact opaque foreground color.

`BuildTargetPainter` now gives only the blocked X a minimum two-pixel foreground stroke. This prevents its antialiased diagonal center from blending with the dark under-stroke at small tile sizes. Ready corners keep their original width and transparent center. The exact pixel assertion and every existing painter proof remain unchanged. App and instrumentation source compilation passed; the corrected glyph still requires its own native cycle.

Wide `773d1c0` and `c2b8cea` jobs passed the unchanged clipboard and Field Pack gates, including stable startup and post-Workshop dock checkpoints. Archived `773d1c0` compact passed clipboard and its initial Field Pack dock, then the device became unavailable and a diagnostic read blocked until cancellation. The empty Field Pack crash file is a failed read, not clean crash evidence. Emulator ColorBuffer errors do not establish a host OOM, focus or application cause. No production focus/inset workaround was introduced.

### Completed native proof and semantic Use correction

Hosted wide run 49989000523 at `c2b8ceabb13589dfd4916953acddfb611c0b7169` reached `switchback-native-detached-canvas-pass`. The original Genesis `SwitchbackCanvasProof.kt` remains byte-identical. The next failure was `No visible control: Use`: the helper searched text, while the compact native button exposes exact contentDescription `Use`. `b8a861d0260aedcbd1844429ea8ab69629b749d9` corrects only that selector, retaining package, visibility, enabled, clickable, native ACTION_CLICK, canonical paid-save, pixel and spending gates. App and instrumentation source compilation PASS at that exact code.

`b8a861d` also bounds ordinary ADB calls, recording and owned-child emulator shutdown. Four negative mock ownership checks passed. Ashlan's next review identified a failed-package-query ambiguity; `22cb5d7` now requires successful, nonempty, well-formed `pm list packages` before interpreting exact package absence as permission to install. Five additional failure cases prove that nonzero/offline, partial+nonzero, empty-success, malformed-success and partly valid/corrupt inventories cannot install or reset data. All nine ownership cases and all 41 integrated Python tests PASS; shell/diff checks PASS. No real device operation or CI wait was required.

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
| App and instrumentation Kotlin sources through `2571d2b` | **PASS** — both source modules compiled against cached Android 15/API35-compatible classes and AndroidX jars, with generated `R`/`BuildConfig` stubs. Compiler logs contain no diagnostics. This is source compilation, not APK packaging or device execution. |
| Python tools tests | **PASS** — all 41 integrated tests, including nine mock ownership/inventory refusals, strict Genesis manifest/component validation and the launcher-fixture correction. |
| Hosted CI at reconciliation `3d12e36` | **PASS** — APK/lint/test APK and compact/wide traces in [run 49980585397](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49980585397). Genuine live HWUI and silent host PCM captures belong to this checkpoint. |
| Hosted CI at `2571d2ba1f075b20014e9a17480953ebcaceddf9` | **ALL PASS** — APK, lint, test APK and compact/wide native traces in [run 49981737886](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49981737886). Later review follow-ups are outside this run's scope. |
| Hosted CI at review code `ff298207a5df398187277b4fbca4c7140a439478` | [Run 49983053906](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49983053906): APK/lint/test APK **PASS** and both primary compact/wide `PRISMA_NATIVE_SMOKE_PASS`. Secondary `prismaSwitchback` immediately reported `Process crashed`, instrumentation code `0`; overall **FAILED**. |
| Source `773d1c0cc00ca9077ea2481bf9b41cb6115d52a2` | [Run 49984696808](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49984696808): APK/lint/test APK PASS. Wide primary, unchanged clipboard and Field Pack gates PASS; Switchback reports the exact `SwitchbackCanvasProof.kt:30` blocked-X pixel exception. Compact remained in progress when the bounded 30-minute watcher expired; it is unqualified. Local app/test source and all 32 Python tests PASS. |
| FieldPack | The known `2571d2b` run 49981738475 failed initial `waitForStableDock` before modal interaction. The older `ff29820` run 49983053739 was still running at the last check; no pass/fail result is assigned. |
| Independent PR #66 | All 34 Python tests passed. Head `e2271e5bba9d805a2419fda3ad8e36a5f8e8dd4b` includes real `3d12e36` compact/wide raw framestats, SHA-verified basename JSON and `docs/FRAME_EVIDENCE_WORKED_EXAMPLE.md`; no game/runtime dependency. |
| Physical-device and audible output | Unqualified. Both actual `3d12e36` host PCM captures contain only zero samples. The explicit Pulse attempt at `ff29820` still failed PA initialization; routing is not fixed. |

Earlier local validation records are `genesis-core-followup-check.log`, `genesis-source-followup-check.log` and `genesis-source-check/`, alongside this record. The source artifacts are `genesis-source-check/app.jar` and `genesis-source-check/test.jar`. Evidence under `/home/ubuntu/prisma-evidence/` includes `prisma-review-source-final.log` for the `2571d2b` source pass and `prisma-clear-night-full-core.log` for the CLEAR_NIGHT core pass retained through `ff29820`. The latest local results are in `prisma-specific-failures-source.log` and `prisma-specific-failures-python.log`. Downloaded `ff29820` evidence is under `/home/ubuntu/prisma-evidence/ff29820/`. These are recorded results; this document review did not rerun builds or tests.

### Genuine live HWUI and audio at `3d12e36`

Live captures came from the Android 15 x86_64 SwiftShader emulator in run 49980585397, not a physical Tensor device. Compact was 540×1200 at density 210; wide was 1000×820 at density 160. The isolated debug APK was 3,200,848 bytes, SHA-256 `fa658618280e29bb3a62aa8ecbddae0e4d14d35bd7e5063590431cb10ae75f97`. Both standard-package before/after saves remained byte-identical at 74 bytes.

| Live HWUI trace | Candidate rows | Accepted / rejected | p50 (ms) | p95 (ms) | p99 (ms) |
|---|---:|---:|---:|---:|---:|
| Compact | 120 | 117 / 3 | 175.763594 | 306.511177 | 342.826880 |
| Wide | 120 | 116 / 4 | 164.192612 | 220.046100 | 280.458266 |

Rejections were backward-timestamp rows; no duplicate or structural-row issues were found. Every accepted interval exceeds the analytical 60-Hz budget. These intervals are not presented FPS or GPU durations, and there is no comparable matched-scene baseline. Recent bounded gameplay/settings history was retained rather than a controlled benchmark reset. The analyzer leaves 1% low FPS null by design.

The separate 96×80 all-solid stress test measures offscreen software-Canvas CPU submission time and process native heap, not display frame time or GPU duration. The wide trace observed at most two bitmap builds and 3,538,944 tracked cache bytes. Its process native heap reached 57,242,512 bytes. Post-warm CPU wall p50/p95/p99 were 12.784981/57.122080/127.120802 ms; these are not display or GPU measurements.

Compact host audio contained 1,250,219 stereo frames at 44,100 Hz; wide contained 1,102,484 frames. Both captures have peak 0 and RMS 0, independently confirmed as all-zero PCM. The Pulse sink was suspended with no inputs, and the emulator reported `pulseaudio: Failed to initialize PA context`. MediaPlayer current state and AudioFlinger activity do not establish audibility. Explicit `PULSE_SERVER` plus `-audio pa` was attempted at `ff29820` and still produced `Could not init pa` / failed PA-context initialization. Routing remains unfixed; there is no audible-output claim.

The specific compatibility, exception-capture, glyph, semantic Use and inventory corrections are preserved; latest native qualification remains outstanding. Development continues through focused PRs without waiting for ADB, CI or review. Sustained physical-device/thermal runs, headset/Bluetooth disconnect listening, mixed-stream audio and broader accessibility checks remain deferred qualification. Valid live HWUI rows exist for `3d12e36`; they do not qualify later code. No sustained-FPS or audible-output success is claimed. Continue native route C; Unity remains blocked without a licensed Editor/Android module and physical-device qualification. No Unity build or activation was performed or authorized.

## Review relative to Genesis

Run these read-only commands from the repository root to review the original reconciliation checkpoint. The two-endpoint diff isolates its changes relative to the selected Genesis baseline rather than comparing against older main. The latest all-pass checkpoint is `2571d2ba1f075b20014e9a17480953ebcaceddf9`. Later corrections and their exact evidence boundaries are recorded above; the latest code is `22cb5d7c3018d6dc83a4c62e7253bda8434635d7`:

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
