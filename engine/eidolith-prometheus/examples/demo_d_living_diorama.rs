//! Demonstration D — The Living Diorama ("Bioluminescent Fungal Sanctuary")
//! Combines real EIDOLITH `WorldPlan` + `LightingField` + `EcologySim` with
//! CHROMA stone/moss/crystal/water, FLORA Abyssal Mycelium trees, animated
//! ANIMA `Mycelith` inhabitants, floating spores, water reflections, and
//! SONORA adaptive 48 kHz stereo cavern soundscape.

use eidolith::genesis::Size;
use eidolith::resonance_acoustics::write_pcm16_wav;
use eidolith::worldforge::cosmogenesis::descriptor::{ModifierFlags, WorldDescriptor};
use eidolith::worldforge::cosmogenesis::plan::WorldPlan;
use eidolith::worldforge::overdrive::{EcoPatch, LightEmitter, LightRgb, LightingField};
use eidolith_prometheus::anima::{evaluate_mycelith_pose, MycelithClip, MycelithSdf};
use eidolith_prometheus::chroma::{eval_material_uv, MaterialId};
use eidolith_prometheus::daedalus::DioramaSpec;
use eidolith_prometheus::flora::{generate_tree, FloraEnv, TreeSpecies};
use eidolith_prometheus::iconograph::{bake_ortho, BakeConfig, PaletteKind};
use eidolith_prometheus::math::{clamp, fbm2, lerp, to_u8_rgb, SeedRng, TAU, Vec3};
use eidolith_prometheus::png::ImageRgba;
use eidolith_prometheus::sonora::{synthesize_sanctuary_soundscape, SAMPLE_RATE};
use std::env;
use std::fs;
use std::path::PathBuf;

const W: usize = 320;
const H: usize = 180;

