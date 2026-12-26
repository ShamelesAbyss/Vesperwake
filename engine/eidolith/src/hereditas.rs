//! HEREDITAS v1: deterministic recombination of fictional game trait values.
//!
//! This module does not model real DNA, organisms, or biochemical processes.
//! Trait meanings, schema identity, persistence, and parent order belong to
//! the game. This primitive stores and combines only bounded integer values.
#![forbid(unsafe_code)]

pub const MAX_LOCI: usize = 64;
const Q16_ONE: u32 = 1 << 16;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct ProbabilityQ16(u32);

impl ProbabilityQ16 {
    pub const NEVER: Self = Self(0);
    pub const HALF: Self = Self(Q16_ONE / 2);
    pub const ALWAYS: Self = Self(Q16_ONE);

    /// Exactly `raw / 65536`; both impossible and certain are representable.
    pub const fn from_raw(raw: u32) -> Option<Self> {
        if raw <= Q16_ONE { Some(Self(raw)) } else { None }
    }

    fn selects(self, word: u64) -> bool {
        ((word >> 48) as u32) < self.0
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct TraitRule {
    pub min: u16,
    pub max: u16,
    /// How often a value is selected from ordered parent A rather than B.
    pub inherit_a: ProbabilityQ16,
    pub mutation: ProbabilityQ16,
    /// Upper bound on the size of an attempted signed integer change.
    pub max_delta: u16,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct ReproductionKey {
    pub world_seed: u64,
    /// A caller-assigned, stable, unique birth/creation ordinal per world.
    pub birth_ordinal: u64,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum RecombineError {
    InvalidLocusCount,
    InvertedBounds { locus: usize },
    ParentAOutsideBounds { locus: usize },
    ParentBOutsideBounds { locus: usize },
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Offspring<const N: usize> {
    pub values: [u16; N],
    /// Per-locus original parent selection, before any mutation.
    pub inherited_from_a: u64,
    /// A mutation was sampled and its configured delta was not zero.
    pub mutation_attempts: u64,
    /// The resulting value actually changed (boundary clamp can cancel it).
    pub effective_mutations: u64,
}

/// Recombine two explicitly ordered parents with no allocation or mutable RNG.
///
/// The caller must persist stable ordered identities, ordinal, trait rules and
/// replay schema/version alongside the saved world when it needs replay. Locus
/// order is schema, not semantic identity: reordering it changes selected
/// streams. Appending an unrelated valid locus does not change existing streams.
/// Invalid settings reject the entire child instead of truncating or repairing
/// parental data. This only uses integer arithmetic and explicitly wrapped
/// entropy expansion; it is not a security PRNG.
pub fn recombine_v1<const N: usize>(
    parent_a: &[u16; N],
    parent_b: &[u16; N],
    rules: &[TraitRule; N],
    key: ReproductionKey,
) -> Result<Offspring<N>, RecombineError> {
    if N == 0 || N > MAX_LOCI {
        return Err(RecombineError::InvalidLocusCount);
    }
    for i in 0..N {
        let r = rules[i];
        if r.min > r.max {
            return Err(RecombineError::InvertedBounds { locus: i });
        }
        if !(r.min..=r.max).contains(&parent_a[i]) {
            return Err(RecombineError::ParentAOutsideBounds { locus: i });
        }
        if !(r.min..=r.max).contains(&parent_b[i]) {
            return Err(RecombineError::ParentBOutsideBounds { locus: i });
        }
    }

    let key = mix64(key.world_seed ^ 0x0b61_966b_484b_d61d)
        ^ mix64(key.birth_ordinal ^ 0x39f0_47fe_e521_1247);
    let mut out = Offspring {
        values: [0; N],
        inherited_from_a: 0,
        mutation_attempts: 0,
        effective_mutations: 0,
    };
    for i in 0..N {
        let r = rules[i];
        let bit = 1_u64 << i;
        let from_a = r.inherit_a.selects(sample(key, i, 0));
        let inherited = if from_a {
            out.inherited_from_a |= bit;
            parent_a[i]
        } else {
            parent_b[i]
        };
        let mut value = inherited;
        if r.max_delta != 0 && r.mutation.selects(sample(key, i, 1)) {
            out.mutation_attempts |= bit;
            let sign = if sample(key, i, 2) & 1 == 0 { -1 } else { 1 };
            let magnitude = 1 + scale_word(sample(key, i, 3), r.max_delta);
            let changed = i32::from(inherited) + sign * i32::from(magnitude);
            value = changed.clamp(i32::from(r.min), i32::from(r.max)) as u16;
            if inherited != value {
                out.effective_mutations |= bit;
            }
        }
        out.values[i] = value;
    }
    Ok(out)
}

fn sample(key: u64, locus: usize, channel: u64) -> u64 {
    let lane = 1 + 4 * locus as u64 + channel;
    mix64(key.wrapping_add(lane.wrapping_mul(0x9e37_79b9_7f4a_7c15)))
}

/// Bounded, constant-time multiply-high range scaling into [0, bound).
/// Bucket populations differ by at most one word, with no retry/loop.
fn scale_word(word: u64, bound: u16) -> u16 {
    ((u128::from(word) * u128::from(bound)) >> 64) as u16
}

fn mix64(mut word: u64) -> u64 {
    word = (word ^ (word >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    word = (word ^ (word >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    word ^ (word >> 31)
}

#[cfg(test)]
mod tests {
    use super::*;

    const KEY: ReproductionKey = ReproductionKey { world_seed: 4507, birth_ordinal: 27 };
    const RULE: TraitRule = TraitRule {
        min: 0,
        max: u16::MAX,
        inherit_a: ProbabilityQ16::HALF,
        mutation: ProbabilityQ16::NEVER,
        max_delta: 0,
    };

    #[test]
    fn exact_threshold_endpoints_and_parent_selection() {
        assert_eq!(ProbabilityQ16::from_raw(65_537), None);
        assert_eq!(ProbabilityQ16::from_raw(65_536), Some(ProbabilityQ16::ALWAYS));
        let rules = [
            TraitRule { inherit_a: ProbabilityQ16::ALWAYS, ..RULE },
            TraitRule { inherit_a: ProbabilityQ16::NEVER, ..RULE },
            TraitRule { inherit_a: ProbabilityQ16::ALWAYS, ..RULE },
        ];
        let out = recombine_v1(&[0, 1, 65535], &[9, 15, 8], &rules, KEY).unwrap();
        assert_eq!(out.values, [0, 15, 65535]);
        assert_eq!(out.inherited_from_a, 0b101);
        assert_eq!(out.mutation_attempts, 0);
        assert_eq!(out.effective_mutations, 0);
    }

    #[test]
    fn attempted_and_effective_mutations_are_distinct() {
        let locked = TraitRule {
            min: 100,
            max: 100,
            mutation: ProbabilityQ16::ALWAYS,
            max_delta: u16::MAX,
            ..RULE
        };
        let other = TraitRule {
            mutation: ProbabilityQ16::ALWAYS,
            max_delta: 1,
            ..RULE
        };
        let disabled = TraitRule { max_delta: 0, ..other };
        let out = recombine_v1(&[100, 90, 99], &[100, 90, 99], &[locked, other, disabled], KEY).unwrap();
        assert_eq!(out.mutation_attempts, 0b011);
        assert_eq!(out.effective_mutations, 0b010);
        assert_eq!(out.values[0], 100);
        assert_eq!(out.values[1].abs_diff(90), 1);
        assert_eq!(out.values[2], 99);
    }

    #[test]
    fn invalid_inputs_reject_entire_child_and_count_is_bounded() {
        assert_eq!(recombine_v1(&[],&[],&[],KEY), Err(RecombineError::InvalidLocusCount));
        assert_eq!(recombine_v1(&[0;65],&[0;65],&[RULE;65],KEY), Err(RecombineError::InvalidLocusCount));
        let bounded = TraitRule { min: 100, max: 200, ..RULE };
        let inverted = TraitRule { min: 200, max: 100, ..RULE };
        assert_eq!(recombine_v1(&[1, 101],&[1,101],&[RULE,inverted],KEY),
                   Err(RecombineError::InvertedBounds { locus:1 }));
        assert_eq!(recombine_v1(&[1, 999],&[1,101],&[RULE,bounded],KEY),
                   Err(RecombineError::ParentAOutsideBounds { locus:1 }));
        assert_eq!(recombine_v1(&[1, 101],&[1,999],&[RULE,bounded],KEY),
                   Err(RecombineError::ParentBOutsideBounds { locus:1 }));
    }

    #[test]
    fn exactly_sixty_four_loci_uses_highest_mask_bit() {
        let all = TraitRule {
            inherit_a: ProbabilityQ16::ALWAYS,
            mutation: ProbabilityQ16::ALWAYS,
            max_delta: 1,
            ..RULE
        };
        let out = recombine_v1(&[100;64],&[101;64],&[all;64],KEY).unwrap();
        assert_eq!(out.inherited_from_a, u64::MAX);
        assert_eq!(out.effective_mutations, u64::MAX);
        assert!(out.values.iter().all(|x| x.abs_diff(100)==1));
    }

    #[test]
    fn independent_streams_ignore_appended_loci_or_an_unrelated_rule_change() {
        let mutable = TraitRule { mutation: ProbabilityQ16::HALF, max_delta: 15, ..RULE };
        let stem = recombine_v1(&[123,234], &[321,432], &[mutable;2],KEY).unwrap();
        let appended = recombine_v1(&[123,234,151], &[321,432,210], &[mutable;3],KEY).unwrap();
        let altered = recombine_v1(&[123,234], &[321,432], &[RULE,mutable],KEY).unwrap();
        assert_eq!(stem.values[..],appended.values[..2]);
        assert_eq!(stem.inherited_from_a,appended.inherited_from_a & 3);
        assert_eq!(stem.mutation_attempts,appended.mutation_attempts & 3);
        assert_eq!(stem.effective_mutations,appended.effective_mutations & 3);
        assert_eq!(stem.values[1],altered.values[1]);
        assert_eq!(stem.mutation_attempts & 2,altered.mutation_attempts & 2);
    }

    #[test]
    fn deterministic_bounded_replay_includes_large_unsigned_ordinals() {
        let rules = [
            TraitRule { min:1,max:200,mutation:ProbabilityQ16::HALF,max_delta:16,..RULE },
            TraitRule { min:0,max:u16::MAX,mutation:ProbabilityQ16::ALWAYS,max_delta:u16::MAX,..RULE },
        ];
        let mut seen_masks = 0_u8;
        for i in 0_u64..512 {
            let key = ReproductionKey { world_seed: i ^ KEY.world_seed,
                birth_ordinal: u64::MAX - i };
            let a = [5, u16::MAX];
            let b = [195, 0];
            let out = recombine_v1(&a,&b,&rules,key).unwrap();
            assert_eq!(out,recombine_v1(&a,&b,&rules,key).unwrap());
            seen_masks |= 1 << out.inherited_from_a;
            for j in 0..2 {
                let bit = 1 << j;
                let original = if out.inherited_from_a & bit != 0 {a[j]} else {b[j]};
                assert!((rules[j].min..=rules[j].max).contains(&out.values[j]));
                assert!(out.values[j].abs_diff(original) <= rules[j].max_delta);
                assert_eq!(out.effective_mutations & bit != 0, out.values[j] != original);
            }
        }
        assert_eq!(seen_masks, 0b1111);
    }
}

// ===========================================================================
// HEREDITAS v2 — Versioned genomes, phenotypes, neuroevolution & lineages
// (100% additive extension over v1 `recombine_v1`; zero breaking changes)
// ===========================================================================

use std::collections::BTreeMap;

/// Format version for HEREDITAS v2 genome descriptors.
pub const HEREDITAS_V2_VERSION: u16 = 2;
/// Hard cap on genes per schema.
pub const MAX_GENES: usize = 128;
/// Hard cap on retained lineage records per registry.
pub const MAX_LINEAGE_RECORDS: usize = 65_536;

/// Crossover policy for two-parent sexual reproduction.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum CrossoverMode {
    Uniform = 0,
    SinglePoint = 1,
    TwoPoint = 2,
}

/// Dominance / mixing rule for numeric & categorical genes.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum DominanceRule {
    Average = 0,
    DominantA = 1,
    DominantB = 2,
    RandomAllele = 3,
    Max = 4,
    Min = 5,
}

/// One typed gene specification in a versioned `GenomeSchema`.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum GeneSpec {
    NumericRange {
        gene_id: u16,
        min: f32,
        max: f32,
        default: f32,
        mutation_sigma: f32,
        dominance: DominanceRule,
    },
    Categorical {
        gene_id: u16,
        variant_count: u16,
        default: u16,
        mutation_rate: f32,
    },
}

/// Validated versioned schema shared by a species/population.
#[derive(Debug, Clone, PartialEq)]
pub struct GenomeSchema {
    pub version: u16,
    pub schema_id: u64,
    pub genes: Vec<GeneSpec>,
}

/// Gene value stored inside a `Genome`.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum GeneValue {
    Numeric(f32),
    Categorical(u16),
}

/// Optional neuroevolution descriptor linking HEREDITAS to CORTEX without cyclic deps.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct NeuralGenomeDescriptor {
    pub hidden_count: u16,
    pub avg_fan_in: u16,
    pub recurrent: bool,
    pub learning_rate: f32,
    pub trace_decay: f32,
    pub reward_sensitivity: f32,
    pub exploration_rate: f32,
    pub weight_seed: u64,
}

impl NeuralGenomeDescriptor {
    pub fn validate(&self, max_hidden: usize, max_fan_in: usize) -> Result<(), GenomeError> {
        if self.hidden_count == 0
            || usize::from(self.hidden_count) > max_hidden
            || self.avg_fan_in == 0
            || usize::from(self.avg_fan_in) > max_fan_in
        {
            return Err(GenomeError::NeuralCapExceeded);
        }
        if !self.learning_rate.is_finite()
            || !(0.0..=1.0).contains(&self.learning_rate)
            || !self.trace_decay.is_finite()
            || !(0.0..=1.0).contains(&self.trace_decay)
            || !self.reward_sensitivity.is_finite()
            || !(0.0..=4.0).contains(&self.reward_sensitivity)
            || !self.exploration_rate.is_finite()
            || !(0.0..=1.0).contains(&self.exploration_rate)
        {
            return Err(GenomeError::NonFiniteOrOutOfRange);
        }
        Ok(())
    }
}

/// Stable lineage identifier.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct LineageId(pub u64);

/// Inherited genotype strictly separate from acquired phenotype or learned memory/weights.
#[derive(Debug, Clone, PartialEq)]
pub struct Genome {
    pub version: u16,
    pub schema_id: u64,
    pub schema_hash: u64,
    pub lineage_id: LineageId,
    pub parent_a: Option<LineageId>,
    pub parent_b: Option<LineageId>,
    pub generation: u32,
    pub values: Vec<GeneValue>,
    pub neural: Option<NeuralGenomeDescriptor>,
}

/// Expressed phenotype computed deterministically from genotype + host environment modifiers.
#[derive(Debug, Clone, PartialEq)]
pub struct Phenotype {
    pub lineage_id: LineageId,
    pub schema_hash: u64,
    pub numeric_traits: Vec<f32>,
    pub categorical_traits: Vec<u16>,
    pub neural: Option<NeuralGenomeDescriptor>,
}

/// Compact lineage history entry.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct LineageRecord {
    pub id: LineageId,
    pub parent_a: Option<LineageId>,
    pub parent_b: Option<LineageId>,
    pub generation: u32,
    pub birth_tick: u64,
}

/// Population-level genetic diversity summary.
#[derive(Debug, Clone, PartialEq)]
pub struct DiversitySummary {
    pub population_size: usize,
    pub unique_lineages: usize,
    pub max_generation: u32,
    pub trait_means: Vec<f32>,
    pub trait_variances: Vec<f32>,
    pub trait_mins: Vec<f32>,
    pub trait_maxs: Vec<f32>,
    /// Fraction of sampled pairs sharing at least one immediate parent (0..=1).
    pub sampled_kinship: f32,
}

/// Errors returned by HEREDITAS v2 operations.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum GenomeError {
    UnsupportedVersion,
    InvalidSchema,
    SchemaMismatch,
    GeneCountMismatch,
    GeneTypeMismatch,
    NonFiniteOrOutOfRange,
    InvalidMutationRate,
    NeuralCapExceeded,
    InvalidParentLineage,
    LineageCapExceeded,
    EmptyPopulation,
}

impl GenomeSchema {
    pub fn validate(&self) -> Result<(), GenomeError> {
        if self.version != HEREDITAS_V2_VERSION {
            return Err(GenomeError::UnsupportedVersion);
        }
        if self.schema_id == 0 || self.genes.is_empty() || self.genes.len() > MAX_GENES {
            return Err(GenomeError::InvalidSchema);
        }
        let mut seen_ids = Vec::with_capacity(self.genes.len());
        for g in &self.genes {
            match *g {
                GeneSpec::NumericRange {
                    gene_id,
                    min,
                    max,
                    default,
                    mutation_sigma,
                    ..
                } => {
                    if seen_ids.contains(&gene_id) {
                        return Err(GenomeError::InvalidSchema);
                    }
                    seen_ids.push(gene_id);
                    if !min.is_finite()
                        || !max.is_finite()
                        || !default.is_finite()
                        || !mutation_sigma.is_finite()
                        || min > max
                        || !(min..=max).contains(&default)
                        || mutation_sigma < 0.0
                    {
                        return Err(GenomeError::NonFiniteOrOutOfRange);
                    }
                }
                GeneSpec::Categorical {
                    gene_id,
                    variant_count,
                    default,
                    mutation_rate,
                } => {
                    if seen_ids.contains(&gene_id) {
                        return Err(GenomeError::InvalidSchema);
                    }
                    seen_ids.push(gene_id);
                    if variant_count == 0
                        || default >= variant_count
                        || !mutation_rate.is_finite()
                        || !(0.0..=1.0).contains(&mutation_rate)
                    {
                        return Err(GenomeError::InvalidSchema);
                    }
                }
            }
        }
        Ok(())
    }

    /// Deterministic FNV-1a fingerprint binding genome payloads to exact schema semantics.
    pub fn schema_hash(&self) -> u64 {
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fn mix(h: &mut u64, bytes: &[u8]) {
            for &b in bytes {
                *h ^= u64::from(b);
                *h = h.wrapping_mul(0x100_0000_01b3);
            }
        }
        mix(&mut h, &self.version.to_le_bytes());
        mix(&mut h, &self.schema_id.to_le_bytes());
        mix(&mut h, &(self.genes.len() as u32).to_le_bytes());
        for g in &self.genes {
            match *g {
                GeneSpec::NumericRange {
                    gene_id,
                    min,
                    max,
                    dominance,
                    ..
                } => {
                    mix(&mut h, &[0u8, dominance as u8]);
                    mix(&mut h, &gene_id.to_le_bytes());
                    mix(&mut h, &min.to_bits().to_le_bytes());
                    mix(&mut h, &max.to_bits().to_le_bytes());
                }
                GeneSpec::Categorical {
                    gene_id,
                    variant_count,
                    ..
                } => {
                    mix(&mut h, &[1u8]);
                    mix(&mut h, &gene_id.to_le_bytes());
                    mix(&mut h, &variant_count.to_le_bytes());
                }
            }
        }
        h
    }

    pub fn default_genome(
        &self,
        lineage_id: LineageId,
        neural: Option<NeuralGenomeDescriptor>,
    ) -> Result<Genome, GenomeError> {
        self.validate()?;
        let values = self
            .genes
            .iter()
            .map(|g| match *g {
                GeneSpec::NumericRange { default, .. } => GeneValue::Numeric(default),
                GeneSpec::Categorical { default, .. } => GeneValue::Categorical(default),
            })
            .collect();
        let g = Genome {
            version: self.version,
            schema_id: self.schema_id,
            schema_hash: self.schema_hash(),
            lineage_id,
            parent_a: None,
            parent_b: None,
            generation: 0,
            values,
            neural,
        };
        g.validate(self)?;
        Ok(g)
    }
}

impl Genome {
    pub fn validate(&self, schema: &GenomeSchema) -> Result<(), GenomeError> {
        schema.validate()?;
        if self.version != schema.version
            || self.schema_id != schema.schema_id
            || self.schema_hash != schema.schema_hash()
        {
            return Err(GenomeError::SchemaMismatch);
        }
        if self.values.len() != schema.genes.len() {
            return Err(GenomeError::GeneCountMismatch);
        }
        for (val, spec) in self.values.iter().zip(&schema.genes) {
            match (*val, *spec) {
                (GeneValue::Numeric(v), GeneSpec::NumericRange { min, max, .. }) => {
                    if !v.is_finite() || !(min..=max).contains(&v) {
                        return Err(GenomeError::NonFiniteOrOutOfRange);
                    }
                }
                (GeneValue::Categorical(v), GeneSpec::Categorical { variant_count, .. }) => {
                    if v >= variant_count {
                        return Err(GenomeError::NonFiniteOrOutOfRange);
                    }
                }
                _ => return Err(GenomeError::GeneTypeMismatch),
            }
        }
        if let Some(ref nd) = self.neural {
            nd.validate(512, 64)?;
        }
        Ok(())
    }
}

/// Deterministic genotype-to-phenotype expression strictly separate from learned state.
pub fn express_phenotype(
    schema: &GenomeSchema,
    genome: &Genome,
    numeric_modifiers: &[f32],
) -> Result<Phenotype, GenomeError> {
    genome.validate(schema)?;
    let mut numeric_traits = Vec::new();
    let mut categorical_traits = Vec::new();
    let mut mod_idx = 0usize;
    for (val, spec) in genome.values.iter().zip(&schema.genes) {
        match (*val, *spec) {
            (GeneValue::Numeric(v), GeneSpec::NumericRange { min, max, .. }) => {
                let m = numeric_modifiers.get(mod_idx).copied().unwrap_or(0.0);
                mod_idx += 1;
                if !m.is_finite() {
                    return Err(GenomeError::NonFiniteOrOutOfRange);
                }
                numeric_traits.push((v + m).clamp(min, max));
            }
            (GeneValue::Categorical(v), GeneSpec::Categorical { .. }) => {
                categorical_traits.push(v);
            }
            _ => return Err(GenomeError::GeneTypeMismatch),
        }
    }
    Ok(Phenotype {
        lineage_id: genome.lineage_id,
        schema_hash: genome.schema_hash,
        numeric_traits,
        categorical_traits,
        neural: genome.neural,
    })
}

/// Bounded mutation policy shared by asexual and sexual reproduction.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct MutationPolicy {
    pub gene_mutation_prob: f32,
    pub mutate_neural: bool,
    pub neural_lr_sigma: f32,
    pub neural_hidden_step: i16,
    pub max_neural_hidden: usize,
    pub max_neural_fan_in: usize,
}

impl Default for MutationPolicy {
    fn default() -> Self {
        Self {
            gene_mutation_prob: 0.15,
            mutate_neural: true,
            neural_lr_sigma: 0.02,
            neural_hidden_step: 0,
            max_neural_hidden: 128,
            max_neural_fan_in: 32,
        }
    }
}

impl MutationPolicy {
    pub fn validate(&self) -> Result<(), GenomeError> {
        if !self.gene_mutation_prob.is_finite()
            || !(0.0..=1.0).contains(&self.gene_mutation_prob)
            || !self.neural_lr_sigma.is_finite()
            || !(0.0..=0.5).contains(&self.neural_lr_sigma)
            || self.max_neural_hidden == 0
            || self.max_neural_hidden > 512
            || self.max_neural_fan_in == 0
            || self.max_neural_fan_in > 64
        {
            return Err(GenomeError::InvalidMutationRate);
        }
        Ok(())
    }
}

fn rand_f32_01(word: u64) -> f32 {
    (word >> 40) as f32 / ((1u32 << 24) as f32)
}

fn rand_signed(word: u64) -> f32 {
    rand_f32_01(word) * 2.0 - 1.0
}

/// Asexual cloning with deterministic bounded mutation (no learned state copied).
pub fn reproduce_asexual(
    schema: &GenomeSchema,
    parent: &Genome,
    child_lineage: LineageId,
    policy: MutationPolicy,
    key: ReproductionKey,
) -> Result<Genome, GenomeError> {
    parent.validate(schema)?;
    policy.validate()?;
    let seed = mix64(key.world_seed ^ 0x517c_c1b7_2722_0a95)
        ^ mix64(key.birth_ordinal ^ 0x9e37_79b9_7f4a_7c15);
    let mut values = Vec::with_capacity(parent.values.len());
    for (i, (&pv, spec)) in parent.values.iter().zip(&schema.genes).enumerate() {
        values.push(mutate_gene(pv, *spec, policy.gene_mutation_prob, sample(seed, i, 0), sample(seed, i, 1)));
    }
    let neural = parent.neural.map(|nd| mutate_neural(nd, policy, seed));
    let child = Genome {
        version: schema.version,
        schema_id: schema.schema_id,
        schema_hash: schema.schema_hash(),
        lineage_id: child_lineage,
        parent_a: Some(parent.lineage_id),
        parent_b: None,
        generation: parent.generation.saturating_add(1),
        values,
        neural,
    };
    child.validate(schema)?;
    Ok(child)
}

/// Two-parent deterministic recombination + bounded mutation (no learned state copied).
pub fn reproduce_sexual(
    schema: &GenomeSchema,
    parent_a: &Genome,
    parent_b: &Genome,
    child_lineage: LineageId,
    crossover: CrossoverMode,
    policy: MutationPolicy,
    key: ReproductionKey,
) -> Result<Genome, GenomeError> {
    parent_a.validate(schema)?;
    parent_b.validate(schema)?;
    policy.validate()?;
    let n = schema.genes.len();
    let seed = mix64(key.world_seed ^ 0x243f_6a88_85a3_08d3)
        ^ mix64(key.birth_ordinal ^ 0x1319_8a2e_0370_7344);
    let cut1 = (mix64(seed ^ 1) as usize) % n;
    let cut2 = (mix64(seed ^ 2) as usize) % n;
    let (lo, hi) = if cut1 <= cut2 { (cut1, cut2) } else { (cut2, cut1) };

    let mut values = Vec::with_capacity(n);
    for i in 0..n {
        let pick_a = match crossover {
            CrossoverMode::Uniform => (sample(seed, i, 0) & 1) == 0,
            CrossoverMode::SinglePoint => i < cut1,
            CrossoverMode::TwoPoint => i < lo || i >= hi,
        };
        let combined = match (parent_a.values[i], parent_b.values[i], schema.genes[i]) {
            (
                GeneValue::Numeric(va),
                GeneValue::Numeric(vb),
                GeneSpec::NumericRange { min, max, dominance, .. },
            ) => {
                let raw = match dominance {
                    DominanceRule::Average => (va + vb) * 0.5,
                    DominanceRule::DominantA => va,
                    DominanceRule::DominantB => vb,
                    DominanceRule::RandomAllele => if pick_a { va } else { vb },
                    DominanceRule::Max => va.max(vb),
                    DominanceRule::Min => va.min(vb),
                };
                GeneValue::Numeric(raw.clamp(min, max))
            }
            (GeneValue::Categorical(va), GeneValue::Categorical(vb), GeneSpec::Categorical { .. }) => {
                GeneValue::Categorical(if pick_a { va } else { vb })
            }
            _ => return Err(GenomeError::GeneTypeMismatch),
        };
        values.push(mutate_gene(
            combined,
            schema.genes[i],
            policy.gene_mutation_prob,
            sample(seed, i, 2),
            sample(seed, i, 3),
        ));
    }

    let neural = match (parent_a.neural, parent_b.neural) {
        (Some(na), Some(nb)) => {
            let pick = (mix64(seed ^ 0xbeef) & 1) == 0;
            let base = NeuralGenomeDescriptor {
                hidden_count: if pick { na.hidden_count } else { nb.hidden_count },
                avg_fan_in: if pick { na.avg_fan_in } else { nb.avg_fan_in },
                recurrent: if pick { na.recurrent } else { nb.recurrent },
                learning_rate: (na.learning_rate + nb.learning_rate) * 0.5,
                trace_decay: (na.trace_decay + nb.trace_decay) * 0.5,
                reward_sensitivity: (na.reward_sensitivity + nb.reward_sensitivity) * 0.5,
                exploration_rate: (na.exploration_rate + nb.exploration_rate) * 0.5,
                weight_seed: mix64(na.weight_seed ^ nb.weight_seed ^ seed),
            };
            Some(mutate_neural(base, policy, seed))
        }
        (Some(n), None) | (None, Some(n)) => Some(mutate_neural(n, policy, seed)),
        (None, None) => None,
    };

    let child = Genome {
        version: schema.version,
        schema_id: schema.schema_id,
        schema_hash: schema.schema_hash(),
        lineage_id: child_lineage,
        parent_a: Some(parent_a.lineage_id),
        parent_b: Some(parent_b.lineage_id),
        generation: parent_a.generation.max(parent_b.generation).saturating_add(1),
        values,
        neural,
    };
    child.validate(schema)?;
    Ok(child)
}

fn mutate_gene(val: GeneValue, spec: GeneSpec, prob: f32, r_prob: u64, r_mag: u64) -> GeneValue {
    match (val, spec) {
        (GeneValue::Numeric(v), GeneSpec::NumericRange { min, max, mutation_sigma, .. }) => {
            if mutation_sigma > 0.0 && rand_f32_01(r_prob) < prob {
                let delta = rand_signed(r_mag) * mutation_sigma;
                GeneValue::Numeric((v + delta).clamp(min, max))
            } else {
                GeneValue::Numeric(v)
            }
        }
        (GeneValue::Categorical(v), GeneSpec::Categorical { variant_count, mutation_rate, .. }) => {
            let eff_rate = mutation_rate.max(prob * 0.25).min(1.0);
            if variant_count > 1 && rand_f32_01(r_prob) < eff_rate {
                GeneValue::Categorical((r_mag as u16) % variant_count)
            } else {
                GeneValue::Categorical(v)
            }
        }
        other => other.0,
    }
}

fn mutate_neural(mut nd: NeuralGenomeDescriptor, policy: MutationPolicy, seed: u64) -> NeuralGenomeDescriptor {
    if !policy.mutate_neural {
        return nd;
    }
    let w1 = mix64(seed ^ 0xA001);
    let w2 = mix64(seed ^ 0xA002);
    let w3 = mix64(seed ^ 0xA003);
    if rand_f32_01(w1) < policy.gene_mutation_prob {
        nd.learning_rate = (nd.learning_rate + rand_signed(w2) * policy.neural_lr_sigma).clamp(0.0, 1.0);
        nd.exploration_rate = (nd.exploration_rate + rand_signed(w3) * 0.05).clamp(0.0, 1.0);
    }
    if policy.neural_hidden_step > 0 && rand_f32_01(mix64(seed ^ 0xA004)) < policy.gene_mutation_prob {
        let dir: i32 = if (w1 & 1) == 0 { -1 } else { 1 };
        let next_h = i32::from(nd.hidden_count) + dir * i32::from(policy.neural_hidden_step);
        nd.hidden_count = next_h.clamp(1, policy.max_neural_hidden as i32) as u16;
    }
    nd.avg_fan_in = nd.avg_fan_in.clamp(1, policy.max_neural_fan_in as u16);
    nd
}

/// Bounded lineage graph tracking parent relationships and generation history.
#[derive(Debug, Clone)]
pub struct LineageRegistry {
    max_records: usize,
    next_id: u64,
    records: BTreeMap<LineageId, LineageRecord>,
}

impl LineageRegistry {
    pub fn new(max_records: usize) -> Self {
        Self {
            max_records: max_records.clamp(1, MAX_LINEAGE_RECORDS),
            next_id: 1,
            records: BTreeMap::new(),
        }
    }

