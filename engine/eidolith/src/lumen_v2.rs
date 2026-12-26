//! LUMEN II — Incremental RGB lighting, material transmission, shadows, weather, and
//! zero-allocation instanced particle system for EIDOLITH v0.4.0 LEVIATHAN.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.

use crate::lumen_atmosphere::material_appearance;
use crate::worldforge::cosmogenesis::materials::CosmoMatter;

/// Scalable graphical quality presets mapped cleanly to thermal/refresh governors.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum LumenQualityPreset {
    Low = 0,
    Medium = 1,
    High = 2,
    Ultra = 3,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct LumenQualityProfile {
    pub preset: LumenQualityPreset,
    pub max_particles: usize,
    pub light_radius_max: u8,
    pub shadows_enabled: bool,
    pub water_refract_enabled: bool,
    pub volumetric_fog_enabled: bool,
    pub weather_enabled: bool,
    pub light_update_stride: u8,
}

impl LumenQualityPreset {
    pub fn from_governor_scale(scale: f32) -> Self {
        if scale >= 0.90 {
            Self::Ultra
        } else if scale >= 0.72 {
            Self::High
        } else if scale >= 0.50 {
            Self::Medium
        } else {
            Self::Low
        }
    }

    pub const fn profile(self) -> LumenQualityProfile {
        match self {
            Self::Low => LumenQualityProfile {
                preset: self,
                max_particles: 512,
                light_radius_max: 6,
                shadows_enabled: false,
                water_refract_enabled: false,
                volumetric_fog_enabled: false,
                weather_enabled: true,
                light_update_stride: 3,
            },
            Self::Medium => LumenQualityProfile {
                preset: self,
                max_particles: 2048,
                light_radius_max: 10,
                shadows_enabled: true,
                water_refract_enabled: false,
                volumetric_fog_enabled: true,
                weather_enabled: true,
                light_update_stride: 2,
            },
            Self::High => LumenQualityProfile {
                preset: self,
                max_particles: 4096,
                light_radius_max: 14,
                shadows_enabled: true,
                water_refract_enabled: true,
                volumetric_fog_enabled: true,
                weather_enabled: true,
                light_update_stride: 1,
            },
            Self::Ultra => LumenQualityProfile {
                preset: self,
                max_particles: 8192,
                light_radius_max: 18,
                shadows_enabled: true,
                water_refract_enabled: true,
                volumetric_fog_enabled: true,
                weather_enabled: true,
                light_update_stride: 1,
            },
        }
    }
}

/// Shader high-bit flags matching `native/lumen/shaders/lumen_quad.frag`.
pub const FX_FLAG_EMISSIVE_GLOW: u32 = 1 << 8;
pub const FX_FLAG_WATER_REFRACT_REFLECT: u32 = 1 << 9;
pub const FX_FLAG_VOLUMETRIC_FOG: u32 = 1 << 10;
pub const FX_FLAG_WEAPON_TRAIL: u32 = 1 << 11;
pub const FX_FLAG_PARTICLE: u32 = 1 << 12;

/// Packed light flag bits inside the low byte of each `R8|G8|B8|Flags8` word.
pub const LIGHT_FLAG_EMISSIVE: u8 = 1 << 0;
pub const LIGHT_FLAG_SHADOWED: u8 = 1 << 1;
pub const LIGHT_FLAG_SUBMERGED: u8 = 1 << 2;
pub const LIGHT_FLAG_SUNLIT: u8 = 1 << 3;

/// Dynamic local light emitter (torch, glowing crystal, lava pocket, magic spell).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct LocalLightSource2D {
    pub x: f32,
    pub y: f32,
    pub r: u8,
    pub g: u8,
    pub b: u8,
    pub intensity: f32,
    pub radius: f32,
    pub flicker_amp: f32,
    pub phase: f32,
}

/// Incremental RGB local light grid packing `R8 | G8 | B8 | Flags8` words for GPU upload.
pub struct LumenLightGrid2D {
    pub width: usize,
    pub height: usize,
    pub origin_x: i32,
    pub origin_y: i32,
    packed_rgba: Vec<u32>,
    dirty: bool,
    pub ambient_rgb: [u8; 3],
}

impl LumenLightGrid2D {
    pub fn new(width: usize, height: usize) -> Self {
        let w = width.clamp(1, 512);
        let h = height.clamp(1, 512);
        Self {
            width: w,
            height: h,
            origin_x: 0,
            origin_y: 0,
            packed_rgba: vec![0; w * h],
            dirty: true,
            ambient_rgb: [28, 34, 48],
        }
    }

