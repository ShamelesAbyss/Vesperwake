use eidolith::sentinel::{FrameSample, LifecycleState, SentinelTelemetry, WorkloadKind};
use eidolith::velocity::{
    FrameArena, HardwareProfile, MemoryError, ObjectPool, RefreshGovernor, ThermalState,
    MAX_SUBSTEPS_PER_FRAME,
};

#[test]
fn frame_arena_zero_alloc_reuse_and_bounds() {
    let mut arena = FrameArena::with_capacity(256).expect("arena");
    assert_eq!(arena.capacity(), 256);

    let a = arena.alloc_bytes(13, 8).expect("first slice");
    a.fill(0xAA);
    assert_eq!(a.len(), 13);
    assert_eq!(arena.used_bytes(), 13);

    // Alignment padding rounds cursor 13 -> 16.
    let b = arena.copy_from_slice(&[1, 2, 3, 4], 16).expect("aligned slice");
    assert_eq!(b, &[1, 2, 3, 4]);
    assert_eq!(arena.used_bytes(), 20);
    assert_eq!(arena.high_water_bytes(), 20);
    assert_eq!(arena.alloc_count(), 2);

    assert_eq!(arena.alloc_bytes(1, 3), Err(MemoryError::InvalidAlignment));
    assert_eq!(
        arena.alloc_bytes(300, 8),
        Err(MemoryError::CapacityExceeded)
    );

    arena.reset();
    assert_eq!(arena.used_bytes(), 0);
    assert_eq!(arena.high_water_bytes(), 20);
    let c = arena.alloc_bytes(256, 1).expect("full reuse");
    assert_eq!(c.len(), 256);
    assert_eq!(arena.high_water_bytes(), 256);
}

#[test]
fn object_pool_generations_and_exhaustion() {
    let mut pool = ObjectPool::with_capacity(2).expect("pool");
    let h0 = pool.insert(10i32).expect("h0");
    let h1 = pool.insert(20i32).expect("h1");
    assert_eq!(pool.len(), 2);
    assert_eq!(pool.insert(30), Err(MemoryError::PoolExhausted));

    assert_eq!(pool.remove(h0), Ok(10));
    assert_eq!(pool.get(h0), None);
    assert_eq!(pool.remove(h0), Err(MemoryError::InvalidHandle));

    let h2 = pool.insert(30).expect("reuse slot");
    assert_eq!(h2.index(), h0.index());
    assert_ne!(h2.generation(), h0.generation());
    assert_eq!(pool.get(h0), None);
    assert_eq!(pool.get(h2), Some(&30));
    assert_eq!(pool.get(h1), Some(&20));

    pool.clear();
    assert!(pool.is_empty());
    assert_eq!(pool.get(h1), None);
    assert_eq!(pool.get(h2), None);
}

#[test]
fn refresh_governor_supports_high_refresh_and_thermal_scaling() {
    let mut gov = RefreshGovernor::from_profile(HardwareProfile::PIXEL_10_PRO_FOLD_TENSOR_G5);
    assert_eq!(gov.display_hz(), 120);
    assert_eq!(gov.frame_budget_us(), 5_499); // 66% of 8333 us

    // Simulate 120 Hz steady frames inside budget.
    let mut ts = 0u64;
    for _ in 0..30 {
        ts += 8_333;
        let decision = gov.step(ts, 4_000);
        assert_eq!(decision.display_period_us, 8_333);
        assert!(!decision.over_budget);
        assert!(!decision.clamped_backlog);
        assert!(decision.render_alpha >= 0.0 && decision.render_alpha <= 1.0);
    }

    // Verify no artificial FPS ceiling (144 Hz, 240 Hz).
    gov.set_display_hz(240);
    assert_eq!(gov.display_hz(), 240);
    assert_eq!(gov.refresh_transitions(), 1);
    let d240 = gov.step(ts + 4_166, 2_000);
    assert_eq!(d240.display_period_us, 4_166);

    // Thermal severe clamps visual quality smoothly.
    gov.set_thermal_state(ThermalState::Severe);
    assert_eq!(gov.thermal_transitions(), 1);
    assert!(gov.quality_scale() <= ThermalState::Severe.max_quality_scale());

    // Spiral-of-death clamp protects decoupled simulation loop.
    let stall = gov.step(ts + 500_000, 12_000);
    assert!(stall.clamped_backlog);
    assert_eq!(stall.sim_ticks, MAX_SUBSTEPS_PER_FRAME);

    // Clock reset after pause/fold avoids false backlog spikes.
    gov.reset_clock_anchor();
    let resumed = gov.step(99_000_000, 3_000);
    assert!(!resumed.clamped_backlog);
}

