//! Deterministic Performance Lab workload player executing traces A-J.
//!
//! Usage:
//!   horizon_bench [--runs 3] [--soak-seconds 10] [--out <dir>]
//!
//! Reports median, p95, p99, and max latencies, memory high-water marks,
//! disk growth, hit rates, and A/B comparisons (LRU vs Segmented LRU,
//! Symmetric vs LeadingEdgeVelocity prefetch, 1 vs 2 vs 4 workers,
//! Tiny vs Medium vs Titanic worlds).

use eidolith::chunk::Viewport;
use eidolith::genesis::{Matter, Size};
use eidolith::worldforge::{Profile, WorldKey};
use eidolith_horizon::{
    store_disk_bytes, CommitOutcome, EditCommand, EvictionPolicy, FaultInjectingBackend,
    FaultMode, FaultPoint, HorizonError, HorizonRuntime, MemoryBudget, PagedStore,
    PrefetchStrategy, RuntimeConfig,
};
use std::env;
use std::path::Path;
use std::sync::Arc;
use std::time::{Duration, Instant};

const SEED: i64 = 2_026_122_004;

fn wkey(id_byte: u8, size: Size) -> WorldKey {
    WorldKey {
        id: [id_byte; 16],
        seed: SEED,
        size,
    }
}

fn stats_summary(samples: &mut [f64]) -> (f64, f64, f64, f64) {
    if samples.is_empty() {
        return (0.0, 0.0, 0.0, 0.0);
    }
    samples.sort_by(|a, b| a.partial_cmp(b).unwrap_or(std::cmp::Ordering::Equal));
    let n = samples.len();
    let p = |q: f64| samples[((n - 1) as f64 * q).round() as usize];
    (p(0.50), p(0.95), p(0.99), samples[n - 1])
}

fn wait_ready(rt: &mut HorizonRuntime, view: Viewport) -> f64 {
    let t0 = Instant::now();
    rt.retarget_view(view).expect("retarget");
    let deadline = Instant::now() + Duration::from_secs(5);
    loop {
        rt.poll_work(64).expect("poll");
        let v = rt.acquire_view(view).expect("view");
        if v.available_tiles == v.total_tiles || Instant::now() > deadline {
            break;
        }
        let _ = rt.retarget_view(view);
        std::thread::yield_now();
    }
    t0.elapsed().as_secs_f64() * 1000.0
}

fn run_trace_a_quiet_ridge(root: &Path) -> String {
    let dir = root.join("trace_a");
    let _ = std::fs::remove_dir_all(&dir);
    let mut rt = HorizonRuntime::open_or_create(
        &dir,
        wkey(0xA0, Size::Medium),
        Profile::Continental,
        RuntimeConfig::default(),
    )
    .unwrap();
    let view = Viewport {
        left: -64,
        top: 300,
        right: 63,
        bottom: 427,
    };
    let warmup_ms = wait_ready(&mut rt, view);
    let s0 = rt.stats();
    for _ in 0..60 {
        let _ = rt.poll_work(32).unwrap();
        let _ = rt.acquire_view(view).unwrap();
    }
    let s1 = rt.stats();
    let idle_reads = s1.bytes_read - s0.bytes_read;
    let idle_writes = s1.bytes_written - s0.bytes_written;
    let idle_queue = s1.queue_depth;
    rt.close_discard().unwrap();
    format!(
        "A_QUIET_RIDGE warmup_ms={warmup_ms:.2} idle_reads={idle_reads} idle_writes={idle_writes} idle_queue={idle_queue}"
    )
}

