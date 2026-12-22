//! Cosmogenesis (`Profile::Cosmogenesis = 3`) — opt-in WorldForge VI subsystem.
//!
//! Zero external dependencies. Integer/fixed-point authoritative rules for
//! cross-platform determinism (x86_64 & ARM64). Preserves `Classic` and
//! `Continental` profiles completely untouched.

pub mod alchemy;
pub mod biosphere;
pub mod descriptor;
pub mod eval;
pub mod geology;
pub mod materials;
pub mod open_frontier;
pub mod physics;
pub mod pipeline;
pub mod plan;

pub use alchemy::{
    AlchemyConfig, AlchemySolver, ConservationLedger, FineCell, PatchResolution, PendingTransfer,
    ReactionEvent, SimPatch, SimTickReport, TransferReceipt, WheelTelemetry,
};
pub use biosphere::{
    BioCreature, BioSpecies, CausalEvent, ContentPackDesc, DiscoveryChain, DisturbanceEnvelope,
    DisturbanceKind, FloraNode, HabitatState, HintWalkerStats, StructureFamily, StructureSite,
    WorldEventLog,
};
pub use descriptor::{
    hash_domain, parse_legacy_seed, validate_descriptor, DescriptorError, ModifierFlags,
    WorldDescriptor, WorldIdentity, CODEC_VERSION, COSMO_GENERATOR_VERSION, DOMAIN_CLIMATE,
    DOMAIN_DECOR, DOMAIN_DRAINAGE, DOMAIN_HABITAT, DOMAIN_LANDMARKS, DOMAIN_PROVINCES,
    DOMAIN_RESOURCES, DOMAIN_ROCK, DOMAIN_STRUCTURES, DOMAIN_UPLIFT, DOMAIN_VOIDS,
};
pub use eval::{
    evaluate_coherence, run_negative_controls, run_twelve_world_pair, CohortReport,
    NegativeControlResult, WorldEvalMetrics, TWELVE_WORLD_SEEDS,
};
pub use geology::{
    DepositForm, DepositNode, GeologicalHistory, RockLayer, SubsurfaceHabitat, VoidKind,
};
pub use materials::{CosmoMatter, MaterialProps, MATERIAL_COUNT};
pub use open_frontier::{FrontierAddress, FrontierConfig, FrontierSample, OpenFrontier};
pub use physics::{
    BodyCollisionEvent, RigidBody, SupportGraph, SupportState, StructuralFailureEvent,
};
pub use pipeline::{
    compute_transitive_halos, verify_chunk_vs_reference, PassDigest, PassInspector, PassSpec,
    PIPELINE_PASS_COUNT,
};
pub use plan::{
    CellDecision, DrainageBasin, FaultCorridor, RegionPlan, ReservoirSpec, TerrainFamily,
    TunnelInterface, WorldPlan, MAX_PLAN_BYTES, MAX_PLAN_NODES,
};

use crate::chunk::Chunk;
use crate::genesis::{Cell, AREA};
use crate::worldforge::WorldKey;

/// Generate a complete chunk of baseline Cosmogenesis cells (using the
/// canonical 35-stage ordered pipeline with transitive halo margins).
pub fn generate_chunk(plan: &WorldPlan, chunk: Chunk) -> Option<[Cell; AREA]> {
    pipeline::generate_chunk_cells(plan, chunk)
}

/// Convert a legacy `WorldKey` into a default Cosmogenesis `WorldDescriptor`.
pub fn descriptor_from_key(key: WorldKey) -> WorldDescriptor {
    WorldDescriptor::new(key.size, key.seed, ModifierFlags::NONE)
}
