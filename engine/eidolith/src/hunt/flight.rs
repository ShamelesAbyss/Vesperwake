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
}
impl Default for Cast {
    fn default() -> Self {
        Self {
            focus: 120,
            shots: Vec::new(),
            last_launch_tick: -1,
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

fn cost(kind: i32) -> i32 {
    match kind {
        2 => 45,
        6 => 90,
        _ => 60,
    }
}
impl VesperWorld {
    pub(crate) fn flight_report(&self, out: &mut [i32; 28]) {
        let Some(a) = self.wild.hunt.as_ref().filter(|a| matches!(a.state, 1..=3)) else {
            return;
        };
        let kind = self.roots.kit.cast_kind();
        out[24] = a.cast.focus
            | (kind << 8)
            | (i32::from(
                a.state == 1
                    && a.cast.shots.len() < MAX_HUNT_SHOTS
                    && a.cast.last_launch_tick != self.clock_ticks
                    && kind != 0
                    && a.cast.focus >= cost(kind)
                    && a.tactics.rearm == 0
                    && !a.shell_broken(),
            ) << 12);
        if let Some(s) = a.cast.shots.last().copied() {
            out[25] = (s.x * 64.).round() as i32;
            out[26] = (s.y * 64.).round() as i32;
            out[27] = s.kind | (s.time << 4) | (s.burst << 12);
        }
    }

    pub(crate) fn launch_skill(&mut self, dx: i32, dy: i32) -> bool {
        if (dx == 0 && dy == 0) || dx.unsigned_abs() > 100 || dy.unsigned_abs() > 100 {
            return false;
        }
        // Open-world multi-projectile launch when outside a hunt.
        if self.wild.hunt.is_none() {
            let kind = self.roots.kit.cast_kind().max(1);
            let ok = self.leviathan.ensure_mut().spawn_player_projectile(
                self.x as f32,
                self.y as f32,
                dx as f32,
                dy as f32,
                kind,
            );
            if ok {
                self.wild.serial = (self.wild.serial + 1) % 100000;
            }
            return ok;
        }
        let now_tick = self.clock_ticks;
        let kind = self.roots.kit.cast_kind();
        let (sx, sy) = (self.x, self.y);
        let Some(a) = self.wild.hunt.as_mut() else {
            return false;
        };
        if a.state != 1
            || a.shell_broken()
            || a.cast.shots.len() >= MAX_HUNT_SHOTS
            || a.cast.last_launch_tick == now_tick
            || a.tactics.rearm > 0
            || kind == 0
            || a.cast.focus < cost(kind)
        {
            return false;
        }
        let speed = match kind {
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
        self.roots.kit.loose_special();
        self.wild.serial = (self.wild.serial + 1) % 100000;
        // Mirror into the native Leviathan multi-projectile world for particles & batch snapshots.
        self.leviathan.ensure_mut().spawn_player_projectile(
            sx as f32,
            sy as f32,
            dx as f32,
            dy as f32,
            kind,
        );
        true
    }

    fn clear_segment(&self, x: f64, y: f64, dx: f64, dy: f64) -> bool {
        let steps = (dx.abs().max(dy.abs()) * 8.).ceil().max(1.) as i32;
        (1..=steps).all(|i| {
            let t = f64::from(i) / f64::from(steps);
            self.tile((x + t * dx).floor() as i32, (y + t * dy).floor() as i32) == TILE_AIR
        })
    }

    pub(super) fn flight_step(&mut self) {
        let Some(mut pending) = self.wild.hunt.as_mut().map(|a| {
            a.cast.focus = (a.cast.focus + 1).min(120);
            std::mem::take(&mut a.cast.shots)
        }) else {
            return;
        };
        if pending.is_empty() {
            return;
        }
        let mut kept = Vec::with_capacity(pending.len());
        for mut s in pending.drain(..) {
            if s.burst > 0 {
                s.burst -= 1;
                if s.burst > 0 {
                    kept.push(s);
                }
                continue;
            }
            let Some(a) = self.wild.hunt.as_ref() else {
                break;
            };
            if a.state != 1 || a.shell_broken() || s.time >= 32 {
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
            s.vy += match s.kind {
                1 => 0.006,
                2 => 0.002,
                3..=5 => 0.003,
                _ => 0.,
            };
            let dx = f64::from(tx) / 16. - s.x;
            let dy = f64::from(ty) / 16. - s.y;
            let distance = dx * dx + dy * dy;
            let radius = match s.kind {
                6 => 1.4,
                5 => 0.9,
                _ => 0.58,
            };
            let hit = open && distance <= radius * radius && self.clear_segment(s.x, s.y, dx, dy);
            let Some(a) = self.wild.hunt.as_mut() else {
                break;
            };
            if hit {
                a.spell_hit(s.kind, middle && distance < 0.16);
                self.wild.serial = (self.wild.serial + 1) % 100000;
                s.burst = 12;
            }
            kept.push(s);
        }
        if let Some(a) = self.wild.hunt.as_mut() {
            a.cast.shots = kept;
        }
    }
}
