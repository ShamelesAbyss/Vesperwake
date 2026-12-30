// SPDX-License-Identifier: Apache-2.0
//! Local, read-only soil samples for grazers and coppices. The scratch
//! strip never enters WLD1. Terrain, catchments, roots and visitors remain
//! the sole owners of their material, deadlines and movement.
use super::{center, neighbours::REST, Visitor};
use crate::{
    biosphere_v2::SideViewBiosphereAdapter,
    fluid::LIQUID_MAX,
    living_terrain::{LivingCell, LivingTerrainWorld2D},
    vesper_world::{VesperWorld, TILE_AIR, TILE_MOSS},
    worldforge::{cosmogenesis::CosmoMatter, watershed::UNIFIED},
};

const RADIUS: i32 = 6;
const COLS: usize = 2 * RADIUS as usize + 1;
const BEAT: i64 = 30;
const IRRIGATED: usize = 4;

#[derive(Default)]
pub(super) struct Meadow {
    scratch: Option<Box<LivingTerrainWorld2D>>,
    stamp: Option<(i64, i64, i32)>,
    eligible: i32,
    moisture: [u8; COLS],
    irrigated: u16,
    #[cfg(test)]
    paused: bool,
}

// Discard scratch storage on clone. The visible reading is a snapshot,
// independent of any subsequent writes through the other world.
impl Clone for Meadow {
    fn clone(&self) -> Self {
        Self {
            stamp: self.stamp,
            eligible: self.eligible,
            moisture: self.moisture,
            irrigated: self.irrigated,
            ..Self::default()
        }
    }
}

impl std::fmt::Debug for Meadow {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_tuple("Meadow").field(&self.stamp).finish()
    }
}

impl Meadow {
    fn sample(
        &mut self,
        cells: [LivingCell; COLS],
        beds: [Option<(usize, LivingCell)>; IRRIGATED],
    ) {
        let inner = self
            .scratch
            .get_or_insert_with(|| Box::new(LivingTerrainWorld2D::new(1)));
        let mut side = SideViewBiosphereAdapter { inner };
        // The engine runs its vegetation pass every thirtieth step. Use
        // exactly one such opportunity per elapsed half second. Between
        // pulses no new matter is admitted and the single strip sleeps.
        let mut idle_visits = 0;
        for _ in 1..BEAT {
            idle_visits += side.step().cells_visited;
        }
        // At most the 17 beds which grew on the preceding pulse
        // require cleanup. No neighbor media or heat diffusion.
        debug_assert!(idle_visits <= (COLS + IRRIGATED) as u32);
        // Local coordinates are 1..13 at row 8 in ONE chunk, independent
        // of world size. Overwrite all cells, including old or vacant sites.
        // No moving media or heat sources: neighbors stay at ambient and
        // only this row plus its four-neighbor fringe can be marked dirty.
        for (i, cell) in cells.into_iter().enumerate() {
            side.inner.set_cell(1 + i as i32, 8, cell);
        }
        // A second, isolated row in the same chunk measures germination
        // at the wheel. It must not inflate the pasture survey or change
        // animal navigation. No liquid enters this scratch projection.
        if self.irrigated != 0 || beds.iter().any(Option::is_some) {
            for (i, site) in beds.iter().enumerate() {
                side.inner
                    .set_cell(1 + i as i32, 12, site.map(|(_, c)| c).unwrap_or_default());
            }
        }
        let step = side.step();
        self.irrigated = 0;
        for (i, site) in beds.into_iter().enumerate() {
            if let Some((idx, _)) = site {
                if side.inner.get(1 + i as i32, 12).vegetation > 0 {
                    self.irrigated |= 1 << idx;
                }
            }
        }
        debug_assert_eq!(side.inner.loaded_chunks(), 1);
        debug_assert!(step.cells_visited <= (3 * (COLS + IRRIGATED) + 4) as u32);
        for (i, score) in self.moisture.iter_mut().enumerate() {
            let cell = side.inner.get(1 + i as i32, 8);
            *score = if cell.vegetation > 0 {
                cell.moisture
            } else {
                0
            };
        }
        debug_assert_eq!(
            step.growth_events as i32,
            self.growing() + self.irrigated.count_ones() as i32
        );
    }

    fn growing(&self) -> i32 {
        self.moisture.iter().filter(|&&m| m != 0).count() as i32
    }
}

impl VesperWorld {
    fn in_meadow(&self) -> bool {
        let x = self.x.floor() as i32;
        self.terrain_version() == UNIFIED
            && self.wild.hunt.is_none()
            && self.bell.view.site.is_none()
            && !self.road.down()
            && self.roots.hearth.hp > 0
            && self.surface(x).abs_diff((self.y + 0.72).round() as i32) <= 6
    }

    fn meadow_water(&self, x: i32, y: i32) -> bool {
        match self.pool_depth(x, y) {
            Some(depth) => depth > 0,
            None => {
                self.tile(x, y) == TILE_AIR
                    && self
                        .continental_cell(x, y)
                        .is_some_and(|cell| cell.matter == crate::genesis::Matter::Water)
            }
        }
    }

