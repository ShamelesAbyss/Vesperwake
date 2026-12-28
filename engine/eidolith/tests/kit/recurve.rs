// SPDX-License-Identifier: Apache-2.0
//! A played first Regent hunt, then its sickle pattern in the rematch.
use super::*;
use eidolith::runtime::EidolithRuntime;

fn reach_regent() -> VesperWorld {
    let mut w = earned_harvest();
    play(&mut w, 81);
    idle(&mut w, 18);
    play(&mut w, 83);
    walk(&mut w, -12);
    assert_eq!(w.wild_frame()[11], 1);
    w
}

fn earn_sickle(w: &mut VesperWorld) {
    play(w, 85);
    for _ in 0..3000 {
        idle(w, 1);
        let p = w.wild_frame();
        match p[14] {
            1 => play(w, if p[19] % 2 == 1 { 86 } else { 87 }),
            3 if p[8] == 88 => play(w, 88),
            4 => {
                play(w, 89);
                break;
            }
            _ => {}
        }
    }
    assert_eq!(w.wild_frame()[23], 1);
    assert!(w.craft(RECIPE_PRESS_STONE, 2 - w.inventory[3]));
    select(w, 12);
    tap(w, 212);
    select(w, 27);
    tap(w, 212);
    tap(w, 213);
    assert_eq!(w.roots_frame(5)[21], 27);
}

fn input(g: &mut EidolithRuntime, v: i32, rune: i32) -> bool {
    let w = g.vesper();
    g.road_use(w.world_session_id, w.wild_frame()[10] as u32, v, rune)
}

fn warning(save: &[u8]) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    g.vesper_decode(save).unwrap();
    assert_eq!(save, g.vesper_encode());
    assert!(input(&mut g, 85, 0));
    for _ in 0..240 {
        g.vesper_step_tick(0., false);
        if g.vesper().wild_frame()[14] == 1 {
            return g;
        }
    }
    panic!("No Regent warning");
}

fn aim(x: i32, y: i32) -> i32 {
    (x << 16) | (y & 65535)
}

const CAST: i32 = 263;
const BLOCK: i32 = 262;

fn wait(g: &mut EidolithRuntime, ticks: i32) {
    for _ in 0..ticks {
        g.vesper_step_tick(0., false);
    }
}

fn page(g: &EidolithRuntime) -> [i32; 28] {
    g.presentation_page(96)
}

// LEV1 may also contain field shots. The same live throw must appear once.
fn shot(g: &EidolithRuntime) -> Option<[i32; 6]> {
    let mut f = [0; 640];
    assert!(g.vesper().read_leviathan_frame(&mut f) >= 8);
    let mut rows = f[8..8 + 6 * f[1] as usize]
        .chunks_exact(6)
        .filter(|s| s[0] & (1 << 25) != 0);
    let one = rows.next().map(|s| s.try_into().unwrap());
    assert_eq!(rows.next(), None);
    one
}

fn cold(g: &EidolithRuntime) {
    let saved = g.vesper_encode();
    let mut back = EidolithRuntime::new(Default::default()).unwrap();
    back.vesper_decode(&saved).unwrap();
    assert_eq!(saved, back.vesper_encode());
    assert_eq!(back.vesper().wild_frame()[14], 0);
    assert_eq!(
        back.vesper().roots_frame(5)[21],
        g.vesper().roots_frame(5)[21]
    );
    assert_eq!(&page(&back)[17..20], &[0; 3]);
    assert_eq!(&page(&back)[24..], &[0; 4]);
    assert_eq!(shot(&back), None);
}

