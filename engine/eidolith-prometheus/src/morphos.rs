//! MORPHOS — Deterministic 3D Generative Geometry via Signed Distance Fields,
//! smooth CSG, raymarching, soft shadows, ambient occlusion, surface-nets OBJ
//! mesh extraction, and hereditary species genome vectors.

use crate::math::{clamp, lerp, smin_poly_blend, SeedRng, Vec3};
use std::collections::HashMap;
use std::fs;
use std::io;
use std::path::Path;

/// Result of evaluating a 3D SDF scene at a world point.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct SdfHit {
    pub dist: f32,
    pub mat_id: u8,
    pub uv: [f32; 2],
    pub emissive: f32,
    pub tint: [f32; 3],
}

impl SdfHit {
    pub const FAR: Self = Self {
        dist: 1e6,
        mat_id: 0,
        uv: [0.0, 0.0],
        emissive: 0.0,
        tint: [1.0, 1.0, 1.0],
    };

    #[inline]
    pub fn union(self, other: Self) -> Self {
        if other.dist < self.dist { other } else { self }
    }

    #[inline]
    pub fn smooth_union(self, other: Self, k: f32) -> Self {
        let (d, t) = smin_poly_blend(self.dist, other.dist, k);
        let winner = if other.dist < self.dist { other } else { self };
        Self {
            dist: d,
            mat_id: winner.mat_id,
            uv: [lerp(self.uv[0], other.uv[0], t), lerp(self.uv[1], other.uv[1], t)],
            emissive: lerp(self.emissive, other.emissive, t),
            tint: [
                lerp(self.tint[0], other.tint[0], t),
                lerp(self.tint[1], other.tint[1], t),
                lerp(self.tint[2], other.tint[2], t),
            ],
        }
    }

    #[inline]
    pub fn subtract(self, cutter: f32) -> Self {
        Self { dist: self.dist.max(-cutter), ..self }
    }

    #[inline]
    pub fn smooth_subtract(self, cutter: f32, k: f32) -> Self {
        let h = clamp(0.5 - 0.5 * (self.dist + cutter) / k.max(1e-5), 0.0, 1.0);
        let d = lerp(self.dist, -cutter, h) + k * h * (1.0 - h);
        Self { dist: d, ..self }
    }
}

/// Trait implemented by procedural geometry scenes (trees, creatures, dioramas).
pub trait SdfScene {
    fn eval(&self, p: Vec3) -> SdfHit;
}

// ---------- Exact Analytical SDF Primitives ----------

#[inline]
pub fn sd_sphere(p: Vec3, center: Vec3, radius: f32) -> f32 {
    (p - center).length() - radius
}

#[inline]
pub fn sd_ellipsoid(p: Vec3, center: Vec3, r: Vec3) -> f32 {
    let q = p - center;
    let k0 = Vec3::new(q.x / r.x, q.y / r.y, q.z / r.z).length();
    if k0 < 1e-6 {
        return -r.x.min(r.y).min(r.z);
    }
    let k1 = Vec3::new(q.x / (r.x * r.x), q.y / (r.y * r.y), q.z / (r.z * r.z)).length();
    k0 * (k0 - 1.0) / k1.max(1e-6)
}

#[inline]
pub fn sd_capsule(p: Vec3, a: Vec3, b: Vec3, r: f32) -> f32 {
    let pa = p - a;
    let ba = b - a;
    let h = clamp(pa.dot(ba) / ba.length_sq().max(1e-6), 0.0, 1.0);
    (pa - ba * h).length() - r
}

/// Exact SDF for a tapered rounded cone between `a` (radius `r1`) and `b` (radius `r2`).
#[inline]
pub fn sd_round_cone(p: Vec3, a: Vec3, b: Vec3, r1: f32, r2: f32) -> f32 {
    let ba = b - a;
    let l2 = ba.length_sq();
    if l2 < 1e-6 {
        return (p - a).length() - r1.max(r2);
    }
    let rr = r1 - r2;
    let a2 = l2 - rr * rr;
    if a2 <= 1e-6 {
        return (p - a).length() - r1.max(r2);
    }
    let il2 = 1.0 / l2;
    let pa = p - a;
    let y = pa.dot(ba);
    let z = y - l2;
    let x_vec = pa * l2 - ba * y;
    let x2 = x_vec.length_sq();
    let y2 = y * y * l2;
    let z2 = z * z * l2;
    let k = rr.signum() * rr * rr * x2;
    if z.signum() * a2 * z2 > k {
        (x2 + z2).sqrt() * il2 - r2
    } else if y.signum() * a2 * y2 < k {
        (x2 + y2).sqrt() * il2 - r1
    } else {
        ((x2 * a2 * il2).sqrt() + y * rr) * il2 - r1
    }
}

