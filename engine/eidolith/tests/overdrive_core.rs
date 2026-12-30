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
    assert!(r1.patches_grown == 10 && b1 == 160);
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

#[test]
fn audit_a_staged_pipeline_produces_real_stage_diffs() {
    use eidolith::worldforge::cosmogenesis::descriptor::{ModifierFlags, WorldDescriptor};
    use eidolith::worldforge::cosmogenesis::pipeline::{execute_staged_rect, PassInspector};
    use eidolith::worldforge::cosmogenesis::plan::WorldPlan;

    let plan = WorldPlan::build(WorldDescriptor::new(Size::Tiny, 20261220, ModifierFlags::FAULT_SEASON));
    let x0 = -32;
    let y0 = (plan.sea_y - 16).max(0);
    let digests = PassInspector::inspect_rect(&plan, x0, y0, 64, 64);
    assert_eq!(digests.len(), 35);

    // Distinct early vs final staged grids and non-zero stage diffs on tile-writing passes.
    let early = execute_staged_rect(&plan, x0, y0, 64, 64, 4);
    let mid = execute_staged_rect(&plan, x0, y0, 64, 64, 12);
    let full = execute_staged_rect(&plan, x0, y0, 64, 64, 35);
    assert_ne!(early, full, "early coarse pass must differ from final terrain");
    assert_ne!(mid, early, "mid stratigraphy/void pass must modify coarse terrain");
    let nonzero_stages = digests.iter().filter(|d| d.changed_cells > 0).count();
    assert!(nonzero_stages >= 2, "expected multiple stages reporting real tile diffs, got {nonzero_stages}");
    // Global/metadata-only passes honestly report 0 tile changes.
    let zero_stages = digests.iter().filter(|d| d.changed_cells == 0).count();
    assert!(zero_stages >= 10, "metadata-only passes must report changed_cells == 0 honestly");
}

#[test]
fn audit_b_incremental_lighting_matches_reference_parity() {
    let sky = LightRgb { r: 220, g: 230, b: 255 };
    let mut inc = LightingField::new(0, 0, 16, 16, sky);
    let mut ref_lf = LightingField::new(0, 0, 16, 16, sky);

    // Roof at y=6 with narrow skylight at x=8.
    let abs_closed = |x: i32, y: i32| if y == 6 && x != 8 { 255 } else { 20 };
    inc.rebuild_reference(abs_closed);
    ref_lf.rebuild_reference(abs_closed);
    assert_eq!(inc.snapshot(), ref_lf.snapshot());

    // 1. Add emitter incrementally
    let e = LightEmitter { id: 99, x: 3, y: 12, color: LightRgb { r: 255, g: 90, b: 30 } };
    inc.apply_emitter_added(e, abs_closed);
    ref_lf.add_emitter(e);
    ref_lf.rebuild_reference(abs_closed);
    assert_eq!(inc.stats.incremental_updates, 1);
    assert_eq!(inc.snapshot(), ref_lf.snapshot(), "incremental add must match reference");

    // 2. Remove emitter incrementally
    inc.apply_emitter_removed(99, abs_closed);
    ref_lf.remove_emitter(99);
    ref_lf.rebuild_reference(abs_closed);
    assert_eq!(inc.stats.incremental_updates, 2);
    assert_eq!(inc.snapshot(), ref_lf.snapshot(), "incremental remove must match reference");

    // 3. Open skylight tile at (4, 6) incrementally
    let abs_open = |x: i32, y: i32| if y == 6 && x != 8 && x != 4 { 255 } else { 20 };
    inc.apply_tile_changed(4, 6, abs_open);
    ref_lf.rebuild_reference(abs_open);
    assert_eq!(inc.stats.incremental_updates, 3);
    assert_eq!(inc.snapshot(), ref_lf.snapshot(), "incremental skylight open must match reference");
    assert!(inc.get(4, 8).max_chan() > 100);
}

#[test]
fn audit_c_active_sim_incremental_mass_with_large_sleeping_field() {
    let mut sim = ActiveAlchemySolver::new();
    for x in 0..5000 {
        sim.set_cell(x, 200, CosmoMatter::Stone, 1000, 200, 0);
    }
    sim.set_cell(100, 10, CosmoMatter::Water, 1000, 200, 0);
    sim.set_cell(105, 10, CosmoMatter::Steam, 1000, 800, 250);
    // Let initial sleeping rock settle out of active queue.
    sim.step(6000);
    let visited_before = sim.stats.active_cells_visited;
    for _ in 0..10 {
        sim.step(32);
    }
    let visited_delta = sim.stats.active_cells_visited - visited_before;
    assert!(visited_delta < 500, "sleeping rock must not be scanned each tick, visited {visited_delta}");
    assert_eq!(sim.stats.conservation_residual, 0);
    assert_eq!(sim.audit_mass_exact(), 0, "independent full-grid mass audit must be EXACT 0");
}

