// SPDX-License-Identifier: Apache-2.0
//! Rain shelter is one decision on the existing visitor beat. Score real
//! ledges only. GENESIS never owns a second animal, tile, or clock here.
use super::*;
use crate::genesis_alife::HabitatState;

impl VesperWorld {
    pub(in crate::wild) fn young_refuge(&self, v: Visitor) -> Option<(i32, Point)> {
        let family = self.roots.hearth.family?;
        let (x, row) = (v.actor.x.div_euclid(16), v.actor.y.div_euclid(16));
        if v.variant != YOUNG
            || v.root != family.nest
            || v.kind != family.kind
            || !v.actor.awake
            || v.actor.alarm > self.clock_ticks
            || v.climb.is_some()
            || self.predator_near(x, row)
            || !self.walkable_bank(v.kind, x, row)
        {
            return None;
        }
        let land = self.world_plan()?.watershed.as_ref()?;
        // The nursery is the thermal reference. Map the watershed's 12-bit
        // warmth onto a forty-degree span and use the inherited boldness
        // to temper aversion to a colder bank.
        let degrees = |heat: u16| f32::from(heat) * (40. / 4095.) - 8.;
        let optimum = degrees(land.column(family.nest.0)?.heat);
        let tolerance = f32::from(family.drives[2]) / 5.;
        let hero = (self.x.floor() as i32, self.y.floor() as i32);
        let left = x - hero.0 - 3;
        let crowns = [self.trees_frame(left), self.trees_frame(left + 4)];
        let mut best = None;
        for sign in [-1, 1] {
            for distance in i32::from(sign > 0)..=3 {
                let tx = x + sign * distance;
                // Do not invite a juvenile into the same proximity that
                // would immediately make it flee on the next decision.
                let gap = tx.abs_diff(hero.0).max(row.abs_diff(hero.1));
                let home = tx.abs_diff(v.root.0).max(row.abs_diff(v.root.1));
                if species(v.kind).intent(gap, home, Weather::Rain, 0) == Intent::Flee {
                    break;
                }
                if distance > 0
                    && (self.predator_near(tx, row)
                        || !self.walkable_bank(v.kind, tx, row)
                        || self.crowds_neighbour(
                            v.kind,
                            (center(tx), center(row)),
                            (v.actor.x, v.actor.y),
                        ))
                {
                    break;
                }
                if tx.abs_diff(family.nest.0) > 8 {
                    continue;
                }
                let i = (tx - x + 3) as usize;
                let stem = &crowns[i / 4][(i % 4) * 7..];
                let canopy = stem[0] == tx && stem[1] == row + 1 && matches!(stem[2], 2 | 3);
                // A player-built overhang counts, even without a natural
                // tree. Preserve two cells of headroom and reject loose sand.
                let roof = (2..=3).find(|d| self.tile(tx, row - d) != 0);
                if let Some(d) = roof {
                    if !matches!(self.tile(tx, row - d), 1..=3) || self.shifting_floor(tx, row - d)
                    {
                        continue;
                    }
                } else if !canopy {
                    continue;
                }
                let Some(column) = land.column(tx) else {
                    continue;
                };
                let others = self
                    .herd()
                    .filter(|r| {
                        r.variant != YOUNG
                            && r.actor.awake
                            && r.actor.y.div_euclid(16) == row
                            && r.actor.x.div_euclid(16).abs_diff(tx) <= 1
                    })
                    .count();
                let food = if self.sprig_at(tx, row + 1).is_some() {
                    2
                } else {
                    i64::from(self.fresh_cutting((tx, row + 1)))
                };
                let refuge = HabitatState {
                    habitat_id: tx as u32,
                    temp_c: degrees(column.heat),
                    moisture: f32::from(column.moisture) / 4095.,
                    hazard: if roof.is_some() { 0. } else { 0.15 },
                    food_stock: food,
                    food_regen_per_tick: 0,
                    food_cap: 4,
                    carrying_capacity: 2,
                    migrated_in: 0,
                    migrated_out: 0,
                    births: 0,
                    deaths: 0,
                };
                let score = refuge.suitability(optimum, tolerance, others as u32 + 1);
                // Quantize close calls and prefer staying under good cover
                // over pacing between two practically identical canopies.
                let rank = ((score * 100.).round() as i32, -distance, tx);
                if rank.0 > 0 && best.map_or(true, |old| rank > old) {
                    best = Some(rank);
                }
            }
        }
        best.map(|(_, _, tx)| (neighbours::SHELTER, (center(tx), center(row))))
    }
}
