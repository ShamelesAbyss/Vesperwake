// SPDX-License-Identifier: Apache-2.0
//! Two paid milestones in one Tiny expedition. No granted mount or equipment.
use super::*;
use crate::ecosystem::EcologyState;
use std::sync::OnceLock;

const WARN: i32 = EcologyState::Telegraph as i32;
const RECOVER: i32 = EcologyState::Recover as i32;

fn walk(g: &mut EidolithRuntime, col: i32) {
    for _ in 0..700 {
        let w = g.vesper();
        let dx = f64::from(col) + 0.5 - w.x;
        if dx.abs() < 0.01 && w.is_grounded() {
            return;
        }
        let x = w.x;
        let axis = (dx / 0.11).clamp(-1., 1.);
        g.vesper_step_tick(axis, false);
        if dx.abs() >= 0.01 && g.vesper().is_grounded() && (g.vesper().x - x).abs() < 0.001 {
            g.vesper_step_tick(axis, true);
        }
    }
    panic!(
        "approach to {col} blocked at {},{}",
        g.vesper().x,
        g.vesper().y
    );
}

fn paid() -> &'static [u8] {
    static SADDLE: OnceLock<Vec<u8>> = OnceLock::new();
    SADDLE.get_or_init(|| {
        let mut g = EidolithRuntime::new(Default::default()).unwrap();
        let sid = g.vesper_decode(&equipped(142)).unwrap();
        assert!(!act(&mut g, sid, 260, 0));
        walk(&mut g, 47);
        for y in 2..=3 {
            for x in [46, 45] {
                for _ in 0..64 {
                    g.vesper_step_tick(0., false);
                    let tick = g.vesper().clock_ticks as u64;
                    match g.vesper_work_mine(sid, tick, x, y) {
                        MINE_WORKING => continue,
                        MINE_MINED => break,
                        other => panic!("cut {x},{y} returned {other}"),
                    }
                }
            }
        }
        assert_eq!(g.vesper().inventory[TILE_STONE as usize], 4);
        // Longpoint's world predates birth-bound Blight. Ring for Nullbloom.
        assert!(act(&mut g, sid, 81, 0));
        walk(&mut g, 98);
        for _ in 0..6 {
            g.vesper_step_tick(0., false);
        }
        assert!(act(&mut g, sid, 85, 0));
        for _ in 0..2300 {
            g.vesper_step_tick(0., false);
            let p = g.vesper().wild_frame();
            let (wait, verb) = match p[14] {
                1 => (16, if p[19] % 2 == 1 { 86 } else { 87 }),
                3 if p[8] == 88 => (12, 88),
                4 => break,
                5 => panic!("lost to the Regent"),
                _ => continue,
            };
            for _ in 0..wait {
                g.vesper_step_tick(0., false);
            }
            assert!(act(&mut g, sid, verb, 0));
        }
        assert!(act(&mut g, sid, 89, 0));
        assert!(act(&mut g, sid, 260, 0));
        // Use the eastern shelf to gain enough height to clear the western lip.
        for _ in 0..6 {
            g.vesper_step_tick(-1., false);
        }
        for i in 0..35 {
            g.vesper_step_tick(1., i == 0);
        }
        for _ in 0..40 {
            let x = g.vesper().x;
            if x <= 99.55 && g.vesper().is_grounded() {
                break;
            }
            g.vesper_step_tick(((99.5 - x) / 0.155).clamp(-1., 1.), false);
        }
        for i in 0..29 {
            g.vesper_step_tick(-1., i == 0);
        }
        assert!(act(&mut g, sid, 260, 0));
        walk(&mut g, 52);
        assert_eq!(g.presentation_page(96)[23], 1);
        assert_eq!(g.presentation_page(5)[21], 1);
        g.vesper_encode()
    })
}

fn approach(side: i32, wait: usize, strides: usize) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(paid()).unwrap();
    assert!(act(&mut g, sid, 260, 0));
    assert!(act(&mut g, sid, 258, 65536 - 100));
    for _ in 0..wait {
        g.vesper_step_tick(0., false);
    }
    for _ in 0..strides {
        g.vesper_step_tick(f64::from(side), false);
    }
    g
}

