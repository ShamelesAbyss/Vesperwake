//! Compact, immutable, bounded `WorldPlan` for Cosmogenesis.
//!
//! Enforces strict node and memory ceilings across all 7 sizes through Titanic.
//! Uses integer/fixed-point arithmetic so ARM64 and x86_64 produce identical
//! regional geography, fault corridors, drainage basins, tunnel interfaces,
//! perched reservoirs, and multi-chunk structure reservations.

use crate::worldforge::cosmogenesis::descriptor::{
    hash_domain, lattice_noise, ModifierFlags, WorldDescriptor, DOMAIN_AQUIFERS, DOMAIN_CLIMATE,
    DOMAIN_DRAINAGE, DOMAIN_FAULTS, DOMAIN_LANDMARKS, DOMAIN_PROVINCES,
    DOMAIN_SKY, DOMAIN_SPAWN, DOMAIN_STRUCTURES, DOMAIN_THERMAL, DOMAIN_UPLIFT, DOMAIN_VOIDS,
};
use crate::worldforge::cosmogenesis::geology::{DepositForm, DepositNode, SubsurfaceHabitat, VoidKind};
use crate::worldforge::cosmogenesis::materials::CosmoMatter;

pub const MAX_PLAN_NODES: usize = 512;
pub const MAX_PLAN_BYTES: usize = 256 * 1024;
pub const MAX_STRUCTURES: usize = 64;
pub const MAX_FAULTS: usize = 32;
pub const MAX_RESERVOIRS: usize = 24;
pub const MAX_TUNNELS: usize = 48;

/// Seven original large-scale terrain families mixed naturally across a world.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
#[repr(u8)]
pub enum TerrainFamily {
    FoldedCoast = 0,
    RainShadow = 1,
    SplitTableland = 2,
    DrownedBasin = 3,
    BrokenSpine = 4,
    HighArchipelago = 5,
    DeepFurnace = 6,
}

impl TerrainFamily {
    pub const fn name(self) -> &'static str {
        match self {
            Self::FoldedCoast => "Folded Coast",
            Self::RainShadow => "Rain Shadow",
            Self::SplitTableland => "Split Tableland",
            Self::DrownedBasin => "Drowned Basin",
            Self::BrokenSpine => "Broken Spine",
            Self::HighArchipelago => "High Archipelago",
            Self::DeepFurnace => "Deep Furnace",
        }
    }
}

/// Coastal edge identity differentiating west and east shores.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct CoastSpec {
    pub west_is_steep_cliff: bool,
    pub east_is_steep_cliff: bool,
    pub west_shelf_depth: i32,
    pub east_shelf_depth: i32,
    pub west_reach_x: i32,
    pub east_reach_x: i32,
}

/// One regional column summary node in the bounded coarse plan.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct RegionPlan {
    pub index: u16,
    pub x_start: i32,
    pub x_end: i32,
    pub family: TerrainFamily,
    pub base_elevation: i32,
    pub uplift: u16,
    pub heat: u16,
    pub moisture: u16,
    pub rain_shadow_factor: u16,
    pub fault_proximity: u16,
    pub void_mechanism: VoidKind,
    pub subsurface_habitat: SubsurfaceHabitat,
    pub age_index: u8,
    pub sea_connected: bool,
    pub has_sky_archipelago: bool,
}

/// Steep fault corridor that shifts strata, shell bands, and veins vertically.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct FaultCorridor {
    pub id: u64,
    pub x_center: i32,
    pub half_width: i32,
    pub displacement_y: i32,
    pub slope_per_100: i32,
    pub fracture_intensity: u16,
}

/// Bounded drainage catchment with explicit outlet or closed sink.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct DrainageBasin {
    pub id: u64,
    pub x_start: i32,
    pub x_end: i32,
    pub low_x: i32,
    pub bed_y: i32,
    pub outlet_x: Option<i32>, // None = closed interior basin (never fake ocean link!)
    pub is_ancient_channel: bool,
    pub river_discharge: u16,
}

