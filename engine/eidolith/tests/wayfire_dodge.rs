// SPDX-License-Identifier: Apache-2.0
//! End-to-end field dodge checks through the existing WLD1 command lane.
use eidolith::{
    genesis::Size,
    leviathan_bridge::LEVIATHAN_FRAME_MAGIC,
    projectiles::{ProjectileKind, ProjectileSpec},
    runtime::EidolithRuntime,
    vesper_world::{BellSite, VesperWorld, PLACE_READY, TILE_EARTH},
    worldforge::WorldKey,
};

const DODGE: i32 = 267;
const GUARD: i32 = 262;
const STRIKE: i32 = 258;
const SEED: i64 = 50501;

fn expedition(seed: i64) -> (EidolithRuntime, u64) {
    build_profile(seed, 2)
}

fn build_profile(seed: i64, profile: u16) -> (EidolithRuntime, u64) {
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
    (game, sid)
}

fn command(game: &mut EidolithRuntime, sid: u64, verb: i32, rune: i32) -> bool {
    let revision = game.vesper().wild_frame()[10] as u32;
    game.road_use(sid, revision, verb, rune)
}

fn frame(game: &EidolithRuntime) -> [i32; 640] {
    let mut p = [0; 640];
    let n = game.vesper().read_leviathan_frame(&mut p);
    assert_eq!(p[0], LEVIATHAN_FRAME_MAGIC);
    assert_eq!(n, (8 + 6 * p[1] + 3 * p[2] + 4 * p[3]) as usize);
    p
}

fn state(game: &EidolithRuntime) -> (i32, i32) {
    let word = frame(game)[5] as u32;
    let rest = ((word >> 24) & 63) as i32;
    let direction = match word >> 30 {
        0 => 0,
        1 => -1,
        2 => 1,
        _ => panic!("reserved dodge bits"),
    };
    assert!(rest <= 48 && (direction == 0 || rest >= 38));
    (direction, rest)
}

#[test]
fn field_command_is_signed_admitted_once_and_does_not_move_or_edit_a_save_on_its_own() {
    let (mut game, sid) = expedition(SEED);
    let rev = game.vesper().wild_frame()[10] as u32;
    let before = game.vesper().encode_save();
    let x = game.vesper().x;
    for rune in [i32::MIN, -2, 0, 2, 1 << 16, i32::MAX] {
        assert!(!game.road_use(sid, rev, DODGE, rune));
    }
    assert!(!game.road_use(sid + 1, rev, DODGE, 1));
    assert!(!game.road_use(sid, rev + 1, DODGE, 1));
    game.vesper_mut().qa_force_reject_edits = true;
    assert!(!game.road_use(sid, rev, DODGE, -1));
    game.vesper_mut().qa_force_reject_edits = false;
    assert_eq!(state(&game), (0, 0));
    assert!(game.road_use(sid, rev, DODGE, -1));
    assert_ne!(rev, game.vesper().wild_frame()[10] as u32);
    assert!(!game.road_use(sid, rev, DODGE, -1));
    assert!(!command(&mut game, sid, DODGE, 1));
    assert_eq!(game.vesper().x, x);
    assert_eq!(game.vesper().encode_save(), before);
    assert_eq!(state(&game), (-1, 48));
    assert!(game.vesper().leviathan.get().is_none());
    let mut short = [-1; 8];
    assert_eq!(game.vesper().read_leviathan_frame(&mut short[..7]), 0);
    assert_eq!(short, [-1; 8]);
    assert_eq!(game.vesper().read_leviathan_frame(&mut short), 8);
    assert_eq!(short[5] & 0xff_ffff, 0);
    game.vesper_step_tick(0., false);
    let session = game.vesper().encode_save();
    let moved = game.vesper().x;
    assert!(moved < x);
    let reopened = game.vesper_decode(&session).unwrap();
    assert_ne!(sid, reopened);
    assert_eq!(state(&game), (0, 0));
    game.vesper_step_tick(0., false);
    assert_eq!(game.vesper().x, moved);
}

