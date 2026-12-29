//! Field recipes and worn equipment. The UI requests a verb on an RRT1 snapshot.
//! Slots are exclusive and stacks are finite. No operation accepts a client price.
use crate::{
    cataclysm::{
        encounters::{Craft, Stock},
        Age, Blight, Boss, History, Mineral,
    },
    materials::CanonicalMaterial,
    vesper_world::*,
};
use std::collections::BTreeSet;

const WINDLASS: u8 = 26;
const SICKLE: u8 = 27;
const STAFF: u8 = 28;
const LAST: u8 = STAFF;
pub(crate) const LOADOUT: i32 = 280;
const BOWS: u32 = bit(2) | bit(23) | bit(WINDLASS);

/// Quote one primary attack from the equipped hand and loaded stack. A
/// Windlass pair shares a single attack's power across two independent hits.
#[derive(Clone, Copy)]
pub(crate) struct BowDraw {
    pub shafts: u8,
    pub windlass: bool,
    power: u32,
    yew: u32,
}
impl BowDraw {
    pub(crate) fn per_shaft(self) -> f32 {
        self.power as f32 / (self.yew as f32 * f32::from(self.shafts))
    }
}

// The three non-equipment rows have no active sibling. Each lends its
// high byte to a new hand pattern on RRT1 page 7. See KitPanel.kt.
const EXTENSION_ROWS: [u8; 3] = [12, 17, 20];
const fn bit(n: u8) -> u32 {
    1 << (n - 1)
}
const HAND: u32 = bit(1)
    | bit(2)
    | bit(13)
    | bit(14)
    | bit(15)
    | bit(16)
    | bit(23)
    | bit(WINDLASS)
    | bit(SICKLE)
    | bit(STAFF);
const BOTH: u32 = HAND & !(bit(1) | bit(13) | bit(SICKLE));
const ARROWS: u32 = bit(3) | bit(4) | bit(5);
const SLOTS: [u32; 9] = [
    HAND,
    ARROWS,
    bit(6),
    bit(7),
    bit(8) | bit(22),
    bit(9),
    bit(10),
    bit(11) | bit(24) | bit(25),
    bit(21),
];
const PRODUCTS: u32 = ((1 << LAST) - 1) & !(bit(17) | bit(18) | bit(19));
const MAX_STACK: u8 = 60;
const BIND: i32 = 225;
const FLETCH: i32 = 226;
const FACE_WEST: i32 = 227;
const FACE_EAST: i32 = 228;
const RECOVER_SHAFTS: i32 = 229;
const ARMOR: u32 = bit(7) | bit(8) | bit(9) | bit(10) | bit(22);
const LATE: [Craft; 6] = [
    Craft::DawnForge,
    Craft::Wings,
    Craft::HollowMail,
    Craft::MarrowBow,
    Craft::StarDial,
    Craft::OracleKey,
];

// Timber, stone, moss, Lumen, copper, iron, tool tier (a requirement, never spent).
const COST: [[i32; 7]; 19] = [
    [1, 1, 0, 0, 0, 0, 0],
    [2, 0, 1, 0, 0, 0, 0],
    [1, 0, 0, 0, 0, 0, 0],
    [1, 1, 0, 0, 0, 0, 0],
    [1, 0, 0, 0, 0, 1, 0],
    [2, 1, 0, 0, 0, 0, 0],
    [1, 0, 1, 0, 0, 0, 0],
    [2, 2, 0, 0, 0, 0, 0],
    [1, 0, 1, 0, 0, 0, 0],
    [1, 1, 0, 0, 0, 0, 0],
    [0, 0, 1, 1, 0, 0, 0],
    [2, 1, 0, 0, 0, 0, 0],
    [1, 0, 0, 0, 1, 0, 1],
    [0, 1, 0, 0, 2, 0, 1],
    [1, 0, 0, 0, 0, 2, 2],
    [2, 3, 0, 0, 0, 0, 0],
    [0, 0, 0, 0, 0, 0, 2],
    [0, 0, 0, 1, 0, 0, 0],
    [0, 0, 1, 0, 0, 0, 0],
];

fn field_cost(n: u8) -> [i32; 7] {
    match n {
        WINDLASS => [2, 0, 0, 0, 1, 2, 2],
        SICKLE => [2, 0, 1, 0, 0, 0, 0],
        STAFF => [1, 0, 0, 1, 1, 0, 1],
        _ => COST[usize::from(n - 1)],
    }
}

