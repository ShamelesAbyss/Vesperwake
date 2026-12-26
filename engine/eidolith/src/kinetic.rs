//! KINETIC — Fixed-step simulation, swept tile collision, and deterministic spatial indexing.
//!
//! Pure, safe Rust (`#![forbid(unsafe_code)]`) with zero heap allocations on per-tick queries.
//! Designed so high display refresh rates (60/90/120/240+ Hz) never alter gameplay speed,
//! jump apex, knockback, or collision outcomes.

/// Signed 64-bit world tile coordinate supporting negative and extreme ranges without overflow.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Hash)]
pub struct WorldTileCoord {
    pub x: i64,
    pub y: i64,
}

impl WorldTileCoord {
    pub const fn new(x: i64, y: i64) -> Self {
        Self { x, y }
    }

    pub const fn checked_add(self, dx: i64, dy: i64) -> Option<Self> {
        match (self.x.checked_add(dx), self.y.checked_add(dy)) {
            (Some(x), Some(y)) => Some(Self { x, y }),
            _ => None,
        }
    }

    pub const fn checked_sub(self, other: Self) -> Option<(i64, i64)> {
        match (self.x.checked_sub(other.x), self.y.checked_sub(other.y)) {
            (Some(dx), Some(dy)) => Some((dx, dy)),
            _ => None,
        }
    }

    /// Split a continuous world position into `(tile_coord, local_offset in [0, 1))`.
    /// Preserves sub-tile precision even around `±1_000_000_000` tiles when paired with anchor deltas.
    pub fn from_f64_floor(px: f64, py: f64) -> Option<(Self, f32, f32)> {
        if !px.is_finite() || !py.is_finite() {
            return None;
        }
        let fx = px.floor();
        let fy = py.floor();
        if fx < (i64::MIN as f64)
            || fx > (i64::MAX as f64)
            || fy < (i64::MIN as f64)
            || fy > (i64::MAX as f64)
        {
            return None;
        }
        let ox = (px - fx) as f32;
        let oy = (py - fy) as f32;
        Some((Self::new(fx as i64, fy as i64), ox, oy))
    }

    /// Compute chunk coordinate using Euclidean floor division (seamless across negative coordinates).
    pub const fn chunk_coord(self, chunk_size: i64) -> Option<(i64, i64)> {
        if chunk_size <= 0 {
            return None;
        }
        Some((
            self.x.div_euclid(chunk_size),
            self.y.div_euclid(chunk_size),
        ))
    }

    /// Compute local tile offset inside a chunk in `0..chunk_size` (seamless across negative coordinates).
    pub const fn chunk_local(self, chunk_size: i64) -> Option<(i64, i64)> {
        if chunk_size <= 0 {
            return None;
        }
        Some((
            self.x.rem_euclid(chunk_size),
            self.y.rem_euclid(chunk_size),
        ))
    }
}

/// Fixed-timestep accumulator with bounded catch-up and presentation interpolation alpha.
#[derive(Debug, Clone, Copy)]
pub struct FixedStepClock {
    tick_dt_ns: u64,
    accumulator_ns: u64,
    max_substeps: u32,
    total_ticks: u64,
    dropped_ns: u64,
}

impl FixedStepClock {
    /// Default 60 Hz simulation step (16,666,666 ns).
    pub const DEFAULT_TICK_DT_NS: u64 = 16_666_666;
    pub const DEFAULT_MAX_SUBSTEPS: u32 = 4;

    pub fn new(tick_hz: u32, max_substeps: u32) -> Self {
        let hz = tick_hz.max(1);
        let tick_dt_ns = 1_000_000_000u64 / u64::from(hz);
        Self {
            tick_dt_ns: tick_dt_ns.max(1),
            accumulator_ns: 0,
            max_substeps: max_substeps.max(1),
            total_ticks: 0,
            dropped_ns: 0,
        }
    }

    pub fn default_60hz() -> Self {
        Self::new(60, Self::DEFAULT_MAX_SUBSTEPS)
    }

    pub fn tick_dt_ns(&self) -> u64 {
        self.tick_dt_ns
    }

