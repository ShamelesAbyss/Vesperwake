// SPDX-License-Identifier: Apache-2.0
//! FOR1 reports live catchment levels around the hero. The movement sample
//! owns the wading decision. Generated water alone never implies drag.
use super::VesperWorld;

const FORD: i32 = 0x464f_5231;

#[cfg(test)]
mod stormglass;
#[cfg(test)]
mod squall;

impl VesperWorld {
    pub(super) fn ford_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if self.roots.drift.pools.empty() {
            return p;
        }
        // A storm flash can be seen from a dry bank. It never grants a
        // wading pose or changes the original thirteen water samples.
        self.stormglass_frame(&mut p);
        let (x, y) = self.wading_cell();
        let level = |col, row| i32::from(self.pool_depth(col, row).unwrap_or(0));
        let toe = level(x, y);
        let body = level(x, self.y.floor() as i32);
        let head = level(x, (self.y - 0.65).floor() as i32);
        if toe == 0 && body == 0 && head == 0 {
            return p;
        }
        // Values are actual liquid units (0..1000), including ripples below
        // the movement threshold. Only sample the wake when the hero is wet.
        p[..13].copy_from_slice(&[
            FORD,
            x,
            y,
            toe,
            body,
            head,
            i32::from(self.wading_at_feet()),
            level(x - 1, y),
            level(x + 1, y),
            level(x - 1, y - 1),
            level(x, y - 1),
            level(x + 1, y - 1),
            i32::from(self.is_grounded()),
        ]);
        p
    }
}
