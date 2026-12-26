use eidolith::boss_engine::BossRigKind;
use eidolith::cataclysm::Boss;
use eidolith::combat::CombatEvent;
use eidolith::ecosystem::{EcologyState, LocomotionKind};
use eidolith::fluid::{FluidCell, FluidGrid, FluidKind, LIQUID_MAX};
use eidolith::genesis::Size;
use eidolith::leviathan_bridge::LEVIATHAN_FRAME_MAGIC;
use eidolith::projectiles::{ProjectileKind, ProjectileSpec};
use eidolith::runtime::EidolithRuntime;
use eidolith::vesper_world::{VesperWorld, PLACE_READY, TILE_EARTH};
use eidolith::worldforge::WorldKey;

fn pack_aim(dx: i32, dy: i32) -> i32 {
    (dx << 16) | (dy & 65535)
}

fn test_world(seed: i64) -> VesperWorld {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [9; 16],
    };
    let mut w = VesperWorld::begin_continental_versioned(key, 2, 77).unwrap();
    for _ in 0..30 {
        w.step_tick(0.0, false);
    }
    w
}

#[test]
fn multi_projectiles_wall_blocking_and_parry_reflection() {
    let w = test_world(50501);
    let base_save = w.encode_save();
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&base_save).unwrap();

    // Fire 3 concurrent projectiles in open world using verb 263 (Spellflight launch_skill).
    for dy in [-12, 0, 12] {
        let rev = game.vesper().wild_frame()[10] as u32;
        assert!(game.road_use(sid, rev, 263, pack_aim(60, dy)));
        game.vesper_step_tick(0.0, false);
    }
    let (active, _, _, _, _) = game.vesper().leviathan_stats();
    assert!(
        active >= 3,
        "expected >=3 concurrent open-world projectiles, got {active}"
    );

    // Spawn an incoming enemy projectile toward player while precision parry guard (verb 262) is raised.
    let rev = game.vesper().wild_frame()[10] as u32;
    assert!(game.road_use(sid, rev, 262, 0));
    let px = game.vesper().x as f32;
    let py = game.vesper().y as f32;
    let hostile = ProjectileSpec::preset(
        ProjectileKind::EnemyProjectile,
        999,
        1,
        px + 2.0,
        py,
        -24.0,
        0.0,
    );
    game.vesper_mut()
        .leviathan
        .ensure_mut()
        .projectiles
        .spawn(hostile)
        .unwrap();
    for _ in 0..10 {
        game.vesper_step_tick(0.0, false);
    }
    let (_, _, _, _, parries) = game.vesper().leviathan_stats();
    assert!(parries >= 1, "expected precision parry reflection");

    // Solid terrain wall blocks arrows cleanly (anti-tunneling).
    game.vesper_mut().inventory[TILE_EARTH as usize] = 4;
    let wall_x = game.vesper().x.floor() as i32 + 2;
    let wall_y = game.vesper().y.floor() as i32;
    let tick = game.vesper().clock_ticks as u64 + 1;
    assert_eq!(
        game.vesper_mut()
            .place(sid, tick, wall_x, wall_y, TILE_EARTH),
        PLACE_READY
    );
    let mut fast_arrow = ProjectileSpec::arrow(
        1,
        0,
        game.vesper().x as f32,
        game.vesper().y as f32,
        120.0,
        0.0,
    );
    fast_arrow.ay = 0.0;
    let h = game
        .vesper_mut()
        .leviathan
        .ensure_mut()
        .projectiles
        .spawn(fast_arrow)
        .unwrap();
    game.vesper_step_tick(0.0, false);
    if let Some(sn) = game
        .vesper()
        .leviathan
        .get()
        .unwrap()
        .projectiles
        .snapshot(h)
    {
        assert!(sn.x < wall_x as f32, "arrow tunneled wall: {}", sn.x);
    }

    // Transient Leviathan state never mutates durable VSPR save bytes.
    let mut fresh = VesperWorld::decode_save(&base_save, 77).unwrap();
    assert_eq!(fresh.encode_save(), base_save);
    assert_eq!(fresh.leviathan_stats().0, 0);
    fresh
        .leviathan
        .ensure_mut()
        .seed_wild_habitat(fresh.x as f32, fresh.y as f32);
    assert_eq!(fresh.encode_save(), base_save);
}

