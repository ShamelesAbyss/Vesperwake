//! Real fixed ticks, held drilling and context requests only. No position or stock grants.
use eidolith::{vesper_world::*, water_road::Verb::*};
fn capture(w: &VesperWorld, name: &str) {
    let Some(root) = std::env::var_os("VESPER_ROAD_CAPTURE") else {
        return;
    };
    let path = std::path::PathBuf::from(root).join(name);
    let mut tiles = [0u8; 4096];
    assert_eq!(
        w.sample_viewport(
            if name == "spire" || name.starts_with("west") {
                w.x.floor() as i32 - 32
            } else {
                -32
            },
            -22,
            64,
            64,
            &mut tiles
        ),
        4096
    );
    std::fs::write(path.with_extension("tiles"), tiles).unwrap();
    std::fs::write(path.with_extension("vspr"), w.encode_save()).unwrap();
    let packet: Vec<u8> = w
        .road_frame()
        .iter()
        .flat_map(|x| x.to_le_bytes())
        .collect();
    std::fs::write(path.with_extension("road"), packet).unwrap();
}
fn walk(w: &mut VesperWorld, to: i32) {
    for _ in 0..150 {
        let dx = to as f64 + 0.5 - w.x;
        if dx.abs() < 0.07 && w.is_grounded() {
            return;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), false);
    }
    panic!("stuck walking to {to} at {} {}", w.x, w.y)
}
fn use_at(w: &mut VesperWorld, x: i32, action: eidolith::water_road::Verb, rune: i32) {
    walk(w, x);
    let a = w.road_frame();
    assert_eq!(w.road_verb(), action, "{a:?} x={x}");
    let sid = w.world_session_id;
    assert!(!w.road_use(sid + 1, a[1] as u32, a[0], rune));
    assert!(w.road_use(sid, a[1] as u32, a[0], rune));
    assert!(!w.road_use(sid, a[1] as u32, a[0], rune));
    let b = w.road_frame();
    println!(
        "tick {} x={x} {action:?} {rune} pack {:?} -> {:?} hp {} phase {} vigor {} revision {}",
        w.clock_ticks,
        &a[2..4],
        &b[2..4],
        if b[10] > 0 { b[9] } else { 0 },
        b[10],
        b[5],
        b[1]
    );
    w.step_tick(0., false);
}
fn reopen(w: &VesperWorld) -> VesperWorld {
    let bytes = w.encode_save();
    let opened = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(bytes, opened.encode_save());
    println!(
        "reopen tick {} edits {} stock {:?} road {:?}",
        opened.clock_ticks,
        opened.edit_count(),
        opened.inventory,
        &opened.road_frame()[..6]
    );
    opened
}
fn trek(w: &mut VesperWorld, to: i32) {
    for i in 0..2400 {
        let delta = to as f64 + 0.5 - w.x;
        if delta.abs() < 0.07 && w.is_grounded() {
            return;
        }
        // Deliberate jumps over ledges and the open flume, no direct pose changes.
        let jump = delta.abs() > 2. && w.is_grounded() && i % 2 == 0;
        w.step_tick((delta / 0.11).clamp(-1., 1.), jump);
    }
    panic!("trek to {to} stopped at {},{}", w.x, w.y)
}
fn crown() -> VesperWorld {
    let mut w = VesperWorld::begin(8, 1);
    assert_eq!(w.encode_save()[7], 3);
    walk(&mut w, 3);
    assert_eq!(w.road_frame()[2..4], [0, 0]);
    use_at(&mut w, 0, Cut, 0);
    w = reopen(&w);
    assert_eq!(w.road_verb(), Regrowing);
    for (x, a) in [
        (1, Pry),
        (2, Extract),
        (3, Track),
        (5, Salvage),
        (-1, Bind),
        (-1, Build),
        (3, Decoy),
    ] {
        use_at(&mut w, x, a, 0);
    }
    walk(&mut w, 4);
    for y in 10..=11 {
        for _ in 0..80 {
            w.step_tick(0., false);
            if w.work_mine(w.world_session_id, w.clock_ticks as u64, 4, y) == MINE_MINED {
                break;
            }
        }
        assert_eq!(w.tile(4, y), TILE_AIR);
        println!(
            "drill 4,{y} tick {} epoch {} stock {:?}",
            w.clock_ticks, w.terrain_epoch, w.inventory
        );
    }
    for rune in [2, 1, 2, 1] {
        walk(&mut w, 4);
        if rune == 2 {
            capture(&w, "vault");
        }
        use_at(&mut w, 4, Rune, rune);
    }
    w = reopen(&w);
    w.step_tick(0., true);
    for _ in 0..11 {
        w.step_tick(0., false);
    }
    use_at(&mut w, -1, Weave, 0);
    assert!(!w.road_use(
        w.world_session_id,
        w.road_frame()[1] as u32,
        Summon as i32,
        0
    ));
    walk(&mut w, 3);
    w.step_tick(1., true);
    for _ in 0..30 {
        w.step_tick(1., false)
    }
    walk(&mut w, 6);
    w
}
#[test]
fn harvest_to_mill() {
    let mut w = crown();
    use_at(&mut w, 6, Summon, 0);
    let mut phases = 0;
    let mut timing = 0;
    for _ in 0..600 {
        let f = w.road_frame();
        if f[10] == 1 && f[9] == 180 {
            if f[16] == 2 {
                capture(&w, "impact");
            } else if f[0] == 11 {
                capture(&w, "warning");
            } else if f[0] == 12 {
                capture(&w, "opening");
            }
        }
        if f[0] == 43 && f[11] == 20 {
            capture(&w, "thorn");
        }
        if f[10] == 3 && f[0] == 12 {
            capture(&w, "heart");
        }
        if f[0] == 13 {
            capture(&w, "claim");
        }
        phases |= 1 << w.road_frame()[10];
        match w.road_verb() {
            Guard | Leap if f[11] > 18 => w.step_tick(0., false),
            Strike if timing < 8 => {
                timing += 1;
                w.step_tick(0., false);
            }
            Strike => {
                timing = 0;
                use_at(&mut w, 6, Strike, 0);
            }
            a @ (Guard | Leap) => use_at(&mut w, 6, a, 0),
            Claim => break,
            _ => w.step_tick(0., false),
        }
    }
    assert_eq!(phases, 14);
    assert_eq!(w.road_frame()[5], 36);
    let before = reopen(&w);
    assert_eq!(before.road_verb(), Summon);
    use_at(&mut w, 6, Claim, 0);
    w = reopen(&w);
    assert_eq!(w.road_frame()[2] & 384, 256);
    w.step_tick(-1., true);
    for _ in 0..30 {
        w.step_tick(-1., false)
    }
    use_at(&mut w, -1, Restore, 0);
    let mut restored = reopen(&w);
    assert_eq!(restored.road_verb(), Powered);
    capture(&restored, "mill");
    for _ in 0..10000 {
        restored.step_tick(0., false);
    }
    capture(&restored, "night");
    use_at(&mut restored, 0, Cut, 0);
    use_at(&mut restored, -1, Spin, 0);
    assert_eq!(reopen(&restored).inventory[TILE_LUMEN as usize], 2);
    let mut w = reopen(&restored);
    let tower = w.road_frame()[8];
    assert!((101..=121).contains(&tower));
    trek(&mut w, tower);
    capture(&w, "spire");
    use_at(&mut w, tower, GatherGrit, 0);
    w = reopen(&w);
    assert_eq!(w.road_verb(), BringGrit);
    trek(&mut w, -1);
    use_at(&mut w, -1, WindLine, 0);
    w = reopen(&w);
    assert_eq!(w.road_frame()[3], 3);
    walk(&mut w, 4);
    for _ in 0..28 {
        w.step_tick(0., false);
    }
    capture(&w, "hook");
    use_at(&mut w, 4, HookWall, 0);
    for _ in 0..11 {
        w.step_tick(0., false);
    }
    assert!(w.y < 9.28);
    assert_eq!(w.edit_count(), 2);
}
#[test]
fn retreat_and_defeat_return_the_crown() {
    let mut w = crown();
    use_at(&mut w, 6, Summon, 0);
    walk(&mut w, 5);
    assert_eq!(w.road_frame()[10], 0);
    use_at(&mut w, 6, Summon, 0);
    for _ in 0..300 {
        w.step_tick(0., false)
    }
    w = reopen(&w);
    use_at(&mut w, 6, Revive, 0);
    assert_eq!(w.road_verb(), Summon);
}
#[test]
fn regrowth_and_invalid_journal() {
    let mut w = VesperWorld::begin(8, 1);
    use_at(&mut w, 0, Cut, 0);
    let mut b = w.encode_save();
    let n = b.len();
    b[n - 16..n - 12].copy_from_slice(&100u32.to_be_bytes());
    let crc = crc32_ieee(&b[..n - 4]);
    b[n - 4..].copy_from_slice(&crc.to_be_bytes());
    assert!(VesperWorld::decode_save(&b, 2).is_err());
    for _ in 0..1200 {
        w.step_tick(0., false)
    }
    use_at(&mut w, 0, Cut, 0);
}

