// SPDX-License-Identifier: Apache-2.0
//! One extra reach for a braced Reed Spear. Use the existing counter
//! window, contact and damage path. No second hit or stored power.
use super::{
    CombatLocomotion, LeviathanSession, SpeciesRole, WorldTerrainQuery, LEVIATHAN_FRAME_MAX_ECO,
};
use crate::combat::{angle_diff, has_terrain_los};
use crate::vesper_world::TILE_AIR;

const LONGPOINT: f32 = 6.25;

impl LeviathanSession {
    pub(super) fn longpoint(
        &self,
        terrain: &WorldTerrainQuery<'_>,
        aim: f32,
        reach: f32,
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
        let mut nearest = LONGPOINT * LONGPOINT;
        for i in 0..e.entity_count().min(LEVIATHAN_FRAME_MAX_ECO) {
            if !e.alive[i] || e.role[i] != SpeciesRole::PackHunter || e.faction[i] != 1 {
                continue;
            }
            let (dx, dy) = (e.x[i] - x, e.y[i] - y);
            let d2 = dx * dx + dy * dy;
            // Pierce only the closest live hunter in the point's narrow
            // cone. A tie stays with the earlier stable patrol slot.
            if !d2.is_finite()
                || d2 <= reach * reach
                || d2 > nearest
                || (d2 == nearest && best.is_some())
                || angle_diff(dy.atan2(dx), aim).cos() < 0.98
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
