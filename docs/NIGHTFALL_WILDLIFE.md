# River wildlife and Nightfall route verification

## Where the animals went

A travelling player could lose an ordinary visitor 12 columns or nine rows from its home, even while both were on screen. Entering a ruin’s 14-tile focus radius deleted that visitor. The bank pair could occupy the same display slot. The Vulkan background pass also admitted a single wildlife command. Increasing the camera range exposed more of each failure.

River terrain revision 4 keeps the ordinary residents and the three ruin residents in Rust. An actual roost can hold a reed-bank pair. One focus can threaten the player. Every other resident uses the same collision, medium and locomotion checks. Changing focus transfers the existing visitor with its pose and decisions intact. Only a completed warning can start a lunge at the player. A warning or a committed lunge prevents an ordinary focus swap.

One probe area opens per wildlife beat. Ten-column regions are rooted in world space, with forward probes first when travelling. An ordinary visitor is unloaded after both its home and its body leave the 58-column by 48-row half-extents. Rivers retain their roost beyond interaction range. Digging away the bank or filling the water still invalidates a roost. Witnesses and poses are transient. Loading a slot reconstructs residents from terrain and the simulation clock. There is no new save page.

The active slot still uses WLD1. On the worker that publishes that slot, `waterRoad` reads WLF1 with verb zero, query `0x574c4631` and page 0 through 4. Each 28-word packet holds its magic and three rows. A row has kind, x and y in sixteenths, facing, intent, at-goal flag or bank pose, animation phase, home x and home y. Older terrain revisions and invalid page numbers return zeroes. A stale session or an incorrect packet length is rejected. The Android snapshot skips the exact WLD1 body and delivers the rest to the existing native command 8. Up to 15 rows are available, including the focus. The renderer must admit more than one command in the background pass.

In ordinary wildlife decisions, compatible predators stalk visible prey, grazers break away, and schools and flocks can follow a neighbour. Rain drives visitors toward a nearby canopy or overhang. Grazers and perched birds can settle at night. The species rig handles posture, ears, folded wings and closed eyes. These interactions do not grant inventory, silently damage the player or permanently remove prey.

## Cutting a path for a stranded animal

On River terrain 4, mine the block under a ground animal. An ordinary resident now drops to the first stable, dry shelf up to three blocks below. Open the wall beside a stranded grazer and it can walk into that space. A falling hunter breaks off its attack and takes the usual 270 ticks to recover. Further digging cannot shorten that interval. A solid ceiling or a sealed diagonal corner also breaks a predator’s view of prey.

The [mining test](../engine/eidolith/tests/neighbours.rs) uses five fresh Tiny starts. On seed `40303`, wait 12 ticks, mine `105,5` below the banner deer, wait 12 more ticks and open `106,5`. On `1963716225`, start mining `244,-20` at tick 72 under the snow goat, then open `243,-20` after it lands. These timings reproduce the host checks. Wildlife moves during normal play.

An occupied reed cannot acquire a second frog at the same home. Moving flockmates keep a small gap so they stay visible as separate bodies. The spacing check compares at most ten other residents and reads no terrain.

A one-block drop takes three wildlife beats. The same home and body remain in WLF1. Only a lost foothold or unfinished fall needs the extra scan of at most four body cells per beat. Social sight tests span at most 11 columns and three rows. Deep shafts, submerged openings and blocked cells can still retire a visitor. Only the excavation persists across a reload.

## Wildlife after a crossing or a rain pulse

A feeding visitor can stay on a distant hillside when the player walks downhill. Tree visitors that lose their footing can use the same short drop as other residents. Mining away a tree’s support releases the animal onto that ledge. Felling a tree with the axe still releases its visitor from the scene.

In Tiny seed `513`, walk right from tick 91 to 138 and jump at tick 132. Mine `-149,-5` under the grass wolf. At tick 180, rain leaves the wolf’s cell open. The same mining action one column west in a separate run lets unoccupied moss grow back. The check reads at most 14 existing bodies for a cell already eligible for rain regrowth. A later pulse can restore the ground once the animal moves away. Poses remain transient after reopening.

## Reproduction and evidence

Run at the game root with a release Rust toolchain.