    pub fn len(&self) -> usize {
        self.records.len()
    }

    pub fn is_empty(&self) -> bool {
        self.records.is_empty()
    }

    pub fn get(&self, id: LineageId) -> Option<&LineageRecord> {
        self.records.get(&id)
    }

    pub fn iter(&self) -> impl Iterator<Item = &LineageRecord> {
        self.records.values()
    }

    pub fn register_founder(&mut self, birth_tick: u64) -> Result<LineageId, GenomeError> {
        if self.records.len() >= self.max_records {
            return Err(GenomeError::LineageCapExceeded);
        }
        let id = LineageId(self.next_id);
        self.next_id = self.next_id.checked_add(1).ok_or(GenomeError::LineageCapExceeded)?;
        self.records.insert(
            id,
            LineageRecord {
                id,
                parent_a: None,
                parent_b: None,
                generation: 0,
                birth_tick,
            },
        );
        Ok(id)
    }

    pub fn register_offspring(
        &mut self,
        parent_a: LineageId,
        parent_b: Option<LineageId>,
        birth_tick: u64,
    ) -> Result<LineageId, GenomeError> {
        if self.records.len() >= self.max_records {
            return Err(GenomeError::LineageCapExceeded);
        }
        let ga = self.records.get(&parent_a).ok_or(GenomeError::InvalidParentLineage)?.generation;
        let gb = match parent_b {
            Some(pb) => self.records.get(&pb).ok_or(GenomeError::InvalidParentLineage)?.generation,
            None => ga,
        };
        let id = LineageId(self.next_id);
        self.next_id = self.next_id.checked_add(1).ok_or(GenomeError::LineageCapExceeded)?;
        self.records.insert(
            id,
            LineageRecord {
                id,
                parent_a: Some(parent_a),
                parent_b,
                generation: ga.max(gb).saturating_add(1),
                birth_tick,
            },
        );
        Ok(id)
    }

