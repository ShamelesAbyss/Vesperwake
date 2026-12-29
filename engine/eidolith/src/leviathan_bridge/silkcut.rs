// SPDX-License-Identifier: Apache-2.0
//! Display the actual directional blade and the instant it sends a bolt
//! back. A guard reflection, even with this sword equipped, is distinct.
use super::{VesperWorld, RIPOSTE_TICKS};

#[derive(Clone, Copy)]
pub(super) enum Edge {
    None,
    Swing(i32),
    Return(i32),
    Rising(i32),
    Crown(i32),
}

impl Edge {
    pub(super) fn swing(dx: i32, dy: i32) -> Self {
        // Match the directional limits enforced by try_hunt_attack.
        if dx.unsigned_abs() > 100 || dy.unsigned_abs() > 100 {
            return Self::None;
        }
        // A deliberate upward diagonal has a facing and a second grip.
        // Straight vertical and low cuts keep their old deflection geometry.
        if dx != 0 && 2 * i64::from(dy).abs() <= i64::from(dx).abs() {
            Self::Swing(dx.signum())
        } else if dx != 0 && dy < 0 {
            Self::Rising(dx.signum())
        } else {
            Self::None
        }
    }

    pub(super) fn reflected(self) -> Self {
        match self {
            Self::Swing(side) => Self::Return(side),
            Self::Rising(side) => Self::Crown(side),
            _ => Self::None,
        }
    }

    // Only the first returned bolt consumes a live Wire Sword window.
    // Refill at most the cost of one ordinary spell, after normal regeneration.
    pub(super) fn catch_light(&mut self, focus: &mut u8) {
        if matches!(self, Self::Rising(_)) {
            *focus = focus.saturating_add(40).min(120);
        }
        *self = self.reflected();
    }

    fn word(self, recovery: u64, counter: u16) -> i32 {
        match self {
            // 1101..1120 is read by auto-hop as a reserved Maul jump.
            // Keep both Wire words disjoint from Bellvault and Wingover.
            Self::Rising(d) if (1..=9).contains(&recovery) => d * (1400 + recovery as i32),
            Self::Crown(d)
                if recovery == 0 && (RIPOSTE_TICKS - 5..=RIPOSTE_TICKS).contains(&counter) =>
            {
                d * (1506 - i32::from(RIPOSTE_TICKS - counter))
            }
            Self::Swing(d) if (1..=9).contains(&recovery) => d * (100 + recovery as i32),
            Self::Return(d)
                if recovery == 0 && (RIPOSTE_TICKS - 5..=RIPOSTE_TICKS).contains(&counter) =>
            {
                d * (206 - i32::from(RIPOSTE_TICKS - counter))
            }
            _ => 0,
        }
    }
}

impl VesperWorld {
    // Signed RRT1[25] on the idle channel of page 96, like Shorthaft.
    // Recovery and riposte remain LEV1 values, never another timer.
    pub(crate) fn silkcut_word(&self) -> i32 {
        let Some(s) = self.leviathan.get() else {
            return 0;
        };
        if self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || self.road.down()
            || self.roots.hearth.hp <= 0
            || self.wild.action.guard != 0
            || self.wild.action.dodge.evading()
        {
            return 0;
        }
        s.silkcut.word(
            s.next_strike.saturating_sub(self.clock_ticks.max(0) as u64),
            s.player_combat.guard.counter_ready_ticks,
        )
    }
}

#[test]
fn the_return_belongs_only_to_a_live_level_cut() {
    for side in [-1, 1] {
        let cut = Edge::swing(side * 100, -50);
        for left in 1..=9 {
            assert_eq!(cut.word(left, 90), side * (100 + left as i32));
        }
        assert_eq!(cut.word(0, 90), 0);
        assert_eq!(cut.word(10, 0), 0);
        assert_eq!(cut.reflected().word(1, 90), 0);
        for left in 85..=90 {
            assert_eq!(
                cut.reflected().word(0, left),
                side * (116 + i32::from(left))
            );
        }
        assert_eq!(cut.reflected().word(0, 84), 0);
        assert_eq!(cut.reflected().reflected().word(0, 90), 0);
        assert_eq!(Edge::swing(side * 100, 51).reflected().word(0, 90), 0);
    }
    assert_eq!(Edge::swing(0, 0).word(9, 0), 0);
    assert_eq!(Edge::swing(i32::MIN, i32::MIN).word(9, 0), 0);
}

#[test]
fn crowncut_returns_one_spell_only_for_a_rising_intercept() {
    for side in [-1, 1] {
        for offset in [-50, 0, 50, 51, 100] {
            let mut ordinary = Edge::swing(side * 100, offset);
            let mut focus = 20;
            ordinary.catch_light(&mut focus);
            assert_eq!(focus, 20);
        }
        for offset in [-51, -61, -70, -100] {
            for spent in [0u8, 1, 39, 40, 80, 120] {
                let mut edge = Edge::swing(side * 100, offset);
                for n in 1..=9 {
                    assert_eq!(edge.word(n, 0), side * (1400 + n as i32));
                }
                assert_eq!(edge.word(0, 90), 0);
                let mut focus = 120 - spent;
                edge.catch_light(&mut focus);
                let paid = 120 - spent.saturating_sub(40);
                assert_eq!(focus, paid);
                for n in 85..=90 {
                    assert_eq!(edge.word(0, n), side * (1416 + i32::from(n)));
                }
                assert_eq!(edge.word(0, 84), 0);
                assert_eq!(edge.word(1, 90), 0);
                edge.catch_light(&mut focus);
                assert_eq!(focus, paid);
            }
        }
    }
    assert_eq!(Edge::swing(0, -100).word(9, 0), 0);
    for (dx, dy) in [
        (100, -101),
        (101, -99),
        (-101, 0),
        (0, i32::MIN),
        (i32::MIN, i32::MIN),
    ] {
        let mut invalid = Edge::swing(dx, dy);
        let mut empty = 0;
        invalid.catch_light(&mut empty);
        assert_eq!(invalid.word(0, 90), 0);
        assert_eq!(empty, 0);
    }
}
