// SPDX-License-Identifier: Apache-2.0
//! Patrol responses through ordinary weapon input and LEV1.
use eidolith::{
    genesis::Size, leviathan_bridge::LEVIATHAN_FRAME_MAGIC, runtime::EidolithRuntime,
    vesper_world::VesperWorld, worldforge::WorldKey,
};

fn enter(seed: i64, profile: u16) -> (EidolithRuntime, u64) {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [9; 16],
    };
    let world = VesperWorld::begin_continental_versioned(key, profile, 77).unwrap();
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&world.encode_save()).unwrap();
    for _ in 0..30 {
        game.vesper_step_tick(0., false);
    }
    let rev = game.vesper().wild_frame()[10] as u32;
    assert!(game.road_use(sid, rev, 258, 95 << 16));
    (game, sid)
}

fn frame(game: &EidolithRuntime) -> [i32; 640] {
    let mut p = [0; 640];
    let n = game.vesper().read_leviathan_frame(&mut p);
    assert_eq!(p[0], LEVIATHAN_FRAME_MAGIC);
    assert_eq!(n, (8 + p[1] * 6 + p[2] * 3 + p[3] * 4) as usize);
    p
}

fn pair(p: &[i32; 640]) -> &[i32] {
    let start = (8 + p[1] * 6 + p[2] * 3) as usize;
    &p[start..start + p[3] as usize * 4]
}

fn ready(seed: i64, profile: u16) -> (EidolithRuntime, u64) {
    let (mut game, sid) = enter(seed, profile);
    for _ in 0..480 {
        game.vesper_step_tick(0., false);
        let p = frame(&game);
        if pair(&p).chunks_exact(4).any(|actor| actor[0] >> 16 == 7) {
            assert_eq!(p[3], 2);
            assert_eq!(p[1], 0);
            return (game, sid);
        }
    }
    panic!("No telegraph on seed {seed}/{profile}");
}

fn state(game: &EidolithRuntime, expected: i32) {
    let p = frame(game);
    assert_eq!(p[3], 2);
    assert!(
        pair(&p).chunks_exact(4).all(|v| v[0] >> 16 == expected),
        "expected {expected}, got {:?}",
        pair(&p)
    );
}

fn warning(game: &mut EidolithRuntime, axis: f64, n: usize) {
    for _ in 0..n {
        state(game, 7);
        assert_eq!(game.vesper().roots.hearth.hp, 100);
        assert_eq!(frame(game)[1], 0);
        game.vesper_step_tick(axis, false);
    }
}

#[test]
fn ordinary_shots_keep_their_clock_and_a_twitch_is_not_a_run() {
    for axis in [0., 0.15] {
        let (mut game, _) = ready(142, 5);
        warning(&mut game, axis, 18);
        state(&game, 8);
        assert_eq!(frame(&game)[1], 2);
    }
    let (mut game, _) = ready(50501, 2);
    warning(&mut game, 0.6, 6);
    warning(&mut game, -0.6, 12);
    state(&game, 8);
    assert_eq!(frame(&game)[1], 2);
}

#[test]
fn running_draws_a_frozen_lead_both_ways_on_legacy_and_forge_ground() {
    for (seed, profile, axis) in [
        (50501, 2, -0.6),
        (142, 5, 0.6),
        (1963716225, 5, -0.6),
        (142, 5, 1.),
        (142, 5, -1.),
    ] {
        let (mut game, _) = ready(seed, profile);
        warning(&mut game, axis, 8);
        let (hero_x, hero_y) = (game.vesper().x, game.vesper().y);
        let target = (hero_x + (axis * 0.11 * 32.).clamp(-2.25, 2.25), hero_y);
        // Stop after the hunter commits. The old heading must persist.
        warning(&mut game, 0., 22);
        state(&game, 8);
        let p = frame(&game);
        assert_eq!(p[1], 2);
        let shot = if axis > 0. { &p[8..14] } else { &p[14..20] };
        let dx = target.0 - f64::from(shot[1]) / 64.;
        let dy = target.1 - f64::from(shot[2]) / 64.;
        assert_eq!((shot[0] >> 16) & 255, 1);
        let speed = f64::from(shot[3]).hypot(f64::from(shot[4]));
        assert!((speed - 6. * 64.).abs() < 1.);
        // Rounding allowance for both measured muzzle and velocity in LEV1.
        assert!((f64::from(shot[4]) / speed - dy / dx.hypot(dy)).abs() < 0.02);
        let straight = dy / (hero_x - f64::from(shot[1]) / 64.).hypot(dy);
        assert!((f64::from(shot[4]) / speed - straight).abs() > 0.04);
    }
}

