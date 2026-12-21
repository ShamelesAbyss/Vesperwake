//! Canonical, versioned, shareable Cosmogenesis `WorldDescriptor` (`ECDS` v1).
//!
//! Explicitly separates base world reproduction (descriptor) from private
//! save history (`WorldIdentity`). All hashing uses a documented SplitMix64-based
//! domain mixer independent of process randomization, thread IDs, pointers,
//! wall-clock time, or collection order.

use crate::genesis::Size;
use std::fmt;

pub const CODEC_MAGIC: &[u8; 4] = b"ECDS";
pub const CODEC_VERSION: u16 = 1;
pub const COSMO_GENERATOR_VERSION: u16 = 1;
pub const COSMO_FAMILY_ID: u16 = 6; // WorldForge VI: Cosmogenesis
pub const DEFAULT_RULESET_REV: u16 = 1;

/// Reserved, versioned independent randomness domain namespaces.
pub const DOMAIN_PROVINCES: u64 = 0x0001_0001;
pub const DOMAIN_UPLIFT: u64 = 0x0001_0002;
pub const DOMAIN_DRAINAGE: u64 = 0x0001_0003;
pub const DOMAIN_ROCK: u64 = 0x0001_0004;
pub const DOMAIN_VOIDS: u64 = 0x0001_0005;
pub const DOMAIN_CLIMATE: u64 = 0x0001_0006;
pub const DOMAIN_STRUCTURES: u64 = 0x0001_0007;
pub const DOMAIN_RESOURCES: u64 = 0x0001_0008;
pub const DOMAIN_HABITAT: u64 = 0x0001_0009;
pub const DOMAIN_DECOR: u64 = 0x0001_000A;
pub const DOMAIN_LANDMARKS: u64 = 0x0001_000B;
pub const DOMAIN_FAULTS: u64 = 0x0001_000C;
pub const DOMAIN_THERMAL: u64 = 0x0001_000D;
pub const DOMAIN_SKY: u64 = 0x0001_000E;
pub const DOMAIN_AQUIFERS: u64 = 0x0001_000F;
pub const DOMAIN_PRESSURE: u64 = 0x0001_0010;
pub const DOMAIN_POPULATION: u64 = 0x0001_0011;
pub const DOMAIN_SPAWN: u64 = 0x0001_0012;

/// Bitmask of optional canonical world rules affecting new Cosmogenesis worlds.
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq, Hash, Ord, PartialOrd)]
pub struct ModifierFlags(pub u32);

impl ModifierFlags {
    pub const NONE: Self = Self(0);
    /// Raises coastal reach and shifts sediment opportunities inland.
    pub const HIGH_WATER: Self = Self(1 << 0);
    /// Favors deeper weathering and exposed remnants of ancient river systems.
    pub const OLD_BONES: Self = Self(1 << 1);
    /// Increases regional fault displacement, fracture corridors, and offset veins.
    pub const FAULT_SEASON: Self = Self(1 << 2);
    /// Amplifies relief-driven rain shadows and underground light dependence.
    pub const LONG_SHADOW: Self = Self(1 << 3);

    pub const KNOWN_MASK: u32 =
        Self::HIGH_WATER.0 | Self::OLD_BONES.0 | Self::FAULT_SEASON.0 | Self::LONG_SHADOW.0;

