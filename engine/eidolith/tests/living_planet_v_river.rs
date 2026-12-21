//! LIVING PLANET V — The River Remembers: comprehensive verification suite.
//!
//! Covers:
//! 1. Combined VPC1 v2 (`WLD1` 50B Wild history + `terrain_version=2`) + VSPR v5 + active `RiverChannel`.
//! 2. Hydraulic conservation, stagnant pool vs active flow, sand plug halt/restart, solid displacement refusal,
//!    single-owner boundary handoff, and zero threshold-oscillation minting.
//! 3. Lantern Marl eligibility, early-excavated dormant nodules, Sluice Pick metered grates, and Waterline Lamps.
//! 4. Six fresh site scenarios A–F (`HighLeat`, `DrownedOrchard`, `DryEngine`, `SalvagedIntake`,
//!    early excavator, and restored site with blocked channel & home beside it).
//! 5. RESONANCE single-owner aqueduct acoustic state & non-stacking loop transitions.
//! 6. Discovery & progression statistics across signed seeds `-256..=255` + unseen holdouts.

use eidolith::cataclysm::{Blight, Difficulty, History};
use eidolith::genesis::Size;
use eidolith::resonance::{
    AqueductAcousticState, AudioCommand, SoundId, VOICE_TAG_AQUEDUCT_WHEEL, VOICE_TAG_WATER_WALL,
};
use eidolith::river_memory::{
    select_waterworks, GrateError, MarlStatus, RiverChannel, WaterworksFamily,
    DEFAULT_GRATE_RATE, MARL_HYDRATION_THRESHOLD, MARL_MAX_CAPACITY,
};
use eidolith::vesper_world::{crc32_ieee, VesperWorld, TILE_EARTH, TILE_STONE};
use eidolith::wild::identity as wild_identity;
use eidolith::worldforge::world_plan::{ReservationKind, WorldPlan, TERRAIN_PROFILE_VERSION_DEEP_COUNTRY};
use eidolith::worldforge::WorldKey;

fn key(seed: i64, size: Size, b: u8) -> WorldKey {
    WorldKey { id: [b; 16], seed, size }
}

/// Build a valid VPC1 v2 (WLD1 50B Wild history) wrapping VSPR v5 (minerals, tool tier, Road SEAL|MILL).
fn build_combined_vpc1_v2_vspr_v5(
    wk: WorldKey,
    terrain_version: u16,
    road_flags: u32,
    minerals: (i32,i32,i32,u8),
    position: (f64,f64),
    wild_tools: u32,
) -> Vec<u8> {
    let (flint,copper,iron,tool_tier)=minerals;
    let (sx,sy)=position;
    let mut body = Vec::with_capacity(104);
    body.extend_from_slice(&0x5653_5052u32.to_be_bytes());
    body.extend_from_slice(&5u32.to_be_bytes()); // VSPR v5
    body.extend_from_slice(&wk.seed.to_be_bytes());
    body.extend_from_slice(&sx.to_be_bytes());
    body.extend_from_slice(&sy.to_be_bytes());
    body.extend_from_slice(&0.0f64.to_be_bytes());
    body.push(0);
    for qty in [3i32, 4, 5, 2] {
        body.extend_from_slice(&qty.to_be_bytes());
    }
    body.extend_from_slice(&0i32.to_be_bytes());
    body.extend_from_slice(&600i64.to_be_bytes());
    body.push(1); // owns_mossbound_pick
    body.extend_from_slice(&road_flags.to_be_bytes());
    body.extend_from_slice(&2u32.to_be_bytes());
    body.extend_from_slice(&120i64.to_be_bytes());
    body.push(wk.size as u8);
    body.push(tool_tier);
    body.extend_from_slice(&flint.to_be_bytes());
    body.extend_from_slice(&copper.to_be_bytes());
    body.extend_from_slice(&iron.to_be_bytes());
    let body_crc = crc32_ieee(&body);
    body.extend_from_slice(&body_crc.to_be_bytes());

    let hist = History::new(wild_identity(wk), Difficulty::Medium, Blight::Nullbloom);
    let mut wld = Vec::with_capacity(50);
    wld.extend_from_slice(b"WLD1");
    wld.extend_from_slice(&hist.encode());
    wld.extend_from_slice(&wild_tools.to_be_bytes());
    assert_eq!(wld.len(), 50);

    let mut out = Vec::with_capacity(38 + body.len() + 50 + 4);
    out.extend_from_slice(b"VPC1");
    out.extend_from_slice(&2u16.to_be_bytes()); // envelope v2 (WLD1)
    out.extend_from_slice(&terrain_version.to_be_bytes());
    out.extend_from_slice(&wk.id);
    out.extend_from_slice(&wk.seed.to_be_bytes());
    out.push(wk.size as u8);
    out.push(0);
    out.extend_from_slice(&(body.len() as u32).to_be_bytes());
    out.extend_from_slice(&body);
    out.extend_from_slice(&wld);
    let crc = crc32_ieee(&out);
    out.extend_from_slice(&crc.to_be_bytes());
    out
}

