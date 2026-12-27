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

#[test]
fn cairns_lead_to_once_only_supplies_on_foot() {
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
        for _ in 0..32 {
            let cue = h.w.roots_frame(104);
            assert_eq!(cue[0], 0x564c5431);
            assert_eq!(cue[2], kind);
            assert_eq!(cue[10], kind - 1);
            assert_eq!(cue[11], 2);
            assert_eq!(cue[14..], [0; 14]);
            assert_eq!(cue[8], x);
            if cue[7] == 2 {
                break;
            }
            assert_eq!((cue[7], cue[13]), (1, 2));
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
        assert_eq!(half[9], seal[9] + 1);
        assert!(!h.w.roots_use(h.sid, half[1] as u32, TAKE));
        cut(&mut h, x, half[9]);
        let offered = h.w.roots_frame(104);
        assert_eq!((offered[7], offered[3], offered[13]), (4, TAKE, 0));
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
        assert!(!full.roots_use(h.sid, denied[1] as u32, TAKE));
        if kind > 1 {
            let mut weak = h.w.clone();
            weak.tool_tier = 0;
            let denied = weak.roots_frame(104);
            assert_eq!((denied[3], denied[7]), (0, 7));
            assert!(!weak.roots_use(h.sid, denied[1] as u32, TAKE));
        }
        // Confirm a live jump closes the action before the edit.
        h.step(0., true);
        assert_eq!(h.w.roots_frame(104)[7], 8);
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
        assert!(!h.w.roots_use(h.sid, spent[1] as u32, TAKE));
        assert_eq!(stock(&h.w, kind), total);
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
