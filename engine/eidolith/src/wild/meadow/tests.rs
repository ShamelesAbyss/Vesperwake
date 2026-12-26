// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::{genesis::Size, worldforge::WorldKey};

fn begin(seed: i64) -> VesperWorld {
    let mut world = VesperWorld::begin_forged(
        WorldKey {
            id: [31; 16],
            seed,
            size: Size::Tiny,
        },
        1,
        Default::default(),
    )
    .unwrap();
    world.roots.active = true;
    world
}

#[test]
fn banner_deer_responds_on_the_live_player_route() {
    let mut live = begin(-29);
    let mut control = live.clone();
    control.wild.meadow.paused = true;
    for tick in 1..=192 {
        let axis = if tick <= 30 { 0. } else { 1. };
        live.step_tick(axis, false);
        control.step_tick(axis, false);
    }
    let row = live.wildlife_page(1);
    let previous = control.wildlife_page(1);
    assert_eq!(row[1], 26);
    assert_eq!(
        (row[1], row[8], row[9]),
        (previous[1], previous[8], previous[9])
    );
    assert_eq!((row[5], row[6]), (REST, 1));
    assert_eq!(previous[5], 1);
    let tile = (row[2].div_euclid(16), row[3].div_euclid(16) + 1);
    assert!(live.fresh_cutting(tile));
    assert_eq!(live.sprig_at(tile.0, tile.1), None);
    assert_eq!(live.encode_save(), control.encode_save());
    println!(
        "MEADOW seed=-29 deer={tile:?} tick=192 fields={:?}",
        live.pasture_reading()
    );
}

#[test]
fn fresh_soil_has_no_save_page_or_stale_readings() {
    let mut w = begin(142);
    for _ in 0..29 {
        w.step_tick(0., false);
    }
    assert_eq!(w.pasture_reading(), None);
    w.step_tick(0., false);
    let initial = w.pasture_reading();
    assert_eq!(initial, Some((11, 11)));
    let bytes = w.encode_save();
    let mut copy = VesperWorld::decode_save(&bytes, 2).unwrap();
    assert_eq!(copy.encode_save(), bytes);
    assert_eq!(copy.pasture_reading(), None);
    for _ in 0..30 {
        w.step_tick(0., false);
        copy.step_tick(0., false);
    }
    assert_eq!(copy.pasture_reading(), initial);
    assert_eq!(copy.encode_save(), w.encode_save());
    let x = copy.x.floor() as i32;
    let y = copy.surface(x);
    assert!(copy.change_tile(x + 1, y - 3, TILE_MOSS));
    assert_eq!(copy.pasture_reading(), None);
    assert!(!copy.fresh_cutting((x, y)));
    assert_eq!(w.pasture_reading(), initial);
    w.x += 7.;
    assert_eq!(w.pasture_reading(), None);
    w.x -= 7.;
    w.y += 9.;
    assert_eq!(w.pasture_reading(), None);
    w.y -= 9.;
    w.clock_ticks += BEAT;
    assert_eq!(w.pasture_reading(), None);
}

#[test]
fn cover_and_legacy_terrain_do_not_get_growth() {
    let key = WorldKey {
        id: [31; 16],
        seed: 142,
        size: Size::Tiny,
    };
    let mut old =
        VesperWorld::begin_continental_versioned(key, crate::worldforge::watershed::COSMO_RIVER, 1)
            .unwrap();
    let mut covered = begin(142);
    let center = covered.x.floor() as i32;
    for x in center - RADIUS..=center + RADIUS {
        let y = covered.surface(x);
        assert!(covered.change_tile(x, y - 4, TILE_MOSS));
    }
    for _ in 0..30 {
        old.step_tick(0., false);
        covered.step_tick(0., false);
    }
    assert_eq!(covered.pasture_reading(), Some((0, 0)));
    assert_eq!(old.pasture_reading(), None);
    for w in [&covered, &old] {
        assert!(w.wild.meadow.scratch.is_none());
    }
}