    /// Reinsert a decoded record while checking cap & avoiding silent overwrite.
    pub fn restore_record(&mut self, rec: LineageRecord) -> Result<(), GenomeError> {
        if rec.id.0 == 0 {
            return Err(GenomeError::InvalidParentLineage);
        }
        if self.records.len() >= self.max_records && !self.records.contains_key(&rec.id) {
            return Err(GenomeError::LineageCapExceeded);
        }
        if rec.id.0 >= self.next_id {
            self.next_id = rec.id.0.saturating_add(1);
        }
        self.records.insert(rec.id, rec);
        Ok(())
    }
}

/// Compute honest genetic diversity statistics over a population slice.
pub fn summarize_diversity(schema: &GenomeSchema, population: &[Genome]) -> Result<DiversitySummary, GenomeError> {
    schema.validate()?;
    if population.is_empty() {
        return Err(GenomeError::EmptyPopulation);
    }
    let numeric_count = schema
        .genes
        .iter()
        .filter(|g| matches!(g, GeneSpec::NumericRange { .. }))
        .count();
    let mut means = vec![0.0f32; numeric_count];
    let mut mins = vec![f32::INFINITY; numeric_count];
    let mut maxs = vec![f32::NEG_INFINITY; numeric_count];
    let mut max_gen = 0u32;
    let mut unique = std::collections::BTreeSet::new();

    for g in population {
        unique.insert(g.lineage_id);
        if g.generation > max_gen {
            max_gen = g.generation;
        }
        let mut ni = 0usize;
        for val in &g.values {
            if let GeneValue::Numeric(v) = *val {
                means[ni] += v;
                if v < mins[ni] {
                    mins[ni] = v;
                }
                if v > maxs[ni] {
                    maxs[ni] = v;
                }
                ni += 1;
            }
        }
    }
    let n_f = population.len() as f32;
    for m in &mut means {
        *m /= n_f;
    }
    let mut vars = vec![0.0f32; numeric_count];
    for g in population {
        let mut ni = 0usize;
        for val in &g.values {
            if let GeneValue::Numeric(v) = *val {
                let d = v - means[ni];
                vars[ni] += d * d;
                ni += 1;
            }
        }
    }
    for v in &mut vars {
        *v /= n_f;
    }

    // Bounded sampled kinship across adjacent pairs.
    let sample_pairs = population.len().saturating_sub(1).min(256);
    let mut shared = 0usize;
    for i in 0..sample_pairs {
        let a = &population[i];
        let b = &population[i + 1];
        let same_pa = a.parent_a.is_some() && (a.parent_a == b.parent_a || a.parent_a == b.parent_b);
        let same_pb = a.parent_b.is_some() && (a.parent_b == b.parent_a || a.parent_b == b.parent_b);
        if same_pa || same_pb {
            shared += 1;
        }
    }
    let sampled_kinship = if sample_pairs == 0 {
        0.0
    } else {
        shared as f32 / sample_pairs as f32
    };

    Ok(DiversitySummary {
        population_size: population.len(),
        unique_lineages: unique.len(),
        max_generation: max_gen,
        trait_means: means,
        trait_variances: vars,
        trait_mins: mins,
        trait_maxs: maxs,
        sampled_kinship,
    })
}

/// Clearly separated research-mode fitness selection harness (distinct from ecological natural selection).
pub struct ResearchFitnessHarness;

impl ResearchFitnessHarness {
    /// Select top-performing individuals with elitism and produce the next generation.
    pub fn evolve_generation(
        schema: &GenomeSchema,
        population: &[Genome],
        fitness_scores: &[f32],
        elitism: usize,
        policy: MutationPolicy,
        world_seed: u64,
        birth_ordinal_base: u64,
        registry: &mut LineageRegistry,
        tick: u64,
    ) -> Result<Vec<Genome>, GenomeError> {
        if population.is_empty() || population.len() != fitness_scores.len() {
            return Err(GenomeError::EmptyPopulation);
        }
        let mut order: Vec<usize> = (0..population.len()).collect();
        order.sort_unstable_by(|&a, &b| {
            fitness_scores[b]
                .partial_cmp(&fitness_scores[a])
                .unwrap_or(std::cmp::Ordering::Equal)
                .then_with(|| a.cmp(&b))
        });
        let elite_n = elitism.min(population.len()).max(1);
        let mut next = Vec::with_capacity(population.len());
        for i in 0..elite_n {
            next.push(population[order[i]].clone());
        }
        let mut k = 0u64;
        while next.len() < population.len() {
            let pa = &population[order[(k as usize) % elite_n]];
            let pb = &population[order[((k as usize) + 1) % elite_n]];
            let lid = registry.register_offspring(pa.lineage_id, Some(pb.lineage_id), tick)?;
            let child = reproduce_sexual(
                schema,
                pa,
                pb,
                lid,
                CrossoverMode::Uniform,
                policy,
                ReproductionKey {
                    world_seed,
                    birth_ordinal: birth_ordinal_base.wrapping_add(k),
                },
            )?;
            next.push(child);
            k += 1;
        }
        Ok(next)
    }
}

#[cfg(test)]
mod v2_tests {
    use super::*;

