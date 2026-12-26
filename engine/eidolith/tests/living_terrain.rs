use eidolith::living_terrain::{
    LivingTerrainWorld2D, CELL_FLAG_PROTECTED, FLUID_FULL, IGNITION_TEMP_D10,
};
use eidolith::worldforge::cosmogenesis::materials::CosmoMatter;

#[test]
fn sand_falls_reservoir_levels_lava_quenches_and_codec_roundtrips() {
    let mut w = LivingTerrainWorld2D::new(16);
    // Floor at y=6
    for x in 0..=8 {
        w.set_matter(x, 6, CosmoMatter::Stone, true);
    }
    // Falling sand column
    w.set_matter(1, 2, CosmoMatter::Sand, false);
    for _ in 0..16 {
        w.step();
    }
    assert_eq!(w.get(1, 5).matter, CosmoMatter::Sand);

    // Water + Lava -> Obsidian / Stone + Steam
    w.set_matter(4, 5, CosmoMatter::Lava, false);
    w.set_matter(5, 5, CosmoMatter::Water, false);
    let mut reacted = false;
    for _ in 0..12 {
        let st = w.step();
        if st.reactions > 0 {
            reacted = true;
            break;
        }
    }
    assert!(reacted);
    assert_eq!(w.get(4, 5).matter, CosmoMatter::Obsidian);

    // Protected timber never ignites; unprotected timber ignites at high temp
    let mut c_prot = w.get(2, 5);
    c_prot.matter = CosmoMatter::Timber;
    c_prot.temp_d10 = IGNITION_TEMP_D10 + 400;
    c_prot.flags = CELL_FLAG_PROTECTED;
    w.set_cell(2, 5, c_prot);
    let mut c_free = c_prot;
    c_free.flags = 0;
    w.set_cell(7, 5, c_free);
    for _ in 0..4 {
        w.step();
    }
    assert_eq!(w.get(2, 5).matter, CosmoMatter::Timber);
    assert_eq!(w.get(7, 5).matter, CosmoMatter::CharredWood);

    // Water conservation across lateral spread at Titanic coord (500_000, 200)
    let mut titanic = LivingTerrainWorld2D::new(8);
    let bx = 500_000;
    let by = 200;
    for x in (bx - 4)..=(bx + 4) {
        titanic.set_matter(x, by + 2, CosmoMatter::Stone, true);
    }
    titanic.set_matter(bx, by, CosmoMatter::Water, false);
    let before = titanic.audit_conservation().water_units;
    assert_eq!(before, u64::from(FLUID_FULL));
    for _ in 0..20 {
        titanic.step();
    }
    let after = titanic.audit_conservation().water_units;
    assert_eq!(before, after, "water units must conserve exactly");

    let enc = titanic.save_bytes();
    let dec = LivingTerrainWorld2D::load_bytes(&enc, 8).unwrap();
    assert_eq!(dec.audit_conservation().water_units, after);
}
