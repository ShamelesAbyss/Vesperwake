use super::*;
use crate::{genesis::Size, worldforge::watershed::ForgeConfig};
fn begin(seed: i64) -> VesperWorld {
    VesperWorld::begin_forged(
        WorldKey {
            seed,
            id: [73; 16],
            size: Size::Tiny,
        },
        1,
        ForgeConfig::default(),
    )
    .unwrap()
}
fn body(w: &VesperWorld, p: &[i32; 28]) -> [i32; 9] {
    let mut observed = None;
    for i in 0..5 {
        for a in w.wildlife_page(i)[1..].chunks_exact(9) {
            if [a[0], a[7], a[8]] == [p[2], p[5], p[6]] {
                assert!(observed.is_none(), "duplicate migrating resident");
                observed = Some(a.try_into().unwrap());
            }
        }
    }
    observed.expect("missing resident")
}
#[test]
fn flight_timing_and_bearings_do_not_depend_on_slot_uuid() {
    for seed in [50, -58] {
        let mut original = begin(seed);
        let mut alt = VesperWorld::begin_forged(
            WorldKey {
                seed,
                id: [
                    0x1e, 0x6f, 0xb0, 0xc3, 0x11, 0x1b, 0x48, 0xdb, 0x83, 0x06, 0x5a, 0x17, 0xed,
                    0xae, 0x75, 0x70,
                ],
                size: Size::Tiny,
            },
            2,
            ForgeConfig::default(),
        )
        .unwrap();
        for t in 1..=1010 {
            original.step_tick(0., false);
            alt.step_tick(0., false);
            assert_eq!(
                original.roots_frame(109),
                alt.roots_frame(109),
                "seed {seed} tick {t}"
            );
        }
    }
}

