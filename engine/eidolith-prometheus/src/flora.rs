//! FLORA — Computational Botany.
//!
//! Parametric recursive L-system branch generation + Golden-Angle phyllotaxis
//! (`137.507764°`) foliage/frond/spore clusters directly coupled to EIDOLITH's
//! `EcoPatch` simulation state. Produces both a skeleton (`BotanicalSkeleton`)
//! and an exact `SdfScene` for ICONOGRAPH 3D-to-2D baking and `.obj` export.

use crate::math::{clamp, lerp, smin_poly, GOLDEN_ANGLE, SeedRng, TAU, Vec3};
use crate::morphos::{radial_rib_mod, sd_ellipsoid, sd_round_cone, SdfHit, SdfScene};
use eidolith::worldforge::overdrive::EcoPatch;

#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
pub enum TreeSpecies {
    CanopyOak,
    AlpineSpire,
    RiparianWillow,
    AbyssalMycelium,
}

impl TreeSpecies {
    pub const ALL: [Self; 4] = [
        Self::CanopyOak,
        Self::AlpineSpire,
        Self::RiparianWillow,
        Self::AbyssalMycelium,
    ];

    pub const fn name(self) -> &'static str {
        match self {
            Self::CanopyOak => "CANOPY OAK",
            Self::AlpineSpire => "ALPINE SPIRE",
            Self::RiparianWillow => "RIPARIAN WILLOW",
            Self::AbyssalMycelium => "ABYSSAL MYCELIUM",
        }
    }
}

/// Environmental parameters driving growth, phototropism, wind lean, and foliage vitality.
#[derive(Clone, Copy, Debug)]
pub struct FloraEnv {
    pub age: f32,      // 0.15 sapling .. 1.0 ancient
    pub moisture: f32, // 0..1
    pub light: f32,    // 0..1
    pub nutrients: f32,
    pub biomass: f32,
    pub wind: Vec3,
    pub sun_dir: Vec3,
    pub dormant: bool,
}

impl Default for FloraEnv {
    fn default() -> Self {
        Self {
            age: 0.72,
            moisture: 0.78,
            light: 0.85,
            nutrients: 0.75,
            biomass: 0.82,
            wind: Vec3::new(0.08, 0.0, 0.0),
            sun_dir: Vec3::new(0.35, 0.90, 0.25).normalized(),
            dormant: false,
        }
    }
}

impl FloraEnv {
    /// Couple directly to EIDOLITH's verified `overdrive::EcoPatch` state!
    pub fn from_eco_patch(patch: &EcoPatch, age: f32, wind: Vec3, sun_dir: Vec3) -> Self {
        Self {
            age: clamp(age, 0.15, 1.0),
            moisture: f32::from(patch.moisture) / 1000.0,
            light: f32::from(patch.light) / 1000.0,
            nutrients: f32::from(patch.nutrients) / 1000.0,
            biomass: f32::from(patch.biomass) / 1000.0,
            wind,
            sun_dir: sun_dir.normalized(),
            dormant: patch.dormant,
        }
    }
}

#[derive(Clone, Copy, Debug)]
pub struct BranchSeg {
    pub a: Vec3,
    pub b: Vec3,
    pub r_a: f32,
    pub r_b: f32,
    pub depth: u8,
    pub is_root: bool,
}

#[derive(Clone, Copy, Debug)]
pub struct FoliageCluster {
    pub center: Vec3,
    pub radius: Vec3,
    pub color: [f32; 3],
    pub emissive: f32,
    pub mat_id: u8,
    pub is_cap: bool,
}

/// Complete mathematically generated botanical specimen.
#[derive(Clone, Debug)]
pub struct TreeSpecimen {
    pub species: TreeSpecies,
    pub seed: u64,
    pub env: FloraEnv,
    pub branches: Vec<BranchSeg>,
    pub clusters: Vec<FoliageCluster>,
    pub bmin: Vec3,
    pub bmax: Vec3,
}

