// SPDX-License-Identifier: Apache-2.0
//! Walk the shared Nightfall route to the first cabin. All price and housing
//! tests earn their resources through ordinary player commands.
use eidolith::{genesis::Size, vesper_world::VesperWorld, worldforge::WorldKey};

#[path = "settlement/commissions.rs"]
mod commissions;
#[path = "settlement/market.rs"]
mod market;
#[path = "settlement/rooms.rs"]
mod rooms;

fn wait(w: &mut VesperWorld, ticks: i32) {
    for _ in 0..ticks {
        w.step_tick(0., false);
    }
}

fn use_verb(w: &mut VesperWorld, page: i32, verb: i32) {
    let p = w.roots_frame(page);
    assert!(
        p[3..7].contains(&verb),
        "missing offer {verb} on {page}: {p:?}"
    );
    assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
}

fn reopen(w: &mut VesperWorld) {
    let saved = w.encode_save();
    *w = VesperWorld::decode_save(&saved, w.world_session_id + 1).unwrap();
    assert_eq!(saved, w.encode_save());
    wait(w, 10);
}

fn build_home() -> VesperWorld {
    let mut w = VesperWorld::begin_continental_versioned(
        WorldKey {
            seed: 1963716225,
            size: Size::Tiny,
            id: [81; 16],
        },
        4,
        1,
    )
    .unwrap();
    assert_eq!(w.inventory, [0; 6]);
    wait(&mut w, 56);
    let route = include_str!("../../../app/src/androidTest/assets/nightfall-route.txt");
    for line in route.lines().take_while(|s| *s != "photo home") {
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let words = line.split_whitespace().collect::<Vec<_>>();
        let n = |i: usize| words[i].parse::<i32>().unwrap();
        match words[0] {
            "root" => use_verb(&mut w, n(1), n(2)),
            "wait" => wait(&mut w, n(1)),
            "move" => {
                for _ in 0..n(2) {
                    w.step_tick(n(1) as f64, false);
                }
            }
            "tree" => {
                for _ in 0..w.roots_frame(1)[19] {
                    use_verb(&mut w, 1, 124);
                    wait(&mut w, 15);
                }
                wait(&mut w, n(1));
                use_verb(&mut w, 1, 125);
            }
            _ => panic!("unrecognized route step {line}"),
        }
    }
    let market = w.roots_frame(3);
    assert_eq!((market[27] & 129, market[8], market[11]), (129, 14, 80));
    w
}

#[test]
fn the_loft_brings_workers_and_rejects_stale_prices() {
    let mut w = build_home();
    let opening = w.roots_frame(3);
    use_verb(&mut w, 8, 132);
    let stale = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, opening[1] as u32, 164));
    assert_eq!(stale, w.encode_save());
    assert_eq!(w.roots_frame(3)[27] >> 22, 1);
    use_verb(&mut w, 3, 164);
    assert_eq!((w.inventory[4], w.roots_frame(3)[11]), (1, 55));
    for _ in 1..4 {
        use_verb(&mut w, 8, 132);
    }
    reopen(&mut w);
    assert_eq!(w.roots_frame(3)[27] >> 22, 4);
    use_verb(&mut w, 3, 163);
    use_verb(&mut w, 3, 165);
    assert_eq!(w.roots_frame(3)[11], 167);
    use_verb(&mut w, 8, 134);
    assert_eq!(w.roots_frame(3)[27] >> 22, 6);
    let stock = w.roots_frame(3);
    use_verb(&mut w, 3, 164);
    use_verb(&mut w, 3, 165);
    let after = w.roots_frame(3);
    assert_eq!((after[9], after[26], after[11]), (stock[9], stock[26], 134));
    assert_eq!(w.inventory[4], 2);
    let before = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, stock[1] as u32, 164));
    assert_eq!(before, w.encode_save());
    use_verb(&mut w, 8, 135);
    assert_eq!(w.roots_frame(3)[27] >> 22, 0);
    use_verb(&mut w, 3, 164);
    assert_eq!(w.roots_frame(3)[11], 94);
    assert_eq!(w.roots_frame(3)[26], stock[26] - 1);
    reopen(&mut w);
    assert_eq!((w.roots_frame(3)[8], w.inventory[4]), (13, 3));
}

#[test]
fn a_broken_roof_closes_the_cooperative_until_repaired() {
    let mut w = build_home();
    use_verb(&mut w, 8, 134);
    let quote = w.roots_frame(3);
    use_verb(&mut w, 6, 224);
    assert!(!w.roots_use(w.world_session_id, quote[1] as u32, 164));
    reopen(&mut w);
    assert_eq!(w.roots_frame(3)[27] >> 22, 0);
    use_verb(&mut w, 6, 215);
    assert_eq!(w.roots_frame(3)[27] >> 22, 6);
    // Isolate a precise injury without bypassing construction, earnings or healing.
    w.hearth_damage(80);
    use_verb(&mut w, 3, 172);
    reopen(&mut w);
    let m = w.roots_frame(3);
    assert_eq!((m[7], m[11]), (90, 60));
}
