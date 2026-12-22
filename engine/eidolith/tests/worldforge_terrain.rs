use eidolith::chunk::{Chunk, CHUNK_SIDE};
use eidolith::genesis::{Matter, Size};
use eidolith::worldforge::terrain::{Province, TerrainProfile};
use eidolith::worldforge::{WorldKey, WorldSession};

fn key(seed: i64, size: Size) -> WorldKey {
    WorldKey { id: [3; 16], seed, size }
}

#[test]
fn region_fields_and_chunk_cells_are_seam_safe_and_order_independent() {
    for seed in [i64::MIN, -17, 0, 82, i64::MAX] {
        let profile = TerrainProfile::new(key(seed, Size::Tiny));
        for cy in [4, 7, 8] {
            for cx in [-2, -1, 0, 1] {
                let k = Chunk { x: cx, y: cy };
                let tiled = profile.generate(k).unwrap();
                for j in (0..tiled.len()).rev() {
                    let x = cx * CHUNK_SIDE + j as i32 % CHUNK_SIDE;
                    let y = cy * CHUNK_SIDE + j as i32 / CHUNK_SIDE;
                    assert_eq!(Some(tiled[j]), profile.cell(x, y));
                }
            }
        }
        for x in -500..499 {
            let a = profile.column(x).unwrap();
            let b = profile.column(x + 1).unwrap();
            assert!(a.surface_y.abs_diff(b.surface_y) <= 8, "cliff {x} {seed}");
            assert!(a.heat.abs_diff(b.heat) < 240, "heat seam at {x}");
            assert!(a.moisture.abs_diff(b.moisture) < 240, "moisture seam at {x}");
        }
    }
}

#[test]
fn different_seeds_change_geography_and_caves_not_just_palette() {
    let survey = |seed, id| {
        let profile = TerrainProfile::new(WorldKey { id: [id; 16], ..key(seed, Size::Tiny) });
        let columns: Vec<_> = (-375..375).map(|x| profile.column(x).unwrap()).collect();
        let caves: Vec<_> = (190..290).step_by(3).flat_map(|y| {
            (-370..370).step_by(3).map(move |x| profile.cell(x, y).unwrap().matter)
        }).collect();
        (columns, caves)
    };
    let (a, ac) = survey(82, 1);
    let (b, bc) = survey(-17, 1);
    assert_eq!(survey(82, 1), survey(82, 2), "slot identity is not world entropy");
    assert!(a.iter().zip(b).filter(|(a, b)| a.surface_y.abs_diff(b.surface_y) >= 3).count() > 100);
    let mut provinces = Vec::new();
    for col in &a {
        if !provinces.contains(&col.province) {
            provinces.push(col.province);
        }
    }
    assert!(provinces.len() >= 3, "expected three inland provinces, got {provinces:?}");
    assert!(ac.contains(&Matter::Air) && ac.contains(&Matter::Stone));
    assert!(ac.iter().zip(bc).filter(|(a, b)| **a != *b).count() > 250);
}

#[test]
fn each_size_has_two_continuous_oceans_a_land_interior_and_a_bedrock_limit() {
    for size in [Size::Tiny, Size::Small, Size::Medium, Size::Large, Size::Vast, Size::Colossal, Size::Titanic] {
        let (width, height) = size.dimensions();
        let range = -(width / 2)..width / 2;
        for seed in [-1, 0, 1111] {
            let profile = TerrainProfile::new(key(seed, size));
            let sea = profile.column(0).unwrap().sea_y;
            for x in [range.start, range.start + 8, range.end - 9, range.end - 1] {
                assert_eq!(profile.column(x).unwrap().province, Province::Ocean);
                assert_eq!(profile.cell(x, sea).unwrap().matter, Matter::Water);
                assert_eq!(profile.cell(x, height - 1).unwrap().matter, Matter::Bedrock);
            }
            assert!(profile.column(0).unwrap().surface_y < sea);
            assert!(profile.column(range.start - 1).is_none());
            assert!(profile.column(range.end).is_none());
            assert!(profile.cell(0, height).is_none());
            assert!(profile.generate(Chunk { x: i32::MAX, y: 0 }).is_none());
        }
    }
}

#[test]
fn constructing_or_sampling_profile_cannot_change_ewfg_v1() {
    let k = key(82, Size::Tiny);
    let before = WorldSession::new(k, 2, 2).unwrap().snapshot();
    let p = TerrainProfile::new(k);
    assert!(p.column(0).is_some());
    assert!(p.generate(Chunk { x: 0, y: 5 }).is_some());
    assert_eq!(before, WorldSession::new(k, 2, 2).unwrap().snapshot());
    assert!(WorldSession::reopen(k, 2, 2, &before).is_ok());
}

#[test]
fn deep_layers_keep_buried_ages_and_a_lava_basin_above_bedrock() {
    use eidolith::genesis::{Habitat, Layer};
    for size in [Size::Tiny, Size::Large, Size::Titanic] {
        let (_, height) = size.dimensions();
        for seed in [-17, 0, 82] {
            let profile = TerrainProfile::new(key(seed, size));
            let buried = profile.cell(0, height * 11 / 16).unwrap();
            assert_eq!((buried.layer, buried.habitat), (Layer::BuriedAges, Habitat::BuriedAges));
            let abyss = profile.cell(0, height * 13 / 16).unwrap();
            assert_eq!((abyss.layer, abyss.habitat), (Layer::AbyssalCrust, Habitat::AbyssalCrust));
            let lava_y = height * 15 / 16 + 2;
            assert!((-350..350).any(|x| {
                let magma = profile.cell(x, lava_y).unwrap();
                magma.layer == Layer::Infernum && magma.matter == Matter::Lava
            }), "seed {seed}, size {size:?}");
            for y in [height - 2, height - 1] {
                assert_eq!(profile.cell(0, y).unwrap().matter, Matter::Bedrock);
            }
        }
    }
}

#[test]
fn offshore_bed_keeps_water_above_and_allows_caves_far_below() {
    let profile = TerrainProfile::new(key(82, Size::Tiny));
    for range in [-510..-410, 410..510] {
        let mut deep_air = 0;
        let mut deep_rock = 0;
        for x in range {
            let c = profile.column(x).unwrap();
            assert_eq!(c.province, Province::Ocean);
            assert_eq!(profile.cell(x, c.sea_y).unwrap().matter, Matter::Water);
            assert_eq!(profile.cell(x, c.surface_y).unwrap().matter, Matter::Sand);
            for depth in 105..165 {
                match profile.cell(x, c.surface_y + depth).unwrap().matter {
                    Matter::Air => deep_air += 1,
                    Matter::Stone => deep_rock += 1,
                    _ => {}
                }
            }
        }
        assert!(deep_air > 200 && deep_rock > 200);
    }
}
