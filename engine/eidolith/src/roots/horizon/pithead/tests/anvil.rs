// SPDX-License-Identifier: Apache-2.0
//! Twelve cuts in the pit pay for a bench, a Maul and the climb home.
use super::*;
use crate::ecosystem::EcologyState;
use crate::runtime::EidolithRuntime;

const WARNING: i32 = EcologyState::Telegraph as i32;
const RECOVER: i32 = EcologyState::Recover as i32;
const UP: i32 = 65536 - 100;
const EAST: i32 = 100 << 16;

fn maul() -> Vec<u8> {
    let (mut w, x, y) = reach(142, false);
    assert_eq!((x, y), (42, 17));
    assert_eq!((w.roots.timber, w.inventory[STONE]), (12, 12));
    for (page, verb) in [(7, 241), (5, 212), (7, 245), (5, 212), (5, 213)] {
        let rev = w.roots_frame(page)[1] as u32;
        assert!(w.roots_use(w.world_session_id, rev, verb));
    }
    assert_eq!((w.roots.timber, w.inventory[STONE]), (8, 8));
    assert_eq!(w.roots_frame(5)[21], 16);
    for row in [15, 13, 11, 9, 7, 5, 3, 2] {
        climb(&mut w, x, row);
    }
    assert_eq!(w.inventory[STONE], 0);
    walk(&mut w, 52);
    assert_eq!((w.x, floor(&w)), (52.5, 2));
    w.encode_save()
}

fn act(g: &mut EidolithRuntime, verb: i32, aim: i32) -> bool {
    let sid = g.vesper().world_session_id;
    let rev = g.vesper().wild_frame()[10] as u32;
    g.road_use(sid, rev, verb, aim)
}

fn frame(g: &EidolithRuntime) -> [i32; 640] {
    let mut p = [0; 640];
    let used = g.vesper().read_leviathan_frame(&mut p);
    assert_eq!(used, 8 + (p[1] * 6 + p[2] * 3 + p[3] * 4) as usize);
    p
}

fn patrol(bytes: &[u8], parry: bool, ticks: usize) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    g.vesper_decode(bytes).unwrap();
    assert!(act(&mut g, 258, UP));
    for tick in 1..=ticks {
        g.vesper_step_tick(0., false);
        if tick == 64 && parry {
            assert!(act(&mut g, 262, 0));
        }
        if tick == 65 {
            assert_eq!(frame(&g)[5] >> 8 & 255, if parry { 90 } else { 0 });
        }
    }
    g
}

#[test]
fn anvil_counter_spoils_the_flank_without_a_second_hit() {
    let earned = maul();
    for (aim, flank) in [(EAST, 12), (-EAST, 8)] {
        let mut g = patrol(&earned, true, 105);
        let before = frame(&g);
        assert_eq!(&before[1..4], &[0, 0, 2]);
        assert_eq!(before[5] >> 8 & 255, 50);
        assert_eq!([before[8] >> 16, before[12] >> 16], [WARNING; 2]);
        assert!(act(&mut g, 258, aim));
        let after = frame(&g);
        assert_eq!(&after[1..4], &[0, 0, 1]);
        assert_eq!(after[5] >> 8 & 65535, 20 << 8);
        assert_eq!(after[6], before[6] + 1);
        assert_eq!(after[8] >> 16, RECOVER);
        assert_eq!(&after[9..12], &before[flank + 1..flank + 4]);
        assert!(!act(&mut g, 258, aim));
        assert_eq!(frame(&g), after);
        for _ in 105..138 {
            g.vesper_step_tick(0., false);
        }
        assert_eq!(g.vesper().roots_frame(5)[7], 100);
        let saved = g.vesper_encode();
        g.vesper_decode(&saved).unwrap();
        assert_eq!(saved, g.vesper_encode());
        assert_eq!(g.vesper().roots_frame(5)[21], 16);
        assert_eq!(frame(&g)[3], 0);
        assert_eq!(frame(&g)[5] >> 8 & 65535, 0);
    }
}

#[test]
fn anvil_needs_a_live_counter_a_real_hit_and_an_unbroken_floor() {
    let earned = maul();
    for case in ["plain", "gap", "jump", "miss"] {
        let mut g = patrol(&earned, case != "plain", 104);
        g.vesper_step_tick(0., case == "jump");
        if case == "gap" {
            let w = g.vesper();
            let (sid, tick) = (w.world_session_id, w.clock_ticks as u64);
            assert_eq!(g.vesper_work_mine(sid, tick, 51, 2), MINE_MINED);
        }
        let before = frame(&g);
        assert_eq!(before[12] >> 16, WARNING);
        let miss = case == "miss";
        assert!(act(&mut g, 258, if miss { UP } else { EAST }));
        let after = frame(&g);
        assert_eq!(after[6], before[6] + i32::from(!miss), "{case}");
        assert_eq!(after[5] >> 8 & 255, if miss { 50 } else { 0 });
        let j = if miss { 12 } else { 8 };
        assert_eq!(&after[j..j + 4], &before[12..16], "{case}");
    }
}

#[test]
fn anvil_cannot_preempt_a_future_warning_or_cancel_a_committed_bolt() {
    let earned = maul();
    for age in [95, 125] {
        let mut g = patrol(&earned, true, age);
        let before = frame(&g);
        assert_eq!(before[1], if age == 95 { 0 } else { 2 });
        assert!(act(&mut g, 258, EAST));
        let after = frame(&g);
        assert_eq!(after[3], 1);
        assert_eq!(after[1], before[1]);
        let j = 8 + 6 * before[1] as usize;
        assert_ne!(before[j + 4] >> 16, WARNING);
        assert_eq!(&after[8..j], &before[8..j]);
        assert_eq!(&after[j..j + 4], &before[j + 4..j + 8]);
        for _ in age..138 {
            g.vesper_step_tick(0., false);
        }
        assert_eq!(g.vesper().roots_frame(5)[7], 98);
    }
}
