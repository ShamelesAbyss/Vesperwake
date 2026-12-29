// SPDX-License-Identifier: Apache-2.0
//! Read-only companion to Market. The UI pairs these numbers with the same
//! RRT1 revision on page 3. Only the four offers there authorize a purchase.
use super::*;
use crate::vesper_world::TILE_MOSS;

impl VesperWorld {
    pub(crate) fn market_reading(&self) -> [i32; 28] {
        let market = self.roots_frame(3);
        let stall = stall::Stall::from_flags(market[27]);
        let missing = if market[7] > 0 { 100 - market[7] } else { 0 };
        let mut p = [0; 28];
        p[..3].copy_from_slice(&market[..3]);
        p[3..11].copy_from_slice(&[
            SLOT,
            WOOD,
            self.inventory[TILE_LUMEN as usize],
            self.inventory[TILE_EARTH as usize],
            self.inventory[TILE_MOSS as usize],
            self.copper,
            missing.min(stall.healing()),
            missing.min(shore::SUPPER_HEAL),
        ]);
        // Signed copper per transaction, including catalogue entries that
        // cannot be bought right now. Only a live inland offer substitutes
        // the fresh catch for the ordinary cooked-fish catalogue entry.
        let order = if market[3..7].contains(&shore::ORDER) {
            shore::order_value(market[8])
        } else {
            shore::ORDER_VALUE
        };
        for (verb, delta) in [
            (SELL, stall.log()),
            (LIGHT, -stall.lamp()),
            (SOIL, -stall.soil()),
            (BULK, stall.log() * i64::from(market[8])),
            (RESCUE, -RESCUE_COST),
            (shore::HEALER, -shore::HEALER_COST),
            (shore::ORDER, order),
            (WICK, WICK_ORDER),
        ] {
            p[(verb - 149) as usize] = delta as i32;
        }
        p
    }
}