    pub fn mark_dirty(&mut self) {
        self.dirty = true;
    }

    pub fn packed_words(&self) -> &[u32] {
        &self.packed_rgba
    }

    #[inline]
    pub fn sample_rgb(&self, lx: usize, ly: usize) -> [u8; 3] {
        if lx >= self.width || ly >= self.height {
            return self.ambient_rgb;
        }
        let w = self.packed_rgba[ly * self.width + lx];
        [(w & 0xff) as u8, ((w >> 8) & 0xff) as u8, ((w >> 16) & 0xff) as u8]
    }

    /// Recompute RGB lighting, material light transmission, emissive glow, and roof shadows.
    pub fn rebuild(
        &mut self,
        origin_x: i32,
        origin_y: i32,
        lights: &[LocalLightSource2D],
        time_secs: f32,
        quality: LumenQualityPreset,
        mut sample_matter: impl FnMut(i32, i32) -> CosmoMatter,
    ) {
        self.origin_x = origin_x;
        self.origin_y = origin_y;
        let prof = quality.profile();
        let w = self.width;
        let h = self.height;

        // Pass 1: sunlight column penetration + material transmittance + emissive base.
        for lx in 0..w {
            let mut sun_strength = 1.0f32;
            let mut roof_seen = false;
            for ly in 0..h {
                let m = sample_matter(origin_x + lx as i32, origin_y + ly as i32);
                let app = material_appearance(m);
                let trans = f32::from(app.transmittance) / 255.0;
                let mut flags = 0u8;
                if m == CosmoMatter::Water {
                    flags |= LIGHT_FLAG_SUBMERGED;
                }
                if app.emission[0] > 0 || app.emission[1] > 0 || app.emission[2] > 0 {
                    flags |= LIGHT_FLAG_EMISSIVE;
                }
                if prof.shadows_enabled && roof_seen {
                    flags |= LIGHT_FLAG_SHADOWED;
                } else if sun_strength > 0.25 {
                    flags |= LIGHT_FLAG_SUNLIT;
                }
                let r = (f32::from(self.ambient_rgb[0]) * sun_strength.max(0.22)
                    + f32::from(app.emission[0]) * 0.9)
                    .clamp(0.0, 255.0) as u32;
                let g = (f32::from(self.ambient_rgb[1]) * sun_strength.max(0.22)
                    + f32::from(app.emission[1]) * 0.9)
                    .clamp(0.0, 255.0) as u32;
                let b = (f32::from(self.ambient_rgb[2]) * sun_strength.max(0.26)
                    + f32::from(app.emission[2]) * 0.9)
                    .clamp(0.0, 255.0) as u32;
                self.packed_rgba[ly * w + lx] = r | (g << 8) | (b << 16) | (u32::from(flags) << 24);

                if trans < 0.15 {
                    roof_seen = true;
                    sun_strength *= 0.25;
                } else {
                    sun_strength = (sun_strength * (0.45 + trans * 0.55)).max(0.08);
                }
            }
        }

        // Pass 2: local flickering RGB lights with bounded radius & distance attenuation.
        let max_r = f32::from(prof.light_radius_max);
        for src in lights {
            let rad = src.radius.clamp(1.0, max_r);
            let flicker = 1.0 + (time_secs * 9.3 + src.phase).sin() * src.flicker_amp;
            let inten = (src.intensity * flicker).max(0.0);
            let min_lx = ((src.x - rad).floor() as i32 - origin_x).max(0) as usize;
            let max_lx = (((src.x + rad).ceil() as i32 - origin_x).min(w as i32 - 1)).max(0) as usize;
            let min_ly = ((src.y - rad).floor() as i32 - origin_y).max(0) as usize;
            let max_ly = (((src.y + rad).ceil() as i32 - origin_y).min(h as i32 - 1)).max(0) as usize;
            if min_lx > max_lx || min_ly > max_ly {
                continue;
            }
            for ly in min_ly..=max_ly {
                let wy = (origin_y + ly as i32) as f32 + 0.5;
                let dy = wy - src.y;
                for lx in min_lx..=max_lx {
                    let wx = (origin_x + lx as i32) as f32 + 0.5;
                    let dx = wx - src.x;
                    let dist = (dx * dx + dy * dy).sqrt();
                    if dist >= rad {
                        continue;
                    }
                    let att = (1.0 - dist / rad).powi(2) * inten;
                    let idx = ly * w + lx;
                    let cur = self.packed_rgba[idx];
                    let r = ((cur & 0xff) as f32 + f32::from(src.r) * att).clamp(0.0, 255.0) as u32;
                    let g = (((cur >> 8) & 0xff) as f32 + f32::from(src.g) * att).clamp(0.0, 255.0) as u32;
                    let b = (((cur >> 16) & 0xff) as f32 + f32::from(src.b) * att).clamp(0.0, 255.0) as u32;
                    let flags = cur & 0xff00_0000;
                    self.packed_rgba[idx] = r | (g << 8) | (b << 16) | flags;
                }
            }
        }
        self.dirty = false;
    }
}

