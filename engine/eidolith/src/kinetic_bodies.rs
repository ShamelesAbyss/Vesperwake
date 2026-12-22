//! KINETICS 2D — Deterministic rigid-body spine with swept CCD, fluid buoyancy,
//! vertical stack solver, and Resonance impact event emission.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external dependencies, MSRV 1.70+.

use crate::resonance_acoustics::ImpactTrigger;
use crate::worldforge::cosmogenesis::materials::CosmoMatter;

/// Collision shape supported by the deterministic 2D rigid-body solver.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Shape2D {
    Aabb { half_w: f32, half_h: f32 },
    Circle { radius: f32 },
}

impl Shape2D {
    pub fn half_extents(self) -> (f32, f32) {
        match self {
            Shape2D::Aabb { half_w, half_h } => (half_w.max(0.05), half_h.max(0.05)),
            Shape2D::Circle { radius } => {
                let r = radius.max(0.05);
                (r, r)
            }
        }
    }
}

/// Deterministic 2D rigid body in world-tile units (`+Y` downward).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct RigidBody2D {
    pub id: u64,
    pub shape: Shape2D,
    pub x: f32,
    pub y: f32,
    pub vx: f32,
    pub vy: f32,
    pub mass: f32,
    pub restitution: f32,
    pub friction: f32,
    pub on_ground: bool,
    pub submerged: bool,
}

/// Collision event emitted by `step_bodies_2d`, convertible directly into Resonance audio triggers.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct KineticContactEvent {
    pub body_id: u64,
    pub matter: CosmoMatter,
    pub impact_speed: f32,
    pub contact_x: i32,
    pub contact_y: i32,
}

impl KineticContactEvent {
    pub fn to_impact_trigger(
        self,
        listener_x: i32,
        listener_y: i32,
        seed: u64,
    ) -> ImpactTrigger {
        ImpactTrigger {
            matter: self.matter,
            speed: self.impact_speed,
            source_x: self.contact_x,
            source_y: self.contact_y,
            listener_x,
            listener_y,
            seed: seed ^ self.body_id.wrapping_mul(0x9E37_79B9_7F4A_7C15),
        }
    }
}

fn is_solid(matter: CosmoMatter) -> bool {
    !matches!(
        matter,
        CosmoMatter::Air
            | CosmoMatter::Water
            | CosmoMatter::Steam
            | CosmoMatter::Smoke
            | CosmoMatter::Oil
            | CosmoMatter::Corrosive
            | CosmoMatter::Lava
    )
}

fn is_liquid(matter: CosmoMatter) -> bool {
    matches!(matter, CosmoMatter::Water | CosmoMatter::Oil | CosmoMatter::Corrosive)
}

