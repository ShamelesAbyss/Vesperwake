// SPDX-License-Identifier: Apache-2.0
//! The ordinary Tiny 142 quarry, bought Maul and eight return steps used in
//! AnvilJourney. Tests start with an empty pack and never install a weapon.
use super::*;
use crate::ecosystem::EcologyState;
use std::sync::OnceLock;

const UP: i32 = 65536 - 100;
const WARNING: i32 = EcologyState::Telegraph as i32;

fn walk(w: &mut VesperWorld, col: i32) {
    for _ in 0..160 {
        let d = f64::from(col) + 0.5 - w.x;
        if d.abs() < 0.01 && w.grounded_last_tick {
            return;
        }
        w.step_tick((d / 0.11).clamp(-1., 1.), false);
    }
    panic!("blocked at {},{} toward {col}", w.x, w.y);
}

fn use_kit(w: &mut VesperWorld, page: i32, verb: i32) {
    let p = w.roots_frame(page);
    assert!(
        w.roots_use(w.world_session_id, p[1] as u32, verb),
        "{verb}: {p:?}"
    );
}

fn paid() -> &'static [u8] {
    static MAUL: OnceLock<Vec<u8>> = OnceLock::new();
    MAUL.get_or_init(|| {
        let key = WorldKey {
            seed: 142,
            size: Size::Tiny,
            id: [35; 16],
        };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        assert_eq!(w.inventory, [0; 6]);
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        for v in 120..=123 {
            use_kit(&mut w, 1, v);
        }
        walk(&mut w, 48);
        for _ in 0..5 {
            use_kit(&mut w, 1, 124);
            for _ in 0..15 {
                w.step_tick(0., false);
            }
        }
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        use_kit(&mut w, 1, 125);
        walk(&mut w, 42);
        let floor = |w: &VesperWorld| (w.y + 0.72).round() as i32;
        for y in 2..=13 {
            assert_eq!(floor(&w), y);
            for n in 1..=15 {
                w.step_tick(0., false);
                assert_eq!(
                    w.work_mine(w.world_session_id, w.clock_ticks as u64, 42, y),
                    if n == 15 { MINE_MINED } else { MINE_WORKING }
                );
            }
            for _ in 0..120 {
                w.step_tick(0., false);
                if w.grounded_last_tick && floor(&w) != y {
                    break;
                }
            }
        }
        assert_eq!((floor(&w), w.roots.timber, w.inventory[3]), (17, 12, 12));
        for (page, verb) in [(7, 241), (5, 212), (7, 245), (5, 212), (5, 213)] {
            use_kit(&mut w, page, verb);
        }
        assert_eq!(
            (w.roots_frame(5)[21], w.roots.timber, w.inventory[3]),
            (16, 8, 8)
        );
        for y in [15, 13, 11, 9, 7, 5, 3, 2] {
            w.step_tick(0., false);
            w.step_tick(0., true);
            for _ in 0..15 {
                w.step_tick(0., false);
                if w.y + 0.72 < f64::from(y) {
                    assert_eq!(
                        w.place(w.world_session_id, w.clock_ticks as u64, 42, y, TILE_STONE),
                        PLACE_READY
                    );
                    break;
                }
            }
            for _ in 0..120 {
                w.step_tick(0., false);
                if w.grounded_last_tick {
                    break;
                }
            }
            assert_eq!(floor(&w), y);
        }
        walk(&mut w, 52);
        assert_eq!((w.x, floor(&w), w.inventory[3]), (52.5, 2, 0));
        w.encode_save()
    })
}

fn run(wait: usize, steps: usize, axis: f64) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(paid()).unwrap();
    assert!(act(&mut g, sid, 258, UP));
    for _ in 0..wait {
        g.vesper_step_tick(0., false);
    }
    for _ in 0..steps {
        g.vesper_step_tick(axis, false);
    }
    assert_eq!(&g.presentation_page(96)[25..], &[0; 3]);
    g
}