fn trophy(n: u8) -> Option<Boss> {
    match n {
        SICKLE => Some(Boss::FenCrown),
        STAFF => Some(Boss::BellEater),
        _ => None,
    }
}

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Kit {
    cursor: u8,
    owned: u32,
    worn: u32,
    ammo: [u8; 3],
    stock: [u8; 4],
    // A stone replaced with its original tile can disappear from the edit map.
    seams: BTreeSet<(i32, i32)>,
}
impl Kit {
    pub fn encode(&self) -> Vec<u8> {
        if self == &Self::default() {
            return vec![];
        }
        let mut b = b"KIT1".to_vec();
        b.push(self.cursor);
        b.extend(self.owned.to_be_bytes());
        b.extend(self.worn.to_be_bytes());
        b.extend(self.ammo);
        b.extend(self.stock);
        for (x, y) in &self.seams {
            b.extend(x.to_be_bytes());
            b.extend(y.to_be_bytes());
        }
        b
    }
    pub fn read(b: &[u8]) -> Result<Self, &'static str> {
        if b.is_empty() {
            return Ok(Self::default());
        }
        if !(20..=604).contains(&b.len()) || &b[..4] != b"KIT1" || b[4] >= LAST {
            return Err("kit header");
        }
        let mut k = Self {
            cursor: b[4],
            owned: u32::from_be_bytes(b[5..9].try_into().unwrap()),
            worn: u32::from_be_bytes(b[9..13].try_into().unwrap()),
            ammo: b[13..16].try_into().unwrap(),
            stock: b[16..20].try_into().unwrap(),
            ..Self::default()
        };
        for c in b[20..].chunks_exact(8) {
            k.seams.insert((
                i32::from_be_bytes(c[..4].try_into().unwrap()),
                i32::from_be_bytes(c[4..].try_into().unwrap()),
            ));
        }
        if k.owned & !PRODUCTS != 0
            || k.worn & !k.owned != 0
            || k.worn & (bit(12) | bit(20)) != 0
            || SLOTS.iter().any(|slot| (k.worn & slot).count_ones() > 1)
            || k.wearing(6) && k.worn & BOTH != 0
            || (13..=16).chain(WINDLASS..=LAST).any(|n| k.has(n)) && !k.has(12)
            || (21..=25).any(|n| k.has(n)) && !k.has(20)
            || k.ammo
                .iter()
                .enumerate()
                .any(|(i, &a)| a > MAX_STACK || (a > 0) != k.has(3 + i as u8))
            || k.stock.iter().any(|&v| v > 20)
            || k.stock[2] > 5
            || k.stock[3] > 5
            || k.seams.len()
                != usize::from(k.stock[0] + k.stock[1])
                    + [7, 8, 5, 5, 3, 5]
                        .iter()
                        .enumerate()
                        .filter_map(|(i, &n)| k.has(20 + i as u8).then_some(n))
                        .sum::<usize>()
            || k.encode() != b
        {
            return Err("invalid kit");
        }
        Ok(k)
    }
    /// Verify against the owning world's history after all extensions are loaded.
    /// Replaying only the durable crafts also checks their blight-specific gates.
    pub fn valid_for(&self, w: &VesperWorld) -> bool {
        for n in [SICKLE, STAFF] {
            if self.has(n) && !w.kit_unlocked(n) {
                return false;
            }
        }
        if self.seams.is_empty() && self.stock == [0; 4] && !self.has(20) {
            return true;
        }
        let Some(key) = w.continental_key() else {
            return false;
        };
        let Some(h) = w.wild.history.as_ref() else {
            return false;
        };
        if h.identity() != crate::wild::identity(key) {
            return false;
        }
        // A native seal lets the player gather its own stock ahead of the
        // Sundering. Ores, the forge and all its patterns still require it.
        if h.age() == Age::Awakening {
            return h.is_native()
                && w.wild.tools == 1
                && self.seams.is_empty()
                && self.stock[..2] == [0, 0]
                && !self.has(20)
                && (self.stock[2] == 0 || h.has(Boss::HollowChoir))
                && (self.stock[3] == 0 || h.has(Boss::HoneySaint));
        }
        let mut s = Stock {
            crystal: 5,
            amber: 5,
            ..Stock::default()
        };
        for &(x, y) in &self.seams {
            if !w.kit_rock(x, y) {
                return false;
            }
            match h.deposit(x, w.absolute(y), false) {
                Some(Mineral::MoonSilver) => s.silver += 1,
                Some(Mineral::Dawnslag) => s.slag += 1,
                None => return false,
            }
        }
        for (i, craft) in LATE.into_iter().enumerate() {
            if self.has(20 + i as u8) && !s.craft(h, craft) {
                return false;
            }
        }
        s.silver == u16::from(self.stock[0]) && s.slag == u16::from(self.stock[1])
    }
    pub(crate) fn frost_arrows(&self) -> i32 {
        i32::from(self.ammo[1])
    }
    pub(crate) fn frost_room(&self) -> i32 {
        i32::from(MAX_STACK) - self.frost_arrows()
    }
    pub(crate) fn fill_frost(&mut self, count: u8) {
        self.ammo[1] += count;
        self.owned |= bit(4);
        if self.active(ARROWS) == 0 {
            self.equip(4)
        }
    }
    fn wearing(&self, n: u8) -> bool {
        self.worn & bit(n) != 0
    }
    fn has(&self, n: u8) -> bool {
        self.owned & bit(n) != 0
    }
    pub(crate) fn field_bench(&self) -> bool {
        self.has(12)
    }
    fn active(&self, mask: u32) -> u8 {
        let n = self.worn & mask;
        if n == 0 {
            0
        } else {
            1 + n.trailing_zeros() as u8
        }
    }
    fn equip(&mut self, n: u8) {
        if n == 6 {
            self.worn &= !BOTH;
        }
        if bit(n) & BOTH != 0 {
            self.worn &= !bit(6);
        }
        if let Some(&slot) = SLOTS.iter().find(|&&s| s & bit(n) != 0) {
            self.worn = (self.worn & !slot) | bit(n);
        }
    }
    // Replay the ordinary equip rules on a bounded copy. Reject the whole
    // choice if a second sibling, two-handed conflict or non-wearable pattern
    // would leave any requested item unworn. Never edit stock or the cursor.
    fn fitted(&self, mask: i32) -> Option<Self> {
        let wanted = u32::try_from(mask).ok()?;
        if wanted == 0 || wanted & !self.owned != 0
            || wanted & BOWS != 0 && wanted & ARROWS == 0
        {
            return None;
        }
        let mut trial = self.clone();
        trial.worn = 0;
        for id in 1..=LAST {
            if wanted & bit(id) != 0 {
                trial.equip(id);
            }
        }
        (trial.worn == wanted).then_some(trial)
    }

    pub(crate) fn life(&self) -> i32 {
        i32::from(self.wearing(6))
            + i32::from(self.wearing(7))
            + i32::from(self.wearing(8))
            + 2 * i32::from(self.wearing(22))
    }
    pub(crate) fn warning(&self) -> i32 {
        i32::from(self.wearing(11))
            + 2 * i32::from(self.wearing(24))
            + i32::from(self.wearing(STAFF))
    }
    pub(crate) fn lift(&self) -> u8 {
        12 * u8::from(self.wearing(10)) + 25 * u8::from(self.wearing(21))
    }
    pub(crate) fn push(&self, n: i32) -> i32 {
        let braced = if self.wearing(9) { n / 2 } else { n };
        (braced - i32::from(self.wearing(STAFF))).max(0)
    }
    pub(crate) fn fireproof(&self) -> bool {
        self.wearing(25)
    }
    pub(crate) fn paired(&self) -> bool {
        self.wearing(14) || self.wearing(SICKLE)
    }
    pub(crate) fn twin_knives(&self) -> bool {
        self.wearing(14)
    }
    pub(crate) fn wire_sword(&self) -> bool {
        self.wearing(13)
    }
    // The same point geometry on patrols and on a hunt's moving plate.
    // A sweep at close range is still a hit, but has no leverage.
    pub(crate) fn spear_tip(&self, distance_sq: f64, facing: f64) -> bool {
        self.wearing(1) && (9.0..=25.0).contains(&distance_sq) && facing >= 0.98
    }
    // Only actual light weapons. An unloaded bow also has a default swing.
    pub(crate) fn swoop_weapon(&self) -> bool {
        matches!(self.active(HAND), 1 | 13 | 14 | SICKLE)
    }
    pub(crate) fn field_weapon(&self) -> crate::combat::WeaponClass {
        use crate::combat::WeaponClass;
        match self.active(HAND) {
            1 => WeaponClass::Spear,
            14 | SICKLE => WeaponClass::Dagger,
            15 => WeaponClass::HookWhip,
            16 => WeaponClass::Hammer,
            STAFF => WeaponClass::Staff,
            _ => WeaponClass::Blade,
        }
    }
    pub(crate) fn armor_count(&self) -> i32 {
        (self.worn & ARMOR).count_ones() as i32
    }
    // All three bows draw from this one stack.
    // Dismantling also uses this path, including the final six shafts.
    fn spend_arrows(&mut self, n: u8, count: u8) {
        let a = &mut self.ammo[(n - 3) as usize];
        *a -= count;
        if *a == 0 {
            self.owned &= !bit(n);
            self.worn &= !bit(n);
        }
    }
    /// Squared cosine of the half arc, recovery ticks, heavy impact.
    /// Unloaded ranged weapons retain the baseline close strike.
    pub(crate) fn handling(&self) -> (f64, i32, bool) {
        match self.active(HAND) {
            1 => (0.88, 10, false),                 // thrust
            13 => (0.36, 9, false),                // sweep
            14 => (0.64, 6, false),                // twin knives
            15 => (0.49, 15, true),                // hooked polearm
            16 => (0.25, 20, true),                // maul
            SICKLE => (0.42, 8, false),
            STAFF => (0.70, 14, false),
            2 | 23 if self.active(ARROWS) != 0 => (0.90, 11, false),
            WINDLASS if self.active(ARROWS) != 0 => (0.94, 18, true),
            _ => (0.75, 12, false),
        }
    }
    // Height of the ballistic path at its midpoint in tiles, capped for
    // low ceilings. Windlass bolts fly flatter than wooden arrows.
    pub(crate) fn loft(&self, distance: f64) -> f64 {
        if self.active(ARROWS) == 0 {
            return 0.;
        }
        let factor = match self.active(HAND) {
            2 => 0.016,
            23 => 0.010,
            WINDLASS => 0.003,
            _ => 0.,
        };
        (distance * factor).min(1.)
    }
    /// Hunt skill selected by the actual equipped slot and ammunition.
    pub(crate) fn cast_kind(&self) -> i32 {
        match self.active(HAND) {
            2 | 23 | WINDLASS => match self.active(ARROWS) {
                3 => 3, // ember
                4 => 4, // frost
                5 => 5, // storm
                _ => 0,
            },
            STAFF => 6,
            14 | SICKLE => 2,
            _ => 1,
        }
    }
    pub(crate) fn loose_special(&mut self) {
        let n = self.active(ARROWS);
        if (3..=5).contains(&self.cast_kind()) {
            self.spend_arrows(n, 1);
        }
    }
    pub(crate) fn channeling(&self) -> bool {
        self.wearing(STAFF)
    }
    pub(crate) fn buckler(&self) -> bool {
        self.wearing(6)
    }
    pub(crate) fn reach(&self) -> i32 {
        match self.active(HAND) {
            2 | 23 if self.active(ARROWS) != 0 => 8,
            WINDLASS if self.active(ARROWS) != 0 => 10,
            13 | SICKLE => 3,
            STAFF => 6,
            14 | 16 => 2,
            15 => 4,
            _ => 5,
        }
    }
    pub(crate) fn carries_windlass(&self) -> bool {
        self.active(HAND) == WINDLASS
    }

    pub(crate) fn carries_bow(&self, bow: u8) -> bool {
        matches!(bow, 2 | 23) && self.active(HAND) == bow
    }

    pub(crate) fn quick_bow(&self) -> Option<u8> {
        let hand = self.active(HAND);
        (matches!(hand, 2 | 23) && self.active(ARROWS) != 0).then_some(hand)
    }

    pub(crate) fn bow_draw(&self) -> Option<BowDraw> {
        let bow = self.active(BOWS);
        let n = self.active(ARROWS);
        if bow == 0 || n == 0 {
            return None;
        }
        let pair = bow == WINDLASS && self.ammo[usize::from(n - 3)] >= 2;
        let yew = 115 + u32::from(n - 3) * 25;
        Some(BowDraw {
            shafts: if pair { 2 } else { 1 },
            windlass: bow == WINDLASS,
            power: yew + if pair { 40 } else if bow == 23 { 30 } else { 0 },
            yew,
        })
    }
    pub(crate) fn strike(&mut self, base: u32) -> u32 {
        let scale = match self.active(HAND) {
            1 => 125,
            13 => 150,
            14 => 85,
            15 => 165,
            16 => 190,
            SICKLE => 80,
            STAFF => 130,
            2 | 23 | WINDLASS => self.bow_draw().map_or(100, |draw| {
                self.spend_arrows(self.active(ARROWS), draw.shafts);
                draw.power
            }),
            _ => 100,
        };
        // Multiplicative bonus for all four distinct armor slots. Calculate
        // once before rounding so small paired strikes keep their benefit.
        let bonus = if self.armor_count() == 4 { 110 } else { 100 };
        ((u64::from(base) * u64::from(scale) * bonus / 10_000).min(u64::from(u32::MAX))) as u32
    }
    fn forge(&self, h: &History, n: u8) -> Option<[u8; 4]> {
        let [silver, slag, crystal, amber] = self.stock.map(u16::from);
        let mut s = Stock {
            silver,
            slag,
            crystal,
            amber,
            forge: self.has(20),
        };
        s.craft(h, LATE[usize::from(n - 20)]).then_some([
            s.silver as u8,
            s.slag as u8,
            s.crystal as u8,
            s.amber as u8,
        ])
    }
}

