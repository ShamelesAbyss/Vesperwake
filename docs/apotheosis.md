# Operation Apotheosis

## Verified in the engine

[EIDOLITH 0.4.0](https://github.com/ShamelesAbyss/EIDOLITH/releases/tag/v0.4.0) passed host and Android checks. The game pins the 60 files recorded in `engine/worldforge-vii.json` at `9bd6d1765c3be4968a427f5b9e93ee36b2220355`. Engine PR 9 preserves that Rust code and restores Vulkan byte counts in the generated client headers. Run `python tools/worldforge_pin.py` to check the embedded copy. The game uses its own compatible Vulkan effect bits so bit 8 remains reserved for critical UI.

## Integrated gameplay and remaining checks

| Area | Active path | Evidence and limits |
| --- | --- | --- |
| Field combat | Gear → Draw weapon → aim Use → 258 → Rust kit, strike and ecosystem. Guard issues 262. | Native seeds 50501–50503, 40101, 139801, 142 and 1963716225 produced an attack warning, incoming bolt, health loss and reload. Patrols use live ground and habitat, and remain transient. |
| Projectiles | LEVIATHAN projectile pool, swept terrain queries, equipped ammunition and staff fan. Combat events apply damage. | Separate fixtures for airborne contact, wall interception and reflection. Boss skills use the hunt’s own precise collision trace. LEV1 reads those same shots without spawning duplicates. |
| Bosses | Ten hurt windows, five returns and profile-specific rigs. The hunt owns HP. | Native progression routes and hit tests. The three chain rigs drive visible tails. Independent appendage damage and new phases remain unfinished. |
| Controls and movement | Existing world physics, same anchor for preview and attachment, swing constraint and tangential pumping. | Glancing anchors and equipment gates have regression coverage. Moonreach uses the KINETICS II rope solver for the winch. Swept terrain movement still owns the Hero position. |
| Android rendering | Rust LEV1 snapshot → runtime v2 → JNI → LeviathanReader → Vulkan command batches. | Capped at 64 shots, 16 segments and 32 actors. Host decoder tests cover bounds, culling and HUD reserve. Frame presentation, sustained 120 Hz and thermals on the physical Fold remain unmeasured. |
| Living terrain | Existing EFL1 water, excavation and new reactive dry seams. | Fluid mass and round-trip tests. The additional engine terrain world is not yet seeded from live chunks. Heat, ignition and erosion need an authoritative persistent mapping before activation. |
| Parallel work | Engine benchmark confirmed identical batched output. | No claim that every Android game subsystem runs in parallel. The existing simulation lane retains ownership. |
| Continuity | The production APK must pass the signed upgrade and both memorial checks. | See the corresponding release for exact source, checksums, APK, captures and qualification, when published. No physical USB or debugging workflow is required. |

## Rainforge integration

| Status | Player action and evidence | Limits |
| --- | --- | --- |
| Verified on host | Split a boss plate, defend, then counter. Both progression routes and ten rigs keep one health total and one reward. The 1,443 close-range display checks use real glyph bounds. | User-panned edge cases and physical touch precision need device review. |
| Verified on host | Fit a lamp in a clear bank. Use Dig to quench stone in open rain or with a frost arrow. A Tiny world on seed 2047400137 exercises both outcomes from the same reopened save. | LEVIATHAN simulates the sealed charge on demand. Free propagation between terrain chunks remains unimplemented. |
| Verified on host | Guide uses public River and surface observations. Ten journeys reached all nine sites with public clues. Twenty-one additional journeys verified traversal and receipts using known goals. | Guidance remembers signs for this session only. Disturbing a shaft before observation may obscure its clue. |
| Verified on host | Pan across a biome boundary. The VRG1 marker in a vacant RRT1 strip column binds decorative growth to a world coordinate. The seven words hold X, bank Y, zero stage, climate, sparse rank, live sprig ID and marker. | Real GRV1 records, JNI, shader bindings and save bytes are unchanged. Terrain edits still control whether a sprig is present. |
| Device testing remaining | Manage worlds from the title or pause menu. Page beyond six slots, search, copy or share a seed, rename, duplicate Classic worlds, remove inactive worlds and restore them. Rust saves supply the initial difficulty and number of defeated bosses. | The surveyed thumbnail is a cache. Local timestamps and active frame intervals belong to this device. Recovery retains storage. No permanent purge, portable Continental transfer or Continental cloning yet. |
| Released | [Verified ARM64 update](https://github.com/ShamelesAbyss/Vesperwake/releases/tag/v0.0.12) | [Android 14 signed upgrade over Aftercurrent](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/51934094072) with two worlds and a cold restart. |

## Counterlight integration

| State | Work | Evidence or remaining check |
| --- | --- | --- |
| Released | [Counterlight](https://github.com/ShamelesAbyss/Vesperwake/releases/tag/v0.0.15) | [Signed update from Skystep](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/51970169151) includes a long press to draw and sheathe, inventory comparisons, a new mining haul and two reopened expeditions. |
| Verified in Rust | Time a patrol reflection and a critical melee counter | Start Tiny Deep Country at seed 50501, strike right, guard against the incoming bolt, then close and strike. Seven patrol routes tested. Counter state clears on reload. |
| Adapter | LEV1 word 5 | Low byte retains quality. Bits 8–15 report up to 90 field counter ticks and bits 16–23 up to 20 recovery ticks. No frame length or save changes. |
| Verified on host | Control presets and aim practice | Cover and wide roles, mirrored grips, restore and cancellation checks. Smart pick covered 400 shaft samples and 50 tunnel bearings. |
| Remaining | Physical Fold feel, haptics and sustained display pacing | Repeat the guard and counter on the phone and check role transitions when folding. The signed emulator route does not prove physical timing. |

## Skystep integration

| State | Work | Evidence or remaining check |
| --- | --- | --- |
| Released | [Skystep](https://github.com/ShamelesAbyss/Vesperwake/releases/tag/v0.0.14) | [Signed Moonreach upgrade](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/51952277182) with two worlds and a cold restart. |
| Verified on host with Kotlin controls and Rust | Tree harvest, elevated supports, landing, save, drop and recovery | Tiny Deep Country seeds 40101, 40202, 40303 and 8. Use Grove to earn the axe, cut the marked tree, collect nine timber, then spend three in Dig → Camp. Reopen on top, hold aim, jump and land again with the stick held up, press down and reclaim the three boards from underneath. |
| Verified in Android host views | Configurable movement guide, both gestures and Jump contact | Eight standard and mirrored layouts, three Jump layouts and four pack geometries. |
| Remaining | Physical Fold interaction, long sessions, heat and sustained frame pacing | Compare grip transition and in-game platform feel on both displays. |

## Moonreach integration

| State | Work | Evidence or remaining check |
| --- | --- | --- |
| Released | [Moonreach](https://github.com/ShamelesAbyss/Vesperwake/releases/tag/v0.0.13) | [Signed Android upgrade over Rainforge](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/51941620710) with two saved worlds, layout changes, mining and a cold restart. |
| Verified locally | Left up and right touch-down Jump, down stance and descent, rolling grips, pinning a world tile and mode changes | Host movement, gesture and direct mining tests, three Android API 34 view layouts and native shaft routes |
| Verified locally | Rope physics, seam propagation, rewards and terrain cues | Two nine-claim journeys, three shaft seeds, native harvest and lamp cases. Growth is local and transient. |
| Implemented | Archive-only ordinary Continental copies | Byte and identity checks, malformed input and oath refusal. Android document picker still needs device interaction. |
| In progress | New control and menu artwork, combat targeting and feedback | Robolectric views covered 320dp large text and a 692dp spread. Patrol lock follows visible aggressive LEV1 contacts and releases on ambiguity. Full live Android checks pending. |
| Missing | Cross-device Continental restore, sustained regional spread, full endgame coverage | Do not restore old oaths or duplicate Hero identities. |
| Blocked on hardware | Physical 120 FPS, thermals, audio and haptic feel | Host and emulator results do not establish these. |
| Next | Continue world progression, field targeting and equipment depth | Preserve one Rust simulation and both dedications. |

## Work continuing

Priorities include reversible regional visuals and sound, world management with recovery, broad generation coverage across all supported sizes, Foundry art and character motion, further combat and equipment, and persistent settlements. Nine-destination accessibility and complete endgame play on every seed are still unverified. The existing evidence covers specific routes.
