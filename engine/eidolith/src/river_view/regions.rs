// SPDX-License-Identifier: Apache-2.0
//! ATLAS residency for the owner-bound view. The generic AtlasStreamer
//! generates its own base terrain and deltas. Here only WorldForge can
//! classify cells, HYPERION already owns cold workers, and the save journal
//! remains the only source of edits. No file or worker per region.
use super::VesperWorld;
use crate::atlas::{
    AtlasRegionKey, AtlasRequestPriority, ATLAS_MAX_COORD, ATLAS_MIN_COORD, ATLAS_REGION_CELLS,
    ATLAS_REGION_SIDE,
};

// One fixed, lazy allocation. Spend more slots on horizontal backtracking.
// Even a misaligned 96-tile viewport plus six leading cells touches at most
// eight regions on either axis. No visible slot can be displaced by page 97.
const ACROSS: usize = 16;
const DOWN: usize = 8;
const LOOKAHEAD: usize = 6;
pub(super) const SIDE: usize = 96;
const _: () = assert!(SIDE + LOOKAHEAD + ATLAS_REGION_SIDE - 1 <= DOWN * ATLAS_REGION_SIDE);
const _: () = assert!(ACROSS * DOWN * std::mem::size_of::<Page>() <= 64 * 1024);

#[derive(Debug, Clone, PartialEq, Eq)]
pub(super) struct Page {
    key: AtlasRegionKey,
    valid: [u64; ATLAS_REGION_CELLS / 64],
    cells: [u8; ATLAS_REGION_CELLS],
}

impl Page {
    const EMPTY: Self = Self {
        key: AtlasRegionKey { rx: 0, ry: 0 },
        valid: [0; ATLAS_REGION_CELLS / 64],
        cells: [0; ATLAS_REGION_CELLS],
    };
}

#[derive(Clone, Copy)]
pub(super) struct Address {
    key: AtlasRegionKey,
    index: usize,
}

impl Address {
    #[inline]
    pub(super) fn of(x: i32, y: i32) -> Option<Self> {
        let (x, y) = (i64::from(x), i64::from(y));
        let domain = ATLAS_MIN_COORD..=ATLAS_MAX_COORD;
        if !domain.contains(&x) || !domain.contains(&y) {
            return None;
        }
        Some(Self {
            key: AtlasRegionKey::from_tile(x, y),
            index: AtlasRegionKey::local_index(x, y),
        })
    }

    #[inline]
    fn slot(self) -> usize {
        self.key.ry.rem_euclid(DOWN as i32) as usize * ACROSS
            + self.key.rx.rem_euclid(ACROSS as i32) as usize
    }
}

#[derive(Default)]
pub(super) struct Fringe {
    pub(super) slots: Vec<Page>,
    pub(super) origin: Option<(i32, i32)>,
    direction: (i32, i32),
    cursor: usize,
    pub(super) hits: u64,
    pub(super) prepared: u64,
}

impl Fringe {
    #[inline]
    pub(super) fn get(&self, a: Address) -> Option<u8> {
        let page = self.slots.get(a.slot())?;
        if page.key == a.key && page.valid[a.index / 64] & (1 << (a.index % 64)) != 0 {
            Some(page.cells[a.index])
        } else {
            None
        }
    }

    #[inline]
    pub(super) fn put(&mut self, a: Address, packed: u8) {
        if self.slots.is_empty() {
            self.slots = vec![Page::EMPTY; ACROSS * DOWN];
        }
        let page = &mut self.slots[a.slot()];
        if page.key != a.key {
            *page = Page {
                key: a.key,
                ..Page::EMPTY
            };
        }
        page.cells[a.index] = packed;
        page.valid[a.index / 64] |= 1 << (a.index % 64);
    }

    #[inline]
    pub(super) fn sample(
        &mut self,
        world: &VesperWorld,
        x: i32,
        y: i32,
        priority: AtlasRequestPriority,
    ) -> u8 {
        let visible = priority == AtlasRequestPriority::CriticalVisible;
        let address = Address::of(x, y);
        if let Some(a) = address {
            if let Some(value) = self.get(a) {
                self.hits += u64::from(visible);
                return value;
            }
        } else if !visible {
            // Outside ATLAS bounds, only a real viewport may request terrain.
            return 0;
        }
        let mut material = 0;
        let tile = world.natural_classified(x, y, &mut material);
        debug_assert!(tile < 8 && material < 32);
        let value = tile | (material << 3);
        if let Some(a) = address {
            self.put(a, value);
            self.prepared += u64::from(!visible);
        }
        value
    }

    pub(super) fn moved(&mut self, left: i32, top: i32, w: usize, h: usize) {
        if let Some((x, y)) = self.origin {
            if (x, y) == (left, top) {
                return;
            }
            // A disjoint jump has no reliable heading. Wait for the first
            // overlapping pan before spending a pulse on the new frontier.
            self.direction = if left.abs_diff(x) as usize >= w || top.abs_diff(y) as usize >= h {
                (0, 0)
            } else {
                ((left - x).signum(), (top - y).signum())
            };
        }
        // No external queue: changing the origin cancels every unvisited
        // request immediately. Already classified natural cells remain valid.
        self.cursor = 0;
        self.origin = Some((left, top));
    }

