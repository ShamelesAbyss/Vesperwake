//! Operation Living Planet Milestone 3 — Unified Continental geology, provenance,
//! concealment, shelter/skylight, equal-seed world isolation, and Ascension progression proofs.

use eidolith::cataclysm::{Age, Blight, Boss, Difficulty, History, Identity, Victory};
use eidolith::genesis::{Size, World};
use eidolith::materials::CanonicalMaterial;
use eidolith::vesper_world::{
    VesperWorld, MINE_INSUFFICIENT_TOOL, PLACE_READY, RECIPE_COPPER_PICK, RECIPE_FLINT_KNIFE,
    TILE_AIR, TILE_LUMEN, TILE_STONE,
};
use eidolith::worldforge::WorldKey;

fn key(id_byte: u8, seed: i64) -> WorldKey {
    WorldKey {
        id: [id_byte; 16],
        seed,
        size: Size::Medium,
    }
}

#[test]
fn continental_minerals_respect_matter_and_never_revive_replaced_stone() {
    let k = key(0x11, 82);
    let mut w = VesperWorld::begin_continental(k, 1).expect("begin continental");
    // Find a natural Continental FlintDeposit and a CopperOre.
    let mut flint = None;
    let mut copper = None;
    for x in -96..=96 {
        let sy = w.surface(x);
        for dy in 1..=48 {
            let y = sy + dy;
            match w.mineral_at(x, y) {
                CanonicalMaterial::FlintDeposit if flint.is_none() => flint = Some((x, y)),
                CanonicalMaterial::CopperOre if copper.is_none() => copper = Some((x, y)),
                _ => {}
            }
            if flint.is_some() && copper.is_some() {
                break;
            }
        }
    }
    let (fx, fy) = flint.expect("must discover Flint in Continental stone");
    let (cx, cy) = copper.expect("must discover Copper in Continental stone");

    // Tier 0 cannot mine Continental Copper (zero mutation).
    w.x = f64::from(cx) + 0.5;
    w.y = f64::from(cy - 1);
    let before_edits = w.edit_count();
    let mut eid = 0u64;
    for _ in 0..4 {
        w.clock_ticks += 1;
        eid += 1;
        let res = w.work_mine(1, eid, cx, cy);
        if res == MINE_INSUFFICIENT_TOOL {
            break;
        }
    }
    assert_eq!(w.edit_count(), before_edits);
    assert_eq!(w.copper, 0);

    // Mine Continental Flint, then replace that exact cell with ordinary TILE_STONE.
    // Re-mining and reloading must yield ordinary Stone ONLY — never revive the Flint seam!
    w.x = f64::from(fx) + 0.5;
    w.y = f64::from(fy - 1);
    eid += 1;
    assert!(w.mine(1, eid, fx, fy));
    assert_eq!(w.flint, 1);
    assert_eq!(w.tile(fx, fy), TILE_AIR);

    eid += 1;
    assert_eq!(w.place(1, eid, fx, fy, TILE_STONE), PLACE_READY);
    assert_eq!(
        w.mineral_at(fx, fy),
        CanonicalMaterial::Stone,
        "placed stone must NEVER revive Flint inside the active session"
    );
    // In-session re-mine awards ordinary stone only — zero Flint duplication!
    eid += 1;
    assert!(w.mine(1, eid, fx, fy));
    assert_eq!(w.flint, 1, "re-mining replaced stone must NOT duplicate Flint");
    assert_eq!(w.tile(fx, fy), TILE_AIR);

    // Return player to legal open standing surface before saving.
    w.x = 0.5;
    w.y = f64::from(w.surface(0)) - 1.0;

    // Save & reopen while mined: TILE_AIR edit persists cleanly inside VPC1(v5), keeping flint=1 and vein gone.
    let saved = w.encode_save();
    let reopened = VesperWorld::decode_save(&saved, 2).expect("VPC1(v5) reopen");
    assert_eq!(reopened.tile(fx, fy), TILE_AIR);
    assert_eq!(reopened.flint, 1);
}

#[test]
fn concealed_ore_stays_hidden_until_exposed_to_air() {
    let k = key(0x22, 82);
    let w = VesperWorld::begin_continental(k, 1).expect("begin continental");
    let mut found_concealed = false;
    for x in -96..=96 {
        let sy = w.surface(x);
        for dy in 6..=40 {
            let y = sy + dy;
            if matches!(
                w.mineral_at(x, y),
                CanonicalMaterial::FlintDeposit | CanonicalMaterial::CopperOre | CanonicalMaterial::IronOre
            ) && w.tile(x - 1, y) != TILE_AIR
                && w.tile(x + 1, y) != TILE_AIR
                && w.tile(x, y - 1) != TILE_AIR
                && w.tile(x, y + 1) != TILE_AIR
            {
                assert_eq!(w.exposed_mineral_hint(x, y), 0, "buried ore must stay concealed");
                found_concealed = true;
                break;
            }
        }
        if found_concealed {
            break;
        }
    }
    assert!(found_concealed, "must find at least one concealed underground mineral cell");
}

