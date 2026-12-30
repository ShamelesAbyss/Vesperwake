// SPDX-License-Identifier: Apache-2.0
//! Transient, session-scoped bridge integrating EIDOLITH v0.4.0 LEVIATHAN subsystems into
//! Vesperwake without altering VSPR/VPC1/WLD1/KIT1/LET1/RRT1/WAY1/EFL1 save bytes.

mod longpoint;
#[cfg(test)]
pub(crate) mod longpoint_tests;
mod patrol;
mod silkcut;
mod courser;
mod bellvault;
mod crosscut;
mod hushbell;
mod rainpin;
use rainpin::Volley;
mod slipwake;
mod snare;
mod stormglass;
mod wingover;

use crate::boss_engine::{
    BossActor2D, BossAttackSpec, BossPart, BossPartKind, BossRigKind, PhaseSpec,
};
use crate::cataclysm::Boss;
use crate::combat::{
    apply_strike_to_combatant, CombatEventBuffer, CombatLocomotion, Combatant, CriticalContext,
    Element, MeleeAttackSpec, WeaponClass,
};
use crate::ecosystem::{
    EcoEntityDesc, EcologyState, EcosystemWorld2D, LocomotionKind, SpeciesRole,
};
use crate::kinetics_v2::{TerrainQuery2D, TileSurface2D};
use crate::kit::BowDraw;
use crate::living_terrain::LivingTerrainWorld2D;
use crate::lumen_v2::{LumenLightGrid2D, LumenParticleSystem2D, LumenQualityPreset};
use crate::projectiles::{
    ProjectileEvent, ProjectileFormation, ProjectileKind, ProjectileSpec, ProjectileTarget2D,
    ProjectileWorld2D,
};
use crate::vesper_world::{VesperWorld, TILE_AIR};
use std::fmt;

pub const LEVIATHAN_FRAME_MAGIC: i32 = 0x4C45_5631; // "LEV1"
pub const LEVIATHAN_FRAME_MAX_PROJS: usize = 64;
pub const LEVIATHAN_FRAME_MAX_SEGS: usize = 16;
pub const LEVIATHAN_FRAME_MAX_ECO: usize = 32;

const RIPOSTE_TICKS: u16 = 90;
const RECOIL_TICKS: u8 = 10;
const WINDLASS_POISE: f32 = 20.;
const BLADE_TICKS: u64 = 5;

#[derive(Clone, Copy)]
struct BladeWindow {
    until: u64,
    direction: (f32, f32),
}

#[derive(Clone, Copy, Default)]
struct Recoil {
    speed: f32,
    ticks: u8,
    pull: bool,
}

/// Wrapper holding transient session state; `Clone` resets to `None` so `VesperWorld::clone()`
/// remains instant and never duplicates transient projectiles/particles into test forks.
#[derive(Default)]
pub struct LeviathanCell(Option<Box<LeviathanSession>>);

impl Clone for LeviathanCell {
    fn clone(&self) -> Self {
        Self(None)
    }
}

impl fmt::Debug for LeviathanCell {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("LeviathanCell")
            .field("active", &self.0.is_some())
            .finish()
    }
}

impl LeviathanCell {
    pub fn get(&self) -> Option<&LeviathanSession> {
        self.0.as_deref()
    }

    pub fn get_mut(&mut self) -> Option<&mut LeviathanSession> {
        self.0.as_deref_mut()
    }

    pub fn ensure_mut(&mut self) -> &mut LeviathanSession {
        self.0
            .get_or_insert_with(|| Box::new(LeviathanSession::new()))
    }

    pub fn clear(&mut self) {
        self.0 = None;
    }
}

/// Active transient runtime state attached to a `VesperWorld` session.
pub struct LeviathanSession {
    pub projectiles: ProjectileWorld2D,
    pub player_combat: Combatant,
    pub combat_events: CombatEventBuffer,
    pub ecosystem: EcosystemWorld2D,
    pub boss_rig: Option<BossActor2D>,
    pub boss_kind: Option<Boss>,
    pub living_terrain: LivingTerrainWorld2D,
    pub particles: LumenParticleSystem2D,
    pub light_grid: LumenLightGrid2D,
    pub quality: LumenQualityPreset,
    pub grapple_vel: (f64, f64),
    pub last_combat_hits: u32,
    pub last_parries: u32,
    next_strike: u64,
    ground_strike: patrol::GroundStrike,
    hammer_run: i8,
    silkcut: silkcut::Edge,
    crosscut: crosscut::Pair,
    blade: Option<BladeWindow>,
    backdraw: [Option<longpoint::Backdraw>; longpoint::DRAWS],
    storm_arrows: [Option<(u32, i8)>; LEVIATHAN_FRAME_MAX_PROJS],
    storm_flash: Option<stormglass::Flash>,
    next_cast: u64,
    focus: u8,
    hit_grace: u8,
    patrol_origin: Option<(f64, f64)>,
    windups: [patrol::Windup; 2],
    recoil: [Recoil; LEVIATHAN_FRAME_MAX_ECO],
    target_scratch: Vec<ProjectileTarget2D>,
}

impl LeviathanSession {
    pub fn new() -> Self {
        Self {
            projectiles: ProjectileWorld2D::new(LEVIATHAN_FRAME_MAX_PROJS),
            player_combat: Combatant::new(1, 0, 0.0, 0.0, 100.0),
            combat_events: CombatEventBuffer::new(128),
            ecosystem: EcosystemWorld2D::new(LEVIATHAN_FRAME_MAX_ECO, 16),
            boss_rig: None,
            boss_kind: None,
            living_terrain: LivingTerrainWorld2D::new(8),
            particles: LumenParticleSystem2D::new(4096),
            light_grid: LumenLightGrid2D::new(64, 36),
            quality: LumenQualityPreset::High,
            grapple_vel: (0.0, 0.0),
            last_combat_hits: 0,
            last_parries: 0,
            next_strike: 0,
            ground_strike: patrol::GroundStrike::None,
            hammer_run: 0,
            silkcut: silkcut::Edge::None,
            crosscut: crosscut::Pair::default(),
            blade: None,
            backdraw: [None; longpoint::DRAWS],
            storm_arrows: [None; LEVIATHAN_FRAME_MAX_PROJS],
            storm_flash: None,
            next_cast: 0,
            focus: 120,
            hit_grace: 0,
            patrol_origin: None,
            windups: Default::default(),
            recoil: [Recoil::default(); LEVIATHAN_FRAME_MAX_ECO],
            target_scratch: Vec::with_capacity(64),
        }
    }

