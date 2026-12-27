// SPDX-License-Identifier: Apache-2.0
//! First Light Below. The existing footing, panel journal and solid edits
//! own the mechanism. Discovery is durable, running gear can be dismantled.
use super::VesperWorld;
use crate::materials::CanonicalMaterial;

impl VesperWorld {
    pub(super) fn pithead_braced(&self, x: i32, floor: i32) -> bool {
        self.pithead_post(x - 2, floor) && self.pithead_post(x + 2, floor)
    }

    // Called by the held pick after reach, capacity, tool and cadence checks.
    // Use the reservation's actual wall deposits. Even ore in an adjoining
    // cave doesn't qualify. No changes to yield, strikes elsewhere or jumps.
    pub(crate) fn pithead_assists(&self, x: i32, y: i32, mat: CanonicalMaterial) -> bool {
        if !matches!(
            mat,
            CanonicalMaterial::CopperOre | CanonicalMaterial::IronOre
        ) || self.roots.discoveries & (1 << 7) == 0
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
        {
            return false;
        }
        let Some((atlas, offset)) = self.atlas() else {
            return false;
        };
        let (center, depth) = atlas.places[7];
        let floor = depth - offset;
        atlas.ore(x, y + offset) == Some(mat)
            && (self.x.floor() as i32).abs_diff(center) <= 3
            && (self.y + 0.72).round() as i32 == floor
            && self.is_grounded()
            && self.pithead_braced(center, floor)
    }
}

#[cfg(test)]
mod tests;
