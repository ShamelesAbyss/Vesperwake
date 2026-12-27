//! VSPR v6 changes only the edit section. Its two u16 counts (depleted, edits)
//! precede the owner (seed and, for VPC1 only, its 16-byte world ID),
//! sorted (cell, tile:u8) edits and sorted depleted cells.
//! All occupied deposits are included, so even a structural reader can enforce
//! both independent limits. The v5 inventory, pose, tail and CRC are unchanged.
use super::{VesperWorld, MAX_DEPLETED_VEINS, MAX_EDITS, MAX_SAVE_LENGTH};
use crate::materials::CanonicalMaterial;

// Up to 2048 records, write each position verbatim. Larger sorted lists
// split the 30-bit position at bit 16 (Elias–Fano). Store bit i + high[i]
// for record i, then the low u16 of each position in its original row.
// The bitmap has exactly n set bits. No escape codes or variable loops
// controlled by unchecked save data. All bytes remain under the VSPR CRC.
const LAST_HIGH: usize = (1 << 14) - 1;
const fn bitmap_len(n: usize) -> usize {
    if n <= 2048 {
        0
    } else {
        (LAST_HIGH + n + 7) / 8
    }
}

const fn coords(n: usize) -> usize {
    if n <= 2048 {
        n * 4
    } else {
        n * 2 + bitmap_len(n)
    }
}

pub(super) const fn size(edits: usize, veins: usize, continental: bool) -> usize {
    104 + 8 + (if continental { 16 } else { 0 }) + edits + coords(edits) + coords(veins)
}

const _: () = assert!(size(MAX_EDITS, MAX_DEPLETED_VEINS, true) <= MAX_SAVE_LENGTH);

fn reserve_map(out: &mut Vec<u8>, n: usize) -> Option<usize> {
    let start = out.len();
    let len = bitmap_len(n);
    out.resize(start + len, 0);
    (len > 0).then_some(start)
}

fn write_position(out: &mut Vec<u8>, map: Option<usize>, index: usize, word: u32) {
    if let Some(start) = map {
        let bit = index + (word >> 16) as usize;
        out[start + bit / 8] |= 1 << (bit % 8);
        out.extend_from_slice(&(word as u16).to_be_bytes());
    } else {
        out.extend_from_slice(&word.to_be_bytes());
    }
}

pub(super) struct Positions<'a> {
    map: &'a [u8],
    bit: usize,
    index: usize,
}

impl<'a> Positions<'a> {
    pub(super) fn read(bytes: &'a [u8], cur: &mut usize, n: usize) -> Result<Self, &'static str> {
        let end = *cur + bitmap_len(n);
        let map = bytes.get(*cur..end).ok_or("short coordinate bitmap")?;
        if !map.is_empty() && map.iter().map(|b| b.count_ones() as usize).sum::<usize>() != n {
            return Err("invalid coordinate bitmap");
        }
        *cur = end;
        Ok(Self {
            map,
            bit: 0,
            index: 0,
        })
    }

    pub(super) fn next(&mut self, bytes: &[u8], cur: &mut usize) -> Result<u32, &'static str> {
        if self.map.is_empty() {
            let word = bytes.get(*cur..*cur + 4).ok_or("short position")?;
            *cur += 4;
            return Ok(u32::from_be_bytes(word.try_into().unwrap()));
        }
        while self.map.get(self.bit / 8).ok_or("missing position")? & (1 << (self.bit % 8)) == 0 {
            self.bit += 1;
        }
        let high = self.bit - self.index;
        if high > LAST_HIGH {
            return Err("nonzero coordinate padding");
        }
        self.bit += 1;
        self.index += 1;
        let low = bytes.get(*cur..*cur + 2).ok_or("short low position")?;
        *cur += 2;
        Ok(((high as u32) << 16) | u32::from(u16::from_be_bytes(low.try_into().unwrap())))
    }
}

impl VesperWorld {
    pub(super) fn ore(mat: CanonicalMaterial) -> bool {
        matches!(
            mat,
            CanonicalMaterial::FlintDeposit
                | CanonicalMaterial::CopperOre
                | CanonicalMaterial::IronOre
        )
    }

    pub(super) fn fresh_vein(&self, x: i32, y: i32) -> bool {
        Self::ore(self.mineral_at(x, y))
    }

    // Bias signed coordinates so numerical order is exactly BTree order.
    // Classic uses 21+8 bits. Continental uses 17+13, independent of sea level.
    fn pack_cell(&self, (x, y): (i32, i32)) -> u32 {
        if self.continental.is_some() {
            ((x + 65536) as u32) << 13 | (y + 4096) as u32
        } else {
            ((x + 1048576) as u32) << 8 | (y + 128) as u32
        }
    }

