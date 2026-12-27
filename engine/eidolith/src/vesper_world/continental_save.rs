//! Continental-specific outer save envelope. No changes to the inner VSPR codec.
use super::{crc32_ieee, MAX_SAVE_LENGTH, VSPR_MAGIC};
use crate::{
    genesis::Size,
    worldforge::{
        terrain::TERRAIN_PROFILE_VERSION, world_plan::TERRAIN_PROFILE_VERSION_DEEP_COUNTRY,
        WorldKey,
    },
};

use crate::worldforge::watershed::{ForgeConfig, Watershed};
const FORGE_BYTES: usize = 28;
const MAGIC: &[u8; 4] = b"VPC1";
const ENVELOPE_VERSION: u16 = 1;
const HEADER: usize = 38;
const TAIL: usize = 4;
pub const MAX_NATIVE_SAVE_LENGTH: usize =
    MAX_SAVE_LENGTH + HEADER + TAIL + 50 + 40 + 262144 + crate::leat::MAX_LEAT + MAX_BELT + 8 + FORGE_BYTES;
const MAX_BELT: usize = 628;

pub(super) fn matches(bytes: &[u8]) -> bool {
    bytes.starts_with(MAGIC)
}

pub(super) fn wrap(
    key: WorldKey,
    terrain_version: u16,
    land: Option<&Watershed>,
    body: &[u8],
    wild: &crate::wild::Wild,
    roots: &crate::roots::Roots,
) -> Vec<u8> {
    let kit = roots.kit.encode();
    let mut out = Vec::with_capacity(HEADER + body.len() + TAIL);
    out.extend_from_slice(MAGIC);
    out.extend_from_slice(
        &(if !kit.is_empty() {
            5u16
        } else if roots.leat.is_some() {
            4u16
        } else if roots.active {
            3u16
        } else if wild.history.is_some() {
            2u16
        } else {
            ENVELOPE_VERSION
        })
        .to_be_bytes(),
    );
    out.extend_from_slice(&terrain_version.to_be_bytes());
    out.extend_from_slice(&key.id);
    out.extend_from_slice(&key.seed.to_be_bytes());
    out.push(key.size as u8);
    // The profile marker distinguishes Watershed from a damaged V2 tag.
    // I and U are distinct geological revisions of the Nightfall profile.
    let config = land.map(|w| w.config).unwrap_or_default();
    let custom = config != ForgeConfig::default();
    out.push(if custom { b'F' } else if land.is_some_and(|w| w.infinitum) { b'I' } else { crate::worldforge::watershed::marker(terrain_version) });
    out.extend_from_slice(&(body.len() as u32).to_be_bytes());
    out.extend_from_slice(body);
    wild.append(&mut out);
    if !kit.is_empty() {
        out.extend_from_slice(b"BLT1");
        out.extend_from_slice(&((24 + kit.len()) as u32).to_be_bytes());
        out.extend_from_slice(&key.id);
        out.extend_from_slice(&kit);
    }
    if let Some(leat) = &roots.leat {
        leat.append(&mut out, key.id);
    }
    roots.append(&mut out, key.id);
    if terrain_version == crate::worldforge::watershed::UNIFIED {
        if custom {
            out.extend_from_slice(b"VWF1");
            out.extend(config.0.map(|v| v as u8));
        }
        out.extend_from_slice(b"WAY1");
        out.extend_from_slice(&roots.discoveries.to_be_bytes());
    }
    out.extend_from_slice(&crc32_ieee(&out).to_be_bytes());
    out
}

