//! World-local trader and recovery ledger. All quantities live in the same
//! outer transaction as the tiles, the player and the ordinary six-slot stock.
use crate::genesis::Matter;
use crate::wild::brood::Family;
use crate::vesper_world::{VesperWorld, MAX_EDITS, TILE_AIR, TILE_BEDROCK, TILE_EARTH, TILE_LUMEN};

mod kiln;
mod market;
pub(crate) mod vault;
mod shore;
pub(crate) mod wayfire;
mod stall;

const SLOT: i32 = MAX_EDITS as i32;
const WOOD: i32 = 999;
const MAX_PACKS: usize = 1024;
const MAX_HEARTH_BYTES: usize = 79 + 44 * MAX_PACKS + wayfire::Lights::MAX + vault::Ledger::MAX + Family::MAX_BYTES;
const _: () = assert!(MAX_HEARTH_BYTES <= 65_536); // RRT1 length limit
const MAX_COINS: i64 = (i32::MAX as i64 + 1) * 1_000_000 - 1;
const STOCK: i32 = 32;
const RETURN: i32 = 160;
const SUCCESSOR: i32 = 168;
const ALL: i32 = 161;
const MONEY: i32 = 162;
const SELL: i32 = 163;
const LIGHT: i32 = 164;
const SOIL: i32 = 165;
const BULK: i32 = 166;
const RESCUE: i32 = 167;
const RESCUE_COST: i64 = 150;
const WICK: i32 = 176;
// Below the minimum buy price (2 x 25C), even with a stocked household.
const WICK_ORDER: i64 = 44;
type Point = (i32, i32);

