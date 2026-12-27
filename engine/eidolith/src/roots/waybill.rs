// SPDX-License-Identifier: Apache-2.0
//! BILL, read only. The gatehouse lends a direction, never an undiscovered
//! address. Only the paused kiln asks, so this adds no simulation-tick work.
use super::VesperWorld;

fn next_stop(places: &[(i32, i32); 9], seen: u32, gate: i32, guild: i32) -> Option<usize> {
    // Stonecutters know the shafts, ferrymen the water, climbers the high
    // roads. Prefer that knowledge within a single horizon of the closest site.
    let home = [2, 0, 1, 1, 1, 1, 2, 0, 2];
    (0..places.len())
        .filter(|&i| seen & (1 << i) == 0)
        .min_by_key(|&i| {
            let distance = gate.abs_diff(places[i].0);
            (
                distance.saturating_add(if guild == home[i] { 0 } else { 128 }),
                distance,
                i,
            )
        })
}

impl VesperWorld {
    pub(super) fn waybill(&self) -> [i32; 28] {
        let mut p = [0; 28];
        let q = self.kiln_frame();
        if q[27] != 1 {
            return p;
        }
        let Some((atlas, _)) = self.atlas() else {
            return p;
        };
        let gate = q[8];
        p[..3].copy_from_slice(&[0x42494c4c, q[1], q[2]]);
        if let Some(i) = next_stop(&atlas.places, self.roots.discoveries, gate, q[2]) {
            let x = atlas.places[i].0;
            let distance = gate.abs_diff(x);
            p[3] = 1 + i as i32;
            p[4] = if distance <= 6 {
                0
            } else if x < gate {
                -1
            } else {
                1
            };
            p[5] = match distance {
                0..=6 => 0,
                7..=48 => 1,
                49..=128 => 2,
                _ => 3,
            };
            // Service already requires standing in the working three-cell room.
            // Inspect only the first two cells beyond its low outer eave.
            let side = (self.x.floor() as i32 - gate).signum();
            if side == p[4] && side != 0 {
                p[6] = i32::from((1..=2).any(|h| {
                    self.tile(gate + side * 5, q[9] - h) != crate::vesper_world::TILE_AIR
                }));
            }
        }
        p
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn every_completed_stop_advances_the_tale() {
        let sites = [
            (-62, 0),
            (104, 0),
            (-36, 0),
            (75, 0),
            (290, 0),
            (512, 0),
            (86, 0),
            (82, 0),
            (-289, 0),
        ];
        for (guild, first) in [(0, 7), (1, 2), (2, 0)] {
            assert_eq!(next_stop(&sites, 0, 0, guild), Some(first));
            for mask in 0..512 {
                let mut seen = mask;
                while let Some(i) = next_stop(&sites, seen, 0, guild) {
                    assert_eq!(seen & (1 << i), 0);
                    let closest = (0..9)
                        .filter(|&j| seen & (1 << j) == 0)
                        .map(|j| sites[j].0.abs_diff(0))
                        .min()
                        .unwrap();
                    assert!(sites[i].0.abs_diff(0) <= closest + 128);
                    seen |= 1 << i;
                }
                assert_eq!(seen, 511);
            }
        }
    }
}
