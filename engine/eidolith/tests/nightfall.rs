// SPDX-License-Identifier: Apache-2.0
// Public API C4 walker. No map, direct state writes, grants or position hooks.
use eidolith::{genesis::Size, vesper_world::VesperWorld, worldforge::WorldKey};

#[path = "nightfall/ember.rs"]
mod ember;
#[path = "nightfall/reactions.rs"]
mod reactions;
#[path = "nightfall/spindle.rs"]
mod spindle;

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
        "seam" => assert_eq!((p[19] & 7, p[8], p[26]), (5, 96, 85)),
        "garden" => assert_eq!((p[19] & 7, p[11], p[26]), (3, 0, 96 + p[24])),
        "brewed" => assert_eq!((p[19] & 7, p[11], p[16]), (3, 0, 96 + p[24])),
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
    for _ in 0..w.roots_frame(5)[27] {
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

// Independent branches from the earned station, before and after each
// blight victory. Nothing from a trial is granted to the main itinerary.
fn sanctuary(mut w: VesperWorld, after: bool) {
    let open = w.wild_frame();
    // Fork before any gifts or placement. The real public runtime owns
    // both the mine transaction and the ward word in the frame report.
    let mut rt = eidolith::runtime::EidolithRuntime::new(Default::default()).unwrap();
    rt.vesper_decode(&w.encode_save()).unwrap();
    let growth = rt.vesper_mut();
    let x = growth.x.floor() as i32;
    let mut y = (growth.y + 0.72).round() as i32;
    if open[24] == 1 {
        for _ in 0..8 {
            if growth.tile(x, y) == 3 {
                break;
            }
            assert!(dig(growth, x, y));
            wait(growth, 50);
            y = (growth.y + 0.72).round() as i32;
        }
    }
    wait(growth, 660);
    let bed = growth.roots_frame(100);
    assert_eq!(&bed[..3], &[0x4352_4231, open[24], 0]);
    assert!((1..=7).contains(&bed[3]));
    assert!(bed[4..].chunks_exact(3).any(|t| t[..2] == [x, y] && t[2] >= 8));
    if open[24] == 2 {
        assert!(bed[3] > 1);
    }
    let saved = growth.encode_save();
    assert_eq!(growth.roots_frame(100), bed);
    assert_eq!(growth.encode_save(), saved);
    let mut cold = growth.clone();
    reopen(&mut cold);
    assert_eq!(cold.roots_frame(100), [0; 28]);
    let tile = growth.tile(x, y) as usize;
    let count = growth.inventory[tile];
    assert!(dig(growth, x, y));
    assert_eq!(growth.inventory[tile], count + 1);
    assert_eq!(growth.tile(x, y), 0);
    assert!(growth.roots_frame(100)[4..].chunks_exact(3).all(|t| t[..2] != [x,y]));
    if open[24] == 1 {
        assert!((235..=240).contains(&rt.presentation_page(96)[18]));
    }
    reopen(rt.vesper_mut());
    assert_eq!(rt.vesper().inventory[tile], count + 1);
    assert_eq!(rt.presentation_page(96)[18], 0);
    let brew = if open[11] == 7 { 97 } else { 98 };
    let item = if brew == 97 { 3 } else { 1 };
    let before = w.inventory;
    assert_eq!((open[19] >> 16, open[19] & 7), (0x4257, 5));
    assert_eq!(open[19] & (1 << 13) != 0, after);
    assert_eq!((open[8], open[26]), (96, 85));
    assert!(wild(&mut w, 96));
    assert!(!w.wild_use(w.world_session_id, open[10] as u32, 85));
    assert_eq!(w.inventory[4], before[4] - 1);
    let lit = w.wild_frame();
    let mut contained = w.clone();
    wait(&mut contained, 720);
    assert_eq!(contained.roots_frame(100), [0; 28]);
    assert_eq!(
        (lit[19] >> 16, lit[19] & 7, lit[11], lit[26]),
        (0x4257, 3, 0, brew)
    );
    assert_eq!(lit[12], open[12]);
    assert!(!wild(&mut w, 85));
    reopen(&mut w);
    assert_eq!(w.wild_frame()[19], lit[19]);
    let mut walk = w.clone();
    for _ in 0..9 {
        walk.step_tick(-1., false);
    }
    wait(&mut walk, 8);
    assert_eq!((walk.wild_frame()[19] & 7, walk.wild_frame()[11]), (4, 0));
    for _ in 0..9 {
        walk.step_tick(-1., false);
    }
    wait(&mut walk, 8);
    assert_eq!(
        (walk.wild_frame()[19] & 7, walk.wild_frame()[11]),
        (5, open[11])
    );
    let mut base = w.clone();
    assert!(dig(&mut base, 189, -31));
    assert_eq!(base.inventory, before);
    assert_eq!(base.wild_frame()[11], open[11]);
    assert_eq!(base.wild_frame()[19] & 7, 5);
    assert!(wild(&mut base, 85));
    assert_eq!(base.wild_frame()[19] >> 16, 0);
    assert_eq!(base.wild_frame()[26], 90);
    let life = base.wild_frame()[16];
    let rev = w.wild_frame()[10] as u32;
    assert!(!wild(&mut w, 195 - brew));
    if brew == 98 {
        let mut hurt = w.clone();
        hurt.hearth_damage(28);
        let hp = hurt.roots_frame(3)[7];
        assert!(wild(&mut hurt, 98));
        assert_eq!(hurt.roots_frame(3)[7], hp + 20);
    }
    assert!(wild(&mut w, brew));
    assert!(!w.wild_use(w.world_session_id, rev, brew));
    assert!(!wild(&mut w, brew));
    assert_eq!(w.inventory[item], before[item] - 1);
    assert_eq!(w.wild_frame()[16], brew);
    let mut cold = w.clone();
    reopen(&mut cold);
    assert_eq!(cold.wild_frame()[19] & !(1 << 14), lit[19]);
    if brew == 98 && before[1] == 2 {
        assert_ne!(cold.wild_frame()[19] & (1 << 14), 0);
        assert!(!wild(&mut cold, 98));
        assert_eq!(cold.inventory[1], 1);
    }
    assert_eq!(cold.wild_frame()[16], 0);
    assert_eq!(cold.inventory, w.inventory);
    let mut clock = w.clone();
    wait(&mut clock, if after { 2699 } else { 1799 });
    assert_eq!(clock.wild_frame()[16], brew);
    wait(&mut clock, 1);
    assert_eq!(clock.wild_frame()[16], 0);
    if brew == 97 {
        let mut high = w.clone();
        assert!(wild(&mut high, 83));
        assert!(wild(&mut cold, 83));
        wait(&mut high, 67);
        wait(&mut cold, 67);
        assert!(high.y < cold.y, "{} vs {}", high.y, cold.y);
    }
    assert!(dig(&mut w, 189, -31));
    assert!(wild(&mut w, 85));
    assert_eq!(w.wild_frame()[16], life + 1);
}

// Exercise the exact first-warning timing used in NightWalk, starting at
// a reached altar with only the inventory the expedition has earned.
fn return_briar(w: &VesperWorld) {
    use eidolith::runtime::EidolithRuntime;
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&w.encode_save()).unwrap();
    let start = game.vesper().wild_frame();
    assert!(game.road_use(sid, start[10] as u32, 85, 0));
    for _ in 0..600 {
        game.vesper_step_tick(0., false);
        let p = game.vesper().wild_frame();
        if p[14] == 1 && p[15] == 6 {
            assert!(game.road_use(sid, p[10] as u32, 262, 0));
            for _ in 0..6 {
                game.vesper_step_tick(0., false);
            }
            let tell = game.vesper().wild_frame();
            assert_eq!((tell[14], tell[5] >> 24 & 7), (3, 1));
            let status = game.presentation_page(96);
            assert_eq!((status[24] >> 8) & 31, 23);
            let x = f64::from(tell[2]) / 16. - game.vesper().x;
            let y = f64::from(tell[3]) / 16. - game.vesper().y;
            let d = x.hypot(y);
            let aim = (((x * 100. / d).round() as i32) << 16) |
                ((y * 100. / d).round() as i32 & 65535);
            assert!(game.road_use(sid, tell[10] as u32, 263, aim));
            assert_eq!(game.presentation_page(96)[27] & 15, 7);
            assert_eq!(game.vesper().wild_frame()[12], tell[12]);
            for _ in 0..32 {
                game.vesper_step_tick(0., false);
                let impact = game.vesper().wild_frame();
                if impact[12] < tell[12] {
                    assert_eq!(impact[5] >> 11 & 4095, tell[12] - impact[12]);
                    assert_ne!(impact[5] & (1 << 23), 0);
                    return;
                }
            }
            panic!("no return impact at the Regent");
        }
    }
    panic!("no first warning");
}

