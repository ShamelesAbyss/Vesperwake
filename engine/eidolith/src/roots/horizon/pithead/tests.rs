// SPDX-License-Identifier: Apache-2.0
use super::super::hike::*;
use crate::{materials::CanonicalMaterial, vesper_world::*};

mod anvil;
mod snare;

const STONE: usize = TILE_STONE as usize;
const HOIST: i32 = 1 << 7;

fn wait(w: &mut VesperWorld, ticks: i32) {
    for _ in 0..ticks {
        w.step_tick(0., false);
    }
}

fn grove(w: &mut VesperWorld, verb: i32) {
    let p = w.roots_frame(1);
    assert!(p[3..7].contains(&verb));
    assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
}

fn reach(seed: i64, gather_moss: bool) -> (VesperWorld, i32, i32) {
    let mut w = landing(seed);
    wait(&mut w, 30);
    let spawn = w.x.floor() as i32;
    let x = w.roots_frame(4)[21];
    for verb in 120..=123 {
        grove(&mut w, verb);
    }
    walk(&mut w, spawn + 4 * (x - spawn).signum());
    for _ in 0..w.roots_frame(1)[19] {
        grove(&mut w, 124);
        wait(&mut w, 15);
    }
    wait(&mut w, 30);
    grove(&mut w, 125);
    assert!(w.roots.timber >= 4);
    if gather_moss {
        let y = floor(&w);
        pick(&mut w, spawn + 3 * (x - spawn).signum(), y);
    }
    walk(&mut w, x);
    let lip = floor(&w);
    assert_eq!(&w.roots_frame(98)[17..19], &[0, 0]);
    assert_eq!(w.roots_frame(119)[19], lip);
    descend(&mut w, x, 7);
    let y = floor(&w);
    assert_eq!(&w.roots_frame(98)[17..19], &[x, y]);
    assert!(y > lip);
    assert_eq!(w.roots_frame(119)[2] & HOIST, 0);
    (w, x, y)
}

// Each operation is separately quoted and confirmed through the Build desk.
fn set(w: &mut VesperWorld, x: i32, y: i32, op: i32) {
    let p = w.roots_frame(112);
    let cell = (y - p[11]) * 25 + x - p[10];
    let rune = (op << 10) | cell;
    let sid = w.world_session_id;
    assert!(w.roots_command(sid, p[1] as u32, 278, rune));
    assert!(!w.roots_command(sid, p[1] as u32, 278, rune));
}

fn rig(w: &mut VesperWorld, x: i32, y: i32) {
    let (wood, stone) = (w.roots.timber, w.inventory[STONE]);
    let mut frame = w.roots_frame(119);
    for side in [-2, 2] {
        set(w, x + side, y - 1, 6);
        set(w, x + side, y - 2, 6);
        assert_eq!(w.roots_frame(119), frame);
        set(w, x + side, y - 3, 3);
    }
    frame[2] |= HOIST;
    assert_eq!(w.roots_frame(119), frame);
    assert_eq!((w.roots.timber, w.inventory[STONE]), (wood - 4, stone - 2));
}

fn held(w: &mut VesperWorld, x: i32, y: i32) -> i32 {
    wait(w, 1);
    w.work_mine(w.world_session_id, w.clock_ticks as u64, x, y)
}

fn cut(w: &mut VesperWorld, x: i32, y: i32, ticks: i32) {
    for n in 1..ticks {
        assert_eq!(held(w, x, y), MINE_WORKING, "step {n} at {x},{y}");
        let count = if matches!(ticks, 4 | 8) { 2 * n } else { n };
        let receipt = w.roots_frame(121);
        assert_eq!(&receipt[..5], &[0x4d49_4e31, x, y, STONE as i32, count]);
        assert_eq!(receipt[5], i32::from(matches!(ticks, 4 | 8)));
        assert_eq!(receipt, w.roots_frame(121));
    }
    assert_eq!(held(w, x, y), MINE_MINED);
    assert_eq!(w.tile(x, y), TILE_AIR);
    assert_eq!(w.roots_frame(121), [0; 28]);
}

#[test]
fn log_descend_build_and_work_both_walls_from_empty_landing() {
    for seed in [142, 12, 541, -905, -716092311] {
        let (mut w, x, y) = reach(seed, false);
        let stone = w.inventory[STONE];
        let wood = w.roots.timber;
        rig(&mut w, x, y);
        w = reopen(&w);
        walk(&mut w, x - 3);
        assert_eq!(floor(&w), y);
        assert_eq!(held(&mut w, x - 4, y - 1), MINE_INSUFFICIENT_TOOL);
        assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
        let mut dismantled = w.clone();
        set(&mut dismantled, x - 2, y - 1, 7);
        assert_eq!(dismantled.roots_frame(119)[2] & HOIST, 0);
        assert_eq!(dismantled.roots.timber, wood - 3);
        let mut dismantled = reopen(&dismantled);
        cut(&mut dismantled, x - 4, y - 1, 15);
        cut(&mut w, x - 4, y - 1, 8);
        assert_eq!(w.inventory, dismantled.inventory);
        assert_eq!((w.copper, dismantled.copper), (1, 1));
        cut(&mut w, x - 4, y - 2, 8);
        cut(&mut w, x - 5, y - 1, 8);
        w = reopen(&w);
        assert_eq!(w.copper, 3);
        assert_eq!(held(&mut w, x - 4, y - 1), MINE_REJECTED);
        walk(&mut w, x + 3);
        assert_eq!(floor(&w), y);
        assert_eq!(held(&mut w, x + 4, y - 1), MINE_INSUFFICIENT_TOOL);
        assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
        cut(&mut w, x + 4, y - 1, 8);
        assert_eq!((w.copper, w.iron), (0, 1));
        walk(&mut w, x);
        for dx in [2, -2] {
            set(&mut w, x + dx, y - 3, 8);
            assert_eq!(w.roots_frame(119)[2] & HOIST, 0);
            set(&mut w, x + dx, y - 2, 7);
            set(&mut w, x + dx, y - 1, 7);
        }
        w = reopen(&w);
        assert_eq!(w.roots.timber, wood);
        assert_eq!(w.inventory[STONE], stone + 4 - 3); // Four cuts, two tool recipes.
        assert_eq!((w.copper, w.iron), (0, 1));
    }
}