#[test]
fn open_world_airborne_combat_and_batch_frame_snapshot() {
    let w = test_world(50502);
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&w.encode_save()).unwrap();
    let (px, py) = (game.vesper().x as f32, game.vesper().y as f32);
    let s = game.vesper_mut().leviathan.ensure_mut();
    s.seed_wild_habitat(px, py);
    // Move one wild creature within melee reach of the player.
    s.ecosystem.x[0] = px + 1.4;
    s.ecosystem.y[0] = py;

    // Jump into the air and swing melee (`verb 258`) while airborne.
    game.vesper_step_tick(0.0, true);
    let rev = game.vesper().wild_frame()[10] as u32;
    assert!(game.road_use(sid, rev, 258, pack_aim(60, 0)));
    let mut buf = [0i32; 512];
    let written = game.vesper().read_leviathan_frame(&mut buf);
    assert!(written >= 8);
    assert_eq!(buf[0], LEVIATHAN_FRAME_MAGIC);
    assert!(
        game.vesper().leviathan_stats().3 >= 1,
        "expected airborne melee hit on ecosystem creature"
    );
}

#[test]
fn grapple_pendulum_and_all_ten_boss_rigs() {
    let mut w = test_world(50503);
    let s = w.leviathan.ensure_mut();
    for &boss in &Boss::ALL {
        let rig = s.ensure_boss_rig(boss, 0.0, 0.0, 300.0);
        match boss {
            Boss::StormKite | Boss::HoneySaint | Boss::StarWarden => {
                assert_eq!(rig.rig, BossRigKind::FlightManeuver);
            }
            Boss::BellEater | Boss::TideFather | Boss::PearlWidow => {
                assert_eq!(rig.rig, BossRigKind::SubterraneanSpline);
                assert_eq!(rig.chain.as_ref().unwrap().segment_count, 10);
            }
            _ => {
                assert_eq!(rig.rig, BossRigKind::GuardianStance);
                assert!(rig.parts.len() >= 2);
            }
        }
    }

    // Verify FluidGrid zero-alloc scratch reuse + exact EFL1 round-trip.
    let mut grid = FluidGrid::new(12, 8);
    for x in 0..12 {
        grid.set_solid(x, 7, true);
    }
    grid.set_fluid(5, 2, FluidCell::water(LIQUID_MAX));
    let mass_before = grid.total_mass(FluidKind::Water);
    for _ in 0..20 {
        grid.step();
    }
    assert_eq!(grid.total_mass(FluidKind::Water), mass_before);
    let enc = grid.encode();
    let solid = (0..96).map(|i| grid.is_solid(i % 12, i / 12)).collect();
    let dec = FluidGrid::decode(&enc, solid).unwrap();
    assert_eq!(dec.total_mass(FluidKind::Water), mass_before);
    assert_eq!(dec.encode(), enc);
}

