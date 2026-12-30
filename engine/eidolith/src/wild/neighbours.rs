// SPDX-License-Identifier: Apache-2.0
//! A small resident population for River. The same Visitor moves when it
//! becomes the WLD1 focus. Only the advertised focus may threaten the player.
use super::*;
use crate::genesis::Habitat;

const RESIDENTS: usize = 10;
const SPAN: i32 = 10;
const KEEP_X: u32 = 58;
const KEEP_Y: u32 = 48;
#[derive(Clone, Debug, Default)]
pub(super) struct Neighbours {
    pub(super) slots: [Option<Visitor>; RESIDENTS],
    probes: [Option<(i32, i32)>; 11],
    previous_x: Option<i32>,
    bearing: i32,
}
impl Visitor {
    pub(super) fn heard_cut(&mut self, now: i64, river: bool) {
        // More digging must not bring a recovering predator back into combat early.
        if !river || self.actor.intent != RETREAT {
            self.actor.next = 0;
        }
        self.actor.alarm = now.saturating_add(72);
    }
    pub(super) fn resident(&self, x: i32, y: i32) -> bool {
        let ax = self.actor.x.div_euclid(16);
        let ay = self.actor.y.div_euclid(16);
        (self.root.0.abs_diff(x) <= KEEP_X && self.root.1.abs_diff(y) <= KEEP_Y)
            || (ax.abs_diff(x) <= KEEP_X && ay.abs_diff(y) <= KEEP_Y)
    }
    fn distance(&self, x: i32, y: i32) -> u32 {
        self.actor
            .x
            .div_euclid(16)
            .abs_diff(x)
            .max(self.actor.y.div_euclid(16).abs_diff(y))
    }
}
impl VesperWorld {
    // Called only when rain could restore a mined moss cell. Inspect
    // existing poses, never the camera or a newly generated population.
    pub(crate) fn wildlife_occupies(&self, x: i32, y: i32) -> bool {
        if self.terrain_version() < COSMO_RIVER {
            return false;
        }
        let here = |a: &Animal| a.awake && a.x.div_euclid(16) == x && a.y.div_euclid(16) == y;
        self.wild.animals.iter().any(here)
            || self
                .wild
                .visitor
                .iter()
                .chain(self.wild.neighbours.slots.iter().flatten())
                .any(|v| here(&v.actor))
    }

