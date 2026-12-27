// SPDX-License-Identifier: Apache-2.0
//! Earn a gatehouse from an empty landing, then choose it through Camp.
//! Both injuries and deaths come from actual patrols. No grants or relocations.
use eidolith::{
    genesis::Size,
    runtime::EidolithRuntime as Game,
    vesper_world::{VesperWorld, MINE_MINED, MINE_WORKING},
    worldforge::WorldKey,
};

fn open(bytes: &[u8]) -> Game {
    let mut g = Game::new(Default::default()).unwrap();
    g.vesper_decode(bytes).unwrap();
    assert_eq!(g.vesper_encode(), bytes);
    g
}

fn wait(g: &mut Game, ticks: usize) {
    for _ in 0..ticks {
        g.vesper_step_tick(0., false);
    }
}

fn walk(g: &mut Game, x: i32) {
    let mut jump = false;
    for _ in 0..1000 {
        let last = g.vesper().x;
        let dx = f64::from(x) + 0.5 - last;
        if dx.abs() < 0.05 && g.vesper().is_grounded() {
            return;
        }
        g.vesper_step_tick((dx / 0.11).clamp(-1., 1.), jump);
        jump = !jump && (last - g.vesper().x).abs() < 0.01;
    }
    panic!("could not reach {x} on seed {}", g.vesper().seed);
}

fn confirm(g: &mut Game, page: i32, verb: i32, rune: i32) {
    let p = g.presentation_page(page);
    let sid = g.vesper().world_session_id;
    let rev = p[1] as u32;
    assert!(p[3..7].contains(&verb), "no {verb} on page {page}: {p:?}");
    assert!(g.road_use(sid, rev, verb, rune));
    assert!(!g.road_use(sid, rev, verb, rune));
}

fn gather(g: &mut Game) {
    assert_eq!(g.vesper().inventory, [0; 6]);
    wait(g, 30);
    let spawn = g.vesper().x.floor() as i32;
    let lip = g.presentation_page(4)[21];
    let dir = (lip - spawn).signum();
    for verb in 120..=123 {
        confirm(g, 1, verb, 0);
    }
    walk(g, spawn + 4 * dir);
    for _ in 0..g.presentation_page(1)[19] {
        confirm(g, 1, 124, 0);
        wait(g, 15);
    }
    wait(g, 30);
    confirm(g, 1, 125, 0);
    walk(g, lip - dir);
    let floor = g.vesper().surface(lip);
    let sid = g.vesper().world_session_id;
    for x in [lip, lip + dir] {
        for y in floor..floor + 4 {
            for _ in 0..60 {
                let tick = g.vesper_step_tick(0., false).3;
                match g.vesper_work_mine(sid, tick as u64, x, y) {
                    MINE_WORKING => (),
                    MINE_MINED => break,
                    code => panic!("cut at {x},{y} refused: {code}"),
                }
            }
            assert_eq!(g.vesper().tile(x, y), 0);
        }
    }
}

fn swing(g: &mut Game, dx: f64, dy: f64) -> bool {
    let d = dx.hypot(dy).max(0.001);
    let aim = (((dx * 95. / d).round() as i32) << 16) | ((dy * 95. / d).round() as i32 & 65535);
    let rev = g.vesper().wild_frame()[10] as u32;
    g.road_use(g.vesper().world_session_id, rev, 258, aim)
}

fn clear(g: &mut Game, watch: i32, delay: usize) {
    walk(g, watch);
    wait(g, 30);
    assert!(swing(g, 1., 0.));
    wait(g, delay);
    let mut frame = [0; 640];
    for tick in 0..1200 {
        let n = g.vesper().read_leviathan_frame(&mut frame);
        let first = (8 + frame[1] * 6 + frame[2] * 3) as usize;
        assert_eq!(first + 4 * frame[3] as usize, n);
        let target = frame[first..n]
            .chunks_exact(4)
            .map(|a| {
                let x = f64::from(a[1]) / 64. - g.vesper().x;
                let y = f64::from(a[2]) / 64. - g.vesper().y;
                (x.hypot(y), x, y)
            })
            .min_by(|a, b| a.0.total_cmp(&b.0));
        let (dist, dx, dy) = target.unwrap_or((f64::INFINITY, 0., 0.));
        if dist < 3.1 {
            swing(g, dx, dy);
        }
        g.vesper_step_tick(
            if dx.abs() > 1.6 { dx.signum() } else { 0. },
            dy < -1.55 && tick % 50 == 0,
        );
        if g.presentation_page(101)[1] == 1 {
            return;
        }
    }
    panic!("patrol at {watch} did not settle");
}

fn edit(g: &mut Game, x: i32, y: i32, op: i32) {
    let p = g.presentation_page(112);
    let rune = (op << 10) | ((y - p[11]) * 25 + x - p[10]);
    confirm(g, 112, 278, rune);
}

fn room(g: &Game, watch: i32, home: bool) -> [i32; 8] {
    let p = g.presentation_page(122);
    assert_eq!(p[0], 0x47415431);
    let (index, row) = p[2..26]
        .chunks_exact(8)
        .take(p[1] as usize)
        .enumerate()
        .find(|(_, r)| r[0] == watch)
        .unwrap();
    assert_eq!(p[26], i32::from(home) << index);
    row.try_into().unwrap()
}

