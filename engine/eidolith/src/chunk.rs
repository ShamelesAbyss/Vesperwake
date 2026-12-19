//! Allocation-free chunk admission planning; no generation, IO, or save mutations.

pub const CHUNK_SIDE: i32 = 32;
pub const MAX_CANDIDATES: usize = 256;
pub const MAX_RESIDENT: usize = 128;
pub const MAX_RING: u8 = 4;

#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct Chunk {
    pub x: i32,
    pub y: i32,
}

impl Chunk {
    pub fn from_world(x: i32, y: i32) -> Self {
        Self {
            x: x.div_euclid(CHUNK_SIDE),
            y: y.div_euclid(CHUNK_SIDE),
        }
    }

    fn is_addressable(self) -> bool {
        let lo = i32::MIN.div_euclid(CHUNK_SIDE);
        let hi = i32::MAX.div_euclid(CHUNK_SIDE);
        (lo..=hi).contains(&self.x) && (lo..=hi).contains(&self.y)
    }
}

/// Inclusive world tile edges. A single visible tile is a valid viewport.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Viewport {
    pub left: i32,
    pub top: i32,
    pub right: i32,
    pub bottom: i32,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Budget {
    pub prefetch_rings: u8,
    pub resident_limit: usize,
    pub max_loads: usize,
    pub max_evictions: usize,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum PlanError {
    InvalidViewport,
    InvalidBudget,
    CandidateLimit,
    InvalidResidency,
    InvalidPinned,
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct Plan {
    loads: [Chunk; MAX_RESIDENT],
    evictions: [Chunk; MAX_RESIDENT],
    load_count: usize,
    eviction_count: usize,
}

impl Plan {
    pub fn loads(&self) -> &[Chunk] {
        &self.loads[..self.load_count]
    }

    pub fn evictions(&self) -> &[Chunk] {
        &self.evictions[..self.eviction_count]
    }
}

#[derive(Clone, Copy)]
struct Bounds {
    min: Chunk,
    max: Chunk,
}

impl Bounds {
    // First favor visibility and then nearby rings, distance from the visible
    // rectangle's center, and finally row-major coordinates.
    fn priority(self, key: Chunk) -> (i64, i64, i32, i32) {
        let axis = |v: i32, a: i32, b: i32| {
            (i64::from(a) - i64::from(v))
                .max(i64::from(v) - i64::from(b))
                .max(0)
        };
        let centered =
            |v: i32, a: i32, b: i32| (2 * i64::from(v) - i64::from(a) - i64::from(b)).abs();
        (
            axis(key.x, self.min.x, self.max.x).max(axis(key.y, self.min.y, self.max.y)),
            centered(key.x, self.min.x, self.max.x) + centered(key.y, self.min.y, self.max.y),
            key.y,
            key.x,
        )
    }
}

/// Returns desired admissions and just enough evictions for them. This legacy
/// entry point treats every resident as evictable; use [`plan_with_pins`] when
/// uploads, draws, or other in-flight work protects any resident chunk.
pub fn plan(view: Viewport, resident: &[Chunk], budget: Budget) -> Result<Plan, PlanError> {
    plan_with_pins(view, resident, &[], budget)
}

/// Plans against the complete resident set while preserving every pinned key.
/// Pins must be unique members of `resident` and count against `resident_limit`.
/// If capacity is held by pins, the planner reduces admissions rather than
/// evicting a protected chunk or exceeding the resident budget. Apply evictions
/// before admissions (or pair them atomically), then replan after failures.
/// Unchanged input, including permutations of either list, returns the same plan.
pub fn plan_with_pins(
    view: Viewport,
    resident: &[Chunk],
    pinned: &[Chunk],
    budget: Budget,
) -> Result<Plan, PlanError> {
    if view.left > view.right || view.top > view.bottom {
        return Err(PlanError::InvalidViewport);
    }
    if budget.prefetch_rings > MAX_RING
        || budget.resident_limit == 0
        || budget.resident_limit > MAX_RESIDENT
        || budget.max_loads > budget.resident_limit
        || budget.max_evictions > budget.resident_limit
    {
        return Err(PlanError::InvalidBudget);
    }
    if resident.len() > budget.resident_limit
        || resident
            .iter()
            .enumerate()
            .any(|(i, &key)| !key.is_addressable() || resident[..i].contains(&key))
    {
        return Err(PlanError::InvalidResidency);
    }
    if pinned.iter().enumerate().any(|(i, &key)| {
        !key.is_addressable() || !resident.contains(&key) || pinned[..i].contains(&key)
    }) {
        return Err(PlanError::InvalidPinned);
    }

    let visible = Bounds {
        min: Chunk::from_world(view.left, view.top),
        max: Chunk::from_world(view.right, view.bottom),
    };
    let rings = i32::from(budget.prefetch_rings);
    let world_min = i32::MIN.div_euclid(CHUNK_SIDE);
    let world_max = i32::MAX.div_euclid(CHUNK_SIDE);
    let min_x = (visible.min.x - rings).max(world_min);
    let min_y = (visible.min.y - rings).max(world_min);
    let max_x = (visible.max.x + rings).min(world_max);
    let max_y = (visible.max.y + rings).min(world_max);
    let span = |min: i32, max: i32| i64::from(max) - i64::from(min) + 1;
    if span(min_x, max_x) * span(min_y, max_y) > MAX_CANDIDATES as i64 {
        return Err(PlanError::CandidateLimit);
    }

    let mut candidates = [Chunk::default(); MAX_CANDIDATES];
    let mut n = 0;
    for y in min_y..=max_y {
        for x in min_x..=max_x {
            candidates[n] = Chunk { x, y };
            n += 1;
        }
    }
    candidates[..n].sort_unstable_by_key(|&key| visible.priority(key));
    let mut wanted = [Chunk::default(); MAX_RESIDENT];
    let mut wanted_count = 0;
    for &key in pinned {
        wanted[wanted_count] = key;
        wanted_count += 1;
    }
    for &key in &candidates[..n] {
        if wanted_count == budget.resident_limit {
            break;
        }
        if !pinned.contains(&key) {
            wanted[wanted_count] = key;
            wanted_count += 1;
        }
    }
    let wanted = &wanted[..wanted_count];

    let mut victims = [Chunk::default(); MAX_RESIDENT];
    let mut nv = 0;
    for &key in resident {
        if !wanted.contains(&key) {
            victims[nv] = key;
            nv += 1;
        }
    }
    victims[..nv].sort_unstable_by_key(|&key| std::cmp::Reverse(visible.priority(key)));

    let mut result = Plan {
        loads: [Chunk::default(); MAX_RESIDENT],
        evictions: [Chunk::default(); MAX_RESIDENT],
        load_count: 0,
        eviction_count: 0,
    };
    let vacancy = budget.resident_limit - resident.len();
    let max_admissions = budget.max_loads.min(vacancy + nv.min(budget.max_evictions));
    for &key in wanted
        .iter()
        .filter(|key| !resident.contains(key))
        .take(max_admissions)
    {
        result.loads[result.load_count] = key;
        result.load_count += 1;
    }
    result.eviction_count = result.load_count.saturating_sub(vacancy);
    result.evictions[..result.eviction_count].copy_from_slice(&victims[..result.eviction_count]);
    Ok(result)
}
