//! GENESIS ALife — Multi-generational artificial life unifying CORTEX, HEREDITAS,
//! MNEMOSYNE, and environmental habitat suitability for EIDOLITH v0.6.0 AION.
//!
//! Note: Existing `eidolith::genesis` (WorldForge I terrain generator) is preserved
//! untouched. This module provides reusable multi-generational organism simulation.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.

#![forbid(unsafe_code)]

use crate::cortex::{
    ActivationKind, AgentHandle, ControllerMode, CortexRuntime, NetworkDescriptor, TemplateHandle,
};
use crate::hereditas::{
    reproduce_asexual, reproduce_sexual, CrossoverMode, DominanceRule, GeneSpec, GeneValue,
    Genome, GenomeSchema, LineageId, LineageRecord, LineageRegistry, MutationPolicy,
    NeuralGenomeDescriptor, ReproductionKey, HEREDITAS_V2_VERSION,
};
use crate::mnemosyne::{
    EpisodeRecord, MemoryBudgetConfig, MemoryStore, Provenance, SpatialRecord,
};
use crate::nexus::{crc32_ieee, fnv1a_mix, DeterministicRng};
use std::collections::{BTreeMap, BTreeSet};
use std::fmt;

pub const GENESIS_ALIFE_MAGIC: &[u8; 4] = b"GNS2";
pub const GENESIS_ALIFE_VERSION: u16 = 1;
pub const GENESIS_ALIFE_MAX_BYTES: usize = 32 * 1024 * 1024;
pub const GENESIS_SCHEMA_ID: u64 = 0x474E_5332_0000_0001;

/// Organism developmental stage with distinct metabolic and reproductive rules.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum LifeStage {
    Juvenile = 0,
    Adult = 1,
    Elder = 2,
    Deceased = 3,
}

impl LifeStage {
    fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::Juvenile),
            1 => Some(Self::Adult),
            2 => Some(Self::Elder),
            3 => Some(Self::Deceased),
            _ => None,
        }
    }
}

/// Food-web trophic role.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum TrophicRole {
    Herbivore = 0,
    Omnivore = 1,
    Predator = 2,
}

impl TrophicRole {
    fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::Herbivore),
            1 => Some(Self::Omnivore),
            2 => Some(Self::Predator),
            _ => None,
        }
    }
}

/// Explicit adaptation policy separating inheritance from learned behavior.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum GenesisAdaptationMode {
    FrozenModelFallback,
    BoundedAdaptation {
        max_learners_per_tick: usize,
        max_edge_updates_per_tick: usize,
    },
}

/// Explicit training & persistence controls for neural controllers.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct TrainingPersistenceControl {
    pub enable_training: bool,
    pub persist_learned_deltas: bool,
    pub allow_trait_mutation: bool,
}

impl Default for TrainingPersistenceControl {
    fn default() -> Self {
        Self {
            enable_training: true,
            persist_learned_deltas: true,
            allow_trait_mutation: true,
        }
    }
}

/// Habitat resource & suitability descriptor.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct HabitatState {
    pub habitat_id: u32,
    pub temp_c: f32,
    pub moisture: f32, // 0..=1
    pub hazard: f32,   // 0..=1
    pub food_stock: i64,
    pub food_regen_per_tick: i64,
    pub food_cap: i64,
    pub carrying_capacity: u32,
    pub migrated_in: u64,
    pub migrated_out: u64,
    pub births: u64,
    pub deaths: u64,
}

impl HabitatState {
    pub fn suitability(&self, thermal_opt_c: f32, cold_tol: f32, current_pop: u32) -> f32 {
        let temp_diff = (self.temp_c - thermal_opt_c).abs();
        let temp_pen = (temp_diff / (10.0 + cold_tol * 25.0)).clamp(0.0, 1.0);
        let food_score = (self.food_stock as f32 / self.food_cap.max(1) as f32).clamp(0.0, 1.0);
        let crowd = (current_pop as f32 / self.carrying_capacity.max(1) as f32).clamp(0.0, 2.0);
        let crowd_pen = (crowd - 0.7).max(0.0) * 0.5;
        (food_score * 0.5 + self.moisture * 0.2 + (1.0 - temp_pen) * 0.3 - self.hazard - crowd_pen)
            .clamp(0.0, 1.0)
    }
}

/// Budget & rule configuration for `GenesisRuntime`.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct GenesisConfig {
    pub world_seed: u64,
    pub max_population: usize,
    pub max_lineage_nodes: usize,
    pub sexual_reproduction: bool,
    pub juvenile_ticks: u32,
    pub elder_ticks: u32,
    pub max_age_ticks: u32,
    pub repro_energy_threshold: i64,
    pub offspring_seed_energy: i64,
    pub birth_metabolic_cost: i64,
    pub adaptation: GenesisAdaptationMode,
    pub controls: TrainingPersistenceControl,
}

impl GenesisConfig {
    pub fn standard(world_seed: u64) -> Self {
        Self {
            world_seed,
            max_population: 64,
            max_lineage_nodes: 2048,
            sexual_reproduction: true,
            juvenile_ticks: 8,
            elder_ticks: 55,
            max_age_ticks: 80,
            repro_energy_threshold: 140,
            offspring_seed_energy: 65,
            birth_metabolic_cost: 15,
            adaptation: GenesisAdaptationMode::BoundedAdaptation {
                max_learners_per_tick: 32,
                max_edge_updates_per_tick: 128,
            },
            controls: TrainingPersistenceControl::default(),
        }
    }
}

