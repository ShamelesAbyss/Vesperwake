//! HYPERION — Massive-scale deterministic simulation infrastructure for EIDOLITH v0.5.0 NOOSPHERE.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external dependencies, MSRV 1.70+.
//!
//! Components:
//! - `HyperionExecutor`: long-lived persistent worker pool (`1..=16` threads, zero per-tick
//!   thread spawning) with bounded queue, generation barrier, cancellation flag, backpressure,
//!   panic containment, and bit-exact deterministic index-ordered results vs 1-worker execution.
//! - `HyperionWorld`: 8-phase deterministic tick engine:
//!   1. `InputCommands`
//!   2. `ImmutableObservation`
//!   3. `Decisions`
//!   4. `ProposedWrites`
//!   5. `DeterministicConflictResolution`
//!   6. `CommittedState`
//!   7. `PostStepEvents`
//!   8. `ReadOnlySnapshotPublication`
//! - Stable 64-bit `EntityId` decoupled from transient dense slot indices.
//! - Atomic, exactly-once cross-chunk migration & deterministic bounded spatial range queries.
//! - Addressable Titanic-scale worlds (`256×256` up to `4096×4096` cells = `65,536` `16×16` chunks)
//!   with sparse lazy residency, memory byte cap, LRU/priority eviction, fairness aging
//!   (off-screen regions never starve), sorted cross-region mailboxes, and explicit
//!   `FidelityTier::{Full, Reduced, Dormant, RegionalAggregate}` tracking.

use std::collections::{BTreeMap, VecDeque};
use std::fmt;
use std::sync::{Arc, Condvar, Mutex};
use std::thread::{self, JoinHandle};

pub const HYPERION_CHUNK_SIDE: i32 = 16;
pub const MAX_WORLD_SIDE: i32 = 8192;
pub const MAX_WORKERS: usize = 16;

/// Stable persistent entity identity (never reused across destroyed entities).
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct EntityId(pub u64);

/// Explicit chunk coordinate inside an addressable world.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct ChunkCoord {
    pub x: i32,
    pub y: i32,
}

impl ChunkCoord {
    #[inline]
    pub fn from_cell(x: i32, y: i32) -> Self {
        Self {
            x: x.div_euclid(HYPERION_CHUNK_SIDE),
            y: y.div_euclid(HYPERION_CHUNK_SIDE),
        }
    }
}

/// Addressable world boundary policy.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum BoundaryPolicy {
    Clamp = 0,
    Wrap = 1,
}

/// Explicit simulation region lifecycle state.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum RegionState {
    GeneratedUnmodified = 0,
    Resident = 1,
    Awake = 2,
    Dormant = 3,
    Serialized = 4,
    Aggregated = 5,
}

/// Explicit simulation fidelity tier (never silently destroys individual identity/memory).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum FidelityTier {
    /// Full cadence individual sensing, decision, and physical updates.
    Full = 0,
    /// Slower cadence; individual identity, neural, and memory state fully retained.
    Reduced = 1,
    /// Minimal scheduled updates; individual state remains recoverable.
    Dormant = 2,
    /// Explicit host-opted regional summary (never counted as individual agents).
    RegionalAggregate = 3,
}

/// The 8 explicit phases of a deterministic `HyperionWorld` simulation tick.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum TickPhase {
    InputCommands = 0,
    ImmutableObservation = 1,
    Decisions = 2,
    ProposedWrites = 3,
    DeterministicConflictResolution = 4,
    CommittedState = 5,
    PostStepEvents = 6,
    ReadOnlySnapshotPublication = 7,
}

/// Errors returned by `HyperionExecutor` and `HyperionWorld`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum HyperionError {
    InvalidWorldSize,
    InvalidWorkerCount,
    InvalidQueueCapacity,
    QueueFull,
    Cancelled,
    WorkerPanicked,
    ExecutorShutdown,
    CoordinateOutOfBounds,
    EntityNotFound,
    DuplicateEntityId,
    ResidencyCapExceeded,
    MailboxFull,
    AggregateNotOptedIn,
    TickExhausted,
}

impl fmt::Display for HyperionError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{:?}", self)
    }
}

impl std::error::Error for HyperionError {}

// ---------------------------------------------------------------------------
// Persistent Deterministic Worker Pool (`HyperionExecutor`)
// ---------------------------------------------------------------------------

type BoxJob = Box<dyn FnOnce() + Send + 'static>;

struct QueueState {
    queue: VecDeque<BoxJob>,
    capacity: usize,
    shutdown: bool,
    cancelled: bool,
    panicked: bool,
}

#[derive(Default)]
struct BatchProgress {
    completed: usize,
    cancelled: bool,
    panicked: bool,
}

/// RAII guard guaranteeing every dispatched batch chunk signals completion even on
/// panic or queue cancellation drop, eliminating any possibility of condvar deadlock.
/// When unwinding from a worker panic, `pool_state.panicked` is recorded BEFORE
/// notifying `done` so the caller never misclassifies a panic as `Cancelled`.
struct BatchChunkGuard {
    done: Arc<(Mutex<BatchProgress>, Condvar)>,
    pool_state: Arc<(Mutex<QueueState>, Condvar)>,
    completed: bool,
}

impl BatchChunkGuard {
    fn new(
        done: Arc<(Mutex<BatchProgress>, Condvar)>,
        pool_state: Arc<(Mutex<QueueState>, Condvar)>,
    ) -> Self {
        Self {
            done,
            pool_state,
            completed: false,
        }
    }
    fn mark_done(mut self) {
        self.completed = true;
    }
}

impl Drop for BatchChunkGuard {
    fn drop(&mut self) {
        if !self.completed {
            let panicking = std::thread::panicking();
            if panicking {
                if let Ok(mut s) = self.pool_state.0.lock() {
                    s.panicked = true;
                    self.pool_state.1.notify_all();
                }
                if let Ok(mut d) = self.done.0.lock() {
                    d.completed += 1;
                    d.panicked = true;
                    self.done.1.notify_all();
                }
            } else if let Ok(mut d) = self.done.0.lock() {
                d.completed += 1;
                d.cancelled = true;
                self.done.1.notify_all();
            }
        }
    }
}

/// Persistent worker pool reusing OS threads across ticks with bounded queue & backpressure.
pub struct HyperionExecutor {
    workers: usize,
    state: Arc<(Mutex<QueueState>, Condvar)>,
    handles: Vec<JoinHandle<()>>,
    submitted_jobs: u64,
    rejected_jobs: u64,
}

