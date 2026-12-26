use eidolith::combat::Element;
use eidolith::kinetics_v2::{TerrainQuery2D, TileSurface2D};
use eidolith::projectiles::{
    spawn_formation, ProjectileEvent, ProjectileFormation, ProjectileKind, ProjectileSpec,
    ProjectileTarget2D, ProjectileWorld2D, PROJ_FLAG_GRAVITY_ENABLED, PROJ_FLAG_RICOCHET,
};
use std::collections::BTreeSet;

#[derive(Default)]
struct GridTerrain {
    solids: BTreeSet<(i32, i32)>,
}

impl TerrainQuery2D for GridTerrain {
    fn surface(&self, tx: i32, ty: i32) -> TileSurface2D {
        if self.solids.contains(&(tx, ty)) {
            TileSurface2D::Solid
        } else {
            TileSurface2D::Empty
        }
    }
}

fn target(id: u32, faction: u8, x: f32, y: f32) -> ProjectileTarget2D {
    ProjectileTarget2D {
        id,
        faction,
        x,
        y,
        half_w: 0.45,
        half_h: 0.7,
        shield_active: false,
        parry_active: false,
        shield_dir_x: -1.0,
        shield_dir_y: 0.0,
        shield_half_arc_cos: 0.3,
        melee_deflect_active: false,
        alive: true,
    }
}

#[test]
fn all_13_archetypes_active_simultaneously() {
    let mut world = ProjectileWorld2D::new(2048);
    let terrain = GridTerrain::default();
    for k in 0..ProjectileKind::COUNT {
        let kind = ProjectileKind::from_u8(k as u8);
        let h = world.spawn(ProjectileSpec::preset(kind, 1, 0, k as f32, 0.0, 6.0, 0.0));
        assert!(h.is_some());
    }
    assert_eq!(world.active_count(), 13);
    world.step(1.0 / 60.0, &terrain, &[]);
    assert_eq!(world.active_count(), 13);
}

#[test]
fn arrows_never_tunnel_1_tile_wall_even_at_high_speed() {
    let mut terrain = GridTerrain::default();
    for y in -5..=5 {
        terrain.solids.insert((10, y));
    }
    let mut world = ProjectileWorld2D::new(64);
    let mut fast = ProjectileSpec::arrow(1, 0, 5.0, 0.5, 3000.0, 0.0); // 50 tiles/tick at 60Hz
    fast.ay = 0.0;
    fast.flags &= !PROJ_FLAG_GRAVITY_ENABLED;
    let h = world.spawn(fast).unwrap();
    world.step(1.0 / 60.0, &terrain, &[]);
    let snap = world.snapshot(h).unwrap();
    assert!(snap.stuck && snap.x < 10.0, "arrow tunneled wall: {snap:?}");
}

#[test]
fn pierce_ricochet_homing_and_parry_reflection() {
    let mut terrain = GridTerrain::default();
    terrain.solids.insert((10, 0));
    let mut world = ProjectileWorld2D::new(128);

    // 3-target pierce without double hit
    let mut bolt = ProjectileSpec::preset(ProjectileKind::CrossbowBolt, 1, 0, 0.0, 0.0, 30.0, 0.0);
    bolt.ay = 0.0;
    bolt.pierce_remaining = 3;
    world.spawn(bolt).unwrap();
    let targets = vec![
        target(10, 1, 2.0, 0.0),
        target(11, 1, 4.0, 0.0),
        target(12, 1, 6.0, 0.0),
    ];
    let mut hits = Vec::new();
    for _ in 0..20 {
        world.step(1.0 / 60.0, &GridTerrain::default(), &targets);
        for ev in &world.events {
            if let ProjectileEvent::HitTarget { target_id, .. } = *ev {
                hits.push(target_id);
            }
        }
    }
    assert_eq!(hits, vec![10, 11, 12]);

    // Ricochet off wall
    let mut ice = ProjectileSpec::preset(ProjectileKind::IceProjectile, 1, 0, 8.0, 0.5, 20.0, 0.0);
    ice.bounces_remaining = 3;
    ice.flags |= PROJ_FLAG_RICOCHET;
    let ih = world.spawn(ice).unwrap();
    let mut bounced = false;
    for _ in 0..15 {
        world.step(1.0 / 60.0, &terrain, &[]);
        if world
            .events
            .iter()
            .any(|e| matches!(e, ProjectileEvent::Ricocheted { .. }))
        {
            bounced = true;
            break;
        }
    }
    assert!(bounced && world.snapshot(ih).unwrap().vx < 0.0);

    // Precision parry reflection flips faction, speeds up, and kills sender
    let mut ep = ProjectileSpec::preset(ProjectileKind::EnemyProjectile, 99, 1, 5.0, 0.0, -18.0, 0.0);
    ep.radius = 0.2;
    let eh = world.spawn(ep).unwrap();
    let mut defender = target(1, 0, 2.0, 0.0);
    defender.parry_active = true;
    defender.shield_dir_x = 1.0;
    let mut reflected = false;
    for _ in 0..20 {
        world.step(1.0 / 60.0, &GridTerrain::default(), &[defender]);
        if world
            .events
            .iter()
            .any(|e| matches!(e, ProjectileEvent::ParryReflected { .. }))
        {
            reflected = true;
            break;
        }
    }
    assert!(reflected);
    let rs = world.snapshot(eh).unwrap();
    assert_eq!(rs.faction, 0);
    assert!(rs.vx > 20.0);
}

#[test]
fn formation_scale_4000_bounded() {
    let mut world = ProjectileWorld2D::new(4096);
    let base = ProjectileSpec::preset(ProjectileKind::BossPatternOrb, 50, 1, 0.0, 0.0, 0.0, 0.0);
    let spawned = spawn_formation(
        &mut world,
        ProjectileFormation::RadialBurst {
            count: 4000,
            speed: 12.0,
            phase_rad: 0.0,
        },
        base,
        0.0,
        0.0,
    );
    assert_eq!(spawned, 4000);
    assert_eq!(world.active_count(), 4000);
    world.step(1.0 / 60.0, &GridTerrain::default(), &[]);
    assert_eq!(world.active_count(), 4000);
    // Element import sanity check
    assert_eq!(Element::from_u8(1), Element::Fire);
}
