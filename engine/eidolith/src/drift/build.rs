// SPDX-License-Identifier: Apache-2.0
//! A moving work surface over normal foreground edits and paid rear panels.
//! No house-sized save objects, contents, copied loot, or load-bearing rules.
use super::*;

const FRAME: i32 = 0x41524331;
const WIDTH: i32 = 25;
const HEIGHT: i32 = 21;
const BACK: i32 = 256;
const BUILT: i32 = 512;
const PANEL: i32 = 6;
const STRIP: i32 = 7;
const LIFT: i32 = 8;

impl VesperWorld {
    pub(crate) fn architect_page(&self, page: i32) -> [i32; 28] {
        let left = self.x.floor() as i32 - WIDTH / 2;
        let top = self.depth_floor() - 1 - HEIGHT / 2;
        let mut p = [0; 28];
        p[0] = FRAME;
        p[3] = 278;
        p[4..8].copy_from_slice(&self.inventory[1..5]);
        p[9] = self.roots.timber;
        p[10] = left;
        p[11] = top;
        let mut rev = self.roots.serial.wrapping_mul(0x93731171) ^ self.terrain_epoch as u32;
        for &v in p[4..12].iter().chain(
            [
                self.clock_ticks as i32,
                self.x.to_bits() as i32,
                self.y.to_bits() as i32,
            ]
            .iter(),
        ) {
            rev = rev.rotate_left(7) ^ (v as u32).wrapping_mul(0x7f4a7c15);
        }
        p[1] = (rev & 0x7fff_ffff) as i32;
        if page != 112 {
            p[2] = page - 192;
            let y = top + p[2];
            for i in 0..WIDTH {
                let x = left + i;
                let raw = self.tile(x, y);
                let edited = self.edits.contains_key(&(x, y)) && (1..=4).contains(&raw);
                // A plan view must not reveal buried crystals.
                let mut flags = i32::from(if raw == TILE_LUMEN && !edited {
                    TILE_STONE
                } else {
                    raw
                });
                if self.panel(x, y) {
                    flags |= BACK;
                }
                if edited {
                    flags |= BUILT;
                }
                // 3 bits per operation, same verdict used on commit.
                for (n, t) in [1, 2, 3, 4, PANEL, STRIP, LIFT].into_iter().enumerate() {
                    flags |= self.architect_check((x, y), t) << (10 + n * 3);
                }
                p[3 + i as usize] = flags;
            }
        }
        p
    }

    fn architect_check(&self, q: Pos, op: i32) -> i32 {
        let (x, y) = q;
        if !self.reachable(x, y) {
            return PLACE_OUT_OF_REACH;
        }
        let d = &self.roots.drift;
        match op {
            1..=4 => self.placement_check(x, y, op as u8),
            PANEL if d.flags(q) & WALL != 0 || self.tile(x, y) != TILE_AIR => PLACE_OCCUPIED,
            PANEL if self.roots.timber == 0 => PLACE_NO_STOCK,
            PANEL if d.flags(q) == 0 && d.marks.len() >= CAP => PLACE_EDIT_LIMIT,
            STRIP if d.flags(q) & WALL == 0 => PLACE_OCCUPIED,
            STRIP if self.roots.timber >= 999 => PLACE_EDIT_LIMIT,
            PANEL | STRIP => PLACE_READY,
            LIFT => match self.edits.get(&q).copied() {
                Some(t @ 1..=4)
                    if self.inventory[usize::from(t)] < MAX_EDITS as i32
                        && d.flags(q) & (LOOSE | BRACE) == 0 =>
                {
                    PLACE_READY
                }
                Some(1..=4) => PLACE_EDIT_LIMIT,
                _ => PLACE_OCCUPIED,
            },
            _ => PLACE_INVALID_MATERIAL,
        }
    }

