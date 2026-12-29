// SPDX-License-Identifier: Apache-2.0
use super::super::horizon::hike::*;
use crate::vesper_world::*;

fn eyrie() -> VesperWorld {
    let (mut w, _spawn, pit) = trade_for_light(142);
    walk(&mut w, pit);
    descend(&mut w, pit, 7);
    assert_eq!(floor(&w), 17);
    for y in (3..=15).rev().step_by(2) {
        climb(&mut w, pit, y);
    }
    climb(&mut w, pit, 1);
    climb(&mut w, pit, -1);
    for x in [pit - 1, pit + 1] {
        w.step_tick(0., false);
        build(&mut w, x, -1, TILE_STONE);
    }
    assert_eq!(floor(&w), -1);
    assert_eq!(w.inventory[3..=4], [1, 1]);
    assert!(!w.weather_is_rain(pit));
    assert_ne!(w.wild_frame()[26], 85);
    reopen(&w)
}

fn call(w: &mut VesperWorld, verb: i32) {
    let p = w.wild_frame();
    assert!([p[8], p[9], p[26]].contains(&verb), "{verb} {p:?}");
    assert!(w.wild_use(w.world_session_id, p[10] as u32, verb));
}

fn rainy(mut w: VesperWorld) -> VesperWorld {
    while w.clock_ticks < WEATHER_TICKS {
        w.step_tick(0., false);
    }
    assert!(w.weather_is_rain(42));
    reopen(&w)
}

#[test]
fn squall_roof_missed_wing_or_closed_weather_breaks_an_unclaimed_call() {
    let mut w = rainy(eyrie());
    let p = w.wild_frame();
    assert_eq!((p[11], p[26]), (4, 85));
    for (x, y) in [(41, -3), (43, 0), (41, 1)] {
        let mut other = reopen(&w);
        other.step_tick(0., false);
        build(&mut other, x, y, TILE_STONE);
        assert!(other.station(42, -1).is_none());
        pick(&mut other, x, y);
        assert_eq!(other.wild_frame()[26], 85);
    }
    for side in [41, 43] {
        let mut missing = reopen(&w);
        pick(&mut missing, side, -1);
        assert!(missing.station(42, -1).is_none());
        assert!(!missing.wild_use(missing.world_session_id, p[10] as u32, 85));
        assert_eq!(missing.inventory[3..=4], [2, 1]);
    }
    let stock = w.inventory;
    call(&mut w, 85);
    w.step_tick(0., false);
    call(&mut w, 90);
    assert_eq!(w.inventory, stock);
    assert_eq!(w.wild_frame()[12], 0);
    let mut dry = reopen(&w);
    for _ in 0..(12 * WEATHER_TICKS) {
        if !dry.weather_is_rain(42) {
            break;
        }
        dry.step_tick(0., false);
    }
    assert!(!dry.weather_is_rain(42));
    assert_ne!(dry.wild_frame()[26], 85);
    assert!(!dry.wild_use(dry.world_session_id, p[10] as u32, 85));
    assert_eq!(dry.inventory, stock);
}

#[test]
fn squall_first_relic_from_trade_and_building_survives_reopen() {
    let mut w = rainy(eyrie());
    let p = w.wild_frame();
    assert_eq!((p[11], p[12], p[22] & 1, p[23], p[26]), (4, 0, 0, 0, 85));
    call(&mut w, 85);
    let mut strikes = 0;
    for _ in 0..4800 {
        w.step_tick(0., false);
        let p = w.wild_frame();
        assert_eq!(w.inventory[3..=4], [1, 1]);
        match p[14] {
            1 => call(&mut w, if p[19] % 2 == 1 { 86 } else { 87 }),
            3 if p[8] == 88 => {
                call(&mut w, 88);
                strikes += 1;
            }
            4 => {
                assert!(strikes > 0);
                call(&mut w, 89);
                let mut back = reopen(&w);
                let done = back.wild_frame();
                assert_eq!((done[12], done[22] & 1, done[23]), (8, 1, 1));
                assert_eq!(back.inventory[3..=4], [0, 4]);
                assert!(!back.wild_use(back.world_session_id, p[10] as u32, 89));
                call(&mut back, 83);
                assert!(back.lift_ticks > 0);
                return;
            }
            5 => panic!("lost {p:?}"),
            _ => {}
        }
    }
    panic!("unfinished {:?}", w.wild_frame());
}
