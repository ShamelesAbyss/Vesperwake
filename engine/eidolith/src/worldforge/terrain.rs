//! Opt-in continuous terrain profile. This is not the EWFG v1 generator.
//!
//! Coordinates follow GENESIS (x centered on zero; y grows down). Integer
//! fields share one global lattice through chunk and region boundaries. Field
//! version changes are terrain changes: a host must pin its selected profile.

pub mod character;

use super::WorldKey;
use crate::chunk::{Chunk, CHUNK_SIDE};
use crate::genesis::{self, Cell, Habitat, Layer, Matter, AREA};

/// Version of the opt-in profile, independent from the EWFG save version.
pub const TERRAIN_PROFILE_VERSION: u16 = 1;

const UNIT: i64 = 4096;

/// The major surface regime. Discrete labels describe an underlying continuous
/// profile; they do not independently move a column up or down.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Province {
    Ocean,
    Shore,
    Wetland,
    DryBasin,
    Meadow,
    Forest,
    Highlands,
    Alpine,
}

/// Surface elevation and scaled climate data at one column. Climate fields
/// range from 0 to 4096 and may directly drive material or population blends.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Column {
    pub surface_y: i32,
    pub sea_y: i32,
    pub heat: u16,
    pub moisture: u16,
    pub uplift: u16,
    pub province: Province,
}

/// Immutable generation view; stream/saves may continue using EWFG v1.
#[derive(Clone, Copy, Debug)]
pub struct TerrainProfile {
    world: genesis::World,
    width: i32,
    height: i32,
}

impl TerrainProfile {
    pub fn new(key: WorldKey) -> Self {
        let (width, height) = key.size.dimensions();
        Self {
            world: genesis::World {
                seed: key.seed,
                size: key.size,
            },
            width,
            height,
        }
    }

    /// Deterministic surface geography. Returns None outside the world.
    pub fn column(self, x: i32) -> Option<Column> {
        self.world.contains(x, 0).then(|| self.column_inside(x))
    }

    /// Resolve the same terrain sample whether or not its chunk is resident.
    pub fn cell(self, x: i32, y: i32) -> Option<Cell> {
        self.world
            .contains(x, y)
            .then(|| self.cell_inside(x, y, self.column_inside(x)))
    }

    /// Prepare one complete chunk; its output matches repeated point queries.
    pub fn generate(self, key: Chunk) -> Option<[Cell; AREA]> {
        let x = key.x.checked_mul(CHUNK_SIDE)?;
        let y = key.y.checked_mul(CHUNK_SIDE)?;
        let right = x.checked_add(CHUNK_SIDE - 1)?;
        let bottom = y.checked_add(CHUNK_SIDE - 1)?;
        if !self.world.contains(x, y) || !self.world.contains(right, bottom) {
            return None;
        }
        let cols: [Column; CHUNK_SIDE as usize] =
            std::array::from_fn(|dx| self.column_inside(x + dx as i32));
        Some(std::array::from_fn(|i| {
            let dx = i % CHUNK_SIDE as usize;
            let dy = i / CHUNK_SIDE as usize;
            self.cell_inside(x + dx as i32, y + dy as i32, cols[dx])
        }))
    }

