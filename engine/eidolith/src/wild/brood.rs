// SPDX-License-Identifier: Apache-2.0
//! One paid, world-local nursery. A young animal uses an existing visitor
//! slot, the same terrain checks, feeding decisions and alarm responses.
mod bond;
mod record;
use super::*;
use crate::{vesper_world::TILE_MOSS, worldforge::watershed::UNIFIED};
pub(crate) use record::Family;

type Point = (i32, i32);
pub(super) const YOUNG: i32 = -3;
const OFFER: i32 = 273;
const COST: i32 = 2;

fn grazer(kind: i32) -> bool {
    (RANGE..RANGE + 2 * COMMUNITIES.len() as i32).contains(&kind)
        && kind % 2 == 0
        && travel(kind) == Travel::Foot
        && species(kind).behavior == Behavior::Graze
}

impl Family {
    fn juvenile(self) -> Visitor {
        let (x, y) = self.nest;
        Visitor {
            kind: self.kind,
            root: self.nest,
            variant: YOUNG,
            climb: None,
            grazing: grazing::Gait {
                drive: self.drives[2],
                approaching: false,
            },
            actor: Animal {
                x: center(x),
                y: center(y - 1),
                facing: 1,
                awake: true,
                ..Default::default()
            },
        }
    }
}

impl VesperWorld {
    fn herd(&self) -> impl Iterator<Item = &Visitor> {
        self.wild
            .visitor
            .iter()
            .chain(self.wild.neighbours.slots.iter().flatten())
    }
    pub(super) fn nursery_at(&self, p: Point) -> bool {
        self.roots.hearth.family.is_some_and(|f| f.nest == p)
    }
    fn clear_nursery(&self, kind: i32, (x, y): Point) -> bool {
        self.tile(x, y) == TILE_MOSS
            && !self.edits.contains_key(&(x, y))
            && self.visitor_cell(kind, x, y - 1)
            && self.tile(x, y - 2) == 0
            && !self.wildlife_occupies(x, y - 1)
            && !self.roost_at(x, y)
            && !self.ruin_reserved((x, y))
            && !self.herd().any(|v| v.root == (x, y))
    }
    // No replacement of adult residents. Give the courier its reserved perch
    // even when the juvenile is using the last seat in a full population.
    pub(super) fn rejoin_family(&mut self, delivery: bool) {
        let Some(f) = self.roots.hearth.family else {
            return;
        };
        if delivery {
            if !self
                .wild
                .visitor
                .is_some_and(|v| v.variant != -2 && !matches!(v.actor.intent, WATCH | LUNGE))
            {
                return;
            }
            let slots = &mut self.wild.neighbours.slots;
            if slots.iter().all(Option::is_some) {
                if self.wild.visitor.is_some_and(|v| v.variant == YOUNG) {
                    self.wild.visitor = None;
                } else if let Some(v) = slots
                    .iter_mut()
                    .find(|p| p.is_some_and(|v| v.variant == YOUNG))
                {
                    *v = None;
                }
            }
            return;
        }
        let (x, y) = f.nest;
        if x.abs_diff(self.x.floor() as i32) > 32
            || y.abs_diff(self.y.floor() as i32) > 18
            || self.herd().any(|v| v.variant == YOUNG)
            || !self.clear_nursery(f.kind, f.nest)
        {
            return;
        }
        if let Some(slot) = self.wild.neighbours.slots.iter_mut().find(|s| s.is_none()) {
            *slot = Some(f.juvenile());
        }
    }