/// Weather state driving GPU particle emitters and atmospheric scattering tints.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum WeatherKind {
    Clear = 0,
    Rain = 1,
    Snow = 2,
    Ashfall = 3,
    SporeMist = 4,
}

/// Zero-allocation SoA particle system ready for single-pass instanced Vulkan upload.
pub struct LumenParticleSystem2D {
    capacity: usize,
    active: usize,
    x: Vec<f32>,
    y: Vec<f32>,
    vx: Vec<f32>,
    vy: Vec<f32>,
    ax: Vec<f32>,
    ay: Vec<f32>,
    size: Vec<f32>,
    life: Vec<f32>,
    max_life: Vec<f32>,
    rgba: Vec<[f32; 4]>,
    flags: Vec<u32>,
    rng: u64,
}

impl LumenParticleSystem2D {
    pub const MAX_CAPACITY: usize = 8192;

    pub fn new(capacity: usize) -> Self {
        let cap = capacity.clamp(64, Self::MAX_CAPACITY);
        Self {
            capacity: cap,
            active: 0,
            x: vec![0.0; cap],
            y: vec![0.0; cap],
            vx: vec![0.0; cap],
            vy: vec![0.0; cap],
            ax: vec![0.0; cap],
            ay: vec![0.0; cap],
            size: vec![0.2; cap],
            life: vec![0.0; cap],
            max_life: vec![1.0; cap],
            rgba: vec![[1.0, 1.0, 1.0, 1.0]; cap],
            flags: vec![FX_FLAG_PARTICLE; cap],
            rng: 0x4C55_4D45_4E5F_3032,
        }
    }

    pub fn active_count(&self) -> usize {
        self.active
    }

    pub fn clear(&mut self) {
        self.active = 0;
    }

    #[inline]
    fn rand01(&mut self) -> f32 {
        let mut z = self.rng;
        z ^= z << 13;
        z ^= z >> 7;
        z ^= z << 17;
        self.rng = z;
        ((z >> 40) as f32) / ((1u32 << 24) as f32)
    }

    #[allow(clippy::too_many_arguments)]
    pub fn spawn(
        &mut self,
        x: f32,
        y: f32,
        vx: f32,
        vy: f32,
        ax: f32,
        ay: f32,
        size: f32,
        life: f32,
        rgba: [f32; 4],
        flags: u32,
    ) -> bool {
        if self.active >= self.capacity {
            return false;
        }
        let i = self.active;
        self.active += 1;
        self.x[i] = x;
        self.y[i] = y;
        self.vx[i] = vx;
        self.vy[i] = vy;
        self.ax[i] = ax;
        self.ay[i] = ay;
        self.size[i] = size.max(0.05);
        self.life[i] = life.max(0.05);
        self.max_life[i] = life.max(0.05);
        self.rgba[i] = rgba;
        self.flags[i] = flags | FX_FLAG_PARTICLE;
        true
    }

    pub fn emit_impact_sparks(&mut self, x: f32, y: f32, count: usize, rgba: [f32; 4], emissive: bool) {
        let fl = if emissive { FX_FLAG_EMISSIVE_GLOW } else { 0 };
        for _ in 0..count {
            let a = self.rand01() * core::f32::consts::TAU;
            let spd = 4.0 + self.rand01() * 10.0;
            let sz = 0.14 + self.rand01() * 0.14;
            let lf = 0.25 + self.rand01() * 0.25;
            if !self.spawn(x, y, a.cos() * spd, a.sin() * spd - 2.0, 0.0, 22.0, sz, lf, rgba, fl) {
                break;
            }
        }
    }

    pub fn emit_weapon_trail(&mut self, x: f32, y: f32, dir_x: f32, dir_y: f32, rgba: [f32; 4]) {
        self.spawn(
            x,
            y,
            dir_x * 1.2,
            dir_y * 1.2,
            0.0,
            0.0,
            0.34,
            0.16,
            rgba,
            FX_FLAG_WEAPON_TRAIL | FX_FLAG_EMISSIVE_GLOW,
        );
    }

