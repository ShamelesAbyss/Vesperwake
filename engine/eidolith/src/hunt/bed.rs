// SPDX-License-Identifier: Apache-2.0
//! One living seam under observation. The native frontier owns germination,
//! propagation and harvest. Lamps, excavations, stock and earned health persist.
//! A reopen or leaving the bed for another expedition starts fresh growth.
use super::*;
use crate::{
    cataclysm::frontier::{Field, Ground, Ward},
    chunk::Chunk,
    genesis::Matter,
    worldforge::watershed::COSMO_RIVER,
};

const BLOOM: i32 = 0x4352_4231;
const WIDTH: i32 = 7;

#[derive(Clone, Debug)]
pub(crate) struct Bed {
    field: Field,
    kind: Blight,
    left: i32,
    y: i32,
    epoch: i64,
    page: [i32; 28],
}

// A cutting is only honoured by the edit that removes its substrate.
// Remember the mouse's offer before that edit invalidates the flower page.
pub(crate) struct Cutting {
    ground: Ground,
    contested: bool,
    bundle: bool,
}

impl Bed {
    // One nest per seam. Choose in world order before testing the cutting,
    // even if another ripe pair is closer to the player or on screen.
    fn button_mouse(&self) -> Option<i32> {
        if self.kind != Blight::GildedRot {
            return None;
        }
        let cells = &self.page[4..4 + 3 * self.page[3] as usize];
        for (i, cell) in cells.chunks_exact(3).enumerate() {
            if cell[2] != 15 {
                continue;
            }
            let k = i * 3;
            let west = k >= 3 && cells[k - 3] == cell[0] - 1 && cells[k - 1] >= 8;
            let east = k + 3 < cells.len() && cells[k + 3] == cell[0] + 1 && cells[k + 5] >= 8;
            if west || east {
                return Some(cell[0]);
            }
        }
        None
    }
}

impl VesperWorld {
    fn bed_ground(&self, x: i32, y: i32, wet: bool) -> Option<Ground> {
        if !self.editable(x, y)
            || self.tile(x, y - 1) != TILE_AIR
            || self.flowing(x, y - 1)
            || !self.seam(x, y)
        {
            return None;
        }
        let absolute = self.absolute(y);
        if self.world_plan()?.reservations.iter().any(|s| s.contains(x, absolute)) {
            return None;
        }
        let material = match self.tile(x, y) {
            TILE_STONE => Matter::Stone,
            TILE_MOSS | TILE_EARTH => Matter::Soil,
            _ => return None,
        };
        Some(Ground {
            material,
            protected: false,
            damp: wet
                || if self.wild.history.as_ref().is_some_and(History::is_native) {
                    self.damp_front(x, y)
                } else {
                    self.pool_depth(x, y - 1).is_some()
                },
            ward: Ward::None,
        })
    }

    pub(crate) fn advance_seam(&mut self) {
        if self.clock_ticks % HZ != 0
            || self.terrain_version() < COSMO_RIVER
            || self.wild.hunt.is_some()
            || self.roots.hearth.hp == 0
        {
            return;
        }
        let Some(history) = self.wild.history.as_ref() else {
            return;
        };
        if self.wild.tools & 1 == 0 && !history.is_native() {
            return;
        }
        let (x, y) = self.foot();
        let mut bed = self.wild.bed.take().filter(|b| {
            x.abs_diff(b.left + 3) <= 10
                && y.abs_diff(b.y) <= 5
                && (!self.seam(x, y)
                    || self.local_blight(x, y).is_some_and(|(kind, _)| kind == b.kind))
        });
        if bed.is_none() {
            if !self.is_grounded() || !self.seam(x, y) {
                return;
            }
            let key = Chunk::from_world(x, self.absolute(y));
            let Some((kind, _)) = self.local_blight(x, y) else {
                return;
            };
            let Some(field) = Field::in_territory(history, key, kind) else {
                return;
            };
            bed = Some(Box::new(Bed {
                field,
                kind,
                left: x - 3,
                y,
                epoch: self.terrain_epoch,
                page: [0; 28],
            }));
        }
        let Some(mut b) = bed else { return };
        let row = self.absolute(b.y);
        let rain = self.weather_is_rain(b.left + 3);
        // Cache at most seven terrain queries. Never scan a chunk's terrain
        // from the frontier loop, never advance dormant or unrelated tiles.
        let faces: [_; WIDTH as usize] = std::array::from_fn(|i| {
            let cx = b.left + i as i32;
            let cap = self.bed_ground(cx, b.y, rain)?;
            (self.local_blight(cx, b.y)?.0 == b.kind).then_some(cap)
        });
        let face = |cx: i32, cy: i32| {
            if cy == row {
                faces.get((cx - b.left) as usize).copied().flatten()
            } else {
                None
            }
        };
        if !(b.left..b.left + WIDTH)
            .any(|cx| b.field.level(cx, row).is_some_and(|v| v > 0) && face(cx, row).is_some())
        {
            // A single natural cap starts the colony. Adjacent suitable caps
            // must be reached by real spread, never batch planted.
            if !(0..WIDTH)
                .map(|i| b.left + ((i + 3) % WIDTH))
                .any(|cx| face(cx, row).is_some_and(|g| b.field.plant(cx, row, g)))
            {
                return;
            }
        }
        let east = (self.seed ^ self.clock_ticks.div_euclid(HZ * 30)) & 1 == 0;
        let Some(next) = b.field.advance(
            history,
            east,
            |cx, cy| {
                face(cx, cy).or(Some(Ground {
                    protected: true,
                    material: Matter::Stone,
                    damp: false,
                    ward: Ward::None,
                }))
            },
            |_, _| None,
        ) else {
            return;
        };
        b.field = next;
        b.epoch = self.terrain_epoch;
        b.page = [0; 28];
        b.page[..3].copy_from_slice(&[
            BLOOM,
            b.kind as i32,
            i32::from(history.age() == Age::Ascension),
        ]);
        for cx in b.left..b.left + WIDTH {
            let Some(g) = face(cx, row) else { continue };
            let Some(m) = b.field.manifestation(history, cx, row, g, false) else {
                continue;
            };
            let i = 4 + b.page[3] as usize * 3;
            b.page[i..i + 3].copy_from_slice(&[cx, b.y, m.strength.into()]);
            b.page[3] += 1;
        }
        if b.page[3] > 0 {
            self.wild.bed = Some(b);
        }
    }

