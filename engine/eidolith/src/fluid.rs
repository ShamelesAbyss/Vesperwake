//! Deterministic active-cell integer liquid solver (water & lava).
//!
//! Pure, safe Rust (`#![forbid(unsafe_code)]`) with zero game-specific creative content.
//! Guarantees:
//! - Exact mass conservation: simultaneous transfers are planned against an immutable snapshot.
//! - Zero scan-order bias: lateral leveling alternates direction deterministically by tick parity.
//! - Sleeping settled cells: undisturbed basins perform zero redundant work.
//! - Bounded water + lava reaction: consumes exact paired volume to form cooled solid stone.
//! - Deterministic binary round-trip so mid-flow save/reopen resumes seamlessly.

use std::collections::{BTreeSet, VecDeque};

/// Errors returned by mass-conserving solid placement into a fluid grid.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FluidPlacementError {
    OutOfBounds,
    NoDisplacementCapacity,
}

/// Full cell capacity in discrete integer fluid units.
pub const LIQUID_MAX: u16 = 1_000;
/// Minimum transferable lateral difference to avoid endless 1-unit micro-slosh.
const LATERAL_EPS: u16 = 2;
/// Fixed paired volume consumed per water + lava cooling reaction event.
pub const REACTION_COST: u16 = 100;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum FluidKind {
    #[default]
    None = 0,
    Water = 1,
    Lava = 2,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct FluidCell {
    pub kind: FluidKind,
    pub amount: u16,
}

impl FluidCell {
    pub const EMPTY: Self = Self {
        kind: FluidKind::None,
        amount: 0,
    };

    pub const fn water(amount: u16) -> Self {
        if amount == 0 {
            Self::EMPTY
        } else {
            Self {
                kind: FluidKind::Water,
                amount: if amount > LIQUID_MAX { LIQUID_MAX } else { amount },
            }
        }
    }

    pub const fn lava(amount: u16) -> Self {
        if amount == 0 {
            Self::EMPTY
        } else {
            Self {
                kind: FluidKind::Lava,
                amount: if amount > LIQUID_MAX { LIQUID_MAX } else { amount },
            }
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct FluidStepStats {
    pub active_before: usize,
    pub cells_changed: usize,
    pub cooled_stone_formed: usize,
    pub water_consumed_by_reaction: u64,
    pub lava_consumed_by_reaction: u64,
    pub active_after: usize,
}

/// Bounded rectangular integer fluid simulation grid (`y` grows downward).
#[derive(Debug, Clone)]
pub struct FluidGrid {
    width: usize,
    height: usize,
    solid: Vec<bool>,
    cells: Vec<FluidCell>,
    snap_scratch: Vec<FluidCell>,
    next_scratch: Vec<FluidCell>,
    work_scratch: Vec<(usize, usize)>,
    active: BTreeSet<(usize, usize)>,
    tick: u64,
    /// Counts how many cells solidified from water+lava contact on the host world.
    pub cooled_stone_positions: Vec<(usize, usize)>,
}

impl FluidGrid {
    pub fn new(width: usize, height: usize) -> Self {
        let count = width.saturating_mul(height);
        Self {
            width,
            height,
            solid: vec![false; count],
            cells: vec![FluidCell::EMPTY; count],
            snap_scratch: vec![FluidCell::EMPTY; count],
            next_scratch: vec![FluidCell::EMPTY; count],
            work_scratch: Vec::with_capacity(count.min(256)),
            active: BTreeSet::new(),
            tick: 0,
            cooled_stone_positions: Vec::new(),
        }
    }

    pub const fn width(&self) -> usize {
        self.width
    }

    pub const fn height(&self) -> usize {
        self.height
    }

    pub const fn tick(&self) -> u64 {
        self.tick
    }

    #[inline]
    fn idx(&self, x: usize, y: usize) -> usize {
        y * self.width + x
    }

    #[inline]
    pub fn in_bounds(&self, x: usize, y: usize) -> bool {
        x < self.width && y < self.height
    }

    pub fn is_solid(&self, x: usize, y: usize) -> bool {
        !self.in_bounds(x, y) || self.solid[self.idx(x, y)]
    }

    pub fn set_solid(&mut self, x: usize, y: usize, is_solid: bool) {
        if !self.in_bounds(x, y) {
            return;
        }
        let i = self.idx(x, y);
        self.solid[i] = is_solid;
        if is_solid {
            self.cells[i] = FluidCell::EMPTY;
        }
        self.wake_neighbors(x, y);
    }

    /// Mass-conserving solid placement into a fluid grid.
    /// If `(x, y)` holds fluid, performs a bounded BFS over reachable non-solid cells
    /// (empty or same `FluidKind` below `LIQUID_MAX`) to verify total capacity >= `amount`
    /// BEFORE mutating anything. Returns `Err(FluidPlacementError::NoDisplacementCapacity)`
    /// with the grid completely unchanged if the liquid has nowhere legal to go.
    pub fn try_place_solid(&mut self, x: usize, y: usize) -> Result<u16, FluidPlacementError> {
        if !self.in_bounds(x, y) {
            return Err(FluidPlacementError::OutOfBounds);
        }
        let start_i = self.idx(x, y);
        let cell = self.cells[start_i];
        if cell.amount == 0 || cell.kind == FluidKind::None {
            self.solid[start_i] = true;
            self.cells[start_i] = FluidCell::EMPTY;
            self.wake_neighbors(x, y);
            return Ok(0);
        }

        let target_kind = cell.kind;
        let needed = u32::from(cell.amount);
        let mut visited = BTreeSet::new();
        let mut queue = VecDeque::new();
        let mut targets: Vec<(usize, usize, u16)> = Vec::new();
        let mut available: u32 = 0;

        visited.insert((x, y));
        queue.push_back((x, y));

        const MAX_DISPLACE_VISITS: usize = 256;
        while let Some((cx, cy)) = queue.pop_front() {
            if visited.len() > MAX_DISPLACE_VISITS {
                break;
            }
            // Deterministic neighbor order: up, left, right, down.
            let mut neighbors = [(0usize, 0usize); 4];
            let mut ncount = 0usize;
            if cy > 0 {
                neighbors[ncount] = (cx, cy - 1);
                ncount += 1;
            }
            if cx > 0 {
                neighbors[ncount] = (cx - 1, cy);
                ncount += 1;
            }
            if cx + 1 < self.width {
                neighbors[ncount] = (cx + 1, cy);
                ncount += 1;
            }
            if cy + 1 < self.height {
                neighbors[ncount] = (cx, cy + 1);
                ncount += 1;
            }

            for &(nx, ny) in &neighbors[..ncount] {
                if !visited.insert((nx, ny)) {
                    continue;
                }
                let ni = self.idx(nx, ny);
                if self.solid[ni] {
                    continue;
                }
                let nc = self.cells[ni];
                if nc.amount == 0 || nc.kind == FluidKind::None {
                    let cap = LIQUID_MAX;
                    targets.push((nx, ny, cap));
                    available += u32::from(cap);
                    queue.push_back((nx, ny));
                } else if nc.kind == target_kind {
                    let cap = LIQUID_MAX.saturating_sub(nc.amount);
                    if cap > 0 {
                        targets.push((nx, ny, cap));
                        available += u32::from(cap);
                    }
                    queue.push_back((nx, ny));
                }
                if available >= needed {
                    break;
                }
            }
            if available >= needed {
                break;
            }
        }

        if available < needed {
            return Err(FluidPlacementError::NoDisplacementCapacity);
        }

        let mut remaining = cell.amount;
        for (tx, ty, cap) in targets {
            if remaining == 0 {
                break;
            }
            let take = remaining.min(cap);
            let ti = self.idx(tx, ty);
            let cur = self.cells[ti];
            self.cells[ti] = FluidCell {
                kind: target_kind,
                amount: cur.amount + take,
            };
            self.wake_neighbors(tx, ty);
            remaining -= take;
        }
        debug_assert_eq!(remaining, 0);

        self.solid[start_i] = true;
        self.cells[start_i] = FluidCell::EMPTY;
        self.wake_neighbors(x, y);
        Ok(cell.amount)
    }

    /// Transfers newly formed water+lava cooled stone positions to the authoritative
    /// world edit path exactly once so reloads never duplicate stone rewards/edits.
    pub fn drain_cooled_stone_positions(&mut self) -> Vec<(usize, usize)> {
        std::mem::take(&mut self.cooled_stone_positions)
    }

    pub fn cell(&self, x: usize, y: usize) -> FluidCell {
        if !self.in_bounds(x, y) {
            return FluidCell::EMPTY;
        }
        self.cells[self.idx(x, y)]
    }

    pub fn set_fluid(&mut self, x: usize, y: usize, cell: FluidCell) {
        if !self.in_bounds(x, y) || self.solid[self.idx(x, y)] {
            return;
        }
        let i = self.idx(x, y);
        self.cells[i] = if cell.amount == 0 {
            FluidCell::EMPTY
        } else {
            FluidCell {
                kind: cell.kind,
                amount: cell.amount.min(LIQUID_MAX),
            }
        };
        self.wake_neighbors(x, y);
    }

    pub fn wake_neighbors(&mut self, x: usize, y: usize) {
        if self.in_bounds(x, y) {
            self.active.insert((x, y));
        }
        if x > 0 {
            self.active.insert((x - 1, y));
        }
        if x + 1 < self.width {
            self.active.insert((x + 1, y));
        }
        if y > 0 {
            self.active.insert((x, y - 1));
        }
        if y + 1 < self.height {
            self.active.insert((x, y + 1));
        }
    }

    pub fn active_count(&self) -> usize {
        self.active.len()
    }

    pub fn total_mass(&self, kind: FluidKind) -> u64 {
        self.cells
            .iter()
            .filter(|c| c.kind == kind)
            .map(|c| u64::from(c.amount))
            .sum()
    }

    /// Advance the fluid simulation by one deterministic tick.
    /// Plans transfers against immutable current state so no donor can ever overdraw
    /// and no receiver can exceed `LIQUID_MAX`.
    pub fn step(&mut self) -> FluidStepStats {
        let mut stats = FluidStepStats {
            active_before: self.active.len(),
            ..FluidStepStats::default()
        };
        self.cooled_stone_positions.clear();
        if self.active.is_empty() {
            self.tick = self.tick.wrapping_add(1);
            return stats;
        }

        self.work_scratch.clear();
        self.work_scratch.extend(self.active.iter().copied());
        self.active.clear();
        if self.snap_scratch.len() != self.cells.len() {
            self.snap_scratch.resize(self.cells.len(), FluidCell::EMPTY);
        }
        if self.next_scratch.len() != self.cells.len() {
            self.next_scratch.resize(self.cells.len(), FluidCell::EMPTY);
        }
        self.snap_scratch.copy_from_slice(&self.cells);
        self.next_scratch.copy_from_slice(&self.cells);
        let work = std::mem::take(&mut self.work_scratch);
        let snap = std::mem::take(&mut self.snap_scratch);
        let mut next = std::mem::take(&mut self.next_scratch);
        let left_first = (self.tick & 1) == 0;
        let lava_moves = (self.tick % 3) == 0;

        for &(x, y) in &work {
            if self.solid[self.idx(x, y)] {
                continue;
            }
            let src_i = self.idx(x, y);
            let src = snap[src_i];
            if src.kind == FluidKind::None || src.amount == 0 {
                continue;
            }
            if src.kind == FluidKind::Lava && !lava_moves {
                // Keep lava awake until its cadence tick arrives.
                self.active.insert((x, y));
                continue;
            }

            let mut avail = next[src_i].amount;
            if avail == 0 || next[src_i].kind != src.kind {
                continue;
            }

            // 1. Check direct vertical drop first (including water+lava reaction).
            if y + 1 < self.height && !self.solid[self.idx(x, y + 1)] {
                let dst_i = self.idx(x, y + 1);
                let dst = next[dst_i];
                if dst.kind != FluidKind::None && dst.kind != src.kind {
                    let rx = avail.min(dst.amount).min(REACTION_COST);
                    if rx > 0 {
                        next[src_i].amount -= rx;
                        next[dst_i].amount -= rx;
                        if next[src_i].amount == 0 {
                            next[src_i].kind = FluidKind::None;
                        }
                        if next[dst_i].amount == 0 {
                            next[dst_i].kind = FluidKind::None;
                        }
                        self.solid[dst_i] = true;
                        self.cooled_stone_positions.push((x, y + 1));
                        stats.cooled_stone_formed += 1;
                        stats.water_consumed_by_reaction += u64::from(rx);
                        stats.lava_consumed_by_reaction += u64::from(rx);
                        stats.cells_changed += 2;
                        self.wake_neighbors(x, y);
                        self.wake_neighbors(x, y + 1);
                        continue;
                    }
                } else {
                    let space = LIQUID_MAX.saturating_sub(dst.amount);
                    if space > 0 {
                        let flow = avail.min(space);
                        next[src_i].amount -= flow;
                        next[dst_i] = FluidCell {
                            kind: src.kind,
                            amount: dst.amount + flow,
                        };
                        if next[src_i].amount == 0 {
                            next[src_i].kind = FluidKind::None;
                        }
                        avail = next[src_i].amount;
                        stats.cells_changed += 2;
                        self.wake_neighbors(x, y);
                        self.wake_neighbors(x, y + 1);
                        if avail == 0 {
                            continue;
                        }
                    }
                }
            }

            // 2. Symmetric lateral leveling planned against immutable `snap` so scan order never biases left/right.
            let dirs: [isize; 2] = if left_first { [-1, 1] } else { [1, -1] };
            let mut moved_any = false;
            let mut side_targets = [(0usize, 0u16); 2];
            let mut target_count = 0usize;

            for d in dirs {
                let nx_i = x as isize + d;
                if nx_i < 0 || nx_i >= self.width as isize {
                    continue;
                }
                let nx = nx_i as usize;
                let dst_i = self.idx(nx, y);
                if self.solid[dst_i] {
                    continue;
                }
                let dst_snap = snap[dst_i];
                let dst_cur = next[dst_i];
                if dst_cur.kind != FluidKind::None && dst_cur.kind != src.kind {
                    let rx = avail.min(dst_cur.amount).min(REACTION_COST);
                    if rx > 0 {
                        next[src_i].amount -= rx;
                        next[dst_i].amount -= rx;
                        if next[src_i].amount == 0 {
                            next[src_i].kind = FluidKind::None;
                        }
                        if next[dst_i].amount == 0 {
                            next[dst_i].kind = FluidKind::None;
                        }
                        avail = next[src_i].amount;
                        self.solid[dst_i] = true;
                        self.cooled_stone_positions.push((nx, y));
                        stats.cooled_stone_formed += 1;
                        stats.water_consumed_by_reaction += u64::from(rx);
                        stats.lava_consumed_by_reaction += u64::from(rx);
                        stats.cells_changed += 2;
                        self.wake_neighbors(x, y);
                        self.wake_neighbors(nx, y);
                        moved_any = true;
                        if avail == 0 {
                            break;
                        }
                    }
                    continue;
                }
                if src.amount > dst_snap.amount + LATERAL_EPS
                    && (dst_cur.kind == FluidKind::None || dst_cur.kind == src.kind)
                {
                    side_targets[target_count] = (nx, dst_snap.amount);
                    target_count += 1;
                }
            }

            if avail > 0 && target_count > 0 {
                let mut total_diff = 0u32;
                for &(_, amt) in &side_targets[..target_count] {
                    total_diff += u32::from(src.amount.saturating_sub(amt));
                }
                // Fair split: keep at least the average level in the source cell.
                let mut budget = (total_diff / (target_count as u32 + 1))
                    .min(u32::from(avail)) as u16;
                if target_count == 2 && budget > 0 {
                    let (nx0, a0) = side_targets[0];
                    let (nx1, a1) = side_targets[1];
                    let d0 = src.amount.saturating_sub(a0);
                    let d1 = src.amount.saturating_sub(a1);
                    let sum_d = u32::from(d0) + u32::from(d1);
                    if let Some(q0) = (u32::from(budget) * u32::from(d0)).checked_div(sum_d) {
                        let f0 = q0 as u16;
                        let f1 = budget.saturating_sub(f0);
                        let i0 = self.idx(nx0, y);
                        let i1 = self.idx(nx1, y);
                        let cap0 = LIQUID_MAX.saturating_sub(next[i0].amount);
                        let cap1 = LIQUID_MAX.saturating_sub(next[i1].amount);
                        let s0 = f0.min(cap0).min(next[src_i].amount);
                        if s0 > 0 {
                            next[src_i].amount -= s0;
                            next[i0] = FluidCell {
                                kind: src.kind,
                                amount: next[i0].amount + s0,
                            };
                            self.wake_neighbors(nx0, y);
                            moved_any = true;
                        }
                        let s1 = f1.min(cap1).min(next[src_i].amount);
                        if s1 > 0 {
                            next[src_i].amount -= s1;
                            next[i1] = FluidCell {
                                kind: src.kind,
                                amount: next[i1].amount + s1,
                            };
                            self.wake_neighbors(nx1, y);
                            moved_any = true;
                        }
                    }
                } else if target_count == 1 && budget > 0 {
                    let (nx0, _) = side_targets[0];
                    let i0 = self.idx(nx0, y);
                    budget = budget
                        .min(LIQUID_MAX.saturating_sub(next[i0].amount))
                        .min(next[src_i].amount);
                    if budget > 0 {
                        next[src_i].amount -= budget;
                        next[i0] = FluidCell {
                            kind: src.kind,
                            amount: next[i0].amount + budget,
                        };
                        self.wake_neighbors(nx0, y);
                        moved_any = true;
                    }
                }
                if next[src_i].amount == 0 {
                    next[src_i].kind = FluidKind::None;
                }
                if moved_any {
                    stats.cells_changed += 1 + target_count;
                    self.wake_neighbors(x, y);
                }
            }
        }

        std::mem::swap(&mut self.cells, &mut next);
        self.snap_scratch = snap;
        self.next_scratch = next;
        self.work_scratch = work;
        self.tick = self.tick.wrapping_add(1);
        stats.active_after = self.active.len();
        stats
    }

    /// Encode fluid grid state deterministically for mid-flow save/reopen.
    pub fn encode(&self) -> Vec<u8> {
        let mut non_empty = Vec::new();
        for y in 0..self.height {
            for x in 0..self.width {
                let c = self.cells[self.idx(x, y)];
                if c.kind != FluidKind::None && c.amount > 0 {
                    non_empty.push((x as u32, y as u32, c.kind as u8, c.amount));
                }
            }
        }
        let mut out = Vec::with_capacity(28 + non_empty.len() * 11);
        out.extend_from_slice(b"EFL1");
        out.extend_from_slice(&(self.width as u32).to_le_bytes());
        out.extend_from_slice(&(self.height as u32).to_le_bytes());
        out.extend_from_slice(&self.tick.to_le_bytes());
        out.extend_from_slice(&(non_empty.len() as u32).to_le_bytes());
        for (x, y, k, amt) in non_empty {
            out.extend_from_slice(&x.to_le_bytes());
            out.extend_from_slice(&y.to_le_bytes());
            out.push(k);
            out.extend_from_slice(&amt.to_le_bytes());
        }
        let active_len = self.active.len() as u32;
        out.extend_from_slice(&active_len.to_le_bytes());
        for &(x, y) in &self.active {
            out.extend_from_slice(&(x as u32).to_le_bytes());
            out.extend_from_slice(&(y as u32).to_le_bytes());
        }
        out
    }

    /// Decode a saved fluid grid while retaining the caller's solid mask.
    pub fn decode(bytes: &[u8], solid: Vec<bool>) -> Result<Self, &'static str> {
        if bytes.len() < 28 || &bytes[0..4] != b"EFL1" {
            return Err("invalid fluid snapshot header");
        }
        let width = u32::from_le_bytes(bytes[4..8].try_into().map_err(|_| "bad w")?) as usize;
        let height = u32::from_le_bytes(bytes[8..12].try_into().map_err(|_| "bad h")?) as usize;
        if solid.len() != width.saturating_mul(height) {
            return Err("solid mask size mismatch");
        }
        let tick = u64::from_le_bytes(bytes[12..20].try_into().map_err(|_| "bad tick")?);
        let count = u32::from_le_bytes(bytes[20..24].try_into().map_err(|_| "bad count")?) as usize;
        let mut cursor = 24usize;
        let mut cells = vec![FluidCell::EMPTY; width * height];
        for _ in 0..count {
            if cursor + 11 > bytes.len() {
                return Err("truncated fluid cell entry");
            }
            let x = u32::from_le_bytes(bytes[cursor..cursor + 4].try_into().map_err(|_| "bad x")?) as usize;
            let y = u32::from_le_bytes(bytes[cursor + 4..cursor + 8].try_into().map_err(|_| "bad y")?) as usize;
            let k = match bytes[cursor + 8] {
                1 => FluidKind::Water,
                2 => FluidKind::Lava,
                _ => return Err("unknown fluid kind"),
            };
            let amt = u16::from_le_bytes([bytes[cursor + 9], bytes[cursor + 10]]).min(LIQUID_MAX);
            cursor += 11;
            if x >= width || y >= height {
                return Err("fluid cell out of bounds");
            }
            if !solid[y * width + x] && amt > 0 {
                cells[y * width + x] = FluidCell { kind: k, amount: amt };
            }
        }
        if cursor + 4 > bytes.len() {
            return Err("truncated active set length");
        }
        let active_count =
            u32::from_le_bytes(bytes[cursor..cursor + 4].try_into().map_err(|_| "bad active")?) as usize;
        cursor += 4;
        let mut active = BTreeSet::new();
        for _ in 0..active_count {
            if cursor + 8 > bytes.len() {
                return Err("truncated active cell coordinate");
            }
            let x = u32::from_le_bytes(bytes[cursor..cursor + 4].try_into().map_err(|_| "bad ax")?) as usize;
            let y = u32::from_le_bytes(bytes[cursor + 4..cursor + 8].try_into().map_err(|_| "bad ay")?) as usize;
            cursor += 8;
            if x < width && y < height {
                active.insert((x, y));
            }
        }
        let cap = width * height;
        Ok(Self {
            width,
            height,
            solid,
            cells,
            snap_scratch: vec![FluidCell::EMPTY; cap],
            next_scratch: vec![FluidCell::EMPTY; cap],
            work_scratch: Vec::with_capacity(cap.min(256)),
            active,
            tick,
            cooled_stone_positions: Vec::new(),
        })
    }
}
