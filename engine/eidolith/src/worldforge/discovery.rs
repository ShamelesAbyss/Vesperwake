//! Pure-Rust discovery, support, reachability, and blind-walk oracle for WorldForge.
//!
//! Measures four distinct layers without mutating authoritative worlds:
//! 1. `Generated`: candidate exists with a stable identity, type, and location.
//! 2. `Supported`: footprint and interaction stance satisfy live tile rules.
//! 3. `Reachable`: a versioned traversal profile has a replay-verified witness.
//! 4. `Worthwhile`: physical opportunity vs. host-confirmed `InteractionPolicy`.
//!
//! All arithmetic is deterministic integer math. No floating-point or libm usage.

use std::cmp::Ordering;
use std::collections::{BTreeMap, BTreeSet, BinaryHeap};

use super::population::{CandidateId, FaunaCandidate, LandmarkCandidate, Movement, Region};
use super::terrain::TerrainProfile;
use super::{Profile, WorldKey};
use crate::genesis::ecology::Site;
use crate::genesis::{Habitat, Matter};

pub const DISCOVERY_FORMAT_VERSION: u16 = 1;
pub const TRAVERSAL_PROFILE_VERSION: u16 = 1;

/// Identifies the exact immutable snapshot a route or assessment was computed against.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct SnapshotStamp {
    pub world: WorldKey,
    pub profile: Profile,
    pub revision: u64,
}

/// High-level opportunity family so flying clues cannot satisfy mandatory first-tool checks.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash)]
pub enum OpportunityKind {
    VisibleClue,
    OptionalWildlife,
    UsableResource,
    ShelterOpportunity,
    ReachableLandmark,
    GatedLandmark,
}

impl OpportunityKind {
    pub fn is_actionable(self) -> bool {
        matches!(
            self,
            Self::UsableResource
                | Self::ShelterOpportunity
                | Self::ReachableLandmark
                | Self::OptionalWildlife
        )
    }
}