impl VesperWorld {
    pub(crate) fn harvest_relic_stock(&mut self, kind: Blight, contested: bool) {
        let Some(h) = self.wild.history.as_ref() else {
            return;
        };
        if !h.is_native() || self.wild.tools & 1 == 0 || !h.blight().includes(kind) {
            return;
        }
        let choir = h.has(Boss::HollowChoir);
        let saint = h.has(Boss::HoneySaint);
        let both = contested && h.blight() == Blight::Convergence && choir && saint;
        let stock = &mut self.roots.kit.stock;
        let before = *stock;
        if choir && (kind == Blight::Nullbloom || both) {
            stock[2] = (stock[2] + 1).min(5);
        }
        if saint && (kind == Blight::GildedRot || both) {
            stock[3] = (stock[3] + 1).min(5);
        }
        if *stock != before {
            self.roots.active = true;
            self.roots.serial = self.roots.serial.wrapping_add(1);
        }
    }

    fn kit_unlocked(&self, n: u8) -> bool {
        let Some(boss) = trophy(n) else { return true };
        self.continental_key().is_some_and(|key| {
            self.wild
                .history
                .as_ref()
                .is_some_and(|h| h.identity() == crate::wild::identity(key) && h.has(boss))
        })
    }
    fn kit_rock(&self, x: i32, y: i32) -> bool {
        self.editable(x, y)
            && self.natural(x, y) == TILE_STONE
            && self.virgin_mineral(x, y) == CanonicalMaterial::Stone
            && !self
                .world_plan()
                .is_some_and(|p| p.reservation_at(x, self.absolute(y)).is_some())
    }
    // The floor or a single exposed face touching the player's lower body.
    // No search through walls, reservations or player-built stone.
    fn kit_seam(&self, dx: i32) -> Option<(i32, i32, usize)> {
        let col = self.x.floor() as i32;
        let floor = (self.y + 0.72).round() as i32;
        let x = col + dx;
        let y = floor - i32::from(dx != 0);
        let k = &self.roots.kit;
        if !self.is_grounded()
            || !self.reachable(x, y)
            || self.tile(x, y) != TILE_STONE
            || self.tile(col, floor - 1) != TILE_AIR
            || !self.kit_rock(x, y)
            || k.seams.contains(&(x, y))
            || self.edits.contains_key(&(x, y))
            || !self.drift_clear(x, y)
            || !self.mineable_material(x, y)
        {
            return None;
        }
        let i = match self
            .wild
            .history
            .as_ref()?
            .deposit(x, self.absolute(y), false)?
        {
            Mineral::MoonSilver => 0,
            Mineral::Dawnslag => 1,
        };
        (k.stock[i] < 20).then_some((x, y, i))
    }
    fn kit_cut(&mut self, dx: i32) -> bool {
        if self.tool_tier < 2 {
            return false;
        }
        let Some((x, y, i)) = self.kit_seam(dx) else {
            return false;
        };
        if !self.mine_material(x, y) {
            return false;
        }
        self.cancel_mining();
        self.roots.kit.seams.insert((x, y));
        self.roots.kit.stock[i] += 1;
        true
    }
    fn can_bind(&self) -> bool {
        (1..100).contains(&self.roots.hearth.hp)
            && self.inventory[TILE_MOSS as usize] > 0
            && self.inventory[TILE_EARTH as usize] > 0
            && self.is_grounded()
    }
    // Quote a full bench batch before taking anything. The player selects
    // the grade by loading arrows, never through a client-supplied price.
    fn kit_batch(&self) -> Option<u8> {
        let k = &self.roots.kit;
        let grade = k.active(ARROWS);
        if !k.has(12) || grade == 0 || k.ammo[(grade - 3) as usize] > MAX_STACK - 12 {
            return None;
        }
        let [wood, stone, _, _, _, iron, _] = COST[usize::from(grade - 1)];
        (self.roots.timber >= wood * 2
            && self.inventory[TILE_STONE as usize] >= stone * 2
            && self.iron >= iron * 2)
            .then_some(grade)
    }
    fn can_recover_shafts(&self) -> bool {
        let k = &self.roots.kit;
        k.has(12) && k.ammo[0] >= 6 && self.roots.timber < 999
    }
    // reason, have, need. Costs and unlocks are evaluated again at commit.
    fn kit_need(&self, n: u8) -> (i32, i32, i32) {
        let k = &self.roots.kit;
        if bit(n) & ARROWS != 0 {
            if k.ammo[usize::from(n - 3)] > MAX_STACK - 6 {
                return (8, 0, 0);
            }
        } else if k.has(n) {
            return (9, 0, 0);
        }
        if !self.kit_unlocked(n) {
            return (15, 0, 0);
        }
        if matches!(n, 13..=16 | WINDLASS..=LAST) && !k.has(12) {
            return (10, 0, 0);
        }
        if (17..=25).contains(&n) {
            let Some(h) = self
                .wild
                .history
                .as_ref()
                .filter(|h| h.age() == Age::Ascension)
            else {
                return (11, 0, 0);
            };
            if n > 20 && !k.has(20) {
                return (12, 0, 0);
            }
            if n >= 20 {
                if k.forge(h, n).is_some() {
                    return (0, 0, 0);
                }
                // Ask the real forge with sufficient materials to distinguish a
                // missing relic from a short stack, without mutating inventory.
                let mut supply = Stock {
                    silver: 20,
                    slag: 20,
                    crystal: 5,
                    amber: 5,
                    forge: k.has(20),
                };
                let reason = if (n == 22 && !h.blight().includes(Blight::Nullbloom))
                    || (n == 23 && !h.blight().includes(Blight::GildedRot))
                {
                    1
                } else if !supply.craft(h, LATE[usize::from(n - 20)]) {
                    2
                } else {
                    3
                };
                return (13, reason, 0);
            }
            if n >= 18 && k.stock[usize::from(n - 16)] >= 5 {
                return (8, 0, 0);
            }
        }
        let have = [
            self.roots.timber,
            self.inventory[3],
            self.inventory[1],
            self.inventory[4],
            self.copper,
            self.iron,
            i32::from(self.tool_tier),
        ];
        for (i, cost) in field_cost(n).into_iter().enumerate() {
            if have[i] < cost {
                return (i as i32 + 1, have[i], cost);
            }
        }
        if n == 17 {
            return self
                .kit_seam(0)
                .map_or((14, 0, 0), |(_, _, i)| (0, i as i32 + 1, 0));
        }
        (0, 0, 0)
    }
    /// Read once when the pack opens. Each row describes an existing pattern,
    /// including the real recipe gate, rather than duplicating recipes on Android.
    pub(crate) fn kit_index(&self) -> [i32; 28] {
        let k = &self.roots.kit;
        let mut view = [0; 28];
        view[0] = crate::roots::RRT1;
        view[2] = i32::from(k.cursor) + 1;
        for n in 1..=LAST {
            let (mut reason, _, _) = self.kit_need(n);
            if n == 17
                && reason == 14
                && (self.kit_seam(-1).is_some() || self.kit_seam(1).is_some())
            {
                reason = 0;
            }
            let count = if (3..=5).contains(&n) {
                i32::from(k.ammo[usize::from(n - 3)])
            } else {
                i32::from(k.has(n))
            };
            if n >= WINDLASS {
                let carrier = EXTENSION_ROWS[usize::from(n - WINDLASS)];
                // Present, worn, owned, five-bit reason. Hand sibling is
                // already published identically on every hand row.
                let extra = 128 | (i32::from(k.wearing(n)) << 6) | (count << 5) | reason;
                view[2 + usize::from(carrier)] |= extra << 24;
                continue;
            }
            let slot = SLOTS
                .iter()
                .find(|&&s| s & bit(n) != 0)
                .map_or(0, |&s| k.active(s));
            view[2 + usize::from(n)] =
                reason | (count << 8) | (i32::from(k.wearing(n)) << 16) | (i32::from(slot) << 17);
        }
        let mut rev = self.roots.serial.wrapping_mul(0x93731171) ^ self.terrain_epoch as u32;
        for &v in &view[2..] {
            rev = rev.rotate_left(7) ^ (v as u32).wrapping_mul(0x7f4a7c15);
        }
        view[1] = (rev & 0x7fff_ffff) as i32;
        view
    }

