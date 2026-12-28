//! Bounded multi-projectile flight system expanding Astra's Spellflight.
//! Preserves exact `flight_report` word layout `out[24..28]` mirroring the newest
//! active projectile for UI/HUD and existing regression tests while allowing
//! concurrent projectiles across hunts and the open world.
use super::*;

pub(super) const MAX_HUNT_SHOTS: usize = 16;

#[derive(Clone, Debug)]
pub(super) struct Cast {
    focus: i32,
    shots: Vec<Shot>,
    last_launch_tick: i64,
    // A reversal spends the current perfect defense, never a stored item.
    returned_on: Option<i32>,
    // Ephemeral, like the shot. At most one guard saving per warning.
    caught_on: Option<i32>,
    caught_ticks: u8,
    caught_left: bool,
    bloom_used: bool,
    starting_life: i32,
}
impl Default for Cast {
    fn default() -> Self {
        Self {
            focus: 120,
            shots: Vec::new(),
            last_launch_tick: -1,
            returned_on: None,
            caught_on: None,
            caught_ticks: 0,
            caught_left: false,
            bloom_used: false,
            starting_life: 0,
        }
    }
}
impl Cast {
    pub(super) fn refund(&mut self) {
        self.focus = (self.focus + 40).min(120);
    }
}
#[derive(Clone, Copy, Debug)]
struct Shot {
    x: f64,
    y: f64,
    vx: f64,
    vy: f64,
    kind: i32,
    time: i32,
    burst: i32,
}

impl Shot {
    fn gravity(self) -> f64 {
        match self.kind {
            1 => 0.006,
            2 => 0.002,
            3..=5 => 0.003,
            _ => 0.,
        }
    }

    // During a return vx and vy still describe the outbound integrator.
    // Both rendering packets report actual travel over the last tick.
    fn travel(self) -> (f64, f64) {
        if self.time > 32 && matches!(self.kind, 1 | 2) {
            (-2. * self.vx, -2. * self.vy - self.gravity())
        } else {
            (self.vx, self.vy)
        }
    }
}

fn cost(kind: i32) -> i32 {
    match kind {
        2 => 45,
        6 | 11 => 90,
        8 => 0, // Stillwater can answer Silence even with an empty ring
        10 => 40,
        _ => 60,
    }
}
// This is an answer to a specific attack, not a permanent spell unlock.
// Use the attack actually warned, including all final phase attacks.
fn reversal(effect: i32) -> i32 {
    match effect {
        1 | 2 | 10 => 7,  // snare, thorns, spores: bloom
        4 => 8,           // silence: stillwater
        3 | 9 => 9,       // quake, fracture: fault
        5 | 7 => 10,      // undertow, gust: rush
        6 | 8 | 11 => 11, // lightning, ember, meteor: nova
        _ => 0,
    }
}

impl Hunt {
    fn skill(&self, weapon: i32, tick: i64) -> (i32, bool) {
        let clear = self.cast.shots.len() < MAX_HUNT_SHOTS
            && self.cast.last_launch_tick != tick
            && self.tactics.rearm == 0;
        if self.state == 3
            && self.tactics.dodge
            && !self.follow_up
            && !self.hit
            && self.cast.returned_on != Some(self.cycle)
        {
            let kind = reversal(self.effect);
            return (
                kind,
                kind != 0
                    && clear
                    && self.surface_in == 0
                    && self.timer > 0
                    && self.cast.focus >= cost(kind),
            );
        }
        (
            weapon,
            clear
                && self.state == 1
                && weapon != 0
                && self.cast.focus >= cost(weapon)
                && !self.shell_broken(),
        )
    }

    fn reverse_hit(
        &mut self,
        cell: &mut crate::leviathan_bridge::LeviathanCell,
        kind: i32,
        hollow: bool,
        precise: bool,
    ) {
        let before = self.fight.health();
        let rate = match kind {
            7 => 36,
            8 => 33,
            9 => 42,
            10 => 35,
            _ => 47,
        };
        let mut force = self.boss.profile().health * rate / 100;
        if precise {
            force += force / 4;
        }
        if kind == 7 && !self.cast.bloom_used && self.life < self.cast.starting_life {
            self.life += 1;
            self.cast.bloom_used = true;
        }
        // The Unstruck Bell's double counter or resonator rule also applies here.
        self.strike_part_core(cell, force, hollow);
        self.echo = hollow;
        self.hit = true;
        self.follow_up = true;
        self.tactics.arcane = true;
        self.impact(before, precise, 12);
        if self.fight.health() == 0 {
            self.state = 4;
        } else if !hollow {
            self.prime_ember(kind);
        }
    }
}