    pub fn tick_dt_secs(&self) -> f32 {
        (self.tick_dt_ns as f64 / 1_000_000_000.0) as f32
    }

    pub fn total_ticks(&self) -> u64 {
        self.total_ticks
    }

    pub fn dropped_ns(&self) -> u64 {
        self.dropped_ns
    }

    /// Advance the accumulator by `frame_dt_ns` and return `(ticks_to_run, interpolation_alpha)`.
    /// Caps catch-up work to `max_substeps` and discards excess backlog to prevent spiral of death.
    pub fn advance(&mut self, frame_dt_ns: u64) -> (u32, f32) {
        let max_backlog = self.tick_dt_ns.saturating_mul(u64::from(self.max_substeps));
        self.accumulator_ns = self.accumulator_ns.saturating_add(frame_dt_ns);
        let mut ticks = 0u32;
        while ticks < self.max_substeps && self.accumulator_ns >= self.tick_dt_ns {
            self.accumulator_ns -= self.tick_dt_ns;
            self.total_ticks = self.total_ticks.saturating_add(1);
            ticks += 1;
        }
        if self.accumulator_ns >= self.tick_dt_ns {
            let excess = self.accumulator_ns.saturating_sub(self.tick_dt_ns - 1);
            let clamp_target = max_backlog.min(self.tick_dt_ns - 1);
            if self.accumulator_ns > clamp_target {
                self.dropped_ns = self.dropped_ns.saturating_add(excess);
                self.accumulator_ns = clamp_target;
            }
        }
        let alpha = (self.accumulator_ns as f64 / self.tick_dt_ns as f64).clamp(0.0, 1.0) as f32;
        (ticks, alpha)
    }

    pub fn reset(&mut self) {
        self.accumulator_ns = 0;
    }
}

/// Trait queried by the swept AABB solver for solid tile occupancy.
pub trait SolidTileQuery {
    fn is_solid(&self, coord: WorldTileCoord) -> bool;
}

/// Movement mode for fixed-step kinematic integration.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MovementMode {
    Ground,
    Swimming,
    Climbing,
    Flight,
}

/// Axis-aligned bounding box anchored at an exact `WorldTileCoord` origin + local float offset.
///
/// Using an exact `i64` tile anchor plus small local `(x, y)` floats avoids f32 precision collapse
/// even at `±1_000_000_000` tiles from the world origin.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct KinematicBody {
    pub anchor: WorldTileCoord,
    /// Local position offset relative to `anchor` in tiles (normalized to `[0, 1)` after step).
    pub local_x: f32,
    pub local_y: f32,
    pub half_w: f32,
    pub half_h: f32,
    pub vel_x: f32,
    pub vel_y: f32,
    pub mode: MovementMode,
    pub on_ground: bool,
    pub hit_ceiling: bool,
    pub hit_wall_left: bool,
    pub hit_wall_right: bool,
    pub coyote_ticks: u8,
    pub jump_buffer_ticks: u8,
}

impl KinematicBody {
    pub fn new(anchor: WorldTileCoord, half_w: f32, half_h: f32) -> Self {
        Self {
            anchor,
            local_x: 0.5,
            local_y: 0.5,
            half_w: half_w.max(0.01),
            half_h: half_h.max(0.01),
            vel_x: 0.0,
            vel_y: 0.0,
            mode: MovementMode::Ground,
            on_ground: false,
            hit_ceiling: false,
            hit_wall_left: false,
            hit_wall_right: false,
            coyote_ticks: 0,
            jump_buffer_ticks: 0,
        }
    }

    pub fn apply_knockback(&mut self, impulse_x: f32, impulse_y: f32) {
        if impulse_x.is_finite() {
            self.vel_x += impulse_x;
        }
        if impulse_y.is_finite() {
            self.vel_y += impulse_y;
            if impulse_y < 0.0 {
                self.on_ground = false;
                self.coyote_ticks = 0;
            }
        }
    }

    pub fn step_knockback_decay(&mut self, decay: f32) {
        self.vel_x *= decay.clamp(0.0, 1.0);
    }