#[test]
fn sentinel_percentiles_deadlines_and_unmeasured_json() {
    let mut telemetry = SentinelTelemetry::new(WorkloadKind::HostCpuBenchmark, 100);
    for i in 1..=100u64 {
        telemetry.record(FrameSample {
            total_us: i * 100, // 100..=10_000 us
            cpu_us: i * 80,
            frame_interval_us: None, // Never infer gameplay FPS from cpu_us!
            gpu_us: None,
            aegis_ns: Some(250),
            arena_high_water_bytes: (i as usize) * 64,
            resident_chunks: 16,
            lifecycle_state: LifecycleState::ActivePlay,
        });
    }
    telemetry.record_thermal(ThermalState::Moderate);
    telemetry.record_fold_transition();

    let s = telemetry.summarize();
    assert_eq!(s.workload, WorkloadKind::HostCpuBenchmark);
    assert_eq!(s.total_frames, 100);
    assert_eq!(s.min_us, 100);
    assert_eq!(s.max_us, 10_000);
    assert_eq!(s.p50_us, 5_100);
    assert_eq!(s.p95_us, 9_600);
    assert_eq!(s.p99_us, 10_000);
    assert_eq!(s.missed_120hz_deadlines, 0); // No frame_interval_us supplied!
    assert_eq!(s.intervals_over_60hz_target, 0);
    assert_eq!(s.long_recovery_gaps, 0);
    assert_eq!(s.missed_budget_5_5ms, 45); // 5600..=10000
    assert_eq!(s.frame_interval_mean_us, None);
    assert_eq!(s.sustained_fps, None);
    assert_eq!(s.gpu_mean_us, None);
    assert_eq!(s.aegis_mean_ns, Some(250.0));
    assert_eq!(s.peak_arena_bytes, 6_400);
    assert_eq!(s.peak_resident_chunks, 16);
    assert_eq!(s.thermal_transitions, 1);
    assert_eq!(s.fold_transitions, 1);

    let json = telemetry.export_json();
    assert!(json.contains("\"schema\":\"eidolith.sentinel.v4\""));
    assert!(json.contains("\"workload\":\"host_cpu_benchmark\""));
    assert!(json.contains("\"sustained_fps\":\"unmeasured\""));
    assert!(json.contains("\"callback_interval_fps\":\"unmeasured\""));
    assert!(json.contains("\"panel_fps\":\"unmeasured\""));
    assert!(json.contains("\"gpu_mean_us\":\"unmeasured\""));
    assert!(json.contains("\"missed_120hz_deadlines\":0"));

    let text = telemetry.export_text();
    assert!(text.contains("sustained_fps=unmeasured"));
    assert!(text.contains("gpu_mean=unmeasured"));
}

