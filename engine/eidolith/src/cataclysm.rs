//! CATACLYSM v1 is an optional body in the save owner's verified envelope.
//! No terrain writes, no implicit legacy conversion and no hero policy in this body.
pub mod frontier;
use crate::genesis::{Matter, World, VERSION};

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(u8)]
pub enum Difficulty {
    Easy,
    Medium,
    Hard,
}
#[derive(Clone, Copy, Debug, Eq, PartialEq, Default)]
pub enum HeroRule {
    #[default]
    Return,
    PermanentDeath,
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Death {
    Return { lost_coins: u64 },
    RetireHero,
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Tuning {
    pub incoming_percent: u16,
    pub warning_ticks: u16,
    pub breath_cost: u16,
    pub pursuit: u16,
    loss: u64,
}
impl Difficulty {
    pub fn tuning(self) -> Tuning {
        let (incoming_percent, warning_ticks, breath_cost, pursuit, loss) = match self {
            Self::Easy => (75, 48, 1, 8, 5),
            Self::Medium => (100, 36, 2, 12, 15),
            Self::Hard => (135, 24, 3, 18, 30),
        };
        Tuning {
            incoming_percent,
            warning_ticks,
            breath_cost,
            pursuit,
            loss,
        }
    }
}
impl Tuning {
    pub fn death(self, hero: HeroRule, coins: u64) -> Death {
        match hero {
            HeroRule::PermanentDeath => Death::RetireHero,
            HeroRule::Return => Death::Return {
                lost_coins: ((coins as u128 * self.loss as u128) / 100) as u64,
            },
        }
    }
    pub fn damage(self, base: u16) -> u32 {
        (u32::from(base) * u32::from(self.incoming_percent) + 99) / 100
    }
    pub fn submerged(self, breath: u16, pressure: bool) -> u16 {
        breath.saturating_sub(self.breath_cost * if pressure { 2 } else { 1 })
    }
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(u8)]
pub enum Blight {
    Nullbloom = 1,
    GildedRot = 2,
    Convergence = 3,
}
impl Blight {
    /// Convergence describes the whole world, never an individual colony.
    pub(crate) fn includes(self, local: Self) -> bool {
        local != Self::Convergence && (self == Self::Convergence || self == local)
    }
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Age {
    Awakening,
    Ascension,
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Identity {
    pub world: World,
    pub slot_id: u128,
}
/// Stable bit positions. Never renumber or reuse. Room for 64 encounters.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(u8)]
pub enum Boss {
    FenCrown = 0,
    BellEater = 1,
    PearlWidow = 2,
    StormKite = 3,
    KilnHeart = 4,
    TideFather = 5,
    HollowChoir = 6,
    HoneySaint = 7,
    StarWarden = 8,
    CinderOracle = 9,
}
impl Boss {
    pub const ALL: [Self; 10] = [
        Self::FenCrown,
        Self::BellEater,
        Self::PearlWidow,
        Self::StormKite,
        Self::KilnHeart,
        Self::TideFather,
        Self::HollowChoir,
        Self::HoneySaint,
        Self::StarWarden,
        Self::CinderOracle,
    ];
    fn bit(self) -> u64 {
        1 << self as u8
    }
    pub fn qualifies(self) -> bool {
        !matches!(self, Self::StarWarden | Self::CinderOracle)
    }
    fn compatible(self, b: Blight) -> bool {
        match self {
            Self::HollowChoir => b.includes(Blight::Nullbloom),
            Self::HoneySaint => b.includes(Blight::GildedRot),
            _ => true,
        }
    }
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Victory {
    Repeat,
    First(Boss),
    Sundering(Boss),
}
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct History {
    id: Identity,
    initial: Difficulty,
    blight: Blight,
    native: bool,
    defeated: u64,
}
impl History {
    pub fn new(id: Identity, initial: Difficulty, blight: Blight) -> Self {
        Self {
            id,
            initial,
            blight,
            native: blight == Blight::Convergence,
            defeated: 0,
        }
    }
    /// Set only by generation. Legacy histories still encode the original
    /// untagged choice, even after the bearer rings their first Chime.
    pub fn native(id: Identity, initial: Difficulty, blight: Blight) -> Self {
        Self {
            native: true,
            ..Self::new(id, initial, blight)
        }
    }
    pub fn is_native(&self) -> bool {
        self.native
    }
    pub fn identity(&self) -> Identity {
        self.id
    }
    pub fn blight(&self) -> Blight {
        self.blight
    }
    pub fn has(&self, b: Boss) -> bool {
        self.defeated & b.bit() != 0
    }
    pub fn count(&self) -> usize {
        Boss::ALL
            .iter()
            .filter(|b| b.qualifies() && self.has(**b))
            .count()
    }
    pub fn age(&self) -> Age {
        if self.count() >= 6 {
            Age::Ascension
        } else {
            Age::Awakening
        }
    }
    /// The sixth seal starts Hard. The story closes only after all
    /// compatible seals and both late relics. Derive it on every read so
    /// already completed saves gain their ending without a new history bit.
    pub fn ending(&self) -> Option<Blight> {
        (self.has(Boss::StarWarden)
            && self.has(Boss::CinderOracle)
            && self.count() == 7 + usize::from(self.blight == Blight::Convergence))
        .then_some(self.blight)
    }
    pub fn difficulty(&self) -> Difficulty {
        if self.age() == Age::Ascension {
            Difficulty::Hard
        } else {
            self.initial
        }
    }
    pub fn admits(&self, b: Boss) -> bool {
        // The Oracle rises from a cooled Furnace. Validate the same prerequisite
        // at claim and on decode that station discovery enforces in the field.
        b.compatible(self.blight)
            && (b.qualifies() || self.age() == Age::Ascension)
            && (b != Boss::CinderOracle || self.has(Boss::KilnHeart))
    }
    /// Invoke only on authoritative defeat. Commit the returned reward and this
    /// updated history together before publishing effects or unlocking a station.
    pub fn defeat(&mut self, b: Boss) -> Option<Victory> {
        if !self.admits(b) {
            return None;
        }
        if self.has(b) {
            return Some(Victory::Repeat);
        }
        let before = self.age();
        self.defeated |= b.bit();
        Some(if before != self.age() {
            Victory::Sundering(b)
        } else {
            Victory::First(b)
        })
    }
    /// Query only after the owner rules out buildings and edited cells. This
    /// resource is an overlay on natural stone; never expose to unlit rendering.
    pub fn deposit(&self, x: i32, y: i32, edited_or_built: bool) -> Option<Mineral> {
        if edited_or_built || self.age() != Age::Ascension {
            return None;
        }
        let world = self.id.world;
        let c = world.cell(x, y)?;
        if !matches!(c.matter, Matter::Stone | Matter::Obsidian) {
            return None;
        }
        let band = (x.div_euclid(5) as i64).wrapping_mul(7919)
            ^ (y.div_euclid(3) as i64).wrapping_mul(104729)
            ^ world.seed;
        if (band ^ (band >> 11)).rem_euclid(37) != 0 {
            return None;
        }
        Some(if c.matter == Matter::Obsidian {
            Mineral::Dawnslag
        } else {
            Mineral::MoonSilver
        })
    }
    pub fn encode(&self) -> Vec<u8> {
        let mut v = b"CTLY\x01".to_vec();
        v.extend(VERSION.to_le_bytes());
        v.extend(self.id.slot_id.to_le_bytes());
        v.extend(self.id.world.seed.to_le_bytes());
        v.push(self.id.world.size as u8);
        v.extend([
            self.initial as u8,
            self.blight as u8 | (u8::from(self.native) << 7),
        ]);
        v.extend(self.defeated.to_le_bytes());
        v
    }
    /// Decode only verified bytes. Unknown bodies must stay read-only.
    pub fn decode(id: Identity, bytes: &[u8]) -> Option<Self> {
        if bytes.len() != 42 {
            return None;
        }
        let initial =
            *[Difficulty::Easy, Difficulty::Medium, Difficulty::Hard].get(bytes[32] as usize)?;
        let blight = match bytes[33] {
            1 | 0x81 => Blight::Nullbloom,
            2 | 0x82 => Blight::GildedRot,
            0x83 => Blight::Convergence,
            _ => return None,
        };
        let mut h = Self::new(id, initial, blight);
        h.native = bytes[33] & 0x80 != 0;
        let mask = u64::from_le_bytes(bytes[34..].try_into().ok()?);
        for b in Boss::ALL {
            if mask & b.bit() != 0 {
                h.defeat(b)?;
            }
        }
        (h.encode() == bytes).then_some(h)
    }
}
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Mineral {
    MoonSilver,
    Dawnslag,
}
pub mod encounters;
