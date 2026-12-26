//! INTELLIGENT HOSTILE ECOSYSTEMS — Tiered deterministic creature AI for EIDOLITH v0.4.0.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.
//! Features:
//! - Packed SoA `EcosystemWorld2D` supporting 1,000+ entities with zero hot-loop heap allocs
//! - Vision cones with terrain LoS occlusion & acoustic hearing impulses
//! - Fixed-size threat table & adaptive target selection
//! - Pack coordination, flanking offsets, ambush, hunting, territory, retreat, shelter
//! - Predator/prey ecology & dynamic terrain/structure obstruction adaptation
//! - 6 movement navigators: Ground, Flight, Aquatic, Burrow, Climb, LargeBoss
//! - Bounded time-sliced `PathRequestQueue` (default 256 node expansions/tick)
//! - 4 simulation tiers: Near (1/1), Mid (1/4), Far (1/16), Background (1 Hz ledger)

use crate::combat::has_terrain_los;
use crate::kinetics_v2::{TerrainQuery2D, TileSurface2D};

/// Locomotion-specific navigator archetype.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum LocomotionKind {
    Ground = 0,
    Flight = 1,
    Aquatic = 2,
    Burrow = 3,
    Climb = 4,
    LargeBoss = 5,
}

/// Ecological niche governing hunting, territoriality, and predator/prey interactions.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum SpeciesRole {
    Prey = 0,
    Territorial = 1,
    Predator = 2,
    PackHunter = 3,
    Ambusher = 4,
    Guardian = 5,
}

/// High-level autonomous behavior state.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum EcologyState {
    Idle = 0,
    Forage = 1,
    Patrol = 2,
    Investigate = 3,
    Stalk = 4,
    Ambush = 5,
    PackFlank = 6,
    Telegraph = 7,
    AttackCommit = 8,
    Recover = 9,
    Retreat = 10,
    Shelter = 11,
}

/// Activation tier driven by distance from player/observer.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum SimTier {
    Near = 0,
    Mid = 1,
    Far = 2,
    Background = 3,
}

/// Acoustic event perceivable through walls with distance attenuation.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct NoiseImpulse {
    pub x: f32,
    pub y: f32,
    pub loudness: f32,
    pub source_id: u32,
    pub faction: u8,
}

/// Fixed-size threat memory entry (zero heap allocation).
#[derive(Debug, Clone, Copy, PartialEq, Default)]
pub struct ThreatEntry {
    pub target_id: u32,
    pub score: f32,
    pub last_x: f32,
    pub last_y: f32,
    pub age_ticks: u16,
    pub active: bool,
}

/// Spawning descriptor for an autonomous creature.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct EcoEntityDesc {
    pub id: u32,
    pub species_id: u16,
    pub faction: u8,
    pub pack_id: u16,
    pub role: SpeciesRole,
    pub locomotion: LocomotionKind,
    pub x: f32,
    pub y: f32,
    pub hp: f32,
    pub max_hp: f32,
    pub move_speed: f32,
    pub vision_range: f32,
    pub vision_half_arc_cos: f32,
    pub hearing_range: f32,
    pub attack_range: f32,
    pub territory_radius: f32,
}

/// Per-region lightweight background simulation summary (ticked at 1 Hz).
#[derive(Debug, Clone, Copy, PartialEq, Default)]
pub struct RegionEcologyLedger {
    pub region_x: i32,
    pub region_y: i32,
    pub prey_biomass: f32,
    pub predator_biomass: f32,
    pub alerts: u32,
    pub migrations: u32,
}

impl RegionEcologyLedger {
    pub fn tick_1hz(&mut self) {
        // Simple Lotka-Volterra-inspired bounded background evolution.
        let prey_growth = (100.0 - self.prey_biomass).max(0.0) * 0.04;
        let predation = (self.prey_biomass * self.predator_biomass * 0.0005).min(self.prey_biomass * 0.25);
        self.prey_biomass = (self.prey_biomass + prey_growth - predation).clamp(5.0, 200.0);
        let pred_delta = predation * 0.45 - self.predator_biomass * 0.03;
        self.predator_biomass = (self.predator_biomass + pred_delta).clamp(1.0, 80.0);
        if self.prey_biomass < 12.0 && self.predator_biomass > 10.0 {
            self.predator_biomass -= 1.0;
            self.migrations = self.migrations.saturating_add(1);
        }
    }
}

