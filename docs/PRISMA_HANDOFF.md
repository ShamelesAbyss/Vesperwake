# PRISMA native gameplay handoff

PRISMA remains a Kotlin/Android Canvas experiment for Ashlan to qualify and port. It improves the existing game rather than replacing its simulation. PR #65 contains the coupled controls, HUD, sprites and audio work. PR #66 contains independent offline frame-evidence tooling. PR #67 adds confirmed positional cues; PR #68 adds an independently reviewable warning animation. Neither depends on the other, and both are stacked on the #65 foundation. No PR authorizes a merge or official release.

Technical checkpoint, 17 December 2026 UTC. The original branch record remains linked in the integration ledger.

## Contribution identities and authority

| Item | Exact identity |
|---|---|
| Qualified starting main | `07ba8ac29d82adff1b2a9da624eaaa1179876c52` |
| Successful starting Android run | [49763354405](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49763354405) |
| Initial PRISMA gameplay checkpoint | `c645852f291a628a79cb271e49194c89cea90dda` |
| Held-aim and contextual accessibility correction | `9eb6acc` |
| Headphone-route lifecycle correction | `ffee366b7b3741dd168d6cf6d4c5c32a6263d9d0` |
| Bounded terrain/lighting correction | `1027232` |
| Live diagnostics and license-refusing emulator provisioning | `ad722f7aeee6d9e819cffebfda0a5aca3f1fbe6e` |
| Ashlan baseline used for reconciliation | `e675c789413b652d4f16a1c7d3c0bec114a38472`, Genesis #64 |
| Original 11-conflict reconciliation | `73d9675` |
| Pushed reconciliation checkpoint | `3d12e36999a7abdb60ab6ba6ec08bfe99404bb1d`, PR #65 |
| Latest all-pass review checkpoint | `2571d2ba1f075b20014e9a17480953ebcaceddf9`, PR #65; [run 49981737886](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49981737886) |
| Review-code checkpoint | `ff298207a5df398187277b4fbca4c7140a439478`, PR #65; [run 49983053906](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49983053906), overall **FAILED** after secondary `prismaSwitchback` crashed |
| Latest code checkpoint | `22cb5d7c3018d6dc83a4c62e7253bda8434635d7`, PR #65; fail-closed package inventory, 41 SDK-free Python tests PASS |
| Independent analyzer head | `e2271e5bba9d805a2419fda3ad8e36a5f8e8dd4b`, PR #66 |
| Positional cue head | `66479402d78cf7a927d13cbaa4ec58931f602ea0`, PR #67; independent stacked delta over #65 |
| Warning-animation head | `163d6a71a77610fbed3bd433596a0aa89bd049c6`, PR #68; independent of #67 |

Conflict reconciliation was pushed as `3d12e36999a7abdb60ab6ba6ec08bfe99404bb1d`; review corrections through `2571d2ba1f075b20014e9a17480953ebcaceddf9` passed hosted APK/lint/test-APK and compact/wide traces. At `ff298207a5df398187277b4fbca4c7140a439478`, those build gates passed and both primary traces emitted `PRISMA_NATIVE_SMOKE_PASS`; the secondary Switchback crash made that run fail. Later runs identified and corrected the exact Canvas pixel fault, then exposed a stale Use text selector. `b8a861d0260aedcbd1844429ea8ab69629b749d9` fixes that selector and bounds device-loss handling; its actual app and instrumentation source compile PASS. `22cb5d7` adds successfully completed, nonempty, well-formed package inventory before any install, addressing Ashlan's next review. Native qualification of this latest code remains outstanding.

