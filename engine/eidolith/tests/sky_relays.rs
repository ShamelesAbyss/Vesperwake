// SPDX-License-Identifier: Apache-2.0
//! Wind Bells on Unified terrain. Navigate by the visible ridge and TRL1
//! turns only. No edits to the hero's pose, inventory, clock or save.
use eidolith::{
    genesis::{Matter, Size},
    vesper_world::{VesperWorld, MINE_MINED, MINE_WORKING, PLACE_READY, TILE_AIR, TILE_STONE},
    worldforge::WorldKey,
};

const WIND: i32 = 1 << 6;
const PAIRED: i32 = 0x534b02;
const HIGH: i32 = 0x534b03;

fn dig(w: &mut VesperWorld, x: i32, y: i32) {
    let ticks = w.required_mining_ticks(w.tile(x, y));
    assert!(ticks > 0);
    for tick in 1..=ticks {
        w.step_tick(0., false);
        let result = w.work_mine(w.world_session_id, w.clock_ticks as u64, x, y);
        assert_eq!(
            result,
            if tick < ticks {
                MINE_WORKING
            } else {
                MINE_MINED
            }
        );
    }
    assert_eq!(w.tile(x, y), TILE_AIR);
}

fn reopen(w: &VesperWorld) -> VesperWorld {
    let bytes = w.encode_save();
    let next = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(next.encode_save(), bytes);
    assert_eq!(next.roots_frame(31), w.roots_frame(31));
    assert_eq!(next.roots_frame(98), w.roots_frame(98));
    assert_eq!(next.inventory, w.inventory);
    next
}

// On the Large route a cliff interrupts the walk. Cut the face and place
// that same block under the hero mid-jump, preserving all five braces.
fn step_from_wall(w: &mut VesperWorld, next: i32, y: i32) {
    let stock = w.inventory;
    let x = w.x.floor() as i32;
    let tile = w.tile(next, y);
    dig(w, next, y);
    w.step_tick(0., false);
    w.step_tick(0., true);
    for _ in 0..18 {
        if w.y + 0.72 < f64::from(y) {
            assert_eq!(
                w.place(w.world_session_id, w.clock_ticks as u64, x, y, tile),
                PLACE_READY
            );
            break;
        }
        w.step_tick(0., false);
    }
    for _ in 0..30 {
        if w.is_grounded() {
            break;
        }
        w.step_tick(0., false);
    }
    assert_eq!((w.y + 0.72).round() as i32, y);
    assert!(w.is_grounded());
    assert_eq!(w.inventory, stock);
}

fn approach(seed: i64, size: Size) -> VesperWorld {
    let key = WorldKey {
        seed,
        size,
        id: [73; 16],
    };
    let mut w = VesperWorld::begin_forged_oath(key, [45; 16], 1, Default::default()).unwrap();
    assert_eq!(w.roots_frame(31)[1], 1);
    assert_eq!(w.inventory, [0; 6]);
    for _ in 0..30 {
        w.step_tick(0., false);
    }
    let sight = w.roots_frame(119);
    assert_ne!(sight[1] & WIND, 0);
    assert_eq!(sight[24] & WIND, 0);
    let ridge = sight[16];
    let spawn = w.x.floor() as i32;
    let y = (w.y + 0.72).round() as i32;
    // Cut away from the route, leaving the standing tile undisturbed.
    for i in 0..5 {
        let x = spawn - (ridge - spawn).signum() * (1 + i % 3);
        dig(&mut w, x, y + i / 3);
    }
    assert_eq!(w.inventory[1..4].iter().sum::<i32>(), 5);
    let mut stuck = 0;
    for _ in 0..1900 {
        let dx = f64::from(ridge) + 0.5 - w.x;
        if dx.abs() < 0.01 && w.is_grounded() {
            assert_eq!(w.roots_frame(98)[2], 7);
            assert_eq!(w.field_frame()[20], PAIRED);
            return w;
        }
        let next = w.x.floor() as i32 + dx.signum() as i32;
        let foot = (w.y + 0.72).round() as i32;
        if stuck >= 3 && w.is_grounded() && w.tile(next, foot - 3) != TILE_AIR {
            step_from_wall(&mut w, next, foot - 2);
            stuck = 0;
            continue;
        }
        let old = w.x;
        w.step_tick((dx / 0.11).clamp(-1., 1.), stuck > 1 && w.is_grounded());
        stuck = if old == w.x { stuck + 1 } else { 0 };
    }
    panic!("seed {seed}: could not reach {ridge} from {spawn}");
}

fn use_sign(w: &mut VesperWorld, verb: i32) {
    let p = w.field_frame();
    assert_eq!(p[0], verb, "seed {}: {p:?}", w.seed);
    let (sid, rev) = (w.world_session_id, p[1] as u32);
    assert!(!w.trail_use(sid + 1, rev, verb));
    assert!(!w.trail_use(sid, rev ^ 1, verb));
    assert!(w.trail_use(sid, rev, verb));
    assert!(!w.trail_use(sid, rev, verb));
}

