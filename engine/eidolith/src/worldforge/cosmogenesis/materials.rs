//! Extended Cosmogenesis material definitions (`CosmoMatter`).
//!
//! Preserves legacy `Matter` IDs `0..=10` **exact** (`Air`..`Bedrock`) and adds
//! distinct geological, sedimentary, thermal, reactive, and structural materials
//! in IDs `11..=31`. Every advertised property is consumed by the generator,
//! Alchemy simulation, support solver, or visual renderer.

use crate::genesis::Matter;

pub const MATERIAL_COUNT: usize = 32;

#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash, Ord, PartialOrd)]
#[repr(u8)]
pub enum CosmoMatter {
    // Legacy GENESIS IDs preserved 1:1
    Air = 0,
    Water = 1,
    Lava = 2,
    Soil = 3,
    Stone = 4,
    Ice = 5,
    Reef = 6,
    Sand = 7,
    Aetherstone = 8,
    Obsidian = 9,
    Bedrock = 10,
    // Cosmogenesis extended materials (11..=31)
    Topsoil = 11,
    Loam = 12,
    WetClay = 13,
    Silt = 14,
    Gravel = 15,
    Peat = 16,
    Chalk = 17,
    Shale = 18,
    Basalt = 19,
    CrystalHost = 20,
    ShellBand = 21,
    Timber = 22,
    CharredWood = 23,
    Steam = 24,
    Smoke = 25,
    Oil = 26,
    Corrosive = 27,
    Crust = 28,
    Ash = 29,
    Resin = 30,
    OreVein = 31,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Phase {
    Void,
    Gas,
    Liquid,
    Granular,
    Solid,
}

/// Physical and visual metadata (all integer/fixed-point `0..=255`).
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct MaterialProps {
    pub id: u8,
    pub name: &'static str,
    pub phase: Phase,
    /// Resistance to collapse/undermining (0 = falls freely, 255 = indestructible).
    pub cohesion: u8,
    /// Fluid seepage rate through pore space.
    pub permeability: u8,
    /// Ability to hold moisture (WetClay/Peat/Loam high).
    pub moisture_retention: u8,
    /// Susceptibility to water scour/dislodgement.
    pub erodibility: u8,
    /// Load-bearing capacity for spans/supports.
    pub support: u8,
    /// Dissolution susceptibility by water/acid (Chalk/ShellBand/Limestone high).
    pub solubility: u8,
    /// Heat resistance (Basalt/Obsidian/Crust high; Timber/Ice low).
    pub thermal_resistance: u8,
    /// Density proxy (gas < oil < water < sand < stone < basalt).
    pub density: u8,
    /// Base RGB albedo for scientific/reference fallback.
    pub rgb: [u8; 3],
    /// Visual grain factor for procedural C++ shaders.
    pub visual_grain: u8,
}

impl CosmoMatter {
    pub const fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::Air),
            1 => Some(Self::Water),
            2 => Some(Self::Lava),
            3 => Some(Self::Soil),
            4 => Some(Self::Stone),
            5 => Some(Self::Ice),
            6 => Some(Self::Reef),
            7 => Some(Self::Sand),
            8 => Some(Self::Aetherstone),
            9 => Some(Self::Obsidian),
            10 => Some(Self::Bedrock),
            11 => Some(Self::Topsoil),
            12 => Some(Self::Loam),
            13 => Some(Self::WetClay),
            14 => Some(Self::Silt),
            15 => Some(Self::Gravel),
            16 => Some(Self::Peat),
            17 => Some(Self::Chalk),
            18 => Some(Self::Shale),
            19 => Some(Self::Basalt),
            20 => Some(Self::CrystalHost),
            21 => Some(Self::ShellBand),
            22 => Some(Self::Timber),
            23 => Some(Self::CharredWood),
            24 => Some(Self::Steam),
            25 => Some(Self::Smoke),
            26 => Some(Self::Oil),
            27 => Some(Self::Corrosive),
            28 => Some(Self::Crust),
            29 => Some(Self::Ash),
            30 => Some(Self::Resin),
            31 => Some(Self::OreVein),
            _ => None,
        }
    }

    pub const fn from_legacy(m: Matter) -> Self {
        match m {
            Matter::Air => Self::Air,
            Matter::Water => Self::Water,
            Matter::Lava => Self::Lava,
            Matter::Soil => Self::Soil,
            Matter::Stone => Self::Stone,
            Matter::Ice => Self::Ice,
            Matter::Reef => Self::Reef,
            Matter::Sand => Self::Sand,
            Matter::Aetherstone => Self::Aetherstone,
            Matter::Obsidian => Self::Obsidian,
            Matter::Bedrock => Self::Bedrock,
        }
    }

    /// Lossless conversion only for legacy materials `0..=10`.
    /// Never silently coerces extended materials to Air or Stone!
    pub const fn to_legacy_exact(self) -> Option<Matter> {
        match self {
            Self::Air => Some(Matter::Air),
            Self::Water => Some(Matter::Water),
            Self::Lava => Some(Matter::Lava),
            Self::Soil => Some(Matter::Soil),
            Self::Stone => Some(Matter::Stone),
            Self::Ice => Some(Matter::Ice),
            Self::Reef => Some(Matter::Reef),
            Self::Sand => Some(Matter::Sand),
            Self::Aetherstone => Some(Matter::Aetherstone),
            Self::Obsidian => Some(Matter::Obsidian),
            Self::Bedrock => Some(Matter::Bedrock),
            _ => None,
        }
    }

    /// Lossy projection for legacy `Cell` previews (`WorldForgeV1` / `Horizon v2` compatibility).
    /// Always explicitly flagged as projection, never used for persistence downgrade.
    pub const fn project_to_legacy_preview(self) -> Matter {
        match self {
            Self::Air | Self::Steam | Self::Smoke => Matter::Air,
            Self::Water | Self::Corrosive => Matter::Water,
            Self::Lava => Matter::Lava,
            Self::Oil => Matter::Water,
            Self::Soil | Self::Topsoil | Self::Loam | Self::WetClay | Self::Peat | Self::Timber => Matter::Soil,
            Self::Sand | Self::Silt | Self::Ash => Matter::Sand,
            Self::Ice => Matter::Ice,
            Self::Reef | Self::ShellBand => Matter::Reef,
            Self::Aetherstone | Self::CrystalHost | Self::Resin => Matter::Aetherstone,
            Self::Obsidian | Self::Basalt | Self::Crust | Self::CharredWood => Matter::Obsidian,
            Self::Bedrock => Matter::Bedrock,
            Self::Stone | Self::Gravel | Self::Chalk | Self::Shale | Self::OreVein => Matter::Stone,
        }
    }

    pub const fn props(self) -> MaterialProps {
        PROPS[self as usize]
    }

    pub const fn is_solid(self) -> bool {
        matches!(self.props().phase, Phase::Solid | Phase::Granular)
    }

    pub const fn is_passable(self) -> bool {
        matches!(self.props().phase, Phase::Void | Phase::Gas | Phase::Liquid)
    }

    pub const fn is_granular(self) -> bool {
        matches!(self.props().phase, Phase::Granular)
    }

    pub const fn is_flammable(self) -> bool {
        matches!(self, Self::Timber | Self::Oil | Self::Peat)
    }

    pub const fn is_soluble(self) -> bool {
        self.props().solubility >= 120
    }
}

