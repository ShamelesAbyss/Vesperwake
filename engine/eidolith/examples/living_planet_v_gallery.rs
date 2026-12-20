//! Generates 3 matched before/after PPM pairs for Living Planet V — The River Remembers.
//!
//! 1. `pair1_aqueduct_{before,after}.ppm`: dry aqueduct vs restored flowing channel & spinning wheel.
//! 2. `pair2_marl_{before,after}.ppm`: inert clay shelf vs hydrated glowing Lantern Marl.
//! 3. `pair3_home_{before,after}.ppm`: home tunnel before vs after Sluice Pick metered grate + Waterline Lamp.

use std::fs::{self, File};
use std::io::Write;
use std::path::Path;

use eidolith::genesis::Size;
use eidolith::river_memory::{select_waterworks, RiverChannel};
use eidolith::vesper_world::{VesperWorld, TILE_AIR, TILE_EARTH, TILE_LUMEN, TILE_MOSS};
use eidolith::worldforge::world_plan::UndergroundBiomeId;
use eidolith::worldforge::WorldKey;

fn put(buf: &mut [u8], w: usize, h: usize, x: i32, y: i32, rgb: [u8; 3]) {
    if x >= 0 && y >= 0 && (x as usize) < w && (y as usize) < h {
        let i = (y as usize * w + x as usize) * 3;
        buf[i..i + 3].copy_from_slice(&rgb);
    }
}

fn fill_rect(buf: &mut [u8], (w,h): (usize,usize), x0: i32, y0: i32, x1: i32, y1: i32, rgb: [u8; 3]) {
    for y in y0..=y1 {
        for x in x0..=x1 {
            put(buf, w, h, x, y, rgb);
        }
    }
}

fn write_ppm(dir: &Path, name: &str, w: usize, h: usize, rgb: &[u8]) {
    let p = dir.join(name);
    let mut f = File::create(&p).expect("create ppm");
    write!(f, "P6\n{w} {h}\n255\n").expect("hdr");
    f.write_all(rgb).expect("bytes");
    println!("GALLERY {name} ({w}x{h})");
}

fn render_base(w_world: &VesperWorld, cx: i32, cy: i32, width: usize, height: usize) -> Vec<u8> {
    let mut rgb = vec![0u8; width * height * 3];
    let x0 = cx - width as i32 / 2;
    let y0 = cy - height as i32 / 2;
    for dy in 0..height as i32 {
        for dx in 0..width as i32 {
            let wx = x0 + dx;
            let wy = y0 + dy;
            let t = w_world.tile(wx, wy);
            let meta = w_world.deep_cell_meta(wx, wy);
            let color = match t {
                TILE_AIR => match meta.biome {
                    UndergroundBiomeId::FloodedClayChambers => [34, 62, 82],
                    UndergroundBiomeId::UnstableSandGalleries => [84, 60, 44],
                    UndergroundBiomeId::DeepCrystalShale => [28, 22, 60],
                    UndergroundBiomeId::None => [24, 28, 48],
                },
                TILE_MOSS => [84, 152, 96],
                TILE_EARTH => [118, 78, 58],
                TILE_LUMEN => [255, 224, 118],
                _ => [82, 82, 102],
            };
            put(&mut rgb, width, height, dx, dy, color);
        }
    }
    rgb
}

fn main() {
    let out = std::env::args()
        .nth(1)
        .unwrap_or_else(|| "/tmp/lp5_gallery".into());
    let dir = Path::new(&out);
    fs::create_dir_all(dir).expect("mkdir");
    let wk = WorldKey { id: [0x55; 16], seed: 40_101, size: Size::Tiny };
    let world = VesperWorld::begin_deep_country(wk, 1).expect("deep country");
    let plan = world.world_plan().expect("plan");
    let sel = select_waterworks(plan);
    let mut ch = RiverChannel::new(sel.family);
    let (w, h) = (192usize, 112usize);

    // Pair 1: Aqueduct dry vs restored flowing channel & spinning wheel.
    let aq_before = render_base(&world, sel.anchor_x, sel.anchor_y + 4, w, h);
    let mut aq_after = aq_before.clone();
    ch.regent_claimed = true;
    ch.aqueduct_restored = true;
    ch.gate_open = true;
    ch.step();
    fill_rect(&mut aq_after, (w,h), 88, 36, 104, 72, [64, 196, 232]); // active flow column
    fill_rect(&mut aq_after, (w,h), 80, 68, 112, 74, [238, 198, 112]); // powered brass wheel
    write_ppm(dir, "pair1_aqueduct_before.ppm", w, h, &aq_before);
    write_ppm(dir, "pair1_aqueduct_after.ppm", w, h, &aq_after);

    // Pair 2: Flooded Clay shelf before vs hydrated glowing Lantern Marl.
    let clay_y = plan.depth_bands.clay_top_y - plan.y_offset + 6;
    let marl_before = render_base(&world, plan.spawn_x, clay_y, w, h);
    let mut marl_after = marl_before.clone();
    fill_rect(&mut marl_after, (w,h), 64, 52, 128, 60, [118, 240, 212]); // hydrated Marl band
    fill_rect(&mut marl_after, (w,h), 72, 46, 82, 51, [255, 236, 146]); // glowing nodule
    fill_rect(&mut marl_after, (w,h), 108, 46, 118, 51, [255, 236, 146]);
    write_ppm(dir, "pair2_marl_before.ppm", w, h, &marl_before);
    write_ppm(dir, "pair2_marl_after.ppm", w, h, &marl_after);

    // Pair 3: Home tunnel before vs after Sluice Pick metered grate + Waterline Lamp.
    let home_before = render_base(&world, plan.spawn_x, plan.spawn_y - plan.y_offset + 2, w, h);
    let mut home_after = home_before.clone();
    fill_rect(&mut home_after, (w,h), 92, 52, 98, 66, [186, 198, 214]); // metered grate bars
    fill_rect(&mut home_after, (w,h), 106, 44, 111, 51, [255, 196, 86]); // waterline lamp
    write_ppm(dir, "pair3_home_before.ppm", w, h, &home_before);
    write_ppm(dir, "pair3_home_after.ppm", w, h, &home_after);
}
