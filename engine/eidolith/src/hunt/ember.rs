// SPDX-License-Identifier: Apache-2.0
//! One physical follow-through after landing a reversal. Only the existing
//! recovery timer advances the wound. A new windup discards it with Tactics.
use super::*;

#[derive(Clone, Debug)]
pub(super) struct Ember {
    start: i32,
    kind: i32,
    struck: Option<i32>,
}

const CONFIRM: i32 = 12;

#[derive(Clone, Copy, PartialEq)]
#[repr(i32)]
enum Stage {
    Rest = 0,
    Gather = 1,
    Strike = 2,
    Hit = 3,
}

struct Cue {
    stage: Stage,
    left: i32,
    span: i32,
    x: i32,
    y: i32,
    kind: i32,
}

impl Cue {
    fn precise(&self) -> bool {
        self.stage == Stage::Strike && (2 * self.left - 1 - self.span).abs() * 3 <= self.span
    }
}

type Offset = (i32, i32);

fn between(a: Offset, b: Offset, t: i32, duration: i32) -> Offset {
    let mix = |x, y| x + (y - x) * t / duration;
    (mix(a.0, b.0), mix(a.1, b.1))
}

impl Hunt {
    // Wind-up and active ticks, then three control points in sixteenths
    // relative to the actual recovery core. Tight caverns get tighter paths.
    fn ember_motion(&self) -> (i32, i32, Offset, Offset, Offset) {
        use Boss::*;
        match self.boss {
            FenCrown => (16, 26, (6, 0), (1, -4), (-6, 3)),
            BellEater => (24, 18, (0, 5), (0, -6), (0, 1)),
            PearlWidow => (18, 24, (-11, -2), (0, -4), (11, 0)),
            StormKite => (14, 20, (10, -11), (5, -6), (-9, 3)),
            KilnHeart => (22, 28, (3, 3), (-2, -6), (-3, -2)),
            TideFather => (20, 22, (-12, 3), (3, -3), (12, 3)),
            HollowChoir => (18, 20, (6, -2), (6, -2), (-6, 1)),
            HoneySaint => (20, 24, (-10, 3), (1, -9), (10, 3)),
            StarWarden => (16, 18, (-8, -11), (-5, -7), (4, 2)),
            CinderOracle => (18, 16, (5, 4), (1, -3), (-5, -7)),
        }
    }

    pub(super) fn prime_ember(&mut self, kind: i32) {
        // Flight resolves immediately before the timer drops. Never extend
        // the boss recovery or advertise a partial opportunity on late hits.
        let start = self.timer - 1;
        let (lead, width, ..) = self.ember_motion();
        if self.fight.health() >= 3 && start >= lead + width + CONFIRM - 1 {
            self.tactics.ember = Some(Ember {
                start,
                kind,
                struck: None,
            });
        }
    }

    fn ember_cue(&self) -> Option<Cue> {
        let ember = self.tactics.ember.as_ref()?;
        if self.state != 3 || self.timer <= 0 {
            return None;
        }
        let (lead, width, start, bend, end) = self.ember_motion();
        let age = (ember.start - ember.struck.unwrap_or(self.timer)).max(0);
        let swing = age - lead;
        let half = width / 2;
        let (mut stage, mut left, mut span, mut pos) = if swing < 0 {
            (
                Stage::Gather,
                -swing,
                lead,
                between((0, 0), start, age, lead),
            )
        } else if swing < width {
            let pos = if swing < half {
                between(start, bend, swing, half)
            } else {
                between(bend, end, swing - half, half - 1)
            };
            (Stage::Strike, width - swing, width, pos)
        } else if swing < width + 8 {
            // A missed wound eases shut with no live target or HUD prompt.
            (
                Stage::Rest,
                0,
                0,
                between(end, (0, 0), swing - width + 1, 8),
            )
        } else {
            return None;
        };
        // Settle from the exact contact point without reopening the core.
        if let Some(time) = ember.struck {
            let since = time - self.timer;
            if since >= CONFIRM {
                return None;
            }
            (stage, left, span) = (Stage::Hit, CONFIRM - since, CONFIRM);
            pos = between(pos, (0, 0), since, CONFIRM - 1);
        }
        let side = if self.cycle % 2 == 1 { 1 } else { -1 };
        Some(Cue {
            stage,
            left,
            span,
            x: 16 * self.x + 8 + side * pos.0,
            y: 16 * self.y - 24 + pos.1,
            kind: ember.kind,
        })
    }

    pub(super) fn ember_target(&self) -> Option<(i32, i32, bool)> {
        self.ember_cue()
            .map(|cue| (cue.x, cue.y, cue.stage == Stage::Strike))
    }

    pub(super) fn ember_open(&self) -> bool {
        self.ember_cue()
            .is_some_and(|cue| cue.stage == Stage::Strike)
            && self.tactics.rearm == 0
    }

    pub(super) fn revision(&self, serial: i32) -> i32 {
        // Reject buffered gather taps even if the same hunt serial is live.
        let phase = if self.ember_open() { 9 } else { self.state };
        self.cycle
            .wrapping_mul(97)
            .wrapping_add(phase + 1000 * serial)
    }
}

impl VesperWorld {
    pub(super) fn ember_in_reach(&self, hunt: &Hunt) -> bool {
        let (mx, my, _) = hunt.target();
        let x = f64::from(mx) / 16. - self.x;
        let y = f64::from(my) / 16. - self.y;
        let distance = x * x + y * y;
        let reach = self.roots.kit.reach();
        distance > 0.
            && distance <= f64::from(reach * reach)
            && self.core_in_reach(hunt, reach)
            && self.clear_hunt_arc(x, y, distance)
    }

    pub(super) fn strike_ember(&mut self) {
        // Like any other core hit, the Bell can still damp an unlit counter.
        let hollow = self.hollow_counter();
        let a = self.wild.hunt.as_mut().unwrap();
        let critical = a.ember_cue().unwrap().precise();
        let before = a.fight.health();
        let (_, recovery, _) = self.roots.kit.handling();
        let mut force = self.roots.kit.strike(a.boss.profile().health / 28).max(1);
        // Reserve room for center timing even with a heavy weapon.
        force = force.min(a.fight.max_health() / 22);
        if critical {
            force += force / 2;
        }
        // Leave at least one HP even with the rig's 1.4x exposed core.
        // This is a bonus, never another killing blow or a second paired hit.
        force = force.min(a.fight.max_health() / 16).min((before - 1) / 2);
        a.strike_part_core(&mut self.leviathan, force, hollow);
        a.tactics.arcane = false;
        a.impact(before, critical, recovery);
        a.tactics.ember.as_mut().unwrap().struck = Some(a.timer);
    }

    pub(crate) fn ember_page(&self) -> [i32; 28] {
        let mut p = [0; 28];
        let Some(a) = self.wild.hunt.as_ref() else {
            return p;
        };
        let Some(cue) = a.ember_cue() else { return p };
        if cue.stage == Stage::Rest {
            return p;
        }
        p[..13].copy_from_slice(&[
            0x454d4231,
            a.boss as i32 + 1,
            a.revision(self.wild.serial),
            cue.stage as i32,
            cue.left,
            cue.span,
            cue.x,
            cue.y,
            cue.kind,
            a.cycle,
            if cue.stage == Stage::Hit {
                a.tactics.dealt
            } else {
                0
            },
            i32::from(self.ember_in_reach(a)),
            i32::from(cue.precise()),
        ]);
        p
    }
}
