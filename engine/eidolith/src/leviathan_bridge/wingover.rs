// SPDX-License-Identifier: Apache-2.0
//! The ordinary hook stops a warning. A gliding tip catch also lets the
//! player carry speed over the hunter during that swing's own recovery.
use super::{
    patrol::{GroundStrike, Windup},
    EcologyState, LeviathanSession, LocomotionKind, SpeciesRole, VesperWorld, WeaponClass,
    WorldTerrainQuery,
};
use crate::combat::has_terrain_los;

#[derive(Clone, Copy)]
pub(super) struct Wingover {
    slot: usize,
    shooter: u32,
    side: i8,
}

impl Wingover {
    fn connected(self, s: &LeviathanSession, w: &VesperWorld) -> bool {
        let e = &s.ecosystem;
        let i = self.slot;
        s.patrol_origin.is_some()
            && i < e.entity_count()
            && e.alive[i]
            && e.id[i] == self.shooter
            && e.faction[i] == 1
            && e.role[i] == SpeciesRole::PackHunter
            && e.locomotion[i] == LocomotionKind::Ground
            && w.roots.kit.field_weapon() == WeaponClass::HookWhip
            && w.wingover_glide()
            && e.y[i] > w.y as f32
            && has_terrain_los(
                w.x as f32,
                w.y as f32,
                e.x[i],
                e.y[i],
                &WorldTerrainQuery(w),
            )
    }

    pub(super) fn word(self, s: &LeviathanSession, w: &VesperWorld, left: i32) -> i32 {
        if !self.connected(s, w) || s.ecosystem.state[self.slot] != EcologyState::Recover {
            return 0;
        }
        let index = s.ecosystem.alive[..self.slot]
            .iter()
            .filter(|&&a| a)
            .count();
        i32::from(self.side) * (1200 + 32 * index as i32 + left)
    }
}

impl LeviathanSession {
    // The hook already landed. Capture the original shooter before the
    // normal interrupt consumes its windup; a released bolt never qualifies.
    pub(super) fn wingover(&mut self, w: &VesperWorld, i: usize, dx: f32, dy: f32) -> bool {
        let Some(&Windup::Ordinary { shooter, .. }) = self.windups.get(i) else {
            return false;
        };
        if w.swoop.spent
            || w.vy <= 0.
            || dx.abs() < 1.25
            || dy < 1.25
            || self.ecosystem.state_ticks[i] == 0
        {
            return false;
        }
        let turn = Wingover {
            slot: i,
            shooter,
            side: if dx < 0. { -1 } else { 1 },
        };
        if !turn.connected(self, w) {
            return false;
        }
        self.ground_strike = GroundStrike::Wingover(turn);
        true
    }
}

impl VesperWorld {
    pub(crate) fn end_wingover(&mut self) {
        if let Some(s) = self.leviathan.get_mut() {
            if matches!(s.ground_strike, GroundStrike::Wingover(_)) {
                s.ground_strike = GroundStrike::None;
            }
        }
    }

    // Only steering into the caught side can carry the glide. Stop at
    // the first release or obstruction. On cancellation the caller still
    // resolves the player's ordinary movement in the original sweep.
    pub(crate) fn wingover_stride(&mut self, axis: f64, occupied: bool) -> bool {
        let Some(s) = self.leviathan.get() else {
            return false;
        };
        let GroundStrike::Wingover(turn) = s.ground_strike else {
            return false;
        };
        let left = s.next_strike.saturating_sub(self.clock_ticks.max(0) as u64);
        if !occupied
            && axis * f64::from(turn.side) > 0.08
            && (1..=15).contains(&left)
            && turn.connected(s, self)
            && s.ecosystem.state[turn.slot] == EcologyState::Recover
            && !self.blocked(self.x + axis * 0.23, self.y)
        {
            return true;
        }
        self.end_wingover();
        false
    }
}
