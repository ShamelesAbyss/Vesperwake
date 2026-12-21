//! Deep Country (Continental v2) chunk generator and Vesperwake-specific route oracle.
//!
//! Uses `WorldPlan` reservations to protect critical sites while carving three
//! distinct underground biomes with recognizable silhouettes, hazards, materials,
//! backgrounds, and rewards:
//! 1. Flooded Clay Chambers (`UndergroundBiomeId::FloodedClayChambers`)
//! 2. Unstable Sand Galleries (`UndergroundBiomeId::UnstableSandGalleries`)
//! 3. Deep Crystal Shale (`UndergroundBiomeId::DeepCrystalShale`)
//!
//! Also provides replayable route verification (`verify_vesper_route`, `find_vesper_route`)
//! judged directly against `VesperWorld` movement, tool tiers, and hazards.

use std::cmp::Ordering;
use std::collections::{BTreeMap, BinaryHeap};

use super::terrain::TerrainProfile;
use super::world_plan::{
    BackgroundId, DeepCellMeta, DeepHazardId, DeepMaterialId, ReservationKind, UndergroundBiomeId,
    WorldPlan,
};
use crate::genesis::{Cell, Habitat, Layer, Matter};
use crate::vesper_world::{VesperWorld, TILE_AIR, TILE_BEDROCK};

#[inline]
fn hash_u32(seed: i64, x: i32, y: i32, salt: u64) -> u32 {
    let mut z = (seed as u64)
        ^ (x as i64 as u64).wrapping_mul(0x9e37_79b9_7f4a_7c15)
        ^ (y as i64 as u64).wrapping_mul(0xbf58_476d_1ce4_e5b9)
        ^ salt.wrapping_mul(0x94d0_49bb_1331_11eb);
    z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    (z ^ (z >> 31)) as u32
}

/// Evaluate Deep Country metadata (`biome`, `material`, `background`, `hazard`, `reward_tier`)
/// in WorldForge coordinates. Directly consumable by Astra's art, tree, and sand systems.
#[inline]
pub fn cell_meta(plan: &WorldPlan, x: i32, y: i32) -> DeepCellMeta {
    let biome = plan.underground_zone_at(x, y);
    match biome {
        UndergroundBiomeId::None => DeepCellMeta::default(),
        UndergroundBiomeId::FloodedClayChambers => {
            let h = hash_u32(plan.key.seed, x.div_euclid(4), y.div_euclid(3), 0x434c_4159);
            let vein = h % 7 == 0 && (hash_u32(plan.key.seed, x, y, 0x434c_415a) % 3 == 0);
            let vein=plan.watershed.as_ref().map_or(vein,|w| w.vein(x,y));
            DeepCellMeta {
                biome,
                material: if vein {
                    DeepMaterialId::SiltCopperVein
                } else {
                    DeepMaterialId::FloodedClay
                },
                background: BackgroundId::FloodedClayVault,
                hazard: DeepHazardId::FloodPocket,
                reward_tier: 1,
            }
        }
        UndergroundBiomeId::UnstableSandGalleries => DeepCellMeta {
            biome,
            material: DeepMaterialId::UnstableSand,
            background: BackgroundId::UnstableSandArch,
            hazard: DeepHazardId::UnstableCeiling,
            reward_tier: 1,
        },
        UndergroundBiomeId::DeepCrystalShale => {
            let h = hash_u32(plan.key.seed, x.div_euclid(4), y.div_euclid(3), 0x5348_414c);
            let vein = h % 6 == 0 && (hash_u32(plan.key.seed, x, y, 0x5348_414d) % 3 == 0);
            let vein=plan.watershed.as_ref().map_or(vein,|w| w.vein(x,y));
            DeepCellMeta {
                biome,
                material: if vein {
                    DeepMaterialId::CrystalIronVein
                } else {
                    DeepMaterialId::CrystalShale
                },
                background: BackgroundId::DeepCrystalShaleCavern,
                hazard: DeepHazardId::CrystalDrop,
                reward_tier: 2,
            }
        }
    }
}