The owner's latest amendment requires sequential focused PRs without waiting for ADB, CI or review. No handset access or watcher is requested. Incoming Ashlan changes are handled at delivery checkpoints, then independent development resumes. A separate positional-effects contribution is delivered in [PR #67](https://github.com/ShamelesAbyss/Vesperwake/pull/67), head `66479402d78cf7a927d13cbaa4ec58931f602ea0`, based on the PR #65 audio foundation. Its full 19-task core, actual app/test source compile and all 41 Python tests PASS; listening remains unqualified. [PR #68](https://github.com/ShamelesAbyss/Vesperwake/pull/68) independently adds a draw-only crest envelope from the actual admitted warning, with reduced-motion/static fallback. Its full core graph, actual app/test source compile and 41 Python tests also PASS. The extended native Bitmap proof is source-compiled, not executed here. Production geometry and audio are tested in separate worktrees; no combined native runtime qualification is claimed. The final #68 test-registration follow-up reran the full 19-task core graph successfully (17 executed, two up-to-date). A read-only `git apply --check` proves the #67 patch applies cleanly to final #68 source; neither patch was applied or merged by that check.

The repository had no published release or tag when inspected. Main remained at the qualified starting SHA during the reconciliation. Ashlan owns integration, official qualification, production signing and release. No production signing credentials were read or used; no official workflow was dispatched. The contribution branch incorporates Ashlan’s baseline only to resolve the owner-requested conflicts. This is not approval to merge the combined branch into main.

The controlling owner directive and Ashlan’s GitHub review govern this contribution. No separately named PRISMA contribution-protocol file was present in the inspected remote Markdown/text trees. Genesis’s production workflow files are inherited unchanged, not redesigned by PRISMA.

## One simulation and explicit presentation ownership

```mermaid
flowchart TD
  Touch[Android touch / accessibility / external controls] --> Reducer[MobileInput + GestureJump]
  Reducer --> Intent[Immutable intent snapshots / bounded requests]
  Intent --> Lane[Single WorldLane simulation worker]
  Lane --> World[Existing Sandbox physics, terrain, mining, crafting, encounters]
  World --> Save[Existing versioned saves / Genesis world-slot and portable-save APIs]
  World --> Frame[Immutable visible raster, actual lights, actors and presentation state]
  Frame --> UI[Android UI / Canvas owner]
  UI --> Terrain[Original atlas + bounded dirty chunk bitmaps / direct atlas overflow]
  UI --> Layers[Parallax / actors / illumination / reticle / native HUD]
  World --> Events[Confirmed gameplay events and environment]
  Events --> Audio[GlassSound: sole focus and playback authority]
  Audio --> Pool[SoundPool: bounded short effects]
  Audio --> Streams[MediaPlayer: music and ambience streams]
```

Kotlin remains authoritative for seeded generation, collisions, legal mining cadence, inventory costs, encounters and saves. Presentation receives snapshots; it does not generate another world. UI input is canceled at panel, focus, layout and controller interruptions. Genesis’s newer worker-owned menu/viewport fences, Workshop receipts, imports, collision-aware encounter handling, camp and Switchback behavior remain the integration baseline.

The renderer is Android Canvas, not a new native Vulkan backend. Cached terrain bitmaps reduce repeated tile work where admitted. Overflow draws atlas regions directly. Hardware Canvas may batch internally, but the reported application bitmap/tile counts are not measured GPU draw calls.

## Controls and compact HUD

New-player defaults enable deliberate left-stick jumping and right-stick automatic pick mining. An upward or diagonal edge crosses a 0.60 jump threshold; rearming requires neutral/release or the 0.25 hysteresis boundary. The simulation’s grounded state is required, and an airborne edge cannot buffer a later landing jump.

Automatic mining requires a Mine-mode aim stick outside both the configured dead zone and a 0.35 radial threshold. Entering Mine, returning from a camp interaction, or enabling automatic mining under an already-deflected aim is fenced. Mutation, progress/target feedback and refusal accessibility consume the same authorized request; the previous integrated consumer bypass was removed. Controllers retain explicit trigger/Use admission. Returning to neutral or releasing and replanting the aim thumb rearms it. Manual Use remains an explicit opt-out. Stored `auto_mine=false` stays false; unrelated settings do not reset it.

