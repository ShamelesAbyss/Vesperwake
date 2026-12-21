//! Signed ground ownership. A harvest is one exposed block, never a virtual bag.
//! Journal removal and treatment cost stay in the normal tile transaction.
use crate::{
    genesis::{ecology::COMMUNITIES, Habitat},
    vesper_world::*,
};
impl VesperWorld {
    pub(crate) fn sample_ledge(&self, x: i32, foot: i32) -> Option<(i32, i32, i32)> {
        // Prefer the original west target if both sides are legal. The
        // returned world coordinates are also the prompt and sprite anchor.
        for side in [-1, 1] {
            let u = x + 2 * side;
            for j in -1..=1 {
                let y = foot + j;
                if !self.reachable(u, y) || self.tile(x + side, foot - 1) != 0 {
                    continue;
                }
                if let Some(herb) = self.sprig_at(u, y) {
                    return Some((herb, u, y));
                }
            }
        }
        None
    }
    // Foragers and treatments agree about the *same* exposed block. A
    // sighting is not permission to harvest from beyond the normal reach.
    pub(crate) fn sprig_at(&self, x: i32, y: i32) -> Option<i32> {
        if !matches!(self.tile(x, y), 1..=3)
            || self.tile(x, y) != self.natural(x, y)
            || self.natural(x, y - 1) != 0
            || self.tile(x, y - 1) != 0
            || self.tile(x, y - 2) != 0
        {
            return None;
        }
        let c = self.continental_cell(x, y)?;
        let row = COMMUNITIES.iter().position(|r| r.habitat == c.habitat)?;
        if self.terrain_version()==3 && c.habitat==Habitat::Lanternfen { return self.wick_site(x,y).then_some(100+row as i32); }
        let scale = COMMUNITIES[row].growth_period as i64;
        let jitter = (i64::from(x.div_euclid(9)) * 617
            + i64::from(y.div_euclid(8)) * 149
            + self.seed.rem_euclid(179) * scale)
            .rem_euclid(7);
        (i64::from(x.rem_euclid(9)) == jitter).then_some(100 + row as i32)
    }
    pub(crate) fn height_climate(&self, x: i32, y: i32) -> Option<Habitat> {
        let k = self.continental_key()?;
        let real = self.absolute(y);
        if self.terrain_version()!=3 && real < k.size.dimensions().1 / 4 && self.tile(x, y) == 0 && y < self.surface(x) - 8 {
            return Some(crate::wild::identity(k).world.cell(x, real)?.habitat);
        }
        Some(self.continental_cell(x, y)?.habitat)
    }
}
