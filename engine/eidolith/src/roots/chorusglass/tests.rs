// SPDX-License-Identifier: Apache-2.0
use super::CHR1;
use crate::{roots::horizon::hike::*, vesper_world::*};
use std::sync::OnceLock;

mod wingover;

fn quarry(bat: bool) -> VesperWorld {
    let (mut w, _, shaft) = trade_for_light(142);
    assert_eq!(shaft, 42);
    walk(&mut w, 42);
    if bat {
        for y in 2..=12 {
            pick(&mut w, 42, y);
            settle(&mut w);
        }
        for x in [41, 40] {
            for y in 10..=12 {
                pick(&mut w, x, y);
            }
        }
        w.step_tick(0., false);
        build(&mut w, 40, 12, TILE_LUMEN);
        assert_eq!(w.roots_frame(126)[15], 0x4543_4831);
        pick(&mut w, 42, 13);
        settle(&mut w);
        assert_eq!(w.roots_frame(126)[15], 0);
    } else {
        descend(&mut w, 42, 7);
    }
    assert_eq!(floor(&w), 17);
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    walk(&mut w, 40);
    for (x, y) in [(38, 15), (38, 16), (37, 16)] {
        pick(&mut w, x, y);
    }
    assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
    walk(&mut w, 42);
    for y in [15, 13, 11, 9, 7, 5, 3, 2] {
        climb(&mut w, 42, y);
    }
    walk(&mut w, 213);
    assert_eq!(floor(&w), 6);
    for _ in 0..60 {
        let y = floor(&w);
        if y >= 51 {
            break;
        }
        pick(&mut w, 213, y);
        settle(&mut w);
    }
    assert_eq!(floor(&w), 51);
    assert_eq!((w.iron, w.inventory[4]), (0, 6));
    w
}

fn hanging(w: &mut VesperWorld, x: i32) {
    w.step_tick(0., false);
    build(w, x, 49, TILE_LUMEN);
}

fn ready() -> VesperWorld {
    static LIT: OnceLock<Vec<u8>> = OnceLock::new();
    let data = LIT.get_or_init(|| {
        let mut w = quarry(false);
        walk(&mut w, 221);
        let p = w.roots_frame(126);
        assert_eq!(p[0], 0x5355_4e31);
        assert_eq!(p[15], CHR1);
        assert_eq!(p[24..26], [0, 0]);
        hanging(&mut w, 218);
        let p = w.roots_frame(126);
        assert_eq!(&p[24..26], &[1, 1], "{p:?}");
        hanging(&mut w, 222);
        walk(&mut w, 223);
        assert_eq!((floor(&w), w.inventory[3], w.inventory[4]), (52, 21, 4));
        let p = w.roots_frame(126);
        assert_eq!(
            &p[15..26],
            &[CHR1, 220, 52, 0x3444444, 0x333, 0xaa955, 787, 60, 192, 3, 3],
            "{p:?}"
        );
        assert_eq!(p[26], w.clock_ticks as i32 % 240);
        assert_eq!(p[27], 0);
        w.encode_save()
    });
    VesperWorld::decode_save(data, 2).unwrap()
}

#[test]
fn chorusglass_visible_without_lamps_on_the_approach() {
    let mut w = quarry(false);
    for x in 214..=223 {
        walk(&mut w, x);
        let p = w.roots_frame(126);
        assert_eq!(&p[..15], &w.chandelier_frame()[..15]);
        if x < 223 {
            assert_eq!(p[0], 0x5355_4e31);
            assert_eq!(p[3], 0);
            for stage in [1, 2] {
                let mut lit = w.chandelier_frame();
                lit[3] = stage;
                let prior = lit;
                w.chorusglass_frame(&mut lit);
                assert_eq!(prior, lit);
            }
        }
        assert_eq!(&p[15..18], &[CHR1, 220, 52], "{x}: {p:?}");
        assert_eq!(p[24..26], [0, 0]);
    }
    pick(&mut w, 220, 52);
    assert_eq!(w.iron, 1);
}

#[test]
fn chorusglass_original_geometry_on_a_second_seed() {
    // Terrain-only fixture. No lamps, tools or materials supplied.
    let mut w = landing(11);
    w.x = 123.5;
    w.y = 68.2775;
    let p = w.roots_frame(126);
    assert_eq!(&p[15..18], &[CHR1, 122, 69], "{p:?}");
    assert_eq!(p[21] & (1 << 6), 1 << 6);
    assert_eq!(p[24..26], [0, 0]);
}

#[test]
fn chorusglass_awards_one_extra_iron_only_on_the_first_clean_cut() {
    let mut w = ready();
    let p = w.roots_frame(126);
    let mut field = [0; 24 * 24];
    assert_eq!(w.sample_field(208, 34, 24, 24, &mut field), field.len());
    assert_eq!(p, w.roots_frame(126));
    let bytes = w.encode_save();
    assert!(!w.mine(w.world_session_id, 0, 220, 52));
    assert_eq!(bytes, w.encode_save());
    let epoch = w.terrain_epoch;
    pick(&mut w, 220, 52);
    assert_eq!(
        (w.iron, w.inventory[3], w.terrain_epoch),
        (2, 22, epoch + 1)
    );
    assert_eq!(w.roots_frame(126)[25], 4);
    let mut w = reopen(&w);
    assert_eq!(w.iron, 2);
    w.step_tick(0., false);
    build(&mut w, 220, 52, TILE_STONE);
    let mut w = reopen(&w);
    assert_eq!(w.roots_frame(126)[25], 4);
    pick(&mut w, 220, 52);
    assert_eq!(w.iron, 2);
    pick(&mut w, 221, 52);
    assert_eq!(w.iron, 3);
    let w = reopen(&w);
    assert_eq!(w.iron, 3);
}

