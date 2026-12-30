//! CHROMA — Computational Materials & Physical Acoustic Coupling.
//!
//! Synthesizes 11 seamless procedural PBR materials (`Wood`, `AncientStone`,
//! `Bark`, `Moss`, `EnchantedMetal`, `Crystal`, `Fabric`, `Water`,
//! `FungalTissue`, `Volcanic`, `CorruptedMatter`), includes a deterministic
//! 2D Gray-Scott reaction-diffusion solver, maps cleanly to EIDOLITH's
//! `CosmoMatter` & `Lumen::MaterialAppearance`, and attaches physically
//! informed resonant modal properties for `SONORA`.

use crate::math::{
    clamp, domain_warp2_tiled, fbm2_tiled, lerp, ridged_fbm2_tiled, smoothstep, worley2_tiled,
    SeedRng, TAU,
};
use eidolith::lumen_atmosphere::MaterialAppearance;
use eidolith::worldforge::cosmogenesis::materials::CosmoMatter;

/// Eleven flagship Prometheus materials.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
#[repr(u8)]
pub enum MaterialId {
    Wood = 1,
    AncientStone = 2,
    Bark = 3,
    Moss = 4,
    EnchantedMetal = 5,
    Crystal = 6,
    Fabric = 7,
    Water = 8,
    FungalTissue = 9,
    Volcanic = 10,
    CorruptedMatter = 11,
}

impl MaterialId {
    pub const ALL: [Self; 11] = [
        Self::Wood,
        Self::AncientStone,
        Self::Bark,
        Self::Moss,
        Self::EnchantedMetal,
        Self::Crystal,
        Self::Fabric,
        Self::Water,
        Self::FungalTissue,
        Self::Volcanic,
        Self::CorruptedMatter,
    ];

    pub const fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Wood,
            2 => Self::AncientStone,
            3 => Self::Bark,
            4 => Self::Moss,
            5 => Self::EnchantedMetal,
            6 => Self::Crystal,
            7 => Self::Fabric,
            8 => Self::Water,
            9 => Self::FungalTissue,
            10 => Self::Volcanic,
            11 => Self::CorruptedMatter,
            _ => Self::AncientStone,
        }
    }

    pub const fn name(self) -> &'static str {
        match self {
            Self::Wood => "WOOD",
            Self::AncientStone => "ANCIENT STONE",
            Self::Bark => "BARK",
            Self::Moss => "MOSS",
            Self::EnchantedMetal => "ENCHANTED METAL",
            Self::Crystal => "CRYSTAL",
            Self::Fabric => "FABRIC",
            Self::Water => "WATER",
            Self::FungalTissue => "FUNGAL TISSUE",
            Self::Volcanic => "VOLCANIC",
            Self::CorruptedMatter => "CORRUPTED MATTER",
        }
    }

    /// Map EIDOLITH's `CosmoMatter` into the closest CHROMA material family.
    pub const fn from_cosmo_matter(m: CosmoMatter) -> Self {
        match m {
            CosmoMatter::Timber | CosmoMatter::CharredWood => Self::Wood,
            CosmoMatter::Peat | CosmoMatter::Topsoil => Self::Moss,
            CosmoMatter::Water | CosmoMatter::Ice => Self::Water,
            CosmoMatter::CrystalHost | CosmoMatter::Aetherstone => Self::Crystal,
            CosmoMatter::Lava | CosmoMatter::Obsidian | CosmoMatter::Basalt | CosmoMatter::Ash => {
                Self::Volcanic
            }
            CosmoMatter::Corrosive => Self::CorruptedMatter,
            CosmoMatter::OreVein => Self::EnchantedMetal,
            CosmoMatter::Resin | CosmoMatter::Reef => Self::FungalTissue,
            _ => Self::AncientStone,
        }
    }
}

/// Physical PBR material sample at a point `(u, v)`.
#[derive(Clone, Copy, Debug)]
pub struct MaterialSample {
    pub albedo: [f32; 3],
    pub normal: [f32; 3],
    pub height: f32,
    pub roughness: f32,
    pub metallic: f32,
    pub emission: [f32; 3],
}