type Snapshot<'a> = (WorldKey, u16, &'a [u8], crate::wild::Wild, crate::roots::Roots, ForgeConfig);
pub(super) fn unwrap(bytes: &[u8]) -> Result<Snapshot<'_>, &'static str> {
    if !(HEADER + TAIL + 74..=MAX_NATIVE_SAVE_LENGTH).contains(&bytes.len()) {
        return Err("invalid Continental save length");
    }
    let crc_pos = bytes.len() - TAIL;
    if u32::from_be_bytes(bytes[crc_pos..].try_into().unwrap()) != crc32_ieee(&bytes[..crc_pos]) {
        return Err("Continental save crc mismatch");
    }
    let terrain_version = u16::from_be_bytes(bytes[6..8].try_into().unwrap());
    if !matches(bytes)
        || !(1..=5).contains(&u16::from_be_bytes(bytes[4..6].try_into().unwrap()))
        || !matches!(
            terrain_version,
            TERRAIN_PROFILE_VERSION | TERRAIN_PROFILE_VERSION_DEEP_COUNTRY | crate::worldforge::watershed::VERSION | crate::worldforge::watershed::COSMO_RIVER | crate::worldforge::watershed::UNIFIED
        )
        || (bytes[33] != crate::worldforge::watershed::marker(terrain_version)
            && !(terrain_version == crate::worldforge::watershed::UNIFIED && matches!(bytes[33],b'I' | b'F')))
    {
        return Err("unsupported Continental envelope or terrain revision");
    }
    let declared = u32::from_be_bytes(bytes[34..38].try_into().unwrap()) as usize;
    if declared > MAX_SAVE_LENGTH || declared > crc_pos - HEADER {
        return Err("bad VSPR length");
    }
    let end = HEADER + declared;
    if end < HEADER + 74 {
        return Err("short VSPR");
    }
    let body = &bytes[HEADER..end];
    if body.len() != declared || body[..4] != VSPR_MAGIC.to_be_bytes() {
        return Err("invalid Continental save body");
    }
    let body_version = u32::from_be_bytes(body[4..8].try_into().unwrap());
    if !(3..=6).contains(&body_version) {
        return Err("unsupported Continental save body version");
    }
    let id = bytes[8..24].try_into().unwrap();
    let seed = i64::from_be_bytes(bytes[24..32].try_into().unwrap());
    if id == [0; 16] || i64::from_be_bytes(body[8..16].try_into().unwrap()) != seed {
        return Err("Continental world identity mismatch");
    }
    let size = *Size::ALL
        .get(bytes[32] as usize)
        .ok_or("bad Continental world size")?;
    let key = WorldKey { id, seed, size };
    let extra = &bytes[end..crc_pos];
    let (extra, discoveries) = if terrain_version == crate::worldforge::watershed::UNIFIED {
        let (pages, way) = extra.split_at(extra.len().checked_sub(8).ok_or("missing discoveries")?);
        let mask = u32::from_be_bytes(way[4..].try_into().unwrap());
        if &way[..4] != b"WAY1" || mask >> 9 != 0 {
            return Err("invalid world discoveries");
        }
        (pages, mask)
    } else {
        (extra, 0)
    };
    // Only F selects the extra 28 bytes. I and U retain their exact lengths.
    // Decode this before the VSPR pose, edits, anchors or discovery addresses.
    let (extra, config) = if bytes[33] == b'F' {
        let (pages, desc) = extra.split_at(extra.len().checked_sub(FORGE_BYTES).ok_or("missing forge descriptor")?);
        let config = ForgeConfig(std::array::from_fn(|i|desc[4+i] as i8));
        if &desc[..4]!=b"VWF1" || !config.valid() || config==ForgeConfig::default() {
            return Err("invalid forge descriptor");
        }
        (pages,config)
    } else { (extra,ForgeConfig::default()) };
    let n = match bytes[5] {
        1 if extra.is_empty() => 0,
        2 if extra.len() == 50 => 50,
        3..=5 if extra.starts_with(b"WLD1") && extra.len() >= 90 => 50,
        5 if extra.starts_with(b"BLT1") => 0,
        4 if extra.starts_with(b"LET1") => 0,
        3 if extra.starts_with(b"RRT1") => 0,
        _ => return Err("wrong VPC1 page directory"),
    };
    let mut pages = &extra[n..];
    let mut channel = None;
    let mut kit = crate::kit::Kit::default();
    if bytes[5] == 5 {
        if terrain_version < 2
            || pages.len() < 44
            || !pages.starts_with(b"BLT1")
            || pages[8..24] != id
        {
            return Err("invalid equipment binding");
        }
        let length = u32::from_be_bytes(pages[4..8].try_into().unwrap()) as usize;
        if !(44..=MAX_BELT).contains(&length) || length > pages.len() {
            return Err("equipment length");
        }
        kit = crate::kit::Kit::read(&pages[24..length])?;
        if kit.encode() != pages[24..length] {
            return Err("noncanonical equipment");
        }
        pages = &pages[length..];
    }
    if bytes[5] == 4 || (bytes[5] == 5 && pages.starts_with(b"LET1")) {
        if terrain_version < 2 || pages.len() < 8 || &pages[..4] != b"LET1" {
            return Err("missing waterworks");
        }
        let length = u32::from_be_bytes(pages[4..8].try_into().unwrap()) as usize;
        channel = Some(crate::leat::Leat::read(
            pages.get(..length).ok_or("truncated span")?,
            id,
        )?);
        pages = &pages[length..];
    }
    let mut roots = if bytes[5] >= 3 {
        // Watershed alone admits noncentral landings. The HRT bytes and
        // caps are unchanged. Check the natural height again on admission.
        let half=matches!(terrain_version,3..=5).then(||key.size.dimensions().0/2);
        let mut roots = crate::roots::Roots::read_for(pages, id,half,crate::hearth::wayfire::spacing(config.0[23]))?;
        roots.kit = kit;
        roots.leat = channel;
        roots
    } else {
        Default::default()
    };
    roots.discoveries = discoveries;
    let wild = crate::wild::Wild::read(key, &extra[..n])?;
    if terrain_version != crate::worldforge::watershed::UNIFIED
        && wild.history.as_ref().is_some_and(|h| h.is_native())
    {
        return Err("native affliction outside Unified terrain");
    }
    Ok((
        key,
        terrain_version,
        body,
        wild,
        roots,
        config,
    ))
}
