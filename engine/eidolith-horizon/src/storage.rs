//! Transactional multi-region checkpoint store (`EHS1`).
//!
//! Layout under `<root>/<world_namespace>/`:
//! - `STORE_META`  (48 bytes): immutable identity binding world ID, seed, size, profile, gen_ver.
//! - `CURRENT`     (20 bytes): atomically replaced commit marker (`EHCR`, rev, root_crc, root_len).
//! - `roots/rev_<rev:016x>.ehroot`: immutable checksummed index mapping `RegionCoord -> PageRef`.
//! - `pages/r_<rx>_<ry>_g<gen:016x>.ehpg`: immutable generation-addressed page blobs.
//! - `writer.lock`: exclusive writer ownership marker (PID + monotonic token).
//!
//! On startup, `open` reads only `STORE_META`, `CURRENT`, and the single active
//! root file (3 files total) — never walks `pages/` or reads edit blobs eagerly.
//!
//! Durability notes:
//! - Files are written, synced via `sync_all()`, closed, then published via atomic rename.
//! - Parent directory sync is performed on Unix (and best-effort on Windows where
//!   directory handle sync may return `PermissionDenied`/`Unsupported`).
//! - If directory sync fails *after* `CURRENT` is replaced, commit returns
//!   `CommitOutcome::AmbiguousReconcileNeeded` so callers reopen and reconcile
//!   actual durable state rather than assuming success or failure.

use crate::codec::{crc32_ieee, EditPage};
use crate::coords::RegionCoord;
use crate::error::{HorizonError, Result};
use eidolith::genesis::Size;
use eidolith::worldforge::{Profile, WorldKey};
use std::collections::{BTreeMap, BTreeSet};
use std::fs::{self, File, OpenOptions};
use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};

pub const STORE_MAGIC: &[u8; 4] = b"EHS1";
pub const STORE_FORMAT_VERSION: u16 = 1;
pub const STORE_META_LEN: usize = 48;

pub const CURRENT_MAGIC: &[u8; 4] = b"EHCR";
pub const CURRENT_LEN: usize = 20;

pub const ROOT_MAGIC: &[u8; 4] = b"EHRT";
pub const ROOT_HEADER_LEN: usize = 36;
pub const ROOT_ENTRY_LEN: usize = 28; // rx(4)+ry(4)+gen(8)+byte_len(4)+edit_count(4)+crc(4)

/// Reference to an immutable generation-addressed page blob.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct PageRef {
    pub generation: u64,
    pub byte_len: u32,
    pub edit_count: u32,
    pub crc32: u32,
}

/// Decoded versioned root manifest for one coherent checkpoint revision.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct RootManifest {
    pub revision: u64,
    pub next_gen: u64,
    pub total_distinct_edits: u64,
    pub pages: BTreeMap<RegionCoord, PageRef>,
}

impl RootManifest {
    pub fn empty() -> Self {
        Self {
            revision: 0,
            next_gen: 1,
            total_distinct_edits: 0,
            pages: BTreeMap::new(),
        }
    }

    pub fn encode(&self) -> Vec<u8> {
        let mut body = Vec::with_capacity(self.pages.len() * ROOT_ENTRY_LEN);
        for (&coord, pref) in &self.pages {
            body.extend_from_slice(&coord.x.to_le_bytes());
            body.extend_from_slice(&coord.y.to_le_bytes());
            body.extend_from_slice(&pref.generation.to_le_bytes());
            body.extend_from_slice(&pref.byte_len.to_le_bytes());
            body.extend_from_slice(&pref.edit_count.to_le_bytes());
            body.extend_from_slice(&pref.crc32.to_le_bytes());
        }
        let crc = crc32_ieee(&body);
        let mut out = Vec::with_capacity(ROOT_HEADER_LEN + body.len());
        out.extend_from_slice(ROOT_MAGIC);
        out.extend_from_slice(&STORE_FORMAT_VERSION.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes());
        out.extend_from_slice(&self.revision.to_le_bytes());
        out.extend_from_slice(&self.next_gen.to_le_bytes());
        out.extend_from_slice(&(self.pages.len() as u32).to_le_bytes());
        out.extend_from_slice(&crc.to_le_bytes());
        out.extend_from_slice(&(body.len() as u32).to_le_bytes());
        debug_assert_eq!(out.len(), ROOT_HEADER_LEN);
        out.extend_from_slice(&body);
        out
    }

