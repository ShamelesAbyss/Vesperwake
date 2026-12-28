// SPDX-License-Identifier: Apache-2.0
//! One transient horizontal impulse on the field player's ordinary body.
//! Cooldown and projectile eligibility advance on VesperWorld ticks only.

use super::VesperWorld;

const REST: u8 = 48;
const TRAVEL: u8 = 10;
const EVADE: u8 = 6;

#[derive(Clone, Copy, Debug, Default)]
pub(crate) struct Dodge {
    left: u8,
    direction: i8,
}

impl Dodge {
    pub(crate) fn interrupt(&mut self) {
        // Contact with a wall ends both travel and evasion, never the cost.
        self.direction = 0;
    }

    pub(crate) fn evading(self) -> bool {
        self.direction != 0 && self.left >= REST - EVADE
    }

    // One-based completed steps of an uninterrupted dodge. The final
    // four strides are travel only and never protect against a hit.
    pub(crate) fn stride(self) -> Option<(i8, u8)> {
        let age = REST - self.left;
        (self.direction != 0 && (1..=TRAVEL).contains(&age)).then_some((self.direction, age))
    }

    // LEV1[5] high byte: six cooldown bits, then 0 idle / 1 left / 2 right.
    // A client can tell an interrupted move from one that is still evading.
    pub(crate) fn frame_bits(self) -> i32 {
        let side = match self.direction {
            -1 => 1,
            1 => 2,
            _ => 0,
        };
        (i32::from(self.left) | (side << 6)) << 24
    }

    fn distance(self, axis: f64, wading: bool) -> f64 {
        let age = REST - self.left;
        let impulse = f64::from(self.direction) * (0.30 - 0.02 * f64::from(age));
        // The flick owns the launch. From the second tick, leaning opposite
        // brakes the travel and leaning with it extends the landing.
        let steer = if age == 0 { 0. } else { axis * 0.035 };
        (impulse + steer) * if wading { 0.068 / 0.11 } else { 1. }
    }
}

impl VesperWorld {
    fn dodge_clear(&self) -> bool {
        let a = &self.wild.action;
        self.wild.hunt.is_none()
            && self.bell.view.site.is_none()
            && !self.road.down()
            && self.roots.hearth.hp > 0
            && self.lift_ticks == 0
            && !a.riding
            && a.anchor.is_none()
            && a.guard == 0
            && !a.down_held
            && a.down_tick != Some(self.clock_ticks)
    }

    pub(crate) fn begin_field_dodge(&mut self, direction: i32) -> bool {
        if self.wild.action.dodge.left != 0 || !self.dodge_clear() {
            return false;
        }
        let dodge = Dodge {
            left: REST,
            direction: direction as i8,
        };
        // Do not spend a dodge against an immediately adjacent wall.
        if self.blocked(self.x + dodge.distance(0., self.wading_at_feet()), self.y) {
            return false;
        }
        self.wild.action.dodge = dodge;
        self.wild.action.vx = 0.;
        self.wild.serial = (self.wild.serial + 1) % 100000;
        true
    }

    pub(crate) fn dodge_step(&mut self, axis: f64, wading: bool) -> Option<f64> {
        let kick = self.wild.action.dodge;
        if kick.left == 0 {
            return None;
        }
        self.wild.action.dodge.left -= 1;
        if kick.direction == 0 {
            return None;
        }
        if kick.left <= REST - TRAVEL || !self.dodge_clear() {
            self.wild.action.dodge.interrupt();
            return None;
        }
        Some(kick.distance(axis, wading))
    }
}
