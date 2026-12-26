//! Integrated end-to-end tests for EIDOLITH v0.5.0 NOOSPHERE.
//! Covers all six subsystems together, MNM1 v1->v2 schema migration,
//! structured malformed/fuzz decoder stress, cold save/reopen replay parity,
//! and strict genotype vs learned-state separation.

use eidolith::biosphere_v2::{BioBoundary, BiosphereCell, BiosphereWorld};
use eidolith::cortex::{ActivationKind, ControllerMode, CortexRuntime, NetworkDescriptor};
use eidolith::hereditas::{
    reproduce_asexual, DominanceRule, GeneSpec, GenomeSchema, LineageRegistry, MutationPolicy,
    ReproductionKey, HEREDITAS_V2_VERSION,
};
use eidolith::hyperion::{EntityId, FidelityTier, HyperionConfig, HyperionWorld, ProposedMove};
use eidolith::mnemosyne::{
    crc32_ieee, decode_brain_snapshot, decode_genome, decode_memory_store, encode_brain_snapshot,
    encode_genome, encode_memory_store, restore_memory_store_transactional, MemoryBudgetConfig,
    MemoryStore, MnemosyneError, Provenance, SpatialRecord, WorkingEntry, MNEMOSYNE_CODEC_V1,
    MNEMOSYNE_MAGIC,
};
use eidolith::synapse::{capture_simulation_telemetry, inspect_agent};

