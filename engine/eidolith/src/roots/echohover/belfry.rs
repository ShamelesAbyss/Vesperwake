// SPDX-License-Identifier: Apache-2.0
//! Facing lamp perches over a mined Echohover plug make an exit.
//! No stored marker, velocity override in flight or second collision path.
use super::{CanonicalMaterial, VesperWorld, COSMO_RIVER, TILE_AIR, TILE_LUMEN};

const BFL1: i32 = 0x4246_4c31;

impl VesperWorld {
    fn belfry_gate(&self) -> bool {
        self.lamp_count >= 2
            && self.roots.active
            && self.terrain_version() >= COSMO_RIVER
            && self.roots.hearth.hp > 0
            && !self.road.down()
            && self.wild.hunt.is_none()
            && self.bell.view.site.is_none()
            && !self.sky_duel()
    }

    fn belfry_stance(&self, x: i32) -> bool {
        let a = &self.wild.action;
        (self.x - (f64::from(x) + 0.5)).abs() <= 0.16
            && self.is_grounded()
            && !self.wading_at_feet()
            && self.lift_ticks == 0
            && !self.jump_held
            && !self.winding
            && !self.gliding
            && !a.crouched
            && !a.riding
            && !a.down_held
            && a.guard == 0
            && a.anchor.is_none()
            && !a.dodge.evading()
            && a.dodge.stride().is_none()
            && self.rod_pose() == 0
    }

    fn belfry_lip(&self, x: i32, floor: i32) -> Option<i32> {
        // At most two short edit lookups per column in the common case.
        // Require an actual cut through the original stone, dry air below
        // and natural load-bearing lips on both sides of a person-wide gap.
        for depth in [4, 3] {
            let y = floor - depth;
            if self.edits.get(&(x, y)) != Some(&TILE_AIR)
                || self.edits.get(&(x - 2, y - 1)) != Some(&TILE_LUMEN)
                || self.edits.get(&(x + 2, y - 1)) != Some(&TILE_LUMEN)
            {
                continue;
            }
            if y < self.surface(x) + 8
                || self.virgin_mineral(x, y) != CanonicalMaterial::Stone
                || self.generated_water(x, y - 1)
                || !(y - 2..floor).all(|v| self.echo_clear(x, v))
                || !(x - 2..=x + 2).all(|u| {
                    self.echo_rock(u, floor)
                        && (y + 1..floor)
                            .all(|v| !self.edits.contains_key(&(u, v)) && self.echo_clear(u, v))
                })
            {
                continue;
            }
            if [-1, 1].into_iter().all(|d| {
                let lamp = x + 2 * d;
                self.is_placed_lumen(lamp, y - 1)
                    && !self.flowing(lamp, y - 1)
                    && !self.panel(lamp, y - 1)
                    && !self.has_platform(lamp, y - 1)
                    && self.echo_rock(lamp, y)
                    && self.echo_rock(x + d, y)
                    && self.echo_clear(x + d, y - 1)
                    && self.echo_clear(x + d, y - 2)
            }) {
                return Some(y);
            }
        }
        None
    }

    pub(crate) fn belfry_ready(&self) -> bool {
        let x = self.x.floor() as i32;
        self.belfry_gate()
            && self.belfry_stance(x)
            && self.belfry_lip(x, (self.y + 0.72).round() as i32).is_some()
    }

    pub(in crate::roots) fn belfry_frame(&self, page: &mut [i32; 28]) {
        if page[15] != 0 || !self.belfry_gate() || !self.is_grounded() {
            return;
        }
        let floor = (self.y + 0.72).round() as i32;
        for offset in [0, -1, 1, -2, 2] {
            let x = self.x.floor() as i32 + offset;
            if let Some(lip) = self.belfry_lip(x, floor) {
                page[15..].copy_from_slice(&[
                    BFL1,
                    x,
                    lip,
                    floor,
                    x - 2,
                    x + 2,
                    lip - 1,
                    self.clock_ticks.rem_euclid(240) as i32,
                    i32::from(self.belfry_stance(x)),
                    0,
                    0,
                    0,
                    0,
                ]);
                return;
            }
        }
    }
}