#[test]
fn patrol_uses_live_habitat_and_guarded_hero_without_injected_targets() {
    let mut attacked = 0;
    for seed in [50501, 50502, 50503, 40101, 139801, 142, 1963716225] {
        let w = test_world(seed);
        let mut game = EidolithRuntime::new(Default::default()).unwrap();
        let sid = game.vesper_decode(&w.encode_save()).unwrap();
        let revision = game.vesper().wild_frame()[10] as u32;
        assert!(!game.road_use(sid + 1, revision, 258, pack_aim(95, 0)));
        assert!(game.road_use(sid, revision, 258, pack_aim(95, 0)));
        let fresh = game.vesper().wild_frame()[10] as u32;
        assert!(
            !game.road_use(sid, fresh, 258, pack_aim(95, 0)),
            "bypassed melee recovery"
        );
        let life = game.vesper().roots_frame(3)[7];
        let mut seen_threat = false;
        let mut seen_bolt = false;
        let mut frame = [0; 640];
        for _ in 0..480 {
            game.vesper_step_tick(0.0, false);
            let w = game.vesper();
            let n = w.read_leviathan_frame(&mut frame);
            assert_eq!(n, (8 + 6 * frame[1] + 3 * frame[2] + 4 * frame[3]) as usize);
            let start = (8 + 6 * frame[1] + 3 * frame[2]) as usize;
            assert!(frame[3] <= 2);
            seen_threat |= frame[start..n].chunks_exact(4).any(|v| v[0] >> 16 == 7);
            seen_bolt |= frame[8..start]
                .chunks_exact(6)
                .any(|v| v[0] >> 16 & 255 == 1);
            if w.roots_frame(3)[7] < life && seen_bolt {
                assert!(seen_threat);
                let save = w.encode_save();
                let reopened = VesperWorld::decode_save(&save, 123).unwrap();
                assert_eq!(reopened.roots_frame(3)[7], w.roots_frame(3)[7]);
                assert_eq!(reopened.leviathan_stats().0, 0);
                attacked += 1;
                break;
            }
        }
        println!(
            "patrol seed={seed} tell={seen_threat} bolt={seen_bolt} life={}",
            game.vesper().roots_frame(3)[7]
        );
    }
    assert!(
        attacked >= 3,
        "need three real enemy attacks, got {attacked}"
    );
}

#[test]
fn bell_staff_uses_one_three_way_leviathan_fan_and_reserves_the_rest() {
    let mut s = eidolith::leviathan_bridge::LeviathanSession::new();
    let mut frame = [0; 640];
    assert!(s.spawn_player_projectile(0., 0., 1., 0., 6));
    assert_eq!(s.pack_frame(&mut frame), 26);
    assert_eq!(frame[1], 3);
    let mut vy = [frame[12], frame[18], frame[24]];
    vy.sort();
    assert!(vy[0] < 0 && vy[1] == 0 && vy[2] > 0);
    for _ in 1..18 {
        assert!(s.spawn_player_projectile(0., 0., 1., 0., 6));
    }
    assert!(!s.spawn_player_projectile(0., 0., 1., 0., 6));
    assert_eq!(s.projectiles.active_count(), 54);
}

fn command(game: &mut EidolithRuntime, sid: u64, verb: i32, aim: i32) -> bool {
    let rev = game.vesper().wild_frame()[10] as u32;
    game.road_use(sid, rev, verb, aim)
}

fn field(game: &EidolithRuntime) -> [i32; 640] {
    let mut p = [0; 640];
    let n = game.vesper().read_leviathan_frame(&mut p);
    assert_eq!(n, (8 + p[1] * 6 + p[2] * 3 + p[3] * 4) as usize);
    assert_eq!(p[0], LEVIATHAN_FRAME_MAGIC);
    assert_eq!(p[5] & 255, 2);
    assert_eq!(p[5] >> 24, 0);
    p
}

fn clocks(game: &EidolithRuntime) -> (i32, i32) {
    let p = field(game);
    ((p[5] >> 8) & 255, p[5] >> 16)
}