    pub fn decode(expected_rev: Option<u64>, bytes: &[u8]) -> Result<Self> {
        let corrupt = |detail: String| HorizonError::CorruptData {
            region: None,
            expected_rev,
            detail,
        };
        if bytes.len() < ROOT_HEADER_LEN {
            return Err(corrupt("root file shorter than header".into()));
        }
        if &bytes[..4] != ROOT_MAGIC {
            return Err(corrupt("foreign root magic".into()));
        }
        let ver = u16::from_le_bytes([bytes[4], bytes[5]]);
        if ver != STORE_FORMAT_VERSION {
            return Err(HorizonError::BadVersion {
                expected: STORE_FORMAT_VERSION,
                found: ver,
            });
        }
        let revision = u64::from_le_bytes(bytes[8..16].try_into().unwrap());
        if let Some(exp) = expected_rev {
            if revision != exp {
                return Err(corrupt(format!("root rev {revision} != expected {exp}")));
            }
        }
        let next_gen = u64::from_le_bytes(bytes[16..24].try_into().unwrap());
        let count = u32::from_le_bytes(bytes[24..28].try_into().unwrap()) as usize;
        let expected_crc = u32::from_le_bytes(bytes[28..32].try_into().unwrap());
        let body_len = u32::from_le_bytes(bytes[32..36].try_into().unwrap()) as usize;
        if count > 4_000_000 {
            return Err(corrupt(format!("root entry count {count} exceeds sanity limit")));
        }
        let expected_body_len = count
            .checked_mul(ROOT_ENTRY_LEN)
            .ok_or_else(|| corrupt("root body length overflow".into()))?;
        if body_len != expected_body_len || bytes.len() != ROOT_HEADER_LEN.saturating_add(body_len)
        {
            return Err(corrupt("root length mismatch".into()));
        }
        let body = &bytes[ROOT_HEADER_LEN..];
        let actual_crc = crc32_ieee(body);
        if actual_crc != expected_crc {
            return Err(corrupt(format!(
                "root CRC mismatch: got {actual_crc:#010x}, expected {expected_crc:#010x}"
            )));
        }
        let mut pages = BTreeMap::new();
        let mut total_distinct_edits = 0u64;
        let mut prev: Option<RegionCoord> = None;
        for chunk in body.chunks_exact(ROOT_ENTRY_LEN) {
            let rx = i32::from_le_bytes(chunk[0..4].try_into().unwrap());
            let ry = i32::from_le_bytes(chunk[4..8].try_into().unwrap());
            let coord = RegionCoord { x: rx, y: ry };
            if prev.is_some_and(|p| coord <= p) {
                return Err(corrupt("duplicate or unsorted region entry in root".into()));
            }
            prev = Some(coord);
            let generation = u64::from_le_bytes(chunk[8..16].try_into().unwrap());
            let byte_len = u32::from_le_bytes(chunk[16..20].try_into().unwrap());
            let edit_count = u32::from_le_bytes(chunk[20..24].try_into().unwrap());
            let crc32 = u32::from_le_bytes(chunk[24..28].try_into().unwrap());
            total_distinct_edits = total_distinct_edits.saturating_add(u64::from(edit_count));
            pages.insert(
                coord,
                PageRef {
                    generation,
                    byte_len,
                    edit_count,
                    crc32,
                },
            );
        }
        Ok(Self {
            revision,
            next_gen,
            total_distinct_edits,
            pages,
        })
    }
}

/// Fault injection points for crash-recovery and I/O failure tests.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum FaultPoint {
    AfterPageWrite,
    BeforePageSync,
    AfterPageSync,
    DuringIndexWrite,
    BeforeRootPublish,
    AfterRootPublish,
    AtDirSync,
    DuringGc,
    AfterReceipt,
}

/// Simulated failure behavior attached to a `FaultPoint`.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum FaultMode {
    None,
    ShortWrite,
    StorageFull,
    PermissionDenied,
    UnexpectedIo,
    AmbiguousDirSync,
    /// Terminate the process immediately with exit code 99 (for child-process kill tests).
    CrashExit,
}

/// Pluggable storage backend allowing deterministic fault injection without
/// modifying production store logic or filling real disks.
pub trait StorageBackend: Send + Sync {
    fn write_synced(&self, path: &Path, data: &[u8]) -> io::Result<()>;
    fn read_file(&self, path: &Path) -> io::Result<Option<Vec<u8>>>;
    fn rename_atomic(&self, from: &Path, to: &Path) -> io::Result<()>;
    fn remove_file(&self, path: &Path) -> io::Result<()>;
    fn create_dir_all(&self, path: &Path) -> io::Result<()>;
    fn list_dir(&self, path: &Path) -> io::Result<Vec<String>>;
    fn sync_dir(&self, path: &Path) -> io::Result<()>;
    fn on_fault_point(&self, _point: FaultPoint) -> io::Result<()> {
        Ok(())
    }
    fn files_opened(&self) -> u64;
    fn bytes_written(&self) -> u64;
    fn bytes_read(&self) -> u64;
    fn reset_counters(&self);
}

/// Standard filesystem backend supporting Windows (NTFS) and Unix (POSIX).
#[derive(Default)]
pub struct FsBackend {
    files_opened: AtomicU64,
    bytes_written: AtomicU64,
    bytes_read: AtomicU64,
}

impl FsBackend {
    pub fn new() -> Self {
        Self::default()
    }
}

impl StorageBackend for FsBackend {
    fn write_synced(&self, path: &Path, data: &[u8]) -> io::Result<()> {
        let mut file = OpenOptions::new()
            .create(true)
            .truncate(true)
            .write(true)
            .open(path)?;
        file.write_all(data)?;
        file.sync_all()?;
        self.bytes_written
            .fetch_add(data.len() as u64, Ordering::Relaxed);
        Ok(())
    }

