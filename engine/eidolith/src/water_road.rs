//! Water Road interactions for the legacy Sandbox geography. Only VesperWorld writes them.
//! Transient fights reserve the crown until claim. A reload is a retreat.
use crate::cataclysm::{
    encounters::{Arena, Attack, Effect, Fight, Offering, Relic, Step},
    Blight, Boss, Difficulty, History, Identity, Victory,
};
use crate::genesis::{Habitat, Size, World};
use crate::vesper_world::{VesperWorld, HZ, TILE_AIR};

/// Stable journal bits. A unique harvest remains spent after its ingredient is bound.
const EDGE: u32 = 1;
const AMBER: u32 = 2;
const TRACKS: u32 = 4;
const FITTING: u32 = 8;
const LAMP: u32 = 16;
const BENCH: u32 = 32;
const DRIVE: u32 = 64;
const CROWN: u32 = 128;
const SEAL: u32 = 256;
const MILL: u32 = 512;
const LURE: u32 = 1024;
const DOWN: u32 = 2048;
const GRIT: u32 = 4096;
const LINE: u32 = 8192;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(i32)]
pub enum Verb {
    None = 0,
    Cut = 1,
    Pry = 2,
    Extract = 3,
    Track = 4,
    Salvage = 5,
    Bind = 6,
    Build = 7,
    Rune = 8,
    Weave = 9,
    Summon = 10,
    Guard = 11,
    Strike = 12,
    Claim = 13,
    Restore = 14,
    Revive = 15,
    Decoy = 16,
    NeedFiber = 17,
    NeedAmber = 18,
    NeedEdge = 19,
    NeedLamp = 20,
    NeedDrive = 21,
    NeedFitting = 22,
    ClearLane = 23,
    Dig = 24,
    Regrowing = 25,
    NeedBench = 26,
    CrownReady = 27,
    Powered = 28,
    Full = 29,
    MoveCloser = 30,
    Wait = 31,
    Repair = 32,
    Spin = 33,
    LumenFull = 34,
    PackEarth = 35,
    Exit = 36,
    GatherGrit = 37,
    WindLine = 38,
    HookWall = 39,
    SeekTower = 40,
    BringGrit = 41,
    NeedTwine = 42,
    Leap = 43,
    Stagger = 44,
    Trail = 45,
    RepairWorks = 46,
    DryWorks = 47,
    TurnWheel = 48,
    CollectBrace = 49,
}

#[derive(Clone, Debug)]
struct Regent {
    history: History,
    fight: Fight,
    root: i32,
    mark: Option<Attack>,
    left: u16,
    guarded: bool,
    struck: bool,
    recover: bool,
    staggered: bool,
    swing: u8,
    impact: u8,
}
impl Regent {
    fn summon(seed: i64, session: u64, root: i32) -> Option<Self> {
        // Sandbox has no selected CATACLYSM world. Scope the temporary history
        // to this session. The one supported victory is stored as SEAL in VSPR.
        let id = Identity {
            world: World {
                seed,
                size: Size::Tiny,
            },
            slot_id: session.into(),
        };
        let history = History::new(id, Difficulty::Medium, Blight::Nullbloom);
        let fight = Fight::summon(
            &history,
            Boss::FenCrown,
            Arena::Region(Habitat::Lanternfen),
            Offering::WickCrown,
        )?;
        Some(Self {
            history,
            fight,
            root,
            mark: None,
            left: 0,
            guarded: false,
            struck: false,
            recover: false,
            staggered: false,
            swing: 0,
            impact: 0,
        })
    }
}

