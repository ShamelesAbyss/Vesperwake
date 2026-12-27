// SPDX-License-Identifier: Apache-2.0
//! Two shoulder lights leave the central bore and two rows for walking.
//! There is no unlock to serialize. Mining either light ends the benefit.
use super::{VesperWorld, TILE_LUMEN, TILE_STONE};

#[cfg(test)]
mod tests;

impl VesperWorld {
    pub(super) fn twin_lamps(&self, x: i32, floor: i32) -> bool {
        self.is_placed_lumen(x - 2, floor - 3) && self.is_placed_lumen(x + 2, floor - 3)
    }

    // Called only on a refuge pulse, standing between the two paid lights.
    // A repaired stone works too. Some vault floors are naturally luminous.
    // WLD1 reports a visitor's watch and lunge as 8 and 9 respectively.
    pub(super) fn chamber_quiet(&self, x: i32, floor: i32) -> bool {
        if !matches!(self.tile(x, floor), TILE_STONE | TILE_LUMEN)
            || self.road.down()
            || self.roots.watch.fighting.is_some()
            || self.wild.action.guard != 0
            || self.wild.action.dodge.evading()
            || self.wild.local_reading(self.clock_ticks).1 != 0
            || matches!(self.wild_frame()[5], 8 | 9)
        {
            return false;
        }
        // Defeated and distant patrols can still have allocated slots.
        // Use the field's patrol reset distance, not the allocation count.
        let Some(s) = self.leviathan.get() else {
            return true;
        };
        let actors = &s.ecosystem;
        if s.projectiles.active_count() != 0
            || actors.alive.iter().enumerate().any(|(i, &alive)| {
                alive
                    && (self.x - f64::from(actors.x[i])).abs() < 36.
                    && (self.y - f64::from(actors.y[i])).abs() < 36.
            })
        {
            return false;
        }
        // LEV1's header exposes live counter and swing recovery. Read it
        // only after excluding shots, so no projectile snapshots are needed.
        let mut header = [0; 8];
        self.read_leviathan_frame(&mut header) == 8 && header[5] & 0x00ff_ff00 == 0
    }
}
