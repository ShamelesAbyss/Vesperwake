// SPDX-License-Identifier: Apache-2.0
use super::*;

mod hospitality;

fn awaiting_lift(side: i32) -> VesperWorld {
    let mut w = seed_bed(-side);
    assert_eq!(w.roots_frame(1)[25], 1);
    pick(&mut w, 42 - 2 * side, 16);
    let mut w = reopen(&w);
    assert_eq!(w.roots_frame(1)[25], 1);
    w.step_tick(0., false);
    build(&mut w, 42 + 2 * side, 16, TILE_LUMEN);
    for tick in 1..=8 {
        w.step_tick(0., false);
        let result = w.work_mine(w.world_session_id, w.clock_ticks as u64, 42 + side, 17);
        assert_eq!(result, if tick == 8 { MINE_MINED } else { MINE_WORKING });
    }
    w.step_tick(0., false);
    build(&mut w, 42 + side, 17, TILE_EARTH);
    let w = reopen(&w);
    assert_eq!(w.inventory[1..5], [0, 0, 14, 0]);
    let p = w.roots_frame(126);
    assert_eq!(p[15..21], [UND1, 42, 17, side, 3, 2]);
    assert_eq!(p[22..], [2 + side, DIP1, 3, 2 - side, 0, 0]);
    assert_eq!(
        w.goldroot_bed(42 + 2 * side, 16),
        Some((42 + side, 17, true))
    );
    w
}

#[test]
fn thimblewick_second_paid_lift_banks_one_seed_and_both_beds_remain_harvestable() {
    for side in [-1, 1] {
        let mut w = awaiting_lift(side);
        let (lamp, bed) = (42 + 2 * side, 42 + side);
        let sid = w.world_session_id;
        let before = w.encode_save();
        let grove = w.roots_frame(1);
        assert_eq!(grove[25], 1);
        assert!(!w.mine(sid + 1, w.clock_ticks as u64 + 1, lamp, 16));
        assert_eq!(w.encode_save(), before);
        for tick in 1..=22 {
            w.step_tick(0., false);
            let event = w.clock_ticks as u64;
            let mined = w.work_mine(sid, event, lamp, 16);
            if tick < 22 {
                assert_eq!(mined, MINE_WORKING);
                assert_eq!(w.roots_frame(1)[25], 1);
            } else {
                assert_eq!(mined, MINE_MINED);
                assert!(!w.mine(sid, event, lamp, 16));
            }
        }
        let mut w = reopen(&w);
        let after = w.roots_frame(1);
        assert_eq!(after[25], 2);
        assert_eq!(
            (after[8], after[9], after[24]),
            (grove[8], grove[9], grove[24])
        );
        assert_eq!(w.inventory[1..5], [0, 0, 14, 1]);
        assert_eq!(w.roots_frame(126)[22..], [3, DIP1, 3, 1, 0, 0]);
        assert_eq!((w.tile(41, 17), w.tile(43, 17)), (TILE_MOSS, TILE_MOSS));
        pick(&mut w, bed, 17);
        w.step_tick(0., false);
        build(&mut w, bed, 17, TILE_MOSS);
        w.step_tick(0., false);
        build(&mut w, lamp, 16, TILE_LUMEN);
        pick(&mut w, lamp, 16);
        pick(&mut w, bed, 17);
        pick(&mut w, 42 - side, 17);
        let saved = reopen(&w);
        assert_eq!(saved.inventory[1..5], [2, 0, 14, 1]);
        assert_eq!(saved.roots_frame(1)[25], 2);
    }
}

