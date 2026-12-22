//! Lanternfen roost. The reed, water contact, heron support and landing
//! arc share the live collision query. No state is written by presentation.
use crate::{
    genesis::{Habitat, Matter},
    vesper_world::VesperWorld,
};
#[derive(Debug, Clone, Copy)]
pub(crate) struct Roost {
    x: i32,
    floor: i32,
    side: i32,
    started: i64,
}
const BANK_PAIR: i32 = 13;
impl VesperWorld {
    pub(crate) fn roost_at(&self, x: i32, y: i32) -> bool {
        self.wild.roost.is_some_and(|r| (r.x, r.floor) == (x, y))
    }
    pub(crate) fn bank_water(&self, x: i32, y: i32) -> bool {
        self.tile(x, y) == 0
            && self.continental_cell(x, y).is_some_and(|c| {
                c.habitat == Habitat::Lanternfen
                    && self
                        .pool_depth(x, y)
                        .map_or(c.matter == Matter::Water, |n| n >= 250)
            })
    }
    /// Rain can restore moss on dirt. It cannot rebuild a cut bank beside
    /// open water. Consult the immutable bed so filling the pool later
    /// cannot restore the reward or erase an old excavation.
    pub(crate) fn native_wick_bed(&self, x: i32, y: i32) -> bool {
        self.watershed_rules()
            && self.surface(x) == y
            && self
                .continental_cell(x, y)
                .is_some_and(|c| c.habitat == Habitat::Lanternfen && c.matter == Matter::Soil)
            && [-1, 1].into_iter().any(|d| {
                self.continental_cell(x + d, y)
                    .is_some_and(|c| c.habitat == Habitat::Lanternfen && c.matter == Matter::Water)
            })
    }
    pub(crate) fn wick_site(&self, x: i32, y: i32) -> bool {
        self.tile(x, y) == 1
            && self.native_wick_bed(x, y)
            && !self.edits.contains_key(&(x, y))
            && self
                .continental_cell(x, y - 1)
                .is_some_and(|c| c.matter == Matter::Air)
            && (1..=2).all(|i| self.tile(x, y - i) == 0 && !self.flowing(x, y - i))
            && [-1, 1].into_iter().any(|d| self.bank_water(x + d, y))
    }
    fn roost_fits(&self, r: Roost) -> bool {
        let Roost {
            x,
            floor: y,
            side: s,
            ..
        } = r;
        if !self.wick_site(x, y) || !self.bank_water(x + s, y) {
            return false;
        }
        let bird = x + 2 * s;
        // A wader needs a real shallow shelf, not the deep end of a pool.
        let foot = y + i32::from(self.bank_water(bird, y));
        (1..=3).contains(&self.tile(bird, foot))
            && self
                .continental_cell(bird, foot)
                .is_some_and(|c| c.habitat == Habitat::Lanternfen)
            && (0..=2).all(|i| {
                (1..=3).all(|j| self.tile(x + i * s, y - j) == 0 && !self.flowing(x + i * s, y - j))
            })
            && (0..=2).all(|i| {
                self.continental_cell(x + i * s, y - 1)
                    .is_some_and(|c| c.matter == Matter::Air)
            })
            && !self
                .world_plan()
                .unwrap()
                .reservations
                .iter()
                .any(|a| a.left <= x + 2 && a.right >= x - 2)
    }
    pub(crate) fn marsh_tick(&mut self) {
        if !self.watershed_rules() || self.wild.hunt.is_some() {
            self.wild.roost = None;
            return;
        }
        let (px, py) = (self.x.floor() as i32, self.y.floor() as i32);
        if let Some(r) = self.wild.roost {
            let (keep_x, keep_y) =
                if self.terrain_version() >= crate::worldforge::watershed::COSMO_RIVER {
                    (56, 44)
                } else {
                    (12, 8)
                };
            if r.x.abs_diff(px) <= keep_x && r.floor.abs_diff(py) <= keep_y && self.roost_fits(r) {
                return;
            }
            self.wild.roost = None;
        }
        if self.clock_ticks % 15 != 0 {
            return;
        }
        let Some(land) = self.world_plan().and_then(|p| p.watershed.as_ref()) else {
            return;
        };
        // Prepare a bank before it reaches the camera. The interaction
        // window stays small and remains independently reach-checked.
        let (reach, height) = if self.terrain_version() >= crate::worldforge::watershed::COSMO_RIVER
        {
            (44, 32)
        } else {
            (10, 7)
        };
        self.wild.roost = (px - reach..=px + reach)
            .filter_map(|x| {
                let y = self.surface(x);
                if y.abs_diff(py) > height || !self.wick_site(x, y) {
                    return None;
                }
                if self.terrain_version() >= crate::worldforge::watershed::COSMO_RIVER
                    && self.bank_resident_at(x, y)
                {
                    return None;
                }
                let side = if self.bank_water(x - 1, y) { -1 } else { 1 };
                let r = Roost {
                    x,
                    floor: y,
                    side,
                    started: self.clock_ticks,
                };
                (self.roost_fits(r) && land.priority(355, x, y) & 3 != 0).then_some(r)
            })
            .min_by_key(|r| (r.x.abs_diff(px), land.priority(356, r.x, r.floor)));
    }
    pub(crate) fn publish_marsh(&self, p: &mut [i32; 28]) {
        let Some(r) = self.wild.roost else {
            return;
        };
        if matches!(p[5], 8 | 9 | 12)
            || r.x.abs_diff(self.x.floor() as i32) > 12
            || r.floor.abs_diff(self.y.floor() as i32) > 8
        {
            return;
        }
        self.bank_pose(p)
    }
    pub(crate) fn bank_pose(&self, p: &mut [i32; 28]) {
        let Some(r) = self.wild.roost else {
            return;
        };
        if self.wild.hunt.is_some() || !self.roost_fits(r) {
            return;
        }
        let t = (self.clock_ticks - r.started).rem_euclid(240) as i32;
        // In sixteenths. Contact occurs on tick 90, withdrawal on 151.
        let step = match t {
            0..=65 => 0,
            66..=89 => t - 66,
            90..=150 => 24,
            151..=174 => 174 - t,
            _ => 0,
        };
        let dx = (16 * step + 12) / 24;
        let up = (16 * (24 - step) + 12) / 24 + (step * (24 - step) * 13 + 72) / 144;
        let wade = i32::from(self.bank_water(r.x + r.side * 2, r.floor));
        let contact = i32::from((90..=150).contains(&t) && self.bank_water(r.x + r.side, r.floor));
        // WLD1 actor 18, intent 13. The compact pose is exact in f32.
        // Anchor is the foot of the reed. Other actors retain their packet.
        p[1] = 18;
        p[2] = r.x * 16 + 8;
        p[3] = r.floor * 16;
        p[4] = r.side;
        p[5] = BANK_PAIR;
        p[6] = dx | (up << 5) | (wade << 11) | (contact << 12);
        p[7] = t;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{genesis::Size, worldforge::WorldKey};
    #[test]
    fn reed_release_and_return() {
        let mut witnesses = 0;
        for seed in 0..512 {
            let mut w = VesperWorld::begin_continental_versioned(
                WorldKey {
                    seed,
                    id: [1; 16],
                    size: Size::Tiny,
                },
                3,
                7,
            )
            .unwrap();
            let plan = w.world_plan().unwrap();
            let sx = plan.spawn_x;
            let y = w.surface(sx);
            for _ in 0..21 {
                w.step_tick(0., false);
            }
            let Some(r) = w.wild.roost else {
                continue;
            };
            let f = w.wild_frame();
            if f[5] != 13 {
                continue;
            }
            println!(
                "seed {seed} spawn {sx},{y} reed {} {} facing {} offered {}",
                r.x, r.floor, r.side, f[26]
            );
            let mut contact = false;
            for _ in 0..190 {
                w.step_tick(0., false);
                let p = w.wild_frame();
                if p[5] == 13 && p[6] & 4096 != 0 {
                    assert_eq!(p[6] & 2047, 16);
                    assert!(w.bank_water(r.x + r.side, r.floor));
                    contact = true;
                }
            }
            assert!(contact);
            let mut bad = w.clone();
            // Filling the channel, losing the supporting shelf, or boxing in
            // the jump must all veto the very same roost.
            let bird = r.x + 2 * r.side;
            let foot = r.floor + i32::from(w.bank_water(bird, r.floor));
            for (x, y, tile) in [
                (r.x + r.side, r.floor, 3),
                (bird, foot, 0),
                (r.x, r.floor - 2, 3),
            ] {
                bad.edits.insert((x, y), tile);
                assert!(!bad.roost_fits(r));
                bad.edits.remove(&(x, y));
                assert!(bad.roost_fits(r));
            }
            let dry = (-500..500)
                .find(|&x| {
                    let y = w.surface(x);
                    w.continental_cell(x, y).unwrap().habitat != Habitat::Lanternfen
                        && w.tile(x, y) == 1
                })
                .unwrap();
            assert!(!w.roost_fits(Roost {
                x: dry,
                floor: w.surface(dry),
                ..r
            }));
            let stand = r.x - 2 * r.side;
            for _ in 0..120 {
                let dx = stand as f64 + 0.5 - w.x;
                if dx.abs() < 0.09 {
                    break;
                }
                w.step_tick(dx.signum(), false);
            }
            for _ in 0..12 {
                w.step_tick(0., false);
            }
            let page = w.wild_frame();
            if page[26] != 107 || page[17] != r.x || page[18] != r.floor {
                continue;
            }
            assert!(w.wild_use(7, page[10] as u32, 107));
            assert!(!w.wild_use(7, page[10] as u32, 107));
            assert!(!w.roost_fits(r));
            let mut cold = VesperWorld::decode_save(&w.encode_save(), 8).unwrap();
            let mut rain = false;
            for _ in 0..1800 {
                cold.step_tick(0., false);
                rain |= cold.weather_is_rain(r.x);
                assert_eq!(
                    cold.tile(r.x, r.floor),
                    0,
                    "seed {seed} tick {} rain={rain}",
                    cold.clock_ticks
                );
            }
            assert!(!cold.wick_site(r.x, r.floor));
            assert!(cold.wild.roost.map_or(true, |q| q.x != r.x));
            println!("harvest verified {seed}");
            witnesses += 1;
            if witnesses == 2 {
                break;
            }
        }
        assert_eq!(witnesses, 2);
    }
}
