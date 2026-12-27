//! CORTEX — Native adaptive neural computation runtime for EIDOLITH v0.5.0 NOOSPHERE.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external dependencies, MSRV 1.70+.
//!
//! Design highlights:
//! - Separates immutable shared network templates (`TemplateHandle`) from contiguous
//!   per-agent mutable state slabs (`weight_deltas`, `activations`, `recurrent_state`,
//!   `eligibility_traces`, `scratch`).
//! - Supports both `TopologyKind::Dense` and `TopologyKind::SparseCsr` with bit-identical
//!   accumulation order for equivalent edge sets.
//! - Uses generation-checked handles tagged with `world_id` so stale or cross-world handles
//!   are rejected explicitly.
//! - Explicit ordered `f32` accumulation with finite-input validation, bounded activation
//!   saturation, and zero silent NaN propagation.
//! - Bounded three-factor reward-modulated Hebbian eligibility-trace learning (distinct from
//!   `noosphere_learning::PolicyOverlay`, which is a tabular integer output-bias overlay).
//! - Explicit 6-stage lifecycle:
//!   `observe_snapshot` -> `infer_single` / `infer_batch` -> `propose_action` ->
//!   host validation/commit -> `record_outcome` -> `apply_learning_budgeted`.

use std::fmt;

/// Format version for CORTEX descriptors and snapshots.
pub const CORTEX_FORMAT_VERSION: u16 = 1;
/// Hard safety caps to guarantee bounded memory and deterministic execution.
pub const MAX_INPUTS: usize = 128;
pub const MAX_HIDDEN: usize = 512;
pub const MAX_OUTPUTS: usize = 64;
pub const MAX_EDGES: usize = 8_192;
pub const MAX_ABS_WEIGHT: f32 = 8.0;
pub const MAX_ABS_BIAS: f32 = 8.0;
pub const MAX_ABS_INPUT: f32 = 16.0;
pub const MAX_ABS_REWARD: f32 = 1.0;

/// Supported bounded activation functions.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum ActivationKind {
    Tanh = 0,
    Relu = 1,
    HardTanh = 2,
    Sigmoid = 3,
    ClampedLinear = 4,
}

impl ActivationKind {
    pub fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::Tanh),
            1 => Some(Self::Relu),
            2 => Some(Self::HardTanh),
            3 => Some(Self::Sigmoid),
            4 => Some(Self::ClampedLinear),
            _ => None,
        }
    }

    #[inline]
    pub fn apply(self, x: f32) -> f32 {
        let clamped = x.clamp(-16.0, 16.0);
        match self {
            Self::Tanh => clamped.tanh(),
            Self::Relu => clamped.max(0.0).min(1.0),
            Self::HardTanh => clamped.clamp(-1.0, 1.0),
            Self::Sigmoid => 1.0 / (1.0 + (-clamped).exp()),
            Self::ClampedLinear => clamped.clamp(-1.0, 1.0),
        }
    }
}

/// Network storage topology.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum TopologyKind {
    Dense = 0,
    SparseCsr = 1,
}

impl TopologyKind {
    pub fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::Dense),
            1 => Some(Self::SparseCsr),
            _ => None,
        }
    }
}

/// Per-agent execution mode.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum ControllerMode {
    /// Normal inference, recurrent state update, and eligibility-trace learning.
    ActiveLearning = 0,
    /// Inference and recurrent state update, weights frozen.
    FrozenInference = 1,
    /// Read-only evaluation: outputs produced, no recurrent or weight mutation.
    Evaluation = 2,
    /// Controller paused; returns host fallback policy without touching state.
    Paused = 3,
}

impl ControllerMode {
    pub fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::ActiveLearning),
            1 => Some(Self::FrozenInference),
            2 => Some(Self::Evaluation),
            3 => Some(Self::Paused),
            _ => None,
        }
    }
}

/// Safe fallback action used for untrained/paused controllers or rejected proposals.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FallbackPolicy {
    FixedAction(usize),
    FirstAvailable,
}

/// Directed weighted edge used in sparse CSR construction and inspection.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct DirectedEdge {
    pub src: u16,
    pub dst: u16,
    pub weight: f32,
}

/// Bounded three-factor reward-modulated Hebbian eligibility-trace configuration.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct LearningConfig {
    pub learning_rate: f32,
    pub trace_decay: f32,
    pub weight_decay: f32,
    pub max_weight_delta: f32,
    pub max_updates_per_tick: usize,
    pub min_reward_deadzone: f32,
}

impl Default for LearningConfig {
    fn default() -> Self {
        Self {
            learning_rate: 0.05,
            trace_decay: 0.80,
            weight_decay: 0.001,
            max_weight_delta: 2.0,
            max_updates_per_tick: 1024,
            min_reward_deadzone: 0.0,
        }
    }
}

impl LearningConfig {
    pub fn validate(&self) -> Result<(), CortexError> {
        if !self.learning_rate.is_finite()
            || !(0.0..=1.0).contains(&self.learning_rate)
            || !self.trace_decay.is_finite()
            || !(0.0..=1.0).contains(&self.trace_decay)
            || !self.weight_decay.is_finite()
            || !(0.0..=0.5).contains(&self.weight_decay)
            || !self.max_weight_delta.is_finite()
            || !(0.0..=MAX_ABS_WEIGHT).contains(&self.max_weight_delta)
            || !self.min_reward_deadzone.is_finite()
            || !(0.0..=1.0).contains(&self.min_reward_deadzone)
        {
            return Err(CortexError::InvalidLearningConfig);
        }
        Ok(())
    }
}

/// Errors returned by CORTEX validation, handle checks, and execution.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CortexError {
    UnsupportedVersion,
    InvalidDimensions,
    EdgeBudgetExceeded,
    NonFiniteValue,
    ValueOutOfRange,
    InvalidSparseTopology,
    InvalidLearningConfig,
    StaleHandle,
    WrongWorldHandle,
    CapacityExceeded,
    InputLengthMismatch,
    OutputLengthMismatch,
    NoAvailableAction,
    InvalidFallbackAction,
    MissingObservation,
    PendingOutcomeExists,
    NoPendingOutcome,
    CorruptState,
}

impl fmt::Display for CortexError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{:?}", self)
    }
}

impl std::error::Error for CortexError {}

/// Validated, immutable network descriptor shared by any number of agents.
#[derive(Debug, Clone, PartialEq)]
pub struct NetworkDescriptor {
    pub version: u16,
    pub template_tag: u64,
    pub input_count: usize,
    pub hidden_count: usize,
    pub output_count: usize,
    pub topology: TopologyKind,
    pub hidden_activation: ActivationKind,
    pub output_activation: ActivationKind,
    pub recurrent: bool,
    /// Edges from input[0..I] -> hidden[0..H], sorted by (dst, src).
    pub ih_edges: Vec<DirectedEdge>,
    /// Optional recurrent edges hidden[0..H] -> hidden[0..H], sorted by (dst, src).
    pub hh_edges: Vec<DirectedEdge>,
    /// Edges from hidden[0..H] -> output[0..O], sorted by (dst, src).
    pub ho_edges: Vec<DirectedEdge>,
    pub hidden_bias: Vec<f32>,
    pub output_bias: Vec<f32>,
    pub default_learning: LearningConfig,
}

impl NetworkDescriptor {
    /// Total computational neurons (hidden + output; distinct from biological neurons).
    pub fn neuron_count(&self) -> usize {
        self.hidden_count + self.output_count
    }

    /// Total directed weighted edges.
    pub fn edge_count(&self) -> usize {
        self.ih_edges.len() + self.hh_edges.len() + self.ho_edges.len()
    }

    /// Total trainable scalar parameters (all edges + hidden & output biases).
    pub fn trainable_param_count(&self) -> usize {
        self.edge_count() + self.hidden_bias.len() + self.output_bias.len()
    }

    /// Approximate multiply-accumulate ops per forward step.
    pub fn estimated_mac_ops(&self) -> usize {
        self.edge_count()
    }

    /// Build a fully-connected deterministic dense descriptor seeded with SplitMix64.
    pub fn dense_seeded(
        template_tag: u64,
        input_count: usize,
        hidden_count: usize,
        output_count: usize,
        recurrent: bool,
        hidden_activation: ActivationKind,
        output_activation: ActivationKind,
        seed: u64,
        weight_scale: f32,
    ) -> Result<Self, CortexError> {
        if input_count == 0
            || hidden_count == 0
            || output_count == 0
            || input_count > MAX_INPUTS
            || hidden_count > MAX_HIDDEN
            || output_count > MAX_OUTPUTS
        {
            return Err(CortexError::InvalidDimensions);
        }
        if !weight_scale.is_finite() || !(0.0..=MAX_ABS_WEIGHT).contains(&weight_scale) {
            return Err(CortexError::ValueOutOfRange);
        }
        let ih_count = input_count
            .checked_mul(hidden_count)
            .ok_or(CortexError::EdgeBudgetExceeded)?;
        let hh_count = if recurrent {
            hidden_count
                .checked_mul(hidden_count)
                .ok_or(CortexError::EdgeBudgetExceeded)?
        } else {
            0
        };
        let ho_count = hidden_count
            .checked_mul(output_count)
            .ok_or(CortexError::EdgeBudgetExceeded)?;
        let total = ih_count
            .checked_add(hh_count)
            .and_then(|v| v.checked_add(ho_count))
            .ok_or(CortexError::EdgeBudgetExceeded)?;
        if total > MAX_EDGES {
            return Err(CortexError::EdgeBudgetExceeded);
        }

        let mut rng = SplitMix64::new(seed ^ template_tag.rotate_left(17));
        let mut ih_edges = Vec::with_capacity(ih_count);
        for dst in 0..hidden_count {
            for src in 0..input_count {
                ih_edges.push(DirectedEdge {
                    src: src as u16,
                    dst: dst as u16,
                    weight: rng.next_signed_f32() * weight_scale,
                });
            }
        }
        let mut hh_edges = Vec::with_capacity(hh_count);
        if recurrent {
            for dst in 0..hidden_count {
                for src in 0..hidden_count {
                    hh_edges.push(DirectedEdge {
                        src: src as u16,
                        dst: dst as u16,
                        weight: rng.next_signed_f32() * (weight_scale * 0.5),
                    });
                }
            }
        }
        let mut ho_edges = Vec::with_capacity(ho_count);
        for dst in 0..output_count {
            for src in 0..hidden_count {
                ho_edges.push(DirectedEdge {
                    src: src as u16,
                    dst: dst as u16,
                    weight: rng.next_signed_f32() * weight_scale,
                });
            }
        }
        let desc = Self {
            version: CORTEX_FORMAT_VERSION,
            template_tag,
            input_count,
            hidden_count,
            output_count,
            topology: TopologyKind::Dense,
            hidden_activation,
            output_activation,
            recurrent,
            ih_edges,
            hh_edges,
            ho_edges,
            hidden_bias: vec![0.0; hidden_count],
            output_bias: vec![0.0; output_count],
            default_learning: LearningConfig::default(),
        };
        desc.validate()?;
        Ok(desc)
    }

