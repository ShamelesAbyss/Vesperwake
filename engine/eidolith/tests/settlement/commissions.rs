// SPDX-License-Identifier: Apache-2.0
use super::*;
use eidolith::{
    runtime::EidolithRuntime,
    vesper_world::{MINE_MINED, MINE_WORKING},
};

fn walk(w: &mut VesperWorld, x: i32) {
    for _ in 0..100 {
        let dx = f64::from(x) + 0.5 - w.x;
        if dx.abs() < 0.01 && w.is_grounded() {
            return;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), false);
    }
    panic!("cannot reach {x} at {},{}", w.x, w.y)
}

const PAGE: i32 = 110;
const WICK: i32 = 275;
const IVY: i32 = 276;
const BRAN: i32 = 277;
const MAX: i64 = 2_147_483_647_999_999;

// Harvest both trees, sell one log, buy earth and cut the moss beyond
// the roof. No starting inventory, money, injuries or resident flags.
fn unified_home() -> VesperWorld {
    let mut w = VesperWorld::begin_forged(
        WorldKey {
            seed: 541,
            id: [28; 16],
            size: Size::Tiny,
        },
        1,
        Default::default(),
    )
    .unwrap();
    wait(&mut w, 30);
    assert_eq!(w.roots_frame(PAGE), [0; 28]);
    for v in 120..=123 {
        use_verb(&mut w, 1, v);
    }
    for x in [66, 72] {
        walk(&mut w, x);
        for _ in 0..w.roots_frame(1)[19] {
            use_verb(&mut w, 1, 124);
            wait(&mut w, 15);
        }
        wait(&mut w, 30);
        use_verb(&mut w, 1, 125);
    }
    walk(&mut w, 69);
    for v in [163, 165, 165, 165] {
        use_verb(&mut w, 3, v);
    }
    for _ in 0..40 {
        wait(&mut w, 1);
        match w.work_mine(1, w.clock_ticks as u64, 70, -18) {
            MINE_MINED => break,
            MINE_WORKING => (),
            other => panic!("no moss {other}"),
        }
    }
    assert_eq!(w.inventory[1], 1);
    walk(&mut w, 67);
    use_verb(&mut w, 6, 215);
    assert_eq!(w.roots_frame(PAGE), [0; 28]);
    use_verb(&mut w, 6, 218);
    w
}

fn quote(w: &VesperWorld) -> [i32; 28] {
    let p = w.roots_frame(PAGE);
    assert_eq!(p[0], 0x4853_4531);
    assert!(p[1] >= 0);
    assert_eq!(p[2], w.roots_frame(3)[27] >> 22);
    assert_eq!(p[21..], [0; 7]);
    for (i, v) in [WICK, IVY, BRAN].into_iter().enumerate() {
        assert_eq!(p[3 + i], if p[18 + i] == 0 { v } else { 0 });
    }
    p
}
fn transact(g: &mut EidolithRuntime, verb: i32) -> [i32; 28] {
    let p = g.presentation_page(PAGE);
    let sid = g.vesper().world_session_id;
    let rev = p[1] as u32;
    assert!(p[3..6].contains(&verb), "{verb}: {p:?}");
    let tick = g.vesper().clock_ticks;
    let serial = g.vesper().roots.serial;
    let before = g.vesper_encode();
    for rune in [1, -1, p[13], i32::MIN] {
        assert!(!g.road_use(sid, rev, verb, rune));
    }
    assert!(!g.road_use(sid + 1, rev, verb, 0));
    assert!(!g.road_use(sid, rev ^ 1, verb, 0));
    assert_eq!(before, g.vesper_encode());
    assert!(g.road_use(sid, rev, verb, 0));
    let committed = g.vesper_encode();
    for old in WICK..=BRAN {
        assert!(!g.road_use(sid, rev, old, 0));
    }
    assert_eq!(committed, g.vesper_encode());
    assert_eq!(g.vesper().clock_ticks, tick);
    assert_eq!(g.vesper().roots.serial, serial + 1);
    quote(g.vesper())
}

