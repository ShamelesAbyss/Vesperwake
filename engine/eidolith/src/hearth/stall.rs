// SPDX-License-Identifier: Apache-2.0
//! A cabin's residents work while their loft bays are furnished and safe.
//! Their terms apply only at home. The original bank retains its own tariffs.
use super::VesperWorld;

mod commissions;

// RRT1 Market bits 0..21 belong to recovery, the stall and the fishing line.
const SHIFT: u32 = 22;

#[derive(Clone, Copy)]
pub(super) struct Stall(i32);

impl VesperWorld {
    pub(super) fn stall(&self, flags: i32) -> Stall {
        if flags & 129 != 129 || self.roots.hearth.hp <= 0 {
            return Stall(0);
        }
        self.occupied_stall().unwrap_or(Stall(0))
    }

    // A safe but empty loft can explain how to invite the first resident.
    // The bank, an abandoned cabin and unsafe rooms have no resident page.
    fn occupied_stall(&self) -> Option<Stall> {
        let mut loft = [0; 28];
        self.loft_frame(&mut loft);
        (loft[13] == 1).then_some(Stall(loft[9]))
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
