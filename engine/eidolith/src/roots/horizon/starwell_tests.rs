// SPDX-License-Identifier: Apache-2.0
//! Reach the Net from a new Unified expedition. A real early shoal buys
//! the lamp. Measure regeneration by the first accepted fourth field cast.
use super::{hike, VesperWorld, TILE_LUMEN};

const NET: i32 = 1 << 4;

fn wait(w: &mut VesperWorld, n: i32) {
    for _ in 0..n {
        w.step_tick(0., false);
    }
}

fn walk(w: &mut VesperWorld, bank: i32) {
    for _ in 0..5000 {
        let dx = f64::from(bank) + 0.5 - w.x;
        if dx.abs() < 0.01 && w.is_grounded() {
            return;
        }
        w.step_tick(
            (dx / 0.11).clamp(-1., 1.),
            dx.abs() > 1.25 && w.is_grounded(),
        );
    }
    panic!(
        "seed {} blocked at {},{} heading to {bank}",
        w.seed, w.x, w.y
    );
}

fn approach(w: &mut VesperWorld, bank: i32) {
    wait(w, 30);
    assert_eq!(w.inventory, [0; 6]);
    assert_eq!(w.roots_frame(98)[1] & NET, 0);
    let bait = w.x.floor() as i32 - bank.signum();
    let row = hike::floor(w);
    if w.seed == 122 {
        // The Unified route crosses two cliffs. Keep the pick at spawn
        // for four blocks of earth and four moss, then jump-build upward.
        for x in (bait - 3..=bait).rev() {
            hike::pick(w, x, row);
            hike::pick(w, x, row + 1);
        }
        assert_eq!(w.inventory, [0, 4, 4, 0, 0, 0]);
        walk(w, 255);
        for height in [3, 1, -1, -3] {
            hike::climb(w, 255, height);
        }
        walk(w, 301);
        hike::climb(w, 301, 2);
        assert_eq!(w.inventory, [0, 3, 0, 0, 0, 0]);
    } else {
        hike::pick(w, bait, row);
        assert_eq!(w.inventory[1], 1);
    }
    walk(w, bank);
}

fn fish(w: &mut VesperWorld, verb: i32) {
    let p = w.roots_frame(3);
    assert_eq!((p[27] >> 17) & 3, 1);
    assert!(p[3..7].contains(&verb));
    assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
    assert!(!w.roots_use(w.world_session_id, p[1] as u32, verb));
}

fn recharge(w: &VesperWorld, lit: bool) {
    let mut w = hike::reopen(w);
    // A fresh hero can launch the 40-focus starter skill on successive
    // ticks. The first two intervals are already part of the recharge.
    let stock = w.inventory;
    let fourth = if lit { 20 } else { 40 };
    for tick in 0..=fourth {
        assert_eq!(w.starwell_active(), lit);
        assert_eq!(
            w.action_use(263, 0, -100),
            tick < 3 || tick == fourth,
            "seed {} recharge tick {tick}",
            w.seed
        );
        assert!(!w.action_use(263, 0, -100));
        w.step_tick(0., false);
    }
    assert_eq!(w.inventory, stock);
}

#[test]
fn earn_reclaim_and_relight_the_net_on_both_coasts() {
    for (seed, bank, arrival) in [
        (122, 384, 3225),
        (-33, -384, 547),
        (83, 384, 701),
        (-493865373, 384, 1117),
    ] {
        let mut w = hike::landing(seed);
        approach(&mut w, bank);
        assert_eq!(w.clock_ticks, arrival);
        let sign = w.roots_frame(119);
        assert_eq!(&sign[12..14], &[bank, 8]);
        assert_eq!(sign[23] & sign[24] & sign[26] & NET, NET);
        assert_eq!(sign[2] & NET, 0);
        assert!(!w.starwell_active());
        let socket = bank + if sign[22] & NET != 0 { 2 } else { -2 };
        let bait = w.inventory[1];
        fish(&mut w, 169);
        wait(&mut w, 120);
        fish(&mut w, 174);
        assert_eq!((w.inventory[1], w.inventory[4]), (bait - 1, 2));
        recharge(&w, false);

        let mut wrong = hike::reopen(&w);
        hike::build(&mut wrong, 2 * bank - socket, 4, TILE_LUMEN);
        assert_eq!(wrong.roots_frame(119)[2] & NET, 0);
        assert!(!hike::reopen(&wrong).starwell_active());

        hike::build(&mut w, socket, 4, TILE_LUMEN);
        assert_eq!(w.inventory[4], 1);
        assert_eq!(w.roots_frame(119)[2] & NET, NET);
        assert!(w.starwell_active());
        recharge(&w, true);
        // Spend one of the spare moss blocks from the longer climb.
        // Correct column and solid footing alone do not qualify a shelf.
        if seed == 122 {
            let mut shelf = hike::reopen(&w);
            hike::climb(&mut shelf, bank, 6);
            assert_eq!(shelf.roots_frame(119)[2] & NET, NET);
            recharge(&shelf, false);
        }
        let mut w = hike::reopen(&w);
        // Aim at the socket itself. Even a grounded hero loses the
        // special rate while a rope is attached to the lamp.
        assert!(w.action_use(259, (socket - bank) * 30, -98));
        assert!(!w.starwell_active());
        assert!(w.action_use(259, 0, 0));
        assert!(w.starwell_active());
        w.step_tick(0., true);
        assert!(!w.starwell_active());
        hike::settle(&mut w);
        assert!(w.starwell_active());
        walk(&mut w, bank - bank.signum());
        assert_eq!(w.roots_frame(119)[2] & NET, NET);
        recharge(&w, false);
        walk(&mut w, bank);
        assert!(w.starwell_active());

        hike::pick(&mut w, socket, 4);
        assert_eq!(w.inventory[4], 2);
        assert_eq!(w.roots_frame(119)[2] & NET, 0);
        recharge(&w, false);
        let mut w = hike::reopen(&w);
        wait(&mut w, 1);
        hike::build(&mut w, socket, 4, TILE_LUMEN);
        assert_eq!(w.inventory[4], 1);
        recharge(&w, true);
    }
}