/// Generate a deterministic tree specimen from species, seed, and `FloraEnv`.
pub fn generate_tree(species: TreeSpecies, seed: u64, env: FloraEnv) -> TreeSpecimen {
    let mut rng = SeedRng::new(seed);
    let mut branches = Vec::new();
    let mut clusters = Vec::new();
    let growth = 0.45 + env.age * 0.65;
    let vitality = clamp(
        (env.moisture * 0.5 + env.light * 0.25 + env.nutrients * 0.25)
            * if env.dormant { 0.42 } else { 1.0 },
        0.15,
        1.1,
    );

    match species {
        TreeSpecies::CanopyOak => {
            // Buttress root flares
            for i in 0..5 {
                let ang = i as f32 * TAU / 5.0 + rng.signed() * 0.25;
                let dir = Vec3::new(ang.cos(), -0.32, ang.sin()).normalized();
                branches.push(BranchSeg {
                    a: Vec3::new(0.0, 0.22 * growth, 0.0),
                    b: Vec3::new(ang.cos() * 0.55 * growth, 0.0, ang.sin() * 0.55 * growth),
                    r_a: 0.16 * growth,
                    r_b: 0.06 * growth,
                    depth: 0,
                    is_root: true,
                });
                let _ = dir;
            }
            let trunk_h = 1.45 * growth;
            let trunk_top = Vec3::new(
                env.wind.x * 0.8 + env.sun_dir.x * 0.25,
                trunk_h,
                env.wind.z * 0.8 + env.sun_dir.z * 0.2,
            );
            let mid = Vec3::new(trunk_top.x * 0.35 + rng.signed() * 0.08, trunk_h * 0.52, rng.signed() * 0.08);
            branches.push(BranchSeg { a: Vec3::ZERO, b: mid, r_a: 0.24 * growth, r_b: 0.17 * growth, depth: 0, is_root: false });
            branches.push(BranchSeg { a: mid, b: trunk_top, r_a: 0.17 * growth, r_b: 0.12 * growth, depth: 0, is_root: false });

            let max_depth = if env.age < 0.35 { 1 } else if env.age < 0.65 { 2 } else { 3 };
            grow_oak_branch(
                &mut rng,
                &mut branches,
                &mut clusters,
                trunk_top,
                Vec3::new(env.wind.x * 0.5, 1.0, env.wind.z * 0.5).normalized(),
                0.85 * growth,
                0.11 * growth,
                1,
                max_depth,
                &env,
                vitality,
            );
            // Golden-angle crown density boost
            let leaf_n = (8.0 + env.age * 10.0) as usize;
            let lush = lerp(0.55, 1.0, clamp(vitality, 0.0, 1.0));
            for i in 0..leaf_n {
                let frac = (i as f32 + 0.5) / leaf_n as f32;
                let ang = i as f32 * GOLDEN_ANGLE;
                let rad = (0.35 + frac.sqrt() * 0.95) * growth;
                let cy = trunk_h + (0.65 + (1.0 - frac) * 0.85) * growth;
                let pos = Vec3::new(trunk_top.x + ang.cos() * rad, cy, trunk_top.z + ang.sin() * rad);
                let g_col = if env.dormant {
                    [0.58, 0.42, 0.22]
                } else {
                    [lerp(0.16, 0.38, 1.0 - frac), lerp(0.42, 0.72, 1.0 - frac) * lush, lerp(0.16, 0.24, frac)]
                };
                clusters.push(FoliageCluster {
                    center: pos,
                    radius: Vec3::new(0.46, 0.34, 0.46) * (0.75 + 0.35 * (1.0 - frac)) * growth * clamp(0.65 + vitality * 0.35, 0.5, 1.1),
                    color: g_col,
                    emissive: 0.0,
                    mat_id: 4,
                    is_cap: false,
                });
            }
        }
        TreeSpecies::AlpineSpire => {
            let h = 3.25 * growth;
            let lean = env.wind * 1.4;
            let top = Vec3::new(lean.x, h, lean.z);
            let steps = 4;
            let mut prev = Vec3::ZERO;
            for s in 1..=steps {
                let t = s as f32 / steps as f32;
                let next = Vec3::new(lean.x * t * t, h * t, lean.z * t * t);
                branches.push(BranchSeg {
                    a: prev,
                    b: next,
                    r_a: lerp(0.19, 0.035, (s - 1) as f32 / steps as f32) * growth,
                    r_b: lerp(0.19, 0.035, t) * growth,
                    depth: 0,
                    is_root: false,
                });
                prev = next;
            }
            // Whorled tiered boughs using golden-angle phase offsets
            let tiers = (5.0 + env.age * 5.0) as usize;
            for ti in 0..tiers {
                let t = 0.22 + 0.72 * (ti as f32 / tiers.max(1) as f32);
                let origin = Vec3::new(lean.x * t * t, h * t, lean.z * t * t);
                let bough_len = (1.18 * (1.0 - t * 0.76)) * growth;
                let count = if t > 0.75 { 4 } else { 6 };
                for bi in 0..count {
                    let ang = bi as f32 * TAU / count as f32 + ti as f32 * GOLDEN_ANGLE;
                    let tip = origin
                        + Vec3::new(ang.cos() * bough_len, -0.26 * bough_len + 0.08 * t, ang.sin() * bough_len);
                    branches.push(BranchSeg {
                        a: origin,
                        b: tip,
                        r_a: 0.06 * (1.0 - t * 0.5) * growth,
                        r_b: 0.025 * growth,
                        depth: 1,
                        is_root: false,
                    });
                    let mid_f = origin.lerp(tip, 0.65);
                    let col = if env.dormant {
                        [0.34, 0.36, 0.30]
                    } else {
                        [lerp(0.10, 0.22, t), lerp(0.32, 0.56, t), lerp(0.24, 0.36, t)]
                    };
                    clusters.push(FoliageCluster {
                        center: mid_f + Vec3::new(0.0, 0.06, 0.0),
                        radius: Vec3::new(0.38 * (1.0 - t * 0.45), 0.16, 0.38 * (1.0 - t * 0.45)) * growth,
                        color: col,
                        emissive: 0.0,
                        mat_id: 4,
                        is_cap: false,
                    });
                }
            }
            clusters.push(FoliageCluster {
                center: top + Vec3::new(0.0, 0.12 * growth, 0.0),
                radius: Vec3::new(0.20, 0.34, 0.20) * growth,
                color: if env.dormant { [0.36, 0.36, 0.32] } else { [0.24, 0.60, 0.40] },
                emissive: 0.0,
                mat_id: 4,
                is_cap: false,
            });
        }
        TreeSpecies::RiparianWillow => {
            let trunk_h = 1.65 * growth;
            let mid = Vec3::new(env.wind.x * 0.5 + 0.14 * growth, trunk_h * 0.55, 0.0);
            let crown = Vec3::new(env.wind.x * 1.1 + 0.24 * growth, trunk_h, env.wind.z * 0.8);
            branches.push(BranchSeg { a: Vec3::ZERO, b: mid, r_a: 0.22 * growth, r_b: 0.16 * growth, depth: 0, is_root: false });
            branches.push(BranchSeg { a: mid, b: crown, r_a: 0.16 * growth, r_b: 0.12 * growth, depth: 0, is_root: false });

            for i in 0..7 {
                let ang = i as f32 * GOLDEN_ANGLE;
                let spread = (0.95 + rng.next_f32() * 0.45) * growth;
                let arch_peak = crown + Vec3::new(ang.cos() * spread * 0.55, 0.58 * growth, ang.sin() * spread * 0.55);
                let arch_tip = crown + Vec3::new(ang.cos() * spread, 0.18 * growth, ang.sin() * spread);
                branches.push(BranchSeg { a: crown, b: arch_peak, r_a: 0.09 * growth, r_b: 0.055 * growth, depth: 1, is_root: false });
                branches.push(BranchSeg { a: arch_peak, b: arch_tip, r_a: 0.055 * growth, r_b: 0.03 * growth, depth: 2, is_root: false });

                // Draped weeping curtain fronds
                let drape_len = (1.15 + rng.next_f32() * 0.55) * growth * clamp(vitality, 0.45, 1.0);
                for f in 0..2 {
                    let anchor = arch_peak.lerp(arch_tip, 0.35 + f as f32 * 0.65);
                    let col = if env.dormant {
                        [0.44, 0.46, 0.26]
                    } else {
                        [lerp(0.24, 0.42, f as f32), lerp(0.56, 0.74, 1.0 - f as f32), lerp(0.26, 0.38, f as f32)]
                    };
                    clusters.push(FoliageCluster {
                        center: anchor - Vec3::new(-env.wind.x * 0.4, drape_len * 0.48, 0.0),
                        radius: Vec3::new(0.24, drape_len * 0.55, 0.24) * growth,
                        color: col,
                        emissive: 0.0,
                        mat_id: 4,
                        is_cap: false,
                    });
                }
            }
            clusters.push(FoliageCluster {
                center: crown + Vec3::new(0.0, 0.55 * growth, 0.0),
                radius: Vec3::new(0.75, 0.38, 0.75) * growth,
                color: if env.dormant { [0.46, 0.46, 0.28] } else { [0.28, 0.62, 0.34] },
                emissive: 0.0,
                mat_id: 4,
                is_cap: false,
            });
        }
        TreeSpecies::AbyssalMycelium => {
            // Iconic curved bioluminescent fungal tree with ribbed cap + secondary shelf caps
            let h = 2.65 * growth;
            let curve = (rng.signed() * 0.26 + env.wind.x * 0.9) * growth;
            let p0 = Vec3::ZERO;
            let p1 = Vec3::new(curve * 0.4, h * 0.36, rng.signed() * 0.12);
            let p2 = Vec3::new(-curve * 0.25 + env.sun_dir.x * 0.18, h * 0.72, rng.signed() * 0.12);
            let p3 = Vec3::new(env.sun_dir.x * 0.26, h, 0.0);

            // Rooted mycelial buttresses
            for i in 0..5 {
                let ang = i as f32 * TAU / 5.0 + rng.signed() * 0.2;
                branches.push(BranchSeg {
                    a: Vec3::new(0.0, 0.28 * growth, 0.0),
                    b: Vec3::new(ang.cos() * 0.58 * growth, 0.0, ang.sin() * 0.58 * growth),
                    r_a: 0.17 * growth,
                    r_b: 0.07 * growth,
                    depth: 0,
                    is_root: true,
                });
            }
            branches.push(BranchSeg { a: p0, b: p1, r_a: 0.28 * growth, r_b: 0.21 * growth, depth: 0, is_root: false });
            branches.push(BranchSeg { a: p1, b: p2, r_a: 0.21 * growth, r_b: 0.16 * growth, depth: 0, is_root: false });
            branches.push(BranchSeg { a: p2, b: p3, r_a: 0.16 * growth, r_b: 0.13 * growth, depth: 0, is_root: false });

            // Primary fluted bioluminescent cap
            let glow = if env.dormant { 0.22 } else { 0.85 * clamp(0.6 + vitality * 0.4, 0.5, 1.15) };
            let cap_r = (1.18 + rng.next_f32() * 0.22) * growth;
            clusters.push(FoliageCluster {
                center: p3 + Vec3::new(0.0, 0.18 * growth, 0.0),
                radius: Vec3::new(cap_r, 0.56 * growth, cap_r),
                color: [0.36, 0.24, 0.62],
                emissive: glow,
                mat_id: 9,
                is_cap: true,
            });
            // Glowing underside gill ring
            clusters.push(FoliageCluster {
                center: p3 - Vec3::new(0.0, 0.02 * growth, 0.0),
                radius: Vec3::new(cap_r * 0.88, 0.14 * growth, cap_r * 0.88),
                color: [0.28, 0.96, 0.88],
                emissive: glow * 1.1,
                mat_id: 6,
                is_cap: false,
            });

            // Secondary golden-angle shelf mushrooms & offshoots
            let shelves = (2.0 + env.age * 3.0) as usize;
            for i in 0..shelves {
                let t = 0.28 + 0.42 * (i as f32 / shelves.max(1) as f32);
                let ang = i as f32 * GOLDEN_ANGLE + 0.6;
                let stem_pt = p0.lerp(p2, t);
                let off = Vec3::new(ang.cos() * 0.52 * growth, 0.18 * growth, ang.sin() * 0.52 * growth);
                let tip = stem_pt + off;
                branches.push(BranchSeg {
                    a: stem_pt,
                    b: tip,
                    r_a: 0.09 * growth,
                    r_b: 0.055 * growth,
                    depth: 1,
                    is_root: false,
                });
                let sr = (0.36 + (1.0 - t) * 0.22) * growth;
                clusters.push(FoliageCluster {
                    center: tip + Vec3::new(0.0, 0.07 * growth, 0.0),
                    radius: Vec3::new(sr, sr * 0.45, sr),
                    color: if i % 2 == 0 { [0.22, 0.82, 0.86] } else { [0.56, 0.30, 0.84] },
                    emissive: glow * 0.92,
                    mat_id: 9,
                    is_cap: true,
                });
            }
        }
    }

    // Compute tight bounding box
    let mut bmin = Vec3::new(1e5, 1e5, 1e5);
    let mut bmax = Vec3::new(-1e5, -1e5, -1e5);
    for b in &branches {
        for (p, r) in [(b.a, b.r_a), (b.b, b.r_b)] {
            bmin.x = bmin.x.min(p.x - r);
            bmin.y = bmin.y.min(p.y - r);
            bmin.z = bmin.z.min(p.z - r);
            bmax.x = bmax.x.max(p.x + r);
            bmax.y = bmax.y.max(p.y + r);
            bmax.z = bmax.z.max(p.z + r);
        }
    }
    for c in &clusters {
        bmin.x = bmin.x.min(c.center.x - c.radius.x);
        bmin.y = bmin.y.min(c.center.y - c.radius.y);
        bmin.z = bmin.z.min(c.center.z - c.radius.z);
        bmax.x = bmax.x.max(c.center.x + c.radius.x);
        bmax.y = bmax.y.max(c.center.y + c.radius.y);
        bmax.z = bmax.z.max(c.center.z + c.radius.z);
    }

    TreeSpecimen { species, seed, env, branches, clusters, bmin, bmax }
}