#[test]
fn both_signs_cover_ten_ticks_with_braking_and_a_full_48_tick_cooldown() {
    for sign in [-1, 1] {
        for lean in [-1., 0., 1.] {
            let (mut game, sid) = expedition(SEED);
            let start = game.vesper().x;
            let dir = f64::from(sign);
            assert!(command(&mut game, sid, DODGE, sign));
            for tick in 1..=48 {
                let prev = game.vesper().x;
                assert!(!command(&mut game, sid, DODGE, -sign));
                game.vesper_step_tick(if tick <= 10 { dir * lean } else { 0. }, false);
                let dx = (game.vesper().x - prev) * dir;
                assert_eq!(state(&game), (if tick <= 10 { sign } else { 0 }, 48 - tick));
                if tick <= 10 {
                    assert!((0.08..0.32).contains(&dx), "tick {tick} delta {dx}");
                } else {
                    assert_eq!(dx, 0.);
                }
            }
            let distance = (game.vesper().x - start) * dir;
            assert!((distance - (2.1 + lean * 0.315)).abs() < 1e-6);
            println!("dodge direction={sign} lean={lean} travel={distance:.3}");
            assert!(command(&mut game, sid, DODGE, -sign));
        }
    }
}

#[test]
fn jumps_keep_the_ordinary_vertical_arc_and_drop_input_ends_motion() {
    for launch in [0, 4] {
        let (mut game, sid) = expedition(SEED);
        let (mut control, _) = expedition(SEED);
        for t in 0..16 {
            if t == launch {
                assert!(command(&mut game, sid, DODGE, 1));
            }
            game.vesper_step_tick(0., t == 0);
            control.vesper_step_tick(0., t == 0);
            assert_eq!(game.vesper().y, control.vesper().y);
            assert_eq!(game.vesper().vy, control.vesper().vy);
        }
        assert!(game.vesper().x > control.vesper().x + 2.);
    }
    let (mut game, sid) = expedition(SEED);
    assert!(command(&mut game, sid, DODGE, 1));
    game.vesper_step_tick(0., false);
    let x = game.vesper().x;
    let tick = game.vesper().clock_ticks as u32;
    assert!(game.road_use(sid, tick, 264, 1));
    game.vesper_step_tick(0., false);
    assert_eq!(state(&game), (0, 46));
    assert_eq!(game.vesper().x, x);
}

fn place(game: &mut EidolithRuntime, sid: u64, x: i32, y: i32) {
    let w = game.vesper_mut();
    w.inventory[TILE_EARTH as usize] = 1;
    assert_eq!(
        w.place(sid, w.clock_ticks as u64 + 1, x, y, TILE_EARTH),
        PLACE_READY
    );
}

// An exact one-tick impact for window boundaries. The full patrol route
// below uses ordinary generated hunters and no injected projectiles.
fn incoming_bolt(game: &mut EidolithRuntime, side: f32) {
    let bolt = ProjectileSpec::preset(
        ProjectileKind::EnemyProjectile,
        500,
        1,
        game.vesper().x as f32 + side * 0.8,
        game.vesper().y as f32,
        -78. * side,
        0.,
    );
    game.vesper_mut()
        .leviathan
        .ensure_mut()
        .projectiles
        .spawn(bolt)
        .unwrap();
}