Build mode never automatically spends inventory. Aim supplies a preview; Use remains deliberate. Camp and Switchback contexts reveal Use. Spoken instructions describe the current manual/automatic settings and use the existing touch-room helper so low-dock warnings survive profile changes and focus callbacks. The review code at `ff29820`, retained in `773d1c0`, refreshes mining/HUD mode and Use visibility after Switchback completion or cancellation. It also removes the generic description overwrite so reset immediately retains dynamic hints. Both primary native traces passed at `ff29820`, but the secondary Switchback crash leaves the combined follow-ups unqualified.

The permanent eight-button wall is replaced with a compact equipment row, quick Guard and top-level Craft, Survey and Pause access. Pause contains controls, audio and diagnostics. The reconciliation retains Genesis’s Tool hold-build accessibility action. Guard and the Bell encounter are retained rather than replaced with invented combat. No new weapon inventory, ammunition or magic system is claimed.

## Original assets and bounded rendering

`tools/generate_prisma_atlas.py` creates original project-specific pixel assets. The terrain sheet contains 240 regions: five materials, 16 connection masks and three deterministic variants. The Surveyor has 24 frames covering idle, walk, generic air, mining, rise, fall and one-shot landing (the original 18 remain pixel-identical). Tiles use 24-pixel source density and two-pixel extrusion. Point sampling and a common rounded destination lattice avoid filtered seams.

`PrismaAtlas` owns backend-neutral regions and connection rules. `SpriteAtlas` owns decoded Android bitmaps. `TerrainSpritePainter` owns the static-terrain cache on the UI lane. Exact descriptors invalidate changed tiles, neighbors, viewport coverage and visibility. Resident ownership is limited to 24 chunks and 4 MiB. At most two chunk bitmaps are built in one draw; unadmitted or exhausted-budget chunks draw directly from the atlas without temporary chunk bitmaps. Visible residents are protected before newcomers are admitted. Empty sky chunks cannot consume the admission prefix.

Hidden ore uses the same stone material, connectivity and location variant. Actual gameplay additionally supplies immutable light visibility. Genesis `oreAppearance` remains authoritative during reconciliation; exposed but unlit natural ore cannot become a purple atlas region or glint. The simulation’s tile IDs and mining contents remain unchanged. Decorative ridges, clouds and biome silhouettes are explicitly nonharvestable.

Vitrial Steppe splinter tufts now use a bounded, coordinate-stable lean from the authoritative world tick and draw interpolation. The field's existing current-context and reduced-motion gate keeps them static while stale, unfocused, menu-owned or accessibility-reduced frames are rendered. This is presentation-only; no wind simulation, harvest target, tile change, or save state is introduced.

The original Mosskipper vector uses alternating feet and a subtle body bob only while its existing world-snapshot slide is active; the Glassback now adds a distinct subtle scuttle-foot pose and travel-facing during its own confirmed slide. Both use the same motion frame for position and gait, with species-specific support checks: Mosskipper remains moss-only, while Glassback accepts moss, earth and stone. Idle, invalidated, stale, unsupported, non-wildlife and reduced-motion cases stay neutral; Glassback warning crest behavior and resting/warning defaults are unchanged. This contribution explicitly depends on PR #79's actual movement-derived Mosskipper gait and extends that implementation; it is not independently based on the prior presentation baseline. This remains a focused fauna pose, not a complete animated wildlife catalog. Advanced water, mesh-based GPU terrain and URP lighting remain unclaimed; runtime Canvas evidence is still needed. Asset provenance and extension instructions are in [PRISMA_ART.md](PRISMA_ART.md).

## Audio ownership and safety

