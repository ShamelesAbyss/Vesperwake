// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::{
    genesis::Size,
    vesper_world::{MINE_MINED, PLACE_READY},
    worldforge::WorldKey,
};

fn act(w: &mut VesperWorld, verb: i32) -> bool {
    w.roots_use(w.world_session_id, w.roots_frame(3)[1] as u32, verb)
}

fn walk(w: &mut VesperWorld, axis: f64, ticks: i32) {
    for _ in 0..ticks {
        w.step_tick(axis, false);
    }
}

// Same C4 shores as the Nightfall expedition, without the axe or logs.
fn bank(seed: i64, east: i32, x: i32, y: i32) -> VesperWorld {
    let key = WorldKey {
        id: [9; 16],
        seed,
        size: Size::Tiny,
    };
    let mut w = VesperWorld::begin_continental_versioned(key, COSMO_RIVER, 1).unwrap();
    walk(&mut w, 0., 30);
    assert_eq!(w.inventory, [0; 6]);
    assert_eq!(w.roots_frame(3)[11..13], [0, 0]);
    walk(&mut w, 1., east);
    walk(&mut w, 0., 12);
    assert!(!act(&mut w, CAST));
    assert_eq!(w.work_mine(1, 1, x, y), MINE_MINED);
    walk(&mut w, 0., 20);
    assert_eq!(w.inventory, [0, 1, 0, 0, 0, 0]);
    assert_eq!(w.roots_frame(3)[8], 0);
    w
}

fn bite(w: &mut VesperWorld) -> u32 {
    assert!(act(w, CAST));
    let ticks = w.roots.hearth.line.unwrap().bite - w.clock_ticks;
    walk(w, 0., ticks as i32 - 1);
    assert!(!act(w, ORDER));
    assert_eq!(w.roots_frame(113)[24], 125);
    walk(w, 0., 1);
    let market = w.roots_frame(3);
    let prices = w.roots_frame(113);
    assert!(market[3..7].contains(&ORDER));
    assert_eq!(market[..3], prices[..3]);
    assert_eq!(prices[24], 25);
    market[1] as u32
}

fn reopen(w: &VesperWorld) -> VesperWorld {
    let bytes = w.encode_save();
    let next = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(next.encode_save(), bytes);
    next
}

#[test]
fn fish_from_empty_hands_and_buy_building_materials_without_a_hunt() {
    for (seed, east, x, y) in [(12, 105, -331, -2), (13, 66, -295, -4)] {
        let mut w = bank(seed, east, x, y);
        let start = w.wild_frame()[12];
        let quote = bite(&mut w);
        assert_eq!(w.roots_frame(3)[3..5], [OIL, ORDER]);
        let mut cold = reopen(&w);
        assert!(!cold.roots_use(cold.world_session_id, quote, ORDER));
        assert!(!act(&mut cold, ORDER));
        assert_eq!(cold.inventory, w.inventory);
        let mut missed = w.clone();
        walk(&mut missed, 0., BITE_WINDOW as i32);
        assert!(!missed.roots_use(1, quote, ORDER));
        assert!(!act(&mut missed, ORDER));
        assert_eq!(missed.inventory, w.inventory);
        let mut oil = w.clone();
        assert!(act(&mut oil, OIL));
        assert!(!act(&mut oil, ORDER));
        assert_eq!(oil.inventory, [0, 0, 0, 0, 1, 0]);
        assert_eq!(oil.roots_frame(3)[11], 0);
        assert!(!w.roots_use(2, quote, ORDER));
        assert!(w.roots_use(1, quote, ORDER));
        assert!(!w.roots_use(1, quote, ORDER));
        assert!(!act(&mut w, OIL));
        assert_eq!(w.inventory, [0; 6]);
        let mut paid = reopen(&w);
        assert_eq!(paid.roots_frame(3)[7..9], [100, 0]);
        assert_eq!(paid.roots_frame(3)[11..13], [25, 0]);
        walk(&mut paid, -1., east);
        walk(&mut paid, 0., 12);
        assert!(act(&mut paid, SOIL));
        let built = reopen(&paid);
        assert_eq!(built.inventory, [0, 0, 2, 0, 0, 0]);
        assert_eq!(built.roots_frame(3)[11..13], [15, 0]);
        assert_eq!(built.roots_frame(1)[23..26], [0; 3]);
        assert_eq!(built.wild_frame()[12], start);
    }
}