impl MaterialSample {
    /// Convert representative sample into EIDOLITH `Lumen::MaterialAppearance`.
    pub fn to_material_appearance(self, water_caustic: bool) -> MaterialAppearance {
        let to_u8 = |v: f32| (clamp(v, 0.0, 1.0) * 255.0).round() as u8;
        MaterialAppearance {
            albedo: [to_u8(self.albedo[0]), to_u8(self.albedo[1]), to_u8(self.albedo[2])],
            roughness: to_u8(self.roughness),
            reflectivity: to_u8((1.0 - self.roughness) * 0.8 + self.metallic * 0.2),
            emission: [to_u8(self.emission[0]), to_u8(self.emission[1]), to_u8(self.emission[2])],
            transmittance: if water_caustic { 200 } else { 0 },
            water_caustic,
        }
    }
}

/// Five-mode resonant physical acoustics descriptor coupled to each material.
#[derive(Clone, Copy, Debug)]
pub struct AcousticMaterialProps {
    pub mode_freqs_hz: [f32; 5],
    pub mode_amps: [f32; 5],
    pub mode_decays_s: [f32; 5],
    pub brightness: f32,
    pub noise_ratio: f32,
}

impl MaterialId {
    /// Physically inspired resonant modes giving each material an unmistakable voice.
    pub const fn acoustic_props(self) -> AcousticMaterialProps {
        match self {
            Self::Wood => AcousticMaterialProps {
                mode_freqs_hz: [185.0, 312.0, 496.0, 742.0, 1080.0],
                mode_amps: [1.0, 0.72, 0.45, 0.25, 0.14],
                mode_decays_s: [0.16, 0.12, 0.08, 0.06, 0.04],
                brightness: 0.42,
                noise_ratio: 0.30,
            },
            Self::AncientStone => AcousticMaterialProps {
                mode_freqs_hz: [128.0, 265.0, 418.0, 690.0, 1190.0],
                mode_amps: [0.95, 0.70, 0.48, 0.30, 0.18],
                mode_decays_s: [0.14, 0.11, 0.09, 0.07, 0.05],
                brightness: 0.55,
                noise_ratio: 0.42,
            },
            Self::Bark => AcousticMaterialProps {
                mode_freqs_hz: [142.0, 228.0, 380.0, 610.0, 920.0],
                mode_amps: [0.85, 0.55, 0.35, 0.18, 0.10],
                mode_decays_s: [0.09, 0.07, 0.05, 0.04, 0.03],
                brightness: 0.28,
                noise_ratio: 0.58,
            },
            Self::Moss => AcousticMaterialProps {
                mode_freqs_hz: [92.0, 168.0, 285.0, 440.0, 680.0],
                mode_amps: [0.75, 0.38, 0.20, 0.10, 0.05],
                mode_decays_s: [0.08, 0.06, 0.04, 0.03, 0.02],
                brightness: 0.18,
                noise_ratio: 0.72,
            },
            Self::EnchantedMetal => AcousticMaterialProps {
                mode_freqs_hz: [330.0, 661.5, 998.0, 1482.0, 2112.0],
                mode_amps: [1.0, 0.85, 0.65, 0.48, 0.32],
                mode_decays_s: [1.15, 0.92, 0.74, 0.52, 0.38],
                brightness: 0.92,
                noise_ratio: 0.10,
            },
            Self::Crystal => AcousticMaterialProps {
                mode_freqs_hz: [587.3, 1176.0, 1764.0, 2489.0, 3520.0],
                mode_amps: [1.0, 0.80, 0.60, 0.45, 0.30],
                mode_decays_s: [1.35, 1.05, 0.85, 0.60, 0.42],
                brightness: 0.96,
                noise_ratio: 0.08,
            },
            Self::Fabric => AcousticMaterialProps {
                mode_freqs_hz: [110.0, 205.0, 340.0, 520.0, 820.0],
                mode_amps: [0.55, 0.30, 0.18, 0.10, 0.05],
                mode_decays_s: [0.06, 0.04, 0.03, 0.02, 0.02],
                brightness: 0.22,
                noise_ratio: 0.82,
            },
            Self::Water => AcousticMaterialProps {
                mode_freqs_hz: [420.0, 640.0, 880.0, 1240.0, 1680.0],
                mode_amps: [0.85, 0.65, 0.40, 0.24, 0.14],
                mode_decays_s: [0.18, 0.14, 0.10, 0.08, 0.05],
                brightness: 0.62,
                noise_ratio: 0.48,
            },
            Self::FungalTissue => AcousticMaterialProps {
                mode_freqs_hz: [135.0, 242.0, 395.0, 615.0, 890.0],
                mode_amps: [0.95, 0.62, 0.34, 0.18, 0.09],
                mode_decays_s: [0.15, 0.11, 0.07, 0.05, 0.03],
                brightness: 0.30,
                noise_ratio: 0.44,
            },
            Self::Volcanic => AcousticMaterialProps {
                mode_freqs_hz: [98.0, 196.0, 344.0, 622.0, 1108.0],
                mode_amps: [1.0, 0.78, 0.56, 0.36, 0.22],
                mode_decays_s: [0.22, 0.17, 0.13, 0.09, 0.06],
                brightness: 0.60,
                noise_ratio: 0.52,
            },
            Self::CorruptedMatter => AcousticMaterialProps {
                mode_freqs_hz: [148.0, 211.0, 319.0, 541.0, 913.0],
                mode_amps: [0.95, 0.80, 0.62, 0.42, 0.26],
                mode_decays_s: [0.45, 0.38, 0.29, 0.20, 0.14],
                brightness: 0.70,
                noise_ratio: 0.36,
            },
        }
    }
}

