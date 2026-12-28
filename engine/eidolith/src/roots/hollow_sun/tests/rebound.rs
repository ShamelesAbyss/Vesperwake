// SPDX-License-Identifier: Apache-2.0
//! The forge and the bore are both ordinary walks on the same Tiny world.
use super::*;
use crate::leviathan_bridge::longpoint_tests::kit;
use crate::runtime::EidolithRuntime;

fn equipped() -> VesperWorld {
    let w = VesperWorld::decode_save(&kit(142, true), 1).unwrap();
    assert_eq!(w.roots_frame(5)[18], 6);
    light(w)
}

fn launch(g: &mut EidolithRuntime) {
    assert!(g.vesper().is_grounded());
    for n in 0..17 {
        g.vesper_step_tick(if n < 9 { -1. } else { 0. }, n == 0);
    }
    let w = g.vesper();
    assert!((w.x - 28.51).abs() < 0.02 && w.vy > 0. && !w.is_grounded());
}

#[test]
fn one_paid_downstroke_per_flight_including_after_a_cold_reopen() {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(&equipped().encode_save()).unwrap();
    launch(&mut g);
    let w = g.vesper();
    assert_eq!(&w.roots_frame(126)[..4], &[SUN, 28, 53, 1]);
    let tick = w.clock_ticks as u32;
    let (x, y, epoch) = (w.x, w.y, w.terrain_epoch);
    let before = w.encode_save();
    assert!(!g.road_use(sid, tick - 1, 281, 100));
    assert!(!g.road_use(sid + 1, tick, 281, 100));
    assert!(!g.road_use(sid, tick, 281, -100 & 65535));
    assert_eq!(before, g.vesper_encode());
    assert!(g.road_use(sid, tick, 281, 100));
    assert!(!g.road_use(sid, tick, 281, 100));
    let w = g.vesper();
    assert_eq!((w.x, w.y, w.vy, w.terrain_epoch), (x, y, -0.30, epoch));
    assert_eq!(w.roots_frame(5)[18], 5);
    let saved = w.encode_save();
    for cold in [false, true] {
        let sid = if cold {
            g.vesper_decode(&saved).unwrap()
        } else {
            sid
        };
        let (_, _, speed, ..) = g.vesper_step_tick(0., false);
        assert!((speed + 0.282).abs() < 1e-9);
        for _ in 1..17 {
            g.vesper_step_tick(0., false);
        }
        let w = g.vesper();
        assert!(w.y < y - 2. && w.vy > 0.);
        assert_eq!(&w.roots_frame(126)[..4], &[SUN, 28, 53, 1]);
        let speed = w.vy;
        assert!(g.road_use(sid, tick + 17, 281, 100));
        assert_eq!(g.vesper().vy, speed);
        assert_eq!(g.vesper().roots_frame(5)[18], 4);
        for _ in 0..50 {
            g.vesper_step_tick(0., false);
        }
        assert!(g.vesper().is_grounded() && !g.vesper().swoop.spent);
        assert_eq!(g.vesper().tile(28, 53), TILE_LUMEN);
    }
}

#[test]
fn ordinary_aim_a_missed_ray_and_a_harvested_lens_still_pay_for_normal_arrows() {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let mut w = equipped();
    for (verb, aim) in [(258, 100), (281, (20 << 16) | 98), (281, 100)] {
        if (verb, aim) == (281, 100) {
            pick(&mut w, 27, 53);
            assert_eq!(w.tile(28, 53), TILE_AIR);
        }
        let sid = g.vesper_decode(&w.encode_save()).unwrap();
        launch(&mut g);
        let hero = g.vesper();
        let revision = if verb == 258 {
            hero.wild_frame()[10] as u32
        } else {
            hero.clock_ticks as u32
        };
        let speed = hero.vy;
        assert!(g.road_use(sid, revision, verb, aim));
        assert_eq!(g.vesper().vy, speed);
        assert!(!g.vesper().swoop.spent);
        assert_eq!(g.vesper().roots_frame(5)[18], 5);
    }
}

#[test]
fn an_empty_hand_cannot_buy_lift() {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(&vault().encode_save()).unwrap();
    launch(&mut g);
    let hero = g.vesper();
    let speed = hero.vy;
    let revision = hero.clock_ticks as u32;
    assert!(g.road_use(sid, revision, 281, 100));
    assert_eq!(g.vesper().vy, speed);
    assert!(!g.vesper().swoop.spent);
}
