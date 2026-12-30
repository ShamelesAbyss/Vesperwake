//! ICONOGRAPH — Priority 3D-to-2D Pixel-Art Baking Pipeline.
//!
//! Renders SDF scenes through a world-texel-snapped orthographic camera into a
//! rich G-buffer (lit, albedo, normal, depth, mat_id, emission, alpha) using
//! majority-vote supersampling, then applies deliberate pixel-art artistry:
//! OKLab palette quantization, material-aware Bayer 4x4 ordered dithering,
//! hue-shifted selective outlines ("sel-out"), orphan-pixel cleanup, optional
//! glow-off previewing, and 2px extruded-gutter sprite atlas packing.

use crate::math::{clamp, lerp, luminance_u8, oklab_dist_sq, srgb_u8_to_oklab, to_u8_rgb, Mat3, Vec3};
use crate::morphos::{ambient_occlusion, raymarch, sdf_normal, soft_shadow, SdfScene};
use crate::png::ImageRgba;

/// Curated artistic pixel-art palettes with cool shadows & luminous accents.
#[derive(Clone, Copy, Debug)]
pub enum PaletteKind {
    Forest,
    Sanctuary,
}

impl PaletteKind {
    pub fn colors(self) -> &'static [[u8; 3]] {
        match self {
            Self::Forest => &[
                [20, 18, 28], [38, 28, 36], [62, 42, 40], [92, 62, 46], [128, 86, 60], [166, 118, 82],
                [22, 42, 34], [34, 68, 46], [50, 98, 56], [76, 134, 68], [116, 172, 78], [168, 208, 102],
                [46, 56, 64], [74, 88, 96], [114, 132, 138], [162, 182, 184],
                [88, 54, 42], [136, 92, 54], [186, 140, 74], [224, 192, 116],
                [38, 72, 74], [60, 110, 102], [96, 152, 132], [146, 198, 172],
            ],
            Self::Sanctuary => &[
                [14, 12, 26], [28, 22, 46], [48, 34, 72], [78, 48, 108], [118, 72, 152], [164, 108, 196],
                [44, 34, 46], [76, 58, 66], [116, 90, 92], [162, 132, 122], [208, 182, 162], [238, 220, 196],
                [18, 56, 68], [28, 96, 106], [48, 152, 152], [78, 206, 192], [128, 242, 226], [204, 255, 244],
                [148, 98, 52], [208, 158, 72], [248, 218, 116], [255, 246, 196],
                [26, 48, 38], [46, 86, 58], [78, 132, 76], [128, 182, 98],
                [66, 26, 62], [118, 42, 94],
            ],
        }
    }
}

/// Configuration for an ICONOGRAPH orthographic pixel-art bake.
#[derive(Clone, Debug)]
pub struct BakeConfig {
    pub width: usize,
    pub height: usize,
    /// Supersamples per axis (`2` = 2x2 = 4 rays per pixel; `1` = fastest preview).
    pub supersample: usize,
    pub eye: Vec3,
    pub target: Vec3,
    pub world_width: f32,
    pub world_height: f32,
    pub key_dir: Vec3,
    pub key_color: [f32; 3],
    pub ambient_sky: [f32; 3],
    pub ambient_ground: [f32; 3],
    pub rim_color: [f32; 3],
    pub palette: PaletteKind,
    pub enable_dither: bool,
    pub enable_selout: bool,
    pub enable_orphan_cleanup: bool,
    /// Toggle bioluminescent emission (`false` produces Atelier glow-off preview).
    pub glow_enabled: bool,
}

impl Default for BakeConfig {
    fn default() -> Self {
        Self {
            width: 64,
            height: 64,
            supersample: 2,
            eye: Vec3::new(0.0, 1.4, 6.0),
            target: Vec3::new(0.0, 0.9, 0.0),
            world_width: 2.8,
            world_height: 2.8,
            key_dir: Vec3::new(0.55, 0.72, 0.42).normalized(),
            key_color: [1.05, 0.96, 0.84],
            ambient_sky: [0.22, 0.28, 0.44],
            ambient_ground: [0.12, 0.10, 0.16],
            rim_color: [0.32, 0.76, 0.86],
            palette: PaletteKind::Sanctuary,
            enable_dither: true,
            enable_selout: true,
            enable_orphan_cleanup: true,
            glow_enabled: true,
        }
    }
}