/// Deduplication key. Ten cells of one seam share a single `ConnectedDeposit` key.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash)]
pub enum OpportunityKey {
    Candidate(CandidateId),
    ConnectedDeposit { origin_x: i32, origin_y: i32, kind: OpportunityKind },
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct Opportunity {
    pub id: OpportunityKey,
    pub kind: OpportunityKind,
    pub anchor: (i32, i32),
    pub region: Region,
    pub required_tool_tier: u8,
    pub label: &'static str,
    pub detail_count: u32,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum WorthwhileDecision {
    Worthwhile(&'static str),
    NotWorthwhile(&'static str),
    RequiresPrerequisite(u8),
}

/// Host callback deciding whether a physically valid opportunity matters to gameplay.
pub trait InteractionPolicy {
    fn evaluate(&self, opportunity: &Opportunity) -> WorthwhileDecision;
}

/// Clearly labeled deterministic reference policy for engine-only surveys.
/// Not evidence of a playable game quest.
#[derive(Clone, Copy, Debug, Default)]
pub struct ReferencePolicy;

impl InteractionPolicy for ReferencePolicy {
    fn evaluate(&self, opportunity: &Opportunity) -> WorthwhileDecision {
        match opportunity.kind {
            OpportunityKind::VisibleClue => WorthwhileDecision::NotWorthwhile("clue_only"),
            OpportunityKind::OptionalWildlife => WorthwhileDecision::Worthwhile("reference_wildlife"),
            OpportunityKind::UsableResource => {
                if opportunity.required_tool_tier > 1 {
                    WorthwhileDecision::RequiresPrerequisite(opportunity.required_tool_tier)
                } else {
                    WorthwhileDecision::Worthwhile("reference_resource")
                }
            }
            OpportunityKind::ShelterOpportunity => WorthwhileDecision::Worthwhile("reference_shelter"),
            OpportunityKind::ReachableLandmark => WorthwhileDecision::Worthwhile("reference_landmark"),
            OpportunityKind::GatedLandmark => WorthwhileDecision::RequiresPrerequisite(opportunity.required_tool_tier.max(2)),
        }
    }
}

/// Strict outcome taxonomy. `BudgetExhausted` is unknown and stays in denominators.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash)]
pub enum DiscoveryOutcome {
    Reached,
    NoCandidate,
    NoSupportedCandidate,
    UnreachableWithinModel,
    MissingPrerequisite { required_tool_tier: u8 },
    BudgetExhausted,
    MissingInput,
    StaleSnapshot,
}

impl DiscoveryOutcome {
    pub fn label(self) -> &'static str {
        match self {
            Self::Reached => "reached",
            Self::NoCandidate => "no_candidate",
            Self::NoSupportedCandidate => "no_supported_candidate",
            Self::UnreachableWithinModel => "unreachable_within_model",
            Self::MissingPrerequisite { .. } => "missing_prerequisite",
            Self::BudgetExhausted => "budget_exhausted",
            Self::MissingInput => "missing_input",
            Self::StaleSnapshot => "stale_snapshot",
        }
    }
}

/// Versioned movement and interaction capabilities.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct TraversalProfile {
    pub version: u16,
    pub name: &'static str,
    pub body_width: i32,
    pub body_height: i32,
    pub step_height: i32,
    pub jump_height: i32,
    pub jump_reach: i32,
    pub safe_fall: i32,
    pub can_swim: bool,
    pub max_swim_depth: i32,
    pub can_survive_lava: bool,
    pub tool_tier: u8,
    pub max_excavations: u32,
    pub max_placements: u32,
    pub max_block_stock: u32,
    pub walk_cost: u32,
    pub jump_cost: u32,
    pub fall_cost_per_tile: u32,
    pub swim_cost: u32,
    pub excavate_cost: u32,
    pub place_cost: u32,
    pub hazard_cost: u32,
    pub interact_range: i32,
}

impl TraversalProfile {
    /// New traveler: walk, jump, descend safely; no digging, no bridges, shallow wade only.
    pub const fn new_traveler() -> Self {
        Self {
            version: TRAVERSAL_PROFILE_VERSION,
            name: "new_traveler",
            body_width: 1,
            body_height: 2,
            step_height: 1,
            jump_height: 3,
            jump_reach: 3,
            safe_fall: 6,
            can_swim: true,
            max_swim_depth: 2,
            can_survive_lava: false,
            tool_tier: 0,
            max_excavations: 0,
            max_placements: 0,
            max_block_stock: 0,
            walk_cost: 10,
            jump_cost: 16,
            fall_cost_per_tile: 6,
            swim_cost: 18,
            excavate_cost: 45,
            place_cost: 30,
            hazard_cost: 80,
            interact_range: 3,
        }
    }

    /// Basic excavator: can dig soft surface materials (soil/sand/ice) within budget.
    pub const fn basic_excavator() -> Self {
        Self {
            version: TRAVERSAL_PROFILE_VERSION,
            name: "basic_excavator",
            body_width: 1,
            body_height: 2,
            step_height: 1,
            jump_height: 3,
            jump_reach: 3,
            safe_fall: 6,
            can_swim: true,
            max_swim_depth: 3,
            can_survive_lava: false,
            tool_tier: 1,
            max_excavations: 10,
            max_placements: 0,
            max_block_stock: 0,
            walk_cost: 10,
            jump_cost: 16,
            fall_cost_per_tile: 6,
            swim_cost: 18,
            excavate_cost: 45,
            place_cost: 30,
            hazard_cost: 80,
            interact_range: 3,
        }
    }

    /// Prepared traveler: can excavate stone (tier 2) and place limited supports.
    pub const fn prepared_traveler() -> Self {
        Self {
            version: TRAVERSAL_PROFILE_VERSION,
            name: "prepared_traveler",
            body_width: 1,
            body_height: 2,
            step_height: 1,
            jump_height: 3,
            jump_reach: 4,
            safe_fall: 8,
            can_swim: true,
            max_swim_depth: 10,
            can_survive_lava: false,
            tool_tier: 2,
            max_excavations: 20,
            max_placements: 8,
            max_block_stock: 8,
            walk_cost: 10,
            jump_cost: 16,
            fall_cost_per_tile: 6,
            swim_cost: 16,
            excavate_cost: 40,
            place_cost: 28,
            hazard_cost: 70,
            interact_range: 3,
        }
    }

    pub fn all_reference() -> [Self; 3] {
        [
            Self::new_traveler(),
            Self::basic_excavator(),
            Self::prepared_traveler(),
        ]
    }

    /// Minimum tool tier needed to excavate a material (`None` if unbreakable).
    pub fn required_tier_for_matter(matter: Matter) -> Option<u8> {
        match matter {
            Matter::Soil | Matter::Sand | Matter::Ice => Some(1),
            Matter::Stone | Matter::Reef | Matter::Aetherstone | Matter::Obsidian => Some(2),
            Matter::Bedrock | Matter::Air | Matter::Water | Matter::Lava => None,
        }
    }
}

/// Explicit search work caps. Exhausting any cap yields `BudgetExhausted` (unknown).
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct SearchBudget {
    pub max_expansions: usize,
    pub max_radius_x: i32,
    pub max_radius_y: i32,
    pub max_cost: u32,
}

impl Default for SearchBudget {
    fn default() -> Self {
        Self {
            max_expansions: 12_000,
            max_radius_x: 160,
            max_radius_y: 96,
            max_cost: 4_000,
        }
    }
}

/// Read-only world tile interface for route queries and replay verification.
pub trait TileWorld {
    fn stamp(&self) -> SnapshotStamp;
    fn contains(&self, x: i32, y: i32) -> bool;
    fn matter(&self, x: i32, y: i32) -> Option<Matter>;
    fn habitat(&self, x: i32, y: i32) -> Option<Habitat>;
    fn surface(&self, x: i32) -> Option<i32>;
}

/// Immutable Continental terrain adapter.
pub struct ContinentalWorldView {
    pub key: WorldKey,
    pub terrain: TerrainProfile,
    pub revision: u64,
}

impl ContinentalWorldView {
    pub fn new(key: WorldKey, revision: u64) -> Self {
        Self {
            key,
            terrain: TerrainProfile::new(key),
            revision,
        }
    }
}

impl TileWorld for ContinentalWorldView {
    fn stamp(&self) -> SnapshotStamp {
        SnapshotStamp {
            world: self.key,
            profile: Profile::Continental,
            revision: self.revision,
        }
    }

    fn contains(&self, x: i32, y: i32) -> bool {
        self.key.base().contains(x, y)
    }

    fn matter(&self, x: i32, y: i32) -> Option<Matter> {
        self.terrain.cell(x, y).map(|c| c.matter)
    }

    fn habitat(&self, x: i32, y: i32) -> Option<Habitat> {
        self.terrain.cell(x, y).map(|c| c.habitat)
    }

    fn surface(&self, x: i32) -> Option<i32> {
        self.terrain.column(x).map(|c| c.surface_y)
    }
}

/// Immutable Classic terrain adapter.
pub struct ClassicWorldView {
    pub key: WorldKey,
    pub revision: u64,
}

impl ClassicWorldView {
    pub fn new(key: WorldKey, revision: u64) -> Self {
        Self { key, revision }
    }
}

impl TileWorld for ClassicWorldView {
    fn stamp(&self) -> SnapshotStamp {
        SnapshotStamp {
            world: self.key,
            profile: Profile::Classic,
            revision: self.revision,
        }
    }

    fn contains(&self, x: i32, y: i32) -> bool {
        self.key.base().contains(x, y)
    }

    fn matter(&self, x: i32, y: i32) -> Option<Matter> {
        self.key.base().cell(x, y).map(|c| c.matter)
    }

    fn habitat(&self, x: i32, y: i32) -> Option<Habitat> {
        self.key.base().cell(x, y).map(|c| c.habitat)
    }

    fn surface(&self, x: i32) -> Option<i32> {
        self.key.base().surface(x)
    }
}

/// Bounded in-memory test grid for adversarial fixtures and brute-force BFS cross-checking.
#[derive(Clone, Debug)]
pub struct GridWorld {
    pub stamp: SnapshotStamp,
    pub min_x: i32,
    pub min_y: i32,
    pub width: i32,
    pub height: i32,
    cells: Vec<Matter>,
    pub default_habitat: Habitat,
}

impl GridWorld {
    pub fn filled(
        stamp: SnapshotStamp,
        min_x: i32,
        min_y: i32,
        width: i32,
        height: i32,
        fill: Matter,
    ) -> Self {
        let len = (width.max(0) as usize).saturating_mul(height.max(0) as usize);
        Self {
            stamp,
            min_x,
            min_y,
            width,
            height,
            cells: vec![fill; len],
            default_habitat: Habitat::Windgrass,
        }
    }

    pub fn set(&mut self, x: i32, y: i32, matter: Matter) {
        if self.contains(x, y) {
            let idx = ((y - self.min_y) * self.width + (x - self.min_x)) as usize;
            self.cells[idx] = matter;
        }
    }
}

impl TileWorld for GridWorld {
    fn stamp(&self) -> SnapshotStamp {
        self.stamp
    }

    fn contains(&self, x: i32, y: i32) -> bool {
        x >= self.min_x
            && x < self.min_x + self.width
            && y >= self.min_y
            && y < self.min_y + self.height
    }

    fn matter(&self, x: i32, y: i32) -> Option<Matter> {
        if !self.contains(x, y) {
            return None;
        }
        let idx = ((y - self.min_y) * self.width + (x - self.min_x)) as usize;
        Some(self.cells[idx])
    }

    fn habitat(&self, x: i32, y: i32) -> Option<Habitat> {
        self.contains(x, y).then_some(self.default_habitat)
    }

    fn surface(&self, x: i32) -> Option<i32> {
        if x < self.min_x || x >= self.min_x + self.width {
            return None;
        }
        for y in self.min_y..self.min_y + self.height {
            let m = self.matter(x, y)?;
            if is_solid(m) || m == Matter::Bedrock {
                return Some(y);
            }
        }
        Some(self.min_y + self.height - 1)
    }
}

/// Overlay snapshot used during route replay and terrain-editing search.
pub struct DisposableWorld<'a, W: TileWorld> {
    base: &'a W,
    edits: BTreeMap<(i32, i32), Matter>,
}

impl<'a, W: TileWorld> DisposableWorld<'a, W> {
    pub fn new(base: &'a W) -> Self {
        Self {
            base,
            edits: BTreeMap::new(),
        }
    }

    pub fn with_edits(base: &'a W, edits: &BTreeMap<(i32, i32), Matter>) -> Self {
        Self {
            base,
            edits: edits.clone(),
        }
    }

    pub fn apply(&mut self, x: i32, y: i32, matter: Matter) {
        self.edits.insert((x, y), matter);
    }

    pub fn matter(&self, x: i32, y: i32) -> Option<Matter> {
        if let Some(&m) = self.edits.get(&(x, y)) {
            return Some(m);
        }
        self.base.matter(x, y)
    }