/// Perched lake / aquifer reservoir with optional clay plug & buried hall below.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct ReservoirSpec {
    pub id: u64,
    pub x_min: i32,
    pub x_max: i32,
    pub water_top_y: i32,
    pub floor_y: i32,
    pub clay_plug_x: i32,
    pub clay_plug_y: i32,
    pub is_perched: bool,
    pub sea_connected: bool,
    pub buried_hall_y: Option<i32>,
}

/// Canonical shared interface for a tunnel crossing a region boundary.
/// Both neighbor chunks derive identical endpoints, tangent, aperture & material.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct TunnelInterface {
    pub id: u64,
    pub x0: i32,
    pub y0: i32,
    pub x1: i32,
    pub y1: i32,
    pub aperture: i32,
    pub tangent_y_per_100: i32,
    pub void_kind: VoidKind,
    pub wall_matter: CosmoMatter,
}

/// Structure reservation owned by one stable ID across region borders.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct StructureReservation {
    pub owner_id: u64,
    pub family_tag: u8, // 0=TideGauge, 1=RainCollector, 2=AssayGallery, 3=WindStation
    pub x_min: i32,
    pub y_min: i32,
    pub x_max: i32,
    pub y_max: i32,
    pub protected_core_y: i32,
    pub priority: u32,
    pub age: u8,
    pub accepted: bool,
    pub reject_reason: u8, // 0=none, 1=overlap, 2=no_support, 3=clipped_fault, 4=bounds
}

/// Dissection explanation returned by Pass Inspector / Atlas for any cell.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct CellDecision {
    pub x: i32,
    pub y: i32,
    pub region_index: u16,
    pub family: TerrainFamily,
    pub base_elevation: i32,
    pub final_surface_y: i32,
    pub heat: u16,
    pub moisture: u16,
    pub uplift: u16,
    pub fault_offset_y: i32,
    pub void_kind: VoidKind,
    pub habitat: SubsurfaceHabitat,
    pub matter: CosmoMatter,
    pub on_shell_band: bool,
    pub inside_reservoir: bool,
    pub inside_structure: Option<u64>,
    pub decision_chain: Vec<&'static str>,
}

/// Immutable bounded regional plan covering all 7 sizes through Titanic.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct WorldPlan {
    pub descriptor: WorldDescriptor,
    pub fingerprint: u64,
    pub sea_y: i32,
    pub width: i32,
    pub height: i32,
    pub region_span: i32,
    pub coast: CoastSpec,
    pub regions: Vec<RegionPlan>,
    pub faults: Vec<FaultCorridor>,
    pub basins: Vec<DrainageBasin>,
    pub reservoirs: Vec<ReservoirSpec>,
    pub tunnels: Vec<TunnelInterface>,
    pub reservations: Vec<StructureReservation>,
    pub deposits: Vec<DepositNode>,
    pub spawn_x: i32,
    pub spawn_y: i32,
    pub build_work_units: u64,
}