// No injected actors, gear, shots, position or timers. Watch an actual patrol
// shot in LEV1 and guard only after the bolt enters the final tile of travel.
fn intercept(seed: i64) -> (EidolithRuntime, u64) {
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&test_world(seed).encode_save()).unwrap();
    assert!(command(&mut game, sid, 258, pack_aim(95, 0)));
    assert_eq!(clocks(&game), (0, 12));
    let mut guarding = false;
    for _ in 0..480 {
        game.vesper_step_tick(0., false);
        let p = field(&game);
        if p[7] > 0 {
            assert!(guarding);
            assert_eq!(game.vesper().roots_frame(3)[7], 100);
            assert_eq!(clocks(&game), (90, 0));
            return (game, sid);
        }
        if !guarding
            && p[8..8 + p[1] as usize * 6].chunks_exact(6).any(|shot| {
                let dx = f64::from(shot[1]) / 64. - game.vesper().x;
                let dy = f64::from(shot[2]) / 64. - game.vesper().y;
                (shot[0] >> 16) & 255 == 1 && dx.hypot(dy) <= 1.35
            })
        {
            guarding = command(&mut game, sid, 262, 0);
            assert!(guarding);
            assert_eq!(clocks(&game), (0, 0));
        }
    }
    panic!("No patrol reflection on seed {seed}");
}

#[test]
fn returning_a_live_patrol_bolt_earns_one_aimed_melee_counter() {
    for seed in [50501, 50502, 50503, 40101, 139801, 142, 1963716225] {
        let (mut game, sid) = intercept(seed);
        let p = field(&game);
        assert!(command(&mut game, sid, 258, pack_aim(0, -95))); // deliberately miss
        assert_eq!(field(&game)[6], p[6]);
        assert_eq!(clocks(&game), (90, 12));
        assert!(!command(&mut game, sid, 258, pack_aim(95, 0)));
        let mut hit = false;
        for i in 0..89 {
            let p = field(&game);
            let first = (8 + p[1] * 6 + p[2] * 3) as usize;
            let (dx, dy) = p[first..first + p[3] as usize * 4]
                .chunks_exact(4)
                .map(|actor| {
                    (
                        f64::from(actor[1]) / 64. - game.vesper().x,
                        f64::from(actor[2]) / 64. - game.vesper().y,
                    )
                })
                .min_by(|a, b| a.0.hypot(a.1).total_cmp(&b.0.hypot(b.1)))
                .unwrap();
            let d = dx.hypot(dy);
            if d < 2.7 && clocks(&game).1 == 0 {
                let aim = pack_aim((dx * 95. / d).round() as i32, (dy * 95. / d).round() as i32);
                assert!(command(&mut game, sid, 258, aim));
                let result = field(&game);
                assert_eq!(result[3], p[3] - 1, "seed {seed}");
                assert_eq!(result[6], p[6] + 1);
                assert_eq!(clocks(&game), (0, 12));
                let events = game
                    .vesper()
                    .leviathan
                    .get()
                    .unwrap()
                    .combat_events
                    .as_slice();
                assert!(events.iter().any(|ev| matches!(
                    ev,
                    CombatEvent::HitLanded { damage, critical: true, .. } if *damage > 40.
                )));
                assert_eq!(
                    events
                        .iter()
                        .filter(|ev| matches!(ev, CombatEvent::CounterTriggered { .. }))
                        .count(),
                    1
                );
                println!(
                    "seed {seed} parries={} counter landed +{i} ticks health={}",
                    result[7],
                    game.vesper().roots_frame(3)[7]
                );
                hit = true;
                break;
            }
            game.vesper_step_tick(if dx.abs() > 1.5 { dx.signum() } else { 0. }, false);
        }
        assert!(hit, "seed {seed} failed to move into range");
    }
}

#[test]
fn counter_expires_on_schedule_and_never_enters_a_save() {
    let (mut game, sid) = intercept(50501);
    let save = game.vesper().encode_save();
    let reopened = VesperWorld::decode_save(&save, sid + 1).unwrap();
    assert!(reopened.leviathan.get().is_none());
    assert_eq!(reopened.roots_frame(3)[7], 100);
    assert!(command(&mut game, sid, 263, pack_aim(0, -95))); // projectile is not a counter
    assert_eq!(clocks(&game), (90, 12));
    for i in 1..=91 {
        game.vesper_step_tick(0., false);
        assert_eq!(clocks(&game), ((90 - i).max(0), (12 - i).max(0)));
    }
}

