// SPDX-License-Identifier: Apache-2.0
//! The counterweights sit in empty sockets at the shoulders of the second
//! chamber. Two actual placed lamps in the third chamber drive the line.
//! A blocked column is still blocked. Jumps never cut terrain or warp a pose.
use super::{VesperWorld, TILE_STONE};

impl VesperWorld {
    pub(super) fn winding_weights(&self, x: i32, floor: i32) -> bool {
        [-2, 2]
            .into_iter()
            .all(|dx| self.edits.get(&(x + dx, floor - 3)) == Some(&TILE_STONE))
    }

    pub(super) fn on_winding_line(&self) -> bool {
        if self.roots.discoveries & 2 == 0
            || self.wild.action.riding
            || self.wild.action.anchor.is_some()
            || self.wild.action.dodge.evading()
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || self.lift_ticks != 0
            || self.road.down()
            || self.roots.hearth.hp <= 0
        {
            return false;
        }
        let Some((atlas, offset)) = self.atlas() else {
            return false;
        };
        let (x, chamber) = atlas.places[1];
        let foot = self.y + 0.72;
        self.x.floor() as i32 == x
            && foot <= f64::from(chamber - offset) + 0.08
            && foot > f64::from(self.surface(x))
            && self.twin_lamps(x, chamber - offset)
            && self.winding_weights(x, atlas.winding_floor() - offset)
    }

    // The same jump edge that starts the motor also brakes it. Revalidate
    // on every driven step, including terrain edits from an open build desk.
    pub(crate) fn winding_step(&mut self, edge: bool, down: bool) -> bool {
        if self.winding && (edge || down) {
            self.winding = false;
            self.vy = 0.;
        } else {
            self.winding = (edge || self.winding) && !down && self.on_winding_line();
        }
        self.winding
    }
}

#[cfg(test)]
mod tests;
