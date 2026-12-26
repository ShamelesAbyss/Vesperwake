//! KINETICS II — Advanced deterministic 2D physics engine for EIDOLITH v0.4.0 LEVIATHAN.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.
//! Coordinate convention: tile units, `+X` right, `+Y` downward.
//!
//! Features:
//! - Generational `BodyHandle` and packed SoA body storage
//! - Zero-alloc `UniformSpatialHash2D` broadphase (cell size 4 tiles)
//! - `Aabb`, `Circle`, `CapsuleY`, and oriented `Obb` colliders
//! - Sub-stepped CCD (`max_step <= 0.20` tiles) plus exact analytical swept segment-vs-AABB TOI
//! - Sloped terrain (45° and 26.5°), one-way platforms with drop-through support
//! - Moving platforms (`LinearLoop`, `SineOscillator`, `WaypointPath`) with rider carry & safe push
//! - Mass-weighted impulse transfer, Coulomb friction, dedicated knockback channel
//! - Falling objects with sleeping/waking and impact contact emission
//! - Continuous submergence Archimedes buoyancy, linear + quadratic fluid drag, and current push
//! - XPBD `RopeChain2D` constraints with tension fracture
//! - `GrappleConstraint2D` radial pendulum conserving tangential speed + reel + swing pump
//! - Dynamic `HitboxSet2D` (`Hurtbox`, `AttackBox`, `ShieldBox`, `WeakPointBox`)
//! - `EK2V2` deterministic binary save/load codec

/// Generational handle referencing a physics body inside `KineticsWorld2D`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct BodyHandle {
    pub index: u32,
    pub generation: u32,
}

impl BodyHandle {
    pub const INVALID: Self = Self {
        index: u32::MAX,
        generation: 0,
    };
}

/// Supported 2D collision shapes.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Collider2D {
    Aabb { half_w: f32, half_h: f32 },
    Circle { radius: f32 },
    /// Vertical capsule with half-segment height `half_seg` and cap `radius`.
    CapsuleY { half_seg: f32, radius: f32 },
    /// Oriented bounding box defined by half extents and unit orientation `(cos, sin)`.
    Obb {
        half_w: f32,
        half_h: f32,
        cos: f32,
        sin: f32,
    },
}

impl Collider2D {
    pub fn half_extents(self) -> (f32, f32) {
        match self {
            Self::Aabb { half_w, half_h } => (half_w.max(0.02), half_h.max(0.02)),
            Self::Circle { radius } => {
                let r = radius.max(0.02);
                (r, r)
            }
            Self::CapsuleY { half_seg, radius } => {
                let r = radius.max(0.02);
                (r, half_seg.max(0.0) + r)
            }
            Self::Obb {
                half_w,
                half_h,
                cos,
                sin,
            } => {
                let hw = half_w.max(0.02);
                let hh = half_h.max(0.02);
                let c = cos.abs();
                let s = sin.abs();
                (hw * c + hh * s, hw * s + hh * c)
            }
        }
    }

    /// Create an `Obb` rotated by `angle_rad` radians.
    pub fn obb_angle(half_w: f32, half_h: f32, angle_rad: f32) -> Self {
        Self::Obb {
            half_w: half_w.max(0.02),
            half_h: half_h.max(0.02),
            cos: angle_rad.cos(),
            sin: angle_rad.sin(),
        }
    }
}

/// Terrain surface shape per tile cell (`+Y` downward, local coords in `[0, 1]`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum TileSurface2D {
    Empty = 0,
    Solid = 1,
    /// Floor rises from bottom-left `(0, 1)` to top-right `(1, 0)`.
    SlopeUpRight45 = 2,
    /// Floor falls from top-left `(0, 0)` to bottom-right `(1, 1)`.
    SlopeUpLeft45 = 3,
    /// Shallow slope: left `(0, 1)` to right `(1, 0.5)`.
    SlopeUpRightLow26 = 4,
    /// Shallow upper slope: left `(0, 0.5)` to right `(1, 0)`.
    SlopeUpRightHigh26 = 5,
    /// Shallow slope: left `(0, 0.5)` to right `(1, 1)`.
    SlopeUpLeftLow26 = 6,
    /// Shallow upper slope: left `(0, 0)` to right `(1, 0.5)`.
    SlopeUpLeftHigh26 = 7,
    /// One-way platform passable from below or during drop-through.
    OneWayTop = 8,
}

impl TileSurface2D {
    pub const fn is_slope(self) -> bool {
        matches!(
            self,
            Self::SlopeUpRight45
                | Self::SlopeUpLeft45
                | Self::SlopeUpRightLow26
                | Self::SlopeUpRightHigh26
                | Self::SlopeUpLeftLow26
                | Self::SlopeUpLeftHigh26
        )
    }

    /// Surface height measured from the TOP edge of the tile (`0.0` = top, `1.0` = bottom).
    pub fn slope_top_local_y(self, local_x: f32) -> f32 {
        let lx = local_x.clamp(0.0, 1.0);
        match self {
            Self::SlopeUpRight45 => 1.0 - lx,
            Self::SlopeUpLeft45 => lx,
            Self::SlopeUpRightLow26 => 1.0 - 0.5 * lx,
            Self::SlopeUpRightHigh26 => 0.5 - 0.5 * lx,
            Self::SlopeUpLeftLow26 => 0.5 + 0.5 * lx,
            Self::SlopeUpLeftHigh26 => 0.5 * lx,
            Self::OneWayTop | Self::Solid => 0.0,
            Self::Empty => 1.0,
        }
    }
}

/// Fluid properties sampled inside a tile cell.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct FluidSample2D {
    /// Fluid density relative to water (`1.0` = water, `0.8` = oil, `2.6` = lava).
    pub density: f32,
    /// Linear drag coefficient multiplier.
    pub viscosity: f32,
    /// Current velocity pushing bodies (tiles/sec).
    pub flow_x: f32,
    pub flow_y: f32,
    /// Optional explicit world-space Y coordinate of the top fluid surface.
    pub surface_y: f32,
}

impl FluidSample2D {
    pub const fn water() -> Self {
        Self {
            density: 1.0,
            viscosity: 1.0,
            flow_x: 0.0,
            flow_y: 0.0,
            surface_y: f32::NEG_INFINITY,
        }
    }
}

/// Terrain query interface consumed by Kinetics II, Projectiles, Combat, and Ecosystems.
pub trait TerrainQuery2D {
    fn surface(&self, tx: i32, ty: i32) -> TileSurface2D;
    fn friction(&self, _tx: i32, _ty: i32) -> f32 {
        0.82
    }
    fn fluid(&self, _tx: i32, _ty: i32) -> Option<FluidSample2D> {
        None
    }
}

/// Exact analytical swept-ray vs axis-aligned box intersection returning TOI in `[0, 1]`
/// and surface normal `(nx, ny)`.
#[allow(clippy::too_many_arguments)]
pub fn sweep_segment_aabb_toi(
    ox: f32,
    oy: f32,
    dx: f32,
    dy: f32,
    min_x: f32,
    min_y: f32,
    max_x: f32,
    max_y: f32,
) -> Option<(f32, f32, f32)> {
    let mut t_enter = 0.0f32;
    let mut t_exit = 1.0f32;
    let mut hit_nx = 0.0f32;
    let mut hit_ny = 0.0f32;

    if dx.abs() < 1e-8 {
        if ox < min_x || ox > max_x {
            return None;
        }
    } else {
        let inv = 1.0 / dx;
        let mut t1 = (min_x - ox) * inv;
        let mut t2 = (max_x - ox) * inv;
        let mut nx = -1.0f32;
        if t1 > t2 {
            core::mem::swap(&mut t1, &mut t2);
            nx = 1.0;
        }
        if t1 > t_enter {
            t_enter = t1;
            hit_nx = nx;
            hit_ny = 0.0;
        }
        t_exit = t_exit.min(t2);
        if t_enter > t_exit {
            return None;
        }
    }

    if dy.abs() < 1e-8 {
        if oy < min_y || oy > max_y {
            return None;
        }
    } else {
        let inv = 1.0 / dy;
        let mut t1 = (min_y - oy) * inv;
        let mut t2 = (max_y - oy) * inv;
        let mut ny = -1.0f32;
        if t1 > t2 {
            core::mem::swap(&mut t1, &mut t2);
            ny = 1.0;
        }
        if t1 > t_enter {
            t_enter = t1;
            hit_nx = 0.0;
            hit_ny = ny;
        }
        t_exit = t_exit.min(t2);
        if t_enter > t_exit {
            return None;
        }
    }

    if (0.0..=1.0).contains(&t_enter) {
        Some((t_enter, hit_nx, hit_ny))
    } else {
        None
    }
}

/// Exact analytical swept-circle (point swept against expanded AABB) returning TOI in `[0, 1]`.
#[allow(clippy::too_many_arguments)]
pub fn sweep_circle_aabb_toi(
    ox: f32,
    oy: f32,
    dx: f32,
    dy: f32,
    radius: f32,
    min_x: f32,
    min_y: f32,
    max_x: f32,
    max_y: f32,
) -> Option<(f32, f32, f32)> {
    let r = radius.max(0.0);
    sweep_segment_aabb_toi(
        ox,
        oy,
        dx,
        dy,
        min_x - r,
        min_y - r,
        max_x + r,
        max_y + r,
    )
}

