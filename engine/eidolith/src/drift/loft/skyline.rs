// SPDX-License-Identifier: Apache-2.0
//! HOM1 reads the real roof, its occupied loft bays and paid lights. Never
//! project caves, natural cliffs, floating platforms or a removed dwelling.
use super::{bays, Pos, VesperWorld, DECK, WALL};
use crate::vesper_world::{TILE_EARTH, TILE_LUMEN, TILE_MOSS, TILE_STONE};
use crate::worldforge::watershed::COSMO_RIVER;

const WIDTH: usize = 13;
const HEIGHT: usize = 12;
const CENTER: usize = WIDTH / 2;
const LFT1: i32 = 0x4c46_5431;

impl VesperWorld {
    fn surface_cabin_region(&self, (x, y): Pos) -> Option<i32> {
        if (x, y) == self.original_bank()
            || y.abs_diff(self.surface(x)) > 3
            || !self.cabin_ready(x, y)
        {
            return None;
        }
        let region = self.field_region(x, y, self.deep_cell_meta(x, y).biome);
        (1..=8).contains(&region).then_some(region)
    }

    fn loft_boards(&self, home: Pos) -> i32 {
        bays(home)
            .into_iter()
            .filter(|&(u, v)| self.panel(u, v))
            .count() as i32
    }

    fn kite_air(&self, p: Pos) -> bool {
        self.roots.drift.flags(p) & (WALL | DECK) == 0 && self.open_dry(p)
    }

    // Rusk lives on the three lintels themselves, never on a higher
    // decorative gable. A lamp, back wall, platform or flood costs the roost.
    fn rusk_roost(&self, (x, y): Pos, boards: i32) -> bool {
        boards >= 3
            && self.terrain_version() >= COSMO_RIVER
            && self.designated_home() == Some((x, y))
            && (x - 1..=x + 1).all(|u| self.kite_air((u, y - 4)) && self.kite_air((u, y - 5)))
    }

    // Compare the same body cell as wildlife contact. The lower air row
    // includes a traveller standing on the roof. The kite can see along
    // either clear row from the roost lip, never through the eaves or rock.
    fn rusk_reach(&self, (x, y): Pos, (px, py): Pos) -> bool {
        let distance = x.abs_diff(px);
        distance <= 4
            && (y - 5..=y - 4).contains(&py)
            && self.roots.hearth.hp > 0
            && self.wild.hunt.is_none()
            && py < self.surface(px)
            && (2..=distance as i32).all(|i| self.kite_air((x + (px - x).signum() * i, py)))
    }

    // A dive reads the live cabin directly. No page, view distance, stored
    // companion or equipment effect is needed to interrupt a committed hit.
    pub(crate) fn rusk_guard(&self, hero: Pos) -> bool {
        let Some(home) = self.designated_home() else {
            return false;
        };
        self.roots.active
            && self.rusk_reach(home, hero)
            && self.rusk_roost(home, self.loft_boards(home))
            && self.surface_cabin_region(home).is_some()
    }

    pub(crate) fn home_profile(&self) -> [i32; 28] {
        let mut out = [0; 28];
        if !self.roots.active {
            return out;
        }
        let (x, y) = self.home();
        let px = self.x.floor() as i32;
        if x.abs_diff(px) > 128 {
            return out;
        }
        let Some(region) = self.surface_cabin_region((x, y)) else {
            return out;
        };
        // Thirteen ordered slices, at most 156 cells regardless of world
        // edit count. Only the three verified lintels may use natural rock.
        let mut roof = [0u16; WIDTH];
        let mut lamps = [0u16; WIDTH];
        for (i, bits) in roof.iter_mut().enumerate() {
            let col = x + i as i32 - CENTER as i32;
            if i.abs_diff(CENTER) <= 1 {
                *bits |= 1 << 2;
            }
            for (&(_, row), &tile) in self.edits.range((col, y - HEIGHT as i32)..(col, y)) {
                let bit = 1 << (y - row - 1);
                match tile {
                    TILE_EARTH | TILE_STONE | TILE_MOSS => *bits |= bit,
                    TILE_LUMEN => lamps[i] |= bit,
                    _ => {}
                }
            }
        }
        // Profile the connected roofline, allowing diagonal gables and
        // arch windows. Disconnected decoration does not invent a tower.
        let mut seen = [0u16; WIDTH];
        let mut queue = [0u8; WIDTH * HEIGHT];
        let mut count = 1;
        seen[CENTER] = 1 << 2;
        queue[0] = (CENTER * HEIGHT + 2) as u8;
        let mut head = 0;
        while head < count {
            let at = usize::from(queue[head]);
            head += 1;
            let (i, j) = (at / HEIGHT, at % HEIGHT);
            let band = (7u16 << j) >> 1;
            for n in i.saturating_sub(1)..=(i + 1).min(WIDTH - 1) {
                let mut fresh = band & roof[n] & !seen[n];
                seen[n] |= fresh;
                while fresh != 0 {
                    queue[count] = (n * HEIGHT + fresh.trailing_zeros() as usize) as u8;
                    count += 1;
                    fresh &= fresh - 1;
                }
            }
        }
        out[0] = 0x484f4d31;
        out[1] = x;
        out[2] = y;
        out[3] = region;
        out[4] = self.loft_boards((x, y));
        for i in 0..WIDTH {
            let adjacent = seen[i.saturating_sub(1)] | seen[i] | seen[(i + 1).min(WIDTH - 1)];
            let lit = lamps[i] & (adjacent | (adjacent >> 1) | (adjacent << 1));
            out[5 + i] =
                (16 - seen[i].leading_zeros()) as i32 | (((16 - lit.leading_zeros()) as i32) << 4);
        }
        self.bankwatch_profile((x, y), &mut out);
        if x.abs_diff(px) <= 32
            && y.abs_diff(self.depth_floor()) <= 12
            && self.rusk_roost((x, y), out[4])
        {
            out[21] = LFT1;
            out[22] = i32::from(self.rusk_reach((x, y), (px, self.y.floor() as i32)));
        }
        out
    }
}