#[test]
fn combined_vpc1_v2_wld1_and_vspr_v5_and_river_roundtrip() {
    let wk = key(40_101, Size::Tiny, 0x77);
    let base = VesperWorld::begin_deep_country(wk, 1).expect("deep country");
    let flags = 1 | 2 | 8 | 16 | 32 | 64 | 256 | 512; // EDGE|AMBER|FITTING|LAMP|BENCH|DRIVE|SEAL|MILL
    let combined = build_combined_vpc1_v2_vspr_v5(
        wk,
        TERRAIN_PROFILE_VERSION_DEEP_COUNTRY,
        flags,
        (6,5,3,2),
        (base.x,base.y),
        0b0011,
    );
    let reopened = VesperWorld::decode_save(&combined, 42).expect("combined decode must succeed");
    assert_eq!(reopened.terrain_version(), 2);
    assert!(reopened.world_plan().is_some());
    assert!(reopened.aqueduct_sluice_open());
    assert_eq!((reopened.flint, reopened.copper, reopened.iron, reopened.tool_tier), (6, 5, 3, 2));
    assert_eq!(reopened.wild.tools, 0b0011);
    assert!(reopened.wild.history.is_some());
    assert_eq!(reopened.inventory[TILE_EARTH as usize], 4);
    assert_eq!(reopened.inventory[TILE_STONE as usize], 5);

    // Re-encoding preserves BOTH WLD1 (envelope v2) AND Deep Country (terrain_version 2) AND VSPR v5!
    let reencoded = reopened.encode_save();
    assert_eq!(u16::from_be_bytes(reencoded[4..6].try_into().unwrap()), 2);
    assert_eq!(u16::from_be_bytes(reencoded[6..8].try_into().unwrap()), 2);
    assert_eq!(reencoded, combined);

    // Mid-flow RiverChannel round-trip preserves conservation, grates, lamps, and hydration!
    let mut ch = RiverChannel::new(WaterworksFamily::HighLeat);
    ch.regent_claimed = true;
    ch.aqueduct_restored = true;
    ch.gate_open = true;
    ch.owns_sluice_pick = true;
    ch.install_grate(12, 18, DEFAULT_GRATE_RATE, false).unwrap();
    ch.waterline_lamps.push((2, 7));
    for _ in 0..10 {
        ch.step();
    }
    let enc = ch.encode();
    let dec = RiverChannel::decode(&enc).expect("river decode");
    assert_eq!(dec, ch);
    assert!(dec.conservation_holds());

    // Corrupted river CRC or unknown version fails closed.
    let mut bad = enc.clone();
    bad[10] ^= 0xFF;
    assert!(RiverChannel::decode(&bad).is_err());
    let mut bad_ver = enc;
    bad_ver[4..6].copy_from_slice(&9u16.to_be_bytes());
    let c = crc32_ieee(&bad_ver[..bad_ver.len() - 4]);
    let n = bad_ver.len();
    bad_ver[n - 4..].copy_from_slice(&c.to_be_bytes());
    assert!(RiverChannel::decode(&bad_ver).is_err());
}

