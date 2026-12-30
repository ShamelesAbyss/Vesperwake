// SPDX-License-Identifier: Apache-2.0
//! Home services and shoreline actions reuse the four offers on Market.
//! Casting reserves no stock. A reload, a missed bite or a drained pool
//! cancels it without consuming bait. Only a successful reel spends moss.
use super::*;
use crate::genesis::Habitat;
use crate::vesper_world::TILE_MOSS;
use crate::worldforge::watershed::COSMO_RIVER;

pub(super) const CAST: i32 = 169;
pub(super) const OIL: i32 = 170;
pub(super) const SUPPER: i32 = 171;
pub(super) const HEALER: i32 = 172;
pub(super) const ORDER: i32 = 173;
pub(super) const SHOAL: i32 = 174;
pub(super) const DREDGE: i32 = 175;
mod bankwatch;
#[cfg(test)]
mod lantern_tests;
#[cfg(test)]
mod saltwind_tests;
#[cfg(test)]
mod wreck_tests;

const BITE_WINDOW: i64 = 300;
// RRT1 Market word 27. Bits 22..24 remain the stall board count.
// This flag follows the offered or active cast, never just the scenery.
const FEN_LIGHT: i32 = 1 << 25;
// RRT1 Market bit 26. Changes to the light reprice a haul immediately.
// This word participates in the existing revision hash, including when
// both tariffs are affordable and the offered verbs stay identical.
const WRECK_LIGHT: i32 = 1 << 26;
// A Brineglass crab climbs the chain for one second. Only its raised
// pearl guarantees the second ore. Both flags participate in the quote.
const CRAB: i32 = 1 << 27;
const PEARL: i32 = 1 << 28;
const CLIMB: i64 = 60;
// Market quote only. The cast stays transient and the ordinary flint
// balance remains the only persistent representation of its reward.
const GLASSFIN: i32 = 1 << 29;
const SCALE: i32 = 1 << 30;
// Market flags above the two signed float offsets. Only a real wet column
// in a marine habitat can publish these. The coast can swap sides by seed.
const AURORA: i32 = 1 << 17;
const DREAD: i32 = 2 << 17;
const LATE: i32 = 1 << 19;
// Marine timing and inland canopy never coexist. Do not reuse the sign
// bit here: older Market readers reject negative quote words.
const MINNOW: i32 = LATE;
const SHADE_TICKS: i64 = 180;
const DARK: i32 = 1 << 20;
const FULL: i32 = 1 << 21;
// Less than the 150C replacement log. Buying timber to sell supper
// always costs money, even before the cost of bait.
pub(super) const ORDER_VALUE: i64 = 125;
// Inland traders pay the ordinary cooked price less a banker's 100C log.
const FRESH_VALUE: i64 = 25;
pub(super) fn order_value(timber: i32) -> i64 {
    if timber == 0 {
        FRESH_VALUE
    } else {
        ORDER_VALUE
    }
}
pub(super) const HEALER_COST: i64 = 20;
pub(super) const SUPPER_HEAL: i32 = 60;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) struct Line {
    bank: Point,
    float: Point,
    minder: Option<i32>,
    lit: bool,
    shaded: bool,
    cast: i64,
    bite: i64,
    end: i64,
}

impl VesperWorld {
    pub(crate) fn at_home_stall(&self) -> bool {
        if self.terrain_version() < COSMO_RIVER || !self.is_grounded() {
            return false;
        }
        let home = self.home();
        home != self.original_bank()
            && home == (self.x.floor() as i32, (self.y + 0.72).round() as i32)
            && self.cabin_ready(home.0, home.1)
    }

    fn open_water(&self, x: i32, y: i32) -> bool {
        self.tile(x, y) == TILE_AIR
            && self.continental_cell(x, y).is_some_and(|c| {
                c.matter != Matter::Lava
                    && self
                        .pool_depth(x, y)
                        .map_or(c.matter == Matter::Water, |n| n >= 250)
            })
    }

    #[cfg(test)]
    pub(crate) fn test_fishing_bank(&self)->Option<i32>{
        self.catch_site().map(|site| self.sea_catch(site.1).unwrap_or(0) >> 17)
    }
    fn catch_site(&self) -> Option<(Point, Point)> {
        if self.terrain_version() < COSMO_RIVER || !self.is_grounded() || self.roots.hearth.hp <= 0
        {
            return None;
        }
        let x = self.x.floor() as i32;
        let y = (self.y + 0.72).round() as i32;
        if !self.hearth_stand(x, y) {
            return None;
        }
        if self.open_water(x, y - 1) {
            let cup = self.glassfin_cup(x, y)?;
            return (self.open_water(cup, y - 1) && self.hearth_reach((cup, y - 2)))
                .then_some(((x, y), (cup, y - 1)));
        }
        self.bank_float((x, y), (self.x, self.y))
            .map(|float| ((x, y), float))
    }

