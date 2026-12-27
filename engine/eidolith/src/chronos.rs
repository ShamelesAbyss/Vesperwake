//! CHRONOS — Multi-resolution deterministic simulation extending HYPERION
//! for EIDOLITH v0.6.0 AION.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.
//!
//! Extends `hyperion::{ChunkCoord, EntityId, FidelityTier, HyperionExecutor}` with:
//! - Per-region authoritative `sim_clock`, `last_completed_tick`, stable `owner_epoch`,
//!   isolated RNG stream, and bounded deferred-event queue.
//! - Multiple simultaneous `InterestPoint` observers, explicit priority overrides,
//!   critical-interaction pins, and spatial + temporal hysteresis (zero boundary thrashing).
//! - Explicit aggregation fold/unfold contract:
//!   - Named identities (`NamedIdentityVault`) and irreversible events survive aggregation intact.
//!   - Anonymous population counts and biomass conserve to the exact integer.
//! - Bounded incremental catch-up after long dormancy (never replays huge backlogs in one frame).
//! - Deterministic `1/2/4/8` worker shard stepping via `HyperionExecutor`.
//! - Versioned `CHR1` binary checkpoint codec with CRC-32, bounds validation, and transactional restore.

#![forbid(unsafe_code)]

use crate::hyperion::{ChunkCoord, EntityId, FidelityTier, HyperionExecutor, HYPERION_CHUNK_SIDE};
use crate::nexus::{crc32_ieee, fnv1a_mix, DeterministicRng};
use std::collections::{BTreeMap, BTreeSet, VecDeque};
use std::fmt;

pub const CHRONOS_MAGIC: &[u8; 4] = b"CHR1";
pub const CHRONOS_CODEC_VERSION: u16 = 1;
pub const CHRONOS_MAX_BYTES: usize = 32 * 1024 * 1024;
pub const CHRONOS_MAX_REGIONS: usize = 16_384;
pub const CHRONOS_MAX_DEFERRED_PER_REGION: usize = 128;

/// Errors returned by CHRONOS scheduling, event handling, and `CHR1` codecs.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ChronosError {
    RegionCapExceeded,
    DuplicateEntity,
    DeferredQueueFull,
    InvalidConfig,
    InvalidCodec,
    UnsupportedVersion,
    Truncated,
    Oversized,
    ChecksumMismatch,
    WorkerFailure,
}

impl fmt::Display for ChronosError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{:?}", self)
    }
}

impl std::error::Error for ChronosError {}

/// Multi-observer interest descriptor driving region fidelity tiers.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct InterestPoint {
    pub observer_id: u64,
    pub x: i32,
    pub y: i32,
    pub full_radius_chunks: i32,
    pub reduced_radius_chunks: i32,
    pub aggregate_radius_chunks: i32,
}

/// Irreversible event categories preserved across aggregation and cold restore.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum IrreversibleEventKind {
    Death = 0,
    Milestone = 1,
    Breach = 2,
    Extinction = 3,
}

impl IrreversibleEventKind {
    fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::Death),
            1 => Some(Self::Milestone),
            2 => Some(Self::Breach),
            3 => Some(Self::Extinction),
            _ => None,
        }
    }
}

/// Record of an irreversible world event guaranteed never to fire twice.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct IrreversibleEvent {
    pub event_id: u64,
    pub tick: u64,
    pub region: ChunkCoord,
    pub subject_id: EntityId,
    pub kind: IrreversibleEventKind,
}

/// Scheduled deferred event queued inside a specific region.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ChronosDeferredEvent {
    pub due_tick: u64,
    pub seq: u64,
    pub entity_id: EntityId,
    pub kind: u16,
    pub payload_i64: i64,
}

/// Preserved entity record (named identities survive `RegionalAggregate` intact).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ChronosEntity {
    pub id: EntityId,
    pub is_named: bool,
    pub species_id: u16,
    pub lineage_id: u64,
    pub energy: i64,
    pub irreversible_flags: u32,
    pub payload_tag: u64,
    pub local_x: i16,
    pub local_y: i16,
}

/// Configuration governing hysteresis, catch-up bounds, and region limits.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ChronosConfig {
    pub world_seed: u64,
    pub exit_margin_chunks: i32,
    pub min_dwell_ticks: u32,
    pub max_catchup_ticks_per_frame: u32,
    pub max_deferred_events_per_region: usize,
    pub max_regions: usize,
    pub allow_aggregation: bool,
    pub max_irreversible_log: usize,
}

impl ChronosConfig {
    pub fn standard(world_seed: u64) -> Self {
        Self {
            world_seed,
            exit_margin_chunks: 1,
            min_dwell_ticks: 8,
            max_catchup_ticks_per_frame: 8,
            max_deferred_events_per_region: 64,
            max_regions: 1024,
            allow_aggregation: true,
            max_irreversible_log: 2048,
        }
    }

    pub fn validate(&self) -> Result<(), ChronosError> {
        if self.exit_margin_chunks < 0
            || self.max_catchup_ticks_per_frame == 0
            || self.max_deferred_events_per_region == 0
            || self.max_deferred_events_per_region > CHRONOS_MAX_DEFERRED_PER_REGION
            || self.max_regions == 0
            || self.max_regions > CHRONOS_MAX_REGIONS
            || self.max_irreversible_log == 0
        {
            return Err(ChronosError::InvalidConfig);
        }
        Ok(())
    }
}

