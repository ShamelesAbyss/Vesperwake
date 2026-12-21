//! Full resolution, row-major gameplay cells. No rendering, spawns or edits injected.
use eidolith::{genesis::Size, vesper_world::VesperWorld, worldforge::WorldKey};
use std::io::Write;
fn main() {
    let out = std::path::PathBuf::from(std::env::args().nth(1).expect("destination"));
    std::fs::create_dir_all(&out).unwrap();
    for seed in include_str!("../../../tests/watershed-cohort.txt")
        .lines()
        .map(|s| s.parse::<i64>().unwrap())
    {
        for rev in [2, 3] {
            let key = WorldKey {
                id: [1; 16],
                seed,
                size: Size::Tiny,
            };
            let w = VesperWorld::begin_continental_versioned(key, rev, 1).expect("no safe spawn");
            let p = w.world_plan().unwrap();
            let mut data = Vec::with_capacity((p.width * p.height) as usize * 3);
            let mut info = std::fs::File::create(out.join(format!("{seed}-{rev}.txt"))).unwrap();
            writeln!(info, "Spawn {} {}", p.spawn_x, p.spawn_y).unwrap();
            for r in &p.reservations {
                writeln!(info, "{:?} {} {}", r.kind, r.anchor_x, r.anchor_y).unwrap();
            }
            for r in w.ruins().unwrap().0.iter().flatten() {
                writeln!(info, "Ruin{} {} {}", r.kind, r.x, r.seat + p.y_offset).unwrap();
            }
            let mut transect =
                std::fs::File::create(out.join(format!("{seed}-{rev}.surface"))).unwrap();
            for x in -p.width / 2..p.width / 2 {
                let y = w.surface(x);
                let exposed = (-2..=3).find(|dy| w.exposed_mineral_hint(x, y + dy) == 1);
                writeln!(
                    transect,
                    "{} {} {}",
                    x,
                    y + p.y_offset,
                    exposed.map_or(-1, |d| y + d + p.y_offset)
                )
                .unwrap();
            }
            for y in 0..p.height {
                for x in -p.width / 2..p.width / 2 {
                    let cell = w.continental_cell(x, y - p.y_offset).unwrap();
                    data.extend([
                        cell.habitat as u8,
                        cell.matter as u8,
                        w.tile(x, y - p.y_offset),
                    ]);
                }
            }
            std::fs::write(out.join(format!("{seed}-{rev}.raw")), data).unwrap();
            let saved = w.encode_save();
            let fresh = VesperWorld::decode_save(&saved, 2).unwrap();
            assert_eq!(fresh.encode_save(), saved);
            println!(
                "{seed} r{rev} spawn {} at {} {:?}",
                p.spawn_x,
                p.spawn_y,
                w.ruins().unwrap()
            );
        }
    }
}
