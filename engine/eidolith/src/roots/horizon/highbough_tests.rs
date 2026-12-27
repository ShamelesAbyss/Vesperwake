// SPDX-License-Identifier: Apache-2.0
//! Sight Moonfir from the approach, trade one earned log for a lamp and
//! replant the orchard. Both lamp orientations use the surveyed shoulder.
use super::{hike, VesperWorld, TILE_LUMEN};

fn wait(w: &mut VesperWorld, n: i32) {
    for _ in 0..n {
        w.step_tick(0., false);
    }
}

fn walk(w: &mut VesperWorld, x: i32) {
    let mut jump = false;
    for _ in 0..1500 {
        let before = w.x;
        let dx = f64::from(x) + 0.5 - before;
        if dx.abs() < 0.05 && w.is_grounded() {
            return;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), jump);
        jump = !jump && (w.x - before).abs() < 0.01;
    }
    panic!("seed {} stalled on the way to {x}", w.seed);
}

fn use_offer(w: &mut VesperWorld, page: i32, verb: i32) {
    let p = w.roots_frame(page);
    assert!(p[3..7].contains(&verb), "{verb} absent in {p:?}");
    assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
    assert!(!w.roots_use(w.world_session_id, p[1] as u32, verb));
}

fn fell(w: &mut VesperWorld, x: i32) {
    let tree = w.roots_frame(1);
    assert_eq!(tree[15], x);
    assert!(matches!(tree[17], 2 | 3));
    for _ in 0..tree[19] {
        use_offer(w, 1, 124);
        wait(w, 15);
    }
    wait(w, 30);
    let pile = w.roots_frame(1);
    assert_eq!((pile[15], pile[17], pile[27]), (x, 5, tree[27]));
    assert_eq!((pile[8], pile[25]), (tree[8], tree[25]));
}

fn collect(w: &mut VesperWorld, extra: bool) {
    let p = w.roots_frame(1);
    assert!(p[27] > 0);
    use_offer(w, 1, 125);
    let now = w.roots_frame(1);
    assert_eq!(now[8], p[8] + p[27]);
    assert_eq!(now[25], p[25] + 1 + i32::from(extra));
    assert!(!now[3..7].contains(&125));
}

fn approach(seed: i64, center: i32, y: i32, hand: i32) -> VesperWorld {
    let mut w = hike::landing(seed);
    wait(&mut w, 30);
    assert_eq!(w.inventory, [0; 6]);
    let sign = w.roots_frame(119);
    assert_eq!(&sign[4..6], &[center, y]);
    assert_eq!(sign[24] & 1, 0);
    assert_eq!(sign[23] & 1, 1);
    assert_eq!(sign[22] & 1, i32::from(hand > 0));
    let spawn = w.x.floor() as i32;
    let starter = spawn + 4 * (center - spawn).signum();
    for v in 120..=123 {
        use_offer(&mut w, 1, v);
    }
    walk(&mut w, starter);
    fell(&mut w, starter);
    collect(&mut w, false);
    walk(&mut w, spawn);
    use_offer(&mut w, 3, 163);
    use_offer(&mut w, 3, 164);
    assert_eq!((w.roots_frame(3)[11], w.inventory[4]), (60, 1));
    walk(&mut w, center);
    assert_eq!(&w.roots_frame(98)[3..5], &[center, y]);
    assert_eq!(w.roots_frame(119)[24] & 1, 1);
    assert_eq!(w.roots_frame(119)[2] & 1, 0);
    hike::build(&mut w, center + 2 * hand, y - 4, TILE_LUMEN);
    assert_eq!(w.inventory[4], 0);
    assert_eq!(w.roots_frame(119)[2] & 1, 1);
    walk(&mut w, center + 2 * hand);
    fell(&mut w, center + 3 * hand);
    w
}

