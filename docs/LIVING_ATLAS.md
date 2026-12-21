# Field observations · in development

[Production register](LIVING_ATLAS.tsv) covers 159 reference records and two mechanical studies. The source names in the register are cross-references for developers. Only code in this repository constructs the new shapes. No source artwork, derived pixel data, timings, sampled palettes, runtime fetch, shader or new sampler is required. Keep the Foundry visitors, Foundlings and Realm Folk separate from game identities.

## Provenance

Read Aliyah’s [habitat studies and catalogue](https://github.com/ShamelesAbyss/Chimera-Foundry/tree/830e47147cc81147d47c423e9b4ec34994e90e5c/vesperwake), [observatory](https://github.com/ShamelesAbyss/Chimera-Foundry/blob/a8e4820c35893ed2dfe08d1a8087b39b3a702941/README.md) and [four further motion handoffs](https://github.com/ShamelesAbyss/Chimera-Foundry/tree/9f7c5aae4a1077960763ab79c265e7577b428295/vesperwake/animation-completion) as direction. The Glass Shepherd carries its crook with the cloak, the Bailiff braces through a heel, the White Antler sheds a separate crest and the Widow changes silk tension independently. Game attack timing and hit geometry still have to come from Rust. Do not infer that those four battles work from this reference update.

|Habitat|Contrast worth preserving|
|---|---|
|Lanternfen|One warm wick across broken reflections and tall reeds|
|Vitrial Steppe|Glass ribs above broad, pale playable shelves|
|Windgrass|A bent copper crest interrupted by the wolf’s shoulders|
|Cloudpine|Dark hooked needles around pools of resin light|
|Sunscar|The deep red inner ear above a white salt lip|
|Hollow Deeps|A thin clapper against the receding depth of a suspended mass|
|Dreadtide|The pale throat of a passing whale between drowned arches|
|Sporewood|Backlit silk below stacked gills|
|Auroral Sea|Bright shallows interrupted by wreck ribs|
|Crystal Vault|Fans of light separated from the edges of usable ore|
|Abyssal Crust|Hairline warmth against tall basalt steps|
|Buried Ages|Bronze ribs over blue voids|
|Infernum|A break in hot foreground chains revealing a cold refuge|
|Cloudgardens|Fruit pulling a branch toward the next terrace|
|Rimepeak|Blue snow lips under a braced climber|
|Zephyr Isles|Open wing cutouts echoing sails|
|Empyrean Cities|Bells against negative space over a crowded edge|
|Thunderwreath|Conduction arcs interrupted by deep gaps|
|Rootlands|Warm work lamps in interlocked wood|
|Astral Frontier|Arcs of light behind a nearly black body|

## Live path

* `engine/eidolith/src/wild.rs` selects one real visitor or local actor. `marsh.rs` can publish the paired bank only when its site fits. Landmark kinds 1–3 remain unchanged. Values 4–43 index the exact two species per row of `genesis/ecology.rs`. Rendering never selects the individual.
* The active field calls `WaterRoad.animal` with nativeField enabled. It passes one command before terrain so solids occlude the animal. The earlier Kotlin masks remain available for comparison tests. `eidolith_wild.hpp::drawWild` dispatches command 8 by revision. Revision 2 is the paired reed bank in `eidolith_reed_bank.hpp`. Revision 3 is the solo visitor in `eidolith_bestiary.hpp`. The 68-byte instance, descriptor bindings 0–3, JNI and save records are unchanged. Only ordinary solid gradient instances reach Vulkan.
* Revision 3 carries screen center, tile pitch, tick modulo 240, species, facing, intent, at-goal, animation permission and signed horizontal position modulo 16. Limbs use cell displacement. At goal, on watch and with decorative motion disabled the pose settles. Watch (8), lunge (9), retreat (10), feeding (11) and ward (12) follow Rust. The lunge adds a chevron even at zero motion. Only Rust can apply damage. Contact immediately changes intent to retreat. WLD1 lacks a separate death, interrupt, persistent actor key, per-foot normal and light sample. No invented death, age, reward or continuing damage interval.
* At most one field receipt is expanded per frame. Full allocations are 176 parts for one visitor or 224 for the bank. Exhaustion skips the whole rig. Terrain, UI and scene reservations precede optional tree expansion. This does not prove visibility under every pressure case.

## Repeatable host checks

```sh
g++ -std=c++17 -O0 -g -Wall -Wextra -Werror -fsanitize=address,undefined -Iapp/src/main/cpp tests/eidolith_lumen_ruins.cpp -o /tmp/river-wild
/tmp/river-wild
g++ -std=c++17 -Iapp/src/main/cpp tools/atlas_proof.cpp -l:libcairo.so.2 -o /tmp/river-sheet
/tmp/river-sheet /tmp/Atlas-native.png
```

The sheet rasterizes the production emitter’s exact host quads using Cairo for QA. It shows a larger pose, a 20 px tile and a reversed silhouette. It does not measure GPU presentation or prove the animal can be reached. On the initial pass the beetle and mite differed by only eight pixels. After a shell and feeler change the closest pair differed by 23 pixels in the 20 px neutral mask test. Review by eye remains necessary. Address and undefined behavior sanitizers and a separate optimized build passed 145,600 pose cases. Peak visitor count was 169. The paired bank reached 193. The Android frame, low light, Surveyor comparison and two legal routes per habitat remain distinct gates.

## River 30024 evidence before the solo pass

[Android run](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/50802808178) uses a merge with the same tree as dfbd434d. Create a fresh Continental Watershed Tiny world, Medium difficulty, seed 9 or 36. Watch the bank to the left. Walk close until Cut reed appears. Seed 9 gave one moss at tick 534 and seed 36 at 537. The temporary remedy code was 107. The first slot also passed a process restart. The harvested cell at the water edge stays cut through rain. This proves the paired bank path only. The solo visitor rigs need their own captures.

## Nightfall · Vitrial Steppe

The [Foundry index at 7aaa69ab](https://github.com/ShamelesAbyss/Chimera-Foundry/blob/7aaa69ab6cce7d796fa1c704df5c526af882c118/vesperwake/animation-completion/ART-INDEX.md#vitrial-steppe) and [original catalogue](https://github.com/ShamelesAbyss/Chimera-Foundry/blob/7aaa69ab6cce7d796fa1c704df5c526af882c118/vesperwake/coverage.json) cover 20 habitats and 159 catalogue assets. Summing the Phase Two rows gave 80 actor packs with 766 body animations, plus 40 modular blight treatments. The pinned repository tree had 9,623 paths. No standalone licence or rights notice was found there or in the reviewed Steppe manifests. Redistribution rights for external art remain unverified. This game change uses original geometry and existing Vesperwake artwork only.

| Reference | Live Vesperwake identity and limits |
|---|---|
| Mirror Moth · 10 motions | WLD1 visitor 20. Wings in the current C++ rig while moving, settled pose at rest. The manifest's grooming and camouflage actions lack individual gameplay signals. |
| Shard Jackal · 10 motions | WLD1 visitor 21. Watch, lunge and retreat use the live intent and four-foot rig. The defeat and stagger studies lack distinct visitor states. |
| Glass Shepherd · 10 motions | The crook's tell and sweep still need an authoritative encounter. |
| Chime Cutter · 9 qualifying motions | Seven new named clips plus legacy references. No named inhabitant binding verified. |
| Chime acacia | GRV1 species 9 owns actual tree growth and harvest. Distant branching silhouettes have no interaction. |
| Chime thorn and glass grit | Tines and wind describe the skyline. The scene adds no resource or yield. |

### Scene contract

For Classic the field selects the Steppe from its existing climate. For a Continental expedition the native trail frame selects habitat 6 in word 10. Word 16 supplies the surface. WLD1 animal IDs and GRV1 tree IDs are independent. The shared Kotlin sky layer emits a gradient, stars and one 68-byte background record with private flag 11. It carries camera X, ground Y in pixels, pitch, tick modulo 1440, daylight, rain, glass treatment, a folded seed and revision 1. Reduced motion freezes the phase at zero.

The Vulkan worker consumes the record before terrain and sends only ordinary gradient instances to the existing shaders. The moon, moving grit, paired glass spires, glints, shelves and chime silhouettes require no scene texture. The warmer Classic fallback omits the spires and split moon. The budget holds the entire input, wildlife, ruins, trees and three hearths before admitting at most 800 additional quads from the 4,096 overlay pool. No terrain writes, collision changes, entity spawns, disk reads, new textures or save fields.

The host sweep checks bounded deterministic output, malformed commands, clipping, three view shapes, signed travel, weather, atlas-independent rendering and replay. The Android checks for matching regions, visible composition, missing art, player interaction, and surface replacement require player captures before changing the TSV evidence column.

```sh
g++ -std=c++17 -O2 -Wall -Wextra -Werror -Iapp/src/main/cpp tests/eidolith_lumen_vitrial.cpp -o /tmp/river-vitrial
/tmp/river-vitrial
```

### Native panorama follow-up

The same private descriptor now carries TRL1 habitat codes 2, 3, 7, 8 and 18 as additional treatments. Code 1 stays the glass view and code 0 stays the Classic missing-texture view. The same 800-quad limit applies to every view.

| TRL1 habitat | Visual cues | Independent authoritative actors and resources |
|---|---|---|
| 2 · Windgrass | Copper hill crests, gusting sail grass, wind-bent poplars | WLD1 26 and 27. GRV1 12 |
| 3 · Cloudpine | Two forest planes, hooked boughs, amber resin in the mist | WLD1 28 and 29. GRV1 13 |
| 7 · Dreadtide | Eroded arches with broken keystones and dim tide shafts | WLD1 16 and 17. GRV1 7 |
| 8 · Auroral Sea | A moving green ribbon, torn sails and bleached reef fans | WLD1 14 and 15. GRV1 6 |
| 18 · Empyrean Cities | Hanging bells, suspended observatories, windows and chains | WLD1 10 and 11. GRV1 4 |

The reflective water plane represents the distant horizon. The real depth, collision and legal footing still come from Rust. The two sea clues name the habitat required by `hunt.rs`, since their east-west ordering differs between worlds. The atmospheric layer is drawn behind the active actors and all playable terrain. No scenery draws a target prompt. The [Phase Two references](https://github.com/ShamelesAbyss/Chimera-Foundry/blob/7aaa69ab6cce7d796fa1c704df5c526af882c118/vesperwake/animation-completion/ART-INDEX.md) inform the visual contrast. No outside textures or simulation logic are bundled.

The local MSVC run covered 86,016 deterministic host cases. The peak was 762 of 800 quads. The software Vulkan workflow now runs all ten LUMEN host tests with address and undefined-behavior sanitizers alongside its existing atlas readback. A passing host run does not count as visiting a region in Android.

### Material Genesis on the native terrain pass

In C4, Rust classifies each natural cell in `river_view.rs` and supplies reflection and disturbed fill in `river_glow.rs`. The immutable terrain word names the winning CosmoMatter bed. The worker reads the four immediate neighbors from this same raster, admitting a clipped edge as connected. Journal edits and exposed Lumen keep their original Prisma regions. Hidden Lumen uses the same host material as its surroundings. No extra material ID, harvest, damage, inventory, persistence or visibility rule is introduced.

The native worker appends a 448 × 864 nearest-filtered page to the original 448 × 420 terrain atlas before upload. The original rows stay byte-identical. The extension adds 1,548,288 bytes to each CPU and GPU image payload, excluding allocation overhead and temporary upload staging. There are 1,488 base sprites for 1,968 combinations across 31 non-air codes, 16 contact masks, three solid cuts and eight moving frames. Identical liquid and vapor frames share space. The tests compare every pixel with direct generation. A second terrain quad may carry either the exposed Prisma moss lip or one wet boundary. The private background record 12 carries the raster origin and presentation clock modulo 1440. A frozen clock freezes the current, vapor, foam and lava. No per-frame rasterization, new shader bindings or new descriptor sets.

Clay has compressed warm steps, silt has finer bedding, peat has saturated seams, loam has flecks and roots, ice has internal cracks, gravel uses rounded Voronoi stones, and the metallic rock carries edge-connected veins. Natural water responds to the existing fill in fifteenths. Nearby banks darken, animated crests border an exposed run, and the subsurface tint takes the reflected light code. If the tile below is air, streaks run downward within the authoritative water volume. Partial cells retain their top foam line. Missing or invalid camera records use Prisma’s world-stable cut and a static phase. These effects do not create new flows or reactions. A rendered material in the host suite does not establish its frequency or reachability in a generated world.

The unlit cave multiplier now starts at 0.62 for a solid interior and 0.71 for an edge. The darkest foreground wash is capped at 32/255. Both still leave headroom for the player lamp. The brightness changes leave the four visibility bits used in ore discovery intact.

`tests/eidolith_lumen_strata.cpp` checks the retained original page, independent re-generation, sprite uniqueness, all masks, 15 graded liquid heights, boundaries and camera translations. The local Linux sanitizer run passed 31,488 paint cases plus the ten existing native suites. Mobile timing, upgrade behavior and real captures require Android verification.

### Under the watershed

TRL1 habitats 9 through 15 now fill the native panorama with twisted hanging roots, luminous fungus gills, dripping arches, crystal clusters, brass dials, basalt vents or the broken furnace skyline. Wall profiles and motifs follow the camera on separate planes. The Y component in the private scene record uses a 1024-tile period. The older special chamber records 21 through 23 continue to select their own hazard-aware backgrounds. Only the authoritative foreground presents targets and rewards.

### The sun, snow and high sky

The same scene record now selects Rimepeak (4), Sunscar (5), Cloudgardens (16), Zephyr Isles (17), Thunderwreath (19) and Astral Frontier (20). Blue alpine faces carry split snowcaps, and the desert silhouettes show layered mesas behind drifting dune grit. In the high sky, gardens trail water, sailstones carry striped canvas, narrow lightning forks stay localized to the storm banks and a ringed body rises behind drifting rubble. These cues stay on the distant plane. They grant no landing permission or movement abilities.

Lanternfen retains its illustrated panorama when available. It also has a texture-independent fallback. The remaining numbered TRL1 habitats use the native panorama and the three special chamber backgrounds remain separate. The 20-treatment Linux sanitizer sweep exercised 245,760 deterministic host cases, including the fallback, with a peak of 762 of 800 quads. The host checks concern the scene emitter and do not prove full gameplay or physical display performance.

### LUMEN material pixel test

The software Vulkan job draws every packed motif, 15 quantities of water and 48 directional water details through the embedded Android quad vertex and fragment SPIR-V. The Linux fixture uses a CPU graphics queue, RGBA8 UNORM target, nearest terrain sampler and the same color blending equation as the game. It compares the sampled regions with the expected motif selected before sending the UVs to Vulkan. Alpha and empty space must match exactly. RGB allows one unit of UNORM rounding on a painted pixel. A second run intentionally redirects the first sample to a wrong UV and must fail with a pixel mismatch.

The latest local Ubuntu llvmpipe run covered 311,296 opaque, 83,840 sampled through the blend path and 6,272 untouched pixels. This isolates atlas upload, sampling, clipping and blending. It does not run the Android compositor, the surface lifecycle or an expedition.

```sh
g++ -std=c++17 -Wall -Wextra -Werror -Wno-missing-field-initializers -pedantic -Iapp/src/main/cpp tests/vulkan_lumen_materials.cpp -lvulkan -o /tmp/vesper-lumen
VK_DRIVER_FILES="$(find /usr/share/vulkan/icd.d -name 'lvp_icd*.json' -print -quit)" /tmp/vesper-lumen
```

### Corrections from River 30037

The Android 15 x86_64 emulator pool and overdrive frames show C4 texture cuts, wet banks and runoff. The copper and Unstruck Bell route images expose repetitive shading across wide chalk and slate fields. The Pearl Widow coast shows whole orange sand overlays and uniform underwater dashes. These captures predate the following corrections.

Native cuts now vary their fracture direction and length, with sparse shells and crystals over a world-anchored mineral stain. Underwater glints are scattered and a full water column keeps its tint at shared edges. The RRT1 decorative layer preserves the visible C4 sand grain and keeps cutaway washes off active water. Installed walls, braces and the Dig warning remain visible. The Kotlin projection test, native contact tests and software Vulkan readback exercise these changes. Confirm their combined appearance on Android separately.

### C4 currents and wet banks

River 30038's Android 15 emulator still showed a regular orange grid in the Oracle of Ash chamber. The new crust shares fracture endpoints only across matching rock. Ice has broken hairlines, and fewer chalk and stone faces repeat the same inclusion. The Auroral coast and runoff captures establish the older material path. They predate this pass.

The worker reads only the current C4 terrain words. A crest crosses eight columns in three ripples. Refracted light crosses submerged rows. New retaining walls catch a reflection, and digging removes it on the next received cut. One of the four sides can receive a wet edge, with preference for lava, ice, steam, oil, corrosive fluid, crust and wet sediments before ordinary banks. Six frames in two orientations for surf and bubbles use the final 24 free atlas slots. The existing 1,548,288-byte extension and two-instance terrain limit stay fixed.

An edge is cropped to the reported liquid volume. A partial fill cannot touch the roof, and a gap over lower water can show a falling streak. No effect fills air. The worker recognizes the solid Lava projection of Corrosive used by Rust Watershed. It does not decide phase changes or heat, create steam or award contact damage. Some pairs may be absent from generated worlds. The host fixture deliberately supplies them to cover the renderer.

The native test checks 3,036 wet edges in addition to its base 31,488 cases. The software Vulkan fixture exercises both mirrored directions for all 24 strips. The worker checks a uniform interior before decoding individual directions and shares four mineral samples across the upper and lower tint. A local optimized Windows C++ timing exercise on a 66 × 46 mixed shoreline measured 592 to 491 microseconds median before and after, including 104 additional edge instances. Each run used 42 measured groups of 32 projections after two warmup groups. That exercise excludes UI, GPU work, device scheduling and scene streaming. It is not an Android frame rate.
