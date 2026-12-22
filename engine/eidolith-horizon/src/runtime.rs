//! Complete opt-in Horizon streaming runtime orchestrating:
//! - Bounded resident chunk cache (`32 x 32` tiles) with LRU / Segmented LRU
//! - Bounded decoded edit-page cache (`256 x 256` tiles) with dirty spill before eviction
//! - Multi-worker background preparation with session-generation receipts
//! - Velocity-driven bounded leading-edge prefetch vs symmetric halo
//! - Explicit byte/count memory contract and runtime budget shrink
//! - Transactional multi-region checkpoints with explicit accepted/visible/durable revisions
//! - Immutable viewport snapshots with bounded leases
//! - Read-only diff of the last two complete checkpoints

use crate::budget::{BudgetCategory, BudgetLedger, MemoryAccounting, MemoryBudget};
use crate::cache::{BoundedCache, EvictionPolicy};
use crate::codec::{EditPage, TilePayload};
use crate::coords::{
    tile_to_chunk_local, tile_to_region_local, validate_viewport, world_contains, RegionCoord,
    TileCoord,
};
use crate::error::{HorizonError, Result};
use crate::migrate::base_matter;
use crate::storage::{
    CheckpointReceipt, CommitOutcome, FsBackend, GcReport, PagedStore, StorageBackend,
};
use crate::workers::{DemandClass, JobReceipt, WorkerLedger, WorkerPool};
use eidolith::chunk::{Chunk, Viewport};
use eidolith::genesis::{Cell, Matter, AREA};
use eidolith::worldforge::{Profile, WorldKey};
use std::collections::{BTreeMap, BTreeSet};
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;

static NEXT_SESSION_GEN: AtomicU64 = AtomicU64::new(1);

/// Prefetch strategy selectable for A/B workload comparisons.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum PrefetchStrategy {
    SymmetricHalo,
    LeadingEdgeVelocity,
}

/// Configuration for creating or opening a `HorizonRuntime`.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct RuntimeConfig {
    pub budget: MemoryBudget,
    /// `0` = deterministic inline mode; `1, 2, 4, ...` = worker threads.
    pub worker_count: usize,
    pub max_queue: usize,
    pub max_completed: usize,
    pub prefetch_rings: u8,
    pub eviction_policy: EvictionPolicy,
    pub prefetch_strategy: PrefetchStrategy,
    pub max_history_revisions: usize,
}

impl Default for RuntimeConfig {
    fn default() -> Self {
        Self {
            budget: MemoryBudget::mobile_32m(),
            worker_count: 2,
            max_queue: 64,
            max_completed: 64,
            prefetch_rings: 1,
            eviction_policy: EvictionPolicy::Lru,
            prefetch_strategy: PrefetchStrategy::LeadingEdgeVelocity,
            max_history_revisions: 2,
        }
    }
}

/// One cell edit inside an atomic multi-region edit batch.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct EditCommand {
    pub x: i32,
    pub y: i32,
    pub matter: Matter,
    pub payload: Option<TilePayload>,
}

/// Changed-area summary returned after accepting an edit batch.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct EditBatchReceipt {
    pub accepted_revision: u64,
    pub cells_changed: usize,
    pub regions_touched: Vec<RegionCoord>,
    pub chunks_updated: Vec<Chunk>,
    pub dirty_region_count: usize,
}

/// Immutable viewport snapshot returned to hosts/renderers.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct ViewportView {
    pub world: WorldKey,
    pub profile: Profile,
    pub session_gen: u64,
    pub request_epoch: u64,
    pub visible_revision: u64,
    pub durable_revision: u64,
    pub viewport: Viewport,
    pub width: u32,
    pub height: u32,
    /// Row-major packed cells: `[material, moisture, light, geology]` per tile.
    /// `material = 255` marks an unavailable/unloaded tile (never invented air/stone!).
    pub cells: Vec<u8>,
    pub available_tiles: usize,
    pub total_tiles: usize,
}

/// Bounded lease handle pinning a viewport's chunks until explicitly released.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
pub struct ViewLease {
    id: u64,
}

/// Residency classification emitted for UI overlays and telemetry.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum ChunkState {
    Unloaded,
    Queued,
    Loaded,
    Dirty,
    Blocked,
}

/// Observable runtime statistics snapshot.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct RuntimeStats {
    pub session_gen: u64,
    pub epoch: u64,
    pub accepted_revision: u64,
    pub visible_revision: u64,
    pub durable_revision: u64,
    pub resident_chunks: usize,
    pub cached_edit_pages: usize,
    pub dirty_edit_pages: usize,
    pub active_leases: usize,
    pub queue_depth: usize,
    pub running_workers: u64,
    pub total_durable_edits: u64,
    pub files_opened: u64,
    pub bytes_written: u64,
    pub bytes_read: u64,
    pub chunk_hits: u64,
    pub chunk_misses: u64,
    pub chunk_evictions: u64,
    pub page_hits: u64,
    pub page_misses: u64,
    pub page_evictions: u64,
    pub memory: MemoryAccounting,
    pub workers: WorkerLedger,
}

