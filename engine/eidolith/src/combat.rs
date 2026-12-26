//! PHYSICAL COMBAT ENGINE — Authoritative deterministic combat simulation for EIDOLITH v0.4.0.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.
//! Zero heap allocations inside per-tick status, swing, and event dispatch loops.

use crate::kinetics_v2::{TerrainQuery2D, TileSurface2D};

/// Damage / elemental affinity shared across Combat, Projectiles, Bosses, and Terrain.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum Element {
    Physical = 0,
    Fire = 1,
    Ice = 2,
    Lightning = 3,
    Venom = 4,
    Void = 5,
    Arcane = 6,
}

impl Element {
    pub const COUNT: usize = 7;

    pub const fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Fire,
            2 => Self::Ice,
            3 => Self::Lightning,
            4 => Self::Venom,
            5 => Self::Void,
            6 => Self::Arcane,
            _ => Self::Physical,
        }
    }
}

/// Locomotion context orthogonal to combat readiness (no artificial attack lockouts).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum CombatLocomotion {
    Ground = 0,
    Jumping = 1,
    Falling = 2,
    Swimming = 3,
    Climbing = 4,
    Flight = 5,
    Grappling = 6,
    Mounted = 7,
}

/// Weapon archetypes driving swing geometry and physical reach.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum WeaponClass {
    Blade = 0,
    Greatsword = 1,
    Spear = 2,
    Dagger = 3,
    Hammer = 4,
    HookWhip = 5,
    Staff = 6,
    Bow = 7,
    Crossbow = 8,
}

/// Shape of a swept melee attack arc.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum SwingTrajectory {
    LinearThrust = 0,
    WideCleavingArc = 1,
    OverheadSmash = 2,
    HookSweep = 3,
    PairedFlurry = 4,
    ArcaneStaffPulse = 5,
}

/// Specification for one weapon attack (windup -> active -> recovery).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct MeleeAttackSpec {
    pub weapon: WeaponClass,
    pub trajectory: SwingTrajectory,
    pub element: Element,
    pub windup_ticks: u16,
    pub active_ticks: u16,
    pub recovery_ticks: u16,
    pub inner_reach: f32,
    pub outer_reach: f32,
    /// Full angle swept during active frames in radians.
    pub sweep_span_rad: f32,
    /// Half-width thickness of the blade/thrust corridor in radians.
    pub half_arc_rad: f32,
    pub base_damage: f32,
    pub poise_damage: f32,
    pub knockback: f32,
    pub crit_chance: f32,
    pub crit_mult: f32,
    pub is_heavy: bool,
    pub status_apply: Option<(StatusKind, u16, f32)>,
}

