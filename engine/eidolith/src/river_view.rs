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

#[derive(Default)]
pub(crate) struct RiverView(Mutex<Option<Window>>);

struct Window {
    identity: (WorldKey, u16, u64, bool),
    cache: RevisionedViewCache,
    counts: [u64; 8],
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
        });
        if s.identity != identity || (s.cache.width, s.cache.height) != (w, h) {
            s.identity = identity;
            s.counts[5] += 1;
            s.cache = RevisionedViewCache::new(w, h);
        }
        let before = s.cache.stats;
        let view = ViewCacheKey {
            world_id: key.id,
            session_gen: self.world_session_id,
            content_rev: (u64::from(self.terrain_version()) << 1) | u64::from(sluice),
        };
        s.cache.update(view, left, top, |x, y| {
            let mut material = 0;
            let tile = self.natural_classified(x, y, &mut material);
            debug_assert!(tile < 8 && material < 32);
            tile | (material << 3)
        });
        out.copy_from_slice(s.cache.cells());
        let after = s.cache.stats;
        s.counts[0] += 1;
        s.counts[1] += after.full_rebuilds - before.full_rebuilds;
        s.counts[2] += after.cells_regenerated - before.cells_regenerated;
        s.counts[3] += after.cells_reused - before.cells_reused;
        s.counts[4] += after.strip_updates - before.strip_updates;
        s.counts[6] += after.no_op_hits - before.no_op_hits;
        // O(visible columns × log edits + visible edits). Never traverse an
        // arbitrarily long excavated shaft just because its x coordinate fits.
        if !self.edits.is_empty() {
            for x in left..=right {
                for (&(_, y), &tile) in self.edits.range((x, top)..=(x, bottom)) {
                    out[(y - top) as usize * w + (x - left) as usize] = tile;
                    s.counts[7] += 1;
                }
            }
        }
        Some(())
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
        if self.terrain_version() == crate::worldforge::watershed::COSMO_RIVER
            && self
                .river_strip(left, top, cols, rows, &mut out[..n])
                .is_some()
        {
            self.roots.drift.pools.draw(left, top, cols, rows, &mut out[..n]);
            return n;
        }
        self.sample_viewport(left, top, cols, rows, out)
    }

    /// Requests, full rebuilds, generated, reused, pans, invalidations,
    /// stationary hits and visible overlay cells copied. All cumulative.
    pub fn river_view_stats(&self) -> Option<[u64; 8]> {
        self.river_view.0.lock().ok()?.as_ref().map(|s| s.counts)
    }
}