    fn test_schema() -> GenomeSchema {
        GenomeSchema {
            version: HEREDITAS_V2_VERSION,
            schema_id: 404,
            genes: vec![
                GeneSpec::NumericRange {
                    gene_id: 1,
                    min: 0.0,
                    max: 1.0,
                    default: 0.25,
                    mutation_sigma: 0.12,
                    dominance: DominanceRule::Average,
                },
                GeneSpec::Categorical {
                    gene_id: 2,
                    variant_count: 4,
                    default: 0,
                    mutation_rate: 0.1,
                },
            ],
        }
    }

    #[test]
    fn v2_reproduction_determinism_bounds_and_lineage() {
        let schema = test_schema();
        let mut reg = LineageRegistry::new(128);
        let fa = reg.register_founder(0).unwrap();
        let fb = reg.register_founder(0).unwrap();
        let nd = NeuralGenomeDescriptor {
            hidden_count: 8,
            avg_fan_in: 4,
            recurrent: true,
            learning_rate: 0.1,
            trace_decay: 0.7,
            reward_sensitivity: 1.0,
            exploration_rate: 0.1,
            weight_seed: 99,
        };
        let pa = schema.default_genome(fa, Some(nd)).unwrap();
        let mut pb = schema.default_genome(fb, Some(nd)).unwrap();
        pb.values[0] = GeneValue::Numeric(0.85);

        let key = ReproductionKey { world_seed: 77, birth_ordinal: 1 };
        let c1 = reproduce_sexual(&schema, &pa, &pb, LineageId(3), CrossoverMode::Uniform, MutationPolicy::default(), key).unwrap();
        let c2 = reproduce_sexual(&schema, &pa, &pb, LineageId(3), CrossoverMode::Uniform, MutationPolicy::default(), key).unwrap();
        assert_eq!(c1, c2);
        assert_eq!(c1.generation, 1);
        assert_eq!(c1.parent_a, Some(fa));
        assert_eq!(c1.parent_b, Some(fb));
        assert_eq!(
            reg.register_offspring(LineageId(999), None, 1).unwrap_err(),
            GenomeError::InvalidParentLineage
        );
    }

