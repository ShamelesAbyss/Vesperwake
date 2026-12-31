// SPDX-License-Identifier: Apache-2.0
use super::*;

mod dewfall;

fn grove(w: &mut VesperWorld, verb: i32) {
    let p = w.roots_frame(1);
    assert!(p[3..7].contains(&verb), "{verb} not in {p:?}");
    assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
}

fn harvest(w: &mut VesperWorld, east: usize) {
    for verb in 120..=123 {
        grove(w, verb)
    }
    for _ in 0..east {
        w.step_tick(1., false)
    }
    assert_eq!(w.roots_frame(1)[19], 3);
    for _ in 0..3 {
        grove(w, 124);
        wait(w, 12)
    }
    wait(w, 8);
    grove(w, 125);
    assert_eq!(w.roots_frame(1)[25], 1);
}

fn stump(visits: i32) -> VesperWorld {
    let mut w = family(50, 348);
    wait(&mut w, 30);
    if visits > 0 {
        visit(&mut w);
    }
    wait(&mut w, 120);
    if visits == 2 {
        visit(&mut w);
    }
    wait(&mut w, 90);
    harvest(&mut w, 18);
    assert_eq!(w.clock_ticks, 650);
    assert_eq!(&w.irrigation_page()[1..7], &[0, 170, 7, 12, 2280, 2280]);
    w
}

fn reopen(w: &VesperWorld) -> VesperWorld {
    let bytes = w.encode_save();
    let cold = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(cold.encode_save(), bytes);
    cold
}

fn arrival() -> VesperWorld {
    let mut w = stump(2);
    assert_eq!(w.roots_frame(108)[2], 3);
    wait(&mut w, 73);
    let p = w.roots_frame(108);
    assert_eq!(p[2], 9, "{p:?}");
    assert_eq!(p[10..15], [170, 7, 126, 2, 0]);
    let mut x = w.roots_frame(106)[16];
    let prior = w.roots_frame(1)[1] as u32;
    for _ in 723..987 {
        assert_eq!(w.irrigation_page()[1], 0);
        w.step_tick(0., false);
        let next = w.roots_frame(106)[16];
        assert!(x.abs_diff(next) <= 4);
        x = next;
    }
    assert_eq!(
        w.roots_frame(108)[2..16],
        [9, 0, 2, 2, 26, 0, 170, 6, 170, 7, 126, 2, 1, 20]
    );
    assert_eq!(
        w.irrigation_page()[..7],
        [0x49524731, 3, 170, 7, 12, 2280, 1520]
    );
    assert!(!w.roots_use(1, prior, 126));
    assert_eq!(w.roots_frame(1)[25], 1);
    w
}

#[test]
fn kinroot_walks_to_a_real_stump_and_only_planting_commits_the_shorter_cycle() {
    let mut w = arrival();
    let before = w.encode_save();
    let p = w.roots_frame(1);
    assert_eq!((p[8], p[24], p[25]), (10, 21, 1));
    for _ in 0..10 {
        assert_eq!(w.roots_frame(1), p);
        assert_eq!(w.roots_frame(108)[2], 9);
        assert_eq!(w.irrigation_page()[1], 3);
    }
    assert_eq!(w.encode_save(), before);
    grove(&mut w, 126);
    assert_eq!(w.clock_ticks, 987);
    assert!(!w.roots_use(1, p[1] as u32, 126));
    assert_eq!(w.irrigation_page(), [0; 28]);
    assert_ne!(w.roots_frame(108)[2], 9);
    let planted = |w: &VesperWorld| {
        let page = w.roots_frame(1);
        assert_eq!(page[15..20], [170, 7, 1, 12, 0]);
        assert_eq!((page[8], page[24], page[25]), (10, 21, 0));
    };
    planted(&w);
    wait(&mut w, 600);
    planted(&w);
    let mut cold = reopen(&w);
    planted(&cold);
    for field in [&mut cold, &mut w] {
        wait(field, 919);
        assert_eq!(field.clock_ticks, 2506);
        planted(field);
        wait(field, 30);
        let page = field.roots_frame(1);
        assert_eq!(page[15..21], [170, 7, 2, 12, 3, 3]);
        assert_eq!(page[27], 10);
        assert_eq!(page[3..5], [124, 131]);
    }
    assert_eq!(cold.roots_frame(1)[2..], w.roots_frame(1)[2..]);
    grove(&mut cold, 131);
    assert_eq!(cold.inventory[1], 2);
    assert_eq!(cold.roots_frame(1)[25], 0);
}

