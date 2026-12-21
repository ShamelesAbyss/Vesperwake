# The World Remembers · production ledger

The game tree is the integration point. All listed Vesperwake source commits are ancestors of this review branch. Reproduce with `git merge-base --is-ancestor <sha> HEAD`. Source ancestry and player proof are separate columns.

| Source | Game path and scope | Evidence and boundary |
| --- | --- | --- |
| main `fa5860387d3f0bfaeb8900810e3aa83c39c7dc67` | Stable links, v0.0.3 archive, earlier Classic Road and opt-in Continental | Preserved at the Roots merge. The public package remains on its published SHA. |
| #173 `08dc83aea4aabd35db8bba448c76b4e57de85b0f` | Road battle and accessibility through WaterRoad and RoadAccessibility | Inherited via Ruin Trails. The Classic encounter retains its original flow. |
| #175 `197b96601d7ca7f654abb837d80278b04e3b45e8` | Terrain-aware waterworks vocabulary in the authored Road | Retained once. Deep Country calls select_waterworks instead of placing the scripted Road. |
| #176 `b4a7fb3e8ccdd0afffc05a84070ac832f824f3d2` | Controls and modal cancellation instrumentation | Engineering tests only. Gameplay controls use the same geometry as accessibility. |
| #177 `5acecb11aa5dda48e9f796fc2c302a91e74a2cab` | Ruin Trails and TRL1 through Field and the native landmark encoder | Legacy V1 route evidence predates the new terrain. Recheck rare sites on V2. |
| AG M3 `c22ca193296ee70058dafce9fb0de1582ed56266` and IV `c2f449e15d8abf938fd25b5c00c846e27f0529e9` | VSPR mineral tool and stock records, terrain identity, About | Deep Country flint, depletion and knife tier used by the river journey. No regeneration of older saves. |
| #178 `6bedf183f0744b61ac1de17ab2437a0eef7bd91e` | Wild history, encounters and relics through wild_frame and wild_use | Android Reed Regent and Chime. Two longer Ascension orders in host tests. Full Android boss coverage pending. |
| AG #179 `3e29a5eb54d66975b4355fed11c329416663b1ff` and Deep Country `e97f40155abeaab4f40c79da24b4d392c5a83c6a` | WorldPlan, RiverChannel and RESONANCE | Present but not session-owned at handoff. The first production test failed on an empty river page. Leat now drives the saved channel, actual edits, lamp and grates. The earlier AG binary was not used to build this game. |
| #180 `66c0972e411d0d1d97178da93c48f041ad197507` | Grove, Drift, Hearth, currency, pack recovery and placements | Android harvest, timber sale, excavated wall, cave-in, recovery and fitted lamp. Advanced economy and construction remain incomplete. |
| Join `36eaf064d6aff2f6c9b813793759e8bfc33ac5b4` | Single merge of #179 and #180 | Both parents retained. Do not restack earlier previews. |
| `3632ef66978087eea72772b4ea33df4a6e00e616` | RRT1 workshop, Kit, home diversion and equipment ownership | Tiny 40101 played on the x86_64 Android test twin. One world across ten save legs, including a retried crossing. |
| `0b2f37e91edf9f771ab2ef258a14e0b9b3fe6246` | Habitat visitors, sworn Heroes, exposed flint and one spatial water voice | Emulator 40202 Dry Engine after QA upgrade and 40303 sworn succession. Native and JVM probes separately cover the roster. |

## After the join

