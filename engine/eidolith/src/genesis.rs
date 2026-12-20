//! GENESIS v1. New worlds only. Coordinates grow down from the sky ceiling.
//! These are simulation descriptors, never atlas indices or save-v1 tiles.
use crate::chunk::{Chunk, CHUNK_SIDE};
pub mod ecology;
pub mod sites;
pub mod sky;
pub const VERSION: u16 = 1;
pub const AREA: usize = (CHUNK_SIDE * CHUNK_SIDE) as usize;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Size {
    Tiny,
    Small,
    Medium,
    Large,
    Vast,
    Colossal,
    Titanic,
}
impl Size {
    pub const ALL: [Self; 7] = [
        Self::Tiny,
        Self::Small,
        Self::Medium,
        Self::Large,
        Self::Vast,
        Self::Colossal,
        Self::Titanic,
    ];
    pub fn dimensions(self) -> (i32, i32) {
        [
            (1024, 512),
            (2048, 768),
            (4096, 1024),
            (8192, 1536),
            (16384, 2048),
            (32768, 3072),
            (131072, 4096),
        ][self as usize]
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Layer {
    AstralFrontier,
    EmpyreanReach,
    Surface,
    Rootlands,
    HollowDeeps,
    BuriedAges,
    AbyssalCrust,
    Infernum,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Habitat {
    AstralFrontier,
    Cloudgardens,
    ZephyrIsles,
    EmpyreanCities,
    Thunderwreath,
    AuroralSea,
    Dreadtide,
    Lanternfen,
    VitrialSteppe,
    Sunscar,
    Rimepeak,
    Windgrass,
    Cloudpine,
    Rootlands,
    Sporewood,
    CrystalVault,
    HollowDeeps,
    BuriedAges,
    AbyssalCrust,
    Infernum,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Matter {
    Air,
    Water,
    Lava,
    Soil,
    Stone,
    Ice,
    Reef,
    Sand,
    Aetherstone,
    Obsidian,
    Bedrock,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Cell {
    pub layer: Layer,
    pub habitat: Habitat,
    pub matter: Matter,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct World {
    pub size: Size,
    pub seed: i64,
}
impl World {
    /// Entropy is provided once by the platform. Retain the resulting signed seed.
    pub fn choose(size: Size, custom: Option<i64>, random: impl FnOnce() -> i64) -> Self {
        Self {
            size,
            seed: custom.unwrap_or_else(random),
        }
    }
    pub fn contains(self, x: i32, y: i32) -> bool {
        let (w, h) = self.size.dimensions();
        (-w / 2..w / 2).contains(&x) && (0..h).contains(&y)
    }
    pub fn sea(self) -> i32 {
        self.size.dimensions().1 * 5 / 16
    }
    fn roll(self, x: i32, y: i32, salt: u64) -> u64 {
        let mut z = (self.seed as u64).wrapping_add(salt.wrapping_mul(0x9e3779b97f4a7c15))
            ^ (x as u32 as u64 | ((y as u32 as u64) << 32));
        z = (z ^ (z >> 30)).wrapping_mul(0xbf58476d1ce4e5b9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94d049bb133111eb);
        z ^ (z >> 31)
    }
    // Continuous integer field on an unbounded lattice. No chunk-local RNG.
    pub(crate) fn field(self, x: i32, y: i32, sx: i32, sy: i32, salt: u64) -> i32 {
        let (i, j) = (x.div_euclid(sx), y.div_euclid(sy));
        let (u, v) = (x.rem_euclid(sx), y.rem_euclid(sy));
        let row = |k| {
            ((self.roll(i, k, salt) & 255) as i32 * (sx - u)
                + (self.roll(i + 1, k, salt) & 255) as i32 * u)
                / sx
        };
        (row(j) * (sy - v) + row(j + 1) * v) / sy
    }
    fn coast(self, x: i32) -> Option<Habitat> {
        let w = self.size.dimensions().0;
        if x < -3 * w / 8 {
            Some(Habitat::AuroralSea)
        } else if x >= 3 * w / 8 {
            Some(Habitat::Dreadtide)
        } else {
            None
        }
    }
    fn ground(self, x: i32) -> i32 {
        let (w, h) = self.size.dimensions();
        let sea = self.sea();
        let edge = (x + w / 2).min(w / 2 - 1 - x);
        let surf = self.field(x, 0, 38, 1, 1);
        if edge < w / 8 {
            let trench = if x >= 0 {
                (w / 32 - (edge - w / 24).abs()).max(0) * h / (w / 2)
            } else {
                0
            };
            return sea
                + 8
                + (h / 20 + surf / 15) * edge.min(w / 8 - 1).min((w / 8 - edge) * 4) / (w / 8 - 1)
                + trench;
        }
        let relief = self.field(x, 0, 117, 1, 2) * h / 8192 + surf / 19;
        let blend = (x.abs() - 8).clamp(0, 96);
        (sea - 5 - relief * blend / 96 * (edge - w / 8).min(64) / 64).max(h / 4 + 3)
    }
    pub fn surface(self, x: i32) -> Option<i32> {
        self.contains(x, 0).then(|| self.ground(x))
    }
    fn sky(self, x: i32, y: i32) -> Cell {
        let h = self.size.dimensions().1;
        let astral = y < h / 8;
        let span = if astral { 96 } else { 192 };
        let sector = x.div_euclid(span);
        let key = self.roll(sector, 0, if astral { 5 } else { 6 });
        let center = if astral { h / 16 } else { h * 13 / 64 };
        let row = center + (key % ((h / 32) as u64)) as i32 - h / 64;
        let radius = span / 6 + ((key >> 12) as i32).rem_euclid(span / 4);
        let distance = (x.rem_euclid(span) - span / 2).abs();
        let top = row + self.field(x, 0, 16, 1, 8) / 64;
        let habitat = if astral {
            Habitat::AstralFrontier
        } else {
            [
                Habitat::Cloudgardens,
                Habitat::ZephyrIsles,
                Habitat::EmpyreanCities,
                Habitat::Thunderwreath,
            ][(sector + self.roll(0, 0, 9) as u8 as i32).rem_euclid(4) as usize]
        };
        // Separate high shelf band, with a clear air gap above the lower islands.
        if !astral && y < h * 3 / 16 {
            let (edge, summit, base) = self.shelf(x);
            let matter = if edge >= 0 && y >= summit && y < base {
                if y == summit && habitat == Habitat::Cloudgardens {
                    Matter::Soil
                } else {
                    Matter::Aetherstone
                }
            } else {
                Matter::Air
            };
            return Cell {
                layer: Layer::EmpyreanReach,
                habitat,
                matter,
            };
        }
        let thickness = (radius - distance) / 3 + 1;
        let matter = if distance <= radius && (top..top + thickness).contains(&y) {
            if y == top && habitat == Habitat::Cloudgardens {
                Matter::Soil
            } else {
                Matter::Aetherstone
            }
        } else {
            Matter::Air
        };
        Cell {
            layer: if astral {
                Layer::AstralFrontier
            } else {
                Layer::EmpyreanReach
            },
            habitat,
            matter,
        }
    }
    fn sample(self, x: i32, y: i32, ground: i32) -> Cell {
        use Layer::*;
        use Matter::*;
        let h = self.size.dimensions().1;
        let sea = self.sea();
        if y < h / 4 && y < ground {
            return self.sky(x, y);
        }
        let depth = y - ground;
        let layer = if depth < h / 32 {
            Surface
        } else if y < h * 8 / 16 {
            Rootlands
        } else if y < h * 10 / 16 {
            HollowDeeps
        } else if y < h * 12 / 16 {
            BuriedAges
        } else if y < h * 14 / 16 {
            AbyssalCrust
        } else {
            Infernum
        };
        let habitat = match layer {
            Surface => self.coast(x).unwrap_or_else(|| {
                let sector = x.div_euclid(96);
                if x.abs() <= 12 {
                    Habitat::Lanternfen
                } else {
                    [
                        Habitat::Lanternfen,
                        Habitat::VitrialSteppe,
                        Habitat::Sunscar,
                        Habitat::Rimepeak,
                        Habitat::Windgrass,
                        Habitat::Cloudpine,
                    ][(self.roll(sector, 0, 14) % 6) as usize]
                }
            }),
            Rootlands => {
                if self.field(x, y, 80, 40, 16) > 148 {
                    Habitat::Sporewood
                } else {
                    Habitat::Rootlands
                }
            }
            HollowDeeps => {
                if self.field(x, y, 106, 60, 17) > 140 {
                    Habitat::CrystalVault
                } else {
                    Habitat::HollowDeeps
                }
            }
            BuriedAges => Habitat::BuriedAges,
            AbyssalCrust => Habitat::AbyssalCrust,
            Infernum => Habitat::Infernum,
            _ => unreachable!(),
        };
        let matter = if y >= h - 2 {
            Bedrock
        } else if depth < 0 {
            if y < sea {
                Air
            } else if habitat == Habitat::AuroralSea
                && depth >= -4
                && self.field(x, y, 9, 8, 18) > 158
            {
                Reef
            } else {
                Water
            }
        } else if layer == Infernum {
            let floor = h - h / 32 + self.field(x, 0, 27, 1, 20) / 24 - 5;
            // Root dry volcanic shelves in the seabed. One narrow ridge per
            // 128 columns leaves continuous lava between successive islands.
            let sector = x.div_euclid(128);
            let center = 16 + 32 * (self.roll(sector, 0, 71) % 4) as i32;
            let flank = (x.rem_euclid(128) - center).abs();
            let summit = h - h / 16 - 7;
            let ridge = y >= summit && flank <= 7 + ((y - summit) / 4).min(6);
            if ridge || y >= floor || y < h * 14 / 16 + self.field(x, 0, 24, 1, 21) / 24 {
                Obsidian
            } else if y >= h - h / 16 {
                Lava
            } else {
                Air
            }
        } else if depth < 5 {
            match habitat {
                Habitat::Sunscar | Habitat::AuroralSea | Habitat::Dreadtide => Sand,
                Habitat::Rimepeak => Ice,
                _ => Soil,
            }
        } else {
            let fissure = self.field(x, y, 32, 15, 22);
            let chamber = self.field(x, y, 66, 32, 23);
            if depth >= 8 && ((fissure - 128).abs() < 14 || chamber > 175) {
                Air
            } else {
                Stone
            }
        };
        Cell {
            layer,
            habitat,
            matter,
        }
    }
    pub fn cell(self, x: i32, y: i32) -> Option<Cell> {
        self.contains(x, y)
            .then(|| self.sample(x, y, self.ground(x)))
    }
    /// Feed keys from chunk::plan. Reject outside rings before scaling coordinates.
    pub fn generate(self, key: Chunk) -> Option<[Cell; AREA]> {
        let left = key.x.checked_mul(CHUNK_SIDE)?;
        let top = key.y.checked_mul(CHUNK_SIDE)?;
        if !self.contains(left, top) {
            return None;
        }
        let heights: [i32; CHUNK_SIDE as usize] =
            std::array::from_fn(|i| self.ground(left + i as i32));
        Some(std::array::from_fn(|i| {
            let col = i % CHUNK_SIDE as usize;
            self.sample(left + col as i32, top + i as i32 / CHUNK_SIDE, heights[col])
        }))
    }
}
pub mod stream;