impl MeleeAttackSpec {
    pub fn preset(weapon: WeaponClass) -> Self {
        match weapon {
            WeaponClass::Blade => Self {
                weapon,
                trajectory: SwingTrajectory::WideCleavingArc,
                element: Element::Physical,
                windup_ticks: 5,
                active_ticks: 5,
                recovery_ticks: 8,
                inner_reach: 0.2,
                outer_reach: 2.6,
                sweep_span_rad: 1.9,
                half_arc_rad: 0.28,
                base_damage: 18.0,
                poise_damage: 14.0,
                knockback: 5.5,
                crit_chance: 0.12,
                crit_mult: 1.6,
                is_heavy: false,
                status_apply: None,
            },
            WeaponClass::Greatsword => Self {
                weapon,
                trajectory: SwingTrajectory::OverheadSmash,
                element: Element::Physical,
                windup_ticks: 11,
                active_ticks: 6,
                recovery_ticks: 14,
                inner_reach: 0.2,
                outer_reach: 3.6,
                sweep_span_rad: 2.2,
                half_arc_rad: 0.36,
                base_damage: 38.0,
                poise_damage: 34.0,
                knockback: 9.5,
                crit_chance: 0.15,
                crit_mult: 1.75,
                is_heavy: true,
                status_apply: None,
            },
            WeaponClass::Spear => Self {
                weapon,
                trajectory: SwingTrajectory::LinearThrust,
                element: Element::Physical,
                windup_ticks: 6,
                active_ticks: 4,
                recovery_ticks: 9,
                inner_reach: 0.4,
                outer_reach: 4.1,
                sweep_span_rad: 0.16,
                half_arc_rad: 0.24,
                base_damage: 20.0,
                poise_damage: 16.0,
                knockback: 6.0,
                crit_chance: 0.16,
                crit_mult: 1.8,
                is_heavy: false,
                status_apply: None,
            },
            WeaponClass::Dagger => Self {
                weapon,
                trajectory: SwingTrajectory::PairedFlurry,
                element: Element::Physical,
                windup_ticks: 3,
                active_ticks: 4,
                recovery_ticks: 5,
                inner_reach: 0.1,
                outer_reach: 1.85,
                sweep_span_rad: 1.4,
                half_arc_rad: 0.32,
                base_damage: 12.0,
                poise_damage: 7.0,
                knockback: 3.0,
                crit_chance: 0.25,
                crit_mult: 2.0,
                is_heavy: false,
                status_apply: Some((StatusKind::Bleed, 180, 3.0)),
            },
            WeaponClass::Hammer => Self {
                weapon,
                trajectory: SwingTrajectory::OverheadSmash,
                element: Element::Physical,
                windup_ticks: 12,
                active_ticks: 5,
                recovery_ticks: 15,
                inner_reach: 0.15,
                outer_reach: 3.1,
                sweep_span_rad: 1.6,
                half_arc_rad: 0.40,
                base_damage: 42.0,
                poise_damage: 48.0,
                knockback: 11.0,
                crit_chance: 0.10,
                crit_mult: 1.65,
                is_heavy: true,
                status_apply: Some((StatusKind::Sunder, 240, 20.0)),
            },
            WeaponClass::HookWhip => Self {
                weapon,
                trajectory: SwingTrajectory::HookSweep,
                element: Element::Physical,
                windup_ticks: 7,
                active_ticks: 6,
                recovery_ticks: 10,
                inner_reach: 0.8,
                outer_reach: 4.8,
                sweep_span_rad: 2.1,
                half_arc_rad: 0.22,
                base_damage: 16.0,
                poise_damage: 18.0,
                knockback: -4.5, // pulls target slightly inward
                crit_chance: 0.10,
                crit_mult: 1.5,
                is_heavy: false,
                status_apply: None,
            },
            WeaponClass::Staff | WeaponClass::Bow | WeaponClass::Crossbow => Self {
                weapon,
                trajectory: SwingTrajectory::ArcaneStaffPulse,
                element: Element::Arcane,
                windup_ticks: 6,
                active_ticks: 5,
                recovery_ticks: 10,
                inner_reach: 0.1,
                outer_reach: 2.8,
                sweep_span_rad: core::f32::consts::TAU,
                half_arc_rad: core::f32::consts::PI,
                base_damage: 14.0,
                poise_damage: 12.0,
                knockback: 4.0,
                crit_chance: 0.10,
                crit_mult: 1.5,
                is_heavy: false,
                status_apply: None,
            },
        }
    }
}

/// Phase of a combatant's active action timeline.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum CombatPhase {
    Idle = 0,
    Windup = 1,
    Active = 2,
    Recovery = 3,
    Staggered = 4,
}

/// Shield blocking, precision parrying, and counterattack state.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct GuardState {
    pub active: bool,
    pub aim_angle_rad: f32,
    pub half_arc_rad: f32,
    pub mitigation: f32,
    pub parry_window_ticks: u16,
    pub parry_cooldown_ticks: u16,
    pub counter_ready_ticks: u16,
    pub counter_damage_mult: f32,
}

impl Default for GuardState {
    fn default() -> Self {
        Self {
            active: false,
            aim_angle_rad: 0.0,
            half_arc_rad: 1.05, // ~120 degree frontal guard cone
            mitigation: 0.72,
            parry_window_ticks: 0,
            parry_cooldown_ticks: 0,
            counter_ready_ticks: 0,
            counter_damage_mult: 1.65,
        }
    }
}

impl GuardState {
    pub fn raise(&mut self, aim_angle_rad: f32, parry_ticks: u16) {
        self.active = true;
        self.aim_angle_rad = aim_angle_rad;
        if self.parry_cooldown_ticks == 0 && self.parry_window_ticks == 0 {
            self.parry_window_ticks = parry_ticks;
            self.parry_cooldown_ticks = parry_ticks.saturating_add(16);
        }
    }

    pub fn lower(&mut self) {
        self.active = false;
        self.parry_window_ticks = 0;
    }

    pub fn tick(&mut self) {
        self.parry_window_ticks = self.parry_window_ticks.saturating_sub(1);
        self.parry_cooldown_ticks = self.parry_cooldown_ticks.saturating_sub(1);
        self.counter_ready_ticks = self.counter_ready_ticks.saturating_sub(1);
    }