/// Bounded flat-buffer path request queue enforcing a strict node-expansion budget per tick.
pub struct PathRequestQueue {
    requests: Vec<(usize, i32, i32, i32, i32)>,
    budget_per_tick: usize,
    pub last_expansions: usize,
    open: Vec<(i32, i32, i32, i32)>, // (f, g, x, y)
    closed: Vec<(i32, i32)>,
}

impl PathRequestQueue {
    pub fn new(cap: usize, budget_per_tick: usize) -> Self {
        Self {
            requests: Vec::with_capacity(cap.max(16)),
            budget_per_tick: budget_per_tick.max(16),
            last_expansions: 0,
            open: Vec::with_capacity(256),
            closed: Vec::with_capacity(256),
        }
    }

    pub fn enqueue(&mut self, slot: usize, sx: i32, sy: i32, gx: i32, gy: i32) {
        if self.requests.len() < self.requests.capacity() {
            self.requests.push((slot, sx, sy, gx, gy));
        }
    }

    /// Resolve queued path requests up to `budget_per_tick` total node expansions.
    /// Returns `(entity_slot, next_waypoint_x, next_waypoint_y)` pairs.
    pub fn process<T: TerrainQuery2D>(
        &mut self,
        terrain: &T,
        locomotions: &[LocomotionKind],
        out_waypoints: &mut Vec<(usize, f32, f32)>,
    ) {
        out_waypoints.clear();
        let mut remaining = self.budget_per_tick;
        let mut processed = 0usize;

        while processed < self.requests.len() && remaining > 0 {
            let (slot, sx, sy, gx, gy) = self.requests[processed];
            processed += 1;
            let loco = locomotions.get(slot).copied().unwrap_or(LocomotionKind::Ground);
            let max_local = remaining.min(64);
            let (wp, used) = self.find_next_step(sx, sy, gx, gy, loco, terrain, max_local);
            remaining = remaining.saturating_sub(used);
            if let Some((wx, wy)) = wp {
                out_waypoints.push((slot, wx as f32 + 0.5, wy as f32 + 0.5));
            }
        }
        if processed > 0 {
            self.requests.drain(0..processed);
        }
        self.last_expansions = self.budget_per_tick.saturating_sub(remaining);
    }

    #[allow(clippy::too_many_arguments)]
    fn find_next_step<T: TerrainQuery2D>(
        &mut self,
        sx: i32,
        sy: i32,
        gx: i32,
        gy: i32,
        loco: LocomotionKind,
        terrain: &T,
        limit: usize,
    ) -> (Option<(i32, i32)>, usize) {
        if sx == gx && sy == gy {
            return (Some((gx, gy)), 1);
        }
        self.open.clear();
        self.closed.clear();
        let h0 = (gx - sx).abs() + (gy - sy).abs();
        self.open.push((h0, 0, sx, sy));
        let mut best_step = (sx + (gx - sx).signum(), sy + (gy - sy).signum());
        let mut best_h = h0;
        let mut used = 0usize;

        while !self.open.is_empty() && used < limit {
            // Pop lowest f-cost
            let mut bi = 0usize;
            for i in 1..self.open.len() {
                if self.open[i].0 < self.open[bi].0 {
                    bi = i;
                }
            }
            let (_, g, cx, cy) = self.open.swap_remove(bi);
            used += 1;
            let ch = (gx - cx).abs() + (gy - cy).abs();
            if ch < best_h && (cx != sx || cy != sy) {
                best_h = ch;
                best_step = (cx, cy);
            }
            if cx == gx && cy == gy {
                return (Some((best_step.0, best_step.1)), used);
            }
            self.closed.push((cx, cy));

            for (dx, dy) in [(1, 0), (-1, 0), (0, -1), (0, 1)] {
                let nx = cx + dx;
                let ny = cy + dy;
                if self.closed.contains(&(nx, ny)) {
                    continue;
                }
                let passable = match loco {
                    LocomotionKind::Burrow => true,
                    LocomotionKind::Aquatic => terrain.fluid(nx, ny).is_some(),
                    LocomotionKind::Flight => terrain.surface(nx, ny) != TileSurface2D::Solid,
                    _ => terrain.surface(nx, ny) != TileSurface2D::Solid,
                };
                if !passable {
                    continue;
                }
                let ng = g + 1;
                let nf = ng + (gx - nx).abs() + (gy - ny).abs();
                if self.open.len() < 128 && !self.open.iter().any(|e| e.2 == nx && e.3 == ny) {
                    self.open.push((nf, ng, nx, ny));
                }
            }
        }
        (Some(best_step), used.max(1))
    }
}

