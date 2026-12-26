// SPDX-License-Identifier: Apache-2.0
//! One reading per member of a woken field pair. The ecosystem owns the
//! wind-up clock, threat visibility and attack event. No save or LEV1 data.
use super::{EcologyState, LeviathanSession, WorldTerrainQuery};
use crate::combat::has_terrain_los;

const SAMPLE_TICKS: u16 = 8;
const EXTRA_TICKS: u16 = 12;
// Predict through the final 22 ring ticks and one tile of bolt flight
// (6 tiles/sec). Cap at less than a single jump's horizontal distance.
const LEAD_TICKS: f32 = 32.;
const MAX_LEAD: f32 = 2.25;
const TURN: f32 = 0.5;

#[derive(Clone, Copy, Default)]
pub(super) enum Windup {
    #[default]
    Idle,
    Watching {
        start: f32,
        previous: f32,
        steps: u16,
    },
    Ordinary,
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
    fn track(&mut self, x: f32, y: f32, walking: bool) -> bool {
        match *self {
            Self::Idle if walking => {
                *self = Self::Watching {
                    start: x,
                    previous: x,
                    steps: 0,
                };
            }
            Self::Watching {
                start,
                previous,
                steps,
            } if walking => {
                let dx = x - previous;
                if !(0.04..=0.12).contains(&dx.abs()) || dx * (previous - start) < 0. {
                    *self = Self::Ordinary;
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
            _ => *self = Self::Ordinary,
        }
        false
    }
}

impl LeviathanSession {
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
        for i in 0..self.ecosystem.entity_count().min(self.windups.len()) {
            let e = &mut self.ecosystem;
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
            let px = world.x as f32;
            if self.windups[i].doubled_back(px)
                || (!seen && matches!(self.windups[i], Windup::Committed { .. }))
            {
                self.interrupt_windup(i);
            } else if self.windups[i].track(px, world.y as f32, walking && seen) {
                // Hold the existing amber ring for 30 ticks instead of 18.
                // The last 22 ticks are committed, with no further steering.
                e.state_ticks[i] = e.state_ticks[i].saturating_add(EXTRA_TICKS);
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
                Windup::Ordinary => return Some(aim),
                Windup::Committed { x: tx, y: ty, .. } => {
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