/// Per-region state carrying its own clock, ownership epoch, RNG stream, and vault.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ChronosRegion {
    pub coord: ChunkCoord,
    pub tier: FidelityTier,
    pub sim_clock: u64,
    pub last_completed_tick: u64,
    pub owner_epoch: u64,
    pub isolated_rng_state: u64,
    pub tier_dwell_ticks: u32,
    pub priority_override: Option<FidelityTier>,
    pub critical_interaction_ticks: u32,
    pub resource_stock: i64,
    /// Full/Reduced active entities (named + anonymous) when not aggregated.
    pub entities: Vec<ChronosEntity>,
    /// Named identities vaulted intact while region is in `RegionalAggregate`.
    pub named_vault: Vec<ChronosEntity>,
    /// Conserved aggregate summary for anonymous population during `RegionalAggregate`.
    pub anonymous_population: u32,
    pub aggregate_biomass: i64,
    pub deferred_events: VecDeque<ChronosDeferredEvent>,
    pub tier_transitions: u32,
    pub catchup_backlog_ticks: u64,
    pub events_executed: u64,
}

impl ChronosRegion {
    fn new(world_seed: u64, coord: ChunkCoord, start_tick: u64) -> Self {
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fnv1a_mix(&mut h, &world_seed.to_le_bytes());
        fnv1a_mix(&mut h, &coord.x.to_le_bytes());
        fnv1a_mix(&mut h, &coord.y.to_le_bytes());
        Self {
            coord,
            tier: FidelityTier::Dormant,
            sim_clock: start_tick,
            last_completed_tick: start_tick,
            owner_epoch: 1,
            isolated_rng_state: h,
            tier_dwell_ticks: 0,
            priority_override: None,
            critical_interaction_ticks: 0,
            resource_stock: 0,
            entities: Vec::new(),
            named_vault: Vec::new(),
            anonymous_population: 0,
            aggregate_biomass: 0,
            deferred_events: VecDeque::new(),
            tier_transitions: 0,
            catchup_backlog_ticks: 0,
            events_executed: 0,
        }
    }

    pub fn total_population(&self) -> u64 {
        (self.entities.len() + self.named_vault.len()) as u64 + u64::from(self.anonymous_population)
    }

    pub fn total_biomass(&self) -> i64 {
        let active: i64 = self.entities.iter().map(|e| e.energy).sum();
        let vaulted: i64 = self.named_vault.iter().map(|e| e.energy).sum();
        active + vaulted + self.aggregate_biomass
    }

    fn fold_to_aggregate(&mut self) {
        if !self.entities.is_empty() {
            let drained: Vec<ChronosEntity> = self.entities.drain(..).collect();
            for e in drained {
                if e.is_named {
                    self.named_vault.push(e);
                } else {
                    self.anonymous_population = self.anonymous_population.saturating_add(1);
                    self.aggregate_biomass = self.aggregate_biomass.saturating_add(e.energy);
                }
            }
            self.named_vault.sort_unstable_by_key(|e| e.id);
        }
    }

    fn unfold_from_aggregate(&mut self) {
        if !self.named_vault.is_empty() {
            self.entities.append(&mut self.named_vault);
        }
        if self.anonymous_population > 0 {
            let count = self.anonymous_population;
            let per_base = self.aggregate_biomass / i64::from(count);
            let mut rem = self.aggregate_biomass - per_base * i64::from(count);
            let mut rng = DeterministicRng::new(self.isolated_rng_state ^ self.sim_clock);
            for i in 0..count {
                let extra = if rem > 0 {
                    rem -= 1;
                    1
                } else if rem < 0 {
                    rem += 1;
                    -1
                } else {
                    0
                };
                let id_mix = 0x8000_0000_0000_0000_u64
                    | (rng.next_u64() & 0x7fff_ffff_0000_0000_u64)
                    | u64::from(i);
                self.entities.push(ChronosEntity {
                    id: EntityId(id_mix),
                    is_named: false,
                    species_id: 1,
                    lineage_id: 0,
                    energy: per_base + extra,
                    irreversible_flags: 0,
                    payload_tag: 0,
                    local_x: (i as i16) % HYPERION_CHUNK_SIDE as i16,
                    local_y: ((i as i16) / HYPERION_CHUNK_SIDE as i16) % HYPERION_CHUNK_SIDE as i16,
                });
            }
            self.isolated_rng_state = rng.state();
            self.anonymous_population = 0;
            self.aggregate_biomass = 0;
        }
        self.entities.sort_unstable_by_key(|e| e.id);
    }