/// Diff result between the last two complete checkpoints.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct CheckpointDiff {
    pub from_revision: u64,
    pub to_revision: u64,
    pub changed_regions: Vec<RegionCoord>,
    pub changed_tiles: Vec<(TileCoord, Option<Matter>, Option<Matter>)>,
}

/// Core opt-in long-horizon streaming runtime.
///
/// Thread affinity: all methods on `&mut self` / `&self` are called from the
/// host owner thread. Background worker threads never touch live views or store
/// state directly.
pub struct HorizonRuntime {
    world: WorldKey,
    profile: Profile,
    session_gen: u64,
    epoch: u64,
    next_issue: u64,
    config: RuntimeConfig,
    ledger: BudgetLedger,
    store: Option<PagedStore>,
    workers: WorkerPool,
    chunks: BoundedCache<(i32, i32), Box<[Cell; AREA]>>,
    edit_pages: BoundedCache<RegionCoord, EditPage>,
    /// Regions dirtied since last durable checkpoint (spill automatically when cache full).
    dirty_regions: BTreeSet<RegionCoord>,
    accepted_revision: u64,
    visible_revision: u64,
    last_view: Option<Viewport>,
    last_center: Option<(f64, f64)>,
    velocity: (f64, f64),
    leases: BTreeMap<u64, Vec<(i32, i32)>>,
    next_lease_id: u64,
    pending_checkpoint: bool,
    suspended: bool,
    closed: bool,
    /// Optional explicit marker of uncommitted edit count tracked without scanning pages.
    last_receipt: Option<CheckpointReceipt>,
}

impl HorizonRuntime {
    /// Open or create a persistent world runtime using the default filesystem backend.
    pub fn open_or_create(
        root: impl AsRef<Path>,
        world: WorldKey,
        profile: Profile,
        config: RuntimeConfig,
    ) -> Result<Self> {
        Self::open_with_backend(root, world, profile, config, Arc::new(FsBackend::new()), false)
    }

    /// Open or create with a caller-supplied `StorageBackend` (e.g., fault injection).
    pub fn open_with_backend(
        root: impl AsRef<Path>,
        world: WorldKey,
        profile: Profile,
        config: RuntimeConfig,
        backend: Arc<dyn StorageBackend>,
        recover_stale_lock: bool,
    ) -> Result<Self> {
        let ledger = BudgetLedger::new(config.budget)?;
        let mut store = if recover_stale_lock {
            PagedStore::open_recover_lock(root, world, profile, backend)?
        } else {
            PagedStore::open(root, world, profile, backend)?
        };
        store.set_max_history(config.max_history_revisions);
        let durable_rev = store.durable_revision();
        let workers = WorkerPool::new(config.worker_count, config.max_queue, config.max_completed)?;
        let session_gen = NEXT_SESSION_GEN.fetch_add(1, Ordering::Relaxed);
        let chunks = BoundedCache::new(config.budget.max_resident_chunks, config.eviction_policy);
        let edit_pages = BoundedCache::new(config.budget.max_edit_pages, config.eviction_policy);

        Ok(Self {
            world,
            profile,
            session_gen,
            epoch: 0,
            next_issue: 1,
            config,
            ledger,
            store: Some(store),
            workers,
            chunks,
            edit_pages,
            dirty_regions: BTreeSet::new(),
            accepted_revision: durable_rev,
            visible_revision: durable_rev,
            last_view: None,
            last_center: None,
            velocity: (0.0, 0.0),
            leases: BTreeMap::new(),
            next_lease_id: 1,
            pending_checkpoint: false,
            suspended: false,
            closed: false,
            last_receipt: None,
        })
    }

    pub fn world(&self) -> WorldKey {
        self.world
    }

    pub fn profile(&self) -> Profile {
        self.profile
    }

    pub fn session_gen(&self) -> u64 {
        self.session_gen
    }

    pub fn durable_revision(&self) -> u64 {
        self.store.as_ref().map_or(0, |s| s.durable_revision())
    }

    pub fn accepted_revision(&self) -> u64 {
        self.accepted_revision
    }

    pub fn visible_revision(&self) -> u64 {
        self.visible_revision
    }

    pub fn world_dir(&self) -> Option<&Path> {
        self.store.as_ref().map(|s| s.world_dir())
    }

