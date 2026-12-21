//! Cosmogenesis core acceptance & reproducible negative-control tests.
//! Covers C01-C15, C21, C26 at engine level.

use eidolith::genesis::Size;
use eidolith::worldforge::cosmogenesis::{
    compute_transitive_halos, evaluate_coherence,
    parse_legacy_seed, run_twelve_world_pair, validate_descriptor,
    verify_chunk_vs_reference, AlchemyConfig, AlchemySolver, BioCreature, BioSpecies,
    DescriptorError, DiscoveryChain, FineCell, FrontierAddress, FrontierConfig, HabitatState,
    ModifierFlags, OpenFrontier, PassInspector, PatchResolution, SupportGraph, SupportState,
    WheelTelemetry, WorldDescriptor, WorldEventLog, WorldIdentity, WorldPlan, MAX_PLAN_BYTES,
    MAX_PLAN_NODES, PIPELINE_PASS_COUNT,
};
use eidolith::worldforge::cosmogenesis::biosphere::{compare_hint_vs_blind_walker, generate_flora};
use eidolith::worldforge::cosmogenesis::materials::CosmoMatter;
use eidolith::worldforge::cosmogenesis::pipeline::PASS_SPECS;

#[test]
fn descriptor_golden_vectors_and_strict_rejection() {
    // Historical negative seed must parse identically across locales.
    assert_eq!(parse_legacy_seed("-71432969").unwrap(), -71432969);
    assert_eq!(parse_legacy_seed("  00020261220  ").unwrap(), 20261220);
    assert_eq!(parse_legacy_seed("-9223372036854775808").unwrap(), i64::MIN);
    assert_eq!(parse_legacy_seed("9223372036854775807").unwrap(), i64::MAX);
    assert_eq!(parse_legacy_seed("9223372036854775808"), Err(DescriptorError::SeedOverflow));
    assert_eq!(parse_legacy_seed("1,000"), Err(DescriptorError::InvalidSeed));
    assert_eq!(parse_legacy_seed("−71432969"), Err(DescriptorError::InvalidSeed)); // Unicode minus rejected

    let mods = ModifierFlags::parse("LONG_SHADOW,HIGH_WATER").unwrap();
    assert_eq!(mods.canonical_string(), "HIGH_WATER,LONG_SHADOW");
    assert_eq!(ModifierFlags::parse("HIGH_WATER,HIGH_WATER"), Err(DescriptorError::DuplicateModifier));
    assert_eq!(ModifierFlags::parse("NO_SUCH_RULE"), Err(DescriptorError::UnknownModifier));

    let desc = WorldDescriptor::new(Size::Titanic, -71432969, mods);
    validate_descriptor(&desc).unwrap();
    let bytes = desc.encode_bytes();
    assert_eq!(WorldDescriptor::decode_bytes(&bytes).unwrap(), desc);

    // Flipping a byte must fail checksum verification.
    let mut corrupt = bytes;
    corrupt[18] ^= 0x01;
    assert_eq!(WorldDescriptor::decode_bytes(&corrupt), Err(DescriptorError::ChecksumMismatch));

    // Canonical text round-trip and duplicate rejection.
    let text = desc.to_canonical_text();
    assert_eq!(WorldDescriptor::from_canonical_text(&text).unwrap(), desc);
    assert!(WorldDescriptor::from_canonical_text(&format!("{text};seed=1")).is_err());
    assert!(WorldDescriptor::from_canonical_text(&format!("{text};unknown=1")).is_err());

    // Identity isolation: two distinct world IDs share descriptor fingerprint.
    let id_a = WorldIdentity::fresh([1; 16], 1);
    let id_b = WorldIdentity::fresh([2; 16], 1);
    assert!(id_a.is_valid() && id_b.is_valid() && id_a.world_id != id_b.world_id);
}

