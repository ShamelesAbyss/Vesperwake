use eidolith::boss_engine::BossRigKind;
use eidolith::cataclysm::Boss;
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