    /// Rebase `(anchor, local_x, local_y)` so local offsets remain strictly in `[0, 1)`.
    pub fn normalize_anchor(&mut self) {
        let fx = self.local_x.floor();
        let fy = self.local_y.floor();
        if let Some(next) = self.anchor.checked_add(fx as i64, fy as i64) {
            self.anchor = next;
            self.local_x -= fx;
            self.local_y -= fy;
        }
    }

    /// Relative distance `(dx, dy)` in tiles from `other` to `self`, safe at extreme coordinates.
    pub fn delta_from(&self, other: &Self) -> Option<(f32, f32)> {
        let (dx, dy) = self.anchor.checked_sub(other.anchor)?;
        Some((
            dx as f32 + (self.local_x - other.local_x),
            dy as f32 + (self.local_y - other.local_y),
        ))
    }
}

/// Deterministic input snapshot consumed once per fixed simulation tick.
#[derive(Debug, Clone, Copy, Default)]
pub struct MoveIntent {
    /// Horizontal input in `[-1.0, 1.0]`.
    pub move_x: f32,
    /// Vertical input in `[-1.0, 1.0]` (used for swimming, climbing, and flight).
    pub move_y: f32,
    pub jump_pressed: bool,
    pub jump_held: bool,
}

/// Physical parameters for `step_body`.
#[derive(Debug, Clone, Copy)]
pub struct PhysicsParams {
    pub gravity: f32,
    pub max_fall_speed: f32,
    pub run_speed: f32,
    pub swim_speed: f32,
    pub climb_speed: f32,
    pub flight_speed: f32,
    pub jump_speed: f32,
    pub buoyancy: f32,
    pub coyote_max_ticks: u8,
    pub jump_buffer_max_ticks: u8,
    /// Maximum displacement per collision substep in tiles (prevents 1-tile wall tunneling).
    pub max_substep_disp: f32,
}

