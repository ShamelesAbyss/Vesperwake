// SPDX-License-Identifier: Apache-2.0
//! Grounded parry follow-ups. Longpoint extends a braced spear thrust.
//! Backdraw covers an archer's withdrawal only once a paid shaft lands.
//! Anvil carries the force of a Maul counter along an unbroken floor.
use super::{
    CombatLocomotion, EcologyState, LeviathanSession, LocomotionKind, SpeciesRole,
    WorldTerrainQuery, LEVIATHAN_FRAME_MAX_ECO,
};
use crate::combat::{angle_diff, has_terrain_los};
use crate::vesper_world::{TILE_AIR, TILE_LUMEN};

use crate::projectiles::ProjectileHandle;

const LONGPOINT: f32 = 6.25;
const ANVIL: f32 = 4.5;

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

    pub(super) fn sighted_hunter(&self, terrain: &WorldTerrainQuery<'_>, aim: f32) -> Option<u32> {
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

    fn braced(&self, terrain: &WorldTerrainQuery<'_>) -> bool {
        self.player_combat.guard.counter_ready_ticks > 0 && self.patrol_footing(terrain)
    }

    pub(super) fn patrol_footing(&self, terrain: &WorldTerrainQuery<'_>) -> bool {
        self.patrol_origin.is_some() && self.dry_footing(terrain)
    }

    pub(super) fn dry_footing(&self, terrain: &WorldTerrainQuery<'_>) -> bool {
        let w = terrain.0;
        self.player_combat.locomotion == CombatLocomotion::Ground
            && w.is_grounded()
            && !w.wading_at_feet()
            && !w.wild.action.riding
            && w.wild.action.anchor.is_none()
            && !w.wild.action.dodge.evading()
            && w.wild.hunt.is_none()
            && w.bell.view.site.is_none()
    }

    // The primary contact has already paid for this counter. At most one
    // grounded flanker can lose a warning. Never add a damage contact,
    // extend a recovery or touch a projectile already in flight.
    pub(super) fn anvil(&mut self, terrain: &WorldTerrainQuery<'_>, lead: usize) {
        let e = &self.ecosystem;
        if !self.braced(terrain) || e.faction[lead] != 1 || e.role[lead] != SpeciesRole::PackHunter
        {
            return;
        }
        let w = terrain.0;
        let (x, y) = (w.x as f32, w.y as f32);
        let foot = (w.y + 0.72).round() as i32;
        let start = w.x.floor() as i32;
        for i in 0..e.entity_count().min(LEVIATHAN_FRAME_MAX_ECO) {
            let (tx, ty) = (e.x[i], e.y[i]);
            if !e.alive[i]
                || e.faction[i] != 1
                || e.role[i] != SpeciesRole::PackHunter
                || e.locomotion[i] != LocomotionKind::Ground
                || e.state[i] != EcologyState::Telegraph
                || (tx - x) * (e.x[lead] - x) >= 0.
                || (tx - x).abs() > ANVIL
                || (ty + 0.6).round() as i32 != foot
                || !has_terrain_los(x, y, tx, ty, terrain)
            {
                continue;
            }
            // A bridge over a gap, a lamp, water or a step breaks the path.
            let end = tx.floor() as i32;
            if !(start.min(end)..=start.max(end)).all(|col| {
                w.open_dry((col, foot - 1)) && !matches!(w.tile(col, foot), TILE_AIR | TILE_LUMEN)
            }) {
                continue;
            }
            self.interrupt_windup(i);
            self.particles
                .emit_impact_sparks(tx, foot as f32, 10, [1.0, 0.67, 0.24, 1.0], true);
            return;
        }
    }

    fn counter_target(
        &self,
        terrain: &WorldTerrainQuery<'_>,
        aim: f32,
        reach: f32,
        limit: f32,
        alignment: f32,
    ) -> Option<(usize, f32, f32)> {
        if !self.braced(terrain) {
            return None;
        }
        let w = terrain.0;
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