#[test]
fn wrong_post_cut_footing_and_interrupted_work_cannot_bank_bonus() {
    let (mut w, x, y) = reach(142, false);
    rig(&mut w, x, y);
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    let target = (x - 4, y - 1);
    let assisted =
        |w: &VesperWorld| w.pithead_assists(target.0, target.1, w.mineral_at(target.0, target.1));
    assert!(assisted(&w));
    assert!(!w.pithead_assists(x - 6, y - 1, CanonicalMaterial::CopperOre));
    // Negative control only. Geometry on its own never records an arrival.
    let mut unknown = w.clone();
    unknown.roots.discoveries &= !(HOIST as u32);
    assert!(!assisted(&unknown));
    assert_eq!(unknown.roots_frame(119)[2] & HOIST, 0);
    let mut missing = w.clone();
    pick(&mut missing, x + 2, y);
    assert!(!assisted(&missing));
    set(&mut missing, x + 2, y, 3);
    assert!(assisted(&missing));
    set(&mut missing, x - 2, y - 3, 8);
    set(&mut missing, x - 3, y - 3, 3);
    assert!(!assisted(&missing));
    w.step_tick(0., true);
    assert!(!assisted(&w));
    assert_eq!(
        w.work_mine(w.world_session_id, w.clock_ticks as u64, x - 4, y - 1),
        MINE_WORKING
    );
    assert_eq!(w.mining_progress, 1);
    assert_eq!(w.roots_frame(121)[5], 0);
    settle(&mut w);
    assert_eq!(held(&mut w, x - 4, y - 1), MINE_WORKING);
    assert_eq!(w.mining_progress, 2);
    assert_eq!(w.roots_frame(121)[5], 1);
    assert_eq!(
        w.work_mine(w.world_session_id, w.clock_ticks as u64, x - 4, y - 1),
        MINE_ALREADY_WORKED
    );
    assert_eq!(w.mining_progress, 2);
    set(&mut w, x + 2, y - 1, 7);
    assert_eq!(w.mining_progress, 0);
    assert_eq!(w.roots_frame(121), [0; 28]);
    cut(&mut w, x - 4, y - 1, 15);
    set(&mut w, x + 2, y - 1, 6);
    set(&mut w, x - 4, y - 1, 3);
    assert_eq!(w.mineral_at(x - 4, y - 1), CanonicalMaterial::Stone);
    cut(&mut w, x - 4, y - 1, 15);
    assert_eq!(w.copper, 1);
}

#[test]
fn mossbound_halves_work_after_tool_and_capacity_gates() {
    let (mut w, x, y) = reach(142, true);
    assert!(w.craft_mossbound_pick());
    rig(&mut w, x, y);
    w = reopen(&w);
    assert_eq!(held(&mut w, x - 4, y - 1), MINE_INSUFFICIENT_TOOL);
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    let mut full = w.clone();
    full.copper = MAX_EDITS as i32;
    assert_eq!(held(&mut full, x - 4, y - 1), MINE_STOCK_LIMIT);
    assert_eq!(full.mining_progress, 0);
    assert_eq!(w.inventory, full.inventory);
    let mut baseline = w.clone();
    set(&mut baseline, x + 2, y - 2, 7);
    cut(&mut baseline, x - 4, y - 1, 7);
    cut(&mut w, x - 4, y - 1, 4);
    assert_eq!(
        (w.copper, w.inventory),
        (baseline.copper, baseline.inventory)
    );
}

#[test]
fn restored_wall_cannot_pay_or_gain_hoist_speed_twice() {
    let (mut w, x, y) = reach(142, false);
    assert_eq!((x, y), (42, 17));
    rig(&mut w, x, y);
    w = reopen(&w);
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    cut(&mut w, x - 4, y - 1, 8);
    assert_eq!(w.copper, 1);
    walk(&mut w, x - 3);
    let stock = w.inventory[STONE];
    for _ in 0..2 {
        wait(&mut w, 1);
        build(&mut w, x - 4, y - 1, TILE_STONE);
        assert_eq!(w.inventory[STONE], stock - 1);
        assert_eq!(&w.encode_save()[42..46], &6u32.to_be_bytes());
        w = reopen(&w);
        assert_eq!(w.roots_frame(119)[2] & HOIST, HOIST);
        assert_eq!(w.mineral_at(x - 4, y - 1), CanonicalMaterial::Stone);
        cut(&mut w, x - 4, y - 1, 15);
        assert_eq!((w.copper, w.inventory[STONE]), (1, stock));
    }
}
