// SPDX-License-Identifier: Apache-2.0
//! Snare extends the normal hook impulse on a single uncommitted warning.
//! The existing recovery and recoil clocks own the entire pull.
use super::{
    patrol::{GroundStrike, Windup},
    EcologyState, LeviathanSession, LocomotionKind, SpeciesRole, VesperWorld, WeaponClass,
    WorldTerrainQuery,
};

pub(super) const STANDOFF: f32 = 1.5;

#[derive(Clone, Copy)]
pub(super) struct Catch {
    slot: usize,
    shooter: u32,
    side: i8,
}

impl Catch {
    // One straight, level lane. Check the entire swept body, including
    // the far shoulder, before contact and after each live steering step.
    fn connected(self, s: &LeviathanSession, w: &VesperWorld) -> bool {
        let e = &s.ecosystem;
        let i = self.slot;
        if i >= e.entity_count()
            || !e.alive[i]
            || e.id[i] != self.shooter
            || e.faction[i] != 1
            || e.role[i] != SpeciesRole::PackHunter
            || e.locomotion[i] != LocomotionKind::Ground
            || w.roots.kit.field_weapon() != WeaponClass::HookWhip
            || w.wild.action.guard != 0
            || w.wild.action.crouched
            || !s.patrol_footing(&WorldTerrainQuery(w))
        {
            return false;
        }
        let (x, tx, ty) = (w.x as f32, e.x[i], e.y[i]);
        let floor = (w.y + 0.72).round() as i32;
        if !(STANDOFF..=5.4).contains(&((tx - x) * f32::from(self.side)))
            || (ty + 0.6).round() as i32 != floor
            || (ty - w.y as f32).abs() > 0.72
        {
            return false;
        }
        let (lo, hi) = (x.min(tx), x.max(tx));
        if (0..e.entity_count()).any(|j| {
            j != i
                && e.alive[j]
                && (e.y[j] - ty).abs() < 1.3
                && (lo - 1.0..hi + 1.0).contains(&e.x[j])
        }) {
            return false;
        }
        ((lo - 0.499).floor() as i32..=(hi + 0.499).floor() as i32).all(|col| {
            w.load_bearing(col, floor)
                && w.open_dry((col, floor - 1))
                && w.open_dry((col, floor - 2))
        })
    }

    pub(super) fn word(self, s: &LeviathanSession, w: &VesperWorld, left: i32) -> i32 {
        if !self.connected(s, w) || s.ecosystem.state[self.slot] != EcologyState::Recover {
            return 0;
        }
        // LEV1 omits the dead. Rebase the live index, never the identity.
        let index = s.ecosystem.alive[..self.slot]
            .iter()
            .filter(|&&a| a)
            .count();
        i32::from(self.side) * (900 + 32 * index as i32 + left)
    }
}

impl LeviathanSession {
    pub(super) fn catch_hook(&mut self, terrain: &WorldTerrainQuery<'_>, slot: usize, dx: f32) {
        let Some(&Windup::Ordinary { shooter, .. }) = self.windups.get(slot) else {
            return;
        };
        let catch = Catch {
            slot,
            shooter,
            side: if dx < 0. { -1 } else { 1 },
        };
        if catch.connected(self, terrain.0) {
            self.ground_strike = GroundStrike::Snare(catch);
        }
    }

    pub(super) fn snare_slot(&mut self, terrain: &WorldTerrainQuery<'_>) -> Option<usize> {
        let GroundStrike::Snare(catch) = self.ground_strike else {
            return None;
        };
        if self.next_strike > terrain.0.clock_ticks.max(0) as u64
            && catch.connected(self, terrain.0)
            && self.ecosystem.state[catch.slot] == EcologyState::Recover
        {
            Some(catch.slot)
        } else {
            self.recoil[catch.slot].ticks = 0;
            self.ground_strike = GroundStrike::None;
            None
        }
    }
}
