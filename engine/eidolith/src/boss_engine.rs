//! BOSS ENGINE EXPANSION — Reusable multi-stage, segmented, destructible boss engine.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.
//! Supports:
//! - Multi-stage phase transitions & enrage thresholds
//! - Connected ring-buffered `SegmentedChainRig` for underground serpents/wyrms
//! - Simultaneous targetable hitboxes (`CoreWeakPoint`, `ArmorPlate`, `AppendageWeapon`, `BodySegment`, `ShieldWing`)
//! - Destructible armor plates (exposing weak points) & severable appendages (disabling attacks + stagger)
//! - Flight maneuver rig, guardian stance rig, subterranean spline rig
//! - Multi-beat coordinated attack sequences with guaranteed readable telegraphs & openings
//! - Projectile formation emission, bounded minion summons, arena manipulation events
//! - `AdaptiveDirector` adjusting attack selection without unfair spam

use crate::combat::Element;
use crate::projectiles::{ProjectileFormation, ProjectileKind};

/// Archetype of a targetable boss region.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum BossPartKind {
    CoreWeakPoint = 0,
    ArmorPlate = 1,
    AppendageWeapon = 2,
    BodySegment = 3,
    ShieldWing = 4,
}

/// Independent hitbox/weak-point/armor component attached to a boss.
#[derive(Debug, Clone, PartialEq)]
pub struct BossPart {
    pub id: u32,
    pub kind: BossPartKind,
    pub offset_x: f32,
    pub offset_y: f32,
    pub world_x: f32,
    pub world_y: f32,
    pub half_w: f32,
    pub half_h: f32,
    pub hp: f32,
    pub max_hp: f32,
    pub armor_flat: f32,
    pub damage_mult: f32,
    pub parent_guard_part: Option<u32>,
    pub disables_attack_mask: u32,
    pub segment_index: Option<usize>,
    pub broken: bool,
}

/// Boss movement rig selection.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum BossRigKind {
    FlightManeuver = 0,
    GuardianStance = 1,
    SubterraneanSpline = 2,
}

/// Connected trajectory chain for segmented bosses (wyrms, leviathans, serpents).
#[derive(Debug, Clone)]
pub struct SegmentedChainRig {
    pub segment_count: usize,
    pub spacing: f32,
    pub seg_x: Vec<f32>,
    pub seg_y: Vec<f32>,
    trail_x: Vec<f32>,
    trail_y: Vec<f32>,
    trail_head: usize,
    trail_len: usize,
}

impl SegmentedChainRig {
    pub fn new(segment_count: usize, spacing: f32, head_x: f32, head_y: f32) -> Self {
        let count = segment_count.clamp(2, 32);
        let sp = spacing.max(0.5);
        let cap = (count * 32).max(128);
        let mut seg_x = Vec::with_capacity(count);
        let mut seg_y = Vec::with_capacity(count);
        for i in 0..count {
            seg_x.push(head_x - i as f32 * sp);
            seg_y.push(head_y);
        }
        Self {
            segment_count: count,
            spacing: sp,
            seg_x,
            seg_y,
            trail_x: vec![head_x; cap],
            trail_y: vec![head_y; cap],
            trail_head: 0,
            trail_len: 1,
        }
    }

    /// Update head position and solve every trailing segment along the exact connected arc path.
    pub fn update_head(&mut self, hx: f32, hy: f32) {
        self.seg_x[0] = hx;
        self.seg_y[0] = hy;
        let cap = self.trail_x.len();
        self.trail_head = (self.trail_head + 1) % cap;
        self.trail_x[self.trail_head] = hx;
        self.trail_y[self.trail_head] = hy;
        self.trail_len = (self.trail_len + 1).min(cap);

        // Enforce exact arc-length spacing per link so segments stay connected under sharp turns.
        for i in 1..self.segment_count {
            let px = self.seg_x[i - 1];
            let py = self.seg_y[i - 1];
            let dx = self.seg_x[i] - px;
            let dy = self.seg_y[i] - py;
            let dist = (dx * dx + dy * dy).sqrt().max(1e-5);
            self.seg_x[i] = px + (dx / dist) * self.spacing;
            self.seg_y[i] = py + (dy / dist) * self.spacing;
        }
    }
}

/// Phase transition rule.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct PhaseSpec {
    pub phase_index: u8,
    pub hp_ratio_threshold: f32,
    pub speed_mult: f32,
    pub cooldown_mult: f32,
    pub enraged: bool,
    pub attack_mask: u32,
}

/// One readable boss attack pattern specification.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct BossAttackSpec {
    pub id: u8,
    pub min_range: f32,
    pub max_range: f32,
    pub telegraph_ticks: u16,
    pub active_ticks: u16,
    pub recovery_opening_ticks: u16,
    pub element: Element,
    pub formation: ProjectileFormation,
    pub projectile_kind: ProjectileKind,
    pub summons_count: u8,
    pub arena_hazard_code: u8,
}

