//! Deterministic, canonical, versioned page codec (`EHPG` v1).
//!
//! Encodes one `256 x 256` storage region's sparse edit overlay and optional
//! bounded opaque game payloads. Automatically picks Sparse vs Dense so even a
//! 100%-edited region fits cleanly without ever dropping edits.

use crate::coords::{region_local_to_tile, RegionCoord, REGION_AREA, REGION_SIDE};
use crate::error::{HorizonError, Result};
use eidolith::chunk::{Chunk, CHUNK_SIDE};
use eidolith::genesis::{Cell, Matter, Size, AREA};
use eidolith::worldforge::{Profile, WorldKey};
use std::collections::BTreeMap;

pub const PAGE_MAGIC: &[u8; 4] = b"EHPG";
pub const PAGE_FORMAT_VERSION: u16 = 1;
pub const PAGE_HEADER_LEN: usize = 64;
/// Maximum payload bytes allowed for a single tile's opaque provenance record.
pub const MAX_TILE_PAYLOAD_BYTES: usize = 256;
/// Maximum aggregate opaque payload bytes allowed per region blob.
pub const MAX_REGION_PAYLOAD_BYTES: usize = 256 * 1024;
/// Hard decode upper bound for any valid `EHPG` v1 blob (header + dense + payloads).
pub const MAX_PAGE_BLOB_BYTES: usize =
    PAGE_HEADER_LEN + REGION_AREA + 4 + MAX_REGION_PAYLOAD_BYTES + 16 * 1024;
/// Dense sentinel indicating an unmodified baseline cell.
const DENSE_UNMODIFIED: u8 = 0xFF;
/// Threshold where sparse (`4 + n * 3`) exceeds dense (`65536`).
const SPARSE_LIMIT: usize = (REGION_AREA - 4) / 3;

const ENC_SPARSE: u8 = 0;
const ENC_DENSE: u8 = 1;
const ENC_SPARSE_PAYLOAD: u8 = 2;
const ENC_DENSE_PAYLOAD: u8 = 3;

/// Optional opaque game-owned payload bound to a tile coordinate.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct TilePayload {
    pub tag: u16,
    pub bytes: Vec<u8>,
}

/// Decoded in-memory edit overlay for one `256 x 256` storage region.
#[derive(Clone, Debug, Default, Eq, PartialEq)]
pub struct EditPage {
    edits: BTreeMap<u16, Matter>,
    payloads: BTreeMap<u16, TilePayload>,
    dirty: bool,
    payload_bytes: usize,
}

impl EditPage {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn is_empty(&self) -> bool {
        self.edits.is_empty() && self.payloads.is_empty()
    }

    pub fn edit_count(&self) -> usize {
        self.edits.len()
    }

    pub fn payload_count(&self) -> usize {
        self.payloads.len()
    }

    pub fn is_dirty(&self) -> bool {
        self.dirty
    }

    pub fn mark_clean(&mut self) {
        self.dirty = false;
    }

    pub fn mark_dirty(&mut self) {
        self.dirty = true;
    }

    pub fn get_matter(&self, local_idx: u16) -> Option<Matter> {
        self.edits.get(&local_idx).copied()
    }

    pub fn get_payload(&self, local_idx: u16) -> Option<&TilePayload> {
        self.payloads.get(&local_idx)
    }

    /// Set a tile's edited material relative to its natural baseline material.
    /// Reverting to `baseline` removes the material override record (while
    /// preserving any opaque payload record attached to that tile).
    /// Returns `true` if the page changed.
    pub fn set_matter(&mut self, local_idx: u16, value: Matter, baseline: Matter) -> bool {
        if value == baseline {
            let removed = self.edits.remove(&local_idx).is_some();
            if removed {
                self.dirty = true;
            }
            removed
        } else {
            let prev = self.edits.insert(local_idx, value);
            let changed = prev != Some(value);
            if changed {
                self.dirty = true;
            }
            changed
        }
    }