impl WorldPlan {
    /// Build a bounded deterministic `WorldPlan` from a canonical descriptor.
    /// Guaranteed `regions.len() <= MAX_PLAN_NODES` and `estimated_bytes() <= MAX_PLAN_BYTES`.
    pub fn build(descriptor: WorldDescriptor) -> Self {
        let fp = descriptor.fingerprint();
        let (width, height) = (descriptor.bounds_width, descriptor.bounds_height);
        let sea_y = height * 5 / 16;
        let mods = descriptor.modifiers;

        // Bound region node count explicitly (never allocate tile-resolution arrays!).
        let target_nodes = match width {
            w if w <= 1024 => 32,
            w if w <= 2048 => 48,
            w if w <= 4096 => 64,
            w if w <= 8192 => 96,
            w if w <= 16384 => 128,
            w if w <= 32768 => 192,
            _ => 256,
        }
        .min(MAX_PLAN_NODES);
        let region_span = (width / target_nodes as i32).max(16);
        let node_count = ((width + region_span - 1) / region_span) as usize;
        let half = width / 2;

        // Coast spec: asymmetric west & east shores (shifted inland by HIGH_WATER).
        let sea_reach_boost = if mods.contains(ModifierFlags::HIGH_WATER) {
            width / 24
        } else {
            0
        };
        let west_hash = hash_domain(fp, DOMAIN_PROVINCES, 1, -half, sea_y, 0);
        let east_hash = hash_domain(fp, DOMAIN_PROVINCES, 2, half - 1, sea_y, 1);
        let coast = CoastSpec {
            west_is_steep_cliff: (west_hash & 1) == 0,
            east_is_steep_cliff: (east_hash & 1) == 1,
            west_shelf_depth: height / 14 + ((west_hash >> 8) as i32 & 15),
            east_shelf_depth: height / 12 + ((east_hash >> 8) as i32 & 23),
            west_reach_x: -half + width / 8 + sea_reach_boost,
            east_reach_x: half - width / 8 - sea_reach_boost,
        };

        // Fault corridors (amplified by FAULT_SEASON).
        let fault_base = match width {
            w if w <= 1024 => 3,
            w if w <= 4096 => 6,
            _ => 12,
        };
        let fault_count = (if mods.contains(ModifierFlags::FAULT_SEASON) {
            fault_base * 2
        } else {
            fault_base
        })
        .min(MAX_FAULTS);
        let mut faults = Vec::with_capacity(fault_count);
        for i in 0..fault_count {
            let h = hash_domain(fp, DOMAIN_FAULTS, i as u64, 0, 0, i as u32);
            let inland_span = (coast.east_reach_x - coast.west_reach_x - 64).max(32);
            let x_center = coast.west_reach_x + 32 + ((h as i32).rem_euclid(inland_span));
            let sign = if ((h >> 17) & 1) == 0 { 1 } else { -1 };
            let mag_base = if mods.contains(ModifierFlags::FAULT_SEASON) { 14 } else { 8 };
            let disp = sign * (mag_base + (((h >> 20) as i32).rem_euclid(16)));
            faults.push(FaultCorridor {
                id: 0xFA00_0000 | (i as u64),
                x_center,
                half_width: 4 + (((h >> 30) as i32).rem_euclid(8)),
                displacement_y: disp,
                slope_per_100: ((h >> 36) as i32).rem_euclid(31) - 15,
                fracture_intensity: (1800 + ((h >> 42) & 0x7FF)) as u16,
            });
        }
        faults.sort_by_key(|f| (f.x_center, f.id));

        // Build coarse regions with continuous uplift, moisture, rain shadow, families.
        let mut regions = Vec::with_capacity(node_count);
        let mut work_units = fault_count as u64;
        let wind_dir = if (hash_domain(fp, DOMAIN_CLIMATE, 99, 0, 0, 0) & 1) == 0 { 1 } else { -1 };
        let shadow_amp = if mods.contains(ModifierFlags::LONG_SHADOW) { 1500i32 } else { 850i32 };
        let mut prev_peak_shadow = 0i32;

        for idx in 0..node_count {
            let x_start = -half + (idx as i32) * region_span;
            let x_end = (x_start + region_span - 1).min(half - 1);
            let x_mid = (x_start + x_end) / 2;
            let is_ocean = x_mid < coast.west_reach_x || x_mid > coast.east_reach_x;

            let macro_u = lattice_noise(fp, DOMAIN_UPLIFT, x_mid, 0, (width / 4).max(128), 1, 1);
            let fine_u = lattice_noise(fp, DOMAIN_UPLIFT, x_mid, 0, (region_span * 2).max(48), 1, 2);
            let uplift = ((macro_u * 2 + fine_u) / 3) as u16;

            let near_fault = faults
                .iter()
                .map(|f| (f.x_center - x_mid).abs())
                .min()
                .unwrap_or(width);
            let fault_prox = ((1i32 - (near_fault * 4 / region_span.max(1))).max(0) * 1024
                + (region_span.max(1) - near_fault.min(region_span.max(1))) * 3072 / region_span.max(1))
            .clamp(0, 4096) as u16;

            let ridge_strength = ((uplift as i32) - 2100).max(0);
            if ridge_strength > 500 {
                prev_peak_shadow = (prev_peak_shadow + ridge_strength / 2).clamp(0, 4096);
            } else {
                prev_peak_shadow = (prev_peak_shadow - 320).max(0);
            }
            let raw_moist = lattice_noise(fp, DOMAIN_CLIMATE, x_mid, 0, (width / 5).max(96), 1, 3);
            let maritime = if is_ocean { 1200 } else { ((coast.east_reach_x - x_mid).min(x_mid - coast.west_reach_x) < region_span * 2) as i32 * 520 };
            let shadow_hit = (prev_peak_shadow * shadow_amp / 4096).clamp(0, 2400);
            let moisture = (raw_moist + maritime - shadow_hit).clamp(0, 4096) as u16;
            let raw_heat = lattice_noise(fp, DOMAIN_CLIMATE, x_mid, 0, (width / 3).max(128), 1, 4);
            let elev_cool = (uplift as i32) / 3;
            let heat = (raw_heat - elev_cool + 900).clamp(0, 4096) as u16;

            let elev_offset = if is_ocean {
                let d_edge = (x_mid + half).min(half - 1 - x_mid);
                let shelf = if x_mid < 0 { coast.west_shelf_depth } else { coast.east_shelf_depth };
                shelf.min(12 + d_edge / 3)
            } else {
                let mut rel = -((uplift as i32 - 1400) * (height / 9) / 2800).max(-6);
                if mods.contains(ModifierFlags::OLD_BONES) {
                    // Deeper ancient weathering lowers old basins slightly.
                    rel += 4;
                }
                rel - 4
            };
            let base_elevation = (sea_y + elev_offset).clamp(height / 5, height / 2 - 4);

            // Mix terrain families naturally based on actual plan properties.
            let family = if is_ocean {
                TerrainFamily::FoldedCoast
            } else if fault_prox > 2600 {
                TerrainFamily::BrokenSpine
            } else if ridge_strength > 1100 {
                TerrainFamily::RainShadow
            } else if uplift > 2500 && raw_moist < 1900 {
                TerrainFamily::SplitTableland
            } else if base_elevation > sea_y - 3 && raw_moist > 2100 {
                TerrainFamily::DrownedBasin
            } else if (hash_domain(fp, DOMAIN_SKY, idx as u64, x_mid, 0, 5) & 7) == 0 {
                TerrainFamily::HighArchipelago
            } else if idx == node_count / 2 {
                TerrainFamily::DeepFurnace
            } else {
                // Quiet plain or folded coast inland continuation is valid!
                if wind_dir > 0 { TerrainFamily::FoldedCoast } else { TerrainFamily::RainShadow }
            };

            let void_hash = hash_domain(fp, DOMAIN_VOIDS, idx as u64, x_mid, base_elevation, 0);
            let void_mechanism = match (void_hash % 5) as u8 {
                0 => VoidKind::SolidControl,
                1 => VoidKind::FractureNetwork,
                2 => VoidKind::DissolutionChamber,
                3 => VoidKind::AbandonedRiverTube,
                _ => VoidKind::ThermalPocket,
            };
            let subsurface_habitat = match void_mechanism {
                VoidKind::SolidControl => SubsurfaceHabitat::None,
                VoidKind::FractureNetwork => {
                    if fault_prox > 2000 { SubsurfaceHabitat::CrystalChamber } else { SubsurfaceHabitat::RootChamber }
                }
                VoidKind::DissolutionChamber => SubsurfaceHabitat::ClayGallery,
                VoidKind::AbandonedRiverTube => SubsurfaceHabitat::DryTube,
                VoidKind::ThermalPocket => SubsurfaceHabitat::HotIntrusion,
            };

            regions.push(RegionPlan {
                index: idx as u16,
                x_start,
                x_end,
                family,
                base_elevation,
                uplift,
                heat,
                moisture,
                rain_shadow_factor: shadow_hit as u16,
                fault_proximity: fault_prox,
                void_mechanism,
                subsurface_habitat,
                age_index: (hash_domain(fp, DOMAIN_PROVINCES, idx as u64, x_mid, 0, 9) & 0xFF) as u8,
                sea_connected: is_ocean,
                has_sky_archipelago: (hash_domain(fp, DOMAIN_SKY, idx as u64, x_mid, 0, 11) % 5) == 0,
            });
            work_units += 1;
        }

        // Bounded drainage basins with explicit outlets (enclosed basins stay closed!).
        let mut basins = Vec::new();
        let basin_count = (node_count / 6).clamp(2, 16);
        let b_span = (coast.east_reach_x - coast.west_reach_x).max(64) / basin_count as i32;
        for bi in 0..basin_count {
            let bx0 = coast.west_reach_x + (bi as i32) * b_span;
            let bx1 = (bx0 + b_span - 1).min(coast.east_reach_x);
            let h = hash_domain(fp, DOMAIN_DRAINAGE, bi as u64, bx0, 0, 0);
            let low_x = bx0 + ((h as i32).rem_euclid((bx1 - bx0).max(1)));
            let bed_y = sea_y - 12 + (((h >> 12) as i32).rem_euclid(24));
            let is_ancient = mods.contains(ModifierFlags::OLD_BONES) || ((h >> 20) & 3) == 0;
            let closed = ((h >> 24) & 3) == 0;
            let outlet_x = if closed {
                None
            } else if bi == 0 {
                Some(coast.west_reach_x)
            } else if bi == basin_count - 1 {
                Some(coast.east_reach_x)
            } else {
                Some(if (h & 1) == 0 { bx0 } else { bx1 })
            };
            basins.push(DrainageBasin {
                id: 0xBA51_0000 | bi as u64,
                x_start: bx0,
                x_end: bx1,
                low_x,
                bed_y: bed_y.clamp(height / 5 + 8, height / 2 - 4),
                outlet_x,
                is_ancient_channel: is_ancient,
                river_discharge: (400 + ((h >> 28) & 0x7FF)) as u16,
            });
        }

        // Perched reservoirs (some with wet clay plugs and buried halls below!).
        let res_count = ((width / 512).clamp(2, 10)).min(MAX_RESERVOIRS as i32) as usize;
        let mut reservoirs = Vec::with_capacity(res_count);
        for ri in 0..res_count {
            let h = hash_domain(fp, DOMAIN_AQUIFERS, ri as u64, 0, 0, ri as u32);
            let inland = (coast.east_reach_x - coast.west_reach_x - 80).max(40);
            let cx = coast.west_reach_x + 40 + ((h as i32).rem_euclid(inland));
            let half_w = 10 + (((h >> 14) as i32).rem_euclid(14));
            let top_y = (sea_y - 16 - (((h >> 20) as i32).rem_euclid(18))).max(height / 4);
            let floor_y = top_y + 8 + (((h >> 25) as i32).rem_euclid(8));
            let has_hall = ((h >> 30) & 1) == 0;
            reservoirs.push(ReservoirSpec {
                id: 0xAE50_0000 | ri as u64,
                x_min: cx - half_w,
                x_max: cx + half_w,
                water_top_y: top_y,
                floor_y,
                clay_plug_x: cx + half_w - 2,
                clay_plug_y: floor_y - 2,
                is_perched: top_y < sea_y - 4,
                sea_connected: mods.contains(ModifierFlags::HIGH_WATER) && (cx < coast.west_reach_x + 48 || cx > coast.east_reach_x - 48),
                buried_hall_y: if has_hall { Some((floor_y + 18).min(height - 32)) } else { None },
            });
        }

        // Canonical shared tunnel interfaces crossing region boundaries.
        let mut tunnels = Vec::new();
        for (ri, region) in regions.iter().take(regions.len().saturating_sub(1).min(MAX_TUNNELS)).enumerate() {
            let h = hash_domain(fp, DOMAIN_VOIDS, ri as u64, region.x_end, sea_y, 77);
            if (h % 3) != 0 {
                continue;
            }
            let seam_x = region.x_end;
            let y0 = (sea_y + 44 + ((h >> 8) as i32).rem_euclid((height / 3).max(32))).min(height - 40);
            let tangent = ((h >> 16) as i32).rem_euclid(21) - 10;
            let len = 40 + (((h >> 24) as i32).rem_euclid(48));
            let y1 = (y0 + tangent * len / 100).clamp(sea_y + 20, height - 32);
            let vk = region.void_mechanism;
            if vk == VoidKind::SolidControl {
                continue;
            }
            tunnels.push(TunnelInterface {
                id: 0x70E1_0000 | ri as u64,
                x0: seam_x - len / 2,
                y0,
                x1: seam_x + len / 2,
                y1,
                aperture: 3 + (((h >> 30) as i32).rem_euclid(4)),
                tangent_y_per_100: tangent,
                void_kind: vk,
                wall_matter: region.subsurface_habitat.wall_matter(),
            });
        }

        // Deterministic multi-chunk structure reservations with priority ordering.
        let mut reservations = Vec::new();
        let struct_target = (node_count / 4).clamp(4, 16).min(MAX_STRUCTURES);
        for si in 0..struct_target {
            let h = hash_domain(fp, DOMAIN_STRUCTURES, si as u64, 0, 0, si as u32);
            let fam = (si % 4) as u8;
            let anchor_region = &regions[(h as usize) % regions.len()];
            let sx = (anchor_region.x_start + anchor_region.x_end) / 2;
            let sy = match fam {
                0 => sea_y - 6,                         // TideGauge near shoreline
                1 => anchor_region.base_elevation - 10, // RainCollector on watershed
                2 => anchor_region.base_elevation + 24, // AssayGallery underground
                _ => anchor_region.base_elevation - 18, // WindStation on shelf
            }
            .clamp(24, height - 48);
            let hw = 8 + ((h >> 12) as i32 & 7);
            let hh = 6 + ((h >> 16) as i32 & 5);
            let candidate = StructureReservation {
                owner_id: 0x5700_0000 | si as u64,
                family_tag: fam,
                x_min: (sx - hw).max(-half + 4),
                y_min: (sy - hh).max(4),
                x_max: (sx + hw).min(half - 5),
                y_max: (sy + hh).min(height - 5),
                protected_core_y: sy + hh - 1,
                priority: (h >> 24) as u32,
                age: ((h >> 48) & 0xFF) as u8,
                accepted: true,
                reject_reason: 0,
            };
            let overlaps = reservations.iter().any(|r: &StructureReservation| {
                r.accepted
                    && candidate.x_min <= r.x_max
                    && candidate.x_max >= r.x_min
                    && candidate.y_min <= r.y_max
                    && candidate.y_max >= r.y_min
            });
            let mut finalized = candidate;
            if overlaps {
                finalized.accepted = false;
                finalized.reject_reason = 1;
            }
            reservations.push(finalized);
        }
        reservations.sort_by_key(|r| (std::cmp::Reverse(r.priority), r.owner_id));

        // Deposits across all 6 formation types with exposed hints.
        let mut deposits = Vec::new();
        for di in 0..24 {
            let h = hash_domain(fp, DOMAIN_LANDMARKS, di as u64, 0, 0, di as u32);
            let form = match (di % 6) as u8 {
                0 => DepositForm::SedimentaryBed,
                1 => DepositForm::CrossCuttingSeam,
                2 => DepositForm::LenticularLens,
                3 => DepositForm::HollowGeode,
                4 => DepositForm::IntrusiveContact,
                _ => DepositForm::TransportedPlacer,
            };
            let dx = -half + 64 + ((h as i32).rem_euclid((width - 128).max(16)));
            let dy = (sea_y + 24 + (((h >> 18) as i32).rem_euclid((height / 2).max(32)))).min(height - 32);
            let true_lead = ((h >> 40) % 4) != 0; // 75% predictive > random; 25% false leads!
            let hint_offset_x = if true_lead { ((h >> 44) as i32 & 7) - 3 } else { 24 };
            deposits.push(DepositNode {
                id: 0xDE00_0000 | di as u64,
                form,
                x: dx,
                y: dy,
                host: match form {
                    DepositForm::SedimentaryBed => CosmoMatter::Shale,
                    DepositForm::CrossCuttingSeam => CosmoMatter::Stone,
                    DepositForm::LenticularLens => CosmoMatter::Chalk,
                    DepositForm::HollowGeode => CosmoMatter::CrystalHost,
                    DepositForm::IntrusiveContact => CosmoMatter::Basalt,
                    DepositForm::TransportedPlacer => CosmoMatter::Gravel,
                },
                grade: (40 + ((h >> 32) & 0xBF)) as u8,
                orientation_deg: (((h >> 24) as i16).rem_euclid(180)) - 90,
                branch_count: 1 + (((h >> 28) & 3) as u8),
                hint_x: (dx + hint_offset_x).clamp(-half + 4, half - 5),
                hint_y: (dy - 12).max(16),
                hint_is_true_lead: true_lead,
            });
        }

        // Safe natural spawn near center inland (never inside ocean or bedrock).
        let spawn_hash = hash_domain(fp, DOMAIN_SPAWN, 1, 0, 0, 0);
        let spawn_x = (((spawn_hash as i32).rem_euclid(65)) - 32)
            .clamp(coast.west_reach_x + 12, coast.east_reach_x - 12);
        let spawn_region = Self::region_for_x_in(&regions, width, region_span, spawn_x);
        let spawn_y = (spawn_region.base_elevation - 2).max(height / 5);

        Self {
            descriptor,
            fingerprint: fp,
            sea_y,
            width,
            height,
            region_span,
            coast,
            regions,
            faults,
            basins,
            reservoirs,
            tunnels,
            reservations,
            deposits,
            spawn_x,
            spawn_y,
            build_work_units: work_units,
        }
    }

