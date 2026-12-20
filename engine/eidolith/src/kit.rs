//! Field recipes and worn equipment. The UI requests a verb on an RRT1 snapshot.
//! Slots are exclusive and stacks are finite. No operation accepts a client price.
use crate::{
    cataclysm::{
        encounters::{Craft, Stock},
        Age, History, Mineral,
    },
    materials::CanonicalMaterial,
    vesper_world::*,
};
use std::collections::BTreeSet;

const LAST: u8 = 25;
const fn bit(n: u8) -> u32 {
    1 << (n - 1)
}
const HAND: u32 = bit(1) | bit(2) | bit(13) | bit(14) | bit(15) | bit(16) | bit(23);
const BOTH: u32 = HAND & !(bit(1) | bit(13));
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
            || (13..=16).any(|n| k.has(n)) && !k.has(12)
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
        if self.seams.is_empty() && self.stock == [0; 4] && !self.has(20) {
            return true;
        }
        let Some(key) = w.continental_key() else {
            return false;
        };
        let Some(h) = w.wild.history.as_ref() else {
            return false;
        };
        if h.identity() != crate::wild::identity(key) || h.age() != Age::Ascension {
            return false;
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
    fn wearing(&self, n: u8) -> bool {
        self.worn & bit(n) != 0
    }
    fn has(&self, n: u8) -> bool {
        self.owned & bit(n) != 0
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
    pub(crate) fn life(&self) -> i32 {
        i32::from(self.wearing(6))
            + i32::from(self.wearing(7))
            + i32::from(self.wearing(8))
            + 2 * i32::from(self.wearing(22))
    }
    pub(crate) fn warning(&self) -> i32 {
        i32::from(self.wearing(11)) + 2 * i32::from(self.wearing(24))
    }
    pub(crate) fn lift(&self) -> u8 {
        12 * u8::from(self.wearing(10)) + 25 * u8::from(self.wearing(21))
    }
    pub(crate) fn push(&self, n: i32) -> i32 {
        if self.wearing(9) {
            n / 2
        } else {
            n
        }
    }
    pub(crate) fn fireproof(&self) -> bool {
        self.wearing(25)
    }
    pub(crate) fn paired(&self) -> bool {
        self.wearing(14)
    }
    pub(crate) fn reach(&self) -> i32 {
        match self.active(HAND) {
            2 | 23 if self.active(ARROWS) != 0 => 8,
            13 => 3,
            14 | 16 => 2,
            15 => 4,
            _ => 5,
        }
    }
    pub(crate) fn strike(&mut self, base: u32) -> u32 {
        let scale = match self.active(HAND) {
            1 => 125,
            13 => 150,
            14 => 85,
            15 => 165,
            16 => 190,
            bow @ (2 | 23) if self.active(ARROWS) != 0 => {
                let n = self.active(ARROWS);
                let a = &mut self.ammo[(n - 3) as usize];
                *a -= 1;
                if *a == 0 {
                    self.owned &= !bit(n);
                    self.worn &= !bit(n);
                }
                115 + u32::from(n - 3) * 25 + if bow == 23 { 30 } else { 0 }
            }
            _ => 100,
        };
        base * scale / 100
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
    fn kit_rock(&self, x: i32, y: i32) -> bool {
        self.editable(x, y)
            && self.natural(x, y) == TILE_STONE
            && self.virgin_mineral(x, y) == CanonicalMaterial::Stone
            && !self
                .world_plan()
                .is_some_and(|p| p.reservation_at(x, self.absolute(y)).is_some())
    }
    // Only work the exposed floor beneath the player. No search through walls.
    fn kit_seam(&self) -> Option<(i32, i32, usize)> {
        let x = self.x.floor() as i32;
        let y = (self.y + 0.72).round() as i32;
        let k = &self.roots.kit;
        if !self.is_grounded()
            || !self.reachable(x, y)
            || self.tile(x, y) != TILE_STONE
            || self.tile(x, y - 1) != TILE_AIR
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
        if (13..=16).contains(&n) && !k.has(12) {
            return (10, 0, 0);
        }
        if n >= 17 {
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
                return (if k.forge(h, n).is_some() { 0 } else { 13 }, 0, 0);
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
        for (i, cost) in COST[usize::from(n - 1)].iter().copied().enumerate() {
            if have[i] < cost {
                return (i as i32 + 1, have[i], cost);
            }
        }
        if n == 17 {
            return self
                .kit_seam()
                .map_or((14, 0, 0), |(_, _, i)| (0, i as i32 + 1, 0));
        }
        (0, 0, 0)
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
        p[13] = have;
        p[14] = cost;
        p[15] = n.into();
        p[16] = k.owned as i32;
        p[17] = k.worn as i32;
        p[18..21].copy_from_slice(&k.ammo.map(i32::from));
        p[21] = k.active(HAND).into();
        p[22] = k.active(ARROWS).into();
        p[23] = (k.worn & (bit(7) | bit(8) | bit(9) | bit(10) | bit(22))).count_ones() as i32;
        p[24] = self.tool_tier.into();
        p[25] = need;
        p[26] = k.life();
        p[27] = LAST.into();
    }
    pub(crate) fn kit_use(&mut self, v: i32) -> bool {
        let n = self.roots.kit.cursor + 1;
        match v {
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
                    let Some((x, y, i)) = self.kit_seam() else {
                        return false;
                    };
                    if !self.mine_material(x, y) {
                        return false;
                    }
                    self.cancel_mining();
                    self.roots.kit.seams.insert((x, y));
                    self.roots.kit.stock[i] += 1;
                } else if n >= 20 {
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
                    let [wood, stone, moss, lumen, copper, iron, _] = COST[usize::from(n - 1)];
                    self.roots.timber -= wood;
                    self.inventory[3] -= stone;
                    self.inventory[1] -= moss;
                    self.inventory[4] -= lumen;
                    self.copper -= copper;
                    self.iron -= iron;
                    let k = &mut self.roots.kit;
                    if (3..=5).contains(&n) {
                        k.ammo[usize::from(n - 3)] += 6;
                        if k.active(ARROWS) == 0 {
                            k.equip(n)
                        }
                    }
                    if n >= 18 {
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