    /// Attach or replace an opaque provenance payload on a tile.
    pub fn set_payload(&mut self, local_idx: u16, payload: Option<TilePayload>) -> Result<()> {
        match payload {
            None => {
                if let Some(old) = self.payloads.remove(&local_idx) {
                    self.payload_bytes = self.payload_bytes.saturating_sub(old.bytes.len());
                    self.dirty = true;
                }
            }
            Some(p) => {
                if p.bytes.len() > MAX_TILE_PAYLOAD_BYTES {
                    return Err(HorizonError::CapacityExceeded("tile payload exceeds 256 bytes"));
                }
                let old_len = self.payloads.get(&local_idx).map_or(0, |o| o.bytes.len());
                let new_total = self
                    .payload_bytes
                    .checked_sub(old_len)
                    .and_then(|v| v.checked_add(p.bytes.len()))
                    .ok_or(HorizonError::CapacityExceeded("payload byte overflow"))?;
                if new_total > MAX_REGION_PAYLOAD_BYTES {
                    return Err(HorizonError::CapacityExceeded("region payload budget exceeded"));
                }
                self.payload_bytes = new_total;
                self.payloads.insert(local_idx, p);
                self.dirty = true;
            }
        }
        Ok(())
    }

    pub fn iter_edits(&self) -> impl Iterator<Item = (u16, Matter)> + '_ {
        self.edits.iter().map(|(&k, &v)| (k, v))
    }

    pub fn iter_payloads(&self) -> impl Iterator<Item = (u16, &TilePayload)> + '_ {
        self.payloads.iter().map(|(&k, v)| (k, v))
    }

    /// Conservative estimate of heap memory held by this edit page.
    pub fn memory_bytes(&self) -> usize {
        // BTreeMap node overhead approximated conservatively at 40 bytes/entry.
        let edit_bytes = self.edits.len().saturating_mul(40);
        let payload_entry_bytes = self
            .payloads
            .len()
            .saturating_mul(48)
            .saturating_add(self.payload_bytes);
        std::mem::size_of::<Self>()
            .saturating_add(edit_bytes)
            .saturating_add(payload_entry_bytes)
    }

    /// Apply this region's edits onto a freshly prepared render chunk (`32 x 32`).
    pub fn apply_to_chunk(&self, region: RegionCoord, chunk: Chunk, cells: &mut [Cell; AREA]) {
        if self.edits.is_empty() {
            return;
        }
        let Ok(reg_origin) = region.origin_tile() else {
            return;
        };
        let cx_base = chunk.x.wrapping_mul(CHUNK_SIDE) - reg_origin.x;
        let cy_base = chunk.y.wrapping_mul(CHUNK_SIDE) - reg_origin.y;
        if cx_base < 0 || cy_base < 0 || cx_base >= REGION_SIDE || cy_base >= REGION_SIDE {
            return;
        }
        for dy in 0..CHUNK_SIDE {
            let ry = cy_base + dy;
            let row_start = (ry * REGION_SIDE + cx_base) as u16;
            let row_end = row_start + (CHUNK_SIDE as u16 - 1);
            for (&local_idx, &matter) in self.edits.range(row_start..=row_end) {
                let dx = (local_idx - row_start) as usize;
                let cell_idx = (dy as usize) * (CHUNK_SIDE as usize) + dx;
                cells[cell_idx].matter = matter;
            }
        }
    }

    /// Encode canonically into `EHPG` v1 bytes.
    pub fn encode(
        &self,
        world: WorldKey,
        profile: Profile,
        region: RegionCoord,
        revision: u64,
    ) -> Result<Vec<u8>> {
        let use_dense = self.edits.len() > SPARSE_LIMIT;
        let has_payloads = !self.payloads.is_empty();
        let encoding = match (use_dense, has_payloads) {
            (false, false) => ENC_SPARSE,
            (true, false) => ENC_DENSE,
            (false, true) => ENC_SPARSE_PAYLOAD,
            (true, true) => ENC_DENSE_PAYLOAD,
        };

        let terrain_len = if use_dense {
            REGION_AREA
        } else {
            4usize
                .checked_add(self.edits.len().checked_mul(3).ok_or(HorizonError::CapacityExceeded("edit encode overflow"))?)
                .ok_or(HorizonError::CapacityExceeded("edit encode overflow"))?
        };
        let payload_len = if has_payloads {
            let mut sum = 4usize;
            for p in self.payloads.values() {
                sum = sum
                    .checked_add(6)
                    .and_then(|v| v.checked_add(p.bytes.len()))
                    .ok_or(HorizonError::CapacityExceeded("payload encode overflow"))?;
            }
            sum
        } else {
            0
        };
        let body_len = terrain_len
            .checked_add(payload_len)
            .ok_or(HorizonError::CapacityExceeded("page body overflow"))?;
        if PAGE_HEADER_LEN + body_len > MAX_PAGE_BLOB_BYTES {
            return Err(HorizonError::CapacityExceeded("encoded page exceeds max blob limit"));
        }

        let mut body = Vec::with_capacity(body_len);
        if use_dense {
            let mut grid = vec![DENSE_UNMODIFIED; REGION_AREA];
            for (&idx, &matter) in &self.edits {
                grid[usize::from(idx)] = matter_to_wire(matter)?;
            }
            body.extend_from_slice(&grid);
        } else {
            body.extend_from_slice(&(self.edits.len() as u32).to_le_bytes());
            for (&idx, &matter) in &self.edits {
                body.extend_from_slice(&idx.to_le_bytes());
                body.push(matter_to_wire(matter)?);
            }
        }
        if has_payloads {
            body.extend_from_slice(&(self.payloads.len() as u32).to_le_bytes());
            for (&idx, payload) in &self.payloads {
                body.extend_from_slice(&idx.to_le_bytes());
                body.extend_from_slice(&payload.tag.to_le_bytes());
                body.extend_from_slice(&(payload.bytes.len() as u16).to_le_bytes());
                body.extend_from_slice(&payload.bytes);
            }
        }

        let crc = crc32_ieee(&body);
        let gen_version = eidolith::worldforge::GENERATOR_VERSION;
        let mut out = Vec::with_capacity(PAGE_HEADER_LEN + body.len());
        out.extend_from_slice(PAGE_MAGIC);
        out.extend_from_slice(&PAGE_FORMAT_VERSION.to_le_bytes());
        out.extend_from_slice(&(profile as u16).to_le_bytes());
        out.extend_from_slice(&gen_version.to_le_bytes());
        out.push(encoding);
        out.push(0); // reserved
        out.extend_from_slice(&world.id);
        out.extend_from_slice(&world.seed.to_le_bytes());
        out.push(world.size as u8);
        out.extend_from_slice(&[0u8; 3]); // padding
        out.extend_from_slice(&region.x.to_le_bytes());
        out.extend_from_slice(&region.y.to_le_bytes());
        out.extend_from_slice(&revision.to_le_bytes());
        out.extend_from_slice(&(body.len() as u32).to_le_bytes());
        out.extend_from_slice(&crc.to_le_bytes());
        debug_assert_eq!(out.len(), PAGE_HEADER_LEN);
        out.extend_from_slice(&body);
        Ok(out)
    }

    /// Decode and strictly validate an `EHPG` v1 blob.
    /// Rejects foreign magic, bad version, mismatched world/profile/region,
    /// truncated/trailing bytes, duplicate/unsorted indices, unknown material
    /// values, bedrock edits, and CRC mismatches.
    pub fn decode(
        expected_world: WorldKey,
        expected_profile: Profile,
        expected_region: RegionCoord,
        expected_revision: Option<u64>,
        bytes: &[u8],
    ) -> Result<(u64, Self)> {
        let corrupt = |detail: String| HorizonError::CorruptData {
            region: Some(expected_region),
            expected_rev: expected_revision,
            detail,
        };
        if bytes.len() < PAGE_HEADER_LEN || bytes.len() > MAX_PAGE_BLOB_BYTES {
            return Err(corrupt(format!("invalid page blob length {}", bytes.len())));
        }
        if &bytes[..4] != PAGE_MAGIC {
            return Err(corrupt("foreign page magic".into()));
        }
        let version = u16::from_le_bytes([bytes[4], bytes[5]]);
        if version != PAGE_FORMAT_VERSION {
            return Err(HorizonError::BadVersion {
                expected: PAGE_FORMAT_VERSION,
                found: version,
            });
        }
        let profile_raw = u16::from_le_bytes([bytes[6], bytes[7]]);
        if profile_raw != expected_profile as u16 {
            return Err(corrupt(format!(
                "profile mismatch: got {profile_raw}, expected {}",
                expected_profile as u16
            )));
        }
        let gen_ver = u16::from_le_bytes([bytes[8], bytes[9]]);
        if gen_ver != eidolith::worldforge::GENERATOR_VERSION {
            return Err(HorizonError::BadVersion {
                expected: eidolith::worldforge::GENERATOR_VERSION,
                found: gen_ver,
            });
        }
        let encoding = bytes[10];
        if bytes[11] != 0 || encoding > ENC_DENSE_PAYLOAD {
            return Err(corrupt(format!("invalid encoding flag {encoding}")));
        }
        if bytes[12..28] != expected_world.id {
            return Err(HorizonError::WrongWorld);
        }
        let seed = i64::from_le_bytes(bytes[28..36].try_into().unwrap());
        let size_raw = bytes[36];
        if seed != expected_world.seed
            || Size::ALL.get(size_raw as usize).copied() != Some(expected_world.size)
        {
            return Err(HorizonError::WrongWorld);
        }
        if bytes[37..40] != [0, 0, 0] {
            return Err(corrupt("non-zero reserved header bytes".into()));
        }
        let rx = i32::from_le_bytes(bytes[40..44].try_into().unwrap());
        let ry = i32::from_le_bytes(bytes[44..48].try_into().unwrap());
        if rx != expected_region.x || ry != expected_region.y {
            return Err(corrupt(format!(
                "region coordinate mismatch: got ({rx},{ry}), expected ({},{})",
                expected_region.x, expected_region.y
            )));
        }
        let revision = u64::from_le_bytes(bytes[48..56].try_into().unwrap());
        if let Some(exp) = expected_revision {
            if revision != exp {
                return Err(corrupt(format!(
                    "page revision mismatch: got {revision}, expected {exp}"
                )));
            }
        }
        let body_len = u32::from_le_bytes(bytes[56..60].try_into().unwrap()) as usize;
        let expected_crc = u32::from_le_bytes(bytes[60..64].try_into().unwrap());
        if bytes.len() != PAGE_HEADER_LEN.saturating_add(body_len) {
            return Err(corrupt(format!(
                "declared body_len {body_len} != actual {}",
                bytes.len() - PAGE_HEADER_LEN
            )));
        }
        let body = &bytes[PAGE_HEADER_LEN..];
        let actual_crc = crc32_ieee(body);
        if actual_crc != expected_crc {
            return Err(corrupt(format!(
                "CRC32 mismatch: got {actual_crc:#010x}, expected {expected_crc:#010x}"
            )));
        }

        let is_dense = encoding == ENC_DENSE || encoding == ENC_DENSE_PAYLOAD;
        let has_payloads = encoding == ENC_SPARSE_PAYLOAD || encoding == ENC_DENSE_PAYLOAD;
        let mut page = EditPage::new();
        let mut cursor = 0usize;

        if is_dense {
            let end = cursor
                .checked_add(REGION_AREA)
                .filter(|&e| e <= body.len())
                .ok_or_else(|| corrupt("truncated dense grid".into()))?;
            for (i, &wire) in body[cursor..end].iter().enumerate() {
                if wire == DENSE_UNMODIFIED {
                    continue;
                }
                let matter = matter_from_wire(wire).map_err(|m| corrupt(m.into()))?;
                page.edits.insert(i as u16, matter);
            }
            cursor = end;
        } else {
            let hdr_end = cursor
                .checked_add(4)
                .filter(|&e| e <= body.len())
                .ok_or_else(|| corrupt("truncated sparse count".into()))?;
            let count = u32::from_le_bytes(body[cursor..hdr_end].try_into().unwrap()) as usize;
            cursor = hdr_end;
            if count > REGION_AREA {
                return Err(corrupt(format!("sparse count {count} exceeds region area")));
            }
            let needed = count
                .checked_mul(3)
                .ok_or_else(|| corrupt("sparse byte length overflow".into()))?;
            let end = cursor
                .checked_add(needed)
                .filter(|&e| e <= body.len())
                .ok_or_else(|| corrupt("truncated sparse entries".into()))?;
            let mut prev: Option<u16> = None;
            for rec in body[cursor..end].chunks_exact(3) {
                let idx = u16::from_le_bytes([rec[0], rec[1]]);
                if prev.is_some_and(|p| idx <= p) {
                    return Err(corrupt("duplicate or unsorted sparse index".into()));
                }
                prev = Some(idx);
                let matter = matter_from_wire(rec[2]).map_err(|m| corrupt(m.into()))?;
                let _ = region_local_to_tile(expected_region, idx)?;
                page.edits.insert(idx, matter);
            }
            cursor = end;
        }

        if has_payloads {
            let hdr_end = cursor
                .checked_add(4)
                .filter(|&e| e <= body.len())
                .ok_or_else(|| corrupt("truncated payload count".into()))?;
            let count = u32::from_le_bytes(body[cursor..hdr_end].try_into().unwrap()) as usize;
            cursor = hdr_end;
            if count > REGION_AREA {
                return Err(corrupt(format!("payload count {count} exceeds region area")));
            }
            let mut prev: Option<u16> = None;
            let mut total_payload = 0usize;
            for _ in 0..count {
                let rec_hdr = cursor
                    .checked_add(6)
                    .filter(|&e| e <= body.len())
                    .ok_or_else(|| corrupt("truncated payload header".into()))?;
                let idx = u16::from_le_bytes([body[cursor], body[cursor + 1]]);
                let tag = u16::from_le_bytes([body[cursor + 2], body[cursor + 3]]);
                let len = u16::from_le_bytes([body[cursor + 4], body[cursor + 5]]) as usize;
                cursor = rec_hdr;
                if prev.is_some_and(|p| idx <= p) {
                    return Err(corrupt("duplicate or unsorted payload index".into()));
                }
                prev = Some(idx);
                if len > MAX_TILE_PAYLOAD_BYTES {
                    return Err(corrupt(format!("payload len {len} exceeds cap")));
                }
                total_payload = total_payload
                    .checked_add(len)
                    .filter(|&t| t <= MAX_REGION_PAYLOAD_BYTES)
                    .ok_or_else(|| corrupt("region payload bytes exceed cap".into()))?;
                let rec_end = cursor
                    .checked_add(len)
                    .filter(|&e| e <= body.len())
                    .ok_or_else(|| corrupt("truncated payload body".into()))?;
                let bytes = body[cursor..rec_end].to_vec();
                cursor = rec_end;
                page.payloads.insert(idx, TilePayload { tag, bytes });
            }
            page.payload_bytes = total_payload;
        }

        if cursor != body.len() {
            return Err(corrupt(format!(
                "trailing bytes in page body: {}",
                body.len() - cursor
            )));
        }
        Ok((revision, page))
    }
}

