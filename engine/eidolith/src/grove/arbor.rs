// SPDX-License-Identifier: Apache-2.0
//! Regional work for the player's GRV1 roots. CHRONOS decides when a
//! distant bed can be visited. The world journal owns every deadline,
//! stage and unclaimed board, including on cold entry.
use super::{Root, VesperWorld, ANCIENT, MATURE, SAPLING, STUMP, TILE_MOSS};
use crate::{
    chronos::{ChronosConfig, ChronosError, ChronosRegion, ChronosWorld, InterestPoint},
    entropy::{EdgePolicy, EntropyCell, EntropyGeometry, EntropyMaterial, EntropyWorld},
    fluid::LIQUID_MAX,
    hyperion::{ChunkCoord, FidelityTier},
    worldforge::watershed::UNIFIED,
};

const PULSE: i64 = 30;
const BATCH: usize = 16;
const ATTEMPTS: usize = 4;
const CATCHUP: u32 = 4;

#[derive(Debug, Clone, Default)]
pub(crate) struct Arbor {
    // Only live regional clocks, retained for dwell and exit hysteresis.
    // No backup of stems, entities, water, seeds or harvests.
    regions: Vec<ChronosRegion>,
}

impl Arbor {
    fn schedule(
        &mut self,
        seed: i64,
        tick: i64,
        (x, y): Root,
        beds: &[(Root, i64, bool)],
    ) -> Result<(), ChronosError> {
        if beds.is_empty() {
            self.regions.clear();
            return Ok(());
        }
        let mut config = ChronosConfig::standard(seed as u64);
        config.max_regions = BATCH;
        config.max_catchup_ticks_per_frame = CATCHUP;
        config.min_dwell_ticks = 2;
        let mut clock = ChronosWorld::new(config)?;
        let pulse = (tick / PULSE) as u64;
        clock.simulate_absence(pulse - 1);
        clock.set_observers(vec![InterestPoint {
            observer_id: 1,
            x,
            y,
            full_radius_chunks: 1,
            reduced_radius_chunks: 3,
            aggregate_radius_chunks: 8,
        }]);
        let center = ChunkCoord::from_cell(x, y);
        let mut coords = Vec::with_capacity(beds.len());
        for &((rx, ry), due, watered) in beds {
            let c = ChunkCoord::from_cell(rx, ry);
            if clock.region(c).is_none() {
                let region = clock.ensure_region(c)?;
                // Tier history smooths movement while a bed is waiting.
                // At a decision rebuild from the saved clock and current
                // observer, exactly as on cold entry. A warm exit margin
                // must never let a root mature sooner than on reopen.
                let deciding = beds.iter().any(|&((a, b), deadline, _)| {
                    deadline <= tick && ChunkCoord::from_cell(a, b) == c
                });
                if !deciding {
                    if let Some(old) = self.regions.iter().position(|r| {
                        r.coord == c
                            && (1..=u64::from(CATCHUP)).contains(&pulse.saturating_sub(r.sim_clock))
                    }) {
                        *region = self.regions.swap_remove(old);
                    }
                }
                clock.set_region_override(c, None)?;
                coords.push(c);
            }
            // Very distant patches sleep until their final four pulses.
            // A live channel at maturity deserves an immediate reading.
            // A rotated batch cannot miss its tier's phase indefinitely.
            if due <= tick && (watered || tick - due >= 3 * PULSE) {
                clock.pin_critical_interaction(c, 1)?;
            } else if due.saturating_sub(tick) <= 4 * PULSE
                && center.x.abs_diff(c.x).max(center.y.abs_diff(c.y)) > 8
            {
                clock.set_region_override(c, Some(FidelityTier::RegionalAggregate))?;
            }
        }
        let result = clock.step_tick(None)?;
        debug_assert!(result.catchup_steps_run <= BATCH as u64 * u64::from(CATCHUP));
        self.regions.clear();
        self.regions
            .extend(coords.into_iter().filter_map(|c| clock.region(c).cloned()));
        Ok(())
    }

    fn ready(&self, (x, y): Root, tick: i64) -> bool {
        let c = ChunkCoord::from_cell(x, y);
        self.regions.iter().any(|r| {
            r.coord == c && r.tier != FidelityTier::Dormant && r.sim_clock == (tick / PULSE) as u64
        })
    }
}

impl VesperWorld {
    /// Last regional batch, pending roots, journalled standing trees,
    /// tall subset. Includes trees the player has started to fell.
    pub fn arbor_reading(&self) -> [i32; 4] {
        let mut counts = [self.roots.arbor.regions.len() as i32, 0, 0, 0];
        for t in self.roots.grove.stems.values() {
            match t.stage {
                STUMP | SAPLING => counts[1] += 1,
                MATURE | ANCIENT => {
                    counts[2] += 1;
                    counts[3] += i32::from(t.stage == ANCIENT);
                }
                _ => {}
            }
        }
        counts
    }

