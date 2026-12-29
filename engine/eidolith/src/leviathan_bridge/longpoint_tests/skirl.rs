// SPDX-License-Identifier: Apache-2.0
//! A real paid Yew setup, including repairing the shelf cut to make the bow.
use super::*;

fn fire(bytes: &[u8], side: i32, launch: i32, age: i32, case: &str) -> i32 {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(bytes).unwrap();
    g.vesper_step_tick(0., false);
    assert_eq!(
        g.vesper_place(sid, g.vesper().clock_ticks as u64, 53, 2, TILE_EARTH),
        PLACE_READY
    );
    assert!(act(&mut g, sid, 258, 65536 - 100));
    for _ in 0..launch {
        g.vesper_step_tick(0., false);
    }
    assert!(act(&mut g, sid, 267, side));
    for _ in 0..age {
        g.vesper_step_tick(0., false);
    }
    let mut aim = side * (100 << 16);
    match case {
        "wide" => aim = (side * (60 << 16)) | 80,
        "reverse" => aim = -aim,
        "guard" => assert!(act(&mut g, sid, 262, 0)),
        "wall" => {
            let x = g.vesper().x.floor() as i32 + side;
            assert_eq!(
                g.vesper_place(sid, g.vesper().clock_ticks as u64, x, 1, TILE_EARTH),
                PLACE_READY
            );
        }
        _ => {}
    }
    let before = scene(&g);
    assert_eq!(g.presentation_page(5)[18], 5);
    assert!(!act(&mut g, sid + 1, 258, aim));
    assert!(act(&mut g, sid, 258, aim));
    assert!(!act(&mut g, sid, 258, aim));
    let after = scene(&g);
    assert_eq!(after[1], before[1] + 1);
    assert_eq!(after[5] >> 16 & 255, 11);
    assert_eq!(&before[6..8], &after[6..8]);
    assert_eq!(g.presentation_page(5)[18], 4);
    let pos = g.vesper();
    let j = (8..8 + after[1] as usize * 6)
        .step_by(6)
        .find(|&j| {
            after[j] & 255 == 4 && after[j] >> 16 & 255 == 0
                && after[j + 1] == (pos.x * 64.).round() as i32
                && after[j + 2] == (pos.y * 64.).round() as i32
        })
        .unwrap();
    let speed = (after[j + 3] as f32).hypot(after[j + 4] as f32);
    let saved = g.vesper_encode();
    for left in (0..=11).rev() {
        let expected = if case == "open" && left > 0 { side * (1600 + left) } else { 0 };
        assert_eq!(g.presentation_page(96)[25..], [expected, 0, 0], "{case} side={side}");
        g.vesper_step_tick(0., false);
    }
    g.vesper_decode(&saved).unwrap();
    assert_eq!(g.presentation_page(5)[18], 4);
    assert_eq!(scene(&g)[1], 0);
    assert_eq!(g.presentation_page(96)[25], 0);
    speed.round() as i32
}

#[test]
fn volley_needs_a_loaded_bow_the_same_shooter_and_an_unprotected_landing() {
    let bow = kit(142, true);
    for side in [-1, 1] {
        for age in 7..=10 {
            assert_eq!(fire(&bow, side, 64, age, "open"), 1946, "{side} age={age}");
        }
        for (launch, age, case) in [
            (58, 7, "early"),
            (64, 6, "protected"),
            (64, 11, "late"),
            (64, 7, "reverse"),
            (64, 7, "wide"),
            (64, 7, "guard"),
            (64, 7, "wall"),
        ] {
            let speed = fire(&bow, side, launch, age, case);
            assert!((1228..=1230).contains(&speed), "{case} {side} speed={speed}");
        }
    }
}
