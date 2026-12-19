//! Host CPU overhead benchmark for AEGIS async integrity checks.
//!
//! NOTE: Numbers reported here are host CPU measurements only, NOT Pixel 10 Pro Fold
//! or Google Tensor G5 hardware benchmarks.

use eidolith::aegis::{AegisEngine, ProtectedU64, ResponsePolicy, SaveIntegritySeal};
use std::time::Instant;

fn main() {
    const TICKS: u64 = 10_000;
    let mut engine = AegisEngine::new(0xE1D0_1174, 120, ResponsePolicy::ObserveOnly);
    let mut values: Vec<ProtectedU64> = (0..16)
        .map(|i| ProtectedU64::new(i * 100, i + 1))
        .collect();

    let mut wall_us = 0u64;
    let batch_start = Instant::now();
    for _ in 0..TICKS {
        wall_us += 8_333;
        let _ = engine.tick_async_budget(wall_us, 1, &mut values);
    }
    let batch_ns = batch_start.elapsed().as_nanos();

    let seal = SaveIntegritySeal::new([0x5Au8; 32]);
    let payload = vec![0xA5u8; 4096];
    let seal_start = Instant::now();
    let tag = seal.seal(&payload);
    let seal_status = seal.verify(&payload, &tag);
    let seal_ns = seal_start.elapsed().as_nanos();

    println!("=== HOST CPU ONLY (NOT PIXEL 10 PRO FOLD / TENSOR G5) ===");
    println!(
        "aegis_ticks={TICKS} protected_values=16 batch_ns={batch_ns} avg_ns_per_tick={}",
        batch_ns / u128::from(TICKS)
    );
    println!(
        "hmac_sha256_4kb_seal_and_verify_ns={seal_ns} status={seal_status:?} enforcement={:?}",
        engine.enforcement()
    );
}
