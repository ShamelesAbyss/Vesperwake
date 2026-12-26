//! PROJECTILE SUPREMACY — Bounded zero-allocation multi-projectile engine for EIDOLITH v0.4.0.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.
//! Supports all 13 projectile archetypes simultaneously with swept CCD anti-tunneling,
//! piercing, ricochets, homing, shield interception, melee deflection, precision parry
//! reflection, terrain-occluded AoE blasts, elemental payloads, and formation generators.

use crate::combat::{has_terrain_los, Element, StatusKind};
use crate::kinetics_v2::{sweep_circle_aabb_toi, TerrainQuery2D, TileSurface2D, UniformSpatialHash2D};

/// All 13 core projectile archetypes supported concurrently in `ProjectileWorld2D`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum ProjectileKind {
    Arrow = 0,
    CrossbowBolt = 1,
    ThrownWeapon = 2,
    MagicBolt = 3,
    Fireball = 4,
    IceProjectile = 5,
    LightningBolt = 6,
    EnemyProjectile = 7,
    BossPatternOrb = 8,
    GrapplingHookHead = 9,
    ExplosiveProjectile = 10,
    FallingDebris = 11,
    EnvironmentalHazard = 12,
}

impl ProjectileKind {
    pub const COUNT: usize = 13;

    pub const fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::CrossbowBolt,
            2 => Self::ThrownWeapon,
            3 => Self::MagicBolt,
            4 => Self::Fireball,
            5 => Self::IceProjectile,
            6 => Self::LightningBolt,
            7 => Self::EnemyProjectile,
            8 => Self::BossPatternOrb,
            9 => Self::GrapplingHookHead,
            10 => Self::ExplosiveProjectile,
            11 => Self::FallingDebris,
            12 => Self::EnvironmentalHazard,
            _ => Self::Arrow,
        }
    }
}

/// Behavior bit flags for a projectile slot.
pub const PROJ_FLAG_GRAVITY_ENABLED: u32 = 1 << 0;
pub const PROJ_FLAG_ALLOW_TERRAIN_PHASE: u32 = 1 << 1;
pub const PROJ_FLAG_RICOCHET: u32 = 1 << 2;
pub const PROJ_FLAG_HOMING: u32 = 1 << 3;
pub const PROJ_FLAG_BLOCKABLE: u32 = 1 << 4;
pub const PROJ_FLAG_PARRYABLE: u32 = 1 << 5;
pub const PROJ_FLAG_DEFLECTABLE_MELEE: u32 = 1 << 6;
pub const PROJ_FLAG_EXPLODE_ON_HIT: u32 = 1 << 7;
pub const PROJ_FLAG_EXPLODE_ON_EXPIRE: u32 = 1 << 8;
pub const PROJ_FLAG_STICKS_IN_TERRAIN: u32 = 1 << 9;
pub const PROJ_FLAG_FLUID_DRAG: u32 = 1 << 10;

/// Generational handle referencing a projectile slot.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct ProjectileHandle {
    pub index: u32,
    pub generation: u32,
}

/// Spawn parameters for one projectile instance.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ProjectileSpec {
    pub kind: ProjectileKind,
    pub element: Element,
    pub owner_id: u32,
    pub faction: u8,
    pub x: f32,
    pub y: f32,
    pub vx: f32,
    pub vy: f32,
    pub ax: f32,
    pub ay: f32,
    pub radius: f32,
    pub damage: f32,
    pub poise_damage: f32,
    pub knockback: f32,
    pub life_ticks: u16,
    pub pierce_remaining: u8,
    pub bounces_remaining: u8,
    pub ricochet_damp: f32,
    pub homing_range: f32,
    pub homing_turn_rate: f32,
    pub aoe_radius: f32,
    pub status_apply: Option<(StatusKind, u16, f32)>,
    pub flags: u32,
}

impl ProjectileSpec {
    pub fn arrow(owner_id: u32, faction: u8, x: f32, y: f32, vx: f32, vy: f32) -> Self {
        Self {
            kind: ProjectileKind::Arrow,
            element: Element::Physical,
            owner_id,
            faction,
            x,
            y,
            vx,
            vy,
            ax: 0.0,
            ay: 14.0,
            radius: 0.16,
            damage: 18.0,
            poise_damage: 10.0,
            knockback: 4.5,
            life_ticks: 240,
            pierce_remaining: 0,
            bounces_remaining: 0,
            ricochet_damp: 0.72,
            homing_range: 0.0,
            homing_turn_rate: 0.0,
            aoe_radius: 0.0,
            status_apply: None,
            flags: PROJ_FLAG_GRAVITY_ENABLED
                | PROJ_FLAG_BLOCKABLE
                | PROJ_FLAG_PARRYABLE
                | PROJ_FLAG_DEFLECTABLE_MELEE
                | PROJ_FLAG_STICKS_IN_TERRAIN
                | PROJ_FLAG_FLUID_DRAG,
        }
    }