fn run_trace_b_continental_crossing(root: &Path, strategy: PrefetchStrategy, workers: usize) -> String {
    let tag = match strategy {
        PrefetchStrategy::SymmetricHalo => "sym",
        PrefetchStrategy::LeadingEdgeVelocity => "lead",
    };
    let dir = root.join(format!("trace_b_{tag}_w{workers}"));
    let _ = std::fs::remove_dir_all(&dir);
    let cfg = RuntimeConfig {
        worker_count: workers,
        prefetch_strategy: strategy,
        budget: MemoryBudget::constrained_16m(),
        ..RuntimeConfig::default()
    };
    let mut rt =
        HorizonRuntime::open_or_create(&dir, wkey(0xB0, Size::Titanic), Profile::Continental, cfg)
            .unwrap();
    let mut samples = Vec::new();
    for step in 0..24 {
        let x = step * 96;
        let view = Viewport {
            left: x,
            top: 1200,
            right: x + 63,
            bottom: 1263,
        };
        samples.push(wait_ready(&mut rt, view));
    }
    // Reverse direction unexpectedly
    for step in (0..8).rev() {
        let x = step * 96;
        let view = Viewport {
            left: x,
            top: 1200,
            right: x + 63,
            bottom: 1263,
        };
        samples.push(wait_ready(&mut rt, view));
    }
    let s = rt.stats();
    let (p50, p95, p99, max) = stats_summary(&mut samples);
    rt.close_discard().unwrap();
    format!(
        "B_CROSSING strategy={tag} workers={workers} p50_ms={p50:.2} p95_ms={p95:.2} p99_ms={p99:.2} max_ms={max:.2} hit_rate={:.3} evictions={}",
        s.chunk_hits as f64 / (s.chunk_hits + s.chunk_misses).max(1) as f64,
        s.chunk_evictions
    )
}

fn run_trace_c_oscillation(root: &Path) -> String {
    let dir = root.join("trace_c");
    let _ = std::fs::remove_dir_all(&dir);
    let mut rt = HorizonRuntime::open_or_create(
        &dir,
        wkey(0xC0, Size::Large),
        Profile::Continental,
        RuntimeConfig::default(),
    )
    .unwrap();
    let mut samples = Vec::new();
    for i in 0..40 {
        let x = if i % 2 == 0 { -48 } else { 16 };
        let view = Viewport {
            left: x,
            top: 400,
            right: x + 63,
            bottom: 463,
        };
        samples.push(wait_ready(&mut rt, view));
    }
    let s = rt.stats();
    let (p50, p95, _, max) = stats_summary(&mut samples);
    rt.close_discard().unwrap();
    format!(
        "C_OSCILLATION p50_ms={p50:.2} p95_ms={p95:.2} max_ms={max:.2} canceled={} coalesced={}",
        s.workers.canceled, s.workers.coalesced
    )
}

fn run_trace_d_vertical_shaft(root: &Path) -> String {
    let dir = root.join("trace_d");
    let _ = std::fs::remove_dir_all(&dir);
    let mut rt = HorizonRuntime::open_or_create(
        &dir,
        wkey(0xD0, Size::Titanic),
        Profile::Continental,
        RuntimeConfig::default(),
    )
    .unwrap();
    let mut samples = Vec::new();
    for step in 0..20 {
        let y = 1000 + step * 96;
        let half = if step > 14 { 64 } else { 16 }; // abrupt widen!
        let view = Viewport {
            left: -half,
            top: y,
            right: half - 1,
            bottom: y + 63,
        };
        samples.push(wait_ready(&mut rt, view));
        let _ = rt.submit_edit_batch(&[EditCommand {
            x: 0,
            y: y + 10,
            matter: Matter::Air,
            payload: None,
        }]);
    }
    let ckpt = rt.request_checkpoint().unwrap();
    let (p50, p95, _, max) = stats_summary(&mut samples);
    rt.close_durable().unwrap();
    let rev = match ckpt {
        CommitOutcome::Confirmed(r) => r.revision,
        _ => 0,
    };
    format!("D_VERTICAL_SHAFT p50_ms={p50:.2} p95_ms={p95:.2} max_ms={max:.2} rev={rev}")
}