#[test]
fn courser_stops_one_ordinary_warning_for_one_normal_contact() {
    for side in [1, -1] {
        let mut g = approach(side, 10, 11);
        let sid = g.vesper().world_session_id;
        let (lead, flank) = if side > 0 { (8, 12) } else { (12, 8) };
        let before = scene(&g);
        assert_eq!((before[lead] >> 16, before[lead + 3]), (WARN, 40));
        let aim = (side * 100) << 16;
        assert!(act(&mut g, sid, 258, aim));
        let after = scene(&g);
        assert_eq!(
            g.presentation_page(96)[25..],
            [1010 * side, 0, 0],
            "x={} clock={} {:?} -> {:?}",
            g.vesper().x,
            g.vesper().clock_ticks,
            &before[..16],
            &after[..16]
        );
        assert_eq!(after[1..4], [0, 0, 2]);
        assert_eq!(after[lead] >> 16, RECOVER);
        assert_eq!(after[lead + 3], 17);
        assert_eq!(after[flank..flank + 4], before[flank..flank + 4]);
        assert_eq!(after[6], before[6] + 1);
        assert_eq!(after[7], before[7]);
        let mut control = approach(side, 10, 11);
        let other = control.vesper().world_session_id;
        assert!(act(&mut control, other, 258, aim | 30));
        let normal = scene(&control);
        assert_eq!(normal[lead] >> 16, WARN);
        assert_eq!(normal[lead + 3], after[lead + 3]);
        assert_eq!(normal[6], after[6]);
        assert_eq!(control.presentation_page(96)[25], 0);
        let save = g.vesper_encode();
        for age in 0..=10 {
            let left = 10 - age;
            let receipt = if left > 0 { side * (1000 + left) } else { 0 };
            assert_eq!(g.presentation_page(96)[25..], [receipt, 0, 0]);
            let p = scene(&g);
            assert_eq!(p[5] >> 16 & 255, left);
            assert_eq!(p[6], after[6]);
            assert_eq!(p[lead + 3], after[lead + 3]);
            assert_eq!(p[1], 0);
            if age == 10 {
                assert_eq!(scene(&control)[1], 1);
            }
            if left > 0 {
                assert!(!act(&mut g, sid, 258, aim));
                assert_eq!(g.presentation_page(96)[25], receipt);
            }
            g.vesper_step_tick(0., false);
            control.vesper_step_tick(0., false);
        }
        g.vesper_decode(&save).unwrap();
        let p = g.presentation_page(96);
        assert_eq!((p[16], p[23], p[25]), (0, 1, 0));
        assert_eq!(g.presentation_page(5)[21], 1);
        assert_eq!(g.vesper_encode(), save);
    }
}

#[test]
fn courser_never_claims_a_dead_or_already_committed_target() {
    // One step earlier the seeded critical is lethal. There is no second
    // contact, and no transfer of the broken warning to the surviving flank.
    let mut g = approach(1, 10, 10);
    let sid = g.vesper().world_session_id;
    let before = scene(&g);
    assert_eq!((before[8] >> 16, before[11]), (WARN, 40));
    assert!(act(&mut g, sid, 258, 100 << 16));
    let p = scene(&g);
    assert_eq!(p[3], 1);
    assert_eq!(p[8..12], before[12..16]);
    assert_eq!(p[6], before[6] + 1);
    assert_eq!(g.presentation_page(96)[25], 1030);

    let mut g = approach(1, 25, 10);
    let sid = g.vesper().world_session_id;
    let before = scene(&g);
    assert_eq!(before[1], 2);
    assert!(act(&mut g, sid, 258, 100 << 16));
    assert_eq!(g.presentation_page(96)[25], 1030);
    assert_eq!(scene(&g)[8..20], before[8..20]);
}

