// SPDX-License-Identifier: Apache-2.0
//! Glasswick seams are contacts between existing, exposed beds. The work
//! consumes the actual wall block and moss, never creates a new deposit ID.
use super::*;
use crate::worldforge::watershed::COSMO_RIVER;

pub(super) const WEST: i32 = 155;
pub(super) const EAST: i32 = 156;

impl VesperWorld {
    // Dig receipt 9 = signed yield (west negative), 10 = reason when
    // unavailable. Read only two exposed faces, never scan into the rock.
    pub(super) fn glasswick(&self, p: &mut [i32; 28], x: i32, floor: i32) -> Option<i32> {
        let y = floor - 1;
        if self.terrain_version() < COSMO_RIVER {
            return None;
        }
        p[10] = 4; // Support the Dig hint only on worlds with glassworking.
        if self.roots.hearth.hp <= 0
            || self.roots.drift.burial > 0
            || floor - self.surface(x) < 4
            || !self.open_dry((x, y))
            || !self.open_dry((x, y - 1))
        {
            return None;
        }
        for (dx, verb) in [(-1, WEST), (1, EAST)] {
            let tx = x + dx;
            let s = self.surface(tx);
            if y - s < 3
                || self.tile(tx, y) != TILE_STONE
                || self.natural(tx, y) != TILE_STONE
                || self.edits.contains_key(&(tx, y))
                || self.virgin_mineral(tx, y) != CanonicalMaterial::Stone
                || !self.reachable(tx, y)
                || !self.drift_clear(tx, y)
                || self.wet((tx, y))
                || self.pinned((tx, y))
                || self
                    .wild
                    .history
                    .as_ref()
                    .and_then(|history| history.deposit(tx, self.absolute(y), false))
                    .is_some()
                || self
                    .world_plan()
                    .is_some_and(|plan| plan.reservation_at(tx, self.absolute(y)).is_some())
            {
                continue;
            }
            // The upper cell must be another face the player can see.
            // Physical bed boundaries determine the find, including on slopes.
            let roof = self.tile(tx, y - 1);
            if !matches!(roof, TILE_EARTH | TILE_STONE)
                || self.edits.contains_key(&(tx, y - 1))
                || self.sand((tx, y - 1))
            {
                continue;
            }
            let bed = self.layer(tx, y, s);
            if bed == self.layer(tx, y - 1, s) || !(11..=13).contains(&bed) {
                continue;
            }
            let lamps = i32::from(bed) - 9;
            p[9] = dx * lamps;
            p[10] = if self.inventory[TILE_MOSS as usize] < 1 {
                1
            } else if self.inventory[TILE_LUMEN as usize] > MAX_EDITS as i32 - lamps
                || !self.mineable_material(tx, y)
            {
                2
            } else if self.edits.len() >= MAX_EDITS {
                3
            } else {
                0
            };
            return (p[10] == 0).then_some(verb);
        }
        None
    }

    // Called with the freshly revalidated receipt. Harvest through the
    // common mining path, then use the one stone it produced as the crucible.
    pub(super) fn fire_glass(&mut self, x: i32, y: i32, amount: i32) -> bool {
        if !self.cut_drift(x + amount.signum(), y - 1) {
            return false;
        }
        self.inventory[TILE_STONE as usize] -= 1;
        self.inventory[TILE_MOSS as usize] -= 1;
        self.inventory[TILE_LUMEN as usize] += amount.abs();
        true
    }
}

// The lamp provides ignition. Rain falling through a clear flue or an expended
// frost shaft supplies the water. No water is removed from closed catchments.
pub(super) const RAIN_KILN: i32 = 157;
pub(super) const ICE_KILN: i32 = 158;
const KILN: i32 = 5;

impl VesperWorld {
    pub(super) fn kiln_offer(&self, p: &mut [i32; 28], x: i32, y: i32) -> Option<i32> {
        if self.terrain_version() < COSMO_RIVER
            || self.roots.hearth.hp <= 0
            || self.roots.drift.burial > 0
            || !self.open_dry((x, y - 1))
            || !self.open_dry((x, y - 2))
            || !self.load_bearing(x, y)
        {
            return None;
        }
        let lamp = [x - 1, x + 1].into_iter().find(|&q| {
            self.edits.get(&(q, y - 1)) == Some(&TILE_LUMEN)
                && self.tile(q, y - 1) == TILE_LUMEN
                && self.load_bearing(q, y)
                && self.open_dry((q, y - 2))
                && !self.wet((q, y - 1))
        })?;
        let rain = y <= self.surface(lamp)
            && self.weather_is_rain(lamp)
            && (2..=12).all(|d| self.tile(lamp, y - d) == TILE_AIR);
        let ice = self.roots.kit.cast_kind() == 4;
        p[9] = (lamp - x) * KILN;
        p[10] = if self.roots.timber < 1 || self.inventory[TILE_STONE as usize] < 2 {
            5
        } else if self.inventory[TILE_LUMEN as usize] >= MAX_EDITS as i32 {
            2
        } else if rain {
            0
        } else if ice {
            6
        } else {
            7
        };
        match p[10] {
            0 => Some(RAIN_KILN),
            6 => Some(ICE_KILN),
            _ => None,
        }
    }

    pub(super) fn quench_glass(&mut self, ice: bool) -> bool {
        // The drift receipt was regenerated after revision validation.
        // A whole charge must vitrify before any cost or output reaches the save.
        if !vitrifies(ice, true) {
            return false;
        }
        if ice {
            self.roots.kit.loose_special();
        }
        self.roots.timber -= 1;
        self.inventory[TILE_STONE as usize] -= 2;
        self.inventory[TILE_LUMEN as usize] += 1;
        true
    }
}

// Resolve one closed crucible on demand. Heat diffuses into the frost tip,
// which must melt before it can quench the charge. The protected tile shell
// isolates the kiln from the player's actual bank, lamp and tile journal.
fn vitrifies(ice: bool, lit: bool) -> bool {
    use crate::living_terrain::{LivingCell, LivingTerrainWorld2D, IGNITION_TEMP_D10};
    use crate::worldforge::cosmogenesis::materials::CosmoMatter as M;
    let mut kiln = LivingTerrainWorld2D::new(1);
    for x in 5..=9 {
        for y in 6..=8 {
            if x == 5 || x == 9 || y != 7 {
                kiln.set_matter(x, y, M::Stone, true);
            }
        }
    }
    let mut billet = LivingCell::from_matter(M::Timber);
    if lit {
        billet.temp_d10 = IGNITION_TEMP_D10;
    }
    kiln.set_cell(6, 7, billet);
    kiln.set_matter(7, 7, M::Stone, false);
    kiln.set_matter(8, 7, if ice { M::Ice } else { M::Water }, false);
    if kiln.step().ignitions != 1 || kiln.get(6, 7).matter != M::CharredWood {
        return false;
    }
    // Two stone make one full molten charge. A half charge cools to stone.
    kiln.set_matter(7, 7, M::Lava, false);
    for _ in 0..6 {
        let stats = kiln.step();
        if stats.reactions > 0 {
            return kiln.get(7, 7).matter == M::Obsidian && kiln.loaded_chunks() == 1;
        }
    }
    false
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn a_cold_kiln_never_vitrifies() {
        for frozen in [false, true] {
            assert!(!vitrifies(frozen, false));
            assert!(vitrifies(frozen, true));
        }
    }
}