    /// Estimate exact heap bytes occupied by this `WorldPlan`.
    pub fn estimated_bytes(&self) -> usize {
        std::mem::size_of::<Self>()
            + self.regions.len() * std::mem::size_of::<RegionPlan>()
            + self.faults.len() * std::mem::size_of::<FaultCorridor>()
            + self.basins.len() * std::mem::size_of::<DrainageBasin>()
            + self.reservoirs.len() * std::mem::size_of::<ReservoirSpec>()
            + self.tunnels.len() * std::mem::size_of::<TunnelInterface>()
            + self.reservations.len() * std::mem::size_of::<StructureReservation>()
            + self.deposits.len() * std::mem::size_of::<DepositNode>()
    }

    pub fn region_for_x(&self, x: i32) -> &RegionPlan {
        Self::region_for_x_in(&self.regions, self.width, self.region_span, x)
    }

    fn region_for_x_in(regions: &[RegionPlan], width: i32, span: i32, x: i32) -> &RegionPlan {
        let half = width / 2;
        let idx = ((x + half).max(0) / span.max(1)) as usize;
        &regions[idx.min(regions.len() - 1)]
    }

    /// Total vertical fault displacement at world X (sum of active corridors).
    pub fn fault_offset_at(&self, x: i32) -> i32 {
        let mut total = 0i32;
        for f in &self.faults {
            if x >= f.x_center + f.half_width {
                total = total.saturating_add(f.displacement_y);
            } else if x > f.x_center - f.half_width {
                let t = x - (f.x_center - f.half_width);
                let w = (f.half_width * 2).max(1);
                total = total.saturating_add(f.displacement_y * t / w);
            }
        }
        total
    }