    // RRT1 0x3... is a read-only dressing room, outside the HK namespace.
    // Return the same revision as the paused catalogue, never an edit token
    // for a different selection. Strike is sampled on the disposable copy.
    pub(crate) fn kit_preview(&self, page: i32) -> [i32; 28] {
        let mut out = [0; 28];
        if self.terrain_version() < 2 || self.wild.hunt.is_some()
            || self.bell.view.site.is_some() || self.roots.hearth.hp <= 0
            || self.qa_force_reject_edits
        {
            return out;
        }
        let Some(mut k) = self.roots.kit.fitted(page & 0x0fff_ffff) else {
            return out;
        };
        let (_, recovery, heavy) = k.handling();
        out[..15].copy_from_slice(&[
            page, self.kit_index()[1], k.reach(), recovery, i32::from(heavy),
            k.life(), k.armor_count(), k.warning(), i32::from(k.lift()),
            i32::from(k.fireproof()), i32::from(k.buckler()), k.cast_kind(),
            i32::from(k.paired()), k.push(6), k.strike(100) as i32,
        ]);
        out
    }

    pub(crate) fn kit_fit(&mut self, mask: i32) -> bool {
        let k = &mut self.roots.kit;
        let Some(fit) = k.fitted(mask) else { return false };
        if fit.worn == k.worn {
            return false;
        }
        k.worn = fit.worn;
        true
    }

