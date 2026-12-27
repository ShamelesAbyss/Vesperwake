//! KIL1. Paused Backpack quotes and the resumed field transaction use
//! the same authoritative watch, stock, recipe, price and collection capacity.
use crate::vesper_world::{VesperWorld, MAX_EDITS, TILE_EARTH, TILE_LUMEN, TILE_MOSS, TILE_STONE};
const TAG: i32 = 0x4b494c31;
const FIRST: i32 = 268;
const SALVE: usize = 0;
const BLOCK: usize = 1;
const QUIVER: usize = 2;
const GLASS: usize = 3;

#[derive(Clone, Copy)]
struct Recipe {
    tile: u8,
    need: i32,
    count: i32,
    price: i32,
    fires: i32,
    artisan: i32,
}
const RECIPES: [Recipe; 4] = [
    Recipe {
        tile: TILE_MOSS,
        need: 1,
        count: 25,
        price: 10,
        fires: 1,
        artisan: 1,
    },
    Recipe {
        tile: TILE_EARTH,
        need: 6,
        count: 4,
        price: 6,
        fires: 1,
        artisan: 0,
    },
    Recipe {
        tile: TILE_STONE,
        need: 2,
        count: 6,
        price: 16,
        fires: 1,
        artisan: 2,
    },
    Recipe {
        tile: TILE_STONE,
        need: 4,
        count: 1,
        price: 28,
        fires: 2,
        artisan: 1,
    },
];

impl VesperWorld {
    pub(super) fn kiln_safe(&self) -> bool {
        self.is_grounded()
            && self.wild.action.anchor.is_none()
            && !self.wild.action.riding
            && self.wild.hunt.is_none()
            && !self.road.down()
            && self.bell.view.site.is_none()
            && self.roots.hearth.hp > 0
            && !self.qa_force_reject_edits
            && !self.leviathan.get().is_some_and(|s| {
                s.ecosystem.alive.iter().any(|&v| v) || s.projectiles.active_count() > 0
            })
    }