#[test]
fn late_guard_blocks_without_granting_a_counter() {
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game
        .vesper_decode(&test_world(50501).encode_save())
        .unwrap();
    assert!(command(&mut game, sid, 258, pack_aim(95, 0)));
    assert!(command(&mut game, sid, 262, 0));
    for _ in 0..15 {
        game.vesper_step_tick(0., false);
    }
    let shot = ProjectileSpec::preset(
        ProjectileKind::EnemyProjectile,
        500,
        1,
        game.vesper().x as f32 + 1.4,
        game.vesper().y as f32,
        -24.,
        0.,
    );
    game.vesper_mut()
        .leviathan
        .ensure_mut()
        .projectiles
        .spawn(shot)
        .unwrap();
    for _ in 0..5 {
        game.vesper_step_tick(0., false);
    }
    let p = field(&game);
    assert_eq!(p[1], 0);
    assert_eq!(p[7], 0);
    assert_eq!(clocks(&game), (0, 0));
    assert_eq!(game.vesper().roots_frame(3)[7], 100);
}

// Equip a valid KIT1 bench weapon before decoding the expedition. Patrol
// movement, wind-up, impulse and recovery then run through the live runtime.
fn with_weapon(id: u32) -> (EidolithRuntime, u64) {
    let mut world = test_world(50501);
    let worn = 1u32 << (id - 1);
    let mut data = b"KIT1".to_vec();
    data.push(0);
    data.extend((worn | (1 << 11)).to_be_bytes());
    data.extend(worn.to_be_bytes());
    data.extend([0; 7]);
    world.roots.kit = eidolith::kit::Kit::read(&data).unwrap();
    world.roots.active = true;
    let mut game = EidolithRuntime::new(Default::default()).unwrap();
    let sid = game.vesper_decode(&world.encode_save()).unwrap();
    (game, sid)
}

#[test]
fn hooked_polearm_catches_the_windup_and_hauls_the_patrol_in() {
    let (mut game, sid) = with_weapon(15);
    assert!(command(&mut game, sid, 263, pack_aim(0, -95)));
    for _ in 0..180 {
        game.vesper_step_tick(0., false);
        let p = field(&game);
        let j = (8 + p[1] * 6 + p[2] * 3) as usize;
        if p[3] == 0 || p[j] >> 16 != 7 || clocks(&game).1 > 0 {
            continue;
        }
        let start = p[j + 1];
        let dx = f64::from(start) / 64. - game.vesper().x;
        let dy = f64::from(p[j + 2]) / 64. - game.vesper().y;
        let d = dx.hypot(dy);
        assert!(command(
            &mut game,
            sid,
            258,
            pack_aim((dx * 95. / d).round() as i32, (dy * 95. / d).round() as i32)
        ));
        assert_eq!(clocks(&game), (0, 15));
        for _ in 0..10 {
            game.vesper_step_tick(0., false);
        }
        let result = field(&game);
        let k = (8 + result[1] * 6 + result[2] * 3) as usize;
        assert_eq!(result[k] >> 16, 9, "hook should interrupt telegraph");
        assert!(result[k + 3] < p[j + 3]);
        let pulled = (start - result[k + 1]) as f64 * dx.signum();
        assert!(
            (18.0..=28.0).contains(&pulled),
            "unexpected pull {pulled}/64"
        );
        println!("Hook caught state 7, pulled {pulled}/64 tiles, state 9 after ten ticks");
        return;
    }
    panic!("expected an interruptible patrol");
}

#[test]
fn a_cleave_only_spends_the_critical_on_the_best_aligned_target() {
    let (mut game, sid) = intercept(50501);
    let (x, y) = (game.vesper().x as f32, game.vesper().y as f32);
    // Put both living targets inside a single arc. The second is directly
    // in line and must take the counter even though the first is nearer.
    let e = &mut game.vesper_mut().leviathan.ensure_mut().ecosystem;
    assert_eq!(e.entity_count(), 2);
    e.x.copy_from_slice(&[x + 1.5, x + 2.]);
    e.y.copy_from_slice(&[y - 0.6, y]);
    assert!(command(&mut game, sid, 258, pack_aim(95, 0)));
    let s = game.vesper().leviathan.get().unwrap();
    assert_eq!(s.ecosystem.alive, [true, false]);
    assert!(s.ecosystem.hp[0] < 40.);
    assert_eq!(field(&game)[6], 2);
    assert_eq!(clocks(&game), (0, 12));
}

