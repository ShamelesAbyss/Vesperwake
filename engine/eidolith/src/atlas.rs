//! ATLAS — Bounded asynchronous world streaming, negative-coordinate origin rebasing,
//! cache residency, edit-independent persistence, and fault-tolerant recovery
//! for EIDOLITH v0.6.0 AION.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.

#![forbid(unsafe_code)]

use crate::nexus::{crc32_ieee, fnv1a_mix, DeterministicRng};
use std::collections::{BTreeMap, VecDeque};
use std::fmt;
use std::fs::{self, OpenOptions};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Condvar, Mutex};
use std::thread::{self, JoinHandle};
use std::time::Instant;

pub const ATLAS_MAGIC: &[u8; 4] = b"ATLS";
pub const ATLAS_CODEC_VERSION: u16 = 1;
pub const ATLAS_REGION_SIDE: usize = 16;
pub const ATLAS_REGION_CELLS: usize = ATLAS_REGION_SIDE * ATLAS_REGION_SIDE;
pub const ATLAS_MAX_RECORD_BYTES: usize = 1024 * 1024;
pub const ATLAS_MIN_COORD: i64 = -10_000_000;
pub const ATLAS_MAX_COORD: i64 = 10_000_000;

static TEMP_COUNTER: AtomicU64 = AtomicU64::new(1);

/// Stable 2D region key supporting negative coordinates cleanly.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct AtlasRegionKey {
    pub rx: i32,
    pub ry: i32,
}

impl AtlasRegionKey {
    #[inline]
    pub fn from_tile(tx: i64, ty: i64) -> Self {
        let s = ATLAS_REGION_SIDE as i64;
        Self {
            rx: tx.div_euclid(s) as i32,
            ry: ty.div_euclid(s) as i32,
        }
    }

    #[inline]
    pub fn local_index(tx: i64, ty: i64) -> usize {
        let s = ATLAS_REGION_SIDE as i64;
        let lx = tx.rem_euclid(s) as usize;
        let ly = ty.rem_euclid(s) as usize;
        ly * ATLAS_REGION_SIDE + lx
    }
}

/// Camera-origin rebaser eliminating floating-point precision drift over long travel.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CameraOriginRebaser {
    pub anchor_x: i64,
    pub anchor_y: i64,
    pub rebase_threshold: i64,
}

impl CameraOriginRebaser {
    pub fn new(rebase_threshold: i64) -> Self {
        Self {
            anchor_x: 0,
            anchor_y: 0,
            rebase_threshold: rebase_threshold.max(64),
        }
    }

    pub fn update_anchor(&mut self, focus_x: i64, focus_y: i64) -> bool {
        if (focus_x - self.anchor_x).abs() >= self.rebase_threshold
            || (focus_y - self.anchor_y).abs() >= self.rebase_threshold
        {
            self.anchor_x = focus_x;
            self.anchor_y = focus_y;
            true
        } else {
            false
        }
    }

    /// Convert authoritative 64-bit world coordinate to camera-relative `f32` without precision loss.
    #[inline]
    pub fn world_to_view_f32(&self, world_x: i64, world_y: i64) -> (f32, f32) {
        ((world_x - self.anchor_x) as f32, (world_y - self.anchor_y) as f32)
    }
}

/// Request priority ensuring visible terrain precedes speculative prefetch.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
#[repr(u8)]
pub enum AtlasRequestPriority {
    CriticalVisible = 0,
    ImmediateCollision = 1,
    MotionPrefetch = 2,
    BackgroundSpeculative = 3,
}

/// Explicit health / fallback status surfaced to callers & ORACLE.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AtlasStatus {
    Ok,
    SerialFallback,
    StorageExhaustedDirtyRetained,
    RecoveredFromPrevCheckpoint,
}

/// Errors produced by ATLAS streaming, validation, and storage backends.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AtlasError {
    CoordOutOfRange,
    QueueFull,
    StorageFull,
    IoFailure,
    CorruptRecord,
    UnsupportedVersion,
    GenerationMismatch,
    Truncated,
    Oversized,
    ChecksumMismatch,
    WorkerFailure,
}

impl fmt::Display for AtlasError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{:?}", self)
    }
}

impl std::error::Error for AtlasError {}

/// Single authoritative edit stored independently of cache residency.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct AtlasTileEdit {
    pub local_idx: u16,
    pub material_id: u16,
}

/// Materialized validated region payload.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AtlasRegionData {
    pub key: AtlasRegionKey,
    pub generation_version: u32,
    pub cells: Box<[u16; ATLAS_REGION_CELLS]>,
    pub edit_revision: u64,
}

impl AtlasRegionData {
    pub fn approx_bytes(&self) -> usize {
        std::mem::size_of::<Self>() + ATLAS_REGION_CELLS * std::mem::size_of::<u16>()
    }
}