    pub fn preset(
        kind: ProjectileKind,
        owner_id: u32,
        faction: u8,
        x: f32,
        y: f32,
        vx: f32,
        vy: f32,
    ) -> Self {
        let mut s = Self::arrow(owner_id, faction, x, y, vx, vy);
        s.kind = kind;
        match kind {
            ProjectileKind::Arrow => {}
            ProjectileKind::CrossbowBolt => {
                s.ay = 6.5;
                s.damage = 28.0;
                s.pierce_remaining = 1;
                s.radius = 0.14;
            }
            ProjectileKind::ThrownWeapon => {
                s.ay = 20.0;
                s.damage = 24.0;
                s.poise_damage = 18.0;
                s.radius = 0.28;
            }
            ProjectileKind::MagicBolt => {
                s.element = Element::Arcane;
                s.ay = 0.0;
                s.flags = PROJ_FLAG_BLOCKABLE | PROJ_FLAG_PARRYABLE | PROJ_FLAG_HOMING;
                s.homing_range = 10.0;
                s.homing_turn_rate = 3.2;
                s.damage = 20.0;
            }
            ProjectileKind::Fireball => {
                s.element = Element::Fire;
                s.ay = 4.0;
                s.radius = 0.30;
                s.aoe_radius = 2.6;
                s.damage = 32.0;
                s.status_apply = Some((StatusKind::Burn, 180, 4.5));
                s.flags = PROJ_FLAG_GRAVITY_ENABLED
                    | PROJ_FLAG_EXPLODE_ON_HIT
                    | PROJ_FLAG_EXPLODE_ON_EXPIRE
                    | PROJ_FLAG_BLOCKABLE;
            }
            ProjectileKind::IceProjectile => {
                s.element = Element::Ice;
                s.ay = 0.0;
                s.radius = 0.22;
                s.damage = 22.0;
                s.status_apply = Some((StatusKind::Chill, 180, 2.5));
                s.flags = PROJ_FLAG_RICOCHET | PROJ_FLAG_BLOCKABLE | PROJ_FLAG_PARRYABLE;
                s.bounces_remaining = 2;
            }
            ProjectileKind::LightningBolt => {
                s.element = Element::Lightning;
                s.ay = 0.0;
                s.radius = 0.18;
                s.damage = 26.0;
                s.pierce_remaining = 3;
                s.status_apply = Some((StatusKind::Shock, 150, 4.0));
                s.flags = PROJ_FLAG_BLOCKABLE;
            }
            ProjectileKind::EnemyProjectile => {
                s.ay = 0.0;
                s.radius = 0.24;
                s.damage = 16.0;
                s.flags = PROJ_FLAG_BLOCKABLE | PROJ_FLAG_PARRYABLE | PROJ_FLAG_DEFLECTABLE_MELEE;
            }
            ProjectileKind::BossPatternOrb => {
                s.element = Element::Void;
                s.ay = 0.0;
                s.radius = 0.32;
                s.damage = 24.0;
                s.life_ticks = 300;
                s.flags = PROJ_FLAG_BLOCKABLE | PROJ_FLAG_PARRYABLE | PROJ_FLAG_DEFLECTABLE_MELEE;
            }
            ProjectileKind::GrapplingHookHead => {
                s.ay = 18.0;
                s.radius = 0.20;
                s.damage = 6.0;
                s.flags = PROJ_FLAG_GRAVITY_ENABLED | PROJ_FLAG_STICKS_IN_TERRAIN;
            }
            ProjectileKind::ExplosiveProjectile => {
                s.element = Element::Fire;
                s.ay = 22.0;
                s.radius = 0.28;
                s.aoe_radius = 3.5;
                s.damage = 46.0;
                s.poise_damage = 36.0;
                s.flags = PROJ_FLAG_GRAVITY_ENABLED
                    | PROJ_FLAG_EXPLODE_ON_HIT
                    | PROJ_FLAG_EXPLODE_ON_EXPIRE
                    | PROJ_FLAG_RICOCHET;
                s.bounces_remaining = 1;
            }
            ProjectileKind::FallingDebris => {
                s.ay = 30.0;
                s.radius = 0.36;
                s.damage = 26.0;
                s.poise_damage = 30.0;
                s.flags = PROJ_FLAG_GRAVITY_ENABLED | PROJ_FLAG_BLOCKABLE;
            }
            ProjectileKind::EnvironmentalHazard => {
                s.element = Element::Venom;
                s.ay = 2.0;
                s.radius = 0.40;
                s.damage = 14.0;
                s.aoe_radius = 1.6;
                s.status_apply = Some((StatusKind::Venom, 180, 3.0));
                s.flags = PROJ_FLAG_EXPLODE_ON_EXPIRE;
            }
        }
        s
    }
}

/// Target descriptor passed into `ProjectileWorld2D::step`.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ProjectileTarget2D {
    pub id: u32,
    pub faction: u8,
    pub x: f32,
    pub y: f32,
    pub half_w: f32,
    pub half_h: f32,
    pub shield_active: bool,
    pub parry_active: bool,
    pub shield_dir_x: f32,
    pub shield_dir_y: f32,
    pub shield_half_arc_cos: f32,
    pub melee_deflect_active: bool,
    pub alive: bool,
}

/// Environmental reaction emitted by elemental impacts/explosions for WorldForge Living Terrain.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum TerrainReactionKind {
    Ignite = 0,
    Freeze = 1,
    ScorchBlast = 2,
    WetSplash = 3,
    Fracture = 4,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct TerrainReactionRequest {
    pub tile_x: i32,
    pub tile_y: i32,
    pub radius: f32,
    pub kind: TerrainReactionKind,
}

