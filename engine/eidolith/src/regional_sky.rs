// SPDX-License-Identifier: Apache-2.0
//! Presentation only. Samples immutable climate columns on the world worker.
//! Never alter TRL1, the habitat at a creature, a save, or an interaction.
use crate::{vesper_world::VesperWorld, worldforge::world_plan::UndergroundBiomeId};

use crate::{
    kinetic_bodies::raycast_tiles, lumen_atmosphere::BiomeAtmosphereWeights,
    resonance_acoustics::trace_acoustic_path, worldforge::cosmogenesis::CosmoMatter,
};

#[cfg(feature = "lumen-render")]
use crate::lumen_aion::{EnvWeights, RegionalEnvironmentKernel};
#[cfg(not(feature = "lumen-render"))]
use crate::lumen_atmosphere::{
    AtmosphereBlender as RegionalEnvironmentKernel, BiomeAtmosphereWeights as EnvWeights,
};

// Read the live edit journal and water surface on the simulation thread.
// The audio callback only receives the computed gain and ambience controls.
fn matter(w: &VesperWorld, x: i32, y: i32) -> CosmoMatter {
    match w.tile(x, y) {
        0 if w.flowing(x, y) => CosmoMatter::Water,
        0 => CosmoMatter::Air,
        1 => CosmoMatter::Topsoil,
        2 => CosmoMatter::Soil,
        4 => CosmoMatter::CrystalHost,
        _ => CosmoMatter::Stone,
    }
}

pub(crate) fn spatial_gain(w: &VesperWorld, dx: f32, dy: f32) -> f32 {
    if w.terrain_version() < 4 || !(2.25..=576.0).contains(&(dx * dx + dy * dy)) {
        return 1.0;
    }
    let x = w.x as f32;
    let y = w.y as f32;
    let path = trace_acoustic_path(
        (x + dx).floor() as i32,
        (y + dy).floor() as i32,
        x.floor() as i32,
        y.floor() as i32,
        |a, b| matter(w, a, b),
    );
    // Remove distance attenuation already handled by the stereo panner.
    let through = (path.occlusion_gain * (1.0 + path.distance * 0.045)).min(1.0);
    (through.sqrt() + path.enclosure * (1.0 - through) * 0.16).clamp(0.24, 1.0)
}

fn ceiling(w: &VesperWorld, x: i32, y: i32) -> bool {
    // A ray traverses quarter tiles. Query each crossed cell only once.
    let mut last = (i32::MIN, CosmoMatter::Air);
    raycast_tiles(x as f32 + 0.5, y as f32 - 1.5, 0.0, -1.0, 6.0, |a, b| {
        if b != last.0 {
            last = (b, matter(w, a, b));
        }
        last.1
    })
    .is_some()
}

const ENTER: u32 = 54;
const LEAVE: u32 = 40;
const RUN: u8 = 4;
// The surface uses a contiguous ring of alternate columns. The 61-column
// footprint fits the original 32-slot cache and costs one new climate read
// per two tiles at walking speed. Gallery and high-altitude probes are more
// expensive and deliberately retain the original, tighter 17-sample budget.
const SURFACE_OFFSETS: [i32; 31] = [
    -30, -28, -26, -24, -22, -20, -18, -16, -14, -12, -10, -8, -6, -4, -2, 0, 2, 4, 6, 8, 10, 12,
    14, 16, 18, 20, 22, 24, 26, 28, 30,
];
const SURFACE_RUN: u8 = 10;
const DEPTH_OFFSETS: [i32; 17] = [
    -22, -16, -12, -10, -8, -6, -4, -2, 0, 2, 4, 6, 8, 10, 12, 16, 22,
];

#[derive(Default)]
pub(crate) struct RegionalSky {
    atmosphere: Option<RegionalEnvironmentKernel>,
    target: Option<EnvWeights>,
    zenith: i32,
    active: u8,
    candidate: u8,
    votes: u8,
    from: i32,
    below: bool,
    observed: Option<(i32, i32, bool, i64)>,
    columns: [Option<(i32, u8)>; 32],
    samples: [u8; SURFACE_OFFSETS.len()],
    last_x: Option<i32>,
    switches: i32,
    reads: i32,
    local: u8,
    local_changes: i32,
    support: i32,
    neighbor: u8,
    share: u8,
    shelter: u8,
}