    // The post and the Hero agree on obstructions and which water wins.
    fn bank_float(&self, (x, y): Point, from: (f64, f64)) -> Option<Point> {
        for dx in [-1, 1, -2, 2] {
            for dy in [0, 1, -1] {
                let (u, v) = (x + dx, y + dy);
                if self.open_water(u, v)
                    && !self.open_water(u, v - 1)
                    && self.dry_air(u, v - 1)
                    && self.hearth_reach_from(from, (u, v - 1))
                {
                    return Some((u, v));
                }
            }
        }
        None
    }

    // None means inland. Some(0) is shallow ocean water, where blocking
    // the lower cell must not turn a marine cast into an inland sale.
    fn sea_catch(&self, (x, y): Point) -> Option<i32> {
        // catch_site already tested the live surface and line of sight.
        // Require another cell of open ocean directly below, so a shallow
        // pool or a player-built ledge cannot pay out a deep-water catch.
        let top = self.continental_cell(x, y)?;
        let sea = match top.habitat {
            Habitat::AuroralSea => AURORA,
            Habitat::Dreadtide => DREAD,
            _ => return None,
        };
        if top.matter == Matter::Water
            && self.open_water(x, y + 1)
            && self
                .continental_cell(x, y + 1)
                .is_some_and(|c| c.matter == Matter::Water && c.habitat == top.habitat)
        {
            Some(sea)
        } else {
            Some(0)
        }
    }

    /// A transient pose on the existing idle action channel. The live
    /// Market quote still owns the float position, bite, expiry and catch.
    pub(crate) fn rod_pose(&self) -> i32 {
        let Some(line) = self.roots.hearth.line else { return 0 };
        let t = self.clock_ticks;
        if t < line.cast || t >= line.end || self.wild.hunt.is_some()
            || self.catch_site() != Some((line.bank, line.float))
        {
            return 0;
        }
        if t >= line.bite {
            609 + ((t - line.bite) / 4 % 4) as i32
        } else {
            let beat = (t - line.cast) / 4;
            if beat < 4 { 601 + beat as i32 } else { 605 + (beat % 4) as i32 }
        }
    }

    pub(super) fn cancel_line_if_needed(&mut self) {
        if let Some(line) = self.roots.hearth.line {
            if self.clock_ticks >= line.end
                || self.wild.hunt.is_some()
                || (self.catch_site() != Some((line.bank, line.float)) && !self.minding_line(line))
            {
                self.roots.hearth.line = None;
            }
        }
    }