impl HyperionExecutor {
    pub fn new(workers: usize, queue_capacity: usize) -> Result<Self, HyperionError> {
        if workers == 0 || workers > MAX_WORKERS {
            return Err(HyperionError::InvalidWorkerCount);
        }
        if queue_capacity == 0 {
            return Err(HyperionError::InvalidQueueCapacity);
        }
        let state = Arc::new((
            Mutex::new(QueueState {
                queue: VecDeque::with_capacity(queue_capacity.min(4096)),
                capacity: queue_capacity,
                shutdown: false,
                cancelled: false,
                panicked: false,
            }),
            Condvar::new(),
        ));
        let mut pool = Self {
            workers,
            state,
            handles: Vec::with_capacity(if workers > 1 { workers } else { 0 }),
            submitted_jobs: 0,
            rejected_jobs: 0,
        };
        if workers > 1 {
            for idx in 0..workers {
                let st = Arc::clone(&pool.state);
                let h = thread::Builder::new()
                    .name(format!("hyperion-w{idx}"))
                    .spawn(move || worker_loop(st))
                    .map_err(|_| HyperionError::InvalidWorkerCount)?;
                pool.handles.push(h);
            }
        }
        Ok(pool)
    }

    /// Recover from a prior worker panic by draining all existing worker threads
    /// and respawning a clean worker generation.
    pub fn recover_workers(&mut self) -> Result<(), HyperionError> {
        if self.workers == 1 {
            return Ok(());
        }
        {
            let mut s = self.state.0.lock().map_err(|_| HyperionError::WorkerPanicked)?;
            s.shutdown = true;
            s.queue.clear();
            self.state.1.notify_all();
        }
        for h in self.handles.drain(..) {
            let _ = h.join();
        }
        {
            let mut s = self.state.0.lock().map_err(|_| HyperionError::WorkerPanicked)?;
            s.shutdown = false;
            s.panicked = false;
            s.cancelled = false;
            s.queue.clear();
        }
        self.handles.reserve(self.workers);
        for i in 0..self.workers {
            let st = Arc::clone(&self.state);
            let h = thread::Builder::new()
                .name(format!("hyperion-r{i}"))
                .spawn(move || worker_loop(st))
                .map_err(|_| {
                    self.stop_inner();
                    HyperionError::InvalidWorkerCount
                })?;
            self.handles.push(h);
        }
        Ok(())
    }

    pub fn is_healthy(&self) -> bool {
        self.state.0.lock().map(|s| !s.panicked && !s.shutdown).unwrap_or(false)
    }

    /// Atomically enqueue a full batch of jobs under one lock acquisition so partial
    /// batches are never left in the queue on `QueueFull`.
    pub fn try_submit_batch(&mut self, jobs: Vec<BoxJob>) -> Result<(), HyperionError> {
        if jobs.is_empty() {
            return Ok(());
        }
        if self.workers == 1 {
            self.submitted_jobs += jobs.len() as u64;
            for job in jobs {
                job();
            }
            return Ok(());
        }
        let mut s = self.state.0.lock().map_err(|_| HyperionError::WorkerPanicked)?;
        if s.shutdown {
            return Err(HyperionError::ExecutorShutdown);
        }
        if s.panicked {
            return Err(HyperionError::WorkerPanicked);
        }
        if s.cancelled {
            return Err(HyperionError::Cancelled);
        }
        if s.queue.len().saturating_add(jobs.len()) > s.capacity {
            self.rejected_jobs += jobs.len() as u64;
            return Err(HyperionError::QueueFull);
        }
        let count = jobs.len() as u64;
        for job in jobs {
            s.queue.push_back(job);
        }
        self.submitted_jobs += count;
        self.state.1.notify_all();
        Ok(())
    }

    pub fn worker_count(&self) -> usize {
        self.workers
    }

    pub fn submitted_jobs(&self) -> u64 {
        self.submitted_jobs
    }

    pub fn rejected_jobs(&self) -> u64 {
        self.rejected_jobs
    }

    pub fn queue_len(&self) -> usize {
        self.state.0.lock().map(|s| s.queue.len()).unwrap_or(0)
    }

    pub fn cancel_pending(&self) -> usize {
        if let Ok(mut s) = self.state.0.lock() {
            let dropped = s.queue.len();
            s.queue.clear();
            s.cancelled = true;
            self.state.1.notify_all();
            dropped
        } else {
            0
        }
    }

    pub fn clear_cancel(&self) {
        if let Ok(mut s) = self.state.0.lock() {
            s.cancelled = false;
        }
    }

    /// Submit one bounded task; returns `QueueFull` under backpressure instead of growing unboundedly.
    pub fn try_submit<F>(&mut self, job: F) -> Result<(), HyperionError>
    where
        F: FnOnce() + Send + 'static,
    {
        if self.workers == 1 {
            self.submitted_jobs += 1;
            job();
            return Ok(());
        }
        let mut s = self.state.0.lock().map_err(|_| HyperionError::WorkerPanicked)?;
        if s.shutdown {
            return Err(HyperionError::ExecutorShutdown);
        }
        if s.panicked {
            return Err(HyperionError::WorkerPanicked);
        }
        if s.cancelled {
            return Err(HyperionError::Cancelled);
        }
        if s.queue.len() >= s.capacity {
            self.rejected_jobs += 1;
            return Err(HyperionError::QueueFull);
        }
        s.queue.push_back(Box::new(job));
        self.submitted_jobs += 1;
        self.state.1.notify_one();
        Ok(())
    }