    /// Execute one deterministic internal region step (returns emitted irreversible events).
    fn advance_one_tick(&mut self, next_tick: u64, exact_full_mode: bool) -> Vec<(u64, u16, EntityId, i64)> {
        let mut fired_events = Vec::new();
        self.sim_clock = next_tick;
        self.last_completed_tick = next_tick;

        // Deterministic isolated RNG step per region tick.
        let mut rng = DeterministicRng::new(self.isolated_rng_state);
        let regen_bonus = if exact_full_mode {
            1i64
        } else {
            // Explicit macro approximation: slight stochastic jitter on resource stock.
            1i64 + (rng.next_bounded(2) as i64)
        };
        if self.resource_stock < 1_000_000 {
            self.resource_stock = self.resource_stock.saturating_add(regen_bonus);
        }
        self.isolated_rng_state = rng.state();

        // Execute due deferred events deterministically ordered by (due_tick, seq, entity_id).
        if !self.deferred_events.is_empty() {
            let mut due = Vec::new();
            let mut keep = VecDeque::with_capacity(self.deferred_events.len());
            while let Some(ev) = self.deferred_events.pop_front() {
                if ev.due_tick <= next_tick {
                    due.push(ev);
                } else {
                    keep.push_back(ev);
                }
            }
            due.sort_unstable_by_key(|e| (e.due_tick, e.seq, e.entity_id));
            self.deferred_events = keep;
            for ev in due {
                self.events_executed = self.events_executed.saturating_add(1);
                if ev.kind == 1 {
                    // Energy transfer conserving stock <-> entity.
                    if let Some(ent) = self
                        .entities
                        .iter_mut()
                        .chain(self.named_vault.iter_mut())
                        .find(|e| e.id == ev.entity_id)
                    {
                        ent.energy = ent.energy.saturating_add(ev.payload_i64);
                    } else if self.anonymous_population > 0 {
                        self.aggregate_biomass = self.aggregate_biomass.saturating_add(ev.payload_i64);
                    }
                }
                fired_events.push((next_tick, ev.kind, ev.entity_id, ev.payload_i64));
            }
        }
        fired_events
    }
}

/// Summary returned after one CHRONOS world tick.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct ChronosTickSummary {
    pub world_tick: u64,
    pub full_regions: u32,
    pub reduced_regions: u32,
    pub aggregate_regions: u32,
    pub dormant_regions: u32,
    pub total_transitions: u32,
    pub catchup_steps_run: u64,
    pub remaining_backlog_ticks: u64,
    pub events_fired: u64,
    pub named_identities_intact: u64,
    pub total_population: u64,
    pub total_biomass: i64,
}

/// Deterministic multi-resolution simulation coordinator.
pub struct ChronosWorld {
    config: ChronosConfig,
    world_tick: u64,
    next_event_seq: u64,
    regions: BTreeMap<ChunkCoord, ChronosRegion>,
    observers: Vec<InterestPoint>,
    irreversible_log: Vec<IrreversibleEvent>,
    irreversible_seen: BTreeSet<u64>,
    all_named_ids: BTreeSet<EntityId>,
}

impl ChronosWorld {
    pub fn new(config: ChronosConfig) -> Result<Self, ChronosError> {
        config.validate()?;
        Ok(Self {
            config,
            world_tick: 0,
            next_event_seq: 1,
            regions: BTreeMap::new(),
            observers: Vec::new(),
            irreversible_log: Vec::new(),
            irreversible_seen: BTreeSet::new(),
            all_named_ids: BTreeSet::new(),
        })
    }

    pub fn config(&self) -> ChronosConfig {
        self.config
    }

    pub fn world_tick(&self) -> u64 {
        self.world_tick
    }

    pub fn region_count(&self) -> usize {
        self.regions.len()
    }

    pub fn region(&self, coord: ChunkCoord) -> Option<&ChronosRegion> {
        self.regions.get(&coord)
    }

    pub fn irreversible_log(&self) -> &[IrreversibleEvent] {
        &self.irreversible_log
    }

    pub fn named_identity_count(&self) -> usize {
        self.all_named_ids.len()
    }

    pub fn tracked_bytes(&self) -> usize {
        let reg_bytes: usize = self
            .regions
            .values()
            .map(|r| {
                std::mem::size_of::<ChronosRegion>()
                    + r.entities.capacity() * std::mem::size_of::<ChronosEntity>()
                    + r.named_vault.capacity() * std::mem::size_of::<ChronosEntity>()
                    + r.deferred_events.capacity() * std::mem::size_of::<ChronosDeferredEvent>()
            })
            .sum();
        reg_bytes
            + self.observers.capacity() * std::mem::size_of::<InterestPoint>()
            + self.irreversible_log.capacity() * std::mem::size_of::<IrreversibleEvent>()
    }

    pub fn set_observers(&mut self, mut observers: Vec<InterestPoint>) {
        observers.sort_unstable_by_key(|o| o.observer_id);
        self.observers = observers;
    }

    pub fn ensure_region(&mut self, coord: ChunkCoord) -> Result<&mut ChronosRegion, ChronosError> {
        if !self.regions.contains_key(&coord) {
            if self.regions.len() >= self.config.max_regions {
                return Err(ChronosError::RegionCapExceeded);
            }
            self.regions
                .insert(coord, ChronosRegion::new(self.config.world_seed, coord, self.world_tick));
        }
        Ok(self.regions.get_mut(&coord).unwrap())
    }

    pub fn set_region_override(
        &mut self,
        coord: ChunkCoord,
        tier: Option<FidelityTier>,
    ) -> Result<(), ChronosError> {
        let r = self.ensure_region(coord)?;
        r.priority_override = tier;
        Ok(())
    }

    pub fn pin_critical_interaction(&mut self, coord: ChunkCoord, ticks: u32) -> Result<(), ChronosError> {
        let r = self.ensure_region(coord)?;
        r.critical_interaction_ticks = r.critical_interaction_ticks.max(ticks);
        Ok(())
    }

