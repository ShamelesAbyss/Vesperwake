// SPDX-License-Identifier: Apache-2.0
use super::UND1;
use crate::{roots::horizon::hike::*, vesper_world::*};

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
    w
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
