// SPDX-License-Identifier: Apache-2.0
//! Carry the iron from Echohover and Chorusglass back to a living orchard.
use super::*;
use crate::runtime::EidolithRuntime;

fn prepared() -> &'static [u8] {
    static READY: OnceLock<Vec<u8>> = OnceLock::new();
    READY.get_or_init(|| {
        let mut w = paid_hook();
        pick(&mut w, 221, 52);
        walk(&mut w, 219);
        pick(&mut w, 218, 49);
        walk(&mut w, 214);
        let mut w = reopen(&w);
        assert_eq!((w.iron, w.inventory[3], w.inventory[4]), (1, 27, 5));
        walk(&mut w, 213);
        for y in (7..=49).rev().step_by(2).chain([6]) {
            climb(&mut w, 213, y);
        }
        assert_eq!((w.inventory[3], floor(&w)), (4, 6));
        let p = w.roots_frame(119);
        assert_eq!(p[4..6], [211, 6]);
        assert_eq!(p[22] & 1, 1);
        walk(&mut w, 211);
        w.step_tick(0., false);
        build(&mut w, 213, 2, TILE_LUMEN);
        walk(&mut w, 213);
        let use_tree = |w: &mut VesperWorld, verb| {
            let p = w.roots_frame(1);
            assert!(p[3..7].contains(&verb), "{verb} {p:?}");
            assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
        };
        assert_eq!(w.roots_frame(1)[15], 214);
        for _ in 0..w.roots_frame(1)[19] {
            use_tree(&mut w, 124);
            for _ in 0..15 {
                w.step_tick(0., false);
            }
        }
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        use_tree(&mut w, 125);
        use_tree(&mut w, 126);
        let mut w = reopen(&w);
        assert_eq!(w.roots_frame(125)[0], 0x4e4a5231);
        walk(&mut w, 52);
        assert_eq!((w.x, floor(&w), w.roots_frame(5)[21]), (52.5, 2, 15));
        assert_eq!(w.tile(96, 5), TILE_STONE);
        assert_eq!((w.inventory[3], w.inventory[4], w.roots.timber), (3, 4, 19));
        w.encode_save()
    })
}

fn attack(g: &mut EidolithRuntime, aim: i32) -> bool {
    let w = g.vesper();
    g.road_use(w.world_session_id, w.wild_frame()[10] as u32, 258, aim)
}

fn flight(side: i32, wait: usize, strides: usize) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    g.vesper_decode(prepared()).unwrap();
    assert!(attack(&mut g, 65436));
    for _ in 0..wait {
        g.vesper_step_tick(0., false);
    }
    for i in 0..19 {
        g.vesper_step_tick(
            if i < strides { f64::from(side) } else { 0. },
            i == 0 || i == 17,
        );
    }
    assert!(g.vesper().gliding);
    g
}

fn strike(side: i32) -> i32 {
    ((side * 70) << 16) | 70
}

fn frame(g: &EidolithRuntime) -> [i32; 640] {
    let mut p = [0; 640];
    g.vesper().read_leviathan_frame(&mut p);
    p
}

fn caught() -> EidolithRuntime {
    let mut g = flight(1, 0, 12);
    assert!(attack(&mut g, strike(1)));
    assert_eq!(g.presentation_page(96)[25], 1215);
    g
}

#[test]
fn wingover_carries_a_paid_hook_over_either_hunter_without_another_hit() {
    for (side, slot) in [(1, 0usize), (-1, 1)] {
        let mut g = flight(side, 0, 12);
        let mut flat = flight(side, 0, 12);
        let (target, other) = (8 + slot * 4, 12 - slot * 4);
        let before = frame(&g);
        let x = g.vesper().x;
        let dx = f64::from(side);
        assert_eq!(before[target] >> 16, 7);
        assert_eq!(before[target + 3], 40);
        assert!(attack(&mut g, strike(side)));
        // An ordinary horizontal sweep still makes the same single hit,
        // interrupts the warning, and applies the identical hook recoil.
        assert!(attack(&mut flat, (side * 100) << 16));
        assert_eq!(frame(&g), frame(&flat));
        assert_eq!(g.vesper_encode(), flat.vesper_encode());
        assert!(g.vesper().swoop.spent && !flat.vesper().swoop.spent);
        for age in 0..=15 {
            let p = frame(&g);
            let w = g.vesper();
            assert_eq!(p[1..4], [0, 0, 2]);
            assert_eq!(p[target] >> 16, 9);
            assert_eq!(p[target + 3], 22);
            assert_eq!(p[other + 3], 40);
            assert_eq!(p[6..8], [before[6] + 1, before[7]]);
            assert_eq!(p[5] >> 16 & 255, 15 - age);
            assert_eq!(w.inventory, flat.vesper().inventory);
            assert_eq!(w.y, flat.vesper().y);
            assert!(w.gliding && !w.blocked(w.x, w.y));
            assert!(((w.x - x) * dx - f64::from(age) * 0.23).abs() < 1e-6);
            assert!(((flat.vesper().x - x) * dx - f64::from(age) * 0.11).abs() < 1e-6);
            let cue = if age == 15 {
                0
            } else {
                side * (1215 + 32 * slot as i32 - age)
            };
            assert_eq!(g.presentation_page(96)[25..], [cue, 0, 0]);
            assert_eq!(flat.presentation_page(96)[25], 0);
            if age == 15 {
                assert!((w.x - f64::from(p[target + 1]) / 64.) * dx > 0.9);
                assert!((flat.vesper().x - f64::from(frame(&flat)[target + 1]) / 64.) * dx < 0.);
                break;
            }
            assert!(!attack(&mut g, strike(side)));
            assert_eq!(frame(&g), p);
            g.vesper_step_tick(dx, false);
            flat.vesper_step_tick(dx, false);
        }
    }
}

