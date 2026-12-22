// SPDX-License-Identifier: Apache-2.0
//! Presentation only. Samples immutable climate columns on the world worker.
//! Never alter TRL1, the habitat at a creature, a save, or an interaction.
use crate::{vesper_world::VesperWorld, worldforge::world_plan::UndergroundBiomeId};

const ENTER: u32 = 54;
const LEAVE: u32 = 40;
const RUN: u8 = 4;
const OFFSETS: [i32; 17] = [
    -22, -16, -12, -10, -8, -6, -4, -2, 0, 2, 4, 6, 8, 10, 12, 16, 22,
];

#[derive(Default)]
pub(crate) struct RegionalSky {
    active: u8,
    candidate: u8,
    votes: u8,
    from: i32,
    below: bool,
    observed: Option<(i32, i32, bool, i64)>,
    columns: [Option<(i32, u8)>; 32],
    samples: [u8; 17],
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
                .filter(|dx| (2..=8).any(|d| matches!(w.tile(x + dx, y - d), 1..=4)))
                .count()
                >= 2;
        self.below = Self::enclosed(depth, roof, self.below);
        // A shaft admits daylight substantially farther than a roofed gallery.
        // A shallow dip or a jump on a slope carries no subterranean tint.
        self.shelter = Self::shade(depth, roof);
        let sky = depth < -12 && matches!(w.field_region(x, y, UndergroundBiomeId::None), 16..=20);
        let row = if self.below || sky { y } else { i32::MIN };
        let key = (x, row, self.below, w.terrain_epoch);
        if self.observed != Some(key) {
            let center = x.div_euclid(2) * 2;
            for (i, dx) in OFFSETS.into_iter().enumerate() {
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
        }
        self.select(x);
    }
    fn shade(depth: i32, roof: bool) -> u8 {
        if roof {
            ((depth.clamp(3, 13) - 3) * 10) as u8
        } else {
            ((depth.clamp(6, 21) - 6) * 100 / 15) as u8
        }
    }
    fn select(&mut self, x: i32) {
        self.neighbor = 0;
        self.share = 0;
        let mut weight = [0u32; 24];
        let mut extent = [0u8; 24];
        let mut broad = [false; 24];
        let mut start = 0;
        let mut total = 0;
        let mut last = 0;
        let mut run = 0;
        for (&id, dx) in self.samples.iter().zip(OFFSETS) {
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
            // Four adjacent votes must span at least nine real columns.
            // One narrow oasis must not summon a second landscape.
            if run >= RUN && dx - start >= 8 {
                broad[i] = true;
            }
            extent[i] = extent[i].max(run);
            let points = 12 - dx.unsigned_abs() / 2;
            weight[i] += points;
            total += points;
        }
        if total == 0 {
            return;
        }
        if self.local != 0 && self.local != self.samples[8] {
            self.local_changes = self.local_changes.saturating_add(1);
        }
        self.local = self.samples[8];
        let current = self.active as usize;
        let best = (1..weight.len())
            .max_by_key(|&id| (weight[id], id == current))
            .unwrap();
        self.support = (100 * weight[best] / total) as i32;
        if current == 0 {
            self.active = best as u8;
        }
        self.commit_region(x, &weight, &extent, total, best);
        // Only mix two landscapes, including during reversals. Compute AFTER
        // hysteresis so the two shares complement one another on handoff.
        let primary = self.active as usize;
        if !broad[primary] {
            return;
        }
        if let Some(next) = (1..24)
            .filter(|&i| i != primary && broad[i])
            .max_by_key(|&i| weight[i])
        {
            let share = 100 * weight[next] / (weight[next] + weight[primary]);
            if share >= 7 {
                self.neighbor = next as u8;
                self.share = share.min(48) as u8;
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
    ) {
        let current = self.active as usize;
        // An old region with no remaining samples cannot stick indefinitely
        // through a mixed coast. Do not trade one small patch for another.
        let established = weight[best] * 100 >= ENTER * total && extent[best] >= RUN;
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
            sky.samples = OFFSETS.map(|dx| zone(x + dx));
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
