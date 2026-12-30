// SPDX-License-Identifier: Apache-2.0
use super::*;

fn paired(side: i32) -> VesperWorld {
    let mut w = awaiting_lift(side);
    pick(&mut w, 42 + 2 * side, 16);
    reopen(&w)
}

fn closed(w: &VesperWorld) {
    let camp = w.roots_frame(6);
    assert!(
        !camp[3..7].iter().any(|&v| matches!(v, 220 | 221)),
        "{camp:?}"
    );
}

#[test]
fn thimblewick_table_uses_camp_prices_without_moving_home() {
    for (side, moss, verb, hp) in [(-1, 0, 221, 45), (1, 1, 220, 70)] {
        let mut w = paired(side);
        closed(&w);
        // Isolate both existing Camp recipes on the paid Tiny 142 dig.
        w.inventory[1] = moss;
        w.hearth_damage(70);
        let mut w = reopen(&w);
        let p = w.roots_frame(6);
        assert_eq!(p[3..7], [216, verb, 0, 0]);
        assert_eq!(p[7..11], [30, 11, 0, moss]);
        assert_eq!(p[15..22], [42, 17, 0, 52, 2, 0, 0]);
        let stock = w.roots_frame(1)[25];
        let sid = w.world_session_id;
        let rev = p[1] as u32;
        let before = w.encode_save();
        assert!(!w.roots_use(sid - 1, rev, verb));
        let wrong_meal = if moss == 0 { 220 } else { 221 };
        assert!(!w.roots_use(sid, rev, wrong_meal));
        assert_eq!(w.encode_save(), before);
        assert!(w.roots_use(sid, rev, verb));
        let after = w.encode_save();
        assert!(!w.roots_use(sid, rev, verb));
        assert_eq!(w.encode_save(), after);
        for state in [&w, &reopen(&w)] {
            let q = state.roots_frame(6);
            assert_eq!(q[7..11], [hp, 10, 0, 0]);
            assert_eq!(q[15..22], p[15..22]);
            assert_eq!((q[26] & 2, q[27]), (0, 0));
            assert_eq!(state.roots_frame(1)[25], stock);
            assert_eq!(q[3..7], [216, 221, 0, 0]);
        }
    }
}

#[test]
fn thimblewick_harvesting_either_bed_closes_the_table_until_replanted() {
    for side in [-1, 1] {
        let mut w = awaiting_lift(side);
        w.hearth_damage(1);
        closed(&w);
        pick(&mut w, 42 + 2 * side, 16);
        let p = w.roots_frame(6);
        assert_eq!(p[3..7], [216, 221, 0, 0]);
        pick(&mut w, 42 + side, 17);
        assert_eq!(w.inventory[1], 1);
        closed(&w);
        let cut = w.encode_save();
        assert!(!w.roots_use(w.world_session_id, p[1] as u32, 221));
        assert_eq!(w.encode_save(), cut);
        let mut w = reopen(&w);
        closed(&w);
        w.step_tick(0., false);
        build(&mut w, 42 + side, 17, TILE_MOSS);
        let p = w.roots_frame(6);
        assert_eq!(p[3..7], [216, 221, 0, 0]);
        assert!(w.roots_use(w.world_session_id, p[1] as u32, 221));
        assert_eq!(w.roots_frame(6)[7..11], [100, 10, 0, 0]);
        closed(&reopen(&w));
    }
}

