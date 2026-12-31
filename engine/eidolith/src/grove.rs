//! GRV1 — Continental woody understorey. Trees occupy the rear plane: a
//! player can walk past one, but a foreground wall blocks the axe. Only
//! deliberate changes live in the journal. Roots own trees across seams.
use crate::{
    genesis::Matter,
    vesper_world::{VesperWorld, HZ, TILE_AIR, TILE_BEDROCK, TILE_LUMEN, TILE_MOSS},
    worldforge::{terrain::TerrainProfile, world_plan::UndergroundBiomeId},
};
use std::collections::BTreeMap;

pub(crate) mod arbor;
mod bower;
mod owl;
mod sporelight;

type Root = (i32, i32);
const STUMP_WAIT: i64 = 20 * 60 * HZ;
const CAP: usize = 1024;
const FALL: i64 = 20;
const SAPLING: u8 = 1;
const MATURE: u8 = 2;
const ANCIENT: u8 = 3;
const FALLING: u8 = 4;
const LOGS: u8 = 5;
const STUMP: u8 = 6;
const STAIR: u8 = 7;
const FEED_GILLS: i32 = 136;

// Habitat discriminant + 1 in the packet, never an atlas index. Heartwood
// density controls bite count, sawn length controls usable timber. Vigorous
// species put out a second shoot sooner than mineralized or frozen wood.
#[derive(Clone, Copy)]
struct Grain {
    density: u8,
    boards: u8,
    seconds: i64,
}
const fn grain(density: u8, boards: u8, seconds: i64) -> Grain {
    Grain {
        density,
        boards,
        seconds,
    }
}
const WOOD: [Grain; 20] = [
    grain(5, 11, 88), // Orbit arbor
    grain(3, 9, 36),  // Mist pear
    grain(3, 10, 48), // Sail cedar
    grain(4, 11, 63), // Belfry plane
    grain(4, 10, 68), // Fork ash
    grain(3, 9, 40),  // Tide mangrove
    grain(4, 10, 74), // Abyss fan
    grain(3, 9, 45),  // Wickwillow
    grain(4, 10, 56), // Chime acacia
    grain(3, 8, 65),  // Cistern tree
    grain(4, 10, 70), // Frost larch
    grain(3, 10, 38), // Banner poplar
    grain(3, 11, 51), // Moon fir
    grain(5, 12, 82), // Cathedral root
    grain(3, 8, 32),  // Bellcap giant
    grain(4, 9, 62),  // Glasswood
    grain(3, 9, 48),  // Hush yew
    grain(4, 10, 61), // Archive fig
    grain(4, 10, 79), // Coalroot
    grain(5, 11, 90), // Cinder cypress
];

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Stem {
    species: u8,
    stage: u8,
    hp: u8,
    lean: i8,
    yield_left: u8,
    due: i64,
}
impl Stem {
    fn grain(self) -> Grain {
        WOOD[self.species as usize - 1]
    }
    fn height(self) -> i32 {
        match self.stage {
            SAPLING => 2,
            MATURE => 4,
            ANCIENT => 6,
            _ => 1,
        }
    }
    fn limit(self) -> u8 {
        self.grain().density + if self.stage == ANCIENT { 2 } else { 0 }
    }
    fn mature(species: u8, ancient: bool, lean: i8) -> Self {
        let mut t = Self {
            species,
            stage: if ancient { ANCIENT } else { MATURE },
            lean,
            hp: 0,
            due: 0,
            yield_left: 0,
        };
        t.hp = t.limit();
        t.yield_left = t.grain().boards + if ancient { 2 } else { 0 };
        t
    }
    fn valid(self) -> bool {
        if !(1..=20).contains(&self.species) || !matches!(self.lean, -1 | 1) || self.due < 0 {
            return false;
        }
        match self.stage {
            MATURE | ANCIENT => {
                self.due == 0
                    && (1..=self.limit()).contains(&self.hp)
                    && self.yield_left
                        == self.grain().boards + if self.stage == ANCIENT { 2 } else { 0 }
            }
            SAPLING | STUMP => self.hp == 0 && self.due > 0 && self.yield_left == 0,
            LOGS | FALLING => {
                self.hp == 0
                    && (self.due > 0) == (self.stage == FALLING)
                    && (1..=self.grain().boards + 2).contains(&self.yield_left)
            }
            STAIR => self.due == 0 && self.hp == 0 && self.yield_left == 0,
            _ => false,
        }
    }
}

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Grove {
    ingredients: u8,
    axe: u8,
    wear: u8,
    seeds: u8,
    next_bite: i64,
    stems: BTreeMap<Root, Stem>,
}
impl Grove {
    /// 18-byte header + at most 1024 records of 21 bytes. Enclosing world
    /// save provides identity, clock and checksum. No unbounded allocation.
    pub fn encode(&self) -> Vec<u8> {
        let mut b = Vec::with_capacity(18 + 21 * self.stems.len());
        b.extend(*b"GRV1");
        b.extend([self.ingredients, self.axe, self.wear, self.seeds]);
        b.extend(self.next_bite.to_be_bytes());
        b.extend((self.stems.len() as u16).to_be_bytes());
        for (&(x, y), t) in &self.stems {
            b.extend(x.to_be_bytes());
            b.extend(y.to_be_bytes());
            b.extend([t.species, t.stage, t.hp, t.lean as u8, t.yield_left]);
            b.extend(t.due.to_be_bytes());
        }
        b
    }
    pub fn decode(b: &[u8]) -> Result<Self, &'static str> {
        if b.len() < 18 || &b[..4] != b"GRV1" {
            return Err("bad grove header");
        }
        let n = u16::from_be_bytes([b[16], b[17]]) as usize;
        if n > CAP || b.len() != 18 + 21 * n {
            return Err("bad grove size");
        }
        let mut g = Self {
            ingredients: b[4],
            axe: b[5],
            wear: b[6],
            seeds: b[7],
            next_bite: i64::from_be_bytes(b[8..16].try_into().unwrap()),
            ..Self::default()
        };
        if g.ingredients > 7
            || g.axe > 2
            || g.wear > g.axe * 24
            || g.seeds > 99
            || g.next_bite < 0
            || (g.axe != 0 && g.ingredients != 0)
            || (g.axe == 0 && (g.next_bite != 0 || g.seeds != 0 || n != 0))
        {
            return Err("bad grove equipment");
        }
        for r in b[18..].chunks_exact(21) {
            let x = i32::from_be_bytes(r[..4].try_into().unwrap());
            let y = i32::from_be_bytes(r[4..8].try_into().unwrap());
            let t = Stem {
                species: r[8],
                stage: r[9],
                hp: r[10],
                lean: r[11] as i8,
                yield_left: r[12],
                due: i64::from_be_bytes(r[13..21].try_into().unwrap()),
            };
            if !(-65536..65536).contains(&x)
                || !(-4096..4096).contains(&y)
                || !t.valid()
                || g.stems
                    .last_key_value()
                    .is_some_and(|(&last, _)| last >= (x, y))
            {
                return Err("bad tree record");
            }
            g.stems.insert((x, y), t);
        }
        Ok(g)
    }
}

fn hash(mut z: u64) -> u64 {
    z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    z ^ (z >> 31)
}
fn id(seed: i64, (x, y): Root) -> u64 {
    hash(hash(seed as u64 ^ 0x4752_5631_0000_0002) ^ ((x as u32 as u64) << 32) ^ y as u32 as u64)
}
fn wood_ground(t: u8) -> bool {
    !matches!(t, TILE_AIR | TILE_BEDROCK | TILE_LUMEN)
}

impl VesperWorld {
    // GRV1 has no seed pouch before the first axe. Full or absent pouches
    // never prevent a lamp lift or consume either of the two moss beds.
    pub(crate) fn collect_goldroot_seed(&mut self) {
        let grove = &mut self.roots.grove;
        if grove.axe != 0 && grove.seeds < 99 {
            grove.seeds += 1;
            self.roots.serial = self.roots.serial.wrapping_add(1);
        }
    }

    fn grove_foot(&self) -> Root {
        (self.x.floor() as i32, (self.y + 0.72).round() as i32)
    }

    // Priority uses a two-column halo independent of player edits and query
    // order. On Deep Country an open approach outranks a reserved column:
    // the protected plateau or descent cannot win and suppress all its
    // neighbours. Trunks stay in the rear plane. V1 retains its exact rank.
    pub(crate) fn root_owner(&self, x: i32) -> bool {
        let plan = self.world_plan();
        let rank = |i| {
            let approach = plan.is_some_and(|p| {
                p.reserved_surface_y(i).is_some() && p.reservation_at(i, p.spawn_y).is_none()
            });
            let grove=plan.and_then(|p|p.watershed.as_ref()?.atlas.as_deref())
                .is_some_and(|a| a.orchard(i));
            (!grove,!approach, id(self.seed, (i, i32::MIN)), i)
        };
        let own = rank(x);
        [-2, -1, 1, 2].iter().all(|dx| rank(x + dx) > own)
    }
    fn bare(&self, (x, y): Root, height: i32) -> bool {
        wood_ground(self.tile(x, y)) && (1..=height).all(|i| self.tile(x, y - i) == TILE_AIR)
    }
    // Only a growing stem from the journal can house the nightjar. A
    // wild fir first enters this map when hit, already below full health.
    pub(crate) fn tended_fir(&self, root: Root) -> bool {
        self.roots.grove.stems.get(&root).is_some_and(|t| {
            t.species == 13
                && (t.stage == SAPLING || matches!(t.stage, MATURE | ANCIENT) && t.hp == t.limit())
                && self.bare(root, t.height())
        })
    }