/// Individual organism record keeping inherited genotype strictly separate from learned brain.
#[derive(Debug, Clone)]
pub struct Organism {
    pub id: u64,
    pub lineage_id: LineageId,
    pub parent_a: Option<LineageId>,
    pub parent_b: Option<LineageId>,
    pub generation: u32,
    pub stage: LifeStage,
    pub role: TrophicRole,
    pub age_ticks: u32,
    pub energy: i64,
    pub habitat_id: u32,
    pub home_habitat_id: u32,
    pub genome: Genome,
    pub brain_handle: Option<AgentHandle>,
    pub cumulative_forage: i64,
    pub offspring_count: u32,
    pub preserved_through_aggregate: bool,
}

/// Compact summary returned by `step_tick`.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct GenesisTickStats {
    pub tick: u64,
    pub live_population: usize,
    pub max_generation: u32,
    pub births_total: u64,
    pub deaths_total: u64,
    pub migrations_total: u64,
    pub mean_forage_efficiency: f32,
    pub mean_thermal_optimum: f32,
    pub mean_weight_delta_l1: f32,
    pub lineage_count: usize,
}

/// Errors returned by GENESIS ALife operations and `GNS2` persistence.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum GenesisError {
    PopulationCapExceeded,
    InvalidHabitat,
    InvalidCodec,
    UnsupportedVersion,
    Truncated,
    Oversized,
    ChecksumMismatch,
    NonFiniteValue,
    Internal,
}

impl fmt::Display for GenesisError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{:?}", self)
    }
}

impl std::error::Error for GenesisError {}

/// Canonical 6-gene schema shared across all GENESIS organisms.
pub fn standard_genesis_schema() -> GenomeSchema {
    GenomeSchema {
        version: HEREDITAS_V2_VERSION,
        schema_id: GENESIS_SCHEMA_ID,
        genes: vec![
            GeneSpec::NumericRange {
                gene_id: 1,
                min: 0.2,
                max: 2.0,
                default: 1.0,
                mutation_sigma: 0.18,
                dominance: DominanceRule::Average,
            }, // forage_efficiency
            GeneSpec::NumericRange {
                gene_id: 2,
                min: -10.0,
                max: 45.0,
                default: 20.0,
                mutation_sigma: 3.0,
                dominance: DominanceRule::Average,
            }, // thermal_optimum_c
            GeneSpec::NumericRange {
                gene_id: 3,
                min: 0.0,
                max: 1.0,
                default: 0.3,
                mutation_sigma: 0.12,
                dominance: DominanceRule::Average,
            }, // cold_tolerance
            GeneSpec::NumericRange {
                gene_id: 4,
                min: 0.5,
                max: 2.0,
                default: 1.0,
                mutation_sigma: 0.10,
                dominance: DominanceRule::Average,
            }, // metabolic_scale
            GeneSpec::NumericRange {
                gene_id: 5,
                min: 0.0,
                max: 1.0,
                default: 0.5,
                mutation_sigma: 0.12,
                dominance: DominanceRule::RandomAllele,
            }, // migration_drive
            GeneSpec::Categorical {
                gene_id: 6,
                variant_count: 3,
                default: 0,
                mutation_rate: 0.02,
            }, // trophic_role
        ],
    }
}

/// Multi-generational artificial life runtime integrating CORTEX, HEREDITAS & MNEMOSYNE.
pub struct GenesisRuntime {
    config: GenesisConfig,
    schema: GenomeSchema,
    tick: u64,
    next_org_id: u64,
    next_birth_ordinal: u64,
    rng: DeterministicRng,
    habitats: BTreeMap<u32, HabitatState>,
    organisms: BTreeMap<u64, Organism>,
    pub lineages: LineageRegistry,
    pub memories: MemoryStore,
    pub cortex: CortexRuntime,
    template: TemplateHandle,
    pub births_total: u64,
    pub deaths_total: u64,
    pub migrations_total: u64,
    pub learning_updates_total: u64,
    pub predations_total: u64,
}

impl GenesisRuntime {
    pub fn new(config: GenesisConfig) -> Result<Self, GenesisError> {
        let schema = standard_genesis_schema();
        let desc = NetworkDescriptor::sparse_seeded(
            GENESIS_SCHEMA_ID,
            4,
            8,
            4,
            4,
            true,
            ActivationKind::Tanh,
            ActivationKind::Tanh,
            config.world_seed,
            0.25,
        )
        .map_err(|_| GenesisError::Internal)?;
        let mut cortex = CortexRuntime::new(config.world_seed, config.max_population.max(16));
        let template = cortex.register_template(&desc).map_err(|_| GenesisError::Internal)?;
        let mut budget = MemoryBudgetConfig::compact();
        budget.max_agents = config.max_population.max(16).saturating_mul(16);
        Ok(Self {
            config,
            schema,
            tick: 0,
            next_org_id: 1,
            next_birth_ordinal: 1,
            rng: DeterministicRng::new(config.world_seed ^ 0xA1F0_5EED_0001),
            habitats: BTreeMap::new(),
            organisms: BTreeMap::new(),
            lineages: LineageRegistry::new(config.max_lineage_nodes.max(64)),
            memories: MemoryStore::new(budget),
            cortex,
            template,
            births_total: 0,
            deaths_total: 0,
            migrations_total: 0,
            learning_updates_total: 0,
            predations_total: 0,
        })
    }

    pub fn config(&self) -> GenesisConfig {
        self.config
    }

    pub fn tick(&self) -> u64 {
        self.tick
    }

    pub fn live_count(&self) -> usize {
        self.organisms.len()
    }

