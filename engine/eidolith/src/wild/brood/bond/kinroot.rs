// SPDX-License-Identifier: Apache-2.0
//! A trusted grazer beds down at a cut that can support new growth.
//! No new actor, plot or timer. Only the player's normal Grove action
//! can turn the stump into a sapling with a shorter GRV1 deadline.
use super::*;
use crate::genesis_alife::HabitatState;

impl VesperWorld {
    pub(super) fn kinroot_site(&self, v: Visitor, f: Family, path: Path) -> Option<Point> {
        if self.world_session_id == 0 || self.qa_force_reject_edits {
            return None;
        }
        let p @ (x, y) = self.replant_stump()?;
        if p == f.nest
            || y != path.row + 1
            || x.abs_diff(f.nest.0) > 8
            || y != self.surface(x)
            || self.tile(x, y) != TILE_MOSS
            || self.weather_is_rain(x)
            || self.irrigated_cutting(p)
        {
            return None;
        }
        // The steering scan tests tile centres, but a grazing adult can
        // stand between them. Don't signal a lead through a blocked lane.
        let (from, to) = (v.actor.x, center(x));
        if path.x != x
            && self.herd().any(|other| {
                other.kind == f.kind
                    && other.variant != YOUNG
                    && other.actor.y == v.actor.y
                    && (from.min(to)..=from.max(to)).contains(&other.actor.x)
            })
        {
            return None;
        }
        let land = self.world_plan()?.watershed.as_ref()?;
        let bed = land.column(x)?;
        let nursery = land.column(f.nest.0)?;
        let degrees = |heat: u16| f32::from(heat) * (40. / 4095.) - 8.;
        // Count the actual unbroken moss strip, including the bed. A growing
        // pasture can make up for one missing shoulder, but never a bare root.
        let forage = (x - 1..=x + 1)
            .filter(|&u| self.tile(u, y) == TILE_MOSS && self.visitor_cell(1, u, y - 1))
            .count();
        let neighbours = self
            .herd()
            .filter(|v| {
                v.variant != YOUNG
                    && v.actor.awake
                    && v.actor.y.div_euclid(16) == path.row
                    && v.actor.x.div_euclid(16).abs_diff(x) <= 1
            })
            .count();
        let site = HabitatState {
            habitat_id: x as u32,
            temp_c: degrees(bed.heat),
            moisture: f32::from(bed.moisture) / 4095.,
            hazard: 0.,
            food_stock: (forage as i64 + i64::from(self.fresh_cutting(p))).min(3),
            food_regen_per_tick: 0,
            food_cap: 3,
            carrying_capacity: 3,
            migrated_in: 0,
            migrated_out: 0,
            births: 0,
            deaths: 0,
        };
        let score = site.suitability(
            degrees(nursery.heat),
            f32::from(f.drives[2]) / 5.,
            neighbours as u32 + 1,
        );
        ((score * 100.).round() >= 75.).then_some(p)
    }

    // Recheck at the moment of planting. A cold load preserves the bond,
    // but the young animal still has to return and walk here in person.
    pub(crate) fn kinroot_ready(&self) -> Option<Point> {
        let f = self.roots.hearth.family?;
        if !f.bond.close() || self.clock_ticks.saturating_sub(f.bond.last()) < GREETING {
            return None;
        }
        let v = self
            .herd()
            .find(|v| v.variant == YOUNG && v.kind == f.kind && v.root == f.nest)?;
        let path = self.quiet_bank(*v).ok()?;
        let p = self.kinroot_site(*v, f, path)?;
        (p.0 == path.x && self.reachable(p.0, p.1)).then_some(p)
    }
}
