use eidolith::kinetic::{EntityId, SpatialGrid, WorldTileCoord};
use eidolith::kinetics_v2::{
    BodyDesc2D, Collider2D, FluidSample2D, GrappleConstraint2D, Hitbox2D, HitboxKind,
    KineticsConfig2D, KineticsWorld2D, MovingPlatform2D, PlatformMotion, RopeChain2D,
    TerrainQuery2D, TileSurface2D, BODY_FLAG_FALLING_OBJECT, BODY_FLAG_GRAVITY_ENABLED,
    BODY_FLAG_GROUNDED,
};
use std::collections::BTreeMap;

#[derive(Default)]
struct TestTerrain {
    tiles: BTreeMap<(i32, i32), TileSurface2D>,
    fluids: BTreeMap<(i32, i32), FluidSample2D>,
}

impl TerrainQuery2D for TestTerrain {
    fn surface(&self, tx: i32, ty: i32) -> TileSurface2D {
        self.tiles.get(&(tx, ty)).copied().unwrap_or(TileSurface2D::Empty)
    }

    fn fluid(&self, tx: i32, ty: i32) -> Option<FluidSample2D> {
        self.fluids.get(&(tx, ty)).copied()
    }
}

#[test]
fn spatial_grid_bucket_culling_matches_exact_set() {
    let mut grid = SpatialGrid::new(4, 256, 256);
    for i in 0..200i64 {
        grid.insert(
            EntityId(i as u32),
            WorldTileCoord::new((i * 3) - 150, ((i * 7) % 100) - 50),
        );
    }
    let mut out = [EntityId(0); 256];
    let n = grid.query_rect(-12, -10, 12, 10, &mut out);
    let mut expected = Vec::new();
    for i in 0..200i64 {
        let x = (i * 3) - 150;
        let y = ((i * 7) % 100) - 50;
        if (-12..=12).contains(&x) && (-10..=10).contains(&y) {
            expected.push(EntityId(i as u32));
        }
    }
    assert_eq!(&out[..n], &expected[..]);
    let nearest = grid.find_nearest(WorldTileCoord::new(0, 0), 8);
    assert!(nearest.is_some());
}

#[test]
fn anti_tunneling_at_45_tiles_per_sec() {
    let mut terrain = TestTerrain::default();
    for y in -10..=10 {
        terrain.tiles.insert((10, y), TileSurface2D::Solid);
    }
    let mut world = KineticsWorld2D::new(KineticsConfig2D::default(), 16);
    let mut d = BodyDesc2D::dynamic(6.0, 2.0, Collider2D::Circle { radius: 0.25 }, 1.0);
    d.vx = 45.0;
    d.flags = 0; // no gravity
    let h = world.spawn(d);
    for _ in 0..20 {
        world.step(1.0 / 60.0, &terrain);
    }
    let (x, _) = world.position(h).unwrap();
    assert!(x < 10.0, "body tunneled through 1-tile wall: x={x}");
}

#[test]
fn slope_walk_and_one_way_drop_through() {
    let mut terrain = TestTerrain::default();
    terrain.tiles.insert((0, 5), TileSurface2D::Solid);
    terrain.tiles.insert((1, 4), TileSurface2D::SlopeUpRight45);
    terrain.tiles.insert((2, 3), TileSurface2D::OneWayTop);
    terrain.tiles.insert((2, 7), TileSurface2D::Solid);

    let mut world = KineticsWorld2D::new(KineticsConfig2D::default(), 16);
    let h = world.spawn(BodyDesc2D::dynamic(
        1.5,
        3.2,
        Collider2D::Aabb { half_w: 0.35, half_h: 0.5 },
        1.0,
    ));
    for _ in 0..30 {
        world.step(1.0 / 60.0, &terrain);
    }
    let (_, y_slope) = world.position(h).unwrap();
    assert!(y_slope > 3.5 && y_slope < 4.6, "unexpected slope rest y={y_slope}");

    let p = world.spawn(BodyDesc2D::dynamic(
        2.5,
        2.2,
        Collider2D::Aabb { half_w: 0.35, half_h: 0.45 },
        1.0,
    ));
    for _ in 0..30 {
        world.step(1.0 / 60.0, &terrain);
    }
    let (_, y_plat) = world.position(p).unwrap();
    assert!((y_plat - 2.55).abs() < 0.15, "did not land on one-way platform: y={y_plat}");
    world.trigger_drop_through(p, 15);
    for _ in 0..60 {
        world.step(1.0 / 60.0, &terrain);
    }
    let (_, y_drop) = world.position(p).unwrap();
    assert!(y_drop > 6.0, "drop-through failed: y={y_drop}");
}