    pub fn covers_incoming(&self, incoming_from_angle_rad: f32) -> bool {
        if !self.active {
            return false;
        }
        angle_diff(self.aim_angle_rad, incoming_from_angle_rad).abs() <= self.half_arc_rad
    }
}

/// Poise and stagger resistance tracker.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct StaggerState {
    pub poise: f32,
    pub max_poise: f32,
    pub regen_delay_ticks: u16,
    pub regen_per_tick: f32,
    pub staggered_ticks: u16,
    pub default_stagger_ticks: u16,
}

impl Default for StaggerState {
    fn default() -> Self {
        Self {
            poise: 50.0,
            max_poise: 50.0,
            regen_delay_ticks: 0,
            regen_per_tick: 0.45,
            staggered_ticks: 0,
            default_stagger_ticks: 75,
        }
    }
}

impl StaggerState {
    pub fn apply_poise_damage(&mut self, amount: f32) -> bool {
        self.regen_delay_ticks = 90;
        self.poise = (self.poise - amount.max(0.0)).max(0.0);
        if self.poise <= 0.0 && self.staggered_ticks == 0 {
            self.staggered_ticks = self.default_stagger_ticks;
            true
        } else {
            false
        }
    }

    pub fn tick(&mut self) {
        if self.staggered_ticks > 0 {
            self.staggered_ticks -= 1;
            if self.staggered_ticks == 0 {
                self.poise = self.max_poise;
            }
            return;
        }
        if self.regen_delay_ticks > 0 {
            self.regen_delay_ticks -= 1;
        } else {
            self.poise = (self.poise + self.regen_per_tick).min(self.max_poise);
        }
    }
}

/// Armor and elemental resistance profile (`resist_pct` in `[-100, 90]`).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ArmorProfile {
    pub flat_armor: f32,
    pub resist_pct: [f32; Element::COUNT],
}

impl Default for ArmorProfile {
    fn default() -> Self {
        Self {
            flat_armor: 0.0,
            resist_pct: [0.0; Element::COUNT],
        }
    }
}

impl ArmorProfile {
    pub fn mitigate(&self, raw_damage: f32, element: Element, sunder_pct: f32) -> f32 {
        let armor_eff = (self.flat_armor * (1.0 - sunder_pct.clamp(0.0, 0.75))).max(0.0);
        let after_armor = if element == Element::Physical {
            (raw_damage - armor_eff).max(raw_damage * 0.15)
        } else {
            raw_damage
        };
        let res = self.resist_pct[element as usize].clamp(-100.0, 90.0) / 100.0;
        (after_armor * (1.0 - res)).max(0.0)
    }
}

/// Status ailments stored in fixed-size `[StatusSlot; 6]` arrays (zero heap allocation).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum StatusKind {
    Burn = 0,
    Chill = 1,
    Freeze = 2,
    Shock = 3,
    Bleed = 4,
    Venom = 5,
    Sunder = 6,
    Wet = 7,
    Oiled = 8,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct StatusSlot {
    pub kind: StatusKind,
    pub ticks_remaining: u16,
    pub magnitude: f32,
    pub stacks: u8,
    pub active: bool,
}

impl Default for StatusSlot {
    fn default() -> Self {
        Self {
            kind: StatusKind::Burn,
            ticks_remaining: 0,
            magnitude: 0.0,
            stacks: 0,
            active: false,
        }
    }
}

/// Elemental synergy triggered by combining status effects and incoming damage.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum StatusReactionKind {
    /// Wet + Lightning -> burst electrical conduction.
    Conduct = 0,
    /// Oiled + Fire -> explosive conflagration.
    Conflagrate = 1,
    /// Freeze + Heavy strike -> shatter burst + stagger.
    Shatter = 2,
    /// Burn + Wet/Ice -> thermal shock steam burst.
    ThermalShock = 3,
}

/// Authoritative combatant state container with fixed status slots.
#[derive(Debug, Clone, PartialEq)]
pub struct Combatant {
    pub id: u32,
    pub faction: u8,
    pub x: f32,
    pub y: f32,
    pub hurt_half_w: f32,
    pub hurt_half_h: f32,
    pub hp: f32,
    pub max_hp: f32,
    pub locomotion: CombatLocomotion,
    pub phase: CombatPhase,
    pub phase_ticks: u16,
    pub attack_aim_rad: f32,
    pub active_attack: Option<MeleeAttackSpec>,
    pub prev_sweep_angle: f32,
    pub curr_sweep_angle: f32,
    pub attack_instance_id: u32,
    hit_ring: [u32; 16],
    hit_ring_len: u8,
    pub guard: GuardState,
    pub stagger: StaggerState,
    pub armor: ArmorProfile,
    pub statuses: [StatusSlot; 6],
    pub alive: bool,
}

