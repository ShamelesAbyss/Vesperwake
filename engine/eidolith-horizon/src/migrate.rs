//! Historical `EWFG` migration, streamed `EHSA` v1 archive transport, and
//! read-only recovery inspection.
//!
//! - Import reads a source snapshot through `WorldSession::reopen_with_profile`,
//!   preserves source bytes untouched, stages into a temp directory, and
//!   publishes atomically so interrupted imports never corrupt or pose as live.
//! - Export refuses oversized worlds before touching the destination path.
//! - RecoveryInspector defaults to strictly read-only, supports quick and full
//!   verification modes with progress callbacks and cancellation, and NEVER
//!   silently replaces damaged pages with pristine terrain.

use crate::codec::{crc32_ieee, matter_from_wire, matter_to_wire, EditPage, TilePayload};
use crate::coords::{region_local_to_tile, tile_to_region_local, RegionCoord};
use crate::error::{HorizonError, Result};
use crate::storage::{PagedStore, StorageBackend};
use eidolith::chunk::CHUNK_SIDE;
use eidolith::genesis::{Matter, Size};
use eidolith::worldforge::{Profile, WorldKey, WorldSession, MAX_EDITS};
use std::collections::BTreeMap;
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::Path;
use std::sync::Arc;

pub const ARCHIVE_MAGIC: &[u8; 4] = b"EHSA";
pub const ARCHIVE_VERSION: u16 = 1;

/// Summary returned after importing a historical `EWFG` snapshot.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct ImportReport {
    pub world: WorldKey,
    pub profile: Profile,
    pub edits_imported: usize,
    pub regions_written: usize,
    pub durable_revision: u64,
    pub skipped_already_imported: bool,
}

/// Summary returned after exporting a world to `EWFG` or `EHSA`.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct ExportReport {
    pub edits_exported: u64,
    pub regions_exported: usize,
    pub bytes_written: u64,
}

/// Diagnostic finding emitted by `RecoveryInspector`.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct InspectionIssue {
    pub region: Option<RegionCoord>,
    pub expected_revision: Option<u64>,
    pub detail: String,
}

/// Report returned by `RecoveryInspector::inspect`.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct InspectionReport {
    pub store_version: u16,
    pub world: WorldKey,
    pub profile: Profile,
    pub active_revision: u64,
    pub referenced_pages: usize,
    pub verified_pages: usize,
    pub total_distinct_edits: u64,
    pub issues: Vec<InspectionIssue>,
    pub cancelled: bool,
}

impl InspectionReport {
    pub fn is_healthy(&self) -> bool {
        self.issues.is_empty() && !self.cancelled
    }
}

