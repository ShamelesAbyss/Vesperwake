// SPDX-License-Identifier: Apache-2.0
//! One Hard, sworn Unified run. Addresses are waypoints on Tiny Continental
//! 541. Every edit, discovery, fight and craft uses a live player action.
use eidolith::{
    cataclysm::{Blight, Difficulty, History},
    genesis::Size,
    vesper_world::*,
    worldforge::WorldKey,
};

const HERO: [u8; 16] = [61; 16];
const KEY: WorldKey = WorldKey {
    id: [27; 16],
    seed: 541,
    size: Size::Tiny,
};

fn fresh() -> VesperWorld {
    // Same detached creation policy as eidolith-ffi/forge.rs. The first
    // playable state, like each subsequent session, comes from saved bytes.
    let mut w = VesperWorld::begin_forged_oath(KEY, HERO, 1, Default::default()).unwrap();
    w.wild.history = Some(History::native(
        eidolith::wild::identity(KEY),
        Difficulty::Hard,
        Blight::Convergence,
    ));
    reopen(&mut w);
    w
}

fn reopen(w: &mut VesperWorld) {
    let bytes = w.encode_save();
    *w = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(bytes, w.encode_save());
    assert_eq!(w.continental_key(), Some(KEY));
    let oath = w.roots_frame(31);
    assert_eq!(oath[1], 1);
    for (word, chunk) in oath[2..6].iter().zip(HERO.chunks_exact(4)) {
        assert_eq!(word.to_be_bytes(), chunk);
    }
    let h = w.wild.history.as_ref().unwrap();
    assert_eq!(h.difficulty(), Difficulty::Hard);
    assert_eq!(h.blight(), Blight::Convergence);
    assert!(h.is_native());
}

fn wait(w: &mut VesperWorld, ticks: i32) {
    for _ in 0..ticks {
        w.step_tick(0., false);
    }
}

fn act(w: &mut VesperWorld, v: i32) {
    let p = w.wild_frame();
    let sid = w.world_session_id;
    assert!(
        [p[8], p[9], p[26]].contains(&v),
        "verb {v} blocked at {},{} stock {:?} {p:?}",
        w.x,
        w.y,
        w.inventory
    );
    assert!(w.wild_use(sid, p[10] as u32, v));
    assert!(!w.wild_use(sid, p[10] as u32, v));
}

fn mine(w: &mut VesperWorld, x: i32, y: i32) {
    for _ in 0..100 {
        wait(w, 1);
        match w.work_mine(w.world_session_id, w.clock_ticks as u64, x, y) {
            MINE_MINED => return,
            MINE_WORKING => (),
            v => panic!(
                "mine {x},{y} from {},{} {:?} failed {v} hp {}",
                w.x,
                w.y,
                w.mineral_at(x, y),
                w.roots.hearth.hp
            ),
        }
    }
    panic!("mine timeout {x},{y}");
}

fn land(w: &mut VesperWorld) {
    for _ in 0..900 {
        wait(w, 1);
        if w.is_grounded() {
            return;
        }
    }
    panic!("cannot land {},{}", w.x, w.y);
}