#[derive(Clone, Debug, PartialEq, Eq)]
struct Pack {
    death: u64,
    at: Point,
    copper: i64,
    wood: i32,
    tiles: [i32; 4],
}
impl Pack {
    fn empty(&self) -> bool {
        self.copper == 0 && self.wood == 0 && self.tiles == [0; 4]
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Hearth {
    pub hp: i32,
    pub coins: i64,
    // One active Surveyor per save. An enclosing VPC1 key scopes all deaths.
    owner: [u8; 16],
    // Never cleared on succession. A nonzero death serial permanently
    // retires this UUID. All subsequent deaths belong to the Surveyor.
    oath: Option<[u8; 16]>,
    home: Option<Point>,
    serial: u64,
    grace: u8,
    lamps: i32,
    earth: i32,
    packs: Vec<Pack>,
    lights: wayfire::Lights,
    vaults: vault::Ledger,
    pub(crate) family: Option<Family>,
    line: Option<shore::Line>,
}

impl Default for Hearth {
    fn default() -> Self {
        Self {
            hp: 100,
            coins: 0,
            owner: [0; 16],
            oath: None,
            home: None,
            serial: 0,
            grace: 0,
            lamps: STOCK,
            earth: STOCK,
            packs: Vec::new(),
            lights: Default::default(),
            vaults: Default::default(),
            family: None,
            line: None,
        }
    }
}

fn denominations(value: i64) -> [i32; 4] {
    [
        (value / 1_000_000) as i32,
        (value / 10_000 % 100) as i32,
        (value / 100 % 100) as i32,
        (value % 100) as i32,
    ]
}

impl Hearth {
    pub fn encode(&self) -> Vec<u8> {
        if *self == Self::default() {
            return Vec::new();
        }
        let mut b = Vec::with_capacity(64 + self.packs.len() * 44);
        if let Some(family) = self.family { family.write(&mut b); }
        self.lights.write(&mut b);
        self.vaults.write(&mut b);
        b.extend(if self.oath.is_some() {
            b"HRT2"
        } else {
            b"HRT1"
        });
        b.extend(self.owner);
        let (x, y) = self.home.unwrap_or((i32::MIN, i32::MIN));
        for n in [x, y, self.hp, self.lamps, self.earth] {
            b.extend(n.to_be_bytes());
        }
        b.extend(self.coins.to_be_bytes());
        b.extend(self.serial.to_be_bytes());
        b.push(self.grace);
        b.extend((self.packs.len() as u16).to_be_bytes());
        for p in &self.packs {
            b.extend(p.death.to_be_bytes());
            b.extend(p.at.0.to_be_bytes());
            b.extend(p.at.1.to_be_bytes());
            b.extend(p.copper.to_be_bytes());
            b.extend(p.wood.to_be_bytes());
            for t in p.tiles {
                b.extend(t.to_be_bytes());
            }
        }
        if let Some(hero) = self.oath {
            b.extend(b"OAT1");
            b.extend(hero);
        }
        b
    }

    pub fn decode(b: &[u8]) -> Result<Self, &'static str> {
        Self::decode_for(b,None,64)
    }
    pub(crate) fn decode_for(mut b: &[u8],half_width:Option<i32>,spacing:i32) -> Result<Self, &'static str> {
        const BAD: &str = "invalid hearth";
        if b.is_empty() {
            return Ok(Self::default());
        }
        // Fixed-width records. Check every length before allocation or indexing.
        if b.len() > MAX_HEARTH_BYTES { return Err(BAD) }
        let family = Family::read(&mut b, half_width)?;
        let lights = wayfire::Lights::read(&mut b,half_width.map(|x|x/spacing))?;
        let vaults = vault::Ledger::read(&mut b, half_width)?;
        if b.len() < 59 || b.len() > 79 + 44 * MAX_PACKS {
            return Err(BAD);
        }
        let oath = match &b[..4] {
            b"HRT1" => None,
            b"HRT2" if b.len() >= 79 => {
                let (body, tail) = b.split_at(b.len() - 20);
                if &tail[..4] != b"OAT1" {
                    return Err(BAD);
                }
                b = body;
                Some(<[u8; 16]>::try_from(&tail[4..]).unwrap())
            }
            _ => return Err(BAD),
        };
        b = &b[4..];
        fn take<const N: usize>(b: &mut &[u8]) -> [u8; N] {
            let (head, tail) = b.split_at(N);
            *b = tail;
            head.try_into().expect("fixed-width hearth record")
        }
        fn int(b: &mut &[u8]) -> i32 {
            i32::from_be_bytes(take(b))
        }
        let owner = take(&mut b);
        let home = match (int(&mut b), int(&mut b)) {
            (i32::MIN, i32::MIN) => None,
            (x, y) if half_width.map_or_else(||x.abs_diff(0)<=48,|half|(-half..half).contains(&x)) && y.abs_diff(0) <= 4096 => Some((x, y)),
            _ => return Err(BAD),
        };
        let hp = int(&mut b);
        let lamps = int(&mut b);
        let earth = int(&mut b);
        let coins = i64::from_be_bytes(take(&mut b));
        let serial = u64::from_be_bytes(take(&mut b));
        let grace = take::<1>(&mut b)[0];
        let n = u16::from_be_bytes(take(&mut b)) as usize;
        if n > MAX_PACKS
            || b.len() != 44 * n
            || oath.is_some_and(|id| {
                id == [0; 16]
                    || id == owner
                    || owner == [0; 16]
                    || home.is_none()
                    || serial == 0 && grace != 0
            })
            || !(0..=100).contains(&hp)
            || !(0..=MAX_COINS).contains(&coins)
            || !(0..=STOCK).contains(&lamps)
            || !(0..=STOCK).contains(&earth)
            || grace > 120
            || (hp == 0 && (coins != 0 || grace != 0 || serial == 0))
            || (home.is_none() && (owner != [0; 16] || n > 0 || serial > 0))
        {
            return Err(BAD);
        }
        if home.is_none() && (family.is_some() || lights != wayfire::Lights::default() || vaults != vault::Ledger::default()) {
            return Err(BAD);
        }
        let mut packs = Vec::with_capacity(n);
        let mut prev = 0;
        for _ in 0..n {
            let p = Pack {
                death: u64::from_be_bytes(take(&mut b)),
                at: (int(&mut b), int(&mut b)),
                copper: i64::from_be_bytes(take(&mut b)),
                wood: int(&mut b),
                tiles: std::array::from_fn(|_| int(&mut b)),
            };
            if p.death <= prev
                || p.death > serial
                || p.at.0.abs_diff(0) >= 1_000_000
                || p.at.1.abs_diff(0) > 4096
                || !(0..=MAX_COINS).contains(&p.copper)
                || !(0..=WOOD).contains(&p.wood)
                || p.tiles.iter().any(|t| !(0..=SLOT).contains(t))
                || p.empty()
            {
                return Err(BAD);
            }
            prev = p.death;
            packs.push(p);
        }
        Ok(Self {
            hp,
            coins,
            owner,
            oath,
            home,
            serial,
            grace,
            lamps,
            earth,
            packs,
            lights,
            vaults,
            family,
            line: None,
        })
    }
}

