// SPDX-License-Identifier: Apache-2.0
//! A two-cell vent carved into an iron face. Leave the rear cap and both
//! feet in the rock. The exposed lower socket takes a recoverable Lumen.
use super::VesperWorld;
use crate::materials::CanonicalMaterial::IronOre;

const CMB1: i32 = 0x434d_4231;

impl VesperWorld {
    // The workshop is a reading of the same cave as CHN1. No saved state,
    // new entity or separate station search on the crafting path.
    pub(crate) fn cindercomb_ready(&self) -> bool {
        if self.tool_tier < 2 || self.lamp_count == 0 || !self.roots.kit.field_bench() {
            return false;
        }
        let p = self.chandelier_frame();
        p[10] == CMB1 && p[14] == 4
    }

    pub(super) fn cindercomb_frame(&self, p: &mut [i32; 28]) {
        if self.tool_tier < 2
            || !self.is_grounded()
            || self.wild.action.anchor.is_some()
            || self.wild.action.riding
            || self.wading_at_feet()
        {
            return;
        }
        let x = self.x.floor() as i32;
        let y = (self.y + 0.72).round() as i32 - 1;
        let unlined = |col, row| !self.panel(col, row) && !self.has_platform(col, row);
        let open = |col, row| self.open_dry((col, row)) && unlined(col, row);
        // Only inspect a face after the two visible mouth cuts. The player
        // can read it from two strides back, but works from the apron.
        for distance in 2..=4 {
            for side in [-1, 1] {
                let rear = x + distance * side;
                let front = rear - side;
                if !self.spent_iron_socket(front, y)
                    || !self.spent_iron_socket(front, y - 1)
                    || !self.load_bearing(rear - 2 * side, y + 1)
                    || !(0..distance).all(|i| open(x + i * side, y) && open(x + i * side, y - 1))
                    || !unlined(rear, y)
                    || self.mineral_at(rear, y - 1) != IronOre
                    || self.mineral_at(front, y + 1) != IronOre
                    || self.mineral_at(rear, y + 1) != IronOre
                {
                    continue;
                }
                let stage = if self.mineral_at(rear, y) == IronOre {
                    1
                } else if !self.spent_iron_socket(rear, y) {
                    continue;
                } else if self.open_dry((rear, y)) {
                    2
                } else if self.is_placed_lumen(rear, y) && !self.flowing(rear, y) {
                    3 + i32::from(distance == 2 && self.roots.kit.field_bench())
                } else {
                    continue;
                };
                // A lit east pocket must win over an unfinished west
                // pocket when both share the same working apron.
                if stage > p[14] {
                    p[10..15].copy_from_slice(&[CMB1, rear, y, side, stage]);
                }
            }
            if p[10] == CMB1 {
                return;
            }
        }
    }
}
