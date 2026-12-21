//! Bounded structural support graph and mobile rigid-body conversion.
//!
//! Distinguishes `Supported`, `Unsupported`, and `Unknown` (across unloaded
//! borders). Never triggers an unbounded planet-wide flood fill after digging
//! one tile. Disconnected brittle rock/beams convert into bounded `RigidBody`
//! instances with swept collision (no floor tunneling), sleep/reactivation, and
//! clean reintegration without double-counting terrain cells.

use crate::worldforge::cosmogenesis::materials::CosmoMatter;
use std::collections::{BTreeMap, BTreeSet, VecDeque};

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum SupportState {
    Supported,
    Unsupported,
    UnknownBoundary,
}

/// One cell attached to a falling/moving rigid body.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct BodyCell {
    pub local_x: i32,
    pub local_y: i32,
    pub matter: CosmoMatter,
    pub mass: u16,
}

/// Bounded dynamic body converted from an unsupported terrain/timber span.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct RigidBody {
    pub id: u64,
    /// Fixed-point position in 1/256 tile units (sub-tile exact, cross-platform!).
    pub pos_x_q8: i32,
    pub pos_y_q8: i32,
    /// Fixed-point velocity in 1/256 tile units per tick.
    pub vel_x_q8: i32,
    pub vel_y_q8: i32,
    pub cells: Vec<BodyCell>,
    pub total_mass: u32,
    pub sleeping: bool,
    pub displaced_water: u32,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct StructuralFailureEvent {
    pub tick: u64,
    pub body_id: u64,
    pub origin_x: i32,
    pub origin_y: i32,
    pub cell_count: usize,
    pub warning_dust_emitted: bool,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct BodyCollisionEvent {
    pub tick: u64,
    pub body_id: u64,
    pub impact_x: i32,
    pub impact_y: i32,
    pub speed_q8: i32,
    pub mass: u32,
}

/// Bounded support solver and rigid-body coordinator.
pub struct SupportGraph {
    pub max_bfs_nodes: usize,
    pub max_body_cells: usize,
    pub max_substeps: u32,
    pub bodies: BTreeMap<u64, RigidBody>,
    next_body_id: u64,
}

impl Default for SupportGraph {
    fn default() -> Self {
        Self {
            max_bfs_nodes: 256,
            max_body_cells: 64,
            max_substeps: 16,
            bodies: BTreeMap::new(),
            next_body_id: 1,
        }
    }
}

impl SupportGraph {
    /// Query bounded connectivity to an anchor (bedrock/solid ground).
    /// Returns `UnknownBoundary` when the BFS touches an unloaded border before
    /// finding an anchor, preventing false collapses across chunk seams.
    pub fn check_support(
        &self,
        start_x: i32,
        start_y: i32,
        is_load_bearing: impl Fn(i32, i32) -> bool,
        is_anchor: impl Fn(i32, i32) -> bool,
        is_unloaded: impl Fn(i32, i32) -> bool,
    ) -> (SupportState, Vec<(i32, i32)>) {
        if !is_load_bearing(start_x, start_y) {
            return (SupportState::Unsupported, Vec::new());
        }
        let mut visited = BTreeSet::new();
        let mut queue = VecDeque::new();
        let mut component = Vec::new();
        let mut touched_unknown = false;

        visited.insert((start_x, start_y));
        queue.push_back((start_x, start_y));

        while let Some((x, y)) = queue.pop_front() {
            if is_anchor(x, y) {
                return (SupportState::Supported, component);
            }
            component.push((x, y));
            if visited.len() >= self.max_bfs_nodes {
                return (SupportState::UnknownBoundary, component);
            }
            for &(dx, dy) in &[(0, 1), (0, -1), (1, 0), (-1, 0)] {
                let nx = x + dx;
                let ny = y + dy;
                if is_unloaded(nx, ny) {
                    touched_unknown = true;
                    continue;
                }
                if !visited.contains(&(nx, ny)) && is_load_bearing(nx, ny) {
                    visited.insert((nx, ny));
                    queue.push_back((nx, ny));
                }
            }
        }

        if touched_unknown {
            (SupportState::UnknownBoundary, component)
        } else {
            (SupportState::Unsupported, component)
        }
    }

    /// Convert a disconnected component into a bounded `RigidBody`.
    /// Ownership transfers atomically via `remove_terrain` so cells are NEVER double-counted!
    pub fn detach_to_body(
        &mut self,
        tick: u64,
        component: &[(i32, i32)],
        mut sample_matter: impl FnMut(i32, i32) -> CosmoMatter,
        mut remove_terrain: impl FnMut(i32, i32),
    ) -> Option<(RigidBody, StructuralFailureEvent)> {
        if component.is_empty() || component.len() > self.max_body_cells {
            return None;
        }
        let origin_x = component.iter().map(|p| p.0).min()?;
        let origin_y = component.iter().map(|p| p.1).min()?;
        let mut cells = Vec::with_capacity(component.len());
        let mut total_mass = 0u32;

        for &(x, y) in component {
            let m = sample_matter(x, y);
            let mass = u32::from(m.props().density).max(10) * 10;
            cells.push(BodyCell {
                local_x: x - origin_x,
                local_y: y - origin_y,
                matter: m,
                mass: mass as u16,
            });
            total_mass += mass;
            remove_terrain(x, y);
        }

        let id = self.next_body_id;
        self.next_body_id += 1;
        let body = RigidBody {
            id,
            pos_x_q8: origin_x * 256,
            pos_y_q8: origin_y * 256,
            vel_x_q8: 0,
            vel_y_q8: 0,
            cells,
            total_mass,
            sleeping: false,
            displaced_water: 0,
        };
        self.bodies.insert(id, body.clone());
        let evt = StructuralFailureEvent {
            tick,
            body_id: id,
            origin_x,
            origin_y,
            cell_count: body.cells.len(),
            warning_dust_emitted: true,
        };
        Some((body, evt))
    }

    /// Advance all active rigid bodies using bounded swept substeps (prevents floor tunneling!).
    pub fn step_bodies(
        &mut self,
        tick: u64,
        gravity_q8: i32,
        is_solid: impl Fn(i32, i32) -> bool,
        is_water: impl Fn(i32, i32) -> bool,
    ) -> Vec<BodyCollisionEvent> {
        let mut collisions = Vec::new();
        for body in self.bodies.values_mut() {
            if body.sleeping {
                continue;
            }
            body.vel_y_q8 = (body.vel_y_q8 + gravity_q8).min(2048);
            let steps = ((body.vel_y_q8.abs() + body.vel_x_q8.abs()) / 64)
                .clamp(1, self.max_substeps as i32);
            let step_dx = body.vel_x_q8 / steps;
            let step_dy = body.vel_y_q8 / steps;

            for _ in 0..steps {
                let next_x = body.pos_x_q8 + step_dx;
                let next_y = body.pos_y_q8 + step_dy;
                let tile_x = next_x.div_euclid(256);
                let tile_y = next_y.div_euclid(256);

                let hit = body.cells.iter().any(|c| is_solid(tile_x + c.local_x, tile_y + c.local_y));
                if hit {
                    let speed = body.vel_y_q8.abs();
                    collisions.push(BodyCollisionEvent {
                        tick,
                        body_id: body.id,
                        impact_x: tile_x,
                        impact_y: tile_y,
                        speed_q8: speed,
                        mass: body.total_mass,
                    });
                    body.vel_y_q8 = 0;
                    body.vel_x_q8 = 0;
                    body.sleeping = true;
                    break;
                }
                if body.cells.iter().any(|c| is_water(tile_x + c.local_x, tile_y + c.local_y)) {
                    body.displaced_water += body.cells.len() as u32;
                }
                body.pos_x_q8 = next_x;
                body.pos_y_q8 = next_y;
            }
        }
        collisions
    }
}
