// SPDX-License-Identifier: Apache-2.0
//! Profile U. Survey the immutable coastline and climate first, then fit a
//! handful of connected sites. No chunk owns placement or rolls a second seed.
use super::*;
use crate::materials::CanonicalMaterial;
type Point = (i32, i32);

#[derive(Clone, Debug)]
pub(crate) struct Atlas {
    pub places: [Point; 9],
    pub spawn: Point,
    pub entrance: Point,
    pub bell: Point,
    pub beacon: Point,
    shaft: i32,
    roof: i32,
    chambers: [i32; 7],
    shelves: [Point; 5],
    wings: i32,
}

impl Atlas {
    // Second vault of the existing Honey Saint bore, in plan coordinates.
    pub(crate) fn winding_floor(&self) -> i32 {
        self.chambers[1]
    }

    // These are the actual generated Aetherstone floors, in plan coordinates.
    pub(crate) fn wind_shelves(&self) -> &[Point; 5] {
        &self.shelves
    }
}

impl Watershed {
    fn grade(&mut self, x: i32, y: i32, region: (Province, Habitat), depth: i32, flint: bool) {
        let i = (x + self.banks.len() as i32 / 2) as usize;
        let b = &mut self.banks[i];
        b.c.surface_y = y;
        b.water = y - depth;
        b.crack = false;
        b.flint = flint;
        b.c.province = region.0;
        b.habitat = region.1;
        b.c.uplift = (b.c.sea_y - y).max(0) as u16;
        match region.0 {
            Province::Wetland => b.c.moisture = b.c.moisture.max(3020),
            Province::Forest => b.c.moisture = b.c.moisture.clamp(2440, 3050),
            Province::Alpine => b.c.heat = b.c.heat.min(680),
            Province::DryBasin => {
                b.c.heat = b.c.heat.max(2320);
                b.c.moisture = b.c.moisture.min(1250);
            }
            Province::Highlands => b.c.moisture = b.c.moisture.min(1320),
            _ => {}
        }
    }
    pub(super) fn reserve_atlas(&mut self) -> Option<()> {
        use Habitat::*;
        use Province::*;
        let sea = self.column(0)?.sea_y;
        let width = self.banks.len() as i32;
        let mut places = [(0, 0); 9];
        let mut beacon = (0, 0);
        // The dry fishing stance touches two open water columns. The pearl
        // anchor is farther seaward, in three contiguous submerged columns.
        for (west, x, dir) in [(true, self.west, -1), (false, self.east, 1)] {
            let morning = self.dawn_west == west;
            let depth = if morning {
                3
            } else {
                4 + (self.priority(813, x, sea) % 3) as i32
            };
            let shore = if morning { AuroralSea } else { Dreadtide };
            for dx in -3..=6 {
                let c = x + dir * dx;
                if dx <= 0 {
                    self.grade(c, sea, (Shore, Windgrass), 0, false);
                } else {
                    self.grade(c, sea + depth, (Ocean, shore), depth, false);
                }
            }
            places[if morning { 4 } else { 5 }] = (x, sea);
            if !morning {
                beacon = (x + dir * 3, sea + depth);
            }
        }
        // Partition *only the search space*. Fit each family to a distinct
        // drainage area. The constrained fallback uses the least disruptive
        // short cut or fill in that area. The adjacent fen/steppe share one.
        let axis = self.west + 14;
        let span = (self.east - 14 - axis) / 6;
        if span < 48 {
            return None;
        }
        let mut occupied = 0u8;
        let mut spawn = (0, 0);
        let mut entrance = (0, 0);
        let mut shaft = 0;
        let mut bell = (0, 0);
        let mut families = [0, 1, 2, 3, 4, 5];
        families.sort_by_key(|&kind| self.priority(814, kind, 0));
        let modes = [
            (Meadow, Windgrass),
            (Forest, Cloudpine),
            (DryBasin, Sunscar),
            (Wetland, Lanternfen),
            (Wetland, Lanternfen),
            (Alpine, Rimepeak),
        ];
        for kind in families {
            let region = modes[kind as usize];
            let mut choice = None;
            // At most 6*6*128 surveys. Widen ecosystems on large worlds.
            let radius = (15 + (width / 2048).min(40) + (self.priority(821, kind, 0) % 4) as i32)
                .min(span / 2 - 5);
            for sector in 0..6 {
                if occupied & (1 << sector) != 0 {
                    continue;
                }
                let left = axis + span * sector + radius + 4;
                let count = span - 2 * (radius + 4);
                for i in 0..count.min(128) {
                    let x = left + i * count / count.min(128);
                    let b = self.bank(x)?;
                    let y = b.c.surface_y;
                    let slope = (self.column(x - 3)?.surface_y - y).abs()
                        + (self.column(x + 3)?.surface_y - y).abs();
                    let fit = match kind {
                        0 => -x.abs() * 64 / width - slope * 4,
                        1 => i32::from(b.c.moisture) / 64 - slope * 2,
                        2 => i32::from(b.c.heat) / 64 - i32::from(b.c.moisture) / 80,
                        3 | 4 => i32::from(b.c.moisture) / 60 + (y - b.water) * 5 - slope * 3,
                        _ => (sea - y).min(75) - i32::from(b.c.heat) / 70,
                    };
                    let score = fit
                        + 45 * i32::from(b.habitat == region.1)
                        + (self.priority(823 + kind as u64, x, y) % 36) as i32;
                    if choice.map_or(true, |(s, _, _, _)| score > s) {
                        choice = Some((score, sector, x, y));
                    }
                }
            }
            let (_, sector, x, original) = choice?;
            occupied |= 1 << sector;
            let jitter = (self.priority(828, x, kind) % 4) as i32;
            let y = match kind {
                5 => original.min(sea - 14 - jitter).max(self.height / 4 + 5),
                3 | 4 => original.clamp(sea - 17 - jitter, sea - 2),
                _ => original.clamp(self.height / 4 + 6, sea - 2),
            };
            let hand = if self.priority(829, x, y) & 1 == 0 {
                -1
            } else {
                1
            };
            let cut = x + hand * (7 + jitter);
            let depth = 9 + jitter;
            let fen = x - 7;
            for delta in -radius..=radius {
                let c = x + delta;
                let d = delta.abs();
                let (zone, level, water, flint) = match kind {
                    0 => (region, y, 0, c == cut || c == cut + hand),
                    1 => (region, y + (d - 5).max(0) / 5, 0, false),
                    2 => (region, y, 0, d <= 3),
                    3 => (region, y, 0, false),
                    4 if (1..=4 + jitter).contains(&(c - fen)) => (region, y + 2, 2, false),
                    4 if delta >= 0 => (
                        (Highlands, VitrialSteppe),
                        y - (delta / 5).min(2),
                        0,
                        d == 6,
                    ),
                    4 => (region, y, 0, false),
                    _ => (region, y + (d - 2).clamp(0, 5), 0, false),
                };
                let keep = match kind {
                    0 => 11,
                    4 => 12,
                    5 => 6,
                    _ => 5,
                };
                // Blend the graded core back into this bank's original slope.
                let weight = (d - keep).max(0);
                let blend = radius - keep + 1;
                let old = self.column(c)?.surface_y;
                let surface = level + (old - level) * weight / blend;
                self.grade(c, surface, zone, water, flint);
            }
            match kind {
                0 => {
                    spawn = (x, y);
                    entrance = (cut, y);
                    places[7] = (cut, y + depth + 3);
                }
                1 => places[0] = (x, y),
                2 => {
                    shaft = x;
                    places[1] = (x, 0);
                }
                3 => places[2] = (x, y),
                4 => {
                    places[3] = (fen, y);
                    places[8] = (x + 3, y);
                }
                _ => {
                    bell = (x, y);
                    places[6] = bell;
                }
            }
        }
        let roof = self.column(shaft)?.surface_y;
        let mut chambers = [0; 7];
        for (i, fraction) in [6, 12, 19, 29, 49, 68, 87].into_iter().enumerate() {
            chambers[i] = roof
                + (self.height - roof) * fraction / 100
                + (self.priority(833, shaft, i as i32) % 5) as i32;
        }
        places[1].1 = chambers[2];
        let wings = 3 + (self.priority(832, shaft, roof) % 4) as i32;
        let ledge =
            (self.height / 4 - 1).min(bell.1 - 16) - (self.priority(835, bell.0, 0) % 5) as i32;
        let dir = if self.priority(834, bell.0, 0) & 1 == 0 {
            -1
        } else {
            1
        };
        let shelves = std::array::from_fn(|i| {
            let shift = [4, -5, 7, -6, 5][i];
            (bell.0 + dir * shift, ledge - (ledge - 12) * i as i32 / 4)
        });
        self.atlas = Some(Box::new(Atlas {
            places,
            spawn,
            entrance,
            shaft,
            roof,
            bell,
            beacon,
            chambers,
            shelves,
            wings,
        }));
        Some(())
    }
}
impl Atlas {
    pub(crate) fn orchard(&self, x: i32) -> bool {
        x.abs_diff(self.places[0].0) == 3
            || x == self.places[3].0 - 3
            || x.abs_diff(self.spawn.0) == 4
    }
    pub(crate) fn ore(&self, x: i32, y: i32) -> Option<CanonicalMaterial> {
        let (a, b) = self.places[7];
        // The bore must never require the copper or iron tool it leads to.
        if x == a && (self.entrance.1 + 2..=b).contains(&y) {
            return Some(CanonicalMaterial::Stone);
        }
        if !(b - 2..=b).contains(&y) {
            return None;
        }
        match x - a {
            -5..=-4 => Some(CanonicalMaterial::CopperOre),
            4..=5 => Some(CanonicalMaterial::IronOre),
            _ => None,
        }
    }
    pub(super) fn cell(&self, x: i32, y: i32, height: i32) -> Option<Cell> {
        use Habitat::*;
        use Matter::*;
        let (a, b) = self.entrance;
        if x.abs_diff(a) <= 5 && y >= b && y <= self.places[7].1 + 1 {
            let floor = self.places[7].1;
            let open = x.abs_diff(a) <= 3 && (floor - 3..floor).contains(&y);
            return Some(Cell {
                layer: Layer::Rootlands,
                habitat: Rootlands,
                matter: if open { Air } else { Stone },
            });
        }
        if x.abs_diff(self.shaft) <= self.wings as u32
            && y >= self.roof + 4
            && y <= self.chambers[6] + 1
        {
            let index = self.chambers.partition_point(|&floor| floor + 1 < y).min(6);
            let floor = self.chambers[index];
            let (habitat, layer) = [
                (Rootlands, Layer::Rootlands),
                (Sporewood, Layer::Rootlands),
                (CrystalVault, Layer::HollowDeeps),
                (HollowDeeps, Layer::HollowDeeps),
                (BuriedAges, Layer::BuriedAges),
                (AbyssalCrust, Layer::AbyssalCrust),
                (Infernum, Layer::Infernum),
            ][index];
            let d = (x - self.shaft).abs();
            let arch = 3 + (self.wings - d) / 2;
            if d <= 1 || y >= floor - arch - 1 {
                let open = (floor - arch..floor).contains(&y) && d < self.wings;
                return Some(Cell {
                    habitat,
                    layer,
                    matter: if open { Air } else { Stone },
                });
            }
        }
        if x.abs_diff(self.bell.0) <= 10 && y < height / 4 {
            // Keep the launch channel clear. The first ledge catches the
            // low bell's gust; the upper route crosses alternating shelves.
            let i = self
                .shelves
                .partition_point(|&(_, floor)| floor > y + 1)
                .min(4);
            let (a, b) = self.shelves[i];
            let platform = x.abs_diff(a) <= 2 && (b..=b + 1).contains(&y);
            let habitat = [
                Cloudgardens,
                ZephyrIsles,
                EmpyreanCities,
                Thunderwreath,
                AstralFrontier,
            ][i];
            let layer = if i == 4 {
                Layer::AstralFrontier
            } else {
                Layer::EmpyreanReach
            };
            return Some(Cell {
                layer,
                habitat,
                matter: if platform { Aetherstone } else { Air },
            });
        }
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{
        genesis::Size,
        vesper_world::{crc32_ieee, VesperWorld, TILE_AIR, TILE_BEDROCK},
    };

    #[test]
    fn infinitum_keeps_wayfarer_furnace_and_rejects_foreign_tags() {
        let key=WorldKey{seed:142,size:Size::Tiny,id:[37;16]};
        let fresh=VesperWorld::begin_oath_versioned(key,[6;16],UNIFIED,21).unwrap();
        let current=fresh.encode_save();
        assert_eq!(current[33],b'I');
        let reloaded=VesperWorld::decode_save(&current,22).unwrap();
        assert_eq!(reloaded.encode_save(),current);
        let mut original=current.clone();
        let n=original.len()-4;
        for marker in [b'C',b'W',0,b'U'] {
            original[33]=marker;
            let crc=crc32_ieee(&original[..n]);
            original[n..].copy_from_slice(&crc.to_be_bytes());
            if marker!=b'U' { assert!(VesperWorld::decode_save(&original,23).is_err()); }
        }
        let earlier=VesperWorld::decode_save(&original,24).unwrap();
        assert_eq!(earlier.encode_save(),original);
        let plan=earlier.world_plan().unwrap();
        let region=plan.watershed.as_ref().unwrap();
        let next=reloaded.world_plan().unwrap().watershed.as_ref().unwrap();
        assert!(!region.infinitum && next.infinitum);
        let ceiling=plan.height*3/4;
        let mut changed=0;
        for x in (-480..480).step_by(7) {
            for y in ceiling-24..=ceiling+24 {
                let a=region.stratum(x,y);
                let b=next.stratum(x,y);
                if a!=b {
                    assert!(y.abs_diff(ceiling)<=22);
                    changed+=1;
                }
            }
        }
        assert!(changed>0);
        assert_eq!(earlier.roots_frame(31),reloaded.roots_frame(31));
    }

    fn sample(seed: i64, size: Size, round_trip: bool) {
        let key = WorldKey {
            seed,
            size,
            id: [9; 16],
        };
        let mut w =
            VesperWorld::begin_continental_versioned(key, UNIFIED, 1).expect("safe landing");
        let plan = w.world_plan().unwrap();
        let offset = plan.y_offset;
        let a = plan
            .watershed
            .as_ref()
            .unwrap()
            .atlas
            .as_deref()
            .unwrap()
            .clone();
        assert!(w.roots_frame(98)[1..].iter().all(|&n| n == 0));
        let cell = |x, y| w.continental_cell(x, y - offset).unwrap();
        let mut habitats = 0u32;
        for (i, &(x, y)) in a.places.iter().enumerate() {
            assert!(a.places[..i]
                .iter()
                .all(|&(u, v)| u.abs_diff(x) > 8 || v.abs_diff(y) > 6));
            let floor = cell(x, y);
            assert!(matches!(
                floor.matter,
                Matter::Soil | Matter::Stone | Matter::Ice | Matter::Sand
            ));
            assert_eq!(cell(x, y - 1).matter, Matter::Air);
            assert_eq!(cell(x, y - 2).matter, Matter::Air);
            habitats |= 1 << floor.habitat as u8;
        }
        for (i, sea) in [(4, Habitat::AuroralSea), (5, Habitat::Dreadtide)] {
            let (x, y) = a.places[i];
            let wet = x + x.signum();
            for d in 0..=1 {
                let water = cell(wet, y + d);
                assert_eq!(water.matter, Matter::Water);
                assert_eq!(water.habitat, sea);
                habitats |= 1 << water.habitat as u8;
            }
        }
        assert_eq!(cell(a.shaft, a.roof).habitat, Habitat::Sunscar);
        habitats |= 1 << cell(a.shaft, a.roof).habitat as u8;
        for y in a.chambers {
            for dx in -1..=1 {
                assert_eq!(cell(a.shaft + dx, y).matter, Matter::Stone);
                assert_eq!(cell(a.shaft + dx, y - 2).matter, Matter::Air);
            }
            habitats |= 1 << cell(a.shaft, y).habitat as u8;
        }
        for (x, y) in a.shelves {
            assert_eq!(cell(x, y).matter, Matter::Aetherstone);
            assert_eq!(cell(x, y - 1).matter, Matter::Air);
            habitats |= 1 << cell(x, y).habitat as u8;
        }
        assert_eq!(
            habitats,
            (1 << 20) - 1,
            "missing habitat in {size:?} {seed}"
        );
        assert!((a.roof..=a.chambers[6]).all(|y| w.tile(a.shaft, y - offset) != TILE_BEDROCK));
        assert!((a.shelves[0].1 - 14..a.bell.1).all(|y| w.tile(a.bell.0, y - offset) == TILE_AIR));
        let (x, y) = a.entrance;
        assert_eq!(
            w.virgin_mineral(x, y - offset),
            CanonicalMaterial::FlintDeposit
        );
        assert_eq!(
            w.virgin_mineral(x - 4, a.places[7].1 - offset),
            CanonicalMaterial::CopperOre
        );
        assert_eq!(
            w.virgin_mineral(x + 4, a.places[7].1 - offset),
            CanonicalMaterial::IronOre
        );
        let ruins = w.ruins().unwrap();
        assert!(ruins.0.iter().all(Option::is_some));
        assert!(w.sky_landing(ruins, a.bell.0, a.bell.1 - offset).is_some());
        for dx in [-3, 3] {
            assert!(w.test_grove_tree(a.places[0].0 + dx, a.places[0].1 - offset));
        }
        // Spatial probes use the gameplay predicates. These do not simulate
        // the traversal time, combat skill or item grind of a real player.
        let stand = |w: &mut VesperWorld, (x, y): Point| {
            w.x = f64::from(x) + 0.5;
            w.y = f64::from(y - offset) - 0.72;
            w.vy = 0.;
            assert!(!w.blocked(w.x, w.y));
            assert!(w.is_grounded());
        };
        for (i, &site) in a.places.iter().enumerate().take(6).skip(3) {
            stand(&mut w, site);
            assert_eq!(w.test_fishing_bank(), Some(i as i32 - 3));
        }
        use crate::cataclysm::{Blight, Boss, Difficulty, History};
        let sea_station = |i: usize| {
            let bank = a.places[i].0;
            let x = bank + 3 * bank.signum();
            (
                x,
                if i == 5 {
                    a.beacon.1
                } else {
                    a.places[i].1 + 3
                },
            )
        };
        for (path, quarry) in [
            (Blight::GildedRot, Boss::HoneySaint),
            (Blight::Nullbloom, Boss::HollowChoir),
        ] {
            w.wild.history = Some(History::new(
                crate::wild::identity(key),
                Difficulty::Medium,
                path,
            ));
            for ((x, y), boss) in [
                (a.places[2], Boss::FenCrown),
                ((a.shaft, a.chambers[3]), Boss::BellEater),
                (sea_station(4), Boss::PearlWidow),
                (sea_station(5), Boss::TideFather),
                ((a.shaft | 1, a.chambers[6]), Boss::KilnHeart),
                (a.places[1], quarry),
                (a.shelves[3], Boss::StormKite),
                (a.shelves[4], Boss::StarWarden),
                ((a.shaft & !1, a.chambers[6]), Boss::CinderOracle),
            ] {
                stand(&mut w, (x, y));
                if matches!(boss, Boss::StormKite | Boss::StarWarden) {
                    w.y -= 1.;
                    assert!(!w.blocked(w.x, w.y));
                }
                let row = (w.y + 0.72).round() as i32;
                assert_eq!(w.station(x, row), Some(boss), "{seed} {size:?} {x} {y}");
                assert!(w.wild.history.as_mut().unwrap().defeat(boss).is_some());
            }
            assert!(w.wild.history.as_ref().unwrap().ending().is_some());
        }
        w.wild.history = None;
        if !round_trip {
            return;
        }
        let repeat = Watershed::unified(WorldKey { id: [5; 16], ..key }).unwrap();
        assert_eq!(
            a.places,
            repeat.watershed.unwrap().atlas.as_ref().unwrap().places
        );
        for (i, &(x, y)) in a.places.iter().enumerate() {
            w.x = f64::from(x) + 0.5;
            w.y = f64::from(y - offset) - 1.0;
            w.step_tick(0., false);
            let frame = w.roots_frame(98);
            assert_eq!(frame[1], (1 << (i + 1)) - 1);
            assert_eq!(frame[2], i as i32 + 1);
            assert_eq!(&frame[3 + i * 2..5 + i * 2], &[x, y - offset]);
            assert!(frame[5 + i * 2..21].iter().all(|&v| v == 0));
            assert!(frame[22..].iter().all(|&v| v == 0));
            // Only the prefix visited so far may have journal variants.
            let seen = (1 << (3 * (i + 1))) - 1;
            assert_eq!(frame[21] & !seen, 1 << 29);
            let site = 7 << (3 * i);
            assert_eq!(frame[21] & site, w.roots_frame(119)[3] & site);
        }
        let bytes = w.encode_save();
        if seed == 142 && size == Size::Tiny {
            if let Some(path) = std::env::var_os("VESPER_ATLAS_TEST_SAVE") {
                std::fs::write(path, &bytes).unwrap();
            }
        }
        let restored = VesperWorld::decode_save(&bytes, 3).unwrap();
        assert_eq!(restored.roots_frame(98), w.roots_frame(98));
        assert_eq!(restored.encode_save(), bytes);
        for back in [12, 8] {
            let mut bad = bytes.clone();
            let n = bad.len();
            bad[n - back] ^= 0x80;
            let crc = crc32_ieee(&bad[..n - 4]);
            bad[n - 4..].copy_from_slice(&crc.to_be_bytes());
            assert!(VesperWorld::decode_save(&bad, 3).is_err());
        }
    }
    #[test]
    fn walk_cut_and_reopen() {
        for (n, size) in Size::ALL.into_iter().enumerate() {
            let key = WorldKey {
                size,
                seed: [142, 12, -905, 8, 0, i64::MIN, i64::MAX][n],
                id: [4; 16],
            };
            let mut w = VesperWorld::begin_continental_versioned(key, UNIFIED, 41).unwrap();
            let p = w.world_plan().unwrap();
            let a = p.watershed.as_ref().unwrap().atlas.as_ref().unwrap();
            let (target, top) = a.entrance;
            let offset = p.y_offset;
            let floor = a.places[7].1 - offset;
            let center = f64::from(target) + 0.5;
            for _ in 0..200 {
                let delta = center - w.x;
                if delta.abs() < 0.09 && w.is_grounded() {
                    break;
                }
                w.step_tick(delta.signum(), false);
            }
            assert!((w.x - center).abs() < 0.15);
            let mut event = 1;
            for y in top - offset..floor - 3 {
                assert!(
                    w.mine(41, event, target, y),
                    "{size:?} {y} {:?}",
                    w.mineral_at(target, y)
                );
                event += 1;
                for _ in 0..75 {
                    w.step_tick(0., false);
                    if w.is_grounded() {
                        break;
                    }
                }
            }
            assert!(w.is_grounded());
            assert_eq!(w.roots_frame(98)[1], 1 << 7);
            let bytes = w.encode_save();
            let mut after = VesperWorld::decode_save(&bytes, 42).unwrap();
            assert_eq!(after.tile(target, top - offset), TILE_AIR);
            assert_eq!(after.roots_frame(98), w.roots_frame(98));
            assert_eq!(after.encode_save(), bytes);
            assert!(!after.mine(41, event, target, floor));
        }
    }
    #[test]
    fn complete_worlds() {
        for size in Size::ALL {
            for seed in [i64::MIN, 0, 142, 1963716225, i64::MAX] {
                eprintln!("checking {size:?} {seed}");
                sample(seed, size, true);
            }
        }
    }
    #[test]
    #[ignore = "opt-in randomized coverage across 2100 seeds and sizes"]
    fn atlas_soak() {
        for n in 0..2100 {
            sample(mix(n) as i64, Size::ALL[n as usize % 7], false)
        }
    }
}

#[cfg(test)]
mod footpaths;
#[cfg(test)]
mod forge_checks;
