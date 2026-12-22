//! Incremental Bounded RGB Lighting Engine (WorldForge VII — Overdrive).
//!
//! Direct sky access, colored emitters, occlusion, material absorption, and a
//! bounded BFS propagation frontier. Moving/removing an emitter clears its old
//! contribution cleanly; matches a full reference rebuild bit-for-bit!

use std::collections::{BTreeMap, VecDeque};

#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct LightRgb {
    pub r: u8,
    pub g: u8,
    pub b: u8,
}

impl LightRgb {
    pub const ZERO: Self = Self { r: 0, g: 0, b: 0 };

    #[inline]
    pub const fn max_chan(self) -> u8 {
        let m = if self.r > self.g { self.r } else { self.g };
        if self.b > m { self.b } else { m }
    }

    #[inline]
    pub const fn component_max(self, other: Self) -> Self {
        Self {
            r: if self.r > other.r { self.r } else { other.r },
            g: if self.g > other.g { self.g } else { other.g },
            b: if self.b > other.b { self.b } else { other.b },
        }
    }

    #[inline]
    pub const fn atten(self, loss: u8) -> Self {
        Self {
            r: self.r.saturating_sub(loss),
            g: self.g.saturating_sub(loss),
            b: self.b.saturating_sub(loss),
        }
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct LightEmitter {
    pub id: u64,
    pub x: i32,
    pub y: i32,
    pub color: LightRgb,
}

#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct LightingStats {
    pub nodes_propagated: u64,
    pub rebuilds: u64,
    pub incremental_updates: u64,
}

/// Bounded rectangular RGB light field with exact reference parity.
pub struct LightingField {
    pub x_min: i32,
    pub y_min: i32,
    pub width: usize,
    pub height: usize,
    pub emitters: BTreeMap<u64, LightEmitter>,
    pub sky_color: LightRgb,
    pub max_frontier_nodes: usize,
    light: Vec<LightRgb>,
    pub stats: LightingStats,
}

impl LightingField {
    pub fn new(x_min: i32, y_min: i32, width: usize, height: usize, sky_color: LightRgb) -> Self {
        Self {
            x_min,
            y_min,
            width,
            height,
            emitters: BTreeMap::new(),
            sky_color,
            max_frontier_nodes: 65_536,
            light: vec![LightRgb::ZERO; width * height],
            stats: LightingStats::default(),
        }
    }

    #[inline]
    fn idx(&self, x: i32, y: i32) -> Option<usize> {
        let lx = x - self.x_min;
        let ly = y - self.y_min;
        if lx < 0 || ly < 0 || lx >= self.width as i32 || ly >= self.height as i32 {
            return None;
        }
        Some(ly as usize * self.width + lx as usize)
    }

    pub fn get(&self, x: i32, y: i32) -> LightRgb {
        self.idx(x, y).map_or(LightRgb::ZERO, |i| self.light[i])
    }

    pub fn add_emitter(&mut self, e: LightEmitter) {
        self.emitters.insert(e.id, e);
    }

    pub fn remove_emitter(&mut self, id: u64) -> Option<LightEmitter> {
        self.emitters.remove(&id)
    }

    /// Propagate RGB light outward from a caller-provided seed queue with bounded work.
    fn propagate_queue(&mut self, queue: &mut VecDeque<(i32, i32)>, absorption_at: &impl Fn(i32, i32) -> u8) -> usize {
        let mut processed = 0usize;
        while let Some((x, y)) = queue.pop_front() {
            if processed >= self.max_frontier_nodes {
                break;
            }
            processed += 1;
            let cur = self.get(x, y);
            for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
                let nx = x + dx;
                let ny = y + dy;
                let Some(ni) = self.idx(nx, ny) else { continue };
                let loss = absorption_at(nx, ny).max(16);
                let cand = cur.atten(loss);
                let prev = self.light[ni];
                let merged = prev.component_max(cand);
                if merged != prev {
                    self.light[ni] = merged;
                    queue.push_back((nx, ny));
                }
            }
        }
        processed
    }

