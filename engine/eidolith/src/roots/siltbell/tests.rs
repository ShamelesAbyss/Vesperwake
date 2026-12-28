// SPDX-License-Identifier: Apache-2.0
use super::super::horizon::hike::*;
use super::*;
use crate::vesper_world::{RECIPE_FLINT_KNIFE, RECIPE_PRESS_STONE};

mod wellrise;

fn bank(seed: i64, foot: i32, floor_y: i32) -> VesperWorld {
    let mut w = landing(seed);
    for _ in 0..30 {
        w.step_tick(0., false);
    }
    dig_bank(w, foot, floor_y)
}

fn dig_bank(mut w: VesperWorld, foot: i32, floor_y: i32) -> VesperWorld {
    walk(&mut w, foot);
    while floor(&w) < floor_y {
        let y = floor(&w);
        pick(&mut w, foot, y);
        settle(&mut w);
    }
    assert_eq!(floor(&w), floor_y);
    assert_eq!(w.flint, 0);
    w
}

fn line(w: &mut VesperWorld, x: i32, y: i32, side: i32) {
    let cup = x + side;
    let page = |w: &VesperWorld| w.roots_frame(126);
    assert_eq!(&page(w)[..7], &[SIL, x, y, 0, side, cup, y]);
    pick(w, cup, y);
    assert_eq!(&page(w)[..7], &[SIL, x, y, 1, side, cup, y + 1]);
    if page(w)[11] != 0 {
        for _ in 0..3 {
            w.step_tick(-f64::from(side), false);
        }
        assert_eq!(page(w)[11], 0);
    }
    pick(w, cup, y + 1);
    assert_eq!(&page(w)[..7], &[SIL, x, y, 2, side, cup, y + 1]);
    if w.inventory[3] == 0 {
        assert!(w.craft(RECIPE_PRESS_STONE, 1));
    }
    w.step_tick(0., false);
    let stock = w.inventory[3];
    build(w, cup, y + 1, TILE_STONE);
    assert_eq!(w.inventory[3], stock - 1);
    assert_eq!(&page(w)[..7], &[SIL, x, y, 3, side, x, y]);
    assert_eq!(&page(w)[8..11], &[0, 0, 0]);
}

// Public RRT1/Market contract. The additional scale does not introduce a new verb.
const GLASSFIN: i32 = 1 << 29;
const SCALE: i32 = 1 << 30;
const CAST: i32 = 169;
const REEL: i32 = 170;

fn wait_on_bank(w: &mut VesperWorld, ticks: u32) {
    for _ in 0..ticks {
        w.step_tick(0., false);
    }
}

fn breached_pan(seed: i64, x: i32, y: i32, side: i32) -> VesperWorld {
    let mut w = bank(seed, x + 2 * side, y);
    line(&mut w, x, y, side);
    let mut w = reopen(&w);
    pick(&mut w, x, y);
    reopen(&w)
}

fn released_pan() -> VesperWorld {
    let mut w = breached_pan(38, -131, 1, -1);
    wait_on_bank(&mut w, 12);
    assert_eq!(&w.roots_frame(126)[8..11], &[500, 500, 2]);
    assert_eq!(w.roots_frame(3)[27] & GLASSFIN, 0);
    wait_on_bank(&mut w, 108);
    let w = reopen(&w);
    assert_eq!(&w.roots_frame(126)[..5], &[SIL, -131, 1, 5, -1]);
    assert_eq!(&w.roots_frame(126)[8..11], &[1000, 1000, 2]);
    w
}

fn market(w: &mut VesperWorld, verb: i32) {
    let page = w.roots_frame(3);
    assert!(page[3..7].contains(&verb));
    assert_eq!(w.roots_frame(113)[1], page[1]);
    assert!(w.roots_use(w.world_session_id, page[1] as u32, verb));
    assert!(!w.roots_use(w.world_session_id, page[1] as u32, verb));
}

