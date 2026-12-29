// SPDX-License-Identifier: Apache-2.0
use super::*;

const STONE: usize = TILE_STONE as usize;

fn ring(w: &mut VesperWorld, verb: i32) {
    let p = w.wild_frame();
    assert_eq!(p[22] & 1, 0);
    assert!([p[9], p[26]].contains(&verb));
    let stone = w.inventory[STONE];
    let sid = w.world_session_id;
    assert!(!w.wild_use(sid + 1, p[10] as u32, verb));
    assert!(w.wild_use(sid, p[10] as u32, verb));
    assert!(!w.wild_use(sid, p[10] as u32, verb));
    assert_eq!(w.inventory[STONE], stone - 3);
    assert_eq!(w.wild_frame()[22] & 1, 1);
}

fn tuned(seed: i64, verb: i32) -> VesperWorld {
    let (mut w, x, y) = worked_pit(seed);
    assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
    assert_eq!((w.copper, w.iron), (0, 0));
    let mut p = w.roots_frame(126);
    assert_eq!(&p[..7], &[0x4348_4e31, x + 1, y - 3, 2, 3, x + 4, y - 2]);
    assert!((0..=2).contains(&p[8]));
    assert_eq!(p[9], 0);
    ring(&mut w, verb);
    p[9] = -8;
    let before = w.encode_save();
    assert_eq!(w.roots_frame(126), p);
    assert_eq!(before, w.encode_save());
    let w = reopen(&w);
    assert_eq!(w.roots_frame(126), p);
    w
}

#[test]
fn paid_chime_returns_one_copper_on_only_the_guided_iron_cut() {
    for (seed, verb) in [(142, 99), (12, 81), (541, 82), (-905, 81)] {
        let mut w = tuned(seed, verb);
        let p = w.roots_frame(126);
        let (x, y) = (p[5], p[6]);
        let mut wrong = reopen(&w);
        pick(&mut wrong, x, y + 1);
        assert_eq!((wrong.iron, wrong.copper), (1, 0));
        let before = w.encode_save();
        assert!(!w.mine(w.world_session_id + 1, 1, x, y));
        assert_eq!(w.encode_save(), before);
        let epoch = w.terrain_epoch;
        let stone = w.inventory[STONE];
        pick(&mut w, x, y);
        assert_eq!(w.terrain_epoch, epoch + 1);
        assert_eq!(w.inventory[STONE], stone + 1);
        assert!(w.is_placed_lumen(x - 1, y - 1));
        let mut w = reopen(&w);
        assert_eq!((w.iron, w.copper), (1, 1));
        assert_eq!(w.roots_frame(126)[9], 0);
        w.step_tick(0., false);
        build(&mut w, x, y, TILE_STONE);
        let mut w = reopen(&w);
        assert_eq!(w.mineral_at(x, y), CanonicalMaterial::Stone);
        assert_eq!(w.roots_frame(126)[9], 0);
        pick(&mut w, x, y);
        let w = reopen(&w);
        assert_eq!((w.iron, w.copper), (1, 1));
    }
}

#[test]
fn each_socket_and_both_sound_paths_must_remain_open() {
    let base = tuned(142, 99);
    for (x, y) in [(38, 15), (38, 16), (37, 16), (40, 15), (40, 16)] {
        let mut w = reopen(&base);
        walk(&mut w, 40);
        if x == 40 {
            walk(&mut w, 42);
        }
        w.step_tick(0., false);
        build(&mut w, x, y, TILE_STONE);
        walk(&mut w, 42);
        let mut w = reopen(&w);
        let p = w.roots_frame(126);
        assert_eq!(&p[3..7], &[2, 3, 46, 15]);
        assert_eq!(p[9], 0, "block at {x},{y}");
        let mut missed = reopen(&w);
        pick(&mut missed, 46, 15);
        assert_eq!((missed.iron, missed.copper), (1, 0));
        if x < 40 {
            walk(&mut w, 40);
        }
        pick(&mut w, x, y);
        walk(&mut w, 42);
        assert_eq!(w.copper, 0);
        assert_eq!(reopen(&w).roots_frame(126)[9], -8);
    }
}

