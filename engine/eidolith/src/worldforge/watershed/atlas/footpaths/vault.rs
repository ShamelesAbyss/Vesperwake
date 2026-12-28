// SPDX-License-Identifier: Apache-2.0
//! Real expedition steps and held mining. The fixture supplies a walking
//! direction, never the vault depth. Only the visible VLT1 cue identifies it.
use super::*;
use crate::vesper_world::{MAX_EDITS, MINE_MINED, MINE_WORKING, RECIPE_FLINT_KNIFE, TILE_STONE};

const TAKE: i32 = 272;

fn reopen(h: &mut Hike) {
    let bytes = h.w.encode_save();
    h.sid += 1;
    h.w = VesperWorld::decode_save(&bytes, h.sid).unwrap();
    assert_eq!(h.w.encode_save(), bytes);
}

fn cut(h: &mut Hike, x: i32, y: i32) {
    assert_eq!(h.col(), x);
    assert_eq!(h.floor(), y);
    for _ in 0..360 {
        h.step(0., false);
        h.event += 1;
        let r = h.w.work_mine(h.sid, h.event, x, y);
        if r == MINE_MINED {
            assert_eq!(h.w.tile(x, y), TILE_AIR);
            h.rest();
            return;
        }
        assert_eq!(r, MINE_WORKING, "cut {x} {y} at {},{}", h.w.x, h.w.y);
    }
    panic!("unopened seal at {x} {y}");
}

fn stock(w: &VesperWorld, family: i32) -> i32 {
    [w.flint, w.copper, w.iron][family as usize - 1]
}

// Reach both landing trees, make the hatchet and collect paid timber before
// looking for a cairn. The shaft depth is not known on the surface.
fn harvest_boards(h: &mut Hike) {
    fn grove(h: &mut Hike, verb: i32) {
        let p = h.w.roots_frame(1);
        assert!(
            p[3..7].contains(&verb),
            "seed {} verb {verb} {p:?}",
            h.w.seed
        );
        assert!(h.w.roots_use(h.sid, p[1] as u32, verb));
    }
    h.rest();
    let spawn = h.col();
    assert_eq!(h.w.roots.timber, 0);
    for v in 120..=123 {
        grove(h, v);
    }
    for x in [spawn - 4, spawn + 4] {
        h.walk(x);
        for _ in 0..h.w.roots_frame(1)[19] {
            grove(h, 124);
            for _ in 0..20 {
                h.step(0., false);
            }
        }
        grove(h, 125);
    }
    h.walk(spawn);
}