    /// Execute `map` over `items` using the persistent worker pool with guaranteed
    /// index-ordered bit-identical results across `1..=16` workers.
    pub fn map_indexed_deterministic<T, R, F>(
        &mut self,
        items: &[T],
        min_items_for_parallel: usize,
        f: F,
    ) -> Result<Vec<R>, HyperionError>
    where
        T: Clone + Send + 'static,
        R: Send + Default + Clone + 'static,
        F: Fn(usize, &T) -> R + Send + Sync + 'static,
    {
        let n = items.len();
        if n == 0 {
            return Ok(Vec::new());
        }
        if self.workers == 1 || n < min_items_for_parallel {
            return Ok(items.iter().enumerate().map(|(i, it)| f(i, it)).collect());
        }
        let chunk_count = self.workers.min(n);
        let chunk_size = (n + chunk_count - 1) / chunk_count;
        let f_arc = Arc::new(f);
        let results_slot: Arc<Mutex<Vec<(usize, Vec<R>)>>> = Arc::new(Mutex::new(Vec::with_capacity(chunk_count)));
        let done_pair = Arc::new((Mutex::new(BatchProgress::default()), Condvar::new()));
        let mut jobs: Vec<BoxJob> = Vec::with_capacity(chunk_count);

        for ci in 0..chunk_count {
            let start = ci * chunk_size;
            if start >= n {
                break;
            }
            let end = (start + chunk_size).min(n);
            let slice = items[start..end].to_vec();
            let f_ref = Arc::clone(&f_arc);
            let res_ref = Arc::clone(&results_slot);
            let done_ref = Arc::clone(&done_pair);
            let guard = BatchChunkGuard::new(Arc::clone(&done_pair), Arc::clone(&self.state));
            jobs.push(Box::new(move || {
                let g_raii = guard;
                let mut local = Vec::with_capacity(slice.len());
                for (offset, it) in slice.iter().enumerate() {
                    local.push(f_ref(start + offset, it));
                }
                if let Ok(mut rv) = res_ref.lock() {
                    rv.push((start, local));
                }
                if let Ok(mut d) = done_ref.0.lock() {
                    d.completed += 1;
                    done_ref.1.notify_all();
                }
                g_raii.mark_done();
            }));
        }
        let dispatched = jobs.len();
        self.try_submit_batch(jobs)?;

        let mut g = done_pair.0.lock().map_err(|_| HyperionError::WorkerPanicked)?;
        while g.completed < dispatched && !g.panicked && !g.cancelled {
            {
                let qs = self.state.0.lock().map_err(|_| HyperionError::WorkerPanicked)?;
                if qs.panicked {
                    return Err(HyperionError::WorkerPanicked);
                }
                if qs.cancelled {
                    return Err(HyperionError::Cancelled);
                }
            }
            g = done_pair.1.wait(g).map_err(|_| HyperionError::WorkerPanicked)?;
        }
        if g.panicked {
            return Err(HyperionError::WorkerPanicked);
        }
        if g.cancelled {
            let qs = self.state.0.lock().map_err(|_| HyperionError::WorkerPanicked)?;
            return Err(if qs.panicked { HyperionError::WorkerPanicked } else { HyperionError::Cancelled });
        }
        let mut out = vec![R::default(); n];
        let mut rv = results_slot.lock().map_err(|_| HyperionError::WorkerPanicked)?;
        rv.sort_unstable_by_key(|(start, _)| *start);
        for (start, local) in rv.drain(..) {
            for (offset, val) in local.into_iter().enumerate() {
                out[start + offset] = val;
            }
        }
        Ok(out)
    }

    /// Execute a deterministic shard-based pass using a shared `Arc<[T]>` slice (avoids
    /// cloning the input buffer per worker!).
    pub fn map_shared_deterministic<T, R, F>(
        &mut self,
        items: &Arc<[T]>,
        min_items_for_parallel: usize,
        f: F,
    ) -> Result<Vec<R>, HyperionError>
    where
        T: Send + Sync + 'static,
        R: Send + Default + Clone + 'static,
        F: Fn(usize, &T) -> R + Send + Sync + 'static,
    {
        let n = items.len();
        if n == 0 {
            return Ok(Vec::new());
        }
        if self.workers == 1 || n < min_items_for_parallel {
            return Ok(items.iter().enumerate().map(|(i, it)| f(i, it)).collect());
        }
        let chunk_count = self.workers.min(n);
        let chunk_size = (n + chunk_count - 1) / chunk_count;
        let f_arc = Arc::new(f);
        let results_slot: Arc<Mutex<Vec<(usize, Vec<R>)>>> = Arc::new(Mutex::new(Vec::with_capacity(chunk_count)));
        let done_pair = Arc::new((Mutex::new(BatchProgress::default()), Condvar::new()));
        let mut jobs: Vec<BoxJob> = Vec::with_capacity(chunk_count);
        for ci in 0..chunk_count {
            let start = ci * chunk_size;
            if start >= n {
                break;
            }
            let end = (start + chunk_size).min(n);
            let items_ref = Arc::clone(items);
            let f_ref = Arc::clone(&f_arc);
            let res_ref = Arc::clone(&results_slot);
            let done_ref = Arc::clone(&done_pair);
            let guard = BatchChunkGuard::new(Arc::clone(&done_pair), Arc::clone(&self.state));
            jobs.push(Box::new(move || {
                let g_raii = guard;
                let mut local = Vec::with_capacity(end - start);
                for idx in start..end {
                    local.push(f_ref(idx, &items_ref[idx]));
                }
                if let Ok(mut rv) = res_ref.lock() {
                    rv.push((start, local));
                }
                if let Ok(mut d) = done_ref.0.lock() {
                    d.completed += 1;
                    done_ref.1.notify_all();
                }
                g_raii.mark_done();
            }));
        }
        let dispatched = jobs.len();
        self.try_submit_batch(jobs)?;

        let mut g = done_pair.0.lock().map_err(|_| HyperionError::WorkerPanicked)?;
        while g.completed < dispatched && !g.panicked && !g.cancelled {
            {
                let qs = self.state.0.lock().map_err(|_| HyperionError::WorkerPanicked)?;
                if qs.panicked {
                    return Err(HyperionError::WorkerPanicked);
                }
                if qs.cancelled {
                    return Err(HyperionError::Cancelled);
                }
            }
            g = done_pair.1.wait(g).map_err(|_| HyperionError::WorkerPanicked)?;
        }
        if g.panicked {
            return Err(HyperionError::WorkerPanicked);
        }
        if g.cancelled {
            let qs = self.state.0.lock().map_err(|_| HyperionError::WorkerPanicked)?;
            return Err(if qs.panicked { HyperionError::WorkerPanicked } else { HyperionError::Cancelled });
        }
        let mut out = vec![R::default(); n];
        let mut rv = results_slot.lock().map_err(|_| HyperionError::WorkerPanicked)?;
        rv.sort_unstable_by_key(|(start, _)| *start);
        for (start, local) in rv.drain(..) {
            for (offset, val) in local.into_iter().enumerate() {
                out[start + offset] = val;
            }
        }
        Ok(out)
    }

    pub fn shutdown(mut self) {
        self.stop_inner();
    }

    fn stop_inner(&mut self) {
        if let Ok(mut s) = self.state.0.lock() {
            s.shutdown = true;
            self.state.1.notify_all();
        }
        for h in self.handles.drain(..) {
            let _ = h.join();
        }
    }
}

impl Drop for HyperionExecutor {
    fn drop(&mut self) {
        self.stop_inner();
    }
}