/// Zero-allocation uniform spatial hash (linked-bucket flat arrays, cell size configurable).
pub struct UniformSpatialHash2D {
    cell_size: f32,
    inv_cell: f32,
    table_mask: usize,
    heads: Vec<u32>,
    next: Vec<u32>,
    ids: Vec<u32>,
    min_x: Vec<f32>,
    min_y: Vec<f32>,
    max_x: Vec<f32>,
    max_y: Vec<f32>,
}

impl UniformSpatialHash2D {
    const EMPTY: u32 = u32::MAX;

    pub fn new(cell_size: f32, table_len: usize, entry_cap: usize) -> Self {
        let cs = cell_size.max(0.5);
        let len = table_len.max(64).next_power_of_two();
        Self {
            cell_size: cs,
            inv_cell: 1.0 / cs,
            table_mask: len - 1,
            heads: vec![Self::EMPTY; len],
            next: Vec::with_capacity(entry_cap),
            ids: Vec::with_capacity(entry_cap),
            min_x: Vec::with_capacity(entry_cap),
            min_y: Vec::with_capacity(entry_cap),
            max_x: Vec::with_capacity(entry_cap),
            max_y: Vec::with_capacity(entry_cap),
        }
    }

    pub fn cell_size(&self) -> f32 {
        self.cell_size
    }

    pub fn clear(&mut self) {
        self.heads.fill(Self::EMPTY);
        self.next.clear();
        self.ids.clear();
        self.min_x.clear();
        self.min_y.clear();
        self.max_x.clear();
        self.max_y.clear();
    }

    #[inline]
    fn hash_cell(&self, cx: i32, cy: i32) -> usize {
        let h = (cx as u32).wrapping_mul(0x9E37_79B9) ^ (cy as u32).wrapping_mul(0x85EB_CA6B);
        (h as usize) & self.table_mask
    }

    /// Insert an item spanning `[x0..=x1, y0..=y1]` into every overlapping grid cell.
    pub fn insert(&mut self, id: u32, x0: f32, y0: f32, x1: f32, y1: f32) {
        let c0x = (x0 * self.inv_cell).floor() as i32;
        let c1x = (x1 * self.inv_cell).floor() as i32;
        let c0y = (y0 * self.inv_cell).floor() as i32;
        let c1y = (y1 * self.inv_cell).floor() as i32;
        let span_x = c1x.saturating_sub(c0x).min(8);
        let span_y = c1y.saturating_sub(c0y).min(8);
        for dy in 0..=span_y {
            for dx in 0..=span_x {
                let bucket = self.hash_cell(c0x + dx, c0y + dy);
                let idx = self.ids.len() as u32;
                self.ids.push(id);
                self.min_x.push(x0);
                self.min_y.push(y0);
                self.max_x.push(x1);
                self.max_y.push(y1);
                self.next.push(self.heads[bucket]);
                self.heads[bucket] = idx;
            }
        }
    }

    /// Query all unique IDs overlapping `[x0..=x1, y0..=y1]`, sorted deterministically.
    /// Zero heap allocations once `out` has capacity.
    pub fn query_aabb(&self, x0: f32, y0: f32, x1: f32, y1: f32, out: &mut Vec<u32>) {
        out.clear();
        if self.ids.is_empty() || x0 > x1 || y0 > y1 {
            return;
        }
        let c0x = (x0 * self.inv_cell).floor() as i32;
        let c1x = (x1 * self.inv_cell).floor() as i32;
        let c0y = (y0 * self.inv_cell).floor() as i32;
        let c1y = (y1 * self.inv_cell).floor() as i32;
        let cx_span = (c1x as i64 - c0x as i64 + 1).max(0);
        let cy_span = (c1y as i64 - c0y as i64 + 1).max(0);
        if cx_span.saturating_mul(cy_span) > (self.table_mask + 1) as i64 {
            for i in 0..self.ids.len() {
                if self.max_x[i] >= x0
                    && self.min_x[i] <= x1
                    && self.max_y[i] >= y0
                    && self.min_y[i] <= y1
                {
                    out.push(self.ids[i]);
                }
            }
        } else {
            for cy in c0y..=c1y {
                for cx in c0x..=c1x {
                    let mut idx = self.heads[self.hash_cell(cx, cy)];
                    while idx != Self::EMPTY {
                        let i = idx as usize;
                        if self.max_x[i] >= x0
                            && self.min_x[i] <= x1
                            && self.max_y[i] >= y0
                            && self.min_y[i] <= y1
                        {
                            out.push(self.ids[i]);
                        }
                        idx = self.next[i];
                    }
                }
            }
        }
        out.sort_unstable();
        out.dedup();
    }

    /// Query unique IDs whose bounding box overlaps the swept segment `(ox,oy)->(ox+dx,oy+dy)` expanded by `pad`.
    pub fn query_segment(
        &self,
        ox: f32,
        oy: f32,
        dx: f32,
        dy: f32,
        pad: f32,
        out: &mut Vec<u32>,
    ) {
        let p = pad.max(0.0);
        let x0 = ox.min(ox + dx) - p;
        let y0 = oy.min(oy + dy) - p;
        let x1 = ox.max(ox + dx) + p;
        let y1 = oy.max(oy + dy) + p;
        self.query_aabb(x0, y0, x1, y1, out);
    }
}

/// Bit flags controlling body behavior.
pub const BODY_FLAG_STATIC: u32 = 1 << 0;
pub const BODY_FLAG_FALLING_OBJECT: u32 = 1 << 1;
pub const BODY_FLAG_SLEEPING: u32 = 1 << 2;
pub const BODY_FLAG_GRAVITY_ENABLED: u32 = 1 << 3;
pub const BODY_FLAG_IGNORE_ONE_WAY: u32 = 1 << 4;
pub const BODY_FLAG_NO_BODY_COLLIDE: u32 = 1 << 5;
pub const BODY_FLAG_GROUNDED: u32 = 1 << 6;
pub const BODY_FLAG_SUBMERGED: u32 = 1 << 7;
pub const BODY_FLAG_ON_SLOPE: u32 = 1 << 8;
pub const BODY_FLAG_ON_PLATFORM: u32 = 1 << 9;
pub const BODY_FLAG_HIT_WALL: u32 = 1 << 10;
pub const BODY_FLAG_HIT_CEILING: u32 = 1 << 11;

/// Configuration descriptor for creating a body inside `KineticsWorld2D`.
#[derive(Debug, Clone, Copy)]
pub struct BodyDesc2D {
    pub x: f32,
    pub y: f32,
    pub vx: f32,
    pub vy: f32,
    pub collider: Collider2D,
    pub mass: f32,
    pub restitution: f32,
    pub friction: f32,
    pub linear_drag: f32,
    pub gravity_scale: f32,
    pub volume: f32,
    pub flags: u32,
    pub layer_mask: u32,
    pub user_tag: u64,
}

impl BodyDesc2D {
    pub fn dynamic(x: f32, y: f32, collider: Collider2D, mass: f32) -> Self {
        Self {
            x,
            y,
            vx: 0.0,
            vy: 0.0,
            collider,
            mass: mass.max(0.05),
            restitution: 0.1,
            friction: 0.65,
            linear_drag: 0.05,
            gravity_scale: 1.0,
            volume: 1.0,
            flags: BODY_FLAG_GRAVITY_ENABLED,
            layer_mask: 1,
            user_tag: 0,
        }
    }
}

/// Deterministic contact event emitted during stepping.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ContactEvent2D {
    pub body_a: BodyHandle,
    pub body_b: Option<BodyHandle>,
    pub tile_x: i32,
    pub tile_y: i32,
    pub normal_x: f32,
    pub normal_y: f32,
    pub impact_speed: f32,
    pub crushed: bool,
}

/// Motion profile for moving platforms.
#[derive(Debug, Clone)]
pub enum PlatformMotion {
    LinearLoop {
        ax: f32,
        ay: f32,
        bx: f32,
        by: f32,
        speed: f32,
    },
    SineOscillator {
        origin_x: f32,
        origin_y: f32,
        amp_x: f32,
        amp_y: f32,
        freq_rad_s: f32,
        phase: f32,
    },
    WaypointPath {
        points: Vec<(f32, f32)>,
        speed: f32,
    },
}

#[derive(Debug, Clone)]
pub struct MovingPlatform2D {
    pub id: u32,
    pub x: f32,
    pub y: f32,
    pub prev_x: f32,
    pub prev_y: f32,
    pub half_w: f32,
    pub half_h: f32,
    pub one_way: bool,
    pub motion: PlatformMotion,
    pub time_acc: f32,
}