    pub fn edits(&self) -> &BTreeMap<(i32, i32), Matter> {
        &self.edits
    }
}

#[inline]
pub fn is_solid(matter: Matter) -> bool {
    !matches!(matter, Matter::Air | Matter::Water | Matter::Lava | Matter::Bedrock)
}

#[inline]
pub fn is_blocking(matter: Matter) -> bool {
    !matches!(matter, Matter::Air | Matter::Water | Matter::Lava)
}

#[inline]
pub fn is_passable_body(matter: Matter, profile: &TraversalProfile) -> bool {
    match matter {
        Matter::Air => true,
        Matter::Water => profile.can_swim,
        Matter::Lava => profile.can_survive_lava,
        _ => false,
    }
}

fn water_depth<F>(x: i32, y: i32, mut get: F) -> i32
where
    F: FnMut(i32, i32) -> Option<Matter>,
{
    let mut depth = 0;
    let mut cy = y;
    while depth < 64 {
        if get(x, cy) == Some(Matter::Water) {
            depth += 1;
            cy -= 1;
        } else {
            break;
        }
    }
    depth
}

/// Checks if the traveler's full body fits at foot cell `(x, y)` (head extends upward to `y - (h-1)`).
pub fn body_fits<F>(x: i32, y: i32, profile: &TraversalProfile, mut get: F) -> bool
where
    F: FnMut(i32, i32) -> Option<Matter>,
{
    for dy in 0..profile.body_height {
        let Some(ty) = y.checked_sub(dy) else {
            return false;
        };
        let Some(m) = get(x, ty) else {
            return false;
        };
        if !is_passable_body(m, profile) {
            return false;
        }
        if m == Matter::Water && water_depth(x, ty, &mut get) > profile.max_swim_depth {
            return false;
        }
    }
    true
}

/// Checks whether `(x, y)` is a valid resting stance (standing on solid/bedrock or swimming).
pub fn is_valid_stance<F>(x: i32, y: i32, profile: &TraversalProfile, mut get: F) -> bool
where
    F: FnMut(i32, i32) -> Option<Matter>,
{
    if !body_fits(x, y, profile, &mut get) {
        return false;
    }
    let foot = get(x, y);
    if foot == Some(Matter::Water) && profile.can_swim {
        return true;
    }
    let Some(by) = y.checked_add(1) else {
        return false;
    };
    get(x, by).is_some_and(is_blocking)
}

/// Find a safe grounded/surface spawn foot coordinate near `x` (headroom checked).
pub fn resolve_spawn<W: TileWorld>(world: &W, x: i32, profile: &TraversalProfile) -> Option<(i32, i32)> {
    let surf = world.surface(x)?;
    for dy in -6..=12 {
        let y = surf + dy;
        if is_valid_stance(x, y, profile, |qx, qy| world.matter(qx, qy)) {
            return Some((x, y));
        }
    }
    // Fallback: scan downward from air near surface for first solid footing.
    for y in (surf - 24).max(profile.body_height)..=surf + 24 {
        if is_valid_stance(x, y, profile, |qx, qy| world.matter(qx, qy)) {
            return Some((x, y));
        }
    }
    None
}

/// Exact atomic action in a replayable route witness.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum StepAction {
    Walk { to: (i32, i32) },
    Jump { to: (i32, i32) },
    Drop { to: (i32, i32) },
    Swim { to: (i32, i32) },
    Excavate { target: (i32, i32) },
    PlacePlatform { target: (i32, i32) },
}

/// Replayable route witness emitted by the search oracle.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct RouteWitness {
    pub expected_stamp: SnapshotStamp,
    pub start: (i32, i32),
    pub goal: (i32, i32),
    pub steps: Vec<StepAction>,
    pub total_cost: u32,
    pub excavations: u32,
    pub placements: u32,
    pub hazards_crossed: u32,
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct ReplaySummary {
    pub end_pos: (i32, i32),
    pub total_cost: u32,
    pub excavations: u32,
    pub placements: u32,
    pub hazards_crossed: u32,
    pub remaining_stock: u32,
    pub final_edits: BTreeMap<(i32, i32), Matter>,
}

fn chebyshev(a: (i32, i32), b: (i32, i32)) -> i32 {
    (a.0 - b.0).abs().max((a.1 - b.1).abs())
}

fn manhattan(a: (i32, i32), b: (i32, i32)) -> u32 {
    a.0.abs_diff(b.0) + a.1.abs_diff(b.1)
}

/// Verify intermediate horizontal/vertical cells for a jump from `from` to `to`.
/// Strictly rejects diagonal corner cutting.
fn check_jump_arc<F>(
    from: (i32, i32),
    to: (i32, i32),
    profile: &TraversalProfile,
    mut get: F,
) -> bool
where
    F: FnMut(i32, i32) -> Option<Matter>,
{
    let dx = to.0 - from.0;
    let dy = to.1 - from.1; // negative means rising
    if dx.abs() > profile.jump_reach || dx == 0 && dy == 0 {
        return false;
    }
    if -dy > profile.jump_height {
        return false;
    }
    if dy > profile.safe_fall {
        return false;
    }
    // Check orthogonal corner protection for diagonal transitions:
    // Both rising-first (from.x, to.y) and step-first (to.x, from.y) must have clearance
    // along the trajectory, preventing squeezing diagonally through solid corners.
    let step_x = dx.signum();
    // Ascend vertically at `from.x` to peak (at least `dy.min(0)`, or 1 above higher endpoint for gaps).
    let apex_y = from.1.min(to.1) - if dx.abs() >= 2 && dy >= 0 { 1 } else { 0 };
    let max_rise = from.1 - apex_y;
    if max_rise > profile.jump_height {
        return false;
    }
    // Verify vertical ascent at `from.x`.
    let mut cy = from.1;
    while cy > apex_y {
        cy -= 1;
        if !body_fits(from.0, cy, profile, &mut get) {
            return false;
        }
    }
    // Verify horizontal traverse at `apex_y`.
    let mut cx = from.0;
    while cx != to.0 {
        cx += step_x;
        if !body_fits(cx, apex_y, profile, &mut get) {
            return false;
        }
    }
    // Verify descent at `to.x`.
    let mut dy_pos = apex_y;
    while dy_pos < to.1 {
        dy_pos += 1;
        if !body_fits(to.0, dy_pos, profile, &mut get) {
            return false;
        }
    }
    let fall_from_apex = to.1 - apex_y;
    if fall_from_apex > profile.safe_fall {
        return false;
    }
    // Extra strictness on single-step diagonal moves: neither orthogonal corner can be a pinched wall.
    if (dx.abs() == 1 && dy < 0) && !body_fits(from.0, from.1 - 1, profile, &mut get) {
        return false;
    }
    true
}