/// Deterministic base terrain generator keyed by `(seed, generation_version, region)`.
pub fn generate_base_region(
    seed: u64,
    generation_version: u32,
    key: AtlasRegionKey,
) -> Box<[u16; ATLAS_REGION_CELLS]> {
    let mut cells = Box::new([0u16; ATLAS_REGION_CELLS]);
    for ly in 0..ATLAS_REGION_SIDE {
        for lx in 0..ATLAS_REGION_SIDE {
            let wx = i64::from(key.rx) * ATLAS_REGION_SIDE as i64 + lx as i64;
            let wy = i64::from(key.ry) * ATLAS_REGION_SIDE as i64 + ly as i64;
            let mut h = seed ^ (u64::from(generation_version).wrapping_mul(0x9e37_79b9_7f4a_7c15));
            fnv1a_mix(&mut h, &wx.to_le_bytes());
            fnv1a_mix(&mut h, &wy.to_le_bytes());
            let mut rng = DeterministicRng::new(h);
            // Smooth seam-consistent band + deterministic micro-variation.
            let elev = ((wx.wrapping_mul(7) + wy.wrapping_mul(11)).rem_euclid(16)) as u16;
            cells[ly * ATLAS_REGION_SIDE + lx] = elev + (rng.next_bounded(4) as u16);
        }
    }
    cells
}

/// Encode region delta record in versioned `ATLS` v1 format with CRC-32.
pub fn encode_atlas_delta(
    generation_version: u32,
    key: AtlasRegionKey,
    edit_revision: u64,
    edits: &BTreeMap<u16, u16>,
) -> Result<Vec<u8>, AtlasError> {
    let mut out = Vec::with_capacity(32 + edits.len() * 4);
    out.extend_from_slice(ATLAS_MAGIC);
    out.extend_from_slice(&ATLAS_CODEC_VERSION.to_le_bytes());
    out.extend_from_slice(&generation_version.to_le_bytes());
    out.extend_from_slice(&key.rx.to_le_bytes());
    out.extend_from_slice(&key.ry.to_le_bytes());
    out.extend_from_slice(&edit_revision.to_le_bytes());
    out.extend_from_slice(&(edits.len() as u32).to_le_bytes());
    for (&idx, &mat) in edits {
        if usize::from(idx) >= ATLAS_REGION_CELLS {
            return Err(AtlasError::CorruptRecord);
        }
        out.extend_from_slice(&idx.to_le_bytes());
        out.extend_from_slice(&mat.to_le_bytes());
    }
    if out.len().saturating_add(4) > ATLAS_MAX_RECORD_BYTES {
        return Err(AtlasError::Oversized);
    }
    let crc = crc32_ieee(&out);
    out.extend_from_slice(&crc.to_le_bytes());
    Ok(out)
}

/// Bounded decoder validating `ATLS` v1 magic, version, bounds, and CRC-32.
pub fn decode_atlas_delta(
    bytes: &[u8],
    expected_key: AtlasRegionKey,
    expected_gen_ver: u32,
) -> Result<(u64, BTreeMap<u16, u16>), AtlasError> {
    if bytes.len() > ATLAS_MAX_RECORD_BYTES {
        return Err(AtlasError::Oversized);
    }
    if bytes.len() < 4 + 2 + 4 + 8 + 8 + 4 + 4 {
        return Err(AtlasError::Truncated);
    }
    let body = &bytes[..bytes.len() - 4];
    let crc = u32::from_le_bytes(bytes[bytes.len() - 4..].try_into().unwrap());
    if crc32_ieee(body) != crc {
        return Err(AtlasError::ChecksumMismatch);
    }
    if &body[0..4] != ATLAS_MAGIC {
        return Err(AtlasError::CorruptRecord);
    }
    let ver = u16::from_le_bytes([body[4], body[5]]);
    if ver != ATLAS_CODEC_VERSION {
        return Err(AtlasError::UnsupportedVersion);
    }
    let gen_ver = u32::from_le_bytes(body[6..10].try_into().unwrap());
    if gen_ver != expected_gen_ver {
        return Err(AtlasError::GenerationMismatch);
    }
    let rx = i32::from_le_bytes(body[10..14].try_into().unwrap());
    let ry = i32::from_le_bytes(body[14..18].try_into().unwrap());
    if rx != expected_key.rx || ry != expected_key.ry {
        return Err(AtlasError::CorruptRecord);
    }
    let rev = u64::from_le_bytes(body[18..26].try_into().unwrap());
    let count = u32::from_le_bytes(body[26..30].try_into().unwrap()) as usize;
    if count > ATLAS_REGION_CELLS || 30 + count * 4 != body.len() {
        return Err(AtlasError::Truncated);
    }
    let mut map = BTreeMap::new();
    let mut p = 30usize;
    for _ in 0..count {
        let idx = u16::from_le_bytes([body[p], body[p + 1]]);
        let mat = u16::from_le_bytes([body[p + 2], body[p + 3]]);
        p += 4;
        if usize::from(idx) >= ATLAS_REGION_CELLS {
            return Err(AtlasError::CorruptRecord);
        }
        map.insert(idx, mat);
    }
    Ok((rev, map))
}

/// Pluggable storage backend supporting fault injection and atomic two-generation recovery.
pub trait AtlasStorageBackend: Send + Sync {
    fn save_region_delta(&self, key: AtlasRegionKey, record: &[u8]) -> Result<(), AtlasError>;
    fn load_region_delta(&self, key: AtlasRegionKey) -> Result<Option<Vec<u8>>, AtlasError>;
    fn load_previous_region_delta(&self, _key: AtlasRegionKey) -> Result<Option<Vec<u8>>, AtlasError> {
        Ok(None)
    }
}

/// In-memory fault-injectable storage backend retaining previous valid checkpoint slot.
#[derive(Default)]
pub struct MemoryAtlasBackend {
    inner: Mutex<MemoryAtlasState>,
}