    /// Construct a boss rig matched to any of the 10 Vesperwake hunts.
    pub fn ensure_boss_rig(&mut self, boss: Boss, x: f32, y: f32, max_hp: f32) -> &mut BossActor2D {
        if self.boss_kind != Some(boss) || self.boss_rig.is_none() {
            let rig_kind = match boss {
                Boss::StormKite | Boss::HoneySaint | Boss::StarWarden => {
                    BossRigKind::FlightManeuver
                }
                Boss::BellEater | Boss::TideFather | Boss::PearlWidow => {
                    BossRigKind::SubterraneanSpline
                }
                Boss::FenCrown | Boss::KilnHeart | Boss::HollowChoir | Boss::CinderOracle => {
                    BossRigKind::GuardianStance
                }
            };
            let elem = match boss {
                Boss::KilnHeart | Boss::CinderOracle => Element::Fire,
                Boss::StormKite | Boss::StarWarden => Element::Lightning,
                Boss::TideFather | Boss::PearlWidow => Element::Ice,
                Boss::BellEater | Boss::HollowChoir => Element::Void,
                Boss::FenCrown | Boss::HoneySaint => Element::Venom,
            };
            let phases = vec![
                PhaseSpec {
                    phase_index: 0,
                    hp_ratio_threshold: 1.0,
                    speed_mult: 1.0,
                    cooldown_mult: 1.0,
                    enraged: false,
                    attack_mask: 0b011,
                },
                PhaseSpec {
                    phase_index: 1,
                    hp_ratio_threshold: 0.55,
                    speed_mult: 1.25,
                    cooldown_mult: 0.80,
                    enraged: true,
                    attack_mask: 0b111,
                },
            ];
            let attacks = vec![
                BossAttackSpec {
                    id: 0,
                    min_range: 0.0,
                    max_range: 28.0,
                    telegraph_ticks: 24,
                    active_ticks: 8,
                    recovery_opening_ticks: 30,
                    element: elem,
                    formation: ProjectileFormation::AimedFan {
                        count: 5,
                        spread_rad: 0.9,
                        speed: 9.0,
                        aim_rad: core::f32::consts::PI,
                    },
                    projectile_kind: ProjectileKind::BossPatternOrb,
                    summons_count: 0,
                    arena_hazard_code: 0,
                },
                BossAttackSpec {
                    id: 1,
                    min_range: 0.0,
                    max_range: 36.0,
                    telegraph_ticks: 30,
                    active_ticks: 10,
                    recovery_opening_ticks: 36,
                    element: elem,
                    formation: ProjectileFormation::RadialBurst {
                        count: 10,
                        speed: 8.5,
                        phase_rad: 0.0,
                    },
                    projectile_kind: ProjectileKind::EnemyProjectile,
                    summons_count: 0,
                    arena_hazard_code: 1,
                },
            ];
            let mut actor =
                BossActor2D::new(boss as u32 + 900, rig_kind, x, y, max_hp, phases, attacks);
            actor.add_part(BossPart {
                id: 1,
                kind: BossPartKind::ArmorPlate,
                offset_x: 0.0,
                offset_y: 0.0,
                world_x: x,
                world_y: y,
                half_w: 1.1,
                half_h: 1.1,
                hp: (max_hp * 0.25).max(10.0),
                max_hp: (max_hp * 0.25).max(10.0),
                armor_flat: 2.0,
                damage_mult: 1.0,
                parent_guard_part: None,
                disables_attack_mask: 0,
                segment_index: if rig_kind == BossRigKind::SubterraneanSpline {
                    Some(0)
                } else {
                    None
                },
                broken: false,
            });
            actor.add_part(BossPart {
                id: 2,
                kind: BossPartKind::CoreWeakPoint,
                offset_x: 0.0,
                offset_y: -0.4,
                world_x: x,
                world_y: y - 0.4,
                half_w: 0.85,
                half_h: 0.85,
                hp: max_hp,
                max_hp,
                armor_flat: 0.0,
                damage_mult: 1.4,
                parent_guard_part: Some(1),
                disables_attack_mask: 0,
                segment_index: if rig_kind == BossRigKind::SubterraneanSpline {
                    Some(1)
                } else {
                    None
                },
                broken: false,
            });
            self.boss_rig = Some(actor);
            self.boss_kind = Some(boss);
        }
        self.boss_rig.as_mut().unwrap()
    }

    /// Ensure a small baseline wild ecosystem around `(ox, oy)` for open-world encounters.
    pub fn seed_wild_habitat(&mut self, ox: f32, oy: f32) {
        if self.ecosystem.entity_count() > 0 {
            return;
        }
        for i in 0..8u32 {
            let side = if i % 2 == 0 { 1.0 } else { -1.0 };
            let dist = 8.0 + (i as f32) * 3.5;
            self.ecosystem.spawn(EcoEntityDesc {
                id: 200 + i,
                species_id: (4 + (i % 40)) as u16,
                faction: 1,
                pack_id: (i / 2 + 1) as u16,
                role: if i % 3 == 0 {
                    SpeciesRole::Prey
                } else {
                    SpeciesRole::PackHunter
                },
                locomotion: match i % 4 {
                    0 => LocomotionKind::Ground,
                    1 => LocomotionKind::Flight,
                    2 => LocomotionKind::Climb,
                    _ => LocomotionKind::Burrow,
                },
                x: ox + side * dist,
                y: oy,
                hp: 40.0,
                max_hp: 40.0,
                move_speed: 3.6,
                vision_range: 14.0,
                vision_half_arc_cos: 0.25,
                hearing_range: 12.0,
                attack_range: 2.0,
                territory_radius: 18.0,
            });
        }
    }

    /// Spawn a player-owned projectile matching Astra's Spellflight kinds or open-world shots.
    pub fn spawn_player_projectile(
        &mut self,
        x: f32,
        y: f32,
        dx: f32,
        dy: f32,
        kind_code: i32,
    ) -> bool {
        self.launch((x, y), (dx, dy), kind_code, None, None, Volley::Regular)
    }