    pub fn habitat(&self, id: u32) -> Option<&HabitatState> {
        self.habitats.get(&id)
    }

    pub fn habitat_mut(&mut self, id: u32) -> Option<&mut HabitatState> {
        self.habitats.get_mut(&id)
    }

    pub fn organisms(&self) -> &BTreeMap<u64, Organism> {
        &self.organisms
    }

    pub fn add_habitat(&mut self, h: HabitatState) {
        self.habitats.insert(h.habitat_id, h);
    }

    pub fn set_adaptation_mode(&mut self, mode: GenesisAdaptationMode) {
        self.config.adaptation = mode;
    }

    pub fn spawn_founder(
        &mut self,
        habitat_id: u32,
        role: TrophicRole,
        initial_energy: i64,
        forage_eff: f32,
        thermal_opt_c: f32,
    ) -> Result<u64, GenesisError> {
        if self.organisms.len() >= self.config.max_population {
            return Err(GenesisError::PopulationCapExceeded);
        }
        if !self.habitats.contains_key(&habitat_id) {
            return Err(GenesisError::InvalidHabitat);
        }
        let lid = self
            .lineages
            .register_founder(self.tick)
            .map_err(|_| GenesisError::Internal)?;
        let mut g = self
            .schema
            .default_genome(
                lid,
                Some(NeuralGenomeDescriptor {
                    hidden_count: 8,
                    avg_fan_in: 4,
                    recurrent: true,
                    learning_rate: 0.08,
                    trace_decay: 0.75,
                    reward_sensitivity: 1.0,
                    exploration_rate: 0.12,
                    weight_seed: self.config.world_seed ^ lid.0,
                }),
            )
            .map_err(|_| GenesisError::Internal)?;
        g.values[0] = GeneValue::Numeric(forage_eff.clamp(0.2, 2.0));
        g.values[1] = GeneValue::Numeric(thermal_opt_c.clamp(-10.0, 45.0));
        g.values[5] = GeneValue::Categorical(role as u16);

        let id = self.next_org_id;
        self.next_org_id += 1;
        let plastic = matches!(self.config.adaptation, GenesisAdaptationMode::BoundedAdaptation { .. })
            && self.config.controls.enable_training;
        let bh = self
            .cortex
            .create_agent(
                self.template,
                id,
                if plastic {
                    ControllerMode::ActiveLearning
                } else {
                    ControllerMode::FrozenInference
                },
                plastic,
                self.config.world_seed ^ id,
                0.08,
            )
            .ok();
        let _ = self.memories.ensure_agent(id);
        self.organisms.insert(
            id,
            Organism {
                id,
                lineage_id: lid,
                parent_a: None,
                parent_b: None,
                generation: 0,
                stage: LifeStage::Adult,
                role,
                age_ticks: self.config.juvenile_ticks,
                energy: initial_energy,
                habitat_id,
                home_habitat_id: habitat_id,
                genome: g,
                brain_handle: bh,
                cumulative_forage: 0,
                offspring_count: 0,
                preserved_through_aggregate: true,
            },
        );
        Ok(id)
    }

    pub fn tracked_bytes(&self) -> usize {
        self.cortex.tracked_memory_bytes()
            + self.memories.tracked_bytes()
            + self.organisms.len() * std::mem::size_of::<Organism>()
            + self.habitats.len() * std::mem::size_of::<HabitatState>()
    }

