//! Operation Living Planet Milestone 3 — P0 Save Boundary Matrix (`VPC1` + `VSPR` v1–v5).
//! Covers Cases A–F: legacy v1–v3, Moonrise v4, M2 v5, Continental VPC1(v3/v4),
//! combined Continental VPC1(v5) with mineral state + Road journal + edits, and
//! fail-closed rejection of malformed/mismatched/corrupt envelopes.

use eidolith::genesis::Size;
use eidolith::vesper_world::{
    crc32_ieee, VesperWorld, MAX_NATIVE_SAVE_LENGTH, MAX_SAVE_LENGTH, TILE_STONE,
};
use eidolith::worldforge::WorldKey;

fn stamp_crc(bytes: &mut [u8]) {
    let n = bytes.len();
    let crc = crc32_ieee(&bytes[..n - 4]);
    bytes[n - 4..].copy_from_slice(&crc.to_be_bytes());
}

fn test_key(id_byte: u8, seed: i64, size: Size) -> WorldKey {
    WorldKey {
        id: [id_byte; 16],
        seed,
        size,
    }
}

#[test]
fn case_a_b_c_classic_vspr_v1_through_v5() {
    let w = VesperWorld::begin(42, 1);
    let v3 = w.encode_save();
    assert_eq!(&v3[4..8], &3u32.to_be_bytes());
    assert_eq!(v3.len(), 74);
    assert!(VesperWorld::decode_save(&v3, 2).is_ok());

    let mut v2 = v3[..73].to_vec();
    v2[4..8].copy_from_slice(&2u32.to_be_bytes());
    stamp_crc(&mut v2);
    assert!(VesperWorld::decode_save(&v2, 3).is_ok());

    let mut v1 = v3[..65].to_vec();
    v1[4..8].copy_from_slice(&1u32.to_be_bytes());
    stamp_crc(&mut v1);
    assert!(VesperWorld::decode_save(&v1, 4).is_ok());

    // Case B: v4 with zeroed valid Water Road journal (90 B).
    let mut v4 = Vec::with_capacity(90);
    v4.extend_from_slice(&v3[..70]);
    v4[4..8].copy_from_slice(&4u32.to_be_bytes());
    v4.extend_from_slice(&0u32.to_be_bytes());
    v4.extend_from_slice(&0u32.to_be_bytes());
    v4.extend_from_slice(&(-1i64).to_be_bytes());
    v4.extend_from_slice(&[0u8; 4]);
    stamp_crc(&mut v4);
    assert!(VesperWorld::decode_save(&v4, 5).is_ok());

    // Case C: M2 VSPR v5 with nonzero flint, copper, iron, tool_tier.
    let mut m2 = VesperWorld::begin(42, 6);
    m2.flint = 3;
    m2.copper = 2;
    m2.iron = 1;
    m2.tool_tier = 2;
    let v5 = m2.encode_save();
    assert_eq!(&v5[4..8], &5u32.to_be_bytes());
    assert_eq!(v5.len(), 104);
    let reopened = VesperWorld::decode_save(&v5, 7).expect("VSPR v5 decode");
    assert_eq!((reopened.tool_tier, reopened.flint, reopened.copper, reopened.iron), (2, 3, 2, 1));
}

