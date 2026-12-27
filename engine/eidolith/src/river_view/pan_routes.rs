// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::{genesis::Size, worldforge::watershed::UNIFIED};

fn start() -> VesperWorld {
    let key = WorldKey {
        seed: 101,
        id: [42; 16],
        size: Size::Medium,
    };
    VesperWorld::begin_continental_versioned(key, UNIFIED, 9).unwrap()
}

fn route(world: &mut VesperWorld, edits: usize) {
    // Up to 12 nearby edits, then a large offscreen excavation.
    for i in 0..edits as i32 {
        let x = if i < 12 { i * 7 - 42 } else { i / 64 + 170 };
        let y = world.surface(x) + i % 64;
        let tile = if world.tile(x, y) == 0 { 3 } else { 0 };
        assert!(world.change_tile(x, y, tile));
    }
}

// Run this test before and after changes on the same host. Time the ordinary
// scalar pan including journal composition and the complete two-plane API.
// Keep spare page 97 work out of the published frame time.
#[test]
#[ignore = "Release host comparison only. No device or CI timing threshold."]
fn sustained_pans() {
    use std::{hint::black_box, time::Instant};
    for (w, h, edits, pulses) in [
        (32, 33, 12, 3),
        (52, 54, 0, 4),
        (52, 54, 12, 4),
        (52, 54, 1024, 4),
        (78, 62, 1024, 4),
        (78, 62, 4096, 0),
    ] {
        for lit in [false, true] {
            let mut world = start();
            route(&mut world, edits);
            let mut frame = vec![0; 2 * w * h];
            let mut elapsed = Vec::with_capacity(8 * 192);
            let mut spare = Vec::with_capacity(elapsed.capacity());
            let mut checksum = 0u64;
            let top = world.surface(0) - h as i32 / 2;
            for lap in 0..9 {
                for offset in (-48i32..48).chain((-47..=48).rev()) {
                    let x = offset - w as i32 / 2;
                    let a = Instant::now();
                    let n = if lit {
                        world.sample_basin_field(x, top, w, h, &mut frame)
                    } else {
                        world.sample_field(x, top, w, h, &mut frame)
                    };
                    let ns = a.elapsed().as_nanos();
                    assert_eq!(n, w * h);
                    checksum = black_box(&frame)
                        .iter()
                        .fold(checksum, |v, &b| v.rotate_left(5) ^ u64::from(b));
                    let b = Instant::now();
                    for _ in 0..pulses {
                        if black_box(world.prepare_fringe())[2] == 0 {
                            break;
                        }
                    }
                    let bg = b.elapsed().as_nanos();
                    if lap > 0 {
                        elapsed.push(ns);
                        spare.push(bg);
                    }
                }
            }
            elapsed.sort_unstable();
            spare.sort_unstable();
            let p = |t: &[u128], k| t[t.len() * k / 100];
            let counts = world.strip_counts();
            assert_eq!(counts[4], 0);
            println!(
                "PAN {w}x{h} edits={edits} spare={pulses} lit={lit} p50={} p95={} p99={} bg50={} bg95={} hash={checksum:016x}",
                p(&elapsed,50), p(&elapsed,95), p(&elapsed,99), p(&spare,50), p(&spare,95)
            );
        }
    }
}

#[test]
fn column_jumps_match_scalar_terrain_across_shafts_and_reversals() {
    // Distant edits, a tall buried cut, overhead blocks and both edges
    // of every row. Include a journal zero, which must mask even a
    // nonzero material byte from the natural terrain.
    let mut world = start();
    let (w, h) = (52, 54);
    let mut out = [0; 52 * 54];
    for lap in 0..3 {
        if lap == 1 {
            for x in [-260, -52, -51, -26, -4, -2, 0, 2, 216] {
                for y in -200..=210 {
                    if (x + y) % 7 != 0 && x != -26 {
                        continue;
                    }
                    world.edits.insert((x, y), if y % 2 == 0 { 0 } else { 3 });
                }
            }
            // Occupy the first and last column of a repeated view with
            // cells above, within and below its upper and lower bounds.
            for x in [-50, 1] {
                for y in [-27, -26, 27, 28] {
                    world.edits.insert((x, y), 3);
                }
            }
        } else if lap == 2 {
            world.edits.clear();
        }
        for (left, top) in [
            (-52, -26),
            (-51, -26),
            (-50, -26),
            (-50, -26),
            (-52, -25),
            (-60, 57),
            (-60, 58),
        ] {
            let before = world.river_view_stats().unwrap_or_default()[7];
            assert_eq!(world.sample_field(left, top, w, h, &mut out), out.len());
            let mut edits = 0;
            for (i, &v) in out.iter().enumerate() {
                let x = left + (i % w) as i32;
                let y = top + (i / w) as i32;
                let expected = if let Some(&tile) = world.edits.get(&(x, y)) {
                    edits += 1;
                    tile
                } else {
                    let mut material = 0;
                    world.natural_classified(x, y, &mut material) | (material << 3)
                };
                assert_eq!(v, expected, "({x},{y}) at lap {lap}");
            }
            assert_eq!(world.river_view_stats().unwrap()[7], before + edits);
        }
    }
}