    fn read_file(&self, path: &Path) -> io::Result<Option<Vec<u8>>> {
        let mut file = match File::open(path) {
            Ok(f) => f,
            Err(e) if e.kind() == io::ErrorKind::NotFound => return Ok(None),
            Err(e) => return Err(e),
        };
        self.files_opened.fetch_add(1, Ordering::Relaxed);
        let mut buf = Vec::new();
        file.read_to_end(&mut buf)?;
        self.bytes_read
            .fetch_add(buf.len() as u64, Ordering::Relaxed);
        Ok(Some(buf))
    }

    fn rename_atomic(&self, from: &Path, to: &Path) -> io::Result<()> {
        // On Unix this calls rename(2); on Windows Rust's std calls MoveFileExW
        // with MOVEFILE_REPLACE_EXISTING.
        fs::rename(from, to)
    }

    fn remove_file(&self, path: &Path) -> io::Result<()> {
        match fs::remove_file(path) {
            Ok(()) => Ok(()),
            Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(()),
            Err(e) => Err(e),
        }
    }

    fn create_dir_all(&self, path: &Path) -> io::Result<()> {
        fs::create_dir_all(path)
    }

    fn list_dir(&self, path: &Path) -> io::Result<Vec<String>> {
        let mut names = Vec::new();
        match fs::read_dir(path) {
            Ok(iter) => {
                for entry in iter {
                    let entry = entry?;
                    if let Some(name) = entry.file_name().to_str() {
                        names.push(name.to_owned());
                    }
                }
            }
            Err(e) if e.kind() == io::ErrorKind::NotFound => return Ok(names),
            Err(e) => return Err(e),
        }
        names.sort();
        Ok(names)
    }

    fn sync_dir(&self, path: &Path) -> io::Result<()> {
        #[cfg(unix)]
        {
            File::open(path)?.sync_all()
        }
        #[cfg(not(unix))]
        {
            // NTFS directory handle sync is not supported via std::fs::File::open
            // without platform-specific APIs; treat as documented no-op here while
            // individual file sync_all() flushes data and metadata on NTFS.
            let _ = path;
            Ok(())
        }
    }

    fn files_opened(&self) -> u64 {
        self.files_opened.load(Ordering::Relaxed)
    }

    fn bytes_written(&self) -> u64 {
        self.bytes_written.load(Ordering::Relaxed)
    }

    fn bytes_read(&self) -> u64 {
        self.bytes_read.load(Ordering::Relaxed)
    }

    fn reset_counters(&self) {
        self.files_opened.store(0, Ordering::Relaxed);
        self.bytes_written.store(0, Ordering::Relaxed);
        self.bytes_read.store(0, Ordering::Relaxed);
    }
}

/// Fault-injecting wrapper around `FsBackend` for deterministic failure tests.
pub struct FaultInjectingBackend {
    inner: FsBackend,
    armed: Mutex<Option<(FaultPoint, FaultMode, usize)>>,
    triggered: AtomicU64,
}

impl FaultInjectingBackend {
    pub fn new() -> Self {
        Self {
            inner: FsBackend::new(),
            armed: Mutex::new(None),
            triggered: AtomicU64::new(0),
        }
    }

    /// Arm a one-shot fault on the `skip`-th occurrence of `point`.
    pub fn arm(&self, point: FaultPoint, mode: FaultMode, skip: usize) {
        *self.armed.lock().unwrap() = Some((point, mode, skip));
    }

    pub fn clear(&self) {
        *self.armed.lock().unwrap() = None;
    }

    pub fn triggered_count(&self) -> u64 {
        self.triggered.load(Ordering::Relaxed)
    }

    fn check(&self, point: FaultPoint) -> io::Result<()> {
        let mode = {
            let mut guard = self.armed.lock().unwrap();
            match *guard {
                Some((p, m, 0)) if p == point => {
                    *guard = None;
                    m
                }
                Some((p, m, n)) if p == point => {
                    *guard = Some((p, m, n - 1));
                    FaultMode::None
                }
                _ => FaultMode::None,
            }
        };
        if mode != FaultMode::None {
            self.triggered.fetch_add(1, Ordering::Relaxed);
        }
        match mode {
            FaultMode::None => Ok(()),
            FaultMode::ShortWrite => Err(io::Error::new(
                io::ErrorKind::WriteZero,
                "injected short write",
            )),
            FaultMode::StorageFull => Err(io::Error::new(
                io::ErrorKind::Other,
                "injected storage full (ENOSPC)",
            )),
            FaultMode::PermissionDenied => Err(io::Error::new(
                io::ErrorKind::PermissionDenied,
                "injected permission denied",
            )),
            FaultMode::UnexpectedIo => Err(io::Error::new(
                io::ErrorKind::Other,
                "injected unexpected I/O failure",
            )),
            FaultMode::AmbiguousDirSync => Err(io::Error::new(
                io::ErrorKind::Other,
                "injected directory sync error after publish",
            )),
            FaultMode::CrashExit => std::process::exit(99),
        }
    }
}

impl Default for FaultInjectingBackend {
    fn default() -> Self {
        Self::new()
    }
}

