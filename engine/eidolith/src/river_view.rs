// SPDX-License-Identifier: Apache-2.0
//! One owner-bound WorldForge VII window. Cache only natural tiles. The live
//! journal overlays even a stationary window, including restored natural cells.
use crate::{
    vesper_world::VesperWorld,
    worldforge::{
        overdrive::{RevisionedViewCache, ViewCacheKey},
        WorldKey,
    },
};
use std::sync::Mutex;

mod hyperion;
#[cfg(test)]
mod pan_routes;

#[derive(Default)]
pub(crate) struct RiverView(Mutex<Option<Window>>);

struct Window {
    identity: (WorldKey, u16, u64, bool),
    cache: RevisionedViewCache,
    counts: [u64; 8],
    fringe: Fringe,
    strips: hyperion::Strips,
    pooled_full: u64,
    pooled_pans: u64,
    primed: bool,
}

impl Window {
    fn strip_counts(&self) -> [i32; 5] {
        if self.identity.1 < crate::worldforge::watershed::COSMO_RIVER {
            return [0; 5];
        }
        [
            self.counts[1] - self.pooled_full,
            self.pooled_full,
            u64::from(self.primed),
            self.counts[4] - self.pooled_pans,
            self.pooled_pans,
        ].map(|n| n.min(i32::MAX as u64) as i32)
    }
}

// Cache *only* classified natural cells. The live journal, fluids and light are
// still composed on every real sample. Allocation is lazy and bounded at 64 KiB.
// Low seven bits of each coordinate select a slot, the remaining signed bits
// identify it exactly. Outside this domain just sample directly.
#[derive(Default)]
struct Fringe {
    slots: Vec<u32>,
    origin: Option<(i32, i32)>,
    direction: (i32, i32),
    cursor: usize,
    hits: u64,
    prepared: u64,
}

impl Fringe {
    fn address(x: i32, y: i32) -> Option<(usize, u32)> {
        let bx = i16::try_from(x >> 7).ok()?;
        let by = i8::try_from(y >> 7).ok()?;
        if by == i8::MIN {
            return None;
        }
        let slot = (x & 127) | ((y & 127) << 7);
        let tag = (u32::from(bx as u16) << 16) | (u32::from((by as u8) ^ 128) << 8);
        Some((slot as usize, tag))
    }

    fn sample(&mut self, world: &VesperWorld, x: i32, y: i32, ahead: bool) -> u8 {
        let address = Self::address(x, y);
        if let Some((i, tag)) = address {
            if self.slots.is_empty() {
                self.slots.resize(128 * 128, 0);
            }
            let cell = self.slots[i];
            if cell & !255 == tag {
                self.hits += u64::from(!ahead);
                return cell as u8;
            }
        }
        let mut material = 0;
        let tile = world.natural_classified(x, y, &mut material);
        debug_assert!(tile < 8 && material < 32);
        let value = tile | (material << 3);
        if let Some((i, tag)) = address {
            self.slots[i] = tag | u32::from(value);
            self.prepared += u64::from(ahead);
        }
        value
    }