    // One scalar per price component. No client-supplied item, quantity or rebate.
    pub(crate) fn kiln_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if !self.watershed_rules() {
            return p;
        }
        let h = &self.roots.hearth;
        let site = self.kiln_site();
        let (x, y, kind, mut status, keeper) = site.unwrap_or((0, 0, -1, 0, false));
        if status == 3 && !self.kiln_safe() {
            status = 4;
        }
        p[0] = TAG;
        p[2] = kind;
        p[7] = h.lights.0.len() as i32;
        p[8] = x;
        p[9] = y;
        p[10] = h.coins as i32;
        p[11] = (h.coins >> 32) as i32;
        p[12..16].copy_from_slice(&self.inventory[1..5]);
        p[16] = h.hp;
        p[17] = self.roots.kit.frost_arrows();
        p[26] = status;
        p[27] = i32::from(keeper && status == 3);
        for (i, r) in RECIPES.into_iter().enumerate() {
            let fee = if p[27] != 0 || r.artisan == kind && status >= 2 {
                r.price / 2
            } else {
                r.price
            };
            let room = match i {
                SALVE => 100 - h.hp,
                BLOCK => MAX_EDITS as i32 - p[14],
                QUIVER => self.roots.kit.frost_room(),
                GLASS => MAX_EDITS as i32 - p[15],
                _ => unreachable!(),
            };
            let take = if i == SALVE {
                room.min(r.count)
            } else {
                r.count
            };
            let reason = if status != 3 {
                1
            } else if p[7] < r.fires {
                2
            } else if take == 0 || room < take {
                3
            } else if self.inventory[r.tile as usize] < r.need {
                4
            } else if h.coins < i64::from(fee) {
                5
            } else {
                0
            };
            if reason == 0 {
                p[3 + i] = FIRST + i as i32
            }
            p[18 + i] =
                fee | (r.need << 8) | (i32::from(r.tile) << 12) | (take << 16) | (r.fires << 24);
            p[22 + i] = reason;
        }
        let mut hash = self.roots.serial.wrapping_mul(0x93731171) ^ self.terrain_epoch as u32;
        for &v in &p[2..] {
            hash = hash.rotate_left(7) ^ (v as u32).wrapping_mul(0x7f4a7c15);
        }
        p[1] = (hash & 0x7fffffff) as i32;
        p
    }
    pub(crate) fn kiln_use(&mut self, p: &[i32; 28], verb: i32) -> bool {
        let i = (verb - FIRST) as usize;
        if i >= RECIPES.len() || p[0] != TAG || p[3 + i] != verb {
            return false;
        }
        let r = RECIPES[i];
        let amount = (p[18 + i] >> 16) & 255;
        self.roots.hearth.coins -= i64::from(p[18 + i] & 255);
        self.inventory[r.tile as usize] -= r.need;
        match i {
            SALVE => self.roots.hearth.hp += amount,
            BLOCK => self.inventory[TILE_STONE as usize] += amount,
            QUIVER => self.roots.kit.fill_frost(amount as u8),
            GLASS => self.inventory[TILE_LUMEN as usize] += amount,
            _ => unreachable!(),
        }
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{genesis::Size, worldforge::WorldKey};
    fn ready() -> VesperWorld {
        let mut w = VesperWorld::begin_continental_versioned(
            WorldKey {
                seed: 106,
                id: [9; 16],
                size: Size::Small,
            },
            5,
            77,
        )
        .unwrap();
        w.x = 33.5;
        w.y = f64::from(w.surface(33)) - 0.72;
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        w.roots.active = true;
        w.roots.hearth.lights.0.push(0);
        w.roots.hearth.coins = 1000;
        w.inventory[1..4].copy_from_slice(&[5, 20, 30]);
        assert_eq!(w.kiln_frame()[26], 3);
        w
    }
    fn use_once(w: &mut VesperWorld, i: usize) {
        let p = w.roots_frame(102);
        let v = p[i + 3];
        let rev = p[1] as u32;
        assert_eq!(v, 268 + i as i32);
        assert!(w.roots_use(77, rev, v));
        assert!(!w.roots_use(77, rev, v));
        let b = w.encode_save();
        *w = VesperWorld::decode_save(&b, 77).unwrap();
        assert_eq!(w.encode_save(), b);
    }
    #[test]
    fn charge_only_what_the_kiln_quotes_and_keep_the_tree_after_reopen() {
        let mut w = ready();
        assert_eq!(w.kiln_frame()[22], 3);
        w.roots.hearth.hp = 93;
        let p = w.kiln_frame();
        assert_eq!(p[18] >> 16 & 255, 7);
        use_once(&mut w, SALVE);
        assert_eq!(w.roots.hearth.hp, 100);
        assert_eq!(w.inventory[1], 4);
        use_once(&mut w, BLOCK);
        assert_eq!(w.inventory[2..4], [14, 34]);
        use_once(&mut w, QUIVER);
        assert_eq!(w.kiln_frame()[17], 6);
        assert_eq!(w.roots.hearth.coins, 976); // 10 salve, 6 stone, 8 cliff arrows
        assert_eq!(w.kiln_frame()[25], 2);
        w.roots.hearth.lights.0.push(1);
        use_once(&mut w, GLASS);
        assert_eq!(w.roots.hearth.coins, 948);
        assert_eq!(w.inventory[3..5], [28, 1]);
    }
    #[test]
    fn refuse_overflow_overspend_and_stale_world_or_placement() {
        let mut w = ready();
        let rev = w.kiln_frame()[1] as u32;
        let original = w.encode_save();
        assert!(!w.roots_command(77, rev, 269, 4));
        assert!(!w.roots_use(75, rev, 269));
        assert!(!w.roots_use(77, rev, 271));
        assert_eq!(original, w.encode_save());
        w.edits.insert((33, w.surface(33) - 4), TILE_STONE);
        assert!(!w.roots_use(77, rev, 269));
        w.edits.clear();
        w.roots.hearth.coins = 0;
        assert!(!w.roots_use(77, rev, 269));
        assert_eq!(w.kiln_frame()[23], 5);
        w.roots.hearth.coins = 500;
        w.inventory[3] = MAX_EDITS as i32 - 3;
        assert_eq!(w.kiln_frame()[23], 3);
        assert!(!w.roots_use(77, rev, 269));
        w.inventory[2] = 0;
        for _ in 0..10 {
            use_once(&mut w, QUIVER)
        }
        assert_eq!(w.kiln_frame()[17], 60);
        assert_eq!(w.kiln_frame()[5], 0);
        assert_eq!(w.kiln_frame()[24], 3);
    }
}
