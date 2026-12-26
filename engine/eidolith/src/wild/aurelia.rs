//! Temporary movement and defense. The WLD1 save continues to hold only durable history.
use super::VesperWorld;
use crate::cataclysm::Boss;

#[derive(Clone, Debug, Default)]
pub(crate) struct Action {
    pub riding: bool,
    pub guard: u8,
    pub ward: u16,
    rest: u8,
    anchor: Option<(i32, i32)>,
    vx: f64,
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
                    return true;
                }
                let Some(anchor) = self.grapple_anchor(dx, dy) else {
                    return false;
                };
                self.wild.action.anchor = Some(anchor);
                self.wild.action.riding = false;
                true
            }
            260 => {
                if self.wild.hunt.is_some()
                    || !self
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
            262 if self.wild.hunt.is_some() && self.wild.action.rest == 0 => {
                self.wild.action.guard = 24;
                self.wild.action.rest = if self.roots.kit.buckler() { 36 } else { 48 };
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
        if self.wild.hunt.is_some() || self.lift_ticks > 0 || self.bell.view.site.is_some() {
            a.anchor = None;
            a.vx = 0.;
            a.riding = false;
        }
        if let Some((x, y)) = a.anchor {
            let (dx, dy, len, clear) = self.grapple_path(x, y);
            let a = &mut self.wild.action;
            if clear {
                let tension = ((len - 1.5) * 0.019).clamp(0., 0.06);
                a.vx = (a.vx * 0.93 + dx / len * tension + axis * 0.007).clamp(-0.165, 0.165);
                return (a.vx, dy / len * tension);
            }
            a.anchor = None;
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