#[test]
fn local_flights_cross_and_return_on_existing_body() {
    for (seed, start, arrive, back, home, kind, goal, food) in [
        (50, 69, 489, 993, (127, 1), 28, (141, 2), 1),
        (-56, 210, 594, 1098, (-146, 7), 28, (-160, 6), 1),
        (-33, 69, 465, 933, (-345, 5), 28, (-333, 4), 1),
        (208, 138, 462, 966, (-47, -15), 28, (-58, -11), 111),
        (-58, 66, 462, 954, (-307, -19), 20, (-320, -18), 111),
    ] {
        let mut w = begin(seed);
        let mut plain = w.clone();
        plain.wild.migration.paused = true;
        let mut pos = None::<Point>;
        let mut last = [0; 28];
        let mut habitat_seen = [false; 2];
        let mut moved = 0;
        for t in 1..=back {
            w.step_tick(0., false);
            plain.step_tick(0., false);
            let p = w.roots_frame(109);
            if t % 30 == 0 {
                assert_eq!(w.encode_save(), plain.encode_save());
                assert_eq!(plain.roots_frame(109), [0; 28]);
            }
            if t < start || t == back {
                assert_eq!(p, [0; 28], "seed {seed} tick {t}");
                continue;
            }
            assert_eq!(p[0], FLT1, "seed {seed} lost at {t}");
            assert_eq!(
                p[1],
                if t < arrive {
                    1
                } else if t < arrive + REST as i32 {
                    2
                } else {
                    3
                }
            );
            assert_eq!(p[2], kind);
            assert_eq!(p[3], if kind == 20 { 8 } else { 12 });
            assert_eq!(p[4], 11);
            assert_eq!(p[5..9], [home.0, home.1, goal.0, goal.1]);
            assert_eq!(p[11], food);
            assert_eq!(p[12], t - start);
            assert_eq!(p[14..], [0; 14]);
            let a = body(&w, &p);
            assert_eq!((a[1], a[2]), (p[9], p[10]));
            let (x, y) = (p[9].div_euclid(16), p[10].div_euclid(16));
            assert!(w.flight_clear(x, y));
            assert_eq!(p[13], w.height_climate(x, w.surface(x) - 1).unwrap() as i32);
            habitat_seen[0] |= p[13] == p[3];
            habitat_seen[1] |= p[13] == p[4];
            if let Some((xx, yy)) = pos {
                let d = xx.abs_diff(p[9]) + yy.abs_diff(p[10]);
                assert!(d <= 3);
                if d > 0 {
                    moved += 1;
                }
            }
            pos = Some((p[9], p[10]));
            if p[1] == 2 {
                assert_eq!((p[9], p[10]), (center(goal.0), center(goal.1 - 1)));
                assert_eq!(p[13], p[4]);
                if food == 1 {
                    assert!(w.fresh_cutting(goal));
                    assert_eq!(a[4], neighbours::REST);
                } else {
                    assert_eq!(w.sprig_at(goal.0, goal.1), Some(food));
                    assert_eq!(a[4], FEED);
                }
            }
            last = p;
        }
        let a = body(&w, &last);
        println!("seed {seed} home={home:?} landing={goal:?} start={start} t={arrive} back={back} moves={moved} final {:?} expected {:?} heroX {:.2}",(a[1],a[2]),(center(home.0),center(home.1-3)),w.x);
        if kind == 20 {
            // The returning moth yields to the ordinary pollination rule
            // in its original column. It must never skip this nearer sprig.
            assert_eq!(a[1].div_euclid(16), home.0);
            assert_eq!(last[13], 8);
            let visitor = w
                .wild
                .visitor
                .iter()
                .chain(w.wild.neighbours.slots.iter().flatten())
                .find(|v| v.root == home && v.kind == kind)
                .unwrap();
            assert_eq!(a[4], neighbours::FOLLOW);
            assert_eq!(
                w.social_goal(*visitor, false),
                Some((neighbours::FOLLOW, visitor.actor.goal))
            );
            let (x, y) = visitor.actor.goal;
            assert!(w.sprig_at(x.div_euclid(16), y.div_euclid(16) + 1).is_some());
        } else {
            assert_eq!((a[1], a[2]), (center(home.0), center(home.1 - 3)));
            assert_eq!(a[4], neighbours::REST);
        }
        assert_eq!(habitat_seen, [true, true]);
        assert!(moved > 90);
        assert_eq!(w.encode_save(), plain.encode_save());
        assert!(w.wild.migration.probes <= 1 + start as usize / 30);
    }
}

#[test]
fn reopen_never_persists_a_bird_or_changes_the_journal() {
    for seed in [50, -58] {
        let mut w = begin(seed);
        for _ in 0..150 {
            w.step_tick(0., false);
        }
        let bytes = w.encode_save();
        let p = w.roots_frame(109);
        assert_eq!(p[1], 1);
        for _ in 0..32 {
            assert_eq!(w.roots_frame(109), p);
        }
        assert_eq!(w.encode_save(), bytes);
        let mut reopened = VesperWorld::decode_save(&bytes, 9).unwrap();
        assert_eq!(reopened.encode_save(), bytes);
        assert_eq!(reopened.roots_frame(109), [0; 28]);
        let mut seen = false;
        for _ in 0..1000 {
            reopened.step_tick(0., false);
            let q = reopened.roots_frame(109);
            if q[1] == 2 {
                println!("cold seed {seed} t {} {:?}", reopened.clock_ticks, &q[..14]);
                assert_eq!(q[2..9], p[2..9]);
                seen = true;
                break;
            }
        }
        assert!(seen, "cold seed {seed}");
    }
}

