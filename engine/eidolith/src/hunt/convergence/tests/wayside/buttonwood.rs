// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::vesper_world::{MAX_EDITS, TILE_AIR, TILE_MOSS};

fn seam(seconds: i32) -> VesperWorld {
    let mut w = lamps();
    walk(&mut w, 89);
    wait(&mut w, 60 * seconds);
    w
}

fn harvest(w: &mut VesperWorld, x: i32, gift: i32) {
    let mut expected = w.inventory;
    let tile = w.tile(x, -20);
    assert_ne!(tile, TILE_AIR);
    expected[tile as usize] += 1;
    expected[TILE_MOSS as usize] += gift;
    dig(w, x, -20);
    assert_eq!(w.tile(x, -20), TILE_AIR);
    assert_eq!(w.inventory, expected);
    assert!(!w.mine_material(x, -20));
    assert_eq!(w.inventory, expected);
}

#[test]
fn leave_the_mouse_its_nest_and_keep_the_bundle_through_reopen() {
    let base = seam(14);
    assert_eq!(&base.blight_page()[3..13], &[3, 88, -20, 13, 89, -20, 15, 90, -20, 13]);
    for x in [88, 89, 90] {
        let mut w = base.clone();
        harvest(&mut w, x, i32::from(x != 89));
        let paid = w.inventory;
        reopen(&mut w);
        assert_eq!(w.inventory, paid);
        assert_eq!(w.tile(x, -20), TILE_AIR);
        assert_eq!(w.blight_page(), [0; 28]);
    }
}

#[test]
fn only_the_first_occupied_perch_offers_a_bundle() {
    let base = seam(20);
    assert_eq!(&base.blight_page()[3..13], &[3, 88, -20, 15, 89, -20, 15, 90, -20, 15]);
    for x in [88, 89, 90] {
        harvest(&mut base.clone(), x, i32::from(x == 89));
    }
    harvest(&mut seam(11), 88, 0);
}

#[test]
fn a_full_pocket_never_takes_the_ordinary_cut_from_you() {
    let mut w = seam(14);
    w.inventory[TILE_MOSS as usize] = MAX_EDITS as i32 - i32::from(w.tile(88, -20) == TILE_MOSS);
    harvest(&mut w, 88, 0);
    reopen(&mut w);
    assert_eq!(w.inventory[TILE_MOSS as usize], MAX_EDITS as i32);
}

#[test]
fn trail_cut_down_and_held_pick_agree_but_stale_scent_is_worth_nothing() {
    // Carry no Lumen, since a lamp placement otherwise occupies this
    // station's contextual action. Reach the same seam empty-handed.
    let mut w = world(541, Size::Tiny, Blight::Convergence);
    walk(&mut w, 89);
    wait(&mut w, 1200);
    assert_eq!(&w.blight_page()[3..13], &[3, 88, -20, 15, 89, -20, 15, 90, -20, 15]);
    let initial = w.inventory[TILE_MOSS as usize];
    let mined = i32::from(w.tile(89, -20) == TILE_MOSS);
    let mut stale = w.clone();
    command(&mut w, 80);
    assert_eq!(w.inventory[TILE_MOSS as usize], initial + mined + 1);
    reopen(&mut w);
    assert_eq!(w.inventory[TILE_MOSS as usize], initial + mined + 1);

    // Lift the anchor first. There must be no old offer in the short
    // interval between the edit and the frontier's next growth tick.
    harvest(&mut stale, 88, 0);
    assert_eq!(stale.blight_page(), [0; 28]);
    harvest(&mut stale, 89, 0);
}

#[test]
fn refused_edits_never_pay_and_room_for_one_bonus_is_enough() {
    let mut w = seam(14);
    w.inventory[TILE_MOSS as usize] =
        MAX_EDITS as i32 - 1 - i32::from(w.tile(90, -20) == TILE_MOSS);
    let before = w.inventory;
    w.qa_force_reject_edits = true;
    assert!(!w.mine(w.world_session_id, w.clock_ticks as u64, 90, -20));
    assert_eq!(w.inventory, before);
    w.qa_force_reject_edits = false;
    harvest(&mut w, 90, 1);
    assert_eq!(w.inventory[TILE_MOSS as usize], MAX_EDITS as i32);
}
