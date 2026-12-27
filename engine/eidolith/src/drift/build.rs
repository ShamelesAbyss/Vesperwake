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
const LAY_BOARD: i32 = 9;
const TAKE_BOARD: i32 = 10;
const SPAN: i32 = 0x5350414e;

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
        // Keep ARC1's packed material rows intact. Three more read-only
        // pages expose presence and the exact verdict for the opposite state.
        if (114..=116).contains(&page) {
            let section = page - 114;
            let mut boards = [0; 28];
            boards[..3].copy_from_slice(&[SPAN, p[1], section]);
            let begin = section * 200;
            for i in begin..(begin + 200).min(WIDTH * HEIGHT) {
                let q = (left + i % WIDTH, top + i / WIDTH);
                let present = self.roots.drift.flags(q) & DECK != 0;
                let op = if present { TAKE_BOARD } else { LAY_BOARD };
                let nibble = (i32::from(present) << 3) | self.architect_check(q, op);
                boards[3 + (i - begin) as usize / 8] |= nibble << (4 * (i % 8));
            }
            return boards;
        }
        if page == 112 {
            p[12] = SPAN;
            // Only the Build desk asks for the optional footing inspection.
            self.refuge_footings(&mut p);
        } else {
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

    // FIT1 is a read-only hint for already discovered, nearby sites.
    // Bit 3 allows alignment. Bit 4 warns that water or loose ground
    // prevents a home. Only quote floor gaps on sound, dry banks.
    fn refuge_footings(&self, p: &mut [i32; 28]) {
        p[13] = 0x46495431;
        let way = self.roots_frame(98);
        if way[0] != 0x57415931 {
            return;
        }
        'site: for i in [0, 3, 4, 8] {
            if way[1] & (1 << i) == 0 {
                continue;
            }
            let x = way[3 + i * 2];
            let y = way[4 + i * 2];
            if !(1..WIDTH - 1).contains(&(x - p[10])) || !(4..HEIGHT).contains(&(y - p[11])) {
                continue;
            }
            let mut footing = 8;
            for j in 0..3 {
                let col = x - 1 + j;
                for d in 1..=2 {
                    let q = (col, y - d);
                    // A temporary scaffold is not a wall. Keep the original
                    // alignment while the player finishes a high roof. ARC1
                    // still requires reclaiming each board before panelling.
                    if self.tile(q.0, q.1) != TILE_AIR {
                        continue 'site;
                    }
                    if self.wet(q) {
                        footing |= 16;
                    }
                }
                if !self.load_bearing(col, y) {
                    if !self.open_dry((col, y)) {
                        footing |= 16;
                    } else if self.roots.drift.flags((col, y)) == 0 {
                        footing |= 1 << j;
                    } else {
                        continue 'site;
                    }
                }
            }
            p[14 + i] = if footing & 16 != 0 { 24 } else { footing };
        }
    }

    fn architect_check(&self, q: Pos, op: i32) -> i32 {
        let (x, y) = q;
        if !self.reachable(x, y) {
            return PLACE_OUT_OF_REACH;
        }
        let d = &self.roots.drift;
        match op {
            1..=4 => self.placement_check(x, y, op as u8),
            // The same dry headroom and deck flag as Camp's three-cell
            // span. A covered plank must be uncovered before reclaim.
            LAY_BOARD if d.flags(q) != 0 || !(y - 2..=y).all(|j| self.open_dry((x, j))) => {
                PLACE_OCCUPIED
            }
            LAY_BOARD if self.roots.timber < 1 => PLACE_NO_STOCK,
            LAY_BOARD if d.marks.len() >= CAP => PLACE_EDIT_LIMIT,
            TAKE_BOARD if d.flags(q) & DECK == 0 || self.tile(x, y) != TILE_AIR => PLACE_OCCUPIED,
            TAKE_BOARD if self.roots.timber >= 999 => PLACE_EDIT_LIMIT,
            LAY_BOARD | TAKE_BOARD => PLACE_READY,
            PANEL if d.flags(q) & (WALL | DECK) != 0 || self.tile(x, y) != TILE_AIR => {
                PLACE_OCCUPIED
            }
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
            LAY_BOARD | TAKE_BOARD => {
                let d = &mut self.roots.drift;
                d.set(q, d.flags(q) ^ DECK);
                self.roots.timber += if op == LAY_BOARD { -1 } else { 1 };
            }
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
    fn refuge_footings_follow_discovery_and_paid_repairs() {
        use crate::worldforge::watershed::UNIFIED;
        let mut w = VesperWorld::begin_continental_versioned(
            WorldKey {
                id: [61; 16],
                seed: 142,
                size: Size::Tiny,
            },
            UNIFIED,
            91,
        )
        .unwrap();
        w.roots.active = true;
        let map = w.world_plan().unwrap();
        let atlas = map.watershed.as_ref().unwrap().atlas.as_deref().unwrap();
        let sites = atlas.places.map(|(x, y)| (x, y - map.y_offset));
        for slot in [0, 3, 4, 8] {
            let (x, y) = sites[slot];
            w.x = f64::from(x) + 0.5;
            w.y = f64::from(y) - 0.72;
            assert_eq!(w.roots_frame(112)[14 + slot], 0);
            w.discover_sites();
            let saved = w.encode_save();
            let p = w.roots_frame(112);
            assert_eq!(p[13], 0x46495431);
            assert_eq!(saved, w.encode_save());
            let opened = VesperWorld::decode_save(&saved, 92).unwrap();
            assert_eq!(opened.roots_frame(112)[14 + slot], p[14 + slot]);
            if slot == 3 || slot == 4 {
                assert_eq!(p[14 + slot], 24);
            }
            if slot == 0 {
                assert_eq!(p[14], 8);
                assert!(w.mine(91, 1, x + 1, y));
                assert_eq!(w.roots_frame(112)[14], 12);
                w.inventory[3] = 1;
                let index = (y - p[11]) * WIDTH + (x + 1 - p[10]);
                assert!(set(&mut w, 3, index));
                assert_eq!(w.inventory[3], 0);
                assert_eq!(w.roots_frame(112)[14], 8);
                assert!(!set(&mut w, 3, index));
            }
        }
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
    fn platform_receipts_match_all_cells_and_reopen_into_downward_contacts() {
        let mut w = workshop();
        let h = w.roots_frame(112);
        assert_eq!(h[12], SPAN);
        let mut indices = Vec::new();
        let before = w.encode_save();
        for page in 114..=116 {
            let offer = w.roots_frame(page);
            assert_eq!(offer[..3], [SPAN, h[1], page - 114]);
            for j in 0..200 {
                let i = (page - 114) * 200 + j;
                let state = (offer[3 + j as usize / 8] >> (4 * (j % 8))) & 15;
                if i >= WIDTH * HEIGHT {
                    assert_eq!(state, 0);
                    continue;
                }
                let q = (h[10] + i % WIDTH, h[11] + i / WIDTH);
                assert_eq!(state, w.architect_check(q, LAY_BOARD));
                if state == 0 {
                    indices.push(i);
                }
            }
        }
        assert_eq!(before, w.encode_save());
        let i = indices[0];
        let q = (h[10] + i % WIDTH, h[11] + i / WIDTH);
        assert!(!set(&mut w, TAKE_BOARD, i));
        assert!(set(&mut w, LAY_BOARD, i));
        assert_eq!(w.roots.timber, 2);
        assert!(!w.roots_command(91, h[1] as u32, 278, (TAKE_BOARD << 10) | i));
        assert!(!set(&mut w, LAY_BOARD, i));
        assert!(!set(&mut w, PANEL, i));
        let mut w = VesperWorld::decode_save(&w.encode_save(), 92).unwrap();
        let offer = w.roots_frame(114 + i / 200);
        assert_eq!((offer[3 + (i % 200) as usize / 8] >> (4 * (i % 8))) & 15, 8);
        let old = (w.x, w.y);
        w.x = f64::from(q.0) + 0.5;
        w.y = f64::from(q.1) - 0.8;
        assert_eq!(w.deck_crossing(-0.1), None);
        assert_eq!(w.deck_crossing(0.1), Some(q.1));
        w.wild.action.drop_row = Some(q.1);
        assert_eq!(w.deck_crossing(0.1), None);
        (w.x, w.y) = old;
        w.roots.timber = 999;
        assert!(!set(&mut w, TAKE_BOARD, i));
        w.roots.timber = 2;
        assert!(set(&mut w, TAKE_BOARD, i));
        assert!(!set(&mut w, TAKE_BOARD, i));
        assert_eq!(w.roots.timber, 3);
        w.roots.timber = 0;
        assert!(!set(&mut w, LAY_BOARD, i));
        assert_eq!(w.architect_check(q, LAY_BOARD), PLACE_NO_STOCK);
        assert_eq!(w.roots.drift.flags(q), 0);
    }
    #[test]
    fn platform_views_track_both_signed_edges_and_pan_without_terrain_queries() {
        let mut w = workshop();
        // The fixture injects marks directly. Match the active flag that
        // every successful Camp or ARC1 transaction sets before encoding.
        w.roots.active = true;
        w.x = -5.125;
        w.y = f64::from(w.surface(-5)) - 5.0;
        let x = w.x.floor() as i32;
        let y = w.y.floor() as i32;
        assert_eq!(w.roots_frame(117), [0; 28]);
        assert_eq!(w.roots_frame(118), [0; 28]);
        for dx in [-33, -32, -1, 0, 31, 32] {
            w.roots.drift.set((x + dx, y - 12), DECK);
            w.roots.drift.set((x + dx, y + 15), WALL | DECK);
            w.roots.drift.set((x + dx, y + 16), DECK);
        }
        w.roots.drift.set((x - 10, y), WALL);
        for page in [117, 118] {
            let p = w.roots_frame(page);
            assert_eq!(p[0] as u32, 0x80000001);
            assert_eq!(p[27] as u32, 0x80000001);
            assert!(p[1..27].iter().all(|v| *v == 0));
        }
        w.x += 1.0;
        assert_eq!(w.roots_frame(117)[0] as u32, 0xc0000000);
        assert_eq!(w.roots_frame(118)[0] as u32, 0xc0000000);
        let saved = w.encode_save();
        let w = VesperWorld::decode_save(&saved, 999).unwrap();
        assert_eq!(w.roots_frame(117)[27] as u32, 0xc0000000);
        assert_eq!(w.roots_frame(118)[27] as u32, 0xc0000000);
        assert_eq!(saved, w.encode_save());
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
