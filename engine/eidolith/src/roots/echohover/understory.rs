// SPDX-License-Identifier: Apache-2.0
//! Understory. Natural pockets below a one-block breach. A lamp on the
//! outside shelf feeds the gills and softens the adjoining stone only.
use super::{CanonicalMaterial, VesperWorld, COSMO_RIVER, TILE_AIR, TILE_LUMEN};

#[cfg(test)]
mod tests;

const UND1: i32 = 0x554e_4431;

struct Pocket {
    dir: i32,
    depth: i32,
    lit: bool,
    variant: i32,
}

impl VesperWorld {
    // Cheap rejection first. An unbroken roof or a built chute never
    // requires the survey of the surrounding walls.
    fn understory(&self, x: i32, floor: i32) -> Option<Pocket> {
        if !self.roots.active
            || self.terrain_version() < COSMO_RIVER
            || self.roots.hearth.hp <= 0
            || self.road.down()
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || self.sky_duel()
        {
            return None;
        }
        let roof = (4..=6)
            .map(|n| floor - n)
            .find(|&y| self.edits.get(&(x, y)) == Some(&TILE_AIR))?;
        // Keep the Echohover lamp alcoves and both Belfry landings clear.
        if roof < self.surface(x) + 8
            || self.virgin_mineral(x, roof) != CanonicalMaterial::Stone
            || !self.echo_rock(x, floor)
            || !self.echo_clear(x, roof)
            || !self.echo_clear(x, roof - 1)
            || !(roof + 1..floor)
                .all(|row| !self.edits.contains_key(&(x, row)) && self.echo_clear(x, row))
            || [-2, -1, 1, 2]
                .into_iter()
                .any(|n| self.edits.contains_key(&(x + n, roof - 1)))
        {
            return None;
        }
        let variant = ((self.seed as u64 ^ (x as u64).rotate_left(1) ^ floor as u64) & 3) as i32;
        let home = if variant & 1 == 0 { -1 } else { 1 };
        let mut dim = None;
        for dir in [home, -home] {
            let lamp = x + 2 * dir;
            let lit = self.is_placed_lumen(lamp, floor - 1);
            if !lit && dim.is_some() {
                continue;
            }
            if self.virgin_mineral(x + dir, floor) != CanonicalMaterial::Stone
                || ![x + dir, lamp].into_iter().all(|u| {
                    self.echo_rock(u, floor)
                        && self.echo_rock(u, roof)
                        && (roof + 1..floor).all(|row| {
                            if lit && u == lamp && row == floor - 1 {
                                !self.has_platform(u, row)
                                    && !self.panel(u, row)
                                    && !self.flowing(u, row)
                                    && !self.generated_water(u, row)
                                    && self.natural(u, row) == TILE_AIR
                            } else {
                                !self.edits.contains_key(&(u, row)) && self.echo_clear(u, row)
                            }
                        })
                })
            {
                continue;
            }
            let pocket = Pocket {
                dir,
                depth: floor - roof - 1,
                lit,
                variant,
            };
            if lit {
                return Some(pocket);
            }
            dim = Some(pocket);
        }
        dim
    }

    pub(crate) fn understory_assists(&self, x: i32, y: i32, mat: CanonicalMaterial) -> bool {
        let center = self.x.floor() as i32;
        mat == CanonicalMaterial::Stone
            && self.lamp_count > 0
            && x.abs_diff(center) == 1
            && (self.y + 0.72).round() as i32 == y
            && self.is_grounded()
            && !self.wading_at_feet()
            && self.edits.get(&(center + 2 * (x - center), y - 1)) == Some(&TILE_LUMEN)
            && self
                .understory(center, y)
                .is_some_and(|p| p.lit && x == center + p.dir)
    }

    pub(in crate::roots) fn understory_frame(&self, page: &mut [i32; 28]) {
        if page[15] != 0 {
            return;
        }
        let x = self.x.floor() as i32;
        let y = (self.y + 0.72).round() as i32;
        // Keep the rooted picture fixed when the player leaves the landing.
        // At most nine map ranges, each bounded to eight cells. The floor
        // remains visible while jumping and when stepping onto the lamp.
        if self
            .edits
            .range((x - 4, i32::MIN)..=(x + 4, i32::MAX))
            .next()
            .is_none()
        {
            return;
        }
        for offset in [0, -1, 1, -2, 2, -3, 3, -4, 4] {
            let col = x + offset;
            let Some((&(_, roof), _)) = self
                .edits
                .range((col, y - 7)..=(col, y))
                .rev()
                .find(|&(_, v)| *v == TILE_AIR)
            else {
                continue;
            };
            let Some((floor, p)) = (4..=6)
                .filter_map(|n| {
                    let bottom = roof + n;
                    if bottom < y - 1 || bottom > y + 4 || self.tile(col, bottom) == TILE_AIR {
                        return None;
                    }
                    self.understory(col, bottom).map(|p| (bottom, p))
                })
                .next()
            else {
                continue;
            };
            page[15..].copy_from_slice(&[
                UND1,
                col,
                floor,
                p.dir,
                p.depth,
                i32::from(p.lit),
                self.clock_ticks.rem_euclid(240) as i32,
                p.variant,
                0,
                0,
                0,
                0,
                0,
            ]);
            return;
        }
    }
}