impl StorageBackend for FaultInjectingBackend {
    fn write_synced(&self, path: &Path, data: &[u8]) -> io::Result<()> {
        let is_page = path.extension().and_then(|e| e.to_str()) == Some("ehpg");
        let is_root = path.extension().and_then(|e| e.to_str()) == Some("ehroot");
        if is_root {
            self.check(FaultPoint::DuringIndexWrite)?;
        }
        let armed_short = {
            let guard = self.armed.lock().unwrap();
            matches!(*guard, Some((FaultPoint::AfterPageWrite, FaultMode::ShortWrite, 0)))
        };
        if is_page && armed_short {
            let half = data.len() / 2;
            let _ = self.inner.write_synced(path, &data[..half]);
            return self.check(FaultPoint::AfterPageWrite);
        }
        if is_page {
            self.check(FaultPoint::BeforePageSync)?;
        }
        self.inner.write_synced(path, data)?;
        if is_page {
            self.check(FaultPoint::AfterPageWrite)?;
            self.check(FaultPoint::AfterPageSync)?;
        }
        Ok(())
    }

    fn read_file(&self, path: &Path) -> io::Result<Option<Vec<u8>>> {
        self.inner.read_file(path)
    }

    fn rename_atomic(&self, from: &Path, to: &Path) -> io::Result<()> {
        let is_current = to.file_name().and_then(|n| n.to_str()) == Some("CURRENT");
        if is_current {
            self.check(FaultPoint::BeforeRootPublish)?;
        }
        self.inner.rename_atomic(from, to)?;
        if is_current {
            self.check(FaultPoint::AfterRootPublish)?;
        }
        Ok(())
    }

    fn remove_file(&self, path: &Path) -> io::Result<()> {
        self.check(FaultPoint::DuringGc)?;
        self.inner.remove_file(path)
    }

    fn create_dir_all(&self, path: &Path) -> io::Result<()> {
        self.inner.create_dir_all(path)
    }

    fn list_dir(&self, path: &Path) -> io::Result<Vec<String>> {
        self.inner.list_dir(path)
    }

    fn sync_dir(&self, path: &Path) -> io::Result<()> {
        self.check(FaultPoint::AtDirSync)?;
        self.inner.sync_dir(path)
    }

    fn on_fault_point(&self, point: FaultPoint) -> io::Result<()> {
        self.check(point)
    }

    fn files_opened(&self) -> u64 {
        self.inner.files_opened()
    }

    fn bytes_written(&self) -> u64 {
        self.inner.bytes_written()
    }

    fn bytes_read(&self) -> u64 {
        self.inner.bytes_read()
    }

    fn reset_counters(&self) {
        self.inner.reset_counters();
    }
}

/// Receipt returned after a checkpoint attempt.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct CheckpointReceipt {
    pub revision: u64,
    pub pages_written: usize,
    pub bytes_written: u64,
    pub total_pages: usize,
    pub total_distinct_edits: u64,
}

/// Outcome of a transactional checkpoint commit.
#[derive(Clone, Debug, Eq, PartialEq)]
pub enum CommitOutcome {
    Confirmed(CheckpointReceipt),
    /// Publication (`CURRENT` rename) may have succeeded, but the subsequent
    /// directory sync failed. Caller MUST reopen and reconcile before retrying.
    AmbiguousReconcileNeeded {
        revision: u64,
        detail: String,
    },
}

/// Report produced by incremental garbage collection.
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct GcReport {
    pub pages_removed: usize,
    pub roots_removed: usize,
    pub remaining_candidates: usize,
}

/// Transactional multi-region store handle.
pub struct PagedStore {
    world_dir: PathBuf,
    world: WorldKey,
    profile: Profile,
    backend: Arc<dyn StorageBackend>,
    manifest: RootManifest,
    /// Optional history of recent committed roots kept alive against GC.
    history_manifests: Vec<RootManifest>,
    max_history: usize,
    lock_held: bool,
    read_only: bool,
    _lock_token: u64,
}

static NEXT_LOCK_TOKEN: AtomicU64 = AtomicU64::new(1);

impl PagedStore {
    /// Compute the deterministic directory namespace for `(world, profile)`.
    pub fn world_namespace(world: WorldKey, profile: Profile) -> String {
        let mut s = String::from("ehs1-");
        for b in world.id {
            s.push_str(&format!("{b:02x}"));
        }
        s.push_str(&format!(
            "-s{:016x}-p{}-sz{}",
            world.seed as u64, profile as u16, world.size as u8
        ));
        s
    }

    /// Open or create a writable transactional store under `root`.
    /// On reopen, reads ONLY `STORE_META`, `CURRENT`, and the single active root.
    pub fn open(
        root: impl AsRef<Path>,
        world: WorldKey,
        profile: Profile,
        backend: Arc<dyn StorageBackend>,
    ) -> Result<Self> {
        Self::open_internal(root, world, profile, backend, false, false)
    }

    /// Open with explicit stale-lock recovery (caller asserts prior writer crashed).
    pub fn open_recover_lock(
        root: impl AsRef<Path>,
        world: WorldKey,
        profile: Profile,
        backend: Arc<dyn StorageBackend>,
    ) -> Result<Self> {
        Self::open_internal(root, world, profile, backend, false, true)
    }