#[test]
fn an_adjacent_wall_refuses_launch_and_a_later_wall_interrupts_without_refund() {
    for dir in [-1, 1] {
        let (mut game, sid) = expedition(SEED);
        let ox = game.vesper().x;
        let col = ox.floor() as i32;
        let row = game.vesper().y.floor() as i32;
        place(&mut game, sid, col + dir, row);
        assert!(!command(&mut game, sid, DODGE, dir));
        assert_eq!(state(&game), (0, 0));
        assert!(command(&mut game, sid, DODGE, -dir));
        game.vesper_step_tick(0., false);
        place(&mut game, sid, col - dir * 2, row);
        for step in 2..=10 {
            if step == 5 {
                // The fifth step hits the newly built wall. A shot from
                // behind must connect even within the normal six-tick evade.
                assert_eq!(state(&game), (-dir, 44));
                incoming_bolt(&mut game, dir as f32);
            }
            game.vesper_step_tick(0., false);
            if step == 5 {
                assert_eq!(state(&game), (0, 43));
                assert_eq!(game.vesper().roots.hearth.hp, 98);
            }
            let w = game.vesper();
            assert!(!w.blocked(w.x, w.y));
            assert!((w.x - ox).abs() < 1.23);
        }
        assert_eq!(state(&game), (0, 38));
        assert!(!command(&mut game, sid, DODGE, dir));
    }
}

#[test]
fn active_guard_takes_precedence_and_bell_and_death_disable_field_motion() {
    let (mut game, sid) = expedition(SEED);
    game.vesper_mut().bell.view.site = Some(BellSite {
        x: 0,
        y: 0,
        lamp_x: 1,
    });
    assert!(!command(&mut game, sid, DODGE, 1));
    game.vesper_mut().bell.view.site = None;
    assert!(command(&mut game, sid, STRIKE, 95 << 16));
    assert!(command(&mut game, sid, GUARD, 0));
    assert!(!command(&mut game, sid, DODGE, 1));
    for _ in 0..24 {
        game.vesper_step_tick(0., false);
    }
    assert!(command(&mut game, sid, DODGE, 1));
    assert_eq!(state(&game), (1, 48));
    game.vesper_mut().hearth_damage(100);
    assert_eq!(game.vesper().roots.hearth.hp, 0);
    assert!(!command(&mut game, sid, DODGE, -1));
    assert!(game.road_use(sid, game.presentation_page(3)[1] as u32, 160, 0));
    assert_eq!(state(&game), (0, 0));
    let (mut game, sid) = expedition(SEED);
    assert!(command(&mut game, sid, STRIKE, 95 << 16));
    assert!(command(&mut game, sid, DODGE, 1));
    assert!(command(&mut game, sid, GUARD, 0));
    assert_eq!(state(&game), (0, 48));
    assert_eq!((frame(&game)[5] >> 16) & 255, 12);
}

#[test]
fn a_real_grapple_replaces_the_dodge_and_reattaching_does_not_resume_it() {
    let (mut game, sid) = expedition(SEED);
    let x = game.vesper().x.floor() as i32;
    let y = game.vesper().y.floor() as i32;
    place(&mut game, sid, x, y - 3);
    let up = (-100) & 65535;
    assert!(command(&mut game, sid, 259, up));
    assert!(!command(&mut game, sid, DODGE, 1));
    assert!(command(&mut game, sid, 259, up));
    assert!(command(&mut game, sid, DODGE, 1));
    assert!(command(&mut game, sid, 259, up));
    assert_eq!(state(&game), (0, 48));
    assert!(command(&mut game, sid, 259, up));
    let origin = game.vesper().x;
    game.vesper_step_tick(0., false);
    assert_eq!(game.vesper().x, origin);
    assert_eq!(state(&game), (0, 47));
}

#[test]
fn an_ordinary_strike_can_start_mid_dodge_without_extending_its_window() {
    let (mut game, sid) = build_profile(SEED, 5);
    assert!(command(&mut game, sid, DODGE, 1));
    game.vesper_step_tick(0., false);
    assert!(command(&mut game, sid, STRIKE, 95 << 16));
    assert_eq!(state(&game), (1, 47));
    assert_eq!((frame(&game)[5] >> 16) & 255, 12);
    assert!(!command(&mut game, sid, STRIKE, 95 << 16));
    for _ in 0..10 {
        game.vesper_step_tick(0., false);
    }
    assert_eq!(state(&game), (0, 37));
    assert_eq!((frame(&game)[5] >> 16) & 255, 2);
}