#[test]
fn kinroot_rechecks_alarm_and_habitat_without_spending_a_stale_seed() {
    let w = arrival();
    let rev = w.roots_frame(1)[1] as u32;
    let mut rain = w.clone();
    // Same positions and inventory, next local storm.
    rain.clock_ticks = 5400;
    assert!(rain.weather_is_rain(170));
    assert_eq!(rain.roots_frame(108)[2], 3);
    assert_eq!(rain.irrigation_page()[1], 0);
    assert!(!rain.roots_use(1, rev, 126));
    let mut alarm = w.clone();
    alarm.disturb(170, 7);
    assert_eq!(alarm.roots_frame(108)[2], 3);
    assert_eq!(alarm.irrigation_page()[1], 0);
    assert_eq!(w.terrain_epoch, alarm.terrain_epoch);
    let save = alarm.encode_save();
    assert!(!alarm.roots_use(1, rev, 126));
    assert_eq!(alarm.encode_save(), save);
    assert_eq!(alarm.roots_frame(1)[25], 1);
    grove(&mut alarm, 126);
    wait(&mut alarm, 1549);
    assert_eq!(alarm.roots_frame(1)[17], 1);
    let mut clipped = w.clone();
    assert_eq!(clipped.work_mine(1, 1300, 171, 7), MINE_MINED);
    // On reopening both worlds the bond is intact and the cut noise
    // has passed. Only the eastern lip of the bed is different.
    for (field, expected) in [(&w, 3), (&clipped, 0)] {
        let mut cold = reopen(field);
        assert_eq!(cold.irrigation_page()[1], 0);
        wait(&mut cold, 90);
        assert_eq!(cold.roots_frame(108)[2], if expected == 3 { 9 } else { 6 });
        assert_eq!(cold.roots_frame(108)[4], 2);
        assert_eq!(cold.irrigation_page()[1..4], [expected, 170, 7]);
    }
}

#[test]
fn kinroot_does_not_signal_through_an_adult_or_a_cut_in_the_ledge() {
    let mut w = stump(2);
    wait(&mut w, 73);
    assert_eq!(w.roots_frame(108)[2], 9);
    assert_eq!(w.roots_frame(108)[8], 164);
    // A same-species adult between tile centres blocks passage even
    // though neither adjacent centre is within the spacing radius.
    let mut crowd = w.clone();
    let mut adult = *crowd
        .herd()
        .find(|v| v.kind == 26 && v.variant != YOUNG)
        .unwrap();
    adult.actor.x = 166 * 16;
    adult.actor.y = center(6);
    crowd.wild.visitor = Some(adult);
    assert_ne!(crowd.roots_frame(108)[2], 9);
    assert_eq!(crowd.irrigation_page()[1], 0);
    assert_eq!(w.work_mine(1, 1240, 169, 7), MINE_MINED);
    let mut cold = reopen(&w);
    wait(&mut cold, 90);
    assert_ne!(cold.roots_frame(108)[2], 9);
    assert_ne!(cold.irrigation_page()[1], 3);
    assert_eq!(cold.roots_frame(1)[25], 1);
}

#[test]
fn kinroot_requires_both_visits_and_never_rewrites_a_legacy_stump() {
    for visits in 0..=1 {
        let w = stump(visits);
        let mut cold = reopen(&w);
        assert_eq!(
            cold.encode_save().windows(4).any(|b| b == b"BND1"),
            visits == 1
        );
        wait(&mut cold, 337);
        assert_eq!(cold.roots_frame(108)[4], visits);
        assert_eq!(cold.irrigation_page()[1..7], [0, 170, 7, 12, 2280, 2280]);
        assert_eq!(cold.roots_frame(1)[25], 1);
    }
}

#[test]
fn kinroot_resumes_after_a_cold_return_to_the_western_meadow() {
    let mut w = family(-29, 366);
    for _ in 0..28 {
        w.step_tick(-1., false);
    }
    wait(&mut w, 3);
    visit(&mut w);
    wait(&mut w, 120);
    visit(&mut w);
    wait(&mut w, 90);
    harvest(&mut w, 0);
    assert_eq!(w.irrigation_page()[1..7], [1, -46, -6, 12, 2280, 1710]);
    let mut cold = reopen(&w);
    assert_eq!(cold.roots_frame(108)[2], 1);
    assert_ne!(cold.irrigation_page()[1], 3);
    wait(&mut cold, 27);
    assert_eq!(cold.roots_frame(108)[10..15], [-46, -6, 126, -2, 1]);
    assert_eq!(cold.irrigation_page()[1..7], [3, -46, -6, 12, 2280, 1520]);
    grove(&mut cold, 126);
    assert_eq!(cold.roots_frame(1)[25], 0);
}

