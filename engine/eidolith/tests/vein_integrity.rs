//! Cross-session rejection, presentation isolation and authoritative gameplay
//! boundaries. The file CRC detects damage, not deliberate edits by a file owner.
use eidolith::{
    genesis::Size,
    materials::CanonicalMaterial,
    runtime::EidolithRuntime,
    vesper_world::{crc32_ieee, VesperWorld, TILE_STONE},
    worldforge::WorldKey,
};

fn restored() -> Vec<u8> {
    let text = include_str!("../../../core/src/test/resources/vein_continental_v6.hex")
        .split_whitespace()
        .collect::<String>();
    (0..text.len())
        .step_by(2)
        .map(|i| u8::from_str_radix(&text[i..i + 2], 16).unwrap())
        .collect()
}

fn seal(bytes: &mut [u8]) {
    let end = bytes.len() - 4;
    let crc = crc32_ieee(&bytes[..end]);
    bytes[end..].copy_from_slice(&crc.to_be_bytes());
}

#[test]
fn damaged_pose_or_wrong_seed_never_replaces_the_active_world() {
    let bytes = restored();
    let mut runtime = EidolithRuntime::new(Default::default()).unwrap();
    let sid = runtime.vesper_decode(&bytes).unwrap();
    let end = 38 + u32::from_be_bytes(bytes[34..38].try_into().unwrap()) as usize;
    let mut reject = |mut bad: Vec<u8>| {
        seal(&mut bad[38..end]);
        seal(&mut bad);
        assert!(runtime.vesper_decode(&bad).is_err());
        assert_eq!(runtime.world_session_id(), sid);
        assert_eq!(runtime.vesper_encode(), bytes);
    };
    for at in [16, 24, 32] {
        for pose in [f64::NAN, f64::INFINITY, f64::NEG_INFINITY, 50000.] {
            let mut bad = bytes.clone();
            bad[38 + at..38 + at + 8].copy_from_slice(&pose.to_be_bytes());
            reject(bad);
        }
    }
    for seed in [0_i64, -1, 12, 143] {
        let mut bad = bytes.clone();
        bad[46..54].copy_from_slice(&seed.to_be_bytes());
        reject(bad.clone());
        bad[24..32].copy_from_slice(&seed.to_be_bytes());
        reject(bad);
    }
}

#[test]
fn panning_and_reusing_a_runtime_never_spends_another_worlds_deposit() {
    let bytes = restored();
    let key = WorldKey {
        seed: 142,
        size: Size::Tiny,
        id: [0x91; 16],
    };
    let other = VesperWorld::begin_forged(key, 77, Default::default())
        .unwrap()
        .encode_save();
    let mut runtime = EidolithRuntime::new(Default::default()).unwrap();
    for (save, material) in [
        (&bytes, CanonicalMaterial::Stone),
        (&other, CanonicalMaterial::CopperOre),
        (&bytes, CanonicalMaterial::Stone),
    ] {
        runtime.vesper_decode(save).unwrap();
        for (width, height) in [(1, 1), (64, 24), (128, 128), (17, 32)] {
            let mut data = vec![0; width * height];
            for center in [38, -511, 0, 511, 38] {
                let left = center - (width / 2) as i32;
                let top = 16 - (height / 2) as i32;
                let index = height / 2 * width + width / 2;
                let total = data.len();
                assert_eq!(
                    runtime.vesper_sample_field(left, top, width, height, &mut data),
                    total
                );
                let raw = data[index] & 7;
                assert_eq!(
                    runtime.vesper_sample_viewport(left, top, width, height, &mut data),
                    total
                );
                assert_eq!(data[index], raw);
                if center == 38 {
                    assert_eq!(raw, TILE_STONE);
                }
                assert_eq!(runtime.vesper().mineral_at(38, 16), material);
                assert_eq!(runtime.vesper_encode(), *save);
            }
        }
    }
}
