# Horizon comparison v1

Astra • in development • isolated debug package only

The source is [EIDOLITH cfee2f88](https://github.com/ShamelesAbyss/EIDOLITH/tree/cfee2f885fd3e5706e628edc326c7ec5327b233c/engine/eidolith-horizon) from merged #5. It was the latest validated main observed at intake. The game also contains changes through Vesperwake #181, including game-specific modules unavailable in that tree. Keep the two histories separate. Upstream Apache 2.0 license reproduced in engine/eidolith-horizon/LICENSE. Preserve source headers. No upstream app, art or Lab runtime is required.

| Area | Disposition and evidence |
| --- | --- |
| engine/eidolith/src/kinetic.rs | Shared unchanged at intake, SHA-256 255369681aee2fcc5fc0725ca41ac0de4da3d4e9b2e28541adc793f34e6ae930 |
| engine/eidolith-horizon/src/cache.rs | Adopted as stream/src/lib.rs, re-exported from src/lib.rs. New dependency-free leaf, local Cargo manifests and locks. Both consumers use this one implementation. |
| Horizon budget, workers, runtime, storage, codec, coords, migrate, examples and tests | Adopted as host comparison. EHS1 and its standalone material vocabulary remain outside game saves. No standalone world, worker pool, CURRENT pointer or horizon-v2 FFI in the player. |
| worldforge, discovery, render_snapshot | Game owns Continental, deep_country, world_plan and Watershed. Different profiles and coordinate conventions. Standalone witnesses and renderer snapshots await collision and material parity. |
| vesper_world, runtime_v2, engine_v2, river_ffi | Game owns simulation, actions and persistence. Adapted sample_viewport with optional Horizon pages and an additive stats call. No existing C struct or function changed. |
| fluid, living_planet, materials, river_memory, leat, water_road, water_sites, trails, wild, roots, grove, drift, hearth, kit, hunt, verge, world_geometry | Retained game side. Standalone adapter lacks these player contracts. |
| Lab presentation and duplicate engine wrapper | Excluded. Retain LUMEN, Surveyor, Vulkan and one linked static FFI. |

## Data path

Only profile 3 in the comparison build uses this adapter. Runtime mutex → Rust view → C++ copy → existing game snapshot. At most 256 eight-square pages (16,384 natural tile bytes plus masks, map and bookkeeping). Signed Euclidean coordinates. Generate only requested values, reapply edits on every read. Identity includes WorldKey, profile, runtime session and live sluice status. Revisions are read through the current edit map on every sample. Ordinary mining leaves natural pages resident. Clones have empty residency. No lease escapes, no speculative work survives a call, no rendering surface owns world state. A cache failure recomputes the whole request directly. Other profiles keep direct reads. Collisions, light, ore, placement, targets, inventory and rewards never read these presentation pages.

This measures synchronous viewport reuse only. No asynchronous streaming, durable paged game saves, lossless full material mapping, world transaction, player migration, GPU parity or peak memory qualification yet. Keep all VSPR/VPC1 readers and save decisions on their original path. Do not open the same slot from two packages. For rollback leave comparison data untouched, resume River in its own sandbox. Never feed a W-marked world to a pre-W reader.

## Reproduction

Run from the game root with the installed offline toolchain. For Android use the project's normal NDK linker setup, a clean separate checkout and the exact target below. Output package is com.shamelessabyss.vesperwake.qa.horizon. CMake writes horizon.map in its binary directory. No release variant is enabled.

```sh
cargo test --manifest-path engine/eidolith-horizon/Cargo.toml --offline --locked --release
cargo test --manifest-path engine/eidolith/Cargo.toml --offline --locked --release --features horizon-comparison --test horizon_view --test watershed
cargo test --manifest-path engine/eidolith-ffi/Cargo.toml --offline --locked --release --features horizon-comparison
cargo tree -e features --manifest-path engine/eidolith-ffi/Cargo.toml --offline --locked --features horizon-comparison
cargo build --manifest-path engine/eidolith-ffi/Cargo.toml --offline --locked --release --features horizon-comparison --target-dir engine/eidolith-ffi/target/horizon --target aarch64-linux-android
gradle --offline -PvesperLivingPlanetV=true -PvesperHorizonComparison=true :app:assembleDebug
```

The horizon CI lane uses the same three Watershed worlds and cold relaunch as the direct lane. Require live HorizonView reuse. The host comparison checks every tile of asymmetric views across seams, eviction, reverse travel, mining, reopen and legacy bypass. The standalone million_edit_verify example takes separate write and verify processes on a new empty test store. At intake 65,536 and 1,048,576 edits reopened with zero mismatches there. These counts say nothing about player capacity.

For upgrades run `git diff --no-index --ignore-cr-at-eol <pinned>/engine/eidolith-horizon/src engine/eidolith-horizon/src` and separately compare upstream src/cache.rs to stream/src/lib.rs. Compare manifests, tests, examples, headers, license, game readers and adapters before updating the pin. Re-run both lanes, verify a single definition per eidolith_* symbol and retain the old game save fixtures.