    /// Update the active camera viewport, estimate velocity, cancel stale work,
    /// and enqueue prioritized chunk loads (`Visible`, then `Prefetch`).
    pub fn retarget_view(&mut self, view: Viewport) -> Result<usize> {
        self.ensure_open()?;
        let _ = validate_viewport(self.world, view)?;

        let cx = (f64::from(view.left) + f64::from(view.right)) * 0.5;
        let cy = (f64::from(view.top) + f64::from(view.bottom)) * 0.5;
        if let Some((lx, ly)) = self.last_center {
            self.velocity = (cx - lx, cy - ly);
        }
        self.last_center = Some((cx, cy));
        self.last_view = Some(view);

        self.epoch = self.epoch.wrapping_add(1);
        self.workers.cancel_stale(self.session_gen, self.epoch);

        let min_c = Chunk::from_world(view.left, view.top);
        let max_c = Chunk::from_world(view.right, view.bottom);
        let mut dispatched = 0usize;

        // Mandatory visible chunks first.
        for cy_i in min_c.y..=max_c.y {
            for cx_i in min_c.x..=max_c.x {
                let c = Chunk { x: cx_i, y: cy_i };
                if !self.chunks.contains_key(&(cx_i, cy_i))
                    && self.dispatch_chunk(c, DemandClass::Visible)?
                {
                    dispatched += 1;
                }
            }
        }

        // Optional prefetch ring.
        dispatched += self.enqueue_prefetch(view, self.config.prefetch_rings)?;
        Ok(dispatched)
    }

    /// Explicitly request optional prefetch around `view`.
    pub fn request_prefetch(&mut self, view: Viewport, rings: u8) -> Result<usize> {
        self.ensure_open()?;
        let _ = validate_viewport(self.world, view)?;
        self.enqueue_prefetch(view, rings.min(4))
    }

    /// Request an immediate high-priority collision chunk load.
    pub fn request_collision(&mut self, chunk: Chunk) -> Result<bool> {
        self.ensure_open()?;
        if self.chunks.contains_key(&(chunk.x, chunk.y)) {
            return Ok(false);
        }
        self.dispatch_chunk(chunk, DemandClass::Collision)
    }

    fn enqueue_prefetch(&mut self, view: Viewport, rings: u8) -> Result<usize> {
        if rings == 0 || self.suspended {
            return Ok(0);
        }
        let min_c = Chunk::from_world(view.left, view.top);
        let max_c = Chunk::from_world(view.right, view.bottom);
        let (w, h) = self.world.size.dimensions();
        let w_min = Chunk::from_world(-w / 2, 0);
        let w_max = Chunk::from_world(w / 2 - 1, h - 1);
        let r = i32::from(rings);

        let (lead_x, lead_y) = match self.config.prefetch_strategy {
            PrefetchStrategy::SymmetricHalo => (0, 0),
            PrefetchStrategy::LeadingEdgeVelocity => {
                let lx = if self.velocity.0 > 4.0 {
                    1
                } else if self.velocity.0 < -4.0 {
                    -1
                } else {
                    0
                };
                let ly = if self.velocity.1 > 4.0 {
                    1
                } else if self.velocity.1 < -4.0 {
                    -1
                } else {
                    0
                };
                (lx, ly)
            }
        };

        let left = (min_c.x - r + lead_x.min(0)).max(w_min.x);
        let right = (max_c.x + r + lead_x.max(0)).min(w_max.x);
        let top = (min_c.y - r + lead_y.min(0)).max(w_min.y);
        let bottom = (max_c.y + r + lead_y.max(0)).min(w_max.y);

        let mut count = 0usize;
        for cy in top..=bottom {
            for cx in left..=right {
                if cx >= min_c.x && cx <= max_c.x && cy >= min_c.y && cy <= max_c.y {
                    continue;
                }
                let c = Chunk { x: cx, y: cy };
                if !self.chunks.contains_key(&(cx, cy)) {
                    match self.dispatch_chunk(c, DemandClass::Prefetch) {
                        Ok(true) => count += 1,
                        Ok(false) => {}
                        Err(HorizonError::Backpressure(_)) => return Ok(count),
                        Err(e) => return Err(e),
                    }
                }
            }
        }
        Ok(count)
    }

    fn dispatch_chunk(&mut self, chunk: Chunk, demand: DemandClass) -> Result<bool> {
        let receipt = JobReceipt {
            session_gen: self.session_gen,
            epoch: self.epoch,
            issue: self.next_issue,
            world: self.world,
            profile: self.profile,
            chunk,
            demand,
        };
        self.next_issue = self.next_issue.wrapping_add(1);
        self.workers.submit(receipt)
    }

