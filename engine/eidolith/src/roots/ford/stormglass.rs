// SPDX-License-Identifier: Apache-2.0
use super::super::horizon::hike::*;
use crate::ecosystem::{EcologyState, SpeciesRole};
use crate::vesper_world::*;

fn act(w: &mut VesperWorld, page: i32, verb: i32) {
    let rev = w.roots_frame(page)[1] as u32;
    assert!(w.roots_use(w.world_session_id, rev, verb));
}

fn idle(w: &mut VesperWorld, n: u32) {
    for _ in 0..n {
        w.step_tick(0., false);
    }
}

// Paid Yew, copper pick, iron arrows and the return up the actual shaft.
// Cutting a submerged moss tile opens a finite catchment east of camp.
fn shore(breach: bool) -> VesperWorld {
    let mut w = landing(142);
    idle(&mut w, 30);
    for v in 120..=123 {
        act(&mut w, 1, v);
    }
    walk(&mut w, 48);
    for _ in 0..w.roots_frame(1)[19] {
        act(&mut w, 1, 124);
        idle(&mut w, 15);
    }
    idle(&mut w, 30);
    act(&mut w, 1, 125);
    walk(&mut w, 52);
    pick(&mut w, 53, 2);
    act(&mut w, 7, 231);
    act(&mut w, 5, 212);
    act(&mut w, 5, 213);
    walk(&mut w, 42);
    descend(&mut w, 42, 7);
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    walk(&mut w, 40);
    for (x, y) in [(38, 15), (38, 16), (37, 16)] {
        pick(&mut w, x, y);
    }
    assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
    walk(&mut w, 45);
    for (x, y) in [(46, 15), (46, 16), (47, 16)] {
        pick(&mut w, x, y);
    }
    act(&mut w, 7, 234);
    act(&mut w, 5, 212);
    assert_eq!(&w.roots_frame(5)[20..23], &[6, 2, 5]);
    walk(&mut w, 42);
    for y in (3..=15).rev().step_by(2) {
        climb(&mut w, 42, y);
    }
    walk(&mut w, 52);
    walk(&mut w, 103);
    assert!(w.generated_water(104, 5));
    if breach {
        pick(&mut w, 104, 6);
    }
    idle(&mut w, 60);
    assert_eq!(w.pool_depth(106, 5).is_some(), breach);
    reopen(&w)
}

fn warning(w: &mut VesperWorld, side: i32, ticks: u32) {
    walk(w, if side > 0 { 103 } else { 109 });
    idle(w, 3);
    assert_eq!(w.roots_frame(127), [0; 28]);
    assert!(w.try_hunt_attack(0, -100));
    idle(w, ticks);
    assert_eq!(w.roots_frame(5)[20], 5);
}

#[test]
fn the_storm_misses_the_body_and_interrupts_only_the_wet_hunter_from_either_bank() {
    let wet = shore(true);
    for (side, hunter, expected_x) in [(1, 0, 6843), (-1, 1, 6789)] {
        let mut w = reopen(&wet);
        warning(&mut w, side, 35);
        let purse = (w.inventory, w.roots.hearth.coins, w.roots.timber);
        assert!(w.try_hunt_attack(80 * side, 60));
        assert!(!w.try_hunt_attack(80 * side, 60));
        assert_eq!(w.roots_frame(5)[20], 4);
        idle(&mut w, 8);
        assert_eq!(w.roots_frame(127), [0; 28]);
        let s = w.leviathan.get().unwrap();
        assert_eq!(s.ecosystem.state[hunter], EcologyState::Telegraph);
        let opposite = s.ecosystem.state[1 - hunter];
        assert_eq!(s.projectiles.active_count(), 2);
        for left in (1..=12).rev() {
            w.step_tick(0., false);
            let p = w.roots_frame(127);
            let s = w.leviathan.get().unwrap();
            assert_eq!(
                s.ecosystem.state[hunter],
                EcologyState::Recover,
                "{side} {p:?}"
            );
            assert_eq!((s.last_combat_hits, s.last_parries), (0, 0));
            assert_eq!(s.ecosystem.hp, [40., 40.]);
            if left == 12 {
                assert_eq!(s.ecosystem.state[1 - hunter], opposite);
                assert_eq!(s.projectiles.active_count(), 1);
            }
            assert_eq!(&p[..13], &[0; 13]);
            assert_eq!(
                &p[13..21],
                &[0x5354_4731, 106 - side, 5, side, 106, expected_x, 346, left]
            );
            for (j, x) in [106 - side, 106].into_iter().enumerate() {
                assert_eq!(p[21 + j], i32::from(w.pool_depth(x, 5).unwrap()));
                assert!(p[21 + j] >= 250);
            }
            assert_eq!(&p[23..], &[0; 5]);
            if left == 12 {
                let loaded = reopen(&w);
                assert_eq!(loaded.roots_frame(127), [0; 28]);
                assert_eq!(loaded.roots_frame(5)[20], 4);
            }
        }
        w.step_tick(0., false);
        assert_eq!(w.roots_frame(127), [0; 28]);
        assert_eq!(w.roots_frame(5)[20], 4);
        assert_eq!((w.inventory, w.roots.hearth.coins, w.roots.timber), purse);
    }
}

