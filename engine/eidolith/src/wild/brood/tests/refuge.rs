// SPDX-License-Identifier: Apache-2.0
use super::*;

fn nursery() -> VesperWorld {
    let mut w = ready(50, 348);
    let offer = w.roots_frame(106);
    assert_eq!(&offer[10..12], &[169, 7]);
    assert!(w.roots_use(1, offer[1] as u32, 273));
    w
}

fn advance(w: &mut VesperWorld, tick: i64) {
    for _ in w.clock_ticks..tick {
        w.step_tick(0., false);
    }
    assert_eq!(w.clock_ticks, tick);
}

fn fawn(w: &VesperWorld) -> Visitor {
    *w.herd().find(|r| r.variant == YOUNG).unwrap()
}

fn sheltered(w: &VesperWorld, x: i32) {
    assert!(w.weather_is_rain(x));
    let p = w.roots_frame(106);
    assert_eq!(&p[16..18], &[center(x), center(6)]);
    assert_eq!(pose(w), 1);
    let on_screen = (0..5).any(|page| {
        w.wildlife_page(page)[1..]
            .chunks_exact(9)
            .any(|r| r[5] == 0x10001 && r[4] == neighbours::SHELTER && r[1..3] == p[16..18])
    });
    assert!(on_screen);
    // Shelter in a storm isn't a quiet visit.
    assert_eq!(&w.roots_frame(108)[2..5], &[3, 0, 0]);
}

#[test]
fn rain_favours_the_quiet_canopy_instead_of_stacking_with_an_adult() {
    let mut w = nursery();
    advance(&mut w, 5399);
    let v = fawn(&w);
    assert_eq!(v.actor.x, center(171));
    assert!(!w.weather_is_rain(171));
    assert_ne!(
        w.social_goal(v, false).map(|p| p.0),
        Some(neighbours::SHELTER)
    );
    w.step_tick(0., false);
    assert!(w.weather_is_rain(171));
    let v = fawn(&w);
    let goal = |w: &VesperWorld| w.social_goal(v, true);
    let saved = w.encode_save();
    for _ in 0..3 {
        assert_eq!(
            goal(&w),
            Some((neighbours::SHELTER, (center(173), center(6))))
        );
    }
    assert_eq!(w.encode_save(), saved);
    // Isolate the crowd input on exactly the same ledge with the same
    // climate and food, then verify alarm and predator priority.
    let mut empty = w.clone();
    let adult = empty.wild.visitor.as_mut().unwrap();
    assert_eq!((adult.kind, adult.actor.x.div_euclid(16)), (26, 169));
    adult.actor.x = center(165);
    assert_eq!(
        goal(&empty),
        Some((neighbours::SHELTER, (center(170), center(6))))
    );
    let mut danger = w.clone();
    danger.wild.visitor.as_mut().unwrap().kind = 27;
    assert_eq!(danger.young_refuge(v), None);
    assert_eq!(goal(&danger).map(|p| p.0), Some(3));
    let mut startled = v;
    startled.heard_cut(w.clock_ticks, true);
    assert_eq!(w.young_refuge(startled), None);
    let mut cliff = w.clone();
    assert!(cliff.change_tile(172, 7, 0));
    assert_ne!(goal(&cliff).map(|(_, (x, _))| x), Some(center(173)));
    advance(&mut w, 5508);
    sheltered(&w, 173);
    assert!(w
        .herd()
        .any(|r| r.variant != YOUNG && r.actor.x == center(170)));
}

#[test]
fn a_player_built_roof_is_live_cover_and_survives_a_cold_reopen() {
    use crate::vesper_world::PLACE_READY;
    let mut w = nursery();
    assert_eq!(w.work_mine(1, 700, 164, 7), MINE_MINED);
    assert_eq!(w.place(1, 701, 170, 4, TILE_MOSS), PLACE_READY);
    let stock = w.inventory;
    advance(&mut w, 5508);
    sheltered(&w, 170);
    // A solid overhang masks the generated tree at this column.
    assert_eq!(w.trees_frame(4)[2], 0);
    assert_eq!(w.inventory, stock);
    let save = w.encode_save();
    let mut cold = VesperWorld::decode_save(&save, 2).unwrap();
    assert_eq!(cold.encode_save(), save);
    assert_eq!(cold.tile(170, 4), TILE_MOSS);
    advance(&mut cold, 5660);
    sheltered(&cold, 170);
    assert_eq!(cold.inventory, stock);
    assert_eq!(cold.work_mine(2, 900, 170, 4), MINE_MINED);
    assert_eq!(cold.tile(170, 4), 0);
    assert_eq!(cold.young_refuge(fawn(&cold)), None);
    assert_eq!(cold.inventory[1], stock[1] + 1);
}

#[test]
fn a_roof_inside_flight_distance_does_not_make_the_fawn_pace() {
    let mut w = nursery();
    assert_eq!(w.work_mine(1, 700, 164, 7), MINE_MINED);
    assert_eq!(
        w.place(1, 701, 169, 4, TILE_MOSS),
        crate::vesper_world::PLACE_READY
    );
    advance(&mut w, 5508);
    assert_eq!(w.x.floor() as i32, 166);
    sheltered(&w, 170);
    for _ in 0..90 {
        w.step_tick(0., false);
        let v = fawn(&w);
        assert_eq!(v.actor.intent, neighbours::SHELTER);
        assert_eq!(v.actor.x, center(170));
    }
}
