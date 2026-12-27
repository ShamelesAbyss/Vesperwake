# Horizon · reading the landscape

Three layers tell different stories. A forked coral and sea-glass pennant is the promise that you can get there.

| Layer | What you see | What you can do |
|---|---|---|
| Skyline | Silos, tree lodges, cloisters, sandstone gates, fishers’ huts, prism towers, wrecks and harbor piers | These are distant scenery. There is no map marker or collision. |
| Regional traces | A short run of local structures on real banks, varied by climate, terrain and seed | Read the region. These remnants have no use prompt or loot. |
| Forked pennant | An approach to one of the nine existing Atlas sites | Follow it. Check Map → Field notes and Journal → Discoveries. The game records an address only on arrival. |

## First journey

Look for a crane over two pale seams near your landing. Leave a path back up. Dig down to find First Light Below. The tall arch in the sand is another entrance. Its flag marks the lip, while the chamber itself lies underground. The map remembers the chamber only after you reach it.

At Moonfir Grove, Lantern Supper, Auroral Net or Vitrial Road, stand on the gold mark at ground level. Place one ordinary Lumen block in the gold ring, two columns to the indicated side and four cells above the ground. Standing on the original floor within two columns of the green mark restores one point on each two-second world pulse up to 60 life outside trials. The cost, collision and reclaim rules are the same as for any other Lumen block. Mining it ends the benefit.

A registered, intact surface cabin within six columns and two rows of one of those flags receives a gold crossbar. The actual roof and six rear panels matter. Moving home or removing a wall takes the crossbar down. Spring Hollow, Dreadtide Salvage and Wind Bells reflect their existing water channel, beacon and vane mechanisms.

## Render comparisons

The following are controlled host fixtures. The surface pairs use the game shaders on software Vulkan. Each sheet combines four views. The 4096 and 8192 record tiers add the distant families. On Lanternfen that native skyline is the fallback when the painted atlas is unavailable. Real landmark pennants continue to have a low-detail path on every tier.

[Inland before](horizon/before-inland-first.png) · [Inland after](horizon/after-inland-first.png) · [Coasts and marshes](horizon/after-outer-second.png) · [Inland storm](horizon/after-inland-storm.png) · [Coastal storm](horizon/after-outer-storm.png)

[Regional details](horizon/banks.png) uses the actual Kotlin submissions with a synthetic bank fixture. [Two-flag approach](horizon/approach.png) shows the submitted landmark quads on a plain gradient from 128 tiles out to ten tiles past the first site. These views isolate layers for review. No phone or combined Android scene is represented here.

[Underways before](horizon/caves-before.png) · [Underways after](horizon/caves-after.png)

The seven deep regions from Rootlands through Infernum add fourteen background families at 1,600 records or above. The chained sluices and casting racks are scenery. Geological ribs still pass in front. The other fixed-cap cave path is unchanged. At 800 records the sampled geometry was identical across 1,120 commands. At 8,192 records a host run measured median CPU time rising from 63.6 to 66.6 microseconds, p95 from 81.2 to 84.7 and average quads from 1,340.6 to 1,405.9. These are geometry preparation costs on the Windows host. No on-device performance inference follows.

## Replay and bounds

Run from the repo root with the normal Rust toolchain.

```sh
cargo test --manifest-path engine/eidolith/Cargo.toml --locked --release --lib -- horizon::tests all_nine_from_one_landing --nocapture
cargo test --manifest-path engine/eidolith/Cargo.toml --locked --release --lib -- --ignored --test-threads=1
```

The first route walks Tiny seeds 142, 12, −905 and holdout 8, both ordinary and sworn. It records the first bearing, checks that the shape and floor stay fixed through movement and checks the discovery mask, exact address, interactions and reopening at each stop. The route knows the target columns. It travels using game physics and legal edits. The separate lamp and household unit fixtures start at the required locations with supplies. They test payment, healing, reclaim, a registered cabin and its loss of service. The expanded suite also exercises larger-world routes.

HZN1 is read-only RRT1 page 119. World identity plus Atlas slot identifies a site. The frame contains at most nine horizontal approaches within 128 columns. It never writes a second landmark save. Discovery, repairs and cabin validity come from existing Rust state. The map tracks sighted flags with bearings only. Deep backgrounds suppress the surface layer.

The landmark renderer reserves whole shapes before decorating them and caps the pass at 396 quads. Regional remnants have a separate 224-quad limit and preserve 768 slots for subsequent field work. The field report counts actual submissions after distance culling. C++ scenery and Kotlin counters have different units and should be read separately.

New castle interiors, permanent sighting history, player-built city skylines and new boss loot remain future work. The nine existing sites provide the interactions listed above.
