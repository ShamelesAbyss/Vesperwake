// SPDX-License-Identifier: Apache-2.0
//! Live terrain and rewards, including the real mineral gates from Deep Country.
use super::*;
use crate::{genesis::Size, worldforge::deep_country::cell_meta};

fn key(seed: i64, size: Size) -> WorldKey {
    WorldKey {
        seed,
        size,
        id: [9; 16],
    }
}

fn sites(p: &WorldPlan) {
    let w = p.watershed.as_deref().unwrap();
    let a = w.atlas.as_deref().unwrap();
    let cell = |x, y| w.cell(p, x, y).unwrap();
    assert_eq!((p.spawn_x, p.spawn_y), a.spawn);
    assert_eq!(w.water_top(-p.width / 2 - 1), None);
    assert_eq!(w.water_top(p.width / 2), None);
    for (i, &(x, y)) in a.places.iter().enumerate() {
        assert!(a.places[..i]
            .iter()
            .all(|&(u, v)| x.abs_diff(u) > 8 || y.abs_diff(v) > 6));
        assert!(matches!(
            cell(x, y).matter,
            Matter::Soil | Matter::Stone | Matter::Ice | Matter::Sand
        ));
        assert_eq!(cell(x, y - 1).matter, Matter::Air);
        assert_eq!(cell(x, y - 2).matter, Matter::Air);
    }
    for &(x, y) in &a.places[4..=5] {
        for dx in [1, 2, 3] {
            let c = x + dx * x.signum();
            assert_eq!(cell(c, y).matter, Matter::Water);
            assert_eq!(w.water_top(c), Some(y));
        }
    }
    let (cut, mouth) = a.entrance;
    let floor = a.places[7].1;
    assert!(w.flint(cut, mouth));
    assert_eq!(a.ore(cut - 4, floor), Some(CanonicalMaterial::CopperOre));
    assert_eq!(a.ore(cut + 4, floor), Some(CanonicalMaterial::IronOre));
    assert_eq!(cell(cut - 4, floor).matter, Matter::Stone);
    assert_eq!(cell(cut + 4, floor).matter, Matter::Stone);
    for y in a.chambers {
        assert_eq!(cell(a.shaft, y).matter, Matter::Stone);
        assert_eq!(cell(a.shaft, y - 2).matter, Matter::Air);
    }
    for (x, y) in a.shelves {
        assert_eq!(cell(x, y).matter, Matter::Aetherstone);
        assert_eq!(cell(x, y - 1).matter, Matter::Air);
    }
    assert!((a.shelves[0].1 - 14..a.bell.1).all(|y| cell(a.bell.0, y).matter == Matter::Air));
}

#[test]
fn all_sizes_keep_nine_sites_and_their_resources_at_the_extremes() {
    for size in Size::ALL {
        for (seed, config) in [
            (i64::MIN, ForgeConfig([-3; 24])),
            (i64::MAX, ForgeConfig([3; 24])),
            (
                -17_114_549,
                ForgeConfig(std::array::from_fn(|i| if i % 3 == 0 { -3 } else { 3 })),
            ),
        ] {
            let p = Watershed::configured(key(seed, size), config).unwrap();
            assert_eq!(p.watershed.as_ref().unwrap().config, config);
            assert_eq!(p.version, UNIFIED);
            sites(&p);
        }
    }
}

#[test]
fn malformed_slots_are_rejected_before_geography() {
    for i in 0..24 {
        for n in [i8::MIN, -4, 4, i8::MAX] {
            let mut bad = ForgeConfig::default();
            bad.0[i] = n;
            assert!(!bad.valid());
            assert!(Watershed::configured(key(0, Size::Titanic), bad).is_none());
        }
    }
}

