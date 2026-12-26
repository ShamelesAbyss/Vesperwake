//! Watershed, the third Continental terrain profile. World coordinates are
//! absolute until projected into the Surveyor save. No mutable RNG or slot ID.
use super::{
    terrain::{Column, Province},
    world_plan::*,
    WorldKey,
};
use crate::genesis::{Cell, Habitat, Layer, Matter};
use std::sync::Arc;
pub const VERSION: u16 = 3;
/// Vesperwake VPC1 identity, not an upstream Profile discriminant.
pub const COSMO_RIVER: u16 = 4;
pub const UNIFIED: u16 = 5;
pub(crate) mod atlas;
mod forge;
pub use forge::ForgeConfig;
use forge::*;
use super::cosmogenesis::{self as vi, CosmoMatter as Rock};
pub fn marker(profile: u16) -> u8 {
    match profile {
        VERSION => b'W',
        COSMO_RIVER => b'C',
        UNIFIED => b'U',
        _ => 0,
    }
}

fn mix(mut x: u64) -> u64 {
    x = (x ^ (x >> 30)).wrapping_mul(0xbf58476d1ce4e5b9);
    x = (x ^ (x >> 27)).wrapping_mul(0x94d049bb133111eb);
    x ^ (x >> 31)
}
#[derive(Copy, Clone, Debug)]
struct Field(u64);
impl Field {
    fn rank(self, family: u64, x: i32, y: i32) -> u64 {
        mix(self.0
            ^ mix(family)
            ^ (x as u64).wrapping_mul(0x9e3779b97f4a7c15)
            ^ (y as u64).wrapping_mul(0xdb4f0b9175ae2165))
    }
    // Signed value noise in Q10. Euclidean division gives seams the same
    // ownership on either side of zero.
    fn noise(self, family: u64, x: i32, y: i32, w: i32, h: i32) -> i32 {
        let a = x.div_euclid(w);
        let b = y.div_euclid(h);
        let ease = |t: i32| t * t / 1024 * (3072 - 2 * t) / 1024;
        let t = ease(x.rem_euclid(w) * 1024 / w);
        let lerp = |l: i32, r: i32, v: i32| l + (r - l) * v / 1024;
        let row = |j| {
            lerp(
                (self.rank(family, a, j) >> 53) as i32 - 1024,
                (self.rank(family, a + 1, j) >> 53) as i32 - 1024,
                t,
            )
        };
        if y == 0 {
            return row(0);
        }
        lerp(row(b), row(b + 1), ease(y.rem_euclid(h) * 1024 / h))
    }
}
#[derive(Clone, Copy, Debug)]
struct Bank {
    c: Column,
    habitat: Habitat,
    water: i32,
    flint: bool,
    crack: bool,
}
#[derive(Clone, Debug)]
pub struct Watershed {
    pub config: ForgeConfig,
    forge: Option<vi::WorldPlan>,
    pub(crate) infinitum: bool,
    field: Field,
    banks: Box<[Bank]>,
    height: i32,
    west: i32,
    east: i32,
    pub dawn_west: bool,
    pub(crate) atlas: Option<Box<atlas::Atlas>>,
}
impl Watershed {
    fn bank(&self, x: i32) -> Option<Bank> {
        self.banks
            .get(x.checked_add(self.banks.len() as i32 / 2)? as usize)
            .copied()
    }
    pub fn column(&self, x: i32) -> Option<Column> {
        Some(self.bank(x)?.c)
    }
    /// World coordinates, including the dry bank itself where there is no water.
    pub fn water_top(&self, x: i32) -> Option<i32> {
        Some(self.bank(x)?.water)
    }
    pub fn flint(&self, x: i32, y: i32) -> bool {
        self.bank(x)
            .is_some_and(|b| b.flint && (0..=1).contains(&(y - b.c.surface_y)))
    }
    pub fn priority(&self, domain: u64, x: i32, y: i32) -> u64 {
        self.field.rank(domain, x, y)
    }
    fn geography(key: WorldKey, forge: Option<vi::WorldPlan>, config: ForgeConfig) -> Self {
        let dial = |slot| config.value(slot);
        let (width, height) = key.size.dimensions();
        let edge = width / 2;
        let sea = key.base().sea();
        let f = Field(mix(key.seed as u64
            ^ (width as u64).rotate_left(37)
            ^ 0x5741544552530003));
        let scale = |d| width / 14 + (f.rank(d, 0, 0) % (width as u64 / 10)) as i32;
        let (west, east) = forge.as_ref().map_or_else(
            || (-edge + scale(1), edge - scale(2)),
            |p| (p.coast.west_reach_x, p.coast.east_reach_x),
        );
        // Even the widest ocean leaves at least 460 inland columns on Tiny.
        let shift = dial(OCEAN) * width / if dial(OCEAN) < 0 { 36 } else { 20 };
        let (west, east) = (west + shift, east - shift);
        let sea = forge.as_ref().map_or(sea, |p| p.sea_y);
        let dawn_west = f.rank(3, 0, 0) & 1 == 1;
        let range = 68 + (f.rank(4, 0, 0) % 100) as i32;
        let fold = 20 + (f.rank(5, 0, 0) % 29) as i32;
        let surface_changed = config.surface_changed();
        let mut banks = Vec::with_capacity(width as usize);
        for x in -edge..edge {
            let n = |d, w| f.noise(d, x, 0, w, 1);
            let inland = (x - west).min(east - x);
            let wet = (2048 + n(16, 91) + n(17, 23)).clamp(0, 4095);
            let wet = forge
                .as_ref()
                .map_or(wet, |p| (wet + i32::from(p.region_for_x(x).moisture)) / 2);
            let wet = config.climate(wet, 2048);
            let crest = n(10, range) + n(11, fold) / 2;
            let fault = n(12, 35);
            let ridge = crest.max(0) * crest.max(0) / 26000;
            let shoulder = (fault - 280).clamp(0, 96) / 8;
            let rill = n(13, 54) + n(14, 17) / 3;
            let valley = 166 + dial(VALLEY) * 42;
            let cut = (valley - rill.abs()).max(0) * (3 + wet / 500) / valley;
            let hill = (16 + crest / 62 + ridge + shoulder + n(15, 12) / 230 - cut).max(1);
            let mut rise = hill * inland.clamp(0, 42) / 42;
            if inland < 0 {
                let shelf = (-inland / 3).min(34);
                let trench = (n(22, 24) - 300).max(0) / 22;
                let island = (n(23, 16) - 525 + dial(ISLAND) * 125).max(0) / 13;
                rise = -1 - (shelf + trench + n(24, 8) / 260 - island).max(-9);
                if inland >= -6 || edge - x.abs() < 8 {
                    rise = rise.min(-1);
                }
            }
            // A V4 roof keeps the regional relief, drainage and fault throws
            // of VI. Blend the local Watershed cuts into its shoulders before
            // selecting any spawn, ore, entrance or mill. V3 never enters here.
            if let Some(p) = &forge {
                let relief = p.sea_y - p.surface_y(x);
                rise = if inland < 0 {
                    ((2 * relief + rise) / 3).min(-1)
                } else {
                    let ramp = inland.clamp(0, 18);
                    let ridge = (2 * relief + p.fault_offset_at(x) + rise) / 3;
                    (rise * (18 - ramp) + ridge.max(1) * ramp) / 18
                };
            }
            let mut islet = false;
            if inland < 0 {
                if dial(ISLAND) != 0 || dial(COAST) != 0 || dial(OCEAN) != 0 {
                    rise = config.shelf(f, x, edge, inland, rise);
                    islet = rise >= 0;
                }
            } else {
                let ramp = inland.min(24);
                let peak = (crest.max(0) / 118 + rise / 8).max(0);
                let lift = dial(ELEVATION) * 5 + dial(MOUNTAIN) * peak
                    + dial(ROUGH).max(0) * n(15, 12) / 280
                    + dial(FAULT) * shoulder / 2
                    - dial(VALLEY) * (400 - rill.abs()).max(0) / 120;
                rise = (rise + ramp * lift / 24).max(0);
            }
            let mut surface = sea - rise;
            let heat = (2260 + n(19, 105) + n(20, 32) / 2 - rise.max(0) * 22).clamp(0, 4095);
            let heat = forge
                .as_ref()
                .map_or(heat, |p| (heat + i32::from(p.region_for_x(x).heat)) / 2);
            let heat = config.climate(heat, 1800);
            let mut water = surface;
            let channel = rill.abs() < 119 + 32 * dial(RIVER) && wet > 1740;
            let (province, habitat) = if islet {
                if rise >= 3 && wet > 2000 {
                    (Province::Forest, Habitat::Cloudpine)
                } else {
                    (Province::Shore, Habitat::Windgrass)
                }
            } else if inland < 0 {
                water = sea.min(surface);
                (
                    Province::Ocean,
                    if (x < 0) == dawn_west {
                        Habitat::AuroralSea
                    } else {
                        Habitat::Dreadtide
                    },
                )
            } else if inland < 7 {
                (Province::Shore, Habitat::Windgrass)
            } else if wet > 2880 - dial(WETLAND) * 215 && rise < 34 || channel {
                (Province::Wetland, Habitat::Lanternfen)
            } else if heat < 715 + dial(SNOW) * 205 || rise > 59 - dial(SNOW) * 9 {
                (Province::Alpine, Habitat::Rimepeak)
            } else if wet < 1450 + dial(DESERT) * 192 && heat > 2090 - dial(DESERT) * 125 {
                (Province::DryBasin, Habitat::Sunscar)
            } else if fault > 355 || wet < 1350 {
                (Province::Highlands, Habitat::VitrialSteppe)
            } else if heat < 1620 + dial(FOREST) * 120 || wet > 2420 - dial(FOREST) * 119 {
                (Province::Forest, Habitat::Cloudpine)
            } else {
                (Province::Meadow, Habitat::Windgrass)
            };
            // Follow low, moist catchments; the spill pass below sets the waterline.
            if inland >= 7 && channel && dial(RIVER) > 0 {
                surface += 1 + (119 + 32 * dial(RIVER) - rill.abs()) * dial(RIVER) / 150;
                water = surface;
            }
            // Faults reach the daylight surface only where exposed, away from
            // unconsolidated banks. Surface stone is a band, not a reward drop.
            let crack = inland > 12
                && rise > 6
                && (fault + n(26, 14) / 2).abs() < 56 + dial(FAULT) * 12
                && wet < 2550
                && crest > 32;
            let flint = inland >= 7
                && !crack
                && !matches!(province, Province::DryBasin | Province::Wetland)
                && n(25, 9) > 456;
            surface = surface.max(height / 6);
            if surface_changed {
                water = water.min(surface);
                rise = sea - surface;
            }
            banks.push(Bank {
                c: Column {
                    surface_y: surface,
                    sea_y: sea,
                    province,
                    moisture: wet as u16,
                    heat: heat as u16,
                    uplift: rise.max(0) as u16,
                },
                habitat,
                water,
                flint,
                crack,
            });
        }
        // A negative roughness actually removes short ridges, rather than
        // inverting the noise and adding another set of steep slopes.
        if dial(ROUGH) < 0 {
            let start = (west + edge + 7) as usize;
            let end = (east + edge - 7) as usize;
            let radius = (-dial(ROUGH) * 3) as usize;
            let span = 2 * radius + 1;
            let mut trailing = [0; 19];
            let mut sum = 0;
            for i in start..end {
                let slot = (i - start) % span;
                let original = banks[i].c.surface_y;
                sum += original - trailing[slot];
                trailing[slot] = original;
                if i + 1 >= start + span {
                    let b = &mut banks[i - radius];
                    let y = (sum + radius as i32) / span as i32;
                    b.c.surface_y = y;
                    b.c.uplift = (sea - y).max(0) as u16;
                    b.water = y;
                }
            }
        }
        // On long continental traversals, weather steep banks from both
        // directions before surveying drainage or fitting the settlements.
        // A hero can cross the deposited talus without spending the world's
        // entire edit budget on repeated footholds. The old profiles and
        // configurations affecting only the sky, trees or geology stay exact.
        if width >= 32_768 && [ELEVATION, MOUNTAIN, ROUGH, OCEAN, VALLEY, FAULT, RIVER]
            .into_iter().any(|slot| dial(slot) != 0)
        {
            let land = &mut banks[(west + edge + 4) as usize..(east + edge - 3) as usize];
            for reverse in [false, true] {
                let mut lip = height;
                for step in 0..land.len() {
                    let i = if reverse { land.len() - step - 1 } else { step };
                    let b = &mut land[i];
                    if b.c.surface_y > lip + 1 {
                        b.c.surface_y = lip + 1;
                        b.c.uplift = (sea - b.c.surface_y).max(0) as u16;
                        b.water = b.c.surface_y;
                        b.crack = false;
                    }
                    lip = b.c.surface_y;
                }
            }
        }
        let pools = dial(RESERVOIR);
        // Additional catchments must be in moist valleys. Select candidates
        // first so filling one column never changes its neighbour's survey.
        let basin = |b: &Bank| b.c.province == Province::Wetland
            || (pools > 0 && i32::from(b.c.moisture) >= 2570 - pools * 245
                && b.c.surface_y > sea - 19 - pools * 7 && !b.flint && !b.crack);
        let horizon = (18 + pools * 5) as usize;
        // Fill enclosed drainage basins only to the lower spill lip. Scan
        // both directions before changing any column. Cap basin width.
        let mut i = (west + edge + 7) as usize;
        while i < (east + edge - 7) as usize {
            if !basin(&banks[i]) {
                i += 1;
                continue;
            }
            let start = i;
            while i < (east + edge - 7) as usize && basin(&banks[i]) {
                i += 1;
            }
            for j in start..i {
                let floor = banks[j].c.surface_y;
                let lip = (j.saturating_sub(horizon).max(start - 1)..j)
                    .map(|a| banks[a].c.surface_y)
                    .min()
                    .unwrap_or(floor)
                    .max(
                        (j + 1..=(j + horizon).min(i))
                            .map(|a| banks[a].c.surface_y)
                            .min()
                            .unwrap_or(floor),
                    );
                banks[j].water = floor.min(lip.max(floor - 4 - pools));
            }
        }
        Self {
            config,
            forge,
            infinitum:false,
            field: f,
            banks: banks.into_boxed_slice(),
            height,
            west,
            east,
            dawn_west,
            atlas: None,
        }
    }
    pub fn build(key: WorldKey) -> Option<WorldPlan> {
        Self::settle(key, None, None)
    }
    pub fn overdrive(key: WorldKey) -> Option<WorldPlan> {
        let desc = vi::WorldDescriptor::new(key.size, key.seed, vi::ModifierFlags::FAULT_SEASON);
        Self::settle(key, Some(vi::WorldPlan::build(desc)), None)
    }
    pub fn unified(key: WorldKey) -> Option<WorldPlan> {
        Self::configured(key, ForgeConfig::default())
    }
    pub fn configured(key: WorldKey, config: ForgeConfig) -> Option<WorldPlan> {
        if !config.valid() || key.id == [0; 16] {
            return None;
        }
        let desc = vi::WorldDescriptor::new(key.size, key.seed, vi::ModifierFlags::FAULT_SEASON);
        Self::settle(key, Some(vi::WorldPlan::build(desc)), Some(config))
    }
    fn settle(key: WorldKey, forge: Option<vi::WorldPlan>, config: Option<ForgeConfig>) -> Option<WorldPlan> {
        if key.id == [0; 16] {
            return None;
        }
        let unified = config.is_some();
        let mut land = Self::geography(key, forge, config.unwrap_or_default());
        land.infinitum = unified;
        if unified { land.reserve_atlas()?; }
        let (width, height) = key.size.dimensions();
        let sea_y = land
            .forge
            .as_ref()
            .map_or_else(|| key.base().sea(), |p| p.sea_y);
        let mut spans: Vec<SurfaceRegionSpan> = Vec::new();
        let mut spawn = None;
        let mut mill = None;
        let mut discovery = None;
        let mut fissure = None;
        let mut best = [0; 4];
        let mut choose = |slot: usize, x, y, option: &mut Option<(i32, i32)>| {
            let score = land.priority(100 + slot as u64, x, y);
            if score > best[slot] || option.is_none() {
                best[slot] = score;
                *option = Some((x, y));
            }
        };
        for x in -width / 2..width / 2 {
            let b = land.bank(x)?;
            let y = b.c.surface_y;
            match spans.last_mut() {
                Some(s) if s.province == b.c.province => s.right = x,
                _ => spans.push(SurfaceRegionSpan {
                    left: x,
                    right: x,
                    province: b.c.province,
                }),
            }
            if x < land.west + 8 || x > land.east - 8 || b.water < y {
                continue;
            }
            if b.crack {
                choose(3, x, y, &mut fissure);
                continue;
            }
            if b.flint {
                choose(2, x, y, &mut discovery);
                continue;
            }
            let firm = |dx: i32, delta: u32| {
                land.bank(x + dx).is_some_and(|q| {
                    !q.crack && q.water == q.c.surface_y && y.abs_diff(q.c.surface_y) <= delta
                })
            };
            // The sluice needs two dry abutments, a crest, a three-bay sill
            // and a lower lip on its downstream side. Never grade a road.
            if x != 0
                && (-2..=2).all(|i| firm(i, 0))
                && [-3, 3].iter().all(|&i| firm(i, 1))
                && land.bank(x + 3 * x.signum())?.c.surface_y >= y
                && (-3..=3).all(|i| land.bank(x + i).is_some_and(|q| !q.flint))
            {
                choose(1, x, y, &mut mill);
            }
        }
        // Select independently from safe standing basins. A rejected column
        // is not modified. No building is required for landing.
        for x in land.west + 9..land.east - 9 {
            let b = land.bank(x)?;
            let y = b.c.surface_y;
            if b.flint
                || matches!(b.c.province, Province::DryBasin | Province::Alpine)
                || mill.is_some_and(|(a, _)| x.abs_diff(a) < 8)
                || !(-3..=3).all(|i| {
                    land.bank(x + i).is_some_and(|q| {
                        !q.crack && q.water == q.c.surface_y && q.c.surface_y.abs_diff(y) <= 1
                    })
                })
            {
                continue;
            }
            choose(0, x, y, &mut spawn);
        }
        if let Some(atlas) = &land.atlas {
            spawn = Some(atlas.spawn);
            mill = Some(atlas.places[2]);
            discovery = Some(atlas.entrance);
            fissure = fissure.filter(|&(x,_)| atlas.places.iter().all(|&(a,_)| a.abs_diff(x)>8));
        }
        let (spawn_x, spawn_y) = spawn?;
        let mut reservations = vec![];
        let mut site = |kind, x: i32, y: i32, half: i32, up, down| {
            reservations.push(SiteReservation {
                kind,
                left: x - half,
                right: x + half,
                top: y - up,
                bottom: y + down,
                anchor_x: x,
                anchor_y: y,
            });
        };
        if let Some((x, y)) = mill {
            site(ReservationKind::AqueductSpan, x, y, 3, 6, 1);
            site(ReservationKind::SluiceChamber, x, y + 2, 1, 0, 8);
        }
        if let Some((x, y)) =
            discovery.filter(|(x, _)| mill.map_or(true, |(a, _)| a.abs_diff(*x) > 3))
        {
            site(ReservationKind::EarlyDiscovery, x, y, 0, 0, 1);
        }
        if let Some((x, y)) =
            fissure.filter(|(x, _)| mill.map_or(true, |(a, _)| a.abs_diff(*x) > 4))
        {
            site(ReservationKind::DescentMouth, x, y, 0, 0, 4);
        }
        let depth_bands = DepthBands {
            shallow_y: sea_y + 10,
            clay_top_y: sea_y + 16,
            sand_top_y: sea_y + height / 9,
            shale_top_y: height / 2,
            infernum_top_y: height * 7 / 8,
            bedrock_y: height - 2,
        };
        Some(WorldPlan {
            key,
            version: if unified { UNIFIED } else if land.forge.is_some() {
                COSMO_RIVER
            } else {
                VERSION
            },
            width,
            height,
            sea_y,
            y_offset: sea_y - 8,
            west_ocean_end: land.west,
            east_ocean_start: land.east,
            spawn_x,
            spawn_y,
            surface_regions: spans,
            depth_bands,
            reservations,
            underground_zones: vec![],
            watershed: Some(Arc::new(land)),
        })
    }

