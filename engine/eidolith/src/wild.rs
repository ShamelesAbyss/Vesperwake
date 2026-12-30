//! WLD1 is an opt-in extension to VPC1. No changes to Classic or TRL1.
mod meadow;
mod migration;
pub(crate) mod brood;
mod grazing;
mod neighbours;
#[cfg(test)]
mod noosphere_trial;
#[cfg(test)]
mod rusk;
mod aurelia;
mod cord;
use crate::{
    cataclysm::{History, Identity},
    vesper_world::VesperWorld,
    worldforge::WorldKey,
};
#[derive(Clone, Debug, Default)]
pub struct Wild {
    pub(crate) action: aurelia::Action,
    pub(crate) bed: Option<Box<crate::hunt::bed::Bed>>,
    pub(crate) remedy: Option<(i32, i64)>,
    pub(crate) hunt: Option<crate::hunt::Hunt>,
    pub(crate) serial: i32,
    pub(crate) pulse: u8,
    pub(crate) salvage: Option<(i32, i64)>,
    // A site for the one-shot flourish. Only the victory mask is durable.
    pub(crate) sundering: Option<(i32, i32)>,
    pub animals: [Animal; 3],
    // Short-lived cue on the active visitor, never an inventory or history event.
    last_cut: Option<(i32, i32)>,
    // The nearest visitor borrows the existing WLD1
    // presentation slot when no landmark animal is nearby. No save page.
    visitor: Option<Visitor>,
    neighbours: neighbours::Neighbours,
    meadow: meadow::Meadow,
    migration: migration::Passage,
    forage: grazing::Forage,
    pub(crate) roost: Option<crate::marsh::Roost>,
    pub history: Option<History>,
    pub tools: u32,
}
pub fn identity(k: WorldKey) -> Identity {
    Identity {
        slot_id: u128::from_be_bytes(k.id),
        world: crate::genesis::World {
            size: k.size,
            seed: k.seed,
        },
    }
}
impl Wild {
    // Read the live actors once. The focused visitor is removed from the
    // resident array by the encounter lane. Never scan undiscovered terrain.
    pub(crate) fn local_reading(&self, now:i64) -> (u32,u32,u64) {
        let mut count=0;
        let mut alert=0;
        let mut digest=0u64;
        for a in self.animals.iter().chain(self.visitor.iter().map(|v|&v.actor))
            .chain(self.neighbours.slots.iter().flatten().map(|v|&v.actor))
            .filter(|a|a.awake)
        {
            count+=1;
            alert+=u32::from(a.alarm>now);
            digest=digest.rotate_left(11) ^ ((a.x as u32 as u64)<<32) ^ a.y as u32 as u64;
            digest=digest.wrapping_mul(31).wrapping_add(a.intent as u64);
        }
        (count,alert,digest)
    }

    pub(crate) fn append(&self, out: &mut Vec<u8>) {
        if let Some(h) = &self.history {
            out.extend(b"WLD1");
            out.extend(h.encode());
            out.extend(self.tools.to_be_bytes())
        }
    }
    pub(crate) fn read(key: WorldKey, b: &[u8]) -> Result<Self, &'static str> {
        if b.is_empty() {
            return Ok(Self::default());
        }
        if b.len() != 50 || &b[..4] != b"WLD1" {
            return Err("invalid Wild page");
        }
        let h = History::decode(identity(key), &b[4..46]).ok_or("bad Wild history")?;
        let tools = u32::from_be_bytes(b[46..].try_into().unwrap());
        if tools & !15 != 0 {
            return Err("unsupported Wild equipment");
        }
        if h.is_native()
            && !(matches!(tools, 0 | 1)
                || (tools == 3 && h.age() == crate::cataclysm::Age::Ascension))
        {
            return Err("invalid native Chime progression");
        }
        // A pre-Chime history can carry a difficulty, never victories.
        // Otherwise choosing a blight would silently erase an earned mask.
        if tools & 1 == 0 && h.count() != 0 {
            return Err("inconsistent Wild progression");
        }
        Ok(Self {
            history: Some(h),
            tools,
            ..Self::default()
        })
    }
}
impl VesperWorld {
    pub fn wild_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if let Some(k) = self.continental_key() {
            p[0] = 0x574c4431;
            self.publish_hunt(&mut p);
            p[27] = k.size as i32;
            // In a duel the sixteenth-tile target occupies the absent
            // animal slot. Never replace it with a nearby landmark actor.
            if p[14] > 0 {
                return p;
            }
            let local = self.site_actor();
            let visitor = self.wild.visitor.filter(|_| self.wild.hunt.is_none());
            let actor = match (local, visitor) {
                (Some((kind, a, d)), _) if d <= 14 * 16 => Some((kind, a)),
                (_, Some(v)) => Some((v.kind, v.actor)),
                (other, _) => other.map(|(kind, a, _)| (kind, a)),
            };
            if let Some((kind, a)) = actor {
                p[1] = kind;
                p[2] = a.x;
                p[3] = a.y;
                p[4] = a.facing;
                p[5] = a.intent;
                p[6] = i32::from(a.goal == (a.x, a.y));
                p[7] = (self.clock_ticks % 240) as i32;
            }
            self.publish_marsh(&mut p);
        }
        p
    }
}
use crate::{
    genesis::{
        ecology::{Behavior, Intent, Weather, COMMUNITIES},
        Matter,
    },
    trails::Ruin,
};
// The three landmark ids retain their native rigs. The same animal slot
// holds pairs from the herb/community table on Deep Country. No commands,
// inventory entries or persisted animal ids.
const RANGE: i32 = 4;
const WATCH: i32 = 8;
const LUNGE: i32 = 9;
const RETREAT: i32 = 10;
const FEED: i32 = 11;
const WARD: i32 = 12;
#[derive(Clone, Copy, PartialEq, Eq)]
enum Travel {
    Water,
    Air,
    Foot,
}
fn species(kind: i32) -> crate::genesis::ecology::Species {
    let i = (kind - RANGE) as usize;
    COMMUNITIES[i / 2].fauna[i % 2]
}
fn travel(kind: i32) -> Travel {
    // The Spire Dragon guards an aerial perch, not a terrestrial floor.
    if kind == RANGE + 7 {
        return Travel::Air;
    }
    if matches!((kind - RANGE) / 2, 5 | 6) {
        return Travel::Water;
    }
    match species(kind).behavior {
        Behavior::Drift | Behavior::Flock | Behavior::Dive => Travel::Air,
        _ => Travel::Foot,
    }
}
/// One owner per natural site, independent of the collision/view chunk caches.
/// Coordinates in sixteenths of a tile. Sleep freezes locomotion, not the day.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Animal {
    pub x: i32,
    pub y: i32,
    pub goal: (i32, i32),
    pub intent: i32,
    pub facing: i32,
    pub alarm: i64,
    pub next: i64,
    pub awake: bool,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Visitor {
    kind: i32,
    root: (i32, i32),
    variant: i32,
    actor: Animal,
    climb: Option<Climb>,
    grazing: grazing::Gait,
}
// WorldForge chooses a direction. The Vesperwake visitor still owns its
// pose, lifetime and movement. One call per decision, never a second tick.
use crate::worldforge::{
    cosmogenesis::CosmoMatter,
    overdrive::{AiActor, AiGoal, AiSpeciesKind, LocomotionClass},
    watershed::COSMO_RIVER,
};
const BARK_VOLE: i32 = 30;
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Climb {
    lip: (i32, i32),
    dir: i32,
    leg: u8,
}
impl VesperWorld {
    fn ground_escape(
        &self,
        kind: i32,
        from: (i32, i32),
        noise: (i32, i32),
    ) -> Option<((i32, i32), Option<Climb>)> {
        let (x, y) = from;
        let mut grazer = AiActor::new(
            kind as u64,
            AiSpeciesKind::Grazer,
            LocomotionClass::Ground,
            x,
            y,
        );
        grazer.sense_noise(noise.0, noise.1, 14);
        grazer.tick(|_, _| CosmoMatter::Air, &[]);
        if grazer.goal != AiGoal::FleeToCover {
            return None;
        }
        let dir = grazer.x - x;
        let mut target = x;
        for step in 1..=4 {
            let col = x + dir * step;
            if !self.visitor_cell(kind, col, y) {
                break;
            }
            target = col;
            if step >= 2 && (self.tile(col, y - 2) != 0 || self.sprig_at(col, y + 1).is_some()) {
                break;
            }
        }
        if target == x && kind == BARK_VOLE {
            let mut vole = AiActor::new(
                kind as u64,
                AiSpeciesKind::Burrower,
                LocomotionClass::Burrow,
                x,
                y,
            );
            // Reflect the local x axis for a westward flight. VII's vertical
            // detour is only a proposal. Check both lips and the landing.
            vole.tick(
                |u, v| match self.tile(x + dir * (u - x), v) {
                    3 => CosmoMatter::Stone,
                    1 | 2 => CosmoMatter::Topsoil,
                    _ => CosmoMatter::Air,
                },
                &[],
            );
            let path = Climb {
                lip: (x + dir, y),
                dir,
                leg: 0,
            };
            if vole.goal == AiGoal::RerouteAroundStone && self.clear_lip(path) {
                return Some(((center(x + 2 * dir), center(y)), Some(path)));
            }
        }
        Some(((center(target), center(y)), None))
    }

