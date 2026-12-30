// SPDX-License-Identifier: Apache-2.0
//! One reading per member of a woken field pair. The ecosystem owns the
//! wind-up clock, threat visibility and attack event. No save or LEV1 data.
use super::{EcologyState, LeviathanSession, SpeciesRole, WeaponClass, WorldTerrainQuery};
use crate::combat::has_terrain_los;
use crate::projectiles::ProjectileHandle;
use crate::vesper_world::VesperWorld;

const SAMPLE_TICKS: u16 = 8;
const EXTRA_TICKS: u16 = 12;
// Predict through the final 22 ring ticks and one tile of bolt flight
// (6 tiles/sec). Cap at less than a single jump's horizontal distance.
const LEAD_TICKS: f32 = 32.;
const MAX_LEAD: f32 = 2.25;
const TURN: f32 = 0.5;

// Only one accepted swing can own the current recovery pose.
#[derive(Clone, Copy)]
pub(super) enum GroundStrike {
    None,
    Shorthaft(i8),
    Slipwake(i8),
    Skirl { side: i8, bow: u8 },
    Hushbell(u8),
    Rainpin(i8),
    Heelstrike,
    Snare(super::snare::Catch),
    Courser { side: i8, broken: bool },
    Bellvault(i8),
    Wingover(super::wingover::Wingover),
}

#[derive(Clone, Copy, Default)]
pub(super) enum Windup {
    #[default]
    Idle,
    Watching {
        shooter: u32,
        start: f32,
        previous: f32,
        steps: u16,
    },
    // Ivy's false scent changes where this one shot points. It is still
    // an ordinary wind-up for every counter, never a read of eight strides.
    Ordinary { shooter: u32, scent: Option<(f32, f32)> },
    Released { bolt: ProjectileHandle, shooter: u32 },
    Slipped { shooter: u32, bow: Option<u8> },
    Committed {
        x: f32,
        y: f32,
        sign: f32,
        furthest: f32,
    },
}

impl Windup {
    fn doubled_back(self, x: f32) -> bool {
        matches!(self, Self::Committed { sign, furthest, .. } if furthest - x * sign >= TURN)
    }

    // Measure displacement, not stick input. A wall, a dodge or a twitch
    // cannot convince a hunter it has seen eight steady strides.
    fn track(&mut self, x: f32, y: f32, walking: bool, shooter: u32) -> bool {
        match *self {
            Self::Idle if walking => {
                *self = Self::Watching {
                    shooter,
                    start: x,
                    previous: x,
                    steps: 0,
                };
            }
            Self::Watching {
                shooter,
                start,
                previous,
                steps,
            } if walking => {
                let dx = x - previous;
                if !(0.04..=0.12).contains(&dx.abs()) || dx * (previous - start) < 0. {
                    *self = Self::Ordinary { shooter, scent: None };
                } else if steps + 1 == SAMPLE_TICKS {
                    let stride = (x - start) / f32::from(SAMPLE_TICKS);
                    *self = Self::Committed {
                        x: x + (stride * LEAD_TICKS).clamp(-MAX_LEAD, MAX_LEAD),
                        y,
                        sign: dx.signum(),
                        furthest: x * dx.signum(),
                    };
                    return true;
                } else {
                    *self = Self::Watching {
                        shooter,
                        start,
                        previous: x,
                        steps: steps + 1,
                    };
                }
            }
            Self::Committed {
                sign,
                ref mut furthest,
                ..
            } => *furthest = furthest.max(x * sign),
            Self::Watching { shooter, .. } => *self = Self::Ordinary { shooter, scent: None },
            Self::Ordinary { .. } => {}
            _ => *self = Self::Ordinary { shooter, scent: None },
        }
        false
    }
}

impl LeviathanSession {
    // This hunter must have read eight real strides towards it. A brief
    // check-step still works, but reversing a half-tile spoils the read
    // by itself. Never disarm a committed projectile or the opposite flank.
    pub(super) fn can_check_lunge(
        &self,
        terrain: &WorldTerrainQuery<'_>,
        i: usize,
        dx: f32,
    ) -> bool {
        let w = terrain.0;
        matches!(self.windups.get(i), Some(Windup::Committed { sign, .. }) if dx * sign > 0.)
            && self.ecosystem.faction[i] == 1
            && self.ecosystem.role[i] == SpeciesRole::PackHunter
            && w.wild.action.guard == 0
            && w.swoop.remaining == 0
            && self.patrol_footing(terrain)
            && w.open_dry(w.wading_cell())
    }