/// Event emitted by the ecosystem when creatures telegraph attacks, alert packs, or migrate.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum EcosystemEvent {
    AttackTriggered {
        attacker_id: u32,
        target_id: u32,
        x: f32,
        y: f32,
        aim_rad: f32,
    },
    PackAlert {
        pack_id: u16,
        spotter_id: u32,
        target_id: u32,
        target_x: f32,
        target_y: f32,
    },
    PredatorKill {
        predator_id: u32,
        prey_id: u32,
    },
    ObstacleAdapted {
        entity_id: u32,
        locomotion: LocomotionKind,
    },
}

/// Packed SoA autonomous ecosystem simulation world.
pub struct EcosystemWorld2D {
    pub id: Vec<u32>,
    pub alive: Vec<bool>,
    pub species_id: Vec<u16>,
    pub faction: Vec<u8>,
    pub pack_id: Vec<u16>,
    pub role: Vec<SpeciesRole>,
    pub locomotion: Vec<LocomotionKind>,
    pub state: Vec<EcologyState>,
    pub tier: Vec<SimTier>,

    pub x: Vec<f32>,
    pub y: Vec<f32>,
    pub vx: Vec<f32>,
    pub vy: Vec<f32>,
    pub facing_x: Vec<f32>,
    pub facing_y: Vec<f32>,
    pub home_x: Vec<f32>,
    pub home_y: Vec<f32>,
    pub territory_radius: Vec<f32>,

    pub hp: Vec<f32>,
    pub max_hp: Vec<f32>,
    pub move_speed: Vec<f32>,
    pub vision_range: Vec<f32>,
    pub vision_half_arc_cos: Vec<f32>,
    pub hearing_range: Vec<f32>,
    pub attack_range: Vec<f32>,
    pub state_ticks: Vec<u16>,
    pub attack_cooldown: Vec<u16>,
    pub waypoint_x: Vec<f32>,
    pub waypoint_y: Vec<f32>,
    pub has_waypoint: Vec<bool>,
    pub threats: Vec<[ThreatEntry; 4]>,

    pub path_queue: PathRequestQueue,
    pub ledgers: Vec<RegionEcologyLedger>,
    pub events: Vec<EcosystemEvent>,
    waypoint_scratch: Vec<(usize, f32, f32)>,
    tick_counter: u64,
}

impl EcosystemWorld2D {
    pub const NEAR_DIST: f32 = 36.0;
    pub const MID_DIST: f32 = 96.0;
    pub const FAR_DIST: f32 = 224.0;

    pub fn new(capacity: usize, path_budget_per_tick: usize) -> Self {
        let cap = capacity.max(16);
        Self {
            id: Vec::with_capacity(cap),
            alive: Vec::with_capacity(cap),
            species_id: Vec::with_capacity(cap),
            faction: Vec::with_capacity(cap),
            pack_id: Vec::with_capacity(cap),
            role: Vec::with_capacity(cap),
            locomotion: Vec::with_capacity(cap),
            state: Vec::with_capacity(cap),
            tier: Vec::with_capacity(cap),
            x: Vec::with_capacity(cap),
            y: Vec::with_capacity(cap),
            vx: Vec::with_capacity(cap),
            vy: Vec::with_capacity(cap),
            facing_x: Vec::with_capacity(cap),
            facing_y: Vec::with_capacity(cap),
            home_x: Vec::with_capacity(cap),
            home_y: Vec::with_capacity(cap),
            territory_radius: Vec::with_capacity(cap),
            hp: Vec::with_capacity(cap),
            max_hp: Vec::with_capacity(cap),
            move_speed: Vec::with_capacity(cap),
            vision_range: Vec::with_capacity(cap),
            vision_half_arc_cos: Vec::with_capacity(cap),
            hearing_range: Vec::with_capacity(cap),
            attack_range: Vec::with_capacity(cap),
            state_ticks: Vec::with_capacity(cap),
            attack_cooldown: Vec::with_capacity(cap),
            waypoint_x: Vec::with_capacity(cap),
            waypoint_y: Vec::with_capacity(cap),
            has_waypoint: Vec::with_capacity(cap),
            threats: Vec::with_capacity(cap),
            path_queue: PathRequestQueue::new(cap.min(256), path_budget_per_tick),
            ledgers: Vec::new(),
            events: Vec::with_capacity(128),
            waypoint_scratch: Vec::with_capacity(64),
            tick_counter: 0,
        }
    }