    pub fn set_region_resource(&mut self, coord: ChunkCoord, stock: i64) -> Result<(), ChronosError> {
        let r = self.ensure_region(coord)?;
        r.resource_stock = stock;
        Ok(())
    }

    pub fn spawn_entity(&mut self, coord: ChunkCoord, entity: ChronosEntity) -> Result<(), ChronosError> {
        if entity.is_named && self.all_named_ids.contains(&entity.id) {
            return Err(ChronosError::DuplicateEntity);
        }
        let r = self.ensure_region(coord)?;
        if r.entities.iter().any(|e| e.id == entity.id)
            || r.named_vault.iter().any(|e| e.id == entity.id)
        {
            return Err(ChronosError::DuplicateEntity);
        }
        if r.tier == FidelityTier::RegionalAggregate {
            if entity.is_named {
                r.named_vault.push(entity);
                r.named_vault.sort_unstable_by_key(|e| e.id);
            } else {
                r.anonymous_population = r.anonymous_population.saturating_add(1);
                r.aggregate_biomass = r.aggregate_biomass.saturating_add(entity.energy);
            }
        } else {
            r.entities.push(entity);
            r.entities.sort_unstable_by_key(|e| e.id);
        }
        if entity.is_named {
            self.all_named_ids.insert(entity.id);
        }
        Ok(())
    }

    /// Record an irreversible event exactly once (duplicate `event_id` is ignored).
    pub fn record_irreversible_event(&mut self, ev: IrreversibleEvent) -> bool {
        if self.irreversible_seen.contains(&ev.event_id) {
            return false;
        }
        if self.irreversible_log.len() >= self.config.max_irreversible_log {
            self.irreversible_log.remove(0);
        }
        self.irreversible_seen.insert(ev.event_id);
        self.irreversible_log.push(ev);
        true
    }

    pub fn schedule_deferred_event(
        &mut self,
        coord: ChunkCoord,
        due_tick: u64,
        entity_id: EntityId,
        kind: u16,
        payload_i64: i64,
    ) -> Result<u64, ChronosError> {
        let cap = self.config.max_deferred_events_per_region;
        let seq = self.next_event_seq;
        {
            let r = self.ensure_region(coord)?;
            if r.deferred_events.len() >= cap {
                return Err(ChronosError::DeferredQueueFull);
            }
            r.deferred_events.push_back(ChronosDeferredEvent {
                due_tick,
                seq,
                entity_id,
                kind,
                payload_i64,
            });
        }
        self.next_event_seq = self.next_event_seq.saturating_add(1);
        Ok(seq)
    }

    /// Jump world clock forward (simulating long dormancy/absence without replaying inline).
    pub fn simulate_absence(&mut self, elapsed_ticks: u64) {
        self.world_tick = self.world_tick.saturating_add(elapsed_ticks);
        for r in self.regions.values_mut() {
            r.catchup_backlog_ticks = self.world_tick.saturating_sub(r.last_completed_tick);
        }
    }

    /// Evaluate desired tier with multi-observer min-distance and spatial exit margin.
    fn desired_tier_for(&self, coord: ChunkCoord, current: FidelityTier) -> FidelityTier {
        let mut best = FidelityTier::Dormant;
        for obs in &self.observers {
            let oc = ChunkCoord::from_cell(obs.x, obs.y);
            let dist = (coord.x - oc.x).abs().max((coord.y - oc.y).abs());
            let margin = self.config.exit_margin_chunks;
            let full_r = if current == FidelityTier::Full {
                obs.full_radius_chunks.saturating_add(margin)
            } else {
                obs.full_radius_chunks
            };
            let red_r = if current == FidelityTier::Full || current == FidelityTier::Reduced {
                obs.reduced_radius_chunks.saturating_add(margin)
            } else {
                obs.reduced_radius_chunks
            };
            let agg_r = if current != FidelityTier::Dormant {
                obs.aggregate_radius_chunks.saturating_add(margin)
            } else {
                obs.aggregate_radius_chunks
            };
            let cand = if dist <= full_r {
                FidelityTier::Full
            } else if dist <= red_r {
                FidelityTier::Reduced
            } else if self.config.allow_aggregation && dist <= agg_r {
                FidelityTier::RegionalAggregate
            } else {
                FidelityTier::Dormant
            };
            if tier_rank(cand) > tier_rank(best) {
                best = cand;
            }
        }
        best
    }