    fn grove_species(&self, (x, y): Root) -> Option<u8> {
        let key = self.continental_key()?;
        let mut habitat = self.continental_cell(x, y)?.habitat;
        // Never change V1 terrain or reroll an existing stem. In Deep Country
        // the undersides of high islands sit over four different wind belts.
        // Wide supported crowns catch seeds from that belt. Keep the exposed
        // tips and single-tile rock spires for astral wood.
        if !self.watershed_rules() && y < self.surface(x) - 8 {
            let absolute = self.absolute(y);
            let height = key.size.dimensions().1;
            if absolute < height / 4 {
                let sky = crate::wild::identity(key).world;
                habitat = sky.cell(x, absolute)?.habitat;
                if self.terrain_version() == 2
                    && absolute < height / 8
                    && [-2, -1, 0, 1, 2].iter().all(|dx| {
                        wood_ground(self.natural(x + dx, y + 1))
                            && self.natural(x + dx, y - 2) == TILE_AIR
                    })
                {
                    habitat = sky.cell(x, height / 6)?.habitat;
                }
            }
        }
        Some(habitat as u8 + 1)
    }
    // TRL1 owns the opening, both shoulders, the valve socket and the
    // vertical bore to its ledge. Reserve against the immutable site, even
    // after demolition. Existing persistent records are never discarded.
    pub(crate) fn ruin_reserved(&self, (x, y): Root) -> bool {
        if let Some(plan) = self.world_plan() {
            if plan.reservation_at(x, y + plan.y_offset).is_some() {
                return true;
            }
        }
        self.ruins().is_some_and(|plan| {
            plan.0.iter().flatten().any(|site| {
                let bottom = site.y.max(site.seat);
                x.abs_diff(site.x) <= 1 && (site.y.min(site.seat) - 2..=bottom + 2).contains(&y)
            })
        })
    }
    // This gate handles generated V2 ledges only. Deep metadata describes
    // whole zones, not individual solids. Check actual substrate and water
    // after the ordinary height and headroom checks.
    // Never infer a wet floor or unstable sand from the zone label alone.
    fn deep_ledge(&self, (x, y): Root, surface: i32, shade: u64) -> bool {
        use UndergroundBiomeId::*;
        let Some(plan) = self.world_plan() else {
            return true;
        };
        // Exposing a ceiling or replacing the soil must not mint a tree.
        if (y - 4..=y).any(|row| self.edits.contains_key(&(x, row))) {
            return false;
        }
        if y <= surface {
            return true;
        }
        let Some(ground) = self.continental_cell(x, y) else {
            return false;
        };
        let wet = self
            .continental_cell(x, y - 1)
            .is_some_and(|c| c.matter == Matter::Water);
        let biome = plan.underground_zone_at(x, y + plan.y_offset);
        let suitability = match biome {
            FloodedClayChambers if wet && ground.matter == Matter::Soil => 4096,
            FloodedClayChambers => 3050,
            UnstableSandGalleries if ground.matter == Matter::Sand => 0,
            UnstableSandGalleries => 1800,
            DeepCrystalShale if ground.matter == Matter::Stone => 3400,
            DeepCrystalShale => 2100,
            None => 4096,
        };
        shade < suitability
    }
    fn proposed_stem(&self, x: i32, foot: i32) -> Option<(Root, Stem)> {
        let (p, t) = self.natural_stem(x, foot)?;
        self.roots
            .grove
            .stems
            .range((x, p.1 - 3)..=(x, p.1 + 3))
            .next()
            .is_none()
            .then_some((p, t))
    }
    fn natural_stem(&self, x: i32, foot: i32) -> Option<(Root, Stem)> {
        if !self.root_owner(x) {
            return None;
        }
        let column = if let Some(w) = self.world_plan().and_then(|p| p.watershed.as_ref()) {
            w.column(x)?
        } else {
            TerrainProfile::new(self.continental_key()?).column(x)?
        };
        let surface = self.surface(x);
        let y = if foot.abs_diff(surface) <= 8 {
            surface
        } else {
            // One local natural ledge per view column. Never make mining a
            // new cave reroll a second trunk.
            [0, -1, 1, -2, 2, -3, 3]
                .into_iter()
                .map(|dy| foot + dy)
                .find(|&y| wood_ground(self.natural(x, y)) && self.natural(x, y - 1) == 0)?
        };
        let p = (x, y);
        let roll = id(self.seed, p);
        let orchard=self.world_plan().and_then(|p|p.watershed.as_ref()?.atlas.as_deref())
            .is_some_and(|a| y==surface && a.orchard(x));
        let shade = if orchard { 0 } else { (roll >> 40) % 4096 };
        let slope = self.surface(x - 1).abs_diff(self.surface(x + 1));
        let canopy = self.world_plan().and_then(|p| p.watershed.as_ref())
            .map_or(0, |land| land.config.canopy_bias());
        if y == surface
            && (slope > 3
                || ((self.watershed_rules()
                    || x.abs_diff(self.world_plan().map_or(0, |plan| plan.spawn_x)) > 16)
                    && (shade as i32 > 3000 + i32::from(column.moisture) / 4 + canopy
                        || (column.heat < 720 && slope > 1))))
        {
            return None;
        }
        if self.ruin_reserved(p)
            || !wood_ground(self.natural(x, y))
            || !self.bare(p, 4)
            || !self.deep_ledge(p, surface, shade)
        {
            return None;
        }
        let species = self.grove_species(p)?;
        let old = roll % 5 == 0
            && self.bare(p, 6)
            && (self.world_plan().is_none() || (5..=6).all(|i| self.natural(x, y - i) == TILE_AIR));
        let lean = if roll & 1 == 0 { -1 } else { 1 };
        Some((p, Stem::mature(species, old, lean)))
    }
    #[cfg(test)]
    pub(crate) fn test_grove_tree(&self,x:i32,y:i32)->bool {
        self.proposed_stem(x,y).is_some()
    }
    pub(crate) fn forge_tree(&self,x:i32)->bool {
        self.proposed_stem(x,self.surface(x)).is_some()
    }
    fn stem_at(&self, x: i32) -> Option<(Root, Stem)> {
        self.stem_near(x, self.grove_foot().1)
    }
    fn stem_near(&self, x: i32, foot: i32) -> Option<(Root, Stem)> {
        for (&p, &t) in self
            .roots
            .grove
            .stems
            .range((x, foot - 10)..=(x, foot + 10))
        {
            let visible = match t.stage {
                STAIR => self.tile(p.0, p.1) == TILE_MOSS,
                LOGS | FALLING => self.tile(p.0, p.1 - 1) == 0,
                _ => self.bare(p, t.height()),
            };
            if visible {
                return Some((p, t));
            }
        }
        self.proposed_stem(x, foot)
    }
    fn grove_words(&self, p: Root, t: Stem) -> [i32; 7] {
        let lean = i32::from(t.lean)
            * if t.stage == FALLING {
                (FALL + 1 - t.due.saturating_sub(self.clock_ticks)).clamp(1, FALL) as i32
            } else {
                1
            };
        [
            p.0,
            p.1,
            t.stage as i32,
            t.species as i32,
            t.hp as i32,
            lean,
            (id(self.seed, p) & 0xffff) as i32,
        ]
    }
    // The viewport reader caches immutable strips. Explicit stems are capped by
    // GRV1. Include passive growth and the actual fall pose, even on idle frames.
    pub(crate) fn grove_view_key(&self) -> [i32; 28] {
        let (cx, foot) = self.grove_foot();
        let mut stamp = u64::from(self.roots.serial);
        for (&p, &t) in &self.roots.grove.stems {
            stamp = stamp.rotate_left(13) ^ id(self.seed, p);
            for word in &self.grove_words(p, t)[2..6] {
                stamp = stamp.wrapping_mul(0x100000001b3) ^ *word as u64;
            }
        }
        let mut out = [0; 28];
        out[..6].copy_from_slice(&[
            cx.div_euclid(4) * 4,
            foot,
            stamp as i32,
            (stamp >> 32) as i32,
            self.terrain_epoch as i32,
            (self.terrain_epoch >> 32) as i32,
        ]);
        out
    }

    // VRG1 is scenery on a vacant RRT1 strip column, never a GRV1 stem.
    // Match the old sparse spacing with wrapping arithmetic on either side
    // of zero. Only winners query climate, at most one per three columns.
    fn verge_sample(&self, x: i32) -> Option<[i32; 7]> {
        let rank = |col: i32| {
            let n = (col.wrapping_mul(1103515245).wrapping_add(self.seed as i32)
                ^ col.wrapping_mul(43217)) as u32;
            ((n ^ (n >> 13)) & 0x7fff_ffff) as i32
        };
        let key = rank(x);
        if key % 8 > 1 || [-2, -1, 1, 2].into_iter().any(|d| {
            let other = rank(x + d);
            other % 8 <= 1 && (other, d) < (key, 0)
        }) {
            return None;
        }
        let ground = self.surface(x);
        let climate = self.field_region(x, ground, UndergroundBiomeId::None);
        if !(1..=8).contains(&climate) {
            return None;
        }
        // Reveal only living treatments. Wild still checks the two-column
        // reach, exposed face and payment again when a player taps Cut.
        let sprig = self.sprig_at(x, ground).unwrap_or(0);
        Some([x, ground, 0, climate, key, sprig, 0x5652_4731])
    }

    pub(crate) fn grove_view_page(&self, offset: i32) -> [i32; 28] {
        let (cx, foot) = self.grove_foot();
        let first = cx.div_euclid(4) * 4 + offset;
        let mut out = [0; 28];
        for (i, words) in out.chunks_exact_mut(7).enumerate() {
            let x = first + i as i32;
            // Keep slopes and ridgelines in view through jumps. The local
            // cave / island and any actual interaction always take precedence.
            let found = self.stem_near(x, foot).or_else(|| {
                let surface = self.surface(x);
                if (9..=96).contains(&foot.abs_diff(surface)) {
                    self.stem_near(x, surface)
                } else {
                    None
                }
            });
            if let Some((p, t)) = found {
                words.copy_from_slice(&self.grove_words(p, t));
                words[6] |= self.sporelight(p, t);
            } else if let Some(sample) = self.verge_sample(x) {
                words.copy_from_slice(&sample);
            }
        }
        out
    }

    pub fn trees_frame(&self, offset: i32) -> [i32; 28] {
        let mut out = [0; 28];
        if self.continental_key().is_none() || offset.unsigned_abs() > 128 {
            return out;
        }
        for (i, words) in out.chunks_exact_mut(7).enumerate() {
            if let Some((p, t)) = self.stem_at(self.grove_foot().0 + offset + i as i32) {
                words.copy_from_slice(&self.grove_words(p, t));
            }
        }
        out
    }

    // Look for an actual standing column from which a cut can be made.
    // Only a short dry route gets priority over the nearest canopy. This
    // survey is read-only and cannot place terrain or grant an interaction.
    fn walk_to_stem(&self, (x, y): Root, (tx, ty): Root) -> bool {
        let dx = (tx - x).signum();
        if !self.dry_footing(x, y) {
            return false;
        }
        let mut prev = y;
        for i in 1..=(tx - x).abs() {
            let col = x + i * dx;
            let floor = self.surface(col);
            if prev.abs_diff(floor) > 1 || !self.dry_footing(col, floor) {
                return false;
            }
            let low = prev.min(floor);
            if self.tile(col, low - 2) != 0
                || self.tile(col - dx, low - 2) != 0
                || self.world_plan().is_some_and(|p| {
                    p.reservations
                        .iter()
                        .any(|r| (r.left..=r.right).contains(&col))
                })
            {
                return false;
            }
            let remaining = tx.abs_diff(col);
            if remaining <= 2
                && floor.abs_diff(ty) <= 1
                && (remaining < 2 || self.tile(col + dx, floor.min(ty) - 1) == TILE_AIR)
            {
                return true;
            }
            prev = floor;
        }
        false
    }