#[test]
fn moving_the_lamp_or_keeping_the_wrong_tool_cannot_claim_the_return() {
    let (mut w, _, _) = worked_pit(142);
    ring(&mut w, 99);
    assert_eq!(w.roots_frame(126)[9], 0);
    w.step_tick(0., false);
    assert_eq!(
        w.work_mine(w.world_session_id, w.clock_ticks as u64, 46, 15),
        MINE_INSUFFICIENT_TOOL
    );
    assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
    assert_eq!(w.roots_frame(126)[9], -8);
    pick(&mut w, 45, 14);
    assert_eq!(w.roots_frame(126)[9], 0);
    w.step_tick(0., false);
    build(&mut w, 41, 14, TILE_LUMEN);
    let mut w = reopen(&w);
    let p = w.roots_frame(126);
    assert_eq!(&p[3..7], &[2, 3, 46, 15]);
    assert_eq!(p[9], 0);
    pick(&mut w, 46, 15);
    assert_eq!((w.iron, w.copper), (1, 0));
}

#[test]
fn full_copper_silences_the_chord_without_blocking_ordinary_iron() {
    let mut w = tuned(142, 99);
    w.copper = MAX_EDITS as i32;
    let p = w.roots_frame(126);
    assert_eq!(&p[3..7], &[2, 3, 46, 15]);
    assert_eq!(p[9], 0);
    pick(&mut w, 46, 15);
    let w = reopen(&w);
    assert_eq!((w.iron, w.copper), (1, MAX_EDITS as i32));
}

#[test]
fn both_bearings_require_the_same_dry_earned_pocket() {
    let w = tuned(142, 99);
    // The current atlas reserves copper to the west. Reflect the real
    // readings to cover a west-facing iron guide without fabricating ore.
    for side in [-1, 1] {
        let project = |x| 42 - side * x;
        let read = |guide: Cell, wet: Option<Cell>| {
            sounding_interval(
                guide,
                (-4 * side, 15),
                |x, y| w.is_placed_lumen(project(x), y),
                |x, y| w.spent_copper_socket(project(x), y),
                |x, y| Some((x, y)) != wet && w.open_dry((project(x), y)),
            )
        };
        let guide = (-side, 14);
        assert_eq!(read(guide, None), side * 8);
        for x in -3..=3 {
            for y in 15..=16 {
                assert_eq!(read(guide, Some((x, y))), 0);
            }
        }
        for wrong in [(-side, 13), (-3 * side, 14), (side, 14)] {
            assert_eq!(read(wrong, None), 0);
        }
    }
}

#[test]
fn the_final_held_stroke_checks_the_chamber_again() {
    let mut w = tuned(142, 99);
    let sid = w.world_session_id;
    for _ in 1..w.required_mining_ticks(TILE_STONE) {
        w.step_tick(0., false);
        assert_eq!(w.work_mine(sid, w.clock_ticks as u64, 46, 15), MINE_WORKING);
    }
    assert_eq!(w.roots_frame(126)[9], -8);
    assert_eq!((w.iron, w.copper), (0, 0));
    build(&mut w, 40, 16, TILE_STONE);
    assert_eq!(w.roots_frame(126)[9], 0);
    w.step_tick(0., false);
    assert_eq!(w.work_mine(sid, w.clock_ticks as u64, 46, 15), MINE_MINED);
    let w = reopen(&w);
    assert_eq!((w.iron, w.copper), (1, 0));
    assert!(!w.spent_copper_socket(46, 15));
}

