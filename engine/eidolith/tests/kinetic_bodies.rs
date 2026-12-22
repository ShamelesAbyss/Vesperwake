//! Integration tests for KINETICS 2D rigid-body & swept CCD spine.

use eidolith::kinetic_bodies::{step_bodies_2d, RigidBody2D, Shape2D};
use eidolith::resonance_acoustics::{synthesize_impact_stereo, trace_acoustic_path};
use eidolith::worldforge::cosmogenesis::materials::CosmoMatter;

#[test]
fn high_speed_body_never_tunnels_through_one_tile_floor_and_emits_audio_event() {
    let mut bodies = vec![RigidBody2D {
        id: 1,
        shape: Shape2D::Circle { radius: 0.4 },
        x: 5.0,
        y: 2.0,
        vx: 0.0,
        vy: 180.0, // Extreme downward speed (> 3 tiles per 1/60s step!)
        mass: 1.0,
        restitution: 0.4,
        friction: 0.3,
        on_ground: false,
        submerged: false,
    }];

    // Thin 1-tile-thick stone floor at y = 5
    let world = |_x: i32, y: i32| {
        if y == 5 { CosmoMatter::Stone } else { CosmoMatter::Air }
    };

    let events = step_bodies_2d(&mut bodies, 1.0 / 60.0, 24.0, world);
    assert!(bodies[0].y <= 4.601, "body tunneled through 1-tile floor: y={}", bodies[0].y);
    assert!(!events.is_empty(), "impact must emit a KineticContactEvent");

    // Verify clean Kinetics -> Resonance integration
    let trigger = events[0].to_impact_trigger(10, 5, 2026);
    let path = trace_acoustic_path(trigger.source_x, trigger.source_y, 10, 5, world);
    let pcm = synthesize_impact_stereo(trigger, path, 200);
    assert!(pcm.iter().all(|s| s.is_finite() && s.abs() <= 1.0));
}

#[test]
fn restitution_decays_and_three_box_stack_remains_stable() {
    // 1. Restitution decay
    let mut ball = vec![RigidBody2D {
        id: 10,
        shape: Shape2D::Circle { radius: 0.5 },
        x: 0.0,
        y: 0.0,
        vx: 0.0,
        vy: 0.0,
        mass: 1.0,
        restitution: 0.5,
        friction: 0.1,
        on_ground: false,
        submerged: false,
    }];
    let floor = |_x: i32, y: i32| if y >= 10 { CosmoMatter::Stone } else { CosmoMatter::Air };
    let mut first_bounce_vy = 0.0f32;
    let mut second_bounce_vy = 0.0f32;
    let mut prev_vy = 0.0f32;
    for _ in 0..240 {
        step_bodies_2d(&mut ball, 1.0 / 60.0, 28.0, floor);
        if prev_vy > 0.0 && ball[0].vy < 0.0 {
            if first_bounce_vy == 0.0 {
                first_bounce_vy = ball[0].vy.abs();
            } else if second_bounce_vy == 0.0 {
                second_bounce_vy = ball[0].vy.abs();
            }
        }
        prev_vy = ball[0].vy;
    }
    assert!(first_bounce_vy > second_bounce_vy && second_bounce_vy > 0.0);

    // 2. Three-box vertical stack stability over 120 ticks
    let mut stack = vec![
        RigidBody2D {
            id: 1, shape: Shape2D::Aabb { half_w: 0.5, half_h: 0.5 },
            x: 0.0, y: 9.5, vx: 0.0, vy: 0.0, mass: 1.0, restitution: 0.0, friction: 0.8,
            on_ground: true, submerged: false,
        },
        RigidBody2D {
            id: 2, shape: Shape2D::Aabb { half_w: 0.5, half_h: 0.5 },
            x: 0.0, y: 8.5, vx: 0.0, vy: 0.0, mass: 1.0, restitution: 0.0, friction: 0.8,
            on_ground: false, submerged: false,
        },
        RigidBody2D {
            id: 3, shape: Shape2D::Aabb { half_w: 0.5, half_h: 0.5 },
            x: 0.0, y: 7.5, vx: 0.0, vy: 0.0, mass: 1.0, restitution: 0.0, friction: 0.8,
            on_ground: false, submerged: false,
        },
    ];
    for _ in 0..120 {
        step_bodies_2d(&mut stack, 1.0 / 60.0, 24.0, floor);
    }
    assert!((stack[0].y - 9.5).abs() < 0.05);
    assert!((stack[1].y - 8.5).abs() < 0.05);
    assert!((stack[2].y - 7.5).abs() < 0.05);
    assert!(stack.iter().all(|b| b.x.abs() < 0.01));
}

