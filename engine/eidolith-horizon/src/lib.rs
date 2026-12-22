//! EIDOLITH Horizon — opt-in long-horizon streaming runtime, bounded paged edit
//! overlay, and transactional multi-region persistence.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`) with zero external crate
//! dependencies. Leaves `eidolith` defaults, `WorldSession`, `WorldForgeV1`,
//! and existing game integrations completely untouched.

#![forbid(unsafe_code)]

pub mod budget;
pub use eidolith_horizon_stream as cache;
pub mod codec;
pub mod coords;
pub mod error;
pub mod migrate;
pub mod runtime;
pub mod storage;
pub mod workers;

pub use budget::{
    read_process_rss_bytes, BudgetCategory, BudgetLedger, BudgetPermit, MemoryAccounting,
    MemoryBudget,
};
pub use cache::{BoundedCache, EvictionPolicy};
pub use codec::{
    crc32_ieee, matter_from_wire, matter_to_wire, EditPage, TilePayload, MAX_PAGE_BLOB_BYTES,
    MAX_REGION_PAYLOAD_BYTES, MAX_TILE_PAYLOAD_BYTES, PAGE_FORMAT_VERSION, PAGE_HEADER_LEN,
};
pub use coords::{
    chunk_local_to_tile, region_local_to_tile, regions_in_viewport, tile_to_chunk_local,
    tile_to_region_local, validate_viewport, world_contains, RegionCoord, TileCoord,
    CHUNKS_PER_REGION, REGION_AREA, REGION_SIDE,
};
pub use error::{HorizonError, Result};
pub use migrate::{
    export_ewfg_snapshot, export_streamed_archive, import_ewfg_snapshot, import_streamed_archive,
    ExportReport, ImportReport, InspectionIssue, InspectionReport, RecoveryInspector,
};
pub use runtime::{
    CheckpointDiff, ChunkState, EditBatchReceipt, EditCommand, HorizonRuntime, PrefetchStrategy,
    RuntimeConfig, RuntimeStats, ViewLease, ViewportView,
};
pub use storage::{
    store_disk_bytes, CheckpointReceipt, CommitOutcome, FaultInjectingBackend, FaultMode,
    FaultPoint, FsBackend, GcReport, PageRef, PagedStore, RootManifest, StorageBackend,
    STORE_FORMAT_VERSION,
};
pub use workers::{DemandClass, JobReceipt, PreparedResult, WorkerLedger, WorkerPool};