    fn launch(
        &mut self,
        (x, y): (f32, f32),
        (dx, dy): (f32, f32),
        kind_code: i32,
        draw: Option<BowDraw>,
        hunter: Option<u32>,
        volley: Volley,
    ) -> bool {
        let len = (dx * dx + dy * dy).sqrt();
        if !len.is_finite() || len < 1e-4 {
            return false;
        }
        let ux = dx / len;
        let uy = dy / len;
        let (pkind, speed) = match kind_code {
            1 => (ProjectileKind::ThrownWeapon, 11.4),
            2 => (ProjectileKind::CrossbowBolt, 19.2),
            3 => (ProjectileKind::Fireball, 19.2),
            4 => (ProjectileKind::IceProjectile, 19.2),
            5 => (ProjectileKind::LightningBolt, 19.2),
            6 => (ProjectileKind::MagicBolt, 13.2),
            _ => (ProjectileKind::Arrow, 18.0),
        };
        // The whole fan must fit, including both shafts of a Windlass.
        // Check before any spawn and reserve space for the patrol response.
        let count = if kind_code == 6 { 3 } else { draw.map_or(1, |d| d.shafts) };
        let limit = self.projectiles.capacity().min(LEVIATHAN_FRAME_MAX_PROJS);
        if self.projectiles.active_count() + usize::from(count) > limit.saturating_sub(8) {
            return false;
        }
        let windlass = draw.is_some_and(|d| d.windlass);
        // A braced Staff can spend a live counter to bind the fan.
        // The hunter proves the sightline at release. No homing, extra
        // bolt, direct damage or immunity follows the cast.
        let needle = kind_code == 6 && hunter.is_some();
        let tight = windlass && count == 2 && volley == Volley::Rainpin;
        let speed = if tight {
            31.
        } else if volley == Volley::Skirl {
            30.4
        } else if windlass {
            25.6
        } else if needle {
            20.4
        } else {
            speed
        };
        let mut spec = ProjectileSpec::preset(pkind, 1, 0, x, y, ux * speed, uy * speed);
        if let Some(draw) = draw {
            // Keep the element, wall checks and status of the actual ammunition.
            spec.damage *= draw.per_shaft();
            if windlass {
                spec.poise_damage = WINDLASS_POISE;
            }
        }
        let ok = if count > 1 {
            crate::projectiles::spawn_formation(
                &mut self.projectiles,
                ProjectileFormation::AimedFan {
                    count: u16::from(count),
                    // At ten tiles the two bolts bracket the aim by half a tile.
                    spread_rad: if tight {
                        0.02
                    } else if windlass {
                        0.10
                    } else if needle {
                        0.04
                    } else {
                        0.32
                    },
                    speed,
                    aim_rad: dy.atan2(dx),
                },
                spec,
                x,
                y,
            ) == usize::from(count)
        } else {
            let Some(handle) = self.projectiles.spawn(spec) else { return false };
            if let Some(hunter) = hunter {
                if let Some(slot) = self.backdraw.iter_mut().find(|s| s.is_none()) {
                    *slot = Some(longpoint::Backdraw { handle, hunter, direct: spec.damage });
                }
            } else if pkind == ProjectileKind::LightningBolt && draw.is_some() && !windlass
                && dx != 0. && dy > 0.
            {
                // Only a primary, paid single shaft. Keep its direction at release
                // even when the player turns, changes ammunition or fires again.
                if let Some(slot) = self.storm_arrows.get_mut(handle.index as usize) {
                    *slot = Some((handle.generation, dx.signum() as i8));
                }
            }
            true
        };
        if ok {
            if needle {
                self.player_combat.guard.counter_ready_ticks = 0;
            }
            self.particles
                .emit_weapon_trail(x, y, ux, uy, [1.0, 0.85, 0.45, 0.9]);
        }
        ok
    }

    // Ecology rewrites steering velocity each tick. Resolve a separate, brief
    // impulse on the same live body after steering. No second actor or path.
    fn step_recoil(&mut self, terrain: &WorldTerrainQuery<'_>) {
        let snared = self.snare_slot(terrain);
        let e = &mut self.ecosystem;
        for (i, kick) in self.recoil.iter_mut().take(e.entity_count()).enumerate() {
            if kick.ticks == 0 || !e.alive[i] {
                continue;
            }
            let x = e.x[i];
            let y = e.y[i];
            let caught = snared == Some(i);
            let speed = if caught { kick.speed.signum() * 18. } else { kick.speed };
            let mut dx = speed * f32::from(kick.ticks) / (60. * f32::from(RECOIL_TICKS));
            kick.ticks -= 1;
            if kick.pull {
                // Never drag the target through the hero, even if the hero
                // steps across the line during the pull.
                let gap = if caught { snare::STANDOFF } else { 1. };
                let room = (terrain.0.x as f32 - x) * dx.signum() - gap;
                if room <= 0. {
                    kick.ticks = 0;
                    continue;
                }
                dx = dx.signum() * dx.abs().min(room);
            }
            let nx = x + dx;
            // At most 18/60 of a tile per tick, so the leading face cannot
            // skip a column. Habitat spawns stand 0.6 tile above their floor.
            // Keep a 0.02 tile margin for f32 rounding in distant regions.
            let col = (nx + dx.signum() * 0.499).floor() as i32;
            let top = (y - 0.7).floor() as i32;
            let bottom = (y + 0.58).floor() as i32;
            let unsupported = e.locomotion[i] == LocomotionKind::Ground
                && terrain.0.tile(nx.floor() as i32, bottom + 1) == TILE_AIR;
            if unsupported || (top..=bottom).any(|row| terrain.0.tile(col, row) != TILE_AIR) {
                kick.ticks = 0;
                continue;
            }
            e.x[i] = nx;
        }
    }