/// Evaluate one Deep Country cell in WorldForge coordinates (Y grows down).
/// Respects every `WorldPlan` reservation before applying underground biome carving.
pub fn sample_cell(base: TerrainProfile, plan: &WorldPlan, x: i32, y: i32) -> Option<Cell> {
    if let Some(w) = &plan.watershed { return w.cell(plan,x,y); }
    if !plan.key.base().contains(x, y) {
        return None;
    }
    if y >= plan.height - 2 {
        return Some(Cell {
            layer: Layer::Infernum,
            habitat: Habitat::Infernum,
            matter: Matter::Bedrock,
        });
    }

    // 1. Respect surface reservations (SpawnPlateau, AqueductSpan, EarlyDiscovery, and
    //    the narrow approach corridors connecting spawn to them).
    if let Some(surf_y) = plan.reserved_surface_y(x) {
        let in_descent_opening = plan
            .reservation(ReservationKind::DescentMouth)
            .is_some_and(|dm| dm.contains(x, y) && y >= dm.anchor_y);
        if !in_descent_opening {
            if y < surf_y {
                return Some(Cell {
                    layer: Layer::Surface,
                    habitat: Habitat::Lanternfen,
                    matter: Matter::Air,
                });
            }
            if y == surf_y {
                // Leave EarlyDiscovery as an exposed stone/mineral outcrop right at surface!
                let is_early = plan
                    .reservation(ReservationKind::EarlyDiscovery)
                    .is_some_and(|r| x == r.anchor_x);
                return Some(Cell {
                    layer: Layer::Surface,
                    habitat: Habitat::Lanternfen,
                    matter: if is_early { Matter::Stone } else { Matter::Soil },
                });
            }
            if y == surf_y + 1 {
                let is_early = plan
                    .reservation(ReservationKind::EarlyDiscovery)
                    .is_some_and(|r| x == r.anchor_x);
                if is_early {
                    return Some(Cell {
                        layer: Layer::Surface,
                        habitat: Habitat::Lanternfen,
                        matter: Matter::Stone,
                    });
                }
            }
            // Guarantee solid footing directly beneath reserved surface corridors so
            // natural caves never undercut the approach between spawn and DescentMouth.
            if y <= surf_y + 3 {
                let is_sluice_shaft = plan
                    .reservation(ReservationKind::SluiceChamber)
                    .is_some_and(|sc| sc.contains(x, y) && y >= plan.spawn_y + 2);
                if !is_sluice_shaft {
                    return Some(Cell {
                        layer: Layer::Surface,
                        habitat: Habitat::Lanternfen,
                        matter: Matter::Soil,
                    });
                }
            }
        }
    }

    // 2. Stepped, climbable DescentMouth carved cleanly into Flooded Clay Chambers
    //    with guaranteed 2-tile headroom and walkable ledges back to the surface.
    if let Some(dm) = plan.reservation(ReservationKind::DescentMouth) {
        if dm.contains(x, y) {
            let dy = y - dm.anchor_y;
            if dy >= 0 && y <= dm.bottom {
                // Zig-zag stepped stair: each step drops 1 tile with a 2-wide clear shaft.
                let stair_x = dm.anchor_x + if (dy / 4) % 2 == 0 { 0 } else { 1 };
                let in_shaft = (x == stair_x || x == stair_x - 1) && dy >= 0;
                // Carve an entrance opening at top so player can always walk straight in & climb out.
                let top_open = dy < 3 && (x - dm.anchor_x).abs() <= 1;
                if top_open || in_shaft {
                    // Place alternating foothold ledges every 2 tiles so new_traveler can jump/walk out.
                    let is_ledge = dy > 2 && dy % 2 == 0 && x == stair_x - 1;
                    if !is_ledge {
                        return Some(Cell {
                            layer: Layer::Rootlands,
                            habitat: Habitat::Sporewood,
                            matter: Matter::Air,
                        });
                    }
                    return Some(Cell {
                        layer: Layer::Rootlands,
                        habitat: Habitat::Sporewood,
                        matter: Matter::Soil,
                    });
                }
            }
        }
    }

    // 3. Sealed SluiceChamber shaft beneath AqueductSpan (stone seal at top; opened dynamically
    //    by `VesperWorld::natural()` when the Reed Regent is claimed / aqueduct restored).
    if let Some(sc) = plan.reservation(ReservationKind::SluiceChamber) {
        if sc.contains(x, y) {
            let dy = y - plan.spawn_y;
            if dy >= 2 && (x == sc.anchor_x || x == sc.anchor_x + 1) {
                if dy == 2 || dy == 3 {
                    // Seal layer broken dynamically when aqueduct sluice opens.
                    return Some(Cell {
                        layer: Layer::Surface,
                        habitat: Habitat::Lanternfen,
                        matter: Matter::Stone,
                    });
                }
                // Clear stepped drop shaft into Flooded Clay Chambers.
                let is_ledge = dy > 5 && dy % 2 == 0 && x == sc.anchor_x + 1;
                return Some(Cell {
                    layer: Layer::Rootlands,
                    habitat: Habitat::Sporewood,
                    matter: if is_ledge { Matter::Soil } else { Matter::Air },
                });
            }
        }
    }

    // 4. Protect SpawnPlateau and AqueductSpan foundation blocks from later cave passes.
    let protected_solid = plan.reservation_at(x, y).is_some_and(|k| {
        matches!(k, ReservationKind::SpawnPlateau | ReservationKind::AqueductSpan)
    }) && y >= plan.spawn_y;
    if protected_solid {
        return Some(Cell {
            layer: Layer::Surface,
            habitat: Habitat::Lanternfen,
            matter: if y <= plan.spawn_y + 2 {
                Matter::Soil
            } else {
                Matter::Stone
            },
        });
    }

    // 5. Base Continental terrain sample.
    let mut cell = base.cell(x, y)?;
    let depth = y - plan.spawn_y;
    if depth <= 5 || y >= plan.depth_bands.infernum_top_y {
        return Some(cell);
    }

    // 6. Distinct silhouettes & materials for the three playable underground biomes.
    let biome = plan.underground_zone_at(x, y);
    let seed = plan.key.seed;
    match biome {
        UndergroundBiomeId::None => Some(cell),
        UndergroundBiomeId::FloodedClayChambers => {
            // Wide, low-ceiling terraced clay basins with water pools & air bells.
            let cell_x = x.div_euclid(18);
            let cell_y = y.div_euclid(9);
            let lx = x.rem_euclid(18) - 9;
            let ly = y.rem_euclid(9) - 4;
            let chamber = (hash_u32(seed, cell_x, cell_y, 0x4643_4331) % 3) != 0;
            let oval = lx * lx + 4 * ly * ly;
            if chamber && oval < 58 {
                let water = ly >= 2;
                cell.layer = Layer::Rootlands;
                cell.habitat = Habitat::Sporewood;
                cell.matter = if water { Matter::Water } else { Matter::Air };
            } else if cell.matter == Matter::Stone && oval < 86 {
                cell.layer = Layer::Rootlands;
                cell.habitat = Habitat::Sporewood;
                cell.matter = Matter::Soil; // clay rim around flooded basins
            }
            Some(cell)
        }
        UndergroundBiomeId::UnstableSandGalleries => {
            // Tall arched galleries with sand-capped ceilings and vertical stone pillars.
            let gx = x.rem_euclid(16) - 8;
            let gy = y.rem_euclid(14) - 7;
            let pillar = gx.abs() >= 6;
            let arch = gx * gx * 2 + gy * gy < 46;
            let sand_cap = !pillar && (-6..=-4).contains(&gy);
            let open = (hash_u32(seed, x.div_euclid(16), y.div_euclid(14), 0x5553_4731) % 4) != 0;
            if open && arch && !pillar {
                cell.layer = Layer::HollowDeeps;
                cell.habitat = Habitat::HollowDeeps;
                cell.matter = Matter::Air;
            } else if sand_cap {
                cell.layer = Layer::HollowDeeps;
                cell.habitat = Habitat::HollowDeeps;
                cell.matter = Matter::Sand;
            }
            Some(cell)
        }
        UndergroundBiomeId::DeepCrystalShale => {
            // Multi-tier crystalline shale caverns with diagonal glowing mineral ribs.
            let cx = x.div_euclid(20);
            let cy = y.div_euclid(12);
            let lx = x.rem_euclid(20) - 10;
            let ly = y.rem_euclid(12) - 6;
            let diamond = lx.abs() + ly.abs() * 2;
            let active = (hash_u32(seed, cx, cy, 0x4443_5331) % 5) != 0;
            if active && diamond < 10 {
                cell.layer = Layer::HollowDeeps;
                cell.habitat = Habitat::CrystalVault;
                cell.matter = Matter::Air;
            } else if cell.matter == Matter::Stone && diamond <= 13 {
                cell.layer = Layer::HollowDeeps;
                cell.habitat = Habitat::CrystalVault;
                cell.matter = Matter::Stone;
            }
            Some(cell)
        }
    }
}

