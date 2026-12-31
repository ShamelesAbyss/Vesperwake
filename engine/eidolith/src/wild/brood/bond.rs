// SPDX-License-Identifier: Apache-2.0
//! A visitor's memory of quiet visits belongs to this nursery. Record two
//! observed moments. Never derive affection from elapsed time or save count.
mod kinroot;
mod refuge;
use super::*;
use crate::{
    mnemosyne::{MemoryBudgetConfig, MemoryStore},
    vesper_world::crc32_ieee,
};
const VISIT: i32 = 274;
const PLANT: i32 = 126;
const CALM: i64 = 30;
const INTERVAL: i64 = 120;
const GREETING: i64 = 90;
const TAG: i32 = 0x424e4431;

#[derive(Default, Debug, Clone, Copy, PartialEq, Eq)]
pub(super) struct Bond {
    first: i64,
    second: i64,
    // Derived, never trusted from disk. No allocation on movement or reads.
    trust: u8,
}

impl Bond {
    pub(super) const BYTES: usize = 24;
    pub(super) fn last(self) -> i64 {
        self.first.max(self.second)
    }
    fn count(self) -> i32 {
        i32::from(self.first > 0) + i32::from(self.second > 0)
    }
    fn close(self) -> bool {
        self.trust >= 20
    }

    // The caretaker is a world role. No name or invented hero identity.
    // Replay exactly one or two actual encounters into a single social slot.
    fn remember(first: i64, second: i64, born: i64, key: WorldKey, nest: Point) -> Option<Self> {
        if first.checked_sub(born)? < CALM || second != 0 && second.checked_sub(first)? < INTERVAL {
            return None;
        }
        let owner = (key.seed as u64).rotate_left(13)
            ^ ((nest.0 as u32 as u64) << 32)
            ^ (nest.1 as u32 as u64);
        let caretaker = owner ^ 0x4341_5245_5441_4b45;
        let mut memory = MemoryStore::new(MemoryBudgetConfig {
            working_cap: 0,
            spatial_cap: 0,
            associative_cap: 0,
            episodic_cap: 0,
            social_cap: 1,
            skill_cap: 0,
            max_agents: 1,
        });
        for tick in [first, second].into_iter().filter(|&t| t > 0) {
            memory
                .record_social_interaction(owner, caretaker, true, tick as u64)
                .ok()?;
        }
        let contact = memory.read_owned(owner, owner).ok()?.social.first()?;
        Some(Self {
            first,
            second,
            trust: (contact.trust * 100.).round() as u8,
        })
    }

    pub(super) fn append(self, b: &mut Vec<u8>, start: usize) {
        if self.first == 0 {
            return;
        }
        b.extend(b"BND1");
        b.extend(self.first.to_be_bytes());
        b.extend(self.second.to_be_bytes());
        b.extend(crc32_ieee(&b[start..]).to_be_bytes());
    }
    pub(super) fn read(
        bytes: &mut &[u8],
        born: i64,
        key: WorldKey,
        nest: Point,
    ) -> Result<Self, &'static str> {
        const BAD: &str = "invalid quiet visits";
        let (family, tail) = bytes.split_at(Family::BYTES);
        if !tail.starts_with(b"BND1") {
            *bytes = tail;
            return Ok(Self::default());
        }
        // The checksum covers the entire preceding BRD1, including the
        // original CRC. A visit cannot be spliced onto another world's family.
        let b = tail.get(..Self::BYTES).ok_or(BAD)?;
        if b[20..] != crc32_ieee(&bytes[..family.len() + 20]).to_be_bytes() {
            return Err(BAD);
        }
        let first = i64::from_be_bytes(b[4..12].try_into().unwrap());
        let second = i64::from_be_bytes(b[12..20].try_into().unwrap());
        let visits = Self::remember(first, second, born, key, nest).ok_or(BAD)?;
        *bytes = &tail[Self::BYTES..];
        Ok(visits)
    }
}

#[derive(Clone, Copy)]
struct Path {
    x: i32,
    row: i32,
    hero: i32,
}

impl VesperWorld {
    pub(in crate::wild) fn predator_near(&self, x: i32, row: i32) -> bool {
        self.herd().any(|r| {
            r.kind >= RANGE
                && r.kind % 2 != 0
                && r.actor.awake
                && r.actor.y.div_euclid(16).abs_diff(row) <= 2
                && r.actor.x.div_euclid(16).abs_diff(x) <= 6
        })
    }