#[test]
fn incoming_enemy_bolt_passes_through_on_tick_six_but_hits_on_tick_seven() {
    for arrival in [6, 7] {
        let (mut game, sid) = expedition(SEED);
        assert!(command(&mut game, sid, DODGE, 1));
        for _ in 1..arrival {
            game.vesper_step_tick(0., false);
        }
        incoming_bolt(&mut game, 1.);
        game.vesper_step_tick(0., false);
        let p = frame(&game);
        assert_eq!(p[7], 0);
        assert_eq!((p[5] >> 8) & 255, 0);
        if arrival == 6 {
            assert_eq!(p[1], 1);
            assert!(p[9] as f64 / 64. < game.vesper().x);
            assert_eq!(game.vesper().roots.hearth.hp, 100);
        } else {
            assert_eq!(p[1], 0);
            assert_eq!(game.vesper().roots.hearth.hp, 98);
        }
    }
}

// Only normal play from a new expedition. Use the visible LEV1 trajectory,
// never a fabricated shot or a hidden actor position, to time the dodge.
fn run_patrol(seed: i64, profile: u16, evade: bool) -> i32 {
    let (mut game, sid) = build_profile(seed, profile);
    assert!(command(&mut game, sid, STRIKE, 95 << 16));
    for _ in 0..480 {
        game.vesper_step_tick(0., false);
        let p = frame(&game);
        if let Some(shot) = p[8..8 + 6 * p[1] as usize].chunks_exact(6).find(|shot| {
            let dx = f64::from(shot[1]) / 64. - game.vesper().x;
            let dy = f64::from(shot[2]) / 64. - game.vesper().y;
            (shot[0] >> 16) & 255 == 1 && dx.hypot(dy) <= 1.35
        }) {
            let dir = if shot[1] as f64 / 64. > game.vesper().x {
                1
            } else {
                -1
            };
            if evade {
                assert!(command(&mut game, sid, DODGE, dir));
            }
            for _ in 0..12 {
                game.vesper_step_tick(0., false);
            }
            let after = frame(&game);
            assert_eq!(after[7], 0);
            assert_eq!((after[5] >> 8) & 255, 0);
            return game.vesper().roots.hearth.hp;
        }
    }
    panic!("no patrol fire on seed {seed}");
}

#[test]
fn live_patrol_dodge_avoids_the_incoming_volley_without_parrying() {
    for (seed, profile) in [
        (50501, 2),
        (50502, 2),
        (50503, 2),
        (40101, 2),
        (139801, 2),
        (142, 2),
        (1963716225, 2),
        (50501, 5),
        (40101, 5),
        (1963716225, 5),
    ] {
        let exposed = run_patrol(seed, profile, false);
        let dodged = run_patrol(seed, profile, true);
        println!("seed={seed} profile={profile} hp stationary={exposed}, dodged={dodged}");
        assert_eq!((exposed, dodged), (98, 100));
    }
}

#[test]
fn world_identity_and_mid_step_pose_survive_dodge_on_every_continental_profile() {
    for profile in 1..=5 {
        let (mut game, sid) = build_profile(SEED, profile);
        let initial = game.vesper().x;
        let key = game.vesper().continental_key().unwrap();
        assert!(command(&mut game, sid, DODGE, 1) || command(&mut game, sid, DODGE, -1));
        for _ in 0..3 {
            game.vesper_step_tick(0., false);
        }
        let w = game.vesper();
        assert!((w.x - initial).abs() > 0.25);
        assert!(!w.blocked(w.x, w.y));
        let save = w.encode_save();
        let reopened = VesperWorld::decode_save(&save, sid + 1).unwrap();
        assert_eq!(reopened.terrain_version(), profile);
        assert_eq!(reopened.continental_key(), Some(key));
        assert_eq!((reopened.x, reopened.y, reopened.vy), (w.x, w.y, w.vy));
        assert_eq!(reopened.encode_save(), save);
    }
}
