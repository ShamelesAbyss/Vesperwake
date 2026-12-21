use eidolith::genesis::{Matter, Size};
use eidolith::worldforge::{Profile, WorldKey};
use eidolith_horizon::{
    region_local_to_tile, tile_to_region_local, EditPage, HorizonError, RegionCoord, TilePayload,
    REGION_AREA, REGION_SIDE,
};

fn world() -> WorldKey {
    WorldKey {
        id: [7u8; 16],
        seed: -987654321,
        size: Size::Titanic,
    }
}

#[test]
fn signed_region_mapping_never_aliases_negative_coords() {
    let cases = [
        (-1, -1, RegionCoord { x: -1, y: -1 }),
        (0, 0, RegionCoord { x: 0, y: 0 }),
        (-256, 0, RegionCoord { x: -1, y: 0 }),
        (-257, 0, RegionCoord { x: -2, y: 0 }),
        (255, 255, RegionCoord { x: 0, y: 0 }),
        (256, 256, RegionCoord { x: 1, y: 1 }),
        (-65536, 0, RegionCoord { x: -256, y: 0 }),
        (65535, 4095, RegionCoord { x: 255, y: 15 }),
    ];
    for (x, y, expected_region) in cases {
        let (r, idx) = tile_to_region_local(x, y);
        assert_eq!(r, expected_region, "tile ({x},{y})");
        let back = region_local_to_tile(r, idx).unwrap();
        assert_eq!((back.x, back.y), (x, y), "round-trip ({x},{y})");
    }
    // Adjacent boundary cells on either side of x=0 and x=-256
    assert_ne!(RegionCoord::from_tile(-1, 0), RegionCoord::from_tile(0, 0));
    assert_ne!(RegionCoord::from_tile(-257, 0), RegionCoord::from_tile(-256, 0));
    assert_eq!(REGION_SIDE, 256);
}

#[test]
fn codec_handles_sparse_dense_full_region_and_payloads() {
    let w = world();
    let region = RegionCoord { x: -3, y: 2 };

    // Sparse + payload survives revert to baseline.
    let mut sparse = EditPage::new();
    sparse.set_matter(5, Matter::Obsidian, Matter::Stone);
    sparse.set_payload(
        5,
        Some(TilePayload {
            tag: 42,
            bytes: vec![1, 2, 3, 4],
        }),
    ).unwrap();
    // Revert material to baseline: material override removed, payload retained!
    sparse.set_matter(5, Matter::Stone, Matter::Stone);
    assert_eq!(sparse.edit_count(), 0);
    assert_eq!(sparse.payload_count(), 1);
    sparse.set_matter(100, Matter::Sand, Matter::Stone);

    let enc_s = sparse.encode(w, Profile::Continental, region, 9).unwrap();
    let (rev_s, dec_s) = EditPage::decode(w, Profile::Continental, region, Some(9), &enc_s).unwrap();
    assert_eq!(rev_s, 9);
    assert_eq!(dec_s.get_matter(5), None);
    assert_eq!(dec_s.get_matter(100), Some(Matter::Sand));
    assert_eq!(dec_s.get_payload(5).unwrap().tag, 42);
    assert_eq!(dec_s.get_payload(5).unwrap().bytes, vec![1, 2, 3, 4]);

    // 100%-edited region (65,536 distinct edits) switches cleanly to Dense encoding.
    let mut full = EditPage::new();
    for idx in 0..REGION_AREA {
        let m = match idx % 10 {
            0 => Matter::Air,
            1 => Matter::Water,
            2 => Matter::Lava,
            3 => Matter::Soil,
            4 => Matter::Stone,
            5 => Matter::Ice,
            6 => Matter::Reef,
            7 => Matter::Sand,
            8 => Matter::Aetherstone,
            _ => Matter::Obsidian,
        };
        full.set_matter(idx as u16, m, Matter::Bedrock);
    }
    assert_eq!(full.edit_count(), REGION_AREA);
    let enc_f = full.encode(w, Profile::Continental, region, 10).unwrap();
    assert!(enc_f.len() == 64 + REGION_AREA, "unexpected dense size: {}", enc_f.len());
    let (_, dec_f) = EditPage::decode(w, Profile::Continental, region, Some(10), &enc_f).unwrap();
    assert_eq!(dec_f.edit_count(), REGION_AREA);
    assert_eq!(dec_f.get_matter(0), Some(Matter::Air));
    assert_eq!(dec_f.get_matter(65535), Some(Matter::Ice));
}

#[test]
fn codec_rejects_corruption_wrong_world_and_bad_values() {
    let w = world();
    let other = WorldKey {
        id: [9u8; 16],
        ..w
    };
    let region = RegionCoord { x: 0, y: 1 };
    let mut page = EditPage::new();
    page.set_matter(1, Matter::Lava, Matter::Stone);
    let good = page.encode(w, Profile::Continental, region, 3).unwrap();

    // Truncated
    assert!(EditPage::decode(w, Profile::Continental, region, None, &good[..20]).is_err());
    // Bit flip in body (CRC fail)
    let mut flipped = good.clone();
    *flipped.last_mut().unwrap() ^= 0xFF;
    assert!(matches!(
        EditPage::decode(w, Profile::Continental, region, None, &flipped),
        Err(HorizonError::CorruptData { .. })
    ));
    // Wrong world
    assert!(matches!(
        EditPage::decode(other, Profile::Continental, region, None, &good),
        Err(HorizonError::WrongWorld)
    ));
    // Wrong profile
    assert!(EditPage::decode(w, Profile::Classic, region, None, &good).is_err());
    // Wrong region
    assert!(EditPage::decode(w, Profile::Continental, RegionCoord { x: 1, y: 1 }, None, &good).is_err());
    // Bad format version
    let mut bad_ver = good.clone();
    bad_ver[4] = 99;
    assert!(matches!(
        EditPage::decode(w, Profile::Continental, region, None, &bad_ver),
        Err(HorizonError::BadVersion { .. })
    ));
    // Bedrock rejected
    let mut bad_mat = EditPage::new();
    bad_mat.set_matter(0, Matter::Bedrock, Matter::Stone);
    assert!(bad_mat.encode(w, Profile::Continental, region, 1).is_err());
}