    // Give the first occupant of a reed its home for its full lifetime.
    pub(crate) fn bank_resident_at(&self, x: i32, y: i32) -> bool {
        self.wild
            .neighbours
            .slots
            .iter()
            .flatten()
            .chain(self.wild.visitor.iter())
            .any(|v| matches!(v.kind, 18 | 19) && v.root == (x, y))
    }
    pub(super) fn crowds_neighbour(&self, kind: i32, next: (i32, i32), prev: (i32, i32)) -> bool {
        self.wild
            .neighbours
            .slots
            .iter()
            .flatten()
            .chain(self.wild.visitor.iter())
            .any(|v| {
                if v.kind != kind || v.variant == -2 {
                    return false;
                }
                let gap = |(x, y)| v.actor.x.abs_diff(x).max(v.actor.y.abs_diff(y));
                let d = gap(next);
                d < 6 && d < gap(prev)
            })
    }
    // One new area per wildlife beat. Candidate columns are anchored in world
    // space. Neither the screen width nor crossing a cache boundary rerolls them.
    fn recruit(&mut self, x: i32, foot: i32) {
        let n = &mut self.wild.neighbours;
        if let Some(old) = n.previous_x.replace(x) {
            if x != old {
                n.bearing = (x - old).signum();
            }
        }
        let Some(slot) = n.slots[..RESIDENTS - 1].iter().position(Option::is_none) else {
            return;
        };
        let band = foot.div_euclid(16);
        let forward = if n.bearing == 0 { 1 } else { n.bearing };
        for dx in [0, 1, -1, 2, -2, 3, -3, 4, -4, 5, -5] {
            let zone = x.div_euclid(SPAN) + dx * forward;
            let index = zone.rem_euclid(11) as usize;
            if n.probes[index] == Some((zone, band)) {
                continue;
            }
            n.probes[index] = Some((zone, band));
            if n.slots
                .iter()
                .flatten()
                .chain(self.wild.visitor.iter())
                .any(|v| v.root.0.div_euclid(SPAN) == zone && v.root.1.abs_diff(foot) <= 32)
            {
                continue;
            }
            let offset = (i64::from(zone) * 37 + self.seed.rem_euclid(89) * 7).rem_euclid(5) as i32;
            let anchor = zone * SPAN + 3 + offset;
            let side = if offset % 2 == 0 { 1 } else { -1 };
            'probe: for col in [anchor, anchor - side * 2, anchor + side * 2] {
                let surface = self.surface(col);
                let near = surface.abs_diff(foot) <= 29;
                let base = if near { surface } else { band * 16 + 8 };
                for dy in [0, -2, 2, -5, 5, -7, 7] {
                    if near && dy != 0 {
                        break;
                    }
                    let y = base + dy;
                    if self.tile(col, y - 1) != 0 {
                        continue;
                    }
                    if let Some(v) = self.local_fauna(col, y, -1, side) {
                        if !self
                            .wild
                            .neighbours
                            .slots
                            .iter()
                            .flatten()
                            .chain(self.wild.visitor.iter())
                            .any(|r| r.distance(col, y - 1) < 4)
                        {
                            self.wild.neighbours.slots[slot] = Some(v);
                            break 'probe;
                        }
                    }
                }
            }
            break;
        }
    }

    pub(super) fn neighbourhood_tick(&mut self) {
        let x = self.x.floor() as i32;
        let foot = (self.y + 0.72).round() as i32;
        self.recruit(x, foot);
        let delivery =
            self.clock_ticks % 30 == 0 && self.wind_perch().is_some() && self.wild.hunt.is_none();
        if self.clock_ticks % 30 == 0 {
            self.rejoin_family(delivery);
        }
        let visitors = &mut self.wild.neighbours.slots;
        let focus = self.wild.visitor;
        // A warning, a committed strike and a seed delivery retain ownership.
        // Otherwise require a lead of four tiles before changing the HUD focus.
        if !focus.is_some_and(|v| v.variant == -2 || matches!(v.actor.intent, WATCH | LUNGE)) {
            if delivery {
                // Reserve one perch so that a live seed courier can take
                // focus without despawning the previous occupant.
                if let Some(empty) = visitors.iter_mut().find(|item| item.is_none()) {
                    *empty = self.wild.visitor.take();
                }
            } else {
                let current = focus.map_or(99, |v| v.distance(x, foot));
                if let Some((index, _)) = visitors
                    .iter()
                    .enumerate()
                    .filter_map(|(i, item)| {
                        let v = item.as_ref()?;
                        let d = v.distance(x, foot);
                        (d <= 12 && d + 4 < current).then_some((i, d))
                    })
                    .min_by_key(|item| item.1)
                {
                    std::mem::swap(&mut self.wild.visitor, &mut visitors[index]);
                }
            }
        }
        for i in 0..RESIDENTS {
            if let Some(v) = self.wild.neighbours.slots[i].take() {
                if v.resident(x, foot) {
                    self.wild.neighbours.slots[i] = self.advance_range(v, false);
                }
            }
        }
    }

    /// WLF1 read-only companion to WLD1. Five pages, three descriptors each.
    /// Each row is the seven WLD1 pose words plus the immutable home cell.
    /// The producer never allocates, ticks, samples a new actor or edits a save.
    pub fn wildlife_page(&self, page: u32) -> [i32; 28] {
        let mut p = [0; 28];
        if page >= 5 || self.terrain_version() < COSMO_RIVER {
            return p;
        }
        p[0] = 0x574c4631;
        for (j, row) in p[1..].chunks_exact_mut(9).enumerate() {
            let slot = page as usize * 3 + j;
            let (kind, a, home, young) = match slot {
                0..=2 => {
                    let a = self.wild.animals[slot];
                    if !a.awake {
                        continue;
                    }
                    let root = self
                        .ruins()
                        .and_then(|s| {
                            s.0.into_iter()
                                .flatten()
                                .find(|r| r.kind as usize == slot + 1)
                        })
                        .map_or((0, 0), |r| (r.x, r.y));
                    (slot as i32 + 1, a, root, false)
                }
                4 => {
                    let mut bank = [0; 28];
                    self.bank_pose(&mut bank);
                    if bank[1] != 0 {
                        row[..7].copy_from_slice(&bank[1..8]);
                        row[7] = bank[2].div_euclid(16);
                        row[8] = bank[3].div_euclid(16);
                    }
                    continue;
                }
                _ => {
                    let Some(v) = (if slot == 3 {
                        self.wild.visitor
                    } else {
                        self.wild.neighbours.slots[slot - 5]
                    }) else {
                        continue;
                    };
                    (v.kind, v.actor, v.root, v.variant == brood::YOUNG)
                }
            };
            row.copy_from_slice(&[
                kind,
                a.x,
                a.y,
                a.facing,
                a.intent,
                // WLF1 only. Keep WLD1's at-goal flag and the bank pair's
                // low thirteen pose bits intact when the focus changes.
                i32::from(a.goal == (a.x, a.y)) | (i32::from(young) << 16),
                (self.clock_ticks % 240) as i32,
                home.0,
                home.1,
            ]);
        }
        p
    }
}

