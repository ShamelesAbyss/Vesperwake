// SPDX-License-Identifier: Apache-2.0
//! Gear, tools, transport and offering earned along the actual intake route.
use super::*;
use eidolith::runtime::EidolithRuntime;

fn equip(id: i32) -> Vec<u8> {
    let mut w = earned_harvest();
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    play(&mut w, 81);
    idle(&mut w, 18);
    if id == 13 {
        // Lift past the aqueduct, then cut down to the west copper vein.
        play(&mut w, 83);
        walk(&mut w, -14);
        play(&mut w, 83);
        walk(&mut w, -18);
        for y in 6..=14 {
            mine(&mut w, -18, y);
            land(&mut w);
        }
        assert_eq!(w.copper, 1);
        select(&mut w, 12);
        tap(&mut w, 212);
    } else {
        assert!(w.craft(RECIPE_PRESS_STONE, 1));
    }
    select(&mut w, id);
    tap(&mut w, 212);
    tap(&mut w, 213);
    play(&mut w, 83);
    walk(&mut w, -12);
    assert_eq!(w.wild_frame()[11], 1);
    assert_eq!(w.roots_frame(5)[21], id);
    w.encode_save()
}

fn act(g: &mut EidolithRuntime, verb: i32, rune: i32) {
    let rev = g.vesper().wild_frame()[10] as u32;
    let sid = g.vesper().world_session_id;
    assert!(!g.road_use(sid + 1, rev, verb, rune));
    assert!(g.road_use(sid, rev, verb, rune));
    assert!(!g.road_use(sid, rev, verb, rune));
}

fn interrupt(save: &[u8], retreat: bool, remaining: i32, offset: f64) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    g.vesper_decode(save).unwrap();
    assert_eq!(g.vesper().encode_save(), save);
    act(&mut g, 85, 0);
    let origin = g.vesper().x;
    for _ in 0..240 {
        let p = g.vesper().wild_frame();
        if p[14] == 1 && p[15] == remaining {
            assert_eq!(p[5] & 1, 1);
            let dx = f64::from(p[2]) / 16. - g.vesper().x;
            let dy = f64::from(p[3]) / 16. - g.vesper().y;
            assert_eq!(dx.hypot(dy) >= 3., retreat);
            let angle = dy.atan2(dx) + offset;
            let rune = ((angle.cos() * 95.).round() as i32) << 16
                | ((angle.sin() * 95.).round() as i32 & 65535);
            act(&mut g, 258, rune);
            let hit = g.vesper().wild_frame();
            assert_eq!(hit[5] & 9, 8);
            assert!(hit[12] < 180 && hit[12] > 0);
            eprintln!(
                "kit {} aim {:.2} reach {:.2} remaining {remaining} critical={} stagger={}",
                g.vesper().roots_frame(5)[21],
                offset,
                dx.hypot(dy),
                hit[5] & 32 != 0,
                hit[5] & 16 != 0
            );
            return g;
        }
        g.vesper_step_tick(
            if retreat && g.vesper().x > origin - 2. {
                -1.
            } else {
                0.
            },
            false,
        );
    }
    panic!("no plate opening");
}

fn impact(g: &mut EidolithRuntime, guard: i32) -> i32 {
    for _ in 0..200 {
        let p = g.vesper().wild_frame();
        if p[14] == 3 {
            return (p[5] >> 24) & 7;
        }
        if p[15] == guard {
            act(g, 262, 0);
        }
        // Return to the marked danger so movement grants no free counter.
        let dx = f64::from(p[21]) + 0.5 - g.vesper().x;
        g.vesper_step_tick((dx / 0.11).clamp(-1., 1.), false);
    }
    panic!("attack did not resolve");
}

fn finish(g: &mut EidolithRuntime, id: i32) {
    let stone = g.vesper().inventory[3];
    for _ in 0..3000 {
        let p = g.vesper().wild_frame();
        match p[14] {
            1 => act(g, if p[19] % 2 == 1 { 86 } else { 87 }, 0),
            3 if p[8] == 88 => act(g, 88, 0),
            4 => {
                act(g, 89, 0);
                let b = g.vesper().encode_save();
                let w = VesperWorld::decode_save(&b, SID).unwrap();
                assert_eq!(w.encode_save(), b);
                assert_eq!(w.inventory[3], stone - 1);
                assert_eq!(w.wild_frame()[12], 1);
                assert_eq!(w.roots_frame(5)[21], id);
                return;
            }
            _ => {}
        }
        g.vesper_step_tick(0., false);
    }
    panic!("failed to claim");
}

#[test]
fn crafted_spear_needs_both_leverage_and_a_clear_aim_and_never_cancels_impact() {
    let save = equip(1);
    for (back, offset, breaks) in [(true, 0., true), (false, 0., false), (true, 0.26, false)] {
        let mut g = interrupt(&save, back, 120, offset);
        let p = g.vesper().wild_frame();
        assert_eq!(p[5] & 16 != 0, breaks);
        assert_eq!(impact(&mut g, -1), 3);
        assert_eq!(g.vesper().wild_frame()[16], 2);
        finish(&mut g, 1);
    }
}

#[test]
fn crafted_sword_rewards_a_precise_cut_then_guard_without_conferring_passive_cover() {
    let save = equip(13);
    for (remaining, guard, defense) in [(90, 18, 1), (120, 18, 4), (90, -1, 3), (120, 6, 1)] {
        let mut g = interrupt(&save, false, remaining, 0.);
        assert_eq!(g.vesper().wild_frame()[5] & 32 != 0, remaining == 90);
        assert_eq!(impact(&mut g, guard), defense);
        let p = g.vesper().wild_frame();
        assert_eq!(p[5] & 2 != 0, defense == 1);
        assert_eq!(p[16], if defense == 3 { 2 } else { 3 });
        if remaining == 90 && guard == 18 {
            // Skip the core hit. A prepared parry expires on this impact
            // even if the player leaves the counter unspent.
            for _ in 0..360 {
                g.vesper_step_tick(0., false);
                if g.vesper().wild_frame()[14] == 1 {
                    break;
                }
            }
            assert_eq!(g.vesper().wild_frame()[14], 1);
            assert_eq!(impact(&mut g, 18), 4);
        }
        finish(&mut g, 13);
    }
}
