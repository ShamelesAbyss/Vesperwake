//! Bounded, world-coordinate population candidates. Queries never spawn actors,
//! age an ecosystem, or award loot. Those actions belong to the host and should
//! be persisted by candidate identity, independently of chunk residency.
use super::{terrain::TerrainProfile, Profile, WorldKey};
use crate::chunk::{Chunk, CHUNK_SIDE};
use crate::genesis::ecology::{community, Behavior, Hazard};
use crate::genesis::sites::Landmark;
use crate::genesis::{Habitat, Matter, World};

/// Freeze this independently of GENESIS and the EWFG tile/save format. A host
/// enabling persistent population should pin this revision in its catalog.
pub const POPULATION_VERSION: u16 = 1;
pub const REGION_SIDE: i32 = 2 * CHUNK_SIDE;
pub const CANDIDATES_PER_REGION: usize = 4;

#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct Region {
    pub x: i32,
    pub y: i32,
}

impl Region {
    pub fn containing(x: i32, y: i32) -> Self {
        Self {
            x: x.div_euclid(REGION_SIDE),
            y: y.div_euclid(REGION_SIDE),
        }
    }

    fn origin(self, world: World) -> Option<(i32, i32)> {
        let x = self.x.checked_mul(REGION_SIDE)?;
        let y = self.y.checked_mul(REGION_SIDE)?;
        world.contains(x, y).then_some((x, y))
    }
}

