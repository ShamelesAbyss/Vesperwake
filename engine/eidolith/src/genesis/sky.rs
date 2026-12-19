//! Upper continent geometry and bounded atmospheric queries.
use super::{ecology::Weather, *};
#[derive(Debug, Copy, Clone, PartialEq, Eq)]
pub struct Cascade {
    pub x: i32,
    pub spring: i32,
    pub end_exclusive: i32,
}
impl World {
    // One continent per 512 columns. The taper closes at both ends.
    pub(super) fn shelf(self, x: i32) -> (i32, i32, i32) {
        let h = self.size.dimensions().1;
        let key = self.roll(x.div_euclid(512), 0, 99);
        let radius = 160 + (key % 64) as i32;
        let edge = radius - (x.rem_euclid(512) - 256).abs();
        let top = h * 9 / 64 + self.field(x, 0, 41, 1, 100) / 48;
        let depth = (1 + edge.max(0) / 7 + self.field(x, 0, 21, 1, 101) / 56).min(h / 32);
        (edge, top, top + depth)
    }
    /// A moving weather front sampled by simulation time, independent of FPS.
    pub fn weather(self, x: i32, tick: u64) -> Option<Weather> {
        if !self.contains(x, 0) {
            return None;
        }
        let travel = ((tick / 12) % 65536) as i32;
        let intensity = self.field(x - travel, (tick / 720) as i32, 96, 1, 102);
        let storm_line = if x >= self.size.dimensions().0 * 3 / 8 {
            145
        } else {
            208
        };
        Some(if intensity > storm_line {
            Weather::Storm
        } else if intensity > 120 {
            Weather::Rain
        } else {
            Weather::Clear
        })
    }
    /// A rain-fed curtain just beyond the lip. Resolve through the authoritative
    /// edited column, stopping at the first obstacle. Missing data defers emission.
    /// This is flowing scenery and does not imply a swimmable pool.
    pub fn cascade(
        self,
        x: i32,
        weather: Weather,
        mut get: impl FnMut(i32, i32) -> Option<Matter>,
    ) -> Option<Cascade> {
        if weather == Weather::Clear || !self.contains(x, 0) {
            return None;
        }
        let (edge, _, _) = self.shelf(x);
        if edge != -1 {
            return None;
        }
        let inward = if x.rem_euclid(512) < 256 {
            x + 1
        } else {
            x - 1
        };
        let (_, spring, _) = self.shelf(inward);
        if !matches!(get(inward, spring)?, Matter::Aetherstone | Matter::Soil) {
            return None;
        }
        let mut end = spring;
        let reach = if weather == Weather::Rain { 24 } else { 48 };
        while end < spring + reach && get(x, end)? == Matter::Air {
            end += 1;
        }
        (end > spring).then_some(Cascade {
            x,
            spring,
            end_exclusive: end,
        })
    }
}
