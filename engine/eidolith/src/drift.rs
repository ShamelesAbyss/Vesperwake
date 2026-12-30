//! Loose substrate refines Earth. It never changes the legacy tile IDs. Motion
//! lives in the tile journal: a queued coordinate is a wakeup, not extra stock.
use crate::{
    genesis::{Habitat, Matter},
    materials::CanonicalMaterial,
    vesper_world::*,
    worldforge::world_plan::{BackgroundId, DeepMaterialId, ReservationKind, UndergroundBiomeId},
};
use std::collections::{BTreeMap, BTreeSet};
mod build;
mod delve;
mod loft;
mod rooms;
mod span;
type Pos = (i32, i32);
const DECK: u8 = 16;
const WALL: u8 = 1;
const BRACE: u8 = 2;
const LOOSE: u8 = 4;
const PACKED: u8 = 8;
const WARN: i64 = 108;
const CAP: usize = 4096;

#[derive(Debug, Clone, Default)]
pub struct Drift {
    pub(crate) pools: crate::catchments::Catchments,
    // Presentation only. Food, wood and life have already settled in
    // the same transaction. Reloading cannot replay a meal.
    embers: Option<(Pos, i64)>,
    marks: BTreeMap<Pos, u8>,
    queue: BTreeSet<(i64, Pos)>,
    pending: BTreeMap<Pos, (i64, u8)>,
    burial: i32,
    steps: i32,
}
impl Drift {
    fn flags(&self, p: Pos) -> u8 {
        self.marks.get(&p).copied().unwrap_or(0)
    }
    fn set(&mut self, p: Pos, v: u8) {
        if v == 0 {
            self.marks.remove(&p);
        } else {
            self.marks.insert(p, v);
        }
    }
    fn sleep(&mut self, p: Pos) {
        if let Some((t, _)) = self.pending.remove(&p) {
            self.queue.remove(&(t, p));
        }
    }
    fn wake(&mut self, p: Pos, t: i64, fall: u8) {
        if self.pending.len() >= CAP && !self.pending.contains_key(&p) {
            return;
        }
        if self.pending.get(&p).is_some_and(|&(old, _)| old <= t) {
            return;
        }
        self.sleep(p);
        self.pending.insert(p, (t, fall));
        self.queue.insert((t, p));
    }
    pub fn encode(&self) -> Vec<u8> {
        // Use the original bytes for every world without a timber span.
        // v3/v4 opt into the new bit, with the same dry/wet pairing as v1/v2.
        let spans = self.marks.values().any(|f| f & DECK != 0);
        let mut b = vec![1 + u8::from(!self.pools.empty()) + 2 * u8::from(spans)];
        for i in [
            self.burial,
            self.steps,
            self.marks.len() as i32,
            self.pending.len() as i32,
        ] {
            b.extend(i.to_be_bytes())
        }
        for (&(x, y), &f) in &self.marks {
            b.extend(x.to_be_bytes());
            b.extend(y.to_be_bytes());
            b.push(f);
        }
        for (&(x, y), &(t, d)) in &self.pending {
            b.extend(x.to_be_bytes());
            b.extend(y.to_be_bytes());
            b.extend(t.to_be_bytes());
            b.push(d);
        }
        self.pools.append(&mut b);
        b
    }
    pub fn decode(b: &[u8]) -> Result<Self, &'static str> {
        if b.len() < 17 || !matches!(b[0], 1..=4) {
            return Err("unknown drift journal");
        }
        let num = |i: usize| i32::from_be_bytes(b[i..i + 4].try_into().unwrap());
        let n = num(9) as usize;
        let m = num(13) as usize;
        if n > CAP
            || m > CAP
            || 17 + 9 * n + 17 * m > b.len()
            || !(0..=3600).contains(&num(1))
            || num(5) < 0
        {
            return Err("invalid drift lengths");
        }
        let end = 17 + 9 * n + 17 * m;
        let pools = if matches!(b[0], 2 | 4) {
            crate::catchments::Catchments::read(&b[end..])?
        } else if end == b.len() {
            Default::default()
        } else {
            return Err("drift trailing bytes");
        };
        let mut s = Self {
            pools,
            burial: num(1),
            steps: num(5),
            ..Self::default()
        };
        let pos = |i| {
            let p = (num(i), num(i + 4));
            if p.0.unsigned_abs() > 100000000 || p.1.unsigned_abs() > 1000000 {
                Err("bad drift position")
            } else {
                Ok(p)
            }
        };
        let limit = if b[0] >= 3 { 32 } else { 16 };
        for i in (17..17 + n * 9).step_by(9) {
            let f = b[i + 8];
            if !(1..limit).contains(&f) || f & 12 == 12 || s.marks.insert(pos(i)?, f).is_some() {
                return Err("invalid drift material");
            }
        }
        for i in (17 + n * 9..end).step_by(17) {
            let p = pos(i)?;
            let tick = i64::from_be_bytes(b[i + 8..i + 16].try_into().unwrap());
            if tick < 0 || s.pending.contains_key(&p) {
                return Err("invalid drift timer");
            }
            s.wake(p, tick, b[i + 16]);
        }
        Ok(s)
    }
}
impl VesperWorld {
    // Deep Country's gallery caps start well below the surface. The shallow
    // approach has a separate, narrow alluvial lens between the dry plateau
    // and descent. Only refine existing Earth; never cut a hole, create a
    // mineral, or reinterpret any of the five reserved sites. The shaft,
    // plug and brace anchor must all fit outside the reservations. Resolve
    // from the immutable plan and natural cells so mining cannot move it.
    fn approach(&self) -> Option<(i32, i32)> {
        let plan = self.world_plan()?;
        let spawn = plan.reservation(ReservationKind::SpawnPlateau)?;
        let descent = plan.reservation(ReservationKind::DescentMouth)?;
        let (lo, hi) = if descent.left > spawn.right {
            (spawn.right + 2, descent.left - 2)
        } else {
            (descent.right + 2, spawn.left - 2)
        };
        (lo <= hi).then_some((lo, hi))
    }
    fn approach_plug(&self) -> Option<Pos> {
        let (lo, hi) = self.approach()?;
        let span = hi - lo + 1;
        let first = self.seed.rem_euclid(i64::from(span)) as i32;
        // Prefer three loose cells. Where a seam or hollow crosses the
        // lower passage, keep its contents intact and use a shallower sill.
        for depth in [4, 3] {
            for i in 0..span {
                let x = lo + (i + first) % span;
                let s = self.surface(x);
                let b = s + depth;
                if self.surface(x - 1) != s
                    || self.wet((x - 1, s - 1))
                    || self.natural(x + 1, b - 1) == TILE_AIR
                    || !(s + 1..b).all(|y| self.natural(x, y) == TILE_EARTH)
                    || ![x - 1, x].into_iter().all(|c| {
                        matches!(self.natural(c, b + 2), TILE_EARTH | TILE_STONE | TILE_LUMEN)
                            && (s..b + 2).all(|y| match self.natural(c, y) {
                                TILE_MOSS | TILE_EARTH => true,
                                TILE_STONE => self.virgin_mineral(c, y) == CanonicalMaterial::Stone,
                                _ => false,
                            })
                    })
                {
                    continue;
                }
                return Some((x, b));
            }
        }
        None
    }
    // Legacy buried-channel lenses, one candidate per eight columns.
    fn lens(&self, x: i32) -> bool {
        let v = (self.seed as u64) ^ (x.div_euclid(8) as u64).wrapping_mul(0xda942042e4dd58b5);
        x.rem_euclid(8) == 2 + (((v ^ (v >> 31)).wrapping_mul(0x9e3779b97f4a7c15) >> 62) as i32)
    }
    fn shaft_site(&self) -> Pos {
        let center = self.x.floor() as i32;
        if self.terrain_version() >= 2 {
            return self.approach_plug().unwrap_or((center, 0));
        }
        for distance in 0..=32 {
            for x in [center + distance, center - distance] {
                if !self.lens(x) {
                    continue;
                }
                let s = self.surface(x);
                if (s - self.surface(x - 1)).abs() > 1 || self.wet((x - 1, s - 1)) {
                    continue;
                }
                if (1..=3).all(|i| self.natural(x, s + i) == TILE_EARTH)
                    && (4..=6).all(|i| matches!(self.natural(x, s + i), TILE_EARTH | TILE_STONE))
                    && (self.surface(x - 1)..=s + 6).all(|y| {
                        matches!(self.natural(x - 1, y), TILE_MOSS | TILE_EARTH | TILE_STONE)
                    })
                {
                    return (x, s + 4);
                }
            }
        }
        (center, 0)
    }
    pub(crate) fn wet(&self, (x, y): Pos) -> bool {
        if let Some(amount) = self.pool_depth(x, y) { return amount > 0; }
        self.continental_cell(x, y)
            .is_some_and(|c| c.matter == Matter::Water)
    }
    pub(crate) fn open_dry(&self, p: Pos) -> bool {
        self.tile(p.0, p.1) == TILE_AIR && !self.wet(p)
    }
    // A channel through inland earth is three loose cells on a clay sill.
    // The native sand of beaches, ocean and dry basins has its own loose
    // surface layer over cemented sandstone. Water itself remains a stop.
    fn loose_source(&self, p: Pos, plug: impl FnOnce() -> Option<Pos>) -> bool {
        if self.terrain_version() >= 2 {
            let (x, y) = p;
            if self.watershed_rules() { return self.continental_cell(x,y).is_some_and(|c|c.matter==Matter::Sand); }
            if self.deep_cell_meta(x, y).material == DeepMaterialId::UnstableSand {
                return self.natural(x, y) == TILE_EARTH;
            }
            let d = y - self.surface(x);
            if !(0..=3).contains(&d) {
                return false;
            }
            if self
                .continental_cell(x, y)
                .is_some_and(|c| c.matter == Matter::Sand)
            {
                return true;
            }
            return d > 0
                && self
                    .approach()
                    .is_some_and(|(lo, hi)| (lo..=hi).contains(&x))
                && plug().is_some_and(|(a, b)| x == a && y < b);
        }
        let d = p.1 - self.surface(p.0);
        (0..=3).contains(&d)
            && (self
                .continental_cell(p.0, p.1)
                .is_some_and(|c| c.matter == Matter::Sand)
                || d > 0 && self.lens(p.0) && self.natural(p.0, p.1) == TILE_EARTH)
    }
    fn sand(&self, p: Pos) -> bool {
        self.sand_with(p, || self.approach_plug())
    }
    fn sand_with(&self, p: Pos, plug: impl FnOnce() -> Option<Pos>) -> bool {
        let f = self.roots.drift.flags(p);
        if f & PACKED != 0 {
            return false;
        }
        if f & LOOSE != 0 {
            return self.tile(p.0, p.1) == TILE_EARTH;
        }
        !self.edits.contains_key(&p) && self.loose_source(p, plug)
    }
    /// The hand must reach the moving face. Walk every intervening cell
    /// up to the target centre, including both axes at a corner crossing.
    pub fn drift_clear(&self, x: i32, y: i32) -> bool {
        if !self.sand((x, y)) {
            return true;
        }
        if !self.reachable(x, y) {
            return false;
        }
        let (mut a, mut b) = (self.x.floor() as i32, self.y.floor() as i32);
        let (dx, dy) = (x as f64 + 0.5 - self.x, y as f64 + 0.5 - self.y);
        while (a, b) != (x, y) {
            let (sx, sy) = ((x - a).signum(), (y - b).signum());
            let tx = if sx == 0 {
                f64::INFINITY
            } else {
                ((a + i32::from(sx > 0)) as f64 - self.x) / dx
            };
            let ty = if sy == 0 {
                f64::INFINITY
            } else {
                ((b + i32::from(sy > 0)) as f64 - self.y) / dy
            };
            if tx == ty && (self.tile(a + sx, b) != TILE_AIR || self.tile(a, b + sy) != TILE_AIR) {
                return false;
            }
            if tx <= ty {
                a += sx;
            }
            if ty <= tx {
                b += sy;
            }
            if (a, b) != (x, y) && self.tile(a, b) != TILE_AIR {
                return false;
            }
        }
        true
    }
    fn pinned(&self, p: Pos) -> bool {
        self.roots.drift.flags(p) & BRACE != 0 && self.tile(p.0 + 1, p.1) != TILE_AIR
    }
    fn contact(&self, (x, y): Pos) -> bool {
        self.x + 0.28 > x as f64
            && self.x - 0.28 < (x + 1) as f64
            && self.y + 0.719999 > y as f64
            && self.y - 0.72 < (y + 1) as f64
    }
    fn wake_sand(&mut self, p: Pos, delay: i64) {
        if self.roots.drift.pending.len() < CAP
            && self.sand(p)
            && !self.pinned(p)
            && self.open_dry((p.0, p.1 + 1))
        {
            self.roots
                .drift
                .wake(p, self.clock_ticks.saturating_add(delay), 0);
        }
    }
    /// Called after change_tile. Foreground edits cannot consume a rear panel.
    pub fn drift_changed(&mut self, x: i32, y: i32) {
        let p = (x, y);
        let mut f = self.roots.drift.flags(p) & (WALL | DECK);
        self.roots.drift.sleep(p);
        if self.tile(x, y) == TILE_EARTH
            && self.loose_source(p, || self.approach_plug())
            && self.roots.drift.marks.len() < CAP
        {
            f |= PACKED
        }
        self.roots.drift.set(p, f);
        if self.tile(x, y) != TILE_AIR {
            // Support was restored before the warning expired.
            if self
                .roots
                .drift
                .pending
                .get(&(x, y - 1))
                .is_some_and(|&(_, d)| d == 0)
            {
                self.roots.drift.sleep((x, y - 1));
            }
        }
        for adj in [
            (x, y - 1),
            (x - 1, y),
            (x + 1, y),
            (x - 1, y - 1),
            (x + 1, y - 1),
        ] {
            self.wake_sand(adj, WARN)
        }
        // An ordinary pick may destabilise a cap before any Roots button
        // has been used. Only persist Roots when that edit has drift state.
        if f != 0 || !self.roots.drift.pending.is_empty() {
            self.roots.active = true;
        }
    }
    /// A grounded frame can be the first tick of a long cascade. Only a
    /// connected stack carrying a pending grain can drop this particular floor.
    pub(crate) fn shifting_floor(&self, x: i32, y: i32) -> bool {
        let Some((&(_, bottom), _)) = self.roots.drift.pending.range((x, y)..=(x, y + 24)).next()
        else {
            return false;
        };
        (y..=bottom).all(|row| self.sand((x, row)) && !self.pinned((x, row)))
    }

