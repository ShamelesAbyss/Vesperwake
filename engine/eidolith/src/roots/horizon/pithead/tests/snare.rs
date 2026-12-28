// SPDX-License-Identifier: Apache-2.0
//! Mine the copper pick and the iron for a hooked polearm before facing the pair.
use super::anvil::{act, frame, patrol};
use super::*;
use crate::ecosystem::{EcologyState, LocomotionKind};
use crate::runtime::EidolithRuntime;

const EAST: i32 = 100 << 16;
const WARN: i32 = EcologyState::Telegraph as i32;
const RECOVER: i32 = EcologyState::Recover as i32;

fn hook() -> Vec<u8> {
    let (mut w, x, y) = reach(142, false);
    assert_eq!((x, y), (42, 17));
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    walk(&mut w, 40);
    for (col, row) in [(38, 15), (38, 16), (37, 16)] {
        pick(&mut w, col, row);
    }
    assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
    walk(&mut w, 44);
    pick(&mut w, 46, 15);
    pick(&mut w, 46, 16);
    assert_eq!((w.copper, w.iron), (0, 2));
    walk(&mut w, x);
    for (page, verb) in [(7, 241), (5, 212), (7, 244), (5, 212), (5, 213)] {
        let rev = w.roots_frame(page)[1] as u32;
        assert!(w.roots_use(w.world_session_id, rev, verb));
    }
    assert_eq!((w.roots.timber, w.iron, w.inventory[STONE]), (9, 0, 13));
    assert_eq!(w.roots_frame(5)[21], 15);
    for row in [15, 13, 11, 9, 7, 5, 3, 2] {
        climb(&mut w, x, row);
    }
    walk(&mut w, 52);
    assert_eq!((w.x, floor(&w)), (52.5, 2));
    w.encode_save()
}

#[test]
fn snare_catches_only_the_struck_hunter() {
    let bytes = hook();
    for (side, slot) in [(1, 0usize), (-1, 1)] {
        let mut g = patrol(&bytes, false, 20);
        let before = frame(&g);
        assert_eq!(&before[1..4], &[0, 0, 2]);
        assert_eq!([before[8] >> 16, before[12] >> 16], [WARN; 2]);
        let (i, j) = (8 + slot * 4, 12 - slot * 4);
        let sky = g.presentation_page(96);
        let stock = g.vesper().inventory;
        assert!(act(&mut g, 258, side * EAST));
        assert_eq!(g.presentation_page(96)[..25], sky[..25]);
        let save = g.vesper_encode();
        let mut shift = 0;
        for age in 0..=15 {
            let p = frame(&g);
            let bolt = usize::from(age == 15);
            assert_eq!(p[1..4], [bolt as i32, 0, 2]);
            let (target, flank) = (i + 6 * bolt, j + 6 * bolt);
            assert_eq!(p[target] >> 16, RECOVER);
            assert_eq!(p[target + 2..target + 4], [before[i + 2], 24]);
            assert_eq!(p[flank + 1..flank + 4], before[j + 1..j + 4]);
            assert_eq!(p[6..8], [before[6] + 1, before[7]]);
            assert_eq!(p[5] >> 8 & 65535, (15 - age) << 8);
            let moved = (before[i + 1] - p[target + 1]) * side;
            if (1..=10).contains(&age) {
                assert!((1..=20).contains(&(moved - shift)));
            } else {
                assert_eq!(moved, shift);
            }
            shift = moved;
            let cue = if age == 15 {
                0
            } else {
                side * (915 + 32 * slot as i32 - age)
            };
            assert_eq!(g.presentation_page(96)[25..], [cue, 0, 0]);
            if age < 15 {
                assert_eq!(p[flank] >> 16, WARN);
                assert!(!act(&mut g, 258, side * EAST));
                assert_eq!(frame(&g), p);
                g.vesper_step_tick(0., false);
            }
        }
        assert!((105..=106).contains(&shift));
        // The hunter is still a normal target once this swing recovers.
        assert!(act(&mut g, 258, side * EAST));
        assert_eq!(frame(&g)[6], before[6] + 2);
        assert_eq!(g.presentation_page(96)[25], 0);
        g.vesper_decode(&save).unwrap();
        assert_eq!(g.vesper_encode(), save);
        assert_eq!(g.vesper().inventory, stock);
        assert_eq!(g.vesper().roots_frame(5)[21], 15);
        assert_eq!(g.presentation_page(96)[25..], [0; 3]);
        assert_eq!(frame(&g)[3], 0);
    }
}

fn break_lane(g: &mut EidolithRuntime, case: &str) {
    let sid = g.vesper().world_session_id;
    let tick = g.vesper().clock_ticks as u64;
    match case {
        "gap" => assert_eq!(g.vesper_work_mine(sid, tick, 54, 2), MINE_MINED),
        "wall" => assert_eq!(g.vesper_place(sid, tick, 54, 1, TILE_STONE), PLACE_READY),
        "guard" => assert!(act(g, 262, 0)),
        "jump" => {
            g.vesper_step_tick(0., true);
        }
        // Adversarial pair changes cannot be requested from the hero's controls.
        "swapped" => g.vesper_mut().leviathan.get_mut().unwrap().ecosystem.id[0] += 100,
        "flight" => {
            g.vesper_mut()
                .leviathan
                .get_mut()
                .unwrap()
                .ecosystem
                .locomotion[0] = LocomotionKind::Flight
        }
        "body" => g.vesper_mut().leviathan.get_mut().unwrap().ecosystem.x[1] = 54.5,
        "dead" => g.vesper_mut().leviathan.get_mut().unwrap().ecosystem.alive[0] = false,
        _ => panic!("unknown fixture {case}"),
    }
}

