// SPDX-License-Identifier: Apache-2.0
//! The same public RRT1, WLD1 and LEV1 actions used by the mobile deck.
use crate::{genesis::Size, runtime::EidolithRuntime, vesper_world::*, worldforge::WorldKey};

mod shorthaft;
mod slipwake;
mod skirl;
mod courser;
mod bellvault;

fn equipped(seed: i64) -> Vec<u8> {
    kit(seed, false)
}

pub(crate) fn kit(seed: i64, bow: bool) -> Vec<u8> {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [35; 16],
    };
    let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
    let invoke = |w: &mut VesperWorld, page, verb| {
        let p = w.roots_frame(page);
        assert!(p[3..7].contains(&verb), "seed={seed} verb={verb} {p:?}");
        assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
    };
    let wait = |w: &mut VesperWorld, n| {
        for _ in 0..n {
            w.step_tick(0., false);
        }
    };
    wait(&mut w, 30);
    let spawn = w.x.floor() as i32;
    let pit = w.roots_frame(4)[21];
    let step = (pit - spawn).signum();
    let walk = |w: &mut VesperWorld, x: i32| {
        for _ in 0..256 {
            let dx = f64::from(x) + 0.5 - w.x;
            if dx.abs() < 0.05 && w.is_grounded() {
                return;
            }
            w.step_tick((dx / 0.11).clamp(-1., 1.), false);
        }
        panic!("No trail to {x}");
    };
    assert_eq!(w.inventory, [0; 6]);
    for v in 120..=123 {
        invoke(&mut w, 1, v);
    }
    walk(&mut w, spawn + 4 * step);
    for _ in 0..w.roots_frame(1)[19] {
        invoke(&mut w, 1, 124);
        wait(&mut w, 15);
    }
    wait(&mut w, 30);
    invoke(&mut w, 1, 125);
    walk(&mut w, spawn);
    if bow {
        wait(&mut w, 1);
        assert_eq!(
            w.work_mine(
                w.world_session_id,
                w.clock_ticks as u64,
                spawn - step,
                (w.y + 0.72).round() as i32,
            ),
            MINE_MINED
        );
        let wood = w.roots.timber;
        for v in [211, 212, 213, 211, 212] {
            invoke(&mut w, 5, v);
        }
        assert_eq!(w.roots.timber, wood - 3);
        assert_eq!(w.roots_frame(5)[18], 6);
        assert_eq!(w.roots_frame(5)[21], 2);
        // Buy the soil used in the obstructed-shot regression.
        for v in [163, 165] {
            invoke(&mut w, 3, v);
        }
        return w.encode_save();
    }
    for v in [163, 165, 165] {
        invoke(&mut w, 3, v);
    }
    assert!(w.craft(RECIPE_PRESS_STONE, 1));
    let wood = w.roots.timber;
    invoke(&mut w, 5, 212);
    invoke(&mut w, 5, 213);
    assert_eq!(w.roots.timber, wood - 1);
    assert_eq!(w.inventory[TILE_STONE as usize], 0);
    assert_eq!(w.roots_frame(5)[21], 1);
    w.encode_save()
}

fn scene(g: &EidolithRuntime) -> [i32; 640] {
    let mut p = [0; 640];
    let n = g.vesper().read_leviathan_frame(&mut p);
    assert_eq!(n, (8 + p[1] * 6 + p[2] * 3 + p[3] * 4) as usize);
    p
}

fn act(g: &mut EidolithRuntime, sid: u64, verb: i32, aim: i32) -> bool {
    let revision = g.vesper().wild_frame()[10] as u32;
    g.road_use(sid, revision, verb, aim)
}