    fn grove_target(&self) -> (Option<(Root, Stem)>, i32) {
        let (x, y) = self.grove_foot();
        let mut target = None;
        let mut guide = None;
        let mut level = None;
        let watershed = self.watershed_rules();
        let first = if watershed && id(self.seed, (x, y)) & 1 == 1 {
            -1
        } else {
            1
        };
        for d in 0i32..=24 {
            for dx in [d * first, -d * first]
                .into_iter()
                .take(if d == 0 { 1 } else { 2 })
            {
                let Some((p, t)) = self.stem_at(x + dx) else {
                    continue;
                };
                if !matches!(t.stage, MATURE | ANCIENT | LOGS | FALLING) {
                    continue;
                }
                guide.get_or_insert(dx);
                if d <= 2
                    && p.1.abs_diff(y) <= 1
                    && self.reachable(p.0, p.1 - 1)
                    && (d < 2 || self.tile(x + dx.signum(), y.min(p.1) - 1) == 0)
                {
                    target = Some((p, t));
                    break;
                }
                if watershed && d >= 2 && self.walk_to_stem((x, y), p) {
                    level = Some(dx);
                    break;
                }
                // In old, ungraded Continental starts the nearest silhouette
                // may be on a cliff. Prefer a level return path to within two
                // columns. This changes guidance only, never the root or cut.
                if self.world_plan().is_none()
                    && d > 2
                    && p.1.abs_diff(y) <= 1
                    && self.tile(p.0 - dx.signum(), y.min(p.1) - 1) == TILE_AIR
                    && (1..=d - 2).all(|i| self.bare((x + i * dx.signum(), y), 2))
                {
                    level = Some(dx);
                    break;
                }
            }
            if target.is_some()
                || level.is_some()
                || (d >= 2
                    && guide.is_some()
                    && ((!watershed && self.world_plan().is_some()) || d >= 12))
            {
                break;
            }
        }
        (
            target,
            target
                .map(|(p, _)| p.0 - x)
                .or(level)
                .or(guide)
                .unwrap_or(0),
        )
    }

    fn wood_site(&self, plant: bool) -> Option<Root> {
        let (x, y) = self.grove_foot();
        let g = &self.roots.grove;
        // In C4 return a seed to the closest legal cut site first. Keep
        // the old open-ground order as fallback, even at the stem cap.
        let replant = plant && self.terrain_version() >= crate::worldforge::watershed::COSMO_RIVER;
        let mut clearing = None;
        for d in [1i32, -1, 2, -2] {
            if !plant && d.abs() > 1 {
                continue;
            }
            let root = (x + d, y);
            let destination = if plant { root } else { (x + d, y - 1) };
            if g.stems.len() >= CAP && !g.stems.contains_key(&destination) {
                continue;
            }
            if self.ruin_reserved(root)
                || !self.bare(root, if plant { 4 } else { 3 })
                || self.grove_species(root).is_none()
                || self.x + 0.28 > (x + d) as f64 && self.x - 0.28 < (x + d + 1) as f64
                || (d.abs() > 1 && self.tile(x + d.signum(), y - 1) != 0)
            {
                continue;
            }
            if plant {
                if g.stems.get(&root).is_some_and(|t| t.stage == STUMP) {
                    return Some(root);
                }
                if (root.0 - 1..=root.0 + 1).any(|col| self.stem_at(col).is_some()) {
                    continue;
                }
            } else if g.stems.contains_key(&destination) || self.stem_at(root.0).is_some() {
                // A stair disappears when mined. Never let it overwrite a
                // buried root and erase the tree's original depletion record.
                continue;
            }
            if !replant {
                return Some(destination);
            }
            clearing.get_or_insert(destination);
        }
        clearing
    }

    // A companion may indicate only the exact stump that Plant would use.
    // Avoid even the placement scan on ordinary walks without a cut nearby.
    pub(crate) fn replant_stump(&self) -> Option<Root> {
        let g = &self.roots.grove;
        if g.seeds == 0 || g.axe == 0 {
            return None;
        }
        let (x, y) = self.grove_foot();
        if ![1, -1, 2, -2]
            .iter()
            .any(|d| g.stems.get(&(x + d, y)).is_some_and(|t| t.stage == STUMP))
        {
            return None;
        }
        let p = self.wood_site(true)?;
        g.stems.get(&p).filter(|t| t.stage == STUMP).map(|_| p)
    }

    // The new deadline is relative to this tap. A repeat can only move
    // it later, so the minimum saving also prevents double charging.
    fn gill_feeding(&self, root @ (x, y): Root) -> Option<i64> {
        let (foot, floor) = self.grove_foot();
        if floor != y || foot.abs_diff(x) > 1 || self.inventory[TILE_MOSS as usize] < 1 {
            return None;
        }
        let shoot = *self.roots.grove.stems.get(&root)?;
        let due = self
            .clock_ticks
            .saturating_add(shoot.grain().seconds * HZ / 4);
        if shoot.stage != SAPLING
            || shoot.due.saturating_sub(due) < 2 * HZ
            || !self.is_grounded()
            || self.wild.action.riding
            || self.wild.action.anchor.is_some()
            || !self.reachable(x, y - 1)
            || !self.load_bearing(foot, floor)
            || !self.load_bearing(x, y)
            || !self.open_dry((foot, floor - 1))
            || !self.velvetdeep_nurses(root, shoot)
        {
            return None;
        }
        Some(due)
    }

    pub fn grove_frame(&self, p: &mut [i32; 28]) {
        p[3..7].fill(0);
        p[15..28].fill(0);
        let g = &self.roots.grove;
        p[9] = i32::from(g.axe);
        p[10] = 0; // RRT1 Grove only. Extra seed in the live pruning offer.
        if self.continental_key().is_none() {
            return;
        }
        let (x, y) = self.grove_foot();
        let (target, guide) = self.grove_target();
        p[15] = x;
        p[16] = y;
        if let Some((root, t)) = target {
            let f = self.grove_words(root, t);
            p[15..20].copy_from_slice(&f[..5]);
            p[20] = i32::from(t.limit());
            p[21..23].copy_from_slice(&f[5..]);
            p[27] = i32::from(t.yield_left);
        }
        // A growing root has no action. Surface it only in the absence
        // of a reachable cutting target, without stealing the trunk guide.
        if target.is_none() && self.terrain_version() >= crate::worldforge::watershed::COSMO_RIVER {
            if let Some((&root, &t)) =
                g.stems
                    .range((x - 2, i32::MIN)..=(x + 2, i32::MAX))
                    .find(|(r, stem)| {
                        stem.stage == SAPLING && r.1.abs_diff(y) <= 1 && self.bare(**r, 2)
                    })
            {
                p[15..20].copy_from_slice(&self.grove_words(root, t)[..5]);
            }
        }
        p[23] = g.ingredients.into();
        p[24] = g.wear.into();
        p[25] = g.seeds.into();
        p[26] = guide;
        if !self.is_grounded() || self.roots.hearth.hp <= 0 || self.wild.hunt.is_some() {
            return;
        }
        if g.axe == 0 {
            // Three one-shot field finds. Dry banks supply windfall and
            // root fibre, flooded banks driftwood and weed. A chipped stone
            // can be lifted from the exposed footing without mining a tile.
            // Keep the three one-shot finds in place while Android publishes
            // the collection receipt. An old hit box can never become a
            // different find or a request to craft.
            if g.ingredients == 7 {
                p[6] = 123;
            } else if wood_ground(self.tile(x, y)) && self.tile(x, y - 1) == 0 {
                for (i, button) in p[3..6].iter_mut().enumerate() {
                    if g.ingredients & (1 << i) == 0 {
                        *button = 120 + i as i32;
                    }
                }
            }
            return;
        }
        let mut next = 3;
        let mut offer = |v| {
            if next < 7 {
                p[next] = v;
                next += 1;
            }
        };
        if let Some((root, t)) = target {
            if t.stage == LOGS && self.roots.timber < 999 {
                offer(125);
            }
            if matches!(t.stage, MATURE | ANCIENT)
                && g.wear > 0
                && (g.stems.len() < CAP || g.stems.contains_key(&root))
            {
                offer(124);
                // An intact, lamp-lit bracket is the only wild exception
                // to tending an existing GRV1 shoot.
                if self.terrain_version() >= crate::worldforge::watershed::COSMO_RIVER
                    && t.hp == t.limit()
                    && self.inventory[TILE_MOSS as usize]
                        <= crate::vesper_world::MAX_EDITS as i32 - 2
                    && (g.stems.get(&root) == Some(&t)
                        || (self.inventory[TILE_LUMEN as usize] < crate::vesper_world::MAX_EDITS as i32
                            && self.sporelight(root, t) & sporelight::LIT != 0))
                {
                    offer(131);
                }
            }
        }
        if g.seeds > 0 && self.wood_site(true).is_some() {
            offer(126);
        }
        if g.axe == 1 && self.roots.timber >= 3 {
            offer(128);
        }
        if self.roots.timber >= 2 && self.wood_site(false).is_some() && g.wear != 0 {
            offer(129);
        }
        if g.wear <= 6 && self.roots.timber >= 1 {
            offer(127);
        }
        // A spent tool must still have a recovery path after spending all
        // boards. A field stone and a fresh binding restore a rough edge.
        if g.wear == 0 && self.roots.timber == 0 && wood_ground(self.tile(x, y)) {
            offer(130);
        }
        // Never displace another action or feed an unselected neighbour.
        if next < 7 && p[17] == i32::from(SAPLING) && self.gill_feeding((p[15], p[16])).is_some() {
            p[next] = FEED_GILLS;
        }
        // Only a tended tree can seed a second bank without being felled.
        // Wild sporelight brackets keep their separate Lumen reward.
        if g.seeds < 99 && p[3..7].contains(&131) {
            let root = (p[15], p[16]);
            p[10] = i32::from(g.stems.contains_key(&root) && self.irrigated_cutting(root));
        }
    }

    // Front solids stop the rotation. An obstructed trunk breaks at the
    // root, leaving its complete recoverable bundle on this side of the wall.
    fn sweep_free(&self, (x, y): Root, sign: i8, height: i32) -> bool {
        (1..=height).all(|dx| {
            (1..=height).all(|dy| {
                dx * dx + dy * dy > height * height + 1
                    || self.tile(x + dx * sign as i32, y - dy) == 0
            })
        })
    }

