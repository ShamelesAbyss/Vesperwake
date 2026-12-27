use eidolith::chronos::{
    ChronosConfig, ChronosEntity, ChronosWorld, InterestPoint, IrreversibleEvent,
    IrreversibleEventKind,
};
use eidolith::hyperion::{ChunkCoord, EntityId, FidelityTier, HyperionExecutor};

#[test]
fn chronos_hysteresis_multi_observer_vault_and_irreversible_events() {
    let mut w = ChronosWorld::new(ChronosConfig::standard(2026)).unwrap();
    let c0 = ChunkCoord { x: 0, y: 0 };
    let c_far = ChunkCoord { x: 4, y: 0 };
    let c_edge = ChunkCoord { x: 2, y: 0 };

    // Spawn named hero + anonymous crowd in c_far.
    w.spawn_entity(
        c_far,
        ChronosEntity {
            id: EntityId(777),
            is_named: true,
            species_id: 1,
            lineage_id: 42,
            energy: 500,
            irreversible_flags: 0b101,
            payload_tag: 0xABCD,
            local_x: 3,
            local_y: 4,
        },
    )
    .unwrap();
    for i in 0..10u64 {
        w.spawn_entity(
            c_far,
            ChronosEntity {
                id: EntityId(1000 + i),
                is_named: false,
                species_id: 1,
                lineage_id: 1,
                energy: 100,
                irreversible_flags: 0,
                payload_tag: 0,
                local_x: i as i16,
                local_y: 0,
            },
        )
        .unwrap();
    }
    let pop_before = w.region(c_far).unwrap().total_population();
    let bio_before = w.region(c_far).unwrap().total_biomass();
    assert_eq!(pop_before, 11);
    assert_eq!(bio_before, 1500);

    // Observer at (0,0) puts c_far into RegionalAggregate.
    w.set_observers(vec![InterestPoint {
        observer_id: 1,
        x: 0,
        y: 0,
        full_radius_chunks: 1,
        reduced_radius_chunks: 2,
        aggregate_radius_chunks: 5,
    }]);
    w.ensure_region(c0).unwrap();
    w.ensure_region(c_edge).unwrap();
    for _ in 0..12 {
        w.step_tick(None).unwrap();
    }
    assert_eq!(w.region(c_far).unwrap().tier, FidelityTier::RegionalAggregate);
    assert_eq!(w.region(c_far).unwrap().named_vault.len(), 1);
    assert_eq!(w.region(c_far).unwrap().anonymous_population, 10);
    assert_eq!(w.region(c_far).unwrap().total_population(), pop_before);
    assert_eq!(w.region(c_far).unwrap().total_biomass(), bio_before);

    // Boundary crossing oscillation check: moving observer back and forth at edge must NOT thrash!
    w.step_tick(None).unwrap();
    let t_before = w.region(c_edge).unwrap().tier_transitions;
    for k in 0..6 {
        let ox = if k % 2 == 0 { 16 } else { 0 };
        w.set_observers(vec![InterestPoint {
            observer_id: 1,
            x: ox,
            y: 0,
            full_radius_chunks: 1,
            reduced_radius_chunks: 2,
            aggregate_radius_chunks: 4,
        }]);
        w.step_tick(None).unwrap();
    }
    let t_after = w.region(c_edge).unwrap().tier_transitions;
    assert!(t_after - t_before <= 1, "hysteresis must suppress oscillation: delta={}", t_after - t_before);

    // Irreversible event recorded exactly once.
    let ev = IrreversibleEvent {
        event_id: 9001,
        tick: w.world_tick(),
        region: c_far,
        subject_id: EntityId(777),
        kind: IrreversibleEventKind::Milestone,
    };
    assert!(w.record_irreversible_event(ev));
    assert!(!w.record_irreversible_event(ev));

    // Mid-transition save & cold restore preserves named vault & clocks identically.
    let bytes = w.encode_chr1().unwrap();
    let mut restored = ChronosWorld::decode_chr1(&bytes).unwrap();
    assert_eq!(w.state_hash(), restored.state_hash());
    assert_eq!(restored.irreversible_log().len(), 1);

    // Add second observer near c_far -> immediate unfold, named entity 777 intact with exact payload!
    restored.set_observers(vec![
        InterestPoint { observer_id: 1, x: 0, y: 0, full_radius_chunks: 1, reduced_radius_chunks: 2, aggregate_radius_chunks: 5 },
        InterestPoint { observer_id: 2, x: 4 * 16, y: 0, full_radius_chunks: 1, reduced_radius_chunks: 2, aggregate_radius_chunks: 5 },
    ]);
    restored.step_tick(None).unwrap();
    let rf = restored.region(c_far).unwrap();
    assert_eq!(rf.tier, FidelityTier::Full);
    assert_eq!(rf.total_population(), pop_before);
    assert_eq!(rf.total_biomass(), bio_before);
    let hero = rf.entities.iter().find(|e| e.id == EntityId(777)).unwrap();
    assert_eq!(hero.payload_tag, 0xABCD);
    assert_eq!(hero.irreversible_flags, 0b101);
}

#[test]
fn chronos_long_dormancy_bounded_catchup_and_worker_parity() {
    let run = |workers: usize| -> (u64, u64) {
        let mut cfg = ChronosConfig::standard(999);
        cfg.max_catchup_ticks_per_frame = 4;
        let mut w = ChronosWorld::new(cfg).unwrap();
        let c = ChunkCoord { x: 0, y: 0 };
        w.set_region_resource(c, 100).unwrap();
        w.schedule_deferred_event(c, 50, EntityId(1), 1, 25).unwrap();
        w.simulate_absence(500);
        w.set_observers(vec![InterestPoint {
            observer_id: 1,
            x: 0,
            y: 0,
            full_radius_chunks: 2,
            reduced_radius_chunks: 3,
            aggregate_radius_chunks: 4,
        }]);
        let mut exec = if workers > 1 {
            Some(HyperionExecutor::new(workers, 32).unwrap())
        } else {
            None
        };
        let s1 = w.step_tick(exec.as_mut()).unwrap();
        assert_eq!(s1.catchup_steps_run, 4, "must NEVER replay entire 500-tick backlog in one frame");
        assert!(s1.remaining_backlog_ticks > 400);
        for _ in 0..8 {
            w.step_tick(exec.as_mut()).unwrap();
        }
        if let Some(e) = exec {
            e.shutdown();
        }
        (w.state_hash(), w.region(c).unwrap().sim_clock)
    };
    let (h1, c1) = run(1);
    for w in [2, 4, 8] {
        let (hn, cn) = run(w);
        assert_eq!(h1, hn, "CHRONOS hash diverged at {w} workers");
        assert_eq!(c1, cn);
    }
}