/// Adaptive attack selector preventing monotonous spam while keeping telegraphs fair.
#[derive(Debug, Clone, Default)]
pub struct AdaptiveDirector {
    pub melee_pressure: f32,
    pub ranged_pressure: f32,
    pub parry_pressure: f32,
    pub last_attacks: [u8; 3],
    pub history_pos: usize,
}

impl AdaptiveDirector {
    pub fn observe_player(&mut self, dist_to_boss: f32, player_parried: bool) {
        if dist_to_boss <= 6.0 {
            self.melee_pressure = (self.melee_pressure * 0.92 + 1.0).min(10.0);
            self.ranged_pressure *= 0.96;
        } else {
            self.ranged_pressure = (self.ranged_pressure * 0.92 + 1.0).min(10.0);
            self.melee_pressure *= 0.96;
        }
        if player_parried {
            self.parry_pressure = (self.parry_pressure + 1.5).min(10.0);
        } else {
            self.parry_pressure *= 0.98;
        }
    }

    pub fn select_attack(&mut self, dist: f32, available: &[BossAttackSpec], allowed_mask: u32, disabled_mask: u32) -> Option<usize> {
        let mut best: Option<(f32, usize)> = None;
        for (idx, atk) in available.iter().enumerate() {
            let bit = 1u32 << (atk.id & 31);
            if (allowed_mask & bit) == 0 || (disabled_mask & bit) != 0 {
                continue;
            }
            let mut score = 10.0;
            if dist >= atk.min_range && dist <= atk.max_range {
                score += 6.0;
            }
            if atk.max_range <= 8.0 {
                score += self.melee_pressure * 0.5;
            } else {
                score += self.ranged_pressure * 0.5;
            }
            if self.last_attacks.contains(&atk.id) {
                score -= 7.5;
            }
            if best.is_none() || score > best.unwrap().0 {
                best = Some((score, idx));
            }
        }
        if let Some((_, idx)) = best {
            let chosen = available[idx].id;
            self.last_attacks[self.history_pos % 3] = chosen;
            self.history_pos = self.history_pos.wrapping_add(1);
            Some(idx)
        } else {
            None
        }
    }
}

/// Authoritative events emitted by `BossActor2D`.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum BossEvent {
    PhaseChanged {
        boss_id: u32,
        phase: u8,
        enraged: bool,
    },
    PartBroken {
        boss_id: u32,
        part_id: u32,
        kind: BossPartKind,
        disabled_attack_mask: u32,
    },
    TelegraphStarted {
        boss_id: u32,
        attack_id: u8,
        telegraph_ticks: u16,
    },
    ProjectilePattern {
        boss_id: u32,
        origin_x: f32,
        origin_y: f32,
        kind: ProjectileKind,
        element: Element,
        formation: ProjectileFormation,
    },
    SummonMinions {
        boss_id: u32,
        count: u8,
        origin_x: f32,
        origin_y: f32,
    },
    ArenaManipulation {
        boss_id: u32,
        hazard_code: u8,
        x: f32,
        y: f32,
    },
    OpeningWindow {
        boss_id: u32,
        recovery_ticks: u16,
    },
    Defeated {
        boss_id: u32,
    },
}

/// Encounter attack phase.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BossActionState {
    Idle,
    Telegraph,
    Executing,
    RecoveryOpening,
    Staggered,
    Defeated,
}

/// Reusable native boss encounter controller.
pub struct BossActor2D {
    pub id: u32,
    pub rig: BossRigKind,
    pub x: f32,
    pub y: f32,
    pub vx: f32,
    pub vy: f32,
    pub hp: f32,
    pub max_hp: f32,
    pub current_phase: u8,
    pub enraged: bool,
    pub min_readable_telegraph_ticks: u16,
    pub guaranteed_recovery_opening_ticks: u16,
    pub phases: Vec<PhaseSpec>,
    pub attacks: Vec<BossAttackSpec>,
    pub parts: Vec<BossPart>,
    pub chain: Option<SegmentedChainRig>,
    pub director: AdaptiveDirector,
    pub action_state: BossActionState,
    pub active_attack_idx: Option<usize>,
    pub state_ticks: u16,
    pub disabled_attack_mask: u32,
    pub time_acc: f32,
    pub anchor_x: f32,
    pub anchor_y: f32,
    pub events: Vec<BossEvent>,
}