    pub fn grove_use(&mut self, v: i32) -> bool {
        let mut p = [0; 28];
        self.grove_frame(&mut p);
        if !matches!(v, 120..=131 | FEED_GILLS) || !p[3..7].contains(&v) {
            return false;
        }
        match v {
            120..=122 => self.roots.grove.ingredients |= 1 << (v - 120),
            123 => {
                let g = &mut self.roots.grove;
                g.ingredients = 0;
                g.axe = 1;
                g.wear = 24;
            }
            124 => {
                if self.clock_ticks < self.roots.grove.next_bite {
                    return false;
                }
                let Some((root, mut tree)) = self.grove_target().0 else {
                    return false;
                };
                let reinforced = self.roots.grove.axe == 2;
                tree.hp = tree.hp.saturating_sub(if reinforced { 2 } else { 1 });
                if tree.hp == 0 {
                    let dir = match self.grove_foot().0.cmp(&root.0) {
                        std::cmp::Ordering::Less => 1,
                        std::cmp::Ordering::Greater => -1,
                        std::cmp::Ordering::Equal => tree.lean,
                    };
                    if self.sweep_free(root, dir, tree.height()) {
                        tree.lean = dir;
                    } else if self.sweep_free(root, -dir, tree.height()) {
                        tree.lean = -dir;
                    } else {
                        tree.stage = LOGS;
                    }
                    if tree.stage != LOGS {
                        tree.stage = FALLING;
                        tree.due = self.clock_ticks.saturating_add(FALL);
                    }
                }
                let g = &mut self.roots.grove;
                g.wear -= 1;
                g.next_bite = self
                    .clock_ticks
                    .saturating_add(if reinforced { 8 } else { 12 });
                g.stems.insert(root, tree);
            }
            125 => {
                let root = (p[15], p[16]);
                // Quote at pickup, including after a split load or a cold
                // restart. Only exhausting the existing pile can pay seeds.
                let seeds = if self.moonfir_lit(root) { 2 } else { 1 };
                let g = &mut self.roots.grove;
                let Some(t) = g.stems.get_mut(&root) else {
                    return false;
                };
                let n = i32::from(t.yield_left).min(999 - self.roots.timber);
                t.yield_left -= n as u8;
                self.roots.timber += n;
                if t.yield_left == 0 {
                    t.stage = STUMP;
                    t.due = self.clock_ticks.saturating_add(STUMP_WAIT);
                    g.seeds = (g.seeds + seeds).min(99);
                }
            }
            126 | 129 => {
                let Some(at) = self.wood_site(v == 126) else {
                    return false;
                };
                let Some(species) = self.grove_species(at) else {
                    return false;
                };
                let mut stem = Stem {
                    species,
                    stage: SAPLING,
                    hp: 0,
                    lean: if id(self.seed, at) & 1 == 0 { 1 } else { -1 },
                    yield_left: 0,
                    due: 0,
                };
                if v == 129 {
                    if !self.change_tile(at.0, at.1, TILE_MOSS) {
                        return false;
                    }
                    stem.stage = STAIR;
                    self.roots.timber -= 2;
                } else {
                    stem.due = self.sapling_due(at, stem, true);
                    self.roots.grove.seeds -= 1;
                }
                self.roots.grove.stems.insert(at, stem);
            }
            127 => {
                self.roots.timber -= 1;
                self.roots.grove.wear = 24 * self.roots.grove.axe;
            }
            128 => {
                self.roots.timber -= 3;
                self.roots.grove.axe = 2;
                self.roots.grove.wear = 48;
            }
            130 => self.roots.grove.wear = 8,
            FEED_GILLS => {
                let root = (p[15], p[16]);
                let Some(due) = self.gill_feeding(root) else {
                    return false;
                };
                let Some(shoot) = self.roots.grove.stems.get_mut(&root) else {
                    return false;
                };
                shoot.due = due;
                self.inventory[TILE_MOSS as usize] -= 1;
            }
            131 => {
                if self.clock_ticks < self.roots.grove.next_bite {
                    return false;
                }
                // grove_frame revalidated reach, wear, light, space in
                // GRV1 and both inventory stacks before this single cut.
                let Some((root, mut stem)) = self.stem_at(p[15]) else {
                    return false;
                };
                if root != (p[15], p[16]) {
                    return false;
                }
                // The living crown feeds the cut once. GRV1 remembers the
                // deadline and the usual growth check still needs free soil.
                let cycle = stem.grain().seconds * HZ;
                let delay = if self.velvetdeep_nurses(root, stem) {
                    cycle / 2
                } else if self.terrain_version() == crate::worldforge::watershed::UNIFIED
                    && self.roots.grove.stems.contains_key(&root)
                    && root.1 == self.surface(root.0)
                    && self.tile(root.0, root.1) == TILE_MOSS
                    && self.weather_is_rain(root.0)
                    && self.open_dry((root.0, root.1 - 1))
                    && !self.is_sheltered_at(root.0, root.1)
                    // The working millrace keeps its own seed reward and
                    // growth cycle, even before the next pasture survey.
                    && self.wheel_bed(root).is_none()
                {
                    // Capture the shower at the cut. Regrowth uses the same
                    // saved deadline after the storm passes or the roof changes.
                    cycle * 3 / 4
                } else {
                    cycle
                };
                stem.stage = SAPLING;
                stem.hp = 0;
                stem.yield_left = 0;
                stem.due = self.clock_ticks.saturating_add(delay);
                let g = &mut self.roots.grove;
                if g.stems.insert(root, stem).is_none() {
                    self.inventory[TILE_LUMEN as usize] += 1;
                }
                g.seeds += p[10] as u8;
                g.wear -= 1;
                g.next_bite = self.clock_ticks.saturating_add(12);
                self.inventory[TILE_MOSS as usize] += 2;
            }
            _ => return false,
        }
        true
    }

    // Sky trees root in their own humus over natural Aetherstone. Once
    // cut, that shallow organic bed survives only on the original support.
    fn aerial_root_mat(&self, p: Root) -> bool {
        self.roots
            .grove
            .stems
            .get(&p)
            .is_some_and(|t| matches!(t.species, 3 | 4) && matches!(t.stage, STUMP | SAPLING))
            && !self.edits.contains_key(&p)
            && self
                .continental_cell(p.0, p.1)
                .is_some_and(|c| c.matter == Matter::Aetherstone)
    }

    // A persisted cut is also a perch. GRV1 is the sole seed receipt.
    // Sky swifts and finches retain priority over a new woodland flight.
    pub(crate) fn wind_perch(&self) -> Option<(Root, i32)> {
        self.wind_carrier().map(|(at, kind, _)| (at, kind))
    }
    fn wind_carrier(&self) -> Option<(Root, i32, u64)> {
        use crate::worldforge::watershed::COSMO_RIVER;
        if self.terrain_version() < COSMO_RIVER || !self.roots.active {
            return None;
        }
        let (cx, cy) = self.grove_foot();
        self.roots
            .grove
            .stems
            .range((cx - 8, i32::MIN)..=(cx + 8, i32::MAX))
            .filter(|(_, s)| s.stage == STUMP && matches!(s.species, 3 | 4))
            .find_map(|(&p, t)| {
                let (x, y) = p;
                let kind = if t.species == 3 { 8 } else { 10 };
                (y.abs_diff(cy) <= 7
                    && (self.tile(x, y) == TILE_MOSS || self.aerial_root_mat(p))
                    && self.bare(p, 4)
                    && (1..=4).all(|j| !self.flowing(x, y - j))
                    && !self.ruin_reserved(p))
                .then_some((p, kind, id(self.seed, p)))
            })
            .or_else(|| self.owl_delivery((cx, cy)))
    }
    pub(crate) fn wind_sow(&mut self, p: Root, kind: i32) -> bool {
        use crate::worldforge::{
            cosmogenesis::CosmoMatter,
            overdrive::{AiActor, AiGoal, AiSpeciesKind, LocomotionClass},
        };
        let Some((at, expected, owner)) = self.wind_carrier() else {
            return false;
        };
        if (at, expected) != (p, kind) || self.wild.hunt.is_some() {
            return false;
        }
        let (x, y) = p;
        let mut carrier = AiActor::new(
            owner,
            AiSpeciesKind::SeedCarrier,
            LocomotionClass::Fly,
            x,
            y - 1,
        );
        carrier.tick(
            |u, v| {
                if self.tile(u, v) == TILE_MOSS {
                    CosmoMatter::Topsoil
                } else if self.aerial_root_mat((u, v)) {
                    CosmoMatter::Loam
                } else {
                    CosmoMatter::Stone
                }
            },
            &[],
        );
        if carrier.goal != AiGoal::DisperseSeed
            || carrier.seeds_planted != 1
            || !self.shoot_can_grow(p, false)
        {
            return false;
        }
        let Some(t) = self.roots.grove.stems.get_mut(&p) else {
            return false;
        };
        if t.stage != STUMP {
            return false;
        }
        t.stage = SAPLING;
        t.due = self.clock_ticks.saturating_add(t.grain().seconds * HZ);
        true
    }

    // One local habitat test at the existing growth deadline. GRV1 keeps
    // the stage and next opportunity. No parallel ecology clock or payout.
    fn shoot_can_grow(&self, p: Root, aquatic: bool) -> bool {
        use crate::worldforge::{
            overdrive::{EcoPatch, EcologySim},
            watershed::COSMO_RIVER,
        };
        if self.terrain_version() < COSMO_RIVER {
            return true;
        }
        let (x, y) = p;
        let spring = self.flowing(x, y - 1);
        let mut lamp = false;
        let mut open = true;
        for h in 1..=8 {
            if self.tile(x, y - h) != TILE_AIR {
                open = false;
                lamp |= self.is_placed_lumen(x, y - h);
                break;
            }
        }
        for sign in [-1, 1] {
            lamp |= (1..=4).any(|h| self.is_placed_lumen(x + sign, y - h));
        }
        let damp = self.weather_is_rain(x) || [-1, 1].iter().any(|d| self.flowing(x + d, y - 1));
        let soil = matches!(self.tile(x, y), 1 | 2) || self.aerial_root_mat(p);
        let patch_id = id(self.seed, p);
        let now = self.clock_ticks.max(1) as u64;
        let mut test = EcologySim::new();
        test.patches.insert(
            patch_id,
            EcoPatch {
                patch_id,
                moisture: if spring && !aquatic {
                    0
                } else if damp || spring {
                    950
                } else {
                    400
                },
                light: if lamp || open || y > self.surface(x) + 8 {
                    750
                } else {
                    120
                },
                nutrients: if soil || damp || lamp { 480 } else { 80 },
                canopy: if open { 0 } else { 800 },
                biomass: 0,
                dormant: false,
                last_tick: now - 1,
            },
        );
        test.advance_to(now).births == 1
    }
    // A direct replant can draw on the working wheel. A stump shooting
    // on its own keeps the familiar ambient pasture rate.
    // The local pasture strip can't see a coppice across the valley.
    // Give live, healthy channels the same regrowth rate there too.
    fn planting_time(&self, p: Root, species: u8, manual: bool) -> (i32, i64, i64) {
        let cycle = WOOD[usize::from(species) - 1].seconds * HZ;
        if manual && self.irrigated_cutting(p) {
            (2, cycle, cycle / 2)
        } else if manual && self.kinroot_ready() == Some(p) {
            (3, cycle, cycle * 2 / 3)
        } else if self.fresh_cutting(p) || (!manual && self.deep_root(p)) {
            (1, cycle, cycle * 3 / 4)
        } else {
            (0, cycle, cycle)
        }
    }