    pub fn emit_waterfall_mist(&mut self, x: f32, y: f32, count: usize) {
        for _ in 0..count {
            let px = x + (self.rand01() - 0.5) * 0.8;
            let vx = (self.rand01() - 0.5) * 1.8;
            let vy = -1.2 - self.rand01() * 1.6;
            let sz = 0.32 + self.rand01() * 0.24;
            let lf = 0.55 + self.rand01() * 0.45;
            if !self.spawn(
                px,
                y,
                vx,
                vy,
                0.0,
                -0.4,
                sz,
                lf,
                [0.78, 0.88, 0.96, 0.42],
                FX_FLAG_VOLUMETRIC_FOG,
            ) {
                break;
            }
        }
    }

    pub fn emit_weather(
        &mut self,
        weather: WeatherKind,
        cam_x: f32,
        cam_y: f32,
        view_w_tiles: f32,
        count: usize,
        mut is_roofed: impl FnMut(i32, i32) -> bool,
    ) {
        if weather == WeatherKind::Clear {
            return;
        }
        let (vy_base, rgba, size, flags) = match weather {
            WeatherKind::Rain => (22.0, [0.58, 0.76, 0.96, 0.55], 0.14, 0),
            WeatherKind::Snow => (3.8, [0.92, 0.95, 1.0, 0.78], 0.18, 0),
            WeatherKind::Ashfall => (2.6, [0.68, 0.44, 0.34, 0.65], 0.16, FX_FLAG_EMISSIVE_GLOW),
            WeatherKind::SporeMist => (1.1, [0.46, 0.92, 0.62, 0.45], 0.22, FX_FLAG_EMISSIVE_GLOW),
            WeatherKind::Clear => return,
        };
        for _ in 0..count {
            let sx = cam_x + (self.rand01() - 0.5) * view_w_tiles;
            let sy = cam_y - 12.0 - self.rand01() * 6.0;
            if is_roofed(sx.floor() as i32, sy.floor() as i32) {
                continue;
            }
            let drift = (self.rand01() - 0.5) * if weather == WeatherKind::Rain { 2.5 } else { 1.4 };
            if !self.spawn(sx, sy, drift, vy_base, 0.0, 0.0, size, 1.6, rgba, flags) {
                break;
            }
        }
    }

    /// Advance all live particles in place using swap-remove (zero heap allocation).
    pub fn step(&mut self, dt: f32) {
        let clamped_dt = dt.clamp(0.0, 0.05);
        let mut i = 0usize;
        while i < self.active {
            self.life[i] -= clamped_dt;
            if self.life[i] <= 0.0 {
                let last = self.active - 1;
                self.active = last;
                if i != last {
                    self.x[i] = self.x[last];
                    self.y[i] = self.y[last];
                    self.vx[i] = self.vx[last];
                    self.vy[i] = self.vy[last];
                    self.ax[i] = self.ax[last];
                    self.ay[i] = self.ay[last];
                    self.size[i] = self.size[last];
                    self.life[i] = self.life[last];
                    self.max_life[i] = self.max_life[last];
                    self.rgba[i] = self.rgba[last];
                    self.flags[i] = self.flags[last];
                }
                continue;
            }
            self.vx[i] += self.ax[i] * clamped_dt;
            self.vy[i] += self.ay[i] * clamped_dt;
            self.x[i] += self.vx[i] * clamped_dt;
            self.y[i] += self.vy[i] * clamped_dt;
            i += 1;
        }
    }

    /// Pack live particles into `lumen_quad` instance format (`16 floats + 1 u32 flag` per quad).
    pub fn encode_quads(
        &self,
        origin_x: f32,
        origin_y: f32,
        tile_pitch_px: f32,
        max_quads: usize,
        out_floats: &mut Vec<f32>,
        out_flags: &mut Vec<i32>,
    ) -> usize {
        let n = self.active.min(max_quads);
        out_floats.reserve(n * 16);
        out_flags.reserve(n);
        for i in 0..n {
            let sx = (self.x[i] - origin_x) * tile_pitch_px;
            let sy = (self.y[i] - origin_y) * tile_pitch_px;
            let half = self.size[i] * tile_pitch_px * 0.5;
            let alpha_fade = (self.life[i] / self.max_life[i]).clamp(0.0, 1.0);
            let c = self.rgba[i];
            let a = c[3] * alpha_fade;
            // rect_px, uv_rect, color_top, color_bot
            out_floats.extend_from_slice(&[
                sx - half,
                sy - half,
                sx + half,
                sy + half,
                0.0,
                0.0,
                1.0,
                1.0,
                c[0],
                c[1],
                c[2],
                a,
                c[0],
                c[1],
                c[2],
                a,
            ]);
            out_flags.push(self.flags[i] as i32);
        }
        n
    }
}