    // At most one ATLAS row of probes per spare WorldLane pulse, including
    // duplicate requests. Never scan a warm region looking for extra work.
    pub(super) fn prepare(&mut self, world: &VesperWorld, w: usize, h: usize) -> bool {
        let Some((left, top)) = self.origin else {
            return false;
        };
        let (dx, dy) = self.direction;
        if (dx, dy) == (0, 0) || w > SIDE || h > SIDE {
            return false;
        }
        let edge = if dx == 0 {
            w
        } else if dy == 0 {
            h
        } else {
            w + h - 1
        };
        let end = edge * LOOKAHEAD;
        let stop = (self.cursor + ATLAS_REGION_SIDE).min(end);
        while self.cursor < stop {
            let step = (self.cursor / edge + 1) as i32;
            let i = self.cursor % edge;
            self.cursor += 1;
            let x = if dx < 0 { -step } else { w as i32 - 1 + step };
            let y = if dy < 0 { -step } else { h as i32 - 1 + step };
            let (ox, oy) = if dx == 0 {
                (i as i32, y)
            } else if dy == 0 {
                (x, i as i32)
            } else {
                // On a diagonal the translated window gains its corner and
                // two shorter arms. Warm both axes even on a single pulse.
                let paired = (w.min(h) - 1) * 2;
                let distance = if i <= paired {
                    (i + 1) / 2
                } else {
                    i - paired / 2
                };
                let vertical = if i <= paired { i % 2 != 0 } else { h > w };
                if vertical {
                    (x, y - dy * distance as i32)
                } else {
                    (x - dx * distance as i32, y)
                }
            };
            if let (Some(x), Some(y)) = (left.checked_add(ox), top.checked_add(oy)) {
                self.sample(world, x, y, AtlasRequestPriority::MotionPrefetch);
            }
        }
        self.cursor < end
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{
        genesis::Size,
        vesper_world::TILE_AIR,
        worldforge::{watershed::UNIFIED, WorldKey},
    };

    fn world() -> VesperWorld {
        let key = WorldKey {
            id: [0xa7; 16],
            seed: -716092311,
            size: Size::Medium,
        };
        VesperWorld::begin_continental_versioned(key, UNIFIED, 19).unwrap()
    }

    #[test]
    fn signed_regions_keep_air_and_evict_all_aliased_cells_together() {
        let mut f = Fringe::default();
        let a = Address::of(-1, -17).unwrap();
        assert_eq!(a.key, AtlasRegionKey { rx: -1, ry: -2 });
        assert_eq!(a.index, ATLAS_REGION_CELLS - 1);
        let b = Address::of(-16, -32).unwrap();
        let c = Address::of(255, 111).unwrap();
        assert_eq!(a.slot(), c.slot());
        assert_ne!(a.key, c.key);
        f.put(a, 0);
        f.put(b, 255);
        assert_eq!(f.get(a), Some(0));
        assert_eq!(f.get(b), Some(255));
        assert_eq!(f.get(c), None);
        f.put(c, 33);
        assert_eq!(f.get(b), None);
        assert_eq!(f.get(a), None);
        assert_eq!(f.get(c), Some(33));
        f.put(b, 7);
        assert_eq!(f.get(a), None);
        assert_eq!(f.get(c), None);
        assert_eq!(std::mem::size_of_val(f.slots.as_slice()), 37 * 1024);
        for edge in [ATLAS_MIN_COORD, ATLAS_MAX_COORD] {
            assert!(Address::of(edge as i32, edge as i32).is_some());
        }
        assert!(Address::of(i32::MAX, 0).is_none());
        assert!(Address::of(0, i32::MIN).is_none());
    }

    #[test]
    fn all_headings_warm_exactly_the_translated_edges_once() {
        let world = world();
        for (w, h) in [(17, 13), (11, 18), (96, 96), (2, 2)] {
            for dx in -1..=1 {
                for dy in -1..=1 {
                    if (dx, dy) == (0, 0) {
                        continue;
                    }
                    let mut f = Fringe::default();
                    let (l, t) = (-17, -1);
                    f.moved(l - dx, t - dy, w, h);
                    f.moved(l, t, w, h);
                    let mut pulses = 0;
                    loop {
                        let start = f.cursor;
                        let pending = f.prepare(&world, w, h);
                        pulses += 1;
                        assert!((1..=16).contains(&(f.cursor - start)));
                        assert!(pulses <= 72);
                        if !pending {
                            break;
                        }
                    }
                    let mut count = 0;
                    for step in 1..=LOOKAHEAD as i32 {
                        for row in 0..h as i32 {
                            for col in 0..w as i32 {
                                if (0..w as i32).contains(&(col + dx))
                                    && (0..h as i32).contains(&(row + dy))
                                {
                                    continue;
                                }
                                let x = l + step * dx + col;
                                let y = t + step * dy + row;
                                let mut m = 0;
                                let b = world.natural_classified(x, y, &mut m) | (m << 3);
                                assert_eq!(f.get(Address::of(x, y).unwrap()), Some(b));
                                count += 1;
                            }
                        }
                    }
                    assert_eq!(f.prepared, count);
                    assert_eq!(f.cursor as u64, count);
                    f.moved(l, t, w, h);
                    assert!(!f.prepare(&world, w, h));
                    // A repeat request for the same frontier does not reclassify a cell.
                    f.moved(l - dx, t - dy, w, h);
                    f.moved(l, t, w, h);
                    while f.prepare(&world, w, h) {}
                    assert_eq!((f.prepared, f.hits), (count, 0));
                }
            }
        }
    }

    #[test]
    fn pulse_cancels_on_reversal_teleport_contention_and_session_change() {
        let mut world = world();
        let view = |w: &VesperWorld, x, y| {
            assert_eq!(w.sample_field(x, y, 30, 28, &mut [0; 840]), 840);
        };
        view(&world, -31, -29);
        view(&world, -30, -28);
        assert_eq!(&world.roots_frame(97)[..3], &[0, 16, 1]);
        {
            let guard = world.river_view.0.lock().unwrap();
            let f = &guard.as_ref().unwrap().fringe;
            for (x, y) in [(0, 0), (-1, 0), (0, -1)] {
                assert!(f.get(Address::of(x, y).unwrap()).is_some());
            }
            assert_eq!(world.prepare_fringe(), [0; 28]);
        }
        view(&world, -31, -29);
        let reversal = world.roots_frame(97);
        assert_eq!(reversal[1], 32);
        {
            let guard = world.river_view.0.lock().unwrap();
            let f = &guard.as_ref().unwrap().fringe;
            assert!(f.get(Address::of(-32, -30).unwrap()).is_some());
            assert!(f.get(Address::of(0, -9).unwrap()).is_none());
        }
        view(&world, 404, 80);
        let jump = world.roots_frame(97);
        assert_eq!(&jump[1..3], &[32, 0]);
        view(&world, 404, 81);
        assert_eq!(&world.roots_frame(97)[1..3], &[48, 1]);
        world.world_session_id += 1;
        assert_eq!(world.roots_frame(97), [0; 28]);
        view(&world, 404, 81);
        assert_eq!(&world.roots_frame(97)[..3], &[0, 0, 0]);
    }

    #[test]
    fn excavation_on_warm_frontier_survives_eviction_reversal_and_reopen() {
        let mut w = world();
        let x = -17;
        let y = w.surface(x);
        let tiles = |world: &VesperWorld, left, top| {
            let mut buf = [0; 2 * 40 * 32];
            assert_eq!(
                world.sample_basin_field(left, top, 40, 32, &mut buf),
                40 * 32
            );
            buf
        };
        let top = y - 8;
        tiles(&w, x - 41, top);
        tiles(&w, x - 40, top);
        assert_eq!(&w.roots_frame(97)[..3], &[0, 16, 1]);
        assert_ne!(w.tile(x, y), TILE_AIR);
        assert!(w.change_tile(x, y, TILE_AIR));
        let saved = w.encode_save();
        let mut reopened = VesperWorld::decode_save(&saved, 20).unwrap();
        assert_eq!(reopened.tile(x, y), TILE_AIR);
        assert_eq!(reopened.roots_frame(97), [0; 28]);
        for (left, t) in [
            (x - 39, top),
            (x - 38, top + 1),
            (x - 39, top),
            (x - 39 + 256, top + 128),
            (x - 39, top),
        ] {
            let frame = tiles(&w, left, t);
            assert_eq!(frame, tiles(&reopened, left, t));
            assert_eq!(frame, tiles(&w.clone(), left, t));
            if left == x - 39 {
                assert_eq!(frame[8 * 40 + 39] & 7, TILE_AIR);
            }
            w.roots_frame(97);
        }
        assert_eq!(saved, w.encode_save());
        let natural = reopened.natural(x, y);
        assert!(reopened.change_tile(x, y, natural));
        assert_eq!(
            tiles(&reopened, x - 39, top),
            tiles(&reopened.clone(), x - 39, top)
        );
        assert_eq!(tiles(&reopened, x - 39, top)[8 * 40 + 39] & 7, natural);
    }

    #[test]
    fn long_fold_return_needs_no_new_classification_even_without_spare_pulses() {
        let w = world();
        let mut view = [0; 78 * 62];
        let top = w.surface(0) - 20;
        let counters = || {
            let guard = w.river_view.0.lock().unwrap();
            let f = &guard.as_ref().unwrap().fringe;
            (f.hits, f.prepared)
        };
        for left in -119..=41 {
            w.sample_field(left, top, 78, 62, &mut view);
        }
        assert_eq!(counters(), (0, 0));
        for left in (-119..41).rev() {
            w.sample_field(left, top, 78, 62, &mut view);
        }
        assert_eq!(counters(), (160 * 62, 0));
        let mut cold = [0; 78 * 62];
        w.clone().sample_field(-119, top, 78, 62, &mut cold);
        assert_eq!(view, cold);
    }
}