#[test]
fn one_household_once_per_confirmation_through_the_live_command_channel() {
    let mut w = unified_home();
    assert_eq!(&quote(&w)[18..21], &[1, 1, 1]);
    for status in [[0, 1, 1], [0, 4, 1], [0, 4, 1], [0, 4, 0]] {
        use_verb(&mut w, 8, 132);
        assert_eq!(quote(&w)[18..21], status);
    }
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(&w.encode_save()).unwrap();
    for _ in 0..10 {
        g.vesper_step_tick(0., false);
    }
    let opening = quote(g.vesper());
    // Wake a patrol with a real upward swing, then let one bolt land.
    let revision = g.vesper().wild_frame()[10] as u32;
    assert!(g.road_use(sid, revision, 258, (-100i32) & 65535));
    for _ in 0..160 {
        g.vesper_step_tick(0., false);
        if g.vesper().roots.hearth.hp < 100 {
            break;
        }
    }
    let hurt = g.presentation_page(PAGE);
    assert_eq!(
        hurt[2..21],
        [4, 275, 276, 277, 1, 98, 11, 3, 1, 0, 32, 69, 12, 260, 70, 0, 0, 0, 0]
    );
    assert!(!g.road_use(sid, opening[1] as u32, WICK, 0));

    let receipt = transact(&mut g, WICK);
    assert_eq!(receipt[11..21], [3, 29, 69, 12, 260, 1, 0, 3, 3, 0]);
    let receipt = transact(&mut g, BRAN);
    assert_eq!(
        receipt[7..21],
        [98, 9, 1, 1, 3, 29, 69, 12, 260, 261, 0, 0, 0, 2]
    );
    let receipt = transact(&mut g, IVY);
    assert_eq!(
        receipt[7..21],
        [100, 9, 1, 0, 3, 29, 69, 12, 260, 249, 0, 0, 4, 2]
    );
    let bytes = g.vesper_encode();
    let next = g.vesper_decode(&bytes).unwrap();
    assert_ne!(sid, next);
    assert_eq!(g.vesper_encode(), bytes);
    for _ in 0..10 {
        g.vesper_step_tick(0., false);
    }
    let reopened = quote(g.vesper());
    assert_eq!(&reopened[2..], &receipt[2..]);
    assert!(!g.road_use(sid, reopened[1] as u32, WICK, 0));
}
fn denied(w: &mut VesperWorld, revision: i32, verb: i32) {
    let before = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, revision as u32, verb));
    assert_eq!(before, w.encode_save());
}

#[test]
fn time_alone_expires_prices_even_after_a_full_rotation() {
    let mut w = unified_home();
    use_verb(&mut w, 8, 132);
    let now = w.clock_ticks as i32;
    wait(&mut w, 4799 - now);
    let first = quote(&w);
    assert_eq!(first[6], 1);
    wait(&mut w, 1);
    let second = quote(&w);
    assert_eq!(second[6], 2);
    assert_eq!(second[19], 1);
    assert_eq!(second[13..16], [72, 8, 260]);
    denied(&mut w, first[1], WICK);
    // A locked resident can be on duty. Furnish the remaining bays
    // and use the current price without taking a turn.
    use_verb(&mut w, 8, 134);
    let mut care = w.clone();
    care.hearth_damage(96);
    use_verb(&mut care, PAGE, IVY);
    assert_eq!(quote(&care)[7..11], [94, 9, 3, 0]);
    assert_eq!(care.roots.hearth.coins, 62);
    wait(&mut w, 4800);
    let third = quote(&w);
    assert_eq!(third[6], 3);
    assert_eq!(third[13..16], [72, 12, 280]);
    let mut order = w.clone();
    use_verb(&mut order, PAGE, BRAN);
    assert_eq!(order.roots.hearth.coins, 350);
    assert_eq!(quote(&order)[8..10], [7, 1]);
    wait(&mut w, 4800);
    let again = quote(&w);
    assert_eq!(again[6], 1);
    assert_eq!(again[13..16], first[13..16]);
    denied(&mut w, third[1], BRAN);
    let old = again[1];
    wait(&mut w, 14_400);
    assert_eq!(quote(&w)[2..], again[2..]);
    denied(&mut w, old, WICK);
}

