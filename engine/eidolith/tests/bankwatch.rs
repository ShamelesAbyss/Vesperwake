// SPDX-License-Identifier: Apache-2.0
//! The net-mender's first visit. Every purchase, board and catch is earned
//! from a new Tiny world using ordinary actions, without a Chime.
use eidolith::{
    genesis::Size,
    vesper_world::{VesperWorld, MINE_MINED, MINE_WORKING},
    worldforge::WorldKey,
};

const BAN1: i32 = 0x4241_4e31;

fn wait(w: &mut VesperWorld, ticks: i64) {
    for _ in 0..ticks {
        w.step_tick(0., false);
    }
}

fn walk(w: &mut VesperWorld, x: i32) {
    for _ in 0..250 {
        let dx = f64::from(x) + 0.5 - w.x;
        if dx.abs() < 0.01 && w.is_grounded() {
            return;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), false);
    }
    panic!("cannot reach {x} at {},{}", w.x, w.y)
}

fn act(w: &mut VesperWorld, page: i32, verb: i32) {
    let p = w.roots_frame(page);
    assert!(
        p[3..7].contains(&verb),
        "missing {verb} on page {page}: {p:?}"
    );
    assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
}

fn cabin() -> VesperWorld {
    let key = WorldKey {
        id: [11; 16],
        seed: 54,
        size: Size::Tiny,
    };
    let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
    wait(&mut w, 30);
    assert_eq!(w.inventory, [0; 6]);
    for verb in 120..=123 {
        act(&mut w, 1, verb);
    }
    for x in [31, 34] {
        walk(&mut w, x);
        for _ in 0..w.roots_frame(1)[19] {
            act(&mut w, 1, 124);
            wait(&mut w, 15);
        }
        wait(&mut w, 30);
        act(&mut w, 1, 125);
    }
    walk(&mut w, 30);
    for v in [163, 165, 165] {
        act(&mut w, 3, v);
    }
    for _ in 0..40 {
        wait(&mut w, 1);
        match w.work_mine(1, w.clock_ticks as u64, 29, 6) {
            MINE_MINED => break,
            MINE_WORKING => (),
            other => panic!("no moss {other}"),
        }
    }
    assert_eq!(w.inventory[1], 1);
    walk(&mut w, 42);
    act(&mut w, 6, 215);
    act(&mut w, 6, 218);
    let p = w.roots_frame(120);
    assert_eq!(&p[1..3], &[42, 6]);
    assert_eq!(&p[18..], &[0; 10]);
    act(&mut w, 8, 132);
    assert_eq!(&w.roots_frame(120)[18..21], &[BAN1, 4, 0]);
    w
}

fn reopen(w: &mut VesperWorld) {
    let bytes = w.encode_save();
    *w = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(w.encode_save(), bytes);
    wait(w, 10);
}

fn off_duty(w: &VesperWorld) {
    let p = w.roots_frame(120);
    assert_eq!(&p[18..21], &[BAN1, 4, 0]);
    assert_eq!(w.inventory[1], 1);
    assert_eq!(w.inventory[4], 0);
}

fn cast() -> VesperWorld {
    let mut w = cabin();
    walk(&mut w, 46);
    act(&mut w, 3, 169);
    assert_eq!(w.roots_frame(120)[20], 1);
    w
}

#[test]
fn sedge_and_rusk_share_a_home_but_only_sedge_needs_the_cast() {
    const LFT1: i32 = 0x4c46_5431;
    let mut w = cabin();
    let timber = w.roots.timber;
    let inventory = w.inventory;
    act(&mut w, 8, 132);
    act(&mut w, 8, 132);
    let mut idle = w.roots_frame(120);
    assert_eq!(&idle[18..], &[BAN1, 4, 0, LFT1, 0, 0, 0, 0, 0, 0]);
    walk(&mut w, 46);
    act(&mut w, 3, 169);
    walk(&mut w, 42);
    idle[20] = 1;
    assert_eq!(w.roots_frame(120), idle);
    act(&mut w, 8, 133);
    wait(&mut w, 1);
    assert_eq!(
        &w.roots_frame(120)[18..],
        &[BAN1, 4, 1, 0, 0, 0, 0, 0, 0, 0]
    );
    act(&mut w, 8, 132);
    assert_eq!(w.roots_frame(120), idle);
    reopen(&mut w);
    idle[20] = 0;
    assert_eq!(w.roots_frame(120), idle);
    assert_eq!(w.roots.timber, timber - 2);
    assert_eq!(w.inventory, inventory);
}