    fn visible_bed(&self) -> Option<&Bed> {
        self.wild.bed.as_deref().filter(|b| {
            b.epoch == self.terrain_epoch && self.wild.hunt.is_none() && self.roots.hearth.hp > 0
        })
    }

    pub(crate) fn blight_page(&self) -> [i32; 28] {
        self.visible_bed().map_or([0; 28], |b| b.page)
    }

    // Pollenveil only covers the glinting tile itself. Recheck its live
    // territory and substrate in case the front moved between bed ticks.
    pub(crate) fn pollenveil(&self) -> bool {
        let Some(b) = self.visible_bed() else {
            return false;
        };
        let (x, y) = self.foot();
        b.kind == Blight::GildedRot
            && b.y == y
            && b.page[4..].chunks_exact(3).take(b.page[3] as usize).any(|c| c[0] == x && c[2] >= 8)
            && self.ripe_cap(x, y).is_some()
    }

    // Shuttle perches on the first fully open stone orchid in CRB1 order
    // (west to east). Never move the perch to match the camera or hero.
    // Only a real, unguarded patrol hit can spend the nectar. Put the same
    // plant back at seedling strength without mining or awarding a relic.
    pub(crate) fn shuttle_catch(&mut self) -> bool {
        let Some(b) = self.visible_bed() else {
            return false;
        };
        if b.kind != Blight::Nullbloom
            || self.wild.action.ward != 0
            || self.wild.action.riding
            || self.wild.action.anchor.is_some()
            || !self.is_grounded()
        {
            return false;
        }
        let Some(i) = b.page[4..].chunks_exact(3).take(b.page[3] as usize).position(|c| c[2] == 15)
        else {
            return false;
        };
        let (x, y) = self.foot();
        let at = 4 + 3 * i;
        let row = self.absolute(y);
        if (b.page[at], b.page[at + 1]) != (x, y) || b.field.level(x, row) != Some(15) {
            return false;
        }
        let Some(Cutting { ground: g, .. }) = self.ripe_cap(x, y) else {
            return false;
        };
        let Some(b) = self.wild.bed.as_mut() else {
            return false;
        };
        if b.field.harvest(x, row, g) != Some(Blight::Nullbloom) {
            return false;
        }
        // The same accepted stone cell just became vacant.
        if b.field.plant(x, row, g) {
            b.page[at + 2] = 1;
        } else {
            self.wild.bed = None;
        }
        true
    }

    // Capture contested status before the normal mining commit changes the
    // substrate. No payout unless the tool actually removes that tile.
    pub(crate) fn ripe_cap(&self, x: i32, y: i32) -> Option<Cutting> {
        let b = self.wild.bed.as_ref()?;
        if b.y != y
            || !self.reachable(x, y)
            || self.wild.hunt.is_some()
            || b.field.level(x, self.absolute(y))? < 8
        {
            return None;
        }
        let (kind, contested) = self.local_blight(x, y)?;
        if kind != b.kind {
            return None;
        }
        let ground = self.bed_ground(x, y, false)?;
        // The normal tile has first claim on the last pack slot. Never
        // obstruct an ordinary harvest for lack of room for a gift.
        let bundle = kind == Blight::GildedRot
            && self.inventory[TILE_MOSS as usize] + i32::from(self.tile(x, y) == TILE_MOSS)
                < MAX_EDITS as i32
            && self.visible_bed().and_then(Bed::button_mouse).is_some_and(|nest| {
                nest.abs_diff(x) == 1
                    && b.field.level(nest, self.absolute(y)) == Some(15)
                    && self.local_blight(nest, y).is_some_and(|(k, _)| k == kind)
                    && self.bed_ground(nest, y, false).is_some()
            });
        Some(Cutting { ground, contested, bundle })
    }
    pub(crate) fn reap_cap(&mut self, x: i32, y: i32, cutting: Cutting) {
        let row = self.absolute(y);
        let Some(b) = self.wild.bed.as_mut() else {
            return;
        };
        let late = b.page[2] != 0;
        let Some(kind) = b.field.harvest(x, row, cutting.ground) else {
            return;
        };
        match kind {
            Blight::Nullbloom => {
                self.wild.action.ward = self.wild.action.ward.max(if late { 480 } else { 240 })
            }
            Blight::GildedRot if self.roots.hearth.hp > 0 => {
                if cutting.bundle {
                    self.inventory[TILE_MOSS as usize] += 1;
                }
                self.roots.hearth.hp = (self.roots.hearth.hp + if late { 16 } else { 8 }).min(100)
            }
            _ => return,
        }
        self.harvest_relic_stock(kind, cutting.contested);
    }
}
