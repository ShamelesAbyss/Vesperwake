// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::vesper_world::TILE_LUMEN;

fn caught() -> VesperWorld {
    let mut w = released_pan();
    wait_on_bank(&mut w, 25);
    assert_eq!(w.surface(-133), -15);
    assert_eq!(&w.roots_frame(126)[12..14], &[1, 0]);
    market(&mut w, CAST);
    assert_eq!(w.roots_frame(126)[12], 0);
    wait_on_bank(&mut w, 270);
    market(&mut w, REEL);
    assert_eq!((w.inventory, w.flint), ([0, 0, 4, 5, 1, 0], 3));
    w.step_tick(0., false);
    w
}

fn install() -> VesperWorld {
    let mut w = caught();
    build(&mut w, -132, -3, TILE_LUMEN);
    assert_eq!(w.inventory[4], 0);
    assert_eq!(&w.roots_frame(126)[12..14], &[2, 0]);
    let again = reopen(&w);
    assert_eq!(again.roots_frame(126), w.roots_frame(126));
    again
}

#[test]
fn glassfin_lamp_drives_the_open_bore_and_lands_on_either_rim() {
    let paid = install();
    for side in [-1, 1] {
        let mut w = paid.clone();
        let start = w.y;
        for age in 1..=50 {
            w.step_tick(0., true);
            let p = w.roots_frame(126);
            if age < 50 {
                assert_eq!(&p[..7], &[SIL, -131, 1, 5, -1, 0, 0]);
                assert_eq!(&p[8..14], &[1000, 1000, 3, 0, 3, 50 - age]);
            } else {
                assert_eq!(&p[12..14], &[0, 0]);
            }
            assert!((w.y - (start - f64::from(age) * 0.30)).abs() < 1e-8);
            assert!(w.save_pose_valid());
        }
        let x = -133 + side;
        let goal = f64::from(x) + 0.5;
        for _ in 0..24 {
            w.step_tick(((goal - w.x) / 0.11).clamp(-1., 1.), false);
        }
        settle(&mut w);
        assert!((w.x - goal).abs() < 0.01);
        assert_eq!(floor(&w), w.surface(x));
        // Flowing water advances terrain_epoch even while the Hero rests.
        // Compare the actual edits and the last accepted edit instead.
        assert_eq!(w.edits, paid.edits);
        assert_eq!(w.last_edit_event_id, paid.last_edit_event_id);
        assert_eq!((w.inventory, w.flint), (paid.inventory, paid.flint));
        assert!(reopen(&w).is_placed_lumen(-132, -3));
    }
}

#[test]
fn the_other_bank_retains_its_socket_through_the_surge() {
    // The surge can flood the socket before a lamp can go in. Trade for
    // the light, cut the opposite pocket, and hang it before the breach.
    let (lit, _, _) = trade_for_light(4);
    let mut w = dig_bank(lit, -127, -9);
    line(&mut w, -129, -9, 1);
    assert_eq!(w.tile(-128, -13), TILE_EARTH);
    pick(&mut w, -128, -13);
    w.step_tick(0., false);
    build(&mut w, -128, -13, TILE_LUMEN);
    assert_eq!(&w.roots_frame(126)[12..14], &[0, 0]);
    pick(&mut w, -129, -9);
    wait_on_bank(&mut w, 12);
    assert_eq!(&w.roots_frame(126)[12..14], &[0, 0]);
    wait_on_bank(&mut w, 108);
    assert_eq!(w.roots_frame(3)[27] & GLASSFIN, 0);
    walk(&mut w, -127);
    let mut w = reopen(&w);
    assert_eq!(&w.roots_frame(126)[12..14], &[2, 0]);
    w.step_tick(0., true);
    assert_eq!(&w.roots_frame(126)[12..14], &[3, 19]);
    wait_on_bank(&mut w, 28);
    assert!(w.y + 0.72 < f64::from(w.surface(-127)));
}

#[test]
fn a_jump_cannot_steal_other_actions_or_restart_a_lift() {
    let paid = install();
    for case in ["guard", "dodge", "mount", "line", "crouch", "bell", "lift"] {
        let mut w = paid.clone();
        match case {
            "guard" => w.wild.action.guard = 1,
            "dodge" => assert!(w.begin_field_dodge(-1)),
            "mount" => w.wild.action.riding = true,
            "line" => w.wild.action.anchor = Some((-132, -3)),
            "crouch" => {
                assert!(w.queue_down());
                w.step_tick(0., false);
                assert!(w.wild.action.crouched);
            }
            "bell" => w.bell.view.site = Some(crate::vesper_world::BellSite {
                x: -133, y: 1, lamp_x: -132,
            }),
            _ => w.lift_ticks = 9,
        }
        assert_eq!(&w.roots_frame(126)[12..14], &[0, 0], "{case}");
        w.step_tick(0., true);
        assert!(w.wellrise.is_none(), "{case}");
        assert_eq!(w.lift_ticks, if case == "lift" { 8 } else { 0 }, "{case}");
    }
}

#[test]
fn ordinary_jump_without_a_supported_return() {
    let ordinary = |mut w: VesperWorld| {
        assert_ne!(w.roots_frame(126)[12], 2);
        let start = w.y;
        w.step_tick(0., true);
        assert!((w.vy + 0.282).abs() < 1e-8);
        for _ in 0..40 {
            w.step_tick(0., true);
            assert!(w.y >= start - 2.36 && w.wellrise.is_none() && w.lift_ticks == 0);
        }
    };
    let mut dark = caught();
    ordinary(dark.clone());
    build(&mut dark, -134, -3, TILE_LUMEN);
    ordinary(dark);
    let lit = install();
    let mut reclaimed = lit.clone();
    pick(&mut reclaimed, -132, -3);
    assert_eq!(reclaimed.inventory[4], 1);
    ordinary(reopen(&reclaimed));
    let mut unlined = lit.clone();
    pick(&mut unlined, -132, 2);
    ordinary(reopen(&unlined));
    let mut roof = lit.clone();
    roof.step_tick(0., false);
    build(&mut roof, -133, -4, TILE_STONE);
    ordinary(reopen(&roof));
    let mut offset = lit;
    for _ in 0..4 {
        offset.step_tick(-1., false);
    }
    ordinary(offset);
}

#[test]
fn ascent_can_be_braked_steered_and_reopened_but_never_banked() {
    let mut rising = install();
    rising.step_tick(0., true);
    wait_on_bank(&mut rising, 5);
    assert_eq!(rising.lift_ticks, 44);
    let mut midair = reopen(&rising);
    assert_eq!((midair.lift_ticks, midair.wellrise), (0, None));
    assert_eq!(&midair.roots_frame(126)[12..14], &[0, 0]);
    midair.step_tick(0., true);
    assert_eq!(midair.lift_ticks, 0);
    settle(&mut midair);
    assert_eq!(midair.roots_frame(126)[12], 2);
    let mut braked = rising.clone();
    braked.step_tick(0., true);
    assert!(braked.vy >= 0. && braked.lift_ticks == 0 && braked.wellrise.is_none());
    let mut west = rising.clone();
    for _ in 0..5 {
        west.step_tick(-1., false);
    }
    assert!(west.x < -133. && west.lift_ticks == 0 && west.wellrise.is_none());
    build(&mut rising, -133, -5, TILE_STONE);
    for _ in 0..24 {
        rising.step_tick(0., false);
        assert!(rising.y - 0.72 >= -4. && rising.save_pose_valid());
    }
    assert!(rising.wellrise.is_none() && rising.lift_ticks == 0);
}