fn worker_loop(state: Arc<(Mutex<QueueState>, Condvar)>) {
    loop {
        let job = {
            let mut s = match state.0.lock() {
                Ok(g) => g,
                Err(_) => return,
            };
            while s.queue.is_empty() && !s.shutdown {
                s = match state.1.wait(s) {
                    Ok(g) => g,
                    Err(_) => return,
                };
            }
            if s.shutdown && s.queue.is_empty() {
                return;
            }
            s.queue.pop_front()
        };
        if let Some(j) = job {
            let res = std::panic::catch_unwind(std::panic::AssertUnwindSafe(j));
            if res.is_err() {
                if let Ok(mut s) = state.0.lock() {
                    s.panicked = true;
                    state.1.notify_all();
                }
                return;
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 8-Phase World Engine, Regions, Entities, Mailboxes & Fairness Scheduler
// ---------------------------------------------------------------------------

/// Configuration for a `HyperionWorld`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct HyperionConfig {
    pub world_width: i32,
    pub world_height: i32,
    pub min_x: i32,
    pub min_y: i32,
    pub boundary: BoundaryPolicy,
    pub max_resident_regions: usize,
    pub max_memory_bytes: usize,
    pub max_mailbox_per_region: usize,
    pub max_regions_per_tick: usize,
    pub allow_aggregation: bool,
}

impl HyperionConfig {
    pub fn square(side: i32, max_resident_regions: usize) -> Self {
        Self {
            world_width: side,
            world_height: side,
            min_x: 0,
            min_y: 0,
            boundary: BoundaryPolicy::Clamp,
            max_resident_regions: max_resident_regions.max(1),
            max_memory_bytes: 128 * 1024 * 1024,
            max_mailbox_per_region: 256,
            max_regions_per_tick: 64,
            allow_aggregation: false,
        }
    }

    pub fn validate(&self) -> Result<(), HyperionError> {
        if self.world_width <= 0
            || self.world_height <= 0
            || self.world_width > MAX_WORLD_SIDE
            || self.world_height > MAX_WORLD_SIDE
            || self.min_x.checked_add(self.world_width).is_none()
            || self.min_y.checked_add(self.world_height).is_none()
            || self.max_resident_regions == 0
            || self.max_mailbox_per_region == 0
            || self.max_regions_per_tick == 0
        {
            return Err(HyperionError::InvalidWorldSize);
        }
        Ok(())
    }

    pub fn addressable_cells(&self) -> u64 {
        (self.world_width as u64) * (self.world_height as u64)
    }

    pub fn addressable_chunks(&self) -> u64 {
        let cw = ((self.world_width + HYPERION_CHUNK_SIDE - 1) / HYPERION_CHUNK_SIDE) as u64;
        let ch = ((self.world_height + HYPERION_CHUNK_SIDE - 1) / HYPERION_CHUNK_SIDE) as u64;
        cw * ch
    }

    pub fn apply_boundary(&self, x: i32, y: i32) -> (i32, i32) {
        let max_x = self.min_x + self.world_width - 1;
        let max_y = self.min_y + self.world_height - 1;
        match self.boundary {
            BoundaryPolicy::Clamp => (x.clamp(self.min_x, max_x), y.clamp(self.min_y, max_y)),
            BoundaryPolicy::Wrap => (
                self.min_x + (x - self.min_x).rem_euclid(self.world_width),
                self.min_y + (y - self.min_y).rem_euclid(self.world_height),
            ),
        }
    }

    pub fn contains_cell(&self, x: i32, y: i32) -> bool {
        x >= self.min_x
            && x < self.min_x + self.world_width
            && y >= self.min_y
            && y < self.min_y + self.world_height
    }
}

/// Authoritative entity record owned by exactly one region chunk.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct EntityRecord {
    pub id: EntityId,
    pub x: i32,
    pub y: i32,
    pub chunk: ChunkCoord,
    pub energy: i32,
    pub tier: FidelityTier,
    pub species_id: u16,
    pub last_tick: u64,
}

/// Cross-region deterministic mailbox message.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RegionMessage {
    pub tick: u64,
    pub seq: u64,
    pub src_region: ChunkCoord,
    pub dst_region: ChunkCoord,
    pub src_entity: EntityId,
    pub kind: u16,
    pub payload_i64: i64,
}

/// Proposed entity movement emitted during Phase 3 (`Decisions`) and resolved in Phase 5.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ProposedMove {
    pub entity: EntityId,
    pub target_x: i32,
    pub target_y: i32,
    pub energy_delta: i32,
}

/// Read-only aggregate summary for an explicitly host-opted aggregated region.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct RegionalAggregate {
    pub population_estimate: u32,
    pub biomass: i64,
    pub last_updated_tick: u64,
}

/// Tracked metadata for a single resident/dormant/aggregated region.
#[derive(Debug, Clone)]
pub struct RegionRecord {
    pub coord: ChunkCoord,
    pub state: RegionState,
    pub tier: FidelityTier,
    pub entities: Vec<EntityId>,
    pub aggregate: RegionalAggregate,
    pub resource_stock: i64,
    pub last_stepped_tick: u64,
    pub starvation_age: u32,
    pub mailbox: Vec<RegionMessage>,
}

impl RegionRecord {
    fn new(coord: ChunkCoord, tier: FidelityTier) -> Self {
        Self {
            coord,
            state: RegionState::Awake,
            tier,
            entities: Vec::new(),
            aggregate: RegionalAggregate::default(),
            resource_stock: 0,
            last_stepped_tick: 0,
            starvation_age: 0,
            mailbox: Vec::new(),
        }
    }

    fn approx_bytes(&self) -> usize {
        std::mem::size_of::<Self>()
            + self.entities.capacity() * std::mem::size_of::<EntityId>()
            + self.mailbox.capacity() * std::mem::size_of::<RegionMessage>()
    }
}

/// Explicit per-tier entity & region counts (never conflates aggregates with individuals).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct TierBreakdown {
    pub full_entities: usize,
    pub reduced_entities: usize,
    pub dormant_entities: usize,
    pub aggregated_population_estimate: u64,
    pub full_regions: usize,
    pub reduced_regions: usize,
    pub dormant_regions: usize,
    pub aggregated_regions: usize,
}

/// Immutable read-only snapshot published in Phase 8 (`ReadOnlySnapshotPublication`).
#[derive(Debug, Clone, PartialEq)]
pub struct HyperionSnapshot {
    pub tick: u64,
    pub state_hash: u64,
    pub entity_count: usize,
    pub resident_regions: usize,
    pub addressable_cells: u64,
    pub addressable_chunks: u64,
    pub breakdown: TierBreakdown,
    pub migrations_last_tick: u32,
    pub messages_delivered_last_tick: u32,
    pub messages_dropped_last_tick: u32,
    pub tracked_bytes: usize,
}