#[test]
fn thimblewick_needs_a_live_opposite_shelf_and_a_seed_pouch() {
    let start = awaiting_lift(1);
    let mut wall = reopen(&start);
    wall.step_tick(0., false);
    build(&mut wall, 41, 15, TILE_STONE);
    assert_eq!(wall.goldroot_bed(44, 16), Some((43, 17, false)));
    pick(&mut wall, 44, 16);
    assert_eq!(wall.tile(43, 17), TILE_MOSS);
    assert_eq!(wall.roots_frame(1)[25], 1);
    let mut away = reopen(&start);
    walk(&mut away, 43);
    pick(&mut away, 44, 16);
    assert_eq!(away.tile(43, 17), TILE_EARTH);
    assert_eq!(away.roots_frame(1)[25], 1);

    let mut hand = reopen(&start);
    pick(&mut hand, 41, 17);
    assert_eq!(hand.goldroot_bed(44, 16), Some((43, 17, false)));
    hand.step_tick(0., false);
    build(&mut hand, 41, 17, TILE_MOSS);
    let mut hand = reopen(&hand);
    assert_eq!(hand.roots_frame(1)[25], 1);
    pick(&mut hand, 44, 16);
    assert_eq!(hand.tile(43, 17), TILE_MOSS);
    assert_eq!(hand.roots_frame(1)[25], 2);

    // Isolate the two GRV1 boundaries on the otherwise paid landing.
    for count in [0, 98, 99] {
        let mut w = reopen(&start);
        if count == 0 {
            w.roots.grove = Default::default();
        } else {
            let mut bytes = w.roots.grove.encode();
            bytes[7] = count;
            w.roots.grove = crate::grove::Grove::decode(&bytes).unwrap();
        }
        pick(&mut w, 44, 16);
        let cold = reopen(&w);
        assert_eq!(cold.tile(43, 17), TILE_MOSS);
        assert_eq!(cold.inventory[1..5], [0, 0, 14, 1]);
        assert_eq!(cold.roots_frame(1)[25], if count == 0 { 0 } else { 99 });
    }
}

// Probe the two-cell opening at each natural roof and restore it before
// inspecting the next column. Counts are eligible breach positions. Several
// positions can reach the same chamber.
#[test]
fn thimblewick_natural_shelves_around_tiny_landings() {
    let mut samples = Vec::new();
    for seed in [142, 29, 541, -73, 314159] {
        let mut w = landing(seed);
        w.roots.active = true;
        let spawn = w.x.floor() as i32;
        let mut shelves = 0;
        let mut pairs = 0;
        let mut nearest = None;
        let mut nearby = (0, 0);
        for x in spawn - 256..=spawn + 256 {
            let top = w.surface(x);
            for roof in top + 8..=top + 127 {
                if w.natural(x, roof + 1) != TILE_AIR || w.natural(x, roof) != TILE_STONE {
                    continue;
                }
                let near = x.abs_diff(spawn) <= 96 && roof - top <= 55;
                assert_eq!(w.edits.insert((x, roof), TILE_AIR), None);
                assert_eq!(w.edits.insert((x, roof - 1), TILE_AIR), None);
                for floor in roof + 4..=roof + 6 {
                    if let Some(p) = w.understory(x, floor, true) {
                        shelves += 1;
                        nearby.0 += i32::from(near);
                        if p.opposite.is_some() {
                            pairs += 1;
                            nearby.1 += i32::from(near);
                            let site = (x.abs_diff(spawn), x, floor);
                            nearest = Some(nearest.map_or(site, |old| site.min(old)));
                        }
                    }
                }
                w.edits.remove(&(x, roof));
                w.edits.remove(&(x, roof - 1));
            }
        }
        eprintln!("Tiny {seed} spawn {spawn} pockets {shelves} paired {pairs} near {nearby:?} nearest {nearest:?}");
        samples.push((seed, shelves, pairs, nearby));
    }
    assert_eq!(
        samples,
        [
            (142, 72, 26, (6, 2)),
            (29, 178, 92, (6, 3)),
            (541, 22, 4, (0, 0)),
            (-73, 101, 37, (9, 3)),
            (314159, 16, 6, (7, 3)),
        ]
    );
}

#[test]
fn thimblewick_a_second_world_reaches_two_shelves_by_hand() {
    let mut w = landing(29);
    settle(&mut w);
    let first = w.roots_frame(1);
    assert!(w.roots_use(w.world_session_id, first[1] as u32, 120));
    walk(&mut w, 44);
    for _ in 0..24 {
        let y = floor(&w);
        if y >= 14 {
            break;
        }
        pick(&mut w, 44, y);
        settle(&mut w);
    }
    assert_eq!(floor(&w), 14);
    let page = reopen(&w).roots_frame(126);
    assert_eq!(page[15..18], [UND1, 44, 14]);
    assert_eq!((page[20], page[23], page[24]), (0, DIP1, 0));
}