fn measure(slot: usize, value: i8) -> i64 {
    let mut cfg = ForgeConfig::default();
    cfg.0[slot] = value;
    let (mut count, mut weight) = (0_i64, 0_i64);
    for seed in [142, -905, 1_963_716_225] {
        let p = Watershed::configured(key(seed, Size::Tiny), cfg).unwrap();
        let w = p.watershed.as_deref().unwrap();
        sites(&p);
        if matches!(slot,0..=10|17..=20) {
            for x in -p.width / 2 + 1..p.width / 2 - 1 {
                let b = w.bank(x).unwrap();
                let inland = (x - w.west).min(w.east - x);
                let dy = w.column(x - 1).unwrap().surface_y - b.c.surface_y;
                let rise = p.sea_y - b.c.surface_y;
                let pool = (b.c.surface_y - w.water_top(x).unwrap()).max(0);
                let c = b.c;
                let score = match slot {
                    0 => rise.max(0),
                    1 => (rise - 18).max(0).pow(2),
                    2 if inland > 0 => dy.abs(),
                    3 => i32::from(c.province == Province::Ocean),
                    4 if inland < -6 => rise, // shoals below zero, exposed islands above
                    5 if inland > 0 => -rise,
                    6 | 19 if inland > 0 => pool,
                    7 => i32::from(c.province == Province::Forest),
                    8 => i32::from(c.province == Province::DryBasin),
                    9 => i32::from(c.province == Province::Wetland),
                    10 => i32::from(c.province == Province::Alpine),
                    17 => i32::from(b.crack),
                    18 => (i32::from(c.heat) - 1800).abs() + (i32::from(c.moisture) - 2048).abs(),
                    20 if inland < -6 => dy.abs(),
                    _ => 0,
                };
                count += i64::from(score);
            }
            continue;
        }
        for x in (-p.width / 2..p.width / 2).step_by(17) {
            let range = if slot == 14 {
                8..p.height / 4
            } else {
                p.sea_y + 24..p.height * 3 / 4 - 24
            };
            let mut last = None;
            for y in range {
                let mut source = None;
                let c = w.classified_cell(&p, x, y, &mut source).unwrap();
                let yes = match slot {
                    11 => c.matter == Matter::Air,
                    12 => c.matter == Matter::Air && last == Some(Rock::Air),
                    13 => {
                        c.matter == Matter::Air
                            && w.cell(&p, x + 4, y)
                                .is_some_and(|c| c.matter == Matter::Air)
                    }
                    14 | 16 => c.matter == Matter::Aetherstone,
                    15 | 22 => {
                        c.matter == Matter::Stone
                            && matches!(
                                cell_meta(&p, x, y).material,
                                DeepMaterialId::SiltCopperVein | DeepMaterialId::CrystalIronVein
                            )
                    }
                    21 => source.is_some() && source != last,
                    _ => unreachable!(),
                };
                last = source;
                if yes {
                    count += 1;
                    weight += i64::from(y);
                }
            }
        }
    }
    if slot == 22 {
        weight * 100 / count
    } else {
        count
    }
}

#[test]
fn each_terrain_setting_moves_its_own_distribution() {
    for slot in 0..23 {
        let [low, normal, high] = [-3, 0, 3].map(|s| measure(slot, s));
        eprintln!("FORGE dial {slot}: {low} -> {normal} -> {high}");
        assert!(
            low < normal && normal < high,
            "dial {slot}: {low} -> {normal} -> {high}"
        );
    }
}

// Sample the real bank, subsurface, coast and sky. This fingerprint is
// intentionally independent of save identity and Debug formatting.
fn terrain_stamp(p: &WorldPlan) -> u64 {
    let w = p.watershed.as_deref().unwrap();
    let mut stamp = 0xcbf2_9ce4_8422_2325_u64;
    let mut take = |v: i32| stamp = (stamp ^ v as u32 as u64).wrapping_mul(0x100_0000_01b3);
    for v in [p.spawn_x, p.spawn_y, p.west_ocean_end, p.east_ocean_start] {
        take(v)
    }
    for x in (-p.width / 2..p.width / 2).step_by((p.width / 768) as usize) {
        let c = w.column(x).unwrap();
        for v in [
            c.surface_y,
            c.province as i32,
            i32::from(c.moisture),
            i32::from(c.heat),
            i32::from(c.uplift),
        ] {
            take(v)
        }
        for y in [
            c.surface_y,
            c.surface_y - 1,
            c.surface_y + 4,
            c.surface_y + 32,
            p.height / 7,
            p.height / 2,
            p.height * 7 / 8,
        ] {
            let cell = w.cell(p, x, y).unwrap();
            take(cell.matter as i32);
            take(cell.habitat as i32);
            take(cell.layer as i32);
            take(i32::from(w.vein(x, y)));
        }
    }
    stamp
}

#[test]
fn absent_controls_reproduce_earlier_world_profiles() {
    // Recorded by sampling the unmodified adapter at 988de0ea.
    let expected = [
        [0x781ba19a8c92ae16, 0xe7dca7481a42a3dc, 0x090a29eeea98c4f2],
        [0x04c1ec2fa6b45bca, 0x2b49e463c1e042d0, 0x168e8a21ff68ead1],
        [0xceddb2b140220e39, 0x352253f43fd26378, 0x8860c5cbb973cb72],
        [0x17eab79871dd19ae, 0x2b6f7d3fd5cebc52, 0x4c3891015be6efdd],
        [0x08fd39ddbfd42dfe, 0x19799caf186acc96, 0x80f9827c44d9b361],
        [0xb0a3861d21ea0b35, 0xc408dfbb1bf8e558, 0x09828c025b67a0b3],
        [0x4fb95c176dea2133, 0x59980332d59d2a44, 0x860ae7c3bb45b95a],
    ];
    for (size, expected) in Size::ALL.into_iter().zip(expected) {
        let key = key(-905, size);
        for (build, stamp) in [Watershed::build, Watershed::overdrive, Watershed::unified]
            .into_iter()
            .zip(expected)
        {
            let plan = build(key).unwrap();
            assert_eq!(terrain_stamp(&plan), stamp, "{size:?} v{}", plan.version);
        }
        let mut only_wayfires = ForgeConfig::default();
        only_wayfires.0[23] = 3;
        assert_eq!(
            terrain_stamp(&Watershed::configured(key, only_wayfires).unwrap()),
            expected[2]
        );
    }
}