`GlassSound` is the only native focus/playback authority. Short effects use a bounded SoundPool. Music and ambience use separate MediaPlayer streaming layers, each with at most two voices including preparation. Original day, night, cave and rain scores are generated offline into private cache files. Independent persisted Master, Music, Ambience and SFX controls apply gain ramps; scene changes crossfade. The world worker’s admitted Moonwake cue is forwarded into the adaptive mixer. FIRST_COLOR, UNDER_STONE and VITRIAL_HUSH retain exact original PCM; compatible rain/night retain PRISMA beds. Raw context is used only by callers without an admission. The authoritative world biome now selects a distinct deterministic 16-second original Lanternfen or Vitrial Steppe daytime score through the existing streaming/cache owner; missing biome data uses the original generic day score. Night, rain, cave and admitted Moonwake cues retain their prior priority. This is a procedural-PCM change; audible playback remains unqualified.

The review code at `ff29820`, retained unchanged in the core at `773d1c0`, keeps admitted CLEAR_NIGHT music on the PRISMA NIGHT stream even when raw depth enters a cave. Cave ambience changes independently. Its new regression reproduced the failure before the fix, then passed the full 19-task core graph. The `ff29820` primary traces passed, but its overall native run failed in the secondary Switchback scenario. Audible output remains unqualified.

New-player defaults are enabled at comfortable channel percentages. A stored legacy mute is retained. Original Moonwake waveforms remain available; Genesis’s pinned CRAFT waveform wins its overlapping cue during reconciliation. Core regressions pin admitted-cue stream keys, gains and encoded PCM, dawn changes inside the same day theme, and exact 24-tick shelter transitions. The first five compatibility cue ordinals are retained. The original ARCH and Moonwake hashes are pinned by tests.

Private-output removal latches playback off even while the Activity is paused. Background/resume, stale focus gain, volume changes and enable toggles do not clear that latch. Only explicit foreground **Resume audio output** acknowledges it. Route callbacks stay registered through pause and are removed on close. Playback itself remains foreground-gated. Instrumentation injects the actual service handler entry point to exercise lifecycle wiring; this is distinct from a real headset disconnect.

Actual host PCM from both `3d12e36` compact and wide captures is entirely zero: peak 0 and RMS 0. The host Pulse sink was suspended with no inputs, and the emulator reported `pulseaudio: Failed to initialize PA context`. The explicit existing-`PULSE_SERVER` / emulator `-audio pa` attempt ran at `ff29820`; its logs still reported `Could not init pa` and failure to initialize the PA context. Routing is not fixed, and no audible-output success is claimed. Source synthesis, AudioFlinger activity and MediaPlayer current-key/playing state are not audibility evidence. Physical headset/Bluetooth routing, device listening, latency, underruns and gapless balance remain unqualified. Details and test boundaries are in [PRISMA_AUDIO.md](PRISMA_AUDIO.md).

At `773d1c0`, `GlassSound.kt` restores the producer's `Sound:` diagnostics prefix for native SoundPool/MediaPlayer state. The existing clipboard test still requires `Sound:` and is unchanged; the correction does not weaken that test.

## Living World compatibility

The inspected `LivingWorldDescriptor`, `LivingWorldPlan`, RegionBlueprint, gallery and anomaly systems define bounded developer samplers. Tiny through Titanic describe aligned footprints, not selectable playable worlds. Glassblight/Hushwell and gallery witnesses must retain their diagnostic labels. PRISMA does not duplicate those samplers, change their version contracts, or claim that Titanic traversal and progression have shipped.

Genesis’s newer gameplay, resource, discovery and portable-save systems are preserved in the reconciliation. Legacy AIR/MOSS/EARTH/STONE/LUMEN/BEDROCK ordinal contracts remain intact. No release save migration is introduced by the atlas or audio settings.

## Reproduce the debug candidate

Use the repository’s supported JDK/Gradle and an already licensed Android SDK 35 installation. The initial candidate used Gradle 8.11.1, Kotlin 2.1.21 and AGP 8.9.3. Check the reconciled Gradle files for the exact current baseline before reproducing.

```sh
gradle --no-daemon -PvesperPrismaPreview=true \
  :core:check :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
python3 tools/generate_prisma_atlas.py --check
(cd tools && python3 -m unittest -v test_verify_apk.py)
```

