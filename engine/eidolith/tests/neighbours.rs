// SPDX-License-Identifier: Apache-2.0
//! Exercise the exact companion packets used by the Android field.
use eidolith::{genesis::Size, vesper_world::VesperWorld, worldforge::WorldKey};
use std::collections::BTreeMap;
type Home = (i32, i32, i32);
type Pose = (i32, i32, i32);

fn world(seed: i64, v: u16) -> VesperWorld {
    VesperWorld::begin_continental_versioned(
        WorldKey {
            seed,
            size: Size::Tiny,
            id: [9; 16],
        },
        v,
        1,
    )
    .unwrap()
}

fn gather(w: &VesperWorld) -> BTreeMap<Home, Pose> {
    let mut seen = BTreeMap::new();
    let p = w.wild_frame();
    let mut matches = 0;
    for page in 0..5 {
        let a = w.wildlife_page(page);
        assert_eq!(a[0], 0x574c4631);
        for row in a[1..].chunks_exact(9) {
            if row[0] == 0 {
                continue;
            }
            assert!((1..=43).contains(&row[0]) && row[3].abs() == 1 && (0..240).contains(&row[6]));
            if row[..7] == p[1..8] {
                matches += 1;
            }
            assert!(
                seen.insert((row[0], row[7], row[8]), (row[1], row[2], row[4]))
                    .is_none(),
                "duplicate {row:?}"
            );
        }
    }
    assert_eq!(
        matches,
        i32::from(p[1] != 0),
        "advertised actor missing {p:?}"
    );
    assert!(seen.len() <= 15);
    seen
}

#[test]
fn residents_cross_the_old_cutoff_and_swap_focus_without_warping() {
    let mut longest = 0;
    let mut changes = 0;
    let mut peak = 0;
    let mut visible = 0;
    let mut states = [0; 14];
    for seed in [
        1963716225, 40101, 40202, 40303, 8, -84134848, 17, 902, 0, -11, 373, 1961,
        1021,  // A bank pair and a wandering frog once shared the same reed.
        -1010, // The WLD1 owl used to overlap a flockmate at tick 168.
    ] {
        let mut w = world(seed, 4);
        for _ in 0..45 {
            w.step_tick(0., false)
        }
        let bytes = w.encode_save();
        let mut last = gather(&w);
        assert_eq!(bytes, w.encode_save());
        assert_eq!(w.wildlife_page(5), [0; 28]);
        let initial = last.clone();
        let mut previous = w.wild_frame()[1];
        let mut near = 0;
        for i in 0..700 {
            w.step_tick(if i < 350 { 1. } else { -1. }, i % 44 == 0);
            let sample = gather(&w);
            peak = peak.max(sample.len());
            let mut local = 0;
            for (id, &(x, y, action)) in &sample {
                states[action as usize] += 1;
                let distance = w.x.floor() as i32 - id.1;
                if (x / 16 - w.x.floor() as i32).abs() <= 20
                    && (y / 16 - w.y.floor() as i32).abs() <= 16
                {
                    local += 1;
                }
                if id.0 >= 4 && initial.contains_key(id) {
                    longest = longest.max(distance.abs());
                }
                if let Some(&(ox, oy, _)) = last.get(id) {
                    assert!(
                        x.abs_diff(ox) <= 8 && y.abs_diff(oy) <= 8,
                        "jump {id:?} {x} {y} after {ox} {oy}"
                    );
                }
            }
            for (&(kind, hx, hy), &(_, _, action)) in &last {
                if kind >= 4
                    && action != 13
                    && hx.abs_diff(w.x.floor() as i32) <= 28
                    && hy.abs_diff(w.y.floor() as i32) <= 24
                {
                    assert!(
                        sample.contains_key(&(kind, hx, hy)),
                        "lost {kind} at {hx},{hy} seed {seed}, player {},{}",
                        w.x,
                        w.y
                    );
                }
            }
            let now = w.wild_frame()[1];
            if previous != now {
                changes += 1;
            }
            previous = now;
            last = sample;
            near += local;
        }
        println!(
            "seed {seed} actors={} near={:.1}",
            initial.len(),
            near as f32 / 700.
        );
        visible += near;
    }
    println!("peak {peak} farthest {longest} focus transitions {changes} poses {states:?}");
    assert!(longest > 24 && changes > 5 && peak >= 6 && visible > 8400);
}

#[test]
fn older_worlds_keep_their_existing_wld1_contract() {
    for version in 1..=3 {
        let mut w = world(40101, version);
        for _ in 0..90 {
            w.step_tick(0., false)
        }
        assert_eq!(w.wild_frame()[0], 0x574c4431);
        assert_eq!(w.wildlife_page(0), [0; 28]);
    }
}