impl VesperWorld {
    /// Only an explicit new expedition may bind a Hero. Difficulty
    /// and the Sundering cannot turn an existing Hero into a mortal.
    pub fn begin_oath(key: crate::worldforge::WorldKey, hero: [u8; 16], sid: u64) -> Option<Self> {
        Self::begin_oath_versioned(key,hero,2,sid)
    }
    pub fn begin_oath_versioned(key:crate::worldforge::WorldKey,hero:[u8;16],profile:u16,sid:u64)->Option<Self>{
        // The hearth and its retirement ledger require Deep Country or later.
        // Let the same versioned factory as ordinary creation decide which
        // terrain revisions exist. A second whitelist stranded modern saves.
        if profile < crate::worldforge::world_plan::TERRAIN_PROFILE_VERSION_DEEP_COUNTRY
            || hero == [0; 16] || hero == key.id || sid == 0
        {
            return None;
        }
        let w = Self::begin_continental_versioned(key,profile,sid)?;
        w.bind_initial_oath(hero)
    }
    pub fn begin_forged_oath(key:crate::worldforge::WorldKey,hero:[u8;16],sid:u64,config:crate::worldforge::watershed::ForgeConfig)->Option<Self>{
        if hero==[0;16] || hero==key.id || sid==0{return None}
        Self::begin_forged(key,sid,config)?.bind_initial_oath(hero)
    }
    fn bind_initial_oath(mut self, hero:[u8;16])->Option<Self>{
        let w=&mut self;
        w.hearth_anchor();
        w.roots.hearth.oath = Some(hero);
        w.roots.active = true;
        Some(self)
    }
    pub(crate) fn oath_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        let h = &self.roots.hearth;
        p[0] = 0x4f415431;
        if let Some(hero) = h.oath {
            p[1] = if h.serial == 0 {
                1
            } else if self.awaiting_surveyor() {
                2
            } else {
                3
            };
            for (i, word) in hero
                .chunks_exact(4)
                .chain(h.owner.chunks_exact(4))
                .enumerate()
            {
                p[2 + i] = i32::from_be_bytes(word.try_into().unwrap());
            }
        }
        p
    }
    fn awaiting_surveyor(&self) -> bool {
        use crate::cataclysm::{Death, Difficulty, HeroRule, History};
        let h = &self.roots.hearth;
        if h.hp != 0 || h.serial != 1 || h.oath.is_none() {
            return false;
        }
        let level = self
            .wild
            .history
            .as_ref()
            .map_or(Difficulty::Medium, History::difficulty);
        level
            .tuning()
            .death(HeroRule::PermanentDeath, h.coins as u64)
            == Death::RetireHero
    }
    fn hearth_owner(&self) -> [u8; 16] {
        self.continental_key().map_or([0; 16], |k| k.id)
    }
    pub fn hearth_anchor(&mut self) {
        if self.roots.hearth.home.is_some() {
            return;
        }
        let x = if let Some(p) = self.world_plan().filter(|p|p.watershed.is_some()) {
            p.spawn_x
        } else if self.clock_ticks == 0 && self.x.abs() < 49. {
            self.x.floor() as i32
        } else if let Some(key) = self.continental_key() {
            // An unextended save may have moved since first spawn. Use the
            // original generator search on a fresh, unedited view.
            Self::begin_continental_versioned(key, self.terrain_version(), 1)
                .map_or(0, |w| w.x.floor() as i32)
        } else {
            0
        };
        self.roots.hearth.home = Some((x, self.surface(x)));
        self.roots.hearth.owner = self.hearth_owner();
    }
    pub fn hearth_valid(&self) -> bool {
        let h = &self.roots.hearth;
        if h.vaults != vault::Ledger::default()
            && self.world_plan().and_then(|p| p.watershed.as_ref()?.atlas.as_ref()).is_none()
        {
            return false;
        }
        if h.oath.is_some()
            && (self.terrain_version() < 2 || !self.roots.active || h.home.is_none())
        {
            return false;
        }
        if let Some((x, y)) = h.home {
            if h.owner != self.hearth_owner() || self.surface(x) != y {
                return false;
            }
        }
        if h.hp == 0 && (self.roots.timber != 0 || self.inventory[1..5] != [0; 4]) {
            return false;
        }
        h.packs.iter().all(|p| {
            if self.continental_key().is_some() {
                self.continental_cell(p.at.0, p.at.1).is_some()
            } else {
                (-96..=127).contains(&p.at.1)
            }
        })
    }

    pub(crate) fn designated_home(&self) -> Option<Point> {
        self.roots.hearth.home
    }
    pub(crate) fn home(&self) -> Point {
        self.designated_home().unwrap_or_else(|| (0, self.surface(0)))
    }
    // Only Deep Country has an immutable independent spawn in its world
    // plan. Keep old Continental anchors and all trader locations fixed.
    pub(crate) fn original_bank(&self) -> Point {
        self.world_plan().map_or_else(
            || self.home(),
            |plan| (plan.spawn_x, self.surface(plan.spawn_x)),
        )
    }
    pub(crate) fn choose_bank(&mut self, point: Point) {
        self.hearth_anchor();
        self.roots.hearth.home = Some(point);
    }

    fn dry_air(&self, x: i32, y: i32) -> bool {
        self.tile(x, y) == TILE_AIR
            && !self
                .continental_cell(x, y)
                .is_some_and(|c| matches!(c.matter, Matter::Water | Matter::Lava))
    }
    pub(crate) fn hearth_stand(&self, x: i32, y: i32) -> bool {
        !matches!(self.tile(x, y), TILE_AIR | TILE_BEDROCK)
            && self.dry_air(x, y - 1)
            && self.dry_air(x, y - 2)
    }
    fn hearth_safe(&self, x: i32, y: i32) -> bool {
        self.hearth_stand(x, y)
            && self.dry_air(x, y - 3)
            && [-1, 1].iter().any(|d| self.hearth_stand(x + d, y))
    }
    // Preserve every player edit. Search outward from the stored elevation,
    // then test increasingly distant natural ledges. Failure leaves HP at 0.
    fn hearth_return(&self) -> Option<Point> {
        let (hx, hy) = self.original_bank();
        let (x, y) = self.home();
        if (x, y) != (hx, hy) && self.cabin_ready(x, y) {
            return Some((x, y));
        }
        for r in 0i32..=16 {
            for dx in -r..=r {
                let dy = r - dx.abs();
                for y in [hy - dy, hy + dy] {
                    if self.hearth_safe(hx + dx, y) {
                        return Some((hx + dx, y));
                    }
                }
            }
        }
        for d in 1..=512 {
            for x in [hx - d, hx + d] {
                let y = self.surface(x);
                if self.hearth_safe(x, y) {
                    return Some((x, y));
                }
            }
        }
        None
    }
    fn market(&self) -> Option<Point> {
        let (hx, hy) = self.original_bank();
        for dx in [0, -1, 1, -2, 2] {
            for dy in [0, -1, 1] {
                if self.hearth_stand(hx + dx, hy + dy) {
                    return Some((hx + dx, hy + dy));
                }
            }
        }
        None
    }
    // Only an opening on the same side of a wall is interactive.
    fn hearth_reach(&self, to: Point) -> bool {
        self.hearth_reach_from((self.x, self.y), to)
    }
    fn hearth_reach_from(&self, (sx, sy): (f64, f64), (x, y): Point) -> bool {
        let dx = f64::from(x) + 0.5 - sx;
        let dy = f64::from(y) + 0.5 - sy;
        dx * dx + dy * dy <= 8.
            && (1..=10).all(|i| {
                let t = f64::from(i) * 0.1;
                self.tile(
                    (sx + dx * t).floor() as i32,
                    (sy + dy * t).floor() as i32,
                ) == TILE_AIR
            })
    }
    fn marker(&self, (x, y): Point) -> Point {
        // Prefer the upper accessible lip of a fallen column. The immutable
        // death position stays in the pack even if sand moves again.
        // Fatal Drift lenses are shallow and leave an approach shaft at the
        // adjoining column. Attach the sling at that shaft's accessible rim,
        // retaining the exact point below for future excavation.
        let top = self.surface(x);
        if (top + 1..=top + 8).contains(&y) && (0..=2).any(|i| self.tile(x, y - i) == TILE_EARTH) {
            for edge in [x, x - 1, x + 1] {
                let lip = self.surface(edge);
                if self.hearth_stand(edge, lip) {
                    return (edge, lip - 1);
                }
            }
        }
        if self.tile(x, y) == TILE_AIR && self.tile(x, y - 1) != TILE_EARTH {
            return (x, y);
        }
        for dy in 1..=16 {
            if self.tile(x, y - dy) == TILE_AIR && self.tile(x, y - dy - 1) == TILE_AIR {
                return (x, y - dy);
            }
        }
        (x, y)
    }
    fn nearest_pack(&self) -> Option<(usize, Point, bool)> {
        let h = &self.roots.hearth;
        h.packs
            .iter()
            .enumerate()
            .map(|(i, p)| {
                let m = self.marker(p.at);
                (i, m, self.hearth_reach(m))
            })
            .min_by_key(|(i, (x, y), near)| {
                let d = (self.x.floor() as i32).abs_diff(*x) + (self.y.floor() as i32).abs_diff(*y);
                let bag = &h.packs[*i];
                let room = bag.copper > 0 && h.coins < MAX_COINS
                    || bag.wood > 0 && self.roots.timber < WOOD
                    || bag
                        .tiles
                        .iter()
                        .enumerate()
                        .any(|(i, n)| *n > 0 && self.inventory[i + 1] < SLOT);
                (!*near, !room, d, bag.death)
            })
    }
    pub fn hearth_tick(&mut self) {
        self.cancel_line_if_needed();
        let h = &mut self.roots.hearth;
        h.grace = h.grace.saturating_sub(1);
    }
    pub fn hearth_damage(&mut self, amount: i32) {
        if amount <= 0 {
            return;
        }
        self.hearth_anchor();
        self.roots.active = true;
        let at = (self.x.floor() as i32, self.y.floor() as i32);
        let h = &mut self.roots.hearth;
        if h.hp == 0 || h.grace > 0 {
            return;
        }
        if h.hp > amount {
            h.hp -= amount;
            return;
        }
        // Fail closed at the storage limit. Never overwrite a previous death.
        let Some(death) = h.serial.checked_add(1) else {
            return;
        };
        let p = Pack {
            death,
            at,
            copper: h.coins,
            wood: self.roots.timber,
            tiles: std::array::from_fn(|i| self.inventory[i + 1]),
        };
        if !p.empty() {
            if h.packs.len() >= MAX_PACKS {
                return;
            }
            h.packs.push(p);
        }
        h.serial = death;
        h.hp = 0;
        h.line = None;
        self.wild.action.dodge = Default::default();
        h.coins = 0;
        self.roots.timber = 0;
        self.inventory[1..5].fill(0);
        self.vy = 0.;
        self.jump_held = false;
        self.lift_ticks = 0;
        self.winding = false;
        self.bell = Default::default();
        self.wild.hunt = None;
        self.cancel_mining();
    }
    pub fn hearth_frame(&self, p: &mut [i32; 28]) {
        let h = &self.roots.hearth;
        p[3..7].fill(0);
        p[13] = h.packs.len() as i32;
        p[9] = h.earth;
        p[10] = SLOT - self.inventory[TILE_EARTH as usize];
        p[14] = SLOT - self.inventory[TILE_LUMEN as usize];
        p[15..28].fill(0);
        p[15..19].copy_from_slice(&denominations(h.coins));
        let resident = self.occupied_stall();
        let home = resident.is_some() || self.at_home_stall();
        let market = if home { Some(self.stall_position()) } else { self.market() };
        let (x, y) = market.unwrap_or_else(|| self.original_bank());
        p[19] = x;
        p[20] = y;
        p[26] = h.lamps;
        let near = market.is_some() && self.hearth_reach((x, y - 1)) && self.is_grounded();
        p[27] = i32::from(near)
            | (i32::from(home) * 128)
            | (i32::from(h.grace > 0) * 4)
            | (i32::from(market.is_none()) * 8)
            | (i32::from(h.packs.len() == MAX_PACKS) * 32);
        // Market and commissioned work share the same live occupancy.
        let stall = resident.filter(|_| near && h.hp > 0).unwrap_or_default();
        p[27] |= stall.flags();
        let mut choices = [0; 4];
        let mut n = 0;
        let mut offer = |v| {
            if n < 4 {
                choices[n] = v;
                n += 1;
            }
        };
        if let Some((idx, m, close)) = self.nearest_pack() {
            let bag = &h.packs[idx];
            p[21] = m.0;
            p[22] = m.1;
            p[23] = bag.wood;
            p[24] = bag.copper.min(i32::MAX as i64) as i32;
            p[25] = bag.tiles.iter().sum();
            if close && h.hp > 0 {
                p[27] |= 2;
                let cash = bag.copper > 0 && h.coins < MAX_COINS;
                let goods = (bag.wood > 0 && self.roots.timber < WOOD)
                    || bag
                        .tiles
                        .iter()
                        .enumerate()
                        .any(|(i, n)| *n > 0 && self.inventory[i + 1] < SLOT);
                if cash || goods {
                    offer(ALL)
                }
                if cash && goods {
                    offer(MONEY)
                }
            }
        }
        if h.hp == 0 {
            let retired = self.awaiting_surveyor();
            if retired {
                p[27] |= 64;
            }
            if self.hearth_return().is_some() {
                offer(if retired { SUCCESSOR } else { RETURN })
            } else {
                p[27] |= 16
            }
        } else {
            self.bank_offers(&mut p[27], &mut offer);
        }
        if h.hp > 0 && near {
            if self.roots.timber > 0 && h.coins <= MAX_COINS - stall.log() {
                offer(SELL)
            }
            if h.coins >= stall.lamp()
                && (stall.supplied() || h.lamps > 0)
                && self.inventory[TILE_LUMEN as usize] < SLOT
            {
                offer(LIGHT)
            }
            if h.coins >= stall.soil()
                && (stall.supplied() || h.earth > 0)
                && self.inventory[TILE_EARTH as usize] <= SLOT - 2
            {
                offer(SOIL)
            }
            let value = i64::from(self.roots.timber) * stall.log();
            if self.roots.timber >= 2 && h.coins <= MAX_COINS - value {
                offer(BULK)
            }
            if self.roots.timber == 0 && h.coins >= RESCUE_COST {
                offer(RESCUE)
            }
        }
        // Wick takes pairs for the bank. A single log sale stays available
        // when the optional bulk shortcut gives way to the glass order.
        if stall.wick()
            && self.inventory[TILE_LUMEN as usize] >= 2
            && h.coins <= MAX_COINS - WICK_ORDER
        {
            if let Some(i) = choices
                .iter()
                .position(|&v| v == 0)
                .or_else(|| choices.iter().position(|&v| v == BULK))
            {
                choices[i] = WICK;
            }
        }
        p[3..7].copy_from_slice(&choices);
    }
    // The outer Roots request already checks the session and published revision.
    // Recompute all local constraints before touching either side of the receipt.
    pub fn hearth_use(&mut self, v: i32) -> bool {
        let mut p = [0; 28];
        self.hearth_frame(&mut p);
        if v == 0 || !p[3..7].contains(&v) || self.qa_force_reject_edits {
            return false;
        }
        let stall = stall::Stall::from_flags(p[27]);
        self.hearth_anchor();
        match v {
            shore::CAST..=shore::DREDGE => return self.serve(v, stall.healing(), p[27]),
            RETURN | SUCCESSOR => {
                let Some((x, y)) = self.hearth_return() else {
                    return false;
                };
                self.x = f64::from(x) + 0.5;
                self.y = f64::from(y) - 0.721;
                self.vy = 0.;
                self.jump_held = false;
                self.grounded_last_tick = true;
                self.roots.hearth.hp = 100;
                self.roots.hearth.grace = 120;
            }
            ALL | MONEY => {
                let Some((idx, _, true)) = self.nearest_pack() else {
                    return false;
                };
                let h = &mut self.roots.hearth;
                let bag = &mut h.packs[idx];
                let moved = bag.copper.min(MAX_COINS - h.coins);
                bag.copper -= moved;
                h.coins += moved;
                if v == ALL {
                    let wood = bag.wood.min(WOOD - self.roots.timber);
                    bag.wood -= wood;
                    self.roots.timber += wood;
                    for (item, stock) in bag.tiles.iter_mut().zip(&mut self.inventory[1..5]) {
                        let count = (*item).min(SLOT - *stock);
                        *item -= count;
                        *stock += count;
                    }
                }
                if bag.empty() {
                    h.packs.remove(idx);
                }
            }
            SELL | BULK => {
                let n = if v == SELL { 1 } else { self.roots.timber };
                self.roots.timber -= n;
                self.roots.hearth.coins += i64::from(n) * stall.log();
            }
            WICK => {
                self.inventory[TILE_LUMEN as usize] -= 2;
                let h = &mut self.roots.hearth;
                h.coins += WICK_ORDER;
                h.lamps = (h.lamps + 2).min(STOCK);
            }
            RESCUE => {
                self.roots.hearth.coins -= RESCUE_COST;
                self.roots.timber += 1;
            }
            LIGHT => {
                self.roots.hearth.coins -= stall.lamp();
                if !stall.supplied() {
                    self.roots.hearth.lamps -= 1;
                }
                self.inventory[TILE_LUMEN as usize] += 1;
            }
            SOIL => {
                self.roots.hearth.coins -= stall.soil();
                if !stall.supplied() {
                    self.roots.hearth.earth -= 1;
                }
                self.inventory[TILE_EARTH as usize] += 2;
            }
            _ => return false,
        }
        true
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    use crate::{genesis::Size, worldforge::WorldKey};
    fn world(id: u8) -> VesperWorld {
        let mut w = VesperWorld::begin_continental(
            WorldKey {
                id: [id; 16],
                seed: 82,
                size: Size::Medium,
            },
            11,
        )
        .unwrap();
        for _ in 0..25 {
            w.step_tick(0., false)
        }
        w
    }
    fn request(w: &mut VesperWorld, v: i32) -> bool {
        let rev = w.roots_frame(3)[1];
        w.roots_use(w.world_session_id, rev as u32, v)
    }
    fn reload(w: &VesperWorld) -> VesperWorld {
        let bytes = w.encode_save();
        let next = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
        assert_eq!(next.encode_save(), bytes);
        next
    }
    #[test]
    fn oath_trailer_needs_a_bound_deep_country_owner_and_complete_fields() {
        use crate::{genesis::Size, worldforge::WorldKey};
        let key = WorldKey {
            seed: 40101,
            size: Size::Tiny,
            id: [7; 16],
        };
        for invalid in [0,1,6,u16::MAX] {
            assert!(VesperWorld::begin_oath_versioned(key,[8;16],invalid,1).is_none());
        }
        assert!(VesperWorld::begin_oath_versioned(key,[8;16],5,0).is_none());
        assert!(VesperWorld::begin_oath(key, key.id, 1).is_none());
        assert!(VesperWorld::begin_oath(key, [0; 16], 1).is_none());
        let w = VesperWorld::begin_oath(key, [8; 16], 1).unwrap();
        let good = w.roots.hearth.encode();
        assert_eq!(good.len(), 79);
        for n in 1..good.len() {
            assert!(Hearth::decode(&good[..n]).is_err());
        }
        for index in [3, 59, 62] {
            let mut b = good.clone();
            b[index] ^= 3;
            assert!(Hearth::decode(&b).is_err());
        }
        for value in [0, 7] {
            let mut b = good.clone();
            b[63..].fill(value);
            assert!(Hearth::decode(&b).is_err());
        }
        let mut b = good.clone();
        b[4..20].fill(0);
        assert!(Hearth::decode(&b).is_err());
        let mut legacy = VesperWorld::begin_continental_versioned(key, 1, 1).unwrap();
        legacy.roots.active = true;
        let ordinary = legacy.roots.hearth.encode();
        assert_eq!(&ordinary[..4], b"HRT1");
        let mut trailing = ordinary.clone();
        trailing.extend(&good[59..]);
        assert!(Hearth::decode(&trailing).is_err());
        legacy.roots.hearth.oath = Some([8; 16]);
        assert!(VesperWorld::decode_save(&legacy.encode_save(), 2).is_err());
    }
    #[test]
    fn denomination_boundaries_and_randomized_totals() {
        for (sum, parts) in [
            (0, [0, 0, 0, 0]),
            (99, [0, 0, 0, 99]),
            (100, [0, 0, 1, 0]),
            (101, [0, 0, 1, 1]),
            (9999, [0, 0, 99, 99]),
            (10000, [0, 1, 0, 0]),
            (1000000 - 1, [0, 99, 99, 99]),
            (1000000, [1, 0, 0, 0]),
            (1234567, [1, 23, 45, 67]),
            (100000000, [100, 0, 0, 0]),
            (MAX_COINS, [i32::MAX, 99, 99, 99]),
        ] {
            assert_eq!(denominations(sum), parts)
        }
        let mut state = 761u64;
        for _ in 0..10000 {
            state = state.wrapping_mul(6364136223846793005).wrapping_add(1);
            let n = (state % (MAX_COINS as u64 + 1)) as i64;
            let d = denominations(n);
            assert!(d[1..].iter().all(|t| (0..100).contains(t)));
            assert_eq!(d.iter().fold(0i64, |t, v| t * 100 + i64::from(*v)), n);
        }
    }
    #[test]
    fn trade_receipt_is_whole_and_stale_actions_do_nothing() {
        let mut w = world(1);
        w.roots.active = true;
        w.roots.timber = 2;
        let before = w.encode_save();
        let old = w.roots_frame(3)[1] as u32;
        assert!(request(&mut w, SELL));
        assert!(!w.roots_use(11, old, SELL));
        assert_eq!(w.roots_frame(3)[15..19], [0, 0, 1, 0]);
        let unwritten = VesperWorld::decode_save(&before, 13).unwrap();
        assert_eq!(
            (unwritten.roots.timber, unwritten.roots.hearth.coins),
            (2, 0)
        );
        let mut paid = reload(&w);
        assert!(request(&mut paid, LIGHT));
        let mut r = reload(&paid);
        assert_eq!(
            (r.inventory[4], r.roots.hearth.coins, r.roots.hearth.lamps),
            (1, 60, 31)
        );
        r.inventory[4] = SLOT;
        let snap = r.encode_save();
        assert!(!request(&mut r, LIGHT));
        assert_eq!(snap, r.encode_save());
        r.roots.hearth.coins = MAX_COINS;
        assert!(!request(&mut r, SELL));
        assert_eq!(r.roots.timber, 1);
        for _ in 0..90 {
            r.step_tick(-1., true);
        }
        r.roots.hearth.coins = 100;
        assert!(!request(&mut r, SOIL));
    }
    #[test]
    fn repeated_death_selective_take_and_capacity_preserve_ownership() {
        let mut w = world(2);
        w.roots.active = true;
        w.roots.timber = 3;
        w.roots.hearth.coins = 1234567;
        w.inventory[2] = 7;
        w.owns_mossbound_pick = true;
        w.hearth_damage(100);
        w.hearth_damage(100);
        let mut w = reload(&w);
        assert_eq!(
            (
                w.roots.hearth.hp,
                w.roots.hearth.packs.len(),
                w.inventory[2]
            ),
            (0, 1, 0)
        );
        assert!(w.owns_mossbound_pick);
        assert!(!request(&mut w, ALL));
        assert!(request(&mut w, RETURN));
        w.hearth_damage(500);
        assert_eq!(w.roots.hearth.hp, 100);
        for _ in 0..120 {
            w.hearth_tick()
        }
        w.roots.timber = 2;
        assert!(request(&mut w, SELL));
        w.hearth_damage(100);
        let mut w = reload(&w);
        assert_eq!(w.roots.hearth.packs.len(), 2);
        assert!(request(&mut w, RETURN));
        w.inventory[2] = SLOT - 2;
        assert!(request(&mut w, MONEY));
        assert_eq!(w.roots.hearth.coins, 1234567);
        assert!(request(&mut w, ALL));
        assert_eq!(w.inventory[2], SLOT);
        let mut w = reload(&w);
        assert_eq!(w.roots.hearth.packs[0].tiles[1], 5);
        // A full earth pocket cannot hide a second recoverable pack.
        assert!(request(&mut w, ALL));
        w.inventory[2] = 0;
        assert!(request(&mut w, ALL));
        assert!(!request(&mut w, ALL));
        let w = reload(&w);
        assert_eq!(
            (w.inventory[2], w.roots.timber, w.roots.hearth.coins),
            (5, 4, 1234667)
        );
        assert_eq!(w.roots.hearth.packs.len(), 0);
    }
    #[test]
    fn blocked_home_falls_back_without_erasing_floor_or_changing_home() {
        let mut w = world(3);
        w.roots.active = true;
        let (hx, hy) = w.home();
        assert!(w.change_tile(hx, hy, TILE_AIR));
        w.hearth_damage(100);
        assert!(request(&mut w, RETURN));
        assert_ne!(w.x.floor() as i32, hx);
        assert_eq!(w.tile(hx, hy), TILE_AIR);
        assert!(!w.blocked(w.x, w.y));
        assert_eq!(w.home(), (hx, hy));
        assert!(w.change_tile(hx, hy, TILE_EARTH));
        for _ in 0..120 {
            w.hearth_tick()
        }
        w.hearth_damage(100);
        assert!(request(&mut w, RETURN));
        assert_eq!(w.x.floor() as i32, hx);
    }
    #[test]
    fn ownership_and_malformed_pages_fail_closed() {
        let mut w = world(4);
        w.roots.active = true;
        w.inventory[1] = 5;
        w.hearth_damage(100);
        let p = &w.roots.hearth;
        let mut other = world(5);
        other.roots.hearth = p.clone();
        assert!(!other.hearth_valid());
        let b = p.encode();
        for n in 1..b.len() {
            assert!(Hearth::decode(&b[..n]).is_err())
        }
        let mut duplicate = p.clone();
        duplicate.packs.push(duplicate.packs[0].clone());
        assert!(Hearth::decode(&duplicate.encode()).is_err());
        for invalid in [-1, MAX_COINS + 1] {
            let mut h = p.clone();
            h.packs[0].copper = invalid;
            assert!(Hearth::decode(&h.encode()).is_err());
        }
    }

    #[test]
    fn collapse_sling_stays_at_the_approach_on_reopen() {
        let mut w = world(8);
        let (x, y) = w.home();
        let (a, b) = (x + 1, w.surface(x + 1));
        for d in 0..6 {
            assert!(w.change_tile(x, y + d, TILE_AIR));
        }
        for d in 4..6 {
            assert!(w.change_tile(a, b + d, TILE_AIR));
        }
        w.x = f64::from(a) + 0.5;
        w.y = f64::from(b) + 5.279;
        w.roots.timber = 9;
        w.hearth_damage(110);
        let mut w = reload(&w);
        assert_eq!(w.roots.hearth.packs[0].at, (a, b + 5));
        assert_eq!(w.nearest_pack().unwrap().1, (a, b - 1));
        assert!(request(&mut w, RETURN));
        assert!(w.change_tile(a, b + 5, TILE_EARTH));
        let w = reload(&w);
        assert_eq!(w.nearest_pack().unwrap().1, (a, b - 1));
    }
    #[test]
    fn stack_sale_and_buyback_incur_no_arbitrage() {
        let mut w = world(13);
        w.roots.timber = 101;
        assert!(request(&mut w, BULK));
        assert_eq!(w.roots_frame(3)[15..19], [0, 1, 1, 0]);
        assert!(request(&mut w, RESCUE));
        assert!(request(&mut w, SELL));
        assert_eq!(reload(&w).roots.hearth.coins, 10050);
    }
    #[test]
    fn full_wallet_keeps_remainder_in_a_persistent_pack() {
        let mut w = world(7);
        w.roots.hearth.coins = 100;
        w.hearth_damage(100);
        assert!(request(&mut w, RETURN));
        w.roots.hearth.coins = MAX_COINS - 17;
        assert!(request(&mut w, ALL));
        assert!(!request(&mut w, ALL));
        let mut w = reload(&w);
        assert_eq!(w.roots.hearth.packs[0].copper, 83);
        assert!(request(&mut w, LIGHT));
        assert!(request(&mut w, ALL));
        assert_eq!(w.roots.hearth.packs[0].copper, 43);
    }
}