    /// Continuous deterministic surface elevation for world column `x`.
    pub fn surface_y(&self, x: i32) -> i32 {
        let r = self.region_for_x(x);
        let hill = lattice_noise(self.fingerprint, DOMAIN_UPLIFT, x, 0, 48, 1, 10) - 2048;
        let detail = lattice_noise(self.fingerprint, DOMAIN_UPLIFT, x, 0, 14, 1, 11) - 2048;
        let cliff_step = if (self.coast.west_is_steep_cliff && x.abs_diff(self.coast.west_reach_x) < 12)
            || (self.coast.east_is_steep_cliff && x.abs_diff(self.coast.east_reach_x) < 12) {
            -6
        } else {
            0
        };
        let y = r.base_elevation + hill * 6 / 2048 + detail * 2 / 2048 + cliff_step;
        y.clamp(self.height / 5, self.height / 2 - 4)
    }

    /// Check thermal furnace heat (`0..=4096`) at world `(x, y)`.
    pub fn heat_at(&self, x: i32, y: i32) -> u16 {
        let depth_ratio = ((y - self.sea_y).max(0) * 4096 / (self.height - self.sea_y).max(1)).clamp(0, 4096);
        let plume = lattice_noise(self.fingerprint, DOMAIN_THERMAL, x, y, 42, 32, 3);
        let thermal = (depth_ratio * 3 / 4 + plume / 2 - 600).clamp(0, 4096);
        thermal as u16
    }

