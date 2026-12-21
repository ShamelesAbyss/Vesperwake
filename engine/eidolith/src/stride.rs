//! One natural riser in the Watershed profile. Same grid, body and tick as
//! ordinary movement. No step through a wall, roof, submerged ledge or gate.
use crate::{genesis::Matter, vesper_world::VesperWorld};

impl VesperWorld {
    pub(crate) fn dry_footing(&self, x: i32, floor: i32) -> bool {
        self.surface(x) == floor
            && matches!(self.tile(x, floor), 1..=3)
            && !self.edits.contains_key(&(x, floor))
            && (1..=2).all(|i| {
                self.tile(x, floor - i) == 0
                    && self
                        .continental_cell(x, floor - i)
                        .is_some_and(|c| c.matter == Matter::Air)
            })
    }

    pub(crate) fn stride_up(&self, next: f64) -> Option<f64> {
        if self.terrain_version() != 3
            || self.lift_ticks > 0
            || !self.is_grounded()
            || self.sky_duel()
        {
            return None;
        }
        let from = self.x.floor() as i32;
        let to = from + if next > self.x { 1 } else { -1 };
        let floor = (self.y + 0.72).round() as i32;
        if !self.dry_footing(from, floor)
            || !self.dry_footing(to, floor - 1)
            || self
                .world_plan()?
                .reservations
                .iter()
                .any(|r| (r.left..=r.right).contains(&to))
        {
            return None;
        }
        let rise = (floor - 1) as f64 - 0.72;
        // Axis-separated sweep. Each segment spans less than a full square.
        // The front of the body must actually bear weight on the upper tile.
        if !(0.95..=1.01).contains(&(self.y - rise))
            || self.blocked(self.x, rise)
            || self.blocked(next, rise)
            || !self.blocked(next, rise + 0.04)
            || self.blocked(to as f64 + 0.5, rise)
        {
            return None;
        }
        Some(rise)
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    use crate::{genesis::Size, worldforge::WorldKey};
    #[test]
    fn both_directions_and_blocked_clearance() {
        let mut w = VesperWorld::begin_continental_versioned(
            WorldKey {
                seed: -254,
                id: [4; 16],
                size: Size::Tiny,
            },
            3,
            1,
        )
        .unwrap();
        for s in [-1, 1] {
            let (x, floor) = (-490..490)
                .find_map(|x| {
                    let y = w.surface(x);
                    w.x = x as f64 + 0.5 + 0.21 * s as f64;
                    w.y = y as f64 - 0.72;
                    (!w.blocked(w.x, w.y) && w.stride_up(w.x + s as f64 * 0.11).is_some())
                        .then_some((x, y))
                })
                .unwrap();
            let origin = w.clone();
            w.step_tick(s as f64, false);
            assert!(w.is_grounded() && !w.blocked(w.x, w.y));
            assert!((w.y - origin.y + 1.).abs() < 0.01);
            assert!((w.x - origin.x - 0.11 * s as f64).abs() < 0.00001);
            // Ceiling at takeoff, full wall, missing shelf and missing floor.
            for (col, row, tile) in [
                (x, floor - 3, 3),
                (x + s, floor - 2, 3),
                (x + s, floor - 1, 0),
                (x, floor, 0),
            ] {
                let mut bad = origin.clone();
                bad.edits.insert((col, row), tile);
                assert!(bad.stride_up(origin.x + s as f64 * 0.11).is_none());
            }
            w = origin;
        }
    }
}