#[test]
fn double_back_after_the_ordinary_release_to_buy_an_opening() {
    for (seed, profile, axis) in [(50501, 2, -0.6), (142, 5, 0.6), (1963716225, 5, -0.6)] {
        let (mut game, _) = ready(seed, profile);
        warning(&mut game, axis, 20);
        warning(&mut game, -axis.signum(), 5);
        state(&game, 9);
        for _ in 0..20 {
            assert_eq!(frame(&game)[1], 0);
            game.vesper_step_tick(0., false);
        }
        assert_eq!(game.vesper().roots.hearth.hp, 100);
        // No volley was banked and the hunters will challenge again.
        for _ in 0..100 {
            let p = frame(&game);
            assert_eq!(p[1], 0);
            if pair(&p).chunks_exact(4).any(|a| a[0] >> 16 == 7) {
                break;
            }
            game.vesper_step_tick(0., false);
        }
        assert!(pair(&frame(&game)).chunks_exact(4).any(|a| a[0] >> 16 == 7));
    }
}

#[test]
fn a_turn_on_the_release_tick_withholds_the_bolt_and_flash() {
    let (mut game, _) = ready(142, 5);
    warning(&mut game, 0.6, 25);
    warning(&mut game, -1., 5);
    state(&game, 9);
    assert_eq!(frame(&game)[1], 0);
}

#[test]
fn a_committed_bolt_can_still_be_parried_and_never_persists() {
    let (mut game, sid) = ready(142, 5);
    warning(&mut game, 0.6, 20);
    let saved = game.vesper().encode_save();
    let loaded = VesperWorld::decode_save(&saved, sid + 1).unwrap();
    assert!(loaded.leviathan.get().is_none());
    assert_eq!(loaded.roots.hearth.hp, 100);
    warning(&mut game, 0.6, 10);
    state(&game, 8);
    let revision = game.vesper().wild_frame()[10] as u32;
    assert!(game.road_use(sid, revision, 262, 0));
    for _ in 0..15 {
        game.vesper_step_tick(0., false);
        let p = frame(&game);
        if p[7] > 0 {
            assert_eq!(game.vesper().roots.hearth.hp, 100);
            assert_eq!(p[5] >> 8 & 255, 90);
            return;
        }
    }
    panic!("committed bolt was not parried");
}

#[test]
fn mined_cover_interrupts_a_hunter_and_blocks_predicted_lanes() {
    for ahead in [false, true] {
        let (mut game, sid) = ready(142, 5);
        warning(&mut game, 0.6, 15);
        let w = game.vesper_mut();
        let x = w.x.floor() as i32;
        let y = w.y.floor() as i32;
        let tile = w.tile(x - 1, y + 1);
        assert!(w.mine(sid, 1, x - 1, y + 1));
        let wall = if ahead { x + 1 } else { x - 2 };
        assert_eq!(
            w.place(sid, 2, wall, y, tile),
            eidolith::vesper_world::PLACE_READY
        );
        game.vesper_step_tick(0., false);
        let p = frame(&game);
        let (blocked, clear) = if ahead { (0, 4) } else { (4, 0) };
        assert_eq!(pair(&p)[blocked] >> 16, 9);
        assert_eq!(pair(&p)[clear] >> 16, 7);
        for _ in 0..14 {
            game.vesper_step_tick(0., false);
        }
        let p = frame(&game);
        if ahead {
            // The second hunter can see the hero, but its locked point
            // is beyond the new wall. It cannot swivel to retarget.
            assert_eq!(p[1], 0);
            assert_eq!(pair(&p)[clear] >> 16, 9);
        } else {
            assert_eq!(p[1], 1);
            assert!(p[11] < 0);
        }
    }
}

#[test]
fn lost_control_of_the_field_cannot_bank_a_nearly_finished_attack() {
    let (mut game, _) = ready(142, 5);
    warning(&mut game, 0.6, 29);
    // Isolate the handoff boundary. Only the bell owner is a fixture.
    let w = game.vesper_mut();
    w.bell.view.site = Some(eidolith::vesper_world::BellSite {
        x: w.x.floor() as i32,
        y: w.y.floor() as i32,
        lamp_x: w.x.floor() as i32 + 1,
    });
    game.vesper_step_tick(0., false);
    game.vesper_mut().bell.view.site = None;
    for _ in 0..18 {
        game.vesper_step_tick(0., false);
        assert_eq!(frame(&game)[1], 0);
        assert_eq!(game.vesper().roots.hearth.hp, 100);
    }
}