#[test]
fn case_d_and_e_continental_vpc1_wraps_v3_and_v5_roundtrip() {
    // Maximum across all profiles includes the 8-byte WAY1 and optional 28-byte VWF1 descriptor.
    assert_eq!(MAX_NATIVE_SAVE_LENGTH, MAX_SAVE_LENGTH + 38 + 4 + 50 + 40 + 262144 + 512 + 628 + 8 + 28);
    let key = test_key(0xA5, 82, Size::Medium);

    // Case D: clean Continental VPC1 wrapping inner v3.
    let w3 = VesperWorld::begin_continental(key, 1).expect("begin continental");
    let raw3 = w3.encode_save();
    assert_eq!(&raw3[..4], b"VPC1");
    assert_eq!(&raw3[42..46], &3u32.to_be_bytes());
    let dec3 = VesperWorld::decode_save(&raw3, 2).expect("decode VPC1(v3)");
    assert_eq!(dec3.continental_key(), Some(key));

    // Case E: combined Continental VPC1 wrapping inner VSPR v5 (minerals + tool_tier + edit).
    let mut w5 = VesperWorld::begin_continental(key, 10).expect("begin continental");
    w5.flint = 4;
    w5.copper = 3;
    w5.iron = 1;
    w5.tool_tier = 2;
    w5.inventory[usize::from(TILE_STONE)] = 5;
    let raw5 = w5.encode_save();
    assert_eq!(&raw5[..4], b"VPC1");
    assert_eq!(&raw5[42..46], &5u32.to_be_bytes());
    assert_eq!(raw5.len(), 38 + 104 + 4);

    let mut reopened = VesperWorld::decode_save(&raw5, 11).expect("VPC1(VSPR v5) must decode cleanly");
    assert_eq!(reopened.continental_key(), Some(key));
    assert_eq!(reopened.tool_tier, 2);
    assert_eq!(reopened.flint, 4);
    assert_eq!(reopened.copper, 3);
    assert_eq!(reopened.iron, 1);

    // Make one legal edit, re-save, reload again.
    let px = reopened.x.floor() as i32;
    let py = reopened.surface(px);
    assert!(reopened.mine(11, 1, px, py));
    let raw5_edited = reopened.encode_save();
    let reopened2 = VesperWorld::decode_save(&raw5_edited, 12).expect("re-decode edited VPC1(v5)");
    assert_eq!(reopened2.edit_count(), 1);
    assert_eq!(reopened2.tool_tier, 2);
    assert_eq!(reopened2.flint, 4);
    assert_eq!(reopened2.copper, 3);
    assert_eq!(reopened2.iron, 1);
    assert_eq!(reopened2.encode_save(), raw5_edited);
}

#[test]
fn case_f_malformed_vpc1_envelopes_fail_closed() {
    let key = test_key(0x55, 82, Size::Medium);
    let mut w = VesperWorld::begin_continental(key, 1).expect("begin continental");
    w.flint = 2;
    w.tool_tier = 1;
    let valid = w.encode_save();

    // 1. Corrupt outer CRC.
    let mut bad_outer = valid.clone();
    bad_outer[10] ^= 1;
    assert!(VesperWorld::decode_save(&bad_outer, 2).is_err());

    // 2. Corrupt inner CRC with VALID outer CRC.
    let mut bad_inner = valid.clone();
    let inner_crc_pos = bad_inner.len() - 4 - 1;
    bad_inner[inner_crc_pos] ^= 0xFF;
    stamp_crc(&mut bad_inner);
    assert!(VesperWorld::decode_save(&bad_inner, 2).is_err());

    // 3. Unknown outer envelope format version (2).
    let mut bad_fmt = valid.clone();
    bad_fmt[4..6].copy_from_slice(&2u16.to_be_bytes());
    stamp_crc(&mut bad_fmt);
    assert!(VesperWorld::decode_save(&bad_fmt, 2).is_err());

    // 4. Unknown terrain profile version (3; 1 = legacy Continental, 2 = Deep Country).
    let mut bad_profile = valid.clone();
    bad_profile[6..8].copy_from_slice(&3u16.to_be_bytes());
    stamp_crc(&mut bad_profile);
    assert!(VesperWorld::decode_save(&bad_profile, 2).is_err());

    // 5. Unknown inner VSPR version (6).
    let mut bad_inner_ver = valid.clone();
    bad_inner_ver[42..46].copy_from_slice(&6u32.to_be_bytes());
    stamp_crc(&mut bad_inner_ver);
    assert!(VesperWorld::decode_save(&bad_inner_ver, 2).is_err());

    // 6. Zero WorldKey ID.
    let mut zero_id = valid.clone();
    zero_id[8..24].fill(0);
    stamp_crc(&mut zero_id);
    assert!(VesperWorld::decode_save(&zero_id, 2).is_err());

    // 7. Seed mismatch between VPC1 header and inner VSPR.
    let mut seed_mismatch = valid.clone();
    seed_mismatch[24..32].copy_from_slice(&999i64.to_be_bytes());
    stamp_crc(&mut seed_mismatch);
    assert!(VesperWorld::decode_save(&seed_mismatch, 2).is_err());

    // 8. Non-zero reserved byte.
    let mut bad_reserved = valid.clone();
    bad_reserved[33] = 1;
    stamp_crc(&mut bad_reserved);
    assert!(VesperWorld::decode_save(&bad_reserved, 2).is_err());

    // 9. Bad world size ordinal (9).
    let mut bad_size = valid.clone();
    bad_size[32] = 9;
    stamp_crc(&mut bad_size);
    assert!(VesperWorld::decode_save(&bad_size, 2).is_err());

    // 10. Truncated envelope.
    assert!(VesperWorld::decode_save(&valid[..valid.len() - 1], 2).is_err());
}