/// Authoritative events emitted by projectile simulation.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum ProjectileEvent {
    HitTarget {
        handle: ProjectileHandle,
        kind: ProjectileKind,
        element: Element,
        owner_id: u32,
        target_id: u32,
        damage: f32,
        poise_damage: f32,
        knockback_x: f32,
        knockback_y: f32,
        x: f32,
        y: f32,
        status_apply: Option<(StatusKind, u16, f32)>,
    },
    HitTerrain {
        handle: ProjectileHandle,
        kind: ProjectileKind,
        tile_x: i32,
        tile_y: i32,
        x: f32,
        y: f32,
        normal_x: f32,
        normal_y: f32,
        stuck: bool,
    },
    Ricocheted {
        handle: ProjectileHandle,
        x: f32,
        y: f32,
        bounces_left: u8,
    },
    ShieldBlocked {
        handle: ProjectileHandle,
        target_id: u32,
        x: f32,
        y: f32,
    },
    ParryReflected {
        handle: ProjectileHandle,
        new_owner_id: u32,
        target_id: u32,
        x: f32,
        y: f32,
    },
    MeleeDeflected {
        handle: ProjectileHandle,
        target_id: u32,
        x: f32,
        y: f32,
    },
    Exploded {
        handle: ProjectileHandle,
        element: Element,
        x: f32,
        y: f32,
        radius: f32,
        targets_hit: u32,
    },
    GrappleAnchored {
        handle: ProjectileHandle,
        owner_id: u32,
        anchor_x: f32,
        anchor_y: f32,
    },
    Expired {
        handle: ProjectileHandle,
        kind: ProjectileKind,
    },
}

/// Snapshot view for renderers / HUD / JNI batch reads.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ProjectileSnapshot {
    pub handle: ProjectileHandle,
    pub kind: ProjectileKind,
    pub element: Element,
    pub faction: u8,
    pub x: f32,
    pub y: f32,
    pub vx: f32,
    pub vy: f32,
    pub radius: f32,
    pub stuck: bool,
}

/// Bounded zero-allocation SoA multi-projectile pool.
pub struct ProjectileWorld2D {
    capacity: usize,
    alive: Vec<bool>,
    stuck: Vec<bool>,
    generations: Vec<u32>,
    free_list: Vec<u32>,

    kind: Vec<ProjectileKind>,
    element: Vec<Element>,
    owner_id: Vec<u32>,
    faction: Vec<u8>,
    x: Vec<f32>,
    y: Vec<f32>,
    vx: Vec<f32>,
    vy: Vec<f32>,
    ax: Vec<f32>,
    ay: Vec<f32>,
    radius: Vec<f32>,
    damage: Vec<f32>,
    poise_damage: Vec<f32>,
    knockback: Vec<f32>,
    life_ticks: Vec<u16>,
    pierce_remaining: Vec<u8>,
    bounces_remaining: Vec<u8>,
    ricochet_damp: Vec<f32>,
    homing_range: Vec<f32>,
    homing_turn_rate: Vec<f32>,
    aoe_radius: Vec<f32>,
    status_apply: Vec<Option<(StatusKind, u16, f32)>>,
    flags: Vec<u32>,
    hit_ring: Vec<[u32; 8]>,
    hit_ring_pos: Vec<u8>,

    active_count: usize,
    target_hash: UniformSpatialHash2D,
    proj_hash: UniformSpatialHash2D,
    query_scratch: Vec<u32>,
    aoe_scratch: Vec<u32>,

    pub events: Vec<ProjectileEvent>,
    pub terrain_reactions: Vec<TerrainReactionRequest>,
}

impl ProjectileWorld2D {
    pub const DEFAULT_CAPACITY: usize = 2048;
    pub const MAX_CAPACITY: usize = 8192;

    pub fn new(capacity: usize) -> Self {
        let cap = capacity.clamp(16, Self::MAX_CAPACITY);
        Self {
            capacity: cap,
            alive: vec![false; cap],
            stuck: vec![false; cap],
            generations: vec![0; cap],
            free_list: (0..cap as u32).rev().collect(),
            kind: vec![ProjectileKind::Arrow; cap],
            element: vec![Element::Physical; cap],
            owner_id: vec![0; cap],
            faction: vec![0; cap],
            x: vec![0.0; cap],
            y: vec![0.0; cap],
            vx: vec![0.0; cap],
            vy: vec![0.0; cap],
            ax: vec![0.0; cap],
            ay: vec![0.0; cap],
            radius: vec![0.16; cap],
            damage: vec![0.0; cap],
            poise_damage: vec![0.0; cap],
            knockback: vec![0.0; cap],
            life_ticks: vec![0; cap],
            pierce_remaining: vec![0; cap],
            bounces_remaining: vec![0; cap],
            ricochet_damp: vec![0.7; cap],
            homing_range: vec![0.0; cap],
            homing_turn_rate: vec![0.0; cap],
            aoe_radius: vec![0.0; cap],
            status_apply: vec![None; cap],
            flags: vec![0; cap],
            hit_ring: vec![[u32::MAX; 8]; cap],
            hit_ring_pos: vec![0; cap],
            active_count: 0,
            target_hash: UniformSpatialHash2D::new(4.0, 512, 512),
            proj_hash: UniformSpatialHash2D::new(4.0, 1024, cap),
            query_scratch: Vec::with_capacity(64),
            aoe_scratch: Vec::with_capacity(64),
            events: Vec::with_capacity(256),
            terrain_reactions: Vec::with_capacity(64),
        }
    }

