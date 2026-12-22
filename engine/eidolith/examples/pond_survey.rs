// SPDX-License-Identifier: Apache-2.0
use eidolith::{
    genesis::{Matter, Size},
    vesper_world::VesperWorld,
    worldforge::WorldKey,
};
fn main() {
    for seed in [
        9,
        918812830,
        -1920078143,
        56647743,
        36,
        8,
        40101,
        -71432969,
        47,
        1103,
        92046,
        574132,
        22001,
        22195,
        22236,
        22285,
        22382,
        22451,
        22483,
        22523,
        22573,
        22637,
        22768,
        22772,
    ] {
        let key = WorldKey {
            seed,
            size: Size::Tiny,
            id: [12; 16],
        };
        let w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
        if seed == 22001 {
            let mut raster = [0; 56 * 43];
            let left = w.x.floor() as i32 - 28;
            let top = w.y.floor() as i32 - 21;
            w.sample_field(left, top, 56, 43, &mut raster);
            let site = (56..raster.len() - 4 * 56)
                .filter(|&i| {
                    i % 56 > 0
                        && raster[i - 57] == 8
                        && raster[i - 56] == 8
                        && (0..4).all(|j| (1..=3).contains(&(raster[i + j * 56] & 7)))
                        && raster[i + 4 * 56] == 0
                        && (top + (i / 56) as i32 - w.y.floor() as i32).abs() < 9
                })
                .min_by_key(|&i| ((i % 56) as i32 - 28).abs())
                .unwrap();
            println!(
                "visible site ({}, {})",
                left + (site % 56) as i32,
                top + (site / 56) as i32
            );
        }
        let p = w.world_plan().unwrap();
        let mut targets = Vec::new();
        for x in p.west_ocean_end + 12..p.east_ocean_start - 12 {
            let y = w.surface(x);
            if w.continental_cell(x, y - 1)
                .is_some_and(|c| c.matter == Matter::Water)
            {
                if let Some(depth) = (1..=8).find(|j| w.tile(x, y + j) == 0) {
                    targets.push(((x - (w.x as i32)).abs(), x, y, depth));
                }
            }
        }
        targets.sort();
        let mut passed = false;
        for &(distance, x, y, depth) in targets.iter().take(6) {
            if distance > 115 {
                break;
            }
            let mut trial = w.clone();
            for i in 0..1600 {
                let rx = trial.x.floor() as i32;
                if rx == x {
                    break;
                }
                trial.step_tick((x - rx).signum() as f64, distance > 15 && i % 60 == 42);
            }
            if trial.x.floor() as i32 != x {
                continue;
            }
            for _ in 0..45 {
                trial.step_tick(0., false)
            }
            if seed == 22001 {
                println!(
                    "candidate {x},{y} terrain {:?}",
                    (0..4)
                        .map(|d| trial.mineral_at(x, y + d))
                        .collect::<Vec<_>>()
                );
            }
            let mut cuts = 0;
            for j in 0..depth {
                if !trial.mine(1, (j + 1) as u64, x, y + j) {
                    break;
                }
                cuts += 1;
                for _ in 0..15 {
                    trial.step_tick(0., false)
                }
            }
            if seed == 22001 {
                println!(
                    "cuts {cuts} depth {} flow {:?}",
                    depth,
                    trial.pool_depth(x, y)
                );
            }
            let bytes = trial.encode_save();
            let mut cold = VesperWorld::decode_save(&bytes, 2).unwrap();
            assert_eq!(cold.encode_save(), bytes);
            for _ in 0..120 {
                trial.step_tick(0., false);
                cold.step_tick(0., false);
            }
            assert_eq!(trial.encode_save(), cold.encode_save());
            let amount: u32 = (1..=12)
                .flat_map(|dy| (-8..=8).map(move |dx| (dx, dy)))
                .map(|(dx, dy)| u32::from(trial.pool_depth(x + dx, y + dy).unwrap_or_default()))
                .sum();
            if cuts == depth && amount > 0 {
                println!("seed={seed} spawn={} pool={x},{y} cuts={cuts} below={amount} water units save={} bytes",w.x,bytes.len());
                passed = true;
                break;
            }
        }
        if !passed {
            println!(
                "seed={seed} no crossing in bounded walk. candidates={}",
                targets.len()
            );
        }
    }
}