    pub fn spawn(&mut self, desc: EcoEntityDesc) -> usize {
        let slot = self.id.len();
        self.id.push(desc.id);
        self.alive.push(true);
        self.species_id.push(desc.species_id);
        self.faction.push(desc.faction);
        self.pack_id.push(desc.pack_id);
        self.role.push(desc.role);
        self.locomotion.push(desc.locomotion);
        self.state.push(EcologyState::Patrol);
        self.tier.push(SimTier::Near);
        self.x.push(desc.x);
        self.y.push(desc.y);
        self.vx.push(0.0);
        self.vy.push(0.0);
        self.facing_x.push(1.0);
        self.facing_y.push(0.0);
        self.home_x.push(desc.x);
        self.home_y.push(desc.y);
        self.territory_radius.push(desc.territory_radius.max(4.0));
        self.hp.push(desc.hp.max(1.0));
        self.max_hp.push(desc.max_hp.max(1.0));
        self.move_speed.push(desc.move_speed.max(0.5));
        self.vision_range.push(desc.vision_range.max(2.0));
        self.vision_half_arc_cos.push(desc.vision_half_arc_cos.clamp(-1.0, 0.99));
        self.hearing_range.push(desc.hearing_range.max(2.0));
        self.attack_range.push(desc.attack_range.max(0.8));
        self.state_ticks.push(0);
        self.attack_cooldown.push(0);
        self.waypoint_x.push(desc.x);
        self.waypoint_y.push(desc.y);
        self.has_waypoint.push(false);
        self.threats.push([ThreatEntry::default(); 4]);
        slot
    }

    pub fn entity_count(&self) -> usize {
        self.id.len()
    }

    pub fn tier_counts(&self) -> [usize; 4] {
        let mut counts = [0usize; 4];
        for i in 0..self.id.len() {
            if self.alive[i] {
                counts[self.tier[i] as usize] += 1;
            }
        }
        counts
    }

    /// Record damage threat directly onto an entity (boosts target selection immediately).
    pub fn record_damage_threat(
        &mut self,
        victim_slot: usize,
        attacker_id: u32,
        attacker_x: f32,
        attacker_y: f32,
        amount: f32,
    ) {
        if victim_slot >= self.id.len() || !self.alive[victim_slot] {
            return;
        }
        Self::upsert_threat(&mut self.threats[victim_slot], attacker_id, attacker_x, attacker_y, amount.max(1.0));
    }

    fn upsert_threat(table: &mut [ThreatEntry; 4], target_id: u32, x: f32, y: f32, delta_score: f32) {
        for e in table.iter_mut() {
            if e.active && e.target_id == target_id {
                e.score = (e.score + delta_score).min(500.0);
                e.last_x = x;
                e.last_y = y;
                e.age_ticks = 0;
                return;
            }
        }
        let mut slot = 0usize;
        let mut worst = f32::MAX;
        for (i, e) in table.iter().enumerate() {
            if !e.active {
                slot = i;
                break;
            }
            if e.score < worst {
                worst = e.score;
                slot = i;
            }
        }
        table[slot] = ThreatEntry {
            target_id,
            score: delta_score,
            last_x: x,
            last_y: y,
            age_ticks: 0,
            active: true,
        };
    }

    fn top_threat(table: &[ThreatEntry; 4]) -> Option<ThreatEntry> {
        let mut best: Option<ThreatEntry> = None;
        for &e in table {
            if e.active && (best.is_none() || e.score > best.unwrap().score) {
                best = Some(e);
            }
        }
        best
    }