    pub(in crate::wild) fn walkable_bank(&self, kind: i32, x: i32, row: i32) -> bool {
        self.visitor_cell(kind, x, row) && self.safe_passage(x, row)
    }

    // A bonded young animal can lead across the same boards it walks on.
    // First visits, rain shelters and nursery sites still need real ground.
    fn guide_step(&self, kind: i32, x: i32, row: i32, trusted: bool) -> bool {
        if trusted {
            self.visitor_step(kind, x, row) && self.safe_passage(x, row)
        } else {
            self.walkable_bank(kind, x, row)
        }
    }

    fn safe_passage(&self, x: i32, row: i32) -> bool {
        self.visitor_cell(1, x, row - 1)
            && !self.shifting_floor(x, row + 1)
            && !self.flowing(x, row)
            && !self.flowing(x, row - 1)
            && !self.blocked(f64::from(x) + 0.5, f64::from(row) + 0.27)
    }

    // Use the stricter of visitor and Surveyor clearance. A hidden tunnel
    // or an adjacent but disconnected ledge cannot confer a visit.
    fn quiet_bank(&self, v: Visitor) -> Result<Path, i32> {
        let a = v.actor;
        let trusted = self.roots.hearth.family.is_some_and(|f| f.bond.close());
        let hero = self.x.floor() as i32;
        let x = a.x.div_euclid(16);
        let row = a.y.div_euclid(16);
        if x.abs_diff(hero) > 8
            || row + 1 != (self.y + 0.72).round() as i32
            || !self.is_grounded()
            || v.climb.is_some()
            || a.y != center(row)
            || !(hero.min(x)..=hero.max(x)).all(|u| self.guide_step(v.kind, u, row, trusted))
        {
            return Err(2);
        }
        if !a.awake
            || a.alarm > self.clock_ticks
            || !matches!(
                a.intent,
                0 | 1 | FEED | neighbours::REST | neighbours::FOLLOW
            )
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || self.road.down()
            || self.roots.hearth.hp <= 0
            || self.wild.action.anchor.is_some()
            || self.weather_is_rain(x)
            || self.weather_is_rain(hero)
            || (8700..=13200).contains(&self.clock_ticks.rem_euclid(14400))
            || self.predator_near(x, row)
            || self.predator_near(hero, row)
        {
            return Err(3);
        }
        Ok(Path { x, row, hero })
    }

    // A resting adult on a tile boundary can be outside both centre
    // checks. A grazing party walking the same way can still point out
    // food. Physical spacing always applies to the next actual step.
    fn adult_between(&self, v: Visitor, tx: i32, allow_queue: bool) -> bool {
        let (from, to) = (v.actor.x, center(tx));
        self.herd().any(|other| {
            other.kind == v.kind
                && other.variant != YOUNG
                && other.actor.y == v.actor.y
                && (from.min(to)..=from.max(to)).contains(&other.actor.x)
                && !(allow_queue
                    && other.actor.awake
                    && other.actor.intent == 1
                    && (other.actor.goal.0 - other.actor.x).signum() == (to - from).signum())
        })
    }

    // Take a short walk to greet the caretaker, then point out real plants
    // on a usable shelf. Aim for two cells of separation, the treatment's
    // normal interaction distance. Never award or reserve the indicated tile.
    fn guide(&self, v: Visitor, f: Family, path: Path) -> (i32, i32) {
        let Path { x, row, hero } = path;
        let floor = row + 1;
        let mut best = None;
        if self.clock_ticks.saturating_sub(f.bond.last()) >= GREETING {
            let stump = self.kinroot_site(v, f, path);
            for sign in [-1, 1] {
                // The current cell is a single candidate, not one per side.
                for step in i32::from(sign > 0)..=8 {
                    let tx = x + sign * step;
                    if step > 0
                        && (self.predator_near(tx, row)
                            || !self.guide_step(v.kind, tx, row, true)
                            || self.adult_between(v, tx, true)
                            || self.crowds_neighbour(
                                v.kind,
                                (center(tx), center(row)),
                                (v.actor.x, v.actor.y),
                            ))
                    {
                        break;
                    }
                    if tx == hero || tx.abs_diff(f.nest.0) > 8 || !self.reachable(tx, floor) {
                        continue;
                    }
                    if stump == Some((tx, floor)) {
                        return (tx, PLANT);
                    }
                    let tag = if let Some(herb) = self.sprig_at(tx, floor) {
                        herb
                    } else if self.fresh_cutting((tx, floor)) {
                        1
                    } else {
                        continue;
                    };
                    if !self.can_chip(tx, floor) {
                        continue;
                    }
                    let rank = (tag == 1, tx.abs_diff(hero).abs_diff(2), step, tx, tag);
                    if best.map_or(true, |old| rank < old) {
                        best = Some(rank);
                    }
                }
            }
        }
        if let Some((_, _, _, tx, tag)) = best {
            return (tx, tag);
        }
        let target = if x.abs_diff(hero) > 2 {
            hero + (x - hero).signum() * 2
        } else {
            x
        };
        (target.clamp(f.nest.0 - 8, f.nest.0 + 8), 0)
    }