#[inline]
pub fn sd_torus(p: Vec3, center: Vec3, major: f32, minor: f32) -> f32 {
    let q = p - center;
    let xz = (q.x * q.x + q.z * q.z).sqrt() - major;
    (xz * xz + q.y * q.y).sqrt() - minor
}

#[inline]
pub fn sd_round_box(p: Vec3, center: Vec3, half: Vec3, r: f32) -> f32 {
    let q = (p - center).abs() - half;
    let outside = Vec3::new(q.x.max(0.0), q.y.max(0.0), q.z.max(0.0)).length();
    let inside = q.max_elem().min(0.0);
    outside + inside - r
}

#[inline]
pub fn sd_capped_cylinder(p: Vec3, center: Vec3, radius: f32, half_h: f32) -> f32 {
    let q = p - center;
    let dx = (q.x * q.x + q.z * q.z).sqrt() - radius;
    let dy = q.y.abs() - half_h;
    dx.max(dy).min(0.0) + (dx.max(0.0).powi(2) + dy.max(0.0).powi(2)).sqrt()
}

/// Apply radial ribs around the local Y axis (useful for mushroom caps, gills, fluted columns).
#[inline]
pub fn radial_rib_mod(p: Vec3, count: f32, amplitude: f32) -> f32 {
    let angle = p.z.atan2(p.x);
    (angle * count).cos() * amplitude
}

/// Twist a point around the Y axis proportionally to height `y`.
#[inline]
pub fn twist_y(p: Vec3, k: f32) -> Vec3 {
    let c = (k * p.y).cos();
    let s = (k * p.y).sin();
    Vec3::new(c * p.x - s * p.z, p.y, s * p.x + c * p.z)
}

/// Estimate outward unit normal via tetrahedron central differences (4 evaluations).
#[inline]
pub fn sdf_normal<S: SdfScene>(scene: &S, p: Vec3, eps: f32) -> Vec3 {
    let k1 = Vec3::new(1.0, -1.0, -1.0);
    let k2 = Vec3::new(-1.0, -1.0, 1.0);
    let k3 = Vec3::new(-1.0, 1.0, -1.0);
    let k4 = Vec3::new(1.0, 1.0, 1.0);
    (k1 * scene.eval(p + k1 * eps).dist
        + k2 * scene.eval(p + k2 * eps).dist
        + k3 * scene.eval(p + k3 * eps).dist
        + k4 * scene.eval(p + k4 * eps).dist)
        .normalized()
}

/// Raymarch result along a camera ray.
#[derive(Clone, Copy, Debug)]
pub struct RayResult {
    pub t: f32,
    pub pos: Vec3,
    pub hit: SdfHit,
}

/// Deterministic sphere-tracing raymarcher with conservative step factor for displaced SDFs.
#[allow(clippy::too_many_arguments)]
pub fn raymarch<S: SdfScene>(
    scene: &S,
    ro: Vec3,
    rd: Vec3,
    t_min: f32,
    t_max: f32,
    max_steps: u32,
    surf_eps: f32,
    step_scale: f32,
) -> Option<RayResult> {
    let mut t = t_min;
    for _ in 0..max_steps {
        let pos = ro + rd * t;
        let hit = scene.eval(pos);
        if hit.dist < surf_eps {
            return Some(RayResult { t, pos, hit });
        }
        t += (hit.dist * step_scale).max(surf_eps * 0.5);
        if t > t_max {
            break;
        }
    }
    None
}

/// Soft penumbra shadow factor in `[0, 1]`.
pub fn soft_shadow<S: SdfScene>(scene: &S, ro: Vec3, rd: Vec3, t_max: f32, softness: f32) -> f32 {
    let mut res = 1.0f32;
    let mut t = 0.04f32;
    for _ in 0..24 {
        let h = scene.eval(ro + rd * t).dist;
        if h < 0.002 {
            return 0.0;
        }
        res = res.min(softness * h / t);
        t += clamp(h * 0.85, 0.025, 0.45);
        if t > t_max {
            break;
        }
    }
    clamp(res, 0.0, 1.0)
}