#[test]
fn wingover_returns_control_immediately_on_release_reversal_fold_and_guard() {
    for (axis, fold, guard, down) in [
        (0., false, false, false),
        (-1., false, false, false),
        (1., true, false, false),
        (1., false, true, false),
        (1., false, false, true),
    ] {
        let mut g = caught();
        let x = g.vesper().x;
        g.vesper_step_tick(0.5, false);
        assert!((g.vesper().x - x - 0.115).abs() < 1e-6);
        if guard || down {
            let w = g.vesper();
            let (revision, verb, aim) = if guard {
                (w.wild_frame()[10] as u32, 262, 0)
            } else {
                (w.clock_ticks as u32, 264, 1)
            };
            assert!(g.road_use(w.world_session_id, revision, verb, aim));
        }
        g.vesper_step_tick(axis, fold);
        let at = g.vesper().x;
        assert!((at - x - 0.115 - axis * 0.11).abs() < 1e-6);
        assert_eq!(g.presentation_page(96)[25], 0);
        assert_eq!(g.vesper().gliding, !fold && !down);
        g.vesper_step_tick(1., false);
        assert!((g.vesper().x - at - 0.11).abs() < 1e-6);
        assert_eq!(g.presentation_page(96)[25], 0);
        assert!(g.vesper().swoop.spent);
    }
}

#[test]
fn wingover_rejects_a_short_late_or_spent_catch_and_never_retargets() {
    for (wait, strides, spent) in [(0, 18, false), (14, 12, false), (0, 12, true)] {
        let mut g = flight(1, wait, strides);
        g.vesper_mut().swoop.spent = spent;
        let before = frame(&g);
        let bolts = usize::from(wait == 14);
        assert_eq!(before[1..4], [bolts as i32, 0, 2]);
        assert_eq!(before[11 + 6 * bolts], 40);
        assert!(attack(&mut g, strike(1)));
        let after = frame(&g);
        assert_eq!(before[1..4], after[1..4]);
        assert_eq!(before[8..8 + 6 * bolts], after[8..8 + 6 * bolts]);
        assert_eq!(after[11 + 6 * bolts], 22);
        assert_eq!(g.presentation_page(96)[25], 0);
        assert_eq!(g.vesper().swoop.spent, spent);
    }
    let mut g = caught();
    let x = g.vesper().x;
    g.vesper_mut().leviathan.get_mut().unwrap().ecosystem.id[0] += 10;
    assert_eq!(g.presentation_page(96)[25], 0);
    g.vesper_step_tick(1., false);
    assert!((g.vesper().x - x - 0.11).abs() < 1e-6);
    g.vesper_mut().leviathan.get_mut().unwrap().ecosystem.id[0] -= 10;
    assert_eq!(g.presentation_page(96)[25], 0);
}

#[test]
fn wingover_cannot_pass_a_new_wall_or_bank_the_catch_across_a_cold_reopen() {
    let mut g = caught();
    build(g.vesper_mut(), 55, -2, TILE_STONE);
    for _ in 0..5 {
        g.vesper_step_tick(1., false);
        let w = g.vesper();
        assert!(!w.blocked(w.x, w.y) && w.x + 0.28 < 55.);
    }
    assert_eq!(g.presentation_page(96)[25], 0);
    let mut g = caught();
    g.vesper_step_tick(1., false);
    let data = g.vesper_encode();
    let mut cold = EidolithRuntime::new(Default::default()).unwrap();
    cold.vesper_decode(&data).unwrap();
    assert_eq!(cold.vesper_encode(), data);
    assert_eq!(cold.presentation_page(96)[25], 0);
    assert_eq!(cold.vesper().roots_frame(5)[21], 15);
    assert!(cold.vesper().swoop.spent && !cold.vesper().gliding);
    let x = cold.vesper().x;
    cold.vesper_step_tick(1., true);
    assert!(cold.vesper().gliding && cold.vesper().swoop.spent);
    assert!((cold.vesper().x - x - 0.11).abs() < 1e-6);
    for _ in 0..65 {
        if cold.vesper().is_grounded() {
            break;
        }
        cold.vesper_step_tick(0., false);
    }
    assert!(cold.vesper().is_grounded() && !cold.vesper().swoop.spent);
}