// Jump a small step, call the Bell over long stretches of rough ground,
// then cut down if caught on an overhanging island.
fn walk(w: &mut VesperWorld, x: i32) {
    let mut stuck = 0;
    for _ in 0..12500 {
        let dx = x as f64 + 0.5 - w.x;
        if dx.abs() < 0.04 && w.is_grounded() {
            return;
        }
        let old = w.x;
        let col = old.floor() as i32;
        let altitude = f64::from(w.surface(col)) - w.y;
        let rising = dx.abs() > 8. && altitude < 6.;
        if dx.abs() > 0.04 && (stuck > 32 && altitude < 5. || rising) && w.wild_frame()[9] == 92 {
            act(w, 92);
        }
        if stuck > 45
            && dx.abs() > 0.04
            && w.is_grounded()
            && altitude > 5.
            && w.wild_frame()[8] == 80
        {
            act(w, 80);
            stuck = 0;
            continue;
        }
        if stuck > 395 && dx.abs() > 0.04 {
            break;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), stuck == 4 && w.is_grounded());
        stuck = if old == w.x { stuck + 1 } else { 0 };
    }
    panic!(
        "walk {x} stuck {},{} surface {} hp {} {:?}",
        w.x,
        w.y,
        w.surface(w.x.floor() as i32),
        w.roots.hearth.hp,
        w.wild_frame()
    );
}
// Counts include each first-win bundle. The Oracle rematch must take
// another offering without giving any first-win salvage a second time.
fn claim(w: &mut VesperWorld, id: i32) {
    let p = w.wild_frame();
    assert_eq!(p[11], id, "at {},{} {p:?}", w.x, w.y);
    assert_eq!(p[24], 3);
    let mask = p[12] | (1 << (id - 1));
    let repeat = p[12] == mask;
    let before = w.inventory;
    let ore = (w.copper, w.iron);
    act(w, 85);
    wait(w, 7);
    let warning = w.wild_frame();
    assert_eq!(warning[14], 1);
    if id == 10 {
        // Same initial warning, no equipment, no treatment. Both gifts
        // are tangible on the reopened rematch: longer tell and more life.
        assert_eq!(
            (warning[6], warning[16]),
            if repeat { (168, 4) } else { (144, 3) }
        );
    }
    for _ in 0..1200 {
        wait(w, 4);
        let page = w.wild_frame();
        match page[14] {
            1 => act(w, if page[19] % 2 == 1 { 86 } else { 87 }),
            3 if page[8] == 88 => act(w, 88),
            4 => {
                assert_eq!(w.inventory, before);
                act(w, 89);
                let got = w.wild_frame();
                assert_eq!(got[12], mask);
                assert_eq!(got[22] >> 5, if repeat { 0 } else { id });
                assert_eq!(got[23], (mask & 255).count_ones() as i32);
                assert_eq!(got[22] & 16 != 0, mask == 0x3ff);
                let delta: [i32; 4] = std::array::from_fn(|i| w.inventory[i + 1] - before[i + 1]);
                let ores = (w.copper - ore.0, w.iron - ore.1);
                assert_eq!(
                    (delta, ores),
                    match id {
                        1 => ([3, 0, -1, 0], (0, 0)),
                        2 => ([0, 0, -1, 0], (3, 0)),
                        3 => ([0, 0, -1, 2], (0, 0)),
                        4 => ([0, 0, -1, 3], (0, 0)),
                        5 => ([0, -2, -1, 0], (0, 2)),
                        6 => ([2, -1, -1, 0], (0, 0)),
                        7 => ([0, 0, -2, 2], (1, 0)),
                        8 => ([3, -1, -1, 0], (0, 0)),
                        9 => ([0, 0, -2, 2], (0, 1)),
                        10 if repeat => ([0, 0, -1, -2], (0, 0)),
                        10 => ([0, 0, -1, 0], (1, 1)),
                        _ => unreachable!(),
                    }
                );
                return;
            }
            5 => panic!("lost boss {id} {page:?}"),
            _ => (),
        }
    }
    panic!("boss timeout {id} {:?}", w.wild_frame());
}

fn descend(w: &mut VesperWorld, boss: i32) {
    for _ in 0..230 {
        let p = w.wild_frame();
        if p[11] == boss {
            return;
        }
        let x = w.x.floor() as i32;
        let y = floor(w);
        match (p[8], p[26]) {
            (_, 84) if boss == 2 => act(w, 84),

            (80, _) => act(w, 80),
            _ => mine(w, x, y),
        }
        land(w);
    }
    panic!("missed {boss} {},{}", w.x, w.y);
}

fn fly(w: &mut VesperWorld, boss: i32) {
    for _ in 0..400 {
        let p = w.wild_frame();
        if p[11] == boss {
            return;
        }
        if p[9] == 92 {
            act(w, 92);
        }
        wait(w, 3);
    }
    panic!("sky miss at {},{} {:?}", w.x, w.y, w.wild_frame());
}