    /// Build a bounded sparse CSR descriptor with target average incoming fan-in per neuron.
    pub fn sparse_seeded(
        template_tag: u64,
        input_count: usize,
        hidden_count: usize,
        output_count: usize,
        avg_fan_in: usize,
        recurrent: bool,
        hidden_activation: ActivationKind,
        output_activation: ActivationKind,
        seed: u64,
        weight_scale: f32,
    ) -> Result<Self, CortexError> {
        if input_count == 0
            || hidden_count == 0
            || output_count == 0
            || avg_fan_in == 0
            || input_count > MAX_INPUTS
            || hidden_count > MAX_HIDDEN
            || output_count > MAX_OUTPUTS
        {
            return Err(CortexError::InvalidDimensions);
        }
        if !weight_scale.is_finite() || !(0.0..=MAX_ABS_WEIGHT).contains(&weight_scale) {
            return Err(CortexError::ValueOutOfRange);
        }
        let mut rng = SplitMix64::new(seed ^ 0xC097_E300_0000_0001 ^ template_tag);
        let ih_per = avg_fan_in.min(input_count);
        let hh_per = if recurrent {
            (avg_fan_in / 2).max(1).min(hidden_count)
        } else {
            0
        };
        let ho_per = avg_fan_in.min(hidden_count);
        let est = hidden_count
            .checked_mul(ih_per.saturating_add(hh_per))
            .and_then(|v| v.checked_add(output_count.checked_mul(ho_per)?))
            .ok_or(CortexError::EdgeBudgetExceeded)?;
        if est > MAX_EDGES {
            return Err(CortexError::EdgeBudgetExceeded);
        }

        let ih_edges = sample_unique_fan_in(hidden_count, input_count, ih_per, weight_scale, &mut rng);
        let hh_edges = if recurrent {
            sample_unique_fan_in(hidden_count, hidden_count, hh_per, weight_scale * 0.5, &mut rng)
        } else {
            Vec::new()
        };
        let ho_edges = sample_unique_fan_in(output_count, hidden_count, ho_per, weight_scale, &mut rng);

        let desc = Self {
            version: CORTEX_FORMAT_VERSION,
            template_tag,
            input_count,
            hidden_count,
            output_count,
            topology: TopologyKind::SparseCsr,
            hidden_activation,
            output_activation,
            recurrent,
            ih_edges,
            hh_edges,
            ho_edges,
            hidden_bias: vec![0.0; hidden_count],
            output_bias: vec![0.0; output_count],
            default_learning: LearningConfig::default(),
        };
        desc.validate()?;
        Ok(desc)
    }

    /// Build an equivalent `SparseCsr` descriptor from a `Dense` descriptor (zero-epsilon parity).
    pub fn to_sparse_equivalent(&self) -> Result<Self, CortexError> {
        self.validate()?;
        let mut clone = self.clone();
        clone.topology = TopologyKind::SparseCsr;
        Ok(clone)
    }

    /// Validate version, dimensions, edge ordering/uniqueness, finiteness, and bounds.
    pub fn validate(&self) -> Result<(), CortexError> {
        if self.version != CORTEX_FORMAT_VERSION {
            return Err(CortexError::UnsupportedVersion);
        }
        if self.template_tag == 0 {
            return Err(CortexError::InvalidDimensions);
        }
        if self.input_count == 0
            || self.hidden_count == 0
            || self.output_count == 0
            || self.input_count > MAX_INPUTS
            || self.hidden_count > MAX_HIDDEN
            || self.output_count > MAX_OUTPUTS
        {
            return Err(CortexError::InvalidDimensions);
        }
        if self.hidden_bias.len() != self.hidden_count
            || self.output_bias.len() != self.output_count
        {
            return Err(CortexError::InvalidDimensions);
        }
        let total = self
            .ih_edges
            .len()
            .checked_add(self.hh_edges.len())
            .and_then(|v| v.checked_add(self.ho_edges.len()))
            .ok_or(CortexError::EdgeBudgetExceeded)?;
        if total > MAX_EDGES {
            return Err(CortexError::EdgeBudgetExceeded);
        }
        if !self.recurrent && !self.hh_edges.is_empty() {
            return Err(CortexError::InvalidSparseTopology);
        }
        validate_edges(&self.ih_edges, self.input_count, self.hidden_count)?;
        validate_edges(&self.hh_edges, self.hidden_count, self.hidden_count)?;
        validate_edges(&self.ho_edges, self.hidden_count, self.output_count)?;
        if self.topology == TopologyKind::Dense {
            let expected_ih = self
                .input_count
                .checked_mul(self.hidden_count)
                .ok_or(CortexError::EdgeBudgetExceeded)?;
            let expected_hh = if self.recurrent {
                self.hidden_count
                    .checked_mul(self.hidden_count)
                    .ok_or(CortexError::EdgeBudgetExceeded)?
            } else {
                0
            };
            let expected_ho = self
                .hidden_count
                .checked_mul(self.output_count)
                .ok_or(CortexError::EdgeBudgetExceeded)?;
            if self.ih_edges.len() != expected_ih
                || self.hh_edges.len() != expected_hh
                || self.ho_edges.len() != expected_ho
            {
                return Err(CortexError::InvalidSparseTopology);
            }
        }
        for &b in self.hidden_bias.iter().chain(self.output_bias.iter()) {
            if !b.is_finite() {
                return Err(CortexError::NonFiniteValue);
            }
            if b.abs() > MAX_ABS_BIAS {
                return Err(CortexError::ValueOutOfRange);
            }
        }
        self.default_learning.validate()?;
        Ok(())
    }
}

fn validate_edges(
    edges: &[DirectedEdge],
    src_count: usize,
    dst_count: usize,
) -> Result<(), CortexError> {
    let mut prev: Option<(u16, u16)> = None;
    for e in edges {
        if usize::from(e.src) >= src_count || usize::from(e.dst) >= dst_count {
            return Err(CortexError::InvalidSparseTopology);
        }
        if !e.weight.is_finite() {
            return Err(CortexError::NonFiniteValue);
        }
        if e.weight.abs() > MAX_ABS_WEIGHT {
            return Err(CortexError::ValueOutOfRange);
        }
        let key = (e.dst, e.src);
        if let Some(p) = prev {
            if key <= p {
                return Err(CortexError::InvalidSparseTopology);
            }
        }
        prev = Some(key);
    }
    Ok(())
}

fn sample_unique_fan_in(
    dst_count: usize,
    src_count: usize,
    fan_in: usize,
    weight_scale: f32,
    rng: &mut SplitMix64,
) -> Vec<DirectedEdge> {
    let mut edges = Vec::with_capacity(dst_count * fan_in);
    let mut chosen = Vec::with_capacity(fan_in);
    for dst in 0..dst_count {
        chosen.clear();
        let stride = 1 + ((rng.next_u64() as usize) % src_count.max(1));
        let start = (rng.next_u64() as usize) % src_count.max(1);
        for k in 0..src_count {
            if chosen.len() == fan_in {
                break;
            }
            let cand = (start + k.wrapping_mul(stride)) % src_count;
            if !chosen.contains(&cand) {
                chosen.push(cand);
            }
        }
        if chosen.len() < fan_in {
            for cand in 0..src_count {
                if chosen.len() == fan_in {
                    break;
                }
                if !chosen.contains(&cand) {
                    chosen.push(cand);
                }
            }
        }
        chosen.sort_unstable();
        for &src in &chosen {
            edges.push(DirectedEdge {
                src: src as u16,
                dst: dst as u16,
                weight: rng.next_signed_f32() * weight_scale,
            });
        }
    }
    edges
}

/// Generation-checked template handle bound to a specific `CortexRuntime`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub struct TemplateHandle {
    pub world_id: u64,
    pub index: u32,
    pub generation: u32,
}

/// Generation-checked agent controller handle bound to a specific `CortexRuntime`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub struct AgentHandle {
    pub world_id: u64,
    pub index: u32,
    pub generation: u32,
}

/// Compiled immutable CSR representation stored once per shared template.
#[derive(Debug, Clone)]
pub struct CompiledTemplate {
    pub tag: u64,
    pub input_count: usize,
    pub hidden_count: usize,
    pub output_count: usize,
    pub topology: TopologyKind,
    pub hidden_activation: ActivationKind,
    pub output_activation: ActivationKind,
    pub recurrent: bool,
    pub default_learning: LearningConfig,
    /// Flat CSR row pointers & edge arrays for IH, HH, HO.
    pub ih_row_ptr: Vec<u32>,
    pub ih_src: Vec<u16>,
    pub ih_base_w: Vec<f32>,
    pub hh_row_ptr: Vec<u32>,
    pub hh_src: Vec<u16>,
    pub hh_base_w: Vec<f32>,
    pub ho_row_ptr: Vec<u32>,
    pub ho_src: Vec<u16>,
    pub ho_base_w: Vec<f32>,
    pub hidden_bias: Vec<f32>,
    pub output_bias: Vec<f32>,
    pub edge_count: usize,
    pub param_count: usize,
}

