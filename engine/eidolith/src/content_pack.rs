//! Creator Content Pack Registry (`ContentPackV1`) — versioned, engine-neutral
//! ruleset and palette overrides so radically different games share EIDOLITH
//! without forking the core.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external dependencies, MSRV 1.70+.

use crate::worldforge::cosmogenesis::materials::CosmoMatter;

pub const CONTENT_PACK_SCHEMA_V1: u32 = 1;
pub const MAX_OVERRIDES_PER_PACK: usize = 64;

#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub struct MaterialOverride {
    pub matter: CosmoMatter,
    pub albedo: [u8; 3],
    pub density: u8,
}

#[derive(Debug, Clone, PartialEq)]
pub struct ContentPackV1 {
    pub schema_version: u32,
    pub pack_id: String,
    pub gravity_y: f32,
    pub buoyancy_scale: f32,
    pub material_overrides: Vec<MaterialOverride>,
}

impl ContentPackV1 {
    /// Strict bounded validation rejecting incompatible versions, non-finite/extreme
    /// physics parameters, duplicate material IDs, and oversized override tables.
    pub fn validate(&self) -> Result<(), &'static str> {
        if self.schema_version != CONTENT_PACK_SCHEMA_V1 {
            return Err("unsupported content pack schema version");
        }
        if self.pack_id.is_empty() || self.pack_id.len() > 64 {
            return Err("invalid pack_id length");
        }
        if !self.gravity_y.is_finite() || self.gravity_y < 0.0 || self.gravity_y > 120.0 {
            return Err("gravity_y out of supported bounds [0, 120]");
        }
        if !self.buoyancy_scale.is_finite() || self.buoyancy_scale < 0.0 || self.buoyancy_scale > 8.0 {
            return Err("buoyancy_scale out of supported bounds [0, 8]");
        }
        if self.material_overrides.len() > MAX_OVERRIDES_PER_PACK {
            return Err("material_overrides exceeds MAX_OVERRIDES_PER_PACK");
        }
        let mut seen = [false; 32];
        for ov in &self.material_overrides {
            let idx = ov.matter as usize;
            if idx >= 32 {
                return Err("material ID out of range");
            }
            if seen[idx] {
                return Err("duplicate material override");
            }
            seen[idx] = true;
        }
        Ok(())
    }

    /// Resolve effective albedo for a `CosmoMatter` under this pack.
    pub fn resolve_albedo(&self, matter: CosmoMatter, default_rgb: [u8; 3]) -> [u8; 3] {
        for ov in &self.material_overrides {
            if ov.matter == matter {
                return ov.albedo;
            }
        }
        default_rgb
    }

    /// Deterministic FNV-1a 64-bit digest identifying this pack configuration.
    pub fn digest(&self) -> u64 {
        let mut h: u64 = 0xcbf2_9ce4_8422_2325;
        let mix = |h: &mut u64, bytes: &[u8]| {
            for &b in bytes {
                *h ^= u64::from(b);
                *h = h.wrapping_mul(0x1000_0000_01b3);
            }
        };
        mix(&mut h, &self.schema_version.to_le_bytes());
        mix(&mut h, self.pack_id.as_bytes());
        mix(&mut h, &self.gravity_y.to_bits().to_le_bytes());
        mix(&mut h, &self.buoyancy_scale.to_bits().to_le_bytes());
        for ov in &self.material_overrides {
            mix(&mut h, &[ov.matter as u8]);
            mix(&mut h, &ov.albedo);
            mix(&mut h, &[ov.density]);
        }
        h
    }
}