    /// Advance one deterministic tick across habitats, foraging/food webs, adaptation,
    /// reproduction, migration, senescence, and recycling.
    pub fn step_tick(&mut self) -> GenesisTickStats {
        self.tick = self.tick.saturating_add(1);

        // 1. Habitat food regeneration.
        for h in self.habitats.values_mut() {
            h.food_stock = h.food_stock.saturating_add(h.food_regen_per_tick).min(h.food_cap);
        }

        // Count pop per habitat.
        let mut pop_by_hab: BTreeMap<u32, u32> = BTreeMap::new();
        for o in self.organisms.values() {
            *pop_by_hab.entry(o.habitat_id).or_insert(0) += 1;
        }

        let max_learners = match self.config.adaptation {
            GenesisAdaptationMode::FrozenModelFallback => 0,
            GenesisAdaptationMode::BoundedAdaptation { max_learners_per_tick, .. } => {
                if self.config.controls.enable_training {
                    max_learners_per_tick
                } else {
                    0
                }
            }
        };
        let mut learners_used = 0usize;

        let ids: Vec<u64> = self.organisms.keys().copied().collect();
        let hab_ids: Vec<u32> = self.habitats.keys().copied().collect();
        let mut dead_ids: Vec<u64> = Vec::new();
        let mut new_births: Vec<(u64, Option<u64>, u32)> = Vec::new();
        let mut prey_hits: BTreeMap<u64, i64> = BTreeMap::new();

        for oid in &ids {
            let Some(org) = self.organisms.get(oid).cloned() else { continue };
            let Some(hab) = self.habitats.get(&org.habitat_id).copied() else { continue };
            let forage_eff = gene_num(&org.genome, 0, 1.0);
            let thermal_opt = gene_num(&org.genome, 1, 20.0);
            let cold_tol = gene_num(&org.genome, 2, 0.3);
            let met_scale = gene_num(&org.genome, 3, 1.0);
            let mig_drive = gene_num(&org.genome, 4, 0.5);
            let cur_pop = pop_by_hab.get(&org.habitat_id).copied().unwrap_or(1);
            let suit = hab.suitability(thermal_opt, cold_tol, cur_pop);

            // Neural sense -> infer (actions: 0=forage, 1=rest, 2=migrate, 3=hunt/guard).
            let food_norm = (hab.food_stock as f32 / hab.food_cap.max(1) as f32).clamp(0.0, 1.0);
            let energy_norm = (org.energy as f32 / 200.0).clamp(0.0, 1.0);
            let action = if let Some(bh) = org.brain_handle {
                let _ = self.cortex.observe_snapshot(bh, &[food_norm, suit, energy_norm, hab.hazard]);
                let eps = if learners_used < max_learners { 0.12 } else { 0.0 };
                match self.cortex.infer_explored(bh, self.tick, &[true, true, hab_ids.len() > 1, true], eps) {
                    Ok(p) => p.selected_action,
                    Err(_) => 0,
                }
            } else {
                0
            };

            let reward: f32;
            let mut next_energy = org.energy;
            let mut next_hab = org.habitat_id;
            let mut gained_forage = 0i64;

            // Life-stage metabolic cost.
            let stage_mult = match org.stage {
                LifeStage::Juvenile => 0.8,
                LifeStage::Adult => 1.0,
                LifeStage::Elder => 1.35,
                LifeStage::Deceased => 0.0,
            };
            let thermal_stress = ((hab.temp_c - thermal_opt).abs() / (12.0 + cold_tol * 20.0)).clamp(0.0, 2.0);
            let upkeep = ((4.0 * met_scale * stage_mult) + thermal_stress * 3.0 + hab.hazard * 8.0) as i64;
            next_energy -= upkeep.max(1);

            match action {
                0 => {
                    // Forage proportional to inherited forage_efficiency & habitat food.
                    if org.role != TrophicRole::Predator {
                        let req = (14.0 * forage_eff) as i64;
                        let taken = if let Some(hm) = self.habitats.get_mut(&org.habitat_id) {
                            let t = hm.food_stock.min(req.max(1));
                            hm.food_stock -= t;
                            t
                        } else {
                            0
                        };
                        next_energy += taken;
                        gained_forage = taken;
                        reward = ((taken as f32 / 14.0) - 0.3).clamp(-1.0, 1.0);
                        let _ = self.memories.record_spatial(
                            org.id,
                            SpatialRecord {
                                cell_x: org.habitat_id as i32,
                                cell_y: 0,
                                tag_id: 1,
                                confidence: food_norm,
                                observed_tick: self.tick,
                                expiry_tick: self.tick + 20,
                                provenance: Provenance::ObservedFact,
                                priority: 2,
                            },
                        );
                    } else {
                        reward = -0.35;
                    }
                }
                1 => {
                    // Rest conserves slightly.
                    next_energy += 2;
                    reward = if energy_norm > 0.7 { 0.05 } else { -0.2 };
                }
                2 => {
                    // Habitat migration when another habitat is meaningfully more suitable.
                    let mut best_hab = (suit, org.habitat_id);
                    for &hid in &hab_ids {
                        if hid == org.habitat_id { continue; }
                        let cand_h = self.habitats[&hid];
                        let cand_pop = pop_by_hab.get(&hid).copied().unwrap_or(0);
                        let cs = cand_h.suitability(thermal_opt, cold_tol, cand_pop);
                        if cs > best_hab.0 + (0.18 - mig_drive * 0.12).max(0.02) {
                            best_hab = (cs, hid);
                        }
                    }
                    if best_hab.1 != org.habitat_id {
                        if let Some(old_h) = self.habitats.get_mut(&org.habitat_id) {
                            old_h.migrated_out += 1;
                        }
                        if let Some(new_h) = self.habitats.get_mut(&best_hab.1) {
                            new_h.migrated_in += 1;
                        }
                        *pop_by_hab.entry(org.habitat_id).or_insert(1) =
                            pop_by_hab.get(&org.habitat_id).copied().unwrap_or(1).saturating_sub(1);
                        *pop_by_hab.entry(best_hab.1).or_insert(0) += 1;
                        next_hab = best_hab.1;
                        self.migrations_total += 1;
                        reward = (best_hab.0 - suit).clamp(-0.5, 1.0);
                        let _ = self.memories.record_episode(
                            org.id,
                            EpisodeRecord {
                                tick: self.tick,
                                kind_id: 2,
                                cell_x: next_hab as i32,
                                cell_y: 0,
                                other_actor: 0,
                                valence: reward,
                                significance: 4,
                            },
                        );
                    } else {
                        reward = -0.15;
                    }
                }
                _ => {
                    // Food-web predation or territorial guard.
                    if matches!(org.role, TrophicRole::Predator | TrophicRole::Omnivore) {
                        if let Some(prey_id) = ids.iter().copied().find(|&pid| {
                            pid != org.id
                                && !prey_hits.contains_key(&pid)
                                && self.organisms.get(&pid).map_or(false, |p| {
                                    p.habitat_id == org.habitat_id
                                        && p.role == TrophicRole::Herbivore
                                        && p.parent_a != Some(org.lineage_id)
                                        && p.lineage_id != org.lineage_id
                                })
                        }) {
                            prey_hits.insert(prey_id, 24);
                            next_energy += 20;
                            self.predations_total += 1;
                            reward = 0.8;
                        } else {
                            reward = -0.25;
                        }
                    } else {
                        reward = -0.1;
                    }
                }
            }

            if let Some(bh) = org.brain_handle {
                if learners_used < max_learners {
                    if self.cortex.record_outcome(bh, action, reward, self.tick).is_ok()
                        && self.cortex.apply_learning_budgeted(bh, self.tick).is_ok()
                    {
                        learners_used += 1;
                        self.learning_updates_total += 1;
                    }
                }
            }

            // Update age & stage.
            let next_age = org.age_ticks.saturating_add(1);
            let next_stage = if next_age < self.config.juvenile_ticks {
                LifeStage::Juvenile
            } else if next_age < self.config.elder_ticks {
                LifeStage::Adult
            } else if next_age < self.config.max_age_ticks {
                LifeStage::Elder
            } else {
                LifeStage::Deceased
            };

            if let Some(m) = self.organisms.get_mut(&org.id) {
                m.energy = next_energy;
                m.habitat_id = next_hab;
                m.age_ticks = next_age;
                m.stage = next_stage;
                m.cumulative_forage = m.cumulative_forage.saturating_add(gained_forage);
                if next_stage == LifeStage::Deceased || next_energy <= 0 {
                    dead_ids.push(org.id);
                } else if next_stage == LifeStage::Adult
                    && next_energy >= self.config.repro_energy_threshold
                    && self.organisms.len() + new_births.len() < self.config.max_population
                {
                    let mate = if self.config.sexual_reproduction {
                        ids.iter().copied().find(|&mid| {
                            mid != org.id
                                && self.organisms.get(&mid).map_or(false, |mt| {
                                    mt.habitat_id == next_hab
                                        && mt.stage == LifeStage::Adult
                                        && mt.energy >= self.config.repro_energy_threshold / 2
                                })
                        })
                    } else {
                        None
                    };
                    new_births.push((org.id, mate, next_hab));
                }
            }
        }

        // Apply predation damage.
        for (pid, dmg) in prey_hits {
            if let Some(p) = self.organisms.get_mut(&pid) {
                p.energy -= dmg;
                if p.energy <= 0 && !dead_ids.contains(&pid) {
                    dead_ids.push(pid);
                }
            }
        }

        // Handle energy-conserving births (zero learned weight leak!).
        for (pa_id, pb_opt, hab_id) in new_births {
            if self.organisms.len() >= self.config.max_population {
                break;
            }
            let Some(pa) = self.organisms.get(&pa_id).cloned() else { continue };
            let total_pay = self.config.offspring_seed_energy + self.config.birth_metabolic_cost;
            if pa.energy < total_pay + 20 {
                continue;
            }
            let mut pol = MutationPolicy::default();
            if !self.config.controls.allow_trait_mutation {
                pol.gene_mutation_prob = 0.0;
                pol.mutate_neural = false;
            }
            let key = ReproductionKey {
                world_seed: self.config.world_seed,
                birth_ordinal: self.next_birth_ordinal,
            };
            self.next_birth_ordinal += 1;
            let (child_lid, child_genome, parent_b_lid) = if let Some(pb_id) = pb_opt {
                if let Some(pb) = self.organisms.get(&pb_id).cloned() {
                    let lid = match self.lineages.register_offspring(pa.lineage_id, Some(pb.lineage_id), self.tick) {
                        Ok(l) => l,
                        Err(_) => continue,
                    };
                    let g = match reproduce_sexual(&self.schema, &pa.genome, &pb.genome, lid, CrossoverMode::Uniform, pol, key) {
                        Ok(g) => g,
                        Err(_) => continue,
                    };
                    (lid, g, Some(pb.lineage_id))
                } else {
                    continue;
                }
            } else {
                let lid = match self.lineages.register_offspring(pa.lineage_id, None, self.tick) {
                    Ok(l) => l,
                    Err(_) => continue,
                };
                let g = match reproduce_asexual(&self.schema, &pa.genome, lid, pol, key) {
                    Ok(g) => g,
                    Err(_) => continue,
                };
                (lid, g, None)
            };

            if let Some(p) = self.organisms.get_mut(&pa_id) {
                p.energy -= total_pay;
                p.offspring_count += 1;
            }
            let cid = self.next_org_id;
            self.next_org_id += 1;
            let role_raw = match child_genome.values[5] {
                GeneValue::Categorical(v) => TrophicRole::from_u8(v as u8).unwrap_or(TrophicRole::Herbivore),
                _ => TrophicRole::Herbivore,
            };
            let plastic = matches!(self.config.adaptation, GenesisAdaptationMode::BoundedAdaptation { .. })
                && self.config.controls.enable_training;
            // Fresh zeroed weight deltas — learned weights NEVER copy to offspring!
            let bh = self
                .cortex
                .create_agent(
                    self.template,
                    cid,
                    if plastic {
                        ControllerMode::ActiveLearning
                    } else {
                        ControllerMode::FrozenInference
                    },
                    plastic,
                    self.config.world_seed ^ cid,
                    0.08,
                )
                .ok();
            let _ = self.memories.ensure_agent(cid);
            let _ = self.memories.record_social_interaction(cid, pa_id, true, self.tick);
            self.organisms.insert(
                cid,
                Organism {
                    id: cid,
                    lineage_id: child_lid,
                    parent_a: Some(pa.lineage_id),
                    parent_b: parent_b_lid,
                    generation: child_genome.generation,
                    stage: LifeStage::Juvenile,
                    role: role_raw,
                    age_ticks: 0,
                    energy: self.config.offspring_seed_energy,
                    habitat_id: hab_id,
                    home_habitat_id: hab_id,
                    genome: child_genome,
                    brain_handle: bh,
                    cumulative_forage: 0,
                    offspring_count: 0,
                    preserved_through_aggregate: true,
                },
            );
            if let Some(h) = self.habitats.get_mut(&hab_id) {
                h.births += 1;
            }
            self.births_total += 1;
        }

        // Remove deceased organisms and recycle residual biomass to habitat.
        dead_ids.sort_unstable();
        dead_ids.dedup();
        for did in dead_ids {
            if let Some(o) = self.organisms.remove(&did) {
                if let Some(bh) = o.brain_handle {
                    let _ = self.cortex.destroy_agent(bh);
                }
                if let Some(h) = self.habitats.get_mut(&o.habitat_id) {
                    h.food_stock = h.food_stock.saturating_add(o.energy.max(4)).min(h.food_cap);
                    h.deaths += 1;
                }
                self.deaths_total += 1;
            }
        }

        // Collect stats.
        let mut max_gen = 0u32;
        let mut sum_fe = 0.0f32;
        let mut sum_to = 0.0f32;
        let mut sum_dl1 = 0.0f32;
        for o in self.organisms.values() {
            max_gen = max_gen.max(o.generation);
            sum_fe += gene_num(&o.genome, 0, 1.0);
            sum_to += gene_num(&o.genome, 1, 20.0);
            if let Some(bh) = o.brain_handle {
                sum_dl1 += self.cortex.weight_delta_norm_l1(bh).unwrap_or(0.0);
            }
        }
        let n = self.organisms.len().max(1) as f32;
        let _ = self.rng.next_u64();
        GenesisTickStats {
            tick: self.tick,
            live_population: self.organisms.len(),
            max_generation: max_gen,
            births_total: self.births_total,
            deaths_total: self.deaths_total,
            migrations_total: self.migrations_total,
            mean_forage_efficiency: if self.organisms.is_empty() { 0.0 } else { sum_fe / n },
            mean_thermal_optimum: if self.organisms.is_empty() { 0.0 } else { sum_to / n },
            mean_weight_delta_l1: if self.organisms.is_empty() { 0.0 } else { sum_dl1 / n },
            lineage_count: self.lineages.len(),
        }
    }