#[test]
fn glassfin_only_the_second_half_of_a_live_bite_pays_a_scale() {
    let mut w = released_pan();
    wait_on_bank(&mut w, 25);
    let sid = w.world_session_id;
    let before = w.inventory;
    assert_eq!(before[1], 1);
    let flags = GLASSFIN | 256 | 2048;
    assert_eq!(w.roots_frame(3)[27], flags);
    market(&mut w, CAST);
    // East one, up one, on the existing signed Market float offsets.
    let hook = flags | 512 | (3 << 12);
    assert_eq!(w.roots_frame(3)[27], hook);
    assert_eq!(w.rod_pose(), 601);
    wait_on_bank(&mut w, 119);
    assert!(!w.roots_use(sid, w.roots_frame(3)[1] as u32, REEL));
    w.step_tick(0., false);
    assert_eq!(w.roots_frame(3)[27], hook | 1024);
    assert_eq!(w.rod_pose(), 609);
    wait_on_bank(&mut w, 149);
    let early = w.roots_frame(3);
    assert_eq!(early[27], hook | 1024);
    let mut quick = w.clone();
    market(&mut quick, REEL);
    let mut paid = before;
    paid[1] -= 1;
    paid[4] += 1;
    assert_eq!((quick.inventory, quick.flint), (paid, 2));
    w.step_tick(0., false);
    let late = w.roots_frame(3);
    assert_eq!(late[27], early[27] | SCALE);
    assert_eq!(&late[3..7], &early[3..7]);
    assert_ne!(late[1], early[1]);
    assert!(!w.roots_use(sid, early[1] as u32, REEL));
    assert_eq!((w.inventory, w.flint), (before, 2));

    // Neither quitting during the bite nor waiting out the deadline spends bait.
    let mut cold = reopen(&w);
    assert_eq!(cold.rod_pose(), 0);
    assert!(!cold.roots_use(cold.world_session_id, late[1] as u32, REEL));
    assert_eq!((cold.inventory, cold.flint), (before, 2));
    let mut missed = w.clone();
    wait_on_bank(&mut missed, 149);
    assert_ne!(missed.roots_frame(3)[27] & SCALE, 0);
    missed.step_tick(0., false);
    assert_eq!(missed.rod_pose(), 0);
    assert!(!missed.roots_use(sid, late[1] as u32, REEL));
    assert_eq!((missed.inventory, missed.flint), (before, 2));

    market(&mut w, REEL);
    let mut w = reopen(&w);
    assert_eq!((w.inventory, w.flint, w.rod_pose()), (paid, 3, 0));
    assert!(!w.roots_use(w.world_session_id, late[1] as u32, REEL));
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    assert_eq!(reopen(&w).flint, 1);
}

#[test]
fn glassfin_wave_obstruction_and_ordinary_dry_bank() {
    let mut w = released_pan();
    assert!(w.pool_depth(-132, -1).unwrap() >= 250);
    assert_eq!(w.roots_frame(3)[27] & GLASSFIN, 0);
    // A paid dry step still gets only the regular catch in the same water.
    let mut west = w.clone();
    west.step_tick(0., true);
    build(&mut west, -135, 0, TILE_STONE);
    for _ in 0..28 {
        west.step_tick(((-134.5 - west.x) / 0.068).clamp(-1., 1.), false);
    }
    assert_eq!(west.roots_frame(3)[27], 256 | 2048);
    market(&mut west, CAST);
    wait_on_bank(&mut west, 270);
    assert_eq!(west.roots_frame(3)[27] & (GLASSFIN | SCALE), 0);
    market(&mut west, REEL);
    assert_eq!(
        (west.inventory[1], west.inventory[4], west.flint),
        (0, 1, 2)
    );

    wait_on_bank(&mut w, 13);
    let before = w.inventory;
    market(&mut w, CAST);
    wait_on_bank(&mut w, 6);
    assert!(w.pool_depth(-132, -1).unwrap() >= 250);
    assert_eq!(w.rod_pose(), 0);
    assert_eq!(w.roots_frame(3)[27] & (GLASSFIN | 512), 0);
    wait_on_bank(&mut w, 6);
    assert_eq!((w.inventory, w.flint, w.rod_pose()), (before, 2, 0));
    market(&mut w, CAST);
    wait_on_bank(&mut w, 270);
    let late = w.roots_frame(3);
    assert_ne!(late[27] & SCALE, 0);
    // Change the air over the float, the surface, its cup or the lining.
    for y in [-1, 0, 1, 2] {
        let mut changed = w.clone();
        if y == 2 {
            pick(&mut changed, -132, y);
        } else {
            build(&mut changed, -132, y, TILE_STONE);
        }
        assert_eq!(changed.roots_frame(3)[27] & (GLASSFIN | SCALE | 512), 0);
        assert_eq!(changed.rod_pose(), 0);
        assert!(!changed.roots_use(changed.world_session_id, late[1] as u32, REEL));
        assert_eq!(
            (changed.inventory[1], changed.inventory[4], changed.flint),
            (1, 0, 2)
        );
    }
}