impl CompiledTemplate {
    fn from_descriptor(d: &NetworkDescriptor) -> Result<Self, CortexError> {
        d.validate()?;
        let (ih_row_ptr, ih_src, ih_base_w) = build_csr(d.hidden_count, &d.ih_edges);
        let (hh_row_ptr, hh_src, hh_base_w) = build_csr(d.hidden_count, &d.hh_edges);
        let (ho_row_ptr, ho_src, ho_base_w) = build_csr(d.output_count, &d.ho_edges);
        let edge_count = ih_base_w.len() + hh_base_w.len() + ho_base_w.len();
        let param_count = edge_count + d.hidden_bias.len() + d.output_bias.len();
        Ok(Self {
            tag: d.template_tag,
            input_count: d.input_count,
            hidden_count: d.hidden_count,
            output_count: d.output_count,
            topology: d.topology,
            hidden_activation: d.hidden_activation,
            output_activation: d.output_activation,
            recurrent: d.recurrent,
            default_learning: d.default_learning,
            ih_row_ptr,
            ih_src,
            ih_base_w,
            hh_row_ptr,
            hh_src,
            hh_base_w,
            ho_row_ptr,
            ho_src,
            ho_base_w,
            hidden_bias: d.hidden_bias.clone(),
            output_bias: d.output_bias.clone(),
            edge_count,
            param_count,
        })
    }

    /// Bytes occupied by the immutable shared template.
    pub fn memory_bytes(&self) -> usize {
        (self.ih_row_ptr.len() + self.hh_row_ptr.len() + self.ho_row_ptr.len()) * 4
            + (self.ih_src.len() + self.hh_src.len() + self.ho_src.len()) * 2
            + (self.ih_base_w.len()
                + self.hh_base_w.len()
                + self.ho_base_w.len()
                + self.hidden_bias.len()
                + self.output_bias.len())
                * 4
    }

    /// Deterministic FNV-1a hash of the template's topology and base parameters.
    pub fn fingerprint(&self) -> u64 {
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fn mix(h: &mut u64, bytes: &[u8]) {
            for &b in bytes {
                *h ^= u64::from(b);
                *h = h.wrapping_mul(0x100_0000_01b3);
            }
        }
        mix(&mut h, &self.tag.to_le_bytes());
        mix(&mut h, &(self.input_count as u32).to_le_bytes());
        mix(&mut h, &(self.hidden_count as u32).to_le_bytes());
        mix(&mut h, &(self.output_count as u32).to_le_bytes());
        mix(&mut h, &[self.hidden_activation as u8, self.output_activation as u8, u8::from(self.recurrent)]);
        for &w in self.ih_base_w.iter().chain(&self.hh_base_w).chain(&self.ho_base_w) {
            mix(&mut h, &w.to_bits().to_le_bytes());
        }
        for &b in self.hidden_bias.iter().chain(&self.output_bias) {
            mix(&mut h, &b.to_bits().to_le_bytes());
        }
        h
    }
}

fn build_csr(dst_count: usize, edges: &[DirectedEdge]) -> (Vec<u32>, Vec<u16>, Vec<f32>) {
    let mut row_ptr = vec![0u32; dst_count + 1];
    let mut src = Vec::with_capacity(edges.len());
    let mut weights = Vec::with_capacity(edges.len());
    for e in edges {
        row_ptr[usize::from(e.dst) + 1] += 1;
        src.push(e.src);
        weights.push(e.weight);
    }
    for i in 0..dst_count {
        row_ptr[i + 1] += row_ptr[i];
    }
    (row_ptr, src, weights)
}

/// Output of one inference call. Distinct from host-committed execution.
#[derive(Debug, Clone, PartialEq)]
pub struct ActionProposal {
    pub agent: AgentHandle,
    pub tick: u64,
    pub scores: Vec<f32>,
    pub selected_action: usize,
    pub used_fallback: bool,
}

/// Summary of one bounded learning update.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct LearningUpdateStats {
    pub tick: u64,
    pub reward: f32,
    pub weights_updated: u32,
    pub max_abs_delta: f32,
    pub total_l1_delta: f32,
}

/// Portable, validated snapshot of one agent's mutable neural state (zero pointers/indices).
#[derive(Debug, Clone, PartialEq)]
pub struct AgentBrainSnapshot {
    pub version: u16,
    pub stable_agent_id: u64,
    pub template_tag: u64,
    pub template_fingerprint: u64,
    pub mode: ControllerMode,
    pub completed_steps: u64,
    pub hidden_state: Vec<f32>,
    pub weight_deltas: Vec<f32>,
    pub eligibility_traces: Vec<f32>,
    pub last_inputs: Vec<f32>,
    pub last_outputs: Vec<f32>,
    pub last_reward: f32,
    pub last_selected_action: Option<usize>,
    pub last_executed_action: Option<usize>,
    pub reward_baseline: f32,
    pub has_baseline: bool,
    pub learn_cursor: usize,
    pub last_available_mask: Vec<bool>,
}

/// Per-agent slot holding mutable state separately from the shared immutable template.
#[derive(Debug, Clone)]
struct AgentSlot {
    generation: u32,
    alive: bool,
    stable_id: u64,
    template_idx: usize,
    template_gen: u32,
    mode: ControllerMode,
    fallback: FallbackPolicy,
    learning: LearningConfig,
    completed_steps: u64,
    /// Per-agent observation buffer (`len == I`).
    obs_buf: Vec<f32>,
    has_observation: bool,
    /// Per-agent hidden activation & recurrent state (`len == H`).
    hidden_state: Vec<f32>,
    prev_hidden_state: Vec<f32>,
    /// Per-agent output scores (`len == O`).
    out_buf: Vec<f32>,
    /// Last legal action mask passed during inference (`len == O`).
    last_available_mask: Vec<bool>,
    /// Running reward baseline for variance-reduced advantage updates.
    reward_baseline: f32,
    has_baseline: bool,
    /// Mutable per-agent weight delta slab (`len == edge_count`, ordered IH | HH | HO).
    /// Empty when created in `no_plasticity` frozen-only mode to save memory at massive scale.
    weight_deltas: Vec<f32>,
    /// Sparse-updated eligibility trace slab (`len == edge_count`, empty when frozen-only).
    eligibility: Vec<f32>,
    /// Pending executed action waiting for reward outcome.
    pending_action: Option<usize>,
    pending_tick: u64,
    last_reward: f32,
    last_selected: Option<usize>,
    last_executed: Option<usize>,
    last_update_stats: Option<LearningUpdateStats>,
    /// Cursor for budgeted learning updates across edges.
    learn_cursor: usize,
}

impl AgentSlot {
    fn memory_bytes(&self) -> usize {
        (self.obs_buf.len()
            + self.hidden_state.len()
            + self.prev_hidden_state.len()
            + self.out_buf.len()
            + self.weight_deltas.len()
            + self.eligibility.len())
            * 4
            + std::mem::size_of::<Self>()
    }
}

#[derive(Debug)]
struct TemplateSlot {
    generation: u32,
    template: Option<CompiledTemplate>,
}

/// Authoritative runtime owning shared immutable templates and per-agent neural state slabs.
pub struct CortexRuntime {
    world_id: u64,
    templates: Vec<TemplateSlot>,
    agents: Vec<AgentSlot>,
    free_agents: Vec<u32>,
    max_agents: usize,
    live_agent_count: usize,
    /// Reusable scratch buffer for hidden-layer next activations during single-thread inference.
    hidden_scratch: Vec<f32>,
}

impl CortexRuntime {
    pub fn new(world_id: u64, max_agents: usize) -> Self {
        Self {
            world_id,
            templates: Vec::new(),
            agents: Vec::new(),
            free_agents: Vec::new(),
            max_agents: max_agents.max(1),
            live_agent_count: 0,
            hidden_scratch: Vec::with_capacity(MAX_HIDDEN),
        }
    }

    pub fn world_id(&self) -> u64 {
        self.world_id
    }

    pub fn live_agents(&self) -> usize {
        self.live_agent_count
    }

    pub fn max_agents(&self) -> usize {
        self.max_agents
    }

    /// Total heap memory tracked by this runtime (templates + per-agent mutable slabs + scratch).
    pub fn tracked_memory_bytes(&self) -> usize {
        let tmpl_bytes: usize = self
            .templates
            .iter()
            .filter_map(|s| s.template.as_ref())
            .map(|t| t.memory_bytes())
            .sum();
        let agent_bytes: usize = self
            .agents
            .iter()
            .filter(|a| a.alive)
            .map(|a| a.memory_bytes())
            .sum();
        tmpl_bytes + agent_bytes + self.hidden_scratch.capacity() * 4
    }

    pub fn register_template(&mut self, desc: &NetworkDescriptor) -> Result<TemplateHandle, CortexError> {
        let compiled = CompiledTemplate::from_descriptor(desc)?;
        let idx = self.templates.len();
        let gen = 1u32;
        self.templates.push(TemplateSlot {
            generation: gen,
            template: Some(compiled),
        });
        Ok(TemplateHandle {
            world_id: self.world_id,
            index: idx as u32,
            generation: gen,
        })
    }

    pub fn template(&self, handle: TemplateHandle) -> Result<&CompiledTemplate, CortexError> {
        if handle.world_id != self.world_id {
            return Err(CortexError::WrongWorldHandle);
        }
        let slot = self
            .templates
            .get(handle.index as usize)
            .ok_or(CortexError::StaleHandle)?;
        if slot.generation != handle.generation {
            return Err(CortexError::StaleHandle);
        }
        slot.template.as_ref().ok_or(CortexError::StaleHandle)
    }

