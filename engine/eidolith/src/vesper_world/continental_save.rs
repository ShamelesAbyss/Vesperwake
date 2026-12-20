//! Continental-specific outer save envelope. No changes to the inner VSPR codec.
use super::{crc32_ieee, MAX_SAVE_LENGTH, VSPR_MAGIC};
use crate::{
    genesis::Size,
    worldforge::{
        terrain::TERRAIN_PROFILE_VERSION, world_plan::TERRAIN_PROFILE_VERSION_DEEP_COUNTRY,
        WorldKey,
    },
};

const MAGIC: &[u8; 4] = b"VPC1";
const ENVELOPE_VERSION: u16 = 1;
const HEADER: usize = 38;
const TAIL: usize = 4;
pub const MAX_NATIVE_SAVE_LENGTH: usize = MAX_SAVE_LENGTH + HEADER + TAIL + 50;

pub(super) fn matches(bytes: &[u8]) -> bool {
    bytes.starts_with(MAGIC)
}

pub(super) fn wrap(
    key: WorldKey,
    terrain_version: u16,
    body: &[u8],
    wild: &crate::wild::Wild,
) -> Vec<u8> {
    let mut out = Vec::with_capacity(HEADER + body.len() + TAIL + if wild.history.is_some() { 50 } else { 0 });
    out.extend_from_slice(MAGIC);
    out.extend_from_slice(&(if wild.history.is_some() { 2u16 } else { ENVELOPE_VERSION }).to_be_bytes());
    out.extend_from_slice(&terrain_version.to_be_bytes());
    out.extend_from_slice(&key.id);
    out.extend_from_slice(&key.seed.to_be_bytes());
    out.push(key.size as u8);
    out.push(0);
    out.extend_from_slice(&(body.len() as u32).to_be_bytes());
    out.extend_from_slice(body);
    wild.append(&mut out);
    out.extend_from_slice(&crc32_ieee(&out).to_be_bytes());
    out
}

pub(super) fn unwrap(bytes: &[u8]) -> Result<(WorldKey, u16, &[u8], crate::wild::Wild), &'static str> {
    if !(HEADER + TAIL + 74..=MAX_NATIVE_SAVE_LENGTH).contains(&bytes.len()) {
        return Err("invalid Continental save length");
    }
    let crc_pos = bytes.len() - TAIL;
    if u32::from_be_bytes(bytes[crc_pos..].try_into().unwrap()) != crc32_ieee(&bytes[..crc_pos]) {
        return Err("Continental save crc mismatch");
    }
    let terrain_version = u16::from_be_bytes(bytes[6..8].try_into().unwrap());
    if !matches(bytes)
        || !(1..=2).contains(&u16::from_be_bytes(bytes[4..6].try_into().unwrap()))
        || !matches!(terrain_version, TERRAIN_PROFILE_VERSION | TERRAIN_PROFILE_VERSION_DEEP_COUNTRY)
        || bytes[33] != 0
    {
        return Err("unsupported Continental envelope or terrain revision");
    }
    let declared = u32::from_be_bytes(bytes[34..38].try_into().unwrap()) as usize;
    let end = crc_pos - if bytes[5]==2 {50} else {0};
    if end < HEADER+74 { return Err("short VSPR"); }
    let body = &bytes[HEADER..end];
    if body.len() != declared || body[..4] != VSPR_MAGIC.to_be_bytes() {
        return Err("invalid Continental save body");
    }
    let body_version = u32::from_be_bytes(body[4..8].try_into().unwrap());
    if !(3..=5).contains(&body_version) {
        return Err("unsupported Continental save body version");
    }
    let id = bytes[8..24].try_into().unwrap();
    let seed = i64::from_be_bytes(bytes[24..32].try_into().unwrap());
    if id == [0; 16] || i64::from_be_bytes(body[8..16].try_into().unwrap()) != seed {
        return Err("Continental world identity mismatch");
    }
    let size = *Size::ALL.get(bytes[32] as usize).ok_or("bad Continental world size")?;
    let key = WorldKey { id, seed, size };
    Ok((key, terrain_version, body, crate::wild::Wild::read(key, &bytes[end..crc_pos])?))
}