#[test]
fn glassfin_west_surge() {
    let mut w = breached_pan(4, -129, -9, 1);
    // A left-facing cast is valid until the surge covers the float.
    wait_on_bank(&mut w, 12);
    assert_eq!(&w.roots_frame(126)[8..11], &[500, 500, 2]);
    assert_eq!(w.roots_frame(3)[27], 256 | 2048);
    wait_on_bank(&mut w, 12);
    assert_eq!(&w.roots_frame(126)[..5], &[SIL, -129, -9, 5, 1]);
    assert_eq!(&w.roots_frame(126)[8..11], &[1000, 1000, 2]);
    assert_eq!(w.roots_frame(3)[27], GLASSFIN | 256 | 2048);
    market(&mut w, CAST);
    assert_eq!(
        w.roots_frame(3)[27],
        GLASSFIN | 256 | 2048 | 512 | (1 << 12)
    );
    wait_on_bank(&mut w, 6);
    assert_eq!(w.pool_depth(-128, -11), Some(250));
    assert_eq!(w.rod_pose(), 0);
    wait_on_bank(&mut w, 90);
    let w = reopen(&w);
    assert_eq!(w.pool_depth(-127, -11), Some(1000));
    assert_eq!(w.roots_frame(3)[27], 0);
    assert_eq!(w.inventory[1], 1);
    assert_eq!(w.flint, 2);
}

#[test]
fn mirrored_banks_pay_one_knife_and_hold_live_water_through_reload() {
    for (seed, x, y, side) in [(38, -131, 1, -1), (4, -129, -9, 1)] {
        let mut w = bank(seed, x + 2 * side, y);
        line(&mut w, x, y, side);
        let mut w = reopen(&w);
        let before = w.encode_save();
        assert!(!w.mine(w.world_session_id + 1, 9999, x, y));
        assert_eq!(w.pool_depth(x, y), None);
        assert_eq!(w.roots_frame(126)[3], 3);
        assert_eq!(w.encode_save(), before);
        let stock = w.inventory[2];
        pick(&mut w, x, y);
        assert_eq!((w.inventory[2], w.flint), (stock + 1, 2));
        assert_eq!(w.pool_depth(x, y), Some(0));
        let page = w.roots_frame(126);
        assert_eq!(&page[..7], &[SIL, x, y, 4, side, 0, 0]);
        assert_eq!(&page[8..11], &[0, 0, 2]);
        let mut w = reopen(&w);
        for _ in 0..12 {
            w.step_tick(0., false);
        }
        assert_eq!(&w.roots_frame(126)[8..11], &[500, 500, 2]);
        for _ in 0..108 {
            w.step_tick(0., false);
        }
        let mut w = reopen(&w);
        let page = w.roots_frame(126);
        assert_eq!(&page[..7], &[SIL, x, y, 5, side, 0, 0]);
        assert_eq!(&page[8..11], &[1000, 1000, 2]);
        assert!(w.wading_at_feet());
        // Reclaim the paid lining and put the two flints to work.
        let stones = w.inventory[3];
        pick(&mut w, x + side, y + 1);
        assert_ne!(w.roots_frame(126)[0], SIL);
        assert_eq!(w.inventory[3], stones + 1);
        assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
        let w = reopen(&w);
        assert_eq!((w.tool_tier, w.flint, w.inventory[3]), (1, 0, stones));
    }
}

#[test]
fn ford_samples_live_water_at_the_hero_after_a_cold_breach() {
    let mut rt = crate::runtime::EidolithRuntime::new(Default::default()).unwrap();
    assert_eq!(rt.presentation_page(127), [0; 28]); // Classic
    for (seed, x, y, side) in [(38, -131, 1, -1), (4, -129, -9, 1)] {
        let mut w = bank(seed, x + 2 * side, y);
        line(&mut w, x, y, side);
        assert_eq!(w.roots_frame(127), [0; 28]);
        pick(&mut w, x, y);
        rt.vesper_decode(&w.encode_save()).unwrap();
        let (mut damp, mut waded, mut head_wet, mut left_water) = (false, false, false, false);
        for tick in 0..=180 {
            if tick > 0 {
                rt.vesper_step_tick(0., tick == 121);
            }
            let w = rt.vesper();
            let saved = w.encode_save();
            let cave = rt.presentation_page(126);
            let p = rt.presentation_page(127);
            assert_eq!(p, w.roots_frame(127));
            assert_eq!(cave, rt.presentation_page(126));
            assert_eq!(w.encode_save(), saved);
            let col = w.x.floor() as i32;
            let row = (w.y + 0.65).floor() as i32;
            let level = |x, y| i32::from(w.pool_depth(x, y).unwrap_or(0));
            let toe = level(col, row);
            let body = level(col, w.y.floor() as i32);
            let head = level(col, (w.y - 0.65).floor() as i32);
            assert_eq!(p[6] == 1, w.wading_at_feet());
            if toe == 0 && body == 0 && head == 0 {
                assert_eq!(p, [0; 28]);
                left_water |= waded;
                continue;
            }
            assert_eq!(&p[..6], &[0x464f_5231, col, row, toe, body, head]);
            assert_eq!(p[6], i32::from(toe >= 250));
            assert_eq!(&p[7..9], &[level(col - 1, row), level(col + 1, row)]);
            assert_eq!(&p[9..12], &[-1, 0, 1].map(|dx| level(col + dx, row - 1)));
            assert_eq!(p[12], i32::from(w.is_grounded()));
            assert_eq!(&p[13..], &[0; 15]);
            damp |= (1..250).contains(&toe);
            waded |= toe >= 250;
            head_wet |= head > 0;
            if tick == 120 {
                assert_eq!(cave[3], 5);
                rt.vesper_decode(&saved).unwrap();
                assert_eq!(p, rt.presentation_page(127));
            }
        }
        assert!(waded);
        if seed == 38 {
            assert!(damp && left_water);
        } else {
            assert!(head_wet);
        }
    }
}

