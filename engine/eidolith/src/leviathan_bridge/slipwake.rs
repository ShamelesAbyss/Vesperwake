// SPDX-License-Identifier: Apache-2.0
//! Slipwake. Cross an incoming shot in the first three steps of a dodge,
//! then point a spear at its shooter during the unprotected landing.
use super::{
    patrol::Windup, LeviathanSession, ProjectileKind, SpeciesRole, WeaponClass, WorldTerrainQuery,
};
use crate::projectiles::ProjectileHandle;

impl LeviathanSession {
    pub(super) fn remember_shot(&mut self, shooter: u32, bolt: ProjectileHandle) {
        if self.patrol_origin.is_some() {
            if let Some(i) = self
                .ecosystem
                .id
                .iter()
                .take(self.windups.len())
                .position(|&id| id == shooter)
            {
                self.windups[i] = Windup::Released { bolt, shooter };
            }
        }
    }

    // Sample both sides of the real projectile step, before overwriting
    // last tick's hero position. Never predict, respawn or redirect a shot.
    pub(super) fn approaching(&self, terrain: &WorldTerrainQuery<'_>) -> [bool; 2] {
        let w = terrain.0;
        let Some((side, 1..=3)) = w.wild.action.dodge.stride() else {
            return [false; 2];
        };
        let side = f32::from(side);
        let hero = &self.player_combat;
        self.windups.map(|read| {
            let Windup::Released { bolt, .. } = read else {
                return false;
            };
            self.projectiles.snapshot(bolt).is_some_and(|p| {
                p.kind == ProjectileKind::EnemyProjectile
                    && p.faction == 1
                    && !p.stuck
                    && p.vx * side < 0.
                    && (p.x - hero.x) * side > 0.
                    && (p.y - hero.y).abs() <= 0.72
            })
        })
    }

    pub(super) fn read_crossing(&mut self, terrain: &WorldTerrainQuery<'_>, incoming: [bool; 2]) {
        let w = terrain.0;
        let action = &w.wild.action;
        let side = action.dodge.stride().map_or(0., |(s, _)| f32::from(s));
        if !incoming.contains(&true)
            && !self
                .windups
                .iter()
                .any(|r| matches!(r, Windup::Slipped { .. }))
        {
            return;
        }
        let ready = side != 0.
            && self.patrol_origin.is_some()
            && self.next_strike <= w.clock_ticks.max(0) as u64
            && self.player_combat.guard.counter_ready_ticks == 0
            && self.hit_grace == 0
            && action.guard == 0
            && !action.crouched
            && w.grounded_last_tick
            && w.roots.hearth.hp > 0
            && w.roots.kit.field_weapon() == WeaponClass::Spear
            && !w.wading_at_feet();
        for (i, read) in self.windups.iter_mut().enumerate() {
            match *read {
                Windup::Slipped { .. } if !ready => *read = Windup::Idle,
                Windup::Released { bolt, shooter } if ready && incoming[i] => {
                    let Some(p) = self
                        .projectiles
                        .snapshot(bolt)
                        .filter(|p| p.faction == 1 && !p.stuck)
                    else {
                        *read = Windup::Idle;
                        continue;
                    };
                    if (p.x - w.x as f32) * side <= 0. && (p.y - w.y as f32).abs() <= 0.72 {
                        *read = Windup::Slipped { shooter };
                    }
                }
                _ => {}
            }
        }
    }

    pub(super) fn slipwake(&self, terrain: &WorldTerrainQuery<'_>, i: usize, dx: f32) -> bool {
        let w = terrain.0;
        let Some((side, _)) = w.wild.action.dodge.stride() else {
            return false;
        };
        matches!(self.windups.get(i), Some(Windup::Slipped { shooter }) if *shooter == self.ecosystem.id[i])
            && dx * f32::from(side) > 0.
            && self.ecosystem.faction[i] == 1
            && self.ecosystem.role[i] == SpeciesRole::PackHunter
            && w.wild.action.guard == 0
            && !w.wild.action.crouched
            && self.hit_grace == 0
            && self.patrol_footing(terrain)
    }
}