/// Import a historical `EWFG` snapshot into a fresh `EHS1` paged store.
///
/// The caller must supply the expected `world` and `profile` explicitly — this
/// importer never guesses or upgrades to a newer generator. Repeating a
/// completed import is idempotent and will not double-apply edits.
pub fn import_ewfg_snapshot(
    dest_root: impl AsRef<Path>,
    world: WorldKey,
    profile: Profile,
    ewfg_bytes: &[u8],
    backend: Arc<dyn StorageBackend>,
) -> Result<ImportReport> {
    // Reject ambiguous/foreign snapshots strictly through existing WorldSession decoder.
    let session = WorldSession::reopen_with_profile(world, 4, MAX_EDITS, profile, ewfg_bytes)
        .map_err(|e| HorizonError::CorruptData {
            region: None,
            expected_rev: None,
            detail: format!("EWFG decode rejected: {e:?}"),
        })?;
    let canonical = session.snapshot();
    if canonical.len() < 31 + 19 {
        return Err(HorizonError::CorruptData {
            region: None,
            expected_rev: None,
            detail: "EWFG body truncated".into(),
        });
    }
    let body = &canonical[31..];
    let count = u32::from_le_bytes(body[15..19].try_into().unwrap()) as usize;
    if body.len() != 19 + count * 11 {
        return Err(HorizonError::CorruptData {
            region: None,
            expected_rev: None,
            detail: "EWFG record count mismatch".into(),
        });
    }

    // Check if already imported idempotently.
    if let Ok(existing) = PagedStore::open_read_only(&dest_root, world, profile, Arc::clone(&backend))
    {
        if existing.durable_revision() >= 1 && existing.manifest().total_distinct_edits == count as u64
        {
            return Ok(ImportReport {
                world,
                profile,
                edits_imported: count,
                regions_written: existing.manifest().pages.len(),
                durable_revision: existing.durable_revision(),
                skipped_already_imported: true,
            });
        }
    }

    // Group records by RegionCoord.
    let mut pages: BTreeMap<RegionCoord, EditPage> = BTreeMap::new();
    for rec in body[19..].chunks_exact(11) {
        let cx = i32::from_le_bytes(rec[0..4].try_into().unwrap());
        let cy = i32::from_le_bytes(rec[4..8].try_into().unwrap());
        let local = u16::from_le_bytes([rec[8], rec[9]]);
        let wire = rec[10];
        let matter = matter_from_wire(wire).map_err(|m| HorizonError::CorruptData {
            region: None,
            expected_rev: None,
            detail: m.into(),
        })?;
        let tx = cx * CHUNK_SIDE + i32::from(local) % CHUNK_SIDE;
        let ty = cy * CHUNK_SIDE + i32::from(local) / CHUNK_SIDE;
        let (region, ridx) = tile_to_region_local(tx, ty);
        let baseline = base_matter(world, profile, tx, ty)?;
        let page = pages.entry(region).or_default();
        page.set_matter(ridx, matter, baseline);
    }

    let mut store = PagedStore::open(&dest_root, world, profile, backend)?;
    let dirty_refs: Vec<(RegionCoord, &EditPage)> = pages.iter().map(|(&c, p)| (c, p)).collect();
    let outcome = store.commit_checkpoint(&dirty_refs)?;
    match outcome {
        crate::storage::CommitOutcome::Confirmed(receipt) => Ok(ImportReport {
            world,
            profile,
            edits_imported: count,
            regions_written: receipt.pages_written,
            durable_revision: receipt.revision,
            skipped_already_imported: false,
        }),
        crate::storage::CommitOutcome::AmbiguousReconcileNeeded { revision, detail } => {
            Err(HorizonError::AmbiguousCommit { rev: revision, detail })
        }
    }
}