    // Only a single iron-arrow recipe gets the workshop yield. At 49–54
    // arrows the regular six still fit. Bow FLETCH keeps its own pricing.
    fn arrow_yield(&self, n: u8) -> u8 {
        if n == 5 && self.roots.kit.ammo[2] <= MAX_STACK - 12 && self.cindercomb_ready() {
            12
        } else {
            6
        }
    }

    pub(crate) fn kit_frame(&self, p: &mut [i32; 28]) {
        let k = &self.roots.kit;
        let n = k.cursor + 1;
        let (need, have, cost) = self.kit_need(n);
        p[3] = 210;
        p[4] = 211;
        if need == 0 {
            p[5] = 212;
        }
        if k.has(n) && n != 12 && n != 20 {
            p[6] = if k.wearing(n) { 214 } else { 213 };
        }
        p[9] = i32::from_be_bytes(k.stock);
        p[10] = SLOTS
            .iter()
            .find(|&&s| s & bit(n) != 0)
            .map_or(0, |&s| i32::from(k.active(s)));
        p[13] = if need == 0 && self.arrow_yield(n) == 12 { 12 } else { have };
        p[14] = cost;
        p[15] = n.into();
        p[16] = k.owned as i32;
        p[17] = k.worn as i32;
        p[18..21].copy_from_slice(&k.ammo.map(i32::from));
        p[21] = k.active(HAND).into();
        p[22] = k.active(ARROWS).into();
        p[23] = k.armor_count();
        p[24] = self.tool_tier.into();
        p[25] = need;
        p[26] = k.life();
        p[27] = LAST.into();
        match n {
            7 | 12 if k.has(n) => {
                if self.can_bind() {
                    p[5] = BIND;
                }
                if n == 12 && self.can_recover_shafts() {
                    p[6] = RECOVER_SHAFTS;
                }
            }
            2 | 23 | WINDLASS if k.has(n) && self.kit_batch().is_some() => p[5] = FLETCH,
            17 if matches!(need, 0 | 14) => {
                // West and east each use two bits: absent, silver, slag.
                let mut available = if need == 0 { 6 } else { 5 };
                for (dx, verb, shift) in [(-1, FACE_WEST, 0), (1, FACE_EAST, 2)] {
                    if let Some((_, _, i)) = self.kit_seam(dx) {
                        if available > 6 {
                            break;
                        }
                        p[14] |= (i as i32 + 1) << shift;
                        p[available] = verb;
                        available += 1;
                    }
                }
            }
            _ => {}
        }
    }
    pub(crate) fn kit_use(&mut self, v: i32) -> bool {
        let n = self.roots.kit.cursor + 1;
        match v {
            BIND if matches!(n, 7 | 12) && self.roots.kit.has(n) && self.can_bind() => {
                self.inventory[TILE_MOSS as usize] -= 1;
                self.inventory[TILE_EARTH as usize] -= 1;
                self.roots.hearth.hp = (self.roots.hearth.hp + 30).min(100);
            }
            FLETCH if matches!(n, 2 | 23 | WINDLASS) && self.roots.kit.has(n) => {
                let Some(grade) = self.kit_batch() else {
                    return false;
                };
                let [wood, stone, _, _, _, iron, _] = COST[usize::from(grade - 1)];
                self.roots.timber -= wood * 2;
                self.inventory[TILE_STONE as usize] -= stone * 2;
                self.iron -= iron * 2;
                self.roots.kit.ammo[(grade - 3) as usize] += 12;
            }
            FACE_WEST | FACE_EAST if n == 17 => {
                return self.kit_cut(if v == FACE_WEST { -1 } else { 1 })
            }
            RECOVER_SHAFTS if n == 12 && self.can_recover_shafts() => {
                self.roots.kit.spend_arrows(3, 6);
                self.roots.timber += 1;
            }
            230..=257 => self.roots.kit.cursor = (v - 230) as u8,
            210 => self.roots.kit.cursor = (n + LAST - 2) % LAST,
            211 => self.roots.kit.cursor = n % LAST,
            213 | 214 if self.roots.kit.has(n) && n != 12 && n != 20 => {
                let k = &mut self.roots.kit;
                if k.wearing(n) != (v == 214) {
                    return false;
                }
                if v == 214 {
                    k.worn &= !bit(n)
                } else {
                    k.equip(n)
                }
            }
            212 if self.kit_need(n).0 == 0 => {
                if n == 17 {
                    return self.kit_cut(0);
                } else if (20..=25).contains(&n) {
                    let Some(stock) = self
                        .wild
                        .history
                        .as_ref()
                        .and_then(|h| self.roots.kit.forge(h, n))
                    else {
                        return false;
                    };
                    self.roots.kit.stock = stock;
                } else {
                    let [wood, stone, moss, lumen, copper, iron, _] = field_cost(n);
                    let arrows = self.arrow_yield(n);
                    self.roots.timber -= wood;
                    self.inventory[3] -= stone;
                    self.inventory[1] -= moss;
                    self.inventory[4] -= lumen;
                    self.copper -= copper;
                    self.iron -= iron;
                    let k = &mut self.roots.kit;
                    if (3..=5).contains(&n) {
                        k.ammo[usize::from(n - 3)] += arrows;
                        if k.active(ARROWS) == 0 {
                            k.equip(n)
                        }
                    }
                    if matches!(n, 18 | 19) {
                        k.stock[usize::from(n - 16)] += 1
                    }
                }
                self.roots.kit.owned |= bit(n) & PRODUCTS;
            }
            _ => return false,
        }
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn starwell_staff_readout_tracks_live_focus_not_an_inferred_timer() {
        use crate::{genesis::Size, vesper_world::{PLACE_READY, TILE_LUMEN}, worldforge::WorldKey};
        let key = WorldKey { seed: -33, size: Size::Tiny, id: [35; 16] };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        // Isolate the late-game weapon at a known lamp. The journey tests
        // cover walking here, earning both lamps and saving the site.
        w.x = -383.5;
        w.y = 7.279;
        w.step_tick(0., false);
        assert_eq!(w.field_staff_word(), 0);
        w.roots.kit.owned |= bit(STAFF);
        w.roots.kit.equip(STAFF);
        let sample = |w: &VesperWorld| {
            let mut words = [0; 28];
            w.action_report(&mut words);
            assert_eq!(&words[25..], &[0; 3]);
            words[24]
        };
        let plain = 6 << 8;
        let charge = plain | (1 << 13);
        assert_eq!(sample(&w), plain | 120);
        w.inventory[TILE_LUMEN as usize] = 1;
        assert_eq!(w.place(1, 1, -382, 4, TILE_LUMEN), PLACE_READY);
        assert_eq!(sample(&w), charge | 120);
        assert!(w.field_attack(0, -100, false));
        assert_eq!(sample(&w), charge | 60);
        assert_eq!(w.leviathan_stats().0, 3);
        assert!(!w.field_attack(0, -100, false));
        assert_eq!(sample(&w), charge | 60);
        w.step_tick(0., false);
        assert_eq!(sample(&w), charge | 62);
        assert!(w.field_attack(0, -100, true));
        assert_eq!(sample(&w), charge | 2);
        for _ in 0..28 {
            w.step_tick(0., false);
        }
        assert_eq!(sample(&w), charge | 58);
        assert!(!w.field_attack(0, -100, false));
        w.step_tick(0., false);
        assert_eq!(sample(&w), charge | 60);
        assert!(w.field_attack(0, -100, false));
        w.step_tick(0., true);
        assert_eq!(sample(&w), plain | 1);
        w.roots.hearth.hp = 0;
        assert_eq!(sample(&w), 0);
    }

    #[test]
    fn early_relic_stock_requires_the_correct_native_seal_and_stays_bounded() {
        use crate::{cataclysm::Difficulty, genesis::Size, worldforge::WorldKey};
        let key = WorldKey {
            seed: 541,
            size: Size::Tiny,
            id: [26; 16],
        };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        let identity = crate::wild::identity(key);
        let mut h = History::native(identity, Difficulty::Medium, Blight::Convergence);
        w.wild.tools = 1;
        w.wild.history = Some(h.clone());
        let mut kit = Kit::default();
        kit.stock[2] = 1;
        assert!(!kit.valid_for(&w));
        h.defeat(Boss::HollowChoir).unwrap();
        w.wild.history = Some(h.clone());
        assert!(kit.valid_for(&w));
        kit.stock[3] = 1;
        assert!(!kit.valid_for(&w));
        for _ in 0..10 {
            w.harvest_relic_stock(Blight::GildedRot, true);
        }
        assert_eq!(w.roots.kit.stock, [0; 4]);
        for _ in 0..10 {
            w.harvest_relic_stock(Blight::Nullbloom, true);
        }
        assert_eq!(w.roots.kit.stock, [0, 0, 5, 0]);
        let mut legacy = History::new(identity, Difficulty::Medium, Blight::Nullbloom);
        legacy.defeat(Boss::HollowChoir).unwrap();
        w.wild.history = Some(legacy);
        assert!(!w.roots.kit.valid_for(&w));
        h.defeat(Boss::HoneySaint).unwrap();
        w.wild.history = Some(h);
        let revision = w.roots.serial;
        for _ in 0..10 {
            w.harvest_relic_stock(Blight::Nullbloom, true);
        }
        assert_eq!(w.roots.serial, revision.wrapping_add(5));
        assert_eq!(w.roots.kit.stock, [0, 0, 5, 5]);
        assert!(Kit::read(&w.roots.kit.encode()).unwrap().valid_for(&w));
        assert_eq!(w.kit_need(22).0, 11);
        kit.stock[0] = 1;
        kit.seams.insert((1, 2));
        assert!(!Kit::read(&kit.encode()).unwrap().valid_for(&w));
        kit.stock[3] = 6;
        assert!(Kit::read(&kit.encode()).is_err());
    }

    #[test]
    fn convergence_replays_both_relic_patterns_against_one_seam_inventory() {
        use crate::{cataclysm::Difficulty, genesis::Size, worldforge::WorldKey};
        let key = WorldKey {
            seed: 541,
            size: Size::Tiny,
            id: [26; 16],
        };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        let mut history = History::native(
            crate::wild::identity(key),
            Difficulty::Medium,
            Blight::Convergence,
        );
        for boss in Boss::ALL {
            history.defeat(boss).unwrap();
        }
        // Provenance fixture only. Use actual admitted stone coordinates
        // for a full 20 silver / 13 slag purse, then replay all six crafts.
        let mut kit = Kit::default();
        let offset = w.world_plan().unwrap().y_offset;
        'search: for y in (0..512).rev() {
            for x in -160..160 {
                let Some(ore) = history.deposit(x, y, false) else {
                    continue;
                };
                let i = usize::from(ore == Mineral::Dawnslag);
                if kit.stock[i] < [20, 13][i] && w.kit_rock(x, y - offset) {
                    kit.seams.insert((x, y - offset));
                    kit.stock[i] += 1;
                }
                if kit.stock[..2] == [20, 13] {
                    break 'search;
                }
            }
        }
        assert_eq!(kit.seams.len(), 33);
        kit.stock[2..].fill(5);
        w.wild.history = Some(history);
        w.wild.tools = 1;
        w.roots.kit = kit;
        for n in 20..=25 {
            assert!(w.kit_use(229 + n));
            assert!(w.kit_use(212));
            assert!(!w.kit_use(212));
            if matches!(n, 22 | 23) {
                assert!(w.kit_use(213));
            }
            assert!(Kit::read(&w.roots.kit.encode()).unwrap().valid_for(&w));
        }
        let worn = &w.roots.kit;
        assert_eq!(worn.stock, [0; 4]);
        assert!(worn.wearing(22) && worn.wearing(23));
        // Marrow carries the same 30-point improvement over the equipped
        // grade into the field, without asking for a second arrow.
        for (n, base) in [(3, 115), (4, 140), (5, 165)] {
            let mut kit = worn.clone();
            kit.owned |= bit(n);
            kit.ammo[usize::from(n - 3)] = 1;
            kit.equip(n);
            let draw = kit.bow_draw().unwrap();
            assert_eq!(draw.shafts, 1);
            assert!(!draw.windlass);
            assert_eq!(draw.per_shaft(), (base + 30) as f32 / base as f32);
            assert_eq!(kit.strike(100), base + 30);
            assert!(kit.bow_draw().is_none());
        }
    }