#[test]
fn real_obstacles_and_disturbances_interrupt_the_route() {
    let mut w = begin(50);
    for _ in 0..90 {
        w.step_tick(0., false);
    }
    let p = w.roots_frame(109);
    assert_eq!(p[1], 1);
    let f = w.wild.migration.active.unwrap();
    for (x, y) in [(133, f.ceiling), (p[7], p[8] - 1), (p[7], p[8] - 2)] {
        let mut wall = w.clone();
        assert!(wall.change_tile(x, y, 3));
        assert_eq!(wall.roots_frame(109), [0; 28]);
        for _ in 0..72 {
            wall.step_tick(0., false);
            assert_eq!(wall.roots_frame(109), [0; 28]);
            let a = body(&wall, &p);
            assert_ne!((a[1].div_euclid(16), a[2].div_euclid(16)), (x, y));
        }
    }
    let mut scared = w.clone();
    scared.disturb(p[5], p[6]);
    assert_eq!(scared.roots_frame(109), [0; 28]);
    for _ in 0..3 {
        scared.step_tick(0., false);
    }
    assert_eq!(body(&scared, &p)[4], 3);
    let mut cut = w.clone();
    assert!(cut.change_tile(p[7], p[8], 0));
    assert_eq!(cut.roots_frame(109), [0; 28]);
    assert_eq!(w.roots_frame(109), p);
}

#[test]
fn daylight_windows_are_bounded_and_classic_and_river_are_unchanged() {
    let mut w = begin(50);
    for _ in 0..2400 {
        w.step_tick(0., false);
    }
    let attempts = w.wild.migration.probes;
    assert!((1..=80).contains(&attempts));
    for _ in 2400..4799 {
        w.step_tick(0., false);
        assert_eq!(w.roots_frame(109), [0; 28]);
    }
    assert_eq!(w.wild.migration.probes, attempts);
    let mut river = VesperWorld::begin_continental_versioned(
        WorldKey {
            seed: 50,
            id: [73; 16],
            size: Size::Tiny,
        },
        COSMO_RIVER,
        1,
    )
    .unwrap();
    let mut classic = VesperWorld::begin(50, 1);
    for world in [&mut river, &mut classic] {
        for _ in 0..400 {
            world.step_tick(0., false);
            assert_eq!(world.roots_frame(109), [0; 28]);
        }
        assert_eq!(world.wild.migration.probes, 0);
    }
}
#[test]
#[ignore = "paired local host cost, no wall clock assertion"]
fn flight_timing() {
    use std::time::Instant;
    let mut ticks = [Vec::new(), Vec::new()];
    let mut decisions = [Vec::new(), Vec::new()];
    let mut report = Vec::new();
    for repetition in 0..6 {
        for order in 0..2 {
            let mode = (repetition + order) % 2;
            for seed in [50, -58] {
                let mut w = begin(seed);
                w.wild.migration.paused = mode == 0;
                for t in 1..=1080 {
                    let now = Instant::now();
                    w.step_tick(0., false);
                    let elapsed = now.elapsed().as_nanos();
                    ticks[mode].push(elapsed);
                    if t % 3 == 0 {
                        decisions[mode].push(elapsed);
                    }
                    if t % 12 == 0 && mode == 1 {
                        let start = Instant::now();
                        let p = std::hint::black_box(w.roots_frame(109));
                        if p[0] == FLT1 {
                            report.push(start.elapsed().as_nanos());
                        }
                    }
                }
                assert!(w.wild.migration.probes <= 36);
                if mode == 0 {
                    assert_eq!(w.wild.migration.probes, 0);
                }
            }
        }
    }
    fn describe(v: &mut [u128]) -> [u128; 3] {
        v.sort_unstable();
        [v[v.len() / 2], v[v.len() * 95 / 100], v[v.len() * 99 / 100]]
    }
    for mode in 0..2 {
        println!(
            "FLIGHT mode={mode} n={} ns p50/95/99 tick={:?} wildlife={:?}",
            ticks[mode].len(),
            describe(&mut ticks[mode]),
            describe(&mut decisions[mode])
        );
    }
    println!(
        "FLIGHT page ns p50/95/99={:?} passage bytes={}",
        describe(&mut report),
        std::mem::size_of::<Passage>()
    );
    assert!(report.len() > 500);
}
