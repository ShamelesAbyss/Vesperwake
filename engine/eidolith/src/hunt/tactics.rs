//! Transient, fixed-tick combat. Nothing here is a second actor or a save page.
use super::*;

#[derive(Clone, Debug, Default)]
pub(super) struct Tactics {
    pub span: i32,
    pub last_danger: i32,
    pub rearm: i32,
    pub dodge: bool,
    flank: i32,
    pierced: bool,
}

impl Hunt {
    pub(super) fn begin_windup(&mut self, deep: bool) {
        use Boss::*;
        // A second, single-tile strike leaves at least one clear tile
        // between the two warnings. Both positions freeze together.
        let phase = self.fight.phase();
        let side = if self.cycle % 2 == 1 { 1 } else { -1 };
        let flank = if deep && phase >= 2 {
            match self.boss {
                FenCrown | BellEater if phase == 2 => 0,
                PearlWidow => -self.x.signum() * (self.radius + 2),
                TideFather => self.x.signum() * (self.radius + 2),
                KilnHeart | CinderOracle => -side * (self.radius + 3),
                HoneySaint | StarWarden => side * (self.radius + 3),
                _ => side * (self.radius + 2),
            }
        } else {
            0
        };
        self.tactics = Tactics {
            span: self.timer,
            last_danger: i32::MAX,
            flank,
            ..Tactics::default()
        };
    }

    pub(super) fn in_danger(&self, x: i32, y: i32) -> bool {
        y >= self.floor - 1
            && ((x - self.center).abs() <= self.radius || x == self.center + self.tactics.flank)
    }

    // Marker and hit test share the exact same fixed-point path, including
    // the diving Scribe and the Choir's instantaneous change of flank.
    fn target(&self) -> (i32, i32, bool) {
        use Boss::*;
        let base = (16 * self.x + 8, 16 * self.y);
        if !matches!(self.state, 1 | 2) {
            let open = self.state == 3 && self.timer > 0 && self.surface_in == 0 && !self.hit;
            return (base.0, base.1 - if self.state == 4 { 8 } else { 24 }, open);
        }
        let span = self.tactics.span.max(1);
        let t = 32 * (span - self.timer) / span;
        let arc = t * (32 - t) / 16;
        let side = if self.cycle % 2 == 1 { 1 } else { -1 };
        // Horizontal travel, height above the arena floor and opening.
        let (dx, h, window) = match self.boss {
            FenCrown => (32 - t, 20 + arc / 2, 8..=22),
            BellEater => (16 - t, 12 + arc, 12..=24),
            PearlWidow => (48 - 3 * t, 23 + arc, 5..=17),
            StormKite => (56 - 3 * t, 68 - 2 * t, 16..=27),
            KilnHeart => (32 - 8 * (t / 8), 18 + t % 8, 6..=18),
            TideFather => (56 - 2 * t, 14 + arc / 2, 14..=26),
            HollowChoir => (if t < 16 { 32 } else { -32 }, 25, 16..=27),
            HoneySaint => (2 * t - 32, 42 - arc, 9..=22),
            StarWarden => (48 - 2 * t, 64 - t * t / 20, 15..=26),
            CinderOracle => (t - 24, 14 + arc, 4..=16),
        };
        let open = self.state == 1
            && self.fight.health() > 1
            && !self.tactics.pierced
            && window.contains(&t);
        (base.0 + side * dx, base.1 - h, open)
    }

    pub(super) fn publish_tactics(&self, p: &mut [i32; 28]) {
        let (x, y, open) = self.target();
        p[2] = x;
        p[3] = y;
        p[4] = self.fight.max_health() as i32;
        p[5] = i32::from(open && self.tactics.rearm == 0)
            | (i32::from(self.tactics.dodge) << 1)
            | (i32::from(self.tactics.rearm > 0) << 2)
            | (i32::from(self.tactics.pierced) << 3);
        p[6] = self.tactics.span;
        p[7] = self.tactics.flank;
    }
}

impl VesperWorld {
    /// A successful windup shot cracks the shell but never skips the
    /// defensive beat or kills through it. Recovery uses the same strike as
    /// the accessibility button. All rejected attempts preserve ammo.
    pub(crate) fn try_hunt_attack(&mut self, dx: i32, dy: i32) -> bool {
        if (dx == 0 && dy == 0)
            || dx.unsigned_abs() > 100
            || dy.unsigned_abs() > 100
            || self.qa_force_reject_edits
            || self.roots.hearth.hp <= 0
            || self.bell.view.site.is_some()
        {
            return false;
        }
        let Some(a) = &self.wild.hunt else {
            return false;
        };
        let (mx, my, open) = a.target();
        if !open || a.tactics.rearm > 0 {
            return false;
        }
        let (x, y) = (f64::from(mx) / 16. - self.x, f64::from(my) / 16. - self.y);
        let dot = x * f64::from(dx) + y * f64::from(dy);
        let distance = x * x + y * y;
        let reach = self.roots.kit.reach();
        // A 30 degree cone and a half-tile trace, including the target.
        if dot <= 0.
            || dot * dot < 0.75 * distance * f64::from(dx * dx + dy * dy)
            || distance > f64::from(reach * reach)
        {
            return false;
        }
        let steps = (2. * x.abs().max(y.abs())).ceil() as i32;
        for i in 1..=steps {
            let t = f64::from(i) / f64::from(steps);
            if self.tile(
                (self.x + t * x).floor() as i32,
                (self.y + t * y).floor() as i32,
            ) != TILE_AIR
            {
                return false;
            }
        }
        if a.state == 3 {
            if !self.core_in_reach(a, reach) {
                return false;
            }
            self.strike_open_core();
        } else {
            // Oracle Glass focuses a shot through an opening. A repeat
            // victory cannot stack this effect or increase ammo consumption.
            let cost = if self.keeps(Boss::CinderOracle) {
                8
            } else {
                12
            };
            let a = self.wild.hunt.as_mut().unwrap();
            let damage = self.roots.kit.strike(a.boss.profile().health / cost);
            a.fight.hit(damage.min(a.fight.health() - 1));
            a.tactics.pierced = true;
            a.tactics.rearm = 12;
        }
        self.wild.serial = (self.wild.serial + 1) % 100000;
        true
    }

    pub(super) fn strike_open_core(&mut self) {
        // The Bell still demands successive counters or a placed light.
        let hollow = self.world_plan().is_some()
            && self.wild.hunt.as_ref().is_some_and(|a| {
                a.boss == Boss::BellEater
                    && a.fight.phase() == 2
                    && !a.echo
                    && !self.nearby_resonator(a.x, a.y)
            });
        let a = self.wild.hunt.as_mut().unwrap();
        let mut force = self.roots.kit.strike((a.boss.profile().health + 2) / 3);
        if a.tactics.dodge {
            force += force / 2;
        }
        a.fight.hit(if hollow { (force + 3) / 4 } else { force });
        a.echo = hollow;
        a.hit = a.follow_up || !self.roots.kit.paired();
        a.follow_up = true;
        a.tactics.rearm = 12;
        if a.fight.health() == 0 {
            a.state = 4;
        }
    }
}