    /// Perform an open-world swept melee strike against nearby ecosystem creatures.
    fn open_world_melee(
        &mut self,
        aim_rad: f32,
        weapon: WeaponClass,
        tick: u64,
        terrain: &WorldTerrainQuery<'_>,
        swoop: bool,
    ) -> Option<(f32, f32)> {
        let mut contact = None;
        let (x, y) = (terrain.0.x as f32, terrain.0.y as f32);
        let spec = MeleeAttackSpec::preset(weapon);
        let kit = &terrain.0.roots.kit;
        let normal_reach = spec.outer_reach + 0.6;
        let reach = if weapon == WeaponClass::Spear {
            kit.reach() as f32
        } else {
            normal_reach
        };
        // Scope events to the latest swing, reusing the bounded engine buffer.
        self.combat_events.clear();
        let mut hits = 0usize;
        let mut contacts = [(0usize, 0f32, 0f32); LEVIATHAN_FRAME_MAX_ECO];
        let mut best = (f32::INFINITY, f32::INFINITY);
        let mut lead = None;
        self.particles.emit_weapon_trail(
            x + aim_rad.cos() * 1.1,
            y + aim_rad.sin() * 1.1,
            aim_rad.cos(),
            aim_rad.sin(),
            [1.0, 0.95, 0.82, 0.95],
        );
        for i in 0..self.ecosystem.entity_count().min(LEVIATHAN_FRAME_MAX_ECO) {
            if !self.ecosystem.alive[i] {
                continue;
            }
            let dx = self.ecosystem.x[i] - x;
            let dy = self.ecosystem.y[i] - y;
            let distance_sq = dx * dx + dy * dy;
            let dist = distance_sq.sqrt();
            if dist > reach {
                continue;
            }
            let error = crate::combat::angle_diff(dy.atan2(dx), aim_rad).abs();
            let tip = weapon == WeaponClass::Spear
                && kit.spear_tip(distance_sq.into(), error.cos().into());
            if (!tip && dist > normal_reach)
                || !crate::combat::has_terrain_los(
                    x,
                    y,
                    self.ecosystem.x[i],
                    self.ecosystem.y[i],
                    terrain,
                )
            {
                continue;
            }
            if error <= spec.sweep_span_rad * 0.5 + spec.half_arc_rad {
                // One intended target for either technique. Favor direction,
                // then the nearer target, then stable slot order.
                let rank = (error, dist);
                if rank < best {
                    best = rank;
                    lead = Some((i, tip));
                }
                contacts[hits] = (i, dx, dy);
                hits += 1;
            }
        }
        // An empty normal arc is the only opening for a longer point.
        // Keep ordinary contact resolution and consume at most one counter.
        if hits == 0 && weapon == WeaponClass::Spear {
            if let Some(hit) = self.longpoint(terrain, aim_rad, reach) {
                lead = Some((hit.0, false));
                contacts[0] = hit;
                hits = 1;
            }
        }
        // A downward blow into bare ground can spend a parry for space.
        // A body in the sweep always takes the original Maul strike instead.
        if hits == 0 && weapon == WeaponClass::Hammer && aim_rad.sin() >= 0.99 {
            self.heelstrike(terrain, spec.knockback);
        }
        // A crossed cut changes the critical roll of a single real contact.
        // All normal sweep, distance, obstruction and counter rules still apply.
        let crossed = self.crosscut.contact(
            tick,
            lead.filter(|_| hits == 1 && !swoop && self.patrol_origin.is_some()
                && self.player_combat.guard.counter_ready_ticks == 0)
                .map(|(i, _)| i)
                .filter(|&i| self.ecosystem.faction[i] == 1
                    && self.ecosystem.role[i] == SpeciesRole::PackHunter)
                .map(|i| self.ecosystem.id[i]),
        );
        for &(i, dx, dy) in &contacts[..hits] {
            let counter = self.player_combat.guard.counter_ready_ticks > 0
                && lead.is_some_and(|(slot, _)| slot == i);
            let tip = lead == Some((i, true))
                && !counter
                && self.ecosystem.state[i] == EcologyState::Telegraph;
            let slipped = weapon == WeaponClass::Spear && hits == 1 && !counter && !tip && !swoop
                && best.1 < 3. && best.0.cos() >= 0.98 && dy.abs() <= 0.72
                && self.slipwake(terrain, i, dx);
            let mut foe = Combatant::new(
                self.ecosystem.id[i],
                1,
                self.ecosystem.x[i],
                self.ecosystem.y[i],
                self.ecosystem.max_hp[i],
            );
            foe.hp = self.ecosystem.hp[i];
            let _ = apply_strike_to_combatant(
                1,
                spec.base_damage,
                spec.poise_damage,
                spec.element,
                spec.is_heavy,
                if crossed || slipped { 1. } else { spec.crit_chance },
                // The engine applies a 1.5x weak point bonus as well. Keep
                // the grounded tip at normal spear critical damage (36).
                if tip { 1.2 } else { spec.crit_mult },
                spec.knockback,
                (-dy).atan2(-dx),
                spec.status_apply,
                CriticalContext {
                    seed: tick ^ 0xA5A5,
                    tick,
                    weak_point: tip,
                    backstab: false,
                    counter_attack: counter,
                    airborne_or_mounted: matches!(
                        self.player_combat.locomotion,
                        CombatLocomotion::Jumping
                            | CombatLocomotion::Falling
                            | CombatLocomotion::Flight
                            | CombatLocomotion::Mounted
                    ),
                },
                &mut foe,
                &mut self.combat_events,
                tick,
            );
            let damage = self.ecosystem.hp[i] - foe.hp;
            // Only a single, lethal third blade contact shortens recovery.
            // No free hit, counter, damage modifier or buffer for the next input.
            self.crosscut.finish(hits == 1 && damage > 0. && !foe.alive);
            if weapon == WeaponClass::Hammer && hits == 1 && damage > 0. && !foe.alive
                && !counter && !swoop && (2.0..=2.8).contains(&best.1) && best.0.cos() >= 0.98
            {
                self.arm_bellvault(terrain, i, dx);
            }
            if slipped && damage > 0. {
                self.ground_strike = patrol::GroundStrike::Slipwake(if dx < 0. { -1 } else { 1 });
            }
            self.ecosystem.hp[i] = foe.hp;
            self.ecosystem.record_damage_threat(i, 1, x, y, damage);
            if counter {
                if weapon == WeaponClass::Hammer && hits == 1 && damage > 0. {
                    self.anvil(terrain, i);
                }
                self.player_combat.guard.counter_ready_ticks = 0;
            }
            if !foe.alive {
                self.ecosystem.alive[i] = false;
            } else {
                let speed = spec.knockback * dx / dx.hypot(dy).max(0.001);
                self.recoil[i] = Recoil {
                    speed,
                    ticks: if speed.abs() > 0.01 { RECOIL_TICKS } else { 0 },
                    pull: spec.knockback < 0.,
                };
                // Catch a winding-up hunter with a hook or a heavy blow.
                // Committed bolts remain in flight and light hits cannot
                // continuously reset the recovery clock.
                // Only the aimed, visible patrol hunter below the hero.
                // Never cancel a bolt in flight, roll damage twice or extend recovery.
                let swept = swoop && dy > 0. && damage > 0. && !counter && !tip
                    && lead.is_some_and(|(slot, _)| slot == i)
                    && self.patrol_origin.is_some()
                    && self.ecosystem.faction[i] == 1
                    && self.ecosystem.role[i] == SpeciesRole::PackHunter;
                // The haft can check one committed lunge inside the tip's
                // reach. Reuse this contact, damage roll, line and recovery.
                let shorthaft = weapon == WeaponClass::Spear && hits == 1 && damage > 0.
                    && !counter && !tip && !swoop && (1.25..3.).contains(&best.1)
                    && best.0.cos() >= 0.99 && dy.abs() <= 0.72
                    && self.can_check_lunge(terrain, i, dx);
                let courser = hits == 1 && damage > 0. && !counter && !tip && !swoop
                    && (1.25..3.).contains(&best.1) && best.0.cos() >= 0.98
                    && self.check_courser(terrain, i);
                if (counter || tip || swept || shorthaft || courser || spec.is_heavy || weapon == WeaponClass::HookWhip)
                    && self.ecosystem.state[i] == EcologyState::Telegraph
                {
                    if swept {
                        contact = Some((self.ecosystem.x[i], self.ecosystem.y[i]));
                    }
                    if weapon == WeaponClass::HookWhip && hits == 1 && damage > 0.
                        && !counter && !swoop && best.1 >= 3.25 && best.0.cos() >= 0.98
                        && !self.wingover(terrain.0, i, dx, dy)
                    {
                        self.catch_hook(terrain, i, dx);
                    }
                    self.interrupt_windup(i);
                    if shorthaft {
                        self.ground_strike = patrol::GroundStrike::Shorthaft(if dx < 0. { -1 } else { 1 });
                    } else if courser {
                        self.ground_strike = patrol::GroundStrike::Courser {
                            side: if dx < 0. { -1 } else { 1 },
                            broken: true,
                        };
                    }
                }
            }
            self.particles.emit_impact_sparks(
                self.ecosystem.x[i],
                self.ecosystem.y[i],
                10,
                if counter || tip || crossed || slipped {
                    [0.58, 0.98, 0.86, 1.0]
                } else {
                    [1.0, 0.78, 0.35, 1.0]
                },
                true,
            );
        }
        self.last_combat_hits = self.last_combat_hits.saturating_add(hits as u32);
        contact
    }

