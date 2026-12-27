// SPDX-License-Identifier: Apache-2.0
//! Timber spans. A lip is a downward contact plane, never a solid tile.
//! Camp and the free builder share paid boards. Solids and mine receipts retain
//! their ordinary rules when a player builds over a platform.
use super::*;

impl VesperWorld {
    /// RRT1 pages 117/118 project each half of the 64-column field from
    /// the same marks as the contact probe. Kotlin clips against the current
    /// raster and hides planks covered by solids. No geological sampling.
    pub(crate) fn platform_view(&self, page: i32) -> [i32; 28] {
        let mut out = [0; 28];
        let marks = &self.roots.drift.marks;
        if marks.is_empty() || !matches!(page, 117 | 118) {
            return out;
        }
        let x = self.x.floor() as i32;
        let y = self.y.floor() as i32;
        let left = x.saturating_add(if page == 117 { -32 } else { 0 });
        let top = y.saturating_sub(12);
        let end = left.saturating_add(31);
        for (&(i, j), &bits) in marks.range((left, i32::MIN)..=(end, i32::MAX)) {
            if bits & DECK == 0 {
                continue;
            }
            let row = j.wrapping_sub(top);
            if (0..28).contains(&row) {
                out[row as usize] |= 1i32 << (i - left);
            }
        }
        out
    }

    /// A physical platform, independently of solid tiles that may cover it.
    pub(crate) fn has_platform(&self, x: i32, y: i32) -> bool {
        self.roots.drift.flags((x, y)) & DECK != 0
    }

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

    // DECK is a contact plane, so a board across the original fishing
    // cut can leave the water underneath intact. The two rows above the
    // deck still need dry air. Other water and player-dug pools are unchanged.
    pub(super) fn board_space(&self, x: i32, row: i32) -> bool {
        self.open_dry((x, row - 2))
            && self.open_dry((x, row - 1))
            && self.tile(x, row) == TILE_AIR
            && (!self.wet((x, row))
                || self.fen_waterline(x, row)
                    && self.continental_cell(x, row).is_some_and(|c| c.matter == Matter::Water))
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
            .all(|i| d.flags((i, row)) == 0 && self.board_space(i, row))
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