    /// Advance one deterministic tick across all regions using either serial or
    /// `HyperionExecutor` worker pool (`1/2/4/8` workers yield bit-exact identical state).
    pub fn step_tick(
        &mut self,
        executor: Option<&mut HyperionExecutor>,
    ) -> Result<ChronosTickSummary, ChronosError> {
        let next_tick = self.world_tick.saturating_add(1);
        let mut transitions = 0u32;
        let max_catchup = u64::from(self.config.max_catchup_ticks_per_frame);
        let min_dwell = self.config.min_dwell_ticks;
        let allow_agg = self.config.allow_aggregation;

        // Phase 1: Update tiers with hysteresis, overrides & critical pins.
        let coords: Vec<ChunkCoord> = self.regions.keys().copied().collect();
        for &coord in &coords {
            let desired_obs = {
                let cur = self.regions[&coord].tier;
                self.desired_tier_for(coord, cur)
            };
            let reg = self.regions.get_mut(&coord).unwrap();
            let target = if reg.critical_interaction_ticks > 0 {
                reg.critical_interaction_ticks -= 1;
                FidelityTier::Full
            } else if let Some(ov) = reg.priority_override {
                if ov == FidelityTier::RegionalAggregate && !allow_agg {
                    FidelityTier::Reduced
                } else {
                    ov
                }
            } else {
                desired_obs
            };

            let promote = tier_rank(target) > tier_rank(reg.tier);
            let demote_allowed = reg.tier_dwell_ticks >= min_dwell;
            if target != reg.tier && (promote || demote_allowed) {
                let prev = reg.tier;
                reg.tier = target;
                reg.tier_dwell_ticks = 0;
                reg.tier_transitions = reg.tier_transitions.saturating_add(1);
                reg.owner_epoch = reg.owner_epoch.saturating_add(1);
                transitions = transitions.saturating_add(1);
                if target == FidelityTier::RegionalAggregate && prev != FidelityTier::RegionalAggregate {
                    reg.fold_to_aggregate();
                } else if prev == FidelityTier::RegionalAggregate && target != FidelityTier::RegionalAggregate {
                    reg.unfold_from_aggregate();
                }
            } else {
                reg.tier_dwell_ticks = reg.tier_dwell_ticks.saturating_add(1);
            }
            reg.catchup_backlog_ticks = next_tick.saturating_sub(reg.last_completed_tick);
        }

        // Phase 2: Bounded deterministic per-region catch-up execution.
        let work_items: Vec<(ChunkCoord, ChronosRegion, u64, u64)> = self
            .regions
            .iter()
            .filter_map(|(&c, r)| {
                let steps = match r.tier {
                    FidelityTier::Full => r.catchup_backlog_ticks.min(max_catchup).max(1),
                    FidelityTier::Reduced => {
                        if next_tick % 2 == 0 || r.catchup_backlog_ticks > 2 {
                            r.catchup_backlog_ticks.min(max_catchup.max(1) / 2).max(1)
                        } else {
                            0
                        }
                    }
                    FidelityTier::RegionalAggregate => {
                        if next_tick % 4 == 0 {
                            1
                        } else {
                            0
                        }
                    }
                    FidelityTier::Dormant => 0,
                };
                if steps == 0 {
                    None
                } else {
                    Some((c, r.clone(), steps, next_tick))
                }
            })
            .collect();

        let step_fn = |_idx: usize, item: &(ChunkCoord, ChronosRegion, u64, u64)| -> Option<(ChunkCoord, ChronosRegion, u64, Vec<(u64, u16, EntityId, i64)>)> {
            let (coord, mut reg, steps, target_tick) = item.clone();
            let mut fired = Vec::new();
            let exact = reg.tier == FidelityTier::Full;
            let start_clock = reg.last_completed_tick;
            for s in 1..=steps {
                let t = (start_clock + s).min(target_tick);
                let mut evs = reg.advance_one_tick(t, exact);
                fired.append(&mut evs);
            }
            if reg.tier == FidelityTier::RegionalAggregate {
                reg.last_completed_tick = target_tick;
                reg.sim_clock = target_tick;
            }
            reg.catchup_backlog_ticks = target_tick.saturating_sub(reg.last_completed_tick);
            Some((coord, reg, steps, fired))
        };

        let results = if let Some(exec) = executor {
            exec.map_indexed_deterministic(&work_items, 4, step_fn)
                .map_err(|_| ChronosError::WorkerFailure)?
        } else {
            work_items
                .iter()
                .enumerate()
                .map(|(i, it)| step_fn(i, it))
                .collect()
        };

        let mut catchup_steps_run = 0u64;
        let mut events_fired = 0u64;
        for entry in results {
            let Some((coord, updated, steps, fired)) = entry else { continue };
            catchup_steps_run = catchup_steps_run.saturating_add(steps);
            events_fired = events_fired.saturating_add(fired.len() as u64);
            self.regions.insert(coord, updated);
        }

        // Phase 3: Advance world clock and emit exact accounting summary.
        self.world_tick = next_tick;
        let mut summary = ChronosTickSummary {
            world_tick: self.world_tick,
            total_transitions: transitions,
            catchup_steps_run,
            events_fired,
            named_identities_intact: self.all_named_ids.len() as u64,
            ..Default::default()
        };
        for r in self.regions.values() {
            match r.tier {
                FidelityTier::Full => summary.full_regions += 1,
                FidelityTier::Reduced => summary.reduced_regions += 1,
                FidelityTier::RegionalAggregate => summary.aggregate_regions += 1,
                FidelityTier::Dormant => summary.dormant_regions += 1,
            }
            summary.remaining_backlog_ticks = summary
                .remaining_backlog_ticks
                .saturating_add(r.catchup_backlog_ticks);
            summary.total_population = summary.total_population.saturating_add(r.total_population());
            summary.total_biomass = summary.total_biomass.saturating_add(r.total_biomass());
        }
        Ok(summary)
    }