    fn geology(&self, x: i32, y: i32) -> (Habitat, UndergroundBiomeId) {
        use UndergroundBiomeId::*;
        let Some(b) = self.bank(x) else {
            return (Habitat::HollowDeeps, None);
        };
        let d = y - b.c.surface_y;
        if d < 4 {
            return (b.habitat, None);
        }
        let field = |k, w, h| self.field.noise(k, x, y, w, h);
        let pressure = field(40, 45, 38) + field(41, 16, 21) / 3;
        let humidity = field(42, 58, 31) + (b.c.moisture as i32 - 2048) / 4;
        let heat = y * 1024 / self.height + field(43, 73, 63) / 9;
        if y >= self.height * 7 / 8 {
            return (Habitat::Infernum, None);
        }
        if heat > 754 {
            return (Habitat::AbyssalCrust, DeepCrystalShale);
        }
        if pressure > 430 {
            return (Habitat::CrystalVault, DeepCrystalShale);
        }
        if humidity > 314 {
            return (
                if d < 42 {
                    Habitat::Rootlands
                } else {
                    Habitat::Sporewood
                },
                FloodedClayChambers,
            );
        }
        if pressure < -311 {
            return (
                Habitat::BuriedAges,
                if humidity < -135 {
                    UnstableSandGalleries
                } else {
                    DeepCrystalShale
                },
            );
        }
        if d < 18 {
            return (Habitat::Rootlands, None);
        }
        (
            Habitat::HollowDeeps,
            if humidity < -303 {
                UnstableSandGalleries
            } else {
                None
            },
        )
    }
    pub fn zone(&self, x: i32, y: i32) -> UndergroundBiomeId {
        if !(0..self.height).contains(&y) {
            return UndergroundBiomeId::None;
        }
        self.geology(x, y).1
    }
    pub fn vein(&self, x: i32, y: i32) -> bool {
        let f = self.field;
        (f.noise(56, x, y, 23, 17) + f.noise(57, x, y, 6, 5) / 3).abs()
            < self.config.ore_width(y, self.height)
            && f.noise(58, x, y, 13, 11) > 0
    }
    fn sky(&self, x: i32, y: i32) -> Cell {
        let n = |d, w, h| self.field.noise(d, x, y, w, h);
        let height = self.height;
        let astral = y < height / 10;
        let habitat = if astral {
            Habitat::AstralFrontier
        } else if n(63, 91, 47) > 320 {
            Habitat::Thunderwreath
        } else if n(64, 77, 96) > 313 {
            Habitat::EmpyreanCities
        } else if n(65, 84, 33) > 0 {
            Habitat::Cloudgardens
        } else {
            Habitat::ZephyrIsles
        };
        let lift = n(62, 106, 43);
        let solid = y > 6 && lift > -100 && n(60, 21, 7) + lift / 4 + n(61, 8, 6) / 4
            > 653 - self.config.value(SKY) * 95;
        Cell {
            layer: if astral {
                Layer::AstralFrontier
            } else {
                Layer::EmpyreanReach
            },
            habitat,
            matter: if solid {
                Matter::Aetherstone
            } else {
                Matter::Air
            },
        }
    }
    /// Geological identity is retained separately from the six inventory
    /// slots. Ignore the VI surface pass above the local Watershed roof.
    /// The same absolute coordinates drive shared tunnels and buried rooms.
    pub fn stratum(&self, x: i32, y: i32) -> Option<Rock> {
        let p = self.forge.as_ref()?;
        let b = self.bank(x)?;
        if y < b.c.surface_y + 4 || y >= self.height || y < p.surface_y(x) {
            return None;
        }
        let rock = vi::pipeline::sample_pinned_matter(p, x, y, self.infinitum);
        Some(if self.config.beds_changed() {
            self.configured_bed(p, x, y, b.c.surface_y, rock)
        } else {
            rock
        })
    }
    pub fn forge_plan(&self) -> Option<&vi::WorldPlan> {
        self.forge.as_ref()
    }
    pub fn cell(&self, plan: &WorldPlan, x: i32, y: i32) -> Option<Cell> {
        self.classified_cell(plan, x, y, &mut None)
    }