// Existing WLD1 pose range. The warning, lunge and recovery poses stay
// exclusive to encounters with the player.
pub(super) const REST: i32 = 4;
pub(super) const STALK: i32 = 5;
pub(super) const FOLLOW: i32 = 6;
pub(super) const SHELTER: i32 = 7;

impl VesperWorld {
    // A mined floor is not a death. Keep the same identity and horizontal
    // position while settling onto a short, dry drop. Recheck the column
    // on each beat because the player can place a block during the fall.
    pub(super) fn settle_on_shelf(&self, mut v: Visitor) -> Option<Visitor> {
        if self.terrain_version() < COSMO_RIVER || v.variant == -2 || travel(v.kind) != Travel::Foot
        {
            return None;
        }
        let a = &mut v.actor;
        let (x, y) = (a.x.div_euclid(16), a.y.div_euclid(16));
        for row in y..=y + 3 {
            if self.tile(x, row) != 0
                || self.flowing(x, row)
                || matches!(
                    self.continental_cell(x, row)?.matter,
                    Matter::Water | Matter::Lava
                )
            {
                return None;
            }
            if self.tile(x, row + 1) == 0 {
                if !self.grazer_span(v.kind, x, row) {
                    continue;
                }
            } else if !self.visitor_cell(v.kind, x, row) || self.shifting_floor(x, row + 1) {
                return None;
            }
            let target = center(row);
            let step = if a.y.rem_euclid(16) == 8 { 4 } else { 8 };
            a.y += (target - a.y).clamp(-step, step);
            a.goal = (a.x, target);
            // Falling interrupts even a committed lunge. Hunters take the
            // existing full recovery interval before any new warning.
            v.grazing.approaching = false;
            let predator = v.kind % 2 != 0;
            a.intent = if predator { RETREAT } else { 3 };
            a.next = self
                .clock_ticks
                .saturating_add(if predator { 270 } else { 18 });
            return Some(v);
        }
        None
    }

    // Sample along the longer axis, including vertical lines. A diagonal
    // may pass a corner only when at least one orthogonal step is legal.
    // The social scan admits spans of at most 11 columns and three rows.
    pub(super) fn visible_neighbour(&self, kind: i32, from: (i32, i32), to: (i32, i32)) -> bool {
        let (dx, dy) = (to.0 - from.0, to.1 - from.1);
        if dx.abs() > 11 || dy.abs() > 3 {
            return false;
        }
        let n = dx.abs().max(dy.abs());
        let mut prev = from;
        for i in 1..=n {
            let next = (
                (center(from.0) + 16 * dx * i / n).div_euclid(16),
                (center(from.1) + 16 * dy * i / n).div_euclid(16),
            );
            if !self.visitor_cell(kind, next.0, next.1)
                || (next.0 != prev.0
                    && next.1 != prev.1
                    && !self.visitor_cell(kind, next.0, prev.1)
                    && !self.visitor_cell(kind, prev.0, next.1))
            {
                return false;
            }
            prev = next;
        }
        true
    }

    // Prefer separation along the attack axis. A swimmer or flier with a
    // blocked exit can turn across it. Stop at the last legal cell instead
    // of pinning a fleeing animal against a wall or over a missing floor.
    pub(super) fn break_away(
        &self,
        v: Visitor,
        threat: (i32, i32),
        prefer_left: bool,
    ) -> (i32, i32) {
        let (x, y) = (v.actor.x.div_euclid(16), v.actor.y.div_euclid(16));
        let dx = x - threat.0;
        let dy = y - threat.1;
        let side = if dx == 0 {
            if prefer_left {
                -1
            } else {
                1
            }
        } else {
            dx.signum()
        };
        let lanes = if dy.abs() > dx.abs() {
            [(0, dy.signum()), (side, 0), (-side, 0)]
        } else {
            [(side, 0), (0, -1), (0, 1)]
        };
        let mut best = (v.actor.x, v.actor.y);
        let mut distance = 0;
        for (u, w) in lanes {
            if (w != 0 && travel(v.kind) == Travel::Foot) || u * dx + w * dy < 0 {
                continue;
            }
            for i in 1..=3 {
                let (col, row) = (x + u * i, y + w * i);
                if col.abs_diff(v.root.0) > 8
                    || row.abs_diff(v.root.1) > 8
                    || !self.visitor_step(v.kind, col, row)
                {
                    break;
                }
                if i > distance {
                    best = (center(col), center(row));
                    distance = i;
                    if i == 3 {
                        return best;
                    }
                }
            }
        }
        best
    }

