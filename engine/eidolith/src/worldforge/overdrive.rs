//! WorldForge VII — OVERDRIVE (opt-in companion to Cosmogenesis VI).
//!
//! Preserves Classic, Continental, and VI Cosmogenesis defaults completely
//! untouched. Zero external dependencies. Integer/fixed-point authoritative state.

pub mod active_sim;
pub mod ai;
pub mod broken_ridge;
pub mod ecology_sim;
pub mod flight_recorder;
pub mod lighting;
pub mod view_cache;

pub use active_sim::{ActiveAlchemySolver, GasPressureEvent, ActiveSimStats};
pub use ai::{AiActor, AiGoal, AiSpeciesKind, LocomotionClass, MotionPhase};
pub use broken_ridge::{
    discover_broken_ridge_seed, run_broken_ridge_experiment, run_broken_ridge_on_generated_world,
    run_broken_ridge_synthetic_fixture, BrokenRidgeOutcome, BrokenRidgeSite,
};
pub use ecology_sim::{EcoPatch, EcoTickReport, EcologySim};
pub use flight_recorder::{FlightEvent, FlightRecorder, FlightTrigger};
pub use lighting::{LightEmitter, LightRgb, LightingField, LightingStats};
pub use view_cache::{RevisionedViewCache, ViewCacheKey, ViewCacheStats};
