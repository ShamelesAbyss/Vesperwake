// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::vesper_world::{PLACE_READY, RECIPE_KINDLE_LUMEN, TILE_EARTH, TILE_LUMEN};

mod false_scent;
mod buttonwood;

// Keep the quarried earth instead of pressing it into a sixth stone. The
// first lamp is a paid field placement. Recover it to kindle the second.
fn lamps() -> VesperWorld {
    let mut w = world(541, Size::Tiny, Blight::Convergence);
    reopen(&mut w);
    unpressed_quarry(&mut w);
    command(&mut w, 94);
    dig(&mut w, 70, -19);
    assert!(w.craft(RECIPE_KINDLE_LUMEN, 1));
    reopen(&mut w);
    assert_eq!(w.inventory, [0, 2, 2, 3, 2, 0]);
    w
}

fn place(w: &mut VesperWorld, dx: i32, tile: u8) {
    wait(w, 1);
    let (x, y) = w.foot();
    assert_eq!(
        w.place(
            w.world_session_id,
            w.clock_ticks as u64,
            x + dx,
            y - 1,
            tile
        ),
        PLACE_READY,
        "placement from {x},{y} at offset {dx}"
    );
}

fn no_gifts(w: &VesperWorld) {
    let p = w.wild_frame();
    assert_eq!((p[12], p[22], p[23], p[24]), (0, 0, 0, 3));
    assert_eq!(p[15] & 4, 0);
    assert_eq!(w.wild.action.ward, 0);
}

#[test]
fn both_gardens_brew_before_the_first_chime_and_leave_the_offering_intact() {
    let start = lamps();
    for (x, y, boss, brew, item) in [(84, -19, 7, 97, 3), (89, -20, 8, 98, 1)] {
        let mut w = start.clone();
        walk(&mut w, x);
        assert_eq!(w.foot(), (x, y));
        assert_eq!(w.tile(x, y), w.natural(x, y));
        let open = w.wild_frame();
        assert_eq!((open[9], open[11], open[26]), (99, boss, 85));
        place(&mut w, -1, TILE_LUMEN);
        let single = w.wild_frame();
        assert!(!w.wild_use(w.world_session_id, open[10] as u32, 85));
        assert!(!w.wild_use(w.world_session_id, single[10] as u32, brew));
        place(&mut w, 1, TILE_LUMEN);
        assert!(!w.wild_use(w.world_session_id, single[10] as u32, brew));
        reopen(&mut w);
        let ready = w.wild_frame();
        assert_eq!((ready[11], ready[19] >> 16, ready[26]), (0, 0x4257, brew));
        assert_eq!(ready[19] & 0x6000, 0);
        assert_eq!(w.inventory, [0, 2, 2, 3, 0, 0]);
        no_gifts(&w);
        let mut removed = w.clone();
        dig(&mut removed, x - 1, y - 1);
        assert!(!removed.wild_use(removed.world_session_id, ready[10] as u32, brew));
        assert_ne!(removed.wild_frame()[26], brew);
        assert_eq!(removed.inventory, [0, 2, 2, 3, 1, 0]);

        let mut paid = w.inventory;
        paid[item] -= 1;
        // Isolate injury from the fresh, command-only route below.
        let mut hurt = w.clone();
        hurt.hearth_damage(40);
        command(&mut hurt, brew);
        assert_eq!(hurt.roots.hearth.hp, if brew == 98 { 80 } else { 60 });
        assert_eq!(hurt.inventory, paid);
        no_gifts(&hurt);

        command(&mut w, brew);
        assert_eq!(w.inventory, paid);
        assert_eq!(w.wild.remedy, Some((brew, w.clock_ticks + 30 * 60)));
        let active = w.wild_frame();
        assert_eq!(active[16], brew);
        assert!(!w.wild_use(w.world_session_id, active[10] as u32, brew));
        no_gifts(&w);

        // A live remedy gives exactly one hunt life. A cold world retains
        // the paid posts and ingredients, never the temporary remedy.
        let mut cold = w.clone();
        reopen(&mut cold);
        assert_eq!(cold.inventory, paid);
        assert_eq!(cold.wild_frame()[16], 0);
        assert_ne!(cold.wild_frame()[19] & (1 << 14), 0);
        assert!(!cold.wild_use(cold.world_session_id, cold.wild_frame()[10] as u32, brew));
        no_gifts(&cold);
        for (game, life, warning_divisor) in [(&mut w, 4, 6), (&mut cold, 3, 5)] {
            dig(game, x - 1, y - 1);
            dig(game, x + 1, y - 1);
            assert_eq!(game.inventory[4], 2);
            assert_eq!(game.wild_frame()[11], boss);
            command(game, 85);
            assert_eq!(game.wild_frame()[16], life);
            assert_eq!(game.wild.hunt.as_ref().unwrap().divisor, warning_divisor);
            wait(game, 1);
            command(game, 90);
            assert_eq!(game.inventory[item], paid[item]);
            no_gifts(game);
        }
    }
}

#[test]
fn two_visible_sides_are_required_and_a_wall_invalidates_the_old_brew() {
    let mut base = lamps();
    walk(&mut base, 87);
    assert_eq!(base.foot(), (87, -20));
    for side in [-1, 1] {
        let mut w = base.clone();
        place(&mut w, 2 * side, TILE_LUMEN);
        let mut same = w.clone();
        place(&mut same, side, TILE_LUMEN);
        assert!(!matches!(same.wild_frame()[26], 97 | 98));
        place(&mut w, -side, TILE_LUMEN);
        let ready = w.wild_frame();
        assert!(matches!(ready[26], 97 | 98));
        place(&mut w, side, TILE_EARTH);
        assert!(!w.wild_use(w.world_session_id, ready[10] as u32, ready[26]));
        assert!(!matches!(w.wild_frame()[26], 97 | 98));
        reopen(&mut w);
        assert!(!matches!(w.wild_frame()[26], 97 | 98));
        dig(&mut w, 87 + side, -21);
        assert_eq!(w.inventory, [0, 2, 2, 3, 0, 0]);
        assert_eq!(w.wild_frame()[26], ready[26]);
        command(&mut w, ready[26]);
        no_gifts(&w);
    }
}
