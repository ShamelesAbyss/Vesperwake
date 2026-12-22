//! Integration tests for LUMEN atmosphere hysteresis, material appearance,
//! time-of-day response, emissive glow, and lit cross-section rendering.

use eidolith::genesis::Size;
use eidolith::lumen_atmosphere::{
    material_appearance, render_lit_cross_section_rgb, AtmosphereBlender, BiomeAtmosphereWeights,
};
use eidolith::worldforge::cosmogenesis::descriptor::{ModifierFlags, WorldDescriptor};
use eidolith::worldforge::cosmogenesis::materials::CosmoMatter;
use eidolith::worldforge::cosmogenesis::plan::WorldPlan;
use eidolith::worldforge::overdrive::{LightRgb, LightingField};

#[test]
fn atmosphere_hysteresis_prevents_single_tile_biome_snap() {
    let coastal = BiomeAtmosphereWeights {
        coastal: 1.0, highland: 0.0, arid: 0.0, cavern: 0.0, thermal: 0.0,
    };
    let desert_spike = BiomeAtmosphereWeights {
        coastal: 0.0, highland: 0.0, arid: 1.0, cavern: 0.0, thermal: 0.0,
    };

    // Unsmoothed direct lookup snaps 100% instantly (negative control)
    let raw_delta = (desert_spike.arid - coastal.arid).abs();
    assert!(raw_delta > 0.99);

    // Hysteresis blender absorbs a single foreign tile spike smoothly
    let mut blender = AtmosphereBlender::new(coastal, 0.08);
    let after_one = blender.step_toward(desert_spike);
    assert!(after_one.arid < 0.10, "single foreign tile must not snap sky to desert: {}", after_one.arid);
    assert!(after_one.coastal > 0.90);

    // Sustained travel genuinely transitions the atmosphere
    for _ in 0..40 {
        blender.step_toward(desert_spike);
    }
    assert!(blender.current.arid > 0.90);
}

#[test]
fn material_appearance_time_of_day_and_lit_cross_section() {
    let lava = material_appearance(CosmoMatter::Lava);
    let stone = material_appearance(CosmoMatter::Stone);
    let water = material_appearance(CosmoMatter::Water);
    assert!(lava.emission[0] > 200, "lava must emit warm light");
    assert_eq!(stone.emission, [0, 0, 0]);
    assert!(water.water_caustic && water.transmittance > 150);

    let coastal = BiomeAtmosphereWeights {
        coastal: 1.0, highland: 0.0, arid: 0.0, cavern: 0.0, thermal: 0.0,
    };
    let midnight = coastal.sky_zenith_rgb(0.0);
    let noon = coastal.sky_zenith_rgb(0.5);
    assert!(noon[2] > midnight[2], "noon sky must be brighter than midnight sky");

    let plan = WorldPlan::build(WorldDescriptor::new(Size::Tiny, 20261220, ModifierFlags::FAULT_SEASON));
    let x0 = -64;
    let y0 = (plan.sea_y - 32).max(0);
    let mut lf = LightingField::new(x0, y0, 128, 64, LightRgb { r: 220, g: 230, b: 255 });
    lf.rebuild_reference(|x, y| {
        if plan.descriptor.contains(x, y) {
            let m = eidolith::worldforge::cosmogenesis::pipeline::sample_cosmo_matter(&plan, x, y);
            if m == CosmoMatter::Air { 18 } else if m == CosmoMatter::Water { 45 } else { 220 }
        } else {
            18
        }
    });
    let frame = render_lit_cross_section_rgb(&plan, &lf, x0, y0, 128, 64, 0.45);
    assert_eq!(frame.len(), 128 * 64 * 3);
    assert!(frame.iter().any(|&v| v > 120));
}