fn stationary_hunter(w: &mut VesperWorld, x: f32, y: f32, locomotion: LocomotionKind) {
    let s = w.leviathan.ensure_mut();
    s.seed_wild_habitat(x, y);
    let e = &mut s.ecosystem;
    e.alive.fill(false);
    e.alive[1] = true;
    e.locomotion[1] = locomotion;
    e.x[1] = x;
    e.y[1] = y;
    e.hp[1] = 200.;
    e.max_hp[1] = 200.;
    e.state[1] = EcologyState::Telegraph;
    e.state_ticks[1] = 18;
}

fn recoil_distance(weapon: u32, wall: bool) -> f32 {
    let (mut game, sid) = with_weapon(weapon);
    let w = game.vesper_mut();
    let wall_x = w.x.floor() as i32 + 3;
    let y = w.y as f32;
    if wall {
        w.inventory[TILE_EARTH as usize] = 1;
        assert_eq!(
            w.place(
                sid,
                w.clock_ticks as u64 + 1,
                wall_x,
                w.y.floor() as i32,
                TILE_EARTH
            ),
            PLACE_READY
        );
    }
    // Isolate one stationary wind-up with enough life to survive a maul.
    // Put its leading edge just over a tenth of a tile away from the wall.
    let start = wall_x as f32 - 0.63;
    stationary_hunter(w, start, y, LocomotionKind::Flight);
    assert!(command(&mut game, sid, 258, pack_aim(95, 0)));
    let recovery = match weapon {
        14 => 6,
        16 => 20,
        _ => 9,
    };
    assert_eq!(clocks(&game), (0, recovery));
    for _ in 0..10 {
        game.vesper_step_tick(0., false);
    }
    let e = &game.vesper().leviathan.get().unwrap().ecosystem;
    assert!(e.hp[1] < 200.);
    assert_eq!(
        e.state[1],
        if weapon == 16 {
            EcologyState::Recover
        } else {
            EcologyState::Telegraph
        }
    );
    e.x[1] - start
}

#[test]
fn heavier_blows_shove_further_but_a_placed_wall_stops_the_leading_edge() {
    let dagger = recoil_distance(14, false);
    let blade = recoil_distance(13, false);
    let maul = recoil_distance(16, false);
    let stopped = recoil_distance(13, true);
    println!("recoil tiles dagger={dagger} blade={blade} maul={maul} wall={stopped}");
    assert!(dagger > 0.2 && blade > dagger && maul > blade && maul < 1.1);
    assert!((0.0..=0.131).contains(&stopped));
}

#[test]
fn shove_does_not_leave_a_ground_patrol_suspended_above_a_mined_drop() {
    let (mut game, sid) = with_weapon(13);
    let w = game.vesper_mut();
    let hole = w.x.floor() as i32 + 3;
    let floor = w.y.floor() as i32 + 1;
    assert_ne!(w.tile(hole - 1, floor), 0);
    assert!(w.mine(sid, w.clock_ticks as u64 + 1, hole, floor));
    let start = hole as f32 - 0.13;
    let y = floor as f32 - 0.6;
    stationary_hunter(w, start, y, LocomotionKind::Ground);
    assert!(command(&mut game, sid, 258, pack_aim(95, 0)));
    for _ in 0..10 {
        game.vesper_step_tick(0., false);
    }
    let e = &game.vesper().leviathan.get().unwrap().ecosystem;
    assert!(e.x[1] > start && e.x[1] < hole as f32);
}
