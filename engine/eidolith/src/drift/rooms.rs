// SPDX-License-Identifier: Apache-2.0
//! ROM1 inspects the connected space around the Surveyor, never an authored
//! outline. There is no permanent tenant, extra item or building journal.
//! A room may lose services; it can never forbid an edit.
use super::*;
use crate::worldforge::watershed::{COSMO_RIVER, UNIFIED};
#[cfg(test)]
mod tests;

const ROM1: i32 = 0x524f4d31;
const GROUND: i32 = 1;
const OPEN: i32 = 2;
const BACK: i32 = 4;
const ENTRY: i32 = 8;
const LIGHT: i32 = 16;
const FIT: i32 = 32;
const DANGER: i32 = 64;
const SPACE: i32 = 128;
const LIMIT_REACHED: i32 = 256;

// A work budget for one connected interior, independent of building size.
// A doorway terminates the search even when the next room is also occupied.
const CELLS: usize = 512;

fn residents(boards: i32) -> i32 {
    match boards {
        0 => 0,
        1 => 1,
        2..=3 => 3,
        _ => 7,
    }
}

impl VesperWorld {
    // An open, two-high threshold with a paid upper transom and a solid
    // lintel. Both sides need a safe level approach. An unmarked gap is
    // just a hole, and a doorway is never counted as a furnished bay.
    fn threshold(&self, x: i32, row: i32) -> Option<Pos> {
        let y = if self.panel(x, row) {
            row + 2
        } else if self.panel(x, row - 1) {
            row + 1
        } else {
            return None;
        };
        (!self.panel(x, y - 1)
            && self.covered(x, y)
            && (x - 1..=x + 1).all(|u| {
                self.dry_bay(u, y)
                    && !self.shifting_floor(u, y)
                    && !self.room_lava(u, y - 1)
                    && !self.room_lava(u, y - 2)
            }))
        .then_some((x, y))
    }

    fn room_lava(&self, x: i32, y: i32) -> bool {
        self.continental_cell(x, y)
            .is_some_and(|c| c.matter == Matter::Lava)
    }

    // Market and commission queries never flood-fill an arbitrary wild
    // landscape. Both a paid back panel and a real lamp are prerequisites.
    pub(crate) fn room_fittings(&self) -> Option<i32> {
        if self.lamp_count == 0 || !self.panel(self.x.floor() as i32, self.depth_floor() - 1) {
            return None;
        }
        let p = self.room_page();
        (p[1] == 1).then_some(p[4])
    }

    // [1] 0 needs work, 1 freeform stall, 2 original home. [2] problems,
    // [3] Wick/Ivy/Bran bits, [4] fittings, [5..10] area, usable bays,
    // backed bays, entrances, lights. [10..12] current floor address.
    pub(crate) fn room_page(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if !matches!(self.terrain_version(), COSMO_RIVER | UNIFIED) {
            return p;
        }
        let (x, y) = (self.x.floor() as i32, self.depth_floor());
        p[0] = ROM1;
        p[10] = x;
        p[11] = y;
        if self.at_home_stall() {
            let mut loft = [0; 28];
            self.loft_frame(&mut loft);
            if loft[13] == 1 {
                p[1] = 2;
                p[3] = residents(loft[9]);
                p[4] = loft[9];
            } else {
                p[2] = DANGER;
            }
            return p;
        }
        if !self.is_grounded() || !self.dry_bay(x, y) || self.threshold(x, y - 1).is_some() {
            p[2] |= GROUND;
        }
        if self.roots.hearth.hp <= 0
            || self.roots.drift.burial > 0
            || self.qa_force_reject_edits
            || self.bell.view.site.is_some()
            || self.wild.hunt.is_some()
            || self.shifting_floor(x, y)
            || !self.open_dry((x, y - 1))
            || !self.open_dry((x, y - 2))
        {
            p[2] |= DANGER;
        }
        if p[2] != 0 {
            return p;
        }

        // Explore the actual four-connected cavity. A fixture emits light
        // but never plugs a hole in a roof. Ores do not count as fixtures.
        let mut cells = vec![(x, y - 1)];
        let mut seen = BTreeSet::from([(x, y - 1)]);
        let mut air = BTreeSet::new();
        let mut doors = BTreeSet::new();
        let mut head = 0;
        while head < cells.len() {
            let (a, b) = cells[head];
            head += 1;
            if self.wet((a, b)) || self.room_lava(a, b) {
                p[2] |= DANGER;
            }
            if self.is_placed_lumen(a, b) {
                p[9] += 1;
            } else {
                air.insert((a, b));
            }
            for q @ (u, v) in [(a, b - 1), (a - 1, b), (a + 1, b), (a, b + 1)] {
                if !seen.insert(q) {
                    continue;
                }
                if !self.editable(u, v) {
                    p[2] |= OPEN;
                    return p;
                }
                let t = self.tile(u, v);
                if t == TILE_AIR {
                    if let Some(door) = self.threshold(u, v) {
                        doors.insert(door);
                        continue;
                    }
                } else if t != TILE_LUMEN || !self.is_placed_lumen(u, v) {
                    if self.shifting_floor(u, v) || (self.sand(q) && !self.pinned(q)) {
                        p[2] |= DANGER;
                    }
                    continue;
                }
                if cells.len() == CELLS {
                    p[2] = OPEN | LIMIT_REACHED;
                    p[5] = CELLS as i32;
                    return p;
                }
                cells.push(q);
            }
        }
        p[5] = cells.len() as i32;

        // A light shaft or one-cell crawlspace cannot lend another room
        // its door or furniture. Count only bays the actor can walk to,
        // including one-tile risers with enough clearance for the step.
        let mut bays = vec![(x, y)];
        let mut reached = BTreeSet::from([(x, y)]);
        head = 0;
        while head < bays.len() {
            let (a, b) = bays[head];
            head += 1;
            if self.panel(a, b - 1) {
                p[7] += 1;
                if self.panel(a, b - 2) {
                    p[4] = (p[4] + 1).min(6);
                }
            }
            for u in [a - 1, a + 1] {
                if doors.remove(&(u, b)) {
                    p[8] += 1;
                }
                for v in [b, b - 1, b + 1] {
                    if reached.contains(&(u, v))
                        || !air.contains(&(u, v - 1))
                        || !air.contains(&(u, v - 2))
                        || !self.load_bearing(u, v)
                        || (v < b && !air.contains(&(a, b - 3)))
                        || (v > b && !air.contains(&(u, v - 3)))
                    {
                        continue;
                    }
                    reached.insert((u, v));
                    bays.push((u, v));
                }
            }
        }
        p[6] = bays.len() as i32;
        for (missing, flag) in [
            (p[6] < 3, SPACE),
            (p[7] != p[6], BACK),
            (p[4] == 0, FIT),
            (p[8] == 0, ENTRY),
            (p[9] == 0, LIGHT),
        ] {
            if missing {
                p[2] |= flag;
            }
        }
        if p[2] == 0 {
            p[1] = 1;
            p[3] = residents(p[4]);
        }
        p
    }
}