    /// Open read-only without acquiring `writer.lock` or modifying any file.
    pub fn open_read_only(
        root: impl AsRef<Path>,
        world: WorldKey,
        profile: Profile,
        backend: Arc<dyn StorageBackend>,
    ) -> Result<Self> {
        Self::open_internal(root, world, profile, backend, true, false)
    }

    fn open_internal(
        root: impl AsRef<Path>,
        world: WorldKey,
        profile: Profile,
        backend: Arc<dyn StorageBackend>,
        read_only: bool,
        recover_stale_lock: bool,
    ) -> Result<Self> {
        if world.id == [0; 16] {
            return Err(HorizonError::InvalidInput("world id must be nonzero"));
        }
        let world_dir = root.as_ref().join(Self::world_namespace(world, profile));
        let meta_path = world_dir.join("STORE_META");
        let current_path = world_dir.join("CURRENT");
        let lock_path = world_dir.join("writer.lock");

        let exists = backend
            .read_file(&meta_path)
            .map_err(|e| HorizonError::io("read STORE_META", e))?;

        let mut lock_held = false;
        let lock_token = NEXT_LOCK_TOKEN.fetch_add(1, Ordering::Relaxed);

        if exists.is_none() {
            if read_only {
                return Err(HorizonError::UnavailableStorage("store does not exist".into()));
            }
            backend
                .create_dir_all(&world_dir.join("pages"))
                .map_err(|e| HorizonError::io("create pages dir", e))?;
            backend
                .create_dir_all(&world_dir.join("roots"))
                .map_err(|e| HorizonError::io("create roots dir", e))?;
            Self::acquire_lock(&lock_path, lock_token, recover_stale_lock)?;
            lock_held = true;
            let meta = Self::encode_meta(world, profile);
            backend
                .write_synced(&meta_path, &meta)
                .map_err(|e| HorizonError::io("write STORE_META", e))?;
            let _ = backend.sync_dir(&world_dir);
            return Ok(Self {
                world_dir,
                world,
                profile,
                backend,
                manifest: RootManifest::empty(),
                history_manifests: Vec::new(),
                max_history: 2,
                lock_held,
                read_only,
                _lock_token: lock_token,
            });
        }

        let meta_bytes = exists.unwrap();
        Self::verify_meta(&meta_bytes, world, profile)?;

        if !read_only {
            Self::acquire_lock(&lock_path, lock_token, recover_stale_lock)?;
            lock_held = true;
        }

        // Lazy startup: read only CURRENT + the single active root file.
        let manifest = match backend
            .read_file(&current_path)
            .map_err(|e| HorizonError::io("read CURRENT", e))?
        {
            None => RootManifest::empty(),
            Some(cur_bytes) => {
                let (rev, root_crc, root_len) = Self::decode_current(&cur_bytes)?;
                let root_path = Self::root_path(&world_dir, rev);
                let root_bytes = backend
                    .read_file(&root_path)
                    .map_err(|e| HorizonError::io("read active root", e))?
                    .ok_or_else(|| HorizonError::CorruptData {
                        region: None,
                        expected_rev: Some(rev),
                        detail: "CURRENT references missing root file".into(),
                    })?;
                if root_bytes.len() != root_len as usize || crc32_ieee(&root_bytes) != root_crc {
                    return Err(HorizonError::CorruptData {
                        region: None,
                        expected_rev: Some(rev),
                        detail: "active root length or CRC mismatch vs CURRENT".into(),
                    });
                }
                RootManifest::decode(Some(rev), &root_bytes)?
            }
        };

        Ok(Self {
            world_dir,
            world,
            profile,
            backend,
            manifest,
            history_manifests: Vec::new(),
            max_history: 2,
            lock_held,
            read_only,
            _lock_token: lock_token,
        })
    }

    /// Return the direct path to this world's store directory.
    pub fn world_dir(&self) -> &Path {
        &self.world_dir
    }

    pub fn world(&self) -> WorldKey {
        self.world
    }

    pub fn profile(&self) -> Profile {
        self.profile
    }

    pub fn durable_revision(&self) -> u64 {
        self.manifest.revision
    }

    pub fn manifest(&self) -> &RootManifest {
        &self.manifest
    }

    pub fn history_revisions(&self) -> Vec<u64> {
        self.history_manifests.iter().map(|m| m.revision).collect()
    }

    pub fn set_max_history(&mut self, max_history: usize) {
        self.max_history = max_history.min(8);
    }

    /// Load a single region's edit page on demand. Missing region returns `Ok(None)`.
    pub fn load_page(&self, coord: RegionCoord) -> Result<Option<EditPage>> {
        self.load_page_from_manifest(&self.manifest, coord)
    }

    /// Load a region's edit page from a specific historical manifest snapshot.
    pub fn load_page_at_revision(&self, rev: u64, coord: RegionCoord) -> Result<Option<EditPage>> {
        if rev == self.manifest.revision {
            return self.load_page_from_manifest(&self.manifest, coord);
        }
        let Some(hist) = self.history_manifests.iter().find(|m| m.revision == rev) else {
            return Err(HorizonError::InvalidInput("requested history revision is not pinned"));
        };
        self.load_page_from_manifest(hist, coord)
    }