/// Export a paged store to a historical `EWFG` snapshot if it fits within
/// `MAX_EDITS` (262,144). Refuses oversized worlds BEFORE creating/writing `dest`.
pub fn export_ewfg_snapshot(store: &PagedStore, dest: impl AsRef<Path>) -> Result<ExportReport> {
    let total_edits = store.manifest().total_distinct_edits;
    if total_edits > MAX_EDITS as u64 {
        return Err(HorizonError::CapacityExceeded(
            "world exceeds EWFG MAX_EDITS (262,144); use streamed EHSA archive instead",
        ));
    }
    let world = store.world();
    let profile = store.profile();
    let mut records: BTreeMap<(i32, i32, u16), Matter> = BTreeMap::new();
    let mut regions_exported = 0usize;

    for &coord in store.manifest().pages.keys() {
        let Some(page) = store.load_page(coord)? else {
            continue;
        };
        regions_exported += 1;
        for (local_idx, matter) in page.iter_edits() {
            let tile = region_local_to_tile(coord, local_idx)?;
            let (chunk, c_idx) = crate::coords::tile_to_chunk_local(tile.x, tile.y);
            records.insert((chunk.x, chunk.y, c_idx), matter);
        }
    }
    if records.len() > MAX_EDITS {
        return Err(HorizonError::CapacityExceeded("edit count exceeds EWFG limit"));
    }

    let mut out = Vec::with_capacity(31 + 19 + records.len() * 11);
    out.extend_from_slice(b"EWFG");
    out.extend_from_slice(&(profile as u16).to_le_bytes());
    out.extend_from_slice(&world.id);
    out.extend_from_slice(&world.seed.to_le_bytes());
    out.push(world.size as u8);
    out.extend_from_slice(b"GENS");
    out.extend_from_slice(&eidolith::genesis::VERSION.to_le_bytes());
    out.push(world.size as u8);
    out.extend_from_slice(&world.seed.to_le_bytes());
    out.extend_from_slice(&(records.len() as u32).to_le_bytes());
    for (&(cx, cy, idx), &matter) in &records {
        out.extend_from_slice(&cx.to_le_bytes());
        out.extend_from_slice(&cy.to_le_bytes());
        out.extend_from_slice(&idx.to_le_bytes());
        out.push(matter_to_wire(matter)?);
    }

    // Validate through the original decoder before publishing atomically.
    WorldSession::reopen_with_profile(world, 4, MAX_EDITS, profile, &out).map_err(|e| {
        HorizonError::CorruptData {
            region: None,
            expected_rev: Some(store.durable_revision()),
            detail: format!("exported EWFG failed round-trip check: {e:?}"),
        }
    })?;

    let dest_path = dest.as_ref();
    let tmp_path = dest_path.with_extension("ewfg.tmp");
    let mut f = File::create(&tmp_path).map_err(|e| HorizonError::io("create ewfg tmp", e))?;
    f.write_all(&out)
        .map_err(|e| HorizonError::io("write ewfg tmp", e))?;
    f.sync_all()
        .map_err(|e| HorizonError::io("sync ewfg tmp", e))?;
    drop(f);
    fs::rename(&tmp_path, dest_path).map_err(|e| HorizonError::io("publish ewfg", e))?;

    Ok(ExportReport {
        edits_exported: records.len() as u64,
        regions_exported,
        bytes_written: out.len() as u64,
    })
}

/// Export a world of ANY size as a versioned, streamed `EHSA` v1 archive.
pub fn export_streamed_archive(store: &PagedStore, dest: impl AsRef<Path>) -> Result<ExportReport> {
    let dest_path = dest.as_ref();
    let tmp_path = dest_path.with_extension("ehsa.tmp");
    let mut f = File::create(&tmp_path).map_err(|e| HorizonError::io("create ehsa tmp", e))?;

    let world = store.world();
    let profile = store.profile();
    let region_count = store.manifest().pages.len() as u32;
    let mut header = [0u8; 44];
    header[0..4].copy_from_slice(ARCHIVE_MAGIC);
    header[4..6].copy_from_slice(&ARCHIVE_VERSION.to_le_bytes());
    header[6..8].copy_from_slice(&(profile as u16).to_le_bytes());
    header[8..24].copy_from_slice(&world.id);
    header[24..32].copy_from_slice(&world.seed.to_le_bytes());
    header[32] = world.size as u8;
    header[36..44].copy_from_slice(&store.durable_revision().to_le_bytes());
    f.write_all(&header)
        .map_err(|e| HorizonError::io("write ehsa header", e))?;
    f.write_all(&region_count.to_le_bytes())
        .map_err(|e| HorizonError::io("write ehsa region count", e))?;
    let mut bytes_written = 48u64;
    let mut edits_exported = 0u64;

    for &coord in store.manifest().pages.keys() {
        let Some(page) = store.load_page(coord)? else {
            continue;
        };
        edits_exported += page.edit_count() as u64;
        let blob = page.encode(world, profile, coord, store.durable_revision())?;
        let crc = crc32_ieee(&blob);
        f.write_all(&coord.x.to_le_bytes())
            .map_err(|e| HorizonError::io("write ehsa rx", e))?;
        f.write_all(&coord.y.to_le_bytes())
            .map_err(|e| HorizonError::io("write ehsa ry", e))?;
        f.write_all(&(blob.len() as u32).to_le_bytes())
            .map_err(|e| HorizonError::io("write ehsa len", e))?;
        f.write_all(&crc.to_le_bytes())
            .map_err(|e| HorizonError::io("write ehsa crc", e))?;
        f.write_all(&blob)
            .map_err(|e| HorizonError::io("write ehsa blob", e))?;
        bytes_written += 16 + blob.len() as u64;
    }
    f.sync_all()
        .map_err(|e| HorizonError::io("sync ehsa tmp", e))?;
    drop(f);
    fs::rename(&tmp_path, dest_path).map_err(|e| HorizonError::io("publish ehsa", e))?;

    Ok(ExportReport {
        edits_exported,
        regions_exported: region_count as usize,
        bytes_written,
    })
}

