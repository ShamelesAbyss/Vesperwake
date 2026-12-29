// SPDX-License-Identifier: Apache-2.0
//! Resident offers have their own receipt so a full Market page never
//! hides recovery, fishing or another service. Only a confirmed order pays.
use crate::{
    hearth::{MAX_COINS, SLOT},
    vesper_world::{VesperWorld, HZ, TILE_EARTH, TILE_LUMEN, TILE_MOSS},
    worldforge::watershed::{COSMO_RIVER, UNIFIED},
};

const HSE1: i32 = 0x4853_4531;
const SHIFT_TICKS: i64 = 80 * HZ;
const WICK: i32 = 275;
const IVY: i32 = 276;
const BRAN: i32 = 277;

impl VesperWorld {
    pub(crate) fn commission_page(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if !matches!(self.terrain_version(), COSMO_RIVER | UNIFIED)
            || !self.roots.active
            || self.qa_force_reject_edits
            || self.bell.view.site.is_some()
        {
            return p;
        }
        let Some(stall) = self.occupied_stall() else {
            return p;
        };
        let (x, y) = self.stall_position();
        if !self.hearth_reach((x, y - 1)) {
            return p;
        }

        let h = &self.roots.hearth;
        let shift = self.clock_ticks.div_euclid(SHIFT_TICKS);
        let duty = shift.rem_euclid(3) as i32 + 1;
        let wick = if duty == 1 { 69 } else { 72 };
        // HSE1[21] points to the living canopy from this stall. The tree
        // covers only the fee. Moss and the need for care still apply.
        if stall.0 >= 2 {
            p[21] = self.living_canopy((x, y));
        }
        let ivy = match (p[21], duty) {
            (0, 2) => 8,
            (0, _) => 12,
            _ => 0,
        };
        let bran = if duty == 3 { 280 } else { 260 };
        let earth = self.inventory[TILE_EARTH as usize];
        let moss = self.inventory[TILE_MOSS as usize];
        let lumen = self.inventory[TILE_LUMEN as usize];
        p[0] = HSE1;
        p[2] = stall.0;
        p[6..18].copy_from_slice(&[
            duty,
            h.hp,
            self.roots.timber,
            earth,
            moss,
            lumen,
            h.lamps,
            wick,
            ivy,
            bran,
            h.coins as i32,
            (h.coins >> 32) as i32,
        ]);

        // Check room and supply before affordability. Do not sell a
        // partial bundle, consume medicine at full life or clip a payout.
        p[18] = match () {
            _ if !stall.wick() => 1,
            _ if lumen > SLOT - 3 => 4,
            _ if !stall.supplied() && h.lamps < 3 => 5,
            _ if h.coins < i64::from(wick) => 3,
            _ => 0,
        };
        p[19] = match () {
            _ if stall.0 < 2 => 1,
            _ if h.hp == 100 => 4,
            _ if moss < 1 => 2,
            _ if h.coins < i64::from(ivy) => 3,
            _ => 0,
        };
        p[20] = match () {
            _ if stall.0 < 4 => 1,
            _ if h.coins > MAX_COINS - i64::from(bran) => 6,
            _ if self.roots.timber < 2 || earth < 2 => 2,
            _ => 0,
        };
        for (i, verb) in [WICK, IVY, BRAN].into_iter().enumerate() {
            if p[18 + i] == 0 {
                p[3 + i] = verb;
            }
        }

        // Bind the whole visible quote and the actual shift number. Even
        // the next identical shift must not accept a three-shift-old tap.
        let mut rev = self.roots.serial.wrapping_mul(0x9373_1171) ^ self.terrain_epoch as u32;
        for word in [x, y, shift as i32, (shift >> 32) as i32]
            .into_iter()
            .chain(p[..22].iter().copied())
        {
            rev = rev.rotate_left(7) ^ (word as u32).wrapping_mul(0x7f4a_7c15);
        }
        p[1] = (rev & 0x7fff_ffff) as i32;
        p
    }

    // roots_command has just regenerated this receipt and checked the
    // session, revision, rune and available verbs. No client prices.
    pub(crate) fn commission_use(&mut self, p: &[i32; 28], verb: i32) -> bool {
        let h = &mut self.roots.hearth;
        match verb {
            WICK => {
                h.coins -= i64::from(p[13]);
                if p[2] < 6 {
                    h.lamps -= 3;
                }
                self.inventory[TILE_LUMEN as usize] += 3;
            }
            IVY => {
                h.coins -= i64::from(p[14]);
                self.inventory[TILE_MOSS as usize] -= 1;
                h.hp = (h.hp + 90).min(100);
            }
            BRAN => {
                self.roots.timber -= 2;
                self.inventory[TILE_EARTH as usize] -= 2;
                h.coins += i64::from(p[15]);
            }
            _ => return false,
        }
        true
    }
}