fn paid_hook() -> VesperWorld {
    let mut w = quarry(true);
    walk(&mut w, 221);
    hanging(&mut w, 218);
    hanging(&mut w, 222);
    walk(&mut w, 223);
    assert_eq!((w.inventory[3], w.inventory[4], w.iron), (26, 4, 0));
    assert_eq!(w.roots_frame(126)[25], 3);
    pick(&mut w, 220, 52);
    assert_eq!((w.iron, w.inventory[3]), (2, 27));
    for (page, verb) in [(7, 241), (5, 212), (7, 244), (5, 212), (5, 213)] {
        assert!(w.roots_use(w.world_session_id, w.roots_frame(page)[1] as u32, verb));
    }
    let w = reopen(&w);
    assert_eq!((w.iron, w.roots_frame(5)[21]), (0, 15));
    assert!(w.is_placed_lumen(40, 12));
    w
}

#[test]
fn chorusglass_paid_echohover_descent_can_fund_a_hook_from_the_first_cut() {
    paid_hook();
}

#[test]
fn chorusglass_keeps_old_pages_and_never_credits_a_spent_mate() {
    let mut w = ready();
    for (slot, id) in [
        (0, 0x4348_4e31),
        (0, 0x5748_4c31),
        (0, 0x5355_4e31),
        (15, 0x4543_4831),
        (15, 0x5645_4c31),
    ] {
        let mut p = [0; 28];
        p[slot] = id;
        let prior = p;
        w.chorusglass_frame(&mut p);
        assert_eq!(prior, p);
    }
    pick(&mut w, 221, 52);
    assert_eq!(w.iron, 1);
    w.step_tick(0., false);
    build(&mut w, 221, 52, TILE_STONE);
    let mut w = reopen(&w);
    assert_ne!(w.roots_frame(126)[25], 3);
    pick(&mut w, 220, 52);
    assert_eq!(w.iron, 2);
}

#[test]
fn chorusglass_checks_both_lights_at_the_completed_stroke_and_requires_room_for_both_iron() {
    let mut w = ready();
    pick(&mut w, 222, 49);
    assert_eq!(w.roots_frame(126)[24..26], [1, 1]);
    pick(&mut w, 220, 52);
    assert_eq!(w.iron, 1);

    let mut w = ready();
    w.iron = MAX_EDITS as i32 - 1;
    assert_eq!(w.roots_frame(126)[25], 2);
    pick(&mut w, 220, 52);
    assert_eq!(w.iron, MAX_EDITS as i32);

    let mut w = ready();
    w.tool_tier = 1;
    assert_eq!(w.roots_frame(126)[25], 2);
    let mut w = ready();
    w.step_tick(0., true);
    assert_eq!(w.roots_frame(126)[25], 2);
    settle(&mut w);
    assert_eq!(w.roots_frame(126)[25], 3);
    walk(&mut w, 220);
    assert_eq!(w.roots_frame(126)[25], 2);
    pick(&mut w, 220, 52);
    assert_eq!(w.iron, 1);
}

#[test]
fn chorusglass_disarms_on_construction_and_live_water_even_with_a_warm_terrain_view() {
    use crate::catchments::Catchments;
    use crate::fluid::{FluidCell, FluidGrid, LIQUID_MAX};
    let mut w = ready();
    w.step_tick(0., false);
    build(&mut w, 221, 49, TILE_STONE);
    assert_eq!(w.roots_frame(126)[15..], [0; 13]);
    assert_eq!(w.cave_yield(220, 52), None);
    pick(&mut w, 221, 49);
    assert_eq!(w.roots_frame(126)[25], 3);
    let mut field = [0; 24 * 24];
    assert_eq!(w.sample_field(208, 34, 24, 24, &mut field), field.len());
    let mut grid = FluidGrid::new(17, 18);
    grid.set_fluid(0, 0, FluidCell::water(LIQUID_MAX));
    let water = grid.encode();
    let mut page = vec![1];
    page.extend(219_i32.to_be_bytes());
    page.extend(46_i32.to_be_bytes());
    page.extend(1_u16.to_be_bytes());
    page.extend((water.len() as u32).to_be_bytes());
    page.extend(water);
    w.roots.drift.pools = Catchments::read(&page).unwrap();
    assert!(w.flowing(219, 46));
    assert_eq!(w.roots_frame(126)[15..], [0; 13]);
    assert_eq!(w.cave_yield(220, 52), None);
    w.roots.drift.pools = Catchments::default();
    assert_eq!(w.roots_frame(126)[25], 3);
}