/// Import a streamed `EHSA` v1 archive into a fresh paged store.
pub fn import_streamed_archive(
    archive_path: impl AsRef<Path>,
    dest_root: impl AsRef<Path>,
    backend: Arc<dyn StorageBackend>,
) -> Result<ImportReport> {
    let mut f = File::open(archive_path.as_ref()).map_err(|e| HorizonError::io("open ehsa", e))?;
    let mut header = [0u8; 48];
    f.read_exact(&mut header)
        .map_err(|e| HorizonError::io("read ehsa header", e))?;
    if &header[0..4] != ARCHIVE_MAGIC {
        return Err(HorizonError::CorruptData {
            region: None,
            expected_rev: None,
            detail: "foreign EHSA magic".into(),
        });
    }
    let ver = u16::from_le_bytes([header[4], header[5]]);
    if ver != ARCHIVE_VERSION {
        return Err(HorizonError::BadVersion {
            expected: ARCHIVE_VERSION,
            found: ver,
        });
    }
    let prof_raw = u16::from_le_bytes([header[6], header[7]]);
    let profile = match prof_raw {
        1 => Profile::Classic,
        2 => Profile::Continental,
        other => return Err(HorizonError::UnsupportedGenerator(other)),
    };
    let mut id = [0u8; 16];
    id.copy_from_slice(&header[8..24]);
    let seed = i64::from_le_bytes(header[24..32].try_into().unwrap());
    let size = Size::ALL
        .get(header[32] as usize)
        .copied()
        .ok_or(HorizonError::InvalidInput("invalid world size in EHSA"))?;
    let world = WorldKey { id, seed, size };
    let region_count = u32::from_le_bytes(header[44..48].try_into().unwrap()) as usize;

    let mut pages = Vec::with_capacity(region_count.min(4096));
    let mut total_edits = 0usize;
    for _ in 0..region_count {
        let mut rh = [0u8; 16];
        f.read_exact(&mut rh)
            .map_err(|e| HorizonError::io("read ehsa record header", e))?;
        let rx = i32::from_le_bytes(rh[0..4].try_into().unwrap());
        let ry = i32::from_le_bytes(rh[4..8].try_into().unwrap());
        let len = u32::from_le_bytes(rh[8..12].try_into().unwrap()) as usize;
        let expected_crc = u32::from_le_bytes(rh[12..16].try_into().unwrap());
        if len > crate::codec::MAX_PAGE_BLOB_BYTES {
            return Err(HorizonError::CorruptData {
                region: Some(RegionCoord { x: rx, y: ry }),
                expected_rev: None,
                detail: "EHSA page blob exceeds limit".into(),
            });
        }
        let mut blob = vec![0u8; len];
        f.read_exact(&mut blob)
            .map_err(|e| HorizonError::io("read ehsa blob", e))?;
        if crc32_ieee(&blob) != expected_crc {
            return Err(HorizonError::CorruptData {
                region: Some(RegionCoord { x: rx, y: ry }),
                expected_rev: None,
                detail: "EHSA blob CRC mismatch".into(),
            });
        }
        let coord = RegionCoord { x: rx, y: ry };
        let (_, page) = EditPage::decode(world, profile, coord, None, &blob)?;
        total_edits += page.edit_count();
        pages.push((coord, page));
    }

    let mut store = PagedStore::open(&dest_root, world, profile, backend)?;
    let refs: Vec<(RegionCoord, &EditPage)> = pages.iter().map(|(c, p)| (*c, p)).collect();
    match store.commit_checkpoint(&refs)? {
        crate::storage::CommitOutcome::Confirmed(receipt) => Ok(ImportReport {
            world,
            profile,
            edits_imported: total_edits,
            regions_written: receipt.pages_written,
            durable_revision: receipt.revision,
            skipped_already_imported: false,
        }),
        crate::storage::CommitOutcome::AmbiguousReconcileNeeded { revision, detail } => {
            Err(HorizonError::AmbiguousCommit { rev: revision, detail })
        }
    }
}

