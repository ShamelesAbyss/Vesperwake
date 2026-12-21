// SPDX-License-Identifier: Apache-2.0
//! A single walkable step from a spent Furnace to the Oracle.
//! No tunnel search, new station or remembered route. Read both adjacent
//! faces only on an eligible odd landing, including after a normal reopen.
use super::*;
use crate::worldforge::watershed::COSMO_RIVER;

impl VesperWorld {
    pub(super) fn publish_oracle_passage(&self, x: i32, y: i32, p: &mut [i32; 28]) {
        if self.terrain_version() != COSMO_RIVER || x.rem_euclid(2) != 1 {
            return;
        }
        // Prefer an open passage, then the least cutting. A tie points east.
        let choice = [1, -1]
            .into_iter()
            .filter_map(|dx| self.oracle_wall(x + dx, y).map(|cuts| (dx, cuts)))
            .min_by_key(|&(_, cuts)| cuts);
        if let Some((dx, cuts)) = choice {
            // The existing idle bearing and alcove command. The lift and
            // rematch stay available. Stepping across still resolves station().
            p[13] = dx;
            if cuts > 0 {
                p[8] = 84;
            }
        }
    }

    fn oracle_wall(&self, x: i32, y: i32) -> Option<usize> {
        if self.tile(x, y) != TILE_STONE
            || self.station(x, y) != Some(Boss::CinderOracle)
            || self.shifting_floor(x, y - 3)
        {
            return None;
        }
        let mut cuts = 0;
        for row in [y - 1, y - 2] {
            if self.flowing(x, row)
                || matches!(
                    self.continental_cell(x, row)?.matter,
                    Matter::Water | Matter::Lava
                )
            {
                return None;
            }
            match self.tile(x, row) {
                TILE_AIR => (),
                TILE_STONE if !self.edits.contains_key(&(x, row)) && self.can_chip(x, row) => {
                    cuts += 1;
                }
                _ => return None,
            }
        }
        // can_chip checks one edit at a time. Preflight both together so
        // a nearly full pack or world never offers half an alcove.
        room_for_passage(self.edits.len(), self.inventory[TILE_STONE as usize], cuts)
            .then_some(cuts)
    }
}

fn room_for_passage(edits: usize, stone: i32, cuts: usize) -> bool {
    edits + cuts <= MAX_EDITS && stone <= (MAX_EDITS - cuts) as i32
}

#[test]
fn an_open_step_stays_walkable_when_a_two_stone_cut_would_overflow() {
    let n = MAX_EDITS;
    for cuts in 0..=2 {
        for free in 0..=2 {
            assert_eq!(room_for_passage(n - free, 0, cuts), free >= cuts);
            assert_eq!(room_for_passage(0, (n - free) as i32, cuts), free >= cuts);
        }
    }
}