    pub fn capacity(&self) -> usize {
        self.capacity
    }

    pub fn active_count(&self) -> usize {
        self.active_count
    }

    pub fn clear(&mut self) {
        self.alive.fill(false);
        self.stuck.fill(false);
        self.free_list.clear();
        for idx in (0..self.capacity as u32).rev() {
            self.free_list.push(idx);
        }
        self.active_count = 0;
        self.events.clear();
        self.terrain_reactions.clear();
    }

    pub fn spawn(&mut self, spec: ProjectileSpec) -> Option<ProjectileHandle> {
        let idx = self.free_list.pop()?;
        let i = idx as usize;
        let gen = self.generations[i].wrapping_add(1).max(1);
        self.generations[i] = gen;
        self.alive[i] = true;
        self.stuck[i] = false;
        self.kind[i] = spec.kind;
        self.element[i] = spec.element;
        self.owner_id[i] = spec.owner_id;
        self.faction[i] = spec.faction;
        self.x[i] = spec.x;
        self.y[i] = spec.y;
        self.vx[i] = spec.vx;
        self.vy[i] = spec.vy;
        self.ax[i] = spec.ax;
        self.ay[i] = spec.ay;
        self.radius[i] = spec.radius.clamp(0.04, 2.0);
        self.damage[i] = spec.damage.max(0.0);
        self.poise_damage[i] = spec.poise_damage.max(0.0);
        self.knockback[i] = spec.knockback;
        self.life_ticks[i] = spec.life_ticks.max(1);
        self.pierce_remaining[i] = spec.pierce_remaining;
        self.bounces_remaining[i] = spec.bounces_remaining;
        self.ricochet_damp[i] = spec.ricochet_damp.clamp(0.1, 1.0);
        self.homing_range[i] = spec.homing_range.max(0.0);
        self.homing_turn_rate[i] = spec.homing_turn_rate.max(0.0);
        self.aoe_radius[i] = spec.aoe_radius.max(0.0);
        self.status_apply[i] = spec.status_apply;
        self.flags[i] = spec.flags;
        self.hit_ring[i] = [u32::MAX; 8];
        self.hit_ring_pos[i] = 0;
        self.active_count += 1;
        Some(ProjectileHandle {
            index: idx,
            generation: gen,
        })
    }

    pub fn kill(&mut self, handle: ProjectileHandle) -> bool {
        let i = handle.index as usize;
        if i >= self.capacity || !self.alive[i] || self.generations[i] != handle.generation {
            return false;
        }
        self.release_slot(i);
        true
    }

    #[inline]
    fn release_slot(&mut self, i: usize) {
        if self.alive[i] {
            self.alive[i] = false;
            self.stuck[i] = false;
            self.free_list.push(i as u32);
            self.active_count = self.active_count.saturating_sub(1);
        }
    }

    pub fn snapshot(&self, handle: ProjectileHandle) -> Option<ProjectileSnapshot> {
        let i = handle.index as usize;
        if i >= self.capacity || !self.alive[i] || self.generations[i] != handle.generation {
            return None;
        }
        Some(ProjectileSnapshot {
            handle,
            kind: self.kind[i],
            element: self.element[i],
            faction: self.faction[i],
            x: self.x[i],
            y: self.y[i],
            vx: self.vx[i],
            vy: self.vy[i],
            radius: self.radius[i],
            stuck: self.stuck[i],
        })
    }

    pub fn write_snapshots(&self, out: &mut Vec<ProjectileSnapshot>, limit: usize) {
        out.clear();
        let max_out = limit.min(self.active_count);
        for i in 0..self.capacity {
            if !self.alive[i] {
                continue;
            }
            out.push(ProjectileSnapshot {
                handle: ProjectileHandle {
                    index: i as u32,
                    generation: self.generations[i],
                },
                kind: self.kind[i],
                element: self.element[i],
                faction: self.faction[i],
                x: self.x[i],
                y: self.y[i],
                vx: self.vx[i],
                vy: self.vy[i],
                radius: self.radius[i],
                stuck: self.stuck[i],
            });
            if out.len() >= max_out {
                break;
            }
        }
    }

    /// Spatial query returning active projectile indices inside `[x-r..=x+r, y-r..=y+r]`.
    pub fn query_in_radius(&self, cx: f32, cy: f32, radius: f32, out: &mut Vec<u32>) {
        self.proj_hash
            .query_aabb(cx - radius, cy - radius, cx + radius, cy + radius, out);
    }

