// SPDX-License-Identifier: Apache-2.0
//! The Atlas owns geography and WAY1 owns discovery. HZN1 supplies only
//! local architectural poses. Slot numbers are stable within the world id.
use super::VesperWorld;
use crate::vesper_world::{TILE_EARTH, TILE_LUMEN, TILE_MOSS, TILE_STONE};

mod nightjar;
mod pithead;
mod twin_lamps;
mod winding;

const PRISM_POSTS: i32 = (1 << 3) | (1 << 8);
const PRISM_LINK: i32 = 1 << 9;
const PRISM_GUARD: i32 = 1 << 10;

const REFUGES: [usize; 4] = [0, 3, 4, 8];

impl VesperWorld {
    // Keep the live HZN1 skyline and remembered WAY1 entry in the same
    // three-bit lane. The Atlas address survives excavation and repair.
    pub(super) fn landmark_variant_bits(&self, slot: usize, x: i32) -> i32 {
        let key = self.seed as u64 ^ (x as u64).rotate_left(31) ^ slot as u64;
        let mixed = (key ^ key.rotate_right(29)).wrapping_mul(0x9e3779b97f4a7c15);
        ((mixed >> 61) as i32) << (3 * slot)
    }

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

    // Only Moonfir's two orchard trees belong to the seed keepers. Atlas
    // also calls the landing and supper trees orchards. Exclude those,
    // planted shelves and sky trees sharing the same horizontal address.
    pub(crate) fn moonfir_lit(&self, (x, y): (i32, i32)) -> bool {
        if self.roots.discoveries & 1 == 0 {
            return false;
        }
        let Some((atlas, offset)) = self.atlas() else {
            return false;
        };
        let (center, height) = atlas.places[0];
        let floor = height - offset;
        x.abs_diff(center) == 3
            && y == self.surface(x)
            && self.lamp_installed(center, floor, self.lamp_shoulder(center, floor))
    }

    // A cast belongs to an exact standing tile. The four-tile discovery
    // radius would also admit neighbouring banks and player-built shelves.
    pub(crate) fn supper_lit(&self, bank: (i32, i32)) -> bool {
        const SUPPER: usize = 3;
        if self.roots.discoveries & (1 << SUPPER) == 0 {
            return false;
        }
        let Some((atlas, offset)) = self.atlas() else {
            return false;
        };
        let (x, surface) = atlas.places[SUPPER];
        bank == (x, surface - offset)
            && self.lamp_installed(x, bank.1, self.lamp_shoulder(x, bank.1))
    }

    // A lit wreck is one physical repair. The skyline, Market quote and
    // copper settlement must agree even if a pier is mined during a cast.
    fn beacon_lit(&self, (x,y): (i32,i32), offset: i32) -> bool {
        let y = y - offset;
        self.tile(x, y) != 0 && self.tile(x - 1, y) != 0
            && self.tile(x - 1, y - 1) == TILE_LUMEN
    }

    pub(crate) fn salvage_lit(&self, bank: (i32, i32)) -> bool {
        const WRECK: usize = 5;
        if self.roots.discoveries & (1 << WRECK) == 0 {
            return false;
        }
        let Some((atlas, offset)) = self.atlas() else {
            return false;
        };
        let (x, surface) = atlas.places[WRECK];
        bank == (x, surface - offset) && self.beacon_lit(atlas.beacon, offset)
    }

    // The Starwell is the actual Auroral Net socket and its original dry
    // standing place. Neither the four-cell discovery halo nor a nearby
    // player-built shelf can lend it to an airborne hero.
    pub(crate) fn starwell_active(&self) -> bool {
        const NET: usize = 4;
        if self.roots.discoveries & (1 << NET) == 0 {
            return false;
        }
        let Some((atlas, offset)) = self.atlas() else {
            return false;
        };
        let (x, height) = atlas.places[NET];
        let floor = height - offset;
        self.x.floor() as i32 == x
            && (self.y + 0.72).round() as i32 == floor
            && self.roots.hearth.hp > 0
            && !self.road.down()
            && self.wild.hunt.is_none()
            && self.bell.view.site.is_none()
            && !self.wild.action.riding
            && self.wild.action.anchor.is_none()
            && self.is_grounded()
            && self.hearth_stand(x, floor)
            && self.lamp_installed(x, floor, self.lamp_shoulder(x, floor))
    }