#[derive(Default)]
struct MemoryAtlasState {
    current: BTreeMap<AtlasRegionKey, Vec<u8>>,
    previous: BTreeMap<AtlasRegionKey, Vec<u8>>,
    fail_writes_as: Option<AtlasError>,
    corrupt_next_write: bool,
    truncate_reads: bool,
}

impl MemoryAtlasBackend {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn set_write_failure(&self, err: Option<AtlasError>) {
        self.inner.lock().unwrap().fail_writes_as = err;
    }

    pub fn arm_truncated_read(&self, enable: bool) {
        self.inner.lock().unwrap().truncate_reads = enable;
    }

    pub fn corrupt_raw_record(&self, key: AtlasRegionKey) {
        let mut s = self.inner.lock().unwrap();
        if let Some(rec) = s.current.get_mut(&key) {
            if let Some(b) = rec.first_mut() {
                *b ^= 0xff;
            }
        }
    }

    pub fn arm_interrupted_write(&self, enable: bool) {
        self.inner.lock().unwrap().corrupt_next_write = enable;
    }

    pub fn load_previous_checkpoint(&self, key: AtlasRegionKey) -> Option<Vec<u8>> {
        self.inner.lock().unwrap().previous.get(&key).cloned()
    }
}

impl AtlasStorageBackend for MemoryAtlasBackend {
    fn save_region_delta(&self, key: AtlasRegionKey, record: &[u8]) -> Result<(), AtlasError> {
        let mut s = self.inner.lock().unwrap();
        if let Some(err) = s.fail_writes_as {
            return Err(err);
        }
        if s.corrupt_next_write {
            s.corrupt_next_write = false;
            // Interrupted write: previous stays intact while current is never clobbered.
            return Err(AtlasError::IoFailure);
        }
        if let Some(old) = s.current.get(&key).cloned() {
            s.previous.insert(key, old);
        }
        s.current.insert(key, record.to_vec());
        Ok(())
    }

    fn load_region_delta(&self, key: AtlasRegionKey) -> Result<Option<Vec<u8>>, AtlasError> {
        let s = self.inner.lock().unwrap();
        let Some(rec) = s.current.get(&key) else {
            return Ok(None);
        };
        if s.truncate_reads && rec.len() > 8 {
            return Ok(Some(rec[..rec.len() / 2].to_vec()));
        }
        Ok(Some(rec.clone()))
    }

    fn load_previous_region_delta(&self, key: AtlasRegionKey) -> Result<Option<Vec<u8>>, AtlasError> {
        Ok(self.inner.lock().unwrap().previous.get(&key).cloned())
    }
}

/// Cross-platform atomic filesystem backend maintaining `current` + `prev` recoverable files.
pub struct FsAtlasBackend {
    dir: PathBuf,
}

impl FsAtlasBackend {
    pub fn new(dir: impl AsRef<Path>) -> Result<Self, AtlasError> {
        let p = dir.as_ref().to_path_buf();
        fs::create_dir_all(&p).map_err(|_| AtlasError::IoFailure)?;
        Ok(Self { dir: p })
    }

    fn region_path(&self, key: AtlasRegionKey, suffix: &str) -> PathBuf {
        self.dir.join(format!("r_{}_{}.{suffix}", key.rx, key.ry))
    }
}

impl AtlasStorageBackend for FsAtlasBackend {
    fn save_region_delta(&self, key: AtlasRegionKey, record: &[u8]) -> Result<(), AtlasError> {
        let cur = self.region_path(key, "atls");
        let prev = self.region_path(key, "atls.prev");
        let seq = TEMP_COUNTER.fetch_add(1, Ordering::Relaxed);
        let tmp = self.dir.join(format!("r_{}_{}_{}_{}.tmp", key.rx, key.ry, std::process::id(), seq));

        let mut f = OpenOptions::new()
            .create_new(true)
            .write(true)
            .open(&tmp)
            .map_err(|_| AtlasError::IoFailure)?;
        if f.write_all(record).is_err() || f.sync_all().is_err() {
            drop(f);
            let _ = fs::remove_file(&tmp);
            return Err(AtlasError::StorageFull);
        }
        drop(f);
        if cur.exists() {
            let _ = fs::copy(&cur, &prev);
        }
        if fs::rename(&tmp, &cur).is_err() {
            let _ = fs::remove_file(&tmp);
            return Err(AtlasError::IoFailure);
        }
        Ok(())
    }

    fn load_region_delta(&self, key: AtlasRegionKey) -> Result<Option<Vec<u8>>, AtlasError> {
        let cur = self.region_path(key, "atls");
        if !cur.exists() {
            return Ok(None);
        }
        let bytes = fs::read(&cur).map_err(|_| AtlasError::IoFailure)?;
        Ok(Some(bytes))
    }

    fn load_previous_region_delta(&self, key: AtlasRegionKey) -> Result<Option<Vec<u8>>, AtlasError> {
        let prev = self.region_path(key, "atls.prev");
        if !prev.exists() {
            return Ok(None);
        }
        let bytes = fs::read(&prev).map_err(|_| AtlasError::IoFailure)?;
        Ok(Some(bytes))
    }
}