    /// Step all active projectiles by one fixed timestep `dt` seconds.
    pub fn step<T: TerrainQuery2D>(
        &mut self,
        dt: f32,
        terrain: &T,
        targets: &[ProjectileTarget2D],
    ) {
        let clamped_dt = dt.clamp(0.0, 0.05);
        self.events.clear();
        self.terrain_reactions.clear();
        if clamped_dt <= 0.0 || self.active_count == 0 {
            return;
        }

        // Rebuild spatial hash over alive targets once per tick.
        self.target_hash.clear();
        for (ti, t) in targets.iter().enumerate() {
            if !t.alive {
                continue;
            }
            self.target_hash.insert(
                ti as u32,
                t.x - t.half_w,
                t.y - t.half_h,
                t.x + t.half_w,
                t.y + t.half_h,
            );
        }

        for i in 0..self.capacity {
            if !self.alive[i] {
                continue;
            }
            let handle = ProjectileHandle {
                index: i as u32,
                generation: self.generations[i],
            };
            self.life_ticks[i] = self.life_ticks[i].saturating_sub(1);
            if self.life_ticks[i] == 0 {
                if (self.flags[i] & PROJ_FLAG_EXPLODE_ON_EXPIRE) != 0 && self.aoe_radius[i] > 0.0 {
                    self.trigger_aoe(i, handle, terrain, targets);
                } else {
                    self.events.push(ProjectileEvent::Expired {
                        handle,
                        kind: self.kind[i],
                    });
                }
                self.release_slot(i);
                continue;
            }

            if self.stuck[i] {
                continue;
            }

            // Homing steering toward nearest hostile target within range.
            if (self.flags[i] & PROJ_FLAG_HOMING) != 0 && self.homing_range[i] > 0.0 {
                self.apply_homing(i, clamped_dt, targets);
            }

            // Acceleration / gravity / fluid drag.
            if (self.flags[i] & PROJ_FLAG_GRAVITY_ENABLED) != 0 {
                self.vy[i] += self.ay[i] * clamped_dt;
            }
            self.vx[i] += self.ax[i] * clamped_dt;

            if (self.flags[i] & PROJ_FLAG_FLUID_DRAG) != 0 {
                if let Some(fluid) = terrain.fluid(self.x[i].floor() as i32, self.y[i].floor() as i32) {
                    let damp = (1.0 - fluid.viscosity * 3.2 * clamped_dt).clamp(0.4, 1.0);
                    self.vx[i] *= damp;
                    self.vy[i] *= damp;
                }
            }

            let ox = self.x[i];
            let oy = self.y[i];
            let dx = self.vx[i] * clamped_dt;
            let dy = self.vy[i] * clamped_dt;
            let r = self.radius[i];
            let phase_terrain = (self.flags[i] & PROJ_FLAG_ALLOW_TERRAIN_PHASE) != 0;

            // 1. Exact swept terrain TOI test.
            let terrain_hit = if phase_terrain {
                None
            } else {
                sweep_terrain_ccd(ox, oy, dx, dy, r, terrain)
            };
            let t_terrain = terrain_hit.map(|h| h.0).unwrap_or(2.0);

            // 2. Candidate targets along swept segment via spatial hash.
            self.target_hash
                .query_segment(ox, oy, dx, dy, r + 0.05, &mut self.query_scratch);
            let mut best_target: Option<(f32, usize, f32, f32)> = None;
            for k in 0..self.query_scratch.len() {
                let ti = self.query_scratch[k] as usize;
                let tgt = &targets[ti];
                if !tgt.alive || tgt.faction == self.faction[i] || tgt.id == self.owner_id[i] {
                    continue;
                }
                if self.hit_ring[i].contains(&tgt.id) {
                    continue;
                }
                if let Some((t_hit, nx, ny)) = sweep_circle_aabb_toi(
                    ox,
                    oy,
                    dx,
                    dy,
                    r,
                    tgt.x - tgt.half_w,
                    tgt.y - tgt.half_h,
                    tgt.x + tgt.half_w,
                    tgt.y + tgt.half_h,
                ) {
                    if t_hit <= t_terrain
                        && (best_target.is_none() || t_hit < best_target.unwrap().0)
                    {
                        best_target = Some((t_hit, ti, nx, ny));
                    }
                }
            }

            if let Some((t_hit, ti, nx, ny)) = best_target {
                let hx = ox + dx * t_hit;
                let hy = oy + dy * t_hit;
                let tgt = &targets[ti];
                let speed = (self.vx[i] * self.vx[i] + self.vy[i] * self.vy[i]).sqrt().max(1e-4);
                let in_dx = self.vx[i] / speed;
                let in_dy = self.vy[i] / speed;

                // Shield directional facing check: dot(-incoming_dir, shield_dir) >= cos(half_arc)
                let facing_shield =
                    ((-in_dx) * tgt.shield_dir_x + (-in_dy) * tgt.shield_dir_y) >= tgt.shield_half_arc_cos;

                // Precision parry reflection takes priority
                if tgt.parry_active && facing_shield && (self.flags[i] & PROJ_FLAG_PARRYABLE) != 0 {
                    self.x[i] = hx + (-in_dx) * (r + 0.08);
                    self.y[i] = hy + (-in_dy) * (r + 0.08);
                    self.vx[i] = -self.vx[i] * 1.25;
                    self.vy[i] = -self.vy[i] * 1.25;
                    self.damage[i] *= 1.5;
                    self.faction[i] = tgt.faction;
                    self.owner_id[i] = tgt.id;
                    self.hit_ring[i] = [u32::MAX; 8];
                    self.hit_ring_pos[i] = 0;
                    self.events.push(ProjectileEvent::ParryReflected {
                        handle,
                        new_owner_id: tgt.id,
                        target_id: tgt.id,
                        x: hx,
                        y: hy,
                    });
                    continue;
                }

                // Melee deflection redirects incoming projectile away from defender
                if tgt.melee_deflect_active && (self.flags[i] & PROJ_FLAG_DEFLECTABLE_MELEE) != 0 {
                    self.x[i] = hx + nx * (r + 0.08);
                    self.y[i] = hy + ny * (r + 0.08);
                    self.vx[i] = -self.vx[i] * 1.1;
                    self.vy[i] = -self.vy[i] * 1.1;
                    self.faction[i] = tgt.faction;
                    self.owner_id[i] = tgt.id;
                    self.hit_ring[i] = [u32::MAX; 8];
                    self.events.push(ProjectileEvent::MeleeDeflected {
                        handle,
                        target_id: tgt.id,
                        x: hx,
                        y: hy,
                    });
                    continue;
                }

                // Shield block intercepts projectile
                if tgt.shield_active && facing_shield && (self.flags[i] & PROJ_FLAG_BLOCKABLE) != 0 {
                    self.events.push(ProjectileEvent::ShieldBlocked {
                        handle,
                        target_id: tgt.id,
                        x: hx,
                        y: hy,
                    });
                    if (self.flags[i] & PROJ_FLAG_EXPLODE_ON_HIT) != 0 && self.aoe_radius[i] > 0.0 {
                        self.x[i] = hx;
                        self.y[i] = hy;
                        self.trigger_aoe(i, handle, terrain, targets);
                    }
                    self.release_slot(i);
                    continue;
                }

                // Direct hit
                let pos = self.hit_ring_pos[i] as usize & 7;
                self.hit_ring[i][pos] = tgt.id;
                self.hit_ring_pos[i] = self.hit_ring_pos[i].wrapping_add(1);

                self.events.push(ProjectileEvent::HitTarget {
                    handle,
                    kind: self.kind[i],
                    element: self.element[i],
                    owner_id: self.owner_id[i],
                    target_id: tgt.id,
                    damage: self.damage[i],
                    poise_damage: self.poise_damage[i],
                    knockback_x: in_dx * self.knockback[i],
                    knockback_y: in_dy * self.knockback[i],
                    x: hx,
                    y: hy,
                    status_apply: self.status_apply[i],
                });

                if (self.flags[i] & PROJ_FLAG_EXPLODE_ON_HIT) != 0 && self.aoe_radius[i] > 0.0 {
                    self.x[i] = hx;
                    self.y[i] = hy;
                    self.trigger_aoe(i, handle, terrain, targets);
                    self.release_slot(i);
                } else if self.pierce_remaining[i] > 0 {
                    self.pierce_remaining[i] -= 1;
                    self.x[i] = ox + dx;
                    self.y[i] = oy + dy;
                } else {
                    self.release_slot(i);
                }
                continue;
            }

            if let Some((t_hit, tile_x, tile_y, nx, ny)) = terrain_hit {
                let hx = ox + dx * t_hit;
                let hy = oy + dy * t_hit;
                if self.kind[i] == ProjectileKind::GrapplingHookHead {
                    self.x[i] = hx + nx * 0.04;
                    self.y[i] = hy + ny * 0.04;
                    self.vx[i] = 0.0;
                    self.vy[i] = 0.0;
                    self.stuck[i] = true;
                    self.events.push(ProjectileEvent::GrappleAnchored {
                        handle,
                        owner_id: self.owner_id[i],
                        anchor_x: self.x[i],
                        anchor_y: self.y[i],
                    });
                    continue;
                }
                if (self.flags[i] & PROJ_FLAG_RICOCHET) != 0 && self.bounces_remaining[i] > 0 {
                    let vn = self.vx[i] * nx + self.vy[i] * ny;
                    if vn < 0.0 {
                        self.vx[i] = (self.vx[i] - 2.0 * vn * nx) * self.ricochet_damp[i];
                        self.vy[i] = (self.vy[i] - 2.0 * vn * ny) * self.ricochet_damp[i];
                    }
                    self.x[i] = hx + nx * (r + 0.04);
                    self.y[i] = hy + ny * (r + 0.04);
                    self.bounces_remaining[i] -= 1;
                    self.events.push(ProjectileEvent::Ricocheted {
                        handle,
                        x: self.x[i],
                        y: self.y[i],
                        bounces_left: self.bounces_remaining[i],
                    });
                    continue;
                }
                if (self.flags[i] & PROJ_FLAG_EXPLODE_ON_HIT) != 0 && self.aoe_radius[i] > 0.0 {
                    self.x[i] = hx + nx * 0.05;
                    self.y[i] = hy + ny * 0.05;
                    self.trigger_aoe(i, handle, terrain, targets);
                    self.release_slot(i);
                    continue;
                }
                let stick = (self.flags[i] & PROJ_FLAG_STICKS_IN_TERRAIN) != 0;
                self.x[i] = hx + nx * 0.02;
                self.y[i] = hy + ny * 0.02;
                self.vx[i] = 0.0;
                self.vy[i] = 0.0;
                self.events.push(ProjectileEvent::HitTerrain {
                    handle,
                    kind: self.kind[i],
                    tile_x,
                    tile_y,
                    x: self.x[i],
                    y: self.y[i],
                    normal_x: nx,
                    normal_y: ny,
                    stuck: stick,
                });
                if stick {
                    self.stuck[i] = true;
                    self.life_ticks[i] = self.life_ticks[i].min(120);
                } else {
                    self.release_slot(i);
                }
                continue;
            }

            // Unobstructed advance.
            self.x[i] = ox + dx;
            self.y[i] = oy + dy;
        }

        // Rebuild projectile spatial index for external queries (shield sweeps, AI dodging).
        self.proj_hash.clear();
        for i in 0..self.capacity {
            if !self.alive[i] {
                continue;
            }
            let r = self.radius[i];
            self.proj_hash
                .insert(i as u32, self.x[i] - r, self.y[i] - r, self.x[i] + r, self.y[i] + r);
        }
    }

