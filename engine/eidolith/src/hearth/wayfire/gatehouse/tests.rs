// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::{
    genesis::Size,
    runtime::EidolithRuntime,
    vesper_world::{MINE_MINED, MINE_WORKING},
    worldforge::WorldKey,
};
mod refuge;

fn start(seed: i64) -> VesperWorld {
    VesperWorld::begin_forged(
        WorldKey {
            seed,
            size: Size::Tiny,
            id: [40; 16],
        },
        1,
        Default::default(),
    )
    .unwrap()
}

fn wait(g: &mut EidolithRuntime, ticks: i32) {
    for _ in 0..ticks {
        g.vesper_step_tick(0., false);
    }
}
fn walk(g: &mut EidolithRuntime, x: i32) {
    let mut blocked = false;
    for _ in 0..1000 {
        let w = g.vesper();
        let dx = f64::from(x) + 0.5 - w.x;
        if dx.abs() < 0.05 && w.is_grounded() {
            return;
        }
        let prev = w.x;
        g.vesper_step_tick((dx / 0.11).clamp(-1., 1.), blocked);
        blocked = !blocked && (prev - g.vesper().x).abs() < 0.01;
    }
    panic!("stuck going to {x} at {},{}", g.vesper().x, g.vesper().y)
}
fn gather(g: &mut EidolithRuntime, sid: u64) {
    wait(g, 30);
    collect_materials(g, sid);
}
fn collect_materials(g: &mut EidolithRuntime, sid: u64) {
    let spawn = g.vesper().x.floor() as i32;
    let x = g.vesper().roots_frame(4)[21];
    let dir = (x - spawn).signum();
    let chop = |g: &mut EidolithRuntime, verb| {
        let p = g.vesper().roots_frame(1);
        assert!(p[3..7].contains(&verb), "{verb} missing in {p:?}");
        assert!(g.road_use(sid, p[1] as u32, verb, 0));
    };
    for v in 120..=123 {
        chop(g, v);
    }
    walk(g, spawn + 4 * dir);
    for _ in 0..g.vesper().roots_frame(1)[19] {
        chop(g, 124);
        wait(g, 15);
    }
    wait(g, 30);
    chop(g, 125);
    walk(g, x - dir);
    let y = g.vesper().surface(x);
    for tx in [x, x + dir] {
        for ty in y..=y + 3 {
            for _ in 0..g.vesper().required_mining_ticks(g.vesper().tile(tx, ty)) {
                wait(g, 1);
                let code = g.vesper_work_mine(sid, g.vesper().clock_ticks as u64, tx, ty);
                if code == MINE_MINED {
                    break;
                }
                assert_eq!(code, MINE_WORKING, "cell {tx},{ty}");
            }
            assert_eq!(g.vesper().tile(tx, ty), TILE_AIR);
        }
    }
    assert!(g.vesper().roots.timber >= 6 && g.vesper().inventory[3] >= 5);
}
fn clear(g: &mut EidolithRuntime, sid: u64, x: i32) {
    walk(g, x);
    wait(g, 30);
    let swing = |g: &mut EidolithRuntime, dx: f64, dy: f64| {
        let d = dx.hypot(dy).max(0.001);
        let rev = g.vesper().wild_frame()[10] as u32;
        let aim = (((dx * 95. / d).round() as i32) << 16) | ((dy * 95. / d).round() as i32 & 65535);
        g.road_use(sid, rev, 258, aim)
    };
    assert!(swing(g, 1., 0.));
    for tick in 0..1200 {
        let mut f = [0; 640];
        g.vesper().read_leviathan_frame(&mut f);
        let offset = (8 + f[1] * 6 + f[2] * 3) as usize;
        let target = f[offset..offset + 4 * f[3] as usize]
            .chunks_exact(4)
            .map(|a| {
                (
                    a[1] as f64 / 64. - g.vesper().x,
                    a[2] as f64 / 64. - g.vesper().y,
                )
            })
            .min_by(|a, b| a.0.hypot(a.1).total_cmp(&b.0.hypot(b.1)));
        if let Some((dx, dy)) = target {
            if dx.hypot(dy) < 3.1 {
                swing(g, dx, dy);
            }
            g.vesper_step_tick(
                if dx.abs() > 1.6 { dx.signum() } else { 0. },
                dy < -1.55 && tick % 50 == 0,
            );
        } else {
            wait(g, 1);
        }
        if g.vesper().roots_frame(101)[1] == 1 {
            return;
        }
    }
    panic!("watch failed {x}")
}
fn row(g: &EidolithRuntime, x: i32) -> [i32; 8] {
    let p = g.vesper().roots_frame(122);
    p[2..]
        .chunks_exact(8)
        .take(p[1] as usize)
        .find(|r| r[0] == x)
        .unwrap()
        .try_into()
        .unwrap()
}
fn set(g: &mut EidolithRuntime, sid: u64, x: i32, y: i32, op: i32) {
    let p = g.vesper().roots_frame(112);
    let rune = (op << 10) | ((y - p[11]) * 25 + x - p[10]);
    assert!(
        g.road_use(sid, p[1] as u32, 278, rune),
        "at {x} {y} with {op}"
    );
    assert!(!g.road_use(sid, p[1] as u32, 278, rune));
}
fn reopen(g: &mut EidolithRuntime) -> u64 {
    let bytes = g.vesper().encode_save();
    let sid = g.vesper_decode(&bytes).unwrap();
    assert_eq!(g.vesper().encode_save(), bytes);
    sid
}
fn quote(g: &EidolithRuntime) -> [i32; 28] {
    let p = g.vesper().roots_frame(102);
    assert_eq!(&p[26..], [3, 1]);
    assert_eq!(p[5], 270);
    assert_eq!(p[6], 0);
    assert_eq!(p[25], 2); // One patrol is still insufficient for glass.
    assert_eq!(
        [p[18] & 255, p[19] & 255, p[20] & 255, p[21] & 255],
        [5, 3, 8, 14]
    );
    p
}

