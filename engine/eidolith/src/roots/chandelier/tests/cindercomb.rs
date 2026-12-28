// SPDX-License-Identifier: Apache-2.0
use super::*;

fn act(w: &mut VesperWorld, page: i32, verb: i32) {
    let p = w.roots_frame(page);
    assert!(
        w.roots_use(w.world_session_id, p[1] as u32, verb),
        "{verb} {p:?}"
    );
    assert!(!w.roots_use(w.world_session_id, p[1] as u32, verb));
}

// Travel from an empty pack, mining the copper for the pick on the way.
fn quarry(seed: i64, moss: bool) -> (VesperWorld, i32, i32) {
    let mut w = orchard(seed, moss);
    let (x, y) = (w.x.floor() as i32, floor(&w));
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    walk(&mut w, x - 2);
    for (dx, dy) in [(-4, -2), (-4, -1), (-5, -1)] {
        pick(&mut w, x + dx, y + dy);
    }
    assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
    walk(&mut w, x + 3);
    (w, x + 5, y - 1)
}

fn pocket(seed: i64, moss: bool) -> (VesperWorld, i32, i32) {
    let (mut w, sx, sy) = quarry(seed, moss);
    let stage = |w: &VesperWorld, n| {
        let p = w.roots_frame(126);
        assert_eq!(p[0], 0x4348_4e31, "{seed} {p:?}");
        assert_eq!(&p[10..15], &[0x434d_4231, sx, sy, 1, n], "{seed} {p:?}");
    };
    pick(&mut w, sx - 1, sy - 1);
    assert_eq!(&w.roots_frame(126)[10..15], &[0; 5]);
    pick(&mut w, sx - 1, sy);
    stage(&w, 1);
    pick(&mut w, sx, sy);
    assert_eq!(w.iron, 3);
    stage(&w, 2);
    w.step_tick(0., false);
    build(&mut w, sx, sy, TILE_LUMEN);
    stage(&w, 3);
    act(&mut w, 7, 234);
    assert_eq!(w.roots_frame(5)[13], 0);
    act(&mut w, 7, 241);
    act(&mut w, 5, 212);
    stage(&w, 4);
    act(&mut w, 7, 234);
    let p = w.roots_frame(5);
    assert_eq!((p[5], p[13], p[15], p[25]), (212, 12, 5, 0), "{p:?}");
    (w, sx, sy)
}

#[test]
fn tunnel_over_the_same_vein_and_work_it_from_the_east() {
    let (mut w, x, y) = quarry(142, false);
    assert_eq!((x, y), (47, 16));
    // Raise a foothold and open headroom over the cap. Both ore feet
    // remain intact. The far side has its own natural ceiling.
    pick(&mut w, 45, 13);
    climb(&mut w, 45, 15);
    for col in 46..=47 {
        for row in 13..=14 {
            pick(&mut w, col, row);
        }
    }
    walk(&mut w, 47);
    pick(&mut w, 48, 13);
    for col in 48..=50 {
        for row in 14..=16 {
            pick(&mut w, col, row);
        }
    }
    walk(&mut w, 48);
    assert_eq!(floor(&w), 17);
    pick(&mut w, 47, 15);
    pick(&mut w, 47, 16);
    let p = w.roots_frame(126);
    assert_eq!(&p[10..15], &[0x434d_4231, 46, 16, -1, 1], "{p:?}");
    pick(&mut w, 46, 16);
    w.step_tick(0., false);
    build(&mut w, 46, 16, TILE_LUMEN);
    act(&mut w, 7, 241);
    act(&mut w, 5, 212);
    let mut w = reopen(&w);
    assert_eq!(&w.roots_frame(126)[10..15], &[0x434d_4231, 46, 16, -1, 4]);
    act(&mut w, 7, 234);
    assert_eq!(w.roots_frame(5)[13], 12);
    act(&mut w, 5, 212);
    assert_eq!(w.roots_frame(5)[20], 12);
}

#[test]
fn a_paid_bench_and_lamp_double_the_single_iron_recipe_across_coasts() {
    for seed in [142, 12, 541, -905] {
        let (w, _, _) = pocket(seed, false);
        let before = w.encode_save();
        let station = w.roots_frame(126);
        let kit = w.roots_frame(5);
        assert_eq!(w.encode_save(), before);
        let mut w = reopen(&w);
        assert_eq!(w.roots_frame(126), station);
        let wood = w.roots.timber;
        assert_eq!(kit[13], 12);
        act(&mut w, 5, 212);
        let w = reopen(&w);
        let p = w.roots_frame(5);
        assert_eq!((w.roots.timber, w.iron, w.inventory[4]), (wood - 1, 2, 0));
        assert_eq!((p[20], p[22], p[13]), (12, 5, 12));
        assert_eq!(&w.roots_frame(126)[10..15], &station[10..15]);
    }
}