    #[test]
    fn melee_arcs_trade_width_for_recovery_and_shields_need_a_free_hand() {
        let mut k = Kit::default();
        k.equip(6);
        k.equip(1);
        let thrust = k.handling();
        assert!(k.buckler());
        k.equip(13);
        let sweep = k.handling();
        assert!(sweep.0 < thrust.0 && k.buckler());
        k.equip(14);
        assert!(k.handling().1 < sweep.1 && !k.buckler());
        k.equip(16);
        let smash = k.handling();
        assert!(smash.0 < sweep.0 && smash.1 > thrust.1 && smash.2);
        k.equip(WINDLASS);
        assert!(!k.handling().2);
    }

    #[test]
    fn windlass_uses_two_arrows_then_fires_a_single_without_underflow() {
        for (grade, damage) in [(3, 155), (4, 180), (5, 205)] {
            let mut k = Kit {
                owned: bit(12) | bit(WINDLASS) | bit(grade),
                ..Kit::default()
            };
            k.ammo[usize::from(grade - 3)] = 3;
            k.equip(grade);
            k.equip(WINDLASS);
            assert_eq!(k.reach(), 10);
            assert!(k.handling().2);
            let bolt = k.loft(36.);
            k.equip(2);
            assert!(bolt > 0. && k.loft(36.) > bolt);
            k.equip(WINDLASS);
            assert_eq!(k.strike(100), damage);
            assert_eq!(k.ammo[usize::from(grade - 3)], 1);
            let mut k = Kit::read(&k.encode()).unwrap();
            assert_eq!(k.strike(100), damage - 40);
            assert_eq!(k.active(ARROWS), 0);
            assert_eq!(k.loft(36.), 0.);
            assert_eq!(k.reach(), 5);
            assert_eq!(k.strike(100), 100);
            assert_eq!(Kit::read(&k.encode()).unwrap(), k);
        }
    }

