//! Host CPU benchmark for VELOCITY (arena, pool, governor) and SENTINEL telemetry.
//!
//! NOTE: Numbers reported here are host CPU measurements only, NOT Pixel 10 Pro Fold
//! or Google Tensor G5 hardware benchmarks.

use eidolith::sentinel::{FrameSample, LifecycleState, SentinelTelemetry, WorkloadKind};
use eidolith::velocity::{FrameArena, HardwareProfile, ObjectPool, RefreshGovernor};
use std::time::Instant;

fn main() {
    const FRAMES: u64 = 10_000;
    let mut arena = FrameArena::with_capacity(64 * 1024).expect("arena");
    let mut pool = ObjectPool::<u64>::with_capacity(256).expect("pool");
    let mut gov = RefreshGovernor::from_profile(HardwareProfile::PIXEL_10_PRO_FOLD_TENSOR_G5);
    let mut sentinel = SentinelTelemetry::with_default_capacity(WorkloadKind::HostCpuBenchmark);

    let mut sim_ts_us = 0u64;
    let batch_start = Instant::now();
    for frame in 0..FRAMES {
        let start = Instant::now();
        arena.reset();
        let scratch = arena.alloc_bytes(4096, 16).expect("scratch");
        scratch[0] = (frame & 0xFF) as u8;
        let handle = pool.insert(frame).expect("pool insert");
        let _ = pool.get(handle);
        let _ = pool.remove(handle).expect("pool remove");

        sim_ts_us += 8_333;
        let elapsed_us = start.elapsed().as_micros() as u64;
        let _decision = gov.step(sim_ts_us, elapsed_us);
        let total_us = start.elapsed().as_micros() as u64;
        sentinel.record(FrameSample {
            total_us,
            cpu_us: total_us,
            frame_interval_us: None,
            gpu_us: None,
            aegis_ns: None,
            arena_high_water_bytes: arena.high_water_bytes(),
            resident_chunks: 0,
            lifecycle_state: LifecycleState::ActivePlay,
        });
    }
    let batch_ns = batch_start.elapsed().as_nanos();
    let avg_ns = batch_ns / u128::from(FRAMES);

    println!("=== HOST CPU ONLY (NOT PIXEL 10 PRO FOLD / TENSOR G5) ===");
    println!("batch_total_ns={batch_ns} frames={FRAMES} avg_ns_per_frame={avg_ns}");
    println!("{}", sentinel.export_text());
    println!("JSON={}", sentinel.export_json());
}
