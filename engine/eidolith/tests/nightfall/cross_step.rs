// SPDX-License-Identifier: Apache-2.0
//! Walk to both altars. Branch the live hunt at each choice, never the inputs
//! to the decision. Only the game can move the marks or grant a return.
use super::*;
use eidolith::runtime::EidolithRuntime;
use eidolith::vesper_world::{PLACE_READY, TILE_STONE};

fn reset_position(w: &mut VesperWorld, boss: i32, dir: i32) {
    // The eastern lane at this altar lies one tile below the call site.
    if boss == 1 && dir == 1 {
        w.step_tick(-1., true);
    }
}

fn blocked_escape(mut w: VesperWorld, home: i32, dir: i32) {
    // Build against the predicted side after publication. The mark must
    // not retarget. An ordinary defense still works in a confined lane.
    let p = w.wild_frame();
    let (x, y) = (home + dir, p[18] - 1);
    assert_eq!(
        w.place(
            w.world_session_id,
            w.clock_ticks as u64 + 30000,
            x,
            y,
            TILE_STONE
        ),
        PLACE_READY
    );
    for _ in 0..45 {
        toward(&mut w, home + p[7]);
    }
    assert_eq!(w.x.floor() as i32, home);
    assert_eq!(w.wild_frame()[7], p[7]);
    land(&mut w, home, true, false);
    assert_eq!(w.wild_frame()[5] & 2, 0);
    assert_eq!(w.tile(x, y), TILE_STONE);
}

fn broken_chain(w: &VesperWorld, boss: i32, home: i32, side: i32) {
    // After two real exits, a neutral wait or a guard on the third
    // move must erase BOTH the last side and the remembered link.
    for guard in [false, true] {
        let mut broken = w.clone();
        let target = if guard { home + 3 * side } else { home };
        land(&mut broken, target, guard, !guard);
        if guard {
            reset_position(&mut broken, boss, side);
        }
        assert_eq!(next_warning(&mut broken, home)[7], 0);
        land(&mut broken, home + 3 * side, false, false);
        reset_position(&mut broken, boss, side);
        assert_eq!(next_warning(&mut broken, home)[7], 0);
    }
}

fn cast_return(game: &mut EidolithRuntime, boss: i32) {
    let (art, cost) = if boss == 1 { (7, 60) } else { (11, 90) };
    let p = game.vesper().wild_frame();
    let status = game.presentation_page(96)[24];
    assert_eq!((status >> 8) & 31, 16 | art);
    let w = game.vesper();
    let sid = w.world_session_id;
    let dx = f64::from(p[2]) / 16. - w.x;
    let dy = f64::from(p[3]) / 16. - w.y;
    let aim = (((dx * 100. / dx.hypot(dy)).round() as i32) << 16)
        | ((dy * 100. / dx.hypot(dy)).round() as i32 & 65535);
    assert!(game.road_use(sid, p[10] as u32, 263, aim));
    let after = game.presentation_page(96);
    assert_eq!(after[27] & 15, art);
    assert_eq!(after[24] & 255, (status & 255) - cost);
    assert_eq!(game.vesper().wild_frame()[12], p[12]);
    assert!(!game.road_use(sid, game.vesper().wild_frame()[10] as u32, 263, aim));
    for _ in 0..32 {
        game.vesper_step_tick(0., false);
        let hit = game.vesper().wild_frame();
        if hit[12] < p[12] {
            assert_ne!(hit[5] & (1 << 23), 0);
            assert_eq!((hit[5] >> 11) & 4095, p[12] - hit[12]);
            eprintln!(
                "boss={boss} gap={} art={art} hit={}",
                game.vesper().x.floor(),
                p[12] - hit[12]
            );
            return;
        }
    }
    panic!("The returning shot missed the core");
}

#[test]
fn bait_the_fourth_mark_and_return_from_both_gaps() {
    let key = WorldKey {
        seed: 1963716225,
        size: Size::Tiny,
        id: [82; 16],
    };
    let mut expedition = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
    wait(&mut expedition, 56);
    let (start, rest) = ROUTE.split_once("duel 1").unwrap();
    route(&mut expedition, 82, false, start);
    for boss in [1, 4] {
        if boss == 4 {
            claim(&mut expedition, 1, false);
            route(
                &mut expedition,
                82,
                false,
                rest.split_once("duel 4").unwrap().0,
            );
        }
        assert_eq!(expedition.wild_frame()[11], boss);
        for side in [-1, 1] {
            let mut altar = expedition.clone();
            if side == 1 {
                // Prove a rematch after an earned first victory as well.
                claim(&mut altar, boss, false);
            }
            let mut game = EidolithRuntime::new(Default::default()).unwrap();
            game.vesper_decode(&altar.encode_save()).unwrap();
            let w = game.vesper_mut();
            assert!(wild(w, 85));
            let home = w.wild_frame()[21];
            for (index, dir) in [side, -side, side].into_iter().enumerate() {
                let p = next_warning(w, home);
                assert_eq!(p[7], 0);
                if index == 2 {
                    broken_chain(w, boss, home, side);
                }
                land(w, home + 3 * dir, false, false);
                reset_position(w, boss, dir);
            }
            let p = next_warning(w, home);
            assert_eq!(p[7], -side * (p[20] + 2));
            blocked_escape(w.clone(), home, -side);
            // Exact warning footprint, no extra strike. The regular guard
            // works even on the trapped tile. Early retreat is safe but
            // only the single gap grants the early perfect defense.
            land(&mut w.clone(), home + p[7], false, true);
            land(&mut w.clone(), home + p[7], true, false);
            let gap = home + p[7] + side;
            for (target, guard) in [(home + side * 3, false), (gap, true)] {
                let mut other = w.clone();
                land(&mut other, target, guard, false);
                assert_eq!(other.wild_frame()[5] & 2, 0);
            }
            let mut cold = w.clone();
            let stock = cold.inventory;
            reopen(&mut cold);
            assert_eq!(cold.inventory, stock);
            assert_eq!(cold.wild_frame()[14], 0);
            assert!(wild(&mut cold, 85));
            assert_eq!(next_warning(&mut cold, home)[7], 0);

            for _ in 0..45 {
                toward(w, gap);
            }
            assert_eq!(w.x.floor() as i32, gap);
            assert!(w.wild_frame()[15] > 30);
            land(w, gap, false, false);
            assert_eq!((w.wild_frame()[5] >> 24) & 7, 2);
            let mut reset = w.clone();
            reset_position(&mut reset, boss, -side);
            assert_eq!(next_warning(&mut reset, home)[7], 0);
            cast_return(&mut game, boss);
        }
    }
}