#[derive(Clone, Debug)]
pub(crate) struct Road {
    flags: u32,
    fiber: u32,
    cut: i64,
    revision: u32,
    rune: usize,
    vigor: u32,
    regent: Option<Regent>,
    heron_guard: bool,
}
impl Default for Road {
    fn default() -> Self {
        Self {
            flags: 0,
            fiber: 0,
            cut: -1,
            revision: 0,
            rune: 0,
            vigor: 36,
            regent: None,
            heron_guard: false,
        }
    }
}
impl Road {
    pub(crate) fn down(&self) -> bool {
        self.has(DOWN)
    }
    pub(crate) fn started(&self) -> bool {
        self.flags != 0 || self.fiber != 0 || self.cut >= 0
    }
    pub(crate) fn regent_claimed(&self) -> bool {
        self.has(SEAL)
    }
    pub(crate) fn aqueduct_restored(&self) -> bool {
        self.has(MILL)
    }
    pub(crate) fn write(&self, out: &mut Vec<u8>) {
        out.extend(self.flags.to_be_bytes());
        out.extend(self.fiber.to_be_bytes());
        out.extend(self.cut.to_be_bytes());
    }
    pub(crate) fn read(flags: u32, fiber: u32, cut: i64, clock: i64) -> Result<Self, &'static str> {
        let requires = |bit, items| flags & bit == 0 || flags & items == items;
        if flags >= 16384
            || fiber > 99
            || !(-1..=clock).contains(&cut)
            || !requires(LAMP, AMBER)
            || !requires(BENCH, EDGE | LAMP)
            || !requires(DRIVE, LAMP)
            || !requires(CROWN | SEAL, DRIVE | FITTING | BENCH)
            || !requires(MILL, SEAL)
            || !requires(LINE, MILL | GRIT)
            || !requires(LURE, TRACKS | BENCH)
            || flags & (CROWN | SEAL) == CROWN | SEAL
        {
            return Err("invalid Water Road journal");
        }
        Ok(Self {
            flags,
            fiber,
            cut,
            vigor: if flags & DOWN != 0 { 0 } else { 36 },
            ..Self::default()
        })
    }
    fn has(&self, b: u32) -> bool {
        self.flags & b != 0
    }
    fn hurt(&mut self, dmg: u32) {
        self.vigor = self.vigor.saturating_sub(dmg);
        if self.vigor == 0 {
            self.flags |= DOWN;
            self.regent = None;
            self.revision = self.revision.wrapping_add(1);
        }
    }
}

