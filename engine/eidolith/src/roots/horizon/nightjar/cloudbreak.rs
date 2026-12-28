// SPDX-License-Identifier: Apache-2.0
//! Wind spilling off a rock face. The column belongs to the generated
//! cliff, but its footing, water, headroom and landing are live cells.
use super::VesperWorld;
use crate::vesper_world::TILE_AIR;

#[derive(Clone, Copy)]
pub(super) struct Draft {
    pub col: i32,
    pub floor: i32,
    pub side: i32,
    crest: i32,
}

impl Draft {
    fn catches(self, w: &VesperWorld) -> bool {
        let foot = w.y + 0.72;
        w.gliding
            && self.col == w.x.floor() as i32
            && foot <= f64::from(self.floor)
            && foot > f64::from(self.crest) - 0.35
    }

    pub(super) fn publish(self, w: &VesperWorld, p: &mut [i32; 28]) {
        p[7] = self.col;
        p[8] = self.floor;
        p[9] = self.side;
        p[10] = i32::from(self.catches(w));
        // The lip must clear the boots before the steering cue can turn.
        // Keep it visible through the short coast after lift cuts out.
        // Losing this live draft, leaving the column or folding clears it.
        let gap = f64::from(self.crest) - (w.y + 0.72);
        if w.gliding && self.col == w.x.floor() as i32 && (0.12..=1.35).contains(&gap) {
            p[19] = self.side;
        }
    }
}

impl VesperWorld {
    fn cliff_wind(&self, col: i32) -> Option<Draft> {
        let floor = self.surface(col);
        for side in [-1, 1] {
            let face = col + side;
            let crest = self.surface(face);
            if !(3..=6).contains(&(floor - crest))
                || self.surface(col - side) < floor
                || !self.editable(face, crest - 2)
                || !self.editable(col, floor)
                || self.tile(col, floor) == TILE_AIR
                || self.flowing(col, floor - 1)
                || self.tile(face, crest) == TILE_AIR
                || self.tile(face, crest - 1) != TILE_AIR
                || self.tile(face, crest - 2) != TILE_AIR
                || (crest - 3..floor).any(|row| self.tile(col, row) != TILE_AIR)
                || (crest..floor).any(|row| self.tile(face, row) == TILE_AIR)
            {
                continue;
            }
            return Some(Draft {
                col,
                floor,
                side,
                crest,
            });
        }
        None
    }

    // Scan only a small fan in front of and behind the actor. Always
    // prefer the occupied column. No hidden cave or ore coordinates.
    pub(super) fn visible_draft(&self) -> Option<Draft> {
        let here = self.x.floor() as i32;
        for dx in [0, -1, 1, -2, 2, -3, 3, -4, 4, -5, 5, -6, 6] {
            let col = here + dx;
            let altitude = f64::from(self.surface(col)) - (self.y + 0.72);
            if (-0.1..=10.).contains(&altitude) {
                if let Some(wind) = self.cliff_wind(col) {
                    return Some(wind);
                }
            }
        }
        None
    }

    pub(crate) fn sail_velocity(&self, velocity: f64) -> f64 {
        let fall = velocity.min(0.043);
        if self
            .cliff_wind(self.x.floor() as i32)
            .is_some_and(|wind| wind.catches(self))
        {
            // Smoothly reverse a fall. Stop feeding lift just above the
            // ledge. A faster ordinary jump keeps its original impulse.
            fall.min((fall - 0.034).max(-0.145))
        } else {
            fall
        }
    }
}