    /// Return the explanation chain for any legal cell in the world.
    pub fn explain_cell(&self, x: i32, y: i32) -> Option<CellDecision> {
        if !self.descriptor.contains(x, y) {
            return None;
        }
        let r = self.region_for_x(x);
        let surf = self.surface_y(x);
        let fault_off = self.fault_offset_at(x);
        let matter = crate::worldforge::cosmogenesis::pipeline::sample_cosmo_matter(self, x, y);
        let inside_res = self
            .reservoirs
            .iter()
            .any(|res| x >= res.x_min && x <= res.x_max && y >= res.water_top_y && y <= res.floor_y);
        let inside_struct = self
            .reservations
            .iter()
            .find(|s| s.accepted && x >= s.x_min && x <= s.x_max && y >= s.y_min && y <= s.y_max)
            .map(|s| s.owner_id);
        let on_shell_band = crate::worldforge::cosmogenesis::geology::is_shell_band_at(
            y - surf,
            (r.age_index as i32) % 16,
            fault_off,
        );
        let mut chain = vec![
            "01_descriptor",
            "02_continental_mass",
            "03_geological_events",
            "04_relief",
            "05_climate",
        ];
        if fault_off != 0 {
            chain.push("03_fault_offset");
        }
        if on_shell_band {
            chain.push("09_shell_marker_bed");
        }
        if inside_res {
            chain.push("18_aquifer_reservoir");
        }
        if inside_struct.is_some() {
            chain.push("23_structure_reservation");
        }
        if y > self.height * 3 / 4 {
            chain.push("19_thermal_furnace");
        }
        chain.push("35_publish");

        Some(CellDecision {
            x,
            y,
            region_index: r.index,
            family: r.family,
            base_elevation: r.base_elevation,
            final_surface_y: surf,
            heat: self.heat_at(x, y),
            moisture: r.moisture,
            uplift: r.uplift,
            fault_offset_y: fault_off,
            void_kind: r.void_mechanism,
            habitat: r.subsurface_habitat,
            matter,
            on_shell_band,
            inside_reservoir: inside_res,
            inside_structure: inside_struct,
            decision_chain: chain,
        })
    }
}
