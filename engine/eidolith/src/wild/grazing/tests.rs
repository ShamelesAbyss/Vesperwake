use super::*;
use crate::{genesis::Size, worldforge::WorldKey};
use std::time::Instant;

fn start(seed: i64, profile: u16) -> VesperWorld {
    VesperWorld::begin_continental_versioned(
        WorldKey {
            seed,
            size: Size::Tiny,
            id: [44; 16],
        },
        profile,
        1,
    )
    .unwrap()
}

fn residents(w: &VesperWorld) -> impl Iterator<Item = &Visitor> {
    w.wild
        .visitor
        .iter()
        .chain(w.wild.neighbours.slots.iter().flatten())
}

mod crossings;

fn advance(w: &mut VesperWorld, n: i32) {
    let axis = match n {
        1..=180 => 0.,
        181..=540 => 1.,
        _ => -1.,
    };
    w.step_tick(axis, axis != 0. && n % 48 == 0);
}

#[test]
fn actual_routes_show_gaits_without_changing_saves() {
    let mut drives = 0u16;
    let mut feeding = 0;
    let mut flight = 0;
    let mut different = 0;
    let mut near = 0;
    let mut max_gap = 0;
    let mut listen = 0;
    for seed in [1, 3, 4, 11, 52, 142, -716092311] {
        let mut w = start(seed, UNIFIED);
        let mut legacy = w.clone();
        legacy.wild.forage.paused = true;
        let mut replay = start(seed, UNIFIED);
        let mut first = None;
        for n in 1..=720 {
            for run in [&mut w, &mut replay, &mut legacy] {
                advance(run, n);
            }
            if n % 3 != 0 {
                continue;
            }
            assert_eq!(w.wild.visitor, replay.wild.visitor);
            assert_eq!(w.wild.neighbours.slots, replay.wild.neighbours.slots);
            for v in residents(&w).filter(|v| v.grazing.drive > 0) {
                let a = v.actor;
                drives |= 1 << v.grazing.drive;
                if a.intent == FEED {
                    assert!(w
                        .sprig_at(a.x.div_euclid(16), a.y.div_euclid(16) + 1)
                        .is_some());
                    feeding += 1;
                }
                flight += usize::from(a.intent == 3);
                if !v.grazing.approaching {
                    continue;
                }
                assert_eq!(a.intent, 1);
                assert!(w.visitor_cell(v.kind, a.x.div_euclid(16), a.y.div_euclid(16)));
                assert!(w
                    .sprig_at(a.goal.0.div_euclid(16), a.goal.1.div_euclid(16) + 1)
                    .is_some());

                // Check the same home and pose sent to the renderer by WLF1.
                for page in 1..5 {
                    let live = w.wildlife_page(page);
                    let old = legacy.wildlife_page(page);
                    for (row, prior) in live[1..].chunks_exact(9).zip(old[1..].chunks_exact(9)) {
                        let same_body =
                            |r: &[i32]| (r[0], r[7], r[8]) == (v.kind, v.root.0, v.root.1);
                        if same_body(row) && same_body(prior) && row[1] != prior[1] {
                            let px = w.x.floor() as i32;
                            let py = w.y.floor() as i32;
                            if a.x.div_euclid(16).abs_diff(px) <= 16
                                && a.y.div_euclid(16).abs_diff(py) <= 8
                            {
                                near += 1;
                                max_gap = max_gap.max(row[1].abs_diff(prior[1]));
                                first.get_or_insert((
                                    n,
                                    v.kind,
                                    v.root,
                                    v.grazing.drive,
                                    row[1],
                                    prior[1],
                                ));
                            }
                        }
                    }
                }
            }
            if n % 180 == 0 {
                let bytes = w.encode_save();
                assert_eq!(bytes, legacy.encode_save());
                assert_eq!(bytes, replay.encode_save());
                let opened = VesperWorld::decode_save(&bytes, 2).unwrap();
                assert_eq!(opened.encode_save(), bytes);
                assert!(opened.wild.forage.scorer.is_none());
            }
        }
        assert!(legacy.wild.forage.scorer.is_none());
        listen += w.wild.forage.pauses;
        different += usize::from(first.is_some());
        println!(
            "seed={seed} proposals={} first changed WLF1 pose (tick, kind, home, drive, x, control_x)={first:?}",
            w.wild.forage.proposals
        );
    }
    println!(
        "nearby changed poses={near}, furthest separation={max_gap}/16, hesitant starts={listen}"
    );
    assert!(different >= 3 && drives.count_ones() >= 3);
    assert!(feeding > 0 && flight > 0 && listen > 0 && max_gap >= 8);
}

#[test]
fn legacy_river_readings_and_clone_agree() {
    let mut old = start(3, COSMO_RIVER);
    let mut live = start(142, UNIFIED);
    for n in 1..=120 {
        advance(&mut old, n);
        advance(&mut live, n);
    }
    assert!(old.wild.forage.scorer.is_none());
    let scorer = live.wild.forage.scorer.as_ref().unwrap();
    let v = *residents(&live).find(|v| v.grazing.drive > 0).unwrap();
    let mut twin = live.clone();
    assert!(twin.wild.forage.scorer.is_none());
    let bytes = live.encode_save();
    let opened = VesperWorld::decode_save(&bytes, 17).unwrap();
    let new_scorer = Scorer::new(opened.world_session_id).unwrap();
    assert_eq!(
        new_scorer.temperament(opened.seed, v),
        Some(v.grazing.drive)
    );
    assert_eq!(scorer.temperament(live.seed, v), Some(v.grazing.drive));
    for n in 121..=360 {
        advance(&mut live, n);
        advance(&mut twin, n);
        assert_eq!(live.wild.visitor, twin.wild.visitor);
        assert_eq!(live.wild.neighbours.slots, twin.wild.neighbours.slots);
    }
    assert_eq!(live.encode_save(), twin.encode_save());
}

