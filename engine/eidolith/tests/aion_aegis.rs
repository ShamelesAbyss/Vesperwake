use eidolith::aegis_governor::{
    AegisGovernor, AegisOverrides, AegisProfile, AegisReasonCode, HostHardwareLimits,
    HostTelemetryInput, AEGIS_DOWNSTEP_CONFIRM_FRAMES, AEGIS_UPSTEP_RECOVERY_FRAMES,
};
use eidolith::velocity::ThermalState;

#[test]
fn aegis_thermal_ramp_memory_warning_hysteresis_and_recovery() {
    let host = HostHardwareLimits {
        logical_cpus: 8,
        os_memory_budget_bytes: 128 * 1024 * 1024,
        default_display_hz: 120,
        default_width: 1920,
        default_height: 1080,
    };
    let mut gov = AegisGovernor::new(AegisProfile::Performance, host);

    // Nominal telemetry stays at pressure 0.
    let mut now = 1_000_000u64;
    let d0 = gov.evaluate(
        now,
        Some(HostTelemetryInput {
            timestamp_us: now,
            memory_pressure_permille: Some(300),
            cpu_time_us: Some(2_000),
            gpu_time_us: Some(2_000),
            thermal: Some(ThermalState::Nominal),
            battery_pct: Some(90),
            on_battery: Some(false),
            display_hz: Some(120),
            display_size: Some((1920, 1080)),
        }),
        2,
        8 * 1024 * 1024,
    );
    assert_eq!(d0.pressure_level, 0);
    assert!(d0.allow_post_fx && d0.allow_reflections);

    // Moderate thermal spike for < confirmation frames must NOT oscillate.
    for _ in 0..(AEGIS_DOWNSTEP_CONFIRM_FRAMES - 1) {
        now += 16_000;
        let d = gov.evaluate(
            now,
            Some(HostTelemetryInput {
                timestamp_us: now,
                memory_pressure_permille: Some(300),
                cpu_time_us: Some(2_000),
                gpu_time_us: Some(2_000),
                thermal: Some(ThermalState::Moderate),
                ..Default::default()
            }),
            2,
            8 * 1024 * 1024,
        );
        assert_eq!(d.pressure_level, 0);
    }
    now += 16_000;
    let d_step = gov.evaluate(
        now,
        Some(HostTelemetryInput {
            timestamp_us: now,
            memory_pressure_permille: Some(300),
            cpu_time_us: Some(2_000),
            gpu_time_us: Some(2_000),
            thermal: Some(ThermalState::Moderate),
            ..Default::default()
        }),
        2,
        8 * 1024 * 1024,
    );
    assert_eq!(d_step.pressure_level, 1);
    assert_eq!(d_step.reason, AegisReasonCode::ThermalThrottling);

    // Critical thermal forces immediate emergency clamp honoring OS limits even with overrides.
    gov.set_overrides(AegisOverrides {
        workers: Some(16),
        post_fx: Some(true),
        reflections: Some(true),
        ..Default::default()
    });
    now += 16_000;
    let d_em = gov.evaluate(
        now,
        Some(HostTelemetryInput {
            timestamp_us: now,
            memory_pressure_permille: Some(950),
            thermal: Some(ThermalState::Critical),
            ..Default::default()
        }),
        80,
        120 * 1024 * 1024,
    );
    assert_eq!(d_em.pressure_level, 5);
    assert_eq!(d_em.reason, AegisReasonCode::EmergencyHostClamp);
    assert_eq!(d_em.worker_target, 1);
    assert!(!d_em.allow_post_fx && !d_em.allow_reflections);

    // Full recovery requires sustained nominal frames without oscillating.
    for _ in 0..(AEGIS_UPSTEP_RECOVERY_FRAMES * 5) {
        now += 16_000;
        let _ = gov.evaluate(
            now,
            Some(HostTelemetryInput {
                timestamp_us: now,
                memory_pressure_permille: Some(200),
                cpu_time_us: Some(1_500),
                gpu_time_us: Some(1_500),
                thermal: Some(ThermalState::Nominal),
                ..Default::default()
            }),
            0,
            4 * 1024 * 1024,
        );
    }
    assert_eq!(gov.pressure_level(), 0);
}

#[test]
fn aegis_missing_stale_telemetry_pause_resize_and_worker_failure() {
    let host = HostHardwareLimits {
        logical_cpus: 4,
        os_memory_budget_bytes: 64 * 1024 * 1024,
        default_display_hz: 60,
        default_width: 800,
        default_height: 600,
    };
    let mut gov = AegisGovernor::new(AegisProfile::Balanced, host);

    // Missing telemetry fallback.
    for i in 0..4u64 {
        let _ = gov.evaluate(i * 16_000, None, 0, 0);
    }
    assert_eq!(gov.last_decision().unwrap().reason, AegisReasonCode::TelemetryMissingFallback);

    // Stale telemetry fallback.
    for i in 1..=4u64 {
        let _ = gov.evaluate(
            5_000_000 + i * 16_000,
            Some(HostTelemetryInput {
                timestamp_us: 100,
                thermal: Some(ThermalState::Nominal),
                memory_pressure_permille: Some(200),
                ..Default::default()
            }),
            0,
            0,
        );
    }
    assert_eq!(gov.last_decision().unwrap().reason, AegisReasonCode::TelemetryStaleFallback);

    // Rapid refresh changes & pause/resume.
    gov.on_display_resize(2560, 1440, 144);
    let dr = gov.evaluate(5_200_000, None, 0, 0);
    assert_eq!(dr.display_hz, 144);
    assert_eq!(dr.display_size, (2560, 1440));
    gov.on_pause();
    let dp = gov.evaluate(5_216_000, None, 0, 0);
    assert!(dp.paused && dp.max_particles == 0);
    gov.on_resume(5_232_000);
    gov.on_worker_pool_failure();
    let dw = gov.evaluate(5_248_000, None, 0, 0);
    assert_eq!(dw.worker_target, 1);
    assert_eq!(dw.reason, AegisReasonCode::WorkerPoolStartupFallback);
}