The preview package is `com.shamelessabyss.vesperwake.preview.prisma`. It has a distinct label, debug signing and no release variant. Standard package/save paths stay unchanged. Preview flags are mutually exclusive. Do not install a standard debug build over a valuable existing official install. The CI coexistence test refuses preexisting packages on its disposable emulator before installing either package.

The dedicated `prisma-debug.yml` is PR-only and `contents: read`; it has no signing, secrets, publication or release step. `run_prisma_emulator.sh` never accepts SDK licenses. Missing agreements fail with closed stdin. The earlier inherited emulator wrapper was found to run automated license acceptance; it was removed from the new PRISMA workflow. Existing Ashlan workflows are not modified.

## Evidence and qualification ledger

### Exact secondary exception and glyph correction

The `773d1c0` wide invocation reached instrumentation startup and earned the canonical fixture before failing at `SwitchbackCanvasProof.kt:30`. The fresh crash buffer is empty because the assertion is now transported into the instrumentation result; the result preserves the full main-thread stack. Application initialization and save-fixture creation completed. The failed gate requires the blocked-X center to equal the exact opaque foreground color.

`BuildTargetPainter` gives only the blocked X a minimum two-pixel foreground stroke. This prevents its antialiased diagonal center from blending with the dark under-stroke at small tile sizes. Ready corners keep their original width and transparent center. The exact original Genesis Canvas proof is byte-identical. Hosted wide run 49989000523 at `c2b8ceabb13589dfd4916953acddfb611c0b7169` reached `switchback-native-detached-canvas-pass`, then failed the stale text-only Use selector. The `b8a861d` helper instead matches exact `contentDescription == "Use"` with the existing package, visibility, enabled, clickable and native ACTION_CLICK requirements. Canonical paid-save, pixel and spending gates remain intact.

Wide `773d1c0` and `c2b8cea` jobs passed the unchanged clipboard and Field Pack gates, including stable startup and post-Workshop dock checkpoints. Archived `773d1c0` compact passed clipboard and the initial Field Pack dock, then the device became unavailable and an ordinary ADB diagnostic blocked until cancellation. Its empty Field Pack crash file is a failed read, not clean crash evidence. Emulator ColorBuffer errors are retained, but no host OOM, exit or game/focus cause is established. No production focus/inset workaround was introduced. Ordinary ADB, recording and owned-child emulator shutdown are now bounded.

Ashlan's subsequent inventory review is fixed in `22cb5d7`: any failed, partial/nonzero, empty or malformed package inventory refuses installation and data reset. Exact standard/preview package matches also refuse. All nine mock-only ownership tests and all 41 integrated Python tests PASS; shell syntax and diff checks PASS. No real device operation was used for these tests.