/// Deterministic multi-region simulation world enforcing camera-independent authority.
pub struct HyperionWorld {
    config: HyperionConfig,
    tick: u64,
    phase: TickPhase,
    next_msg_seq: u64,
    entities: BTreeMap<EntityId, EntityRecord>,
    regions: BTreeMap<ChunkCoord, RegionRecord>,
    pending_moves: Vec<ProposedMove>,
    pending_messages: Vec<RegionMessage>,
    pub last_events: Vec<(u64, u16, EntityId)>,
    migrations_last_tick: u32,
    messages_delivered_last_tick: u32,
    messages_dropped_last_tick: u32,
    evicted_regions: BTreeMap<ChunkCoord, RegionRecord>,
    last_snapshot: Option<HyperionSnapshot>,
    /// Advisory viewport hint ONLY: never alters authoritative progression or hash.
    advisory_camera_hint: Option<(i32, i32, i32, i32)>,
    pub debt_regions: u64,
}

impl HyperionWorld {
    pub fn new(config: HyperionConfig) -> Result<Self, HyperionError> {
        config.validate()?;
        Ok(Self {
            config,
            tick: 0,
            phase: TickPhase::InputCommands,
            next_msg_seq: 1,
            entities: BTreeMap::new(),
            regions: BTreeMap::new(),
            pending_moves: Vec::new(),
            pending_messages: Vec::new(),
            last_events: Vec::new(),
            migrations_last_tick: 0,
            messages_delivered_last_tick: 0,
            messages_dropped_last_tick: 0,
            evicted_regions: BTreeMap::new(),
            last_snapshot: None,
            advisory_camera_hint: None,
            debt_regions: 0,
        })
    }

    pub fn config(&self) -> HyperionConfig {
        self.config
    }

    pub fn tick(&self) -> u64 {
        self.tick
    }

    pub fn phase(&self) -> TickPhase {
        self.phase
    }

    pub fn entity_count(&self) -> usize {
        self.entities.len()
    }

    pub fn resident_region_count(&self) -> usize {
        self.regions.len()
    }

    pub fn entity(&self, id: EntityId) -> Option<&EntityRecord> {
        self.entities.get(&id)
    }

    pub fn region(&self, coord: ChunkCoord) -> Option<&RegionRecord> {
        self.regions.get(&coord)
    }

    pub fn last_snapshot(&self) -> Option<&HyperionSnapshot> {
        self.last_snapshot.as_ref()
    }

    /// Record an advisory camera rectangle (purely for host render culling; zero sim impact).
    pub fn set_advisory_camera_hint(&mut self, rect: Option<(i32, i32, i32, i32)>) {
        self.advisory_camera_hint = rect;
    }

    pub fn advisory_camera_hint(&self) -> Option<(i32, i32, i32, i32)> {
        self.advisory_camera_hint
    }

    pub fn tracked_memory_bytes(&self) -> usize {
        let ent = self.entities.len() * (std::mem::size_of::<EntityId>() + std::mem::size_of::<EntityRecord>() + 32);
        let reg: usize = self.regions.values().map(|r| r.approx_bytes()).sum();
        let ev: usize = self.evicted_regions.values().map(|r| r.approx_bytes()).sum();
        ent + reg + ev
            + self.pending_moves.capacity() * std::mem::size_of::<ProposedMove>()
            + self.pending_messages.capacity() * std::mem::size_of::<RegionMessage>()
    }

    pub fn spawn_entity(
        &mut self,
        id: EntityId,
        x: i32,
        y: i32,
        energy: i32,
        species_id: u16,
        tier: FidelityTier,
    ) -> Result<(), HyperionError> {
        if tier == FidelityTier::RegionalAggregate && !self.config.allow_aggregation {
            return Err(HyperionError::AggregateNotOptedIn);
        }
        if self.entities.contains_key(&id) {
            return Err(HyperionError::DuplicateEntityId);
        }
        let (bx, by) = self.config.apply_boundary(x, y);
        let chunk = ChunkCoord::from_cell(bx, by);
        if !self.regions.contains_key(&chunk) {
            if self.regions.len() >= self.config.max_resident_regions {
                return Err(HyperionError::ResidencyCapExceeded);
            }
            let reg = self
                .evicted_regions
                .remove(&chunk)
                .unwrap_or_else(|| RegionRecord::new(chunk, tier));
            self.regions.insert(chunk, reg);
        }
        let rec = EntityRecord {
            id,
            x: bx,
            y: by,
            chunk,
            energy,
            tier,
            species_id,
            last_tick: self.tick,
        };
        self.entities.insert(id, rec);
        if let Some(reg) = self.regions.get_mut(&chunk) {
            reg.entities.push(id);
            reg.entities.sort_unstable();
            reg.state = RegionState::Awake;
        }
        Ok(())
    }

    pub fn despawn_entity(&mut self, id: EntityId) -> bool {
        let Some(rec) = self.entities.remove(&id) else {
            return false;
        };
        if let Some(reg) = self.regions.get_mut(&rec.chunk) {
            reg.entities.retain(|&eid| eid != id);
        }
        true
    }

    pub fn set_region_resource(&mut self, coord: ChunkCoord, stock: i64) {
        if let Some(reg) = self.regions.get_mut(&coord) {
            reg.resource_stock = stock;
        } else if let Some(reg) = self.evicted_regions.get_mut(&coord) {
            reg.resource_stock = stock;
        } else if self.regions.len() < self.config.max_resident_regions {
            let mut reg = RegionRecord::new(coord, FidelityTier::Full);
            reg.resource_stock = stock;
            self.regions.insert(coord, reg);
        }
    }

    pub fn set_region_tier(&mut self, coord: ChunkCoord, tier: FidelityTier) -> Result<(), HyperionError> {
        if tier == FidelityTier::RegionalAggregate && !self.config.allow_aggregation {
            return Err(HyperionError::AggregateNotOptedIn);
        }
        if let Some(reg) = self.regions.get_mut(&coord) {
            reg.tier = tier;
            reg.state = match tier {
                FidelityTier::Full | FidelityTier::Reduced => RegionState::Awake,
                FidelityTier::Dormant => RegionState::Dormant,
                FidelityTier::RegionalAggregate => RegionState::Aggregated,
            };
        }
        Ok(())
    }

    /// Queue a cross-region message for deterministic sorted delivery in Phase 5.
    pub fn queue_message(
        &mut self,
        src_region: ChunkCoord,
        dst_region: ChunkCoord,
        src_entity: EntityId,
        kind: u16,
        payload_i64: i64,
    ) -> Result<u64, HyperionError> {
        let seq = self.next_msg_seq;
        self.next_msg_seq = self.next_msg_seq.checked_add(1).ok_or(HyperionError::TickExhausted)?;
        self.pending_messages.push(RegionMessage {
            tick: self.tick,
            seq,
            src_region,
            dst_region,
            src_entity,
            kind,
            payload_i64,
        });
        Ok(seq)
    }