    fn moved(&mut self, left: i32, top: i32) {
        if let Some((x, y)) = self.origin {
            if (x, y) == (left, top) {
                return;
            }
            self.direction = (left.saturating_sub(x).signum(), top.saturating_sub(y).signum());
        }
        self.cursor = 0;
        self.origin = Some((left, top));
    }
}
impl Clone for RiverView {
    fn clone(&self) -> Self {
        Self::default()
    }
}
impl std::fmt::Debug for RiverView {
    fn fmt(&self, fmt: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        fmt.write_str("RiverView")
    }
}
impl VesperWorld {
    pub(crate) fn river_strip(
        &self,
        left: i32,
        top: i32,
        w: usize,
        h: usize,
        out: &mut [u8],
    ) -> Option<()> {
        let key = self.continental_key()?;
        if out.is_empty() || w.checked_mul(h)? != out.len() || out.len() > 16_384 {
            return None;
        }
        let right = left.checked_add(w as i32 - 1)?;
        let bottom = top.checked_add(h as i32 - 1)?;
        let sluice = self.aqueduct_sluice_open();
        let identity = (key, self.terrain_version(), self.world_session_id, sluice);
        let mut guard = self.river_view.0.lock().ok()?;
        let s = guard.get_or_insert_with(|| Window {
            identity,
            cache: RevisionedViewCache::new(w, h),
            counts: [0; 8],
            fringe: Fringe::default(),
            strips: hyperion::Strips::default(),
            pooled_full: 0,
            pooled_pans: 0,
            primed: false,
        });
        if s.identity != identity || (s.cache.width, s.cache.height) != (w, h) {
            s.identity = identity;
            s.fringe = Fringe::default();
            s.counts[5] += 1;
            s.cache = RevisionedViewCache::new(w, h);
        }
        let before = s.cache.stats;
        let view = ViewCacheKey {
            world_id: key.id,
            session_gen: self.world_session_id,
            content_rev: (u64::from(self.terrain_version()) << 1) | u64::from(sluice),
        };
        let filled = s.strips.fill(self, &mut s.fringe, left, top, w, h);
        s.fringe.moved(left, top);
        s.cache.update(view, left, top, |x, y| s.fringe.sample(self, x, y, false));
        // These are this update's misses, not hits from prior updates or page 97.
        s.fringe.hits -= filled as u64;
        out.copy_from_slice(s.cache.cells());
        let after = s.cache.stats;
        if filled != 0 {
            s.pooled_full += after.full_rebuilds - before.full_rebuilds;
            s.pooled_pans += after.strip_updates - before.strip_updates;
        }
        s.counts[0] += 1;
        s.counts[1] += after.full_rebuilds - before.full_rebuilds;
        s.counts[2] += after.cells_regenerated - before.cells_regenerated;
        s.counts[3] += after.cells_reused - before.cells_reused;
        s.counts[4] += after.strip_updates - before.strip_updates;
        s.counts[6] += after.no_op_hits - before.no_op_hits;
        // The journal is ordered by (column, row). Keep the same cursor
        // through visible entries, skipping untouched columns for free.
        // Seek over the rest of a buried shaft or an overhead tower:
        // Each new lower bound starts at the top of a strictly later
        // column. This needs at most w seeks even for solid excavation.
        if !self.edits.is_empty() {
            let end = (right, bottom);
            let mut edits = self.edits.range((left, top)..=end);
            while let Some((&(x, y), &tile)) = edits.next() {
                if y < top {
                    edits = self.edits.range((x, top)..=end);
                } else if y > bottom {
                    // At the final column the upper bound already excludes
                    // this case, so x + 1 always fits even at i32::MAX.
                    edits = self.edits.range((x + 1, top)..=end);
                } else {
                    out[(y - top) as usize * w + (x - left) as usize] = tile;
                    s.counts[7] += 1;
                }
            }
        }
        Some(())
    }
    /// Read just the overlapping natural tiles for a four-column RRT1
    /// detail page. Never shift the viewport, prepare its fringe, or wait
    /// for a render reader. Missing cells use the ordinary terrain query.
    pub(crate) fn strata_tiles(&self, left: i32, top: i32) -> [[Option<u8>; 28]; 4] {
        let mut page = [[None; 28]; 4];
        let Some(key) = self.continental_key() else {
            return page;
        };
        let identity = (
            key,
            self.terrain_version(),
            self.world_session_id,
            self.aqueduct_sluice_open(),
        );
        let Ok(guard) = self.river_view.0.try_lock() else {
            return page;
        };
        let Some(view) = guard.as_ref().filter(|v| v.identity == identity) else {
            return page;
        };
        let Some((x0, y0)) = view.fringe.origin else {
            return page;
        };
        let w = view.cache.width;
        let h = view.cache.height;
        let cells = view.cache.cells();
        for (c, column) in page.iter_mut().enumerate() {
            let dx = i64::from(left) + c as i64 - i64::from(x0);
            if !(0..w as i64).contains(&dx) {
                continue;
            }
            for (r, tile) in column.iter_mut().enumerate() {
                let dy = i64::from(top) + r as i64 - i64::from(y0);
                if (0..h as i64).contains(&dy) {
                    *tile = Some(cells[dy as usize * w + dx as usize] & 7);
                }
            }
        }
        drop(guard);
        // Even a stationary camera may have fresh journal entries. Never
        // cache placed blocks, water, lamp state or the composed detail.
        if !self.edits.is_empty() {
            for (c, column) in page.iter_mut().enumerate() {
                let x = left + c as i32;
                for (&(_, y), &tile) in self.edits.range((x, top)..=(x, top + 27)) {
                    column[(y - top) as usize] = Some(tile);
                }
            }
        }
        page
    }

    /// Presentation only. Low 3 bits are precisely sample_viewport; high
    /// 5 bits are the winning natural material (zero for journal edits).
    /// Full C4 windows only. No cache is required for a playable frame.
    pub fn sample_field(
        &self,
        left: i32,
        top: i32,
        cols: usize,
        rows: usize,
        out: &mut [u8],
    ) -> usize {
        let n = cols.saturating_mul(rows).min(out.len());
        if self.terrain_version() >= crate::worldforge::watershed::COSMO_RIVER
            && self
                .river_strip(left, top, cols, rows, &mut out[..n])
                .is_some()
        {
            self.roots.drift.pools.draw(left, top, cols, rows, &mut out[..n]);
            return n;
        }
        self.sample_viewport(left, top, cols, rows, out)
    }

