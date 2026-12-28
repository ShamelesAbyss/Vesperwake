// SPDX-License-Identifier: Apache-2.0
//! Tall dry shale halls. A pair of hung lights can resonate with one
//! original iron vein. The normal held pick owns its sole depletion record.
use super::{hollow_sun::SUN, VesperWorld};
use crate::{
    genesis::Matter,
    materials::CanonicalMaterial::IronOre,
    vesper_world::{MAX_EDITS, TILE_AIR, TILE_LUMEN, TILE_STONE},
    worldforge::{watershed::UNIFIED, world_plan::UndergroundBiomeId::DeepCrystalShale},
};

pub(super) const CHR1: i32 = 0x4348_5231;

#[cfg(test)]
mod tests;

impl VesperWorld {
    // A run of at most thirteen real, contiguous columns. The roof nibble
    // encodes floor - roof - 9, the floor pair encodes the local step + 2.
    // Absent outer columns leave both fields zero. No invented ceiling.
    fn chorus_column(&self, out: &mut [i32; 13], i: i32, cached: bool) -> bool {
        let (x, y) = (out[1] + i - 6, out[2]);
        let unlined =
            |row| !self.panel(x, row) && !self.has_platform(x, row) && !self.flowing(x, row);
        let mut bottom = y - 1;
        while bottom <= y + 1 && self.tile(x, bottom) == TILE_AIR {
            bottom += 1;
        }
        if bottom > y + 1
            || !unlined(bottom)
            || self.edits.contains_key(&(x, bottom))
            || !matches!(self.tile(x, bottom), TILE_STONE | TILE_LUMEN)
        {
            return false;
        }
        let mut roof = bottom - 1;
        let mut lamp = 0;
        while roof >= y - 24 {
            if !unlined(roof) {
                return false;
            }
            let fast = cached && (3..=9).contains(&i) && (y - 9..=y - 3).contains(&roof);
            if !fast
                && !self
                    .continental_cell(x, roof)
                    .is_some_and(|c| c.matter == Matter::Air)
            {
                // An extracted iron socket can leave the real floor one step lower.
                if roof != y || !self.spent_iron_socket(x, y) || !self.open_dry((x, y)) {
                    break;
                }
            }
            if self.edits.contains_key(&(x, roof)) && self.tile(x, roof) != TILE_AIR {
                if roof != y - 3 || !matches!(i, 4 | 8) || !self.is_placed_lumen(x, roof) {
                    return false;
                }
                lamp = if i == 4 { 1 } else { 2 };
            }
            roof -= 1;
        }
        let height = y - 9 - roof;
        if !(1..=15).contains(&height)
            || self.edits.contains_key(&(x, roof))
            || !matches!(self.tile(x, roof), TILE_STONE | TILE_LUMEN)
        {
            return false;
        }
        out[3 + (i / 7) as usize] |= height << (4 * (i % 7));
        out[5] |= (bottom - y + 2) << (2 * i);
        if self.tile(x, roof) == TILE_LUMEN {
            out[6] |= 1 << i;
        }
        if self.tile(x, bottom) == TILE_LUMEN {
            out[7] |= 1 << i;
        }
        if self.mineral_at(x, bottom) == IronOre {
            out[8] |= 1 << i;
        }
        out[9] |= lamp;
        true
    }

    fn chorus_hall(&self, x: i32, y: i32) -> Option<[i32; 13]> {
        let mut out = [0; 13];
        out[..3].copy_from_slice(&[CHR1, x, y]);
        let cached = self.view_proves_air(x - 3, y - 9, 7);
        for i in [6, 4, 8, 5, 7, 3, 9] {
            if !self.chorus_column(&mut out, i, cached) {
                return None;
            }
        }
        for side in [-1, 1] {
            for d in 4..=6 {
                if !self.chorus_column(&mut out, 6 + side * d, false) {
                    break;
                }
            }
        }
        let hero = self.x.floor() as i32;
        if out[6] == 0 || out[5] >> (2 * (hero - x + 6)) & 3 == 0 {
            return None;
        }
        let live = out[9] == 3
            && out[8] & 0xc0 == 0xc0
            && self.mineral_at(x, y) == IronOre
            && self.mineral_at(x + 1, y) == IronOre
            && hero != x
            && (self.y + 0.72).round() as i32 == y
            && self.is_grounded()
            && self.roots.active
            && !self.wild.action.riding
            && self.wild.action.anchor.is_none()
            && self.iron <= MAX_EDITS as i32 - 2
            && self.edits.len() < MAX_EDITS
            && self.reachable(x, y)
            && self.drift_clear(x, y)
            && self.mineable_material(x, y);
        out[10] = if self.spent_iron_socket(x, y) {
            4
        } else if live {
            3
        } else {
            out[9].count_ones() as i32
        };
        out[11] = self.clock_ticks.rem_euclid(240) as i32;
        Some(out)
    }

    // Never replace an earlier cave or animal signal. Probe only on the
    // same shale ledge or its short jump arc. Cost is capped even in a seam.
    pub(super) fn chorusglass_frame(&self, page: &mut [i32; 28]) {
        // Only an unlit Hollow Sun can share its unused tail. The lens
        // keeps the original header, and a lit lens always wins the site.
        let dormant = page[0] == SUN
            && page[3] == 0
            && self.tile(page[1], page[2]) == TILE_LUMEN
            && !self.edits.contains_key(&(page[1], page[2]));
        if (page[0] != 0 && !dormant)
            || page[15] != 0
            || self.terrain_version() != UNIFIED
            || self.roots.hearth.hp <= 0
            || self.road.down()
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
        {
            return;
        }
        let cx = self.x.floor() as i32;
        let floor = (self.y + 0.72).round() as i32;
        if floor < self.surface(cx) + 12
            || self.deep_cell_meta(cx, floor).biome != DeepCrystalShale
            || !self.open_dry((cx, self.y.floor() as i32))
        {
            return;
        }
        let Some(land) = self.world_plan().and_then(|p| p.watershed.as_ref()) else {
            return;
        };
        let mut budget = 2;
        let mut best = (0, 0);
        let below = if self.is_grounded() { 1 } else { 5 };
        for y in floor - 1..=floor + below {
            let row = self.absolute(y);
            for delta in [0, -1, 1, -2, 2, -3, 3, -4, 4, -5, 5, -6, 6] {
                let x = cx + delta;
                if !land.vein(x, row) && land.atlas.as_deref().and_then(|a| a.ore(x, row)).is_none()
                {
                    continue;
                }
                if self.virgin_mineral(x, y) != IronOre
                    || self.virgin_mineral(x - 1, y) == IronOre
                    || self.virgin_mineral(x + 1, y) != IronOre
                    || self.natural(x, y - 1) != TILE_AIR
                    || self.natural(x + 1, y - 1) != TILE_AIR
                {
                    continue;
                }
                if let Some(hall) = self.chorus_hall(x, y) {
                    let rank = (i32::from(hall[10] == 3), 1 + hall[9].count_ones());
                    if rank > best {
                        page[15..].copy_from_slice(&hall);
                        best = rank;
                        if rank.0 == 1 {
                            return;
                        }
                    }
                }
                budget -= 1;
                if budget == 0 {
                    return;
                }
            }
        }
    }
}
