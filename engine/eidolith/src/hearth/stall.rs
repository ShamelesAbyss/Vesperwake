// SPDX-License-Identifier: Apache-2.0
//! Resident terms apply in an occupied cabin or an inspected, furnished room.
//! Freeform fittings are geometry, never additional stock in the cabin loft.
use super::VesperWorld;

mod commissions;

// RRT1 Market bits 0..21 belong to recovery, the stall and the fishing line.
const SHIFT: u32 = 22;

#[derive(Clone, Copy, Default)]
pub(super) struct Stall(i32);

impl VesperWorld {
    pub(super) fn stall_position(&self) -> (i32, i32) {
        (self.x.floor() as i32, (self.y + 0.72).round() as i32)
    }

    // The original surface anchor always uses its own six physical slots.
    // The home, bank, death recovery and freight ledgers are never reassigned.
    pub(super) fn occupied_stall(&self) -> Option<Stall> {
        if self.at_home_stall() {
            let mut loft = [0; 28];
            self.loft_frame(&mut loft);
            return (loft[13] == 1).then_some(Stall(loft[9]));
        }
        self.room_fittings().map(Stall)
    }
}

impl Stall {
    pub(super) fn from_flags(flags: i32) -> Self {
        Self((flags >> SHIFT) & 7)
    }
    pub(super) fn flags(self) -> i32 {
        self.0 << SHIFT
    }
    pub(super) fn wick(self) -> bool {
        self.0 >= 1
    }
    pub(super) fn lamp(self) -> i64 {
        if self.wick() {
            25
        } else {
            40
        }
    }
    pub(super) fn healing(self) -> i32 {
        if self.0 >= 2 {
            70
        } else {
            40
        }
    }
    pub(super) fn log(self) -> i64 {
        // Below the 150C replacement price even at the best rate.
        if self.0 >= 4 {
            120
        } else {
            100
        }
    }
    pub(super) fn soil(self) -> i64 {
        if self.0 >= 4 {
            8
        } else {
            10
        }
    }
    pub(super) fn supplied(self) -> bool {
        // Deliveries are paid out of pocket. They never refill or debit
        // the finite bank stock, even if the player later moves house.
        self.0 == 6
    }
}
