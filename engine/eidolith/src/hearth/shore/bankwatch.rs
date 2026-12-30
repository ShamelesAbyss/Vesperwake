// SPDX-License-Identifier: Apache-2.0
//! Sedge lives on a real bank close to a furnished home. The boards, path
//! and water are persistent. The one line, like every cast, is not.
use super::*;

const BAN1: i32 = 0x4241_4e31;

impl VesperWorld {
    // Walk at most five columns beyond either doorway. Prefer the nearest
    // bank, west first on a tie. A gap, flooded floor or wall ends that side.
    // The float must be in the very next column, with an unobstructed line.
    fn sedge_bank(&self, (x, y): Point) -> Option<(Point, Point)> {
        let mut path = [true; 2];
        for distance in 2..=6 {
            for (side, open) in [-1, 1].into_iter().zip(&mut path) {
                if !*open {
                    continue;
                }
                let u = x + side * distance;
                *open = self.load_bearing(u, y)
                    && self.hearth_stand(u, y)
                    && !self.wet((u, y - 1))
                    && !self.wet((u, y - 2));
                if !*open {
                    continue;
                }
                let shore = u + side;
                if ![y, y + 1, y - 1]
                    .into_iter()
                    .any(|v| self.open_water(shore, v))
                {
                    continue;
                }
                let center = (f64::from(u) + 0.5, f64::from(y) - 0.721);
                let Some(float) = self.bank_float((u, y), center) else {
                    continue;
                };
                if float.0 == shore
                    && !self.wet((shore, float.1 - 1))
                    && self.sea_catch(float).is_none()
                {
                    return Some(((u, y), float));
                }
            }
        }
        None
    }

    // HOM1 has already checked the cabin and its loft count. Keep the
    // projection available during a visit, even with the Market closed.
    pub(crate) fn bankwatch_profile(&self, home: Point, out: &mut [i32; 28]) {
        if out[4] == 0
            || self.terrain_version() < COSMO_RIVER
            || home.0.abs_diff(self.x.floor() as i32) > 32
            || home.1.abs_diff((self.y + 0.72).round() as i32) > 12
        {
            return;
        }
        let Some((bank, float)) = self.sedge_bank(home) else {
            return;
        };
        out[18] = BAN1;
        out[19] = bank.0 - home.0;
        if let Some(line) = self.roots.hearth.line {
            if line.minder == Some(home.0)
                && (line.bank, line.float) == (bank, float)
                && self.clock_ticks < line.end
                && self.roots.hearth.hp > 0
                && self.wild.hunt.is_none()
            {
                out[20] = 1 + i32::from(self.clock_ticks >= line.bite);
            }
        }
    }

    // Only a cast within walking distance of a stocked home needs the survey.
    pub(super) fn sedge_at(&self, bank: Point, float: Point) -> Option<i32> {
        let (x, y) = self.roots.hearth.home?;
        if bank.1 != y
            || !(2..=6).contains(&x.abs_diff(bank.0))
            || (x, y) == self.original_bank()
            || !self.stocked_loft((x, y))
            || !self.cabin_ready(x, y)
            || y.abs_diff(self.surface(x)) > 3
            || !(1..=8).contains(&self.field_region(x, y, self.deep_cell_meta(x, y).biome))
            || self.sedge_bank((x, y)) != Some((bank, float))
        {
            return None;
        }
        Some(x)
    }

    pub(super) fn minding_line(&self, line: Line) -> bool {
        let Some(home) = line.minder else {
            return false;
        };
        let (bank, y) = line.bank;
        let col = self.x.floor() as i32;
        self.roots.hearth.hp > 0
            && self.is_grounded()
            && (self.y + 0.72).round() as i32 == y
            && col != bank
            && (bank.min(home - 1)..=bank.max(home + 1)).contains(&col)
            && self.sedge_at(line.bank, line.float) == Some(home)
    }
}

#[cfg(test)]
mod tests;