impl Default for PhysicsParams {
    fn default() -> Self {
        Self {
            gravity: 34.0,
            max_fall_speed: 28.0,
            run_speed: 10.0,
            swim_speed: 5.5,
            climb_speed: 6.0,
            flight_speed: 12.0,
            jump_speed: 13.5,
            buoyancy: 8.5,
            coyote_max_ticks: 6,
            jump_buffer_max_ticks: 6,
            max_substep_disp: 0.25,
        }
    }
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct StepEvents {
    pub jumped: bool,
    pub landed: bool,
    pub collided_wall: bool,
    pub collided_ceiling: bool,
}

/// Integrate one fixed tick with deterministic swept-substep AABB collision resolution.
pub fn step_body<Q: SolidTileQuery>(
    body: &mut KinematicBody,
    intent: MoveIntent,
    params: &PhysicsParams,
    dt: f32,
    query: &Q,
) -> StepEvents {
    let mut events = StepEvents::default();
    let was_on_ground = body.on_ground;
    let mx = intent.move_x.clamp(-1.0, 1.0);
    let my = intent.move_y.clamp(-1.0, 1.0);

    if intent.jump_pressed {
        body.jump_buffer_ticks = params.jump_buffer_max_ticks;
    } else if body.jump_buffer_ticks > 0 {
        body.jump_buffer_ticks -= 1;
    }

    match body.mode {
        MovementMode::Ground => {
            if mx.abs() > 0.001 || body.vel_x.abs() <= params.run_speed {
                body.vel_x = mx * params.run_speed;
            }
            body.vel_y = (body.vel_y + params.gravity * dt).min(params.max_fall_speed);
            if body.on_ground {
                body.coyote_ticks = params.coyote_max_ticks;
            } else if body.coyote_ticks > 0 {
                body.coyote_ticks -= 1;
            }
            if body.jump_buffer_ticks > 0 && body.coyote_ticks > 0 {
                body.vel_y = -params.jump_speed;
                body.on_ground = false;
                body.coyote_ticks = 0;
                body.jump_buffer_ticks = 0;
                events.jumped = true;
            }
            if !intent.jump_held && body.vel_y < -params.jump_speed * 0.45 {
                body.vel_y *= 0.85;
            }
        }
        MovementMode::Swimming => {
            body.vel_x = mx * params.swim_speed;
            let target_vy = my * params.swim_speed - params.buoyancy * 0.25;
            body.vel_y = target_vy.clamp(-params.swim_speed, params.swim_speed);
            if intent.jump_held {
                body.vel_y = -params.swim_speed;
            }
        }
        MovementMode::Climbing => {
            body.vel_x = mx * params.climb_speed * 0.75;
            body.vel_y = my * params.climb_speed;
        }
        MovementMode::Flight => {
            if mx.abs() > 0.001 || body.vel_x.abs() <= params.flight_speed {
                body.vel_x = mx * params.flight_speed;
            }
            if my.abs() > 0.001 || body.vel_y.abs() <= params.flight_speed {
                body.vel_y = my * params.flight_speed;
            }
        }
    }

    let raw_dx = body.vel_x * dt;
    let raw_dy = body.vel_y * dt;
    let max_step = if params.max_substep_disp.is_finite() {
        params.max_substep_disp.max(0.05)
    } else {
        0.25
    };
    let max_total_disp = max_step * 64.0;
    let total_dx = if raw_dx.is_finite() {
        raw_dx.clamp(-max_total_disp, max_total_disp)
    } else {
        body.vel_x = 0.0;
        0.0
    };
    let total_dy = if raw_dy.is_finite() {
        raw_dy.clamp(-max_total_disp, max_total_disp)
    } else {
        body.vel_y = 0.0;
        0.0
    };
    let max_axis = total_dx.abs().max(total_dy.abs());
    let substeps = (max_axis / max_step).ceil().clamp(1.0, 64.0) as u32;
    let step_dx = total_dx / substeps as f32;
    let step_dy = total_dy / substeps as f32;

    body.on_ground = false;
    body.hit_ceiling = false;
    body.hit_wall_left = false;
    body.hit_wall_right = false;

    for _ in 0..substeps {
        // Horizontal sweep
        body.local_x += step_dx;
        if overlaps_solid(body, query) {
            if step_dx > 0.0 {
                resolve_axis_pos_x(body, query);
                body.hit_wall_right = true;
            } else if step_dx < 0.0 {
                resolve_axis_neg_x(body, query);
                body.hit_wall_left = true;
            }
            body.vel_x = 0.0;
            events.collided_wall = true;
        }
        body.normalize_anchor();

        // Vertical sweep
        body.local_y += step_dy;
        if overlaps_solid(body, query) {
            if step_dy > 0.0 {
                resolve_axis_pos_y(body, query);
                body.on_ground = true;
            } else if step_dy < 0.0 {
                resolve_axis_neg_y(body, query);
                body.hit_ceiling = true;
                events.collided_ceiling = true;
            }
            body.vel_y = 0.0;
        }
        body.normalize_anchor();
    }

    if body.on_ground && !was_on_ground {
        events.landed = true;
    }
    events
}

const EPS: f32 = 1e-4;

fn body_tile_bounds(body: &KinematicBody) -> (i64, i64, i64, i64) {
    let min_x = (body.local_x - body.half_w).floor() as i64;
    let max_x = (body.local_x + body.half_w - EPS).floor() as i64;
    let min_y = (body.local_y - body.half_h).floor() as i64;
    let max_y = (body.local_y + body.half_h - EPS).floor() as i64;
    (min_x, max_x, min_y, max_y)
}

fn overlaps_solid<Q: SolidTileQuery>(body: &KinematicBody, query: &Q) -> bool {
    let (min_x, max_x, min_y, max_y) = body_tile_bounds(body);
    for dy in min_y..=max_y {
        for dx in min_x..=max_x {
            if let Some(c) = body.anchor.checked_add(dx, dy) {
                if query.is_solid(c) {
                    return true;
                }
            }
        }
    }
    false
}

fn resolve_axis_pos_x<Q: SolidTileQuery>(body: &mut KinematicBody, query: &Q) {
    let (_, max_x, min_y, max_y) = body_tile_bounds(body);
    for dy in min_y..=max_y {
        if let Some(c) = body.anchor.checked_add(max_x, dy) {
            if query.is_solid(c) {
                body.local_x = (max_x as f32) - body.half_w;
                return;
            }
        }
    }
}

fn resolve_axis_neg_x<Q: SolidTileQuery>(body: &mut KinematicBody, query: &Q) {
    let (min_x, _, min_y, max_y) = body_tile_bounds(body);
    for dy in min_y..=max_y {
        if let Some(c) = body.anchor.checked_add(min_x, dy) {
            if query.is_solid(c) {
                body.local_x = ((min_x + 1) as f32) + body.half_w;
                return;
            }
        }
    }
}

fn resolve_axis_pos_y<Q: SolidTileQuery>(body: &mut KinematicBody, query: &Q) {
    let (min_x, max_x, _, max_y) = body_tile_bounds(body);
    for dx in min_x..=max_x {
        if let Some(c) = body.anchor.checked_add(dx, max_y) {
            if query.is_solid(c) {
                body.local_y = (max_y as f32) - body.half_h;
                return;
            }
        }
    }
}

fn resolve_axis_neg_y<Q: SolidTileQuery>(body: &mut KinematicBody, query: &Q) {
    let (min_x, max_x, min_y, _) = body_tile_bounds(body);
    for dx in min_x..=max_x {
        if let Some(c) = body.anchor.checked_add(dx, min_y) {
            if query.is_solid(c) {
                body.local_y = ((min_y + 1) as f32) + body.half_h;
                return;
            }
        }
    }
}

/// Stable entity handle for deterministic spatial indexing.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct EntityId(pub u32);

#[derive(Debug, Clone, Copy)]
struct SpatialEntry {
    id: EntityId,
    tile: WorldTileCoord,
}

/// Contiguous uniform-grid spatial index with O(1) bucket linking and zero heap allocations
/// during `query_rect` and `find_nearest`.
/// Returned entity IDs are always sorted ascending for deterministic simulation order.
pub struct SpatialGrid {
    cell_size: i64,
    table_len: usize,
    entries: Vec<SpatialEntry>,
    heads: Vec<u32>,
    next: Vec<u32>,
}

impl SpatialGrid {
    const EMPTY: u32 = u32::MAX;
    const MAX_DEDUP_BUCKETS: usize = 64;