    fn apply_homing(&mut self, i: usize, dt: f32, targets: &[ProjectileTarget2D]) {
        let range = self.homing_range[i];
        self.target_hash.query_aabb(
            self.x[i] - range,
            self.y[i] - range,
            self.x[i] + range,
            self.y[i] + range,
            &mut self.query_scratch,
        );
        let mut best: Option<(f32, f32, f32)> = None;
        let r2 = range * range;
        for k in 0..self.query_scratch.len() {
            let t = &targets[self.query_scratch[k] as usize];
            if !t.alive || t.faction == self.faction[i] || t.id == self.owner_id[i] {
                continue;
            }
            let dx = t.x - self.x[i];
            let dy = t.y - self.y[i];
            let d2 = dx * dx + dy * dy;
            if d2 <= r2 && (best.is_none() || d2 < best.unwrap().0) {
                best = Some((d2, dx, dy));
            }
        }
        if let Some((_, dx, dy)) = best {
            let spd = (self.vx[i] * self.vx[i] + self.vy[i] * self.vy[i]).sqrt();
            if spd < 1e-4 {
                return;
            }
            let cur_a = self.vy[i].atan2(self.vx[i]);
            let want_a = dy.atan2(dx);
            let mut diff = (want_a - cur_a) % core::f32::consts::TAU;
            if diff > core::f32::consts::PI {
                diff -= core::f32::consts::TAU;
            } else if diff < -core::f32::consts::PI {
                diff += core::f32::consts::TAU;
            }
            let max_turn = self.homing_turn_rate[i] * dt;
            let next_a = cur_a + diff.clamp(-max_turn, max_turn);
            self.vx[i] = next_a.cos() * spd;
            self.vy[i] = next_a.sin() * spd;
        }
    }

