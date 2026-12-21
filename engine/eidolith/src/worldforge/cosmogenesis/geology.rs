//! Underground geology, void mechanisms, subsurface habitats, and deposits.
//!
//! Models relative rock age (deposition -> deformation -> fault offset ->
//! intrusion -> erosion -> exposure), 4 distinct void formation mechanisms
//! plus an explicit solid-rock control, 5 visible underground habitats, and
//! 6 geological deposit formation types with measurable exposed hints.

use crate::worldforge::cosmogenesis::materials::CosmoMatter;

/// Rock history layer recorded in stratigraphic order (oldest first).
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct RockLayer {
    pub relative_age: u8,
    pub matter: CosmoMatter,
    pub thickness: i32,
    pub tilt_per_100: i32,
    pub soluble: bool,
    pub fossil_shell_band: bool,
}

/// Ordered sequence of geological events affecting a vertical section.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct GeologicalHistory {
    pub strata: Vec<RockLayer>,
    pub fault_offset_y: i32,
    pub has_intrusion: bool,
    pub sediment_blanket_depth: i32,
}

/// Four distinct underground void mechanisms + explicit solid-rock control.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
#[repr(u8)]
pub enum VoidKind {
    SolidControl = 0,
    FractureNetwork = 1,
    DissolutionChamber = 2,
    AbandonedRiverTube = 3,
    ThermalPocket = 4,
}

/// Distinct underground habitats selected from substrate, void shape, humidity,
/// roots, depth, temperature, and pressure.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
#[repr(u8)]
pub enum SubsurfaceHabitat {
    None = 0,
    RootChamber = 1,
    ClayGallery = 2,
    CrystalChamber = 3,
    DryTube = 4,
    HotIntrusion = 5,
}

impl SubsurfaceHabitat {
    pub const fn background_rgb(self) -> [u8; 3] {
        match self {
            Self::None => [20, 22, 28],
            Self::RootChamber => [42, 34, 26],
            Self::ClayGallery => [54, 42, 38],
            Self::CrystalChamber => [36, 30, 62],
            Self::DryTube => [58, 50, 40],
            Self::HotIntrusion => [64, 28, 22],
        }
    }

    pub const fn wall_matter(self) -> CosmoMatter {
        match self {
            Self::None => CosmoMatter::Stone,
            Self::RootChamber => CosmoMatter::Loam,
            Self::ClayGallery => CosmoMatter::WetClay,
            Self::CrystalChamber => CosmoMatter::CrystalHost,
            Self::DryTube => CosmoMatter::Chalk,
            Self::HotIntrusion => CosmoMatter::Basalt,
        }
    }
}

/// Six visibly distinct geological deposit formation types.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
#[repr(u8)]
pub enum DepositForm {
    SedimentaryBed = 0,
    CrossCuttingSeam = 1,
    LenticularLens = 2,
    HollowGeode = 3,
    IntrusiveContact = 4,
    TransportedPlacer = 5,
}

/// One deterministic deposit node with provenance and exposed-hint metadata.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct DepositNode {
    pub id: u64,
    pub form: DepositForm,
    pub x: i32,
    pub y: i32,
    pub host: CosmoMatter,
    pub grade: u8,
    pub orientation_deg: i16,
    pub branch_count: u8,
    pub hint_x: i32,
    pub hint_y: i32,
    pub hint_is_true_lead: bool,
}

/// Determine whether a stratigraphic band at `(x, y)` carries a continuous
/// fossil shell marker bed displaced cleanly across any fault corridor.
#[inline]
pub fn is_shell_band_at(depth_from_strata: i32, strata_phase: i32, fault_offset_y: i32) -> bool {
    let adjusted = depth_from_strata.wrapping_sub(fault_offset_y).wrapping_add(strata_phase);
    let band = adjusted.rem_euclid(48);
    (18..=20).contains(&band)
}