fn hit(g: &mut EidolithRuntime, side: i32, tilt: i32) {
    let sid = g.vesper().world_session_id;
    let before = scene(g);
    let (lead, flank) = if side > 0 { (8, 12) } else { (12, 8) };
    assert_eq!(before[1..4], [0, 0, 2]);
    assert_eq!((before[lead] >> 16, before[lead + 3]), (WARNING, 40));
    let aim = ((100 * side) << 16) | tilt;
    assert!(act(g, sid, 258, aim));
    let p = scene(g);
    assert_eq!(p[1..4], [0, 0, 1]);
    assert_eq!(p[8..12], before[flank..flank + 4]);
    assert_eq!(
        (p[5] >> 8 & 255, p[5] >> 16 & 255, p[6], p[7]),
        (0, 20, before[6] + 1, before[7])
    );
    assert!(!act(g, sid, 258, aim));
    assert_eq!(scene(g), p);
}

fn jump(g: &mut EidolithRuntime, boost: bool) {
    let y = g.vesper().y;
    g.vesper_step_tick(0., true);
    let speed = if boost { -0.382 } else { -0.282 };
    assert!((g.vesper().vy - speed).abs() < 1e-8);
    assert!((g.vesper().y - y - speed).abs() < 1e-8);
    assert_eq!(&g.presentation_page(96)[25..], &[0; 3]);
}

#[test]
fn bellvault_is_a_choice_after_one_fatal_contact_on_either_flank() {
    for side in [-1, 1] {
        for (steps, age) in [(14, 0), (9, 19), (14, 20)] {
            let mut g = run(24 - steps, steps, f64::from(side));
            hit(&mut g, side, 6);
            let start = g.vesper().y;
            for n in 0..=age {
                let left = 20 - n;
                let code = if left == 0 { 0 } else { side * (1100 + left) };
                let p = g.presentation_page(96);
                assert_eq!(&p[25..], &[code, 0, 0], "side={side} steps={steps} age={n}");
                assert_eq!(g.vesper().y, start);
                assert_eq!(scene(&g)[5] >> 16 & 255, left);
                if n < age {
                    g.vesper_step_tick(0., false);
                }
            }
            jump(&mut g, age < 20);
            if age == 0 {
                let mut height = 0.0_f64;
                for _ in 0..50 {
                    g.vesper_step_tick(0., true);
                    height = height.max(start - g.vesper().y);
                }
                assert!((4.2..4.3).contains(&height));
                assert!(g.vesper().is_grounded());
                assert_eq!(scene(&g)[6], 1);
            }
        }
    }
}

#[test]
fn bellvault_requires_a_real_sprint_alignment_and_clean_footing() {
    for case in [
        "eight", "slow", "tilt", "turn", "stop", "gap", "guard", "close",
    ] {
        let (wait, steps, axis) = match case {
            "eight" => (16, 8, 1.),
            "slow" => (10, 14, 0.75),
            "close" => (10, 18, 1.),
            _ => (10, 14, 1.),
        };
        let mut g = run(wait, steps, axis);
        let sid = g.vesper().world_session_id;
        match case {
            "turn" => {
                g.vesper_step_tick(-1., false);
            }
            "stop" => {
                g.vesper_step_tick(0., false);
            }
            "guard" => assert!(act(&mut g, sid, 262, 0)),
            "gap" => assert_eq!(
                g.vesper_work_mine(sid, g.vesper().clock_ticks as u64, 55, 2),
                MINE_MINED
            ),
            _ => {}
        }
        hit(&mut g, 1, if case == "tilt" { 30 } else { 6 });
        assert_eq!(g.presentation_page(96)[25], 0, "{case}");
        jump(&mut g, false);
    }
}

#[test]
fn bellvault_has_no_cold_credit_and_never_serializes_boost_velocity() {
    let mut g = run(10, 14, 1.);
    let sid = g.vesper().world_session_id;
    let revision = g.vesper().wild_frame()[10] as u32;
    let before = scene(&g);
    assert!(!g.road_use(sid, revision + 1, 258, (100 << 16) | 6));
    assert_eq!(scene(&g), before);
    assert_eq!(g.presentation_page(96)[25], 0);
    hit(&mut g, 1, 6);
    let bytes = g.vesper_encode();
    assert_eq!(g.presentation_page(96)[25], 1120);
    let mut cold = EidolithRuntime::new(Default::default()).unwrap();
    cold.vesper_decode(&bytes).unwrap();
    assert_eq!(cold.vesper_encode(), bytes);
    assert_eq!(cold.presentation_page(5)[21], 16);
    assert_eq!(cold.presentation_page(96)[25], 0);
    jump(&mut cold, false);
    jump(&mut g, true);
    let live = g.vesper().vy;
    let air = g.vesper_encode();
    assert_eq!(g.vesper().vy, live);
    cold.vesper_decode(&air).unwrap();
    assert_eq!(cold.vesper_encode(), air);
    assert_eq!(cold.vesper().vy, -0.30);
    assert_eq!(
        (cold.vesper().x, cold.vesper().y),
        (g.vesper().x, g.vesper().y)
    );
    assert_eq!(cold.presentation_page(96)[25], 0);
}