/// Short-range raymarched ambient occlusion in `[0, 1]`.
pub fn ambient_occlusion<S: SdfScene>(scene: &S, pos: Vec3, normal: Vec3, scale: f32) -> f32 {
    let mut occ = 0.0f32;
    let mut weight = 1.0f32;
    for i in 1..=5 {
        let h = 0.04 + 0.09 * scale * i as f32;
        let d = scene.eval(pos + normal * h).dist;
        occ += (h - d) * weight;
        weight *= 0.65;
    }
    clamp(1.0 - 1.8 * occ / scale.max(0.1), 0.0, 1.0)
}

/// Hereditary species parameter vector ready for future `HEREDITAS` crossover/mutation.
#[derive(Clone, Debug, PartialEq)]
pub struct MorphosGenome {
    pub species_id: String,
    pub seed: u64,
    pub genes: Vec<f32>,
}

impl MorphosGenome {
    pub fn crossover(&self, other: &Self, seed: u64) -> Self {
        let mut rng = SeedRng::new(seed);
        let len = self.genes.len().min(other.genes.len());
        let mut genes = Vec::with_capacity(len);
        for i in 0..len {
            let t = rng.next_f32();
            genes.push(lerp(self.genes[i], other.genes[i], t));
        }
        Self { species_id: self.species_id.clone(), seed, genes }
    }

    pub fn mutate(&self, seed: u64, strength: f32) -> Self {
        let mut rng = SeedRng::new(seed);
        let genes = self
            .genes
            .iter()
            .map(|&g| clamp(g + rng.signed() * strength, 0.0, 1.0))
            .collect();
        Self { species_id: self.species_id.clone(), seed, genes }
    }

    /// Construct a normalized `MorphosGenome` directly from AION `eidolith::hereditas`
    /// bounded integer trait values (zero changes to core `hereditas`).
    pub fn from_aion_hereditas_values(
        species_id: impl Into<String>,
        seed: u64,
        values: &[u16],
        max_val: u16,
    ) -> Self {
        let denom = f32::from(max_val.max(1));
        let genes = values.iter().map(|&v| clamp(f32::from(v) / denom, 0.0, 1.0)).collect();
        Self { species_id: species_id.into(), seed, genes }
    }
}

/// Triangle mesh output for `.obj` export or external inspection.
#[derive(Clone, Debug, Default)]
pub struct TriMesh {
    pub vertices: Vec<Vec3>,
    pub normals: Vec<Vec3>,
    pub indices: Vec<[usize; 3]>,
}

impl TriMesh {
    pub fn to_obj(&self, name: &str) -> String {
        let mut s = String::with_capacity(self.vertices.len() * 64 + self.indices.len() * 24);
        s.push_str("# EIDOLITH MORPHOS deterministic SDF surface-nets mesh\n");
        s.push_str(&format!("o {name}\n"));
        for v in &self.vertices {
            s.push_str(&format!("v {:.5} {:.5} {:.5}\n", v.x, v.y, v.z));
        }
        for n in &self.normals {
            s.push_str(&format!("vn {:.5} {:.5} {:.5}\n", n.x, n.y, n.z));
        }
        for tri in &self.indices {
            let a = tri[0] + 1;
            let b = tri[1] + 1;
            let c = tri[2] + 1;
            s.push_str(&format!("f {a}//{a} {b}//{b} {c}//{c}\n"));
        }
        s
    }

    pub fn write_obj(&self, path: &Path, name: &str) -> io::Result<()> {
        if let Some(parent) = path.parent() {
            fs::create_dir_all(parent)?;
        }
        fs::write(path, self.to_obj(name))
    }
}

