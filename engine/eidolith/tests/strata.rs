use eidolith::strata::{OceanSide, StrataWorld, VerticalStratum, WorldSizePreset};

#[test]
fn all_seven_presets_match_genesis_canonical_dimensions() {
    assert_eq!(WorldSizePreset::ALL.len(), 7);
    for (strata_p, genesis_p) in WorldSizePreset::ALL.iter().zip(eidolith::genesis::Size::ALL.iter()) {
        let (sw, sh) = strata_p.dimensions();
        let (gw, gh) = genesis_p.dimensions();
        assert_eq!((sw, sh), (gw as i64, gh as i64));
    }
    assert_eq!(WorldSizePreset::Titanic.dimensions(), (131_072, 4_096));
    assert!(WorldSizePreset::Titanic.logical_tile_count() >= 536_870_912);
    assert!(WorldSizePreset::Tiny.logical_tile_count() < WorldSizePreset::Titanic.logical_tile_count());
}

#[test]
fn resident_chunk_cache_stays_bounded_on_titanic_world() {
    let mut world = StrataWorld::new(42, WorldSizePreset::Titanic, 16);
    for i in 0..200 {
        world.ensure_chunk_loaded(i - 100, (i % 7) - 3);
    }
    assert_eq!(world.resident_chunk_count(), 16);
    assert_eq!(world.peak_resident_chunks(), 16);
    assert_eq!(world.generated_chunk_count(), 200);
    assert_eq!(world.evicted_chunk_count(), 184);
}

#[test]
fn eight_vertical_strata_and_both_oceans_are_classified() {
    let world = StrataWorld::new(99, WorldSizePreset::Large, 16);
    let (w, h) = WorldSizePreset::Large.dimensions();
    assert_eq!(world.classify_stratum(-h / 2), VerticalStratum::AstralFrontier);
    assert_eq!(world.classify_stratum(0), VerticalStratum::HollowDeeps);
    assert_eq!(world.classify_stratum(h / 2 - 1), VerticalStratum::Infernum);
    assert_eq!(world.ocean_boundary(-w / 2), Some(OceanSide::West));
    assert_eq!(world.ocean_boundary(w / 2), Some(OceanSide::East));
    assert_eq!(world.ocean_boundary(0), None);
}

#[test]
fn sparse_edits_roundtrip_atomically_via_est1_snapshot() {
    let mut a = StrataWorld::new(777, WorldSizePreset::Colossal, 16);
    a.set_edit(-5000, 12, 4);
    a.set_edit(5000, -90, 2);
    let snap = a.export_sparse_snapshot();

    let mut b = StrataWorld::new(777, WorldSizePreset::Colossal, 16);
    assert_eq!(b.import_sparse_snapshot(&snap), Ok(2));
    assert_eq!(b.get_edit(-5000, 12), Some(4));
    assert_eq!(b.get_edit(5000, -90), Some(2));
    assert!(b.import_sparse_snapshot(b"BAD!").is_err());
}
