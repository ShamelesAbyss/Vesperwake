use eidolith::kinetic::{
    step_body, EntityId, FixedStepClock, KinematicBody, MoveIntent, MovementMode, PhysicsParams,
    SolidTileQuery, SpatialGrid, WorldTileCoord,
};

struct FlatFloor {
    floor_y: i64,
    wall_x: Option<i64>,
    ceiling_y: Option<i64>,
}

impl SolidTileQuery for FlatFloor {
    fn is_solid(&self, coord: WorldTileCoord) -> bool {
        if coord.y >= self.floor_y {
            return true;
        }
        if let Some(wx) = self.wall_x {
            if coord.x == wx && coord.y < self.floor_y {
                return true;
            }
        }
        if let Some(cy) = self.ceiling_y {
            if coord.y <= cy {
                return true;
            }
        }
        false
    }
}

fn simulate_at_hz(display_hz: u32, duration_secs: f64) -> (KinematicBody, f32, u64) {
    let mut clock = FixedStepClock::default_60hz();
    let world = FlatFloor {
        floor_y: 10,
        wall_x: Some(20),
        ceiling_y: None,
    };
    let params = PhysicsParams::default();
    let mut body = KinematicBody::new(WorldTileCoord::new(0, 8), 0.4, 0.9);
    let total_ns = (duration_secs * 1_000_000_000.0).round() as u64;
    let frame_dt_ns = 1_000_000_000u64 / u64::from(display_hz);
    let mut elapsed_ns = 0u64;
    let mut min_y_rel = 100.0f32;
    let mut jumped_once = false;

    while elapsed_ns < total_ns {
        let step = frame_dt_ns.min(total_ns - elapsed_ns);
        elapsed_ns += step;
        let (ticks, _) = clock.advance(step);
        for _ in 0..ticks {
            let jump_now = body.on_ground && !jumped_once;
            if jump_now {
                jumped_once = true;
            }
            let intent = MoveIntent {
                move_x: 1.0,
                move_y: 0.0,
                jump_pressed: jump_now,
                jump_held: clock.total_ticks() < 40,
            };
            step_body(&mut body, intent, &params, clock.tick_dt_secs(), &world);
            let rel_y = (body.anchor.y as f32) + body.local_y;
            if rel_y < min_y_rel {
                min_y_rel = rel_y;
            }
        }
    }
    (body, min_y_rel, clock.total_ticks())
}

#[test]
fn refresh_rate_invariance_60_90_120_240_hz() {
    let (b60, apex60, ticks60) = simulate_at_hz(60, 2.0);
    let (b90, apex90, ticks90) = simulate_at_hz(90, 2.0);
    let (b120, apex120, ticks120) = simulate_at_hz(120, 2.0);
    let (b240, apex240, ticks240) = simulate_at_hz(240, 2.0);

    // Every display rate executes the same fixed simulation tick count (±1 boundary rounding).
    for ticks in [ticks90, ticks120, ticks240] {
        assert!((ticks as i64 - ticks60 as i64).abs() <= 1);
    }
    // Identical jump apex across all refresh rates.
    assert!((apex60 - apex90).abs() < 1e-4);
    assert!((apex60 - apex120).abs() < 1e-4);
    assert!((apex60 - apex240).abs() < 1e-4);
    // Final resting horizontal coordinate matches within one tick delta.
    for b in [b90, b120, b240] {
        let (dx, dy) = b.delta_from(&b60).unwrap();
        assert!(dx.abs() <= 0.2, "dx={dx}");
        assert!(dy.abs() < 1e-3, "dy={dy}");
    }
}

#[test]
fn swept_collision_prevents_high_speed_tunneling() {
    let world = FlatFloor {
        floor_y: 20,
        wall_x: Some(5),
        ceiling_y: None,
    };
    let params = PhysicsParams::default();
    let mut body = KinematicBody::new(WorldTileCoord::new(2, 10), 0.4, 0.8);
    body.mode = MovementMode::Flight;
    body.apply_knockback(300.0, 0.0); // 5 tiles per 60Hz tick (far past 1-tile wall at x=5)
    let ev = step_body(&mut body, MoveIntent::default(), &params, 1.0 / 60.0, &world);
    assert!(ev.collided_wall);
    assert!(body.hit_wall_right);
    assert!(body.anchor.x < 5, "body tunneled past wall_x=5: {:?}", body);
}

