#![allow(clippy::field_reassign_with_default)]
use eidolith::aegis_governor::{AegisGovernor, AegisProfile, HostHardwareLimits, HostTelemetryInput};
use eidolith::atlas::{AtlasRegionKey, AtlasRequestPriority, AtlasStreamer, MemoryAtlasBackend};
use eidolith::chronos::{ChronosConfig, ChronosEntity, ChronosWorld, InterestPoint};
use eidolith::entropy::{EdgePolicy, EntropyCell, EntropyGeometry, EntropyMaterial, EntropyWorld};
use eidolith::genesis_alife::{GenesisConfig, GenesisRuntime, HabitatState, TrophicRole};
use eidolith::hyperion::{ChunkCoord, EntityId, HyperionExecutor};
use eidolith::lumen_aion::{AionLight, EnvWeights, LumenAionPipeline, SpriteSubmission};
use eidolith::nexus::{fnv1a_mix, NexusEngine, NexusSettingsV1};
use eidolith::oracle::{OracleProfiler, OracleTickRecord};
use eidolith::velocity::ThermalState;
use std::sync::Arc;

#[test]
fn aion_all_eight_systems_integrate_deterministically_with_worker_and_oracle_parity() {
    let run = |workers: usize, oracle_on: bool| -> u64 {
        let seed = 2026_0600_u64;
        let mut nx = NexusEngine::initialize(NexusSettingsV1::full_simulation(seed)).unwrap();
        let mut ag = AegisGovernor::new(AegisProfile::Balanced, HostHardwareLimits::detect(64 * 1024 * 1024));
        let mut ch = ChronosWorld::new(ChronosConfig::standard(seed)).unwrap();
        ch.spawn_entity(
            ChunkCoord { x: 4, y: 0 },
            ChronosEntity {
                id: EntityId(77),
                is_named: true,
                species_id: 1,
                lineage_id: 1,
                energy: 500,
                irreversible_flags: 1,
                payload_tag: 0xDEAD,
                local_x: 0,
                local_y: 0,
            },
        )
        .unwrap();
        ch.set_observers(vec![InterestPoint {
            observer_id: 1, x: 0, y: 0, full_radius_chunks: 1, reduced_radius_chunks: 2, aggregate_radius_chunks: 6,
        }]);
        let backend = Arc::new(MemoryAtlasBackend::new());
        let mut at = AtlasStreamer::new(seed, 1, 1, 32 * 1024, 32, backend);
        at.force_worker_fallback();
        at.apply_edit(-30, -15, 321).unwrap();
        at.request_region(AtlasRegionKey::from_tile(-30, -15), AtlasRequestPriority::CriticalVisible).unwrap();
        at.poll(4);
        assert_eq!(at.sample_authoritative(-30, -15).unwrap(), 321);

        let mut en = EntropyWorld::new(8, 8, EntropyGeometry::TopDownPlanar, EdgePolicy::ClosedReflective, 8).unwrap();
        let mut cell = EntropyCell::default();
        cell.water_mu = 400;
        cell.material = EntropyMaterial::Soil;
        cell.erodible_mass_mu = 200;
        en.set_cell(1, 1, cell).unwrap();
        let exp_h2o = en.ledger.expected_h2o_mu();
        let exp_sed = en.ledger.expected_sediment_mu();

        let mut gc = GenesisConfig::standard(202);
        gc.max_population = 24;
        let mut gn = GenesisRuntime::new(gc).unwrap();
        gn.add_habitat(HabitatState {
            habitat_id: 1, temp_c: 20.0, moisture: 0.7, hazard: 0.0,
            food_stock: 500, food_regen_per_tick: 50, food_cap: 1000, carrying_capacity: 20,
            migrated_in: 0, migrated_out: 0, births: 0, deaths: 0,
        });
        for _ in 0..6 {
            gn.spawn_founder(1, TrophicRole::Herbivore, 130, 1.0, 20.0).unwrap();
        }

        let mut lm = LumenAionPipeline::new(320, 240, 1024, 16 * 1024, 16 * 1024);
        let mut or = OracleProfiler::new(oracle_on, 64, 2).unwrap();
        let mut exec = if workers > 1 { Some(HyperionExecutor::new(workers, 32).unwrap()) } else { None };

        for i in 0..20u64 {
            ch.step_tick(exec.as_mut()).unwrap();
            en.step_tick(exec.as_mut()).unwrap();
            gn.step_tick();
            lm.clear_submissions();
            lm.submit_light(AionLight { x: 40.0, y: 40.0, radius: 150.0, rgb: [1.0, 0.9, 0.7], intensity: 1.0 });
            lm.submit_sprite(SpriteSubmission {
                tex_id: 1, layer: 1, x: 80.0, y: 80.0, w: 20.0, h: 20.0, rgba: [0.8, 0.8, 0.8, 1.0], flags: 0,
            });
            let _ = lm.build_frame_packets(0.0, 0.0, EnvWeights::default(), Some(120.0), &[], 0.016);
            let _ = ag.evaluate(
                i * 16_000,
                Some(HostTelemetryInput { timestamp_us: i * 16_000, thermal: Some(ThermalState::Nominal), ..Default::default() }),
                0,
                1024,
            );
            assert_eq!(i128::from(en.total_h2o_mu()), exp_h2o);
            assert_eq!(en.total_sediment_mu(), exp_sed);
            assert_eq!(ch.named_identity_count(), 1);
            let mut h = 0xcbf2_9ce4_8422_2325_u64;
            fnv1a_mix(&mut h, &ch.state_hash().to_le_bytes());
            fnv1a_mix(&mut h, &en.state_hash().to_le_bytes());
            fnv1a_mix(&mut h, &gn.state_hash().to_le_bytes());
            let snap = nx.advance_tick(h).unwrap();
            or.record_tick(OracleTickRecord { tick: snap.tick, state_hash: snap.state_hash, ..Default::default() });
        }

        // Cold checkpoint roundtrips preserve exact state hashes.
        let ch_rt = ChronosWorld::decode_chr1(&ch.encode_chr1().unwrap()).unwrap();
        let en_rt = EntropyWorld::decode_ent1(&en.encode_ent1().unwrap()).unwrap();
        let gn_rt = GenesisRuntime::decode_gns2(&gn.encode_gns2().unwrap()).unwrap();
        assert_eq!(ch.state_hash(), ch_rt.state_hash());
        assert_eq!(en.state_hash(), en_rt.state_hash());
        assert_eq!(gn.state_hash(), gn_rt.state_hash());

        if let Some(e) = exec { e.shutdown(); }
        nx.shutdown().unwrap();
        nx.state_hash()
    };

    let h1_off = run(1, false);
    let h1_on = run(1, true);
    assert_eq!(h1_off, h1_on, "ORACLE must not perturb state hash");
    for w in [2, 4, 8] {
        assert_eq!(h1_off, run(w, true), "system-wide hash diverged at {w} workers");
    }
}
