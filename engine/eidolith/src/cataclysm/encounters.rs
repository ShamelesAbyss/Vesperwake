//! Fixed simulation ticks. Commands are temporary and never alter terrain.
use super::*;
use crate::genesis::Habitat;
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Offering {
    WickCrown,
    EchoChime,
    PearlVeil,
    StormGlass,
    CinderKey,
    TrenchLantern,
    BrokenName,
    AmberHost,
    WingedDial,
    SunlessCoal,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Relic {
    MarshSeal,
    BellTongue,
    TideSilk,
    Quill,
    Crucible,
    AbyssLens,
    VoidChord,
    GoldenMarrow,
    StarMantle,
    OracleGlass,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Gait {
    Rootstep,
    Burrow,
    Orbit,
    Dive,
    Stomp,
    Surge,
    Blink,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Effect {
    Snare,
    Thorns,
    Quake,
    Silence,
    Undertow,
    Lightning,
    Gust,
    Ember,
    Fracture,
    Spores,
    Meteor,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Arena {
    Region(Habitat),
    Corrupted(Blight),
}
#[derive(Clone, Copy, Debug)]
pub struct Profile {
    pub name: &'static str,
    pub arena: Arena,
    pub offering: Offering,
    pub gait: Gait,
    pub effects: [Effect; 2],
    pub relic: Relic,
    pub health: u32,
}
impl Boss {
    /// Effect, footprint radius and extra warning beats for the last health band.
    /// Each attack uses an existing defense and its existing WLD1 warning shape.
    pub fn crescendo(self) -> (Effect, u16, u16) {
        use Effect::*;
        match self {
            Self::FenCrown => (Spores, 3, 6),
            Self::BellEater => (Fracture, 2, 4),
            Self::PearlWidow => (Thorns, 2, 3),
            Self::StormKite => (Meteor, 4, 9),
            Self::KilnHeart => (Gust, 3, 5),
            Self::TideFather => (Quake, 4, 8),
            Self::HollowChoir => (Snare, 2, 5),
            Self::HoneySaint => (Ember, 3, 4),
            Self::StarWarden => (Lightning, 2, 4),
            Self::CinderOracle => (Silence, 4, 10),
        }
    }

    pub fn profile(self) -> Profile {
        use Arena::*;
        match self {
            Self::FenCrown => Profile {
                name: "The Reed Regent",
                arena: Region(Habitat::Lanternfen),
                offering: Offering::WickCrown,
                gait: Gait::Rootstep,
                effects: [Effect::Snare, Effect::Thorns],
                relic: Relic::MarshSeal,
                health: 180,
            },
            Self::BellEater => Profile {
                name: "The Unstruck Bell",
                arena: Region(Habitat::HollowDeeps),
                offering: Offering::EchoChime,
                gait: Gait::Burrow,
                effects: [Effect::Quake, Effect::Silence],
                relic: Relic::BellTongue,
                health: 230,
            },
            Self::PearlWidow => Profile {
                name: "The Pearl Widow",
                arena: Region(Habitat::AuroralSea),
                offering: Offering::PearlVeil,
                gait: Gait::Orbit,
                effects: [Effect::Undertow, Effect::Snare],
                relic: Relic::TideSilk,
                health: 260,
            },
            Self::StormKite => Profile {
                name: "The Tempest Scribe",
                arena: Region(Habitat::Thunderwreath),
                offering: Offering::StormGlass,
                gait: Gait::Dive,
                effects: [Effect::Lightning, Effect::Gust],
                relic: Relic::Quill,
                health: 240,
            },
            Self::KilnHeart => Profile {
                name: "The Walking Furnace",
                arena: Region(Habitat::Infernum),
                offering: Offering::CinderKey,
                gait: Gait::Stomp,
                effects: [Effect::Ember, Effect::Quake],
                relic: Relic::Crucible,
                health: 330,
            },
            Self::TideFather => Profile {
                name: "The Last Sounding",
                arena: Region(Habitat::Dreadtide),
                offering: Offering::TrenchLantern,
                gait: Gait::Surge,
                effects: [Effect::Undertow, Effect::Silence],
                relic: Relic::AbyssLens,
                health: 350,
            },
            Self::HollowChoir => Profile {
                name: "The Choir Without Faces",
                arena: Corrupted(Blight::Nullbloom),
                offering: Offering::BrokenName,
                gait: Gait::Blink,
                effects: [Effect::Silence, Effect::Fracture],
                relic: Relic::VoidChord,
                health: 390,
            },
            Self::HoneySaint => Profile {
                name: "The Saint of Wax",
                arena: Corrupted(Blight::GildedRot),
                offering: Offering::AmberHost,
                gait: Gait::Orbit,
                effects: [Effect::Spores, Effect::Snare],
                relic: Relic::GoldenMarrow,
                health: 390,
            },
            Self::StarWarden => Profile {
                name: "The Keeper of Falling Stars",
                arena: Region(Habitat::AstralFrontier),
                offering: Offering::WingedDial,
                gait: Gait::Dive,
                effects: [Effect::Meteor, Effect::Fracture],
                relic: Relic::StarMantle,
                health: 650,
            },
            Self::CinderOracle => Profile {
                name: "The Oracle of Ash",
                arena: Region(Habitat::Infernum),
                offering: Offering::SunlessCoal,
                gait: Gait::Burrow,
                effects: [Effect::Ember, Effect::Meteor],
                relic: Relic::OracleGlass,
                health: 720,
            },
        }
    }
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Attack {
    pub center: [i16; 2],
    pub radius: u16,
    pub effect: Effect,
    pub damage: u32,
    pub duration: u16,
}
impl Attack {
    pub fn hits(self, point: [i16; 2]) -> bool {
        let d = |i: usize| (i64::from(self.center[i]) - i64::from(point[i])).pow(2);
        d(0) + d(1) <= i64::from(self.radius).pow(2)
    }
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Step {
    Approach([i16; 2]),
    Warn(Attack, u16),
    Windup,
    Impact(Attack),
    Recover,
    Finished,
}
#[derive(Clone, Debug)]
pub struct Fight {
    boss: Boss,
    id: Identity,
    blight: Blight,
    tuning: Tuning,
    hp: u32,
    max: u32,
    cycle: u32,
    remaining: u16,
    pending: Option<Attack>,
    final_turn: u8,
    claimed: bool,
}
impl Fight {
    /// Arena and offering come from authoritative location and inventory checks.
    pub fn summon(h: &History, boss: Boss, arena: Arena, offering: Offering) -> Option<Self> {
        let p = boss.profile();
        if !h.admits(boss) || arena != p.arena || offering != p.offering {
            return None;
        }
        let tuning = h.difficulty().tuning();
        let max = p.health * u32::from(tuning.incoming_percent) / 100;
        Some(Self {
            boss,
            id: h.identity(),
            blight: h.blight(),
            tuning,
            hp: max,
            max,
            cycle: 0,
            remaining: 0,
            pending: None,
            final_turn: 0,
            claimed: false,
        })
    }
    pub fn phase(&self) -> u16 {
        if self.hp * 3 > self.max * 2 {
            1
        } else if self.hp * 3 > self.max {
            2
        } else {
            3
        }
    }
    pub fn health(&self) -> u32 {
        self.hp
    }
    pub fn max_health(&self) -> u32 {
        self.max
    }
    pub fn hit(&mut self, amount: u32) {
        self.hp = self.hp.saturating_sub(amount);
    }
    pub fn claim(&mut self, h: &mut History) -> Option<(Victory, Option<Relic>)> {
        if self.hp != 0 || self.claimed || self.id != h.identity() || self.blight != h.blight() {
            return None;
        }
        let result = h.defeat(self.boss)?;
        self.claimed = true;
        Some((
            result,
            (result != Victory::Repeat).then(|| self.boss.profile().relic),
        ))
    }
    /// Target relative to boss. Owner anchors the warned area at the current origin.
    pub fn tick(&mut self, target: [i16; 2]) -> Step {
        if self.hp == 0 {
            return Step::Finished;
        }
        let phase = self.phase();
        if self.remaining > 0 {
            self.remaining -= 1;
            if self.remaining == 0 {
                if let Some(a) = self.pending.take() {
                    self.cycle = self.cycle.wrapping_add(1);
                    self.remaining = 38 - 6 * phase;
                    return Step::Impact(a);
                }
            }
            return if self.pending.is_some() {
                Step::Windup
            } else {
                Step::Recover
            };
        }
        let p = self.boss.profile();
        let [x, y] = target;
        let d = i32::from(x).abs().max(i32::from(y).abs());
        if d > i32::from(self.tuning.pursuit) {
            let dir = x.signum();
            let dy = y.signum();
            return Step::Approach(match p.gait {
                Gait::Orbit => [dir + dy, dy - dir],
                Gait::Dive => [dir * 2, dy * 3],
                Gait::Surge => [dir * 3, dy],
                Gait::Blink => [dir * 4, dy * 4],
                Gait::Burrow => [dir, dy * 2],
                Gait::Stomp => [dir * 2, dy],
                Gait::Rootstep => [dir, dy],
            });
        }
        let seed = (self.id.world.seed as u64).rotate_left(17)
            ^ u64::from(self.cycle).wrapping_mul(0x9e3779b97f4a7c15)
            ^ self.boss as u64;
        let effect = p.effects[if phase == 1 {
            0
        } else if phase == 2 {
            1
        } else {
            (seed & 1) as usize
        }];
        // Count actual warnings, not damage thresholds crossed during a windup.
        // A player who skips the middle band still gets the first crescendo.
        let special = phase == 3 && self.final_turn == 0;
        if phase == 3 {
            self.final_turn = (self.final_turn + 1) % 3;
        }
        let (effect, radius, extra) = if special {
            self.boss.crescendo()
        } else {
            (effect, phase + ((seed >> 31) & 1) as u16, 0)
        };
        let a = Attack {
            center: target,
            radius,
            effect,
            damage: self.tuning.damage(6 + phase * 3),
            duration: 20 + phase * 10,
        };
        self.pending = Some(a);
        self.remaining = self.tuning.warning_ticks - 4 * (phase - 1) + extra;
        Step::Warn(a, self.remaining)
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Craft {
    DawnForge,
    Wings,
    HollowMail,
    MarrowBow,
    StarDial,
    OracleKey,
}
#[derive(Default, Clone, Debug, Eq, PartialEq)]
pub struct Stock {
    pub silver: u16,
    pub slag: u16,
    pub crystal: u16,
    pub amber: u16,
    pub forge: bool,
}
impl Stock {
    /// Work on an ARTIFICE snapshot. Inventory delivery belongs to the same transaction.
    pub fn craft(&mut self, h: &History, item: Craft) -> bool {
        use Craft::*;
        if h.age() != Age::Ascension || self.forge == (item == DawnForge) {
            return false;
        }
        let (silver, slag, crystal, amber, boss) = match item {
            DawnForge => (4, 3, 0, 0, None),
            Wings => (7, 1, 0, 0, Some(Boss::StormKite)),
            HollowMail => (3, 2, 5, 0, Some(Boss::HollowChoir)),
            MarrowBow => (3, 2, 0, 5, Some(Boss::HoneySaint)),
            StarDial => (2, 1, 0, 0, Some(Boss::PearlWidow)),
            OracleKey => (1, 4, 0, 0, Some(Boss::KilnHeart)),
        };
        if boss.is_some_and(|b| !h.has(b))
            || self.silver < silver
            || self.slag < slag
            || self.crystal < crystal
            || self.amber < amber
        {
            return false;
        }
        self.silver -= silver;
        self.slag -= slag;
        self.crystal -= crystal;
        self.amber -= amber;
        self.forge = true;
        true
    }
}
impl Attack {
    /// Temporary effects clipped by the runtime to eligible cells. Never place blocks.
    pub fn affects(self, point: [i16; 2], built: bool) -> bool {
        !built && self.hits(point)
    }
}