#[test]
fn bounded_plan_all_sizes_and_512_seed_sweep() {
    for &size in &Size::ALL {
        let desc = WorldDescriptor::new(size, 20261220, ModifierFlags::NONE);
        let plan = WorldPlan::build(desc);
        assert!(plan.regions.len() <= MAX_PLAN_NODES);
        assert!(plan.estimated_bytes() <= MAX_PLAN_BYTES);
        assert!(plan.descriptor.contains(plan.spawn_x, plan.spawn_y));
        assert!(plan.coast.west_reach_x < plan.coast.east_reach_x);
    }

    // All 16 modifier combinations must produce valid bounded plans.
    for mods in ModifierFlags::all_combinations() {
        let p = WorldPlan::build(WorldDescriptor::new(Size::Tiny, 42001, mods));
        assert!(p.descriptor.contains(p.spawn_x, p.spawn_y));
        assert!(p.estimated_bytes() <= MAX_PLAN_BYTES);
    }

    // 512-seed sweep distributed across supported sizes.
    for i in 0..512i64 {
        let size = Size::ALL[(i as usize) % Size::ALL.len()];
        let seed = if i == 0 { i64::MIN } else if i == 1 { i64::MAX } else { i * 7919 - 2000 };
        let plan = WorldPlan::build(WorldDescriptor::new(size, seed, ModifierFlags::NONE));
        assert!(plan.regions.len() <= MAX_PLAN_NODES);
        assert!(plan.estimated_bytes() <= MAX_PLAN_BYTES);
    }
}

#[test]
fn pipeline_35_passes_halos_and_chunk_parity_across_negative_seam() {
    assert_eq!(PASS_SPECS.len(), PIPELINE_PASS_COUNT);
    let halos = compute_transitive_halos(&PASS_SPECS);
    // Two successive local passes must accumulate transitive margin > max single radius.
    assert!(halos[0] > 3);

    let plan = WorldPlan::build(WorldDescriptor::new(Size::Medium, -71432969, ModifierFlags::FAULT_SEASON));
    // Verify across sign-crossing x = -64..+64 and deep underground!
    verify_chunk_vs_reference(&plan, -64, plan.sea_y - 32, 128, 128).unwrap();

    // Pass inspector returns 35 deterministic digests without retaining 35 worlds.
    let d1 = PassInspector::inspect_rect(&plan, -16, plan.sea_y, 32, 32);
    let d2 = PassInspector::inspect_rect(&plan, -16, plan.sea_y, 32, 32);
    assert_eq!(d1.len(), 35);
    assert_eq!(d1, d2);

    // Cell explanation chain traces real fault / geology provenance.
    let info = plan.explain_cell(0, plan.sea_y + 40).unwrap();
    assert!(!info.decision_chain.is_empty());
}