    /// Write a single-lock packed frame snapshot for `nativeReadLeviathanFrame`.
    pub fn pack_frame(&self, out: &mut [i32]) -> usize {
        if out.len() < 8 {
            return 0;
        }
        out.fill(0);
        let mut snaps = Vec::new();
        if self.projectiles.active_count() != 0 {
            snaps.reserve_exact(self.projectiles.active_count());
            self.projectiles
                .write_snapshots(&mut snaps, LEVIATHAN_FRAME_MAX_PROJS);
        }
        let seg_count = self
            .boss_rig
            .as_ref()
            .and_then(|b| b.chain.as_ref())
            .map(|c| c.segment_count.min(LEVIATHAN_FRAME_MAX_SEGS))
            .unwrap_or(0);

        let mut cursor = 8usize;
        let mut projs_written = 0usize;
        for sn in &snaps {
            if cursor + 6 > out.len() {
                break;
            }
            out[cursor] = (sn.kind as i32)
                | ((sn.element as i32) << 8)
                | ((sn.faction as i32) << 16)
                | (i32::from(sn.stuck) << 24);
            out[cursor + 1] = (sn.x * 64.0).round() as i32;
            out[cursor + 2] = (sn.y * 64.0).round() as i32;
            out[cursor + 3] = (sn.vx * 64.0).round() as i32;
            out[cursor + 4] = (sn.vy * 64.0).round() as i32;
            out[cursor + 5] = (sn.radius * 64.0).round() as i32;
            cursor += 6;
            projs_written += 1;
        }

        let mut segs_written = 0usize;
        if let Some(chain) = self.boss_rig.as_ref().and_then(|b| b.chain.as_ref()) {
            for i in 0..seg_count {
                if cursor + 3 > out.len() {
                    break;
                }
                out[cursor] = (chain.seg_x[i] * 64.0).round() as i32;
                out[cursor + 1] = (chain.seg_y[i] * 64.0).round() as i32;
                out[cursor + 2] = i as i32;
                cursor += 3;
                segs_written += 1;
            }
        }

        let mut eco_written = 0usize;
        for i in 0..self.ecosystem.entity_count() {
            if !self.ecosystem.alive[i] {
                continue;
            }
            if cursor + 4 > out.len() || eco_written >= LEVIATHAN_FRAME_MAX_ECO {
                break;
            }
            out[cursor] =
                (self.ecosystem.species_id[i] as i32) | ((self.ecosystem.state[i] as i32) << 16);
            out[cursor + 1] = (self.ecosystem.x[i] * 64.0).round() as i32;
            out[cursor + 2] = (self.ecosystem.y[i] * 64.0).round() as i32;
            out[cursor + 3] = self.ecosystem.hp[i].round() as i32;
            cursor += 4;
            eco_written += 1;
        }

        out[0] = LEVIATHAN_FRAME_MAGIC;
        out[1] = projs_written as i32;
        out[2] = segs_written as i32;
        out[3] = eco_written as i32;
        out[4] = self.particles.active_count() as i32;
        out[5] = self.quality as i32;
        out[6] = self.last_combat_hits as i32;
        out[7] = self.last_parries as i32;
        cursor
    }
}

impl Default for LeviathanSession {
    fn default() -> Self {
        Self::new()
    }
}

struct WorldTerrainQuery<'a>(&'a VesperWorld);

impl<'a> TerrainQuery2D for WorldTerrainQuery<'a> {
    fn surface(&self, tx: i32, ty: i32) -> TileSurface2D {
        if self.0.tile(tx, ty) != TILE_AIR {
            TileSurface2D::Solid
        } else {
            TileSurface2D::Empty
        }
    }
}

impl VesperWorld {
    #[cfg(test)]
    pub(crate) fn wake_test_patrol(&mut self) {
        let mut cell = std::mem::take(&mut self.leviathan);
        self.wake_patrol(cell.ensure_mut());
        self.leviathan = cell;
    }

    /// An intentional attack wakes a small patrol in reachable local habitat.
    /// The simulation sleeps until the player draws a weapon and strikes.
    fn wake_patrol(&mut self, s: &mut LeviathanSession) {
        let site = if self.roots.watch.fighting.is_none() { self.challenge() } else { None };
        if let Some((x, y)) = s.patrol_origin {
            if (x - self.x).abs().max((y - self.y).abs()) >= 36.
                || (site.is_some() && !s.ecosystem.alive.iter().any(|&v| v)) {
                self.roots.watch.fighting = None;
                s.ecosystem = EcosystemWorld2D::new(LEVIATHAN_FRAME_MAX_ECO, 16);
                s.patrol_origin = None;
                s.clear_stormglass();
                s.crosscut = crosscut::Pair::default();
                s.windups = Default::default();
                s.recoil.fill(Recoil::default());
                s.player_combat.guard.counter_ready_ticks = 0;
            }
        }
        if s.ecosystem.entity_count() != 0 {
            // An approaching patrol may defend this watch. Never replace a
            // living enemy or award credit for a fight that already ended.
            if let Some(site) = site {
                if s.patrol_origin.is_some() && (0..s.ecosystem.entity_count()).any(|i| {
                    s.ecosystem.alive[i] && (s.ecosystem.x[i] - self.x as f32).abs() <= 12.
                        && (s.ecosystem.y[i] - self.y as f32).abs() <= 7.
                }) {
                    self.roots.watch.fighting = Some(site);
                }
            }
            return;
        }
        let (ox, oy) = (self.x.floor() as i32, self.y.floor() as i32);
        for (i, side) in [1, -1].into_iter().enumerate() {
            let Some((x, y)) = (4..=9).find_map(|d| {
                let x = ox + d * side;
                (-3..=3).find_map(|h| {
                    let y = oy + h;
                    (self.tile(x, y) == TILE_AIR
                        && self.tile(x, y - 1) == TILE_AIR
                        && self.tile(x, y + 1) != TILE_AIR)
                        .then_some((x, y))
                })
            }) else {
                continue;
            };
            let Some(h) = self.height_climate(x, y) else {
                continue;
            };
            let Some(row) = crate::genesis::ecology::COMMUNITIES
                .iter()
                .position(|v| v.habitat == h)
            else {
                continue;
            };
            // Aquatic communities are handled by the existing river simulation.
            if matches!(row, 5 | 6) {
                continue;
            }
            let flight = row < 5;
            s.patrol_origin = Some((self.x, self.y));
            s.ecosystem.spawn(EcoEntityDesc {
                id: 500 + i as u32,
                species_id: 5 + 2 * row as u16,
                faction: 1,
                pack_id: 1,
                role: SpeciesRole::PackHunter,
                locomotion: if flight {
                    LocomotionKind::Flight
                } else {
                    LocomotionKind::Ground
                },
                x: x as f32 + 0.5,
                y: y as f32 + 0.4,
                hp: 40.,
                max_hp: 40.,
                move_speed: 2.2,
                vision_range: 13.,
                vision_half_arc_cos: -1.,
                hearing_range: 9.,
                attack_range: 3.6,
                territory_radius: 16.,
            });
        }
        if s.ecosystem.entity_count() != 0 {
            self.roots.watch.fighting = site;
        }
    }