pub const PROPS: [MaterialProps; MATERIAL_COUNT] = [
    MaterialProps { id: 0,  name: "Air",          phase: Phase::Void,     cohesion: 0,   permeability: 255, moisture_retention: 0,   erodibility: 0,   support: 0,   solubility: 0,   thermal_resistance: 20,  density: 0,   rgb: [12, 16, 26],    visual_grain: 0 },
    MaterialProps { id: 1,  name: "Water",        phase: Phase::Liquid,   cohesion: 0,   permeability: 255, moisture_retention: 255, erodibility: 0,   support: 0,   solubility: 0,   thermal_resistance: 10,  density: 64,  rgb: [36, 118, 178],  visual_grain: 8 },
    MaterialProps { id: 2,  name: "Lava",         phase: Phase::Liquid,   cohesion: 0,   permeability: 180, moisture_retention: 0,   erodibility: 0,   support: 0,   solubility: 0,   thermal_resistance: 255, density: 180, rgb: [242, 92, 24],   visual_grain: 20 },
    MaterialProps { id: 3,  name: "Soil",         phase: Phase::Solid,    cohesion: 90,  permeability: 150, moisture_retention: 150, erodibility: 165, support: 70,  solubility: 40,  thermal_resistance: 60,  density: 110, rgb: [112, 82, 54],   visual_grain: 42 },
    MaterialProps { id: 4,  name: "Stone",        phase: Phase::Solid,    cohesion: 210, permeability: 20,  moisture_retention: 15,  erodibility: 25,  support: 210, solubility: 30,  thermal_resistance: 200, density: 200, rgb: [110, 116, 126], visual_grain: 38 },
    MaterialProps { id: 5,  name: "Ice",          phase: Phase::Solid,    cohesion: 130, permeability: 5,   moisture_retention: 255, erodibility: 90,  support: 100, solubility: 200, thermal_resistance: 5,   density: 58,  rgb: [172, 224, 245], visual_grain: 18 },
    MaterialProps { id: 6,  name: "Reef",         phase: Phase::Solid,    cohesion: 165, permeability: 90,  moisture_retention: 110, erodibility: 80,  support: 150, solubility: 145, thermal_resistance: 100, density: 165, rgb: [178, 126, 116], visual_grain: 55 },
    MaterialProps { id: 7,  name: "Sand",         phase: Phase::Granular, cohesion: 10,  permeability: 230, moisture_retention: 40,  erodibility: 230, support: 15,  solubility: 20,  thermal_resistance: 140, density: 132, rgb: [212, 186, 132], visual_grain: 60 },
    MaterialProps { id: 8,  name: "Aetherstone",  phase: Phase::Solid,    cohesion: 225, permeability: 15,  moisture_retention: 10,  erodibility: 15,  support: 225, solubility: 20,  thermal_resistance: 220, density: 190, rgb: [152, 168, 210], visual_grain: 32 },
    MaterialProps { id: 9,  name: "Obsidian",     phase: Phase::Solid,    cohesion: 240, permeability: 2,   moisture_retention: 0,   erodibility: 5,   support: 240, solubility: 5,   thermal_resistance: 250, density: 230, rgb: [42, 34, 58],    visual_grain: 16 },
    MaterialProps { id: 10, name: "Bedrock",      phase: Phase::Solid,    cohesion: 255, permeability: 0,   moisture_retention: 0,   erodibility: 0,   support: 255, solubility: 0,   thermal_resistance: 255, density: 255, rgb: [24, 22, 30],    visual_grain: 24 },
    MaterialProps { id: 11, name: "Topsoil",      phase: Phase::Solid,    cohesion: 85,  permeability: 165, moisture_retention: 185, erodibility: 175, support: 60,  solubility: 45,  thermal_resistance: 50,  density: 104, rgb: [86, 108, 62],   visual_grain: 48 },
    MaterialProps { id: 12, name: "Loam",         phase: Phase::Solid,    cohesion: 110, permeability: 135, moisture_retention: 190, erodibility: 140, support: 85,  solubility: 35,  thermal_resistance: 75,  density: 118, rgb: [126, 90, 58],   visual_grain: 36 },
    MaterialProps { id: 13, name: "WetClay",      phase: Phase::Solid,    cohesion: 145, permeability: 12,  moisture_retention: 245, erodibility: 95,  support: 105, solubility: 55,  thermal_resistance: 110, density: 142, rgb: [138, 102, 86],  visual_grain: 22 },
    MaterialProps { id: 14, name: "Silt",         phase: Phase::Granular, cohesion: 25,  permeability: 95,  moisture_retention: 170, erodibility: 240, support: 20,  solubility: 40,  thermal_resistance: 95,  density: 122, rgb: [158, 140, 114], visual_grain: 28 },
    MaterialProps { id: 15, name: "Gravel",       phase: Phase::Granular, cohesion: 18,  permeability: 245, moisture_retention: 20,  erodibility: 140, support: 30,  solubility: 15,  thermal_resistance: 170, density: 155, rgb: [132, 128, 122], visual_grain: 78 },
    MaterialProps { id: 16, name: "Peat",         phase: Phase::Solid,    cohesion: 70,  permeability: 175, moisture_retention: 240, erodibility: 180, support: 45,  solubility: 60,  thermal_resistance: 20,  density: 88,  rgb: [68, 54, 42],    visual_grain: 52 },
    MaterialProps { id: 17, name: "Chalk",        phase: Phase::Solid,    cohesion: 155, permeability: 110, moisture_retention: 80,  erodibility: 115, support: 130, solubility: 220, thermal_resistance: 130, density: 162, rgb: [216, 212, 198], visual_grain: 30 },
    MaterialProps { id: 18, name: "Shale",        phase: Phase::Solid,    cohesion: 170, permeability: 18,  moisture_retention: 40,  erodibility: 75,  support: 150, solubility: 70,  thermal_resistance: 165, density: 188, rgb: [78, 86, 98],    visual_grain: 46 },
    MaterialProps { id: 19, name: "Basalt",       phase: Phase::Solid,    cohesion: 235, permeability: 8,   moisture_retention: 5,   erodibility: 12,  support: 235, solubility: 10,  thermal_resistance: 240, density: 228, rgb: [56, 60, 70],    visual_grain: 34 },
    MaterialProps { id: 20, name: "CrystalHost",  phase: Phase::Solid,    cohesion: 220, permeability: 10,  moisture_retention: 10,  erodibility: 18,  support: 215, solubility: 45,  thermal_resistance: 210, density: 212, rgb: [128, 104, 186], visual_grain: 66 },
    MaterialProps { id: 21, name: "ShellBand",    phase: Phase::Solid,    cohesion: 165, permeability: 70,  moisture_retention: 60,  erodibility: 90,  support: 145, solubility: 185, thermal_resistance: 120, density: 170, rgb: [228, 216, 178], visual_grain: 70 },
    MaterialProps { id: 22, name: "Timber",       phase: Phase::Solid,    cohesion: 160, permeability: 35,  moisture_retention: 65,  erodibility: 35,  support: 175, solubility: 15,  thermal_resistance: 25,  density: 54,  rgb: [134, 90, 48],   visual_grain: 58 },
    MaterialProps { id: 23, name: "CharredWood",  phase: Phase::Solid,    cohesion: 55,  permeability: 120, moisture_retention: 20,  erodibility: 180, support: 40,  solubility: 20,  thermal_resistance: 110, density: 36,  rgb: [44, 38, 36],    visual_grain: 62 },
    MaterialProps { id: 24, name: "Steam",        phase: Phase::Gas,      cohesion: 0,   permeability: 255, moisture_retention: 255, erodibility: 0,   support: 0,   solubility: 0,   thermal_resistance: 30,  density: 4,   rgb: [220, 232, 240], visual_grain: 12 },
    MaterialProps { id: 25, name: "Smoke",        phase: Phase::Gas,      cohesion: 0,   permeability: 255, moisture_retention: 0,   erodibility: 0,   support: 0,   solubility: 0,   thermal_resistance: 50,  density: 6,   rgb: [82, 78, 86],    visual_grain: 18 },
    MaterialProps { id: 26, name: "Oil",          phase: Phase::Liquid,   cohesion: 0,   permeability: 220, moisture_retention: 0,   erodibility: 0,   support: 0,   solubility: 0,   thermal_resistance: 5,   density: 48,  rgb: [48, 38, 28],    visual_grain: 10 },
    MaterialProps { id: 27, name: "Corrosive",    phase: Phase::Liquid,   cohesion: 0,   permeability: 240, moisture_retention: 0,   erodibility: 0,   support: 0,   solubility: 0,   thermal_resistance: 90,  density: 74,  rgb: [132, 228, 72],  visual_grain: 14 },
    MaterialProps { id: 28, name: "Crust",        phase: Phase::Solid,    cohesion: 185, permeability: 24,  moisture_retention: 10,  erodibility: 45,  support: 175, solubility: 18,  thermal_resistance: 230, density: 206, rgb: [72, 54, 52],    visual_grain: 50 },
    MaterialProps { id: 29, name: "Ash",          phase: Phase::Granular, cohesion: 8,   permeability: 200, moisture_retention: 50,  erodibility: 245, support: 8,   solubility: 35,  thermal_resistance: 180, density: 68,  rgb: [120, 118, 116], visual_grain: 34 },
    MaterialProps { id: 30, name: "Resin",        phase: Phase::Solid,    cohesion: 175, permeability: 6,   moisture_retention: 10,  erodibility: 35,  support: 160, solubility: 25,  thermal_resistance: 45,  density: 112, rgb: [212, 146, 46],  visual_grain: 26 },
    MaterialProps { id: 31, name: "OreVein",      phase: Phase::Solid,    cohesion: 225, permeability: 10,  moisture_retention: 5,   erodibility: 15,  support: 220, solubility: 15,  thermal_resistance: 220, density: 238, rgb: [216, 178, 86],  visual_grain: 74 },
];
