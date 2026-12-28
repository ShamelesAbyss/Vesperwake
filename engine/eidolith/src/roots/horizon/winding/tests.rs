// SPDX-License-Identifier: Apache-2.0
use super::super::hike::*;
use crate::vesper_world::*;

const ROPE: i32 = 1 << 11;
const RIDE: i32 = 1 << 12;
const WEIGHTS: i32 = 1 << 13;

fn descend_and_fit(seed: i64, column: i32) -> VesperWorld {
    let mut w = landing(seed);
    for _ in 0..30 {
        w.step_tick(0., false);
    }
    walk(&mut w, column);
    assert_eq!(w.roots_frame(119)[27] >> 16, 0);
    let (a, offset) = w.atlas().unwrap();
    let landing = a.winding_floor() - offset;
    for _ in 0..100 {
        if floor(&w) == landing {
            break;
        }
        let y = floor(&w);
        pick(&mut w, column, y);
        settle(&mut w);
    }
    let hint = w.roots_frame(119);
    assert_eq!(hint[27] >> 16, landing + 16384);
    assert_eq!(hint[24] & 2, 0);
    let stock = w.inventory[TILE_STONE as usize];
    for dx in [-2, 2] {
        w.step_tick(0., false);
        build(&mut w, column + dx, landing - 3, TILE_STONE);
    }
    assert_eq!(w.inventory[TILE_STONE as usize], stock - 2);
    w = reopen(&w);
    descend(&mut w, column, 1);
    assert_eq!(w.roots_frame(119)[27], WEIGHTS);
    let chapel = floor(&w);
    for dx in [-2, 2] {
        assert!(!w.on_winding_line());
        w.step_tick(0., false);
        build(&mut w, column + dx, chapel - 3, TILE_LUMEN);
    }
    assert_eq!(w.roots_frame(119)[27], WEIGHTS | ROPE);
    reopen(&w)
}

#[test]
fn two_landings_one_shaft_return_to_the_surface_without_spending_another_block() {
    for (seed, x) in [(142, 301), (541, -165)] {
        let mut w = descend_and_fit(seed, x);
        let roof = w.surface(x);
        let stock = w.inventory;
        let terrain = w.terrain_epoch;
        w.step_tick(0., true);
        for _ in 0..12 {
            w.step_tick(0., true);
        }
        assert!(w.winding);
        assert_eq!(w.roots_frame(119)[27] & RIDE, RIDE);
        let mut again = VesperWorld::decode_save(&w.encode_save(), 3).unwrap();
        assert_eq!(w.y, again.y);
        assert!(!again.winding);
        again.step_tick(0., false);
        again.step_tick(0., true);
        assert!(again.winding);
        again.step_tick(0., false);
        again.step_tick(0., true);
        assert!(!again.winding && again.vy >= 0.);
        again.step_tick(0., false);
        again.step_tick(0., true);
        w = again;
        for _ in 0..480 {
            if w.y + 0.72 <= f64::from(roof) {
                break;
            }
            assert!(w.winding, "stopped {} at {}", seed, w.y);
            w.step_tick(0., false);
        }
        assert!(w.y + 0.72 <= f64::from(roof));
        for _ in 0..10 {
            w.step_tick(1., false);
        }
        assert!(!w.winding);
        settle(&mut w);
        assert_eq!(w.x.floor() as i32, x + 1);
        assert_eq!(floor(&w), w.surface(x + 1));
        assert_eq!(w.inventory, stock);
        assert_eq!(w.terrain_epoch, terrain);
        reopen(&w);
    }
}