    fn clear_lip(&self, p: Climb) -> bool {
        let (x, y) = p.lip;
        self.tile(x, y) == 3
            && [-1, 1]
                .into_iter()
                .all(|d| self.visitor_cell(BARK_VOLE, x + d, y))
            && (-1..=1).all(|d| self.tile(x + d, y - 1) == 0 && !self.flowing(x + d, y - 1))
    }
    fn climb_lip(&self, v: &mut Visitor) -> bool {
        let Some(mut path) = v.climb else {
            return false;
        };
        // A newly placed block or water can invalidate an in-flight plan.
        // Give up this transient visitor instead of putting it inside a wall.
        if !self.clear_lip(path) {
            return true;
        }
        let (x, y) = path.lip;
        let (u, w) = match path.leg {
            0 => (x - path.dir, y - 1),
            1 => (x, y - 1),
            2 => (x + path.dir, y - 1),
            _ => (x + path.dir, y),
        };
        let a = &mut v.actor;
        a.facing = path.dir;
        a.intent = 3;
        a.x += (center(u) - a.x).clamp(-4, 4);
        // Align to the near lip before leaving the floor.
        if a.x == center(u) {
            a.y += (center(w) - a.y).clamp(-4, 4);
        }
        if (a.x, a.y) == (center(u), center(w)) {
            path.leg += 1;
        }
        v.climb = (path.leg < 4).then_some(path);
        a.next = self.clock_ticks.saturating_add(6);
        false
    }
}
fn center(x: i32) -> i32 {
    x * 16 + 8
}
impl VesperWorld {
    fn site_actor(&self) -> Option<(i32, Animal, i32)> {
        // Compare actual active animal positions, not the entrances above
        // them. A dormant animal must not hide another animal in view.
        let x = (self.x * 16.) as i32;
        let y = (self.y * 16.) as i32;
        self.wild
            .animals
            .iter()
            .copied()
            .enumerate()
            .filter(|(_, a)| a.awake)
            .map(|(i, a)| (i as i32 + 1, a, (a.x - x).abs().max((a.y - y).abs())))
            .min_by_key(|v| v.2)
    }
    pub(crate) fn visitor_cell(&self, kind: i32, x: i32, y: i32) -> bool {
        // Generated matter describes the original lake. Inside a disturbed
        // catchment the live grid supersedes it, even on a fully drained tile.
        if let Some(amount) = self.pool_depth(x, y) {
            if self.tile(x, y) != 0 {
                return false;
            }
            let mode = match kind {
                3 => Travel::Water,
                1 | 2 => Travel::Air,
                _ => travel(kind),
            };
            return match mode {
                Travel::Water => amount >= 250,
                Travel::Air => amount == 0,
                Travel::Foot => amount == 0 && matches!(self.tile(x, y + 1), 1..=3),
            };
        }
        if kind >= RANGE {
            let mode = travel(kind);
            return self.tile(x, y) == 0
                && self.continental_cell(x, y).is_some_and(|c| {
                    if mode == Travel::Water {
                        c.matter == Matter::Water
                    } else {
                        c.matter != Matter::Water
                            && (mode != Travel::Foot || matches!(self.tile(x, y + 1), 1..=3))
                    }
                });
        }
        self.tile(x, y) == 0
            && self.continental_cell(x, y).is_some_and(|c| {
                if kind == 3 {
                    c.matter == Matter::Water
                } else {
                    c.matter == Matter::Air
                }
            })
    }
    fn seek_visitor(&self) -> Option<Visitor> {
        if let Some(((x, y), kind)) = self.wind_perch() {
            return Some(Visitor {
                kind,
                root: (x, y),
                variant: -2,
                climb: None,
                grazing: Default::default(),
                actor: Animal {
                    x: center(x),
                    y: center(y - 4),
                    next: self.clock_ticks.saturating_add(84),
                    facing: 1,
                    awake: true,
                    ..Animal::default()
                },
            });
        }
        // Five local pages at most per half second. An actual mature root,
        // retained by GRV1, determines species and habitat. No generated
        // props or dummy ruin are available as a substitute perch.
        for offset in [-2, 2, -6, 6, -10] {
            for t in self.trees_frame(offset).chunks_exact(7) {
                if !matches!(t[2], 2 | 3) {
                    continue;
                }
                let (x, y) = (t[0], t[1]);
                if self.world_plan().is_some() {
                    if let Some(v) = self.local_fauna(x, y, t[6], t[5]) {
                        return Some(v);
                    }
                    continue;
                }
                let kind = match t[3] {
                    6 | 7 => 3,
                    3..=5 | 9..=13 => 1,
                    _ => 2,
                };
                let row = y - if kind == 3 { 1 } else { 3 };
                if !self.visitor_cell(kind, x, row) {
                    continue;
                }
                let side = t[5];
                let col = if self.visitor_cell(kind, x + side, row) {
                    x + side
                } else {
                    x
                };
                return Some(Visitor {
                    kind,
                    root: (x, y),
                    variant: t[6],
                    climb: None,
                    grazing: Default::default(),
                    actor: Animal {
                        x: center(col),
                        y: center(row),
                        facing: side,
                        awake: true,
                        ..Animal::default()
                    },
                });
            }
        }
        // Exposed cave shelves, water and unwooded slopes can host
        // wildlife too. Probe two narrow bands, never scan a column.
        if self.world_plan().is_some() {
            let foot = (self.y + 0.72).round() as i32;
            for dx in [4, -4, 7, -7] {
                let x = self.x.floor() as i32 + dx;
                for dy in [0, -1, 1, -2, 2] {
                    if let Some(v) = self.local_fauna(x, foot + dy, -1, -dx.signum()) {
                        return Some(v);
                    }
                }
            }
        }
        None
    }
    fn local_kind(&self, x: i32, y: i32) -> Option<i32> {
        let habitat = self.height_climate(x, y - 1)?;
        let row = COMMUNITIES.iter().position(|c| c.habitat == habitat)?;
        // Living neighbourhood, not a per-frame reroll. Nearby openings
        // in a wide region can lead to different families.
        let roll = (i64::from(x.div_euclid(5)) * 137
            + i64::from(y.div_euclid(4)) * 61
            + self.seed.rem_euclid(1009) * 17)
            .rem_euclid(11);
        Some(RANGE + 2 * row as i32 + i32::from(roll < 4))
    }
    fn local_fauna(&self, x: i32, y: i32, variant: i32, side: i32) -> Option<Visitor> {
        let kind = self.local_kind(x, y)?;
        if self.nursery_at((x,y)) {
            return None;
        }
        if self.watershed_rules()
            && matches!(kind, 18 | 19)
            && (!self.wick_site(x, y)
                || (self.terrain_version() >= COSMO_RIVER && self.roost_at(x, y)))
        {
            return None;
        }
        let row = if travel(kind) == Travel::Air
            && self.visitor_cell(kind, x, y - 3)
            && self.visitor_cell(kind, x, y - 2)
        {
            y - 3
        } else {
            y - 1
        };
        if !self.visitor_cell(kind, x, row) {
            return None;
        }
        let col = if self.visitor_cell(kind, x + side, row) {
            x + side
        } else {
            x
        };
        Some(Visitor {
            kind,
            root: (x, y),
            variant,
            climb: None,
            grazing: Default::default(),
            actor: Animal {
                x: center(col),
                y: center(row),
                facing: side,
                awake: true,
                ..Animal::default()
            },
        })
    }
    fn visitor_tick(&mut self) {
        let river = self.terrain_version() >= COSMO_RIVER;
        let hidden = self.wild.hunt.is_some() || self.site_actor().is_some_and(|v| v.2 <= 14 * 16);
        if hidden && !river {
            self.wild.visitor = None;
            return;
        }
        let mut v = match self.wild.visitor.take() {
            Some(v) => v,
            None if self.clock_ticks % 30 == 0 => {
                let Some(v) = self.seek_visitor() else {
                    return;
                };
                v
            }
            None => return,
        };
        let (x, y) = v.root;
        let dx = x - self.x.floor() as i32;
        let out_of_range = if river {
            !v.resident(self.x.floor() as i32, self.y.floor() as i32)
        } else {
            dx.abs() > 12 || (y - self.y.floor() as i32).abs() > 9
        };
        if out_of_range {
            return;
        }
        if v.variant == -2 {
            if self.wind_perch() != Some((v.root, v.kind)) {
                return;
            }
            let a = &mut v.actor;
            let landing = center(y - 1);
            if a.y < landing {
                a.y = (a.y + 2).min(landing);
                a.goal = (center(x), landing);
                a.intent = 1;
            } else if self.clock_ticks >= a.next {
                if self.wind_sow(v.root, v.kind) {
                    return;
                }
                a.next = self.clock_ticks.saturating_add(90);
            } else {
                a.intent = FEED
            }
            self.wild.visitor = Some(v);
            return;
        }
        if v.kind >= RANGE {
            if v.variant >= 0 && self.clock_ticks % 15 == 0 {
                // Use the same surface fallback as the grove viewport. A
                // downhill step can put a still visible tree outside the
                // narrow interaction band even with its trunk fully intact.
                let tree = if river {
                    let first = (self.x.floor() as i32).div_euclid(4) * 4;
                    self.grove_view_page(x - first)
                } else {
                    self.trees_frame(dx)
                };
                // Resident grove strips also carry the live state of cave
                // brackets. Lighting one never changes a perch's identity.
                if !matches!(tree[2], 2 | 3)
                    || (tree[0], tree[1]) != v.root
                    || (tree[6] & 0xffff) != v.variant
                {
                    return;
                }
            }
            self.wild.visitor = self.advance_range(v, !hidden);
            return;
        }
        let a = &mut v.actor;
        let legal =
            |xx: i32, yy: i32| self.visitor_cell(v.kind, xx.div_euclid(16), yy.div_euclid(16));
        if !legal(a.x, a.y) {
            return;
        }
        if self.clock_ticks >= a.next {
            let tree = self.trees_frame(dx);
            if !matches!(tree[2], 2 | 3) || (tree[0], tree[1]) != v.root || tree[6] != v.variant {
                return;
            }
            let alert = self.clock_ticks < a.alarm;
            let cycle = (self.clock_ticks / 90 + v.variant as i64).rem_euclid(4);
            let sign = if alert {
                if dx >= 0 {
                    1
                } else {
                    -1
                }
            } else if cycle < 2 {
                1
            } else {
                -1
            };
            let reach = if alert { 4 } else { 1 + cycle as i32 % 2 };
            let height = match v.kind {
                3 => 1 + cycle as i32 % 2,
                1 if alert => 6,
                1 => 3 + cycle as i32 % 3,
                _ => 2 + cycle as i32 % 3,
            };
            a.intent = if alert {
                3
            } else if v.kind == 3 {
                6
            } else if cycle == 0 {
                2
            } else {
                1
            };
            a.goal = (center(x + sign * reach), center(y - height));
            a.next = self.clock_ticks.saturating_add(15);
        }
        let speed = if a.intent == 3 {
            5
        } else if v.kind == 1 {
            3
        } else {
            2
        };
        let sx = (a.goal.0 - a.x).clamp(-speed, speed);
        let sy = (a.goal.1 - a.y).clamp(-speed, speed);
        // Advance one axis at a time, always less than one tile. Neither
        // narrow rock corners nor a drained shelf can be crossed.
        if sx != 0 && legal(a.x + sx, a.y) {
            a.x += sx;
            a.facing = sx.signum();
        }
        if sy != 0 && legal(a.x, a.y + sy) {
            a.y += sy;
        }
        self.wild.visitor = Some(v);
    }
    // A placed lamp or a fresh cutting protects the approach from every
    // predator. A hedgerow only shelters grounded travellers from land
    // hunters. Rusk turns flyers over a clear roof. Keep the starting
    // reserve and first-tool grace intact.
    fn range_ward(&self, px: i32, py: i32) -> bool {
        self.wild
            .remedy
            .is_some_and(|(_, end)| end > self.clock_ticks)
            || self.lamp_count > 0
                && (-2i32..=2).any(|dx| {
                    (-2i32..=2).any(|dy| {
                        dx.abs() + dy.abs() <= 2 && self.is_placed_lumen(px + dx, py + dy)
                    })
                })
    }
    #[cfg(test)]
    fn range_tick(&mut self, v: Visitor) {
        self.wild.visitor = self.advance_range(v, true);
    }
    fn advance_range(&mut self, mut v: Visitor, focused: bool) -> Option<Visitor> {
        if v.climb.is_some() {
            return (!self.climb_lip(&mut v)).then_some(v);
        }
        let previous = v;
        let a = &mut v.actor;
        let (x, y) = (a.x.div_euclid(16), a.y.div_euclid(16));
        let mode = travel(v.kind);
        // A grounded body normally sits at the row centre. Finish the last
        // fraction of a fall even after its feet first enter a valid cell.
        if !self.visitor_cell(v.kind, x, y) || (mode == Travel::Foot && a.y.rem_euclid(16) != 8) {
            return self.settle_on_shelf(v);
        }
        let (px, py) = (self.x.floor() as i32, self.y.floor() as i32);
        let (rx, ry) = v.root;
        let now = self.clock_ticks;
        let creature = species(v.kind);
        let d = x.abs_diff(px).max(y.abs_diff(py));
        let predator = v.kind % 2 != 0;
        let ward = predator
            && d <= 6
            && (self.range_ward(px, py)
                || (focused && mode == Travel::Air && self.rusk_guard((px, py)))
                || (focused
                    && mode == Travel::Foot
                    && self.hedgerow((px, py + 1))
                    && self.is_grounded()));
        let engage = focused
            && predator
            && !ward
            && self.roots.active
            && self.roots.hearth.hp > 1
            && self.wild.tools != 0
            && self
                .world_plan()
                .is_some_and(|p| px.abs_diff(p.spawn_x) > 24);
        let away = if x >= px { 1 } else { -1 };
        if (a.intent == WATCH || a.intent == LUNGE) && !engage {
            a.intent = 0;
            a.next = now;
        }
        if now >= a.next {
            v.grazing.approaching = false;
            let weather = if self.weather_is_rain(x) {
                Weather::Rain
            } else {
                Weather::Clear
            };
            let mut intent = creature.intent(d, rx.abs_diff(x).max(ry.abs_diff(y)), weather, 0);
            // Only a calm caretaker can replace the juvenile's default
            // proximity response. Alarm and social threats still run first.
            let companion = self.companion_goal(previous);
            if companion.is_some() && intent == Intent::Flee {
                intent = Intent::Follow;
            }
            let cycle = (now / 72 + rx as i64).rem_euclid(4) as i32;
            let side = if cycle < 2 { 1 } else { -1 };
            a.next = now.saturating_add(18);
            let noise = if now < a.alarm {
                self.wild.last_cut
            } else if intent == Intent::Flee && x.abs_diff(rx) < 4 {
                Some((px, py))
            } else {
                None
            };
            let escape = if self.terrain_version() >= COSMO_RIVER
                && creature.behavior == Behavior::Graze
                && !predator
            {
                noise.and_then(|cue| self.ground_escape(v.kind, (x, y), cue))
            } else {
                None
            };
            // A shoal flees the disturbance itself. Route around a blocked
            // bank through live water instead of pressing into a shore tile.
            let scatter = if self.terrain_version() >= COSMO_RIVER
                && mode == Travel::Water
                && !predator
            {
                noise.map(|cue| self.break_away(previous, cue, a.facing < 0))
            } else {
                None
            };
            if let Some(goal) = scatter {
                a.intent = 3;
                a.goal = goal;
            } else if let Some((goal, climb)) = escape {
                a.intent = 3;
                a.goal = goal;
                v.climb = climb;
                if climb.is_some() {
                    return Some(v);
                }
            } else if a.intent == LUNGE {
                a.intent = RETREAT;
                a.next = now.saturating_add(270);
                a.goal = (center(rx), center(ry - 1));
            } else if ward || now < a.alarm {
                a.intent = if ward { WARD } else { 3 };
                a.goal = (center(x + away * 2), a.y);
            } else if a.intent == WATCH {
                // Keep the exact committed endpoint. Sidestepping or
                // putting a wall between the two actors remains viable.
                a.intent = LUNGE;
                a.next = now.saturating_add(30);
            } else if engage
                && d <= 4
                && intent == Intent::Telegraph
                && (mode != Travel::Foot || py == y)
                && self.visitor_cell(v.kind, px, py)
                && (1..d as i32).all(|i| {
                    self.visitor_cell(
                        v.kind,
                        x + (px - x) * i / d as i32,
                        y + (py - y) * i / d as i32,
                    )
                })
            {
                a.intent = WATCH;
                a.facing = -away;
                a.goal = (center(px), center(py));
                a.next = now.saturating_add(66);
            } else {
                let flee = intent == Intent::Flee && x.abs_diff(rx) < 4;
                let reach = match creature.behavior {
                    Behavior::Guard | Behavior::Ambush => 0,
                    Behavior::Flock | Behavior::School => 4,
                    Behavior::Graze => 1 + cycle % 2,
                    _ => 3,
                };
                let height = match mode {
                    Travel::Foot => 1,
                    Travel::Water => 1 + cycle % 2,
                    Travel::Air => 2 + cycle % 3,
                };
                a.intent = if flee {
                    3
                } else if reach == 0 {
                    2
                } else {
                    1
                };
                a.goal = (
                    center(if flee {
                        x + away * 2
                    } else {
                        rx + reach * side
                    }),
                    center(ry - height),
                );
                // Graze at the real treatment. Walk the whole ledge to
                // validate support: no "follow me" trail through a wall.
                let social = if self.terrain_version() >= COSMO_RIVER && !flee {
                    self.social_goal(previous, matches!(weather, Weather::Rain))
                } else {
                    None
                };
                if let Some((pose, goal)) = social {
                    a.intent = pose;
                    a.goal = goal;
                } else if let Some((pose, goal)) = companion {
                    a.intent = pose;
                    a.goal = goal;
                    a.next = now.saturating_add(12);
                } else if !flee && matches!(v.kind, 20 | 28)
                    && mode == Travel::Air && matches!(weather, Weather::Clear)
                {
                    if let Some((pose, goal)) = self.flight_goal(previous) {
                        a.intent = pose;
                        a.goal = goal;
                        a.next = now.saturating_add(12);
                    }
                } else if !predator
                    && mode == Travel::Foot
                    && !(flee && self.terrain_version() >= COSMO_RIVER)
                {
                    let rain = matches!(weather, Weather::Rain);
                    if !self.follow_sprig(previous, a, &mut v.grazing, side, rain)
                        && creature.behavior == Behavior::Graze
                        && !(8700..=13200).contains(&now.rem_euclid(14400))
                        && !rain
                    {
                        if let Some((pose, goal)) = self.meadow_goal(previous) {
                            a.intent = pose;
                            a.goal = goal;
                            a.next = now.saturating_add(30);
                        }
                    }
                }
            }
        }
        let migrating = matches!(v.kind, 20 | 28) && self.wild.migration.flying(previous, now);
        if a.intent == FEED && self.sprig_at(x, y + 1).is_none() {
            a.intent = 1;
        }
        let speed = match a.intent {
            WATCH | neighbours::REST => 0,
            neighbours::STALK => 3,
            LUNGE => 8,
            3 | WARD => 4,
            neighbours::FOLLOW if migrating => 3,
            1 if v.grazing.approaching => v.grazing.pace(now),
            _ => match creature.behavior {
                Behavior::Graze => {
                    if now % 24 < 9 {
                        3
                    } else {
                        0
                    }
                }
                Behavior::Flock => 4,
                Behavior::Drift => 1,
                Behavior::Dive | Behavior::Pursue => 3,
                _ => 2,
            },
        };
        let sx = (a.goal.0 - a.x).clamp(-speed, speed);
        let sy = (a.goal.1 - a.y).clamp(-speed, speed);
        if sx != 0 && self.visitor_cell(v.kind, (a.x + sx).div_euclid(16), y) {
            a.x += sx;
            a.facing = sx.signum();
        }
        if mode != Travel::Foot
            && sy != 0
            && self.visitor_cell(v.kind, a.x.div_euclid(16), (a.y + sy).div_euclid(16))
        {
            a.y += sy;
        }
        // WLD1 and WLF1 identify the focus by species and body position.
        // Leave space for flockmates instead of merging into the same pose.
        if !predator
            && (a.x, a.y) != (previous.actor.x, previous.actor.y)
            && self.terrain_version() >= COSMO_RIVER
            && self.crowds_neighbour(v.kind, (a.x, a.y), (previous.actor.x, previous.actor.y))
        {
            a.x = previous.actor.x;
            a.y = previous.actor.y;
        }
        // Contact in the same legal cell, once per warning. Wildlife
        // cannot kill, spill a pack, or consume a boss treatment.
        if a.intent == LUNGE && engage && a.x.div_euclid(16) == px && a.y.div_euclid(16) == py {
            let loss = match self.wild.history.as_ref().map(History::difficulty) {
                Some(crate::cataclysm::Difficulty::Easy) => 2,
                Some(crate::cataclysm::Difficulty::Hard) => 8,
                _ => 5,
            };
            let loss = if self.prismway_guard() { (loss + 1) / 2 } else { loss };
            self.hearth_damage(loss.min(self.roots.hearth.hp - 1));
            a.intent = RETREAT;
            a.goal = (center(rx), center(ry - 1));
            a.next = now.saturating_add(270);
        }
        Some(v)
    }
    fn habitat_ok(&self, s: Ruin, x: i32, y: i32) -> bool {
        if self.tile(x, y) != 0 {
            return false;
        }
        if let Some(amount) = self.pool_depth(x, y) {
            return if s.kind == 3 {
                amount >= 250
            } else {
                amount == 0
            };
        }
        let water = self
            .continental_cell(x, y)
            .is_some_and(|c| c.matter == Matter::Water);
        if s.kind == 3 {
            water
        } else {
            !water
        }
    }
    fn clear_ray(&self, s: Ruin, from: (i32, i32), to: (i32, i32)) -> bool {
        let (dx, dy) = (to.0 - from.0, to.1 - from.1);
        let n = dx.abs().max(dy.abs()) * 2;
        (1..n).all(|i| {
            let cell = (
                (center(from.0) + 16 * dx * i / n).div_euclid(16),
                (center(from.1) + 16 * dy * i / n).div_euclid(16),
            );
            cell == to || self.habitat_ok(s, cell.0, cell.1)
        })
    }
    fn select_goal(&self, s: Ruin, a: &Animal) -> (i32, i32, i32) {
        let t = self.clock_ticks;
        let from = (a.x.div_euclid(16), a.y.div_euclid(16));
        let (x, y) = (s.x, s.y);
        let side = if self.x < x as f64 + 0.5 { 1 } else { -1 };
        let close =
            (self.x - a.x as f64 / 16.).abs() < 1.6 && (self.y - a.y as f64 / 16.).abs() < 1.7;
        let phase = ((t / 120) + (self.seed.rem_euclid(2))) % 2;
        let dir = if phase == 0 { -1 } else { 1 };
        let scared = t < a.alarm;
        if s.kind == 2 && self.lamp_count > 0 && !scared {
            let mut best = 200;
            let mut target = None;
            for i in from.0 - 6..=from.0 + 6 {
                for j in from.1 - 6..=from.1 + 6 {
                    let d = (i - from.0).pow(2) + (j - from.1).pow(2);
                    if d < best && self.is_placed_lumen(i, j) && self.clear_ray(s, from, (i, j)) {
                        for (dx, dy) in [(dir, 0), (0, -1), (-dir, 0), (0, 1)] {
                            if self.habitat_ok(s, i + dx, j + dy)
                                && self.clear_ray(s, from, (i + dx, j + dy))
                            {
                                best = d;
                                target = Some((i + dx, j + dy, 4));
                                break;
                            }
                        }
                    }
                }
            }
            if let Some(goal) = target {
                return goal;
            }
        }
        match s.kind {
            1 => {
                if scared || close {
                    return (x + side * 4, y - 8, 3);
                }
                if phase == 0 {
                    // Prefer a windward ledge with a real shoulder. A missing roost is never a perch.
                    for dx in [2, -3, 4, -5] {
                        let i = x + dx;
                        let floor = self.surface(i);
                        if self.tile(i, floor) != 0
                            && self.tile(i, floor - 1) == 0
                            && self.tile(i, floor - 2) == 0
                            && self.clear_ray(s, from, (i, floor - 1))
                        {
                            return (i, floor - 1, 2);
                        }
                    }
                }
                (x + if (t / 60) % 2 == 0 { -4 } else { 3 }, y - 6, 1)
            }
            2 => {
                if scared {
                    return (x + side, s.seat - 1, 3);
                }
                // Leave the rock only through a real opening. Otherwise cling to the vault.
                if from.1 < s.y + s.detail && phase == 0 {
                    return (x, s.seat - 2, 5);
                }
                if phase == 1 && self.habitat_ok(s, x, y - 1) && self.clear_ray(s, from, (x, y - 1))
                {
                    return (x, y - 1, 5);
                }
                (x + dir, s.seat - 2, 2)
            }
            _ => {
                let sign = if scared { side } else { dir };
                for dx in (1..=5).rev() {
                    let i = x + sign * dx;
                    let j = s.detail + if scared { 1 } else { 0 };
                    if self.habitat_ok(s, i, j) && self.clear_ray(s, from, (i, j)) {
                        return (i, j, if scared { 3 } else { 6 });
                    }
                }
                (x, s.detail, 7)
            }
        }
    }
    pub(crate) fn wildlife_tick(&mut self) {
        if self.continental_key().is_none() || self.clock_ticks % 3 != 0 {
            return;
        }
        self.meadow_beat();
        self.advance_seam();
        let sites = self.ruins().unwrap().0;
        for s in sites.into_iter().flatten() {
            let slot = (s.kind - 1) as usize;
            let mut a = self.wild.animals[slot];
            let (radius_x, radius_y) = if self.terrain_version() >= COSMO_RIVER {
                if a.awake {
                    (76., 76.)
                } else {
                    (68., 68.)
                }
            } else {
                (48., 52.)
            };
            if (self.x - s.x as f64).abs() > radius_x || (self.y - s.y as f64).abs() > radius_y {
                self.wild.animals[slot].awake = false;
                continue;
            }
            if a.intent == 0 {
                a.x = center(s.x);
                a.y = center(match s.kind {
                    1 => s.y - 6,
                    2 => s.seat - 2,
                    _ => s.detail,
                });
                a.facing = 1;
            }
            let (x, y) = (a.x.div_euclid(16), a.y.div_euclid(16));
            if !self.habitat_ok(s, x, y) {
                // A new solid can occupy the animal's own cell. Evacuate only
                // to a face-adjacent valid cell, otherwise remain dormant.
                let Some((i, j)) = [(0, -1), (-1, 0), (1, 0), (0, 1)]
                    .into_iter()
                    .find(|&(i, j)| self.habitat_ok(s, x + i, y + j))
                else {
                    a.awake = false;
                    self.wild.animals[slot] = a;
                    continue;
                };
                a.x = center(x + i);
                a.y = center(y + j);
                a.next = 0;
            }
            if !a.awake || self.clock_ticks >= a.next {
                let (i, j, reason) = self.select_goal(s, &a);
                a.goal = (center(i), center(j));
                a.intent = reason;
                a.next = self.clock_ticks.saturating_add(15);
            }
            a.awake = true;
            let step = match a.intent {
                3 => 6,
                5 => 5,
                6 => 2,
                _ => 4,
            };
            let dx = (a.goal.0 - a.x).clamp(-step, step);
            let dy = (a.goal.1 - a.y).clamp(-step, step);
            let ok = |x: i32, y: i32| self.habitat_ok(s, x.div_euclid(16), y.div_euclid(16));
            let mut moved = false;
            if dx != 0 && ok(a.x + dx, a.y) {
                a.x += dx;
                a.facing = dx.signum();
                moved = true
            }
            if dy != 0 && ok(a.x, a.y + dy) {
                a.y += dy;
                moved = true
            }
            if !moved && (dx != 0 || dy != 0) {
                a.intent = 7;
                if s.kind == 1 && ok(a.x, a.y - 4) {
                    a.y -= 4
                }
            }
            self.wild.animals[slot] = a;
        }
        if self.terrain_version() >= COSMO_RIVER {
            self.neighbourhood_tick();
        }
        self.visitor_tick();
        self.marsh_tick();
    }
    pub(crate) fn disturb(&mut self, x: i32, y: i32) {
        let river = self.terrain_version() >= COSMO_RIVER;
        // A mined root releases the resident onto the terrain. An axe
        // felling a standing tree still uses the original departure rule.
        let excavated = river && self.edits.get(&(x, y)) == Some(&0);
        if let Some(v) = self.wild.visitor.as_mut() {
            if excavated && v.root == (x, y) && v.variant >= 0 {
                v.variant = -1;
            }
            if v.variant >= 0 && v.root == (x, y) {
                self.wild.visitor = None;
            } else if v.root.0.abs_diff(x) <= 6 && v.root.1.abs_diff(y) <= 8 {
                v.heard_cut(self.clock_ticks, river);
                self.wild.last_cut = Some((x, y));
            }
        }
        for slot in &mut self.wild.neighbours.slots {
            if let Some(v) = slot {
                if excavated && v.root == (x, y) && v.variant >= 0 {
                    v.variant = -1;
                }
                if v.variant >= 0 && v.root == (x, y) {
                    *slot = None;
                } else if v.actor.x.div_euclid(16).abs_diff(x) <= 6
                    && v.actor.y.div_euclid(16).abs_diff(y) <= 8
                {
                    v.heard_cut(self.clock_ticks, river);
                    self.wild.last_cut = Some((x, y));
                }
            }
        }
        for a in &mut self.wild.animals {
            if a.awake && (a.x.div_euclid(16) - x).abs() <= 6 && (a.y.div_euclid(16) - y).abs() <= 8
            {
                a.next = 0;
                a.alarm = self.clock_ticks.saturating_add(72);
            }
        }
    }
}

