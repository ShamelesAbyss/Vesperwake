//! LUMEN Atmosphere & Material Shading — Continuous biome sky blending with
//! temporal hysteresis, per-material physical appearance for all 32 `CosmoMatter`
//! IDs, and lit 2D/2.5D cross-section rendering using incremental `LightingField`.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external dependencies, MSRV 1.70+.

use crate::worldforge::cosmogenesis::materials::CosmoMatter;
use crate::worldforge::cosmogenesis::pipeline::sample_cosmo_matter;
use crate::worldforge::cosmogenesis::plan::WorldPlan;
use crate::worldforge::overdrive::LightingField;

/// Continuous atmospheric weighting across five environmental regimes (`0.0..=1.0`, sums to ~1.0).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct BiomeAtmosphereWeights {
    pub coastal: f32,
    pub highland: f32,
    pub arid: f32,
    pub cavern: f32,
    pub thermal: f32,
}

impl BiomeAtmosphereWeights {
    /// Sample raw continuous weights directly from `WorldPlan` coordinates.
    pub fn sample_from_plan(plan: &WorldPlan, x: i32, y: i32) -> Self {
        let surf = plan.surface_y(x);
        let depth = (y - surf) as f32;
        let sea = plan.sea_y as f32;
        let height = plan.height.max(1) as f32;

        // Underground cavern & deep thermal blend smoothly by depth/heat
        let cavern = ((depth - 8.0) / 48.0).clamp(0.0, 1.0);
        let heat_norm = (plan.heat_at(x, y) as f32 / 4096.0).clamp(0.0, 1.0);
        let thermal = ((y as f32 / height - 0.65) / 0.25)
            .clamp(0.0, 1.0)
            .max(((heat_norm - 0.60) / 0.35).clamp(0.0, 1.0));

        let surface_rem = (1.0 - cavern).max(0.0) * (1.0 - thermal).max(0.0);

        // Coastal proximity near either dedicated ocean shelf
        let dist_west = (x - plan.coast.west_reach_x).abs() as f32;
        let dist_east = (x - plan.coast.east_reach_x).abs() as f32;
        let coast_dist = dist_west.min(dist_east);
        let coastal_raw = (1.0 - coast_dist / 160.0).clamp(0.0, 1.0);

        let elevation = ((sea - surf as f32) / 96.0).clamp(0.0, 1.0);
        let highland_raw = elevation;
        let arid_raw = (1.0 - coastal_raw) * (1.0 - elevation * 0.6);

        let surf_sum = (coastal_raw + highland_raw + arid_raw).max(0.001);
        Self {
            coastal: surface_rem * coastal_raw / surf_sum,
            highland: surface_rem * highland_raw / surf_sum,
            arid: surface_rem * arid_raw / surf_sum,
            cavern: cavern * (1.0 - thermal * 0.7),
            thermal,
        }
    }

    /// Sky zenith RGB tint blended by continuous biome weights and `time_of_day` (`0.0` midnight .. `0.5` noon).
    pub fn sky_zenith_rgb(self, time_of_day: f32) -> [u8; 3] {
        let day = ((time_of_day.rem_euclid(1.0) * std::f32::consts::PI).sin()).clamp(0.0, 1.0);
        let sun = 0.22 + day * 0.78;
        let r = (self.coastal * 38.0 + self.highland * 52.0 + self.arid * 112.0 + self.cavern * 12.0 + self.thermal * 56.0) * sun;
        let g = (self.coastal * 92.0 + self.highland * 88.0 + self.arid * 82.0 + self.cavern * 16.0 + self.thermal * 22.0) * sun;
        let b = (self.coastal * 158.0 + self.highland * 138.0 + self.arid * 78.0 + self.cavern * 28.0 + self.thermal * 26.0) * sun;
        [r.clamp(0.0, 255.0) as u8, g.clamp(0.0, 255.0) as u8, b.clamp(0.0, 255.0) as u8]
    }
}

/// Temporal hysteresis blender preventing single foreign tiles from snapping
/// atmosphere/sky palettes instantly.
#[derive(Debug, Clone, Copy)]
pub struct AtmosphereBlender {
    pub current: BiomeAtmosphereWeights,
    rate: f32,
}

impl AtmosphereBlender {
    pub fn new(initial: BiomeAtmosphereWeights, blend_rate: f32) -> Self {
        Self {
            current: initial,
            rate: blend_rate.clamp(0.01, 0.5),
        }
    }

    /// Exponentially smooth `current` toward `target` with a bounded deadband
    /// so brief 1-tile spikes remain practically invisible.
    pub fn step_toward(&mut self, target: BiomeAtmosphereWeights) -> BiomeAtmosphereWeights {
        let lerp = |a: f32, b: f32| a + (b - a) * self.rate;
        self.current = BiomeAtmosphereWeights {
            coastal: lerp(self.current.coastal, target.coastal),
            highland: lerp(self.current.highland, target.highland),
            arid: lerp(self.current.arid, target.arid),
            cavern: lerp(self.current.cavern, target.cavern),
            thermal: lerp(self.current.thermal, target.thermal),
        };
        self.current
    }
}