    /// Measure population/resource drift against an always-active reference world.
    pub fn resource_error_vs(&self, reference: &ChronosWorld) -> i64 {
        let mut err = 0i64;
        for (&c, r) in &self.regions {
            if let Some(rr) = reference.regions.get(&c) {
                err = err.saturating_add((r.resource_stock - rr.resource_stock).abs());
            }
        }
        err
    }

    /// Canonical deterministic state hash (excludes wall-clock timing & worker count).
    pub fn state_hash(&self) -> u64 {
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fnv1a_mix(&mut h, &self.config.world_seed.to_le_bytes());
        fnv1a_mix(&mut h, &self.world_tick.to_le_bytes());
        fnv1a_mix(&mut h, &self.next_event_seq.to_le_bytes());
        for (&c, r) in &self.regions {
            fnv1a_mix(&mut h, &c.x.to_le_bytes());
            fnv1a_mix(&mut h, &c.y.to_le_bytes());
            fnv1a_mix(&mut h, &[r.tier as u8]);
            fnv1a_mix(&mut h, &r.sim_clock.to_le_bytes());
            fnv1a_mix(&mut h, &r.last_completed_tick.to_le_bytes());
            fnv1a_mix(&mut h, &r.isolated_rng_state.to_le_bytes());
            fnv1a_mix(&mut h, &r.resource_stock.to_le_bytes());
            fnv1a_mix(&mut h, &r.anonymous_population.to_le_bytes());
            fnv1a_mix(&mut h, &r.aggregate_biomass.to_le_bytes());
            fnv1a_mix(&mut h, &(r.entities.len() as u32).to_le_bytes());
            for e in &r.entities {
                fnv1a_mix(&mut h, &e.id.0.to_le_bytes());
                fnv1a_mix(&mut h, &e.energy.to_le_bytes());
                fnv1a_mix(&mut h, &[u8::from(e.is_named)]);
            }
            fnv1a_mix(&mut h, &(r.named_vault.len() as u32).to_le_bytes());
            for e in &r.named_vault {
                fnv1a_mix(&mut h, &e.id.0.to_le_bytes());
                fnv1a_mix(&mut h, &e.energy.to_le_bytes());
            }
            fnv1a_mix(&mut h, &(r.deferred_events.len() as u32).to_le_bytes());
            for ev in &r.deferred_events {
                fnv1a_mix(&mut h, &ev.due_tick.to_le_bytes());
                fnv1a_mix(&mut h, &ev.seq.to_le_bytes());
                fnv1a_mix(&mut h, &ev.payload_i64.to_le_bytes());
            }
        }
        for ev in &self.irreversible_log {
            fnv1a_mix(&mut h, &ev.event_id.to_le_bytes());
            fnv1a_mix(&mut h, &[ev.kind as u8]);
        }
        h
    }

    /// Encode full CHRONOS state (including mid-transition vaults & catch-up backlogs) into `CHR1` v1.
    pub fn encode_chr1(&self) -> Result<Vec<u8>, ChronosError> {
        let mut out = Vec::with_capacity(128 + self.regions.len() * 128);
        out.extend_from_slice(CHRONOS_MAGIC);
        out.extend_from_slice(&CHRONOS_CODEC_VERSION.to_le_bytes());
        out.extend_from_slice(&self.config.world_seed.to_le_bytes());
        out.extend_from_slice(&self.config.exit_margin_chunks.to_le_bytes());
        out.extend_from_slice(&self.config.min_dwell_ticks.to_le_bytes());
        out.extend_from_slice(&self.config.max_catchup_ticks_per_frame.to_le_bytes());
        out.extend_from_slice(&(self.config.max_deferred_events_per_region as u32).to_le_bytes());
        out.extend_from_slice(&(self.config.max_regions as u32).to_le_bytes());
        out.push(u8::from(self.config.allow_aggregation));
        out.extend_from_slice(&(self.config.max_irreversible_log as u32).to_le_bytes());
        out.extend_from_slice(&self.world_tick.to_le_bytes());
        out.extend_from_slice(&self.next_event_seq.to_le_bytes());
        out.extend_from_slice(&(self.regions.len() as u32).to_le_bytes());

        for (&c, r) in &self.regions {
            out.extend_from_slice(&c.x.to_le_bytes());
            out.extend_from_slice(&c.y.to_le_bytes());
            out.push(r.tier as u8);
            out.extend_from_slice(&r.sim_clock.to_le_bytes());
            out.extend_from_slice(&r.last_completed_tick.to_le_bytes());
            out.extend_from_slice(&r.owner_epoch.to_le_bytes());
            out.extend_from_slice(&r.isolated_rng_state.to_le_bytes());
            out.extend_from_slice(&r.tier_dwell_ticks.to_le_bytes());
            out.push(r.priority_override.map_or(255u8, |t| t as u8));
            out.extend_from_slice(&r.critical_interaction_ticks.to_le_bytes());
            out.extend_from_slice(&r.resource_stock.to_le_bytes());
            out.extend_from_slice(&r.anonymous_population.to_le_bytes());
            out.extend_from_slice(&r.aggregate_biomass.to_le_bytes());
            out.extend_from_slice(&r.tier_transitions.to_le_bytes());
            out.extend_from_slice(&r.catchup_backlog_ticks.to_le_bytes());
            out.extend_from_slice(&r.events_executed.to_le_bytes());
            out.extend_from_slice(&(r.entities.len() as u32).to_le_bytes());
            for e in &r.entities {
                write_entity(&mut out, e);
            }
            out.extend_from_slice(&(r.named_vault.len() as u32).to_le_bytes());
            for e in &r.named_vault {
                write_entity(&mut out, e);
            }
            out.extend_from_slice(&(r.deferred_events.len() as u32).to_le_bytes());
            for ev in &r.deferred_events {
                out.extend_from_slice(&ev.due_tick.to_le_bytes());
                out.extend_from_slice(&ev.seq.to_le_bytes());
                out.extend_from_slice(&ev.entity_id.0.to_le_bytes());
                out.extend_from_slice(&ev.kind.to_le_bytes());
                out.extend_from_slice(&ev.payload_i64.to_le_bytes());
            }
        }
        out.extend_from_slice(&(self.irreversible_log.len() as u32).to_le_bytes());
        for ev in &self.irreversible_log {
            out.extend_from_slice(&ev.event_id.to_le_bytes());
            out.extend_from_slice(&ev.tick.to_le_bytes());
            out.extend_from_slice(&ev.region.x.to_le_bytes());
            out.extend_from_slice(&ev.region.y.to_le_bytes());
            out.extend_from_slice(&ev.subject_id.0.to_le_bytes());
            out.push(ev.kind as u8);
        }
        if out.len().saturating_add(4) > CHRONOS_MAX_BYTES {
            return Err(ChronosError::Oversized);
        }
        let crc = crc32_ieee(&out);
        out.extend_from_slice(&crc.to_le_bytes());
        Ok(out)
    }

