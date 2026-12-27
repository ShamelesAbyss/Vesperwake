// SPDX-License-Identifier: Apache-2.0
//! Walk the linked banks with paid lamps and a removable shade.
use super::{hike, VesperWorld, TILE_EARTH, TILE_LUMEN, TILE_MOSS};

const SUPPER: i32 = 1 << 3;
const BOTH: i32 = SUPPER | (1 << 8);

fn wait(w: &mut VesperWorld, n: i32) {
    for _ in 0..n {
        w.step_tick(0., false);
    }
}

// The same stop and obstacle jump thresholds as the Android expedition.
fn walk(w: &mut VesperWorld, x: i32) {
    let mut jump = false;
    for _ in 0..1500 {
        let last = w.x;
        let dx = f64::from(x) + 0.5 - last;
        if dx.abs() < 0.05 && w.is_grounded() {
            return;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), jump);
        jump = !jump && (last - w.x).abs() < 0.01;
    }
    panic!("seed {} could not walk to {x}", w.seed);
}

fn accept(w: &mut VesperWorld, page: i32, verb: i32) {
    let p = w.roots_frame(page);
    assert!(p[3..7].contains(&verb), "{verb} absent in {p:?}");
    assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
    assert!(!w.roots_use(w.world_session_id, p[1] as u32, verb));
}

fn check(w: &VesperWorld, posts: i32, paired: bool, guarded: bool) {
    let page = w.roots_frame(119);
    assert_eq!(page[2] & BOTH, posts);
    assert_eq!(page[27] & (1 << 9) != 0, paired);
    assert_eq!(w.prismway_guard(), guarded);
}

fn buy_supplies(w: &mut VesperWorld, bank: i32) {
    assert_eq!(w.inventory, [0; 6]);
    wait(w, 30);
    let spawn = w.x.floor() as i32;
    for v in 120..=123 {
        accept(w, 1, v);
    }
    walk(w, spawn + 4 * (bank - spawn).signum());
    for _ in 0..w.roots_frame(1)[19] {
        accept(w, 1, 124);
        wait(w, 15);
    }
    wait(w, 30);
    accept(w, 1, 125);
    walk(w, spawn);
    let timber = w.roots_frame(1)[8];
    for v in [163, 164, 164, 165] {
        accept(w, 3, v);
    }
    let bill = w.roots_frame(3);
    assert_eq!((bill[8], bill[11]), (timber - 1, 10));
    assert_eq!(w.inventory, [0, 0, 2, 0, 2, 0]);
    walk(w, bank);
}

// Both routes reach this state with one lamp still to install. One shade
// can interrupt the beam without touching either of the two paid sockets.
fn cross(mut w: VesperWorld, material: u8, tick: i64) {
    let sign = w.roots_frame(119);
    let (west, y, east) = (sign[10], sign[11], sign[20]);
    assert_eq!((east, sign[21]), (west + 10, y));
    assert_eq!(sign[22] & BOTH, 1 << 8);
    assert_eq!(sign[23] & BOTH, BOTH);
    assert_eq!(w.tile(west - 2, y - 4), TILE_LUMEN);
    assert_eq!(w.inventory[4], 1);
    check(&w, SUPPER, false, false);
    walk(&mut w, east);
    assert_eq!(w.clock_ticks, tick);
    assert_eq!(w.roots_frame(119)[24] & BOTH, BOTH);
    check(&w, SUPPER, false, false);
    hike::build(&mut w, east + 2, y - 4, TILE_LUMEN);
    assert_eq!(w.inventory[4], 0);
    check(&w, BOTH, true, true);
    let mut feet = hike::reopen(&w);
    check(&feet, BOTH, true, true);
    // A lit skyline outlives a jump, walking past the sign and standing
    // on the submerged fen floor. None is a protected stance.
    walk(&mut feet, east + 1);
    check(&feet, BOTH, true, false);
    walk(&mut feet, east);
    feet.step_tick(0., true);
    assert!(!feet.is_grounded());
    check(&feet, BOTH, true, false);
    hike::settle(&mut feet);
    check(&feet, BOTH, true, true);
    walk(&mut feet, west + 2);
    assert_eq!(hike::floor(&feet), y + 2);
    check(&feet, BOTH, true, false);
    walk(&mut feet, west);
    check(&feet, BOTH, true, true);
    hike::pick(&mut feet, west - 2, y - 4);
    check(&hike::reopen(&feet), 1 << 8, false, false);

    let before = w.inventory;
    wait(&mut w, 1);
    hike::build(&mut w, east - 1, y - 4, material);
    assert_eq!(
        w.inventory[material as usize],
        before[material as usize] - 1
    );
    check(&w, BOTH, false, false);
    let mut w = hike::reopen(&w);
    check(&w, BOTH, false, false);
    hike::pick(&mut w, east - 1, y - 4);
    assert_eq!(w.inventory, before);
    check(&w, BOTH, true, true);
    hike::pick(&mut w, east + 2, y - 4);
    let back = hike::reopen(&w);
    check(&back, SUPPER, false, false);
    assert_eq!(back.inventory[4], 1);
    assert_eq!(back.tile(west - 2, y - 4), TILE_LUMEN);
}

#[test]
fn both_approaches_earn_a_prismway_and_each_post_is_reclaimable() {
    for (seed, bank, arrival, linked) in [
        (-55, 15, 686, 788),
        (-52, -43, 843, 945),
        (30, 154, 743, 845),
        (-493865335, -100, 586, 688),
    ] {
        let mut w = hike::landing(seed);
        buy_supplies(&mut w, bank);
        assert_eq!(w.clock_ticks, arrival);
        let site = w.roots_frame(119);
        assert_eq!(site[10], bank);
        assert_ne!(site[24] & SUPPER, 0);
        check(&w, 0, false, false);
        hike::build(&mut w, bank - 2, site[11] - 4, TILE_LUMEN);
        cross(w, TILE_EARTH, linked);
    }
}

#[test]
fn lantern_supper_catches_pay_for_the_road_even_without_a_market_visit() {
    let mut w = hike::landing(29);
    assert_eq!(w.inventory, [0; 6]);
    wait(&mut w, 30);
    // Follow the bank west until the first sign comes into range.
    let mut bank = None;
    while w.clock_ticks < 3750 {
        let dx = bank.map_or(-1000., |x| f64::from(x) + 0.5 - w.x);
        if dx.abs() < 0.01 && w.is_grounded() {
            break;
        }
        w.step_tick(
            (dx / 0.11).clamp(-1., 1.),
            dx.abs() > 1.25 && w.is_grounded(),
        );
        if bank.is_none() {
            let p = w.roots_frame(119);
            if p[1] & SUPPER != 0 {
                bank = Some(p[10]);
            }
        }
    }
    assert_eq!((bank, w.clock_ticks), (Some(-288), 3054));
    check(&w, 0, false, false);
    for x in [-289, -290] {
        hike::pick(&mut w, x, 6);
    }
    for (delay, lit) in [(60, false), (30, true)] {
        let market = w.roots_frame(3);
        assert_eq!(market[27] & (1 << 25) != 0, lit);
        accept(&mut w, 3, 169);
        wait(&mut w, delay);
        accept(&mut w, 3, 170);
        assert_eq!(w.inventory[4], 1);
        if !lit {
            hike::build(&mut w, -290, 2, TILE_LUMEN);
        }
    }
    hike::pick(&mut w, -291, 6);
    assert_eq!(w.inventory, [0, 1, 0, 0, 1, 0]);
    cross(w, TILE_MOSS, 3249);
}