    // A deck may cross the original fen cut before either lamp is lit.
    // Keep the exception geographical, never based on a rendered socket.
    pub(crate) fn fen_waterline(&self, x: i32, y: i32) -> bool {
        let Some((atlas, offset)) = self.atlas() else {
            return false;
        };
        let (bank, lip) = atlas.places[3];
        let (gate, road) = atlas.places[8];
        gate - bank == 10 && road == lip && y == lip - offset && bank < x && x < gate
    }

    // Pair the two actual lamps across the ten-tile fen cut. Never stamp
    // a new bridge or a timer into the save. A built wall breaks the light.
    fn prismway(&self) -> Option<(i32, i32, i32)> {
        if self.roots.discoveries & PRISM_POSTS as u32 != PRISM_POSTS as u32 {
            return None;
        }
        let (atlas, offset) = self.atlas()?;
        let (west, bank) = atlas.places[3];
        let (east, road) = atlas.places[8];
        if east - west != 10 || bank != road {
            return None;
        }
        let floor = bank - offset;
        let a = self.lamp_shoulder(west, floor);
        let b = self.lamp_shoulder(east, floor);
        if !self.lamp_installed(west, floor, a) || !self.lamp_installed(east, floor, b) {
            return None;
        }
        let clear = (west + a * 2 + 1..east + b * 2).all(|x| self.tile(x, floor - 4) == 0);
        clear.then_some((west, east, floor))
    }

    // Evaluate only for an actual incoming hit, before the normal Hearth
    // damage and death handling. No protection underground or in trials.
    fn standing_in_light(&self, (west, east, floor): (i32, i32, i32)) -> bool {
        (west..=east).contains(&(self.x.floor() as i32))
            && (self.y + 0.72).round() as i32 == floor
            && self.wild.hunt.is_none()
            && self.bell.view.site.is_none()
            && self.is_grounded()
    }