    pub fn active_lineage_ids(&self) -> BTreeSet<LineageId> {
        self.organisms.values().map(|o| o.lineage_id).collect()
    }

    pub fn state_hash(&self) -> u64 {
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fnv1a_mix(&mut h, &self.config.world_seed.to_le_bytes());
        fnv1a_mix(&mut h, &self.tick.to_le_bytes());
        fnv1a_mix(&mut h, &self.births_total.to_le_bytes());
        fnv1a_mix(&mut h, &self.deaths_total.to_le_bytes());
        fnv1a_mix(&mut h, &self.migrations_total.to_le_bytes());
        for (&hid, hab) in &self.habitats {
            fnv1a_mix(&mut h, &hid.to_le_bytes());
            fnv1a_mix(&mut h, &hab.food_stock.to_le_bytes());
            fnv1a_mix(&mut h, &hab.births.to_le_bytes());
            fnv1a_mix(&mut h, &hab.deaths.to_le_bytes());
        }
        for (&oid, o) in &self.organisms {
            fnv1a_mix(&mut h, &oid.to_le_bytes());
            fnv1a_mix(&mut h, &o.lineage_id.0.to_le_bytes());
            fnv1a_mix(&mut h, &o.energy.to_le_bytes());
            fnv1a_mix(&mut h, &o.habitat_id.to_le_bytes());
            fnv1a_mix(&mut h, &[o.stage as u8, o.role as u8]);
            for v in &o.genome.values {
                match *v {
                    GeneValue::Numeric(f) => fnv1a_mix(&mut h, &f.to_bits().to_le_bytes()),
                    GeneValue::Categorical(c) => fnv1a_mix(&mut h, &c.to_le_bytes()),
                }
            }
        }
        h
    }