#[test]
fn overdrill_before_lamp_can_be_repaired_with_held_earth() {
    let mut w = VesperWorld::begin(8, 1);
    walk(&mut w, 4);
    for y in 10..=14 {
        for _ in 0..40 {
            w.step_tick(0., false);
            if w.work_mine(1, w.clock_ticks as u64, 4, y) == MINE_MINED {
                break;
            }
        }
    }
    for _ in 0..3 {
        use_at(&mut w, 4, PackEarth, 0);
    }
    assert_eq!(w.inventory[2], 1);
    assert_eq!(reopen(&w).edit_count(), 2);
}

#[test]
fn site_does_not_move_or_refill_when_edited() {
    let mut w = VesperWorld::begin(8, 1);
    let tx = w.road_frame()[8];
    trek(&mut w, tx);
    let y = w.surface(tx);
    assert_eq!(w.road_verb(), GatherGrit);
    assert_eq!(w.work_mine(1, 1, tx, y), MINE_MINED);
    assert_eq!(w.road_frame()[9], 0);
    assert_ne!(w.road_verb(), GatherGrit);
    assert_eq!(w.place(1, 2, tx, y, TILE_MOSS), PLACE_READY);
    use_at(&mut w, tx, GatherGrit, 0);
    let mut w = reopen(&w);
    trek(&mut w, 0);
    trek(&mut w, tx);
    assert_eq!(w.road_frame()[8], tx);
    assert_ne!(w.road_verb(), GatherGrit);
}