/// Deterministic toroidal 2D Gray-Scott reaction-diffusion field for organic
/// spots, fungal dermis, and corrupted mycelial tendrils.
#[derive(Clone, Debug)]
pub struct GrayScottField {
    pub width: usize,
    pub height: usize,
    pub v: Vec<f32>,
}

impl GrayScottField {
    pub fn simulate(
        width: usize,
        height: usize,
        feed: f32,
        kill: f32,
        steps: usize,
        seed: u64,
    ) -> Self {
        let w = width.max(8);
        let h = height.max(8);
        let len = w * h;
        let mut u = vec![1.0f32; len];
        let mut v = vec![0.0f32; len];
        let mut nu = vec![1.0f32; len];
        let mut nv = vec![0.0f32; len];

        let mut rng = SeedRng::new(seed);
        // Seed deterministic organic nucleation clusters
        for _ in 0..18 {
            let cx = (rng.next_u64() as usize) % w;
            let cy = (rng.next_u64() as usize) % h;
            let rad = 2usize + ((rng.next_u64() as usize) % 3);
            for dy in 0..=(rad * 2) {
                let y = (cy + dy + h - rad) % h;
                for dx in 0..=(rad * 2) {
                    let x = (cx + dx + w - rad) % w;
                    let idx = y * w + x;
                    u[idx] = 0.50;
                    v[idx] = 0.25 + rng.next_f32() * 0.08;
                }
            }
        }

        const DU: f32 = 0.16;
        const DV: f32 = 0.08;
        const DT: f32 = 1.0;

        for _ in 0..steps {
            for y in 0..h {
                let ym = (y + h - 1) % h;
                let yp = (y + 1) % h;
                for x in 0..w {
                    let xm = (x + w - 1) % w;
                    let xp = (x + 1) % w;
                    let i = y * w + x;

                    let cu = u[i];
                    let cv = v[i];

                    let lap_u = -cu
                        + 0.20 * (u[y * w + xm] + u[y * w + xp] + u[ym * w + x] + u[yp * w + x])
                        + 0.05
                            * (u[ym * w + xm]
                                + u[ym * w + xp]
                                + u[yp * w + xm]
                                + u[yp * w + xp]);
                    let lap_v = -cv
                        + 0.20 * (v[y * w + xm] + v[y * w + xp] + v[ym * w + x] + v[yp * w + x])
                        + 0.05
                            * (v[ym * w + xm]
                                + v[ym * w + xp]
                                + v[yp * w + xm]
                                + v[yp * w + xp]);

                    let uvv = cu * cv * cv;
                    nu[i] = clamp(cu + (DU * lap_u - uvv + feed * (1.0 - cu)) * DT, 0.0, 1.0);
                    nv[i] = clamp(cv + (DV * lap_v + uvv - (feed + kill) * cv) * DT, 0.0, 1.0);
                }
            }
            std::mem::swap(&mut u, &mut nu);
            std::mem::swap(&mut v, &mut nv);
        }

        Self { width: w, height: h, v }
    }