// Compare both public packets against the recorded outward track. RRT1
// encodes velocity in 128ths of a tile/tick, LEV1 in 64ths of a tile/s.
fn catch(save: &[u8], kind: i32, contact: i32, side: i32, held: i32) {
    let mut g = warning(save);
    let p = g.vesper().wild_frame();
    assert_eq!((p[12], p[15]), (180, 180));
    let ray = aim(60 * side, -100);
    let sid = g.vesper().world_session_id;
    let rev = p[10] as u32;
    assert!(!g.road_use(sid + 1, rev, CAST, ray));
    assert!(!input(&mut g, CAST, aim(0, 0)));
    assert!(!input(&mut g, CAST, aim(101, -100)));
    assert_eq!(page(&g)[24], 120 | (kind << 8) | 4096);
    assert!(input(&mut g, CAST, ray));
    assert!(!g.road_use(sid, rev, CAST, ray));
    assert!(!input(&mut g, CAST, ray));
    let focus = if kind == 1 { 60 } else { 75 };
    let mut track = Vec::<[i32; 2]>::new();
    for t in 0..contact {
        let a = page(&g);
        assert_eq!(a[24] >> 16, 0);
        assert_eq!(a[24] & 255, (focus + t).min(120));
        assert_eq!(a[27] & 65535, kind | (t << 4));
        let row = shot(&g).unwrap();
        assert_eq!(&row[..3], &[(1 << 25) | kind, a[25], a[26]]);
        let pos = [a[25], a[26]];
        if t > 32 {
            assert_eq!(pos, track[(96 - 2 * t) as usize]);
            let vel = [(a[27] >> 16) as i8 as i32, a[27] >> 24];
            assert_eq!(vel[0].signum(), -side);
            let prev = track[t as usize - 1];
            for j in 0..2 {
                assert!((vel[j] - 2 * (pos[j] - prev[j])).abs() <= 2);
                assert!((row[3 + j] - vel[j] * 30).abs() <= 15);
            }
        }
        track.push(pos);
        if t == 40 {
            cold(&g);
        }
        if t == contact - held {
            assert!(!g.road_use(sid, rev, BLOCK, 0));
            assert!(input(&mut g, BLOCK, 0));
            assert_eq!((page(&g)[17], page(&g)[19]), (24, 48));
        }
        wait(&mut g, 1);
    }
    cold(&g);
    assert_eq!(shot(&g), None);
    assert_eq!(&page(&g)[25..], &[0; 3]);
    for ttl in (1..=8).rev() {
        let a = page(&g);
        assert_eq!(a[24] >> 16, ttl | (i32::from(side < 0) << 4));
        assert_eq!(a[24] & 255, (focus + contact + 8 - ttl).min(120));
        let elapsed = held + 8 - ttl;
        assert_eq!((a[17], a[19]), (24 - elapsed, 30 - elapsed));
        assert!(!input(&mut g, BLOCK, 0));
        wait(&mut g, 1);
    }
    assert_eq!(page(&g)[24] >> 16, 0);
    assert_eq!(g.vesper().wild_frame()[12], 180);

    // Another clear miss and another well-timed guard in the very same tell.
    assert!(input(&mut g, CAST, aim(0, -100)));
    wait(&mut g, 43);
    assert_eq!(page(&g)[27] & 65535, kind | (43 << 4));
    assert!(input(&mut g, BLOCK, 0));
    wait(&mut g, 5);
    assert_eq!(page(&g)[19], 43);
    assert_eq!(page(&g)[24] >> 16, 0);
    assert_eq!(&page(&g)[25..], &[0; 3]);
    assert_eq!(g.vesper().wild_frame()[12], 180);
}

#[test]
fn axe_and_earned_sickle_retrace_both_ways_and_reward_one_guard_per_warning() {
    let mut w = reach_regent();
    for (side, held) in [(-1, 1), (1, 6)] {
        catch(&w.encode_save(), 1, 47, side, held);
    }
    earn_sickle(&mut w);
    for (side, held) in [(-1, 6), (1, 1)] {
        catch(&w.encode_save(), 2, 48, side, held);
    }
}

#[test]
fn earned_buckler_rest_cannot_expire_before_the_guard() {
    let mut w = reach_regent();
    select(&mut w, 6);
    tap(&mut w, 212);
    tap(&mut w, 213);
    let mut g = warning(&w.encode_save());
    assert!(input(&mut g, CAST, aim(60, -100)));
    wait(&mut g, 43);
    assert!(input(&mut g, BLOCK, 0));
    assert_eq!(page(&g)[19], 36);
    wait(&mut g, 4);
    assert_eq!(page(&g)[24] >> 16, 8);
    for remaining in (1..=20).rev() {
        let a = page(&g);
        assert_eq!((a[17], a[19]), (remaining, remaining));
        assert!(!input(&mut g, BLOCK, 0));
        wait(&mut g, 1);
    }
    assert!(input(&mut g, BLOCK, 0));
}

