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
        if stuck > 30 && dx.abs() >= 0.04 && w.wild_frame()[9] == 92 {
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
// Branch at the actual altar reached on foot. This uses only the commands
// exposed to the signed game and leaves the existing alternate route intact.
fn turn_back_the_first_attack(w: &VesperWorld, id: i32) {
    use eidolith::runtime::EidolithRuntime;
    let mut rt = EidolithRuntime::new(Default::default()).unwrap();
    let sid = rt.vesper_decode(&w.encode_save()).unwrap();
    let before = rt.vesper().wild_frame();
    assert_eq!(before[11], id);
    assert!(rt.road_use(sid, before[10] as u32, 85, 0));
    let mut launch = None;
    for _ in 0..700 {
        rt.vesper_step_tick(0., false);
        let p = rt.vesper().wild_frame();
        let s = rt.presentation_page(96);
        if let Some((hp, kind)) = launch {
            if p[12] < hp {
                assert!(p[5] & (1 << 23) != 0 && p[16] > 0);
                assert_ne!(p[8], 88);
                println!("returned {id} kind {kind} hit {}", hp - p[12]);
                return;
            }
        } else if p[14] == 1 && p[15] == 6 {
            assert!(rt.road_use(sid, p[10] as u32, 262, 0));
        } else if p[14] == 3 && s[24] & 4096 != 0 {
            let kind = (s[24] >> 8) & 15;
            assert!((7..=11).contains(&kind));
            let dx = f64::from(p[2]) / 16. - rt.vesper().x;
            let dy = f64::from(p[3]) / 16. - rt.vesper().y;
            let norm = dx.hypot(dy).max(0.001);
            let aim = (((dx * 100. / norm).round() as i32) << 16)
                | ((dy * 100. / norm).round() as i32 & 65535);
            assert!(rt.road_use(sid, p[10] as u32, 263, aim));
            assert_eq!(rt.presentation_page(96)[27] & 15, kind);
            assert_eq!(rt.vesper().wild_frame()[12], p[12]);
            launch = Some((p[12], kind));
        }
    }
    panic!(
        "could not reflect at {id} with {launch:?} frame {:?}",
        rt.vesper().wild_frame()
    );
}

fn claim(w: &mut VesperWorld, id: i32) {
    let entering = w.wild.history.as_ref().unwrap().difficulty();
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
    if unique {
        turn_back_the_first_attack(w, id);
    }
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
    let life = w.wild_frame()[16];
    let mut witnessed = 0;
    let mut final_warnings = 0;
    let mut openings = 0;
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
                if p[13] == 3 {
                    if final_warnings % 3 == 0 {
                        assert_eq!(p[19], Boss::ALL[id as usize - 1].crescendo().0 as i32 + 1);
                    }
                    final_warnings += 1;
                }
                witnessed |= 1 << p[19];
                wait(w, 30);
                assert_eq!(&p[17..21], &w.wild_frame()[17..21]);
                wild(w, if p[19] % 2 == 1 { 86 } else { 87 })
            }
            3 if p[15] < 0 => {
                assert_ne!(p[8], 88);
                assert!(!w.wild_use(SID, p[10] as u32, 88));
            }
            3 if p[8] == 88 => {
                openings += 1;
                assert!(p[15] > 36);
                if openings == 1 && id == 4 && !unique {
                    // The Quill earned on the first victory now pins a
                    // guarded lightning core for every recovery beat.
                    assert!(p[15] >= 160);
                }
                if openings == 1 {
                    let mut late = w.clone();
                    wait(&mut late, p[15]);
                    assert_ne!(late.wild_frame()[8], 88);
                    assert!(!late.wild_use(SID, p[10] as u32, 88));
                }
                wait(w, 24);
                wild(w, 88)
            }
            4 => {
                assert_eq!(p[16], life);
                let effects = Boss::ALL[id as usize - 1].profile().effects;
                assert_eq!(
                    witnessed,
                    (1 << (effects[0] as i32 + 1))
                        | (1 << (effects[1] as i32 + 1))
                        // Easy can finish the fight during the second band.
                        | (i32::from(final_warnings > 0)
                            << (Boss::ALL[id as usize - 1].crescendo().0 as i32 + 1))
                );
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
                let site = (p[21], p[22]);
                assert!(!w.wild_use(SID + 1, p[10] as u32, 89));
                wild(w, 89);
                let expected = n + i32::from(qualifying);
                let p = w.wild_frame();
                assert_eq!(p[23], expected);
                assert_eq!(p[12], bits | (1 << (id - 1)));
                assert_eq!(p[25] > 60, n == 5 && qualifying);
                if n == 5 && qualifying {
                    assert_eq!((p[13], p[15]), site);
                    let mut after = w.clone();
                    wait(&mut after, 149);
                    let f = after.wild_frame();
                    assert_eq!(f[25], 61);
                    assert_eq!((f[13], f[15]), site);
                    wait(&mut after, 1);
                    assert_eq!(after.wild_frame()[25], 60);
                }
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
                        entering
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
        // Ascension itself is not the ending. Nor are seven qualifying wins
        // and only one of the two late relics. The Oracle gives the last one.
        assert_eq!(w.wild.history.as_ref().unwrap().ending(), None);
        assert_eq!(w.wild_frame()[22] & 16, 0);
        claim(&mut w, 10);
        // claim() already decoded and re-encoded the exact player snapshot.
        let done = w.wild_frame();
        assert_eq!(done[23], 7);
        assert_eq!(done[12], if v == 81 { 0x37f } else { 0x3bf });
        assert_eq!(done[22] & 16, 16);
        assert_eq!(w.wild.tools & 16, 0);
        assert_eq!(w.wild.history.as_ref().unwrap().ending(), Some(blight));
        // A rematch applies the gift without a new claim.
        assert!(w.inventory[4] >= 2);
        let before = w.inventory;
        wild(&mut w, 85);
        wait(&mut w, 8);
        let warn = w.wild_frame();
        assert_eq!(warn[14], 1);
        assert_eq!(warn[16], if v == 81 { 3 } else { 4 });
        assert!(if v == 81 {
            warn[15] > 144
        } else {
            warn[15] <= 120
        });
        wild(&mut w, 90);
        assert_eq!(w.inventory, before);
        let continued = VesperWorld::decode_save(&w.encode_save(), SID).unwrap();
        assert_eq!(continued.wild_frame()[12], done[12]);
        assert_eq!(continued.wild_frame()[22], done[22]);
    }
}