    /// Encode full GENESIS ALife state (habitats, organisms, genomes & lineage metadata) in `GNS2` v1.
    pub fn encode_gns2(&self) -> Result<Vec<u8>, GenesisError> {
        let mut out = Vec::with_capacity(128 + self.organisms.len() * 128);
        out.extend_from_slice(GENESIS_ALIFE_MAGIC);
        out.extend_from_slice(&GENESIS_ALIFE_VERSION.to_le_bytes());
        out.extend_from_slice(&self.config.world_seed.to_le_bytes());
        out.extend_from_slice(&self.tick.to_le_bytes());
        out.extend_from_slice(&self.next_org_id.to_le_bytes());
        out.extend_from_slice(&self.next_birth_ordinal.to_le_bytes());
        out.extend_from_slice(&self.births_total.to_le_bytes());
        out.extend_from_slice(&self.deaths_total.to_le_bytes());
        out.extend_from_slice(&self.migrations_total.to_le_bytes());
        out.extend_from_slice(&(self.config.max_population as u32).to_le_bytes());
        out.push(u8::from(self.config.controls.enable_training));
        out.push(u8::from(self.config.controls.persist_learned_deltas));
        out.push(u8::from(self.config.controls.allow_trait_mutation));
        match self.config.adaptation {
            GenesisAdaptationMode::FrozenModelFallback => {
                out.push(0);
                out.extend_from_slice(&0u32.to_le_bytes());
                out.extend_from_slice(&0u32.to_le_bytes());
            }
            GenesisAdaptationMode::BoundedAdaptation {
                max_learners_per_tick,
                max_edge_updates_per_tick,
            } => {
                out.push(1);
                out.extend_from_slice(&(max_learners_per_tick as u32).to_le_bytes());
                out.extend_from_slice(&(max_edge_updates_per_tick as u32).to_le_bytes());
            }
        }

        out.extend_from_slice(&(self.lineages.len() as u32).to_le_bytes());
        for rec in self.lineages.iter() {
            out.extend_from_slice(&rec.id.0.to_le_bytes());
            out.extend_from_slice(&rec.parent_a.map_or(0, |p| p.0).to_le_bytes());
            out.extend_from_slice(&rec.parent_b.map_or(0, |p| p.0).to_le_bytes());
            out.extend_from_slice(&rec.generation.to_le_bytes());
            out.extend_from_slice(&rec.birth_tick.to_le_bytes());
        }

        out.extend_from_slice(&(self.habitats.len() as u32).to_le_bytes());
        for h in self.habitats.values() {
            out.extend_from_slice(&h.habitat_id.to_le_bytes());
            out.extend_from_slice(&h.temp_c.to_le_bytes());
            out.extend_from_slice(&h.moisture.to_le_bytes());
            out.extend_from_slice(&h.hazard.to_le_bytes());
            out.extend_from_slice(&h.food_stock.to_le_bytes());
            out.extend_from_slice(&h.food_regen_per_tick.to_le_bytes());
            out.extend_from_slice(&h.food_cap.to_le_bytes());
            out.extend_from_slice(&h.carrying_capacity.to_le_bytes());
            out.extend_from_slice(&h.migrated_in.to_le_bytes());
            out.extend_from_slice(&h.migrated_out.to_le_bytes());
            out.extend_from_slice(&h.births.to_le_bytes());
            out.extend_from_slice(&h.deaths.to_le_bytes());
        }

        out.extend_from_slice(&(self.organisms.len() as u32).to_le_bytes());
        for o in self.organisms.values() {
            out.extend_from_slice(&o.id.to_le_bytes());
            out.extend_from_slice(&o.lineage_id.0.to_le_bytes());
            out.extend_from_slice(&o.parent_a.map_or(0, |p| p.0).to_le_bytes());
            out.extend_from_slice(&o.parent_b.map_or(0, |p| p.0).to_le_bytes());
            out.extend_from_slice(&o.generation.to_le_bytes());
            out.push(o.stage as u8);
            out.push(o.role as u8);
            out.extend_from_slice(&o.age_ticks.to_le_bytes());
            out.extend_from_slice(&o.energy.to_le_bytes());
            out.extend_from_slice(&o.habitat_id.to_le_bytes());
            out.extend_from_slice(&o.home_habitat_id.to_le_bytes());
            out.extend_from_slice(&o.cumulative_forage.to_le_bytes());
            out.extend_from_slice(&o.offspring_count.to_le_bytes());
            for i in 0..5 {
                out.extend_from_slice(&gene_num(&o.genome, i, 0.0).to_le_bytes());
            }
        }
        if out.len().saturating_add(4) > GENESIS_ALIFE_MAX_BYTES {
            return Err(GenesisError::Oversized);
        }
        let crc = crc32_ieee(&out);
        out.extend_from_slice(&crc.to_le_bytes());
        Ok(out)
    }