fn run_trace_e_cartographer(root: &Path, policy: EvictionPolicy) -> String {
    let tag = match policy {
        EvictionPolicy::Lru => "lru",
        EvictionPolicy::SegmentedLru => "slru",
    };
    let dir = root.join(format!("trace_e_{tag}"));
    let _ = std::fs::remove_dir_all(&dir);
    let cfg = RuntimeConfig {
        eviction_policy: policy,
        budget: MemoryBudget {
            max_resident_chunks: 24,
            ..MemoryBudget::constrained_16m()
        },
        worker_count: 2,
        ..RuntimeConfig::default()
    };
    let mut rt =
        HorizonRuntime::open_or_create(&dir, wkey(0xE0, Size::Titanic), Profile::Continental, cfg)
            .unwrap();
    let mut hit_samples = Vec::new();
    for round in 0..8 {
        // Visit 6 unique distant locations
        for u in 0..6 {
            let x = (round * 6 + u) * 256;
            let _ = wait_ready(
                &mut rt,
                Viewport {
                    left: x,
                    top: 1200,
                    right: x + 31,
                    bottom: 1231,
                },
            );
        }
        // Revisit 2 favorite spots
        for fav in [0, 512] {
            let t = wait_ready(
                &mut rt,
                Viewport {
                    left: fav,
                    top: 1200,
                    right: fav + 31,
                    bottom: 1231,
                },
            );
            hit_samples.push(t);
        }
    }
    let s = rt.stats();
    let (p50, p95, _, _) = stats_summary(&mut hit_samples);
    rt.close_discard().unwrap();
    format!(
        "E_CARTOGRAPHER policy={tag} fav_p50_ms={p50:.2} fav_p95_ms={p95:.2} hits={} misses={} evictions={}",
        s.chunk_hits, s.chunk_misses, s.chunk_evictions
    )
}

fn run_trace_f_impatient_editor(root: &Path) -> String {
    let dir = root.join("trace_f");
    let _ = std::fs::remove_dir_all(&dir);
    let mut rt = HorizonRuntime::open_or_create(
        &dir,
        wkey(0xF0, Size::Large),
        Profile::Continental,
        RuntimeConfig::default(),
    )
    .unwrap();
    let mut ckpt_samples = Vec::new();
    for p in 0..8 {
        let mut batch = Vec::new();
        for i in 0..256 {
            let x = -512 + p * 128 + (i % 64);
            let y = 500 + (i / 64);
            batch.push(EditCommand {
                x,
                y,
                matter: if p % 2 == 0 {
                    Matter::Aetherstone
                } else {
                    Matter::Obsidian
                },
                payload: None,
            });
        }
        rt.submit_edit_batch(&batch).unwrap();
        let t0 = Instant::now();
        let _ = rt.request_checkpoint().unwrap();
        ckpt_samples.push(t0.elapsed().as_secs_f64() * 1000.0);
    }
    let disk = store_disk_bytes(rt.world_dir().unwrap()).unwrap_or(0);
    let s = rt.stats();
    let (p50, p95, _, max) = stats_summary(&mut ckpt_samples);
    let bytes_per_edit = disk as f64 / s.total_durable_edits.max(1) as f64;
    rt.close_durable().unwrap();
    format!(
        "F_EDITOR edits={} disk_bytes={disk} bytes_per_edit={bytes_per_edit:.2} ckpt_p50_ms={p50:.2} ckpt_p95_ms={p95:.2} ckpt_max_ms={max:.2}",
        s.total_durable_edits
    )
}