```sh
cargo test --release --locked --manifest-path engine/eidolith/Cargo.toml --test neighbours --test wild --test wild_production --test nightfall -- --nocapture
cargo test --release --locked --manifest-path engine/eidolith/Cargo.toml --lib -- wild:: marsh:: grove::
cargo test --locked --manifest-path engine/eidolith-ffi/Cargo.toml wlf1_companion
c++ -std=c++17 -O2 -Iapp/src/main/cpp tests/eidolith_lumen_ruins.cpp -o wildlife-probe
./wildlife-probe
```

* Fourteen C4 Tiny starts, including the reed at seed 1021 and the two tuft owls at seed −1010, each walking and jumping 700 ticks, saw up to 12 simultaneous descriptors. The test checks movement bounds, continuity around the former cutoffs, focus identity and immutable reads. Seed 1963716225 averaged five actors in the test window. Seed 40101 averaged one. Population remains dependent on the available habitat.
* A full 14,400-tick cycle at each of the original twelve starts observed 14 regional species in total. The suite requires sleep, pursuit, group travel, shelter and feeding. It rejects a visitor observed in solid terrain. The native C++ sweep exercised 145,600 poses across 40 regional rigs with a 169 of 176 peak. The paired bank used 193 of 224. Those are host observations. They do not establish device frame time or a physical Fold result.
* [The shared route](../app/src/androidTest/assets/nightfall-route.txt) starts empty in C4 Tiny seed 1963716225. Gather, barter, build and repair a shelter, mine and forge equipment, choose a Chime, defend and strike in nine fights, claim each reward and return to column 238. The host test verifies mask 959 for Gilded Rot or 895 for Nullbloom and a byte-identical reload before continuing. The Android test accelerates the same ordinary simulation commands and holds each milestone for a rendered frame. It uses touches for Save and the ending. A second invocation verifies a normal cold reopening. This is a command replay, with separate touch and device checks still needed to judge controller usability.

## Crosswind · runtime artwork