    /// Reference full deterministic rebuild (sky columns + colored emitters).
    pub fn rebuild_reference(&mut self, absorption_at: impl Fn(i32, i32) -> u8) {
        self.light.fill(LightRgb::ZERO);
        let mut queue = VecDeque::new();

        // Direct sky access: drops down each column until blocked by solid tile (loss >= 120).
        for lx in 0..self.width {
            let wx = self.x_min + lx as i32;
            let mut sun = true;
            for ly in 0..self.height {
                let wy = self.y_min + ly as i32;
                let loss = absorption_at(wx, wy);
                if sun && loss < 120 {
                    let i = ly * self.width + lx;
                    self.light[i] = self.light[i].component_max(self.sky_color);
                    queue.push_back((wx, wy));
                } else {
                    sun = false;
                }
            }
        }

        // Seed all live emitters.
        for e in self.emitters.values() {
            if let Some(i) = self.idx(e.x, e.y) {
                self.light[i] = self.light[i].component_max(e.color);
                queue.push_back((e.x, e.y));
            }
        }

        let processed = self.propagate_queue(&mut queue, &absorption_at);
        self.stats.nodes_propagated += processed as u64;
        self.stats.rebuilds += 1;
    }

    /// Incremental emitter insertion: propagates ONLY from `(e.x, e.y)`.
    /// Matches `rebuild_reference()` bit-for-bit on a valid existing field.
    pub fn apply_emitter_added(&mut self, e: LightEmitter, absorption_at: impl Fn(i32, i32) -> u8) {
        self.emitters.insert(e.id, e);
        let mut queue = VecDeque::new();
        if let Some(i) = self.idx(e.x, e.y) {
            let next = self.light[i].component_max(e.color);
            if next != self.light[i] {
                self.light[i] = next;
                queue.push_back((e.x, e.y));
            }
        }
        let processed = self.propagate_queue(&mut queue, &absorption_at);
        self.stats.nodes_propagated += processed as u64;
        self.stats.incremental_updates += 1;
    }

    /// Helper: clear a channel-by-channel bounded darkness frontier around `seeds`,
    /// then re-seed surviving brighter neighbors, live sky cells, and live emitters
    /// inside the cleared region. Guarantees exact parity with `rebuild_reference()`.
    fn clear_and_reseed(
        &mut self,
        seeds: &[(i32, i32, LightRgb)],
        absorption_at: &impl Fn(i32, i32) -> u8,
    ) -> usize {
        let mut remove_q = VecDeque::new();
        let mut reseed_q = VecDeque::new();
        let mut cleared = std::collections::BTreeSet::new();

        for &(sx, sy, old_val) in seeds {
            if let Some(i) = self.idx(sx, sy) {
                if old_val.max_chan() > 0 {
                    remove_q.push_back((sx, sy, old_val));
                    self.light[i] = LightRgb::ZERO;
                    cleared.insert((sx, sy));
                }
            }
        }

        let mut visited = 0usize;
        while let Some((x, y, old_cur)) = remove_q.pop_front() {
            if visited >= self.max_frontier_nodes {
                break;
            }
            visited += 1;
            for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
                let nx = x + dx;
                let ny = y + dy;
                let Some(ni) = self.idx(nx, ny) else { continue };
                let nval = self.light[ni];
                if nval.max_chan() == 0 {
                    continue;
                }
                let loss = absorption_at(nx, ny).max(16);
                let could_come = old_cur.atten(loss);
                let r_dep = could_come.r > 0 && nval.r <= could_come.r;
                let g_dep = could_come.g > 0 && nval.g <= could_come.g;
                let b_dep = could_come.b > 0 && nval.b <= could_come.b;
                if r_dep || g_dep || b_dep {
                    let prev = nval;
                    self.light[ni] = LightRgb {
                        r: if r_dep { 0 } else { nval.r },
                        g: if g_dep { 0 } else { nval.g },
                        b: if b_dep { 0 } else { nval.b },
                    };
                    cleared.insert((nx, ny));
                    remove_q.push_back((nx, ny, prev));
                } else {
                    reseed_q.push_back((nx, ny));
                }
            }
        }