fn register(seed: i64, watch: i32, kind: i32, delay: usize) -> Game {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [40; 16],
    };
    let mut g = open(
        &VesperWorld::begin_forged(key, 1, Default::default())
            .unwrap()
            .encode_save(),
    );
    let [_, y, hand, guild, stage, ..] = room(&g, watch, false);
    assert_eq!((guild, stage), (kind, 0));
    let center = watch + hand * 3;
    gather(&mut g);
    clear(&mut g, watch, delay);
    walk(&mut g, center);
    wait(&mut g, 30);
    assert_eq!(room(&g, watch, false)[4..], [2, 0, 0, 1]);
    let before = g.presentation_page(112);
    for i in 0..9 {
        assert!(!g.presentation_page(6)[3..7].contains(&218));
        edit(
            &mut g,
            center - 1 + i % 3,
            y - 1 - i / 3,
            if i < 6 { 6 } else { 3 },
        );
    }
    let after = g.presentation_page(112);
    assert_eq!((before[9] - after[9], before[6] - after[6]), (6, 3));
    assert_eq!(room(&g, watch, false)[4..], [2, 511, 0, 3]);
    let bounty = [35, 55, 45][kind as usize];
    assert_eq!(g.presentation_page(3)[11], bounty);
    assert_eq!(g.presentation_page(120), [0; 28]);
    confirm(&mut g, 6, 218, 0);
    let g = open(&g.vesper_encode());
    assert_eq!(room(&g, watch, true)[7], 3);
    assert_eq!(&g.presentation_page(6)[17..20], &[1, center, y]);
    assert_eq!(&g.presentation_page(120)[..3], &[0x484f4d31, center, y]);
    assert_eq!(g.presentation_page(3)[11], bounty);
    assert_eq!(&g.presentation_page(102)[26..], &[3, 1]);
    g
}

#[test]
fn three_guilds_and_an_east_facing_holdout_need_the_paid_room_and_explicit_home() {
    for (seed, watch, kind) in [
        (-150, 91, 0),
        (81, -107, 1),
        (-155, 350, 2),
        (-716092311, -16, 0),
    ] {
        let mut g = register(seed, watch, kind, 0);
        let [_, y, hand, ..] = room(&g, watch, true);
        let center = watch + 3 * hand;
        walk(&mut g, watch);
        assert_eq!(room(&g, watch, true)[7], 2);
        walk(&mut g, center);
        let old = g.presentation_page(6);
        edit(&mut g, center, y - 1, 7);
        assert!(!g.road_use(g.vesper().world_session_id, old[1] as u32, 219, 0));
        let mut g = open(&g.vesper_encode());
        assert_eq!(room(&g, watch, false)[5..], [509, 0, 1]);
        assert_eq!(&g.presentation_page(6)[17..20], &[3, center, y]);
        assert_eq!(g.presentation_page(120), [0; 28]);
        assert_eq!(g.presentation_page(6)[8], old[8] + 1);
        edit(&mut g, center, y - 1, 6);
        assert_eq!(g.presentation_page(6)[8], old[8]);
        assert_eq!(room(&g, watch, true)[7], 3);
        confirm(&mut g, 6, 219, 0);
        let g = open(&g.vesper_encode());
        assert_eq!(room(&g, watch, false)[7], 3);
        assert_eq!(g.presentation_page(6)[17], 0);
        assert_eq!(g.presentation_page(101)[1], 1);
        assert_eq!(g.presentation_page(3)[11], old[11]);
    }
}

#[test]
fn the_registered_gate_heals_and_returns_the_fallen_only_while_the_panel_is_present() {
    // Wait under enemy fire before winning. Compare two continuations
    // of this same injured traveller, with and without the lower panel.
    let save = register(-150, 91, 0, 4800).vesper_encode();
    for intact in [true, false] {
        let mut g = open(&save);
        if !intact {
            edit(&mut g, 88, -3, 7);
            g = open(&g.vesper_encode());
        }
        let life = g.presentation_page(3)[7];
        assert!((1..40).contains(&life));
        wait(&mut g, 120);
        assert_eq!(g.presentation_page(3)[7], life + i32::from(intact));
        walk(&mut g, 91);
        assert!(swing(&mut g, 1., 0.));
        for _ in 0..3600 {
            wait(&mut g, 1);
            if g.presentation_page(3)[7] == 0 {
                break;
            }
        }
        let fallen = g.presentation_page(3);
        assert_eq!(
            (fallen[7], fallen[13], fallen[21], fallen[24]),
            (0, 1, 91, 35)
        );
        confirm(&mut g, 3, 160, 0);
        let g = open(&g.vesper_encode());
        let camp = g.presentation_page(6);
        assert_eq!(camp[7], 100);
        assert_eq!(
            &camp[15..20],
            if intact {
                &[88, -2, 1, 88, -2]
            } else {
                &[69, -2, 3, 88, -2]
            }
        );
        assert_eq!(g.presentation_page(3)[24], 35);
        assert_eq!(g.presentation_page(3)[11], 0);
        assert_eq!(room(&g, 91, intact)[4], 2);
    }
}
