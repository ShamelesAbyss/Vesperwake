// SPDX-License-Identifier: Apache-2.0
use super::{DIP1, UND1};
use crate::{roots::horizon::hike::*, vesper_world::*};

mod thimblewick;

fn quarry() -> VesperWorld {
    let (mut w, _, x) = trade_for_light(142);
    assert_eq!(x, 42);
    walk(&mut w, x);
    for row in 2..=13 {
        assert_eq!(floor(&w), row);
        pick(&mut w, x, row);
        settle(&mut w);
    }
    assert_eq!(floor(&w), 17);
    let p = w.roots_frame(126);
    assert_eq!(p[15..18], [UND1, 42, 17]);
    assert_eq!(p[19..21], [3, 0]);
    assert_eq!(p[18], 1);
    assert_eq!(p[22..], [3, DIP1, 0, 1, 0, 0]);
    w
}

#[test]
fn quarry_stays_anchored_across_an_empty_tunnel_and_rechecks_each_wall() {
    let mut w = quarry();
    let original = w.roots_frame(126);
    // Move only the survey origin. The room is the ordinary seed 142
    // excavation above. Inspect the same two residents in both directions.
    for dx in [-25_i32, -24, -20, -5, -4, 0, 4, 5, 20, 24, 25, 5, 0] {
        w.x = 42.5 + f64::from(dx);
        let mut camera = [0; 28];
        w.understory_frame(&mut camera);
        if dx.abs() > 24 {
            assert_eq!(camera[15], 0);
        } else {
            assert_eq!(camera[15..], original[15..], "at {dx}");
        }
    }
    let mut cold = reopen(&w);
    cold.x = 54.5;
    cold.edits.insert((43, 15), TILE_STONE);
    let mut camera = [0; 28];
    cold.understory_frame(&mut camera);
    assert_eq!(camera[15..19], [UND1, 42, 17, -1]);
    assert_eq!(camera[23], 0);
    cold.edits.insert((41, 15), TILE_STONE);
    let mut buried = [0; 28];
    cold.understory_frame(&mut buried);
    assert_eq!(buried[15], 0);
}

#[test]
fn distant_survey_is_symmetric_and_bounded_in_a_heavily_worked_tunnel() {
    let mut w = quarry();
    for d in 4..=25 {
        for row in 10..=13 {
            for col in [-300 - d, -300 + d] {
                w.edits.insert((col, row), TILE_AIR);
            }
        }
    }
    let columns = w.distant_shafts(-300, 17).map(Option::unwrap);
    assert_eq!(columns, [-305, -295, -306, -294, -307, -293, -308, -292]);
    // A deep unrelated excavation exhausts only its own side of the
    // budget. No unbounded scan to find the first eligible ceiling.
    for row in -100..0 {
        w.edits.insert((-295, row), TILE_AIR);
    }
    assert_eq!(
        w.distant_shafts(-300, 17),
        [
            Some(-305), Some(-306), Some(-307), Some(-308), None, None, None, None
        ]
    );
}

#[test]
fn distant_survey_skips_the_columns_dug_to_reach_the_quarry() {
    let mut w = quarry();
    // These approach cuts lie outside the two workshop columns. Even
    // with a vertical cut every other step, neither camera sweep loses the room.
    for dir in [-1, 1] {
        for distance in 3..=15 {
            let col = 42 + dir * distance;
            for row in 15..=16 {
                w.edits.insert((col, row), TILE_AIR);
            }
            if distance % 2 == 0 {
                w.edits.insert((col, 13), TILE_AIR);
            }
        }
        for distance in 5..=16 {
            w.x = 42.5 + f64::from(dir * distance);
            let mut survey = [0; 28];
            w.understory_frame(&mut survey);
            assert_eq!(survey[15..18], [UND1, 42, 17]);
            assert_eq!(survey[23], DIP1);
        }
    }
}