fn build(g: &mut EidolithRuntime, sid: u64, x: i32, c: i32, y: i32, status: i32) {
    for i in 0..9 {
        let f = row(g, x);
        assert_eq!(f[5], (1 << i) - 1);
        assert_eq!(f[7], status);
        assert_eq!(g.presentation_page(124), [0; 28]);
        assert_eq!(g.vesper().roots_frame(102)[27], 0);
        set(
            g,
            sid,
            c - 1 + i % 3,
            y - 1 - i / 3,
            if i < 6 { 6 } else { 3 },
        );
    }
}

fn run(seed: i64, x: i32) {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(&start(seed).encode_save()).unwrap();
    let [_, y, hand, kind, stage, mask, faults, status] = row(&g, x);
    assert_eq!([stage, mask, faults, status], [0; 4]);
    let c = x + hand * 3;
    gather(&mut g, sid);
    clear(&mut g, sid, x);
    walk(&mut g, c);
    wait(&mut g, 30);
    let before = g.vesper().roots_frame(112);
    let coins = [35, 55, 45][kind as usize];
    assert_eq!(row(&g, x), [x, y, hand, kind, 2, 0, 0, 1]);
    assert_eq!(g.vesper().roots_frame(102)[10], coins);
    build(&mut g, sid, x, c, y, 1);
    let after = g.vesper().roots_frame(112);
    assert_eq!((after[9], after[6]), (before[9] - 6, before[6] - 3));
    let ready = [x, y, hand, kind, 2, 511, 0, 3];
    assert_eq!(row(&g, x), ready);
    let old = quote(&g);
    let original = g.vesper().encode_save();
    let letter = g.presentation_page(124);
    assert_eq!(original, g.vesper().encode_save());
    assert_eq!(&letter[..3], &[0x42494c4c, old[1], kind]);
    assert!(letter[7..].iter().all(|&n| n == 0));
    let i = (letter[3] - 1) as usize;
    assert_eq!(g.presentation_page(98)[1] & (1 << i), 0);
    let land = g.vesper().world_plan().unwrap().watershed.as_ref().unwrap();
    let (tx, ty) = land.atlas.as_ref().unwrap().places[i];
    let delta = tx - x;
    assert_eq!(letter[4], if delta.abs() <= 6 { 0 } else { delta.signum() });
    println!(
        "WAYBILL seed={seed} watch={x} guild={kind} clue={i} area={} destination=({tx},{ty})",
        letter[5]
    );
    g.vesper_step_tick(0., true);
    assert_eq!(row(&g, x)[7], 4);
    assert_eq!(g.presentation_page(124), [0; 28]);
    assert_eq!(&g.vesper().roots_frame(102)[26..], [4, 0]);
    assert!(!g.road_use(sid, old[1] as u32, 270, 0));
    wait(&mut g, 30);
    assert_eq!(row(&g, x), ready);
    // A valid but stale keeper quote is not available on the fire platform.
    walk(&mut g, x);
    assert_eq!(row(&g, x)[7], 2);
    let regular = g.vesper().roots_frame(102);
    assert_eq!(&regular[26..], [3, 0]);
    assert_eq!(regular[20] & 255, if kind == 2 { 8 } else { 16 });
    assert!(!g.road_use(sid, old[1] as u32, 270, 0));
    walk(&mut g, c);
    let sid = reopen(&mut g);
    assert_eq!(row(&g, x), ready);
    assert_eq!(&g.presentation_page(124)[2..6], &letter[2..6]);
    let rev = quote(&g)[1] as u32;
    // Removing just one panel or stone suspends the service. Neither releasing
    // its value nor rebuilding grants another patrol payment.
    for (h, lift, put, missing) in [(1, 7, 6, 2), (3, 8, 3, 128)] {
        set(&mut g, sid, c, y - h, lift);
        assert_eq!(&row(&g, x)[5..], [511 - missing, 0, 1]);
        assert_eq!(g.presentation_page(124), [0; 28]);
        assert!(!g.road_use(sid, rev, 270, 0));
        set(&mut g, sid, c, y - h, put);
        assert_eq!(row(&g, x), ready);
    }
    // A paid shelter with an obstructed interior or damaged platform is not a shop.
    for (tx, bit) in [(c + 1, 2), (x, 8)] {
        set(&mut g, sid, tx, y - 1, 3);
        assert_eq!(&row(&g, x)[5..], [511, bit, 1]);
        assert_eq!(g.vesper().roots_frame(102)[27], 0);
        set(&mut g, sid, tx, y - 1, 8);
    }
    let p = quote(&g);
    assert_eq!(p[10], coins);
    assert_ne!(p[1] as u32, rev);
    assert!(!g.road_use(sid, rev, 270, 0));
    assert!(g.road_use(sid, p[1] as u32, 270, 0));
    assert!(!g.road_use(sid, p[1] as u32, 270, 0));
    reopen(&mut g);
    let paid = g.vesper().roots_frame(102);
    assert_eq!(row(&g, x), ready);
    assert_eq!(&paid[26..], [3, 1]);
    assert_eq!(
        (paid[10], paid[14], paid[17]),
        (coins - 8, p[14] - 2, p[17] + 6)
    );
    if seed == -150 {
        assert_eq!(&letter[3..6], &[8, -1, 1]);
        assert_eq!(tx, 60);
        // The terrace rises just beyond the low west eave. Clear a
        // two-high doorway in the bank without dismantling the keeper.
        let sid = reopen(&mut g);
        walk(&mut g, c - 1);
        assert_eq!(g.presentation_page(124)[6], 1);
        for h in [2, 1] {
            let cell = (c - 2, y - h);
            if g.vesper().tile(cell.0, cell.1) == TILE_AIR {
                continue;
            }
            for _ in 0..60 {
                wait(&mut g, 1);
                let code = g.vesper_work_mine(sid, g.vesper().clock_ticks as u64, cell.0, cell.1);
                if code == MINE_MINED {
                    break;
                }
                assert_eq!(code, MINE_WORKING);
            }
        }
        assert_eq!(&g.presentation_page(124)[3..7], &[8, -1, 1, 0]);
        walk(&mut g, tx);
        let sid = reopen(&mut g);
        for _ in 0..40 {
            let foot = (g.vesper().y + 0.72).round() as i32;
            let page = g.presentation_page(98);
            if page[1] & 128 != 0 && page[18] == foot {
                break;
            }
            for _ in 0..60 {
                wait(&mut g, 1);
                let code = g.vesper_work_mine(sid, g.vesper().clock_ticks as u64, tx, foot);
                if code == MINE_MINED {
                    break;
                }
                assert_eq!(code, MINE_WORKING, "shaft {tx},{foot}");
            }
            wait(&mut g, 35);
        }
        let record = g.presentation_page(98);
        assert_ne!(record[1] & 128, 0);
        assert_eq!(record[17], 60);
        assert_eq!((g.vesper().y + 0.72).round() as i32, record[18]);
        reopen(&mut g);
        assert_eq!(g.presentation_page(98), record);
        println!(
            "BILL_REACHED floor={} tick={}",
            record[18],
            g.vesper().clock_ticks
        );
    }
}