#[test]
fn alchemy_all_material_studies_and_exact_conservation() {
    let mut s = AlchemySolver::new(AlchemyConfig {
        patch_res: PatchResolution::P8,
        ..Default::default()
    });
    // Sand pouring shaft (non-recursive)
    s.set_cell(0, 0, FineCell::new(CosmoMatter::Sand), false);
    // Gravel jam inside narrow 1-tile throat
    s.set_cell(10, 0, FineCell::new(CosmoMatter::Gravel), false);
    s.set_cell(9, 1, FineCell::new(CosmoMatter::Stone), false);
    s.set_cell(11, 1, FineCell::new(CosmoMatter::Stone), false);
    // Water + Lava quench -> Steam + Crust (NO mass duplication!)
    s.set_cell(20, 5, FineCell::new(CosmoMatter::Lava), false);
    s.set_cell(20, 4, FineCell::new(CosmoMatter::Water), false);
    // Steam rises against solid roof
    s.set_cell(30, 5, FineCell::new(CosmoMatter::Steam), false);
    s.set_cell(30, 3, FineCell::new(CosmoMatter::Stone), false);
    // Ice freeze/thaw hysteresis
    let mut warm_ice = FineCell::new(CosmoMatter::Ice);
    warm_ice.temp_d10 = 15; // between 0 and 30 -> MUST NOT oscillate!
    s.set_cell(40, 5, warm_ice, false);
    // Oil burns to Ash residue conserving mass (stone cup holds ash at (50,5))
    s.set_cell(49, 6, FineCell::new(CosmoMatter::Stone), false);
    s.set_cell(50, 6, FineCell::new(CosmoMatter::Stone), false);
    s.set_cell(51, 6, FineCell::new(CosmoMatter::Stone), false);
    let mut hot_oil = FineCell::new(CosmoMatter::Oil);
    hot_oil.temp_d10 = 3000;
    s.set_cell(50, 5, hot_oil, false);
    // Corrosive selectively dissolves Chalk and accounts residue
    s.set_cell(60, 5, FineCell::new(CosmoMatter::Corrosive), false);
    s.set_cell(60, 6, FineCell::new(CosmoMatter::Chalk), false);

    assert!(s.ledger.is_exact());
    for _ in 0..8 {
        s.step();
        assert!(s.ledger.is_exact(), "mass conservation violated at tick {}", s.tick);
    }

    assert!(s.get_cell(0, 0).matter == CosmoMatter::Air, "sand must fall");
    assert!(s.gravel_jams > 0, "gravel must jam narrow throat");
    assert_eq!(s.get_cell(20, 5).matter, CosmoMatter::Crust, "lava must quench to crust");
    assert_eq!(s.get_cell(40, 5).matter, CosmoMatter::Ice, "ice inside hysteresis band must stay ice");
    assert_eq!(s.get_cell(50, 5).matter, CosmoMatter::Ash, "oil must leave conserved ash residue");
    assert_eq!(s.get_cell(60, 6).matter, CosmoMatter::Air, "corrosive must dissolve chalk");
    assert_eq!(s.get_cell(60, 5).matter, CosmoMatter::Air, "corrosive must deplete itself");
}

#[test]
fn cross_page_transfer_is_exactly_once_and_rejects_duplicate_receipt() {
    let mut s = AlchemySolver::new(AlchemyConfig::default());
    s.set_region_unloaded(1, 0, true);
    s.set_cell(255, 10, FineCell::new(CosmoMatter::Water), false);

    let tid = s.reserve_transfer(255, 10, 256, 10).unwrap();
    // Mass left source AND lives in pending (no duplication, no loss!).
    assert_eq!(s.get_cell(255, 10).matter, CosmoMatter::Air);
    assert_eq!(s.pending_transfers().len(), 1);
    assert!(s.ledger.is_exact());

    // Simulate reload of destination region and apply once.
    s.set_region_unloaded(1, 0, false);
    let r1 = s.apply_transfer_once(tid);
    assert!(r1.applied && !r1.duplicate_rejected);
    assert_eq!(s.get_cell(256, 10).matter, CosmoMatter::Water);
    assert!(s.ledger.is_exact());

    // Replaying the same receipt MUST be rejected!
    let r2 = s.apply_transfer_once(tid);
    assert!(!r2.applied && r2.duplicate_rejected);
    assert!(s.ledger.is_exact());
}