#[test]
fn bellvault_is_spent_on_a_low_ceiling_and_lost_to_other_actions() {
    for case in ["roof", "stow", "block", "dodge", "lower", "wet"] {
        let mut g = run(10, 14, 1.);
        let sid = g.vesper().world_session_id;
        hit(&mut g, 1, 6);
        assert_eq!(g.presentation_page(96)[25], 1120);
        match case {
            "roof" => {
                let tile = g.vesper().tile(55, 2);
                assert_eq!(
                    g.vesper_work_mine(sid, g.vesper().clock_ticks as u64, 55, 2),
                    MINE_MINED
                );
                g.vesper_step_tick(0., false);
                assert_eq!(
                    g.vesper_place(sid, g.vesper().clock_ticks as u64, 54, -1, tile),
                    PLACE_READY
                );
                assert_eq!(g.presentation_page(96)[25], 1119);
                jump(&mut g, true);
                for _ in 0..16 {
                    g.vesper_step_tick(0., true);
                    assert!(g.vesper().y >= 0.72);
                }
                assert!(g.vesper().is_grounded());
                g.vesper_step_tick(0., false);
                assert_eq!(g.presentation_page(96)[25], 0);
                continue;
            }
            "stow" => {
                use_kit(g.vesper_mut(), 5, 214);
                use_kit(g.vesper_mut(), 5, 213);
            }
            "block" => assert!(act(&mut g, sid, 262, 0)),
            "dodge" => {
                assert!(act(&mut g, sid, 267, 1));
                g.vesper_step_tick(0., false);
            }
            "lower" => {
                assert!(g.vesper_mut().queue_down());
                g.vesper_step_tick(0., false);
                g.vesper_step_tick(0., false);
            }
            "wet" => {
                // A wet tick invalidates momentum even after drying out.
                let w = g.vesper_mut();
                w.measure_bellvault((w.x, w.y, true), true);
            }
            _ => unreachable!(),
        }
        assert_eq!(g.presentation_page(96)[25], 0, "{case}");
        jump(&mut g, false);
    }
}

#[test]
fn bellvault_never_stacks_with_a_counter_or_rewards_a_survivor_or_a_crowd() {
    // Vary only the contact under examination. The attack uses the same
    // earned hand, wake, warning and resolved positions as the paid run.
    for case in ["survive", "counter", "crowd", "released", "miss"] {
        let mut g = run(10, 14, 1.);
        let sid = g.vesper().world_session_id;
        let s = g.vesper_mut().leviathan.get_mut().unwrap();
        match case {
            "survive" => {
                s.ecosystem.hp[0] = 100.;
                s.ecosystem.max_hp[0] = 100.;
            }
            "counter" => s.player_combat.guard.counter_ready_ticks = 50,
            "crowd" => s.ecosystem.x[1] = 55.8,
            "released" => s.ecosystem.state[0] = EcologyState::AttackCommit,
            "miss" => {}
            _ => unreachable!(),
        }
        let aim = if case == "miss" { UP } else { (100 << 16) | 6 };
        assert!(act(&mut g, sid, 258, aim));
        let p = scene(&g);
        assert_eq!(
            p[6],
            match case {
                "miss" => 0,
                "crowd" => 2,
                _ => 1,
            },
            "{case}"
        );
        assert_eq!(p[5] >> 16 & 255, 20);
        assert_eq!(g.presentation_page(96)[25], 0, "{case}");
        jump(&mut g, false);
    }
}
