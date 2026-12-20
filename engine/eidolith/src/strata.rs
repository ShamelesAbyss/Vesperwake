//! STRATA — Unified scalable procedural world infrastructure.
//!
//! Pure, safe Rust (`#![forbid(unsafe_code)]`) with zero Vesperwake-specific creative content.
//! Accommodates seven world size presets (`Tiny`..`Titanic`, up to 268M+ logical tiles)
//! using a bounded resident chunk cache and sparse persistent edits so resident memory
//! never scales linearly with world size.

use std::collections::{HashMap, VecDeque};

pub const CHUNK_SIZE: i64 = 32;
pub const DEFAULT_RESIDENT_CHUNK_CAP: usize = 64;
pub const STRATA_FORMAT_VERSION: u32 = 1;

/// Seven world size presets from Tiny to Titanic.
/// All presets use bounded sparse chunk residency; world dimensions never force dense allocation.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum WorldSizePreset {
    Tiny,
    Small,
    Medium,
    Large,
    Vast,
    Colossal,
    Titanic,
}

impl WorldSizePreset {
    pub const ALL: [Self; 7] = [
        Self::Tiny,
        Self::Small,
        Self::Medium,
        Self::Large,
        Self::Vast,
        Self::Colossal,
        Self::Titanic,
    ];

    /// `(width_tiles, height_tiles)` for each preset.
    pub const fn dimensions(self) -> (i64, i64) {
        match self {
            Self::Tiny => (512, 256),
            Self::Small => (1_024, 512),
            Self::Medium => (2_048, 1_024),
            Self::Large => (4_096, 2_048),
            Self::Vast => (8_192, 4_096),
            Self::Colossal => (12_288, 8_192),
            Self::Titanic => (16_384, 16_384),
        }
    }

    pub const fn logical_tile_count(self) -> i128 {
        let (w, h) = self.dimensions();
        (w as i128) * (h as i128)
    }

    /// Guaranteed width in tiles reserved for East and West boundary oceans.
    pub const fn ocean_margin_tiles(self) -> i64 {
        let (w, _) = self.dimensions();
        let m = w / 16;
        if m < 32 { 32 } else { m }
    }

    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Tiny => "tiny",
            Self::Small => "small",
            Self::Medium => "medium",
            Self::Large => "large",
            Self::Vast => "vast",
            Self::Colossal => "colossal",
            Self::Titanic => "titanic",
        }
    }
}

/// Eight-band vertical stratum architecture supporting future game-defined biomes.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum VerticalStratum {
    AstralFrontier,
    EmpyreanReach,
    Surface,
    Rootlands,
    HollowDeeps,
    BuriedAges,
    AbyssalCrust,
    Infernum,
}

