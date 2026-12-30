// SPDX-License-Identifier: Apache-2.0
//! HOM1 reads the real roof, its occupied loft bays and paid lights. Never
//! project caves, natural cliffs, floating platforms or a removed dwelling.
use super::{bays, VesperWorld};
use crate::vesper_world::{TILE_EARTH, TILE_LUMEN, TILE_MOSS, TILE_STONE};

const WIDTH: usize = 13;
const HEIGHT: usize = 12;
const CENTER: usize = WIDTH / 2;

impl VesperWorld {
    pub(crate) fn home_profile(&self) -> [i32; 28] {
        let mut out = [0; 28];
        if !self.roots.active {
            return out;
        }
        let (x, y) = self.home();
        if x.abs_diff(self.x.floor() as i32) > 128
            || (x, y) == self.original_bank()
            || y.abs_diff(self.surface(x)) > 3
            || !self.cabin_ready(x, y)
        {
            return out;
        }
        let region = self.field_region(x, y, self.deep_cell_meta(x, y).biome);
        if !(1..=8).contains(&region) {
            return out;
        }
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
        out[4] = bays((x, y))
            .into_iter()
            .filter(|&(u, v)| self.panel(u, v))
            .count() as i32;
        for i in 0..WIDTH {
            let adjacent = seen[i.saturating_sub(1)] | seen[i] | seen[(i + 1).min(WIDTH - 1)];
            let lit = lamps[i] & (adjacent | (adjacent >> 1) | (adjacent << 1));
            out[5 + i] =
                (16 - seen[i].leading_zeros()) as i32 | (((16 - lit.leading_zeros()) as i32) << 4);
        }
        self.bankwatch_profile((x, y), &mut out);
        out
    }
}
