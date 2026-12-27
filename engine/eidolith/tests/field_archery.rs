// SPDX-License-Identifier: Apache-2.0
//! Equipped saves enter the same public runtime and signed aim path as play.
use eidolith::{
    combat::Element,
    ecosystem::{EcologyState, EcosystemEvent},
    genesis::Size,
    kit::Kit,
    leviathan_bridge::LEVIATHAN_FRAME_MAX_PROJS,
    projectiles::{ProjectileKind, ProjectileSpec},
    runtime::EidolithRuntime,
    vesper_world::{VesperWorld, PLACE_READY, TILE_EARTH},
    worldforge::WorldKey,
};

fn equipped(weapon: u32, grade: u32, arrows: u8) -> (EidolithRuntime, u64) {
    equipped_at(50501, false, weapon, grade, arrows)
}

fn equipped_at(
    seed: i64,
    unified: bool,
    weapon: u32,
    grade: u32,
    arrows: u8,
) -> (EidolithRuntime, u64) {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [9; 16],
    };
    let mut w = if unified {
        VesperWorld::begin_forged(key, 77, Default::default()).unwrap()
    } else {
        VesperWorld::begin_continental_versioned(key, 2, 77).unwrap()
    };
    for _ in 0..30 {
        w.step_tick(0., false);
    }
    let worn = (1u32 << (weapon - 1)) | (1u32 << (grade - 1));
    let mut kit = b"KIT1".to_vec();
    kit.push(0);
    kit.extend((worn | 1 << 11).to_be_bytes());
    kit.extend(worn.to_be_bytes());
    kit.extend([0; 7]);
    kit[13 + (grade - 3) as usize] = arrows;
    w.roots.kit = Kit::read(&kit).unwrap();
    w.roots.active = true;
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&w.encode_save()).unwrap();
    (game, sid)
}

fn aim(dx: i32, dy: i32) -> i32 {
    (dx << 16) | (dy & 65535)
}

fn loose(g: &mut EidolithRuntime, sid: u64, verb: i32, aim: i32) -> bool {
    let revision = g.vesper().wild_frame()[10] as u32;
    g.road_use(sid, revision, verb, aim)
}

fn frame(g: &EidolithRuntime) -> [i32; 640] {
    let mut out = [0; 640];
    let n = g.vesper().read_leviathan_frame(&mut out);
    assert_eq!(n, (8 + out[1] * 6 + out[2] * 3 + out[3] * 4) as usize);
    out
}

#[test]
fn pair_keeps_its_element_spends_exactly_two_and_centers_the_last_shaft() {
    for (grade, kind, element) in [
        (3, ProjectileKind::Fireball, Element::Fire),
        (4, ProjectileKind::IceProjectile, Element::Ice),
        (5, ProjectileKind::LightningBolt, Element::Lightning),
    ] {
        let (mut g, sid) = equipped(26, grade, 3);
        let slot = 15 + grade as usize;
        let old = g.vesper().wild_frame()[10] as u32;
        assert!(!loose(&mut g, sid + 1, 258, aim(95, 0)));
        assert!(!loose(&mut g, sid, 258, aim(-101, 0)));
        assert!(!loose(&mut g, sid, 258, 0));
        assert_eq!(g.vesper().roots_frame(5)[slot], 3);
        assert!(loose(&mut g, sid, 258, aim(-95, 0)));
        assert!(!g.road_use(sid, old, 258, aim(-95, 0)));
        let p = frame(&g);
        assert_eq!((p[1], (p[5] >> 16) & 255), (2, 18));
        for j in [8, 14] {
            assert_eq!(p[j], kind as i32 | (element as i32) << 8);
            assert!(p[j + 3] < -1600);
        }
        assert_eq!(p[12], -p[18]);
        assert!(p[12].abs() > 75);
        assert_eq!(g.vesper().roots_frame(5)[slot], 1);
        let bytes = g.vesper().encode_save();
        let reopened = VesperWorld::decode_save(&bytes, sid + 1).unwrap();
        assert_eq!(reopened.encode_save(), bytes);
        assert_eq!(reopened.roots_frame(5)[slot], 1);
        assert_eq!(reopened.leviathan_stats().0, 0);
        for _ in 0..18 {
            assert!(!loose(&mut g, sid, 258, aim(0, -95)));
            g.vesper_step_tick(0., false);
        }
        assert!(loose(&mut g, sid, 258, aim(0, -95)));
        let last = frame(&g);
        let shots = &last[8..8 + last[1] as usize * 6];
        assert_eq!(
            shots
                .chunks_exact(6)
                .filter(|s| s[3] == 0 && s[4] < -1600)
                .count(),
            1
        );
        assert_eq!(g.vesper().roots_frame(5)[slot], 0);
        assert_eq!(g.vesper().roots_frame(5)[22], 0);
        assert!(!loose(&mut g, sid, 263, aim(0, -95)));
    }
}

