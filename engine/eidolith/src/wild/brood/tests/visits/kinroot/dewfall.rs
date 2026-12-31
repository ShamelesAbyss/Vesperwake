// SPDX-License-Identifier: Apache-2.0
use super::*;

const POPLAR: i32 = 170;

fn mature() -> VesperWorld {
    let mut w = stump(0);
    grove(&mut w, 126);
    wait(&mut w, 5400 - 650);
    assert_eq!(w.clock_ticks, 5400);
    assert!(w.weather_is_rain(POPLAR));
    assert_eq!(w.surface(POPLAR), 7);
    assert_eq!(w.tile(POPLAR, 7), crate::vesper_world::TILE_MOSS);
    assert!(!w.is_sheltered_at(POPLAR, 7));
    assert_eq!(w.roots_frame(1)[15..21], [170, 7, 2, 12, 3, 3]);
    w
}

fn coppice(mut w: VesperWorld, delay: i32) {
    let page = w.roots_frame(1);
    let moss = w.inventory[1];
    let lumen = w.inventory[4];
    let time = w.clock_ticks;
    grove(&mut w, 131);
    assert_eq!(w.inventory[1], moss + 2);
    assert_eq!(w.inventory[4], lumen);
    let paid = w.roots_frame(1);
    assert_eq!(paid[24], page[24] - 1);
    assert_eq!(paid[25], page[25]);
    let saved = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, page[1] as u32, 131));
    assert_eq!(w.encode_save(), saved);
    wait(&mut w, 600);
    let mut w = reopen(&w);
    wait(&mut w, delay - 601);
    assert_eq!(w.roots_frame(1)[15..18], [170, 7, 1]);
    wait(&mut w, 1);
    assert_eq!(w.clock_ticks, time + i64::from(delay));
    assert_eq!(w.roots_frame(1)[15..21], [170, 7, 2, 12, 3, 3]);
    assert_eq!(w.inventory[1], moss + 2);
    assert_eq!(w.roots_frame(1)[24..26], paid[24..26]);
}

#[test]
fn dewfall_open_poplar_keeps_the_weather_at_the_cut_across_a_restart() {
    let mut w = mature();
    coppice(reopen(&w), 1710);
    wait(&mut w, 3600);
    assert!(!w.weather_is_rain(POPLAR));
    coppice(reopen(&w), 2280);
}

#[test]
fn dewfall_roof_excludes_rain_even_above_the_full_crown() {
    let mut w = mature();
    assert!(w.change_tile(POPLAR, -4, crate::vesper_world::TILE_STONE));
    assert!(w.is_sheltered_at(POPLAR, 7));
    coppice(w, 2280);
}
