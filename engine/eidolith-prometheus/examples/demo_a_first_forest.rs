//! Demonstration A — The First Forest
//! Generates 4 original tree families, growth/ecology adaptation sheets coupled
//! to EIDOLITH `EcoPatch`, a full ICONOGRAPH 3D-to-2D pipeline breakdown, an
//! `.obj` surface-nets mesh, and a DAEDALUS JSON spec.

use eidolith::worldforge::overdrive::EcoPatch;
use eidolith_prometheus::daedalus::ForestSpec;
use eidolith_prometheus::flora::{generate_tree, FloraEnv, TreeSpecimen, TreeSpecies};
use eidolith_prometheus::iconograph::{bake_ortho, BakeConfig, PaletteKind};
use eidolith_prometheus::math::{Mat3, Vec3};
use eidolith_prometheus::morphos::extract_isosurface;
use eidolith_prometheus::png::ImageRgba;
use std::env;
use std::fs;
use std::path::PathBuf;

fn tree_bake_cfg(species: TreeSpecies, size: usize) -> BakeConfig {
    let is_mycelium = species == TreeSpecies::AbyssalMycelium;
    BakeConfig {
        width: size,
        height: size,
        supersample: 2,
        eye: Vec3::new(1.8, 2.5, 6.4),
        target: Vec3::new(0.0, 1.75, 0.0),
        world_width: 4.5,
        world_height: 4.5,
        key_dir: Vec3::new(0.58, 0.72, 0.38).normalized(),
        key_color: if is_mycelium { [0.85, 0.92, 1.15] } else { [1.15, 1.02, 0.80] },
        ambient_sky: if is_mycelium { [0.18, 0.20, 0.42] } else { [0.28, 0.42, 0.56] },
        ambient_ground: if is_mycelium { [0.10, 0.08, 0.18] } else { [0.16, 0.14, 0.10] },
        rim_color: if is_mycelium { [0.30, 0.86, 0.92] } else { [0.55, 0.72, 0.42] },
        palette: if is_mycelium { PaletteKind::Sanctuary } else { PaletteKind::Forest },
        enable_dither: true,
        enable_selout: true,
        enable_orphan_cleanup: true,
        glow_enabled: true,
    }
}

fn draw_skeleton_overlay(tree: &TreeSpecimen, cfg: &BakeConfig, bg: [u8; 4]) -> ImageRgba {
    let mut img = ImageRgba::new(cfg.width, cfg.height, bg);
    let basis = Mat3::look_at(cfg.eye, cfg.target, Vec3::Y);
    let proj = |p: Vec3| -> (i32, i32) {
        let rel = p - cfg.target;
        let x = ((rel.dot(basis.right) / cfg.world_width + 0.5) * cfg.width as f32).round() as i32;
        let y = ((0.5 - rel.dot(basis.up) / cfg.world_height) * cfg.height as f32).round() as i32;
        (x, y)
    };
    for b in &tree.branches {
        let (x0, y0) = proj(b.a);
        let (x1, y1) = proj(b.b);
        let col = if b.is_root {
            [188, 128, 72, 255]
        } else if b.depth == 0 {
            [244, 212, 132, 255]
        } else {
            [112, 224, 198, 255]
        };
        img.draw_thick_line(x0, y0, x1, y1, if b.depth == 0 { 1 } else { 0 }, col);
    }
    for c in &tree.clusters {
        let (cx, cy) = proj(c.center);
        let col = if c.emissive > 0.2 {
            [86, 246, 232, 160]
        } else {
            [110, 210, 118, 140]
        };
        img.fill_circle(cx, cy, 3, col);
    }
    img
}