// Fork the paid, reopened slot. Every board needs a fresh ARC1 quote,
// a real timber debit and a downward crossing after the next jump.
fn return_by_boards(paid: &Hike) {
    let receipt = paid.w.roots_frame(123);
    let (x, top) = (receipt[2], receipt[3]);
    let mut h = Hike::<false> {
        w: paid.w.clone(),
        ..*paid
    };
    let bottom = h.floor();
    assert_eq!((h.col(), bottom), (x, receipt[4] + 1));
    assert_eq!(top, h.w.surface(x));
    let cost = (bottom - top + 1) / 2;
    let timber = h.w.roots.timber;
    assert!(cost > 0 && timber >= cost);
    let inventory = h.w.inventory;
    let ores = [h.w.flint, h.w.copper, h.w.iron];
    let mut rows = Vec::new();
    let mut batches = 0;
    while h.floor() > top {
        let floor = h.floor();
        let n = 3.min((floor - top + 1) / 2);
        batches += 1;
        for step in 1..=n {
            assert!(h.w.is_grounded());
            let row = top.max(floor - 2 * step);
            let q = h.w.roots_frame(112);
            assert_eq!((q[0], q[3], q[12]), (0x41524331, 278, 0x5350414e));
            let cell = (row - q[11]) * 25 + x - q[10];
            assert!((0..525).contains(&cell));
            let span = h.w.roots_frame(114 + cell / 200);
            assert_eq!(&span[..3], &[q[12], q[1], cell / 200]);
            let nibble = (span[3 + (cell % 200 / 8) as usize] >> (4 * (cell % 8))) & 15;
            assert_eq!(nibble, 0, "seed {} floor {floor} -> {row}", h.w.seed);
            let rune = (9 << 10) | cell;
            assert!(h.w.roots_command(h.sid, q[1] as u32, 278, rune));
            assert!(!h.w.roots_command(h.sid, q[1] as u32, 278, rune));
            rows.push(row);
            assert_eq!(h.w.roots.timber, q[9] - 1);
            assert_eq!(h.w.tile(x, row), TILE_AIR);
        }
        reopen(&mut h);
        for &row in &rows[rows.len() - n as usize..] {
            assert!(h.w.is_grounded());
            assert!((1..=2).contains(&(h.floor() - row)));
            h.step(0., true);
            assert!(h.w.vy < 0.);
            for _ in 0..60 {
                h.step(0., false);
                if h.w.grounded_last_tick {
                    break;
                }
            }
            assert!(h.w.grounded_last_tick && h.w.is_grounded());
            assert_eq!((h.col(), h.floor()), (x, row));
            assert_eq!(h.w.deck_crossing(0.04), Some(row));
            assert_eq!(h.w.roots_frame(118)[13] & 1, 1);
            assert_eq!(h.w.roots_frame(123), receipt);
            let vault = h.w.roots_frame(104);
            assert_eq!(vault[3], 0);
            assert!(!h.w.roots_use(h.sid, vault[1] as u32, TAKE));
        }
    }
    assert_eq!(h.floor(), top);
    assert_eq!(h.jumps - paid.jumps, cost as u32);
    reopen(&mut h);
    assert!(h.w.is_grounded());
    assert_eq!(h.w.deck_crossing(0.04), Some(top));
    assert_eq!(h.w.roots_frame(112)[9], timber - cost);
    assert_eq!(h.w.inventory, inventory);
    assert_eq!([h.w.flint, h.w.copper, h.w.iron], ores);
    assert_eq!(h.w.roots_frame(123), receipt);
    for y in top..bottom {
        assert_eq!(
            h.w.mineral_at(x, y),
            crate::materials::CanonicalMaterial::Air
        );
    }
    let signal = h.w.roots_frame(104);
    assert_eq!((signal[7], signal[8], signal[9]), (9, x, top));
    assert_eq!(signal[14..], [0; 14]);
    assert_eq!(signal[3], 0);
    assert!(!h.w.roots_use(h.sid, signal[1] as u32, TAKE));
    // Relieve an interior board. The light has to go dark even with the
    // original entrance still planked. A paid repair restores it.
    let mut repair = h.w.clone();
    for (op, stage) in [(10, 0), (9, 9)] {
        let q = repair.roots_frame(112);
        let row = rows[rows.len() - 2];
        let cell = (row - q[11]) * 25 + x - q[10];
        assert!(repair.roots_command(h.sid, q[1] as u32, 278, (op << 10) | cell));
        assert_eq!(repair.roots_frame(104)[7], stage);
        assert_eq!(repair.roots_frame(123), receipt);
        assert_eq!(repair.roots.timber, timber - cost + i32::from(op == 10));
    }
    // Descend a separate copy of the finished save via the Android Down verb.
    // This checks every persisted board, including rows outside the surface view,
    // and probes the original seal within reach rather than from the surface.
    let mut rt = crate::runtime::EidolithRuntime::new(Default::default()).unwrap();
    let sid = rt.vesper_decode(&h.w.encode_save()).unwrap();
    for &row in rows.iter().rev() {
        assert_eq!(rt.vesper().deck_crossing(0.04), Some(row));
        assert!(rt.road_use(sid, rt.vesper().clock_ticks as u32, 264, 1));
        for _ in 0..36 {
            rt.vesper_step_tick(0., false);
        }
    }
    let spent = rt.presentation_page(104);
    assert_eq!((spent[7], spent[3]), (6, 0));
    assert!(!rt.road_use(sid, spent[1] as u32, TAKE, 0));
    assert_eq!(rt.presentation_page(123), receipt);
    let w = rt.vesper();
    assert!(w.is_grounded() && (w.y + 0.72).round() as i32 == bottom);
    assert_eq!(w.roots.timber, timber - cost);
    assert_eq!([w.flint, w.copper, w.iron], ores);
    eprintln!(
        "BOARD_RETURN seed={} x={x} {bottom}->{top} rows={rows:?} harvested={timber} \
         spent={cost} batches={batches} jumps={} ticks={}",
        h.w.seed,
        h.jumps - paid.jumps,
        h.steps - paid.steps
    );
}