| Evidence | Observed result and scope |
|---|---|
| Original baseline full core | Passed on exact qualified main. |
| Initial PRISMA full core | Passed, including deterministic 512-seed and long-replay/save/Bell gates. |
| Review corrections full core | Passed after input, route-latch, allocation-admission and light-mask regressions. |
| Genesis reconciliation full core | Passed complete integrated core task graph, including LivingWorld, portable saves, Workshop, collision, pinned audio and PRISMA checks. |
| Local app/instrumentation compile | Passed against Android 15/API35-compatible classes; source-only, not a local APK build. |
| Initial hosted APK/lint/test-APK build | Passed at `c645852`; real isolated debug APK produced. |
| First compact Prisma runtime | Passed natural seed 8 mining, real crafting, explicit lamp placement, diagonal jump with simultaneous aim, independent release, settings and authoritative save/reopen. Standard save stayed byte-identical. |
| First wide Prisma runtime | Failed initial renderer assertion: an empty sky prefix could consume cache admission. The bounded admission correction excludes empty chunks. Qualification of the revised wide trace is required. |
| First legacy smoke checks | Failed stale `Pick,` selector; corrected to actual `Mossbound pick,`. Bell native smoke and WSI checks passed. |
| Initial audio output capture | Real host monitor capture was entirely silent. No audible-emulator or handset claim. |
| Initial frame-stat dumps | Captured after instrumentation exit: `No process found`, zero valid rows. No performance metrics reported. |
| Corrected hosted build at `ad722f7` | APK, lint and test-APK build passed. Emulator provisioning failed at the assumed AVD path; explicit disposable path corrected in `3d12e36`. |
| Hosted integrated `3d12e36` APK/lint/test APK and compact/wide traces | PASS in [run 49980585397](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49980585397). Subsequent review found an input-consumer bypass not caught by the old timing assertion; passing this run does not qualify the new corrections. |
| Hosted review checkpoint `2571d2ba1f075b20014e9a17480953ebcaceddf9` | ALL PASS in [run 49981737886](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49981737886): APK, lint, test APK and compact/wide native traces. Covers the three authorized-input consumer fixes, touch-room hints and admitted-score callback wiring at that exact SHA. |
| Local validation through `2571d2b` | Full core passed (19 tasks), all 32 Python tests passed and root app/instrumentation API35 source compilation passed. Source compilation is not APK packaging or device execution. |
| Review code `ff298207a5df398187277b4fbca4c7140a439478` | [Run 49983053906](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49983053906): APK/lint/test APK **PASS**; compact and wide primary traces both emitted `PRISMA_NATIVE_SMOKE_PASS`. Secondary `prismaSwitchback` immediately reported `Process crashed`, instrumentation code `0`; overall **FAILED**. Downloaded APK checksums passed. |
| Source `773d1c0cc00ca9077ea2481bf9b41cb6115d52a2` | [Run 49984696808](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49984696808): APK/lint/test APK PASS. Wide primary, unchanged clipboard and Field Pack gates PASS; Switchback reports the exact `SwitchbackCanvasProof.kt:30` blocked-X pixel exception. Compact remained in progress when the bounded 30-minute watcher expired; it is unqualified. Local app/test source and all 32 Python tests PASS. |
| FieldPack diagnostic history | Run [49981738475](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49981738475) at `2571d2b` failed the initial launch's `waitForStableDock`, before any modal. The older `ff29820` FieldPack run [49983053739](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49983053739) was still running when last checked at 05:34 UTC; no pass/fail result is assigned. |
| Integrated Python tool tests | All 41 passed, including nine mock ownership/inventory refusals and Genesis’s strict manifest/component validation. |
| Live `3d12e36` evidence | Genuine in-process HWUI rows, memory and audio diagnostics captured while the app was alive. Compact/wide timing results appear below; both host PCM captures are silent. |
| Revised offscreen capture implementation | A 96×80 all-solid Android offscreen Canvas pan records per-redraw build bounds, CPU wall times and process native heap. |
| Independent frame analyzer, PR #66 | All 34 Python tests passed; Ashlan independently reproduced that result. Head `e2271e5bba9d805a2419fda3ad8e36a5f8e8dd4b` adds genuine `3d12e36` compact/wide raw captures, SHA-verified basename JSON and `docs/FRAME_EVIDENCE_WORKED_EXAMPLE.md`. It has no game/runtime dependency. |

### Genuine live HWUI evidence at `3d12e36`

These captures belong to [run 49980585397](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49980585397), not to the later review candidate. The Android 15 x86_64 emulator used SwiftShader, not physical Tensor hardware. Compact was 540×1200 at density 210; wide was 1000×820 at density 160.

| Trace | Candidate rows | Accepted / rejected | p50 (ms) | p95 (ms) | p99 (ms) |
|---|---:|---:|---:|---:|---:|
| Compact | 120 | 117 / 3 | 175.763594 | 306.511177 | 342.826880 |
| Wide | 120 | 116 / 4 | 164.192612 | 220.046100 | 280.458266 |

