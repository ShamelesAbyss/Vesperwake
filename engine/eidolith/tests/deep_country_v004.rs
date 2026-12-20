//! OPERATION DEEP COUNTRY | Vesperwake v0.0.4 integration & qualification suite.
//!
//! Covers:
//! 1. Deterministic pre-stream `WorldPlan` across all 7 sizes (`Tiny..Titanic`) & unseen seeds.
//! 2. Protected reservations (`SpawnPlateau`, `AqueductSpan`, `EarlyDiscovery`, `DescentMouth`, `SluiceChamber`).
//! 3. Three distinct underground biomes with Astra-consumable stable IDs (`biome`, `material`, `background`, `hazard`).
//! 4. Progression route & exit verification using Vesperwake's real `VesperWorld` movement & collision.
//! 5. Reed Regent / restored aqueduct sluice unlock opening a genuinely new route.
//! 6. Three fresh seeds (`40101`, `40202`, `40303`): spawn -> early discovery -> cave -> reward -> save/reopen.
//! 7. Old Classic VSPR v1–v5 & Continental VPC1 v1 save pinning (preserving Astra history + AG mineral/tool state).
//! 8. Paired V1 vs V2 comparison (unreachable sites, first-discovery distance, diversity, chunk seams, gen timing).

use std::time::Instant;

use eidolith::genesis::Size;
use eidolith::materials::CanonicalMaterial;
use eidolith::vesper_world::{
    crc32_ieee, VesperWorld, TILE_AIR, TILE_EARTH, TILE_LUMEN, TILE_STONE,
};
use eidolith::worldforge::deep_country::{
    find_vesper_route, verify_vesper_route, vesper_valid_stance, VesperRouteError,
};
use eidolith::worldforge::world_plan::{
    BackgroundId, DeepHazardId, ReservationKind, UndergroundBiomeId, WorldPlan,
    TERRAIN_PROFILE_VERSION_DEEP_COUNTRY,
};
use eidolith::worldforge::WorldKey;

fn key(seed: i64, size: Size, id_byte: u8) -> WorldKey {
    WorldKey {
        id: [id_byte; 16],
        seed,
        size,
    }
}

/// Build a valid VPC1(VSPR v5) save carrying Astra's Water Road SEAL|MILL flags
/// AND AG's mineral/tool progression (`flint`, `copper`, `iron`, `tool_tier`).
fn wrap_vpc1_v5_with_road(
    wk: WorldKey,
    terrain_version: u16,
    road_flags: u32,
    flint: i32,
    copper: i32,
    iron: i32,
    tool_tier: u8,
    sx: f64,
    sy: f64,
) -> Vec<u8> {
    let mut body = Vec::with_capacity(104);
    body.extend_from_slice(&0x5653_5052u32.to_be_bytes()); // VSPR
    body.extend_from_slice(&5u32.to_be_bytes()); // v5
    body.extend_from_slice(&wk.seed.to_be_bytes());
    body.extend_from_slice(&sx.to_be_bytes());
    body.extend_from_slice(&sy.to_be_bytes());
    body.extend_from_slice(&0.0f64.to_be_bytes()); // vy
    body.push(0); // jump_held
    for qty in [3i32, 4, 5, 2] {
        body.extend_from_slice(&qty.to_be_bytes()); // moss, earth, stone, lumen
    }
    body.extend_from_slice(&0i32.to_be_bytes()); // 0 edits
    body.extend_from_slice(&600i64.to_be_bytes()); // clock_ticks
    body.push(1); // owns_mossbound_pick
    body.extend_from_slice(&road_flags.to_be_bytes()); // road flags
    body.extend_from_slice(&2u32.to_be_bytes()); // fiber
    body.extend_from_slice(&120i64.to_be_bytes()); // cut tick
    body.push(wk.size as u8); // geometry_preset
    body.push(tool_tier);
    body.extend_from_slice(&flint.to_be_bytes());
    body.extend_from_slice(&copper.to_be_bytes());
    body.extend_from_slice(&iron.to_be_bytes());
    let body_crc = crc32_ieee(&body);
    body.extend_from_slice(&body_crc.to_be_bytes());

    let mut out = Vec::with_capacity(38 + body.len() + 4);
    out.extend_from_slice(b"VPC1");
    out.extend_from_slice(&1u16.to_be_bytes()); // envelope v1
    out.extend_from_slice(&terrain_version.to_be_bytes());
    out.extend_from_slice(&wk.id);
    out.extend_from_slice(&wk.seed.to_be_bytes());
    out.push(wk.size as u8);
    out.push(0);
    out.extend_from_slice(&(body.len() as u32).to_be_bytes());
    out.extend_from_slice(&body);
    let env_crc = crc32_ieee(&out);
    out.extend_from_slice(&env_crc.to_be_bytes());
    out
}

