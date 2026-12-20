//! Fixed-cost, terrain-led waterworks for the western Classic catchment.
//! Plans use immutable terrain. Only hydraulic inspection consults live edits.
use crate::fluid::{FluidCell, FluidGrid, FluidKind, LIQUID_MAX};
use crate::vesper_world::{VesperWorld, TILE_AIR, TILE_EARTH, TILE_MOSS, TILE_STONE};

pub type Cell = (i32, i32);

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(u8)]
pub enum Family {
    HighLeat = 1,
    DrownedOrchard = 2,
    DryEngine = 3,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(u8)]
pub enum Fault {
    Ready = 0,
    MissingBase = 1,
    BlockedWheel = 2,
    NeedsRepair = 3,
    BlockedInlet = 4,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Status {
    /// Connected sockets, bit 0 for a, bit 1 for b.
    pub route: u8,
    /// Water units at the receiver from a single metered spring pulse.
    pub flow: u16,
    pub fault: Fault,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Site {
    pub id: u64,
    pub family: Family,
    pub x: i32,
    pub y: i32,
    pub a: Cell,
    pub b: Cell,
    pub source: Cell,
    /// Sign of the horizontal offset from the wheel to the intake.
    pub side: i32,
}

impl Site {
    pub fn place_a(self) -> bool {
        self.family != Family::DrownedOrchard
    }
    pub fn place_b(self) -> bool {
        self.family == Family::HighLeat
    }
    pub fn inspect(self, w: &VesperWorld) -> Status {
        self.with_supply(w, LIQUID_MAX)
    }
    /// AG can rate the race with the actual available spring volume. Report
    /// a disconnected or dry race without committing stock or consuming water.
    pub fn with_supply(self, w: &VesperWorld, supply: u16) -> Status {
        inspect(self, w, supply)
    }
    pub fn is_drain(self, x: i32, y: i32) -> bool {
        (!self.place_a() && self.a == (x, y)) || (!self.place_b() && self.b == (x, y))
    }
}

// Spatial streams are part of the save contract. Two's complement signed keys,
// wrapping SplitMix64 finalizer, no dependence on a runtime hash or RNG cursor.
fn mix(mut z: u64) -> u64 {
    z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    z ^ (z >> 31)
}
const WATERWORKS_V1: u64 = 0x5741_5445_5257_4b01;
const PRIORITY: u64 = 0x5052_494f_5249_5459;
const WEATHERING: u64 = 0x5343_454e_4552_5901;

/// Only immutable generator fields cross this boundary. A missing column means
/// the candidate is unknown, never that a chunk is empty or air.
pub trait Catchment {
    fn seed(&self) -> i64;
    fn generation(&self) -> u32;
    fn elevation(&self, x: i32) -> Option<i32>;
}
impl Catchment for VesperWorld {
    fn seed(&self) -> i64 {
        self.seed
    }
    fn generation(&self) -> u32 {
        1
    } // Classic
    fn elevation(&self, x: i32) -> Option<i32> {
        Some(self.surface(x))
    }
}

const FIRST: i32 = -84;
const LAST: i32 = -20;
const HALO: i32 = 8;
const LEN: usize = (LAST - FIRST + 1 + 2 * HALO) as usize;

/// One owner in the western watershed. Query at most 81 columns, score at
/// most 130 proposals, keep one winner even when it crosses a chunk seam.
/// No safe three-column shelf => no optional works, no terrain replacement.
pub fn western(w: &impl Catchment) -> Option<Site> {
    let mut heights = [None; LEN];
    for (i, elevation) in heights.iter_mut().enumerate() {
        *elevation = w
            .elevation(FIRST - HALO + i as i32)
            .filter(|h| h.abs_diff(0) < 1_000_000);
    }
    let domain = mix(mix(w.seed() as u64 ^ WATERWORKS_V1) ^ w.generation() as u64);
    let mut best = None;
    for x in FIRST..=LAST {
        for side in [-1, 1] {
            let get = |i: i32| heights[(x + side * i - FIRST + HALO) as usize];
            let (Some(y), Some(p), Some(q), Some(bank), Some(up), Some(down)) =
                (get(0), get(1), get(2), get(3), get(HALO), get(-HALO))
            else {
                continue;
            };
            if p != y || q != y {
                continue;
            }
            let family = if bank == y - 1 && up <= y - 2 {
                Family::HighLeat
            } else if bank == y && up < y && down < y {
                Family::DrownedOrchard
            } else if bank == y && up <= y {
                Family::DryEngine
            } else {
                continue;
            };
            let id =
                mix(mix(domain ^ x as i64 as u64) ^ ((family as u64) << 1) ^ u64::from(side > 0));
            // Prefer the more restrictive high ledge and bowl over a common
            // terrace, but avoid always selecting the steepest possible place.
            let weight = match family {
                Family::HighLeat => 4,
                Family::DrownedOrchard => 3,
                Family::DryEngine => 1,
            };
            let key = (mix(id ^ PRIORITY) / weight, x, side);
            if matches!(best,Some((k,_)) if k <= key) {
                continue;
            }
            let at = |i: i32, dy: i32| (x + side * i, y + dy);
            let (source, a, b) = match family {
                Family::HighLeat => (at(3, -2), at(2, -1), at(1, -1)),
                Family::DrownedOrchard => (at(2, -1), at(1, 0), at(3, 0)),
                Family::DryEngine => (at(2, -2), at(2, -1), at(1, 0)),
            };
            best = Some((
                key,
                Site {
                    id,
                    family,
                    x,
                    y,
                    a,
                    b,
                    source,
                    side,
                },
            ));
        }
    }
    best.map(|(_, site)| site)
}

impl Site {
    pub fn weathering(self, piece: i32) -> u64 {
        mix(self.id ^ WEATHERING ^ mix(piece as i64 as u64))
    }
    pub fn overlaps(self, left: i32, width: u32) -> bool {
        let end = self.x + 3 * self.side;
        self.x.max(end) >= left
            && i64::from(self.x.min(end)) < i64::from(left) + i64::from(width)
            && width > 0
    }
}

fn inspect(s: Site, w: &VesperWorld, supply: u16) -> Status {
    let tile = |(x, y): Cell| w.tile(x, y);
    let solid = |p| tile(p) != TILE_AIR;
    let open = |p: Cell, place: bool| {
        if place {
            matches!(tile(p), TILE_MOSS | TILE_EARTH | TILE_STONE) && solid((p.0, p.1 + 1))
        } else {
            !solid(p) && solid((p.0, p.1 + 1))
        }
    };
    let route = u8::from(open(s.a, s.place_a())) | (u8::from(open(s.b, s.place_b())) << 1);
    let stop = |fault| Status {
        route,
        flow: 0,
        fault,
    };
    if !solid((s.x, s.y)) {
        return stop(Fault::MissingBase);
    }
    if solid((s.x, s.y - 1)) || solid((s.x, s.y - 2)) {
        return stop(Fault::BlockedWheel);
    }
    if solid(s.source)
        || !solid((
            s.source.0,
            s.source.1 + if s.family == Family::DryEngine { 2 } else { 1 },
        ))
    {
        return stop(Fault::BlockedInlet);
    }
    if route == 0 {
        return stop(Fault::NeedsRepair);
    }
    let flow = s.pulse(w, route, supply);
    if flow == 0 {
        return stop(Fault::BlockedInlet);
    }
    Status {
        route,
        flow,
        fault: Fault::Ready,
    }
}

impl Site {
    /// Pressure test of the four-column lined mill race, not a swimming
    /// volume. Run only after terrain edits or when validating station use.
    /// The caller owns water supply. A spring packet is injected once, can
    /// never be counted twice, and an empty supply yields no output. Classic
    /// has no saved free water, so inspect() rates one design pulse. The
    /// decorative Lanternfen waterfall is never sampled.
    fn pulse(self, w: &VesperWorld, route: u8, supply: u16) -> u16 {
        if supply == 0 || route == 0 {
            return 0;
        }
        // Local x runs from the wheel (0) to the outer wall (3). Local
        // rows are axle, knee, ground, subsoil. Gravity is positive y.
        let mut race = FluidGrid::new(4, 4);
        for col in 0..4 {
            for row in 0..4 {
                let solid = w.tile(self.x + self.side * col, self.y - 2 + row) != TILE_AIR;
                if solid {
                    race.set_solid(col as usize, row as usize, true);
                }
            }
        }
        let sx = self.source.0.abs_diff(self.x) as usize;
        let sy = (self.source.1 - self.y + 2) as usize;
        race.set_fluid(sx, sy, FluidCell::water(supply));
        let initial = race.total_mass(FluidKind::Water);
        // Receivers differ by architecture. The high leat's lower penstock
        // only fills behind a dam. The orchard has two buried drain mouths.
        // The engine's spring can skim a raised lip or enter a cut sump.
        let ports = match self.family {
            Family::HighLeat => [(1, 0), (2, 1)],
            Family::DrownedOrchard => [(1, 2), (3, 2)],
            Family::DryEngine => [(1, 0), (1, 2)],
        };
        let mut delivered = 0;
        for _ in 0..8 {
            race.step();
            for (i, (x, y)) in ports.into_iter().enumerate() {
                if route & (1 << i) == 0 {
                    continue;
                }
                let amount = race.cell(x, y).amount;
                if amount > 0 {
                    delivered += amount;
                    race.set_fluid(x, y, FluidCell::EMPTY);
                }
            }
        }
        debug_assert_eq!(
            initial,
            race.total_mass(FluidKind::Water) + u64::from(delivered)
        );
        delivered
    }
}