#[test]
fn thimblewick_table_needs_a_safe_central_landing_and_timber() {
    let mut w = paired(1);
    w.hearth_damage(20);
    let p = w.roots_frame(6);
    assert_eq!(p[3..7], [216, 221, 0, 0]);
    let mut away = reopen(&w);
    walk(&mut away, 43);
    assert_eq!(away.roots_frame(126)[22..], [3, DIP1, 3, 1, 0, 0]);
    closed(&away);
    // Seeing the room down a long tunnel does not grant a meal at range.
    away.x = 54.5;
    let mut distant = [0; 28];
    away.understory_frame(&mut distant);
    assert_eq!(distant[15..18], [UND1, 42, 17]);
    closed(&away);
    let saved = away.encode_save();
    let remote = away.roots_frame(6);
    assert!(!away.roots_use(away.world_session_id, remote[1] as u32, 221));
    assert_eq!(away.encode_save(), saved);
    let mut air = reopen(&w);
    air.step_tick(0., true);
    assert_eq!(air.roots_frame(6)[13], 0);
    closed(&air);
    let mut wall = reopen(&w);
    wall.step_tick(0., false);
    build(&mut wall, 41, 15, TILE_STONE);
    closed(&wall);
    let mut battle = reopen(&w);
    battle.bell.view.site = Some(BellSite {
        x: 42,
        y: 17,
        lamp_x: 44,
    });
    closed(&battle);
    let mut buried = reopen(&w);
    let mut b = buried.roots.drift.encode();
    b[1..5].copy_from_slice(&1i32.to_be_bytes());
    buried.roots.drift = crate::drift::Drift::decode(&b).unwrap();
    assert_eq!(buried.roots_frame(6)[14], 1);
    closed(&buried);
    w.roots.timber = 0;
    closed(&w);
    let empty = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, p[1] as u32, 221));
    assert_eq!(w.encode_save(), empty);
}

#[test]
fn thimblewick_table_rechecks_flooding_and_new_walls_before_payment() {
    use crate::fluid::{FluidCell, FluidGrid, LIQUID_MAX};

    let mut w = paired(1);
    w.hearth_damage(45);
    let p = w.roots_frame(6);
    for x in [41, 42, 43] {
        let mut wet = reopen(&w);
        let quote = wet.roots_frame(6);
        let mut water = FluidGrid::new(17, 18);
        water.set_fluid(x - 34, 5, FluidCell::water(LIQUID_MAX));
        let page = water.encode();
        let mut bytes = vec![1];
        bytes.extend(34i32.to_be_bytes());
        bytes.extend(11i32.to_be_bytes());
        bytes.extend(1u16.to_be_bytes());
        bytes.extend((page.len() as u32).to_be_bytes());
        bytes.extend(page);
        wet.roots.drift.pools = crate::catchments::Catchments::read(&bytes).unwrap();
        assert!(wet.flowing(x as i32, 16));
        closed(&wet);
        let before = wet.encode_save();
        assert!(!wet.roots_use(wet.world_session_id, quote[1] as u32, 221));
        assert_eq!(before, wet.encode_save());
    }
    assert!(w.roots_use(w.world_session_id, p[1] as u32, 216));
    closed(&w);
    let wall = w.roots_frame(6);
    assert_eq!(wall[3..7], [217, 0, 0, 0]);
    assert!(w.roots_use(w.world_session_id, wall[1] as u32, 217));
    assert_eq!(w.roots_frame(6)[3..11], p[3..11]);
}

#[test]
fn thimblewick_table_never_displaces_a_camp_action() {
    // A naturally tall shelf on Tiny 29 has headroom for the timber span.
    // Isolate that chamber with a breached roof and two planted seams.
    let mut w = landing(29);
    w.hearth_damage(20);
    w.roots.timber = 10;
    w.inventory[2] = 3;
    w.x = -207.5;
    w.y = 74.0 - 0.721;
    for row in [67, 68] {
        w.edits.insert((-208, row), TILE_AIR);
    }
    for seam in [-209, -207] {
        w.edits.insert((seam, 74), TILE_MOSS);
    }
    assert_eq!(w.roots_frame(6)[3..7], [215, 216, 265, 221]);
    // A missing cabin at a different bank adds Return to the same four slots.
    w.choose_bank((44, w.surface(44)));
    let full = w.roots_frame(6);
    assert_eq!(full[3..7], [215, 219, 216, 265]);
    let before = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, full[1] as u32, 221));
    assert_eq!(w.encode_save(), before);
}