impl VerticalStratum {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::AstralFrontier => "astral_frontier",
            Self::EmpyreanReach => "empyrean_reach",
            Self::Surface => "surface",
            Self::Rootlands => "rootlands",
            Self::HollowDeeps => "hollow_deeps",
            Self::BuriedAges => "buried_ages",
            Self::AbyssalCrust => "abyssal_crust",
            Self::Infernum => "infernum",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum OceanSide {
    West,
    East,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SparseEdit {
    pub tile_x: i64,
    pub tile_y: i64,
    pub material_id: u16,
    pub revision: u64,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ChunkKey {
    pub cx: i64,
    pub cy: i64,
}

#[derive(Debug, Clone)]
struct ResidentChunk {
    /// Deterministic base terrain signature (placeholder-free compact representation).
    digest: u64,
    edit_count: u32,
}

/// Bounded, sparse world store combining deterministic generation, persistent sparse edits,
/// and constant-ceiling chunk residency.
pub struct StrataWorld {
    seed: u64,
    preset: WorldSizePreset,
    max_resident_chunks: usize,
    chunks: HashMap<(i64, i64), ResidentChunk>,
    lru_order: VecDeque<(i64, i64)>,
    edits: HashMap<(i64, i64), (u16, u64)>,
    edit_revision: u64,
    peak_resident_chunks: usize,
    generated_chunk_count: u64,
    evicted_chunk_count: u64,
}

impl StrataWorld {
    pub fn new(seed: u64, preset: WorldSizePreset, max_resident_chunks: usize) -> Self {
        let cap = max_resident_chunks.max(4);
        Self {
            seed,
            preset,
            max_resident_chunks: cap,
            chunks: HashMap::with_capacity(cap),
            lru_order: VecDeque::with_capacity(cap),
            edits: HashMap::new(),
            edit_revision: 0,
            peak_resident_chunks: 0,
            generated_chunk_count: 0,
            evicted_chunk_count: 0,
        }
    }

    pub fn seed(&self) -> u64 {
        self.seed
    }

    pub fn preset(&self) -> WorldSizePreset {
        self.preset
    }

    pub fn resident_chunk_count(&self) -> usize {
        self.chunks.len()
    }

    pub fn peak_resident_chunks(&self) -> usize {
        self.peak_resident_chunks
    }

    pub fn generated_chunk_count(&self) -> u64 {
        self.generated_chunk_count
    }

    pub fn evicted_chunk_count(&self) -> u64 {
        self.evicted_chunk_count
    }

    pub fn edit_count(&self) -> usize {
        self.edits.len()
    }

    pub fn edit_revision(&self) -> u64 {
        self.edit_revision
    }

    /// Classify normalized depth `y in [-h/2, h/2)` into one of 8 vertical strata.
    pub fn classify_stratum(&self, tile_y: i64) -> VerticalStratum {
        let (_, h) = self.preset.dimensions();
        let half_h = (h / 2).max(1);
        // Normalized coordinate: 0.0 = top of sky, 1.0 = bottom of underworld
        let norm = ((tile_y + half_h) as f64 / h as f64).clamp(0.0, 0.999_999);
        match norm {
            n if n < 0.08 => VerticalStratum::AstralFrontier,
            n if n < 0.18 => VerticalStratum::EmpyreanReach,
            n if n < 0.34 => VerticalStratum::Surface,
            n if n < 0.48 => VerticalStratum::Rootlands,
            n if n < 0.64 => VerticalStratum::HollowDeeps,
            n if n < 0.78 => VerticalStratum::BuriedAges,
            n if n < 0.90 => VerticalStratum::AbyssalCrust,
            _ => VerticalStratum::Infernum,
        }
    }

    /// Guaranteed ocean boundary classifier along both East and West edges.
    pub fn ocean_boundary(&self, tile_x: i64) -> Option<OceanSide> {
        let (w, _) = self.preset.dimensions();
        let half_w = w / 2;
        let margin = self.preset.ocean_margin_tiles();
        if tile_x <= -half_w + margin {
            Some(OceanSide::West)
        } else if tile_x >= half_w - margin {
            Some(OceanSide::East)
        } else {
            None
        }
    }

    /// Deterministic surface height for any `tile_x` (independent of chunk generation order).
    pub fn surface_height(&self, tile_x: i64) -> i64 {
        let (_, h) = self.preset.dimensions();
        let base = -((h as f64) * 0.22) as i64;
        let wave1 = ((tile_x as f64 * 0.017) + (self.seed as f64 * 0.0001)).sin() * 14.0;
        let wave2 = ((tile_x as f64 * 0.053) + (self.seed as f64 * 0.0003)).cos() * 5.0;
        base + (wave1 + wave2).round() as i64
    }

    /// Record a sparse persistent tile edit without allocating dense chunk arrays.
    pub fn set_edit(&mut self, tile_x: i64, tile_y: i64, material_id: u16) -> u64 {
        self.edit_revision = self.edit_revision.saturating_add(1);
        let rev = self.edit_revision;
        self.edits.insert((tile_x, tile_y), (material_id, rev));
        let key = (
            tile_x.div_euclid(CHUNK_SIZE),
            tile_y.div_euclid(CHUNK_SIZE),
        );
        if let Some(ch) = self.chunks.get_mut(&key) {
            ch.edit_count = ch.edit_count.saturating_add(1);
        }
        rev
    }

    pub fn get_edit(&self, tile_x: i64, tile_y: i64) -> Option<u16> {
        self.edits.get(&(tile_x, tile_y)).map(|&(m, _)| m)
    }

    /// Ensure chunk `(cx, cy)` is resident, evicting the oldest chunk if over cap.
    /// Returns the deterministic chunk digest (order-independent).
    pub fn ensure_chunk_loaded(&mut self, cx: i64, cy: i64) -> u64 {
        let key = (cx, cy);
        if let Some(ch) = self.chunks.get(&key) {
            return ch.digest;
        }
        while self.chunks.len() >= self.max_resident_chunks {
            if let Some(old_key) = self.lru_order.pop_front() {
                if self.chunks.remove(&old_key).is_some() {
                    self.evicted_chunk_count = self.evicted_chunk_count.saturating_add(1);
                }
            } else {
                break;
            }
        }
        let digest = deterministic_chunk_digest(self.seed, self.preset, cx, cy);
        self.chunks.insert(
            key,
            ResidentChunk {
                digest,
                edit_count: 0,
            },
        );
        self.lru_order.push_back(key);
        self.generated_chunk_count = self.generated_chunk_count.saturating_add(1);
        if self.chunks.len() > self.peak_resident_chunks {
            self.peak_resident_chunks = self.chunks.len();
        }
        digest
    }

    /// Export sorted sparse edits as a deterministic binary snapshot suitable for AEGIS HMAC sealing.
    pub fn export_sparse_snapshot(&self) -> Vec<u8> {
        let mut items: Vec<((i64, i64), (u16, u64))> =
            self.edits.iter().map(|(&k, &v)| (k, v)).collect();
        items.sort_by_key(|&(k, _)| k);
        let mut out = Vec::with_capacity(28 + items.len() * 26);
        out.extend_from_slice(b"EST1");
        out.extend_from_slice(&STRATA_FORMAT_VERSION.to_le_bytes());
        out.extend_from_slice(&self.seed.to_le_bytes());
        out.push(self.preset as u8);
        out.extend_from_slice(&(items.len() as u64).to_le_bytes());
        for ((tx, ty), (mat, rev)) in items {
            out.extend_from_slice(&tx.to_le_bytes());
            out.extend_from_slice(&ty.to_le_bytes());
            out.extend_from_slice(&mat.to_le_bytes());
            out.extend_from_slice(&rev.to_le_bytes());
        }
        out
    }

    /// Restore sparse edits from a validated `EST1` snapshot (never panics on malformed bytes).
    pub fn import_sparse_snapshot(&mut self, bytes: &[u8]) -> Result<usize, &'static str> {
        if bytes.len() < 25 || &bytes[0..4] != b"EST1" {
            return Err("invalid EST1 magic");
        }
        let ver = u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]);
        if ver != STRATA_FORMAT_VERSION {
            return Err("unsupported EST1 version");
        }
        let count = u64::from_le_bytes([
            bytes[17], bytes[18], bytes[19], bytes[20], bytes[21], bytes[22], bytes[23], bytes[24],
        ]) as usize;
        let expected = 25usize
            .checked_add(count.checked_mul(26).ok_or("EST1 overflow")?)
            .ok_or("EST1 overflow")?;
        if bytes.len() != expected {
            return Err("EST1 length mismatch");
        }
        let mut pos = 25usize;
        let mut loaded = 0usize;
        for _ in 0..count {
            let tx = i64::from_le_bytes(bytes[pos..pos + 8].try_into().unwrap());
            let ty = i64::from_le_bytes(bytes[pos + 8..pos + 16].try_into().unwrap());
            let mat = u16::from_le_bytes(bytes[pos + 16..pos + 18].try_into().unwrap());
            let rev = u64::from_le_bytes(bytes[pos + 18..pos + 26].try_into().unwrap());
            pos += 26;
            self.edits.insert((tx, ty), (mat, rev));
            if rev > self.edit_revision {
                self.edit_revision = rev;
            }
            loaded += 1;
        }
        Ok(loaded)
    }
}

fn deterministic_chunk_digest(seed: u64, preset: WorldSizePreset, cx: i64, cy: i64) -> u64 {
    let mut h = seed
        ^ (preset as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15)
        ^ (cx as u64).wrapping_mul(0xBF58_476D_1CE4_E5B9)
        ^ (cy as u64).wrapping_mul(0x94D0_49BB_1331_11EB);
    h = (h ^ (h >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    h = (h ^ (h >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    h ^ (h >> 31)
}
