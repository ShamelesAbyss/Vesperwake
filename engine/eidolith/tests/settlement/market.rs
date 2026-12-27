// SPDX-License-Identifier: Apache-2.0
use super::*;
use eidolith::runtime::EidolithRuntime;

fn reading(w: &VesperWorld) -> [i32; 28] {
    let before = w.encode_save();
    let market = w.roots_frame(3);
    let p = w.roots_frame(113);
    assert_eq!(p[..3], market[..3]);
    assert_eq!(
        p[3..9],
        [
            8192,
            999,
            w.inventory[4],
            w.inventory[2],
            w.inventory[1],
            w.copper
        ]
    );
    assert_eq!(p[11..14], [0; 3]);
    assert_eq!(p[19..23], [0; 4]);
    assert_eq!(p[23..], [-20, 125, 0, 0, 44]);
    assert_eq!(w.encode_save(), before);
    p
}

fn trade(w: &mut VesperWorld, v: i32) {
    let market = w.roots_frame(3);
    let p = reading(w);
    assert!(market[3..7].contains(&v), "{v} not offered: {market:?}");
    assert!(w.roots_use(w.world_session_id, p[1] as u32, v));
    let after = w.roots_frame(3);
    assert_eq!(after[11] - market[11], p[(v - 149) as usize]);
    assert!(!w.roots_use(w.world_session_id, p[1] as u32, v));
    assert_eq!(w.roots_frame(3), after);
}

#[test]
fn card_prices_match_market_receipts_and_reject_stale_taps() {
    let mut w = build_home();
    let base = reading(&w);
    assert_eq!(base[14..19], [100, -40, -10, 1400, -150]);
    assert_eq!(base[9..11], [0, 0]);
    // A catalogue price does not make Rescue actionable while holding wood.
    assert!(!w.roots_use(w.world_session_id, base[1] as u32, 167));
    for v in [163, 164, 165, 166, 167] {
        trade(&mut w, v);
    }
    reopen(&mut w);
    assert_eq!(reading(&w)[5..8], [1, 3, 0]);
    assert_eq!(w.roots_frame(3)[8], 1);
}

#[test]
fn both_capacity_and_treatment_follow_live_resident_terms() {
    let mut w = build_home();
    let stale = reading(&w);
    for _ in 0..4 {
        use_verb(&mut w, 8, 132);
    }
    assert!(!w.roots_use(w.world_session_id, stale[1] as u32, 164));
    let card = reading(&w);
    assert_eq!(card[14..19], [120, -25, -8, 1200, -150]);
    for v in [164, 164, 176] {
        trade(&mut w, v);
    }
    assert_eq!(w.inventory[4], 0);
    w.hearth_damage(88);
    assert_eq!(reading(&w)[9..11], [70, 60]);
    trade(&mut w, 172);
    assert_eq!(reading(&w)[9..11], [18, 18]);
    trade(&mut w, 172);
    assert_eq!(reading(&w)[9..11], [0, 0]);

    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&w.encode_save()).unwrap();
    for _ in 0..10 {
        game.vesper_step_tick(0., false);
    }
    let offer = game.presentation_page(3);
    let prices = game.presentation_page(113);
    assert_eq!(prices, reading(game.vesper()));
    assert_eq!(offer[..3], prices[..3]);
    assert!(game.road_use(sid, prices[1] as u32, 163, 0));
    assert_eq!(game.presentation_page(3)[11], offer[11] + prices[14]);
    assert!(!game.road_use(sid, prices[1] as u32, 163, 0));
}
