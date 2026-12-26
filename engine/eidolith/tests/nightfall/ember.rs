// SPDX-License-Identifier: Apache-2.0
//! Fork a reached altar on each prepared oath route. Use only the player's
//! original loadout, WLD1, read-only observations and checked inputs.
use eidolith::{runtime::EidolithRuntime, vesper_world::VesperWorld};

fn aim(game: &EidolithRuntime, dir: f64) -> i32 {
    let p = game.vesper().wild_frame();
    let dx = f64::from(p[2]) / 16. - game.vesper().x;
    let dy = f64::from(p[3]) / 16. - game.vesper().y;
    let scale = dir * 100. / dx.hypot(dy);
    (((dx * scale).round() as i32) << 16) | ((dy * scale).round() as i32 & 65535)
}

fn tick(game: &mut EidolithRuntime, n: i32) {
    for _ in 0..n {
        game.vesper_step_tick(0., false);
    }
}

fn summon(w: &VesperWorld, id: i32) -> (EidolithRuntime, u64) {
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&w.encode_save()).unwrap();
    let p = game.vesper().wild_frame();
    assert_eq!(p[11], id);
    assert_eq!(game.presentation_page(103), [0; 28]);
    assert!(game.road_use(sid, p[10] as u32, 85, 0));
    for _ in 0..600 {
        tick(&mut game, 1);
        let p = game.vesper().wild_frame();
        if p[14] == 1 && p[15] == 6 {
            assert!(game.road_use(sid, p[10] as u32, 262, 0));
            tick(&mut game, 6);
            let p = game.vesper().wild_frame();
            assert_eq!((p[14], p[5] >> 24 & 7), (3, 1), "boss {id} {p:?}");
            for _ in 0..36 {
                if game.presentation_page(96)[24] & 4096 != 0 {
                    return (game, sid);
                }
                tick(&mut game, 1);
            }
            panic!("no return spell for boss {id}");
        }
    }
    panic!("no guard opportunity for boss {id}");
}

fn land(w: &VesperWorld, id: i32) -> (EidolithRuntime, u64) {
    let (mut game, sid) = summon(w, id);
    let before = game.vesper().wild_frame();
    let skill = (game.presentation_page(96)[24] >> 8) & 15;
    assert!((7..=11).contains(&skill));
    assert!(game.road_use(sid, before[10] as u32, 263, aim(&game, 1.)));
    for _ in 0..32 {
        assert_eq!(game.presentation_page(103), [0; 28]);
        tick(&mut game, 1);
        let p = game.vesper().wild_frame();
        if p[12] < before[12] {
            let cue = game.presentation_page(103);
            assert_eq!((cue[3], cue[8]), (1, skill), "boss {id} {p:?}");
            assert_eq!(cue[4], cue[5]);
            assert_eq!(p[5] & 1, 0);
            assert_ne!(p[8], 88);
            return (game, sid);
        }
    }
    panic!("return spell missed boss {id}");
}

fn read(game: &EidolithRuntime, id: i32, stage: i32) -> ([i32; 28], [i32; 28]) {
    let p = game.vesper().wild_frame();
    let cue = game.presentation_page(103);
    assert_eq!(p[14], 3);
    assert_eq!(&cue[..4], &[0x454d4231, id, p[10], stage]);
    assert!((1..=cue[5]).contains(&cue[4]));
    assert_eq!(cue[6..8], p[2..4]);
    assert_eq!(cue[9], 1);
    assert_eq!(cue[10] > 0, stage == 3);
    assert_eq!(cue[13..], [0; 15]);
    assert_eq!(cue, game.presentation_page(103));
    let rig = game
        .vesper()
        .leviathan
        .get()
        .unwrap()
        .boss_rig
        .as_ref()
        .unwrap();
    assert_eq!(rig.hp, p[12] as f32);
    for part in &rig.parts {
        assert_eq!(part.world_x, p[2] as f32 / 16.);
        assert_eq!(part.world_y, p[3] as f32 / 16.);
    }
    if rig.chain.is_some() {
        let mut frame = [0; 568];
        assert!(game.vesper().read_leviathan_frame(&mut frame) >= 11);
        let head = 8 + 6 * frame[1] as usize;
        assert_eq!(frame[head..head + 2], [4 * p[2], 4 * p[3]]);
    }
    (p, cue)
}