#[test]
fn blind_taps_and_held_guard_do_not_clear_thorns() {
    let prepared = crown();
    for mode in 0..4 {
        let mut w = prepared.clone();
        use_at(&mut w, 6, Summon, 0);
        let stale = w.road_frame()[1];
        for tick in 0..900 {
            let frame = w.road_frame();
            if frame[0] == Revive as i32 {
                break;
            }
            let verbs = match mode {
                0 => vec![Guard],
                1 => vec![if tick % 2 == 0 { Guard } else { Strike }],
                2 => vec![Guard, Strike],
                _ => vec![if tick == 0 { Guard } else { Strike }],
            };
            for verb in verbs {
                let ok = w.road_use(w.world_session_id, frame[1] as u32, verb as i32, 0);
                if ok {
                    println!(
                        "pattern {mode} tick {} {:?} hp {} life {}",
                        w.clock_ticks, verb, frame[9], frame[5]
                    );
                }
            }
            if tick > 75 {
                assert!(!w.road_use(w.world_session_id, stale as u32, Guard as i32, 0));
            }
            assert_ne!(w.road_verb(), Claim);
            w.step_tick(0., false);
        }
        if mode == 0 {
            assert_eq!(w.road_frame()[9], 180);
        } else {
            assert_eq!(w.road_verb(), Revive);
        }
        assert_eq!(w.road_frame()[2] & 384, 128);
    }
}
#[test]
fn bank_loss_interrupts_without_spending_and_lock_does_not_seal_rock() {
    let mut w = crown();
    use_at(&mut w, 6, Summon, 0);
    assert_eq!(
        w.work_mine(w.world_session_id, 400, 8, w.surface(8)),
        MINE_MINED
    );
    w.step_tick(0., false);
    assert_eq!(w.road_verb(), ClearLane);
    assert_eq!(w.road_frame()[2] & 384, 128);
    assert_eq!(
        w.place(w.world_session_id, 401, 8, w.surface(8), TILE_MOSS),
        PLACE_READY
    );
    assert_eq!(w.road_verb(), Summon);
    let mut w = VesperWorld::begin(8, 9);
    use_at(&mut w, 0, Cut, 0);
    use_at(&mut w, 2, Extract, 0);
    use_at(&mut w, -1, Bind, 0);
    walk(&mut w, 4);
    for y in 10..=13 {
        for _ in 0..45 {
            w.step_tick(0., false);
            if w.work_mine(9, w.clock_ticks as u64, 4, y) == MINE_MINED {
                break;
            }
        }
        assert_eq!(w.tile(4, y), TILE_AIR);
    }
    use_at(&mut w, 4, PackEarth, 0);
    use_at(&mut w, 4, PackEarth, 0);
    assert_eq!(w.road_verb(), Rune);
}