fn claim(w: &mut VesperWorld, id: i32, prepare: bool) {
    if matches!(id, 7 | 8) {
        sanctuary(w.clone(), false);
        if prepare {
            let brew = if id == 7 { 97 } else { 98 };
            checkpoint(w, "seam");
            assert!(wild(w, 96));
            wait(w, 1);
            checkpoint(w, "garden");
            assert!(wild(w, brew));
            wait(w, 1);
            checkpoint(w, "brewed");
            assert!(dig(w, 189, -31));
            assert_eq!(w.wild_frame()[16], brew);
        }
    }
    let p = w.wild_frame();

    assert_eq!(p[11], id);
    let prior = p[12];
    let repeat = prior & (1 << (id - 1)) != 0;
    assert_eq!(p[22] & 16, 0);
    if prepare && !repeat {
        ember::verify(w, id);
    }
    if id == 1 && !repeat {
        return_briar(w);
    }
    assert!(wild(w, 85));
    let (mut guards, mut strikes) = (0, 0);
    for _ in 0..2300 {
        w.step_tick(0., false);
        let p = w.wild_frame();
        match p[14] {
            1 => {
                guards += 1;
                assert!(p[6] >= 80 && p[15] == p[6]);
                assert!(p[7] == 0 || (p[20] + 2..=p[20] + 3).contains(&p[7].abs()));
                wait(w, 16);
                let held = w.wild_frame();
                assert_eq!((held[7], &held[17..21]), (p[7], &p[17..21]));
                assert!(wild(w, if p[19] % 2 == 1 { 86 } else { 87 }));
            }
            3 if p[8] == 88 => {
                strikes += 1;
                wait(w, 12);
                assert!(wild(w, 88));
                // Both oath routes cover the ten actual rigs. Check the same
                // tick as the accepted strike, before another frame can resync.
                let hit = w.wild_frame();
                let rig = w.leviathan.get().unwrap().boss_rig.as_ref().unwrap();
                assert_eq!(rig.id, 899 + id as u32);
                assert_eq!(rig.hp, hit[12] as f32);
                assert_eq!(p[12] - hit[12], (hit[5] >> 11) & 4095);
                for part in &rig.parts {
                    assert_eq!(part.world_x, p[2] as f32 / 16.);
                    assert_eq!(part.world_y, p[3] as f32 / 16.);
                }
                if let Some(chain) = &rig.chain {
                    let mut frame = [0; 568];
                    assert!(w.read_leviathan_frame(&mut frame) >= 11);
                    let start = 8 + 6 * frame[1] as usize;
                    assert_eq!(frame[2] as usize, chain.segment_count.min(16));
                    assert_eq!(frame[start], 4 * hit[2]);
                    assert_eq!(frame[start + 1], 4 * hit[3]);
                    // LEV1 preserves each native link relative to the head.
                    for n in 1..frame[2] as usize {
                        let dx = frame[start + 3 * n] - frame[start];
                        let dy = frame[start + 3 * n + 1] - frame[start + 1];
                        assert!((dx as f32 - 64. * (chain.seg_x[n] - chain.seg_x[0])).abs() <= 1.);
                        assert!((dy as f32 - 64. * (chain.seg_y[n] - chain.seg_y[0])).abs() <= 1.);
                    }
                }
            }
            4 => {
                assert!(wild(w, 89));
                assert!(guards > 0 && strikes > 0);
                let updated = w.wild_frame();
                assert_eq!(updated[12], prior | (1 << (id - 1)));
                assert_eq!(updated[22] & 16 != 0, id == 10);
                assert_eq!((updated[22] >> 5) & 15, if repeat { 0 } else { id });
                if id == 1 && !repeat {
                    // A rematch spends the usual offering but cannot repeat the first salvage.
                    let mut again = w.clone();
                    reopen(&mut again);
                    let stock = again.inventory;
                    claim(&mut again, 1, false);
                    assert_eq!(again.inventory[1], stock[1]);
                    assert_eq!(again.inventory[3], stock[3] - 1);
                }
                if matches!(id, 7 | 8) {
                    sanctuary(w.clone(), true);
                }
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

#[path = "nightfall/oracle.rs"]
mod oracle;

const ROUTE: &str = include_str!("../../../app/src/androidTest/assets/nightfall-route.txt");

fn route(w: &mut VesperWorld, v: i32, prepare: bool, itinerary: &str) {
    for line in itinerary.lines() {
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
            "root" => {
                assert!(act(w, num(1), num(2)));
                if num(2) == 224 {
                    assert_eq!(w.roots_frame(3)[27] & 128, 0);
                }
            }
            "photo" => {
                checkpoint(w, cols[1]);
                if cols[1] == "home" {
                    assert_ne!(w.roots_frame(3)[27] & 128, 0);
                    // Keep one cabin's worth of real building material
                    // separate from the pack. Death is a damage fixture.
                    let mut stored = w.clone();
                    assert!(act(&mut stored, 8, 134));
                    assert_eq!(&stored.roots_frame(8)[8..11], &[8, 6, 63]);
                    assert!(!act(&mut stored, 8, 132));
                    stored.hearth_damage(100);
                    reopen(&mut stored);
                    assert_eq!(stored.roots_frame(3)[23], 8);
                    assert!(act(&mut stored, 3, 160));
                    wait(&mut stored, 10);
                    assert!(act(&mut stored, 8, 135));
                    assert_eq!(&stored.roots_frame(8)[8..11], &[6, 0, 0]);
                    assert!(act(&mut stored, 3, 161));
                    reopen(&mut stored);
                    assert_eq!(stored.roots_frame(8)[8], 14);
                    assert_eq!(stored.roots_frame(3)[13], 0);
                    let mut patient = w.clone();
                    patient.hearth_damage(45);
                    assert!(act(&mut patient, 3, 172));
                    reopen(&mut patient);
                    let market = patient.roots_frame(3);
                    assert_eq!((market[7], market[11]), (95, 60));
                }
            }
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
                prepare,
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
    // Retain every unassisted itinerary. Repeat both from tick 56 with
    // actual preparation costs, mining time and guard on the main route.
    for (v, idle, prepare) in [
        (82, 20, false),
        (81, 231, false),
        (82, 56, false),
        (81, 56, false),
        (82, 56, true),
        (81, 56, true),
    ] {
        let key = WorldKey {
            seed: 1963716225,
            size: Size::Tiny,
            id: [v as u8; 16],
        };
        let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
        assert_eq!(w.inventory, [0; 6]);
        assert_eq!(w.wild_frame()[12], 0);
        wait(&mut w, idle);
        route(&mut w, v, prepare, ROUTE);
        let inventory = w.inventory;
        reopen(&mut w);
        wait(&mut w, 20);
        assert_eq!(w.wild_frame()[22] >> 5, 0);
        assert_eq!(w.inventory, inventory);
        assert_eq!(w.wild_frame()[12], if v == 82 { 0x3bf } else { 0x37f });
        assert_eq!(w.wild_frame()[22] & 16, 16);
        checkpoint(&w, "reopened");
    }
}

// Full-health lamp oil uses only commands from a fresh start. The separate
// cooking assertion feeds damage through the same hearth injury routine as
// an enemy hit to isolate payment, healing and saturation.
#[test]
fn cast_wait_reel_and_cook_at_a_real_waterline() {
    for (seed, east, col, y) in [(12, 105, -331, -2), (13, 66, -295, -4)] {
        let key = WorldKey {
            seed,
            size: Size::Tiny,
            id: [9; 16],
        };
        let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
        wait(&mut w, 30);
        for verb in 120..=123 {
            assert!(act(&mut w, 1, verb));
        }
        for _ in 0..w.roots_frame(1)[19] {
            assert!(act(&mut w, 1, 124));
            wait(&mut w, 15);
        }
        wait(&mut w, 28);
        assert!(act(&mut w, 1, 125));
        for _ in 0..east {
            w.step_tick(1., false);
        }
        wait(&mut w, 12);
        assert!(dig(&mut w, col, y));
        wait(&mut w, 20);
        assert_eq!(w.inventory[1], 1);
        let wood = w.roots_frame(3)[8];
        let before = w.inventory;
        assert!(act(&mut w, 3, 169));
        let mut cold = w.clone();
        reopen(&mut cold);
        assert_eq!(cold.inventory, before);
        assert_ne!(cold.roots_frame(3)[27] & 256, 0);
        assert_eq!(cold.roots_frame(3)[27] & 512, 0);
        assert!(act(&mut cold, 3, 169));
        wait(&mut cold, 430);
        assert_eq!(cold.inventory, before);
        assert!(cold.roots_frame(3)[3..7].contains(&169));
        let mut away = w.clone();
        for _ in 0..15 {
            away.step_tick(-1., false);
        }
        assert_eq!(away.roots_frame(3)[27] & 512, 0);
        assert_eq!(away.inventory, before);
        assert!(!act(&mut w, 3, 170));
        wait(&mut w, 121);
        assert_eq!(w.roots_frame(3)[27] & 1536, 1536);
        let mut dinner = w.clone();
        let rev = w.roots_frame(3)[1] as u32;
        assert!(!w.roots_use(2, rev, 170));
        assert!(act(&mut w, 3, 170));
        assert!(!w.roots_use(1, rev, 170));
        reopen(&mut w);
        assert_eq!((w.inventory[1], w.inventory[4]), (0, before[4] + 1));
        assert_eq!(w.roots_frame(3)[8], wood);
        dinner.hearth_damage(65);
        assert!(!act(&mut dinner, 3, 173));
        assert!(act(&mut dinner, 3, 171));
        reopen(&mut dinner);
        assert_eq!((dinner.inventory[1], dinner.inventory[4]), (0, before[4]));
        assert_eq!(
            (dinner.roots_frame(3)[7], dinner.roots_frame(3)[8]),
            (95, wood - 1)
        );
    }
}

// Both seas can occur on either shore. The two eastern routes even share
// a spawn column. The reward comes from water underneath the actual float.
#[test]
fn both_oceans_pay_only_in_their_live_half_of_a_bite() {
    for (seed, shore, special) in [
        (122, 384, 174),
        (117, 384, 175),
        (71, -384, 174),
        (95, -384, 175),
    ] {
        let key = WorldKey {
            seed,
            size: Size::Tiny,
            id: [9; 16],
        };
        let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
        wait(&mut w, 30);
        assert_eq!(w.inventory, [0; 6]);
        let spawn = w.x.floor() as i32;
        let side = spawn.signum();
        for i in 1..=2 {
            let x = spawn - i * side;
            let y = w.surface(x);
            assert!(dig(&mut w, x, y));
        }
        assert_eq!(w.inventory[1], 2);
        stride(&mut w, shore);
        let market = w.roots_frame(3);
        assert_eq!((market[27] >> 17) & 3, special - 173);
        assert!(act(&mut w, 3, 169));
        let cast = w.roots_frame(3);
        assert_eq!(((cast[27] >> 12) & 7) - 2, side);
        let mut blocked = w.clone();
        assert_eq!(
            blocked.place(
                blocked.world_session_id,
                blocked.last_edit_event_id + 1,
                shore + side,
                9,
                1
            ),
            0
        );
        wait(&mut blocked, 121);
        assert_eq!((blocked.roots_frame(3)[27] >> 17) & 3, 0);
        assert!(!act(&mut blocked, 3, special));
        assert!(act(&mut blocked, 3, 170));
        // Casting is free. A moving angler, a missed bite or a cold save
        // cannot claim the previous line.
        let mut left = w.clone();
        stride(&mut left, shore - 3 * side);
        assert_eq!(left.roots_frame(3)[27] & 512, 0);
        assert_eq!(left.inventory, w.inventory);
        let mut cold = w.clone();
        reopen(&mut cold);
        assert_eq!(cold.roots_frame(3)[27] & 512, 0);
        assert_eq!(cold.inventory, w.inventory);
        for _ in 0..120 {
            if w.roots_frame(3)[27] & 1024 != 0 {
                break;
            }
            assert!(!act(&mut w, 3, special));
            wait(&mut w, 1);
        }
        let mut missed = w.clone();
        wait(&mut missed, 300);
        assert_eq!(missed.roots_frame(3)[27] & 512, 0);
        assert_eq!(missed.inventory, w.inventory);
        if special == 175 {
            // A copper haul needs lamp oil. Take an ordinary fish first.
            wait(&mut w, 150);
            assert_ne!(w.roots_frame(3)[27] & (1 << 20), 0);
            assert!(!act(&mut w, 3, 175));
            assert!(act(&mut w, 3, 170));
            reopen(&mut w);
            assert_eq!((w.inventory[1], w.inventory[4], w.copper), (1, 1, 0));
            assert!(act(&mut w, 3, 169));
            for _ in 0..120 {
                if w.roots_frame(3)[27] & 1024 != 0 {
                    break;
                }
                wait(&mut w, 1);
            }
        }
        let early = w.roots_frame(3);
        assert_eq!(early[27] & 1024, 1024);
        assert_eq!(early[3], 170);
        assert_eq!(early[4], if special == 174 { 174 } else { 0 });
        wait(&mut w, 149);
        assert_eq!(w.roots_frame(3)[1], early[1]);
        let mut late = w.clone();
        wait(&mut late, 1);
        let next = late.roots_frame(3);
        assert_eq!(next[3], 170);
        assert_eq!(next[4], if special == 175 { 175 } else { 0 });
        assert_ne!(next[1], early[1]);
        assert!(!late.roots_use(late.world_session_id, early[1] as u32, special));
        if special == 175 {
            w = late;
        } else {
            assert!(!act(&mut late, 3, 174));
            assert!(act(&mut late, 3, 170));
        }
        let receipt = w.roots_frame(3);
        assert!(act(&mut w, 3, special));
        assert!(!w.roots_use(w.world_session_id, receipt[1] as u32, special));
        assert!(!act(&mut w, 3, 170));
        reopen(&mut w);
        assert_eq!(w.roots_frame(3)[11], market[11]);
        assert_eq!(
            (w.inventory[1], w.inventory[4], w.copper),
            if special == 174 { (1, 2, 0) } else { (0, 0, 1) }
        );
    }
}

// A continuous fresh-slot route through the exact same two bank actions
// as the touch test. The only bait is harvested from a replanted moon fir.
#[test]
fn lantern_supper() {
    // Upper bank, one harvest, no reloads before supper, as on Android.
    cook_at_bank(1, 118);
}

#[test]
fn prune_twice_then_land_oil_and_a_cooked_order() {
    // Lower bank, repeated cold saves during both growth cycles.
    cook_at_bank(2, 105);
}

fn cook_at_bank(harvests: i32, east: i32) {
    let key = WorldKey {
        seed: 12,
        size: Size::Tiny,
        id: [9; 16],
    };
    let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
    wait(&mut w, 30);
    for v in 120..=123 {
        assert!(act(&mut w, 1, v));
    }
    let fir = w.roots_frame(1);
    assert_eq!(fir[15..20], [-340, -1, 2, 13, 3]);
    assert!(!act(&mut w, 1, 131));
    for _ in 0..3 {
        assert!(act(&mut w, 1, 124));
        wait(&mut w, 15);
    }
    wait(&mut w, 28);
    assert!(act(&mut w, 1, 125));
    assert_eq!(w.roots_frame(1)[25], 1);
    assert!(act(&mut w, 1, 126));
    for harvest in 1..=harvests {
        if harvests > 1 {
            reopen(&mut w);
        }
        let shoot = w.roots_frame(1);
        assert_eq!(shoot[15..20], [-340, -1, 1, 13, 0]);
        assert_eq!(shoot[25], 0);
        assert!(!act(&mut w, 1, 131));
        wait(&mut w, 50 * 60);
        assert_eq!(w.trees_frame(1)[2], 1);
        if harvests > 1 {
            reopen(&mut w);
        }
        wait(&mut w, 90);
        let crown = w.roots_frame(1);
        assert_eq!(crown[15..20], fir[15..20]);
        assert!(act(&mut w, 1, 131));
        assert!(!w.roots_use(w.world_session_id, crown[1] as u32, 131));
        assert_eq!(w.trees_frame(1)[2], 1);
        assert_eq!(w.inventory[1], 2 * harvest);
        assert_eq!(w.roots_frame(1)[24], 21 - harvest);
        assert_eq!(w.roots_frame(1)[8], 11);
    }
    if harvests > 1 {
        reopen(&mut w);
    }
    for _ in 0..east {
        w.step_tick(1., false);
    }
    wait(&mut w, 12);
    if harvests == 1 {
        assert!((w.x + 327.55).abs() < 0.05);
    }
    for verb in [170, 173] {
        assert!(!act(&mut w, 3, verb));
        assert!(act(&mut w, 3, 169));
        assert!(!act(&mut w, 3, verb));
        wait(&mut w, 121);
        assert!(!act(&mut w, 3, 171));
        assert!(act(&mut w, 3, verb));
        assert!(!act(&mut w, 3, verb));
    }
    reopen(&mut w);
    assert_eq!((w.inventory[1], w.inventory[4]), (2 * harvests - 2, 1));
    let stall = w.roots_frame(3);
    assert_eq!(
        (stall[7], stall[8], stall[11], stall[12]),
        (100, 10, 125, 0)
    );
}

// Moonfir Grove. Plant the first cutting and build two columns east.
// Four carried boards remain. First prove a closed round trip, then
// damage the cabin, relocate and register it again, all through commands.
#[test]
fn a_repaired_loft_keeps_its_boards_through_relocation_and_reopen() {
    fn check_roost(w: &VesperWorld, boards: i32) {
        let before = w.encode_save();
        let house = w.roots_frame(120);
        assert_eq!(&house[..3], &[0x484f_4d31, 294, 7]);
        assert_eq!(house[4], boards);
        let tag = if boards >= 3 { 0x4c46_5431 } else { 0 };
        assert_eq!(&house[21..23], &[tag, 0]);
        assert_eq!(w.encode_save(), before);
    }

    let key = WorldKey {
        id: [21; 16],
        seed: 2047400137,
        size: Size::Tiny,
    };
    let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
    wait(&mut w, 20);
    assert!(!act(&mut w, 8, 132));
    for v in 120..=123 {
        assert!(act(&mut w, 1, v));
    }
    for _ in 0..w.roots_frame(1)[19] {
        assert!(act(&mut w, 1, 124));
        wait(&mut w, 15);
    }
    wait(&mut w, 24);
    assert!(act(&mut w, 1, 125));
    assert!(act(&mut w, 1, 126));
    for v in [163, 165, 165] {
        assert!(act(&mut w, 3, v));
    }
    wait(&mut w, 700);
    for _ in 0..17 {
        w.step_tick(1., false);
    }
    wait(&mut w, 12);
    assert!(act(&mut w, 6, 215));
    assert!(!act(&mut w, 8, 132));
    assert!(act(&mut w, 6, 218));
    let home = w.roots_frame(8);
    assert_eq!(
        (home[8], home[9], home[13], home[15], home[16]),
        (4, 0, 1, 294, 7)
    );
    let initial = w.roots.drift.encode();
    check_roost(&w, 0);
    let epoch = w.terrain_epoch;
    assert!(!w.roots_use(w.world_session_id + 1, home[1] as u32, 132));
    assert!(act(&mut w, 8, 132));
    check_roost(&w, 1);
    assert!(!w.roots_use(w.world_session_id, home[1] as u32, 132));
    assert!(act(&mut w, 8, 134));
    assert_eq!(&w.roots_frame(8)[8..11], &[0, 4, 15]);
    check_roost(&w, 4);
    assert!(!act(&mut w, 8, 132));
    assert_eq!(w.terrain_epoch, epoch);
    assert_eq!(w.roots_frame(6)[17], 1);
    assert!(act(&mut w, 8, 133));
    check_roost(&w, 3);
    assert!(act(&mut w, 8, 135));
    assert_eq!(w.roots.drift.encode(), initial);
    check_roost(&w, 0);
    assert_eq!(&w.roots_frame(8)[8..11], &[4, 0, 0]);
    assert!(act(&mut w, 8, 134));
    reopen(&mut w);
    check_roost(&w, 4);
    let rev = w.roots_frame(8)[1] as u32;
    for _ in 0..10 {
        w.step_tick(-1., false);
    }
    wait(&mut w, 8);
    assert!(!w.roots_use(w.world_session_id, rev, 135));
    assert!(!act(&mut w, 8, 135));
    for _ in 0..10 {
        w.step_tick(1., false);
    }
    wait(&mut w, 8);
    assert!(act(&mut w, 6, 224));
    assert_eq!(w.roots_frame(8)[13], 3);
    assert_eq!(w.roots_frame(120), [0; 28]);
    assert!(!act(&mut w, 8, 135));
    reopen(&mut w);
    assert!(act(&mut w, 6, 215));
    check_roost(&w, 4);
    assert!(act(&mut w, 6, 219));
    assert!(!act(&mut w, 8, 135));
    reopen(&mut w);
    assert!(act(&mut w, 6, 218));
    check_roost(&w, 4);
    assert!(act(&mut w, 8, 135));
    assert_eq!(&w.roots_frame(8)[8..11], &[4, 0, 0]);
    assert_eq!(w.roots_frame(6)[17], 1);
    assert_eq!(w.roots_frame(3)[11], 80);
}
