//! Deterministic pre-stream world plan for Deep Country (Continental v2).
//!
//! Built once per world from `WorldKey` BEFORE any chunk streams, using bounded
//! work independent of total world area (safe from `Tiny` up to `Titanic`).
//! Reserves critical spaces (spawn plateau, aqueduct foundation, early discovery,
//! navigable descent mouth, and Reed Regent sluice chamber) so later cave and
//! biome passes can never destroy them.

use super::terrain::{Province, TerrainProfile};
use super::WorldKey;

/// Stable version identifier for the Deep Country Continental generator.
pub const TERRAIN_PROFILE_VERSION_DEEP_COUNTRY: u16 = 2;

/// Stable underground biome IDs exposed to gameplay, renderer, and Astra systems.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash)]
#[repr(u8)]
pub enum UndergroundBiomeId {
    None = 0,
    FloodedClayChambers = 1,
    UnstableSandGalleries = 2,
    DeepCrystalShale = 3,
}

/// Stable material subtype IDs inside Deep Country regions.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash)]
#[repr(u8)]
pub enum DeepMaterialId {
    Standard = 0,
    FloodedClay = 1,
    UnstableSand = 2,
    CrystalShale = 3,
    SiltCopperVein = 4,
    CrystalIronVein = 5,
}

/// Stable background/silhouette IDs consumed by LUMEN Vulkan & Astra art layers.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash)]
#[repr(u8)]
pub enum BackgroundId {
    Default = 0,
    FloodedClayVault = 1,
    UnstableSandArch = 2,
    DeepCrystalShaleCavern = 3,
}

