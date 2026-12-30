//! Demonstration B — The First Creature (`Mycelith`)
//! Renders construction breakdown (SDF / 15-bone skeleton / normals / depth /
//! emission / glow-off vs final pixel art), 4-direction turnaround, packed
//! production sprite atlas across 5 animations with 2px gutters + Atelier JSON
//! manifest, annotated walk-cycle contact-pin strip, Atelier `contacts.json`,
//! and 48 kHz stereo creature audio.

use eidolith::resonance_acoustics::{write_pcm16_wav, AcousticPath};
use eidolith_prometheus::anima::{
    evaluate_mycelith_pose, export_walk_contacts_json, project_socket_px, MycelithClip,
    MycelithSdf,
};
use eidolith_prometheus::argus::{
    measure_silhouette_quality, measure_temporal_stability, verify_mycelith_walk_pin_drift,
};
use eidolith_prometheus::chroma::MaterialId;
use eidolith_prometheus::daedalus::CreatureSpec;
use eidolith_prometheus::iconograph::{pack_atlas, AtlasFrame, BakeConfig, PaletteKind};
use eidolith_prometheus::math::{Mat3, Vec3};
use eidolith_prometheus::png::ImageRgba;
use eidolith_prometheus::sonora::{
    stamp_stereo, synthesize_modal_impact, synthesize_mycelith_voice, MycelithVoiceKind,
    SAMPLE_RATE,
};
use std::env;
use std::fs;
use std::path::PathBuf;

const FRAME_SIZE: usize = 56;
const WORLD_SPAN: f32 = 1.95;
const SCALE_PX_PER_M: f32 = FRAME_SIZE as f32 / WORLD_SPAN;

fn creature_bake_cfg(glow_enabled: bool) -> BakeConfig {
    BakeConfig {
        width: FRAME_SIZE,
        height: FRAME_SIZE,
        supersample: 2,
        eye: Vec3::new(0.0, 0.92, 4.5),
        target: Vec3::new(0.0, 0.72, 0.0),
        world_width: WORLD_SPAN,
        world_height: WORLD_SPAN,
        key_dir: Vec3::new(0.48, 0.76, 0.44).normalized(),
        key_color: [1.05, 0.98, 0.88],
        ambient_sky: [0.22, 0.26, 0.46],
        ambient_ground: [0.12, 0.10, 0.18],
        rim_color: [0.34, 0.90, 0.92],
        palette: PaletteKind::Sanctuary,
        enable_dither: true,
        enable_selout: true,
        enable_orphan_cleanup: true,
        glow_enabled,
    }
}

fn draw_bone_overlay(pose_sdf: &MycelithSdf, cfg: &BakeConfig, bg: [u8; 4]) -> ImageRgba {
    let mut img = ImageRgba::new(cfg.width, cfg.height, bg);
    let basis = Mat3::look_at(cfg.eye, cfg.target, Vec3::Y);
    let rot = eidolith_prometheus::math::Quat::from_axis_angle(Vec3::Y, pose_sdf.yaw_rad);
    let proj = |wp: Vec3| -> (i32, i32) {
        let mut p = wp;
        if pose_sdf.recenter_x {
            p.x -= pose_sdf.pose.root_world_x;
        }
        let rp = rot.rotate_vec(p);
        let rel = rp - cfg.target;
        let x = ((rel.dot(basis.right) / cfg.world_width + 0.5) * cfg.width as f32).round() as i32;
        let y = ((0.5 - rel.dot(basis.up) / cfg.world_height) * cfg.height as f32).round() as i32;
        (x, y)
    };
    for (a, b) in pose_sdf.pose.bone_segments() {
        let (x0, y0) = proj(a);
        let (x1, y1) = proj(b);
        img.draw_line(x0, y0, x1, y1, [92, 236, 224, 255]);
        img.fill_circle(x0, y0, 1, [252, 220, 118, 255]);
        img.fill_circle(x1, y1, 1, [252, 220, 118, 255]);
    }
    img
}