    pub(super) fn unpack_cell(&self, word: u32) -> Result<(i32, i32), &'static str> {
        let (x, y) = if self.continental.is_some() {
            ((word >> 13) as i32 - 65536, (word & 8191) as i32 - 4096)
        } else {
            ((word >> 8) as i32 - 1048576, (word & 255) as i32 - 128)
        };
        // Reject reserved bits and coordinates beyond this world's actual bounds.
        if !self.editable(x, y) {
            return Err("invalid packed coordinate");
        }
        Ok((x, y))
    }

    pub(super) fn write_vein_journal(&self, out: &mut Vec<u8>) {
        out.extend_from_slice(&(self.depleted_veins.len() as u16).to_be_bytes());
        out.extend_from_slice(&(self.edits.len() as u16).to_be_bytes());
        // A transferred journal may still be geologically plausible on another
        // seed. Bind the records to this exact owner independently of the CRC.
        out.extend_from_slice(&self.seed.to_be_bytes());
        if let Some(key) = self.continental_key() {
            out.extend_from_slice(&key.id);
        }
        let map = reserve_map(out, self.edits.len());
        for (index, (&pos, &tile)) in self.edits.iter().enumerate() {
            write_position(out, map, index, self.pack_cell(pos));
            out.push(tile);
        }
        let map = reserve_map(out, self.depleted_veins.len());
        for (index, &pos) in self.depleted_veins.iter().enumerate() {
            write_position(out, map, index, self.pack_cell(pos));
        }
    }

    pub(super) fn read_vein_journal(
        &mut self,
        bytes: &[u8],
        cur: &mut usize,
        total: usize,
    ) -> Result<(), &'static str> {
        // The caller already inferred every spent deposit still covered by an
        // edit. Require those exact coordinates in the explicit list as well.
        let implicit = self.depleted_veins.len();
        if total <= implicit {
            return Err("no restored vein");
        }
        let mut previous = None;
        let mut positions = Positions::read(bytes, cur, total)?;
        for _ in 0..total {
            let pos = self.unpack_cell(positions.next(bytes, cur)?)?;
            if previous.is_some_and(|p| p >= pos) {
                return Err("unsorted vein journal");
            }
            previous = Some(pos);
            if !self.depleted_veins.contains(&pos) {
                if self.depleted_veins.len() == total
                    || !Self::ore(self.virgin_mineral(pos.0, pos.1))
                {
                    return Err("invalid depleted vein");
                }
                self.depleted_veins.insert(pos);
            }
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::vesper_world::{MINE_VEIN_LIMIT, PLACE_READY, TILE_AIR, TILE_STONE};

    #[test]
    fn dense_positions_match_kotlin_and_reject_padding_or_truncation() {
        for (n, crc) in [
            (2048, 0xe7438d99),
            (2049, 0x1094fe7b),
            (8192, 0x421fce0c),
            (20480, 0x0d384d89),
        ] {
            let mut bytes = Vec::new();
            let map = reserve_map(&mut bytes, n);
            let position = |i: usize| (i as u64 * 0x3fffffff / (n - 1) as u64) as u32;
            for i in 0..n {
                write_position(&mut bytes, map, i, position(i));
            }
            assert_eq!(bytes.len(), coords(n));
            assert_eq!(crate::vesper_world::crc32_ieee(&bytes), crc);
            let read = |bytes: &[u8]| -> Result<(), &'static str> {
                let mut cur = 0;
                let mut positions = Positions::read(bytes, &mut cur, n)?;
                for i in 0..n {
                    assert_eq!(positions.next(bytes, &mut cur)?, position(i));
                }
                assert_eq!(cur, bytes.len());
                Ok(())
            };
            read(&bytes).unwrap();
            assert!(read(&bytes[..bytes.len() - 1]).is_err());
            if n > 2048 {
                let mut missing = bytes.clone();
                missing[0] ^= 1;
                assert!(read(&missing).is_err());
            }
            if n == 8192 {
                bytes[3071] ^= 0xc0;
                assert!(read(&bytes).is_err());
            }
        }
    }

    #[test]
    fn both_journals_fit_and_the_last_restoration_frees_an_edit() {
        let mut w = VesperWorld::new(142, 1);
        let deposits: Vec<_> = (0..10000)
            .flat_map(|x| (30..128).map(move |y| (x, y)))
            .filter(|&(x, y)| w.fresh_vein(x, y))
            .take(MAX_DEPLETED_VEINS + 1)
            .collect();
        let fresh = deposits[MAX_DEPLETED_VEINS];
        let open = deposits[0];
        w.tool_tier = 2;
        w.depleted_veins.extend(&deposits[..MAX_DEPLETED_VEINS]);
        w.edits.insert(open, TILE_AIR);
        for i in 1..MAX_EDITS {
            w.edits.insert((10000 + i as i32, -1), TILE_STONE);
        }
        w.inventory[TILE_STONE as usize] = 1;
        let bytes = w.encode_save();
        assert_eq!(bytes.len(), 73_328);
        assert!(bytes.len() <= MAX_SAVE_LENGTH);
        let mut w = VesperWorld::decode_save(&bytes, 2).unwrap();
        assert_eq!(w.encode_save(), bytes);
        let pose = (w.x, w.y);
        w.x = open.0 as f64 + 0.5;
        w.y = open.1 as f64 - 2.;
        assert_eq!(w.place(2, 1, open.0, open.1, TILE_STONE), PLACE_READY);
        assert_eq!(w.edit_count(), MAX_EDITS - 1);
        assert_eq!(w.mineral_at(open.0, open.1), CanonicalMaterial::Stone);
        assert!(w.mine(2, 2, open.0, open.1));
        assert_eq!((w.flint, w.copper, w.iron), (0, 0, 0));
        assert_eq!(w.place(2, 3, open.0, open.1, TILE_STONE), PLACE_READY);
        w.x = fresh.0 as f64 + 0.5;
        w.y = fresh.1 as f64 - 2.;
        let previous = w.encode_save();
        assert_eq!(w.work_mine(2, 4, fresh.0, fresh.1), MINE_VEIN_LIMIT);
        assert!(!w.mine(2, 5, fresh.0, fresh.1));
        assert!(!w.mine_material(fresh.0, fresh.1));
        assert_eq!(w.encode_save(), previous);
        (w.x, w.y) = pose;
        assert_eq!(w.edit_count(), MAX_EDITS - 1);
        let restored = w.encode_save();
        assert_eq!(
            VesperWorld::decode_save(&restored, 3)
                .unwrap()
                .encode_save(),
            restored
        );
    }
}
