use eidolith::{genesis::Size, vesper_world::VesperWorld, worldforge::WorldKey};
fn world(seed: i64) -> VesperWorld {
    VesperWorld::begin_continental_versioned(
        WorldKey {
            seed,
            id: [9; 16],
            size: Size::Small,
        },
        5,
        77,
    )
    .unwrap()
}
use eidolith::runtime::EidolithRuntime;
fn command(g: &mut EidolithRuntime, sid: u64, dx: f64, dy: f64) -> bool {
    let d = dx.hypot(dy).max(0.001);
    let rev = g.vesper().wild_frame()[10] as u32;
    let aim = (((dx * 95. / d).round() as i32) << 16) | ((dy * 95. / d).round() as i32 & 65535);
    g.road_use(sid, rev, 258, aim)
}
fn walk(w: VesperWorld, goal: i32, expected: i32) {
    let seed = w.seed;
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(&w.encode_save()).unwrap();
    let start = g.vesper().x;
    let dir = (goal as f64 + 0.5 - start).signum();
    let mut blocked = false;
    for _ in 0..1200 {
        let prev = g.vesper().x;
        if (prev - goal as f64 - 0.5).abs() < 0.4 {
            break;
        }
        g.vesper_step_tick(dir, blocked);
        blocked = !blocked && (g.vesper().x - prev).abs() < 0.01;
    }
    for _ in 0..32 {
        g.vesper_step_tick(0., false);
    }
    let p = g.vesper().roots_frame(101);
    let Some(row) = p[4..].chunks_exact(6).find(|p| p[0] == goal && p[5] == 1) else {
        panic!("blocked seed {seed} goal {goal}")
    };
    assert_eq!(row[3], 0);
    let before = g.vesper().roots_frame(3)[11];
    assert!(command(&mut g, sid, 1., 0.));
    let p = g.vesper().roots_frame(101);
    assert_eq!(row[4], expected);
    assert!(p[4..].chunks_exact(6).any(|p| p[0] == goal && p[3] == 1));
    let interrupted = VesperWorld::decode_save(&g.vesper().encode_save(), 55).unwrap();
    assert_eq!(interrupted.roots_frame(101)[1], 0);
    assert_eq!(interrupted.roots_frame(3)[11], before);
    assert!(interrupted.roots_frame(101)[4..]
        .chunks_exact(6)
        .any(|p| p[0] == goal && p[3] == 0));
    for tick in 0..1200 {
        let mut f = [0; 640];
        g.vesper().read_leviathan_frame(&mut f);
        let from = (8 + f[1] * 6 + f[2] * 3) as usize;
        let target = f[from..from + 4 * f[3] as usize]
            .chunks_exact(4)
            .map(|a| {
                (
                    a[1] as f64 / 64. - g.vesper().x,
                    a[2] as f64 / 64. - g.vesper().y,
                )
            })
            .min_by(|a, b| a.0.hypot(a.1).total_cmp(&b.0.hypot(b.1)));
        if let Some((x, y)) = target {
            if x.hypot(y) < 3.1 {
                command(&mut g, sid, x, y);
            }
            g.vesper_step_tick(
                if x.abs() > 1.6 { x.signum() } else { 0. },
                y < -1.55 && tick % 50 == 0,
            );
        } else {
            g.vesper_step_tick(0., false);
        }
        if g.vesper().roots_frame(101)[1] == 1 {
            println!(
                "cleared seed={seed} spawn={start} x={goal} kind={} copper={} ticks={tick}",
                row[2], row[4]
            );
            let p = g.vesper().roots_frame(101);
            assert_eq!(p[2], row[4]);
            assert_eq!(g.vesper().roots_frame(3)[11], before + row[4]);
            let bytes = g.vesper().encode_save();
            let sid = g.vesper_decode(&bytes).unwrap();
            assert_eq!(g.vesper().encode_save(), bytes);
            let p = g.vesper().roots_frame(101);
            assert_eq!(&p[1..3], &[1, 0]);
            assert!(p[4..].chunks_exact(6).any(|p| p[0] == goal && p[3] == 2));
            let mut copy = EidolithRuntime::new(Default::default()).unwrap();
            let test_sid = copy.vesper_decode(&bytes).unwrap();
            earn_and_spend(&mut copy, test_sid, goal);
            assert!(command(&mut g, sid, 1., 0.));
            assert_eq!(g.vesper().roots_frame(3)[11], before + row[4]);
            return;
        }
    }
    panic!("unfinished seed {seed} goal {goal} x {}", g.vesper().x)
}

#[test]
fn travel_strike_earn_and_reopen() {
    // Real spawn, movement, collision, patrol and command path. No injected positions,
    // gear, damage, defeat, ore or balances. Include negative columns and a holdout.
    for (seed, x, pay) in [
        (50501, 176, 35),
        (42, -365, 35),
        (106, 33, 45),
        (107, 287, 55),
        (115, -98, 55),
        (258, 166, 45),
    ] {
        walk(world(seed), x, pay)
    }
    let key = WorldKey {
        seed: 112,
        id: [9; 16],
        size: Size::Small,
    };
    walk(
        VesperWorld::begin_oath_versioned(key, [29; 16], 5, 77).unwrap(),
        -104,
        45,
    );
}

