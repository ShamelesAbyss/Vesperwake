// SPDX-License-Identifier: Apache-2.0
//! Walk both coasts of the Unified Atlas, pay at the submerged pearl beacon,
//! then ride the winch and haul at the registered bank. No inventory grants,
//! relocation, calendar edits or fabricated fishing lines.
use eidolith::{
    genesis::Size,
    vesper_world::{VesperWorld, MINE_MINED, MINE_WORKING, PLACE_READY, TILE_EARTH, TILE_LUMEN},
    worldforge::WorldKey,
};

const SALVAGE: i32 = 1 << 5;
const DREAD: i32 = 2 << 17;
const LATE: i32 = 1 << 19;
const DARK: i32 = 1 << 20;
const LIGHT: i32 = 1 << 26;

fn step(w: &mut VesperWorld, axis: f64, jump: bool) {
    let tick = w.clock_ticks;
    w.step_tick(axis, jump);
    assert_eq!(w.clock_ticks, tick + 1);
    assert!(!w.blocked(w.x, w.y));
}

fn walk(w: &mut VesperWorld, x: i32, jump: bool, limit: usize) {
    for _ in 0..limit {
        let dx = f64::from(x) + 0.5 - w.x;
        if dx.abs() < 0.01 && w.is_grounded() {
            return;
        }
        step(
            w,
            (dx / 0.11).clamp(-1., 1.),
            jump && dx.abs() > 1.25 && w.is_grounded(),
        );
    }
    panic!("seed {} stuck at {},{} approaching {x}", w.seed, w.x, w.y);
}

fn cut(w: &mut VesperWorld, x: i32, y: i32) {
    for _ in 0..64 {
        step(w, 0., false);
        match w.work_mine(w.world_session_id, w.clock_ticks as u64, x, y) {
            MINE_WORKING => (),
            MINE_MINED => return,
            result => panic!("pick refused {x},{y}: {result}"),
        }
    }
    panic!("unfinished cut {x},{y}");
}

fn reopen(w: &VesperWorld) -> VesperWorld {
    let bytes = w.encode_save();
    let next = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(next.encode_save(), bytes);
    assert_eq!((next.inventory, next.copper), (w.inventory, w.copper));
    assert_eq!(next.roots_frame(98), w.roots_frame(98));
    assert_eq!(next.roots_frame(119), w.roots_frame(119));
    next
}

fn approach(seed: i64, bank: i32) -> VesperWorld {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [35; 16],
    };
    let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
    assert_eq!(w.inventory, [0; 6]);
    for _ in 0..30 {
        step(&mut w, 0., false);
    }
    assert_eq!(w.roots_frame(98)[1] & SALVAGE, 0);
    let dig = w.x.floor() as i32 - bank.signum();
    let floor = (w.y + 0.72).round() as i32;
    cut(&mut w, dig, floor);
    cut(&mut w, dig, floor + 1);
    if seed == 117 {
        // Take off from the higher lip before the three-row wall. Two
        // blocks cut behind the player become stepping stones over the gap.
        walk(&mut w, 158, true, 2600);
        walk(&mut w, 164, true, 150);
        cut(&mut w, 163, -5);
        cut(&mut w, 162, -5);
        for x in [167, 170] {
            step(&mut w, 0., false);
            assert_eq!(
                w.place(w.world_session_id, w.clock_ticks as u64, x, -4, TILE_EARTH),
                PLACE_READY
            );
            walk(&mut w, x, true, 100);
        }
        walk(&mut w, 173, true, 80);
    }
    walk(&mut w, bank, true, 4000);
    assert_eq!(w.inventory, [0, 1, 1, 0, 0, 0]);
    let sign = w.roots_frame(119);
    assert_eq!(&sign[14..16], &[bank, 8]);
    assert_ne!(sign[24] & sign[26] & SALVAGE, 0);
    assert_eq!(sign[2] & SALVAGE, 0);
    assert_eq!(&w.roots_frame(98)[13..15], &sign[14..16]);
    assert_eq!(w.roots_frame(3)[27] & (LIGHT | DARK | DREAD), DARK | DREAD);
    w
}

fn use_sign(w: &mut VesperWorld, verb: i32) {
    let p = w.field_frame();
    assert_eq!((p[0], p[2]), (verb, 3));
    let (sid, rev) = (w.world_session_id, p[1] as u32);
    assert!(!w.trail_use(sid + 1, rev, verb));
    assert!(!w.trail_use(sid, rev ^ 1, verb));
    assert!(w.trail_use(sid, rev, verb));
    assert!(!w.trail_use(sid, rev, verb));
    assert!(!w.blocked(w.x, w.y));
}