    pub fn new(cell_size: i64, table_len: usize, initial_cap: usize) -> Self {
        let len = table_len.max(1).next_power_of_two();
        Self {
            cell_size: cell_size.max(1),
            table_len: len,
            entries: Vec::with_capacity(initial_cap),
            heads: vec![Self::EMPTY; len],
            next: Vec::with_capacity(initial_cap),
        }
    }

    pub fn clear(&mut self) {
        self.entries.clear();
        self.next.clear();
        self.heads.fill(Self::EMPTY);
    }

    pub fn len(&self) -> usize {
        self.entries.len()
    }

    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }

    fn hash_cell(&self, cx: i64, cy: i64) -> usize {
        let h = (cx as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15)
            ^ (cy as u64).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        (h as usize) & (self.table_len - 1)
    }

    pub fn insert(&mut self, id: EntityId, tile: WorldTileCoord) {
        let cx = tile.x.div_euclid(self.cell_size);
        let cy = tile.y.div_euclid(self.cell_size);
        let bucket = self.hash_cell(cx, cy);
        let idx = self.entries.len() as u32;
        self.entries.push(SpatialEntry { id, tile });
        self.next.push(self.heads[bucket]);
        self.heads[bucket] = idx;
    }

    /// Query all entities inside `[min_x..=max_x, min_y..=max_y]` into caller buffer `out`.
    /// Returns the number of matching IDs written (truncated to `out.len()`), sorted deterministically.
    pub fn query_rect(
        &self,
        min_x: i64,
        min_y: i64,
        max_x: i64,
        max_y: i64,
        out: &mut [EntityId],
    ) -> usize {
        if out.is_empty() || min_x > max_x || min_y > max_y || self.entries.is_empty() {
            return 0;
        }
        let min_cx = min_x.div_euclid(self.cell_size);
        let max_cx = max_x.div_euclid(self.cell_size);
        let min_cy = min_y.div_euclid(self.cell_size);
        let max_cy = max_y.div_euclid(self.cell_size);
        let cells_x = (max_cx as i128) - (min_cx as i128) + 1;
        let cells_y = (max_cy as i128) - (min_cy as i128) + 1;
        let total_cells = cells_x.saturating_mul(cells_y);

        let mut count = 0usize;
        if total_cells <= Self::MAX_DEDUP_BUCKETS as i128 && total_cells < self.table_len as i128 {
            let mut visited = [0usize; Self::MAX_DEDUP_BUCKETS];
            let mut vlen = 0usize;
            for cy in min_cy..=max_cy {
                for cx in min_cx..=max_cx {
                    let bucket = self.hash_cell(cx, cy);
                    if visited[..vlen].contains(&bucket) {
                        continue;
                    }
                    visited[vlen] = bucket;
                    vlen += 1;
                    let mut idx = self.heads[bucket];
                    while idx != Self::EMPTY {
                        let entry = self.entries[idx as usize];
                        if entry.tile.x >= min_x
                            && entry.tile.x <= max_x
                            && entry.tile.y >= min_y
                            && entry.tile.y <= max_y
                            && count < out.len()
                        {
                            out[count] = entry.id;
                            count += 1;
                        }
                        idx = self.next[idx as usize];
                    }
                }
            }
        } else {
            for entry in &self.entries {
                if entry.tile.x >= min_x
                    && entry.tile.x <= max_x
                    && entry.tile.y >= min_y
                    && entry.tile.y <= max_y
                    && count < out.len()
                {
                    out[count] = entry.id;
                    count += 1;
                }
            }
        }
        out[..count].sort_unstable();
        count
    }