    #[test]
    fn relics_trade_follow_up_and_buckler_for_guard_and_bracing() {
        let mut k = Kit {
            owned: bit(12) | bit(SICKLE) | bit(STAFF) | bit(6) | bit(9),
            ..Kit::default()
        };
        k.equip(SICKLE);
        k.equip(6);
        assert!(k.paired() && k.wearing(6));
        assert_eq!(
            (k.reach(), k.strike(100), k.warning(), k.push(4)),
            (3, 80, 0, 4)
        );
        k.equip(STAFF);
        assert!(!k.paired() && !k.wearing(6));
        assert_eq!(
            (k.reach(), k.strike(100), k.warning(), k.push(4)),
            (6, 130, 1, 3)
        );
        k.equip(9);
        assert_eq!((k.push(4), k.push(1)), (1, 0));
        assert_eq!(Kit::read(&k.encode()).unwrap(), k);
        k.worn |= bit(6);
        assert!(Kit::read(&k.encode()).is_err());
        k.worn &= !bit(6);
        k.owned &= !bit(12);
        assert!(Kit::read(&k.encode()).is_err());
    }

    #[test]
    fn last_shot_clears_the_stack_and_reverts_to_hand_reach() {
        let mut k = Kit {
            owned: bit(2) | ARROWS,
            worn: bit(2),
            ammo: [1, 1, 1],
            ..Kit::default()
        };
        for (n, damage) in [(3, 115), (4, 140), (5, 165)] {
            k.equip(n);
            assert_eq!(k.reach(), 8);
            assert_eq!(k.strike(100), damage);
            assert!(!k.has(n));
            assert_eq!(k.reach(), 5);
            assert_eq!(k.strike(100), 100);
            assert_eq!(Kit::read(&k.encode()).unwrap(), k);
        }
    }