fn render_diorama_frame(
    plan: &WorldPlan,
    tree_left: &ImageRgba,
    tree_right: &ImageRgba,
    mycelith_walk: &[ImageRgba],
    mycelith_curious: &[ImageRgba],
    frame_idx: usize,
) -> (ImageRgba, ImageRgba, ImageRgba) {
    let t = frame_idx as f32;
    let pulse = 0.88 + 0.12 * (t * 0.65).sin();
    let mut lit = ImageRgba::new(W, H, [12, 10, 24, 255]);
    let mut light_pass = ImageRgba::new(W, H, [8, 8, 18, 255]);
    let mut depth_pass = ImageRgba::new(W, H, [16, 18, 28, 255]);

    // Real EIDOLITH LightingField for sanctuary colored illumination
    let mut lf = LightingField::new(0, 0, W / 4, H / 4, LightRgb { r: 24, g: 30, b: 56 });
    lf.add_emitter(LightEmitter { id: 1, x: 18, y: 20, color: LightRgb { r: 64, g: 242, b: 224 } });
    lf.add_emitter(LightEmitter { id: 2, x: 60, y: 18, color: LightRgb { r: 168, g: 102, b: 245 } });
    lf.add_emitter(LightEmitter { id: 3, x: 40, y: 31, color: LightRgb { r: 255, g: 214, b: 122 } });
    lf.rebuild_reference(|_, ly| if ly > 36 { 180 } else { 20 });

    let water_y = 148usize;
    let terrain_top_y = |x: usize| -> usize {
        let fx = x as f32 / W as f32;
        let bank = (fx - 0.50).abs();
        let pool_dip = if bank < 0.16 {
            (1.0 - (bank / 0.16)).powf(0.65) * 28.0
        } else {
            0.0
        };
        (134.0 + (fx * 5.0).sin() * 3.0 + pool_dip).round().clamp(118.0, 172.0) as usize
    };
    let floor_base = 136i32;

    // 1. Subterranean cavern backdrop, stalactites, ancient arches & depth fog
    for y in 0..H {
        let fy = y as f32 / H as f32;
        for x in 0..W {
            let fx = x as f32 / W as f32;
            let n = fbm2(fx * 5.0, fy * 5.0, 3, plan.fingerprint) * 0.5 + 0.5;
            // Atmospheric cavern dome gradient
            let mut r = lerp(10.0, 24.0, fy) + n * 10.0;
            let mut g = lerp(12.0, 32.0, fy) + n * 12.0;
            let mut b = lerp(24.0, 56.0, fy) + n * 18.0;

            // Rugged stalactite ceiling
            let arch_wave = ((fx * 3.0 * TAU).cos() * 0.5 + 0.5).powf(2.2);
            let stal = (fx * 27.0).sin().abs().powf(2.6) * 0.08;
            if fy < 0.17 + (1.0 - arch_wave) * 0.13 + n * 0.07 + stal {
                let st = eval_material_uv(MaterialId::AncientStone, fx * 3.0, fy * 3.0, 77, None, None);
                r = st.albedo[0] * 72.0;
                g = st.albedo[1] * 68.0;
                b = st.albedo[2] * 94.0;
                depth_pass.set(x, y, [140, 140, 155, 255]);
            } else {
                depth_pass.set(x, y, [38, 42, 60, 255]);
            }

            // Soft subterranean mist shaft from ceiling opening
            let shaft_d = (fx - 0.50).abs();
            let shaft = (1.0 - (shaft_d / 0.19).clamp(0.0, 1.0)).powf(1.8) * (1.0 - fy * 0.55) * 0.42;
            r += shaft * 68.0 * pulse;
            g += shaft * 158.0 * pulse;
            b += shaft * 172.0 * pulse;

            // Far silhouette ridge from EIDOLITH WorldPlan surface height
            let plan_h = 98.0 + (plan.surface_y(x as i32 - 160) - plan.sea_y) as f32 * 0.12 + fbm2(fx * 9.0, 0.3, 2, 19) * 14.0;
            if y as f32 > plan_h && y < floor_base as usize {
                r = r * 0.55 + 14.0;
                g = g * 0.55 + 16.0;
                b = b * 0.65 + 28.0;
                depth_pass.set(x, y, [78, 84, 108, 255]);
            }

            // Blend EIDOLITH LightingField RGB
            let l = lf.get((x / 4) as i32, (y / 4) as i32);
            light_pass.set(x, y, [l.r, l.g, l.b, 255]);
            r = (r + f32::from(l.r) * 0.14 * pulse).clamp(0.0, 255.0);
            g = (g + f32::from(l.g) * 0.16 * pulse).clamp(0.0, 255.0);
            b = (b + f32::from(l.b) * 0.18 * pulse).clamp(0.0, 255.0);

            lit.set(x, y, [r as u8, g as u8, b as u8, 255]);
        }
    }

    // 2. Hanging bioluminescent spore vines curving gently from the ceiling
    let mut rng = SeedRng::new(2026);
    for i in 0..16 {
        let vx = 18 + (i * 19) + ((rng.next_u64() as usize) % 7);
        let len = 18 + ((rng.next_u64() as usize) % 26);
        let sway = (t * 0.55 + i as f32 * 0.8).sin() * 2.2;
        for vy in 0..len {
            let vfrac = vy as f32 / len.max(1) as f32;
            let curve = (sway * vfrac * vfrac + (vfrac * 3.1).sin() * 0.9).round() as i32;
            let xx = (vx as i32 + curve).clamp(0, W as i32 - 1) as usize;
            let yy = (vy + 6).min(H - 1);
            lit.blend(xx, yy, [42, 128, 132, 195]);
        }
        let tip_y = (len + 6).min(H - 1);
        let tip_x = (vx as i32 + sway.round() as i32).clamp(0, W as i32 - 1) as usize;
        lit.fill_circle(tip_x as i32, tip_y as i32, 2, [104, 248, 234, 110]);
        lit.set(tip_x, tip_y, [218, 255, 248, 255]);
    }

    // 3. Multi-faceted crystal clusters anchored cleanly to terrain banks
    let draw_crystal_shard = |img: &mut ImageRgba, dp: &mut ImageRgba, cx: i32, base_y: i32, h: i32, tilt: f32, col: [u8; 3]| {
        for dy in 0..h {
            let frac = dy as f32 / h.max(1) as f32;
            let half = ((1.0 - frac * 0.92) * 3.6).round() as i32;
            let ox = (dy as f32 * tilt).round() as i32;
            for dx in -half..=half {
                let px = cx + ox + dx;
                let py = base_y - dy;
                if px >= 0 && py >= 0 && px < W as i32 && py < H as i32 {
                    let bright = if dx < 0 { 1.12 } else if dx == 0 { 0.92 } else { 0.62 };
                    img.set(
                        px as usize,
                        py as usize,
                        [
                            (f32::from(col[0]) * bright).min(255.0) as u8,
                            (f32::from(col[1]) * bright).min(255.0) as u8,
                            (f32::from(col[2]) * bright).min(255.0) as u8,
                            255,
                        ],
                    );
                    dp.set(px as usize, py as usize, [175, 180, 198, 255]);
                }
            }
        }
    };
    for (cx, col) in [
        (30usize, [74u8, 224, 236]),
        (110, [96, 242, 224]),
        (286, [186, 114, 252]),
        (212, [112, 248, 212]),
    ] {
        let by = terrain_top_y(cx) as i32 + 2;
        draw_crystal_shard(&mut lit, &mut depth_pass, cx as i32 - 4, by, 10, -0.35, col);
        draw_crystal_shard(&mut lit, &mut depth_pass, cx as i32, by, 16, 0.05, col);
        draw_crystal_shard(&mut lit, &mut depth_pass, cx as i32 + 4, by, 9, 0.42, col);
        lit.fill_circle(cx as i32, by - 7, 10, [col[0], col[1], col[2], 36]);
    }

    // 4. Layered FLORA Abyssal Mycelium trees rooted solidly on the moss banks
    lit.blit_scaled(4, 28, tree_left, 2);
    lit.blit_scaled(196, 26, tree_right, 2);

    // 5. Mossy ancient stone sanctuary terrain & ledges (carves organic basin for pool!)
    for x in 0..W {
        let top_y = terrain_top_y(x);
        let fx = x as f32 / W as f32;
        for y in top_y..H {
            let fy = y as f32 / H as f32;
            let depth = y - top_y;
            let sample = if depth < 5 {
                eval_material_uv(MaterialId::Moss, fx * 6.0, fy * 6.0, 33, None, None)
            } else {
                eval_material_uv(MaterialId::AncientStone, fx * 5.0, fy * 5.0, 55, None, None)
            };
            let shade = if depth < 2 { 1.16 } else { lerp(0.84, 0.34, (depth as f32 / 36.0).clamp(0.0, 1.0)) };
            let c = to_u8_rgb([
                sample.albedo[0] * shade * 0.85,
                sample.albedo[1] * shade * 0.96,
                sample.albedo[2] * shade * 1.08,
            ]);
            lit.set(x, y, [c[0], c[1], c[2], 255]);
            depth_pass.set(x, y, [220, 224, 238, 255]);
        }
    }

    // 6. Animated Mycelith inhabitants planted directly ON the mossy terrain height!
    let walk_x = (66 + frame_idx * 3).min(78);
    let walk_ground_y = terrain_top_y(walk_x + 28) as i32;
    let w_frame = &mycelith_walk[frame_idx % mycelith_walk.len()];
    // Soft oval ground contact shadow anchored directly at foot line
    lit.fill_rect(walk_x + 15, (walk_ground_y - 1) as usize, 26, 3, [8, 12, 16, 130]);
    lit.blit(walk_x as i32, walk_ground_y - 47, w_frame);

    let cur_x = 216usize;
    let cur_ground_y = terrain_top_y(cur_x + 28) as i32;
    let c_frame = &mycelith_curious[frame_idx % mycelith_curious.len()];
    lit.fill_rect(cur_x + 15, (cur_ground_y - 1) as usize, 26, 3, [8, 12, 16, 130]);
    lit.blit(cur_x as i32, cur_ground_y - 47, c_frame);

    // 7. Reflective subterranean bioluminescent water pool clipped STRICTLY inside the stone basin!
    for y in water_y..H {
        let wave_t = (y - water_y) as f32;
        for x in 106..214 {
            // Only render water where terrain basin dips below water surface!
            if y >= terrain_top_y(x) {
                continue;
            }
            let ripple = ((wave_t * 0.65 + t * 0.9 + x as f32 * 0.08).sin() * 2.0).round() as i32;
            let src_y = water_y.saturating_sub(y - water_y + 1).clamp(0, H - 1);
            let src_x = (x as i32 + ripple).clamp(0, W as i32 - 1) as usize;
            let refl = lit.get(src_x, src_y);
            let caust = eval_material_uv(
                MaterialId::Water,
                x as f32 / 64.0 + t * 0.01,
                y as f32 / 64.0,
                91,
                None,
                None,
            );
            let r = lerp(f32::from(refl[0]) * 0.45, caust.albedo[0] * 175.0, 0.42);
            let g = lerp(f32::from(refl[1]) * 0.62, caust.albedo[1] * 215.0, 0.42);
            let b = lerp(f32::from(refl[2]) * 0.78, caust.albedo[2] * 240.0, 0.42);
            let sheen = if y == water_y { 42.0 } else { 0.0 };
            lit.set(
                x,
                y,
                [
                    clamp(r + sheen * 0.6, 0.0, 255.0) as u8,
                    clamp(g + sheen, 0.0, 255.0) as u8,
                    clamp(b + sheen * 1.1, 0.0, 255.0) as u8,
                    255,
                ],
            );
        }
    }

    // 8. Drifting bioluminescent spores
    let mut srng = SeedRng::new(777);
    for i in 0..28 {
        let bx = srng.range(16.0, (W - 16) as f32);
        let by = srng.range(24.0, 146.0);
        let sx = (bx + (t * 0.45 + i as f32 * 1.3).sin() * 6.0).round() as i32;
        let sy = (by - t * 1.2 + i as f32 * 3.0).rem_euclid(132.0) as i32 + 16;
        if sx >= 0 && sy >= 0 && sx < W as i32 && sy < H as i32 {
            let col = if i % 3 == 0 { [252, 226, 128] } else { [96, 250, 232] };
            lit.fill_circle(sx, sy, 2, [col[0], col[1], col[2], 64]);
            lit.set(sx as usize, sy as usize, [238, 255, 250, 255]);
        }
    }

    (lit, light_pass, depth_pass)
}

