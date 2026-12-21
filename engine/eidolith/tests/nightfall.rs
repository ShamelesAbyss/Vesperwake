// SPDX-License-Identifier: Apache-2.0
// Public API C4 walker. No map, direct state writes, grants or position hooks.
use eidolith::{genesis::Size, vesper_world::VesperWorld, worldforge::WorldKey};

fn act(w: &mut VesperWorld, page: i32, v: i32) -> bool {
    let p = w.roots_frame(page);
    if !p[3..7].contains(&v) {
        return false;
    }
    assert!(w.roots_use(w.world_session_id, p[1] as u32, v));
    true
}

fn wait(w: &mut VesperWorld, t: i32) {
    for _ in 0..t {
        w.step_tick(0., false)
    }
}

fn reopen(w: &mut VesperWorld) {
    let bytes = w.encode_save();
    let r = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(r.encode_save(), bytes);
    *w = r;
}

// The host and Android test read one shared itinerary. Check the same live
// inventory, shelter and ending receipts at the Android capture points.
fn checkpoint(w: &VesperWorld, name: &str) {
    let c = w.roots_frame(6);
    let k = w.roots_frame(5);
    let p = w.wild_frame();
    assert!(k[7] > 0);
    assert_eq!(k[11], 80);
    if matches!(name, "home" | "homecoming" | "reopened") {
        assert_eq!(w.x.floor() as i32, 238);
        assert_eq!((c[17], c[18], c[19], c[27]), (1, 238, -20, 1));
    }
    match name {
        "home" => assert_eq!((k[8], k[17], w.tool_tier), (14, 0, 0)),
        "copper" => assert_eq!((k[21], w.tool_tier), (13, 2)),
        "iron" | "homecoming" | "reopened" => assert_eq!((k[21], k[23], w.tool_tier), (15, 4, 2)),
        _ => panic!("unknown checkpoint"),
    }
    assert_eq!(p[22] & 16 != 0, matches!(name, "homecoming" | "reopened"));
    println!(
        "#{0} {name} at {1:.2},{2:.2} weapon={3} armor={4} coins={5} mask={6} blight={7}",
        w.clock_ticks, w.x, w.y, k[21], k[23], k[11], p[12], p[24]
    );
}

fn wild(w: &mut VesperWorld, verb: i32) -> bool {
    let p = w.wild_frame();
    if ![p[8], p[9], p[26]].contains(&verb) {
        return false;
    }
    w.wild_use(w.world_session_id, p[10] as u32, verb)
}

fn dig(w: &mut VesperWorld, x: i32, y: i32) -> bool {
    if !(1..=4).contains(&w.tile(x, y)) {
        return false;
    }
    for _ in 0..32 {
        let r = w.work_mine(w.world_session_id, w.clock_ticks as u64 + 10000, x, y);
        wait(w, 1);
        if w.tile(x, y) == 0 {
            return true;
        }
        if r < 0 {
            return false;
        }
    }
    false
}

fn make(w: &mut VesperWorld, n: i32) -> bool {
    for _ in 0..25 {
        if w.roots_frame(5)[15] == n {
            break;
        }
        if !act(w, 5, 211) {
            return false;
        }
        wait(w, 3)
    }
    if w.roots_frame(5)[15] != n || !act(w, 5, 212) {
        return false;
    }
    wait(w, 6);
    if n != 12 && !act(w, 5, 213) {
        return false;
    }
    wait(w, 6);

    true
}

fn stride(w: &mut VesperWorld, col: i32) {
    let mut stuck = 0;
    for _ in 0..13000 {
        let dx = col as f64 + 0.5 - w.x;
        if dx.abs() < 0.03 && w.is_grounded() {
            return;
        }
        let old = w.x;
        if stuck > 12 && dx.abs() > 0.03 && w.is_grounded() {
            let v = w.wild_frame()[9];
            if v == 92 || v == 83 {
                assert!(wild(w, v));
            }
            stuck = 0;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), stuck > 2 && w.is_grounded());
        if old == w.x {
            stuck += 1;
        } else {
            stuck = 0;
        }
        if w.roots_frame(1)[7] <= 0 {
            break;
        }
    }
    panic!("failed to walk to {col}");
}

fn claim(w: &mut VesperWorld, id: i32) {
    let p = w.wild_frame();

    assert_eq!(p[11], id);
    let prior = p[12];
    assert_eq!(prior & (1 << (id - 1)), 0);
    assert_eq!(p[22] & 16, 0);
    assert!(wild(w, 85));
    let (mut guards, mut strikes) = (0, 0);
    for _ in 0..2300 {
        w.step_tick(0., false);
        let p = w.wild_frame();
        match p[14] {
            1 => {
                guards += 1;
                wait(w, 16);
                assert!(wild(w, if p[19] % 2 == 1 { 86 } else { 87 }));
            }
            3 if p[8] == 88 => {
                strikes += 1;
                wait(w, 12);
                assert!(wild(w, 88));
            }
            4 => {
                assert!(wild(w, 89));
                assert!(guards > 0 && strikes > 0);
                let updated = w.wild_frame();
                assert_eq!(updated[12], prior | (1 << (id - 1)));
                assert_eq!(updated[22] & 16 != 0, id == 10);
                assert_eq!(updated[14], 0);
                assert_ne!(updated[26], 90);
                println!(
                    "#{} boss={id} guards={guards} strikes={strikes} mask={}",
                    w.clock_ticks, updated[12]
                );
                return;
            }
            5 => panic!("lost"),
            _ => (),
        }
    }
    panic!("fight timeout");
}