/// Complete multi-channel orthographic G-buffer plus final stylized pixel-art sprite.
#[derive(Clone, Debug)]
pub struct BakeOutput {
    pub width: usize,
    pub height: usize,
    pub lit_hires: ImageRgba,
    pub normal_view: ImageRgba,
    pub depth_view: ImageRgba,
    pub mat_view: ImageRgba,
    pub emission_view: ImageRgba,
    pub sprite: ImageRgba,
    pub mat_ids: Vec<u8>,
    pub depths: Vec<f32>,
}

const BAYER_4X4: [[f32; 4]; 4] = [
    [-0.5000,  0.0000, -0.3750,  0.1250],
    [ 0.2500, -0.2500,  0.3750, -0.1250],
    [-0.3125,  0.1875, -0.4375,  0.0625],
    [ 0.4375, -0.0625,  0.3125, -0.1875],
];

fn nearest_palette_color(rgb: [u8; 3], palette: &[[u8; 3]], pal_lab: &[[f32; 3]]) -> [u8; 3] {
    let lab = srgb_u8_to_oklab(rgb);
    let mut best_i = 0usize;
    let mut best_d = f32::INFINITY;
    for (i, &pl) in pal_lab.iter().enumerate() {
        let d = oklab_dist_sq(lab, pl);
        if d < best_d {
            best_d = d;
            best_i = i;
        }
    }
    palette[best_i]
}

fn mat_debug_color(mat: u8) -> [u8; 3] {
    match mat {
        0 => [16, 18, 28],
        3 => [146, 98, 62],
        4 => [86, 188, 92],
        6 => [84, 240, 232],
        9 => [168, 92, 224],
        _ => [180, 186, 200],
    }
}

