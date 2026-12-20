//! Integration proof for single-authority Rust `VesperWorld` + `BellTrial`:
//! - Exact world generation & flat-footing spawn (`begin`)
//! - Movement, jump, collision against Rust terrain
//! - Exact-once mining, crafting, and placement
//! - QA reject & stale-session negative controls leave terrain + inventory untouched
//! - Full Bell Below 3-resonance victory (`TELLS -> STAGGERED x2 -> QUIET`)
//! - Binary `VSPR` v3 save encode/decode round-trip + corruption rejection
use eidolith::vesper_world::{
    crc32_ieee, VesperWorld, BELL_QUIET, BELL_STAGGERED, BELL_TELLS, MINE_MINED, PLACE_READY,
    RECIPE_PRESS_STONE, TILE_AIR, TILE_EARTH, TILE_LUMEN, TILE_MOSS, TILE_STONE,
};

#[test]
fn full_rust_world_loop_save_reopen_and_negative_controls() {
    let mut w = VesperWorld::begin(237019, 1);
    let sx = w.x.floor() as i32;
    let sy = w.y.floor() as i32;
    let start_x = w.x;

    // 1. Move right & jump against Rust terrain.
    for _ in 0..8 {
        w.step_tick(1.0, false);
    }
    assert!(w.x > start_x + 0.5, "player must move right in Rust");
    w.step_tick(0.0, true);
    let jump_y = w.y;
    assert!(jump_y < sy as f64 + 0.0, "jump must lift player upward");
    for _ in 0..45 {
        w.step_tick(0.0, false);
    }
    assert!(w.is_grounded(), "player must land cleanly");

    // 2. Negative control: QA reject blocks mining without mutating tile or inventory.
    let mx = w.x.floor() as i32;
    let my = w.y.floor() as i32 + 1;
    let orig_tile = w.tile(mx, my);
    assert_eq!(orig_tile, TILE_MOSS);
    let orig_inv = w.inventory[usize::from(orig_tile)];
    w.qa_force_reject_edits = true;
    assert_ne!(w.work_mine(1, 1, mx, my), MINE_MINED);
    assert_eq!(w.tile(mx, my), orig_tile);
    assert_eq!(w.inventory[usize::from(orig_tile)], orig_inv);
    w.qa_force_reject_edits = false;

    // 3. Stale session rejected.
    assert_ne!(w.work_mine(999, 1, mx, my), MINE_MINED);
    assert_eq!(w.tile(mx, my), orig_tile);

    // 4. Advance one tick, then mine Moss (1 tick) and Earth directly below (5 ticks).
    w.step_tick(0.0, false);
    assert_eq!(w.work_mine(1, 10, mx, my), MINE_MINED);
    assert_eq!(w.tile(mx, my), TILE_AIR);
    assert_eq!(w.inventory[usize::from(TILE_MOSS)], 1);

    // Replay with same event_id must NOT mutate!
    assert!(!w.mine(1, 10, mx, my + 1));
    assert_eq!(w.tile(mx, my + 1), TILE_EARTH);

    // Mine 2 Earth blocks to craft 1 Stone.
    let earth_y = my + 1;
    let mut eid = 20u64;
    for ex in [mx - 1, mx + 1] {
        if w.tile(ex, my) == TILE_MOSS {
            w.step_tick(0.0, false);
            assert_eq!(w.work_mine(1, eid, ex, my), MINE_MINED);
            eid += 1;
        }
        assert_eq!(w.tile(ex, earth_y), TILE_EARTH);
        for _ in 0..4 {
            w.step_tick(0.0, false);
            w.work_mine(1, eid, ex, earth_y);
        }
        w.step_tick(0.0, false);
        assert_eq!(w.work_mine(1, eid, ex, earth_y), MINE_MINED);
        eid += 1;
    }
    assert!(w.inventory[usize::from(TILE_EARTH)] >= 2);
    assert!(w.craft(RECIPE_PRESS_STONE, 1));
    assert_eq!(w.inventory[usize::from(TILE_STONE)], 1);

    // 5. Negative control on placement: QA reject keeps AIR and keeps Stone.
    let place_x = sx + 2;
    let place_y = w.y.floor() as i32;
    assert_eq!(w.tile(place_x, place_y), TILE_AIR);
    w.qa_force_reject_edits = true;
    assert_ne!(w.place(1, eid, place_x, place_y, TILE_STONE), PLACE_READY);
    assert_eq!(w.tile(place_x, place_y), TILE_AIR);
    assert_eq!(w.inventory[usize::from(TILE_STONE)], 1);
    w.qa_force_reject_edits = false;

    // Accept placement once.
    assert_eq!(w.place(1, eid, place_x, place_y, TILE_STONE), PLACE_READY);
    assert_eq!(w.tile(place_x, place_y), TILE_STONE);
    assert_eq!(w.inventory[usize::from(TILE_STONE)], 0);

    // 6. Save/reopen round-trip matches exact state; corruption rejected.
    let bytes = w.encode_save();
    let reopened = VesperWorld::decode_save(&bytes, 2).expect("valid VSPR v3 save");
    assert_eq!(reopened.seed, w.seed);
    assert_eq!(reopened.x.to_bits(), w.x.to_bits());
    assert_eq!(reopened.y.to_bits(), w.y.to_bits());
    assert_eq!(reopened.clock_ticks, w.clock_ticks);
    assert_eq!(reopened.inventory, w.inventory);
    assert_eq!(reopened.tile(place_x, place_y), TILE_STONE);
    assert_eq!(reopened.tile(mx, my), TILE_AIR);

    let mut bad = bytes.clone();
    bad[12] ^= 0xFF;
    assert!(VesperWorld::decode_save(&bad, 3).is_err());
    assert!(VesperWorld::decode_save(&bytes[..20], 3).is_err());

    // 7. Viewport snapshot matches direct tile queries.
    let mut vp = [0u8; 9];
    assert_eq!(reopened.sample_viewport(place_x - 1, place_y - 1, 3, 3, &mut vp), 9);
    assert_eq!(vp[4], TILE_STONE);
    assert_eq!(crc32_ieee(b"123456789"), 0xCBF4_3926);
}