#[test]
fn western_journey() {
    use eidolith::water_sites::*;
    for (seed, label) in [(0, "orchard"), (1, "engine"), (9, "leat")] {
        let mut fresh = VesperWorld::begin(seed, 11);
        let site = western(&fresh).unwrap();
        let reed = fresh.road_frame()[27] - 4;
        trek(&mut fresh, reed);
        use_at(&mut fresh, reed, Cut, 0);
        trek(&mut fresh, site.x);
        for side in 1..=2 {
            let mut w = fresh.clone();
            let place = if side == 1 {
                site.place_a()
            } else {
                site.place_b()
            };
            let target = if side == 1 { site.a } else { site.b };
            if place {
                let x = site.x - 2 * site.side;
                let y = w.surface(x);
                assert_eq!(w.work_mine(11, 1, x, y), MINE_MINED);
                w.step_tick(0., false);
            }
            println!(
                "west {seed} {label} side {side} target {target:?} stock {:?}",
                w.inventory
            );
            let rev = w.road_frame()[1] as u32;
            assert!(!w.road_use(11, rev, TurnWheel as i32, 0));
            let pre = w.clone();
            use_at(&mut w, site.x, RepairWorks, side);
            let mut w = reopen(&w);
            assert_eq!(w.road_verb(), TurnWheel);
            if side == 1 {
                let mut before = pre;
                before.step_tick(0., false);
                capture(&before, &format!("west-{label}-before"));
                capture(&w, &format!("west-{label}-after"));
            }
            use_at(&mut w, site.x, TurnWheel, 0);
            let mut w = reopen(&w);
            assert_eq!(w.inventory[TILE_LUMEN as usize], 2);
            assert_eq!(w.road_frame()[3], 5);
            if side == 1 {
                for _ in 0..10000 {
                    w.step_tick(0., false);
                }
                capture(&w, &format!("west-{label}-night"));
            }
            let id = w.world_session_id;
            if place {
                assert_eq!(w.work_mine(id, 2, target.0, target.1), MINE_MINED);
            } else {
                assert_eq!(w.place(id, 2, target.0, target.1, TILE_MOSS), PLACE_READY);
            }
            let w = reopen(&w);
            assert_eq!(w.road_frame()[14], 0);
            assert_ne!(w.road_verb(), TurnWheel);
        }
    }
}