fn main() {
    let out_dir = PathBuf::from(env::args().nth(1).unwrap_or_else(|| "evidence".into()));
    fs::create_dir_all(&out_dir).expect("create evidence dir");

    // 1. Four original tree families showcase
    let cell_px = 72usize;
    let disp_scale = 3usize;
    let panel_w = cell_px * disp_scale + 16;
    let panel_h = cell_px * disp_scale + 44;
    let mut sheet = ImageRgba::new(panel_w * 4 + 24, panel_h + 44, [16, 18, 28, 255]);
    sheet.draw_text(18, 12, "DEMO A: THE FIRST FOREST - FOUR PROCEDURAL SPECIES", 2, [224, 238, 248, 255]);

    for (idx, &species) in TreeSpecies::ALL.iter().enumerate() {
        let env = FloraEnv {
            age: 0.80,
            moisture: 0.82,
            light: 0.86,
            nutrients: 0.80,
            biomass: 0.86,
            wind: Vec3::new(0.06, 0.0, 0.0),
            sun_dir: Vec3::new(0.28, 0.92, 0.18).normalized(),
            dormant: false,
        };
        let tree = generate_tree(species, 202600 + idx as u64 * 101, env);
        let cfg = tree_bake_cfg(species, cell_px);
        let baked = bake_ortho(&tree, &cfg);

        let px = 12 + idx * panel_w;
        let py = 36;
        let card_bg = if species == TreeSpecies::AbyssalMycelium {
            [18, 14, 34, 255]
        } else {
            [24, 32, 38, 255]
        };
        sheet.fill_rect(px, py, panel_w - 8, panel_h, card_bg);
        sheet.stroke_rect(px, py, panel_w - 8, panel_h, [74, 92, 118, 255]);
        sheet.blit_scaled((px + 4) as i32, (py + 28) as i32, &baked.sprite, disp_scale);
        sheet.draw_text(px + 10, py + 10, species.name(), 2, [204, 232, 244, 255]);
    }
    sheet.write_png(&out_dir.join("demo_a_tree_families.png")).expect("write tree families");

    // 2. Growth & EcoPatch adaptation sheet (Canopy Oak)
    let stages: [(&str, f32, EcoPatch, Vec3); 4] = [
        (
            "SAPLING",
            0.25,
            EcoPatch { patch_id: 1, moisture: 800, light: 850, nutrients: 780, canopy: 200, biomass: 350, dormant: false, last_tick: 1 },
            Vec3::new(0.0, 0.0, 0.0),
        ),
        (
            "MATURE",
            0.65,
            EcoPatch { patch_id: 2, moisture: 820, light: 860, nutrients: 800, canopy: 600, biomass: 760, dormant: false, last_tick: 12 },
            Vec3::new(0.05, 0.0, 0.0),
        ),
        (
            "ANCIENT",
            1.00,
            EcoPatch { patch_id: 3, moisture: 880, light: 900, nutrients: 840, canopy: 900, biomass: 960, dormant: false, last_tick: 48 },
            Vec3::new(0.08, 0.0, 0.0),
        ),
        (
            "DROUGHT+WIND",
            0.80,
            EcoPatch { patch_id: 4, moisture: 90, light: 940, nutrients: 300, canopy: 350, biomass: 260, dormant: true, last_tick: 24 },
            Vec3::new(0.32, 0.0, 0.0),
        ),
    ];
    let mut eco_sheet = ImageRgba::new(panel_w * 4 + 24, panel_h + 44, [16, 18, 28, 255]);
    eco_sheet.draw_text(18, 12, "AGE & EIDOLITH ECOPATCH ADAPTATION (CANOPY OAK)", 2, [224, 238, 248, 255]);
    for (i, (label, age, patch, wind)) in stages.iter().enumerate() {
        let env = FloraEnv::from_eco_patch(patch, *age, *wind, Vec3::new(0.35, 0.9, 0.2));
        let tree = generate_tree(TreeSpecies::CanopyOak, 9001, env);
        let cfg = tree_bake_cfg(TreeSpecies::CanopyOak, cell_px);
        let baked = bake_ortho(&tree, &cfg);
        let px = 12 + i * panel_w;
        let py = 36;
        eco_sheet.fill_rect(px, py, panel_w - 8, panel_h, [24, 30, 36, 255]);
        eco_sheet.stroke_rect(px, py, panel_w - 8, panel_h, [74, 92, 118, 255]);
        eco_sheet.blit_scaled((px + 4) as i32, (py + 28) as i32, &baked.sprite, disp_scale);
        eco_sheet.draw_text(px + 10, py + 10, label, 2, [224, 212, 168, 255]);
    }
    eco_sheet.write_png(&out_dir.join("demo_a_growth_and_ecology.png")).expect("write eco sheet");

    // 3. Full ICONOGRAPH 3D-to-2D Pipeline Breakdown (Abyssal Mycelium)
    let hero_env = FloraEnv { age: 0.85, ..FloraEnv::default() };
    let hero = generate_tree(TreeSpecies::AbyssalMycelium, 4242, hero_env);
    let p_size = 76usize;
    let p_scale = 3usize;
    let cfg = tree_bake_cfg(TreeSpecies::AbyssalMycelium, p_size);
    let skel = draw_skeleton_overlay(&hero, &cfg, [18, 20, 34, 255]);
    let baked = bake_ortho(&hero, &cfg);

    let stage_w = p_size * p_scale + 12;
    let stage_h = p_size * p_scale + 38;
    let mut pipe = ImageRgba::new(stage_w * 5 + 24, stage_h + 44, [14, 15, 24, 255]);
    pipe.draw_text(18, 12, "ICONOGRAPH 3D-TO-2D PIPELINE: ABYSSAL MYCELIUM", 2, [148, 244, 232, 255]);
    let stages_imgs: [(&str, &ImageRgba); 5] = [
        ("1. L-SYSTEM", &skel),
        ("2. 3D LIT ORTHO", &baked.lit_hires),
        ("3. NORMALS", &baked.normal_view),
        ("4. DEPTH", &baked.depth_view),
        ("5. PIXEL ART", &baked.sprite),
    ];
    for (i, (lbl, img)) in stages_imgs.iter().enumerate() {
        let px = 12 + i * stage_w;
        let py = 36;
        pipe.fill_rect(px, py, stage_w - 6, stage_h, [20, 22, 34, 255]);
        pipe.stroke_rect(px, py, stage_w - 6, stage_h, [68, 86, 114, 255]);
        pipe.blit_scaled((px + 3) as i32, (py + 26) as i32, img, p_scale);
        pipe.draw_text(px + 8, py + 8, lbl, 2, [218, 234, 246, 255]);
    }
    pipe.write_png(&out_dir.join("demo_a_iconograph_pipeline.png")).expect("write pipeline");

    // Export 3D mesh & DAEDALUS spec
    let mesh = extract_isosurface(&hero, hero.bmin - Vec3::splat(0.15), hero.bmax + Vec3::splat(0.15), 24);
    mesh.write_obj(&out_dir.join("demo_a_abyssal_tree.obj"), "abyssal_mycelium").expect("write obj");

    let spec = ForestSpec {
        species: "abyssal_mycelium",
        seed: 4242,
        age: 0.85,
        moisture: hero_env.moisture,
        light: hero_env.light,
        nutrients: hero_env.nutrients,
        sprite_size: p_size,
        palette: "sanctuary",
    };
    fs::write(out_dir.join("demo_a_spec.json"), spec.to_json()).expect("write spec");

    println!(
        "DEMO_A_FIRST_FOREST_PASS branches={} clusters={} obj_verts={} obj_tris={}",
        hero.branches.len(),
        hero.clusters.len(),
        mesh.vertices.len(),
        mesh.indices.len()
    );
}