#[cfg(test)]
#[test]
fn an_edited_wall_breaks_the_sight_line() {
    let key = WorldKey {
        seed: 8,
        size: crate::genesis::Size::Tiny,
        id: [6; 16],
    };
    let mut w = VesperWorld::begin_continental(key, 91).unwrap();
    let site = w.ruins().unwrap().0[0].unwrap();
    let x = site.x;
    let y = site.y - 5;
    let ray = |w: &VesperWorld| w.clear_ray(site, (x - 2, y), (x + 2, y));
    assert!(ray(&w));
    assert!(w.change_tile(x, y, 3));
    assert!(!ray(&w));
    assert!(w.change_tile(x, y, 0));
    assert!(ray(&w));
}

#[cfg(test)]
mod grove_visitors {
    use super::*;
    use crate::genesis::Size;
    fn start(seed: i64, size: Size, profile: u16) -> VesperWorld {
        VesperWorld::begin_continental_versioned(
            WorldKey {
                id: [71; 16],
                seed,
                size,
            },
            profile,
            42,
        )
        .unwrap()
    }
    #[test]
    fn ward_is_paid_once_and_expires_even_when_still() {
        let mut w = start(142, Size::Tiny, 2);
        w.inventory[4] = 2;
        assert!(w.action_use(261, 0, 0));
        assert!(!w.action_use(261, 0, 0));
        assert_eq!(w.inventory[4], 1);
        for _ in 0..600 {
            w.action_step(0.);
        }
        assert!(w.action_use(261, 0, 0));
        assert_eq!(w.inventory[4], 0);
        assert!(!w.action_use(262, 0, 0));
    }
    #[test]
    fn audit_starts_and_air_water_constraints() {
        for profile in [1, 2] {
            let mut starts = [0; 44];
            for size in Size::ALL {
                for seed in -32..32 {
                    let mut w = start(seed, size, profile);
                    for _ in 0..33 {
                        w.step_tick(0., false);
                    }
                    let before = w.encode_save();
                    let p = w.wild_frame();
                    assert_eq!(p, w.wild_frame());
                    assert_eq!(before, w.encode_save());
                    if let Some(v) = w.wild.visitor {
                        assert_eq!(p[1], v.kind);
                        assert!(w.visitor_cell(v.kind, p[2].div_euclid(16), p[3].div_euclid(16)));
                        starts[v.kind as usize] += 1;
                    } else {
                        starts[0] += 1;
                    }
                }
            }
            println!("V{profile} 448 starts, absent / three rigs / community pairs {starts:?}");
            if profile == 1 {
                assert!(starts[2] > 0 && starts[4..].iter().all(|n| *n == 0));
            } else {
                assert!(starts[18] > 0 && starts[19] > 0 && starts[2] == 0);
            }
        }
        let mut w = start(1, Size::Tiny, 1);
        let mut observed = 0;
        for x in (410..480).step_by(5) {
            w.x = x as f64 + 0.5;
            w.y = w.surface(x) as f64 - 0.72;
            w.wild.visitor = None;
            for _ in 0..45 {
                w.step_tick(0., false);
                if let Some(v) = w.wild.visitor {
                    if v.kind != 3 {
                        continue;
                    }
                    let a = v.actor;
                    assert_eq!(
                        w.continental_cell(a.x.div_euclid(16), a.y.div_euclid(16))
                            .unwrap()
                            .matter,
                        Matter::Water
                    );
                    observed += 1;
                }
            }
        }
        assert!(observed > 0);
    }
    #[test]
    fn v2_regional_openings_and_media() {
        let mut counts = [0u32; 40];
        for seed in [-65, 17, 902, 40101] {
            let w = start(seed, Size::Medium, 2);
            let (width, height) = Size::Medium.dimensions();
            for x in (-width / 2 + 8..width / 2 - 8).step_by(19) {
                let surface = w.surface(x);
                for y in (0..height)
                    .step_by(9)
                    .map(|y| y - w.absolute(0))
                    .chain([surface])
                {
                    if w.tile(x, y - 1) != 0 {
                        continue;
                    }
                    if let Some(v) = w.local_fauna(x, y, -1, 1) {
                        assert!(w.visitor_cell(
                            v.kind,
                            v.actor.x.div_euclid(16),
                            v.actor.y.div_euclid(16)
                        ));
                        counts[(v.kind - RANGE) as usize] += 1;
                    }
                }
            }
        }
        println!("V2 accepted habitat probes in community order {counts:?}");
        assert!(counts.iter().all(|n| *n > 0));
    }
    #[test]
    fn grazer_uses_the_cut_and_vole_scrambles_over_one_safe_stone() {
        let mut w = start(22001, Size::Tiny, COSMO_RIVER);
        let x = -103;
        let y = w.surface(x) - 10;
        for dx in -4..=4 {
            assert!(w.change_tile(x + dx, y + 1, 3));
        }
        assert!(w.change_tile(x - 2, y - 2, 3));
        assert_eq!(
            w.ground_escape(24, (x, y), (x + 1, y)).unwrap().0,
            (center(x - 2), center(y))
        );
        for dir in [-1, 1] {
            let lip = x + dir;
            assert!(w.change_tile(lip, y, 3));
            let mut v = Visitor {
                kind: BARK_VOLE,
                root: (x, y + 1),
                variant: -1,
                climb: None,
                grazing: Default::default(),
                actor: Animal {
                    x: center(x),
                    y: center(y),
                    awake: true,
                    ..Animal::default()
                },
            };
            w.wild.visitor = Some(v);
            w.disturb(x - dir, y);
            // Move the Surveyor to the other side. The cut, not the
            // current position, determines the remembered flight direction.
            w.x = f64::from(x + dir * 2);
            w.y = f64::from(y);
            v = w.wild.visitor.take().unwrap();
            w.range_tick(v);
            v = w.wild.visitor.take().unwrap();
            let mut blocked = w.clone();
            assert!(blocked.change_tile(lip, y - 1, 3));
            blocked.range_tick(v);
            assert!(blocked.wild.visitor.is_none());
            assert_eq!(v.climb.unwrap().dir, dir);
            let mut over = false;
            for _ in 0..20 {
                w.clock_ticks += 3;
                let last = v.actor;
                w.range_tick(v);
                v = w.wild.visitor.take().unwrap();
                let (a, b) = (v.actor.x.div_euclid(16), v.actor.y.div_euclid(16));
                assert!(v.actor.x.abs_diff(last.x) + v.actor.y.abs_diff(last.y) <= 4);
                assert_eq!(w.tile(a, b), 0);
                over |= a == lip && b == y - 1;
                if v.climb.is_none() {
                    break;
                }
            }
            assert!(over);
            assert_eq!((v.actor.x, v.actor.y), (center(x + dir * 2), center(y)));
            assert!(w.change_tile(lip, y, 0));
        }
    }
    #[test]
    fn a_clear_prismway_softens_a_real_lunge_without_frightening_the_predator() {
        let mut w = VesperWorld::begin_forged(
            WorldKey { seed: -55, size: Size::Tiny, id: [35; 16] },
            1, Default::default(),
        ).unwrap();
        // Combat fixture on the dry approach to the gate. Both overhead
        // lamps are outside the ordinary two-tile predator deterrent.
        w.x = 23.5;
        w.y = 5.28;
        w.roots.active = true;
        w.wild.tools = 1;
        w.roots.discoveries |= 264;
        assert!(w.change_tile(13, 2, 4));
        assert!(w.change_tile(27, 2, 4));
        assert!(w.prismway_guard());
        assert!(!w.range_ward(23, 5));

        let charge = |mut world: VesperWorld, hp| {
            world.roots.hearth.hp = hp;
            let mut v = Visitor {
                kind: 19,
                root: (25, 6),
                variant: -1,
                climb: None,
                grazing: Default::default(),
                actor: Animal {
                    x: center(25),
                    y: center(5),
                    awake: true,
                    facing: -1,
                    ..Animal::default()
                },
            };
            for _ in 0..58 {
                world.range_tick(v);
                v = world.wild.visitor.take().unwrap();
                world.clock_ticks += 3;
                if world.roots.hearth.hp != hp {
                    assert_eq!(v.actor.intent, RETREAT);
                    return world.roots.hearth.hp;
                }
            }
            panic!("missing contact");
        };
        let mut blocked = w.clone();
        assert!(blocked.change_tile(24, 2, 2));
        assert!(!blocked.prismway_guard());
        assert_eq!(charge(blocked, 100), 95);
        assert_eq!(charge(w.clone(), 100), 97);
        assert_eq!(charge(w, 2), 1);
    }