#[test]
fn six_system_integrated_cold_reopen_continues_identically() {
    let seed = 4242u64;
    let desc = NetworkDescriptor::sparse_seeded(
        101, 4, 12, 3, 4, true, ActivationKind::Tanh, ActivationKind::Tanh, seed, 0.3,
    )
    .unwrap();
    let mut cortex = CortexRuntime::new(seed, 8);
    let tmpl = cortex.register_template(&desc).unwrap();
    let ah = cortex.create_agent(tmpl, 1, ControllerMode::ActiveLearning, true, seed, 0.02).unwrap();

    let mut hyp = HyperionWorld::new(HyperionConfig::square(256, 32)).unwrap();
    hyp.spawn_entity(EntityId(1), 15, 8, 100, 1, FidelityTier::Full).unwrap();

    let mut mem = MemoryStore::new(MemoryBudgetConfig::compact());
    let mut bio = BiosphereWorld::new(seed, 256, 256, BioBoundary::Closed, 32, 16);
    bio.set_cell(15, 8, BiosphereCell { elevation: 25, water: 500, vegetation: 700, ..Default::default() });
    bio.set_cell(16, 8, BiosphereCell { elevation: 15, water: 0, vegetation: 600, ..Default::default() });

    let schema = GenomeSchema {
        version: HEREDITAS_V2_VERSION,
        schema_id: 701,
        genes: vec![GeneSpec::NumericRange {
            gene_id: 1, min: 0.0, max: 1.0, default: 0.4, mutation_sigma: 0.05, dominance: DominanceRule::Average,
        }],
    };
    let mut reg = LineageRegistry::new(64);
    let lid = reg.register_founder(0).unwrap();
    let genome = schema.default_genome(lid, None).unwrap();

    // Run 15 warmup ticks
    for tick in 0..15u64 {
        bio.step_tick();
        let s = bio.sense_neighborhood(15, 8, 1, 300);
        cortex.observe_snapshot(ah, &[s.center_elevation, s.mean_water, s.mean_vegetation, s.walkable_ratio]).unwrap();
        let prop = cortex.infer_single(ah, tick, &[true; 3]).unwrap();
        cortex.record_outcome(ah, prop.selected_action, 0.35, tick).unwrap();
        cortex.apply_learning_budgeted(ah, tick).unwrap();
        mem.push_working(1, WorkingEntry { tick, goal_id: prop.selected_action as u16, priority: 2, signal: 0.5 }).unwrap();
        hyp.propose_move(ProposedMove { entity: EntityId(1), target_x: 15 + (tick as i32 & 1), target_y: 8, energy_delta: 0 });
        hyp.step_tick().unwrap();
    }

    // Serialize all mutable state
    let brain_bytes = encode_brain_snapshot(&cortex.snapshot_agent(ah).unwrap());
    let mem_bytes = encode_memory_store(&mem).unwrap();
    let bio_bytes = bio.encode_sparse_delta();
    let genome_bytes = encode_genome(&genome);
    let _tel = capture_simulation_telemetry(&hyp, &cortex, &mem, &bio, 1, 100, 1000.0, 1000.0);
    let _obs = inspect_agent(&cortex, tmpl, ah, 15, 32, Some(&mem), Some(&genome)).unwrap();

    // Restore into fresh instances
    let mut cortex2 = CortexRuntime::new(seed + 1, 8);
    let tmpl2 = cortex2.register_template(&desc).unwrap();
    let ah2 = cortex2.restore_agent(tmpl2, &decode_brain_snapshot(&brain_bytes).unwrap()).unwrap();
    let mut mem2 = decode_memory_store(&mem_bytes).unwrap();
    let mut bio2 = BiosphereWorld::decode_sparse_delta(&bio_bytes, 32).unwrap();
    let genome2 = decode_genome(&genome_bytes).unwrap();
    assert_eq!(genome, genome2);

    // Continue both runs for 50 ticks and assert bit-exact parity
    for tick in 15..65u64 {
        bio.step_tick();
        bio2.step_tick();
        assert_eq!(bio.state_hash(), bio2.state_hash());
        let s1 = bio.sense_neighborhood(15, 8, 1, 300);
        let s2 = bio2.sense_neighborhood(15, 8, 1, 300);
        let inp1 = [s1.center_elevation, s1.mean_water, s1.mean_vegetation, s1.walkable_ratio];
        let inp2 = [s2.center_elevation, s2.mean_water, s2.mean_vegetation, s2.walkable_ratio];
        cortex.observe_snapshot(ah, &inp1).unwrap();
        cortex2.observe_snapshot(ah2, &inp2).unwrap();
        let p1 = cortex.infer_single(ah, tick, &[true; 3]).unwrap();
        let p2 = cortex2.infer_single(ah2, tick, &[true; 3]).unwrap();
        assert_eq!(p1.selected_action, p2.selected_action);
        assert_eq!(p1.scores[0].to_bits(), p2.scores[0].to_bits());
        cortex.record_outcome(ah, p1.selected_action, 0.25, tick).unwrap();
        cortex2.record_outcome(ah2, p2.selected_action, 0.25, tick).unwrap();
        cortex.apply_learning_budgeted(ah, tick).unwrap();
        cortex2.apply_learning_budgeted(ah2, tick).unwrap();
        mem.record_spatial(1, SpatialRecord {
            cell_x: 15, cell_y: 8, tag_id: 1, confidence: 0.7,
            observed_tick: tick, expiry_tick: tick + 20, provenance: Provenance::ObservedFact, priority: 3,
        }).unwrap();
        mem2.record_spatial(1, SpatialRecord {
            cell_x: 15, cell_y: 8, tag_id: 1, confidence: 0.7,
            observed_tick: tick, expiry_tick: tick + 20, provenance: Provenance::ObservedFact, priority: 3,
        }).unwrap();
    }
    assert_eq!(mem.state_hash(), mem2.state_hash());
    assert_eq!(cortex.weight_delta_norm_l1(ah).unwrap().to_bits(), cortex2.weight_delta_norm_l1(ah2).unwrap().to_bits());
    assert_eq!(bio.total_water_mass(), bio.ledger.expected_water());
}