    pub fn sample_tiled(&self, u: f32, v: f32) -> f32 {
        let fx = u.rem_euclid(1.0) * self.width as f32;
        let fy = v.rem_euclid(1.0) * self.height as f32;
        let x0 = (fx.floor() as usize) % self.width;
        let y0 = (fy.floor() as usize) % self.height;
        let x1 = (x0 + 1) % self.width;
        let y1 = (y0 + 1) % self.height;
        let tx = fx - fx.floor();
        let ty = fy - fy.floor();
        let a = self.v[y0 * self.width + x0];
        let b = self.v[y0 * self.width + x1];
        let c = self.v[y1 * self.width + x0];
        let d = self.v[y1 * self.width + x1];
        lerp(lerp(a, b, tx), lerp(c, d, tx), ty)
    }
}

fn lerp3(a: [f32; 3], b: [f32; 3], t: f32) -> [f32; 3] {
    [lerp(a[0], b[0], t), lerp(a[1], b[1], t), lerp(a[2], b[2], t)]
}

/// Evaluate height + PBR attributes for one seamless UV point on `mat`.
pub fn eval_material_uv(
    mat: MaterialId,
    u: f32,
    v: f32,
    seed: u64,
    rd_fungal: Option<&GrayScottField>,
    rd_corrupt: Option<&GrayScottField>,
) -> MaterialSample {
    let uu = u.rem_euclid(1.0);
    let vv = v.rem_euclid(1.0);
    match mat {
        MaterialId::Wood => {
            let (wx, wy) = domain_warp2_tiled(uu * 4.0, vv * 4.0, 4, 0.35, seed);
            let rings = ((wx * TAU * 1.4 + fbm2_tiled(wx, wy, 4, 3, seed ^ 11) * 4.2).sin() * 0.5 + 0.5)
                .powf(0.85);
            let grain = fbm2_tiled(uu * 4.0, vv * 24.0, 4, 3, seed ^ 29) * 0.5 + 0.5;
            let plank = smoothstep(0.0, 0.04, (vv * 4.0).fract())
                * smoothstep(0.0, 0.04, 1.0 - (vv * 4.0).fract());
            let h = clamp((rings * 0.55 + grain * 0.45) * (0.35 + 0.65 * plank), 0.0, 1.0);
            let c = lerp3([0.23, 0.13, 0.08], [0.56, 0.36, 0.21], h);
            MaterialSample {
                albedo: [c[0] * (0.55 + 0.45 * plank), c[1] * (0.55 + 0.45 * plank), c[2] * (0.55 + 0.45 * plank)],
                normal: [0.0, 0.0, 1.0],
                height: h,
                roughness: lerp(0.86, 0.56, h),
                metallic: 0.0,
                emission: [0.0, 0.0, 0.0],
            }
        }
        MaterialId::AncientStone => {
            let (wx, wy) = domain_warp2_tiled(uu * 4.0, vv * 4.0, 4, 0.28, seed);
            let (_f1, edge, cid) = worley2_tiled(wx, wy, 4, seed ^ 71);
            let crack = smoothstep(0.04, 0.15, edge);
            let grit = fbm2_tiled(uu * 8.0, vv * 8.0, 8, 4, seed ^ 99) * 0.5 + 0.5;
            let moss_hint = smoothstep(0.58, 0.80, fbm2_tiled(uu * 4.0, vv * 4.0, 4, 3, seed ^ 211))
                * (1.0 - crack * 0.6);
            let h = clamp((0.25 + 0.55 * grit + 0.20 * cid) * (0.28 + 0.72 * crack), 0.0, 1.0);
            let base = lerp3([0.20, 0.22, 0.27], [0.52, 0.54, 0.58], h);
            let albedo = lerp3(base, [0.22, 0.42, 0.25], moss_hint * 0.65);
            MaterialSample {
                albedo,
                normal: [0.0, 0.0, 1.0],
                height: h,
                roughness: lerp(0.92, 0.68, grit),
                metallic: 0.0,
                emission: [0.0, 0.0, 0.0],
            }
        }
        MaterialId::Bark => {
            let (wx, wy) = domain_warp2_tiled(uu * 6.0, vv * 3.0, 6, 0.42, seed);
            let ridge = ridged_fbm2_tiled(wx * 1.4, wy * 0.8, 6, 4, seed ^ 131);
            let fleck = smoothstep(0.62, 0.82, fbm2_tiled(uu * 8.0, vv * 8.0, 8, 3, seed ^ 151));
            let h = clamp(ridge * 0.92 + fleck * 0.08, 0.0, 1.0);
            let bark = lerp3([0.14, 0.09, 0.07], [0.40, 0.27, 0.19], h);
            let albedo = lerp3(bark, [0.36, 0.45, 0.28], fleck * 0.45);
            MaterialSample {
                albedo,
                normal: [0.0, 0.0, 1.0],
                height: h,
                roughness: lerp(0.95, 0.78, h),
                metallic: 0.0,
                emission: [0.0, 0.0, 0.0],
            }
        }
        MaterialId::Moss => {
            let (f1, _e, cid) = worley2_tiled(uu * 8.0, vv * 8.0, 8, seed ^ 301);
            let tuft = clamp(1.0 - f1 * 1.15, 0.0, 1.0);
            let broad = fbm2_tiled(uu * 4.0, vv * 4.0, 4, 4, seed ^ 317) * 0.5 + 0.5;
            let h = clamp(tuft * 0.58 + broad * 0.42, 0.0, 1.0);
            let albedo = lerp3(
                [0.09, 0.21, 0.11],
                lerp3([0.24, 0.52, 0.22], [0.48, 0.72, 0.29], cid),
                h,
            );
            MaterialSample {
                albedo,
                normal: [0.0, 0.0, 1.0],
                height: h,
                roughness: lerp(0.95, 0.78, broad),
                metallic: 0.0,
                emission: [0.0, 0.0, 0.0],
            }
        }
        MaterialId::EnchantedMetal => {
            let brushed = fbm2_tiled(uu * 4.0, vv * 16.0, 4, 3, seed ^ 401) * 0.5 + 0.5;
            let (wx, wy) = domain_warp2_tiled(uu * 4.0, vv * 4.0, 4, 0.3, seed ^ 419);
            let (_f1, edge, _cid) = worley2_tiled(wx, wy, 4, seed ^ 433);
            let rune = 1.0 - smoothstep(0.02, 0.08, edge);
            let h = clamp(0.45 + brushed * 0.35 + rune * 0.20, 0.0, 1.0);
            let metal = lerp3([0.22, 0.28, 0.40], [0.64, 0.78, 0.90], brushed);
            let albedo = lerp3(metal, [0.35, 0.96, 1.0], rune * 0.85);
            MaterialSample {
                albedo,
                normal: [0.0, 0.0, 1.0],
                height: h,
                roughness: lerp(0.38, 0.14, brushed),
                metallic: lerp(0.94, 0.35, rune),
                emission: [rune * 0.20, rune * 0.78, rune * 0.95],
            }
        }
        MaterialId::Crystal => {
            let (f1, edge, cid) = worley2_tiled(uu * 5.0, vv * 5.0, 5, seed ^ 503);
            let facet_ridge = 1.0 - smoothstep(0.0, 0.14, edge);
            let sheen = fbm2_tiled(uu * 6.0, vv * 6.0, 6, 3, seed ^ 521) * 0.5 + 0.5;
            let h = clamp(1.0 - f1 * 0.85 + facet_ridge * 0.20, 0.0, 1.0);
            let col = lerp3([0.14, 0.48, 0.78], [0.58, 0.96, 1.0], cid * 0.65 + sheen * 0.35);
            let glow = 0.22 + facet_ridge * 0.65;
            MaterialSample {
                albedo: lerp3(col, [0.92, 1.0, 1.0], facet_ridge * 0.7),
                normal: [0.0, 0.0, 1.0],
                height: h,
                roughness: lerp(0.18, 0.05, facet_ridge),
                metallic: 0.15,
                emission: [col[0] * glow * 0.55, col[1] * glow * 0.88, col[2] * glow],
            }
        }
        MaterialId::Fabric => {
            let weft = (uu * 16.0 * TAU).sin() * 0.5 + 0.5;
            let warp = (vv * 16.0 * TAU).sin() * 0.5 + 0.5;
            let checker = ((uu * 16.0).floor() as i32 + (vv * 16.0).floor() as i32) & 1;
            let weave = if checker == 0 { weft * 0.7 + warp * 0.3 } else { warp * 0.7 + weft * 0.3 };
            let dye = fbm2_tiled(uu * 4.0, vv * 4.0, 4, 3, seed ^ 607) * 0.5 + 0.5;
            let h = clamp(weave * 0.75 + dye * 0.25, 0.0, 1.0);
            let base = lerp3([0.34, 0.16, 0.26], [0.70, 0.38, 0.44], h);
            MaterialSample {
                albedo: base,
                normal: [0.0, 0.0, 1.0],
                height: h,
                roughness: lerp(0.96, 0.80, dye),
                metallic: 0.0,
                emission: [0.0, 0.0, 0.0],
            }
        }
        MaterialId::Water => {
            let (wx, wy) = domain_warp2_tiled(uu * 4.0, vv * 4.0, 4, 0.35, seed ^ 701);
            let (f1, edge, _cid) = worley2_tiled(wx, wy, 4, seed ^ 719);
            let caustic = (1.0 - smoothstep(0.0, 0.24, edge)).powf(1.5);
            let ripple = fbm2_tiled(uu * 6.0, vv * 6.0, 6, 3, seed ^ 733) * 0.5 + 0.5;
            let h = clamp(0.5 + ripple * 0.25 + (1.0 - f1) * 0.25, 0.0, 1.0);
            let albedo = lerp3([0.06, 0.22, 0.40], [0.34, 0.84, 0.94], caustic * 0.75 + ripple * 0.25);
            MaterialSample {
                albedo,
                normal: [0.0, 0.0, 1.0],
                height: h,
                roughness: 0.08,
                metallic: 0.0,
                emission: [caustic * 0.08, caustic * 0.28, caustic * 0.35],
            }
        }
        MaterialId::FungalTissue => {
            let rd = rd_fungal
                .map(|f| f.sample_tiled(uu, vv))
                .unwrap_or_else(|| {
                    let (f1, _, _) = worley2_tiled(uu * 6.0, vv * 6.0, 6, seed ^ 811);
                    smoothstep(0.32, 0.14, f1)
                });
            let organic = fbm2_tiled(uu * 5.0, vv * 5.0, 5, 3, seed ^ 821) * 0.5 + 0.5;
            let spot = smoothstep(0.14, 0.36, rd + organic * 0.08);
            let gill = ((uu * 14.0 * TAU).sin() * 0.5 + 0.5) * 0.38;
            let h = clamp(0.28 + organic * 0.34 + spot * 0.38, 0.0, 1.0);
            let cap_col = lerp3([0.22, 0.11, 0.36], [0.50, 0.28, 0.68], organic + gill * 0.3);
            let glow_col = [0.28, 0.98, 0.90];
            let albedo = lerp3(cap_col, glow_col, spot);
            MaterialSample {
                albedo,
                normal: [0.0, 0.0, 1.0],
                height: h,
                roughness: lerp(0.76, 0.36, spot),
                metallic: 0.0,
                emission: [glow_col[0] * spot * 0.72, glow_col[1] * spot * 0.98, glow_col[2] * spot],
            }
        }
        MaterialId::Volcanic => {
            let (wx, wy) = domain_warp2_tiled(uu * 5.0, vv * 5.0, 5, 0.25, seed ^ 907);
            let (_f1, edge, cid) = worley2_tiled(wx, wy, 5, seed ^ 919);
            let magma = 1.0 - smoothstep(0.02, 0.12, edge);
            let grain = fbm2_tiled(uu * 8.0, vv * 8.0, 8, 3, seed ^ 941) * 0.5 + 0.5;
            let h = clamp((0.35 + 0.45 * grain + 0.20 * cid) * (1.0 - magma * 0.65), 0.0, 1.0);
            let rock = lerp3([0.10, 0.09, 0.11], [0.28, 0.25, 0.27], grain);
            let fire = lerp3([0.92, 0.24, 0.04], [1.0, 0.86, 0.25], magma);
            let albedo = lerp3(rock, fire, magma);
            MaterialSample {
                albedo,
                normal: [0.0, 0.0, 1.0],
                height: h,
                roughness: lerp(0.90, 0.35, magma),
                metallic: 0.0,
                emission: [fire[0] * magma * 1.1, fire[1] * magma * 0.72, fire[2] * magma * 0.25],
            }
        }
        MaterialId::CorruptedMatter => {
            let (wx, wy) = domain_warp2_tiled(uu * 5.0, vv * 5.0, 5, 0.62, seed ^ 1013);
            let ridge = ridged_fbm2_tiled(wx, wy, 5, 4, seed ^ 1031);
            let rd = rd_corrupt.map(|f| f.sample_tiled(uu, vv)).unwrap_or(0.0);
            let tendril = smoothstep(0.46, 0.78, ridge * 0.78 + rd * 0.75);
            let haze = fbm2_tiled(uu * 6.0, vv * 6.0, 6, 3, seed ^ 1051) * 0.5 + 0.5;
            let h = clamp(0.18 + haze * 0.30 + tendril * 0.52, 0.0, 1.0);
            let void = lerp3([0.07, 0.03, 0.12], [0.24, 0.09, 0.34], haze);
            let glow = lerp3([0.74, 0.18, 0.98], [1.0, 0.34, 0.76], tendril);
            let albedo = lerp3(void, glow, tendril * 0.95);
            MaterialSample {
                albedo,
                normal: [0.0, 0.0, 1.0],
                height: h,
                roughness: lerp(0.86, 0.24, tendril),
                metallic: 0.12,
                emission: [glow[0] * tendril * 0.92, glow[1] * tendril * 0.38, glow[2] * tendril],
            }
        }
    }
}

