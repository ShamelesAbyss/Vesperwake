// SPDX-License-Identifier: Apache-2.0
//! Four possible rooting columns immediately past the reserved works.
//! A qualifying delivery is evidence of damp ground, never a second
//! reservoir, a unit of inventory or a new source in the catchment grid.
use super::*;
use crate::{genesis::Matter, worldforge::watershed::UNIFIED};

impl VesperWorld {
    // Read from the live catchment inside a disturbed basin. Outside
    // that basin a generated pool is still present even on an air tile.
    fn dry_run_cell(&self, x: i32, y: i32) -> bool {
        self.tile(x, y) == TILE_AIR
            && self.pool_depth(x, y).map_or_else(
                || {
                    self.continental_cell(x, y)
                        .is_some_and(|c| !matches!(c.matter, Matter::Water | Matter::Lava))
                },
                |amount| amount == 0,
            )
    }

    /// Revalidate both the last two completed arrivals and the entire
    /// physical path. Closing or plugging a gate takes effect before the
    /// next hydraulic tick. A pilot diversion never powers both outlets.
    pub(crate) fn wheel_bed(&self, (x, y): Point) -> Option<usize> {
        let l = self.roots.leat.as_ref()?;
        let c = &l.water;
        let dir = l.x.signum();
        let distance = (x - l.x) * dir;
        if self.terrain_version() != UNIFIED
            || !(4..=7).contains(&distance)
            || !c.source_enabled
            || !c.gate_open
            || !c.drain_open
            || !c.sand_plugs.is_empty()
            || c.wheel_rpm == 0
            || c.prev_flow_rate < u32::from(METER)
            || c.active_flow_rate < u32::from(METER)
            || c.grates.contains_key(&l.pilot(self.home_bank()))
            || self.source_fault(l)
            || self.run_fault(l, false).is_some()
            || self.surface(x) != y
            || self.edits.contains_key(&(x, y))
            || self.tile(x, y) != TILE_MOSS
            || self.ruin_reserved((x, y))
        {
            return None;
        }
        let (outlet, lip) = l.outlet();
        if !self.dry_run_cell(outlet, lip) {
            return None;
        }
        let mut floor = l.y;
        for d in 3..=distance {
            let u = l.x + d * dir;
            // The Orchard's opened drain is a notch exactly one tile
            // deep. Its exposed side wets the first downstream root.
            if d == 3 && c.family == WaterworksFamily::DrownedOrchard {
                if !self.dry_run_cell(u, l.y - 1)
                    || !self.dry_run_cell(u, l.y)
                    || !matches!(self.tile(u, l.y + 1), TILE_EARTH | TILE_MOSS | TILE_STONE)
                {
                    return None;
                }
                continue;
            }
            let v = self.surface(u);
            if !(floor..=floor + 1).contains(&v)
                || !matches!(self.tile(u, v), TILE_MOSS | TILE_EARTH)
                || !(floor - 1..v).all(|j| self.dry_run_cell(u, j))
            {
                return None;
            }
            floor = v;
        }
        Some((distance - 4) as usize)
    }
}