    /// Instantiate a new agent controller with optional per-agent plasticity slabs.
    /// `seed` + `stable_id` determine deterministic initial small weight deltas when
    /// `init_jitter > 0.0`.
    pub fn create_agent(
        &mut self,
        tmpl_handle: TemplateHandle,
        stable_id: u64,
        mode: ControllerMode,
        allocate_plasticity: bool,
        seed: u64,
        init_jitter: f32,
    ) -> Result<AgentHandle, CortexError> {
        if !init_jitter.is_finite() || !(0.0..=1.0).contains(&init_jitter) {
            return Err(CortexError::ValueOutOfRange);
        }
        if self.live_agent_count >= self.max_agents {
            return Err(CortexError::CapacityExceeded);
        }
        let tmpl = self.template(tmpl_handle)?;
        let i_len = tmpl.input_count;
        let h_len = tmpl.hidden_count;
        let o_len = tmpl.output_count;
        let e_len = tmpl.edge_count;
        let default_learning = tmpl.default_learning;
        let mut weight_deltas = if allocate_plasticity {
            vec![0.0; e_len]
        } else {
            Vec::new()
        };
        if allocate_plasticity && init_jitter > 0.0 {
            let mut rng = SplitMix64::new(seed ^ stable_id.rotate_left(23));
            for d in &mut weight_deltas {
                *d = (rng.next_signed_f32() * init_jitter)
                    .clamp(-default_learning.max_weight_delta, default_learning.max_weight_delta);
            }
        }
        let eligibility = if allocate_plasticity {
            vec![0.0; e_len]
        } else {
            Vec::new()
        };

        let handle = if let Some(idx) = self.free_agents.pop() {
            let slot = &mut self.agents[idx as usize];
            let next_gen = slot.generation.wrapping_add(1).max(1);
            *slot = AgentSlot {
                generation: next_gen,
                alive: true,
                stable_id,
                template_idx: tmpl_handle.index as usize,
                template_gen: tmpl_handle.generation,
                mode,
                fallback: FallbackPolicy::FirstAvailable,
                learning: default_learning,
                completed_steps: 0,
                obs_buf: vec![0.0; i_len],
                has_observation: false,
                hidden_state: vec![0.0; h_len],
                prev_hidden_state: vec![0.0; h_len],
                out_buf: vec![0.0; o_len],
                last_available_mask: vec![true; o_len],
                reward_baseline: 0.0,
                has_baseline: false,
                weight_deltas,
                eligibility,
                pending_action: None,
                pending_tick: 0,
                last_reward: 0.0,
                last_selected: None,
                last_executed: None,
                last_update_stats: None,
                learn_cursor: 0,
            };
            AgentHandle {
                world_id: self.world_id,
                index: idx,
                generation: next_gen,
            }
        } else {
            let idx = self.agents.len() as u32;
            self.agents.push(AgentSlot {
                generation: 1,
                alive: true,
                stable_id,
                template_idx: tmpl_handle.index as usize,
                template_gen: tmpl_handle.generation,
                mode,
                fallback: FallbackPolicy::FirstAvailable,
                learning: default_learning,
                completed_steps: 0,
                obs_buf: vec![0.0; i_len],
                has_observation: false,
                hidden_state: vec![0.0; h_len],
                prev_hidden_state: vec![0.0; h_len],
                out_buf: vec![0.0; o_len],
                last_available_mask: vec![true; o_len],
                reward_baseline: 0.0,
                has_baseline: false,
                weight_deltas,
                eligibility,
                pending_action: None,
                pending_tick: 0,
                last_reward: 0.0,
                last_selected: None,
                last_executed: None,
                last_update_stats: None,
                learn_cursor: 0,
            });
            AgentHandle {
                world_id: self.world_id,
                index: idx,
                generation: 1,
            }
        };
        self.live_agent_count += 1;
        Ok(handle)
    }

    pub fn clone_agent(&mut self, src: AgentHandle, new_stable_id: u64) -> Result<AgentHandle, CortexError> {
        if self.live_agent_count >= self.max_agents {
            return Err(CortexError::CapacityExceeded);
        }
        let cloned = self.agent_slot(src)?.clone();
        let handle = if let Some(idx) = self.free_agents.pop() {
            let next_gen = self.agents[idx as usize].generation.wrapping_add(1).max(1);
            let mut slot = cloned;
            slot.generation = next_gen;
            slot.stable_id = new_stable_id;
            slot.alive = true;
            self.agents[idx as usize] = slot;
            AgentHandle {
                world_id: self.world_id,
                index: idx,
                generation: next_gen,
            }
        } else {
            let idx = self.agents.len() as u32;
            let mut slot = cloned;
            slot.generation = 1;
            slot.stable_id = new_stable_id;
            slot.alive = true;
            self.agents.push(slot);
            AgentHandle {
                world_id: self.world_id,
                index: idx,
                generation: 1,
            }
        };
        self.live_agent_count += 1;
        Ok(handle)
    }

    pub fn destroy_agent(&mut self, handle: AgentHandle) -> Result<(), CortexError> {
        if handle.world_id != self.world_id {
            return Err(CortexError::WrongWorldHandle);
        }
        let slot = self
            .agents
            .get_mut(handle.index as usize)
            .ok_or(CortexError::StaleHandle)?;
        if !slot.alive || slot.generation != handle.generation {
            return Err(CortexError::StaleHandle);
        }
        slot.alive = false;
        slot.obs_buf = Vec::new();
        slot.hidden_state = Vec::new();
        slot.prev_hidden_state = Vec::new();
        slot.out_buf = Vec::new();
        slot.weight_deltas = Vec::new();
        slot.eligibility = Vec::new();
        slot.pending_action = None;
        self.free_agents.push(handle.index);
        self.live_agent_count = self.live_agent_count.saturating_sub(1);
        Ok(())
    }

    pub fn reset_agent_state(&mut self, handle: AgentHandle, clear_weights: bool) -> Result<(), CortexError> {
        let slot = self.agent_slot_mut(handle)?;
        slot.hidden_state.fill(0.0);
        slot.prev_hidden_state.fill(0.0);
        slot.obs_buf.fill(0.0);
        slot.out_buf.fill(0.0);
        slot.last_available_mask.fill(true);
        slot.reward_baseline = 0.0;
        slot.has_baseline = false;
        slot.has_observation = false;
        slot.pending_action = None;
        slot.eligibility.fill(0.0);
        if clear_weights {
            slot.weight_deltas.fill(0.0);
        }
        Ok(())
    }

    pub fn set_mode(&mut self, handle: AgentHandle, mode: ControllerMode) -> Result<(), CortexError> {
        self.agent_slot_mut(handle)?.mode = mode;
        Ok(())
    }

    pub fn set_learning_config(&mut self, handle: AgentHandle, cfg: LearningConfig) -> Result<(), CortexError> {
        cfg.validate()?;
        self.agent_slot_mut(handle)?.learning = cfg;
        Ok(())
    }

    pub fn set_fallback_policy(&mut self, handle: AgentHandle, policy: FallbackPolicy) -> Result<(), CortexError> {
        let slot = self.agent_slot_mut(handle)?;
        if let FallbackPolicy::FixedAction(a) = policy {
            if a >= slot.out_buf.len() {
                return Err(CortexError::InvalidFallbackAction);
            }
        }
        slot.fallback = policy;
        Ok(())
    }

    /// Stage 1: Validate and copy a bounded sensory snapshot for `handle`.
    pub fn observe_snapshot(&mut self, handle: AgentHandle, inputs: &[f32]) -> Result<(), CortexError> {
        let slot = self.agent_slot_mut(handle)?;
        if inputs.len() != slot.obs_buf.len() {
            return Err(CortexError::InputLengthMismatch);
        }
        for &v in inputs {
            if !v.is_finite() {
                return Err(CortexError::NonFiniteValue);
            }
            if v.abs() > MAX_ABS_INPUT {
                return Err(CortexError::ValueOutOfRange);
            }
        }
        slot.obs_buf.copy_from_slice(inputs);
        slot.has_observation = true;
        Ok(())
    }

    /// Stage 2+3 with optional deterministic epsilon exploration over legal actions.
    /// Keeps `infer_single` strictly greedy (`epsilon = 0.0`).
    pub fn infer_explored(
        &mut self,
        handle: AgentHandle,
        tick: u64,
        available_mask: &[bool],
        exploration_epsilon: f32,
    ) -> Result<ActionProposal, CortexError> {
        let mut prop = self.infer_single(handle, tick, available_mask)?;
        if prop.used_fallback || !exploration_epsilon.is_finite() || exploration_epsilon <= 0.0 {
            return Ok(prop);
        }
        let eps = exploration_epsilon.clamp(0.0, 1.0);
        let wid = self.world_id;
        let slot = self.agent_slot_mut(handle)?;
        let mut rng = SplitMix64::new(
            wid
                ^ slot.stable_id.rotate_left(19)
                ^ slot.completed_steps.wrapping_mul(0x9e37_79b9_7f4a_7c15)
                ^ tick.rotate_left(7),
        );
        let u = (rng.next_u64() >> 40) as f32 / ((1u32 << 24) as f32);
        if u < eps {
            let legal: Vec<usize> = available_mask
                .iter()
                .enumerate()
                .filter_map(|(i, &ok)| if ok { Some(i) } else { None })
                .collect();
            if !legal.is_empty() {
                let pick = legal[(rng.next_u64() as usize) % legal.len()];
                prop.selected_action = pick;
                slot.last_selected = Some(pick);
            }
        }
        Ok(prop)
    }

    /// Stage 2+3: Execute single-agent inference on the latest observed snapshot and return
    /// a masked action proposal. Never mutates terrain, inventory, or physics.
    pub fn infer_single(
        &mut self,
        handle: AgentHandle,
        tick: u64,
        available_mask: &[bool],
    ) -> Result<ActionProposal, CortexError> {
        if handle.world_id != self.world_id {
            return Err(CortexError::WrongWorldHandle);
        }
        let idx = handle.index as usize;
        let gen = handle.generation;
        if idx >= self.agents.len() || !self.agents[idx].alive || self.agents[idx].generation != gen {
            return Err(CortexError::StaleHandle);
        }
        let t_idx = self.agents[idx].template_idx;
        let t_gen = self.agents[idx].template_gen;
        let tmpl = self
            .templates
            .get(t_idx)
            .filter(|s| s.generation == t_gen)
            .and_then(|s| s.template.as_ref())
            .ok_or(CortexError::StaleHandle)?;

        if available_mask.len() != tmpl.output_count {
            return Err(CortexError::OutputLengthMismatch);
        }
        if !available_mask.iter().any(|&v| v) {
            return Err(CortexError::NoAvailableAction);
        }

        let slot = &mut self.agents[idx];
        if slot.mode == ControllerMode::Paused {
            let selected = choose_fallback(slot.fallback, available_mask)?;
            slot.last_selected = Some(selected);
            return Ok(ActionProposal {
                agent: handle,
                tick,
                scores: slot.out_buf.clone(),
                selected_action: selected,
                used_fallback: true,
            });
        }
        if !slot.has_observation {
            return Err(CortexError::MissingObservation);
        }

        self.hidden_scratch.resize(tmpl.hidden_count, 0.0);
        forward_csr(tmpl, slot, &mut self.hidden_scratch)?;

        let selected = argmax_masked(&slot.out_buf, available_mask)?;
        if slot.mode != ControllerMode::Evaluation {
            slot.prev_hidden_state.copy_from_slice(&slot.hidden_state);
            slot.hidden_state.copy_from_slice(&self.hidden_scratch);
            slot.last_available_mask.copy_from_slice(available_mask);
            slot.completed_steps = slot.completed_steps.saturating_add(1);
            slot.last_selected = Some(selected);
        }

        Ok(ActionProposal {
            agent: handle,
            tick,
            scores: slot.out_buf.clone(),
            selected_action: selected,
            used_fallback: false,
        })
    }