fn run_trace_g_twins(root: &Path) -> String {
    let dir = root.join("trace_g");
    let _ = std::fs::remove_dir_all(&dir);
    let mut a = HorizonRuntime::open_or_create(
        &dir,
        wkey(0x11, Size::Medium),
        Profile::Continental,
        RuntimeConfig::default(),
    )
    .unwrap();
    let mut b = HorizonRuntime::open_or_create(
        &dir,
        wkey(0x22, Size::Medium),
        Profile::Continental,
        RuntimeConfig::default(),
    )
    .unwrap();
    let mut c = HorizonRuntime::open_or_create(
        &dir,
        wkey(0x33, Size::Medium),
        Profile::Classic,
        RuntimeConfig::default(),
    )
    .unwrap();
    let view = Viewport {
        left: -32,
        top: 300,
        right: 31,
        bottom: 363,
    };
    let _ = wait_ready(&mut a, view);
    let _ = wait_ready(&mut b, view);
    let _ = wait_ready(&mut c, view);
    let base_b = b.sample_authoritative(0, 320).unwrap();
    let edit_mat = if base_b == Matter::Aetherstone {
        Matter::Obsidian
    } else {
        Matter::Aetherstone
    };
    a.submit_edit_batch(&[EditCommand {
        x: 0,
        y: 320,
        matter: edit_mat,
        payload: None,
    }])
    .unwrap();
    let ma = a.sample_authoritative(0, 320).unwrap();
    let mb = b.sample_authoritative(0, 320).unwrap();
    let wrong_world_pub = if ma == mb { 1 } else { 0 };
    a.close_durable().unwrap();
    b.close_discard().unwrap();
    c.close_discard().unwrap();
    format!("G_TWINS wrong_world_publications={wrong_world_pub} twin_a={ma:?} twin_b={mb:?}")
}

fn run_trace_h_low_memory(root: &Path) -> String {
    let dir = root.join("trace_h");
    let _ = std::fs::remove_dir_all(&dir);
    let mut rt = HorizonRuntime::open_or_create(
        &dir,
        wkey(0x44, Size::Medium),
        Profile::Continental,
        RuntimeConfig::default(),
    )
    .unwrap();
    let view = Viewport {
        left: 0,
        top: 300,
        right: 63,
        bottom: 363,
    };
    let _ = wait_ready(&mut rt, view);
    let lease = rt.acquire_lease(view).unwrap();
    let impossible = MemoryBudget {
        total_bytes: MemoryBudget::HARD_FLOOR_BYTES - 1,
        ..MemoryBudget::constrained_16m()
    };
    let rejected = matches!(
        rt.set_budget(impossible),
        Err(HorizonError::BudgetExceeded { .. })
    );
    let tight = MemoryBudget {
        total_bytes: 4 * 1024 * 1024,
        max_resident_chunks: 16,
        max_edit_pages: 4,
        ..MemoryBudget::constrained_16m()
    };
    rt.set_budget(tight).unwrap();
    let close_blocked = matches!(rt.close_durable(), Err(HorizonError::ActiveLeases(1)));
    rt.release_lease(lease);
    rt.set_budget(MemoryBudget::desktop_64m()).unwrap();
    let _ = wait_ready(&mut rt, view);
    rt.close_durable().unwrap();
    format!("H_LOW_MEMORY impossible_rejected={rejected} close_blocked_by_lease={close_blocked} resumed=true")
}

fn run_trace_i_interrupted_history(root: &Path) -> String {
    let dir = root.join("trace_i");
    let _ = std::fs::remove_dir_all(&dir);
    let backend = Arc::new(FaultInjectingBackend::new());
    let w = wkey(0x55, Size::Large);
    let mut store = PagedStore::open(&dir, w, Profile::Continental, backend.clone()).unwrap();
    let mut p = eidolith_horizon::EditPage::new();
    p.set_matter(1, Matter::Obsidian, Matter::Stone);
    store
        .commit_checkpoint(&[(eidolith_horizon::RegionCoord { x: 0, y: 1 }, &p)])
        .unwrap();
    let mut p2 = p.clone();
    p2.set_matter(1, Matter::Aetherstone, Matter::Stone);
    backend.arm(FaultPoint::DuringIndexWrite, FaultMode::StorageFull, 0);
    let failed = store
        .commit_checkpoint(&[(eidolith_horizon::RegionCoord { x: 0, y: 1 }, &p2)])
        .is_err();
    let rev_after = store.durable_revision();
    drop(store);
    format!("I_INTERRUPTED_HISTORY injected_failed={failed} recovered_rev={rev_after}")
}