    // Page 96 has always carried the hunt focus word. Outside a hunt a
    // drawn staff can now read its own live field pool without allocating
    // a Leviathan session. The rim reports charge, not aim or pool space.
    pub(crate) fn field_staff_word(&self) -> i32 {
        if !self.roots.kit.channeling()
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || self.road.down()
            || self.roots.hearth.hp <= 0
        {
            return 0;
        }
        let focus = self.leviathan.get().map_or(120, |s| s.focus);
        i32::from(focus) | (6 << 8) | (i32::from(self.starwell_active()) << 13)
    }

    // A two-bit mask in live LEV1 order. Do not wake a patrol just to
    // offer a hint. The actual swing still resolves aim, ties and damage.
    pub(crate) fn swoop_openings(&self) -> [i32; 3] {
        let Some(s) = self.leviathan.get() else { return [0; 3] };
        if s.patrol_origin.is_none()
            || s.next_strike > self.clock_ticks.max(0) as u64
            || s.player_combat.guard.counter_ready_ticks > 0
        {
            return [0; 3];
        }
        let kit = &self.roots.kit;
        let reach = MeleeAttackSpec::preset(kit.field_weapon()).outer_reach + 0.6;
        let (x, y) = (self.x as f32, self.y as f32);
        let mut openings = [0; 3];
        let e = &s.ecosystem;
        let mut slot = 0;
        for i in 0..e.entity_count().min(LEVIATHAN_FRAME_MAX_ECO) {
            if !e.alive[i] {
                continue;
            }
            if slot >= 2 {
                return [0; 3];
            }
            let (dx, dy) = (e.x[i] - x, e.y[i] - y);
            let d2 = dx * dx + dy * dy;
            if e.faction[i] == 1
                && e.role[i] == SpeciesRole::PackHunter
                && e.state[i] == EcologyState::Telegraph
                && dy > 0.
                && d2 <= reach * reach
                && !kit.spear_tip(d2.into(), 1.)
                && crate::combat::has_terrain_los(x, y, e.x[i], e.y[i], &WorldTerrainQuery(self))
            {
                let ticks = e.state_ticks[i].min(self.swoop.remaining.into()) as i32;
                if ticks > 0 {
                    openings[0] |= 1 << slot;
                    openings[1 + slot] = ticks;
                }
            }
            slot += 1;
        }
        openings
    }

    pub(crate) fn field_attack(&mut self, dx: i32, dy: i32, cast: bool) -> bool {
        if self.road.down() || self.bell.view.site.is_some() || self.roots.hearth.hp <= 0 {
            return false;
        }
        let tick = self.clock_ticks.max(0) as u64;
        let kit = &self.roots.kit;
        let kind = kit.cast_kind();
        if cast && kind == 0 {
            return false;
        }
        let ranged = cast || (3..=6).contains(&kind);
        let price = if !ranged || (3..=5).contains(&kind) {
            0
        } else if kind == 6 {
            60
        } else {
            40
        };
        let mut cell = std::mem::take(&mut self.leviathan);
        let s = cell.ensure_mut();
        if tick < (if cast { s.next_cast } else { s.next_strike }) || s.focus < price {
            self.leviathan = cell;
            return false;
        }
        // The precision skill remains a single shaft. Only a primary draw
        // commits the loaded weapon's volley, after checking pool capacity.
        let draw = if cast { None } else { kit.bow_draw() };
        let skirl = kit.quick_bow().filter(|_| draw.is_some() &&
            s.skirl(&WorldTerrainQuery(self), dx, dy));
        let volley = if skirl.is_some() {
            Volley::Skirl
        } else if draw.is_some_and(|d| d.windlass && d.shafts == 2) && self.rainpin(dx, dy) {
            Volley::Rainpin
        } else {
            Volley::Regular
        };
        let ok = if ranged {
            let counter =
                draw.is_some_and(|d| !d.windlass) || (!cast && kind == 6 && kit.channeling());
            let hunter = counter
                .then(|| s.sighted_hunter(&WorldTerrainQuery(self), (dy as f32).atan2(dx as f32)))
                .flatten();
            s.launch(
                (self.x as f32, self.y as f32),
                (dx as f32, dy as f32),
                kind,
                draw,
                hunter,
                volley,
            )
        } else {
            true
        };
        if ok {
            self.wake_patrol(s);
            let swoop = self.take_swoop(!ranged && dy > 0);
            let kit = &self.roots.kit;
            // Capture the accepted swing direction. Moving the cursor later
            // cannot redirect an old swipe, and a skill cannot renew it.
            s.blade = None;
            s.ground_strike = if !cast && kind == 6 && kit.channeling() {
                // Only an accepted, fully paid primary can ring the bell.
                s.hushbell(&WorldTerrainQuery(self), dx, dy)
            } else if volley == Volley::Rainpin {
                patrol::GroundStrike::Rainpin(dx.signum() as i8)
            } else if let Some(bow) = skirl {
                patrol::GroundStrike::Skirl { side: dx.signum() as i8, bow }
            } else {
                patrol::GroundStrike::None
            };
            if !ranged && !swoop && kit.field_weapon() == WeaponClass::Spear {
                s.start_courser(self, dx, dy);
            }
            s.silkcut = silkcut::Edge::None;
            if !ranged && kit.twin_knives() && self.wild.action.guard == 0
                && !self.wild.action.crouched && s.dry_footing(&WorldTerrainQuery(self))
            {
                s.crosscut.start(dx, dy);
            } else {
                s.crosscut = crosscut::Pair::default();
            }
            if ranged {
                s.focus -= price;
                s.next_cast = tick + 1;
            } else {
                let angle = (dy as f32).atan2(dx as f32);
                if kit.wire_sword() && self.wild.action.guard == 0 {
                    s.silkcut = silkcut::Edge::swing(dx, dy);
                    s.blade = Some(BladeWindow {
                        until: tick + BLADE_TICKS,
                        direction: (angle.cos(), angle.sin()),
                    });
                }
                if let Some(hit) = s.open_world_melee(
                    angle,
                    kit.field_weapon(),
                    tick,
                    &WorldTerrainQuery(self),
                    swoop,
                ) {
                    self.swoop.remaining = 18;
                    self.swoop.contact = Some(hit);
                    self.swoop.left = hit.0 < self.x as f32;
                }
                if matches!(s.ground_strike, patrol::GroundStrike::Wingover(_)) {
                    self.swoop.spent = true;
                }
            }
            let recovery = if s.crosscut.reprise() { 3 } else { kit.handling().1 as u64 };
            s.next_strike = tick + recovery;
            // The first accepted attack spends the opening, even a miss.
            for read in &mut s.windups {
                if matches!(read, patrol::Windup::Slipped { .. }) {
                    *read = patrol::Windup::Idle;
                }
            }
            if ranged {
                for _ in 0..draw.map_or(1, |d| d.shafts) {
                    self.roots.kit.loose_special();
                }
            }
            self.wild.serial = (self.wild.serial + 1) % 100000;
        }
        self.leviathan = cell;
        ok
    }