    // The same nearest dry sprig a player can sample. A pollinator's
    // approach stays within its home range, and scans at most 7 columns
    // on its existing decision beat. A carved corridor through stone
    // cannot create a new treatment or let a moth fly through the roof.
    fn pollinate(&self, v: Visitor) -> Option<(i32, (i32, i32))> {
        let (x, y) = (v.actor.x.div_euclid(16), v.actor.y.div_euclid(16));
        let side = if v.actor.facing < 0 { -1 } else { 1 };
        for step in [0, 1, -1, 2, -2, 3, -3] {
            let col = x + side * step;
            if col.abs_diff(v.root.0) > 7 {
                continue;
            }
            for row in y..=y + 2 {
                if self.tile(col, row) != 0 {
                    break;
                }
                if self.tile(col, row + 1) == 0 {
                    continue;
                }
                if row.abs_diff(v.root.1) <= 4
                    && self.sprig_at(col, row + 1).is_some()
                    && self.visible_neighbour(v.kind, (x, y), (col, row))
                {
                    let goal = (center(col), center(row));
                    let settled = (v.actor.x, v.actor.y) == goal;
                    return Some((if settled { FEED } else { FOLLOW }, goal));
                }
                break;
            }
        }
        None
    }

    // A quiet, restored watch offers a rain break. Keep any intervening
    // tile occupied by the player, another animal, or water impassable.
    // The visitor still walks at its own gait and rechecks on its next beat.
    fn watch_refuge(&self, v: Visitor, x: i32, row: i32) -> Option<(i32, i32)> {
        let door = self.gatehouse_door(x, row)?;
        if door.abs_diff(v.root.0) > 7
            || v.variant < -1
            || !v.actor.awake
            || v.actor.alarm > self.clock_ticks
            || v.climb.is_some()
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || !self.weather_is_rain(door)
        {
            return None;
        }
        let hero = (self.x.floor() as i32, self.y.floor() as i32);
        for col in x.min(door)..=x.max(door) {
            let gap = col.abs_diff(hero.0).max(row.abs_diff(hero.1));
            let home = col.abs_diff(v.root.0).max(row.abs_diff(v.root.1));
            if species(v.kind).intent(gap, home, Weather::Rain, 0) == Intent::Flee
                || self.predator_near(col, row)
                || !self.walkable_bank(v.kind, col, row)
                || (col != x && self.wildlife_occupies(col, row))
            {
                return None;
            }
        }
        Some((center(door), center(row)))
    }

    // The shared shelter pose can also mean "approaching" or "under a
    // tree". Re-evaluate the actual paid shelter at offer/consent time.
    pub(super) fn settled_watch_guest(&self, v: Visitor) -> bool {
        let a = v.actor;
        a.intent == SHELTER
            && (a.x, a.y) == a.goal
            && self.watch_refuge(v, a.x.div_euclid(16), a.y.div_euclid(16)) == Some(a.goal)
    }