#[test]
fn one_free_slot_rejects_a_pair_but_admits_the_single_skill() {
    let (mut g, sid) = equipped(26, 4, 3);
    let room = LEVIATHAN_FRAME_MAX_PROJS - 8;
    let pool = &mut g.vesper_mut().leviathan.ensure_mut().projectiles;
    for i in 0..room - 1 {
        pool.spawn(ProjectileSpec::arrow(1, 0, i as f32, 0., 0., 1.))
            .unwrap();
    }
    let bytes = g.vesper().encode_save();
    assert!(!loose(&mut g, sid, 258, aim(95, 0)));
    assert_eq!(g.vesper().encode_save(), bytes);
    assert_eq!(g.vesper().leviathan_stats().0, room - 1);
    assert_eq!(g.vesper().leviathan_stats().1, 0);
    assert_eq!((frame(&g)[5] >> 16) & 255, 0);
    assert!(loose(&mut g, sid, 263, aim(95, 0)));
    assert_eq!(g.vesper().leviathan_stats().0, room);
    assert_eq!(g.vesper().roots_frame(5)[19], 2);
}

#[test]
fn a_solid_face_stops_both_piercing_shafts_before_the_patrol() {
    let (mut g, sid) = equipped(26, 5, 3);
    let w = g.vesper_mut();
    let wall = (w.x.floor() as i32 + 2, w.y.floor() as i32);
    w.inventory[TILE_EARTH as usize] = 1;
    assert_eq!(
        w.place(sid, w.clock_ticks as u64 + 1, wall.0, wall.1, TILE_EARTH),
        PLACE_READY
    );
    assert!(loose(&mut g, sid, 258, aim(95, 0)));
    assert_eq!(frame(&g)[1], 2);
    for _ in 0..8 {
        g.vesper_step_tick(0., false);
        let p = frame(&g);
        assert_eq!(p[6], 0);
        assert!(p[3] > 0);
        assert!(p[8..8 + p[1] as usize * 6]
            .chunks_exact(6)
            .all(|s| s[1] < wall.0 * 64));
    }
    assert_eq!(frame(&g)[1], 0);
    assert_eq!(g.vesper().roots_frame(5)[20], 1);
}

#[test]
fn a_windlass_hit_can_break_a_live_patrol_warning_before_release() {
    // Same natural patrol, warning and ice stack. No injected targets,
    // pose, terrain, cooldown or player motion. Aim off the packed scene.
    for (seed, unified) in [(50501, false), (541, true), (142, true)] {
        for (bow, verb) in [(26, 258), (2, 258), (26, 263)] {
            let (mut g, sid) = equipped_at(seed, unified, bow, 4, 5);
            assert!(loose(&mut g, sid, 263, aim(0, -95)));
            let twin = bow == 26 && verb == 258;
            let mut landed = false;
            for t in 1..=180 {
                g.vesper_step_tick(0., false);
                let p = frame(&g);
                let j = (8 + p[1] * 6 + p[2] * 3) as usize;
                if t < 18 || p[3] == 0 || p[j] >> 16 != EcologyState::Telegraph as i32 {
                    continue;
                }
                let dx = f64::from(p[j + 1]) / 64. - g.vesper().x;
                let dy = f64::from(p[j + 2]) / 64. - g.vesper().y;
                let scale = 95. / dx.hypot(dy);
                assert!(loose(
                    &mut g,
                    sid,
                    verb,
                    aim((dx * scale).round() as i32, (dy * scale).round() as i32)
                ));
                assert_eq!(g.vesper().roots_frame(5)[19], if twin { 2 } else { 3 });
                for elapsed in 1..=14 {
                    g.vesper_step_tick(0., false);
                    let result = frame(&g);
                    if result[6] == 0 {
                        continue;
                    }
                    let k = (8 + result[1] * 6 + result[2] * 3) as usize;
                    assert!(result[3] > 0 && result[k + 3] < p[j + 3]);
                    let state = result[k] >> 16;
                    eprintln!("seed {seed} bow {bow} verb {verb} warning tick {t}, impact +{elapsed}, state {state}, {} HP",result[k+3]);
                    assert_eq!(
                        state,
                        if twin {
                            EcologyState::Recover
                        } else {
                            EcologyState::Telegraph
                        } as i32
                    );
                    let mut released = false;
                    for _ in 0..18 {
                        g.vesper_step_tick(0., false);
                        let s = g.vesper().leviathan.get().unwrap();
                        released |= s.ecosystem.events.iter().any(|event| {
                            matches!(
                                event,
                                EcosystemEvent::AttackTriggered {
                                    attacker_id: 500,
                                    target_id: 1,
                                    ..
                                }
                            )
                        });
                    }
                    assert_eq!(released, !twin);
                    landed = true;
                    break;
                }
                break;
            }
            assert!(landed, "seed {seed}, bow {bow}, verb {verb}");
        }
    }
}