    /// Transactional bounded decoder for `CHR1` v1 (builds a fresh world before returning).
    pub fn decode_chr1(bytes: &[u8]) -> Result<Self, ChronosError> {
        if bytes.len() > CHRONOS_MAX_BYTES {
            return Err(ChronosError::Oversized);
        }
        if bytes.len() < 4 + 2 + 4 {
            return Err(ChronosError::Truncated);
        }
        let body = &bytes[..bytes.len() - 4];
        let expected_crc = u32::from_le_bytes(bytes[bytes.len() - 4..].try_into().unwrap());
        if crc32_ieee(body) != expected_crc {
            return Err(ChronosError::ChecksumMismatch);
        }
        let mut cur = Cur { b: body, p: 0 };
        if cur.slice(4)? != CHRONOS_MAGIC {
            return Err(ChronosError::InvalidCodec);
        }
        let ver = cur.u16()?;
        if ver != CHRONOS_CODEC_VERSION {
            return Err(ChronosError::UnsupportedVersion);
        }
        let cfg = ChronosConfig {
            world_seed: cur.u64()?,
            exit_margin_chunks: cur.i32()?,
            min_dwell_ticks: cur.u32()?,
            max_catchup_ticks_per_frame: cur.u32()?,
            max_deferred_events_per_region: cur.u32()? as usize,
            max_regions: cur.u32()? as usize,
            allow_aggregation: cur.u8()? != 0,
            max_irreversible_log: cur.u32()? as usize,
        };
        cfg.validate()?;
        let mut world = Self::new(cfg)?;
        world.world_tick = cur.u64()?;
        world.next_event_seq = cur.u64()?;
        let reg_count = cur.u32()? as usize;
        if reg_count > cfg.max_regions {
            return Err(ChronosError::Oversized);
        }
        for _ in 0..reg_count {
            let cx = cur.i32()?;
            let cy = cur.i32()?;
            let coord = ChunkCoord { x: cx, y: cy };
            let tier = tier_from_u8(cur.u8()?).ok_or(ChronosError::InvalidCodec)?;
            let sim_clock = cur.u64()?;
            let last_completed_tick = cur.u64()?;
            let owner_epoch = cur.u64()?;
            let isolated_rng_state = cur.u64()?;
            let tier_dwell_ticks = cur.u32()?;
            let ov_raw = cur.u8()?;
            let priority_override = if ov_raw == 255 {
                None
            } else {
                Some(tier_from_u8(ov_raw).ok_or(ChronosError::InvalidCodec)?)
            };
            let critical_interaction_ticks = cur.u32()?;
            let resource_stock = cur.i64()?;
            let anonymous_population = cur.u32()?;
            let aggregate_biomass = cur.i64()?;
            let tier_transitions = cur.u32()?;
            let catchup_backlog_ticks = cur.u64()?;
            let events_executed = cur.u64()?;
            let ent_n = cur.u32()? as usize;
            if ent_n > 65_536 {
                return Err(ChronosError::Oversized);
            }
            let mut entities = Vec::with_capacity(ent_n);
            for _ in 0..ent_n {
                let e = read_entity(&mut cur)?;
                if e.is_named {
                    world.all_named_ids.insert(e.id);
                }
                entities.push(e);
            }
            let nv_n = cur.u32()? as usize;
            if nv_n > 65_536 {
                return Err(ChronosError::Oversized);
            }
            let mut named_vault = Vec::with_capacity(nv_n);
            for _ in 0..nv_n {
                let e = read_entity(&mut cur)?;
                world.all_named_ids.insert(e.id);
                named_vault.push(e);
            }
            let ev_n = cur.u32()? as usize;
            if ev_n > cfg.max_deferred_events_per_region {
                return Err(ChronosError::Oversized);
            }
            let mut deferred_events = VecDeque::with_capacity(ev_n);
            for _ in 0..ev_n {
                deferred_events.push_back(ChronosDeferredEvent {
                    due_tick: cur.u64()?,
                    seq: cur.u64()?,
                    entity_id: EntityId(cur.u64()?),
                    kind: cur.u16()?,
                    payload_i64: cur.i64()?,
                });
            }
            world.regions.insert(
                coord,
                ChronosRegion {
                    coord,
                    tier,
                    sim_clock,
                    last_completed_tick,
                    owner_epoch,
                    isolated_rng_state,
                    tier_dwell_ticks,
                    priority_override,
                    critical_interaction_ticks,
                    resource_stock,
                    entities,
                    named_vault,
                    anonymous_population,
                    aggregate_biomass,
                    deferred_events,
                    tier_transitions,
                    catchup_backlog_ticks,
                    events_executed,
                },
            );
        }
        let log_n = cur.u32()? as usize;
        if log_n > cfg.max_irreversible_log {
            return Err(ChronosError::Oversized);
        }
        for _ in 0..log_n {
            let ev = IrreversibleEvent {
                event_id: cur.u64()?,
                tick: cur.u64()?,
                region: ChunkCoord {
                    x: cur.i32()?,
                    y: cur.i32()?,
                },
                subject_id: EntityId(cur.u64()?),
                kind: IrreversibleEventKind::from_u8(cur.u8()?).ok_or(ChronosError::InvalidCodec)?,
            };
            world.irreversible_seen.insert(ev.event_id);
            world.irreversible_log.push(ev);
        }
        if cur.p != body.len() {
            return Err(ChronosError::InvalidCodec);
        }
        Ok(world)
    }