    pub const ALL_FLAGS: [(Self, &'static str); 4] = [
        (Self::HIGH_WATER, "HIGH_WATER"),
        (Self::OLD_BONES, "OLD_BONES"),
        (Self::FAULT_SEASON, "FAULT_SEASON"),
        (Self::LONG_SHADOW, "LONG_SHADOW"),
    ];

    pub const fn contains(self, other: Self) -> bool {
        (self.0 & other.0) == other.0
    }

    pub const fn union(self, other: Self) -> Self {
        Self(self.0 | other.0)
    }

    pub const fn is_valid(self) -> bool {
        (self.0 & !Self::KNOWN_MASK) == 0
    }

    /// Canonical comma-separated modifier names in stable bit order.
    pub fn canonical_string(self) -> String {
        if self.0 == 0 {
            return "NONE".to_string();
        }
        let mut parts = Vec::new();
        for &(flag, name) in &Self::ALL_FLAGS {
            if self.contains(flag) {
                parts.push(name);
            }
        }
        parts.join(",")
    }

    /// Parse canonical modifier tokens; rejects duplicate flags and unknown rules.
    pub fn parse(raw: &str) -> Result<Self, DescriptorError> {
        let trimmed = raw.trim();
        if trimmed.is_empty() || trimmed.eq_ignore_ascii_case("NONE") {
            return Ok(Self::NONE);
        }
        let mut bits = 0u32;
        for token in trimmed.split(',') {
            let t = token.trim();
            if t.is_empty() {
                return Err(DescriptorError::MalformedField("empty modifier token"));
            }
            let flag = match t {
                "HIGH_WATER" => Self::HIGH_WATER,
                "OLD_BONES" => Self::OLD_BONES,
                "FAULT_SEASON" => Self::FAULT_SEASON,
                "LONG_SHADOW" => Self::LONG_SHADOW,
                _ => return Err(DescriptorError::UnknownModifier),
            };
            if (bits & flag.0) != 0 {
                return Err(DescriptorError::DuplicateModifier);
            }
            bits |= flag.0;
        }
        Ok(Self(bits))
    }

    /// Return all 16 combinations of the 4 Cosmogenesis modifiers in canonical order.
    pub fn all_combinations() -> Vec<Self> {
        (0u32..16).map(Self).collect()
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum DescriptorError {
    ForeignMagic,
    UnsupportedCodecVersion(u16),
    UnsupportedFamily(u16),
    UnsupportedGeneratorVersion(u16),
    UnsupportedSize(u8),
    UnknownModifier,
    DuplicateModifier,
    DuplicateField(&'static str),
    UnknownField,
    InvalidSeed,
    SeedOverflow,
    MalformedField(&'static str),
    InvalidBounds,
    ChecksumMismatch,
    LengthMismatch,
}

impl fmt::Display for DescriptorError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{self:?}")
    }
}

impl std::error::Error for DescriptorError {}

/// Immutable, canonical, shareable descriptor defining base geography.
/// Contains NO private save history, player edits, or local world ID.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct WorldDescriptor {
    pub codec_version: u16,
    pub family_id: u16,
    pub generator_version: u16,
    pub ruleset_rev: u16,
    pub size: Size,
    pub seed: i64,
    pub modifiers: ModifierFlags,
    pub bounds_width: i32,
    pub bounds_height: i32,
}

impl WorldDescriptor {
    pub fn new(size: Size, seed: i64, modifiers: ModifierFlags) -> Self {
        let (bounds_width, bounds_height) = size.dimensions();
        Self {
            codec_version: CODEC_VERSION,
            family_id: COSMO_FAMILY_ID,
            generator_version: COSMO_GENERATOR_VERSION,
            ruleset_rev: DEFAULT_RULESET_REV,
            size,
            seed,
            modifiers,
            bounds_width,
            bounds_height,
        }
    }

    /// Canonical 64-bit fingerprint covering every generation-affecting field.
    pub fn fingerprint(&self) -> u64 {
        let mut h = 0xC05A_06E4_1517_0001u64;
        h = mix64(h ^ u64::from(self.codec_version));
        h = mix64(h ^ (u64::from(self.family_id) << 16 | u64::from(self.generator_version)));
        h = mix64(h ^ (u64::from(self.ruleset_rev) << 32 | u64::from(self.size as u8)));
        h = mix64(h ^ (self.seed as u64));
        h = mix64(h ^ u64::from(self.modifiers.0));
        h = mix64(h ^ (self.bounds_width as u32 as u64 | ((self.bounds_height as u32 as u64) << 32)));
        h
    }

    /// Encode to canonical 36-byte binary `ECDS` v1 payload (little-endian + CRC32).
    pub fn encode_bytes(&self) -> [u8; 36] {
        let mut out = [0u8; 36];
        out[0..4].copy_from_slice(CODEC_MAGIC);
        out[4..6].copy_from_slice(&self.codec_version.to_le_bytes());
        out[6..8].copy_from_slice(&self.family_id.to_le_bytes());
        out[8..10].copy_from_slice(&self.generator_version.to_le_bytes());
        out[10..12].copy_from_slice(&self.ruleset_rev.to_le_bytes());
        out[12] = self.size as u8;
        out[13] = 0; // reserved
        out[14..16].copy_from_slice(&0u16.to_le_bytes());
        out[16..24].copy_from_slice(&self.seed.to_le_bytes());
        out[24..28].copy_from_slice(&self.modifiers.0.to_le_bytes());
        let crc = crc32_simple(&out[0..28]);
        out[28..32].copy_from_slice(&crc.to_le_bytes());
        out[32..36].copy_from_slice(&(self.fingerprint() as u32).to_le_bytes());
        out
    }

    /// Decode and strictly validate a 36-byte canonical `ECDS` v1 descriptor.
    pub fn decode_bytes(bytes: &[u8]) -> Result<Self, DescriptorError> {
        if bytes.len() != 36 {
            return Err(DescriptorError::LengthMismatch);
        }
        if &bytes[0..4] != CODEC_MAGIC {
            return Err(DescriptorError::ForeignMagic);
        }
        let codec_version = u16::from_le_bytes([bytes[4], bytes[5]]);
        if codec_version != CODEC_VERSION {
            return Err(DescriptorError::UnsupportedCodecVersion(codec_version));
        }
        let family_id = u16::from_le_bytes([bytes[6], bytes[7]]);
        if family_id != COSMO_FAMILY_ID {
            return Err(DescriptorError::UnsupportedFamily(family_id));
        }
        let generator_version = u16::from_le_bytes([bytes[8], bytes[9]]);
        if generator_version != COSMO_GENERATOR_VERSION {
            return Err(DescriptorError::UnsupportedGeneratorVersion(generator_version));
        }
        let ruleset_rev = u16::from_le_bytes([bytes[10], bytes[11]]);
        let size_idx = bytes[12];
        let size = size_from_u8(size_idx).ok_or(DescriptorError::UnsupportedSize(size_idx))?;
        let seed = i64::from_le_bytes(bytes[16..24].try_into().unwrap());
        let mod_bits = u32::from_le_bytes(bytes[24..28].try_into().unwrap());
        let modifiers = ModifierFlags(mod_bits);
        if !modifiers.is_valid() {
            return Err(DescriptorError::UnknownModifier);
        }
        let stored_crc = u32::from_le_bytes(bytes[28..32].try_into().unwrap());
        if crc32_simple(&bytes[0..28]) != stored_crc {
            return Err(DescriptorError::ChecksumMismatch);
        }
        let (bounds_width, bounds_height) = size.dimensions();
        let desc = Self {
            codec_version,
            family_id,
            generator_version,
            ruleset_rev,
            size,
            seed,
            modifiers,
            bounds_width,
            bounds_height,
        };
        let stored_fp = u32::from_le_bytes(bytes[32..36].try_into().unwrap());
        if (desc.fingerprint() as u32) != stored_fp {
            return Err(DescriptorError::ChecksumMismatch);
        }
        Ok(desc)
    }

    /// Shareable canonical ASCII descriptor string for Copy/Paste.
    pub fn to_canonical_text(&self) -> String {
        format!(
            "EIDOLITH-ECDS1;fam={};gen={};rule={};size={};seed={};mod={};fp={:016x}",
            self.family_id,
            self.generator_version,
            self.ruleset_rev,
            self.size as u8,
            self.seed,
            self.modifiers.canonical_string(),
            self.fingerprint(),
        )
    }

    /// Strictly parse a canonical text descriptor; rejects duplicates, unknowns,
    /// overflow, locale separators, and fingerprint mismatches.
    pub fn from_canonical_text(input: &str) -> Result<Self, DescriptorError> {
        let s = input.trim();
        let mut parts = s.split(';');
        match parts.next() {
            Some("EIDOLITH-ECDS1") => {}
            _ => return Err(DescriptorError::ForeignMagic),
        }
        let mut fam: Option<u16> = None;
        let mut gen: Option<u16> = None;
        let mut rule: Option<u16> = None;
        let mut size: Option<Size> = None;
        let mut seed: Option<i64> = None;
        let mut mods: Option<ModifierFlags> = None;
        let mut fp: Option<u64> = None;

        for kv in parts {
            let (k, v) = kv
                .split_once('=')
                .ok_or(DescriptorError::MalformedField("missing '='"))?;
            let k = k.trim();
            let v = v.trim();
            match k {
                "fam" => {
                    if fam.is_some() {
                        return Err(DescriptorError::DuplicateField("fam"));
                    }
                    fam = Some(v.parse::<u16>().map_err(|_| DescriptorError::MalformedField("fam"))?);
                }
                "gen" => {
                    if gen.is_some() {
                        return Err(DescriptorError::DuplicateField("gen"));
                    }
                    gen = Some(v.parse::<u16>().map_err(|_| DescriptorError::MalformedField("gen"))?);
                }
                "rule" => {
                    if rule.is_some() {
                        return Err(DescriptorError::DuplicateField("rule"));
                    }
                    rule = Some(v.parse::<u16>().map_err(|_| DescriptorError::MalformedField("rule"))?);
                }
                "size" => {
                    if size.is_some() {
                        return Err(DescriptorError::DuplicateField("size"));
                    }
                    let idx = v.parse::<u8>().map_err(|_| DescriptorError::UnsupportedSize(255))?;
                    size = Some(size_from_u8(idx).ok_or(DescriptorError::UnsupportedSize(idx))?);
                }
                "seed" => {
                    if seed.is_some() {
                        return Err(DescriptorError::DuplicateField("seed"));
                    }
                    seed = Some(parse_legacy_seed(v)?);
                }
                "mod" => {
                    if mods.is_some() {
                        return Err(DescriptorError::DuplicateField("mod"));
                    }
                    mods = Some(ModifierFlags::parse(v)?);
                }
                "fp" => {
                    if fp.is_some() {
                        return Err(DescriptorError::DuplicateField("fp"));
                    }
                    fp = Some(u64::from_str_radix(v, 16).map_err(|_| DescriptorError::MalformedField("fp"))?);
                }
                _ => return Err(DescriptorError::UnknownField),
            }
        }

        let family_id = fam.ok_or(DescriptorError::MalformedField("missing fam"))?;
        let generator_version = gen.ok_or(DescriptorError::MalformedField("missing gen"))?;
        let ruleset_rev = rule.ok_or(DescriptorError::MalformedField("missing rule"))?;
        let size = size.ok_or(DescriptorError::MalformedField("missing size"))?;
        let seed = seed.ok_or(DescriptorError::MalformedField("missing seed"))?;
        let modifiers = mods.ok_or(DescriptorError::MalformedField("missing mod"))?;
        if family_id != COSMO_FAMILY_ID {
            return Err(DescriptorError::UnsupportedFamily(family_id));
        }
        if generator_version != COSMO_GENERATOR_VERSION {
            return Err(DescriptorError::UnsupportedGeneratorVersion(generator_version));
        }
        let (bounds_width, bounds_height) = size.dimensions();
        let desc = Self {
            codec_version: CODEC_VERSION,
            family_id,
            generator_version,
            ruleset_rev,
            size,
            seed,
            modifiers,
            bounds_width,
            bounds_height,
        };
        if let Some(expected_fp) = fp {
            if expected_fp != desc.fingerprint() {
                return Err(DescriptorError::ChecksumMismatch);
            }
        }
        Ok(desc)
    }

    pub fn contains(&self, x: i32, y: i32) -> bool {
        let half = self.bounds_width / 2;
        x >= -half && x < half && y >= 0 && y < self.bounds_height
    }
}

/// Validate a descriptor against all structural invariants.
pub fn validate_descriptor(desc: &WorldDescriptor) -> Result<(), DescriptorError> {
    if desc.codec_version != CODEC_VERSION {
        return Err(DescriptorError::UnsupportedCodecVersion(desc.codec_version));
    }
    if desc.family_id != COSMO_FAMILY_ID {
        return Err(DescriptorError::UnsupportedFamily(desc.family_id));
    }
    if desc.generator_version != COSMO_GENERATOR_VERSION {
        return Err(DescriptorError::UnsupportedGeneratorVersion(desc.generator_version));
    }
    if !desc.modifiers.is_valid() {
        return Err(DescriptorError::UnknownModifier);
    }
    let (w, h) = desc.size.dimensions();
    if desc.bounds_width != w || desc.bounds_height != h || w <= 0 || h <= 0 {
        return Err(DescriptorError::InvalidBounds);
    }
    Ok(())
}

/// Parse a numeric signed 64-bit seed preserving historical negative inputs
/// such as `-71432969`, rejecting Unicode minus, whitespace inside digits,
/// commas/locale grouping, leading `+` with empty body, and `i64` overflow.
pub fn parse_legacy_seed(raw: &str) -> Result<i64, DescriptorError> {
    let s = raw.trim();
    if s.is_empty() {
        return Err(DescriptorError::InvalidSeed);
    }
    // Accept ASCII optional sign and ASCII digits only (locale-independent).
    let (neg, digits) = if let Some(rest) = s.strip_prefix('-') {
        (true, rest)
    } else if let Some(rest) = s.strip_prefix('+') {
        (false, rest)
    } else {
        (false, s)
    };
    if digits.is_empty() || !digits.bytes().all(|b| b.is_ascii_digit()) {
        return Err(DescriptorError::InvalidSeed);
    }
    // Strip leading zeros for canonical handling while checking overflow accurately.
    let stripped = digits.trim_start_matches('0');
    if stripped.is_empty() {
        return Ok(0);
    }
    // Parse magnitude in u64 to allow i64::MIN (-9223372036854775808).
    let mag: u64 = stripped
        .parse::<u64>()
        .map_err(|_| DescriptorError::SeedOverflow)?;
    if neg {
        const ABS_MIN: u64 = (i64::MAX as u64) + 1;
        if mag > ABS_MIN {
            return Err(DescriptorError::SeedOverflow);
        }
        if mag == ABS_MIN {
            Ok(i64::MIN)
        } else {
            Ok(-(mag as i64))
        }
    } else {
        if mag > i64::MAX as u64 {
            return Err(DescriptorError::SeedOverflow);
        }
        Ok(mag as i64)
    }
}

/// Explicitly separates runtime/storage/visual identities from base geography.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct WorldIdentity {
    pub world_id: [u8; 16],
    pub slot_session: u64,
    pub request_epoch: u64,
    pub surface_gen: u64,
    pub sim_tick: u64,
    pub visual_epoch: u64,
    pub durable_rev: u64,
}

impl WorldIdentity {
    pub fn fresh(world_id: [u8; 16], slot_session: u64) -> Self {
        Self {
            world_id,
            slot_session,
            request_epoch: 1,
            surface_gen: 1,
            sim_tick: 0,
            visual_epoch: 1,
            durable_rev: 0,
        }
    }

