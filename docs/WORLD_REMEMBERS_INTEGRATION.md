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

## Separate EIDOLITH repository

Read-only review of the three PR change manifests compared file blob IDs with the game tree. No external checkout or repository was edited.

- [#1 Continental](https://github.com/ShamelesAbyss/EIDOLITH/pull/1) at `2c383eb3788c2542c59826b0728c246c41228841` shares exact genesis, stream, population, region_store, scheduling and terrain blobs. The game uses its VesperWorld and runtime_v2 wrappers. The standalone v1 host wrapper, atlas and survey tools are separate.
- [#2 Living Landscapes](https://github.com/ShamelesAbyss/EIDOLITH/pull/2) at `f45ca116ff3838677eb2aefc28e83c7679a94583` has a different terrain contract. Its render snapshot, character extension and standalone compute reference are absent. The game emits bounded LUMEN batches from WorldPlan, GENESIS and the existing atlas. Shader bindings remain unchanged. Parity remains unverified.
- [#3 Discovery Gap](https://github.com/ShamelesAbyss/EIDOLITH/pull/3) at `5ac9b195bf75831039d4d87334fd42c10cc62034` changes the population algorithm. The standalone discovery oracle and client are absent. Deep Country uses its existing reservations and route probes. Importing a new distribution into a saved terrain version requires explicit versioning and migration work.

## Shared interfaces

Rust owns every mutation. The Android Field requests a 28-word page and sends back the live session and revision. RRT1 selects Grove 1, Dig 2, Market 3, River 4 and Kit 5. Selector 31 is private oath metadata. Nearby tree and soil windows keep their previous selectors. River uses 190–209 and Kit uses 210–214. New scout uses 168 and checks a committed retirement. WLD1 and TRL1 remain separate. No new tile ID or descriptor is needed. River flag bits 21 and 22 identify only the two exposed, unharvested flint faces. Bits 24–31 carry a signed local column.

VSPR is the inner terrain and mineral record. VPC1 is the Continental envelope. Terrain version, VSPR version and VPC1 version are independent. Optional WLD1 precedes any belt or channel. VPC1 v4 adds LET1 with a bounded RVR1. V5 requires a canonical, world-bound BLT1 with a KIT1 body and permits LET1. RRT1 follows, with a GRV1 forest, HRT1 or sworn HRT2 ledger and a bounded Drift journal. [Oath recovery rules](HERO_OATH.md). Caps allow 628 bytes for the belt, 512 for the water record and 337,248 overall. Readers reject wrong identities, unsupported versions, truncation and surplus bytes. Rust validates game semantics after Kotlin structure checks.

The channel is local to the regulator and Home reach. Off-axis piping, open-ended watershed simulation and arbitrary regional flooding are unqualified. The native audio callback measures one active water loop. Test instrumentation can record mode, RPM and consumed frames. Physical output quality needs a listener. Keep engineering-only controls off in player builds.

## Reproduction

Run Cargo tests and strict all-target Clippy in both engine crates using their lockfiles. Build the matching release-mode FFI archive first. Run Gradle with `-PvesperLivingPlanetV=true :app:assembleDebug :app:lintDebug` for the ARM64 QA package. The separate emulator twin also uses `-PvesperTrailsX64=true :app:assembleDebugAndroidTest`. For an unsigned rehearsal build with the ARM64 archive and no preview switches, run `:app:assembleRelease :app:lintVitalRelease`. Use separate clean worktrees and the installed NDK. Validate manifest, native ELF LOADs, alignment, package, checksum and signing state independently. Never trigger a publishing job for this check.