fn brace(w: &mut VesperWorld, tier: i32) {
    // A kite may still own the low bell's permission window.
    for _ in 0..240 {
        if w.field_frame()[0] != 62 {
            break;
        }
        w.step_tick(0., false);
    }
    let p = w.field_frame();
    assert_eq!((p[2], p[7], p[13]), (1, 0, 1));
    assert_eq!(p[24], if tier < 2 { 0 } else { tier });
    let mut expected = w.inventory;
    assert!((1..=3).contains(&p[11]));
    expected[p[11] as usize] -= 1;
    use_sign(w, 63);
    assert_eq!(w.tile(p[3] - 1, p[5]), p[11] as u8);
    assert_eq!(w.inventory, expected);
    let next = reopen(w);
    let paid = next.field_frame();
    assert_eq!((paid[0], paid[7], paid[13], paid[24]), (64, 1, 1, tier));
    assert_eq!(paid[20], if tier == 0 { PAIRED } else { HIGH });
    assert_ne!(next.roots_frame(119)[2] & WIND, 0);
    if tier >= 2 {
        // Break a pier or reclaim the actual brace in separate continuations.
        for (dx, dy) in [(1, 0), (-1, -1)] {
            let mut lost = reopen(&next);
            let rev = lost.field_frame()[1] as u32;
            dig(&mut lost, paid[3] + dx, paid[4] + dy);
            assert!(!lost.trail_use(lost.world_session_id, rev, 64));
            let gone = reopen(&lost);
            assert_ne!(gone.field_frame()[0], 64);
            assert_eq!(gone.field_frame()[if dy == 0 { 13 } else { 7 }], 0);
        }
    }
    *w = next;
}

fn ascend(w: &mut VesperWorld) -> usize {
    let p = w.field_frame();
    let (x, y) = (p[21], p[22]);
    let side = (x - p[3]).signum();
    assert!(y < p[4] && side != 0);
    let stock = w.inventory;
    use_sign(w, 64);
    let mut clear = false;
    let mut catches = 0;
    for _ in 0..800 {
        let h = w.y + 0.72 - f64::from(y);
        if w.is_grounded() {
            assert_eq!(
                (w.x.floor() as i32, h.round() as i32),
                (x, 0),
                "seed {}: missed tier {} from {p:?}",
                w.seed,
                p[24]
            );
            assert_eq!(
                w.continental_cell(x, y).unwrap().matter,
                Matter::Aetherstone
            );
            assert_eq!(w.tile(x, y), TILE_STONE);
            assert_eq!(w.inventory, stock);
            return catches;
        }
        let view = w.field_frame();
        if p[24] > 0 && h > 3. {
            assert_eq!((view[21], view[22], view[24]), (x, y, p[24]));
            let height = (w.y + 0.72).round() as i32 - y;
            // Only a nearby unopened destination can supply a complete,
            // unlit ring. The flight report never changes the source height.
            assert_eq!(view[6] >> 16, if height <= 80 { 6 } else { 0 });
            assert_eq!(view[6] & 0xffff, p[6] & 0xffff);
        }
        if view[0] == 64 {
            assert_eq!((view[8], view[24]), (0, p[24]));
            use_sign(w, 64);
            catches += 1;
        }
        // Start the crossing early but don't hit the underside of the lip.
        clear |= h <= -2.;
        let goal = if clear {
            x
        } else if h > 14. {
            p[3]
        } else {
            x - side * 3
        };
        let axis = ((f64::from(goal) + 0.5 - w.x) / 0.11).clamp(-1., 1.);
        w.step_tick(axis, false);
        assert!(!w.blocked(w.x, w.y));
    }
    panic!("seed {}: no landing from {p:?}", w.seed);
}

#[test]
fn five_paid_wind_bells_from_a_fresh_hero_to_the_astral_frontier() {
    for (seed, size, expected_catches) in [
        (52, Size::Tiny, 0),
        (108, Size::Tiny, 0),
        (1430, Size::Large, 4),
    ] {
        let mut w = approach(seed, size);
        let mut catches = 0;
        for tier in 0..5 {
            brace(&mut w, tier);
            catches += ascend(&mut w);
        }
        assert_eq!(catches, expected_catches);
        assert_eq!(w.inventory, [0; 6]);
        let mut high = reopen(&w);
        let goal = high.field_frame();
        assert_eq!((goal[0], goal[10], goal[24]), (60, 20, 5));
        assert!(high.is_grounded());
        // Even with stone to spare, this landing has no sixth fee or gust.
        dig(&mut high, goal[3] + 2, goal[4]);
        assert_eq!(high.inventory[TILE_STONE as usize], 1);
        let summit = high.field_frame();
        assert_eq!((summit[0], summit[24]), (60, 5));
        let saved = high.encode_save();
        for verb in [63, 64] {
            assert!(!high.trail_use(high.world_session_id, summit[1] as u32, verb));
        }
        assert_eq!(high.encode_save(), saved);
    }
}