#[test]
fn mining_noise_interrupts_a_live_food_approach() {
    let mut w = start(142, UNIFIED);
    for tick in 1..=6 {
        advance(&mut w, tick);
    }
    let deer = *residents(&w)
        .find(|v| v.kind == 26 && v.grazing.approaching)
        .unwrap();
    // Isolate the alarm delivered after a successful mine. The route replay
    // in noosphere_trial also exercises the ordinary held mining command.
    w.disturb(deer.actor.x.div_euclid(16), deer.actor.y.div_euclid(16) + 1);
    for tick in 7..=9 {
        advance(&mut w, tick);
    }
    let fleeing = residents(&w)
        .find(|v| v.root == deer.root && v.kind == deer.kind)
        .unwrap();
    assert_eq!(fleeing.actor.intent, 3);
    assert!(!fleeing.grazing.approaching);
}

#[test]
fn field_report_is_the_latest_accepted_evaluation_only() {
    let mut w = start(142, UNIFIED);
    let mut unread = w.clone();
    assert_eq!(w.grazing_reading(), [0; 9]);
    let mut prior = [0; 9];
    let mut pauses = 0;
    for tick in 1..=720 {
        advance(&mut w, tick);
        advance(&mut unread, tick);
        let view = w.grazing_reading();
        assert_eq!(view, w.grazing_reading());
        assert_eq!(w.wild.visitor, unread.wild.visitor);
        assert_eq!(w.wild.neighbours.slots, unread.wild.neighbours.slots);
        if view[0] == 0 {
            assert_eq!(view, [0; 9]);
        } else if view[0] == prior[0] {
            prior[4] += 1;
            assert_eq!(view, prior);
        } else {
            assert!((1..=11).contains(&(view[0] - prior[0])));
            assert_eq!(species(view[1]).behavior, Behavior::Graze);
            assert!((1..=5).contains(&view[2]));
            assert_eq!(view[4], 0);
            assert!(view[5..=6].iter().all(|d| (0..=4).contains(d)));
            assert!(view[5] + view[6] > 0);
            assert!(matches!(view[7], 0 | 1));
            match view[3] {
                0 => {
                    pauses += 1;
                    assert_eq!(view[8], 50 + 100 * view[7]);
                }
                1 | 2 => {
                    assert!(view[4 + view[3] as usize] > 0);
                    assert!(view[8] > 50 + 100 * view[7] && view[8] <= 1000);
                }
                _ => panic!("unknown grazer action"),
            }
            if prior[0] == 0 {
                println!("Tiny 142 tick {tick} first decision {view:?}");
            }
        }
        prior = view;
    }
    assert!(prior[0] > 0 && pauses > 0);
    let bytes = w.encode_save();
    assert_eq!(bytes, unread.encode_save());
    let reopened = VesperWorld::decode_save(&bytes, 2).unwrap();
    assert_eq!(reopened.grazing_reading(), [0; 9]);
    let memory = || {
        w.wild
            .forage
            .scorer
            .as_ref()
            .unwrap()
            .cortex
            .tracked_memory_bytes()
    };
    let before = memory();
    for _ in 0..2048 {
        assert_eq!(w.grazing_reading(), prior);
    }
    assert_eq!(memory(), before);
    assert_eq!(w.encode_save(), bytes);
}

#[test]
fn waits_only_when_a_fresh_check_can_follow() {
    let mut scorer = Scorer::new(42).unwrap();
    assert_eq!(scorer.direction([4, 0], false, 0.2, 18), Some(0));
    assert_eq!(scorer.direction([4, 0], false, 1., 36), Some(1));
    assert_eq!(scorer.direction([4, 1], false, 1., 54), Some(2));
    assert_eq!(scorer.direction([0, 0], false, 1., 72), Some(0));
    assert_eq!(scorer.cortex.live_agents(), 1);
    assert!(scorer.cortex.tracked_memory_bytes() < 4096);
}

#[test]
#[ignore = "sequential host timing, no wall-clock assertion"]
fn grazing_cost() {
    let mut samples = [Vec::new(), Vec::new()];
    let mut proposals = 0;
    for pass in 0..4 {
        for (i, seed) in [1, 3, 4, -716092311].into_iter().enumerate() {
            for order in 0..2 {
                let active = (i + pass + order) % 2;
                let mut w = start(seed, UNIFIED);
                w.wild.forage.paused = active == 0;
                for n in 1..=720 {
                    let start = Instant::now();
                    advance(&mut w, n);
                    samples[active].push(start.elapsed().as_nanos());
                }
                if active == 0 {
                    assert!(w.wild.forage.scorer.is_none());
                } else {
                    proposals += w.wild.forage.proposals;
                }
            }
        }
    }
    assert!(proposals > 0);
    for (active, times) in samples.iter_mut().enumerate() {
        times.sort_unstable();
        let n = times.len();
        println!(
            "Grazing host active={active} n={n} p50={} p95={} p99={}ns proposals={}",
            times[n / 2],
            times[95 * n / 100],
            times[99 * n / 100],
            proposals * active
        );
    }
}