    // One decision per existing AI interval, not a second animal clock.
    // Nearby residents can be sensed on the same ledge or in the same
    // medium. The normal axis-by-axis movement test still owns collision.
    pub(super) fn social_goal(&self, v: Visitor, rain: bool) -> Option<(i32, (i32, i32))> {
        let (x, y) = (v.actor.x.div_euclid(16), v.actor.y.div_euclid(16));
        let mode = travel(v.kind);
        let behavior = species(v.kind).behavior;
        let habitat = COMMUNITIES[((v.kind - RANGE) / 2) as usize].habitat;
        let hunter = v.kind % 2 != 0;
        let night = matches!(self.clock_ticks.rem_euclid(14_400), 8_700..=13_200);
        let mut nearest = None;
        let mut range = match behavior {
            Behavior::Guard => 0,
            Behavior::Ambush => 4,
            Behavior::Dive if rain => 6,
            _ if hunter => 11,
            _ => 6,
        };
        let mut leader = None;
        let mut gap = 12;
        for r in self
            .wild
            .neighbours
            .slots
            .iter()
            .flatten()
            .chain(self.wild.visitor.iter())
        {
            if r.root == v.root || travel(r.kind) != mode || r.variant == -2 {
                continue;
            }
            let dy = y.abs_diff(r.actor.y.div_euclid(16));
            if dy > 3 || (mode == Travel::Foot && dy > 0) {
                continue;
            }
            let d = r.distance(x, y);
            // Check sight before accepting a candidate. A closer animal
            // behind a wall must not mask one on the open side of a ledge.
            if v.kind % 2 != r.kind % 2
                && d < range
                && self.visible_neighbour(
                    v.kind,
                    (x, y),
                    (r.actor.x.div_euclid(16), r.actor.y.div_euclid(16)),
                )
            {
                nearest = Some(r);
                range = d;
            } else if r.kind == v.kind && r.root < v.root && d < gap {
                leader = Some(r);
                gap = d;
            }
        }
        if let Some(other) = nearest {
            if hunter && x.abs_diff(v.root.0) <= 7 {
                return Some((STALK, (center(other.actor.x.div_euclid(16)), other.actor.y)));
            }
            if !hunter && x.abs_diff(v.root.0) <= 6 {
                let cue = (other.actor.x.div_euclid(16), other.actor.y.div_euclid(16));
                return Some((3, self.break_away(v, cue, v.root < other.root)));
            }
        }
        if hunter {
            // Jackals and wolves travel in file at night until they see
            // prey. Following only a lower home coordinate prevents cycles.
            if night && matches!(habitat, Habitat::VitrialSteppe | Habitat::Windgrass) {
                if let Some(r) = leader {
                    let lead = r.actor.x.div_euclid(16);
                    let col = (lead + (x - lead).signum() * 2).clamp(v.root.0 - 7, v.root.0 + 7);
                    if gap >= 2 && self.visible_neighbour(v.kind, (x, y), (lead, y)) {
                        return Some((FOLLOW, (center(col), center(y))));
                    }
                }
            }
            // Guards walk a short beat around their own territory. Test
            // both sides independently so a mined shelf shortens the route.
            if behavior == Behavior::Guard && night {
                let side = if (self.clock_ticks / 90 + i64::from(v.root.0)).rem_euclid(2) == 0 {
                    1
                } else {
                    -1
                };
                for offset in [2, 1, 0] {
                    let col = v.root.0 + side * offset;
                    if self.visible_neighbour(v.kind, (x, y), (col, y)) {
                        return Some((1, (center(col), center(y))));
                    }
                }
            }
            return None;
        }
        // Bats cling to the vault by day and fly at night. Rain at the
        // surface cannot immobilise cave residents under a rock ceiling.
        let bat = matches!(habitat, Habitat::CrystalVault | Habitat::HollowDeeps);
        if bat && !night && v.distance(self.x.floor() as i32, self.y.floor() as i32) > 5 {
            for rise in 0..=3 {
                let row = y - rise;
                if matches!(self.tile(x, row - 1), 1..=3) {
                    return Some((SHELTER, (center(x), center(row))));
                }
                if !self.visitor_cell(v.kind, x, row - 1) {
                    break;
                }
            }
        }
        if rain && mode != Travel::Water && (0..=6).contains(&(self.surface(x) - y)) {
            if v.variant == brood::YOUNG {
                if let Some(shelter) = self.young_refuge(v) {
                    return Some(shelter);
                }
            } else {
                if mode == Travel::Foot && behavior == Behavior::Graze {
                    if let Some(door) = self.watch_refuge(v, x, y) {
                        return Some((SHELTER, door));
                    }
                }
                let columns = self.trees_frame(x - self.x.floor() as i32 - 2);
                let under_tree = columns
                    .chunks_exact(7)
                    .filter(|t| matches!(t[2], 2 | 3) && (1..=5).contains(&(t[1] - y)))
                    .min_by_key(|t| t[0].abs_diff(x))
                    .map(|t| t[0]);
                if let Some(col) = under_tree {
                    if self.visible_neighbour(v.kind, (x, y), (col, y)) {
                        return Some((SHELTER, (center(col), center(y))));
                    }
                }
                if (1..=3).any(|dy| self.tile(x, y - dy) != 0) {
                    return Some((SHELTER, (v.actor.x, v.actor.y)));
                }
            }
        }
        if night
            && matches!(behavior, Behavior::Graze | Behavior::Flock)
            && !bat
            && habitat != Habitat::Cloudpine
            && v.distance(self.x.floor() as i32, self.y.floor() as i32) > 5
            && (mode == Travel::Foot || self.tile(x, y + 1) != 0)
        {
            return Some((REST, (v.actor.x, v.actor.y)));
        }
        // Static and mirror moths guide the player to exposed treatments.
        // Evasion takes precedence. Tuft owls hunt the same insects by night.
        if !rain
            && (matches!(habitat, Habitat::Thunderwreath | Habitat::VitrialSteppe)
                || (night && habitat == Habitat::Cloudpine))
        {
            if let Some(goal) = self.pollinate(v) {
                return Some(goal);
            }
        }
        if let Some(r) = leader {
            if matches!(behavior, Behavior::Flock | Behavior::School)
                && gap >= 3
                && x.abs_diff(v.root.0) < 6
                && self.visible_neighbour(
                    v.kind,
                    (x, y),
                    (r.actor.x.div_euclid(16), r.actor.y.div_euclid(16)),
                )
            {
                let behind = r.actor.x - (r.actor.facing * 2 * 16);
                return Some((FOLLOW, (behind, r.actor.y)));
            }
        }
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::genesis::Size;

    fn river() -> VesperWorld {
        river_seed(40303)
    }

    fn river_seed(seed: i64) -> VesperWorld {
        VesperWorld::begin_continental_versioned(
            WorldKey {
                seed,
                size: Size::Tiny,
                id: [44; 16],
            },
            COSMO_RIVER,
            1,
        )
        .unwrap()
    }

    fn actor(kind: i32, x: i32, y: i32) -> Visitor {
        Visitor {
            kind,
            root: (x, y + 1),
            variant: -1,
            climb: None,
            grazing: Default::default(),
            actor: Animal {
                x: center(x),
                y: center(y),
                facing: 1,
                awake: true,
                ..Animal::default()
            },
        }
    }

    #[test]
    fn pollinators_signal_only_real_exposed_treatments_and_leave_on_harvest() {
        let mut w = river();
        let (x, y) = (-200..-20)
            .find_map(|col| {
                let row = w.surface(col) - 1;
                (w.sprig_at(col, row + 1).is_some()
                    && (row - 2..=row).all(|r| w.visitor_cell(20, col, r))
                    && !w.weather_is_rain(col))
                .then_some((col, row))
            })
            .expect("seed 40303 has an exposed dry sprig");
        let mut moth = actor(20, x, y - 2);
        assert_eq!(w.pollinate(moth), Some((FOLLOW, (center(x), center(y)))));
        assert!(w.change_tile(x, y - 1, 3));
        assert_ne!(w.pollinate(moth), Some((FOLLOW, (center(x), center(y)))));
        assert!(w.change_tile(x, y - 1, 0));
        for _ in 0..44 {
            moth = w.advance_range(moth, false).unwrap();
            if moth.actor.intent == FEED {
                break;
            }
            w.clock_ticks += 3;
        }
        assert_eq!(moth.actor.intent, FEED);
        assert_eq!((moth.actor.x, moth.actor.y), (center(x), center(y)));
        assert_ne!(w.social_goal(moth, true).map(|p| p.0), Some(FEED));
        let mut danger = actor(13, x, y - 1);
        danger.root = (x - 1, y - 1);
        w.wild.neighbours.slots[1] = Some(danger);
        assert_eq!(w.social_goal(moth, false).unwrap().0, 3);
        w.wild.neighbours.slots[1] = None;
        w.wild.neighbours.slots[0] = Some(moth);
        assert_eq!(w.wildlife_page(1)[23], FEED);
        assert!(w.change_tile(x, y + 1, 0));
        let lifted = w.advance_range(moth, false).unwrap();
        assert_ne!(lifted.actor.intent, FEED);
        assert!(w.sprig_at(x, y + 1).is_none());
    }

    #[test]
    fn shoals_scatter_away_from_a_cut_using_live_submerged_cells() {
        let mut w = river_seed(22001);
        let (x, y) = (-103, -20);
        assert!(w.visitor_cell(14, x, y));
        for kind in [14, 16] {
            let mut fish = actor(kind, x, y);
            let direction = if w.visitor_cell(kind, x + 1, y) {
                1
            } else {
                -1
            };
            assert!(w.visitor_cell(kind, x + direction, y));
            w.wild.neighbours.slots[0] = Some(fish);
            w.disturb(x - direction, y);
            fish = w.wild.neighbours.slots[0].take().unwrap();
            let first = w.advance_range(fish, false).unwrap();
            assert_eq!(first.actor.intent, 3);
            assert_eq!(first.actor.x, center(x) + direction * 4);
            for _ in 0..12 {
                fish = w.advance_range(fish, false).unwrap();
                assert!(w.visitor_cell(
                    kind,
                    fish.actor.x.div_euclid(16),
                    fish.actor.y.div_euclid(16)
                ));
                assert!((fish.actor.x - center(x)) * direction >= 0);
            }
        }
    }

    // Read only ordinary River starts and WLF1. A distant known treatment
    // must be the very same exposed tile a journey can harvest.
    #[test]
    fn wild_guides_lead_to_sprigs_on_ordinary_starts() {
        for (seed, species_id) in [(1, 22), (3, 20), (4, 26), (14, 18), (158, 20)] {
            let mut w = river_seed(seed);
            let mut found = false;
            'walk: for tick in 1..=240 {
                w.step_tick(0., false);
                if tick % 3 != 0 {
                    continue;
                }
                for page in 1..5 {
                    for row in w.wildlife_page(page)[1..].chunks_exact(9) {
                        if row[0] != species_id || row[4] != FEED {
                            continue;
                        }
                        let x = row[1].div_euclid(16);
                        let soil = row[2].div_euclid(16) + 1;
                        let herb = w.sprig_at(x, soil).expect("feeding on a live treatment");
                        println!("Tiny {seed}, tick {tick}, species {species_id}, herb {herb} at ({x},{soil})");
                        found = true;
                        break 'walk;
                    }
                }
            }
            assert!(found, "seed {seed}, species {species_id}");
        }
    }

