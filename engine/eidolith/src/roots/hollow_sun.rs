// SPDX-License-Identifier: Apache-2.0
//! A floor crystal throws the shadow of an orrery onto a tall cave wall.
//! SUN1 shares the local cave page. The two cells are the entire resource.
//! No coordinates, charges, extra harvest records or clocks are persisted.
use super::VesperWorld;
use crate::vesper_world::{MAX_EDITS, TILE_AIR, TILE_LUMEN, TILE_STONE};

pub(super) const SUN: i32 = 0x5355_4e31;

impl VesperWorld {
    pub(super) fn hollow_sun(&self, eye: (i32, i32)) -> [i32; 28] {
        let floor = eye.1 + 1;
        if self.terrain_version() < 2
            || floor < self.surface(eye.0) + 10
            || self.continental_key().is_none()
        {
            return [0; 28];
        }
        // Keep the lens in view for the duration of a jump. Standing
        // still costs one row. There is no scan across a closed ledge.
        let airborne = !self.is_grounded();
        let depth = if airborne && self.swoop.spent && self.lamp_count > 0 {
            // At most three additional rows for a rebound above a jump.
            8
        } else if airborne || self.is_placed_lumen(eye.0, floor) {
            5
        } else {
            1
        };
        for y in floor..floor + depth {
            let page = self.sun_row(eye, y);
            if page[0] == SUN {
                return page;
            }
            if !self.open_dry((eye.0, y)) && !self.is_placed_lumen(eye.0, y) {
                break;
            }
        }
        [0; 28]
    }

    fn sun_row(&self, eye: (i32, i32), y: i32) -> [i32; 28] {
        let mut page = [0; 28];
        // Stay anchored on the same rock across a short walk. Light on an
        // edited block alone cannot turn a player room into a fossil hall.
        for x in eye.0 - 3..=eye.0 + 3 {
            if self.tile(x, y) != TILE_LUMEN
                || y < self.surface(x) + 14
                || self.edits.contains_key(&(x, y))
                || !self.open_dry((x, y - 1))
                || self.natural(x, y - 1) != TILE_AIR
            {
                continue;
            }
            // A clear ten-cell column, both gallery shoulders and a natural
            // upper span. One shaft drilled into a low cave is insufficient.
            if !(2..=10).all(|rise| self.open_dry((x, y - rise)))
                || ![-1, 1].into_iter().all(|s| {
                    (1..=3).all(|j| {
                        self.open_dry((x + s * j, y - 6))
                            && self.natural(x + s * j, y - 6) == TILE_AIR
                    }) && (2..=4).all(|rise| self.open_dry((x + s, y - rise)))
                })
                || !(eye.0.min(x)..=eye.0.max(x)).all(|u| self.open_dry((u, eye.1)))
            {
                continue;
            }
            page[0] = SUN;
            page[1] = x;
            page[2] = y;
            page[7] = self.clock_ticks.rem_euclid(240) as i32;
            for side in [-1, 1] {
                let bulb = x - 2 * side;
                let seat = x - side;
                let seam = x + side;
                if !self.is_placed_lumen(bulb, y - 1)
                    || self.tile(bulb, y) != TILE_STONE
                    || self.tile(seat, y) != TILE_STONE
                    || !self.open_dry((seat, y - 1))
                {
                    continue;
                }
                page[3] = 1;
                page[4] = side;
                // Never open the floor beneath the player's feet. Do not
                // intercept an ore, a covered deposit or a mine in progress
                // elsewhere. Each half must fit its own normal edit budget.
                if y == eye.1 + 1
                    && eye.0 == seat
                    && (self.x - (f64::from(seat) + 0.5)).abs() <= 0.21
                    && self.is_grounded()
                    && self.reachable(x, y)
                    && self.reachable(seam, y)
                    && self.open_dry((seam, y - 1))
                    && self.tile(seam, y) == TILE_STONE
                    && !self.edits.contains_key(&(seam, y))
                    && self.edits.len() + 2 <= MAX_EDITS
                    && self.mineral_at(seam, y) == crate::materials::CanonicalMaterial::Stone
                    && self.mineable_material(seam, y)
                    && self.mineable_material(x, y)
                    && self.drift_clear(seam, y)
                    && self.drift_clear(x, y)
                {
                    page[3] = 2;
                    page[5] = seam;
                    page[6] = y;
                    break;
                }
            }
            break;
        }
        page
    }

    // An ordinary primary attack owns the launch, ammo and recovery. Only
    // the current manual stroke can ride a lit lens. A lock or repeat uses
    // 258 even if its vector happens to point straight down.
    pub(crate) fn sun_strike(&mut self, dx: i32, dy: i32) -> bool {
        if self.wild.hunt.is_some() || dx.abs() > 20 || !(95..=100).contains(&dy) {
            return false;
        }
        // Capture the draw before the last arrow can empty the quiver.
        let bow = self.roots.kit.bow_draw().is_some_and(|d| !d.windlass);
        if !self.try_hunt_attack(dx, dy) {
            return false;
        }
        let a = &self.wild.action;
        if !bow
            || self.lamp_count == 0
            || self.vy <= 0.
            || self.swoop.spent
            || self.winding
            || self.gliding
            || self.lift_ticks != 0
            || a.riding
            || a.anchor.is_some()
            || a.dodge.evading()
            || a.down_held
            || a.guard != 0
            || self.is_grounded()
        {
            return true;
        }
        // SUN1 already verifies the entire dry column. Keep both the
        // player's footprint and the ray to the lens inside that column.
        let p = self.chandelier_frame();
        let (x, y) = (p[1], p[2]);
        if p[0] == SUN && p[3] == 1 && (self.x - (f64::from(x) + 0.5)).abs() <= 0.22 {
            let hit = self.x + (f64::from(y) - self.y) * f64::from(dx) / f64::from(dy);
            if hit.floor() as i32 == x
                && !(self.y.ceil() as i32..y).any(|row| self.has_platform(x, row))
            {
                // Landing re-arms this latch. Airborne loads already start
                // spent, and the normal swept jump owns all further motion.
                self.swoop.spent = true;
                self.vy = -0.30;
            }
        }
        true
    }