/// Deterministic surface-nets isosurface extractor over a bounded 3D box.
pub fn extract_isosurface<S: SdfScene>(
    scene: &S,
    bmin: Vec3,
    bmax: Vec3,
    res: usize,
) -> TriMesh {
    let n = res.max(8);
    let step = Vec3::new(
        (bmax.x - bmin.x) / n as f32,
        (bmax.y - bmin.y) / n as f32,
        (bmax.z - bmin.z) / n as f32,
    );
    let gn = n + 1;
    let idx3 = |x: usize, y: usize, z: usize| -> usize { (z * gn + y) * gn + x };
    let mut field = vec![0.0f32; gn * gn * gn];
    for z in 0..gn {
        for y in 0..gn {
            for x in 0..gn {
                let p = Vec3::new(
                    bmin.x + x as f32 * step.x,
                    bmin.y + y as f32 * step.y,
                    bmin.z + z as f32 * step.z,
                );
                field[idx3(x, y, z)] = scene.eval(p).dist;
            }
        }
    }

    const CORNERS: [[usize; 3]; 8] = [
        [0, 0, 0], [1, 0, 0], [0, 1, 0], [1, 1, 0],
        [0, 0, 1], [1, 0, 1], [0, 1, 1], [1, 1, 1],
    ];
    const EDGES: [(usize, usize); 12] = [
        (0, 1), (2, 3), (4, 5), (6, 7),
        (0, 2), (1, 3), (4, 6), (5, 7),
        (0, 4), (1, 5), (2, 6), (3, 7),
    ];

    let mut mesh = TriMesh::default();
    let mut cell_to_vert: HashMap<(usize, usize, usize), usize> = HashMap::new();

    for z in 0..n {
        for y in 0..n {
            for x in 0..n {
                let mut vals = [0.0f32; 8];
                let mut mask = 0u8;
                for (i, c) in CORNERS.iter().enumerate() {
                    vals[i] = field[idx3(x + c[0], y + c[1], z + c[2])];
                    if vals[i] < 0.0 {
                        mask |= 1 << i;
                    }
                }
                if mask == 0 || mask == 0xFF {
                    continue;
                }
                let mut avg = Vec3::ZERO;
                let mut count = 0u32;
                for &(a, b) in &EDGES {
                    let va = vals[a];
                    let vb = vals[b];
                    if (va < 0.0) != (vb < 0.0) {
                        let t = clamp(-va / (vb - va), 0.0, 1.0);
                        let ca = CORNERS[a];
                        let cb = CORNERS[b];
                        avg = avg
                            + Vec3::new(
                                x as f32 + lerp(ca[0] as f32, cb[0] as f32, t),
                                y as f32 + lerp(ca[1] as f32, cb[1] as f32, t),
                                z as f32 + lerp(ca[2] as f32, cb[2] as f32, t),
                            );
                        count += 1;
                    }
                }
                if count > 0 {
                    let g = avg / count as f32;
                    let wp = Vec3::new(bmin.x + g.x * step.x, bmin.y + g.y * step.y, bmin.z + g.z * step.z);
                    let normal = sdf_normal(scene, wp, step.x.min(step.y).min(step.z) * 0.5);
                    let vi = mesh.vertices.len();
                    mesh.vertices.push(wp);
                    mesh.normals.push(normal);
                    cell_to_vert.insert((x, y, z), vi);
                }
            }
        }
    }

    let emit_quad = |mesh: &mut TriMesh, a: usize, b: usize, c: usize, d: usize, flip: bool| {
        if flip {
            mesh.indices.push([a, c, b]);
            mesh.indices.push([a, d, c]);
        } else {
            mesh.indices.push([a, b, c]);
            mesh.indices.push([a, c, d]);
        }
    };

    for z in 1..n {
        for y in 1..n {
            for x in 1..n {
                let d0 = field[idx3(x, y, z)];
                // Edge along X
                let dx = field[idx3(x + 1, y, z)];
                if (d0 < 0.0) != (dx < 0.0) {
                    if let (Some(&v0), Some(&v1), Some(&v2), Some(&v3)) = (
                        cell_to_vert.get(&(x, y - 1, z - 1)),
                        cell_to_vert.get(&(x, y, z - 1)),
                        cell_to_vert.get(&(x, y, z)),
                        cell_to_vert.get(&(x, y - 1, z)),
                    ) {
                        emit_quad(&mut mesh, v0, v1, v2, v3, d0 >= 0.0);
                    }
                }
                // Edge along Y
                let dy = field[idx3(x, y + 1, z)];
                if (d0 < 0.0) != (dy < 0.0) {
                    if let (Some(&v0), Some(&v1), Some(&v2), Some(&v3)) = (
                        cell_to_vert.get(&(x - 1, y, z - 1)),
                        cell_to_vert.get(&(x - 1, y, z)),
                        cell_to_vert.get(&(x, y, z)),
                        cell_to_vert.get(&(x, y, z - 1)),
                    ) {
                        emit_quad(&mut mesh, v0, v1, v2, v3, d0 >= 0.0);
                    }
                }
                // Edge along Z
                let dz = field[idx3(x, y, z + 1)];
                if (d0 < 0.0) != (dz < 0.0) {
                    if let (Some(&v0), Some(&v1), Some(&v2), Some(&v3)) = (
                        cell_to_vert.get(&(x - 1, y - 1, z)),
                        cell_to_vert.get(&(x, y - 1, z)),
                        cell_to_vert.get(&(x, y, z)),
                        cell_to_vert.get(&(x - 1, y, z)),
                    ) {
                        emit_quad(&mut mesh, v0, v1, v2, v3, d0 >= 0.0);
                    }
                }
            }
        }
    }

    mesh
}
