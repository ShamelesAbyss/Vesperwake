// SPDX-License-Identifier: Apache-2.0
//! Frozen original VSPR saves from Vesperwake v0.0.3, 7c798f131700371002f8e45970d7b1af45032b74.
//! Captured from that release's Rust library on a host, outside Android storage.
//! For each seed begin session 1, walk right 24 ticks, wait 12. Two columns
//! behind the player, mine three tiles down from the surface. Press the earth
//! into stone, replace the top tile with it and mine the next tile to the right.
//! Retain the bytes below even when new world generation or serialization changes.

use eidolith::vesper_world::{VesperWorld, PLACE_READY, TILE_AIR, TILE_MOSS, TILE_STONE};

const SAVES: [(i64, i32, i32, &str); 3] = [
    (
        8,
        1,
        10,
        concat!(
            "5653505200000003000000000000000840091eb851eb851e40228ed916872b08",
            "0000000000000000000000000200000000000000000000000000000004000000",
            "010000000a03000000010000000b00000000010000000c00000000020000000a",
            "0000000000000000240054b28628"
        ),
    ),
    (
        -9041,
        18,
        4,
        concat!(
            "5653505200000003ffffffffffffdcaf403423d70a3d70a0400a3b645a1cac08",
            "0000000000000000000000000200000000000000000000000000000004000000",
            "1200000004030000001200000005000000001200000006000000001300000004",
            "00000000000000002400430796ba"
        ),
    ),
    (
        i64::MAX,
        4,
        8,
        concat!(
            "56535052000000037fffffffffffffff40188f5c28f5c296401d1db22d0e5604",
            "0000000000000000000000000200000000000000000000000000000004000000",
            "040000000803000000040000000900000000040000000a000000000500000008",
            "0000000000000000240073e19b9a"
        ),
    ),
];

#[test]
fn convergence_edits_stock_and_pose_survive_upgrade_and_another_session() {
    for (seed, x, y, fixture) in SAVES {
        let original: Vec<u8> = (0..fixture.len())
            .step_by(2)
            .map(|i| u8::from_str_radix(&fixture[i..i + 2], 16).unwrap())
            .collect();
        let mut upgraded = VesperWorld::decode_save(&original, 2).unwrap();
        assert_eq!(upgraded.seed, seed);
        assert_eq!(upgraded.clock_ticks, 36);
        assert_eq!(upgraded.inventory, [0, 2, 0, 0, 0, 0]);
        assert_eq!(upgraded.tile(x, y), TILE_STONE);
        for (dx, dy) in [(0, 1), (0, 2), (1, 0)] {
            assert_eq!(upgraded.tile(x + dx, y + dy), TILE_AIR);
        }
        assert_eq!(
            upgraded.encode_save(),
            original,
            "old save changed on open, seed {seed}"
        );

        // An event from the old session cannot consume carried material.
        assert_ne!(upgraded.place(1, 6, x + 1, y, TILE_MOSS), PLACE_READY);
        assert_eq!(upgraded.encode_save(), original);
        assert_eq!(upgraded.place(2, 1, x + 1, y, TILE_MOSS), PLACE_READY);
        upgraded.step_tick(1.0, false);
        let changed = upgraded.encode_save();
        let reopened = VesperWorld::decode_save(&changed, 3).unwrap();
        assert_eq!(reopened.clock_ticks, 37);
        assert_eq!(reopened.inventory, [0, 1, 0, 0, 0, 0]);
        assert_eq!(reopened.tile(x + 1, y), TILE_MOSS);
        assert_eq!(reopened.tile(x, y), TILE_STONE);
        assert_eq!(reopened.encode_save(), changed);

        let mut truncated = original;
        truncated.pop();
        assert!(VesperWorld::decode_save(&truncated, 4).is_err());
    }
}
