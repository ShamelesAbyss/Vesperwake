// SPDX-License-Identifier: Apache-2.0
//! The shelter beside a watch is a survey of its natural apron. Its only
//! durable state is the existing patrol ledger and what the player built.
use super::{Matter, Site, VesperWorld, TILE_AIR};
use crate::{
    vesper_world::{TILE_EARTH, TILE_MOSS, TILE_STONE},
    worldforge::watershed::UNIFIED,
};

const GAT1: i32 = 0x47415431;
const COMPLETE: i32 = 0x1ff;

impl VesperWorld {
    // Resolve at most two candidates when the watch is first surveyed. Never
    // follow edits, a fresh opening in the grove, or a change of water depth.
    pub(super) fn gatehouse_hand(&self, x: i32, y: i32) -> i32 {
        if self.terrain_version() != UNIFIED {
            return 0;
        }
        let Some(atlas) = self
            .world_plan()
            .and_then(|p| p.watershed.as_ref()?.atlas.as_ref())
        else {
            return 0;
        };
        // Prefer the uphill side, leaving the outlook open on a cliff.
        let hand = if self.surface(x - 5) < self.surface(x + 5) {
            -1
        } else {
            1
        };
        for side in [hand, -hand] {
            let c = x + 3 * side;
            if atlas.places.iter().any(|&(a, _)| a.abs_diff(c) <= 6) {
                continue;
            }
            if (c - 1..=c + 1).all(|i| {
                self.surface(i) == y
                    && !self.root_owner(i)
                    && matches!(self.natural(i, y), TILE_EARTH | TILE_MOSS | TILE_STONE)
                    && self
                        .continental_cell(i, y)
                        .is_some_and(|cell| cell.matter != Matter::Sand)
                    && (0..=3).all(|h| !self.ruin_reserved((i, y - h)))
                    && (1..=3).all(|h| {
                        self.editable(i, y - h)
                            && self.natural(i, y - h) == TILE_AIR
                            && self
                                .continental_cell(i, y - h)
                                .is_some_and(|cell| cell.matter == Matter::Air)
                    })
            }) {
                return side;
            }
        }
        0
    }

    fn gatehouse_row(&self, site: Site) -> Option<[i32; 8]> {
        let c = site.x + 3 * site.hand;
        // The vault survey consults the watch. Only ask once that survey's
        // watch has resolved, never while initialising the watch itself.
        if site.hand == 0 || (c - 1..=c + 1).any(|i| self.vault_mouth(i)) {
            return None;
        }
        let y = site.floor;
        let mut mask = 0;
        let mut faults = if site.intact(self) { 0 } else { 8 };
        // Bottom row first, always west to east even on a west-facing
        // terrace. Report obstructed fittings independently of ownership.
        for i in 0..3 {
            let x = c - 1 + i;
            if !self.load_bearing(x, y) {
                faults |= 1;
            }
            for h in 1..=2 {
                if self.panel(x, y - h) {
                    mask |= 1 << (i + 3 * (h - 1));
                }
                if !self.open_dry((x, y - h)) {
                    faults |= 2;
                }
            }
            if self.edits.get(&(x, y - 3)) == Some(&TILE_STONE) && self.load_bearing(x, y - 3) {
                mask |= 1 << (i + 6);
            } else if !self.open_dry((x, y - 3)) {
                faults |= 4;
            }
        }
        let stage = self.watch_stage(site);
        let status = if stage != 2 {
            0
        } else if faults != 0 || mask != COMPLETE {
            1
        } else if c.abs_diff(self.x.floor() as i32) > 1
            || (self.y + 0.72 - f64::from(y)).abs() > 0.6
            || !self.hearth_reach((c, y - 1))
        {
            2
        } else if self.kiln_safe() {
            3
        } else {
            4
        };
        Some([site.x, y, site.hand, site.kind, stage, mask, faults, status])
    }

    pub(super) fn inside_gatehouse(&self, site: Site) -> bool {
        site.hand != 0
            && (site.x + 3 * site.hand).abs_diff(self.x.floor() as i32) <= 1
            && self.gatehouse_row(site).is_some_and(|row| row[7] >= 3)
    }

    // Even the shortest sector has ten columns between the watch and
    // its boundary. Both doors and their five-step approaches fit inside.
    pub(crate) fn gatehouse_door(&self, x: i32, row: i32) -> Option<i32> {
        let lights = &self.roots.hearth.lights.0;
        if lights.is_empty() || self.terrain_version() != UNIFIED {
            return None;
        }
        let key = x.div_euclid(self.watch_span());
        lights.binary_search(&(key as i16)).ok()?;
        let site = self.watch_site(key)?;
        if site.hand == 0 || row != site.floor - 1 {
            return None;
        }
        let c = site.x + 3 * site.hand;
        let door = x.clamp(c - 1, c + 1);
        (door.abs_diff(x) <= 5 && self.gatehouse_row(site)?[7] >= 2).then_some(door)
    }

    // Home is the existing Camp designation. Removal of a single panel,
    // pier or roof stone cancels the benefit before the next world pulse.
    fn guild_home(&self, row: &[i32; 8]) -> bool {
        row[7] >= 2 && self.home() == (row[0] + 3 * row[2], row[1])
            && self.home() != self.original_bank()
    }

    pub(crate) fn sheltered_at_watch(&self, col: i32, foot: i32) -> bool {
        if self.terrain_version() != UNIFIED || self.roots.hearth.lights.0.is_empty() {
            return false;
        }
        let home = self.home();
        if home.0.abs_diff(col) > 1 || home.1 != foot {
            return false;
        }
        self.watch_site(home.0.div_euclid(self.watch_span()))
            .and_then(|site| self.gatehouse_row(site))
            .is_some_and(|row| row[7] == 3 && self.guild_home(&row))
    }

    pub(crate) fn gatehouse_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if self.terrain_version() != UNIFIED {
            return p;
        }
        p[0] = GAT1;
        let center = (self.x.floor() as i32).div_euclid(self.watch_span());
        for key in center - 1..=center + 1 {
            let Some(site) = self.watch_site(key) else {
                continue;
            };
            if (self.x - f64::from(site.x) - 0.5).abs() > 76.
                || (self.y - f64::from(site.floor)).abs() > 50.
            {
                continue;
            }
            if let Some(row) = self.gatehouse_row(site) {
                let start = 2 + 8 * p[1] as usize;
                p[start..start + 8].copy_from_slice(&row);
                // GAT1[26] uses the visible row index, never the sector ID.
                if self.guild_home(&row) {
                    p[26] |= 1 << p[1];
                }
                p[1] += 1;
            }
        }
        p
    }
}

#[cfg(test)]
mod tests;