/// Independent witness replay verifier. Rejects any invalid stance, diagonal corner cut,
/// unsafe fall, protected mining, impossible swimming, placement without stock, or stale stamp.
pub fn verify_witness<W, P>(
    world: &W,
    profile: &TraversalProfile,
    protected: P,
    witness: &RouteWitness,
    current_stamp: SnapshotStamp,
) -> Result<ReplaySummary, DiscoveryOutcome>
where
    W: TileWorld,
    P: Fn(i32, i32) -> bool,
{
    if witness.expected_stamp != current_stamp || world.stamp() != current_stamp {
        return Err(DiscoveryOutcome::StaleSnapshot);
    }
    let mut disp = DisposableWorld::new(world);
    let mut pos = witness.start;
    if !is_valid_stance(pos.0, pos.1, profile, |x, y| disp.matter(x, y)) {
        return Err(DiscoveryOutcome::UnreachableWithinModel);
    }
    let mut total_cost = 0u32;
    let mut excavations = 0u32;
    let mut placements = 0u32;
    let mut hazards_crossed = 0u32;
    let mut stock = profile.max_block_stock;

    for &step in &witness.steps {
        match step {
            StepAction::Walk { to } => {
                let dx = to.0 - pos.0;
                let dy = to.1 - pos.1;
                if dx.abs() != 1 || dy < -profile.step_height || dy > 1 {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                // Check orthogonal corner clearance on step-up or step-down diagonals.
                if dy < 0 && !body_fits(pos.0, to.1, profile, |x, y| disp.matter(x, y)) {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                if dy > 0 && !body_fits(to.0, pos.1, profile, |x, y| disp.matter(x, y)) {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                if !is_valid_stance(to.0, to.1, profile, |x, y| disp.matter(x, y)) {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                let mut c = profile.walk_cost;
                if disp.matter(to.0, to.1) == Some(Matter::Water) {
                    hazards_crossed += 1;
                    c = c.saturating_add(profile.hazard_cost / 4);
                }
                total_cost = total_cost.saturating_add(c);
                pos = to;
            }
            StepAction::Jump { to } => {
                if !check_jump_arc(pos, to, profile, |x, y| disp.matter(x, y)) {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                if !is_valid_stance(to.0, to.1, profile, |x, y| disp.matter(x, y)) {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                let dist = manhattan(pos, to);
                total_cost = total_cost.saturating_add(profile.jump_cost + dist * 2);
                pos = to;
            }
            StepAction::Drop { to } => {
                let dx = to.0 - pos.0;
                let dy = to.1 - pos.1;
                if dx.abs() > 1 || dy <= 0 || dy > profile.safe_fall {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                if dx != 0 && !body_fits(to.0, pos.1, profile, |x, y| disp.matter(x, y)) {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                for y in pos.1 + 1..=to.1 {
                    if !body_fits(to.0, y, profile, |x, y| disp.matter(x, y)) {
                        return Err(DiscoveryOutcome::UnreachableWithinModel);
                    }
                }
                if !is_valid_stance(to.0, to.1, profile, |x, y| disp.matter(x, y)) {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                total_cost =
                    total_cost.saturating_add((dy as u32).saturating_mul(profile.fall_cost_per_tile));
                pos = to;
            }
            StepAction::Swim { to } => {
                if !profile.can_swim {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                if manhattan(pos, to) != 1 {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                if disp.matter(to.0, to.1) != Some(Matter::Water)
                    && disp.matter(pos.0, pos.1) != Some(Matter::Water)
                {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                if !is_valid_stance(to.0, to.1, profile, |x, y| disp.matter(x, y)) {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                hazards_crossed += 1;
                total_cost = total_cost.saturating_add(profile.swim_cost);
                pos = to;
            }
            StepAction::Excavate { target } => {
                if excavations >= profile.max_excavations {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                if chebyshev(pos, target) > profile.interact_range {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                if protected(target.0, target.1) {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                let Some(m) = disp.matter(target.0, target.1) else {
                    return Err(DiscoveryOutcome::MissingInput);
                };
                let Some(req) = TraversalProfile::required_tier_for_matter(m) else {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                };
                if req > profile.tool_tier {
                    return Err(DiscoveryOutcome::MissingPrerequisite {
                        required_tool_tier: req,
                    });
                }
                disp.apply(target.0, target.1, Matter::Air);
                excavations += 1;
                total_cost = total_cost.saturating_add(profile.excavate_cost);
            }
            StepAction::PlacePlatform { target } => {
                if placements >= profile.max_placements || stock == 0 {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                if chebyshev(pos, target) > profile.interact_range {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                // Cannot place inside own body.
                if target.0 == pos.0 && target.1 <= pos.1 && target.1 > pos.1 - profile.body_height {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                let Some(m) = disp.matter(target.0, target.1) else {
                    return Err(DiscoveryOutcome::MissingInput);
                };
                if !matches!(m, Matter::Air | Matter::Water) {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                let supported = [(-1, 0), (1, 0), (0, 1), (0, -1)].iter().any(|&(dx, dy)| {
                    disp.matter(target.0 + dx, target.1 + dy).is_some_and(is_blocking)
                });
                if !supported {
                    return Err(DiscoveryOutcome::UnreachableWithinModel);
                }
                disp.apply(target.0, target.1, Matter::Soil);
                stock -= 1;
                placements += 1;
                total_cost = total_cost.saturating_add(profile.place_cost);
            }
        }
    }

    if pos != witness.goal {
        return Err(DiscoveryOutcome::UnreachableWithinModel);
    }

    Ok(ReplaySummary {
        end_pos: pos,
        total_cost,
        excavations,
        placements,
        hazards_crossed,
        remaining_stock: stock,
        final_edits: disp.edits,
    })
}

/// Checks whether a fauna candidate satisfies live tile support rules.
pub fn is_fauna_supported<W: TileWorld>(world: &W, candidate: FaunaCandidate) -> bool {
    match candidate.movement {
        Movement::Swimming => world.matter(candidate.x, candidate.y) == Some(Matter::Water),
        Movement::Flying => world.matter(candidate.x, candidate.y) == Some(Matter::Air),
        Movement::Grounded => {
            world.matter(candidate.x, candidate.y) == Some(Matter::Air)
                && world.matter(candidate.x, candidate.y - 1) == Some(Matter::Air)
                && world.matter(candidate.x, candidate.y + 1).is_some_and(is_solid)
        }
    }
}

/// Checks whether a landmark candidate satisfies live tile support rules.
pub fn is_landmark_supported<W: TileWorld>(world: &W, candidate: LandmarkCandidate) -> bool {
    candidate.footprint.supported(|x, y| world.matter(x, y))
}

/// Maps a fauna candidate to a distinct opportunity kind (so flyers never satisfy first-tool checks).
pub fn fauna_opportunity(candidate: FaunaCandidate) -> Opportunity {
    let kind = match candidate.movement {
        Movement::Flying => OpportunityKind::VisibleClue,
        Movement::Grounded | Movement::Swimming => OpportunityKind::OptionalWildlife,
    };
    Opportunity {
        id: OpportunityKey::Candidate(candidate.id),
        kind,
        anchor: (candidate.x, candidate.y),
        region: candidate.id.region,
        required_tool_tier: 0,
        label: candidate.species_name,
        detail_count: 1,
    }
}

/// Maps a landmark candidate to a distinct opportunity kind.
pub fn landmark_opportunity(candidate: LandmarkCandidate) -> Opportunity {
    let gated = matches!(candidate.footprint.kind, Site::Vault | Site::Fortress | Site::StarTemple);
    let kind = if gated {
        OpportunityKind::GatedLandmark
    } else {
        OpportunityKind::ReachableLandmark
    };
    let label = match candidate.footprint.kind {
        Site::StarTemple => "star_temple",
        Site::Canopy => "canopy",
        Site::Watchtower => "watchtower",
        Site::City => "city",
        Site::Wreck => "wreck",
        Site::Vault => "vault",
        Site::Fortress => "fortress",
    };
    Opportunity {
        id: OpportunityKey::Candidate(candidate.id),
        kind,
        anchor: (candidate.footprint.x, candidate.footprint.y),
        region: candidate.id.region,
        required_tool_tier: if gated { 2 } else { 0 },
        label,
        detail_count: 1,
    }
}

/// Deduplicates connected cells of an exposed surface/shallow resource seam into a single opportunity.
pub fn collect_exposed_resources<W: TileWorld>(
    world: &W,
    min_x: i32,
    max_x: i32,
    min_y: i32,
    max_y: i32,
    key: WorldKey,
) -> Vec<Opportunity> {
    let base = key.base();
    let mut visited = BTreeSet::new();
    let mut out = Vec::new();
    for y in min_y..=max_y {
        for x in min_x..=max_x {
            if visited.contains(&(x, y)) {
                continue;
            }
            let Some(m) = world.matter(x, y) else { continue };
            if m != Matter::Stone {
                continue;
            }
            // Must be visibly exposed (adjacent to air) so concealed ore never leaks!
            let exposed = [(-1, 0), (1, 0), (0, -1), (0, 1)]
                .iter()
                .any(|&(dx, dy)| world.matter(x + dx, y + dy) == Some(Matter::Air));
            if !exposed {
                continue;
            }
            let province = base.field(x, y, 224, 112, 200);
            let vein = base.field(x, y, 18, 10, 201);
            if province < 80 || vein <= 184 {
                continue;
            }
            // Flood-fill connected cells of this deposit seam into one Opportunity.
            let mut stack = vec![(x, y)];
            let mut count = 0u32;
            let mut origin = (x, y);
            while let Some((cx, cy)) = stack.pop() {
                if cx < min_x || cx > max_x || cy < min_y || cy > max_y {
                    continue;
                }
                if !visited.insert((cx, cy)) {
                    continue;
                }
                if world.matter(cx, cy) != Some(Matter::Stone) {
                    continue;
                }
                if base.field(cx, cy, 224, 112, 200) < 80 || base.field(cx, cy, 18, 10, 201) <= 184 {
                    continue;
                }
                count += 1;
                if (cy, cx) < (origin.1, origin.0) {
                    origin = (cx, cy);
                }
                for (dx, dy) in [(-1, 0), (1, 0), (0, -1), (0, 1)] {
                    stack.push((cx + dx, cy + dy));
                }
            }
            if count > 0 {
                out.push(Opportunity {
                    id: OpportunityKey::ConnectedDeposit {
                        origin_x: origin.0,
                        origin_y: origin.1,
                        kind: OpportunityKind::UsableResource,
                    },
                    kind: OpportunityKind::UsableResource,
                    anchor: origin,
                    region: Region::containing(origin.0, origin.1),
                    required_tool_tier: 2,
                    label: "exposed_seam",
                    detail_count: count,
                });
            }
        }
    }
    out
}

/// Complete layered assessment for one opportunity.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct OpportunityAssessment {
    pub opportunity: Opportunity,
    pub generated: bool,
    pub supported: bool,
    pub reachable: bool,
    pub worthwhile: Option<WorthwhileDecision>,
    pub outcome: DiscoveryOutcome,
    pub route: Option<RouteWitness>,
    pub can_exit: Option<bool>,
    pub is_one_way_trap: bool,
    pub return_cost: Option<u32>,
    pub expansions: usize,
}

#[derive(Clone, Eq, PartialEq)]
struct SearchNode {
    f_cost: u32,
    g_cost: u32,
    pos: (i32, i32),
    excav_used: u32,
    place_used: u32,
    stock: u32,
    state_id: usize,
}

impl Ord for SearchNode {
    fn cmp(&self, other: &Self) -> Ordering {
        other
            .f_cost
            .cmp(&self.f_cost)
            .then_with(|| other.g_cost.cmp(&self.g_cost))
            .then_with(|| other.pos.1.cmp(&self.pos.1))
            .then_with(|| other.pos.0.cmp(&self.pos.0))
            .then_with(|| other.excav_used.cmp(&self.excav_used))
            .then_with(|| other.place_used.cmp(&self.place_used))
            .then_with(|| other.state_id.cmp(&self.state_id))
    }
}

impl PartialOrd for SearchNode {
    fn partial_cmp(&self, other: &Self) -> Option<Ordering> {
        Some(self.cmp(other))
    }
}

struct SearchState {
    edits: Vec<((i32, i32), Matter)>,
    parent: Option<usize>,
    action: Option<StepAction>,
}

fn edit_key(edits: &[((i32, i32), Matter)]) -> Vec<((i32, i32), u8)> {
    edits.iter().map(|&(p, m)| (p, m as u8)).collect()
}

fn heuristic(pos: (i32, i32), goal: (i32, i32), interact_range: i32, walk_cost: u32) -> u32 {
    let dist = chebyshev(pos, goal).saturating_sub(interact_range).max(0) as u32;
    dist.saturating_mul(walk_cost)
}

fn edit_lookup<W: TileWorld>(
    world: &W,
    edits: &[((i32, i32), Matter)],
    x: i32,
    y: i32,
) -> Option<Matter> {
    if let Some((_, m)) = edits.iter().find(|(p, _)| *p == (x, y)) {
        return Some(*m);
    }
    world.matter(x, y)
}

/// Bounded deterministic A* route finder.
/// Every returned `RouteWitness` is independently verified by `verify_witness`.
pub fn find_shortest_route<W, P>(
    world: &W,
    profile: &TraversalProfile,
    protected: P,
    start: (i32, i32),
    goal: (i32, i32),
    interact_range: i32,
    budget: SearchBudget,
) -> (DiscoveryOutcome, Option<RouteWitness>, usize)
where
    W: TileWorld,
    P: Fn(i32, i32) -> bool,
{
    let stamp = world.stamp();
    if !world.contains(start.0, start.1) || !world.contains(goal.0, goal.1) {
        return (DiscoveryOutcome::MissingInput, None, 0);
    }
    if !is_valid_stance(start.0, start.1, profile, |x, y| world.matter(x, y)) {
        return (DiscoveryOutcome::UnreachableWithinModel, None, 0);
    }

    let mut states = vec![SearchState {
        edits: Vec::new(),
        parent: None,
        action: None,
    }];
    type SearchKey = ((i32, i32), Vec<((i32, i32), u8)>);
    let mut best_cost: BTreeMap<SearchKey, u32> = BTreeMap::new();
    let mut heap = BinaryHeap::new();
    best_cost.insert((start, Vec::new()), 0);
    heap.push(SearchNode {
        f_cost: heuristic(start, goal, interact_range, profile.walk_cost),
        g_cost: 0,
        pos: start,
        excav_used: 0,
        place_used: 0,
        stock: profile.max_block_stock,
        state_id: 0,
    });

    let mut expansions = 0usize;
    let mut hit_budget = false;

    while let Some(node) = heap.pop() {
        let cur_edits = states[node.state_id].edits.clone();
        if best_cost
            .get(&(node.pos, edit_key(&cur_edits)))
            .is_some_and(|&c| node.g_cost > c)
        {
            continue;
        }

        if chebyshev(node.pos, goal) <= interact_range {
            // Reconstruct witness and independently verify before accepting!
            let mut steps = Vec::new();
            let mut sid = node.state_id;
            while let Some(action) = states[sid].action {
                steps.push(action);
                sid = states[sid].parent.unwrap_or(0);
            }
            steps.reverse();
            let witness = RouteWitness {
                expected_stamp: stamp,
                start,
                goal: node.pos,
                steps,
                total_cost: node.g_cost,
                excavations: node.excav_used,
                placements: node.place_used,
                hazards_crossed: 0,
            };
            match verify_witness(world, profile, &protected, &witness, stamp) {
                Ok(summary) => {
                    let verified = RouteWitness {
                        total_cost: summary.total_cost,
                        excavations: summary.excavations,
                        placements: summary.placements,
                        hazards_crossed: summary.hazards_crossed,
                        ..witness
                    };
                    return (DiscoveryOutcome::Reached, Some(verified), expansions);
                }
                Err(_) => continue,
            }
        }

        expansions += 1;
        if expansions > budget.max_expansions {
            hit_budget = true;
            break;
        }

        let mut push_move = |action: StepAction,
                             to: (i32, i32),
                             step_cost: u32,
                             next_edits: Vec<((i32, i32), Matter)>,
                             excav_used: u32,
                             place_used: u32,
                             stock: u32| {
            let next_g = node.g_cost.saturating_add(step_cost);
            if next_g > budget.max_cost {
                hit_budget = true;
                return;
            }
            if (to.0 - start.0).abs() > budget.max_radius_x
                || (to.1 - start.1).abs() > budget.max_radius_y
            {
                hit_budget = true;
                return;
            }
            let key = (to, edit_key(&next_edits));
            if best_cost.get(&key).is_some_and(|&prev| prev <= next_g) {
                return;
            }
            best_cost.insert(key, next_g);
            let new_id = states.len();
            states.push(SearchState {
                edits: next_edits,
                parent: Some(node.state_id),
                action: Some(action),
            });
            heap.push(SearchNode {
                f_cost: next_g
                    .saturating_add(heuristic(to, goal, interact_range, profile.walk_cost)),
                g_cost: next_g,
                pos: to,
                excav_used,
                place_used,
                stock,
                state_id: new_id,
            });
        };

        let get_m = |x: i32, y: i32| edit_lookup(world, &cur_edits, x, y);

        // 1. Walk left/right (flat, step up, step down).
        for dx in [-1i32, 1i32] {
            for dy in -profile.step_height..=1 {
                let to = (node.pos.0 + dx, node.pos.1 + dy);
                if dy < 0 && !body_fits(node.pos.0, to.1, profile, get_m) {
                    continue;
                }
                if dy > 0 && !body_fits(to.0, node.pos.1, profile, get_m) {
                    continue;
                }
                if is_valid_stance(to.0, to.1, profile, get_m) {
                    let mut c = profile.walk_cost;
                    if get_m(to.0, to.1) == Some(Matter::Water) {
                        c = c.saturating_add(profile.hazard_cost / 4);
                    }
                    push_move(
                        StepAction::Walk { to },
                        to,
                        c,
                        cur_edits.clone(),
                        node.excav_used,
                        node.place_used,
                        node.stock,
                    );
                }
            }
        }

        // 2. Drops (straight down or 1 tile horizontally off a ledge).
        for dx in [-1i32, 0i32, 1i32] {
            let tx = node.pos.0 + dx;
            if dx != 0 && !body_fits(tx, node.pos.1, profile, get_m) {
                continue;
            }
            for dy in 1..=profile.safe_fall {
                let ty = node.pos.1 + dy;
                if !body_fits(tx, ty, profile, get_m) {
                    break;
                }
                if is_valid_stance(tx, ty, profile, get_m) {
                    if dx.abs() == 1 && dy == 1 {
                        continue; // already covered by Walk
                    }
                    let c = (dy as u32).saturating_mul(profile.fall_cost_per_tile);
                    push_move(
                        StepAction::Drop { to: (tx, ty) },
                        (tx, ty),
                        c,
                        cur_edits.clone(),
                        node.excav_used,
                        node.place_used,
                        node.stock,
                    );
                    break;
                }
            }
        }

        // 3. Jumps (strict arc check, no corner cutting).
        for dx in -profile.jump_reach..=profile.jump_reach {
            if dx == 0 {
                continue;
            }
            for dy in -profile.jump_height..=2 {
                if dx.abs() == 1 && (-profile.step_height..=1).contains(&dy) {
                    continue; // Walk handles single step
                }
                let to = (node.pos.0 + dx, node.pos.1 + dy);
                if is_valid_stance(to.0, to.1, profile, get_m)
                    && check_jump_arc(node.pos, to, profile, get_m)
                {
                    let c = profile.jump_cost + manhattan(node.pos, to) * 2;
                    push_move(
                        StepAction::Jump { to },
                        to,
                        c,
                        cur_edits.clone(),
                        node.excav_used,
                        node.place_used,
                        node.stock,
                    );
                }
            }
        }

        // 4. Swim (orthogonal water steps).
        if profile.can_swim {
            for (dx, dy) in [(-1, 0), (1, 0), (0, -1), (0, 1)] {
                let to = (node.pos.0 + dx, node.pos.1 + dy);
                let in_water = get_m(node.pos.0, node.pos.1) == Some(Matter::Water)
                    || get_m(to.0, to.1) == Some(Matter::Water);
                if in_water && is_valid_stance(to.0, to.1, profile, get_m) {
                    push_move(
                        StepAction::Swim { to },
                        to,
                        profile.swim_cost,
                        cur_edits.clone(),
                        node.excav_used,
                        node.place_used,
                        node.stock,
                    );
                }
            }
        }

        // 5. Excavate blocking adjacent cell (if budget & tool tier permit).
        if node.excav_used < profile.max_excavations {
            for (dx, dy) in [(-1, 0), (1, 0), (-1, -1), (1, -1), (0, 1), (0, -2)] {
                let t = (node.pos.0 + dx, node.pos.1 + dy);
                if chebyshev(node.pos, t) > profile.interact_range || protected(t.0, t.1) {
                    continue;
                }
                let Some(m) = get_m(t.0, t.1) else { continue };
                let Some(req) = TraversalProfile::required_tier_for_matter(m) else {
                    continue;
                };
                if req > profile.tool_tier {
                    continue;
                }
                // Only excavate if it opens a cell toward the goal (bounds branching factor).
                if manhattan(t, goal) > manhattan(node.pos, goal) + 1 {
                    continue;
                }
                let mut next_edits = cur_edits.clone();
                if let Some(pos_entry) = next_edits.iter_mut().find(|(p, _)| *p == t) {
                    pos_entry.1 = Matter::Air;
                } else {
                    next_edits.push((t, Matter::Air));
                    next_edits.sort_by_key(|(p, _)| *p);
                }
                push_move(
                    StepAction::Excavate { target: t },
                    node.pos,
                    profile.excavate_cost,
                    next_edits,
                    node.excav_used + 1,
                    node.place_used,
                    node.stock,
                );
            }
        }

        // 6. Place platform bridge/step (if budget & stock permit).
        if node.place_used < profile.max_placements && node.stock > 0 {
            for (dx, dy) in [(-1, 1), (1, 1), (-1, 0), (1, 0)] {
                let t = (node.pos.0 + dx, node.pos.1 + dy);
                if chebyshev(node.pos, t) > profile.interact_range {
                    continue;
                }
                if manhattan(t, goal) > manhattan(node.pos, goal) + 1 {
                    continue;
                }
                let Some(m) = get_m(t.0, t.1) else { continue };
                if !matches!(m, Matter::Air | Matter::Water) {
                    continue;
                }
                let supported = [(-1, 0), (1, 0), (0, 1), (0, -1)]
                    .iter()
                    .any(|&(sx, sy)| get_m(t.0 + sx, t.1 + sy).is_some_and(is_blocking));
                if !supported {
                    continue;
                }
                let mut next_edits = cur_edits.clone();
                if let Some(pos_entry) = next_edits.iter_mut().find(|(p, _)| *p == t) {
                    pos_entry.1 = Matter::Soil;
                } else {
                    next_edits.push((t, Matter::Soil));
                    next_edits.sort_by_key(|(p, _)| *p);
                }
                push_move(
                    StepAction::PlacePlatform { target: t },
                    node.pos,
                    profile.place_cost,
                    next_edits,
                    node.excav_used,
                    node.place_used + 1,
                    node.stock - 1,
                );
            }
        }
    }

    let outcome = if hit_budget {
        DiscoveryOutcome::BudgetExhausted
    } else {
        DiscoveryOutcome::UnreachableWithinModel
    };
    (outcome, None, expansions)
}

/// Checks whether the traveler can return to `start` after reaching `goal` (detects one-way traps).
#[allow(clippy::too_many_arguments)] // Public v0.3.0 adapter signature.
pub fn evaluate_opportunity<W, P, I>(
    world: &W,
    profile: &TraversalProfile,
    protected: P,
    policy: &I,
    start: (i32, i32),
    opportunity: Opportunity,
    supported: bool,
    budget: SearchBudget,
) -> OpportunityAssessment
where
    W: TileWorld,
    P: Fn(i32, i32) -> bool,
    I: InteractionPolicy,
{
    if !supported {
        return OpportunityAssessment {
            opportunity,
            generated: true,
            supported: false,
            reachable: false,
            worthwhile: None,
            outcome: DiscoveryOutcome::NoSupportedCandidate,
            route: None,
            can_exit: None,
            is_one_way_trap: false,
            return_cost: None,
            expansions: 0,
        };
    }

    if opportunity.required_tool_tier > profile.tool_tier {
        let decision = policy.evaluate(&opportunity);
        return OpportunityAssessment {
            opportunity: opportunity.clone(),
            generated: true,
            supported: true,
            reachable: false,
            worthwhile: Some(decision),
            outcome: DiscoveryOutcome::MissingPrerequisite {
                required_tool_tier: opportunity.required_tool_tier,
            },
            route: None,
            can_exit: None,
            is_one_way_trap: false,
            return_cost: None,
            expansions: 0,
        };
    }

    let (outcome, route, expansions) = find_shortest_route(
        world,
        profile,
        &protected,
        start,
        opportunity.anchor,
        profile.interact_range,
        budget,
    );

    let (reachable, can_exit, is_one_way_trap, return_cost, worthwhile) =
        if let Some(ref witness) = route {
            let post_profile = TraversalProfile {
                max_excavations: profile.max_excavations.saturating_sub(witness.excavations),
                max_placements: profile.max_placements.saturating_sub(witness.placements),
                max_block_stock: profile.max_block_stock.saturating_sub(witness.placements),
                ..*profile
            };
            let summary = verify_witness(world, profile, &protected, witness, world.stamp()).ok();
            let (exit_out, exit_route, _) = if let Some(ref sum) = summary {
                let post_world = DisposableWorldView {
                    base: world,
                    edits: &sum.final_edits,
                };
                find_shortest_route(
                    &post_world,
                    &post_profile,
                    &protected,
                    witness.goal,
                    start,
                    profile.interact_range,
                    budget,
                )
            } else {
                (DiscoveryOutcome::UnreachableWithinModel, None, 0)
            };
            let exit_ok = exit_out == DiscoveryOutcome::Reached;
            let ret_cost = exit_route.map(|r| r.total_cost);
            let trap = !exit_ok && exit_out == DiscoveryOutcome::UnreachableWithinModel;
            let decision = policy.evaluate(&opportunity);
            (true, Some(exit_ok), trap, ret_cost, Some(decision))
        } else {
            (false, None, false, None, None)
        };

    OpportunityAssessment {
        opportunity,
        generated: true,
        supported: true,
        reachable,
        worthwhile,
        outcome,
        route,
        can_exit,
        is_one_way_trap,
        return_cost,
        expansions,
    }
}

struct DisposableWorldView<'a, W: TileWorld> {
    base: &'a W,
    edits: &'a BTreeMap<(i32, i32), Matter>,
}

impl<'a, W: TileWorld> TileWorld for DisposableWorldView<'a, W> {
    fn stamp(&self) -> SnapshotStamp {
        self.base.stamp()
    }
    fn contains(&self, x: i32, y: i32) -> bool {
        self.base.contains(x, y)
    }
    fn matter(&self, x: i32, y: i32) -> Option<Matter> {
        if let Some(&m) = self.edits.get(&(x, y)) {
            return Some(m);
        }
        self.base.matter(x, y)
    }
    fn habitat(&self, x: i32, y: i32) -> Option<Habitat> {
        self.base.habitat(x, y)
    }
    fn surface(&self, x: i32) -> Option<i32> {
        self.base.surface(x)
    }
}

/// Blind discovery walk strategy. None of these read concealed ore or hidden landmarks.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum WalkStrategy {
    LeftFirst,
    RightFirst,
    CueFollowing,
}

impl WalkStrategy {
    pub fn label(self) -> &'static str {
        match self {
            Self::LeftFirst => "left_first",
            Self::RightFirst => "right_first",
            Self::CueFollowing => "cue_following",
        }
    }
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct WalkMetrics {
    pub strategy: WalkStrategy,
    pub steps_taken: u32,
    pub total_cost: u32,
    pub first_clue_cost: Option<u32>,
    pub first_action_cost: Option<u32>,
    pub second_distinct_cost: Option<u32>,
    pub horizontal_displacement: i32,
    pub path_length: u32,
    pub ascent: u32,
    pub excavations: u32,
    pub exposure_to_danger: u32,
    pub longest_empty_gap: u32,
    pub return_cost: Option<u32>,
    pub dead_ends: u32,
    pub visited_opportunities: Vec<OpportunityKey>,
    pub visible_clues_seen: Vec<(i32, i32)>,
    pub outcome: DiscoveryOutcome,
    pub trail: Vec<(i32, i32)>,
}

/// Integer line-of-sight check: returns false if any solid tile blocks sight between `a` and `b`.
pub fn has_line_of_sight<W: TileWorld>(world: &W, a: (i32, i32), b: (i32, i32)) -> bool {
    let mut x0 = a.0;
    let mut y0 = a.1;
    let x1 = b.0;
    let y1 = b.1;
    let dx = (x1 - x0).abs();
    let dy = -(y1 - y0).abs();
    let sx = if x0 < x1 { 1 } else { -1 };
    let sy = if y0 < y1 { 1 } else { -1 };
    let mut err = dx + dy;
    loop {
        if ((x0, y0) != a && (x0, y0) != b) && world.matter(x0, y0).is_some_and(is_blocking) {
            return false;
        }
        if x0 == x1 && y0 == y1 {
            return true;
        }
        let e2 = 2 * err;
        if e2 >= dy {
            err += dy;
            x0 += sx;
        }
        if e2 <= dx {
            err += dx;
            y0 += sy;
        }
    }
}

/// Runs a blind explorer observing ONLY nearby line-of-sight tiles and valid clues.
/// Never reads concealed ore or unrevealed landmark coordinates.
pub fn run_blind_walk<W: TileWorld>(
    world: &W,
    profile: &TraversalProfile,
    opportunities: &[Opportunity],
    start: (i32, i32),
    strategy: WalkStrategy,
    max_steps: u32,
    vision_radius: i32,
) -> WalkMetrics {
    let mut pos = start;
    let mut visited: BTreeMap<(i32, i32), u32> = BTreeMap::new();
    let mut seen_clues: BTreeSet<(i32, i32)> = BTreeSet::new();
    let mut seen_opps: Vec<OpportunityKey> = Vec::new();
    let mut trail = vec![start];
    let mut total_cost = 0u32;
    let mut first_clue_cost = None;
    let mut first_action_cost = None;
    let mut second_distinct_cost = None;
    let mut longest_empty_gap = 0u32;
    let mut current_gap = 0u32;
    let mut ascent = 0u32;
    let mut exposure = 0u32;
    let mut dead_ends = 0u32;
    let mut preferred_dir: i32 = match strategy {
        WalkStrategy::LeftFirst => -1,
        WalkStrategy::RightFirst => 1,
        WalkStrategy::CueFollowing => 1,
    };

    visited.insert(start, 1);

    let observe = |p: (i32, i32),
                   seen_clues: &mut BTreeSet<(i32, i32)>,
                   seen_opps: &mut Vec<OpportunityKey>,
                   total_cost: u32,
                   first_clue_cost: &mut Option<u32>,
                   first_action_cost: &mut Option<u32>,
                   second_distinct_cost: &mut Option<u32>,
                   current_gap: &mut u32,
                   longest_empty_gap: &mut u32| {
        let mut got_action = false;
        let eye = (p.0, p.1 - 1);
        for opp in opportunities {
            if chebyshev(eye, opp.anchor) > vision_radius {
                continue;
            }
            if !has_line_of_sight(world, eye, opp.anchor) {
                continue;
            }
            if (opp.kind == OpportunityKind::VisibleClue || opp.kind.is_actionable()) && seen_clues.insert(opp.anchor) && first_clue_cost.is_none() {
                *first_clue_cost = Some(total_cost);
            }
            if opp.kind.is_actionable()
                && opp.required_tool_tier <= profile.tool_tier
                && chebyshev(p, opp.anchor) <= profile.interact_range + 2
                && !seen_opps.contains(&opp.id)
            {
                seen_opps.push(opp.id);
                got_action = true;
                if first_action_cost.is_none() {
                    *first_action_cost = Some(total_cost);
                } else if second_distinct_cost.is_none() {
                    *second_distinct_cost = Some(total_cost);
                }
            }
        }
        if got_action {
            *current_gap = 0;
        } else {
            *current_gap = (*current_gap).saturating_add(1);
            if *current_gap > *longest_empty_gap {
                *longest_empty_gap = *current_gap;
            }
        }
    };

    observe(
        pos,
        &mut seen_clues,
        &mut seen_opps,
        total_cost,
        &mut first_clue_cost,
        &mut first_action_cost,
        &mut second_distinct_cost,
        &mut current_gap,
        &mut longest_empty_gap,
    );

    let mut steps_taken = 0u32;
    let get_m = |x: i32, y: i32| world.matter(x, y);

    for _ in 0..max_steps {
        if second_distinct_cost.is_some() {
            break;
        }
        // Gather legal single-step local moves visible to the explorer.
        let mut candidates: Vec<((i32, i32), u32)> = Vec::new();
        for dx in [-1i32, 1i32] {
            for dy in -profile.step_height..=1 {
                let to = (pos.0 + dx, pos.1 + dy);
                if dy < 0 && !body_fits(pos.0, to.1, profile, get_m) {
                    continue;
                }
                if dy > 0 && !body_fits(to.0, pos.1, profile, get_m) {
                    continue;
                }
                if is_valid_stance(to.0, to.1, profile, get_m) {
                    let c = if get_m(to.0, to.1) == Some(Matter::Water) {
                        profile.walk_cost + profile.hazard_cost / 4
                    } else {
                        profile.walk_cost
                    };
                    candidates.push((to, c));
                }
            }
            // Also allow modest jump up/across visible ledges.
            for dy in -(profile.jump_height)..=0 {
                let to = (pos.0 + dx * 2, pos.1 + dy);
                if is_valid_stance(to.0, to.1, profile, get_m)
                    && check_jump_arc(pos, to, profile, get_m)
                {
                    candidates.push((to, profile.jump_cost));
                }
            }
        }
        // Safe drop down when stepping off a ledge.
        for dx in [-1i32, 1i32] {
            let tx = pos.0 + dx;
            if !body_fits(tx, pos.1, profile, get_m) {
                continue;
            }
            for dy in 2..=profile.safe_fall {
                let ty = pos.1 + dy;
                if !body_fits(tx, ty, profile, get_m) {
                    break;
                }
                if is_valid_stance(tx, ty, profile, get_m) {
                    candidates.push(((tx, ty), dy as u32 * profile.fall_cost_per_tile));
                    break;
                }
            }
        }

        if candidates.is_empty() {
            dead_ends += 1;
            break;
        }

        // Visible cue attraction (STRICTLY sightline-filtered; zero hidden coordinates!).
        let eye = (pos.0, pos.1 - 1);
        let cue_target: Option<(i32, i32)> = if strategy == WalkStrategy::CueFollowing {
            opportunities
                .iter()
                .filter(|o| o.kind.is_actionable() && !seen_opps.contains(&o.id))
                .filter(|o| chebyshev(eye, o.anchor) <= vision_radius)
                .filter(|o| has_line_of_sight(world, eye, o.anchor))
                .min_by_key(|o| (chebyshev(eye, o.anchor), o.anchor.1, o.anchor.0))
                .map(|o| o.anchor)
        } else {
            None
        };

        let next = candidates.into_iter().min_by_key(|&(to, step_c)| {
            let visits = visited.get(&to).copied().unwrap_or(0);
            let dir_bonus = if let Some(target) = cue_target {
                let before = chebyshev(pos, target);
                let after = chebyshev(to, target);
                if after < before { 0u32 } else { 40u32 }
            } else if (to.0 - pos.0).signum() == preferred_dir {
                0u32
            } else {
                25u32
            };
            (visits * 100 + dir_bonus, step_c, to.1, to.0)
        });

        let Some((to, step_c)) = next else {
            dead_ends += 1;
            break;
        };

        let prev_visits = visited.get(&to).copied().unwrap_or(0);
        if prev_visits >= 1 {
            dead_ends += 1;
            preferred_dir = -preferred_dir;
        }
        if to.1 < pos.1 {
            ascent = ascent.saturating_add((pos.1 - to.1) as u32);
        }
        if get_m(to.0, to.1) == Some(Matter::Water) {
            exposure = exposure.saturating_add(1);
        }
        pos = to;
        total_cost = total_cost.saturating_add(step_c);
        steps_taken += 1;
        *visited.entry(pos).or_insert(0) += 1;
        trail.push(pos);

        observe(
            pos,
            &mut seen_clues,
            &mut seen_opps,
            total_cost,
            &mut first_clue_cost,
            &mut first_action_cost,
            &mut second_distinct_cost,
            &mut current_gap,
            &mut longest_empty_gap,
        );
    }

    let outcome = if first_action_cost.is_some() {
        DiscoveryOutcome::Reached
    } else if opportunities.is_empty() {
        DiscoveryOutcome::NoCandidate
    } else {
        DiscoveryOutcome::BudgetExhausted
    };

    WalkMetrics {
        strategy,
        steps_taken,
        total_cost,
        first_clue_cost,
        first_action_cost,
        second_distinct_cost,
        horizontal_displacement: pos.0 - start.0,
        path_length: steps_taken,
        ascent,
        excavations: 0,
        exposure_to_danger: exposure,
        longest_empty_gap,
        return_cost: Some(total_cost), // symmetric surface walk estimate
        dead_ends,
        visited_opportunities: seen_opps,
        visible_clues_seen: seen_clues.into_iter().collect(),
        outcome,
        trail,
    }
}
