// SPDX-License-Identifier: Apache-2.0
//! Follow the shipped C4 walk up to the Tempest Scribe's sky altar.
//! No warps, grants, damage hooks or replacements for world movement.
use super::*;

#[path = "cross_step.rs"]
mod cross_step;

fn toward(w: &mut VesperWorld, x: i32) {
    let dx = f64::from(x) + 0.5 - w.x;
    w.step_tick(if dx.abs() > 0.11 { dx.signum() } else { 0. }, false);
}

fn next_warning(w: &mut VesperWorld, home: i32) -> [i32; 28] {
    for _ in 0..600 {
        toward(w, home);
        let p = w.wild_frame();
        if p[14] == 1 {
            assert_eq!(p[17], home);
            assert_eq!(p[15], p[6]);
            assert!(p[15] >= 80);
            return p;
        }
    }
    panic!("No sky warning");
}

fn land(w: &mut VesperWorld, target: i32, guard: bool, hit: bool) {
    let p = w.wild_frame();
    if guard {
        assert!(wild(w, if p[19] % 2 == 1 { 86 } else { 87 }));
    }
    for remaining in (1..=p[15]).rev() {
        let q = w.wild_frame();
        assert_eq!(q[15], remaining);
        assert_eq!(q[16], p[16]);
        assert_eq!((q[6], q[7], &q[17..21]), (p[6], p[7], &p[17..21]));
        toward(w, target);
    }
    assert_eq!(w.x.floor() as i32, target);
    let after = w.wild_frame();
    assert_eq!(after[14], 3);
    assert_eq!(after[16], p[16] - i32::from(hit));
}

fn finish(w: &mut VesperWorld) {
    for _ in 0..3200 {
        let p = w.wild_frame();
        match p[14] {
            1 => assert!(wild(w, if p[19] % 2 == 1 { 86 } else { 87 })),
            3 if p[8] == 88 => assert!(wild(w, 88)),
            4 => {
                assert!(wild(w, 89));
                assert!(!w.wild_use(w.world_session_id, p[10] as u32, 89));
                reopen(w);
                assert_ne!(w.wild_frame()[12] & (1 << 3), 0);
                return;
            }
            5 => panic!("Lost after reading the flank"),
            _ => {}
        }
        wait(w, 1);
    }
    panic!("Could not claim after a reaction")
}

#[test]
fn repeated_exits_warn_once_then_forget_and_reopen_cleanly() {
    let key = WorldKey {
        seed: 1963716225,
        size: Size::Tiny,
        id: [82; 16],
    };
    let mut altar = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
    wait(&mut altar, 56);
    route(&mut altar, 82, false, ROUTE.split_once("duel 4").unwrap().0);
    assert_eq!(altar.wild_frame()[11], 4);
    assert!(wild(&mut altar, 85));
    let home = altar.wild_frame()[21];
    for side in [-1, 1] {
        let mut w = altar.clone();
        let lane = home + side * 4;
        for _ in 0..2 {
            let p = next_warning(&mut w, home);
            assert_eq!(p[7], 0);
            land(&mut w, lane, false, false);
        }
        let p = next_warning(&mut w, home);
        assert_eq!(p[7], 4 * side);
        eprintln!(
            "Scribe: side={side} center={home} radius={} flank={} warning_ticks={}",
            p[20], p[7], p[6]
        );
        land(&mut w.clone(), lane, false, true);
        land(&mut w.clone(), lane, true, false);
        land(&mut w.clone(), home - 4 * side, false, false);
        let mut cold = w.clone();
        let stock = cold.inventory;
        reopen(&mut cold);
        assert_eq!(cold.inventory, stock);
        assert_eq!(cold.wild_frame()[14], 0);
        assert!(!cold.wild_use(cold.world_session_id, p[10] as u32, 88));
        assert!(wild(&mut cold, 85));
        assert_eq!(next_warning(&mut cold, home)[7], 0);
        land(&mut w, home + side * (p[20] + 1), false, false);
        assert_eq!(next_warning(&mut w, home)[7], 0);
        finish(&mut w);

        // Even two long retreats never move the mark to the arena edge.
        let mut far = altar.clone();
        for _ in 0..2 {
            next_warning(&mut far, home);
            land(&mut far, home + side * 8, false, false);
        }
        let p = next_warning(&mut far, home);
        assert_eq!(p[7], side * (p[20] + 3));

        let mut mixed = altar.clone();
        for guarded in [false, true] {
            next_warning(&mut mixed, home);
            land(&mut mixed, lane, guarded, false);
        }
        assert_eq!(next_warning(&mut mixed, home)[7], 0);
    }
    // A left then right exit never adds a warning in the first band.
    for side in [-1, 1] {
        next_warning(&mut altar, home);
        land(&mut altar, home + side * 4, false, false);
    }
    assert_eq!(next_warning(&mut altar, home)[7], 0);
}
