// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::{
    genesis::Size,
    vesper_world::{PLACE_READY, WEATHER_TICKS},
    worldforge::WorldKey,
};

const FEN: i32 = 1 << 3;

fn act(w: &mut VesperWorld, verb: i32) -> bool {
    w.roots_use(w.world_session_id, w.roots_frame(3)[1] as u32, verb)
}

fn cast(w: &mut VesperWorld, lit: bool) -> Line {
    let bank = w.catch_site().unwrap().0;
    assert_eq!(w.supper_lit(bank), lit);
    let delay = if w.weather_is_rain(bank.0) { 60 } else { 120 };
    let stock = (w.inventory, w.roots.timber, w.roots.hearth.coins);
    let now = w.clock_ticks;
    assert_eq!(w.roots_frame(3)[27] & FEN_LIGHT != 0, lit);
    assert!(act(w, CAST));
    assert_eq!(w.roots_frame(3)[27] & FEN_LIGHT != 0, lit);
    let line = w.roots.hearth.line.unwrap();
    assert_eq!(line.bank, bank);
    assert_eq!(line.bite - now, if lit { delay / 2 } else { delay });
    assert_eq!(line.end - now, delay + 300);
    assert_eq!((w.inventory, w.roots.timber, w.roots.hearth.coins), stock);
    line
}

fn first_bite(w: &mut VesperWorld, line: Line) {
    for _ in w.clock_ticks..line.bite - 1 {
        w.step_tick(0., false);
    }
    assert_eq!(w.roots_frame(3)[27] & 1024, 0);
    assert!(!act(w, OIL));
    w.step_tick(0., false);
    assert_eq!(w.clock_ticks, line.bite);
    assert_ne!(w.roots_frame(3)[27] & 1024, 0);
}

// Atlas footpaths cover the walk. Isolate position, starting bait, timber,
// and a weather episode here. Earn the lamp itself from an ordinary catch.
fn restore(seed: i64, rain: bool) -> (VesperWorld, Point) {
    let key = WorldKey {
        id: [73; 16],
        seed,
        size: Size::Tiny,
    };
    let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
    let plan = w.world_plan().unwrap();
    let (x, height) = plan
        .watershed
        .as_ref()
        .unwrap()
        .atlas
        .as_ref()
        .unwrap()
        .places[3];
    let y = height - plan.y_offset;
    w.x = f64::from(x) + 0.5;
    w.y = f64::from(y) - 0.721;
    w.inventory[TILE_MOSS as usize] = 3;
    w.roots.timber = 1;
    for episode in 0..128 {
        w.clock_ticks = episode * WEATHER_TICKS;
        if w.weather_is_rain(x) == rain {
            break;
        }
    }
    w.step_tick(0., false);
    assert_eq!(w.weather_is_rain(x), rain);
    let h = w.roots_frame(119);
    assert_eq!(h[23] & h[24] & FEN, FEN);
    let post = (x + if h[22] & FEN == 0 { -2 } else { 2 }, y - 4);
    let line = cast(&mut w, false);
    assert_eq!(line.bank, (x, y));
    first_bite(&mut w, line);
    assert!(act(&mut w, OIL));
    assert_eq!(w.inventory[TILE_MOSS as usize], 2);
    assert_eq!(w.inventory[TILE_LUMEN as usize], 1);
    let old = w.roots_frame(3)[1] as u32;
    assert_eq!(w.place(1, 1, post.0, post.1, TILE_LUMEN), PLACE_READY);
    assert_eq!(w.inventory[TILE_LUMEN as usize], 0);
    assert_eq!(w.roots_frame(119)[2] & FEN, FEN);
    assert!(!w.roots_use(1, old, CAST));
    assert!(w.supper_lit((x, y)));
    assert!(!w.supper_lit((x - 1, y)));
    assert!(!w.supper_lit((x, y - 1)));
    (w, post)
}

