// SPDX-License-Identifier: Apache-2.0
//! A level pass can spoil a close hunter's warning. The original spear
//! sweep still owns contact, recoil, damage, and the entire recovery.
use super::{
    patrol::{GroundStrike, Windup},
    EcologyState, LeviathanSession, LocomotionKind, SpeciesRole, VesperWorld, WeaponClass,
    WorldTerrainQuery,
};

impl VesperWorld {
    pub(super) fn courser_seated(&self) -> bool {
        let a = &self.wild.action;
        a.riding
            && a.guard == 0
            && !a.crouched
            && a.anchor.is_none()
            && !a.dodge.evading()
            && self.grounded_last_tick
            && self.wild.hunt.is_none()
            && self.bell.view.site.is_none()
            && self.swoop.remaining == 0
            && self.roots.kit.field_weapon() == WeaponClass::Spear
            && self.is_grounded()
            && !self.wading_at_feet()
    }

    pub(crate) fn end_courser(&mut self) {
        self.wild.action.ride_stride = 0;
        if let Some(s) = self.leviathan.get_mut() {
            if matches!(s.ground_strike, GroundStrike::Courser { .. }) {
                s.ground_strike = GroundStrike::None;
            }
        }
    }

    // Read f64 world displacement after collision, never the stick or
    // grapple drift. A riser, landing, blocked step or turn breaks the run.
    pub(crate) fn measure_courser(&mut self, (x, y, grounded): (f64, f64, bool), wet: bool) {
        if !self.courser_seated() {
            self.end_courser();
            return;
        }
        let dx = self.x - x;
        let stride = &mut self.wild.action.ride_stride;
        if wet || !grounded || self.y != y || !(0.12..=0.156).contains(&dx.abs()) {
            *stride = 0;
        } else {
            let side = if dx < 0. { -1 } else { 1 };
            *stride = if stride.signum() == side {
                2 * side
            } else {
                side
            };
        }
    }
}

impl LeviathanSession {
    pub(super) fn start_courser(&mut self, w: &VesperWorld, dx: i32, dy: i32) {
        let side = dx.signum() as i8;
        if side != 0
            && w.wild.action.ride_stride == 2 * side
            && i64::from(dy).abs() * 100 <= i64::from(dx).abs() * 14
            && w.courser_seated()
        {
            self.ground_strike = GroundStrike::Courser {
                side,
                broken: false,
            };
        }
    }

    pub(super) fn check_courser(&self, terrain: &WorldTerrainQuery<'_>, i: usize) -> bool {
        let GroundStrike::Courser {
            side,
            broken: false,
        } = self.ground_strike
        else {
            return false;
        };
        let w = terrain.0;
        let e = &self.ecosystem;
        if self.patrol_origin.is_none()
            || !matches!(self.windups.get(i), Some(Windup::Ordinary { shooter, .. }) if *shooter == e.id[i])
            || e.state[i] != EcologyState::Telegraph
            || e.state_ticks[i] == 0
            || e.faction[i] != 1
            || e.role[i] != SpeciesRole::PackHunter
            || e.locomotion[i] != LocomotionKind::Ground
        {
            return false;
        }
        let (x, tx) = (w.x as f32, e.x[i]);
        let floor = (w.y + 0.72).round() as i32;
        if (tx - x) * f32::from(side) <= 0.
            || (e.y[i] + 0.6).round() as i32 != floor
            || (e.y[i] - w.y as f32).abs() > 0.72
        {
            return false;
        }
        // Both shoulders and the span between them must have real support.
        // A broken lane still receives the ordinary spear hit.
        ((x.min(tx) - 0.499).floor() as i32..=(x.max(tx) + 0.499).floor() as i32).all(|col| {
            w.load_bearing(col, floor)
                && [floor - 1, floor - 2]
                    .into_iter()
                    .all(|row| w.open_dry((col, row)) && !w.panel(col, row))
        })
    }
}