#[test]
fn moving_platform_carries_rider_and_momentum_conserved() {
    let terrain = TestTerrain::default();
    let mut world = KineticsWorld2D::new(KineticsConfig2D::default(), 16);
    world.platforms.push(MovingPlatform2D {
        id: 1,
        x: 0.0,
        y: 5.0,
        prev_x: 0.0,
        prev_y: 5.0,
        half_w: 2.0,
        half_h: 0.35,
        one_way: false,
        motion: PlatformMotion::LinearLoop {
            ax: 0.0,
            ay: 5.0,
            bx: 10.0,
            by: 5.0,
            speed: 4.0,
        },
        time_acc: 0.0,
    });
    let rider = world.spawn(BodyDesc2D::dynamic(
        0.0,
        4.1,
        Collider2D::Aabb { half_w: 0.35, half_h: 0.5 },
        1.0,
    ));
    for _ in 0..60 {
        world.step(1.0 / 60.0, &terrain);
    }
    let (rx, ry) = world.position(rider).unwrap();
    assert!(rx > 2.5 && (ry - 4.15).abs() < 0.2, "rider not carried: ({rx}, {ry})");

    // Elastic head-on momentum conservation check
    let mut w2 = KineticsWorld2D::new(KineticsConfig2D::default(), 8);
    let mut da = BodyDesc2D::dynamic(0.0, 0.0, Collider2D::Circle { radius: 0.5 }, 2.0);
    da.vx = 6.0;
    da.restitution = 1.0;
    da.friction = 0.0;
    da.linear_drag = 0.0;
    da.flags = 0;
    let mut db = BodyDesc2D::dynamic(3.0, 0.0, Collider2D::Circle { radius: 0.5 }, 1.0);
    db.vx = -3.0;
    db.restitution = 1.0;
    db.friction = 0.0;
    db.linear_drag = 0.0;
    db.flags = 0;
    let a = w2.spawn(da);
    let b = w2.spawn(db);
    let p_before = 2.0 * 6.0 + 1.0 * (-3.0);
    for _ in 0..40 {
        w2.step(1.0 / 60.0, &terrain);
    }
    let va = w2.velocity(a).unwrap().0;
    let vb = w2.velocity(b).unwrap().0;
    let p_after = 2.0 * va + 1.0 * vb;
    assert!((p_after - p_before).abs() < 0.05, "momentum drift: {p_before} vs {p_after}");
}

