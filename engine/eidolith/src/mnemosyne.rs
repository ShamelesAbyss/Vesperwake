//! MNEMOSYNE — Bounded typed agent memory, durable persistence, migration & atomic commit.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external dependencies, MSRV 1.70+.
//!
//! Components:
//! - Six typed bounded memory banks (zero arbitrary string keys per agent):
//!   1. `WorkingMemory`: fixed-cap recent observation/goal ring
//!   2. `SpatialMemory`: cell/tag observations with confidence, expiry & provenance
//!   3. `AssociativeMemory`: `(stimulus_id, action_id)` -> outcome records
//!   4. `EpisodicMemory`: compact structured event records with significance/priority eviction
//!   5. `SocialMemory`: stable `EntityId` interaction counts, outcomes & trust
//!   6. `SkillMemory`: versioned host-defined skill proficiencies
//! - Strict privacy boundary (`MemoryStore` rejects cross-agent reads; social transfer occurs
//!   only through explicit distance-checked host API `transfer_spatial_if_in_range`).
//! - `MNM1` codec framed inside `noosphere_checkpoint` (`ENCP` v1) sections:
//!   - Checked lengths, arithmetic, hard caps, finite float checks, CRC-32 integrity
//!     (explicitly documented as accidental-corruption protection, not cryptographic auth).
//!   - Schema version migration (`v1 -> v2`).
//!   - Staged transactional restore (live store untouched on any error).
//! - Cross-platform atomic file write (`write_checkpoint_atomic`: temp file + `sync_all` + rename).

use crate::cortex::AgentBrainSnapshot;
use crate::hereditas::{Genome, GeneValue, LineageRecord, NeuralGenomeDescriptor};
use crate::noosphere_checkpoint;
use std::collections::BTreeMap;
use std::fmt;
use std::fs::{self};
use std::io::{self, Write};
use std::path::Path;

pub const MNEMOSYNE_MAGIC: &[u8; 4] = b"MNM1";
pub const MNEMOSYNE_CODEC_V1: u16 = 1;
pub const MNEMOSYNE_CODEC_V2: u16 = 2;
pub const MNEMOSYNE_MAX_BYTES: usize = 32 * 1024 * 1024;
pub const ENCP_SCHEMA_NOOSPHERE: u64 = 0x4E4F_4F53_5048_0005;

pub const SECTION_KIND_AGENT_MEMORY: u32 = 1;
pub const SECTION_KIND_BRAIN_SNAPSHOT: u32 = 2;
pub const SECTION_KIND_GENOME: u32 = 3;
pub const SECTION_KIND_LINEAGE: u32 = 4;
pub const SECTION_KIND_WORLD_META: u32 = 5;

/// Provenance tracking for memory records (prevents confusing facts with estimates).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum Provenance {
    ObservedFact = 0,
    InferredEstimate = 1,
    SocialReport = 2,
}

impl Provenance {
    pub fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::ObservedFact),
            1 => Some(Self::InferredEstimate),
            2 => Some(Self::SocialReport),
            _ => None,
        }
    }
}

/// Per-agent capacity budgets (keeps total population RAM strictly bounded).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MemoryBudgetConfig {
    pub working_cap: usize,
    pub spatial_cap: usize,
    pub associative_cap: usize,
    pub episodic_cap: usize,
    pub social_cap: usize,
    pub skill_cap: usize,
    pub max_agents: usize,
}

impl Default for MemoryBudgetConfig {
    fn default() -> Self {
        Self {
            working_cap: 8,
            spatial_cap: 16,
            associative_cap: 16,
            episodic_cap: 12,
            social_cap: 12,
            skill_cap: 8,
            max_agents: 16_384,
        }
    }
}