    /// Step active transient Leviathan systems on the same fixed tick as `VesperWorld`.
    pub(crate) fn step_leviathan(&mut self) {
        if self.leviathan.get().is_none() {
            return;
        }
        let px = self.x as f32;
        let py = self.y as f32;
        let tick = self.clock_ticks.max(0) as u64;
        let guard_ticks = self.wild.action.guard;
        let loco = if self.wild.action.anchor.is_some() {
            CombatLocomotion::Grappling
        } else if self.wild.action.riding {
            CombatLocomotion::Mounted
        } else if self.grounded_last_tick {
            CombatLocomotion::Ground
        } else if self.vy < 0.0 {
            CombatLocomotion::Jumping
        } else {
            CombatLocomotion::Falling
        };

        // Take session temporarily so we can borrow `&self` as `TerrainQuery2D` cleanly.
        let mut cell = std::mem::take(&mut self.leviathan);
        let q = WorldTerrainQuery(self);
        let mut wounded = false;
        let mut pack_impact = None;
        let on_trail =
            self.wild.hunt.is_none() && self.bell.view.site.is_none() && !self.road.down();
        if let Some(s) = cell.get_mut() {
            if !on_trail || self.roots.hearth.hp <= 0 {
                s.clear_stormglass();
            }
            if s.focus < 120 {
                // A live Starwell takes precedence. The two shelters never stack.
                let charge = 1 + u8::from(on_trail && (self.starwell_active() || self.velvetdeep_active()));
                s.focus = (s.focus + charge).min(120);
            }
            s.hit_grace = s.hit_grace.saturating_sub(1);
            let incoming = s.approaching(&q);
            s.player_combat.x = px;
            s.player_combat.y = py;
            s.player_combat.locomotion = loco;
            let crouched = on_trail && self.wild.action.crouched;
            if !on_trail || !self.roots.kit.wire_sword() || guard_ticks != 0
                || self.wild.action.dodge.evading() || self.roots.hearth.hp <= 0
            {
                s.silkcut = silkcut::Edge::None;
            }
            if !on_trail || !self.roots.kit.twin_knives() || guard_ticks != 0
                || crouched || self.roots.hearth.hp <= 0 || !s.dry_footing(&WorldTerrainQuery(self))
            {
                s.crosscut = crosscut::Pair::default();
            }
            s.blade = s.blade.filter(|blade| {
                tick <= blade.until
                    && on_trail
                    && guard_ticks == 0
                    && !self.wild.action.dodge.evading()
                    && self.roots.hearth.hp > 0
                    && self.roots.kit.wire_sword()
            });
            // Use LEVIATHAN's directional parry test on the actual incoming
            // velocity. Ordinary guard retains its full dome and rest timer.
            let (face_x, face_y, arc) = s.blade.map_or((1., 0., -1.), |blade| {
                (blade.direction.0, blade.direction.1, 0.8)
            });
            s.target_scratch.clear();
            s.target_scratch.push(ProjectileTarget2D {
                id: 1,
                faction: 0,
                x: px,
                y: py + if crouched { 0.22 } else { 0. },
                half_w: 0.4,
                half_h: if crouched { 0.50 } else { 0.72 },
                shield_active: guard_ticks > 0,
                parry_active: guard_ticks > 12 || s.blade.is_some(),
                shield_dir_x: face_x,
                shield_dir_y: face_y,
                shield_half_arc_cos: arc,
                melee_deflect_active: false,
                // Skip only this target during the brief field evade. The
                // bolt still travels, hits terrain and can catch a late exit.
                alive: !(on_trail && self.wild.action.dodge.evading()),
            });
            for i in 0..s.ecosystem.entity_count() {
                if !s.ecosystem.alive[i] {
                    continue;
                }
                s.target_scratch.push(ProjectileTarget2D {
                    id: s.ecosystem.id[i],
                    faction: 1,
                    x: s.ecosystem.x[i],
                    y: s.ecosystem.y[i],
                    half_w: 0.5,
                    half_h: 0.7,
                    shield_active: false,
                    parry_active: false,
                    shield_dir_x: -1.0,
                    shield_dir_y: 0.0,
                    shield_half_arc_cos: 0.5,
                    melee_deflect_active: false,
                    alive: true,
                });
            }

            let dt = 1.0 / 60.0;
            let mut reflected = false;
            s.projectiles.step(dt, &q, &s.target_scratch);
            for event in 0..s.projectiles.events.len() {
                match s.projectiles.events[event] {
                    ProjectileEvent::ParryReflected {
                        x, y, new_owner_id, ..
                    } => {
                        reflected |= new_owner_id == 1;
                        s.last_parries = s.last_parries.saturating_add(1);
                        s.particles
                            .emit_impact_sparks(x, y, 14, [0.58, 0.98, 0.86, 1.0], true);
                    }
                    ProjectileEvent::ShieldBlocked { x, y, .. } => {
                        s.particles
                            .emit_impact_sparks(x, y, 8, [1.0, 0.8, 0.45, 1.0], true);
                    }
                    ProjectileEvent::HitTarget {
                        handle,
                        kind,
                        target_id,
                        owner_id,
                        poise_damage,
                        damage,
                        x,
                        y,
                        ..
                    } => {
                        // Storm shafts pierce. A body hit spends the opportunity
                        // to conduct, even if the shaft later strikes the bed.
                        if kind == ProjectileKind::LightningBolt {
                            s.take_storm_arrow(handle);
                        }
                        if target_id == 1 && on_trail && s.hit_grace == 0 && guard_ticks == 0 {
                            wounded = true;
                            if kind == ProjectileKind::EnemyProjectile
                                && s.patrol_origin.is_some()
                                && (0..s.ecosystem.entity_count()).any(|i| {
                                    s.ecosystem.id[i] == owner_id
                                        && s.ecosystem.faction[i] == 1
                                        && s.ecosystem.role[i] == SpeciesRole::PackHunter
                                })
                            {
                                pack_impact = Some((x, y));
                            }
                            s.hit_grace = 90;
                        } else if let Some(ei) = (0..s.ecosystem.entity_count())
                            .find(|&k| s.ecosystem.alive[k] && s.ecosystem.id[k] == target_id)
                        {
                            if on_trail && owner_id == 1 && s.cover_retreat(handle, target_id, damage) {
                                s.particles.emit_impact_sparks(
                                    px, py, 14, [0.58, 0.98, 0.86, 1.0], true,
                                );
                            }
                            s.ecosystem.hp[ei] = (s.ecosystem.hp[ei] - damage).max(0.0);
                            s.ecosystem.record_damage_threat(ei, 1, px, py, damage);
                            if s.ecosystem.hp[ei] <= 0.0 {
                                s.ecosystem.alive[ei] = false;
                            } else if on_trail
                                && owner_id == 1
                                && poise_damage >= WINDLASS_POISE
                                && s.ecosystem.state[ei] == EcologyState::Telegraph
                            {
                                // Only a live warning can be interrupted. A
                                // second impact cannot extend the recovery.
                                s.interrupt_windup(ei);
                            }
                            s.last_combat_hits = s.last_combat_hits.saturating_add(1);
                        }
                        s.particles
                            .emit_impact_sparks(x, y, 10, [1.0, 0.65, 0.3, 1.0], true);
                    }
                    ProjectileEvent::HitTerrain {
                        handle, kind, tile_x, tile_y, normal_y, x, y, ..
                    } => {
                        if kind == ProjectileKind::LightningBolt && normal_y < -0.99 {
                            if let Some(side) = s.take_storm_arrow(handle) {
                                s.stormglass(self, tile_x, tile_y - 1, side);
                            }
                        }
                        s.particles
                            .emit_impact_sparks(x, y, 5, [0.85, 0.82, 0.72, 0.85], false);
                    }
                    _ => {}
                }
            }
            if on_trail {
                s.read_crossing(&q, incoming);
                s.ecosystem.step(dt, px, py, 1, 0, &[], &q);
                s.read_patrol(&q);
                for index in 0..s.ecosystem.events.len() {
                    if let crate::ecosystem::EcosystemEvent::AttackTriggered {
                        attacker_id,
                        target_id: 1,
                        x,
                        y,
                        aim_rad,
                    } = s.ecosystem.events[index]
                    {
                        if let Some(angle) = s.bolt_heading(attacker_id, x, y, aim_rad, &q) {
                            let bolt = ProjectileSpec::preset(
                                ProjectileKind::EnemyProjectile,
                                attacker_id,
                                1,
                                x,
                                y,
                                angle.cos() * 6.,
                                angle.sin() * 6.,
                            );
                            if let Some(handle) = s.projectiles.spawn(bolt) {
                                s.remember_shot(attacker_id, handle);
                            }
                        }
                    }
                }
                s.step_recoil(&q);
            } else {
                // Never resume a shove or half-spent warning after a hunt.
                s.recoil.fill(Recoil::default());
                s.suspend_patrol();
            }
            if let Some(boss) = s.boss_rig.as_mut() {
                boss.step(dt, px, py, guard_ticks > 12);
                if let Some(hunt) = self.wild.hunt.as_ref() {
                    hunt.align_parts(boss);
                }
            }
            let _ = s.living_terrain.step();
            s.particles.step(dt);
            s.player_combat.tick(&mut s.combat_events, tick);
            // Begin after the tick so the entire 90-tick window is playable.
            // Ordinary late blocks never grant or refresh a counter.
            if !on_trail || self.roots.hearth.hp <= 0 || !s.ecosystem.alive.iter().any(|&a| a) {
                s.player_combat.guard.counter_ready_ticks = 0;
            } else if reflected {
                s.backdraw.fill(None);
                s.player_combat.guard.counter_ready_ticks = RIPOSTE_TICKS;
                if s.blade.take().is_some() {
                    // Return control on contact. A whiff, block or ordinary
                    // guard parry still pays the full weapon recovery.
                    s.silkcut.catch_light(&mut s.focus);
                    s.next_strike = tick;
                }
            }
        }
        if let Some((x, y)) = pack_impact {
            if self.shuttle_catch() {
                wounded = false;
                if let Some(s) = cell.get_mut() {
                    s.particles.emit_impact_sparks(x, y, 14, [0.65, 0.97, 0.94, 1.0], true);
                }
            }
        }
        self.leviathan = cell;
        if wounded && self.wild.action.ward == 0 {
            let damage = if self.roots.kit.armor_count() > 0 || self.prismway_guard() {
                1
            } else {
                2
            };
            self.hearth_damage(damage);
        }
        self.settle_watch();
    }