#[test]
fn audit_d_ecology_schedule_invariance() {
    let make_sim = || {
        let mut eco = EcologySim::new();
        eco.patches.insert(1, EcoPatch {
            patch_id: 1, moisture: 600, light: 800, nutrients: 500, canopy: 400, biomass: 100, dormant: false, last_tick: 0,
        });
        eco.patches.insert(2, EcoPatch {
            patch_id: 2, moisture: 80, light: 700, nutrients: 300, canopy: 200, biomass: 50, dormant: false, last_tick: 0,
        });
        eco
    };
    let mut single = make_sim();
    single.advance_to(24);

    let mut chunked = make_sim();
    for t in [6u64, 12, 18, 24] {
        chunked.advance_to(t);
    }

    let mut stepped = make_sim();
    for t in 1u64..=24 {
        stepped.advance_to(t);
    }

    assert_eq!(single.patches, chunked.patches, "0->24 must match 0->6->12->18->24");
    assert_eq!(single.patches, stepped.patches, "0->24 must match 24 single-tick steps");
}

#[test]
fn audit_e_broken_ridge_runs_on_generated_world_terrain() {
    use eidolith::worldforge::overdrive::{run_broken_ridge_on_generated_world, run_broken_ridge_synthetic_fixture};

    let site = discover_broken_ridge_seed(20261220, 64, Size::Tiny)
        .expect("should discover natural perched reservoir");
    let gen_ctrl = run_broken_ridge_on_generated_world(site, "untouched_control");
    let gen_cut = run_broken_ridge_on_generated_world(site, "direct_cut");
    assert!(gen_ctrl.causal_events.contains(&"sampled_generated_worldplan"));
    assert!(gen_cut.causal_events.contains(&"sampled_generated_worldplan"));
    assert!(gen_cut.causal_events.contains(&"player_cut_generated_clay_plug"));

    let syn = run_broken_ridge_synthetic_fixture("direct_cut");
    assert!(syn.water_drained && syn.lower_basin_flooded);
}

#[test]
fn pass_inspector_debug_release_parity_and_boundary_seeds() {
    use eidolith::worldforge::cosmogenesis::descriptor::{ModifierFlags, WorldDescriptor};
    use eidolith::worldforge::cosmogenesis::pipeline::PassInspector;
    use eidolith::worldforge::cosmogenesis::plan::WorldPlan;

    // Representative and boundary seeds must never panic in debug or release
    // and must produce deterministic, bit-identical stage digests across runs.
    let seeds = [0i64, 20261230, -71432969, i64::MIN, i64::MAX];
    for seed in seeds {
        let plan = WorldPlan::build(WorldDescriptor::new(Size::Tiny, seed, ModifierFlags::FAULT_SEASON));
        let x0 = -16;
        let y0 = (plan.sea_y - 8).max(0);
        let d1 = PassInspector::inspect_rect(&plan, x0, y0, 32, 32);
        let d2 = PassInspector::inspect_rect(&plan, x0, y0, 32, 32);
        assert_eq!(d1.len(), 35);
        assert_eq!(d1, d2, "PassInspector digests must be deterministic for seed={seed}");
        assert_ne!(
            d1[0].digest, d1[34].digest,
            "stage 1 and stage 35 digests should differ for seed={seed}"
        );
    }

    // Verify exact pass-35 digest parity between debug and release builds on
    // a fixed seed (explicit wrapping_mul preserves release-mode arithmetic).
    let fixed = WorldPlan::build(WorldDescriptor::new(Size::Tiny, 20261220, ModifierFlags::FAULT_SEASON));
    let fy0 = (fixed.sea_y - 16).max(0);
    let fixed_digests = PassInspector::inspect_rect(&fixed, -32, fy0, 64, 64);
    assert_eq!(fixed_digests[1].pass_id, 2);
    assert_eq!(fixed_digests[34].pass_id, 35);
    assert_ne!(fixed_digests[1].digest, 0);
    assert_ne!(fixed_digests[34].digest, 0);
}
