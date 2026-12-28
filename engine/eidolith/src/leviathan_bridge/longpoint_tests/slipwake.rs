// SPDX-License-Identifier: Apache-2.0
//! Real paid field spear, fresh expedition and a live two-hunter volley.
use super::*;

fn dodge(bytes: &[u8], side: i32, wait: usize, age: usize) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(bytes).unwrap();
    assert_eq!(g.presentation_page(5)[21], 1);
    assert!(act(&mut g, sid, 258, 65536 - 100));
    for _ in 0..wait {
        g.vesper_step_tick(0., false);
    }
    assert_eq!(scene(&g)[1], 2);
    assert!(act(&mut g, sid, 267, side));
    for _ in 0..age {
        g.vesper_step_tick(0., false);
        assert_eq!(g.presentation_page(96)[25..], [0; 3]);
    }
    g
}

#[test]
fn paid_slipwake_requires_the_shooter_and_one_real_unprotected_thrust() {
    let spear = equipped(142);
    for side in [1, -1] {
        for age in 7..=10 {
            let mut g = dodge(&spear, side, 64, age);
            let sid = g.vesper().world_session_id;
            let before = scene(&g);
            let (target, flank) = if side > 0 { (20, 24) } else { (24, 20) };
            assert_eq!(before[1..4], [2, 0, 2]);
            assert_eq!(before[5] >> 24 & 63, 48 - age as i32);
            assert_eq!(before[5] >> 8 & 255, 0);
            assert_eq!(before[6..8], [0, 0]);
            assert_eq!(before[target + 3], 40);
            assert_eq!(g.vesper().roots.hearth.hp, 100);
            let aim = side * (100 << 16);
            // A rejected command must not steal a valid landing.
            assert!(!act(&mut g, sid + 1, 258, aim));
            assert!(act(&mut g, sid, 258, aim));
            let after = scene(&g);
            assert_eq!(
                g.presentation_page(96)[25..],
                [810 * side, 0, 0],
                "side={side} age={age} {:?}",
                &after[..28]
            );
            assert_eq!(after[8..20], before[8..20]);
            assert_eq!(after[flank..flank + 4], before[flank..flank + 4]);
            assert_eq!(after[target + 3], 4);
            assert_eq!(after[6..8], [1, 0]);
            assert_eq!(after[5] >> 16 & 255, 10);
            assert_eq!(after[5] >> 8 & 255, 0);
            assert!(!act(&mut g, sid, 258, aim));
            let saved = g.vesper_encode();
            for left in (0..=10).rev() {
                let cue = if left == 0 { 0 } else { side * (800 + left) };
                assert_eq!(g.presentation_page(96)[25..], [cue, 0, 0]);
                assert_eq!(scene(&g)[5] >> 16 & 255, left);
                assert_eq!(scene(&g)[6..8], [1, 0]);
                g.vesper_step_tick(0., false);
            }
            g.vesper_decode(&saved).unwrap();
            assert_eq!(g.presentation_page(96)[25..], [0; 3]);
            assert_eq!(g.presentation_page(5)[21], 1);
        }
    }
}

#[test]
fn early_late_unsteady_or_wide_thrust_stays_ordinary() {
    let spear = equipped(142);
    for (wait, age, tilt, interruption) in [
        (58, 7, 0, "early"),
        (64, 6, 0, "immune"),
        (64, 11, 0, "expired"),
        (64, 7, 65536 - 14, "wide"),
        (64, 7, 0, "guard"),
        (64, 7, 0, "wall"),
        (64, 7, 0, "reverse"),
        (64, 6, 0, "jump"),
    ] {
        let mut g = dodge(&spear, 1, wait, age);
        let sid = g.vesper().world_session_id;
        let mut aim = (100 << 16) | tilt;
        match interruption {
            "guard" => assert!(act(&mut g, sid, 262, 0)),
            "jump" => {
                g.vesper_step_tick(0., true);
                aim = point(&g).0;
            }
            "reverse" => aim = -aim,
            "wall" => {
                let w = g.vesper();
                let x = w.x.floor() as i32 + 1;
                let y = w.y.floor() as i32;
                assert_eq!(
                    g.vesper_place(sid, w.clock_ticks as u64, x, y, TILE_EARTH),
                    PLACE_READY
                );
            }
            _ => {}
        }
        assert!(act(&mut g, sid, 258, aim));
        let p = scene(&g);
        let miss = matches!(interruption, "wall" | "reverse");
        assert_eq!(g.presentation_page(96)[25..], [0; 3], "{interruption}");
        assert_eq!(p[5] >> 16 & 255, 10);
        assert_eq!(p[5] >> 8 & 255, 0);
        assert_eq!(p[6..8], [i32::from(!miss), 0], "{interruption}");
        // Keep the 15% airborne bonus on the ordinary jumping thrust.
        let hp = if miss {
            40
        } else if interruption == "jump" {
            17
        } else {
            20
        };
        assert_eq!(p[23], hp, "{interruption}");
        assert_eq!(p[27], 40);
    }
}

#[test]
fn a_wall_mid_dodge_interrupts_the_opening_without_refunding_the_move() {
    let mut g = dodge(&equipped(142), 1, 64, 2);
    let sid = g.vesper().world_session_id;
    let w = g.vesper();
    let x = w.x.floor() as i32 + 1;
    let y = w.y.floor() as i32;
    assert_eq!(
        g.vesper_place(sid, w.clock_ticks as u64, x, y, TILE_EARTH),
        PLACE_READY
    );
    for _ in 2..7 {
        g.vesper_step_tick(0., false);
    }
    assert_eq!(scene(&g)[5] >> 24, 41);
    assert!(act(&mut g, sid, 258, 100 << 16));
    assert_eq!(scene(&g)[6..8], [0, 0]);
    assert_eq!(g.presentation_page(96)[25..], [0; 3]);
}

#[test]
fn a_flanker_or_replacement_cannot_inherit_the_shooters_opening() {
    let spear = equipped(142);
    for case in ["flank", "both", "id", "slot"] {
        let mut g = dodge(&spear, 1, 64, if case == "slot" { 1 } else { 7 });
        let sid = g.vesper().world_session_id;
        // Adversarial substitutions after the paid route. Preserve the
        // aim line, change only who is standing there or which bolt flies.
        let w = g.vesper_mut();
        let s = w.leviathan.get_mut().unwrap();
        let e = &mut s.ecosystem;
        match case {
            "flank" => e.x.swap(0, 1),
            "both" => e.x[1] = e.x[0],
            "id" => e.id.swap(0, 1),
            _ => {
                use crate::projectiles::{ProjectileKind, ProjectileSpec};
                s.projectiles.clear();
                s.projectiles
                    .spawn(ProjectileSpec::preset(
                        ProjectileKind::EnemyProjectile,
                        e.id[0],
                        1,
                        w.x as f32 + 0.3,
                        w.y as f32,
                        -6.,
                        0.,
                    ))
                    .unwrap();
                for _ in 1..7 {
                    g.vesper_step_tick(0., false);
                }
            }
        }
        assert!(act(&mut g, sid, 258, 100 << 16));
        let p = scene(&g);
        assert_eq!(g.presentation_page(96)[25..], [0; 3], "{case}");
        assert_eq!(p[6..8], [if case == "both" { 2 } else { 1 }, 0], "{case}");
        let i = (8 + p[1] * 6) as usize;
        assert_eq!(p[i + 3], if case == "flank" { 40 } else { 20 }, "{case}");
        assert_eq!(
            p[i + 7],
            if matches!(case, "both" | "flank") {
                20
            } else {
                40
            },
            "{case}"
        );
    }
}