#[test]
fn a_real_ceiling_stops_the_motor_and_a_reclaimed_lamp_disables_the_line() {
    let mut w = descend_and_fit(142, 301);
    w.step_tick(0., false);
    build(&mut w, 301, 73, TILE_STONE);
    w.step_tick(0., true);
    for _ in 0..20 {
        w.step_tick(0., false);
        assert!(w.y - 0.72 >= 74.);
    }
    assert!(!w.winding);
    settle(&mut w);
    assert_eq!(w.tile(301, 73), TILE_STONE);
    pick(&mut w, 301, 73);
    let old = w.inventory[TILE_LUMEN as usize];
    pick(&mut w, 299, 73);
    assert_eq!(w.inventory[TILE_LUMEN as usize], old + 1);
    w = reopen(&w);
    assert_eq!(w.roots_frame(119)[27], WEIGHTS);
    w.step_tick(0., true);
    assert!(!w.winding && w.vy < 0.);
    for _ in 0..8 {
        w.step_tick(0., false);
    }
    let v = w.vy;
    w.step_tick(0., true);
    assert!(!w.winding && w.vy > v);
}

#[test]
fn jump_cannot_bypass_a_hunt_bell_or_missing_counterweight() {
    let w = descend_and_fit(142, 301);
    let mut duel = w.clone();
    let sid = duel.world_session_id;
    assert!(duel.wild_use(sid, duel.wild_frame()[10] as u32, 99));
    assert!(duel.wild_use(sid, duel.wild_frame()[10] as u32, 85));
    assert!(duel.wild.hunt.is_some());
    assert!(!duel.on_winding_line());
    let mut bell = w.clone();
    bell.bell.view.site = Some(BellSite {
        x: 301,
        y: 76,
        lamp_x: 299,
    });
    assert!(!bell.on_winding_line());
    let mut mount = w.clone();
    mount.wild.action.riding = true;
    assert!(!mount.on_winding_line());
    let mut hook = w.clone();
    hook.wild.action.anchor = Some((299, 73));
    assert!(!hook.on_winding_line());
    let mut lift = w.clone();
    lift.lift_ticks = 1;
    assert!(!lift.on_winding_line());
    let mut leave = w.clone();
    leave.x += 1.;
    assert!(!leave.on_winding_line());

    // Brake just above the second landing and steer onto its east shoulder.
    let mut ride = w;
    ride.step_tick(0., true);
    for _ in 0..96 {
        if ride.y + 0.72 < 51. {
            break;
        }
        ride.step_tick(0., false);
    }
    assert!(ride.winding);
    ride.step_tick(1., true);
    for _ in 0..9 {
        ride.step_tick(1., false);
    }
    settle(&mut ride);
    assert_eq!(floor(&ride), 52);
    let stock = ride.inventory[TILE_STONE as usize];
    pick(&mut ride, 303, 49);
    assert_eq!(ride.inventory[TILE_STONE as usize], stock + 1);
    let back = reopen(&ride);
    assert_eq!(back.roots_frame(119)[27] & (WEIGHTS | ROPE | RIDE), 0);
    assert_ne!(back.roots_frame(119)[2] & 2, 0);
}

// This checks generator geometry only. The two climbs above are played from empty slots.
#[test]
fn both_bracket_rows_are_accessible_air_on_every_world_size() {
    use crate::{genesis::Size, worldforge::WorldKey};
    for size in Size::ALL {
        for seed in [-905, 142, 2918013] {
            let w = VesperWorld::begin_forged(
                WorldKey {
                    size,
                    seed,
                    id: [39; 16],
                },
                1,
                Default::default(),
            )
            .unwrap();
            let (atlas, offset) = w.atlas().unwrap();
            let (x, bottom) = atlas.places[1];
            let top = atlas.winding_floor() - offset;
            assert!((w.surface(x) + 4..bottom - offset - 4).contains(&top));
            for y in [top, bottom - offset] {
                assert!((-16383..=16383).contains(&y));
                for dx in -2..=2 {
                    for h in 1..=3 {
                        assert_eq!(w.tile(x + dx, y - h), TILE_AIR);
                    }
                    assert!(w.editable(x + dx, y - 3));
                    assert_ne!(w.tile(x + dx, y), TILE_AIR);
                }
            }
        }
    }
}