    /// Poll completed worker results, validate strict session/world identity,
    /// overlay durable/active edit pages, and publish into the bounded chunk cache.
    pub fn poll_work(&mut self, max_items: usize) -> Result<usize> {
        self.ensure_open()?;
        let results = self.workers.drain_ready(max_items);
        let mut admitted = 0usize;
        for res in results {
            if res.receipt.session_gen != self.session_gen
                || res.receipt.world != self.world
                || res.receipt.profile != self.profile
            {
                self.workers.ledger.stale_rejected =
                    self.workers.ledger.stale_rejected.saturating_add(1);
                continue;
            }
            if res.cancelled || res.failed {
                continue;
            }
            let Some(mut cells) = res.cells else {
                continue;
            };
            // Ensure edit page for this chunk's region is available and overlaid.
            let region = RegionCoord::from_chunk(res.receipt.chunk);
            if let Ok(Some(page)) = self.load_or_get_edit_page(region) {
                page.apply_to_chunk(region, res.receipt.chunk, &mut cells);
            }
            let is_visible = self.last_view.is_some_and(|v| {
                let min_c = Chunk::from_world(v.left, v.top);
                let max_c = Chunk::from_world(v.right, v.bottom);
                let c = res.receipt.chunk;
                c.x >= min_c.x && c.x <= max_c.x && c.y >= min_c.y && c.y <= max_c.y
            });
            self.admit_chunk(res.receipt.chunk, cells, is_visible)?;
            self.workers.ledger.admitted = self.workers.ledger.admitted.saturating_add(1);
            admitted += 1;
        }
        self.visible_revision = self.accepted_revision;
        Ok(admitted)
    }

    /// Validate and atomically apply a batch of edits spanning one or more regions.
    /// All-or-nothing: if any coordinate or material is invalid, zero edits apply.
    pub fn submit_edit_batch(&mut self, edits: &[EditCommand]) -> Result<EditBatchReceipt> {
        self.ensure_open()?;
        if edits.is_empty() {
            return Ok(EditBatchReceipt {
                accepted_revision: self.accepted_revision,
                cells_changed: 0,
                regions_touched: Vec::new(),
                chunks_updated: Vec::new(),
                dirty_region_count: self.dirty_regions.len(),
            });
        }

        // Phase 1: validate EVERY edit before mutating any state.
        let mut baselines = Vec::with_capacity(edits.len());
        for cmd in edits {
            if !world_contains(self.world, cmd.x, cmd.y) {
                return Err(HorizonError::InvalidCoords);
            }
            if cmd.matter == Matter::Bedrock {
                return Err(HorizonError::InvalidInput("cannot place bedrock"));
            }
            if let Some(ref p) = cmd.payload {
                if p.bytes.len() > crate::codec::MAX_TILE_PAYLOAD_BYTES {
                    return Err(HorizonError::CapacityExceeded("tile payload exceeds 256 bytes"));
                }
            }
            let baseline = base_matter(self.world, self.profile, cmd.x, cmd.y)?;
            if baseline == Matter::Bedrock {
                return Err(HorizonError::InvalidInput("cannot edit bedrock"));
            }
            baselines.push(baseline);
        }

        // Phase 2: apply across regions (automatically loading/spilling pages as needed).
        let mut touched_regions = BTreeSet::new();
        let mut updated_chunks = BTreeSet::new();
        let mut cells_changed = 0usize;

        for (cmd, baseline) in edits.iter().zip(baselines) {
            let (region, ridx) = tile_to_region_local(cmd.x, cmd.y);
            self.ensure_edit_page_slot(region)?;
            let page = self.edit_pages.get_mut(&region).expect("page loaded");
            let before_bytes = page.memory_bytes();
            let mut changed = page.set_matter(ridx, cmd.matter, baseline);
            if let Some(ref payload) = cmd.payload {
                page.set_payload(ridx, Some(payload.clone()))?;
                changed = true;
            }
            let after_bytes = page.memory_bytes();
            if after_bytes > before_bytes {
                self.ledger
                    .record_add(BudgetCategory::ActiveEditPages, after_bytes - before_bytes);
            } else {
                self.ledger
                    .record_sub(BudgetCategory::ActiveEditPages, before_bytes - after_bytes);
            }
            if changed {
                cells_changed += 1;
                touched_regions.insert(region);
                self.dirty_regions.insert(region);
                let (chunk, cidx) = tile_to_chunk_local(cmd.x, cmd.y);
                if let Some(cells) = self.chunks.peek_mut(&(chunk.x, chunk.y)) {
                    cells[usize::from(cidx)].matter = cmd.matter;
                    updated_chunks.insert((chunk.x, chunk.y));
                }
            }
        }

        if cells_changed > 0 {
            self.accepted_revision = self.accepted_revision.wrapping_add(1);
            self.visible_revision = self.accepted_revision;
        }

        Ok(EditBatchReceipt {
            accepted_revision: self.accepted_revision,
            cells_changed,
            regions_touched: touched_regions.into_iter().collect(),
            chunks_updated: updated_chunks
                .into_iter()
                .map(|(x, y)| Chunk { x, y })
                .collect(),
            dirty_region_count: self.dirty_regions.len(),
        })
    }

