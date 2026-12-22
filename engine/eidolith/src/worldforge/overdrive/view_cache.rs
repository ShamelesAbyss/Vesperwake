//! Revisioned Strip-Scroll View Cache (WorldForge VII — Overdrive).
//!
//! Reuses overlapping tiles on camera pans (zero redundant regeneration for
//! stationary cameras or unchanged strips!). Invalidates only exposed strips
//! and bounded dirty edits, with automatic full-rebuild fallback when dirty
//! coverage exceeds a measured fragmentation threshold.

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct ViewCacheKey {
    pub world_id: [u8; 16],
    pub session_gen: u64,
    pub content_rev: u64,
}

#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct ViewCacheStats {
    pub full_rebuilds: u64,
    pub strip_updates: u64,
    pub no_op_hits: u64,
    pub dirty_cell_updates: u64,
    pub cells_reused: u64,
    pub cells_regenerated: u64,
    pub bytes_copied: u64,
}

/// Zero-steady-allocation revisioned rectangular view cache.
pub struct RevisionedViewCache {
    pub width: usize,
    pub height: usize,
    key: Option<ViewCacheKey>,
    origin_x: i32,
    origin_y: i32,
    cells: Vec<u8>,
    scratch: Vec<u8>,
    /// Dirty fraction threshold (percent, 0..=100) above which full rebuild wins.
    pub full_rebuild_threshold_pct: usize,
    pub stats: ViewCacheStats,
}

impl RevisionedViewCache {
    pub fn new(width: usize, height: usize) -> Self {
        let cap = width.saturating_mul(height);
        Self {
            width,
            height,
            key: None,
            origin_x: 0,
            origin_y: 0,
            cells: vec![255; cap],
            scratch: vec![255; cap],
            full_rebuild_threshold_pct: 60,
            stats: ViewCacheStats::default(),
        }
    }

    pub fn cells(&self) -> &[u8] {
        &self.cells
    }

    /// Poison internal buffer (for tests proving stale pixels never survive!).
    pub fn poison_for_test(&mut self) {
        self.cells.fill(0xFE);
        self.key = None;
    }

    /// Update the cache to `(origin_x, origin_y)` reusing overlap whenever
    /// `(world_id, session_gen, content_rev)` matches.
    /// Returns `true` if any pixel changed.
    pub fn update(
        &mut self,
        key: ViewCacheKey,
        origin_x: i32,
        origin_y: i32,
        mut sample_fn: impl FnMut(i32, i32) -> u8,
    ) -> bool {
        let w = self.width;
        let h = self.height;
        let total = w * h;

        let same_identity = self.key.is_some_and(|k| k.world_id == key.world_id && k.session_gen == key.session_gen);
        let same_rev = self.key.is_some_and(|k| k == key);

        // Stationary camera & unchanged revision: ZERO cells regenerated!
        if same_rev && self.origin_x == origin_x && self.origin_y == origin_y {
            self.stats.no_op_hits += 1;
            self.stats.cells_reused += total as u64;
            return false;
        }

        let dx = origin_x.saturating_sub(self.origin_x);
        let dy = origin_y.saturating_sub(self.origin_y);
        let can_scroll = same_identity
            && same_rev
            && dx.unsigned_abs() < w as u32
            && dy.unsigned_abs() < h as u32;

        if can_scroll {
            let overlap_w = w - dx.unsigned_abs() as usize;
            let overlap_h = h - dy.unsigned_abs() as usize;
            let overlap_area = overlap_w * overlap_h;
            let dirty_pct = ((total - overlap_area) * 100) / total.max(1);

            if dirty_pct < self.full_rebuild_threshold_pct {
                // Copy surviving overlap into scratch (zero heap alloc!).
                self.scratch.copy_from_slice(&self.cells);
                let mut regen = 0u64;
                let mut reused = 0u64;
                for y in 0..h {
                    let src_y = y as i32 + dy;
                    for x in 0..w {
                        let src_x = x as i32 + dx;
                        let dst_i = y * w + x;
                        if src_x >= 0 && src_x < w as i32 && src_y >= 0 && src_y < h as i32 {
                            self.cells[dst_i] = self.scratch[src_y as usize * w + src_x as usize];
                            reused += 1;
                        } else {
                            self.cells[dst_i] = sample_fn(origin_x + x as i32, origin_y + y as i32);
                            regen += 1;
                        }
                    }
                }
                self.origin_x = origin_x;
                self.origin_y = origin_y;
                self.stats.strip_updates += 1;
                self.stats.cells_reused += reused;
                self.stats.cells_regenerated += regen;
                self.stats.bytes_copied += reused + regen;
                return regen > 0;
            }
        }

        // Full rebuild (world switch, gen bump, jump, or dirty area >= threshold).
        for y in 0..h {
            let wy = origin_y + y as i32;
            for x in 0..w {
                self.cells[y * w + x] = sample_fn(origin_x + x as i32, wy);
            }
        }
        self.key = Some(key);
        self.origin_x = origin_x;
        self.origin_y = origin_y;
        self.stats.full_rebuilds += 1;
        self.stats.cells_regenerated += total as u64;
        self.stats.bytes_copied += total as u64;
        true
    }

    /// Incrementally patch one edited cell (and optional 1-cell border halo).
    pub fn apply_dirty_rect(
        &mut self,
        new_rev: u64,
        rect_x0: i32,
        rect_y0: i32,
        rect_x1: i32,
        rect_y1: i32,
        mut sample_fn: impl FnMut(i32, i32) -> u8,
    ) {
        let Some(ref mut k) = self.key else {
            return;
        };
        k.content_rev = new_rev;
        let x0 = rect_x0.max(self.origin_x);
        let y0 = rect_y0.max(self.origin_y);
        let x1 = rect_x1.min(self.origin_x + self.width as i32 - 1);
        let y1 = rect_y1.min(self.origin_y + self.height as i32 - 1);
        if x0 > x1 || y0 > y1 {
            return;
        }
        let mut updated = 0u64;
        for wy in y0..=y1 {
            let ly = (wy - self.origin_y) as usize;
            for wx in x0..=x1 {
                let lx = (wx - self.origin_x) as usize;
                self.cells[ly * self.width + lx] = sample_fn(wx, wy);
                updated += 1;
            }
        }
        self.stats.dirty_cell_updates += updated;
        self.stats.cells_regenerated += updated;
        self.stats.bytes_copied += updated;
    }
}