#[test]
fn a_drained_bank_clears_the_wake_even_with_a_live_pool_below_it() {
    let mut w = bank(38, -133, 1);
    line(&mut w, -131, 1, -1);
    pick(&mut w, -131, 1);
    for _ in 0..120 {
        w.step_tick(0., false);
    }
    assert_eq!(w.roots_frame(127)[6], 1);
    for (x, first) in [(-132, 2), (-131, 2), (-134, 1)] {
        for y in first..=4 {
            pick(&mut w, x, y);
        }
    }
    for _ in 0..120 {
        w.step_tick(0., false);
    }
    let p = w.roots_frame(127);
    assert!((1..250).contains(&p[3]) && p[6] == 0);
    // Face the lip from above, leaving only a sideways outlet, then
    // reclaim both stones. The original footing remains undisturbed.
    w.step_tick(0., true);
    for _ in 0..13 {
        w.step_tick(0., false);
    }
    for y in [-1, 0] {
        w.step_tick(0., false);
        build(&mut w, -133, y, TILE_STONE);
    }
    settle(&mut w);
    for y in [-1, 0] {
        pick(&mut w, -133, y);
        settle(&mut w);
    }
    for _ in 0..180 {
        w.step_tick(0., false);
    }
    let w = reopen(&w);
    assert_eq!(w.wading_cell(), (-133, 0));
    assert!(w.flowing(-132, 1));
    assert_eq!(w.pool_depth(-133, 0), Some(0));
    assert_eq!(w.roots_frame(127), [0; 28]);
}

#[test]
fn the_full_east_pan_stays_visible_while_idle_after_reload() {
    let mut w = bank(38, -133, 1);
    line(&mut w, -131, 1, -1);
    let mut w = reopen(&w);
    pick(&mut w, -131, 1);
    let mut w = reopen(&w);
    for _ in 0..120 {
        w.step_tick(0., false);
    }
    let mut w = reopen(&w);
    let start = (w.x, w.y, w.clock_ticks);
    for tick in 0..=500 {
        if tick != 0 {
            w.step_tick(0., false);
        }
        let p = w.roots_frame(126);
        if matches!(tick, 0 | 50 | 120 | 500) {
            println!(
                "SILTBELL_IDLE +{tick} x={} y={} grounded={} stage={} levels={:?}",
                w.x,
                w.y,
                w.is_grounded(),
                p[3],
                &p[8..10]
            );
        }
        assert_eq!(w.clock_ticks, start.2 + tick);
        assert!(w.is_grounded() && w.wading_at_feet(), "tick {tick}");
        assert_eq!((w.x, w.y), (start.0, start.1), "tick {tick}");
        assert_eq!(&p[..5], &[SIL, -131, 1, 5, -1], "tick {tick}");
        assert_eq!(&p[8..11], &[1000, 1000, 2], "tick {tick}");
    }
}