#[test]
fn a_day_of_field_observations() {
    let mut witnessed = [0; 14];
    let mut unique = std::collections::BTreeSet::new();
    for seed in [
        1963716225, 40101, 40202, 40303, 8, -84134848, 17, 902, 0, -11, 373, 1961,
    ] {
        let mut w = world(seed, 4);
        for t in 1..=14400 {
            w.step_tick(0., false);
            if t % 18 != 0 {
                continue;
            }
            for ((kind, hx, hy), (x, y, pose)) in gather(&w) {
                if kind < 4 || pose == 13 {
                    continue;
                }
                unique.insert(kind);
                witnessed[pose as usize] += 1;
                if pose == 4 {
                    assert!((8700..=13218).contains(&t));
                    assert_eq!(kind % 2, 0);
                }
                if pose == 5 {
                    assert_eq!(kind % 2, 1);
                }
                assert_eq!(
                    w.tile(x.div_euclid(16), y.div_euclid(16)),
                    0,
                    "solid {kind} at {hx} {hy}"
                );
            }
        }
    }
    println!("{} species. States {witnessed:?}", unique.len());
    assert!(
        witnessed[4] > 0
            && witnessed[5] > 0
            && witnessed[6] > 0
            && witnessed[7] > 0
            && witnessed[11] > 0
    );
}

// Cut the actual resident's supporting block. These Tiny starts cover
// both WLD1 focus and WLF1 neighbours, a grazer and a predator.
#[test]
fn a_mined_shelf_keeps_the_same_visible_resident_through_landing() {
    let mut focused = [false; 2];
    for (seed, wait, x, y, id) in [
        (1963716225, 72, 244, -20, (24, 245, -20)),
        (40303, 12, 105, 5, (26, 103, 5)),
        (-84134848, 12, -228, 7, (21, -226, 7)),
        (17, 12, -205, 5, (27, -205, 5)),
        (-11, 12, 148, -29, (27, 147, -29)),
    ] {
        let mut w = world(seed, 4);
        for _ in 0..wait {
            w.step_tick(0., false);
        }
        assert!(matches!(w.tile(x, y + 1), 1..=3));
        for _ in 0..32 {
            let r = w.work_mine(w.world_session_id, w.clock_ticks as u64 + 1000, x, y);
            if w.tile(x, y) == 0 {
                break;
            }
            assert!(r >= 0);
            w.step_tick(0., false);
        }
        assert_eq!(w.tile(x, y), 0);
        let (xx, yy, _) = gather(&w)[&id];
        assert_eq!((xx.div_euclid(16), yy.div_euclid(16)), (x, y - 1));
        let focus = w.wild_frame();
        focused[usize::from(focus[1..4] == [id.0, xx, yy])] = true;
        let stock = w.inventory;
        let mut last = yy;
        let mut beats = 0;
        for _ in 0..12 {
            w.step_tick(0., false);
            let packet = gather(&w);
            let (sx, sy, intent) = *packet
                .get(&id)
                .unwrap_or_else(|| panic!("vanished on seed {seed} at {}", w.clock_ticks));
            assert_eq!(sx, xx);
            assert_eq!(w.tile(x, sy.div_euclid(16)), 0);
            if last != sy {
                assert_eq!(w.clock_ticks % 3, 0);
                assert_eq!(sy - last, [4, 8, 4][beats]);
                assert_eq!(intent, if id.0 % 2 == 0 { 3 } else { 10 });
                beats += 1;
            }
            last = sy;
        }
        assert_eq!((beats, last), (3, yy + 16));
        assert_eq!(w.inventory, stock);
        assert_eq!(w.roots_frame(1)[7], 100);
        let save = w.encode_save();
        let again = VesperWorld::decode_save(&save, w.world_session_id + 1).unwrap();
        assert_eq!(again.encode_save(), save);
        assert_eq!(again.tile(x, y), 0);
        // A surviving grazer is still mobile. Cut an exit on the lower
        // shelf and watch the same actor walk across the opened cell.
        if id.0 % 2 == 0 {
            let door = if seed == 1963716225 { x - 1 } else { x + 1 };
            assert!(matches!(w.tile(door, y), 1..=3));
            for _ in 0..32 {
                let r = w.work_mine(w.world_session_id, w.clock_ticks as u64 + 1000, door, y);
                if w.tile(door, y) == 0 {
                    break;
                }
                assert!(r >= 0);
                w.step_tick(0., false);
            }
            assert_eq!(w.tile(door, y), 0);
            let mut prev = xx;
            let mut crossed = false;
            for _ in 0..120 {
                w.step_tick(0., false);
                let (sx, sy, _) = gather(&w)[&id];
                assert!(sx.abs_diff(prev) <= 4 && sy == last);
                prev = sx;
                if sx.div_euclid(16) == door {
                    crossed = true;
                    break;
                }
            }
            assert!(crossed, "stranded grazer {id:?}");
        }
        println!("seed {seed} cut {x},{y} resident {id:?} landed in {beats} beats");
    }
    assert_eq!(focused, [true, true]);
}

