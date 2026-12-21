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