    pub fn decode_gns2(bytes: &[u8]) -> Result<Self, GenesisError> {
        if bytes.len() > GENESIS_ALIFE_MAX_BYTES {
            return Err(GenesisError::Oversized);
        }
        if bytes.len() < 4 + 2 + 4 {
            return Err(GenesisError::Truncated);
        }
        let body = &bytes[..bytes.len() - 4];
        let crc = u32::from_le_bytes(bytes[bytes.len() - 4..].try_into().unwrap());
        if crc32_ieee(body) != crc {
            return Err(GenesisError::ChecksumMismatch);
        }
        let mut p = 0usize;
        if &body[p..p + 4] != GENESIS_ALIFE_MAGIC {
            return Err(GenesisError::InvalidCodec);
        }
        p += 4;
        let ver = u16::from_le_bytes([body[p], body[p + 1]]);
        p += 2;
        if ver != GENESIS_ALIFE_VERSION {
            return Err(GenesisError::UnsupportedVersion);
        }
        let mut cur = GnsCur { b: body, p };
        let seed = cur.u64()?;
        let tick = cur.u64()?;
        let next_org_id = cur.u64()?;
        let next_birth_ordinal = cur.u64()?;
        let births_total = cur.u64()?;
        let deaths_total = cur.u64()?;
        let migrations_total = cur.u64()?;
        let max_pop = (cur.u32()? as usize).clamp(1, 16_384);
        let enable_training = cur.u8()? != 0;
        let persist_learned = cur.u8()? != 0;
        let allow_mut = cur.u8()? != 0;
        let adapt_tag = cur.u8()?;
        let adapt_max_l = cur.u32()? as usize;
        let adapt_max_e = cur.u32()? as usize;
        let adaptation = match adapt_tag {
            0 => GenesisAdaptationMode::FrozenModelFallback,
            1 => GenesisAdaptationMode::BoundedAdaptation {
                max_learners_per_tick: adapt_max_l,
                max_edge_updates_per_tick: adapt_max_e,
            },
            _ => return Err(GenesisError::InvalidCodec),
        };

        let mut cfg = GenesisConfig::standard(seed);
        cfg.max_population = max_pop;
        cfg.adaptation = adaptation;
        cfg.controls = TrainingPersistenceControl {
            enable_training,
            persist_learned_deltas: persist_learned,
            allow_trait_mutation: allow_mut,
        };
        let mut rt = Self::new(cfg)?;
        rt.tick = tick;
        rt.next_org_id = next_org_id;
        rt.next_birth_ordinal = next_birth_ordinal;
        rt.births_total = births_total;
        rt.deaths_total = deaths_total;
        rt.migrations_total = migrations_total;

        let lin_n = cur.u32()? as usize;
        if lin_n > cfg.max_lineage_nodes.max(64) {
            return Err(GenesisError::Oversized);
        }
        for _ in 0..lin_n {
            let id = cur.u64()?;
            let pa_raw = cur.u64()?;
            let pb_raw = cur.u64()?;
            let generation = cur.u32()?;
            let birth_tick = cur.u64()?;
            rt.lineages
                .restore_record(LineageRecord {
                    id: LineageId(id),
                    parent_a: (pa_raw != 0).then_some(LineageId(pa_raw)),
                    parent_b: (pb_raw != 0).then_some(LineageId(pb_raw)),
                    generation,
                    birth_tick,
                })
                .map_err(|_| GenesisError::InvalidCodec)?;
        }

        let hab_n = cur.u32()? as usize;
        if hab_n > 4096 { return Err(GenesisError::Oversized); }
        for _ in 0..hab_n {
            let h = HabitatState {
                habitat_id: cur.u32()?,
                temp_c: cur.f32_finite()?,
                moisture: cur.f32_finite()?,
                hazard: cur.f32_finite()?,
                food_stock: cur.i64()?,
                food_regen_per_tick: cur.i64()?,
                food_cap: cur.i64()?,
                carrying_capacity: cur.u32()?,
                migrated_in: cur.u64()?,
                migrated_out: cur.u64()?,
                births: cur.u64()?,
                deaths: cur.u64()?,
            };
            rt.habitats.insert(h.habitat_id, h);
        }
        let org_n = cur.u32()? as usize;
        if org_n > max_pop { return Err(GenesisError::Oversized); }
        for _ in 0..org_n {
            let id = cur.u64()?;
            let lid = LineageId(cur.u64()?);
            let pa_raw = cur.u64()?;
            let pb_raw = cur.u64()?;
            let generation = cur.u32()?;
            let stage = LifeStage::from_u8(cur.u8()?).ok_or(GenesisError::InvalidCodec)?;
            let role = TrophicRole::from_u8(cur.u8()?).ok_or(GenesisError::InvalidCodec)?;
            let age_ticks = cur.u32()?;
            let energy = cur.i64()?;
            let habitat_id = cur.u32()?;
            let home_habitat_id = cur.u32()?;
            let cumulative_forage = cur.i64()?;
            let offspring_count = cur.u32()?;
            let mut g = rt.schema.default_genome(lid, None).map_err(|_| GenesisError::InvalidCodec)?;
            g.parent_a = (pa_raw != 0).then_some(LineageId(pa_raw));
            g.parent_b = (pb_raw != 0).then_some(LineageId(pb_raw));
            g.generation = generation;
            for i in 0..5 {
                let v = cur.f32_finite()?;
                g.values[i] = GeneValue::Numeric(v);
            }
            g.values[5] = GeneValue::Categorical(role as u16);
            let plastic = matches!(rt.config.adaptation, GenesisAdaptationMode::BoundedAdaptation { .. })
                && enable_training;
            let bh = rt
                .cortex
                .create_agent(
                    rt.template,
                    id,
                    if plastic {
                        ControllerMode::ActiveLearning
                    } else {
                        ControllerMode::FrozenInference
                    },
                    plastic,
                    seed ^ id,
                    0.08,
                )
                .ok();
            let _ = rt.memories.ensure_agent(id);
            rt.organisms.insert(
                id,
                Organism {
                    id,
                    lineage_id: lid,
                    parent_a: g.parent_a,
                    parent_b: g.parent_b,
                    generation,
                    stage,
                    role,
                    age_ticks,
                    energy,
                    habitat_id,
                    home_habitat_id,
                    genome: g,
                    brain_handle: bh,
                    cumulative_forage,
                    offspring_count,
                    preserved_through_aggregate: true,
                },
            );
        }
        if cur.p != body.len() { return Err(GenesisError::InvalidCodec); }
        Ok(rt)
    }
}

