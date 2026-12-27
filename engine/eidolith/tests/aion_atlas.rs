use eidolith::atlas::{
    AtlasError, AtlasRegionKey, AtlasRequestPriority, AtlasStatus, AtlasStreamer,
    CameraOriginRebaser, MemoryAtlasBackend,
};
use std::sync::Arc;
use std::time::Duration;

#[test]
fn atlas_negative_coords_rebasing_coalescing_reversal_and_stale_rejection() {
    let backend = Arc::new(MemoryAtlasBackend::new());
    let mut atlas = AtlasStreamer::new(42, 1, 2, 64 * 1024, 32, backend);

    // Long travel & negative coordinates with zero precision drift after rebasing.
    let mut rebaser = CameraOriginRebaser::new(256);
    assert!(rebaser.update_anchor(-5_000_000, -3_000_000));
    let (vx, vy) = rebaser.world_to_view_f32(-5_000_004, -2_999_996);
    assert_eq!((vx, vy), (-4.0, 4.0));

    let neg_key = AtlasRegionKey::from_tile(-5_000_004, -3_000_001);
    assert!(atlas.request_region(neg_key, AtlasRequestPriority::MotionPrefetch).unwrap());
    // Duplicate coalescing & priority upgrade.
    assert!(!atlas.request_region(neg_key, AtlasRequestPriority::CriticalVisible).unwrap());
    assert!(atlas.metrics.coalesced_jobs >= 1);

    // Rapid direction reversal cancels old epoch requests & rejects stale results.
    atlas.advance_epoch_and_cancel_stale();
    let dest = AtlasRegionKey::from_tile(100, 100);
    assert!(atlas.request_region(dest, AtlasRequestPriority::CriticalVisible).unwrap());
    let start = std::time::Instant::now();
    while !atlas.is_resident(dest) && start.elapsed() < Duration::from_secs(5) {
        atlas.poll(16);
        std::thread::yield_now();
    }
    assert!(atlas.is_resident(dest));
    assert!(!atlas.is_resident(neg_key));
    assert_eq!(atlas.metrics.stale_jobs_rejected, 1);
}

#[test]
fn atlas_edits_survive_eviction_storage_full_corruption_and_worker_fallback() {
    let backend = Arc::new(MemoryAtlasBackend::new());
    let mut atlas = AtlasStreamer::new(7, 1, 2, 4096, 16, backend.clone());

    // Edit non-resident region -> authoritative independently of cache residency.
    let k = atlas.apply_edit(-20, -10, 999).unwrap();
    assert!(!atlas.is_resident(k));
    assert_eq!(atlas.sample_authoritative(-20, -10).unwrap(), 999);

    // Flush succeeds, then simulate interrupted write & truncated read -> previous checkpoint recovers!
    assert_eq!(atlas.flush_dirty_deltas().unwrap(), 1);
    atlas.apply_edit(-20, -10, 777).unwrap();
    backend.arm_interrupted_write(true);
    assert_eq!(atlas.flush_dirty_deltas(), Err(AtlasError::IoFailure));
    assert_eq!(atlas.sample_authoritative(-20, -10).unwrap(), 777);

    // Storage exhaustion retains ALL dirty edits in memory!
    backend.set_write_failure(Some(AtlasError::StorageFull));
    assert_eq!(atlas.flush_dirty_deltas(), Err(AtlasError::StorageFull));
    assert_eq!(atlas.status(), AtlasStatus::StorageExhaustedDirtyRetained);
    assert_eq!(atlas.sample_authoritative(-20, -10).unwrap(), 777);
    backend.set_write_failure(None);
    assert_eq!(atlas.flush_dirty_deltas().unwrap(), 1);

    // Simulate worker loss -> seamless serial fallback serves requests cleanly.
    atlas.force_worker_fallback();
    assert_eq!(atlas.status(), AtlasStatus::SerialFallback);
    atlas.request_region(k, AtlasRequestPriority::CriticalVisible).unwrap();
    atlas.poll(4);
    assert!(atlas.is_resident(k));
    assert_eq!(atlas.sample_authoritative(-20, -10).unwrap(), 777);

    // Truncated read triggers corruption check & previous checkpoint recovery (999),
    // and once current record is intact again returns 777.
    backend.arm_truncated_read(true);
    let mut fresh = AtlasStreamer::new(7, 1, 1, 4096, 16, backend.clone());
    fresh.request_region(k, AtlasRequestPriority::CriticalVisible).unwrap();
    fresh.poll(4);
    assert!(fresh.is_resident(k));
    assert_eq!(fresh.sample_authoritative(-20, -10).unwrap(), 999);
    backend.arm_truncated_read(false);
    let mut fresh2 = AtlasStreamer::new(7, 1, 1, 4096, 16, backend.clone());
    fresh2.request_region(k, AtlasRequestPriority::CriticalVisible).unwrap();
    fresh2.poll(4);
    assert_eq!(fresh2.sample_authoritative(-20, -10).unwrap(), 777);
}