impl RegionalSky {
    pub fn region(&self) -> u8 {
        self.active
    }

    pub fn approach(&self) -> (u8, u8, u8) {
        (self.neighbor, self.share, self.shelter)
    }

    // Optional presentation suffix in the unused words of the grove key.
    pub fn report(&self, words: &mut [i32; 28]) {
        words[15] = self.zenith;
        words[6..12].copy_from_slice(&[
            i32::from(self.active),
            self.switches,
            self.reads,
            i32::from(self.local),
            self.local_changes,
            self.support,
        ]);
        words[12..15].copy_from_slice(&[
            self.neighbor.into(),
            self.share.into(),
            self.shelter.into(),
        ]);
    }
    fn enclosed(depth: i32, roof: bool, prior: bool) -> bool {
        depth
            >= match (roof, prior) {
                (true, true) => 4,
                (true, false) => 8,
                (false, true) => 8,
                (false, false) => 15,
            }
    }
    pub fn observe(&mut self, w: &VesperWorld, x: i32, y: i32) {
        let depth = y - w.surface(x);
        let roof = (4..15).contains(&depth)
            && [-1, 0, 1]
                .into_iter()
                .filter(|dx| ceiling(w, x + dx, y))
                .count()
                >= 2;
        self.below = Self::enclosed(depth, roof, self.below);
        // A shaft admits daylight substantially farther than a roofed gallery.
        // A shallow dip or a jump on a slope carries no subterranean tint.
        self.shelter = Self::shade(depth, roof);
        let sky = depth < -12 && matches!(w.field_region(x, y, UndergroundBiomeId::None), 16..=20);
        let row = if self.below || sky { y } else { i32::MIN };
        // The sample window is centered on even columns. Reuse it on the
        // intervening step, including the more expensive underground path.
        let key = (x.div_euclid(2), row, self.below, w.terrain_epoch);
        if self.observed != Some(key) {
            let climate = w
                .world_plan()
                .and_then(|p| p.watershed.as_ref())
                .and_then(|land| land.forge_plan())
                .map(|plan| {
                    // Align the physical climate to the graded bank.
                    BiomeAtmosphereWeights::sample_from_plan(plan, x, plan.surface_y(x) + depth)
                });
            let center = x.div_euclid(2) * 2;
            let offsets: &[i32] = if row == i32::MIN {
                &SURFACE_OFFSETS
            } else {
                &DEPTH_OFFSETS
            };
            for (i, &dx) in offsets.iter().enumerate() {
                let col = center + dx;
                let id = if row == i32::MIN {
                    let slot = &mut self.columns[col.div_euclid(2).rem_euclid(32) as usize];
                    if let Some((_, id)) = slot.filter(|(k, _)| *k == col) {
                        id
                    } else {
                        let id =
                            w.field_region(col, w.surface(col), UndergroundBiomeId::None) as u8;
                        self.reads = self.reads.saturating_add(1);
                        *slot = Some((col, id));
                        id
                    }
                } else {
                    let kind = if self.below {
                        w.deep_cell_meta(col, y).biome
                    } else {
                        UndergroundBiomeId::None
                    };
                    self.reads = self.reads.saturating_add(1);
                    w.field_region(col, y, kind) as u8
                };
                self.samples[i] = id;
            }
            self.observed = Some(key);
            #[cfg(feature = "lumen-render")]
            {
                self.target = Some(self.weighted_light(offsets, row == i32::MIN, climate));
            }
            #[cfg(not(feature = "lumen-render"))]
            {
                self.target = climate;
            }
        }
        if self.last_x.is_some_and(|old| old.abs_diff(x) > 30) {
            self.atmosphere = None;
        }
        if let Some(target) = self.target {
            let tint = self.light(target);
            let time = w.clock_ticks.rem_euclid(14_400) as f32 / 14_400.0;
            let [red, green, blue] = tint.sky_zenith_rgb(time + 0.225);
            self.zenith = i32::from_be_bytes([0, red, green, blue]);
            self.shelter = self.shelter.max((tint.cavern * 65.0) as u8);
        }
        self.select(x);
    }
    // Smooth the *observed* field, never a new set of terrain queries.
    // These are lighting responses, not classifications. Light from the
    // canopy is cool, an exposed fan is warm, flooded galleries stay blue.
    #[cfg(feature = "lumen-render")]
    fn weighted_light(
        &self,
        offsets: &[i32],
        surface: bool,
        climate: Option<BiomeAtmosphereWeights>,
    ) -> EnvWeights {
        let mut window = [EnvWeights::default(); SURFACE_OFFSETS.len()];
        let mut used = 0;
        let mut total = 0.0;
        for (i, &dx) in offsets.iter().enumerate() {
            let id = self.coherent_sample(i, offsets.len(), surface);
            let [coastal, highland, arid, cavern, thermal] = match id {
                1 => [0.72, 0.28, 0., 0., 0.],
                2 => [0.12, 0.35, 0.53, 0., 0.],
                3 | 4 | 16..=20 => [0., 1., 0., 0., 0.],
                5 => [0., 0., 1., 0., 0.],
                6 => [0.25, 0.32, 0.43, 0., 0.],
                7 | 8 => [1., 0., 0., 0., 0.],
                12 | 21 | 23 => [0.32, 0., 0., 0.68, 0.],
                14 | 15 => [0., 0., 0., 0.18, 0.82],
                9..=11 | 13 | 22 => [0., 0., 0., 1., 0.],
                _ => continue,
            };
            // The AION sampler averages its input. Weight by distance
            // first and divide by mean kernel mass after reduction.
            let weight = Self::points(dx, surface) as f32 / 20.0;
            window[used] = EnvWeights {
                coastal: coastal * weight,
                highland: highland * weight,
                arid: arid * weight,
                cavern: cavern * weight,
                thermal: thermal * weight,
            };
            total += weight;
            used += 1;
        }
        let avg = RegionalEnvironmentKernel::sample_weighted_window(&window[..used]);
        let scale = if used > 0 { used as f32 / total } else { 1.0 };
        let lit = |field: f32, plan: fn(BiomeAtmosphereWeights) -> f32| {
            let light = field * scale;
            climate
                .map_or(light, |raw| light * 0.68 + plan(raw) * 0.32)
                .clamp(0., 1.)
        };
        EnvWeights {
            coastal: lit(avg.coastal, |w| w.coastal),
            highland: lit(avg.highland, |w| w.highland),
            arid: lit(avg.arid, |w| w.arid),
            cavern: lit(avg.cavern, |w| w.cavern),
            thermal: lit(avg.thermal, |w| w.thermal),
        }
    }