impl Combatant {
    pub fn new(id: u32, faction: u8, x: f32, y: f32, max_hp: f32) -> Self {
        Self {
            id,
            faction,
            x,
            y,
            hurt_half_w: 0.45,
            hurt_half_h: 0.75,
            hp: max_hp.max(1.0),
            max_hp: max_hp.max(1.0),
            locomotion: CombatLocomotion::Ground,
            phase: CombatPhase::Idle,
            phase_ticks: 0,
            attack_aim_rad: 0.0,
            active_attack: None,
            prev_sweep_angle: 0.0,
            curr_sweep_angle: 0.0,
            attack_instance_id: 0,
            hit_ring: [u32::MAX; 16],
            hit_ring_len: 0,
            guard: GuardState::default(),
            stagger: StaggerState::default(),
            armor: ArmorProfile::default(),
            statuses: [StatusSlot::default(); 6],
            alive: true,
        }
    }

    /// Initiate a melee attack regardless of ground/jump/fall/swim/fly/grapple/mount mode.
    pub fn start_attack(
        &mut self,
        spec: MeleeAttackSpec,
        aim_angle_rad: f32,
        events: &mut CombatEventBuffer,
        tick: u64,
    ) -> bool {
        if !self.alive || self.phase != CombatPhase::Idle || self.stagger.staggered_ticks > 0 {
            return false;
        }
        self.phase = CombatPhase::Windup;
        self.phase_ticks = spec.windup_ticks.max(1);
        self.attack_aim_rad = aim_angle_rad;
        self.active_attack = Some(spec);
        self.attack_instance_id = self.attack_instance_id.wrapping_add(1);
        self.hit_ring_len = 0;
        let half = spec.sweep_span_rad * 0.5;
        self.prev_sweep_angle = aim_angle_rad - half;
        self.curr_sweep_angle = aim_angle_rad - half;
        events.push(CombatEvent::AttackStarted {
            tick,
            attacker_id: self.id,
            weapon: spec.weapon,
            aim_rad: aim_angle_rad,
            locomotion: self.locomotion,
        });
        true
    }

    pub fn has_hit_in_swing(&self, target_id: u32) -> bool {
        self.hit_ring[..self.hit_ring_len as usize].contains(&target_id)
    }

    pub fn record_swing_hit(&mut self, target_id: u32) {
        if (self.hit_ring_len as usize) < self.hit_ring.len() {
            self.hit_ring[self.hit_ring_len as usize] = target_id;
            self.hit_ring_len += 1;
        }
    }

    pub fn has_status(&self, kind: StatusKind) -> bool {
        self.statuses.iter().any(|s| s.active && s.kind == kind)
    }

    pub fn status_magnitude(&self, kind: StatusKind) -> f32 {
        self.statuses
            .iter()
            .find(|s| s.active && s.kind == kind)
            .map(|s| s.magnitude)
            .unwrap_or(0.0)
    }

    pub fn clear_status(&mut self, kind: StatusKind) {
        for s in &mut self.statuses {
            if s.active && s.kind == kind {
                s.active = false;
                s.ticks_remaining = 0;
                s.stacks = 0;
            }
        }
    }

    pub fn apply_status(
        &mut self,
        kind: StatusKind,
        duration_ticks: u16,
        magnitude: f32,
        events: &mut CombatEventBuffer,
        tick: u64,
    ) {
        if !self.alive || duration_ticks == 0 {
            return;
        }
        // Upgrade existing slot if present.
        for s in &mut self.statuses {
            if s.active && s.kind == kind {
                s.ticks_remaining = s.ticks_remaining.max(duration_ticks);
                s.magnitude = s.magnitude.max(magnitude);
                s.stacks = s.stacks.saturating_add(1).min(5);
                events.push(CombatEvent::StatusApplied {
                    tick,
                    target_id: self.id,
                    status: kind,
                    stacks: s.stacks,
                });
                return;
            }
        }
        // Insert into free slot, or replace shortest remaining slot.
        let mut target_idx = 0usize;
        let mut shortest = u16::MAX;
        for (i, s) in self.statuses.iter().enumerate() {
            if !s.active {
                target_idx = i;
                break;
            }
            if s.ticks_remaining < shortest {
                shortest = s.ticks_remaining;
                target_idx = i;
            }
        }
        self.statuses[target_idx] = StatusSlot {
            kind,
            ticks_remaining: duration_ticks,
            magnitude,
            stacks: 1,
            active: true,
        };
        events.push(CombatEvent::StatusApplied {
            tick,
            target_id: self.id,
            status: kind,
            stacks: 1,
        });
    }