    pub(super) fn bank_offers(&self, flags: &mut i32, mut offer: impl FnMut(i32)) {
        let h = &self.roots.hearth;
        if *flags & 128 != 0 && h.hp < 100 && h.coins >= HEALER_COST {
            offer(HEALER)
        }
        let Some(site) = self.catch_site() else {
            return;
        };
        // A neighbouring tile may reach the very same float. Keep the
        // first cast there, without selling or replacing it from here.
        if h.line.is_some_and(|line| {
            line.minder.is_some() && self.clock_ticks < line.end && site != (line.bank, line.float)
        }) {
            return;
        }
        *flags |= 256;
        let bait = self.inventory[TILE_MOSS as usize] > 0;
        let lamps = self.inventory[TILE_LUMEN as usize];
        let oil = bait && lamps < SLOT;
        let glass = self.open_water(site.0.0, site.0.1 - 1);
        let coast = if glass { None } else { self.sea_catch(site.1) };
        let sea = coast.unwrap_or(0);
        // Never substitute a smaller payout for a cooked order or displace
        // a healing supper. Only an empty wood stack opens the fresh sale.
        let supper = self.roots.timber > 0 && h.hp < 100;
        let trade = bait
            && (self.roots.timber > 0 || coast.is_none())
            && (supper || h.coins <= MAX_COINS - order_value(self.roots.timber));
        if glass {
            *flags |= GLASSFIN;
        }
        *flags |= sea;
        if sea == DREAD {
            if self.salvage_lit(site.0) {
                *flags |= WRECK_LIGHT;
            } else if lamps == 0 {
                *flags |= DARK;
            }
        }
        if sea == AURORA && lamps > SLOT - 2 || sea == DREAD && self.copper >= SLOT {
            *flags |= FULL;
        }
        let catch = bait && sea != 0 && *flags & (DARK | FULL) == 0;
        if bait {
            *flags |= 2048;
        }
        if let Some(line) = h
            .line
            .filter(|line| self.clock_ticks < line.end && site == (line.bank, line.float))
        {
            if line.shaded && coast.is_none() && !glass {
                *flags |= MINNOW;
            }
            if line.lit {
                *flags |= FEN_LIGHT;
            }
            let dx = line.float.0 - line.bank.0;
            let dy = line.float.1 - line.bank.1;
            *flags |= 512 | ((dx + 2) << 12) | ((dy + 1) << 15);
            if self.clock_ticks >= line.bite {
                *flags |= 1024;
                if oil {
                    offer(OIL)
                }
                if trade {
                    offer(if supper { SUPPER } else { ORDER })
                }
                // Append so the normal reel and cooking controls don't move
                // at the midpoint. The flags also invalidate an old tap.
                let late = self.clock_ticks >= line.bite.saturating_add(BITE_WINDOW / 2);
                if glass && late && oil && self.flint < crate::vesper_world::MAX_EDITS as i32 {
                    *flags |= SCALE;
                }
                if sea != 0 && late {
                    *flags |= LATE;
                }
                if catch && sea == AURORA && !late {
                    offer(SHOAL);
                }
                if catch && sea == DREAD && late {
                    // A lit wreck draws the crab up a third cell of open
                    // sea. A new shelf under the float leaves the ordinary
                    // two-cell dredge intact. Never burn a full pack's ore.
                    let (x, y) = line.float;
                    if *flags & WRECK_LIGHT != 0
                        && self.copper <= SLOT - 2
                        && self.sea_catch((x, y + 1)) == Some(DREAD)
                    {
                        *flags |= CRAB;
                        if self.clock_ticks >= line.bite.saturating_add(BITE_WINDOW / 2 + CLIMB) {
                            *flags |= PEARL;
                        }
                    }
                    offer(DREDGE);
                }
            }
        } else if trade || oil || catch {
            // An inland bank can be tended without a cabin or a lamp.
            // The nearest healthy journalled trunk must shade this bank.
            if coast.is_none() && !glass && matches!(self.living_canopy(site.0).abs(), 1..=6) {
                *flags |= MINNOW;
            }
            if self.supper_lit(site.0) {
                *flags |= FEN_LIGHT;
            }
            offer(CAST)
        }
    }