#[test]
fn relining_and_replugging_a_filled_bank_does_not_reset_the_breach() {
    let mut w = bank(38, -133, 1);
    line(&mut w, -131, 1, -1);
    pick(&mut w, -131, 1);
    // Reseal immediately with native earth before the very first flow step.
    // This erases the ordinary tile edit but must not erase the release.
    let mut sealed = w.clone();
    let next = sealed.clock_ticks as u64 + 1;
    assert_eq!(
        sealed.place(sealed.world_session_id, next, -131, 1, TILE_EARTH),
        crate::vesper_world::PLACE_READY
    );
    let mut sealed = reopen(&sealed);
    assert!(!sealed.edits.contains_key(&(-131, 1)));
    assert_ne!(sealed.roots_frame(126)[0], SIL);
    pick(&mut sealed, -131, 1);
    assert_eq!(reopen(&sealed).flint, 2);
    for _ in 0..60 {
        w.step_tick(0., false);
    }
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    for x in [-131, -132] {
        w.step_tick(0., false);
        build(&mut w, x, 1, TILE_STONE);
    }
    let mut w = reopen(&w);
    assert_ne!(w.roots_frame(126)[0], SIL);
    pick(&mut w, -132, 1);
    pick(&mut w, -131, 1);
    let mut w = reopen(&w);
    assert!(w.catchment_origin(-131, 1));
    assert_eq!(w.flint, 0);
    // Reclaim the liner, reinstall it and reopen the now wet pan.
    pick(&mut w, -132, 2);
    w.step_tick(0., false);
    build(&mut w, -132, 2, TILE_STONE);
    for _ in 0..120 {
        w.step_tick(0., false);
    }
    let w = reopen(&w);
    assert_eq!(w.roots_frame(126)[3], 5);
    assert_eq!((w.tool_tier, w.flint), (1, 0));
}

#[test]
fn the_sand_lip_keeps_its_marker_while_the_player_steps_forward() {
    let mut w = landing(4);
    for _ in 0..30 {
        w.step_tick(0., false);
    }
    let prompt = w.roots_frame(1);
    assert!(w.roots_use(w.world_session_id, prompt[1] as u32, 120));
    walk(&mut w, -127);
    for y in -16..=-13 {
        pick(&mut w, -127, y);
        settle(&mut w);
    }
    pick(&mut w, -128, -9);
    let p = w.roots_frame(126);
    assert_eq!(&p[..7], &[SIL, -129, -9, 1, 1, -128, -8]);
    assert_eq!(p[11], 1);
    assert_eq!(
        w.work_mine(w.world_session_id, w.clock_ticks as u64 + 1, -128, -8),
        crate::vesper_world::MINE_REJECTED
    );
    for _ in 0..3 {
        w.step_tick(-1., false);
    }
    let closer = w.roots_frame(126);
    assert_eq!(closer[..7], p[..7]);
    assert_eq!(closer[11], 0);
    pick(&mut w, -128, -8);
    assert!(w.craft(RECIPE_PRESS_STONE, 1));
    w.step_tick(0., false);
    build(&mut w, -128, -8, TILE_STONE);
    pick(&mut w, -129, -9);
    assert_eq!(reopen(&w).flint, 2);
}

#[test]
fn dry_mistakes_and_closed_pockets_do_not_strike_flint() {
    let mut dry = bank(38, -133, 1);
    for steps in 0..=2 {
        let mut w = dry.clone();
        pick(&mut w, -131, 1);
        assert!(w.catchment_origin(-131, 1));
        assert_eq!(w.flint, 0);
        if steps < 2 {
            pick(&mut dry, -132, 1 + steps);
        }
    }
    dry.step_tick(0., false);
    build(&mut dry, -132, 2, TILE_STONE);
    let mut jumping = dry.clone();
    jumping.step_tick(0., true);
    assert_ne!(jumping.roots_frame(126)[0], SIL);
    pick(&mut jumping, -131, 1);
    assert_eq!(jumping.flint, 0);
    let mut blocked = dry.clone();
    blocked.step_tick(0., false);
    build(&mut blocked, -132, 0, TILE_STONE);
    let mut blocked = reopen(&blocked);
    assert_ne!(blocked.roots_frame(126)[0], SIL);
    pick(&mut blocked, -131, 1);
    assert_eq!(blocked.flint, 0);
    let mut packed = dry.clone();
    packed.flint = MAX_EDITS as i32 - 1;
    assert_ne!(packed.roots_frame(126)[0], SIL);
    pick(&mut packed, -131, 1);
    assert_eq!(reopen(&packed).flint, MAX_EDITS as i32 - 1);
    assert_eq!(dry.roots_frame(126)[3], 3);
    // Breach the next tile offshore. This live pool owns the whole site.
    pick(&mut dry, -130, 1);
    let mut w = reopen(&dry);
    assert!(w.catchment_origin(-130, 1));
    assert_ne!(w.roots_frame(126)[0], SIL);
    pick(&mut w, -131, 1);
    assert_eq!(w.flint, 0);
}