    /// Replace live state transactionally from `CHR1` bytes (untouched on error).
    pub fn restore_chr1_transactional(&mut self, bytes: &[u8]) -> Result<(), ChronosError> {
        let fresh = Self::decode_chr1(bytes)?;
        *self = fresh;
        Ok(())
    }
}

#[inline]
fn tier_rank(t: FidelityTier) -> u8 {
    match t {
        FidelityTier::Dormant => 0,
        FidelityTier::RegionalAggregate => 1,
        FidelityTier::Reduced => 2,
        FidelityTier::Full => 3,
    }
}

#[inline]
fn tier_from_u8(v: u8) -> Option<FidelityTier> {
    match v {
        0 => Some(FidelityTier::Full),
        1 => Some(FidelityTier::Reduced),
        2 => Some(FidelityTier::Dormant),
        3 => Some(FidelityTier::RegionalAggregate),
        _ => None,
    }
}

fn write_entity(out: &mut Vec<u8>, e: &ChronosEntity) {
    out.extend_from_slice(&e.id.0.to_le_bytes());
    out.push(u8::from(e.is_named));
    out.extend_from_slice(&e.species_id.to_le_bytes());
    out.extend_from_slice(&e.lineage_id.to_le_bytes());
    out.extend_from_slice(&e.energy.to_le_bytes());
    out.extend_from_slice(&e.irreversible_flags.to_le_bytes());
    out.extend_from_slice(&e.payload_tag.to_le_bytes());
    out.extend_from_slice(&e.local_x.to_le_bytes());
    out.extend_from_slice(&e.local_y.to_le_bytes());
}

fn read_entity(cur: &mut Cur<'_>) -> Result<ChronosEntity, ChronosError> {
    Ok(ChronosEntity {
        id: EntityId(cur.u64()?),
        is_named: cur.u8()? != 0,
        species_id: cur.u16()?,
        lineage_id: cur.u64()?,
        energy: cur.i64()?,
        irreversible_flags: cur.u32()?,
        payload_tag: cur.u64()?,
        local_x: cur.i16()?,
        local_y: cur.i16()?,
    })
}

struct Cur<'a> {
    b: &'a [u8],
    p: usize,
}

impl<'a> Cur<'a> {
    fn slice(&mut self, n: usize) -> Result<&'a [u8], ChronosError> {
        let end = self.p.checked_add(n).ok_or(ChronosError::Oversized)?;
        if end > self.b.len() {
            return Err(ChronosError::Truncated);
        }
        let s = &self.b[self.p..end];
        self.p = end;
        Ok(s)
    }
    fn u8(&mut self) -> Result<u8, ChronosError> { Ok(self.slice(1)?[0]) }
    fn i16(&mut self) -> Result<i16, ChronosError> { Ok(i16::from_le_bytes(self.slice(2)?.try_into().unwrap())) }
    fn u16(&mut self) -> Result<u16, ChronosError> { Ok(u16::from_le_bytes(self.slice(2)?.try_into().unwrap())) }
    fn i32(&mut self) -> Result<i32, ChronosError> { Ok(i32::from_le_bytes(self.slice(4)?.try_into().unwrap())) }
    fn u32(&mut self) -> Result<u32, ChronosError> { Ok(u32::from_le_bytes(self.slice(4)?.try_into().unwrap())) }
    fn i64(&mut self) -> Result<i64, ChronosError> { Ok(i64::from_le_bytes(self.slice(8)?.try_into().unwrap())) }
    fn u64(&mut self) -> Result<u64, ChronosError> { Ok(u64::from_le_bytes(self.slice(8)?.try_into().unwrap())) }
}