#[test]
fn courser_needs_the_real_stride_lane_and_original_warning() {
    for case in [
        "gap", "wall", "swapped", "flight", "crowd", "guard", "jump", "slow", "idle", "turn",
        "remount", "first", "tilt",
    ] {
        let mut g = approach(1, 10, 11);
        let sid = g.vesper().world_session_id;
        let tick = g.vesper().clock_ticks as u64;
        match case {
            "gap" => assert_eq!(g.vesper_work_mine(sid, tick, 55, 2), MINE_MINED),
            "wall" => assert_eq!(g.vesper_place(sid, tick, 55, 1, TILE_EARTH), PLACE_READY),
            // Only the ecosystem can replace or redirect an actor mid-warning.
            "swapped" => g.vesper_mut().leviathan.get_mut().unwrap().ecosystem.id[0] += 100,
            "flight" => {
                g.vesper_mut()
                    .leviathan
                    .get_mut()
                    .unwrap()
                    .ecosystem
                    .locomotion[0] = crate::ecosystem::LocomotionKind::Flight
            }
            "crowd" => g.vesper_mut().leviathan.get_mut().unwrap().ecosystem.x[1] = 55.8,
            "guard" => assert!(act(&mut g, sid, 262, 0)),
            "jump" | "slow" | "idle" | "turn" => {
                let axis = match case {
                    "slow" => 0.5,
                    "turn" => -1.,
                    _ => 0.,
                };
                g.vesper_step_tick(axis, case == "jump");
            }
            "remount" | "first" => {
                assert!(act(&mut g, sid, 260, 0));
                assert!(act(&mut g, sid, 260, 0));
                if case == "first" {
                    g.vesper_step_tick(1., false);
                }
            }
            "tilt" => {}
            _ => unreachable!(),
        }
        let before = scene(&g);
        assert_eq!(before[8] >> 16, WARN, "{case}");
        let aim = (100 << 16) | if case == "tilt" { 15 } else { 6 };
        assert!(act(&mut g, sid, 258, aim), "{case}");
        let p = scene(&g);
        let swing = matches!(case, "gap" | "wall" | "swapped" | "flight" | "crowd");
        assert_eq!(
            g.presentation_page(96)[25],
            if swing { 1030 } else { 0 },
            "{case}"
        );
        assert_eq!(p[8] >> 16, WARN, "{case}");
        let hits = match case {
            "wall" => 0,
            "crowd" => 2,
            _ => 1,
        };
        assert_eq!(p[6] - before[6], hits, "{case}");
    }
}

#[test]
fn courser_miss_has_a_bounded_pose_and_never_replays_after_dismount() {
    for side in [-1, 1] {
        let mut g = approach(side, 10, 11);
        let sid = g.vesper().world_session_id;
        let tick = g.vesper().clock_ticks as u64;
        let col = 52 + side * 3;
        assert_eq!(g.vesper_place(sid, tick, col, 1, TILE_EARTH), PLACE_READY);
        let before = scene(&g);
        assert!(act(&mut g, sid, 258, ((side * 100) << 16) | 14));
        assert_eq!(before[6..16], scene(&g)[6..16]);
        for age in 0..10 {
            assert_eq!(g.presentation_page(96)[25], side * (1030 - age));
            g.vesper_step_tick(0., false);
        }
        assert_eq!(g.presentation_page(96)[25], 0);

        let mut g = approach(side, 10, 11);
        let sid = g.vesper().world_session_id;
        assert!(act(&mut g, sid, 258, ((side * 100) << 16) | 14));
        assert_eq!(g.presentation_page(96)[25], side * 1010);
        assert!(act(&mut g, sid, 260, 0));
        assert_eq!(g.presentation_page(96)[25], 0);
        assert!(act(&mut g, sid, 260, 0));
        assert_eq!(g.presentation_page(96)[25], 0);
        assert_eq!(scene(&g)[5] >> 16 & 255, 10);
    }
}

#[test]
fn courser_never_stacks_with_the_original_spear_counter() {
    let mut g = approach(1, 10, 11);
    let sid = g.vesper().world_session_id;
    // Make this exact paid attack collide with a banked riposte. A
    // counter spends its own opening even if the ordinary strike was lethal.
    g.vesper_mut()
        .leviathan
        .get_mut()
        .unwrap()
        .player_combat
        .guard
        .counter_ready_ticks = 1;
    let before = scene(&g);
    assert_eq!(before[8] >> 16, WARN);
    assert_eq!(before[5] >> 8 & 255, 1);
    assert!(act(&mut g, sid, 258, 100 << 16));
    let after = scene(&g);
    assert_eq!(after[5] >> 8 & 255, 0);
    assert_eq!(after[6], before[6] + 1);
    assert_eq!(after[3], 1);
    assert_eq!(after[8..12], before[12..16]);
    assert_eq!(g.presentation_page(96)[25], 1030);
}
