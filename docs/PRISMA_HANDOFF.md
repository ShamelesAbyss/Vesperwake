# PRISMA native gameplay handoff

PRISMA remains a Kotlin/Android Canvas experiment for Ashlan to qualify and port. It improves the existing game rather than replacing its simulation. PR #65 contains the coupled controls, HUD, sprites and audio work. PR #66 contains independent offline frame-evidence tooling. Neither PR authorizes a merge or official release.

Prepared by Manus AI, 17 December 2026 UTC.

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
| Pushed reconciliation + latest corrections | `3d12e36`, PR #65 |
| Independent analyzer head | `e433d50`, PR #66 |

Conflict reconciliation was pushed as `3d12e36999a7abdb60ab6ba6ec08bfe99404bb1d`; subsequent review corrections are recorded on PR #65. The repository had no published release or tag when inspected. Main remained at the qualified starting SHA during the reconciliation. Ashlan owns integration, official qualification, production signing and release. No credentials were read or used; no official workflow was dispatched. The contribution branch incorporates Ashlan’s baseline only to resolve the owner-requested conflicts. This is not approval to merge the combined branch into main.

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

Build mode never automatically spends inventory. Aim supplies a preview; Use remains deliberate. Camp and Switchback contexts reveal Use. Canceling those contexts synchronizes visibility and spoken hints. Spoken instructions describe the current manual/automatic settings and use the existing touch-room helper so low-dock warnings survive profile changes and focus callbacks.

The permanent eight-button wall is replaced with a compact equipment row, quick Guard and top-level Craft, Survey and Pause access. Pause contains controls, audio and diagnostics. The reconciliation retains Genesis’s Tool hold-build accessibility action. Guard and the Bell encounter are retained rather than replaced with invented combat. No new weapon inventory, ammunition or magic system is claimed.

## Original assets and bounded rendering

`tools/generate_prisma_atlas.py` creates original project-specific pixel assets. The terrain sheet contains 240 regions: five materials, 16 connection masks and three deterministic variants. The Surveyor has 18 frames covering idle, walk, air and mining. Tiles use 24-pixel source density and two-pixel extrusion. Point sampling and a common rounded destination lattice avoid filtered seams.

`PrismaAtlas` owns backend-neutral regions and connection rules. `SpriteAtlas` owns decoded Android bitmaps. `TerrainSpritePainter` owns the static-terrain cache on the UI lane. Exact descriptors invalidate changed tiles, neighbors, viewport coverage and visibility. Resident ownership is limited to 24 chunks and 4 MiB. At most two chunk bitmaps are built in one draw; unadmitted or exhausted-budget chunks draw directly from the atlas without temporary chunk bitmaps. Visible residents are protected before newcomers are admitted. Empty sky chunks cannot consume the admission prefix.

Hidden ore uses the same stone material, connectivity and location variant. Actual gameplay additionally supplies immutable light visibility. Genesis `oreAppearance` remains authoritative during reconciliation; exposed but unlit natural ore cannot become a purple atlas region or glint. The simulation’s tile IDs and mining contents remain unchanged. Decorative ridges, clouds and biome silhouettes are explicitly nonharvestable.

Existing creature presentation is retained, with some vector silhouettes still present. The new sprite pipeline does not claim a complete animated wildlife catalog, advanced water, mesh-based GPU terrain or URP lighting. New effects should follow measured cosmetic budgets, not expand the authoritative world silently. Asset provenance and extension instructions are in [PRISMA_ART.md](PRISMA_ART.md).

## Audio ownership and safety

`GlassSound` is the only native focus/playback authority. Short effects use a bounded SoundPool. Music and ambience use separate MediaPlayer streaming layers, each with at most two voices including preparation. Original day, night, cave and rain scores are generated offline into private cache files. Independent persisted Master, Music, Ambience and SFX controls apply gain ramps; scene changes crossfade. The world worker’s admitted Moonwake cue is forwarded into the adaptive mixer. FIRST_COLOR, UNDER_STONE and VITRIAL_HUSH retain exact original PCM; compatible rain/night retain PRISMA beds. Raw context is used only by callers without an admission. Biome is accepted by the environment API but does not yet select a separate composition.

New-player defaults are enabled at comfortable channel percentages. A stored legacy mute is retained. Original Moonwake waveforms remain available; Genesis’s pinned CRAFT waveform wins its overlapping cue during reconciliation. Core regressions pin admitted-cue stream keys, gains and encoded PCM, dawn changes inside the same day theme, and exact 24-tick shelter transitions. The first five compatibility cue ordinals are retained. The original ARCH and Moonwake hashes are pinned by tests.

Private-output removal latches playback off even while the Activity is paused. Background/resume, stale focus gain, volume changes and enable toggles do not clear that latch. Only explicit foreground **Resume audio output** acknowledges it. Route callbacks stay registered through pause and are removed on close. Playback itself remains foreground-gated. Instrumentation injects the actual service handler entry point to exercise lifecycle wiring; this is distinct from a real headset disconnect.

The first compact emulator output capture was silent: PCM peak 0 and RMS 0. The new path records host/emulator routing and media volume to diagnose capture. Source synthesis and a running MediaPlayer are not proof of audible output. Physical headset/Bluetooth routing, device listening, latency, underruns and gapless balance remain unqualified. Details and test boundaries are in [PRISMA_AUDIO.md](PRISMA_AUDIO.md).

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
| Latest review corrections | Full core passed again (19 tasks) and all 32 Python tests passed. Root app/instrumentation API35 source compile passed; final callback-to-player test and new native traces require hosted qualification. |
| Integrated Python tool tests | All 32 passed, preserving Genesis’s stricter manifest fixture and component validation. |
| Revised capture implementation | Collects raw HWUI, memory and audio diagnostics while the app is alive. An added 96×80 all-solid Android offscreen Canvas pan records per-redraw build bounds, CPU wall times and process native heap. |
| Independent frame analyzer | All 34 Python tests passed; Ashlan independently reproduced that result. |

The all-solid stress capture is explicitly an offscreen software Canvas test. Its wall time is CPU submission cost, not display frame time or GPU duration. Its native heap includes the process and display-list lifetimes; resident cache bytes are a separate counter. Real gameplay HWUI captures require valid rows and exact source/APK metadata before timing statistics are meaningful.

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

The new attached test selects Mine with a real second touchscreen pointer while aim is held. It checks unchanged inventory, terrain epoch and mining progress over 24 simulation ticks, then deliberate neutral/re-aim causes terrain change. It repeats the boundary after a camp Use interaction. A real attached callback-order test checks low-dock profile/focus warnings. A separate admitted-cue callback test uses the existing native owner and waits for actual MediaPlayer current-key/playing state; it is not listening proof.

Remaining qualification is explicit: these revised compact/wide native traces; valid live HWUI rows; sustained physical Tensor/foldable/hinge and thermal runs; actual headset and Bluetooth disconnect listening; mixed-stream clipping/latency/underruns; camp/Switchback accessibility transitions; and matched-scene frame, startup and memory comparisons. No sustained 60-FPS, physical Tensor optimization or complete game claim is made.

## References

[1]: https://unity.com/releases/unity-6 "Unity 6 supported releases"
[2]: https://docs.unity.com/en-us/engine/6000.7/manual/platform-specific/android/introducing/requirements-and-compatibility "Unity Android requirements and compatibility"
[3]: https://docs.unity.com/en-us/engine/6000.0/manual/platform-specific/cross-platform-features/unityasa-library "Unity as a Library limitations"
[4]: https://unity.com/legal/editor-terms-of-service/software "Unity Editor Software Terms, 16 November 2026"
