// SPDX-License-Identifier: Apache-2.0
//! Velvetdeep. The lamp feeds a wild host from one side. Its canopy
//! grows into the empty gallery on the other. No planted or regrown
//! stem, borrowed glow, or player-excavated room can grow a second one.
use super::{Root, Stem, VesperWorld, ANCIENT, COSMO_RIVER, LACEWING, LEFT, LIT, MATURE, SPENT};
use crate::{genesis::Matter, vesper_world::TILE_LUMEN};

const VEL1: i32 = 0x5645_4c31;
const LOOM: i32 = 0x4c4f_4f4d;
const WIDTH: i32 = 6;
const HEIGHT: i32 = 10;

struct Canopy {
    host: i32,
    floor: i32,
    side: i32,
    top: i32,
    zone: i32,
    species: u8,
}

impl VesperWorld {
    fn velvetdeep_field(&self) -> bool {
        self.lamp_count > 0
            && self.terrain_version() >= COSMO_RIVER
            && self.roots.hearth.hp > 0
            && !self.road.down()
            && self.wild.hunt.is_none()
            && self.bell.view.site.is_none()
    }

    // This is the only place that decides whether the shelter exists.
    // Both the focus tick and the drawing read the same six live columns.
    fn velvetdeep_host(&self, lamp: i32, floor: i32, side: i32) -> Option<Canopy> {
        let host = lamp + side;
        let root = (host, floor);
        if !self.is_placed_lumen(lamp, floor - 1)
            || self.roots.grove.stems.contains_key(&root)
            || floor <= self.surface(host) + 8
        {
            return None;
        }
        let (at, tree) = self.stem_near(host, floor)?;
        if at != root || !matches!(tree.stage, MATURE | ANCIENT) || tree.hp != tree.limit() {
            return None;
        }
        let light = self.sporelight(root, tree);
        if light & (LIT | LACEWING) != LIT || (light & LEFT != 0) != (side > 0) {
            return None;
        }
        let natural_air = |x, y| {
            self.continental_cell(x, y)
                .is_some_and(|c| c.matter == Matter::Air)
        };
        let clear = |x, y| !self.flowing(x, y) && !self.panel(x, y) && !self.has_platform(x, y);
        if !natural_air(lamp, floor - 1) || !clear(lamp, floor - 1) {
            return None;
        }
        let left = host.min(lamp + WIDTH * side);
        let columns = left..left + WIDTH;
        // As on the pithead, a fleck in solid geological Lumen is
        // footing. A light placed in an excavated hole never is.
        if !(0..=WIDTH).all(|i| {
            let x = lamp + i * side;
            !self.edits.contains_key(&(x, floor))
                && (self.load_bearing(x, floor)
                    || (self.tile(x, floor) == TILE_LUMEN && !self.flowing(x, floor)))
        }) {
            return None;
        }
        // A warm C4 plane can prove natural air, never the live overlays.
        // Only an original low ceiling shortens the crown. Building through
        // any of its occupied rows extinguishes it instead of moving it.
        let mut height = HEIGHT;
        if !self.view_proves_air(left, floor - HEIGHT, HEIGHT as usize) {
            height = (1..=HEIGHT)
                .take_while(|rise| columns.clone().all(|x| natural_air(x, floor - rise)))
                .count() as i32;
            if height < 8 {
                return None;
            }
        }
        let top = floor - height;
        for x in columns {
            if self.edits.range((x, top)..(x, floor)).next().is_some()
                || !(top..floor).all(|y| clear(x, y))
            {
                return None;
            }
        }
        Some(Canopy {
            host,
            floor,
            side,
            top,
            zone: (light >> 16) & 3,
            species: tree.species,
        })
    }

    // Twelve possible lamp sockets on the hero's actual standing row.
    // Overlapping crowns cannot stack. Prefer the nearest host, then west.
    fn velvetdeep_here(&self) -> Option<Canopy> {
        if self.wild.action.riding || self.wild.action.anchor.is_some() || !self.is_grounded() {
            return None;
        }
        let (x, floor) = self.grove_foot();
        for distance in 1..=WIDTH {
            for side in [1, -1] {
                if let Some(c) = self.velvetdeep_host(x - distance * side, floor, side) {
                    return Some(c);
                }
            }
        }
        None
    }