#[test]
fn sentinel_interval_deadlines_stalls_pause_gaps_and_ring_wrap() {
    let mut telemetry = SentinelTelemetry::new(WorkloadKind::PlayableEngineValidation, 8);
    // Exact 120 Hz (8333), exact 60 Hz (16667), 50 ms stall (50000), pause gap (250000), active freeze (220000), missing (None).
    let samples = [
        (Some(8_333), LifecycleState::ActivePlay),
        (Some(8_333), LifecycleState::ActivePlay),
        (Some(11_111), LifecycleState::ActivePlay),
        (Some(16_667), LifecycleState::ActivePlay),
        (Some(50_000), LifecycleState::ActivePlay),
        (Some(250_000), LifecycleState::DocumentPicker), // picker gap -> long_recovery_gaps
        (Some(220_000), LifecycleState::ActivePlay),     // active-play freeze -> MUST be preserved!
        (None, LifecycleState::ActivePlay),
    ];
    for (iv, state) in samples {
        telemetry.record(FrameSample {
            total_us: 2, // tiny CPU step MUST NOT hide interval misses!
            cpu_us: 2,
            frame_interval_us: iv,
            gpu_us: None,
            aegis_ns: None,
            arena_high_water_bytes: 0,
            resident_chunks: 4,
            lifecycle_state: state,
        });
    }
    let s = telemetry.summarize();
    assert_eq!(s.window_frames, 8);
    assert_eq!(s.interval_sample_count, 6);
    assert_eq!(s.missed_120hz_deadlines, 4);
    assert_eq!(s.intervals_over_60hz_target, 2);
    assert_eq!(s.long_recovery_gaps, 1);
    assert_eq!(s.active_play_freezes, 1);
    assert_eq!(s.window_missed_120hz, 4);
    assert_eq!(s.window_over_60hz, 2);
    assert_eq!(s.worst_active_stall_us, 220_000);
    assert_eq!(s.worst_active_stall_frame_id, 7);
    assert_eq!(s.missed_budget_5_5ms, 0);
    assert_eq!(s.frame_interval_max_us, Some(220_000));
    assert!(s.sustained_fps.is_some());

    // Push 4 more samples to test ring-buffer wrap without conflating window vs lifetime counts.
    for _ in 0..4 {
        telemetry.record(FrameSample {
            total_us: 1,
            cpu_us: 1,
            frame_interval_us: Some(8_333),
            gpu_us: None,
            aegis_ns: None,
            arena_high_water_bytes: 0,
            resident_chunks: 4,
            lifecycle_state: LifecycleState::ActivePlay,
        });
    }
    let s2 = telemetry.summarize();
    assert_eq!(s2.total_frames, 12);
    assert_eq!(s2.window_frames, 8);
    assert_eq!(s2.missed_120hz_deadlines, 4); // lifetime stays 4
    assert_eq!(s2.window_missed_120hz, 2);    // rolled out the 11_111 and 16_667 samples
}

#[test]
fn sentinel_v4_edge_cases_stalls_pauses_delayed_gpu_and_wrap() {
    let mut telemetry = SentinelTelemetry::new(WorkloadKind::PlayableEngineValidation, 6);
    // 1. Unsupported GPU timestamps -> "unmeasured"
    telemetry.record(FrameSample {
        total_us: 100,
        cpu_us: 100,
        frame_interval_us: Some(8_333),
        gpu_us: None,
        aegis_ns: None,
        arena_high_water_bytes: 0,
        resident_chunks: 2,
        lifecycle_state: LifecycleState::ActivePlay,
    });
    assert!(telemetry.export_json().contains("\"gpu_mean_us\":\"unmeasured\""));

    // 2. Known pause/picker gap (> 150 ms) vs injected active freeze (> 150 ms) + delayed GPU query arrival.
    telemetry.record(FrameSample {
        total_us: 100,
        cpu_us: 100,
        frame_interval_us: Some(300_000),
        gpu_us: None,
        aegis_ns: None,
        arena_high_water_bytes: 0,
        resident_chunks: 2,
        lifecycle_state: LifecycleState::PausedMenu,
    });
    telemetry.record(FrameSample {
        total_us: 4_200,
        cpu_us: 300,
        frame_interval_us: Some(180_000),
        gpu_us: Some(3_900), // delayed query returned on completed slot fence
        aegis_ns: None,
        arena_high_water_bytes: 0,
        resident_chunks: 2,
        lifecycle_state: LifecycleState::ActivePlay,
    });
    let s = telemetry.summarize();
    assert_eq!(s.long_recovery_gaps, 1);
    assert_eq!(s.active_play_freezes, 1);
    assert_eq!(s.worst_active_stall_us, 180_000);
    assert_eq!(s.worst_active_stall_frame_id, 3);
    assert_eq!(s.gpu_mean_us, Some(3_900.0));
    assert_eq!(s.window_over_8333us, 1);
    assert_eq!(s.window_over_16667us, 1);

    // 3. Wrap ring buffer completely -> lifetime freeze & worst stall remain intact while window rolls over.
    for _ in 0..8 {
        telemetry.record(FrameSample {
            total_us: 50,
            cpu_us: 50,
            frame_interval_us: Some(8_333),
            gpu_us: None,
            aegis_ns: None,
            arena_high_water_bytes: 0,
            resident_chunks: 2,
            lifecycle_state: LifecycleState::ActivePlay,
        });
    }
    let s_wrap = telemetry.summarize();
    assert_eq!(s_wrap.window_frames, 6);
    assert_eq!(s_wrap.active_play_freezes, 1);
    assert_eq!(s_wrap.worst_active_stall_us, 180_000);
    assert_eq!(s_wrap.window_over_8333us, 0);
    assert_eq!(s_wrap.window_over_16667us, 0);
}
