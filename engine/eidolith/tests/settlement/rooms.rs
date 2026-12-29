// SPDX-License-Identifier: Apache-2.0
//! A second, freely built shop west of the original cabin. No material,
// money, panel or action is injected into this expedition.
use super::*;
use eidolith::vesper_world::{MINE_MINED, MINE_WORKING, PLACE_READY, TILE_EARTH, TILE_LUMEN};

fn walk(w: &mut VesperWorld, x: i32) {
    for _ in 0..150 {
        let dx = f64::from(x) + 0.5 - w.x;
        if dx.abs() < 0.01 && w.is_grounded() {
            return;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), false);
    }
    panic!("Could not walk to {x} from {},{}", w.x, w.y);
}

fn set(w: &mut VesperWorld, x: i32, y: i32, tile: u8) {
    wait(w, 1);
    assert_eq!(
        w.place(w.world_session_id, w.clock_ticks as u64, x, y, tile),
        PLACE_READY,
        "{x},{y} from {},{} {:?}",
        w.x,
        w.y,
        w.inventory
    );
}

fn lift(w: &mut VesperWorld, x: i32, y: i32) {
    for _ in 0..30 {
        wait(w, 1);
        match w.work_mine(w.world_session_id, w.clock_ticks as u64, x, y) {
            MINE_MINED => return,
            MINE_WORKING => (),
            n => panic!("cannot recover {x},{y}: {n}"),
        }
    }
    panic!("timed out at {x},{y}");
}

fn annex() -> VesperWorld {
    let mut w = build_home();
    let home = w.roots_frame(111);
    assert_eq!(home[1], 2);
    use_verb(&mut w, 3, 163);
    use_verb(&mut w, 3, 164);
    for _ in 0..7 {
        use_verb(&mut w, 3, 165);
    }
    for u in (232..=235).rev() {
        walk(&mut w, u);
        use_verb(&mut w, 6, 216);
    }
    // Temporary scaffold. The same individual rear panel command
    // now hangs four upper fittings and the over-door transom.
    walk(&mut w, 231);
    for u in 232..=235 {
        set(&mut w, u, -21, TILE_EARTH);
    }
    w.step_tick(1., true);
    walk(&mut w, 232);
    set(&mut w, 236, -21, TILE_EARTH);
    for u in 232..=236 {
        walk(&mut w, u);
        assert_eq!(w.roots_frame(6)[16], -21);
        use_verb(&mut w, 6, 216);
    }
    walk(&mut w, 234);
    for u in [232, 233, 235, 236, 234] {
        lift(&mut w, u, -21);
    }
    wait(&mut w, 20);
    assert_eq!(w.roots_frame(6)[16], -20);
    // Solid west wall and open east doorway. Leave a taller
    // clerestory over the centre two bays for a hanging lamp.
    for y in -24..=-21 {
        set(&mut w, 231, y, TILE_EARTH);
    }
    for (x, y) in [
        (232, -24),
        (232, -25),
        (233, -25),
        (234, -25),
        (235, -25),
        (235, -24),
        (235, -23),
        (236, -23),
    ] {
        set(&mut w, x, y, TILE_EARTH);
    }
    let dark = w.roots_frame(111);
    assert_eq!(dark[..10], [0x524f4d31, 0, 16, 0, 4, 13, 4, 4, 1, 0]);
    assert_eq!(w.roots_frame(110), [0; 28]);
    set(&mut w, 233, -24, TILE_LUMEN);
    w
}

#[test]
fn custom_rooms_share_paid_services_but_not_inventory_or_respawn_anchors() {
    let mut w = annex();
    let saved = w.encode_save();
    let occupied = w.roots_frame(111);
    assert_eq!(
        occupied[..12],
        [0x524f4d31, 1, 0, 7, 4, 13, 4, 4, 1, 1, 234, -20]
    );
    assert_eq!(occupied[12..], [0; 16]);
    let market = w.roots_frame(3);
    let quote = w.roots_frame(110);
    assert_eq!(market[19..21], [234, -20]);
    assert_eq!(market[27] >> 22, 4);
    assert_eq!(quote[2..6], [4, 275, 0, 277]);
    assert_eq!(w.roots_frame(6)[17..20], [2, 238, -20]);
    assert_eq!(w.roots_frame(8)[3..7], [0; 4]);
    assert_eq!(w.encode_save(), saved);
    reopen(&mut w);
    assert_eq!(w.roots_frame(111), occupied);
    // The owner can remove the last lamp while a quote is open.
    let stale_market = w.roots_frame(3);
    let stale_order = w.roots_frame(110);
    lift(&mut w, 233, -24);
    assert_eq!(w.roots_frame(111)[2], 16);
    let dark = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, stale_market[1] as u32, 163));
    assert!(!w.roots_use(w.world_session_id, stale_order[1] as u32, 277));
    assert_eq!(dark, w.encode_save());
    assert_eq!(w.roots_frame(110), [0; 28]);
    set(&mut w, 233, -24, TILE_LUMEN);
    let moved = w.roots_frame(110);
    walk(&mut w, 232);
    assert!(!w.roots_use(w.world_session_id, moved[1] as u32, 277));
    let offer = w.roots_frame(110);
    use_verb(&mut w, 110, 277);
    assert!(!w.roots_use(w.world_session_id, offer[1] as u32, 277));
    let paid = w.roots_frame(110);
    assert_eq!(paid[8..10], [2, 1]);
    assert_eq!(paid[16], offer[16] + offer[15]);
    assert_eq!(paid[12], offer[12]);
    use_verb(&mut w, 3, 163);
    let sales = w.roots_frame(3);
    assert_eq!((sales[8], sales[11]), (1, paid[16] + 120));
    walk(&mut w, 236);
    assert_eq!(w.roots_frame(111)[2], 1);
    assert_eq!(w.roots_frame(110), [0; 28]);
    walk(&mut w, 238);
    reopen(&mut w);
    assert_eq!(w.roots_frame(111)[1..5], [2, 0, 0, 0]);
    assert_eq!(w.roots_frame(8)[9], 0);
    assert_eq!(w.roots_frame(6)[17..20], [1, 238, -20]);
    assert_eq!(w.roots_frame(3)[11], sales[11]);
    walk(&mut w, 234);
    assert_eq!(w.roots_frame(111), occupied);
    // Taking both paid panels refunds exactly two boards and closes
    // this room without touching the neighbouring home or its stock.
    use_verb(&mut w, 6, 217);
    assert_eq!(w.roots_frame(111)[2], 4);
    assert_eq!(w.roots_frame(6)[8], 3);
    assert_eq!(w.roots_frame(110), [0; 28]);
    reopen(&mut w);
    assert_eq!(w.roots_frame(111)[2], 4);
    assert_eq!(w.roots_frame(3)[26], market[26]);
}

#[test]
fn bower_care_at_a_freeform_stall() {
    let mut w = annex();
    walk(&mut w, 238);
    use_verb(&mut w, 1, 126);
    walk(&mut w, 234);
    assert_eq!(w.roots_frame(110)[14], 12);
    wait(&mut w, 5450);
    reopen(&mut w);
    let offer = w.roots_frame(110);
    assert_eq!((offer[2], offer[14], offer[21]), (4, 0, 6));
    walk(&mut w, 232);
    assert_eq!(w.roots_frame(110)[21], 8);
    lift(&mut w, 233, -24);
    assert_eq!(w.roots_frame(110), [0; 28]);
    walk(&mut w, 238);
    assert_eq!(w.roots_frame(110)[21], 0);
    use_verb(&mut w, 8, 134);
    assert_eq!(w.roots_frame(110)[21], 2);
}
