// SPDX-License-Identifier: Apache-2.0
use eidolith::{
    genesis::Size,
    vesper_world::VesperWorld,
    worldforge::{
        cosmogenesis::{ModifierFlags, WorldDescriptor, WorldPlan},
        WorldKey,
    },
};
fn key(seed: i64) -> WorldKey {
    WorldKey {
        seed,
        size: Size::Tiny,
        id: [7; 16],
    }
}
fn compare(w: &VesperWorld, x: i32, y: i32, width: usize, height: usize) {
    let n = width * height;
    let mut buf = vec![254; n + 1];
    assert_eq!(w.sample_viewport(x, y, width, height, &mut buf), n);
    assert_eq!(buf[n], 254);
    for (i, t) in buf[..n].iter().enumerate() {
        assert_eq!(*t, w.tile(x + (i % width) as i32, y + (i / width) as i32));
    }
}
#[test]
fn different_namespaces_no_conversion() {
    for seed in [9, 36, 8, 40101, -71432969, 918812830, -1920078143, 56647743] {
        let w = VesperWorld::begin_continental_versioned(key(seed), 3, 10).unwrap();
        let bytes = w.encode_save();
        assert_eq!(
            (&bytes[0..4], &bytes[6..8], bytes[33]),
            (&b"VPC1"[..], &[0, 3][..], b'W')
        );
        assert!(WorldDescriptor::decode_bytes(&bytes).is_err());
        let desc = WorldDescriptor::new(Size::Tiny, seed, ModifierFlags(0));
        let ecds = desc.encode_bytes();
        assert_eq!(&ecds[..10], b"ECDS\x01\0\x06\0\x01\0");
        assert!(VesperWorld::decode_save(&ecds, 11).is_err());
        let new = WorldPlan::build(WorldDescriptor::decode_bytes(&ecds).unwrap());
        let old = VesperWorld::decode_save(&bytes, 11).unwrap();
        assert_eq!(old.terrain_version(), 3);
        let mut field = [255; 37 * 41];
        let mut tiles = [255; 37 * 41];
        assert_eq!(old.sample_field(-18, 7, 37, 41, &mut field), field.len());
        old.sample_viewport(-18, 7, 37, 41, &mut tiles);
        assert_eq!(field, tiles);
        assert_eq!(old.encode_save(), bytes);
        assert_eq!(new.descriptor.seed, seed);
        assert!(new.explain_cell(new.spawn_x, new.spawn_y).is_some());
        eprintln!(
            "seed={seed} old=({}, {}) cosmogenesis=({}, {}) reservoirs={} fingerprint={:016x}",
            old.x,
            old.y,
            new.spawn_x,
            new.spawn_y,
            new.reservoirs.len(),
            new.fingerprint
        );
    }
}
#[test]
fn advance_strips_are_bounded_and_reversible() {
    let mut w = VesperWorld::begin_continental_versioned(key(-71432969), 2, 7).unwrap();
    let save = w.encode_save();
    compare(&w, -128, -17, 44, 30);
    assert_eq!(w.roots_frame(97), [0; 28]);
    compare(&w, -127, -17, 44, 30);
    assert_eq!(&w.roots_frame(97)[..3], &[0, 16, 1]);
    for _ in 0..16 { w.roots_frame(97); }
    assert_eq!(&w.roots_frame(97)[..3], &[0, 180, 0]);
    compare(&w, -126, -17, 44, 30);
    assert_eq!(w.roots_frame(97)[0], 30);
    compare(&w, -127, -17, 44, 30);
    assert_eq!(w.roots_frame(97)[0], 60);
    for &(x,y) in &[(-128,-18),(0,-18),(128,-18),(-128,-18),(127,110),(-128,-18)] {
        compare(&w,x,y,44,30);
        for _ in 0..8 { w.roots_frame(97); }
    }
    assert_eq!(w.encode_save(),save);
    w.world_session_id += 1;
    compare(&w, -127, -17, 44, 30);
    assert_eq!(w.roots_frame(97), [0; 28]);
}