impl MemoryBudgetConfig {
    pub fn compact() -> Self {
        Self {
            working_cap: 4,
            spatial_cap: 4,
            associative_cap: 4,
            episodic_cap: 4,
            social_cap: 4,
            skill_cap: 4,
            max_agents: 65_536,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct WorkingEntry {
    pub tick: u64,
    pub goal_id: u16,
    pub priority: u8,
    pub signal: f32,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct SpatialRecord {
    pub cell_x: i32,
    pub cell_y: i32,
    pub tag_id: u16,
    pub confidence: f32,
    pub observed_tick: u64,
    pub expiry_tick: u64,
    pub provenance: Provenance,
    pub priority: u8,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct AssociationRecord {
    pub stimulus_id: u16,
    pub action_id: u16,
    pub mean_outcome: f32,
    pub count: u32,
    pub last_tick: u64,
    pub confidence: f32,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct EpisodeRecord {
    pub tick: u64,
    pub kind_id: u16,
    pub cell_x: i32,
    pub cell_y: i32,
    pub other_actor: u64,
    pub valence: f32,
    pub significance: u8,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct SocialRecord {
    pub other_actor: u64,
    pub interactions: u32,
    pub positive: u32,
    pub negative: u32,
    pub trust: f32,
    pub last_tick: u64,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct SkillRecord {
    pub skill_id: u16,
    pub version: u16,
    pub proficiency: f32,
    pub last_tick: u64,
}

/// Complete typed memory bank belonging to a single stable agent ID.
#[derive(Debug, Clone, PartialEq)]
pub struct AgentMemory {
    pub owner_id: u64,
    pub working: Vec<WorkingEntry>,
    pub spatial: Vec<SpatialRecord>,
    pub associative: Vec<AssociationRecord>,
    pub episodic: Vec<EpisodeRecord>,
    pub social: Vec<SocialRecord>,
    pub skills: Vec<SkillRecord>,
}

impl AgentMemory {
    pub fn new(owner_id: u64) -> Self {
        Self {
            owner_id,
            working: Vec::new(),
            spatial: Vec::new(),
            associative: Vec::new(),
            episodic: Vec::new(),
            social: Vec::new(),
            skills: Vec::new(),
        }
    }

    pub fn total_records(&self) -> usize {
        self.working.len()
            + self.spatial.len()
            + self.associative.len()
            + self.episodic.len()
            + self.social.len()
            + self.skills.len()
    }

    pub fn approx_bytes(&self) -> usize {
        std::mem::size_of::<Self>()
            + self.working.len() * std::mem::size_of::<WorkingEntry>()
            + self.spatial.len() * std::mem::size_of::<SpatialRecord>()
            + self.associative.len() * std::mem::size_of::<AssociationRecord>()
            + self.episodic.len() * std::mem::size_of::<EpisodeRecord>()
            + self.social.len() * std::mem::size_of::<SocialRecord>()
            + self.skills.len() * std::mem::size_of::<SkillRecord>()
    }
}

/// Errors returned by MNEMOSYNE operations and decoders.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MnemosyneError {
    AgentNotFound,
    PrivacyDenied,
    OutOfRange,
    PopulationCapExceeded,
    InvalidCodec,
    UnsupportedVersion,
    Truncated,
    Oversized,
    ChecksumMismatch,
    NonFiniteValue,
    CheckpointError,
}

impl fmt::Display for MnemosyneError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{:?}", self)
    }
}

impl std::error::Error for MnemosyneError {}

/// Population memory store with deterministic eviction and strict per-agent privacy.
#[derive(Debug, Clone)]
pub struct MemoryStore {
    budget: MemoryBudgetConfig,
    agents: BTreeMap<u64, AgentMemory>,
}

impl MemoryStore {
    pub fn new(budget: MemoryBudgetConfig) -> Self {
        Self {
            budget,
            agents: BTreeMap::new(),
        }
    }

    pub fn budget(&self) -> MemoryBudgetConfig {
        self.budget
    }

    pub fn agent_count(&self) -> usize {
        self.agents.len()
    }

    pub fn tracked_bytes(&self) -> usize {
        self.agents.values().map(|m| m.approx_bytes() + 32).sum()
    }

    pub fn ensure_agent(&mut self, owner_id: u64) -> Result<&mut AgentMemory, MnemosyneError> {
        if !self.agents.contains_key(&owner_id) {
            if self.agents.len() >= self.budget.max_agents {
                return Err(MnemosyneError::PopulationCapExceeded);
            }
            self.agents.insert(owner_id, AgentMemory::new(owner_id));
        }
        Ok(self.agents.get_mut(&owner_id).unwrap())
    }

    /// Strict owner-checked read access (Agent A cannot read Agent B's private memory).
    pub fn read_owned(&self, requester_id: u64, target_id: u64) -> Result<&AgentMemory, MnemosyneError> {
        if requester_id != target_id {
            return Err(MnemosyneError::PrivacyDenied);
        }
        self.agents.get(&target_id).ok_or(MnemosyneError::AgentNotFound)
    }

    /// Read-only inspection handle reserved for host/SYNAPSE diagnostics.
    pub fn inspect_readonly(&self, target_id: u64) -> Option<&AgentMemory> {
        self.agents.get(&target_id)
    }

    pub fn iter(&self) -> impl Iterator<Item = (&u64, &AgentMemory)> {
        self.agents.iter()
    }

    pub fn push_working(&mut self, owner_id: u64, entry: WorkingEntry) -> Result<(), MnemosyneError> {
        if !entry.signal.is_finite() {
            return Err(MnemosyneError::NonFiniteValue);
        }
        let cap = self.budget.working_cap;
        if cap == 0 {
            return Ok(());
        }
        let mem = self.ensure_agent(owner_id)?;
        if mem.working.len() >= cap {
            // Deterministic eviction: lowest priority -> oldest tick -> lowest goal_id.
            let victim = mem
                .working
                .iter()
                .enumerate()
                .min_by_key(|(_, e)| (e.priority, e.tick, e.goal_id))
                .map(|(i, _)| i)
                .unwrap();
            mem.working.remove(victim);
        }
        mem.working.push(entry);
        Ok(())
    }

    pub fn record_spatial(&mut self, owner_id: u64, rec: SpatialRecord) -> Result<(), MnemosyneError> {
        if !rec.confidence.is_finite() {
            return Err(MnemosyneError::NonFiniteValue);
        }
        let cap = self.budget.spatial_cap;
        if cap == 0 {
            return Ok(());
        }
        let mem = self.ensure_agent(owner_id)?;
        if let Some(existing) = mem
            .spatial
            .iter_mut()
            .find(|r| r.cell_x == rec.cell_x && r.cell_y == rec.cell_y && r.tag_id == rec.tag_id)
        {
            *existing = rec;
            return Ok(());
        }
        if mem.spatial.len() >= cap {
            // Deterministic tie-break: lowest priority -> oldest observed_tick -> lowest (x, y, tag).
            let victim = mem
                .spatial
                .iter()
                .enumerate()
                .min_by_key(|(_, r)| (r.priority, r.observed_tick, r.cell_x, r.cell_y, r.tag_id))
                .map(|(i, _)| i)
                .unwrap();
            mem.spatial.remove(victim);
        }
        mem.spatial.push(rec);
        Ok(())
    }

    pub fn reinforce_association(
        &mut self,
        owner_id: u64,
        stimulus_id: u16,
        action_id: u16,
        outcome: f32,
        tick: u64,
    ) -> Result<(), MnemosyneError> {
        if !outcome.is_finite() {
            return Err(MnemosyneError::NonFiniteValue);
        }
        let cap = self.budget.associative_cap;
        if cap == 0 {
            return Ok(());
        }
        let outcome = outcome.clamp(-1.0, 1.0);
        let mem = self.ensure_agent(owner_id)?;
        if let Some(rec) = mem
            .associative
            .iter_mut()
            .find(|a| a.stimulus_id == stimulus_id && a.action_id == action_id)
        {
            let next_count = rec.count.saturating_add(1);
            rec.mean_outcome += (outcome - rec.mean_outcome) / (next_count as f32);
            rec.count = next_count;
            rec.last_tick = tick;
            rec.confidence = (rec.count as f32 / (rec.count as f32 + 2.0)).clamp(0.0, 1.0);
            return Ok(());
        }
        if mem.associative.len() >= cap {
            let victim = mem
                .associative
                .iter()
                .enumerate()
                .min_by_key(|(_, a)| (a.count, a.last_tick, a.stimulus_id, a.action_id))
                .map(|(i, _)| i)
                .unwrap();
            mem.associative.remove(victim);
        }
        mem.associative.push(AssociationRecord {
            stimulus_id,
            action_id,
            mean_outcome: outcome,
            count: 1,
            last_tick: tick,
            confidence: 1.0 / 3.0,
        });
        Ok(())
    }

    pub fn record_episode(&mut self, owner_id: u64, ep: EpisodeRecord) -> Result<(), MnemosyneError> {
        if !ep.valence.is_finite() {
            return Err(MnemosyneError::NonFiniteValue);
        }
        let cap = self.budget.episodic_cap;
        if cap == 0 {
            return Ok(());
        }
        let mem = self.ensure_agent(owner_id)?;
        if mem.episodic.len() >= cap {
            let victim = mem
                .episodic
                .iter()
                .enumerate()
                .min_by_key(|(_, e)| (e.significance, e.tick, e.kind_id))
                .map(|(i, _)| i)
                .unwrap();
            mem.episodic.remove(victim);
        }
        mem.episodic.push(ep);
        Ok(())
    }

    pub fn record_social_interaction(
        &mut self,
        owner_id: u64,
        other_actor: u64,
        positive: bool,
        tick: u64,
    ) -> Result<(), MnemosyneError> {
        let cap = self.budget.social_cap;
        if cap == 0 {
            return Ok(());
        }
        let mem = self.ensure_agent(owner_id)?;
        if let Some(rec) = mem.social.iter_mut().find(|s| s.other_actor == other_actor) {
            rec.interactions = rec.interactions.saturating_add(1);
            if positive {
                rec.positive = rec.positive.saturating_add(1);
                rec.trust = (rec.trust + 0.1).clamp(-1.0, 1.0);
            } else {
                rec.negative = rec.negative.saturating_add(1);
                rec.trust = (rec.trust - 0.15).clamp(-1.0, 1.0);
            }
            rec.last_tick = tick;
            return Ok(());
        }
        if mem.social.len() >= cap {
            let victim = mem
                .social
                .iter()
                .enumerate()
                .min_by_key(|(_, s)| (s.interactions, s.last_tick, s.other_actor))
                .map(|(i, _)| i)
                .unwrap();
            mem.social.remove(victim);
        }
        mem.social.push(SocialRecord {
            other_actor,
            interactions: 1,
            positive: u32::from(positive),
            negative: u32::from(!positive),
            trust: if positive { 0.1 } else { -0.15 },
            last_tick: tick,
        });
        Ok(())
    }

    pub fn set_skill(&mut self, owner_id: u64, rec: SkillRecord) -> Result<(), MnemosyneError> {
        if !rec.proficiency.is_finite() {
            return Err(MnemosyneError::NonFiniteValue);
        }
        let cap = self.budget.skill_cap;
        if cap == 0 {
            return Ok(());
        }
        let mem = self.ensure_agent(owner_id)?;
        if let Some(existing) = mem.skills.iter_mut().find(|s| s.skill_id == rec.skill_id) {
            *existing = SkillRecord {
                proficiency: rec.proficiency.clamp(0.0, 1.0),
                ..rec
            };
            return Ok(());
        }
        if mem.skills.len() >= cap {
            let victim = mem
                .skills
                .iter()
                .enumerate()
                .min_by_key(|(_, s)| (s.last_tick, s.skill_id))
                .map(|(i, _)| i)
                .unwrap();
            mem.skills.remove(victim);
        }
        mem.skills.push(SkillRecord {
            proficiency: rec.proficiency.clamp(0.0, 1.0),
            ..rec
        });
        Ok(())
    }

    /// Bounded consolidation: drop expired spatial records and decay confidence/signals.
    pub fn consolidate_tick(&mut self, current_tick: u64, decay_factor: f32) {
        let d = decay_factor.clamp(0.0, 1.0);
        for mem in self.agents.values_mut() {
            mem.spatial.retain(|r| r.expiry_tick >= current_tick);
            for r in &mut mem.spatial {
                r.confidence = (r.confidence * d).clamp(0.0, 1.0);
            }
            for a in &mut mem.associative {
                a.confidence = (a.confidence * d).clamp(0.0, 1.0);
            }
        }
    }

    /// Explicit host-gated social transfer with local perception range check (no omniscience).
    pub fn transfer_spatial_if_in_range(
        &mut self,
        from_id: u64,
        to_id: u64,
        from_pos: (i32, i32),
        to_pos: (i32, i32),
        max_range: i32,
        tag_id: u16,
        tick: u64,
    ) -> Result<bool, MnemosyneError> {
        let dx = i64::from(from_pos.0 - to_pos.0);
        let dy = i64::from(from_pos.1 - to_pos.1);
        if dx * dx + dy * dy > i64::from(max_range) * i64::from(max_range) {
            return Ok(false);
        }
        let shared = self
            .agents
            .get(&from_id)
            .and_then(|m| m.spatial.iter().find(|r| r.tag_id == tag_id).copied());
        if let Some(mut rec) = shared {
            rec.provenance = Provenance::SocialReport;
            rec.confidence = (rec.confidence * 0.75).clamp(0.0, 1.0);
            rec.observed_tick = tick;
            self.record_spatial(to_id, rec)?;
            return Ok(true);
        }
        Ok(false)
    }

    /// Deterministic hash over all stored memory contents.
    pub fn state_hash(&self) -> u64 {
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fn mix(h: &mut u64, bytes: &[u8]) {
            for &b in bytes {
                *h ^= u64::from(b);
                *h = h.wrapping_mul(0x100_0000_01b3);
            }
        }
        for (&id, m) in &self.agents {
            mix(&mut h, &id.to_le_bytes());
            for w in &m.working {
                mix(&mut h, &w.tick.to_le_bytes());
                mix(&mut h, &w.goal_id.to_le_bytes());
                mix(&mut h, &w.signal.to_bits().to_le_bytes());
            }
            for s in &m.spatial {
                mix(&mut h, &s.cell_x.to_le_bytes());
                mix(&mut h, &s.cell_y.to_le_bytes());
                mix(&mut h, &s.tag_id.to_le_bytes());
                mix(&mut h, &s.confidence.to_bits().to_le_bytes());
                mix(&mut h, &[s.provenance as u8]);
            }
            for a in &m.associative {
                mix(&mut h, &a.stimulus_id.to_le_bytes());
                mix(&mut h, &a.action_id.to_le_bytes());
                mix(&mut h, &a.mean_outcome.to_bits().to_le_bytes());
                mix(&mut h, &a.count.to_le_bytes());
            }
            for e in &m.episodic {
                mix(&mut h, &e.tick.to_le_bytes());
                mix(&mut h, &e.kind_id.to_le_bytes());
                mix(&mut h, &e.valence.to_bits().to_le_bytes());
            }
            for so in &m.social {
                mix(&mut h, &so.other_actor.to_le_bytes());
                mix(&mut h, &so.trust.to_bits().to_le_bytes());
            }
            for sk in &m.skills {
                mix(&mut h, &sk.skill_id.to_le_bytes());
                mix(&mut h, &sk.proficiency.to_bits().to_le_bytes());
            }
        }
        h
    }
}

// ---------------------------------------------------------------------------
// `MNM1` Binary Codec + Schema Migration + `ENCP` Integration + Transactional Restore
// ---------------------------------------------------------------------------

/// Compute IEEE CRC-32 (detects accidental corruption, NOT cryptographic authenticity).
pub fn crc32_ieee(data: &[u8]) -> u32 {
    let mut crc = !0u32;
    for &b in data {
        crc ^= u32::from(b);
        for _ in 0..8 {
            crc = (crc >> 1) ^ (0xedb8_8320 & 0u32.wrapping_sub(crc & 1));
        }
    }
    !crc
}

/// Encode `MemoryStore` into a validated `MNM1` v2 binary blob with trailing CRC-32.
pub fn encode_memory_store(store: &MemoryStore) -> Result<Vec<u8>, MnemosyneError> {
    let mut out = Vec::with_capacity(64 + store.agent_count() * 64);
    out.extend_from_slice(MNEMOSYNE_MAGIC);
    out.extend_from_slice(&MNEMOSYNE_CODEC_V2.to_le_bytes());
    out.extend_from_slice(&(store.budget.working_cap as u32).to_le_bytes());
    out.extend_from_slice(&(store.budget.spatial_cap as u32).to_le_bytes());
    out.extend_from_slice(&(store.budget.associative_cap as u32).to_le_bytes());
    out.extend_from_slice(&(store.budget.episodic_cap as u32).to_le_bytes());
    out.extend_from_slice(&(store.budget.social_cap as u32).to_le_bytes());
    out.extend_from_slice(&(store.budget.skill_cap as u32).to_le_bytes());
    out.extend_from_slice(&(store.budget.max_agents as u32).to_le_bytes());
    out.extend_from_slice(&(store.agents.len() as u32).to_le_bytes());

    for (&owner, mem) in &store.agents {
        out.extend_from_slice(&owner.to_le_bytes());
        out.extend_from_slice(&(mem.working.len() as u32).to_le_bytes());
        for w in &mem.working {
            out.extend_from_slice(&w.tick.to_le_bytes());
            out.extend_from_slice(&w.goal_id.to_le_bytes());
            out.push(w.priority);
            out.extend_from_slice(&w.signal.to_le_bytes());
        }
        out.extend_from_slice(&(mem.spatial.len() as u32).to_le_bytes());
        for s in &mem.spatial {
            out.extend_from_slice(&s.cell_x.to_le_bytes());
            out.extend_from_slice(&s.cell_y.to_le_bytes());
            out.extend_from_slice(&s.tag_id.to_le_bytes());
            out.extend_from_slice(&s.confidence.to_le_bytes());
            out.extend_from_slice(&s.observed_tick.to_le_bytes());
            out.extend_from_slice(&s.expiry_tick.to_le_bytes());
            out.push(s.provenance as u8);
            out.push(s.priority);
        }
        out.extend_from_slice(&(mem.associative.len() as u32).to_le_bytes());
        for a in &mem.associative {
            out.extend_from_slice(&a.stimulus_id.to_le_bytes());
            out.extend_from_slice(&a.action_id.to_le_bytes());
            out.extend_from_slice(&a.mean_outcome.to_le_bytes());
            out.extend_from_slice(&a.count.to_le_bytes());
            out.extend_from_slice(&a.last_tick.to_le_bytes());
            out.extend_from_slice(&a.confidence.to_le_bytes());
        }
        out.extend_from_slice(&(mem.episodic.len() as u32).to_le_bytes());
        for e in &mem.episodic {
            out.extend_from_slice(&e.tick.to_le_bytes());
            out.extend_from_slice(&e.kind_id.to_le_bytes());
            out.extend_from_slice(&e.cell_x.to_le_bytes());
            out.extend_from_slice(&e.cell_y.to_le_bytes());
            out.extend_from_slice(&e.other_actor.to_le_bytes());
            out.extend_from_slice(&e.valence.to_le_bytes());
            out.push(e.significance);
        }
        out.extend_from_slice(&(mem.social.len() as u32).to_le_bytes());
        for so in &mem.social {
            out.extend_from_slice(&so.other_actor.to_le_bytes());
            out.extend_from_slice(&so.interactions.to_le_bytes());
            out.extend_from_slice(&so.positive.to_le_bytes());
            out.extend_from_slice(&so.negative.to_le_bytes());
            out.extend_from_slice(&so.trust.to_le_bytes());
            out.extend_from_slice(&so.last_tick.to_le_bytes());
        }
        out.extend_from_slice(&(mem.skills.len() as u32).to_le_bytes());
        for sk in &mem.skills {
            out.extend_from_slice(&sk.skill_id.to_le_bytes());
            out.extend_from_slice(&sk.version.to_le_bytes());
            out.extend_from_slice(&sk.proficiency.to_le_bytes());
            out.extend_from_slice(&sk.last_tick.to_le_bytes());
        }
    }
    if out.len().saturating_add(4) > MNEMOSYNE_MAX_BYTES {
        return Err(MnemosyneError::Oversized);
    }
    let crc = crc32_ieee(&out);
    out.extend_from_slice(&crc.to_le_bytes());
    Ok(out)
}

struct Cursor<'a> {
    bytes: &'a [u8],
    pos: usize,
}

impl<'a> Cursor<'a> {
    fn read_slice(&mut self, len: usize) -> Result<&'a [u8], MnemosyneError> {
        let end = self.pos.checked_add(len).ok_or(MnemosyneError::Oversized)?;
        if end > self.bytes.len() {
            return Err(MnemosyneError::Truncated);
        }
        let s = &self.bytes[self.pos..end];
        self.pos = end;
        Ok(s)
    }

    fn u8(&mut self) -> Result<u8, MnemosyneError> {
        Ok(self.read_slice(1)?[0])
    }
    fn u16(&mut self) -> Result<u16, MnemosyneError> {
        Ok(u16::from_le_bytes(self.read_slice(2)?.try_into().unwrap()))
    }
    fn u32(&mut self) -> Result<u32, MnemosyneError> {
        Ok(u32::from_le_bytes(self.read_slice(4)?.try_into().unwrap()))
    }
    fn i32(&mut self) -> Result<i32, MnemosyneError> {
        Ok(i32::from_le_bytes(self.read_slice(4)?.try_into().unwrap()))
    }
    fn u64(&mut self) -> Result<u64, MnemosyneError> {
        Ok(u64::from_le_bytes(self.read_slice(8)?.try_into().unwrap()))
    }
    fn f32_finite(&mut self) -> Result<f32, MnemosyneError> {
        let v = f32::from_le_bytes(self.read_slice(4)?.try_into().unwrap());
        if !v.is_finite() {
            return Err(MnemosyneError::NonFiniteValue);
        }
        Ok(v)
    }
}

/// Decode `MNM1` v1 (legacy auto-migrated to v2) or v2 into a brand-new validated `MemoryStore`.
/// Never mutates live state on error.
pub fn decode_memory_store(bytes: &[u8]) -> Result<MemoryStore, MnemosyneError> {
    if bytes.len() > MNEMOSYNE_MAX_BYTES {
        return Err(MnemosyneError::Oversized);
    }
    if bytes.len() < 4 + 2 + 4 {
        return Err(MnemosyneError::Truncated);
    }
    let body_end = bytes.len() - 4;
    let body = &bytes[..body_end];
    let expected_crc = u32::from_le_bytes(bytes[body_end..].try_into().unwrap());
    if crc32_ieee(body) != expected_crc {
        return Err(MnemosyneError::ChecksumMismatch);
    }
    let mut cur = Cursor { bytes: body, pos: 0 };
    if cur.read_slice(4)? != MNEMOSYNE_MAGIC {
        return Err(MnemosyneError::InvalidCodec);
    }
    let ver = cur.u16()?;
    if ver != MNEMOSYNE_CODEC_V1 && ver != MNEMOSYNE_CODEC_V2 {
        return Err(MnemosyneError::UnsupportedVersion);
    }
    let working_cap = cur.u32()? as usize;
    let spatial_cap = cur.u32()? as usize;
    let associative_cap = cur.u32()? as usize;
    let episodic_cap = cur.u32()? as usize;
    let social_cap = cur.u32()? as usize;
    let skill_cap = if ver == MNEMOSYNE_CODEC_V2 {
        cur.u32()? as usize
    } else {
        4 // Migration default from v1 -> v2
    };
    let max_agents = cur.u32()? as usize;
    let count = cur.u32()? as usize;
    if working_cap > 65_536
        || spatial_cap > 65_536
        || associative_cap > 65_536
        || episodic_cap > 65_536
        || social_cap > 65_536
        || skill_cap > 65_536
        || count > max_agents
        || max_agents > 1_000_000
    {
        return Err(MnemosyneError::Oversized);
    }
    let mut store = MemoryStore::new(MemoryBudgetConfig {
        working_cap,
        spatial_cap,
        associative_cap,
        episodic_cap,
        social_cap,
        skill_cap,
        max_agents,
    });
    for _ in 0..count {
        let owner = cur.u64()?;
        let mut mem = AgentMemory::new(owner);
        let wn = cur.u32()? as usize;
        if wn > working_cap { return Err(MnemosyneError::Oversized); }
        for _ in 0..wn {
            mem.working.push(WorkingEntry {
                tick: cur.u64()?,
                goal_id: cur.u16()?,
                priority: cur.u8()?,
                signal: cur.f32_finite()?,
            });
        }
        let sn = cur.u32()? as usize;
        if sn > spatial_cap { return Err(MnemosyneError::Oversized); }
        for _ in 0..sn {
            let cell_x = cur.i32()?;
            let cell_y = cur.i32()?;
            let tag_id = cur.u16()?;
            let confidence = cur.f32_finite()?;
            if !(0.0..=1.0).contains(&confidence) { return Err(MnemosyneError::OutOfRange); }
            mem.spatial.push(SpatialRecord {
                cell_x,
                cell_y,
                tag_id,
                confidence,
                observed_tick: cur.u64()?,
                expiry_tick: cur.u64()?,
                provenance: Provenance::from_u8(cur.u8()?).ok_or(MnemosyneError::InvalidCodec)?,
                priority: cur.u8()?,
            });
        }
        let an = cur.u32()? as usize;
        if an > associative_cap { return Err(MnemosyneError::Oversized); }
        for _ in 0..an {
            mem.associative.push(AssociationRecord {
                stimulus_id: cur.u16()?,
                action_id: cur.u16()?,
                mean_outcome: cur.f32_finite()?,
                count: cur.u32()?,
                last_tick: cur.u64()?,
                confidence: cur.f32_finite()?,
            });
        }
        let en = cur.u32()? as usize;
        if en > episodic_cap { return Err(MnemosyneError::Oversized); }
        for _ in 0..en {
            mem.episodic.push(EpisodeRecord {
                tick: cur.u64()?,
                kind_id: cur.u16()?,
                cell_x: cur.i32()?,
                cell_y: cur.i32()?,
                other_actor: cur.u64()?,
                valence: cur.f32_finite()?,
                significance: cur.u8()?,
            });
        }
        let son = cur.u32()? as usize;
        if son > social_cap { return Err(MnemosyneError::Oversized); }
        for _ in 0..son {
            let other_actor = cur.u64()?;
            let interactions = cur.u32()?;
            let positive = cur.u32()?;
            let negative = cur.u32()?;
            let trust = cur.f32_finite()?;
            if !(-1.0..=1.0).contains(&trust) { return Err(MnemosyneError::OutOfRange); }
            mem.social.push(SocialRecord {
                other_actor,
                interactions,
                positive,
                negative,
                trust,
                last_tick: cur.u64()?,
            });
        }
        if ver == MNEMOSYNE_CODEC_V2 {
            let skn = cur.u32()? as usize;
            if skn > skill_cap { return Err(MnemosyneError::Oversized); }
            for _ in 0..skn {
                let skill_id = cur.u16()?;
                let version = cur.u16()?;
                let proficiency = cur.f32_finite()?;
                if !(0.0..=1.0).contains(&proficiency) { return Err(MnemosyneError::OutOfRange); }
                mem.skills.push(SkillRecord {
                    skill_id,
                    version,
                    proficiency,
                    last_tick: cur.u64()?,
                });
            }
        }
        if store.agents.contains_key(&owner) {
            return Err(MnemosyneError::InvalidCodec);
        }
        store.agents.insert(owner, mem);
    }
    if cur.pos != body.len() {
        return Err(MnemosyneError::InvalidCodec);
    }
    Ok(store)
}

/// Staged transactional restore: replaces `target` ONLY after full validation succeeds.
pub fn restore_memory_store_transactional(target: &mut MemoryStore, bytes: &[u8]) -> Result<(), MnemosyneError> {
    let staged = decode_memory_store(bytes)?;
    *target = staged;
    Ok(())
}

/// Encode an `AgentBrainSnapshot` compactly (no raw pointers or transient slot indices).
pub fn encode_brain_snapshot(s: &AgentBrainSnapshot) -> Vec<u8> {
    let mut out = Vec::with_capacity(64 + (s.hidden_state.len() + s.weight_deltas.len()) * 4);
    out.extend_from_slice(b"BRN1");
    out.extend_from_slice(&s.version.to_le_bytes());
    out.extend_from_slice(&s.stable_agent_id.to_le_bytes());
    out.extend_from_slice(&s.template_tag.to_le_bytes());
    out.extend_from_slice(&s.template_fingerprint.to_le_bytes());
    out.push(s.mode as u8);
    out.extend_from_slice(&s.completed_steps.to_le_bytes());
    out.extend_from_slice(&s.last_reward.to_le_bytes());
    out.extend_from_slice(&s.last_selected_action.map(|v| v as u32).unwrap_or(u32::MAX).to_le_bytes());
    out.extend_from_slice(&s.last_executed_action.map(|v| v as u32).unwrap_or(u32::MAX).to_le_bytes());
    for vec in [&s.hidden_state, &s.weight_deltas, &s.eligibility_traces, &s.last_inputs, &s.last_outputs] {
        out.extend_from_slice(&(vec.len() as u32).to_le_bytes());
        for &v in vec {
            out.extend_from_slice(&v.to_le_bytes());
        }
    }
    // Additive BRN1 tail carrying learner baseline, cursor & last legal mask (backward compatible).
    out.extend_from_slice(&s.reward_baseline.to_le_bytes());
    out.push(u8::from(s.has_baseline));
    out.extend_from_slice(&(s.learn_cursor as u32).to_le_bytes());
    out.extend_from_slice(&(s.last_available_mask.len() as u32).to_le_bytes());
    for &b in &s.last_available_mask {
        out.push(u8::from(b));
    }
    out
}

pub fn decode_brain_snapshot(bytes: &[u8]) -> Result<AgentBrainSnapshot, MnemosyneError> {
    let mut cur = Cursor { bytes, pos: 0 };
    if cur.read_slice(4)? != b"BRN1" { return Err(MnemosyneError::InvalidCodec); }
    let version = cur.u16()?;
    let stable_agent_id = cur.u64()?;
    let template_tag = cur.u64()?;
    let template_fingerprint = cur.u64()?;
    let mode = crate::cortex::ControllerMode::from_u8(cur.u8()?).ok_or(MnemosyneError::InvalidCodec)?;
    let completed_steps = cur.u64()?;
    let last_reward = cur.f32_finite()?;
    let sel_raw = cur.u32()?;
    let exe_raw = cur.u32()?;
    let read_vec = |c: &mut Cursor<'_>, cap: usize| -> Result<Vec<f32>, MnemosyneError> {
        let len = c.u32()? as usize;
        if len > cap { return Err(MnemosyneError::Oversized); }
        let mut v = Vec::with_capacity(len);
        for _ in 0..len { v.push(c.f32_finite()?); }
        Ok(v)
    };
    let hidden_state = read_vec(&mut cur, 1024)?;
    let weight_deltas = read_vec(&mut cur, 16_384)?;
    let eligibility_traces = read_vec(&mut cur, 16_384)?;
    let last_inputs = read_vec(&mut cur, 1024)?;
    let last_outputs = read_vec(&mut cur, 1024)?;
    let (reward_baseline, has_baseline, learn_cursor, last_available_mask) = if cur.pos < bytes.len() {
        let rb = cur.f32_finite()?;
        let hb = cur.u8()? != 0;
        let lc = cur.u32()? as usize;
        let mlen = cur.u32()? as usize;
        if mlen > 1024 { return Err(MnemosyneError::Oversized); }
        let mut mask = Vec::with_capacity(mlen);
        for _ in 0..mlen {
            mask.push(cur.u8()? != 0);
        }
        (rb, hb, lc, mask)
    } else {
        (0.0, false, 0, vec![true; last_outputs.len()])
    };
    if cur.pos != bytes.len() { return Err(MnemosyneError::InvalidCodec); }
    Ok(AgentBrainSnapshot {
        version,
        stable_agent_id,
        template_tag,
        template_fingerprint,
        mode,
        completed_steps,
        hidden_state,
        weight_deltas,
        eligibility_traces,
        last_inputs,
        last_outputs,
        last_reward,
        last_selected_action: if sel_raw == u32::MAX { None } else { Some(sel_raw as usize) },
        last_executed_action: if exe_raw == u32::MAX { None } else { Some(exe_raw as usize) },
        reward_baseline,
        has_baseline,
        learn_cursor,
        last_available_mask,
    })
}

/// Encode a `Genome` for durable storage inside an `ENCP` checkpoint section.
pub fn encode_genome(g: &Genome) -> Vec<u8> {
    let mut out = Vec::with_capacity(64 + g.values.len() * 8);
    out.extend_from_slice(b"GEN1");
    out.extend_from_slice(&g.version.to_le_bytes());
    out.extend_from_slice(&g.schema_id.to_le_bytes());
    out.extend_from_slice(&g.schema_hash.to_le_bytes());
    out.extend_from_slice(&g.lineage_id.0.to_le_bytes());
    out.extend_from_slice(&g.parent_a.map(|p| p.0).unwrap_or(0).to_le_bytes());
    out.extend_from_slice(&g.parent_b.map(|p| p.0).unwrap_or(0).to_le_bytes());
    out.extend_from_slice(&g.generation.to_le_bytes());
    out.extend_from_slice(&(g.values.len() as u32).to_le_bytes());
    for v in &g.values {
        match *v {
            GeneValue::Numeric(f) => { out.push(0); out.extend_from_slice(&f.to_le_bytes()); }
            GeneValue::Categorical(c) => { out.push(1); out.extend_from_slice(&c.to_le_bytes()); }
        }
    }
    match g.neural {
        Some(n) => {
            out.push(1);
            out.extend_from_slice(&n.hidden_count.to_le_bytes());
            out.extend_from_slice(&n.avg_fan_in.to_le_bytes());
            out.push(u8::from(n.recurrent));
            out.extend_from_slice(&n.learning_rate.to_le_bytes());
            out.extend_from_slice(&n.trace_decay.to_le_bytes());
            out.extend_from_slice(&n.reward_sensitivity.to_le_bytes());
            out.extend_from_slice(&n.exploration_rate.to_le_bytes());
            out.extend_from_slice(&n.weight_seed.to_le_bytes());
        }
        None => out.push(0),
    }
    out
}

pub fn decode_genome(bytes: &[u8]) -> Result<Genome, MnemosyneError> {
    let mut cur = Cursor { bytes, pos: 0 };
    if cur.read_slice(4)? != b"GEN1" { return Err(MnemosyneError::InvalidCodec); }
    let version = cur.u16()?;
    let schema_id = cur.u64()?;
    let schema_hash = cur.u64()?;
    let lineage_id = crate::hereditas::LineageId(cur.u64()?);
    let pa = cur.u64()?;
    let pb = cur.u64()?;
    let generation = cur.u32()?;
    let vlen = cur.u32()? as usize;
    if vlen > crate::hereditas::MAX_GENES { return Err(MnemosyneError::Oversized); }
    let mut values = Vec::with_capacity(vlen);
    for _ in 0..vlen {
        match cur.u8()? {
            0 => values.push(GeneValue::Numeric(cur.f32_finite()?)),
            1 => values.push(GeneValue::Categorical(cur.u16()?)),
            _ => return Err(MnemosyneError::InvalidCodec),
        }
    }
    let neural = match cur.u8()? {
        0 => None,
        1 => Some(NeuralGenomeDescriptor {
            hidden_count: cur.u16()?,
            avg_fan_in: cur.u16()?,
            recurrent: cur.u8()? != 0,
            learning_rate: cur.f32_finite()?,
            trace_decay: cur.f32_finite()?,
            reward_sensitivity: cur.f32_finite()?,
            exploration_rate: cur.f32_finite()?,
            weight_seed: cur.u64()?,
        }),
        _ => return Err(MnemosyneError::InvalidCodec),
    };
    if cur.pos != bytes.len() { return Err(MnemosyneError::InvalidCodec); }
    Ok(Genome {
        version,
        schema_id,
        schema_hash,
        lineage_id,
        parent_a: if pa == 0 { None } else { Some(crate::hereditas::LineageId(pa)) },
        parent_b: if pb == 0 { None } else { Some(crate::hereditas::LineageId(pb)) },
        generation,
        values,
        neural,
    })
}

/// Encode lineage history records into a compact deterministic section.
pub fn encode_lineage(records: &[LineageRecord]) -> Vec<u8> {
    let mut out = Vec::with_capacity(4 + records.len() * 36);
    out.extend_from_slice(&(records.len() as u32).to_le_bytes());
    for r in records {
        out.extend_from_slice(&r.id.0.to_le_bytes());
        out.extend_from_slice(&r.parent_a.map(|p| p.0).unwrap_or(0).to_le_bytes());
        out.extend_from_slice(&r.parent_b.map(|p| p.0).unwrap_or(0).to_le_bytes());
        out.extend_from_slice(&r.generation.to_le_bytes());
        out.extend_from_slice(&r.birth_tick.to_le_bytes());
    }
    out
}

/// Package memory + brain snapshots + genomes into an `ENCP` v1 envelope.
pub fn pack_noosphere_checkpoint(
    world_seed: u64,
    checkpoint_tick: u64,
    memory: &MemoryStore,
    brains: &[AgentBrainSnapshot],
    genomes: &[Genome],
) -> Result<Vec<u8>, MnemosyneError> {
    let mem_bytes = encode_memory_store(memory)?;
    let mut brain_blobs: Vec<(u32, Vec<u8>)> = Vec::with_capacity(brains.len());
    for (i, b) in brains.iter().enumerate() {
        brain_blobs.push((i as u32, encode_brain_snapshot(b)));
    }
    let mut genome_blobs: Vec<(u32, Vec<u8>)> = Vec::with_capacity(genomes.len());
    for (i, g) in genomes.iter().enumerate() {
        genome_blobs.push((i as u32, encode_genome(g)));
    }
    let mut sections = Vec::with_capacity(1 + brain_blobs.len() + genome_blobs.len());
    sections.push(noosphere_checkpoint::Section {
        key: noosphere_checkpoint::SectionKey { kind: SECTION_KIND_AGENT_MEMORY, shard: 0 },
        bytes: &mem_bytes,
    });
    for (shard, b) in &brain_blobs {
        sections.push(noosphere_checkpoint::Section {
            key: noosphere_checkpoint::SectionKey { kind: SECTION_KIND_BRAIN_SNAPSHOT, shard: *shard },
            bytes: b,
        });
    }
    for (shard, g) in &genome_blobs {
        sections.push(noosphere_checkpoint::Section {
            key: noosphere_checkpoint::SectionKey { kind: SECTION_KIND_GENOME, shard: *shard },
            bytes: g,
        });
    }
    let header = noosphere_checkpoint::Header {
        schema: ENCP_SCHEMA_NOOSPHERE,
        world_seed,
        checkpoint_tick,
    };
    noosphere_checkpoint::encode(header, &sections, &[], noosphere_checkpoint::Limits::HARD)
        .map_err(|_| MnemosyneError::CheckpointError)
}

/// Cross-platform atomic checkpoint file replacement: unique temp file in same dir
/// (`create_new`), `sync_all`, and atomic rename. Never deletes the live destination file on failure.
pub fn write_checkpoint_atomic(path: &Path, bytes: &[u8]) -> io::Result<()> {
    use std::sync::atomic::{AtomicU64, Ordering};
    static SEQ: AtomicU64 = AtomicU64::new(0);
    let parent = path.parent().unwrap_or_else(|| Path::new("."));
    let file_name = path
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("checkpoint.encp");
    let seq = SEQ.fetch_add(1, Ordering::Relaxed);
    let tmp_path = parent.join(format!(".{file_name}.{}.{seq}.tmp", std::process::id()));
    let mut file = fs::OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(&tmp_path)?;
    if let Err(e) = file.write_all(bytes).and_then(|_| file.sync_all()) {
        drop(file);
        let _ = fs::remove_file(&tmp_path);
        return Err(e);
    }
    drop(file);
    match fs::rename(&tmp_path, path) {
        Ok(()) => Ok(()),
        Err(e) => {
            let _ = fs::remove_file(&tmp_path);
            Err(e)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn deterministic_eviction_associations_and_privacy() {
        let budget = MemoryBudgetConfig {
            working_cap: 2,
            spatial_cap: 2,
            associative_cap: 2,
            episodic_cap: 2,
            social_cap: 2,
            skill_cap: 2,
            max_agents: 16,
        };
        let mut s = MemoryStore::new(budget);
        s.record_spatial(1, SpatialRecord {
            cell_x: 1, cell_y: 2, tag_id: 10, confidence: 0.5,
            observed_tick: 1, expiry_tick: 100, provenance: Provenance::ObservedFact, priority: 1,
        }).unwrap();
        s.record_spatial(1, SpatialRecord {
            cell_x: 3, cell_y: 4, tag_id: 11, confidence: 0.9,
            observed_tick: 2, expiry_tick: 100, provenance: Provenance::ObservedFact, priority: 5,
        }).unwrap();
        // Third record must deterministically evict priority 1 (tag 10), keeping priority 5 (tag 11).
        s.record_spatial(1, SpatialRecord {
            cell_x: 5, cell_y: 6, tag_id: 12, confidence: 0.8,
            observed_tick: 3, expiry_tick: 100, provenance: Provenance::InferredEstimate, priority: 3,
        }).unwrap();
        let mem1 = s.read_owned(1, 1).unwrap();
        assert_eq!(mem1.spatial.len(), 2);
        assert!(mem1.spatial.iter().any(|r| r.tag_id == 11));
        assert!(mem1.spatial.iter().any(|r| r.tag_id == 12));

        // Privacy boundary: Agent 2 cannot read Agent 1's memory.
        assert_eq!(s.read_owned(2, 1).unwrap_err(), MnemosyneError::PrivacyDenied);

        // Social transfer respects range check.
        assert!(!s.transfer_spatial_if_in_range(1, 2, (0, 0), (100, 100), 5, 11, 4).unwrap());
        assert!(s.transfer_spatial_if_in_range(1, 2, (0, 0), (3, 4), 5, 11, 4).unwrap());
        assert_eq!(s.read_owned(2, 2).unwrap().spatial[0].provenance, Provenance::SocialReport);

        // Contrasting associations diverge cleanly.
        s.reinforce_association(1, 7, 0, 1.0, 5).unwrap();
        s.reinforce_association(2, 7, 0, -1.0, 5).unwrap();
        assert!(s.read_owned(1, 1).unwrap().associative[0].mean_outcome > 0.0);
        assert!(s.read_owned(2, 2).unwrap().associative[0].mean_outcome < 0.0);
    }

    #[test]
    fn codec_roundtrip_corrupt_rejection_and_atomic_file_commit() {
        let mut s = MemoryStore::new(MemoryBudgetConfig::default());
        s.push_working(10, WorkingEntry { tick: 5, goal_id: 3, priority: 4, signal: 0.7 }).unwrap();
        s.set_skill(10, SkillRecord { skill_id: 2, version: 1, proficiency: 0.65, last_tick: 5 }).unwrap();
        s.record_social_interaction(10, 20, true, 5).unwrap();
        s.record_episode(10, EpisodeRecord {
            tick: 5, kind_id: 1, cell_x: 10, cell_y: 20, other_actor: 20, valence: 0.8, significance: 9,
        }).unwrap();
        let raw = encode_memory_store(&s).unwrap();
        let decoded = decode_memory_store(&raw).unwrap();
        assert_eq!(s.state_hash(), decoded.state_hash());

        // Transactional restore refuses truncated/corrupt input without mutating live store.
        let mut live = MemoryStore::new(MemoryBudgetConfig::default());
        live.push_working(99, WorkingEntry { tick: 1, goal_id: 1, priority: 1, signal: 0.1 }).unwrap();
        let before_hash = live.state_hash();
        let mut bad = raw.clone();
        bad[0] ^= 0xFF;
        assert_eq!(restore_memory_store_transactional(&mut live, &bad), Err(MnemosyneError::ChecksumMismatch));
        assert_eq!(restore_memory_store_transactional(&mut live, &raw[..10]), Err(MnemosyneError::ChecksumMismatch));
        assert_eq!(restore_memory_store_transactional(&mut live, &raw[..4]), Err(MnemosyneError::Truncated));
        assert_eq!(live.state_hash(), before_hash);

        // Atomic write & cold reopen test.
        let dir = std::env::temp_dir().join(format!("eidolith_mnm_test_{}", std::process::id()));
        let _ = fs::create_dir_all(&dir);
        let path = dir.join("world.encp");
        let packed = pack_noosphere_checkpoint(42, 5, &s, &[], &[]).unwrap();
        write_checkpoint_atomic(&path, &packed).unwrap();
        let reopened = fs::read(&path).unwrap();
        let ck = noosphere_checkpoint::Checkpoint::open(
            &reopened, ENCP_SCHEMA_NOOSPHERE, noosphere_checkpoint::Limits::HARD,
        ).unwrap();
        assert_eq!(ck.header().checkpoint_tick, 5);
        let _ = fs::remove_dir_all(&dir);
    }
}