    pub(crate) fn architect_use(&mut self, p: &[i32; 28], rune: i32) -> bool {
        let index = rune & 1023;
        if index >= WIDTH * HEIGHT {
            return false;
        }
        let op = rune >> 10;
        let q = (p[10] + index % WIDTH, p[11] + index / WIDTH);
        if self.architect_check(q, op) != PLACE_READY {
            return false;
        }
        let (x, y) = q;
        match op {
            PANEL | STRIP => {
                let d = &mut self.roots.drift;
                d.set(q, d.flags(q) ^ WALL);
                self.roots.timber += if op == PANEL { -1 } else { 1 };
            }
            LIFT => {
                let t = self.tile(x, y);
                if !self.change_tile(x, y, TILE_AIR) {
                    return false;
                }
                self.inventory[usize::from(t)] += 1;
            }
            _ => {
                if !self.change_tile(x, y, op as u8) {
                    return false;
                }
                self.inventory[op as usize] -= 1;
            }
        }
        self.cancel_mining();
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{genesis::Size, worldforge::WorldKey};
    fn workshop() -> VesperWorld {
        let mut w = VesperWorld::begin_continental(
            WorldKey {
                id: [9; 16],
                seed: 541,
                size: Size::Tiny,
            },
            91,
        )
        .unwrap();
        w.roots.timber = 3;
        w.inventory[2] = 3000;
        w.inventory[4] = 2;
        w
    }
    fn set(w: &mut VesperWorld, op: i32, index: i32) -> bool {
        let token = w.roots_frame(112)[1] as u32;
        w.roots_command(w.world_session_id, token, 278, (op << 10) | index)
    }
    #[test]
    fn independent_layers_refund_only_once_and_reject_stale_or_forged_strokes() {
        let mut w = workshop();
        let h = w.roots_frame(112);
        let rev = h[1] as u32;
        let index = (0..525)
            .find(|i| w.architect_check((h[10] + i % 25, h[11] + i / 25), 4) == 0)
            .unwrap();
        let word = (PANEL << 10) | index;
        let before = w.encode_save();
        for (sid, rune) in [
            (99, word),
            (91, -1),
            (91, 1023 | (4 << 10)),
            (91, 5 << 10 | index),
            (91, 4 << 10),
            (91, LIFT << 10 | index),
            (91, 4 << 10 | 262),
        ] {
            assert!(!w.roots_command(sid, rev, 278, rune));
        }
        assert_eq!(before, w.encode_save());
        assert!(set(&mut w, PANEL, index));
        assert!(!w.roots_command(91, rev, 278, (4 << 10) | index));
        assert!(set(&mut w, 4, index));
        assert_eq!((w.inventory[4], w.roots.timber), (1, 2));
        let v = w.roots_frame(192 + index / 25)[3 + (index % 25) as usize];
        assert_eq!(v & 1023, 4 | BACK | BUILT);
        let mut w = VesperWorld::decode_save(&w.encode_save(), 92).unwrap();
        assert!(set(&mut w, LIFT, index));
        assert!(!set(&mut w, LIFT, index));
        assert!(set(&mut w, STRIP, index));
        assert!(!set(&mut w, STRIP, index));
        assert_eq!((w.inventory[4], w.roots.timber), (2, 3));
    }
    #[test]
    fn floating_district_roundtrips_real_tile_journal() {
        let mut w = workshop();
        let start = (w.x, w.y);
        let mut sites = Vec::new();
        for offset in -155..155 {
            // Fixture relocates the builder only. All placement passes through RRT1.
            w.x = start.0 + f64::from(offset);
            for tier in 0..3 {
                w.y = start.1 - 10. - f64::from(tier) * 4.;
                let p = w.roots_frame(112);
                for row in 6..10 {
                    if set(&mut w, 2, row * 25 + 12) {
                        sites.push((p[10] + 12, p[11] + row));
                    }
                }
            }
            if sites.len() >= 2200 {
                break;
            }
        }
        w.x = start.0;
        w.y = start.1;
        assert!(sites.len() >= 2000, "only {} sites", sites.len());
        assert_eq!(3000 - w.inventory[2], sites.len() as i32);
        let bytes = w.encode_save();
        let w = VesperWorld::decode_save(&bytes, 92).unwrap();
        assert_eq!(w.encode_save(), bytes);
        assert!(sites.iter().all(|&(x, y)| w.tile(x, y) == TILE_EARTH));
    }
}