/// Advance a slice of `RigidBody2D` by one fixed timestep `dt` (seconds) using
/// sub-stepped swept CCD against solid tiles, fluid buoyancy in liquids, and
/// iterative vertical stacking between bodies.
pub fn step_bodies_2d(
    bodies: &mut [RigidBody2D],
    dt: f32,
    gravity_y: f32,
    mut sample_matter: impl FnMut(i32, i32) -> CosmoMatter,
) -> Vec<KineticContactEvent> {
    let mut events = Vec::new();
    let clamped_dt = dt.clamp(0.0, 0.05);
    if clamped_dt <= 0.0 {
        return events;
    }

    for body in bodies.iter_mut() {
        let (hw, hh) = body.shape.half_extents();
        let center_m = sample_matter(body.x.floor() as i32, body.y.floor() as i32);
        let in_liquid = is_liquid(center_m);
        body.submerged = in_liquid;

        // Gravity + Archimedes-style upward buoyancy & quadratic-lite drag in liquid
        body.vy += gravity_y * clamped_dt;
        if in_liquid {
            let density_ratio = 1.65 / body.mass.max(0.25);
            body.vy -= gravity_y * density_ratio * clamped_dt;
            let drag = (1.0 - 4.0 * clamped_dt).clamp(0.5, 1.0);
            body.vx *= drag;
            body.vy *= drag;
        }

        // Sub-step so no single swept increment moves more than 0.25 tile (anti-tunneling CCD!).
        let disp = (body.vx.abs() * clamped_dt).max(body.vy.abs() * clamped_dt);
        let substeps = ((disp / 0.25).ceil() as usize).clamp(1, 256);
        let sdt = clamped_dt / (substeps as f32);
        body.on_ground = false;

        for _ in 0..substeps {
            // Horizontal sweep
            let next_x = body.x + body.vx * sdt;
            let edge_x = if body.vx >= 0.0 {
                (next_x + hw - 0.001).floor() as i32
            } else {
                (next_x - hw + 0.001).floor() as i32
            };
            let top_y = (body.y - hh + 0.05).floor() as i32;
            let bot_y = (body.y + hh - 0.05).floor() as i32;
            let mut hit_x: Option<CosmoMatter> = None;
            let mut hit_xy = (edge_x, top_y);
            for ty in top_y..=bot_y {
                let m = sample_matter(edge_x, ty);
                if is_solid(m) {
                    hit_x = Some(m);
                    hit_xy = (edge_x, ty);
                    break;
                }
            }
            if let Some(m) = hit_x {
                let speed = body.vx.abs();
                if speed > 1.5 {
                    events.push(KineticContactEvent {
                        body_id: body.id,
                        matter: m,
                        impact_speed: speed,
                        contact_x: hit_xy.0,
                        contact_y: hit_xy.1,
                    });
                }
                if body.vx > 0.0 {
                    body.x = edge_x as f32 - hw;
                } else {
                    body.x = (edge_x + 1) as f32 + hw;
                }
                body.vx = -body.vx * body.restitution.clamp(0.0, 0.98);
                if body.vx.abs() < 0.05 {
                    body.vx = 0.0;
                }
            } else {
                body.x = next_x;
            }

            // Vertical sweep
            let next_y = body.y + body.vy * sdt;
            let edge_y = if body.vy >= 0.0 {
                (next_y + hh - 0.001).floor() as i32
            } else {
                (next_y - hh + 0.001).floor() as i32
            };
            let left_x = (body.x - hw + 0.05).floor() as i32;
            let right_x = (body.x + hw - 0.05).floor() as i32;
            let mut hit_y: Option<CosmoMatter> = None;
            let mut hit_yy = (left_x, edge_y);
            for tx in left_x..=right_x {
                let m = sample_matter(tx, edge_y);
                if is_solid(m) {
                    hit_y = Some(m);
                    hit_yy = (tx, edge_y);
                    break;
                }
            }
            if let Some(m) = hit_y {
                let speed = body.vy.abs();
                if speed > 1.5 {
                    events.push(KineticContactEvent {
                        body_id: body.id,
                        matter: m,
                        impact_speed: speed,
                        contact_x: hit_yy.0,
                        contact_y: hit_yy.1,
                    });
                }
                if body.vy >= 0.0 {
                    body.y = edge_y as f32 - hh;
                    body.on_ground = true;
                    let fric = (1.0 - body.friction.clamp(0.0, 1.0) * 6.0 * sdt).clamp(0.0, 1.0);
                    body.vx *= fric;
                } else {
                    body.y = (edge_y + 1) as f32 + hh;
                }
                let bounce = -body.vy * body.restitution.clamp(0.0, 0.98);
                body.vy = if bounce.abs() < 0.25 { 0.0 } else { bounce };
            } else {
                body.y = next_y;
            }
        }
    }

    // Deterministic body-vs-body overlap resolution (4 passes for stable vertical stacks).
    let n = bodies.len();
    for _ in 0..4 {
        for i in 0..n {
            for j in (i + 1)..n {
                let (hwi, hhi) = bodies[i].shape.half_extents();
                let (hwj, hhj) = bodies[j].shape.half_extents();
                let dx = bodies[j].x - bodies[i].x;
                let dy = bodies[j].y - bodies[i].y;
                let overlap_x = (hwi + hwj) - dx.abs();
                let overlap_y = (hhi + hhj) - dy.abs();
                if overlap_x > 0.0 && overlap_y > 0.0 {
                    if overlap_y <= overlap_x {
                        let sign = if dy >= 0.0 { 1.0 } else { -1.0 };
                        // Lower body supported by ground absorbs less shift for rock-solid stacks.
                        let (lower_idx, upper_idx) = if sign > 0.0 { (j, i) } else { (i, j) };
                        if bodies[lower_idx].on_ground {
                            bodies[upper_idx].y -= overlap_y;
                            if bodies[upper_idx].vy > 0.0 {
                                bodies[upper_idx].vy = 0.0;
                            }
                            bodies[upper_idx].on_ground = true;
                        } else {
                            let half = overlap_y * 0.5;
                            bodies[i].y -= sign * half;
                            bodies[j].y += sign * half;
                            let avg_vy = (bodies[i].vy + bodies[j].vy) * 0.5;
                            bodies[i].vy = avg_vy;
                            bodies[j].vy = avg_vy;
                        }
                    } else {
                        let sign = if dx >= 0.0 { 1.0 } else { -1.0 };
                        let half = overlap_x * 0.5;
                        bodies[i].x -= sign * half;
                        bodies[j].x += sign * half;
                    }
                }
            }
        }
    }

    events
}