    /// Check if any indexed entity lies within `tile` radius (inclusive Chebyshev distance).
    pub fn find_nearest(&self, origin: WorldTileCoord, max_radius: i64) -> Option<EntityId> {
        if self.entries.is_empty() {
            return None;
        }
        let r = max_radius.max(0);
        let min_x = origin.x.saturating_sub(r);
        let max_x = origin.x.saturating_add(r);
        let min_y = origin.y.saturating_sub(r);
        let max_y = origin.y.saturating_add(r);
        let min_cx = min_x.div_euclid(self.cell_size);
        let max_cx = max_x.div_euclid(self.cell_size);
        let min_cy = min_y.div_euclid(self.cell_size);
        let max_cy = max_y.div_euclid(self.cell_size);
        let cells_x = (max_cx as i128) - (min_cx as i128) + 1;
        let cells_y = (max_cy as i128) - (min_cy as i128) + 1;
        let total_cells = cells_x.saturating_mul(cells_y);

        let mut best: Option<(i128, EntityId)> = None;
        let mut consider = |entry: SpatialEntry| {
            let dx = (entry.tile.x as i128) - (origin.x as i128);
            let dy = (entry.tile.y as i128) - (origin.y as i128);
            if dx.abs() <= r as i128 && dy.abs() <= r as i128 {
                let dist_sq = dx * dx + dy * dy;
                match best {
                    None => best = Some((dist_sq, entry.id)),
                    Some((bd, bid)) if dist_sq < bd || (dist_sq == bd && entry.id < bid) => {
                        best = Some((dist_sq, entry.id));
                    }
                    _ => {}
                }
            }
        };

        if total_cells <= Self::MAX_DEDUP_BUCKETS as i128 && total_cells < self.table_len as i128 {
            let mut visited = [0usize; Self::MAX_DEDUP_BUCKETS];
            let mut vlen = 0usize;
            for cy in min_cy..=max_cy {
                for cx in min_cx..=max_cx {
                    let bucket = self.hash_cell(cx, cy);
                    if visited[..vlen].contains(&bucket) {
                        continue;
                    }
                    visited[vlen] = bucket;
                    vlen += 1;
                    let mut idx = self.heads[bucket];
                    while idx != Self::EMPTY {
                        consider(self.entries[idx as usize]);
                        idx = self.next[idx as usize];
                    }
                }
            }
        } else {
            for &entry in &self.entries {
                consider(entry);
            }
        }
        best.map(|(_, id)| id)
    }
}
