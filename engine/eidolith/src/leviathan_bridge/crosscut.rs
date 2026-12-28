// SPDX-License-Identifier: Apache-2.0
//! Two deliberate cuts on opposite diagonals. This is local to the same
//! patrol and never adds an attack event, clock or save field.
use super::VesperWorld;

#[derive(Clone, Copy, Default)]
pub(super) struct Pair {
    side: i32,
    slope: i32,
    mark: Option<(u32, u64, i32, i32)>,
    crossed: bool,
}

impl Pair {
    pub(super) fn start(&mut self, dx: i32, dy: i32) {
        let (x, y) = (i64::from(dx).abs(), i64::from(dy).abs());
        self.side = if 2 * y <= x { dx.signum() } else { 0 };
        // A quiet band keeps small thumb tremors from alternating the cut.
        self.slope = if 10 * y >= x { dy.signum() } else { 0 };
        self.crossed = false;
    }

    pub(super) fn contact(&mut self, tick: u64, target: Option<u32>) -> bool {
        let old = self.mark.take();
        let Some(id) = target else { return false };
        if self.side == 0 || self.slope == 0 {
            return false;
        }
        self.crossed = old.is_some_and(|(hunter, start, side, slope)| {
            id == hunter
                && self.side == side
                && self.slope == -slope
                && (6..=12).contains(&tick.saturating_sub(start))
        });
        if !self.crossed {
            self.mark = Some((id, tick, self.side, self.slope));
        }
        self.crossed
    }

    fn word(self, left: u64) -> i32 {
        if !(1..=6).contains(&left) {
            return 0;
        }
        let tag = if self.crossed { 400 } else { 300 };
        self.side * (tag + left as i32)
    }
}

impl VesperWorld {
    pub(crate) fn crosscut_word(&self) -> i32 {
        let Some(s) = self.leviathan.get() else {
            return 0;
        };
        if self.wild.action.guard != 0
            || self.wild.action.crouched
            || self.wild.action.dodge.evading()
            || self.road.down()
            || self.roots.hearth.hp <= 0
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
        {
            return 0;
        }
        s.crosscut
            .word(s.next_strike.saturating_sub(self.clock_ticks.max(0) as u64))
    }
}

#[test]
fn pairs_use_two_contacts_and_never_chain_the_offhand() {
    for d in [-1, 1] {
        for dy in [-50, -10, 10, 50] {
            for dt in [5, 6, 12, 13] {
                let mut pair = Pair::default();
                pair.start(100 * d, dy);
                assert!(!pair.contact(3, Some(8)));
                assert_eq!(pair.word(6), d * 306);
                pair.start(100 * d, -dy);
                let crossed = pair.contact(3 + dt, Some(8));
                assert_eq!(crossed, (6..=12).contains(&dt));
                for i in 1..=6 {
                    assert_eq!(
                        pair.word(i),
                        d * ((if crossed { 400 } else { 300 }) + i as i32)
                    );
                }
                if crossed {
                    pair.start(100 * d, dy);
                    assert!(!pair.contact(9 + dt, Some(8)));
                }
                assert_eq!(pair.word(0), 0);
                assert_eq!(pair.word(7), 0);
            }
        }
    }
}

#[test]
fn missed_changed_or_unsteady_cuts_are_ordinary() {
    for (x, y, id) in [
        (100, -10, None),
        (100, -10, Some(7)),
        (100, 10, Some(3)),
        (-100, -10, Some(3)),
        (100, -9, Some(3)),
        (100, -51, Some(3)),
        (0, 0, Some(3)),
    ] {
        let mut pair = Pair::default();
        pair.start(100, 20);
        assert!(!pair.contact(10, Some(3)));
        pair.start(x, y);
        assert!(!pair.contact(16, id));
        if y != 10 {
            pair.start(100, -20);
            assert!(!pair.contact(22, Some(3)));
        } else {
            // A second ordinary high cut offers a fresh first stroke.
            pair.start(100, -20);
            assert!(pair.contact(22, Some(3)));
        }
    }
}