#[test]
fn diptych_obstruction_hides_only_the_blocked_shelf_until_cleared() {
    let start = quarry();
    for blocked in [-1, 1] {
        let mut w = reopen(&start);
        w.step_tick(0., false);
        build(&mut w, 42 + blocked, 15, TILE_STONE);
        let single = reopen(&w).roots_frame(126);
        assert_eq!(single[15..21], [UND1, 42, 17, -blocked, 3, 0]);
        assert_eq!(single[22..], [2 - blocked, 0, 0, 0, 0, 0]);
        pick(&mut w, 42 + blocked, 15);
        let pair = reopen(&w).roots_frame(126);
        assert_eq!(pair[15..21], [UND1, 42, 17, 1, 3, 0]);
        assert_eq!(pair[22..], [3, DIP1, 0, 1, 0, 0]);
    }
}

#[test]
fn paid_understory_lights_either_edge_and_only_the_adjacent_seam() {
    let start = quarry();
    for d in [-1, 1] {
        let mut w = reopen(&start);
        let lamp = 42 + d * 2;
        w.step_tick(0., false);
        build(&mut w, lamp, 16, TILE_LUMEN);
        w = reopen(&w);
        let before = w.encode_save();
        let p = w.roots_frame(126);
        assert_eq!(p[15..21], [UND1, 42, 17, d, 3, 1]);
        assert_eq!(p[22..], [2 + d, DIP1, 0, 2 - d, 0, 0]);
        assert_eq!(w.encode_save(), before);
        assert_eq!(w.inventory[3..5], [12, 0]);
        let mut unlit = reopen(&w);
        pick(&mut unlit, lamp, 16);
        assert_eq!(unlit.roots_frame(126)[20], 0);
        pick(&mut unlit, 42 + d, 17);
        let mut other = reopen(&w);
        pick(&mut other, 42 - d, 17);
        for tick in 1..=8 {
            w.step_tick(0., false);
            let event = w.clock_ticks as u64;
            let sid = w.world_session_id;
            let result = w.work_mine(sid, event, 42 + d, 17);
            if tick < 8 {
                assert_eq!(result, MINE_WORKING);
                assert_eq!(w.mining_receipt()[4..6], [tick * 2, 1]);
                assert_eq!(w.work_mine(sid, event, 42 + d, 17), MINE_ALREADY_WORKED);
                assert_eq!(w.mining_progress, tick * 2);
            } else {
                assert_eq!(result, MINE_MINED);
            }
        }
        assert_eq!(w.inventory[3..5], [13, 0]);
        assert_eq!(reopen(&w).tile(42 + d, 17), TILE_AIR);
        assert_ne!(w.roots_frame(126)[20], 1);
        let survivor = w.roots_frame(126);
        assert_eq!(survivor[15..21], [UND1, 42, 17, -d, 3, 0]);
        assert_eq!(survivor[22..], [p[25], 0, 0, 0, 0, 0]);
        assert_eq!(reopen(&w).roots_frame(126), survivor);
    }
}

#[test]
fn understory_needs_an_intact_cave_and_cannot_displace_another_reading() {
    let mut w = quarry();
    let mut walker = reopen(&w);
    for col in [43, 44, 42, 40, 41, 42] {
        walk(&mut walker, col);
        let page = walker.roots_frame(126);
        assert_eq!(page[15..18], [UND1, 42, 17]);
    }
    let mut occupied = [0; 28];
    occupied[15] = 0x4246_4c31;
    let original = occupied;
    w.understory_frame(&mut occupied);
    assert_eq!(occupied, original);
    w.step_tick(0., false);
    build(&mut w, 44, 16, TILE_LUMEN);
    assert_eq!(w.roots_frame(126)[20], 1);
    w.step_tick(0., false);
    build(&mut w, 43, 15, TILE_STONE);
    assert_ne!(w.roots_frame(126)[20], 1);
    pick(&mut w, 43, 17);
}

fn seed_bed(side: i32) -> VesperWorld {
    let (mut w, _, x) = trade_for_light(142);
    let market = w.roots_frame(3);
    assert!(w.roots_use(w.world_session_id, market[1] as u32, 165));
    assert_eq!(w.inventory[2], 2);
    walk(&mut w, x);
    for row in 2..=13 {
        pick(&mut w, x, row);
        settle(&mut w);
    }
    let seam = x + side;
    w.step_tick(0., false);
    build(&mut w, x + 2 * side, 16, TILE_LUMEN);
    for tick in 1..=8 {
        w.step_tick(0., false);
        let cut = w.work_mine(w.world_session_id, w.clock_ticks as u64, seam, 17);
        assert_eq!(cut, if tick == 8 { MINE_MINED } else { MINE_WORKING });
    }
    w.step_tick(0., false);
    build(&mut w, seam, 17, TILE_EARTH);
    assert_eq!(w.inventory[1..5], [0, 1, 13, 0]);
    assert_eq!(w.roots_frame(126)[15..21], [UND1, x, 17, side, 3, 2]);
    assert_eq!(w.roots_frame(126)[22..], [2 + side, DIP1, 0, 2 - side, 0, 0]);
    reopen(&w)
}