/// Telemetry & latency snapshot reported by ATLAS.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct AtlasMetrics {
    pub resident_regions: usize,
    pub dirty_regions: usize,
    pub cache_bytes: usize,
    pub dirty_bytes: usize,
    pub queue_peak: usize,
    pub coalesced_jobs: u64,
    pub stale_jobs_rejected: u64,
    pub evictions: u64,
    pub persisted_deltas: u64,
    pub recovery_fallbacks: u64,
    pub first_visible_latency_us: u64,
    pub last_warm_us: u64,
    pub last_cold_us: u64,
    pub p50_request_us: u64,
    pub p95_request_us: u64,
    pub p99_request_us: u64,
    pub worst_request_us: u64,
    pub worker_failures: u64,
    pub status: AtlasStatusKind,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum AtlasStatusKind {
    #[default]
    Ok,
    SerialFallback,
    StorageExhaustedDirtyRetained,
    RecoveredFromPrevCheckpoint,
}

#[derive(Clone, Copy)]
struct QueuedReq {
    epoch: u64,
    seq: u64,
    priority: AtlasRequestPriority,
    key: AtlasRegionKey,
    enqueued_at: Instant,
}

struct ReadyResult {
    epoch: u64,
    key: AtlasRegionKey,
    data: AtlasRegionData,
    recovered_prev: bool,
    latency_us: u64,
}

struct AsyncPoolState {
    queue: VecDeque<QueuedReq>,
    ready: VecDeque<ReadyResult>,
    shutdown: bool,
    panicked: bool,
    min_epoch: u64,
}

/// Bounded asynchronous streaming & edit-preserving world store.
pub struct AtlasStreamer {
    seed: u64,
    generation_version: u32,
    max_cache_bytes: usize,
    max_queued: usize,
    stream_epoch: u64,
    next_seq: u64,
    edit_revision: u64,
    backend: Arc<dyn AtlasStorageBackend>,
    /// Resident LRU-ordered cache (`last_access_seq` tracked per entry).
    cache: BTreeMap<AtlasRegionKey, (AtlasRegionData, u64)>,
    access_clock: u64,
    /// Authoritative dirty edits kept INDEPENDENT of cache residency!
    dirty_deltas: BTreeMap<AtlasRegionKey, BTreeMap<u16, u16>>,
    /// Backup mirror of previous validated delta bytes for recovery on truncated/corrupt load.
    prev_delta_mirror: BTreeMap<AtlasRegionKey, Vec<u8>>,
    /// Active in-flight/queued keys for duplicate coalescing.
    pending_keys: BTreeMap<AtlasRegionKey, AtlasRequestPriority>,
    serial_queue: VecDeque<QueuedReq>,
    pool_state: Option<Arc<(Mutex<AsyncPoolState>, Condvar)>>,
    workers: Vec<JoinHandle<()>>,
    serial_fallback: bool,
    status: AtlasStatus,
    latency_samples_us: Vec<u64>,
    pub metrics: AtlasMetrics,
}

impl AtlasStreamer {
    pub fn new(
        seed: u64,
        generation_version: u32,
        worker_count: usize,
        max_cache_bytes: usize,
        max_queued: usize,
        backend: Arc<dyn AtlasStorageBackend>,
    ) -> Self {
        let mut s = Self {
            seed,
            generation_version,
            max_cache_bytes: max_cache_bytes.max(4096),
            max_queued: max_queued.max(1),
            stream_epoch: 1,
            next_seq: 1,
            edit_revision: 0,
            backend: Arc::clone(&backend),
            cache: BTreeMap::new(),
            access_clock: 0,
            dirty_deltas: BTreeMap::new(),
            prev_delta_mirror: BTreeMap::new(),
            pending_keys: BTreeMap::new(),
            serial_queue: VecDeque::new(),
            pool_state: None,
            workers: Vec::new(),
            serial_fallback: worker_count <= 1,
            status: if worker_count <= 1 {
                AtlasStatus::SerialFallback
            } else {
                AtlasStatus::Ok
            },
            latency_samples_us: Vec::with_capacity(256),
            metrics: AtlasMetrics::default(),
        };
        if worker_count > 1 {
            s.spawn_workers(worker_count.min(8));
        }
        s.refresh_metrics();
        s
    }

    fn spawn_workers(&mut self, count: usize) {
        let state = Arc::new((
            Mutex::new(AsyncPoolState {
                queue: VecDeque::new(),
                ready: VecDeque::new(),
                shutdown: false,
                panicked: false,
                min_epoch: self.stream_epoch,
            }),
            Condvar::new(),
        ));
        let mut handles = Vec::with_capacity(count);
        for i in 0..count {
            let st = Arc::clone(&state);
            let backend = Arc::clone(&self.backend);
            let seed = self.seed;
            let gen_ver = self.generation_version;
            match thread::Builder::new()
                .name(format!("atlas-w{i}"))
                .spawn(move || atlas_worker_loop(st, backend, seed, gen_ver))
            {
                Ok(h) => handles.push(h),
                Err(_) => {
                    self.serial_fallback = true;
                    self.status = AtlasStatus::SerialFallback;
                    self.metrics.worker_failures += 1;
                    break;
                }
            }
        }
        if handles.is_empty() {
            self.serial_fallback = true;
            self.status = AtlasStatus::SerialFallback;
        } else {
            self.pool_state = Some(state);
            self.workers = handles;
            self.serial_fallback = false;
        }
    }

    pub fn set_cache_budget_bytes(&mut self, bytes: usize) {
        self.max_cache_bytes = bytes.max(4096);
        self.evict_to_budget();
        self.refresh_metrics();
    }

