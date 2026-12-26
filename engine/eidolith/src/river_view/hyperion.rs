// SPDX-License-Identifier: Apache-2.0
//! Cold, wide viewport strips only. Ordinary pans, prefetch and edits take
//! no worker lock. The window owns one lazy pool across resizes and resets.
use super::{Fringe, VesperWorld};
use crate::hyperion::HyperionExecutor;
use crate::worldforge::watershed::COSMO_RIVER;
use std::sync::{
    atomic::{AtomicBool, Ordering},
    Arc,
};

// The expensive work is rock/cave classification. An equally large sky
// rectangle is cheap. Only pay for dispatch on a substantial number of
// uncached cells below the surface cap (see the release comparison below).
const MIN_DEEP: usize = 1536;
const SIDE: usize = 96;
static CAN_START: AtomicBool = AtomicBool::new(true);

#[derive(Default)]
pub(super) enum Strips {
    #[default]
    Cold,
    Ready(HyperionExecutor),
    Scalar,
}

impl Strips {
    /// Only the existing spare WorldLane pulse may start the persistent
    /// pool. Never start workers in a required viewport request. No job
    /// or game object is retained while the executor sleeps on its condvar.
    pub(super) fn idle(&mut self, world: &VesperWorld, left: i32, top: i32, w: usize, h: usize) {
        if !matches!(self, Self::Cold)
            || w > SIDE
            || h > SIDE
            || w * h < MIN_DEEP
            || world.terrain_version() < COSMO_RIVER
        {
            return;
        }
        let deep: usize = (0..w as i32)
            .map(|dx| {
                let cap = world.surface(left + dx) + 4;
                h - cap.saturating_sub(top).clamp(0, h as i32) as usize
            })
            .sum();
        if deep < MIN_DEEP {
            return;
        }
        // Serialize startup without waiting. A failed pool construction
        // suppresses retries under thread pressure across later sessions.
        if CAN_START
            .compare_exchange(true, false, Ordering::Acquire, Ordering::Relaxed)
            .is_err()
        {
            return;
        }
        let cores = std::thread::available_parallelism().map_or(0, |n| n.get());
        *self = match Self::for_cores(cores) {
            Ok(mode) => {
                CAN_START.store(true, Ordering::Release);
                mode
            }
            Err(_) => Self::Scalar,
        };
    }

    fn for_cores(cores: usize) -> Result<Self, crate::hyperion::HyperionError> {
        if cores < 4 {
            Ok(Self::Scalar)
        } else {
            HyperionExecutor::new(2, 2).map(Self::Ready)
        }
    }