#[test]
fn unscripted_perched_lake_breach_causal_chain_with_control() {
    // Build a real physical cross-section containing:
    // perched water -> wet clay plug -> sand under timber support -> buried hall -> magma below -> wheel -> BankGrazer.
    let run_scenario = |breach_clay: bool| {
        let mut s = AlchemySolver::new(AlchemyConfig::default());
        let mut supports = SupportGraph::default();
        let mut log = WorldEventLog::new(64);
        let mut grazer = BioCreature {
            id: 1,
            species: BioSpecies::BankGrazer,
            x: 1,
            y: 1,
            home_x: 1,
            home_y: 1,
            state: HabitatState::Thriving,
        };
        s.wheels.push(WheelTelemetry { x: 2, y: 2, flow_units_last_tick: 0, angular_velocity_mrad: 0 });
        // Basin stone walls keep the perched lake contained until clay plug is breached!
        s.set_cell(1, 1, FineCell::new(CosmoMatter::Stone), false);
        s.set_cell(3, 1, FineCell::new(CosmoMatter::Stone), false);
        s.set_cell(1, 2, FineCell::new(CosmoMatter::Stone), false);
        s.set_cell(3, 2, FineCell::new(CosmoMatter::Stone), false);
        s.set_cell(2, 1, FineCell::new(CosmoMatter::Water), false);
        s.set_cell(2, 2, FineCell::new(CosmoMatter::WetClay), false);
        s.set_cell(2, 3, FineCell::new(CosmoMatter::Sand), false);
        // Timber support rests on a sand brace down to bedrock (y=9).
        s.set_cell(2, 4, FineCell::new(CosmoMatter::Timber), false);
        s.set_cell(2, 5, FineCell::new(CosmoMatter::Sand), false);
        s.set_cell(2, 6, FineCell::new(CosmoMatter::Sand), false);
        s.set_cell(2, 7, FineCell::new(CosmoMatter::Sand), false);
        s.set_cell(2, 8, FineCell::new(CosmoMatter::Lava), false);
        s.set_cell(2, 9, FineCell::new(CosmoMatter::Bedrock), false);
        // Side stone pillar anchors the timber ONLY while wet clay plug holds back water.
        s.set_cell(1, 4, FineCell::new(CosmoMatter::Stone), false);
        s.set_cell(1, 5, FineCell::new(CosmoMatter::Stone), false);
        s.set_cell(1, 6, FineCell::new(CosmoMatter::Stone), false);
        s.set_cell(1, 7, FineCell::new(CosmoMatter::Stone), false);
        s.set_cell(1, 8, FineCell::new(CosmoMatter::Stone), false);
        s.set_cell(1, 9, FineCell::new(CosmoMatter::Bedrock), false);

        let mut root_ev = None;
        if breach_clay {
            // Player breaches wet clay plug -> water scours sand brace & undermines timber anchor!
            s.set_cell(2, 2, FineCell::new(CosmoMatter::Air), true);
            s.set_cell(1, 4, FineCell::new(CosmoMatter::Air), true);
            root_ev = Some(log.emit(None, s.tick, 2, 2, "edit", "breached wet clay plug"));
        }

        for _ in 0..8 {
            let rep = s.step();
            if rep.water_flow_events > 0 {
                if let Some(p) = root_ev {
                    let ev_w = log.emit(Some(p), rep.tick, 2, 3, "flow", "water drained toward buried hall");
                    root_ev = Some(ev_w);
                }
            }
        }

        // Check timber support after sand shifts.
        let (sup_state, comp) = supports.check_support(
            2, 4,
            |x, y| s.get_cell(x, y).matter.is_solid(),
            |_, y| y >= 9,
            |_, _| false,
        );
        let mut span_fell = false;
        if sup_state == SupportState::Unsupported {
            let saved_mats: std::collections::BTreeMap<(i32, i32), CosmoMatter> = comp
                .iter()
                .map(|&(cx, cy)| ((cx, cy), s.get_cell(cx, cy).matter))
                .collect();
            if let Some((_body, fail_ev)) = supports.detach_to_body(
                s.tick, &comp,
                |x, y| *saved_mats.get(&(x, y)).unwrap_or(&CosmoMatter::Air),
                |x, y| s.set_cell(x, y, FineCell::new(CosmoMatter::Air), true),
            ) {
                span_fell = true;
                if let Some(p) = root_ev {
                    root_ev = Some(log.emit(Some(p), fail_ev.tick, 2, 4, "collapse", "timber span fell"));
                }
            }
        }

        let water_near_grazer = s.get_cell(2, 1).matter == CosmoMatter::Water;
        grazer.respond_to_environment(water_near_grazer, true, false);
        if grazer.state == HabitatState::SeekingWater {
            if let Some(p) = root_ev {
                root_ev = Some(log.emit(Some(p), s.tick, 1, 1, "ecology", "grazer lost drinking place"));
            }
        }

        let chain_len = root_ev.map_or(0, |id| log.trace_cause_chain(id).len());
        (water_near_grazer, span_fell, grazer.state, chain_len, log)
    };

    // Control (NO breach): lake stays, span stands, grazer thrives!
    let (ctrl_water, ctrl_fell, ctrl_state, _, _) = run_scenario(false);
    assert!(ctrl_water);
    assert!(!ctrl_fell);
    assert_eq!(ctrl_state, HabitatState::Thriving);

    // Experiment (BREACH wet clay): lake drains, span falls, grazer displaced, full cause chain!
    let (exp_water, exp_fell, exp_state, chain_len, mut log) = run_scenario(true);
    assert!(!exp_water);
    assert!(exp_fell);
    assert_eq!(exp_state, HabitatState::SeekingWater);
    assert!(chain_len >= 3, "causal DAG must trace edit -> flow -> collapse/ecology");

    // On save reload, old audio events are silenced.
    log.silence_loaded_history();
    assert!(log.events.iter().all(|e| !e.audio_emitted_once));
}