    pub(super) fn meadow_beat(&mut self) {
        #[cfg(test)]
        if self.wild.meadow.paused {
            return;
        }
        if self.clock_ticks <= 0 || self.clock_ticks % BEAT != 0 {
            return;
        }
        let cx = self.x.floor() as i32;
        let stamp = (self.clock_ticks, self.terrain_epoch, cx);
        if self.wild.meadow.stamp == Some(stamp) {
            return;
        }
        self.wild.meadow.stamp = None;
        if !self.in_meadow() {
            return;
        }
        let Some(land) = self.world_plan().and_then(|plan| plan.watershed.as_ref()) else {
            return;
        };
        let foot = (self.y + 0.72).round() as i32;
        let mut beds = [LivingCell::default(); COLS];
        let mut eligible = 0;
        let mut wheel = [None; IRRIGATED];
        for (idx, bed) in beds.iter_mut().enumerate() {
            let x = cx + idx as i32 - RADIUS;
            let Some(column) = land.column(x) else {
                continue;
            };
            let y = self.surface(x);
            if y.abs_diff(foot) > 5
                || self.edits.contains_key(&(x, y))
                || self.tile(x, y) != TILE_MOSS
                || self.ruin_reserved((x, y))
                || self.meadow_water(x, y - 1)
                || (1..=4).any(|up| self.tile(x, y - up) != TILE_AIR)
            {
                continue;
            }
            eligible += 1;
            *bed = LivingCell::from_matter(CosmoMatter::Topsoil);
            // Available moisture is the fraction retained by warm roots.
            // A bank draws from live water, never the original lake after
            // drainage. Do not inject water or start a parallel fluid pass.
            // A cut channel can be below the rim and still wet the side
            // of the root. Require wading depth on that face so a residual
            // film cannot sustain it. Keep surface water and rain as before.
            let wet = self.weather_is_rain(x)
                || [-1, 1].into_iter().any(|d| {
                    self.meadow_water(x + d, y - 1)
                        || self
                            .pool_depth(x + d, y)
                            .is_some_and(|v| v >= LIQUID_MAX / 4)
                });
            // Watershed is 12-bit. At normal warmth 2100/4095
            // reaches the engine's threshold, or 840 after rain.
            let available = u32::from(column.moisture) / 21 + 60 * u32::from(wet);
            let warmth = u32::from(column.heat).min(1200);
            bed.moisture = (available * warmth / 1200) as u8;
            if let Some(slot) = self.wheel_bed((x, y)) {
                // A working bed has at least the moisture of rain on
                // warm, viable soil. Frost still inhibits germination.
                let mut tended = *bed;
                tended.moisture = (available.max(160) * warmth / 1200) as u8;
                wheel[slot] = Some((idx, tended));
            }
        }
        let pasture = &mut self.wild.meadow;
        pasture.eligible = eligible;
        if eligible > 0 {
            pasture.sample(beds, wheel);
        } else {
            pasture.moisture.fill(0);
            pasture.irrigated = 0;
        }
        pasture.stamp = Some(stamp);
    }

    /// A measured pasture of 0/0 is different from no recent reading.
    pub(crate) fn pasture_reading(&self) -> Option<(i32, i32)> {
        let (tick, epoch, cx) = self.wild.meadow.stamp?;
        ((0..BEAT).contains(&(self.clock_ticks - tick))
            && self.terrain_epoch == epoch
            && cx.abs_diff(self.x.floor() as i32) <= RADIUS as u32
            && self.in_meadow())
        .then(|| {
            let m = &self.wild.meadow;
            (m.eligible, m.growing())
        })
    }

    fn fresh_strip(&self) -> Option<i32> {
        let (_, growing) = self.pasture_reading()?;
        let (_, _, cx) = self.wild.meadow.stamp?;
        (growing > 0).then_some(cx - RADIUS)
    }

    pub(crate) fn irrigated_cutting(&self, p: (i32, i32)) -> bool {
        let m = &self.wild.meadow;
        if m.irrigated == 0 || self.pasture_reading().is_none() {
            return false;
        }
        let Some((_, _, cx)) = m.stamp else {
            return false;
        };
        let idx = (p.0 - (cx - RADIUS)) as usize;
        idx < COLS && m.irrigated & (1 << idx) != 0 && self.wheel_bed(p).is_some()
    }

    pub(crate) fn fresh_cutting(&self, (x, y): (i32, i32)) -> bool {
        let Some(left) = self.fresh_strip() else {
            return false;
        };
        self.wild
            .meadow
            .moisture
            .get((x - left) as usize)
            .is_some_and(|&v| v > 0)
            && y == self.surface(x)
            && !self.meadow_water(x, y - 1)
    }

    // A last resort after hazards, shelter, social behavior, real sprigs
    // and flight. Follow a richer patch at walking speed. REST is the actual
    // resting pose, never FEED (which promises an interactive herb).
    pub(super) fn meadow_goal(&self, v: Visitor) -> Option<(i32, (i32, i32))> {
        let left = self.fresh_strip()?;
        let (x, y) = (v.actor.x.div_euclid(16), v.actor.y.div_euclid(16));
        if !(left - 4..=left + COLS as i32 - 1 + 4).contains(&x) {
            return None;
        }
        let mut best = None;
        let mut rank = 0;
        for sign in [1, -1] {
            for distance in 0..=4 {
                let tx = x + sign * distance;
                if !self.visitor_cell(v.kind, tx, y) {
                    // The deck connects patches but cannot grow forage.
                    if self.grazer_span(v.kind, tx, y) {
                        continue;
                    }
                    break;
                }
                if v.root.0.abs_diff(tx) > 5 || self.surface(tx) != y + 1 {
                    continue;
                }
                let score = self
                    .wild
                    .meadow
                    .moisture
                    .get((tx - left) as usize)
                    .copied()
                    .unwrap_or(0);
                let worth = i32::from(score) - distance * 3;
                if worth > rank {
                    best = Some(if distance == 0 {
                        (REST, (v.actor.x, v.actor.y))
                    } else {
                        (1, (center(tx), center(y)))
                    });
                    rank = worth;
                }
            }
        }
        best
    }
}

#[cfg(test)]
mod tests;
