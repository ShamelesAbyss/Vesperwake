//! Section 03 — Canonical material translation table regression tests.
//!
//! Ensures zero silent numeric-cast collisions between legacy `vesper_world::TILE_*`
//! (`0=Air, 1=Moss, 2=Earth, 3=Stone, 4=Lumen, 5=Bedrock`) and M1
//! `living_planet::MaterialId` (`0=Air, 1=Soil, 2=Stone, 3=Bedrock, 4=Flint, 5=Copper, 6=Iron, 7=Lumen`).

use eidolith::living_planet::MaterialId;
use eidolith::materials::{
    from_legacy_tile, from_m1_material_id, material_behavior, to_legacy_tile, to_m1_material_id,
    CanonicalMaterial, MaterialDecodeError,
};
use eidolith::vesper_world::{
    TILE_AIR, TILE_BEDROCK, TILE_EARTH, TILE_LUMEN, TILE_MOSS, TILE_STONE,
};

#[test]
fn legacy_tile_codes_map_explicitly_and_preserve_lumen_distinction() {
    assert_eq!(from_legacy_tile(TILE_AIR, false), Ok(CanonicalMaterial::Air));
    assert_eq!(from_legacy_tile(TILE_MOSS, false), Ok(CanonicalMaterial::Moss));
    assert_eq!(from_legacy_tile(TILE_EARTH, false), Ok(CanonicalMaterial::Earth));
    assert_eq!(from_legacy_tile(TILE_STONE, false), Ok(CanonicalMaterial::Stone));
    assert_eq!(from_legacy_tile(TILE_BEDROCK, false), Ok(CanonicalMaterial::Bedrock));

    // Natural concealed Lumen seam vs player-installed lamp share legacy code 4,
    // but carry distinct canonical identities and behaviors.
    let natural = from_legacy_tile(TILE_LUMEN, false).expect("natural lumen");
    let installed = from_legacy_tile(TILE_LUMEN, true).expect("installed lamp");
    assert_eq!(natural, CanonicalMaterial::NaturalLumenSeam);
    assert_eq!(installed, CanonicalMaterial::InstalledLamp);
    assert_ne!(natural, installed);

    let natural_beh = material_behavior(natural);
    let lamp_beh = material_behavior(installed);
    assert!(natural_beh.concealed_until_exposed);
    assert!(!lamp_beh.concealed_until_exposed);
    assert!(natural_beh.emits_light);
    assert!(lamp_beh.emits_light);
    assert!(lamp_beh.solid);

    // Round-trip back to legacy wire codes.
    assert_eq!(to_legacy_tile(CanonicalMaterial::Air), Some(TILE_AIR));
    assert_eq!(to_legacy_tile(CanonicalMaterial::Moss), Some(TILE_MOSS));
    assert_eq!(to_legacy_tile(CanonicalMaterial::Earth), Some(TILE_EARTH));
    assert_eq!(to_legacy_tile(CanonicalMaterial::Stone), Some(TILE_STONE));
    assert_eq!(to_legacy_tile(CanonicalMaterial::NaturalLumenSeam), Some(TILE_LUMEN));
    assert_eq!(to_legacy_tile(CanonicalMaterial::InstalledLamp), Some(TILE_LUMEN));
    assert_eq!(to_legacy_tile(CanonicalMaterial::Bedrock), Some(TILE_BEDROCK));
    // M1 minerals require explicit representation (never silently cast to legacy tiles).
    assert_eq!(to_legacy_tile(CanonicalMaterial::FlintDeposit), None);
    assert_eq!(to_legacy_tile(CanonicalMaterial::CopperOre), None);
    assert_eq!(to_legacy_tile(CanonicalMaterial::IronOre), None);
}

