// SPDX-License-Identifier: Apache-2.0
//! The lamp and the living orchard are the bond. The nightjar can catch
//! the wind anywhere above ground, even beyond the local skyline window.
use super::VesperWorld;

mod cloudbreak;

impl VesperWorld {
    fn nightjar_perch(&self) -> Option<(i32, i32)> {
        if self.roots.discoveries & 1 == 0 {
            return None;
        }
        let (atlas, offset) = self.atlas()?;
        let (x, level) = atlas.places[0];
        let y = level - offset;
        let hand = self.lamp_shoulder(x, y);
        if !self.lamp_installed(x, y, hand) {
            return None;
        }
        let post = x + 2 * hand;
        for root in [x - 3, x + 3] {
            if self.tended_fir((root, self.surface(root))) {
                return Some((post, y - 4));
            }
        }
        None
    }

    fn nightjar_clear(&self) -> bool {
        !self.winding
            && self.lift_ticks == 0
            && self.roots.hearth.hp > 0
            && !self.road.down()
            && !self.wild.action.riding
            && self.wild.action.anchor.is_none()
            && !self.wild.action.dodge.evading()
            && self.wild.hunt.is_none()
            && self.bell.view.site.is_none()
            && self.y + 0.72 <= f64::from(self.surface(self.x.floor() as i32)) + 0.08
    }

    pub(crate) fn nightjar_step(&mut self, edge: bool, axis: f64, occupied: bool) {
        self.wing_farewell = self.wing_farewell.saturating_sub(1);
        if self.roots.discoveries & 1 == 0 {
            self.gliding = false;
            return;
        }
        if axis.abs() > 0.08 {
            self.wing_left = axis < 0.0;
        }
        if !edge && !self.gliding {
            return;
        }
        let open = self.gliding != edge
            && !occupied
            && !self.is_grounded()
            && self.nightjar_clear()
            && self.nightjar_perch().is_some();
        if self.gliding && !open {
            self.wing_farewell = 18;
        }
        self.gliding = open;
    }

    pub(crate) fn wingover_glide(&self) -> bool {
        self.gliding
            && self.swoop.remaining == 0
            && !self.wild.action.down_held
            && !self.wild.action.crouched
            && self.wild.action.guard == 0
            && self.wild.action.dodge.stride().is_none()
            && self.nightjar_clear()
            && !self.is_grounded()
            && !self.wading_at_feet()
            && self.nightjar_perch().is_some()
    }

    fn can_swoop(&self) -> bool {
        self.nightjar_clear()
            && !self.gliding
            && self.vy > 0.
            && !self.is_grounded()
            && self.wild.action.guard == 0
            && self.roots.kit.swoop_weapon()
            && !self.wading_at_feet()
            && self.nightjar_perch().is_some()
    }

    pub(crate) fn swoop_tick(&mut self, dive: bool) {
        if !dive && !self.swoop.spent && self.swoop.remaining == 0 {
            return;
        }
        self.swoop.remaining = self.swoop.remaining.saturating_sub(1);
        if self.is_grounded() {
            self.swoop.spent = false;
        }
        if self.swoop.contact.is_none() && self.swoop.remaining != 0 && !self.can_swoop() {
            self.swoop.remaining = 0;
        }
        if dive && !self.swoop.spent && self.can_swoop() {
            self.swoop.spent = true;
            self.swoop.remaining = 18;
            self.swoop.contact = None;
            self.swoop.left = self.wing_left;
        }
    }

    // Called once per accepted attack. A miss, cast or upward swing
    // spends the same opportunity. A rejected input does not.
    pub(crate) fn take_swoop(&mut self, down: bool) -> bool {
        if self.swoop.remaining == 0 || self.swoop.contact.is_some() {
            return false;
        }
        self.swoop.remaining = 0;
        down && self.can_swoop()
    }

    // NJR1. The renderer receives one resolved world pose and one control
    // hint. Never give it an undiscovered destination or a second actor.
    pub(in crate::roots) fn nightjar_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if self.roots.discoveries & 1 == 0 || !self.nightjar_clear() {
            return p;
        }
        let Some((post, top)) = self.nightjar_perch() else {
            return p;
        };
        if self.swoop.remaining > 0 {
            let contact = self.swoop.contact;
            let (x, y) = contact.unwrap_or((self.x as f32, (self.y + 0.72) as f32));
            p[11] = 1 + i32::from(contact.is_some());
            p[12] = 18 - i32::from(self.swoop.remaining);
            p[13] = (x * 64.).round() as i32;
            p[14] = (y * 64.).round() as i32;
            p[15] = if self.swoop.left { -1 } else { 1 };
            if contact.is_none() && self.can_swoop() {
                p[16..19].copy_from_slice(&self.swoop_openings());
            }
        }
        let wind = self.visible_draft();
        let ground = self.is_grounded();
        let sign = if self.wing_left { -1 } else { 1 };
        let (pose, x, y, facing) = if self.wing_farewell > 0 && !self.gliding {
            let t = f64::from(18 - self.wing_farewell) / 18.;
            (
                4,
                self.x + f64::from(sign) * (0.88 + t),
                self.y - 1.18 - t,
                sign,
            )
        } else if ground {
            if (self.x.floor() as i32).abs_diff(post) > 12
                || (self.y - f64::from(top)).abs() > 8.
                || self.tile(post, top - 1) != 0
            {
                // No offscreen perch coordinates, only the local plume.
                if let Some(draft) = wind {
                    p[0] = 0x4e4a5231;
                    p[1] = 5;
                    p[4] = draft.side;
                    p[5] = self.clock_ticks.rem_euclid(240) as i32;
                    draft.publish(self, &mut p);
                }
                return p;
            }
            let x = f64::from(post) + 0.5;
            let call = (self.x - x).abs() <= 3. && self.clock_ticks.rem_euclid(180) < 48;
            (
                if call { 3 } else { 2 },
                x,
                f64::from(top),
                if self.x < x { -1 } else { 1 },
            )
        } else {
            if self.wading_at_feet() {
                return p;
            }
            (
                i32::from(self.gliding),
                self.x + f64::from(sign) * 0.88,
                self.y - 1.18,
                sign,
            )
        };
        p[0] = 0x4e4a5231;
        p[1] = pose;
        p[2] = (x * 64.).round() as i32;
        p[3] = (y * 64.).round() as i32;
        p[4] = facing;
        p[5] = self.clock_ticks.rem_euclid(240) as i32;
        p[6] = if ground {
            0
        } else if self.gliding {
            2
        } else {
            1
        };
        if let Some(draft) = wind {
            draft.publish(self, &mut p);
        }
        p
    }
}
