use eidolith::lumen_v2::{
    LocalLightSource2D, LumenLightGrid2D, LumenParticleSystem2D, LumenQualityPreset, WeatherKind,
};
use eidolith::parallel::{map_indexed_deterministic, ParallelConfig};
use eidolith::worldforge::cosmogenesis::materials::CosmoMatter;

#[test]
fn lumen_v2_rgb_light_particles_and_parallel_determinism() {
    let mut grid = LumenLightGrid2D::new(32, 24);
    let lights = [LocalLightSource2D {
        x: 10.5,
        y: 8.5,
        r: 255,
        g: 160,
        b: 60,
        intensity: 1.0,
        radius: 8.0,
        flicker_amp: 0.05,
        phase: 0.0,
    }];
    grid.rebuild(0, 0, &lights, 1.0, LumenQualityPreset::Ultra, |_x, y| {
        if y == 4 {
            CosmoMatter::Stone
        } else {
            CosmoMatter::Air
        }
    });
    let lit = grid.sample_rgb(10, 8);
    let dark = grid.sample_rgb(28, 20);
    assert!(lit[0] > dark[0] && lit[0] > lit[2], "warm torchlight expected: {lit:?} vs {dark:?}");

    let mut ps = LumenParticleSystem2D::new(8192);
    ps.emit_impact_sparks(5.0, 5.0, 128, [1.0, 0.8, 0.2, 1.0], true);
    ps.emit_weather(WeatherKind::Rain, 16.0, 10.0, 24.0, 64, |_x, _y| false);
    assert!(ps.active_count() >= 180);
    ps.step(1.0 / 60.0);
    let mut floats = Vec::new();
    let mut flags = Vec::new();
    let encoded = ps.encode_quads(0.0, 0.0, 16.0, 8192, &mut floats, &mut flags);
    assert_eq!(encoded, ps.active_count());
    assert_eq!(floats.len(), encoded * 16);

    // Parallel determinism check: 1 thread vs 8 threads produce bit-identical Vec<u64>
    let inputs: Vec<u64> = (0..2048).collect();
    let single = map_indexed_deterministic(
        &inputs,
        ParallelConfig {
            threads: 1,
            min_items_for_parallel: 64,
        },
        |i, &v| (v ^ (i as u64)).wrapping_mul(0x9E37_79B9_7F4A_7C15),
    );
    let multi = map_indexed_deterministic(
        &inputs,
        ParallelConfig {
            threads: 8,
            min_items_for_parallel: 64,
        },
        |i, &v| (v ^ (i as u64)).wrapping_mul(0x9E37_79B9_7F4A_7C15),
    );
    assert_eq!(single, multi);
}