impl BossActor2D {
    pub fn new(
        id: u32,
        rig: BossRigKind,
        x: f32,
        y: f32,
        max_hp: f32,
        phases: Vec<PhaseSpec>,
        attacks: Vec<BossAttackSpec>,
    ) -> Self {
        let chain = if rig == BossRigKind::SubterraneanSpline {
            Some(SegmentedChainRig::new(10, 1.4, x, y))
        } else {
            None
        };
        Self {
            id,
            rig,
            x,
            y,
            vx: 0.0,
            vy: 0.0,
            hp: max_hp.max(1.0),
            max_hp: max_hp.max(1.0),
            current_phase: 0,
            enraged: false,
            min_readable_telegraph_ticks: 24,
            guaranteed_recovery_opening_ticks: 30,
            phases,
            attacks,
            parts: Vec::new(),
            chain,
            director: AdaptiveDirector::default(),
            action_state: BossActionState::Idle,
            active_attack_idx: None,
            state_ticks: 30,
            disabled_attack_mask: 0,
            time_acc: 0.0,
            anchor_x: x,
            anchor_y: y,
            events: Vec::with_capacity(32),
        }
    }

    pub fn add_part(&mut self, part: BossPart) {
        self.parts.push(part);
        self.sync_parts();
    }

    /// Damage a specific boss hitbox/part, honoring armor guards and appendage break rewards.
    pub fn damage_part(&mut self, part_id: u32, raw_damage: f32) -> f32 {
        if self.action_state == BossActionState::Defeated {
            return 0.0;
        }
        let Some(p_idx) = self.parts.iter().position(|p| p.id == part_id) else {
            return 0.0;
        };
        let guard_intact = self.parts[p_idx]
            .parent_guard_part
            .and_then(|gid| self.parts.iter().find(|g| g.id == gid))
            .map(|g| !g.broken)
            .unwrap_or(false);

        let guard_mult = if guard_intact { 0.35 } else { 1.0 };
        let part = &mut self.parts[p_idx];
        let eff = ((raw_damage - part.armor_flat).max(raw_damage * 0.15))
            * part.damage_mult
            * guard_mult;

        if !part.broken && part.kind != BossPartKind::CoreWeakPoint {
            part.hp = (part.hp - eff).max(0.0);
            if part.hp <= 0.0 {
                part.broken = true;
                self.disabled_attack_mask |= part.disables_attack_mask;
                self.events.push(BossEvent::PartBroken {
                    boss_id: self.id,
                    part_id: part.id,
                    kind: part.kind,
                    disabled_attack_mask: part.disables_attack_mask,
                });
                // Severing an appendage or plate grants a fair stagger opening.
                self.action_state = BossActionState::Staggered;
                self.state_ticks = self.guaranteed_recovery_opening_ticks.max(45);
                self.events.push(BossEvent::OpeningWindow {
                    boss_id: self.id,
                    recovery_ticks: self.state_ticks,
                });
            }
        }

        self.hp = (self.hp - eff).max(0.0);
        self.check_phase_transitions();
        if self.hp <= 0.0 {
            self.action_state = BossActionState::Defeated;
            self.events.push(BossEvent::Defeated { boss_id: self.id });
        }
        eff
    }

    fn check_phase_transitions(&mut self) {
        let ratio = self.hp / self.max_hp.max(1.0);
        for ph in &self.phases {
            if ph.phase_index > self.current_phase && ratio <= ph.hp_ratio_threshold {
                self.current_phase = ph.phase_index;
                if ph.enraged {
                    self.enraged = true;
                }
                self.events.push(BossEvent::PhaseChanged {
                    boss_id: self.id,
                    phase: ph.phase_index,
                    enraged: self.enraged,
                });
            }
        }
    }

    fn current_phase_spec(&self) -> PhaseSpec {
        self.phases
            .iter()
            .find(|p| p.phase_index == self.current_phase)
            .copied()
            .unwrap_or(PhaseSpec {
                phase_index: 0,
                hp_ratio_threshold: 1.0,
                speed_mult: 1.0,
                cooldown_mult: 1.0,
                enraged: false,
                attack_mask: u32::MAX,
            })
    }

    fn sync_parts(&mut self) {
        for part in &mut self.parts {
            if let Some(si) = part.segment_index {
                if let Some(ref chain) = self.chain {
                    if si < chain.seg_x.len() {
                        part.world_x = chain.seg_x[si] + part.offset_x;
                        part.world_y = chain.seg_y[si] + part.offset_y;
                        continue;
                    }
                }
            }
            part.world_x = self.x + part.offset_x;
            part.world_y = self.y + part.offset_y;
        }
    }

