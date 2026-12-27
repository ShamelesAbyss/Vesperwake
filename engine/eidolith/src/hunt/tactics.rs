//! Transient, fixed-tick combat. Nothing here is a second actor or a save page.
use super::*;
mod cross_step;

#[derive(Clone, Debug, Default)]
pub(super) struct Tactics {
    pub span: i32,
    pub last_danger: i32,
    pub rearm: i32,
    pub dodge: bool,
    flank: i32,
    // This encounter alone remembers lateral escapes, never raw input.
    exit: i32,
    repeated: bool,
    watching: bool,
    crossings: cross_step::Crossings,
    baited: bool,
    pub(super) pierced: bool,
    pub stagger: bool,
    critical: bool,
    pub(super) wire_open: bool,
    pub(super) arcane: bool,
    pub(super) dealt: i32,
    pub(super) ember: Option<super::ember::Ember>,
    pub(super) flash: i32,
    // Three-bit outcome and four-bit age are transient WLD1 duel metadata.
    pub(super) defense: i32,
    pub(super) defense_ticks: i32,
}

impl Hunt {
    pub(super) fn observe_exit(&mut self, x: i32, y: i32, unguarded_escape: bool) {
        let lane = x - self.center;
        let t = &mut self.tactics;
        // A guard, high jump or hit breaks both patterns.
        // A response itself never charges another one.
        if !t.watching
            || !unguarded_escape
            || self.answer != 0
            || y < self.floor - 1
            || lane.abs() <= self.radius
        {
            t.exit = 0;
            t.crossings = Default::default();
            return;
        }
        t.repeated = lane.signum() == t.exit.signum();
        if t.exit != 0 && !t.repeated && matches!(self.boss, Boss::FenCrown | Boss::StormKite) {
            t.crossings.learn(self.boss, self.cycle, t.exit, lane);
        }
        t.exit = lane;
    }