    pub(crate) fn prismway_guard(&self) -> bool {
        self.prismway().is_some_and(|span| self.standing_in_light(span))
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
            p[3] |= self.landmark_variant_bits(i, x);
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
            let intact = |(x, y): (i32, i32)| {
                self.tile(x, y - offset) != 0 && self.tile(x - 1, y - offset) != 0
            };
            let lit = match i {
                // The pose above is the surface cap. Only the discovered
                // chamber below it can own the pair of paid lights.
                1 => seen && self.twin_lamps(x, height - offset),
                2 => self
                    .roots
                    .leat
                    .as_ref()
                    .is_some_and(|l| l.water.aqueduct_restored),
                5 => self.beacon_lit(atlas.beacon, offset),
                6 => {
                    intact(atlas.bell)
                        && matches!(
                            self.tile(atlas.bell.0 - 1, atlas.bell.1 - 1 - offset),
                            TILE_MOSS | TILE_EARTH | TILE_STONE
                        )
                }
                7 => seen && self.pithead_braced(x, height - offset),
                _ if REFUGES.contains(&i) => {
                    // A real, designated and intact cabin flies its household bar.
                    // A lost roof, dismantled wall or moved home must cancel it.
                    let home = self.home();
                    if seen
                        && home.0.abs_diff(x) <= 6
                        && home.1.abs_diff(floor) <= 2
                        && home != self.original_bank()
                        && self.cabin_ready(home.0, home.1)
                    {
                        p[27] |= bit;
                    }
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
        if p[1] & 2 != 0 {
            let x = atlas.places[1].0;
            let floor = atlas.winding_floor() - offset;
            // The second landing can be found before the chapel. Reveal
            // the brackets only to a visitor inside this actual room.
            if x.abs_diff(here) <= 4 && ((self.y + 0.72).round() as i32).abs_diff(floor) <= 3
                && (-16383..=16383).contains(&floor)
            {
                p[27] |= (floor + 16384) << 16;
            }
            if p[24] & 2 != 0 && self.winding_weights(x, floor) {
                p[27] |= 1 << 13;
                if p[2] & 2 != 0 {
                    p[27] |= 1 << 11;
                    if self.winding && self.on_winding_line() {
                        p[27] |= 1 << 12;
                    }
                }
            }
        }
        // The low nine bits stay reserved for designated household bars.
        if p[2] & PRISM_POSTS == PRISM_POSTS {
            if let Some(span) = self.prismway() {
                p[27] |= PRISM_LINK;
                if self.standing_in_light(span) {
                    p[27] |= PRISM_GUARD;
                }
            }
        }
        p
    }

    // No passive healing during trials, no offline progress, no respawn.
    // Re-evaluate the paid world tile at the instant of each pulse.
    pub(super) fn refuge_pulse(&mut self) {
        if self.clock_ticks % 120 != 0
            || !(1..80).contains(&self.roots.hearth.hp)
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
        if self.sheltered_at_watch(col, foot) {
            self.roots.hearth.hp += 1;
            return;
        }
        if self.roots.hearth.hp >= 60 {
            return;
        }
        let (x, height) = atlas.places[1];
        if self.roots.discoveries & 2 != 0
            && col == x
            && foot == height - offset
            && self.twin_lamps(x, foot)
            && self.chamber_quiet(x, foot)
        {
            self.roots.hearth.hp += 1;
            return;
        }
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
mod starwell_tests;
#[cfg(test)]
mod vellum_tests;
#[cfg(test)]
pub(super) mod hike;
#[cfg(test)]
mod mason;

#[cfg(test)]
mod tests {
    use crate::genesis::Size;
    use crate::vesper_world::{VesperWorld, PLACE_READY, TILE_LUMEN};
    use crate::worldforge::watershed::UNIFIED;
    use crate::worldforge::WorldKey;

    #[test]
    fn home_standard_obeys_the_actual_paid_roof_and_panels() {
        let key = WorldKey {
            seed: 142,
            size: Size::Tiny,
            id: [83; 16],
        };
        let mut w = VesperWorld::begin_continental_versioned(key, UNIFIED, 1).unwrap();
        let a = w.atlas().unwrap();
        let (x, y) = a.0.places[0];
        let y = y - a.1;
        w.roots.active = true;
        w.roots.timber = 6;
        w.inventory[2] = 3;
        w.x = f64::from(x) + 0.5;
        w.y = f64::from(y) - 0.72;
        w.discover_sites();
        assert_eq!(w.roots_frame(119)[27], 0);
        let c = w.roots_frame(6);
        assert!(c[3..7].contains(&215), "{c:?}");
        assert!(w.roots_use(1, c[1] as u32, 215));
        assert_eq!(w.roots_frame(119)[27], 0);
        assert!(w.roots_use(1, w.roots_frame(6)[1] as u32, 218));
        assert_eq!(w.roots_frame(119)[27], 1);
        let mut back = VesperWorld::decode_save(&w.encode_save(), 2).unwrap();
        assert_eq!(back.roots_frame(119)[27], 1);
        assert!(back.roots_use(2, back.roots_frame(6)[1] as u32, 217));
        assert_eq!(back.roots_frame(119)[27], 0);
        assert_eq!(back.roots_frame(120), [0; 28]);
        assert_eq!(back.roots_frame(119)[24] & 1, 1);
    }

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

#[cfg(test)]
mod highbough_tests;

#[cfg(test)]
mod prismway_tests;