fn tap(w: &mut VesperWorld, v: i32) {
    let page = if v >= 230 { 7 } else { 5 };
    let p = w.roots_frame(page);
    let sid = w.world_session_id;
    assert!(
        page == 7 || p[3..7].contains(&v),
        "tap {v} omitted at {},{} {p:?}",
        w.x,
        w.y
    );
    assert!(w.roots_use(sid, p[1] as u32, v));
    assert!(!w.roots_use(sid, p[1] as u32, v));
}

fn select(w: &mut VesperWorld, n: i32) {
    if w.roots_frame(7)[2] != n {
        tap(w, 229 + n);
    }
    assert_eq!(w.roots_frame(5)[15], n);
}

fn floor(w: &VesperWorld) -> i32 {
    (w.y + 0.72).round() as i32
}

fn down(w: &mut VesperWorld, target: i32) {
    for _ in 0..90 {
        let row = floor(w);
        if row == target {
            return;
        }
        assert!(row < target, "overshot {target} at {},{}", w.x, w.y);
        let p = w.wild_frame();
        let x = w.x.floor() as i32;
        if p[26] == 93 {
            let stone = w.inventory[3];
            let lumen = w.inventory[4];
            act(w, 93);
            assert_eq!((w.inventory[3], w.inventory[4]), (stone - 12, lumen - 1));
        } else if p[8] == 80 && row + 7 <= target {
            act(w, 80);
            land(w);
        } else {
            mine(w, x, row);
            land(w);
        }
    }
    panic!("bore limit");
}

fn tunnel(w: &mut VesperWorld, target: i32) {
    let row = floor(w);
    let mut x = w.x.floor() as i32;
    while x != target {
        x += (target - x).signum();
        for y in [row - 2, row - 1] {
            if w.tile(x, y) != TILE_AIR {
                mine(w, x, y);
            }
        }
        walk(w, x);
        assert_eq!(floor(w), row);
    }
}

fn stock(w: &VesperWorld) -> [u8; 4] {
    w.roots_frame(5)[9].to_be_bytes()
}

fn sweep(w: &mut VesperWorld, target: i32, slot: usize) {
    let row = floor(w);
    let mut x = w.x.floor() as i32;
    loop {
        walk(w, x);
        assert_eq!(floor(w), row, "seam at {x}");
        let mut before = stock(w);
        if w.roots_frame(5)[5] == 212 {
            tap(w, 212);
            before[slot] += 1;
            assert_eq!(stock(w), before);
        } else {
            mine(w, x, row);
        }
        land(w);
        if x == target {
            return;
        }
        x += (target - x).signum();
    }
}

