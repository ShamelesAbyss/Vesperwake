// SPDX-License-Identifier: Apache-2.0
//! A Bell Below result can stay visible after the encounter stops owning the field.
use eidolith::{
    genesis::Size,
    runtime::EidolithRuntime,
    vesper_world::{
        BellSite, BellView, VesperWorld, BELL_DORMANT, BELL_QUIET, BELL_RETREATED, BELL_TELLS,
        MINE_MINED, MINE_WORKING, PLACE_READY, TILE_LUMEN,
    },
    worldforge::WorldKey,
};

fn wait(game: &mut EidolithRuntime, n: i32) {
    for _ in 0..n {
        game.vesper_step_tick(0., false);
    }
}

fn use_offer(game: &mut EidolithRuntime, sid: u64, page: i32, verb: i32) -> bool {
    let offer = game.presentation_page(page);
    assert!(offer[3..7].contains(&verb), "missing {verb}: {offer:?}");
    game.road_use(sid, offer[1] as u32, verb, 0)
}

fn trial() -> (EidolithRuntime, u64, BellSite) {
    // First grove of the Nightfall route. Trade the log for a real lamp.
    let key = WorldKey {
        seed: 1963716225,
        size: Size::Tiny,
        id: [81; 16],
    };
    let world = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&world.encode_save()).unwrap();
    wait(&mut game, 56);
    for v in 120..=123 {
        assert!(use_offer(&mut game, sid, 1, v));
        wait(&mut game, 6);
    }
    for _ in 0..5 {
        game.vesper_step_tick(1., false);
    }
    for _ in 0..game.presentation_page(1)[19] {
        assert!(use_offer(&mut game, sid, 1, 124));
        wait(&mut game, 15);
    }
    wait(&mut game, 24);
    assert!(use_offer(&mut game, sid, 1, 125));
    assert!(use_offer(&mut game, sid, 3, 163));
    assert!(use_offer(&mut game, sid, 3, 164));
    let x = game.vesper().x.floor() as i32;
    let y = game.vesper().y.floor() as i32;
    let site = BellSite {
        x: x + 1,
        y,
        lamp_x: x + 2,
    };
    assert_eq!(
        game.vesper_place(sid, 1, site.lamp_x, y, TILE_LUMEN),
        PLACE_READY
    );
    assert!(game.vesper_bell_begin(site.x, y, site.lamp_x, 20));
    assert_eq!(game.vesper_bell_tick(false).state, BELL_TELLS);
    assert!(!use_offer(&mut game, sid, 3, 165));
    assert!(!game.road_use(sid, game.vesper().wild_frame()[10] as u32, 267, 1));
    (game, sid, site)
}

fn free_field(game: &mut EidolithRuntime, sid: u64, site: BellSite, end: BellView, state: i32) {
    // Android keeps this result on screen after dropping its active site.
    assert_eq!(
        (end.state, end.site, end.remaining, end.guard_window),
        (state, Some(site), 0, false)
    );
    // Android stops polling on this tick, so no second poll can release the lock.
    assert!(game.vesper().bell.view.site.is_none());
    assert_eq!(game.vesper().wild.tools, 0);
    let stock = game.vesper().inventory;
    assert!(
        use_offer(game, sid, 3, 165),
        "terminal Bell locked the stall"
    );
    assert_eq!(game.vesper().inventory[2], stock[2] + 2);
    assert_eq!(game.vesper_bell_tick(false), end);
    let revision = game.vesper().wild_frame()[10] as u32;
    assert!(
        game.road_use(sid, revision, 267, 1),
        "terminal Bell locked field movement"
    );
    let save = game.vesper_encode();
    let reopened = VesperWorld::decode_save(&save, sid + 1).unwrap();
    assert_eq!(save, reopened.encode_save());
    assert_eq!(reopened.bell.view, BellView::default());
}

#[test]
fn cancelled_bell_releases_the_field_without_reopening() {
    let (mut game, sid, site) = trial();
    game.vesper_bell_cancel();
    assert!(game.vesper().bell.view.site.is_none());
    let end = game.vesper_bell_tick(false);
    assert_eq!((end.resonance, end.focus), (3, 3));
    assert!(game.vesper_bell_begin(site.x, site.y, site.lamp_x, 20));
    assert!(!use_offer(&mut game, sid, 3, 165));
    game.vesper_bell_cancel();
    free_field(&mut game, sid, site, end, BELL_RETREATED);
}

#[test]
fn missed_trial_tick_releases_the_field_on_the_retreat_tick() {
    let (mut game, sid, site) = trial();
    wait(&mut game, 2);
    let end = game.vesper_bell_tick(true);
    assert_eq!((end.resonance, end.focus), (3, 3));
    free_field(&mut game, sid, site, end, BELL_RETREATED);
}

#[test]
fn dormant_bell_keeps_the_result_without_reserving_the_stall() {
    let (mut game, sid, site) = trial();
    let mut result = game.vesper_bell_tick(false);
    for event in 2..=60 {
        wait(&mut game, 1);
        let cut = game.vesper_work_mine(sid, event, site.lamp_x, site.y);
        result = game.vesper_bell_tick(false);
        if cut == MINE_MINED {
            break;
        }
        assert_eq!(cut, MINE_WORKING);
    }
    assert_eq!((result.resonance, result.focus), (3, 3));
    free_field(&mut game, sid, site, result, BELL_DORMANT);
}

#[test]
fn quiet_and_spent_focus_both_return_to_ordinary_play() {
    for guard in [true, false] {
        let (mut game, sid, site) = trial();
        let mut result = game.vesper_bell_tick(false);
        for _ in 0..400 {
            wait(&mut game, 1);
            result = game.vesper_bell_tick(guard && result.guard_window);
            if matches!(result.state, BELL_QUIET | BELL_RETREATED) {
                break;
            }
        }
        assert_eq!(
            (result.resonance, result.focus),
            if guard { (0, 3) } else { (3, 0) }
        );
        free_field(
            &mut game,
            sid,
            site,
            result,
            if guard { BELL_QUIET } else { BELL_RETREATED },
        );
    }
}