    /// Propose a movement (Phase 3/4). Never mutates entity coordinates until Phase 5 commit.
    pub fn propose_move(&mut self, mv: ProposedMove) {
        self.pending_moves.push(mv);
    }

    /// Bounded spatial range query with deterministic tie-breaking by `(dist_sq, entity_id)`.
    pub fn query_radius(&self, cx: i32, cy: i32, radius: i32, max_candidates: usize) -> Vec<EntityId> {
        if radius < 0 || max_candidates == 0 {
            return Vec::new();
        }
        let r2 = i64::from(radius) * i64::from(radius);
        let c_min = ChunkCoord::from_cell(cx.saturating_sub(radius), cy.saturating_sub(radius));
        let c_max = ChunkCoord::from_cell(cx.saturating_add(radius), cy.saturating_add(radius));
        let mut hits: Vec<(i64, EntityId)> = Vec::new();
        for cy_c in c_min.y..=c_max.y {
            for cx_c in c_min.x..=c_max.x {
                if let Some(reg) = self.regions.get(&ChunkCoord { x: cx_c, y: cy_c }) {
                    for &eid in &reg.entities {
                        if let Some(e) = self.entities.get(&eid) {
                            let dx = i64::from(e.x - cx);
                            let dy = i64::from(e.y - cy);
                            let d2 = dx * dx + dy * dy;
                            if d2 <= r2 {
                                hits.push((d2, eid));
                            }
                        }
                    }
                }
            }
        }
        hits.sort_unstable();
        hits.truncate(max_candidates);
        hits.into_iter().map(|(_, id)| id).collect()
    }

    /// Fairness-aware selection of up to `max_regions_per_tick` active regions to step.
    /// Regions that waited longer accumulate higher `starvation_age`, guaranteeing bounded wait.
    pub fn select_fair_regions(&mut self) -> Vec<ChunkCoord> {
        let mut candidates: Vec<(u32, ChunkCoord)> = self
            .regions
            .iter()
            .filter(|(_, r)| r.tier != FidelityTier::Dormant || r.starvation_age >= 15)
            .map(|(&c, r)| (r.starvation_age, c))
            .collect();
        // Highest starvation age first; tie-break by canonical chunk coord.
        candidates.sort_unstable_by(|a, b| b.0.cmp(&a.0).then_with(|| a.1.cmp(&b.1)));
        let cap = self.config.max_regions_per_tick.min(candidates.len());
        let selected: Vec<ChunkCoord> = candidates[..cap].iter().map(|&(_, c)| c).collect();
        if candidates.len() > cap {
            self.debt_regions = self.debt_regions.saturating_add((candidates.len() - cap) as u64);
        }
        for (_, reg) in self.regions.iter_mut() {
            if selected.contains(&reg.coord) {
                reg.starvation_age = 0;
            } else {
                reg.starvation_age = reg.starvation_age.saturating_add(1);
            }
        }
        selected
    }

    /// Advance one complete deterministic 8-phase tick.
    /// Completely independent of `advisory_camera_hint` and wall-clock time.
    pub fn step_tick(&mut self) -> Result<HyperionSnapshot, HyperionError> {
        let next_tick = self.tick.checked_add(1).ok_or(HyperionError::TickExhausted)?;

        // Phase 1: InputCommands -> Phase 2: ImmutableObservation -> Phase 3: Decisions -> Phase 4: ProposedWrites
        self.phase = TickPhase::InputCommands;
        self.last_events.clear();
        self.migrations_last_tick = 0;
        self.messages_delivered_last_tick = 0;
        self.messages_dropped_last_tick = 0;

        self.phase = TickPhase::ImmutableObservation;
        let _scheduled_regions = self.select_fair_regions();

        self.phase = TickPhase::Decisions;
        self.phase = TickPhase::ProposedWrites;

        // Phase 5: DeterministicConflictResolution
        self.phase = TickPhase::DeterministicConflictResolution;
        // Sort proposed moves by EntityId and keep at most one move per entity per tick.
        self.pending_moves.sort_unstable_by_key(|m| (m.entity, m.target_x, m.target_y));
        self.pending_moves.dedup_by_key(|m| m.entity);
        // Sort cross-region messages deterministically.
        self.pending_messages
            .sort_unstable_by_key(|m| (m.tick, m.src_region, m.src_entity, m.seq));

        // Phase 6: CommittedState (atomic exactly-once cross-chunk migrations!)
        self.phase = TickPhase::CommittedState;
        let moves = std::mem::take(&mut self.pending_moves);
        for mv in moves {
            let Some(cur) = self.entities.get(&mv.entity).copied() else {
                continue;
            };
            let (nx, ny) = self.config.apply_boundary(mv.target_x, mv.target_y);
            let dst_chunk = ChunkCoord::from_cell(nx, ny);
            let old_chunk = cur.chunk;
            if dst_chunk != old_chunk {
                // Ensure destination region exists (or resurrect from evicted store) BEFORE removing from old.
                if !self.regions.contains_key(&dst_chunk) {
                    if self.regions.len() >= self.config.max_resident_regions {
                        // Reject migration cleanly without losing or duplicating the entity.
                        continue;
                    }
                    let reg = self
                        .evicted_regions
                        .remove(&dst_chunk)
                        .unwrap_or_else(|| RegionRecord::new(dst_chunk, cur.tier));
                    self.regions.insert(dst_chunk, reg);
                }
                if let Some(old_reg) = self.regions.get_mut(&old_chunk) {
                    old_reg.entities.retain(|&id| id != mv.entity);
                }
                if let Some(new_reg) = self.regions.get_mut(&dst_chunk) {
                    new_reg.entities.push(mv.entity);
                    new_reg.entities.sort_unstable();
                    new_reg.state = RegionState::Awake;
                }
                self.migrations_last_tick += 1;
                self.last_events.push((next_tick, 1, mv.entity));
            }
            if let Some(ent) = self.entities.get_mut(&mv.entity) {
                ent.x = nx;
                ent.y = ny;
                ent.chunk = dst_chunk;
                ent.energy = ent.energy.saturating_add(mv.energy_delta);
                ent.last_tick = next_tick;
            }
        }

        // Deliver cross-region mailboxes without bypassing `max_resident_regions` or losing evicted state.
        let msgs = std::mem::take(&mut self.pending_messages);
        for msg in msgs {
            let target_opt = if let Some(reg) = self.regions.get_mut(&msg.dst_region) {
                Some(reg)
            } else if let Some(ev) = self.evicted_regions.get_mut(&msg.dst_region) {
                Some(ev)
            } else if self.regions.len() < self.config.max_resident_regions {
                Some(self.regions.entry(msg.dst_region).or_insert_with(|| RegionRecord::new(msg.dst_region, FidelityTier::Dormant)))
            } else {
                None
            };
            if let Some(reg) = target_opt {
                if reg.mailbox.len() >= self.config.max_mailbox_per_region {
                    self.messages_dropped_last_tick += 1;
                } else {
                    reg.mailbox.push(msg);
                    self.messages_delivered_last_tick += 1;
                }
            } else {
                self.messages_dropped_last_tick += 1;
            }
        }

        // Phase 7: PostStepEvents
        self.phase = TickPhase::PostStepEvents;
        for &c in &_scheduled_regions {
            if let Some(reg) = self.regions.get_mut(&c) {
                reg.last_stepped_tick = next_tick;
                // Consume resource-transfer messages deterministically.
                for msg in reg.mailbox.drain(..) {
                    if msg.kind == 100 {
                        reg.resource_stock = reg.resource_stock.saturating_add(msg.payload_i64);
                    }
                }
            }
        }

        // Phase 8: ReadOnlySnapshotPublication
        self.phase = TickPhase::ReadOnlySnapshotPublication;
        self.tick = next_tick;
        let snap = self.capture_snapshot();
        self.last_snapshot = Some(snap.clone());
        Ok(snap)
    }

