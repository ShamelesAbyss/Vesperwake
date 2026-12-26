// SPDX-License-Identifier: Apache-2.0
//! Timber spans. A lip is a downward contact plane, never a solid tile.
//! Only Camp can buy or reclaim boards. Solids and mine receipts retain
//! their ordinary rules when a player builds over a platform.
use super::*;

impl VesperWorld {
    /// Four swept substeps per tick, each shorter than one tile. Probe the
    /// same horizontal footprint as blocked(), including negative columns.
    pub(crate) fn deck_crossing(&self, step: f64) -> Option<i32> {
        let d = &self.roots.drift;
        if step <= 0.0 || d.marks.is_empty() {
            return None;
        }
        let feet = self.y + 0.72;
        let row = (feet - 1e-8).ceil() as i32;
        if feet + step < f64::from(row) || self.wild.action.drop_row == Some(row) {
            return None;
        }
        let left = (self.x - 0.28).floor() as i32;
        let right = (self.x + BODY_RIGHT_EDGE).floor() as i32;
        (left..=right)
            .any(|x| d.flags((x, row)) & DECK != 0 && self.tile(x, row) == TILE_AIR)
            .then_some(row)
    }

    pub(super) fn span_offer(&self, x: i32, floor: i32) -> Option<i32> {
        let row = floor - 2;
        let d = &self.roots.drift;
        let span = x - 1..=x + 1;
        if !span
            .clone()
            .all(|i| self.reachable(i, row) && self.tile(i, row) == TILE_AIR)
        {
            return None;
        }
        if self.roots.timber <= 996 && span.clone().all(|i| d.flags((i, row)) & DECK != 0) {
            return Some(266);
        }
        if self.roots.timber < 3 || d.marks.len() > CAP - 3 {
            return None;
        }
        // Reserve the whole beam and standing headroom. A crossed support
        // or interior wall should never hide the new lip.
        span.clone()
            .all(|i| d.flags((i, row)) == 0 && (row - 2..=row).all(|j| self.open_dry((i, j))))
            .then_some(265)
    }

    pub(super) fn span_use(&mut self, x: i32, floor: i32, v: i32) -> bool {
        if self.span_offer(x, floor) != Some(v) {
            return false;
        }
        let d = &mut self.roots.drift;
        for i in x - 1..=x + 1 {
            let q = (i, floor - 2);
            d.set(q, d.flags(q) ^ DECK);
        }
        self.roots.timber += if v == 265 { -3 } else { 3 };
        true
    }
}