    fn overhead(&self) -> Option<Pos> {
        let y = (self.y - 0.72).floor() as i32 - 1;
        let x = self.x.floor() as i32;
        [x, x - 1, x + 1].into_iter().map(|i| (i, y)).find(|&p| {
            self.roots.drift.pending.contains_key(&p) && self.sand(p) && self.contact((p.0, y + 1))
        })
    }
    pub fn drift_tick(&mut self) {
        let tick = self.clock_ticks;
        if self.roots.hearth.hp <= 0 {
            return;
        }
        let mut moves = Vec::new();
        let mut claimed = BTreeSet::new();
        let mut struck = false;
        // Pop a bounded due prefix. Resolve destinations against the unchanged
        // grid in (deadline, x, y) order before any material changes hands.
        for _ in 0..96 {
            let Some(&(at, p)) = self.roots.drift.queue.first() else {
                break;
            };
            if at > tick {
                break;
            }
            let d = self.roots.drift.pending[&p].1;
            self.roots.drift.sleep(p);
            if !self.sand(p) || self.pinned(p) {
                continue;
            }
            let (x, y) = p;
            let mut dst = (x, y + 1);
            if !self.open_dry(dst) {
                if d == 0 || !self.sand(dst) {
                    continue;
                }
                let dir = if (self.seed ^ (tick / 5) ^ i64::from(x)) & 1 == 0 {
                    1
                } else {
                    -1
                };
                let Some(dx) = [dir, -dir].into_iter().find(|&dx| {
                    self.open_dry((x + dx, y))
                        && self.open_dry((x + dx, y + 1))
                        && !self.contact((x + dx, y))
                        && !self.contact((x + dx, y + 1))
                }) else {
                    continue;
                };
                dst = (x + dx, y + 1);
            }
            if self.contact(dst) {
                struck = true;
                self.roots.drift.wake(p, tick.saturating_add(1), d);
            } else if claimed.insert(dst) {
                moves.push((p, dst, d))
            } else {
                self.roots.drift.wake(p, tick.saturating_add(5), d);
            }
        }
        for (p, q, d) in moves {
            if self.edits.len() + 2 > MAX_EDITS || self.roots.drift.marks.len() + 2 > CAP {
                self.roots.drift.wake(p, tick.saturating_add(30), d);
                continue;
            }
            // Both writes preflighted above, no intervening writer.
            if !self.change_tile(p.0, p.1, TILE_AIR) {
                continue;
            }
            assert!(self.change_tile(q.0, q.1, TILE_EARTH));
            let f = self.roots.drift.flags(q) & (WALL | DECK);
            self.roots.drift.set(q, f | LOOSE);
            self.roots.drift.steps = self.roots.drift.steps.saturating_add(1);
            self.roots
                .drift
                .wake(q, tick.saturating_add(5), d.saturating_add(1));
            self.wake_sand((p.0, p.1 - 1), 5);
        }
        if let Some(head) = self.overhead().filter(|_| struck) {
            let depth = i32::from(self.roots.drift.pending[&head].1).min(8);
            let load = (0..=5)
                .take_while(|dy| {
                    self.sand((head.0, head.1 - dy)) && !self.pinned((head.0, head.1 - dy))
                })
                .count() as i32;
            self.roots.drift.burial = (self.roots.drift.burial + 1).min(3600);
            let age = self.roots.drift.burial;
            if age == 1 {
                self.hearth_damage(2 + load * 4 + depth * 2)
            } else if age % 30 == 0 && load >= 2 {
                self.hearth_damage(8 + load * 4)
            }
        } else if self.roots.drift.burial > 0 && self.overhead().is_none() {
            self.roots.drift.burial = 0
        }
    }
    fn layer(&self, x: i32, y: i32, s: i32) -> u8 {
        self.layer_at(x, y, s, self.approach_plug(), self.tile(x, y))
    }
    fn layer_at(&self, x: i32, y: i32, s: i32, plug: Option<Pos>, t: u8) -> u8 {
        let p = (x, y);
        let depth = y - s;
        let flags = self.roots.drift.flags(p);
        if t == TILE_AIR {
            return if flags & DECK != 0 {
                23
            } else if flags & WALL != 0 {
                18
            } else if depth < 0 || self.wet(p) {
                0
            } else if self.terrain_version() >= 2
                && self.deep_cell_meta(x, y).background != BackgroundId::Default
            {
                match self.deep_cell_meta(x, y).background {
                    BackgroundId::DeepCrystalShaleCavern => 17,
                    _ => 16,
                }
            } else if depth <= 2 {
                15
            } else if depth < 10 {
                16
            } else {
                17
            };
        }
        if self.pinned(p) {
            return 14;
        }
        if t == TILE_EARTH && self.sand_with(p, || plug) {
            return 9;
        }
        let deep = self.terrain_version() >= 2;
        let sill = if deep {
            plug == Some(p)
        } else {
            depth == 4 && self.lens(x)
        };
        if sill
            && self.sand_with((x, y - 1), || plug)
            && matches!(t, TILE_EARTH | TILE_STONE)
            && !self.edits.contains_key(&p)
        {
            return 6;
        }
        if deep && !self.edits.contains_key(&p) && flags & PACKED == 0 {
            match (self.deep_cell_meta(x, y).biome, t) {
                (UndergroundBiomeId::FloodedClayChambers, TILE_EARTH) => {
                    return if [(x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)]
                        .into_iter()
                        .any(|q| self.wet(q))
                    {
                        5
                    } else {
                        7
                    }
                }
                (UndergroundBiomeId::DeepCrystalShale, TILE_STONE | TILE_LUMEN)
                    if !self.is_placed_lumen(x, y) =>
                {
                    return 11
                }
                _ => {}
            }
        }
        let band = (i64::from(x.div_euclid(9)) ^ self.seed).rem_euclid(3);
        match t {
            TILE_MOSS => 1,
            TILE_EARTH if flags & PACKED != 0 || self.edits.contains_key(&p) => 3,
            TILE_EARTH => match depth {
                0 => 1,
                1 => match self.continental_cell(x, y).map(|c| c.habitat) {
                    Some(Habitat::Lanternfen)
                        if self.wet((x - 1, s - 1)) || self.wet((x + 1, s - 1)) =>
                    {
                        5
                    }
                    Some(Habitat::Lanternfen | Habitat::Sporewood) => 4,
                    _ => [2, 4, 2][band as usize],
                },
                2 => 8,
                3 => [6, 7, 6][band as usize],
                _ => 10,
            },
            TILE_LUMEN if self.is_placed_lumen(x, y) => 0,
            TILE_STONE | TILE_LUMEN => match depth + x.div_euclid(5).rem_euclid(4) {
                ..=7 => 11,
                8..=20 => 12,
                _ => 13,
            },
            _ => 0,
        }
    }
    pub fn strata_frame(&self, offset: i32) -> [i32; 28] {
        let mut packet = [0; 28];
        if !(-128..=128).contains(&offset) {
            return packet;
        }
        // Resolve the immutable lens at most once for a page that overlaps
        // the approach. No mineral or site scan per rendered tile.
        let start = self.x.floor() as i32 + offset;
        let plug = self
            .approach()
            .filter(|&(lo, hi)| start <= hi && start + 3 >= lo)
            .and_then(|_| self.approach_plug());
        let top = self.y.floor() as i32 - 12;
        let tiles = self.strata_tiles(start, top);
        for (c, column) in tiles.into_iter().enumerate() {
            let x = start + c as i32;
            let s = self.surface(x);
            for (i, tile) in column.into_iter().enumerate() {
                let y = top + i as i32;
                let t = tile.unwrap_or_else(|| self.tile(x, y));
                let mut layer = self.layer_at(x, y, s, plug, t);
                // A finished lintel is still a WALL. Only dress an exposed
                // three-bay roof. A longer continuous wall is never tiled with
                // overlapping gables. No extra objects in the tile journal.
                if layer == 18
                    && self.panel(x, y + 1)
                    && !self.panel(x - 2, y)
                    && !self.panel(x + 2, y)
                    && self.cabin_ready(x, y + 2)
                    && (x - 1..=x + 1).all(|col| self.open_dry((col, y - 2)))
                {
                    let bed = (x, y + 2);
                    let warm = self
                        .roots
                        .drift
                        .embers
                        .is_some_and(|(q, t)| q == bed && t > self.clock_ticks);
                    layer = 19 + u8::from(self.home() == bed) + 2 * u8::from(warm);
                }
                packet[c * 7 + i / 4] |= i32::from(layer) << ((i % 4) * 8);
            }
        }
        packet
    }
    fn depth_floor(&self) -> i32 {
        (self.y + 0.72).round() as i32
    }
    fn removable(&self, x: i32, y: i32) -> bool {
        let t = self.tile(x, y);
        matches!(t, TILE_EARTH | TILE_MOSS | TILE_STONE)
            && self.reachable(x, y)
            && self.mineable_material(x, y)
    }
    fn cut_drift(&mut self, x: i32, y: i32) -> bool {
        if !self.removable(x, y) || !self.mine_material(x, y) {
            return false;
        }
        self.cancel_mining();
        true
    }
    // Use the ordinary placed Lumen tile and stock. Only adjacent dry,
    // supported ledges qualify; no mining or merchant side channel.
    fn lamp_shelf(&self, x: i32, y: i32) -> Option<i32> {
        [x - 1, x + 1].into_iter().find(|&i| {
            self.tile(i, y) != TILE_AIR
                && self.open_dry((i, y - 1))
                && self.placement_check(i, y - 1, TILE_LUMEN) == PLACE_READY
        })
    }
    // A cabin is geometry. Its six removable rear panels are the ordinary
    // WALL marks. Its roof is real, mineable packed soil or an existing
    // sound ceiling. Both doors are open, with no extra save object.
    pub(crate) fn load_bearing(&self, x: i32, y: i32) -> bool {
        matches!(self.tile(x, y), TILE_STONE | TILE_MOSS | TILE_EARTH)
            && !self.sand((x, y))
            && !self.wet((x, y))
    }
    pub(crate) fn panel(&self, x: i32, y: i32) -> bool {
        self.roots.drift.flags((x, y)) & WALL != 0
    }
    // The pithead weight sits above two open, backed cells. A glowing
    // fleck in the original rock is sound footing, an installed lamp isn't.
    pub(crate) fn pithead_post(&self, x: i32, y: i32) -> bool {
        self.edits.get(&(x, y - 3)) == Some(&TILE_STONE)
            && self.panel(x, y - 2)
            && self.panel(x, y - 1)
            && (self.tile(x, y) == TILE_STONE
                || (self.tile(x, y) == TILE_LUMEN && !self.is_placed_lumen(x, y)))
            && self.open_dry((x, y - 2))
            && self.open_dry((x, y - 1))
    }
    fn dry_bay(&self, x: i32, y: i32) -> bool {
        self.load_bearing(x, y) && self.open_dry((x, y - 1)) && self.open_dry((x, y - 2))
    }
    fn covered(&self, x: i32, y: i32) -> bool {
        self.dry_bay(x, y) && self.load_bearing(x, y - 3)
    }
    pub(crate) fn cabin_ready(&self, x: i32, y: i32) -> bool {
        (x - 1..=x + 1).all(|i| self.covered(i, y) && self.panel(i, y - 1) && self.panel(i, y - 2))
    }
    fn cabin_cost(&self, x: i32, y: i32) -> Option<(i32, i32)> {
        let (sx, sy) = self.original_bank();
        if x.abs_diff(sx) <= 1 && y.abs_diff(sy) <= 2 {
            return None;
        }
        let mut wood = 0;
        let mut earth = 0;
        for i in x - 1..=x + 1 {
            if !self.dry_bay(i, y) || !(1..=3).all(|j| self.reachable(i, y - j)) {
                return None;
            }
            for j in 1..=2 {
                wood += i32::from(!self.panel(i, y - j));
            }
            if !self.load_bearing(i, y - 3) {
                if !self.open_dry((i, y - 3)) || self.contact((i, y - 3)) {
                    return None;
                }
                earth += 1;
            }
        }
        if wood + earth == 0 {
            return Some((0, 0));
        }
        if self
            .trees_frame(-1)
            .chunks_exact(7)
            .take(3)
            .any(|t| t[2] != 0 && t[1].abs_diff(y) <= 2)
        {
            return None;
        }
        Some((wood, earth))
    }
    // Use only exposed, reachable sand. Refuse to put a prop through
    // an intervening wall. The east abutment is the same as Dig's brace.
    fn nearby_prop(&self, x: i32, y: i32) -> Option<Pos> {
        for row in y - 4..=y - 1 {
            for i in [x, x + 1, x - 1] {
                let q = (i, row);
                if self.sand(q)
                    && self.drift_clear(i, row)
                    && (self.roots.drift.flags(q) & BRACE != 0 || self.tile(i + 1, row) != TILE_AIR)
                {
                    return Some(q);
                }
            }
        }
        None
    }
    pub(crate) fn camp_frame(&self, p: &mut [i32; 28]) {
        let x = self.x.floor() as i32;
        let y = self.depth_floor();
        let home = self.home();
        let spawn = self.original_bank();
        let here = (x, y);
        let ready = self.cabin_ready(x, y);
        let wall = self.panel(x, y - 1);
        let roof = self.covered(x, y);
        let cost = self.cabin_cost(x, y).unwrap_or((-1, -1));
        let d = &self.roots.drift;
        p[9] = i32::from(wall) + i32::from(self.panel(x, y - 2));
        p[10] = self.inventory[TILE_MOSS as usize];
        p[13] = i32::from(self.is_grounded());
        p[14] = i32::from(d.burial > 0);
        p[15] = x;
        p[16] = y;
        p[17] = if home == spawn {
            0
        } else if !self.cabin_ready(home.0, home.1) {
            3
        } else if home == here {
            1
        } else {
            2
        };
        p[18] = home.0;
        p[19] = home.1;
        p[20] = self.inventory[TILE_EARTH as usize];
        p[21] = i32::from(roof);
        p[22] = cost.0;
        p[23] = cost.1;
        p[26] = i32::from(self.weather_is_rain(x));
        if roof
            && wall
            && d.embers
                .is_some_and(|(q, end)| q == here && end > self.clock_ticks)
        {
            p[26] |= 2;
        }
        p[27] = i32::from(ready);
        if p[13] == 0 || d.burial > 0 || self.roots.hearth.hp == 0 {
            return;
        }
        let mut choices = [0; 4];
        let mut actions = choices.iter_mut();
        let mut offer = |v| {
            if let Some(slot) = actions.next() {
                *slot = v;
            }
        };
        if let Some(q) = self.nearby_prop(x, y) {
            if d.flags(q) & BRACE != 0 {
                if self.roots.timber < 999 {
                    offer(223);
                }
            } else if self.roots.timber > 0 && d.marks.len() < CAP {
                offer(222);
            }
            p[24] = q.0;
            p[25] = q.1;
        }
        if cost.0 + cost.1 > 0
            && self.roots.timber >= cost.0
            && self.inventory[2] >= cost.1
            && self.edits.len() + cost.1 as usize <= MAX_EDITS
            && d.marks.len() + (cost.0 + cost.1) as usize <= CAP
        {
            offer(215);
        }
        if self.world_plan().is_some() {
            if ready && y == self.surface(x) && here != home && here != spawn {
                offer(218);
            } else if home != spawn {
                offer(219);
            }
        }
        let can_rest = self.roots.hearth.hp < 100 && self.roots.timber > 0;
        let meal = if p[10] > 0 { 220 } else { 221 };
        if wall && roof && can_rest {
            offer(meal);
        }
        if self.open_dry((x, y - 1)) && self.reachable(x, y - 1) {
            if p[9] > 0 && self.roots.timber <= 999 - p[9] {
                offer(217);
            } else if !wall && self.roots.timber > 0 && d.marks.len() < CAP {
                offer(216);
            }
        }
        if roof && self.tile(x, y - 3) == TILE_EARTH && self.removable(x, y - 3) {
            offer(224);
        }
        if let Some(verb) = self.span_offer(x, y) {
            offer(verb);
        }
        // Mallow and Purl share a table only while both beds are in bloom.
        // Building, repairs and travel keep their original slots and order.
        if can_rest && !(wall && roof) {
            if let Some(slot) = actions.next().filter(|_| self.thimblewick_table(x, y)) {
                *slot = meal;
            }
        }
        p[3..7].copy_from_slice(&choices);
    }
    // Called after roots_use checks the complete fresh offer and revision.
    pub(crate) fn camp_use(&mut self, v: i32) -> bool {
        let x = self.x.floor() as i32;
        let y = self.depth_floor();
        match v {
            215 => {
                let Some((wood, earth)) = self.cabin_cost(x, y) else {
                    return false;
                };
                // Every edit, mark and input unit was reserved by camp_frame.
                // Check each roof tile against the standard placement policy
                // before the first write, including stock and body collision.
                if (x - 1..=x + 1).any(|i| {
                    self.tile(i, y - 3) == TILE_AIR
                        && self.placement_check(i, y - 3, TILE_EARTH) != PLACE_READY
                }) {
                    return false;
                }
                for i in x - 1..=x + 1 {
                    if self.tile(i, y - 3) == TILE_AIR {
                        assert!(self.change_tile(i, y - 3, TILE_EARTH));
                    }
                    for row in [y - 2, y - 1] {
                        let q = (i, row);
                        let f = self.roots.drift.flags(q);
                        self.roots.drift.set(q, f | WALL);
                    }
                }
                self.roots.timber -= wood;
                self.inventory[2] -= earth;
            }
            216 | 217 => {
                for row in [y - 1, y - 2] {
                    let q = (x, row);
                    let f = self.roots.drift.flags(q);
                    if v == 216 && row == y - 1 || v == 217 && f & WALL != 0 {
                        self.roots.drift.set(q, f ^ WALL);
                        self.roots.timber += if v == 216 { -1 } else { 1 };
                    }
                }
            }
            218 => self.choose_bank((x, y)),
            219 => self.choose_bank(self.original_bank()),
            220 | 221 => {
                self.roots.timber -= 1;
                let heal = if v == 220 {
                    self.inventory[1] -= 1;
                    40
                } else {
                    15
                };
                self.roots.hearth.hp = (self.roots.hearth.hp + heal).min(100);
                // Only the existing roofed wall has a hearth to light.
                if self.panel(x, y - 1) && self.covered(x, y) {
                    self.roots.drift.embers = Some(((x, y), self.clock_ticks.saturating_add(120)));
                }
            }
            222 | 223 => {
                let Some(q) = self.nearby_prop(x, y) else {
                    return false;
                };
                let f = self.roots.drift.flags(q);
                self.roots.drift.set(q, f ^ BRACE);
                if v == 222 {
                    self.roots.timber -= 1;
                    self.roots.drift.sleep(q);
                } else {
                    self.roots.timber += 1;
                    self.wake_sand(q, WARN);
                }
            }
            224 => return self.cut_drift(x, y - 3),
            265 | 266 => return self.span_use(x, y, v),
            _ => return false,
        }
        true
    }
    pub fn drift_frame(&self, p: &mut [i32; 28]) {
        let x = self.x.floor() as i32;
        let y = self.depth_floor();
        let s = self.surface(x);
        let (a, b) = self.shaft_site();
        let sand = (a, b - 1);
        let near = x == a - 1 && y == b + 2;
        let floor = self.is_grounded();
        let brace = self.roots.drift.flags(sand) & BRACE != 0;
        let wall = self.roots.drift.flags((x, y - 1)) & WALL != 0;
        let active = self
            .roots
            .drift
            .queue
            .iter()
            .take(96)
            .find(|(_, q)| q.0.abs_diff(x) <= 10 && q.1.abs_diff(y) <= 12);
        let warning = active.map_or(0, |&(at, _)| (at - self.clock_ticks).clamp(0, WARN) as i32);
        let buried = self.roots.drift.burial > 0 && self.overhead().is_some();
        let stage = if warning > 5 {
            3
        } else if active.is_some() {
            4
        } else if brace {
            5
        } else if !self.sand(sand) {
            6
        } else if near {
            2
        } else if x == a - 1 {
            1
        } else {
            0
        };
        p[14] = i32::from(buried);
        p[15..26].copy_from_slice(&[
            a,
            b,
            stage,
            warning,
            self.roots.drift.pending.len() as i32,
            self.roots.drift.burial,
            a - 1,
            b + 2,
            i32::from(self.layer(x, y, s)),
            self.inventory[2],
            self.roots.drift.steps,
        ]);
        if let Some(&(_, q)) = active {
            p[26] = q.0;
            p[27] = q.1
        }
        let mut choices = [0; 4];
        let mut i = 0;
        let mut offer = |v| {
            if i < 4 {
                choices[i] = v;
                i += 1
            }
        };
        if buried {
            offer(149)
        }
        if floor {
            if near {
                if self.removable(a, b + 1) {
                    offer(145)
                } else if self.open_dry((a, b + 1)) && self.removable(a, b) {
                    offer(146)
                }
            }
            if (near || x == a && y == b + 2) && self.sand(sand) {
                if brace && self.roots.timber < 999 {
                    offer(148)
                } else if !brace && self.roots.timber > 0 && self.tile(a + 1, b - 1) != TILE_AIR {
                    offer(147)
                }
            }
            if !near && self.removable(x, y) && !self.blocked(x as f64 + 0.5, self.y) {
                offer(144)
            }
            if y > s
                && self.inventory[2] > 0
                && !self.blocked(x as f64 + 0.5, self.y - 1.)
                && self.open_dry((x, y - 1))
            {
                offer(153)
            }
            if y > s && self.tile(x, y - 1) == TILE_AIR {
                if wall && self.roots.timber < 999 {
                    offer(151)
                } else if !wall && self.roots.timber > 0 {
                    offer(150)
                }
            }
            if self.inventory[4] > 0 && self.lamp_shelf(x, y).is_some() {
                offer(154)
            }
            if self.inventory[2] > 0
                && self.open_dry((x + 1, y - 2))
                && !self.contact((x + 1, y - 2))
            {
                offer(152)
            }
        }
        // Never displace an escape, support, lighting or digging action.
        if floor && !buried && !near && active.is_none() && choices[3] == 0 {
            let seam = self.glasswick(p, x, y);
            let offer = if p[9] == 0 {
                self.kiln_offer(p, x, y)
            } else {
                seam
            };
            if let Some(v) = offer {
                choices[i] = v;
            }
        }
        p[3..7].copy_from_slice(&choices);
    }
    pub fn drift_use(&mut self, v: i32) -> bool {
        let mut p = [0; 28];
        self.drift_frame(&mut p);
        if !p[3..7].contains(&v) || self.roots.hearth.hp <= 0 {
            return false;
        }
        let x = self.x.floor() as i32;
        let y = self.depth_floor();
        let (a, b) = (p[15], p[16]);
        let drift = &self.roots.drift;
        if drift.marks.len() >= CAP && matches!(v, 147 | 150 | 152) {
            return false;
        }
        match v {
            144 => {
                if !self.cut_drift(x, y) {
                    return false;
                }
                self.x = x as f64 + 0.5;
            }
            delve::RAIN_KILN | delve::ICE_KILN => return self.quench_glass(v == delve::ICE_KILN),
            delve::WEST | delve::EAST => return self.fire_glass(x, y, p[9]),
            145 => return self.cut_drift(a, b + 1),
            146 => return self.cut_drift(a, b),
            147 | 148 | 150 | 151 => {
                let (q, flag) = if v <= 148 {
                    ((a, b - 1), BRACE)
                } else {
                    ((x, y - 1), WALL)
                };
                let f = self.roots.drift.flags(q);
                self.roots.drift.set(q, f ^ flag);
                self.roots.timber += if f & flag != 0 { 1 } else { -1 };
                if v == 147 {
                    self.roots.drift.sleep(q)
                }
                if v == 148 {
                    self.wake_sand(q, WARN)
                }
            }
            149 => {
                let Some(q) = self.overhead() else {
                    return false;
                };
                if !self.cut_drift(q.0, q.1) {
                    return false;
                }
                self.roots.drift.burial = 0;
            }
            152 => {
                let q = (x + 1, y - 2);
                if !self.reachable(q.0, q.1) || !self.change_tile(q.0, q.1, TILE_EARTH) {
                    return false;
                }
                let f = self.roots.drift.flags(q);
                self.roots.drift.set(q, (f & (WALL | DECK)) | LOOSE);
                self.inventory[2] -= 1;
                self.wake_sand(q, 5);
            }
            154 => {
                let Some(i) = self.lamp_shelf(x, y) else {
                    return false;
                };
                if !self.change_tile(i, y - 1, TILE_LUMEN) {
                    return false;
                }
                self.inventory[4] -= 1;
            }
            153 => {
                if !self.change_tile(x, y - 1, TILE_EARTH) {
                    return false;
                }
                self.inventory[2] -= 1;
                self.x = x as f64 + 0.5;
                self.y -= 1.;
                self.vy = 0.;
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
    fn world(seed: i64) -> VesperWorld {
        VesperWorld::begin_continental(
            WorldKey {
                id: [1; 16],
                seed,
                size: Size::Tiny,
            },
            1,
        )
        .unwrap()
    }
    fn travel(w: &mut VesperWorld, target: i32) {
        let goal = target as f64 + 0.5;
        let mut stuck = false;
        for _ in 0..500 {
            let px = w.x;
            let axis = ((goal - px) / 0.11).clamp(-1., 1.);
            w.step_tick(axis, stuck);
            if (goal - w.x).abs() < 0.05 && w.is_grounded() {
                return;
            }
            stuck = w.x == px && axis.abs() > 0.5;
        }
        panic!(
            "couldn't reach {target}: {} {}, {:?}",
            w.x,
            w.y,
            w.roots_frame(2)
        );
    }
    fn act(w: &mut VesperWorld, v: i32) {
        let p = w.roots_frame(if v >= 160 {
            3
        } else if v >= 144 {
            2
        } else {
            1
        });
        assert!(
            w.roots_use(w.world_session_id, p[1] as u32, v),
            "no {v} at {} {} {p:?}",
            w.x,
            w.y
        );
    }
    fn wait(w: &mut VesperWorld, n: usize) {
        for _ in 0..n {
            w.step_tick(0., false);
        }
    }
    fn camp_action(w: &mut VesperWorld, v: i32) {
        let page = if v < 215 { 3 } else { 6 };
        let p = w.roots_frame(page);
        assert!(p[3..7].contains(&v), "missing {v}: {p:?}");
        assert!(w.roots_use(w.world_session_id, p[1] as u32, v));
        assert!(!w.roots_use(w.world_session_id, p[1] as u32, v));
    }
    #[test]
    fn span_journal_rejects_legacy_bit_and_reserves_all_three_boards() {
        let mut w = world(40101);
        wait(&mut w, 20);
        let x = w.x.floor() as i32;
        let y = w.depth_floor();
        w.roots.timber = 2;
        assert!(!w.roots_frame(6)[3..7].contains(&265));
        w.roots.timber = 3;
        let rev = w.roots_frame(6)[1] as u32;
        for i in 0..CAP as i32 - 2 {
            w.roots.drift.set((10000 + i, y), WALL);
        }
        assert!(!w.roots_use(w.world_session_id, rev, 265));
        assert_eq!(w.roots.timber, 3);
        assert_eq!(w.roots.drift.marks.len(), CAP - 2);
        w.roots.drift.marks.clear();
        let old = w.roots.drift.encode();
        assert_eq!(old[0], 1);
        camp_action(&mut w, 265);
        let mut b = w.roots.drift.encode();
        assert_eq!(b[0], 3);
        b[0] = 1;
        assert!(Drift::decode(&b).is_err());
        b[0] = 3;
        b[25] |= 32;
        assert!(Drift::decode(&b).is_err());
        w.roots.timber = 997;
        assert!(!w.roots_frame(6)[3..7].contains(&266));
        w.roots.timber = 0;
        w.roots.drift.set((x, y - 2), WALL | DECK);
        camp_action(&mut w, 266);
        assert_eq!(w.roots.drift.flags((x, y - 2)), WALL);
        w.roots.drift.set((x, y - 2), 0);
        assert_eq!(w.roots.drift.encode(), old);
    }
    #[test]
    fn span_sweeps_both_edges_and_never_blocks_ascent() {
        let mut w = world(40101);
        let x = -9;
        let row = w.surface(x) - 5;
        w.roots.drift.set((x, row), DECK);
        w.y = f64::from(row) - 0.80;
        for delta in [-0.27, 0.5, 1.27] {
            w.x = f64::from(x) + delta;
            assert_eq!(w.deck_crossing(0.105), Some(row));
            assert_eq!(w.deck_crossing(-0.105), None);
            assert_eq!(w.deck_crossing(0.01), None);
        }
        w.x = f64::from(x) - 0.28;
        assert_eq!(w.deck_crossing(0.105), None);
        w.x = f64::from(x) + 0.5;
        w.y += 0.09;
        assert_eq!(w.deck_crossing(0.105), None);
    }
    #[test]
    fn a_held_low_step_stays_low_while_settling_onto_stone() {
        let mut w = world(40101);
        wait(&mut w, 20);
        let y = w.depth_floor();
        w.y = f64::from(y) - 0.74;
        w.vy = 0.;
        assert!(w.blocked(w.x, w.y + 0.04));
        for _ in 0..20 {
            assert!(w.queue_down());
            w.step_tick(0., false);
            assert!(w.wild.action.crouched && w.is_grounded());
            assert!(w.wild.action.span_departure.is_none());
        }
        assert!(w.queue_down());
        w.step_tick(0., true);
        assert!(!w.wild.action.crouched && w.vy < 0.);
    }

    #[test]
    fn span_lands_jumps_drops_once_and_reopens() {
        let mut w = world(40101);
        wait(&mut w, 20);
        let x = w.x.floor() as i32;
        let y = w.depth_floor();
        w.roots.timber = 6;
        let stamp = w.roots_frame(6)[1] as u32;
        assert!(!w.roots_use(99, stamp, 265));
        assert_eq!(w.roots.timber, 6);
        for level in 1..=2 {
            camp_action(&mut w, 265);
            let row = y - 2 * level;
            assert_eq!(w.layer(x, row, w.surface(x)), 23);
            w.step_tick(0., true);
            assert!(w.vy < 0.);
            wait(&mut w, 45);
            assert!(w.is_grounded());
            assert!((w.y + 0.72 - f64::from(row)).abs() < 0.00001);
            assert!(!w.blocked(w.x, w.y + 0.05));
        }
        let mut w = VesperWorld::decode_save(&w.encode_save(), 17).unwrap();
        assert_eq!(w.roots.timber, 0);
        assert!(w.is_grounded());
        // A complete hold must stop at the next lip. Only the first
        // eight real falling ticks carry the board departure pose.
        for tick in 1..=36 {
            assert!(w.queue_down());
            w.step_tick(0., false);
            let mut action = [0; 28];
            w.action_report(&mut action);
            assert_eq!(action[25..], [if tick <= 8 { 509 - tick } else { 0 }, 0, 0]);
            if tick == 2 {
                let reopened = VesperWorld::decode_save(&w.encode_save(), 18).unwrap();
                assert!(reopened.wild.action.span_departure.is_none());
                // Each runtime read overlays the new world's grove page.
                // A previously written shot channel is deliberately reserved.
                let mut fresh = reopened.roots_frame(96);
                reopened.action_report(&mut fresh);
                assert_eq!(fresh[25..], [0; 3]);
                action[25..].copy_from_slice(&[1, 2, 3]);
                w.action_report(&mut action);
                assert_eq!(action[25..], [1, 2, 3]);
            }
        }
        assert!(w.wild.action.crouched);
        assert_eq!(w.depth_floor(), y - 2);
        w.step_tick(0., false);
        camp_action(&mut w, 266);
        assert!(w.queue_down());
        w.step_tick(0., false);
        wait(&mut w, 36);
        assert_eq!(w.depth_floor(), y);
        assert!(w.is_grounded());
        camp_action(&mut w, 266);
        assert_eq!(w.roots.timber, 6);
        assert!(!w.roots_frame(6)[3..7].contains(&266));
        for _ in 0..30 {
            assert!(w.queue_down());
            w.step_tick(0., false);
        }
        assert!(w.wild.action.crouched && w.blocked(w.x,w.y+0.04));
        assert_eq!(w.depth_floor(), y);
    }
    #[test]
    fn cabin_receipt_healing_home_and_damage() {
        let key = WorldKey {
            id: [19; 16],
            seed: 40101,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_deep_country(key, 91).unwrap();
        wait(&mut w, 20);
        let spawn = w.original_bank();
        let stall = w.roots_frame(3)[19];
        w.roots.timber = 9;
        camp_action(&mut w, 163);
        let old = w.roots_frame(3)[1];
        w.inventory[2] = 1;
        assert!(!w.roots_use(91, old as u32, 165));
        w.inventory[2] = 0;
        camp_action(&mut w, 165);
        camp_action(&mut w, 165);
        for step in 1..50 {
            let target = spawn.0 + step;
            travel(&mut w, target);
            if w.roots_frame(6)[3..7].contains(&215) {
                break;
            }
        }
        let x = w.x.floor() as i32;
        let y = w.depth_floor();
        eprintln!("Tiny40101 spawn {spawn:?}, stall {stall}, camp {x},{y}");
        let cost = w.roots_frame(6);
        assert_eq!(&cost[22..24], &[6, 3]);
        let before = w.encode_save();
        w.qa_force_reject_edits = true;
        assert!(!w.roots_use(91, cost[1] as u32, 215));
        w.qa_force_reject_edits = false;
        assert_eq!(before, w.encode_save());
        camp_action(&mut w, 215);
        assert!(w.cabin_ready(x, y));
        let beam = |world: &VesperWorld| {
            let offset = x - world.x.floor() as i32;
            let row = y - 2 - world.y.floor() as i32 + 12;
            (world.strata_frame(offset)[(row / 4) as usize] >> ((row % 4) * 8)) & 255
        };
        assert_eq!(beam(&w), 19);
        assert_eq!((w.roots.timber, w.inventory[2]), (2, 1));
        camp_action(&mut w, 218);
        assert_eq!(w.roots_frame(3)[19], stall);
        w.hearth_damage(70);
        w.inventory[1] = 1;
        camp_action(&mut w, 220);
        assert_ne!(w.roots_frame(6)[26] & 2, 0);
        assert_eq!(beam(&w), 22);
        camp_action(&mut w, 221);
        assert_eq!(
            (w.roots.hearth.hp, w.roots.timber, w.inventory[1]),
            (85, 0, 0)
        );
        let bytes = w.encode_save();
        let mut r = VesperWorld::decode_save(&bytes, 92).unwrap();
        assert_eq!(r.encode_save(), bytes);
        assert_eq!(r.roots_frame(6)[17], 1);
        assert_eq!(beam(&r), 20);
        assert_eq!(r.roots_frame(6)[26] & 2, 0);
        let mut damaged = r.clone();
        camp_action(&mut damaged, 224);
        assert_eq!(damaged.roots_frame(6)[17], 3);
        assert_eq!(beam(&damaged), 18);
        damaged.hearth_damage(100);
        camp_action(&mut damaged, 160);
        assert_eq!(damaged.x.floor() as i32, spawn.0);
        r.hearth_damage(100);
        camp_action(&mut r, 160);
        assert_eq!(r.x.floor() as i32, x);
        camp_action(&mut r, 219);
        assert_eq!(r.home(), spawn);
        camp_action(&mut r, 217);
        assert_eq!(r.roots.timber, 2);
        assert!(!r.panel(x, y - 1) && !r.panel(x, y - 2));
        assert_eq!(r.tile(x, y - 3), TILE_EARTH);
    }
    fn shaft() -> VesperWorld {
        let mut w = world(8);
        let p = w.roots_frame(2);
        assert_ne!(p[16], 0);
        eprintln!("spawn {} {} {p:?}", w.x, w.y);
        travel(&mut w, p[21]);
        for _ in 0..8 {
            if w.depth_floor() == p[22] {
                break;
            }
            act(&mut w, 144);
            wait(&mut w, 25);
        }
        act(&mut w, 145);
        assert!(w.roots.drift.pending.is_empty());
        w
    }
    #[test]
    fn buried_by_an_unbraced_cut() {
        let mut w = shaft();
        let p = w.roots_frame(2);
        act(&mut w, 146);
        let stock = w.inventory;
        travel(&mut w, p[15]);
        eprintln!("under sand at {} {} {:?}", w.x, w.y, w.roots_frame(2));
        wait(&mut w, 300);
        assert_eq!(w.roots.hearth.hp, 0);
        assert!(!w.blocked(w.x, w.y));
        let saved = w.encode_save();
        let mut w = VesperWorld::decode_save(&saved, 2).unwrap();
        act(&mut w, 160);
        wait(&mut w, 50);
        assert!(w.roots.drift.pending.is_empty());
        let mut w = VesperWorld::decode_save(&w.encode_save(), 3).unwrap();
        eprintln!("spawn recovery {} {} {:?}", w.x, w.y, w.roots_frame(3));
        for x in 1..=3 {
            travel(&mut w, x);
            eprintln!("recovery {} {} {:?}", w.x, w.y, w.roots_frame(3));
        }
        act(&mut w, 161);
        assert_eq!(stock, w.inventory);
        assert!(!w.roots_frame(3)[3..7].contains(&161));
    }

    #[test]
    fn same_cut_side_step_and_timber_brace() {
        let mut w = shaft();
        let mut b = w.clone();
        let p = w.roots_frame(2);
        act(&mut w, 146);
        travel(&mut w, p[15]);
        assert!(w.roots_frame(2)[18] > 0);
        travel(&mut w, p[21]);
        wait(&mut w, 320);
        assert_eq!(w.roots.hearth.hp, 100);
        assert!(w.roots.drift.steps > 0);
        b.roots.timber = 2; // Isolated material test stock.
        act(&mut b, 150);
        let (x, y) = (p[21], p[22] - 1);
        assert_eq!(b.layer(x, y, b.surface(x)), 18);
        assert_eq!(b.tile(x, y), TILE_AIR);
        act(&mut b, 147);
        act(&mut b, 146);
        let mut b = VesperWorld::decode_save(&b.encode_save(), 2).unwrap();
        assert_eq!(b.layer(x, y, b.surface(x)), 18);
        act(&mut b, 151);
        assert_eq!(b.tile(x, y), TILE_AIR);
        assert_eq!(b.layer(x, y, b.surface(x)), 16);
        travel(&mut b, p[15]);
        wait(&mut b, 320);
        assert_eq!(b.roots.hearth.hp, 100);
        assert_eq!(b.roots.drift.steps, 0);
        act(&mut b, 148);
        assert_eq!(b.roots.timber, 2);
        wait(&mut b, 115);
        assert_eq!(b.roots_frame(2)[14], 1);
        act(&mut b, 149);
        travel(&mut b, p[21]);
        wait(&mut b, 300);
        assert!(b.roots.hearth.hp > 0);
        assert!(b.roots.drift.pending.is_empty());
        for _ in 0..6 {
            act(&mut b, 153);
        }
        assert_eq!(b.depth_floor(), b.surface(x));
    }

    fn loose(w: &mut VesperWorld, x: i32, y: i32) {
        assert!(w.change_tile(x, y, TILE_EARTH));
        w.roots.drift.set((x, y), LOOSE);
    }
    // Fixture setup goes through the actual tile journal. Support removal
    // is the only wakeup and the fixed-step solver does all subsequent work.
    fn trench(x: i32, n: i32, reverse: bool) -> VesperWorld {
        let mut w = world(8);
        for col in x - 1..=x + n {
            for y in 19..=43 {
                if col == x - 1 || col == x + n || y == 43 || y == 30 {
                    assert!(w.change_tile(col, y, TILE_STONE));
                } else if y < 30 {
                    loose(&mut w, col, y);
                } else {
                    assert!(w.change_tile(col, y, TILE_AIR));
                }
            }
        }
        w.roots.active = true;
        for i in 0..n {
            assert!(w.change_tile(if reverse { x + n - 1 - i } else { x + i }, 30, TILE_AIR));
        }
        w
    }
    #[test]
    fn unstable_gallery_warns_until_the_support_column_lands() {
        let mut w = trench(-12, 1, false);
        w.x = -11.5;
        w.y = 19.0 - 0.722;
        assert!(w.is_grounded());
        assert_eq!(w.wild_frame()[20], -1);
        // Restoring support cancels the warning without waiting on a timer.
        assert!(w.change_tile(-12, 30, TILE_STONE));
        assert!(w.wild_frame()[20] >= 0);
        assert!(w.change_tile(-12, 30, TILE_AIR));
        assert_eq!(w.wild_frame()[20], -1);
        wait(&mut w, 1500);
        assert!(w.is_grounded());
        assert!(w.wild_frame()[20] >= 0);
    }

    fn settled(w: &VesperWorld, x: i32, n: i32) {
        assert!(w.roots.drift.pending.is_empty());
        assert!(w.roots.drift.queue.is_empty());
        let count = w
            .roots
            .drift
            .marks
            .values()
            .filter(|&&v| v & LOOSE != 0)
            .count();
        assert_eq!(count as i32, n * 11);
        for col in x..x + n {
            for y in 19..43 {
                let t = if y < 32 { TILE_AIR } else { TILE_EARTH };
                assert_eq!(w.tile(col, y), t, "({col}, {y})");
                assert_eq!(w.sand((col, y)), y >= 32);
            }
        }
    }
    #[test]
    fn eleven_units_and_reversed_neighbor_excavation_across_chunk_corners() {
        for x in [11, 31, 32, -33, -32, -1] {
            let mut a = trench(x, 1, false);
            wait(&mut a, 320);
            settled(&a, x, 1);
            let mut b = trench(x, 2, false);
            let mut c = trench(x, 2, true);
            wait(&mut b, 320);
            wait(&mut c, 320);
            settled(&b, x, 2);
            assert_eq!(b.encode_save(), c.encode_save());
        }
    }
    #[test]
    fn midair_reload_and_presentation_rates_agree() {
        let mut expected = None;
        for rate in [30, 60, 90, 120] {
            let mut w = trench(-33, 2, false);
            let mut debt = 0;
            for frame in 0..6 * rate {
                debt += 60;
                while debt >= rate {
                    w.step_tick(0., false);
                    debt -= rate;
                }
                if frame == 2 * rate && rate != 60 {
                    assert!(!w.roots.drift.pending.is_empty());
                    assert!(w.roots.drift.steps > 0);
                    w = VesperWorld::decode_save(&w.encode_save(), 2).unwrap();
                }
            }
            settled(&w, -33, 2);
            let saved = w.encode_save();
            assert_eq!(expected.get_or_insert(saved.clone()), &saved);
        }
    }
    #[test]
    fn broad_frontier_carries_work_over() {
        let mut w = trench(30, 120, false);
        let mut peak = 0;
        for _ in 0..350 {
            let before = w.roots.drift.steps;
            w.step_tick(0., false);
            let d = &w.roots.drift;
            peak = peak.max(d.pending.len());
            assert!(d.steps - before <= 96);
            assert_eq!(d.pending.len(), d.queue.len());
            assert!(peak <= CAP);
        }
        eprintln!("peak active sand across 120 columns: {peak}");
        assert!(peak > 96);
        settled(&w, 30, 120);
    }
    #[test]
    fn mining_just_before_landing_requires_clear_line_and_awards_once() {
        let mut w = world(8);
        wait(&mut w, 8);
        w.roots.active = true;
        let y = w.depth_floor();
        let x = w.x.floor() as i32 + 3;
        loose(&mut w, x, y - 2);
        w.wake_sand((x, y - 2), 5);
        wait(&mut w, 4);
        assert!(w.change_tile(x - 1, y - 2, TILE_STONE));
        assert!(w.change_tile(x - 1, y - 1, TILE_STONE));
        assert!(!w.mine(1, 1, x, y - 2));
        assert!(w.change_tile(x - 1, y - 2, TILE_AIR));
        assert!(w.change_tile(x - 1, y - 1, TILE_AIR));
        assert!(w.mine(1, 2, x, y - 2));
        assert!(!w.mine(1, 3, x, y - 2));
        wait(&mut w, 120);
        assert_eq!(w.inventory[2], 1);
        assert_eq!(w.tile(x, y - 1), TILE_AIR);
        assert!(w.roots.drift.pending.is_empty());
    }
    #[test]
    fn static_water_and_lamps_are_not_fall_destinations() {
        let mut w = world(8);
        w.roots.active = true;
        let x = (-500..500).find(|&x| w.wet((x, w.surface(x) - 1))).unwrap();
        let mut y = w.surface(x) - 1;
        while w.wet((x, y - 1)) {
            y -= 1;
        }
        assert!(w.open_dry((x, y - 1)));
        loose(&mut w, x, y - 2);
        w.wake_sand((x, y - 2), 5);
        wait(&mut w, 10);
        assert!(w.sand((x, y - 1)));
        assert!(w.wet((x, y)));
        assert_eq!(w.tile(x, y), TILE_AIR);
        let (a, b) = (14, w.surface(14) - 1);
        assert!(w.change_tile(a, b, TILE_LUMEN));
        loose(&mut w, a, b - 3);
        w.wake_sand((a, b - 3), 5);
        wait(&mut w, 7);
        let mut w = VesperWorld::decode_save(&w.encode_save(), 2).unwrap();
        wait(&mut w, 20);
        assert!(w.is_placed_lumen(a, b));
        assert!(w.sand((a, b - 1)));
        assert!(w.roots.drift.pending.is_empty());
    }
    #[test]
    fn reopening_sealed_cut_wakes_only_loose_material() {
        let mut w = shaft();
        let p = w.roots_frame(2);
        let (x, y) = (p[15], p[16]);
        act(&mut w, 146);
        assert_eq!(w.place(1, 1, x, y, TILE_EARTH), PLACE_READY);
        wait(&mut w, 180);
        assert_eq!(w.roots.drift.steps, 0);
        assert!(w.mine(1, 2, x, y));
        wait(&mut w, 180);
        assert!(w.roots.drift.steps > 0);
        assert!(w.roots.drift.pending.is_empty());
    }
}