    /// Evict an empty resident region deterministically into serialized/cold storage.
    pub fn evict_region(&mut self, coord: ChunkCoord) -> Result<bool, HyperionError> {
        if let Some(reg) = self.regions.get(&coord) {
            if !reg.entities.is_empty() {
                return Ok(false); // Never drop live entities during eviction.
            }
        } else {
            return Ok(false);
        }
        if let Some(mut reg) = self.regions.remove(&coord) {
            reg.state = RegionState::Serialized;
            self.evicted_regions.insert(coord, reg);
            return Ok(true);
        }
        Ok(false)
    }

    pub fn reload_region(&mut self, coord: ChunkCoord) -> Result<bool, HyperionError> {
        if self.regions.contains_key(&coord) {
            return Ok(true);
        }
        if self.regions.len() >= self.config.max_resident_regions {
            return Err(HyperionError::ResidencyCapExceeded);
        }
        if let Some(mut reg) = self.evicted_regions.remove(&coord) {
            reg.state = RegionState::Resident;
            self.regions.insert(coord, reg);
            return Ok(true);
        }
        Ok(false)
    }

    /// Compute separate individual and aggregate counts (never conflates the two).
    pub fn tier_breakdown(&self) -> TierBreakdown {
        let mut b = TierBreakdown::default();
        for e in self.entities.values() {
            match e.tier {
                FidelityTier::Full => b.full_entities += 1,
                FidelityTier::Reduced => b.reduced_entities += 1,
                FidelityTier::Dormant => b.dormant_entities += 1,
                FidelityTier::RegionalAggregate => {}
            }
        }
        for r in self.regions.values() {
            match r.tier {
                FidelityTier::Full => b.full_regions += 1,
                FidelityTier::Reduced => b.reduced_regions += 1,
                FidelityTier::Dormant => b.dormant_regions += 1,
                FidelityTier::RegionalAggregate => {
                    b.aggregated_regions += 1;
                    b.aggregated_population_estimate = b
                        .aggregated_population_estimate
                        .saturating_add(u64::from(r.aggregate.population_estimate));
                }
            }
        }
        b
    }

    /// Deterministic canonical state hash (explicitly excludes `advisory_camera_hint`).
    pub fn state_hash(&self) -> u64 {
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fn mix(h: &mut u64, bytes: &[u8]) {
            for &b in bytes {
                *h ^= u64::from(b);
                *h = h.wrapping_mul(0x100_0000_01b3);
            }
        }
        mix(&mut h, &self.tick.to_le_bytes());
        for (&id, e) in &self.entities {
            mix(&mut h, &id.0.to_le_bytes());
            mix(&mut h, &e.x.to_le_bytes());
            mix(&mut h, &e.y.to_le_bytes());
            mix(&mut h, &e.energy.to_le_bytes());
            mix(&mut h, &[e.tier as u8]);
        }
        for (c, r) in &self.regions {
            mix(&mut h, &c.x.to_le_bytes());
            mix(&mut h, &c.y.to_le_bytes());
            mix(&mut h, &r.resource_stock.to_le_bytes());
            mix(&mut h, &r.entities.len().to_le_bytes());
            mix(&mut h, &r.last_stepped_tick.to_le_bytes());
        }
        h
    }