/// Execute the full ICONOGRAPH orthographic 3D-to-2D pixel-art baking pipeline.
pub fn bake_ortho<S: SdfScene>(scene: &S, cfg: &BakeConfig) -> BakeOutput {
    let w = cfg.width.max(4);
    let h = cfg.height.max(4);
    let ss = cfg.supersample.max(1);
    let basis = Mat3::look_at(cfg.eye, cfg.target, Vec3::Y);
    let texel_w = cfg.world_width / w as f32;
    let texel_h = cfg.world_height / h as f32;

    let mut lit_hires = ImageRgba::new(w, h, [0, 0, 0, 0]);
    let mut normal_view = ImageRgba::new(w, h, [16, 18, 28, 255]);
    let mut depth_view = ImageRgba::new(w, h, [16, 18, 28, 255]);
    let mut mat_view = ImageRgba::new(w, h, [16, 18, 28, 255]);
    let mut emission_view = ImageRgba::new(w, h, [12, 12, 20, 255]);
    let mut mat_ids = vec![0u8; w * h];
    let mut depths = vec![f32::INFINITY; w * h];

    let max_dist = (cfg.eye - cfg.target).length() + cfg.world_width * 2.5 + 4.0;
    let mut min_z = f32::INFINITY;
    let mut max_z = f32::NEG_INFINITY;

    for py in 0..h {
        for px in 0..w {
            let mut hit_count = 0usize;
            let mut sum_rgb = [0.0f32; 3];
            let mut sum_emit = [0.0f32; 3];
            let mut best_t = f32::INFINITY;
            let mut best_norm = Vec3::Y;
            let mut best_mat = 0u8;

            for sy in 0..ss {
                for sx in 0..ss {
                    let fx = (px as f32 + (sx as f32 + 0.5) / ss as f32) / w as f32 - 0.5;
                    let fy = 0.5 - (py as f32 + (sy as f32 + 0.5) / ss as f32) / h as f32;
                    let ro = cfg.eye
                        + basis.right * (fx * cfg.world_width)
                        + basis.up * (fy * cfg.world_height);
                    let rd = basis.forward;

                    if let Some(res) = raymarch(scene, ro, rd, 0.05, max_dist, 96, 0.008, 0.85) {
                        let n = sdf_normal(scene, res.pos, 0.012);
                        let ao = ambient_occlusion(scene, res.pos, n, 0.45);
                        let sh = soft_shadow(scene, res.pos + n * 0.02, cfg.key_dir, 4.0, 6.0);
                        let ndl = n.dot(cfg.key_dir).max(0.0);
                        let hemi = n.y * 0.5 + 0.5;
                        let rim = (1.0 - n.dot(-rd).max(0.0)).powf(2.6) * 0.55;

                        let amb_r = lerp(cfg.ambient_ground[0], cfg.ambient_sky[0], hemi) * ao;
                        let amb_g = lerp(cfg.ambient_ground[1], cfg.ambient_sky[1], hemi) * ao;
                        let amb_b = lerp(cfg.ambient_ground[2], cfg.ambient_sky[2], hemi) * ao;

                        let key_f = ndl * (0.35 + 0.65 * sh);
                        let tint = res.hit.tint;
                        let emit = if cfg.glow_enabled { res.hit.emissive } else { 0.0 };

                        let r = tint[0] * (amb_r + cfg.key_color[0] * key_f)
                            + cfg.rim_color[0] * rim
                            + tint[0] * emit * 0.92;
                        let g = tint[1] * (amb_g + cfg.key_color[1] * key_f)
                            + cfg.rim_color[1] * rim
                            + tint[1] * emit * 0.92;
                        let b = tint[2] * (amb_b + cfg.key_color[2] * key_f)
                            + cfg.rim_color[2] * rim
                            + tint[2] * emit * 0.92;

                        sum_rgb[0] += r;
                        sum_rgb[1] += g;
                        sum_rgb[2] += b;
                        sum_emit[0] += tint[0] * emit;
                        sum_emit[1] += tint[1] * emit;
                        sum_emit[2] += tint[2] * emit;
                        hit_count += 1;

                        if res.t < best_t {
                            best_t = res.t;
                            best_norm = n;
                            best_mat = res.hit.mat_id;
                        }
                    }
                }
            }

            let idx = py * w + px;
            // Majority-vote coverage for razor-sharp silhouettes
            if hit_count * 2 >= ss * ss && hit_count > 0 {
                let inv = 1.0 / hit_count as f32;
                let rgb = to_u8_rgb([sum_rgb[0] * inv, sum_rgb[1] * inv, sum_rgb[2] * inv]);
                let em = to_u8_rgb([sum_emit[0] * inv, sum_emit[1] * inv, sum_emit[2] * inv]);
                lit_hires.set(px, py, [rgb[0], rgb[1], rgb[2], 255]);
                emission_view.set(px, py, [em[0], em[1], em[2], 255]);
                normal_view.set(
                    px,
                    py,
                    [
                        (clamp(best_norm.x * 0.5 + 0.5, 0.0, 1.0) * 255.0) as u8,
                        (clamp(best_norm.y * 0.5 + 0.5, 0.0, 1.0) * 255.0) as u8,
                        (clamp(best_norm.z * 0.5 + 0.5, 0.0, 1.0) * 255.0) as u8,
                        255,
                    ],
                );
                let mc = mat_debug_color(best_mat);
                mat_view.set(px, py, [mc[0], mc[1], mc[2], 255]);
                mat_ids[idx] = best_mat;
                depths[idx] = best_t;
                min_z = min_z.min(best_t);
                max_z = max_z.max(best_t);
            }
        }
    }

    // Normalize depth visualization
    let z_span = (max_z - min_z).max(0.1);
    for py in 0..h {
        for px in 0..w {
            let d = depths[py * w + px];
            if d.is_finite() {
                let v = (clamp(1.0 - (d - min_z) / z_span, 0.0, 1.0) * 235.0 + 20.0) as u8;
                depth_view.set(px, py, [v, v, (v as u16 + 10).min(255) as u8, 255]);
            }
        }
    }

    // Stage 2: Deliberate pixel-art palette quantization + material-aware dithering
    let palette = cfg.palette.colors();
    let pal_lab: Vec<[f32; 3]> = palette.iter().map(|&c| srgb_u8_to_oklab(c)).collect();
    let mut sprite = ImageRgba::new(w, h, [0, 0, 0, 0]);
    for py in 0..h {
        for px in 0..w {
            let src = lit_hires.get(px, py);
            if src[3] == 0 {
                continue;
            }
            let mat = mat_ids[py * w + px];
            let mut same_mat_neighbors = true;
            if px > 0 && mat_ids[py * w + px - 1] != mat { same_mat_neighbors = false; }
            if px + 1 < w && mat_ids[py * w + px + 1] != mat { same_mat_neighbors = false; }
            if py > 0 && mat_ids[(py - 1) * w + px] != mat { same_mat_neighbors = false; }
            if py + 1 < h && mat_ids[(py + 1) * w + px] != mat { same_mat_neighbors = false; }

            let dither = if cfg.enable_dither && same_mat_neighbors {
                BAYER_4X4[py & 3][px & 3] * 14.0
            } else {
                0.0
            };
            let adj = [
                clamp(f32::from(src[0]) + dither, 0.0, 255.0).round() as u8,
                clamp(f32::from(src[1]) + dither, 0.0, 255.0).round() as u8,
                clamp(f32::from(src[2]) + dither, 0.0, 255.0).round() as u8,
            ];
            let q = nearest_palette_color(adj, palette, &pal_lab);
            sprite.set(px, py, [q[0], q[1], q[2], 255]);
        }
    }

    // Stage 3: Orphan-pixel alpha cleanup (remove isolated 1-pixel specks)
    if cfg.enable_orphan_cleanup {
        let copy = sprite.clone();
        for py in 0..h {
            for px in 0..w {
                if copy.get(px, py)[3] == 0 {
                    continue;
                }
                let mut neigh = 0u8;
                for (dx, dy) in [(-1i32, 0i32), (1, 0), (0, -1), (0, 1)] {
                    let nx = px as i32 + dx;
                    let ny = py as i32 + dy;
                    if nx >= 0 && ny >= 0 && nx < w as i32 && ny < h as i32
                        && copy.get(nx as usize, ny as usize)[3] > 0
                    {
                        neigh += 1;
                    }
                }
                if neigh == 0 {
                    sprite.set(px, py, [0, 0, 0, 0]);
                }
            }
        }
    }

    // Stage 4: Hue-shifted selective outline ("sel-out")
    if cfg.enable_selout {
        let copy = sprite.clone();
        let depth_thresh = texel_w.max(texel_h) * 6.5;
        for py in 0..h {
            for px in 0..w {
                let c = copy.get(px, py);
                if c[3] == 0 {
                    // Exterior 1-px silhouette outline tinted toward cool indigo
                    let mut adj_px = None;
                    for (dx, dy) in [(-1i32, 0i32), (1, 0), (0, -1), (0, 1)] {
                        let nx = px as i32 + dx;
                        let ny = py as i32 + dy;
                        if nx >= 0 && ny >= 0 && nx < w as i32 && ny < h as i32 {
                            let nc = copy.get(nx as usize, ny as usize);
                            if nc[3] > 0 {
                                adj_px = Some(nc);
                                break;
                            }
                        }
                    }
                    if let Some(a) = adj_px {
                        let outline = [
                            (f32::from(a[0]) * 0.24 + 14.0).clamp(0.0, 255.0) as u8,
                            (f32::from(a[1]) * 0.22 + 12.0).clamp(0.0, 255.0) as u8,
                            (f32::from(a[2]) * 0.28 + 26.0).clamp(0.0, 255.0) as u8,
                            255,
                        ];
                        sprite.set(px, py, outline);
                    }
                } else {
                    // Subtle internal depth crease darkening for volumetric clarity
                    let my_d = depths[py * w + px];
                    let my_lum = luminance_u8([c[0], c[1], c[2]]);
                    let mut sharp_crease = false;
                    for (dx, dy) in [(0i32, 1i32), (1, 0)] {
                        let nx = px as i32 + dx;
                        let ny = py as i32 + dy;
                        if nx >= 0 && ny >= 0 && nx < w as i32 && ny < h as i32 {
                            let nd = depths[ny as usize * w + nx as usize];
                            if nd.is_finite() && my_d.is_finite() && (nd - my_d) > depth_thresh {
                                sharp_crease = true;
                            }
                        }
                    }
                    if sharp_crease && my_lum > 0.22 {
                        sprite.set(
                            px,
                            py,
                            [
                                (f32::from(c[0]) * 0.68) as u8,
                                (f32::from(c[1]) * 0.66) as u8,
                                (f32::from(c[2]) * 0.78) as u8,
                                255,
                            ],
                        );
                    }
                }
            }
        }
    }

    BakeOutput {
        width: w,
        height: h,
        lit_hires,
        normal_view,
        depth_view,
        mat_view,
        emission_view,
        sprite,
        mat_ids,
        depths,
    }
}