    /// Sample a single tile's authoritative material if currently available,
    /// or return `Err(NotReady)` — never invents missing terrain.
    pub fn sample_loaded(&mut self, x: i32, y: i32) -> Result<Matter> {
        self.ensure_open()?;
        if !world_contains(self.world, x, y) {
            return Err(HorizonError::InvalidCoords);
        }
        let (chunk, cidx) = tile_to_chunk_local(x, y);
        let cells = self.chunks.get(&(chunk.x, chunk.y)).ok_or(HorizonError::NotReady)?;
        Ok(cells[usize::from(cidx)].matter)
    }

    /// Authoritatively sample a tile directly from base + paged edit overlay
    /// (loading the edit page lazily if needed). Useful for independent verification.
    pub fn sample_authoritative(&mut self, x: i32, y: i32) -> Result<Matter> {
        self.ensure_open()?;
        if !world_contains(self.world, x, y) {
            return Err(HorizonError::InvalidCoords);
        }
        let (region, ridx) = tile_to_region_local(x, y);
        if let Some(page) = self.load_or_get_edit_page(region)? {
            if let Some(m) = page.get_matter(ridx) {
                return Ok(m);
            }
        }
        base_matter(self.world, self.profile, x, y)
    }

    /// Read an optional opaque provenance payload attached to `(x, y)`.
    pub fn sample_payload(&mut self, x: i32, y: i32) -> Result<Option<TilePayload>> {
        self.ensure_open()?;
        if !world_contains(self.world, x, y) {
            return Err(HorizonError::InvalidCoords);
        }
        let (region, ridx) = tile_to_region_local(x, y);
        Ok(self
            .load_or_get_edit_page(region)?
            .and_then(|p| p.get_payload(ridx).cloned()))
    }

    /// Copy out an immutable viewport view with explicit availability markers.
    /// Unavailable tiles receive material ID `255` (never fabricated air/stone).
    pub fn acquire_view(&mut self, view: Viewport) -> Result<ViewportView> {
        self.ensure_open()?;
        let (width, height) = validate_viewport(self.world, view)?;
        let total = width
            .checked_mul(height)
            .ok_or(HorizonError::InvalidCoords)?;
        let mut cells = Vec::with_capacity(total * 4);
        let mut available = 0usize;

        for y in view.top..=view.bottom {
            for x in view.left..=view.right {
                let (chunk, cidx) = tile_to_chunk_local(x, y);
                if let Some(block) = self.chunks.get(&(chunk.x, chunk.y)) {
                    let cell = block[usize::from(cidx)];
                    let mat = match cell.matter {
                        Matter::Air => 0u8,
                        Matter::Water => 1,
                        Matter::Lava => 2,
                        Matter::Soil => 3,
                        Matter::Stone => 4,
                        Matter::Ice => 5,
                        Matter::Reef => 6,
                        Matter::Sand => 7,
                        Matter::Aetherstone => 8,
                        Matter::Obsidian => 9,
                        Matter::Bedrock => 10,
                    };
                    let light = if cell.matter == Matter::Lava { 255 } else { 200 };
                    cells.extend_from_slice(&[mat, 128, light, 128]);
                    available += 1;
                } else {
                    cells.extend_from_slice(&[255, 0, 0, 0]);
                }
            }
        }

        Ok(ViewportView {
            world: self.world,
            profile: self.profile,
            session_gen: self.session_gen,
            request_epoch: self.epoch,
            visible_revision: self.visible_revision,
            durable_revision: self.durable_revision(),
            viewport: view,
            width: width as u32,
            height: height as u32,
            cells,
            available_tiles: available,
            total_tiles: total,
        })
    }

    /// Pin all currently resident chunks intersecting `view` so eviction cannot
    /// drop them while a renderer or collision query holds the lease.
    pub fn acquire_lease(&mut self, view: Viewport) -> Result<ViewLease> {
        self.ensure_open()?;
        let _ = validate_viewport(self.world, view)?;
        if self.leases.len() >= self.config.budget.max_leases {
            return Err(HorizonError::Backpressure("maximum concurrent leases reached"));
        }
        let min_c = Chunk::from_world(view.left, view.top);
        let max_c = Chunk::from_world(view.right, view.bottom);
        let mut pinned = Vec::new();
        for cy in min_c.y..=max_c.y {
            for cx in min_c.x..=max_c.x {
                let _c = Chunk { x: cx, y: cy };
                if self.chunks.pin(&(cx, cy)) {
                    pinned.push((cx, cy));
                }
            }
        }
        let id = self.next_lease_id;
        self.next_lease_id = self.next_lease_id.wrapping_add(1);
        self.leases.insert(id, pinned);
        Ok(ViewLease { id })
    }