    fn trigger_aoe<T: TerrainQuery2D>(
        &mut self,
        i: usize,
        handle: ProjectileHandle,
        terrain: &T,
        targets: &[ProjectileTarget2D],
    ) {
        let cx = self.x[i];
        let cy = self.y[i];
        let rad = self.aoe_radius[i];
        let elem = self.element[i];

        let rkind = match elem {
            Element::Fire => TerrainReactionKind::Ignite,
            Element::Ice => TerrainReactionKind::Freeze,
            _ => TerrainReactionKind::ScorchBlast,
        };
        self.terrain_reactions.push(TerrainReactionRequest {
            tile_x: cx.floor() as i32,
            tile_y: cy.floor() as i32,
            radius: rad,
            kind: rkind,
        });

        self.target_hash
            .query_aabb(cx - rad, cy - rad, cx + rad, cy + rad, &mut self.aoe_scratch);
        let mut hit_count = 0u32;
        let r2 = rad * rad;
        for k in 0..self.aoe_scratch.len() {
            let tgt = &targets[self.aoe_scratch[k] as usize];
            if !tgt.alive || tgt.faction == self.faction[i] {
                continue;
            }
            let dx = tgt.x - cx;
            let dy = tgt.y - cy;
            let d2 = dx * dx + dy * dy;
            if d2 > r2 {
                continue;
            }
            // Walls occlude explosion damage.
            if !has_terrain_los(cx, cy, tgt.x, tgt.y, terrain) {
                continue;
            }
            let d = d2.sqrt().max(1e-3);
            let falloff = (1.0 - (d / rad) * 0.65).clamp(0.35, 1.0);
            self.events.push(ProjectileEvent::HitTarget {
                handle,
                kind: self.kind[i],
                element: elem,
                owner_id: self.owner_id[i],
                target_id: tgt.id,
                damage: self.damage[i] * falloff,
                poise_damage: self.poise_damage[i] * falloff,
                knockback_x: (dx / d) * self.knockback[i] * falloff,
                knockback_y: (dy / d) * self.knockback[i] * falloff,
                x: tgt.x,
                y: tgt.y,
                status_apply: self.status_apply[i],
            });
            hit_count += 1;
        }
        self.events.push(ProjectileEvent::Exploded {
            handle,
            element: elem,
            x: cx,
            y: cy,
            radius: rad,
            targets_hit: hit_count,
        });
    }
}

