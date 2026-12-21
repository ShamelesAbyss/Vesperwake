// SPDX-License-Identifier: Apache-2.0
//! A small resident population for River. The same Visitor moves when it
//! becomes the WLD1 focus. Only the advertised focus may threaten the player.
use super::*;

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
        if page >= 5 || self.terrain_version() != COSMO_RIVER {
            return p;
        }
        p[0] = 0x574c4631;
        for (j, row) in p[1..].chunks_exact_mut(9).enumerate() {
            let slot = page as usize * 3 + j;
            let (kind, a, home) = match slot {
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
                    (slot as i32 + 1, a, root)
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
                    (v.kind, v.actor, v.root)
                }
            };
            row.copy_from_slice(&[
                kind,
                a.x,
                a.y,
                a.facing,
                a.intent,
                i32::from(a.goal == (a.x, a.y)),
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
    // One decision per existing AI interval, not a second animal clock.
    // Nearby residents can be sensed on the same ledge or in the same
    // medium. The normal axis-by-axis movement test still owns collision.
    pub(super) fn social_goal(&self, v: Visitor, rain: bool) -> Option<(i32, (i32, i32))> {
        let (x, y) = (v.actor.x.div_euclid(16), v.actor.y.div_euclid(16));
        let mode = travel(v.kind);
        let behavior = species(v.kind).behavior;
        let hunter = v.kind % 2 != 0;
        let mut nearest = None;
        let mut range = 11;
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
            if v.kind % 2 != r.kind % 2 && d < range {
                nearest = Some(r);
                range = d;
            } else if r.kind == v.kind && r.root < v.root && d < gap {
                leader = Some(r);
                gap = d;
            }
        }
        if let Some(other) = nearest {
            let target = other.actor.x.div_euclid(16);
            let toward = if target == x {
                if other.root < v.root {
                    -1
                } else {
                    1
                }
            } else {
                (target - x).signum()
            };
            // Only chase a visible target. A wall, blocked pool or missing
            // footing breaks the pursuit, even at less than one tile.
            let sight = || {
                (1..=x.abs_diff(target) as i32).all(|i| {
                    let along = x + i * toward;
                    let delta = other.actor.y.div_euclid(16) - y;
                    self.visitor_cell(v.kind, along, y + delta * i / (target - x).abs().max(1))
                })
            };
            if hunter
                && behavior != Behavior::Guard
                && (behavior != Behavior::Ambush || range <= 3)
                && x.abs_diff(v.root.0) <= 7
                && sight()
            {
                return Some((STALK, (center(target), other.actor.y)));
            }
            if !hunter && range <= 5 && x.abs_diff(v.root.0) <= 6 && sight() {
                let escape = x - toward * 3;
                return Some((3, (center(escape), v.actor.y)));
            }
        }
        if hunter {
            return None;
        }
        let night = matches!(self.clock_ticks.rem_euclid(14_400), 8_700..=13_200);
        if rain && mode != Travel::Water && y >= self.surface(x) - 6 {
            let columns = self.trees_frame(x - self.x.floor() as i32 - 2);
            let under_tree = columns
                .chunks_exact(7)
                .filter(|t| matches!(t[2], 2 | 3) && (1..=5).contains(&(t[1] - y)))
                .min_by_key(|t| t[0].abs_diff(x))
                .map(|t| t[0]);
            if let Some(col) = under_tree {
                if self.visitor_cell(v.kind, col, y) {
                    return Some((SHELTER, (center(col), center(y))));
                }
            }
            if (1..=3).any(|dy| self.tile(x, y - dy) != 0) {
                return Some((SHELTER, (v.actor.x, v.actor.y)));
            }
        }
        if night
            && matches!(behavior, Behavior::Graze | Behavior::Flock)
            && v.distance(self.x.floor() as i32, self.y.floor() as i32) > 5
            && (mode == Travel::Foot || self.tile(x, y + 1) != 0)
        {
            return Some((REST, (v.actor.x, v.actor.y)));
        }
        if let Some(r) = leader {
            if matches!(behavior, Behavior::Flock | Behavior::School)
                && gap >= 3
                && x.abs_diff(v.root.0) < 6
            {
                let behind = r.actor.x - (r.actor.facing * 2 * 16);
                return Some((FOLLOW, (behind, r.actor.y)));
            }
        }
        None
    }
}
