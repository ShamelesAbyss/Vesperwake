//! EIDOLITH — Operation Prometheus
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crate dependencies,
//! MSRV 1.70+. Companion research and engineering crate to `eidolith` v0.3.0
//! providing deterministic computational artistry, 3D-to-2D pixel-art baking,
//! skeletal animation, physical audio, and automated QA.

#![forbid(unsafe_code)]

pub mod anima;
pub mod argus;
pub mod chroma;
pub mod daedalus;
pub mod flora;
pub mod iconograph;
pub mod math;
pub mod morphos;
pub mod png;
pub mod sonora;

/// Crate generator version string recorded in DAEDALUS specs and reconstruction reports.
pub const PROMETHEUS_VERSION: &str = "prometheus-0.7.0";
