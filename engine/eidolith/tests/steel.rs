// SPDX-License-Identifier: Apache-2.0
//! Trigger the same public aim, movement and defense commands the field deck uses.
use eidolith::{
    ecosystem::{EcologyState, EcosystemEvent},
    genesis::Size,
    kit::Kit,
    projectiles::{ProjectileKind, ProjectileSpec},
    runtime::EidolithRuntime,
    vesper_world::{VesperWorld, PLACE_READY, TILE_EARTH},
    worldforge::WorldKey,
};

const SWORD: u32 = 13;
const SPEAR: u32 = 1;

fn equipped(seed: i64, weapon: u32) -> (EidolithRuntime, u64) {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [9; 16],
    };
    let mut w = if seed == 50501 {
        VesperWorld::begin_continental_versioned(key, 2, 77).unwrap()
    } else {
        VesperWorld::begin_forged(key, 77, Default::default()).unwrap()
    };
    for _ in 0..30 {
        w.step_tick(0., false);
    }
    if weapon > 0 {
        let worn = 1u32 << (weapon - 1);
        let mut bytes = b"KIT1".to_vec();
        bytes.push(0);
        bytes.extend((worn | (1 << 11)).to_be_bytes());
        bytes.extend(worn.to_be_bytes());
        bytes.extend([0; 7]);
        w.roots.kit = Kit::read(&bytes).unwrap();
        w.roots.active = true;
    }
    let mut g = EidolithRuntime::new(Default::default()).unwrap();
    let sid = g.vesper_decode(&w.encode_save()).unwrap();
    (g, sid)
}

fn aim(x: f64, y: f64) -> i32 {
    let scale = 95. / x.hypot(y);
    ((x * scale).round() as i32) << 16 | ((y * scale).round() as i32 & 65535)
}

fn command(g: &mut EidolithRuntime, sid: u64, verb: i32, rune: i32) -> bool {
    let revision = g.vesper().wild_frame()[10] as u32;
    g.road_use(sid, revision, verb, rune)
}

fn scene(g: &EidolithRuntime) -> [i32; 640] {
    let mut p = [0; 640];
    let n = g.vesper().read_leviathan_frame(&mut p);
    assert_eq!(n, (8 + p[1] * 6 + p[2] * 3 + p[3] * 4) as usize);
    p
}

fn clocks(g: &EidolithRuntime) -> (i32, i32) {
    let p = scene(g);
    ((p[5] >> 8) & 255, (p[5] >> 16) & 255)
}

