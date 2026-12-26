// SPDX-License-Identifier: Apache-2.0
//! Fresh-slot Glasswick itineraries. No ore scans, grants or coordinate setters.
use eidolith::{genesis::Size, vesper_world::VesperWorld, worldforge::WorldKey};

fn wait(w: &mut VesperWorld, n: usize) {
    for _ in 0..n {
        w.step_tick(0., false);
    }
}

fn walk(w: &mut VesperWorld, col: i32) {
    for _ in 0..240 {
        let dx = col as f64 + 0.5 - w.x;
        if dx.abs() < 0.04 && w.is_grounded() {
            return;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), false);
    }
    panic!("{} blocked en route to {col} at {},{}", w.seed, w.x, w.y);
}

fn accept(w: &mut VesperWorld, page: i32, v: i32) {
    let p = w.roots_frame(page);
    assert!(
        p[3..7].contains(&v),
        "{} at {},{} missing action {v} on {page} in {p:?}",
        w.seed,
        w.x,
        w.y
    );
    assert!(w.roots_use(w.world_session_id, p[1] as u32, v));
}

fn reopen(w: &mut VesperWorld) {
    let save = w.encode_save();
    *w = VesperWorld::decode_save(&save, w.world_session_id + 1).unwrap();
    assert_eq!(w.encode_save(), save);
    wait(w, 10);
}

fn begin(seed: i64, version: u16) -> VesperWorld {
    let mut w = VesperWorld::begin_continental_versioned(
        WorldKey {
            seed,
            id: [58; 16],
            size: Size::Tiny,
        },
        version,
        1,
    )
    .unwrap();
    assert_eq!(w.inventory, [0; 6]);
    wait(&mut w, 30);
    for v in 120..=123 {
        accept(&mut w, 1, v)
    }
    let spawn = w.x.floor() as i32;
    let tree = w.roots_frame(1);
    if !tree[3..7].contains(&124) {
        walk(&mut w, spawn + tree[26] - tree[26].signum());
    }
    for _ in 0..w.roots_frame(1)[19] {
        accept(&mut w, 1, 124);
        wait(&mut w, 15);
    }
    wait(&mut w, 28);
    accept(&mut w, 1, 125);
    walk(&mut w, spawn);
    accept(&mut w, 3, 163);
    for _ in 0..8 {
        accept(&mut w, 3, 165)
    }
    w
}

fn outing(seed: i64, version: u16, home: i32, shaft: i32, expected_cut: (i32, i32)) {
    let mut w = begin(seed, version);
    let spawn = w.x.floor() as i32;
    let home = spawn + home;
    walk(&mut w, home);
    for v in [215, 218] {
        accept(&mut w, 6, v)
    }
    accept(&mut w, 8, 132);
    assert_eq!(w.roots_frame(3)[27] >> 22, 1);
    walk(&mut w, spawn + shaft);
    let surface = w.roots_frame(6)[16];
    for _ in 0..19 {
        let p = w.roots_frame(2);
        if p[9] != 0 {
            break;
        }
        accept(&mut w, 2, 144);
        wait(&mut w, 22);
    }
    let dig = w.roots_frame(2);
    let depth = w.roots_frame(6)[16] - surface;
    eprintln!(
        "{seed} V{version} shaft at {}, depth {depth}, yield {} inventory {:?}",
        spawn + shaft,
        dig[9],
        w.inventory
    );
    assert!(dig[9].abs() >= 2 && dig[10] == 0, "{seed} received {dig:?}");
    assert_eq!((depth, dig[9]), expected_cut);
    let verb = if dig[9] < 0 { 155 } else { 156 };
    let face = (spawn + shaft + dig[9].signum(), surface + depth - 1);
    assert_eq!(w.tile(face.0, face.1), 3);
    let inventory = w.inventory;
    let sid = w.world_session_id;
    reopen(&mut w);
    assert!(!w.roots_use(sid, dig[1] as u32, verb));
    let fresh = w.roots_frame(2);
    let other = if verb == 155 { 156 } else { 155 };
    assert!(!w.roots_use(w.world_session_id, fresh[1] as u32, other));
    accept(&mut w, 2, verb);
    let after = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, fresh[1] as u32, verb));
    assert_eq!(w.encode_save(), after);
    reopen(&mut w);
    assert_eq!(w.tile(face.0, face.1), 0);
    let mut expected = inventory;
    expected[1] -= 1;
    expected[4] += dig[9].abs();
    assert_eq!(w.inventory, expected);
    for _ in 0..depth {
        accept(&mut w, 2, 153);
        wait(&mut w, 4);
    }
    walk(&mut w, home);
    let offer = w.roots_frame(3);
    assert_eq!(offer[27] >> 22, 1);
    accept(&mut w, 8, 133);
    assert!(!w.roots_use(w.world_session_id, offer[1] as u32, 176));
    assert!(!w.roots_frame(3)[3..7].contains(&176));
    accept(&mut w, 8, 132);
    let offer = w.roots_frame(3);
    accept(&mut w, 3, 176);
    let done = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, offer[1] as u32, 176));
    assert_eq!(w.encode_save(), done);
    reopen(&mut w);
    assert_eq!(w.roots_frame(3)[11], offer[11] + 44);
    assert_eq!(w.inventory[4], expected[4] - 2);
    if dig[9].abs() >= 3 {
        // A single order leaves enough for a Glow Knot at a rich contact.
        walk(&mut w, spawn);
        accept(&mut w, 2, 144);
        wait(&mut w, 22);
        accept(&mut w, 2, 153);
        wait(&mut w, 4);
        let list = w.roots_frame(7);
        assert!(w.roots_use(w.world_session_id, list[1] as u32, 240));
        accept(&mut w, 5, 212);
        accept(&mut w, 5, 213);
        reopen(&mut w);
        assert_eq!(w.roots_frame(5)[10], 11);
    }
    eprintln!(
        "{seed} home {home}, final inventory {:?} coins {}",
        w.inventory,
        w.roots_frame(3)[11]
    );
}
#[test]
fn glasswick_contacts_feed_the_home_stall() {
    outing(1963716225, 4, -2, -5, (13, -3));
    outing(2047400137, 5, -2, 3, (7, -2));
    outing(12, 5, -2, 2, (8, 3));
}