/// An exact stable key, not a truncated hash. Identical world seeds in two
/// independent slots get identical content but never share actor/loot state.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct CandidateId {
    pub world: [u8; 16],
    pub population_version: u16,
    pub generator: u16,
    pub region: Region,
    pub feature: Feature,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub enum Feature {
    Fauna(u8),
    Landmark,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Movement {
    Grounded,
    Swimming,
    Flying,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Lineage {
    /// Stable within a 4×4 patch of population regions, for the same species.
    /// Appearance uses the same trait inputs regardless of discovery route.
    pub body_variant: u8,
    pub pattern: u8,
    pub size_percent: u8,
    /// Host simulation hint, in tiles. Never bypass host authority/validation.
    pub preferred_group: u8,
    pub alert_radius: u8,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct FaunaCandidate {
    pub id: CandidateId,
    pub x: i32,
    pub y: i32,
    pub habitat: Habitat,
    pub hazard: Hazard,
    pub species_name: &'static str,
    pub behavior: Behavior,
    pub movement: Movement,
    pub lineage: Lineage,
}

impl FaunaCandidate {
    /// Check authoritative tiles before instantiation. Missing tiles suppress
    /// spawning until ready; edits do not move the candidate or mint another ID.
    pub fn supported(self, mut tile: impl FnMut(i32, i32) -> Option<Matter>) -> bool {
        let center = tile(self.x, self.y);
        match self.movement {
            Movement::Swimming => center == Some(Matter::Water),
            Movement::Flying => center == Some(Matter::Air),
            Movement::Grounded => {
                center == Some(Matter::Air)
                    && self.y.checked_add(1).and_then(|y| tile(self.x, y)).is_some_and(solid)
            }
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct LandmarkCandidate {
    pub id: CandidateId,
    pub footprint: Landmark,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RegionPopulation {
    pub fauna: [Option<FaunaCandidate>; CANDIDATES_PER_REGION],
    pub landmark: Option<LandmarkCandidate>,
}

fn solid(matter: Matter) -> bool {
    !matches!(matter, Matter::Air | Matter::Water | Matter::Lava | Matter::Bedrock)
}

fn mix(mut n: u64) -> u64 {
    // Fixed integer mixer for deterministic game design, not random entropy.
    n = (n ^ (n >> 30)).wrapping_mul(0xbf58476d1ce4e5b9);
    n = (n ^ (n >> 27)).wrapping_mul(0x94d049bb133111eb);
    n ^ (n >> 31)
}

fn sample(seed: i64, region: Region, salt: u64) -> u64 {
    let xy = (region.x as u32 as u64) | ((region.y as u32 as u64) << 32);
    mix((seed as u64) ^ mix(xy) ^ mix(salt))
}

fn id(key: WorldKey, profile: Profile, region: Region, feature: Feature) -> CandidateId {
    CandidateId { world: key.id, population_version: POPULATION_VERSION, generator: profile as u16, region, feature }
}

fn protected_spawn(world: World, x: i32, y: i32) -> bool {
    x.abs() < 16 && (y - world.sea()).abs() <= 16
}

fn fauna(
    key: WorldKey,
    world: World,
    terrain: Option<TerrainProfile>,
    profile: Profile,
    region: Region,
    origin: (i32, i32),
    slot: usize,
) -> Option<FaunaCandidate> {
    // Partition one region into disjoint 32×32 quadrants. At most one fauna
    // candidate owns a quadrant. Probe the whole vertical span at four columns.
    let left = origin.0 + ((slot % 2) as i32) * CHUNK_SIDE;
    let top = origin.1 + ((slot / 2) as i32) * CHUNK_SIDE;
    let natural = |x, y| match terrain {
        Some(terrain) => terrain.cell(x, y),
        None => world.cell(x, y),
    };
    let choice = sample(key.seed, region, 0x4600 + slot as u64);
    let x0 = (choice & 31) as i32;
    let y0 = ((choice >> 5) & 31) as i32;
    for column in 0..4 {
        let x = left + (x0 + column * 7).rem_euclid(CHUNK_SIDE);
        for row in 0..CHUNK_SIDE {
            let y = top + (y0 + row * 11).rem_euclid(CHUNK_SIDE);
            let Some(cell) = natural(x, y) else { continue };
            if protected_spawn(world, x, y) {
                continue;
            }
            let (movement, aquatic) = match cell.matter {
                Matter::Water => (Movement::Swimming, true),
                Matter::Air if natural(x, y + 1).is_some_and(|s| solid(s.matter)) => (
                    Movement::Grounded,
                    false,
                ),
                Matter::Air => (Movement::Flying, false),
                _ => continue,
            };
            if aquatic != matches!(cell.habitat, Habitat::AuroralSea | Habitat::Dreadtide) {
                continue;
            }
            let Some(group) = community(cell.habitat) else { continue };
            let index = ((choice >> 16) as usize & 0xffff) % group.fauna.len();
            let species = group.fauna[index];
            let mode_available = match movement {
                Movement::Flying => matches!(species.behavior, Behavior::Drift | Behavior::Dive | Behavior::Flock),
                Movement::Grounded => !matches!(species.behavior, Behavior::School | Behavior::Drift | Behavior::Dive | Behavior::Flock),
                Movement::Swimming => true,
            };
            if !mode_available {
                continue;
            }
            let family = Region { x: region.x.div_euclid(4), y: region.y.div_euclid(4) };
            let traits = sample(key.seed, family, 0x5400 + (cell.habitat as u64) * 16 + index as u64);
            let preferred_group = if matches!(species.behavior, Behavior::Flock | Behavior::School) {
                3 + ((traits >> 16) & 3) as u8
            } else {
                1 + ((traits >> 16) & 1) as u8
            };
            return Some(FaunaCandidate {
                id: id(key, profile, region, Feature::Fauna(slot as u8)),
                x,
                y,
                habitat: cell.habitat,
                hazard: group.hazard,
                species_name: species.name,
                behavior: species.behavior,
                movement,
                lineage: Lineage {
                    body_variant: (traits & 7) as u8,
                    pattern: ((traits >> 3) & 7) as u8,
                    size_percent: 85 + ((traits >> 6) & 31) as u8,
                    preferred_group,
                    alert_radius: 3 + ((traits >> 20) & 7) as u8,
                },
            });
        }
    }
    None
}

fn landmark(key: WorldKey, world: World, terrain: Option<TerrainProfile>, profile: Profile, region: Region, origin: (i32, i32)) -> Option<LandmarkCandidate> {
    let choice = sample(key.seed, region, 0x4c00);
    // Select a sparse subset of regions; at most four chunks are sampled and
    // never retained. Existing GENESIS v1 provides validated natural footprints.
    if choice % 3 != 0 {
        return None;
    }
    let (start_x, start_y) = (origin.0.div_euclid(CHUNK_SIDE), origin.1.div_euclid(CHUNK_SIDE));
    for n in 0..4 {
        let i = ((((choice >> 8) & 3) as i32) + n).rem_euclid(4);
        let chunk = Chunk { x: start_x + i % 2, y: start_y + i / 2 };
        let Some(cells) = (match terrain {
            Some(terrain) => terrain.generate(chunk),
            None => world.generate(chunk),
        }) else { continue };
        let Some(footprint) = world.landmark(chunk, &cells) else { continue };
        if protected_spawn(world, footprint.x, footprint.y) {
            continue;
        }
        return Some(LandmarkCandidate { id: id(key, profile, region, Feature::Landmark), footprint });
    }
    None
}

/// Query by absolute region index, not viewport or resident chunk. Scan a halo
/// in the caller if a landmark overhang matters. Spawn/loot state is not stored
/// here; the host must persist it rather than resetting it on eviction.
pub fn query(key: WorldKey, region: Region) -> Option<RegionPopulation> {
    query_with_profile(key, Profile::Classic, region)
}

pub fn query_with_profile(key: WorldKey, profile: Profile, region: Region) -> Option<RegionPopulation> {
    if key.id == [0; 16] {
        return None;
    }
    let world = key.base();
    let origin = region.origin(world)?;
    let terrain = profile.terrain(key);
    Some(RegionPopulation {
        fauna: std::array::from_fn(|slot| fauna(key, world, terrain, profile, region, origin, slot)),
        landmark: landmark(key, world, terrain, profile, region, origin),
    })
}