    pub fn is_valid(&self) -> bool {
        self.world_id != [0u8; 16] && self.slot_session > 0
    }
}

/// SplitMix64 finalizer — deterministic, fast, zero external dependencies.
#[inline]
pub const fn mix64(mut z: u64) -> u64 {
    z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    z ^ (z >> 31)
}

/// Independent deterministic domain-separated hash.
/// Never depends on thread ID, worker completion order, camera, or wall clock.
#[inline]
pub const fn hash_domain(
    descriptor_fp: u64,
    namespace: u64,
    owner_key: u64,
    x: i32,
    y: i32,
    ordinal: u32,
) -> u64 {
    let mut z = descriptor_fp.wrapping_add(namespace.wrapping_mul(0x9E37_79B9_7F4A_7C15));
    z = mix64(z ^ owner_key);
    let xy = (x as u32 as u64) | ((y as u32 as u64) << 32);
    z = mix64(z ^ xy);
    mix64(z ^ ordinal as u64)
}

/// Deterministic integer bilinear noise on an unbounded signed lattice returning `0..=4096`.
/// Uses `div_euclid`/`rem_euclid` so negative coordinates are completely seamless.
#[inline]
pub fn lattice_noise(fp: u64, ns: u64, x: i32, y: i32, sx: i32, sy: i32, ord: u32) -> i32 {
    let sx = sx.max(1);
    let sy = sy.max(1);
    let ix = x.div_euclid(sx);
    let iy = y.div_euclid(sy);
    let ux = i64::from(x.rem_euclid(sx));
    let uy = i64::from(y.rem_euclid(sy));
    let sx64 = i64::from(sx);
    let sy64 = i64::from(sy);
    let sample = |gx: i32, gy: i32| -> i64 {
        (hash_domain(fp, ns, 0, gx, gy, ord) & 0xFFF) as i64 // 0..=4095
    };
    let top = sample(ix, iy) * (sx64 - ux) + sample(ix + 1, iy) * ux;
    let bot = sample(ix, iy + 1) * (sx64 - ux) + sample(ix + 1, iy + 1) * ux;
    let v = (top * (sy64 - uy) + bot * uy) / (sx64 * sy64);
    v.clamp(0, 4096) as i32
}

#[inline]
pub const fn size_from_u8(v: u8) -> Option<Size> {
    match v {
        0 => Some(Size::Tiny),
        1 => Some(Size::Small),
        2 => Some(Size::Medium),
        3 => Some(Size::Large),
        4 => Some(Size::Vast),
        5 => Some(Size::Colossal),
        6 => Some(Size::Titanic),
        _ => None,
    }
}

/// Deterministic IEEE CRC-32 (no external deps).
pub fn crc32_simple(data: &[u8]) -> u32 {
    let mut crc: u32 = 0xFFFF_FFFF;
    for &b in data {
        crc ^= u32::from(b);
        for _ in 0..8 {
            let mask = (crc & 1).wrapping_neg();
            crc = (crc >> 1) ^ (0xEDB8_8320 & mask);
        }
    }
    !crc
}