The game now draws regional bodies from the [Chimera Foundry runtime archives](https://github.com/ShamelesAbyss/Chimera-Foundry/blob/e3c0edecd41eeb636d62c0dbb94f80b6be7778bf/vesperwake/INTEGRATION.md). The [pack register](../tools/foundry-packs.json) records the source path, Git blob and SHA-256 for each of the 40 species. The [playback index](FOUNDRY_RUNTIME.tsv) records 301 named motion tracks and their durations. Of these, 244 use separate east and west rows. For single-facing cells only, the renderer reflects once around the source pivot.

Rebuild from the repository root with Python 3.11+, Pillow 13.0.0, zlib and an authenticated GitHub CLI.

```sh
python tools/compile_foundry.py ../foundry-art --fetch
g++ -std=c++17 -Wall -Wextra -Werror -Iapp/src/main/cpp tests/eidolith_lumen_foundry.cpp -o foundry-test
./foundry-test
```

The compiler samples complete runtime cells at mobile density before trimming transparent margins. It carries each anchor through trimming, includes per-pose lift and keeps frame durations in milliseconds. The generated scene sheet uses straight RGBA, transparent gutters and nearest sampling. The game inflates the packed bytes into the same staging transfer as the original scene. The 1792 × 2048 resident page takes 14 MiB including the original scene and Market shelf. No per-biome file access or descriptor changes occur. There are 32 bounded presentation cursors per renderer. Command 8 still draws the native warning and feeding marks. Actor positions and intents come from Rust.

Try a Tiny expedition with seed −1010 for tuft owls. Pause, resume, walk under them and reverse direction. On a disposable x86 QA emulator, `RiverOwners` records the first authored body emitted for each species on the current renderer as `foundry-body`, followed by memory use and the actor number. This confirms command expansion. A gameplay capture is required to judge the visible result.

The paired reed-bank encounter and three landmark visitors retain their special rigs. The native fallback also remains available until the scene texture is ready. A stationary actor can change motion when its intent changes. Damage and death need an authoritative event to select a distinct clip. These clips are not counted as connected just because the original archive contains them. The host test checks clip bounds, both directions, one-shots, loop boundaries, warnings and 343,200 sampled draws.

### The ten Ascension encounters

The [eleven original ZIP parts](../tools/foundry-bosses.json) supply 60 additional motion tracks across ten named bosses. Command 14 reuses the existing portrait rectangle. The top tint and UV remain intact for fallback. WLD1 supplies the encounter number, telegraph, impact countdown, exposure window and results. The player-facing body changes on those transitions. Motion can stop on accessibility request. Halos, defenses, impact geometry and the claim marker still follow the captured Rust encounter. An interruption like an early player victory can truncate a one-shot. No stage waits on a drawing.

The host tests exercised 30,000 duel draws across five states and both facings across the simulation clock’s 240-tick wrap, plus 1,100 Kotlin encounter projections. Track and pose tests include both the body and boss tables. On disposable Android test runs the `foundry-boss` trace records the first portrait emission for each encounter. A receipt alone does not verify a visible silhouette or responsive play.

### Market attendants

Open Market near the original bank. The Wick Tender turns toward you, greets you in reach and lifts a lantern when the lamp quote appears. At an intact registered home stall, the Pitch Keeper listens, checks the amber when you are hurt and seals the jar when treatment is offered. A gold or mint glint marks the corresponding live quote. Check that it disappears when the quote leaves the four action slots. Changing tabs hides the stall as before.

The [two pinned packs](../tools/foundry-market.json) supply six two-facing tracks and 72 poses. The last 32 rows add 224 KiB to the resident page. Foreground command 15 uses one quad behind the counter. The glint uses two more only if the HUD, fishing line and recovery marker retain their slots. The original procedural attendants remain available when the scene texture is unavailable. Rust supplies the stall coordinates, home flag, reach and quotes (164 or 172) through the existing Market page. The art adds no independent actors, timers for gameplay, inventory or save fields.

`CampChecks` covers the portrait, offers, culling and slot budget. The native test exercises both facings over the clock wrap and checks all six keys of every gesture. Disposable x86 debug runs with `RiverOwners` can log `foundry-keeper` 0 for the bank and 1 for home. Device captures for both roles remain open.

The refreshed [source ledger](https://github.com/ShamelesAbyss/Chimera-Foundry/blob/e3c0edecd41eeb636d62c0dbb94f80b6be7778bf/vesperwake/animation-completion/progress.json) lists 80 character packs, 766 motions, 3,997 authored frames and 87 scenery modules with 673 states. The 13 regional guardians and 15 other resident packs have no matching named live dispatcher here. The 301 visitor, 60 boss and six Market tracks count runtime selections, including independently named legacy poses. Android capture coverage is tracked separately.

## Previous Foundry cross-check at Afterglow

The [Foundry inventory](https://github.com/ShamelesAbyss/Chimera-Foundry/blob/986757af1dabf565df1e825bc6fb394f5c1610ad/vesperwake/coverage.json) contains 159 entries across 20 habitats. All IDs occur in the [game register](LIVING_ATLAS.tsv), which also tracks two mechanical studies. The [motion ledger](https://github.com/ShamelesAbyss/Chimera-Foundry/blob/986757af1dabf565df1e825bc6fb394f5c1610ad/vesperwake/animation-completion/progress.json) ties its 80 sets to those same IDs.

| Role | Sets | Authored clips | Frames |
| --- | ---: | ---: | ---: |
| Wildlife | 20 | 187 | 968 |
| Enemy | 20 | 195 | 1,033 |
| Regional guardian | 13 | 124 | 696 |
| Major boss | 10 | 96 | 431 |
| NPC | 17 | 164 | 869 |
| Total | 80 | 766 | 3,997 |

The ledger lists another 87 scenery modules with 673 states, including 40 blight modules with 480 states. All 167 manifest paths and 168 named archive parts were present in the pinned repository tree. This verifies catalogue references only. The [Foundry integration notes](https://github.com/ShamelesAbyss/Chimera-Foundry/blob/986757af1dabf565df1e825bc6fb394f5c1610ad/vesperwake/INTEGRATION.md) distinguish authored source work from gameplay. Afterglow used only the original procedural C++ rigs. The new pack register above supersedes that historical count for visitors. Full character animation parity, guardian and NPC coverage, all-habitat Android captures and lasting wildlife populations across reloads remain open.