#[test]
fn from_the_axe_to_a_paid_gatehouse_trade() {
    for (seed, x) in [(-150, 91), (81, -107), (-155, 350), (-716092311, -16)] {
        run(seed, x);
    }
}

#[test]
fn a_complete_roof_never_settles_an_unpaid_patrol() {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(&start(-150).encode_save()).unwrap();
    gather(&mut g, sid);
    walk(&mut g, 88);
    build(&mut g, sid, 91, 88, -2, 0);
    let sid = reopen(&mut g);
    assert_eq!(row(&g, 91), [91, -2, -1, 0, 0, 511, 0, 0]);
    let p = g.vesper().roots_frame(102);
    assert_eq!(&p[26..], [1, 0]);
    assert_eq!(&p[3..8], [0; 5]);
    assert!(!g.road_use(sid, p[1] as u32, 270, 0));
    clear(&mut g, sid, 91);
    walk(&mut g, 88);
    wait(&mut g, 30);
    assert_eq!(quote(&g)[10], 35);
}

#[test]
fn surveying_only_uses_the_unified_terrace_and_never_writes() {
    for profile in 1..=5 {
        let w = VesperWorld::begin_continental_versioned(
            WorldKey {
                seed: -150,
                id: [40; 16],
                size: Size::Tiny,
            },
            profile,
            1,
        )
        .unwrap();
        let before = w.encode_save();
        let p = w.roots_frame(122);
        if profile != 5 {
            assert_eq!(p, [0; 28]);
        } else {
            assert_eq!(p[0], GAT1);
            assert!((1..=3).contains(&p[1]));
            let end = 2 + 8 * p[1] as usize;
            for row in p[2..end].chunks_exact(8) {
                let c = row[0] + 3 * row[2];
                assert!(matches!(row[2], -1 | 1));
                for x in c - 1..=c + 1 {
                    assert_eq!(w.surface(x), row[1]);
                    assert!(!w.root_owner(x) && !w.vault_mouth(x));
                    assert!(!w.ruin_reserved((x, row[1])));
                    assert!(w.load_bearing(x, row[1]));
                    assert!((1..=3).all(|h| w.open_dry((x, row[1] - h))));
                }
            }
            assert!(p[end..].iter().all(|&v| v == 0));
        }
        assert_eq!(w.roots_frame(102)[27], 0);
        assert_eq!(before, w.encode_save());
    }
}

