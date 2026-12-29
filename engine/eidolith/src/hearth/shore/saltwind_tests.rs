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

#[test]
fn minnow_extends_only_a_tended_cast_and_the_next_quote_tracks_the_tree() {
    for (seed, east, x, y) in [(12, 105, -331, -2), (13, 66, -295, -4)] {
        let mut w = bank(seed, east, x, y);
        let shore = w.catch_site().unwrap().0;
        let old = w.roots_frame(3);
        assert_eq!(old[27] & MINNOW, 0);
        let mut bare = w.clone();
        assert!(act(&mut bare, CAST));
        let ordinary = bare.roots.hearth.line.unwrap();

        let tree = w.shade_test_bank(shore);
        assert_eq!(w.roots_frame(3)[27] & MINNOW, MINNOW);
        assert!(!w.roots_use(w.world_session_id, old[1] as u32, CAST));
        assert!(act(&mut w, CAST));
        let line = w.roots.hearth.line.unwrap();
        assert!(line.shaded && !ordinary.shaded);
        assert_eq!(line.bite, ordinary.bite);
        assert_eq!(line.end, ordinary.end + 180);
        w.nick_test_tree(tree);
        let until = (ordinary.end - w.clock_ticks) as i32;
        walk(&mut w, 0., until);
        walk(&mut bare, 0., until);
        assert!(!act(&mut bare, ORDER));
        assert_eq!(w.roots_frame(3)[27] & MINNOW, MINNOW);
        walk(&mut w, 0., 179);
        let mut expired = w.clone();
        assert!(act(&mut w, ORDER));
        assert_eq!(w.roots.hearth.coins, 25);
        assert_eq!(w.inventory[TILE_MOSS as usize], 0);
        walk(&mut expired, 0., 1);
        assert!(!act(&mut expired, ORDER));
        assert_eq!(expired.inventory[TILE_MOSS as usize], 1);
        assert_eq!(expired.roots_frame(3)[27] & MINNOW, 0);
    }
}

#[test]
fn minnow_two_histories_from_one_bank_without_a_cabin_or_a_chime() {
    for (seed, steps, bank, tree_x, hits, moss) in [
        (13, 75, (-292, -4), -292, 6, -294),
        (54, 145, (46, 6), 44, 3, 45),
    ] {
        let key = WorldKey {
            id: [9; 16],
            seed,
            size: Size::Tiny,
        };
        let mut w = if seed == 13 {
            VesperWorld::begin_continental_versioned(key, COSMO_RIVER, 1).unwrap()
        } else {
            VesperWorld::begin_forged(key, 1, Default::default()).unwrap()
        };
        let grove = |w: &mut VesperWorld, verb| {
            let quote = w.roots_frame(1);
            assert!(quote[3..7].contains(&verb));
            assert!(w.roots_use(w.world_session_id, quote[1] as u32, verb));
        };
        walk(&mut w, 0., 30);
        assert_eq!(w.inventory, [0; 6]);
        for i in 1..=steps {
            w.step_tick(1., seed == 54 && i % 37 == 0);
        }
        walk(&mut w, 0., 12);

        assert_eq!(w.catch_site().unwrap().0, bank);
        for v in 120..=123 {
            grove(&mut w, v);
        }
        let tree = w.roots_frame(1);
        assert_eq!((tree[15], tree[16], tree[19]), (tree_x, bank.1, hits));
        for _ in 0..tree[19] {
            grove(&mut w, 124);
            walk(&mut w, 0., 15);
        }
        walk(&mut w, 0., 25);
        grove(&mut w, 125);
        let mut spare = reopen(&w);
        grove(&mut w, 126);
        for branch in [&mut w, &mut spare] {
            let sid = branch.world_session_id;
            assert_eq!(branch.work_mine(sid, 1, moss, bank.1), MINE_MINED);
            walk(branch, 0., 20);
            assert_eq!(branch.roots_frame(3)[27] & MINNOW, 0);
            walk(branch, 0., 3600);
            *branch = reopen(branch);
            assert_eq!(branch.catch_site().unwrap().0, bank);
            assert!(act(branch, CAST));
        }
        let line = w.roots.hearth.line.unwrap();
        let ordinary = spare.roots.hearth.line.unwrap();
        assert!(line.shaded && !ordinary.shaded);
        assert_eq!(line.bite, ordinary.bite);
        assert_eq!(line.end - ordinary.end, 180);
        let wait = (line.end - w.clock_ticks - 1) as i32;
        walk(&mut w, 0., wait);
        walk(&mut spare, 0., wait);
        assert!(!act(&mut spare, OIL));
        assert_eq!(spare.inventory[TILE_MOSS as usize], 1);
        let mut cancelled = reopen(&w);
        assert!(!act(&mut cancelled, OIL));
        assert_eq!(cancelled.inventory, spare.inventory);
        assert!(act(&mut w, OIL));
        assert!(!act(&mut w, OIL));
        let back = reopen(&w);
        assert_eq!(back.inventory[TILE_LUMEN as usize], 1);
        assert_eq!(back.inventory[TILE_MOSS as usize], 0);
        assert_eq!(back.wild_frame()[12], 0);
        assert_eq!(back.wild_frame()[22] & 1, 0);
        eprintln!(
            "MINNOW_ROUTE_PASS seed={seed} bank={bank:?} shade={} extra=180 moss=1,0 lamp=1",
            back.living_canopy(bank)
        );
    }
}
