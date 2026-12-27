// SPDX-License-Identifier: Apache-2.0
//! Both routes begin empty and use the public control and observation paths.
use super::*;

fn deer(g: &EidolithRuntime, home: i32) -> [i32; 9] {
    for page in 1..5 {
        for pose in g.vesper().wildlife_page(page)[1..].chunks_exact(9) {
            if pose[0] == 26 && pose[7..] == [home, 7] && pose[5] & 0x10000 == 0 {
                return pose.try_into().unwrap();
            }
        }
    }
    panic!("missing banner deer from {home}");
}

#[test]
fn restored_terrace_draws_a_real_rain_guest_only_along_a_clear_approach() {
    for change in [None, Some((-102, 7)), Some((-104, 3))] {
        let mut g = EidolithRuntime::new(Default::default()).unwrap();
        let sid = g.vesper_decode(&start(469).encode_save()).unwrap();
        gather(&mut g, sid);
        clear(&mut g, sid, -99);
        walk(&mut g, -102);
        wait(&mut g, 30);
        build(&mut g, sid, -99, -102, 7, 1);
        // Matched controls remove a panel or block only the route to the door.
        if let Some((col, op)) = change {
            set(&mut g, sid, col, 6, op);
        }
        walk(&mut g, -96);
        reopen(&mut g);
        assert!(g.vesper().weather_is_rain(-103));
        let status = if change == Some((-102, 7)) { 1 } else { 2 };
        assert_eq!(row(&g, -99)[7], status);
        wait(&mut g, 12);
        let start = deer(&g, -106);
        assert_eq!(start[1].div_euclid(16), -107);
        wait(&mut g, 60);
        let midway = deer(&g, -106);
        wait(&mut g, 108);
        let end = deer(&g, -106);
        if change.is_none() {
            assert!(start[1] < midway[1] && midway[1] < end[1]);
            assert_eq!(&midway[4..6], [7, 0]);
            assert_eq!(&end[1..3], [-103 * 16 + 8, 6 * 16 + 8]);
            assert_eq!(&end[4..6], [7, 1]);
        } else {
            // The same deer keeps its earlier tree shelter, outside the house.
            assert_eq!(start[1], midway[1]);
            assert_eq!(midway[1], end[1]);
        }
    }
}

#[test]
fn a_settled_guest_can_meet_a_second_parent_but_never_spends_moss_without_consent() {
    for interrupt in [false, true] {
        let mut g = EidolithRuntime::new(Default::default()).unwrap();
        let sid = g.vesper_decode(&start(969).encode_save()).unwrap();
        wait(&mut g, 28);
        for x in [-25, -26] {
            wait(&mut g, 1);
            let event = g.vesper().clock_ticks as u64;
            assert_eq!(g.vesper_work_mine(sid, event, x, 6), MINE_MINED);
        }
        collect_materials(&mut g, sid);
        clear(&mut g, sid, -87);
        walk(&mut g, -90);
        wait(&mut g, 30);
        build(&mut g, sid, -87, -90, 7, 1);
        walk(&mut g, -84);
        wait(&mut g, 270);
        walk(&mut g, -98);
        wait(&mut g, 75);
        assert_eq!(g.vesper().clock_ticks, 1661);
        assert!(g.vesper().weather_is_rain(-91));
        assert_eq!(&deer(&g, -87)[4..6], [7, 0]);
        assert_eq!(&g.vesper().roots_frame(106)[2..6], [2, 0, 2, 2]);
        wait(&mut g, 1);
        let guest = deer(&g, -87);
        let other = deer(&g, -94);
        assert_eq!(guest[1], -91 * 16 + 8);
        assert_eq!(&guest[4..6], [7, 1]);
        assert_eq!(other[1], -105 * 16 + 8);
        assert_eq!(&other[4..6], [11, 1]);
        let p = g.vesper().roots_frame(106);
        assert_eq!(&p[2..7], [4, 273, 2, 2, 26]);
        assert_eq!(&p[10..16], [-99, 7, -94, 7, -87, 7]);
        if interrupt {
            // No tick advances. Invalidate the offer by dividing the ledge.
            set(&mut g, sid, -94, 6, 3);
            assert_eq!(g.vesper().roots_frame(106)[3], 0);
            assert!(!g.road_use(sid, p[1] as u32, 273, 0));
            assert_eq!(g.vesper().roots_frame(106)[4], 2);
            continue;
        }
        assert!(g.road_use(sid, p[1] as u32, 273, 0));
        assert!(!g.road_use(sid, p[1] as u32, 273, 0));
        let born = g.vesper().roots_frame(106);
        assert_eq!(born[2], 5);
        assert_eq!(&born[16..19], [-99 * 16 + 8, 6 * 16 + 8, 0]);
        reopen(&mut g);
        let saved = g.vesper().roots_frame(106);
        assert_eq!(&saved[2..7], [6, 0, 0, 2, 26]);
        assert_eq!(&saved[7..10], [3, 1, 2]);
        assert_eq!(&saved[10..16], &p[10..16]);
        assert_eq!(row(&g, -87)[7], 2);
        wait(&mut g, 30);
        let active = g.vesper().roots_frame(106);
        assert_eq!(active[2], 5);
        assert_eq!(&active[6..16], &born[6..16]);
        assert_eq!(active[18], 30);
    }
}