/// Entry describing one packed sprite frame with Atelier-compliant metadata.
#[derive(Clone, Debug)]
pub struct AtlasFrame {
    pub name: String,
    pub clip: String,
    pub frame_index: usize,
    pub facing: &'static str,
    pub rect: [usize; 4], // [x, y, w, h]
    pub pivot_px: [f32; 2],
    pub duration_ms: u32,
    pub anchors: Vec<(&'static str, [f32; 2])>,
    pub image: ImageRgba,
}

/// Pack frames into a row-major straight-alpha atlas with edge-extruded gutters (`gutter_px`).
pub fn pack_atlas(frames: &[AtlasFrame], columns: usize, gutter_px: usize) -> (ImageRgba, String) {
    let cols = columns.max(1);
    let rows = (frames.len() + cols - 1) / cols;
    let fw = frames.first().map(|f| f.image.width).unwrap_or(1);
    let fh = frames.first().map(|f| f.image.height).unwrap_or(1);
    let cell_w = fw + gutter_px * 2;
    let cell_h = fh + gutter_px * 2;
    let mut atlas = ImageRgba::new(cols * cell_w, rows * cell_h, [0, 0, 0, 0]);

    let mut entries = Vec::with_capacity(frames.len());
    for (i, frame) in frames.iter().enumerate() {
        let col = i % cols;
        let row = i / cols;
        let ox = col * cell_w + gutter_px;
        let oy = row * cell_h + gutter_px;
        // Copy pixels
        for y in 0..frame.image.height {
            for x in 0..frame.image.width {
                atlas.set(ox + x, oy + y, frame.image.get(x, y));
            }
        }
        // Extrude gutters from adjacent edge pixels per Atelier HANDOFF.md
        if gutter_px > 0 {
            for y in 0..frame.image.height {
                let left = frame.image.get(0, y);
                let right = frame.image.get(frame.image.width - 1, y);
                for g in 1..=gutter_px {
                    atlas.set(ox - g, oy + y, left);
                    atlas.set(ox + frame.image.width - 1 + g, oy + y, right);
                }
            }
            for x in 0..frame.image.width {
                let top = frame.image.get(x, 0);
                let bot = frame.image.get(x, frame.image.height - 1);
                for g in 1..=gutter_px {
                    atlas.set(ox + x, oy - g, top);
                    atlas.set(ox + x, oy + frame.image.height - 1 + g, bot);
                }
            }
        }

        let anchors_json: Vec<String> = frame
            .anchors
            .iter()
            .map(|(k, p)| format!("\"{k}\": [{:.2}, {:.2}]", p[0], p[1]))
            .collect();
        entries.push(format!(
            "    {{\n      \"name\": \"{}\",\n      \"clip\": \"{}\",\n      \"frame_index\": {},\n      \"facing\": \"{}\",\n      \"rect\": [{}, {}, {}, {}],\n      \"pivot_px\": [{:.2}, {:.2}],\n      \"duration_ms\": {},\n      \"anchors\": {{{}}}\n    }}",
            frame.name,
            frame.clip,
            frame.frame_index,
            frame.facing,
            ox,
            oy,
            frame.image.width,
            frame.image.height,
            frame.pivot_px[0],
            frame.pivot_px[1],
            frame.duration_ms,
            anchors_json.join(", ")
        ));
    }

    let manifest = format!(
        "{{\n  \"origin\": \"top_left\",\n  \"alpha_mode\": \"straight\",\n  \"gutter_px\": {gutter_px},\n  \"atlas_size\": [{}, {}],\n  \"frames\": [\n{}\n  ]\n}}\n",
        atlas.width,
        atlas.height,
        entries.join(",\n")
    );
    (atlas, manifest)
}