    /// Public helper exposing batched Leviathan runtime telemetry & entities for JNI/HUD.
    pub fn read_leviathan_frame(&self, out: &mut [i32]) -> usize {
        let used = match self.leviathan.get() {
            Some(s) if self.wild.hunt.is_none() => s.pack_frame(out),
            Some(s) => {
                let used = s.pack_frame(out);
                if used < 8 {
                    return 0;
                }
                let start = 8 + out[1] as usize * 6;
                if let Some(hunt) = self.wild.hunt.as_ref() {
                    let links = out[2] as usize;
                    hunt.align_chain(&mut out[start..start + links * 3]);
                }
                let slots =
                    (LEVIATHAN_FRAME_MAX_PROJS - out[1] as usize).min((out.len() - used) / 6);
                let mut extra = [0; 16 * 6];
                let count = self.pack_hunt_shots(&mut extra[..slots.min(16) * 6]);
                out.copy_within(start..used, start + count * 6);
                out[start..start + count * 6].copy_from_slice(&extra[..count * 6]);
                out[1] += count as i32;
                used + count * 6
            }
            None => {
                if out.len() >= 8 {
                    out[..8].fill(0);
                    out[0] = LEVIATHAN_FRAME_MAGIC;
                    8
                } else {
                    0
                }
            }
        };
        if used >= 8
            && self.wild.hunt.is_none()
            && self.bell.view.site.is_none()
            && !self.road.down()
            && self.roots.hearth.hp > 0
        {
            // Preserve the quality low byte, then parry, strike and dodge.
            // A practice dodge needs no patrol allocation or new JNI calls.
            if let Some(s) = self.leviathan.get() {
                let tick = self.clock_ticks.max(0) as u64;
                let recovery = s.next_strike.saturating_sub(tick).min(20);
                let counter = s.player_combat.guard.counter_ready_ticks.min(RIPOSTE_TICKS);
                out[5] |= (i32::from(counter) << 8) | ((recovery as i32) << 16);
            }
            out[5] |= self.wild.action.dodge.frame_bits();
        }
        used
    }

    /// Accessor for Leviathan tests & adapters.
    pub fn leviathan_stats(&self) -> (usize, usize, usize, u32, u32) {
        match self.leviathan.get() {
            Some(s) => (
                s.projectiles.active_count(),
                s.ecosystem.entity_count(),
                s.particles.active_count(),
                s.last_combat_hits,
                s.last_parries,
            ),
            None => (0, 0, 0, 0, 0),
        }
    }
}

#[cfg(test)]
mod prismway_tests;