pub(super) fn verify(w: &VesperWorld, id: i32) {
    let (mut game, sid) = land(w, id);
    let (gather, first) = read(&game, id, 1);
    let old = gather[10] as u32;
    assert!(!game.road_use(sid, old, 88, 0));
    assert!(!game.road_use(sid, old, 258, aim(&game, 1.)));
    tick(&mut game, first[4] - 1);
    let (_, last) = read(&game, id, 1);
    assert_eq!(last[4], 1);
    assert_ne!(first[6..8], last[6..8]);
    tick(&mut game, 1);
    let (open, window) = read(&game, id, 2);
    assert_eq!(window[4], window[5]);
    assert_eq!(window[12], 0);
    assert_ne!(open[10], gather[10]);
    tick(&mut game, window[4] / 2);
    let (p, center) = read(&game, id, 2);
    assert_eq!(
        (center[11], center[12], p[5] & 1, p[8]),
        (1, 1, 1, 88),
        "boss {id} {p:?} {center:?} {},{}",
        game.vesper().x,
        game.vesper().y
    );
    let rev = p[10] as u32;
    let good = aim(&game, 1.);
    assert!(!game.road_use(sid, old, 258, good));
    assert!(!game.road_use(sid + 1, rev, 258, good));
    assert!(!game.road_use(sid, rev, 258, aim(&game, -1.)));
    assert!(!game.road_use(sid, rev, 263, good));
    assert_eq!(game.vesper().wild_frame(), p);
    assert!(game.road_use(sid, rev, 258, good));
    let (hit, confirmed) = read(&game, id, 3);
    assert_eq!(confirmed[6..8], center[6..8]);
    assert_eq!(confirmed[4], 12);
    assert_eq!(confirmed[10], p[12] - hit[12]);
    assert!(confirmed[10] * 10 <= p[4] && hit[12] > 0);
    assert_eq!((hit[5] >> 11) & 4095, confirmed[10]);
    assert_eq!((hit[5] >> 5) & 1, 1);
    assert_eq!(hit[5] & (1 | (1 << 23)), 0);
    assert_ne!(hit[8], 88);
    assert!(!game.road_use(sid, rev, 258, good));
    assert!(!game.road_use(sid, hit[10] as u32, 88, 0));
    tick(&mut game, 12);
    assert_eq!(game.presentation_page(103), [0; 28]);
    assert_eq!(game.vesper().wild_frame()[12], hit[12]);
    if id == 1 {
        boundaries(w, confirmed[10]);
    }
}

// Repeat the same earned encounter. Closing without a strike, a missed spell,
// a late launch and a reopened save must not grant bonus damage.
fn boundaries(w: &VesperWorld, perfect: i32) {
    let (mut game, sid) = land(w, 1);
    let lead = game.presentation_page(103)[4];
    tick(&mut game, lead);
    let (first, cue) = read(&game, 1, 2);
    assert_eq!(cue[12], 0);
    assert!(game.road_use(sid, first[10] as u32, 88, 0));
    let (early, hit) = read(&game, 1, 3);
    assert_eq!(early[5] & (1 << 5), 0);
    assert!(hit[10] > 0 && hit[10] < perfect);
    assert!(!game.road_use(sid, early[10] as u32, 258, aim(&game, 1.)));

    let (mut game, sid) = land(w, 1);
    tick(&mut game, lead + cue[5] - 1);
    let (last, closing) = read(&game, 1, 2);
    assert_eq!((closing[4], closing[12], last[8]), (1, 0, 88));
    let saved = game.vesper_encode();
    let mut reopened = EidolithRuntime::new(Default::default()).unwrap();
    reopened.vesper_decode(&saved).unwrap();
    assert_eq!(reopened.presentation_page(103), [0; 28]);
    assert_eq!(reopened.vesper().wild_frame()[12], w.wild_frame()[12]);
    assert_eq!(reopened.vesper().inventory, w.inventory);
    assert_eq!(reopened.vesper_encode(), saved);
    tick(&mut game, 1);
    let closed = game.vesper().wild_frame();
    assert_eq!(game.presentation_page(103), [0; 28]);
    assert_ne!(closed[8], 88);
    assert_eq!(closed[5] & 1, 0);
    assert_ne!(closed[10], last[10]);
    assert_eq!(closed[12], last[12]);
    assert!(!game.road_use(sid, last[10] as u32, 88, 0));
    assert!(!game.road_use(sid, closed[10] as u32, 258, aim(&game, 1.)));
    tick(&mut game, 8);
    assert_eq!(game.vesper().wild_frame()[2..4], first_core(&first));

    for miss in [true, false] {
        let (mut game, sid) = summon(w, 1);
        let before = game.vesper().wild_frame();
        if !miss {
            // The return still lands but the full bonus no longer fits.
            tick(&mut game, before[15] - 25);
        }
        let dir = if miss { -1. } else { 1. };
        assert!(game.road_use(sid, before[10] as u32, 263, aim(&game, dir)));
        for _ in 0..21 {
            tick(&mut game, 1);
            assert_eq!(game.presentation_page(103), [0; 28]);
        }
        let after = game.vesper().wild_frame();
        assert_eq!(before[12] == after[12], miss);
        assert_eq!(after[8] == 88, miss);
    }
}

fn first_core(p: &[i32; 28]) -> [i32; 2] {
    [16 * p[21] + 8, 16 * p[22] - 24]
}