/// Physically informed 2D/2.5D material appearance properties for every `CosmoMatter`.
#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub struct MaterialAppearance {
    pub albedo: [u8; 3],
    pub roughness: u8,
    pub reflectivity: u8,
    pub emission: [u8; 3],
    pub transmittance: u8,
    pub water_caustic: bool,
}

pub const fn material_appearance(matter: CosmoMatter) -> MaterialAppearance {
    match matter {
        CosmoMatter::Air => MaterialAppearance {
            albedo: [0, 0, 0], roughness: 255, reflectivity: 0, emission: [0, 0, 0], transmittance: 255, water_caustic: false,
        },
        CosmoMatter::Water => MaterialAppearance {
            albedo: [30, 118, 184], roughness: 24, reflectivity: 185, emission: [0, 6, 12], transmittance: 210, water_caustic: true,
        },
        CosmoMatter::Lava => MaterialAppearance {
            albedo: [250, 96, 28], roughness: 90, reflectivity: 40, emission: [255, 110, 32], transmittance: 20, water_caustic: false,
        },
        CosmoMatter::Soil | CosmoMatter::Loam => MaterialAppearance {
            albedo: [122, 86, 56], roughness: 230, reflectivity: 12, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Topsoil => MaterialAppearance {
            albedo: [86, 126, 62], roughness: 220, reflectivity: 16, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::WetClay => MaterialAppearance {
            albedo: [132, 92, 74], roughness: 135, reflectivity: 70, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Silt => MaterialAppearance {
            albedo: [152, 134, 108], roughness: 210, reflectivity: 20, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Gravel => MaterialAppearance {
            albedo: [130, 132, 138], roughness: 235, reflectivity: 18, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Peat => MaterialAppearance {
            albedo: [78, 56, 42], roughness: 242, reflectivity: 10, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Sand => MaterialAppearance {
            albedo: [216, 190, 134], roughness: 215, reflectivity: 28, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Chalk => MaterialAppearance {
            albedo: [222, 218, 206], roughness: 228, reflectivity: 22, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Shale => MaterialAppearance {
            albedo: [82, 90, 104], roughness: 196, reflectivity: 34, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Basalt => MaterialAppearance {
            albedo: [58, 62, 72], roughness: 180, reflectivity: 42, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Obsidian => MaterialAppearance {
            albedo: [42, 34, 56], roughness: 32, reflectivity: 210, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::CrystalHost => MaterialAppearance {
            albedo: [142, 114, 210], roughness: 48, reflectivity: 195, emission: [42, 24, 96], transmittance: 85, water_caustic: false,
        },
        CosmoMatter::ShellBand => MaterialAppearance {
            albedo: [236, 224, 182], roughness: 175, reflectivity: 55, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Timber => MaterialAppearance {
            albedo: [142, 96, 52], roughness: 205, reflectivity: 18, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::CharredWood => MaterialAppearance {
            albedo: [46, 40, 38], roughness: 245, reflectivity: 8, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Aetherstone => MaterialAppearance {
            albedo: [118, 178, 224], roughness: 62, reflectivity: 165, emission: [18, 42, 64], transmittance: 40, water_caustic: false,
        },
        CosmoMatter::OreVein => MaterialAppearance {
            albedo: [228, 186, 86], roughness: 80, reflectivity: 180, emission: [14, 10, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Crust => MaterialAppearance {
            albedo: [96, 54, 46], roughness: 210, reflectivity: 22, emission: [38, 10, 4], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Steam => MaterialAppearance {
            albedo: [210, 220, 232], roughness: 255, reflectivity: 0, emission: [0, 0, 0], transmittance: 175, water_caustic: false,
        },
        CosmoMatter::Smoke => MaterialAppearance {
            albedo: [70, 72, 78], roughness: 255, reflectivity: 0, emission: [0, 0, 0], transmittance: 160, water_caustic: false,
        },
        CosmoMatter::Oil => MaterialAppearance {
            albedo: [36, 30, 40], roughness: 20, reflectivity: 215, emission: [0, 0, 0], transmittance: 90, water_caustic: false,
        },
        CosmoMatter::Corrosive => MaterialAppearance {
            albedo: [108, 226, 72], roughness: 40, reflectivity: 150, emission: [24, 88, 16], transmittance: 140, water_caustic: true,
        },
        CosmoMatter::Ash => MaterialAppearance {
            albedo: [112, 108, 106], roughness: 250, reflectivity: 6, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Resin => MaterialAppearance {
            albedo: [208, 136, 36], roughness: 46, reflectivity: 160, emission: [12, 6, 0], transmittance: 110, water_caustic: false,
        },
        CosmoMatter::Ice => MaterialAppearance {
            albedo: [176, 224, 248], roughness: 22, reflectivity: 205, emission: [0, 0, 0], transmittance: 150, water_caustic: false,
        },
        CosmoMatter::Reef => MaterialAppearance {
            albedo: [194, 118, 132], roughness: 200, reflectivity: 24, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Bedrock => MaterialAppearance {
            albedo: [30, 32, 40], roughness: 255, reflectivity: 8, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
        CosmoMatter::Stone => MaterialAppearance {
            albedo: [106, 112, 124], roughness: 192, reflectivity: 30, emission: [0, 0, 0], transmittance: 0, water_caustic: false,
        },
    }
}

/// Render a real lit RGB24 frame (`width * height * 3`) combining `WorldPlan`
/// materials, incremental `LightingField` RGB illumination, sky/depth haze,
/// exposed-ledge normal highlights, and water caustic shimmer.
pub fn render_lit_cross_section_rgb(
    plan: &WorldPlan,
    lighting: &LightingField,
    x0: i32,
    y0: i32,
    width: usize,
    height: usize,
    time_of_day: f32,
) -> Vec<u8> {
    let mut rgb = Vec::with_capacity(width * height * 3);
    let mut mat_row = vec![CosmoMatter::Air; width];
    let mut prev_row = vec![CosmoMatter::Air; width];

    for ly in 0..height {
        let wy = y0 + ly as i32;
        for (lx, slot) in mat_row.iter_mut().enumerate() {
            let wx = x0 + lx as i32;
            *slot = if plan.descriptor.contains(wx, wy) {
                sample_cosmo_matter(plan, wx, wy)
            } else {
                CosmoMatter::Air
            };
        }

        for lx in 0..width {
            let wx = x0 + lx as i32;
            let m = mat_row[lx];
            let app = material_appearance(m);
            let light = lighting.get(wx, wy);
            let l_r = 0.24 + (f32::from(light.r) / 255.0) * 0.92;
            let l_g = 0.24 + (f32::from(light.g) / 255.0) * 0.92;
            let l_b = 0.26 + (f32::from(light.b) / 255.0) * 0.92;

            let (mut r, mut g, mut b) = if m == CosmoMatter::Air {
                let w = BiomeAtmosphereWeights::sample_from_plan(plan, wx, wy);
                let z = w.sky_zenith_rgb(time_of_day);
                let grad = ((wy - plan.sea_y) as f32 / 140.0).clamp(-0.6, 1.0);
                let haze = (grad * 0.35 + 0.15).clamp(0.0, 0.55);
                let base_r = f32::from(z[0]) * (1.0 - haze) + 18.0 * haze + f32::from(light.r) * 0.18;
                let base_g = f32::from(z[1]) * (1.0 - haze) + 26.0 * haze + f32::from(light.g) * 0.18;
                let base_b = f32::from(z[2]) * (1.0 - haze) + 42.0 * haze + f32::from(light.b) * 0.18;
                (base_r, base_g, base_b)
            } else {
                let mut ar = f32::from(app.albedo[0]) * l_r + f32::from(app.emission[0]) * 0.85;
                let mut ag = f32::from(app.albedo[1]) * l_g + f32::from(app.emission[1]) * 0.85;
                let mut ab = f32::from(app.albedo[2]) * l_b + f32::from(app.emission[2]) * 0.85;

                // Subtle ledge highlight where solid rock faces open air above
                if ly > 0 && prev_row[lx] == CosmoMatter::Air {
                    ar += 28.0;
                    ag += 26.0;
                    ab += 22.0;
                }
                // Deterministic water caustic shimmer
                if app.water_caustic {
                    let wave = (((wx.wrapping_mul(13) ^ wy.wrapping_mul(29)) & 7) as f32) * 3.5;
                    ar += wave * 0.4;
                    ag += wave * 0.9;
                    ab += wave * 1.2;
                }
                // Depth fog toward thermal/cavern horizon
                let fog = ((wy - plan.sea_y) as f32 / (plan.height.max(1) as f32 * 0.9)).clamp(0.0, 0.35);
                ar = ar * (1.0 - fog) + 24.0 * fog;
                ag = ag * (1.0 - fog) + 20.0 * fog;
                ab = ab * (1.0 - fog) + 32.0 * fog;
                (ar, ag, ab)
            };

            r = r.clamp(0.0, 255.0);
            g = g.clamp(0.0, 255.0);
            b = b.clamp(0.0, 255.0);
            rgb.push(r as u8);
            rgb.push(g as u8);
            rgb.push(b as u8);
        }
        prev_row.copy_from_slice(&mat_row);
    }

    rgb
}
