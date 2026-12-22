use eidolith::genesis::{Matter, Size};
use eidolith::worldforge::{Profile, WorldKey};
use eidolith_horizon::{
    CommitOutcome, EditPage, FaultInjectingBackend, FaultMode, FaultPoint, FsBackend, HorizonError,
    PagedStore, RecoveryInspector, RegionCoord, StorageBackend,
};
use std::process::Command;
use std::sync::Arc;

fn world(id: u8) -> WorldKey {
    WorldKey {
        id: [id; 16],
        seed: 1337,
        size: Size::Large,
    }
}

fn temp_dir(label: &str) -> std::path::PathBuf {
    let p = std::env::temp_dir().join(format!("eidolith_h_store_{label}_{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&p);
    std::fs::create_dir_all(&p).unwrap();
    p
}

#[test]
fn multi_region_commit_fault_injection_preserves_coherent_revisions() {
    let points = [
        (FaultPoint::AfterPageWrite, FaultMode::ShortWrite, false),
        (FaultPoint::BeforePageSync, FaultMode::StorageFull, false),
        (FaultPoint::AfterPageSync, FaultMode::UnexpectedIo, false),
        (FaultPoint::DuringIndexWrite, FaultMode::StorageFull, false),
        (FaultPoint::BeforeRootPublish, FaultMode::PermissionDenied, false),
        (FaultPoint::AfterRootPublish, FaultMode::UnexpectedIo, true),
        (FaultPoint::AtDirSync, FaultMode::AmbiguousDirSync, true),
    ];

    for (i, (point, mode, allow_rev2)) in points.iter().enumerate() {
        let dir = temp_dir(&format!("fault_{i}"));
        let w = world(0x30 + i as u8);
        let backend = Arc::new(FaultInjectingBackend::new());
        let mut store = PagedStore::open(&dir, w, Profile::Continental, backend.clone()).unwrap();

        // Commit rev 1 across two regions.
        let r0 = RegionCoord { x: -1, y: 1 };
        let r1 = RegionCoord { x: 0, y: 1 };
        let mut p0 = EditPage::new();
        let mut p1 = EditPage::new();
        p0.set_matter(10, Matter::Obsidian, Matter::Stone);
        p1.set_matter(20, Matter::Obsidian, Matter::Stone);
        let out1 = store.commit_checkpoint(&[(r0, &p0), (r1, &p1)]).unwrap();
        assert!(matches!(out1, CommitOutcome::Confirmed(r) if r.revision == 1));

        // Arm fault for rev 2 modifying BOTH regions to Sand.
        let mut p0b = p0.clone();
        let mut p1b = p1.clone();
        p0b.set_matter(10, Matter::Sand, Matter::Stone);
        p1b.set_matter(20, Matter::Sand, Matter::Stone);
        backend.arm(*point, *mode, 0);
        let res2 = store.commit_checkpoint(&[(r0, &p0b), (r1, &p1b)]);
        if *point == FaultPoint::AtDirSync {
            assert!(matches!(res2, Ok(CommitOutcome::AmbiguousReconcileNeeded { revision: 2, .. })));
        } else {
            assert!(res2.is_err(), "expected fault at {point:?}");
        }
        drop(store);

        // Reopen in read-only mode and verify NO mixed revision exists.
        let ro = PagedStore::open_read_only(&dir, w, Profile::Continental, Arc::new(FsBackend::new())).unwrap();
        let rev = ro.durable_revision();
        let m0 = ro.load_page(r0).unwrap().unwrap().get_matter(10).unwrap();
        let m1 = ro.load_page(r1).unwrap().unwrap().get_matter(20).unwrap();
        if rev == 1 {
            assert_eq!((m0, m1), (Matter::Obsidian, Matter::Obsidian));
        } else if rev == 2 && *allow_rev2 {
            assert_eq!((m0, m1), (Matter::Sand, Matter::Sand));
        } else {
            panic!("unexpected mixed/invalid revision {rev} with ({m0:?}, {m1:?}) at {point:?}");
        }
        drop(ro);
        let _ = std::fs::remove_dir_all(&dir);
    }
}

#[test]
fn child_process_crash_exit_leaves_coherent_store_and_recoverable_lock() {
    if let Ok(crash_dir) = std::env::var("EIDOLITH_CRASH_CHILD_DIR") {
        let idx: usize = std::env::var("EIDOLITH_CRASH_POINT").unwrap().parse().unwrap();
        let point = [
            FaultPoint::AfterPageWrite,
            FaultPoint::DuringIndexWrite,
            FaultPoint::BeforeRootPublish,
            FaultPoint::AfterRootPublish,
            FaultPoint::AfterReceipt,
        ][idx];
        let w = world(0x55);
        let backend = Arc::new(FaultInjectingBackend::new());
        let mut store = PagedStore::open_recover_lock(&crash_dir, w, Profile::Continental, backend.clone()).unwrap();
        let r0 = RegionCoord { x: -1, y: 1 };
        let r1 = RegionCoord { x: 0, y: 1 };
        let mut p0 = EditPage::new();
        let mut p1 = EditPage::new();
        p0.set_matter(5, Matter::Aetherstone, Matter::Stone);
        p1.set_matter(5, Matter::Aetherstone, Matter::Stone);
        backend.arm(point, FaultMode::CrashExit, 0);
        let _ = store.commit_checkpoint(&[(r0, &p0), (r1, &p1)]);
        std::process::exit(0);
    }

    let exe = std::env::current_exe().unwrap();
    for idx in 0..5 {
        let dir = temp_dir(&format!("child_crash_{idx}"));
        let w = world(0x55);
        // Seed rev 1 before crashing on rev 2.
        {
            let mut store = PagedStore::open(&dir, w, Profile::Continental, Arc::new(FsBackend::new())).unwrap();
            let mut p0 = EditPage::new();
            let mut p1 = EditPage::new();
            p0.set_matter(5, Matter::Obsidian, Matter::Stone);
            p1.set_matter(5, Matter::Obsidian, Matter::Stone);
            store.commit_checkpoint(&[(RegionCoord { x: -1, y: 1 }, &p0), (RegionCoord { x: 0, y: 1 }, &p1)]).unwrap();
        }
        let status = Command::new(&exe)
            .arg("--exact")
            .arg("child_process_crash_exit_leaves_coherent_store_and_recoverable_lock")
            .arg("--nocapture")
            .env("EIDOLITH_CRASH_CHILD_DIR", &dir)
            .env("EIDOLITH_CRASH_POINT", idx.to_string())
            .status()
            .unwrap();
        assert_eq!(status.code(), Some(99), "child did not hit CrashExit for idx {idx}");

        // Writer lock should still be present and block a blind writer.
        assert!(matches!(
            PagedStore::open(&dir, w, Profile::Continental, Arc::new(FsBackend::new())),
            Err(HorizonError::ConflictingWriter)
        ));

        // Explicit stale-lock recovery succeeds and sees coherent rev 1 or rev 2.
        let ro = PagedStore::open_read_only(&dir, w, Profile::Continental, Arc::new(FsBackend::new())).unwrap();
        let rev = ro.durable_revision();
        let m0 = ro.load_page(RegionCoord { x: -1, y: 1 }).unwrap().unwrap().get_matter(5).unwrap();
        let m1 = ro.load_page(RegionCoord { x: 0, y: 1 }).unwrap().unwrap().get_matter(5).unwrap();
        if idx == 4 {
            // AfterReceipt: rev 2 MUST survive!
            assert_eq!(rev, 2);
            assert_eq!((m0, m1), (Matter::Aetherstone, Matter::Aetherstone));
        } else {
            assert_eq!(m0, m1, "mixed revision detected at idx {idx}");
            assert!(rev == 1 || rev == 2);
        }
        drop(ro);
        let recovered = PagedStore::open_recover_lock(&dir, w, Profile::Continental, Arc::new(FsBackend::new())).unwrap();
        assert_eq!(recovered.durable_revision(), rev);
        drop(recovered);
        let _ = std::fs::remove_dir_all(&dir);
    }
}

#[test]
fn lock_exclusion_lazy_startup_gc_and_recovery_inspector() {
    let dir = temp_dir("ops");
    let w = world(0x77);
    let backend = Arc::new(FsBackend::new());
    let mut store = PagedStore::open(&dir, w, Profile::Continental, backend.clone()).unwrap();
    store.set_max_history(1);

    // Second writer rejected.
    assert!(matches!(
        PagedStore::open(&dir, w, Profile::Continental, Arc::new(FsBackend::new())),
        Err(HorizonError::ConflictingWriter)
    ));

    // Create 3 revisions across 4 regions.
    for rev in 0..3u16 {
        let mut p = EditPage::new();
        p.set_matter(rev + 1, Matter::Lava, Matter::Stone);
        store.commit_checkpoint(&[(RegionCoord { x: rev as i32, y: 1 }, &p)]).unwrap();
    }
    // Rewrite region 0 so older gen becomes GC candidate once history rolls past it.
    for rev in 0..3u16 {
        let mut p = EditPage::new();
        p.set_matter(rev + 50, Matter::Ice, Matter::Stone);
        store.commit_checkpoint(&[(RegionCoord { x: 0, y: 1 }, &p)]).unwrap();
    }
    let gc = store.collect_garbage(64).unwrap();
    assert!(gc.pages_removed >= 1 || gc.roots_removed >= 1);
    drop(store);

    // Fresh open opens <= 3 files total (STORE_META, CURRENT, active root).
    let b2 = Arc::new(FsBackend::new());
    let _ro = PagedStore::open_read_only(&dir, w, Profile::Continental, b2.clone()).unwrap();
    assert!(b2.files_opened() <= 3, "opened {} files at startup", b2.files_opened());

    // Quick and full read-only inspector both pass.
    let quick = RecoveryInspector::inspect(&dir, w, Profile::Continental, Arc::new(FsBackend::new()), false, |_, _| true).unwrap();
    assert!(quick.is_healthy());
    assert_eq!(quick.verified_pages, 0);

    let full = RecoveryInspector::inspect(&dir, w, Profile::Continental, Arc::new(FsBackend::new()), true, |_, _| true).unwrap();
    assert!(full.is_healthy());
    assert_eq!(full.verified_pages, full.referenced_pages);

    // Corrupt one page blob referenced by the active manifest and verify inspector reports the exact region without repairing it.
    let (&target_region, &target_pref) = _ro.manifest().pages.iter().next().unwrap();
    let corrupt_target = PagedStore::page_path(_ro.world_dir(), target_region, target_pref.generation);
    let mut bytes = std::fs::read(&corrupt_target).unwrap();
    *bytes.last_mut().unwrap() ^= 0xAA;
    std::fs::write(&corrupt_target, bytes).unwrap();
    let bad = RecoveryInspector::inspect(&dir, w, Profile::Continental, Arc::new(FsBackend::new()), true, |_, _| true).unwrap();
    assert!(!bad.is_healthy());
    assert!(!bad.issues.is_empty());
    assert_eq!(bad.issues[0].region, Some(target_region));

    drop(_ro);
    let _ = std::fs::remove_dir_all(&dir);
}