    #[cfg(not(feature = "lumen-render"))]
    fn light(&mut self, target: EnvWeights) -> BiomeAtmosphereWeights {
        self.atmosphere
            .get_or_insert_with(|| RegionalEnvironmentKernel::new(target, 0.12))
            .step_toward(target)
    }

    #[cfg(feature = "lumen-render")]
    fn light(&mut self, target: EnvWeights) -> BiomeAtmosphereWeights {
        // Six game ticks at 60 Hz, independent of callback rate. Preserve
        // AION's velocity through a mid-blend reversal or a third climate.
        let kernel = self
            .atmosphere
            .get_or_insert_with(|| RegionalEnvironmentKernel::new(target, 0.18));
        let e = kernel.step_toward(target, 0.1);
        BiomeAtmosphereWeights {
            coastal: e.coastal,
            highland: e.highland,
            arid: e.arid,
            cavern: e.cavern,
            thermal: e.thermal,
        }
    }

    fn points(dx: i32, surface: bool) -> u32 {
        (if surface { 20 } else { 12 }) - dx.unsigned_abs() / 2
    }

    fn coherent_sample(&self, index: usize, len: usize, surface: bool) -> u8 {
        // Close a one-sample hole without changing the local habitat.
        if surface
            && index > 0
            && index + 1 < len
            && self.samples[index - 1] == self.samples[index + 1]
            && self.samples[index - 1] != 0
        {
            self.samples[index - 1]
        } else {
            self.samples[index]
        }
    }