impl VesperWorld {
    // The same gate drives the lit skill on the Android deck and admission.
    pub(crate) fn flight_report(&self, out: &mut [i32; 28]) {
        let Some(a) = self.wild.hunt.as_ref().filter(|a| matches!(a.state, 1..=3)) else {
            out[24] = self.field_staff_word();
            return;
        };
        let (kind, ready) = a.skill(self.roots.kit.cast_kind(), self.clock_ticks);
        out[24] = a.cast.focus | (kind << 8) | (i32::from(ready) << 12);
        // Upper bits mark a real catch, independent of the latest shot.
        // Never reuse a damage burst, phase, spell or a saved counter.
        if a.cast.caught_ticks != 0 && a.state == 1 && a.cast.caught_on == Some(a.cycle) {
            out[24] |= i32::from(a.cast.caught_ticks) << 16
                | i32::from(a.cast.caught_left) << 20;
        }
        if let Some(s) = a.cast.shots.last().copied() {
            let (vx, vy) = s.travel();
            out[25] = (s.x * 64.).round() as i32;
            out[26] = (s.y * 64.).round() as i32;
            // Quantize vel only for drawing. Gameplay retains the live trajectory.
            let signed = |v: f64| ((v * 128.).round() as i32).clamp(-127, 127) & 255;
            out[27] = s.kind
                | (s.time << 4)
                | (s.burst << 12)
                | (signed(vx) << 16)
                | (signed(vy) << 24);
        }
    }

    pub(crate) fn launch_skill(&mut self, dx: i32, dy: i32) -> bool {
        if (dx == 0 && dy == 0) || dx.unsigned_abs() > 100 || dy.unsigned_abs() > 100 {
            return false;
        }
        // Open-world multi-projectile launch when outside a hunt.
        if self.wild.hunt.is_none() {
            return self.field_attack(dx, dy, true);
        }
        let now_tick = self.clock_ticks;
        let kind = self.roots.kit.cast_kind();
        let (sx, sy) = (self.x, self.y);
        let Some(a) = self.wild.hunt.as_mut() else {
            return false;
        };
        let (kind, ready) = a.skill(kind, now_tick);
        if !ready {
            return false;
        }
        if kind >= 7 {
            a.cast.returned_on = Some(a.cycle);
        }
        let speed = match kind {
            9 => 0.27,
            10 => 0.54,
            11 => 0.39,
            1 => 0.19,
            6 => 0.22,
            _ => 0.32,
        };
        let step = speed / f64::from(dx * dx + dy * dy).sqrt();
        a.cast.shots.push(Shot {
            x: sx,
            y: sy,
            vx: f64::from(dx) * step,
            vy: f64::from(dy) * step,
            kind,
            time: 0,
            burst: 0,
        });
        a.cast.last_launch_tick = now_tick;
        a.cast.focus -= cost(kind);
        if kind < 7 {
            self.roots.kit.loose_special();
        }
        self.wild.serial = (self.wild.serial + 1) % 100000;
        true
    }

    // LEV1 presents the same shots resolved by the hunt. Re-simulating
    // mirrors in the field would produce extra hits on unrelated residents.
    pub(crate) fn pack_hunt_shots(&self, out: &mut [i32]) -> usize {
        let Some(hunt) = self.wild.hunt.as_ref().filter(|h| matches!(h.state, 1..=3)) else {
            return 0;
        };
        let mut count = 0;
        for (dst, shot) in out
            .chunks_exact_mut(6)
            .zip(hunt.cast.shots.iter().filter(|s| s.burst == 0))
        {
            let (vx, vy) = shot.travel();
            dst.copy_from_slice(&[
                (1 << 25) | shot.kind,
                (shot.x * 64.).round() as i32,
                (shot.y * 64.).round() as i32,
                (vx * 60. * 64.).round() as i32,
                (vy * 60. * 64.).round() as i32,
                8,
            ]);
            count += 1;
        }
        count
    }

    fn clear_segment(&self, x: f64, y: f64, dx: f64, dy: f64) -> bool {
        // Traverse tile boundaries exactly. Neither fast bolts nor a spell's
        // blast can squeeze through a solid corner between samples.
        let (mut col, mut row) = (x.floor() as i32, y.floor() as i32);
        let end = ((x + dx).floor() as i32, (y + dy).floor() as i32);
        let (sx, sy) = (dx.signum() as i32, dy.signum() as i32);
        let edge = |pos: f64, v: f64, cell: i32| {
            if v == 0.0 {
                f64::INFINITY
            } else {
                (f64::from(cell + i32::from(v > 0.0)) - pos) / v
            }
        };
        // The longest blast radius is 1.4 tiles. No segment needs more
        // than four boundary crossings.
        for _ in 0..=4 {
            if self.tile(col, row) != TILE_AIR {
                return false;
            }
            if (col, row) == end {
                return true;
            }
            let tx = if col == end.0 {
                f64::INFINITY
            } else {
                edge(x, dx, col)
            };
            let ty = if row == end.1 {
                f64::INFINITY
            } else {
                edge(y, dy, row)
            };
            if (tx - ty).abs() < 1e-9
                && (self.tile(col + sx, row) != TILE_AIR || self.tile(col, row + sy) != TILE_AIR)
            {
                return false;
            }
            if tx <= ty {
                col += sx;
            }
            if ty <= tx {
                row += sy;
            }
        }
        false
    }

