//! Bounded, world-coordinate population candidates. Queries never spawn actors,
//! age an ecosystem, or award loot. Those actions belong to the host and should
//! be persisted by candidate identity, independently of chunk residency.
use super::{terrain::TerrainProfile, Profile, WorldKey};
use crate::chunk::{Chunk, CHUNK_SIDE};
use crate::genesis::ecology::{community, Behavior, Hazard};
use crate::genesis::sites::Landmark;
use crate::genesis::{Cell, Habitat, Matter, World};

/// Freeze this independently of GENESIS and the EWFG tile/save format. A host
/// enabling persistent population should pin this revision in its catalog.
pub const POPULATION_VERSION: u16 = 1;
/// Opt-in reachable placement policy. Keeps `POPULATION_VERSION = 1` bit-identical.
pub const POPULATION_VERSION_V2: u16 = 2;
pub const REGION_SIDE: i32 = 2 * CHUNK_SIDE;
pub const CANDIDATES_PER_REGION: usize = 4;

/// Versioned candidate placement policy.
/// `V1Legacy` matches `query_with_profile` bit-for-bit.
/// `V2Reachable` scores up to 6 deterministic column probes per quadrant for
/// headroom, walkable frontage, and dry-bank suitability without modifying terrain.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum PlacementPolicy {
    V1Legacy,
    V2Reachable,
}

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

fn id_with_version(
    key: WorldKey,
    profile: Profile,
    region: Region,
    feature: Feature,
    version: u16,
) -> CandidateId {
    CandidateId {
        world: key.id,
        population_version: version,
        generator: profile as u16,
        region,
        feature,
    }
}

