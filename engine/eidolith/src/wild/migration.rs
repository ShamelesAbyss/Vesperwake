// SPDX-License-Identifier: Apache-2.0
//! Short daylight flights between distinct live surface habitats. One
//! resident visitor owns the body. Only its current route is retained here.
use super::*;
use crate::worldforge::watershed::UNIFIED;

type Point = (i32, i32);
const FLT1: i32 = 0x464c5431;
const STEP: i64 = 12;
const LIMIT: i64 = 1800;
const REST: i64 = STEP * 13;
const RANGE_X: u32 = 14;

#[derive(Clone, Copy, Debug)]
struct Flight {
    home: Point,
    variant: i32,
    kind: i32,
    source: i32,
    target: Point,
    destination: i32,
    food: i32,
    ceiling: i32,
    start: i64,
    until: i64,
    landed: Option<i64>,
}

#[derive(Clone, Debug, Default)]
pub(super) struct Passage {
    active: Option<Flight>,
    next_probe: i64,
    #[cfg(test)]
    paused: bool,
    #[cfg(test)]
    probes: usize,
}
impl Passage {
    // An alarm, shelter, pollination, flock leader, or other owner of
    // this decision automatically retires a leg if it is not renewed.
    pub(super) fn flying(&self, v: Visitor, now: i64) -> bool {
        self.active.is_some_and(|f| f.owns(v) && now < f.until)
    }
}

impl Flight {
    fn owns(&self, v: Visitor) -> bool {
        self.kind == v.kind && self.home == v.root && self.variant == v.variant
    }
    fn phase(&self, now: i64) -> i32 {
        match self.landed {
            None => 1,
            Some(at) if now - at < REST => 2,
            _ => 3,
        }
    }
    fn available(&self, w: &VesperWorld) -> bool {
        let (x, y) = self.target;
        w.clock_ticks - self.start < LIMIT
            && !w.weather_is_rain(self.home.0)
            && !w.weather_is_rain(x)
            && matches!(w.tile(self.home.0, self.home.1), 1..=3)
            && !w.shifting_floor(x, y)
            && w.flight_food(x, y) == Some(self.food)
            && !w.nursery_at((x, y))
            && !w.roost_at(x, y)
    }
}

impl VesperWorld {
    fn ground_climate(&self, x: i32) -> Option<i32> {
        let h = self.height_climate(x, self.surface(x) - 1)? as i32;
        (5..=12).contains(&h).then_some(h)
    }

    fn flight_food(&self, x: i32, y: i32) -> Option<i32> {
        // fresh_cutting reads the existing BIOSPHERE II strip and checks
        // its tick and terrain epoch. No second climate or growth pass.
        self.sprig_at(x, y)
            .or_else(|| self.fresh_cutting((x, y)).then_some(1))
    }

    fn flight_clear(&self, x: i32, row: i32) -> bool {
        self.visitor_cell(1, x, row) && !self.flowing(x, row)
    }

    fn crossing(&self, v: Visitor, f: &Flight) -> bool {
        let (sx, sy) = (v.actor.x.div_euclid(16), v.actor.y.div_euclid(16));
        let (tx, ty) = f.target;
        let (hx, hy) = f.home;
        let top = f.ceiling;
        // Verify both vertical legs and the complete crossing, including
        // the horizontal offset of a visitor already circling its tree.
        (top..=sy).all(|row| self.flight_clear(sx, row))
            && (top..=hy - 3).all(|row| self.flight_clear(hx, row))
            && (top..ty).all(|row| self.flight_clear(tx, row))
            && (tx.min(sx).min(hx)..=tx.max(sx).max(hx)).all(|u| self.flight_clear(u, top))
    }

    fn departure(&self, v: Visitor) -> Option<Flight> {
        let now = self.clock_ticks;
        let (hx, hy) = v.root;
        let (x, y) = (v.actor.x.div_euclid(16), v.actor.y.div_euclid(16));
        let source = self.ground_climate(hx)?;
        if source != if v.kind == 20 { 8 } else { 12 }
            || self.ground_climate(x) != Some(source)
            || hx.abs_diff(x) > 5
            || hy.abs_diff(y) > 6
            || self.weather_is_rain(hx)
            || self.surface(hx) != hy
            || !matches!(self.tile(hx, hy), 1..=3)
            || self.roost_at(hx, hy)
            || self.nursery_at(v.root)
        {
            return None;
        }
        let px = self.x.floor() as i32;
        let mut best = None;
        // One 13-column survey per probe. Require an actual exposed
        // sprig or active growth, never a color boundary, hash or marker.
        for tx in px - 6..=px + 6 {
            let distance = tx.abs_diff(hx);
            if !(5..=RANGE_X).contains(&distance) || self.weather_is_rain(tx) {
                continue;
            }
            let ty = self.surface(tx);
            if hy.abs_diff(ty) > 4 || self.shifting_floor(tx, ty) {
                continue;
            }
            let Some(destination) = self.ground_climate(tx) else {
                continue;
            };
            if destination < 7 || source == destination {
                continue;
            }
            let Some(food) = self.flight_food(tx, ty) else {
                continue;
            };
            if self.nursery_at((tx, ty)) || self.roost_at(tx, ty) || self.ruin_reserved((tx, ty)) {
                continue;
            }
            let rank = (food == 1, distance, tx, ty, destination, food);
            if best.map_or(true, |prev| rank < prev) {
                best = Some(rank);
            }
        }
        let (_, _, tx, ty, destination, food) = best?;
        let ridge = (tx.min(x).min(hx)..=tx.max(x).max(hx))
            .map(|u| self.surface(u))
            .min()?;
        if ridge.abs_diff(hy) > 6 || ridge.abs_diff(ty) > 6 {
            return None;
        }
        Some(Flight {
            home: v.root,
            variant: v.variant,
            kind: v.kind,
            source,
            target: (tx, ty),
            destination,
            food,
            ceiling: (ridge - 5).min(y),
            start: now,
            until: now,
            landed: None,
        })
    }