    pub(super) fn advance_groves(&mut self) {
        let tick = self.clock_ticks;
        let stems = &self.roots.grove.stems;
        if tick < PULSE || self.terrain_version() != UNIFIED || stems.is_empty() {
            return;
        }
        let foot = self.grove_foot();
        // Derive the rotation from save-owned time, not a resettable cursor.
        // Skip keys in the bounded 1024-entry journal, never world columns.
        let cycle = (tick / PULSE - 1) as u64;
        let batches = (stems.len() + BATCH - 1) / BATCH;
        let start = (cycle % batches as u64) as usize * BATCH;
        let mut beds = Vec::new();
        for (&p, t) in stems.iter().skip(start).take(BATCH) {
            if matches!(t.stage, STUMP | SAPLING) {
                beds.push((p, t.due, t.due <= tick && self.root_water(p).is_some()));
            }
        }
        if self
            .roots
            .arbor
            .schedule(self.seed, tick, foot, &beds)
            .is_err()
        {
            self.roots.arbor.regions.clear();
            return;
        }
        // Rotate within the batch as well so a blocked strip cannot
        // permanently starve a viable sapling on the same bank.
        let mut visits = 0;
        for i in 0..beds.len() {
            let wrap = (cycle / batches as u64 % beds.len() as u64) as usize;
            let (p, due, _) = beds[(i + wrap * ATTEMPTS) % beds.len()];
            if due > tick || foot.0.abs_diff(p.0) <= 24 || !self.roots.arbor.ready(p, tick) {
                continue;
            }
            if !self.ruin_reserved(p) && self.bare(p, 4) {
                self.grow_stem(p, self.roots.grove.stems[&p]);
            }
            visits += 1;
            if visits == ATTEMPTS {
                break;
            }
        }
    }

    fn root_water(&self, (x, y): Root) -> Option<[u16; 2]> {
        let water = [-1, 1].map(|dx| self.pool_depth(x + dx, y).unwrap_or(0));
        water.iter().any(|&v| v >= LIQUID_MAX / 4).then_some(water)
    }

    pub(super) fn deep_root(&self, p @ (x, y): Root) -> bool {
        if self.terrain_version() != UNIFIED {
            return false;
        }
        let Some(water) = self.root_water(p) else {
            return false;
        };
        if y != self.surface(x)
            || self.tile(x, y) != TILE_MOSS
            || self.edits.contains_key(&p)
            || !self.bare(p, 6)
            || (1..=6).any(|h| self.flowing(x, y - h))
        {
            return false;
        }
        self.world_plan()
            .and_then(|w| w.watershed.as_ref()?.column(x))
            .is_some_and(|c| infiltrates(water, c.moisture, c.heat))
    }
}