#[test]
fn unified_holdout() {
    outing(139801, 5, -2, 3, (5, 2));
}

#[test]
fn a_visible_contact_without_moss_is_never_a_free_cut() {
    let mut w = begin(12, 5);
    let shaft = w.x.floor() as i32 - 6;
    walk(&mut w, shaft);
    for _ in 0..6 {
        accept(&mut w, 2, 144);
        wait(&mut w, 22);
    }
    let p = w.roots_frame(2);
    assert_eq!((p[9], p[10]), (-3, 1));
    assert!(!p[3..7].contains(&155));
    let prior = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, p[1] as u32, 155));
    assert_eq!(w.encode_save(), prior);
}

#[test]
fn wick_returns_two_lamps_to_the_bank_without_a_buyback_profit() {
    let mut w = begin(12, 5);
    let home = w.x.floor() as i32 - 2;
    walk(&mut w, home);
    for v in [215, 218] {
        accept(&mut w, 6, v)
    }
    accept(&mut w, 8, 132);
    accept(&mut w, 3, 163);
    let before = w.roots_frame(3);
    accept(&mut w, 3, 164);
    assert!(!w.roots_frame(3)[3..7].contains(&176));
    accept(&mut w, 3, 164);
    assert_eq!(w.roots_frame(3)[26], before[26] - 2);
    accept(&mut w, 3, 176);
    reopen(&mut w);
    let after = w.roots_frame(3);
    assert_eq!(
        (after[26], after[11], w.inventory[4]),
        (before[26], before[11] - 6, 0)
    );
}

#[test]
fn rain_kiln_turns_saved_excavation_into_more_glass() {
    let mut w = begin(2047400137, 5);
    let x = w.x.floor() as i32 + 3;
    walk(&mut w, x);
    for _ in 0..7 {
        accept(&mut w, 2, 144);
        wait(&mut w, 22);
    }
    let fire = if w.roots_frame(2)[9] < 0 { 155 } else { 156 };
    accept(&mut w, 2, fire);
    for _ in 0..7 {
        accept(&mut w, 2, 153);
        wait(&mut w, 4);
    }
    accept(&mut w, 2, 154);
    reopen(&mut w);
    let dry = w.roots_frame(2);
    assert_eq!((dry[9], dry[10]), (-5, 7));
    let mut ice = w.clone();
    // Fork the same dry save. Cut moss from the east lip and fletch six tips.
    for _ in 0..150 {
        ice.step_tick(0., false);
        ice.work_mine(
            ice.world_session_id,
            ice.clock_ticks as u64,
            x + 1,
            ice.surface(x + 1),
        );
        if ice.inventory[1] > 0 {
            break;
        }
    }
    assert_eq!(ice.inventory[1], 1);
    for action in [211, 212, 213, 211, 211, 212] {
        accept(&mut ice, 5, action);
    }
    let kit = ice.roots_frame(5);
    assert_eq!((kit[19], kit[21], kit[22]), (6, 2, 4));
    let furnace = ice.roots_frame(2);
    assert_eq!(furnace[10], 6);
    let glass = ice.inventory[4];
    accept(&mut ice, 2, 158);
    assert!(!ice.roots_use(ice.world_session_id, furnace[1] as u32, 158));
    reopen(&mut ice);
    assert_eq!(ice.roots_frame(5)[19], 5);
    assert_eq!(ice.inventory[4], glass + 1);
    assert_eq!(ice.inventory[3], 0);
    assert_eq!(ice.roots_frame(2)[8], furnace[8] - 1);
    // On the unmodified route, verify rain alone will work after the weather turns.
    let stock = w.inventory;
    let before = w.encode_save();
    for v in [157, 158] {
        assert!(!w.roots_use(w.world_session_id, dry[1] as u32, v));
    }
    assert_eq!(before, w.encode_save());
    for _ in 0..8 {
        wait(&mut w, 1800);
        if w.roots_frame(2)[3..7].contains(&157) {
            break;
        }
    }
    let rain = w.roots_frame(2);
    assert!(rain[3..7].contains(&157));
    assert!(!w.roots_use(w.world_session_id, dry[1] as u32, 157));
    assert!(!w.roots_use(w.world_session_id - 1, rain[1] as u32, 157));
    assert_eq!(stock, w.inventory);
    accept(&mut w, 2, 157);
    let after = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, rain[1] as u32, 157));
    assert_eq!(after, w.encode_save());
    reopen(&mut w);
    assert_eq!(w.inventory[3], stock[3] - 2);
    assert_eq!(w.inventory[4], stock[4] + 1);
    assert_eq!(w.roots_frame(2)[8], rain[8] - 1);
}