fn patrol(bytes: &[u8], guard: bool, withdraw: usize) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(bytes).unwrap();
    // The upward miss wakes a real patrol. Press guard once a bolt
    // reaches the shield, exactly as indicated by its LEV1 position.
    assert!(act(&mut g, sid, 258, 65536 - 100));
    let mut pressed = false;
    for _ in 0..65 {
        g.vesper_step_tick(0., false);
        let p = scene(&g);
        let w = g.vesper();
        if guard
            && !pressed
            && p[8..8 + p[1] as usize * 6].chunks_exact(6).any(|s| {
                let dx = f64::from(s[1]) / 64. - w.x;
                let dy = f64::from(s[2]) / 64. - w.y;
                s[0] >> 16 & 255 == 1 && dx.hypot(dy) <= 1.04
            })
        {
            assert!(act(&mut g, sid, 262, 0));
            pressed = true;
        }
    }
    let start = scene(&g);
    assert_eq!(start[7] > 0, guard);
    assert_eq!((start[5] >> 8) & 255, if guard { 90 } else { 0 });
    for _ in 0..withdraw {
        g.vesper_step_tick(-1., false);
    }
    assert!(g.vesper().is_grounded());
    g
}

fn point(g: &EidolithRuntime) -> (i32, f64) {
    let p = scene(g);
    assert!(p[3] > 0);
    let j = (8 + p[1] * 6 + p[2] * 3) as usize;
    let dx = f64::from(p[j + 1]) / 64. - g.vesper().x;
    let dy = f64::from(p[j + 2]) / 64. - g.vesper().y;
    let d = dx.hypot(dy);
    let x = (dx / d * 100.).round() as i32;
    let y = (dy / d * 100.).round() as i32;
    ((x << 16) | (y & 65535), d)
}

#[test]
fn earned_longpoint_spends_exactly_one_riposte() {
    for seed in [142, 541, 12, -905] {
        let mut g = patrol(&equipped(seed), true, 25);
        let sid = g.vesper().world_session_id;
        let (aim, d) = point(&g);
        assert!((5.5..5.6).contains(&d));
        let before = scene(&g);
        assert_eq!(&before[1..4], &[0, 0, 2]);
        // The extended point never extends tool or edit distance.
        assert!(!g
            .vesper()
            .reachable(before[9].div_euclid(64), before[10].div_euclid(64)));
        assert_eq!((before[5] >> 8) & 255, 65);
        assert_eq!((before[5] >> 16) & 255, 0);
        assert!(act(&mut g, sid, 258, aim));
        let after = scene(&g);
        assert_eq!(&before[12..16], &after[8..12]); // Other hunter untouched.
        assert_eq!(after[6], before[6] + 1);
        assert_eq!(after[7], before[7]);
        assert_eq!(after[3], before[3] - 1);
        assert_eq!((after[5] >> 8) & 255, 0);
        assert_eq!((after[5] >> 16) & 255, 10);
        assert!(!act(&mut g, sid, 258, aim));
        assert_eq!(scene(&g), after);
    }
}

#[test]
fn longpoint_requires_grounded_clear_aim_in_reach_after_a_parry() {
    let bytes = equipped(142);
    for case in ["ordinary", "wide", "wall", "jump", "far"] {
        let mut g = patrol(
            &bytes,
            case != "ordinary",
            if case == "far" { 35 } else { 25 },
        );
        let w = g.vesper();
        let sid = w.world_session_id;
        if case == "wall" {
            let x = w.x.floor() as i32 + 2;
            let y = w.y.floor() as i32;
            assert_eq!(
                g.vesper_place(sid, w.clock_ticks as u64, x, y, TILE_EARTH),
                PLACE_READY
            );
        } else if case == "jump" {
            g.vesper_step_tick(0., true);
            assert!(!g.vesper().is_grounded());
        }
        let (aim, d) = point(&g);
        assert!(d > 5. && (d > 6.25) == (case == "far"), "{case} d={d}");
        let before = scene(&g);
        let vector = if case == "wide" {
            (96 << 16) | 28
        } else if case == "far" {
            // Aim just over the near hunter that has crossed our path,
            // still inside the point's cone on the distant hunter.
            let dx = f64::from(before[9]) / 64. - g.vesper().x;
            let dy = f64::from(before[10]) / 64. - g.vesper().y;
            assert!((dx * 99. - dy * 16.) / (d * 99_f64.hypot(16.)) > 0.98);
            (99 << 16) | (65536 - 16)
        } else {
            aim
        };
        assert!(act(&mut g, sid, 258, vector));
        let after = scene(&g);
        assert_eq!(before[6], after[6], "{case}");
        assert_eq!(before[3], after[3]);
        assert_eq!(&before[8..16], &after[8..16]);
        assert_eq!((before[5] >> 8) & 255, (after[5] >> 8) & 255);
        assert_eq!((after[5] >> 16) & 255, 10);
    }
}