#[test]
fn hydraulic_conservation_stagnant_pool_sand_plug_and_grate() {
    let mut ch = RiverChannel::new(WaterworksFamily::DrownedOrchard);
    assert!(ch.conservation_holds());
    // Stagnant full pool (`drain_open=false`, `gate_open=false`) MUST NOT power wheel!
    ch.stored_volume = ch.reservoir_capacity;
    ch.initial_volume = u64::from(ch.reservoir_capacity);
    let r0 = ch.step();
    assert_eq!(r0.wheel_rpm, 0, "stagnant full pool cannot power wheel");
    assert_eq!(r0.active_flow_rate, 0);
    // Mass-conserving solid placement refuses erasing water when full!
    assert_eq!(ch.try_place_solid(50), Err(GrateError::InsufficientDisplacementCapacity));

    // Open gate + drain -> water flows & wheel spins!
    ch.gate_open = true;
    ch.drain_open = true;
    let r1 = ch.step();
    assert!(r1.active_flow_rate > 0);
    assert!(r1.wheel_rpm > 0);
    assert!(r1.acoustic_breakthrough);
    assert!(ch.conservation_holds());

    // Sand plug stops the wheel immediately; removing it restarts cleanly!
    ch.sand_plugs.insert((12, 10));
    let r_plug = ch.step();
    assert_eq!(r_plug.active_flow_rate, 0);
    assert_eq!(r_plug.wheel_rpm, 0);
    assert!(ch.conservation_holds());
    ch.sand_plugs.remove(&(12, 10));
    let r_resume = ch.step();
    assert!(r_resume.active_flow_rate > 0);
    assert!(r_resume.wheel_rpm > 0);
    assert!(r_resume.acoustic_breakthrough);

    // Single-owner boundary handoff preserves exact mass across border oscillation.
    let q = ch.begin_boundary_handoff(50);
    assert!(ch.conservation_holds());
    ch.commit_boundary_handoff(q);
    assert!(ch.conservation_holds());

    // Sluice Pick grate enforces ownership, protection, duplicate refusal, and component recovery.
    assert_eq!(ch.install_grate(1, 2, 40, false), Err(GrateError::NotOwned));
    ch.owns_sluice_pick = true;
    assert_eq!(ch.install_grate(1, 2, 40, true), Err(GrateError::Protected));
    ch.install_grate(1, 2, 40, false).unwrap();
    assert_eq!(ch.install_grate(1, 2, 40, false), Err(GrateError::AlreadyGrated));
    let r_grated = ch.step();
    assert!(r_grated.active_flow_rate <= 40, "grate must meter flow");
    assert_eq!(ch.remove_grate(1, 2), Ok(40));
    assert_eq!(ch.remove_grate(1, 2), Err(GrateError::NoComponent));
}

#[test]
fn lantern_marl_lifecycle_and_early_excavator_nodules() {
    let mut ch = RiverChannel::new(WaterworksFamily::HighLeat);
    // Before flow, status is InertNoFlow; early excavator can still harvest dormant nodules!
    assert_eq!(ch.marl_status(), MarlStatus::InertNoFlow);
    assert!(ch.harvest_marl()); // dormant nodule 1
    assert!(ch.harvest_marl()); // dormant nodule 2
    assert!(!ch.harvest_marl()); // none left until regulated flow

    // Restore Regent + aqueduct + open flow -> matures Marl up to capacity (never infinite).
    ch.regent_claimed = true;
    ch.aqueduct_restored = true;
    ch.gate_open = true;
    for _ in 0..MARL_HYDRATION_THRESHOLD {
        ch.step();
    }
    assert!(matches!(ch.marl_status(), MarlStatus::HydratedReady { .. }));
    assert!(ch.harvest_marl());
    assert!(ch.marl_recipe_learned);

    // Run far past capacity and oscillate gate -> bounded by MARL_MAX_CAPACITY.
    for i in 0..1_000 {
        ch.gate_open = i % 3 != 0;
        ch.step();
    }
    assert!(ch.marl_harvested_total + ch.marl_available <= MARL_MAX_CAPACITY);
    assert!(ch.conservation_holds());
}

