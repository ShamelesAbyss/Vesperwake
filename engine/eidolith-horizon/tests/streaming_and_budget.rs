use eidolith::chunk::Viewport;
use eidolith::genesis::{Matter, Size};
use eidolith::worldforge::{Profile, WorldKey, WorldSession, MAX_EDITS};
use eidolith_horizon::{
    export_ewfg_snapshot, export_streamed_archive, import_ewfg_snapshot, import_streamed_archive,
    DemandClass, EditCommand, EvictionPolicy, FsBackend, HorizonError, HorizonRuntime,
    JobReceipt, MemoryBudget, PagedStore, PrefetchStrategy, RuntimeConfig, WorkerPool,
};
use std::sync::Arc;
use std::time::{Duration, Instant};

fn world(id: u8, seed: i64) -> WorldKey {
    WorldKey {
        id: [id; 16],
        seed,
        size: Size::Medium,
    }
}

fn temp_dir(label: &str) -> std::path::PathBuf {
    let p = std::env::temp_dir().join(format!("eidolith_h_rt_{label}_{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&p);
    std::fs::create_dir_all(&p).unwrap();
    p
}

#[test]
fn multi_worker_modes_and_same_seed_twin_world_isolation() {
    for workers in [0usize, 1, 2, 4] {
        let dir = temp_dir(&format!("twins_w{workers}"));
        let a_key = world(0x11, 424242);
        let b_key = world(0x22, 424242); // SAME SEED, DIFFERENT WORLD ID
        let cfg = RuntimeConfig {
            worker_count: workers,
            eviction_policy: if workers % 2 == 0 {
                EvictionPolicy::SegmentedLru
            } else {
                EvictionPolicy::Lru
            },
            prefetch_strategy: PrefetchStrategy::LeadingEdgeVelocity,
            ..RuntimeConfig::default()
        };
        let mut a = HorizonRuntime::open_or_create(&dir, a_key, Profile::Continental, cfg).unwrap();
        let mut b = HorizonRuntime::open_or_create(&dir, b_key, Profile::Continental, cfg).unwrap();

        let view = Viewport {
            left: -32,
            top: 300,
            right: 31,
            bottom: 363,
        };
        a.retarget_view(view).unwrap();
        b.retarget_view(view).unwrap();

        let deadline = Instant::now() + Duration::from_secs(5);
        loop {
            a.poll_work(64).unwrap();
            b.poll_work(64).unwrap();
            let va = a.acquire_view(view).unwrap();
            let vb = b.acquire_view(view).unwrap();
            if va.available_tiles == va.total_tiles && vb.available_tiles == vb.total_tiles {
                assert_eq!(va.cells, vb.cells, "identical unedited same-seed worlds must match");
                break;
            }
            assert!(Instant::now() < deadline, "timeout waiting for workers={workers}");
            std::thread::yield_now();
        }

        // Edit world A across region boundary x=-1..0; world B must stay untouched!
        let mut edits = Vec::new();
        for x in -4..=4 {
            edits.push(EditCommand {
                x,
                y: 320,
                matter: Matter::Aetherstone,
                payload: None,
            });
        }
        let receipt = a.submit_edit_batch(&edits).unwrap();
        assert_eq!(receipt.regions_touched.len(), 2);
        assert_eq!(a.sample_authoritative(-1, 320).unwrap(), Matter::Aetherstone);
        assert_eq!(a.sample_authoritative(0, 320).unwrap(), Matter::Aetherstone);
        assert_ne!(
            b.sample_authoritative(-1, 320).unwrap(),
            Matter::Aetherstone,
            "world B contaminated by world A!"
        );

        a.request_checkpoint().unwrap();
        let diff = a.diff_last_two_checkpoints(view).unwrap();
        // First checkpoint has no prior history yet; make a second checkpoint and diff.
        a.submit_edit_batch(&[EditCommand {
            x: 2,
            y: 321,
            matter: Matter::Obsidian,
            payload: None,
        }])
        .unwrap();
        a.request_checkpoint().unwrap();
        let diff2 = a.diff_last_two_checkpoints(view).unwrap().unwrap();
        assert_eq!(diff2.from_revision, 1);
        assert_eq!(diff2.to_revision, 2);
        assert_eq!(diff2.changed_tiles.len(), 1);
        let _ = diff;

        a.close_durable().unwrap();
        b.close_durable().unwrap();

        // Reopen world A: edits persist!
        let mut a2 = HorizonRuntime::open_or_create(&dir, a_key, Profile::Continental, cfg).unwrap();
        assert_eq!(a2.sample_authoritative(-1, 320).unwrap(), Matter::Aetherstone);
        assert_eq!(a2.sample_authoritative(0, 320).unwrap(), Matter::Aetherstone);
        assert_eq!(a2.sample_authoritative(2, 321).unwrap(), Matter::Obsidian);
        a2.close_discard().unwrap();
        let _ = std::fs::remove_dir_all(&dir);
    }
}

#[test]
fn shutdown_does_not_deadlock_with_full_completion_channel() {
    let mut pool = WorkerPool::new(2, 32, 1).unwrap(); // completion channel holds only 1 item!
    let key = world(0x44, 999);
    for i in 0..20 {
        let receipt = JobReceipt {
            session_gen: 1,
            epoch: 1,
            issue: i as u64,
            world: key,
            profile: Profile::Continental,
            chunk: eidolith::chunk::Chunk { x: i % 8, y: 10 },
            demand: if i == 0 {
                DemandClass::Collision
            } else {
                DemandClass::Prefetch
            },
        };
        let _ = pool.submit(receipt);
    }
    std::thread::sleep(Duration::from_millis(50));
    // Shutdown MUST return quickly without deadlocking even with channel cap=1.
    pool.shutdown();
}

#[test]
fn budget_shrink_floor_rejection_and_lease_protection() {
    let dir = temp_dir("budget_leases");
    let key = world(0x88, 100);
    let mut rt = HorizonRuntime::open_or_create(&dir, key, Profile::Continental, RuntimeConfig::default()).unwrap();

    // Below hard floor must fail cleanly.
    let too_small = MemoryBudget {
        total_bytes: MemoryBudget::HARD_FLOOR_BYTES - 1,
        ..MemoryBudget::constrained_16m()
    };
    assert!(matches!(rt.set_budget(too_small), Err(HorizonError::BudgetExceeded { .. })));

    // Exact floor succeeds.
    let floor = MemoryBudget {
        total_bytes: MemoryBudget::HARD_FLOOR_BYTES,
        max_resident_chunks: 4,
        max_edit_pages: 4,
        max_dirty_bytes: 64 * 1024,
        max_leases: 2,
        max_in_flight_bytes: 64 * 1024,
        max_ready_bytes: 64 * 1024,
    };
    rt.set_budget(floor).unwrap();

    let view = Viewport {
        left: 0,
        top: 300,
        right: 31,
        bottom: 331,
    };
    let lease = rt.acquire_lease(view).unwrap();
    // close_durable rejects while lease is held.
    assert!(matches!(rt.close_durable(), Err(HorizonError::ActiveLeases(1))));
    assert!(rt.release_lease(lease));
    rt.close_durable().unwrap();
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn historical_ewfg_import_export_and_streamed_archive_round_trip() {
    let dir = temp_dir("migrate");
    let key = world(0x99, 777);
    let mut legacy = WorldSession::new_with_profile(key, 8, MAX_EDITS, Profile::Continental).unwrap();
    let view = Viewport {
        left: -16,
        top: 300,
        right: 15,
        bottom: 331,
    };
    legacy.advance(view, 8).unwrap();
    legacy.edit(-1, 320, Matter::Obsidian).unwrap();
    legacy.edit(0, 320, Matter::Aetherstone).unwrap();
    let ewfg_bytes = legacy.snapshot();
    let original_hash = eidolith_horizon::crc32_ieee(&ewfg_bytes);

    let imp1 = import_ewfg_snapshot(
        &dir,
        key,
        Profile::Continental,
        &ewfg_bytes,
        Arc::new(FsBackend::new()),
    )
    .unwrap();
    assert_eq!(imp1.edits_imported, 2);
    assert!(!imp1.skipped_already_imported);
    // Repeat import must be idempotent.
    let imp2 = import_ewfg_snapshot(
        &dir,
        key,
        Profile::Continental,
        &ewfg_bytes,
        Arc::new(FsBackend::new()),
    )
    .unwrap();
    assert!(imp2.skipped_already_imported);
    // Source bytes untouched.
    assert_eq!(eidolith_horizon::crc32_ieee(&ewfg_bytes), original_hash);

    // Export back to EWFG and verify with original decoder.
    let store = PagedStore::open_read_only(&dir, key, Profile::Continental, Arc::new(FsBackend::new())).unwrap();
    let ewfg_out = dir.join("exported.ewfg");
    let exp = export_ewfg_snapshot(&store, &ewfg_out).unwrap();
    assert_eq!(exp.edits_exported, 2);
    let exported_bytes = std::fs::read(&ewfg_out).unwrap();
    let reopened = WorldSession::reopen_with_profile(key, 8, MAX_EDITS, Profile::Continental, &exported_bytes).unwrap();
    let _ = reopened;

    // Export & import streamed EHSA archive.
    let ehsa_out = dir.join("world.ehsa");
    export_streamed_archive(&store, &ehsa_out).unwrap();
    let dest2 = temp_dir("migrate_ehsa");
    let imp_ehsa = import_streamed_archive(&ehsa_out, &dest2, Arc::new(FsBackend::new())).unwrap();
    assert_eq!(imp_ehsa.edits_imported, 2);

    drop(store);
    let _ = std::fs::remove_dir_all(&dir);
    let _ = std::fs::remove_dir_all(&dest2);
}
