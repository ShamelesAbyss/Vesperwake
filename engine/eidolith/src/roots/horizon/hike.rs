// SPDX-License-Identifier: Apache-2.0
use crate::{
    cataclysm::{Blight, Difficulty, History},
    genesis::Size,
    vesper_world::*,
    wild::identity,
    worldforge::WorldKey,
};

pub(in crate::roots) fn landing(seed: i64) -> VesperWorld {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [35; 16],
    };
    let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
    if seed == 142 {
        // The same birth choice as the Android Fatebound route on this seed.
        w.wild.history = Some(History::native(
            identity(key),
            Difficulty::Medium,
            Blight::Nullbloom,
        ));
    }
    VesperWorld::decode_save(&w.encode_save(), 1).unwrap()
}

pub(in crate::roots) fn floor(w: &VesperWorld) -> i32 {
    (w.y + 0.72).round() as i32
}

pub(in crate::roots) fn settle(w: &mut VesperWorld) {
    for _ in 0..120 {
        if w.is_grounded() {
            return;
        }
        w.step_tick(0., false);
    }
    panic!("no footing at {},{}", w.x, w.y);
}

pub(in crate::roots) fn pick(w: &mut VesperWorld, x: i32, y: i32) {
    let ticks = w.required_mining_ticks(w.tile(x, y));
    assert!(ticks > 0);
    for i in 1..=ticks {
        w.step_tick(0., false);
        let result = w.work_mine(w.world_session_id, w.clock_ticks as u64, x, y);
        assert_eq!(
            result,
            if i == ticks { MINE_MINED } else { MINE_WORKING },
            "held pick {x},{y}"
        );
    }
}

pub(in crate::roots) fn build(w: &mut VesperWorld, x: i32, y: i32, tile: u8) {
    let event = w.clock_ticks as u64;
    assert_eq!(w.place(w.world_session_id, event, x, y, tile), PLACE_READY);
}

pub(in crate::roots) fn climb(w: &mut VesperWorld, x: i32, target: i32) {
    let tile = [TILE_STONE, TILE_EARTH, TILE_MOSS]
        .into_iter()
        .find(|&t| w.inventory[t as usize] > 0)
        .unwrap();
    w.step_tick(0., false);
    w.step_tick(0., true);
    for _ in 0..15 {
        w.step_tick(0., false);
        if w.y + 0.72 < f64::from(target) {
            build(w, x, target, tile);
            settle(w);
            assert_eq!(floor(w), target);
            return;
        }
    }
    panic!("could not climb {x},{target}");
}

// Walk, jump, then cut enough headroom to lay a foothold on taller cliffs.
pub(in crate::roots) fn walk(w: &mut VesperWorld, x: i32) {
    let mut stuck = 0;
    for _ in 0..6000 {
        let dx = f64::from(x) + 0.5 - w.x;
        if dx.abs() < 0.05 {
            settle(w);
            return;
        }
        let old = w.x;
        w.step_tick((dx / 0.11).clamp(-1., 1.), stuck == 1 && w.is_grounded());
        if !w.is_grounded() {
            continue;
        }
        stuck = if w.x == old { stuck + 1 } else { 0 };
        if stuck == 4 {
            let col = w.x.floor() as i32;
            let y = floor(w);
            for up in [3, 4] {
                if w.tile(col, y - up) != TILE_AIR {
                    pick(w, col, y - up);
                }
            }
            if w.inventory[1..4] == [0; 3] {
                let next = col + dx.signum() as i32;
                let row = [y - 3, y - 2, y - 1, y - 4]
                    .into_iter()
                    .find(|&r| w.mineable_material(next, r) && w.drift_clear(next, r))
                    .unwrap();
                pick(w, next, row);
            }
            climb(w, col, y - 2);
            stuck = 0;
        }
    }
    panic!("stuck at {},{} heading to {x}", w.x, w.y);
}

pub(in crate::roots) fn descend(w: &mut VesperWorld, x: i32, slot: usize) {
    for _ in 0..128 {
        let way = w.roots_frame(98);
        if way[1] & (1 << slot) != 0 && floor(w) == way[4 + 2 * slot] {
            return;
        }
        pick(w, x, floor(w));
        settle(w);
    }
    panic!("did not reach site {slot}");
}

pub(in crate::roots) fn reopen(w: &VesperWorld) -> VesperWorld {
    let bytes = w.encode_save();
    let back = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(back.encode_save(), bytes);
    assert_eq!(back.roots_frame(119), w.roots_frame(119));
    back
}
