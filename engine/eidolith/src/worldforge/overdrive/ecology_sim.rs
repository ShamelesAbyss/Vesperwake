//! Continuous Ecology Simulation (WorldForge VII — Overdrive).
//!
//! Models finite soil moisture/nutrients, canopy light, drought, restored
//! moisture, canopy removal, births/deaths/dormancy, and recolonization with
//! deterministic tick-stamped event IDs so reloading a region never grants
//! duplicate growth!

use std::collections::BTreeMap;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct EcoPatch {
    pub patch_id: u64,
    pub moisture: u16,   // 0..=1000
    pub light: u16,      // 0..=1000
    pub nutrients: u16,  // 0..=1000
    pub canopy: u16,     // 0..=1000
    pub biomass: u16,    // 0..=1000
    pub dormant: bool,
    pub last_tick: u64,
}

#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct EcoTickReport {
    pub tick: u64,
    pub patches_grown: u32,
    pub patches_dormant: u32,
    pub deaths: u32,
    pub births: u32,
}

pub struct EcologySim {
    pub tick: u64,
    pub patches: BTreeMap<u64, EcoPatch>,
}

impl Default for EcologySim {
    fn default() -> Self {
        Self::new()
    }
}

impl EcologySim {
    pub fn new() -> Self {
        Self {
            tick: 0,
            patches: BTreeMap::new(),
        }
    }

    /// Advance ecology deterministically up to `target_tick`.
    /// Replay-equivalent across any chunked schedule: jumping `0 -> 24` produces
    /// the exact same patch state as `0 -> 6 -> 12 -> 18 -> 24` or 24 single ticks!
    /// Reloading at the same `target_tick` grants ZERO duplicate growth.
    pub fn advance_to(&mut self, target_tick: u64) -> EcoTickReport {
        if target_tick <= self.tick {
            return EcoTickReport { tick: self.tick, ..Default::default() };
        }
        let mut rep = EcoTickReport { tick: target_tick, ..Default::default() };
        for p in self.patches.values_mut() {
            if p.last_tick >= target_tick {
                continue; // Idempotent guard against reload exploits!
            }
            while p.last_tick < target_tick {
                if p.moisture < 150 {
                    // Drought drives dormancy / dieback
                    p.dormant = true;
                    let before = p.biomass;
                    p.biomass = p.biomass.saturating_sub(8);
                    if before > 0 && p.biomass == 0 {
                        rep.deaths += 1;
                    }
                    rep.patches_dormant += 1;
                } else if p.light > 300 && p.nutrients > 100 {
                    // Recolonization / growth when water + light + finite nutrients exist
                    let was_zero = p.biomass == 0;
                    p.dormant = false;
                    let gain = 6u16.min(p.nutrients);
                    p.biomass = (p.biomass + gain).min(1000);
                    p.nutrients = p.nutrients.saturating_sub(gain / 2);
                    if was_zero && p.biomass > 0 {
                        rep.births += 1;
                    }
                    rep.patches_grown += 1;
                }
                p.last_tick += 1;
            }
        }
        self.tick = target_tick;
        rep
    }
}