    pub fn status(&self) -> AtlasStatus {
        self.status
    }

    pub fn stream_epoch(&self) -> u64 {
        self.stream_epoch
    }

    pub fn is_resident(&self, key: AtlasRegionKey) -> bool {
        self.cache.contains_key(&key)
    }

    /// Inject a simulated worker failure to prove seamless serial fallback recovery.
    pub fn force_worker_fallback(&mut self) {
        self.stop_workers();
        self.serial_fallback = true;
        self.status = AtlasStatus::SerialFallback;
        self.metrics.worker_failures += 1;
        // Re-enqueue any pending keys onto the serial fallback queue.
        let pending: Vec<(AtlasRegionKey, AtlasRequestPriority)> =
            self.pending_keys.iter().map(|(&k, &p)| (k, p)).collect();
        self.serial_queue.clear();
        for (key, priority) in pending {
            let seq = self.next_seq;
            self.next_seq += 1;
            self.serial_queue.push_back(QueuedReq {
                epoch: self.stream_epoch,
                seq,
                priority,
                key,
                enqueued_at: Instant::now(),
            });
        }
        self.refresh_metrics();
    }

    /// Rapid direction reversal or teleport: advances epoch, cancels stale queued work,
    /// and guarantees stale in-flight completions are rejected on arrival.
    pub fn advance_epoch_and_cancel_stale(&mut self) {
        self.stream_epoch = self.stream_epoch.saturating_add(1);
        let cur_epoch = self.stream_epoch;
        // Pending keys cover queued, worker-owned and ready-but-unpublished jobs.
        // Charge one cancellation per logical request, including an in-flight
        // completion that the worker silently drops at the epoch barrier.
        self.metrics.stale_jobs_rejected = self.metrics.stale_jobs_rejected
            .saturating_add(self.pending_keys.len() as u64);
        self.serial_queue.retain(|r| r.epoch >= cur_epoch);
        if let Some(ref ps) = self.pool_state {
            if let Ok(mut g) = ps.0.lock() {
                g.min_epoch = cur_epoch;
                g.queue.retain(|r| r.epoch >= cur_epoch);
                g.ready.retain(|r| r.epoch >= cur_epoch);
            }
        }
        self.pending_keys.clear();
    }

    /// Request a region with explicit priority, coalescing duplicates and upgrading priority.
    pub fn request_region(
        &mut self,
        key: AtlasRegionKey,
        priority: AtlasRequestPriority,
    ) -> Result<bool, AtlasError> {
        let tx = i64::from(key.rx) * ATLAS_REGION_SIDE as i64;
        let ty = i64::from(key.ry) * ATLAS_REGION_SIDE as i64;
        if !(ATLAS_MIN_COORD..=ATLAS_MAX_COORD).contains(&tx)
            || !(ATLAS_MIN_COORD..=ATLAS_MAX_COORD).contains(&ty)
        {
            return Err(AtlasError::CoordOutOfRange);
        }

        // Warm cache hit!
        if self.cache.contains_key(&key) {
            let t0 = Instant::now();
            self.access_clock = self.access_clock.saturating_add(1);
            let clk = self.access_clock;
            if let Some(entry) = self.cache.get_mut(&key) {
                entry.1 = clk;
            }
            self.metrics.last_warm_us = t0.elapsed().as_micros() as u64;
            return Ok(false);
        }

        // Coalesce duplicate request; upgrade priority if new urgency is higher.
        if let Some(existing) = self.pending_keys.get_mut(&key) {
            self.metrics.coalesced_jobs += 1;
            if priority < *existing {
                *existing = priority;
                if self.serial_fallback {
                    if let Some(pos) = self.serial_queue.iter().position(|r| r.key == key) {
                        self.serial_queue[pos].priority = priority;
                        sort_atlas_queue(&mut self.serial_queue);
                    }
                } else if let Some(ref ps) = self.pool_state {
                    if let Ok(mut g) = ps.0.lock() {
                        if let Some(pos) = g.queue.iter().position(|r| r.key == key) {
                            g.queue[pos].priority = priority;
                            sort_atlas_queue(&mut g.queue);
                        }
                    }
                }
            }
            return Ok(false);
        }

        let seq = self.next_seq;
        self.next_seq = self.next_seq.saturating_add(1);
        let req = QueuedReq {
            epoch: self.stream_epoch,
            seq,
            priority,
            key,
            enqueued_at: Instant::now(),
        };

        if self.serial_fallback {
            if self.serial_queue.len() >= self.max_queued {
                return Err(AtlasError::QueueFull);
            }
            self.serial_queue.push_back(req);
            sort_atlas_queue(&mut self.serial_queue);
            self.metrics.queue_peak = self.metrics.queue_peak.max(self.serial_queue.len());
        } else if let Some(ref ps) = self.pool_state {
            let mut g = ps.0.lock().map_err(|_| AtlasError::WorkerFailure)?;
            if g.panicked {
                drop(g);
                self.force_worker_fallback();
                return self.request_region(key, priority);
            }
            if g.queue.len() >= self.max_queued {
                return Err(AtlasError::QueueFull);
            }
            g.queue.push_back(req);
            sort_atlas_queue(&mut g.queue);
            self.metrics.queue_peak = self.metrics.queue_peak.max(g.queue.len());
            ps.1.notify_one();
        }
        self.pending_keys.insert(key, priority);
        Ok(true)
    }

