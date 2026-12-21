//! Rust producer and Kotlin native-slot mirror consume the same VPC1 v4 fixture.
use eidolith::{
    genesis::Size,
    vesper_world::{crc32_ieee, VesperWorld, MAX_NATIVE_SAVE_LENGTH},
    worldforge::WorldKey,
};
fn operated(id: u8) -> Vec<u8> {
    let mut w = VesperWorld::begin_deep_country(
        WorldKey {
            seed: 40101,
            size: Size::Tiny,
            id: [id; 16],
        },
        1,
    )
    .unwrap();
    let target = w.roots_frame(4)[15] as f64 + 0.5;
    for _ in 0..180 {
        w.step_tick(((target - w.x) / 0.11).clamp(-1., 1.), false);
    }
    let p = w.roots_frame(4);
    assert!(matches!(p[3], 190 | 201..=203));
    assert!(w.roots_use(1, p[1] as u32, p[3]));
    for _ in 0..72 {
        w.step_tick(0., false);
    }
    assert!(w.roots_frame(4)[14] > 0);
    let bytes = w.encode_save();
    assert_eq!(&bytes[..8], b"VPC1\0\x04\0\x02");
    bytes
}
#[test]
fn cross_format() {
    let b = operated(19);
    let hex = include_str!("../../../core/src/test/resources/deep_country_leat.hex")
        .split_whitespace()
        .collect::<String>();
    let golden = (0..hex.len())
        .step_by(2)
        .map(|off| u8::from_str_radix(&hex[off..off + 2], 16).unwrap())
        .collect::<Vec<_>>();
    assert_eq!(b, golden);
    assert_eq!(VesperWorld::decode_save(&b, 2).unwrap().encode_save(), b);
}

fn word(b: &[u8], i: usize) -> usize {
    u32::from_be_bytes(b[i..i + 4].try_into().unwrap()) as usize
}

// Preserve a valid outer CRC in every mutation. Denial must come from the
// page's own identity, length, nested CRC or profile, not the outer seal.
fn refused(mut b: Vec<u8>) {
    let n = b.len() - 4;
    let crc = crc32_ieee(&b[..n]);
    b[n..].copy_from_slice(&crc.to_be_bytes());
    assert!(VesperWorld::decode_save(&b, 3).is_err());
}

#[test]
fn reject_spliced_pages_and_malformed_lengths() {
    let a = operated(19);
    let other = operated(30);
    let start = 38 + word(&a, 34);
    assert_eq!(&a[start..start + 4], b"LET1");
    let roots = start + word(&a, start + 4);
    assert_eq!(&a[roots..roots + 4], b"RRT1");
    let end = a.len() - 4;
    for range in [start..roots, roots..end, start..end] {
        let mut bad = a.clone();
        bad[range.clone()].copy_from_slice(&other[range]);
        refused(bad);
    }
    for (i, n) in [
        (start + 4, 137u32),
        (start + 4, 139),
        (start + 4, 513),
        (start + 4, u32::MAX),
        (roots + 28, 65537),
        (roots + 28, u32::MAX),
    ] {
        let mut bad = a.clone();
        bad[i..i + 4].copy_from_slice(&n.to_be_bytes());
        refused(bad);
    }
    for i in [5, 7, start, start + 44, roots - 1, roots, roots + 20] {
        let mut bad = a.clone();
        bad[i] ^= 1;
        refused(bad);
    }
    for size in [start + 7, roots - 1, roots + 39, end] {
        refused(a[..size].to_vec());
    }
    let mut bad = a;
    bad.resize(MAX_NATIVE_SAVE_LENGTH + 1, 0);
    refused(bad);
}

#[test]
fn jni_slot_limit_matches_the_native_envelope_in_both_directions() {
    let src = include_str!("../../../app/src/main/cpp/eidolith_nexus_jni.cpp")
        .split_whitespace()
        .collect::<String>();
    let formula = src
        .split_once("constexprjsizekMaxNativeSlot=")
        .unwrap()
        .1
        .split_once(';')
        .unwrap()
        .0;
    let cap = formula
        .split('+')
        .map(|term| {
            term.split('*')
                .map(|n| n.parse::<usize>().unwrap())
                .product::<usize>()
        })
        .sum::<usize>();
    assert_eq!(cap, MAX_NATIVE_SAVE_LENGTH);
    let decode = src
        .split_once("EidolithNativeRuntime_nativeWorldDecode(")
        .unwrap()
        .1;
    let (decode, encode) = decode
        .split_once("EidolithNativeRuntime_nativeWorldEncode(")
        .unwrap();
    assert!(decode.contains("len>kMaxNativeSlot"));
    assert!(encode
        .split_once("eidolith_world_encode_v2(")
        .unwrap()
        .0
        .contains("buf(kMaxNativeSlot)"));
}
