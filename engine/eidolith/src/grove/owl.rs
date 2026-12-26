// SPDX-License-Identifier: Apache-2.0
//! A Cloudpine owl keeps two local foraging sites. GRV1 already knows
//! the recovering grove and the exact time each trunk was taken. Rebuild
//! only that bird's memory from those facts, without an extra save section.
use super::*;
use crate::{
    mnemosyne::{MemoryBudgetConfig, MemoryStore, Provenance, SpatialRecord},
    worldforge::watershed::UNIFIED,
};

const TUFT_OWL: i32 = 28;
const MOON_FIR: u8 = crate::genesis::Habitat::Cloudpine as u8 + 1;
const REACH: i32 = 8;
const REPLANT_GRACE: i64 = 10 * HZ;

impl VesperWorld {
    fn fir_site(&self, p: Root) -> bool {
        let (x, y) = p;
        self.tile(x, y) == TILE_MOSS
            && !self.edits.contains_key(&p)
            && self.grove_species(p) == Some(MOON_FIR)
            && !self.ruin_reserved(p)
            && (1..=4).all(|h| self.visitor_cell(TUFT_OWL, x, y - h))
    }

    // A bird cannot get through a construction or a steep ridge. Reread
    // support, live catchments and the flight corridor even on the last
    // delivery tick. The seed carrier still owns the final growth check.
    fn owl_flight(&self, home: Root, p: Root) -> bool {
        let (a, b) = home;
        let (x, y) = p;
        let top = b.min(y) - 4;
        self.fir_site(p)
            && self.bare(p, 8)
            && (a.min(x)..=a.max(x)).all(|u| self.visitor_cell(TUFT_OWL, u, top))
            && (top..b - 4).all(|v| self.visitor_cell(TUFT_OWL, a, v))
            && (top..y - 4).all(|v| self.visitor_cell(TUFT_OWL, x, v))
    }

    pub(super) fn owl_delivery(&self, (cx, cy): Root) -> Option<(Root, i32, u64)> {
        let stems = &self.roots.grove.stems;
        if self.terrain_version() != UNIFIED
            || stems.len() < 2
            || self.wild.hunt.is_some()
            || self.road.down()
            || self.roots.hearth.hp <= 0
            || self.bell.view.site.is_some()
            || self.surface(cx).abs_diff(cy) > 7
        {
            return None;
        }

        // Full health in the journal means a sapling actually matured.
        // A generated tree is absent and a merely nicked tree is damaged.
        // Do not ascribe the planting to any particular Surveyor.
        let site = |x| {
            let p = (x, self.surface(x));
            let t = stems.get(&p)?;
            (t.species == MOON_FIR && p.1.abs_diff(cy) <= 7).then_some((p, t))
        };
        let (home, _) = (cx - REACH..=cx + REACH)
            .filter_map(site)
            .filter(|&(p, t)| t.stage == MATURE && t.hp == t.limit() && self.fir_site(p))
            .min_by_key(|(p, _)| (p.0.abs_diff(cx), p.0))?;
        let owner = id(self.seed, home);
        let mut memory = MemoryStore::new(MemoryBudgetConfig {
            max_agents: 1,
            spatial_cap: 2,
            ..MemoryBudgetConfig::compact()
        });
        let now = self.clock_ticks;
        // The incoming record always gets a slot. Insert outer rings
        // first so that eviction leaves the two shortest trips resident.
        let nearby = (1..=REACH)
            .rev()
            .flat_map(|d| [home.0 - d, home.0 + d])
            .filter(|x| x.abs_diff(cx) <= REACH as u32)
            .filter_map(site);
        for ((x, y), t) in nearby {
            let distance = home.0.abs_diff(x);
            if t.stage != STUMP || home.1.abs_diff(y) > 2 {
                continue;
            }
            // Only collecting the last log starts the coppice countdown.
            // Leave the Surveyor time to replant. Never race natural regrowth.
            let cut = t.due - STUMP_WAIT;
            if cut < 0 || now < cut + REPLANT_GRACE || now >= t.due {
                continue;
            }
            memory
                .record_spatial(
                    owner,
                    SpatialRecord {
                        cell_x: x,
                        cell_y: y,
                        tag_id: 125,
                        confidence: 1.0,
                        observed_tick: cut as u64,
                        expiry_tick: (t.due - 1) as u64,
                        provenance: Provenance::ObservedFact,
                        priority: (REACH as u32 + 1 - distance) as u8,
                    },
                )
                .ok()?;
        }
        // MNEMOSYNE retains two short flights, preferring a recent cut
        // on ties. Try the second remembered stump if the first was walled in.
        memory
            .read_owned(owner, owner)
            .ok()?
            .spatial
            .iter()
            .filter(|s| self.owl_flight(home, (s.cell_x, s.cell_y)))
            .max_by_key(|s| (s.priority, s.observed_tick, s.cell_x))
            .map(|s| ((s.cell_x, s.cell_y), TUFT_OWL, owner))
    }
}