    /// Batched deterministic inference over a slice of `(handle, available_mask)`.
    /// Processes agents in caller order (independent per-agent state, no cross-agent leakage).
    pub fn infer_batch_budgeted(
        &mut self,
        handles: &[AgentHandle],
        available_mask: &[bool],
        tick: u64,
        budget: usize,
        out: &mut Vec<ActionProposal>,
    ) -> Result<usize, CortexError> {
        out.clear();
        let count = handles.len().min(budget);
        out.reserve(count);
        for &h in &handles[..count] {
            out.push(self.infer_single(h, tick, available_mask)?);
        }
        Ok(count)
    }

    /// Stage 2 (parallel-safe read-only): execute batched inference across `1..=16` threads
    /// with exact bit-identical output vs 1-thread reference!
    /// Uses `std::thread::scope` directly over disjoint per-agent slices.
    pub fn infer_batch_parallel(
        &mut self,
        handles: &[AgentHandle],
        available_mask: &[bool],
        tick: u64,
        threads: usize,
    ) -> Result<Vec<ActionProposal>, CortexError> {
        let n = handles.len();
        if n == 0 {
            return Ok(Vec::new());
        }
        // Validate handles & mask upfront before mutating anything.
        for &h in handles {
            let slot = self.agent_slot(h)?;
            if available_mask.len() != slot.out_buf.len() {
                return Err(CortexError::OutputLengthMismatch);
            }
            if slot.mode != ControllerMode::Paused && !slot.has_observation {
                return Err(CortexError::MissingObservation);
            }
        }
        if !available_mask.iter().any(|&v| v) {
            return Err(CortexError::NoAvailableAction);
        }
        // Fast single-thread path or fallback if duplicate handles exist.
        let t = threads.clamp(1, 16);
        let mut out = Vec::with_capacity(n);
        if t == 1 || n < 32 || has_duplicate_handles(handles) {
            for &h in handles {
                out.push(self.infer_single(h, tick, available_mask)?);
            }
            return Ok(out);
        }

        // Extract immutable template references and compute outputs in disjoint chunks.
        // Each AgentSlot is uniquely owned by at most one thread index, verified above.
        // Without unsafe, run chunked pure computation on copied snapshots OR sequentially commit.
        let snapshots: Vec<(usize, u32, usize, u32, Vec<f32>, Vec<f32>, Vec<f32>, ControllerMode, FallbackPolicy)> =
            handles
                .iter()
                .map(|&h| {
                    let s = &self.agents[h.index as usize];
                    (
                        h.index as usize,
                        h.generation,
                        s.template_idx,
                        s.template_gen,
                        s.obs_buf.clone(),
                        s.hidden_state.clone(),
                        s.weight_deltas.clone(),
                        s.mode,
                        s.fallback,
                    )
                })
                .collect();

        let templates = &self.templates;
        let chunk_size = (n + t - 1) / t;
        let mut results: Vec<Option<(Vec<f32>, Vec<f32>, usize, bool)>> = vec![None; n];
        std::thread::scope(|scope| {
            for (ci, res_chunk) in results.chunks_mut(chunk_size).enumerate() {
                let start = ci * chunk_size;
                let snap_chunk = &snapshots[start..start + res_chunk.len()];
                scope.spawn(move || {
                    let mut h_scratch = Vec::with_capacity(MAX_HIDDEN);
                    for (local, item) in snap_chunk.iter().enumerate() {
                        let (_, _, t_idx, t_gen, ref obs, ref h_prev, ref wd, mode, fb) = *item;
                        if mode == ControllerMode::Paused {
                            let sel = choose_fallback(fb, available_mask).unwrap_or(0);
                            res_chunk[local] = Some((h_prev.clone(), vec![0.0; available_mask.len()], sel, true));
                            continue;
                        }
                        let tmpl = templates[t_idx].template.as_ref().unwrap();
                        debug_assert_eq!(templates[t_idx].generation, t_gen);
                        h_scratch.resize(tmpl.hidden_count, 0.0);
                        let mut o_buf = vec![0.0; tmpl.output_count];
                        forward_csr_pure(tmpl, obs, h_prev, wd, &mut h_scratch, &mut o_buf);
                        let sel = argmax_masked(&o_buf, available_mask).unwrap_or(0);
                        res_chunk[local] = Some((h_scratch.clone(), o_buf, sel, false));
                    }
                });
            }
        });

        for (i, &h) in handles.iter().enumerate() {
            let (h_next, o_buf, sel, used_fb) = results[i].take().unwrap();
            let slot = &mut self.agents[h.index as usize];
            let _tmpl = self.templates[slot.template_idx].template.as_ref().unwrap();
            slot.out_buf = o_buf.clone();
            if !used_fb && slot.mode != ControllerMode::Evaluation {
                slot.prev_hidden_state.copy_from_slice(&slot.hidden_state);
                slot.hidden_state.copy_from_slice(&h_next);
                slot.last_available_mask.copy_from_slice(available_mask);
                slot.completed_steps = slot.completed_steps.saturating_add(1);
            }
            slot.last_selected = Some(sel);
            out.push(ActionProposal {
                agent: h,
                tick,
                scores: o_buf,
                selected_action: sel,
                used_fallback: used_fb,
            });
        }
        Ok(out)
    }

    /// Stage 4+5: Record the host-validated executed action and its bounded outcome reward.
    /// Computes three-factor policy-gradient eligibility traces specifically for the
    /// **executed** action (not merely the originally proposed action).
    pub fn record_outcome(
        &mut self,
        handle: AgentHandle,
        executed_action: usize,
        reward: f32,
        tick: u64,
    ) -> Result<(), CortexError> {
        if !reward.is_finite() {
            return Err(CortexError::NonFiniteValue);
        }
        if reward.abs() > MAX_ABS_REWARD {
            return Err(CortexError::ValueOutOfRange);
        }
        if handle.world_id != self.world_id {
            return Err(CortexError::WrongWorldHandle);
        }
        let idx = handle.index as usize;
        if idx >= self.agents.len() || !self.agents[idx].alive || self.agents[idx].generation != handle.generation {
            return Err(CortexError::StaleHandle);
        }
        let t_idx = self.agents[idx].template_idx;
        let t_gen = self.agents[idx].template_gen;
        let tmpl = self
            .templates
            .get(t_idx)
            .filter(|s| s.generation == t_gen)
            .and_then(|s| s.template.as_ref())
            .ok_or(CortexError::StaleHandle)?;

        let slot = &mut self.agents[idx];
        if executed_action >= slot.out_buf.len() {
            return Err(CortexError::OutputLengthMismatch);
        }
        if slot.mode == ControllerMode::ActiveLearning && !slot.eligibility.is_empty() {
            update_eligibility_traces(tmpl, slot, executed_action);
        }
        slot.pending_action = Some(executed_action);
        slot.pending_tick = tick;
        slot.last_executed = Some(executed_action);
        slot.last_reward = reward;
        Ok(())
    }

    /// Stage 6: Apply bounded three-factor advantage-modulated eligibility-trace update.
    /// Does nothing (returns zero update stats) if frozen, paused, evaluation, or no plasticity slab.
    pub fn apply_learning_budgeted(
        &mut self,
        handle: AgentHandle,
        tick: u64,
    ) -> Result<LearningUpdateStats, CortexError> {
        let slot = self.agent_slot_mut(handle)?;
        let _executed = slot.pending_action.take().ok_or(CortexError::NoPendingOutcome)?;
        let reward = slot.last_reward;
        if slot.mode != ControllerMode::ActiveLearning
            || slot.weight_deltas.is_empty()
            || reward.abs() < slot.learning.min_reward_deadzone
        {
            let stats = LearningUpdateStats {
                tick,
                reward,
                weights_updated: 0,
                max_abs_delta: 0.0,
                total_l1_delta: 0.0,
            };
            slot.last_update_stats = Some(stats);
            return Ok(stats);
        }

        // Running baseline reduces bias in positive-offset reward environments while
        // preserving full directional signal on zero-mean rewards.
        let eff_reward = if slot.has_baseline {
            let adv = reward - slot.reward_baseline;
            slot.reward_baseline += 0.08 * adv;
            // Blend raw reward and advantage so strong positive/negative rewards still move weights immediately.
            (0.5 * reward + 0.5 * adv).clamp(-1.5, 1.5)
        } else {
            slot.reward_baseline = reward * 0.5;
            slot.has_baseline = true;
            reward
        };

        let cfg = slot.learning;
        let e_len = slot.weight_deltas.len();
        let budget = cfg.max_updates_per_tick.min(e_len).max(1);
        let start = slot.learn_cursor % e_len;
        let mut updated = 0u32;
        let mut max_abs = 0.0f32;
        let mut l1 = 0.0f32;
        for step in 0..budget {
            let idx = (start + step) % e_len;
            let trace = slot.eligibility[idx];
            let old = slot.weight_deltas[idx];
            if trace == 0.0 && old == 0.0 {
                continue;
            }
            let grad = cfg.learning_rate * eff_reward * trace;
            let decayed = flush_subnormal(old * (1.0 - cfg.weight_decay));
            let next = flush_subnormal((decayed + grad).clamp(-cfg.max_weight_delta, cfg.max_weight_delta));
            if next.is_finite() {
                let delta = (next - old).abs();
                slot.weight_deltas[idx] = next;
                slot.eligibility[idx] = flush_subnormal((trace * cfg.trace_decay).clamp(-4.0, 4.0));
                if delta > 0.0 {
                    updated += 1;
                    if delta > max_abs {
                        max_abs = delta;
                    }
                    l1 += delta;
                }
            }
        }
        slot.learn_cursor = (start + budget) % e_len;
        let stats = LearningUpdateStats {
            tick,
            reward,
            weights_updated: updated,
            max_abs_delta: max_abs,
            total_l1_delta: l1,
        };
        slot.last_update_stats = Some(stats);
        Ok(stats)
    }