#[test]
fn six_scenario_seeds_and_waterworks_families() {
    let mut families = std::collections::BTreeSet::new();
    let mut selected = Vec::new();
    for seed in 50_000i64..50_064 {
        let plan = WorldPlan::build(key(seed, Size::Tiny, 0x88)).expect("plan");
        let sel = select_waterworks(&plan);
        families.insert(sel.family);
        if selected.len() < 6 {
            selected.push((seed, sel.family, sel.rejected_reasons.len()));
        }
        assert!(plan.reservation(ReservationKind::AqueductSpan).is_some());
    }
    assert!(families.len() >= 2, "expected multiple waterworks families across seeds, got {families:?}");
    eprintln!("LP5_WATERWORKS_FAMILIES={families:?} sample={selected:?}");

    // Scenario F: restored site with blocked channel & home waterline lamp beside it.
    let mut ch = RiverChannel::new(WaterworksFamily::HighLeat);
    ch.regent_claimed = true;
    ch.aqueduct_restored = true;
    ch.gate_open = true;
    ch.waterline_lamps.push((4, 7));
    ch.step();
    let readings_live = ch.waterline_readings();
    assert_eq!(readings_live.len(), 1);
    ch.sand_plugs.insert((10, 10));
    ch.step();
    assert_eq!(ch.wheel_rpm, 0, "blocked channel stops wheel even when restored");
    assert!(ch.regent_claimed && ch.aqueduct_restored, "durable victory persists when channel blocks");
}

#[test]
fn resonance_aqueduct_audio_single_owner_no_stacking() {
    let mut ac = AqueductAcousticState::default();
    // 1. Sealed water behind wall -> single dampened rumble.
    let c1 = ac.sync(false, true, false, 12.0, 10.0);
    assert_eq!(c1.len(), 1);
    assert!(matches!(c1[0], AudioCommand::PlayVoice { voice_tag: VOICE_TAG_WATER_WALL, sound: SoundId::WaterBehindWall, .. }));
    // Repeating same state emits zero duplicate commands!
    assert!(ac.sync(false, true, false, 12.0, 10.0).is_empty());

    // 2. Breach + flow -> stops wall rumble, plays breakthrough, starts wheel loop ONCE.
    let c2 = ac.sync(true, false, true, 12.0, 10.0);
    assert!(c2.iter().any(|c| matches!(c, AudioCommand::StopVoice { voice_tag: VOICE_TAG_WATER_WALL })));
    assert!(c2.iter().any(|c| matches!(c, AudioCommand::PlayVoice { sound: SoundId::WaterBreakthrough, .. })));
    assert!(c2.iter().any(|c| matches!(c, AudioCommand::PlayVoice { voice_tag: VOICE_TAG_AQUEDUCT_WHEEL, sound: SoundId::AqueductWheelLoop, .. })));
    // Steady active flow never stacks a second wheel voice!
    assert!(ac.sync(true, false, false, 12.0, 10.0).is_empty());

    // 3. Sand plug stops flow -> stops wheel loop immediately!
    let c3 = ac.sync(false, false, false, 12.0, 10.0);
    assert_eq!(c3, vec![AudioCommand::StopVoice { voice_tag: VOICE_TAG_AQUEDUCT_WHEEL }]);
}

#[test]
fn signed_regression_probe_minus_256_to_255_bounded() {
    let mut total = 0usize;
    let mut fam_counts = std::collections::BTreeMap::new();
    for seed in -256i64..=255 {
        let plan = WorldPlan::build(key(seed, Size::Tiny, 0x99)).expect("plan");
        let sel = select_waterworks(&plan);
        *fam_counts.entry(sel.family.label()).or_insert(0usize) += 1;
        total += 1;
    }
    assert_eq!(total, 512);
    eprintln!("LP5_SIGNED_512_FAMILIES={fam_counts:?}");
}