#[test]
fn lantern_supper_reopens_without_a_hooked_fish_and_loses_the_bonus_on_reclaim() {
    for (seed, rain) in [(12, false), (142, true), (-905, false), (8, true)] {
        let (mut w, post) = restore(seed, rain);
        let line = cast(&mut w, true);
        first_bite(&mut w, line);
        let save = w.encode_save();
        let mut back = VesperWorld::decode_save(&save, 2).unwrap();
        assert_eq!(back.encode_save(), save);
        assert!(back.roots.hearth.line.is_none());
        assert!(!act(&mut back, OIL));
        assert_eq!(back.inventory[TILE_MOSS as usize], 2);
        let lit = cast(&mut back, true);
        assert!(back.mine(2, 2, post.0, post.1));
        assert_eq!(back.inventory[TILE_LUMEN as usize], 1);
        assert_eq!(back.roots_frame(119)[2] & FEN, 0);
        // Removing the light changes the next cast, never the pending one.
        first_bite(&mut back, lit);
        assert_ne!(back.roots_frame(3)[27] & FEN_LIGHT, 0);
        assert!(act(&mut back, OIL));
        assert_eq!(back.inventory[TILE_LUMEN as usize], 2);
        assert_eq!(back.inventory[TILE_MOSS as usize], 1);
        cast(&mut back, false);
    }
}

#[test]
fn earlier_bite_keeps_the_full_deadline_and_charges_once() {
    let (mut w, _) = restore(12, false);
    let line = cast(&mut w, true);
    first_bite(&mut w, line);
    // The same catch at full health must still offer only the usual sale.
    let mut sale = w.clone();
    sale.roots.hearth.hp = 100;
    assert!(!act(&mut sale, SUPPER));
    assert!(act(&mut sale, ORDER));
    assert!(!act(&mut sale, ORDER));
    assert_eq!(sale.roots.hearth.coins, 125);
    assert_eq!(sale.roots.timber, 0);
    assert_eq!(sale.inventory[TILE_MOSS as usize], 1);

    w.hearth_damage(65);
    let hp = w.roots.hearth.hp;
    assert!((1..=35).contains(&hp));
    let rev = w.roots_frame(3)[1] as u32;
    assert!(w.roots_use(1, rev, SUPPER));
    assert!(!w.roots_use(1, rev, SUPPER));
    assert_eq!(w.roots.hearth.hp, hp + 60);
    assert_eq!(w.roots.timber, 0);
    assert_eq!(w.roots.hearth.coins, 0);
    assert_eq!(w.inventory[TILE_MOSS as usize], 1);

    let again = cast(&mut w, true);
    for _ in w.clock_ticks..again.end - 1 {
        w.step_tick(0., false);
    }
    assert_eq!(w.clock_ticks, again.end - 1);
    let offer = w.roots_frame(3);
    assert!(offer[3..7].contains(&OIL));
    w.step_tick(0., false);
    assert!(w.roots.hearth.line.is_none());
    assert!(!w.roots_use(1, offer[1] as u32, OIL));
    assert_eq!(w.inventory[TILE_MOSS as usize], 1);
    assert_eq!(w.inventory[TILE_LUMEN as usize], 0);
}

#[test]
fn lit_bank_cannot_reel_through_a_blocked_float() {
    let (mut w, _) = restore(142, true);
    let line = cast(&mut w, true);
    first_bite(&mut w, line);
    let old = w.roots_frame(3)[1] as u32;
    let (x, y) = line.float;
    w.inventory[TILE_EARTH as usize] = 1;
    assert_eq!(w.place(1, 2, x, y - 1, TILE_EARTH), PLACE_READY);
    assert!(w.supper_lit(line.bank));
    assert!(!w.roots_use(1, old, OIL));
    assert!(!act(&mut w, OIL));
    w.step_tick(0., false);
    assert!(w.roots.hearth.line.is_none());
    assert!(!act(&mut w, CAST));
    assert_eq!(w.roots_frame(3)[27] & FEN_LIGHT, 0);
    assert_eq!(w.inventory[TILE_MOSS as usize], 2);
    assert_eq!(w.inventory[TILE_LUMEN as usize], 0);
    assert_eq!(w.roots.timber, 1);
}

#[test]
fn minnow_stacks_with_paid_lanterns_and_never_reprices_an_active_cast() {
    for (seed, rain) in [(12, false), (142, true)] {
        let (mut w, _) = restore(seed, rain);
        let delay = if rain { 60 } else { 120 };
        let mut exposed = w.clone();
        let original = cast(&mut exposed, true);
        exposed.shade_test_bank(original.bank);
        assert_eq!(exposed.roots_frame(3)[27] & MINNOW, 0);
        assert_eq!(original.end - original.cast, delay + BITE_WINDOW);
        w.shade_test_bank(original.bank);
        assert!(act(&mut w, CAST));
        let line = w.roots.hearth.line.unwrap();
        assert!(line.lit && line.shaded);
        assert_eq!(line.bite - line.cast, delay / 2);
        assert_eq!(line.end - line.cast, delay + BITE_WINDOW + 180);
    }
}