#[allow(clippy::too_many_arguments)]
fn grow_oak_branch(
    rng: &mut SeedRng,
    branches: &mut Vec<BranchSeg>,
    clusters: &mut Vec<FoliageCluster>,
    start: Vec3,
    dir: Vec3,
    length: f32,
    radius: f32,
    depth: u8,
    max_depth: u8,
    env: &FloraEnv,
    vitality: f32,
) {
    let children = if depth == 1 { 3 } else { 2 };
    for i in 0..children {
        let az = i as f32 * GOLDEN_ANGLE + rng.signed() * 0.45;
        let spread = if depth == 1 { 0.68 } else { 0.56 };
        let branch_dir = (dir
            + Vec3::new(az.cos() * spread, 0.25 + env.sun_dir.y * 0.2, az.sin() * spread)
            + env.wind * 0.6)
            .normalized();
        let seg_len = length * rng.range(0.76, 1.05);
        let end = start + branch_dir * seg_len;
        let end_r = radius * 0.66;
        branches.push(BranchSeg {
            a: start,
            b: end,
            r_a: radius,
            r_b: end_r,
            depth,
            is_root: false,
        });
        if depth >= max_depth {
            let lush = lerp(0.55, 1.0, clamp(vitality, 0.0, 1.0));
            clusters.push(FoliageCluster {
                center: end,
                radius: Vec3::new(0.42, 0.30, 0.42) * rng.range(0.85, 1.25) * clamp(0.6 + vitality * 0.4, 0.5, 1.15),
                color: if env.dormant {
                    [0.54, 0.40, 0.20]
                } else {
                    [rng.range(0.18, 0.32), rng.range(0.46, 0.70) * lush, rng.range(0.16, 0.24)]
                },
                emissive: 0.0,
                mat_id: 4,
                is_cap: false,
            });
        } else {
            grow_oak_branch(
                rng,
                branches,
                clusters,
                end,
                branch_dir,
                seg_len * 0.78,
                end_r,
                depth + 1,
                max_depth,
                env,
                vitality,
            );
        }
    }
}

