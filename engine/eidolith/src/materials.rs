//! Canonical versioned material identity and translation tables (`#![forbid(unsafe_code)]`).
//!
//! Unifies historical `vesper_world::TILE_*` byte codes (`0..=5`) and M1
//! `living_planet::MaterialId` (`0..=7`) without direct numeric casts.
//! Distinguishes natural concealed Lumen seams from player-installed lamps,
//! and fails closed on unknown codes so unknown data never turns into `Air`.

use crate::living_planet::MaterialId;
use crate::vesper_world::{
    TILE_AIR, TILE_BEDROCK, TILE_EARTH, TILE_LUMEN, TILE_MOSS, TILE_STONE,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u16)]
pub enum CanonicalMaterial {
    Air = 0,
    Moss = 1,
    Earth = 2,
    Stone = 3,
    Bedrock = 4,
    NaturalLumenSeam = 5,
    InstalledLamp = 6,
    FlintDeposit = 7,
    CopperOre = 8,
    IronOre = 9,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MaterialDecodeError {
    UnknownLegacyTile(u8),
    UnknownM1MaterialId(u8),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MaterialBehavior {
    pub solid: bool,
    pub emits_light: bool,
    pub concealed_until_exposed: bool,
    pub hardness: u8,
    pub required_tool_tier: u8,
    pub yield_count: u8,
}

pub const fn material_behavior(mat: CanonicalMaterial) -> MaterialBehavior {
    match mat {
        CanonicalMaterial::Air => MaterialBehavior {
            solid: false,
            emits_light: false,
            concealed_until_exposed: false,
            hardness: 0,
            required_tool_tier: 0,
            yield_count: 0,
        },
        CanonicalMaterial::Moss => MaterialBehavior {
            solid: true,
            emits_light: false,
            concealed_until_exposed: false,
            hardness: 1,
            required_tool_tier: 0,
            yield_count: 1,
        },
        CanonicalMaterial::Earth => MaterialBehavior {
            solid: true,
            emits_light: false,
            concealed_until_exposed: false,
            hardness: 1,
            required_tool_tier: 0,
            yield_count: 1,
        },
        CanonicalMaterial::Stone => MaterialBehavior {
            solid: true,
            emits_light: false,
            concealed_until_exposed: false,
            hardness: 2,
            required_tool_tier: 0,
            yield_count: 1,
        },
        CanonicalMaterial::Bedrock => MaterialBehavior {
            solid: true,
            emits_light: false,
            concealed_until_exposed: false,
            hardness: u8::MAX,
            required_tool_tier: u8::MAX,
            yield_count: 0,
        },
        CanonicalMaterial::NaturalLumenSeam => MaterialBehavior {
            solid: true,
            emits_light: true,
            concealed_until_exposed: true,
            hardness: 3,
            required_tool_tier: 1,
            yield_count: 1,
        },
        CanonicalMaterial::InstalledLamp => MaterialBehavior {
            solid: true,
            emits_light: true,
            concealed_until_exposed: false,
            hardness: 1,
            required_tool_tier: 0,
            yield_count: 1,
        },
        CanonicalMaterial::FlintDeposit => MaterialBehavior {
            solid: true,
            emits_light: false,
            concealed_until_exposed: false,
            hardness: 2,
            required_tool_tier: 0,
            yield_count: 1,
        },
        CanonicalMaterial::CopperOre => MaterialBehavior {
            solid: true,
            emits_light: false,
            concealed_until_exposed: false,
            hardness: 3,
            required_tool_tier: 1,
            yield_count: 1,
        },
        CanonicalMaterial::IronOre => MaterialBehavior {
            solid: true,
            emits_light: false,
            concealed_until_exposed: false,
            hardness: 4,
            required_tool_tier: 2,
            yield_count: 1,
        },
    }
}

/// Explicit translation from legacy `vesper_world::TILE_*` byte code.
/// `is_player_placed` distinguishes a natural concealed Lumen seam from an installed lamp.
/// Fails closed on unknown tile codes (never silently returns `Air`).
pub const fn from_legacy_tile(
    raw: u8,
    is_player_placed: bool,
) -> Result<CanonicalMaterial, MaterialDecodeError> {
    match raw {
        TILE_AIR => Ok(CanonicalMaterial::Air),
        TILE_MOSS => Ok(CanonicalMaterial::Moss),
        TILE_EARTH => Ok(CanonicalMaterial::Earth),
        TILE_STONE => Ok(CanonicalMaterial::Stone),
        TILE_LUMEN => {
            if is_player_placed {
                Ok(CanonicalMaterial::InstalledLamp)
            } else {
                Ok(CanonicalMaterial::NaturalLumenSeam)
            }
        }
        TILE_BEDROCK => Ok(CanonicalMaterial::Bedrock),
        other => Err(MaterialDecodeError::UnknownLegacyTile(other)),
    }
}

/// Explicit projection to legacy `vesper_world::TILE_*` byte code.
/// Returns `None` for M1 mineral families so callers never silently truncate them.
pub const fn to_legacy_tile(mat: CanonicalMaterial) -> Option<u8> {
    match mat {
        CanonicalMaterial::Air => Some(TILE_AIR),
        CanonicalMaterial::Moss => Some(TILE_MOSS),
        CanonicalMaterial::Earth => Some(TILE_EARTH),
        CanonicalMaterial::Stone => Some(TILE_STONE),
        CanonicalMaterial::NaturalLumenSeam | CanonicalMaterial::InstalledLamp => Some(TILE_LUMEN),
        CanonicalMaterial::Bedrock => Some(TILE_BEDROCK),
        CanonicalMaterial::FlintDeposit
        | CanonicalMaterial::CopperOre
        | CanonicalMaterial::IronOre => None,
    }
}

/// Explicit translation from M1 `living_planet::MaterialId` byte code.
/// Fails closed on unknown IDs.
pub const fn from_m1_material_id(raw: u8) -> Result<CanonicalMaterial, MaterialDecodeError> {
    match raw {
        0 => Ok(CanonicalMaterial::Air),
        1 => Ok(CanonicalMaterial::Earth),
        2 => Ok(CanonicalMaterial::Stone),
        3 => Ok(CanonicalMaterial::Bedrock),
        4 => Ok(CanonicalMaterial::FlintDeposit),
        5 => Ok(CanonicalMaterial::CopperOre),
        6 => Ok(CanonicalMaterial::IronOre),
        7 => Ok(CanonicalMaterial::NaturalLumenSeam),
        other => Err(MaterialDecodeError::UnknownM1MaterialId(other)),
    }
}

/// Explicit projection to M1 `living_planet::MaterialId`.
pub const fn to_m1_material_id(mat: CanonicalMaterial) -> Option<MaterialId> {
    match mat {
        CanonicalMaterial::Air => Some(MaterialId::Air),
        CanonicalMaterial::Moss | CanonicalMaterial::Earth => Some(MaterialId::Soil),
        CanonicalMaterial::Stone => Some(MaterialId::Stone),
        CanonicalMaterial::Bedrock => Some(MaterialId::Bedrock),
        CanonicalMaterial::FlintDeposit => Some(MaterialId::Flint),
        CanonicalMaterial::CopperOre => Some(MaterialId::Copper),
        CanonicalMaterial::IronOre => Some(MaterialId::Iron),
        CanonicalMaterial::NaturalLumenSeam | CanonicalMaterial::InstalledLamp => {
            Some(MaterialId::Lumen)
        }
    }
}