fn return_to_bank(w: &mut VesperWorld, bank: i32) {
    let unpaid = w.field_frame();
    let beacon = unpaid[3];
    assert_eq!((unpaid[2], beacon), (3, bank + bank.signum() * 3));
    walk(w, beacon, true, 120);
    for _ in 0..240 {
        if w.field_frame()[0] != 71 {
            break;
        }
        step(w, 0., false);
    }
    let p = w.field_frame();
    assert_eq!((p[7], p[13]), (0, 1));
    assert!(!w.trail_use(w.world_session_id, p[1] as u32, 68));
    use_sign(w, 72);
    assert_eq!(w.inventory, [0, 1, 0, 0, 2, 0]);
    assert_eq!(w.tile(beacon - 1, p[5]), TILE_LUMEN);
    *w = reopen(w);
    assert_ne!(w.roots_frame(119)[2] & SALVAGE, 0);

    // An obstruction invalidates an otherwise live winch quote.
    let mut closed = reopen(w);
    let rev = closed.field_frame()[1] as u32;
    step(&mut closed, 0., false);
    assert_eq!(
        closed.place(
            closed.world_session_id,
            closed.clock_ticks as u64,
            beacon,
            p[4] - 3,
            TILE_LUMEN
        ),
        PLACE_READY
    );
    assert_eq!(closed.field_frame()[0], 74);
    assert!(!closed.trail_use(closed.world_session_id, rev, 68));

    use_sign(w, 68);
    walk(w, bank, false, 120);
    assert_eq!((w.y + 0.72).round() as i32, 8);
    assert_eq!(w.inventory, [0, 1, 0, 0, 2, 0]);
    assert_eq!(w.roots_frame(3)[27] & (LIGHT | DARK | DREAD), LIGHT | DREAD);
}

fn cast(w: &mut VesperWorld) -> u32 {
    let offer = w.roots_frame(3);
    let sid = w.world_session_id;
    let stock = w.inventory;
    assert!(offer[3..7].contains(&169));
    assert!(w.roots_use(sid, offer[1] as u32, 169));
    assert!(!w.roots_use(sid, offer[1] as u32, 169));
    for _ in 0..120 {
        if w.roots_frame(3)[27] & 1024 != 0 {
            break;
        }
        step(w, 0., false);
    }
    let early = w.roots_frame(3);
    assert_eq!(early[27] & (1024 | LATE), 1024);
    for _ in 0..149 {
        step(w, 0., false);
    }
    assert!(!w.roots_use(sid, early[1] as u32, 175));
    step(w, 0., false);
    let late = w.roots_frame(3);
    assert_ne!(late[27] & LATE, 0);
    assert!(!w.roots_use(sid, early[1] as u32, 175));
    assert_eq!(w.inventory, stock);
    late[1] as u32
}

#[test]
fn dive_light_return_and_salvage_on_both_coasts() {
    for (seed, bank, arrival, back, bite) in [
        (51, 384, 807, 919, 1129),
        (117, 384, 4091, 4252, 4462),
        (70, -384, 2791, 3045, 3255),
    ] {
        let mut w = approach(seed, bank);
        assert_eq!(w.clock_ticks, arrival);
        let mut dark = reopen(&w);
        let rev = cast(&mut dark);
        assert!(!dark.roots_use(dark.world_session_id, rev, 175));
        assert_eq!(dark.inventory, w.inventory);
        return_to_bank(&mut w, bank);
        assert_eq!(w.clock_ticks, back);

        // The adjacent dry stance still reaches deep water but pays full fare.
        let mut neighbor = reopen(&w);
        walk(&mut neighbor, bank - bank.signum(), false, 24);
        assert_eq!(neighbor.roots_frame(3)[27] & (LIGHT | DREAD), DREAD);
        let full = cast(&mut neighbor);
        assert!(neighbor.roots_use(neighbor.world_session_id, full, 175));
        assert_eq!(
            (neighbor.inventory, neighbor.copper),
            ([0, 0, 0, 0, 1, 0], 1)
        );

        let rev = cast(&mut w);
        assert_eq!(w.clock_ticks, bite);
        let mut missed = reopen(&w);
        assert!(!missed.roots_use(missed.world_session_id, rev, 175));
        assert_eq!(missed.inventory, w.inventory);
        assert!(w.roots_frame(3)[3..7].contains(&175));
        assert!(w.roots_use(w.world_session_id, rev, 175));
        assert!(!w.roots_use(w.world_session_id, rev, 175));
        let next = reopen(&w);
        assert_eq!((next.inventory, next.copper), ([0, 0, 0, 0, 2, 0], 1));
        assert_ne!(next.roots_frame(3)[27] & LIGHT, 0);
        assert!(!next.roots_frame(3)[3..7].contains(&169));
    }
}

#[test]
fn reclaiming_the_light_during_a_late_bite_invalidates_the_discount() {
    // A shallower east-facing wreck puts the socket within pick reach
    // from the dry lip. The player can work without leaving the cast.
    let mut w = approach(5, 384);
    return_to_bank(&mut w, 384);
    let socket = w.field_frame();
    let discount = cast(&mut w);
    cut(&mut w, socket[3] - 1, socket[5]);
    let fresh = w.roots_frame(3);
    assert_eq!(w.roots_frame(119)[2] & SALVAGE, 0);
    assert_eq!(fresh[27] & (LIGHT | LATE), LATE);
    assert_ne!(fresh[1] as u32, discount);
    assert!(!w.roots_use(w.world_session_id, discount, 175));
    assert_eq!((w.inventory, w.copper), ([0, 1, 0, 0, 3, 0], 0));
    assert!(w.roots_use(w.world_session_id, fresh[1] as u32, 175));
    let cold = reopen(&w);
    assert_eq!((cold.inventory, cold.copper), ([0, 0, 0, 0, 2, 0], 1));
    assert_eq!(cold.roots_frame(3)[27] & LIGHT, 0);
}
