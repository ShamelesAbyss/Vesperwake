// SPDX-License-Identifier: Apache-2.0
//! Synthetic identities, canonical player saves and an unedited seam window.
//! No fixture is read from an owner's device.
use eidolith::{
    genesis::Size,
    vesper_world::{crc32_ieee, VesperWorld},
    worldforge::WorldKey,
};
use std::{env, fs, path::PathBuf};
fn main() {
    let dir = PathBuf::from(env::args_os().nth(1).unwrap());
    fs::create_dir_all(&dir).unwrap();
    println!("seed,revision,spawn_x,spawn_y,save_bytes,save_crc32,tiles_crc32");
    for seed in [
        8i64,
        9,
        36,
        40101,
        -71432969,
        918812830,
        -1920078143,
        56647743,
    ] {
        for revision in 0..=3 {
            let key = WorldKey {
                seed,
                id: [revision as u8 + 1; 16],
                size: Size::Tiny,
            };
            let mut w = if revision == 0 {
                VesperWorld::begin(seed, 1)
            } else {
                VesperWorld::begin_continental_versioned(key, revision, 1).unwrap()
            };
            for _ in 0..60 {
                w.step_tick(0., false);
            }
            let mut survey = vec![];
            for &(x, y) in &[
                (w.x.floor() as i32 - 24, w.y.floor() as i32 - 13),
                (-17, -17),
                (-16, -16),
                (-15, -16),
                (127, 81),
                (-35, 101),
            ] {
                let mut tiles = [255; 48 * 28];
                assert_eq!(w.sample_viewport(x, y, 48, 28, &mut tiles), tiles.len());
                for (i, t) in tiles.iter().enumerate() {
                    assert_eq!(*t, w.tile(x + i as i32 % 48, y + i as i32 / 48));
                }
                survey.extend_from_slice(&tiles);
            }
            let bytes = w.encode_save();
            assert!(!bytes.is_empty());
            let twin = VesperWorld::decode_save(&bytes, 2).unwrap();
            assert_eq!(twin.encode_save(), bytes);
            println!(
                "{seed},{revision},{},{},{},{:08x},{:08x}",
                w.x,
                w.y,
                bytes.len(),
                crc32_ieee(&bytes),
                crc32_ieee(&survey)
            );
            fs::write(dir.join(format!("{seed}-v{revision}.save")), bytes).unwrap();
            fs::write(dir.join(format!("{seed}-v{revision}.tiles")), survey).unwrap();
        }
    }
}
