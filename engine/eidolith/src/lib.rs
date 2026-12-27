//! EIDOLITH Engine — From mathematics, worlds emerge.
#![forbid(unsafe_code)]

pub mod aegis;
// Keep the external signatures and implementation byte-for-byte at
// AION 2fd85630. Style exceptions apply only to the modules checked
// by tools/worldforge_pin.py. Game code remains under the regular lints.
#[cfg(feature = "aegis-resource")]
#[allow(clippy::unnecessary_map_or)]
pub mod aegis_governor;
#[cfg(feature = "atlas")]
pub mod atlas;
#[cfg(feature = "chronos")]
#[allow(clippy::drain_collect, clippy::type_complexity)]
pub mod chronos;
#[cfg(feature = "entropy")]
// ENTROPY stage 6 explicitly retains erodible mass on structural collapse.
#[allow(clippy::self_assignment)]
pub mod entropy;
#[cfg(feature = "genesis-alife")]
#[allow(clippy::unnecessary_map_or, clippy::collapsible_if, clippy::needless_range_loop)]
pub mod genesis_alife;
#[cfg(feature = "lumen-render")]
#[allow(clippy::unnecessary_map_or)]
pub mod lumen_aion;
pub mod nexus;
pub mod oracle;
pub mod agent_budget;
pub mod biosphere_v2;
#[allow(clippy::manual_clamp, clippy::too_many_arguments, clippy::type_complexity, clippy::unnecessary_map_or)]
pub mod cortex;
#[allow(clippy::too_many_arguments)]
pub mod hereditas;
#[allow(clippy::for_kv_map, clippy::type_complexity)]
pub mod hyperion;
#[allow(clippy::too_many_arguments)]
pub mod mnemosyne;
#[allow(clippy::unnecessary_map_or)]
pub mod noosphere_checkpoint;
#[allow(clippy::unnecessary_map_or)]
pub mod noosphere_learning;
pub mod noosphere_neural;
pub mod noosphere_telemetry;
#[allow(clippy::too_many_arguments)]
pub mod synapse;
pub mod boss_engine;
pub mod cataclysm;
pub mod chunk;
pub mod combat;
pub mod ecosystem;
pub mod fluid;
pub mod frame;
pub mod genesis;
pub mod kinetic;
pub mod kinetic_bodies;
pub mod kinetics_v2;
pub mod leviathan_bridge;
pub mod living_terrain;
pub mod content_pack;
pub mod lumen_atmosphere;
pub mod lumen_v2;
pub mod parallel;
pub mod projectiles;
pub mod resonance_acoustics;
pub mod living_planet;
pub mod materials;
pub mod render_cache;
pub mod resonance;
pub mod river_memory;
pub mod leat;
mod regional_sky;
mod field_recorder;
pub mod runtime;
pub mod sentinel;
pub mod strata;
pub mod velocity;
#[cfg(feature = "horizon-comparison")]
mod horizon_view;
mod river_glow;
mod river_view;
mod catchments;
mod stride;
pub mod vesper_world;
pub mod water_road;
pub mod water_sites;
pub mod trails;
pub mod wild;
mod marsh;
pub mod roots;
pub mod grove;
pub mod drift;
pub mod hearth;
pub mod kit;
mod hunt;
mod verge;
pub mod visibility;
pub mod world_geometry;
pub mod worldforge;