    /// Prefetch regions around `focus` biased along motion direction `(dx, dy)`.
    pub fn prefetch_motion(
        &mut self,
        focus: AtlasRegionKey,
        motion_dx: i32,
        motion_dy: i32,
        rings: u8,
    ) -> usize {
        if rings == 0 {
            return 0;
        }
        let r = i32::from(rings.min(3));
        let lead_x = motion_dx.signum();
        let lead_y = motion_dy.signum();
        let mut issued = 0usize;
        for ry in (focus.ry - r + lead_y.min(0))..=(focus.ry + r + lead_y.max(0)) {
            for rx in (focus.rx - r + lead_x.min(0))..=(focus.rx + r + lead_x.max(0)) {
                let k = AtlasRegionKey { rx, ry };
                let prio = if k == focus {
                    AtlasRequestPriority::CriticalVisible
                } else {
                    AtlasRequestPriority::MotionPrefetch
                };
                if matches!(self.request_region(k, prio), Ok(true)) {
                    issued += 1;
                }
            }
        }
        issued
    }

    /// Record an authoritative tile edit independent of cache residency!
    pub fn apply_edit(&mut self, tx: i64, ty: i64, material_id: u16) -> Result<AtlasRegionKey, AtlasError> {
        if !(ATLAS_MIN_COORD..=ATLAS_MAX_COORD).contains(&tx)
            || !(ATLAS_MIN_COORD..=ATLAS_MAX_COORD).contains(&ty)
        {
            return Err(AtlasError::CoordOutOfRange);
        }
        let key = AtlasRegionKey::from_tile(tx, ty);
        let lidx = AtlasRegionKey::local_index(tx, ty);
        self.edit_revision = self.edit_revision.saturating_add(1);
        self.dirty_deltas
            .entry(key)
            .or_default()
            .insert(lidx as u16, material_id);
        if let Some((reg, _)) = self.cache.get_mut(&key) {
            reg.cells[lidx] = material_id;
            reg.edit_revision = self.edit_revision;
        }
        self.refresh_metrics();
        Ok(key)
    }

    /// Authoritatively sample a tile (cache -> dirty overlay -> durable delta -> deterministic base).
    pub fn sample_authoritative(&self, tx: i64, ty: i64) -> Result<u16, AtlasError> {
        if !(ATLAS_MIN_COORD..=ATLAS_MAX_COORD).contains(&tx)
            || !(ATLAS_MIN_COORD..=ATLAS_MAX_COORD).contains(&ty)
        {
            return Err(AtlasError::CoordOutOfRange);
        }
        let key = AtlasRegionKey::from_tile(tx, ty);
        let lidx = AtlasRegionKey::local_index(tx, ty);
        if let Some(dmap) = self.dirty_deltas.get(&key) {
            if let Some(&m) = dmap.get(&(lidx as u16)) {
                return Ok(m);
            }
        }
        if let Some((reg, _)) = self.cache.get(&key) {
            return Ok(reg.cells[lidx]);
        }
        if let Ok(Some(raw)) = self.backend.load_region_delta(key) {
            if let Ok((_, map)) = decode_atlas_delta(&raw, key, self.generation_version) {
                if let Some(&m) = map.get(&(lidx as u16)) {
                    return Ok(m);
                }
            } else if let Ok(Some(prev)) = self.backend.load_previous_region_delta(key) {
                if let Ok((_, map)) = decode_atlas_delta(&prev, key, self.generation_version) {
                    if let Some(&m) = map.get(&(lidx as u16)) {
                        return Ok(m);
                    }
                }
            } else if let Some(prev) = self.prev_delta_mirror.get(&key) {
                if let Ok((_, map)) = decode_atlas_delta(prev, key, self.generation_version) {
                    if let Some(&m) = map.get(&(lidx as u16)) {
                        return Ok(m);
                    }
                }
            }
        }
        let base = generate_base_region(self.seed, self.generation_version, key);
        Ok(base[lidx])
    }

    /// Poll completed region loads (or execute up to `budget` items in serial fallback),
    /// validating records, rejecting stale epochs, overlaying authoritative edits, and
    /// evicting clean/persisted regions to honor `max_cache_bytes`.
    pub fn poll(&mut self, budget: usize) -> usize {
        let mut published = 0usize;
        if self.serial_fallback {
            for _ in 0..budget {
                let Some(req) = self.serial_queue.pop_front() else {
                    break;
                };
                if req.epoch < self.stream_epoch {
                    continue;
                }
                let res = load_or_generate_region(
                    self.seed,
                    self.generation_version,
                    req,
                    &*self.backend,
                    self.prev_delta_mirror.get(&req.key).map(|v| v.as_slice()),
                );
                self.publish_result(res);
                published += 1;
            }
        } else if let Some(ps) = self.pool_state.clone() {
            for _ in 0..budget {
                let maybe = {
                    let mut g = match ps.0.lock() {
                        Ok(g) => g,
                        Err(_) => {
                            self.force_worker_fallback();
                            break;
                        }
                    };
                    g.ready.pop_front()
                };
                let Some(mut res) = maybe else {
                    break;
                };
                if res.epoch < self.stream_epoch {
                    continue;
                }
                // Check mirror recovery if backend returned corrupt record.
                if res.recovered_prev {
                    if let Some(prev) = self.prev_delta_mirror.get(&res.key) {
                        if let Ok((rev, map)) = decode_atlas_delta(prev, res.key, self.generation_version) {
                            for (&idx, &mat) in &map {
                                res.data.cells[usize::from(idx)] = mat;
                            }
                            res.data.edit_revision = rev;
                            self.metrics.recovery_fallbacks += 1;
                            self.status = AtlasStatus::RecoveredFromPrevCheckpoint;
                        }
                    }
                }
                self.publish_result(res);
                published += 1;
            }
        }
        self.evict_to_budget();
        self.refresh_metrics();
        published
    }