impl VesperWorld {
    // Recover a shaft mined before lighting the lock. The player steps up on a
    // tamped earth block only with free headroom and solid ground underneath.
    fn earth_step(&self) -> Option<(i32, i32)> {
        let x = self.spill();
        let y = (self.y + 0.72).round() as i32 - 1;
        if self.x.floor() as i32 != x
            || y < self.surface(x) + 2
            || !self.at_floor(y + 1)
            || !self.footing(x, y + 1)
            || self.blocked(self.x, self.y - 1.)
            || self.inventory[crate::vesper_world::TILE_EARTH as usize] == 0
            || !self.reachable(x, y)
        {
            return None;
        }
        Some((x, y))
    }
    /// The eastern STRATA band starts at 96 in this generator. Select a
    /// watchtower once from the seed. The foundation never follows terrain edits.
    fn chime_spire(&self) -> i32 {
        101 + self.seed.rotate_left(17).rem_euclid(21) as i32
    }
    fn hook_side(&self) -> i32 {
        if !self.road.has(LINE) || self.vy < 0. || self.blocked(self.x, self.y - 0.08) {
            return 0;
        }
        let x = self.x.floor() as i32;
        let y = self.y.floor() as i32;
        if y < self.surface(x) {
            return 0;
        }
        for dir in [-1, 1] {
            if self.tile(x + dir, y - 1) != TILE_AIR && self.tile(x, y - 1) == TILE_AIR {
                return dir;
            }
        }
        0
    }
    fn spill(&self) -> i32 {
        4 + self.seed.rem_euclid(4) as i32
    }
    fn footing(&self, x: i32, y: i32) -> bool {
        self.tile(x, y) != TILE_AIR
            && self.tile(x, y - 1) == TILE_AIR
            && self.tile(x, y - 2) == TILE_AIR
    }
    // Stay on the generated contour or a bank the Surveyor actually leveled.
    // A hole is never silently filled and a roof is not a replacement floor.
    fn bank(&self, x: i32) -> Option<i32> {
        let natural = self.surface(x);
        let level = self.surface(self.spill() + 2);
        [natural, level].into_iter().find(|&y| self.footing(x, y))
    }
    fn lane(&self) -> bool {
        let s = self.spill();
        let mut previous = self.surface(s + 2);
        for x in s + 2..=s + 5 {
            let Some(y) = self.bank(x) else { return false };
            if (previous - y).abs() > 1 {
                return false;
            }
            previous = y;
        }
        true
    }
    fn at_floor(&self, y: i32) -> bool {
        self.is_grounded() && (self.y + 0.72 - y as f64).abs() < 0.06
    }
    fn heron(&self) -> i32 {
        let s = self.spill();
        if !self.road.has(TRACKS)
            || self.road.has(SEAL | DOWN)
            || self.road.regent.is_some()
            || self.clock_ticks % 14400 < 7200
            || !self.footing(s - 1, self.surface(s - 1))
        {
            return 0;
        }
        match self.clock_ticks % 240 {
            0..=154 => 1,
            155..=199 => 2,
            200..=211 => 3,
            _ => 4,
        }
    }
    fn wheel_status(&self, site: crate::water_sites::Site) -> crate::water_sites::Status {
        match self.rating {
            Some((epoch, status)) if epoch == self.terrain_epoch => status,
            _ => site.inspect(self),
        }
    }
    fn brace_tile(&self) -> Option<u8> {
        use crate::vesper_world::{TILE_EARTH, TILE_MOSS, TILE_STONE};
        [TILE_EARTH, TILE_MOSS, TILE_STONE]
            .into_iter()
            .find(|&t| self.inventory[t as usize] > 0)
    }
    fn at_wheel(&self, site: crate::water_sites::Site) -> bool {
        self.x.floor() as i32 == site.x && self.at_floor(site.y)
    }
    // Called only from the Classic road entry points. Do not inspect an
    // experimental profile while constructing the shared world container.
    fn nearby_works(&self) -> Option<crate::water_sites::Site> {
        // Easternmost drain is -17. Rain can restore soil 12 columns away
        // on the very first tick after a reload, including from column -5.
        if self.x >= -4. {
            return None;
        }
        *self.works.get_or_init(|| crate::water_sites::western(self))
    }
    pub(crate) fn road_tick(&mut self) {
        if self.continental_key().is_some() { return; }
        let s = self.spill();
        let x = self.x.floor() as i32;
        let floor = self.surface(s + 2);
        if let Some(site) = self.nearby_works() {
            if (self.x - site.x as f64).abs() < 48.
                && self.rating.map(|p| p.0) != Some(self.terrain_epoch)
            {
                self.rating = Some((self.terrain_epoch, site.inspect(self)));
            }
        }
        if self.road.cut >= 0
            && self.clock_ticks - self.road.cut
                >= crate::genesis::ecology::community(Habitat::Lanternfen)
                    .expect("fen community")
                    .growth_period as i64
                    * HZ
            && self.clock_ticks % HZ == 0
            && self.footing(s - 4, self.surface(s - 4))
            && self.tile(s - 4, self.surface(s - 4)) == crate::vesper_world::TILE_MOSS
        {
            self.road.cut = -1;
        }
        if self.road.has(DOWN) {
            return;
        }
        if self.clock_ticks % 240 == 0 {
            self.road.heron_guard = false;
        }
        if self.heron() == 3
            && self.clock_ticks % 240 == 200
            && (s - 1..=s).contains(&x)
            && self.at_floor(self.surface(x))
            && !self.road.heron_guard
            && !self.road.has(LURE)
        {
            self.road.hurt(12);
        }
        if self.road.regent.is_none() {
            if self.road.has(BENCH)
                && x == s - 5
                && self.at_floor(self.surface(x))
                && self.clock_ticks % 15 == 0
            {
                self.road.vigor = (self.road.vigor + 1).min(36)
            }
            return;
        }
        // A support edit, wall or retreat cancels the encounter without touching the offering.
        if !(s + 2..=s + 5).contains(&x) || !self.lane() || (self.y - floor as f64).abs() > 5. {
            self.road.regent = None;
            return;
        }
        let standing = self.bank(x).is_some_and(|y| self.at_floor(y));
        let r = self.road.regent.as_mut().unwrap();
        r.swing = r.swing.saturating_sub(1);
        let point = [x as i16, (self.y.floor() as i32 - floor + 1) as i16];
        let target = [point[0] - r.root as i16, point[1]];
        r.impact = r.impact.saturating_sub(1);
        match r.fight.tick(target) {
            Step::Warn(mut a, ticks) => {
                a.center[0] += r.root as i16;
                // A planted thorn pierces a guard, but only the marked column.
                // Pin it to the actual bank even if the Surveyor is airborne.
                if a.effect == Effect::Thorns {
                    a.radius = 0;
                }
                self.road.revision = self.road.revision.wrapping_add(1);
                r.staggered = false;
                r.mark = Some(a);
                r.left = ticks;
                r.guarded = false;
                r.struck = false;
                r.recover = false;
            }
            Step::Windup => r.left = r.left.saturating_sub(1),
            Step::Impact(_) => {
                r.left = 0;
                r.impact = 5;
                if let Some(a) = r.mark {
                    let caught = if a.effect == Effect::Thorns {
                        a.center[0] == point[0] && standing
                    } else {
                        !r.guarded && a.hits(point)
                    };
                    if caught {
                        r.staggered = true;
                        self.road.hurt(a.damage)
                    }
                }
            }
            Step::Recover => {
                if !r.recover && (x - r.root).abs() > 1 {
                    r.root += (x - r.root).signum();
                }
                r.recover = true;
            }
            Step::Approach(delta) => r.root = (r.root + i32::from(delta[0])).clamp(s + 2, s + 5),
            Step::Finished => {}
        }
    }
    fn runes(&self) -> [i32; 3] {
        if self.seed & 1 == 0 {
            [1, 2, 1]
        } else {
            [2, 1, 2]
        }
    }
    pub fn road_verb(&self) -> Verb {
        use Verb::*;
        if self.continental_key().is_some() { return None; }
        let x = self.x.floor() as i32;
        let s = self.spill();
        let j = &self.road;
        if j.has(DOWN) {
            return Revive;
        }
        if let Some(r) = &j.regent {
            if !self.lane() {
                return ClearLane;
            }
            if r.fight.health() == 0 {
                return Claim;
            }
            if r.staggered {
                return Stagger;
            }
            if r.left > 0 && !r.guarded {
                if let Some(mark) = r.mark {
                    if mark.effect == Effect::Thorns {
                        return if x == i32::from(mark.center[0]) && self.is_grounded() {
                            Leap
                        } else {
                            Wait
                        };
                    }
                }
                return Guard;
            }
            if r.recover && !r.struck && r.impact == 0 {
                if (x - r.root).abs() > 2 || !self.bank(x).is_some_and(|y| self.at_floor(y)) {
                    return MoveCloser;
                }
                return Strike;
            }
            return Wait;
        }
        let tower = self.chime_spire();
        if self.hook_side() != 0 {
            return HookWall;
        }
        if let Some(site) = self.nearby_works() {
            use crate::water_sites::Fault;
            if (site.x - x).abs() > 4 {
                return Trail;
            }
            let status = self.wheel_status(site);
            if !self.at_wheel(site) {
                return if status.fault == Fault::MissingBase || status.fault == Fault::BlockedWheel
                {
                    DryWorks
                } else {
                    Trail
                };
            }
            return match status.fault {
                Fault::Ready if j.fiber == 0 => Powered,
                Fault::Ready if self.inventory[4] > crate::vesper_world::MAX_EDITS as i32 - 2 => {
                    LumenFull
                }
                Fault::Ready => TurnWheel,
                Fault::NeedsRepair
                    if site.place_a() && site.place_b() && self.brace_tile().is_none() =>
                {
                    CollectBrace
                }
                Fault::NeedsRepair => RepairWorks,
                _ => DryWorks,
            };
        }
        if x == tower && !j.has(GRIT) {
            return if self.at_floor(self.surface(x)) && self.footing(x, self.surface(x)) {
                GatherGrit
            } else {
                Repair
            };
        }
        if j.has(MILL) && !j.has(LINE) && x > s + 1 && x <= tower + 8 {
            return if j.has(GRIT) { BringGrit } else { SeekTower };
        }
        if !(s - 5..=s + 5).contains(&x) {
            return None;
        }
        if self.heron() == 2 && (s - 1..=s).contains(&x) && !j.heron_guard && !j.has(LURE) {
            return Guard;
        }
        let y = self.surface(x);
        if x == s && self.earth_step().is_some() {
            return PackEarth;
        }
        if x == s && j.has(DRIVE) && self.at_floor(y + 2) {
            return Exit;
        }
        if x == s && !j.has(DRIVE) {
            if !j.has(LAMP) {
                return NeedLamp;
            }
            if self.at_floor(y + 2) && self.footing(x, y + 2) {
                return Rune;
            }
            return Dig;
        }
        if x >= s + 2 && j.has(CROWN) {
            return if self.lane() && self.bank(x).is_some_and(|y| self.at_floor(y)) {
                Summon
            } else {
                ClearLane
            };
        }
        if !self.footing(x, y) || !self.at_floor(y) {
            return Repair;
        }
        match x - s {
            -4 if j.cut >= 0 => Regrowing,
            -4 if j.fiber > 93 => Full,
            -4 => Cut,
            -3 if !j.has(EDGE) => Pry,
            -2 if !j.has(AMBER) => Extract,
            -1 if !j.has(TRACKS) => Track,
            1 if !j.has(FITTING) => Salvage,
            -5 if !j.has(LAMP) && !j.has(AMBER) => NeedAmber,
            -5 if !j.has(LAMP) && j.fiber < 1 => NeedFiber,
            -5 if !j.has(LAMP) => Bind,
            -5 if !j.has(BENCH) && !j.has(EDGE) => NeedEdge,
            -5 if !j.has(BENCH) && j.fiber < 2 => NeedFiber,
            -5 if !j.has(BENCH) => Build,
            -5 if j.has(MILL) && j.has(GRIT) && !j.has(LINE) && j.fiber < 2 => NeedTwine,
            -5 if j.has(MILL) && j.has(GRIT) && !j.has(LINE) => WindLine,
            -5 if j.has(MILL) && j.fiber == 0 => Powered,
            -5 if j.has(MILL) && self.inventory[4] > crate::vesper_world::MAX_EDITS as i32 - 2 => {
                LumenFull
            }
            -5 if j.has(MILL) => Spin,
            -5 if j.has(SEAL) => Restore,
            -5 if j.has(CROWN) => CrownReady,
            -5 if !j.has(DRIVE) => NeedDrive,
            -5 if !j.has(FITTING) => NeedFitting,
            -5 if j.fiber < 2 => NeedFiber,
            -5 => Weave,
            -1 if j.has(BENCH) && !j.has(LURE) && j.fiber > 0 => Decoy,
            _ if j.has(CROWN) => CrownReady,
            _ if !j.has(BENCH) => NeedBench,
            _ if !j.has(DRIVE) => NeedDrive,
            _ => None,
        }
    }

