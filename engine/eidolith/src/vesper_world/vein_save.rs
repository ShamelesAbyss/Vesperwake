//! VSPR v6 changes only the edit section. Its two u16 counts (depleted, edits)
//! precede sorted (cell:u32, tile:u8) edits and sorted depleted cells (u32).
//! All occupied deposits are included, so even a structural reader can enforce
//! both independent limits. The v5 inventory, pose, tail and CRC are unchanged.
use super::{VesperWorld, MAX_DEPLETED_VEINS, MAX_EDITS, MAX_SAVE_LENGTH};
use crate::materials::CanonicalMaterial;

const _: () = assert!(104 + 5 * MAX_EDITS + 4 * MAX_DEPLETED_VEINS <= MAX_SAVE_LENGTH);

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
        for (&pos, &tile) in &self.edits {
            out.extend_from_slice(&self.pack_cell(pos).to_be_bytes());
            out.push(tile);
        }
        for &pos in &self.depleted_veins {
            out.extend_from_slice(&self.pack_cell(pos).to_be_bytes());
        }
    }

    pub(super) fn read_vein_journal(&mut self, bytes: &[u8]) -> Result<(), &'static str> {
        // The caller already inferred every spent deposit still covered by an
        // edit. Require those exact coordinates in the explicit list as well.
        let implicit = self.depleted_veins.len();
        let total = bytes.len() / 4;
        if total <= implicit {
            return Err("no restored vein");
        }
        let mut previous = None;
        for bytes in bytes.chunks_exact(4) {
            let pos = self.unpack_cell(u32::from_be_bytes(bytes.try_into().unwrap()))?;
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
    use crate::vesper_world::{MINE_EDIT_LIMIT, PLACE_READY, TILE_AIR, TILE_STONE};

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
        assert_eq!(bytes.len(), MAX_SAVE_LENGTH);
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
        assert_eq!(w.work_mine(2, 4, fresh.0, fresh.1), MINE_EDIT_LIMIT);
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
