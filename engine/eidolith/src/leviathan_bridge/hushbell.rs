// SPDX-License-Identifier: Apache-2.0
//! Trade the staff's horizontal reach for a single instant of shelter.
//! The existing paid fan still travels upward. No lingering shield.
use super::patrol::{GroundStrike, Windup};
use super::{LeviathanSession, ProjectileKind, WorldTerrainQuery};
use crate::projectiles::ProjectileSnapshot;

fn incoming(p: ProjectileSnapshot, x: f32, y: f32) -> bool {
    let side = p.x - x;
    p.kind == ProjectileKind::EnemyProjectile
        && p.faction == 1
        && !p.stuck
        && side.abs() <= 3.
        && (p.y - y).abs() <= 1.15
        && side * p.vx < 0.
}

impl LeviathanSession {
    pub(super) fn hushbell(
        &mut self,
        terrain: &WorldTerrainQuery<'_>,
        dx: i32,
        dy: i32,
    ) -> GroundStrike {
        let w = terrain.0;
        if !(-20..=20).contains(&dx)
            || !(-100..=-95).contains(&dy)
            || w.wild.action.guard != 0
            || w.wild.action.crouched
            || !w.grounded_last_tick
            || !self.patrol_footing(terrain)
        {
            return GroundStrike::None;
        }
        let (x, y) = (w.x as f32, w.y as f32);
        let mut mask = 0;
        // Two patrol hands, never a scan of every projectile. A recycled
        // handle, a reflected shot and a bolt behind stone are all misses.
        for read in &mut self.windups {
            let Windup::Released { bolt, .. } = *read else {
                continue;
            };
            let Some(p) = self.projectiles.snapshot(bolt) else {
                continue;
            };
            if incoming(p, x, y)
                && crate::combat::has_terrain_los(x, y, p.x, p.y, terrain)
                && self.projectiles.kill(bolt)
            {
                mask |= if p.x < x { 1 } else { 2 };
                *read = Windup::Idle;
            }
        }
        if mask == 0 {
            GroundStrike::None
        } else {
            GroundStrike::Hushbell(mask)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::genesis::Size;
    use crate::projectiles::{ProjectileSpec, ProjectileWorld2D};
    use crate::vesper_world::{VesperWorld, TILE_AIR, TILE_STONE};
    use crate::worldforge::WorldKey;

    #[test]
    fn hushbell_has_an_inner_edge_and_does_not_swallow_a_return() {
        let mut pool = ProjectileWorld2D::new(8);
        for side in [-1., 1.] {
            let bolt = ProjectileSpec::preset(
                ProjectileKind::EnemyProjectile,
                7,
                1,
                side * 3.,
                1.15,
                -side * 6.,
                0.,
            );
            let h = pool.spawn(bolt).unwrap();
            let mut p = pool.snapshot(h).unwrap();
            assert!(incoming(p, 0., 0.));
            assert!(!incoming(p, -0.01 * side, 0.));
            assert!(!incoming(p, 0., -0.01));
            assert!(!incoming(p, 4. * side, 0.));
            p.faction = 0;
            assert!(!incoming(p, 0., 0.));
            p.faction = 1;
            p.stuck = true;
            assert!(!incoming(p, 0., 0.));
            p.stuck = false;
            p.kind = ProjectileKind::MagicBolt;
            assert!(!incoming(p, 0., 0.));
        }
    }

    #[test]
    fn hushbell_respects_solid_walls_and_reused_slots() {
        let key = WorldKey {
            seed: 142,
            size: Size::Tiny,
            id: [35; 16],
        };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        w.x = 52.5;
        w.y = 1.279;
        w.grounded_last_tick = true;
        for x in 49..=55 {
            w.edits.insert((x, 2), TILE_STONE);
            w.edits.insert((x, 1), TILE_AIR);
            w.edits.insert((x, 0), TILE_AIR);
        }
        let mut s = LeviathanSession::new();
        s.patrol_origin = Some((w.x, w.y));
        s.player_combat.locomotion = super::super::CombatLocomotion::Ground;
        let bolt =
            ProjectileSpec::preset(ProjectileKind::EnemyProjectile, 9, 1, 54.5, 1.279, -6., 0.);
        let old = s.projectiles.spawn(bolt).unwrap();
        s.windups[0] = Windup::Released {
            bolt: old,
            shooter: 9,
        };
        assert!(s.projectiles.kill(old));
        let fresh = s.projectiles.spawn(bolt).unwrap();
        assert_eq!(old.index, fresh.index);
        assert_ne!(old.generation, fresh.generation);
        assert!(matches!(
            s.hushbell(&WorldTerrainQuery(&w), 0, -100),
            GroundStrike::None
        ));
        s.windups[0] = Windup::Released {
            bolt: fresh,
            shooter: 9,
        };
        w.edits.insert((53, 1), TILE_STONE);
        assert!(matches!(
            s.hushbell(&WorldTerrainQuery(&w), 0, -100),
            GroundStrike::None
        ));
        assert!(s.projectiles.snapshot(fresh).is_some());
        w.edits.insert((53, 1), TILE_AIR);
        assert!(matches!(
            s.hushbell(&WorldTerrainQuery(&w), 0, -100),
            GroundStrike::Hushbell(2)
        ));
        assert!(s.projectiles.snapshot(fresh).is_none());
        assert!(matches!(
            s.hushbell(&WorldTerrainQuery(&w), 0, -100),
            GroundStrike::None
        ));
    }
}
