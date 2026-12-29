// SPDX-License-Identifier: Apache-2.0
//! Echohover. A bat roosts on real overhead stone and points at one
//! pick stroke into an intact, dry lower gallery. No remembered markers.
use super::VesperWorld;
use crate::{
    materials::CanonicalMaterial,
    vesper_world::{MAX_EDITS, TILE_AIR, TILE_LUMEN},
    worldforge::watershed::COSMO_RIVER,
};

mod belfry;
mod understory;

const ECH1: i32 = 0x4543_4831;

#[cfg(test)]
mod tests;

impl VesperWorld {
    fn echo_clear(&self, x: i32, y: i32) -> bool {
        self.open_dry((x, y)) && !self.panel(x, y) && !self.has_platform(x, y)
    }

    fn echo_rock(&self, x: i32, y: i32) -> bool {
        !self.edits.contains_key(&(x, y))
            && self.load_bearing(x, y)
            && !self.has_platform(x, y)
            && !self.panel(x, y)
    }

    // Stop at the first actual ceiling. Placing a slab in midair cannot
    // create a perch. The entire dive starts with three clear rows.
    fn echo_roof(&self, x: i32, floor: i32) -> Option<i32> {
        for y in (floor - 11..floor - 3).rev() {
            if self.echo_clear(x, y) {
                continue;
            }
            return self.echo_rock(x, y).then_some(y + 1);
        }
        None
    }

    fn echo_ledge(&self, x: i32, floor: i32, side: i32) -> Option<(i32, i32)> {
        // No ore, buried deposits, replaced masonry or artificial cavity.
        // A generated wet cell over the plug could release a new basin.
        if self.tile(x, floor + 1) != TILE_AIR
            || self.virgin_mineral(x, floor) != CanonicalMaterial::Stone
            || self.generated_water(x, floor - 1)
            || !self.mineable_material(x, floor)
            || !self.editable(x, floor)
        {
            return None;
        }
        let air = |u, v| !self.edits.contains_key(&(u, v)) && self.echo_clear(u, v);
        let landing = (floor + 1..=floor + 8).find(|&y| !air(x, y))?;
        if landing < floor + 3 || !self.echo_rock(x, landing) {
            return None;
        }
        // The two-cell walk away from the landing must clear the full
        // standing body. Prefer the side away from the entrance lamp.
        [side, -side]
            .into_iter()
            .find(|&d| {
                (1..=2).all(|n| {
                    let u = x + n * d;
                    self.echo_rock(u, landing) && air(u, landing - 1) && air(u, landing - 2)
                })
            })
            .map(|d| (landing, d))
    }

    fn echo_route(&self, lamp: i32, floor: i32, side: i32) -> Option<[i32; 13]> {
        let roost = lamp + side;
        let ceiling = self.echo_roof(roost, floor)?;
        for distance in 1..=4 {
            let x = lamp + side * distance;
            if !self.echo_rock(x, floor) || !(1..=3).all(|h| self.echo_clear(x, floor - h)) {
                break;
            }
            if distance < 2 || floor < self.surface(x) + 8 {
                continue;
            }
            if let Some((landing, exit)) = self.echo_ledge(x, floor, side) {
                let hero = self.x.floor() as i32;
                let ready = (1..=distance).contains(&((hero - lamp) * side))
                    && (self.y + 0.72).round() as i32 == floor
                    && self.is_grounded()
                    && !self.wild.action.riding
                    && self.wild.action.anchor.is_none()
                    && self.reachable(x, floor);
                return Some([
                    ECH1,
                    x,
                    floor,
                    side,
                    lamp,
                    floor - 1,
                    landing,
                    exit,
                    x + 2 * exit,
                    ceiling,
                    0,
                    self.clock_ticks.rem_euclid(240) as i32,
                    i32::from(ready),
                ]);
            }
        }
        None
    }

    // Page 126 only. One local projection and at most four lamps, even
    // in a decorated settlement. The previous canopy owns this lane first.
    pub(super) fn echohover_frame(&self, page: &mut [i32; 28]) {
        if page[15] != 0
            || self.lamp_count == 0
            || self.terrain_version() < COSMO_RIVER
            || self.roots.hearth.hp <= 0
            || self.road.down()
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || self.edits.len() >= MAX_EDITS
        {
            return;
        }
        let x = self.x.floor() as i32;
        let floor = (self.y + 0.72).round() as i32;
        if floor < self.surface(x) + 3 {
            return;
        }
        let mut budget = 4;
        for radius in 0..=18 {
            let pair = [x - radius, x + radius];
            for &lamp in &pair[..if radius == 0 { 1 } else { 2 }] {
                for (&(_, row), &tile) in self.edits.range((lamp, floor - 6)..=(lamp, floor + 4)) {
                    if tile != TILE_LUMEN {
                        continue;
                    }
                    if self.is_placed_lumen(lamp, row)
                        && !self.flowing(lamp, row)
                        && !self.panel(lamp, row)
                        && !self.has_platform(lamp, row)
                        && self.echo_rock(lamp, row + 1)
                    {
                        for side in [-1, 1] {
                            if let Some(route) = self.echo_route(lamp, row + 1, side) {
                                page[15..].copy_from_slice(&route);
                                return;
                            }
                        }
                    }
                    budget -= 1;
                    if budget == 0 {
                        return;
                    }
                }
            }
        }
    }
}
