//! Generates seed map PPMs for Operation Deep Country (seeds 40101, 40202, 40303)
//! showing surface regions, oceans, reserved sites, underground biomes, and spawn/descent anchors.
//!
//! Usage:
//!   cargo run --manifest-path engine/eidolith/Cargo.toml --release --example deep_country_seed_maps -- <out_dir>

use std::fs::{self, File};
use std::io::Write;
use std::path::Path;

use eidolith::genesis::Size;
use eidolith::vesper_world::{VesperWorld, TILE_AIR, TILE_BEDROCK, TILE_EARTH, TILE_LUMEN, TILE_MOSS};
use eidolith::worldforge::world_plan::{ReservationKind, UndergroundBiomeId};
use eidolith::worldforge::WorldKey;

fn put(buf: &mut [u8], w: usize, h: usize, x: i32, y: i32, rgb: [u8; 3]) {
    if x >= 0 && y >= 0 && (x as usize) < w && (y as usize) < h {
        let i = (y as usize * w + x as usize) * 3;
        buf[i..i + 3].copy_from_slice(&rgb);
    }
}

fn render_seed(out_dir: &Path, seed: i64) {
    let wk = WorldKey {
        id: [0xDC; 16],
        seed,
        size: Size::Tiny,
    };
    let w = VesperWorld::begin_deep_country(wk, 1).expect("deep country");
    let plan = w.world_plan().expect("plan");
    let width = 320usize;
    let height = 180usize;
    let mut rgb = vec![0u8; width * height * 3];

    let x0 = plan.spawn_x - (width as i32) / 2;
    let y0 = plan.spawn_y - plan.y_offset - 24;

    for dy in 0..height as i32 {
        for dx in 0..width as i32 {
            let wx = x0 + dx;
            let wy = y0 + dy;
            let tile = w.tile(wx, wy);
            let meta = w.deep_cell_meta(wx, wy);
            let color = match tile {
                TILE_AIR => match meta.biome {
                    UndergroundBiomeId::FloodedClayChambers => [38, 72, 92],
                    UndergroundBiomeId::UnstableSandGalleries => [96, 70, 48],
                    UndergroundBiomeId::DeepCrystalShale => [32, 24, 68],
                    UndergroundBiomeId::None => [24, 28, 48],
                },
                TILE_MOSS => [84, 152, 96],
                TILE_EARTH => match meta.biome {
                    UndergroundBiomeId::FloodedClayChambers => [124, 78, 62],
                    UndergroundBiomeId::UnstableSandGalleries => [186, 150, 96],
                    _ => [102, 74, 52],
                },
                TILE_LUMEN => [255, 224, 118],
                TILE_BEDROCK => [18, 16, 22],
                _ => match meta.biome {
                    UndergroundBiomeId::FloodedClayChambers => [92, 68, 74],
                    UndergroundBiomeId::UnstableSandGalleries => [138, 112, 82],
                    UndergroundBiomeId::DeepCrystalShale => [76, 68, 128],
                    UndergroundBiomeId::None => [88, 92, 108],
                },
            };
            put(&mut rgb, width, height, dx, dy, color);
        }
    }

    // Highlight reserved anchors.
    let mark = |buf: &mut [u8], kind, color: [u8; 3]| {
        if let Some(r) = plan.reservation(kind) {
            let sx = r.anchor_x - x0;
            let sy = (r.anchor_y - plan.y_offset) - y0;
            for oy in -2..=2 {
                for ox in -2..=2 {
                    put(buf, width, height, sx + ox, sy + oy, color);
                }
            }
        }
    };
    mark(&mut rgb, ReservationKind::SpawnPlateau, [255, 72, 72]);
    mark(&mut rgb, ReservationKind::EarlyDiscovery, [90, 245, 140]);
    mark(&mut rgb, ReservationKind::AqueductSpan, [86, 200, 255]);
    mark(&mut rgb, ReservationKind::DescentMouth, [255, 196, 64]);
    mark(&mut rgb, ReservationKind::SluiceChamber, [224, 96, 255]);

    let path = out_dir.join(format!("deep_country_seed_{seed}.ppm"));
    let mut f = File::create(&path).expect("create ppm");
    write!(f, "P6\n{width} {height}\n255\n").expect("ppm header");
    f.write_all(&rgb).expect("ppm bytes");
    println!(
        "SEED_MAP seed={seed} path={} spawn=({},{}) bands=clay:{},sand:{},shale:{}",
        path.display(),
        plan.spawn_x,
        plan.spawn_y,
        plan.depth_bands.clay_top_y,
        plan.depth_bands.sand_top_y,
        plan.depth_bands.shale_top_y
    );
}

fn main() {
    let out = std::env::args()
        .nth(1)
        .unwrap_or_else(|| "/tmp/deep_country_maps".into());
    let dir = Path::new(&out);
    fs::create_dir_all(dir).expect("mkdir");
    for seed in [40_101i64, 40_202, 40_303] {
        render_seed(dir, seed);
    }
}