fn climb(w: &mut VesperWorld, id: i32) {
    for _ in 0..1800 {
        let p = w.wild_frame();
        if p[11] == id {
            wait(w, 4);
            return;
        }
        if matches!(p[9], 83 | 92) {
            assert!(wild(w, p[9]));
        }
        w.step_tick(0., false);
    }
    panic!("sky {id} missed");
}

fn tunnel(w: &mut VesperWorld, id: i32) {
    for _ in 0..350 {
        for _ in 0..150 {
            if w.is_grounded() {
                break;
            }
            w.step_tick(0., false);
        }
        assert!(w.is_grounded());
        let p = w.wild_frame();
        if p[11] == id {
            wait(w, 45);
            if w.wild_frame()[11] == id {
                return;
            }
            continue;
        }
        if p[26] == 93 {
            assert!(wild(w, 93));
            continue;
        }
        if p[26] == 84 && id == 2 {
            assert!(wild(w, 84));
            w.step_tick(0., false);
            continue;
        }
        if p[8] == 80 {
            assert!(wild(w, 80));
            w.step_tick(0., false);
            continue;
        }
        let x = w.x.floor() as i32;
        let y = (w.y + 0.72).round() as i32;
        if !dig(w, x, y) {
            panic!("blocked at {x} {y} {:?}", w.mineral_at(x, y))
        }
    }
    panic!("tunnel missed");
}

fn rise(w: &mut VesperWorld) {
    for _ in 0..2000 {
        if w.y < (w.surface(w.x.floor() as i32) - 2) as f64 {
            return;
        }
        let p = w.wild_frame();
        if matches!(p[9], 83 | 92) {
            assert!(wild(w, p[9]));
        }
        w.step_tick(0., false);
    }
    panic!("rise failed");
}

fn sink(w: &mut VesperWorld, to: i32) {
    for _ in 0..200 {
        wait(w, 14);
        if !w.is_grounded() {
            continue;
        }
        let x = w.x.floor() as i32;
        let y = (w.y + 0.72).round() as i32;
        if y == to {
            return;
        }
        assert!(y < to && dig(w, x, y), "vein {x} {y}");
    }
    panic!("missed {to}");
}

fn route(w: &mut VesperWorld, v: i32) {
    for line in include_str!("../../../app/src/androidTest/assets/nightfall-route.txt").lines() {
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let cols = line.split_whitespace().collect::<Vec<_>>();
        let num = |i: usize| cols[i].parse::<i32>().unwrap();

        match cols[0] {
            "wait" => wait(w, num(1)),
            "move" => {
                for _ in 0..num(2) {
                    w.step_tick(num(1) as f64, false)
                }
            }
            "root" => assert!(act(w, num(1), num(2))),
            "photo" => checkpoint(w, cols[1]),
            "tree" => {
                for _ in 0..w.roots_frame(1)[19] {
                    assert!(act(w, 1, 124));
                    wait(w, 15)
                }
                wait(w, num(1));
                assert!(act(w, 1, 125));
            }
            "walk" => stride(w, num(1)),
            "cut" => {
                assert!(dig(w, num(1), num(2)));
                wait(w, 14)
            }
            "sink" => sink(w, num(1)),
            "make" => assert!(make(w, num(1))),
            "oath" => assert!(wild(w, v)),
            "rise" => rise(w),
            "duel" => claim(
                w,
                if cols[1] == "oath" {
                    if v == 82 {
                        8
                    } else {
                        7
                    }
                } else {
                    num(1)
                },
            ),
            "lift" => {
                let a = w.wild_frame()[9];
                assert!(matches!(a, 83 | 92) && wild(w, a));
            }
            "tunnel" => tunnel(w, num(1)),
            "sky" => climb(w, num(1)),
            _ => panic!("bad command {line}"),
        }
    }
}

#[test]

fn both_blights_earn_nine_claims_and_reopen_at_the_repaired_home() {
    for (v, idle) in [(82, 20), (81, 231), (82, 56), (81, 56)] {
        let key = WorldKey {
            seed: 1963716225,
            size: Size::Tiny,
            id: [v as u8; 16],
        };
        let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
        assert_eq!(w.inventory, [0; 6]);
        assert_eq!(w.wild_frame()[12], 0);
        wait(&mut w, idle);
        route(&mut w, v);
        let inventory = w.inventory;
        reopen(&mut w);
        wait(&mut w, 20);
        assert_eq!(w.inventory, inventory);
        assert_eq!(w.wild_frame()[12], if v == 82 { 0x3bf } else { 0x37f });
        assert_eq!(w.wild_frame()[22] & 16, 16);
        checkpoint(&w, "reopened");
    }
}
