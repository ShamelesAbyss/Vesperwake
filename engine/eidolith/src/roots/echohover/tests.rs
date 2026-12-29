// SPDX-License-Identifier: Apache-2.0
use super::ECH1;
use crate::{roots::horizon::hike::*, vesper_world::*};

fn paid(side: i32) -> VesperWorld {
    let (mut w, _, x) = trade_for_light(142);
    assert_eq!(x, 42);
    walk(&mut w, x);
    for y in 2..=12 {
        assert_eq!(floor(&w), y);
        pick(&mut w, x, y);
        settle(&mut w);
    }
    assert_eq!(floor(&w), 13);
    for d in 1..=2 {
        for y in 10..=12 {
            pick(&mut w, x - side * d, y);
        }
    }
    assert_eq!(w.inventory[3..5], [16, 2]);
    assert_eq!(w.roots_frame(126)[15..], [0; 13]);
    w.step_tick(0., false);
    build(&mut w, x - 2 * side, 12, TILE_LUMEN);
    assert_eq!(w.inventory[3..5], [16, 1]);
    w
}

fn route(w: &VesperWorld, side: i32) {
    let p = w.roots_frame(126);
    assert_eq!(p[..15], w.chandelier_frame()[..15]);
    let phase = w.clock_ticks.rem_euclid(240) as i32;
    assert_eq!(
        p[15..],
        [
            ECH1,
            42,
            13,
            side,
            42 - 2 * side,
            12,
            17,
            side,
            42 + 2 * side,
            10,
            0,
            phase,
            1
        ]
    );
}

#[test]
fn paid_echohover_is_a_real_pick_drop_and_walk_in_either_direction() {
    for side in [-1, 1] {
        let mut w = paid(side);
        route(&w, side);
        let saved = w.encode_save();
        w = reopen(&w);
        route(&w, side);
        assert_eq!(w.encode_save(), saved);
        let epoch = w.terrain_epoch;
        pick(&mut w, 42, 13);
        assert_eq!(w.terrain_epoch, epoch + 1);
        assert_eq!(w.inventory[3..5], [17, 1]);
        assert_eq!(w.roots_frame(126)[15..], [0; 13]);
        settle(&mut w);
        assert_eq!(floor(&w), 17);
        assert!(!w.wading_at_feet());
        let ledge = 42 + side * 2;
        walk(&mut w, ledge);
        assert_eq!(floor(&w), 17);
        assert!(!w.wading_at_feet());
        assert!(w.is_grounded() && w.is_placed_lumen(42 - 2 * side, 12));
        let after = reopen(&w);
        assert_eq!(after.tile(42, 13), TILE_AIR);
        assert_eq!(after.roots_frame(126)[15..], [0; 13]);
        assert_eq!(after.encode_save(), w.encode_save());
    }
}

#[test]
fn echohover_finds_unmodified_natural_cave_pairs() {
    // Geometry probes only. Sample generated cave floors and put one
    // light in the original air. No player cuts above or below the plug.
    for (seed, x, y, side, bottom, exit) in
        [(37, 68, -29, 1, -24, -1), (12, -183, 102, -1, 108, -1)]
    {
        let mut w = landing(seed);
        let lamp = x - 2 * side;
        assert_eq!(w.tile(lamp, y - 1), TILE_AIR);
        w.x = f64::from(x) + 0.5;
        w.y = f64::from(y) - 0.72;
        assert!(w.is_grounded());
        assert!(w.change_tile(lamp, y - 1, TILE_LUMEN));
        let p = w.roots_frame(126);
        assert_eq!(
            p[15..25],
            [
                ECH1,
                x,
                y,
                side,
                lamp,
                y - 1,
                bottom,
                exit,
                x + 2 * exit,
                y - 4
            ],
            "{seed}"
        );
        assert_eq!(p[27], 1);
    }
}

#[test]
fn echohover_rereads_lamp_perch_and_dry_landing_after_every_edit() {
    let mut w = paid(1);
    let mut pixels = [0; 16 * 16];
    assert_eq!(w.sample_field(34, 6, 16, 16, &mut pixels), pixels.len());
    route(&w, 1);
    let dark = |w: &VesperWorld| assert_eq!(w.roots_frame(126)[15..], [0; 13]);
    let mut occupied = w.roots_frame(126);
    occupied[15] = 0x5645_4c31;
    let snapshot = occupied;
    w.echohover_frame(&mut occupied);
    assert_eq!(occupied, snapshot);

    pick(&mut w, 40, 12);
    dark(&w);
    w.step_tick(0., false);
    build(&mut w, 40, 12, TILE_LUMEN);
    route(&w, 1);
    // A blocked flight, a roof over the drop or a filled landing are
    // visible immediately, including after a save in the obstructed state.
    for (x, y) in [(41, 10), (41, 12), (42, 14), (42, 16)] {
        w.step_tick(0., false);
        build(&mut w, x, y, TILE_STONE);
        dark(&w);
        dark(&reopen(&w));
        pick(&mut w, x, y);
        route(&w, 1);
    }
    // One blocked exit leaves an alternate dry route. Neither blocked
    // exit may be advertised as a walkable ledge.
    w.step_tick(0., false);
    build(&mut w, 44, 15, TILE_STONE);
    assert_eq!(w.roots_frame(126)[22..24], [-1, 40]);
    w.step_tick(0., false);
    build(&mut w, 40, 15, TILE_STONE);
    dark(&w);
}

