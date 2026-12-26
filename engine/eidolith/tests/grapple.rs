// SPDX-License-Identifier: Apache-2.0
use eidolith::{
    genesis::Size,
    runtime::EidolithRuntime,
    vesper_world::*,
    worldforge::{world_plan::ReservationKind, WorldKey},
};

fn page(dx: i32, dy: i32) -> i32 {
    0x484b_0000 | ((dx & 255) << 8) | (dy & 255)
}

fn mine(rt: &mut EidolithRuntime, sid: u64, x: i32, y: i32) {
    for _ in 0..160 {
        let tick = rt.vesper_step_tick(0., false).3;
        match rt.vesper_work_mine(sid, tick as u64, x, y) {
            MINE_MINED => return,
            MINE_WORKING => (),
            code => panic!("mining {x},{y} failed {code}"),
        }
    }
    panic!("did not finish mining");
}

#[test]
fn player_dug_shaft_uses_the_same_hook_for_preview_latch_and_removal() {
    for seed in [40101, 40202, 40303] {
        let key = WorldKey {
            seed,
            size: Size::Tiny,
            id: [6; 16],
        };
        let fresh = VesperWorld::begin_continental_versioned(key, 2, 1).unwrap();
        let plan = fresh.world_plan().unwrap();
        let x = plan
            .reservation(ReservationKind::EarlyDiscovery)
            .unwrap()
            .anchor_x;
        let y = plan.spawn_y - plan.y_offset;
        let mut rt = EidolithRuntime::new(Default::default()).unwrap();
        let sid = rt.vesper_decode(&fresh.encode_save()).unwrap();
        for _ in 0..600 {
            let dx = f64::from(x) + 0.5 - rt.vesper().x;
            if dx.abs() < 0.05 && rt.vesper().is_grounded() {
                break;
            }
            rt.vesper_step_tick((dx / 0.11).clamp(-1., 1.), false);
        }
        for row in y..=y + 5 {
            mine(&mut rt, sid, x, row);
            for _ in 0..180 {
                rt.vesper_step_tick(0., false);
                if rt.vesper().is_grounded() {
                    break;
                }
            }
        }
        // Open sky above the shaft is not a valid anchor.
        let up = page(0, -100);
        assert_eq!(rt.presentation_page(up), [0; 28]);
        let event = rt.vesper_step_tick(0., false).3 as u64;
        assert_eq!(
            rt.vesper_place(sid, event, x, y + 2, TILE_EARTH),
            PLACE_READY
        );
        let previous = rt.vesper_encode();
        let revision = rt.vesper().wild_frame()[10] as u32;
        assert_eq!(&rt.presentation_page(up)[..3], &[up, x, y + 2]);
        for (dx, dy) in [(0, 0), (0, 100), (101, -100), (-101, -100), (0, -101)] {
            assert_eq!(rt.presentation_page(page(dx, dy)), [0; 28]);
        }
        // Rays grazing the shaft walls must accept or reject in lockstep.
        let mut accepted = 0;
        for dx in (-100..=100).step_by(5) {
            let query = page(dx, -100);
            let preview = rt.presentation_page(query);
            let aim = (dx << 16) | (-100 & 65535);
            assert_eq!(rt.road_use(sid, revision, 259, aim), preview[0] == query);
            if preview[0] == query {
                accepted += 1;
                assert_eq!(&rt.presentation_page(96)[21..23], &preview[1..3]);
                assert_eq!(rt.presentation_page(query), [0; 28]);
                assert!(rt.road_use(sid, revision, 259, aim));
            }
        }
        assert!(accepted > 0 && accepted < 41);
        assert_eq!(rt.vesper_encode(), previous);
        assert!(!rt.road_use(sid + 1, revision, 259, -100 & 65535));
        assert!(rt.road_use(sid, revision, 259, -100 & 65535));
        rt.vesper_step_tick(0., false);
        assert_eq!(rt.presentation_page(96)[20], 1);
        let start = rt.presentation_page(99);
        assert_eq!(&start[..3], &[0x43524431, x, y + 2]);
        let on_floor = rt.vesper().y;
        let before = rt.vesper_encode();
        assert_eq!(start, rt.presentation_page(99));
        assert_eq!(rt.vesper_encode(), before);
        rt.vesper_step_tick(0., true);
        rt.vesper_step_tick(0., false);
        rt.vesper_step_tick(0., true);
        let wound = rt.presentation_page(99);
        assert_eq!(wound[0], start[0]);
        assert!(
            wound[4] < start[4] && wound[3] >= wound[4],
            "{start:?} {wound:?}"
        );
        for _ in 0..90 {
            rt.vesper_step_tick(0., false);
            let frame = rt.presentation_page(99);
            assert_eq!(
                frame[0],
                start[0],
                "seed {seed} pose {},{}",
                rt.vesper().x,
                rt.vesper().y
            );
            assert!(frame[6..].iter().all(|q| q.abs() < 13 * 1024));
        }
        assert!(
            rt.vesper().y < on_floor - 0.36,
            "winch failed to lift {} at {}",
            seed,
            rt.vesper().y
        );
        let wound_length = rt.presentation_page(99)[3];
        for _ in 0..10 {
            let tick = rt.vesper().clock_ticks as u32;
            assert!(rt.road_use(sid, tick, 264, 1));
            rt.vesper_step_tick(0., false);
        }
        assert!(rt.presentation_page(99)[3] > wound_length + 700);
        assert!(rt.road_use(sid, rt.vesper().wild_frame()[10] as u32, 259, 0));
        assert_eq!(rt.presentation_page(99), [0; 28]);
        for _ in 0..90 {
            rt.vesper_step_tick(0., false);
        }
        let revision = rt.vesper().wild_frame()[10] as u32;
        assert!(rt.road_use(sid, revision, 259, -100 & 65535));
        rt.vesper_step_tick(0., false);
        assert_ne!(rt.presentation_page(99)[0], 0);
        let mut other = EidolithRuntime::new(Default::default()).unwrap();
        other.vesper_decode(&rt.vesper_encode()).unwrap();
        assert_eq!(other.presentation_page(99), [0; 28]);
        mine(&mut rt, sid, x, y + 2);
        rt.vesper_step_tick(0., false);
        assert_eq!(rt.presentation_page(99), [0; 28]);
        assert_eq!(rt.presentation_page(96)[20], 0);
        assert_eq!(rt.presentation_page(up), [0; 28]);
    }
}

