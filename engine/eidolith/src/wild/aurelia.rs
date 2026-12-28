//! Temporary movement, grapple pendulum physics, and defense.
//! The WLD1 save continues to hold only durable history.
use super::VesperWorld;
use crate::cataclysm::Boss;

mod dodge;

#[derive(Clone, Debug, Default)]
pub(crate) struct Action {
    pub riding: bool,
    // Consecutive signed, level saddle strides. Never persisted.
    pub(crate) ride_stride: i8,
    pub crouched: bool,
    down_tick: Option<i64>,
    pub(crate) down_held: bool,
    pub(crate) drop_row: Option<i32>,
    // A brief visual cue only. Collision still ignores one exact row
    // on the input edge and obeys the next platform immediately.
    pub(crate) span_departure: Option<i64>,
    pub guard: u8,
    pub ward: u16,
    rest: u8,
    pub(crate) dodge: dodge::Dodge,
    pub(crate) anchor: Option<(i32, i32)>,
    vx: f64,
    pub(super) line: Option<Box<super::cord::Line>>,
}

impl Action {
    /// A catch can bring the next guard forward. It never renews this
    /// guard, extends the parry window or grants an overlapping action.
    pub(crate) fn catch_grip(&mut self) -> bool {
        if !(18..=23).contains(&self.guard) || self.rest < self.guard {
            return false;
        }
        self.rest = self.rest.saturating_sub(18).max(self.guard);
        true
    }
}

