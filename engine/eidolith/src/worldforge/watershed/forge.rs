// SPDX-License-Identifier: Apache-2.0
//! Vesperwake controls on the existing Unified pass. No new seed, second
//! world or per-tile cache. Slot order is shared with the creation record.
use super::{vi, Field, Rock, UndergroundBiomeId, Watershed};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct ForgeConfig(pub [i8; 24]);

pub(super) const ELEVATION: usize = 0;
pub(super) const MOUNTAIN: usize = 1;
pub(super) const ROUGH: usize = 2;
pub(super) const OCEAN: usize = 3;
pub(super) const ISLAND: usize = 4;
pub(super) const VALLEY: usize = 5;
pub(super) const RESERVOIR: usize = 6;
pub(super) const FOREST: usize = 7;
pub(super) const DESERT: usize = 8;
pub(super) const WETLAND: usize = 9;
pub(super) const SNOW: usize = 10;
const CAVES: usize = 11;
const CAVERN: usize = 12;
const LINKS: usize = 13;
pub(super) const SKY: usize = 14;
const ORE: usize = 15;
const CRYSTAL: usize = 16;
pub(super) const FAULT: usize = 17;
const CLIMATE: usize = 18;
pub(super) const RIVER: usize = 19;
pub(super) const COAST: usize = 20;
const LAYERS: usize = 21;
const ORE_DEPTH: usize = 22;
// Slot 23 belongs to wayfire placement. It cannot change any terrain cell.

impl ForgeConfig {
    pub fn valid(&self) -> bool {
        self.0.iter().all(|v| (-3..=3).contains(v))
    }

    pub(super) fn value(&self, slot: usize) -> i32 {
        i32::from(self.0[slot])
    }

    pub(super) fn surface_changed(&self) -> bool {
        self.0[..=SNOW] != [0; 11] || self.0[FAULT..=COAST] != [0; 4]
    }

    pub(super) fn beds_changed(&self) -> bool {
        self.0[CAVES..=LINKS] != [0; 3]
            || self.0[ORE..=CRYSTAL] != [0; 2]
            || self.0[LAYERS..=ORE_DEPTH] != [0; 2]
            || self.0[FAULT] != 0
    }

    pub(super) fn climate(&self, value: i32, center: i32) -> i32 {
        (value + (value - center) * self.value(CLIMATE) / 5).clamp(0, 4095)
    }

    pub(crate) fn canopy_bias(&self) -> i32 {
        self.value(FOREST) * 232
    }

    // Keep the strand and the first offshore fishing ledge clear. Raised
    // crowns share the same sloping bottom as the submerged shoals.
    pub(super) fn shelf(&self, f: Field, x: i32, edge: i32, inland: i32, base: i32) -> i32 {
        let sea_distance = -inland;
        if sea_distance <= 6 || edge - x.abs() < 8 {
            return base;
        }
        let coast = self.value(COAST);
        let islands = self.value(ISLAND);
        let ramp = -1 - (sea_distance / 3).min(36);
        let mut bed = if self.value(OCEAN) > 0 {
            // The advancing sea cuts a shelf into former uplands.
            base.min(ramp / 2)
        } else {
            base
        };
        if coast < 0 {
            bed += (ramp - bed) * -coast / 4;
        } else if coast > 0 {
            bed += coast * (f.noise(201, x, 0, 12, 1) + f.noise(202, x, 0, 5, 1) / 3) / 186;
        }
        bed = bed.min(-1);
        if islands <= 0 {
            return bed + islands * (f.noise(23, x, 0, 16, 1) + 320).max(0) / 340;
        }
        // Fit islands to the actual shelf. A wider sea carries bigger islands,
        // not an endless row of identical skerries. Each coast has its own
        // count, each crown a flat landing and separate lee and windward slopes.
        let width = edge - x.abs() + sea_distance;
        let count = (width / 62).clamp(1, 4 + (f.rank(204, x.signum(), 0) % 3) as i32);
        let span = (width + count - 1) / count;
        let sector = sea_distance / span;
        let roll = f.rank(203, sector, x.signum());
        if (roll % 3) as i32 >= islands && sector != count / 2 {
            return bed;
        }
        let centre = span * (35 + ((roll >> 8) % 31) as i32) / 100;
        let offset = sea_distance % span - centre;
        let width_roll = if offset < 0 { roll >> 16 } else { roll >> 24 };
        let radius = (span * (7 + islands * 2 + (width_roll % 15) as i32) / 100).max(6);
        let height = (1 + islands + ((roll >> 32) % 15) as i32).min((span / 7).max(4));
        let flat = (span / 27).clamp(3, 16);
        let d = offset.abs();
        let crown = if d > radius {
            // A submerged ramp meets the native reef without a vertical drop.
            -(d - radius) * 2
        } else {
            let q = (d - flat).max(0) * 256 / (radius - flat);
            let shoulder = f.noise(205, x, 0, (span / 7).clamp(10, 94), 1) / 214;
            (height * (256 - q) / 256 + shoulder * q * (256 - q) / 16384).max(0)
        };
        bed.max(crown.min(sea_distance - 7).min(edge - x.abs() - 8))
    }

    // Copper and iron are mined through Deep Country metadata. Vary the
    // existing vein width with relative depth, never the required tool.
    pub(super) fn ore_width(&self, y: i32, height: i32) -> i32 {
        let width = 82 + 18 * self.value(ORE);
        if self.value(ORE_DEPTH) == 0 {
            return width;
        }
        let depth = (y.clamp(0, height) * 100 / height - 54).clamp(-25, 25);
        width * (100 + depth * self.value(ORE_DEPTH)) / 100
    }
}