    /// Step boss rig maneuvering, connected segment chain, attack state machine, and director.
    pub fn step(&mut self, dt: f32, target_x: f32, target_y: f32, player_parried: bool) {
        let clamped_dt = dt.clamp(0.0, 0.05);
        self.events.clear();
        if self.action_state == BossActionState::Defeated {
            return;
        }

        let phase = self.current_phase_spec();
        self.time_acc += clamped_dt * phase.speed_mult;
        let dx = target_x - self.x;
        let dy = target_y - self.y;
        let dist = (dx * dx + dy * dy).sqrt();
        self.director.observe_player(dist, player_parried);

        // Update physical maneuver rig
        match self.rig {
            BossRigKind::FlightManeuver => {
                // Smooth figure-eight soaring around player with altitude clearance
                let want_x = target_x + (self.time_acc * 0.9).sin() * 10.0;
                let want_y = target_y - 6.5 + (self.time_acc * 1.8).sin() * 2.5;
                self.vx = (want_x - self.x) * 2.4 * phase.speed_mult;
                self.vy = (want_y - self.y) * 2.4 * phase.speed_mult;
                self.x += self.vx * clamped_dt;
                self.y += self.vy * clamped_dt;
            }
            BossRigKind::SubterraneanSpline => {
                // Sinusoidal breaching arc through terrain
                let want_x = target_x + (self.time_acc * 1.1).cos() * 12.0;
                let want_y = self.anchor_y + (self.time_acc * 1.6).sin() * 8.0;
                self.vx = (want_x - self.x) * 3.0 * phase.speed_mult;
                self.vy = (want_y - self.y) * 3.0 * phase.speed_mult;
                self.x += self.vx * clamped_dt;
                self.y += self.vy * clamped_dt;
                if let Some(ref mut chain) = self.chain {
                    chain.update_head(self.x, self.y);
                }
            }
            BossRigKind::GuardianStance => {
                // Measured advancing stride staying grounded around anchor
                if dist > 6.0 && self.action_state == BossActionState::Idle {
                    self.vx = dx.signum() * 3.2 * phase.speed_mult;
                    self.x += self.vx * clamped_dt;
                } else {
                    self.vx = 0.0;
                }
            }
        }
        self.sync_parts();

        // Advance attack sequence guaranteeing readable telegraphs and fair openings.
        match self.action_state {
            BossActionState::Idle => {
                self.state_ticks = self.state_ticks.saturating_sub(1);
                if self.state_ticks == 0 {
                    if let Some(idx) = self.director.select_attack(
                        dist,
                        &self.attacks,
                        phase.attack_mask,
                        self.disabled_attack_mask,
                    ) {
                        let atk = self.attacks[idx];
                        let windup = atk.telegraph_ticks.max(self.min_readable_telegraph_ticks);
                        self.active_attack_idx = Some(idx);
                        self.action_state = BossActionState::Telegraph;
                        self.state_ticks = windup;
                        self.events.push(BossEvent::TelegraphStarted {
                            boss_id: self.id,
                            attack_id: atk.id,
                            telegraph_ticks: windup,
                        });
                    } else {
                        self.state_ticks = 30;
                    }
                }
            }
            BossActionState::Telegraph => {
                self.state_ticks = self.state_ticks.saturating_sub(1);
                if self.state_ticks == 0 {
                    if let Some(idx) = self.active_attack_idx {
                        let atk = self.attacks[idx];
                        self.action_state = BossActionState::Executing;
                        self.state_ticks = atk.active_ticks.max(1);
                        self.events.push(BossEvent::ProjectilePattern {
                            boss_id: self.id,
                            origin_x: self.x,
                            origin_y: self.y,
                            kind: atk.projectile_kind,
                            element: atk.element,
                            formation: atk.formation,
                        });
                        if atk.summons_count > 0 {
                            self.events.push(BossEvent::SummonMinions {
                                boss_id: self.id,
                                count: atk.summons_count,
                                origin_x: self.x,
                                origin_y: self.y,
                            });
                        }
                        if atk.arena_hazard_code != 0 {
                            self.events.push(BossEvent::ArenaManipulation {
                                boss_id: self.id,
                                hazard_code: atk.arena_hazard_code,
                                x: target_x,
                                y: target_y,
                            });
                        }
                    } else {
                        self.action_state = BossActionState::Idle;
                    }
                }
            }
            BossActionState::Executing => {
                self.state_ticks = self.state_ticks.saturating_sub(1);
                if self.state_ticks == 0 {
                    let opening = self
                        .active_attack_idx
                        .map(|i| self.attacks[i].recovery_opening_ticks)
                        .unwrap_or(0)
                        .max(self.guaranteed_recovery_opening_ticks);
                    self.action_state = BossActionState::RecoveryOpening;
                    self.state_ticks = opening;
                    self.events.push(BossEvent::OpeningWindow {
                        boss_id: self.id,
                        recovery_ticks: opening,
                    });
                }
            }
            BossActionState::RecoveryOpening | BossActionState::Staggered => {
                self.state_ticks = self.state_ticks.saturating_sub(1);
                if self.state_ticks == 0 {
                    self.action_state = BossActionState::Idle;
                    self.state_ticks = (36.0 * phase.cooldown_mult).max(16.0) as u16;
                }
            }
            BossActionState::Defeated => {}
        }
    }
}