    // Both adults must actually be awake on one unbroken ledge. A tree
    // variant and its former home cannot serve as two parents.
    fn meeting(&self, p: &mut [i32; 28]) {
        let x = self.x.floor() as i32;
        let floor = (self.y + 0.72).round() as i32;
        let adults = || {
            self.herd().filter(|v| {
                grazer(v.kind)
                    && v.variant >= -1
                    && v.actor.awake
                    && v.actor.x.div_euclid(16).abs_diff(x) <= 13
                    && v.actor.y.div_euclid(16).abs_diff(floor - 1) <= 4
            })
        };
        let calm = |v: &Visitor| {
            v.climb.is_none()
                && v.actor.alarm <= self.clock_ticks
                && (matches!(v.actor.intent, 1 | FEED | neighbours::REST)
                    || self.settled_watch_guest(*v))
        };
        let mut best = None;
        for a in adults() {
            for b in adults().filter(|b| a.kind == b.kind && a.root < b.root) {
                p[2] = 2;
                if !calm(a)
                    || !calm(b)
                    || !self.is_grounded()
                    || self.wild.hunt.is_some()
                    || self.bell.view.site.is_some()
                    || self.road.down()
                    || self.wild.neighbours.slots.iter().all(Option::is_some)
                {
                    continue;
                }
                let row = a.actor.y.div_euclid(16);
                let ax = a.actor.x.div_euclid(16);
                let bx = b.actor.x.div_euclid(16);
                let (left, right) = (ax.min(bx), ax.max(bx));
                if !(3..=14).contains(&(right - left))
                    || b.actor.y.div_euclid(16) != row
                    || a.actor.y != center(row)
                    || b.actor.y != center(row)
                    || a.root.1.abs_diff(row + 1) > 8
                    || b.root.1.abs_diff(row + 1) > 8
                    || !(left..=right).all(|cx| self.visitor_cell(a.kind, cx, row))
                {
                    continue;
                }
                for nx in left + 1..right {
                    let nest = (nx, row + 1);
                    if nx == x
                        || !self.reachable(nx, row)
                        || a.root.0.abs_diff(nx) > 32
                        || b.root.0.abs_diff(nx) > 32
                        || !self.clear_nursery(a.kind, nest)
                        || !self.visible_neighbour(1, (x, self.y.floor() as i32), (nx, row))
                    {
                        continue;
                    }
                    let rank = (x.abs_diff(nx), [a.root, b.root], nest, a.kind);
                    if best.map_or(true, |prev| rank < prev) {
                        best = Some(rank);
                    }
                }
            }
        }
        let Some((_, homes, (nx, ny), kind)) = best else {
            return;
        };
        let Some(drives) = grazing::lineage_drives(self.seed, kind, homes, None) else {
            return;
        };
        p[2] = if p[4] >= COST {
            p[3] = OFFER;
            4
        } else {
            3
        };
        p[6..16].copy_from_slice(&[
            kind,
            drives[0].into(),
            drives[1].into(),
            0,
            nx,
            ny,
            homes[0].0,
            homes[0].1,
            homes[1].0,
            homes[1].1,
        ]);
    }

    pub(crate) fn family_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if self.terrain_version() != UNIFIED {
            return p;
        }
        p[0] = 0x42524431;
        p[2] = 1;
        p[4] = self.inventory[TILE_MOSS as usize];
        p[5] = COST;
        if let Some(f) = self.roots.hearth.family {
            p[2] = 6;
            let [a, b] = f.parents;
            p[6..16].copy_from_slice(&[
                f.kind,
                f.drives[0].into(),
                f.drives[1].into(),
                f.drives[2].into(),
                f.nest.0,
                f.nest.1,
                a.0,
                a.1,
                b.0,
                b.1,
            ]);
            p[18] = self
                .clock_ticks
                .saturating_sub(f.born)
                .clamp(0, i64::from(i32::MAX)) as i32;
            if let Some(v) = self.herd().find(|v| v.variant == YOUNG) {
                p[2] = 5;
                p[16] = v.actor.x;
                p[17] = v.actor.y;
            }
        } else {
            self.meeting(&mut p);
        }
        // Bind consent to this pair and place, not to a passing animation.
        let mut revision = self.roots.serial;
        for value in p[2..16].iter().copied().chain([
            (self.x * 16.).floor() as i32,
            (self.y * 16.).floor() as i32,
            self.world_session_id as i32,
            (self.world_session_id >> 32) as i32,
            self.terrain_epoch as i32,
            (self.terrain_epoch >> 32) as i32,
        ]) {
            revision = revision.rotate_left(7) ^ (value as u32).wrapping_mul(0x7f4a7c15);
        }
        p[1] = (revision & 0x7fffffff) as i32;
        p
    }

    // roots_command has just re-read the live pair, revision, and inventory.
    pub(crate) fn raise_young(&mut self, p: &[i32; 28]) -> bool {
        if p[2] != 4
            || p[3] != OFFER
            || self.inventory[TILE_MOSS as usize] < COST
            || self.roots.hearth.family.is_some()
        {
            return false;
        }
        let Some(key) = self.continental_key() else {
            return false;
        };
        let Some(land) = self.world_plan().and_then(|plan| plan.watershed.as_ref()) else {
            return false;
        };
        let parents = [(p[12], p[13]), (p[14], p[15])];
        let nest = (p[10], p[11]);
        let Some(drives) = grazing::lineage_drives(self.seed, p[6], parents, Some(nest)) else {
            return false;
        };
        let f = Family {
            key,
            kind: p[6],
            config: land.config,
            modern: land.infinitum,
            born: self.clock_ticks,
            parents,
            nest,
            drives,
            bond: Default::default(),
        };
        let Some(slot) = self.wild.neighbours.slots.iter_mut().find(|s| s.is_none()) else {
            return false;
        };
        *slot = Some(f.juvenile());
        // An existing active RRT1 can have a zero-length Hearth. Bind it
        // here, only after every check, before writing its first nursery.
        self.hearth_anchor();
        self.inventory[TILE_MOSS as usize] -= COST;
        self.roots.hearth.family = Some(f);
        true
    }
}

#[cfg(test)]
mod tests;