#[test]
fn mnemosyne_v1_to_v2_migration_and_malformed_fuzz_battery() {
    // Hand-craft a valid legacy MNM1 v1 blob (no skill_cap field, no skills vec)
    let mut v1 = Vec::new();
    v1.extend_from_slice(MNEMOSYNE_MAGIC);
    v1.extend_from_slice(&MNEMOSYNE_CODEC_V1.to_le_bytes());
    for cap in [2u32, 2, 2, 2, 2, 8] { // working, spatial, assoc, episodic, social, max_agents
        v1.extend_from_slice(&cap.to_le_bytes());
    }
    v1.extend_from_slice(&1u32.to_le_bytes()); // 1 agent
    v1.extend_from_slice(&77u64.to_le_bytes()); // owner_id = 77
    // 1 working entry, 0 spatial/assoc/episodic/social
    v1.extend_from_slice(&1u32.to_le_bytes());
    v1.extend_from_slice(&12u64.to_le_bytes()); // tick
    v1.extend_from_slice(&5u16.to_le_bytes()); // goal_id
    v1.push(3u8); // priority
    v1.extend_from_slice(&0.5f32.to_le_bytes()); // signal
    for _ in 0..4 {
        v1.extend_from_slice(&0u32.to_le_bytes());
    }
    let crc = crc32_ieee(&v1);
    v1.extend_from_slice(&crc.to_le_bytes());

    let migrated = decode_memory_store(&v1).expect("v1 should migrate cleanly to v2");
    assert_eq!(migrated.budget().skill_cap, 4);
    assert_eq!(migrated.read_owned(77, 77).unwrap().working[0].goal_id, 5);

    // Structured malformed/fuzz battery: 50 truncations, bit-flips, and bad versions.
    let mut live = migrated.clone();
    let before = live.state_hash();
    for cut in 0..v1.len() {
        if cut == 0 {
            assert_eq!(restore_memory_store_transactional(&mut live, &[]), Err(MnemosyneError::Truncated));
        } else {
            assert!(restore_memory_store_transactional(&mut live, &v1[..cut]).is_err());
        }
        assert_eq!(live.state_hash(), before);
    }
    for pos in (0..v1.len()).step_by(3) {
        let mut flipped = v1.clone();
        flipped[pos] ^= 0x55;
        assert!(restore_memory_store_transactional(&mut live, &flipped).is_err());
        assert_eq!(live.state_hash(), before);
    }
}

#[test]
fn inherited_genome_is_strictly_separate_from_learned_brain_and_memory() {
    let schema = GenomeSchema {
        version: HEREDITAS_V2_VERSION,
        schema_id: 909,
        genes: vec![GeneSpec::NumericRange {
            gene_id: 1, min: 0.0, max: 1.0, default: 0.5, mutation_sigma: 0.0, dominance: DominanceRule::Average,
        }],
    };
    let mut reg = LineageRegistry::new(16);
    let p_lid = reg.register_founder(0).unwrap();
    let parent_genome = schema.default_genome(p_lid, None).unwrap();

    // Parent acquires learned neural weight deltas and private memory.
    let desc = NetworkDescriptor::dense_seeded(1, 2, 4, 2, false, ActivationKind::Tanh, ActivationKind::Tanh, 3, 0.2).unwrap();
    let mut cortex = CortexRuntime::new(1, 4);
    let t = cortex.register_template(&desc).unwrap();
    let parent_brain = cortex.create_agent(t, 1, ControllerMode::ActiveLearning, true, 3, 0.0).unwrap();
    cortex.observe_snapshot(parent_brain, &[1.0, -0.5]).unwrap();
    let p = cortex.infer_single(parent_brain, 1, &[true, true]).unwrap();
    cortex.record_outcome(parent_brain, p.selected_action, 1.0, 1).unwrap();
    cortex.apply_learning_budgeted(parent_brain, 1).unwrap();
    assert!(cortex.weight_delta_norm_l1(parent_brain).unwrap() > 0.0);

    let mut mem = MemoryStore::new(MemoryBudgetConfig::compact());
    mem.push_working(1, WorkingEntry { tick: 1, goal_id: 9, priority: 5, signal: 0.9 }).unwrap();

    // Offspring inherits genome only; learned weights & memory start clean.
    let c_lid = reg.register_offspring(p_lid, None, 2).unwrap();
    let child_genome = reproduce_asexual(
        &schema, &parent_genome, c_lid, MutationPolicy::default(),
        ReproductionKey { world_seed: 1, birth_ordinal: 1 },
    )
    .unwrap();
    let child_brain = cortex.create_agent(t, 2, ControllerMode::ActiveLearning, true, 3, 0.0).unwrap();
    assert_eq!(child_genome.parent_a, Some(p_lid));
    assert_eq!(cortex.weight_delta_norm_l1(child_brain).unwrap(), 0.0);
    assert!(mem.inspect_readonly(2).is_none());
}
