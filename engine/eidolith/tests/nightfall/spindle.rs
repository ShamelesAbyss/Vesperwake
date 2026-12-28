// SPDX-License-Identifier: Apache-2.0
//! Carry the Bell Eater's earned pattern from NightWalk into a fresh session.
use super::*;
use eidolith::leviathan_bridge::LEVIATHAN_FRAME_MAGIC;
use eidolith::projectiles::ProjectileKind;
use eidolith::runtime::EidolithRuntime;

fn field(game: &EidolithRuntime, focus: i32, recovery: i32) -> [i32; 640] {
    // The field has no hunt shot. Its fan and strike clock live in LEV1.
    assert_eq!(
        &game.presentation_page(96)[24..],
        &[(6 << 8) | focus, 0, 0, 0]
    );
    let mut frame = [0; 640];
    let n = game.vesper().read_leviathan_frame(&mut frame);
    assert_eq!(frame[0], LEVIATHAN_FRAME_MAGIC);
    assert_eq!(n, (8 + 6 * frame[1] + 3 * frame[2] + 4 * frame[3]) as usize);
    assert_eq!((frame[5] >> 16) & 255, recovery);
    frame
}

fn fire(game: &mut EidolithRuntime, sid: u64, aim: i32) -> bool {
    let revision = game.vesper().wild_frame()[10] as u32;
    game.road_use(sid, revision, 258, aim)
}

#[test]
fn earned_bell_staff_wakes_in_the_field() {
    for (oath, side) in [(81, -1), (82, 1)] {
        bell_staff(oath, side);
    }
}

fn bell_staff(oath: i32, side: i32) {
    let key = WorldKey {
        seed: 1963716225,
        size: Size::Tiny,
        id: [oath as u8; 16],
    };
    let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
    wait(&mut w, 56);
    route(&mut w, oath, true, ROUTE.split_once("duel 2").unwrap().0);
    // A full pack and bench on their own cannot unlock the trophy pattern.
    let mut early = w.clone();
    let rev = early.roots_frame(7)[1] as u32;
    assert!(early.roots_use(early.world_session_id, rev, 257));
    assert_eq!(early.roots_frame(5)[25], 15);
    let rev = early.roots_frame(5)[1] as u32;
    assert!(!early.roots_use(early.world_session_id, rev, 212));

    claim(&mut w, 2, true);
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let old = game.vesper_decode(&w.encode_save()).unwrap();
    let before = game.presentation_page(5);
    assert_eq!((before[21], before[23], before[24]), (15, 4, 2));
    for (page, verb) in [(7, 257), (5, 212), (5, 213)] {
        let offer = game.presentation_page(page);
        if page == 5 {
            assert_eq!(offer[15], 28);
            assert!(offer[3..7].contains(&verb));
        }
        assert!(game.road_use(old, offer[1] as u32, verb, 0));
    }
    let equipped = game.vesper_encode();
    if oath == 81 {
        patrol(&equipped);
    }
    let sid = game.vesper_decode(&equipped).unwrap();
    assert_eq!(game.vesper_encode(), equipped);
    let kit = game.presentation_page(5);
    assert_eq!((kit[21], kit[23], kit[24]), (28, 4, 2));
    assert_eq!(kit[8], before[8] - 1);
    assert_eq!(game.vesper().inventory[4], w.inventory[4] - 1);
    assert_eq!(game.vesper().copper, w.copper - 1);
    assert_eq!(game.vesper().wild_frame()[12], w.wild_frame()[12]);

    let aim = ((side * 80) << 16) | (-60 & 65535);
    assert!(!fire(&mut game, old, aim));
    assert!(!fire(&mut game, sid, 0));
    assert_eq!(field(&game, 120, 0)[1], 0);
    assert!(fire(&mut game, sid, aim));
    let fan = field(&game, 60, 14);
    assert_eq!(fan[1], 3);
    // Signed velocity in 1/64 tile/s. The 13.2 tile/s centre bolt
    // follows the paid vector, with one bolt to either side of that ray.
    let mut vy = [0; 3];
    for (i, bolt) in fan[8..26].chunks_exact(6).enumerate() {
        assert_eq!(bolt[0] & 255, ProjectileKind::MagicBolt as i32);
        assert_eq!((bolt[0] >> 16) & 255, 0);
        assert_eq!(bolt[3].signum(), side);
        vy[i] = bolt[4];
        if bolt[4] == -507 {
            assert_eq!(bolt[3], 676 * side);
        }
    }
    vy.sort();
    assert!(vy[0] < -507 && vy[1] == -507 && vy[2] > -507);

    // Holding the trigger cannot pay twice, even at one tick to go.
    for age in 0..14 {
        assert!(!fire(&mut game, sid, aim));
        field(&game, 60 + age, 14 - age);
        game.vesper_step_tick(0., false);
    }
    field(&game, 74, 0);
    assert!(fire(&mut game, sid, aim));
    // Recovery ends at 28 focus. The next paid fan still has to wait for 60.
    for focus in 14..60 {
        assert!(!fire(&mut game, sid, aim));
        field(&game, focus, (28 - focus).max(0));
        game.vesper_step_tick(0., false);
    }
    field(&game, 60, 0);
    assert!(fire(&mut game, sid, aim));
    field(&game, 0, 14);
}

