// SPDX-License-Identifier: Apache-2.0
//! A Storm arrow driven into a flooded bed can break one live warning.
//! Only the projectile step can earn this. The FOR1 tail is read-only.
use super::{
    patrol::Windup, EcologyState, LeviathanSession, LocomotionKind, SpeciesRole, VesperWorld,
    TILE_AIR,
};
use crate::projectiles::ProjectileHandle;

const STG1: i32 = 0x5354_4731;
const TICKS: i64 = 12;
const WET_CELLS: usize = 7;

#[derive(Clone, Copy)]
pub(super) struct Flash {
    x: i32,
    row: i32,
    last: i32,
    slot: usize,
    shooter: u32,
    start: i64,
}

impl Flash {
    // Use the moving water grid at impact and again at presentation. A
    // drained cell, plank or filled breach breaks the visible connection.
    fn levels(self, w: &VesperWorld) -> Option<[i32; WET_CELLS]> {
        let span = self.last.abs_diff(self.x) as usize;
        if !(1..WET_CELLS).contains(&span) {
            return None;
        }
        let mut levels = [0; WET_CELLS];
        let side = (self.last - self.x).signum();
        for (i, level) in levels[..=span].iter_mut().enumerate() {
            let x = self.x + side * i as i32;
            let depth = w.pool_depth(x, self.row)?;
            if !(250..=1000).contains(&depth)
                || w.tile(x, self.row) != TILE_AIR
                || w.panel(x, self.row)
                || w.has_platform(x, self.row)
            {
                return None;
            }
            *level = i32::from(depth);
        }
        Some(levels)
    }

    fn grounded(self, s: &LeviathanSession, w: &VesperWorld) -> bool {
        let e = &s.ecosystem;
        let i = self.slot;
        i < e.entity_count()
            && e.alive[i]
            && e.id[i] == self.shooter
            && e.faction[i] == 1
            && e.role[i] == SpeciesRole::PackHunter
            && e.locomotion[i] == LocomotionKind::Ground
            && e.x[i].floor() as i32 == self.last
            && e.y[i].floor() as i32 == self.row
            && (e.y[i] + 0.6).round() as i32 == self.row + 1
            && w.load_bearing(self.last, self.row + 1)
            && w.load_bearing(self.x, self.row + 1)
    }
}

impl LeviathanSession {
    pub(super) fn clear_stormglass(&mut self) {
        self.storm_arrows.fill(None);
        self.storm_flash = None;
    }

    // A spent slot may already have been recycled for a different shot.
    pub(super) fn take_storm_arrow(&mut self, handle: ProjectileHandle) -> Option<i32> {
        let slot = self.storm_arrows.get_mut(handle.index as usize)?;
        let (generation, side) = (*slot)?;
        if generation != handle.generation {
            return None;
        }
        *slot = None;
        Some(i32::from(side))
    }

    pub(super) fn stormglass(&mut self, w: &VesperWorld, x: i32, row: i32, side: i32) {
        if self.patrol_origin.is_none() || w.roots.drift.pools.empty() {
            return;
        }
        let e = &self.ecosystem;
        let mut best = None;
        let mut nearest = WET_CELLS as i32;
        for i in 0..e.entity_count().min(self.windups.len()) {
            let (Windup::Ordinary { shooter, .. } | Windup::Watching { shooter, .. }) = self.windups[i]
            else {
                continue;
            };
            let last = e.x[i].floor() as i32;
            let distance = side * (last - x);
            if !(1..nearest).contains(&distance) || e.state[i] != EcologyState::Telegraph {
                continue;
            }
            let flash = Flash {
                x,
                row,
                last,
                slot: i,
                shooter,
                start: w.clock_ticks,
            };
            if flash.grounded(self, w) && flash.levels(w).is_some() {
                best = Some(flash);
                nearest = distance;
            }
        }
        if let Some(flash) = best {
            self.interrupt_windup(flash.slot);
            self.storm_flash = Some(flash);
        }
    }
}

impl VesperWorld {
    pub(crate) fn stormglass_frame(&self, p: &mut [i32; 28]) {
        let Some(s) = self.leviathan.get() else {
            return;
        };
        let Some(flash) = s.storm_flash else { return };
        let age = self.clock_ticks - flash.start;
        let i = flash.slot;
        if !(0..TICKS).contains(&age)
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || self.road.down()
            || self.roots.hearth.hp <= 0
            || !flash.grounded(s, self)
            || s.ecosystem.state[i] != EcologyState::Recover
        {
            return;
        }
        let Some(levels) = flash.levels(self) else {
            return;
        };
        p[13..21].copy_from_slice(&[
            STG1,
            flash.x,
            flash.row,
            (flash.last - flash.x).signum(),
            flash.last,
            (s.ecosystem.x[i] * 64.).round() as i32,
            (s.ecosystem.y[i] * 64.).round() as i32,
            (TICKS - age) as i32,
        ]);
        p[21..].copy_from_slice(&levels);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn stale_event_cannot_clear_a_recycled_slot_or_spend_it_twice() {
        let mut s = LeviathanSession::new();
        let live = ProjectileHandle {
            index: 7,
            generation: 12,
        };
        s.storm_arrows[7] = Some((live.generation, -1));
        let old = ProjectileHandle {
            generation: 11,
            ..live
        };
        let invalid = ProjectileHandle {
            index: u32::MAX,
            ..live
        };
        assert_eq!(s.take_storm_arrow(old), None);
        assert_eq!(s.take_storm_arrow(invalid), None);
        assert_eq!(s.take_storm_arrow(live), Some(-1));
        assert_eq!(s.take_storm_arrow(live), None);
    }
}