    /// Release a previously acquired viewport lease.
    pub fn release_lease(&mut self, lease: ViewLease) -> bool {
        let Some(pinned) = self.leases.remove(&lease.id) else {
            return false;
        };
        for c in pinned {
            self.chunks.unpin(&c);
        }
        true
    }

    /// Request a coherent multi-region checkpoint of all currently dirty pages.
    pub fn request_checkpoint(&mut self) -> Result<CommitOutcome> {
        self.ensure_open()?;
        self.pending_checkpoint = true;
        let outcome = self.flush_dirty_regions();
        self.pending_checkpoint = false;
        if let Ok(CommitOutcome::Confirmed(ref receipt)) = outcome {
            self.last_receipt = Some(receipt.clone());
        }
        outcome
    }

    pub fn poll_checkpoint(&self) -> Option<&CheckpointReceipt> {
        self.last_receipt.as_ref()
    }

    /// Run incremental garbage collection on obsolete page blobs and roots.
    pub fn collect_garbage(&self, max_deletes: usize) -> Result<GcReport> {
        self.ensure_open()?;
        self.store
            .as_ref()
            .ok_or(HorizonError::Closed)?
            .collect_garbage(max_deletes)
    }

    /// Dynamically adjust runtime memory budget and trim excess unpinned entries.
    pub fn set_budget(&mut self, budget: MemoryBudget) -> Result<()> {
        self.ensure_open()?;
        self.ledger.set_budget(budget)?;
        self.config.budget = budget;
        self.chunks.set_capacity(budget.max_resident_chunks);
        self.edit_pages.set_capacity(budget.max_edit_pages);
        self.trim_memory()?;
        Ok(())
    }

    /// Reclaim unpinned resident chunks and clean edit pages to meet current budget.
    /// Never drops dirty edits or evicts pinned lease holders.
    pub fn trim_memory(&mut self) -> Result<usize> {
        self.ensure_open()?;
        let mut evicted = 0usize;
        while self.chunks.len() > self.config.budget.max_resident_chunks {
            if let Some((_, _)) = self.chunks.evict_one(|_, _| true) {
                self.ledger
                    .record_sub(BudgetCategory::ResidentTerrain, std::mem::size_of::<[Cell; AREA]>());
                evicted += 1;
            } else {
                break;
            }
        }
        while self.edit_pages.len() > self.config.budget.max_edit_pages {
            if let Some((_region, page)) = self.edit_pages.evict_one(|r, _| !self.dirty_regions.contains(&r)) {
                self.ledger
                    .record_sub(BudgetCategory::ActiveEditPages, page.memory_bytes());
                evicted += 1;
            } else {
                // Need to spill dirty pages to disk before evicting further!
                if !self.dirty_regions.is_empty() {
                    let _ = self.flush_dirty_regions()?;
                } else {
                    break;
                }
            }
        }
        Ok(evicted)
    }

    /// Suspend speculative prefetching (useful for backgrounded mobile apps).
    pub fn suspend(&mut self) {
        self.suspended = true;
        self.workers.cancel_stale(self.session_gen, self.epoch.wrapping_add(1));
    }

    /// Resume normal streaming.
    pub fn resume(&mut self) {
        self.suspended = false;
    }

    /// Inspect residency state of one chunk for overlays.
    pub fn chunk_state(&self, chunk: Chunk) -> ChunkState {
        if self.chunks.contains_key(&(chunk.x, chunk.y)) {
            let region = RegionCoord::from_chunk(chunk);
            if self.dirty_regions.contains(&region) {
                ChunkState::Dirty
            } else {
                ChunkState::Loaded
            }
        } else {
            ChunkState::Unloaded
        }
    }