/// One closed, three-cell cross section at a growth decision only.
/// Soil separates the two live water readings. No flux, ice, temperature
/// or vegetation is copied back to the catchment. A healthy shoot can
/// choose the existing taller, harder, two-board-richer GRV1 stage.
fn infiltrates(water: [u16; 2], moisture: u16, heat: u16) -> bool {
    let Ok(mut bed) = EntropyWorld::new(
        3,
        1,
        EntropyGeometry::SideViewVertical,
        EdgePolicy::ClosedReflective,
        1,
    ) else {
        return false;
    };
    // Watershed uses 12-bit climate. Typical woodland heat 2300 gives
    // 20 C. A frozen channel won't feed a root even in very damp soil.
    let temperature = ((i32::from(heat) - 1100) / 6).clamp(-100, 470) as i16;
    let retained = (u32::from(moisture) * 1000 / 4095) as u16;
    for (x, depth) in [water[0], 0, water[1]].into_iter().enumerate() {
        let cell = EntropyCell {
            water_mu: depth.into(),
            material: if x == 1 {
                EntropyMaterial::Soil
            } else {
                EntropyMaterial::Air
            },
            temp_d10: temperature,
            soil_moisture_mu: retained,
            ..Default::default()
        };
        if bed.set_cell(x as i32, 0, cell).is_err() {
            return false;
        }
    }
    let initial = bed.total_h2o_mu();
    initial > 0
        && bed.step_tick(None).is_ok()
        && bed.total_h2o_mu() == initial
        && bed
            .get_cell(1, 0)
            .is_some_and(|root| root.vegetation_mu > 0 && root.soil_moisture_mu > retained.min(999))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::grove::{Stem, CAP};
    use crate::{genesis::Size, worldforge::WorldKey};

    #[test]
    fn clock_layers_hold_at_the_boundary_and_do_not_replay_long_absence() {
        let mut arbor = Arbor::default();
        let beds = [
            ((0, 0), 1800, false),
            ((-32, 0), 1800, false),
            ((64, 0), 1800, false),
            ((192, 0), 1800, false),
            ((0, 1), 1800, false),
        ];
        arbor.schedule(1, 30, (0, 0), &beds).unwrap();
        assert_eq!(arbor.regions.len(), 4);
        use FidelityTier::*;
        assert_eq!(
            arbor.regions.iter().map(|r| r.tier).collect::<Vec<_>>(),
            [Full, Reduced, RegionalAggregate, Dormant]
        );
        assert!(arbor.ready((0, 0), 30));
        assert!(!arbor.ready((-32, 0), 30));
        assert!(!arbor.ready((64, 0), 30));
        for now in [60, 90, 120] {
            arbor.schedule(1, now, (0, 0), &beds).unwrap();
            assert_eq!(arbor.ready((-32, 0), now), now % 60 == 0);
            assert_eq!(arbor.ready((64, 0), now), now % 120 == 0);
            assert!(!arbor.ready((192, 0), now));
        }
        arbor.schedule(1, 150, (32, 0), &beds).unwrap();
        assert_eq!(arbor.regions[0].tier, Full, "one chunk exit margin");
        arbor.schedule(1, 180, (48, 0), &beds).unwrap();
        assert_eq!(arbor.regions[0].tier, Reduced);
        let tick = 30_000_000_030;
        arbor
            .schedule(1, tick, (0, 0), &[((192, 0), tick, true)])
            .unwrap();
        assert!(arbor.ready((192, 0), tick));
        assert_eq!(arbor.regions[0].events_executed, 0);
        assert_eq!(arbor.regions[0].catchup_backlog_ticks, 0);
        arbor.schedule(1, tick + PULSE, (0, 0), &[]).unwrap();
        assert!(arbor.regions.is_empty());
    }

    #[test]
    fn a_moss_bank_needs_liquid_water_and_soil_that_can_hold_it() {
        assert!(infiltrates([250, 0], 1600, 2300));
        assert!(infiltrates([0, 250], 1600, 2300));
        assert!(!infiltrates([0, 0], 1600, 2300));
        assert!(!infiltrates([1000, 1000], 300, 2300));
        assert!(!infiltrates([1000, 1000], 3300, 750));
        assert!(infiltrates([1000, 1000], 4095, 2400));
    }

    #[test]
    fn changing_tiers_at_the_deadline_matches_a_cold_reopen() {
        let mut warm = Arbor::default();
        let beds = [((0, 0), 90, false)];
        warm.schedule(1, 30, (0, 0), &beds).unwrap();
        warm.schedule(1, 60, (32, 0), &beds).unwrap();
        assert_eq!(warm.regions[0].tier, FidelityTier::Full);
        for tick in [90, 120] {
            let mut cold = Arbor::default();
            for runs in [&mut warm, &mut cold] {
                runs.schedule(1, tick, (32, 0), &beds).unwrap();
                assert_eq!(runs.ready((0, 0), tick), tick == 120);
            }
            assert_eq!(warm.regions, cold.regions);
        }
    }

    #[test]
    fn full_journal_has_fixed_work_and_blocked_roots_never_consume_resources() {
        let key = WorldKey {
            id: [38; 16],
            seed: 541,
            size: Size::Medium,
        };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        let mut candidates = Vec::new();
        w.roots.grove.axe = 1;
        // A rock shelf which was viable in the opening rain may be dry
        // by the time its turn comes. Use moss and full skylight here.
        for x in -1900..1900 {
            let p = (x, w.surface(x));
            if (x - w.x as i32).abs() <= 24
                || w.tile(x, p.1) != TILE_MOSS
                || !w.bare(p, 8)
                || w.ruin_reserved(p)
            {
                continue;
            }
            let index = w.roots.grove.stems.len();
            let t = Stem {
                species: 8,
                stage: SAPLING,
                hp: 0,
                lean: 1,
                yield_left: 0,
                due: 1,
            };
            w.roots.grove.stems.insert(p, t);
            if index % BATCH == BATCH - 1 {
                candidates.push(p);
            } else {
                w.edits
                    .insert((x, p.1 - 3), crate::vesper_world::TILE_STONE);
            }
            if index + 1 == CAP {
                break;
            }
        }
        assert_eq!(w.arbor_reading(), [0, CAP as i32, 0, 0]);
        let initial = (w.roots.timber, w.roots.grove.seeds);
        for i in 1..=CAP / ATTEMPTS {
            let before = w.arbor_reading()[2];
            w.clock_ticks = i as i64 * PULSE;
            w.grove_tick();
            let after = w.arbor_reading();
            assert!(after[0] <= BATCH as i32);
            assert!(after[2] - before <= ATTEMPTS as i32);
        }
        for &p in &candidates {
            assert_eq!(w.roots.grove.stems[&p].stage, MATURE, "missed {p:?}");
        }
        assert_eq!(w.arbor_reading()[2], candidates.len() as i32);
        assert_eq!((w.roots.timber, w.roots.grove.seeds), initial);
    }
}
