use eidolith::nexus::{
    CapabilityFlags, CapabilityRegistry, NexusEngine, NexusError, NexusLifecycleState,
    NexusSettingsV1, CAP_AEGIS, CAP_ATLAS, CAP_CHRONOS, CAP_ENTROPY, CAP_GENESIS, CAP_LUMEN_II,
    CAP_NEXUS, CAP_ORACLE, NEXUS_MODE_HEADLESS_STRICT,
};
use eidolith::oracle::{
    compare_runs, MetricValue, OracleError, OracleFlightRecorder, OracleProfiler,
    OracleReplaySettings, OracleTickRecord, SubsystemTimingsUs, ORACLE_SCHEMA_VERSION,
};
use std::time::Instant;

#[test]
fn nexus_capability_validation_lifecycle_and_thread_affinity() {
    let compiled = CapabilityRegistry::compiled_capabilities();
    assert!(compiled.contains(CAP_NEXUS | CAP_AEGIS | CAP_CHRONOS | CAP_ATLAS | CAP_LUMEN_II | CAP_GENESIS | CAP_ENTROPY | CAP_ORACLE));

    // Missing transitive dependency rejected.
    assert!(matches!(
        CapabilityRegistry::validate_selection(CapabilityFlags(CAP_GENESIS), 0),
        Err(NexusError::MissingDependency { capability: CAP_GENESIS, .. })
    ));
    // Strict headless + renderer rejected.
    assert_eq!(
        CapabilityRegistry::validate_selection(
            CapabilityFlags(CAP_NEXUS | CAP_AEGIS | CAP_LUMEN_II),
            NEXUS_MODE_HEADLESS_STRICT
        ),
        Err(NexusError::InvalidCombination)
    );
    // Serial-only + >1 worker rejected.
    let mut bad_workers = NexusSettingsV1::minimal_headless(42);
    bad_workers.worker_count = 4;
    assert_eq!(NexusEngine::initialize(bad_workers).err(), Some(NexusError::InvalidCombination));
    // Bad struct size rejected.
    let mut bad_size = NexusSettingsV1::minimal_headless(42);
    bad_size.struct_size = 8;
    assert_eq!(NexusEngine::initialize(bad_size).err(), Some(NexusError::InvalidStructSize));
    // Bad version rejected.
    let mut bad_ver = NexusSettingsV1::minimal_headless(42);
    bad_ver.version = 99;
    assert_eq!(NexusEngine::initialize(bad_ver).err(), Some(NexusError::UnsupportedVersion));

    // Minimal headless allocates zero workers.
    let mut eng = NexusEngine::initialize(NexusSettingsV1::minimal_headless(77)).unwrap();
    assert_eq!(eng.allocated_workers(), 0);
    assert_eq!(eng.lifecycle(), NexusLifecycleState::Initialized);
    let snap = eng.advance_tick(0xDEAD_BEEF).unwrap();
    assert_eq!(snap.tick, 1);
    eng.pause().unwrap();
    assert_eq!(eng.lifecycle(), NexusLifecycleState::Paused);
    assert!(matches!(
        eng.advance_tick(1),
        Err(NexusError::InvalidState { .. })
    ));
    eng.resume().unwrap();
    let cancelled = eng.cancel_work().unwrap();
    assert_eq!(cancelled, 1);
    eng.resume().unwrap();
    assert_eq!(eng.advance_tick(0x1234).unwrap().tick, 2);

    // Wrong-thread mutation rejected.
    let res = std::thread::spawn(move || {
        let mut moved = eng;
        let err = moved.pause();
        (moved, err)
    })
    .join()
    .unwrap();
    assert_eq!(res.1, Err(NexusError::ThreadAffinityViolation));
    let mut eng = res.0;
    eng.shutdown().unwrap();
    assert_eq!(eng.lifecycle(), NexusLifecycleState::ShutDown);
    assert_eq!(eng.advance_tick(0), Err(NexusError::AlreadyShutDown));
}

