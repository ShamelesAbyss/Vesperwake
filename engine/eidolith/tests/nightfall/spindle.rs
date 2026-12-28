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
