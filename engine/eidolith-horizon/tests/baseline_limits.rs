use eidolith::genesis::{Matter, Size};
use eidolith::worldforge::{Profile, WorldKey, WorldSession, MAX_EDITS};
use eidolith_horizon::{
    EditCommand, HorizonRuntime, MemoryBudget, RuntimeConfig,
};

fn test_world(id_byte: u8) -> WorldKey {
    WorldKey {
        id: [id_byte; 16],
        seed: 2026_1220,
        size: Size::Large,
    }
}

#[test]
fn legacy_world_session_rejects_above_max_edits() {
    let key = test_world(0xA1);
    assert!(WorldSession::new_with_profile(key, 4, MAX_EDITS + 1, Profile::Continental).is_none());
    let ok = WorldSession::new_with_profile(key, 4, MAX_EDITS, Profile::Continental);
    assert!(ok.is_some());
}

#[test]
fn horizon_exceeds_legacy_max_edits_plus_one_with_small_cache() {
    let tmp = std::env::temp_dir().join(format!("eidolith_horizon_cap1_{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&tmp);
    std::fs::create_dir_all(&tmp).unwrap();

    let key = test_world(0xB2);
    let target = MAX_EDITS + 1; // 262,145 distinct changed cells
    let cfg = RuntimeConfig {
        budget: MemoryBudget {
            max_resident_chunks: 8,
            max_edit_pages: 8, // tiny edit-page cache forces repeated dirty spills!
            ..MemoryBudget::constrained_16m()
        },
        worker_count: 2,
        ..RuntimeConfig::default()
    };

    let mut rt = HorizonRuntime::open_or_create(&tmp, key, Profile::Continental, cfg).unwrap();
    let terrain = eidolith::worldforge::terrain::TerrainProfile::new(key);

    // Spread 262,145 distinct legal non-baseline edits across 32 distant regions.
    let mut accepted = 0usize;
    let mut batch = Vec::with_capacity(4096);
    let mut region_i = 0i32;
    'outer: while accepted < target {
        let rx = -16 + (region_i % 32);
        let ry = 1; // underground stone band well above bedrock
        region_i += 1;
        for ly in 0..128i32 {
            for lx in 0..256i32 {
                let x = rx * 256 + lx;
                let y = ry * 256 + ly;
                let base = terrain.cell(x, y).unwrap().matter;
                if base == Matter::Bedrock {
                    continue;
                }
                let next = if base == Matter::Aetherstone {
                    Matter::Obsidian
                } else {
                    Matter::Aetherstone
                };
                batch.push(EditCommand {
                    x,
                    y,
                    matter: next,
                    payload: None,
                });
                accepted += 1;
                if batch.len() == 4096 || accepted == target {
                    let receipt = rt.submit_edit_batch(&batch).unwrap();
                    assert_eq!(receipt.cells_changed, batch.len());
                    batch.clear();
                }
                if accepted == target {
                    break 'outer;
                }
            }
        }
    }

    let ckpt = rt.request_checkpoint().unwrap();
    let receipt = match ckpt {
        eidolith_horizon::CommitOutcome::Confirmed(r) => r,
        other => panic!("expected confirmed checkpoint, got {other:?}"),
    };
    assert_eq!(receipt.total_distinct_edits, target as u64);
    let stats = rt.stats();
    assert!(stats.cached_edit_pages <= 8, "cache exceeded cap: {}", stats.cached_edit_pages);
    rt.close_durable().unwrap();

    // Reopen fresh runtime and confirm lazy startup + exact durable edit count.
    let rt2 = HorizonRuntime::open_or_create(&tmp, key, Profile::Continental, cfg).unwrap();
    let s2 = rt2.stats();
    assert_eq!(s2.total_durable_edits, target as u64);
    assert!(s2.files_opened <= 3, "startup opened {} files (expected <= 3)", s2.files_opened);
    drop(rt2);
    let _ = std::fs::remove_dir_all(&tmp);
}
