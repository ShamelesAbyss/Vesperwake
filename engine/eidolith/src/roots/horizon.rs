// SPDX-License-Identifier: Apache-2.0
//! The Atlas owns geography and WAY1 owns discovery. HZN1 supplies only
//! local architectural poses. Slot numbers are stable within the world id.
use super::VesperWorld;
use crate::vesper_world::{TILE_EARTH, TILE_LUMEN, TILE_MOSS, TILE_STONE};

const REFUGES: [usize; 4] = [0, 3, 4, 8];

impl VesperWorld {
    // Choose the drier shoulder. A player edit cannot move an existing socket.
    fn lamp_shoulder(&self, x: i32, floor: i32) -> i32 {
        let west = self.surface(x - 2);
        let east = self.surface(x + 2);
        let hand = if west < east || west == east && (self.seed ^ i64::from(x)) & 1 == 0 {
            -1
        } else {
            1
        };
        let post = x + hand * 2;
        if self.surface(post) >= floor - 2 && self.editable(post, floor - 4) {
            hand
        } else {
            0
        }
    }

    fn lamp_installed(&self, x: i32, y: i32, side: i32) -> bool {
        side != 0 && self.edits.get(&(x + 2 * side, y - 4)) == Some(&TILE_LUMEN)
    }

    pub(super) fn horizon_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        let Some((atlas, offset)) = self.atlas() else {
            return p;
        };
        p[0] = 0x485a4e31;
        let here = self.x.floor() as i32;
        for (i, &(x, height)) in atlas.places.iter().enumerate() {
            if x.abs_diff(here) > 128 {
                continue;
            }
            let floor = match i {
                1 => self.surface(x),
                7 => atlas.entrance.1 - offset,
                _ => height - offset,
            };
            let bit = 1 << i;
            p[1] |= bit;
            let mut key = self.seed as u64 ^ (x as u64).rotate_left(31) ^ i as u64;
            key = (key ^ key.rotate_right(29)).wrapping_mul(0x9e3779b97f4a7c15);
            p[3] |= ((key >> 61) as i32) << (3 * i);
            p[4 + 2 * i] = x;
            p[5 + 2 * i] = floor;
            let seen = self.roots.discoveries & bit as u32 != 0;
            if seen {
                p[24] |= bit;
            }
            if x < here {
                p[25] |= bit;
            }
            if x == here {
                p[26] |= bit;
            }
            let lit = match i {
                2 => self
                    .roots
                    .leat
                    .as_ref()
                    .is_some_and(|l| l.water.aqueduct_restored),
                5 => self.tile(atlas.beacon.0 - 1, atlas.beacon.1 - 1 - offset) == TILE_LUMEN,
                6 => matches!(
                    self.tile(atlas.bell.0 - 1, atlas.bell.1 - 1 - offset),
                    TILE_MOSS | TILE_EARTH | TILE_STONE
                ),
                _ if REFUGES.contains(&i) => {
                    let hand = self.lamp_shoulder(x, floor);
                    if hand != 0 {
                        p[23] |= bit;
                    }
                    if hand > 0 {
                        p[22] |= bit;
                    }
                    seen && self.lamp_installed(x, floor, hand)
                }
                _ => false,
            };
            if lit {
                p[2] |= bit;
            }
        }
        p
    }

    // No passive healing during trials, no offline progress, no respawn.
    // Re-evaluate the paid world tile at the instant of each pulse.
    pub(super) fn refuge_pulse(&mut self) {
        if self.clock_ticks % 120 != 0
            || !(1..60).contains(&self.roots.hearth.hp)
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || !self.is_grounded()
        {
            return;
        }
        let Some((atlas, offset)) = self.atlas() else {
            return;
        };
        let col = self.x.floor() as i32;
        let foot = (self.y + 0.72).round() as i32;
        for i in REFUGES {
            let (x, height) = atlas.places[i];
            if self.roots.discoveries & (1 << i) != 0
                && col.abs_diff(x) <= 2
                && foot == height - offset
                && self.lamp_installed(x, foot, self.lamp_shoulder(x, foot))
            {
                self.roots.hearth.hp += 1;
                break;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use crate::genesis::Size;
    use crate::vesper_world::{VesperWorld, PLACE_READY, TILE_LUMEN};
    use crate::worldforge::watershed::UNIFIED;
    use crate::worldforge::WorldKey;

    #[test]
    fn lamps_require_payment_arrival_and_presence_and_are_reversible() {
        for seed in [142, 12, -905, 8] {
            let key = WorldKey {
                seed,
                size: Size::Tiny,
                id: [73; 16],
            };
            let mut w = VesperWorld::begin_continental_versioned(key, UNIFIED, 1).unwrap();
            let atlas = w.atlas().unwrap();
            let sites = atlas.0.places.map(|(x, y)| (x, y - atlas.1));
            for i in super::REFUGES {
                let (x, y) = sites[i];
                let bit = 1 << i;
                // Independent socket fixture. The separate Hike suite travels here on foot.
                w.x = f64::from(x) + 0.5;
                w.y = f64::from(y) - 0.72;
                w.roots.active = true;
                let start = w.roots_frame(119);
                assert_ne!(start[23] & bit, 0);
                let post = x + if start[22] & bit != 0 { 2 } else { -2 };
                let (tx, ty) = (post, y - 4);
                let event = 100 * i as u64 + 1;
                w.inventory[TILE_LUMEN as usize] = 1;
                assert_eq!(w.place(1, event, tx, ty, TILE_LUMEN), PLACE_READY);
                assert_eq!(w.inventory[TILE_LUMEN as usize], 0);
                assert_eq!(w.roots_frame(119)[2] & bit, 0);
                w.discover_sites();
                assert_ne!(w.roots_frame(119)[2] & bit, 0);
                w.roots.hearth.hp = 58;
                w.clock_ticks = 120;
                w.refuge_pulse();
                assert_eq!(w.roots.hearth.hp, 59);
                let mut again = VesperWorld::decode_save(&w.encode_save(), 2).unwrap();
                assert_eq!(again.roots_frame(119), w.roots_frame(119));
                again.clock_ticks = 240;
                again.refuge_pulse();
                assert_eq!(again.roots.hearth.hp, 60);
                again.clock_ticks = 360;
                again.refuge_pulse();
                assert_eq!(again.roots.hearth.hp, 60);
                again.roots.hearth.hp = 0;
                again.refuge_pulse();
                assert_eq!(again.roots.hearth.hp, 0);
                assert!(w.mine(1, event + 1, tx, ty));
                assert_eq!(w.roots_frame(119)[2] & bit, 0);
                assert_eq!(w.inventory[TILE_LUMEN as usize], 1);
                w.clock_ticks = 240;
                w.refuge_pulse();
                assert_eq!(w.roots.hearth.hp, 59);
                assert_eq!(
                    VesperWorld::decode_save(&w.encode_save(), 3)
                        .unwrap()
                        .roots_frame(119),
                    w.roots_frame(119)
                );
            }
        }
    }
}
