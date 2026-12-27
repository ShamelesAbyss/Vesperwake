#![allow(clippy::field_reassign_with_default)]
use eidolith::entropy::{
    EdgePolicy, EntropyCell, EntropyGeometry, EntropyMaterial, EntropyWorld, FieldConfig,
};
use eidolith::hyperion::HyperionExecutor;

#[test]
fn entropy_closed_basin_chambers_freeze_thaw_and_erosion_conservation() {
    // 1. Closed basin + connected pressurized chambers (U-tube equalization).
    let mut w = EntropyWorld::new(8, 4, EntropyGeometry::TopDownPlanar, EdgePolicy::ClosedReflective, 16).unwrap();
    for y in 0..4 {
        for x in 0..8 {
            let mut wall = EntropyCell::default();
            wall.elevation_cm = 1000; // rim separating the two chambers
            w.set_cell(x, y, wall).unwrap();
        }
    }
    let mut c_left = EntropyCell::default();
    c_left.elevation_cm = 0;
    c_left.water_mu = 1000;
    c_left.conduit_group = 7;
    let mut c_right = EntropyCell::default();
    c_right.elevation_cm = 0;
    c_right.water_mu = 100;
    c_right.conduit_group = 7;
    w.set_cell(0, 0, c_left).unwrap();
    w.set_cell(7, 3, c_right).unwrap();
    for _ in 0..20 {
        w.step_tick(None).unwrap();
    }
    assert_eq!(i128::from(w.total_h2o_mu()), w.ledger.expected_h2o_mu(), "closed basin must conserve H2O exactly");
    assert!(w.get_cell(7, 3).unwrap().water_mu > 400, "connected chamber must equalize pressure");

    // 2. Freeze-thaw cycle conserves total H2O (water_mu + ice_mu).
    let mut ft = EntropyWorld::new(4, 4, EntropyGeometry::TopDownPlanar, EdgePolicy::ClosedReflective, 8).unwrap();
    let mut pool = EntropyCell::default();
    pool.water_mu = 600;
    pool.temp_d10 = -100; // -10 C -> freezes
    ft.set_cell(1, 1, pool).unwrap();
    ft.step_tick(None).unwrap();
    assert!(ft.get_cell(1, 1).unwrap().ice_mu > 0);
    assert_eq!(i128::from(ft.total_h2o_mu()), ft.ledger.expected_h2o_mu());
    let mut warm = ft.get_cell(1, 1).unwrap();
    warm.temp_d10 = 100; // +10 C -> thaws
    ft.set_cell(1, 1, warm).unwrap();
    ft.step_tick(None).unwrap();
    assert!(ft.ledger.freeze_events > 0 && ft.ledger.thaw_events > 0);
    assert_eq!(i128::from(ft.total_h2o_mu()), ft.ledger.expected_h2o_mu());

    // 3. Flowing water over erodible soil conserves total sediment exactly.
    let mut er = EntropyWorld::new(6, 3, EntropyGeometry::TopDownPlanar, EdgePolicy::ClosedReflective, 8).unwrap();
    for x in 0..6 {
        let mut cell = EntropyCell::default();
        cell.elevation_cm = (6 - x) * 10;
        cell.material = EntropyMaterial::Soil;
        cell.erodible_mass_mu = 500;
        if x == 0 { cell.water_mu = 1200; }
        er.set_cell(x, 1, cell).unwrap();
    }
    let sed0 = er.total_sediment_mu();
    for _ in 0..16 {
        er.step_tick(None).unwrap();
    }
    assert_eq!(er.total_sediment_mu(), sed0, "erodible + suspended + deposited sediment must conserve");
    assert_eq!(er.total_sediment_mu(), er.ledger.expected_sediment_mu());
    assert!(er.get_cell(0, 1).unwrap().erodible_mass_mu < 500, "erosion should reduce bed mass");
}