    /// Compare the last two committed durable checkpoints inside `view` (read-only).
    pub fn diff_last_two_checkpoints(&self, view: Viewport) -> Result<Option<CheckpointDiff>> {
        self.ensure_open()?;
        let store = self.store.as_ref().ok_or(HorizonError::Closed)?;
        let Some((from_rev, to_rev, changed_regions)) = store.diff_last_two_checkpoints()? else {
            return Ok(None);
        };
        let mut changed_tiles = Vec::new();
        for &region in &changed_regions {
            let bounds = region.tile_bounds()?;
            if bounds.right < view.left
                || bounds.left > view.right
                || bounds.bottom < view.top
                || bounds.top > view.bottom
            {
                continue;
            }
            let old_page = store.load_page_at_revision(from_rev, region)?;
            let new_page = store.load_page_at_revision(to_rev, region)?;
            let mut coords = BTreeSet::new();
            if let Some(ref p) = old_page {
                coords.extend(p.iter_edits().map(|(k, _)| k));
            }
            if let Some(ref p) = new_page {
                coords.extend(p.iter_edits().map(|(k, _)| k));
            }
            for idx in coords {
                let tile = crate::coords::region_local_to_tile(region, idx)?;
                if tile.x < view.left
                    || tile.x > view.right
                    || tile.y < view.top
                    || tile.y > view.bottom
                {
                    continue;
                }
                let old_m = old_page.as_ref().and_then(|p| p.get_matter(idx));
                let new_m = new_page.as_ref().and_then(|p| p.get_matter(idx));
                if old_m != new_m {
                    changed_tiles.push((tile, old_m, new_m));
                }
            }
        }
        Ok(Some(CheckpointDiff {
            from_revision: from_rev,
            to_revision: to_rev,
            changed_regions,
            changed_tiles,
        }))
    }

    /// Snapshot current telemetry and memory accounting.
    pub fn stats(&self) -> RuntimeStats {
        let store = self.store.as_ref();
        let (files_opened, bytes_written, bytes_read) = store
            .map(|s| {
                let b = s.backend();
                (b.files_opened(), b.bytes_written(), b.bytes_read())
            })
            .unwrap_or((0, 0, 0));
        RuntimeStats {
            session_gen: self.session_gen,
            epoch: self.epoch,
            accepted_revision: self.accepted_revision,
            visible_revision: self.visible_revision,
            durable_revision: self.durable_revision(),
            resident_chunks: self.chunks.len(),
            cached_edit_pages: self.edit_pages.len(),
            dirty_edit_pages: self.dirty_regions.len(),
            active_leases: self.leases.len(),
            queue_depth: self.workers.queue_depth(),
            running_workers: self.workers.running_count(),
            total_durable_edits: store.map_or(0, |s| s.manifest().total_distinct_edits),
            files_opened,
            bytes_written,
            bytes_read,
            chunk_hits: self.chunks.hits(),
            chunk_misses: self.chunks.misses(),
            chunk_evictions: self.chunks.evictions(),
            page_hits: self.edit_pages.hits(),
            page_misses: self.edit_pages.misses(),
            page_evictions: self.edit_pages.evictions(),
            memory: self.ledger.snapshot(),
            workers: self.workers.ledger,
        }
    }

    /// Flush all pending dirty edits durably, shut down workers, release lock, and close.
    /// Returns `ActiveLeases(n)` if foreign leases remain held.
    pub fn close_durable(&mut self) -> Result<Option<CheckpointReceipt>> {
        if self.closed {
            return Ok(None);
        }
        if !self.leases.is_empty() {
            return Err(HorizonError::ActiveLeases(self.leases.len()));
        }
        self.workers.shutdown();
        let receipt = if !self.dirty_regions.is_empty() {
            match self.flush_dirty_regions()? {
                CommitOutcome::Confirmed(r) => Some(r),
                CommitOutcome::AmbiguousReconcileNeeded { revision, detail } => {
                    return Err(HorizonError::AmbiguousCommit { rev: revision, detail });
                }
            }
        } else {
            None
        };
        if let Some(mut store) = self.store.take() {
            store.release_lock();
        }
        self.chunks.clear();
        self.edit_pages.clear();
        self.closed = true;
        Ok(receipt)
    }

    /// Explicitly discard any uncommitted edits, shut down workers, release lock, and close.
    pub fn close_discard(&mut self) -> Result<()> {
        if self.closed {
            return Ok(());
        }
        self.workers.shutdown();
        self.dirty_regions.clear();
        if let Some(mut store) = self.store.take() {
            store.release_lock();
        }
        self.chunks.clear();
        self.edit_pages.clear();
        self.leases.clear();
        self.closed = true;
        Ok(())
    }

    fn ensure_open(&self) -> Result<()> {
        if self.closed {
            Err(HorizonError::Closed)
        } else {
            Ok(())
        }
    }