#[test]
fn normal_contact_has_priority_and_reopening_never_banks_a_counter() {
    let mut g = patrol(&equipped(142), true, 33);
    let sid = g.vesper().world_session_id;
    let (_, d) = point(&g);
    assert!((6.0..6.25).contains(&d));
    // Both targets are aligned. The close ordinary strike wins.
    let aim = (99 << 16) | 15;
    let before = scene(&g);
    let bytes = g.vesper().encode_save();
    assert_eq!(&before[1..4], &[0, 0, 2]);
    assert!(act(&mut g, sid, 258, aim));
    let after = scene(&g);
    assert_eq!(after[6], before[6] + 1);
    assert_eq!(after[3], 1);
    assert_eq!(&before[8..12], &after[8..12]);
    assert_eq!((after[5] >> 8) & 255, 0);
    g.vesper_decode(&bytes).unwrap();
    assert_eq!(g.vesper().roots_frame(5)[21], 1);
    assert_eq!((scene(&g)[5] >> 8) & 255, 0);
}

#[test]
fn backdraw_spends_one_parry_on_arrival() {
    let mut g = patrol(&kit(142, true), true, 20);
    let sid = g.vesper().world_session_id;
    let (aim, d) = point(&g);
    assert!((5.1..5.2).contains(&d));
    let before = scene(&g);
    assert_eq!(g.vesper().roots_frame(5)[18], 5);
    assert!(act(&mut g, sid, 258, aim));
    assert_eq!(g.vesper().roots_frame(5)[18], 4);
    assert_eq!(scene(&g)[5] >> 8 & 255, 70);
    assert_eq!(scene(&g)[5] >> 16 & 255, 11);
    assert!(!act(&mut g, sid, 258, aim));
    assert_eq!(g.vesper().roots_frame(5)[18], 4);

    let save = g.vesper().encode_save();
    let hp = g.vesper().roots.hearth.hp;
    let mut bolts = vec![];
    for tick in 1..=120 {
        g.vesper_step_tick(0., false);
        let w = g.vesper();
        let s = w.leviathan.get().unwrap();
        if tick < 13 {
            assert_eq!(s.last_combat_hits, before[6] as u32);
            assert_eq!(s.hit_grace, 0);
            assert_eq!(s.player_combat.guard.counter_ready_ticks, 70 - tick);
        } else if tick == 13 {
            assert_eq!(s.last_combat_hits, before[6] as u32 + 1);
            assert_eq!(s.hit_grace, 45);
            assert_eq!(scene(&g)[5] >> 8 & 255, 0);
            assert_eq!(scene(&g)[3], 1);
        }
        if s.projectiles.events.iter().any(|event| {
            matches!(
                event,
                super::ProjectileEvent::HitTarget {
                    target_id: 1,
                    owner_id: 501,
                    ..
                }
            )
        }) {
            bolts.push((tick, hp - w.roots.hearth.hp));
        }
    }
    // The surviving hunter hits twice. Only its first shot is covered.
    assert_eq!(bolts, [(34, 0), (114, 2)]);
    g.vesper_decode(&save).unwrap();
    assert_eq!(g.vesper().roots_frame(5)[18], 4);
    assert_eq!(scene(&g)[1], 0);
    assert_eq!(scene(&g)[5] >> 8 & 255, 0);
}