    fn publish_result(&mut self, mut res: ReadyResult) {
        self.pending_keys.remove(&res.key);
        // Overlay any un-persisted authoritative dirty edits!
        if let Some(edits) = self.dirty_deltas.get(&res.key) {
            for (&idx, &mat) in edits {
                res.data.cells[usize::from(idx)] = mat;
            }
            res.data.edit_revision = self.edit_revision;
        }
        self.access_clock = self.access_clock.saturating_add(1);
        self.cache.insert(res.key, (res.data, self.access_clock));
        if self.metrics.first_visible_latency_us == 0 {
            self.metrics.first_visible_latency_us = res.latency_us.max(1);
        }
        self.metrics.last_cold_us = res.latency_us;
        self.record_latency(res.latency_us);
    }

    /// Persist all dirty deltas safely before eviction. On `StorageFull` or I/O error,
    /// retains ALL dirty edits in memory without losing a single edit!
    pub fn flush_dirty_deltas(&mut self) -> Result<usize, AtlasError> {
        let keys: Vec<AtlasRegionKey> = self.dirty_deltas.keys().copied().collect();
        let mut flushed = 0usize;
        for key in keys {
            // Merge with existing valid durable delta for this region so partial edits accumulate.
            let mut merged: BTreeMap<u16, u16> = match self.backend.load_region_delta(key) {
                Ok(Some(raw)) => decode_atlas_delta(&raw, key, self.generation_version)
                    .map(|(_, m)| m)
                    .unwrap_or_default(),
                _ => BTreeMap::new(),
            };
            if let Some(pending) = self.dirty_deltas.get(&key) {
                for (&idx, &mat) in pending {
                    merged.insert(idx, mat);
                }
            }
            let encoded = encode_atlas_delta(self.generation_version, key, self.edit_revision, &merged)?;
            match self.backend.save_region_delta(key, &encoded) {
                Ok(()) => {
                    self.prev_delta_mirror.insert(key, encoded);
                    self.dirty_deltas.remove(&key);
                    self.metrics.persisted_deltas += 1;
                    flushed += 1;
                }
                Err(AtlasError::StorageFull) => {
                    self.status = AtlasStatus::StorageExhaustedDirtyRetained;
                    self.refresh_metrics();
                    return Err(AtlasError::StorageFull);
                }
                Err(e) => {
                    self.status = AtlasStatus::StorageExhaustedDirtyRetained;
                    self.refresh_metrics();
                    return Err(e);
                }
            }
        }
        if self.status == AtlasStatus::StorageExhaustedDirtyRetained {
            self.status = if self.serial_fallback {
                AtlasStatus::SerialFallback
            } else {
                AtlasStatus::Ok
            };
        }
        self.refresh_metrics();
        Ok(flushed)
    }

    fn evict_to_budget(&mut self) {
        let mut cur_bytes = self.cache_bytes();
        while cur_bytes > self.max_cache_bytes && !self.cache.is_empty() {
            // Prefer evicting clean entries first; if dirty, attempt safe persistence before dropping.
            let clean_victim = self
                .cache
                .iter()
                .filter(|(k, _)| !self.dirty_deltas.contains_key(k))
                .min_by_key(|(_, (_, clk))| *clk)
                .map(|(&k, _)| k);
            let victim = clean_victim.or_else(|| {
                self.cache
                    .iter()
                    .min_by_key(|(_, (_, clk))| *clk)
                    .map(|(&k, _)| k)
            });
            let Some(vk) = victim else { break };
            if self.dirty_deltas.contains_key(&vk) {
                let pending = self.dirty_deltas.get(&vk).cloned().unwrap_or_default();
                let encoded = encode_atlas_delta(self.generation_version, vk, self.edit_revision, &pending);
                match encoded.and_then(|b| {
                    self.backend.save_region_delta(vk, &b)?;
                    Ok(b)
                }) {
                    Ok(saved) => {
                        self.prev_delta_mirror.insert(vk, saved);
                        self.dirty_deltas.remove(&vk);
                        self.metrics.persisted_deltas += 1;
                    }
                    Err(_) => {
                        // NEVER drop dirty edits when storage is exhausted!
                        self.status = AtlasStatus::StorageExhaustedDirtyRetained;
                        break;
                    }
                }
            }
            if let Some((reg, _)) = self.cache.remove(&vk) {
                cur_bytes = cur_bytes.saturating_sub(reg.approx_bytes());
                self.metrics.evictions += 1;
            }
        }
    }

    fn cache_bytes(&self) -> usize {
        self.cache.values().map(|(r, _)| r.approx_bytes()).sum()
    }

    fn dirty_bytes(&self) -> usize {
        self.dirty_deltas
            .values()
            .map(|m| 32 + m.len() * 16)
            .sum()
    }

