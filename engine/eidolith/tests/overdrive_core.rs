//! WorldForge VII — OVERDRIVE test & regression suite.

use eidolith::genesis::Size;
use eidolith::worldforge::cosmogenesis::materials::CosmoMatter;
use eidolith::worldforge::overdrive::{
    discover_broken_ridge_seed, run_broken_ridge_experiment, ActiveAlchemySolver, AiActor,
    AiGoal, AiSpeciesKind, EcoPatch, EcologySim, FlightEvent, FlightRecorder, FlightTrigger,
    LightEmitter, LightRgb, LightingField, LocomotionClass, MotionPhase, RevisionedViewCache,
    ViewCacheKey,
};

#[test]
fn view_cache_stationary_noop_strip_scroll_poison_and_world_switch() {
    let mut vc = RevisionedViewCache::new(16, 12);
    vc.poison_for_test();
    let k_a = ViewCacheKey { world_id: [1; 16], session_gen: 1, content_rev: 1 };
    let sample = |x: i32, y: i32| ((x.wrapping_mul(7) ^ y.wrapping_mul(13)) & 31) as u8;

    assert!(vc.update(k_a, 0, 0, sample));
    assert_eq!(vc.stats.full_rebuilds, 1);

    // Stationary camera -> ZERO regeneration!
    let prev_regen = vc.stats.cells_regenerated;
    assert!(!vc.update(k_a, 0, 0, sample));
    assert_eq!(vc.stats.no_op_hits, 1);
    assert_eq!(vc.stats.cells_regenerated, prev_regen);

    // 1-tile pan -> strip update reuses overlap & matches exact full reference!
    assert!(vc.update(k_a, 1, 0, sample));
    assert_eq!(vc.stats.strip_updates, 1);
    for y in 0..12 {
        for x in 0..16 {
            assert_eq!(vc.cells()[y * 16 + x], sample(1 + x as i32, y as i32));
        }
    }

    // World switch MUST trigger full rebuild (never leak previous world tiles!).
    let k_b = ViewCacheKey { world_id: [2; 16], session_gen: 2, content_rev: 1 };
    assert!(vc.update(k_b, 1, 0, |_, _| 7));
    assert_eq!(vc.stats.full_rebuilds, 2);
    assert!(vc.cells().iter().all(|&m| m == 7));
}

#[test]
fn incremental_lighting_sky_occlusion_emitter_removal_and_parity() {
    let mut lf = LightingField::new(0, 0, 16, 16, LightRgb { r: 220, g: 230, b: 255 });
    let abs = |x: i32, y: i32| if y == 6 && x != 8 { 255 } else { 20 };

    lf.rebuild_reference(abs);
    // Direct sunlight shines straight down open shaft x=8, blocked under solid roof x=2!
    assert!(lf.get(8, 8).max_chan() > 100);
    assert!(lf.get(2, 12).max_chan() < lf.get(8, 8).max_chan());

    // Add colored emitter underground, then remove it -> old light vanishes completely!
    lf.add_emitter(LightEmitter { id: 42, x: 2, y: 12, color: LightRgb { r: 255, g: 80, b: 40 } });
    lf.rebuild_reference(abs);
    assert_eq!(lf.get(2, 12).r, 255);

    lf.remove_emitter(42);
    lf.rebuild_reference(abs);
    assert!(lf.get(2, 12).r < 255);
}

#[test]
fn active_sim_gas_pressure_cooling_and_zero_conservation_residual() {
    let mut sim = ActiveAlchemySolver::new();
    // 500 sleeping rock blocks (must NOT be scanned every tick!)
    for x in 0..500 {
        sim.set_cell(x, 20, CosmoMatter::Stone, 1000, 200, 0);
    }
    // 1 pressurized hot steam pocket venting up
    sim.set_cell(10, 10, CosmoMatter::Steam, 1000, 1200, 300);
    for _ in 0..5 {
        sim.step(32);
    }
    assert_eq!(sim.stats.conservation_residual, 0, "conservation residual must be EXACT 0!");
    assert!(sim.stats.pressure_events >= 1);
    assert!(sim.get(10, 5).is_some_and(|c| c.matter == CosmoMatter::Steam && c.temp_d10 < 1200));
}

#[test]
fn ai_behaviors_and_idempotent_ecology() {
    let mut grazer = AiActor::new(1, AiSpeciesKind::Grazer, LocomotionClass::Ground, 10, 10);
    grazer.sense_noise(12, 10, 8);
    assert_eq!(grazer.goal, AiGoal::FleeToCover);
    grazer.tick(|_, _| CosmoMatter::Air, &[]);
    assert!(grazer.x < 10);

    let mut burrower = AiActor::new(2, AiSpeciesKind::Burrower, LocomotionClass::Burrow, 0, 5);
    burrower.tick(|x, y| if x == 1 && y == 5 { CosmoMatter::Stone } else { CosmoMatter::Loam }, &[]);
    assert_eq!(burrower.goal, AiGoal::RerouteAroundStone);
    assert_eq!(burrower.y, 6);

    let mut titan = AiActor::new(3, AiSpeciesKind::TitanProbe, LocomotionClass::Ground, 0, 0);
    let mut phases = Vec::new();
    for _ in 0..6 {
        titan.tick(|_, _| CosmoMatter::Air, &[]);
        phases.push(titan.motion);
    }
    assert!(phases.contains(&MotionPhase::Telegraph));
    assert!(phases.contains(&MotionPhase::Commit));
    assert!(phases.contains(&MotionPhase::Miss));
    assert!(phases.contains(&MotionPhase::Recover));

    // Ecology reload idempotence: advancing twice to same tick grants ZERO duplicate growth!
    let mut eco = EcologySim::new();
    eco.patches.insert(1, EcoPatch {
        patch_id: 1, moisture: 600, light: 800, nutrients: 500, canopy: 400, biomass: 100, dormant: false, last_tick: 0,
    });
    let r1 = eco.advance_to(10);
    let b1 = eco.patches[&1].biomass;
    let r2 = eco.advance_to(10); // reload same tick!
    assert!(r1.patches_grown == 1 && b1 > 100);
    assert_eq!(r2.patches_grown, 0);
    assert_eq!(eco.patches[&1].biomass, b1);
}

#[test]
fn broken_ridge_natural_discovery_and_three_sibling_outcomes() {
    let site = discover_broken_ridge_seed(20261220, 64, Size::Tiny)
        .expect("should discover a natural perched reservoir over a buried hall");
    assert!(site.water_top_y < site.buried_hall_y);

    let ctrl = run_broken_ridge_experiment("untouched_control");
    let cut = run_broken_ridge_experiment("direct_cut");
    let braced = run_broken_ridge_experiment("braced_diversion");
    assert!(!ctrl.water_drained && !ctrl.lower_basin_flooded);
    assert!(cut.water_drained && cut.lower_basin_flooded);
    assert!(braced.brace_held && !braced.lower_basin_flooded);
}

#[test]
fn flight_recorder_latches_on_severe_stall() {
    let mut fr = FlightRecorder::new(8, 100_000);
    fr.record(FlightEvent { frame_id: 1, frame_us: 4000, ..Default::default() });
    fr.record(FlightEvent { frame_id: 2, frame_us: 150_000, ..Default::default() }); // stall!
    assert_eq!(fr.trigger, FlightTrigger::SevereStall);
    assert_eq!(fr.latched_snapshot.len(), 2);
}
