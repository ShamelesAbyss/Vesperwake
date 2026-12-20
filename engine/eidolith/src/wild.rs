//! WLD1 is an opt-in extension to VPC1. No changes to Classic or TRL1.
use crate::{
    cataclysm::{History, Identity},
    vesper_world::VesperWorld,
    worldforge::WorldKey,
};
#[derive(Clone, Debug, Default)]
pub struct Wild {
    pub(crate) remedy: Option<(i32, i64)>,
    pub(crate) hunt: Option<crate::hunt::Hunt>,
    pub(crate) serial: i32,
    pub(crate) pulse: u8,
    pub animals: [Animal; 3],
    pub history: Option<History>,
    pub tools: u32,
}
pub fn identity(k: WorldKey) -> Identity {
    Identity {
        slot_id: u128::from_be_bytes(k.id),
        world: crate::genesis::World {
            size: k.size,
            seed: k.seed,
        },
    }
}
impl Wild {
    pub(crate) fn append(&self, out: &mut Vec<u8>) {
        if let Some(h) = &self.history {
            out.extend(b"WLD1");
            out.extend(h.encode());
            out.extend(self.tools.to_be_bytes())
        }
    }
    pub(crate) fn read(key: WorldKey, b: &[u8]) -> Result<Self, &'static str> {
        if b.is_empty() {
            return Ok(Self::default());
        }
        if b.len() != 50 || &b[..4] != b"WLD1" {
            return Err("invalid Wild page");
        }
        let h = History::decode(identity(key), &b[4..46]).ok_or("bad Wild history")?;
        let tools = u32::from_be_bytes(b[46..].try_into().unwrap());
        if tools & !15 != 0 {
            return Err("unsupported Wild equipment");
        }
        Ok(Self {
            history: Some(h),
            tools,
            ..Self::default()
        })
    }
}
impl VesperWorld {
    pub fn wild_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if let Some(k) = self.continental_key() {
            p[0] = 0x574c4431;
            self.publish_hunt(&mut p);
            p[27] = k.size as i32;
            let here = self.x.floor() as i32;
            if let Some(s) = self
                .ruins()
                .unwrap()
                .0
                .iter()
                .flatten()
                .min_by_key(|s| (s.x - here).abs())
            {
                let a = self.wild.animals[(s.kind - 1) as usize];
                if a.awake {
                    p[1] = s.kind;
                    p[2] = a.x;
                    p[3] = a.y;
                    p[4] = a.facing;
                    p[5] = a.intent;
                    p[6] = i32::from(a.goal == (a.x, a.y));
                    p[7] = (self.clock_ticks % 240) as i32;
                }
            }
        }
        p
    }
}
use crate::{genesis::Matter, trails::Ruin};
/// One owner per natural site, independent of the collision/view chunk caches.
/// Coordinates in sixteenths of a tile. Sleep freezes locomotion, not the day.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Animal {
    pub x: i32,
    pub y: i32,
    pub goal: (i32, i32),
    pub intent: i32,
    pub facing: i32,
    pub alarm: i64,
    pub next: i64,
    pub awake: bool,
}
fn center(x: i32) -> i32 {
    x * 16 + 8
}
impl VesperWorld {
    fn habitat_ok(&self, s: Ruin, x: i32, y: i32) -> bool {
        if self.tile(x, y) != 0 {
            return false;
        }
        let water = self
            .continental_cell(x, y)
            .is_some_and(|c| c.matter == Matter::Water);
        if s.kind == 3 {
            water
        } else {
            !water
        }
    }
    fn clear_ray(&self, s: Ruin, from: (i32, i32), to: (i32, i32)) -> bool {
        let (dx, dy) = (to.0 - from.0, to.1 - from.1);
        let n = dx.abs().max(dy.abs()) * 2;
        (1..n).all(|i| {
            let cell = (
                (center(from.0) + 16 * dx * i / n).div_euclid(16),
                (center(from.1) + 16 * dy * i / n).div_euclid(16),
            );
            cell == to || self.habitat_ok(s, cell.0, cell.1)
        })
    }
    fn select_goal(&self, s: Ruin, a: &Animal) -> (i32, i32, i32) {
        let t = self.clock_ticks;
        let from = (a.x.div_euclid(16), a.y.div_euclid(16));
        let (x, y) = (s.x, s.y);
        let side = if self.x < x as f64 + 0.5 { 1 } else { -1 };
        let close =
            (self.x - a.x as f64 / 16.).abs() < 1.6 && (self.y - a.y as f64 / 16.).abs() < 1.7;
        let phase = ((t / 120) + (self.seed.rem_euclid(2))) % 2;
        let dir = if phase == 0 { -1 } else { 1 };
        let scared = t < a.alarm;
        if s.kind == 2 && self.lamp_count > 0 && !scared {
            let mut best = 200;
            let mut target = None;
            for i in from.0 - 6..=from.0 + 6 {
                for j in from.1 - 6..=from.1 + 6 {
                    let d = (i - from.0).pow(2) + (j - from.1).pow(2);
                    if d < best && self.is_placed_lumen(i, j) && self.clear_ray(s, from, (i, j)) {
                        for (dx, dy) in [(dir, 0), (0, -1), (-dir, 0), (0, 1)] {
                            if self.habitat_ok(s, i + dx, j + dy)
                                && self.clear_ray(s, from, (i + dx, j + dy))
                            {
                                best = d;
                                target = Some((i + dx, j + dy, 4));
                                break;
                            }
                        }
                    }
                }
            }
            if let Some(goal) = target {
                return goal;
            }
        }
        match s.kind {
            1 => {
                if scared || close {
                    return (x + side * 4, y - 8, 3);
                }
                if phase == 0 {
                    // Prefer a windward ledge with a real shoulder. A missing roost is never a perch.
                    for dx in [2, -3, 4, -5] {
                        let i = x + dx;
                        let floor = self.surface(i);
                        if self.tile(i, floor) != 0
                            && self.tile(i, floor - 1) == 0
                            && self.tile(i, floor - 2) == 0
                            && self.clear_ray(s, from, (i, floor - 1))
                        {
                            return (i, floor - 1, 2);
                        }
                    }
                }
                (x + if (t / 60) % 2 == 0 { -4 } else { 3 }, y - 6, 1)
            }
            2 => {
                if scared {
                    return (x + side, s.seat - 1, 3);
                }
                // Leave the rock only through a real opening. Otherwise cling to the vault.
                if from.1 < s.y + s.detail && phase == 0 {
                    return (x, s.seat - 2, 5);
                }
                if phase == 1 && self.habitat_ok(s, x, y - 1) && self.clear_ray(s, from, (x, y - 1))
                {
                    return (x, y - 1, 5);
                }
                (x + dir, s.seat - 2, 2)
            }
            _ => {
                let sign = if scared { side } else { dir };
                for dx in (1..=5).rev() {
                    let i = x + sign * dx;
                    let j = s.detail + if scared { 1 } else { 0 };
                    if self.habitat_ok(s, i, j) && self.clear_ray(s, from, (i, j)) {
                        return (i, j, if scared { 3 } else { 6 });
                    }
                }
                (x, s.detail, 7)
            }
        }
    }
    pub(crate) fn wildlife_tick(&mut self) {
        if self.continental_key().is_none() || self.clock_ticks % 3 != 0 {
            return;
        }
        let sites = self.ruins().unwrap().0;
        for s in sites.into_iter().flatten() {
            let slot = (s.kind - 1) as usize;
            let mut a = self.wild.animals[slot];
            if (self.x - s.x as f64).abs() > 48. || (self.y - s.y as f64).abs() > 52. {
                self.wild.animals[slot].awake = false;
                continue;
            }
            if a.intent == 0 {
                a.x = center(s.x);
                a.y = center(match s.kind {
                    1 => s.y - 6,
                    2 => s.seat - 2,
                    _ => s.detail,
                });
                a.facing = 1;
            }
            let (x, y) = (a.x.div_euclid(16), a.y.div_euclid(16));
            if !self.habitat_ok(s, x, y) {
                // A new solid can occupy the animal's own cell. Evacuate only
                // to a face-adjacent valid cell, otherwise remain dormant.
                let Some((i, j)) = [(0, -1), (-1, 0), (1, 0), (0, 1)]
                    .into_iter()
                    .find(|&(i, j)| self.habitat_ok(s, x + i, y + j))
                else {
                    a.awake = false;
                    self.wild.animals[slot] = a;
                    continue;
                };
                a.x = center(x + i);
                a.y = center(y + j);
                a.next = 0;
            }
            if !a.awake || self.clock_ticks >= a.next {
                let (i, j, reason) = self.select_goal(s, &a);
                a.goal = (center(i), center(j));
                a.intent = reason;
                a.next = self.clock_ticks.saturating_add(15);
            }
            a.awake = true;
            let step = match a.intent {
                3 => 6,
                5 => 5,
                6 => 2,
                _ => 4,
            };
            let dx = (a.goal.0 - a.x).clamp(-step, step);
            let dy = (a.goal.1 - a.y).clamp(-step, step);
            let ok = |x: i32, y: i32| self.habitat_ok(s, x.div_euclid(16), y.div_euclid(16));
            let mut moved = false;
            if dx != 0 && ok(a.x + dx, a.y) {
                a.x += dx;
                a.facing = dx.signum();
                moved = true
            }
            if dy != 0 && ok(a.x, a.y + dy) {
                a.y += dy;
                moved = true
            }
            if !moved && (dx != 0 || dy != 0) {
                a.intent = 7;
                if s.kind == 1 && ok(a.x, a.y - 4) {
                    a.y -= 4
                }
            }
            self.wild.animals[slot] = a;
        }
    }
    pub(crate) fn disturb(&mut self, x: i32, y: i32) {
        for a in &mut self.wild.animals {
            if a.awake && (a.x.div_euclid(16) - x).abs() <= 6 && (a.y.div_euclid(16) - y).abs() <= 8
            {
                a.next = 0;
                a.alarm = self.clock_ticks.saturating_add(72);
            }
        }
    }
}

#[cfg(test)]
#[test]
fn an_edited_wall_breaks_the_sight_line() {
    let key = WorldKey {
        seed: 8,
        size: crate::genesis::Size::Tiny,
        id: [6; 16],
    };
    let mut w = VesperWorld::begin_continental(key, 91).unwrap();
    let site = w.ruins().unwrap().0[0].unwrap();
    let x = site.x;
    let y = site.y - 5;
    let ray = |w: &VesperWorld| w.clear_ray(site, (x - 2, y), (x + 2, y));
    assert!(ray(&w));
    assert!(w.change_tile(x, y, 3));
    assert!(!ray(&w));
    assert!(w.change_tile(x, y, 0));
    assert!(ray(&w));
}