/// Stable hazard IDs for Deep Country traversal & route evaluation.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash)]
#[repr(u8)]
pub enum DeepHazardId {
    None = 0,
    FloodPocket = 1,
    UnstableCeiling = 2,
    CrystalDrop = 3,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct DeepCellMeta {
    pub biome: UndergroundBiomeId,
    pub material: DeepMaterialId,
    pub background: BackgroundId,
    pub hazard: DeepHazardId,
    pub reward_tier: u8,
}

impl Default for DeepCellMeta {
    fn default() -> Self {
        Self {
            biome: UndergroundBiomeId::None,
            material: DeepMaterialId::Standard,
            background: BackgroundId::Default,
            hazard: DeepHazardId::None,
            reward_tier: 0,
        }
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(u8)]
pub enum ReservationKind {
    SpawnPlateau = 1,
    AqueductSpan = 2,
    EarlyDiscovery = 3,
    DescentMouth = 4,
    SluiceChamber = 5,
}

/// Axis-aligned box in WorldForge coordinates (Y grows down).
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct SiteReservation {
    pub kind: ReservationKind,
    pub left: i32,
    pub right: i32,
    pub top: i32,
    pub bottom: i32,
    /// Primary interactive anchor (e.g. spawn column, discovery pocket, mouth entry).
    pub anchor_x: i32,
    pub anchor_y: i32,
}

impl SiteReservation {
    #[inline]
    pub fn contains(&self, x: i32, y: i32) -> bool {
        x >= self.left && x <= self.right && y >= self.top && y <= self.bottom
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct SurfaceRegionSpan {
    pub left: i32,
    pub right: i32,
    pub province: Province,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct DepthBands {
    pub shallow_y: i32,
    pub clay_top_y: i32,
    pub sand_top_y: i32,
    pub shale_top_y: i32,
    pub infernum_top_y: i32,
    pub bedrock_y: i32,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct UndergroundZone {
    pub biome: UndergroundBiomeId,
    pub left: i32,
    pub right: i32,
    pub top: i32,
    pub bottom: i32,
}

impl UndergroundZone {
    #[inline]
    pub fn contains(&self, x: i32, y: i32) -> bool {
        x >= self.left && x <= self.right && y >= self.top && y <= self.bottom
    }
}

/// Immutable deterministic plan built before chunk streaming begins.
#[derive(Clone, Debug)]
pub struct WorldPlan {
    pub key: WorldKey,
    pub version: u16,
    pub width: i32,
    pub height: i32,
    pub sea_y: i32,
    pub y_offset: i32,
    pub west_ocean_end: i32,
    pub east_ocean_start: i32,
    pub spawn_x: i32,
    pub spawn_y: i32,
    pub surface_regions: Vec<SurfaceRegionSpan>,
    pub depth_bands: DepthBands,
    pub reservations: Vec<SiteReservation>,
    pub watershed: Option<std::sync::Arc<super::watershed::Watershed>>,
    pub underground_zones: Vec<UndergroundZone>,
}

fn mix64(mut n: u64) -> u64 {
    n = (n ^ (n >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    n = (n ^ (n >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    n ^ (n >> 31)
}

impl WorldPlan {
    /// Build a deterministic `WorldPlan` in bounded time (O(width/stride), never dense).
    pub fn build(key: WorldKey) -> Option<Self> {
        if key.id == [0; 16] {
            return None;
        }
        let terrain = TerrainProfile::new(key);
        let (width, height) = key.size.dimensions();
        let sea_y = key.base().sea();
        let spawn_col = terrain.column(0)?;
        let y_offset = spawn_col.surface_y - 8;
        let half_w = width / 2;

        // 1. Sample broad surface provinces at bounded stride (max ~256 samples).
        let stride = (width / 128).clamp(8, 1024);
        let mut surface_regions = Vec::with_capacity(128);
        let mut west_ocean_end = -half_w + width / 8;
        let mut east_ocean_start = half_w - width / 8;

        let mut x = -half_w;
        let mut cur_prov = terrain.column(x)?.province;
        let mut span_left = x;
        while x < half_w {
            let col = terrain.column(x)?;
            if col.province == Province::Ocean {
                if x < 0 {
                    west_ocean_end = x + stride;
                } else if x < east_ocean_start {
                    east_ocean_start = x;
                }
            }
            if col.province != cur_prov {
                surface_regions.push(SurfaceRegionSpan {
                    left: span_left,
                    right: (x - 1).max(span_left),
                    province: cur_prov,
                });
                cur_prov = col.province;
                span_left = x;
            }
            x += stride;
        }
        surface_regions.push(SurfaceRegionSpan {
            left: span_left,
            right: half_w - 1,
            province: cur_prov,
        });

        // 2. Choose dry, safe spawn column near x = 0 (always inland).
        let mut spawn_x = 0;
        let mut spawn_y = spawn_col.surface_y.min(sea_y - 2);
        for d in 0..=32i32 {
            for dir in [-1i32, 1i32] {
                if d == 0 && dir == 1 {
                    continue;
                }
                let cx = d * dir;
                if let Some(col) = terrain.column(cx) {
                    if col.province != Province::Ocean && col.surface_y <= sea_y - 2 {
                        spawn_x = cx;
                        spawn_y = col.surface_y;
                        break;
                    }
                }
            }
            if spawn_x != 0 || terrain.column(0).is_some_and(|c| c.province != Province::Ocean && c.surface_y <= sea_y - 2) {
                break;
            }
        }

        // 3. Depth bands scaled proportionally to world height.
        let shallow_y = spawn_y + 10;
        let clay_top_y = (spawn_y + 16).min(height / 2);
        let sand_top_y = (clay_top_y + (height / 14).max(20)).min(height * 5 / 8);
        let shale_top_y = (sand_top_y + (height / 10).max(28)).min(height * 3 / 4);
        let infernum_top_y = height * 7 / 8;
        let bedrock_y = height - 2;
        let depth_bands = DepthBands {
            shallow_y,
            clay_top_y,
            sand_top_y,
            shale_top_y,
            infernum_top_y,
            bedrock_y,
        };

        // 4. Deterministic seed-driven side bias for early discovery, descent, and aqueduct.
        let h = mix64(key.seed as u64 ^ 0x4445_4550_434F_554Eu64);
        let aqueduct_dir: i32 = if h & 1 == 0 { 1 } else { -1 };
        let descent_dir: i32 = -aqueduct_dir;
        let early_offset = 6 + ((h >> 8) as i32 & 3); // 6..=9 tiles from spawn
        let aqueduct_x = spawn_x + aqueduct_dir * (10 + ((h >> 12) as i32 & 3)); // 10..=13 tiles
        let descent_x = spawn_x + descent_dir * (12 + ((h >> 16) as i32 & 3)); // 12..=15 tiles

        let reservations = vec![
            // Flat, dry starter plateau with guaranteed headroom.
            SiteReservation {
                kind: ReservationKind::SpawnPlateau,
                left: spawn_x - 4,
                right: spawn_x + 4,
                top: spawn_y - 6,
                bottom: spawn_y + 4,
                anchor_x: spawn_x,
                anchor_y: spawn_y,
            },
            // Early surface/shallow mineral outcrop reachable with starter gear (tool_tier = 0).
            SiteReservation {
                kind: ReservationKind::EarlyDiscovery,
                left: spawn_x + aqueduct_dir * early_offset - 1,
                right: spawn_x + aqueduct_dir * early_offset + 1,
                top: spawn_y - 3,
                bottom: spawn_y + 2,
                anchor_x: spawn_x + aqueduct_dir * early_offset,
                anchor_y: spawn_y,
            },
            // Protected aqueduct foundation & spill directly beneath surface.
            SiteReservation {
                kind: ReservationKind::AqueductSpan,
                left: aqueduct_x - 3,
                right: aqueduct_x + 3,
                top: spawn_y - 6,
                bottom: spawn_y + 8,
                anchor_x: aqueduct_x,
                anchor_y: spawn_y,
            },
            // Stepped, climbable cavern entrance descending into the first underground biome.
            SiteReservation {
                kind: ReservationKind::DescentMouth,
                left: descent_x - 2,
                right: descent_x + 2,
                top: spawn_y - 3,
                bottom: clay_top_y + 8,
                anchor_x: descent_x,
                anchor_y: spawn_y,
            },
            // Sealed sluice shaft beneath the aqueduct — unlocked when Reed Regent / aqueduct restored.
            SiteReservation {
                kind: ReservationKind::SluiceChamber,
                left: aqueduct_x - 2,
                right: aqueduct_x + 2,
                top: spawn_y + 1,
                bottom: clay_top_y + 12,
                anchor_x: aqueduct_x,
                anchor_y: clay_top_y + 4,
            },
        ];

        // 5. Partition underground into 3 distinct, playable biome zones that vary by seed.
        //    Central zone covers both DescentMouth & SluiceChamber so progression always links cleanly.
        let land_left = (west_ocean_end + 4).min(-64);
        let land_right = (east_ocean_start - 4).max(64);
        let flip_wings = (h >> 20) & 1 == 0;
        let split_x = ((h >> 24) as i32).rem_euclid(48) - 24;
        let left_wing_biome = if flip_wings {
            UndergroundBiomeId::UnstableSandGalleries
        } else {
            UndergroundBiomeId::FloodedClayChambers
        };
        let right_wing_biome = if flip_wings {
            UndergroundBiomeId::FloodedClayChambers
        } else {
            UndergroundBiomeId::UnstableSandGalleries
        };

        let underground_zones = vec![
            // Primary Flooded Clay Chambers directly accessible from DescentMouth & SluiceChamber.
            UndergroundZone {
                biome: UndergroundBiomeId::FloodedClayChambers,
                left: descent_x.min(aqueduct_x) - 44,
                right: descent_x.max(aqueduct_x) + 44,
                top: clay_top_y,
                bottom: sand_top_y + 10,
            },
            // Broad left & right upper-mid underground biome wings (seed-varied order).
            UndergroundZone {
                biome: left_wing_biome,
                left: land_left,
                right: split_x,
                top: clay_top_y,
                bottom: shale_top_y - 1,
            },
            UndergroundZone {
                biome: right_wing_biome,
                left: split_x + 1,
                right: land_right,
                top: clay_top_y,
                bottom: shale_top_y - 1,
            },
            // Central Unstable Sand Galleries band connecting mid-depths.
            UndergroundZone {
                biome: UndergroundBiomeId::UnstableSandGalleries,
                left: -half_w + 16,
                right: half_w - 17,
                top: sand_top_y,
                bottom: shale_top_y - 1,
            },
            // Deep Crystal Shale band spanning the deep continent above Infernum.
            UndergroundZone {
                biome: UndergroundBiomeId::DeepCrystalShale,
                left: -half_w + 16,
                right: half_w - 17,
                top: shale_top_y,
                bottom: infernum_top_y - 1,
            },
        ];

        Some(Self {
            key,
            version: TERRAIN_PROFILE_VERSION_DEEP_COUNTRY,
            width,
            height,
            sea_y,
            y_offset,
            west_ocean_end,
            east_ocean_start,
            spawn_x,
            spawn_y,
            surface_regions,
            depth_bands,
            reservations,
            watershed: None,
            underground_zones,
        })
    }

    #[inline]
    pub fn reservation(&self, kind: ReservationKind) -> Option<SiteReservation> {
        self.reservations.iter().copied().find(|r| r.kind == kind)
    }

    #[inline]
    pub fn reservation_at(&self, x: i32, y: i32) -> Option<ReservationKind> {
        self.reservations
            .iter()
            .find(|r| r.contains(x, y))
            .map(|r| r.kind)
    }

    /// Resolve the underground biome at WorldForge `(x, y)` (earlier central zone wins).
    #[inline]
    pub fn underground_zone_at(&self, x: i32, y: i32) -> UndergroundBiomeId {
        if let Some(w) = &self.watershed { return w.zone(x,y); }
        for z in &self.underground_zones {
            if z.contains(x, y) {
                return z.biome;
            }
        }
        UndergroundBiomeId::None
    }

    /// Surface height override for reserved starter plateau / aqueduct / early discovery / descent approach.
    #[inline]
    pub fn reserved_surface_y(&self, x: i32) -> Option<i32> {
        if self.watershed.is_some() { return None; }
        for r in &self.reservations {
            if matches!(
                r.kind,
                ReservationKind::SpawnPlateau
                    | ReservationKind::AqueductSpan
                    | ReservationKind::EarlyDiscovery
            ) && x >= r.left
                && x <= r.right
            {
                return Some(self.spawn_y);
            }
        }
        // Keep a narrow navigable approach corridor between SpawnPlateau and both
        // AqueductSpan and DescentMouth so no seed can place a sheer cliff wall
        // separating spawn from starter progression sites.
        if let Some(aq) = self.reservation(ReservationKind::AqueductSpan) {
            let (lo, hi) = (self.spawn_x.min(aq.anchor_x), self.spawn_x.max(aq.anchor_x));
            if x >= lo && x <= hi {
                return Some(self.spawn_y);
            }
        }
        if let Some(dm) = self.reservation(ReservationKind::DescentMouth) {
            let (lo, hi) = (self.spawn_x.min(dm.anchor_x), self.spawn_x.max(dm.anchor_x));
            if x >= lo && x <= hi {
                return Some(self.spawn_y);
            }
        }
        None
    }
}
