// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::runtime::EidolithRuntime;

fn trip(ticks: i32) -> EidolithRuntime {
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let w = world(142, Size::Tiny, Blight::Nullbloom);
    g.vesper_decode(&w.encode_save()).unwrap();
    wait(g.vesper_mut(), 30);
    walk(g.vesper_mut(), 41);
    wait(g.vesper_mut(), ticks);
    let w = g.vesper();
    assert_eq!(w.foot(), (41, 2));
    assert_eq!(w.clock_ticks, 130 + i64::from(ticks));
    assert_eq!(w.inventory, [0; 6]);
    assert_eq!(w.wild.tools, 0);
    assert_eq!(w.roots.hearth.hp, 100);
    assert_eq!(&w.blight_page()[..6], &[0x4352_4231, 1, 0, 1, 41, 2]);
    g
}

// Two ordinary walks from the same birth. No grants, summon, constructed
// floor or scripted hit. Only the time spent waiting for nectar differs.
#[test]
fn one_silk_catch_spends_the_bloom_but_preserves_the_stone() {
    for (age, opening, spent, life) in [(540, 10, 11, 98), (1000, 15, 1, 100)] {
        let mut g = trip(age);
        let w = g.vesper();
        assert_eq!(w.blight_page()[6], opening);
        assert!(g.road_use(
            w.world_session_id,
            w.wild_frame()[10] as u32,
            258,
            65536 - 100
        ));
        let mut f = [0; 640];
        for tick in 1..=212 {
            g.vesper_step_tick(0., false);
            let w = g.vesper();
            let n = w.read_leviathan_frame(&mut f);
            assert_eq!(f[n - 4] & 65535, 27);
            match tick {
                35 | 64 => {
                    assert_eq!(f[1], 1);
                    assert_eq!(f[8] >> 16 & 255, 1);
                    assert_eq!(w.roots.hearth.hp, 100);
                }
                65 => {
                    assert_eq!(f[1], 0);
                    assert_eq!(w.blight_page()[6], spent);
                    assert_eq!(w.roots.hearth.hp, life);
                    assert_eq!(w.tile(41, 2), crate::vesper_world::TILE_STONE);
                    assert_eq!(w.inventory, [0; 6]);
                    assert_eq!(w.roots_frame(5)[9], 0);
                    assert_eq!(w.wild.action.ward, 0);
                }
                211 => assert_eq!(w.roots.hearth.hp, life),
                212 => assert_eq!(w.roots.hearth.hp, life - 2),
                _ => (),
            }
        }
    }
}

#[test]
fn the_perch_is_local_renewable_and_cannot_double_pay() {
    let mut g = trip(1000);
    let w = g.vesper_mut();
    let mut away = w.clone();
    walk(&mut away, 42);
    assert!(!away.shuttle_catch());
    let mut mined = w.clone();
    dig(&mut mined, 41, 2);
    assert!(!mined.shuttle_catch());
    assert!(mined.wild.action.ward > 0);
    let mut protected = w.clone();
    protected.wild.action.ward = 6;
    assert!(!protected.shuttle_catch());
    assert_eq!(protected.blight_page()[6], 15);
    assert!(w.shuttle_catch());
    assert!(!w.shuttle_catch());
    assert!(w.ripe_cap(41, 2).is_none());
    let mut bare = w.clone();
    dig(&mut bare, 41, 2);
    assert_eq!(bare.wild.action.ward, 0);
    assert_eq!(bare.inventory[3], 1);
    wait(w, 900);
    assert_eq!(w.blight_page()[6], 15);
    reopen(w);
    assert!(!w.shuttle_catch());
    assert_eq!(w.blight_page(), [0; 28]);
    assert_eq!(w.tile(41, 2), crate::vesper_world::TILE_STONE);
}