    /// Advance tiered AI simulation, hearing, vision cones, pack alerts, predator/prey,
    /// time-sliced pathfinding, and background 1 Hz regional ecology ledgers.
    #[allow(clippy::too_many_arguments)]
    pub fn step<T: TerrainQuery2D>(
        &mut self,
        dt: f32,
        observer_x: f32,
        observer_y: f32,
        player_id: u32,
        player_faction: u8,
        noises: &[NoiseImpulse],
        terrain: &T,
    ) {
        let clamped_dt = dt.clamp(0.0, 0.05);
        self.events.clear();
        self.tick_counter = self.tick_counter.wrapping_add(1);
        let tick = self.tick_counter;

        // 1 Hz background ecology update for far unloaded regions.
        if tick % 60 == 0 {
            for ledger in &mut self.ledgers {
                ledger.tick_1hz();
            }
        }

        // Propagate acoustic impulses (hearable through walls within attenuated range).
        let n = self.id.len();
        for noise in noises {
            for i in 0..n {
                if !self.alive[i] || self.faction[i] == noise.faction {
                    continue;
                }
                let dx = noise.x - self.x[i];
                let dy = noise.y - self.y[i];
                let reach = (self.hearing_range[i] * noise.loudness).max(0.0);
                if dx * dx + dy * dy <= reach * reach {
                    Self::upsert_threat(&mut self.threats[i], noise.source_id, noise.x, noise.y, 12.0 * noise.loudness);
                    if self.state[i] == EcologyState::Patrol || self.state[i] == EcologyState::Idle {
                        self.state[i] = EcologyState::Investigate;
                    }
                }
            }
        }

        // Classify activation tiers & step only staggered entities for Mid/Far.
        for i in 0..n {
            if !self.alive[i] {
                continue;
            }
            let odx = self.x[i] - observer_x;
            let ody = self.y[i] - observer_y;
            let dist = (odx * odx + ody * ody).sqrt();
            let tier = if dist <= Self::NEAR_DIST {
                SimTier::Near
            } else if dist <= Self::MID_DIST {
                SimTier::Mid
            } else if dist <= Self::FAR_DIST {
                SimTier::Far
            } else {
                SimTier::Background
            };
            self.tier[i] = tier;

            let should_think = match tier {
                SimTier::Near => true,
                SimTier::Mid => (i as u64 & 3) == (tick & 3),
                SimTier::Far => (i as u64 & 15) == (tick & 15),
                SimTier::Background => false,
            };
            if !should_think {
                continue;
            }

            let step_dt = match tier {
                SimTier::Near => clamped_dt,
                SimTier::Mid => clamped_dt * 4.0,
                SimTier::Far => clamped_dt * 16.0,
                SimTier::Background => 0.0,
            };

            self.attack_cooldown[i] = self.attack_cooldown[i].saturating_sub(1);

            // Decay threat table memories
            for entry in &mut self.threats[i] {
                if !entry.active {
                    continue;
                }
                entry.age_ticks = entry.age_ticks.saturating_add(1);
                entry.score *= 0.992;
                if entry.age_ticks > 360 || entry.score < 0.5 {
                    entry.active = false;
                }
            }

            // Vision cone sensing against observer/player (LoS occluded by solid walls).
            if self.faction[i] != player_faction && dist <= self.vision_range[i] {
                let to_x = -odx / dist.max(1e-4);
                let to_y = -ody / dist.max(1e-4);
                let dot = to_x * self.facing_x[i] + to_y * self.facing_y[i];
                if dot >= self.vision_half_arc_cos[i]
                    && has_terrain_los(self.x[i], self.y[i], observer_x, observer_y, terrain)
                {
                    let was_idle = matches!(
                        self.state[i],
                        EcologyState::Idle | EcologyState::Patrol | EcologyState::Forage
                    );
                    Self::upsert_threat(&mut self.threats[i], player_id, observer_x, observer_y, 20.0);
                    // Alert nearby packmates when spotting a new threat.
                    if was_idle && self.pack_id[i] != 0 {
                        let pid = self.pack_id[i];
                        self.events.push(EcosystemEvent::PackAlert {
                            pack_id: pid,
                            spotter_id: self.id[i],
                            target_id: player_id,
                            target_x: observer_x,
                            target_y: observer_y,
                        });
                        for p in 0..n {
                            if p != i && self.alive[p] && self.pack_id[p] == pid {
                                let pdx = self.x[p] - self.x[i];
                                let pdy = self.y[p] - self.y[i];
                                if pdx * pdx + pdy * pdy <= 24.0 * 24.0 {
                                    Self::upsert_threat(
                                        &mut self.threats[p],
                                        player_id,
                                        observer_x,
                                        observer_y,
                                        16.0,
                                    );
                                }
                            }
                        }
                    }
                }
            }

            // Predator/prey local interaction (checked at Near/Mid tiers)
            if matches!(tier, SimTier::Near | SimTier::Mid)
                && matches!(self.role[i], SpeciesRole::Predator | SpeciesRole::PackHunter)
                && Self::top_threat(&self.threats[i]).is_none()
            {
                for j in 0..n {
                    if i == j || !self.alive[j] || self.role[j] != SpeciesRole::Prey {
                        continue;
                    }
                    let dx = self.x[j] - self.x[i];
                    let dy = self.y[j] - self.y[i];
                    if dx * dx + dy * dy <= self.vision_range[i] * self.vision_range[i] {
                        Self::upsert_threat(&mut self.threats[i], self.id[j], self.x[j], self.y[j], 10.0);
                        // Prey flees predator
                        Self::upsert_threat(&mut self.threats[j], self.id[i], self.x[i], self.y[i], 14.0);
                        break;
                    }
                }
            }

            // Behavior state selection
            let hp_ratio = self.hp[i] / self.max_hp[i].max(1.0);
            let threat = Self::top_threat(&self.threats[i]);

            if threat.is_some()
                && (self.role[i] == SpeciesRole::Prey
                    || (hp_ratio < 0.25 && self.role[i] != SpeciesRole::Guardian))
            {
                self.state[i] = EcologyState::Retreat;
            } else if let Some(th) = threat {
                let tdx = th.last_x - self.x[i];
                let tdy = th.last_y - self.y[i];
                let tdist = (tdx * tdx + tdy * tdy).sqrt();
                match self.state[i] {
                    EcologyState::Telegraph => {
                        self.state_ticks[i] = self.state_ticks[i].saturating_sub(1);
                        if self.state_ticks[i] == 0 {
                            self.state[i] = EcologyState::AttackCommit;
                            self.state_ticks[i] = 8;
                            self.events.push(EcosystemEvent::AttackTriggered {
                                attacker_id: self.id[i],
                                target_id: th.target_id,
                                x: self.x[i],
                                y: self.y[i],
                                aim_rad: tdy.atan2(tdx),
                            });
                        }
                    }
                    EcologyState::AttackCommit => {
                        self.state_ticks[i] = self.state_ticks[i].saturating_sub(1);
                        if self.state_ticks[i] == 0 {
                            self.state[i] = EcologyState::Recover;
                            self.state_ticks[i] = 20;
                            self.attack_cooldown[i] = 55;
                        }
                    }
                    EcologyState::Recover => {
                        self.state_ticks[i] = self.state_ticks[i].saturating_sub(1);
                        if self.state_ticks[i] == 0 {
                            self.state[i] = EcologyState::Stalk;
                        }
                    }
                    _ => {
                        if tdist <= self.attack_range[i] && self.attack_cooldown[i] == 0 {
                            self.state[i] = EcologyState::Telegraph;
                            self.state_ticks[i] = 18;
                        } else if self.role[i] == SpeciesRole::PackHunter && self.pack_id[i] != 0 {
                            self.state[i] = EcologyState::PackFlank;
                        } else if self.role[i] == SpeciesRole::Ambusher && tdist > self.attack_range[i] * 2.0 {
                            self.state[i] = EcologyState::Ambush;
                        } else {
                            self.state[i] = EcologyState::Stalk;
                        }
                    }
                }
            } else {
                // Territory patrol around home anchor
                let hdx = self.x[i] - self.home_x[i];
                let hdy = self.y[i] - self.home_y[i];
                if hdx * hdx + hdy * hdy > self.territory_radius[i] * self.territory_radius[i] {
                    self.state[i] = EcologyState::Patrol;
                } else {
                    self.state[i] = EcologyState::Forage;
                }
            }

            // Compute desired target point & locomotion steering
            let (goal_x, goal_y) = match self.state[i] {
                EcologyState::Retreat => {
                    if let Some(th) = threat {
                        let rx = self.x[i] - th.last_x;
                        let ry = self.y[i] - th.last_y;
                        let len = (rx * rx + ry * ry).sqrt().max(1e-3);
                        (self.x[i] + (rx / len) * 12.0, self.y[i] + (ry / len) * 12.0)
                    } else {
                        (self.home_x[i], self.home_y[i])
                    }
                }
                EcologyState::PackFlank => {
                    if let Some(th) = threat {
                        // Deterministic left/right flank offset based on entity index parity
                        let side = if (i & 1) == 0 { 1.0 } else { -1.0 };
                        let fx = th.last_x - self.x[i];
                        let fy = th.last_y - self.y[i];
                        let len = (fx * fx + fy * fy).sqrt().max(1e-3);
                        let px = -fy / len;
                        let py = fx / len;
                        (th.last_x + px * side * 3.5, th.last_y + py * side * 3.5)
                    } else {
                        (self.home_x[i], self.home_y[i])
                    }
                }
                EcologyState::Stalk | EcologyState::Investigate | EcologyState::Ambush => {
                    if let Some(th) = threat {
                        (th.last_x, th.last_y)
                    } else {
                        (self.home_x[i], self.home_y[i])
                    }
                }
                EcologyState::Telegraph | EcologyState::AttackCommit | EcologyState::Recover => {
                    (self.x[i], self.y[i])
                }
                _ => {
                    let phase = ((tick / 90) as usize + i) as f32 * 0.7;
                    (
                        self.home_x[i] + phase.cos() * (self.territory_radius[i] * 0.45),
                        self.home_y[i],
                    )
                }
            };

            let (tx, ty) = if self.has_waypoint[i] {
                let wx = self.waypoint_x[i];
                let wy = self.waypoint_y[i];
                if (wx - self.x[i]).powi(2) + (wy - self.y[i]).powi(2) < 0.7 {
                    self.has_waypoint[i] = false;
                    (goal_x, goal_y)
                } else {
                    (wx, wy)
                }
            } else {
                (goal_x, goal_y)
            };

            let dgx = tx - self.x[i];
            let dgy = ty - self.y[i];
            let gdist = (dgx * dgx + dgy * dgy).sqrt();
            if gdist > 0.2 {
                let ux = dgx / gdist;
                let uy = dgy / gdist;
                self.facing_x[i] = ux;
                self.facing_y[i] = uy;
                let spd = self.move_speed[i];
                let (mut nvx, mut nvy) = match self.locomotion[i] {
                    LocomotionKind::Ground | LocomotionKind::LargeBoss => (ux * spd, 0.0),
                    LocomotionKind::Flight | LocomotionKind::Burrow | LocomotionKind::Climb => {
                        (ux * spd, uy * spd)
                    }
                    LocomotionKind::Aquatic => (ux * spd * 0.9, uy * spd * 0.75),
                };

                // Detect solid terrain obstruction (player-built walls) & enqueue path request.
                let nx_tile = (self.x[i] + ux * 0.85).floor() as i32;
                let ny_tile = (self.y[i] + uy * 0.4).floor() as i32;
                let blocked = terrain.surface(nx_tile, ny_tile) == TileSurface2D::Solid;
                if blocked && self.locomotion[i] != LocomotionKind::Burrow {
                    match self.locomotion[i] {
                        LocomotionKind::Climb => {
                            nvx = 0.0;
                            nvy = -spd * 0.85;
                        }
                        LocomotionKind::Flight => {
                            nvx = ux * spd * 0.4;
                            nvy = -spd;
                        }
                        _ => {
                            self.path_queue.enqueue(
                                i,
                                self.x[i].floor() as i32,
                                self.y[i].floor() as i32,
                                goal_x.floor() as i32,
                                goal_y.floor() as i32,
                            );
                            nvx = 0.0;
                            self.events.push(EcosystemEvent::ObstacleAdapted {
                                entity_id: self.id[i],
                                locomotion: self.locomotion[i],
                            });
                        }
                    }
                }
                if self.locomotion[i] == LocomotionKind::Aquatic {
                    let fx = (self.x[i] + nvx * step_dt).floor() as i32;
                    let fy = (self.y[i] + nvy * step_dt).floor() as i32;
                    if terrain.fluid(fx, fy).is_none() {
                        nvx = 0.0;
                        nvy = 0.0;
                    }
                }
                self.vx[i] = nvx;
                self.vy[i] = nvy;
                self.x[i] += nvx * step_dt;
                self.y[i] += nvy * step_dt;
            } else {
                self.vx[i] = 0.0;
                self.vy[i] = 0.0;
            }
        }

        // Process bounded time-sliced pathfinding requests.
        self.path_queue
            .process(terrain, &self.locomotion, &mut self.waypoint_scratch);
        for &(slot, wx, wy) in &self.waypoint_scratch {
            if slot < self.id.len() && self.alive[slot] {
                self.waypoint_x[slot] = wx;
                self.waypoint_y[slot] = wy;
                self.has_waypoint[slot] = true;
            }
        }
    }
}
