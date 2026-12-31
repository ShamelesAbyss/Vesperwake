// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::roots::horizon::hike::settle;

mod feed;

fn light(w: &mut VesperWorld, side: i32) {
    w.step_tick(0., false);
    build(w, -19 - side, 43, TILE_LUMEN);
}

fn canopy(w: &VesperWorld, side: i32, active: bool) {
    let bytes = w.encode_save();
    let p = w.roots_frame(126);
    assert_eq!(&p[..15], &w.chandelier_frame()[..15]);
    if side == 0 {
        assert_eq!(&p[15..], &[0; 13]);
    } else {
        assert_eq!(
            &p[15..],
            &[
                0x5645_4c31,
                -19,
                44,
                side,
                -19 + 5 * side,
                34,
                36,
                -19 - side,
                43,
                1,
                15,
                w.clock_ticks.rem_euclid(240) as i32,
                i32::from(active),
            ]
        );
    }
    assert_eq!(w.velvetdeep_active(), active);
    assert_eq!(w.encode_save(), bytes);
}

// Three ordinary 40-focus throws drain the pooled 120. The first
// accepted fourth cast proves the live rate independently of VEL1.
fn fourth(w: &VesperWorld, tick: i32) {
    let mut w = reopen(w);
    let stock = (w.inventory, w.roots.timber, w.roots.hearth.coins);
    for step in 0..=tick {
        assert!(!w.starwell_active());
        assert_eq!(
            w.action_use(263, 0, -100),
            step < 3 || step == tick,
            "step {step}"
        );
        assert!(!w.action_use(263, 0, -100));
        w.step_tick(0., false);
    }
    assert_eq!(stock, (w.inventory, w.roots.timber, w.roots.hearth.coins));
}

#[test]
fn paid_canopy_survives_reopening_and_only_charges_under_its_six_columns() {
    let dark = host();
    canopy(&dark, 0, false);
    fourth(&dark, 40);
    for side in [-1, 1] {
        let mut w = reopen(&dark);
        light(&mut w, side);
        canopy(&w, side, true);
        fourth(&w, 20);
        let mut w = reopen(&w);
        w.step_tick(0., true);
        assert!(!w.is_grounded());
        canopy(&w, side, false);
        settle(&mut w);
        for offset in 0..=6 {
            walk(&mut w, -19 + side * offset);
            canopy(&w, side, offset < 6);
        }
        fourth(&w, 40);
        walk(&mut w, -19 + side * 5);
        fourth(&w, 20);
        walk(&mut w, -19);
        pick(&mut w, -19 - side, 43);
        canopy(&reopen(&w), 0, false);
        fourth(&w, 40);
        light(&mut w, side);
        canopy(&reopen(&w), side, true);
    }
}

#[test]
fn lacewing_keeps_its_cut_but_a_spent_host_can_never_recharge_again() {
    let mut w = host();
    light(&mut w, -1);
    walk(&mut w, -22);
    assert_eq!(west_tree(&w), 1 | 4 | 64);
    canopy(&w, -1, true);
    act(&mut w, 131);
    assert_eq!(w.inventory[4], 1);
    canopy(&reopen(&w), -1, true);
    walk(&mut w, -19);
    let mut bitten = reopen(&w);
    act(&mut bitten, 124);
    canopy(&reopen(&bitten), 0, false);
    act(&mut w, 131);
    assert_eq!(w.inventory[4], 2);
    assert!(w.is_placed_lumen(-18, 43));
    canopy(&reopen(&w), 0, false);
    fourth(&w, 40);
    walk(&mut w, -20);
    for _ in 0..33 * crate::vesper_world::HZ {
        w.step_tick(0., false);
    }
    let mut w = reopen(&w);
    assert_eq!(w.roots_frame(160)[9], 2);
    assert_eq!(flags(&w), 1 | 8);
    canopy(&w, 0, false);
    act(&mut w, 131);
    assert_eq!(w.inventory[4], 2);
}

#[test]
fn a_living_crown_feeds_the_neighbor_without_replacing_its_bracket() {
    use crate::vesper_world::HZ;
    let mut w = host();
    light(&mut w, -1);
    walk(&mut w, -22);
    let mut bare = reopen(&w);
    bare.step_tick(0., false);
    build(&mut bare, -20, 41, TILE_STONE);
    canopy(&bare, 0, false);
    canopy(&w, -1, true);
    for (trial, delays) in [(w, [16, 32]), (bare, [32, 16])] {
        assert_eq!(west_tree(&trial), 1 | 4 | 64);
        let p = trial.roots_frame(1);
        assert_eq!(&p[15..19], &[-22, 44, 2, 15]);
        let moss = trial.inventory[TILE_MOSS as usize];
        let mut trial = reopen(&trial);
        for (cut, seconds) in [1, 2].into_iter().zip(delays) {
            let start = trial.clock_ticks;
            let token = trial.roots_frame(1)[1] as u32;
            act(&mut trial, 131);
            assert_eq!(trial.inventory[4], 1);
            assert_eq!(trial.inventory[TILE_MOSS as usize], moss + 2 * cut);
            assert_eq!(trial.roots_frame(1)[24], p[24] - cut);
            assert_eq!(west_tree(&trial), 1 | 8);
            assert!(!trial.roots_use(trial.world_session_id, token, 131));
            // Change the roof after the first cut. The stored deadline
            // survives, then the next cut reads the new living shelter.
            if cut == 1 {
                if seconds == 16 {
                    trial.step_tick(0., false);
                    build(&mut trial, -20, 41, TILE_STONE);
                    canopy(&reopen(&trial), 0, false);
                } else {
                    pick(&mut trial, -20, 41);
                    canopy(&reopen(&trial), -1, true);
                }
            }
            walk(&mut trial, -23);
            trial = reopen(&trial);
            while trial.clock_ticks < start + seconds * HZ - 1 {
                trial.step_tick(0., false);
            }
            assert_eq!(trial.roots_frame(160)[16], 1);
            trial = reopen(&trial);
            for _ in 0..30 {
                trial.step_tick(0., false);
            }
            assert_eq!(trial.roots_frame(160)[16], 2);
            assert_eq!(west_tree(&trial), 1 | 8);
            walk(&mut trial, -22);
            assert!(trial.roots_frame(1)[3..7].contains(&131));
        }
    }
}