#[test]
fn sedge_keeps_the_original_bite_and_only_the_original_bank_can_collect() {
    let mut w = cast();
    let mut at_bank = w.clone();
    walk(&mut w, 45);
    let market = w.roots_frame(3);
    assert!(!w.roots_use(w.world_session_id, market[1] as u32, 169));
    assert_eq!(market[27] & 512, 0);
    walk(&mut w, 42);
    assert_eq!(w.roots_frame(120)[20], 1);
    while at_bank.roots_frame(3)[27] & 1024 == 0 {
        assert!(at_bank.clock_ticks < w.clock_ticks + 120);
        wait(&mut at_bank, 1);
    }
    let before = at_bank.clock_ticks - w.clock_ticks - 1;
    assert!(before > 0);
    wait(&mut w, before);
    assert_eq!(w.roots_frame(120)[20], 1);
    wait(&mut w, 1);
    assert_eq!(w.roots_frame(120)[20], 2);
    let remote = at_bank.roots_frame(3)[1] as u32;
    assert!(!w.roots_use(w.world_session_id, remote, 170));
    assert_eq!(w.inventory[1], 1);
    assert_eq!(w.inventory[4], 0);
    walk(&mut w, 46);
    let rev = w.roots_frame(3)[1] as u32;
    act(&mut w, 3, 170);
    assert_eq!(w.inventory[1], 0);
    assert_eq!(w.inventory[4], 1);
    assert_eq!(w.roots_frame(120)[20], 0);
    let saved = w.encode_save();
    assert!(!w.roots_use(w.world_session_id, rev, 170));
    assert_eq!(w.encode_save(), saved);
    reopen(&mut w);
    assert_eq!(w.inventory[1], 0);
    assert_eq!(w.inventory[4], 1);
    assert_eq!(&w.roots_frame(120)[18..21], &[BAN1, 4, 0]);
}

#[test]
fn sedge_never_renews_the_deadline_or_saves_the_cast() {
    let mut w = cast();
    let mut ordinary = w.clone();
    walk(&mut w, 42);
    let mut back = w.clone();
    reopen(&mut back);
    off_duty(&back);

    let start = ordinary.clock_ticks;
    while ordinary.roots_frame(3)[27] & 512 != 0 {
        assert!(ordinary.clock_ticks < start + 601);
        wait(&mut ordinary, 1);
    }
    let until_last = ordinary.clock_ticks - w.clock_ticks - 1;
    wait(&mut w, until_last);
    assert_eq!(w.roots_frame(120)[20], 2);
    wait(&mut w, 1);
    off_duty(&w);
    walk(&mut w, 46);
    assert!(w.roots_frame(3)[3..7].contains(&169));
}

#[test]
fn sedge_lets_go_outside_the_path_or_when_the_last_board_is_taken() {
    let mut w = cast();
    walk(&mut w, 42);
    let mut outside = w.clone();
    walk(&mut outside, 41);
    assert_eq!(outside.roots_frame(120)[20], 1);
    walk(&mut outside, 40);
    off_duty(&outside);
    walk(&mut outside, 46);
    assert!(outside.roots_frame(3)[3..7].contains(&169));
    act(&mut w, 8, 133);
    assert_eq!(&w.roots_frame(120)[18..], &[0; 10]);
    wait(&mut w, 1);
    act(&mut w, 8, 132);
    off_duty(&w);
    walk(&mut w, 46);
    act(&mut w, 3, 169);
    walk(&mut w, 44);
    w.step_tick(0., true);
    wait(&mut w, 2);
    off_duty(&w);
}

#[test]
fn an_obstruction_or_a_broken_roof_ends_the_visit() {
    let mut w = cast();
    walk(&mut w, 42);
    let mut blocked = w.clone();
    assert_eq!(
        blocked.place(1, blocked.clock_ticks as u64, 44, 5, 2),
        eidolith::vesper_world::PLACE_READY
    );
    wait(&mut blocked, 1);
    assert_eq!(&blocked.roots_frame(120)[18..], &[0; 10]);
    for _ in 0..40 {
        wait(&mut w, 1);
        match w.work_mine(1, w.clock_ticks as u64, 42, 3) {
            MINE_MINED => break,
            MINE_WORKING => (),
            other => panic!("bad roof {other}"),
        }
    }
    assert_eq!(w.roots_frame(120), [0; 28]);
    wait(&mut w, 1);
    act(&mut w, 6, 215);
    off_duty(&w);
    reopen(&mut w);
    off_duty(&w);
}