/// Seamless tileable synthesized texture set (albedo, tangent normal, height, roughness, emission).
#[derive(Clone, Debug)]
pub struct MaterialTileSet {
    pub size: usize,
    pub samples: Vec<MaterialSample>,
}

/// Synthesize a seamless `size x size` material tile set with derived finite-difference normals.
pub fn synthesize_material_tiles(mat: MaterialId, seed: u64, size: usize) -> MaterialTileSet {
    let n = size.max(8);
    let rd_fungal = if mat == MaterialId::FungalTissue {
        Some(GrayScottField::simulate(48, 48, 0.036, 0.062, 220, seed ^ 0xF096))
    } else {
        None
    };
    let rd_corrupt = if mat == MaterialId::CorruptedMatter {
        Some(GrayScottField::simulate(48, 48, 0.026, 0.059, 260, seed ^ 0xC099))
    } else {
        None
    };

    let mut samples = Vec::with_capacity(n * n);
    for y in 0..n {
        let v = y as f32 / n as f32;
        for x in 0..n {
            let u = x as f32 / n as f32;
            samples.push(eval_material_uv(
                mat,
                u,
                v,
                seed,
                rd_fungal.as_ref(),
                rd_corrupt.as_ref(),
            ));
        }
    }

    // Derive tangent-space normal map seamlessly across periodic tile edges
    let strength = match mat {
        MaterialId::Water => 1.8,
        MaterialId::Fabric => 2.2,
        MaterialId::Crystal | MaterialId::AncientStone | MaterialId::Volcanic => 4.2,
        _ => 3.2,
    };
    let mut normals = Vec::with_capacity(n * n);
    for y in 0..n {
        let ym = (y + n - 1) % n;
        let yp = (y + 1) % n;
        for x in 0..n {
            let xm = (x + n - 1) % n;
            let xp = (x + 1) % n;
            let hx = samples[y * n + xp].height - samples[y * n + xm].height;
            let hy = samples[yp * n + x].height - samples[ym * n + x].height;
            let nx = -hx * strength;
            let ny = -hy * strength;
            let nz = 1.0f32;
            let inv = 1.0 / (nx * nx + ny * ny + nz * nz).sqrt();
            normals.push([nx * inv, ny * inv, nz * inv]);
        }
    }
    for (s, norm) in samples.iter_mut().zip(normals) {
        s.normal = norm;
    }

    MaterialTileSet { size: n, samples }
}
