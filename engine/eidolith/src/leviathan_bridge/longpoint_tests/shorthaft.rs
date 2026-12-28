// SPDX-License-Identifier: Apache-2.0
//! Replay the earned spear on both sides of a real two-hunter patrol.
use super::*;
use crate::ecosystem::EcologyState;

const WARN: i32 = EcologyState::Telegraph as i32;
const RECOVER: i32 = EcologyState::Recover as i32;

fn close(bytes: &[u8], side: i32, advance: usize, back: usize) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(bytes).unwrap();
    assert_eq!(g.presentation_page(5)[21], 1);
    assert!(act(&mut g, sid, 258, 65536 - 100));
    for (n, axis) in [(10, 0), (advance, side), (back, -side)] {
        for _ in 0..n {
            g.vesper_step_tick(f64::from(axis), false);
        }
    }
    assert!(g.vesper().is_grounded());
    assert_eq!(g.presentation_page(96)[25..], [0; 3]);
    g
}

#[test]
fn a_paid_shorthaft_checks_only_the_committed_hunter_from_either_side() {
    let spear = equipped(142);
    for (side, back) in [(1, 0), (-1, 0), (1, 3), (-1, 3)] {
        let mut g = close(&spear, side, 14, back);
        let sid = g.vesper().world_session_id;
        let (lead, flank) = if side == 1 { (8, 12) } else { (12, 8) };
        let before = scene(&g);
        let sky = g.presentation_page(96);
        let aim = ((100 * side) << 16) | 6;
        assert_eq!(before[1..4], [0, 0, 2]);
        assert_eq!((before[lead] >> 16, before[lead + 3]), (WARN, 40));
        let dx = f64::from(before[lead + 1]) / 64. - g.vesper().x;
        assert!((2.1..2.6).contains(&(f64::from(side) * dx)));
        assert!(act(&mut g, sid, 258, aim));
        let after = scene(&g);
        assert_eq!(after[1..4], [0, 0, 2]);
        assert_eq!(after[lead] >> 16, RECOVER);
        // Keep the seeded critical roll. The same attack on the same tick,
        // inside the normal arc but outside Shorthaft, pays identical damage.
        let mut ordinary = close(&spear, side, 14, back);
        let other_sid = ordinary.vesper().world_session_id;
        assert!(act(
            &mut ordinary,
            other_sid,
            258,
            ((100 * side) << 16) | 30
        ));
        let control = scene(&ordinary);
        assert_eq!(control[lead] >> 16, WARN);
        assert_eq!(control[6], before[6] + 1);
        assert_eq!(control[lead + 3], after[lead + 3]);
        assert!(matches!(after[lead + 3], 4 | 20));
        println!(
            "SHORTHAFT side={side} back={back} hp={} contacts={}",
            after[lead + 3],
            after[6] - before[6]
        );
        assert_eq!(after[flank..flank + 4], before[flank..flank + 4]);
        assert_eq!(after[6], before[6] + 1);
        assert_eq!(after[7], before[7]);
        let flashed = g.presentation_page(96);
        assert_eq!(flashed[..25], sky[..25]);
        assert_eq!(flashed[25..], [10 * side, 0, 0]);
        assert!(!act(&mut g, sid, 258, aim));
        assert_eq!(g.presentation_page(96), flashed);
        let saved = g.vesper_encode();
        for i in 0..=20 {
            let left = (10 - i).max(0);
            let p = scene(&g);
            assert_eq!(p[1], 0, "unexpected bolt at +{i}");
            assert_eq!(p[5] >> 16 & 255, left);
            assert_eq!(p[5] >> 8 & 255, 0);
            assert_eq!(p[6], after[6]);
            assert_eq!(g.presentation_page(96)[25..], [side * left, 0, 0]);
            g.vesper_step_tick(0., false);
        }
        g.vesper_decode(&saved).unwrap();
        assert_eq!(g.presentation_page(96)[25..], [0; 3]);
        assert_eq!(g.presentation_page(5)[21], 1);
    }
}

#[test]
fn a_close_hit_without_the_read_or_alignment_still_takes_the_bolt() {
    let spear = equipped(142);
    for (steps, aim, shot) in [(8, 6, 30), (14, 30, 42)] {
        let mut g = close(&spear, 1, steps, 0);
        let sid = g.vesper().world_session_id;
        assert_eq!(scene(&g)[8] >> 16, WARN);
        assert!(act(&mut g, sid, 258, (100 << 16) | aim));
        let p = scene(&g);
        assert_eq!((p[8] >> 16, p[11], p[6]), (WARN, 20, 1));
        for tick in 10 + steps..=shot {
            assert_eq!(g.presentation_page(96)[25..], [0; 3]);
            assert_eq!(scene(&g)[1], i32::from(tick == shot));
            g.vesper_step_tick(0., false);
        }
    }
}

#[test]
fn a_tip_turn_block_or_miss_never_claims_a_shorthaft() {
    let spear = equipped(142);
    for case in ["tip", "turn", "wall", "jump", "guard", "close"] {
        let (steps, back) = match case {
            "tip" => (5, 0),
            "turn" => (14, 5),
            "close" => (24, 0),
            _ => (14, 0),
        };
        let mut g = close(&spear, 1, steps, back);
        let sid = g.vesper().world_session_id;
        match case {
            "wall" => {
                let w = g.vesper();
                let (x, y) = (w.x.floor() as i32 + 1, w.y.floor() as i32);
                assert_eq!(
                    g.vesper_place(sid, w.clock_ticks as u64, x, y, TILE_EARTH),
                    PLACE_READY
                );
            }
            "jump" => {
                g.vesper_step_tick(0., true);
            }
            "guard" => assert!(act(&mut g, sid, 262, 0)),
            _ => {}
        }
        assert_eq!(
            scene(&g)[8] >> 16,
            if case == "turn" { RECOVER } else { WARN }
        );
        assert!(act(&mut g, sid, 258, (100 << 16) | 6), "{case}");
        let p = scene(&g);
        assert_eq!(g.presentation_page(96)[25..], [0; 3], "{case}");
        assert_eq!(
            p[8] >> 16,
            if matches!(case, "turn" | "tip") {
                RECOVER
            } else {
                WARN
            },
            "{case}"
        );
        assert_eq!(p[6], i32::from(case != "wall"), "{case}");
        if case == "tip" {
            assert_eq!(p[11], 4);
        }
    }
}
