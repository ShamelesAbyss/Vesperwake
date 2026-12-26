use eidolith::{
    genesis::Size,
    vesper_world::{crc32_ieee, VesperWorld},
    worldforge::{watershed::ForgeConfig, WorldKey},
};

fn settings(edits: &[(usize, i8)]) -> ForgeConfig {
    let mut f = ForgeConfig::default();
    for &(i, v) in edits {
        f.0[i] = v
    }
    f
}

#[test]
fn forge_transect_matches_reopened_geography_and_ignores_identity() {
    use eidolith::genesis::{Layer, Matter};
    let mut islands = 0;
    let styles: &[&[(usize, i8)]] = &[
        &[],
        &[(0, -1), (6, 3), (9, 2), (19, 3), (7, 1)],
        &[(1, 2), (2, 3), (5, 2), (11, 1), (17, 3), (21, 2)],
        &[(3, 3), (4, 3), (20, 2), (9, 1)],
        &[(0, 2), (1, 3), (2, 1), (7, 2), (10, 3)],
        &[(11, 3), (12, 2), (13, 3), (16, 2), (22, 1)],
        &[(0, 1), (1, 1), (14, 3), (18, 1)],
        &[(7, 2), (15, 1), (22, -2), (23, 3)],
        &[(8, 2), (10, 1), (15, -2), (18, 3), (22, 2), (23, -2)],
    ];
    for (i, &size) in Size::ALL.iter().enumerate() {
        let seed = [142, -716092311, 142, 96543217, -2439877, 11967, 251203][i];
        let mut pages = std::collections::HashSet::new();
        for &style in styles {
            let key = WorldKey {
                id: [1; 16],
                size,
                seed,
            };
            let config = settings(style);
            let preview = VesperWorld::begin_forged(key, 1, config)
                .unwrap()
                .forge_preview()
                .unwrap();
            assert!(pages.insert(preview), "duplicate preview {i} {style:?}");
            let key = WorldKey { id: [7; 16], ..key };
            let w = VesperWorld::begin_forged(key, 2, config).unwrap();
            let save = w.encode_save();
            if style.is_empty() {
                assert_eq!(
                    save,
                    VesperWorld::begin_continental_versioned(key, 5, 2)
                        .unwrap()
                        .encode_save()
                );
            } else {
                assert_eq!(save[33], b'F');
            }
            let opened = VesperWorld::decode_save(&save, 3).unwrap();
            assert_eq!(opened.encode_save(), save);
            assert_eq!(opened.forge_preview().unwrap(), preview);
            let (width, height) = size.dimensions();
            assert_eq!(&preview[..3], &[0x56574631, width, height]);
            let plan = opened.world_plan().unwrap();
            for (j, col) in preview[4..].chunks_exact(8).enumerate() {
                let x = (j as i32 * 2 + 1) * width / 320 - width / 2;
                assert_eq!(col[0], opened.surface(x) + plan.y_offset);
                if col[4] >= 0 {
                    let sky = plan
                        .watershed
                        .as_ref()
                        .unwrap()
                        .cell(plan, x, col[4])
                        .unwrap();
                    assert!(col[4] < col[0]);
                    assert!(matches!(
                        sky.layer,
                        Layer::AstralFrontier | Layer::EmpyreanReach
                    ));
                    assert_eq!(sky.matter, Matter::Aetherstone);
                    islands += 1;
                }
                assert_eq!(
                    col[1],
                    plan.watershed
                        .as_ref()
                        .unwrap()
                        .water_top(x)
                        .unwrap()
                        .min(col[0])
                );
                assert!(
                    col[1] <= col[0]
                        && col[0] < height
                        && col[1] >= 0
                        && (-1..height).contains(&col[4])
                );
            }
        }
    }
    assert!(islands > 0, "no genuine sky island reported");
}

