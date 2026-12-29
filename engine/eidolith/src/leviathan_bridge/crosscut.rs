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
    // A crossed contact can leave one opening for a level finish. Never
    // carry this across a patrol reset, a different weapon, or a save.
    opening: Option<(u32, u64, i32)>,
    poised: bool,
    reprise: bool,
}

impl Pair {
    pub(super) fn start(&mut self, dx: i32, dy: i32) {
        let (x, y) = (i64::from(dx).abs(), i64::from(dy).abs());
        self.side = if 2 * y <= x { dx.signum() } else { 0 };
        // A quiet band keeps small thumb tremors from alternating the cut.
        self.slope = if 10 * y >= x { dy.signum() } else { 0 };
        self.crossed = false;
        self.poised = false;
        self.reprise = false;
    }

    pub(super) fn contact(&mut self, tick: u64, target: Option<u32>) -> bool {
        let old = self.mark.take();
        let opening = self.opening.take();
        let Some(id) = target else { return false };
        if self.side != 0 && self.slope == 0 {
            self.poised = opening.is_some_and(|(hunter, start, side)| {
                id == hunter && self.side == side && (6..=12).contains(&tick.saturating_sub(start))
            });
        }
        if self.side == 0 || self.slope == 0 {
            return false;
        }
        self.crossed = old.is_some_and(|(hunter, start, side, slope)| {
            id == hunter
                && self.side == side
                && self.slope == -slope
                && (6..=12).contains(&tick.saturating_sub(start))
        });
        if self.crossed {
            self.opening = Some((id, tick, self.side));
        } else {
            self.mark = Some((id, tick, self.side, self.slope));
        }
        self.crossed
    }

    pub(super) fn finish(&mut self, lethal: bool) {
        self.reprise = self.poised && lethal;
        self.poised = false;
    }

    pub(super) fn reprise(&self) -> bool {
        self.reprise
    }

    fn word(self, left: u64) -> i32 {
        if self.reprise {
            return if (1..=3).contains(&left) {
                self.side * (1300 + left as i32)
            } else {
                0
            };
        }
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

#[test]
fn reprise_needs_a_lethal_level_cut_on_the_same_hunter_and_spends_the_opening() {
    for side in [-1, 1] {
        let mut crossed = Pair::default();
        crossed.start(side * 100, -20);
        assert!(!crossed.contact(1, Some(42)));
        crossed.finish(false);
        crossed.start(side * 100, 20);
        assert!(crossed.contact(7, Some(42)));
        crossed.finish(false);
        assert_eq!(crossed.word(6), side * 406);
        for (dt, dy, id, dx, lethal, expected) in [
            (5, 0, Some(42), 100, true, false),
            (6, 0, Some(42), 100, true, true),
            (12, -9, Some(42), 100, true, true),
            (13, 0, Some(42), 100, true, false),
            (6, 10, Some(42), 100, true, false),
            (6, 0, Some(42), -100, true, false),
            (6, 0, Some(43), 100, true, false),
            (6, 0, None, 100, true, false),
            (6, 0, Some(42), 100, false, false),
        ] {
            let mut third = crossed;
            third.start(side * dx, dy);
            assert!(!third.contact(7 + dt, id));
            third.finish(lethal);
            assert_eq!(third.reprise(), expected);
            if expected {
                for n in 1..=3 {
                    assert_eq!(third.word(n), side * (1300 + n as i32));
                }
                assert_eq!(third.word(4), 0);
                assert_eq!(third.word(0), 0);
            }
            third.start(side * 100, 0);
            assert!(!third.contact(19, Some(42)));
            third.finish(true);
            assert!(!third.reprise());
        }
    }
}