    /// Read-only snapshot of an agent's mutable brain state for MNEMOSYNE & SYNAPSE.
    pub fn snapshot_agent(&self, handle: AgentHandle) -> Result<AgentBrainSnapshot, CortexError> {
        let slot = self.agent_slot(handle)?;
        let tmpl = self
            .templates
            .get(slot.template_idx)
            .filter(|s| s.generation == slot.template_gen)
            .and_then(|s| s.template.as_ref())
            .ok_or(CortexError::StaleHandle)?;
        Ok(AgentBrainSnapshot {
            version: CORTEX_FORMAT_VERSION,
            stable_agent_id: slot.stable_id,
            template_tag: tmpl.tag,
            template_fingerprint: tmpl.fingerprint(),
            mode: slot.mode,
            completed_steps: slot.completed_steps,
            hidden_state: slot.hidden_state.clone(),
            weight_deltas: slot.weight_deltas.clone(),
            eligibility_traces: slot.eligibility.clone(),
            last_inputs: slot.obs_buf.clone(),
            last_outputs: slot.out_buf.clone(),
            last_reward: slot.last_reward,
            last_selected_action: slot.last_selected,
            last_executed_action: slot.last_executed,
            reward_baseline: slot.reward_baseline,
            has_baseline: slot.has_baseline,
            learn_cursor: slot.learn_cursor,
            last_available_mask: slot.last_available_mask.clone(),
        })
    }

    /// Restore an agent from a validated snapshot bound to `tmpl_handle`.
    pub fn restore_agent(
        &mut self,
        tmpl_handle: TemplateHandle,
        snap: &AgentBrainSnapshot,
    ) -> Result<AgentHandle, CortexError> {
        if snap.version != CORTEX_FORMAT_VERSION {
            return Err(CortexError::UnsupportedVersion);
        }
        let tmpl = self.template(tmpl_handle)?;
        if snap.template_tag != tmpl.tag || snap.template_fingerprint != tmpl.fingerprint() {
            return Err(CortexError::CorruptState);
        }
        if snap.hidden_state.len() != tmpl.hidden_count
            || snap.last_inputs.len() != tmpl.input_count
            || snap.last_outputs.len() != tmpl.output_count
        {
            return Err(CortexError::CorruptState);
        }
        let has_plasticity = !snap.weight_deltas.is_empty();
        if has_plasticity
            && (snap.weight_deltas.len() != tmpl.edge_count
                || snap.eligibility_traces.len() != tmpl.edge_count)
        {
            return Err(CortexError::CorruptState);
        }
        if !has_plasticity && !snap.eligibility_traces.is_empty() {
            return Err(CortexError::CorruptState);
        }
        for &v in &snap.hidden_state {
            if !v.is_finite() || v.abs() > 1.0001 {
                return Err(CortexError::ValueOutOfRange);
            }
        }
        for &v in &snap.weight_deltas {
            if !v.is_finite() || v.abs() > MAX_ABS_WEIGHT {
                return Err(CortexError::ValueOutOfRange);
            }
        }
        for &v in &snap.eligibility_traces {
            if !v.is_finite() || v.abs() > 4.0001 {
                return Err(CortexError::ValueOutOfRange);
            }
        }
        for &v in &snap.last_inputs {
            if !v.is_finite() || v.abs() > MAX_ABS_INPUT {
                return Err(CortexError::ValueOutOfRange);
            }
        }
        for &v in &snap.last_outputs {
            if !v.is_finite() {
                return Err(CortexError::NonFiniteValue);
            }
        }
        if snap.last_selected_action.map_or(false, |a| a >= tmpl.output_count)
            || snap.last_executed_action.map_or(false, |a| a >= tmpl.output_count)
        {
            return Err(CortexError::CorruptState);
        }
        if !snap.last_reward.is_finite() || snap.last_reward.abs() > MAX_ABS_REWARD {
            return Err(CortexError::ValueOutOfRange);
        }
        let out_count = tmpl.output_count;
        let h = self.create_agent(
            tmpl_handle,
            snap.stable_agent_id,
            snap.mode,
            has_plasticity,
            0,
            0.0,
        )?;
        let slot = self.agent_slot_mut(h)?;
        slot.completed_steps = snap.completed_steps;
        slot.hidden_state.copy_from_slice(&snap.hidden_state);
        slot.prev_hidden_state.copy_from_slice(&snap.hidden_state);
        if has_plasticity {
            slot.weight_deltas.copy_from_slice(&snap.weight_deltas);
            slot.eligibility.copy_from_slice(&snap.eligibility_traces);
        }
        slot.obs_buf.copy_from_slice(&snap.last_inputs);
        slot.out_buf.copy_from_slice(&snap.last_outputs);
        slot.has_observation = true;
        slot.last_reward = snap.last_reward;
        slot.last_selected = snap.last_selected_action;
        slot.last_executed = snap.last_executed_action;
        slot.reward_baseline = if snap.reward_baseline.is_finite() { snap.reward_baseline } else { 0.0 };
        slot.has_baseline = snap.has_baseline;
        slot.learn_cursor = snap.learn_cursor;
        if snap.last_available_mask.len() == out_count {
            slot.last_available_mask.copy_from_slice(&snap.last_available_mask);
        }
        Ok(h)
    }

    pub fn last_learning_stats(&self, handle: AgentHandle) -> Result<Option<LearningUpdateStats>, CortexError> {
        Ok(self.agent_slot(handle)?.last_update_stats)
    }

    pub fn stable_id(&self, handle: AgentHandle) -> Result<u64, CortexError> {
        Ok(self.agent_slot(handle)?.stable_id)
    }

    pub fn weight_delta_norm_l1(&self, handle: AgentHandle) -> Result<f32, CortexError> {
        let slot = self.agent_slot(handle)?;
        Ok(slot.weight_deltas.iter().map(|v| v.abs()).sum())
    }

    /// Deterministic hash over all live agent state for replay verification.
    pub fn state_hash(&self) -> u64 {
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fn mix(h: &mut u64, bytes: &[u8]) {
            for &b in bytes {
                *h ^= u64::from(b);
                *h = h.wrapping_mul(0x100_0000_01b3);
            }
        }
        mix(&mut h, &self.world_id.to_le_bytes());
        for s in &self.agents {
            if !s.alive {
                continue;
            }
            mix(&mut h, &s.stable_id.to_le_bytes());
            mix(&mut h, &s.completed_steps.to_le_bytes());
            mix(&mut h, &[s.mode as u8]);
            for &v in s.hidden_state.iter().chain(&s.out_buf).chain(&s.weight_deltas) {
                mix(&mut h, &v.to_bits().to_le_bytes());
            }
        }
        h
    }

    fn agent_slot(&self, handle: AgentHandle) -> Result<&AgentSlot, CortexError> {
        if handle.world_id != self.world_id {
            return Err(CortexError::WrongWorldHandle);
        }
        let slot = self
            .agents
            .get(handle.index as usize)
            .ok_or(CortexError::StaleHandle)?;
        if !slot.alive || slot.generation != handle.generation {
            return Err(CortexError::StaleHandle);
        }
        Ok(slot)
    }

    fn agent_slot_mut(&mut self, handle: AgentHandle) -> Result<&mut AgentSlot, CortexError> {
        if handle.world_id != self.world_id {
            return Err(CortexError::WrongWorldHandle);
        }
        let slot = self
            .agents
            .get_mut(handle.index as usize)
            .ok_or(CortexError::StaleHandle)?;
        if !slot.alive || slot.generation != handle.generation {
            return Err(CortexError::StaleHandle);
        }
        Ok(slot)
    }
}

fn has_duplicate_handles(handles: &[AgentHandle]) -> bool {
    if handles.len() <= 1 {
        return false;
    }
    let mut indices: Vec<u32> = handles.iter().map(|h| h.index).collect();
    indices.sort_unstable();
    indices.windows(2).any(|w| w[0] == w[1])
}

fn forward_csr(
    tmpl: &CompiledTemplate,
    slot: &mut AgentSlot,
    next_hidden: &mut [f32],
) -> Result<(), CortexError> {
    forward_csr_pure(
        tmpl,
        &slot.obs_buf,
        &slot.hidden_state,
        &slot.weight_deltas,
        next_hidden,
        &mut slot.out_buf,
    );
    Ok(())
}

/// Deterministic ordered CSR forward pass. Equivalent Dense and Sparse descriptors produce
/// bit-identical outputs because rows and edges are strictly ordered by `(dst, src)`.
fn forward_csr_pure(
    tmpl: &CompiledTemplate,
    obs: &[f32],
    prev_hidden: &[f32],
    weight_deltas: &[f32],
    next_hidden: &mut [f32],
    out_scores: &mut [f32],
) {
    let ih_len = tmpl.ih_base_w.len();
    let hh_len = tmpl.hh_base_w.len();
    let has_deltas = weight_deltas.len() == tmpl.edge_count;

    for dst in 0..tmpl.hidden_count {
        let mut acc = tmpl.hidden_bias[dst];
        let ih_start = tmpl.ih_row_ptr[dst] as usize;
        let ih_end = tmpl.ih_row_ptr[dst + 1] as usize;
        if has_deltas {
            for e in ih_start..ih_end {
                let w = tmpl.ih_base_w[e] + weight_deltas[e];
                acc += w * obs[tmpl.ih_src[e] as usize];
            }
        } else {
            for e in ih_start..ih_end {
                acc += tmpl.ih_base_w[e] * obs[tmpl.ih_src[e] as usize];
            }
        }
        if tmpl.recurrent {
            let hh_start = tmpl.hh_row_ptr[dst] as usize;
            let hh_end = tmpl.hh_row_ptr[dst + 1] as usize;
            if has_deltas {
                for e in hh_start..hh_end {
                    let w = tmpl.hh_base_w[e] + weight_deltas[ih_len + e];
                    acc += w * prev_hidden[tmpl.hh_src[e] as usize];
                }
            } else {
                for e in hh_start..hh_end {
                    acc += tmpl.hh_base_w[e] * prev_hidden[tmpl.hh_src[e] as usize];
                }
            }
        }
        next_hidden[dst] = tmpl.hidden_activation.apply(acc);
    }

    let ho_offset = ih_len + hh_len;
    for dst in 0..tmpl.output_count {
        let mut acc = tmpl.output_bias[dst];
        let ho_start = tmpl.ho_row_ptr[dst] as usize;
        let ho_end = tmpl.ho_row_ptr[dst + 1] as usize;
        if has_deltas {
            for e in ho_start..ho_end {
                let w = tmpl.ho_base_w[e] + weight_deltas[ho_offset + e];
                acc += w * next_hidden[tmpl.ho_src[e] as usize];
            }
        } else {
            for e in ho_start..ho_end {
                acc += tmpl.ho_base_w[e] * next_hidden[tmpl.ho_src[e] as usize];
            }
        }
        out_scores[dst] = tmpl.output_activation.apply(acc);
    }
}