    fn load_page_from_manifest(
        &self,
        manifest: &RootManifest,
        coord: RegionCoord,
    ) -> Result<Option<EditPage>> {
        let Some(&pref) = manifest.pages.get(&coord) else {
            return Ok(None);
        };
        let path = Self::page_path(&self.world_dir, coord, pref.generation);
        let bytes = self
            .backend
            .read_file(&path)
            .map_err(|e| HorizonError::io("read page blob", e))?
            .ok_or_else(|| HorizonError::CorruptData {
                region: Some(coord),
                expected_rev: Some(manifest.revision),
                detail: format!("referenced page generation {} missing", pref.generation),
            })?;
        if bytes.len() != pref.byte_len as usize {
            return Err(HorizonError::CorruptData {
                region: Some(coord),
                expected_rev: Some(manifest.revision),
                detail: format!(
                    "page blob length {} != manifest {}",
                    bytes.len(),
                    pref.byte_len
                ),
            });
        }
        let actual_crc = crc32_ieee(&bytes);
        if actual_crc != pref.crc32 {
            return Err(HorizonError::CorruptData {
                region: Some(coord),
                expected_rev: Some(manifest.revision),
                detail: format!(
                    "page blob CRC {actual_crc:#010x} != manifest {:#010x}",
                    pref.crc32
                ),
            });
        }
        let (_, page) = EditPage::decode(self.world, self.profile, coord, None, &bytes)?;
        Ok(Some(page))
    }

    /// Commit a coherent multi-region checkpoint containing all dirty pages.
    /// Existing pages untouched by `dirty_pages` stay referenced by generation
    /// without being rewritten.
    pub fn commit_checkpoint(
        &mut self,
        dirty_pages: &[(RegionCoord, &EditPage)],
    ) -> Result<CommitOutcome> {
        if self.read_only {
            return Err(HorizonError::InvalidInput("cannot commit on read-only store"));
        }
        let new_rev = self
            .manifest
            .revision
            .checked_add(1)
            .ok_or(HorizonError::CapacityExceeded("revision counter exhausted"))?;
        let mut next_manifest = self.manifest.clone();
        next_manifest.revision = new_rev;

        let mut bytes_written = 0u64;
        let mut pages_written = 0usize;

        for &(coord, page) in dirty_pages {
            if page.is_empty() {
                if let Some(removed) = next_manifest.pages.remove(&coord) {
                    next_manifest.total_distinct_edits = next_manifest
                        .total_distinct_edits
                        .saturating_sub(u64::from(removed.edit_count));
                }
                continue;
            }
            let gen = next_manifest.next_gen;
            next_manifest.next_gen = next_manifest
                .next_gen
                .checked_add(1)
                .ok_or(HorizonError::CapacityExceeded("generation counter exhausted"))?;
            let blob = page.encode(self.world, self.profile, coord, new_rev)?;
            let crc = crc32_ieee(&blob);
            let path = Self::page_path(&self.world_dir, coord, gen);
            self.backend
                .write_synced(&path, &blob)
                .map_err(|e| HorizonError::io("write page blob", e))?;
            bytes_written += blob.len() as u64;
            pages_written += 1;

            let old_edits = next_manifest
                .pages
                .get(&coord)
                .map_or(0u64, |p| u64::from(p.edit_count));
            let new_edits = page.edit_count() as u64;
            next_manifest.total_distinct_edits = next_manifest
                .total_distinct_edits
                .saturating_sub(old_edits)
                .saturating_add(new_edits);

            next_manifest.pages.insert(
                coord,
                PageRef {
                    generation: gen,
                    byte_len: blob.len() as u32,
                    edit_count: page.edit_count() as u32,
                    crc32: crc,
                },
            );
        }

        // Write and sync immutable root manifest.
        let root_bytes = next_manifest.encode();
        let root_crc = crc32_ieee(&root_bytes);
        let root_path = Self::root_path(&self.world_dir, new_rev);
        self.backend
            .write_synced(&root_path, &root_bytes)
            .map_err(|e| HorizonError::io("write root manifest", e))?;
        bytes_written += root_bytes.len() as u64;

        // Write temp CURRENT and atomically replace CURRENT.
        let current_bytes = Self::encode_current(new_rev, root_crc, root_bytes.len() as u32);
        let current_tmp = self.world_dir.join(format!("CURRENT.tmp.{new_rev}"));
        let current_path = self.world_dir.join("CURRENT");
        self.backend
            .write_synced(&current_tmp, &current_bytes)
            .map_err(|e| HorizonError::io("write CURRENT tmp", e))?;
        bytes_written += current_bytes.len() as u64;
        self.backend
            .rename_atomic(&current_tmp, &current_path)
            .map_err(|e| HorizonError::io("publish CURRENT", e))?;

        // Directory sync after publication: failure here is ambiguous!
        if let Err(err) = self.backend.sync_dir(&self.world_dir) {
            return Ok(CommitOutcome::AmbiguousReconcileNeeded {
                revision: new_rev,
                detail: err.to_string(),
            });
        }

        // Optional post-receipt fault hook for child-process crash tests.
        let _ = self.backend.on_fault_point(FaultPoint::AfterReceipt);

        // Rotate old manifest into pinned history (bounded by max_history).
        if self.max_history > 0 && self.manifest.revision > 0 {
            let old = std::mem::replace(&mut self.manifest, next_manifest);
            self.history_manifests.push(old);
            while self.history_manifests.len() > self.max_history {
                self.history_manifests.remove(0);
            }
        } else {
            self.manifest = next_manifest;
        }

        Ok(CommitOutcome::Confirmed(CheckpointReceipt {
            revision: new_rev,
            pages_written,
            bytes_written,
            total_pages: self.manifest.pages.len(),
            total_distinct_edits: self.manifest.total_distinct_edits,
        }))
    }