#[test]
fn negative_seam_reversal_and_shape_change() {
    let mut w = VesperWorld::begin_continental_versioned(key(-71432969), 2, 7).unwrap();
    let save = w.encode_save();
    for (x, y) in [
        (-17, -22),
        (-17, -22),
        (-16, -22),
        (-17, -22),
        (-17, -23),
        (-17, -22),
    ] {
        compare(&w, x, y, 40, 30);
    }
    assert_eq!(w.river_view_stats(), Some([6, 1, 1340, 5860, 4, 0, 1, 0]));
    compare(&w, 210, 40, 40, 30);
    compare(&w, 210, 40, 30, 40);
    w.world_session_id = 8;
    compare(&w, 210, 40, 30, 40);
    assert_eq!(w.river_view_stats().unwrap()[5], 2);
    assert_eq!(w.encode_save(), save);
    assert!(w.clone().river_view_stats().is_none());
    assert!(VesperWorld::decode_save(&save, 9)
        .unwrap()
        .river_view_stats()
        .is_none());
    let mut short = [254; 3];
    assert_eq!(w.sample_viewport(-3, 0, 5, 2, &mut short), 3);
    assert_eq!(short, [w.tile(-3, 0), w.tile(-2, 0), w.tile(-1, 0)]);
}
#[test]
#[cfg(not(feature = "horizon-comparison"))]
fn dig_move_and_cold_return_without_regeneration() {
    use eidolith::vesper_world::PLACE_READY;
    for seed in [9, 36, 918812830, -1920078143, 56647743] {
        let mut w = VesperWorld::begin_continental_versioned(key(seed), 3, 1).unwrap();
        for _ in 0..15 {
            w.step_tick(0., false);
        }
        let x = w.x.floor() as i32;
        let y = w.surface(x);
        let t = w.tile(x, y);
        let inv = w.inventory;
        compare(&w, x - 15, y - 16, 32, 32);
        assert!(w.mine(1, 1, x, y));
        assert_eq!(w.tile(x, y), 0);
        assert_eq!(w.inventory[t as usize], inv[t as usize] + 1);
        compare(&w, x - 15, y - 16, 32, 32);
        let (a, b) = (-3..=3)
            .flat_map(|dx| (-3..1).map(move |dy| (x + dx, y + dy)))
            .find(|&(u, v)| u != x && w.placement_check(u, v, t) == PLACE_READY)
            .unwrap();
        assert_eq!(w.place(1, 2, a, b, t), PLACE_READY);
        compare(&w, x - 15, y - 16, 32, 32);
        let stats = w.river_view_stats().unwrap();
        assert_eq!(stats[2], 1024);
        assert_eq!(stats[3], 2048);
        assert!(stats[7] >= 3);
        let cold = VesperWorld::decode_save(&w.encode_save(), 2).unwrap();
        assert_eq!(
            (cold.tile(x, y), cold.tile(a, b), cold.inventory),
            (0, t, inv)
        );
        compare(&cold, x - 15, y - 16, 32, 32);
        let sibling = VesperWorld::begin_continental_versioned(
            WorldKey {
                id: [8; 16],
                ..key(seed)
            },
            3,
            3,
        )
        .unwrap();
        assert_eq!((sibling.tile(x, y), sibling.tile(a, b)), (t, 0));
    }
}

#[test]
fn cosmo_river_worlds_are_distinct_and_preserve_history() {
    use eidolith::vesper_world::PLACE_READY;
    for size in Size::ALL {
        for seed in [9, 36, 8, 40101, -71432969, 918812830, -1920078143, 56647743] {
            let key = WorldKey { size, ..key(seed) };
            let mut w = VesperWorld::begin_continental_versioned(key, 4, 1)
                .unwrap_or_else(|| panic!("spawn {seed} {size:?}"));
            let p = w.world_plan().unwrap();
            let land = p.watershed.as_ref().unwrap();
            let forge = land.forge_plan().unwrap();
            assert_eq!(forge.descriptor.seed, seed);
            assert_eq!(p.sea_y, forge.sea_y);
            let origin = (p.spawn_x, p.spawn_y);
            let mut strata = [0; 36 * 16];
            assert_eq!(
                w.sample_field(-18, p.height / 2 - p.y_offset, 36, 16, &mut strata),
                strata.len()
            );
            let mut open = 0;
            for y in (p.height / 2)..(p.height / 2 + 16) {
                for x in -18..18 {
                    let matter = land.stratum(x, y).unwrap();
                    assert_eq!(
                        matter,
                        eidolith::worldforge::cosmogenesis::pipeline::sample_cosmo_matter(
                            forge, x, y
                        )
                    );
                    let packed = strata[((y - p.height / 2) * 36 + x + 18) as usize];
                    assert_eq!(packed >> 3, matter as u8);
                    assert_eq!(packed & 7, w.tile(x, y - p.y_offset));
                    if !matter.is_solid() {
                        open += 1;
                    }
                }
            }
            for _ in 0..15 {
                w.step_tick(0., false);
            }
            let x = w.x.floor() as i32;
            let y = w.surface(x);
            eprintln!("profile4 {size:?} seed={seed} spawn={origin:?} deck=({x},{y}) void={open}");
            assert!(w.is_grounded() && !w.blocked(w.x, w.y));
            let t = w.tile(x, y);
            let inv = w.inventory;
            compare(&w, x - 15, y - 16, 32, 32);
            assert!(w.mine(1, 1, x, y), "mine {seed} {size:?}");
            assert_eq!(w.inventory[t as usize], inv[t as usize] + 1);
            let (a, b) = (-3..=3)
                .flat_map(|dx| (-3..1).map(move |dy| (x + dx, y + dy)))
                .find(|&(u, v)| u != x && w.placement_check(u, v, t) == PLACE_READY)
                .unwrap();
            assert_eq!(w.place(1, 2, a, b, t), PLACE_READY);
            let bytes = w.encode_save();
            assert_eq!((&bytes[6..8], bytes[33]), (&[0, 4][..], b'C'));
            let cold = VesperWorld::decode_save(&bytes, 2).unwrap();
            assert_eq!(cold.terrain_version(), 4);
            assert_eq!(
                (cold.tile(x, y), cold.tile(a, b), cold.inventory),
                (0, t, inv)
            );
            let mut after = [255; 32 * 32];
            for world in [&w, &cold] {
                for left in [x - 15, x - 16, x - 15] {
                    assert_eq!(
                        world.sample_field(left, y - 16, 32, 32, &mut after),
                        after.len()
                    );
                    assert_eq!(after[(16 * 32 + x - left) as usize], 0);
                    assert_eq!(after[((b - y + 16) * 32 + a - left) as usize], t);
                    for (i, cell) in after.iter().enumerate() {
                        assert_eq!(
                            cell & 7,
                            world.tile(left + (i % 32) as i32, y - 16 + (i / 32) as i32)
                        );
                    }
                }
            }
            assert_eq!(cold.encode_save(), bytes);
            compare(&cold, x - 15, y - 16, 32, 32);
            compare(&cold, -18, 45, 36, 22);
        }
    }
}