    // Called only after session, revision, capacity, bank, shelter, and
    // the current bite window were checked by hearth_use.
    pub(super) fn serve(&mut self, verb: i32, healing: i32, flags: i32) -> bool {
        match verb {
            CAST => {
                let Some((bank, float)) = self.catch_site() else {
                    return false;
                };
                let delay = if self.weather_is_rain(bank.0) {
                    60
                } else {
                    120
                };
                // A paid lamp draws fish closer. Lock the offer at cast
                // time, retaining the ordinary deadline for slower hands.
                let lit = self.supper_lit(bank);
                // The offered word participates in the page revision. Lock
                // the deadline once, even if a tree grows during the cast.
                let shaded = flags & (MINNOW | AURORA | DREAD | GLASSFIN) == MINNOW;
                let linger = if shaded { SHADE_TICKS } else { 0 };
                let lead = if lit { delay / 2 } else { delay };
                self.roots.hearth.line = Some(Line {
                    bank,
                    float,
                    minder: self.sedge_at(bank, float),
                    lit,
                    shaded,
                    cast: self.clock_ticks,
                    bite: self.clock_ticks.saturating_add(lead),
                    end: self.clock_ticks.saturating_add(delay + BITE_WINDOW + linger),
                });
            }
            OIL | SUPPER | ORDER | SHOAL | DREDGE => {
                self.roots.hearth.line = None;
                self.inventory[TILE_MOSS as usize] -= 1;
                match verb {
                    OIL => {
                        self.inventory[TILE_LUMEN as usize] += 1;
                        if flags & (GLASSFIN | SCALE) == GLASSFIN | SCALE {
                            self.flint += 1;
                        }
                    }
                    SHOAL => self.inventory[TILE_LUMEN as usize] += 2,
                    DREDGE => {
                        if flags & WRECK_LIGHT == 0 {
                            self.inventory[TILE_LUMEN as usize] -= 1;
                        }
                        self.copper += 1 + i32::from(flags & PEARL != 0);
                    }
                    SUPPER => {
                        self.roots.timber -= 1;
                        self.roots.hearth.hp = (self.roots.hearth.hp + SUPPER_HEAL).min(100);
                    }
                    _ => {
                        self.roots.hearth.coins += order_value(self.roots.timber);
                        if self.roots.timber > 0 {
                            self.roots.timber -= 1;
                        }
                    }
                }
            }
            HEALER => {
                self.roots.hearth.coins -= HEALER_COST;
                self.roots.hearth.hp = (self.roots.hearth.hp + healing).min(100);
            }
            _ => return false,
        }
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{genesis::Size, worldforge::WorldKey};

    #[test]
    fn a_sea_catch_never_exceeds_its_durable_stack() {
        for (seed, verb) in [(122, SHOAL), (117, DREDGE)] {
            let key = WorldKey {
                id: [9; 16],
                seed,
                size: Size::Tiny,
            };
            let mut w = VesperWorld::begin_continental_versioned(key, COSMO_RIVER, 1).unwrap();
            for _ in 0..30 {
                w.step_tick(0., false)
            }
            for _ in 0..118 {
                w.step_tick(1., false)
            }
            for _ in 0..12 {
                w.step_tick(0., false)
            }
            assert!(w.roots_frame(3)[27] & (AURORA | DREAD) != 0);
            // Fixtures only for exact stack boundaries. Real routes earn
            // all inputs by mining and fishing in tests/nightfall.rs.
            w.inventory[TILE_MOSS as usize] = 1;
            w.inventory[TILE_LUMEN as usize] = if verb == SHOAL { SLOT - 1 } else { SLOT };
            w.copper = SLOT;
            let before = w.inventory;
            if verb == DREDGE {
                assert!(!w.hearth_use(CAST));
                w.copper -= 1;
            }
            assert!(w.hearth_use(CAST));
            let bite = w.roots.hearth.line.unwrap().bite;
            while w.clock_ticks < bite + if verb == SHOAL { 0 } else { 150 } {
                w.step_tick(0., false);
            }
            w.copper = SLOT;
            assert!(!w.hearth_use(verb));
            assert_eq!(w.inventory, before);
            assert_eq!(w.copper, SLOT);
            assert_ne!(w.roots_frame(3)[27] & FULL, 0);
            if verb == SHOAL {
                w.inventory[TILE_LUMEN as usize] -= 1;
            } else {
                w.copper -= 1;
            }
            assert!(w.hearth_use(verb));
            assert_eq!(w.inventory[TILE_MOSS as usize], 0);
            assert_eq!(w.copper, SLOT);
            assert_eq!(
                w.inventory[TILE_LUMEN as usize],
                SLOT - i32::from(verb == DREDGE)
            );
        }
    }

    // Capacity fixtures for a live C4 bank. Public command-only progression
    // and save/reopen are exercised independently in tests/nightfall.rs.
    #[test]
    fn a_full_purse_and_a_full_pack_never_spend_bait() {
        let key = WorldKey {
            id: [9; 16],
            seed: 12,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_continental_versioned(key, COSMO_RIVER, 1).unwrap();
        for _ in 0..30 {
            w.step_tick(0., false)
        }
        for _ in 0..105 {
            w.step_tick(1., false)
        }
        for _ in 0..12 {
            w.step_tick(0., false)
        }
        w.roots.timber = 1;
        w.roots.hearth.coins = MAX_COINS - ORDER_VALUE + 1;
        w.inventory[TILE_MOSS as usize] = 1;
        w.inventory[TILE_LUMEN as usize] = SLOT;
        let use_verb = |w: &mut VesperWorld, v| w.roots_use(1, w.roots_frame(3)[1] as u32, v);
        assert!(!use_verb(&mut w, CAST));
        w.roots.hearth.coins -= 1;
        assert!(use_verb(&mut w, CAST));
        for _ in 0..121 {
            w.step_tick(0., false)
        }
        assert!(!use_verb(&mut w, OIL));
        w.roots.hearth.coins += 1;
        assert!(!use_verb(&mut w, ORDER));
        assert_eq!(w.inventory[TILE_MOSS as usize], 1);
        assert_eq!(w.roots.timber, 1);
        w.roots.hearth.coins -= 1;
        assert!(use_verb(&mut w, ORDER));
        assert_eq!(w.roots.hearth.coins, MAX_COINS);
        assert_eq!(w.inventory[TILE_MOSS as usize], 0);
        assert_eq!(w.roots.timber, 0);
    }
}