    /// Advance combat action timeline, guard windows, stagger, and DoT ticks by 1 fixed tick.
    pub fn tick(&mut self, events: &mut CombatEventBuffer, tick: u64) {
        if !self.alive {
            return;
        }
        self.guard.tick();
        self.stagger.tick();
        if self.stagger.staggered_ticks > 0 {
            self.phase = CombatPhase::Staggered;
            self.active_attack = None;
        } else if self.phase == CombatPhase::Staggered {
            self.phase = CombatPhase::Idle;
        }

        // Advance attack timeline
        if let Some(spec) = self.active_attack {
            match self.phase {
                CombatPhase::Windup => {
                    self.phase_ticks = self.phase_ticks.saturating_sub(1);
                    if self.phase_ticks == 0 {
                        self.phase = CombatPhase::Active;
                        self.phase_ticks = spec.active_ticks.max(1);
                    }
                }
                CombatPhase::Active => {
                    let total = spec.active_ticks.max(1) as f32;
                    let elapsed = (spec.active_ticks.saturating_sub(self.phase_ticks) + 1) as f32;
                    let half = spec.sweep_span_rad * 0.5;
                    self.prev_sweep_angle = self.curr_sweep_angle;
                    self.curr_sweep_angle =
                        self.attack_aim_rad - half + spec.sweep_span_rad * (elapsed / total).clamp(0.0, 1.0);
                    self.phase_ticks = self.phase_ticks.saturating_sub(1);
                    if self.phase_ticks == 0 {
                        self.phase = CombatPhase::Recovery;
                        self.phase_ticks = spec.recovery_ticks;
                    }
                }
                CombatPhase::Recovery => {
                    self.phase_ticks = self.phase_ticks.saturating_sub(1);
                    if self.phase_ticks == 0 {
                        self.phase = CombatPhase::Idle;
                        self.active_attack = None;
                    }
                }
                CombatPhase::Idle | CombatPhase::Staggered => {}
            }
        }

        // Process status durations and periodic DoT ticks every 30 ticks (~0.5 s at 60 Hz)
        for slot in &mut self.statuses {
            if !slot.active {
                continue;
            }
            if tick % 30 == 0
                && matches!(
                    slot.kind,
                    StatusKind::Burn | StatusKind::Bleed | StatusKind::Venom | StatusKind::Shock
                )
            {
                let dmg = slot.magnitude * f32::from(slot.stacks.max(1));
                self.hp = (self.hp - dmg).max(0.0);
                events.push(CombatEvent::DotTick {
                    tick,
                    target_id: self.id,
                    status: slot.kind,
                    damage: dmg,
                });
                if self.hp <= 0.0 {
                    self.alive = false;
                    events.push(CombatEvent::TargetDefeated {
                        tick,
                        attacker_id: 0,
                        target_id: self.id,
                    });
                }
            }
            slot.ticks_remaining = slot.ticks_remaining.saturating_sub(1);
            if slot.ticks_remaining == 0 {
                slot.active = false;
                slot.stacks = 0;
            }
        }
    }
}

/// Critical hit calculation inputs (100% deterministic).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct CriticalContext {
    pub seed: u64,
    pub tick: u64,
    pub weak_point: bool,
    pub backstab: bool,
    pub counter_attack: bool,
    pub airborne_or_mounted: bool,
}

