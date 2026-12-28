// SPDX-License-Identifier: Apache-2.0
//! The gallery continues west from Whalefall's paid tooth.
use super::{tests::shore, VesperWorld, MAX_EDITS, TILE_LUMEN, TILE_STONE};
use crate::roots::horizon::hike::{build, pick, reopen, walk};
use crate::vesper_world::TILE_MOSS;

fn act(w: &mut VesperWorld, verb: i32) {
    let page = w.roots_frame(1);
    assert!(page[3..7].contains(&verb), "unavailable {verb}: {page:?}");
    assert!(w.roots_use(w.world_session_id, page[1] as u32, verb));
}

fn host() -> VesperWorld {
    let mut w = shore(true);
    pick(&mut w, -10, 44);
    w.step_tick(0., false);
    build(&mut w, -10, 44, TILE_STONE);
    for verb in 120..=123 {
        act(&mut w, verb);
    }
    walk(&mut w, -19);
    let page = w.roots_frame(1);
    assert_eq!(&page[15..20], &[-19, 44, 2, 15, 3]);
    assert_eq!(page[22], 56620);
    assert!(!page[3..7].contains(&131));
    assert!(w.is_grounded() && w.is_placed_lumen(-8, 43));
    assert_eq!(w.inventory[4], 1);
    w
}

fn flags(w: &VesperWorld) -> i32 {
    let page = w.roots_frame(160);
    assert_eq!(&page[7..9], &[-19, 44]);
    assert_eq!(page[13] & 0xffff, 56620);
    page[13] >> 16
}

#[test]
fn earned_bracket_lives_once_on_the_western_shore() {
    let mut w = host();
    assert_eq!(flags(&w), 1);
    let dark = w.roots_frame(96);
    w.step_tick(0., false);
    build(&mut w, -18, 43, TILE_LUMEN);
    let lit = w.roots_frame(96);
    assert_ne!(&dark[4..6], &lit[4..6]);
    assert_eq!(flags(&w), 1 | 4);
    let mut w = reopen(&w);
    let before = w.roots_frame(1);
    let moss = w.inventory[TILE_MOSS as usize];
    assert_eq!(w.inventory[4], 0);
    let key = w.roots_frame(96);
    act(&mut w, 131);
    assert_ne!(&key[2..4], &w.roots_frame(96)[2..4]);
    assert_eq!(flags(&w), 1 | 8);
    assert_eq!(w.roots_frame(1)[24], before[24] - 1);
    assert_eq!(w.inventory[TILE_MOSS as usize], moss + 2);
    assert_eq!(w.inventory[4], 1);
    assert!(w.is_placed_lumen(-18, 43));
    assert_eq!(w.roots_frame(160)[9], 1);
    assert!(!w.roots_use(w.world_session_id, before[1] as u32, 131));
    let mut w = reopen(&w);
    assert_eq!(flags(&w), 1 | 8);
    assert_eq!(w.inventory[4], 1);

    // Stand clear of the shoot for a full Bellcap cycle. A real second
    // coppice still yields its moss, never another bracket.
    walk(&mut w, -20);
    for _ in 0..33 * crate::vesper_world::HZ {
        w.step_tick(0., false);
    }
    let mut w = reopen(&w);
    assert_eq!(w.roots_frame(160)[9], 2);
    assert_eq!(flags(&w), 1 | 8);
    act(&mut w, 131);
    assert_eq!(w.inventory[TILE_MOSS as usize], moss + 4);
    assert_eq!(w.inventory[4], 1);
}

#[test]
fn only_the_original_lit_cut_can_pay_the_bracket() {
    let mut w = host();
    w.step_tick(0., false);
    build(&mut w, -18, 43, TILE_STONE);
    assert_eq!(flags(&w), 1 | 16);
    w.step_tick(0., false);
    build(&mut w, -20, 43, TILE_STONE);
    assert_eq!(flags(&w), 1 | 32);
    assert!(!w.roots_frame(1)[3..7].contains(&131));
    pick(&mut w, -20, 43);
    w.step_tick(0., false);
    build(&mut w, -20, 43, TILE_LUMEN);
    assert_eq!(flags(&w), 1 | 16 | 4);
    let rev = w.roots_frame(1)[1] as u32;
    let mut mirrored = reopen(&w);
    act(&mut mirrored, 131);
    assert_eq!(mirrored.inventory[4], 1);
    for (tile, full) in [(TILE_LUMEN, MAX_EDITS), (TILE_MOSS, MAX_EDITS - 1)] {
        let mut blocked = reopen(&w);
        blocked.inventory[tile as usize] = full as i32;
        let bytes = blocked.encode_save();
        assert!(!blocked.roots_frame(1)[3..7].contains(&131));
        assert!(!blocked.roots_use(blocked.world_session_id, rev, 131));
        assert_eq!(blocked.encode_save(), bytes);
    }
    pick(&mut w, -20, 43);
    let bytes = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, rev, 131));
    assert_eq!(w.encode_save(), bytes);

    // An ordinary axe bite is final even if the player leaves immediately,
    // then lights the tree and finishes the original timber job.
    let timber = w.roots_frame(1)[27];
    act(&mut w, 124);
    let mut w = reopen(&w);
    w.step_tick(0., false);
    build(&mut w, -20, 43, TILE_LUMEN);
    for _ in 0..2 {
        for _ in 0..12 {
            w.step_tick(0., false);
        }
        assert_eq!(flags(&w), 1 | 8);
        assert!(!w.roots_frame(1)[3..7].contains(&131));
        act(&mut w, 124);
    }
    for _ in 0..20 {
        w.step_tick(0., false);
    }
    act(&mut w, 125);
    assert_eq!(w.roots_frame(1)[8], timber);
    assert_eq!(w.inventory[4], 0);
    assert!(w.is_placed_lumen(-20, 43));
}
