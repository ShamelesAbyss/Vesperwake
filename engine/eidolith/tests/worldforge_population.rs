use std::collections::{BTreeMap, BTreeSet};

use eidolith::genesis::ecology::{community, Behavior};
use eidolith::genesis::{Habitat, Matter, Size, World};
use eidolith::worldforge::population::{query, Feature, Movement, Region, RegionPopulation};
use eidolith::worldforge::WorldKey;

fn key(id: u8, seed: i64) -> WorldKey {
    WorldKey::choose([id; 16], Size::Tiny, Some(seed), || unreachable!())
}

fn region_survey(key: WorldKey, reverse: bool) -> BTreeMap<Region, RegionPopulation> {
    let mut regions: Vec<_> = (-8..8)
        .flat_map(|x| (0..8).map(move |y| Region { x, y }))
        .collect();
    if reverse {
        regions.reverse();
    }
    regions
        .into_iter()
        .map(|region| (region, query(key, region).unwrap()))
        .collect()
}

#[test]
fn reverse_routes_are_exact_and_every_feature_has_one_region_owner() {
    let key = key(1, -17);
    let forward = region_survey(key, false);
    assert_eq!(forward, region_survey(key, true));
    let world = World { size: key.size, seed: key.seed };
    let mut ids = BTreeSet::new();
    let mut positions = BTreeSet::new();
    let mut habitats = BTreeSet::new();
    let mut landmarks = 0;
    for (region, record) in forward {
        for candidate in record.fauna.into_iter().flatten() {
            assert!(ids.insert(candidate.id));
            assert!(positions.insert((candidate.x, candidate.y)));
            assert_eq!(Region::containing(candidate.x, candidate.y), region);
            assert_eq!(candidate.id.region, region);
            assert_eq!(world.cell(candidate.x, candidate.y).unwrap().habitat, candidate.habitat);
            assert!(candidate.supported(|x, y| world.cell(x, y).map(|c| c.matter)));
            let group = community(candidate.habitat).unwrap();
            assert!(group.fauna.iter().any(|s| s.name == candidate.species_name && s.behavior == candidate.behavior));
            if candidate.movement == Movement::Grounded {
                assert!(!candidate.supported(|x, y| {
                    if (x, y) == (candidate.x, candidate.y + 1) {
                        Some(Matter::Air)
                    } else {
                        world.cell(x, y).map(|c| c.matter)
                    }
                }));
            }
            assert!(!candidate.supported(|_, _| None));
            if matches!(candidate.behavior, Behavior::Flock | Behavior::School) {
                assert!(candidate.lineage.preferred_group >= 3);
            }
            habitats.insert(candidate.habitat as u8);
        }
        if let Some(site) = record.landmark {
            landmarks += 1;
            assert!(ids.insert(site.id));
            assert_eq!(site.id.feature, Feature::Landmark);
            assert_eq!(Region::containing(site.footprint.x, site.footprint.y), region);
            assert!(site.footprint.supported(|x, y| world.cell(x, y).map(|c| c.matter)));
            assert!(!site.footprint.supported(|_, _| None));
        }
    }
    assert!(positions.len() >= 100, "{} fauna candidates", positions.len());
    assert!(habitats.len() >= 8, "{} habitats", habitats.len());
    assert!(landmarks >= 4, "{landmarks} landmarks");
}