    // Re-evaluate after the last pick stroke, before committing the first
    // edit. A stale view or a refused command can never issue a second cut.
    pub(crate) fn sun_lens(&self, x: i32, y: i32) -> Option<i32> {
        if self.terrain_version() < 2
            || self.lamp_count == 0
            || self.y.floor() as i32 + 1 != y
            || (self.x.floor() as i32 - x).abs() != 2
        {
            return None;
        }
        let p = self.chandelier_frame();
        (p[0] == SUN && p[3] == 2 && (p[5], p[6]) == (x, y)).then_some(p[1])
    }
}
#[cfg(test)]
mod ledges;

#[cfg(test)]
mod tests {
    use super::super::horizon::hike::*;
    use super::*;
    mod rebound;

    fn step_to(w: &mut VesperWorld, x: i32) {
        for _ in 0..600 {
            let dx = x as f64 + 0.5 - w.x;
            let on = w.is_grounded();
            if dx.abs() < 0.02 && on {
                return;
            }
            w.step_tick((dx / 0.11).clamp(-1., 1.), on && dx.abs() > 1.2);
        }
        panic!("approach {x}");
    }
    fn vault() -> VesperWorld {
        let mut w = landing(142);
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        light(w)
    }
    fn light(mut w: VesperWorld) -> VesperWorld {
        step_to(&mut w, 28);
        for y in (-1..=22).filter(|y| !(6..=8).contains(y)) {
            assert_eq!(floor(&w), y);
            pick(&mut w, 28, y);
            for _ in 0..180 {
                w.step_tick(0., false);
                if w.is_grounded() && floor(&w) != y {
                    break;
                }
            }
        }
        assert_eq!(floor(&w), 53);
        assert_eq!(&w.roots_frame(126)[..4], &[SUN, 28, 53, 0]);
        step_to(&mut w, 29);
        w.step_tick(0., false);
        assert_eq!(
            w.place(w.world_session_id, w.clock_ticks as u64, 30, 52, TILE_LUMEN),
            0
        );
        assert_eq!(&w.roots_frame(126)[..7], &[SUN, 28, 53, 2, -1, 27, 53]);
        w
    }
    #[test]
    fn a_sun_below_the_bore_is_two_real_cuts_without_a_second_crystal() {
        let mut w = reopen(&vault());
        let start = w.encode_save();
        let old = w.terrain_epoch;
        assert!(!w.mine(w.world_session_id + 1, 9999, 27, 53));
        assert_eq!(start, w.encode_save());
        pick(&mut w, 27, 53);
        assert_eq!(w.terrain_epoch, old + 2);
        assert!(w.is_grounded());
        assert_eq!(&w.inventory[3..5], &[7, 1]);
        let mut w = reopen(&w);
        assert!(w.is_placed_lumen(30, 52));
        for x in [27, 28] {
            assert_eq!(w.tile(x, 53), TILE_AIR);
            w.step_tick(0., false);
            assert_eq!(
                w.place(w.world_session_id, w.clock_ticks as u64, x, 53, TILE_STONE),
                0
            );
        }
        let mut w = reopen(&w);
        assert_ne!(w.roots_frame(126)[0], SUN);
        for x in [27, 28] {
            pick(&mut w, x, 53);
        }
        assert_eq!(&w.inventory[3..5], &[7, 1]);
    }
    #[test]
    fn sun_stays_on_the_same_geode_through_a_jump_but_the_cut_waits_for_footing() {
        let mut w = vault();
        let mut rose = false;
        for i in 0..160 {
            w.step_tick(0., i == 0);
            let p = w.roots_frame(126);
            assert_eq!(&p[..3], &[SUN, 28, 53], "lost the lens at {} on {i}", w.y);
            if w.is_grounded() {
                assert!(rose);
                assert_eq!(p[3], 2);
                return;
            }
            rose |= w.y < 51.;
            assert_eq!(p[3], 1);
            assert_eq!(w.sun_lens(27, 53), None);
        }
        panic!("never landed");
    }

    #[test]
    fn a_darkened_jammed_or_occupied_lens_is_safe() {
        let mut w = vault();
        w.inventory[4] = MAX_EDITS as i32;
        assert_eq!(w.roots_frame(126)[3], 1);
        assert_eq!(w.sun_lens(27, 53), None);
        w.inventory[4] = 0;
        assert!(w.change_tile(28, 49, TILE_STONE));
        assert_ne!(w.roots_frame(126)[0], SUN);
        assert!(w.change_tile(28, 49, TILE_AIR));
        step_to(&mut w, 28);
        assert_eq!(w.roots_frame(126)[3], 1);
        pick(&mut w, 27, 53);
        assert_eq!(w.tile(28, 53), TILE_LUMEN);
        assert_eq!(w.inventory[4], 0);
        assert!(w.is_grounded());
    }
}