#[test]
fn down_is_scoped_to_one_tick_and_never_opens_solid_floor() {
    for seed in [40101, 40202, 40303] {
        let key = WorldKey {
            seed,
            size: Size::Tiny,
            id: [9; 16],
        };
        let w = VesperWorld::begin_continental_versioned(key, 2, 1).unwrap();
        let mut rt = EidolithRuntime::new(Default::default()).unwrap();
        let sid = rt.vesper_decode(&w.encode_save()).unwrap();
        for _ in 0..45 {
            rt.vesper_step_tick(0., false);
        }
        assert!(rt.vesper().is_grounded());
        let foot = rt.vesper().y;
        let t = rt.vesper().clock_ticks as u32;
        assert!(!rt.road_use(sid + 1, t, 264, 1));
        assert!(!rt.road_use(sid, t - 1, 264, 1));
        assert!(!rt.road_use(sid, t, 264, -1));
        let old = rt.vesper_encode();
        assert!(rt.road_use(sid, t, 264, 1));
        assert!(!rt.road_use(sid, t, 264, 1));
        assert_eq!(old, rt.vesper_encode());
        rt.vesper_step_tick(0., false);
        assert_eq!(rt.presentation_page(96)[16], 2);
        for i in 1..90 {
            assert!(rt.road_use(sid, t + i, 264, 1));
            rt.vesper_step_tick(0., false);
        }
        assert!((rt.vesper().y - foot).abs() < 0.03);
        rt.vesper_step_tick(0., false);
        assert_eq!(rt.presentation_page(96)[16], 0);
        assert!(rt.road_use(sid, t + 91, 264, 1));
        rt.vesper_step_tick(0., true);
        assert!(rt.vesper().y < foot - 0.20);
        assert_eq!(rt.presentation_page(96)[16], 0);
        let mut coast = rt.vesper().clone();
        for i in 92..104 {
            coast.step_tick(0., false);
            assert!(rt.road_use(sid, t + i, 264, 1));
            rt.vesper_step_tick(0., false);
        }
        assert!(rt.vesper().y > coast.y + 0.6);
        for _ in 0..90 {
            rt.vesper_step_tick(0., false);
        }
        assert!((rt.vesper().y - foot).abs() < 0.03);
    }
}