    #[test]
    fn bonus_needs_four_distinct_armor_slots() {
        let mut k = Kit::default();
        for id in [1, 7, 8, 9] {
            k.equip(id);
        }
        assert_eq!(k.strike(100), 125);
        k.equip(10);
        assert_eq!(k.strike(100), 137);
        k.equip(22);
        assert_eq!(k.armor_count(), 4);
        assert_eq!(k.strike(100), 137);
        k.worn &= !bit(7);
        assert_eq!(k.strike(100), 125);
    }
    #[test]
    fn armor_slots_and_combat_profiles() {
        let mut k = Kit::default();
        for (id, reach, damage) in [
            (1, 5, 125),
            (13, 3, 150),
            (14, 2, 85),
            (15, 4, 165),
            (16, 2, 190),
        ] {
            k.equip(id);
            assert_eq!(k.reach(), reach);
            assert_eq!(k.paired(), id == 14);
            assert_eq!(k.strike(100), damage);
        }
        for id in [6, 7, 8, 9, 10, 11] {
            k.equip(id);
        }
        assert_eq!(k.active(HAND), 0);
        assert_eq!((k.life(), k.lift(), k.warning(), k.push(6)), (3, 12, 1, 3));
        for id in [21, 22, 24] {
            k.equip(id);
        }
        assert_eq!((k.life(), k.lift(), k.warning()), (4, 37, 2));
        k.equip(25);
        assert!(k.fireproof());
        assert_eq!(k.warning(), 0);
    }
}