    pub(super) fn begin_windup(&mut self, deep: bool, reads_exits: bool, x: i32, y: i32) {
        use Boss::*;
        // A second, single-tile strike leaves at least one clear tile
        // between the two warnings. Both positions freeze together.
        let phase = self.fight.phase();
        let side = if self.cycle % 2 == 1 { 1 } else { -1 };
        let mut flank = if deep && phase >= 2 {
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
        // Only count an actual escape from the main mark. A revisited
        // lightning/meteor mark already behind the hero teaches nothing.
        let inside = reads_exits
            && self.timer >= 80
            && y >= self.floor - 1
            && (x - self.center).abs() <= self.radius;
        let lane = self.tactics.exit;
        let prediction = if self.tactics.repeated {
            Some(lane.signum() * lane.abs().clamp(self.radius + 2, self.radius + 3))
        } else {
            self.tactics
                .crossings
                .next(self.boss, lane)
                .map(|side| side * (self.radius + 2))
        };
        let watching = inside && prediction.is_none();
        let mut baited = false;
        if let Some(predicted) = prediction.filter(|_| inside) {
            // Replace at most one flank, fixed on the first warning frame.
            // Keep one clear tile and stay inside even Easy's pursuit range.
            let landing = self.center + predicted;
            if (landing - self.x).abs() <= 8 && (landing - x).abs() <= 8 {
                flank = predicted;
                baited = !self.tactics.repeated;
            }
        }
        self.tactics = Tactics {
            watching,
            exit: if watching { self.tactics.exit } else { 0 },
            crossings: if watching {
                std::mem::take(&mut self.tactics.crossings)
            } else {
                Default::default()
            },
            baited,
            span: self.timer,
            last_danger: i32::MAX,
            flank,
            ..Tactics::default()
        };
    }

    // An unguarded step into the one-tile seam of a learned cross-step can
    // be early. A jump over the mark or a fall down a shaft is not a step.
    pub(super) fn split_cross_step(&self, x: i32, y: i32) -> bool {
        self.tactics.baited
            && self.answer == 0
            && (y - self.floor).abs() <= 1
            && x - self.center == self.tactics.flank.signum() * (self.radius + 1)
    }

    pub(super) fn in_danger(&self, x: i32, y: i32) -> bool {
        y >= self.floor - 1
            && ((x - self.center).abs() <= self.radius || x == self.center + self.tactics.flank)
    }

    // Marker and hit test share the exact same fixed-point path, including
    // the diving Scribe and the Choir's instantaneous change of flank.
    pub(super) fn target(&self) -> (i32, i32, bool) {
        use Boss::*;
        let base = (16 * self.x + 8, 16 * self.y);
        if let Some(target) = self.ember_target() {
            return target;
        }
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
        // On a crescendo the weak point reels back, then dives across
        // the normal flight path. Markers, lock-on and strikes all use this pose.
        let (dx, h) = if self.effect == self.boss.crescendo().0 as i32 + 1 {
            (dx + (16 - t) * arc / 12, h + arc / 2)
        } else {
            (dx, h)
        };
        let open = self.state == 1
            && self.fight.health() > 1
            && !self.tactics.pierced
            && window.contains(&t);
        (base.0 + side * dx, base.1 - h, open)
    }

    pub(super) fn shell_broken(&self) -> bool {
        self.tactics.pierced || self.fight.health() <= 1
    }

    pub(super) fn spell_hit(
        &mut self,
        cell: &mut crate::leviathan_bridge::LeviathanCell,
        kind: i32,
        precise: bool,
    ) {
        let before = self.fight.health();
        let base = self.boss.profile().health / 12;
        let rate = match kind {
            2 => 145, // fast knife
            3 => 165, // ember
            4 => 105, // frost buys a longer counter window
            5 => 185, // storm
            6 => 140,
            _ => 120,
        };
        let force = base * rate / 100;
        let damage = if precise { force + force / 2 } else { force };
        self.strike_plate(cell, damage, matches!(kind, 1 | 4 | 6));
        self.tactics.arcane = kind >= 3;
        self.impact(before, precise, 10);
    }

    pub(super) fn impact(&mut self, before: u32, critical: bool, recovery: i32) {
        self.tactics.dealt = (before - self.fight.health()).min(4095) as i32;
        self.tactics.critical = critical && self.tactics.dealt > 0;
        self.tactics.flash = 24;
        self.tactics.rearm = recovery;
    }

    pub(super) fn publish_tactics(&self, p: &mut [i32; 28]) {
        let (x, y, open) = self.target();
        p[2] = x;
        p[3] = y;
        p[4] = self.fight.max_health() as i32;
        p[5] = i32::from(open && self.tactics.rearm == 0)
            | (i32::from(self.tactics.dodge) << 1)
            | (i32::from(self.tactics.rearm > 0) << 2)
            | (i32::from(self.tactics.pierced) << 3)
            | (i32::from(self.tactics.stagger) << 4)
            | (i32::from(self.tactics.critical) << 5)
            | (self.tactics.flash << 6)
            | (self.tactics.dealt << 11)
            | (i32::from(self.tactics.arcane) << 23)
            | (self.tactics.defense << 24)
            | (self.tactics.defense_ticks << 27);
        p[6] = self.tactics.span;
        p[7] = self.tactics.flank;
    }
}

impl VesperWorld {
    pub(super) fn clear_hunt_arc(&self, x: f64, y: f64, distance: f64) -> bool {
        // Linear gravity in flight. Reject obstructed arcs before spending
        // ammunition. Checking both paths prevents a shot through a wall.
        let loft = self.roots.kit.loft(distance);
        let steps = (4. * (x.abs().max(y.abs()) + 4. * loft)).ceil() as i32;
        for i in 1..=steps {
            let t = f64::from(i) / f64::from(steps);
            let col = (self.x + t * x).floor() as i32;
            let line = self.y + t * y;
            let arc_y = line - 4. * loft * t * (1. - t);
            if self.tile(col, line.floor() as i32) != TILE_AIR
                || (loft > 0. && self.tile(col, arc_y.floor() as i32) != TILE_AIR)
            {
                return false;
            }
        }
        true
    }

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
        if self.wild.hunt.is_none() {
            return self.field_attack(dx, dy, false);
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
        let (arc, recovery, heavy) = self.roots.kit.handling();
        let norm = distance * f64::from(dx * dx + dy * dy);
        // All arcs still face forward and trace to the target through air.
        if dot <= 0. || dot * dot < arc * norm || distance > f64::from(reach * reach) {
            return false;
        }
        if !self.clear_hunt_arc(x, y, distance) {
            return false;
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
            // A precise interrupt in the middle fifth of the windup.
            let critical = dot * dot >= 0.99 * norm
                && (2 * a.timer - a.tactics.span).abs() * 5 <= a.tactics.span;
            let tip = self.roots.kit.spear_tip(distance, dot / norm.sqrt());
            // This one warning only. A spell critical or a passive sword
            // cannot prepare the guard, and impact still requires input.
            a.tactics.wire_open = critical && self.roots.kit.wire_sword();
            // The Bell staff spends a fifth of an existing ward only on a
            // confirmed interrupt. Keep at least one beat of defense.
            let arcane = self.roots.kit.channeling() && self.wild.action.ward > 120;
            if arcane {
                self.wild.action.ward -= 120;
            }
            let before = a.fight.health();
            let mut damage = self.roots.kit.strike(a.boss.profile().health / cost);
            if critical {
                damage += damage / 2;
            }
            if arcane {
                damage += damage / 3;
            }
            a.tactics.arcane = arcane;
            a.strike_plate(&mut self.leviathan, damage, heavy || arcane || tip);
            a.impact(before, critical, recovery);
        }
        self.wild.serial = (self.wild.serial + 1) % 100000;
        true
    }

    pub(super) fn hollow_counter(&self) -> bool {
        // The Bell still demands successive counters or a placed light.
        self.world_plan().is_some()
            && self.wild.hunt.as_ref().is_some_and(|a| {
                a.boss == Boss::BellEater
                    && a.fight.phase() == 2
                    && !a.echo
                    && !self.nearby_resonator(a.x, a.y)
            })
    }

    pub(super) fn strike_open_core(&mut self) {
        if self.wild.hunt.as_ref().is_some_and(Hunt::ember_open) {
            self.strike_ember();
            return;
        }
        let hollow = self.hollow_counter();
        let a = self.wild.hunt.as_mut().unwrap();
        let before = a.fight.health();
        let (_, recovery, _) = self.roots.kit.handling();
        let mut force = self.roots.kit.strike((a.boss.profile().health + 2) / 3);
        if a.tactics.dodge {
            force += force / 2;
        }
        a.strike_part_core(&mut self.leviathan, force, hollow);
        a.echo = hollow;
        a.hit = a.follow_up || !self.roots.kit.paired();
        a.follow_up = true;
        a.tactics.arcane = false;
        a.impact(before, a.tactics.dodge, recovery);
        if a.fight.health() == 0 {
            a.state = 4;
        }
    }
}
