// SPDX-License-Identifier: Apache-2.0
//! Controlled encounters outside the spawn reserve. The settlement test
//! separately walks the ordinary, empty-pack route to a stocked roof.
use super::*;
use crate::{
    genesis::Size,
    vesper_world::{TILE_AIR, TILE_EARTH, TILE_LUMEN, TILE_STONE},
};

const LFT1: i32 = 0x4c46_5431;

fn furnished() -> VesperWorld {
    // Supply tools, building materials and a starting position on an exposed
    // alpine shelf outside the spawn reserve. All construction uses Camp.
    let key = WorldKey {
        seed: 18,
        id: [34; 16],
        size: Size::Tiny,
    };
    let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
    w.wild.tools = 1;
    w.roots.active = true;
    w.roots.timber = 9;
    w.inventory[TILE_EARTH as usize] = 3;
    w.x = -321.5;
    w.y = -28.721;
    assert_eq!(w.surface(-322), -28);
    act(&mut w, 6, 215);
    act(&mut w, 6, 218);
    act(&mut w, 8, 134);
    assert_eq!(w.home(), (-322, -28));
    assert_eq!(w.roots.timber, 0);
    w
}

fn roof() -> VesperWorld {
    let mut w = furnished();
    w.y -= 3.;
    assert!(w.is_grounded());
    w
}

#[test]
fn generated_needle_kite_dives_only_when_the_third_board_is_missing() {
    // The resident, target selection, warning, dive and damage are ordinary ticks.
    let w = furnished();
    for stocked in [true, false] {
        let mut trial = w.clone();
        if !stocked {
            act(&mut trial, 8, 133);
        }
        trial.y -= 3.;
        assert!(trial.is_grounded());
        let mut seen = [false; 4];
        for _ in 0..300 {
            trial.step_tick(0., false);
            let frame = trial.wild_frame();
            if frame[1] == 7 {
                for (i, intent) in [WARD, WATCH, LUNGE, RETREAT].into_iter().enumerate() {
                    seen[i] |= frame[5] == intent;
                }
            }
        }
        assert_eq!(seen, [stocked, !stocked, !stocked, !stocked]);
        assert_eq!(trial.roots.hearth.hp, if stocked { 100 } else { 95 });
    }
}

fn act(w: &mut VesperWorld, page: i32, verb: i32) {
    let p = w.roots_frame(page);
    assert!(p[3..7].contains(&verb), "missing {verb} on {p:?}");
    assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
}

fn approach(kind: i32, (x, y): (i32, i32), intent: i32) -> Visitor {
    Visitor {
        kind,
        root: (x + 1, y + 1),
        variant: -1,
        climb: None,
        grazing: Default::default(),
        actor: Animal {
            x: (x + 1) * 16 + 1,
            y: center(y),
            goal: (center(x), center(y)),
            facing: -1,
            awake: true,
            intent,
            next: 10,
            ..Animal::default()
        },
    }
}

#[test]
fn a_committed_dive_turns_at_the_roof_but_ground_hunters_still_hit() {
    let mut w = roof();
    let (x, y) = w.home();
    let hero = (x, y - 4);
    assert!(!w.range_ward(hero.0, hero.1));
    // No HOM1 request before contact. A kite ward is the live response
    // to the impending hit even when the player never opens the journal.
    let before = w.encode_save();
    for kind in [5, 7, 9, 11, 13] {
        for intent in [WATCH, LUNGE] {
            let v = approach(kind, hero, intent);
            w.range_tick(v);
            let turned = w.wild.visitor.take().unwrap().actor;
            assert_eq!(turned.intent, WARD);
            assert!(turned.x > v.actor.x);
            assert_eq!(w.roots.hearth.hp, 100);
        }
    }
    assert_eq!(w.encode_save(), before);
    assert_eq!(&w.roots_frame(120)[21..], &[LFT1, 1, 0, 0, 0, 0, 0]);
    let mut ground = w.clone();
    ground.range_tick(approach(29, hero, LUNGE));
    assert_eq!(ground.wild.visitor.unwrap().actor.intent, RETREAT);
    assert!(ground.roots.hearth.hp < 100);
    let mut non_hunter = w.clone();
    non_hunter.range_tick(approach(20, hero, 1));
    assert_ne!(non_hunter.wild.visitor.unwrap().actor.intent, WARD);
    let mut breached = w.clone();
    assert!(breached.change_tile(x - 1, y - 3, TILE_AIR));
    breached.range_tick(approach(7, hero, LUNGE));
    assert_eq!(breached.wild.visitor.unwrap().actor.intent, RETREAT);
    assert_eq!(breached.roots.hearth.hp, ground.roots.hearth.hp);
    assert_eq!(breached.roots_frame(120), [0; 28]);
    // A lamp displaces the bird but keeps its own independent protection.
    assert!(w.change_tile(x - 1, y - 4, TILE_LUMEN));
    assert_eq!(w.roots_frame(120)[21..], [0; 7]);
    assert!(!w.rusk_guard(hero) && w.range_ward(hero.0, hero.1));
    w.range_tick(approach(7, hero, LUNGE));
    assert_eq!(w.wild.visitor.unwrap().actor.intent, WARD);
    assert_eq!(w.roots.hearth.hp, 100);
}

#[test]
fn only_the_visible_two_rows_above_a_clear_roof_are_guarded() {
    let mut w = roof();
    let (x, y) = w.home();
    let check = |w: &mut VesperWorld, dx: i32, dy: i32, tag, guard| {
        let hero = (x + dx, y - dy);
        w.x = f64::from(hero.0) + 0.5;
        w.y = f64::from(hero.1) + 0.279;
        assert_eq!(w.rusk_guard(hero), guard);
        assert_eq!(w.roots_frame(120)[21..23], [tag, i32::from(guard)]);
    };
    for side in [-1, 1] {
        for row in [4, 5] {
            check(&mut w, side * 4, row, LFT1, true);
            check(&mut w, side * 5, row, LFT1, false);
            assert!(w.change_tile(x + side * 2, y - row, TILE_STONE));
            check(&mut w, side * 4, row, LFT1, false);
            assert!(w.change_tile(x + side * 2, y - row, TILE_AIR));
        }
    }
    check(&mut w, 0, 1, LFT1, false);
    check(&mut w, 0, 6, LFT1, false);
    check(&mut w, 0, -6, LFT1, false);
    check(&mut w, 0, -12, 0, false);
    check(&mut w, 33, 4, 0, false);
    for u in x - 1..=x + 1 {
        for row in [4, 5] {
            assert!(w.change_tile(u, y - row, TILE_STONE));
            check(&mut w, 0, 4, 0, false);
            assert!(w.change_tile(u, y - row, TILE_AIR));
            check(&mut w, 0, 4, LFT1, true);
        }
    }
    w.choose_bank(w.original_bank());
    assert!(!w.rusk_guard((x, y - 4)));
    assert_eq!(w.roots_frame(120), [0; 28]);
}