    pub(in crate::wild) fn companion_goal(&self, v: Visitor) -> Option<(i32, Point)> {
        if v.variant != YOUNG {
            return None;
        }
        let f = self.roots.hearth.family?;
        if !f.bond.close() {
            return None;
        }
        let path = self.quiet_bank(v).ok()?;
        let (tx, tag) = self.guide(v, f, path);
        if tx == path.x {
            let pose = if (100..=119).contains(&tag) {
                FEED
            } else {
                neighbours::REST
            };
            Some((pose, (v.actor.x, v.actor.y)))
        } else {
            Some((neighbours::FOLLOW, (center(tx), center(path.row))))
        }
    }

    pub(crate) fn bond_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        let Some(f) = self.roots.hearth.family else {
            return p;
        };
        let bond = f.bond;
        let delay = match bond.count() {
            0 => CALM - (self.clock_ticks - f.born),
            1 => INTERVAL - (self.clock_ticks - bond.first),
            _ => 0,
        };
        p[0] = TAG;
        p[2] = 1;
        p[4] = bond.count();
        p[5] = 2;
        p[6] = f.kind;
        p[7] = delay.max(0) as i32;
        p[15] = bond.trust.into();
        if let Some(v) = self.herd().find(|v| v.variant == YOUNG) {
            p[8] = v.actor.x.div_euclid(16);
            p[9] = v.actor.y.div_euclid(16);
            p[2] = match self.quiet_bank(*v) {
                Err(stage) => stage,
                Ok(_) if delay > 0 => 4,
                Ok(_) if !bond.close() => {
                    p[3] = VISIT;
                    5
                }
                Ok(path) => {
                    let (tx, tag) = self.guide(*v, f, path);
                    if tag == 0 {
                        6
                    } else {
                        p[10] = tx;
                        p[11] = path.row + 1;
                        p[12] = tag;
                        p[13] = tx - path.hero;
                        p[14] = i32::from(tx == path.x);
                        match tag {
                            PLANT => 9,
                            1 => 8,
                            _ => 7,
                        }
                    }
                }
            };
        }
        let mut rev = self.roots.serial;
        for word in [
            p[2],
            p[4],
            p[6],
            f.nest.0,
            f.nest.1,
            f.born as i32,
            bond.last() as i32,
            (self.x * 16.).floor() as i32,
            (self.y * 16.).floor() as i32,
            self.world_session_id as i32,
            (self.world_session_id >> 32) as i32,
            self.terrain_epoch as i32,
            (self.terrain_epoch >> 32) as i32,
        ] {
            rev = rev.rotate_left(7) ^ (word as u32).wrapping_mul(0x7f4a7c15);
        }
        p[1] = (rev & 0x7fffffff) as i32;
        p
    }

    // Called only with the fresh, rechecked Roots offer. No advancing time,
    // movement, inventory transfers, terrain edits or automatic gathering.
    pub(crate) fn quiet_visit(&mut self, page: &[i32; 28]) -> bool {
        if page[2] != 5 || page[3] != VISIT {
            return false;
        }
        let Some(f) = self.roots.hearth.family.as_mut() else {
            return false;
        };
        let now = self.clock_ticks;
        let (first, second) = match f.bond.count() {
            0 => (now, 0),
            1 => (f.bond.first, now),
            _ => return false,
        };
        let Some(bond) = Bond::remember(first, second, f.born, f.key, f.nest) else {
            return false;
        };
        f.bond = bond;
        true
    }
}