// Reopen at the repaired home with no borrowed patrol, bolts or combat clocks.
// The first paid cast wakes the two local hunters without aiming at either.
fn patrol(equipped: &[u8]) {
    let mut w = VesperWorld::decode_save(equipped, 100).unwrap();
    rise(&mut w);
    stride(&mut w, 238);
    let home = w.encode_save();
    #[derive(Clone, Copy, PartialEq)]
    enum Trial {
        Raised,
        Lowered,
        Block,
        Close,
        Miss,
        Skill,
    }
    use Trial::*;
    for trial in [Raised, Lowered, Block, Close, Miss, Skill] {
        let mut game = EidolithRuntime::new(Default::default()).unwrap();
        let sid = game.vesper_decode(&home).unwrap();
        assert_eq!(field(&game, 120, 0)[3], 0);
        assert!(fire(&mut game, sid, 65536 - 100));
        assert_eq!(field(&game, 60, 14)[3], 2);

        // A guard at +50 blocks both bolts. Waiting until +58 reflects
        // them instead. Step west after contact, then plant both feet.
        let block = trial == Block;
        let release = if trial == Lowered { 84 } else { 79 };
        for age in 1..=release {
            let retreat = trial != Close && (66..=78).contains(&age);
            game.vesper_step_tick(if retreat { -1. } else { 0. }, false);
            if age == if block { 50 } else { 58 } {
                let rev = game.vesper().wild_frame()[10] as u32;
                assert!(game.road_use(sid, rev, 262, 0));
            }
            if age == 65 {
                let contact = field(&game, 120, 0);
                assert_eq!(
                    (contact[7], contact[5] >> 8 & 255),
                    if block { (0, 0) } else { (2, 90) }
                );
            }
        }
        let p = field(&game, 120, 0);
        let counter = if block { 0 } else { 90 - (release - 65) };
        assert_eq!(p[5] >> 8 & 255, counter);
        assert_eq!(
            game.presentation_page(96)[17],
            if block || trial == Lowered { 0 } else { 3 }
        );
        assert_eq!((p[1], p[2], p[3]), (0, 0, 2));
        assert_eq!((p[8] & 65535, p[11]), (25, if block { 40 } else { 16 }));
        let w = game.vesper();
        assert!(w.is_grounded());
        let dx = f64::from(p[9]) / 64. - w.x;
        let dy = f64::from(p[10]) / 64. - w.y;
        let d = dx.hypot(dy);
        assert!(dx > 0. && d <= 9.);
        assert_eq!(d > 4., trial != Close);
        let mut aim =
            (((100. * dx / d).round() as i32) << 16) | ((100. * dy / d).round() as i32 & 65535);
        if trial == Miss {
            aim = (100 << 16) | (-15 & 65535);
        }
        let rev = w.wild_frame()[10] as u32;
        assert!(!fire(&mut game, sid, 0));
        assert_eq!(field(&game, 120, 0), p);
        let verb = if trial == Skill { 263 } else { 258 };
        assert!(game.road_use(sid, rev, verb, aim));
        let fan = field(&game, 60, 14);
        let needle = matches!(trial, Raised | Lowered);
        assert_eq!(fan[5] >> 8 & 255, if needle { 0 } else { counter });
        assert!(!fire(&mut game, sid, aim));
        assert_eq!(field(&game, 60, 14), fan);
        assert_eq!(fan[1], 3);
        let (speed, spread) = if needle { (20.4, 0.04) } else { (13.2, 0.32) };
        let mut angles = [0.; 3];
        for (i, b) in fan[8..26].chunks_exact(6).enumerate() {
            assert_eq!(b[0] & 255, ProjectileKind::MagicBolt as i32);
            let (x, y) = (f64::from(b[3]), f64::from(b[4]));
            assert!((x.hypot(y) / 64. - speed).abs() < 0.02);
            angles[i] = y.atan2(x);
        }
        angles.sort_by(f64::total_cmp);
        assert!((angles[2] - angles[0] - spread).abs() < 0.003);

        // Same aim and reflected damage. Only the paid primary has
        // reached the eastern hunter at +11. The west hunter survives.
        if matches!(trial, Raised | Skill) {
            for age in 1..=11 {
                game.vesper_step_tick(0., false);
                let live = field(&game, 60 + age, 14 - age);
                if trial == Raised && age == 11 {
                    assert_eq!((live[3], live[6]), (1, 3));
                    let survivor = (8 + live[1] * 6) as usize;
                    assert_eq!((live[survivor] & 65535, live[survivor + 3]), (29, 16));
                } else {
                    assert_eq!((live[3], live[6]), (2, 2));
                }
            }
        }
    }
}