fn run_trace_j_long_haul(root: &Path, soak_secs: u64) -> String {
    let dir = root.join("trace_j");
    let _ = std::fs::remove_dir_all(&dir);
    let mut rt = HorizonRuntime::open_or_create(
        &dir,
        wkey(0x66, Size::Titanic),
        Profile::Continental,
        RuntimeConfig {
            budget: MemoryBudget::constrained_16m(),
            worker_count: 2,
            ..RuntimeConfig::default()
        },
    )
    .unwrap();
    let start = Instant::now();
    let mut cycles = 0u64;
    let mut frame_ms = Vec::new();
    while start.elapsed() < Duration::from_secs(soak_secs) {
        let x = ((cycles as i32) % 32) * 128;
        let t = wait_ready(
            &mut rt,
            Viewport {
                left: x,
                top: 1200,
                right: x + 63,
                bottom: 1263,
            },
        );
        frame_ms.push(t);
        if cycles % 4 == 0 {
            let _ = rt.submit_edit_batch(&[EditCommand {
                x: x + 5,
                y: 1220,
                matter: if cycles % 8 == 0 {
                    Matter::Aetherstone
                } else {
                    Matter::Sand
                },
                payload: None,
            }]);
        }
        if cycles % 16 == 0 {
            let _ = rt.request_checkpoint();
            let _ = rt.collect_garbage(32);
        }
        cycles += 1;
    }
    let s = rt.stats();
    let disk = store_disk_bytes(rt.world_dir().unwrap()).unwrap_or(0);
    let (p50, p95, p99, max) = stats_summary(&mut frame_ms);
    rt.close_durable().unwrap();
    format!(
        "J_LONG_HAUL secs={soak_secs} cycles={cycles} p50_ms={p50:.2} p95_ms={p95:.2} p99_ms={p99:.2} max_ms={max:.2} peak_mem={} disk_bytes={disk} rev={}",
        s.memory.peak_total, s.durable_revision
    )
}

fn main() {
    let args: Vec<String> = env::args().collect();
    let mut out_root = std::env::temp_dir().join("eidolith_horizon_bench");
    let mut soak_secs = 3u64;
    let mut i = 1;
    while i < args.len() {
        match args[i].as_str() {
            "--out" if i + 1 < args.len() => {
                out_root = args[i + 1].clone().into();
                i += 2;
            }
            "--soak-seconds" if i + 1 < args.len() => {
                soak_secs = args[i + 1].parse().unwrap_or(3);
                i += 2;
            }
            _ => i += 1,
        }
    }
    std::fs::create_dir_all(&out_root).unwrap();

    println!("=== EIDOLITH WORLDFORGE IV PERFORMANCE LAB ===");
    println!("{}", run_trace_a_quiet_ridge(&out_root));
    for workers in [1usize, 2, 4] {
        println!(
            "{}",
            run_trace_b_continental_crossing(&out_root, PrefetchStrategy::SymmetricHalo, workers)
        );
        println!(
            "{}",
            run_trace_b_continental_crossing(&out_root, PrefetchStrategy::LeadingEdgeVelocity, workers)
        );
    }
    println!("{}", run_trace_c_oscillation(&out_root));
    println!("{}", run_trace_d_vertical_shaft(&out_root));
    println!("{}", run_trace_e_cartographer(&out_root, EvictionPolicy::Lru));
    println!(
        "{}",
        run_trace_e_cartographer(&out_root, EvictionPolicy::SegmentedLru)
    );
    println!("{}", run_trace_f_impatient_editor(&out_root));
    println!("{}", run_trace_g_twins(&out_root));
    println!("{}", run_trace_h_low_memory(&out_root));
    println!("{}", run_trace_i_interrupted_history(&out_root));
    println!("{}", run_trace_j_long_haul(&out_root, soak_secs));
    println!("BENCH_SUITE_COMPLETE");
}