#[test]
fn original_lumen_at_the_far_edge_is_rock_but_an_edited_floor_is_not() {
    let mut w = host();
    light(&mut w, 1);
    walk(&mut w, -15);
    assert_eq!(w.tile(-14, 44), TILE_LUMEN);
    assert!(!w.is_placed_lumen(-14, 44));
    canopy(&w, 1, true);
    pick(&mut w, -14, 44);
    canopy(&reopen(&w), 0, false);
    w.step_tick(0., false);
    build(&mut w, -14, 44, TILE_STONE);
    canopy(&reopen(&w), 0, false);
    fourth(&w, 40);
}

#[test]
fn a_warm_view_never_hides_a_blocked_aisle_a_cut_floor_or_a_wet_crown() {
    use crate::catchments::Catchments;
    use crate::fluid::{FluidCell, FluidGrid, LIQUID_MAX};
    let mut w = host();
    light(&mut w, -1);
    let mut pixels = [0; 32 * 24];
    assert_eq!(w.sample_field(-30, 28, 32, 24, &mut pixels), pixels.len());
    assert!(w.view_proves_air(-24, 34, 10));
    let reads = w.river_view_stats();
    canopy(&w, -1, true);
    w.step_tick(0., false);
    build(&mut w, -20, 42, TILE_STONE);
    canopy(&w, 0, false);
    canopy(&reopen(&w), 0, false);
    fourth(&w, 40);
    pick(&mut w, -20, 42);
    canopy(&w, -1, true);
    pick(&mut w, -20, 44);
    canopy(&w, 0, false);
    w.step_tick(0., false);
    build(&mut w, -20, 44, TILE_STONE);
    canopy(&w, -1, true);
    assert_eq!(reads, w.river_view_stats());

    // Isolate the live overlay at the furthest corner. This chamber has
    // no native reservoir. A single test cell never enters a saved world.
    let mut grid = FluidGrid::new(17, 18);
    grid.set_fluid(0, 0, FluidCell::water(LIQUID_MAX));
    let water = grid.encode();
    let mut page = vec![1];
    page.extend((-24_i32).to_be_bytes());
    page.extend(34_i32.to_be_bytes());
    page.extend(1_u16.to_be_bytes());
    page.extend((water.len() as u32).to_be_bytes());
    page.extend(water);
    w.roots.drift.pools = Catchments::read(&page).unwrap();
    assert!(w.flowing(-24, 34));
    assert!(!w.velvetdeep_active());
    assert_eq!(&w.roots_frame(126)[15..], &[0; 13]);
    w.roots.drift.pools = Catchments::default();
    canopy(&w, -1, true);
}

#[test]
fn loomwood_requires_a_second_edge_on_the_rise_and_keeps_the_swept_motion() {
    const LOOM: i32 = 0x4c4f_4f4d;
    let dark = host();
    for side in [-1, 1] {
        let mut lit = reopen(&dark);
        light(&mut lit, side);
        walk(&mut lit, -19 + side * 2);
        let mut w = reopen(&lit);
        let stock = w.inventory;
        for tick in 1..=17 {
            w.step_tick(0., tick == 1);
            let ready = (7..=16).contains(&tick);
            assert_eq!(w.loomwood_ready(), ready, "tick {tick} vy {}", w.vy);
            assert_eq!(w.roots_frame(126)[27], if ready { LOOM } else { 0 });
            let mut fork = reopen(&w);
            assert_eq!(fork.loomwood_ready(), ready);
            let vy = fork.vy;
            fork.step_tick(0., true);
            let expected = if ready { -0.342 } else { vy + 0.018 };
            assert!((fork.vy - expected).abs() < 1e-7, "tick {tick}");
            if ready {
                for age in 0..24 {
                    assert!(!fork.loomwood_ready(), "second kick at age {age}");
                    fork.step_tick(0., age % 2 == 1);
                }
                assert_eq!(stock, fork.inventory);
            }
        }
        for blocked in [false, true] {
            let mut test = reopen(&lit);
            if blocked {
                test.edits.insert((-19 + side * 4, 40), TILE_STONE);
            }
            for i in 0..12 {
                test.step_tick(0., i == 0 || !blocked);
                assert!(!test.loomwood_ready());
            }
        }
    }
}