// Keep structures, pressure seals, buried rooms and native shared tunnel
// sockets intact even when natural cavities are being narrowed.
fn protected(p: &vi::WorldPlan, x: i32, y: i32) -> bool {
    p.reservations
        .iter()
        .any(|s| s.accepted && (s.x_min..=s.x_max).contains(&x) && (s.y_min..=s.y_max).contains(&y))
        || p.reservoirs.iter().any(|r| {
            (r.x_min - 2..=r.x_max + 2).contains(&x)
                && (r.water_top_y - 1..=r.buried_hall_y.unwrap_or(r.floor_y) + 4).contains(&y)
        })
        || p.tunnels.iter().any(|t| {
            (t.x0.min(t.x1) - t.aperture..=t.x0.max(t.x1) + t.aperture).contains(&x)
                && (t.y0.min(t.y1) - t.aperture..=t.y0.max(t.y1) + t.aperture).contains(&y)
        })
}

impl Watershed {
    // Widen or contract the native cross-sections on their own geological
    // fields. Density controls separate additional pockets, links open
    // lateral erosion routes across pocket and region boundaries.
    fn hollow(&self, p: &vi::WorldPlan, x: i32, y: i32, air: bool) -> bool {
        let density = self.config.value(CAVES);
        let size = self.config.value(CAVERN);
        let links = self.config.value(LINKS);
        if links != 0 {
            let seam = self.field.noise(215, x, y, 66, 17);
            if seam.abs() < links.abs() * 35 {
                return links > 0;
            }
        }
        if density != 0 && self.field.noise(216, x, y, 26, 19) > 930 - density.abs() * 145 {
            return density > 0;
        }
        if size == 0 || air == (size > 0) {
            return air;
        }
        use vi::VoidKind::*;
        let n = |sx, sy, ord| {
            vi::descriptor::lattice_noise(p.fingerprint, vi::DOMAIN_VOIDS, x, y, sx, sy, ord)
        };
        match p.region_for_x(x).void_mechanism {
            FractureNetwork => (n(24, 38, 1) - 2048).abs() < 110 + size * 26,
            DissolutionChamber => n(36, 22, 2) > 2820 - size * 190,
            ThermalPocket => n(28, 28, 4) > 2950 - size * 184,
            AbandonedRiverTube => {
                let bend =
                    vi::descriptor::lattice_noise(p.fingerprint, vi::DOMAIN_VOIDS, x, 0, 64, 1, 3)
                        / 128;
                (y - p.sea_y - 52 - bend).abs() <= 3 + size
            }
            SolidControl => air,
        }
    }

    pub(super) fn configured_bed(
        &self,
        p: &vi::WorldPlan,
        x: i32,
        y: i32,
        surface: i32,
        rock: Rock,
    ) -> Rock {
        // Do not displace water, shell beds, thermal pockets or the floor.
        if !matches!(
            rock,
            Rock::Chalk
                | Rock::Shale
                | Rock::Stone
                | Rock::Basalt
                | Rock::CrystalHost
                | Rock::OreVein
                | Rock::Air
        ) || y < surface + 14
            || y >= self.height * 3 / 4 - 24
        {
            return rock;
        }
        let cfg = self.config;
        let mut out = rock;
        if cfg.0[CAVES..=LINKS] != [0; 3] {
            let hollow = self.hollow(p, x, y, rock == Rock::Air);
            if hollow != (rock == Rock::Air) && !protected(p, x, y) {
                return if hollow { Rock::Air } else { Rock::Stone };
            }
        }
        if rock == Rock::Air {
            return rock;
        }
        let crystal = cfg.value(CRYSTAL);
        if crystal != 0 && y >= surface + 25 {
            let pressure =
                self.field.noise(40, x, y, 45, 38) + self.field.noise(41, x, y, 16, 21) / 3;
            if crystal > 0 && pressure > 970 - crystal * 151 {
                out = Rock::CrystalHost;
            } else if crystal < 0 && rock == Rock::CrystalHost && pressure < -720 - crystal * 405 {
                out = Rock::Basalt;
            }
        }
        let layers = cfg.value(LAYERS);
        let throw = cfg.value(FAULT);
        if (layers != 0 || throw != 0) && !matches!(out, Rock::CrystalHost | Rock::OreVein) {
            // The bedding on either side moves with the same shared fault.
            let phase = y - surface + i32::from(p.region_for_x(x).age_index)
                - p.fault_offset_at(x) * (3 + throw) / 3
                + self.field.noise(218, x, 0, 38, 1) * layers.abs() / 255;
            out = [Rock::Chalk, Rock::Shale, Rock::Stone, Rock::Basalt]
                [phase.div_euclid(16 - layers * 3).rem_euclid(4) as usize];
        }
        if cfg.0[ORE] != 0 || cfg.0[ORE_DEPTH] != 0 {
            if out == Rock::OreVein {
                out = Rock::Stone;
            }
            if out != Rock::CrystalHost
                && self.vein(x, y)
                && matches!(
                    self.zone(x, y),
                    UndergroundBiomeId::DeepCrystalShale | UndergroundBiomeId::FloodedClayChambers
                )
            {
                out = Rock::OreVein;
            }
        }
        if rock != out && protected(p, x, y) {
            rock
        } else {
            out
        }
    }
}