    pub(super) fn flight_goal(&mut self, v: Visitor) -> Option<(i32, Point)> {
        #[cfg(test)]
        if self.wild.migration.paused {
            return None;
        }
        let now = self.clock_ticks;
        let day = now.rem_euclid(14_400);
        if self.terrain_version() != UNIFIED
            || v.variant < -1
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || self.road.down()
            || self.roots.hearth.hp <= 0
            || v.root.0.abs_diff(self.x.floor() as i32) > 20
            || v.root.1.abs_diff(self.y.floor() as i32) > 12
        {
            return None;
        }
        let mut f = match self.wild.migration.active.filter(|f| f.until >= now) {
            Some(f) if !f.owns(v) => return None,
            Some(f) => f,
            None => {
                // Two daylight feeding windows, each leaves a full
                // crossing budget before the community's night rest.
                if now < self.wild.migration.next_probe || !matches!(day,60..=2400|4800..=6800) {
                    return None;
                }
                self.wild.migration.next_probe = now.saturating_add(30);
                #[cfg(test)]
                {
                    self.wild.migration.probes += 1;
                }
                self.departure(v)?
            }
        };
        if !f.available(self) || !self.crossing(v, &f) {
            return None;
        }
        let a = v.actor;
        let (tx, ty) = f.target;
        if f.landed.is_none() && (a.x, a.y) == (center(tx), center(ty - 1)) {
            f.landed = Some(now);
        }
        let phase = f.phase(now);
        let (end_x, end_y) = if phase == 3 {
            (center(f.home.0), center(f.home.1 - 3))
        } else {
            (center(tx), center(ty - 1))
        };
        let top = center(f.ceiling);
        // One straight segment at a time. The ordinary visitor tick
        // still owns velocity, axis collision, crowding and focus.
        let goal = if phase == 2 {
            (
                if f.food == 1 { neighbours::REST } else { FEED },
                (a.x, a.y),
            )
        } else if (a.x, a.y) == (end_x, end_y) {
            self.wild.migration.active = None;
            // A completed round trip ends the local feeding window.
            // A blocked or interrupted departure instead gets a short retry.
            self.wild.migration.next_probe =
                now.saturating_add(if day < 4800 { 4800 } else { 14_460 } - day);
            return Some((neighbours::REST, (a.x, a.y)));
        } else if a.x == end_x {
            (neighbours::FOLLOW, (end_x, end_y))
        } else if a.y != top {
            (neighbours::FOLLOW, (a.x, top))
        } else {
            (neighbours::FOLLOW, (end_x, top))
        };
        f.until = now.saturating_add(STEP);
        self.wild.migration.active = Some(f);
        self.wild.migration.next_probe = now.saturating_add(300);
        Some(goal)
    }

    pub(crate) fn flight_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        let Some(f) = self
            .wild
            .migration
            .active
            .filter(|f| self.clock_ticks < f.until)
        else {
            return p;
        };
        let Some(v) = self
            .wild
            .visitor
            .iter()
            .chain(self.wild.neighbours.slots.iter().flatten())
            .find(|v| f.owns(**v))
        else {
            return p;
        };
        if !v.actor.awake
            || v.actor.alarm > self.clock_ticks
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || self.road.down()
            || self.roots.hearth.hp <= 0
            || self.weather_is_rain(v.actor.x.div_euclid(16))
            || !f.available(self)
            || !self.crossing(*v, &f)
        {
            return p;
        }
        let Some(current) = self.ground_climate(v.actor.x.div_euclid(16)) else {
            return p;
        };
        p[..14].copy_from_slice(&[
            FLT1,
            f.phase(self.clock_ticks),
            v.kind,
            f.source,
            f.destination,
            f.home.0,
            f.home.1,
            f.target.0,
            f.target.1,
            v.actor.x,
            v.actor.y,
            f.food,
            (self.clock_ticks - f.start) as i32,
            current,
        ]);
        p
    }
}
#[cfg(test)]
mod tests;