fn main() {
    let out_dir = PathBuf::from(env::args().nth(1).unwrap_or_else(|| "evidence".into()));
    fs::create_dir_all(&out_dir).expect("create evidence dir");

    let plan = WorldPlan::build(WorldDescriptor::new(Size::Tiny, 20261230, ModifierFlags::FAULT_SEASON));

    // Pre-bake two unique FLORA Abyssal Mycelium trees driven by EIDOLITH EcoPatch
    let patch_l = EcoPatch { patch_id: 1, moisture: 860, light: 740, nutrients: 820, canopy: 600, biomass: 880, dormant: false, last_tick: 10 };
    let patch_r = EcoPatch { patch_id: 2, moisture: 780, light: 690, nutrients: 760, canopy: 550, biomass: 810, dormant: false, last_tick: 10 };
    let tl = generate_tree(TreeSpecies::AbyssalMycelium, 3101, FloraEnv::from_eco_patch(&patch_l, 0.88, Vec3::new(0.06, 0.0, 0.0), Vec3::new(0.3, 0.9, 0.2)));
    let tr = generate_tree(TreeSpecies::AbyssalMycelium, 3209, FloraEnv::from_eco_patch(&patch_r, 0.76, Vec3::new(-0.05, 0.0, 0.0), Vec3::new(-0.25, 0.9, 0.2)));
    let t_cfg = BakeConfig {
        width: 60,
        height: 60,
        supersample: 2,
        eye: Vec3::new(1.5, 2.3, 6.0),
        target: Vec3::new(0.0, 1.65, 0.0),
        world_width: 4.3,
        world_height: 4.3,
        palette: PaletteKind::Sanctuary,
        ..BakeConfig::default()
    };
    let tree_left = bake_ortho(&tl, &t_cfg).sprite;
    let tree_right = bake_ortho(&tr, &t_cfg).sprite;

    // Pre-bake animated Mycelith frames
    let c_cfg = BakeConfig {
        width: 56,
        height: 56,
        supersample: 2,
        eye: Vec3::new(0.0, 0.92, 4.5),
        target: Vec3::new(0.0, 0.72, 0.0),
        world_width: 1.95,
        world_height: 1.95,
        palette: PaletteKind::Sanctuary,
        ..BakeConfig::default()
    };
    let walk_frames: Vec<ImageRgba> = (0..MycelithClip::Walk.frame_count())
        .map(|i| bake_ortho(&MycelithSdf { pose: evaluate_mycelith_pose(MycelithClip::Walk, i), recenter_x: true, yaw_rad: -0.25 }, &c_cfg).sprite)
        .collect();
    let curious_frames: Vec<ImageRgba> = (0..MycelithClip::Curious.frame_count())
        .map(|i| bake_ortho(&MycelithSdf { pose: evaluate_mycelith_pose(MycelithClip::Curious, i), recenter_x: true, yaw_rad: 2.85 }, &c_cfg).sprite)
        .collect();

    // Render 4 animation frames of the Living Diorama
    let mut seq = Vec::new();
    let mut hero_light = ImageRgba::new(W, H, [0, 0, 0, 255]);
    let mut hero_depth = ImageRgba::new(W, H, [0, 0, 0, 255]);
    for fi in 0..4 {
        let (lit, lp, dp) = render_diorama_frame(&plan, &tree_left, &tree_right, &walk_frames, &curious_frames, fi);
        if fi == 1 {
            hero_light = lp;
            hero_depth = dp;
        }
        seq.push(lit);
    }

    // Native + 3x crisp display hero
    seq[1].write_png(&out_dir.join("demo_d_sanctuary_native.png")).expect("write native");
    seq[1].upscale_nearest(3).write_png(&out_dir.join("demo_d_sanctuary_hero.png")).expect("write hero");

    // 3-panel triptych (Lit | LightingField | Depth)
    let mut trip = ImageRgba::new(W * 3 + 24, H + 44, [12, 12, 20, 255]);
    trip.draw_text(14, 12, "BIOLUMINESCENT FUNGAL SANCTUARY: LIT | LUMEN FIELD | DEPTH", 2, [148, 244, 232, 255]);
    trip.blit(6, 36, &seq[1]);
    trip.blit(12 + W as i32, 36, &hero_light);
    trip.blit(18 + (W * 2) as i32, 36, &hero_depth);
    trip.write_png(&out_dir.join("demo_d_sanctuary_triptych.png")).expect("write triptych");

    // 4-frame motion strip
    let mut strip = ImageRgba::new((W / 2 + 8) * 4 + 16, H / 2 + 44, [12, 12, 20, 255]);
    strip.draw_text(14, 12, "LIVING DIORAMA SEQUENCE (WALK + SPORES + WATER SHIMMER)", 1, [218, 234, 246, 255]);
    for (i, f) in seq.iter().enumerate() {
        let px = 8 + i * (W / 2 + 8);
        for y in 0..(H / 2) {
            for x in 0..(W / 2) {
                strip.set(px + x, 32 + y, f.get(x * 2, y * 2));
            }
        }
    }
    strip.write_png(&out_dir.join("demo_d_sanctuary_frames_strip.png")).expect("write strip");

    // Viewport aspect framing comparison (Desktop mockup, NOT physical device measurement!)
    let mut vp = ImageRgba::new(620, 240, [14, 15, 22, 255]);
    vp.draw_text(14, 10, "DESKTOP FRAMING PREVIEW (NOT PHYSICAL DEVICE DATA)", 1, [244, 206, 122, 255]);
    vp.draw_text(16, 30, "NARROW (140X180 CROP)", 1, [196, 218, 236, 255]);
    for y in 0..H {
        for x in 0..140 {
            vp.set(16 + x, 46 + y, seq[1].get(90 + x, y));
        }
    }
    vp.stroke_rect(15, 45, 142, H + 2, [96, 198, 216, 255]);
    vp.draw_text(196, 30, "WIDE FOLD-LIKE (320X180 FULL)", 1, [196, 218, 236, 255]);
    vp.blit(196, 46, &seq[1]);
    vp.stroke_rect(195, 45, W + 2, H + 2, [96, 198, 216, 255]);
    vp.write_png(&out_dir.join("demo_d_viewport_comparison.png")).expect("write viewport cmp");

    // Adaptive stereo 48 kHz soundscape
    let wav = synthesize_sanctuary_soundscape(6000, 20261230);
    write_pcm16_wav(&out_dir.join("demo_d_sanctuary_soundscape.wav"), &wav, SAMPLE_RATE).expect("write soundscape");

    let spec = DioramaSpec {
        title: "bioluminescent_fungal_sanctuary",
        world_seed: 20261230,
        native_width: W,
        native_height: H,
        display_scale: 3,
        audio_duration_ms: 6000,
    };
    fs::write(out_dir.join("demo_d_spec.json"), spec.to_json()).expect("write diorama spec");

    println!("DEMO_D_LIVING_DIORAMA_PASS native={}x{} display={}x{} audio_ms=6000", W, H, W * 3, H * 3);
}