Rejected rows had backward timestamps; there were no duplicate or structural-row issues. Every accepted row exceeded the analytical 60-Hz budget. These HWUI intervals are not presented FPS or GPU durations, and no comparable matched-scene baseline exists. The capture retained recent bounded gameplay/settings history rather than a controlled benchmark reset. The analyzer leaves 1% low FPS null by design.

The all-solid stress capture is explicitly an offscreen software Canvas test. Its wall time is CPU submission cost, not display frame time or GPU duration. Its native heap includes the process and display-list lifetimes; resident cache bytes are a separate counter. The wide capture observed at most two bitmap builds and 3,538,944 tracked cache bytes. These bounded-allocation results do not establish a display-performance pass.

The `3d12e36` isolated debug APK was 3,200,848 bytes with SHA-256 `fa658618280e29bb3a62aa8ecbddae0e4d14d35bd7e5063590431cb10ae75f97`. Both compact and wide standard-package saves remained byte-identical before/after, at 74 bytes each. PR #66 preserves the real capture and analysis worked example independently of PR #65.

Initial APK provenance: 2,821,659 bytes; SHA-256 `2b7840e3954d7a828f2f21f050d172c0dfbbe77e3626479f64becea88819cc44`. This identifies the first checkpoint only, not a later reconciliation APK. Raw video/screenshots/PCM and package verification JSON belong to [run 49978204499](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/49978204499). The original baseline and new compact screenshots differ in seed/position/lighting and action trace. They support a visual inspection, not a controlled rendering-performance comparison.

## Unity evaluation checkpoint

**Recommendation: continue route C, the native candidate, and defer Unity integration.** The environment has no licensed Unity Editor, Android module or physical Android test device. No Unity activation, account obligation, proprietary download or license acceptance was performed. Ashlan explicitly did not approve Unity integration in this draft.

Unity’s current release page lists 6.7 LTS. Its Android documentation specifies API 26+, Vulkan or GLES 3.1/3.2, URP support and no supported Android emulator qualification. ASTC fallback and 16-KiB-compatible native dependencies require explicit device/build validation.[1] [2]

Route A is technically plausible as a full-screen Unity-as-a-Library presentation over the existing Kotlin authority. It is not a drop-in Android View. It requires one Unity runtime, lifecycle/focus ownership and immutable batched scene exchange rather than JNI calls per tile. Unity documents retained unloaded runtime memory of 80–180 MB; that is a vendor estimate, not a Vesperwake measurement.[3]

Route B would replace application presentation ownership and add save/behavior equivalence work. It has no evidence-backed advantage here and is not selected. No Unity C#, IL2CPP, package overhead, startup or transfer-cost benchmark is claimed. A future authorized experiment must use a fixed seeded scene, the same input trace and matched physical-device workload; Unity should own its graphics device/swapchain.

Unity is proprietary. Original Vesperwake code/art remain project source; an embedded runtime and its distribution notices would be separately licensed. Current terms distinguish Personal eligibility, client/service-provider finances, seats and automated/agentic build access. Eligibility and legitimate CI access have not been established for this project.[4] A proprietary runtime is unsuitable for a fully open-source build target without a separate distribution decision; F-Droid acceptance must be checked before adoption. No restricted SDK/runtime is committed.

## Integration, rollback and remaining qualification

The owner requested resolution against Genesis after Ashlan identified 11 content conflicts. The conflict resolutions preserve the newer Genesis generator, gameplay, save/import, menus, Workshop receipts, collision and ore rules. They combine PRISMA’s presentation and controls without choosing either entire MainActivity wholesale. Genesis’s eight workflow files remain byte-identical. See [PRISMA_RECONCILIATION.md](PRISMA_RECONCILIATION.md) for exact files and decisions.

PR #66 can be reviewed independently; it does not depend on the game branch. For PR #65, Ashlan should qualify/port the resolved deltas after her official-release checkpoint, as stated in her review. The contributor will not merge either PR, enable auto-merge or publish a release. The reconciliation contains Genesis ancestry; it is not an instruction to land all of Genesis through the contributor PR.

