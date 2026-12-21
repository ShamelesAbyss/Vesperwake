// SPDX-License-Identifier: Apache-2.0
//! A neighbouring landing to the Android itinerary. Use the same earned
//! gear and duel controls, then enter Infernum on an odd column instead.
use super::*;
use eidolith::vesper_world::{PLACE_READY, TILE_AIR, TILE_LUMEN, TILE_STONE};

#[test]
fn both_blights_leave_the_furnace_through_a_persistent_side_cut() {
    for (v, col) in [(81, 317), (82, 319)] {
        let key = WorldKey {
            seed: 1963716225,
            size: Size::Tiny,
            id: [v as u8; 16],
        };
        let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
        wait(&mut w, 56);
        route(&mut w, v, false, ROUTE.split_once("walk 318").unwrap().0);
        stride(&mut w, col);
        tunnel(&mut w, 5);
        assert!(!wild(&mut w, 84));
        claim(&mut w, 5, false);
        let y = (w.y + 0.72).round() as i32;
        let offer = w.wild_frame();
        assert_eq!(
            (offer[8], offer[9], offer[11], offer[13], offer[26]),
            (84, 92, 5, 1, 85),
            "{offer:?}"
        );
        let rev = offer[10] as u32;
        let old = w.world_session_id;
        reopen(&mut w);
        assert!(!w.wild_use(old, rev, 84));
        assert_eq!(w.wild_frame()[8], 84);
        let mut rematch = w.clone();
        assert!(wild(&mut rematch, 85));
        assert_eq!(rematch.wild_frame()[11], 5);
        assert!(!wild(&mut rematch, 84));

        // Spend a lamp to protect the eastern face. Never chip it or silently
        // redirect a pending tap to a different wall when the bearing changes.
        if v == 82 {
            let pending = w.wild_frame()[10] as u32;
            assert!(dig(&mut w, col + 1, y - 1));
            assert_eq!(
                w.place(
                    w.world_session_id,
                    w.last_edit_event_id + 1,
                    col + 1,
                    y - 1,
                    TILE_LUMEN
                ),
                PLACE_READY
            );
            assert_eq!(w.wild_frame()[13], -1);
            assert!(!w.wild_use(w.world_session_id, pending, 84));

            let mut sealed = w.clone();
            assert!(dig(&mut sealed, col - 1, y - 1));
            assert_eq!(
                sealed.place(
                    sealed.world_session_id,
                    sealed.last_edit_event_id + 1,
                    col - 1,
                    y - 1,
                    TILE_LUMEN
                ),
                PLACE_READY
            );
            reopen(&mut sealed);
            assert_eq!(sealed.wild_frame()[13], 0);
            assert!(!wild(&mut sealed, 84));
            assert_eq!(sealed.wild_frame()[9], 92);
            assert_eq!(sealed.tile(col - 1, y - 1), TILE_LUMEN);
            assert_eq!(sealed.tile(col + 1, y - 1), TILE_LUMEN);
            reopen(&mut w);
        }

        let dx = if v == 81 { 1 } else { -1 };
        let wall = col + dx;
        let far = col - dx;
        let opposite = [w.tile(far, y - 1), w.tile(far, y - 2)];
        let mut expected = w.inventory;
        expected[TILE_STONE as usize] += 2;
        let before = w.wild_frame();
        assert_eq!(before[13], dx);
        assert!(wild(&mut w, 84));
        assert!(!w.wild_use(w.world_session_id, before[10] as u32, 84));
        assert!(!wild(&mut w, 84));
        assert_eq!(w.inventory, expected);
        reopen(&mut w);
        assert_eq!(w.inventory, expected);
        assert_eq!([w.tile(far, y - 1), w.tile(far, y - 2)], opposite);
        assert_eq!([w.tile(wall, y - 1), w.tile(wall, y - 2)], [TILE_AIR; 2]);
        assert_eq!(w.tile(wall, y), TILE_STONE);
        let walk = w.wild_frame();
        assert_eq!((walk[11], walk[12], walk[13]), (5, before[12], dx));
        assert_ne!(walk[8], 84);
        stride(&mut w, wall);
        let station = w.wild_frame();
        assert_eq!(
            (station[11], station[12], station[26]),
            (10, before[12], 85)
        );
        claim(&mut w, 10, false);
        reopen(&mut w);
        assert_eq!(w.wild_frame()[12], if v == 82 { 0x3bf } else { 0x37f });
        assert_eq!(w.wild_frame()[22] & 16, 16);
        stride(&mut w, col);
        let cleared = w.wild_frame();
        assert_eq!((cleared[11], cleared[13]), (5, 0));
        assert_ne!(cleared[8], 84);
        println!("Oracle passage oath={v} from {col},{y} to {wall},{y} complete");
    }
}

// Follow the paid Android preparation, including the garden and the real
// mining time to take down its lamp. Never reload or reposition underground.
#[test]
fn nullbloom_returns_up_the_original_shaft_before_saving_at_home() {
    for idle in [56, 131, 231] {
        let key = WorldKey {
            seed: 1963716225,
            size: Size::Tiny,
            id: [81; 16],
        };
        let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
        wait(&mut w, idle);
        route(&mut w, 81, true, ROUTE.split_once("walk 318").unwrap().0);
        stride(&mut w, 317);
        tunnel(&mut w, 5);
        claim(&mut w, 5, true);
        let y = (w.y + 0.72).round() as i32;
        let before = w.wild_frame();
        assert_eq!(
            (before[11], before[13], before[8], before[26]),
            (5, 1, 84, 85)
        );
        assert!(wild(&mut w, 84));
        wait(&mut w, 1);
        let walk = w.wild_frame();
        assert_eq!((walk[11], walk[13], walk[8]), (5, 1, 80));
        let start = w.clock_ticks;
        stride(&mut w, 318);
        assert!(w.clock_ticks - start <= 12);
        assert_eq!((w.y + 0.72).round() as i32, y);
        assert_eq!((w.wild_frame()[11], w.wild_frame()[26]), (10, 85));
        claim(&mut w, 10, true);
        stride(&mut w, 317);
        rise(&mut w);
        stride(&mut w, 238);
        checkpoint(&w, "homecoming");
        let stock = w.inventory;
        reopen(&mut w);
        wait(&mut w, 20);
        checkpoint(&w, "reopened");
        assert_eq!(w.inventory, stock);
        assert_eq!(w.wild_frame()[12], 0x37f);
        println!("Nullbloom via 317,{y} idle={idle} home and reopened");
    }
}