    #[test]
    fn v2_multi_generation_selection_vs_neutral_control() {
        let schema = test_schema();
        let policy = MutationPolicy {
            gene_mutation_prob: 0.6,
            mutate_neural: true,
            neural_lr_sigma: 0.03,
            neural_hidden_step: 1,
            max_neural_hidden: 32,
            max_neural_fan_in: 16,
        };
        let mut reg_sel = LineageRegistry::new(4096);
        let mut reg_ctl = LineageRegistry::new(4096);
        let mut pop_sel = Vec::new();
        let mut pop_ctl = Vec::new();
        for i in 0..24 {
            let ls = reg_sel.register_founder(0).unwrap();
            let lc = reg_ctl.register_founder(0).unwrap();
            pop_sel.push(schema.default_genome(ls, None).unwrap());
            pop_ctl.push(schema.default_genome(lc, None).unwrap());
            let _ = i;
        }
        let start_mean = summarize_diversity(&schema, &pop_sel).unwrap().trait_means[0];
        for gen in 0..20u64 {
            let fit_sel: Vec<f32> = pop_sel
                .iter()
                .map(|g| match g.values[0] { GeneValue::Numeric(v) => v, _ => 0.0 })
                .collect();
            let fit_ctl = vec![1.0f32; pop_ctl.len()];
            pop_sel = ResearchFitnessHarness::evolve_generation(
                &schema, &pop_sel, &fit_sel, 6, policy, 1234, gen * 100, &mut reg_sel, gen + 1,
            )
            .unwrap();
            pop_ctl = ResearchFitnessHarness::evolve_generation(
                &schema, &pop_ctl, &fit_ctl, 6, policy, 1234, gen * 100, &mut reg_ctl, gen + 1,
            )
            .unwrap();
        }
        let sel_summary = summarize_diversity(&schema, &pop_sel).unwrap();
        let ctl_summary = summarize_diversity(&schema, &pop_ctl).unwrap();
        assert!(
            sel_summary.trait_means[0] > start_mean + 0.25 && sel_summary.trait_means[0] > ctl_summary.trait_means[0] + 0.15,
            "selection mean {} should exceed start {} and control {}",
            sel_summary.trait_means[0],
            start_mean,
            ctl_summary.trait_means[0]
        );
    }
}
