//! V2 Tiny, seed 40101. All forks below start at an ordinary playing state.
//! A branch may spend supplies or skip defense. No setup writes live state.
use eidolith::{
    cataclysm::{Age, Blight, Boss, Difficulty, History},
    genesis::Size,
    vesper_world::*,
    worldforge::WorldKey,
};
const SID: u64 = 19;
fn new_world(seed: i64) -> VesperWorld {
    let mut w = VesperWorld::begin_deep_country(
        WorldKey {
            seed,
            id: [19; 16],
            size: Size::Tiny,
        },
        SID,
    )
    .unwrap();
    assert_eq!(w.terrain_version(), 2);
    wait(&mut w, 30);
    w
}
fn wait(w: &mut VesperWorld, n: i32) {
    for _ in 0..n {
        w.step_tick(0., false)
    }
}
fn land(w: &mut VesperWorld) {
    for _ in 0..900 {
        w.step_tick(0., false);
        if w.is_grounded() {
            return;
        }
    }
    panic!("land {}", w.y)
}
fn wild(w: &mut VesperWorld, v: i32) {
    let p = w.wild_frame();
    assert!(
        w.wild_use(SID, p[10] as u32, v),
        "{v} denied at {},{}: {p:?}",
        w.x,
        w.y
    );
    assert!(!w.wild_use(SID, p[10] as u32, v));
}
fn walk(w: &mut VesperWorld, col: i32) {
    let mut stuck = 0;
    for _ in 0..12000 {
        let dx = col as f64 + 0.5 - w.x;
        if dx.abs() < 0.04 && w.is_grounded() {
            return;
        }
        let old = w.x;
        let jump = stuck > 2 && w.is_grounded();
        if stuck > 30 && w.wild_frame()[9] == 92 {
            wild(w, 92);
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), jump);
        stuck = if old == w.x { stuck + 1 } else { 0 };
    }
    panic!("stuck {} {} to {col}", w.x, w.y)
}
fn mine(w: &mut VesperWorld, x: i32, y: i32) {
    for _ in 0..100 {
        w.step_tick(0., false);
        let code = w.work_mine(SID, w.clock_ticks as u64, x, y);
        if code == MINE_MINED {
            return;
        }
        assert_eq!(
            code,
            MINE_WORKING,
            "{} {} mine {x} {y} {:?}",
            w.x,
            w.y,
            w.mineral_at(x, y)
        );
    }
    panic!("mine timeout");
}
fn gear(w: &mut VesperWorld, v: i32) {
    let p = w.roots_frame(4);
    let (x, y) = (p[21], p[16]);
    walk(w, x);
    mine(w, x + 1, y);
    mine(w, x + 2, y);
    for r in y..=y + 7 {
        mine(w, x, r);
        land(w);
    }
    for xx in [x - 1, x + 1] {
        mine(w, xx, y + 5);
    }
    mine(w, x + 1, y + 6);
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    wild(w, v);
    wild(w, 83);
    walk(w, p[15]);
}
fn claim(w: &mut VesperWorld, id: i32) {
    println!(
        "arrival {id} {},{} actual id={} stock={:?}",
        w.x,
        w.y,
        w.wild_frame()[11],
        w.inventory
    );
    assert_eq!(w.wild_frame()[11], id);
    let before = w.inventory;
    let n = w.wild_frame()[23];
    let bits = w.wild_frame()[12];
    let unique = bits & (1 << (id - 1)) == 0;
    let qualifying = unique && id <= 8;
    let due = match id {
        1 | 2 => [0, 0, 1, 0],
        3 => [1, 0, 1, 0],
        4 => [0, 0, 1, 1],
        5 => [0, 2, 1, 0],
        6 => [0, 1, 1, 1],
        7 => [0, 0, 2, 0],
        8 => [1, 1, 1, 0],
        9 => [0, 0, 2, 1],
        10 => [0, 0, 1, 2],
        _ => unreachable!(),
    };
    if id == 9 {
        let mut without_light = w.clone();
        let call = without_light.wild_frame();
        assert!(without_light.spend_lumen_charge());
        assert_ne!(without_light.wild_frame()[26], 85);
        assert!(!without_light.wild_use(SID, call[10] as u32, 85));
    }
    wild(w, 85);
    if matches!(id, 3 | 6 | 8) {
        // Let one full windup elapse without guarding. Silk earned in the
        // west stops the eastern undertow. Moss traps the Saint's spores.
        let mut still = w.clone();
        for _ in 0..12 {
            if still.wild_frame()[14] == 1 {
                break;
            }
            still.step_tick(0., false);
        }
        let warn = still.wild_frame();
        assert_eq!(warn[14], 1);
        assert_eq!(warn[19], if id == 8 { 10 } else { 5 });
        wait(&mut still, warn[15]);
        let after = still.wild_frame();
        assert_eq!(after[14], 3);
        if id == 3 {
            assert_eq!(after[16], warn[16] - 1);
            assert!(still.x < w.x);
        } else {
            assert_eq!(after[16], warn[16]);
            assert_eq!(still.x, w.x);
        }
    }
    for _ in 0..4000 {
        w.step_tick(0., false);
        let p = w.wild_frame();
        match p[14] {
            1 => {
                assert!(p[15] >= 80);
                wait(w, 30);
                assert_eq!(&p[17..21], &w.wild_frame()[17..21]);
                wild(w, if p[19] % 2 == 1 { 86 } else { 87 })
            }
            3 if p[8] == 88 => {
                wait(w, 24);
                wild(w, 88)
            }
            4 => {
                let unclaimed = VesperWorld::decode_save(&w.encode_save(), SID).unwrap();
                assert_eq!(unclaimed.wild_frame()[12], bits);
                assert_eq!(unclaimed.inventory, before);
                if id == 9 {
                    let mut spent = w.clone();
                    let rev = spent.wild_frame()[10] as u32;
                    assert!(spent.spend_lumen_charge());
                    let inv = spent.inventory;
                    assert!(!spent.wild_use(SID, rev, 89));
                    assert_eq!(spent.inventory, inv);
                    wild(&mut spent, 90);
                    assert_eq!(spent.wild_frame()[12], bits);
                }
                wild(w, 89);
                let expected = n + i32::from(qualifying);
                let p = w.wild_frame();
                assert_eq!(p[23], expected);
                assert_eq!(p[12], bits | (1 << (id - 1)));
                assert_eq!(p[25] > 60, n == 5 && qualifying);
                for i in 1..=4 {
                    assert_eq!(before[i] - w.inventory[i], due[i - 1]);
                }
                let b = w.encode_save();
                *w = VesperWorld::decode_save(&b, SID).unwrap();
                assert_eq!(w.encode_save(), b);
                let h = w.wild.history.as_ref().unwrap();
                assert_eq!(h.count(), expected as usize);
                assert_eq!(h.admits(Boss::StarWarden), expected >= 6);
                assert_eq!(
                    h.admits(Boss::CinderOracle),
                    expected >= 6 && h.has(Boss::KilnHeart)
                );
                if n == 5 && qualifying {
                    let mut malformed = h.encode();
                    malformed[35] |= 2; // Oracle without a defeated Furnace.
                    assert!(History::decode(h.identity(), &malformed).is_none());
                }
                assert_eq!(
                    h.difficulty(),
                    if expected >= 6 {
                        Difficulty::Hard
                    } else {
                        Difficulty::Medium
                    }
                );
                assert_eq!(
                    h.age(),
                    if expected >= 6 {
                        Age::Ascension
                    } else {
                        Age::Awakening
                    }
                );
                assert_eq!(w.wild_frame()[25], 0);
                return;
            }
            5 => panic!("lost"),
            _ => (),
        }
    }
    panic!("fight timeout {:?}", w.wild_frame());
}
fn dig(w: &mut VesperWorld, id: i32) {
    for _ in 0..240 {
        let p = w.wild_frame();
        if p[11] == id {
            wait(w, 510);
            if w.wild_frame()[11] == id {
                return;
            }
            continue;
        }
        if p[26] == 93 {
            assert_eq!(id, 5, "drill offered before Ascension");
            let stock = w.inventory;
            wild(w, 93);
            assert_eq!(w.inventory[3], stock[3] - 12);
            assert_eq!(w.inventory[4], stock[4] - 1);
            *w = VesperWorld::decode_save(&w.encode_save(), SID).unwrap();
            assert_eq!(w.wild_frame()[22] & 2, 2);
            continue;
        }
        match (p[8], p[26]) {
            (_, 84) if id == 2 => wild(w, 84),
            (80, _) => wild(w, 80),
            _ => {
                let x = w.x.floor() as i32;
                let y = (w.y + 0.72).round() as i32;
                mine(w, x, y);
            }
        }
        land(w);
    }
    panic!("dig timeout")
}
fn fly(w: &mut VesperWorld, id: i32) {
    for _ in 0..1400 {
        let p = w.wild_frame();
        if p[11] == id {
            // A touch goes down on the published button and is released
            // later in the same climate during an actual ascent.
            wait(w, 15);
            assert_eq!(w.wild_frame()[11], id);
            assert_eq!(w.wild_frame()[10], p[10]);
            return;
        }
        if p[9] == 92 {
            wild(w, 92)
        }
        w.step_tick(0., false);
    }
    panic!("sky miss {},{} {:?}", w.x, w.y, w.wild_frame());
}
#[test]
fn both_blights_reach_the_sundering() {
    for (v, blight) in [(81, Blight::Nullbloom), (82, Blight::GildedRot)] {
        let mut w = new_world(40101);
        gear(&mut w, v);
        assert_eq!(w.wild.history.as_ref().unwrap().blight(), blight);
        claim(&mut w, 1);
        dig(&mut w, 2);
        claim(&mut w, 2);
        assert!(w.craft(RECIPE_PRESS_STONE, 2));
        assert!(w.craft(RECIPE_KINDLE_LUMEN, 1));
        claim(&mut w, 2); // Rematch pays its cost without adding a victory.
        for _ in 0..2 {
            wild(&mut w, 92);
            wait(&mut w, 140);
        }
        wild(&mut w, 92);
        wait(&mut w, 42);
        if v == 82 {
            walk(&mut w, -32);
            claim(&mut w, 8);
        }
        walk(&mut w, -382);
        claim(&mut w, 3);
        walk(&mut w, -32);
        if v == 81 {
            claim(&mut w, 7);
        }
        wild(&mut w, 92);
        walk(&mut w, 235);
        fly(&mut w, 4);
        claim(&mut w, 4);
        walk(&mut w, 376);
        claim(&mut w, 6);
        fly(&mut w, 9);
        claim(&mut w, 9);
        walk(&mut w, 330);
        dig(&mut w, 5);
        assert_eq!(w.wild_frame()[22] & 2, 2);
        claim(&mut w, 5);
        claim(&mut w, 10);
        assert_eq!(w.wild_frame()[23], 7);
    }
}