    // One deadline per legitimate planting or natural regrowth. GRV1
    // retains that deadline unchanged when leaving the site or reloading.
    fn sapling_due(&self, p: Root, t: Stem, manual: bool) -> i64 {
        self.clock_ticks
            .saturating_add(self.planting_time(p, t.species, manual).2)
    }

    /// IRG1 is a reading of the same target, seed and timing as Grove 126.
    /// It neither refreshes the survey nor reserves a discounted planting.
    pub(crate) fn irrigation_page(&self) -> [i32; 28] {
        let mut page = [0; 28];
        if self.terrain_version() != crate::worldforge::watershed::UNIFIED
            || self.world_session_id == 0
            || self.qa_force_reject_edits
            || self.bell.view.site.is_some()
            || self.wild.hunt.is_some()
            || self.roots.hearth.hp <= 0
            || self.roots.grove.axe == 0
            || self.roots.grove.seeds == 0
            || !self.is_grounded()
        {
            return page;
        }
        let Some(p) = self.wood_site(true) else {
            return page;
        };
        let Some(species) = self.grove_species(p) else {
            return page;
        };
        let (mode, cycle, delay) = self.planting_time(p, species, true);
        page[..7].copy_from_slice(&[
            0x49524731,
            mode,
            p.0,
            p.1,
            i32::from(species),
            cycle as i32,
            delay as i32,
        ]);
        page
    }

    pub fn grove_tick(&mut self) {
        if self.roots.grove.stems.is_empty() {
            return;
        }
        let now = self.clock_ticks;
        // Keep felling and pickup local. Only growth can cross the horizon.
        let (cx, _) = self.grove_foot();
        for (_, t) in self
            .roots
            .grove
            .stems
            .range_mut((cx - 24, i32::MIN)..=(cx + 24, i32::MAX))
        {
            if t.stage == FALLING && now >= t.due {
                t.stage = LOGS;
                t.due = 0;
            }
        }
        if now % 30 != 0 {
            return;
        }
        self.advance_groves();
        let g = &self.roots.grove;
        let pending = g
            .stems
            .range((cx - 24, i32::MIN)..=(cx + 24, i32::MAX))
            .find_map(|(&p, &t)| match t.stage {
                STAIR if self.tile(p.0, p.1) != TILE_MOSS => Some((p, t)),
                STUMP | SAPLING
                    if now >= t.due
                        && !self.ruin_reserved(p)
                        && self.bare(p, 4)
                        && !(self.x + 0.28 > p.0 as f64
                            && self.x - 0.28 < (p.0 + 1) as f64
                            && self.y + 0.72 > (p.1 - 4) as f64
                            && self.y - 0.72 < p.1 as f64) =>
                {
                    Some((p, t))
                }
                _ => None,
            });
        if let Some((p, t)) = pending {
            if t.stage == STAIR {
                self.roots.grove.stems.remove(&p);
            } else {
                self.grow_stem(p, t);
            }
        }
    }

