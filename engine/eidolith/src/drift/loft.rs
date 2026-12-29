// SPDX-License-Identifier: Apache-2.0
//! A three-bay cabin holds up to six spare planks. Each is a normal WALL
//! fastened behind one roof or floor cell. The six interior panels required
//! for shelter are never touched. There is no separate inventory to reconcile.
use super::*;

mod skyline;

fn bays((x, y): Pos) -> [Pos; 6] {
    [
        (x - 1, y - 3),
        (x, y - 3),
        (x + 1, y - 3),
        (x - 1, y),
        (x, y),
        (x + 1, y),
    ]
}

impl VesperWorld {
    pub(crate) fn stocked_loft(&self, home: Pos) -> bool {
        bays(home).into_iter().any(|(x, y)| self.panel(x, y))
    }

    pub(crate) fn loft_frame(&self, p: &mut [i32; 28]) {
        let home = self.home();
        if home == self.original_bank() {
            return;
        }
        p[15] = home.0;
        p[16] = home.1;
        let d = &self.roots.drift;
        let slots = bays(home);
        let mut free = CAP.saturating_sub(d.marks.len());
        for (i, &q) in slots.iter().enumerate() {
            let flags = d.flags(q);
            if flags & WALL != 0 {
                p[10] |= 1 << i;
            } else if flags != 0 || free > 0 {
                // Adding a back panel to an existing mark costs no extra entry.
                p[19] |= 1 << i;
                if flags == 0 {
                    free -= 1;
                }
            }
        }
        p[9] = p[10].count_ones() as i32;
        p[13] = if (self.x.floor() as i32, self.depth_floor()) != home {
            2
        } else if !self.is_grounded()
            || d.burial > 0
            || self.roots.hearth.hp <= 0
            || self.wild.hunt.is_some()
        {
            4
        } else if !self.at_home_stall() || slots.iter().any(|&(x, y)| !self.reachable(x, y)) {
            3
        } else {
            1
        };
        if p[13] != 1 {
            return;
        }
        p[17] = self.roots.timber.min(p[19].count_ones() as i32);
        p[18] = p[9].min(999 - self.roots.timber);
        // Keep the four slots stable as either side approaches capacity.
        if p[17] > 0 {
            p[3] = 132;
        }
        if p[18] > 0 {
            p[4] = 133;
        }
        if p[17] > 1 {
            p[5] = 134;
        }
        if p[18] > 1 {
            p[6] = 135;
        }
    }

    // roots_use supplies a fresh, checked page from this very session.
    // Neither direction edits the foreground nor wakes a sand queue.
    pub(crate) fn loft_use(&mut self, p: &[i32; 28], v: i32) -> bool {
        let put = matches!(v, 132 | 134);
        let mut mask = if put { p[19] } else { p[10] };
        let count = match v {
            132 | 133 => 1,
            134 => p[17],
            135 => p[18],
            _ => return false,
        };
        if p[13] != 1 || count <= 0 || count > mask.count_ones() as i32 {
            return false;
        }
        let slots = bays((p[15], p[16]));
        let d = &mut self.roots.drift;
        for _ in 0..count {
            let i = if put {
                mask.trailing_zeros()
            } else {
                31 - mask.leading_zeros()
            };
            mask &= !(1 << i);
            let q = slots[i as usize];
            let flags = d.flags(q);
            d.set(q, if put { flags | WALL } else { flags & !WALL });
        }
        self.roots.timber += if put { -count } else { count };
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{
        genesis::Size,
        worldforge::{watershed::COSMO_RIVER, WorldKey},
    };

    // Synthetic limit fixtures. The public integration route earns all stock.
    #[test]
    fn cap_and_shared_marks_never_lose_a_board_or_consume_support() {
        let key = WorldKey {
            id: [21; 16],
            seed: 2047400137,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_continental_versioned(key, COSMO_RIVER, 1).unwrap();
        for _ in 0..20 {
            w.step_tick(0., false);
        }
        for _ in 0..17 {
            w.step_tick(1., false);
        }
        for _ in 0..12 {
            w.step_tick(0., false);
        }
        let issue = |w: &mut VesperWorld, page, v| w.roots_use(1, w.roots_frame(page)[1] as u32, v);
        w.roots.timber = 12;
        w.inventory[TILE_EARTH as usize] = 3;
        assert!(issue(&mut w, 6, 215));
        assert!(issue(&mut w, 6, 218));
        let cells = bays(w.home());
        let d = &mut w.roots.drift;
        d.set(cells[4], PACKED);
        for i in 0..CAP - d.marks.len() {
            d.set((i as i32, 100), WALL);
        }
        let prior = d.marks.clone();
        let frame = w.roots_frame(8);
        assert_eq!(frame[17], 1);
        assert!(!issue(&mut w, 8, 134));
        assert!(issue(&mut w, 8, 132));
        assert_eq!(w.roots.drift.flags(cells[4]), PACKED | WALL);
        assert!(!issue(&mut w, 8, 132));
        w.roots.timber = 999;
        assert!(!issue(&mut w, 8, 133));
        w.roots.timber -= 1;
        assert!(issue(&mut w, 8, 133));
        assert_eq!(w.roots.timber, 999);
        assert_eq!(w.roots.drift.marks, prior);
        assert_eq!(w.roots_frame(6)[17], 1);
    }
}