/// Breakable structural link between two body indices in a `RigidBody2D` slice.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct BreakableLink {
    pub body_a: usize,
    pub body_b: usize,
    pub rest_len: f32,
    pub max_tension: f32,
    pub broken: bool,
}

/// Enforce spring/distance tension on unbroken links; snaps links when tension
/// exceeds `max_tension` and emits deterministic fracture contact events.
pub fn solve_breakable_links(
    bodies: &mut [RigidBody2D],
    links: &mut [BreakableLink],
    stiffness: f32,
) -> Vec<KineticContactEvent> {
    let mut events = Vec::new();
    let k = stiffness.clamp(0.0, 1.0);
    for link in links.iter_mut() {
        if link.broken || link.body_a >= bodies.len() || link.body_b >= bodies.len() || link.body_a == link.body_b {
            continue;
        }
        let a = bodies[link.body_a];
        let b = bodies[link.body_b];
        let dx = b.x - a.x;
        let dy = b.y - a.y;
        let dist = (dx * dx + dy * dy).sqrt().max(1e-5);
        let stretch = dist - link.rest_len;
        if stretch.abs() > link.max_tension {
            link.broken = true;
            events.push(KineticContactEvent {
                body_id: a.id ^ b.id,
                matter: CosmoMatter::Timber,
                impact_speed: (stretch.abs() * 6.0).clamp(2.0, 16.0),
                contact_x: ((a.x + b.x) * 0.5).floor() as i32,
                contact_y: ((a.y + b.y) * 0.5).floor() as i32,
            });
            continue;
        }
        let nx = dx / dist;
        let ny = dy / dist;
        let corr = stretch * 0.5 * k;
        bodies[link.body_a].x += nx * corr;
        bodies[link.body_a].y += ny * corr;
        bodies[link.body_b].x -= nx * corr;
        bodies[link.body_b].y -= ny * corr;
    }
    events
}

/// Deterministic fixed-step raycast against solid tiles (`max_dist` in tile units).
pub fn raycast_tiles(
    ox: f32,
    oy: f32,
    dx: f32,
    dy: f32,
    max_dist: f32,
    mut sample_matter: impl FnMut(i32, i32) -> CosmoMatter,
) -> Option<(i32, i32, CosmoMatter, f32)> {
    let len = (dx * dx + dy * dy).sqrt();
    if !len.is_finite() || len < 1e-6 || max_dist <= 0.0 {
        return None;
    }
    let ux = dx / len;
    let uy = dy / len;
    let step = 0.25f32;
    let mut t = 0.0f32;
    while t <= max_dist {
        let tx = (ox + ux * t).floor() as i32;
        let ty = (oy + uy * t).floor() as i32;
        let m = sample_matter(tx, ty);
        if is_solid(m) {
            return Some((tx, ty, m, t));
        }
        t += step;
    }
    None
}

/// Axis-aligned sensor zone emitting deduplicated enter/exit transitions.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct TriggerZone {
    pub id: u64,
    pub x_min: f32,
    pub y_min: f32,
    pub x_max: f32,
    pub y_max: f32,
}

#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub enum TriggerEvent {
    Enter { zone_id: u64, body_id: u64 },
    Exit { zone_id: u64, body_id: u64 },
}

#[derive(Debug, Default)]
pub struct TriggerTracker {
    inside: std::collections::BTreeSet<(u64, u64)>,
}

impl TriggerTracker {
    pub fn update(&mut self, zones: &[TriggerZone], bodies: &[RigidBody2D]) -> Vec<TriggerEvent> {
        let mut out = Vec::new();
        let mut now = std::collections::BTreeSet::new();
        for z in zones {
            for b in bodies {
                if b.x >= z.x_min && b.x <= z.x_max && b.y >= z.y_min && b.y <= z.y_max {
                    now.insert((z.id, b.id));
                    if !self.inside.contains(&(z.id, b.id)) {
                        out.push(TriggerEvent::Enter { zone_id: z.id, body_id: b.id });
                    }
                }
            }
        }
        for &(zone_id, body_id) in &self.inside {
            if !now.contains(&(zone_id, body_id)) {
                out.push(TriggerEvent::Exit { zone_id, body_id });
            }
        }
        self.inside = now;
        out
    }
}