#[test]
fn reclaiming_the_lamp_or_leaving_the_apron_invalidates_the_quote() {
    let (w, x, y) = pocket(142, false);
    let stale = w.roots_frame(5)[1] as u32;
    for case in ["lamp", "step", "jump", "line", "mount"] {
        let mut away = w.clone();
        match case {
            "lamp" => {
                pick(&mut away, x, y);
                assert_eq!(away.inventory[4], 1);
                assert_eq!(away.roots_frame(126)[14], 2);
            }
            "step" => {
                walk(&mut away, x - 3);
                assert_eq!(away.roots_frame(126)[14], 3);
            }
            "jump" => {
                away.step_tick(0., true);
                assert!(!away.is_grounded());
                assert_eq!(floor(&away), floor(&w));
            }
            "line" => away.wild.action.anchor = Some((x - 2, y - 3)),
            _ => away.wild.action.riding = true,
        }
        let p = away.roots_frame(5);
        assert_eq!((p[5], p[13], p[25]), (212, 0, 0), "{case}");
        let before = away.encode_save();
        assert!(!away.roots_use(away.world_session_id, stale, 212));
        assert_eq!(away.encode_save(), before);
        act(&mut away, 5, 212);
        assert_eq!((away.iron, away.roots_frame(5)[20]), (2, 6));
    }
}

#[test]
fn a_blocked_mouth_breaks_the_draft_and_relaid_stone_cannot_replace_live_ore() {
    let (w, x, y) = pocket(142, false);
    for row in [y - 1, y] {
        let mut blocked = w.clone();
        blocked.step_tick(0., false);
        build(&mut blocked, x - 1, row, TILE_STONE);
        assert_eq!(&blocked.roots_frame(126)[10..15], &[0; 5]);
        assert_eq!(blocked.roots_frame(5)[13], 0);
        pick(&mut blocked, x - 1, row);
        assert_eq!(blocked.iron, 3);
        assert_eq!(blocked.roots_frame(5)[13], 12);
    }
    for (col, row) in [(x, y - 1), (x - 1, y + 1), (x, y + 1)] {
        let mut broken = w.clone();
        pick(&mut broken, col, row);
        assert_eq!(&broken.roots_frame(126)[10..15], &[0; 5]);
        broken.step_tick(0., false);
        build(&mut broken, col, row, TILE_STONE);
        let broken = reopen(&broken);
        assert_eq!(broken.mineral_at(col, row), CanonicalMaterial::Stone);
        assert_eq!(&broken.roots_frame(126)[10..15], &[0; 5]);
        assert_eq!(broken.roots_frame(5)[13], 0);
    }
}

#[test]
fn bow_fletching_keeps_its_own_cost_and_other_grades_keep_six() {
    let (mut w, _, _) = pocket(142, true);
    for grade in [3, 4] {
        let mut other = w.clone();
        act(&mut other, 7, 229 + grade);
        assert_eq!(other.roots_frame(5)[13], 0);
        act(&mut other, 5, 212);
        assert_eq!(other.roots_frame(5)[grade as usize + 15], 6);
    }
    act(&mut w, 5, 212);
    act(&mut w, 7, 231);
    act(&mut w, 5, 212);
    let wood = w.roots.timber;
    let p = w.roots_frame(5);
    assert_eq!((p[5], p[13], p[20], p[22]), (226, 0, 12, 5));
    act(&mut w, 5, 226);
    assert_eq!(
        (w.iron, w.roots.timber, w.roots_frame(5)[20]),
        (0, wood - 2, 24)
    );
}

#[test]
fn capacity_falls_back_to_six_and_missing_materials_never_offer_twelve() {
    let (mut w, x, _) = pocket(142, false);
    for which in ["wood", "iron"] {
        let mut short = w.clone();
        if which == "wood" {
            short.roots.timber = 0;
        } else {
            short.iron = 0;
        }
        let p = short.roots_frame(5);
        assert_eq!((p[5], p[13], p[14]), (0, 0, 1));
        assert!(!short.roots_use(short.world_session_id, p[1] as u32, 212));
    }
    // Boundary fixture. Fill the quiver through the real recipe.
    w.iron = 10;
    w.roots.timber = 10;
    for _ in 0..4 {
        act(&mut w, 5, 212);
    }
    assert_eq!(w.roots_frame(5)[20], 48);
    assert_eq!(w.roots_frame(5)[13], 12);
    walk(&mut w, x - 3);
    act(&mut w, 5, 212);
    walk(&mut w, x - 2);
    let p = w.roots_frame(5);
    assert_eq!((p[5], p[13], p[20]), (212, 0, 54));
    act(&mut w, 5, 212);
    let p = w.roots_frame(5);
    assert_eq!((p[5], p[13], p[20], p[25]), (0, 0, 60, 8));
    assert!(!w.roots_use(w.world_session_id, p[1] as u32, 212));
}