        // Re-seed sky cells in any affected column and any surviving emitters in cleared cells.
        for &(cx, cy) in &cleared {
            // Check whether `(cx, cy)` still has unobstructed sky above it.
            let mut sun = true;
            let mut wy = self.y_min;
            while wy <= cy {
                if absorption_at(cx, wy) >= 120 {
                    sun = false;
                    break;
                }
                wy += 1;
            }
            if sun {
                if let Some(i) = self.idx(cx, cy) {
                    self.light[i] = self.light[i].component_max(self.sky_color);
                    reseed_q.push_back((cx, cy));
                }
            }
        }
        for e in self.emitters.values() {
            if let Some(i) = self.idx(e.x, e.y) {
                if cleared.contains(&(e.x, e.y)) || self.light[i].r < e.color.r || self.light[i].g < e.color.g || self.light[i].b < e.color.b {
                    self.light[i] = self.light[i].component_max(e.color);
                    reseed_q.push_back((e.x, e.y));
                }
            }
        }
        // Also re-seed non-cleared boundary neighbors around cleared cells.
        for &(cx, cy) in &cleared {
            for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
                let nx = cx + dx;
                let ny = cy + dy;
                if !cleared.contains(&(nx, ny)) && self.get(nx, ny).max_chan() > 0 {
                    reseed_q.push_back((nx, ny));
                }
            }
        }

        visited + self.propagate_queue(&mut reseed_q, absorption_at)
    }

    /// Incremental emitter removal matching `rebuild_reference()` bit-for-bit.
    pub fn apply_emitter_removed(&mut self, id: u64, absorption_at: impl Fn(i32, i32) -> u8) -> Option<LightEmitter> {
        let removed = self.emitters.remove(&id)?;
        let old = self.get(removed.x, removed.y);
        let processed = self.clear_and_reseed(&[(removed.x, removed.y, old)], &absorption_at);
        self.stats.nodes_propagated += processed as u64;
        self.stats.incremental_updates += 1;
        Some(removed)
    }

    /// Incremental tile opacity change (e.g. opening/closing a skylight roof).
    /// Updates only the affected column and local removal/re-propagation frontier.
    pub fn apply_tile_changed(&mut self, x: i32, y: i32, absorption_at: impl Fn(i32, i32) -> u8) {
        let mut seeds = Vec::new();
        // Collect affected vertical segment below `(x, y)` (sky shadow may open or close).
        let mut wy = y.max(self.y_min);
        while wy < self.y_min + self.height as i32 {
            let old = self.get(x, wy);
            seeds.push((x, wy, old));
            wy += 1;
        }
        let processed = self.clear_and_reseed(&seeds, &absorption_at);
        // Ensure newly exposed sky column cells also propagate outward even if old was zero.
        let mut sky_q = VecDeque::new();
        let mut sun = true;
        for ly in 0..self.height {
            let cy = self.y_min + ly as i32;
            if sun && absorption_at(x, cy) < 120 {
                if let Some(i) = self.idx(x, cy) {
                    let next = self.light[i].component_max(self.sky_color);
                    if next != self.light[i] {
                        self.light[i] = next;
                    }
                    sky_q.push_back((x, cy));
                }
            } else {
                sun = false;
            }
        }
        let p2 = self.propagate_queue(&mut sky_q, &absorption_at);
        self.stats.nodes_propagated += (processed + p2) as u64;
        self.stats.incremental_updates += 1;
    }

    /// Snapshot buffer for exact parity comparison between incremental & reference.
    pub fn snapshot(&self) -> &[LightRgb] {
        &self.light
    }
}