#[test]
fn bell_below_authoritative_three_resonance_victory() {
    let mut w = VesperWorld::begin(42, 1);
    let px = w.x.floor() as i32;
    let py = w.y.floor() as i32;
    // Place a Lumen lamp at (px + 2, py) so Bell at (px + 1, py) is fueled.
    w.inventory[usize::from(TILE_LUMEN)] = 1;
    let lamp_x = px + 2;
    let bell_x = px + 1;
    assert_eq!(w.place(1, 1, lamp_x, py, TILE_LUMEN), PLACE_READY);
    assert!(w.is_placed_lumen(lamp_x, py));
    // Re-position into same horizontal lane and begin trial (using direct start inside reach).
    assert!(w.bell_begin(bell_x, py, lamp_x, 20));

    let mut staggered = 0;
    let mut prev_state = -1;
    let mut quiet = false;
    let mut guard_pressed_this_tell = false;
    for _ in 0..400 {
        w.step_tick(0.0, false);
        let guard = w.bell.view.state == BELL_TELLS && w.bell.view.guard_window && !guard_pressed_this_tell;
        if guard {
            guard_pressed_this_tell = true;
        }
        let v = w.bell_tick(guard);
        if v.state == BELL_STAGGERED && prev_state != BELL_STAGGERED {
            staggered += 1;
            guard_pressed_this_tell = false;
        }
        prev_state = v.state;
        if v.state == BELL_QUIET {
            quiet = true;
            break;
        }
    }
    assert_eq!(staggered, 2);
    assert!(quiet, "Bell Below must reach QUIET after 3 guarded resonances");
}