    // Set only by the winning VI pass. A reservation, fracture or crust
    // must never inherit the identity of the bed it displaced.
    pub(crate) fn classified_cell(
        &self, plan: &WorldPlan, x: i32, y: i32, source: &mut Option<Rock>,
    ) -> Option<Cell> {
        *source = None;
        let b = self.bank(x)?;
        if !(0..self.height).contains(&y) {
            return None;
        }
        if let Some(atlas) = &self.atlas {
            if let Some(cell) = atlas.cell(x,y,self.height) { return Some(cell); }
        }
        let d = y - b.c.surface_y;
        if y < self.height / 4 && d < -12 {
            return Some(self.sky(x, y));
        }
        let near = |matter| {
            Some(Cell {
                matter,
                habitat: b.habitat,
                layer: Layer::Surface,
            })
        };
        if d < 0 {
            return near(if y >= b.water {
                Matter::Water
            } else {
                Matter::Air
            });
        }
        if y >= self.height - 2 {
            return Some(Cell {
                layer: Layer::Infernum,
                habitat: Habitat::Infernum,
                matter: Matter::Bedrock,
            });
        }
        if let Some(m) = plan.reservation(ReservationKind::AqueductSpan) {
            let dy = y - m.anchor_y;
            if (m.anchor_x..=m.anchor_x + 1).contains(&x) && (2..=10).contains(&dy) {
                return near(if dy < 4 || dy == 10 {
                    Matter::Stone
                } else {
                    Matter::Air
                });
            }
        }
        let f = |k, w, h| self.field.noise(k, x, y, w, h);
        let seam = f(38, 13, 36);
        let split = b.crack && d < 7 + seam.abs() / 65;
        if d < 4 && !split {
            return near(if b.flint && d < 2 {
                Matter::Stone
            } else if matches!(
                b.c.province,
                Province::Ocean | Province::Shore | Province::DryBasin
            ) && d < 3
            {
                Matter::Sand
            } else if b.c.province == Province::Alpine && d == 0 {
                Matter::Ice
            } else if d > 1 && seam < -120 {
                Matter::Stone
            } else {
                Matter::Soil
            });
        }
        let (habitat, zone) = self.geology(x, y);
        let layer = match habitat {
            Habitat::Infernum => Layer::Infernum,
            Habitat::BuriedAges => Layer::BuriedAges,
            Habitat::AbyssalCrust => Layer::AbyssalCrust,
            Habitat::Rootlands | Habitat::Sporewood => Layer::Rootlands,
            _ => Layer::HollowDeeps,
        };
        if !split {
            if let Some(rock) = self.stratum(x, y) {
                *source = Some(rock);
                // Ground contacts still use the game's established matter
                // classes. Never reinterpret a CosmoMatter ID as a tile ID.
                let matter = match rock {
                    Rock::Air | Rock::Smoke | Rock::Steam => Matter::Air,
                    Rock::Water | Rock::Oil => Matter::Water,
                    Rock::Lava | Rock::Corrosive => Matter::Lava,
                    Rock::Soil | Rock::Topsoil | Rock::Loam | Rock::WetClay | Rock::Peat => {
                        Matter::Soil
                    }
                    Rock::Sand | Rock::Gravel | Rock::Silt | Rock::Ash => Matter::Sand,
                    Rock::Stone | Rock::Chalk | Rock::Shale | Rock::Basalt | Rock::OreVein => {
                        Matter::Stone
                    }
                    Rock::Ice => Matter::Ice,
                    Rock::ShellBand | Rock::Reef => Matter::Reef,
                    Rock::CrystalHost | Rock::Aetherstone | Rock::Resin => Matter::Aetherstone,
                    Rock::Obsidian | Rock::Crust | Rock::CharredWood => Matter::Obsidian,
                    Rock::Timber => Matter::Soil,
                    Rock::Bedrock => Matter::Bedrock,
                };
                return Some(Cell {
                    matter,
                    layer,
                    habitat,
                });
            }
        }
        // Fracture and bedding fields intersect without requiring a tunnel
        // below each surface region. The same bed may be sealed, wet or dry.
        let fault = seam + f(39, 5, 13) / 4;
        let bed = f(44, 36, 10) + f(45, 11, 7) / 2;
        let erosion = f(46, 68, 57);
        let cavity = split
            || bed > 485 - erosion / 4
            || (fault.abs() < 72 && erosion > -96)
            || (bed.abs() < 87 && f(47, 35, 16) > 140);
        let matter = if cavity {
            if d > 8
                && matches!(habitat, Habitat::Infernum | Habitat::AbyssalCrust)
                && f(48, 30, 9) > 562
            {
                Matter::Lava
            } else if zone == UndergroundBiomeId::FloodedClayChambers
                && d > 6
                && f(49, 33, 13) > 222
            {
                Matter::Water
            } else {
                Matter::Air
            }
        } else if zone == UndergroundBiomeId::UnstableSandGalleries && bed > 12 && fault > -333 {
            Matter::Sand
        } else if zone == UndergroundBiomeId::FloodedClayChambers && !self.vein(x, y) {
            Matter::Soil
        } else {
            Matter::Stone
        };
        Some(Cell {
            layer,
            habitat,
            matter,
        })
    }
}