#[inline]
fn flush_subnormal(v: f32) -> f32 {
    if v.abs() < f32::MIN_POSITIVE {
        0.0
    } else {
        v
    }
}

/// Update three-factor policy-gradient eligibility traces using the **executed** action.
/// - `HO`: `hidden_j * (one_hot(executed, a) - softmax_masked(out_buf)[a])`
/// - `IH` / `HH`: local back-projected hidden credit `(1 - h_j^2) * sum_a out_err[a] * w_{j->a}`
///   multiplied by presynaptic input/recurrent activation so feature layers actually adapt.
fn update_eligibility_traces(tmpl: &CompiledTemplate, slot: &mut AgentSlot, executed: usize) {
    let decay = slot.learning.trace_decay;
    let ih_len = tmpl.ih_base_w.len();
    let hh_len = tmpl.hh_base_w.len();
    let ho_offset = ih_len + hh_len;
    let o_len = tmpl.output_count;

    // Masked softmax over legal actions.
    let mut max_s = f32::NEG_INFINITY;
    for a in 0..o_len {
        if slot.last_available_mask.get(a).copied().unwrap_or(true) && slot.out_buf[a] > max_s {
            max_s = slot.out_buf[a];
        }
    }
    let mut exps = [0.0f32; MAX_OUTPUTS];
    let mut sum_e = 0.0f32;
    if max_s.is_finite() {
        for a in 0..o_len {
            if slot.last_available_mask.get(a).copied().unwrap_or(true) {
                let e = ((slot.out_buf[a] - max_s) * 2.0).clamp(-16.0, 0.0).exp();
                exps[a] = e;
                sum_e += e;
            }
        }
    }
    let inv_sum = if sum_e > 1e-8 { 1.0 / sum_e } else { 0.0 };
    let mut out_err = [0.0f32; MAX_OUTPUTS];
    for a in 0..o_len {
        if slot.last_available_mask.get(a).copied().unwrap_or(true) {
            let p = exps[a] * inv_sum;
            let target = if a == executed { 1.0 } else { 0.0 };
            out_err[a] = target - p;
        }
    }

    // Back-project output policy credit onto hidden units.
    let mut h_credit = [0.0f32; MAX_HIDDEN];
    for dst in 0..o_len {
        let err = out_err[dst];
        let start = tmpl.ho_row_ptr[dst] as usize;
        let end = tmpl.ho_row_ptr[dst + 1] as usize;
        for e in start..end {
            let src = tmpl.ho_src[e] as usize;
            let idx = ho_offset + e;
            let w = tmpl.ho_base_w[e] + slot.weight_deltas[idx];
            h_credit[src] += err * w;
            let pre = slot.hidden_state[src];
            slot.eligibility[idx] = flush_subnormal((slot.eligibility[idx] * decay + pre * err).clamp(-4.0, 4.0));
        }
    }

    // Update IH traces using local derivative-scaled hidden credit.
    for dst in 0..tmpl.hidden_count {
        let h = slot.hidden_state[dst];
        let local = (1.0 - h * h).max(0.05) * h_credit[dst];
        let start = tmpl.ih_row_ptr[dst] as usize;
        let end = tmpl.ih_row_ptr[dst + 1] as usize;
        for e in start..end {
            let pre = slot.obs_buf[tmpl.ih_src[e] as usize];
            slot.eligibility[e] = flush_subnormal((slot.eligibility[e] * decay + pre * local).clamp(-4.0, 4.0));
        }
    }
    // Update HH traces.
    if tmpl.recurrent {
        for dst in 0..tmpl.hidden_count {
            let h = slot.hidden_state[dst];
            let local = (1.0 - h * h).max(0.05) * h_credit[dst] * 0.5;
            let start = tmpl.hh_row_ptr[dst] as usize;
            let end = tmpl.hh_row_ptr[dst + 1] as usize;
            for e in start..end {
                let pre = slot.prev_hidden_state[tmpl.hh_src[e] as usize];
                let idx = ih_len + e;
                slot.eligibility[idx] = flush_subnormal((slot.eligibility[idx] * decay + pre * local).clamp(-4.0, 4.0));
            }
        }
    }
}

fn argmax_masked(scores: &[f32], mask: &[bool]) -> Result<usize, CortexError> {
    let mut best: Option<(usize, f32)> = None;
    for (i, (&s, &avail)) in scores.iter().zip(mask.iter()).enumerate() {
        if !avail {
            continue;
        }
        if !s.is_finite() {
            return Err(CortexError::NonFiniteValue);
        }
        if best.map_or(true, |(_, bs)| s > bs) {
            best = Some((i, s));
        }
    }
    best.map(|(i, _)| i).ok_or(CortexError::NoAvailableAction)
}

fn choose_fallback(policy: FallbackPolicy, mask: &[bool]) -> Result<usize, CortexError> {
    match policy {
        FallbackPolicy::FixedAction(a) if a < mask.len() && mask[a] => Ok(a),
        _ => mask
            .iter()
            .position(|&v| v)
            .ok_or(CortexError::NoAvailableAction),
    }
}

/// Deterministic zero-dependency SplitMix64 PRNG.
#[derive(Debug, Clone, Copy)]
pub(crate) struct SplitMix64 {
    state: u64,
}

impl SplitMix64 {
    pub(crate) fn new(seed: u64) -> Self {
        Self { state: seed }
    }

    pub(crate) fn next_u64(&mut self) -> u64 {
        self.state = self.state.wrapping_add(0x9e37_79b9_7f4a_7c15);
        let mut z = self.state;
        z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
        z ^ (z >> 31)
    }