    #[test]
    fn rain_shortens_dives_and_cover_does_not_mask_open_prey() {
        let mut w = river();
        let (x, y) = (-31, w.surface(-31) - 18);
        let hawk = actor(13, x, y);
        let moth = actor(12, x + 7, y);
        w.wild.neighbours.slots[0] = Some(actor(12, x - 2, y));
        w.wild.neighbours.slots[1] = Some(moth);
        assert!(w.change_tile(x - 1, y, 3));
        assert_eq!(
            w.social_goal(hawk, false),
            Some((STALK, (moth.actor.x, moth.actor.y)))
        );
        assert_eq!(w.social_goal(hawk, true), None);
        assert!(w.change_tile(x - 1, y, 0));
        assert_eq!(
            w.social_goal(hawk, true),
            Some((STALK, (center(x - 2), center(y))))
        );
    }

    // Ordinary River starts. No direct positioning, injected residents,
    // clock changes, or AI calls. Observe only what the field publishes.
    #[test]
    fn a_stationary_player_can_watch_night_patrols_and_packs() {
        for (seed, kind, intent) in [
            (1963716225, 29, 1), // Briar bear
            (542, 21, FOLLOW),   // Shard jackal
            (591, 27, FOLLOW),   // Grass wolf
            (-11, 27, STALK),
        ] {
            let mut w = VesperWorld::begin_continental_versioned(
                WorldKey {
                    seed,
                    size: Size::Tiny,
                    id: [44; 16],
                },
                COSMO_RIVER,
                1,
            )
            .unwrap();
            let mut first = None;
            let mut moved = false;
            for tick in 1..=9300 {
                w.step_tick(0., false);
                if tick < 8700 || tick % 3 != 0 {
                    continue;
                }
                for page in 0..5 {
                    for row in w.wildlife_page(page)[1..].chunks_exact(9) {
                        if row[0] != kind
                            || row[4] != intent
                            || row[1].div_euclid(16).abs_diff(w.x.floor() as i32) > 16
                            || row[2].div_euclid(16).abs_diff(w.y.floor() as i32) > 9
                        {
                            continue;
                        }
                        let (home, x) = *first.get_or_insert(((row[7], row[8]), row[1]));
                        moved |= home == (row[7], row[8]) && x != row[1];
                    }
                }
                if moved {
                    println!("Tiny {seed}, tick {tick}, kind {kind}, pose {intent}");
                    break;
                }
            }
            assert!(moved, "seed {seed}, kind {kind}, pose {intent}");
            assert_eq!(w.roots_frame(1)[7], 100);
        }
    }