impl MovingPlatform2D {
    pub fn sample_pos(&self, t: f32) -> (f32, f32) {
        match &self.motion {
            PlatformMotion::LinearLoop {
                ax,
                ay,
                bx,
                by,
                speed,
            } => {
                let dx = bx - ax;
                let dy = by - ay;
                let len = (dx * dx + dy * dy).sqrt().max(1e-4);
                let cycle = (t * speed.max(0.01) / len).rem_euclid(2.0);
                let u = if cycle <= 1.0 { cycle } else { 2.0 - cycle };
                (ax + dx * u, ay + dy * u)
            }
            PlatformMotion::SineOscillator {
                origin_x,
                origin_y,
                amp_x,
                amp_y,
                freq_rad_s,
                phase,
            } => {
                let s = (t * freq_rad_s + phase).sin();
                (origin_x + amp_x * s, origin_y + amp_y * s)
            }
            PlatformMotion::WaypointPath { points, speed } => {
                if points.is_empty() {
                    return (self.x, self.y);
                }
                if points.len() == 1 {
                    return points[0];
                }
                let mut total = 0.0f32;
                for i in 0..points.len() {
                    let a = points[i];
                    let b = points[(i + 1) % points.len()];
                    total += ((b.0 - a.0).powi(2) + (b.1 - a.1).powi(2)).sqrt();
                }
                if total < 1e-4 {
                    return points[0];
                }
                let mut rem = (t * speed.max(0.01)).rem_euclid(total);
                for i in 0..points.len() {
                    let a = points[i];
                    let b = points[(i + 1) % points.len()];
                    let seg = ((b.0 - a.0).powi(2) + (b.1 - a.1).powi(2)).sqrt();
                    if rem <= seg || seg < 1e-5 {
                        let u = if seg > 1e-5 { rem / seg } else { 0.0 };
                        return (a.0 + (b.0 - a.0) * u, a.1 + (b.1 - a.1) * u);
                    }
                    rem -= seg;
                }
                points[0]
            }
        }
    }
}

/// Rope node inside an XPBD chain.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct RopeNode2D {
    pub x: f32,
    pub y: f32,
    pub prev_x: f32,
    pub prev_y: f32,
    pub inv_mass: f32,
}

/// XPBD rope / chain constraint supporting slack, tension, and fracture.
#[derive(Debug, Clone)]
pub struct RopeChain2D {
    pub id: u32,
    pub nodes: Vec<RopeNode2D>,
    pub seg_len: f32,
    pub max_tension: f32,
    pub broken: bool,
    pub broken_segment: Option<usize>,
    pub pin_start: Option<(f32, f32)>,
    pub pin_end: Option<(f32, f32)>,
    pub attached_end_body: Option<BodyHandle>,
}

impl RopeChain2D {
    pub fn straight(
        id: u32,
        ax: f32,
        ay: f32,
        bx: f32,
        by: f32,
        segments: usize,
        max_tension: f32,
    ) -> Self {
        let segs = segments.max(1);
        let mut nodes = Vec::with_capacity(segs + 1);
        for i in 0..=segs {
            let u = i as f32 / segs as f32;
            let x = ax + (bx - ax) * u;
            let y = ay + (by - ay) * u;
            nodes.push(RopeNode2D {
                x,
                y,
                prev_x: x,
                prev_y: y,
                inv_mass: if i == 0 { 0.0 } else { 1.0 },
            });
        }
        let seg_len = (((bx - ax).powi(2) + (by - ay).powi(2)).sqrt() / segs as f32).max(0.05);
        Self {
            id,
            nodes,
            seg_len,
            max_tension: max_tension.max(0.1),
            broken: false,
            broken_segment: None,
            pin_start: Some((ax, ay)),
            pin_end: None,
            attached_end_body: None,
        }
    }

    pub fn step(&mut self, dt: f32, gravity_y: f32, iterations: usize) {
        if dt <= 0.0 {
            return;
        }
        let damping = 0.992f32;
        for node in &mut self.nodes {
            if node.inv_mass <= 0.0 {
                continue;
            }
            let vx = (node.x - node.prev_x) * damping;
            let vy = (node.y - node.prev_y) * damping;
            node.prev_x = node.x;
            node.prev_y = node.y;
            node.x += vx;
            node.y += vy + gravity_y * dt * dt;
        }
        let iters = iterations.max(1);
        for _ in 0..iters {
            if let Some((px, py)) = self.pin_start {
                if let Some(n) = self.nodes.first_mut() {
                    n.x = px;
                    n.y = py;
                    n.prev_x = px;
                    n.prev_y = py;
                }
            }
            if let Some((px, py)) = self.pin_end {
                if let Some(n) = self.nodes.last_mut() {
                    n.x = px;
                    n.y = py;
                    n.prev_x = px;
                    n.prev_y = py;
                }
            }
            for i in 0..self.nodes.len().saturating_sub(1) {
                if self.broken && self.broken_segment == Some(i) {
                    continue;
                }
                let a = self.nodes[i];
                let b = self.nodes[i + 1];
                let w_sum = a.inv_mass + b.inv_mass;
                if w_sum <= 1e-8 {
                    continue;
                }
                let dx = b.x - a.x;
                let dy = b.y - a.y;
                let dist = (dx * dx + dy * dy).sqrt().max(1e-6);
                let stretch = dist - self.seg_len;
                if stretch.abs() > self.max_tension {
                    self.broken = true;
                    self.broken_segment = Some(i);
                    continue;
                }
                if stretch > 0.0 {
                    let nx = dx / dist;
                    let ny = dy / dist;
                    let corr = stretch / w_sum;
                    self.nodes[i].x += nx * corr * a.inv_mass;
                    self.nodes[i].y += ny * corr * a.inv_mass;
                    self.nodes[i + 1].x -= nx * corr * b.inv_mass;
                    self.nodes[i + 1].y -= ny * corr * b.inv_mass;
                }
            }
        }
    }
}

/// Grappling-hook radial tether constraint conserving tangential pendulum speed.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct GrappleConstraint2D {
    pub body: BodyHandle,
    pub anchor_x: f32,
    pub anchor_y: f32,
    pub length: f32,
    pub min_length: f32,
    pub max_length: f32,
    pub reel_speed: f32,
    pub swing_pump_accel: f32,
    pub active: bool,
}

impl GrappleConstraint2D {
    pub fn new(body: BodyHandle, anchor_x: f32, anchor_y: f32, length: f32) -> Self {
        let len = length.max(0.5);
        Self {
            body,
            anchor_x,
            anchor_y,
            length: len,
            min_length: 1.0,
            max_length: len.max(24.0),
            reel_speed: 6.5,
            swing_pump_accel: 12.0,
            active: true,
        }
    }
}