    /// On a spare WorldLane pulse, prepare up to sixteen cells in the last
    /// direction of travel. This never waits for a worker, loads a saved tile,
    /// moves the visible window or affects what the player can interact with.
    pub(crate) fn prepare_fringe(&self) -> [i32; 28] {
        let mut out = [0; 28];
        let Ok(mut guard) = self.river_view.0.try_lock() else { return out };
        let Some(s) = guard.as_mut() else { return out };
        let f = &mut s.fringe;
        let Some((left, top)) = f.origin else { return out };
        let (w, h) = (s.cache.width, s.cache.height);
        s.strips.idle(self, left, top, w, h);
        // A successful prime is durable for this view, even after fallback.
        s.primed |= matches!(s.strips, hyperion::Strips::Ready(_));
        let (dx, dy) = f.direction;
        let across = if dx == 0 { 0 } else { h };
        let per_layer = across + if dy == 0 { 0 } else { w };
        if per_layer > 0 && w <= 96 && h <= 96 {
            let stop = (f.cursor + 16).min(per_layer * 6);
            while f.cursor < stop {
                let d = (f.cursor / per_layer) as i32;
                let i = f.cursor % per_layer;
                f.cursor += 1;
                let (ox, oy) = if i < across {
                    (if dx < 0 { -1 - d } else { w as i32 + d }, i as i32)
                } else {
                    ((i - across) as i32, if dy < 0 { -1 - d } else { h as i32 + d })
                };
                if let (Some(x), Some(y)) = (left.checked_add(ox), top.checked_add(oy)) {
                    if Fringe::address(x, y).is_some() {
                        f.sample(self, x, y, true);
                    }
                }
            }
        }
        out[0] = f.hits.min(i32::MAX as u64) as i32;
        out[1] = f.prepared.min(i32::MAX as u64) as i32;
        out[2] = i32::from(f.cursor < per_layer * 6 && w <= 96 && h <= 96);
        out[3..8].copy_from_slice(&s.strip_counts());
        out
    }

    /// Cumulative scalar/pooled rebuilds, successful primes (at most one),
    /// scalar/pooled pans for this live view. Reading never primes a pool,
    /// prepares terrain or waits for a pending viewport publication.
    pub(crate) fn strip_counts(&self) -> [i32; 5] {
        let Ok(guard) = self.river_view.0.try_lock() else { return [0; 5] };
        guard.as_ref().map_or([0; 5], Window::strip_counts)
    }

    /// Requests, full rebuilds, generated, reused, pans, invalidations,
    /// stationary hits and visible overlay cells copied. All cumulative.
    pub fn river_view_stats(&self) -> Option<[u64; 8]> {
        self.river_view.0.lock().ok()?.as_ref().map(|s| s.counts)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{
        genesis::Size,
        vesper_world::{TILE_AIR, TILE_STONE},
    };

    #[test]
    fn strata_pages_match_uncached_world_at_edges_and_after_edits() {
        let key = WorldKey {
            id: [13; 16],
            seed: 1963716225,
            size: Size::Small,
        };
        for version in 1..=4 {
            let mut w = VesperWorld::begin_continental_versioned(key, version, 77).unwrap();
            for (x, depth) in [(-17, 0), (0, 19), (27, 72)] {
                let y = w.surface(x) + depth;
                w.x = f64::from(x) + 0.5;
                w.y = f64::from(y) - 0.721;
                let top = y - 13;
                for (left, first, width, height) in [
                    (x - 25, top - 15, 52, 56),
                    (x - 24, top - 15, 52, 56),
                    (x - 6, top + 3, 11, 17),
                    (x + 40, top, 7, 11),
                ] {
                    let mut raster = vec![0; width * height];
                    // Prime the production reader directly even when a
                    // comparison build redirects v3 to Horizon.
                    w.river_strip(left, first, width, height, &mut raster)
                        .unwrap();
                    let stats = w.river_view_stats();
                    if width == 52 {
                        assert!(w
                            .strata_tiles(x - 8, top)
                            .iter()
                            .flatten()
                            .all(Option::is_some));
                    }
                    let replacement = if w.tile(x, y) == TILE_AIR {
                        TILE_STONE
                    } else {
                        TILE_AIR
                    };
                    for edit in [None, Some(replacement), None] {
                        if let Some(t) = edit {
                            w.edits.insert((x, y), t);
                        } else {
                            w.edits.remove(&(x, y));
                        }
                        let uncached = w.clone();
                        assert!(uncached.river_view_stats().is_none());
                        for page in 70..=73 {
                            assert_eq!(
                                w.roots_frame(page),
                                uncached.roots_frame(page),
                                "v{version} ({x}, {y}) page {page} edit {edit:?}"
                            );
                        }
                        assert_eq!(w.river_view_stats(), stats);
                    }
                }
            }
            w.river_strip(-4, -4, 8, 8, &mut [0; 64]).unwrap();
            assert!(w.strata_tiles(0, 0)[0][0].is_some());
            {
                let _occupied = w.river_view.0.lock().unwrap();
                assert!(w.strata_tiles(0, 0)[0][0].is_none());
            }
            w.world_session_id += 1;
            assert!(w.strata_tiles(0, 0)[0][0].is_none());
        }
    }
}