#[test]
fn a_downhill_crossing_keeps_the_feeding_frog_on_the_same_tree() {
    let mut w = world(525, 4);
    let frog = (18, 212, -4);
    let mut origin = None;
    for t in 1..=1761 {
        w.step_tick(if t < 1400 { 1. } else { -1. }, t % 44 == 0);
        if t < 1749 {
            continue;
        }
        let pose = gather(&w)[&frog];
        let before = *origin.get_or_insert(pose);
        assert!(pose.0.abs_diff(before.0) <= 8 && pose.1.abs_diff(before.1) <= 8);
        if t == 1755 {
            assert_eq!(w.trees_frame(212 - w.x.floor() as i32)[2], 0);
            assert_eq!(w.tile(212, -4), 1);
            assert_eq!(pose.2, 11);
        }
    }
}

#[test]
fn resident_bodies_remain_visible_across_multiple_field_regions() {
    for seed in [502, 507, -500] {
        let mut w = world(seed, 4);
        let mut previous = BTreeMap::<Home, Pose>::new();
        let mut regions = std::collections::BTreeSet::new();
        let mut close = 0;
        for t in 1..=2800 {
            w.step_tick(if t < 1400 { 1. } else { -1. }, t % 44 == 0);
            if t % 3 != 0 {
                continue;
            }
            regions.insert(w.field_frame()[10]);
            let now = gather(&w);
            for (id, &(x, y, intent)) in &previous {
                if id.0 < 4
                    || intent == 13
                    || x.div_euclid(16).abs_diff(w.x.floor() as i32) > 30
                    || y.div_euclid(16).abs_diff(w.y.floor() as i32) > 20
                {
                    continue;
                }
                let &(nx, ny, _) = now
                    .get(id)
                    .unwrap_or_else(|| panic!("lost {id:?} at {t} seed {seed}"));
                assert!(x.abs_diff(nx) <= 8 && y.abs_diff(ny) <= 8);
                close += 1;
            }
            previous = now;
        }
        assert!(
            regions.len() >= 3 && close > 500,
            "seed {seed} {regions:?} {close} nearby poses"
        );
    }
}

#[test]
fn roots_and_rain_keep_residents_on_their_new_floor() {
    // (seed, starting tick, cut x, cut row, resident home, first rain pulse)
    for (seed, start, x, y, id, pulse) in [
        (507, 138, -331, 7, (26, -331, 7), 0), // the tree's own supporting cell
        (507, 180, -329, 7, (26, -331, 7), 0), // a grazer away from its tree
        (513, 138, -149, -5, (27, -146, -5), 180), // a WLF1 hunter
        (520, 222, -162, 7, (27, -154, 7), 240), // a focused WLD1 hunter
    ] {
        let mut w = world(seed, 4);
        for t in 1..=start {
            w.step_tick(if t > 90 { 1. } else { 0. }, t > 90 && t % 44 == 0);
        }
        let (xx, yy, _) = gather(&w)[&id];
        assert_eq!((xx.div_euclid(16), yy.div_euclid(16)), (x, y - 1));
        assert_eq!(w.tile(x, y), 1);
        assert_eq!(w.tile(x, y + 1), 2);
        if pulse != 0 {
            // Same climate and weather, one column west, no resident.
            // Deferring one occupied cell must not stop ordinary regrowth.
            let mut empty = w.clone();
            assert_eq!(empty.tile(x - 1, y), 1);
            empty.work_mine(
                empty.world_session_id,
                empty.clock_ticks as u64 + 1000,
                x - 1,
                y,
            );
            assert_eq!(empty.tile(x - 1, y), 0);
            while empty.clock_ticks < pulse {
                empty.step_tick(0., false);
            }
            assert_eq!(empty.tile(x - 1, y), 1);
        }
        w.work_mine(w.world_session_id, w.clock_ticks as u64 + 1000, x, y);
        assert_eq!(w.tile(x, y), 0);
        assert!(gather(&w).contains_key(&id));
        let stock = w.inventory;
        let mut last = yy;
        for t in 1..=60 {
            w.step_tick(0., false);
            let (sx, sy, pose) = gather(&w)[&id];
            assert!(sy.abs_diff(last) <= 8);
            last = sy;
            assert_eq!(w.tile(sx.div_euclid(16), sy.div_euclid(16)), 0);
            if t == 9 {
                assert_eq!(sy, yy + 16);
            }
            if w.clock_ticks == pulse {
                assert!(w.weather_is_rain(x));
                assert_eq!((sx, sy, pose), (xx, yy + 16, 10));
                assert_eq!(w.tile(x, y), 0);
            }
        }
        assert_eq!(w.inventory, stock);
        assert_eq!(w.roots_frame(1)[7], 100);
        let saved = w.encode_save();
        let load = || VesperWorld::decode_save(&saved, w.world_session_id + 1).unwrap();
        let mut a = load();
        assert_eq!(a.encode_save(), saved);
        let mut b = load();
        for _ in 0..90 {
            a.step_tick(0., false);
            b.step_tick(0., false);
        }
        assert_eq!(a.encode_save(), b.encode_save());
        assert_eq!(gather(&a), gather(&b));
    }
}