    pub(super) fn interrupt_windup(&mut self, i: usize) {
        if let Some(read) = self.windups.get_mut(i) {
            *read = Windup::Idle;
        }
        // Same opening on an interruption, a spoiled shot and lost sight.
        self.ecosystem.state[i] = EcologyState::Recover;
        self.ecosystem.state_ticks[i] = 20;
        self.ecosystem.attack_cooldown[i] = 55;
    }

    pub(super) fn suspend_patrol(&mut self) {
        self.ground_strike = GroundStrike::None;
        self.hammer_run = 0;
        self.silkcut = super::silkcut::Edge::None;
        self.crosscut = super::crosscut::Pair::default();
        if self.patrol_origin.is_none() {
            return;
        }
        for i in 0..self.ecosystem.entity_count().min(self.windups.len()) {
            if self.ecosystem.state[i] == EcologyState::Telegraph {
                self.interrupt_windup(i);
            }
        }
        self.windups = Default::default();
    }

    pub(super) fn read_patrol(&mut self, terrain: &WorldTerrainQuery<'_>) {
        if self.patrol_origin.is_none() {
            return;
        }
        let world = terrain.0;
        let action = &world.wild.action;
        let walking = world.grounded_last_tick
            && !action.riding
            && action.anchor.is_none()
            && !action.dodge.evading();
        let mut cover = None;
        for i in 0..self.ecosystem.entity_count().min(self.windups.len()) {
            let e = &self.ecosystem;
            // A released shot may be crossed during recovery. The next
            // warning always begins with a fresh read, even on a miss.
            if matches!(self.windups[i], Windup::Released { .. } | Windup::Slipped { .. }) {
                if e.alive[i] && e.state[i] != EcologyState::Telegraph {
                    continue;
                }
                self.windups[i] = Windup::Idle;
            }
            if !e.alive[i]
                || !matches!(
                    e.state[i],
                    EcologyState::Telegraph | EcologyState::AttackCommit
                )
            {
                self.windups[i] = Windup::Idle;
                continue;
            }
            if e.state[i] == EcologyState::AttackCommit {
                continue;
            }
            // Only learn from consecutive sightings. A lip briefly hiding
            // the hero still allows the ordinary warning, with the usual
            // release sight check. Losing an already committed read spoils it.
            let seen = e.threats[i]
                .iter()
                .any(|t| t.active && t.target_id == 1 && t.age_ticks == 0);
            // Pollenveil costs the hunter one extra beat to aim. An
            // ordinary shot still fires, but it cannot also read strides.
            // Survey the occupied vine at most once per pair on first aim.
            if action.crouched
                && seen
                && matches!(self.windups[i], Windup::Idle)
                && e.faction[i] == 1
                && e.role[i] == SpeciesRole::PackHunter
                && *cover.get_or_insert_with(|| self.patrol_footing(terrain) && world.pollenveil())
            {
                // A live wax brew leaves a false scent on the ripe vine.
                // Take the crouched pose once, before the hero can jump
                // away. The same ring, shot, terrain and hit checks apply.
                let scent = match world.wild.remedy {
                    Some((98, end)) if end > world.clock_ticks => {
                        Some((world.x as f32, world.y as f32))
                    }
                    _ => None,
                };
                self.windups[i] = Windup::Ordinary { shooter: e.id[i], scent };
                self.ecosystem.state_ticks[i] = e.state_ticks[i].saturating_add(EXTRA_TICKS);
                continue;
            }
            let px = world.x as f32;
            if self.windups[i].doubled_back(px)
                || (!seen && matches!(self.windups[i], Windup::Committed { .. }))
            {
                self.interrupt_windup(i);
            } else if self.windups[i].track(px, world.y as f32, walking && seen, e.id[i]) {
                // Hold the existing amber ring for 30 ticks instead of 18.
                // The last 22 ticks are committed, with no further steering.
                self.ecosystem.state_ticks[i] = e.state_ticks[i].saturating_add(EXTRA_TICKS);
            }
        }
    }

