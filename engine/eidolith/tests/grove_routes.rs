//! Player-input route smoke tests. No position, inventory or terrain injection.
use eidolith::{
    genesis::Size,
    materials::CanonicalMaterial,
    vesper_world::VesperWorld,
    worldforge::{world_plan::ReservationKind, WorldKey},
};

fn tap(w: &mut VesperWorld, action: i32) {
    let page = if action >= 160 { 3 } else { 1 };
    let p = w.roots_frame(page);
    assert!(p[3..7].contains(&action), "missing {action} in {p:?}");
    assert!(w.roots_use(w.world_session_id, p[1] as u32, action));
    assert!(!w.roots_use(w.world_session_id, p[1] as u32, action));
}
fn reopen(w: &VesperWorld) -> VesperWorld {
    let b = w.encode_save();
    let r = VesperWorld::decode_save(&b, w.world_session_id + 1).unwrap();
    assert_eq!(r.encode_save(), b);
    assert_eq!(r.terrain_version(), w.terrain_version());
    r
}
fn walk(w: &mut VesperWorld, x: i32) {
    let goal = f64::from(x) + 0.5;
    for _ in 0..250 {
        if (goal - w.x).abs() < 0.07 {
            return;
        }
        w.step_tick((goal - w.x).signum(), false);
    }
    panic!("stuck going to {x} at {} {}", w.x, w.y);
}

#[test]
fn axe_harvest_home_market_and_flint() {
    for (version, seed) in [
        (1, 8),
        (1, 1),
        (2, 40101),
        (2, 40202),
        (2, 40303),
        (2, -71432969),
        (2, 81013277),
        (2, 71922391),
    ] {
        let key = WorldKey {
            seed,
            id: [47; 16],
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_continental_versioned(key, version, 7).unwrap();
        for _ in 0..12 {
            w.step_tick(0., false);
        }
        let home = w.x.floor() as i32;
        for v in 120..=123 {
            tap(&mut w, v);
        }
        w = reopen(&w);
        let f = w.roots_frame(1);
        println!(
            "V{version} Tiny {seed}, home {home}, bearing {}, initial {:?}",
            f[26],
            &f[15..20]
        );
        if version == 2 {
            let plan = w.world_plan().unwrap();
            let ed = plan.reservation(ReservationKind::EarlyDiscovery).unwrap();
            let (x, y) = (ed.anchor_x, ed.anchor_y - plan.y_offset);
            let dm = plan.reservation(ReservationKind::DescentMouth).unwrap();
            if seed == 40101 {
                assert_eq!((x, y, dm.anchor_x), (-7, 8, 15));
            }
            assert_eq!(w.mineral_at(x, y), CanonicalMaterial::FlintDeposit);
            walk(&mut w, x + (home - x).signum());
            for i in 1..=60 {
                w.step_tick(0., false);
                if w.mine(w.world_session_id, i, x, y) && w.flint > 0 {
                    break;
                }
            }
            assert_eq!(w.flint, 1);
            w = reopen(&w);
            walk(&mut w, home);
            assert_eq!(w.roots_frame(1)[26], f[26]);
            assert_ne!(f[26], 0);
            walk(&mut w, home + f[26]);
        }
        let p = w.roots_frame(1);
        assert!(matches!(p[17], 2 | 3), "{p:?}");
        assert_eq!(p[15], home + f[26]);
        if version == 1 && seed == 8 {
            assert_eq!(&p[15..20], &[-1, 8, 2, 9, 4]);
        }
        if version == 2 {
            let plan = w.world_plan().unwrap();
            assert!(plan.reservation_at(p[15], p[16] + plan.y_offset).is_none());
        }
        for _ in 0..p[19] {
            tap(&mut w, 124);
            for _ in 0..12 {
                w.step_tick(0., false);
            }
        }
        w = reopen(&w);
        for _ in 0..8 {
            w.step_tick(0., false);
        }
        tap(&mut w, 125);
        assert_eq!(w.roots.timber, p[27]);
        assert!(p[27] >= 8);
        w = reopen(&w);
        assert_eq!(w.trees_frame(p[15] - w.x.floor() as i32)[2], 6);
        println!(
            "harvest {:?}, {} timber, after collection {:?}",
            &p[15..20],
            p[27],
            &w.roots_frame(1)[3..7]
        );
        walk(&mut w, home);
        tap(&mut w, 163);
        tap(&mut w, 164);
        w = reopen(&w);
        assert_eq!(w.roots.timber, p[27] - 1);
        assert_eq!(w.roots_frame(3)[11], 60);
        assert_eq!(w.flint, i32::from(version == 2));
        if version == 2 {
            let dm = w
                .world_plan()
                .unwrap()
                .reservation(ReservationKind::DescentMouth)
                .unwrap();
            walk(&mut w, dm.anchor_x + 3 * (home - dm.anchor_x).signum());
            assert!(w.is_grounded());
        }
    }
}

#[test]
fn first_expedition_bearings_survive_the_entire_size_range() {
    for seed in [-71432969, 81013277, 71922391] {
        for size in Size::ALL {
            let key = WorldKey {
                seed,
                id: [69; 16],
                size,
            };
            let mut w = VesperWorld::begin_deep_country(key, 19).unwrap();
            for _ in 0..30 {
                w.step_tick(0., false);
            }
            let home = w.x.floor() as i32;
            let tree = w.roots_frame(1)[26];
            let dig = w.roots_frame(2);
            let river = w.roots_frame(4);
            let grade = (-72..72)
                .map(|i| w.surface(home + i).abs_diff(w.surface(home + i + 1)))
                .max()
                .unwrap();
            let density = (-8..=7)
                .map(|i| {
                    w.roots_frame(40 + i)
                        .chunks_exact(7)
                        .filter(|stem| matches!(stem[2], 2 | 3))
                        .count()
                })
                .sum::<usize>();
            println!("SURVEY {seed} {size:?} spawn={home} tree={tree} flint={} site={} kind={} shaft={} floor={} largest_step={grade} mature={density}",river[21],river[15],river[9],dig[21],dig[22]);
            assert_eq!(w.terrain_version(), 2);
            assert_ne!(tree, 0);
            assert_eq!(
                w.mineral_at(river[21], river[16]),
                CanonicalMaterial::FlintDeposit
            );
            for v in 120..=123 {
                tap(&mut w, v);
            }
            let r = reopen(&w);
            assert_eq!(r.roots_frame(1)[26], tree);
            assert_eq!(&r.roots_frame(4)[15..22], &river[15..22]);
        }
    }
}