#[test]
fn legacy_home_runs_out_of_lamps_then_receives_paid_deliveries() {
    let mut w = build_home();
    for _ in 0..4 {
        use_verb(&mut w, 8, 132);
    }
    for _ in 0..6 {
        use_verb(&mut w, 3, 163);
    }
    let market = w.roots_frame(3);
    let q = quote(&w);
    assert_eq!(q[16], 800);
    for _ in 0..10 {
        use_verb(&mut w, PAGE, WICK);
    }
    denied(&mut w, market[1], 164);
    reopen(&mut w);
    let empty = quote(&w);
    assert_eq!(
        (empty[11], empty[12], empty[16], empty[18]),
        (30, 2, 110, 5)
    );
    denied(&mut w, empty[1], WICK);
    use_verb(&mut w, 8, 134);
    use_verb(&mut w, PAGE, WICK);
    assert_eq!(quote(&w)[11..17], [33, 2, 69, 12, 260, 41]);
    // The older glass buyback still exists and stays below the unit
    // cost of a delivery. Both operations settle against the same bank.
    use_verb(&mut w, 3, 176);
    assert_eq!(quote(&w)[11..17], [31, 4, 69, 12, 260, 85]);
    use_verb(&mut w, 8, 135);
    denied(&mut w, q[1], WICK);
    use_verb(&mut w, 3, 164);
    reopen(&mut w);
    assert_eq!(quote(&w)[11..17], [32, 3, 69, 12, 260, 45]);
}

#[test]
fn no_sales_from_the_bank_an_unregistered_room_or_a_fallen_hero() {
    for profile in 1..=3 {
        let key = WorldKey {
            seed: 541,
            id: [28; 16],
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_continental_versioned(key, profile, 1).unwrap();
        assert_eq!(w.roots_frame(PAGE), [0; 28]);
        for v in WICK..=BRAN {
            denied(&mut w, 0, v);
        }
    }
    let mut w = build_home();
    use_verb(&mut w, 8, 134);
    let old = quote(&w);
    let closed = |world: &mut VesperWorld| {
        assert_eq!(world.roots_frame(PAGE), [0; 28]);
        denied(world, old[1], WICK);
    };
    w.qa_force_reject_edits = true;
    closed(&mut w);
    w.qa_force_reject_edits = false;
    let mut away = w.clone();
    for _ in 0..12 {
        away.step_tick(-1., false);
    }
    closed(&mut away);
    use_verb(&mut w, 6, 224);
    closed(&mut w);
    use_verb(&mut w, 6, 215);
    denied(&mut w, old[1], WICK);
    use_verb(&mut w, 6, 219);
    closed(&mut w);
    use_verb(&mut w, 6, 218);
    assert_eq!(quote(&w)[2], 6);
    w.hearth_damage(100);
    closed(&mut w);
}

#[test]
fn exact_headroom_and_wallet_boundaries_fail_closed() {
    let mut w = unified_home();
    use_verb(&mut w, 8, 134);
    // Isolate capacity edges. Only the checks below set artificial totals.
    w.roots.hearth.coins = MAX - 260;
    let exact = quote(&w);
    let coins = (i64::from(exact[17]) << 32) | i64::from(exact[16] as u32);
    assert_eq!(coins, MAX - 260);
    w.roots.hearth.coins += 1;
    let short = quote(&w);
    assert_eq!(short[20], 6);
    denied(&mut w, short[1], BRAN);
    w.roots.hearth.coins -= 1;
    use_verb(&mut w, PAGE, BRAN);
    assert_eq!(w.roots.hearth.coins, MAX);
    assert_eq!(quote(&w)[20], 6);
    w.inventory[4] = 8190;
    let short = quote(&w);
    assert_eq!(short[18], 4);
    denied(&mut w, short[1], WICK);
    w.inventory[4] = 8189;
    use_verb(&mut w, PAGE, WICK);
    reopen(&mut w);
    assert_eq!(w.inventory[4], 8192);
    assert_eq!(w.roots.hearth.coins, MAX - 69);
}