// The nest and stump remain on intact banks. The axe sends the fawn west
// and the gap cuts its way back. A real paid board reconnects the two.
fn bridge(w: &mut VesperWorld, x: i32, lay: bool) {
    let page = w.roots_frame(112);
    let index = (7 - page[11]) * 25 + x - page[10];
    let op = if lay { 9 } else { 10 };
    assert!(w.roots_command(w.world_session_id, page[1] as u32, 278, (op << 10) | index));
    assert_eq!(w.roots.timber, page[9] + if lay { -1 } else { 1 });
    assert_eq!(w.has_platform(x, 7), lay);
}

#[test]
fn kinroot_a_paid_bridge_restores_the_walk_but_only_planting_earns_growth() {
    let mut w = stump(2);
    assert!(w.mine(1, 651, 167, 7));
    let mut gap = w.clone();
    bridge(&mut w, 167, true);
    let mut crossed = false;
    let mut x = w.roots_frame(106)[16];
    for _ in 0..440 {
        wait(&mut gap, 1);
        wait(&mut w, 1);
        assert!(gap.roots_frame(108)[8] < 167);
        let next = w.roots_frame(106)[16];
        assert!(x.abs_diff(next) <= 4);
        x = next;
        let p = w.roots_frame(108);
        if p[8] == 167 {
            assert_eq!(&p[10..15], &[170, 7, 126, 2, 0]);
            assert_eq!(p[9], 6);
            assert_eq!(w.irrigation_page()[1], 0);
            crossed = true;
        }
    }
    assert!(crossed);
    assert_eq!(gap.irrigation_page()[1..7], [0, 170, 7, 12, 2280, 2280]);
    assert_eq!(w.irrigation_page()[1..7], [3, 170, 7, 12, 2280, 1520]);
    assert_eq!(w.roots_frame(108)[10..15], [170, 7, 126, 2, 1]);
    assert_eq!(w.roots_frame(1)[25], 1);
    assert_eq!(gap.inventory, w.inventory);
    grove(&mut gap, 126);
    grove(&mut w, 126);
    assert_eq!(w.roots_frame(1)[25], 0);
    let mut cold = reopen(&w);
    assert!(cold.has_platform(167, 7));
    wait(&mut cold, 1550);
    wait(&mut gap, 1550);
    assert_eq!(cold.roots_frame(1)[17], 2);
    assert_eq!(gap.roots_frame(1)[17], 1);
}

#[test]
fn kinroot_removing_a_board_or_closing_headroom_breaks_the_lead() {
    let mut w = stump(2);
    assert!(w.mine(1, 651, 167, 7));
    bridge(&mut w, 167, true);
    wait(&mut w, 90);
    let p = w.roots_frame(108);
    assert!(p[8] < 167);
    assert_eq!(p[2], 9);
    let mut wall = w.clone();
    assert!(wall.change_tile(167, 5, 3));
    assert_eq!(wall.roots_frame(108)[2], 2);
    bridge(&mut w, 167, false);
    assert_eq!(w.roots_frame(108)[2], 2);
    wait(&mut w, 360);
    assert!(w.roots_frame(108)[8] < 167);
    assert_ne!(w.irrigation_page()[1], 3);
}

#[test]
fn kinroot_a_deck_cannot_buy_the_second_visit() {
    let mut w = stump(1);
    let mut control = reopen(&w);
    assert!(w.mine(1, 651, 168, 7));
    bridge(&mut w, 168, true);
    let mut cold = reopen(&w);
    for _ in 0..60 {
        wait(&mut cold, 1);
        wait(&mut control, 1);
        if control.roots_frame(108)[2] == 5 {
            break;
        }
    }
    let p = cold.roots_frame(108);
    let dry = control.roots_frame(108);
    assert_eq!(dry[2..5], [5, 274, 1], "{dry:?}");
    assert_eq!(dry[8..10], p[8..10]);
    assert!(cold.is_grounded());
    assert_eq!(p[2..5], [2, 0, 1], "{p:?}");
    assert!(!cold.roots_use(cold.world_session_id, p[1] as u32, 274));
    assert_eq!(cold.roots_frame(108)[15], 10);
}
