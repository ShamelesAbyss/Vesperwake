// SPDX-License-Identifier: Apache-2.0
//! Glasswick seams are contacts between existing, exposed beds. The work
//! consumes the actual wall block and moss, never creates a new deposit ID.
use super::*;
use crate::worldforge::watershed::COSMO_RIVER;

pub(super) const WEST: i32 = 155;
pub(super) const EAST: i32 = 156;

impl VesperWorld {
    // Dig receipt 9 = signed yield (west negative), 10 = reason when
    // unavailable. Read only two exposed faces, never scan into the rock.
    pub(super) fn glasswick(&self, p: &mut [i32; 28], x: i32, floor: i32) -> Option<i32> {
        let y = floor - 1;
        if self.terrain_version() < COSMO_RIVER {
            return None;
        }
        p[10] = 4; // Support the Dig hint only on worlds with glassworking.
        if self.roots.hearth.hp <= 0
            || self.roots.drift.burial > 0
            || floor - self.surface(x) < 4
            || !self.open_dry((x, y))
            || !self.open_dry((x, y - 1))
        {
            return None;
        }
        for (dx, verb) in [(-1, WEST), (1, EAST)] {
            let tx = x + dx;
            let s = self.surface(tx);
            if y - s < 3
                || self.tile(tx, y) != TILE_STONE
                || self.natural(tx, y) != TILE_STONE
                || self.edits.contains_key(&(tx, y))
                || self.virgin_mineral(tx, y) != CanonicalMaterial::Stone
                || !self.reachable(tx, y)
                || !self.drift_clear(tx, y)
                || self.wet((tx, y))
                || self.pinned((tx, y))
                || self
                    .wild
                    .history
                    .as_ref()
                    .and_then(|history| history.deposit(tx, self.absolute(y), false))
                    .is_some()
                || self
                    .world_plan()
                    .is_some_and(|plan| plan.reservation_at(tx, self.absolute(y)).is_some())
            {
                continue;
            }
            // The upper cell must be another face the player can see.
            // Physical bed boundaries determine the find, including on slopes.
            let roof = self.tile(tx, y - 1);
            if !matches!(roof, TILE_EARTH | TILE_STONE)
                || self.edits.contains_key(&(tx, y - 1))
                || self.sand((tx, y - 1))
            {
                continue;
            }
            let bed = self.layer(tx, y, s);
            if bed == self.layer(tx, y - 1, s) || !(11..=13).contains(&bed) {
                continue;
            }
            let lamps = i32::from(bed) - 9;
            p[9] = dx * lamps;
            p[10] = if self.inventory[TILE_MOSS as usize] < 1 {
                1
            } else if self.inventory[TILE_LUMEN as usize] > MAX_EDITS as i32 - lamps
                || !self.mineable_material(tx, y)
            {
                2
            } else if self.edits.len() >= MAX_EDITS {
                3
            } else {
                0
            };
            return (p[10] == 0).then_some(verb);
        }
        None
    }

    // Called with the freshly revalidated receipt. Harvest through the
    // common mining path, then use the one stone it produced as the crucible.
    pub(super) fn fire_glass(&mut self, x: i32, y: i32, amount: i32) -> bool {
        if !self.cut_drift(x + amount.signum(), y - 1) {
            return false;
        }
        self.inventory[TILE_STONE as usize] -= 1;
        self.inventory[TILE_MOSS as usize] -= 1;
        self.inventory[TILE_LUMEN as usize] += amount.abs();
        true
    }
}