#[test]
fn diptych_keeps_the_bloom_when_the_other_lamp_takes_priority() {
    for side in [-1, 1] {
        let mut w = seed_bed(side);
        pick(&mut w, 42 + 2 * side, 16);
        let bloom = w.roots_frame(126);
        assert_eq!(bloom[18..21], [side, 3, 3]);
        assert_eq!(bloom[22..], [2 + side, DIP1, 0, 2 - side, 0, 0]);
        w.step_tick(0., false);
        let opposite = 42 - 2 * side;
        build(&mut w, opposite, 16, TILE_LUMEN);
        let mut cold = reopen(&w);
        let pair = cold.roots_frame(126);
        assert_eq!(pair[18..21], [-side, 3, 1]);
        assert_eq!(pair[22..], [bloom[25], DIP1, 3, bloom[22], 0, 0]);
        assert_eq!(cold.goldroot_bed(opposite, 16), None);
        pick(&mut cold, opposite, 16);
        assert_eq!(cold.roots_frame(126)[22..], bloom[22..]);
        assert_eq!(cold.tile(42 + side, 17), TILE_MOSS);
        assert_eq!(cold.inventory[1..5], [0, 1, 13, 1]);
    }
}

#[test]
fn goldroot_turns_one_paid_soil_to_moss_on_a_centered_lantern_lift() {
    for side in [-1, 1] {
        let mut w = seed_bed(side);
        let (bed, lamp) = (42 + side, 42 + 2 * side);
        assert_eq!(w.goldroot_bed(lamp, 16), Some((bed, 17, false)));
        let before = w.encode_save();
        for _ in 0..8 {
            assert_eq!(w.roots_frame(126)[20], 2);
        }
        assert_eq!(w.encode_save(), before);
        assert!(!w.mine(w.world_session_id + 1, w.clock_ticks as u64 + 1, lamp, 16));
        assert_eq!(w.tile(bed, 17), TILE_EARTH);
        pick(&mut w, lamp, 16);
        assert_eq!(w.tile(bed, 17), TILE_MOSS);
        assert_eq!(w.inventory[1..5], [0, 1, 13, 1]);
        assert!(!w.mine(w.world_session_id, w.clock_ticks as u64, lamp, 16));
        let mut cold = reopen(&w);
        assert_eq!(cold.roots_frame(126)[15..21], [UND1, 42, 17, side, 3, 3]);
        pick(&mut cold, bed, 17);
        let saved = reopen(&cold);
        assert_eq!(saved.inventory[1..5], [1, 1, 13, 1]);
        assert_eq!(saved.tile(bed, 17), TILE_AIR);
        assert!(saved.roots_frame(126)[20] < 2);
    }
}

#[test]
fn an_obstructed_bed_or_a_side_lift_leaves_the_soil_alone() {
    let start = seed_bed(1);
    let mut wall = reopen(&start);
    wall.step_tick(0., false);
    build(&mut wall, 43, 15, TILE_STONE);
    assert_eq!(wall.goldroot_bed(44, 16), None);
    pick(&mut wall, 44, 16);
    assert_eq!(wall.tile(43, 17), TILE_EARTH);
    let mut elsewhere = reopen(&start);
    walk(&mut elsewhere, 43);
    assert_eq!(elsewhere.goldroot_bed(44, 16), None);
    pick(&mut elsewhere, 44, 16);
    assert_eq!(elsewhere.tile(43, 17), TILE_EARTH);
    pick(&mut elsewhere, 43, 17);
    assert_eq!(elsewhere.inventory[1..5], [0, 2, 13, 1]);
}
