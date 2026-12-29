// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::runtime::EidolithRuntime;

// The same fresh birth, walk and upward miss on every pass. No summoned
// bosses, seeded enemies, artificial blooms, weapons or prior progression.
fn warning(
    start: &[u8],
    lower: std::ops::RangeInclusive<i32>,
    stride: bool,
    ticks: i32,
) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(start).unwrap();
    wait(g.vesper_mut(), 30);
    assert_eq!(mature(g.vesper_mut(), 89, 2), -20);
    let w = g.vesper();
    assert_eq!((w.clock_ticks, w.wild.tools, w.inventory), (872, 0, [0; 6]));
    assert!(w.pollenveil());
    assert!(g.road_use(sid, w.wild_frame()[10] as u32, 258, 65536 - 100));
    let fire = 17 + ticks;
    for step in 1..=fire {
        let low = lower.contains(&step);
        if low {
            assert!(g.road_use(sid, g.vesper().clock_ticks as u32, 264, 1));
        }
        let axis = if stride && (18..=27).contains(&step) {
            1.
        } else {
            0.
        };
        g.vesper_step_tick(axis, false);
        assert_eq!(g.presentation_page(96)[16], if low { 2 } else { 0 });
        let mut p = [0; 640];
        let n = g.vesper().read_leviathan_frame(&mut p);
        assert_eq!((p[1], p[2], p[3]), (i32::from(step == fire), 0, 2));
        let first = n - 8;
        assert_eq!(p[first] & 65535, 27);
        let phase = if step < 17 {
            6
        } else if step < fire {
            7
        } else {
            8
        };
        assert_eq!(p[first] >> 16, phase, "step {step}, crouch {lower:?}");
        if step == fire {
            assert_eq!(p[8] >> 16 & 255, 1);
            assert_eq!(p[9], p[first + 1]);
            assert!(p[11] < 0);
        }
    }
    if stride {
        assert!(g.vesper().x > 90.4);
    }
    g
}

#[test]
fn a_low_hero_buys_one_long_warning_on_a_live_gold_vine() {
    let start = world(541, Size::Tiny, Blight::Convergence).encode_save();
    warning(&start, 0..=0, false, 18);
    warning(&start, 1..=47, false, 30);
    // After aim starts the ring can neither be renewed nor retroactively extended.
    warning(&start, 18..=35, false, 18);
    // The same ten steps earn a stride read in the open. Running out of
    // cover during the ring cannot stack that extension on top of pollen.
    warning(&start, 0..=0, true, 30);
    warning(&start, 1..=17, true, 30);
}

#[test]
fn the_next_shot_reads_the_hero_again() {
    let start = world(541, Size::Tiny, Blight::Convergence).encode_save();
    for (stay_low, ticks) in [(false, 18), (true, 30)] {
        let mut g = warning(&start, 1..=47, false, 30);
        let sid = g.vesper().world_session_id;
        let mut ring = 0;
        for step in 48..=110 + ticks {
            if stay_low {
                assert!(g.road_use(sid, g.vesper().clock_ticks as u32, 264, 1));
            }
            g.vesper_step_tick(0., false);
            let mut p = [0; 640];
            let n = g.vesper().read_leviathan_frame(&mut p);
            let first = n - 8;
            assert_eq!(p[first] & 65535, 27);
            let state = p[first] >> 16;
            if state == 7 {
                ring += 1;
            }
            if step == 110 + ticks {
                assert_eq!(state, 8);
                assert!(p[8..]
                    .chunks_exact(6)
                    .take(p[1] as usize)
                    .any(|bolt| bolt[0] >> 16 & 255 == 1
                        && bolt[1] == p[first + 1]
                        && bolt[3] < 0));
            }
        }
        assert_eq!(ring, ticks);
    }
}

#[test]
fn the_visible_cap_is_the_cover_and_never_a_persistent_buff() {
    let mut w = world(541, Size::Tiny, Blight::Convergence);
    wait(&mut w, 30);
    walk(&mut w, 89);
    wait(&mut w, 60);
    let young = w.blight_page();
    assert_eq!(young[1], 2);
    assert!(young[4..]
        .chunks_exact(3)
        .any(|c| c[0] == 89 && (1..8).contains(&c[2])));
    assert!(!w.pollenveil());
    wait(&mut w, 600);
    assert!(w.pollenveil());
    let mut moved = w.clone();
    walk(&mut moved, 91);
    assert_eq!(moved.blight_page()[1], 2);
    assert!(!moved.pollenveil());
    let mut cut = w.clone();
    dig(&mut cut, 89, -20);
    assert!(!cut.pollenveil());
    reopen(&mut cut);
    assert_eq!(cut.tile(89, -20), 0);
    assert!(!cut.pollenveil());
    reopen(&mut w);
    assert!(!w.pollenveil());
    wait(&mut w, 660);
    assert!(w.pollenveil());
    mature(&mut w, 85, 1);
    assert!(!w.pollenveil());
}

#[test]
fn a_paid_lumen_contains_the_ripe_vine_immediately() {
    let mut w = world(541, Size::Tiny, Blight::Convergence);
    unpressed_quarry(&mut w);
    // Buy the field light with one earth and one stone, then take it to
    // the vine. The ward action is available only with a real lamp.
    command(&mut w, 94);
    dig(&mut w, 70, -19);
    assert_eq!(w.inventory, [0, 3, 2, 4, 1, 0]);
    mature(&mut w, 89, 2);
    assert!(w.pollenveil());
    command(&mut w, 96);
    assert_eq!(w.inventory[4], 0);
    assert!(w.is_placed_lumen(90, -21));
    assert!(!w.pollenveil());
    wait(&mut w, 660);
    assert!(!w.pollenveil());
    reopen(&mut w);
    wait(&mut w, 660);
    assert!(!w.pollenveil());
    dig(&mut w, 90, -21);
    assert_eq!(w.inventory[4], 1);
    assert!(!w.pollenveil());
    wait(&mut w, 660);
    assert!(w.pollenveil());
}
