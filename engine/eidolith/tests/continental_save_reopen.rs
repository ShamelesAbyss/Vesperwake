use eidolith::genesis::Size;
use eidolith::vesper_world::{crc32_ieee, VesperWorld, TILE_AIR};
use eidolith::worldforge::WorldKey;

fn key(id: u8) -> WorldKey {
    WorldKey { id: [id; 16], seed: -764, size: Size::Small }
}

#[test]
fn world_identity_mining_and_same_seed_isolation_survive_reopen() {
    let mut edited = VesperWorld::begin_continental(key(1), 1).unwrap();
    let unedited = VesperWorld::begin_continental(key(2), 2).unwrap();
    let x = edited.x.floor() as i32;
    let y = edited.surface(x);
    let natural = unedited.tile(x, y);
    assert_ne!(natural, TILE_AIR);
    assert!(edited.mine(1, 1, x, y));
    assert_eq!(edited.tile(x, y), TILE_AIR);
    assert_eq!(unedited.tile(x, y), natural);
    let encoded = edited.encode_save();
    assert_eq!(&encoded[..4], b"VPC1");
    assert_eq!(&encoded[38..42], b"VSPR");
    let reopened = VesperWorld::decode_save(&encoded, 3).unwrap();
    assert_eq!(reopened.continental_key(), Some(key(1)));
    assert_eq!(reopened.tile(x, y), TILE_AIR);
    assert_eq!(reopened.encode_save(), encoded);
    let other = VesperWorld::decode_save(&unedited.encode_save(), 4).unwrap();
    assert_eq!(other.continental_key(), Some(key(2)));
    assert_eq!(other.tile(x, y), natural);
}

#[test]
fn bad_profile_seed_or_crc_do_not_open_and_classic_keeps_exact_bytes() {
    let classic = VesperWorld::begin(-764, 10).encode_save();
    assert_eq!(&classic[..4], b"VSPR");
    let reopened = VesperWorld::decode_save(&classic, 11).unwrap();
    assert_eq!(reopened.continental_key(), None);
    assert_eq!(reopened.encode_save(), classic);

    let save = VesperWorld::begin_continental(key(1), 1).unwrap().encode_save();
    let body_end = save.len() - 4;
    assert!(VesperWorld::decode_save(&save[..save.len() - 1], 2).is_err());
    // Verify format checks independently of the outer CRC.
    for (offset, value) in [(7, 240), (31, 42), (32, 99), (33, 1), (37, 0)] {
        let mut bad = save.clone();
        bad[offset] = value;
        let repaired = crc32_ieee(&bad[..body_end]);
        bad[body_end..].copy_from_slice(&repaired.to_be_bytes());
        assert!(VesperWorld::decode_save(&bad, 3).is_err(), "accepted offset {offset}");
    }
}