    /// Uniform `f32` in `[-1.0, 1.0)`.
    pub(crate) fn next_signed_f32(&mut self) -> f32 {
        let u = (self.next_u64() >> 40) as f32 / ((1u32 << 24) as f32);
        u * 2.0 - 1.0
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn hand_calc_descriptor(topology: TopologyKind) -> NetworkDescriptor {
        NetworkDescriptor {
            version: CORTEX_FORMAT_VERSION,
            template_tag: 42,
            input_count: 2,
            hidden_count: 2,
            output_count: 2,
            topology,
            hidden_activation: ActivationKind::HardTanh,
            output_activation: ActivationKind::ClampedLinear,
            recurrent: true,
            ih_edges: vec![
                DirectedEdge { src: 0, dst: 0, weight: 0.5 },
                DirectedEdge { src: 1, dst: 0, weight: 0.25 },
                DirectedEdge { src: 0, dst: 1, weight: -0.5 },
                DirectedEdge { src: 1, dst: 1, weight: 1.0 },
            ],
            hh_edges: vec![
                DirectedEdge { src: 0, dst: 0, weight: 0.5 },
                DirectedEdge { src: 1, dst: 0, weight: 0.0 },
                DirectedEdge { src: 0, dst: 1, weight: 0.0 },
                DirectedEdge { src: 1, dst: 1, weight: 0.5 },
            ],
            ho_edges: vec![
                DirectedEdge { src: 0, dst: 0, weight: 1.0 },
                DirectedEdge { src: 1, dst: 0, weight: -0.5 },
                DirectedEdge { src: 0, dst: 1, weight: 0.25 },
                DirectedEdge { src: 1, dst: 1, weight: 0.75 },
            ],
            hidden_bias: vec![0.0, 0.1],
            output_bias: vec![0.0, 0.0],
            default_learning: LearningConfig::default(),
        }
    }

    #[test]
    fn hand_calculated_recurrent_fixture_and_dense_sparse_parity() {
        let dense = hand_calc_descriptor(TopologyKind::Dense);
        let sparse = dense.to_sparse_equivalent().unwrap();
        assert_eq!(dense.neuron_count(), 4);
        assert_eq!(dense.edge_count(), 12);
        assert_eq!(dense.trainable_param_count(), 16);

        let mut rt_d = CortexRuntime::new(1, 4);
        let mut rt_s = CortexRuntime::new(1, 4);
        let td = rt_d.register_template(&dense).unwrap();
        let ts = rt_s.register_template(&sparse).unwrap();
        let ad = rt_d.create_agent(td, 100, ControllerMode::FrozenInference, false, 7, 0.0).unwrap();
        let as_ = rt_s.create_agent(ts, 100, ControllerMode::FrozenInference, false, 7, 0.0).unwrap();

        // Step 1: x = [0.4, 0.6], h_prev = [0, 0]
        // h0 = hard_tanh(0.5*0.4 + 0.25*0.6) = 0.35
        // h1 = hard_tanh(-0.5*0.4 + 1.0*0.6 + 0.1) = 0.5
        // y0 = 1.0*0.35 - 0.5*0.5 = 0.10
        // y1 = 0.25*0.35 + 0.75*0.5 = 0.4625
        rt_d.observe_snapshot(ad, &[0.4, 0.6]).unwrap();
        rt_s.observe_snapshot(as_, &[0.4, 0.6]).unwrap();
        let pd = rt_d.infer_single(ad, 1, &[true, true]).unwrap();
        let ps = rt_s.infer_single(as_, 1, &[true, true]).unwrap();
        assert!((pd.scores[0] - 0.10).abs() < 1e-6);
        assert!((pd.scores[1] - 0.4625).abs() < 1e-6);
        assert_eq!(pd.selected_action, 1);
        assert_eq!(pd.scores[0].to_bits(), ps.scores[0].to_bits());
        assert_eq!(pd.scores[1].to_bits(), ps.scores[1].to_bits());

        // Step 2: x = [0.0, 0.0], h_prev = [0.35, 0.5]
        // h0 = 0.5*0.35 = 0.175
        // h1 = 0.5*0.5 + 0.1 = 0.35
        rt_d.observe_snapshot(ad, &[0.0, 0.0]).unwrap();
        rt_s.observe_snapshot(as_, &[0.0, 0.0]).unwrap();
        let pd2 = rt_d.infer_single(ad, 2, &[true, true]).unwrap();
        let ps2 = rt_s.infer_single(as_, 2, &[true, true]).unwrap();
        let exp_y0 = 0.175 - 0.5 * 0.35;
        let exp_y1 = 0.25 * 0.175 + 0.75 * 0.35;
        assert!((pd2.scores[0] - exp_y0).abs() < 1e-6);
        assert!((pd2.scores[1] - exp_y1).abs() < 1e-6);
        assert_eq!(pd2.scores[0].to_bits(), ps2.scores[0].to_bits());
        assert_eq!(pd2.scores[1].to_bits(), ps2.scores[1].to_bits());
    }

    #[test]
    fn parallel_inference_bit_exact_across_thread_counts() {
        let desc = NetworkDescriptor::sparse_seeded(
            77, 8, 32, 4, 4, true, ActivationKind::Tanh, ActivationKind::Tanh, 1234, 0.4,
        )
        .unwrap();
        let run = |threads: usize| -> (Vec<ActionProposal>, u64) {
            let mut rt = CortexRuntime::new(9, 128);
            let t = rt.register_template(&desc).unwrap();
            let handles: Vec<_> = (0..96)
                .map(|i| {
                    let h = rt.create_agent(t, i, ControllerMode::ActiveLearning, true, 55, 0.05).unwrap();
                    let inp: Vec<f32> = (0..8).map(|k| ((i * 7 + k * 3) as f32 * 0.01).sin()).collect();
                    rt.observe_snapshot(h, &inp).unwrap();
                    h
                })
                .collect();
            let props = rt.infer_batch_parallel(&handles, &[true; 4], 1, threads).unwrap();
            (props, rt.state_hash())
        };
        let (r1, h1) = run(1);
        for th in [2, 4, 8] {
            let (rn, hn) = run(th);
            assert_eq!(h1, hn);
            assert_eq!(r1.len(), rn.len());
            for (a, b) in r1.iter().zip(&rn) {
                assert_eq!(a.selected_action, b.selected_action);
                for (x, y) in a.scores.iter().zip(&b.scores) {
                    assert_eq!(x.to_bits(), y.to_bits());
                }
            }
        }
    }

    #[test]
    fn opposite_rewards_diverge_and_identical_replays_match() {
        let desc = hand_calc_descriptor(TopologyKind::Dense);
        let mut rt = CortexRuntime::new(5, 8);
        let t = rt.register_template(&desc).unwrap();
        let a = rt.create_agent(t, 1, ControllerMode::ActiveLearning, true, 10, 0.0).unwrap();
        let b = rt.create_agent(t, 2, ControllerMode::ActiveLearning, true, 10, 0.0).unwrap();
        let a_clone = rt.create_agent(t, 3, ControllerMode::ActiveLearning, true, 10, 0.0).unwrap();

        for step in 0..8u64 {
            for &h in &[a, b, a_clone] {
                rt.observe_snapshot(h, &[0.8, 0.2]).unwrap();
                let p = rt.infer_single(h, step, &[true, true]).unwrap();
                let r = if h == b { -1.0 } else { 1.0 };
                rt.record_outcome(h, p.selected_action, r, step).unwrap();
                rt.apply_learning_budgeted(h, step).unwrap();
            }
        }
        let sa = rt.snapshot_agent(a).unwrap();
        let sb = rt.snapshot_agent(b).unwrap();
        let sc = rt.snapshot_agent(a_clone).unwrap();
        assert_eq!(sa.weight_deltas, sc.weight_deltas);
        assert_ne!(sa.weight_deltas, sb.weight_deltas);
        assert!(rt.weight_delta_norm_l1(a).unwrap() > 0.0);
    }

    #[test]
    fn adaptive_foraging_bandit_improves_over_frozen_and_handles_shift() {
        // Controlled multi-seed 2-action bandit task:
        // Context 0 (input [1, 0]) -> action 0 gives +1.0, action 1 gives -1.0 (flips after tick 60!).
        // Context 1 (input [0, 1]) -> action 1 gives +1.0, action 0 gives -1.0.
        let mut total_learned = 0.0f32;
        let mut total_frozen = 0.0f32;
        let mut total_heuristic = 0.0f32;
        let seeds = [11u64, 29, 47, 83, 131];
        for &seed in &seeds {
            let mut desc = NetworkDescriptor::dense_seeded(
                900 + seed, 2, 4, 2, false, ActivationKind::Tanh, ActivationKind::Tanh, seed, 0.15,
            )
            .unwrap();
            desc.default_learning = LearningConfig {
                learning_rate: 0.35,
                trace_decay: 0.2,
                weight_decay: 0.002,
                max_weight_delta: 3.0,
                max_updates_per_tick: 64,
                min_reward_deadzone: 0.0,
            };
            let mut rt = CortexRuntime::new(seed, 4);
            let t = rt.register_template(&desc).unwrap();
            let learner = rt.create_agent(t, 1, ControllerMode::ActiveLearning, true, seed, 0.0).unwrap();
            let frozen = rt.create_agent(t, 2, ControllerMode::FrozenInference, false, seed, 0.0).unwrap();
            for tick in 0..100u64 {
                let ctx = (tick % 2) as usize;
                let inp = if ctx == 0 { [1.0, 0.0] } else { [0.0, 1.0] };
                let good_action = if tick < 60 { ctx } else { 1 - ctx };
                // Learner
                rt.observe_snapshot(learner, &inp).unwrap();
                let pl = rt.infer_single(learner, tick, &[true, true]).unwrap();
                let rl = if pl.selected_action == good_action { 1.0 } else { -1.0 };
                rt.record_outcome(learner, pl.selected_action, rl, tick).unwrap();
                rt.apply_learning_budgeted(learner, tick).unwrap();
                // Frozen
                rt.observe_snapshot(frozen, &inp).unwrap();
                let pf = rt.infer_single(frozen, tick, &[true, true]).unwrap();
                let rf = if pf.selected_action == good_action { 1.0 } else { -1.0 };
                // Non-neural heuristic baseline (always picks action 0)
                let rh = if 0 == good_action { 1.0 } else { -1.0 };
                if (20..60).contains(&tick) || tick >= 80 {
                    total_learned += rl;
                    total_frozen += rf;
                    total_heuristic += rh;
                }
            }
        }
        assert!(
            total_learned > total_frozen,
            "learned {total_learned} should beat frozen {total_frozen} (heuristic={total_heuristic})"
        );
    }

    #[test]
    fn validation_handles_lifecycle_and_snapshot_roundtrip() {
        let mut rt1 = CortexRuntime::new(100, 2);
        let mut rt2 = CortexRuntime::new(200, 2);
        let desc = hand_calc_descriptor(TopologyKind::Dense);
        let t1 = rt1.register_template(&desc).unwrap();
        let a1 = rt1.create_agent(t1, 777, ControllerMode::ActiveLearning, true, 1, 0.0).unwrap();

        // Cross-world handle rejected
        assert_eq!(rt2.observe_snapshot(a1, &[0.1, 0.2]), Err(CortexError::WrongWorldHandle));
        // Non-finite input rejected
        assert_eq!(rt1.observe_snapshot(a1, &[f32::NAN, 0.0]), Err(CortexError::NonFiniteValue));
        assert_eq!(rt1.observe_snapshot(a1, &[999.0, 0.0]), Err(CortexError::ValueOutOfRange));
        // Oversized descriptor rejected
        assert_eq!(
            NetworkDescriptor::dense_seeded(1, 128, 512, 16, false, ActivationKind::Tanh, ActivationKind::Tanh, 1, 0.1)
                .unwrap_err(),
            CortexError::EdgeBudgetExceeded
        );
        // Save/reopen roundtrip continues identically
        rt1.observe_snapshot(a1, &[0.5, -0.3]).unwrap();
        let p0 = rt1.infer_single(a1, 1, &[true, true]).unwrap();
        rt1.record_outcome(a1, p0.selected_action, 0.75, 1).unwrap();
        rt1.apply_learning_budgeted(a1, 1).unwrap();
        let snap = rt1.snapshot_agent(a1).unwrap();

        let t2 = rt2.register_template(&desc).unwrap();
        let a2 = rt2.restore_agent(t2, &snap).unwrap();
        for step in 2..10u64 {
            let inp = [(step as f32 * 0.1).sin(), (step as f32 * 0.1).cos()];
            rt1.observe_snapshot(a1, &inp).unwrap();
            rt2.observe_snapshot(a2, &inp).unwrap();
            let p1 = rt1.infer_single(a1, step, &[true, true]).unwrap();
            let p2 = rt2.infer_single(a2, step, &[true, true]).unwrap();
            assert_eq!(p1.selected_action, p2.selected_action);
            assert_eq!(p1.scores[0].to_bits(), p2.scores[0].to_bits());
            assert_eq!(p1.scores[1].to_bits(), p2.scores[1].to_bits());
        }

        // Destroy + stale handle rejection + repeated create/destroy leak guard
        rt1.destroy_agent(a1).unwrap();
        assert_eq!(rt1.observe_snapshot(a1, &[0.0, 0.0]), Err(CortexError::StaleHandle));
        for i in 0..50u64 {
            let h = rt1.create_agent(t1, 1000 + i, ControllerMode::FrozenInference, false, i, 0.0).unwrap();
            rt1.destroy_agent(h).unwrap();
        }
        assert_eq!(rt1.live_agents(), 0);
    }
}