#[test]
fn a_direct_hit_a_skill_an_unbroken_bed_or_bad_timing_never_conduct() {
    let wet = shore(true);
    let dry = shore(false);
    for (case, delay, dx, dy) in [
        ("dry", 35, 80, 60),
        ("early", 11, 80, 60),
        ("late", 47, 80, 60),
        ("straight", 35, 0, 100),
        ("skill", 35, 80, 60),
        ("direct", 35, 100, 30),
    ] {
        let mut w = reopen(if case == "dry" { &dry } else { &wet });
        warning(&mut w, 1, delay);
        let purse = (w.inventory, w.roots.hearth.coins, w.roots.timber);
        if case == "skill" {
            assert!(w.launch_skill(dx, dy));
        } else {
            assert!(w.try_hunt_attack(dx, dy));
        }
        let mut direct = false;
        for _ in 0..20 {
            w.step_tick(0., false);
            assert_eq!(&w.roots_frame(127)[13..], &[0; 15], "{case}");
            let s = w.leviathan.get().unwrap();
            if case == "direct" && !direct && s.last_combat_hits > 0 {
                assert_eq!(s.ecosystem.hp, [14., 40.]);
                direct = true;
            }
        }
        assert_eq!(direct, case == "direct");
        assert_eq!(w.roots_frame(5)[20], 4, "{case}");
        assert_eq!((w.inventory, w.roots.hearth.coins, w.roots.timber), purse);
    }
}

#[test]
fn only_the_nearest_same_living_patrol_hunter_is_eligible() {
    let wet = shore(true);
    for case in ["prey", "ally", "replaced", "crowded", "blocked"] {
        let mut w = reopen(&wet);
        warning(&mut w, 1, 35);
        assert!(w.try_hunt_attack(80, 60));
        idle(&mut w, 8);
        let e = &mut w.leviathan.get_mut().unwrap().ecosystem;
        assert_eq!(e.state, [EcologyState::Telegraph; 2]);
        match case {
            "prey" => e.role[0] = SpeciesRole::Prey,
            "ally" => e.faction[0] = 0,
            "replaced" => e.id[0] += 1000,
            "crowded" | "blocked" => {
                // Put the earlier slot further away. A second eligible body
                // must not share an interruption or depend on storage order.
                e.x[0] = 108.5;
                e.x[1] = 107.5;
                if case == "blocked" {
                    build(&mut w, 106, 5, TILE_STONE);
                }
            }
            _ => unreachable!(),
        }
        w.step_tick(0., false);
        let p = w.roots_frame(127);
        let e = &w.leviathan.get().unwrap().ecosystem;
        if case == "crowded" {
            assert_eq!(&p[13..18], &[0x5354_4731, 105, 5, 1, 107]);
            assert_eq!(e.state, [EcologyState::Telegraph, EcologyState::Recover]);
        } else {
            assert_eq!(&p[13..], &[0; 15], "{case}");
            assert!(!e.state.contains(&EcologyState::Recover), "{case}");
        }
        assert_eq!(e.hp, [40., 40.]);
    }
}

#[test]
fn no_charge_or_flash_when_the_projectile_budget_is_full() {
    let mut w = shore(true);
    warning(&mut w, 1, 35);
    let s = w.leviathan.get_mut().unwrap();
    while s.spawn_player_projectile(w.x as f32, w.y as f32, 0., -100., 5) {}
    let held = s.projectiles.active_count();
    assert_eq!(held + 8, s.projectiles.capacity());
    assert!(!w.try_hunt_attack(80, 60));
    assert_eq!(w.leviathan.get().unwrap().projectiles.active_count(), held);
    assert_eq!(w.roots_frame(5)[20], 5);
    idle(&mut w, 9);
    assert_eq!(w.roots_frame(127), [0; 28]);
}