#[test]
fn stock_limits_and_rejected_edits_cannot_split_the_payout() {
    let cap = MAX_EDITS as i32;
    let base = tuned(142, 99);
    for iron in [false, true] {
        let mut w = reopen(&base);
        if iron {
            w.iron = cap;
        } else {
            w.inventory[STONE] = cap;
        }
        let before = w.encode_save();
        assert_eq!(w.roots_frame(126)[9], 0);
        assert_eq!(
            w.work_mine(w.world_session_id, w.clock_ticks as u64, 46, 15),
            MINE_STOCK_LIMIT
        );
        assert_eq!(w.encode_save(), before);
    }
    let mut w = base;
    w.inventory[STONE] = cap - 1;
    w.iron = cap - 1;
    w.copper = cap - 1;
    assert_eq!(w.roots_frame(126)[9], -8);
    let before = w.encode_save();
    w.qa_force_reject_edits = true;
    assert!(!w.mine(w.world_session_id, w.clock_ticks as u64, 46, 15));
    assert_eq!(w.encode_save(), before);
    w.qa_force_reject_edits = false;
    pick(&mut w, 46, 15);
    let w = reopen(&w);
    assert_eq!((w.iron, w.copper, w.inventory[STONE]), (cap, cap, cap));
}

#[test]
fn verdigris_gives_the_same_return_without_buying_a_chime() {
    for seed in [142, 12, 541, -905] {
        let (mut w, x, y) = prepared_pit(orchard(seed, true));
        assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
        let stone = w.inventory[STONE];
        let moss = TILE_MOSS as usize;
        assert_eq!(w.inventory[moss], 1);
        assert_eq!(w.roots_frame(126)[9], 0);
        walk(&mut w, x - 2);
        w.step_tick(0., false);
        let undecided = w.wild.history.is_none();
        build(&mut w, x - 5, y - 1, TILE_MOSS);
        assert_eq!(w.inventory[moss], 0);
        walk(&mut w, x);
        let mut w = reopen(&w);
        let iron = (x + 4, y - 2);
        assert_eq!(w.wild_frame()[22] & 1, 0);
        assert_eq!(w.roots_frame(126)[9], -8, "seed {seed}");
        assert_eq!(w.inventory[STONE], stone);

        let mut unpicked = reopen(&w);
        walk(&mut unpicked, x - 2);
        pick(&mut unpicked, x - 5, y - 1);
        walk(&mut unpicked, x);
        assert_eq!(unpicked.inventory[moss], 1);
        assert_eq!(reopen(&unpicked).roots_frame(126)[9], 0);
        assert_eq!(unpicked.wild.history.is_none(), undecided);

        pick(&mut w, iron.0, iron.1);
        let mut w = reopen(&w);
        assert_eq!((w.iron, w.copper), (1, 1));
        assert_eq!(w.wild_frame()[22] & 1, 0);
        assert_eq!(w.wild.history.is_none(), undecided);
        assert_eq!(w.roots_frame(126)[9], 0);
        w.step_tick(0., false);
        build(&mut w, iron.0, iron.1, TILE_STONE);
        let mut w = reopen(&w);
        pick(&mut w, iron.0, iron.1);
        assert_eq!((w.iron, w.copper), (1, 1));
        assert_eq!(w.inventory[STONE], stone + 1);
    }
}

#[test]
fn verdigris_requires_the_spent_back_socket_and_clear_rows() {
    let (mut w, x, y) = prepared_pit(orchard(142, true));
    assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
    walk(&mut w, x - 2);
    for (dx, dy) in [(-4, -1), (-4, -2), (-3, -3)] {
        let mut wrong = reopen(&w);
        wrong.step_tick(0., false);
        build(&mut wrong, x + dx, y + dy, TILE_MOSS);
        walk(&mut wrong, x);
        assert_eq!(reopen(&wrong).roots_frame(126)[9], 0);
    }
    w.step_tick(0., false);
    build(&mut w, x - 5, y - 1, TILE_MOSS);
    w.step_tick(0., false);
    build(&mut w, x - 3, y - 2, TILE_STONE);
    walk(&mut w, x);
    let mut blocked = reopen(&w);
    assert_eq!(blocked.roots_frame(126)[9], 0);
    pick(&mut blocked, x + 4, y - 2);
    assert_eq!((blocked.iron, blocked.copper), (1, 0));
}