/// Exact swept-circle vs solid terrain tile test returning `(toi, tile_x, tile_y, nx, ny)`.
fn sweep_terrain_ccd<T: TerrainQuery2D>(
    ox: f32,
    oy: f32,
    dx: f32,
    dy: f32,
    radius: f32,
    terrain: &T,
) -> Option<(f32, i32, i32, f32, f32)> {
    let x0 = (ox.min(ox + dx) - radius).floor() as i32;
    let x1 = (ox.max(ox + dx) + radius).floor() as i32;
    let y0 = (oy.min(oy + dy) - radius).floor() as i32;
    let y1 = (oy.max(oy + dy) + radius).floor() as i32;
    let mut best: Option<(f32, i32, i32, f32, f32)> = None;

    for ty in y0..=y1 {
        for tx in x0..=x1 {
            let surf = terrain.surface(tx, ty);
            if surf == TileSurface2D::Solid || surf.is_slope() {
                if let Some((t, nx, ny)) = sweep_circle_aabb_toi(
                    ox,
                    oy,
                    dx,
                    dy,
                    radius,
                    tx as f32,
                    ty as f32,
                    (tx + 1) as f32,
                    (ty + 1) as f32,
                ) {
                    if best.is_none() || t < best.unwrap().0 {
                        best = Some((t, tx, ty, nx, ny));
                    }
                }
            }
        }
    }
    best
}

/// Formation pattern generators for enemy salvos and boss encounters.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum ProjectileFormation {
    RadialBurst {
        count: u16,
        speed: f32,
        phase_rad: f32,
    },
    AimedFan {
        count: u16,
        spread_rad: f32,
        speed: f32,
        aim_rad: f32,
    },
    SpiralStream {
        arms: u16,
        tick: u64,
        spin_rate_rad: f32,
        speed: f32,
    },
    ConvergingSalvo {
        count: u16,
        ring_radius: f32,
        target_x: f32,
        target_y: f32,
        speed: f32,
    },
    DebrisRain {
        count: u16,
        min_x: f32,
        max_x: f32,
        spawn_y: f32,
        fall_speed: f32,
    },
}

/// Spawn a complete projectile formation around `(ox, oy)`. Returns count actually spawned.
pub fn spawn_formation(
    world: &mut ProjectileWorld2D,
    formation: ProjectileFormation,
    base: ProjectileSpec,
    ox: f32,
    oy: f32,
) -> usize {
    let mut spawned = 0usize;
    match formation {
        ProjectileFormation::RadialBurst {
            count,
            speed,
            phase_rad,
        } => {
            let n = count.max(1) as usize;
            for i in 0..n {
                let a = phase_rad + core::f32::consts::TAU * (i as f32 / n as f32);
                let mut s = base;
                s.x = ox;
                s.y = oy;
                s.vx = a.cos() * speed;
                s.vy = a.sin() * speed;
                if world.spawn(s).is_some() {
                    spawned += 1;
                }
            }
        }
        ProjectileFormation::AimedFan {
            count,
            spread_rad,
            speed,
            aim_rad,
        } => {
            let n = count.max(1) as usize;
            for i in 0..n {
                let u = if n == 1 {
                    0.0
                } else {
                    (i as f32 / (n - 1) as f32) - 0.5
                };
                let a = aim_rad + u * spread_rad;
                let mut s = base;
                s.x = ox;
                s.y = oy;
                s.vx = a.cos() * speed;
                s.vy = a.sin() * speed;
                if world.spawn(s).is_some() {
                    spawned += 1;
                }
            }
        }
        ProjectileFormation::SpiralStream {
            arms,
            tick,
            spin_rate_rad,
            speed,
        } => {
            let n = arms.max(1) as usize;
            let base_a = (tick as f32) * spin_rate_rad;
            for i in 0..n {
                let a = base_a + core::f32::consts::TAU * (i as f32 / n as f32);
                let mut s = base;
                s.x = ox;
                s.y = oy;
                s.vx = a.cos() * speed;
                s.vy = a.sin() * speed;
                if world.spawn(s).is_some() {
                    spawned += 1;
                }
            }
        }
        ProjectileFormation::ConvergingSalvo {
            count,
            ring_radius,
            target_x,
            target_y,
            speed,
        } => {
            let n = count.max(1) as usize;
            for i in 0..n {
                let a = core::f32::consts::TAU * (i as f32 / n as f32);
                let sx = target_x + a.cos() * ring_radius;
                let sy = target_y + a.sin() * ring_radius;
                let mut s = base;
                s.x = sx;
                s.y = sy;
                s.vx = -a.cos() * speed;
                s.vy = -a.sin() * speed;
                if world.spawn(s).is_some() {
                    spawned += 1;
                }
            }
        }
        ProjectileFormation::DebrisRain {
            count,
            min_x,
            max_x,
            spawn_y,
            fall_speed,
        } => {
            let n = count.max(1) as usize;
            for i in 0..n {
                let u = if n == 1 {
                    0.5
                } else {
                    i as f32 / (n - 1) as f32
                };
                let mut s = base;
                s.x = min_x + (max_x - min_x) * u;
                s.y = spawn_y;
                s.vx = 0.0;
                s.vy = fall_speed;
                if world.spawn(s).is_some() {
                    spawned += 1;
                }
            }
        }
    }
    spawned
}