#[test]
fn m1_material_ids_translate_without_numeric_cast_collision() {
    assert_eq!(from_m1_material_id(MaterialId::Air as u8), Ok(CanonicalMaterial::Air));
    assert_eq!(from_m1_material_id(MaterialId::Soil as u8), Ok(CanonicalMaterial::Earth));
    assert_eq!(from_m1_material_id(MaterialId::Stone as u8), Ok(CanonicalMaterial::Stone));
    assert_eq!(from_m1_material_id(MaterialId::Bedrock as u8), Ok(CanonicalMaterial::Bedrock));
    assert_eq!(from_m1_material_id(MaterialId::Flint as u8), Ok(CanonicalMaterial::FlintDeposit));
    assert_eq!(from_m1_material_id(MaterialId::Copper as u8), Ok(CanonicalMaterial::CopperOre));
    assert_eq!(from_m1_material_id(MaterialId::Iron as u8), Ok(CanonicalMaterial::IronOre));
    assert_eq!(from_m1_material_id(MaterialId::Lumen as u8), Ok(CanonicalMaterial::NaturalLumenSeam));

    // Critical collision proof: raw byte 4 and byte 5 mean COMPLETELY different things!
    assert_ne!(
        from_legacy_tile(4, false).unwrap(),
        from_m1_material_id(4).unwrap(),
        "TILE_LUMEN(4) must never collide with MaterialId::Flint(4)"
    );
    assert_ne!(
        from_legacy_tile(5, false).unwrap(),
        from_m1_material_id(5).unwrap(),
        "TILE_BEDROCK(5) must never collide with MaterialId::Copper(5)"
    );
    assert_ne!(
        from_legacy_tile(4, true).unwrap(),
        from_m1_material_id(4).unwrap(),
        "InstalledLamp(legacy 4) must never collide with MaterialId::Flint(4)"
    );

    // Reverse M1 translation.
    assert_eq!(to_m1_material_id(CanonicalMaterial::Air), Some(MaterialId::Air));
    assert_eq!(to_m1_material_id(CanonicalMaterial::Moss), Some(MaterialId::Soil));
    assert_eq!(to_m1_material_id(CanonicalMaterial::Earth), Some(MaterialId::Soil));
    assert_eq!(to_m1_material_id(CanonicalMaterial::Stone), Some(MaterialId::Stone));
    assert_eq!(to_m1_material_id(CanonicalMaterial::Bedrock), Some(MaterialId::Bedrock));
    assert_eq!(to_m1_material_id(CanonicalMaterial::FlintDeposit), Some(MaterialId::Flint));
    assert_eq!(to_m1_material_id(CanonicalMaterial::CopperOre), Some(MaterialId::Copper));
    assert_eq!(to_m1_material_id(CanonicalMaterial::IronOre), Some(MaterialId::Iron));
    assert_eq!(to_m1_material_id(CanonicalMaterial::NaturalLumenSeam), Some(MaterialId::Lumen));
    assert_eq!(to_m1_material_id(CanonicalMaterial::InstalledLamp), Some(MaterialId::Lumen));
}

#[test]
fn unknown_codes_fail_closed_instead_of_turning_into_air() {
    for bad in [6u8, 7, 42, 99, 255] {
        assert_eq!(
            from_legacy_tile(bad, false),
            Err(MaterialDecodeError::UnknownLegacyTile(bad))
        );
        assert_eq!(
            from_legacy_tile(bad, true),
            Err(MaterialDecodeError::UnknownLegacyTile(bad))
        );
    }
    for bad in [8u8, 9, 42, 99, 255] {
        assert_eq!(
            from_m1_material_id(bad),
            Err(MaterialDecodeError::UnknownM1MaterialId(bad))
        );
    }
}

#[test]
fn deliberate_swap_table_is_detected_by_invariant_check() {
    // Helper representing the invariant validator any migration must run.
    fn check_legacy_table(decode: fn(u8) -> Result<CanonicalMaterial, MaterialDecodeError>) -> bool {
        let cases = [
            (TILE_AIR, CanonicalMaterial::Air),
            (TILE_MOSS, CanonicalMaterial::Moss),
            (TILE_EARTH, CanonicalMaterial::Earth),
            (TILE_STONE, CanonicalMaterial::Stone),
            (TILE_LUMEN, CanonicalMaterial::NaturalLumenSeam),
            (TILE_BEDROCK, CanonicalMaterial::Bedrock),
        ];
        cases.iter().all(|&(raw, expected)| {
            decode(raw) == Ok(expected)
                && to_legacy_tile(expected) == Some(raw)
                && material_behavior(expected).solid == (expected != CanonicalMaterial::Air)
        })
    }

    fn valid_decode(raw: u8) -> Result<CanonicalMaterial, MaterialDecodeError> {
        from_legacy_tile(raw, false)
    }

    // Deliberately poisoned table mimicking a direct numeric cast collision (TILE_LUMEN<->Flint, TILE_BEDROCK<->Copper).
    fn swapped_decode(raw: u8) -> Result<CanonicalMaterial, MaterialDecodeError> {
        match raw {
            4 => Ok(CanonicalMaterial::FlintDeposit),
            5 => Ok(CanonicalMaterial::CopperOre),
            other => from_legacy_tile(other, false),
        }
    }

    assert!(check_legacy_table(valid_decode));
    assert!(
        !check_legacy_table(swapped_decode),
        "Invariant validator must catch swapped TILE_LUMEN/Flint and TILE_BEDROCK/Copper mapping"
    );
}

#[test]
fn tool_tier_and_yield_invariants_hold_for_all_canonical_materials() {
    assert_eq!(material_behavior(CanonicalMaterial::FlintDeposit).required_tool_tier, 0);
    assert_eq!(material_behavior(CanonicalMaterial::CopperOre).required_tool_tier, 1);
    assert_eq!(material_behavior(CanonicalMaterial::IronOre).required_tool_tier, 2);
    assert_eq!(material_behavior(CanonicalMaterial::Bedrock).required_tool_tier, u8::MAX);
    assert_eq!(material_behavior(CanonicalMaterial::Bedrock).yield_count, 0);
    assert_eq!(material_behavior(CanonicalMaterial::Air).solid, false);
    assert_eq!(material_behavior(CanonicalMaterial::Stone).solid, true);
}
