//! Standalone million-edit persistence & fresh-process reopen verifier.
//!
//! Usage:
//!   million_edit_verify write  <store_root> [count]   (default 1,048,576)
//!   million_edit_verify verify <store_root> [count]
//!
//! Uses a deterministic mathematical coordinate generator with a proven
//! uniqueness property so the verification process NEVER retains a million-entry
//! map in memory. Every single cell is checked individually against the oracle
//! after a fresh process starts, plus untouched neighbors are checked against
//! the Continental baseline generator.

use eidolith::genesis::{Matter, Size};
use eidolith::worldforge::{terrain::TerrainProfile, Profile, WorldKey};
use eidolith_horizon::{
    store_disk_bytes, CommitOutcome, EditCommand, HorizonRuntime, MemoryBudget, RuntimeConfig,
};
use std::env;
use std::time::Instant;

const WORLD_ID: [u8; 16] = [
    0xE1, 0xD0, 0x11, 0x74, 0x4F, 0x4E, 0x47, 0x48,
    0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x01, 0x04,
];
const SEED: i64 = 2_026_122_004;
const DEFAULT_COUNT: usize = 1_048_576; // 2^20 distinct changed cells

fn key() -> WorldKey {
    WorldKey {
        id: WORLD_ID,
        seed: SEED,
        size: Size::Titanic,
    }
}

/// Deterministic unique mapping from sequential index `i` to `(x, y)` spread
/// across 64 distant storage regions in the interior of a Titanic world.
/// Each region receives 16,384 unique edits (64 * 16,384 = 1,048,576).
fn edit_coord(i: usize) -> (i32, i32) {
    let region_idx = (i / 16_384) as i32;
    let in_region = (i % 16_384) as i32;
    // Spread regions widely across -128..+127 horizontally (65,536 tiles wide!)
    let rx = -128 + region_idx * 4;
    let ry = 4; // deep solid Continental stone stratum (y = 1024..1280)
    let lx = in_region % 256;
    let ly = in_region / 256; // 0..64
    (rx * 256 + lx, ry * 256 + ly)
}

fn oracle_matter(i: usize, baseline: Matter) -> Matter {
    let choices = [
        Matter::Aetherstone,
        Matter::Obsidian,
        Matter::Sand,
        Matter::Ice,
    ];
    let pick = choices[i % choices.len()];
    if pick == baseline {
        Matter::Reef
    } else {
        pick
    }
}

fn config() -> RuntimeConfig {
    RuntimeConfig {
        budget: MemoryBudget {
            max_resident_chunks: 16,
            max_edit_pages: 8, // tiny resident set (max 8 of 64 regions cached!)
            ..MemoryBudget::constrained_16m()
        },
        worker_count: 2,
        ..RuntimeConfig::default()
    }
}

fn main() {
    let args: Vec<String> = env::args().collect();
    if args.len() < 3 {
        eprintln!("Usage: million_edit_verify <write|verify> <store_root> [count]");
        std::process::exit(2);
    }
    let mode = args[1].as_str();
    let root = &args[2];
    let count: usize = args
        .get(3)
        .map(|s| s.parse().expect("invalid count"))
        .unwrap_or(DEFAULT_COUNT);

    let world = key();
    let terrain = TerrainProfile::new(world);

    match mode {
        "write" => {
            let t0 = Instant::now();
            let mut rt = HorizonRuntime::open_or_create(root, world, Profile::Continental, config())
                .expect("open runtime");
            let mut batch = Vec::with_capacity(4096);
            let mut attempted = 0usize;
            let mut accepted = 0usize;
            let mut rejected = 0usize;

            for i in 0..count {
                let (x, y) = edit_coord(i);
                let base = terrain.cell(x, y).expect("coord in world").matter;
                if base == Matter::Bedrock {
                    rejected += 1;
                    continue;
                }
                let target = oracle_matter(i, base);
                batch.push(EditCommand {
                    x,
                    y,
                    matter: target,
                    payload: None,
                });
                attempted += 1;
                if batch.len() == 4096 || i + 1 == count {
                    let r = rt.submit_edit_batch(&batch).expect("submit batch");
                    accepted += r.cells_changed;
                    batch.clear();
                }
            }
            let ckpt_t0 = Instant::now();
            let receipt = match rt.request_checkpoint().expect("checkpoint") {
                CommitOutcome::Confirmed(r) => r,
                other => panic!("unexpected commit outcome: {other:?}"),
            };
            let ckpt_ms = ckpt_t0.elapsed().as_secs_f64() * 1000.0;
            let disk_bytes = store_disk_bytes(rt.world_dir().unwrap()).unwrap_or(0);
            let stats = rt.stats();
            rt.close_durable().expect("close durable");
            let total_ms = t0.elapsed().as_secs_f64() * 1000.0;

            println!(
                "WRITE_DONE count={count} attempted={attempted} accepted={accepted} rejected={rejected} \
                 durable_edits={} durable_rev={} regions={} cached_pages={} peak_mem_bytes={} \
                 disk_bytes={} ckpt_ms={ckpt_ms:.2} total_ms={total_ms:.2}",
                receipt.total_distinct_edits,
                receipt.revision,
                receipt.total_pages,
                stats.cached_edit_pages,
                stats.memory.peak_total,
                disk_bytes,
            );
        }
        "verify" => {
            let t0 = Instant::now();
            let mut rt = HorizonRuntime::open_or_create(root, world, Profile::Continental, config())
                .expect("reopen runtime");
            let startup_files = rt.stats().files_opened;
            let startup_edits = rt.stats().total_durable_edits;
            let startup_rev = rt.durable_revision();

            let mut verified = 0usize;
            let mut mismatches = 0usize;
            let mut neighbor_checked = 0usize;
            let mut neighbor_mismatches = 0usize;

            for i in 0..count {
                let (x, y) = edit_coord(i);
                let base = terrain.cell(x, y).expect("coord in world").matter;
                let expected = oracle_matter(i, base);
                let actual = rt.sample_authoritative(x, y).expect("sample");
                if actual == expected {
                    verified += 1;
                } else {
                    mismatches += 1;
                    if mismatches <= 5 {
                        eprintln!("MISMATCH i={i} ({x},{y}): expected={expected:?} actual={actual:?}");
                    }
                }
                // Check untouched neighbor row (ly = 100 in same region) periodically.
                if i % 1024 == 0 {
                    let ny = (y / 256) * 256 + 100;
                    let n_base = terrain.cell(x, ny).expect("neighbor").matter;
                    let n_actual = rt.sample_authoritative(x, ny).expect("neighbor sample");
                    neighbor_checked += 1;
                    if n_actual != n_base {
                        neighbor_mismatches += 1;
                    }
                }
            }

            let stats = rt.stats();
            rt.close_discard().expect("close");
            let total_ms = t0.elapsed().as_secs_f64() * 1000.0;

            println!(
                "VERIFY_DONE count={count} durable_rev={startup_rev} startup_files={startup_files} \
                 startup_edits={startup_edits} verified={verified} mismatches={mismatches} \
                 neighbor_checked={neighbor_checked} neighbor_mismatches={neighbor_mismatches} \
                 cached_pages={} peak_mem_bytes={} total_ms={total_ms:.2}",
                stats.cached_edit_pages, stats.memory.peak_total,
            );
            assert_eq!(mismatches, 0, "edit verification mismatches detected");
            assert_eq!(neighbor_mismatches, 0, "untouched neighbor corruption detected");
            assert_eq!(verified, count);
        }
        other => {
            eprintln!("Unknown mode: {other}");
            std::process::exit(2);
        }
    }
}