    fn column_inside(self, x: i32) -> Column {
        let sea_y = self.world.sea();
        let edge = (x + self.width / 2).min(self.width / 2 - 1 - x);
        let shore = self.width / 8;
        let coastal_span = (self.width / 32).clamp(24, 128);
        let land = coast_blend(edge, shore, coastal_span);
        let continental_scale = (self.width / 5).clamp(256, 2_048);
        let s = self.world.seed;

        // Broad provinces set ridge amplitude; regional fields bend the
        // ridge location and finer fields texture slopes instead of creating
        // a different terrain algorithm in every biome.
        let macro_uplift = noise(s, x, 0, continental_scale, 1, 0x101);
        let warp = ((noise(s, x, 0, 384, 1, 0x102) - UNIT / 2) * 80 / UNIT) as i32;
        let regional_uplift = noise(s, x + warp, 0, 227, 1, 0x103);
        let uplift = (macro_uplift * 2 + regional_uplift) / 3;
        let ridge = UNIT - (regional_uplift * 2 - UNIT).abs();
        let hills = noise(s, x, 0, 77, 1, 0x104) - UNIT / 2;
        let detail = noise(s, x, 0, 29, 1, 0x105) - UNIT / 2;
        let mountain = smooth(((uplift - 2100) * UNIT / 1150).clamp(0, UNIT));
        let relief = 6
            + self.height as i64 * mountain * ridge / (14 * UNIT * UNIT)
            + hills * (14 + self.height as i64 / 128) / UNIT
            + detail * 6 / UNIT;
        let shelf_depth = 10
            + i64::from(self.height) * (UNIT - land) / (12 * UNIT)
            + noise(s, x, 0, 129, 1, 0x106) * 8 / UNIT;
        let delta = lerp(shelf_depth, -relief.max(3), land) as i32;
        let surface_y = (sea_y + delta).clamp(self.height / 5, self.height / 2 - 1);

        let inland = land;
        let elevation = i64::from((sea_y - surface_y).max(0));
        let windward = noise(s, x - 90, 0, continental_scale, 1, 0x107);
        let maritime = (UNIT - inland) / 4;
        let rain_shadow = mountain * (UNIT - windward) / (3 * UNIT);
        let moisture = ((2 * noise(s, x, 0, continental_scale, 1, 0x108)
            + noise(s, x, 0, 233, 1, 0x109))
            / 3
            + maritime
            - rain_shadow)
            .clamp(0, UNIT) as u16;
        let heat = ((2 * noise(s, x, 0, continental_scale, 1, 0x10a)
            + noise(s, x, 0, 321, 1, 0x10b))
            / 3
            - elevation * UNIT / (i64::from(self.height) / 3))
            .clamp(0, UNIT) as u16;

        let province = match (surface_y - sea_y, heat, moisture, uplift) {
            (4.., _, _, _) => Province::Ocean,
            (-3..=3, _, _, _) => Province::Shore,
            (_, 0..=1220, _, 2200..) => Province::Alpine,
            (_, _, _, 2700..) => Province::Highlands,
            (_, _, 2930.., _) => Province::Wetland,
            (_, 2050.., 0..=1480, _) => Province::DryBasin,
            (_, _, 2075.., _) => Province::Forest,
            _ => Province::Meadow,
        };
        Column {
            surface_y,
            sea_y,
            heat,
            moisture,
            uplift: uplift as u16,
            province,
        }
    }

    fn cell_inside(self, x: i32, y: i32, col: Column) -> Cell {
        // Existing independent sky islands are useful star/sky terrain; only
        // keep them where this profile leaves enough space for aboveground air.
        if y < self.height / 8 && y < col.surface_y {
            return self.world.cell(x, y).expect("validated coordinates");
        }
        let depth = y - col.surface_y;
        let (layer, habitat) = if depth < (self.height / 28).max(10) {
            let habitat = match col.province {
                Province::Ocean if x < 0 => Habitat::AuroralSea,
                Province::Ocean => Habitat::Dreadtide,
                Province::Shore | Province::Wetland => Habitat::Lanternfen,
                Province::DryBasin => Habitat::Sunscar,
                Province::Meadow => Habitat::Windgrass,
                Province::Forest => Habitat::Cloudpine,
                Province::Highlands => Habitat::VitrialSteppe,
                Province::Alpine => Habitat::Rimepeak,
            };
            (Layer::Surface, habitat)
        } else if y < self.height / 2 {
            let habitat = if col.moisture > 2260 { Habitat::Sporewood } else { Habitat::Rootlands };
            (Layer::Rootlands, habitat)
        } else if y < self.height * 5 / 8 {
            let habitat = if noise(self.world.seed, x, y, 159, 109, 0x10c) > 2670 {
                Habitat::CrystalVault
            } else {
                Habitat::HollowDeeps
            };
            (Layer::HollowDeeps, habitat)
        } else if y < self.height * 3 / 4 {
            (Layer::BuriedAges, Habitat::BuriedAges)
        } else if y < self.height * 7 / 8 {
            (Layer::AbyssalCrust, Habitat::AbyssalCrust)
        } else {
            (Layer::Infernum, Habitat::Infernum)
        };

        let matter = if y >= self.height - 2 {
            Matter::Bedrock
        } else if depth < 0 {
            if y >= col.sea_y { Matter::Water } else { Matter::Air }
        } else if layer == Layer::Infernum {
            self.infernum(x, y)
        } else if depth <= 4 {
            match col.province {
                Province::Shore | Province::Ocean | Province::DryBasin => Matter::Sand,
                Province::Alpine if depth <= 1 => Matter::Ice,
                _ => Matter::Soil,
            }
        } else if depth >= 9 && self.cave(x, y, depth, col.surface_y - col.sea_y) {
            Matter::Air
        } else {
            Matter::Stone
        };
        Cell { layer, habitat, matter }
    }