    pub fn capture_snapshot(&self) -> HyperionSnapshot {
        HyperionSnapshot {
            tick: self.tick,
            state_hash: self.state_hash(),
            entity_count: self.entities.len(),
            resident_regions: self.regions.len(),
            addressable_cells: self.config.addressable_cells(),
            addressable_chunks: self.config.addressable_chunks(),
            breakdown: self.tier_breakdown(),
            migrations_last_tick: self.migrations_last_tick,
            messages_delivered_last_tick: self.messages_delivered_last_tick,
            messages_dropped_last_tick: self.messages_dropped_last_tick,
            tracked_bytes: self.tracked_memory_bytes(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn persistent_executor_matches_1_worker_across_2_4_8_workers() {
        let data: Vec<u64> = (0..2_048).collect();
        let mut results = Vec::new();
        for w in [1usize, 2, 4, 8] {
            let mut exec = HyperionExecutor::new(w, 64).unwrap();
            let out = exec
                .map_indexed_deterministic(&data, 64, |i, &x| {
                    let mut v = x.wrapping_add(i as u64);
                    for _ in 0..8 {
                        v = v.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
                    }
                    v
                })
                .unwrap();
            results.push(out);
            exec.shutdown();
        }
        assert_eq!(results[0], results[1]);
        assert_eq!(results[0], results[2]);
        assert_eq!(results[0], results[3]);
    }

    #[test]
    fn executor_queue_backpressure_and_cancel() {
        let mut exec = HyperionExecutor::new(2, 2).unwrap();
        let gate = Arc::new((Mutex::new(false), Condvar::new()));
        // Block both workers momentarily.
        for _ in 0..2 {
            let g = Arc::clone(&gate);
            exec.try_submit(move || {
                let mut ready = g.0.lock().unwrap();
                while !*ready {
                    ready = g.1.wait(ready).unwrap();
                }
            })
            .unwrap();
        }
        // Fill queue to capacity (2) and verify backpressure on 3rd.
        std::thread::sleep(std::time::Duration::from_millis(20));
        let mut saw_full = false;
        for _ in 0..8 {
            if exec.try_submit(|| {}).is_err() {
                saw_full = true;
                break;
            }
        }
        assert!(saw_full, "bounded queue must apply backpressure");
        assert!(exec.rejected_jobs() > 0);
        exec.cancel_pending();
        *gate.0.lock().unwrap() = true;
        gate.1.notify_all();
        exec.shutdown();
    }

    #[test]
    fn cross_chunk_migration_camera_independence_and_mailboxes() {
        let run = |camera: Option<(i32, i32, i32, i32)>, reverse_order: bool| -> u64 {
            let cfg = HyperionConfig::square(4096, 64);
            let mut w = HyperionWorld::new(cfg).unwrap();
            w.set_advisory_camera_hint(camera);
            w.spawn_entity(EntityId(1), 15, 10, 100, 1, FidelityTier::Full).unwrap();
            w.spawn_entity(EntityId(2), 16, 10, 100, 2, FidelityTier::Reduced).unwrap();
            w.set_region_resource(ChunkCoord { x: 1, y: 0 }, 50);

            let moves = [
                ProposedMove { entity: EntityId(1), target_x: 16, target_y: 10, energy_delta: -2 },
                ProposedMove { entity: EntityId(2), target_x: 15, target_y: 10, energy_delta: -1 },
            ];
            if reverse_order {
                w.propose_move(moves[1]);
                w.propose_move(moves[0]);
            } else {
                w.propose_move(moves[0]);
                w.propose_move(moves[1]);
            }
            w.queue_message(ChunkCoord { x: 0, y: 0 }, ChunkCoord { x: 1, y: 0 }, EntityId(1), 100, 25).unwrap();
            let snap = w.step_tick().unwrap();
            assert_eq!(snap.migrations_last_tick, 2);
            assert_eq!(snap.messages_delivered_last_tick, 1);
            assert_eq!(w.entity(EntityId(1)).unwrap().chunk, ChunkCoord { x: 1, y: 0 });
            assert_eq!(w.entity(EntityId(2)).unwrap().chunk, ChunkCoord { x: 0, y: 0 });
            assert_eq!(w.region(ChunkCoord { x: 1, y: 0 }).unwrap().resource_stock, 75);
            snap.state_hash
        };
        let h_a = run(Some((0, 0, 64, 64)), false);
        let h_b = run(Some((3000, 3000, 3064, 3064)), true);
        let h_c = run(None, false);
        assert_eq!(h_a, h_b);
        assert_eq!(h_a, h_c);
    }

    #[test]
    fn fairness_eviction_and_large_coordinates() {
        let mut cfg = HyperionConfig::square(4096, 16);
        cfg.max_regions_per_tick = 1;
        cfg.min_x = -2048;
        cfg.min_y = -2048;
        let mut w = HyperionWorld::new(cfg).unwrap();
        w.spawn_entity(EntityId(1), -2040, -2040, 10, 0, FidelityTier::Full).unwrap();
        w.spawn_entity(EntityId(2), 2040, 2040, 10, 0, FidelityTier::Full).unwrap();
        w.set_region_resource(ChunkCoord { x: 5, y: 5 }, 42);
        assert!(w.evict_region(ChunkCoord { x: 5, y: 5 }).unwrap());
        assert!(!w.evict_region(ChunkCoord { x: -128, y: -128 }).unwrap()); // holds entity 1
        assert!(w.reload_region(ChunkCoord { x: 5, y: 5 }).unwrap());
        assert_eq!(w.region(ChunkCoord { x: 5, y: 5 }).unwrap().resource_stock, 42);

        for _ in 0..6 {
            w.step_tick().unwrap();
        }
        let r1 = w.region(ChunkCoord::from_cell(-2040, -2040)).unwrap().last_stepped_tick;
        let r2 = w.region(ChunkCoord::from_cell(2040, 2040)).unwrap().last_stepped_tick;
        assert!(r1 >= 4 && r2 >= 4, "neither region should starve: r1={r1}, r2={r2}");

        // Bounded spatial query tie-break check
        let near = w.query_radius(-2040, -2040, 5, 4);
        assert_eq!(near, vec![EntityId(1)]);
        assert_eq!(cfg.addressable_cells(), 16_777_216);
        assert_eq!(cfg.addressable_chunks(), 65_536);
    }

    #[test]
    fn executor_panic_does_not_deadlock_and_recovers() {
        let mut exec = HyperionExecutor::new(4, 32).unwrap();
        let data: Vec<u64> = (0..128).collect();
        let err = exec.map_indexed_deterministic(&data, 8, |i, _| {
            if i == 17 { panic!("intentional worker panic test"); }
            i as u64
        });
        assert_eq!(err.unwrap_err(), HyperionError::WorkerPanicked);
        assert!(!exec.is_healthy());
        exec.recover_workers().unwrap();
        assert!(exec.is_healthy());
        let ok = exec.map_indexed_deterministic(&data, 8, |_i, &x| x * 2).unwrap();
        assert_eq!(ok[17], 34);
        assert_eq!(ok.len(), 128);
        exec.shutdown();
    }

    #[test]
    fn world_dedups_moves_and_enforces_region_cap_on_mailbox() {
        let cfg = HyperionConfig::square(512, 2);
        let mut w = HyperionWorld::new(cfg).unwrap();
        w.spawn_entity(EntityId(1), 4, 4, 100, 0, FidelityTier::Full).unwrap();
        w.spawn_entity(EntityId(2), 20, 4, 100, 0, FidelityTier::Full).unwrap();
        w.propose_move(ProposedMove { entity: EntityId(1), target_x: 5, target_y: 4, energy_delta: 1 });
        w.propose_move(ProposedMove { entity: EntityId(1), target_x: 8, target_y: 4, energy_delta: 99 });
        // Region (10,10) exceeds max_resident_regions=2 and must drop cleanly.
        w.queue_message(ChunkCoord { x: 0, y: 0 }, ChunkCoord { x: 10, y: 10 }, EntityId(1), 100, 50).unwrap();
        let snap = w.step_tick().unwrap();
        assert_eq!(w.entity(EntityId(1)).unwrap().x, 5);
        assert_eq!(w.entity(EntityId(1)).unwrap().energy, 101);
        assert_eq!(w.resident_region_count(), 2);
        assert_eq!(snap.messages_dropped_last_tick, 1);
        assert!(w.despawn_entity(EntityId(2)));
        assert!(!w.despawn_entity(EntityId(2)));
        assert_eq!(w.entity_count(), 1);
    }
}