/// Strictly read-only recovery inspector.
pub struct RecoveryInspector;

impl RecoveryInspector {
    /// Inspect a store in read-only mode.
    /// When `full_verify` is false, validates `STORE_META`, `CURRENT`, and the
    /// active root manifest only (quick mode). When true, reads and verifies
    /// every referenced page blob's length, CRC, header identity, and payload.
    /// The progress callback receives `(done, total)` and returns `false` to cancel.
    pub fn inspect(
        root: impl AsRef<Path>,
        world: WorldKey,
        profile: Profile,
        backend: Arc<dyn StorageBackend>,
        full_verify: bool,
        mut on_progress: impl FnMut(usize, usize) -> bool,
    ) -> Result<InspectionReport> {
        let store = PagedStore::open_read_only(root, world, profile, backend)?;
        let manifest = store.manifest();
        let total = manifest.pages.len();
        let mut issues = Vec::new();
        let mut verified = 0usize;
        let mut cancelled = false;

        if full_verify {
            for (idx, &coord) in manifest.pages.keys().enumerate() {
                if !on_progress(idx, total) {
                    cancelled = true;
                    break;
                }
                match store.load_page(coord) {
                    Ok(Some(_)) => verified += 1,
                    Ok(None) => issues.push(InspectionIssue {
                        region: Some(coord),
                        expected_revision: Some(manifest.revision),
                        detail: "manifest references missing page blob".into(),
                    }),
                    Err(err) => issues.push(InspectionIssue {
                        region: Some(coord),
                        expected_revision: Some(manifest.revision),
                        detail: err.to_string(),
                    }),
                }
            }
            if !cancelled {
                let _ = on_progress(total, total);
            }
        }

        Ok(InspectionReport {
            store_version: crate::storage::STORE_FORMAT_VERSION,
            world,
            profile,
            active_revision: manifest.revision,
            referenced_pages: total,
            verified_pages: verified,
            total_distinct_edits: manifest.total_distinct_edits,
            issues,
            cancelled,
        })
    }
}

/// Compute natural baseline matter for `(x, y)` under the selected profile.
pub(crate) fn base_matter(world: WorldKey, profile: Profile, x: i32, y: i32) -> Result<Matter> {
    let cell = match profile {
        Profile::Classic => eidolith::genesis::World {
            size: world.size,
            seed: world.seed,
        }
        .cell(x, y),
        Profile::Continental => eidolith::worldforge::terrain::TerrainProfile::new(world).cell(x, y),
    };
    cell.map(|c| c.matter).ok_or(HorizonError::InvalidCoords)
}

/// Helper to attach an opaque payload check (exposed cleanly for tests/hosts).
pub fn validate_tile_payload(payload: &TilePayload) -> Result<()> {
    if payload.bytes.len() > crate::codec::MAX_TILE_PAYLOAD_BYTES {
        return Err(HorizonError::CapacityExceeded("tile payload exceeds 256 bytes"));
    }
    Ok(())
}