    fn infernum(self, x: i32, y: i32) -> Matter {
        let s = self.world.seed;
        let base_lava_y = self.height * 15 / 16;
        let ceiling_y = self.height * 7 / 8
            + 2
            + (noise(s, x, 0, 105, 1, 0x111) * 10 / UNIT) as i32;
        let floor_y = self.height - self.height / 40
            + ((noise(s, x, 0, 67, 1, 0x113) - UNIT / 2) * 12 / UNIT) as i32;
        // Domain-warped ridge fields plant obsidian shelves in the lava, with
        // submerged roots and air on both sides above the common magma level.
        let warp = ((noise(s, x, y, 151, 47, 0x114) - UNIT / 2) * 54 / UNIT) as i32;
        let ridge = noise(s, x + warp, y, 83, 81, 0x115);
        let threshold = 3180 - i64::from((y - base_lava_y).clamp(0, 45)) * 9;
        if y <= ceiling_y || y >= floor_y || ridge > threshold {
            Matter::Obsidian
        } else if y >= base_lava_y {
            Matter::Lava
        } else {
            Matter::Air
        }
    }

    fn cave(self, x: i32, y: i32, depth: i32, below_sea: i32) -> bool {
        let seed = self.world.seed;
        let warp = ((noise(seed, x, y, 101, 61, 0x10d) - UNIT / 2) * 57 / UNIT) as i32;
        let tunnel = noise(seed, x + warp, y, 50, 21, 0x10e);
        let chambers = noise(seed, x, y, 111, 73, 0x10f);
        let faults = noise(seed, x, y, 211, 137, 0x110);
        // Near shore, taper shallow cave mouths instead of clipping entire
        // columns. Marine rock thickens with ocean depth, but deep caves
        // use the same continuous fields as their inland counterparts.
        let marine = smooth(i64::from((below_sea + 6).clamp(0, 42)) * UNIT / 42);
        let cover = 18 + below_sea.clamp(0, 74);
        let near_floor = UNIT - smooth(i64::from((depth - 9).clamp(0, cover)) * UNIT / i64::from(cover));
        let seal = marine * near_floor / UNIT;
        let shallow = UNIT - smooth(i64::from((depth - 9).clamp(0, 14)) * UNIT / 14);
        let suppression = seal * 3 / 4 + shallow / 4;
        let tunnel_width = (95 + faults / 20) * (UNIT - suppression) / UNIT;
        let chamber_floor = 3470 + suppression * 754 / UNIT;
        (tunnel - UNIT / 2).abs() < tunnel_width || chambers > chamber_floor
    }
}

fn coast_blend(edge: i32, midpoint: i32, span: i32) -> i64 {
    let p = i64::from((edge - midpoint + span).clamp(0, 2 * span));
    smooth(p * UNIT / i64::from(2 * span))
}

fn smooth(t: i64) -> i64 {
    t * t * (3 * UNIT - 2 * t) / (UNIT * UNIT)
}

fn lerp(a: i64, b: i64, t: i64) -> i64 {
    (a * (UNIT - t) + b * t) / UNIT
}

fn value(seed: i64, x: i32, y: i32, channel: u64) -> i64 {
    let mut z = (seed as u64)
        .wrapping_add((x as i64 as u64).wrapping_mul(0x9e37_79b9_7f4a_7c15))
        ^ (y as i64 as u64).wrapping_mul(0xbf58_476d_1ce4_e5b9)
        ^ channel.wrapping_mul(0x94d0_49bb_1331_11eb);
    z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    ((z ^ (z >> 31)) & 4095) as i64
}

fn noise(seed: i64, x: i32, y: i32, sx: i32, sy: i32, channel: u64) -> i64 {
    let (i, j) = (x.div_euclid(sx), y.div_euclid(sy));
    let u = smooth(i64::from(x.rem_euclid(sx)) * UNIT / i64::from(sx));
    let v = smooth(i64::from(y.rem_euclid(sy)) * UNIT / i64::from(sy));
    lerp(
        lerp(value(seed, i, j, channel), value(seed, i + 1, j, channel), u),
        lerp(value(seed, i, j + 1, channel), value(seed, i + 1, j + 1, channel), u),
        v,
    )
}
