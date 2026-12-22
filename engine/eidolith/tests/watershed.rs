use eidolith::{
    genesis::{Matter, Size},
    vesper_world::VesperWorld,
    worldforge::{world_plan::ReservationKind, WorldKey},
};
fn make(seed: i64, id: u8, size: Size) -> VesperWorld {
    VesperWorld::begin_continental_versioned(
        WorldKey {
            seed,
            id: [id; 16],
            size,
        },
        3,
        u64::from(id),
    )
    .unwrap()
}

#[test]
fn twins_visit_reversed_then_edit_only_one() {
    for seed in include_str!("../../../tests/watershed-cohort.txt")
        .lines()
        .map(|s| s.parse::<i64>().unwrap())
    {
        let mut a = make(seed, 1, Size::Tiny);
        let b = make(seed, 2, Size::Tiny);
        let p = a.world_plan().unwrap();
        let other = b.world_plan().unwrap();
        assert_eq!(p.reservations, other.reservations);
        assert_eq!(a.ruins(), b.ruins());
        assert!(p.reservation(ReservationKind::SpawnPlateau).is_none());
        let sx = p.spawn_x;
        let sy = p.spawn_y - p.y_offset;
        let mut coords = vec![];
        for x in -512..512 {
            let y = a.surface(x);
            for j in -2..=3 {
                coords.push((x, y + j));
            }
            for j in (0..512).step_by(31) {
                coords.push((x, j - p.y_offset));
            }
        }
        for site in &p.reservations {
            for x in site.left..=site.right {
                for y in site.top..=site.bottom {
                    coords.push((x, y - p.y_offset));
                }
            }
        }
        let sample = |w: &VesperWorld, (x, y)| {
            (
                w.continental_cell(x, y),
                w.tile(x, y),
                w.mineral_at(x, y),
                w.deep_cell_meta(x, y),
            )
        };
        let first: Vec<_> = coords.iter().map(|&xy| sample(&a, xy)).collect();
        for (&xy, want) in coords.iter().zip(first).rev() {
            assert_eq!(sample(&b, xy), want, "seed {seed} {xy:?}");
        }
        assert_eq!(a.continental_cell(sx, sy - 1).unwrap().matter, Matter::Air);
        assert_ne!(a.tile(sx, sy), 0);
        let pristine = b.encode_save();
        for _ in 0..12 {
            a.step_tick(0., false);
        }
        assert!(a.mine(1, 1, sx, sy), "{seed}");
        assert!(!a.mine(1, 1, sx, sy));
        let bytes = a.encode_save();
        let cold = VesperWorld::decode_save(&bytes, 3).unwrap();
        assert_eq!(cold.tile(sx, sy), 0);
        assert_ne!(b.tile(sx, sy), 0);
        assert_eq!(pristine, b.encode_save());
        assert_eq!(cold.encode_save(), bytes);
        assert_eq!(cold.terrain_version(), 3);
        assert_eq!(cold.ruins(), b.ruins());
    }
}

#[test]
fn all_scales_support_both_oceans_and_a_new_oath() {
    for (i, size) in Size::ALL.into_iter().enumerate() {
        let key = WorldKey {
            seed: i as i64 - 11,
            id: [97; 16],
            size,
        };
        use eidolith::worldforge::watershed::{COSMO_RIVER, UNIFIED, VERSION};
        for profile in [VERSION, COSMO_RIVER, UNIFIED] {
            let w = VesperWorld::begin_oath_versioned(key, [4; 16], profile, 1).unwrap();
            let p = w.world_plan().unwrap();
            let edge = p.width / 2;
            assert_ne!(
                w.continental_cell(-edge, 8).unwrap().habitat,
                w.continental_cell(edge - 1, 8).unwrap().habitat
            );
            assert_eq!(w.continental_cell(edge, 8), None);
            let bytes = w.encode_save();
            assert_eq!(
                VesperWorld::decode_save(&bytes, 2).unwrap().encode_save(),
                bytes
            );
            assert_eq!(w.terrain_version(), profile);
        }
        assert!(VesperWorld::begin_oath_versioned(key, [4; 16], u16::MAX, 1).is_none());
    }
}
