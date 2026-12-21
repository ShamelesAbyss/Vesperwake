use eidolith::{genesis::Size, vesper_world::*, worldforge::WorldKey};
fn world(seed: i64) -> VesperWorld {
    VesperWorld::begin_continental(
        WorldKey {
            seed,
            size: Size::Tiny,
            id: [6; 16],
        },
        91,
    )
    .unwrap()
}
fn walk(w: &mut VesperWorld, column: i32) {
    for _ in 0..10000 {
        let d = column as f64 + 0.5 - w.x;
        if d.abs() < 0.07 && w.is_grounded() {
            return;
        }
        let jump = w.is_grounded()
            && w.surface((w.x + d.signum() * 0.44).floor() as i32) < (w.y + 0.72).round() as i32;
        w.step_tick((d / 0.11).clamp(-1., 1.), jump)
    }
    panic!("stuck {} {}", w.x, w.y)
}
#[test]
fn salvage_changes_the_flight() {
    let mut w = world(8);
    walk(&mut w, 22);
    let mut quiet = w.clone();
    let f = w.field_frame();
    assert_eq!(f[0], 61);
    assert!(w.trail_use(91, f[1] as u32, 61));
    for _ in 0..27 {
        for _ in 0..4 {
            let _ = quiet.wild_frame();
        }
        quiet.step_tick(0., false);
        w.step_tick(0., false);
    }
    println!(
        "control {:?} disturbed {:?}",
        quiet.wild.animals[0], w.wild.animals[0]
    );
    assert_eq!(w.wild.animals[0].intent, 3);
    assert_ne!(w.wild.animals[0].goal, quiet.wild.animals[0].goal);
    for _ in 0..150 {
        w.step_tick(0., false);
    }
    assert_ne!(w.wild.animals[0].intent, 3);
    walk(&mut w, 90);
    assert!(!w.wild.animals[0].awake);
    walk(&mut w, 22);
    assert!(w.wild.animals[0].awake);
}
#[test]
fn shoal_respects_water() {
    let mut w = world(1);
    walk(&mut w, 369);
    for _ in 0..512 {
        w.step_tick(0., false);
        let a = w.wild.animals[2];
        assert!(a.awake);
        let (x, y) = (a.x.div_euclid(16), a.y.div_euclid(16));
        assert_eq!(w.tile(x, y), 0);
        assert_eq!(
            w.continental_cell(x, y).unwrap().matter,
            eidolith::genesis::Matter::Water
        );
    }
}
fn play(w: &mut VesperWorld, v: i32) {
    let p = w.wild_frame();
    assert!(!w.wild_use(999, p[10] as u32, v));
    assert!(
        w.wild_use(91, p[10] as u32, v),
        "{v} {p:?} at {} {}",
        w.x,
        w.y
    );
    assert!(!w.wild_use(91, p[10] as u32, v));
}
fn wait_land(w: &mut VesperWorld) {
    for _ in 0..500 {
        w.step_tick(0., false);
        if w.is_grounded() {
            return;
        }
    }
    panic!("land");
}
fn defeat(w: &mut VesperWorld, lose: bool) {
    play(w, 85);
    for _ in 0..5000 {
        w.step_tick(0., false);
        let p = w.wild_frame();
        match p[14] {
            1 if !lose => play(w, if p[19] % 2 == 1 { 86 } else { 87 }),
            3 if p[8] == 88 => play(w, 88),
            4 => {
                assert!(!lose);
                play(w, 89);
                return;
            }
            5 => {
                assert!(lose);
                play(w, 91);
                return;
            }
            _ => (),
        }
    }
    panic!("no end");
}
#[test]
fn bell_from_empty_pack() {
    for seed in [0, 5951179, 8, -197, 33807] {
        let mut w = world(seed);
        let col = w.ruins().unwrap().0[1].map_or(1, |s| s.x);
        walk(&mut w, col);
        for i in 0..100 {
            let p = w.wild_frame();
            if p[11] == 2 {
                break;
            }
            let v = if p[9] == 81 {
                81
            } else if p[26] == 84 {
                84
            } else {
                80
            };
            println!(
                "seed {seed} {i} {v} {} depth {} stock {:?}",
                w.y, p[21], w.inventory
            );
            play(&mut w, v);
            wait_land(&mut w);
        }
        assert_eq!(w.wild_frame()[11], 2);
        defeat(&mut w, true);
        defeat(&mut w, false);
        let bytes = w.encode_save();
        let mut w = VesperWorld::decode_save(&bytes, 91).unwrap();
        assert_eq!(bytes, w.encode_save());
        let old = w.y;
        play(&mut w, 92);
        for _ in 0..100 {
            w.step_tick(0., false)
        }
        assert!(old - w.y > 25.);
        println!(
            "BELL {seed} column {col} old {old} after {} stock {:?}",
            w.y, w.inventory
        );
    }
}
fn commit_victory(w: &mut VesperWorld, id: i32) {
    let p = w.wild_frame();
    println!("ARRIVAL {} {} {} {:?}", id, w.x, w.y, p);
    assert_eq!(p[11], id);
    let n = p[23];
    defeat(w, false);
    println!(
        "VICTORY {id} seals {} pack {:?}",
        w.wild_frame()[23],
        w.inventory
    );
    assert!(w.wild_frame()[23] >= n);
    assert_ne!(w.wild_frame()[12] & (1 << (id - 1)), 0, "relic missing");
    *w = VesperWorld::decode_save(&w.encode_save(), 91).unwrap();
    assert_ne!(
        w.wild_frame()[12] & (1 << (id - 1)),
        0,
        "relic lost on reload"
    );
}
fn ascent(w: &mut VesperWorld, stop: i32) {
    for _ in 0..2500 {
        let p = w.wild_frame();
        if p[11] == stop {
            return;
        }
        if p[9] == 92 {
            play(w, 92);
        }
        w.step_tick(0., false);
    }
    panic!("miss {stop} {}", w.y)
}
fn crossing(w: &mut VesperWorld, to: i32) {
    for _ in 0..22000 {
        let d = to as f64 + 0.5 - w.x;
        if d.abs() < 0.09 && w.is_grounded() {
            return;
        }
        let jump = w.is_grounded()
            && (w.surface((w.x + d.signum() * 0.44).floor() as i32) < (w.y + 0.72).round() as i32
                || (w.x - 1.5).abs() < 2.);
        w.step_tick((d / 0.11).clamp(-1., 1.), jump)
    }
    panic!("stuck crossing {to} {} {}", w.x, w.y)
}
#[test]
fn sundering_from_empty() {
    for rot in [false, true] {
        let mut w = world(8);
        walk(&mut w, 1);
        for _ in 0..100 {
            let p = w.wild_frame();
            if p[11] == 2 {
                break;
            }
            let v = if p[9] == 81 {
                if rot {
                    82
                } else {
                    81
                }
            } else if p[26] == 84 {
                84
            } else {
                80
            };
            play(&mut w, v);
            wait_land(&mut w);
        }
        commit_victory(&mut w, 2);
        if rot {
            ascent(&mut w, 4);
            crossing(&mut w, -380);
            commit_victory(&mut w, 3);
            crossing(&mut w, 4);
            ascent(&mut w, 4);
            commit_victory(&mut w, 4);
        } else {
            ascent(&mut w, 4);
            commit_victory(&mut w, 4);
            crossing(&mut w, -380);
            commit_victory(&mut w, 3);
        }
        crossing(&mut w, -380);
        commit_victory(&mut w, 3);
        assert_eq!(w.wild_frame()[23], 3);
        crossing(&mut w, -374);
        commit_victory(&mut w, 1);
        crossing(&mut w, -350);
        while w.wild_frame()[11] == 0 && w.x < -330. {
            let next = w.x.floor() as i32 + 1;
            crossing(&mut w, next);
        }
        commit_victory(&mut w, if rot { 8 } else { 7 });
        crossing(&mut w, 379);
        commit_victory(&mut w, 6);
        assert_eq!(w.wild_frame()[23], 6);
        crossing(&mut w, 332);
        play(&mut w, 93);
        let mut upgraded = VesperWorld::decode_save(&w.encode_save(), 91).unwrap();
        assert_eq!(upgraded.wild.tools & 2, 2);
        play(&mut upgraded, 80);
        wait_land(&mut upgraded);
        println!("ASCENSION drill complete {} {}", upgraded.x, upgraded.y);
        ascent(&mut upgraded, 9);
        commit_victory(&mut upgraded, 9);
        // Stay over a known even column for the Oracle after the Furnace.
        crossing(&mut upgraded, 330);
        for _ in 0..155 {
            if upgraded.wild_frame()[11] == 5 {
                break;
            }
            play(&mut upgraded, 80);
            wait_land(&mut upgraded);
        }
        commit_victory(&mut upgraded, 5);
        commit_victory(&mut upgraded, 10);
        assert_eq!(upgraded.wild_frame()[23], 7);
    }
}
#[test]
fn walking_for_a_treatment_is_a_finite_choice() {
    let mut w = world(8);
    let mut found = 0;
    let mut sides = [false; 2];
    for x in -40..=88 {
        crossing(&mut w, x);
        let p = w.wild_frame();
        if (100..120).contains(&p[26]) {
            let n = w.edit_count();
            let dx = p[17] - x;
            assert_eq!(dx.abs(), 2);
            sides[usize::from(dx > 0)] = true;
            assert_ne!(w.tile(p[17], p[18]), 0);
            play(&mut w, p[26]);
            assert_eq!(w.tile(p[17], p[18]), 0);
            assert_eq!(w.edit_count(), n + 1);
            assert_eq!(w.wild_frame()[16], p[26]);
            let b = w.encode_save();
            w = VesperWorld::decode_save(&b, 91).unwrap();
            assert_eq!(w.tile(p[17], p[18]), 0);
            let next = w.wild_frame();
            assert!(next[26] != p[26] || next[17] != p[17] || next[18] != p[18]);
            found += 1;
        }
    }
    assert!(found > 1);
    assert_eq!(sides, [true, true]);
}
#[test]
fn blocked_light_and_equal_rates() {
    let mut w = world(0);
    walk(&mut w, -82);
    for _ in 0..9 {
        let a = w.field_frame();
        assert!(w.trail_use(91, a[1] as u32, 65));
        wait_land(&mut w);
    }
    let s = w.ruins().unwrap().0[1].unwrap();
    // Observational fixture. Same actor at an equal tick with four publication rates.
    let mut fork = [w.clone(), w.clone(), w.clone(), w.clone()];
    for i in 0..480 {
        for (n, f) in fork.iter_mut().enumerate() {
            f.step_tick(0., false);
            if n != 0 || i % 2 == 0 {
                let _ = f.wild_frame();
            }
            if n == 3 || n == 2 && i % 2 == 0 {
                let _ = f.wild_frame();
            }
        }
    }
    for f in &fork {
        assert_eq!(f.wild.animals, fork[0].wild.animals)
    }
    w.inventory[4] = 1;
    let (x, y) = (s.x - 1, s.seat - 1);
    assert_eq!(w.place(91, 1, x, y, 4), PLACE_READY);
    let mut dark = w.clone();
    assert!(dark.mine(91, 2, x, y));
    let mut saw = false;
    for _ in 0..300 {
        w.step_tick(0., false);
        dark.step_tick(0., false);
        saw |= w.wild.animals[1].intent == 4;
        assert_ne!(dark.wild.animals[1].intent, 4);
    }
    assert!(saw, "{:?} {:?}", w.wild.animals[1], dark.wild.animals[1]);
}