struct GnsCur<'a> { b: &'a [u8], p: usize }
impl<'a> GnsCur<'a> {
    fn slice(&mut self, n: usize) -> Result<&'a [u8], GenesisError> {
        let e = self.p.checked_add(n).ok_or(GenesisError::Oversized)?;
        if e > self.b.len() { return Err(GenesisError::Truncated); }
        let s = &self.b[self.p..e];
        self.p = e;
        Ok(s)
    }
    fn u8(&mut self) -> Result<u8, GenesisError> { Ok(self.slice(1)?[0]) }
    fn u32(&mut self) -> Result<u32, GenesisError> { Ok(u32::from_le_bytes(self.slice(4)?.try_into().unwrap())) }
    fn u64(&mut self) -> Result<u64, GenesisError> { Ok(u64::from_le_bytes(self.slice(8)?.try_into().unwrap())) }
    fn i64(&mut self) -> Result<i64, GenesisError> { Ok(i64::from_le_bytes(self.slice(8)?.try_into().unwrap())) }
    fn f32_finite(&mut self) -> Result<f32, GenesisError> {
        let v = f32::from_le_bytes(self.slice(4)?.try_into().unwrap());
        if !v.is_finite() { return Err(GenesisError::NonFiniteValue); }
        Ok(v)
    }
}

#[inline]
fn gene_num(g: &Genome, idx: usize, fallback: f32) -> f32 {
    match g.values.get(idx) {
        Some(GeneValue::Numeric(v)) => *v,
        _ => fallback,
    }
}