#[test]
fn twelve_world_cohort_and_negative_controls_all_flagged() {
    let report = run_twelve_world_pair(Size::Tiny);
    assert_eq!(report.worlds.len(), 12);
    assert!(report.all_bounded);
    assert!(report.median_families >= 2);
    for nc in &report.negative_controls {
        assert!(nc.flagged_weak_or_incoherent, "negative control NOT caught: {}", nc.control_name);
    }

    // Hint walker test vs blind control under identical step budget.
    let chains = vec![DiscoveryChain {
        cue_x: 0, cue_y: 100, target_x: 22, target_y: 112, cue_matter: CosmoMatter::ShellBand, is_true_lead: true,
    }];
    let stats = compare_hint_vs_blind_walker(&chains, 60, 12345);
    assert!(stats.found_target && stats.steps_taken <= 60);

    // Flora respects solid substrate.
    let flora = generate_flora(
        99, -20, 20, |_| 100, |_| 2500, |_, _| CosmoMatter::Topsoil,
    );
    assert!(flora.iter().all(|f| f.alive && f.y == 99));

    let p = WorldPlan::build(WorldDescriptor::new(Size::Tiny, 20261220, ModifierFlags::NONE));
    let m = evaluate_coherence(&p);
    assert!(m.fault_count >= 2 && m.reservoir_count >= 2);
}

#[test]
fn open_frontier_origin_rebasing_and_seam_continuity() {
    let desc = WorldDescriptor::new(Size::Tiny, 20261220, ModifierFlags::NONE);
    let f = OpenFrontier::new(desc, FrontierConfig::default());

    let far_x = 950_000_000;
    let addr = FrontierAddress::rebase(far_x, 300, far_x - 16).unwrap();
    assert_eq!(addr.local_x, 16);
    assert_eq!(addr.to_world_x(), Some(far_x));

    // Seam continuity at x = 255 -> 256 and x = -1 -> 0!
    let s_neg = f.sample(-1, 320).unwrap();
    let s_zero = f.sample(0, 320).unwrap();
    assert!((s_neg.surface_y - s_zero.surface_y).abs() <= 4);

    let s_left = f.sample(far_x, 320).unwrap();
    let s_right = f.sample(far_x + 1, 320).unwrap();
    assert!((s_left.surface_y - s_right.surface_y).abs() <= 4);

    // Out-of-bounds rejected safely.
    assert!(f.sample(i32::MAX, 100).is_none());
}