#[test]
fn entropy_firebreaks_saturated_ground_collapse_fields_persistence_and_workers() {
    // 1a. Firebreak blocks fire from crossing x=2 to x=3..6.
    let mut f = EntropyWorld::new(7, 3, EntropyGeometry::TopDownPlanar, EdgePolicy::ClosedReflective, 8).unwrap();
    for x in 0..7 {
        let mut c = EntropyCell::default();
        c.material = EntropyMaterial::Timber;
        c.fuel_mu = 400;
        c.soil_moisture_mu = 100;
        if x == 0 { c.burning = true; c.temp_d10 = 3000; }
        if x == 2 { c.material = EntropyMaterial::FirebreakStone; c.fuel_mu = 0; }
        f.set_cell(x, 1, c).unwrap();
    }
    for _ in 0..6 {
        f.step_tick(None).unwrap();
    }
    assert!(!f.get_cell(3, 1).unwrap().burning, "firebreak must block spread to x=3");

    // 1b. Saturated ground halts fire spread across x=2..4.
    let mut sat = EntropyWorld::new(5, 3, EntropyGeometry::TopDownPlanar, EdgePolicy::ClosedReflective, 8).unwrap();
    for x in 0..5 {
        let mut c = EntropyCell::default();
        c.material = EntropyMaterial::Timber;
        c.fuel_mu = 400;
        c.soil_moisture_mu = if x == 2 { 800 } else { 100 };
        if x == 0 { c.burning = true; c.temp_d10 = 3000; }
        sat.set_cell(x, 1, c).unwrap();
    }
    for _ in 0..6 {
        sat.step_tick(None).unwrap();
    }
    assert!(!sat.get_cell(2, 1).unwrap().burning, "saturated ground must block fire at x=2");
    assert!(!sat.get_cell(3, 1).unwrap().burning, "fire must not cross saturated ground");

    // 2. Structural support collapse bounded per tick (SideViewVertical).
    let mut st = EntropyWorld::new(8, 4, EntropyGeometry::SideViewVertical, EdgePolicy::ClosedReflective, 2).unwrap();
    for x in 0..8 {
        let mut beam = EntropyCell::default();
        beam.material = EntropyMaterial::Timber;
        beam.is_pillar = x == 0;
        beam.durability = 100;
        st.set_cell(x, 1, beam).unwrap();
    }
    st.damage_cell(0, 1, 200); // remove pillar
    st.step_tick(None).unwrap();
    assert!(st.ledger.structural_collapses <= 2, "cascade must respect per-tick bound");
    for _ in 0..8 {
        st.step_tick(None).unwrap();
    }
    assert!(st.ledger.structural_collapses >= 4);

    // 3. Opposing influence fields neutralize with accounted ledger + ENT1 roundtrip.
    let mut fd = EntropyWorld::new(6, 4, EntropyGeometry::TopDownPlanar, EdgePolicy::ClosedReflective, 8).unwrap();
    fd.set_field_config(0, FieldConfig { diffusion_permille: 200, decay_permille: 0, opposition_weights: [0, 800, 0, 0] });
    fd.set_field_config(1, FieldConfig { diffusion_permille: 200, decay_permille: 0, opposition_weights: [800, 0, 0, 0] });
    fd.inject_field(1, 1, 0, 800).unwrap();
    fd.inject_field(2, 1, 1, 800).unwrap();
    for _ in 0..6 {
        fd.step_tick(None).unwrap();
    }
    assert!(fd.ledger.field_neutralized_total > 0, "opposing fields must neutralize");
    let encoded = fd.encode_ent1().unwrap();
    let decoded = EntropyWorld::decode_ent1(&encoded).unwrap();
    assert_eq!(fd.state_hash(), decoded.state_hash());

    // 4. Bit-exact worker scaling parity (1, 2, 4, 8 workers).
    let run = |workers: usize| -> u64 {
        let mut w = EntropyWorld::new(16, 16, EntropyGeometry::TopDownPlanar, EdgePolicy::ClosedReflective, 8).unwrap();
        for y in 0..16 {
            for x in 0..16 {
                let mut c = EntropyCell::default();
                c.elevation_cm = (x + y) * 5;
                c.water_mu = if (x + y) < 8 { 500 } else { 0 };
                c.material = EntropyMaterial::Soil;
                c.erodible_mass_mu = 200;
                w.set_cell(x, y, c).unwrap();
            }
        }
        let mut exec = if workers > 1 { Some(HyperionExecutor::new(workers, 64).unwrap()) } else { None };
        for _ in 0..10 {
            w.step_tick(exec.as_mut()).unwrap();
        }
        if let Some(e) = exec { e.shutdown(); }
        w.state_hash()
    };
    let h1 = run(1);
    for n in [2, 4, 8] {
        assert_eq!(h1, run(n), "ENTROPY diverged at {n} workers");
    }
}
