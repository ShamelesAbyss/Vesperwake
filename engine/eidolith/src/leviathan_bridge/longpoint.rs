// SPDX-License-Identifier: Apache-2.0
//! Grounded parry follow-ups. Longpoint extends a braced spear thrust.
//! Backdraw covers an archer's withdrawal only once a paid shaft lands.
use super::{
    CombatLocomotion, LeviathanSession, SpeciesRole, WorldTerrainQuery, LEVIATHAN_FRAME_MAX_ECO,
};
use crate::combat::{angle_diff, has_terrain_los};
use crate::vesper_world::TILE_AIR;

use crate::projectiles::ProjectileHandle;

const LONGPOINT: f32 = 6.25;

// Even continuous fire can release at most nine shafts during a 90-tick
// parry (11 ticks per draw). Keep earlier shots eligible while in flight.
pub(super) const DRAWS: usize = 9;

#[derive(Clone, Copy)]
pub(super) struct Backdraw {
    pub handle: ProjectileHandle,
    pub hunter: u32,
    pub direct: f32,
}

impl LeviathanSession {
    pub(super) fn longpoint(
        &self,
        terrain: &WorldTerrainQuery<'_>,
        aim: f32,
        reach: f32,
    ) -> Option<(usize, f32, f32)> {
        self.counter_target(terrain, aim, reach, LONGPOINT, 0.98)
    }

    pub(super) fn backdraw_target(&self, terrain: &WorldTerrainQuery<'_>, aim: f32) -> Option<u32> {
        self.counter_target(terrain, aim, 4., 9., 0.995)
            .map(|(i, _, _)| self.ecosystem.id[i])
    }

    pub(super) fn cover_retreat(
        &mut self,
        handle: ProjectileHandle,
        hunter: u32,
        damage: f32,
    ) -> bool {
        // A direct hit carries the full shaft damage. Explosion falloff
        // always reduces splash, including a detonation against a new wall.
        if self.player_combat.guard.counter_ready_ticks == 0
            || !self
                .backdraw
                .iter()
                .flatten()
                .any(|shot| shot.handle == handle && shot.hunter == hunter && damage >= shot.direct)
        {
            return false;
        }
        self.player_combat.guard.counter_ready_ticks = 0;
        self.hit_grace = self.hit_grace.max(45);
        true
    }

    fn counter_target(
        &self,
        terrain: &WorldTerrainQuery<'_>,
        aim: f32,
        reach: f32,
        limit: f32,
        alignment: f32,
    ) -> Option<(usize, f32, f32)> {
        let w = terrain.0;
        if self.player_combat.guard.counter_ready_ticks == 0
            || self.patrol_origin.is_none()
            || self.player_combat.locomotion != CombatLocomotion::Ground
            || !w.is_grounded()
            || w.wading_at_feet()
            || w.wild.action.riding
            || w.wild.action.anchor.is_some()
            || w.wild.action.dodge.evading()
            || w.wild.hunt.is_some()
            || w.bell.view.site.is_some()
        {
            return None;
        }
        let (x, y) = (w.x as f32, w.y as f32);
        let e = &self.ecosystem;
        let mut best = None;
        let mut nearest = limit * limit;
        for i in 0..e.entity_count().min(LEVIATHAN_FRAME_MAX_ECO) {
            if !e.alive[i] || e.role[i] != SpeciesRole::PackHunter || e.faction[i] != 1 {
                continue;
            }
            let (dx, dy) = (e.x[i] - x, e.y[i] - y);
            let d2 = dx * dx + dy * dy;
            // Consider only the closest live hunter in the weapon's narrow
            // cone. A tie stays with the earlier stable patrol slot.
            if !d2.is_finite()
                || d2 <= reach * reach
                || d2 > nearest
                || (d2 == nearest && best.is_some())
                || angle_diff(dy.atan2(dx), aim).cos() < alignment
                || w.tile(e.x[i].floor() as i32, e.y[i].floor() as i32) != TILE_AIR
                || !has_terrain_los(x, y, e.x[i], e.y[i], terrain)
            {
                continue;
            }
            best = Some((i, dx, dy));
            nearest = d2;
        }
        best
    }
}
