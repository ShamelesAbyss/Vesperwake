// SPDX-License-Identifier: Apache-2.0
//! Running Maul finisher. The next ordinary jump can carry the swing's
//! momentum. No automatic movement, extra hit, separate timer or save bit.
use super::{
    patrol::{GroundStrike, Windup},
    EcologyState, LeviathanSession, LocomotionKind, SpeciesRole, VesperWorld, WeaponClass,
    WorldTerrainQuery,
};

const STRIDES: i8 = 9;

impl VesperWorld {
    pub(super) fn bellvault_footing(&self) -> bool {
        let a = &self.wild.action;
        self.terrain_version() == crate::worldforge::watershed::UNIFIED
            && self.roots.kit.field_weapon() == WeaponClass::Hammer
            && !a.riding
            && !a.crouched
            && !a.down_held
            && a.anchor.is_none()
            && a.guard == 0
            && !a.dodge.evading()
            && a.dodge.stride().is_none()
            && !self.winding
            && !self.gliding
            && self.lift_ticks == 0
            && self.swoop.remaining == 0
            && self.grounded_last_tick
            && self.roots.hearth.hp > 0
            && !self.road.down()
            && self.wild.hunt.is_none()
            && self.bell.view.site.is_none()
            && self.is_grounded()
            && !self.wading_at_feet()
            && self.load_bearing(self.x.floor() as i32, (self.y + 0.72).round() as i32)
    }

    pub(crate) fn end_bellvault(&mut self) {
        if let Some(s) = self.leviathan.get_mut() {
            s.hammer_run = 0;
            if matches!(s.ground_strike, GroundStrike::Bellvault(_)) {
                s.ground_strike = GroundStrike::None;
            }
        }
    }

    // Windrunner's nine consecutive resolved flat strides. No sampling of
    // presentation flags or direction input. The player may stop after contact.
    pub(crate) fn measure_bellvault(&mut self, (x, y, grounded): (f64, f64, bool), wet: bool) {
        let Some(s) = self.leviathan.get() else {
            return;
        };
        let armed = matches!(s.ground_strike, GroundStrike::Bellvault(_));
        if !armed && s.hammer_run == 0 && self.roots.kit.field_weapon() != WeaponClass::Hammer {
            return;
        }
        if wet || !self.bellvault_footing() {
            self.end_bellvault();
            return;
        }
        let dx = self.x - x;
        let s = self.leviathan.get_mut().unwrap();
        if armed && s.next_strike <= (self.clock_ticks.max(0) as u64) + 1 {
            s.ground_strike = GroundStrike::None;
        }
        let side = if dx < 0. { -1 } else { 1 };
        s.hammer_run =
            if !grounded || (self.y - y).abs() >= 1e-6 || !(0.09..=0.115).contains(&dx.abs()) {
                0
            } else if s.hammer_run.signum() != side {
                side
            } else {
                (s.hammer_run + side).clamp(-STRIDES, STRIDES)
            };
    }

    pub(crate) fn take_bellvault(&mut self) -> bool {
        let Some(s) = self.leviathan.get() else {
            return false;
        };
        if !matches!(s.ground_strike, GroundStrike::Bellvault(_)) || !self.bellvault_footing() {
            return false;
        }
        let left = s.next_strike.saturating_sub(self.clock_ticks.max(0) as u64);
        self.end_bellvault();
        (1..=20).contains(&left)
    }
}

impl LeviathanSession {
    // Called after the one lethal damage roll and before removing the target.
    // Keep the other flank's aim, every projectile and the full recovery.
    pub(super) fn arm_bellvault(&mut self, terrain: &WorldTerrainQuery<'_>, i: usize, dx: f32) {
        let side = if dx < 0. { -1 } else { 1 };
        let e = &self.ecosystem;
        let w = terrain.0;
        let winding = match self.windups.get(i) {
            Some(Windup::Ordinary { shooter, .. }) => *shooter == e.id[i],
            Some(Windup::Committed { sign, .. }) => dx * sign > 0.,
            _ => false,
        };
        if self.hammer_run != side * STRIDES
            || e.state[i] != EcologyState::Telegraph
            || e.state_ticks[i] == 0
            || !winding
            || e.faction[i] != 1
            || e.role[i] != SpeciesRole::PackHunter
            || e.locomotion[i] != LocomotionKind::Ground
            || !w.bellvault_footing()
            || !self.patrol_footing(terrain)
        {
            return;
        }
        let floor = (w.y + 0.72).round() as i32;
        let from = w.x.floor() as i32;
        let to = e.x[i].floor() as i32;
        if (e.y[i] + 0.6).round() as i32 == floor
            && (e.y[i] - w.y as f32).abs() <= 0.72
            && (from.min(to)..=from.max(to)).all(|col| {
                w.load_bearing(col, floor)
                    && [floor - 1, floor - 2]
                        .into_iter()
                        .all(|row| w.open_dry((col, row)) && !w.panel(col, row))
            })
        {
            self.ground_strike = GroundStrike::Bellvault(side);
            self.hammer_run = 0;
        }
    }
}
