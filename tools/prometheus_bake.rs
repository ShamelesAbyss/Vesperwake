// SPDX-License-Identifier: Apache-2.0
//! Offline exporter. Kept outside the game and engine crates.
//! Camera and sockets follow EIDOLITH 0.7.0's Demo B. The import step checks
//! the resulting manifest against the original to detect changes in the rig.
#![forbid(unsafe_code)]
use eidolith_prometheus::{
    anima::{
        evaluate_mycelith_pose, export_walk_contacts_json, project_socket_px, MycelithClip,
        MycelithSdf,
    },
    argus::verify_mycelith_walk_pin_drift,
    flora::{generate_tree, FloraEnv, TreeSpecies},
    iconograph::{bake_ortho, pack_atlas, AtlasFrame, BakeConfig, PaletteKind},
    math::{Mat3, Quat, Vec3},
};
use std::{env, fmt::Write, fs, path::PathBuf};

const SIDE: usize = 56;
const SPAN: f32 = 1.95;
const SCALE: f32 = SIDE as f32 / SPAN;
const YAW: f32 = -0.25;

fn portrait() -> BakeConfig {
    BakeConfig {
        width: SIDE,
        height: SIDE,
        supersample: 2,
        eye: Vec3::new(0.0, 0.92, 4.5),
        target: Vec3::new(0.0, 0.72, 0.0),
        world_width: SPAN,
        world_height: SPAN,
        key_dir: Vec3::new(0.48, 0.76, 0.44).normalized(),
        key_color: [1.065, 0.96, 0.865],
        ambient_sky: [0.22, 0.275, 0.48],
        ambient_ground: [0.12, 0.10, 0.18],
        rim_color: [0.34, 0.90, 0.92],
        palette: PaletteKind::Sanctuary,
        enable_dither: true,
        enable_selout: true,
        enable_orphan_cleanup: true,
        glow_enabled: true,
    }
}

fn main() -> std::io::Result<()> {
    let out = PathBuf::from(env::args_os().nth(1).expect("private output directory"));
    fs::create_dir_all(&out)?;
    let cfg = portrait();
    let basis = Mat3::look_at(cfg.eye, cfg.target, Vec3::Y);
    let rot = Quat::from_axis_angle(Vec3::Y, YAW);
    let mut frames = Vec::new();
    let mut probes = String::new();
    let mut dim = Vec::new();
    let (drift, ok) = verify_mycelith_walk_pin_drift(SCALE, 1.5);
    assert!(ok && drift <= 1.5);
    fs::write(out.join("contacts.json"), export_walk_contacts_json(SCALE))?;
    for clip in MycelithClip::ALL {
        for fi in 0..clip.frame_count() {
            let pose = evaluate_mycelith_pose(clip, fi);
            let sdf = MycelithSdf {
                pose: pose.clone(),
                recenter_x: true,
                yaw_rad: YAW,
            };
            let point = |wp: Vec3| {
                let local = rot.rotate_vec(Vec3::new(wp.x - pose.root_world_x, wp.y, wp.z));
                let p = project_socket_px(
                    local,
                    cfg.target,
                    basis.right,
                    basis.up,
                    SPAN,
                    SPAN,
                    SIDE,
                    SIDE,
                );
                [p.x, p.y]
            };
            // The near (+Z) and far (-Z) eye centres match the head ellipsoids
            // in anima.rs. Export blinks explicitly for the gaze highlight.
            let centre = pose.spine.lerp(pose.neck, 0.78);
            let eye = |z| point(centre + Vec3::new(0.165, 0.01, z));
            let (left, right) = (eye(0.078), eye(-0.078));
            writeln!(
                &mut probes,
                "{} {} {:.6} {:.6} {:.6} {:.6} {:.6} {:.6}",
                clip.name(),
                fi,
                pose.root_world_x * SCALE,
                pose.eye_open,
                left[0],
                left[1],
                right[0],
                right[1]
            )
            .unwrap();
            let image = bake_ortho(&sdf, &cfg).sprite;
            // The readability reference stays on the host.
            let unlit = bake_ortho(
                &sdf,
                &BakeConfig {
                    glow_enabled: false,
                    ..portrait()
                },
            )
            .sprite;
            dim.extend_from_slice(&unlit.data);
            frames.push(AtlasFrame {
                name: format!("mycelith_{}_{fi:02}", clip.name()),
                clip: clip.name().into(),
                frame_index: fi,
                facing: "east",
                rect: [0, 0, SIDE, SIDE],
                pivot_px: [28.0, 49.0],
                duration_ms: clip.frame_duration_ms(),
                anchors: vec![
                    ("cap_light", point(pose.cap_tip)),
                    ("head_socket", point(pose.neck)),
                    ("hand_l", point(pose.hand_l)),
                    ("hand_r", point(pose.hand_r)),
                    ("foot_l", point(pose.foot_l)),
                    ("foot_r", point(pose.foot_r)),
                ],
                image,
            });
        }
    }
    assert_eq!(frames.len(), 34);
    let (sheet, manifest) = pack_atlas(&frames, 8, 2);
    fs::write(out.join("mycelith.rgba"), &sheet.data)?;
    fs::write(out.join("mycelith.json"), manifest)?;
    fs::write(out.join("mycelith-dim.rgba"), dim)?;
    fs::write(out.join("eyes.txt"), probes)?;
    println!(
        "MYCELITH_RIG_PASS clips=5 frames={} drift={drift:.5}",
        frames.len()
    );
    // Sapling, wind-twisted cluster and old, humid colony. Vary the actual
    // growth model; use a common camera so their relative scale survives.
    let flora = BakeConfig {
        eye: Vec3::new(1.8, 2.5, 6.4),
        target: Vec3::new(0.0, 1.75, 0.0),
        world_width: 4.72,
        world_height: 4.72,
        key_dir: Vec3::new(0.58, 0.72, 0.38).normalized(),
        key_color: [0.85, 0.92, 1.15],
        ambient_sky: [0.18, 0.20, 0.42],
        ambient_ground: [0.10, 0.08, 0.18],
        rim_color: [0.30, 0.86, 0.92],
        ..portrait()
    };
    let mut fungi = Vec::new();
    for (seed, age, moisture, biomass, wind) in [
        (788, 0.31, 0.58, 0.37, -0.12),
        (541, 0.66, 0.76, 0.68, 0.22),
        (4242, 0.89, 0.97, 0.94, -0.06),
    ] {
        let env = FloraEnv {
            age,
            moisture,
            biomass,
            wind: Vec3::new(wind, 0.0, 0.04),
            light: 0.25 + age * 0.45,
            nutrients: 0.43 + biomass * 0.5,
            ..FloraEnv::default()
        };
        let tree = generate_tree(TreeSpecies::AbyssalMycelium, seed, env);
        fungi.extend_from_slice(&bake_ortho(&tree, &flora).sprite.data);
    }
    fs::write(out.join("fungi.rgba"), fungi)?;
    Ok(())
}