#[test]
fn hard_convergence_all_ten_both_gifts_and_the_complete_forge_on_one_life() {
    let w = &mut fresh();
    wait(w, 30);
    assert_eq!(w.inventory, [0; 6]);
    assert_eq!(w.roots_frame(5)[16], 0);
    assert_eq!((w.flint, w.copper, w.iron, w.tool_tier), (0, 0, 0, 0));
    assert_eq!(w.wild_frame()[12], 0);
    assert_eq!(stock(w), [0; 4]);
    for x in [68, 67, 66] {
        for y in -18..=if x == 66 { -16 } else { -15 } {
            mine(w, x, y);
        }
    }
    assert!(w.craft(RECIPE_PRESS_STONE, 1));
    act(w, 99);
    walk(w, 85);
    claim(w, 7);
    walk(w, 89);
    claim(w, 8);
    reopen(w);

    // A mature contested cap supplies one of each regional ingredient.
    walk(w, 87);
    wait(w, 660);
    mine(w, 87, floor(w));
    land(w);
    assert_eq!(stock(w), [0, 0, 1, 1]);
    reopen(w);

    // The starter bore has two real flints. Bell salvage pays for
    // the copper pick. Use the earned lift for the sky and both coasts.
    walk(w, 76);
    for y in [-18, -17] {
        mine(w, 76, y);
        land(w);
    }
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    descend(w, 2);
    claim(w, 2);
    assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
    fly(w, 4);
    claim(w, 4);
    walk(w, 52);
    claim(w, 1);
    walk(w, -385);
    claim(w, 3);
    assert_eq!(w.wild_frame()[23], 6);
    assert!(w.wild_frame()[25] > 60);
    reopen(w);
    walk(w, 385);
    descend(w, 6);
    claim(w, 6);
    walk(w, 76);
    fly(w, 9);
    claim(w, 9);

    // Keep the main return shaft clear. Sweep the exposed floors
    // with the prospecting pattern, picking through ordinary rock.
    select(w, 17);
    gallery(w, 124);
    assert_ne!(w.wild_frame()[22] & 2, 0);
    sweep(w, 90, 0);
    sweep(w, 94, 0);
    assert_eq!(stock(w), [10, 0, 1, 1]);
    gallery(w, 286);
    sweep(w, 90, 0);
    sweep(w, 94, 0);
    sweep(w, 93, 0);
    assert_eq!(stock(w), [20, 0, 1, 1]);
    gallery(w, 296);
    sweep(w, 90, 1);
    assert_eq!(stock(w), [20, 5, 1, 1]);
    claim(w, 5);
    assert_eq!(w.wild.history.as_ref().unwrap().ending(), None);
    claim(w, 10);
    reopen(w);
    assert_eq!(w.wild_frame()[12], 0x3ff);
    assert_eq!(
        w.wild.history.as_ref().unwrap().ending(),
        Some(Blight::Convergence)
    );
    claim(w, 10);

    // Second Dawnslag seam. Turn east above the lava and leave
    // the passage open to climb back through after a cold restart.
    sweep(w, 94, 1);
    walk(w, 92);
    down(w, 342);
    tunnel(w, 109);
    down(w, 349);
    tunnel(w, 107);
    sweep(w, 109, 1);
    reopen(w);
    assert_eq!(stock(w), [20, 13, 1, 1]);
    // Refine the remaining regional stock from ordinary Lumen and moss.
    for n in [18, 19] {
        select(w, n);
        for _ in 0..4 {
            tap(w, 212);
        }
    }
    assert_eq!(stock(w), [20, 13, 5, 5]);
    for n in 20..=25 {
        select(w, n);
        tap(w, 212);
    }
    assert_eq!(stock(w), [0; 4]);
    for n in [22, 23] {
        select(w, n);
        tap(w, 213);
    }
    reopen(w);
    assert_eq!(w.roots_frame(5)[16], 0b111111 << 19);
    assert_eq!(w.roots_frame(5)[17], 0b11 << 21);
    // Rise eight tiles out of the eastern shaft before turning west.
    act(w, 92);
    wait(w, 27);
    walk(w, 108);
    walk(w, 92);
    for _ in 0..520 {
        if w.y < -25. {
            break;
        }
        if w.wild_frame()[9] == 92 {
            act(w, 92);
        }
        wait(w, 3);
    }
    assert!(w.y < -25., "failed to escape at {},{}", w.x, w.y);
    walk(w, 69);
    reopen(w);
    assert_eq!(floor(w), -18);
    assert_eq!(w.wild_frame()[12], 0x3ff);
    println!(
        "541 · ten relics, both gifts and all six patterns back at spawn on tick {}",
        w.clock_ticks
    );
    assert_eq!(w.clock_ticks, 38_485);

    // One continuing expedition, including the regrown contested cap
    // harvested above. Recover the same lamps before walking to each seam.
    let mut pack = w.inventory;
    for (x, y, boss, brew) in [(84, -19, 7, 97), (87, -20, 7, 97), (89, -20, 8, 98)] {
        walk(w, x);
        restore_seam(w, x, y, boss, brew);
    }
    pack[TILE_STONE as usize] -= 2;
    pack[TILE_MOSS as usize] -= 1;
    assert_eq!(w.inventory, pack);
}