#[test]
fn cairns_lead_to_once_only_supplies_on_foot() {
    paid_routes(false);
}

#[test]
fn vault_platforms_return_to_the_surface_with_grove_timber() {
    paid_routes(true);
}

// Fork a real descent before either seal comes into view. Close the
// shaft overhead with the dig's own stock, then work that block again.
fn check_plumbline(h: &Hike, x: i32, top: i32) {
    let mut shaft = Hike::<false> {
        w: h.w.clone(),
        ..*h
    };
    let depth = shaft.floor() - top;
    let read = |h: &Hike, expected: i32| {
        let save = h.w.encode_save();
        let p = h.w.roots_frame(104);
        assert_eq!((p[3], p[7], p[8], p[9]), (0, 1, x, h.floor()));
        assert_eq!(p[14], expected);
        assert_eq!(p[15..], [0; 13]);
        assert_eq!(h.w.roots_frame(123), [0; 28]);
        assert_eq!(h.w.encode_save(), save);
    };
    reopen(&mut shaft);
    read(&shaft, depth);
    assert!(shaft.build(x, top));
    read(&shaft, 0);
    reopen(&mut shaft);
    read(&shaft, 0);
    assert!(shaft.hold_pick(x, top, false));
    read(&shaft, depth);
    reopen(&mut shaft);
    read(&shaft, depth);
}