#[test]
fn snare_requires_a_clear_uncommitted_warning_and_a_single_aimed_hit() {
    let bytes = hook();
    for case in [
        "gap", "wall", "guard", "jump", "swapped", "flight", "body", "miss", "tilt", "close",
        "late",
    ] {
        let mut g = patrol(&bytes, false, if case == "late" { 35 } else { 20 });
        let aim = match case {
            "miss" => 65536 - 100,
            "tilt" => EAST | 40,
            "close" => {
                for _ in 0..5 {
                    g.vesper_step_tick(1., false);
                }
                EAST
            }
            "late" => EAST,
            _ => {
                break_lane(&mut g, case);
                EAST
            }
        };
        let before = frame(&g);
        let hits = match case {
            "wall" | "miss" => 0,
            "body" => 2,
            _ => 1,
        };
        assert_eq!(before[1], if case == "late" { 2 } else { 0 });
        assert!(act(&mut g, 258, aim));
        let after = frame(&g);
        assert_eq!(after[6], before[6] + hits, "{case}");
        assert_eq!(after[1..4], before[1..4], "{case}");
        if case == "late" {
            assert_eq!(&after[8..20], &before[8..20]);
        }
        assert_eq!(g.presentation_page(96)[25..], [0; 3], "{case}");
        if case == "tilt" {
            assert_eq!((after[8] >> 16, after[11]), (RECOVER, 24));
            for _ in 0..10 {
                g.vesper_step_tick(0., false);
            }
            assert_eq!(before[9] - frame(&g)[9], 26);
        }
    }
}

#[test]
fn snare_stops_if_the_lane_or_the_hunter_changes_and_rebases_only_a_live_slot() {
    let bytes = hook();
    for case in ["gap", "wall", "swapped", "body", "dead", "flight"] {
        let mut g = patrol(&bytes, false, 20);
        assert!(act(&mut g, 258, EAST));
        g.vesper_step_tick(0., false);
        assert_eq!(g.presentation_page(96)[25], 914);
        let x = frame(&g)[9];
        break_lane(&mut g, case);
        assert_eq!(g.presentation_page(96)[25], 0, "{case}");
        for _ in 0..9 {
            g.vesper_step_tick(0., false);
            assert_eq!(g.presentation_page(96)[25], 0, "{case}");
            if case != "dead" {
                assert_eq!(frame(&g)[9], x, "{case}");
            }
        }
    }
    let mut g = patrol(&bytes, false, 20);
    assert!(act(&mut g, 258, -EAST));
    assert_eq!(g.presentation_page(96)[25], -947);
    break_lane(&mut g, "dead");
    assert_eq!(frame(&g)[3], 1);
    assert_eq!(g.presentation_page(96)[25], -915);
}

#[test]
fn snare_does_not_steal_a_counter_or_a_committed_read() {
    let bytes = hook();
    let mut g = patrol(&bytes, true, 105);
    assert_eq!(frame(&g)[5] >> 8 & 255, 50);
    assert_eq!(frame(&g)[8] >> 16, WARN);
    assert!(act(&mut g, 258, EAST));
    assert_eq!(frame(&g)[5] >> 8 & 255, 0);
    assert_eq!(g.presentation_page(96)[25], 0);

    // Eight actual strides during the warning make the far hunter lead
    // the moving hero. It is still in hook reach, on the same dry floor.
    let mut g = patrol(&bytes, false, 17);
    assert_eq!(frame(&g)[8] >> 16, WARN);
    for _ in 0..8 {
        g.vesper_step_tick(-1., false);
    }
    let e = &g.vesper().leviathan.get().unwrap().ecosystem;
    assert_eq!(e.state[0], EcologyState::Telegraph);
    assert!(e.state_ticks[0] > 18);
    assert!((3.25..=5.4).contains(&(e.x[0] - g.vesper().x as f32)));
    assert!(act(&mut g, 258, EAST));
    assert_eq!(frame(&g)[6], 1);
    assert_eq!(g.presentation_page(96)[25], 0);
}

#[test]
fn snare_clamps_the_pull_at_a_moving_heros_standoff() {
    let mut g = patrol(&hook(), false, 20);
    assert!(act(&mut g, 258, EAST));
    let mut gap = 0.;
    for age in 1..=10 {
        g.vesper_step_tick(if age <= 8 { 0.55 } else { 0. }, false);
        let w = g.vesper();
        let e = &w.leviathan.get().unwrap().ecosystem;
        gap = e.x[0] - w.x as f32;
        assert!(gap >= 1.5);
        assert_eq!(g.presentation_page(96)[25], 915 - age);
    }
    assert!((gap - 1.5).abs() < 0.001);
}