#[test]
fn echohover_never_dives_into_floodwater_or_a_constructed_cave() {
    use crate::catchments::Catchments;
    use crate::fluid::{FluidCell, FluidGrid, LIQUID_MAX};
    let mut w = paid(-1);
    // No surface reservoir exists in this starter pit. Isolate a single
    // live water cell in the flight path, shaft and landing respectively.
    for (x, y) in [(43_i32, 11_i32), (42, 14), (42, 16)] {
        let mut grid = FluidGrid::new(17, 18);
        grid.set_fluid(0, 0, FluidCell::water(LIQUID_MAX));
        let water = grid.encode();
        let mut page = vec![1];
        page.extend(x.to_be_bytes());
        page.extend(y.to_be_bytes());
        page.extend(1_u16.to_be_bytes());
        page.extend((water.len() as u32).to_be_bytes());
        page.extend(water);
        w.roots.drift.pools = Catchments::read(&page).unwrap();
        assert!(w.flowing(x, y));
        assert_eq!(w.roots_frame(126)[15..], [0; 13]);
        w.roots.drift.pools = Catchments::default();
        route(&w, -1);
    }
    // A second paid light filling the aperture cannot replace natural stone.
    walk(&mut w, 43);
    pick(&mut w, 42, 13);
    w.step_tick(0., false);
    build(&mut w, 42, 13, TILE_LUMEN);
    assert_eq!(w.roots_frame(126)[15..], [0; 13]);
}

fn twins(side: i32) -> VesperWorld {
    let mut w = paid(side);
    for i in 1..=2 {
        for row in (10..=12).rev() {
            pick(&mut w, 42 + side * i, row);
        }
    }
    w.step_tick(0., false);
    build(&mut w, 42 + 2 * side, 12, TILE_LUMEN);
    pick(&mut w, 42, 13);
    settle(&mut w);
    assert_eq!(floor(&w), 17);
    w
}

#[test]
fn belfry_escapes_through_a_paid_opening_in_either_direction() {
    for d in [-1, 1] {
        let w = twins(d);
        let p = w.roots_frame(126);
        assert!(w.belfry_ready(), "{p:?}");
        assert_eq!(&p[15..22], &[0x42464c31, 42, 13, 17, 40, 44, 12]);
        assert_eq!(p[23], 1);
        let old = w.encode_save();
        let mut w = reopen(&w);
        assert_eq!(old, w.encode_save());
        let stock = w.inventory;
        w.step_tick(0., true);
        assert!((w.vy + 0.402).abs() < 0.0001);
        for _ in 0..48 {
            let steer = if w.y < 12.28 && (w.x - 42.5).abs() < 0.9 {
                f64::from(d)
            } else {
                0.
            };
            w.step_tick(steer, false);
            if w.is_grounded() {
                break;
            }
        }
        assert_eq!(floor(&w), 13);
        assert_eq!(w.x.floor() as i32, 42 + d);
        assert_eq!(w.inventory, stock);
        assert_eq!(reopen(&w).encode_save(), w.encode_save());
    }
}

#[test]
fn belfry_requires_payment_a_centered_jump_and_two_live_ledges() {
    let lit = twins(1);
    let mut single = paid(1);
    pick(&mut single, 42, 13);
    settle(&mut single);
    assert!(!single.belfry_ready());
    single.step_tick(0., true);
    assert!((single.vy + 0.282).abs() < 1e-6);
    for (x, y) in [
        (40, 12),
        (44, 12),
        (41, 12),
        (43, 11),
        (42, 13),
        (42, 14),
        (41, 15),
        (44, 16),
    ] {
        let mut altered = reopen(&lit);
        let tile = if altered.tile(x, y) == TILE_LUMEN {
            TILE_AIR
        } else {
            TILE_STONE
        };
        assert!(altered.change_tile(x, y, tile));
        assert!(!altered.belfry_ready());
        assert_ne!(altered.roots_frame(126)[15], 0x42464c31);
        let mut cold = reopen(&altered);
        assert!(!cold.belfry_ready());
        cold.step_tick(0., true);
        assert!((cold.vy + 0.282).abs() < 1e-6);
    }
    let mut off = reopen(&lit);
    walk(&mut off, 43);
    assert_eq!(off.roots_frame(126)[15], 0x42464c31);
    assert_eq!(off.roots_frame(126)[23], 0);
    off.step_tick(0., true);
    assert!((off.vy + 0.282).abs() < 1e-6);
    let mut drifting = reopen(&lit);
    drifting.step_tick(1., false);
    assert!(drifting.belfry_ready());
    drifting.step_tick(1., true);
    assert!((drifting.vy + 0.282).abs() < 1e-6);
    let mut occupied = [9; 28];
    lit.belfry_frame(&mut occupied);
    assert_eq!(occupied, [9; 28]);
}

#[test]
fn belfry_keeps_the_sweep_and_never_stores_a_second_jump() {
    let mut w = twins(-1);
    let before = w.encode_save();
    for _ in 0..120 {
        assert!(w.belfry_ready());
        assert_eq!(w.roots_frame(126)[23], 1);
    }
    assert_eq!(before, w.encode_save());
    w.step_tick(0., true);
    let mut restored = reopen(&w);
    assert!(!restored.belfry_ready());
    restored.step_tick(0., true);
    assert!(restored.vy > -0.30);
    let mut peak = w.y;
    for _ in 0..80 {
        w.step_tick(0., true);
        peak = peak.min(w.y);
    }
    assert!((11.3..12.25).contains(&peak), "{peak}");
    assert!(w.is_grounded() && floor(&w) == 17);
    assert!(!w.belfry_ready());
    w.step_tick(0., false);
    assert!(w.belfry_ready());
    w.wild.action.down_held = true;
    assert!(!w.belfry_ready());
    w.wild.action.down_held = false;
    w.wild.action.guard = 1;
    assert!(!w.belfry_ready());
}