/// Dynamic hitbox role.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum HitboxKind {
    Hurtbox = 0,
    AttackBox = 1,
    ShieldBox = 2,
    WeakPointBox = 3,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Hitbox2D {
    pub id: u32,
    pub body: BodyHandle,
    pub kind: HitboxKind,
    pub offset_x: f32,
    pub offset_y: f32,
    pub half_w: f32,
    pub half_h: f32,
    pub damage_scale: f32,
    pub enabled: bool,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct HitboxOverlap2D {
    pub box_a: u32,
    pub box_b: u32,
    pub body_a: BodyHandle,
    pub body_b: BodyHandle,
    pub kind_a: HitboxKind,
    pub kind_b: HitboxKind,
}

/// Collection of dynamic hitboxes/hurtboxes evaluated deterministically against `KineticsWorld2D`.
#[derive(Debug, Default, Clone)]
pub struct HitboxSet2D {
    pub boxes: Vec<Hitbox2D>,
}

impl HitboxSet2D {
    pub fn new() -> Self {
        Self { boxes: Vec::new() }
    }

    pub fn add(&mut self, hb: Hitbox2D) {
        self.boxes.push(hb);
    }

    pub fn world_aabb(world: &KineticsWorld2D, hb: &Hitbox2D) -> Option<(f32, f32, f32, f32)> {
        let (bx, by) = world.position(hb.body)?;
        let cx = bx + hb.offset_x;
        let cy = by + hb.offset_y;
        Some((cx - hb.half_w, cy - hb.half_h, cx + hb.half_w, cy + hb.half_h))
    }

    /// Detect all overlapping enabled hitboxes between distinct bodies (or matching roles).
    pub fn query_overlaps(
        &self,
        world: &KineticsWorld2D,
        out: &mut Vec<HitboxOverlap2D>,
    ) {
        out.clear();
        let n = self.boxes.len();
        for i in 0..n {
            let a = &self.boxes[i];
            if !a.enabled {
                continue;
            }
            let Some((ax0, ay0, ax1, ay1)) = Self::world_aabb(world, a) else {
                continue;
            };
            for b in &self.boxes[(i + 1)..] {
                if !b.enabled || a.body == b.body {
                    continue;
                }
                let Some((bx0, by0, bx1, by1)) = Self::world_aabb(world, b) else {
                    continue;
                };
                if ax0 <= bx1 && ax1 >= bx0 && ay0 <= by1 && ay1 >= by0 {
                    out.push(HitboxOverlap2D {
                        box_a: a.id,
                        box_b: b.id,
                        body_a: a.body,
                        body_b: b.body,
                        kind_a: a.kind,
                        kind_b: b.kind,
                    });
                }
            }
        }
    }
}

/// Global world physics constants.
#[derive(Debug, Clone, Copy)]
pub struct KineticsConfig2D {
    pub gravity_y: f32,
    pub max_substep_disp: f32,
    pub max_substeps: u32,
    pub sleep_speed_threshold: f32,
    pub sleep_ticks_required: u16,
    pub knockback_decay: f32,
    pub spatial_cell_size: f32,
}

impl Default for KineticsConfig2D {
    fn default() -> Self {
        Self {
            gravity_y: 34.0,
            max_substep_disp: 0.20,
            max_substeps: 64,
            sleep_speed_threshold: 0.08,
            sleep_ticks_required: 24,
            knockback_decay: 0.86,
            spatial_cell_size: 4.0,
        }
    }
}

/// Packed SoA deterministic 2D physics world.
pub struct KineticsWorld2D {
    pub config: KineticsConfig2D,
    alive: Vec<bool>,
    generations: Vec<u32>,
    free_list: Vec<u32>,

    x: Vec<f32>,
    y: Vec<f32>,
    vx: Vec<f32>,
    vy: Vec<f32>,
    kb_vx: Vec<f32>,
    kb_vy: Vec<f32>,
    colliders: Vec<Collider2D>,
    inv_mass: Vec<f32>,
    restitution: Vec<f32>,
    friction: Vec<f32>,
    linear_drag: Vec<f32>,
    gravity_scale: Vec<f32>,
    volume: Vec<f32>,
    submerged_frac: Vec<f32>,
    flags: Vec<u32>,
    layer_mask: Vec<u32>,
    drop_through_ticks: Vec<u8>,
    sleep_ticks: Vec<u16>,
    user_tag: Vec<u64>,

    pub platforms: Vec<MovingPlatform2D>,
    pub ropes: Vec<RopeChain2D>,
    pub grapples: Vec<GrappleConstraint2D>,
    pub hitboxes: HitboxSet2D,
    pub broadphase: UniformSpatialHash2D,
    pub contacts: Vec<ContactEvent2D>,
    query_scratch: Vec<u32>,
}

impl KineticsWorld2D {
    pub fn new(config: KineticsConfig2D, capacity: usize) -> Self {
        let cap = capacity.max(16);
        Self {
            config,
            alive: Vec::with_capacity(cap),
            generations: Vec::with_capacity(cap),
            free_list: Vec::new(),
            x: Vec::with_capacity(cap),
            y: Vec::with_capacity(cap),
            vx: Vec::with_capacity(cap),
            vy: Vec::with_capacity(cap),
            kb_vx: Vec::with_capacity(cap),
            kb_vy: Vec::with_capacity(cap),
            colliders: Vec::with_capacity(cap),
            inv_mass: Vec::with_capacity(cap),
            restitution: Vec::with_capacity(cap),
            friction: Vec::with_capacity(cap),
            linear_drag: Vec::with_capacity(cap),
            gravity_scale: Vec::with_capacity(cap),
            volume: Vec::with_capacity(cap),
            submerged_frac: Vec::with_capacity(cap),
            flags: Vec::with_capacity(cap),
            layer_mask: Vec::with_capacity(cap),
            drop_through_ticks: Vec::with_capacity(cap),
            sleep_ticks: Vec::with_capacity(cap),
            user_tag: Vec::with_capacity(cap),
            platforms: Vec::new(),
            ropes: Vec::new(),
            grapples: Vec::new(),
            hitboxes: HitboxSet2D::new(),
            broadphase: UniformSpatialHash2D::new(
                config.spatial_cell_size,
                (cap * 2).next_power_of_two().max(256),
                cap * 2,
            ),
            contacts: Vec::with_capacity(128),
            query_scratch: Vec::with_capacity(64),
        }
    }

    pub fn spawn(&mut self, desc: BodyDesc2D) -> BodyHandle {
        let inv_m = if (desc.flags & BODY_FLAG_STATIC) != 0 || desc.mass <= 0.0 {
            0.0
        } else {
            1.0 / desc.mass.max(0.05)
        };
        if let Some(idx) = self.free_list.pop() {
            let i = idx as usize;
            let gen = self.generations[i].wrapping_add(1).max(1);
            self.generations[i] = gen;
            self.alive[i] = true;
            self.x[i] = desc.x;
            self.y[i] = desc.y;
            self.vx[i] = desc.vx;
            self.vy[i] = desc.vy;
            self.kb_vx[i] = 0.0;
            self.kb_vy[i] = 0.0;
            self.colliders[i] = desc.collider;
            self.inv_mass[i] = inv_m;
            self.restitution[i] = desc.restitution.clamp(0.0, 1.0);
            self.friction[i] = desc.friction.clamp(0.0, 1.5);
            self.linear_drag[i] = desc.linear_drag.max(0.0);
            self.gravity_scale[i] = desc.gravity_scale;
            self.volume[i] = desc.volume.max(0.0);
            self.submerged_frac[i] = 0.0;
            self.flags[i] = desc.flags;
            self.layer_mask[i] = desc.layer_mask;
            self.drop_through_ticks[i] = 0;
            self.sleep_ticks[i] = 0;
            self.user_tag[i] = desc.user_tag;
            return BodyHandle {
                index: idx,
                generation: gen,
            };
        }
        let idx = self.alive.len() as u32;
        self.alive.push(true);
        self.generations.push(1);
        self.x.push(desc.x);
        self.y.push(desc.y);
        self.vx.push(desc.vx);
        self.vy.push(desc.vy);
        self.kb_vx.push(0.0);
        self.kb_vy.push(0.0);
        self.colliders.push(desc.collider);
        self.inv_mass.push(inv_m);
        self.restitution.push(desc.restitution.clamp(0.0, 1.0));
        self.friction.push(desc.friction.clamp(0.0, 1.5));
        self.linear_drag.push(desc.linear_drag.max(0.0));
        self.gravity_scale.push(desc.gravity_scale);
        self.volume.push(desc.volume.max(0.0));
        self.submerged_frac.push(0.0);
        self.flags.push(desc.flags);
        self.layer_mask.push(desc.layer_mask);
        self.drop_through_ticks.push(0);
        self.sleep_ticks.push(0);
        self.user_tag.push(desc.user_tag);
        BodyHandle {
            index: idx,
            generation: 1,
        }
    }

    pub fn despawn(&mut self, handle: BodyHandle) -> bool {
        let Some(i) = self.slot(handle) else {
            return false;
        };
        self.alive[i] = false;
        self.free_list.push(handle.index);
        true
    }

    #[inline]
    fn slot(&self, handle: BodyHandle) -> Option<usize> {
        let i = handle.index as usize;
        if i < self.alive.len() && self.alive[i] && self.generations[i] == handle.generation {
            Some(i)
        } else {
            None
        }
    }

    #[inline]
    fn handle_at(&self, i: usize) -> BodyHandle {
        BodyHandle {
            index: i as u32,
            generation: self.generations[i],
        }
    }

    pub fn body_count(&self) -> usize {
        self.alive.len().saturating_sub(self.free_list.len())
    }

    pub fn position(&self, h: BodyHandle) -> Option<(f32, f32)> {
        let i = self.slot(h)?;
        Some((self.x[i], self.y[i]))
    }

    pub fn velocity(&self, h: BodyHandle) -> Option<(f32, f32)> {
        let i = self.slot(h)?;
        Some((self.vx[i], self.vy[i]))
    }

    pub fn knockback_velocity(&self, h: BodyHandle) -> Option<(f32, f32)> {
        let i = self.slot(h)?;
        Some((self.kb_vx[i], self.kb_vy[i]))
    }

    pub fn flags(&self, h: BodyHandle) -> Option<u32> {
        let i = self.slot(h)?;
        Some(self.flags[i])
    }

    pub fn submerged_fraction(&self, h: BodyHandle) -> Option<f32> {
        let i = self.slot(h)?;
        Some(self.submerged_frac[i])
    }

    pub fn set_velocity(&mut self, h: BodyHandle, vx: f32, vy: f32) {
        if let Some(i) = self.slot(h) {
            self.vx[i] = vx;
            self.vy[i] = vy;
            self.flags[i] &= !BODY_FLAG_SLEEPING;
            self.sleep_ticks[i] = 0;
        }
    }

    pub fn apply_impulse(&mut self, h: BodyHandle, ix: f32, iy: f32) {
        if let Some(i) = self.slot(h) {
            let im = self.inv_mass[i];
            if im > 0.0 {
                self.vx[i] += ix * im;
                self.vy[i] += iy * im;
                self.flags[i] &= !BODY_FLAG_SLEEPING;
                self.sleep_ticks[i] = 0;
            }
        }
    }

    /// Apply dedicated knockback impulse separate from locomotion velocity.
    pub fn apply_knockback(&mut self, h: BodyHandle, kx: f32, ky: f32) {
        if let Some(i) = self.slot(h) {
            let im = self.inv_mass[i];
            if im > 0.0 {
                self.kb_vx[i] += kx * im;
                self.kb_vy[i] += ky * im;
                if ky < 0.0 {
                    self.flags[i] &= !BODY_FLAG_GROUNDED;
                }
                self.flags[i] &= !BODY_FLAG_SLEEPING;
                self.sleep_ticks[i] = 0;
            }
        }
    }

    pub fn trigger_drop_through(&mut self, h: BodyHandle, ticks: u8) {
        if let Some(i) = self.slot(h) {
            self.drop_through_ticks[i] = self.drop_through_ticks[i].max(ticks);
            self.flags[i] &= !BODY_FLAG_GROUNDED;
        }
    }

    pub fn is_sleeping(&self, h: BodyHandle) -> bool {
        self.slot(h)
            .map(|i| (self.flags[i] & BODY_FLAG_SLEEPING) != 0)
            .unwrap_or(false)
    }

    pub fn wake_near(&mut self, wx: f32, wy: f32, radius: f32) -> usize {
        let r2 = radius * radius;
        let mut count = 0usize;
        for i in 0..self.alive.len() {
            if !self.alive[i] || (self.flags[i] & BODY_FLAG_SLEEPING) == 0 {
                continue;
            }
            let dx = self.x[i] - wx;
            let dy = self.y[i] - wy;
            if dx * dx + dy * dy <= r2 {
                self.flags[i] &= !(BODY_FLAG_SLEEPING | BODY_FLAG_GROUNDED);
                self.sleep_ticks[i] = 0;
                count += 1;
            }
        }
        count
    }

    /// Update grapple reeling & directional swing pumping before `step`.
    pub fn control_grapple(&mut self, body: BodyHandle, reel_input: f32, pump_x: f32, dt: f32) {
        let slot_idx = self.slot(body);
        for g in &mut self.grapples {
            if !g.active || g.body != body {
                continue;
            }
            g.length = (g.length + reel_input * g.reel_speed * dt)
                .clamp(g.min_length, g.max_length);
            if pump_x.abs() > 0.01 {
                if let Some(i) = slot_idx {
                    let rx = self.x[i] - g.anchor_x;
                    let ry = self.y[i] - g.anchor_y;
                    let dist = (rx * rx + ry * ry).sqrt().max(1e-4);
                    // Tangent vector pointing toward +X along lower arc
                    let mut tx = -ry / dist;
                    let mut ty = rx / dist;
                    if tx < 0.0 {
                        tx = -tx;
                        ty = -ty;
                    }
                    let push = pump_x.clamp(-1.0, 1.0) * g.swing_pump_accel * dt;
                    self.vx[i] += tx * push;
                    self.vy[i] += ty * push;
                }
            }
        }
    }

    /// Advance the entire world by one fixed timestep `dt` seconds.
    pub fn step<T: TerrainQuery2D>(&mut self, dt: f32, terrain: &T) {
        let clamped_dt = dt.clamp(0.0, 0.05);
        if clamped_dt <= 0.0 {
            return;
        }
        self.contacts.clear();

        // 1. Advance moving platforms and track delta.
        for p in &mut self.platforms {
            p.prev_x = p.x;
            p.prev_y = p.y;
            p.time_acc += clamped_dt;
            let (nx, ny) = p.sample_pos(p.time_acc);
            p.x = nx;
            p.y = ny;
        }

        // 2. Integrate forces, buoyancy, drag, knockback, and swept terrain CCD per body.
        let n = self.alive.len();
        let max_step = self.config.max_substep_disp.clamp(0.05, 0.20);
        let kb_decay = self.config.knockback_decay.clamp(0.0, 1.0);

        for i in 0..n {
            if !self.alive[i] || (self.flags[i] & BODY_FLAG_STATIC) != 0 {
                continue;
            }
            if self.drop_through_ticks[i] > 0 {
                self.drop_through_ticks[i] -= 1;
            }
            let sleeping = (self.flags[i] & BODY_FLAG_SLEEPING) != 0;
            if sleeping {
                continue;
            }

            let (hw, hh) = self.colliders[i].half_extents();
            let was_grounded = (self.flags[i] & BODY_FLAG_GROUNDED) != 0;

            // Carry riders standing on moving platforms before sweeping self.
            let mut on_platform = false;
            for p in &self.platforms {
                let pdx = p.x - p.prev_x;
                let pdy = p.y - p.prev_y;
                if was_grounded {
                    let prev_top = p.prev_y - p.half_h;
                    let foot_y = self.y[i] + hh;
                    let horiz = self.x[i] + hw > p.prev_x - p.half_w
                        && self.x[i] - hw < p.prev_x + p.half_w;
                    if horiz && (foot_y - prev_top).abs() <= 0.14 {
                        self.x[i] += pdx;
                        self.y[i] += pdy;
                        on_platform = true;
                        break;
                    }
                }
            }

            // Buoyancy & continuous fluid submergence fraction.
            let sub = self.compute_submergence(i, terrain);
            self.submerged_frac[i] = sub;
            let in_fluid = sub > 0.01;
            if in_fluid {
                self.flags[i] |= BODY_FLAG_SUBMERGED;
            } else {
                self.flags[i] &= !BODY_FLAG_SUBMERGED;
            }

            if (self.flags[i] & BODY_FLAG_GRAVITY_ENABLED) != 0 {
                self.vy[i] += self.config.gravity_y * self.gravity_scale[i] * clamped_dt;
            }

            if in_fluid {
                let tx = self.x[i].floor() as i32;
                let ty = (self.y[i] + hh * 0.5).floor() as i32;
                if let Some(fluid) = terrain
                    .fluid(tx, ty)
                    .or_else(|| terrain.fluid(tx, self.y[i].floor() as i32))
                {
                    let inv_m = self.inv_mass[i];
                    let upward = self.config.gravity_y
                        * fluid.density
                        * self.volume[i]
                        * sub
                        * inv_m
                        * clamped_dt;
                    self.vy[i] -= upward;
                    let rvx = self.vx[i] - fluid.flow_x;
                    let rvy = self.vy[i] - fluid.flow_y;
                    let drag_lin = fluid.viscosity * sub * 2.4;
                    let drag_quad = fluid.viscosity * sub * 0.18;
                    let speed = (rvx * rvx + rvy * rvy).sqrt();
                    let factor = ((drag_lin + drag_quad * speed) * clamped_dt).clamp(0.0, 0.85);
                    self.vx[i] -= rvx * factor;
                    self.vy[i] -= rvy * factor;
                }
            } else if self.linear_drag[i] > 0.0 {
                let d = (1.0 - self.linear_drag[i] * clamped_dt).clamp(0.0, 1.0);
                self.vx[i] *= d;
                self.vy[i] *= d;
            }

            // Combine locomotion and knockback displacement.
            let total_vx = self.vx[i] + self.kb_vx[i];
            let total_vy = self.vy[i] + self.kb_vy[i];
            let dx = total_vx * clamped_dt;
            let dy = total_vy * clamped_dt;
            let max_axis = dx.abs().max(dy.abs());
            let substeps = ((max_axis / max_step).ceil() as u32)
                .clamp(1, self.config.max_substeps.max(1));
            let sdx = dx / substeps as f32;
            let sdy = dy / substeps as f32;
            let sdt = clamped_dt / substeps as f32;

            self.flags[i] &=
                !(BODY_FLAG_GROUNDED | BODY_FLAG_ON_SLOPE | BODY_FLAG_HIT_WALL | BODY_FLAG_HIT_CEILING);
            if on_platform {
                self.flags[i] |= BODY_FLAG_ON_PLATFORM;
            } else {
                self.flags[i] &= !BODY_FLAG_ON_PLATFORM;
            }

            let ignore_one_way =
                (self.flags[i] & BODY_FLAG_IGNORE_ONE_WAY) != 0 || self.drop_through_ticks[i] > 0;
            let handle = self.handle_at(i);

            for _ in 0..substeps {
                let prev_y = self.y[i];
                // Horizontal step
                self.x[i] += sdx;
                if self.resolve_terrain_x(i, sdx, hw, hh, terrain, handle) {
                    self.flags[i] |= BODY_FLAG_HIT_WALL;
                }
                // Vertical step + slope support
                self.y[i] += sdy;
                self.resolve_terrain_y(i, prev_y, sdy, sdt, hw, hh, ignore_one_way, terrain, handle);
            }

            // Moving platform solid/one-way collision pushout
            for p in &self.platforms {
                let p_min_x = p.x - p.half_w;
                let p_max_x = p.x + p.half_w;
                let p_min_y = p.y - p.half_h;
                let p_max_y = p.y + p.half_h;
                let overlap_x = (hw + p.half_w) - (self.x[i] - p.x).abs();
                let overlap_y = (hh + p.half_h) - (self.y[i] - p.y).abs();
                if overlap_x > 0.0 && overlap_y > 0.0 {
                    if p.one_way {
                        if !ignore_one_way
                            && self.vy[i] >= -0.05
                            && (self.y[i] + hh - p_min_y) <= (p.half_h.max(0.35) + 0.25)
                        {
                            self.y[i] = p_min_y - hh;
                            self.vy[i] = self.vy[i].min(0.0);
                            self.flags[i] |= BODY_FLAG_GROUNDED | BODY_FLAG_ON_PLATFORM;
                        }
                    } else if overlap_y <= overlap_x {
                        if self.y[i] < p.y {
                            self.y[i] = p_min_y - hh;
                            self.vy[i] = self.vy[i].min(0.0);
                            self.flags[i] |= BODY_FLAG_GROUNDED | BODY_FLAG_ON_PLATFORM;
                        } else {
                            self.y[i] = p_max_y + hh;
                            self.vy[i] = self.vy[i].max(0.0);
                            self.flags[i] |= BODY_FLAG_HIT_CEILING;
                        }
                    } else {
                        let sign = if self.x[i] < p.x { -1.0 } else { 1.0 };
                        let pushed_x = if sign < 0.0 {
                            p_min_x - hw
                        } else {
                            p_max_x + hw
                        };
                        self.x[i] = pushed_x;
                        // Check if lateral push embedded rider into solid terrain (crush guard)
                        let tx = (self.x[i] + sign * (hw - 0.01)).floor() as i32;
                        let ty = self.y[i].floor() as i32;
                        if terrain.surface(tx, ty) == TileSurface2D::Solid {
                            let crush_x = if sign < 0.0 {
                                (tx + 1) as f32 + hw
                            } else {
                                tx as f32 - hw
                            };
                            self.x[i] = crush_x;
                            self.contacts.push(ContactEvent2D {
                                body_a: handle,
                                body_b: None,
                                tile_x: tx,
                                tile_y: ty,
                                normal_x: -sign,
                                normal_y: 0.0,
                                impact_speed: (p.x - p.prev_x).abs() / clamped_dt.max(1e-4),
                                crushed: true,
                            });
                        }
                    }
                }
            }

            // Decay dedicated knockback channel.
            self.kb_vx[i] *= kb_decay;
            self.kb_vy[i] *= kb_decay;
            if self.kb_vx[i].abs() < 0.02 {
                self.kb_vx[i] = 0.0;
            }
            if self.kb_vy[i].abs() < 0.02 {
                self.kb_vy[i] = 0.0;
            }
        }

        // 3. Enforce grapple pendulum radial tether (conserves tangential speed!).
        for g in &self.grapples {
            if !g.active {
                continue;
            }
            let Some(i) = self.slot(g.body) else {
                continue;
            };
            let rx = self.x[i] - g.anchor_x;
            let ry = self.y[i] - g.anchor_y;
            let dist = (rx * rx + ry * ry).sqrt();
            if dist > g.length && dist > 1e-5 {
                let nx = rx / dist;
                let ny = ry / dist;
                self.x[i] = g.anchor_x + nx * g.length;
                self.y[i] = g.anchor_y + ny * g.length;
                let radial_v = self.vx[i] * nx + self.vy[i] * ny;
                if radial_v > 0.0 {
                    // Remove only outward radial component; tangential speed stays intact.
                    self.vx[i] -= nx * radial_v;
                    self.vy[i] -= ny * radial_v;
                }
            }
        }

        // 4. Advance rope chains.
        let grav_y = self.config.gravity_y * 0.65;
        for ri in 0..self.ropes.len() {
            if let Some(h) = self.ropes[ri].attached_end_body {
                if let Some(i) = self.slot(h) {
                    self.ropes[ri].pin_end = Some((self.x[i], self.y[i]));
                }
            }
            self.ropes[ri].step(clamped_dt, grav_y, 6);
        }

        // 5. Rebuild spatial hash and run mass-weighted body-body impulse solver.
        self.broadphase.clear();
        for i in 0..n {
            if !self.alive[i] || (self.flags[i] & BODY_FLAG_NO_BODY_COLLIDE) != 0 {
                continue;
            }
            let (hw, hh) = self.colliders[i].half_extents();
            self.broadphase
                .insert(i as u32, self.x[i] - hw, self.y[i] - hh, self.x[i] + hw, self.y[i] + hh);
        }

        for i in 0..n {
            if !self.alive[i] || (self.flags[i] & BODY_FLAG_NO_BODY_COLLIDE) != 0 {
                continue;
            }
            let (hwi, hhi) = self.colliders[i].half_extents();
            let xi = self.x[i];
            let yi = self.y[i];
            self.broadphase
                .query_aabb(xi - hwi, yi - hhi, xi + hwi, yi + hhi, &mut self.query_scratch);
            for k in 0..self.query_scratch.len() {
                let j = self.query_scratch[k] as usize;
                if j <= i || !self.alive[j] {
                    continue;
                }
                if (self.layer_mask[i] & self.layer_mask[j]) == 0 {
                    continue;
                }
                self.solve_pair_impulse(i, j);
            }
        }

        // 6. Sleep resting falling objects.
        for i in 0..n {
            if !self.alive[i] || (self.flags[i] & BODY_FLAG_FALLING_OBJECT) == 0 {
                continue;
            }
            let spd2 = self.vx[i] * self.vx[i] + self.vy[i] * self.vy[i];
            let thresh = self.config.sleep_speed_threshold;
            let grounded = (self.flags[i] & BODY_FLAG_GROUNDED) != 0;
            if grounded && spd2 <= thresh * thresh && self.kb_vx[i] == 0.0 && self.kb_vy[i] == 0.0 {
                self.sleep_ticks[i] = self.sleep_ticks[i].saturating_add(1);
                if self.sleep_ticks[i] >= self.config.sleep_ticks_required {
                    self.vx[i] = 0.0;
                    self.vy[i] = 0.0;
                    self.flags[i] |= BODY_FLAG_SLEEPING;
                }
            } else {
                self.sleep_ticks[i] = 0;
            }
        }
    }

    fn compute_submergence<T: TerrainQuery2D>(&self, i: usize, terrain: &T) -> f32 {
        let (_, hh) = self.colliders[i].half_extents();
        let top = self.y[i] - hh;
        let bot = self.y[i] + hh;
        let height = (bot - top).max(0.02);
        let tx = self.x[i].floor() as i32;
        let ty_top = top.floor() as i32;
        let ty_bot = (bot - 0.001).floor() as i32;
        let mut submerged = 0.0f32;
        for ty in ty_top..=ty_bot {
            if let Some(fluid) = terrain.fluid(tx, ty) {
                let cell_top = (ty as f32).max(fluid.surface_y);
                let cell_bot = (ty + 1) as f32;
                let o0 = top.max(cell_top);
                let o1 = bot.min(cell_bot);
                if o1 > o0 {
                    submerged += o1 - o0;
                }
            }
        }
        (submerged / height).clamp(0.0, 1.0)
    }

    fn resolve_terrain_x<T: TerrainQuery2D>(
        &mut self,
        i: usize,
        sdx: f32,
        hw: f32,
        hh: f32,
        terrain: &T,
        handle: BodyHandle,
    ) -> bool {
        if sdx.abs() < 1e-7 {
            return false;
        }
        let edge_x = if sdx > 0.0 {
            (self.x[i] + hw - 0.001).floor() as i32
        } else {
            (self.x[i] - hw + 0.001).floor() as i32
        };
        let top_y = (self.y[i] - hh + 0.06).floor() as i32;
        let bot_y = (self.y[i] + hh - 0.06).floor() as i32;
        for ty in top_y..=bot_y {
            let s = terrain.surface(edge_x, ty);
            if s == TileSurface2D::Solid {
                let speed = self.vx[i].abs();
                let normal_x = if sdx > 0.0 { -1.0 } else { 1.0 };
                self.x[i] = if sdx > 0.0 {
                    edge_x as f32 - hw
                } else {
                    (edge_x + 1) as f32 + hw
                };
                if speed > 1.0 {
                    self.contacts.push(ContactEvent2D {
                        body_a: handle,
                        body_b: None,
                        tile_x: edge_x,
                        tile_y: ty,
                        normal_x,
                        normal_y: 0.0,
                        impact_speed: speed,
                        crushed: false,
                    });
                }
                let bounce = -self.vx[i] * self.restitution[i];
                self.vx[i] = if bounce.abs() < 0.08 { 0.0 } else { bounce };
                return true;
            }
        }
        false
    }

    #[allow(clippy::too_many_arguments)]
    fn resolve_terrain_y<T: TerrainQuery2D>(
        &mut self,
        i: usize,
        prev_y: f32,
        sdy: f32,
        sdt: f32,
        hw: f32,
        hh: f32,
        ignore_one_way: bool,
        terrain: &T,
        handle: BodyHandle,
    ) {
        let left_x = (self.x[i] - hw + 0.05).floor() as i32;
        let right_x = (self.x[i] + hw - 0.05).floor() as i32;

        // First test slope surface directly beneath center X (allows smooth walk up/down).
        let cx = self.x[i].floor() as i32;
        let foot_y = self.y[i] + hh;
        let foot_ty = (foot_y - 0.001).floor() as i32;
        let center_lx = self.x[i] - cx as f32;
        for probe_ty in [foot_ty, foot_ty + 1] {
            let surf = terrain.surface(cx, probe_ty);
            if surf.is_slope() {
                let slope_y = probe_ty as f32 + surf.slope_top_local_y(center_lx);
                if foot_y >= slope_y - 0.02 && (prev_y + hh) <= slope_y + 0.45 && self.vy[i] >= -0.05
                {
                    let speed = self.vy[i].abs();
                    self.y[i] = slope_y - hh;
                    self.flags[i] |= BODY_FLAG_GROUNDED | BODY_FLAG_ON_SLOPE;
                    if speed > 1.2 {
                        self.contacts.push(ContactEvent2D {
                            body_a: handle,
                            body_b: None,
                            tile_x: cx,
                            tile_y: probe_ty,
                            normal_x: 0.0,
                            normal_y: -1.0,
                            impact_speed: speed,
                            crushed: false,
                        });
                    }
                    self.vy[i] = 0.0;
                    let fric = (1.0 - self.friction[i] * terrain.friction(cx, probe_ty) * 5.0 * sdt)
                        .clamp(0.0, 1.0);
                    self.vx[i] *= fric;
                    return;
                }
            }
        }

        if sdy >= 0.0 {
            let edge_y = (self.y[i] + hh - 0.001).floor() as i32;
            let prev_foot = prev_y + hh;
            for tx in left_x..=right_x {
                let s = terrain.surface(tx, edge_y);
                let hit_solid = s == TileSurface2D::Solid;
                let hit_one_way = s == TileSurface2D::OneWayTop
                    && !ignore_one_way
                    && prev_foot <= edge_y as f32 + 0.06;
                if hit_solid || hit_one_way {
                    let speed = self.vy[i].abs();
                    self.y[i] = edge_y as f32 - hh;
                    self.flags[i] |= BODY_FLAG_GROUNDED;
                    if speed > 1.2 {
                        self.contacts.push(ContactEvent2D {
                            body_a: handle,
                            body_b: None,
                            tile_x: tx,
                            tile_y: edge_y,
                            normal_x: 0.0,
                            normal_y: -1.0,
                            impact_speed: speed,
                            crushed: false,
                        });
                    }
                    let bounce = -self.vy[i] * self.restitution[i];
                    self.vy[i] = if bounce.abs() < 0.25 { 0.0 } else { bounce };
                    let fric = (1.0 - self.friction[i] * terrain.friction(tx, edge_y) * 5.0 * sdt)
                        .clamp(0.0, 1.0);
                    self.vx[i] *= fric;
                    return;
                }
            }
        } else {
            let edge_y = (self.y[i] - hh + 0.001).floor() as i32;
            for tx in left_x..=right_x {
                if terrain.surface(tx, edge_y) == TileSurface2D::Solid {
                    let speed = self.vy[i].abs();
                    self.y[i] = (edge_y + 1) as f32 + hh;
                    self.flags[i] |= BODY_FLAG_HIT_CEILING;
                    if speed > 1.2 {
                        self.contacts.push(ContactEvent2D {
                            body_a: handle,
                            body_b: None,
                            tile_x: tx,
                            tile_y: edge_y,
                            normal_x: 0.0,
                            normal_y: 1.0,
                            impact_speed: speed,
                            crushed: false,
                        });
                    }
                    let bounce = -self.vy[i] * self.restitution[i];
                    self.vy[i] = if bounce.abs() < 0.12 { 0.0 } else { bounce };
                    return;
                }
            }
        }
    }

    fn solve_pair_impulse(&mut self, i: usize, j: usize) {
        let im_a = self.inv_mass[i];
        let im_b = self.inv_mass[j];
        let im_sum = im_a + im_b;
        if im_sum <= 1e-8 {
            return;
        }
        let (nx, ny, pen) = match pair_mtv(
            self.x[i],
            self.y[i],
            self.colliders[i],
            self.x[j],
            self.y[j],
            self.colliders[j],
        ) {
            Some(v) => v,
            None => return,
        };
        if pen <= 0.0 {
            return;
        }
        // Position correction weighted by inverse mass.
        let corr = pen / im_sum;
        self.x[i] -= nx * corr * im_a;
        self.y[i] -= ny * corr * im_a;
        self.x[j] += nx * corr * im_b;
        self.y[j] += ny * corr * im_b;

        let rvx = self.vx[j] - self.vx[i];
        let rvy = self.vy[j] - self.vy[i];
        let vn = rvx * nx + rvy * ny;
        if vn > 0.0 {
            return;
        }
        let e = self.restitution[i].min(self.restitution[j]);
        let j_norm = -(1.0 + e) * vn / im_sum;
        let ix = j_norm * nx;
        let iy = j_norm * ny;
        self.vx[i] -= ix * im_a;
        self.vy[i] -= iy * im_a;
        self.vx[j] += ix * im_b;
        self.vy[j] += iy * im_b;

        // Coulomb friction along tangent.
        let tx = -ny;
        let ty = nx;
        let vt = rvx * tx + rvy * ty;
        let mu = (self.friction[i] * self.friction[j]).sqrt();
        let jt = (-vt / im_sum).clamp(-j_norm * mu, j_norm * mu);
        self.vx[i] -= jt * tx * im_a;
        self.vy[i] -= jt * ty * im_a;
        self.vx[j] += jt * tx * im_b;
        self.vy[j] += jt * ty * im_b;

        if ny > 0.7 {
            self.flags[i] |= BODY_FLAG_GROUNDED;
        } else if ny < -0.7 {
            self.flags[j] |= BODY_FLAG_GROUNDED;
        }

        if vn.abs() > 0.5 {
            self.flags[i] &= !BODY_FLAG_SLEEPING;
            self.flags[j] &= !BODY_FLAG_SLEEPING;
            self.contacts.push(ContactEvent2D {
                body_a: self.handle_at(i),
                body_b: Some(self.handle_at(j)),
                tile_x: ((self.x[i] + self.x[j]) * 0.5).floor() as i32,
                tile_y: ((self.y[i] + self.y[j]) * 0.5).floor() as i32,
                normal_x: nx,
                normal_y: ny,
                impact_speed: vn.abs(),
                crushed: false,
            });
        }
    }

    /// Encode dynamic world state (`EK2V2` v1).
    pub fn save_bytes(&self) -> Vec<u8> {
        let count = self.alive.len();
        let mut out = Vec::with_capacity(20 + count * 76);
        out.extend_from_slice(b"EK2V");
        out.extend_from_slice(&2u32.to_le_bytes());
        out.extend_from_slice(&(count as u32).to_le_bytes());
        out.extend_from_slice(&(self.grapples.len() as u32).to_le_bytes());
        out.extend_from_slice(&(self.ropes.len() as u32).to_le_bytes());

        for i in 0..count {
            out.push(u8::from(self.alive[i]));
            out.extend_from_slice(&self.generations[i].to_le_bytes());
            out.extend_from_slice(&self.x[i].to_le_bytes());
            out.extend_from_slice(&self.y[i].to_le_bytes());
            out.extend_from_slice(&self.vx[i].to_le_bytes());
            out.extend_from_slice(&self.vy[i].to_le_bytes());
            out.extend_from_slice(&self.kb_vx[i].to_le_bytes());
            out.extend_from_slice(&self.kb_vy[i].to_le_bytes());
            match self.colliders[i] {
                Collider2D::Aabb { half_w, half_h } => {
                    out.push(0);
                    out.extend_from_slice(&half_w.to_le_bytes());
                    out.extend_from_slice(&half_h.to_le_bytes());
                    out.extend_from_slice(&0.0f32.to_le_bytes());
                    out.extend_from_slice(&0.0f32.to_le_bytes());
                }
                Collider2D::Circle { radius } => {
                    out.push(1);
                    out.extend_from_slice(&radius.to_le_bytes());
                    out.extend_from_slice(&[0u8; 12]);
                }
                Collider2D::CapsuleY { half_seg, radius } => {
                    out.push(2);
                    out.extend_from_slice(&half_seg.to_le_bytes());
                    out.extend_from_slice(&radius.to_le_bytes());
                    out.extend_from_slice(&[0u8; 8]);
                }
                Collider2D::Obb {
                    half_w,
                    half_h,
                    cos,
                    sin,
                } => {
                    out.push(3);
                    out.extend_from_slice(&half_w.to_le_bytes());
                    out.extend_from_slice(&half_h.to_le_bytes());
                    out.extend_from_slice(&cos.to_le_bytes());
                    out.extend_from_slice(&sin.to_le_bytes());
                }
            }
            out.extend_from_slice(&self.inv_mass[i].to_le_bytes());
            out.extend_from_slice(&self.restitution[i].to_le_bytes());
            out.extend_from_slice(&self.friction[i].to_le_bytes());
            out.extend_from_slice(&self.linear_drag[i].to_le_bytes());
            out.extend_from_slice(&self.gravity_scale[i].to_le_bytes());
            out.extend_from_slice(&self.volume[i].to_le_bytes());
            out.extend_from_slice(&self.flags[i].to_le_bytes());
            out.extend_from_slice(&self.layer_mask[i].to_le_bytes());
            out.extend_from_slice(&self.user_tag[i].to_le_bytes());
        }

        for g in &self.grapples {
            out.extend_from_slice(&g.body.index.to_le_bytes());
            out.extend_from_slice(&g.body.generation.to_le_bytes());
            out.extend_from_slice(&g.anchor_x.to_le_bytes());
            out.extend_from_slice(&g.anchor_y.to_le_bytes());
            out.extend_from_slice(&g.length.to_le_bytes());
            out.extend_from_slice(&g.min_length.to_le_bytes());
            out.extend_from_slice(&g.max_length.to_le_bytes());
            out.push(u8::from(g.active));
        }

        for r in &self.ropes {
            out.extend_from_slice(&r.id.to_le_bytes());
            out.extend_from_slice(&r.seg_len.to_le_bytes());
            out.extend_from_slice(&r.max_tension.to_le_bytes());
            out.push(u8::from(r.broken));
            out.extend_from_slice(&(r.nodes.len() as u32).to_le_bytes());
            for node in &r.nodes {
                out.extend_from_slice(&node.x.to_le_bytes());
                out.extend_from_slice(&node.y.to_le_bytes());
                out.extend_from_slice(&node.prev_x.to_le_bytes());
                out.extend_from_slice(&node.prev_y.to_le_bytes());
                out.extend_from_slice(&node.inv_mass.to_le_bytes());
            }
        }
        out
    }

    /// Decode `EK2V2` binary payload with strict validation.
    pub fn load_bytes(bytes: &[u8], config: KineticsConfig2D) -> Result<Self, &'static str> {
        if bytes.len() < 20 || &bytes[0..4] != b"EK2V" {
            return Err("invalid EK2V magic");
        }
        let ver = u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]);
        if ver != 2 {
            return Err("unsupported EK2V version");
        }
        let rd_u32 = |o: &mut usize| -> Result<u32, &'static str> {
            let end = o.checked_add(4).ok_or("EK2V overflow")?;
            if end > bytes.len() {
                return Err("EK2V truncated u32");
            }
            let v = u32::from_le_bytes([bytes[*o], bytes[*o + 1], bytes[*o + 2], bytes[*o + 3]]);
            *o = end;
            Ok(v)
        };
        let rd_u64 = |o: &mut usize| -> Result<u64, &'static str> {
            let lo = rd_u32(o)? as u64;
            let hi = rd_u32(o)? as u64;
            Ok(lo | (hi << 32))
        };
        let rd_f32 = |o: &mut usize| -> Result<f32, &'static str> {
            Ok(f32::from_bits(rd_u32(o)?))
        };
        let rd_u8 = |o: &mut usize| -> Result<u8, &'static str> {
            if *o >= bytes.len() {
                return Err("EK2V truncated u8");
            }
            let v = bytes[*o];
            *o += 1;
            Ok(v)
        };

        let mut off = 8;
        let body_count = rd_u32(&mut off)? as usize;
        let grapple_count = rd_u32(&mut off)? as usize;
        let rope_count = rd_u32(&mut off)? as usize;
        if body_count > 100_000 || grapple_count > 10_000 || rope_count > 10_000 {
            return Err("EK2V count exceeds bounds");
        }

        let mut world = Self::new(config, body_count.max(16));
        for i in 0..body_count {
            let alive = rd_u8(&mut off)? != 0;
            let gen = rd_u32(&mut off)?;
            let x = rd_f32(&mut off)?;
            let y = rd_f32(&mut off)?;
            let vx = rd_f32(&mut off)?;
            let vy = rd_f32(&mut off)?;
            let kb_vx = rd_f32(&mut off)?;
            let kb_vy = rd_f32(&mut off)?;
            let ckind = rd_u8(&mut off)?;
            let p0 = rd_f32(&mut off)?;
            let p1 = rd_f32(&mut off)?;
            let p2 = rd_f32(&mut off)?;
            let p3 = rd_f32(&mut off)?;
            let collider = match ckind {
                0 => Collider2D::Aabb {
                    half_w: p0,
                    half_h: p1,
                },
                1 => Collider2D::Circle { radius: p0 },
                2 => Collider2D::CapsuleY {
                    half_seg: p0,
                    radius: p1,
                },
                3 => Collider2D::Obb {
                    half_w: p0,
                    half_h: p1,
                    cos: p2,
                    sin: p3,
                },
                _ => return Err("unknown EK2V collider kind"),
            };
            let inv_mass = rd_f32(&mut off)?;
            let restitution = rd_f32(&mut off)?;
            let friction = rd_f32(&mut off)?;
            let linear_drag = rd_f32(&mut off)?;
            let gravity_scale = rd_f32(&mut off)?;
            let volume = rd_f32(&mut off)?;
            let flags = rd_u32(&mut off)?;
            let layer_mask = rd_u32(&mut off)?;
            let user_tag = rd_u64(&mut off)?;

            world.alive.push(alive);
            world.generations.push(gen);
            if !alive {
                world.free_list.push(i as u32);
            }
            world.x.push(x);
            world.y.push(y);
            world.vx.push(vx);
            world.vy.push(vy);
            world.kb_vx.push(kb_vx);
            world.kb_vy.push(kb_vy);
            world.colliders.push(collider);
            world.inv_mass.push(inv_mass);
            world.restitution.push(restitution);
            world.friction.push(friction);
            world.linear_drag.push(linear_drag);
            world.gravity_scale.push(gravity_scale);
            world.volume.push(volume);
            world.submerged_frac.push(0.0);
            world.flags.push(flags);
            world.layer_mask.push(layer_mask);
            world.drop_through_ticks.push(0);
            world.sleep_ticks.push(0);
            world.user_tag.push(user_tag);
        }

        for _ in 0..grapple_count {
            let index = rd_u32(&mut off)?;
            let generation = rd_u32(&mut off)?;
            let anchor_x = rd_f32(&mut off)?;
            let anchor_y = rd_f32(&mut off)?;
            let length = rd_f32(&mut off)?;
            let min_length = rd_f32(&mut off)?;
            let max_length = rd_f32(&mut off)?;
            let active = rd_u8(&mut off)? != 0;
            world.grapples.push(GrappleConstraint2D {
                body: BodyHandle { index, generation },
                anchor_x,
                anchor_y,
                length,
                min_length,
                max_length,
                reel_speed: 6.5,
                swing_pump_accel: 12.0,
                active,
            });
        }

        for _ in 0..rope_count {
            let id = rd_u32(&mut off)?;
            let seg_len = rd_f32(&mut off)?;
            let max_tension = rd_f32(&mut off)?;
            let broken = rd_u8(&mut off)? != 0;
            let ncount = rd_u32(&mut off)? as usize;
            if ncount > 4096 {
                return Err("EK2V rope node count overflow");
            }
            let mut nodes = Vec::with_capacity(ncount);
            for _ in 0..ncount {
                nodes.push(RopeNode2D {
                    x: rd_f32(&mut off)?,
                    y: rd_f32(&mut off)?,
                    prev_x: rd_f32(&mut off)?,
                    prev_y: rd_f32(&mut off)?,
                    inv_mass: rd_f32(&mut off)?,
                });
            }
            world.ropes.push(RopeChain2D {
                id,
                nodes,
                seg_len,
                max_tension,
                broken,
                broken_segment: None,
                pin_start: None,
                pin_end: None,
                attached_end_body: None,
            });
        }

        if off != bytes.len() {
            return Err("EK2V trailing bytes");
        }
        Ok(world)
    }
}