#[test]
fn custom_world_retains_oath_and_fails_closed_on_corrupt_or_unversioned_settings() {
    let key = WorldKey {
        id: [7; 16],
        size: Size::Small,
        seed: -451,
    };
    let config = settings(&[(3, 3), (4, 3), (23, -2)]);
    assert!(VesperWorld::begin_forged(key, 1, ForgeConfig([4; 24])).is_none());
    for hero in [[0; 16], key.id] {
        assert!(VesperWorld::begin_forged_oath(key, hero, 1, config).is_none());
    }
    let w = VesperWorld::begin_forged_oath(key, [23; 16], 1, config).unwrap();
    let save = w.encode_save();
    let opened = VesperWorld::decode_save(&save, 2).unwrap();
    assert_eq!(opened.roots_frame(31)[1], 1);
    assert_eq!(opened.roots_frame(31), w.roots_frame(31));
    let n = save.len();
    assert_eq!(&save[n - 40..n - 36], b"VWF1");
    for (offset, value) in [
        (33, b'I'),
        (33, b'U'),
        (n - 40, b'X'),
        (n - 37, b'2'),
        (n - 36, 4),
        (n - 13, 252),
        (n - 12, 0),
    ] {
        let mut bad = save.clone();
        bad[offset] = value;
        reject(bad);
    }
    let mut empty = save.clone();
    empty[n - 36..n - 12].fill(0);
    reject(empty);
    let mut short = save;
    short.drain(n - 40..n - 12);
    reject(short);
    fn reject(mut bytes: Vec<u8>) {
        let end = bytes.len() - 4;
        let crc = crc32_ieee(&bytes[..end]);
        bytes[end..].copy_from_slice(&crc.to_be_bytes());
        assert!(VesperWorld::decode_save(&bytes, 3).is_err());
    }
}

#[test]
fn watch_density_changes_actual_sites_without_rewriting_the_landscape() {
    let mut total = [0; 7];
    for seed in [42, 142, -1307, 999999] {
        let key = WorldKey {
            id: [18; 16],
            size: Size::Medium,
            seed,
        };
        let plain = VesperWorld::begin_forged(key, 1, ForgeConfig::default())
            .unwrap()
            .forge_preview()
            .unwrap();
        for delta in -3..=3 {
            let config = settings(&[(23, delta)]);
            let w = VesperWorld::begin_forged(key, 1, config).unwrap();
            let mut w = VesperWorld::decode_save(&w.encode_save(), 2).unwrap();
            assert_eq!(w.forge_preview().unwrap(), plain);
            let mut seen = std::collections::BTreeMap::new();
            for x in (-2048..2048).step_by(32) {
                w.x = f64::from(x) + 0.5;
                w.y = f64::from(w.surface(x)) - 0.72;
                let page = w.roots_frame(101);
                assert!((0..=3).contains(&page[3]));
                for row in page[4..4 + 6 * page[3] as usize].chunks_exact(6) {
                    let pose = (row[1], row[2]);
                    if let Some(old) = seen.insert(row[0], pose) {
                        assert_eq!(pose, old);
                    }
                }
            }
            assert!(seen
                .keys()
                .zip(seen.keys().skip(1))
                .all(|(a, b)| b - a >= 20));
            total[(delta + 3) as usize] += seen.len();
        }
    }
    assert!(
        total.windows(2).all(|counts| counts[1] > counts[0]),
        "{total:?}"
    );
}

#[test]
fn crystal_vault_below_a_high_ridge_is_not_a_sky_island() {
    use eidolith::genesis::{Habitat, Layer, Matter};
    let key = WorldKey {
        id: [1; 16],
        seed: -83,
        size: Size::Tiny,
    };
    let config = settings(&[(0, 3), (1, 3), (2, 3), (14, -3), (16, 3), (17, 3)]);
    let w = VesperWorld::begin_forged(key, 1, config).unwrap();
    let p = w.world_plan().unwrap();
    let cell = p.watershed.as_ref().unwrap().cell(p, 227, 123).unwrap();
    assert_eq!(cell.layer, Layer::HollowDeeps);
    assert_eq!(cell.habitat, Habitat::CrystalVault);
    assert_eq!(cell.matter, Matter::Aetherstone);
    let page = w.forge_preview().unwrap();
    let col = &page[4 + 115 * 8..];
    assert_eq!(col[0], 85);
    assert_eq!(col[4], -1);
}