#[test]
fn both_coasts_pay_only_for_the_lit_final_pile_and_replant_a_living_root() {
    for (seed, x, y, hand, tick, boards) in [
        (21, -22, -9, 1, 960, 11),
        (29, 163, 2, -1, 1489, 11),
        (54, -45, 6, 1, 988, 13), // ancient Moon fir
        (1278849332, 149, 6, 1, 1149, 11),
    ] {
        let w = approach(seed, x, y, hand);
        let root = x + 3 * hand;
        let post = x + 2 * hand;
        let pile = w.roots_frame(1);
        assert_eq!(w.clock_ticks, tick);
        assert_eq!((pile[18], pile[25], pile[27]), (13, 1, boards));
        assert!(w.moonfir_lit((x - 3 * hand, y)));
        assert!(!w.moonfir_lit((post, y)));
        assert!(!w.moonfir_lit((root, y - 1)));

        // Same fallen trunk. Reclaim its light before the final pickup.
        let mut dark = hike::reopen(&w);
        let old = dark.roots_frame(1)[1] as u32;
        hike::pick(&mut dark, post, y - 4);
        assert_eq!(dark.inventory[4], 1);
        assert_eq!(dark.roots_frame(119)[2] & 1, 0);
        assert!(!dark.roots_use(dark.world_session_id, old, 125));
        let mut relit = hike::reopen(&dark);
        collect(&mut dark, false);
        assert_eq!(hike::reopen(&dark).roots_frame(1)[25], 2);
        wait(&mut relit, 1);
        hike::build(&mut relit, post, y - 4, TILE_LUMEN);
        let mut relit = hike::reopen(&relit);
        collect(&mut relit, true);
        assert_eq!(hike::reopen(&relit).roots_frame(1)[25], 3);

        // Mirror Android on 21: cold entry with the pile, and again
        // after planting. The other walks commit while the meadow is live.
        let mut w = if seed == 21 { hike::reopen(&w) } else { w };
        collect(&mut w, true);
        let planting = w.irrigation_page();
        assert_eq!(&planting[2..5], &[root, y, 13]);
        assert!((1..=3060).contains(&planting[6]));
        use_offer(&mut w, 1, 126);
        let mut w = hike::reopen(&w);
        let planted = w.roots_frame(1);
        assert_eq!(&planted[15..19], &[root, y, 1, 13]);
        assert_eq!(planted[25], 2);
        if seed == 21 {
            assert_eq!(planted[8], 24);
        }
        // Preserve the committed deadline. Growth is sampled every 30 ticks.
        let pulse = (tick + i64::from(planting[6]) + 29) / 30 * 30;
        let remaining = pulse - w.clock_ticks;
        wait(&mut w, remaining as i32 - 1);
        assert_eq!(w.roots_frame(1)[17], 1);
        wait(&mut w, 1);
        let mature = w.roots_frame(1);
        assert_eq!(&mature[15..19], &[root, y, 2, 13]);
        assert_eq!((mature[8], mature[25]), (planted[8], 2));
        assert!(mature[3..7].contains(&124));
    }
}

#[test]
fn split_piles_do_not_pay_seeds_twice_or_overflow_the_seed_pouch() {
    let w = approach(21, -22, -9, 1);
    // Isolate stock limits on a copy of the already-earned eleven logs.
    // GRV1 byte 7 is the pouch count, decoded through its own checked codec.
    for seeds in [1u8, 98, 99] {
        let mut split = hike::reopen(&w);
        let mut record = split.roots.grove.encode();
        record[7] = seeds;
        split.roots.grove = crate::grove::Grove::decode(&record).unwrap();
        split.roots.timber = 998;
        use_offer(&mut split, 1, 125);
        let mut split = hike::reopen(&split);
        let half = split.roots_frame(1);
        assert_eq!((half[8], half[25], half[27]), (999, i32::from(seeds), 10));
        assert!(!half[3..7].contains(&125));
        split.roots.timber = 989;
        use_offer(&mut split, 1, 125);
        let paid = hike::reopen(&split).roots_frame(1);
        assert_eq!((paid[8], paid[25]), (999, (i32::from(seeds) + 2).min(99)));
        assert!(!paid[3..7].contains(&125));
    }
}
