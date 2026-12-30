//! Deterministic math primitives: SplitMix64 RNG, FNV-1a, pure-Rust SHA-256,
//! 2D/3D vectors, quaternions, smooth CSG, gradient/fBM/Worley noise, domain
//! warping, and perceptual OKLab color conversion.

use std::ops::{Add, Div, Mul, Neg, Sub};

pub const PI: f32 = std::f32::consts::PI;
pub const TAU: f32 = std::f32::consts::TAU;
/// Golden angle in radians (`137.50776405°`) for phyllotaxis distributions.
pub const GOLDEN_ANGLE: f32 = 2.399_963_2;

/// Deterministic SplitMix64 PRNG.
#[derive(Clone, Copy, Debug)]
pub struct SeedRng {
    state: u64,
}

impl SeedRng {
    pub const fn new(seed: u64) -> Self {
        Self { state: seed }
    }

    pub fn next_u64(&mut self) -> u64 {
        self.state = self.state.wrapping_add(0x9e37_79b9_7f4a_7c15);
        let mut z = self.state;
        z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
        z ^ (z >> 31)
    }

    pub fn next_f32(&mut self) -> f32 {
        ((self.next_u64() >> 40) as u32) as f32 / (1u32 << 24) as f32
    }

    pub fn range(&mut self, lo: f32, hi: f32) -> f32 {
        lo + (hi - lo) * self.next_f32()
    }

    pub fn signed(&mut self) -> f32 {
        self.next_f32() * 2.0 - 1.0
    }
}

/// Deterministic FNV-1a 64-bit hash.
pub fn fnv1a_64(bytes: &[u8]) -> u64 {
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    for &b in bytes {
        h ^= u64::from(b);
        h = h.wrapping_mul(0x1000_0000_01b3);
    }
    h
}

/// Deterministic pure-Rust SHA-256 returning 32 raw digest bytes.
pub fn sha256_bytes(data: &[u8]) -> [u8; 32] {
    const K: [u32; 64] = [
        0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
        0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
        0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
        0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
    ];
    let mut h: [u32; 8] = [
        0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
        0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
    ];

    let bit_len = (data.len() as u64).wrapping_mul(8);
    let mut msg = Vec::with_capacity(data.len() + 72);
    msg.extend_from_slice(data);
    msg.push(0x80);
    while (msg.len() % 64) != 56 {
        msg.push(0);
    }
    msg.extend_from_slice(&bit_len.to_be_bytes());

    let mut w = [0u32; 64];
    for chunk in msg.chunks_exact(64) {
        for (i, slot) in w.iter_mut().enumerate().take(16) {
            let o = i * 4;
            *slot = u32::from_be_bytes([chunk[o], chunk[o + 1], chunk[o + 2], chunk[o + 3]]);
        }
        for i in 16..64 {
            let s0 = w[i - 15].rotate_right(7) ^ w[i - 15].rotate_right(18) ^ (w[i - 15] >> 3);
            let s1 = w[i - 2].rotate_right(17) ^ w[i - 2].rotate_right(19) ^ (w[i - 2] >> 10);
            w[i] = w[i - 16].wrapping_add(s0).wrapping_add(w[i - 7]).wrapping_add(s1);
        }

        let [mut a, mut b, mut c, mut d, mut e, mut f, mut g, mut hh] = h;
        for i in 0..64 {
            let s1 = e.rotate_right(6) ^ e.rotate_right(11) ^ e.rotate_right(25);
            let ch = (e & f) ^ ((!e) & g);
            let temp1 = hh.wrapping_add(s1).wrapping_add(ch).wrapping_add(K[i]).wrapping_add(w[i]);
            let s0 = a.rotate_right(2) ^ a.rotate_right(13) ^ a.rotate_right(22);
            let maj = (a & b) ^ (a & c) ^ (b & c);
            let temp2 = s0.wrapping_add(maj);

            hh = g;
            g = f;
            f = e;
            e = d.wrapping_add(temp1);
            d = c;
            c = b;
            b = a;
            a = temp1.wrapping_add(temp2);
        }

        h[0] = h[0].wrapping_add(a);
        h[1] = h[1].wrapping_add(b);
        h[2] = h[2].wrapping_add(c);
        h[3] = h[3].wrapping_add(d);
        h[4] = h[4].wrapping_add(e);
        h[5] = h[5].wrapping_add(f);
        h[6] = h[6].wrapping_add(g);
        h[7] = h[7].wrapping_add(hh);
    }

    let mut out = [0u8; 32];
    for (i, word) in h.iter().enumerate() {
        out[i * 4..i * 4 + 4].copy_from_slice(&word.to_be_bytes());
    }
    out
}