    fn admit_chunk(&mut self, chunk: Chunk, cells: Box<[Cell; AREA]>, protect_visible: bool) -> Result<()> {
        let cell_bytes = std::mem::size_of::<[Cell; AREA]>();
        let last_view = self.last_view;
        while self.chunks.len() >= self.config.budget.max_resident_chunks {
            let evicted = if !protect_visible {
                self.chunks.evict_one(|(cx, cy), _| {
                    !last_view.is_some_and(|v| {
                        let min_c = Chunk::from_world(v.left, v.top);
                        let max_c = Chunk::from_world(v.right, v.bottom);
                        cx >= min_c.x && cx <= max_c.x && cy >= min_c.y && cy <= max_c.y
                    })
                })
            } else {
                self.chunks.evict_one(|(cx, cy), _| {
                    !last_view.is_some_and(|v| {
                        let min_c = Chunk::from_world(v.left, v.top);
                        let max_c = Chunk::from_world(v.right, v.bottom);
                        cx >= min_c.x && cx <= max_c.x && cy >= min_c.y && cy <= max_c.y
                    })
                }).or_else(|| self.chunks.evict_one(|_, _| true))
            };
            if evicted.is_some() {
                self.ledger.record_sub(BudgetCategory::ResidentTerrain, cell_bytes);
            } else if !protect_visible {
                // Speculative prefetch never evicts visible chunks — discard harmlessly.
                self.workers.ledger.discarded = self.workers.ledger.discarded.saturating_add(1);
                return Ok(());
            } else {
                return Err(HorizonError::Backpressure(
                    "all resident chunks are pinned by active leases",
                ));
            }
        }
        if self.chunks.insert((chunk.x, chunk.y), cells).is_none() {
            self.ledger.record_add(BudgetCategory::ResidentTerrain, cell_bytes);
        }
        Ok(())
    }

    fn load_or_get_edit_page(&mut self, region: RegionCoord) -> Result<Option<&EditPage>> {
        if self.edit_pages.contains_key(&region) {
            return Ok(self.edit_pages.get(&region));
        }
        let store = self.store.as_ref().ok_or(HorizonError::Closed)?;
        let Some(page) = store.load_page(region)? else {
            return Ok(None);
        };
        let bytes = page.memory_bytes();
        self.evict_edit_page_if_full()?;
        self.edit_pages.insert(region, page);
        self.ledger.record_add(BudgetCategory::ActiveEditPages, bytes);
        Ok(self.edit_pages.peek(&region))
    }

    fn ensure_edit_page_slot(&mut self, region: RegionCoord) -> Result<()> {
        if self.edit_pages.contains_key(&region) {
            return Ok(());
        }
        let loaded = self
            .store
            .as_ref()
            .ok_or(HorizonError::Closed)?
            .load_page(region)?
            .unwrap_or_default();
        let bytes = loaded.memory_bytes();
        self.evict_edit_page_if_full()?;
        self.edit_pages.insert(region, loaded);
        self.ledger.record_add(BudgetCategory::ActiveEditPages, bytes);
        Ok(())
    }

    fn evict_edit_page_if_full(&mut self) -> Result<()> {
        while self.edit_pages.len() >= self.config.budget.max_edit_pages {
            if let Some((_, evicted)) =
                self.edit_pages.evict_one(|r, _| !self.dirty_regions.contains(&r))
            {
                self.ledger
                    .record_sub(BudgetCategory::ActiveEditPages, evicted.memory_bytes());
                continue;
            }
            // All resident edit pages are dirty — checkpoint them durably before evicting!
            if !self.dirty_regions.is_empty() {
                match self.flush_dirty_regions()? {
                    CommitOutcome::Confirmed(_) => {}
                    CommitOutcome::AmbiguousReconcileNeeded { revision, detail } => {
                        return Err(HorizonError::AmbiguousCommit { rev: revision, detail });
                    }
                }
            } else {
                break;
            }
        }
        Ok(())
    }

    fn flush_dirty_regions(&mut self) -> Result<CommitOutcome> {
        let store = self.store.as_mut().ok_or(HorizonError::Closed)?;
        if self.dirty_regions.is_empty() {
            return Ok(CommitOutcome::Confirmed(CheckpointReceipt {
                revision: store.durable_revision(),
                pages_written: 0,
                bytes_written: 0,
                total_pages: store.manifest().pages.len(),
                total_distinct_edits: store.manifest().total_distinct_edits,
            }));
        }
        let dirty_list: Vec<RegionCoord> = self.dirty_regions.iter().copied().collect();
        let refs: Vec<(RegionCoord, &EditPage)> = dirty_list
            .iter()
            .filter_map(|c| self.edit_pages.peek(c).map(|p| (*c, p)))
            .collect();
        let outcome = store.commit_checkpoint(&refs)?;
        if matches!(outcome, CommitOutcome::Confirmed(_)) {
            for c in dirty_list {
                if let Some(p) = self.edit_pages.peek_mut(&c) {
                    p.mark_clean();
                }
                self.dirty_regions.remove(&c);
            }
        }
        Ok(outcome)
    }
}

impl Drop for HorizonRuntime {
    fn drop(&mut self) {
        if !self.closed {
            self.workers.shutdown();
            if let Some(mut store) = self.store.take() {
                store.release_lock();
            }
            self.closed = true;
        }
    }
}