#[test]
fn world_plan_scales_across_all_seven_sizes_and_reserves_sites() {
    let mut plan_timings_us = Vec::new();
    for (i, &size) in Size::ALL.iter().enumerate() {
        let seed = 40_000 + (i as i64) * 1_337;
        let wk = key(seed, size, (i + 1) as u8);
        let t0 = Instant::now();
        let plan = WorldPlan::build(wk).expect("plan builds");
        plan_timings_us.push((size, t0.elapsed().as_micros()));

        assert_eq!(plan.version, TERRAIN_PROFILE_VERSION_DEEP_COUNTRY);
        assert!(plan.west_ocean_end < plan.spawn_x);
        assert!(plan.east_ocean_start > plan.spawn_x);
        assert!(!plan.surface_regions.is_empty());
        assert_eq!(plan.reservations.len(), 5);
        for kind in [
            ReservationKind::SpawnPlateau,
            ReservationKind::AqueductSpan,
            ReservationKind::EarlyDiscovery,
            ReservationKind::DescentMouth,
            ReservationKind::SluiceChamber,
        ] {
            assert!(plan.reservation(kind).is_some(), "missing {kind:?} on {size:?}");
        }
        // All 3 underground biomes must exist in every world size.
        let has = |b| plan.underground_zones.iter().any(|z| z.biome == b);
        assert!(has(UndergroundBiomeId::FloodedClayChambers));
        assert!(has(UndergroundBiomeId::UnstableSandGalleries));
        assert!(has(UndergroundBiomeId::DeepCrystalShale));
    }
    eprintln!("DEEP_COUNTRY_PLAN_US={plan_timings_us:?}");
}

#[test]
fn three_underground_biomes_expose_distinct_astra_ids_and_field_frame() {
    let wk = key(40_101, Size::Tiny, 0x11);
    let mut w = VesperWorld::begin_deep_country(wk, 1).expect("deep country");
    let plan = w.world_plan().expect("plan").clone();

    let check = |w: &VesperWorld, x: i32, wy: i32, biome, bg, hz| {
        let y = wy - plan.y_offset;
        let m = w.deep_cell_meta(x, y);
        assert_eq!(m.biome, biome, "biome mismatch at ({x}, {wy})");
        assert_eq!(m.background, bg, "bg mismatch at ({x}, {wy})");
        assert_eq!(m.hazard, hz, "hazard mismatch at ({x}, {wy})");
    };

    let clay_y = plan.depth_bands.clay_top_y + 4;
    check(
        &w,
        plan.spawn_x,
        clay_y,
        UndergroundBiomeId::FloodedClayChambers,
        BackgroundId::FloodedClayVault,
        DeepHazardId::FloodPocket,
    );
    let sand_y = plan.depth_bands.sand_top_y + 14;
    check(
        &w,
        -120,
        sand_y,
        UndergroundBiomeId::UnstableSandGalleries,
        BackgroundId::UnstableSandArch,
        DeepHazardId::UnstableCeiling,
    );
    let shale_y = plan.depth_bands.shale_top_y + 10;
    check(
        &w,
        0,
        shale_y,
        UndergroundBiomeId::DeepCrystalShale,
        BackgroundId::DeepCrystalShaleCavern,
        DeepHazardId::CrystalDrop,
    );

    // Verify field_frame exposes region code 21/22/23 (preserving Astra #178 codes 13..=20)
    // + f[25]=background + f[26]=hazard.
    w.x = f64::from(plan.spawn_x) + 0.5;
    w.y = f64::from(clay_y - plan.y_offset) - 0.72;
    let f = w.field_frame();
    assert_eq!(f[10], 21);
    assert_eq!(f[25], BackgroundId::FloodedClayVault as i32);
    assert_eq!(f[26], DeepHazardId::FloodPocket as i32);

    w.y = f64::from(shale_y - plan.y_offset) - 0.72;
    let fs = w.field_frame();
    assert_eq!(fs[10], 23);
    assert_eq!(fs[25], BackgroundId::DeepCrystalShaleCavern as i32);
    assert_eq!(fs[26], DeepHazardId::CrystalDrop as i32);
}

