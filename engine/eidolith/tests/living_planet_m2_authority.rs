//! Operation Living Planet Milestone 2 — Single-authority `VesperWorld` progression,
//! VSPR v5 round-trip with Water Road journal, fail-closed corruption checks, and v1–v4 compat.

use eidolith::materials::CanonicalMaterial;
use eidolith::strata::WorldSizePreset;
use eidolith::vesper_world::{
    crc32_ieee, VesperWorld, MAX_EDITS, MAX_SAVE_LENGTH, MINE_INSUFFICIENT_TOOL, MINE_MINED,
    RECIPE_COPPER_PICK, RECIPE_FLINT_KNIFE, TILE_STONE,
};

fn stamp_crc(bytes: &mut [u8]) {
    let n = bytes.len();
    let crc = crc32_ieee(&bytes[..n - 4]);
    bytes[n - 4..].copy_from_slice(&crc.to_be_bytes());
}

fn find_mineral_nearby(w: &VesperWorld, target: CanonicalMaterial) -> Option<(i32, i32)> {
    for x in -48..=48 {
        let sy = w.surface(x);
        for dy in 2..=36 {
            let y = sy + dy;
            if w.mineral_at(x, y) == target {
                return Some((x, y));
            }
        }
    }
    None
}

fn mine_to_completion(w: &mut VesperWorld, sid: u64, eid: &mut u64, x: i32, y: i32) -> i32 {
    // Move player next to the target cell so reachability passes honestly.
    w.x = f64::from(x) + 0.5;
    w.y = f64::from(y - 1);
    let mut last = 0;
    for _ in 0..80 {
        w.clock_ticks += 1;
        *eid += 1;
        last = w.work_mine(sid, *eid, x, y);
        if last != eidolith::vesper_world::MINE_WORKING {
            break;
        }
    }
    last
}

#[test]
fn single_owner_vesper_world_progression_and_vspr_v5_roundtrip() {
    let sid = 7u64;
    let mut w = VesperWorld::begin(42, sid);
    w.geometry_preset = WorldSizePreset::Large as u8;
    let mut eid = 0u64;

    // Locate natural Flint, Copper, Iron deposits on the exact same VesperWorld.
    let mut flints = Vec::new();
    let mut coppers = Vec::new();
    let mut stones = Vec::new();
    for x in -64..=64 {
        let sy = w.surface(x);
        for dy in 2..=32 {
            let y = sy + dy;
            match w.mineral_at(x, y) {
                CanonicalMaterial::FlintDeposit if flints.len() < 3 => flints.push((x, y)),
                CanonicalMaterial::CopperOre if coppers.len() < 4 => coppers.push((x, y)),
                CanonicalMaterial::Stone if stones.len() < 4 && w.tile(x, y) == TILE_STONE => {
                    stones.push((x, y))
                }
                _ => {}
            }
        }
    }
    let iron = find_mineral_nearby(&w, CanonicalMaterial::IronOre).expect("must find iron seam");
    assert!(flints.len() >= 2, "must find >=2 flint");
    assert!(coppers.len() >= 3, "must find >=3 copper");
    assert!(stones.len() >= 3, "must find >=3 stone");

    // 1. Tier 0 rejects Copper with MINE_INSUFFICIENT_TOOL and ZERO mutation.
    let (cx0, cy0) = coppers[0];
    let before_edits = w.edit_count();
    let r_copper_fail = mine_to_completion(&mut w, sid, &mut eid, cx0, cy0);
    assert_eq!(r_copper_fail, MINE_INSUFFICIENT_TOOL);
    assert_eq!(w.edit_count(), before_edits);
    assert_eq!(w.copper, 0);
    assert_eq!(w.tile(cx0, cy0), TILE_STONE);

    // 2. Mine 2 Flint + 1 Stone at Tier 0 -> craft Flint Knife (raises tier to 1).
    for &(fx, fy) in &flints[..2] {
        assert_eq!(mine_to_completion(&mut w, sid, &mut eid, fx, fy), MINE_MINED);
    }
    for &(sx, sy) in &stones[..1] {
        assert_eq!(mine_to_completion(&mut w, sid, &mut eid, sx, sy), MINE_MINED);
    }
    assert_eq!(w.flint, 2);
    assert!(w.inventory[usize::from(TILE_STONE)] >= 3);
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    assert_eq!(w.tool_tier, 1);
    assert_eq!(w.flint, 0);
    // Double-craft refused cleanly.
    assert!(!w.craft_mineral_tool(RECIPE_FLINT_KNIFE));

    // 3. Tier 1 rejects Iron with MINE_INSUFFICIENT_TOOL and ZERO mutation.
    let (ix, iy) = iron;
    assert_eq!(
        mine_to_completion(&mut w, sid, &mut eid, ix, iy),
        MINE_INSUFFICIENT_TOOL
    );
    assert_eq!(w.iron, 0);
    assert_eq!(w.tile(ix, iy), TILE_STONE);

    // 4. Mine 3 Copper at Tier 1 -> craft Copper Pick (raises tier to 2).
    for &(cx, cy) in &coppers[..3] {
        assert_eq!(mine_to_completion(&mut w, sid, &mut eid, cx, cy), MINE_MINED);
    }
    assert_eq!(w.copper, 3);
    assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
    assert_eq!(w.tool_tier, 2);
    assert_eq!(w.copper, 0);

    // 5. Tier 2 mines Iron.
    assert_eq!(mine_to_completion(&mut w, sid, &mut eid, ix, iy), MINE_MINED);
    assert_eq!(w.iron, 1);
    assert_eq!(w.tile(ix, iy), 0);

    // Return the player to a legal open standing position (surface) before saving,
    // matching real play where blocked poses are rejected by decode_save.
    let safe_x = 0;
    w.x = f64::from(safe_x) + 0.5;
    w.y = f64::from(w.surface(safe_x)) - 1.0;

    // Ensure Water Road journal stays preserved alongside VSPR v5.
    let saved_x = w.x;
    let saved_y = w.y;
    let saved_edits = w.edit_count();
    let saved_stone = w.inventory[usize::from(TILE_STONE)];
    let encoded = w.encode_save();
    assert_eq!(&encoded[4..8], &5u32.to_be_bytes(), "must encode as VSPR v5");
    assert_eq!(encoded.len(), 104 + 9 * saved_edits);
    assert!(encoded.len() <= MAX_SAVE_LENGTH);

    // Round-trip into a brand new VesperWorld session.
    let reopened = VesperWorld::decode_save(&encoded, sid + 1).expect("v5 decode must succeed");
    assert_eq!(reopened.x, saved_x);
    assert_eq!(reopened.y, saved_y);
    assert_eq!(reopened.edit_count(), saved_edits);
    assert_eq!(reopened.inventory[usize::from(TILE_STONE)], saved_stone);
    assert_eq!(reopened.geometry_preset, WorldSizePreset::Large as u8);
    assert_eq!(reopened.tool_tier, 2);
    assert_eq!(reopened.flint, 0);
    assert_eq!(reopened.copper, 0);
    assert_eq!(reopened.iron, 1);
    assert_eq!(reopened.tile(ix, iy), 0);
    // Re-encoding produces identical bytes.
    assert_eq!(reopened.encode_save(), encoded);
}