fn restore_seam(w: &mut VesperWorld, x: i32, y: i32, boss: i32, brew: i32) {
    assert_eq!((w.x.floor() as i32, floor(w)), (x, y));
    assert_eq!(w.tile(x, y), w.natural(x, y));
    let history = w.wild.history.as_ref().unwrap().encode();
    let open = w.wild_frame();
    assert_eq!((open[11], open[12], open[26]), (boss, 0x3ff, 85));
    assert_eq!(open[19] >> 16, 0x4257);
    let mut pack = w.inventory;
    let lamps = [x - 1, x + 1];
    for u in lamps {
        wait(w, 1);
        let previous = w.wild_frame();
        assert_eq!(w.tile(u, y - 1), TILE_AIR);
        assert_eq!(w.placement_check(u, y - 1, TILE_LUMEN), PLACE_READY);
        assert_eq!(
            w.place(
                w.world_session_id,
                w.clock_ticks as u64,
                u,
                y - 1,
                TILE_LUMEN
            ),
            PLACE_READY
        );
        pack[TILE_LUMEN as usize] -= 1;
        // A pending summon or single-lamp brew cannot carry over to
        // a different arrangement, even when the cost is unchanged.
        assert!(matches!(previous[26], 85 | 97 | 98));
        assert!(!w.wild_use(w.world_session_id, previous[10] as u32, previous[26]));
        assert_eq!(w.inventory, pack);
    }

    // A persisted, two-sided sanctuary displaces the summon but never
    // consumes its offering. The remedy still needs a separate action.
    let restored = |w: &VesperWorld| {
        assert!(lamps.iter().all(|&u| w.is_placed_lumen(u, y - 1)));
        let p = w.wild_frame();
        assert_eq!((p[0], p[19] >> 16), (0x574c4431, 0x4257));
        assert_eq!((p[11], p[12], p[16], p[26]), (0, 0x3ff, 0, brew));
        assert_eq!(p[15], if x == 87 { 7 } else { 4 });
        assert_ne!(p[19] & (1 << 13), 0);
        assert_eq!(p[19] & (1 << 14), 0);
    };
    restored(w);
    reopen(w);
    restored(w);
    assert_eq!(w.inventory, pack);
    act(w, brew);
    let item = if brew == 97 { TILE_STONE } else { TILE_MOSS };
    pack[item as usize] -= 1;
    assert_eq!(w.inventory, pack);
    let treated = w.wild_frame();
    assert_eq!(treated[16], brew);
    assert!(!w.wild_use(w.world_session_id, treated[10] as u32, brew));
    reopen(w);
    assert_eq!(w.inventory, pack);

    // Recover both lights, reopen and actually enter a rematch. Withdrawing
    // before claiming must leave every offering and first-win reward intact.
    for u in lamps {
        assert!(w.is_placed_lumen(u, y - 1));
        mine(w, u, y - 1);
        pack[TILE_LUMEN as usize] += 1;
        assert_eq!(w.inventory, pack);
    }
    reopen(w);
    let again = w.wild_frame();
    assert_eq!((again[11], again[12], again[26]), (boss, 0x3ff, 85));
    act(w, 85);
    wait(w, 7);
    let warning = w.wild_frame();
    assert_eq!((warning[11], warning[14], warning[26]), (boss, 1, 90));
    act(w, 90);
    reopen(w);
    assert_eq!(w.inventory, pack);
    assert_eq!(w.wild.history.as_ref().unwrap().encode(), history);
    assert_eq!(w.roots_frame(5)[16..18], [0b111111 << 19, 0b11 << 21]);
    println!(
        "541 · seam {x},{y} · remedy {brew} · recovered both lamps and reopened rematch {boss}"
    );
}

fn gallery(w: &mut VesperWorld, y: i32) {
    walk(w, 92);
    down(w, y);
    tunnel(w, 90);
    tunnel(w, 94);
}