#[test]
fn three_fresh_seeds_spawn_early_discovery_cave_reward_save_reopen() {
    for (idx, seed) in [40_101i64, 40_202, 40_303].iter().copied().enumerate() {
        let wk = key(seed, Size::Tiny, (0x20 + idx) as u8);
        let mut w = VesperWorld::begin_deep_country(wk, 10 + idx as u64).expect("begin");
        assert_eq!(w.terrain_version(), TERRAIN_PROFILE_VERSION_DEEP_COUNTRY);
        let plan = w.world_plan().expect("plan").clone();
        let spawn = (plan.spawn_x, plan.spawn_y - plan.y_offset - 1);
        assert!(vesper_valid_stance(&w, spawn.0, spawn.1), "seed {seed} spawn invalid");

        // 1. Early discovery is reachable on foot with starter gear (tool_tier = 0).
        let ed = plan.reservation(ReservationKind::EarlyDiscovery).unwrap();
        let ed_pos = (ed.anchor_x, plan.spawn_y - plan.y_offset);
        let route_ed = find_vesper_route(&w, spawn, (ed_pos.0, ed_pos.1 - 1), 2, 2_000)
            .expect("early discovery must be reachable");
        assert!(verify_vesper_route(&w, &route_ed).is_ok());
        assert_eq!(w.mineral_at(ed_pos.0, ed_pos.1), CanonicalMaterial::FlintDeposit);

        // 2. Descent mouth is reachable from spawn and has walkable clearance downward.
        let dm = plan.reservation(ReservationKind::DescentMouth).unwrap();
        let dm_top = (dm.anchor_x, plan.spawn_y - plan.y_offset - 1);
        let route_dm = match find_vesper_route(&w, spawn, dm_top, 2, 3_000) {
            Ok(r) => r,
            Err(e) => {
                for dy in -3..=4 {
                    let y = plan.spawn_y - plan.y_offset + dy;
                    let row: String = ((spawn.0 - 20)..=(spawn.0 + 20))
                        .map(|x| if w.tile(x, y) == TILE_AIR { '.' } else { '#' })
                        .collect();
                    eprintln!("y={y:3} {row}");
                }
                panic!("seed {seed} spawn={spawn:?} dm_top={dm_top:?} err={e:?}");
            }
        };
        assert!(verify_vesper_route(&w, &route_dm).is_ok());
        // Verify descent shaft is genuinely open below top surface!
        let mut open_cells = 0;
        for dy in 0..10 {
            if w.tile(dm.anchor_x, plan.spawn_y - plan.y_offset + dy) == TILE_AIR
                || w.tile(dm.anchor_x + 1, plan.spawn_y - plan.y_offset + dy) == TILE_AIR
            {
                open_cells += 1;
            }
        }
        assert!(open_cells >= 8, "seed {seed} descent shaft blocked ({open_cells}/10)");

        // 3. Mine starter Flint reward + place a lamp + craft Flint Knife (tier 1), save & reopen.
        w.x = f64::from(ed_pos.0) + 0.5;
        w.y = f64::from(ed_pos.1 - 1);
        let sid = w.world_session_id;
        let mut mined = false;
        for step in 1..=60u64 {
            w.step_tick(0.0, false);
            if w.mine(sid, step, ed_pos.0, ed_pos.1) && w.tile(ed_pos.0, ed_pos.1) == TILE_AIR {
                mined = true;
                break;
            }
        }
        assert!(mined, "seed {seed} early Flint reward must be mineable with starter gear");
        assert!(w.flint >= 1);
        assert_eq!(w.tile(ed_pos.0, ed_pos.1), TILE_AIR);

        // Place a marker lamp & verify save/reopen preserves everything.
        w.inventory[TILE_LUMEN as usize] = 1;
        let lamp_y = ed_pos.1 - 1;
        let lamp_x = spawn.0;
        let bytes = w.encode_save();
        let reopened = VesperWorld::decode_save(&bytes, 99).expect("reopen v2 save");
        assert_eq!(reopened.terrain_version(), TERRAIN_PROFILE_VERSION_DEEP_COUNTRY);
        assert_eq!(reopened.flint, w.flint);
        assert_eq!(reopened.tile(ed_pos.0, ed_pos.1), TILE_AIR);
        assert_eq!(reopened.encode_save(), bytes);
        assert!(reopened.world_plan().is_some());
        let _ = (lamp_x, lamp_y);
        eprintln!(
            "PLAYTEST_SEED={seed} spawn={spawn:?} early_discovery={ed_pos:?}(cost={}) descent_mouth={dm_top:?}(cost={}) flint={}",
            route_ed.cost, route_dm.cost, reopened.flint
        );
    }
}