    fn shade(depth: i32, roof: bool) -> u8 {
        if roof {
            ((depth.clamp(3, 13) - 3) * 10) as u8
        } else {
            ((depth.clamp(6, 21) - 6) * 100 / 15) as u8
        }
    }
    fn select(&mut self, x: i32) {
        let previous = (self.active, self.neighbor, self.share);
        self.neighbor = 0;
        self.share = 0;
        let mut weight = [0u32; 24];
        let mut extent = [0u8; 24];
        let mut broad = [false; 24];
        let mut start = 0;
        let mut total = 0;
        let mut last = 0;
        let mut run = 0;
        let surface = self.observed.map_or(true, |(_, row, _, _)| row == i32::MIN);
        let offsets: &[i32] = if surface {
            &SURFACE_OFFSETS
        } else {
            &DEPTH_OFFSETS
        };
        let center = offsets.len() / 2;
        let landed = self.last_x.replace(x).is_some_and(|p| p.abs_diff(x) > 30);
        for (index, &dx) in offsets.iter().enumerate() {
            let id = self.coherent_sample(index, offsets.len(), surface);
            if id == 0 {
                last = 0;
                continue;
            }
            run = if id == last { run + 1 } else { 1 };
            last = id;
            let i = usize::from(id);
            if run == 1 {
                start = dx;
            }
            // Require a single coherent stand before any regional sound
            // or panorama can leak into a surface biome. Caverns and sky
            // islands have much smaller spans.
            broad[i] |= if surface {
                run >= SURFACE_RUN
            } else {
                run >= RUN && dx - start >= 8
            };
            extent[i] = extent[i].max(run);
            let points = Self::points(dx, surface);
            weight[i] += points;
            total += points;
        }
        if total == 0 {
            return;
        }
        if self.local != 0 && self.local != self.samples[center] {
            self.local_changes = self.local_changes.saturating_add(1);
        }
        self.local = self.samples[center];
        let current = self.active as usize;
        let best = (1..weight.len())
            .max_by_key(|&id| (weight[id], id == current))
            .unwrap();
        self.support = (100 * weight[best] / total) as i32;
        if current == 0 || landed {
            // A distant landing invalidates the previous neighborhood.
            // Select from the destination before publishing its first frame.
            if current != 0 && current != best {
                self.switches = self.switches.saturating_add(1);
            }
            self.active = best as u8;
            self.votes = 0;
        } else {
            self.commit_region(x, &weight, &extent, total, best, surface);
        }
        // Only mix two landscapes, including during reversals. Compute AFTER
        // hysteresis so the two shares complement one another on handoff.
        let primary = self.active as usize;
        if let Some(next) = (1..24)
            .filter(|&i| broad[primary] && i != primary && broad[i])
            .max_by_key(|&i| weight[i])
        {
            let share = 100 * weight[next] / (weight[next] + weight[primary]);
            // At first contact ten outer samples already carry 25% of
            // the vote. Remap this to a whisper, reaching 48% at the seam.
            let mix = if surface {
                share.saturating_sub(24) * 2
            } else if share >= 7 {
                share
            } else {
                0
            };
            if mix != 0 {
                self.neighbor = next as u8;
                self.share = mix.min(48) as u8;
            }
        }
        // RESONANCE and the display receive the same six-tick target.
        // Slew it through brief gaps in a run. Re-express the old pair
        // relative to the new primary when the listener crosses the line.
        if surface && !landed && previous.0 != 0 {
            let (other, old_mix) = if self.active == previous.0 {
                (previous.1, previous.2)
            } else if self.active == previous.1 {
                (previous.0, 100 - previous.2)
            } else {
                (0, 0)
            };
            const STEP: u8 = 8;
            if other != self.neighbor && old_mix > 0 {
                self.share = old_mix.saturating_sub(STEP).min(48);
                self.neighbor = if self.share == 0 { 0 } else { other };
            } else {
                self.share = self
                    .share
                    .clamp(old_mix.saturating_sub(STEP).min(48), old_mix + STEP);
            }
        }
    }
    fn commit_region(
        &mut self,
        x: i32,
        weight: &[u32; 24],
        extent: &[u8; 24],
        total: u32,
        best: usize,
        surface: bool,
    ) {
        let current = self.active as usize;
        // An old region with no remaining samples cannot stick indefinitely
        // through a mixed coast. Do not trade one small patch for another.
        let required = if surface { SURFACE_RUN } else { RUN };
        let established = weight[best] * 100 >= ENTER * total && extent[best] >= required;
        let departed = weight[current] == 0 && extent[best] >= 3 && weight[best] * 3 >= total;
        if current == best || weight[current] * 100 > LEAVE * total || !(established || departed) {
            self.votes = 0;
            return;
        }
        if self.candidate != best as u8 || self.votes == 0 {
            self.from = x;
            self.candidate = best as u8;
            self.votes = 1;
            return;
        }
        self.votes += 1;
        // Six ticks between observations. Accept a coherent rapid crossing
        // sooner, but don't credit backtracking as distance travelled.
        if self.votes >= 3 || self.from.abs_diff(x) >= 4 {
            self.active = self.candidate;
            self.votes = 0;
            self.switches = self.switches.saturating_add(1);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn traverse(xs: impl IntoIterator<Item = i32>, zone: impl Fn(i32) -> u8) -> RegionalSky {
        let mut sky = RegionalSky::default();
        for x in xs {
            sky.samples = SURFACE_OFFSETS.map(|dx| zone(x + dx));
            sky.select(x);
        }
        sky
    }
    #[test]
    fn oases_cave_deposits_reversals_and_fast_crossings() {
        for id in 1..=23 {
            let patch = if id == 5 { 3 } else { 5 };
            for width in 1..=7 {
                let sky = traverse(
                    -40..40,
                    |x| if (0..width).contains(&x) { patch } else { id },
                );
                assert_eq!((sky.active, sky.switches, sky.local_changes), (id, 0, 2));
            }
        }
        let border = |x| if x < 0 { 5 } else { 3 };
        let looped = traverse(
            (-40..0).chain([-1, 1, 0, 1, -1].into_iter().cycle().take(400)),
            border,
        );
        assert_eq!(looped.switches, 0);
        let crossing = traverse(
            (-45..49).step_by(5).chain((0..49).rev().map(|v| v - 32)),
            border,
        );
        assert_eq!((crossing.switches, crossing.active), (2, 5));
        let flight = traverse((-90..160).step_by(7), |x| {
            if x < 0 {
                16
            } else if x < 80 {
                17
            } else {
                18
            }
        });
        assert_eq!((flight.switches, flight.active), (2, 18));
        for d in -12..8 {
            assert!(!RegionalSky::enclosed(d, true, false))
        }
        assert!(!RegionalSky::enclosed(11, false, false));
        assert!(RegionalSky::enclosed(10, true, false));
        assert!(RegionalSky::enclosed(5, true, true));
        assert!(!RegionalSky::enclosed(3, true, true));
    }

    #[test]
    fn sunscar_keeps_its_sky_and_score_across_small_cloudpine_pockets() {
        for width in 1..=18 {
            for parity in 0..2 {
                let zone = |x| {
                    if (parity..parity + width).contains(&x) {
                        3
                    } else {
                        5
                    }
                };
                // Test both a normal mount sweep and stopping in an oasis.
                for stride in [2, 4, 6] {
                    let there = (-60..60).step_by(stride);
                    let route = there.clone().chain(there.rev());
                    let sky = traverse(route, zone);
                    assert_eq!((sky.active, sky.switches), (5, 0), "width {width}");
                }
                for x in (-38..50).step_by(2) {
                    let sky = traverse(std::iter::repeat(x).take(6), zone);
                    assert_eq!(
                        (sky.active, sky.approach()),
                        (5, (0, 0, 0)),
                        "x={x} width={width}"
                    );
                    assert_eq!(sky.local, zone(x)); // local habitat remains available
                }
            }
        }
    }

    #[test]
    fn approaching_cloudpine_is_monotonic_and_a_distant_landing_resamples() {
        let edge = |x| if x < 0 { 5 } else { 3 };
        let mut previous = 0;
        for x in (-56..=56).step_by(2) {
            let sky = traverse((-56..=x).step_by(2), edge);
            let forest = if sky.active == 3 {
                100 - sky.share
            } else {
                sky.share
            };
            assert!(
                forest >= previous && forest - previous <= 8,
                "forest jumps from {previous} to {forest} at {x}"
            );
            previous = forest;
        }
        assert_eq!(previous, 100);
        let landing = traverse([-200, -198, 140], edge);
        assert_eq!((landing.active, landing.neighbor), (3, 0));
    }

    #[test]
    fn surface_ring_advances_one_probe_and_descent_keeps_its_smaller_budget() {
        use crate::{genesis::Size, worldforge::WorldKey};
        let key = WorldKey {
            seed: 371,
            size: Size::Tiny,
            id: [4; 16],
        };
        let w = VesperWorld::begin_continental_versioned(key, 5, 1).unwrap();
        let mut sky = RegionalSky::default();
        let x = (w.x.floor() as i32).div_euclid(2) * 2;
        sky.observe(&w, x, w.surface(x));
        assert_eq!(sky.reads, 31);
        sky.observe(&w, x + 1, w.surface(x + 1));
        assert_eq!(sky.reads, 31);
        sky.observe(&w, x + 2, w.surface(x + 2));
        assert_eq!(sky.reads, 32);
        for depth in 24..46 {
            let before = sky.reads;
            sky.observe(&w, x, w.surface(x) + depth);
            assert_eq!(sky.reads - before, 17);
            assert_eq!(sky.shelter, 100);
        }
        let before = sky.reads;
        sky.observe(&w, x, w.surface(x));
        assert_eq!(sky.reads, before);
        assert!(!sky.below);
    }

    #[test]
    fn infinitum_uses_live_barriers_and_a_bounded_zenith() {
        use crate::{genesis::Size, worldforge::WorldKey};
        let key = WorldKey {
            seed: 142,
            size: Size::Tiny,
            id: [9; 16],
        };
        let mut w = VesperWorld::begin_continental_versioned(key, 5, 1).unwrap();
        let mut sky = RegionalSky::default();
        let (x, y) = (w.x.floor() as i32, w.y.floor() as i32);
        sky.observe(&w, x, y);
        assert_ne!(sky.zenith, 0);
        let initial = spatial_gain(&w, 0.0, -6.0);
        assert!(!ceiling(&w, x, y));
        assert!(w.change_tile(x, y - 3, crate::vesper_world::TILE_STONE));
        assert!(ceiling(&w, x, y));
        assert!(spatial_gain(&w, 0.0, -6.0) < initial);
        assert!(w.change_tile(x, y - 3, crate::vesper_world::TILE_AIR));
        assert_eq!(spatial_gain(&w, 0.0, -6.0), initial);
    }

    #[test]
    fn approaches_reveal_the_coast_without_flipping_the_desert() {
        for a in 1..=23 {
            for b in 1..=23 {
                if a == b {
                    continue;
                }
                let border = |x| if x < 0 { a } else { b };
                let far = traverse(-40..=-16, border);
                let near = traverse(-40..=-6, border);
                let at = traverse(-40..=0, border);
                assert_eq!(far.approach(), (0, 0, 0));
                assert_eq!((near.active, near.neighbor), (a, b));
                assert!(near.share > 0 && near.share < at.share && at.share <= 48);
                let back = traverse((-40..=0).chain((-40..0).rev()), border);
                assert_eq!((back.active, back.switches, back.share), (a, 0, 0));
                let retreat = traverse((-40..=40).chain((0..40).rev()), border);
                assert_eq!(
                    (retreat.active, retreat.neighbor, retreat.switches),
                    (b, a, 1)
                );
                assert!(at.share.abs_diff(retreat.share) <= 5);
                for x in -22..23 {
                    let pocket = traverse([x], |p| if (0..7).contains(&p) { b } else { a });
                    assert_eq!(pocket.share, 0);
                }
            }
        }
        assert_eq!(RegionalSky::shade(3, true), 0);
        assert!(RegionalSky::shade(10, false) < RegionalSky::shade(10, true));
        assert_eq!(RegionalSky::shade(30, false), 100);
    }

    #[cfg(feature = "lumen-render")]
    #[test]
    fn regional_light_rejects_isolated_columns_and_keeps_velocity() {
        let mut sky = RegionalSky::default();
        sky.samples.fill(5);
        let sun = sky.weighted_light(&SURFACE_OFFSETS, true, None);
        assert!(sun.arid > 0.999);
        for j in 0..SURFACE_OFFSETS.len() {
            sky.samples[j] = 3;
            let step = sky.weighted_light(&SURFACE_OFFSETS, true, None);
            assert!(step.arid > 0.98 && step.highland < 0.02);
            if (1..30).contains(&j) {
                assert_eq!(step, sun);
            }
            sky.samples[j] = 5;
        }
        sky.samples[16..].fill(3);
        let seam = sky.weighted_light(&SURFACE_OFFSETS, true, None);
        assert!(seam.highland > 0.46 && seam.highland < 0.50);
        sky.samples.fill(3);
        let pine = sky.weighted_light(&SURFACE_OFFSETS, true, None);
        let mut last = sky.light(sun);
        for (target, steps) in [(pine, 6), (sun, 4), (seam, 3), (pine, 10), (sun, 50)] {
            for _ in 0..steps {
                let current = sky.light(target);
                assert!((current.arid - last.arid).abs() < 0.15);
                assert!((current.highland + current.arid - 1.).abs() < 0.001);
                last = current;
            }
        }
        assert!(last.arid > 0.998);
    }

    #[cfg(feature = "lumen-render")]
    #[test]
    fn aion_light_is_session_local_from_original_to_unified() {
        use crate::{genesis::Size, worldforge::WorldKey};
        for profile in 1..=5 {
            let key = WorldKey {
                seed: 142,
                size: Size::Tiny,
                id: [9; 16],
            };
            let w = VesperWorld::begin_continental_versioned(key, profile, 1).unwrap();
            let original = w.encode_save();
            let mut sky = RegionalSky::default();
            let x = w.x.floor() as i32;
            for step in (-45..=45).chain((-45..45).rev()) {
                sky.observe(&w, x + step, w.surface(x + step));
                let mut words = [0; 28];
                sky.report(&mut words);
                assert!((1..=23).contains(&words[6]));
                assert!((1..=0xffffff).contains(&words[15]));
                assert_eq!(words[16..], [0; 12]);
            }
            assert!(sky.reads <= 122);
            assert_eq!(w.encode_save(), original);
            let mut fresh = RegionalSky::default();
            fresh.observe(&w, x + 90, w.surface(x + 90));
            sky.observe(&w, x + 90, w.surface(x + 90));
            assert_eq!(sky.zenith, fresh.zenith);
        }
    }

    #[test]
    fn nightfall_surface_sweep_has_no_save_side_effects() {
        use crate::{genesis::Size, worldforge::WorldKey};
        let mut totals = [0i64; 3];
        for size in Size::ALL {
            let key = WorldKey {
                size,
                seed: 142,
                id: [9; 16],
            };
            let w = VesperWorld::begin_continental_versioned(key, 5, 1).unwrap();
            let save = w.encode_save();
            let mut sky = RegionalSky::default();
            let start = w.x.floor() as i32;
            for x in (start - 192..=start + 192).chain((start - 192..start + 192).rev()) {
                let ground = w.surface(x);
                sky.observe(&w, x, ground);
                let n = sky.reads;
                sky.observe(&w, x, ground - 2);
                assert_eq!(sky.reads, n);
                assert!(sky.active > 0);
            }
            for (total, value) in
                totals
                    .iter_mut()
                    .zip([sky.local_changes, sky.switches, sky.reads])
            {
                *total += i64::from(value);
            }
            assert_eq!(w.encode_save(), save);
        }
        println!(
            "HORIZON sample changes {}, sky changes {}, column reads {}",
            totals[0], totals[1], totals[2]
        );
        assert!(totals[0] > totals[1] && totals[1] > 0);
    }
}
