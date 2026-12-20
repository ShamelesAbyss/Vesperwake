//! Canonical world geometry descriptor shared by GENESIS, STRATA, gameplay, and saves.
//!
//! Pure, safe Rust (`#![forbid(unsafe_code)]`) with zero Vesperwake-specific creative content.
//! Eliminates the preset dimension mismatch between `genesis::Size` and `strata::WorldSizePreset`
//! by establishing one explicit, validated dimension table and coordinate contract.

use crate::chunk::CHUNK_SIDE;
use crate::strata::WorldSizePreset;

pub const WORLD_GEOMETRY_RULES_VERSION: u16 = 2;

/// Single authoritative `(width_tiles, height_tiles)` for each of the seven presets.
/// Matches `genesis::Size::dimensions()` identically so new worlds have one geometry truth.
pub const fn canonical_dimensions(preset: WorldSizePreset) -> (i64, i64) {
    match preset {
        WorldSizePreset::Tiny => (1_024, 512),
        WorldSizePreset::Small => (2_048, 768),
        WorldSizePreset::Medium => (4_096, 1_024),
        WorldSizePreset::Large => (8_192, 1_536),
        WorldSizePreset::Vast => (16_384, 2_048),
        WorldSizePreset::Colossal => (32_768, 3_072),
        WorldSizePreset::Titanic => (131_072, 4_096),
    }
}

/// Explicit world geometry contract persisted with every v2+ save.
/// Coordinates are signed horizontally around `origin_x` and grow downward (`y_down = true`)
/// from `origin_y` (sky ceiling) to `origin_y + height - 1` (bedrock floor).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct WorldGeometryDescriptor {
    pub preset: WorldSizePreset,
    pub width: i64,
    pub height: i64,
    pub origin_x: i64,
    pub origin_y: i64,
    pub sea_level: i64,
    pub ocean_margin: i64,
    pub y_down: bool,
    pub rules_version: u16,
    pub seed: u64,
}

impl WorldGeometryDescriptor {
    pub const fn new(preset: WorldSizePreset, seed: u64) -> Self {
        let (width, height) = canonical_dimensions(preset);
        let origin_x = -(width / 2);
        let origin_y = 0;
        let sea_level = height / 4;
        let raw_margin = width / 16;
        let ocean_margin = if raw_margin < 48 { 48 } else { raw_margin };
        Self {
            preset,
            width,
            height,
            origin_x,
            origin_y,
            sea_level,
            ocean_margin,
            y_down: true,
            rules_version: WORLD_GEOMETRY_RULES_VERSION,
            seed,
        }
    }

    pub const fn min_x(self) -> i64 {
        self.origin_x
    }

    /// Inclusive maximum x coordinate.
    pub const fn max_x(self) -> i64 {
        self.origin_x + self.width - 1
    }

    pub const fn min_y(self) -> i64 {
        self.origin_y
    }

    /// Inclusive maximum y coordinate.
    pub const fn max_y(self) -> i64 {
        self.origin_y + self.height - 1
    }

    pub const fn logical_tile_count(self) -> i128 {
        (self.width as i128) * (self.height as i128)
    }

    pub const fn in_bounds(self, x: i64, y: i64) -> bool {
        x >= self.origin_x
            && x < self.origin_x + self.width
            && y >= self.origin_y
            && y < self.origin_y + self.height
    }

    /// Returns `true` if `x` lies inside either the western or eastern boundary ocean band.
    pub const fn is_ocean_x(self, x: i64) -> bool {
        x < self.origin_x + self.ocean_margin
            || x >= self.origin_x + self.width - self.ocean_margin
    }

    /// Returns `(chunk_x, chunk_y)` using floor division so negative coordinates align cleanly.
    pub const fn chunk_coords(self, x: i64, y: i64) -> (i64, i64) {
        let cs = CHUNK_SIDE as i64;
        (x.div_euclid(cs), y.div_euclid(cs))
    }

    /// Validate structural invariants before opening or saving a world descriptor.
    pub const fn validate(self) -> Result<(), &'static str> {
        if self.width <= 0 || self.height <= 0 {
            return Err("world dimensions must be positive");
        }
        if self.ocean_margin <= 0 || self.ocean_margin * 2 >= self.width {
            return Err("ocean margins must leave playable mainland");
        }
        if self.sea_level <= self.origin_y || self.sea_level >= self.origin_y + self.height {
            return Err("sea level must lie strictly inside vertical bounds");
        }
        if !self.y_down {
            return Err("canonical geometry requires downward-growing vertical axis");
        }
        if self.rules_version == 0 {
            return Err("rules_version must be non-zero");
        }
        Ok(())
    }

    /// Encode into a fixed 60-byte little-endian descriptor payload (versioned, deterministic).
    pub fn encode(self) -> [u8; 60] {
        let mut out = [0u8; 60];
        out[0..4].copy_from_slice(b"EGW2");
        out[4] = self.preset as u8;
        out[5] = u8::from(self.y_down);
        out[6..8].copy_from_slice(&self.rules_version.to_le_bytes());
        out[8..16].copy_from_slice(&self.width.to_le_bytes());
        out[16..24].copy_from_slice(&self.height.to_le_bytes());
        out[24..32].copy_from_slice(&self.origin_x.to_le_bytes());
        out[32..40].copy_from_slice(&self.origin_y.to_le_bytes());
        out[40..48].copy_from_slice(&self.sea_level.to_le_bytes());
        out[48..52].copy_from_slice(&(self.ocean_margin as i32).to_le_bytes());
        out[52..60].copy_from_slice(&self.seed.to_le_bytes());
        out
    }

    /// Decode and validate a 60-byte descriptor payload.
    pub fn decode(bytes: &[u8]) -> Result<Self, &'static str> {
        if bytes.len() != 60 || &bytes[0..4] != b"EGW2" {
            return Err("invalid geometry descriptor magic or length");
        }
        let preset = match bytes[4] {
            0 => WorldSizePreset::Tiny,
            1 => WorldSizePreset::Small,
            2 => WorldSizePreset::Medium,
            3 => WorldSizePreset::Large,
            4 => WorldSizePreset::Vast,
            5 => WorldSizePreset::Colossal,
            6 => WorldSizePreset::Titanic,
            _ => return Err("unknown world size preset ordinal"),
        };
        let y_down = bytes[5] != 0;
        let rules_version = u16::from_le_bytes([bytes[6], bytes[7]]);
        let width = i64::from_le_bytes(bytes[8..16].try_into().map_err(|_| "bad width")?);
        let height = i64::from_le_bytes(bytes[16..24].try_into().map_err(|_| "bad height")?);
        let origin_x = i64::from_le_bytes(bytes[24..32].try_into().map_err(|_| "bad origin_x")?);
        let origin_y = i64::from_le_bytes(bytes[32..40].try_into().map_err(|_| "bad origin_y")?);
        let sea_level = i64::from_le_bytes(bytes[40..48].try_into().map_err(|_| "bad sea_level")?);
        let ocean_margin =
            i32::from_le_bytes(bytes[48..52].try_into().map_err(|_| "bad ocean_margin")?) as i64;
        let seed = u64::from_le_bytes(bytes[52..60].try_into().map_err(|_| "bad seed")?);
        let desc = Self {
            preset,
            width,
            height,
            origin_x,
            origin_y,
            sea_level,
            ocean_margin,
            y_down,
            rules_version,
            seed,
        };
        desc.validate()?;
        Ok(desc)
    }
}
