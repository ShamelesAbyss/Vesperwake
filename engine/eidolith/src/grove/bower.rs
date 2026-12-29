// SPDX-License-Identifier: Apache-2.0
//! Ivy recognises a grown planting or a recovered grove, wherever the
//! player builds. Wild trees enter GRV1 only after their first cut.
use super::{Root, VesperWorld, ANCIENT, MATURE};

impl VesperWorld {
    // Two healthy trunks make a place to retreat. A trunk on the same
    // column as the hero cannot serve both sides. Scan just the two
    // five-column strips and stop at the first living stem on each side.
    pub(crate) fn hedgerow(&self, (x, y): Root) -> bool {
        let stems = &self.roots.grove.stems;
        if stems.len() < 2 {
            return false;
        }
        [(x - 5, x - 1), (x + 1, x + 5)].into_iter().all(|(lo, hi)| {
            stems.range((lo, y - 2)..=(hi, y + 2)).any(|(&root, &tree)| {
                root.1.abs_diff(y) <= 2
                    && matches!(tree.stage, MATURE | ANCIENT)
                    && tree.hp == tree.limit()
                    && self.bare(root, tree.height())
            })
        })
    }

    pub(crate) fn living_canopy(&self, (x, y): Root) -> i32 {
        // Only inspect nearby journal columns. Break horizontal ties by
        // the closest floor level, then west, independent of planting order.
        self.roots
            .grove
            .stems
            .range((x - 12, y - 3)..=(x + 12, y + 3))
            .filter_map(|(&root, &tree)| {
                let dx = root.0 - x;
                let dy = root.1.abs_diff(y);
                (dx != 0
                    && dy <= 3
                    && matches!(tree.stage, MATURE | ANCIENT)
                    && tree.hp == tree.limit()
                    && self.bare(root, tree.height()))
                .then_some((dx.abs(), dy, dx))
            })
            .min()
            .map_or(0, |(_, _, dx)| dx)
    }
}

#[cfg(test)]
impl VesperWorld {
    // A mature journal entry on real, dry bank terrain. Shore tests
    // freeze tree age while exercising the live cast and Market clocks.
    pub(crate) fn shade_test_bank(&mut self, bank: Root) -> Root {
        let tree = super::Stem::mature(13, false, 1);
        for d in [3, -3, 4, -4, 5, -5, 6, -6] {
            for dy in [0, 1, -1, 2, -2, 3, -3] {
                let root = (bank.0 + d, bank.1 + dy);
                if self.bare(root, tree.height()) && !self.ruin_reserved(root) {
                    self.roots.grove.stems.insert(root, tree);
                    return root;
                }
            }
        }
        panic!("no nearby dry bank at {bank:?}")
    }

    pub(crate) fn hedge_test_pair(&mut self, (x, y): Root) {
        for dx in [-3, 3] {
            let root = (x + dx, y);
            let tree = super::Stem::mature(13, false, 1);
            assert!(self.bare(root, tree.height()));
            self.roots.grove.stems.insert(root, tree);
        }
    }

    pub(crate) fn nick_test_tree(&mut self, root: Root) {
        self.roots.grove.stems.get_mut(&root).unwrap().hp -= 1;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{
        genesis::Size,
        grove::{Stem, SAPLING, STUMP},
        vesper_world::{TILE_AIR, TILE_LUMEN, TILE_MOSS},
        worldforge::WorldKey,
    };

    fn site() -> VesperWorld {
        VesperWorld::begin_forged(
            WorldKey {
                seed: 541,
                id: [28; 16],
                size: Size::Tiny,
            },
            1,
            Default::default(),
        )
        .unwrap()
    }

    #[test]
    fn wild_tree_counts_only_after_the_stump_has_grown_back() {
        let mut w = site();
        let stall = (67, -18);
        let (root, mut tree) = w.natural_stem(65, -18).unwrap();
        assert_eq!(root, (65, -18));
        assert_eq!(w.living_canopy(stall), 0);
        // Advance the existing regrowth deadlines without simulating
        // twenty minutes of unrelated weather and patrols in this test.
        tree.stage = STUMP;
        tree.hp = 0;
        tree.yield_left = 0;
        tree.due = 72_000;
        w.roots.grove.stems.insert(root, tree);
        assert_eq!(w.living_canopy(stall), 0);
        w.clock_ticks = tree.due;
        w.grow_stem(root, tree);
        let shoot = w.roots.grove.stems[&root];
        assert_eq!(shoot.stage, SAPLING);
        assert_eq!(w.living_canopy(stall), 0);
        w.clock_ticks = shoot.due;
        w.grow_stem(root, shoot);
        assert_eq!(w.living_canopy(stall), -2);
    }

    #[test]
    fn hedgerow_needs_two_different_sides_and_reads_live_tree_condition() {
        let mut w = site();
        let (x, y) = (67, -50);
        for dx in [-6, -5, -3, 0, 5, 6] {
            assert!(w.change_tile(x + dx, y, TILE_MOSS));
            w.roots.grove.stems.insert((x + dx, y), Stem::mature(13, dx == 5, 1));
        }
        assert!(w.hedgerow((x, y)));
        assert!(w.hedgerow((x, y + 2)));
        assert!(!w.hedgerow((x, y + 3)));
        assert!(!w.hedgerow((x + 6, y)));
        assert!(w.change_tile(x + 5, y - 6, TILE_MOSS));
        assert!(!w.hedgerow((x, y)));
        assert!(w.change_tile(x + 5, y - 6, TILE_AIR));
        assert!(w.hedgerow((x, y)));
        w.nick_test_tree((x + 5, y));
        assert!(!w.hedgerow((x, y)));
    }

    #[test]
    fn bounds_ties_ground_and_the_entire_ancient_trunk_matter() {
        let mut w = site();
        let stall = (67, -50);
        let plant = |w: &mut VesperWorld, dx, dy, ancient| {
            let root = (stall.0 + dx, stall.1 + dy);
            assert!(w.change_tile(root.0, root.1, TILE_MOSS));
            w.roots
                .grove
                .stems
                .insert(root, Stem::mature(13, ancient, 1));
        };
        for (dx, dy) in [(0, 0), (-13, 0), (13, 0), (-1, -4), (1, 4)] {
            plant(&mut w, dx, dy, false);
        }
        assert_eq!(w.living_canopy(stall), 0);
        plant(&mut w, 12, -3, false);
        assert_eq!(w.living_canopy(stall), 12);
        plant(&mut w, -12, 3, true);
        assert_eq!(w.living_canopy(stall), -12);
        assert!(w.change_tile(55, -53, TILE_MOSS));
        assert_eq!(w.living_canopy(stall), 12);
        assert!(w.change_tile(79, -53, TILE_AIR));
        assert_eq!(w.living_canopy(stall), 0);
        plant(&mut w, -5, 2, false);
        plant(&mut w, 5, 1, true);
        assert_eq!(w.living_canopy(stall), 5);
        assert!(w.change_tile(72, -49, TILE_LUMEN));
        assert_eq!(w.living_canopy(stall), -5);
    }
}