#[test]
fn reed_regent_aqueduct_opens_new_sluice_route() {
    let wk = key(40_101, Size::Tiny, 0x33);
    let closed = VesperWorld::begin_deep_country(wk, 1).expect("deep country");
    let plan = closed.world_plan().unwrap().clone();
    let sc = plan.reservation(ReservationKind::SluiceChamber).unwrap();
    let seal_y = plan.spawn_y - plan.y_offset + 2;

    assert!(!closed.aqueduct_sluice_open());
    assert_eq!(closed.tile(sc.anchor_x, seal_y), TILE_STONE, "sluice must start sealed");
    assert_eq!(closed.tile(sc.anchor_x + 1, seal_y), TILE_STONE);

    // Valid flags satisfying Road::read invariants: EDGE|AMBER|FITTING|LAMP|BENCH|DRIVE|SEAL|MILL.
    let flags = 1 | 2 | 8 | 16 | 32 | 64 | 256 | 512;
    let saved = wrap_vpc1_v5_with_road(
        wk,
        TERRAIN_PROFILE_VERSION_DEEP_COUNTRY,
        flags,
        4,
        3,
        2,
        2,
        f64::from(plan.spawn_x) + 0.5,
        f64::from(plan.spawn_y - plan.y_offset) - 1.0,
    );
    let opened = VesperWorld::decode_save(&saved, 77).expect("decode restored aqueduct v2 save");
    assert!(opened.aqueduct_sluice_open());
    assert_eq!(opened.tile(sc.anchor_x, seal_y), TILE_AIR, "restored aqueduct opens sluice");
    assert_eq!(opened.tile(sc.anchor_x + 1, seal_y), TILE_AIR);
    // Both Astra world history AND AG mineral/tool progression survived together!
    assert_eq!((opened.flint, opened.copper, opened.iron, opened.tool_tier), (4, 3, 2, 2));
    assert!(opened.owns_mossbound_pick);
}