#[test]
fn fixed_sites_use_dry_unobstructed_ground_and_survive_sector_changes() {
    use eidolith::genesis::Matter;
    let mut kinds = [0; 3];
    for seed in [50501, 42, -1307, 999999] {
        let mut w = world(seed);
        let mut found = std::collections::BTreeMap::new();
        for s in (-16..16).chain((-16..16).rev()) {
            w.x = f64::from(64 * s + 32) + 0.5;
            w.y = f64::from(w.surface(w.x.floor() as i32)) - 0.72;
            let p = w.roots_frame(101);
            assert_eq!(p[0], 0x46495231);
            assert!((0..=3).contains(&p[3]));
            for a in p[4..4 + 6 * p[3] as usize].chunks_exact(6) {
                let (x, y, kind) = (a[0], a[1], a[2]);
                for col in x - 1..=x + 1 {
                    assert_eq!(w.surface(col), y);
                    assert_ne!(w.tile(col, y), 0);
                    assert!((1..=5).all(|h| w.tile(col, y - h) == 0));
                    assert_eq!(w.continental_cell(col, y - 1).unwrap().matter, Matter::Air);
                }
                let water = (x - 9..=x + 9).any(|tx| {
                    w.continental_cell(tx, w.surface(tx) - 1).unwrap().matter == Matter::Water
                });
                let cliff = (x - 9..=x + 9).any(|tx| w.surface(tx) >= y + 3);
                assert_eq!(
                    kind,
                    if water {
                        1
                    } else if cliff {
                        2
                    } else {
                        0
                    }
                );
                if let Some(prev) = found.insert(x.div_euclid(64), (x, y, kind)) {
                    assert_eq!(prev, (x, y, kind))
                } else {
                    kinds[kind as usize] += 1
                }
            }
        }
        assert!(found.len() > 12);
    }
    assert!(kinds.iter().all(|&v| v >= 3));
}

#[test]
fn surveying_never_changes_legacy_world_bytes() {
    for profile in 1..=5 {
        let w = VesperWorld::begin_continental_versioned(
            WorldKey {
                seed: 42,
                id: [9; 16],
                size: Size::Small,
            },
            profile,
            77,
        )
        .unwrap();
        let snapshot = w.encode_save();
        let frame = w.roots_frame(101);
        assert_eq!(frame[0] != 0, profile >= 3);
        assert_eq!(snapshot, w.encode_save());
        assert_eq!(
            VesperWorld::decode_save(&snapshot, 2)
                .unwrap()
                .encode_save(),
            snapshot
        );
    }
}
fn earn_and_spend(g: &mut EidolithRuntime, sid: u64, goal: i32) {
    for _ in 0..70 {
        let dx = goal as f64 + 0.5 - g.vesper().x;
        g.vesper_step_tick(if dx.abs() > 0.12 { dx.signum() } else { 0. }, false);
    }
    for step in 0..5 {
        for dx in [-2, 2, -3, 3] {
            let x = goal + dx;
            let y = g.vesper().surface(x) + step;
            let id = g.vesper().last_edit_event_id + 1;
            for _ in 0..120 {
                g.vesper_step_tick(0., false);
                if g.vesper_work_mine(sid, id, x, y) != eidolith::vesper_world::MINE_WORKING {
                    break;
                }
            }
        }
    }
    let p = g.vesper().roots_frame(102);
    let index = match goal {
        // This holdout has a broken approach after digging. Fail closed.
        166 => {
            assert_eq!(p[26], 0);
            assert_eq!(p[3..7], [0; 4]);
            return;
        }
        33 | 287 => 2,
        -98 => 0,
        _ => 1,
    };
    assert_eq!(p[26], 3);
    let verb = 268 + index as i32;
    assert_eq!(p[index + 3], verb);
    let rev = p[1] as u32;
    assert!(g.road_use(sid, rev, verb, 0));
    assert!(!g.road_use(sid, rev, verb, 0));
    let b = g.vesper().encode_save();
    let w = VesperWorld::decode_save(&b, 55).unwrap();
    let after = w.roots_frame(102);
    assert_eq!(w.encode_save(), b);
    assert_eq!(after[10], p[10] - (p[18 + index] & 255));
    match index {
        0 => {
            assert_eq!(w.inventory[1], p[12] - 1);
            assert_eq!(after[16], 100);
        }
        1 => {
            assert_eq!(w.inventory[2], p[13] - 6);
            assert_eq!(w.inventory[3], p[14] + 4);
            // Place one of the fresh stones on a reachable cut and reopen again.
            let x = goal + 2;
            let y = w.surface(x);
            let mut built = false;
            for dy in (0..=5).rev() {
                if g.vesper_place(sid, g.vesper().last_edit_event_id + 1, x, y + dy, 3)
                    == eidolith::vesper_world::PLACE_READY
                {
                    let saved = VesperWorld::decode_save(&g.vesper().encode_save(), 57).unwrap();
                    assert_eq!(saved.tile(x, y + dy), 3);
                    assert_eq!(saved.inventory[3], w.inventory[3] - 1);
                    built = true;
                    break;
                }
            }
            assert!(built, "no masonry placed on {goal}");
        }
        _ => {
            assert_eq!(w.inventory[3], p[14] - 2);
            assert_eq!(after[17], p[17] + 6);
        }
    }
}