#[test]
fn same_settings_and_seed_replay_without_world_id_leaks() {
    let mut key = key(-17_114_549, Size::Medium);
    let cfg = ForgeConfig(std::array::from_fn(|i| (i % 7) as i8 - 3));
    let first = Watershed::configured(key, cfg).unwrap();
    key.id = [16; 16];
    let other = Watershed::configured(key, cfg).unwrap();
    let w = first.watershed.as_ref().unwrap();
    let v = other.watershed.as_ref().unwrap();
    assert_eq!(terrain_stamp(&first), terrain_stamp(&other));
    assert_eq!(
        w.atlas.as_ref().unwrap().places,
        v.atlas.as_ref().unwrap().places
    );
    for x in (-first.width / 2..first.width / 2).rev() {
        assert_eq!(w.column(x), v.column(x));
        assert_eq!(w.water_top(x), v.water_top(x));
    }
}

#[test]
fn forest_preference_changes_real_surface_tree_coverage() {
    let [thin, balanced, dense] = [-3, 0, 3].map(|level| {
        let mut cfg = ForgeConfig::default();
        cfg.0[7] = level;
        let mut trees = 0;
        for seed in [142, -905, -716_092_311] {
            let w = crate::vesper_world::VesperWorld::begin_forged(key(seed, Size::Tiny), 1, cfg)
                .unwrap();
            let p = w.world_plan().unwrap();
            trees += (-p.width / 2..p.width / 2)
                .filter(|&x| w.forge_tree(x))
                .count();
            let a = p.watershed.as_ref().unwrap().atlas.as_ref().unwrap();
            assert!(w.forge_tree(a.places[0].0 - 3) || w.forge_tree(a.places[0].0 + 3));
        }
        trees
    });
    eprintln!("FORGE canopy {thin} -> {balanced} -> {dense}");
    assert!(thin < balanced && balanced < dense);
}

#[test]
fn every_preset_is_distinct_and_preserves_the_atlas_on_every_size() {
    for size in Size::ALL {
        let mut seen = std::collections::BTreeSet::new();
        for style in footpaths::STYLES {
            let mut cfg = ForgeConfig::default();
            for &(slot, value) in *style {
                cfg.0[slot] = value;
            }
            let p = Watershed::configured(key(-905, size), cfg).unwrap();
            sites(&p);
            assert!(
                seen.insert(terrain_stamp(&p)),
                "repeated geography on {size:?}"
            );
        }
    }
}

#[test]
fn archipelago_crowns_have_real_landings_and_wide_survey_silhouettes() {
    let mut cfg = ForgeConfig::default();
    for &(slot, value) in footpaths::STYLES[3] {
        cfg.0[slot] = value;
    }
    let w = crate::vesper_world::VesperWorld::begin_forged(key(142, Size::Medium), 1, cfg).unwrap();
    let preview = w.forge_preview().unwrap();
    let p = w.world_plan().unwrap();
    let land = p.watershed.as_deref().unwrap();
    for dir in [-1, 1] {
        let mut run = 0;
        let mut islands = 0;
        let mut plateaus = 0;
        let mut wide = 0;
        let mut previous = None;
        for dx in 8..p.width / 2 - land.east - 8 {
            let x = dir * (land.east + dx);
            let height = land.column(x).unwrap().surface_y;
            if height < p.sea_y && Some(height) == previous {
                run += 1;
                if run == 6 {
                    plateaus += 1;
                }
            } else {
                run = 0;
            }
            previous = Some(height);
        }
        assert!(plateaus >= 3, "missing seven-tile island landings");
        run = 0;
        for (i, c) in preview[4..].chunks_exact(8).enumerate() {
            let x = (2 * i as i32 + 1) * p.width / 320 - p.width / 2;
            if x * dir <= land.east {
                continue;
            }
            assert_eq!(c[0], land.column(x).unwrap().surface_y);
            if c[0] <= p.sea_y {
                run += 1
            } else if run > 0 {
                islands += 1;
                wide += i32::from(run >= 3);
                assert!(run >= 2, "single-sample offshore spike");
                run = 0;
            }
        }
        assert!(islands >= 3 && wide >= 2);
    }
}