#[test]
fn easy_and_hard_repeat_at_five_then_enter_the_astral_frontier() {
    for (level, blight, call) in [
        (Difficulty::Easy, Blight::Nullbloom, 81),
        (Difficulty::Hard, Blight::GildedRot, 82),
    ] {
        let mut w = new_world(40101);
        // Match the detached native creation policy, including empty tools.
        // No history flags, pose, terrain or items are seeded.
        w.wild.history = Some(History::new(
            eidolith::wild::identity(w.continental_key().unwrap()),
            level,
            Blight::Nullbloom,
        ));
        w = VesperWorld::decode_save(&w.encode_save(), SID).unwrap();
        walk(&mut w, -4);
        mine(&mut w, -3, 8);
        gear(&mut w, call);
        assert_eq!(w.wild.history.as_ref().unwrap().blight(), blight);
        claim(&mut w, 1);
        dig(&mut w, 2);
        claim(&mut w, 2);
        assert!(w.craft(RECIPE_PRESS_STONE, 3));
        assert!(w.craft(RECIPE_KINDLE_LUMEN, 2));
        for _ in 0..2 {
            wild(&mut w, 92);
            wait(&mut w, 140);
        }
        wild(&mut w, 92);
        wait(&mut w, 42);
        walk(&mut w, -32);
        claim(&mut w, if call == 81 { 7 } else { 8 });
        walk(&mut w, -382);
        claim(&mut w, 3);
        walk(&mut w, -32);
        wild(&mut w, 92);
        walk(&mut w, 235);
        fly(&mut w, 4);
        claim(&mut w, 4);
        let bits = w.wild_frame()[12];
        assert_eq!(w.wild_frame()[23], 5);
        claim(&mut w, 4);
        assert_eq!(w.wild_frame()[12], bits);
        assert_eq!(w.wild.history.as_ref().unwrap().difficulty(), level);
        walk(&mut w, 376);
        claim(&mut w, 6);
        fly(&mut w, 9);
        claim(&mut w, 9);
        walk(&mut w, 330);
        dig(&mut w, 5);
        claim(&mut w, 5);
        claim(&mut w, 10);
        assert_eq!(w.wild_frame()[23], 7);
    }
}