/// Wake resting bodies within `radius` tiles of a terrain edit so they settle naturally.
pub fn wake_bodies_near_edit(bodies: &mut [RigidBody2D], edit_x: i32, edit_y: i32, radius: f32) -> usize {
    let r2 = radius * radius;
    let mut woken = 0usize;
    for b in bodies.iter_mut() {
        let dx = b.x - (edit_x as f32 + 0.5);
        let dy = b.y - (edit_y as f32 + 0.5);
        if dx * dx + dy * dy <= r2 && b.on_ground {
            b.on_ground = false;
            b.vy = b.vy.max(0.01);
            woken += 1;
        }
    }
    woken
}

/// Serialize `RigidBody2D` slice deterministically (`EK2D` v1) for mid-flight save/reopen.
pub fn serialize_bodies(bodies: &[RigidBody2D]) -> Vec<u8> {
    let mut out = Vec::with_capacity(12 + bodies.len() * 44);
    out.extend_from_slice(b"EK2D");
    out.extend_from_slice(&1u32.to_le_bytes());
    out.extend_from_slice(&(bodies.len() as u32).to_le_bytes());
    for b in bodies {
        out.extend_from_slice(&b.id.to_le_bytes());
        match b.shape {
            Shape2D::Aabb { half_w, half_h } => {
                out.push(0);
                out.extend_from_slice(&half_w.to_le_bytes());
                out.extend_from_slice(&half_h.to_le_bytes());
            }
            Shape2D::Circle { radius } => {
                out.push(1);
                out.extend_from_slice(&radius.to_le_bytes());
                out.extend_from_slice(&0.0f32.to_le_bytes());
            }
        }
        out.extend_from_slice(&b.x.to_le_bytes());
        out.extend_from_slice(&b.y.to_le_bytes());
        out.extend_from_slice(&b.vx.to_le_bytes());
        out.extend_from_slice(&b.vy.to_le_bytes());
        out.extend_from_slice(&b.mass.to_le_bytes());
        out.extend_from_slice(&b.restitution.to_le_bytes());
        out.extend_from_slice(&b.friction.to_le_bytes());
        let flags = (u8::from(b.on_ground)) | (u8::from(b.submerged) << 1);
        out.push(flags);
    }
    out
}

/// Deserialize `EK2D` v1 rigid bodies with strict header/length validation.
pub fn deserialize_bodies(bytes: &[u8]) -> Result<Vec<RigidBody2D>, &'static str> {
    const REC: usize = 8 + 1 + 8 + 28 + 1;
    if bytes.len() < 12 || &bytes[0..4] != b"EK2D" {
        return Err("invalid EK2D magic or truncated header");
    }
    let ver = u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]);
    if ver != 1 {
        return Err("unsupported EK2D version");
    }
    let count = u32::from_le_bytes([bytes[8], bytes[9], bytes[10], bytes[11]]) as usize;
    let expected = count
        .checked_mul(REC)
        .and_then(|n| n.checked_add(12))
        .ok_or("EK2D size overflow")?;
    if bytes.len() != expected {
        return Err("EK2D byte length mismatch");
    }
    let rd_f32 = |o: usize| f32::from_le_bytes([bytes[o], bytes[o + 1], bytes[o + 2], bytes[o + 3]]);
    let mut out = Vec::with_capacity(count);
    for i in 0..count {
        let mut o = 12 + i * REC;
        let id = u64::from_le_bytes([
            bytes[o], bytes[o + 1], bytes[o + 2], bytes[o + 3],
            bytes[o + 4], bytes[o + 5], bytes[o + 6], bytes[o + 7],
        ]);
        o += 8;
        let kind = bytes[o];
        o += 1;
        let p0 = rd_f32(o);
        let p1 = rd_f32(o + 4);
        o += 8;
        let shape = match kind {
            0 => Shape2D::Aabb { half_w: p0, half_h: p1 },
            1 => Shape2D::Circle { radius: p0 },
            _ => return Err("unknown EK2D shape kind"),
        };
        let x = rd_f32(o);
        let y = rd_f32(o + 4);
        let vx = rd_f32(o + 8);
        let vy = rd_f32(o + 12);
        let mass = rd_f32(o + 16);
        let restitution = rd_f32(o + 20);
        let friction = rd_f32(o + 24);
        let flags = bytes[o + 28];
        out.push(RigidBody2D {
            id,
            shape,
            x,
            y,
            vx,
            vy,
            mass,
            restitution,
            friction,
            on_ground: (flags & 1) != 0,
            submerged: (flags & 2) != 0,
        });
    }
    Ok(out)
}