fn id(key: WorldKey, profile: Profile, region: Region, feature: Feature) -> CandidateId {
    id_with_version(key, profile, region, feature, POPULATION_VERSION)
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

/// Query using an explicit versioned placement policy.
/// `PlacementPolicy::V1Legacy` is guaranteed bit-identical to `query_with_profile`.
/// `PlacementPolicy::V2Reachable` emits `CandidateId.population_version = 2` and
/// prefers grounded headroom, walkable frontage, and dry-bank footing within
/// bounded per-slot probes without changing terrain or visit-order independence.
pub fn query_with_policy(
    key: WorldKey,
    profile: Profile,
    region: Region,
    policy: PlacementPolicy,
) -> Option<RegionPopulation> {
    if policy == PlacementPolicy::V1Legacy {
        return query_with_profile(key, profile, region);
    }
    if key.id == [0; 16] {
        return None;
    }
    let world = key.base();
    let origin = region.origin(world)?;
    let terrain = profile.terrain(key);
    Some(RegionPopulation {
        fauna: std::array::from_fn(|slot| {
            fauna_v2(key, world, terrain, profile, region, origin, slot)
        }),
        landmark: landmark_v2(key, world, terrain, profile, region, origin),
    })
}

fn has_headroom(natural: &impl Fn(i32, i32) -> Option<Cell>, x: i32, y: i32) -> bool {
    natural(x, y).is_some_and(|c| c.matter == Matter::Air)
        && natural(x, y - 1).is_some_and(|c| c.matter == Matter::Air)
}

fn walkable_frontage_score(natural: &impl Fn(i32, i32) -> Option<Cell>, x: i32, y: i32) -> i32 {
    let mut score = 0;
    for dx in [-1i32, 1i32] {
        for dy in -1i32..=1i32 {
            let nx = x + dx;
            let ny = y + dy;
            if has_headroom(natural, nx, ny)
                && natural(nx, ny + 1).is_some_and(|c| solid(c.matter))
            {
                score += if dy == 0 { 12 } else { 8 };
                break;
            }
        }
    }
    score
}

fn fauna_v2(
    key: WorldKey,
    world: World,
    terrain: Option<TerrainProfile>,
    profile: Profile,
    region: Region,
    origin: (i32, i32),
    slot: usize,
) -> Option<FaunaCandidate> {
    let left = origin.0 + ((slot % 2) as i32) * CHUNK_SIDE;
    let top = origin.1 + ((slot / 2) as i32) * CHUNK_SIDE;
    let natural = |x, y| match terrain {
        Some(terrain) => terrain.cell(x, y),
        None => world.cell(x, y),
    };
    let choice = sample(key.seed, region, 0x4600 + slot as u64);
    let x0 = (choice & 31) as i32;
    let y0 = ((choice >> 5) & 31) as i32;

    // Bounded deterministic scoring: up to 6 columns per slot, keeping best
    // supported candidate (favoring grounded + headroom + walkable frontage +
    // lower/easier approach without touching terrain or changing landmark rarity).
    let mut best: Option<(i32, FaunaCandidate)> = None;

    for column in 0..6 {
        let x = left + (x0 + column * 5).rem_euclid(CHUNK_SIDE);
        for row in 0..CHUNK_SIDE {
            let y = top + (y0 + row).rem_euclid(CHUNK_SIDE);
            let Some(cell) = natural(x, y) else { continue };
            if protected_spawn(world, x, y) {
                continue;
            }
            let (movement, aquatic) = match cell.matter {
                Matter::Water => (Movement::Swimming, true),
                Matter::Air
                    if natural(x, y + 1).is_some_and(|s| solid(s.matter))
                        && natural(x, y - 1).is_some_and(|h| h.matter == Matter::Air) =>
                {
                    (Movement::Grounded, false)
                }
                Matter::Air => (Movement::Flying, false),
                _ => continue,
            };
            if aquatic != matches!(cell.habitat, Habitat::AuroralSea | Habitat::Dreadtide) {
                continue;
            }
            let Some(group) = community(cell.habitat) else { continue };
            // Prefer grounded species when standing on solid ground with headroom.
            let base_index = ((choice >> 16) as usize & 0xffff) % group.fauna.len();
            let chosen_pair = (0..group.fauna.len()).find_map(|offset| {
                let idx = (base_index + offset) % group.fauna.len();
                let sp = group.fauna[idx];
                let ok = match movement {
                    Movement::Flying => {
                        matches!(sp.behavior, Behavior::Drift | Behavior::Dive | Behavior::Flock)
                    }
                    Movement::Grounded => !matches!(
                        sp.behavior,
                        Behavior::School | Behavior::Drift | Behavior::Dive | Behavior::Flock
                    ),
                    Movement::Swimming => true,
                };
                ok.then_some((idx, sp))
            });
            let Some((index, species)) = chosen_pair else { continue };

            let mut score = match movement {
                Movement::Grounded => 100 + walkable_frontage_score(&natural, x, y),
                Movement::Swimming => 60,
                Movement::Flying => 10,
            };
            // On wetlands/shores prefer dry bank footing over submerged or steep spikes.
            if matches!(cell.habitat, Habitat::Lanternfen) && movement == Movement::Grounded {
                score += 15;
            }
            // Mild preference for lower-elevation approachable ledges (smaller rise) while
            // preserving natural ridges and keeping upper prizes intact via column diversity.
            if movement == Movement::Grounded {
                let local_front = walkable_frontage_score(&natural, x, y);
                if local_front >= 20 {
                    score += 10;
                }
            }

            let better = match &best {
                None => true,
                Some((best_score, prev)) => {
                    (score, std::cmp::Reverse(y), std::cmp::Reverse(x))
                        > (*best_score, std::cmp::Reverse(prev.y), std::cmp::Reverse(prev.x))
                }
            };
            if better {
                let family = Region {
                    x: region.x.div_euclid(4),
                    y: region.y.div_euclid(4),
                };
                let traits =
                    sample(key.seed, family, 0x5400 + (cell.habitat as u64) * 16 + index as u64);
                let preferred_group =
                    if matches!(species.behavior, Behavior::Flock | Behavior::School) {
                        3 + ((traits >> 16) & 3) as u8
                    } else {
                        1 + ((traits >> 16) & 1) as u8
                    };
                best = Some((
                    score,
                    FaunaCandidate {
                        id: id_with_version(
                            key,
                            profile,
                            region,
                            Feature::Fauna(slot as u8),
                            POPULATION_VERSION_V2,
                        ),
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
                    },
                ));
                // Early exit once we find an ideal grounded candidate with full two-side frontage.
                if movement == Movement::Grounded && score >= 130 {
                    break;
                }
            }
        }
        if best.as_ref().is_some_and(|(s, c)| c.movement == Movement::Grounded && *s >= 130) {
            break;
        }
    }
    best.map(|(_, c)| c)
}

fn landmark_v2(
    key: WorldKey,
    world: World,
    terrain: Option<TerrainProfile>,
    profile: Profile,
    region: Region,
    origin: (i32, i32),
) -> Option<LandmarkCandidate> {
    // Keep landmarks EXACTLY as rare as v1 (`choice % 3 == 0`).
    let choice = sample(key.seed, region, 0x4c00);
    if choice % 3 != 0 {
        return None;
    }
    let (start_x, start_y) = (origin.0.div_euclid(CHUNK_SIDE), origin.1.div_euclid(CHUNK_SIDE));
    let natural = |x, y| match terrain {
        Some(terrain) => terrain.cell(x, y),
        None => world.cell(x, y),
    };
    let mut best: Option<(i32, LandmarkCandidate)> = None;
    for n in 0..4 {
        let i = ((((choice >> 8) & 3) as i32) + n).rem_euclid(4);
        let chunk = Chunk {
            x: start_x + i % 2,
            y: start_y + i / 2,
        };
        let Some(cells) = (match terrain {
            Some(terrain) => terrain.generate(chunk),
            None => world.generate(chunk),
        }) else {
            continue;
        };
        let Some(footprint) = world.landmark(chunk, &cells) else {
            continue;
        };
        if protected_spawn(world, footprint.x, footprint.y) {
            continue;
        }
        let score = walkable_frontage_score(&natural, footprint.x - 4, footprint.y)
            + walkable_frontage_score(&natural, footprint.x + 4, footprint.y);
        let cand = LandmarkCandidate {
            id: id_with_version(key, profile, region, Feature::Landmark, POPULATION_VERSION_V2),
            footprint,
        };
        if best.as_ref().map_or(true, |(s, _)| score > *s) {
            best = Some((score, cand));
        }
    }
    best.map(|(_, c)| c)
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