Main merged [#181](https://github.com/ShamelesAbyss/Vesperwake/pull/181) at `80326484b7746cc0082db62ae024c113b5a9c7c4`. Its tree matches `1a38b6910659c48ed0c7cb414dff6be2b45d2b0c`. [#182](https://github.com/ShamelesAbyss/Vesperwake/pull/182) starts on that merge with no second copy of the previous feature branches.

- `4b959f9e` defers binding the Vulkan window until Android supplies its size. A coalesced resize updates both attach and resume. The hosted Linux baseline passed before this change, so it cannot demonstrate a Windows host crash fix.
- `f23d5dcb` scopes additional wind-belt trees to supported V2 islands. `c620fcad` derives a cabin from the existing journal. `7181603d` extends the belt. `a4148a70` changes hunt timing, counters, relic effects and the sixth victory.
- `e68b23fd` adds a search view over a Rust snapshot. `524c2d1b` withholds ground calls while the supporting sand is moving. In an inactive WLD1 frame word 20 is then −1. Active duel radius is unchanged.
- `d1be7cfe` adds four presentation variants of rear panel 18 in the strata window. Values 19 through 22 encode ordinary, home, warm and warm home. Rust checks the three bays and open headroom. Foreground CPU command 10 emits at most three complete gables with 88 reserved quads each, after reserving the rest of the foreground. It emits solids on binding 0 and adds no texture or shader binding. Damaged panels retain the plain boards.
- `5cff54bc` records the three signed holdouts in the host suite. The Android 35 journey uses a fresh install, three numbered slots and no inventory, terrain or save injection. Android 37 ATD is a separate display test. For hosted jobs match the merge tree in `source.txt` to the branch tree before comparing with local binaries.

## Separate EIDOLITH repository

Read-only review of the three PR change manifests compared file blob IDs with the game tree. No external checkout or repository was edited.

- [#1 Continental](https://github.com/ShamelesAbyss/EIDOLITH/pull/1) at `2c383eb3788c2542c59826b0728c246c41228841` shares exact genesis, stream, population, region_store, scheduling and terrain blobs. The game uses its VesperWorld and runtime_v2 wrappers. The standalone v1 host wrapper, atlas and survey tools are separate.
- [#2 Living Landscapes](https://github.com/ShamelesAbyss/EIDOLITH/pull/2) at `f45ca116ff3838677eb2aefc28e83c7679a94583` has a different terrain contract. Its render snapshot, character extension and standalone compute reference are absent. The game emits bounded LUMEN batches from WorldPlan, GENESIS and the existing atlas. Shader bindings remain unchanged. Parity remains unverified.
- [#3 Discovery Gap](https://github.com/ShamelesAbyss/EIDOLITH/pull/3) at `5ac9b195bf75831039d4d87334fd42c10cc62034` changes the population algorithm. The standalone discovery oracle and client are absent. Deep Country uses its existing reservations and route probes. Importing a new distribution into a saved terrain version requires explicit versioning and migration work.

## December 21 reconciliation and compact display

Main remained at `80326484b7746cc0082db62ae024c113b5a9c7c4`. GitHub recorded four merges (#176, #177, #179 and #181) and 17 closures around that merge. The closed #170, #172, #173, #175, #178 and #180 heads are ancestors of this main. The other eleven heads below are outside that history. They are retained for comparison. Do not infer gameplay coverage from a closed PR.

| Historical Vesperwake heads | Disposition |
| --- | --- |
| #86 `251e46c5`, #90 `7ffce283`, #91 `87c42b9b`, #92 `3e4a99e7`, #93 `7540afea` | Isolated JNI lab and Strata fixtures. Current Android calls the v2 runtime and renders LUMEN. Old lab targets and their camera and timing evidence remain separate. |
| #96 `eee97844`, #97 `a28aecd3`, #100 `a264ecea` | Prior wide viewport and launcher preview tests. Current tests operate through the player picker, active field and actual Android windows. Older transfer experiments remain separate. |
| #149 `ffe2c6c7`, #151 `c7b0f832`, #152 `95acb1d7` | EWS1, ANGLE and Kotlin scene cache work depends on an older producer. Current rendering uses the Rust viewport, Vulkan and bounded native batches. The Kotlin CaveLight raster has its own lineage at `436a6a3b`. Performance equivalence with those experiments is unverified. |

[Android 37 before](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/50775172319) captured a black display and a populated SurfaceView at the same world switch. [After the window change](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/50777095161), the same slim image displayed the field on all 15 changes across three sizes. Android 37 and later finish the outgoing singleTop activity and start a new window on successful slot activation. Resizing alone keeps the current field. The slim image omits the Android overlay in its captures. Use the full image for evaluating dialogs and controls. The separate upgrade job exercises the merged Preview 08 QA identity with disposable data. Production certificate continuity and physical fold behavior remain independent checks.

## Shared interfaces

Rust owns every mutation. The Android Field requests a 28-word page and sends back the live session and revision. RRT1 selects Grove 1, Dig 2, Market 3, River 4, Kit 5, Camp 6 and the equipment index 7. Selector 31 is private oath metadata. Nearby tree and soil windows keep their previous selectors. River uses 190–209. Kit uses 210–214 and 225–229. Camp uses 215–224. Index verbs 230–254 move only the existing belt cursor. The index holds its own revision, highlighted ID and 25 rows of recipe status, quantity, equipped bit and active sibling. Crafting always rechecks Kit page 5. New scout uses 168 and checks a committed retirement. WLD1 and TRL1 remain separate. No new tile ID or descriptor is needed. River flag bits 21 and 22 identify only the two exposed, unharvested flint faces. Bits 24–31 carry a signed local column.

VSPR is the inner terrain and mineral record. VPC1 is the Continental envelope. Terrain version, VSPR version and VPC1 version are independent. Optional WLD1 precedes any belt or channel. VPC1 v4 adds LET1 with a bounded RVR1. V5 requires a canonical, world-bound BLT1 with a KIT1 body and permits LET1. RRT1 follows, with a GRV1 forest, HRT1 or sworn HRT2 ledger and a bounded Drift journal. [Oath recovery rules](HERO_OATH.md). Caps allow 628 bytes for the belt, 512 for the water record and 337,248 overall. Readers reject wrong identities, unsupported versions, truncation and surplus bytes. Rust validates game semantics after Kotlin structure checks.

The channel is local to the regulator and Home reach. Off-axis piping, open-ended watershed simulation and arbitrary regional flooding are unqualified. The native audio callback measures one active water loop. Test instrumentation can record mode, RPM and consumed frames. Physical output quality needs a listener. Keep engineering-only controls off in player builds.

## Reproduction

Run Cargo tests and strict all-target Clippy in both engine crates using their lockfiles. Build the matching release-mode FFI archive first. Run Gradle with `-PvesperLivingPlanetV=true :app:assembleDebug :app:lintDebug` for the ARM64 QA package. The separate emulator twin also uses `-PvesperTrailsX64=true :app:assembleDebugAndroidTest`. For an unsigned rehearsal build with the ARM64 archive and no preview switches, run `:app:assembleRelease :app:lintVitalRelease`. Use separate clean worktrees and the installed NDK. Validate manifest, native ELF LOADs, alignment, package, checksum and signing state independently. Never trigger a publishing job for this check.