    /// Only fill addresses guaranteed to be sampled this update. The
    /// 128-square torus cannot alias inside a 96-square view plus the
    /// six-cell idle fringe. Cold work is capped at 9,216 packed offsets.
    pub(super) fn fill(
        &mut self,
        world: &VesperWorld,
        fringe: &mut Fringe,
        left: i32,
        top: i32,
        w: usize,
        h: usize,
    ) -> usize {
        let Self::Ready(pool) = self else { return 0 };
        if w > SIDE || h > SIDE || w * h < MIN_DEEP || world.terrain_version() < COSMO_RIVER {
            return 0;
        }
        let overlap = fringe.origin.map_or(0, |(x, y)| {
            w.saturating_sub(x.abs_diff(left) as usize) * h.saturating_sub(y.abs_diff(top) as usize)
        });
        if w * h - overlap < MIN_DEEP {
            return 0;
        }

        // Even then odd columns share hillsides across both workers.
        // Exclude overlap even on wholesale cache rebuilds and skip all
        // warm fringe cells (including backtracking and page 97 results).
        let mut misses = Vec::with_capacity(w * h - overlap);
        let mut deep = 0;
        let columns = 0..w as i32;
        for dx in columns.clone().step_by(2).chain(columns.skip(1).step_by(2)) {
            let x = left + dx;
            let cap = world.surface(x) + 4;
            for dy in 0..h as i32 {
                let y = top + dy;
                if fringe.origin.is_some_and(|(l, t)| {
                    (x.wrapping_sub(l) as u32) < w as u32 && (y.wrapping_sub(t) as u32) < h as u32
                }) {
                    continue;
                }
                let Some((slot, tag)) = Fringe::address(x, y) else {
                    return 0;
                };
                if !fringe.slots.get(slot).is_some_and(|v| v & !255 == tag) {
                    deep += usize::from(y >= cap);
                    misses.push(((dx << 8) | dy) as u16);
                }
            }
        }
        if deep < MIN_DEEP {
            return 0;
        }
        let Some(classify) = world.land_reader() else {
            return 0;
        };
        let cells: Arc<[u16]> = misses.into();
        let batch = pool.map_shared_deterministic(&cells, MIN_DEEP, move |_, &xy| {
            classify(left + i32::from(xy >> 8), top + i32::from(xy & 255))
        });
        let Ok(values) = batch else {
            // Never publish a partial generation. Drop drains the bounded
            // pool before the owning lane retries through the scalar path.
            *self = Self::Scalar;
            return 0;
        };
        if fringe.slots.is_empty() {
            fringe.slots.resize(128 * 128, 0);
        }
        for (&xy, value) in cells.iter().zip(values) {
            let x = left + i32::from(xy >> 8);
            let y = top + i32::from(xy & 255);
            let (slot, tag) = Fringe::address(x, y).unwrap();
            fringe.slots[slot] = tag | u32::from(value);
        }
        cells.len()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{
        genesis::Size,
        worldforge::{watershed::UNIFIED, WorldKey},
    };
    use std::time::Instant;

    fn expedition(version: u16, seed: i64, mode: Strips) -> VesperWorld {
        let key = WorldKey {
            seed,
            id: [43; 16],
            size: Size::Medium,
        };
        let w = VesperWorld::begin_continental_versioned(key, version, 19).unwrap();
        w.sample_field(-3, -3, 3, 3, &mut [0; 9]);
        install(&w, mode);
        w
    }
    fn install(world: &VesperWorld, mode: Strips) {
        world.river_view.0.lock().unwrap().as_mut().unwrap().strips = mode;
    }
    fn pool() -> Strips {
        Strips::Ready(HyperionExecutor::new(2, 2).unwrap())
    }
    fn submitted(world: &VesperWorld) -> u64 {
        let guard = world.river_view.0.lock().unwrap();
        match &guard.as_ref().unwrap().strips {
            Strips::Ready(executor) => {
                assert!(executor.is_healthy());
                assert_eq!(executor.queue_len(), 0);
                assert_eq!(executor.worker_count(), 2);
                executor.submitted_jobs()
            }
            _ => 0,
        }
    }
    fn same(a: &VesperWorld, b: &VesperWorld, x: i32, y: i32, w: usize, h: usize) {
        let mut src = vec![0; w * h];
        let mut dst = vec![255; w * h];
        assert_eq!(a.sample_field(x, y, w, h, &mut src), src.len());
        assert_eq!(b.sample_field(x, y, w, h, &mut dst), dst.len());
        assert_eq!(src, dst, "{w}x{h} at ({x},{y})");
        assert_eq!(a.river_view_stats(), b.river_view_stats());
        let src = a.prepare_fringe();
        let dst = b.prepare_fringe();
        assert_eq!(src[..3], dst[..3]);
        assert_eq!(src[8..], dst[8..]);
        assert_eq!(src[3..8], a.strip_counts());
        assert_eq!(dst[3..8], b.strip_counts());
        assert_eq!(src[3], dst[3] + dst[4]);
        assert_eq!(src[6], dst[6] + dst[7]);
        let l = a.river_view.0.lock().unwrap();
        let r = b.river_view.0.lock().unwrap();
        assert_eq!(
            l.as_ref().unwrap().fringe.slots,
            r.as_ref().unwrap().fringe.slots
        );
    }

    #[test]
    fn exact_rasters_and_telemetry_across_jump_pan_prefetch_and_edits() {
        for (version, seed) in [(COSMO_RIVER, 101), (UNIFIED, -716092311)] {
            let mut a = expedition(version, seed, Strips::Scalar);
            let mut b = expedition(version, seed, pool());
            let y = a.surface(-36) + 14;
            same(&a, &b, -36, y, 78, 62);
            assert_eq!(submitted(&b), 2);
            for x in [-36, -35, -34, -33, -35, -36] {
                same(&a, &b, x, y, 78, 62);
            }
            assert_eq!(submitted(&b), 2);
            let target = (-33, y + 28);
            let tile = if a.tile(target.0, target.1) == 0 {
                3
            } else {
                0
            };
            for world in [&mut a, &mut b] {
                world.edits.insert(target, tile);
            }
            same(&a, &b, -36, y, 78, 62);
            assert_eq!(submitted(&b), 2);
            same(&a, &b, 18, y + 1, 78, 62);
            assert_eq!(submitted(&b), 4);
            same(&a, &b, 312, y + 24, 78, 62);
            assert_eq!(submitted(&b), 6);
            same(&a, &b, -8, y, 38, 32);
            same(&a, &b, -8, y, 110, 58);
            assert_eq!(submitted(&b), 6);
            for world in [&mut a, &mut b] {
                world.world_session_id += 1;
            }
            same(&a, &b, -36, y, 78, 62);
            assert_eq!(submitted(&b), 8);
            same(&a, &b, -5, y, 78, 62);
            assert_eq!(submitted(&b), 10);
            assert_eq!(b.strip_counts()[4], 1);
            assert_eq!(a.encode_save(), b.encode_save());
            assert!(b.clone().river_view_stats().is_none());
        }
    }

    #[test]
    fn cancellation_drains_and_falls_back_without_publishing_partial_tiles() {
        let a = expedition(UNIFIED, 142, Strips::Scalar);
        let stop = HyperionExecutor::new(2, 2).unwrap();
        stop.cancel_pending();
        let b = expedition(UNIFIED, 142, Strips::Ready(stop));
        same(&a, &b, -40, 40, 78, 62);
        assert!(matches!(
            b.river_view.0.lock().unwrap().as_ref().unwrap().strips,
            Strips::Scalar
        ));
        same(&a, &b, 64, -48, 78, 62);
        assert_eq!(a.encode_save(), b.encode_save());
    }

    #[test]
    fn cold_small_window_and_warm_cache_do_not_spawn() {
        let w = expedition(UNIFIED, 142, Strips::Cold);
        w.sample_field(0, 0, 40, 32, &mut [0; 1280]);
        w.prepare_fringe();
        assert!(matches!(
            w.river_view.0.lock().unwrap().as_ref().unwrap().strips,
            Strips::Cold
        ));
        w.sample_field(-40, -200, 78, 62, &mut [0; 4836]);
        w.prepare_fringe();
        assert!(matches!(
            w.river_view.0.lock().unwrap().as_ref().unwrap().strips,
            Strips::Cold
        ));
        let mut fringe = Fringe::default();
        for y in 0..62 {
            for x in 0..78 {
                fringe.sample(&w, x, y, true);
            }
        }
        let mut lane = pool();
        assert_eq!(lane.fill(&w, &mut fringe, 0, 0, 78, 62), 0);
        w.sample_field(-40, 80, 78, 62, &mut [0; 4836]);
        assert!(matches!(
            w.river_view.0.lock().unwrap().as_ref().unwrap().strips,
            Strips::Cold
        ));
        w.prepare_fringe();
        assert_eq!(submitted(&w), 0);
        w.sample_field(120, 80, 78, 62, &mut [0; 4836]);
        if matches!(
            w.river_view.0.lock().unwrap().as_ref().unwrap().strips,
            Strips::Ready(_)
        ) {
            assert_eq!(submitted(&w), 2);
        }
    }

    #[test]
    fn core_budgets_preserve_tiles_saves_and_scheduler_totals() {
        for cores in [0, 1, 2, 3, 4, 8, 16] {
            let a = expedition(UNIFIED, 142, Strips::Scalar);
            let b = expedition(UNIFIED, 142, Strips::for_cores(cores).unwrap());
            same(&a, &b, -40, 40, 78, 62);
            same(&a, &b, -39, 40, 78, 62);
            let pooled = i32::from(cores >= 4);
            assert_eq!(b.strip_counts(), [2 - pooled, pooled, pooled, 1, 0]);
            assert_eq!(a.encode_save(), b.encode_save());
        }
    }

    #[test]
    fn ordinary_mining_and_zoom_report_only_completed_lit_views() {
        use crate::vesper_world::{MINE_MINED, MINE_WORKING};
        let key = WorldKey {
            seed: 101,
            id: [73; 16],
            size: Size::Tiny,
        };
        let mut world = VesperWorld::begin_forged(key, 19, Default::default()).unwrap();
        assert_eq!(world.strip_counts(), [0; 5]);
        // MainActivity.refreshArea at 1482x1536, density 2.0. Use the
        // production two-plane route and the centered camera, without warps.
        let view = |w: &VesperWorld, zoom: f32| {
            let width = (1482.0 / (40.0 * zoom)).ceil() as usize + 4;
            let height = (1536.0 / (40.0 * zoom)).ceil() as usize + 4;
            let left = w.x.floor() as i32 - width as i32 / 2;
            let top = w.y.floor() as i32 - height as i32 / 2;
            let mut frame = vec![0; 2 * width * height];
            let mut serial = vec![0; frame.len()];
            let cold = w.clone();
            assert_eq!(
                cold.sample_lit_field(left, top, width, height, &mut serial),
                width * height
            );
            assert_eq!(
                w.sample_lit_field(left, top, width, height, &mut frame),
                width * height
            );
            assert_eq!(frame, serial);
            assert_eq!(w.roots_frame(97)[3..8], w.strip_counts());
        };
        let settle = |w: &mut VesperWorld| {
            for _ in 0..120 {
                w.step_tick(0.0, false);
                if w.grounded_last_tick {
                    return;
                }
            }
            panic!("No stable footing");
        };
        settle(&mut world);
        view(&world, 1.35);
        view(&world, 0.78);
        assert_eq!(world.strip_counts(), [2, 0, 0, 0, 0]);
        let mut event = 0;
        for _ in 0..12 {
            let x = world.x.floor() as i32;
            let y = (world.y + 0.72).round() as i32;
            for _ in 0..360 {
                world.step_tick(0.0, false);
                event += 1;
                match world.work_mine(19, event, x, y) {
                    MINE_MINED => break,
                    MINE_WORKING => continue,
                    code => panic!("Cut at {x},{y} failed: {code}"),
                }
            }
            assert_eq!(world.tile(x, y), 0);
            settle(&mut world);
            view(&world, 0.78);
        }
        let cpus = std::thread::available_parallelism().map_or(0, |n| n.get());
        let primed = i32::from(cpus >= 4);
        assert_eq!(world.strip_counts(), [2, 0, primed, 12, 0]);
        let save = world.encode_save();
        view(&world, 0.8);
        view(&world, 0.8);
        assert_eq!(world.strip_counts(), [3 - primed, primed, primed, 12, 0]);
        {
            let _busy = world.river_view.0.lock().unwrap();
            assert_eq!(world.strip_counts(), [0; 5]);
        }
        assert_eq!(world.encode_save(), save);
        let restored = VesperWorld::decode_save(&save, 20).unwrap();
        assert_eq!(restored.strip_counts(), [0; 5]);
        eprintln!(
            "seed=101 live CPUs={cpus} strip_counts={:?}",
            world.strip_counts()
        );
    }

    #[test]
    #[ignore = "Release-mode host comparison. No phone performance is inferred."]
    fn compare_cold_warm_and_scalar_strips() {
        for &(width, height, underground) in &[
            (40, 40, false),
            (55, 54, false),
            (78, 62, false),
            (40, 40, true),
            (48, 46, true),
            (55, 54, true),
            (60, 62, true),
            (74, 44, true),
            (78, 62, true),
            (96, 96, true),
        ] {
            let mut serial = expedition(UNIFIED, 101, Strips::Scalar);
            let mut warm = expedition(UNIFIED, 101, pool());
            let mut cold = expedition(UNIFIED, 101, Strips::Cold);
            let mut times = [vec![], vec![], vec![]];
            let mut frames = [vec![], vec![], vec![]];
            for frame in &mut frames {
                frame.resize(width * height, 0);
            }
            for i in 0..100 {
                let x = 13 * i - 860;
                let y = serial.surface(x) - height as i32 / 2
                    + if underground { height as i32 } else { 0 };
                let worlds = [&mut serial, &mut warm, &mut cold];
                for n in 0..3 {
                    let j = (n + i as usize) % 3;
                    let world = &mut *worlds[j];
                    world.world_session_id += 1;
                    let start = Instant::now();
                    world.sample_field(x, y, width, height, &mut frames[j]);
                    times[j].push(start.elapsed().as_micros());
                }
                assert_eq!(frames[0], frames[1]);
                assert_eq!(frames[0], frames[2]);
            }
            assert_eq!(submitted(&cold), 0);
            for t in &mut times {
                t.sort_unstable();
            }
            println!(
                "{width}x{height} underground={underground} host p50/p95 us scalar {}/{} warm {}/{} cold {}/{} batches warm/cold {}/{}",
                times[0][49],times[0][94],times[1][49],times[1][94],times[2][49],times[2][94],
                submitted(&warm)/2,submitted(&cold)/2
            );
        }
    }
}
