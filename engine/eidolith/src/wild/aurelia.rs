//! Temporary movement, grapple pendulum physics, and defense.
//! The WLD1 save continues to hold only durable history.
use super::VesperWorld;
use crate::cataclysm::Boss;

#[derive(Clone, Debug, Default)]
pub(crate) struct Action {
    pub riding: bool,
    pub guard: u8,
    pub ward: u16,
    rest: u8,
    pub(crate) anchor: Option<(i32, i32)>,
    vx: f64,
    tether_len: f64,
}

impl VesperWorld {
    pub(crate) fn action_report(&self, out: &mut [i32; 28]) {
        self.flight_report(out);
        let a = &self.wild.action;
        out[16] = i32::from(a.riding);
        out[17] = i32::from(a.guard);
        out[18] = i32::from(a.ward);
        out[19] = i32::from(a.rest);
        if let Some((x, y)) = a.anchor {
            out[20] = 1;
            out[21] = x;
            out[22] = y;
        }
        out[23] = i32::from(
            self.wild
                .history
                .as_ref()
                .is_some_and(|h| h.has(Boss::FenCrown)),
        );
    }

    pub(crate) fn action_use(&mut self, verb: i32, dx: i32, dy: i32) -> bool {
        if self.bell.view.site.is_some() || self.road.down() {
            return false;
        }
        match verb {
            263 => self.launch_skill(dx, dy),
            259 => {
                if self.wild.action.anchor.take().is_some() {
                    self.wild.action.tether_len = 0.0;
                    if let Some(s) = self.leviathan.get_mut() {
                        s.grapple_vel = (0.0, 0.0);
                    }
                    return true;
                }
                if dx.unsigned_abs() > 100 || dy.unsigned_abs() > 100 || dy >= 0 {
                    return false;
                }
                let length = f64::from(dx * dx + dy * dy).sqrt();
                for step in 1..=40 {
                    let distance = f64::from(step) * 0.25;
                    let x = (self.x + distance * f64::from(dx) / length).floor() as i32;
                    let y = (self.y + distance * f64::from(dy) / length).floor() as i32;
                    if self.tile(x, y) != 0 {
                        if distance < 1.5 {
                            return false;
                        }
                        self.wild.action.anchor = Some((x, y));
                        self.wild.action.tether_len = distance.clamp(1.5, 10.5);
                        self.wild.action.riding = false;
                        let s = self.leviathan.ensure_mut();
                        s.grapple_vel = (self.wild.action.vx, self.vy);
                        return true;
                    }
                }
                false
            }
            260 => {
                if !self
                    .wild
                    .history
                    .as_ref()
                    .is_some_and(|h| h.has(Boss::FenCrown))
                {
                    return false;
                }
                let a = &mut self.wild.action;
                a.riding = !a.riding;
                a.anchor = None;
                true
            }
            261 if self.inventory[4] > 0 && self.wild.action.ward == 0 => {
                self.inventory[4] -= 1;
                self.wild.action.ward = 600;
                true
            }
            262 if (self.wild.hunt.is_some()
                || self.leviathan.get().is_some_and(|s| {
                    s.projectiles.active_count() > 0 || s.ecosystem.entity_count() > 0
                }))
                && self.wild.action.rest == 0 =>
            {
                self.wild.action.guard = 24;
                self.wild.action.rest = if self.roots.kit.buckler() { 36 } else { 48 };
                let s = self.leviathan.ensure_mut();
                s.player_combat.guard.raise(0.0, 12);
                true
            }
            _ => false,
        }
    }

    pub(crate) fn action_step(&mut self, axis: f64) -> (f64, f64) {
        let a = &mut self.wild.action;
        a.guard = a.guard.saturating_sub(1);
        a.rest = a.rest.saturating_sub(1);
        a.ward = a.ward.saturating_sub(1);
        if self.lift_ticks > 0 || self.bell.view.site.is_some() {
            a.anchor = None;
            a.vx = 0.;
            a.riding = false;
        }
        if let Some((x, y)) = a.anchor {
            let ax = f64::from(x) + 0.5;
            let ay = f64::from(y) + 0.5;
            let dx = ax - self.x;
            let dy = ay - self.y;
            let len = dx.hypot(dy);
            let clear = len < 11.
                && self.tile(x, y) != 0
                && (1..(len * 4.).ceil() as i32).all(|i| {
                    let t = f64::from(i) / (4. * len);
                    let tile = (
                        (self.x + dx * t).floor() as i32,
                        (self.y + dy * t).floor() as i32,
                    );
                    tile == (x, y) || self.tile(tile.0, tile.1) == 0
                });
            if clear && dy < 0. {
                // Radial pendulum constraint conserving tangential speed + horizontal swing pump.
                let nx = -dx / len.max(1e-5);
                let ny = -dy / len.max(1e-5);
                let a = &mut self.wild.action;
                let mut vx = a.vx * 0.992 + axis * 0.011;
                let mut vy = self.vy + 0.018;
                // Remove outward radial velocity when taut to preserve tangential arc speed.
                let radial_v = vx * nx + vy * ny;
                if radial_v > 0.0 {
                    vx -= nx * radial_v;
                    vy -= ny * radial_v;
                }
                let tension = ((len - a.tether_len.max(1.5)) * 0.024).clamp(0., 0.075);
                vx = (vx + (dx / len) * tension).clamp(-0.22, 0.22);
                let pull = ((dy / len) * tension + (vy - self.vy) * 0.25).clamp(-0.18, 0.08);
                a.vx = vx;
                return (vx, pull);
            }
            self.wild.action.anchor = None;
            self.wild.action.tether_len = 0.0;
        }
        let a = &mut self.wild.action;
        if self.grounded_last_tick || a.vx.abs() < 0.001 {
            a.vx = 0.;
        } else {
            a.vx *= 0.94;
        }
        (a.vx, 0.)
    }
}
