// SPDX-License-Identifier: Apache-2.0
use super::*;

fn trace(w: &VesperWorld, dx: i32, kind: i32) {
    let p = w.wild_frame();
    assert_eq!((p[13], p[15]), (dx, kind), "{:?} {p:?}", w.inventory);
    assert_eq!(
        (p[11], p[12], p[14], p[19], p[22], p[23], p[24]),
        (0, 0, 0, 0, 0, 0, 3)
    );
    assert_ne!(p[26], 85);
}

#[test]
fn traces_follow_the_current_offering_without_spending_or_unlocking() {
    let mut w = world(541, Size::Tiny, Blight::Convergence);
    reopen(&mut w);
    wait(&mut w, 30);
    assert_eq!(w.foot(), (69, -18));
    trace(&w, 0, 0);
    dig(&mut w, 68, -18);
    dig(&mut w, 68, -17);
    trace(&w, 0, 0);
    dig(&mut w, 68, -16);
    assert_eq!(w.inventory[1..4], [1, 1, 1]);
    trace(&w, 20, 2);
    reopen(&mut w);
    trace(&w, 20, 2);
    let mut saint = w.clone();
    dig(&mut w, 68, -15);
    assert_eq!(w.inventory[1..4], [1, 1, 2]);
    let before = w.encode_save();
    trace(&w, 16, 1);
    let rev = w.wild_frame()[10] as u32;
    for v in [83, 85, 99] {
        assert!(!w.wild_use(w.world_session_id, rev, v));
    }
    assert_eq!(w.encode_save(), before);
    reopen(&mut w);
    trace(&w, 16, 1);

    // Spending one earth and one stone on an ordinary lamp leaves neither
    // offering. A saved bearing must never outlive the stock that earned it.
    let mut lamp = w.clone();
    command(&mut lamp, 94);
    assert_eq!(lamp.inventory[1..4], [1, 0, 1]);
    trace(&lamp, 0, 0);
    reopen(&mut lamp);
    trace(&lamp, 0, 0);

    // Both bearings lead to ordinary, separate local calls. A retreat
    // leaves the original inventory, tools and history intact.
    for (game, col, boss) in [(&mut saint, 89, 8), (&mut w, 85, 7)] {
        let stock = game.inventory;
        walk(game, col);
        let p = game.wild_frame();
        assert_eq!((p[11], p[13], p[15], p[26]), (boss, 0, 0, 85));
        command(game, 85);
        wait(game, 1);
        command(game, 90);
        reopen(game);
        assert_eq!(game.inventory, stock);
        assert_eq!(game.wild.tools, 0);
        assert_eq!(game.wild.history.as_ref().unwrap().count(), 0);
    }
}

#[test]
fn traces_leave_empty_chime_survey_and_reserved_words_intact() {
    let mut w = world(541, Size::Tiny, Blight::Convergence);
    wait(&mut w, 30);
    for x in [68, 67] {
        for y in -18..=if x == 68 { -15 } else { -16 } {
            dig(&mut w, x, y);
        }
    }
    assert_eq!(w.inventory[3], 3);
    trace(&w, 16, 1);
    let mut air = w.clone();
    air.step_tick(0., true);
    assert!(!air.is_grounded());
    trace(&air, 0, 0);
    let mut pulse = w.clone();
    pulse.wild.sundering = Some((-20, 1));
    pulse.wild.pulse = 61;
    let p = pulse.wild_frame();
    assert_eq!((p[13], p[15]), (-20, 1));

    command(&mut w, 99);
    reopen(&mut w);
    assert_eq!(w.inventory[3], 0);
    let paid = w.wild_frame();
    assert_eq!((paid[13], paid[15], paid[22]), (16, 1, 1));
}