// Unlike the long Ascension journey, these routes must leave enough ground
// to climb out on either bank. Never issue a mining command against a void.
fn shallow_quarry(w: &mut VesperWorld) {
    let p = w.roots_frame(4);
    let (x, y) = (p[21], p[16]);
    walk(w, x);
    for r in y..=y + 5 {
        if w.tile(x, r) != 0 {
            mine(w, x, r);
            land(w);
        }
    }
    for xx in [x - 1, x + 1] {
        if w.tile(xx, y + 5) != 0 {
            mine(w, xx, y + 5);
        }
    }
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    if w.inventory[3] < 4 {
        assert!(w.craft(RECIPE_PRESS_STONE, 4 - w.inventory[3]));
    }
    wild(w, 81);
    wild(w, 83);
    walk(w, p[15]);
}
fn bell_route(seed: i64, col: i32) {
    let mut w = new_world(seed);
    let r = w.roots_frame(4);
    println!(
        "start seed={seed} profile={} works={} flint={}",
        w.terrain_version(),
        r[15],
        r[21]
    );
    shallow_quarry(&mut w);
    claim(&mut w, 1);
    let mut q = w;
    walk(&mut q, col);
    dig(&mut q, 2);
    if seed == 5951179 {
        wild(&mut q, 85);
        for _ in 0..5000 {
            q.step_tick(0., false);
            if q.wild_frame()[14] == 5 {
                break;
            }
        }
        assert_eq!(q.wild_frame()[14], 5);
        wild(&mut q, 91);
        wait(&mut q, 90);
        q = VesperWorld::decode_save(&q.encode_save(), SID).unwrap();
        assert_eq!(q.wild_frame()[23], 1);
        println!("LOSS_RECOVER seed={seed} col={col} y={}", q.y);
    }
    claim(&mut q, 2);
    if q.inventory[3] < 2 {
        assert!(q.craft(RECIPE_PRESS_STONE, 2 - q.inventory[3]));
    }
    let prior = q.wild_frame()[23];
    claim(&mut q, 2);
    assert_eq!(prior, q.wild_frame()[23]);
    let old = q.y;
    wild(&mut q, 92);
    wait(&mut q, 100);
    assert!(old - q.y > 25.);
    println!(
        "BELL_OK seed={seed} col={col} from={old} to={} victories={} bytes={}",
        q.y,
        q.wild_frame()[23],
        q.encode_save().len()
    );
    if matches!(seed, 8 | 40202 | 40303) {
        for _ in 0..2 {
            wait(&mut q, 40);
            wild(&mut q, 92);
            wait(&mut q, 100);
        }
        let storm = if seed == 40303 { 410 } else { 48 };
        walk(&mut q, storm);
        // Some shafts have no Lumen flecks. Light the bank using ordinary
        // earth and stone and mine the lamp back for the Storm Glass.
        if q.inventory[4] == 0 {
            for delta in 0..22 {
                walk(&mut q, storm + delta);
                if q.wild_frame()[26] == 94 {
                    let floor = (q.y + 0.72).round() as i32;
                    wild(&mut q, 94);
                    mine(&mut q, storm + 1 + delta, floor - 1);
                    break;
                }
            }
            assert!(q.inventory[4] > 0);
            walk(&mut q, storm);
        }
        fly(&mut q, 4);
        claim(&mut q, 4);
        let saved = q.encode_save();
        let reopened = VesperWorld::decode_save(&saved, SID).unwrap();
        assert_eq!(saved, reopened.encode_save());
        assert!(reopened.wild.history.as_ref().unwrap().has(Boss::StormKite));
        assert_eq!(reopened.wild_frame()[12], 11);
        println!(
            "SCRIBE_OK seed={seed} col={storm} y={} history={} bytes={}",
            reopened.y,
            reopened.wild_frame()[12],
            saved.len()
        );
    }
}
#[test]
fn ten_surveyed_bell_shafts_and_the_storm_quill() {
    for (seed, col) in [
        (40101, -12),
        (40202, 11),
        (40303, 12),
        (8, 21),
        (5951179, -11),
        (-197, 13),
        (-982708021, -9),
        (-4529183, -11),
        (917233648, -18),
        (-120476981, -11),
    ] {
        bell_route(seed, col);
    }
}

#[test]
fn echo_slate_never_offers_an_empty_cut() {
    let mut w = new_world(-120476981);
    gear(&mut w, 81);
    claim(&mut w, 1);
    for _ in 0..80 {
        let p = w.wild_frame();
        if p[11] == 2 || p[21] > 90 {
            break;
        }
        if p[26] == 84 {
            let n = w.edit_count();
            wild(&mut w, 84);
            assert!(w.edit_count() > n);
        } else if p[8] == 80 {
            wild(&mut w, 80);
        } else {
            let x = w.x.floor() as i32;
            let y = (w.y + 0.72).round() as i32;
            mine(&mut w, x, y);
        }
        land(&mut w);
    }
    assert!(w.wild_frame()[21] >= 68);
}