#[test]
fn a_shelf_under_the_float_does_not_make_the_ocean_an_inland_market() {
    for (seed, sea) in [(122, AURORA), (117, DREAD)] {
        let key = WorldKey {
            id: [9; 16],
            seed,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_continental_versioned(key, COSMO_RIVER, 1).unwrap();
        walk(&mut w, 0., 30);
        walk(&mut w, 1., 118);
        walk(&mut w, 0., 12);
        w.inventory[TILE_MOSS as usize] = 2;
        assert_eq!(w.roots_frame(3)[27] & (AURORA | DREAD), sea);
        assert!(act(&mut w, CAST));
        let (x, y) = w.roots.hearth.line.unwrap().float;
        let mut shallow = w.clone();
        assert_eq!(shallow.place(1, 1, x, y + 1, TILE_MOSS), PLACE_READY);
        assert_eq!(shallow.roots_frame(3)[27] & (AURORA | DREAD), 0);
        for water in [&mut w, &mut shallow] {
            walk(water, 0., 121);
            let before = water.inventory;
            assert!(!act(water, ORDER));
            assert_eq!(water.inventory, before);
            assert!(act(water, OIL));
        }
    }
}

#[test]
fn timber_or_life_changes_requote_the_same_live_bite() {
    let mut w = bank(12, 105, -331, -2);
    let fresh = bite(&mut w);
    // Change only the price input, without an unrelated serial increment.
    w.roots.timber = 1;
    assert!(!w.roots_use(1, fresh, ORDER));
    let cooked = w.roots_frame(113);
    assert_eq!(cooked[24], 125);
    assert!(w.roots_frame(3)[3..7].contains(&ORDER));
    let mut sale = w.clone();
    assert!(sale.roots_use(1, cooked[1] as u32, ORDER));
    assert_eq!((sale.roots.timber, sale.roots.hearth.coins), (0, 125));
    w.hearth_damage(65);
    assert!(!w.roots_use(1, cooked[1] as u32, ORDER));
    assert!(!act(&mut w, ORDER));
    let mut supper = w.clone();
    assert!(act(&mut supper, SUPPER));
    assert_eq!((supper.roots.hearth.hp, supper.roots.timber), (95, 0));
    w.roots.timber = 0;
    assert!(!w.roots_use(1, fresh, ORDER));
    assert!(!act(&mut w, SUPPER));
    assert!(act(&mut w, ORDER));
    assert_eq!((w.roots.hearth.hp, w.roots.hearth.coins), (35, 25));
    assert_eq!(w.inventory, [0; 6]);
}

#[test]
fn fresh_order_requires_exact_purse_capacity_even_with_no_oil_space() {
    let mut w = bank(12, 105, -331, -2);
    w.inventory[TILE_LUMEN as usize] = SLOT;
    w.roots.hearth.coins = MAX_COINS - 24;
    assert!(!act(&mut w, CAST));
    w.roots.hearth.coins -= 1;
    let rev = bite(&mut w);
    w.roots.hearth.coins += 1;
    assert!(!w.roots_use(1, rev, ORDER));
    assert!(!act(&mut w, ORDER));
    assert_eq!(w.inventory[TILE_MOSS as usize], 1);
    w.roots.hearth.coins -= 1;
    assert!(act(&mut w, ORDER));
    let cold = reopen(&w);
    assert_eq!(cold.roots.hearth.coins, MAX_COINS);
    assert_eq!(cold.inventory[TILE_MOSS as usize], 0);
    assert_eq!(cold.inventory[TILE_LUMEN as usize], SLOT);
}