/// Authoritative events consumed by HUD, audio, animation, and particle VFX.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum CombatEvent {
    AttackStarted {
        tick: u64,
        attacker_id: u32,
        weapon: WeaponClass,
        aim_rad: f32,
        locomotion: CombatLocomotion,
    },
    HitLanded {
        tick: u64,
        attacker_id: u32,
        target_id: u32,
        damage: f32,
        element: Element,
        knockback_x: f32,
        knockback_y: f32,
        critical: bool,
    },
    ShieldBlocked {
        tick: u64,
        attacker_id: u32,
        defender_id: u32,
        chip_damage: f32,
    },
    ParrySucceeded {
        tick: u64,
        attacker_id: u32,
        defender_id: u32,
    },
    CounterTriggered {
        tick: u64,
        attacker_id: u32,
        target_id: u32,
        bonus_mult: f32,
    },
    StaggerBroken {
        tick: u64,
        attacker_id: u32,
        target_id: u32,
    },
    StatusApplied {
        tick: u64,
        target_id: u32,
        status: StatusKind,
        stacks: u8,
    },
    StatusReaction {
        tick: u64,
        target_id: u32,
        reaction: StatusReactionKind,
        bonus_damage: f32,
    },
    DotTick {
        tick: u64,
        target_id: u32,
        status: StatusKind,
        damage: f32,
    },
    BlockedByTerrain {
        tick: u64,
        attacker_id: u32,
        target_id: u32,
    },
    TargetDefeated {
        tick: u64,
        attacker_id: u32,
        target_id: u32,
    },
}

/// Bounded combat event buffer (zero heap allocation after construction).
pub struct CombatEventBuffer {
    events: Vec<CombatEvent>,
    cap: usize,
    pub dropped: u64,
}

impl CombatEventBuffer {
    pub fn new(capacity: usize) -> Self {
        let cap = capacity.max(8);
        Self {
            events: Vec::with_capacity(cap),
            cap,
            dropped: 0,
        }
    }

    pub fn clear(&mut self) {
        self.events.clear();
        self.dropped = 0;
    }

    pub fn push(&mut self, ev: CombatEvent) {
        if self.events.len() < self.cap {
            self.events.push(ev);
        } else {
            self.dropped = self.dropped.saturating_add(1);
        }
    }

    pub fn as_slice(&self) -> &[CombatEvent] {
        &self.events
    }
}