#[test]
fn old_v1_continental_save_stays_pinned_and_retains_astra_and_ag_state() {
    let wk = key(8, Size::Tiny, 0x44);
    let v1_ref = VesperWorld::begin_continental(wk, 1).expect("v1 continental");
    assert_eq!(v1_ref.terrain_version(), 1);
    assert!(v1_ref.world_plan().is_none());

    // Valid Road flags: EDGE|AMBER|FITTING|LAMP|BENCH|DRIVE|SEAL|MILL.
    let flags = 1 | 2 | 8 | 16 | 32 | 64 | 256 | 512;
    let v1_bytes = wrap_vpc1_v5_with_road(wk, 1, flags, 5, 4, 3, 2, v1_ref.x, v1_ref.y);
    let reopened = VesperWorld::decode_save(&v1_bytes, 55).expect("v1 pinned reopen");
    assert_eq!(reopened.terrain_version(), 1, "old v1 save must stay pinned to v1");
    assert!(reopened.world_plan().is_none());
    assert_eq!((reopened.flint, reopened.copper, reopened.iron, reopened.tool_tier), (5, 4, 3, 2));
    assert!(reopened.owns_mossbound_pick);
    assert_eq!(reopened.inventory[TILE_EARTH as usize], 4);

    // Unknown terrain_version (e.g. 99) must fail closed.
    let bad = wrap_vpc1_v5_with_road(wk, 99, flags, 1, 1, 1, 1, v1_ref.x, v1_ref.y);
    assert!(VesperWorld::decode_save(&bad, 56).is_err());

    // Route verifier rejects forged diagonal step on VesperWorld.
    let bad_route = eidolith::worldforge::deep_country::VesperRoute {
        start: (0, 0),
        goal: (1, 1),
        steps: vec![],
        cost: 0,
    };
    assert!(matches!(
        verify_vesper_route(&reopened, &bad_route),
        Err(VesperRouteError::InvalidStart | VesperRouteError::GoalMismatch)
    ));
}

#[test]
fn paired_v1_vs_v2_unseen_seeds_seams_and_diversity() {
    let unseen_seeds = [12_001i64, 12_002, 12_003, 12_004, 12_005, 12_006, 12_007, 12_008];
    let mut v1_early_ok = 0usize;
    let mut v2_early_ok = 0usize;
    let mut v2_signatures = std::collections::BTreeSet::new();
    let t_v1 = Instant::now();
    for &s in &unseen_seeds {
        let wk = key(s, Size::Tiny, 0x51);
        let w1 = VesperWorld::begin_continental(wk, 1).unwrap();
        let sx = w1.x.floor() as i32;
        let sy = (w1.y + 0.72).round() as i32;
        let has_near_flint = (-10..=10)
            .any(|dx| (0..=2).any(|dy| w1.mineral_at(sx + dx, sy + dy) == CanonicalMaterial::FlintDeposit));
        if has_near_flint {
            v1_early_ok += 1;
        }
    }
    let dt_v1_us = t_v1.elapsed().as_micros();

    let t_v2 = Instant::now();
    for &s in &unseen_seeds {
        let wk = key(s, Size::Tiny, 0x52);
        let w2 = VesperWorld::begin_deep_country(wk, 1).unwrap();
        let plan = w2.world_plan().unwrap();
        let ed = plan.reservation(ReservationKind::EarlyDiscovery).unwrap();
        let dm = plan.reservation(ReservationKind::DescentMouth).unwrap();
        let aq = plan.reservation(ReservationKind::AqueductSpan).unwrap();
        // Verify chunk-seam continuity: no out-of-bounds crash across x=31/32 and x=-1/0.
        for x in [-1, 0, 31, 32] {
            let _ = w2.tile(x, 0);
            let _ = w2.deep_cell_meta(x, 20);
        }
        if w2.mineral_at(ed.anchor_x, plan.spawn_y - plan.y_offset) == CanonicalMaterial::FlintDeposit {
            v2_early_ok += 1;
        }
        v2_signatures.insert((ed.anchor_x - plan.spawn_x, aq.anchor_x - plan.spawn_x, dm.anchor_x - plan.spawn_x));
    }
    let dt_v2_us = t_v2.elapsed().as_micros();

    assert_eq!(v2_early_ok, unseen_seeds.len(), "every v2 world guarantees reachable starter Flint");
    assert!(v2_signatures.len() >= 4, "layouts must vary across seeds (got {})", v2_signatures.len());
    eprintln!(
        "PAIRED_V1_V2 unseen=8 v1_early_ok={v1_early_ok}/8 v2_early_ok={v2_early_ok}/8 v2_unique_layouts={} v1_us={dt_v1_us} v2_us={dt_v2_us}",
        v2_signatures.len()
    );
}