    /// Incremental garbage collection removing up to `max_deletes` unreferenced
    /// page blobs and old root files NOT referenced by the active or pinned roots.
    pub fn collect_garbage(&self, max_deletes: usize) -> Result<GcReport> {
        if self.read_only || max_deletes == 0 {
            return Ok(GcReport::default());
        }
        let mut live_pages: BTreeSet<(i32, i32, u64)> = BTreeSet::new();
        let mut live_roots: BTreeSet<u64> = BTreeSet::new();

        live_roots.insert(self.manifest.revision);
        for (&c, p) in &self.manifest.pages {
            live_pages.insert((c.x, c.y, p.generation));
        }
        for hist in &self.history_manifests {
            live_roots.insert(hist.revision);
            for (&c, p) in &hist.pages {
                live_pages.insert((c.x, c.y, p.generation));
            }
        }

        let mut report = GcReport::default();
        let mut deletes_left = max_deletes;

        let pages_dir = self.world_dir.join("pages");
        let page_files = self
            .backend
            .list_dir(&pages_dir)
            .map_err(|e| HorizonError::io("list pages dir", e))?;
        for name in page_files {
            if let Some((rx, ry, gen)) = parse_page_filename(&name) {
                if !live_pages.contains(&(rx, ry, gen)) {
                    if deletes_left > 0 {
                        self.backend
                            .remove_file(&pages_dir.join(&name))
                            .map_err(|e| HorizonError::io("gc page", e))?;
                        deletes_left -= 1;
                        report.pages_removed += 1;
                    } else {
                        report.remaining_candidates += 1;
                    }
                }
            }
        }

        let roots_dir = self.world_dir.join("roots");
        let root_files = self
            .backend
            .list_dir(&roots_dir)
            .map_err(|e| HorizonError::io("list roots dir", e))?;
        for name in root_files {
            if let Some(rev) = parse_root_filename(&name) {
                if !live_roots.contains(&rev) {
                    if deletes_left > 0 {
                        self.backend
                            .remove_file(&roots_dir.join(&name))
                            .map_err(|e| HorizonError::io("gc root", e))?;
                        deletes_left -= 1;
                        report.roots_removed += 1;
                    } else {
                        report.remaining_candidates += 1;
                    }
                }
            }
        }

        Ok(report)
    }

    /// Compute the exact set of changed cells between the active durable root
    /// and the immediately preceding pinned root inside `bounds`.
    pub fn diff_last_two_checkpoints(&self) -> Result<Option<(u64, u64, Vec<RegionCoord>)>> {
        let Some(prev) = self.history_manifests.last() else {
            return Ok(None);
        };
        let mut changed_regions = Vec::new();
        let all_keys: BTreeSet<RegionCoord> = self
            .manifest
            .pages
            .keys()
            .chain(prev.pages.keys())
            .copied()
            .collect();
        for coord in all_keys {
            if self.manifest.pages.get(&coord) != prev.pages.get(&coord) {
                changed_regions.push(coord);
            }
        }
        Ok(Some((prev.revision, self.manifest.revision, changed_regions)))
    }

    pub fn backend(&self) -> &Arc<dyn StorageBackend> {
        &self.backend
    }

    pub fn release_lock(&mut self) {
        if self.lock_held {
            let lock_path = self.world_dir.join("writer.lock");
            let _ = self.backend.remove_file(&lock_path);
            self.lock_held = false;
        }
    }

    fn acquire_lock(lock_path: &Path, token: u64, recover_stale: bool) -> Result<()> {
        if recover_stale && lock_path.exists() {
            let _ = fs::remove_file(lock_path);
        }
        match OpenOptions::new().create_new(true).write(true).open(lock_path) {
            Ok(mut f) => {
                let contents = format!("pid={} token={}\n", std::process::id(), token);
                f.write_all(contents.as_bytes())
                    .map_err(|e| HorizonError::io("write lock", e))?;
                f.sync_all()
                    .map_err(|e| HorizonError::io("sync lock", e))?;
                Ok(())
            }
            Err(e) if e.kind() == io::ErrorKind::AlreadyExists => Err(HorizonError::ConflictingWriter),
            Err(e) => Err(HorizonError::io("acquire lock", e)),
        }
    }