/// Pairwise Minimum Translation Vector `(nx, ny, penetration)` pointing from A toward B.
fn pair_mtv(
    ax: f32,
    ay: f32,
    ca: Collider2D,
    bx: f32,
    by: f32,
    cb: Collider2D,
) -> Option<(f32, f32, f32)> {
    match (ca, cb) {
        (Collider2D::Circle { radius: ra }, Collider2D::Circle { radius: rb }) => {
            let dx = bx - ax;
            let dy = by - ay;
            let rsum = ra + rb;
            let d2 = dx * dx + dy * dy;
            if d2 >= rsum * rsum {
                return None;
            }
            let d = d2.sqrt();
            if d > 1e-5 {
                Some((dx / d, dy / d, rsum - d))
            } else {
                Some((0.0, -1.0, rsum))
            }
        }
        _ => {
            // Fast conservative AABB MTV covering Aabb/CapsuleY/Obb bounds
            let (hwa, hha) = ca.half_extents();
            let (hwb, hhb) = cb.half_extents();
            let dx = bx - ax;
            let dy = by - ay;
            let ox = (hwa + hwb) - dx.abs();
            let oy = (hha + hhb) - dy.abs();
            if ox <= 0.0 || oy <= 0.0 {
                return None;
            }
            if ox < oy {
                Some((if dx >= 0.0 { 1.0 } else { -1.0 }, 0.0, ox))
            } else {
                Some((0.0, if dy >= 0.0 { 1.0 } else { -1.0 }, oy))
            }
        }
    }
}