#[test]
fn dry_and_wet_sites_are_distinct_and_bounded() {
    for (seed, valid) in [(142, (11, 11)), (-905, (10, 0)), (9, (9, 2))] {
        let mut w = begin(seed);
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        assert_eq!(w.pasture_reading(), Some(valid));
        let side = w.wild.meadow.scratch.as_ref().unwrap();
        assert_eq!(side.loaded_chunks(), 1);
        assert_eq!(side.last_stats.growth_events, valid.1 as u32);
        assert_eq!(side.last_stats.cells_visited, 41);
        assert_eq!(side.audit_conservation(), Default::default());
    }
    // Every old slot, including a previously growing one, is overwritten.
    let mut m = Meadow::default();
    let mut wet = LivingCell::from_matter(CosmoMatter::Topsoil);
    wet.moisture = 100;
    m.sample([wet; COLS], [None; IRRIGATED]);
    assert_eq!(m.growing(), 13);
    m.sample([LivingCell::default(); COLS], [None; IRRIGATED]);
    assert_eq!(m.growing(), 0);
}

#[test]
fn irrigation_keeps_pasture_scores_separate_in_one_chunk() {
    let mut m = Meadow::default();
    let mut wet = LivingCell::from_matter(CosmoMatter::Topsoil);
    wet.moisture = 160;
    let mut cold = wet;
    cold.moisture = 99;
    let wheel = std::array::from_fn(|i| Some((i + 4, wet)));
    m.sample([wet; COLS], wheel);
    assert_eq!(m.growing(), 13);
    assert_eq!(m.irrigated, 0b1111_0000);
    let side = m.scratch.as_ref().unwrap();
    assert_eq!(side.loaded_chunks(), 1);
    assert_eq!(side.last_stats.cells_visited, 55);
    assert_eq!(side.last_stats.growth_events, 17);
    assert_eq!(side.audit_conservation(), Default::default());

    // Ambient topsoil is too dry, while only three downstream cells
    // pass the engine's growth threshold. None feed the grazers.
    let mut mixed = wheel;
    mixed[2] = Some((6, cold));
    m.sample([cold; COLS], mixed);
    assert_eq!(m.growing(), 0);
    assert_eq!(m.irrigated, 0b1011_0000);
    for _ in 0..2 {
        m.sample([wet; COLS], [None; IRRIGATED]);
        assert_eq!(m.growing(), 13);
        assert_eq!(m.irrigated, 0);
        assert_eq!(
            m.scratch.as_ref().unwrap().audit_conservation(),
            Default::default()
        );
    }
}

#[test]
#[ignore = "paired host timing, no wall-clock assertion"]
fn meadow_cost() {
    use std::time::Instant;
    let mut ticks = [Vec::new(), Vec::new()];
    let mut pulses = [Vec::new(), Vec::new()];
    for repetition in 0..6 {
        for turn in 0..2 {
            let active = (turn + repetition) % 2;
            let mut w = begin(142);
            w.wild.meadow.paused = active == 0;
            for _ in 0..60 {
                w.step_tick(0., false);
            }
            let start = Instant::now();
            for _ in 0..120 {
                for _ in 1..BEAT {
                    w.step_tick(0., false);
                }
                let before = Instant::now();
                w.step_tick(0., false);
                pulses[active].push(before.elapsed().as_nanos());
            }
            ticks[active].push(start.elapsed().as_nanos() / 3600);
            assert_eq!(w.pasture_reading().is_some(), active == 1);
        }
    }
    for i in 0..2 {
        ticks[i].sort_unstable();
        pulses[i].sort_unstable();
        println!(
            "MEADOW active={i} tick_ns={:?} 30th_tick_ns p50={} p95={} p99={}",
            ticks[i], pulses[i][360], pulses[i][684], pulses[i][712]
        );
    }
}
