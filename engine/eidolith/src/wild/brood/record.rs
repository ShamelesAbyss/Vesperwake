// SPDX-License-Identifier: Apache-2.0
//! BRD1 is a fixed-width opt-in Hearth prefix. Never infer births from nearby
//! terrain, a past encounter, or a pre-existing stock of moss.
use super::*;
use crate::{genesis::Size, vesper_world::crc32_ieee, worldforge::watershed::ForgeConfig};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) struct Family {
    pub(super) key: WorldKey,
    pub(super) config: ForgeConfig,
    pub(super) modern: bool,
    pub(super) kind: i32,
    pub(super) drives: [u8; 3],
    pub(super) born: i64,
    pub(super) parents: [Point; 2],
    pub(super) nest: Point,
    pub(super) bond: bond::Bond,
}

impl Family {
    pub(crate) const BYTES: usize = 92;
    pub(crate) const MAX_BYTES: usize = Self::BYTES + bond::Bond::BYTES;
    pub(crate) fn write(self, b: &mut Vec<u8>) {
        let start = b.len();
        b.extend(b"BRD1");
        b.extend([
            self.key.size as u8,
            self.kind as u8,
            self.modern as u8,
            self.drives[2],
        ]);
        b.extend(self.key.id);
        b.extend(self.key.seed.to_be_bytes());
        b.extend(self.config.0.map(|v| v as u8));
        b.extend(self.born.to_be_bytes());
        for (x, y) in [self.parents[0], self.parents[1], self.nest] {
            b.extend(x.to_be_bytes());
            b.extend(y.to_be_bytes());
        }
        b.extend(crc32_ieee(&b[start..]).to_be_bytes());
        debug_assert_eq!(b.len() - start, Self::BYTES);
        self.bond.append(b, start);
    }

    pub(crate) fn read(
        bytes: &mut &[u8],
        half_width: Option<i32>,
    ) -> Result<Option<Self>, &'static str> {
        if !bytes.starts_with(b"BRD1") {
            return Ok(None);
        }
        const BAD: &str = "invalid nursery record";
        let b = bytes.get(..Self::BYTES).ok_or(BAD)?;
        if b[88..] != crc32_ieee(&b[..88]).to_be_bytes() {
            return Err(BAD);
        }
        let key = WorldKey {
            id: b[8..24].try_into().unwrap(),
            seed: i64::from_be_bytes(b[24..32].try_into().unwrap()),
            size: *Size::ALL.get(b[4] as usize).ok_or(BAD)?,
        };
        let kind = i32::from(b[5]);
        let config = ForgeConfig(std::array::from_fn(|i| b[32 + i] as i8));
        let born = i64::from_be_bytes(b[56..64].try_into().unwrap());
        let point = |i: usize| {
            (
                i32::from_be_bytes(b[i..i + 4].try_into().unwrap()),
                i32::from_be_bytes(b[i + 4..i + 8].try_into().unwrap()),
            )
        };
        let parents = [point(64), point(72)];
        let nest = point(80);
        let (width, height) = key.size.dimensions();
        if key.id == [0; 16]
            || b[6] > 1
            || !config.valid()
            || b[6] == 0 && config != ForgeConfig::default()
            || born <= 0
            || !grazer(kind)
            || half_width != Some(width / 2)
            || parents[0] >= parents[1]
            || parents.contains(&nest)
            || [parents[0], parents[1], nest].iter().any(|&(x, y)| {
                !(-width / 2..width / 2).contains(&x)
                    || y.abs_diff(0) >= height as u32
                    || x.abs_diff(nest.0) > 32
                    || y.abs_diff(nest.1) > 8
            })
        {
            return Err(BAD);
        }
        let drives = grazing::lineage_drives(key.seed, kind, parents, Some(nest)).ok_or(BAD)?;
        if b[7] != drives[2] {
            return Err(BAD);
        }
        let bond = bond::Bond::read(bytes, born, key, nest)?;
        Ok(Some(Self {
            key,
            config,
            modern: b[6] != 0,
            kind,
            drives,
            bond,
            born,
            parents,
            nest,
        }))
    }
}

impl VesperWorld {
    pub(crate) fn valid_family(&self) -> bool {
        let Some(f) = self.roots.hearth.family else {
            return true;
        };
        let Some(land) = self.world_plan().and_then(|p| p.watershed.as_ref()) else {
            return false;
        };
        // Admission uses immutable geology. Excavating a nursery later may
        // prevent a return, but can never make the expedition unreadable.
        self.terrain_version() == UNIFIED
            && self.roots.active
            && self.continental_key() == Some(f.key)
            && land.config == f.config
            && land.infinitum == f.modern
            && self.clock_ticks >= f.born
            && self.clock_ticks >= f.bond.last()
            && self.natural(f.nest.0, f.nest.1) == TILE_MOSS
            && f.parents
                .iter()
                .all(|&(x, y)| self.local_kind(x, y) == Some(f.kind))
    }
}