/// Evaluate active melee weapon sweeps across `combatants`, checking angular sector,
/// reach band, terrain LoS occlusion, shield block/parry, counterattack, crits, poise,
/// armor mitigation, elemental synergies, and multi-enemy deduplication.
pub fn resolve_melee_sweeps<T: TerrainQuery2D>(
    combatants: &mut [Combatant],
    terrain: &T,
    seed: u64,
    tick: u64,
    events: &mut CombatEventBuffer,
) {
    let n = combatants.len();
    for i in 0..n {
        let (spec, atk_id, atk_faction, ax, ay, prev_a, curr_a, loco, counter_ready) = {
            let a = &combatants[i];
            if !a.alive || a.phase != CombatPhase::Active {
                continue;
            }
            let Some(spec) = a.active_attack else {
                continue;
            };
            (
                spec,
                a.id,
                a.faction,
                a.x,
                a.y,
                a.prev_sweep_angle,
                a.curr_sweep_angle,
                a.locomotion,
                a.guard.counter_ready_ticks > 0,
            )
        };

        let sweep_mid = prev_a + angle_diff(curr_a, prev_a) * 0.5;
        let sweep_half = (angle_diff(curr_a, prev_a).abs() * 0.5) + spec.half_arc_rad;

        for j in 0..n {
            if i == j {
                continue;
            }
            let (tid, tfaction, tx, ty, thw, thh, talive, already_hit) = {
                let b = &combatants[j];
                (
                    b.id,
                    b.faction,
                    b.x,
                    b.y,
                    b.hurt_half_w,
                    b.hurt_half_h,
                    b.alive,
                    combatants[i].has_hit_in_swing(b.id),
                )
            };
            if !talive || tfaction == atk_faction || already_hit {
                continue;
            }

            let dx = tx - ax;
            let dy = ty - ay;
            let dist = (dx * dx + dy * dy).sqrt();
            let target_rad = thw.max(thh);
            if dist > spec.outer_reach + target_rad || dist + target_rad < spec.inner_reach {
                continue;
            }
            let ang = dy.atan2(dx);
            let angular_slack = (target_rad / dist.max(0.25)).atan().min(0.8);
            if angle_diff(ang, sweep_mid).abs() > sweep_half + angular_slack {
                continue;
            }

            // Terrain line-of-sight prevents melee hits through solid walls.
            if !has_terrain_los(ax, ay, tx, ty, terrain) {
                events.push(CombatEvent::BlockedByTerrain {
                    tick,
                    attacker_id: atk_id,
                    target_id: tid,
                });
                continue;
            }

            combatants[i].record_swing_hit(tid);

            let incoming_from_angle = (-dy).atan2(-dx);
            let ctx = CriticalContext {
                seed,
                tick,
                weak_point: false,
                backstab: false,
                counter_attack: counter_ready,
                airborne_or_mounted: matches!(
                    loco,
                    CombatLocomotion::Jumping
                        | CombatLocomotion::Falling
                        | CombatLocomotion::Flight
                        | CombatLocomotion::Mounted
                ),
            };
            let result = apply_strike_to_combatant(
                atk_id,
                spec.base_damage,
                spec.poise_damage,
                spec.element,
                spec.is_heavy,
                spec.crit_chance,
                spec.crit_mult,
                spec.knockback,
                incoming_from_angle,
                spec.status_apply,
                ctx,
                &mut combatants[j],
                events,
                tick,
            );
            if result == StrikeOutcome::Parried {
                // Attacker loses poise & enters brief stagger; defender gets counter window.
                if combatants[i].stagger.apply_poise_damage(spec.poise_damage * 1.8) {
                    combatants[i].phase = CombatPhase::Staggered;
                    events.push(CombatEvent::StaggerBroken {
                        tick,
                        attacker_id: tid,
                        target_id: atk_id,
                    });
                }
            } else if counter_ready && result == StrikeOutcome::Hit {
                combatants[i].guard.counter_ready_ticks = 0;
            }
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum StrikeOutcome {
    Hit,
    Blocked,
    Parried,
}

/// Apply one physical/elemental strike to `defender`, resolving parry, shield block,
/// crits, armor, elemental synergies, poise stagger, and defeat events.
#[allow(clippy::too_many_arguments)]
pub fn apply_strike_to_combatant(
    attacker_id: u32,
    base_damage: f32,
    poise_damage: f32,
    element: Element,
    is_heavy: bool,
    crit_chance: f32,
    crit_mult: f32,
    knockback: f32,
    incoming_from_angle_rad: f32,
    status_apply: Option<(StatusKind, u16, f32)>,
    ctx: CriticalContext,
    defender: &mut Combatant,
    events: &mut CombatEventBuffer,
    tick: u64,
) -> StrikeOutcome {
    if !defender.alive {
        return StrikeOutcome::Hit;
    }

    // Precision parry check takes priority over regular block.
    if defender.guard.covers_incoming(incoming_from_angle_rad) {
        if defender.guard.parry_window_ticks > 0 {
            defender.guard.parry_window_ticks = 0;
            defender.guard.counter_ready_ticks = 90;
            events.push(CombatEvent::ParrySucceeded {
                tick,
                attacker_id,
                defender_id: defender.id,
            });
            return StrikeOutcome::Parried;
        }
        let chip = base_damage * (1.0 - defender.guard.mitigation.clamp(0.0, 1.0));
        defender.hp = (defender.hp - chip).max(0.0);
        events.push(CombatEvent::ShieldBlocked {
            tick,
            attacker_id,
            defender_id: defender.id,
            chip_damage: chip,
        });
        if defender.hp <= 0.0 {
            defender.alive = false;
            events.push(CombatEvent::TargetDefeated {
                tick,
                attacker_id,
                target_id: defender.id,
            });
        }
        return StrikeOutcome::Blocked;
    }

    let mut dmg = base_damage.max(0.0);
    if ctx.counter_attack {
        dmg *= 1.65;
        events.push(CombatEvent::CounterTriggered {
            tick,
            attacker_id,
            target_id: defender.id,
            bonus_mult: 1.65,
        });
    }
    if ctx.airborne_or_mounted {
        dmg *= 1.15;
    }
    if defender.stagger.staggered_ticks > 0 {
        dmg *= 1.35;
    }
    if ctx.weak_point {
        dmg *= 1.5;
    }
    if ctx.backstab {
        dmg *= 1.4;
    }

    // Deterministic crit roll
    let roll = det_unit_f32(ctx.seed ^ ctx.tick.wrapping_mul(0x9E37_79B9) ^ ((attacker_id as u64) << 32) ^ (defender.id as u64));
    let critical = ctx.weak_point || ctx.counter_attack || roll < crit_chance.clamp(0.0, 1.0);
    if critical {
        dmg *= crit_mult.max(1.0);
    }

    let sunder_pct = if defender.has_status(StatusKind::Sunder) {
        defender.status_magnitude(StatusKind::Sunder) / 100.0
    } else {
        0.0
    };
    let mut final_dmg = defender.armor.mitigate(dmg, element, sunder_pct);

    // Check 4 core elemental status synergies
    if element == Element::Lightning && defender.has_status(StatusKind::Wet) {
        let bonus = final_dmg * 0.55;
        final_dmg += bonus;
        defender.clear_status(StatusKind::Wet);
        events.push(CombatEvent::StatusReaction {
            tick,
            target_id: defender.id,
            reaction: StatusReactionKind::Conduct,
            bonus_damage: bonus,
        });
        defender.apply_status(StatusKind::Shock, 150, 4.0, events, tick);
    } else if element == Element::Fire && defender.has_status(StatusKind::Oiled) {
        let bonus = final_dmg * 0.75 + 14.0;
        final_dmg += bonus;
        defender.clear_status(StatusKind::Oiled);
        events.push(CombatEvent::StatusReaction {
            tick,
            target_id: defender.id,
            reaction: StatusReactionKind::Conflagrate,
            bonus_damage: bonus,
        });
        defender.apply_status(StatusKind::Burn, 240, 5.5, events, tick);
    } else if is_heavy && defender.has_status(StatusKind::Freeze) {
        let bonus = final_dmg * 0.90 + 18.0;
        final_dmg += bonus;
        defender.clear_status(StatusKind::Freeze);
        events.push(CombatEvent::StatusReaction {
            tick,
            target_id: defender.id,
            reaction: StatusReactionKind::Shatter,
            bonus_damage: bonus,
        });
        if defender.stagger.apply_poise_damage(poise_damage * 2.0) {
            defender.phase = CombatPhase::Staggered;
            events.push(CombatEvent::StaggerBroken {
                tick,
                attacker_id,
                target_id: defender.id,
            });
        }
    } else if (element == Element::Fire && defender.has_status(StatusKind::Wet))
        || (element == Element::Ice && defender.has_status(StatusKind::Burn))
    {
        let bonus = 12.0;
        final_dmg += bonus;
        defender.clear_status(StatusKind::Wet);
        defender.clear_status(StatusKind::Burn);
        events.push(CombatEvent::StatusReaction {
            tick,
            target_id: defender.id,
            reaction: StatusReactionKind::ThermalShock,
            bonus_damage: bonus,
        });
    }

    defender.hp = (defender.hp - final_dmg).max(0.0);
    let dir_x = -incoming_from_angle_rad.cos();
    let dir_y = -incoming_from_angle_rad.sin();
    events.push(CombatEvent::HitLanded {
        tick,
        attacker_id,
        target_id: defender.id,
        damage: final_dmg,
        element,
        knockback_x: dir_x * knockback,
        knockback_y: dir_y * knockback,
        critical,
    });

    if let Some((sk, dur, mag)) = status_apply {
        defender.apply_status(sk, dur, mag, events, tick);
    }
    if defender.stagger.apply_poise_damage(poise_damage) {
        defender.phase = CombatPhase::Staggered;
        events.push(CombatEvent::StaggerBroken {
            tick,
            attacker_id,
            target_id: defender.id,
        });
    }
    if defender.hp <= 0.0 {
        defender.alive = false;
        events.push(CombatEvent::TargetDefeated {
            tick,
            attacker_id,
            target_id: defender.id,
        });
    }
    StrikeOutcome::Hit
}

/// Deterministic DDA-like tile LoS ray preventing attacks/explosions from clipping solid walls.
pub fn has_terrain_los<T: TerrainQuery2D>(x0: f32, y0: f32, x1: f32, y1: f32, terrain: &T) -> bool {
    let dx = x1 - x0;
    let dy = y1 - y0;
    let dist = (dx * dx + dy * dy).sqrt();
    if dist < 0.05 {
        return true;
    }
    let steps = (dist / 0.25).ceil() as usize;
    let inv = 1.0 / steps as f32;
    for s in 1..steps {
        let t = s as f32 * inv;
        let tx = (x0 + dx * t).floor() as i32;
        let ty = (y0 + dy * t).floor() as i32;
        if terrain.surface(tx, ty) == TileSurface2D::Solid {
            return false;
        }
    }
    true
}

#[inline]
pub fn angle_diff(a: f32, b: f32) -> f32 {
    let mut d = (a - b) % core::f32::consts::TAU;
    if d > core::f32::consts::PI {
        d -= core::f32::consts::TAU;
    } else if d < -core::f32::consts::PI {
        d += core::f32::consts::TAU;
    }
    d
}

#[inline]
fn det_unit_f32(x: u64) -> f32 {
    let mut z = x.wrapping_add(0x9E37_79B9_7F4A_7C15);
    z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    z ^= z >> 31;
    ((z >> 40) as f32) / ((1u32 << 24) as f32)
}