    pub(crate) fn velvetdeep_active(&self) -> bool {
        self.velvetdeep_field() && self.velvetdeep_here().is_some()
    }

    // A cut on the Lacewing's bank can draw on the living host across
    // the aisle. A spent root must still match its native ledge and
    // species. Keeping it tended never restores its one wild bracket.
    pub(in crate::grove) fn velvetdeep_nurses(&self, p @ (x, y): Root, t: Stem) -> bool {
        if !self.velvetdeep_field() {
            return false;
        }
        let light = self.sporelight(p, t);
        if light & (LACEWING | SPENT) == 0 {
            return false;
        }
        let zone = light & (3 << 16);
        [1, -1].into_iter().any(|d| {
            self.lacewing_lane(x, y, d, zone) && self.velvetdeep_host(x + 4 * d, y, -d).is_some()
        })
    }

    // Follow the actual lamp, not a cursor or interpolated pose. The
    // wider search runs only for page 126. Keep the field bonus above
    // independent of the scenery budget, even in a crowded player base.
    fn velvetdeep_nearby(&self) -> Option<Canopy> {
        let (x, floor) = self.grove_foot();
        if floor < self.surface(x) + 4 {
            return None;
        }
        let mut budget = 8;
        for radius in 0..=32 {
            let pair = [x - radius, x + radius];
            for &lamp in &pair[..if radius == 0 { 1 } else { 2 }] {
                for (&(_, row), &tile) in self.edits.range((lamp, floor - 5)..=(lamp, floor + 7)) {
                    if tile != TILE_LUMEN {
                        continue;
                    }
                    for side in [-1, 1] {
                        if let Some(c) = self.velvetdeep_host(lamp, row + 1, side) {
                            return Some(c);
                        }
                    }
                    budget -= 1;
                    if budget == 0 {
                        return None;
                    }
                }
            }
        }
        None
    }

    // A thread is reachable only as the boots rise through the low
    // gills. A second kick naturally clears that layer before the next
    // apex. No stored charge, alternate gravity or fall reset.
    fn touches_silk(&self, c: &Canopy) -> bool {
        let offset = (self.x.floor() as i32 - c.host) * c.side;
        let height = f64::from(c.floor) - (self.y + 0.72);
        (0..WIDTH).contains(&offset) && (1.50..=2.50).contains(&height)
    }

    fn silk_ascent(&self) -> bool {
        let a = &self.wild.action;
        (-0.18..0.).contains(&self.vy)
            && !self.jump_held
            && !self.grounded_last_tick
            && !self.winding
            && self.lift_ticks == 0
            && !self.gliding
            && !a.riding
            && !a.crouched
            && !a.down_held
            && a.guard == 0
            && a.anchor.is_none()
            && !a.dodge.evading()
            && !self.is_grounded()
    }

    pub(crate) fn loomwood_ready(&self) -> bool {
        self.velvetdeep_field()
            && self.silk_ascent()
            && self.velvetdeep_nearby().is_some_and(|c| self.touches_silk(&c))
    }

    pub(crate) fn velvetdeep_frame(&self, page: &mut [i32; 28]) {
        if !self.velvetdeep_field() {
            return;
        }
        let here = self.velvetdeep_here();
        let active = here.is_some() && !self.starwell_active();
        let Some(c) = here.or_else(|| self.velvetdeep_nearby()) else {
            return;
        };
        page[15..].copy_from_slice(&[
            VEL1,
            c.host,
            c.floor,
            c.side,
            c.host + (WIDTH - 1) * c.side,
            c.top,
            c.top + 2,
            c.host - c.side,
            c.floor - 1,
            c.zone,
            i32::from(c.species),
            self.clock_ticks.rem_euclid(240) as i32,
            if !active && self.silk_ascent() && self.touches_silk(&c) {
                LOOM
            } else {
                i32::from(active)
            },
        ]);
    }
}