impl SdfScene for TreeSpecimen {
    fn eval(&self, p: Vec3) -> SdfHit {
        // Wood/bark skeleton with smooth organic junctions
        let mut wood_d = 1e5f32;
        for b in &self.branches {
            let d = sd_round_cone(p, b.a, b.b, b.r_a, b.r_b);
            wood_d = smin_poly(wood_d, d, 0.06);
        }
        let wood_mat = if self.species == TreeSpecies::AbyssalMycelium { 9 } else { 3 };
        let wood_tint = if self.species == TreeSpecies::AbyssalMycelium {
            [0.64, 0.58, 0.74]
        } else {
            [0.85, 0.72, 0.62]
        };
        let mut best = SdfHit {
            dist: wood_d,
            mat_id: wood_mat,
            uv: [p.x * 0.8 + p.z * 0.8, p.y * 0.5],
            emissive: 0.0,
            tint: wood_tint,
        };

        // Foliage or fluted bioluminescent mushroom caps
        for c in &self.clusters {
            let mut d = sd_ellipsoid(p, c.center, c.radius);
            let mut tint = c.color;
            let mut emissive = c.emissive;
            if c.is_cap {
                let local = p - c.center;
                // Carve concave dome underside for realistic mushroom silhouette
                let under = sd_ellipsoid(
                    local,
                    Vec3::new(0.0, -c.radius.y * 0.62, 0.0),
                    Vec3::new(c.radius.x * 0.90, c.radius.y * 0.65, c.radius.z * 0.90),
                );
                d = d.max(-under);
                d += radial_rib_mod(local, 14.0, 0.028 * c.radius.x);
                // Bioluminescent radial crown spots & glowing rim fringe
                let r_norm = (local.x * local.x + local.z * local.z).sqrt() / c.radius.x.max(0.05);
                let spot = ((local.x * 4.5 / c.radius.x.max(0.2)).sin()
                    * (local.z * 4.5 / c.radius.z.max(0.2)).cos())
                    .max(0.0);
                if spot > 0.54 && local.y > 0.02 * c.radius.y {
                    tint = [0.42, 0.98, 0.92];
                    emissive = c.emissive * 1.15;
                } else if r_norm > 0.78 && local.y < 0.08 * c.radius.y {
                    tint = [0.28, 0.88, 0.94];
                    emissive = c.emissive * 0.95;
                } else {
                    tint = [
                        c.color[0] * (0.68 + 0.42 * (1.0 - r_norm * 0.55)),
                        c.color[1] * (0.64 + 0.34 * (1.0 - r_norm * 0.55)),
                        c.color[2] * (0.82 + 0.28 * (1.0 - r_norm * 0.45)),
                    ];
                }
            }
            if d < best.dist {
                best = SdfHit {
                    dist: d,
                    mat_id: c.mat_id,
                    uv: [(p.x - c.center.x) * 0.9, (p.z - c.center.z) * 0.9],
                    emissive,
                    tint,
                };
            }
        }
        best
    }
}