#[test]
fn seeded_traits_and_neighbors_vary_but_duplicate_seed_slots_share_no_ids() {
    let a = region_survey(key(1, 82), false);
    let b = region_survey(key(2, 82), true);
    let c = region_survey(key(1, 83), false);
    let mut different_anchors = 0;
    let mut different_lineages = 0;
    let mut swimming_and_land = [0; 2];
    let mut lineage_by_ecoregion = BTreeMap::new();
    for (region, sample) in &a {
        for (same, changed) in sample.fauna.iter().zip(b[region].fauna.iter()).zip(c[region].fauna.iter()) {
            if let Some(a) = same.0 {
                let mut b = same.1.unwrap();
                assert_ne!(a.id, b.id);
                b.id = a.id;
                assert_eq!(*a, b);
                let lineage_key = (
                    region.x.div_euclid(4), region.y.div_euclid(4), a.habitat as u8, a.species_name,
                );
                if let Some(previous) = lineage_by_ecoregion.insert(lineage_key, a.lineage) {
                    assert_eq!(previous, a.lineage);
                }
                if matches!(a.habitat, Habitat::AuroralSea | Habitat::Dreadtide) {
                    assert_eq!(a.movement, Movement::Swimming);
                    swimming_and_land[0] += 1;
                } else {
                    assert_ne!(a.movement, Movement::Swimming);
                    swimming_and_land[1] += 1;
                }
                if let Some(c) = changed {
                    different_anchors += usize::from((a.x, a.y) != (c.x, c.y));
                    different_lineages += usize::from(a.lineage != c.lineage);
                }
            } else {
                assert!(same.1.is_none());
            }
        }
        if let Some(a) = sample.landmark {
            let b = b[region].landmark.unwrap();
            assert_ne!(a.id, b.id);
            assert_eq!(a.footprint, b.footprint);
        } else {
            assert!(b[region].landmark.is_none());
        }
    }
    assert!(different_anchors > 30 && different_lineages > 30);
    assert!(swimming_and_land[0] > 4 && swimming_and_land[1] > 30);
}

#[test]
fn signed_seam_and_world_bounds_are_checked() {
    assert_eq!(Region::containing(-1, 0), Region { x: -1, y: 0 });
    assert_eq!(Region::containing(0, 0), Region { x: 0, y: 0 });
    let k = key(1, i64::MIN);
    for region in [
        Region { x: -9, y: 0 },
        Region { x: 8, y: 0 },
        Region { x: i32::MAX, y: i32::MIN },
        Region { x: 0, y: -1 },
        Region { x: 0, y: 8 },
    ] {
        assert_eq!(query(k, region), None);
    }
    assert_eq!(query(key(0, 1), Region { x: 0, y: 0 }), None);
}

#[test]
fn population_version_one_pins_an_ocean_candidate() {
    let record = query(key(1, 82), Region { x: -7, y: 2 }).unwrap();
    let skate = record.fauna[2].unwrap();
    assert_eq!(skate.id.population_version, 1);
    assert_eq!(skate.id.feature, Feature::Fauna(2));
    assert_eq!((skate.x, skate.y), (-441, 164));
    assert_eq!(skate.species_name, "lantern skate");
    assert_eq!(skate.movement, Movement::Swimming);
    assert_eq!(
        skate.lineage,
        eidolith::worldforge::population::Lineage {
            body_variant: 4,
            pattern: 2,
            size_percent: 107,
            preferred_group: 3,
            alert_radius: 6,
        }
    );
    assert!(record.landmark.is_none());
}

#[test]
fn continental_candidates_use_the_same_natural_terrain_as_the_session() {
    use eidolith::worldforge::population::query_with_profile;
    use eidolith::worldforge::{terrain::TerrainProfile, Profile};
    let world = WorldKey { id: [7; 16], seed: 82, size: Size::Tiny };
    let terrain = TerrainProfile::new(world);
    let mut count = 0;
    for y in 0..8 {
        for x in -8..8 {
            let list = query_with_profile(world, Profile::Continental, Region { x, y }).unwrap();
            for candidate in list.fauna.into_iter().flatten() {
                assert_eq!(candidate.id.generator, 2);
                assert!(candidate.supported(|x, y| terrain.cell(x, y).map(|c| c.matter)));
                count += 1;
            }
            if let Some(landmark) = list.landmark {
                assert_eq!(landmark.id.generator, 2);
                assert!(landmark.footprint.supported(|x, y| terrain.cell(x, y).map(|c| c.matter)));
            }
        }
    }
    assert!(count > 32, "too few differentiated habitat candidates");
}