    #[test]
    fn hedgerow_turns_a_watching_predator_but_a_damaged_trunk_reopens_the_lane() {
        let mut w = start(40101, Size::Tiny, 2);
        let kind = 19;
        assert!(travel(kind) == Travel::Foot);
        let x = (65..320)
            .find(|&x| {
                let y = w.surface(x);
                (-3..=3).all(|d| {
                    w.visitor_cell(kind, x + d, y - 1)
                        && (1..=4).all(|i| w.tile(x + d, y - i) == 0)
                })
            })
            .unwrap();
        let y = w.surface(x);
        w.x = x as f64 + 0.5;
        w.y = y as f64 - 0.721;
        w.roots.active = true;
        w.wild.tools = 1;
        let v = Visitor {
            kind,
            root: (x + 2, y),
            variant: -1,
            climb: None,
            grazing: Default::default(),
            actor: Animal {
                x: center(x + 2),
                y: center(y - 1),
                awake: true,
                facing: -1,
                ..Animal::default()
            },
        };
        w.range_tick(v);
        let aimed = w.wild.visitor.unwrap();
        assert_eq!(aimed.actor.intent, WATCH);
        w.hedge_test_pair((x, y));
        assert!(!w.range_ward(x, y - 1));
        w.range_tick(aimed);
        assert_eq!(w.wild.visitor.unwrap().actor.intent, WARD);
        assert_eq!(w.roots.hearth.hp, 100);
        let mut damaged = w.clone();
        damaged.nick_test_tree((x - 3, y));
        damaged.range_tick(aimed);
        assert_eq!(damaged.wild.visitor.unwrap().actor.intent, WATCH);
        // The same night lunge will cross into the player's cell this tick.
        // Walking into shelter should stop even a committed attack.
        w.clock_ticks = 10_800;
        let mut strike = aimed;
        strike.actor.intent = LUNGE;
        strike.actor.x = (x + 1) * 16 + 1;
        strike.actor.next = w.clock_ticks + 4;
        let mut airborne = w.clone();
        airborne.y -= 0.16;
        assert!(!airborne.is_grounded());
        airborne.range_tick(strike);
        assert!(airborne.roots.hearth.hp < 100);
        w.range_tick(strike);
        assert_eq!(w.wild.visitor.unwrap().actor.intent, WARD);
        assert_eq!(w.roots.hearth.hp, 100);
        w.nick_test_tree((x - 3, y));
        w.range_tick(strike);
        assert_eq!(w.wild.visitor.unwrap().actor.intent, RETREAT);
        assert_eq!(w.roots.hearth.hp, airborne.roots.hearth.hp);
    }

