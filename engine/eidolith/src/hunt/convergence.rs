// SPDX-License-Identifier: Apache-2.0
//! One regional choice shared by the station, lamp, brewer and growing
//! frontier. No cached decisions or second save history at a contested site.
use super::{Blight, Boss, History, VesperWorld};
use crate::entropy::{EdgePolicy, EntropyGeometry, EntropyWorld, FieldConfig};

#[cfg(test)]
mod tests;

impl VesperWorld {
    fn vein(&self, x: i32) -> i32 {
        x + self.seed.rem_euclid(7) as i32 * 7
    }

    // Keep an orchard and a mineral vault as permanent strongholds on
    // existing, reachable atlas floors. They never compete for one arena.
    fn stronghold(&self, x: i32, y: i32) -> Option<Blight> {
        let atlas = self.world_plan()?.watershed.as_ref()?.atlas.as_deref()?;
        [Blight::GildedRot, Blight::Nullbloom]
            .into_iter()
            .zip(&atlas.places)
            .find_map(|(kind, &(cx, cy))| {
                (x.abs_diff(cx) <= 2 && self.absolute(y) == cy).then_some(kind)
            })
    }

    fn landing(&self, x: i32) -> bool {
        self.world_plan()
            .and_then(|p| p.watershed.as_ref()?.atlas.as_deref())
            .is_some_and(|a| x.abs_diff(a.spawn.0) <= 8)
    }

    pub(super) fn native_band(&self, x: i32, y: i32) -> bool {
        if self.stronghold(x, y).is_some() {
            return true;
        }
        self.vein(x).rem_euclid(49) < 7 && (!self.landing(x) || y > self.surface(x) + 8)
    }

    pub(super) fn local_blight(&self, x: i32, y: i32) -> Option<(Blight, bool)> {
        let world = self.wild.history.as_ref()?.blight();
        if world != Blight::Convergence {
            return Some((world, false));
        }
        if let Some(native) = self.stronghold(x, y) {
            return Some((native, false));
        }
        let phase = self.vein(x).rem_euclid(49);
        match phase {
            0..=2 => Some((Blight::Nullbloom, false)),
            4..=6 => Some((Blight::GildedRot, false)),
            // Underground crystal fractures belong to the Choir.
            3 if self.surface(x) != y => Some((Blight::Nullbloom, false)),
            3 => {
                let damp = self.weather_is_rain(x) || self.damp_front(x, y);
                let stone = self.tile(x, y) == crate::vesper_world::TILE_STONE;
                let west = self.is_placed_lumen(x - 1, y - 1);
                let east = self.is_placed_lumen(x + 1, y - 1);
                front(damp, stone, west, east).map(|kind| (kind, true))
            }
            _ => None,
        }
    }

    pub(super) fn damp_front(&self, x: i32, y: i32) -> bool {
        [-1, 1].into_iter().any(|d| {
            self.pool_depth(x + d, y)
                .is_some_and(|v| v >= crate::fluid::LIQUID_MAX / 4)
        })
    }

    // Bearings indicate bands only. Do not scan hidden blocks or claim
    // that the arrival floor is intact, dry or free of lamps.
    pub(super) fn publish_front(&self, x: i32, h: &History, p: &mut [i32; 28]) {
        // Price each offering just once, before comparing neighbouring bands.
        // An awakened Chime or earned relic still surveys with empty pockets.
        let survey = self.wild.tools & 1 != 0;
        let visible = |boss| !h.has(boss) && (survey || self.ready_offering(boss).is_some());
        let choir = visible(Boss::HollowChoir);
        let saint = visible(Boss::HoneySaint);
        if !choir && !saint {
            return;
        }
        let start = x - self.vein(x).rem_euclid(49);
        let Some(key) = self.continental_key() else {
            return;
        };
        let half = key.size.dimensions().0 / 2;
        let mut best = i32::MAX;
        for shift in [-49, 0, 49] {
            for (dx, available, kind) in
                [(1, choir, Blight::Nullbloom), (5, saint, Blight::GildedRot)]
            {
                let tx = start + shift + dx;
                if !available || !(-half..half).contains(&tx) || self.landing(tx) {
                    continue;
                }
                let distance = (tx - x).abs();
                if distance < best {
                    best = distance;
                    p[13] = tx - x;
                    p[15] = kind as i32;
                }
            }
        }
    }
}

/// One exposed column between the two fixed fronts. Influence enters
/// from each side, diffuses onto the actual substrate and neutralizes.
/// A placed lamp blocks that side's pressure and still suppresses combat.
fn front(damp: bool, stone: bool, west: bool, east: bool) -> Option<Blight> {
    let mut field = EntropyWorld::new(
        3,
        1,
        EntropyGeometry::SideViewVertical,
        EdgePolicy::ClosedReflective,
        1,
    )
    .ok()?;
    for i in 0..=1 {
        field.set_field_config(
            i,
            FieldConfig {
                diffusion_permille: 750,
                opposition_weights: if i == 0 {
                    [0, 750, 0, 0]
                } else {
                    [750, 0, 0, 0]
                },
                ..Default::default()
            },
        );
    }
    if !west {
        field.inject_field(0, 0, 0, 900).ok()?;
    }
    if !east {
        field.inject_field(2, 0, 1, 800).ok()?;
    }
    field
        .inject_field(1, 0, 0, if stone { 420 } else { 320 })
        .ok()?;
    field
        .inject_field(1, 0, 1, if damp { 600 } else { 260 })
        .ok()?;
    field.step_tick(None).ok()?;
    let [void, rot, _, _] = field.get_cell(1, 0)?.influence_fields;
    Some(if rot > void {
        Blight::GildedRot
    } else {
        Blight::Nullbloom
    })
}