    fn record_latency(&mut self, us: u64) {
        if self.latency_samples_us.len() >= 256 {
            self.latency_samples_us.remove(0);
        }
        self.latency_samples_us.push(us);
        let mut sorted = self.latency_samples_us.clone();
        sorted.sort_unstable();
        let n = sorted.len();
        let at = |pct: usize| sorted[(n * pct / 100).min(n - 1)];
        self.metrics.p50_request_us = at(50);
        self.metrics.p95_request_us = at(95);
        self.metrics.p99_request_us = at(99);
        self.metrics.worst_request_us = sorted[n - 1];
    }

    fn refresh_metrics(&mut self) {
        self.metrics.resident_regions = self.cache.len();
        self.metrics.dirty_regions = self.dirty_deltas.len();
        self.metrics.cache_bytes = self.cache_bytes();
        self.metrics.dirty_bytes = self.dirty_bytes();
        self.metrics.status = match self.status {
            AtlasStatus::Ok => AtlasStatusKind::Ok,
            AtlasStatus::SerialFallback => AtlasStatusKind::SerialFallback,
            AtlasStatus::StorageExhaustedDirtyRetained => {
                AtlasStatusKind::StorageExhaustedDirtyRetained
            }
            AtlasStatus::RecoveredFromPrevCheckpoint => {
                AtlasStatusKind::RecoveredFromPrevCheckpoint
            }
        };
    }

    pub fn state_hash(&self) -> u64 {
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fnv1a_mix(&mut h, &self.seed.to_le_bytes());
        fnv1a_mix(&mut h, &self.generation_version.to_le_bytes());
        fnv1a_mix(&mut h, &self.edit_revision.to_le_bytes());
        for (&k, edits) in &self.dirty_deltas {
            fnv1a_mix(&mut h, &k.rx.to_le_bytes());
            fnv1a_mix(&mut h, &k.ry.to_le_bytes());
            for (&idx, &mat) in edits {
                fnv1a_mix(&mut h, &idx.to_le_bytes());
                fnv1a_mix(&mut h, &mat.to_le_bytes());
            }
        }
        h
    }

    fn stop_workers(&mut self) {
        if let Some(ps) = self.pool_state.take() {
            if let Ok(mut g) = ps.0.lock() {
                g.shutdown = true;
                ps.1.notify_all();
            }
        }
        for h in self.workers.drain(..) {
            let _ = h.join();
        }
    }
}

impl Drop for AtlasStreamer {
    fn drop(&mut self) {
        self.stop_workers();
    }
}

fn sort_atlas_queue(q: &mut VecDeque<QueuedReq>) {
    let slice = q.make_contiguous();
    slice.sort_unstable_by_key(|r| (r.priority, r.seq));
}

fn load_or_generate_region(
    seed: u64,
    gen_ver: u32,
    req: QueuedReq,
    backend: &dyn AtlasStorageBackend,
    prev_mirror: Option<&[u8]>,
) -> ReadyResult {
    let mut cells = generate_base_region(seed, gen_ver, req.key);
    let mut rev = 0u64;
    let mut recovered_prev = false;
    match backend.load_region_delta(req.key) {
        Ok(Some(raw)) => match decode_atlas_delta(&raw, req.key, gen_ver) {
            Ok((r, map)) => {
                rev = r;
                for (&idx, &mat) in &map {
                    cells[usize::from(idx)] = mat;
                }
            }
            Err(_) => {
                recovered_prev = true;
                if let Some(prev) = prev_mirror {
                    if let Ok((r, map)) = decode_atlas_delta(prev, req.key, gen_ver) {
                        rev = r;
                        for (&idx, &mat) in &map {
                            cells[usize::from(idx)] = mat;
                        }
                    }
                } else if let Ok(Some(prev)) = backend.load_previous_region_delta(req.key) {
                    if let Ok((r, map)) = decode_atlas_delta(&prev, req.key, gen_ver) {
                        rev = r;
                        for (&idx, &mat) in &map {
                            cells[usize::from(idx)] = mat;
                        }
                    }
                }
            }
        },
        Ok(None) => {}
        Err(_) => {
            recovered_prev = true;
        }
    }
    let latency_us = req.enqueued_at.elapsed().as_micros() as u64;
    ReadyResult {
        epoch: req.epoch,
        key: req.key,
        data: AtlasRegionData {
            key: req.key,
            generation_version: gen_ver,
            cells,
            edit_revision: rev,
        },
        recovered_prev,
        latency_us,
    }
}

fn atlas_worker_loop(
    state: Arc<(Mutex<AsyncPoolState>, Condvar)>,
    backend: Arc<dyn AtlasStorageBackend>,
    seed: u64,
    gen_ver: u32,
) {
    loop {
        let req = {
            let mut g = match state.0.lock() {
                Ok(g) => g,
                Err(_) => return,
            };
            while g.queue.is_empty() && !g.shutdown {
                g = match state.1.wait(g) {
                    Ok(g) => g,
                    Err(_) => return,
                };
            }
            if g.shutdown {
                return;
            }
            let r = g.queue.pop_front();
            if let Some(ref item) = r {
                if item.epoch < g.min_epoch {
                    continue;
                }
            }
            r
        };
        if let Some(item) = req {
            let res = load_or_generate_region(seed, gen_ver, item, &*backend, None);
            if let Ok(mut g) = state.0.lock() {
                if item.epoch >= g.min_epoch {
                    g.ready.push_back(res);
                }
            }
        }
    }
}