    #[test]
    fn warning_locked_target_dodge_lamp_and_nonlethal_recovery() {
        let mut w = start(40101, Size::Tiny, 2);
        let x = (65..320)
            .find(|&x| (-1..=3).all(|d| w.visitor_cell(19, x + d, w.surface(x) - 1)))
            .unwrap();
        let y = w.surface(x) - 1;
        w.x = x as f64 + 0.5;
        w.y = y as f64 + 0.28;
        w.roots.active = true;
        w.wild.tools = 1;
        let mut v = Visitor {
            kind: 19,
            root: (x + 2, y + 1),
            variant: -1,
            climb: None,
            grazing: Default::default(),
            actor: Animal {
                x: center(x + 2),
                y: center(y),
                awake: true,
                facing: -1,
                ..Animal::default()
            },
        };
        let step = |w: &mut VesperWorld, v: &mut Visitor| {
            w.range_tick(*v);
            *v = w.wild.visitor.take().unwrap();
            w.clock_ticks += 3;
        };
        for _ in 0..22 {
            step(&mut w, &mut v);
            assert_eq!(v.actor.intent, WATCH);
            assert_eq!(w.roots.hearth.hp, 100);
        }
        let mut dodge = w.clone();
        let mut avoid = v;
        dodge.x -= 1.;
        for _ in 0..21 {
            step(&mut dodge, &mut avoid);
        }
        assert_eq!(dodge.roots.hearth.hp, 100);
        let mut lamp = w.clone();
        let mut shy = v;
        assert!(lamp.change_tile(x - 1, y, 4));
        step(&mut lamp, &mut shy);
        assert_eq!(shy.actor.intent, WARD);
        let mut blocked = w.clone();
        let mut stuck = v;
        assert!(blocked.change_tile(x + 1, y, 2));
        for _ in 0..18 {
            step(&mut blocked, &mut stuck);
        }
        assert_eq!(blocked.roots.hearth.hp, 100);
        w.roots.hearth.hp = 3;
        for _ in 0..35 {
            step(&mut w, &mut v);
        }
        assert_eq!(w.roots.hearth.hp, 1);
        assert_eq!(v.actor.intent, RETREAT);
    }
    #[test]
    fn a_felled_willow_releases_its_visitor() {
        let mut w = start(40101, Size::Tiny, 2);
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        let original = w.wild.visitor.expect("visitor at first willow");
        assert!(matches!(original.kind, 18 | 19));
        let tap = |w: &mut VesperWorld, v: i32| {
            let p = w.roots_frame(1);
            assert!(w.roots_use(42, p[1] as u32, v));
        };
        for v in 120..=123 {
            tap(&mut w, v);
        }
        for _ in 0..90 {
            if w.roots_frame(1)[3] == 124 {
                break;
            }
            w.step_tick(1., false);
        }
        let p = w.roots_frame(1);
        assert_eq!((p[15], p[16]), original.root);
        for _ in 0..p[19] {
            tap(&mut w, 124);
            assert!(w.wild.visitor.is_none());
            for _ in 0..12 {
                w.step_tick(0., false);
            }
        }
        for _ in 0..90 {
            w.step_tick(0., false);
            assert!(w.wild.visitor.map(|v| v.root) != Some(original.root));
        }
    }
}