/// Deterministic lowercase hex SHA-256 digest.
pub fn sha256_hex(data: &[u8]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let digest = sha256_bytes(data);
    let mut s = String::with_capacity(64);
    for b in digest {
        s.push(HEX[(b >> 4) as usize] as char);
        s.push(HEX[(b & 0x0F) as usize] as char);
    }
    s
}

#[inline]
pub fn clamp(x: f32, lo: f32, hi: f32) -> f32 {
    if x < lo {
        lo
    } else if x > hi {
        hi
    } else {
        x
    }
}

#[inline]
pub fn lerp(a: f32, b: f32, t: f32) -> f32 {
    a + (b - a) * t
}

#[inline]
pub fn smoothstep(edge0: f32, edge1: f32, x: f32) -> f32 {
    let denom = edge1 - edge0;
    if denom.abs() < 1e-6 {
        return if x >= edge1 { 1.0 } else { 0.0 };
    }
    let t = clamp((x - edge0) / denom, 0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

/// Polynomial smooth union (Inigo Quilez formulation).
#[inline]
pub fn smin_poly(a: f32, b: f32, k: f32) -> f32 {
    if k <= 1e-6 {
        return a.min(b);
    }
    let h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    lerp(b, a, h) - k * h * (1.0 - h)
}

/// Polynomial smooth union returning `(dist, blend_factor)` where `0` favors `a` and `1` favors `b`.
#[inline]
pub fn smin_poly_blend(a: f32, b: f32, k: f32) -> (f32, f32) {
    if k <= 1e-6 {
        return if a <= b { (a, 0.0) } else { (b, 1.0) };
    }
    let h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    let d = lerp(b, a, h) - k * h * (1.0 - h);
    (d, 1.0 - h)
}

/// Polynomial smooth intersection / max.
#[inline]
pub fn smax_poly(a: f32, b: f32, k: f32) -> f32 {
    -smin_poly(-a, -b, k)
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Vec2 {
    pub x: f32,
    pub y: f32,
}

impl Vec2 {
    pub const ZERO: Self = Self { x: 0.0, y: 0.0 };

    #[inline]
    pub const fn new(x: f32, y: f32) -> Self {
        Self { x, y }
    }

    #[inline]
    pub fn dot(self, o: Self) -> f32 {
        self.x * o.x + self.y * o.y
    }

    #[inline]
    pub fn length(self) -> f32 {
        self.dot(self).sqrt()
    }

    #[inline]
    pub fn normalized(self) -> Self {
        let l = self.length();
        if l < 1e-6 {
            Self::ZERO
        } else {
            self * (1.0 / l)
        }
    }
}

impl Add for Vec2 {
    type Output = Self;
    fn add(self, o: Self) -> Self { Self::new(self.x + o.x, self.y + o.y) }
}
impl Sub for Vec2 {
    type Output = Self;
    fn sub(self, o: Self) -> Self { Self::new(self.x - o.x, self.y - o.y) }
}
impl Mul<f32> for Vec2 {
    type Output = Self;
    fn mul(self, s: f32) -> Self { Self::new(self.x * s, self.y * s) }
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Vec3 {
    pub x: f32,
    pub y: f32,
    pub z: f32,
}

impl Vec3 {
    pub const ZERO: Self = Self { x: 0.0, y: 0.0, z: 0.0 };
    pub const X: Self = Self { x: 1.0, y: 0.0, z: 0.0 };
    pub const Y: Self = Self { x: 0.0, y: 1.0, z: 0.0 };
    pub const Z: Self = Self { x: 0.0, y: 0.0, z: 1.0 };

    #[inline]
    pub const fn new(x: f32, y: f32, z: f32) -> Self {
        Self { x, y, z }
    }

    #[inline]
    pub fn splat(v: f32) -> Self {
        Self::new(v, v, v)
    }

    #[inline]
    pub fn dot(self, o: Self) -> f32 {
        self.x * o.x + self.y * o.y + self.z * o.z
    }

    #[inline]
    pub fn cross(self, o: Self) -> Self {
        Self::new(
            self.y * o.z - self.z * o.y,
            self.z * o.x - self.x * o.z,
            self.x * o.y - self.y * o.x,
        )
    }

    #[inline]
    pub fn length_sq(self) -> f32 {
        self.dot(self)
    }

    #[inline]
    pub fn length(self) -> f32 {
        self.length_sq().sqrt()
    }

    #[inline]
    pub fn normalized(self) -> Self {
        let l = self.length();
        if l < 1e-6 {
            Self::Y
        } else {
            self * (1.0 / l)
        }
    }

    #[inline]
    pub fn abs(self) -> Self {
        Self::new(self.x.abs(), self.y.abs(), self.z.abs())
    }

    #[inline]
    pub fn max_elem(self) -> f32 {
        self.x.max(self.y).max(self.z)
    }

    #[inline]
    pub fn lerp(self, o: Self, t: f32) -> Self {
        self + (o - self) * t
    }

    #[inline]
    pub fn clamp_each(self, lo: f32, hi: f32) -> Self {
        Self::new(clamp(self.x, lo, hi), clamp(self.y, lo, hi), clamp(self.z, lo, hi))
    }

    #[inline]
    pub fn to_array(self) -> [f32; 3] {
        [self.x, self.y, self.z]
    }
}

impl Add for Vec3 {
    type Output = Self;
    fn add(self, o: Self) -> Self { Self::new(self.x + o.x, self.y + o.y, self.z + o.z) }
}
impl Sub for Vec3 {
    type Output = Self;
    fn sub(self, o: Self) -> Self { Self::new(self.x - o.x, self.y - o.y, self.z - o.z) }
}
impl Neg for Vec3 {
    type Output = Self;
    fn neg(self) -> Self { Self::new(-self.x, -self.y, -self.z) }
}
impl Mul<f32> for Vec3 {
    type Output = Self;
    fn mul(self, s: f32) -> Self { Self::new(self.x * s, self.y * s, self.z * s) }
}
impl Mul<Vec3> for Vec3 {
    type Output = Self;
    fn mul(self, o: Self) -> Self { Self::new(self.x * o.x, self.y * o.y, self.z * o.z) }
}
impl Div<f32> for Vec3 {
    type Output = Self;
    fn div(self, s: f32) -> Self { Self::new(self.x / s, self.y / s, self.z / s) }
}

/// Unit quaternion `(x, y, z, w)`.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Quat {
    pub x: f32,
    pub y: f32,
    pub z: f32,
    pub w: f32,
}

impl Default for Quat {
    fn default() -> Self {
        Self::IDENTITY
    }
}

impl Quat {
    pub const IDENTITY: Self = Self { x: 0.0, y: 0.0, z: 0.0, w: 1.0 };

    pub fn from_axis_angle(axis: Vec3, angle: f32) -> Self {
        let a = axis.normalized();
        let half = angle * 0.5;
        let s = half.sin();
        Self { x: a.x * s, y: a.y * s, z: a.z * s, w: half.cos() }.normalized()
    }

    pub fn from_euler_xyz(rx: f32, ry: f32, rz: f32) -> Self {
        let qx = Self::from_axis_angle(Vec3::X, rx);
        let qy = Self::from_axis_angle(Vec3::Y, ry);
        let qz = Self::from_axis_angle(Vec3::Z, rz);
        qy.mul(qx).mul(qz).normalized()
    }

    pub fn normalized(self) -> Self {
        let l = (self.x * self.x + self.y * self.y + self.z * self.z + self.w * self.w).sqrt();
        if l < 1e-6 {
            Self::IDENTITY
        } else {
            Self { x: self.x / l, y: self.y / l, z: self.z / l, w: self.w / l }
        }
    }

    pub fn conjugate(self) -> Self {
        Self { x: -self.x, y: -self.y, z: -self.z, w: self.w }
    }

    #[allow(clippy::should_implement_trait)]
    pub fn mul(self, o: Self) -> Self {
        Self {
            w: self.w * o.w - self.x * o.x - self.y * o.y - self.z * o.z,
            x: self.w * o.x + self.x * o.w + self.y * o.z - self.z * o.y,
            y: self.w * o.y - self.x * o.z + self.y * o.w + self.z * o.x,
            z: self.w * o.z + self.x * o.y - self.y * o.x + self.z * o.w,
        }
    }

    pub fn rotate_vec(self, v: Vec3) -> Vec3 {
        let qv = Vec3::new(self.x, self.y, self.z);
        let t = qv.cross(v) * 2.0;
        v + t * self.w + qv.cross(t)
    }

    pub fn slerp(self, mut o: Self, t: f32) -> Self {
        let mut dot = self.x * o.x + self.y * o.y + self.z * o.z + self.w * o.w;
        if dot < 0.0 {
            o = Self { x: -o.x, y: -o.y, z: -o.z, w: -o.w };
            dot = -dot;
        }
        if dot > 0.9995 {
            return Self {
                x: lerp(self.x, o.x, t),
                y: lerp(self.y, o.y, t),
                z: lerp(self.z, o.z, t),
                w: lerp(self.w, o.w, t),
            }
            .normalized();
        }
        let theta0 = clamp(dot, -1.0, 1.0).acos();
        let theta = theta0 * t;
        let sin_theta = theta.sin();
        let sin_theta0 = theta0.sin();
        let s0 = theta.cos() - dot * sin_theta / sin_theta0;
        let s1 = sin_theta / sin_theta0;
        Self {
            x: self.x * s0 + o.x * s1,
            y: self.y * s0 + o.y * s1,
            z: self.z * s0 + o.z * s1,
            w: self.w * s0 + o.w * s1,
        }
        .normalized()
    }
}

/// Compact 3x3 column-major basis matrix.
#[derive(Clone, Copy, Debug)]
pub struct Mat3 {
    pub right: Vec3,
    pub up: Vec3,
    pub forward: Vec3,
}

impl Mat3 {
    pub fn look_at(eye: Vec3, target: Vec3, world_up: Vec3) -> Self {
        let forward = (target - eye).normalized();
        let right = forward.cross(world_up).normalized();
        let up = right.cross(forward).normalized();
        Self { right, up, forward }
    }

    pub fn from_quat(q: Quat) -> Self {
        Self {
            right: q.rotate_vec(Vec3::X),
            up: q.rotate_vec(Vec3::Y),
            forward: q.rotate_vec(Vec3::Z),
        }
    }
}

// ---------- Deterministic Noise ----------

#[inline]
fn hash2_u64(ix: i32, iy: i32, seed: u64) -> u64 {
    let mut z = seed
        ^ (ix as u32 as u64).wrapping_mul(0x9e37_79b9_7f4a_7c15)
        ^ (iy as u32 as u64).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    z ^ (z >> 31)
}

#[inline]
fn hash3_u64(ix: i32, iy: i32, iz: i32, seed: u64) -> u64 {
    let mut z = seed
        ^ (ix as u32 as u64).wrapping_mul(0x9e37_79b9_7f4a_7c15)
        ^ (iy as u32 as u64).wrapping_mul(0xbf58_476d_1ce4_e5b9)
        ^ (iz as u32 as u64).wrapping_mul(0x94d0_49bb_1331_11eb);
    z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    z ^ (z >> 31)
}

#[inline]
fn fade(t: f32) -> f32 {
    t * t * t * (t * (t * 6.0 - 15.0) + 10.0)
}

#[inline]
fn grad2(h: u64, x: f32, y: f32) -> f32 {
    match h & 7 {
        0 => x + y,
        1 => -x + y,
        2 => x - y,
        3 => -x - y,
        4 => x,
        5 => -x,
        6 => y,
        _ => -y,
    }
}

/// Deterministic 2D tileable/non-tileable gradient noise in roughly `[-1, 1]`.
pub fn noise2(x: f32, y: f32, seed: u64) -> f32 {
    let ix = x.floor() as i32;
    let iy = y.floor() as i32;
    let fx = x - ix as f32;
    let fy = y - iy as f32;
    let u = fade(fx);
    let v = fade(fy);

    let a = grad2(hash2_u64(ix, iy, seed), fx, fy);
    let b = grad2(hash2_u64(ix + 1, iy, seed), fx - 1.0, fy);
    let c = grad2(hash2_u64(ix, iy + 1, seed), fx, fy - 1.0);
    let d = grad2(hash2_u64(ix + 1, iy + 1, seed), fx - 1.0, fy - 1.0);

    lerp(lerp(a, b, u), lerp(c, d, u), v) * 0.72
}

/// Periodic (seamlessly tileable) 2D gradient noise over integer period `period`.
pub fn noise2_tiled(x: f32, y: f32, period: i32, seed: u64) -> f32 {
    let p = period.max(1);
    let ix = x.floor() as i32;
    let iy = y.floor() as i32;
    let fx = x - ix as f32;
    let fy = y - iy as f32;
    let u = fade(fx);
    let v = fade(fy);

    let x0 = ix.rem_euclid(p);
    let x1 = (ix + 1).rem_euclid(p);
    let y0 = iy.rem_euclid(p);
    let y1 = (iy + 1).rem_euclid(p);

    let a = grad2(hash2_u64(x0, y0, seed), fx, fy);
    let b = grad2(hash2_u64(x1, y0, seed), fx - 1.0, fy);
    let c = grad2(hash2_u64(x0, y1, seed), fx, fy - 1.0);
    let d = grad2(hash2_u64(x1, y1, seed), fx - 1.0, fy - 1.0);

    lerp(lerp(a, b, u), lerp(c, d, u), v) * 0.72
}

pub fn fbm2_tiled(x: f32, y: f32, base_period: i32, octaves: u32, seed: u64) -> f32 {
    let mut sum = 0.0f32;
    let mut amp = 0.5f32;
    let mut norm = 0.0f32;
    let mut freq = 1.0f32;
    let mut period = base_period.max(1);
    for i in 0..octaves {
        sum += amp * noise2_tiled(x * freq, y * freq, period, seed ^ (i as u64 * 0x9e37));
        norm += amp;
        amp *= 0.5;
        freq *= 2.0;
        period = period.saturating_mul(2);
    }
    if norm > 0.0 { sum / norm } else { 0.0 }
}

pub fn fbm2(x: f32, y: f32, octaves: u32, seed: u64) -> f32 {
    let mut sum = 0.0f32;
    let mut amp = 0.5f32;
    let mut norm = 0.0f32;
    let mut freq = 1.0f32;
    for i in 0..octaves {
        sum += amp * noise2(x * freq, y * freq, seed ^ (i as u64 * 0x7f4a_7c15));
        norm += amp;
        amp *= 0.5;
        freq *= 2.0;
    }
    if norm > 0.0 { sum / norm } else { 0.0 }
}

pub fn ridged_fbm2_tiled(x: f32, y: f32, base_period: i32, octaves: u32, seed: u64) -> f32 {
    let mut sum = 0.0f32;
    let mut amp = 0.5f32;
    let mut norm = 0.0f32;
    let mut freq = 1.0f32;
    let mut period = base_period.max(1);
    for i in 0..octaves {
        let n = 1.0 - noise2_tiled(x * freq, y * freq, period, seed ^ (i as u64 * 0x51a7)).abs();
        sum += amp * n * n;
        norm += amp;
        amp *= 0.5;
        freq *= 2.0;
        period = period.saturating_mul(2);
    }
    if norm > 0.0 { sum / norm } else { 0.0 }
}

pub fn domain_warp2_tiled(x: f32, y: f32, period: i32, strength: f32, seed: u64) -> (f32, f32) {
    let wx = fbm2_tiled(x + 1.7, y + 3.1, period, 3, seed ^ 0x1111);
    let wy = fbm2_tiled(x + 5.2, y + 1.3, period, 3, seed ^ 0x2222);
    (x + wx * strength, y + wy * strength)
}

/// Deterministic 3D value/gradient noise in `[-1, 1]`.
pub fn noise3(x: f32, y: f32, z: f32, seed: u64) -> f32 {
    let ix = x.floor() as i32;
    let iy = y.floor() as i32;
    let iz = z.floor() as i32;
    let fx = fade(x - ix as f32);
    let fy = fade(y - iy as f32);
    let fz = fade(z - iz as f32);

    let v = |dx: i32, dy: i32, dz: i32| -> f32 {
        let h = hash3_u64(ix + dx, iy + dy, iz + dz, seed);
        ((h >> 40) as f32 / (1u32 << 24) as f32) * 2.0 - 1.0
    };

    let c00 = lerp(v(0, 0, 0), v(1, 0, 0), fx);
    let c10 = lerp(v(0, 1, 0), v(1, 1, 0), fx);
    let c01 = lerp(v(0, 0, 1), v(1, 0, 1), fx);
    let c11 = lerp(v(0, 1, 1), v(1, 1, 1), fx);
    lerp(lerp(c00, c10, fy), lerp(c01, c11, fy), fz)
}

pub fn fbm3(p: Vec3, octaves: u32, seed: u64) -> f32 {
    let mut sum = 0.0f32;
    let mut amp = 0.5f32;
    let mut norm = 0.0f32;
    let mut freq = 1.0f32;
    for i in 0..octaves {
        sum += amp * noise3(p.x * freq, p.y * freq, p.z * freq, seed ^ (i as u64 * 0x3377));
        norm += amp;
        amp *= 0.5;
        freq *= 2.0;
    }
    if norm > 0.0 { sum / norm } else { 0.0 }
}

/// Seamless tileable 2D Worley/Voronoi cellular noise returning `(f1, f2 - f1, cell_id_01)`.
pub fn worley2_tiled(x: f32, y: f32, period: i32, seed: u64) -> (f32, f32, f32) {
    let p = period.max(1);
    let ix = x.floor() as i32;
    let iy = y.floor() as i32;
    let mut f1 = 1e9f32;
    let mut f2 = 1e9f32;
    let mut best_id = 0.0f32;

    for dy in -1..=1 {
        for dx in -1..=1 {
            let cx = ix + dx;
            let cy = iy + dy;
            let wx = cx.rem_euclid(p);
            let wy = cy.rem_euclid(p);
            let h = hash2_u64(wx, wy, seed);
            let jx = (h & 0xFFFF) as f32 / 65_535.0;
            let jy = ((h >> 16) & 0xFFFF) as f32 / 65_535.0;
            let px = cx as f32 + jx - x;
            let py = cy as f32 + jy - y;
            let d = (px * px + py * py).sqrt();
            if d < f1 {
                f2 = f1;
                f1 = d;
                best_id = ((h >> 32) & 0xFFFF) as f32 / 65_535.0;
            } else if d < f2 {
                f2 = d;
            }
        }
    }
    (f1, (f2 - f1).max(0.0), best_id)
}

// ---------- Color Space (sRGB <-> Linear <-> OKLab) ----------

#[inline]
pub fn srgb_to_linear_chan(c: f32) -> f32 {
    let c = clamp(c, 0.0, 1.0);
    if c <= 0.04045 {
        c / 12.92
    } else {
        ((c + 0.055) / 1.055).powf(2.4)
    }
}

#[inline]
pub fn linear_to_srgb_chan(c: f32) -> f32 {
    let c = clamp(c, 0.0, 1.0);
    if c <= 0.003_130_8 {
        c * 12.92
    } else {
        1.055 * c.powf(1.0 / 2.4) - 0.055
    }
}

#[inline]
pub fn srgb_u8_to_oklab(rgb: [u8; 3]) -> [f32; 3] {
    let r = srgb_to_linear_chan(f32::from(rgb[0]) / 255.0);
    let g = srgb_to_linear_chan(f32::from(rgb[1]) / 255.0);
    let b = srgb_to_linear_chan(f32::from(rgb[2]) / 255.0);
    linear_to_oklab([r, g, b])
}

#[inline]
pub fn linear_to_oklab(rgb: [f32; 3]) -> [f32; 3] {
    let [r, g, b] = rgb;
    let l = 0.412_221_46 * r + 0.536_332_55 * g + 0.051_445_995 * b;
    let m = 0.211_903_5 * r + 0.680_699_5 * g + 0.107_396_96 * b;
    let s = 0.088_302_46 * r + 0.281_718_85 * g + 0.629_978_7 * b;
    let l_ = l.max(0.0).cbrt();
    let m_ = m.max(0.0).cbrt();
    let s_ = s.max(0.0).cbrt();
    [
        0.210_454_26 * l_ + 0.793_617_8 * m_ - 0.004_072_047 * s_,
        1.977_998_5 * l_ - 2.428_592_2 * m_ + 0.450_593_7 * s_,
        0.025_904_037 * l_ + 0.782_771_77 * m_ - 0.808_675_77 * s_,
    ]
}

#[inline]
pub fn oklab_dist_sq(a: [f32; 3], b: [f32; 3]) -> f32 {
    let dl = a[0] - b[0];
    let da = a[1] - b[1];
    let db = a[2] - b[2];
    dl * dl + da * da + db * db
}

#[inline]
pub fn to_u8_rgb(rgb: [f32; 3]) -> [u8; 3] {
    [
        (clamp(rgb[0], 0.0, 1.0) * 255.0).round() as u8,
        (clamp(rgb[1], 0.0, 1.0) * 255.0).round() as u8,
        (clamp(rgb[2], 0.0, 1.0) * 255.0).round() as u8,
    ]
}

#[inline]
pub fn luminance_u8(rgb: [u8; 3]) -> f32 {
    0.2126 * f32::from(rgb[0]) / 255.0
        + 0.7152 * f32::from(rgb[1]) / 255.0
        + 0.0722 * f32::from(rgb[2]) / 255.0
}