#[test]
fn grapple_pendulum_buoyancy_rope_hitbox_and_codec() {
    let mut terrain = TestTerrain::default();
    for y in 4..=12 {
        for x in -4..=4 {
            terrain.fluids.insert((x, y), FluidSample2D {
                density: 1.5,
                viscosity: 1.2,
                flow_x: 0.0,
                flow_y: 0.0,
                surface_y: 4.0,
            });
        }
    }
    let mut world = KineticsWorld2D::new(KineticsConfig2D::default(), 16);
    // Light floater should reach equilibrium near water surface y=4.0
    let mut floater = BodyDesc2D::dynamic(0.0, 8.0, Collider2D::Circle { radius: 0.4 }, 0.8);
    floater.volume = 1.2;
    let fh = world.spawn(floater);
    for _ in 0..180 {
        world.step(1.0 / 60.0, &terrain);
    }
    let (_, fy) = world.position(fh).unwrap();
    assert!(fy < 5.5, "buoyancy failed to lift body: y={fy}");

    // Pendulum swing conserves radius and sweeps smoothly across lowest point
    let empty = TestTerrain::default();
    let mut pend = KineticsWorld2D::new(KineticsConfig2D::default(), 8);
    let mut pd = BodyDesc2D::dynamic(5.0, 0.0, Collider2D::Circle { radius: 0.25 }, 1.0);
    pd.linear_drag = 0.0;
    pd.flags = BODY_FLAG_GRAVITY_ENABLED;
    let ph = pend.spawn(pd);
    pend.grapples.push(GrappleConstraint2D::new(ph, 0.0, 0.0, 5.0));
    let mut min_x = 100.0f32;
    for _ in 0..120 {
        pend.step(1.0 / 60.0, &empty);
        let (x, y) = pend.position(ph).unwrap();
        let r = (x * x + y * y).sqrt();
        assert!((r - 5.0).abs() < 0.25, "tether radius drifted: r={r}");
        min_x = min_x.min(x);
    }
    assert!(min_x < -2.0, "pendulum did not swing across bottom: min_x={min_x}");

    // Rope fracture & EK2V2 codec roundtrip
    let mut rope = RopeChain2D::straight(7, 0.0, 0.0, 0.0, 4.0, 4, 0.8);
    rope.nodes[4].x += 5.0; // over-stretch
    rope.step(1.0 / 60.0, 10.0, 4);
    assert!(rope.broken, "rope should fracture under excessive stretch");

    let mut box_world = KineticsWorld2D::new(KineticsConfig2D::default(), 8);
    let b1 = box_world.spawn(BodyDesc2D::dynamic(1.0, 1.0, Collider2D::Aabb { half_w: 0.5, half_h: 0.5 }, 1.0));
    let b2 = box_world.spawn(BodyDesc2D::dynamic(1.4, 1.0, Collider2D::Aabb { half_w: 0.5, half_h: 0.5 }, 1.0));
    box_world.hitboxes.add(Hitbox2D {
        id: 10,
        body: b1,
        kind: HitboxKind::AttackBox,
        offset_x: 0.0,
        offset_y: 0.0,
        half_w: 0.5,
        half_h: 0.5,
        damage_scale: 1.0,
        enabled: true,
    });
    box_world.hitboxes.add(Hitbox2D {
        id: 11,
        body: b2,
        kind: HitboxKind::Hurtbox,
        offset_x: 0.0,
        offset_y: 0.0,
        half_w: 0.5,
        half_h: 0.5,
        damage_scale: 1.0,
        enabled: true,
    });
    let mut overlaps = Vec::new();
    box_world.hitboxes.query_overlaps(&box_world, &mut overlaps);
    assert_eq!(overlaps.len(), 1);

    // Falling object sleep
    let mut sleep_terrain = TestTerrain::default();
    sleep_terrain.tiles.insert((0, 3), TileSurface2D::Solid);
    let mut fall_w = KineticsWorld2D::new(KineticsConfig2D::default(), 4);
    let mut fd = BodyDesc2D::dynamic(0.5, 2.0, Collider2D::Aabb { half_w: 0.4, half_h: 0.4 }, 1.0);
    fd.flags |= BODY_FLAG_FALLING_OBJECT;
    let fo = fall_w.spawn(fd);
    for _ in 0..90 {
        fall_w.step(1.0 / 60.0, &sleep_terrain);
    }
    assert!((fall_w.flags(fo).unwrap() & BODY_FLAG_GROUNDED) != 0);
    assert!(fall_w.is_sleeping(fo));

    let encoded = box_world.save_bytes();
    let decoded = KineticsWorld2D::load_bytes(&encoded, KineticsConfig2D::default()).unwrap();
    assert_eq!(decoded.body_count(), 2);
    assert_eq!(decoded.position(b1), box_world.position(b1));
}