#[test]
fn vspr_v5_rejects_corrupt_truncated_and_out_of_range_tails() {
    let mut w = VesperWorld::begin(9, 1);
    w.flint = 2;
    w.tool_tier = 1;
    let valid = w.encode_save();
    assert_eq!(valid.len(), 104);

    // Truncated v5 fails closed.
    assert!(VesperWorld::decode_save(&valid[..valid.len() - 1], 2).is_err());

    // Bad CRC fails closed.
    let mut bad_crc = valid.clone();
    bad_crc[10] ^= 0x01;
    assert!(VesperWorld::decode_save(&bad_crc, 2).is_err());

    // Out-of-range geometry_preset (7 > 6) fails closed even with valid CRC.
    let mut bad_preset = valid.clone();
    let tail_start = bad_preset.len() - 4 - 14;
    bad_preset[tail_start] = 7;
    stamp_crc(&mut bad_preset);
    assert!(VesperWorld::decode_save(&bad_preset, 2).is_err());

    // Out-of-range tool_tier (3 > 2) fails closed.
    let mut bad_tier = valid.clone();
    bad_tier[tail_start + 1] = 3;
    stamp_crc(&mut bad_tier);
    assert!(VesperWorld::decode_save(&bad_tier, 2).is_err());

    // Out-of-range flint count (> MAX_EDITS) fails closed.
    let mut bad_flint = valid.clone();
    bad_flint[tail_start + 2..tail_start + 6].copy_from_slice(&(MAX_EDITS as i32 + 1).to_be_bytes());
    stamp_crc(&mut bad_flint);
    assert!(VesperWorld::decode_save(&bad_flint, 2).is_err());
}

#[test]
fn legacy_v1_through_v4_saves_still_decode_cleanly() {
    let w = VesperWorld::begin(11, 1);
    let v3 = w.encode_save();
    assert_eq!(&v3[4..8], &3u32.to_be_bytes());
    assert_eq!(v3.len(), 74);
    assert!(VesperWorld::decode_save(&v3, 2).is_ok());

    // Downgrade to v2 (73 bytes) and v1 (65 bytes) and verify decode.
    let mut v2 = v3[..73].to_vec();
    v2[4..8].copy_from_slice(&2u32.to_be_bytes());
    stamp_crc(&mut v2);
    assert!(VesperWorld::decode_save(&v2, 3).is_ok());

    let mut v1 = v3[..65].to_vec();
    v1[4..8].copy_from_slice(&1u32.to_be_bytes());
    stamp_crc(&mut v1);
    assert!(VesperWorld::decode_save(&v1, 4).is_ok());

    // Construct a minimal v4 save (90 bytes: zero road flags, 0 fiber, -1 cut tick).
    let mut v4 = Vec::with_capacity(90);
    v4.extend_from_slice(&v3[..70]);
    v4[4..8].copy_from_slice(&4u32.to_be_bytes());
    v4.extend_from_slice(&0u32.to_be_bytes()); // flags
    v4.extend_from_slice(&0u32.to_be_bytes()); // fiber
    v4.extend_from_slice(&(-1i64).to_be_bytes()); // cut tick
    v4.extend_from_slice(&[0u8; 4]);
    stamp_crc(&mut v4);
    assert_eq!(v4.len(), 90);
    let dec4 = VesperWorld::decode_save(&v4, 5).expect("v4 decode must succeed");
    assert_eq!(dec4.tool_tier, 0);
    assert_eq!(dec4.geometry_preset, WorldSizePreset::Medium as u8);
}