#[test]
fn the_occupied_watch_shelters_only_the_registered_household() {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(&start(-150).encode_save()).unwrap();
    let x = 91;
    let [_, y, hand, ..] = row(&g, x);
    let c = x + hand * 3;
    gather(&mut g, sid);
    clear(&mut g, sid, x);
    walk(&mut g, c);
    wait(&mut g, 30);
    build(&mut g, sid, x, c, y, 1);
    let hp = |game: &EidolithRuntime| game.vesper().roots.hearth.hp;
    g.vesper_mut().roots.hearth.hp = 78;
    wait(&mut g, 120);
    assert_eq!(hp(&g), 78);
    let camp = g.vesper().roots_frame(6);
    assert!(g.road_use(sid, camp[1] as u32, 218, 0));
    let sid = reopen(&mut g);
    let until = 120 - (g.vesper().clock_ticks % 120) as i32;
    wait(&mut g, until - 1);
    assert_eq!(hp(&g), 78);
    wait(&mut g, 1);
    assert_eq!(hp(&g), 79);
    wait(&mut g, 240);
    assert_eq!(hp(&g), 80);
    g.vesper_mut().roots.hearth.hp = 65;
    let until = 120 - (g.vesper().clock_ticks % 120) as i32;
    wait(&mut g, until - 1);
    g.vesper_step_tick(0., true);
    assert_eq!(hp(&g), 65);
    wait(&mut g, 60);
    for (height, lift, refit) in [(1, 7, 6), (3, 8, 3)] {
        set(&mut g, sid, c, y - height, lift);
        assert_eq!(g.presentation_page(122)[26], 0);
        wait(&mut g, 120);
        assert_eq!(hp(&g), 65);
        set(&mut g, sid, c, y - height, refit);
        assert_ne!(g.presentation_page(122)[26], 0);
    }
    walk(&mut g, x);
    wait(&mut g, 120);
    assert_eq!(hp(&g), 65);
    walk(&mut g, c);
    let camp = g.vesper().roots_frame(6);
    assert!(g.road_use(sid, camp[1] as u32, 219, 0));
    wait(&mut g, 120);
    assert_eq!(hp(&g), 65);
}