Rollback should revert only PRISMA presentation/input/audio deltas relative to the selected Genesis baseline, not revert Ashlan’s gameplay or saves. Audio cache files are disposable private data; settings retain explicit mute. Atlas removal can restore the vector renderer. No tile-ID or world-save migration needs reversing. Never uninstall a valuable official package merely to test the preview.

The attached test qualified at `2571d2b` selects Mine with a real second touchscreen pointer while aim is held. It checks inventory, terrain epoch and mining progress, then checks that deliberate neutral/re-aim causes terrain change. It repeats the boundary after a camp Use interaction. Later review found that timing windows must begin after the observed Mine/camp transition, not before it; the review code at `ff29820`, retained in `773d1c0`, moves those anchors accordingly.

The `prismaSwitchback` scenario performs a real paid Switchback step while preserving the canonical paid-fixture journal assertion. It checks held aim across 24 post-transition simulation ticks, then releases/reacquires aim and requires actual mining of `placedStone`. The review code refreshes mining/HUD mode and Use rearming on completion/cancellation, selects Tool by content description, and checks dynamic reset/focus hints immediately without a helper refresh. The separate admitted-cue callback test observes the existing native owner's MediaPlayer current-key/playing state. It tests wiring, not actual shelter/clock admission or listening. The historical `ff29820` crash was isolated at `773d1c0` to the exact foreground-pixel assertion; the unchanged native proof subsequently passed at `c2b8cea`, as recorded above.

The three-file correction at `773d1c0` keeps every Switchback Canvas proof assertion and its execution on the main thread. `runOnMainSync` captures a `Result`; `getOrThrow()` on the instrumentation thread lets the outer catch report the exact exception instead of losing it to main-process death. Entry, before-painter and after-painter checkpoints are added. The earlier runner did not collect post-secondary logcat.

`smoke_prisma.sh` preserves primary evidence/save capture before clearing only the verified owned preview package. Switchback, clipboard and FieldPack now run independently, each with fresh `pm clear` and a fresh crash-buffer clear (`-b crash -c`). After each case, the runner dumps both crash (`-b crash -d`) and all buffers (`-b all -d`). Each case must supply its own pass marker, instrumentation code `-1` and command status `0`; failures aggregate after all cases and audio JSON rather than short-circuiting. Standard-package byte comparison is unchanged.

The dock helper retains all focus, attachment, inset and geometry predicates, the 1.5-second stability requirement and the 100-sample bound at 70-ms intervals. It now reports surface/window focus, attachment, insets, size, pane and tray-top state on timeout. The only known historical FieldPack failure is the initial dock wait in run 49981738475, before modal interaction. The `ff29820` FieldPack run was still running at the last check; no production dock or modal fault is established.

The requested producer compatibility, exact exception capture, glyph correction, semantic Use selector and fail-closed inventory corrections are preserved. Development continues through separate focused PRs, without waiting for hosted results or requesting handset ADB. Broader qualification remains deferred: sustained physical Tensor/foldable/hinge and thermal runs, actual headset/Bluetooth disconnect listening, mixed-stream clipping/latency/underruns, accessibility transitions and matched-scene frame/startup/memory comparisons. The explicit Pulse attempt at `ff29820` still failed. Valid live HWUI rows exist for `3d12e36`, with every accepted interval over the 60-Hz budget. No sustained 60-FPS, audible-output, physical Tensor optimization or complete game claim is made.

## References

[1]: https://unity.com/releases/unity-6 "Unity 6 supported releases"
[2]: https://docs.unity.com/en-us/engine/6000.7/manual/platform-specific/android/introducing/requirements-and-compatibility "Unity Android requirements and compatibility"
[3]: https://docs.unity.com/en-us/engine/6000.0/manual/platform-specific/cross-platform-features/unityasa-library "Unity as a Library limitations"
[4]: https://unity.com/legal/editor-terms-of-service/software "Unity Editor Software Terms, 16 November 2026"