#[test]
fn backdraw_requires_clear_precise_primary_contact_with_the_aimed_hunter() {
    let bytes = kit(142, true);
    for case in ["intercepted", "wide", "jump", "skill", "wall"] {
        let mut g = patrol(&bytes, true, if case == "intercepted" { 25 } else { 20 });
        let w = g.vesper();
        let sid = w.world_session_id;
        if case == "jump" {
            g.vesper_step_tick(0., true);
            assert!(!g.vesper().is_grounded());
        } else if case == "wall" {
            let (x, y) = (w.x.floor() as i32 + 2, w.y.floor() as i32);
            let time = w.clock_ticks as u64;
            assert_eq!(g.vesper_place(sid, time, x, y, TILE_EARTH), PLACE_READY);
        }
        let (aim, _) = point(&g);
        let before = scene(&g);
        let verb = if case == "skill" { 263 } else { 258 };
        let aim = if case == "wide" { 65536 - 100 } else { aim };
        assert!(act(&mut g, sid, verb, aim), "{case}");
        for _ in 0..17 {
            g.vesper_step_tick(0., false);
        }
        let after = scene(&g);
        assert_eq!(g.vesper().roots_frame(5)[18], 4);
        assert_eq!(
            (after[5] >> 8) & 255,
            ((before[5] >> 8) & 255) - 17,
            "{case}"
        );
        assert_eq!(g.vesper().leviathan.get().unwrap().hit_grace, 0, "{case}");
        if case == "intercepted" || case == "skill" {
            assert!(after[6] > before[6], "{case}");
        }
    }
}

#[test]
fn backdraw_rejects_splash_and_never_shortens_existing_protection() {
    let mut g = patrol(&kit(142, true), true, 20);
    let sid = g.vesper().world_session_id;
    let (aim, _) = point(&g);
    assert!(act(&mut g, sid, 258, aim));
    let s = g.vesper_mut().leviathan.get_mut().unwrap();
    let shot = s.backdraw[0].unwrap();
    assert!(!s.cover_retreat(shot.handle, shot.hunter, shot.direct * 0.99));
    assert_eq!(s.player_combat.guard.counter_ready_ticks, 70);
    s.hit_grace = 90;
    for _ in 0..13 {
        g.vesper_step_tick(0., false);
    }
    assert_eq!(scene(&g)[5] >> 8 & 255, 0);
    assert_eq!(g.vesper().leviathan.get().unwrap().hit_grace, 77);
}

#[test]
fn needle_is_atomic_under_load_and_does_not_change_unassisted_spells() {
    let mut s = super::LeviathanSession::new();
    s.player_combat.guard.counter_ready_ticks = 37;
    let start = (100.5, 12.5);
    let mut frame = [0; 640];
    assert!(!s.launch(start, (0., 0.), 6, None, Some(504), super::Volley::Regular));
    assert!(s.spawn_player_projectile(start.0, start.1, 1., 0., 6));
    s.pack_frame(&mut frame);
    assert_eq!(frame[1], 3);
    assert_eq!(frame[17], 845);
    assert_eq!(s.player_combat.guard.counter_ready_ticks, 37);
    let limit = s.projectiles.capacity().min(super::LEVIATHAN_FRAME_MAX_PROJS) - 8;
    for _ in 3..limit - 2 {
        assert!(s.spawn_player_projectile(start.0, start.1, 1., 0., 0));
    }
    s.pack_frame(&mut frame);
    assert_eq!(frame[1] as usize, limit - 2);
    let before = frame;
    // Space for only two bolts. Keep both the opening and the entire pool.
    assert!(!s.launch(start, (-1., 0.), 6, None, Some(504), super::Volley::Regular));
    assert_eq!(s.player_combat.guard.counter_ready_ticks, 37);
    s.pack_frame(&mut frame);
    assert_eq!(frame, before);
}
