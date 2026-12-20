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
