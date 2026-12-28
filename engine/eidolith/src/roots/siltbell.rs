// SPDX-License-Identifier: Apache-2.0
//! SIL1. A pair of flints washed out of a clay bank into a stone pan.
//! The original catchment records the breach. Refilling the holes never
//! resets it, and the paid stone can be recovered with the ordinary pick.
use super::VesperWorld;
use crate::{
    fluid::LIQUID_MAX,
    genesis::Matter,
    vesper_world::{MAX_EDITS, TILE_AIR, TILE_EARTH, TILE_STONE},
    worldforge::watershed::COSMO_RIVER,
};

const SIL: i32 = 0x5349_4c31;

impl VesperWorld {
    // Only a completed primary cut can pay. Reject ordinary digging cheaply
    // before looking up the same guide and priorities as the player sees.
    pub(crate) fn siltbell_ready(&self, x: i32, y: i32) -> bool {
        let dx = (self.x.floor() as i32) - x;
        if !matches!(dx.abs(), 2 | 3)
            || y != self.y.floor() as i32 + 1
            || self.edits.get(&(x + dx.signum(), y + 1)) != Some(&TILE_STONE)
            || self.pool_depth(x, y).is_some()
        {
            return false;
        }
        let p = self.chandelier_frame();
        p[..4] == [SIL, x, y, 3] && p[11] == 0
    }

    // The single wet fishing stance is over a stable natural footing
    // immediately beside a paid pan. Both submerged cells must be full.
    pub(crate) fn glassfin_cup(&self, foot:i32, y:i32) -> Option<i32> {
        // Use the same quarter-cell waterline as the float. Ripples
        // below it cannot cancel a paid opportunity.
        if !self.roots.active || y < self.surface(foot) + 7
            || self.edits.contains_key(&(foot, y))
            || self.pool_depth(foot, y - 2).unwrap_or(0) >= 250 {
            return None;
        }
        for side in [-1, 1] {
            let x = foot - 2 * side;
            if !self.catchment_origin(x, y) || !self.generated_water(x, y - 1)
                || self.pool_depth(x, y) != Some(LIQUID_MAX)
                || self.pool_depth(x + side, y) != Some(LIQUID_MAX)
                || self.pool_depth(x + side, y - 2).unwrap_or(0) >= 250 {
                continue;
            }
            if self.wash_page(x, y, 2 * side).is_some_and(|p| p[3]==5) {
                return Some(x + side);
            }
        }
        None
    }

    // Two possible stances on each side of the first ledge. Never search
    // through another floor, or disclose a ready cut to an airborne player.
    pub(super) fn siltbell(&self, (foot, row): (i32, i32)) -> [i32; 28] {
        let y = row + 1;
        if self.terrain_version() < COSMO_RIVER
            || y < self.surface(foot) + 7
            || !self.is_grounded()
            || self.edits.contains_key(&(foot, y))
            || !matches!(self.tile(foot, y), TILE_EARTH | TILE_STONE)
        {
            return [0; 28];
        }
        for dx in [-2_i32, 2, -3, 3] {
            let x = foot - dx;
            if !self.generated_water(x, row) {
                continue;
            }
            if let Some(p) = self.wash_page(x, y, dx) {
                return p;
            }
        }
        [0; 28]
    }

    fn wash_page(&self, x: i32, y: i32, dx: i32) -> Option<[i32; 28]> {
        let side = dx.signum();
        let cup = x + side;
        let released = self.catchment_origin(x, y);
        if !released && !self.can_open_catchment(x, y)
            || !self.generated_water(x, y - 2)
            || self.natural(x, y) != TILE_EARTH
            || self.natural(cup, y) != TILE_EARTH
            || self.natural(cup, y + 1) != TILE_EARTH
            || self.tile(x, y + 1) == TILE_AIR
            || self.tile(x, y) != if released { TILE_AIR } else { TILE_EARTH }
        {
            return None;
        }
        // Natural headroom above the cup and footing. After release the
        // waterline moves, so check original air and any live obstructions.
        for i in 0..=dx.abs() {
            let col = x + i * side;
            if i >= 2 && (self.edits.contains_key(&(col, y)) || !self.load_bearing(col, y)) {
                return None;
            }
            for rise in 1..=if i == 0 { 2 } else { 3 } {
                let row = y - rise;
                if self.edits.contains_key(&(col, row))
                    || self.has_platform(col, row)
                    || self.panel(col, row)
                    || i > 0
                        && !self
                            .continental_cell(col, row)
                            .is_some_and(|c| c.matter == Matter::Air)
                {
                    return None;
                }
            }
        }
        let seal_level = self.pool_depth(x, y).unwrap_or(0);
        let cup_level = self.pool_depth(cup, y).unwrap_or(0);
        let (stage, tx, ty) = match (released, self.tile(cup, y), self.tile(cup, y + 1)) {
            (false, TILE_EARTH, TILE_EARTH) => (0, cup, y),
            (false, TILE_AIR, TILE_EARTH) => (1, cup, y + 1),
            (false, TILE_AIR, TILE_AIR) => (2, cup, y + 1),
            (false, TILE_AIR, TILE_STONE) => (3, x, y),
            (true, TILE_AIR, TILE_STONE) => (4 + i32::from(cup_level == LIQUID_MAX), 0, 0),
            _ => return None,
        };
        if !released
            && (self.flint > MAX_EDITS as i32 - 2
                || !self.reachable(tx, ty)
                || self.wildlife_occupies(cup, y)
                || self.wildlife_occupies(x, y - 1)
                || self.edits.len() + [3, 2, 1, 1][stage as usize] > MAX_EDITS
                || stage != 2 && !self.mineable_material(tx, ty))
        {
            return None;
        }
        let mut p = [0; 28];
        p[..11].copy_from_slice(&[
            SIL,
            x,
            y,
            stage,
            side,
            tx,
            ty,
            self.clock_ticks.rem_euclid(240) as i32,
            i32::from(seal_level),
            i32::from(cup_level),
            self.flint,
        ]);
        // A loose bed can be screened by the lip of the bank. Keep its
        // marker in view while the player takes a short step to the edge.
        p[11] =
            i32::from(!released && stage != 2 && self.roots.active && !self.drift_clear(tx, ty));
        Some(p)
    }
}

#[cfg(test)]
mod tests;