#[test]
fn extreme_and_negative_coordinates_do_not_overflow_or_lose_precision() {
    let origin = WorldTileCoord::new(-1_000_000_000, 1_000_000_000);
    assert_eq!(origin.chunk_coord(16), Some((-62_500_000, 62_500_000)));
    assert_eq!(origin.chunk_local(16), Some((0, 0)));

    let neg_edge = WorldTileCoord::new(-1, -1);
    assert_eq!(neg_edge.chunk_coord(16), Some((-1, -1)));
    assert_eq!(neg_edge.chunk_local(16), Some((15, 15)));

    let world = FlatFloor {
        floor_y: origin.y + 5,
        wall_x: Some(origin.x + 10),
        ceiling_y: Some(origin.y - 10),
    };
    let mut body = KinematicBody::new(origin, 0.4, 0.8);
    let params = PhysicsParams::default();
    for _ in 0..120 {
        step_body(
            &mut body,
            MoveIntent {
                move_x: 1.0,
                ..Default::default()
            },
            &params,
            1.0 / 60.0,
            &world,
        );
    }
    assert!(body.on_ground);
    assert!(body.hit_wall_right);
    assert_eq!(body.anchor.x, origin.x + 9);
}

#[test]
fn spatial_grid_returns_deterministic_sorted_ids_and_nearest() {
    let mut grid = SpatialGrid::new(16, 64, 16);
    grid.insert(EntityId(42), WorldTileCoord::new(-100, 200));
    grid.insert(EntityId(7), WorldTileCoord::new(-98, 201));
    grid.insert(EntityId(19), WorldTileCoord::new(-98, 201));
    grid.insert(EntityId(3), WorldTileCoord::new(500, 500));

    let mut out = [EntityId(0); 8];
    let n = grid.query_rect(-105, 195, -90, 205, &mut out);
    assert_eq!(n, 3);
    assert_eq!(&out[..n], &[EntityId(7), EntityId(19), EntityId(42)]);

    // Tie-break nearest by lowest EntityId.
    let nearest = grid.find_nearest(WorldTileCoord::new(-98, 201), 5);
    assert_eq!(nearest, Some(EntityId(7)));
}

#[test]
fn fixed_step_clock_bounds_catchup_and_reports_dropped_time() {
    let mut clock = FixedStepClock::new(60, 4);
    let (ticks, alpha) = clock.advance(200_000_000); // 200 ms stall
    assert_eq!(ticks, 4);
    assert!((0.0..=1.0).contains(&alpha));
    assert!(clock.dropped_ns() > 0);
}

#[test]
fn extreme_speed_and_non_finite_knockback_never_tunnel_or_poison() {
    let world = FlatFloor {
        floor_y: 20,
        wall_x: Some(5),
        ceiling_y: None,
    };
    let params = PhysicsParams::default();
    let mut body = KinematicBody::new(WorldTileCoord::new(2, 10), 0.4, 0.8);
    body.mode = MovementMode::Flight;
    // 50,000 tiles/s hits the 64-substep cap; displacement is clamped so per-substep <= max_substep_disp.
    body.apply_knockback(50_000.0, 0.0);
    let ev = step_body(&mut body, MoveIntent::default(), &params, 1.0 / 60.0, &world);
    assert!(ev.collided_wall);
    assert!(body.hit_wall_right);
    assert!(body.anchor.x < 5, "extreme speed tunneled past wall_x=5: {:?}", body);

    // Non-finite velocity must be sanitized cleanly to zero without poisoning position.
    body.vel_x = f32::NAN;
    body.vel_y = f32::INFINITY;
    let before = body.anchor;
    let _ = step_body(&mut body, MoveIntent::default(), &params, 1.0 / 60.0, &world);
    assert!(body.local_x.is_finite() && body.local_y.is_finite());
    assert_eq!(body.vel_x, 0.0);
    assert_eq!(body.vel_y, 0.0);
    assert_eq!(body.anchor, before);
}
