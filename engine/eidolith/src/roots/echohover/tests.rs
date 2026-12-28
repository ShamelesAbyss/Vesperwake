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