#[test]
fn early_absent_displaced_and_interrupted_guards_never_earn_recovery() {
    let save = reach_regent().encode_save();
    for (press, move_away) in [(40, false), (48, false), (43, true)] {
        let mut g = warning(&save);
        let start = g.vesper().x;
        assert!(input(&mut g, CAST, aim(-60, -100)));
        wait(&mut g, 33);
        for age in 33..48 {
            assert_eq!(page(&g)[27] & 65535, 1 | (age << 4));
            if age == press {
                assert!(input(&mut g, BLOCK, 0));
            }
            g.vesper_step_tick(if move_away { 1. } else { 0. }, false);
        }
        if move_away {
            assert!(g.vesper().x > start + 0.5);
        }
        if press == 48 {
            assert!(input(&mut g, BLOCK, 0));
        }
        assert_eq!(page(&g)[24] >> 16, 0);
        assert_eq!(page(&g)[19], press);
        assert_eq!(shot(&g), None);
        assert_eq!(g.vesper().wild_frame()[12], 180);
    }
    let mut g = warning(&save);
    assert!(input(&mut g, CAST, aim(-60, -100)));
    wait(&mut g, 36);
    assert!(shot(&g).is_some());
    assert!(input(&mut g, 86, 0));
    wait(&mut g, 1);
    assert_eq!(g.vesper().wild_frame()[14], 2);
    assert_eq!(shot(&g), None);
    assert_eq!(page(&g)[24] >> 16, 0);
}

#[test]
fn a_return_cannot_reward_guard_after_the_warning() {
    let mut g = warning(&reach_regent().encode_save());
    wait(&mut g, 134);
    assert_eq!(g.vesper().wild_frame()[15], 46);
    assert!(input(&mut g, CAST, aim(0, -100)));
    wait(&mut g, 43);
    assert_eq!(page(&g)[27] & 65535, 1 | (43 << 4));
    assert!(input(&mut g, BLOCK, 0));
    wait(&mut g, 5);
    assert_eq!(g.vesper().wild_frame()[14], 3);
    assert_eq!(page(&g)[19], 43);
    assert_eq!(page(&g)[24] >> 16, 0);
    assert_eq!(shot(&g), None);
}

#[test]
fn a_wall_or_direct_hit_ends_the_throw() {
    let mut w = reach_regent();
    for (kind, blocked_at) in [(1, 4), (2, 3)] {
        if kind == 2 {
            earn_sickle(&mut w);
        }
        let save = w.encode_save();
        let mut g = warning(&save);
        assert!(input(&mut g, CAST, aim(0, 100)));
        wait(&mut g, blocked_at - 1);
        assert!(shot(&g).is_some());
        wait(&mut g, 1);
        assert_eq!(shot(&g), None);
        wait(&mut g, 43 - blocked_at);
        assert!(input(&mut g, BLOCK, 0));
        wait(&mut g, 5);
        assert_eq!(page(&g)[19], 43);
        assert_eq!(page(&g)[24] >> 16, 0);

        let mut g = warning(&save);
        wait(&mut g, 90);
        let p = g.vesper().wild_frame();
        assert_eq!(p[5] & 1, 1);
        let dx = f64::from(p[2]) / 16. - g.vesper().x;
        let dy = f64::from(p[3]) / 16. - g.vesper().y;
        let scale = 100. / dx.hypot(dy);
        let rune = aim((dx * scale).round() as i32, (dy * scale).round() as i32);
        assert!(input(&mut g, CAST, rune));
        for _ in 0..32 {
            wait(&mut g, 1);
            if (page(&g)[27] >> 12) & 15 != 0 {
                break;
            }
        }
        assert_eq!((page(&g)[27] >> 12) & 15, 12);
        assert_eq!(shot(&g), None);
        let hit = g.vesper().wild_frame();
        assert_eq!(hit[5] & 8, 8);
        assert!(hit[12] < 180);
        wait(&mut g, 48);
        assert_eq!(g.vesper().wild_frame()[12], hit[12]);
        assert_eq!(page(&g)[24] >> 16, 0);
        assert_eq!(&page(&g)[25..], &[0; 3]);
    }
}
