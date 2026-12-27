// SPDX-License-Identifier: Apache-2.0
//! Boundary fixtures for unusual geometry. The ordinary earned-material
//! construction and trading journey lives in tests/settlement/rooms.rs.
use super::*;
use crate::{genesis::Size, worldforge::WorldKey};

fn site() -> VesperWorld {
    let mut w = VesperWorld::begin_forged(
        WorldKey {
            seed: 50,
            size: Size::Tiny,
            id: [31; 16],
        },
        1,
        Default::default(),
    )
    .unwrap();
    w.roots.active = true;
    w.hearth_anchor();
    w
}

fn stand(w: &mut VesperWorld, x: i32, y: i32) -> [i32; 28] {
    w.x = f64::from(x) + 0.5;
    w.y = f64::from(y) - 0.721;
    w.vy = 0.;
    assert!(w.is_grounded());
    w.roots_frame(111)
}

// Two rooms separated by a single, walkable door beneath the partition.
// One additional street entrance on the left.
fn storey(w: &mut VesperWorld, y: i32) {
    for x in 227..=240 {
        for b in y - 4..=y {
            let door = (x == 228 || x == 234) && b >= y - 2 && b < y;
            let solid = b == y || b == y - 4 || matches!(x, 228 | 234 | 240) && !door;
            assert!(w.change_tile(x, b, if solid { TILE_STONE } else { TILE_AIR }));
        }
    }
    let d = &mut w.roots.drift;
    for x in [228, 229, 234, 235, 236] {
        d.set((x, y - 2), WALL);
    }
    for x in (229..234).chain(235..240) {
        d.set((x, y - 1), WALL);
    }
    for x in [231, 238] {
        assert!(w.change_tile(x, y - 3, TILE_LUMEN));
    }
}

#[test]
fn adjoining_floating_apartments_keep_separate_exits_lights_and_residents() {
    let mut w = site();
    let y = w.surface(232) - 20;
    storey(&mut w, y);
    storey(&mut w, y - 4);
    let home = w.home();
    let west = stand(&mut w, 231, y);
    assert_eq!(west[..10], [ROM1, 1, 0, 1, 1, 15, 5, 5, 2, 1]);
    let east = stand(&mut w, 237, y);
    assert_eq!(east[..10], [ROM1, 1, 0, 3, 2, 15, 5, 5, 1, 1]);
    assert_eq!(w.roots_frame(110)[2], 2);
    assert!(w.change_tile(238, y - 3, TILE_AIR));
    assert_eq!(w.roots_frame(111)[2], LIGHT);
    assert_eq!(w.roots_frame(110), [0; 28]);
    assert_eq!(stand(&mut w, 231, y), west);
    assert_eq!(stand(&mut w, 237, y - 4)[..10], east[..10]);
    let bytes = w.encode_save();
    let mut cold = VesperWorld::decode_save(&bytes, 2).unwrap();
    assert_eq!(cold.encode_save(), bytes);
    assert_eq!(cold.home(), home);
    assert_eq!(stand(&mut cold, 237, y)[2], LIGHT);
    assert_eq!(stand(&mut cold, 231, y - 4)[..10], west[..10]);
}

#[test]
fn dug_chambers_need_real_headroom_backing_fittings_and_stable_support() {
    let mut w = site();
    let y = w.surface(232) + 25;
    storey(&mut w, y);
    let room = stand(&mut w, 237, y);
    assert_eq!(room[1], 1, "{room:?}");
    let mut locked = w.clone();
    assert!(locked.change_tile(234, y - 1, TILE_STONE));
    assert!(locked.change_tile(234, y - 2, TILE_STONE));
    assert_eq!(locked.room_page()[2], ENTRY);
    let mut bare = w.clone();
    bare.roots.drift.set((238, y - 1), 0);
    assert_eq!(bare.room_page()[2], BACK);
    let mut rough = w.clone();
    assert!(rough.change_tile(238, y, TILE_EARTH));
    rough.roots.drift.set((238, y), LOOSE);
    assert_ne!(rough.room_page()[2] & DANGER, 0);
    for a in [235, 236] {
        w.roots.drift.set((a, y - 2), 0);
    }
    assert_eq!(w.room_page()[2], FIT);
    assert_eq!(w.roots_frame(110), [0; 28]);
}

#[test]
fn inspection_stops_at_the_budget_and_never_changes_the_build() {
    let mut w = site();
    let y = w.surface(232) - 40;
    // Several thousand foreground blocks elsewhere do not count against
    // the inspected room. There is no whole-world housing scan.
    for x in -160..=160 {
        for row in y - 9..=y {
            let block = if w.tile(x, row) == TILE_STONE {
                TILE_EARTH
            } else {
                TILE_STONE
            };
            assert!(w.change_tile(x, row, block));
        }
    }
    assert!(w.edit_count() >= 3000);
    storey(&mut w, y);
    assert_eq!(stand(&mut w, 237, y)[1], 1);
    assert!(w.change_tile(237, y - 4, TILE_AIR));
    let bytes = w.encode_save();
    let p = w.room_page();
    assert_ne!(p[2] & LIMIT_REACHED, 0);
    assert_eq!(p[5], CELLS as i32);
    assert_eq!(w.roots_frame(110), [0; 28]);
    assert_eq!(w.encode_save(), bytes);
}
