// SPDX-License-Identifier: Apache-2.0
//! Sporelight. Brackets live only on deep, generated trees. The first
//! deliberate cut enters the ordinary GRV1 journal and exhausts the host.
use super::{Root, Stem, VesperWorld, ANCIENT, FALLING, MATURE, SAPLING, TILE_AIR};
use crate::worldforge::watershed::COSMO_RIVER;

mod velvetdeep;

// RRT1 resident strips only. Low 16 bits are still the original tree ID.
// Zone, stage and sockets are covered by the existing pose/terrain key.
pub(super) const LIT: i32 = 1 << 18;
const SPENT: i32 = 1 << 19;
const LEFT: i32 = 1 << 20;
const BLOCKED: i32 = 1 << 21;
const LACEWING: i32 = 1 << 22;

impl VesperWorld {
    // Caller has resolved the actual stem. A wild silhouette already
    // passed natural_stem. Recheck the ledge for journaled stems so a
    // player grove in a cut room cannot acquire a host by growing tall.
    pub(super) fn sporelight(&self, p @ (x, y): Root, t: Stem) -> i32 {
        if !matches!(t.stage, MATURE | ANCIENT | SAPLING | FALLING)
            || self.terrain_version() < COSMO_RIVER
            || y <= self.surface(x) + 8
        {
            return 0;
        }
        let Some(plan) = self.world_plan() else {
            return 0;
        };
        let zone = (plan.underground_zone_at(x, y + plan.y_offset) as i32) << 16;
        if zone == 0 {
            return 0;
        }
        if self.roots.grove.stems.contains_key(&p) {
            return match self.natural_stem(x, y) {
                Some((at, tree)) if at == p && tree.species == t.species => zone | SPENT,
                _ => 0,
            };
        }
        for (col, side) in [(x + 1, 0), (x - 1, LEFT)] {
            if self.is_placed_lumen(col, y - 1) {
                return zone | side | LIT;
            }
        }
        // A moth carries light in from the far side of a second host.
        // Resolve exactly one donor. Never call sporelight recursively.
        for (d, side) in [(1, 0), (-1, LEFT)] {
            if self.lacewing_lane(x, y, d, zone) {
                return zone | side | LIT | LACEWING;
            }
        }
        for (col, side) in [(x + 1, 0), (x - 1, LEFT)] {
            if self.tile(col, y - 1) == TILE_AIR && !self.flowing(col, y - 1) {
                return zone | side;
            }
        }
        zone | BLOCKED
    }

    fn lacewing_lane(&self, x: i32, y: i32, d: i32, zone: i32) -> bool {
        // No nearby lantern means only two edit-map lookups for the pair
        // of directions. No terrain or wildlife search in the dark.
        if !self.is_placed_lumen(x + 4 * d, y - 1) {
            return false;
        }
        let col = x + 3 * d;
        let donor = (col, y);
        if self.roots.grove.stems.contains_key(&donor) || y <= self.surface(col) + 8 {
            return false;
        }
        let Some(plan) = self.world_plan() else {
            return false;
        };
        if (plan.underground_zone_at(col, y + plan.y_offset) as i32) << 16 != zone {
            return false;
        }
        let Some((root, tree)) = self.stem_at(col) else {
            return false;
        };
        root == donor
            && matches!(tree.stage, MATURE | ANCIENT)
            && tree.hp == tree.limit()
            && (0..=3).all(|i| {
                let c = x + i * d;
                (y - 2..y).all(|row| self.open_dry((c, row)))
            })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{genesis::Size, worldforge::WorldKey};

    fn world() -> VesperWorld {
        let key = WorldKey {
            seed: 142,
            size: Size::Tiny,
            id: [35; 16],
        };
        VesperWorld::begin_forged(key, 1, Default::default()).unwrap()
    }

    #[test]
    fn geology_only_marks_resident_strips_at_actual_native_ledges() {
        let mut w = world();
        // Packet survey only. The ordinary lamp, prune, wait, axe and
        // reload journey lives beside the Whalefall approach.
        for (x, y, stage, kind, hp, lean, tag, zone) in [
            (-162, 74, 3, 18, 6, 1, 19631, 3),
            (-155, 72, 2, 18, 4, 1, 12843, 3),
            (-132, 66, 2, 18, 4, -1, 18520, 2),
            (-19, 44, 2, 15, 3, -1, 56620, 1),
            (13, 47, 3, 15, 5, 1, 10055, 1),
        ] {
            w.x = f64::from(x) + 0.5;
            w.y = f64::from(y) - 0.72;
            let bytes = w.encode_save();
            let mut stem = [x, y, stage, kind, hp, lean, tag];
            assert_eq!(&w.roots_frame(40)[..7], &stem);
            let i = (x - w.roots_frame(96)[0]) as usize * 7;
            stem[6] |= zone << 16;
            assert_eq!(&w.roots_frame(160)[i..i + 7], &stem);
            assert_eq!(bytes, w.encode_save());
        }
    }

    #[test]
    fn neither_topsoil_nor_a_buried_planting_is_a_bracket_host() {
        let mut w = world();
        let (p, t) = (-90..90)
            .find_map(|x| w.proposed_stem(x, w.surface(x)))
            .unwrap();
        assert_eq!(w.sporelight(p, t), 0);
        // Fixture for an existing player's grown bellcap, one column
        // from its natural counterpart in the very same geological zone.
        let p = (-20, 44);
        let t = Stem::mature(15, false, 1);
        assert!(w.natural_stem(p.0, p.1).is_none());
        assert!(w.bare(p, t.height()));
        w.roots.grove.stems.insert(p, t);
        assert_eq!(w.stem_near(p.0, p.1), Some((p, t)));
        assert_eq!(w.sporelight(p, t), 0);
    }
}