    #[test]
    fn a_blocked_flier_turns_and_a_grounded_grazer_stops_at_the_edge() {
        let mut w = river();
        let (x, y) = (-31, w.surface(-31) - 18);
        w.wild.neighbours.slots[0] = Some(actor(13, x - 2, y));
        assert!(w.change_tile(x + 1, y, 3));
        let moth = actor(12, x, y);
        let next = w.advance_range(moth, false).unwrap();
        assert_eq!(next.actor.intent, 3);
        assert_eq!((next.actor.x, next.actor.y), (center(x), center(y) - 4));
        assert!(w.change_tile(x + 1, y, 0));
        for col in x - 2..=x + 1 {
            assert!(w.change_tile(col, y + 1, 3));
        }
        w.wild.neighbours.slots[0] = Some(actor(27, x - 2, y));
        let deer = actor(26, x, y);
        assert_eq!(
            w.social_goal(deer, false),
            Some((3, (center(x + 1), center(y))))
        );
    }

    #[test]
    fn wolves_follow_at_night_until_they_see_prey_and_guards_patrol_intact_ground() {
        let mut w = river();
        let (x, y) = (-31, w.surface(-31) - 18);
        for col in x - 6..=x + 3 {
            assert!(w.change_tile(col, y + 1, 3));
        }
        let wolf = actor(27, x, y);
        w.wild.neighbours.slots[0] = Some(actor(27, x - 6, y));
        assert_eq!(w.social_goal(wolf, false), None);
        w.clock_ticks = 9000;
        assert_eq!(
            w.social_goal(wolf, false),
            Some((FOLLOW, (center(x - 4), center(y))))
        );
        assert!(w.change_tile(x - 3, y, 3));
        assert_eq!(w.social_goal(wolf, false), None);
        assert!(w.change_tile(x - 3, y, 0));
        w.wild.neighbours.slots[1] = Some(actor(26, x + 3, y));
        assert_eq!(
            w.social_goal(wolf, false),
            Some((STALK, (center(x + 3), center(y))))
        );
        let bear = actor(29, x, y);
        assert_eq!(
            w.social_goal(bear, false),
            Some((1, (center(x - 2), center(y))))
        );
        w.clock_ticks += 90;
        assert!(w.change_tile(x + 2, y + 1, 0));
        assert_eq!(
            w.social_goal(bear, false),
            Some((1, (center(x + 1), center(y))))
        );
    }