// ---------------------------------------------------------------------------
// Vesperwake-specific replayable route verifier (judged on live VesperWorld)
// ---------------------------------------------------------------------------

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum VesperStep {
    Walk { to: (i32, i32) },
    Jump { to: (i32, i32) },
    Drop { to: (i32, i32) },
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct VesperRoute {
    pub start: (i32, i32),
    pub goal: (i32, i32),
    pub steps: Vec<VesperStep>,
    pub cost: u32,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum VesperRouteError {
    InvalidStart,
    InvalidStep,
    DiagonalCornerCut,
    GoalMismatch,
    Unreachable,
    BudgetExhausted,
}

#[inline]
fn passable(w: &VesperWorld, x: i32, y: i32) -> bool {
    w.tile(x, y) == TILE_AIR
}

#[inline]
fn solid_tile(w: &VesperWorld, x: i32, y: i32) -> bool {
    let t = w.tile(x, y);
    t != TILE_AIR && t != TILE_BEDROCK || t == TILE_BEDROCK
}

#[inline]
pub fn vesper_body_fits(w: &VesperWorld, x: i32, y: i32) -> bool {
    passable(w, x, y) && passable(w, x, y - 1)
}

#[inline]
pub fn vesper_valid_stance(w: &VesperWorld, x: i32, y: i32) -> bool {
    vesper_body_fits(w, x, y) && solid_tile(w, x, y + 1)
}

/// Replay a `VesperRoute` directly against live `VesperWorld::tile()` collision.
/// Strictly checks 2-tile headroom, jump height `<= 3`, safe fall `<= 6`, and no diagonal corner cuts.
pub fn verify_vesper_route(w: &VesperWorld, route: &VesperRoute) -> Result<u32, VesperRouteError> {
    if !vesper_valid_stance(w, route.start.0, route.start.1) {
        return Err(VesperRouteError::InvalidStart);
    }
    let mut pos = route.start;
    let mut cost = 0u32;
    for &step in &route.steps {
        match step {
            VesperStep::Walk { to } => {
                let dx = to.0 - pos.0;
                let dy = to.1 - pos.1;
                if dx.abs() != 1 || !(-1..=1).contains(&dy) {
                    return Err(VesperRouteError::InvalidStep);
                }
                if dy < 0 && !vesper_body_fits(w, pos.0, to.1) {
                    return Err(VesperRouteError::DiagonalCornerCut);
                }
                if dy > 0 && !vesper_body_fits(w, to.0, pos.1) {
                    return Err(VesperRouteError::DiagonalCornerCut);
                }
                if !vesper_valid_stance(w, to.0, to.1) {
                    return Err(VesperRouteError::InvalidStep);
                }
                cost += 10;
                pos = to;
            }
            VesperStep::Jump { to } => {
                let dx = to.0 - pos.0;
                let dy = to.1 - pos.1;
                if dx.abs() > 3 || -dy > 3 || dy > 6 {
                    return Err(VesperRouteError::InvalidStep);
                }
                let apex = pos.1.min(to.1);
                let mut cy = pos.1;
                while cy > apex {
                    cy -= 1;
                    if !vesper_body_fits(w, pos.0, cy) {
                        return Err(VesperRouteError::DiagonalCornerCut);
                    }
                }
                let sx = dx.signum();
                let mut cx = pos.0;
                while cx != to.0 {
                    cx += sx;
                    if !vesper_body_fits(w, cx, apex) {
                        return Err(VesperRouteError::DiagonalCornerCut);
                    }
                }
                let mut dy_p = apex;
                while dy_p < to.1 {
                    dy_p += 1;
                    if !vesper_body_fits(w, to.0, dy_p) {
                        return Err(VesperRouteError::InvalidStep);
                    }
                }
                if !vesper_valid_stance(w, to.0, to.1) {
                    return Err(VesperRouteError::InvalidStep);
                }
                cost += 16 + dx.unsigned_abs() * 2 + dy.unsigned_abs() * 2;
                pos = to;
            }
            VesperStep::Drop { to } => {
                let dx = to.0 - pos.0;
                let dy = to.1 - pos.1;
                if dx.abs() > 1 || !(1..=6).contains(&dy) {
                    return Err(VesperRouteError::InvalidStep);
                }
                if dx != 0 && !vesper_body_fits(w, to.0, pos.1) {
                    return Err(VesperRouteError::DiagonalCornerCut);
                }
                for y in pos.1 + 1..=to.1 {
                    if !vesper_body_fits(w, to.0, y) {
                        return Err(VesperRouteError::InvalidStep);
                    }
                }
                if !vesper_valid_stance(w, to.0, to.1) {
                    return Err(VesperRouteError::InvalidStep);
                }
                cost += dy as u32 * 6;
                pos = to;
            }
        }
    }
    if pos != route.goal {
        return Err(VesperRouteError::GoalMismatch);
    }
    Ok(cost)
}

#[derive(Clone, Copy, Eq, PartialEq)]
struct Node {
    f: u32,
    g: u32,
    pos: (i32, i32),
}

impl Ord for Node {
    fn cmp(&self, other: &Self) -> Ordering {
        other
            .f
            .cmp(&self.f)
            .then_with(|| other.g.cmp(&self.g))
            .then_with(|| other.pos.1.cmp(&self.pos.1))
            .then_with(|| other.pos.0.cmp(&self.pos.0))
    }
}

impl PartialOrd for Node {
    fn partial_cmp(&self, other: &Self) -> Option<Ordering> {
        Some(self.cmp(other))
    }
}

/// Bounded deterministic A* route finder judged directly on live `VesperWorld`.
/// Every returned route is verified by `verify_vesper_route`.
pub fn find_vesper_route(
    w: &VesperWorld,
    start: (i32, i32),
    goal: (i32, i32),
    reach: i32,
    max_expansions: usize,
) -> Result<VesperRoute, VesperRouteError> {
    if !vesper_valid_stance(w, start.0, start.1) {
        return Err(VesperRouteError::InvalidStart);
    }
    let h = |p: (i32, i32)| (p.0.abs_diff(goal.0) + p.1.abs_diff(goal.1)).saturating_sub(reach as u32) * 10;
    let mut heap = BinaryHeap::new();
    let mut best: BTreeMap<(i32, i32), u32> = BTreeMap::new();
    let mut prev: BTreeMap<(i32, i32), ((i32, i32), VesperStep)> = BTreeMap::new();
    best.insert(start, 0);
    heap.push(Node { f: h(start), g: 0, pos: start });

    let mut expansions = 0usize;
    while let Some(node) = heap.pop() {
        if best.get(&node.pos).is_some_and(|&c| node.g > c) {
            continue;
        }
        if node.pos.0.abs_diff(goal.0).max(node.pos.1.abs_diff(goal.1)) <= reach as u32 {
            let mut steps = Vec::new();
            let mut cur = node.pos;
            while let Some(&(p, s)) = prev.get(&cur) {
                steps.push(s);
                cur = p;
            }
            steps.reverse();
            let route = VesperRoute {
                start,
                goal: node.pos,
                steps,
                cost: node.g,
            };
            let verified_cost = verify_vesper_route(w, &route)?;
            return Ok(VesperRoute { cost: verified_cost, ..route });
        }
        expansions += 1;
        if expansions > max_expansions {
            return Err(VesperRouteError::BudgetExhausted);
        }

        let mut try_push = |to: (i32, i32), step: VesperStep, step_cost: u32| {
            let ng = node.g.saturating_add(step_cost);
            if best.get(&to).is_some_and(|&c| c <= ng) {
                return;
            }
            best.insert(to, ng);
            prev.insert(to, (node.pos, step));
            heap.push(Node { f: ng.saturating_add(h(to)), g: ng, pos: to });
        };

        // Walk
        for dx in [-1i32, 1i32] {
            for dy in -1i32..=1i32 {
                let to = (node.pos.0 + dx, node.pos.1 + dy);
                if dy < 0 && !vesper_body_fits(w, node.pos.0, to.1) {
                    continue;
                }
                if dy > 0 && !vesper_body_fits(w, to.0, node.pos.1) {
                    continue;
                }
                if vesper_valid_stance(w, to.0, to.1) {
                    try_push(to, VesperStep::Walk { to }, 10);
                }
            }
        }
        // Drop
        for dx in [-1i32, 0i32, 1i32] {
            let tx = node.pos.0 + dx;
            if dx != 0 && !vesper_body_fits(w, tx, node.pos.1) {
                continue;
            }
            for dy in 1..=6i32 {
                let ty = node.pos.1 + dy;
                if !vesper_body_fits(w, tx, ty) {
                    break;
                }
                if vesper_valid_stance(w, tx, ty) {
                    if !(dx.abs() == 1 && dy == 1) {
                        try_push((tx, ty), VesperStep::Drop { to: (tx, ty) }, dy as u32 * 6);
                    }
                    break;
                }
            }
        }
        // Jump
        for dx in -3i32..=3i32 {
            if dx == 0 {
                continue;
            }
            for dy in -3i32..=2i32 {
                if dx.abs() == 1 && (-1..=1).contains(&dy) {
                    continue;
                }
                let to = (node.pos.0 + dx, node.pos.1 + dy);
                if !vesper_valid_stance(w, to.0, to.1) {
                    continue;
                }
                let step = VesperStep::Jump { to };
                let probe = VesperRoute {
                    start: node.pos,
                    goal: to,
                    steps: vec![step],
                    cost: 0,
                };
                if verify_vesper_route(w, &probe).is_ok() {
                    try_push(to, step, 16 + dx.unsigned_abs() * 2 + dy.unsigned_abs() * 2);
                }
            }
        }
    }
    Err(VesperRouteError::Unreachable)
}