impl VesperWorld {
    pub(crate) fn action_report(&self, out: &mut [i32; 28]) {
        self.flight_report(out);
        if out[25..28] == [0; 3] {
            out[25] = if self.roots.kit.wire_sword() {
                self.silkcut_word()
            } else if self.roots.kit.twin_knives() {
                self.crosscut_word()
            } else {
                self.ground_strike_word()
            };
        }
        let a = &self.wild.action;
        if out[25..28] == [0; 3] && self.wild.hunt.is_none() && self.bell.view.site.is_none()
            && !self.road.down() && self.roots.hearth.hp > 0 && a.anchor.is_none()
            && !a.riding && !a.dodge.evading() && a.guard == 0
        {
            if let Some(tick) = a.span_departure {
                let age = self.clock_ticks.saturating_sub(tick);
                if (1..=8).contains(&age) {
                    out[25] = 509 - age as i32;
                }
            }
        }
        if out[25..28] == [0; 3] {
            out[25] = self.rod_pose();
        }
        out[16] = if a.riding { 1 } else if a.crouched { 2 } else { 0 };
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

    // Preview, attachment and continued tension must agree on the line to
    // the center of the anchor, especially when a ray grazes a corner.
    fn grapple_path(&self, x: i32, y: i32) -> (f64, f64, f64, bool) {
        let dx = f64::from(x) + 0.5 - self.x;
        let dy = f64::from(y) + 0.5 - self.y;
        let len = dx.hypot(dy);
        let clear = dy < 0.
            && len < 11.
            && self.tile(x, y) != 0
            && (1..(len * 4.).ceil() as i32).all(|i| {
                let t = f64::from(i) / (4. * len);
                let tile = (
                    (self.x + dx * t).floor() as i32,
                    (self.y + dy * t).floor() as i32,
                );
                tile == (x, y) || self.tile(tile.0, tile.1) == 0
            });
        (dx, dy, len, clear)
    }

    pub(crate) fn grapple_anchor(&self, dx: i32, dy: i32) -> Option<(i32, i32)> {
        if self.bell.view.site.is_some()
            || self.road.down()
            || self.lift_ticks > 0
            || self.wild.hunt.is_some()
            || self.wild.action.anchor.is_some()
            || dx.unsigned_abs() > 100
            || !(-100..0).contains(&dy)
        {
            return None;
        }
        let length = f64::from(dx * dx + dy * dy).sqrt();
        let mut last = None;
        for step in 1..=40 {
            let distance = f64::from(step) * 0.25;
            let x = (self.x + distance * f64::from(dx) / length).floor() as i32;
            let y = (self.y + distance * f64::from(dy) / length).floor() as i32;
            if last == Some((x, y)) {
                continue;
            }
            last = Some((x, y));
            if self.tile(x, y) != 0 {
                return (distance >= 1.5 && self.grapple_path(x, y).3).then_some((x, y));
            }
        }
        None
    }

    pub(crate) fn action_use(&mut self, verb: i32, dx: i32, dy: i32) -> bool {
        if self.bell.view.site.is_some() || self.road.down() {
            return false;
        }
        match verb {
            263 => self.launch_skill(dx, dy),
            259 => {
                if self.wild.action.anchor.take().is_some() {
                    self.wild.action.line = None;
                    if let Some(s) = self.leviathan.get_mut() {
                        s.grapple_vel = (0.0, 0.0);
                    }
                    return true;
                }
                let Some(anchor) = self.grapple_anchor(dx, dy) else {
                    return false;
                };
                let (dx, dy, _, _) = self.grapple_path(anchor.0, anchor.1);
                self.wild.action.dodge.interrupt();
                self.wild.action.anchor = Some(anchor);
                self.wild.action.line = Some(Box::new(super::cord::Line::latch(dx, dy)));
                self.leviathan.ensure_mut().grapple_vel = (self.wild.action.vx, self.vy);
                self.wild.action.riding = false;
                self.end_courser();
                self.end_bellvault();
                self.end_wingover();
                true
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
                a.dodge.interrupt();
                a.riding = !a.riding;
                a.anchor = None;
                a.line = None;
                self.end_courser();
                self.end_bellvault();
                self.end_wingover();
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
                self.wild.action.dodge.interrupt();
                self.wild.action.guard = 24;
                self.end_courser();
                self.end_bellvault();
                self.end_wingover();
                self.wild.action.rest = if self.roots.kit.buckler() { 36 } else { 48 };
                let s = self.leviathan.ensure_mut();
                s.player_combat.guard.raise(0.0, 12);
                true
            }
            _ => false,
        }
    }

    pub(crate) fn queue_down(&mut self) -> bool {
        if self.roots.hearth.hp <= 0 || self.road.down() || self.wild.action.riding
            || self.lift_ticks > 0 || self.bell.view.site.is_some() || self.sky_duel()
            || self.wild.action.down_tick == Some(self.clock_ticks)
        {
            return false;
        }
        self.wild.action.down_tick = Some(self.clock_ticks);
        true
    }

    // Keep the original full standing clearance probe for saves, solids and
    // ceilings. The compact target is only for incoming field projectiles.
    pub(crate) fn lower_stance(&mut self, jump: bool) -> bool {
        let down = self.wild.action.down_tick.take() == Some(self.clock_ticks)
            && !jump && !self.wild.action.riding && self.lift_ticks == 0
            && self.bell.view.site.is_none() && !self.sky_duel();
        // A downward edge spends just the current foothold. Holding down
        // through a landing never cascades through the next floor.
        let fresh = down && !self.wild.action.down_held;
        self.wild.action.down_held = down;
        self.wild.action.drop_row = None;
        self.wild.action.crouched = down && self.is_grounded();
        if down {
            if let Some(line) = self.wild.action.line.as_mut() {
                line.pay_out();
                return false;
            }
            if fresh && self.wild.action.crouched && !self.blocked(self.x, self.y + 0.04) {
                self.wild.action.drop_row = self.deck_crossing(0.04);
                self.wild.action.crouched = self.wild.action.drop_row.is_none();
                if self.wild.action.drop_row.is_some() {
                    self.wild.action.span_departure = Some(self.clock_ticks);
                }
            }
        }
        down && !self.wild.action.crouched
    }

    pub(crate) fn action_step(&mut self, axis: f64) -> (f64, f64) {
        let a = &mut self.wild.action;
        a.guard = a.guard.saturating_sub(1);
        a.rest = a.rest.saturating_sub(1);
        a.ward = a.ward.saturating_sub(1);
        if self.lift_ticks > 0 || self.bell.view.site.is_some() {
            a.anchor = None;
            a.line = None;
            a.vx = 0.;
            a.riding = false;
        }
        if let Some((x, y)) = a.anchor {
            let (dx, dy, len, clear) = self.grapple_path(x, y);
            let a = &mut self.wild.action;
            if clear {
                // Radial pendulum constraint conserving tangential speed + horizontal swing pump.
                let nx = -dx / len.max(1e-5);
                let ny = -dy / len.max(1e-5);
                let mut vx = a.vx * 0.992 + axis * 0.011;
                let mut vy = self.vy + 0.018;
                // Remove outward radial velocity when taut to preserve tangential arc speed.
                let radial_v = vx * nx + vy * ny;
                if radial_v > 0.0 && a.line.as_ref().is_some_and(|line| line.taut(len)) {
                    vx -= nx * radial_v;
                    vy -= ny * radial_v;
                }
                // Let KINETICS distribute the load along the twelve links.
                let tension = a.line.as_mut().map_or(0., |line| line.reaction(dx, dy)) * 0.30;
                vx = (vx + (dx / len) * tension).clamp(-0.22, 0.22);
                let pull = ((dy / len) * tension + (vy - (self.vy + 0.018)) * 0.25).clamp(-0.18, 0.08);
                a.vx = vx;
                return (vx, pull);
            }
            self.wild.action.anchor = None;
            self.wild.action.line = None;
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
