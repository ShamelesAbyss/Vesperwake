//! Living Planet v2 continuous world model, independent geology streams,
//! canonical mineral families, tool-tier extraction, crafting, and persistent edits.
//!
//! Pure, safe Rust (`#![forbid(unsafe_code)]`). Uses `WorldGeometryDescriptor` so there are
//! zero scripted entrances, zero level swaps, and one persistent coordinate truth.

use std::collections::BTreeMap;

use crate::strata::WorldSizePreset;
use crate::world_geometry::WorldGeometryDescriptor;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum MaterialId {
    Air = 0,
    Soil = 1,
    Stone = 2,
    Bedrock = 3,
    Flint = 4,
    Copper = 5,
    Iron = 6,
    Lumen = 7,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum StrikeSoundFamily {
    Soft,
    Stone,
    ChertFlake,
    MetallicWire,
    HeavyMetal,
    CrystalHum,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MaterialSpec {
    pub id: MaterialId,
    pub name: &'static str,
    pub hardness: u8,
    pub required_tool_tier: u8,
    pub drop_yield: u8,
    pub strike_sound: StrikeSoundFamily,
    pub solid: bool,
}

pub const fn material_spec(id: MaterialId) -> MaterialSpec {
    match id {
        MaterialId::Air => MaterialSpec {
            id,
            name: "Air",
            hardness: 0,
            required_tool_tier: 0,
            drop_yield: 0,
            strike_sound: StrikeSoundFamily::Soft,
            solid: false,
        },
        MaterialId::Soil => MaterialSpec {
            id,
            name: "Soil",
            hardness: 1,
            required_tool_tier: 0,
            drop_yield: 1,
            strike_sound: StrikeSoundFamily::Soft,
            solid: true,
        },
        MaterialId::Stone => MaterialSpec {
            id,
            name: "Stone",
            hardness: 2,
            required_tool_tier: 0,
            drop_yield: 1,
            strike_sound: StrikeSoundFamily::Stone,
            solid: true,
        },
        MaterialId::Bedrock => MaterialSpec {
            id,
            name: "Bedrock",
            hardness: u8::MAX,
            required_tool_tier: u8::MAX,
            drop_yield: 0,
            strike_sound: StrikeSoundFamily::Stone,
            solid: true,
        },
        MaterialId::Flint => MaterialSpec {
            id,
            name: "Flint",
            hardness: 2,
            required_tool_tier: 0,
            drop_yield: 1,
            strike_sound: StrikeSoundFamily::ChertFlake,
            solid: true,
        },
        MaterialId::Copper => MaterialSpec {
            id,
            name: "Copper",
            hardness: 3,
            required_tool_tier: 1,
            drop_yield: 1,
            strike_sound: StrikeSoundFamily::MetallicWire,
            solid: true,
        },
        MaterialId::Iron => MaterialSpec {
            id,
            name: "Iron",
            hardness: 4,
            required_tool_tier: 2,
            drop_yield: 1,
            strike_sound: StrikeSoundFamily::HeavyMetal,
            solid: true,
        },
        MaterialId::Lumen => MaterialSpec {
            id,
            name: "Lumen",
            hardness: 3,
            required_tool_tier: 1,
            drop_yield: 1,
            strike_sound: StrikeSoundFamily::CrystalHum,
            solid: true,
        },
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MineOutcome {
    Mined { material: MaterialId, yield_count: u8 },
    OutOfBounds,
    AlreadyAir,
    Unbreakable,
    InsufficientTool { required_tier: u8, held_tier: u8 },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PlaceOutcome {
    Placed,
    OutOfBounds,
    Occupied,
    InsufficientStock,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct LivingInventory {
    pub soil: u32,
    pub stone: u32,
    pub flint: u32,
    pub copper: u32,
    pub iron: u32,
    pub lumen: u32,
    pub tool_tier: u8,
    pub has_flint_knife: bool,
    pub has_copper_pick: bool,
}

impl LivingInventory {
    pub fn add(&mut self, mat: MaterialId, count: u32) {
        match mat {
            MaterialId::Soil => self.soil = self.soil.saturating_add(count),
            MaterialId::Stone => self.stone = self.stone.saturating_add(count),
            MaterialId::Flint => self.flint = self.flint.saturating_add(count),
            MaterialId::Copper => self.copper = self.copper.saturating_add(count),
            MaterialId::Iron => self.iron = self.iron.saturating_add(count),
            MaterialId::Lumen => self.lumen = self.lumen.saturating_add(count),
            MaterialId::Air | MaterialId::Bedrock => {}
        }
    }

    pub fn take(&mut self, mat: MaterialId, count: u32) -> bool {
        let slot = match mat {
            MaterialId::Soil => &mut self.soil,
            MaterialId::Stone => &mut self.stone,
            MaterialId::Flint => &mut self.flint,
            MaterialId::Copper => &mut self.copper,
            MaterialId::Iron => &mut self.iron,
            MaterialId::Lumen => &mut self.lumen,
            MaterialId::Air | MaterialId::Bedrock => return false,
        };
        if *slot < count {
            return false;
        }
        *slot -= count;
        true
    }

    /// Craft Flint Knife (2 Flint + 1 Stone) -> raises tool tier to at least 1.
    pub fn craft_flint_knife(&mut self) -> bool {
        if self.has_flint_knife || self.flint < 2 || self.stone < 1 {
            return false;
        }
        self.flint -= 2;
        self.stone -= 1;
        self.has_flint_knife = true;
        self.tool_tier = self.tool_tier.max(1);
        true
    }

    /// Craft Copper Pick (3 Copper + 2 Stone) -> raises tool tier to at least 2 (unlocks Iron).
    pub fn craft_copper_pick(&mut self) -> bool {
        if self.has_copper_pick || self.copper < 3 || self.stone < 2 {
            return false;
        }
        self.copper -= 3;
        self.stone -= 2;
        self.has_copper_pick = true;
        self.tool_tier = self.tool_tier.max(2);
        true
    }
}

/// Independent deterministic hash streams (changing flora never shifts mountains or ores).
#[inline]
fn stream_hash(seed: u64, stream_id: u64, a: i64, b: i64) -> u64 {
    let mut x = seed ^ stream_id.wrapping_mul(0x9E37_79B9_7F4A_7C15);
    x ^= (a as u64).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    x ^= (b as u64).wrapping_mul(0x94D0_49BB_1331_11EB);
    x = (x ^ (x >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    x = (x ^ (x >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    x ^ (x >> 31)
}

const STREAM_MOUNTAIN: u64 = 1;
const STREAM_POCKET: u64 = 2;
const STREAM_FLINT: u64 = 3;
const STREAM_COPPER: u64 = 4;
const STREAM_IRON: u64 = 5;
const STREAM_LUMEN: u64 = 6;

/// Continuous editable world with sparse persistent edits and canonical geometry.
#[derive(Debug, Clone)]
pub struct LivingPlanetWorld {
    pub geometry: WorldGeometryDescriptor,
    pub inventory: LivingInventory,
    edits: BTreeMap<(i64, i64), MaterialId>,
}

impl LivingPlanetWorld {
    pub fn new(preset: WorldSizePreset, seed: u64) -> Self {
        Self {
            geometry: WorldGeometryDescriptor::new(preset, seed),
            inventory: LivingInventory::default(),
            edits: BTreeMap::new(),
        }
    }

    /// Surface height `y` (downward-growing) using independent continental + mountain ridge streams.
    /// Produces substantial solid mountain ridges without scripted cave entrances.
    pub fn surface_y(&self, x: i64) -> i64 {
        let base = self.geometry.sea_level - 8;
        let rx = x as f64;
        let phase = (stream_hash(self.geometry.seed, STREAM_MOUNTAIN, 0, 0) & 0xFFFF) as f64 * 0.01;
        let broad = ((rx * 0.018 + phase).sin() * 14.0) as i64;
        let ridge_signal = (rx * 0.055 + phase * 1.7).cos();
        let ridge = if ridge_signal > 0.35 {
            ((ridge_signal - 0.35) * 48.0) as i64
        } else {
            0
        };
        let grit = ((stream_hash(self.geometry.seed, STREAM_MOUNTAIN, x, 1) & 3) as i64) - 1;
        (base - ridge + broad + grit).clamp(self.geometry.min_y() + 16, self.geometry.max_y() - 64)
    }

    /// Deterministic immutable base material sample (zero camera/worker order dependence).
    pub fn sample_base(&self, x: i64, y: i64) -> MaterialId {
        if !self.geometry.in_bounds(x, y) {
            return MaterialId::Bedrock;
        }
        if y >= self.geometry.max_y() - 2 {
            return MaterialId::Bedrock;
        }
        let surf = self.surface_y(x);
        if y < surf {
            // Preserve deterministic floating sky-island lenses well above the surface
            // instead of unconditionally discarding above-surface terrain as Air.
            if y >= self.geometry.min_y() + 8 && y < surf - 18 {
                let ix = x.div_euclid(64);
                let iy = y.div_euclid(32);
                let h = stream_hash(self.geometry.seed, STREAM_MOUNTAIN ^ 0x51A0, ix, iy);
                if (h % 19) == 0 {
                    let cx = ix * 64 + 32;
                    let cy = iy * 32 + 16;
                    let dx = x - cx;
                    let dy = y - cy;
                    if cy < self.surface_y(cx) - 20 && dx * dx + dy * dy * 9 <= 64 {
                        return if dy <= 0 {
                            MaterialId::Soil
                        } else {
                            MaterialId::Stone
                        };
                    }
                }
            }
            return MaterialId::Air;
        }
        let depth = y - surf;
        if depth <= 3 {
            return MaterialId::Soil;
        }
        // Deep Infernum band preserves solid rock and bright Lumen seams near max_y.
        if y >= self.geometry.max_y() - 18 {
            let lh = stream_hash(self.geometry.seed, STREAM_LUMEN ^ 0x1F0F, x, y);
            if (lh % 23) == 0 {
                return MaterialId::Lumen;
            }
            if (lh % 11) == 0 {
                return MaterialId::Iron;
            }
            return MaterialId::Stone;
        }

        // Sealed dissolution pockets occur naturally inside deep rock (>= 14 tiles deep),
        // never guaranteed in any specific mountain and never wired with a surface entrance.
        if depth >= 14 {
            let cx = x.div_euclid(24);
            let cy = y.div_euclid(24);
            let h = stream_hash(self.geometry.seed, STREAM_POCKET, cx, cy);
            if (h & 7) == 0 {
                let px = cx * 24 + 8 + ((h >> 4) & 7) as i64;
                let py = cy * 24 + 8 + ((h >> 8) & 7) as i64;
                let dx = x - px;
                let dy = y - py;
                if dx * dx + dy * dy <= 16 && (py - self.surface_y(px)) >= 14 {
                    return MaterialId::Air;
                }
            }
        }

        // Independent mineral seam streams.
        let fx = x.div_euclid(6);
        let fy = y.div_euclid(6);
        if (4..=28).contains(&depth) && (stream_hash(self.geometry.seed, STREAM_FLINT, fx, fy) % 11) == 0
            && (stream_hash(self.geometry.seed, STREAM_FLINT, x, y) & 3) == 0
        {
            return MaterialId::Flint;
        }
        let ox = x.div_euclid(8);
        let oy = y.div_euclid(8);
        if depth >= 8 && (stream_hash(self.geometry.seed, STREAM_COPPER, ox, oy) % 9) == 0
            && (stream_hash(self.geometry.seed, STREAM_COPPER, x, y) & 3) == 0
        {
            return MaterialId::Copper;
        }
        if depth >= 18 && (stream_hash(self.geometry.seed, STREAM_IRON, ox, oy) % 13) == 0
            && (stream_hash(self.geometry.seed, STREAM_IRON, x, y) & 3) == 0
        {
            return MaterialId::Iron;
        }
        if depth >= 22 && (stream_hash(self.geometry.seed, STREAM_LUMEN, ox, oy) % 17) == 0
            && (stream_hash(self.geometry.seed, STREAM_LUMEN, x, y) & 7) == 0
        {
            return MaterialId::Lumen;
        }

        MaterialId::Stone
    }

    /// Authoritative effective cell (sparse permanent edit overlay wins over base geology).
    pub fn cell(&self, x: i64, y: i64) -> MaterialId {
        if let Some(&edited) = self.edits.get(&(x, y)) {
            edited
        } else {
            self.sample_base(x, y)
        }
    }

    pub fn edit_count(&self) -> usize {
        self.edits.len()
    }

    /// Atomic mine operation honoring hardness & required tool tier.
    pub fn mine(&mut self, x: i64, y: i64) -> MineOutcome {
        if !self.geometry.in_bounds(x, y) {
            return MineOutcome::OutOfBounds;
        }
        let mat = self.cell(x, y);
        if mat == MaterialId::Air {
            return MineOutcome::AlreadyAir;
        }
        let spec = material_spec(mat);
        if mat == MaterialId::Bedrock {
            return MineOutcome::Unbreakable;
        }
        if self.inventory.tool_tier < spec.required_tool_tier {
            return MineOutcome::InsufficientTool {
                required_tier: spec.required_tool_tier,
                held_tier: self.inventory.tool_tier,
            };
        }
        self.edits.insert((x, y), MaterialId::Air);
        self.inventory.add(mat, u32::from(spec.drop_yield));
        MineOutcome::Mined {
            material: mat,
            yield_count: spec.drop_yield,
        }
    }

    /// Atomic place operation consuming one carried item only on success.
    pub fn place(&mut self, x: i64, y: i64, mat: MaterialId) -> PlaceOutcome {
        if !self.geometry.in_bounds(x, y) {
            return PlaceOutcome::OutOfBounds;
        }
        if self.cell(x, y) != MaterialId::Air {
            return PlaceOutcome::Occupied;
        }
        if !self.inventory.take(mat, 1) {
            return PlaceOutcome::InsufficientStock;
        }
        self.edits.insert((x, y), mat);
        PlaceOutcome::Placed
    }

    /// Encode canonical geometry descriptor, inventory, and sparse permanent edits.
    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(96 + self.edits.len() * 17);
        out.extend_from_slice(b"ELP2");
        out.extend_from_slice(&self.geometry.encode());
        out.extend_from_slice(&self.inventory.soil.to_le_bytes());
        out.extend_from_slice(&self.inventory.stone.to_le_bytes());
        out.extend_from_slice(&self.inventory.flint.to_le_bytes());
        out.extend_from_slice(&self.inventory.copper.to_le_bytes());
        out.extend_from_slice(&self.inventory.iron.to_le_bytes());
        out.extend_from_slice(&self.inventory.lumen.to_le_bytes());
        out.push(self.inventory.tool_tier);
        out.push(u8::from(self.inventory.has_flint_knife));
        out.push(u8::from(self.inventory.has_copper_pick));
        out.extend_from_slice(&(self.edits.len() as u32).to_le_bytes());
        for (&(x, y), &mat) in &self.edits {
            out.extend_from_slice(&x.to_le_bytes());
            out.extend_from_slice(&y.to_le_bytes());
            out.push(mat as u8);
        }
        out
    }

    /// Decode a saved `LivingPlanetWorld` preserving exact geometry, edits, and inventory.
    pub fn decode(bytes: &[u8]) -> Result<Self, &'static str> {
        if bytes.len() < 95 || &bytes[0..4] != b"ELP2" {
            return Err("invalid living planet header");
        }
        let geometry = WorldGeometryDescriptor::decode(&bytes[4..64])?;
        let mut c = 64usize;
        let rd_u32 = |buf: &[u8], off: &mut usize| -> Result<u32, &'static str> {
            let v = u32::from_le_bytes(buf[*off..*off + 4].try_into().map_err(|_| "truncated")?);
            *off += 4;
            Ok(v)
        };
        let soil = rd_u32(bytes, &mut c)?;
        let stone = rd_u32(bytes, &mut c)?;
        let flint = rd_u32(bytes, &mut c)?;
        let copper = rd_u32(bytes, &mut c)?;
        let iron = rd_u32(bytes, &mut c)?;
        let lumen = rd_u32(bytes, &mut c)?;
        let tool_tier = bytes[c];
        let has_flint_knife = bytes[c + 1] != 0;
        let has_copper_pick = bytes[c + 2] != 0;
        c += 3;
        let edit_count = rd_u32(bytes, &mut c)? as usize;
        let mut edits = BTreeMap::new();
        for _ in 0..edit_count {
            if c + 17 > bytes.len() {
                return Err("truncated edit record");
            }
            let x = i64::from_le_bytes(bytes[c..c + 8].try_into().map_err(|_| "bad x")?);
            let y = i64::from_le_bytes(bytes[c + 8..c + 16].try_into().map_err(|_| "bad y")?);
            let mat = match bytes[c + 16] {
                0 => MaterialId::Air,
                1 => MaterialId::Soil,
                2 => MaterialId::Stone,
                3 => MaterialId::Bedrock,
                4 => MaterialId::Flint,
                5 => MaterialId::Copper,
                6 => MaterialId::Iron,
                7 => MaterialId::Lumen,
                _ => return Err("unknown material id"),
            };
            c += 17;
            if !geometry.in_bounds(x, y) {
                return Err("edit coordinate outside world bounds");
            }
            edits.insert((x, y), mat);
        }
        Ok(Self {
            geometry,
            inventory: LivingInventory {
                soil,
                stone,
                flint,
                copper,
                iron,
                lumen,
                tool_tier,
                has_flint_knife,
                has_copper_pick,
            },
            edits,
        })
    }
}