    pub(super) fn bolt_heading(
        &mut self,
        id: u32,
        x: f32,
        y: f32,
        aim: f32,
        terrain: &WorldTerrainQuery<'_>,
    ) -> Option<f32> {
        let (px, py) = (terrain.0.x as f32, terrain.0.y as f32);
        if self.patrol_origin.is_none() {
            return has_terrain_los(x, y, px, py, terrain).then_some(aim);
        }
        let i = self
            .ecosystem
            .id
            .iter()
            .take(self.windups.len())
            .position(|&v| v == id)?;
        let read = std::mem::take(&mut self.windups[i]);
        let clear = (px - x).abs().max((py - y).abs()) <= self.ecosystem.vision_range[i]
            && has_terrain_los(x, y, px, py, terrain);
        if clear && !read.doubled_back(px) {
            match read {
                Windup::Ordinary { shooter, .. } if shooter != id => {}
                Windup::Ordinary { scent: None, .. } => return Some(aim),
                Windup::Ordinary { scent: Some((tx, ty)), .. }
                | Windup::Committed { x: tx, y: ty, .. } => {
                    // Never snap back to the hero or fire in the opposite
                    // direction from the visible release flash.
                    if (tx - x) * (px - x) > 0. && has_terrain_los(x, y, tx, ty, terrain) {
                        return Some((ty - y).atan2(tx - x));
                    }
                }
                _ => {}
            }
        }
        self.interrupt_windup(i);
        None
    }
}

impl VesperWorld {
    // Page 96 can reuse the idle shot coordinate outside a hunt. The
    // existing strike recovery is the clock, so pause and expiry agree.
    pub(crate) fn ground_strike_word(&self) -> i32 {
        let Some(s) = self.leviathan.get() else {
            return 0;
        };
        if matches!(s.ground_strike, GroundStrike::None)
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || self.road.down()
            || self.roots.hearth.hp <= 0
        {
            return 0;
        }
        let left = s.next_strike.saturating_sub(self.clock_ticks.max(0) as u64);
        match (s.ground_strike, self.roots.kit.field_weapon()) {
            (GroundStrike::Shorthaft(side), WeaponClass::Spear) => i32::from(side) * left.min(10) as i32,
            (GroundStrike::Slipwake(side), WeaponClass::Spear) if (1..=10).contains(&left) => {
                i32::from(side) * (800 + left as i32)
            }
            // A last arrow can empty the quiver during release. Bind the
            // glint to the bow itself and to the existing recovery clock.
            (GroundStrike::Skirl { side, bow }, _)
                if (1..=11).contains(&left) && self.roots.kit.carries_bow(bow) =>
            {
                i32::from(side) * (1600 + left as i32)
            }
            (GroundStrike::Rainpin(side), _)
                if (1..=18).contains(&left) && self.roots.kit.carries_windlass() =>
            {
                i32::from(side) * (1800 + left as i32)
            }
            (GroundStrike::Hushbell(mask), _)
                if (1..=14).contains(&left) && self.roots.kit.channeling() =>
            {
                1700 + i32::from(mask) * 20 + left as i32
            }
            (GroundStrike::Heelstrike, WeaponClass::Hammer) if (1..=20).contains(&left) => {
                700 + left as i32
            }
            (GroundStrike::Bellvault(side), WeaponClass::Hammer)
                if (1..=20).contains(&left) && self.bellvault_footing() =>
            {
                i32::from(side) * (1100 + left as i32)
            }
            (GroundStrike::Snare(catch), WeaponClass::HookWhip) if (1..=15).contains(&left) => {
                catch.word(s, self, left as i32)
            }
            (GroundStrike::Wingover(turn), WeaponClass::HookWhip) if (1..=15).contains(&left) => {
                turn.word(s, self, left as i32)
            }
            (GroundStrike::Courser { side, broken }, WeaponClass::Spear)
                if (1..=10).contains(&left) && self.courser_seated() =>
            {
                let base = if broken { 1000 } else { 1020 };
                i32::from(side) * (base + left as i32)
            }
            _ => 0,
        }
    }
}