#[test]
fn oracle_parity_overhead_wraparound_overflow_and_bounded_export() {
    let run = |with_oracle: bool| -> (u64, u64) {
        let mut eng = NexusEngine::initialize(NexusSettingsV1::full_simulation(1337)).unwrap();
        let mut prof = OracleProfiler::new(with_oracle, 16, 16).unwrap();
        let mut acc = 0x1234_5678_9abc_def0_u64;
        let t0 = Instant::now();
        for i in 0..4096u64 {
            acc = acc.wrapping_mul(6364136223846793005).wrapping_add(i);
            let snap = eng.advance_tick(acc).unwrap();
            if with_oracle {
                prof.record_tick(OracleTickRecord {
                    tick: snap.tick,
                    state_hash: snap.state_hash,
                    timings: SubsystemTimingsUs {
                        total_tick_us: 120 + (i % 15),
                        ..Default::default()
                    },
                    tracked_alloc_bytes: snap.tracked_bytes,
                    ..Default::default()
                });
            }
        }
        let elapsed_us = t0.elapsed().as_micros() as u64;
        (eng.state_hash(), elapsed_us)
    };
    let (h_off, _) = run(false);
    let (h_on, _) = run(true);
    assert_eq!(h_off, h_on, "ORACLE must never mutate authoritative state");

    // Recorder wraparound over 20,000 ticks keeps strictly bounded memory.
    let mut rec = OracleFlightRecorder::new(64).unwrap();
    let initial_bytes = rec.tracked_bytes();
    for tick in 0..20_000u64 {
        rec.push(OracleTickRecord {
            tick,
            state_hash: tick ^ 0x55aa,
            timings: SubsystemTimingsUs { total_tick_us: 50 + (tick % 30), ..Default::default() },
            ..Default::default()
        });
    }
    assert_eq!(rec.len(), 64);
    assert_eq!(rec.total_recorded(), 20_000);
    assert_eq!(rec.wrapped_count(), 20_000 - 64);
    assert_eq!(rec.tracked_bytes(), initial_bytes);

    // Counter reset & u64::MAX saturation handling.
    let mut prof = OracleProfiler::new(true, 8, 1).unwrap();
    prof.set_cumulative_counters_for_test(u64::MAX, u64::MAX);
    prof.record_tick(OracleTickRecord {
        tick: 1,
        state_hash: 99,
        dropped_optional_work: 5,
        gpu_timestamp_us: MetricValue::Unavailable("no_hw_timer"),
        present_fps: MetricValue::Unavailable("headless"),
        ..Default::default()
    });
    assert!(prof.counter_overflow_saturated());
    let summary = prof.summarize();
    assert_eq!(summary.observed_gpu_samples, 0);
    assert_eq!(summary.observed_present_fps_samples, 0);
    let text = prof.format_concise_summary();
    assert!(text.contains("gpu=unavailable") && text.contains("present_fps=unavailable"));

    let replay = OracleReplaySettings {
        schema_version: ORACLE_SCHEMA_VERSION,
        scenario_id: "unit_oracle",
        seed: 1337,
        workers: 1,
        aegis_profile: 1,
        capability_mask: 0xff,
        git_sha: "test",
        hardware_class: "desktop_cpu",
    };
    let json = prof.export_oracle_json(&replay, 4096).unwrap();
    assert!(json.contains("\"status\":\"unavailable\""));
    let csv = prof.export_oracle_csv(4096).unwrap();
    assert!(csv.contains("gpu_status,gpu_us,fps_status,present_fps"));
    assert!(matches!(
        prof.export_oracle_json(&replay, 32),
        Err(OracleError::ExportLimitExceeded { .. })
    ));

    // Comparison report
    let mut prof2 = OracleProfiler::new(true, 8, 1).unwrap();
    prof2.record_tick(OracleTickRecord {
        tick: 1,
        state_hash: 99,
        timings: SubsystemTimingsUs { total_tick_us: 100, ..Default::default() },
        tracked_alloc_bytes: 2048,
        ..Default::default()
    });
    let s1 = prof2.summarize();
    prof.reset_counters();
    assert_eq!(prof.total_ticks_observed(), 0);
    assert!(!prof.counter_overflow_saturated());
    prof.record_tick(OracleTickRecord {
        tick: 1,
        state_hash: 99,
        timings: SubsystemTimingsUs { total_tick_us: 80, ..Default::default() },
        tracked_alloc_bytes: 1536,
        ..Default::default()
    });
    let s2 = prof.summarize();
    let cmp = compare_runs(&s1, &s2);
    assert!(cmp.state_hash_match);
    assert_eq!(cmp.peak_mem_delta_bytes, -512);
    assert!(cmp.p50_delta_pct < 0.0);
}
