# Vesperwake v0.0.4 — Deep Country Shared Interface & Coordination Contract

Branch: `feat/deep-country-v004` (implementation commit `e97f401`, base `integration/living-planet-iv` @ `c2f449e`).
Reconciled read-only against Astra's `origin/astra/wild-between` (PR #178 @ `a3adff5`).

## Ownership Split (Mandatory Coordination Directive)

- **AG (Engine / Integration Owner):** foundational geography (`WorldPlan`, `DeepCountryTerrain`), hydrology, world progression infrastructure (reservations, descent, Reed Regent/aqueduct sluice route), shared save compatibility (`VPC1` / `VSPR`), route verification, and final v0.0.4 reconciliation.
- **Astra (World / Gameplay / Art Owner):** procedural asset population, environmental artwork, vegetation/trees, creatures, combat, granular sand physics, harvesting, currency, and survival mechanics.
- **Single authority:** one authoritative Rust `VesperWorld` session per active world. Neither agent maintains a competing simulation.

## Stable Shared IDs (`engine/eidolith/src/worldforge/world_plan.rs`)

Exposed directly on `VesperWorld`:
- `pub fn terrain_version(&self) -> u16` (`0` = Classic, `1` = legacy Continental, `2` = Deep Country)
- `pub fn world_plan(&self) -> Option<&WorldPlan>`
- `pub fn deep_cell_meta(&self, x: i32, y: i32) -> DeepCellMeta`
- `pub fn aqueduct_sluice_open(&self) -> bool`

| Enum | Values |
| --- | --- |
| `UndergroundBiomeId` | `0 = None`, `1 = FloodedClayChambers`, `2 = UnstableSandGalleries`, `3 = DeepCrystalShale` |
| `DeepMaterialId` | `0 = Standard`, `1 = FloodedClay`, `2 = UnstableSand`, `3 = CrystalShale`, `4 = SiltCopperVein`, `5 = CrystalIronVein` |
| `BackgroundId` | `0 = Default`, `1 = FloodedClayVault`, `2 = UnstableSandArch`, `3 = DeepCrystalShaleCavern` |
| `DeepHazardId` | `0 = None`, `1 = FloodPocket`, `2 = UnstableCeiling`, `3 = CrystalDrop` |
| `ReservationKind` | `1 = SpawnPlateau`, `2 = AqueductSpan`, `3 = EarlyDiscovery`, `4 = DescentMouth`, `5 = SluiceChamber` |

## `TRL1` `field_frame` Extensions (`engine/eidolith/src/trails.rs`)

- `f[10]` (region code): `13 = Flooded Clay Chambers`, `14 = Unstable Sand Galleries`, `15 = Deep Crystal Shale` (labeled in `WaterRoad.kt`).
- `f[25]`: `BackgroundId as i32` (written whenever `deep.biome != UndergroundBiomeId::None`).
- `f[26]`: `DeepHazardId as i32` (written whenever `deep.biome != UndergroundBiomeId::None`).

No collision with `origin/astra/wild-between` (#178): #178 keeps `f[0..=27]` untouched for `TRL1` and adds `eidolith_wild.hpp` separately from `eidolith_ruins.hpp::drawDeepBackdrop`.

## `VPC1` Consolidation Table (AG × Astra #178)

| Field | Offset | AG (`feat/deep-country-v004`) | Astra (`astra/wild-between` #178) | Consolidated Target |
| --- | --- | --- | --- | --- |
| Magic | `0..4` | `VPC1` | `VPC1` | `VPC1` |
| Envelope format | `4..6` | `1` | `1..=2` (`2` appends 50-byte `WLD1` tail) | **`1..=2`** |
| Terrain profile | `6..8` | `1..=2` (`1` legacy, `2` Deep Country) | `1` | **`1..=2`** |
| World ID / seed / size | `8..33` | 16B ID + 8B seed + 1B size | 16B ID + 8B seed + 1B size | Same |
| Inner `VSPR` version | `body[4..8]` | `3..=5` (`5` = mineral/tool/size tail) | `3..=4` | **`3..=5`** |
| Optional `WLD1` tail | `HEADER + inner` | — | 50 bytes (`WLD1` magic + `History` + `tools`) | Present iff envelope == `2` |
| Outer CRC32 | last 4 bytes | IEEE CRC32 | IEEE CRC32 | IEEE CRC32 |

Both headers use **disjoint byte ranges** (`4..6` vs `6..8`) and **disjoint inner vs trailing extensions** (`VSPR v5` vs `WLD1` 50B tail). When reconciling #178 onto `feat/deep-country-v004`, combine `version in 1..=2`, `terrain_version in 1..=2`, and `body_version in 3..=5` in both `continental_save.rs` and `ContinentalSlotSave.kt`.

## Verification Summary

- **`WorldPlan::build` timing:** `Tiny` 12 µs, `Small`–`Colossal` 11 µs, `Titanic` (`131,072×4,096`) 12 µs.
- **Paired V1 vs V2 (`n=8` unseen Tiny seeds):** starter Flint reachable `0/8 → 8/8`, unique layouts `7`, total gen time `236 µs → 183 µs`.
- **Three fresh playtest routes (replay-verified, starter Flint mined, save/reopen exact):**
  - Seed `40101`: `spawn=(0, 7)` → `early_discovery=(-7, 8)` (`cost=42`, `flint=1`) → `descent_mouth=(15, 7)` (`cost=98`)
  - Seed `40202`: `spawn=(0, 7)` → `early_discovery=(6, 8)` (`cost=32`, `flint=1`) → `descent_mouth=(-13, 7)` (`cost=86`)
  - Seed `40303`: `spawn=(0, 7)` → `early_discovery=(7, 8)` (`cost=42`, `flint=1`) → `descent_mouth=(-14, 7)` (`cost=88`)
- **Tests:** `deep_country_v004` 6/6, `continental_save_reopen` 2/2, `continental_terrain_authority` 5/5, `continental_v5_save_matrix` 3/3, `living_planet_iv_integration`, `trails`, `water_road` 8/8, `eidolith-ffi` 8/8 (incl. `terrain_version == 2` on detached creation), C++17 ASan+UBSan `eidolith_lumen_ruins` PASS.