/// Convert `Matter` to canonical wire ID (`0..=9`). Bedrock is immutable and rejected.
pub fn matter_to_wire(matter: Matter) -> Result<u8> {
    match matter {
        Matter::Air => Ok(0),
        Matter::Water => Ok(1),
        Matter::Lava => Ok(2),
        Matter::Soil => Ok(3),
        Matter::Stone => Ok(4),
        Matter::Ice => Ok(5),
        Matter::Reef => Ok(6),
        Matter::Sand => Ok(7),
        Matter::Aetherstone => Ok(8),
        Matter::Obsidian => Ok(9),
        Matter::Bedrock => Err(HorizonError::InvalidInput("bedrock cannot be edited")),
    }
}

/// Convert canonical wire ID (`0..=9`) back to `Matter`.
pub fn matter_from_wire(wire: u8) -> std::result::Result<Matter, &'static str> {
    match wire {
        0 => Ok(Matter::Air),
        1 => Ok(Matter::Water),
        2 => Ok(Matter::Lava),
        3 => Ok(Matter::Soil),
        4 => Ok(Matter::Stone),
        5 => Ok(Matter::Ice),
        6 => Ok(Matter::Reef),
        7 => Ok(Matter::Sand),
        8 => Ok(Matter::Aetherstone),
        9 => Ok(Matter::Obsidian),
        10 => Err("bedrock edits are forbidden"),
        _ => Err("unknown material wire id"),
    }
}

/// IEEE 802.3 CRC-32 checksum used across `EHPG`, `EHRT`, `EHCR`, and `EHSA`.
pub fn crc32_ieee(data: &[u8]) -> u32 {
    let mut crc = !0_u32;
    for &byte in data {
        crc ^= u32::from(byte);
        for _ in 0..8 {
            crc = (crc >> 1) ^ (0xedb8_8320 & 0_u32.wrapping_sub(crc & 1));
        }
    }
    !crc
}