    /// Only clear misses can reverse. Undo gravity before each of two
    /// backward steps, checking the terrain again in case a wall changed.
    /// The return is harmless even when it crosses an exposed weak point.
    fn recurve_step(&mut self, s: &mut Shot) -> bool {
        if !matches!(s.kind, 1 | 2) || s.time >= 48 {
            return false;
        }
        s.time += 1;
        for _ in 0..2 {
            s.vy -= s.gravity();
            if !self.clear_segment(s.x, s.y, -s.vx, -s.vy) {
                return false;
            }
            s.x -= s.vx;
            s.y -= s.vy;
            let (dx, dy) = (self.x - s.x, self.y - s.y);
            if dx * dx + dy * dy > 0.44 * 0.44 || !self.clear_segment(s.x, s.y, dx, dy) {
                continue;
            }
            let Some(hunt) = self.wild.hunt.as_mut() else {
                return false;
            };
            if hunt.cast.caught_on != Some(hunt.cycle) && self.wild.action.catch_grip() {
                hunt.cast.caught_on = Some(hunt.cycle);
                hunt.cast.caught_ticks = 8;
                hunt.cast.caught_left = s.vx < 0.;
                return false;
            }
        }
        s.time < 48
    }

    pub(super) fn flight_step(&mut self) {
        let Some(mut pending) = self.wild.hunt.as_mut().map(|a| {
            if a.cast.starting_life == 0 {
                a.cast.starting_life = a.life;
            }
            a.cast.focus = (a.cast.focus + 1).min(120);
            a.cast.caught_ticks = a.cast.caught_ticks.saturating_sub(1);
            std::mem::take(&mut a.cast.shots)
        }) else {
            return;
        };
        if pending.is_empty() {
            return;
        }
        // Compact in place. Keep the reserved slots even as bolts dissipate.
        let mut kept = 0;
        for i in 0..pending.len() {
            let mut s = pending[i];
            if s.burst > 0 {
                s.burst -= 1;
                if s.burst > 0 {
                    pending[kept] = s;
                    kept += 1;
                }
                continue;
            }
            let Some(a) = self.wild.hunt.as_ref() else {
                break;
            };
            // A primary hit, guard answer or end of windup cancels an unresolved cast.
            let returning = s.kind >= 7;
            let expired = if returning {
                a.state != 3 || a.hit || a.follow_up || a.timer <= 0
            } else {
                a.state != 1 || a.shell_broken()
            };
            if expired {
                continue;
            }
            if s.time >= 32 {
                if a.timer > 0 && self.recurve_step(&mut s) {
                    pending[kept] = s;
                    kept += 1;
                }
                continue;
            }
            let (tx, ty, open) = a.target();
            let middle = (2 * a.timer - a.tactics.span).abs() * 5 <= a.tactics.span;
            s.time += 1;
            if !self.clear_segment(s.x, s.y, s.vx, s.vy) {
                continue;
            }
            s.x += s.vx;
            s.y += s.vy;
            s.vy += s.gravity();
            let dx = f64::from(tx) / 16. - s.x;
            let dy = f64::from(ty) / 16. - s.y;
            let distance = dx * dx + dy * dy;
            let radius = match s.kind {
                6 => 1.4,
                5 => 0.9,
                9 => 1.05,
                11 => 0.45,
                _ => 0.58,
            };
            let hit = open && distance <= radius * radius && self.clear_segment(s.x, s.y, dx, dy);
            // The Bell pulse also guards a caster who stays within its blast.
            // Resolve the coverage at impact so the hero can run into or out of it.
            let (hx, hy) = (self.x - s.x, self.y - s.y);
            let echo = hit
                && s.kind == 6
                && hx * hx + hy * hy <= radius * radius
                && self.clear_segment(s.x, s.y, hx, hy);
            let hollow = returning && hit && self.hollow_counter();
            let Some(a) = self.wild.hunt.as_mut() else {
                continue;
            };
            if hit {
                if echo {
                    // A pulse shields briefly. It cannot manufacture a perfect parry.
                    self.wild.action.guard = self.wild.action.guard.max(12);
                }
                if returning {
                    // Precision checks lateral aim rather than the remaining distance
                    // to the edge of the hit radius, which differs between spells.
                    let cross = dx * s.vy - dy * s.vx;
                    let precise = cross * cross <= 0.04 * (s.vx * s.vx + s.vy * s.vy);
                    a.reverse_hit(&mut self.leviathan, s.kind, hollow, precise);
                } else {
                    a.spell_hit(&mut self.leviathan, s.kind, middle && distance < 0.16);
                }
                self.wild.serial = (self.wild.serial + 1) % 100000;
                s.burst = 12;
            }
            pending[kept] = s;
            kept += 1;
        }
        if let Some(a) = self.wild.hunt.as_mut() {
            pending.truncate(kept);
            a.cast.shots = pending;
        }
    }
}