    fn grow_stem(&mut self, p: Root, mut t: Stem) {
        debug_assert!(matches!(t.stage, STUMP | SAPLING) && self.clock_ticks >= t.due);
        if !self.shoot_can_grow(p, matches!(t.species, 6..=8)) {
            t.due = self.clock_ticks.saturating_add(180);
        } else if t.stage == STUMP {
            t.stage = SAPLING;
            t.due = self.sapling_due(p, t, false);
        } else {
            t = Stem::mature(t.species, self.deep_root(p), t.lean);
        }
        self.roots.grove.stems.insert(p, t);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{genesis::Size, worldforge::WorldKey};
    fn begin(seed: i64) -> VesperWorld {
        let key = WorldKey {
            id: [12; 16],
            seed,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_continental(key, 1).unwrap();
        for _ in 0..10 {
            w.step_tick(0., false);
        }
        assert!(w.is_grounded());
        w
    }
    fn use_verb(w: &mut VesperWorld, v: i32) {
        let p = w.roots_frame(1);
        let sid = w.world_session_id;
        assert!(
            p[3..7].contains(&v),
            "seed {} needs {v}, actual {p:?}",
            w.seed
        );
        assert!(!w.roots_use(sid + 1, p[1] as u32, v));
        assert!(w.roots_use(sid, p[1] as u32, v));
        assert!(!w.roots_use(sid, p[1] as u32, v));
    }
    fn reopen(w: &VesperWorld) -> VesperWorld {
        let bytes = w.encode_save();
        let loaded = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
        assert_eq!(loaded.encode_save(), bytes);
        assert_eq!(loaded.roots.grove, w.roots.grove);
        loaded
    }
    #[test]
    fn replant_preserves_the_clearing_for_a_home() {
        fn use_page(w: &mut VesperWorld, page: i32, verb: i32) {
            let p = w.roots_frame(page);
            assert!(p[3..7].contains(&verb), "{verb} missing in {p:?}");
            let rev = p[1] as u32;
            assert!(w.roots_use(w.world_session_id, rev, verb));
            assert!(!w.roots_use(w.world_session_id, rev, verb));
        }
        let key = WorldKey {
            id: [21; 16],
            seed: 2047400137,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_continental_versioned(
            key,
            crate::worldforge::watershed::COSMO_RIVER,
            1,
        )
        .unwrap();
        let wait = |w: &mut VesperWorld, n| {
            for _ in 0..n {
                w.step_tick(0., false);
            }
        };
        wait(&mut w, 20);
        for v in 120..=123 {
            use_verb(&mut w, v);
        }
        let tree = w.roots_frame(1);
        assert_eq!((tree[15], tree[16]), (291, 7));
        for _ in 0..tree[19] {
            use_verb(&mut w, 124);
            wait(&mut w, 15);
        }
        wait(&mut w, 24);
        use_verb(&mut w, 125);
        w = reopen(&w);
        assert_eq!(w.wood_site(true), Some((291, 7)));
        use_verb(&mut w, 126);
        assert_eq!(w.roots.grove.seeds, 0);
        assert_eq!(w.roots.grove.stems[&(291, 7)].stage, SAPLING);
        use_page(&mut w, 3, 163);
        w = reopen(&w);
        for _ in 0..2 {
            use_page(&mut w, 3, 165);
        }
        wait(&mut w, 700);
        for _ in 0..17 {
            w.step_tick(1., false);
        }
        wait(&mut w, 12);
        assert_eq!(w.grove_foot(), (294, 7));
        use_page(&mut w, 6, 215);
        use_page(&mut w, 6, 218);
        w = reopen(&w);
        assert_eq!(w.roots_frame(6)[17], 1);
        use_page(&mut w, 6, 224);
        w = reopen(&w);
        assert_eq!(w.roots_frame(6)[17], 3);
        use_page(&mut w, 6, 215);
        w = reopen(&w);
        assert_eq!(w.roots_frame(6)[17], 1);
        assert_eq!(w.roots_frame(6)[8], 4);
        assert_eq!(w.roots_frame(3)[11], 80);
    }

    #[test]
    fn gathering_keeps_bark_and_flake_on_their_original_targets() {
        let mut w = begin(8);
        assert_eq!(&w.roots_frame(1)[3..7], &[120, 121, 122, 0]);
        use_verb(&mut w, 120);
        assert_eq!(&w.roots_frame(1)[3..7], &[0, 121, 122, 0]);
        use_verb(&mut w, 121);
        w = reopen(&w);
        assert_eq!(&w.roots_frame(1)[3..7], &[0, 0, 122, 0]);
        use_verb(&mut w, 122);
        assert_eq!(&w.roots_frame(1)[3..7], &[0, 0, 0, 123]);
        use_verb(&mut w, 123);
    }

    #[test]
    fn aerial_forests_are_harvestable_without_building_a_platform() {
        let key = WorldKey {
            id: [20; 16],
            seed: 40101,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_continental_versioned(key, 2, 1).unwrap();
        for _ in 0..12 {
            w.step_tick(0., false);
        }
        for verb in 120..=123 {
            use_verb(&mut w, verb);
        }
        let (width, height) = key.size.dimensions();
        let offset = w.world_plan().unwrap().y_offset;
        let mut seen = [false; 5];
        // Survey the real upper islands. Move the observer only. The terrain,
        // inventory, trees, harvest commands and reloaded states are all live.
        for x in -width / 2 + 6..width / 2 - 6 {
            if !w.root_owner(x) {
                continue;
            }
            for abs in 8..height / 8 {
                let y = abs - offset;
                if w.natural(x, y) == TILE_AIR || w.natural(x, y - 1) != TILE_AIR {
                    continue;
                }
                let mut a = w.clone();
                a.x = f64::from(x) + 0.5;
                a.y = f64::from(y) - 0.723;
                a.vy = 0.;
                for _ in 0..12 {
                    a.step_tick(0., false);
                }
                let p = a.roots_frame(1);
                if !a.is_grounded() || p[15] != x || p[16] != y || !(1..=5).contains(&p[18]) {
                    continue;
                }
                let index = (p[18] - 1) as usize;
                if seen[index] {
                    continue;
                }
                let packet = a.trees_frame(0);
                assert_eq!(packet[3], p[18]);
                assert_eq!(reopen(&a).trees_frame(0), packet);
                for _ in 0..p[19] {
                    use_verb(&mut a, 124);
                    for _ in 0..15 {
                        a.step_tick(0., false);
                    }
                }
                for _ in 0..30 {
                    a.step_tick(0., false);
                }
                use_verb(&mut a, 125);
                let loaded = reopen(&a);
                assert!(loaded.roots.timber > 0);
                println!(
                    "species={} x={} y={} timber={}",
                    p[18], x, y, loaded.roots.timber
                );
                seen[index] = true;
                if seen.iter().all(|&v| v) {
                    return;
                }
            }
        }
        panic!("missing harvests on untouched aerial ledges: {seen:?}");
    }

    #[test]
    fn wind_birds_land_on_harvested_c4_stumps() {
        let key = WorldKey {
            id: [20; 16],
            seed: 40101,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
        for _ in 0..12 {
            w.step_tick(0., false);
        }
        for verb in 120..=123 {
            use_verb(&mut w, verb);
        }
        let (width, height) = key.size.dimensions();
        let offset = w.world_plan().unwrap().y_offset;
        let mut seen = [false; 2];
        // Survey the real upper islands. Move the observer only. The terrain,
        // inventory, trees, harvest commands and reloaded states are all live.
        for x in -width / 2 + 6..width / 2 - 6 {
            if !w.root_owner(x) {
                continue;
            }
            for abs in 8..height / 4 {
                let y = abs - offset;
                if w.natural(x, y) == TILE_AIR || w.natural(x, y - 1) != TILE_AIR {
                    continue;
                }
                let mut a = w.clone();
                a.x = f64::from(x) + 0.5;
                a.y = f64::from(y) - 0.723;
                a.vy = 0.;
                for _ in 0..12 {
                    a.step_tick(0., false);
                }
                let p = a.roots_frame(1);
                if !a.is_grounded() || p[15] != x || p[16] != y || !(3..=4).contains(&p[18]) {
                    continue;
                }
                let index = (p[18] - 3) as usize;
                if seen[index] {
                    continue;
                }
                let packet = a.trees_frame(0);
                assert_eq!(packet[3], p[18]);
                assert_eq!(reopen(&a).trees_frame(0), packet);
                for _ in 0..p[19] {
                    use_verb(&mut a, 124);
                    for _ in 0..15 {
                        a.step_tick(0., false);
                    }
                }
                for _ in 0..30 {
                    a.step_tick(0., false);
                }
                use_verb(&mut a, 125);
                let mut loaded = reopen(&a);
                let Some((pos, bird)) = loaded.wind_perch() else {
                    continue;
                };
                assert_eq!(pos, (x, y));
                let timber = loaded.roots.timber;
                let mut seen_bird = false;
                for _ in 0..167 {
                    loaded.step_tick(0., false);
                    seen_bird |= loaded.wild_frame()[1] == bird;
                }
                if !seen_bird || loaded.roots.grove.stems[&pos].stage != SAPLING {
                    continue;
                }
                let reopened = reopen(&loaded);
                assert_eq!(reopened.roots.timber, timber);
                assert_eq!(reopened.wind_perch(), None);
                assert!(loaded.roots.timber > 0);
                println!(
                    "species={} x={} y={} timber={}",
                    p[18], x, y, loaded.roots.timber
                );
                seen[index] = true;
                if seen.iter().all(|&v| v) {
                    return;
                }
            }
        }
        panic!("missing harvests on untouched aerial ledges: {seen:?}");
    }

    #[test]
    fn first_hatchet_and_first_tree() {
        let mut completed = 0;
        for seed in [8, 0, 1, 2, 3, 4, 5, 6, 7, -1, -2, -3] {
            let mut w = begin(seed);
            let (x, y) = w.grove_foot();
            let p = w.roots_frame(1);
            println!(
                "Tiny {seed} start=({x},{y}) target={:?} dx={} yield={}",
                &p[15..23],
                p[26],
                p[27]
            );
            for v in [120, 121, 122, 123] {
                use_verb(&mut w, v);
            }
            assert_eq!(w.roots.grove.wear, 24);
            if p[17] == 0 {
                continue;
            }
            let root = (p[15], p[16]);
            for i in 0..p[19] {
                if i != 0 {
                    for _ in 0..12 {
                        w.step_tick(0., false);
                    }
                }
                use_verb(&mut w, 124);
                let snap = w.encode_save();
                assert!(!w.roots_use(w.world_session_id, w.roots_frame(1)[1] as u32, 124));
                assert_eq!(snap, w.encode_save());
                w = reopen(&w);
            }
            assert_eq!(w.roots.timber, 0);
            for _ in 0..10 {
                w.step_tick(0., false);
            }
            w = reopen(&w);
            for _ in 0..10 {
                w.step_tick(0., false);
            }
            assert_eq!(w.roots.grove.stems[&root].stage, LOGS);
            let mut full = w.clone();
            full.roots.timber = 999;
            assert!(!full.grove_use(125));
            full.roots.timber -= 1;
            use_verb(&mut full, 125);
            assert_eq!(full.roots.grove.stems[&root].yield_left as i32, p[27] - 1);
            assert_eq!(full.roots.grove.seeds, 0);
            use_verb(&mut w, 125);
            w = reopen(&w);
            assert_eq!(w.roots.timber, p[27]);
            assert!(w.roots.timber >= 8);
            assert_eq!(w.roots.grove.stems[&root].stage, STUMP);
            assert_eq!(w.roots.grove.stems[&root].due - w.clock_ticks, 20 * 60 * HZ);
            assert!(!w.grove_use(125));
            println!(
                "Tiny {seed} after collection {:?} stock {}",
                &w.roots_frame(1)[3..7],
                w.roots.timber
            );
            use_verb(&mut w, 128);
            assert_eq!(w.roots.grove.wear, 48);
            if let Some(at) = w.wood_site(false) {
                use_verb(&mut w, 129);
                w = reopen(&w);
                assert_eq!(w.tile(at.0, at.1), TILE_MOSS);
                assert_eq!(w.roots.timber, p[27] - 5);
            }
            completed += 1;
        }
        assert!(completed >= 3);
    }

    #[test]
    fn wind_perch_reopens_once_and_needs_light() {
        let mut w = VesperWorld::begin_continental_versioned(
            WorldKey {
                seed: 22001,
                id: [16; 16],
                size: Size::Tiny,
            },
            4,
            41,
        )
        .unwrap();
        w.roots.active = true;
        let (cx, cy) = w.grove_foot();
        let p = (cx - 8..=cx + 8)
            .map(|x| (x, w.surface(x)))
            .find(|&p| {
                !w.ruin_reserved(p)
                    && p.1.abs_diff(cy) <= 7
                    && w.bare(p, 8)
                    && w.tile(p.0, p.1) == TILE_MOSS
            })
            .unwrap();
        w.clock_ticks = 90;
        w.roots.grove.axe = 1;
        w.roots.grove.stems.insert(
            p,
            Stem {
                species: 4,
                stage: STUMP,
                hp: 0,
                lean: 1,
                yield_left: 0,
                due: 9000,
            },
        );
        let (x, y) = p;
        assert_eq!(w.wind_perch(), Some((p, 10)));
        assert!(w.change_tile(x, y - 6, 3));
        assert!(!w.wind_sow(p, 10));
        assert!(w.change_tile(x, y - 6, TILE_AIR));
        let mut copy = reopen(&w);
        let kit = copy.inventory;
        assert_eq!(copy.wind_perch(), Some((p, 10)));
        for _ in 0..98 {
            copy.wildlife_tick();
            copy.clock_ticks += 1;
        }
        assert_eq!(copy.roots.grove.stems[&p].stage, SAPLING);
        let mut again = reopen(&copy);
        assert!(!again.wind_sow(p, 10));
        assert_eq!(again.inventory, kit);
        assert_eq!(again.roots.timber, 0);
    }
    #[test]
    fn owl_delivery_reopens_on_a_real_forest_route() {
        let key = WorldKey {
            id: [25; 16],
            seed: 83,
            size: Size::Tiny,
        };
        let mut world = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        let wait = |w: &mut VesperWorld, n| {
            for _ in 0..n {
                w.step_tick(0., false);
            }
        };
        let walk_to = |w: &mut VesperWorld, col| {
            for _ in 0..360 {
                let diff = (col as f64 + 0.5) - w.x;
                if diff.abs() < 0.06 {
                    break;
                }
                w.step_tick(diff.signum(), false);
            }
            wait(w, 12);
            assert_eq!(w.grove_foot().0, col);
            assert!(w.is_grounded());
        };
        let fell = |w: &mut VesperWorld, root| {
            let p = w.roots_frame(1);
            assert_eq!((p[15], p[16]), root);
            assert_eq!(p[18], 13);
            for _ in 0..p[19] {
                use_verb(w, 124);
                wait(w, 15);
            }
            wait(w, 30);
            use_verb(w, 125);
            assert_eq!(w.roots.grove.stems[&root].stage, STUMP);
        };
        wait(&mut world, 30);
        for verb in 120..=123 {
            use_verb(&mut world, verb);
        }
        let home = (329, 4);
        let target = (332, 4);
        walk_to(&mut world, 328);
        fell(&mut world, home);
        assert_eq!(world.wood_site(true), Some(home));
        use_verb(&mut world, 126);
        let due = world.roots.grove.stems[&home].due;
        let elapsed = due - world.clock_ticks;
        wait(&mut world, elapsed + 30);
        assert_eq!(world.roots.grove.stems[&home].stage, MATURE);
        let mut w = reopen(&world);
        walk_to(&mut w, 331);
        fell(&mut w, target);
        assert_eq!(w.wind_perch(), None);
        let stock = (w.inventory, w.roots.timber, w.roots.grove.seeds);
        wait(&mut w, 599);
        assert_eq!(w.wind_perch(), None);
        w.step_tick(0., false);
        let mut w = reopen(&w);
        let delivery = (target, 28, id(w.seed, home));
        assert_eq!(w.wind_carrier(), Some(delivery));
        assert!(!w.wind_sow(target, 10));
        let mut arrived = false;
        let mut flying = false;
        let mut last_y = i32::MIN;
        let mut blocked = None;
        for _ in 0..120 {
            w.step_tick(0., false);
            let a = w.wildlife_page(1);
            if a[1] == 28 && a[2] == target.0 * 16 + 8 {
                assert!((last_y..=target.1 * 16 - 8).contains(&a[3]));
                last_y = a[3];
                flying |= a[5] == 1;
                if a[5] == 11 {
                    assert_eq!(a[3], target.1 * 16 - 8);
                    if !arrived {
                        let mut wall = w.clone();
                        assert!(wall.change_tile(330, 0, 3));
                        assert!(!wall.wind_sow(target, 28));
                        blocked = Some(wall);
                    }
                    arrived = true;
                }
            }
        }
        assert!(flying && arrived);
        assert_eq!(w.roots.grove.stems[&target].stage, SAPLING);
        assert_eq!(w.trees_frame(1)[2], i32::from(SAPLING));
        let mut again = reopen(&w);
        assert!(!again.wind_sow(target, 28));
        wait(&mut again, 120);
        assert_eq!(
            again.roots.grove.stems[&target],
            w.roots.grove.stems[&target]
        );
        assert_eq!(
            (again.inventory, again.roots.timber, again.roots.grove.seeds),
            stock
        );
        let mut wall = blocked.unwrap();
        wait(&mut wall, 120);
        assert_eq!(wall.roots.grove.stems[&target].stage, STUMP);
        assert_eq!(wall.wind_carrier(), None);
        assert!(wall.change_tile(330, 0, TILE_AIR));
        assert_eq!(reopen(&wall).wind_carrier(), Some(delivery));
        println!(
            "OWL seed=83 home={home:?} stump={target:?} recovered once, timber={} seeds={}",
            stock.1, stock.2
        );
    }

    #[test]
    fn owl_remembers_two_cuts_and_requires_an_intact_roost() {
        // A controlled GRV1 neighbourhood on the same real ledge as
        // the full walk, to exercise eviction and competing deliveries.
        let key = WorldKey {
            id: [25; 16],
            seed: 83,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        w.x = 329.5;
        w.y = 3.28;
        w.roots.active = true;
        w.roots.grove.axe = 1;
        w.clock_ticks = 1020;
        let (home, left, right, far) = ((329, 4), (327, 5), (331, 4), (334, 3));
        for (p, collected) in [(left, 120), (right, 330), (far, 360)] {
            assert_eq!(w.grove_species(p), Some(13));
            w.roots.grove.stems.insert(
                p,
                Stem {
                    species: 13,
                    stage: STUMP,
                    hp: 0,
                    lean: 1,
                    yield_left: 0,
                    due: collected + STUMP_WAIT,
                },
            );
        }
        // A normal, generated tree is insufficient, even if intact.
        assert_eq!(w.wind_perch(), None);
        w.roots.grove.stems.insert(home, Stem::mature(13, false, 1));
        let mut w = reopen(&w);
        // Shortest route first, latest cut on ties. The newer, farther
        // site cannot evict either short flight. Block the routes in turn.
        assert_eq!(w.wind_perch(), Some((right, 28)));
        assert!(w.change_tile(330, 0, 3));
        assert_eq!(w.wind_perch(), Some((left, 28)));
        assert!(w.change_tile(328, 0, 3));
        assert_eq!(w.wind_perch(), None);
        // The western stump reaches its natural deadline, releasing
        // a slot for the still-open higher flight to the eastern stump.
        w.clock_ticks = 120 + STUMP_WAIT;
        assert_eq!(w.wind_perch(), Some((far, 28)));
        w.roots.grove.stems.get_mut(&home).unwrap().hp -= 1;
        assert_eq!(w.wind_perch(), None);
        assert!(!w.wind_sow(far, 28));
        assert_eq!(w.roots.grove.stems[&far].stage, STUMP);
    }

    // Real first axe, local logs, operated drain and an ordinary jump
    // across the notch. No inventory, sapling or river flags injected.
    fn watered_willow() -> VesperWorld {
        let key = WorldKey {
            id: [42; 16],
            seed: -121,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        let walk = |w: &mut VesperWorld, x| {
            for _ in 0..1000 {
                let dx = x as f64 + 0.5 - w.x;
                if dx.abs() < 0.06 {
                    break;
                }
                let jump = w.grove_foot() == (204, 7) && w.is_grounded();
                w.step_tick(dx.signum(), jump);
            }
            wait_by_river(w, 30);
            assert_eq!(w.grove_foot().0, x);
            assert!(w.is_grounded());
        };
        let river = |w: &mut VesperWorld, v| {
            let p = w.roots_frame(4);
            assert!(p[3..7].contains(&v), "{p:?}");
            assert!(w.roots_use(w.world_session_id, p[1] as u32, v));
        };
        wait_by_river(&mut w, 30);
        for v in 120..=123 {
            use_verb(&mut w, v);
        }
        walk(&mut w, 206);
        let target = (205, 6);
        let tree = w.roots_frame(1);
        assert_eq!((tree[15], tree[16]), target);
        assert_eq!(w.irrigation_page(), [0; 28]);
        for _ in 0..tree[19] {
            use_verb(&mut w, 124);
            wait_by_river(&mut w, 15);
        }
        wait_by_river(&mut w, 30);
        use_verb(&mut w, 125);
        assert_eq!(
            &w.irrigation_page()[..7],
            &[0x49524731, 1, 205, 6, 8, 2700, 2025]
        );
        walk(&mut w, 201);
        river(&mut w, 201);
        // In flight, then a single arrival, then sustained delivery.
        for (prev, active, bed) in [(0, 0, None), (0, 100, None), (100, 100, Some(0))] {
            wait_by_river(&mut w, 6);
            let c = &w.roots.leat.as_ref().unwrap().water;
            assert!(c.conservation_holds());
            assert_eq!(c.boundary_handoff_pending, 100);
            assert_eq!((c.prev_flow_rate, c.active_flow_rate), (prev, active));
            assert_eq!(w.wheel_bed(target), bed);
        }
        wait_by_river(&mut w, 30);
        assert!(w.irrigated_cutting(target));
        let mut closed = w.clone();
        river(&mut closed, 191);
        assert!(!closed.irrigated_cutting(target));
        assert_eq!(closed.wheel_bed(target), None);
        wait_by_river(&mut closed, 30);
        assert_eq!(closed.roots.leat.as_ref().unwrap().water.wheel_rpm, 0);
        walk(&mut w, 206);
        assert_eq!(w.wood_site(true), Some(target));
        assert_eq!(
            &w.irrigation_page()[..7],
            &[0x49524731, 2, 205, 6, 8, 2700, 1350]
        );
        w
    }

    fn wait_by_river(w: &mut VesperWorld, n: i32) {
        for _ in 0..n {
            w.step_tick(0., false)
        }
    }

    #[test]
    fn irrigation_works_route() {
        let mut w = watered_willow();
        let target = (205, 6);
        assert_eq!(w.wheel_bed((204, 6)), None);
        assert_eq!(w.wheel_bed((209, 6)), None);
        assert_eq!(w.wheel_bed((205, 7)), None);
        let page = w.irrigation_page();
        let bytes = w.encode_save();
        for _ in 0..12 {
            assert_eq!(w.irrigation_page(), page);
        }
        assert_eq!(w.encode_save(), bytes);
        let mut resumed = reopen(&w);
        assert_eq!(resumed.irrigation_page()[1], 0);
        wait_by_river(&mut resumed, 30);
        wait_by_river(&mut w, 30);
        assert_eq!(resumed.irrigation_page(), page);
        assert_eq!(resumed.encode_save(), w.encode_save());

        // Close the source notch with the very turf dug out by 201.
        // Cancel even before the next water or growth update.
        let rev = w.roots_frame(1)[1] as u32;
        let mut plugged = w.clone();
        assert_eq!(
            plugged.place(1, 1, 204, 6, TILE_MOSS),
            crate::vesper_world::PLACE_READY
        );
        assert!(!plugged.roots_use(1, rev, 126));
        assert_eq!(plugged.wheel_bed(target), None);
        assert_ne!(plugged.irrigation_page()[1], 2);
        wait_by_river(&mut plugged, 30);
        assert_eq!(plugged.roots.leat.as_ref().unwrap().water.wheel_rpm, 0);
        assert_eq!(plugged.irrigation_page()[1], 1);
        use_verb(&mut plugged, 126);
        assert_eq!(
            plugged.roots.grove.stems[&target].due,
            plugged.clock_ticks + 2025
        );

        let before = w.roots.leat.clone();
        let inventory = w.inventory;
        let edits = w.edits.clone();
        let stump = w.roots.grove.stems[&target];
        assert_eq!(w.sapling_due(target, stump, false), w.clock_ticks + 2025);
        use_verb(&mut w, 126);
        assert_eq!(w.roots.grove.seeds, 0);
        assert_eq!(w.irrigation_page(), [0; 28]);
        assert_eq!(w.roots.leat, before);
        assert_eq!(w.inventory, inventory);
        assert_eq!(w.edits, edits);
        let tree = w.roots.grove.stems[&target];
        assert_eq!(tree.stage, SAPLING);
        assert_eq!(tree.due, w.clock_ticks + 1350);

        // Rate fixed once. Restarting midway through growth cannot
        // refresh the discount, move water or duplicate the seed.
        wait_by_river(&mut w, 600);
        let mut saved = reopen(&w);
        for world in [&mut w, &mut saved] {
            wait_by_river(world, 749);
            assert_eq!(world.roots.grove.stems[&target], tree);
            wait_by_river(world, 30);
            assert_eq!(world.roots.grove.stems[&target].stage, MATURE);
            assert!(world
                .roots
                .leat
                .as_ref()
                .unwrap()
                .water
                .conservation_holds());
        }
        assert_eq!(w.encode_save(), saved.encode_save());
        wait_by_river(&mut plugged, 1379);
        assert_eq!(plugged.roots.grove.stems[&target].stage, SAPLING);
    }

    #[test]
    fn windfall_a_working_wheel_can_start_a_second_grove() {
        let mut w = watered_willow();
        let root = (205, 6);
        use_verb(&mut w, 126);
        wait_by_river(&mut w, 1380);
        let offer = w.roots_frame(1);
        assert_eq!((offer[15], offer[16]), root);
        assert_eq!((offer[10], offer[25]), (1, 0), "{offer:?}");
        assert!(offer[3..7].contains(&131));
        let moss = w.inventory[TILE_MOSS as usize];
        let wear = w.roots.grove.wear;
        let timber = w.roots.timber;
        let flow = w.roots.leat.clone();

        // Reopening forgets the pasture sample until the next survey.
        let mut cold = reopen(&w);
        let old = cold.roots_frame(1);
        assert_eq!(old[10], 0);
        assert!(old[3..7].contains(&131));
        assert!(!cold.roots_use(cold.world_session_id, offer[1] as u32, 131));
        wait_by_river(&mut cold, 30);
        assert_eq!(cold.roots_frame(1)[10], 1);
        assert!(!cold.roots_use(cold.world_session_id, old[1] as u32, 131));
        assert_eq!(cold.roots.grove.wear, wear);

        let mut full = w.clone();
        full.roots.grove.seeds = 99;
        assert_eq!(full.roots_frame(1)[10], 0);
        use_verb(&mut full, 131);
        assert_eq!(full.roots.grove.seeds, 99);
        assert_eq!(full.inventory[TILE_MOSS as usize], moss + 2);

        let mut plugged = w.clone();
        assert_eq!(
            plugged.place(1, 1, 204, 6, TILE_MOSS),
            crate::vesper_world::PLACE_READY
        );
        assert_eq!(plugged.roots_frame(1)[10], 0);
        assert!(!plugged.roots_use(1, offer[1] as u32, 131));
        use_verb(&mut plugged, 131);
        assert_eq!(plugged.roots.grove.seeds, 0);

        use_verb(&mut w, 131);
        assert_eq!(w.roots.grove.seeds, 1);
        assert_eq!(w.roots.grove.wear, wear - 1);
        assert_eq!(w.roots.timber, timber);
        assert_eq!(w.inventory[TILE_MOSS as usize], moss + 2);
        assert_eq!(w.roots.leat, flow);
        let shoot = w.roots.grove.stems[&root];
        assert_eq!(shoot.stage, SAPLING);
        assert_eq!(shoot.due, w.clock_ticks + 2700);
        let saved = reopen(&w);
        assert_eq!(saved.roots.grove.seeds, 1);
        assert_eq!(saved.roots_frame(1)[10], 0);
        assert!(!saved.roots_frame(1)[3..7].contains(&131));
    }

    #[test]
    fn irrigation_works_catchment() {
        let mut w = watered_willow();
        // Separate inland pond on this seed. Disturb its natural floor
        // directly so this test can isolate a simultaneous catchment.
        assert_eq!(w.surface(-85), -8);
        assert!(w.change_tile(-85, -8, TILE_AIR));
        assert!(!w.roots.drift.pools.empty());
        wait_by_river(&mut w, 30);
        assert_eq!(w.irrigation_page()[1], 2);
        let pool = |w: &VesperWorld| {
            let mut bytes = vec![];
            w.roots.drift.pools.append(&mut bytes);
            bytes
        };
        let before = pool(&w);
        assert!(!before.is_empty());
        let mut control = w.clone();
        use_verb(&mut w, 126);
        assert_eq!(pool(&w), before);
        let mut copy = reopen(&w);
        assert_eq!(pool(&copy), before);
        for _ in 0..20 {
            wait_by_river(&mut copy, 6);
            wait_by_river(&mut control, 6);
            assert_eq!(pool(&copy), pool(&control));
            assert_eq!(copy.roots.leat, control.roots.leat);
        }
    }

    #[test]
    fn meadow_plant_and_stump_keep_one_deadline_across_reopening() {
        let key = WorldKey {
            id: [31; 16],
            seed: 101,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        let wait = |w: &mut VesperWorld, n| {
            for _ in 0..n {
                w.step_tick(0., false);
            }
        };
        wait(&mut w, 30);
        for verb in 120..=123 {
            use_verb(&mut w, verb);
        }
        let p = w.roots_frame(1);
        let root = (p[15], p[16]);
        assert_eq!(root, (45, -15));
        for _ in 0..p[19] {
            use_verb(&mut w, 124);
            wait(&mut w, 15);
        }
        wait(&mut w, 30);
        use_verb(&mut w, 125);
        let stump = w.roots.grove.stems[&root];
        assert_eq!(stump.stage, STUMP);
        assert_eq!(stump.due, w.clock_ticks + 20 * 60 * HZ);
        assert_eq!(w.wood_site(true), Some(root));
        assert!(w.fresh_cutting(root));
        let mut land = reopen(&w);
        let timber = w.roots.timber;
        use_verb(&mut w, 126);
        let tree = w.roots.grove.stems[&root];
        let cycle = tree.grain().seconds * HZ;
        assert_eq!(tree.stage, SAPLING);
        assert_eq!(tree.due, w.clock_ticks + cycle * 3 / 4);
        assert_eq!(w.roots.grove.seeds, 0);
        let mut reopened = reopen(&w);
        wait(&mut reopened, 90);
        assert_eq!(reopened.roots.grove.stems[&root], tree);
        assert_eq!(reopened.roots.timber, timber);

        // Skip the uninteresting wait, resume just before the first legal
        // check. Replay the same old stump with and without headroom.
        let first = (stump.due + 29) / 30 * 30;
        land.clock_ticks = first - 1;
        let mut covered = reopen(&land);
        assert!(covered.change_tile(root.0, root.1 - 3, TILE_MOSS));
        covered.step_tick(0., false);
        assert_eq!(covered.roots.grove.stems[&root], stump);
        assert!(!covered.fresh_cutting(root));
        let mut resumed = reopen(&land);
        for world in [&mut land, &mut resumed] {
            world.step_tick(0., false);
            let natural = world.roots.grove.stems[&root];
            assert_eq!(natural.stage, SAPLING);
            // A different weather episode. This site's newly dry soil
            // no longer yields a growth pulse at the deadline.
            assert!(!world.fresh_cutting(root));
            assert_eq!(natural.due, first + cycle);
            assert_eq!(world.roots.timber, timber);
            assert_eq!(world.roots.grove.seeds, 1);
        }
        assert_eq!(land.encode_save(), resumed.encode_save());
        println!(
            "MEADOW tree seed=101 pos={root:?} cycle={cycle} planted={} natural={} ticks",
            tree.due - w.clock_ticks,
            land.roots.grove.stems[&root].due - first
        );
    }

    #[test]
    fn growth_waits_for_clearance() {
        let mut w = begin(8);
        let (cx, y) = w.grove_foot();
        let x = cx + 1;
        assert!(w.bare((x, y), 4));
        let t = Stem {
            species: 8,
            stage: SAPLING,
            hp: 0,
            lean: 1,
            yield_left: 0,
            due: 30,
        };
        w.roots.grove.stems.insert((x, y), t);
        assert!(w.change_tile(x, y - 3, TILE_MOSS));
        w.clock_ticks = 60;
        w.grove_tick();
        assert_eq!(w.roots.grove.stems[&(x, y)], t);
        assert!(w.change_tile(x, y - 3, TILE_AIR));
        w.clock_ticks = 90;
        w.grove_tick();
        assert_eq!(w.roots.grove.stems[&(x, y)].stage, MATURE);
    }

    #[test]
    fn species_and_wire_bounds() {
        let mut g = Grove {
            axe: 1,
            wear: 24,
            ..Grove::default()
        };
        for s in 1..=20 {
            let t = Stem::mature(s, s % 2 == 0, 1);
            assert!(t.valid());
            assert!(t.yield_left >= 8);
            g.stems.insert((s as i32 - 12, 7), t);
        }
        let bytes = g.encode();
        assert_eq!(Grove::decode(&bytes).unwrap(), g);
        for i in 0..bytes.len() {
            assert!(Grove::decode(&bytes[..i]).is_err());
        }
        for (i, invalid) in [
            (3, b'2'),
            (5, 0),
            (6, 25),
            (7, 100),
            (16, 255),
            (26, 21),
            (27, 0),
            (28, 255),
            (29, 0),
            (30, 15),
        ] {
            let mut bad = bytes.clone();
            bad[i] = invalid;
            assert!(Grove::decode(&bad).is_err(), "offset {i}");
        }
    }

    #[test]
    fn verge_is_column_owned_across_borders_and_never_becomes_a_tree() {
        let mut w = begin(8);
        let mut climates = 0u32;
        let mut count = 0;
        let mut last = -5000;
        let mut herbs = 0;
        let before = w.encode_save();
        for x in -2048..2048 {
            if let Some(row) = w.verge_sample(x) {
                assert!(x - last >= 3);
                last = x;
                assert_eq!(row[2], 0);
                assert_eq!(row[3], w.field_region(x, w.surface(x), UndergroundBiomeId::None));
                assert_eq!(row[5], w.sprig_at(x, row[1]).unwrap_or(0));
                herbs += i32::from(row[5] >= 100);
                climates |= 1 << row[3];
                count += 1;
            }
        }
        assert_eq!(before, w.encode_save());
        assert!(herbs > 0);
        assert!(climates.count_ones() >= 2 && (30..=1366).contains(&count));
        let mut visible = 0;
        for offset in -16..16 {
            let page = w.grove_view_page(offset * 4);
            w.x += 8.;
            assert_eq!(page, w.grove_view_page(offset * 4 - 8));
            w.x -= 8.;
            for col in page.chunks_exact(7) {
                if col[6] == 0x5652_4731 {
                    assert_eq!(col, w.verge_sample(col[0]).unwrap());
                    visible += 1;
                }
            }
        }
        assert!(visible > 0);
    }

    #[test]
    fn resident_groves_are_stable_across_negative_seams_and_preserve_legacy_reads() {
        let mut w = begin(8);
        let mut seen = 0;
        for x in -66..67 {
            w.x = x as f64 + 0.25;
            let before = w.encode_save();
            let key = w.roots_frame(96);
            let base = key[0];
            assert!((0..4).contains(&(x - base)));
            let a = w.roots_frame(160);
            let old = w.trees_frame(base - x);
            for (i, col) in old.chunks_exact(7).enumerate() {
                if col[2] != 0 {
                    assert_eq!(col, &a[7 * i..7 * i + 7]);
                    seen += 1;
                }
            }
            assert_eq!(w.encode_save(), before);
            w.x += 4.;
            assert_eq!(w.roots_frame(159), a);
            assert_eq!(w.roots_frame(191), w.grove_view_page(124));
        }
        assert!(seen > 0);
    }

    #[test]
    fn root_owner_is_independent_of_view() {
        let w = begin(8);
        let bytes = w.encode_save();
        let mut a = Vec::new();
        for offset in (-32..32).step_by(4) {
            a.push(w.trees_frame(offset));
        }
        for (i, offset) in (-32..32).step_by(4).enumerate().rev() {
            assert_eq!(a[i], w.trees_frame(offset));
            assert_eq!(a[i][7..], w.trees_frame(offset + 1)[..21]);
        }
        assert_eq!(w.encode_save(), bytes);
    }

    // Scan only generator starts, not a claim that every tree is traversable.
    #[test]
    fn starter_survey() {
        for size in Size::ALL {
            let mut reachable = 0;
            let mut marked = 0;
            let mut flake = 0;
            let mut longest = 0;
            for seed in -256..256 {
                let key = WorldKey {
                    id: [33; 16],
                    size,
                    seed,
                };
                let mut w = VesperWorld::begin_continental(key, 1).unwrap();
                for _ in 0..12 {
                    if w.is_grounded() {
                        break;
                    }
                    w.step_tick(0., false);
                }
                let mut p = [0; 28];
                w.grove_frame(&mut p);
                if p[17] > 0 {
                    assert!(p[27] >= 8);
                    reachable += 1;
                } else if p[26] != 0 {
                    longest = longest.max(p[26].abs());
                    marked += 1;
                } else {
                    println!("no tree bearing {size:?} {seed}");
                }
                if p[3..6] == [120, 121, 122] {
                    flake += 1;
                } else {
                    println!("no field kit {size:?} {seed}");
                }
                assert!(w.roots.grove.stems.is_empty());
            }
            println!("{size:?}: {flake}/512 starter kits, {reachable} in reach, {marked} on bearing, max {longest} tiles");
            assert_eq!(flake, 512);
            assert_eq!(reachable + marked, 512);
        }
    }

    #[test]
    fn ruin_shoulders_and_bores_stay_clear() {
        let mut sites = 0;
        for seed in [-208, -128, -96, 8, 1] {
            let w = begin(seed);
            for site in w.ruins().unwrap().0.iter().flatten() {
                sites += 1;
                for x in site.x - 1..=site.x + 1 {
                    for y in [site.y, site.seat] {
                        assert!(w.ruin_reserved((x, y)));
                        if let Some(((rx, ry), _)) = w.proposed_stem(x, y) {
                            assert!(!w.ruin_reserved((rx, ry)));
                        }
                    }
                }
            }
        }
        assert!(sites > 0);
    }
}
