// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::vesper_world::HZ;

const FEED: i32 = 136;

fn cut_lacewing() -> VesperWorld {
    let mut w = host();
    light(&mut w, -1);
    walk(&mut w, -22);
    assert_eq!(&w.roots_frame(1)[15..20], &[-22, 44, 2, 15, 3]);
    assert_eq!(w.inventory, [0, 1, 16, 8, 0, 0]);
    assert!(!w.roots_frame(1)[3..7].contains(&FEED));
    act(&mut w, 131);
    assert_eq!(w.inventory, [0, 3, 16, 8, 1, 0]);
    assert_eq!(west_tree(&w), 1 | 8);
    w
}

fn offer(w: &VesperWorld) -> u32 {
    let page = w.roots_frame(1);
    assert_eq!(&page[15..20], &[-22, 44, 1, 15, 0]);
    assert_eq!(&page[3..7], &[FEED, 0, 0, 0]);
    page[1] as u32
}

fn refuse(w: &mut VesperWorld, token: u32) {
    let bytes = w.encode_save();
    let page = w.roots_frame(1);
    assert!(!page[3..7].contains(&FEED));
    for stale in [token, page[1] as u32] {
        assert!(!w.roots_use(w.world_session_id, stale, FEED));
        assert_eq!(w.encode_save(), bytes);
    }
}

fn until(w: &mut VesperWorld, tick: i64) {
    for _ in w.clock_ticks..tick {
        w.step_tick(0., false);
    }
    assert_eq!(w.clock_ticks, tick);
}

#[test]
fn feed_the_gills_advances_the_selected_shoot() {
    let mut w = cut_lacewing();
    let cut = w.clock_ticks;
    let stale = offer(&w);
    walk(&mut w, -23);
    let mut ordinary = reopen(&w);
    let mut w = reopen(&w);
    let sid = w.world_session_id;
    let current = offer(&w);
    let bytes = w.encode_save();
    assert!(!w.roots_use(sid, stale, FEED));
    assert!(!w.roots_use(sid + 1, current, FEED));
    assert_eq!(w.encode_save(), bytes);
    let fed = w.clock_ticks;
    assert!(w.roots_use(sid, current, FEED));
    assert_eq!(w.inventory, [0, 2, 16, 8, 1, 0]);
    let page = w.roots_frame(1);
    assert_eq!((page[8], page[24], page[25]), (0, 23, 0));
    refuse(&mut w, current);
    let mut w = reopen(&w);
    refuse(&mut w, current);
    canopy(&w, -1, true);
    // The usual 30-tick growth poll still owns the actual change of stage.
    for (world, due) in [(&mut w, fed + 8 * HZ), (&mut ordinary, cut + 16 * HZ)] {
        until(world, due - 1);
        assert_eq!(&world.roots_frame(1)[15..18], &[-22, 44, 1]);
        let mut world = reopen(world);
        until(&mut world, due + 29);
        assert_eq!(&world.roots_frame(1)[15..18], &[-22, 44, 2]);
        assert_eq!(west_tree(&world), 1 | 8);
        let lumen = world.inventory[4];
        act(&mut world, 131);
        assert_eq!(world.inventory[4], lumen);
    }
}

#[test]
fn feeding_requires_the_shown_shoot_one_moss_and_the_living_crown() {
    let w = cut_lacewing();
    let token = offer(&w);
    let mut far = reopen(&w);
    walk(&mut far, -24);
    assert_eq!(&far.roots_frame(1)[15..18], &[-22, 44, 1]);
    refuse(&mut far, token);
    walk(&mut far, -21);
    assert_eq!(&far.roots_frame(1)[15..18], &[-19, 44, 2]);
    refuse(&mut far, token);
    let mut empty = reopen(&w);
    empty.inventory[TILE_MOSS as usize] = 0;
    refuse(&mut empty, token);
    let mut air = reopen(&w);
    air.step_tick(0., true);
    assert!(!air.is_grounded());
    refuse(&mut air, token);
    let mut dark = reopen(&w);
    pick(&mut dark, -18, 43);
    canopy(&dark, 0, false);
    refuse(&mut dark, token);
    let mut blocked = reopen(&w);
    blocked.step_tick(0., false);
    build(&mut blocked, -20, 41, TILE_STONE);
    refuse(&mut blocked, token);
    pick(&mut blocked, -20, 41);
    let fresh = offer(&blocked);
    assert!(!blocked.roots_use(blocked.world_session_id, token, FEED));
    assert!(blocked.roots_use(blocked.world_session_id, fresh, FEED));
}

#[test]
fn gills_require_at_least_two_seconds_of_savings_at_the_tap() {
    let mut w = cut_lacewing();
    let cut = w.clock_ticks;
    walk(&mut w, -23);
    until(&mut w, cut + 6 * HZ);
    let token = offer(&w);
    let mut accepted = reopen(&w);
    act(&mut accepted, FEED);
    assert_eq!(accepted.inventory[TILE_MOSS as usize], 2);
    w.step_tick(0., false);
    refuse(&mut w, token);
}