fn main() {
    let out_dir = PathBuf::from(env::args().nth(1).unwrap_or_else(|| "evidence".into()));
    fs::create_dir_all(&out_dir).expect("create evidence dir");

    let cfg_on = creature_bake_cfg(true);
    let cfg_off = creature_bake_cfg(false);

    // 1. Construction breakdown sheet
    let hero_pose = evaluate_mycelith_pose(MycelithClip::Curious, 2);
    let hero_sdf = MycelithSdf { pose: hero_pose, recenter_x: true, yaw_rad: -0.45 };
    let skel_img = draw_bone_overlay(&hero_sdf, &cfg_on, [18, 20, 34, 255]);
    let bake_on = eidolith_prometheus::iconograph::bake_ortho(&hero_sdf, &cfg_on);
    let bake_off = eidolith_prometheus::iconograph::bake_ortho(&hero_sdf, &cfg_off);

    let sc = 3usize;
    let cw = FRAME_SIZE * sc + 12;
    let ch = FRAME_SIZE * sc + 38;
    let mut sheet = ImageRgba::new(cw * 6 + 24, ch + 44, [14, 15, 24, 255]);
    sheet.draw_text(18, 12, "DEMO B: MYCELITH - 15-BONE RIG & ICONOGRAPH BREAKDOWN", 2, [148, 244, 232, 255]);
    let panels: [(&str, &ImageRgba); 6] = [
        ("1. 15-BONE RIG", &skel_img),
        ("2. 3D LIT ORTHO", &bake_on.lit_hires),
        ("3. NORMALS", &bake_on.normal_view),
        ("4. EMISSION", &bake_on.emission_view),
        ("5. GLOW OFF", &bake_off.sprite),
        ("6. FINAL SPRITE", &bake_on.sprite),
    ];
    for (i, (lbl, img)) in panels.iter().enumerate() {
        let px = 12 + i * cw;
        let py = 36;
        sheet.fill_rect(px, py, cw - 6, ch, [20, 22, 34, 255]);
        sheet.stroke_rect(px, py, cw - 6, ch, [68, 86, 114, 255]);
        sheet.blit_scaled((px + 3) as i32, (py + 26) as i32, img, sc);
        sheet.draw_text(px + 8, py + 10, lbl, 1, [218, 234, 246, 255]);
    }
    sheet.write_png(&out_dir.join("demo_b_mycelith_construction.png")).expect("write construction");

    // 1b. Concise Before / After ICONOGRAPH comparison (unstyled raw ortho vs final pixel art)
    let mut ba = ImageRgba::new(cw * 2 + 24, ch + 44, [14, 15, 24, 255]);
    ba.draw_text(16, 12, "BEFORE / AFTER: RAW ORTHO VS ICONOGRAPH PIXEL ART", 1, [148, 244, 232, 255]);
    for (i, (lbl, img)) in [
        ("BEFORE: RAW 3D LIT ORTHO", &bake_on.lit_hires),
        ("AFTER: OKLAB + SEL-OUT", &bake_on.sprite),
    ]
    .iter()
    .enumerate()
    {
        let px = 12 + i * cw;
        let py = 36;
        ba.fill_rect(px, py, cw - 6, ch, [20, 22, 34, 255]);
        ba.stroke_rect(px, py, cw - 6, ch, [68, 86, 114, 255]);
        ba.blit_scaled((px + 3) as i32, (py + 26) as i32, img, sc);
        ba.draw_text(px + 8, py + 10, lbl, 1, [218, 234, 246, 255]);
    }
    ba.write_png(&out_dir.join("before_after_iconograph.png")).expect("write before/after");

    // 2. 4-Direction turnaround
    let mut turn = ImageRgba::new(cw * 4 + 24, ch + 44, [14, 15, 24, 255]);
    turn.draw_text(18, 12, "MYCELITH 4-DIRECTION ORTHOGRAPHIC TURNAROUND", 2, [224, 238, 248, 255]);
    for (i, (lbl, yaw)) in [
        ("EAST (+X)", 0.0f32),
        ("SOUTH (+Z)", -std::f32::consts::FRAC_PI_2),
        ("WEST (-X)", std::f32::consts::PI),
        ("NORTH (-Z)", std::f32::consts::FRAC_PI_2),
    ]
    .iter()
    .enumerate()
    {
        let sdf = MycelithSdf {
            pose: evaluate_mycelith_pose(MycelithClip::Idle, 1),
            recenter_x: true,
            yaw_rad: *yaw,
        };
        let b = eidolith_prometheus::iconograph::bake_ortho(&sdf, &cfg_on);
        let px = 12 + i * cw;
        let py = 36;
        turn.fill_rect(px, py, cw - 6, ch, [22, 20, 38, 255]);
        turn.stroke_rect(px, py, cw - 6, ch, [74, 92, 118, 255]);
        turn.blit_scaled((px + 3) as i32, (py + 26) as i32, &b.sprite, sc);
        turn.draw_text(px + 8, py + 8, lbl, 2, [218, 234, 246, 255]);
    }
    turn.write_png(&out_dir.join("demo_b_mycelith_turnaround.png")).expect("write turnaround");

    // 3. Full 5-clip production sprite atlas (34 frames) + manifest
    let basis = Mat3::look_at(cfg_on.eye, cfg_on.target, Vec3::Y);
    let mut atlas_frames = Vec::new();
    let mut walk_images = Vec::new();
    let mut walk_poses = Vec::new();

    for &clip in &MycelithClip::ALL {
        for fi in 0..clip.frame_count() {
            let pose = evaluate_mycelith_pose(clip, fi);
            let sdf = MycelithSdf { pose: pose.clone(), recenter_x: true, yaw_rad: -0.25 };
            let baked = eidolith_prometheus::iconograph::bake_ortho(&sdf, &cfg_on);

            let rot = eidolith_prometheus::math::Quat::from_axis_angle(Vec3::Y, -0.25);
            let sock = |wp: Vec3| -> [f32; 2] {
                let p = rot.rotate_vec(Vec3::new(wp.x - pose.root_world_x, wp.y, wp.z));
                let sp = project_socket_px(p, cfg_on.target, basis.right, basis.up, WORLD_SPAN, WORLD_SPAN, FRAME_SIZE, FRAME_SIZE);
                [sp.x, sp.y]
            };

            if clip == MycelithClip::Walk {
                walk_images.push(baked.sprite.clone());
                walk_poses.push(pose.clone());
            }

            atlas_frames.push(AtlasFrame {
                name: format!("mycelith_{}_{:02}", clip.name(), fi),
                clip: clip.name().to_string(),
                frame_index: fi,
                facing: "east",
                rect: [0, 0, FRAME_SIZE, FRAME_SIZE],
                pivot_px: [FRAME_SIZE as f32 * 0.5, 49.0],
                duration_ms: clip.frame_duration_ms(),
                anchors: vec![
                    ("cap_light", sock(pose.cap_tip)),
                    ("head_socket", sock(pose.neck)),
                    ("hand_l", sock(pose.hand_l)),
                    ("hand_r", sock(pose.hand_r)),
                    ("foot_l", sock(pose.foot_l)),
                    ("foot_r", sock(pose.foot_r)),
                ],
                image: baked.sprite,
            });
        }
    }

    let (atlas, manifest) = pack_atlas(&atlas_frames, 8, 2);
    atlas.write_png(&out_dir.join("demo_b_mycelith_atlas.png")).expect("write atlas");
    fs::write(out_dir.join("demo_b_mycelith_manifest.json"), manifest).expect("write manifest");

    // 4. Annotated walk-cycle strip proving fixed floor & world-locked feet
    let strip_sc = 2usize;
    let cell_w = FRAME_SIZE * strip_sc + 6;
    let strip_h = FRAME_SIZE * strip_sc + 56;
    let mut strip = ImageRgba::new(cell_w * walk_images.len() + 24, strip_h + 44, [14, 15, 24, 255]);
    strip.draw_text(18, 12, "WALK CYCLE: CONTACT-PINNED 2-BONE IK (WORLD FLOOR REF)", 2, [148, 244, 232, 255]);
    let floor_y = 36 + 24 + (48 * strip_sc);
    for (i, img) in walk_images.iter().enumerate() {
        let px = 12 + i * cell_w;
        strip.fill_rect(px, 36, cell_w - 4, strip_h, [20, 22, 34, 255]);
        strip.stroke_rect(px, 36, cell_w - 4, strip_h, [60, 74, 98, 255]);
        strip.blit_scaled((px + 2) as i32, 60, img, strip_sc);
        // Fixed floor line
        strip.draw_line((px + 2) as i32, floor_y as i32, (px + cell_w - 6) as i32, floor_y as i32, [244, 198, 86, 255]);
        let active = walk_poses[i].contacts.first().map(|c| if c.limb == "foot_l" { "L PLANT" } else { "R PLANT" }).unwrap_or("SWING");
        strip.draw_text(px + 8, 44, active, 1, [142, 238, 222, 255]);
    }
    strip.write_png(&out_dir.join("demo_b_mycelith_walk_strip.png")).expect("write walk strip");

    // 5. Atelier-compliant contacts.json + DAEDALUS spec
    let contacts_json = export_walk_contacts_json(SCALE_PX_PER_M);
    fs::write(out_dir.join("demo_b_mycelith_contacts.json"), contacts_json).expect("write contacts");

    let spec = CreatureSpec {
        name: "mycelith",
        seed: 20261230,
        bone_count: 15,
        frame_size: FRAME_SIZE,
        gutter_px: 2,
        scale_px_per_m: SCALE_PX_PER_M,
        clips: &["idle", "walk", "curious", "forage_interact", "defend_spore_burst"],
    };
    fs::write(out_dir.join("demo_b_spec.json"), spec.to_json()).expect("write creature spec");

    // 6. Audio showcase (footsteps + curious chirp + spore burst)
    let mut audio = vec![0.0f32; (SAMPLE_RATE as usize * 3) * 2];
    let path = AcousticPath {
        distance: 5.0, occlusion_gain: 0.85, enclosure: 0.72, brightness: 0.80, pan: 0.0, occluded_tiles: 0,
    };
    for i in 0..4 {
        let s = synthesize_modal_impact(MaterialId::Moss, 0.9, path, 200, 10 + i);
        stamp_stereo(&mut audio, &s, 200 + i as u32 * 420, 0.75);
    }
    stamp_stereo(&mut audio, &synthesize_mycelith_voice(MycelithVoiceKind::CuriousChirp, 0.0, 42), 1850, 0.82);
    stamp_stereo(&mut audio, &synthesize_mycelith_voice(MycelithVoiceKind::SporeBurst, 0.0, 99), 2320, 0.78);
    write_pcm16_wav(&out_dir.join("demo_b_mycelith_audio.wav"), &audio, SAMPLE_RATE).expect("write wav");

    let sil = measure_silhouette_quality(&bake_on.sprite);
    let churn = measure_temporal_stability(&walk_images);
    let (drift, drift_ok) = verify_mycelith_walk_pin_drift(SCALE_PX_PER_M, 1.5);
    println!(
        "DEMO_B_MYCELITH_PASS frames={} atlas={}x{} orphans={} contrast={:.2} walk_churn={:.3} pin_drift_px={:.6} drift_ok={}",
        atlas_frames.len(),
        atlas.width,
        atlas.height,
        sil.orphan_pixels,
        sil.contrast_ratio,
        churn,
        drift,
        drift_ok
    );
}