#[test]
fn fluid_buoyancy_floats_light_body_upward() {
    let mut floater = vec![RigidBody2D {
        id: 5,
        shape: Shape2D::Aabb { half_w: 0.4, half_h: 0.4 },
        x: 0.0,
        y: 8.0,
        vx: 0.0,
        vy: 0.0,
        mass: 0.7, // Lighter than liquid buoyancy ratio (1.65)
        restitution: 0.0,
        friction: 0.2,
        on_ground: false,
        submerged: false,
    }];
    let pool = |_x: i32, y: i32| if y >= 4 { CosmoMatter::Water } else { CosmoMatter::Air };
    for _ in 0..90 {
        step_bodies_2d(&mut floater, 1.0 / 60.0, 24.0, pool);
    }
    assert!(floater[0].y < 5.5, "buoyant body should rise toward water surface, got y={}", floater[0].y);
}

#[test]
fn breakable_links_raycast_triggers_wake_and_ek2d_roundtrip() {
    use eidolith::kinetic_bodies::{
        deserialize_bodies, raycast_tiles, serialize_bodies, solve_breakable_links,
        wake_bodies_near_edit, BreakableLink, TriggerEvent, TriggerTracker, TriggerZone,
    };

    // 1. Breakable link fractures when stretched beyond max_tension
    let mut pair = vec![
        RigidBody2D {
            id: 1, shape: Shape2D::Aabb { half_w: 0.4, half_h: 0.4 },
            x: 0.0, y: 0.0, vx: 0.0, vy: 0.0, mass: 1.0, restitution: 0.0, friction: 0.5,
            on_ground: true, submerged: false,
        },
        RigidBody2D {
            id: 2, shape: Shape2D::Aabb { half_w: 0.4, half_h: 0.4 },
            x: 3.5, y: 0.0, vx: 0.0, vy: 0.0, mass: 1.0, restitution: 0.0, friction: 0.5,
            on_ground: false, submerged: false,
        },
    ];
    let mut links = vec![BreakableLink { body_a: 0, body_b: 1, rest_len: 1.0, max_tension: 1.2, broken: false }];
    let fx = solve_breakable_links(&mut pair, &mut links, 0.5);
    assert!(links[0].broken && fx.len() == 1);

    // 2. Raycast hits nearest solid tile
    let hit = raycast_tiles(0.5, 0.5, 1.0, 0.0, 20.0, |x, _| {
        if x >= 7 { CosmoMatter::Basalt } else { CosmoMatter::Air }
    });
    assert!(matches!(hit, Some((7, _, CosmoMatter::Basalt, _))));

    // 3. Deduplicated TriggerZone enter/exit
    let zones = [TriggerZone { id: 9, x_min: -1.0, y_min: -1.0, x_max: 1.0, y_max: 1.0 }];
    let mut tracker = TriggerTracker::default();
    assert_eq!(tracker.update(&zones, &pair[..1]), vec![TriggerEvent::Enter { zone_id: 9, body_id: 1 }]);
    assert!(tracker.update(&zones, &pair[..1]).is_empty(), "must not duplicate Enter");
    pair[0].x = 5.0;
    assert_eq!(tracker.update(&zones, &pair[..1]), vec![TriggerEvent::Exit { zone_id: 9, body_id: 1 }]);

    // 4. Wake resting body near edit + EK2D save/reopen bit-parity
    assert_eq!(wake_bodies_near_edit(&mut pair, 5, 0, 2.0), 1);
    assert!(!pair[0].on_ground);
    let encoded = serialize_bodies(&pair);
    let decoded = deserialize_bodies(&encoded).expect("valid EK2D");
    assert_eq!(decoded, pair);
    assert!(deserialize_bodies(b"NOPE").is_err());
}