    fn encode_meta(world: WorldKey, profile: Profile) -> [u8; STORE_META_LEN] {
        let mut out = [0u8; STORE_META_LEN];
        out[0..4].copy_from_slice(STORE_MAGIC);
        out[4..6].copy_from_slice(&STORE_FORMAT_VERSION.to_le_bytes());
        out[6..8].copy_from_slice(&(profile as u16).to_le_bytes());
        out[8..10].copy_from_slice(&eidolith::worldforge::GENERATOR_VERSION.to_le_bytes());
        out[10..26].copy_from_slice(&world.id);
        out[26..34].copy_from_slice(&world.seed.to_le_bytes());
        out[34] = world.size as u8;
        let crc = crc32_ieee(&out[..44]);
        out[44..48].copy_from_slice(&crc.to_le_bytes());
        out
    }

    fn verify_meta(bytes: &[u8], expected_world: WorldKey, expected_profile: Profile) -> Result<()> {
        if bytes.len() != STORE_META_LEN || &bytes[0..4] != STORE_MAGIC {
            return Err(HorizonError::CorruptData {
                region: None,
                expected_rev: None,
                detail: "invalid STORE_META magic or length".into(),
            });
        }
        let crc = u32::from_le_bytes(bytes[44..48].try_into().unwrap());
        if crc32_ieee(&bytes[..44]) != crc {
            return Err(HorizonError::CorruptData {
                region: None,
                expected_rev: None,
                detail: "STORE_META CRC mismatch".into(),
            });
        }
        let ver = u16::from_le_bytes([bytes[4], bytes[5]]);
        if ver != STORE_FORMAT_VERSION {
            return Err(HorizonError::BadVersion {
                expected: STORE_FORMAT_VERSION,
                found: ver,
            });
        }
        let prof = u16::from_le_bytes([bytes[6], bytes[7]]);
        if prof != expected_profile as u16 {
            return Err(HorizonError::UnsupportedGenerator(prof));
        }
        if bytes[10..26] != expected_world.id {
            return Err(HorizonError::WrongWorld);
        }
        let seed = i64::from_le_bytes(bytes[26..34].try_into().unwrap());
        if seed != expected_world.seed
            || Size::ALL.get(bytes[34] as usize).copied() != Some(expected_world.size)
        {
            return Err(HorizonError::WrongWorld);
        }
        Ok(())
    }

    fn encode_current(rev: u64, root_crc: u32, root_len: u32) -> [u8; CURRENT_LEN] {
        let mut out = [0u8; CURRENT_LEN];
        out[0..4].copy_from_slice(CURRENT_MAGIC);
        out[4..12].copy_from_slice(&rev.to_le_bytes());
        out[12..16].copy_from_slice(&root_crc.to_le_bytes());
        out[16..20].copy_from_slice(&root_len.to_le_bytes());
        out
    }

    fn decode_current(bytes: &[u8]) -> Result<(u64, u32, u32)> {
        if bytes.len() != CURRENT_LEN || &bytes[0..4] != CURRENT_MAGIC {
            return Err(HorizonError::CorruptData {
                region: None,
                expected_rev: None,
                detail: "invalid CURRENT marker".into(),
            });
        }
        let rev = u64::from_le_bytes(bytes[4..12].try_into().unwrap());
        let root_crc = u32::from_le_bytes(bytes[12..16].try_into().unwrap());
        let root_len = u32::from_le_bytes(bytes[16..20].try_into().unwrap());
        Ok((rev, root_crc, root_len))
    }

    pub fn page_path(world_dir: &Path, coord: RegionCoord, gen: u64) -> PathBuf {
        world_dir
            .join("pages")
            .join(format!("r_{}_{}_g{gen:016x}.ehpg", coord.x, coord.y))
    }

    pub fn root_path(world_dir: &Path, rev: u64) -> PathBuf {
        world_dir.join("roots").join(format!("rev_{rev:016x}.ehroot"))
    }
}

impl Drop for PagedStore {
    fn drop(&mut self) {
        self.release_lock();
    }
}

fn parse_page_filename(name: &str) -> Option<(i32, i32, u64)> {
    let body = name.strip_prefix("r_")?.strip_suffix(".ehpg")?;
    let (coords, gen_hex) = body.rsplit_once("_g")?;
    let (rx_s, ry_s) = coords.split_once('_')?;
    let rx: i32 = rx_s.parse().ok()?;
    let ry: i32 = ry_s.parse().ok()?;
    let gen = u64::from_str_radix(gen_hex, 16).ok()?;
    Some((rx, ry, gen))
}

fn parse_root_filename(name: &str) -> Option<u64> {
    let hex = name.strip_prefix("rev_")?.strip_suffix(".ehroot")?;
    u64::from_str_radix(hex, 16).ok()
}

/// Expose lock token helper for diagnostics/testing.
pub fn current_lock_token_count() -> u64 {
    NEXT_LOCK_TOKEN.load(Ordering::Relaxed)
}

/// Read-only helper returning total bytes stored inside `world_dir` on disk.
pub fn store_disk_bytes(world_dir: &Path) -> io::Result<u64> {
    let mut total = 0u64;
    for sub in [".", "pages", "roots"] {
        let p = if sub == "." {
            world_dir.to_path_buf()
        } else {
            world_dir.join(sub)
        };
        if let Ok(entries) = fs::read_dir(p) {
            for entry in entries.flatten() {
                if let Ok(meta) = entry.metadata() {
                    if meta.is_file() {
                        total += meta.len();
                    }
                }
            }
        }
    }
    Ok(total)
}