#[test]
fn spear_point_catches_a_warning_only_with_distance_and_alignment() {
    for seed in [50501, 541, 142] {
        for (advance, angle) in [(false, 0.), (true, 0.), (false, 0.26)] {
            let (mut g, sid) = equipped(seed, SPEAR);
            assert!(command(&mut g, sid, 258, aim(0., -1.)));
            for tick in 1..=18 {
                g.vesper_step_tick(if advance && tick > 11 { 1. } else { 0. }, false);
            }
            let p = scene(&g);
            let j = (8 + p[1] * 6 + p[2] * 3) as usize;
            assert!(p[3] > 0);
            assert_eq!(p[j] >> 16, EcologyState::Telegraph as i32);
            let dx = f64::from(p[j + 1]) / 64. - g.vesper().x;
            let dy = f64::from(p[j + 2]) / 64. - g.vesper().y;
            assert_eq!(dx.hypot(dy) < 3., advance);
            let heading = dy.atan2(dx) + angle;
            assert!(command(&mut g, sid, 258, aim(heading.cos(), heading.sin())));
            let landed = scene(&g);
            let point = !advance && angle == 0.;
            assert_eq!(clocks(&g), (0, 10));
            assert_eq!(landed[6], 1);
            assert_eq!(
                landed[j] >> 16,
                if point {
                    EcologyState::Recover
                } else {
                    EcologyState::Telegraph
                } as i32
            );
            if point {
                assert_eq!(landed[j + 3], 4);
            }
            let mut released = false;
            for _ in 0..18 {
                g.vesper_step_tick(0., false);
                released |= g
                    .vesper()
                    .leviathan
                    .get()
                    .unwrap()
                    .ecosystem
                    .events
                    .iter()
                    .any(|event| {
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
            assert_eq!(released, !point);
            eprintln!(
                "seed={seed} spear reach={:.2} off-axis={angle} HP={} released={released}",
                dx.hypot(dy),
                landed[j + 3]
            );
        }
    }
}

#[test]
fn the_last_reach_of_the_spear_stops_at_five_tiles_or_a_wall() {
    for (back, wall) in [(12, false), (14, false), (0, true)] {
        let (mut g, sid) = equipped(541, SPEAR);
        assert!(command(&mut g, sid, 258, aim(0., -1.)));
        for t in 0..18 + back {
            g.vesper_step_tick(if t >= 18 { -1. } else { 0. }, false);
        }
        if wall {
            let w = g.vesper_mut();
            w.inventory[TILE_EARTH as usize] = 1;
            assert_eq!(
                w.place(
                    sid,
                    w.clock_ticks as u64 + 1,
                    w.x.floor() as i32 + 2,
                    w.y.floor() as i32,
                    TILE_EARTH
                ),
                PLACE_READY
            );
        }
        let p = scene(&g);
        let j = (8 + p[1] * 6 + p[2] * 3) as usize;
        assert!(p[3] > 0);
        let dx = f64::from(p[j + 1]) / 64. - g.vesper().x;
        let dy = f64::from(p[j + 2]) / 64. - g.vesper().y;
        let range = dx.hypot(dy);
        assert_eq!(range <= 5., back <= 12);
        if back == 12 {
            assert!(range > 4.7);
        }
        assert!(command(&mut g, sid, 258, aim(dx, dy)));
        assert_eq!(scene(&g)[6], i32::from(back == 12));
        assert_eq!(clocks(&g), (0, 10));
    }
}

#[test]
fn a_live_incoming_bolt_returns_the_blade_in_time_for_one_riposte() {
    for seed in [50501, 541, 142] {
        let (mut g, sid) = equipped(seed, SWORD);
        assert!(command(&mut g, sid, 258, aim(0., -1.)));
        let mut returned = false;
        for t in 1..=240 {
            g.vesper_step_tick(0., false);
            let p = scene(&g);
            let mut shots = p[8..8 + p[1] as usize * 6].chunks_exact(6);
            let Some(bolt) = shots.find(|s| {
                let x = f64::from(s[1]) / 64. - g.vesper().x;
                let y = f64::from(s[2]) / 64. - g.vesper().y;
                s[0] >> 16 & 255 == 1 && x.hypot(y) <= 1.04
            }) else {
                continue;
            };
            let vector = aim(-f64::from(bolt[3]), -f64::from(bolt[4]));
            assert!(command(&mut g, sid, 258, vector));
            assert_eq!(clocks(&g), (0, 9));
            for delta in 1..=5 {
                g.vesper_step_tick(0., false);
                let reflected = scene(&g);
                if reflected[7] == 0 {
                    continue;
                }
                assert_eq!(clocks(&g), (90, 0));
                assert!(reflected[8..8 + reflected[1] as usize * 6]
                    .chunks_exact(6)
                    .any(|s| s[0] & 255 == ProjectileKind::EnemyProjectile as i32
                        && s[0] >> 16 & 255 == 0));
                eprintln!("seed={seed} blade tick={t} reflected +{delta}");
                returned = true;
                break;
            }
            break;
        }
        assert!(returned);
        let mut hit = false;
        for _ in 0..60 {
            let p = scene(&g);
            let j = (8 + p[1] * 6 + p[2] * 3) as usize;
            let dx = f64::from(p[j + 1]) / 64. - g.vesper().x;
            let dy = f64::from(p[j + 2]) / 64. - g.vesper().y;
            if p[3] > 0 && dx.hypot(dy) < 3. {
                assert!(command(&mut g, sid, 258, aim(dx, dy)));
                assert_eq!(clocks(&g), (0, 9));
                assert_eq!(scene(&g)[3], p[3] - 1);
                hit = true;
                break;
            }
            g.vesper_step_tick(dx.signum(), false);
        }
        assert!(hit);
    }
}

#[test]
fn blade_parry_requires_the_hand_the_facing_and_the_first_five_ticks() {
    // Place exactly one incoming bolt at each boundary. Real volleys are
    // covered separately. Explicit Guard retains full coverage and cost.
    for side in [-1., 1.] {
        for (weapon, delay, facing, guard, expected) in [
            (SWORD, 5, 1., false, true),
            (SWORD, 6, 1., false, false),
            (SWORD, 3, -1., false, false),
            (SWORD, 3, -1., true, true),
            (0, 3, 1., false, false),
            (SPEAR, 3, 1., false, false),
        ] {
            let (mut g, sid) = equipped(541, weapon);
            let w = g.vesper();
            let s = side as f32;
            let x = w.x as f32 + s * (0.64 + 0.1 * (delay as f32 - 0.5));
            let bolt = ProjectileSpec::preset(
                ProjectileKind::EnemyProjectile,
                999,
                1,
                x,
                w.y as f32,
                -6. * s,
                0.,
            );
            g.vesper_mut()
                .leviathan
                .ensure_mut()
                .projectiles
                .spawn(bolt)
                .unwrap();
            let before = g.vesper().encode_save();
            assert!(command(&mut g, sid, 258, aim(side * facing, 0.)));
            if guard {
                assert!(command(&mut g, sid, 262, 0));
            }
            assert_eq!(g.vesper().encode_save(), before);
            let cold = VesperWorld::decode_save(&before, sid + 1).unwrap();
            assert_eq!(cold.encode_save(), before);
            assert!(cold.leviathan.get().is_none());
            let recovery = clocks(&g).1;
            for _ in 0..delay {
                assert_eq!(scene(&g)[7], 0);
                g.vesper_step_tick(0., false);
            }
            assert_eq!(scene(&g)[7], i32::from(expected));
            assert_eq!(
                g.vesper().roots_frame(3)[7],
                if expected { 100 } else { 98 }
            );
            assert_eq!(
                clocks(&g).1,
                if expected && !guard {
                    0
                } else {
                    recovery - delay
                }
            );
        }
    }
}