    #[test]
    fn bats_seek_a_real_ceiling_then_wake_after_dark_despite_surface_rain() {
        let mut w = river();
        let (x, y) = (-31, w.surface(-31) + 12);
        for row in y - 2..=y {
            if w.tile(x, row) != 0 {
                assert!(w.change_tile(x, row, 0));
            }
        }
        if w.tile(x, y - 3) == 0 {
            assert!(w.change_tile(x, y - 3, 3));
        }
        for kind in [34, 36] {
            let bat = actor(kind, x, y);
            w.clock_ticks = 600;
            assert_eq!(
                w.social_goal(bat, true),
                Some((SHELTER, (center(x), center(y - 2))))
            );
            w.clock_ticks = 9000;
            assert_eq!(w.social_goal(bat, true), None);
        }
    }

    #[test]
    fn overhead_and_diagonal_cover_break_pursuit_in_both_directions() {
        let mut w = river();
        let (x, y) = (-31, w.surface(-31) - 18);
        let hawk = actor(13, x, y);
        for dx in [-1, 0, 1] {
            let moth = actor(12, x + dx, y + 3);
            w.wild.neighbours.slots[0] = Some(hawk);
            w.wild.neighbours.slots[1] = Some(moth);
            assert_eq!(w.social_goal(hawk, false).unwrap().0, STALK);
            assert_eq!(w.social_goal(moth, false).unwrap().0, 3);
            assert!(w.change_tile(x, y + 1, 3));
            assert_eq!(w.social_goal(hawk, false), None);
            assert_eq!(w.social_goal(moth, false), None);
            assert!(w.change_tile(x, y + 1, 0));
        }
        // The short diagonal between two solid faces is sealed.
        assert!(w.change_tile(x, y + 1, 3));
        assert!(w.change_tile(x + 1, y, 3));
        assert!(!w.visible_neighbour(13, (x, y), (x + 1, y + 1)));
        assert!(w.change_tile(x, y + 1, 0));
        assert!(w.visible_neighbour(13, (x, y), (x + 1, y + 1)));
        assert!(w.visible_neighbour(13, (x, y), (x, y)));
        assert!(!w.visible_neighbour(13, (x, y), (x - 12, y)));
        assert!(!w.visible_neighbour(13, (x, y), (x, y + 4)));
    }

    #[test]
    fn a_cut_can_interrupt_a_strike_but_never_land_it_or_cross_a_block() {
        let mut w = river();
        let x = w.world_plan().unwrap().spawn_x + 45;
        let y = w.surface(x) - 16;
        // A controlled encounter fixture. The integration test mines a
        // natural resident's support with the public work_mine command.
        w.x = x as f64 + 0.5;
        w.y = (y + 3) as f64 + 0.28;
        w.roots.active = true;
        w.wild.tools = 1;
        let mut v = actor(27, x, y);
        v.actor.intent = LUNGE;
        v.actor.goal = (center(x), center(y + 3));
        v.actor.next = 30;
        assert!(w.change_tile(x, y + 5, 3));
        assert!(w.advance_range(v, true).is_none()); // No floor in the budget.
        assert!(w.change_tile(x, y + 4, 3));
        let mut blocked = w.clone();
        let mid = blocked.advance_range(v, true).unwrap();
        assert!(blocked.change_tile(x, y + 1, 4));
        assert!(blocked.advance_range(mid, true).is_none()); // A placed lamp is not a landing.
        assert!(blocked.change_tile(x, y + 1, 0));
        assert!(blocked.change_tile(x, y, 3));
        assert!(blocked.advance_range(mid, true).is_none());
        for _ in 0..9 {
            w.clock_ticks += 3;
            let last = v;
            v = w.advance_range(v, true).unwrap();
            assert_eq!(v.actor.intent, RETREAT);
            assert_eq!(v.actor.x, last.actor.x);
            assert!((0..=8).contains(&(v.actor.y - last.actor.y)));
            assert_eq!(w.roots.hearth.hp, 100);
        }
        assert_eq!(v.actor.y, center(y + 3));
        assert!(v.actor.next >= w.clock_ticks + 240);
        w.wild.visitor = Some(v);
        w.disturb(x + 1, y);
        assert_eq!(w.wild.visitor.take().unwrap().actor.next, v.actor.next);
        w.wild.neighbours.slots[0] = Some(v);
        w.disturb(x + 1, y);
        assert_eq!(
            w.wild.neighbours.slots[0].take().unwrap().actor.next,
            v.actor.next
        );
    }
}
