//! Integration tests for Creator Content Pack (`ContentPackV1`) validation and
//! proving two distinct game rulesets run on the same unchanged engine core.

use eidolith::content_pack::{ContentPackV1, MaterialOverride, CONTENT_PACK_SCHEMA_V1};
use eidolith::kinetic_bodies::{step_bodies_2d, RigidBody2D, Shape2D};
use eidolith::worldforge::cosmogenesis::materials::CosmoMatter;

#[test]
fn content_pack_validation_rejects_bad_inputs() {
    let bad_ver = ContentPackV1 {
        schema_version: 99,
        pack_id: "bad".into(),
        gravity_y: 24.0,
        buoyancy_scale: 1.0,
        material_overrides: vec![],
    };
    assert!(bad_ver.validate().is_err());

    let nan_grav = ContentPackV1 {
        schema_version: CONTENT_PACK_SCHEMA_V1,
        pack_id: "nan".into(),
        gravity_y: f32::NAN,
        buoyancy_scale: 1.0,
        material_overrides: vec![],
    };
    assert!(nan_grav.validate().is_err());

    let dup_mat = ContentPackV1 {
        schema_version: CONTENT_PACK_SCHEMA_V1,
        pack_id: "dup".into(),
        gravity_y: 24.0,
        buoyancy_scale: 1.0,
        material_overrides: vec![
            MaterialOverride { matter: CosmoMatter::Stone, albedo: [1, 2, 3], density: 100 },
            MaterialOverride { matter: CosmoMatter::Stone, albedo: [4, 5, 6], density: 120 },
        ],
    };
    assert!(dup_mat.validate().is_err());
}

#[test]
fn two_distinct_game_rulesets_diverge_cleanly_on_same_core() {
    let low_grav_crystal = ContentPackV1 {
        schema_version: CONTENT_PACK_SCHEMA_V1,
        pack_id: "low_gravity_crystal_world".into(),
        gravity_y: 8.0,
        buoyancy_scale: 1.2,
        material_overrides: vec![MaterialOverride {
            matter: CosmoMatter::Stone,
            albedo: [140, 120, 235],
            density: 160,
        }],
    };
    let heavy_cavern = ContentPackV1 {
        schema_version: CONTENT_PACK_SCHEMA_V1,
        pack_id: "heavy_dense_cavern".into(),
        gravity_y: 36.0,
        buoyancy_scale: 0.8,
        material_overrides: vec![MaterialOverride {
            matter: CosmoMatter::Stone,
            albedo: [96, 62, 52],
            density: 240,
        }],
    };

    assert!(low_grav_crystal.validate().is_ok());
    assert!(heavy_cavern.validate().is_ok());
    assert_ne!(low_grav_crystal.digest(), heavy_cavern.digest());
    assert_ne!(
        low_grav_crystal.resolve_albedo(CosmoMatter::Stone, [100, 100, 100]),
        heavy_cavern.resolve_albedo(CosmoMatter::Stone, [100, 100, 100])
    );

    let make_body = || {
        vec![RigidBody2D {
            id: 1,
            shape: Shape2D::Circle { radius: 0.4 },
            x: 0.0,
            y: 0.0,
            vx: 0.0,
            vy: 0.0,
            mass: 1.0,
            restitution: 0.0,
            friction: 0.2,
            on_ground: false,
            submerged: false,
        }]
    };
    let mut b_low = make_body();
    let mut b_heavy = make_body();
    for _ in 0..20 {
        step_bodies_2d(&mut b_low, 1.0 / 60.0, low_grav_crystal.gravity_y, |_, _| CosmoMatter::Air);
        step_bodies_2d(&mut b_heavy, 1.0 / 60.0, heavy_cavern.gravity_y, |_, _| CosmoMatter::Air);
    }
    assert!(b_heavy[0].y > b_low[0].y * 3.0, "heavy ruleset must accelerate dramatically faster");
}