fn paid_routes(boards: bool) {
    for (seed, dir, kind) in [(101, -1, 1), (142, 1, 2), (HOLDOUT, 1, 3)] {
        let size = Size::Tiny;
        let key = WorldKey {
            size,
            seed,
            id: [73; 16],
        };
        let w = if kind == 3 {
            VesperWorld::begin_forged_oath(key, [45; 16], 1, ForgeConfig::default())
        } else {
            VesperWorld::begin_forged(key, 1, ForgeConfig::default())
        }
        .unwrap();
        let mut h = Hike {
            w,
            sid: 1,
            event: 0,
            steps: 0,
            limit: 120_000,
            jumps: 0,
            dug: 0,
            placed: 0,
        };
        assert_eq!(h.w.roots_frame(104), [0; 28]);
        if boards {
            harvest_boards(&mut h);
        }
        if kind > 1 {
            let seam = h.w.roots_frame(4)[21];
            h.walk(seam);
            let top = h.floor();
            h.dig_to_discovery(7);
            h.earn_pick(seam, h.floor());
            while h.floor() > top {
                assert!(h.climb(top));
            }
        }
        let mut x = None;
        for _ in 0..160 {
            let clue = h.w.roots_frame(104);
            if clue[7] == 1 && clue[2] == kind {
                assert_eq!(clue[9], h.w.surface(clue[8]));
                assert_eq!(clue[14..], [0; 14]);
                assert_eq!(clue[3], 0);
                assert!(!h.w.roots_use(h.sid, clue[1] as u32, TAKE));
                x = Some(clue[8]);
                break;
            }
            h.walk(h.col() + dir);
        }
        let x = x.unwrap_or_else(|| panic!("no clue {seed} at {}", h.col()));
        h.walk(x);
        let top = h.floor();
        eprintln!("VAULT {seed} first clue x={x} surface={top} family={kind}");
        for cuts in 0..32 {
            let cue = h.w.roots_frame(104);
            assert_eq!(cue[0], 0x564c5431);
            assert_eq!(cue[2], kind);
            assert_eq!(cue[10], kind - 1);
            assert_eq!(cue[11], 2);
            assert_eq!(cue[15..], [0; 13]);
            assert_eq!(cue[8], x);
            if cue[7] == 2 {
                assert_eq!(cue[14], 0);
                break;
            }
            assert_eq!((cue[7], cue[13]), (1, 2));
            assert_eq!((cue[3], cue[9], cue[14]), (0, top + cuts, cuts));
            assert!((0..=25).contains(&cuts));
            if !boards && cuts == 5 {
                check_plumbline(&h, x, top);
            }
            cut(&mut h, x, cue[9]);
        }
        let seal = h.w.roots_frame(104);
        assert_eq!((seal[7], seal[13]), (2, 2));
        assert_eq!(h.w.tile(x, seal[9]), TILE_STONE);
        assert!(!h.w.roots_use(h.sid, seal[1] as u32, TAKE));
        cut(&mut h, x, seal[9]);
        reopen(&mut h);
        let half = h.w.roots_frame(104);
        assert_eq!((half[7], half[13]), (3, 1));
        assert_eq!(half[14..], [0; 14]);
        assert_eq!(half[9], seal[9] + 1);
        assert!(!h.w.roots_use(h.sid, half[1] as u32, TAKE));
        cut(&mut h, x, half[9]);
        let offered = h.w.roots_frame(104);
        assert_eq!((offered[7], offered[3], offered[13]), (4, TAKE, 0));
        assert_eq!(offered[14..], [0; 14]);
        let before = h.w.encode_save();
        assert!(!before.windows(4).any(|v| v == b"VLT1"));
        let rev = offered[1] as u32;
        assert!(!h.w.roots_use(h.sid - 1, rev, TAKE));
        assert!(!h.w.roots_use(h.sid, half[1] as u32, TAKE));
        assert!(!h.w.roots_command(h.sid, rev, TAKE, 1));
        assert_eq!(h.w.encode_save(), before);
        // The same interaction goes through the public Android adapter.
        let mut rt = crate::runtime::EidolithRuntime::new(Default::default()).unwrap();
        let sid = rt.vesper_decode(&before).unwrap();
        assert_eq!(rt.presentation_page(123), [0; 28]);
        let prompt = rt.presentation_page(104);
        assert_eq!(prompt[3], TAKE);
        assert!(!rt.road_use(sid, prompt[1] as u32, TAKE, 1));
        assert!(rt.road_use(sid, prompt[1] as u32, TAKE, 0));
        assert!(!rt.road_use(sid, prompt[1] as u32, TAKE, 0));
        assert_eq!(stock(rt.vesper(), kind), stock(&h.w, kind) + 2);
        let mut receipt = [0; 28];
        receipt[..7].copy_from_slice(&[0x564c_5231, 1, x, top, half[9], kind, 2]);
        assert_eq!(rt.presentation_page(123), receipt);
        // Negative controls on disposable copies, never the played route.
        let mut blocked = h.w.clone();
        blocked.x = f64::from(x) + 2.5;
        for y in seal[9]..=half[9] {
            blocked.edits.insert((x + 2, y), TILE_AIR);
            blocked.edits.insert((x + 1, y), TILE_STONE);
        }
        blocked.edits.insert((x + 2, half[9] + 1), TILE_STONE);
        assert!(blocked.is_grounded());
        assert_eq!(blocked.roots_frame(104), [0; 28]);
        assert!(!blocked.roots_use(h.sid, rev, TAKE));
        for y in seal[9]..=half[9] {
            blocked.edits.insert((x + 1, y), TILE_AIR);
        }
        assert_eq!(blocked.roots_frame(104)[3], TAKE);
        blocked.x += 2.;
        assert_eq!(blocked.roots_frame(104), [0; 28]);
        assert!(!blocked.roots_use(h.sid, rev, TAKE));
        let mut full = h.w.clone();
        full.flint = MAX_EDITS as i32 - 1;
        full.copper = full.flint;
        full.iron = full.flint;
        let denied = full.roots_frame(104);
        assert_eq!((denied[3], denied[7]), (0, 5));
        assert_eq!(denied[14..], [0; 14]);
        assert!(!full.roots_use(h.sid, denied[1] as u32, TAKE));
        if kind > 1 {
            let mut weak = h.w.clone();
            weak.tool_tier = 0;
            let denied = weak.roots_frame(104);
            assert_eq!((denied[3], denied[7]), (0, 7));
            assert_eq!(denied[14..], [0; 14]);
            assert!(!weak.roots_use(h.sid, denied[1] as u32, TAKE));
        }
        // Confirm a live jump closes the action before the edit.
        h.step(0., true);
        assert_eq!(h.w.roots_frame(104)[7], 8);
        assert_eq!(h.w.roots_frame(104)[14..], [0; 14]);
        assert!(!h.w.roots_use(h.sid, rev, TAKE));
        h.rest();
        // Replace a seal in normal play and cut again. The old revision
        // cannot spend a newly uncovered reward.
        assert!(h.climb(seal[9]));
        assert_ne!(h.w.roots_frame(104)[3], TAKE);
        assert!(!h.w.roots_use(h.sid, rev, TAKE));
        cut(&mut h, x, seal[9]);
        assert!(!h.w.roots_use(h.sid, rev, TAKE));
        let fresh = h.w.roots_frame(104);
        let start = stock(&h.w, kind);
        assert!(h.w.roots_use(h.sid, fresh[1] as u32, TAKE));
        assert_eq!(stock(&h.w, kind), start + 2);
        assert!(!h.w.roots_use(h.sid, fresh[1] as u32, TAKE));
        assert_eq!(h.w.roots_frame(104)[7], 6);
        assert!(h.w.encode_save().windows(4).any(|v| v == b"VLT1"));
        if kind == 1 {
            assert_eq!(start, 0);
            assert!(h.w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
            assert_eq!((h.w.tool_tier, h.w.flint), (1, 0));
        }
        let total = stock(&h.w, kind);
        reopen(&mut h);
        assert_eq!(h.w.roots_frame(123), receipt);
        let spent = h.w.roots_frame(104);
        assert_eq!((spent[7], spent[3]), (6, 0));
        assert_eq!(spent[14..], [0; 14]);
        assert!(!h.w.roots_use(h.sid, spent[1] as u32, TAKE));
        assert_eq!(stock(&h.w, kind), total);
        if boards {
            return_by_boards(&h);
        }
        // A second excavation is still empty. Reuse rubble to leave the shaft.
        assert!(h.climb(seal[9]));
        cut(&mut h, x, seal[9]);
        assert_eq!(h.w.roots_frame(104)[7], 6);
        while h.floor() > top {
            assert!(h.climb(top));
        }
        assert!(h.w.is_grounded());
        assert_eq!(h.w.roots_frame(104), [0; 28]);
        reopen(&mut h);
        let closed = h.w.encode_save();
        assert_eq!(h.w.roots_frame(123), receipt);
        assert_eq!(h.w.encode_save(), closed);
        if kind == 3 {
            h.w.hearth_damage(100);
            reopen(&mut h);
            assert_eq!(h.w.roots_frame(31)[1], 2);
            let offer = h.w.roots_frame(3);
            assert!(h.w.roots_use(h.sid, offer[1] as u32, 168));
            reopen(&mut h);
            assert_eq!(h.w.roots_frame(31)[1], 3);
            assert_eq!(h.w.roots_frame(123), receipt);
            assert!(h.w.encode_save().windows(4).any(|v| v == b"VLT1"));
        }
        eprintln!(
            "VAULT redeemed {kind} seed={seed} x={x} bottom={} stock={total} ticks={}",
            half[9], h.steps
        );
    }
}
