// SPDX-License-Identifier: Apache-2.0
//! Rainpin narrows the paid pair as the Hero hangs over open air.
//! The normal projectile engine still owns both paths, walls and impacts.
use super::VesperWorld;

#[derive(Clone, Copy, Eq, PartialEq)]
pub(super) enum Volley {
    Regular,
    Skirl,
    Rainpin,
}

impl VesperWorld {
    pub(super) fn rainpin(&self, dx: i32, dy: i32) -> bool {
        let a = &self.wild.action;
        let (x, y) = self.wading_cell();
        (30..=100).contains(&dx.unsigned_abs())
            && (15..=85).contains(&dy)
            && self.vy.abs() <= 0.0900001
            && !self.grounded_last_tick
            && !self.is_grounded()
            && !a.riding
            && !a.crouched
            && a.anchor.is_none()
            && a.guard == 0
            && !a.dodge.evading()
            && a.dodge.stride().is_none()
            && !self.winding
            && !self.gliding
            && self.lift_ticks == 0
            && self.swoop.remaining == 0
            && self.wild.hunt.is_none()
            && self.terrain_version() == crate::worldforge::watershed::UNIFIED
            && self.open_dry((x, y))
            && self.open_dry((x, y + 1))
    }
}

#[cfg(test)]
mod tests {
    use super::VesperWorld;
    use crate::{genesis::Size, worldforge::WorldKey};

    #[test]
    fn a_clean_apex_reads_the_real_jump_and_allows_both_flanks() {
        let key = WorldKey { seed: 142, size: Size::Tiny, id: [35; 16] };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        assert!(w.is_grounded());
        assert!(!w.rainpin(90, 40));
        for tick in 1..=35 {
            w.step_tick(0., tick == 1);
            for side in [-1, 1] {
                for (x, y) in [(30, 85), (90, 40), (100, 15)] {
                    assert_eq!(w.rainpin(side * x, y), (12..=21).contains(&tick), "{tick}");
                }
                for (x, y) in [(29, 40), (101, 30), (90, 14), (90, 86), (90, -40)] {
                    assert!(!w.rainpin(side * x, y));
                }
            }
            assert!(!w.rainpin(i32::MIN, i32::MAX));
            if tick == 16 {
                w.wild.action.guard = 1;
                assert!(!w.rainpin(90, 40));
                w.wild.action.guard = 0;
                w.gliding = true;
                assert!(!w.rainpin(90, 40));
                w.gliding = false;
                w.wild.action.riding = true;
                assert!(!w.rainpin(90, 40));
                w.wild.action.riding = false;
                w.lift_ticks = 1;
                assert!(!w.rainpin(90, 40));
                w.lift_ticks = 0;
                assert!(w.rainpin(90, 40));
            }
        }
    }
}
