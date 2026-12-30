// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::runtime::EidolithRuntime;

fn garden() -> Vec<u8> {
    let mut w = lamps();
    walk(&mut w, 89);
    assert_eq!(w.foot(), (89, -20));
    place(&mut w, -1, TILE_LUMEN);
    place(&mut w, 1, TILE_LUMEN);
    w.encode_save()
}

fn prepare(start: &[u8], cold: bool) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    g.vesper_decode(start).unwrap();
    let w = g.vesper_mut();
    command(w, 98);
    assert_eq!(w.inventory, [0, 1, 2, 3, 0, 0]);
    assert_eq!(w.wild_frame()[16], 98);
    if cold {
        let after = w.encode_save();
        g.vesper_decode(&after).unwrap();
    }
    let w = g.vesper_mut();
    assert!(!w.wild_use(w.world_session_id, w.wild_frame()[10] as u32, 98));
    dig(w, 88, -21);
    dig(w, 90, -21);
    wait(w, 660);
    assert_eq!(w.inventory, [0, 1, 2, 3, 2, 0]);
    assert_eq!(w.wild_frame()[16], if cold { 0 } else { 98 });
    assert!(w.pollenveil());
    no_gifts(w);
    g
}

#[derive(Debug)]
struct Shot {
    origin: (i32, i32),
    velocity: (i32, i32),
    life: i32,
    impact: i32,
}

// WLD1 input and LEV1 readback only. Compare the same jump across a
// save boundary, and the same brew with and without vacating the vine.
fn shot(mut g: EidolithRuntime, low: bool, jump: i32, strides: i32) -> Shot {
    let w = g.vesper();
    let sid = w.world_session_id;
    let start = w.clock_ticks;
    let fire = if low { 47 } else { 35 };
    let mut hit = 0;
    let mut origin = (0, 0);
    let mut velocity = (0, 0);
    let mut p = [0; 640];
    assert!(g.road_use(sid, w.wild_frame()[10] as u32, 258, 65536 - 100));
    for tick in 1..=99 {
        if low && tick <= 17 {
            assert!(g.road_use(sid, g.vesper().clock_ticks as u32, 264, 1));
        }
        let axis = if (48..48 + strides).contains(&tick) {
            1.
        } else {
            0.
        };
        g.vesper_step_tick(axis, tick == jump);
        let w = g.vesper();
        assert_eq!(w.clock_ticks, start + i64::from(tick));
        if tick == 17 {
            assert_eq!(g.presentation_page(96)[16], if low { 2 } else { 0 });
        }
        if tick <= fire {
            let n = w.read_leviathan_frame(&mut p);
            let first = n - 8;
            assert_eq!(p[3], 2);
            assert_eq!(p[first] & 65535, 27);
            assert_eq!(
                p[first] >> 16,
                if tick < 17 {
                    6
                } else if tick < fire {
                    7
                } else {
                    8
                }
            );
            assert_eq!(p[1], i32::from(tick == fire));
            if tick == fire {
                assert_eq!((p[8] >> 16 & 255, p[9]), (1, p[first + 1]));
                assert!(p[11] < 0);
                origin = (p[9], p[10]);
                velocity = (p[11], p[12]);
            }
        }
        if hit == 0 && w.roots.hearth.hp < 100 {
            hit = tick;
        }
    }
    let w = g.vesper();
    assert_eq!(w.inventory, [0, 1, 2, 3, 2, 0]);
    assert_eq!(w.wild.action.ward, 0);
    Shot {
        origin,
        velocity,
        life: w.roots.hearth.hp,
        impact: hit,
    }
}

#[test]
fn prepared_jump_draws_the_bolt_to_the_vine() {
    let start = garden();
    let cold = shot(prepare(&start, true), true, 44, 20);
    let still = shot(prepare(&start, false), true, 0, 0);
    let escaped = shot(prepare(&start, false), true, 44, 20);
    println!("cold={cold:?} still={still:?} escaped={escaped:?}");
    assert_eq!(cold.origin, escaped.origin);
    assert_eq!(still.velocity, escaped.velocity);
    assert!(cold.velocity.1 < escaped.velocity.1);
    assert_eq!((cold.life, still.life, escaped.life), (98, 98, 100));
    assert!(cold.impact > 47 && still.impact > 47 && escaped.impact == 0);
}

#[test]
fn standing_up_and_expiry_leave_normal_tracking_intact() {
    let start = garden();
    // The crouch has to predate the ring. Upright, the existing 18-tick
    // wind-up follows the exact same arc whether the brew is live or not.
    let cold = shot(prepare(&start, true), false, 32, 0);
    let high = shot(prepare(&start, false), false, 32, 0);
    assert_eq!(cold.velocity, high.velocity);
    assert!(high.velocity.1 < -100);

    // Allow the actual paid remedy to time out while the vine stays ripe.
    let mut g = prepare(&start, false);
    let w = g.vesper_mut();
    let (98, end) = w.wild.remedy.unwrap() else {
        panic!("missing wax brew")
    };
    wait(w, (end - w.clock_ticks) as i32);
    assert!(w.pollenveil());
    assert_eq!(w.wild_frame()[16], 0);
    let expired = shot(g, true, 44, 20);
    assert!(expired.velocity.1 < -100);
    assert_eq!(expired.life, 98);
}