#[test]
fn roof_shelter_and_skylight_update_and_survive_reopen() {
    let k = key(0x33, 82);
    let mut w = VesperWorld::begin_continental(k, 1).expect("begin continental");
    let px = w.x.floor() as i32;
    let py = w.y.floor() as i32;
    assert!(!w.is_sheltered_at(px, py), "open sky must be unsheltered");

    // Place a solid roof tile 2 cells above head.
    w.inventory[usize::from(TILE_STONE)] = 4;
    let ry = py - 2;
    assert_eq!(w.place(1, 1, px, ry, TILE_STONE), PLACE_READY);
    assert!(w.is_sheltered_at(px, py), "roof overhead must shelter cell");

    // Survives VPC1 save/reopen.
    let mut reopened = VesperWorld::decode_save(&w.encode_save(), 2).expect("reopen sheltered world");
    assert!(reopened.is_sheltered_at(px, py));

    // Break skylight -> unsheltered immediately.
    assert!(reopened.mine(2, 1, px, ry));
    assert!(!reopened.is_sheltered_at(px, py), "broken skylight must remove shelter");
}

#[test]
fn equal_seed_continental_worlds_stay_isolated_across_edits() {
    let k_a = key(0xAA, 82);
    let k_b = key(0xBB, 82);
    let mut a = VesperWorld::begin_continental(k_a, 1).expect("world A");
    let b = VesperWorld::begin_continental(k_b, 2).expect("world B");
    assert_eq!(a.surface(0), b.surface(0), "same seed shares base geography");
    assert_ne!(a.continental_key(), b.continental_key(), "distinct WorldKey IDs");

    let px = a.x.floor() as i32;
    let py = a.surface(px);
    assert!(a.mine(1, 1, px, py));
    assert_eq!(a.tile(px, py), TILE_AIR);
    assert_ne!(b.tile(px, py), TILE_AIR, "world B must remain untouched");

    // Also verify installed lamp provenance over a non-Lumen tile.
    a.inventory[usize::from(TILE_LUMEN)] = 1;
    assert_eq!(a.place(1, 2, px, py, TILE_LUMEN), PLACE_READY);
    assert!(a.is_placed_lumen(px, py));
    assert_eq!(a.mineral_at(px, py), CanonicalMaterial::InstalledLamp);
    assert_ne!(b.mineral_at(px, py), CanonicalMaterial::InstalledLamp);
}

#[test]
fn mineral_tool_progression_and_six_victory_ascension_invariants() {
    // Mineral tool graph has zero cycles and strict tier ordering.
    let mut w = VesperWorld::begin_continental(key(0x44, 82), 1).expect("world");
    assert_eq!(w.tool_tier, 0);
    assert!(!w.craft_mineral_tool(RECIPE_COPPER_PICK), "cannot skip straight to copper pick without copper");
    w.flint = 2;
    w.inventory[usize::from(TILE_STONE)] = 3;
    assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    assert_eq!(w.tool_tier, 1);
    w.copper = 3;
    assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
    assert_eq!(w.tool_tier, 2);

    // CATACLYSM Ascension: 5 unique wins keep Easy unchanged; repeat does not advance;
    // 6th unique victory triggers Sundering/Ascension and Hard combat once.
    let id = Identity {
        world: World {
            size: Size::Medium,
            seed: 82,
        },
        slot_id: 1,
    };
    let mut h = History::new(id, Difficulty::Easy, Blight::Nullbloom);
    let unique_six = [
        Boss::FenCrown,
        Boss::BellEater,
        Boss::PearlWidow,
        Boss::StormKite,
        Boss::KilnHeart,
        Boss::TideFather,
    ];
    for &boss in &unique_six[..5] {
        assert_eq!(h.defeat(boss), Some(Victory::First(boss)));
        assert_ne!(h.age(), Age::Ascension, "must not ascend before 6th unique victory");
        assert_eq!(h.difficulty(), Difficulty::Easy);
    }
    // Repeat victory of FenCrown does NOT advance Ascension.
    assert_eq!(h.defeat(Boss::FenCrown), Some(Victory::Repeat));
    assert_ne!(h.age(), Age::Ascension, "repeat boss must NEVER trigger Ascension");
    assert_eq!(h.difficulty(), Difficulty::Easy);

    // 6th distinct qualifying victory triggers Sundering + Ascension once.
    assert_eq!(
        h.defeat(unique_six[5]),
        Some(Victory::Sundering(unique_six[5]))
    );
    assert_eq!(h.age(), Age::Ascension);
    assert_eq!(h.difficulty(), Difficulty::Hard);
}