    /// The UI sends the verb and revision it actually displayed, never a stock delta.
    pub fn road_use(&mut self, sid: u64, revision: u32, verb: i32, rune: i32) -> bool {
        use Verb::*;
        if self.continental_key().is_some() || sid != self.world_session_id
            || self.qa_force_reject_edits
            || revision != self.road.revision
            || self.bell.view.site.is_some()
        {
            return false;
        }
        let action = self.road_verb();
        if action as i32 != verb {
            return false;
        }
        if action == RepairWorks {
            // The request is bound to the two displayed sockets. Use the same
            // terrain journal, placement gate and stock limits as ordinary edits.
            use crate::vesper_world::{MAX_EDITS, PLACE_READY, TILE_MOSS};
            let Some(site) = self.nearby_works() else {
                return false;
            };
            let ((x, y), place) = match rune {
                1 => (site.a, site.place_a()),
                2 => (site.b, site.place_b()),
                _ => return false,
            };
            if !self.reachable(x, y) || self.tile(x, y + 1) == TILE_AIR {
                return false;
            }
            let step = (x - site.x).signum();
            for offset in 1..(x - site.x).abs() {
                if self.tile(site.x + offset * step, site.y - 1) != TILE_AIR {
                    return false;
                }
            }
            if place {
                let Some(tile) = self.brace_tile() else {
                    return false;
                };
                if self.placement_check(x, y, tile) != PLACE_READY || !self.change_tile(x, y, tile)
                {
                    return false;
                }
                self.inventory[tile as usize] -= 1;
            } else {
                // Only the one-hit moss cover can be lifted by hand. Exposed
                // rock or a player's construction still needs the regular tool.
                if self.tile(x, y) != TILE_MOSS
                    || self.inventory[TILE_MOSS as usize] >= MAX_EDITS as i32
                    || !self.change_tile(x, y, TILE_AIR)
                {
                    return false;
                }
                self.inventory[TILE_MOSS as usize] += 1;
            }
            self.cancel_mining();
            self.road.revision = self.road.revision.wrapping_add(1);
            return true;
        }
        if action == PackEarth {
            let Some((x, y)) = self.earth_step() else {
                return false;
            };
            if !self.change_tile(x, y, crate::vesper_world::TILE_EARTH) {
                return false;
            }
            self.inventory[crate::vesper_world::TILE_EARTH as usize] -= 1;
            self.y -= 1.;
            self.cancel_mining();
            self.road.revision = self.road.revision.wrapping_add(1);
            return true;
        }
        let order = self.runes();
        let s = self.spill();
        let j = &mut self.road;
        match action {
            Cut => {
                j.cut = self.clock_ticks;
                j.fiber += 6
            }
            Pry => j.flags |= EDGE,
            Extract => j.flags |= AMBER,
            Track => j.flags |= TRACKS,
            Salvage => j.flags |= FITTING,
            Bind => {
                j.fiber -= 1;
                j.flags |= LAMP
            }
            Build => {
                j.fiber -= 2;
                j.flags |= BENCH
            }
            Decoy => {
                j.fiber -= 1;
                j.flags |= LURE
            }
            Rune if (1..=2).contains(&rune) => {
                j.rune = if order[j.rune] == rune { j.rune + 1 } else { 0 };
                if j.rune == 3 {
                    j.flags |= DRIVE;
                    j.rune = 0
                }
            }
            Weave => {
                j.fiber -= 2;
                j.flags |= CROWN
            }
            Summon => {
                let Some(r) = Regent::summon(self.seed, sid, s + 4) else {
                    return false;
                };
                j.regent = Some(r);
            }
            Guard => {
                if let Some(r) = &mut j.regent {
                    r.guarded = true
                } else {
                    j.heron_guard = true
                }
            }
            Leap => {
                // Normal jump impulse. A low ceiling requires stepping off the mark.
                self.vy = -0.30;
            }
            Strike => {
                let r = j.regent.as_mut().unwrap();
                r.struck = true;
                r.swing = 9;
                r.fight.hit(if self.owns_mossbound_pick { 45 } else { 30 });
            }
            Claim => {
                let r = j.regent.as_mut().unwrap();
                if r.fight.claim(&mut r.history)
                    != Some((Victory::First(Boss::FenCrown), Some(Relic::MarshSeal)))
                {
                    return false;
                }
                j.flags = (j.flags & !CROWN) | SEAL;
                j.regent = Option::None;
            }
            Exit => {
                self.vy = -0.30;
            }
            Restore => j.flags |= MILL,
            GatherGrit => j.flags |= GRIT,
            WindLine => {
                j.flags |= LINE;
                j.fiber -= 2;
            }
            HookWall => {
                self.vy = -0.30;
            }
            Spin | TurnWheel => {
                j.fiber -= 1;
                self.inventory[crate::vesper_world::TILE_LUMEN as usize] += 2;
            }
            Revive => {
                j.flags &= !DOWN;
                j.vigor = 36;
            }
            _ => return false,
        }
        j.revision = j.revision.wrapping_add(1);
        true
    }
    /// Bounded display contract shared with WaterRoad.kt. Floor samples are masked
    /// when an edit displaces their support. No hidden tile IDs cross the bridge.
    pub fn road_frame(&self) -> [i32; 28] {
        if self.continental_key().is_some() { return [0; 28]; }
        let j = &self.road;
        let mut out = [0; 28];
        let s = self.spill();
        out[0] = self.road_verb() as i32;
        out[1] = j.revision as i32;
        out[2] = j.flags as i32;
        out[3] = j.fiber as i32;
        out[4] = i32::from(j.cut >= 0);
        out[5] = j.vigor as i32;
        out[6] = j.rune as i32;
        out[7] = self.heron();
        if let Some(r) = &j.regent {
            // During combat the heron and lock are inactive. Reuse their slots
            // for visible pose and four signed bank heights, west to east.
            out[6] = if r.guarded && r.left > 0 {
                -1
            } else {
                i32::from(r.swing)
            };
            out[7] = i32::from_le_bytes(std::array::from_fn(|i| {
                let x = s + 2 + i as i32;
                self.bank(x).unwrap_or(self.surface(x)) as u8
            }));
            out[8] = r.root;
            out[9] = r.fight.health() as i32;
            out[10] = r.fight.phase().into();
            out[11] = r.left.into();
            if let Some(a) = r.mark {
                out[12] = a.center[0].into();
                out[13] = a.radius.into();
                out[14] = i32::from(a.effect == Effect::Thorns);
                out[15] = a.center[1].into();
            }
            out[16] = if r.impact > 0 {
                2
            } else if r.recover {
                3
            } else {
                1
            };
        }
        // Words 8, 9 and 12..15 carry the trail when no fight owns them.
        if j.regent.is_none() {
            let tx = self.chime_spire();
            out[8] = tx;
            let floor = self.surface(tx);
            if (self.x - tx as f64).abs() < 96. && self.footing(tx, floor) {
                out[9] = floor;
            }
            out[12] = tx - self.x.floor() as i32;
            out[13] = self.hook_side();
            out[14] = self.x.floor() as i32;
            out[15] = self.y.floor() as i32;
        }
        for i in 0..7 {
            let x = s - 5 + i;
            let y = self.surface(x);
            if self.footing(x, y) {
                out[17 + i as usize] = y
            }
        }
        out[24] = self.surface(s + 2);
        out[25] = self.runes()[0];
        out[26] = i32::from(self.footing(s, self.surface(s) + 2));
        out[27] = s;
        // Negative anchor discriminates the western viewport. Coordinates
        // are visible masonry sockets only, never concealed resource IDs.
        if let Some(site) = self
            .nearby_works()
            .filter(|_| self.x < -6. && j.regent.is_none() && self.hook_side() == 0)
        {
            out[6] = site.side;
            out[8] = site.x;
            out[9] = site.y;
            out[12] = site.family as i32;
            out[13] = 0;
            out[14] = 0;
            out[15] = site.x - self.x.floor() as i32;
            out[16] = -1;
            if out[15].abs() < 48 {
                let status = self.wheel_status(site);
                out[14] = status.flow.into();
                out[16] = status.fault as i32;
            }
            out[24] = self.brace_tile().unwrap_or(0).into();
            out[25] = site.a.0;
            out[26] = site.b.0;
        }
        out
    }
}
