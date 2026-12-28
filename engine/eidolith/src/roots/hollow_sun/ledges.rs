// SPDX-License-Identifier: Apache-2.0
//! Survey unmodified chambers from both dry seats. The paid trip from
//! landing exercises the lamp and pick separately in hollow_sun::tests.
use super::{VesperWorld, SUN, TILE_AIR, TILE_LUMEN, TILE_STONE};
use crate::genesis::Size::{Small, Tiny};
use crate::worldforge::{watershed::ForgeConfig, WorldKey};

fn profile(values: &[(usize, i8)]) -> ForgeConfig {
    let mut config = ForgeConfig::default();
    for &(slot, value) in values {
        config.0[slot] = value;
    }
    config
}

#[test]
fn natural_solar_ledges_keep_the_same_lens_from_either_shoulder() {
    // World-space coordinates measured from the unedited C4 terrain plane.
    // Dial indices follow the nine Android World Forge presets in ForgeSpec.
    let ledges = [
        // Continental
        (12, Tiny, 75, 19, profile(&[])),
        // Watershed
        (
            -905,
            Tiny,
            402,
            162,
            profile(&[(0, -1), (6, 3), (9, 2), (19, 3), (7, 1)]),
        ),
        // Overdrive
        (
            541,
            Tiny,
            46,
            80,
            profile(&[(1, 2), (2, 3), (5, 2), (11, 1), (17, 3), (21, 2)]),
        ),
        // Archipelago
        (
            -71432969,
            Tiny,
            -435,
            76,
            profile(&[(3, 3), (4, 3), (20, 2), (9, 1)]),
        ),
        // Highlands
        (
            51,
            Tiny,
            -339,
            18,
            profile(&[(0, 2), (1, 3), (2, 1), (7, 2), (10, 3)]),
        ),
        // Deep Country
        (
            21,
            Tiny,
            335,
            7,
            profile(&[(11, 3), (12, 2), (13, 3), (16, 2), (22, 1)]),
        ),
        // Celestial Frontier
        (
            142,
            Tiny,
            -14,
            44,
            profile(&[(0, 1), (1, 1), (14, 3), (18, 1)]),
        ),
        // Masons' Road
        (
            83,
            Tiny,
            -121,
            26,
            profile(&[(7, 2), (15, 1), (22, -2), (23, 3)]),
        ),
        // Cold Expanse
        (
            -55,
            Tiny,
            -177,
            31,
            profile(&[(8, 2), (10, 1), (15, -2), (18, 3), (22, 2), (23, -2)]),
        ),
        // Larger map with an independent surface offset.
        (-71432969, Small, 231, 51, profile(&[])),
    ];
    for (seed, size, x, y, config) in ledges {
        let key = WorldKey {
            seed,
            size,
            id: [35; 16],
        };
        let mut w = VesperWorld::begin_forged(key, 1, config).unwrap();
        assert!(w.edits.is_empty());
        assert_eq!(w.natural(x, y), TILE_LUMEN);
        assert!(!w.is_placed_lumen(x, y));
        for rise in 1..=10 {
            assert!(w.open_dry((x, y - rise)));
        }
        for col in x - 3..=x + 3 {
            assert_eq!(w.natural(col, y - 6), TILE_AIR);
            assert!(w.open_dry((col, y - 6)));
        }
        for side in [-1, 1] {
            let (seat, bulb, seam) = (x - side, x - 2 * side, x + side);
            for col in [seat, bulb, seam] {
                assert_eq!(w.natural(col, y), TILE_STONE);
                assert!(w.open_dry((col, y - 1)));
            }
            // Geometry fixture only. Move the observer, never a terrain cell.
            w.x = f64::from(seat) + 0.5;
            w.y = f64::from(y) - 0.7225;
            assert!(w.is_grounded() && !w.blocked(w.x, w.y));
            assert!(w.reachable(bulb, y - 1) && w.reachable(seam, y));
            let before = w.encode_save();
            let page = w.roots_frame(126);
            assert_eq!(
                &page[..7],
                &[SUN, x, y, 0, 0, 0, 0],
                "seed {seed}, side {side}"
            );
            assert_eq!(w.encode_save(), before);
            let back = VesperWorld::decode_save(&before, 2).unwrap();
            assert_eq!(back.roots_frame(126), page);
            assert_eq!(back.encode_save(), before);
        }
    }
}
