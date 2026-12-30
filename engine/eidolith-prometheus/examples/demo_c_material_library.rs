//! Demonstration C — The Material Library (11 CHROMA Materials + Modal Audio)
//! Synthesizes seamless albedo / tangent normal / height / roughness+emission
//! maps, a seed-variation matrix, and 48 kHz stereo physical modal impact WAVs.

use eidolith::resonance_acoustics::{write_pcm16_wav, AcousticPath};
use eidolith_prometheus::chroma::{synthesize_material_tiles, MaterialId};
use eidolith_prometheus::math::to_u8_rgb;
use eidolith_prometheus::png::ImageRgba;
use eidolith_prometheus::sonora::{stamp_stereo, synthesize_modal_impact, SAMPLE_RATE};
use std::env;
use std::fs;
use std::path::PathBuf;

fn main() {
    let out_dir = PathBuf::from(env::args().nth(1).unwrap_or_else(|| "evidence".into()));
    let audio_dir = out_dir.join("audio");
    fs::create_dir_all(&audio_dir).expect("create audio dir");

    let tile_sz = 72usize;
    let pad = 6usize;
    let label_w = 232usize;
    let row_h = tile_sz + pad * 2;
    let sheet_w = label_w + (tile_sz + pad) * 4 + 18;
    let sheet_h = 56 + row_h * MaterialId::ALL.len() + 12;

    let mut gallery = ImageRgba::new(sheet_w, sheet_h, [14, 15, 22, 255]);
    gallery.draw_text(16, 14, "DEMO C: CHROMA MATERIAL LIBRARY (11 PBR SETS)", 1, [224, 238, 248, 255]);
    for (ci, col_lbl) in ["ALBEDO", "NORMAL", "HEIGHT", "ROUGH / EMIS"].iter().enumerate() {
        gallery.draw_text(label_w + ci * (tile_sz + pad) + 4, 38, col_lbl, 1, [160, 192, 212, 255]);
    }

    let impact_path = AcousticPath {
        distance: 4.5,
        occlusion_gain: 0.90,
        enclosure: 0.68,
        brightness: 0.92,
        pan: 0.0,
        occluded_tiles: 0,
    };
    let mut seq_wav = vec![0.0f32; (SAMPLE_RATE as usize * 12) * 2];

    for (ri, &mat) in MaterialId::ALL.iter().enumerate() {
        let tiles = synthesize_material_tiles(mat, 20261230 + ri as u64 * 17, tile_sz);
        let y0 = 56 + ri * row_h + pad;
        gallery.fill_rect(8, y0 - 2, sheet_w - 16, tile_sz + 4, [20, 22, 32, 255]);
        gallery.draw_text(16, y0 + tile_sz / 2 - 6, mat.name(), 2, [214, 226, 238, 255]);

        for y in 0..tile_sz {
            for x in 0..tile_sz {
                let s = &tiles.samples[y * tile_sz + x];
                let alb = to_u8_rgb(s.albedo);
                let nrm = to_u8_rgb([s.normal[0] * 0.5 + 0.5, s.normal[1] * 0.5 + 0.5, s.normal[2] * 0.5 + 0.5]);
                let hv = (s.height.clamp(0.0, 1.0) * 255.0) as u8;
                let em_r = (s.roughness.clamp(0.0, 1.0) * 180.0 + s.emission[0].clamp(0.0, 1.0) * 255.0).min(255.0) as u8;
                let em_g = (s.roughness.clamp(0.0, 1.0) * 180.0 + s.emission[1].clamp(0.0, 1.0) * 255.0).min(255.0) as u8;
                let em_b = (s.roughness.clamp(0.0, 1.0) * 180.0 + s.emission[2].clamp(0.0, 1.0) * 255.0).min(255.0) as u8;

                gallery.set(label_w + x, y0 + y, [alb[0], alb[1], alb[2], 255]);
                gallery.set(label_w + (tile_sz + pad) + x, y0 + y, [nrm[0], nrm[1], nrm[2], 255]);
                gallery.set(label_w + (tile_sz + pad) * 2 + x, y0 + y, [hv, hv, hv, 255]);
                gallery.set(label_w + (tile_sz + pad) * 3 + x, y0 + y, [em_r, em_g, em_b, 255]);
            }
        }

        // Synthesize corresponding physical modal impact WAV
        let hit = synthesize_modal_impact(mat, 1.0, impact_path, 900, 500 + ri as u64);
        let fname = format!("impact_{}.wav", mat.name().to_lowercase().replace(' ', "_"));
        write_pcm16_wav(&audio_dir.join(fname), &hit, SAMPLE_RATE).expect("write material wav");
        stamp_stereo(&mut seq_wav, &hit, ri as u32 * 1000 + 250, 0.85);
    }

    gallery.write_png(&out_dir.join("demo_c_material_gallery.png")).expect("write gallery");
    write_pcm16_wav(&out_dir.join("demo_c_material_impacts.wav"), &seq_wav, SAMPLE_RATE).expect("write seq wav");

    // Seed variation sheet (5 materials x 4 seeds)
    let v_mats = [
        MaterialId::FungalTissue,
        MaterialId::Crystal,
        MaterialId::Bark,
        MaterialId::AncientStone,
        MaterialId::CorruptedMatter,
    ];
    let vs = 64usize;
    let mut vars = ImageRgba::new(label_w + (vs + 8) * 4 + 16, 48 + (vs + 10) * v_mats.len(), [14, 15, 22, 255]);
    vars.draw_text(16, 12, "CHROMA CONTROLLED SEED VARIATIONS (4 SEEDS EACH)", 2, [224, 238, 248, 255]);
    for (ri, &mat) in v_mats.iter().enumerate() {
        let y0 = 42 + ri * (vs + 10);
        vars.draw_text(16, y0 + 24, mat.name(), 2, [206, 222, 238, 255]);
        for si in 0..4 {
            let t = synthesize_material_tiles(mat, 100 + si as u64 * 997 + ri as u64 * 31, vs);
            let x0 = label_w + si * (vs + 8);
            for y in 0..vs {
                for x in 0..vs {
                    let c = to_u8_rgb(t.samples[y * vs + x].albedo);
                    vars.set(x0 + x, y0 + y, [c[0], c[1], c[2], 255]);
                }
            }
        }
    }
    vars.write_png(&out_dir.join("demo_c_seed_variations.png")).expect("write seed vars");

    println!("DEMO_C_MATERIALS_PASS materials={} tile_size={} individual_wavs=11", MaterialId::ALL.len(), tile_sz);
}
