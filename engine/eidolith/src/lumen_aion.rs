//! LUMEN II AION — Capability-based Vulkan-ready rendering pipeline upgrade.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.
//! Zero dependency on simulation/worldforge/neural modules so `renderer-only`
//! builds compile lean without idle simulation allocations.
//!
//! Matches `native/lumen/shaders/lumen_quad.{vert,frag}` exactly:
//! - 68-byte `LumenQuadInstance`
//! - Additive FX flag bits (`1<<8 .. 1<<16`) with automatic low-cost fallbacks.

#![forbid(unsafe_code)]

use std::collections::BTreeMap;

// Legacy LUMEN II FX bits preserved verbatim.
pub const AION_FX_EMISSIVE_GLOW: u32 = 1 << 8;
pub const AION_FX_WATER_REFRACT_REFLECT: u32 = 1 << 9;
pub const AION_FX_VOLUMETRIC_FOG: u32 = 1 << 10;
pub const AION_FX_WEAPON_TRAIL: u32 = 1 << 11;
pub const AION_FX_PARTICLE: u32 = 1 << 12;
// Additive AION FX bits.
pub const AION_FX_SHADOW_OCCLUDED: u32 = 1 << 13;
pub const AION_FX_PLANAR_REFLECTION: u32 = 1 << 14;
pub const AION_FX_LAYERED_PARALLAX_FOG: u32 = 1 << 15;
pub const AION_FX_POST_TONEMAP: u32 = 1 << 16;

/// Exact 68-byte instance struct matching `native/lumen/shaders/lumen_quad.vert`.
#[repr(C)]
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct LumenQuadInstance {
    pub x0: f32,
    pub y0: f32,
    pub x1: f32,
    pub y1: f32,
    pub u0: f32,
    pub v0: f32,
    pub u1: f32,
    pub v1: f32,
    pub tr: f32,
    pub tg: f32,
    pub tb: f32,
    pub ta: f32,
    pub br: f32,
    pub bg: f32,
    pub bb: f32,
    pub ba: f32,
    pub flags: u32,
}

/// Independent feature toggles & quality controls coordinated with AEGIS.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct LumenFeatureConfig {
    pub quality_tier: u8, // 0=Low, 1=Medium, 2=High, 3=Ultra
    pub dynamic_lights: bool,
    pub shadows: bool,
    pub layered_fog_weather: bool,
    pub water_reflections: bool,
    pub gpu_particles: bool,
    pub parallax: bool,
    pub env_blending: bool,
    pub sprite_batching: bool,
    pub animation_blending: bool,
    pub streamed_textures: bool,
    pub post_processing: bool,
}

impl Default for LumenFeatureConfig {
    fn default() -> Self {
        Self {
            quality_tier: 2,
            dynamic_lights: true,
            shadows: true,
            layered_fog_weather: true,
            water_reflections: true,
            gpu_particles: true,
            parallax: true,
            env_blending: true,
            sprite_batching: true,
            animation_blending: true,
            streamed_textures: true,
            post_processing: true,
        }
    }
}

/// Optional post-processing parameters (falls back to clean bypass when disabled).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct PostProcessConfig {
    pub bloom_threshold: f32,
    pub bloom_intensity: f32,
    pub exposure: f32,
    pub vignette: f32,
}

impl Default for PostProcessConfig {
    fn default() -> Self {
        Self {
            bloom_threshold: 0.78,
            bloom_intensity: 0.25,
            exposure: 1.0,
            vignette: 0.18,
        }
    }
}

/// World-anchored regional environment weights (never flips on an isolated tile sample).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct EnvWeights {
    pub coastal: f32,
    pub highland: f32,
    pub arid: f32,
    pub cavern: f32,
    pub thermal: f32,
}

impl Default for EnvWeights {
    fn default() -> Self {
        Self {
            coastal: 0.25,
            highland: 0.50,
            arid: 0.25,
            cavern: 0.0,
            thermal: 0.0,
        }
    }
}

/// Smooth regional kernel with wide spatial footprint and interrupted-blend continuity.
#[derive(Debug, Clone)]
pub struct RegionalEnvironmentKernel {
    pub current: EnvWeights,
    velocity: [f32; 5],
    blend_rate: f32,
}

impl RegionalEnvironmentKernel {
    pub fn new(initial: EnvWeights, blend_rate: f32) -> Self {
        Self {
            current: initial,
            velocity: [0.0; 5],
            blend_rate: blend_rate.clamp(0.01, 0.25),
        }
    }

    /// Average a coarse regional window so an isolated 1-tile anomaly cannot flip the skyline.
    pub fn sample_weighted_window(samples: &[EnvWeights]) -> EnvWeights {
        if samples.is_empty() {
            return EnvWeights::default();
        }
        let n = samples.len() as f32;
        let mut out = EnvWeights { coastal: 0.0, highland: 0.0, arid: 0.0, cavern: 0.0, thermal: 0.0 };
        for s in samples {
            out.coastal += s.coastal;
            out.highland += s.highland;
            out.arid += s.arid;
            out.cavern += s.cavern;
            out.thermal += s.thermal;
        }
        out.coastal /= n;
        out.highland /= n;
        out.arid /= n;
        out.cavern /= n;
        out.thermal /= n;
        out
    }

    /// Critically-damped smooth step handling interrupted blends & direction reversals cleanly.
    pub fn step_toward(&mut self, target: EnvWeights, dt_secs: f32) -> EnvWeights {
        let dt = dt_secs.clamp(0.0, 0.1);
        let stiffness = 4.0 + self.blend_rate * 24.0;
        let damping = 2.0 * stiffness.sqrt();
        let cur = [
            self.current.coastal,
            self.current.highland,
            self.current.arid,
            self.current.cavern,
            self.current.thermal,
        ];
        let tgt = [
            target.coastal,
            target.highland,
            target.arid,
            target.cavern,
            target.thermal,
        ];
        let mut next = [0.0f32; 5];
        for i in 0..5 {
            let acc = (tgt[i] - cur[i]) * stiffness - self.velocity[i] * damping;
            self.velocity[i] += acc * dt;
            next[i] = (cur[i] + self.velocity[i] * dt).clamp(0.0, 1.0);
        }
        self.current = EnvWeights {
            coastal: next[0],
            highland: next[1],
            arid: next[2],
            cavern: next[3],
            thermal: next[4],
        };
        self.current
    }
}

/// Animation crossfade controller supporting interrupted blends and reverse playback.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct AnimationBlender {
    pub clip_a: u16,
    pub clip_b: u16,
    pub phase_a: f32,
    pub phase_b: f32,
    pub blend_alpha: f32, // 0=clip_a, 1=clip_b
    pub blend_speed: f32,
    pub reverse: bool,
}

impl AnimationBlender {
    pub fn new(initial_clip: u16) -> Self {
        Self {
            clip_a: initial_clip,
            clip_b: initial_clip,
            phase_a: 0.0,
            phase_b: 0.0,
            blend_alpha: 0.0,
            blend_speed: 4.0,
            reverse: false,
        }
    }

    pub fn transition_to(&mut self, next_clip: u16, speed: f32) {
        if next_clip == self.clip_b {
            return;
        }
        // Keep current dominant pose without snapping on interrupted transition!
        if self.blend_alpha >= 0.5 {
            self.clip_a = self.clip_b;
            self.phase_a = self.phase_b;
            self.blend_alpha = 1.0 - self.blend_alpha;
        }
        self.clip_b = next_clip;
        self.blend_speed = speed.max(0.5);
    }

    pub fn step(&mut self, dt_secs: f32) {
        let dir = if self.reverse { -1.0 } else { 1.0 };
        let dt = dt_secs.clamp(0.0, 0.1);
        self.phase_a = (self.phase_a + dir * dt).rem_euclid(1.0);
        self.phase_b = (self.phase_b + dir * dt).rem_euclid(1.0);
        if self.clip_a != self.clip_b {
            self.blend_alpha = (self.blend_alpha + dt * self.blend_speed).clamp(0.0, 1.0);
            if self.blend_alpha >= 1.0 {
                self.clip_a = self.clip_b;
                self.phase_a = self.phase_b;
                self.blend_alpha = 0.0;
            }
        }
    }
}

/// Streamed texture cache enforcing memory & per-frame upload budgets + resource-loss recovery.
pub struct StreamedTextureCache {
    max_resident_bytes: usize,
    max_upload_bytes_per_frame: usize,
    uploaded_this_frame: usize,
    resident_bytes: usize,
    generation: u64,
    access_clock: u64,
    entries: BTreeMap<u32, (usize, u64, u64)>, // tex_id -> (bytes, last_access, gen)
    pub evictions: u64,
    pub deferred_uploads: u64,
    pub resource_losses: u64,
}

impl StreamedTextureCache {
    pub fn new(max_resident_bytes: usize, max_upload_bytes_per_frame: usize) -> Self {
        Self {
            max_resident_bytes: max_resident_bytes.max(1024),
            max_upload_bytes_per_frame: max_upload_bytes_per_frame.max(1024),
            uploaded_this_frame: 0,
            resident_bytes: 0,
            generation: 1,
            access_clock: 0,
            entries: BTreeMap::new(),
            evictions: 0,
            deferred_uploads: 0,
            resource_losses: 0,
        }
    }

    pub fn begin_frame(&mut self) {
        self.uploaded_this_frame = 0;
    }

    pub fn generation(&self) -> u64 {
        self.generation
    }

    pub fn resident_bytes(&self) -> usize {
        self.resident_bytes
    }

    pub fn uploaded_this_frame(&self) -> usize {
        self.uploaded_this_frame
    }

    pub fn is_resident(&self, tex_id: u32) -> bool {
        self.entries
            .get(&tex_id)
            .map_or(false, |&(_, _, g)| g == self.generation)
    }

    /// Request texture upload within per-frame upload & residency caps. Returns `true` if resident.
    pub fn ensure_texture(&mut self, tex_id: u32, byte_size: usize) -> bool {
        if self.is_resident(tex_id) {
            self.access_clock += 1;
            if let Some(e) = self.entries.get_mut(&tex_id) {
                e.1 = self.access_clock;
            }
            return true;
        }
        if byte_size > self.max_resident_bytes
            || self.uploaded_this_frame.saturating_add(byte_size) > self.max_upload_bytes_per_frame
        {
            self.deferred_uploads += 1;
            return false; // Fallback placeholder used cleanly this frame.
        }
        while self.resident_bytes.saturating_add(byte_size) > self.max_resident_bytes {
            let victim = self
                .entries
                .iter()
                .min_by_key(|(_, (_, clk, _))| *clk)
                .map(|(&id, _)| id);
            let Some(vid) = victim else { break };
            if let Some((vb, _, _)) = self.entries.remove(&vid) {
                self.resident_bytes = self.resident_bytes.saturating_sub(vb);
                self.evictions += 1;
            }
        }
        self.access_clock += 1;
        self.entries.insert(tex_id, (byte_size, self.access_clock, self.generation));
        self.resident_bytes = self.resident_bytes.saturating_add(byte_size);
        self.uploaded_this_frame = self.uploaded_this_frame.saturating_add(byte_size);
        true
    }

    /// Handle Vulkan device/surface loss: invalidate generation & reclaim zero-leak tracking.
    pub fn handle_resource_loss(&mut self) {
        self.entries.clear();
        self.resident_bytes = 0;
        self.uploaded_this_frame = 0;
        self.generation = self.generation.saturating_add(1);
        self.resource_losses = self.resource_losses.saturating_add(1);
    }
}

/// Sprite draw request subject to frustum culling & batch sorting.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct SpriteSubmission {
    pub tex_id: u32,
    pub layer: u8,
    pub x: f32,
    pub y: f32,
    pub w: f32,
    pub h: f32,
    pub rgba: [f32; 4],
    pub flags: u32,
}

/// Dynamic point light input for shadow-occluded lighting.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct AionLight {
    pub x: f32,
    pub y: f32,
    pub radius: f32,
    pub rgb: [f32; 3],
    pub intensity: f32,
}

/// Stats returned by `LumenAionPipeline::build_frame_packets`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct LumenFrameStats {
    pub total_quads: usize,
    pub draw_batches: usize,
    pub culled_sprites: usize,
    pub shadowed_quads: usize,
    pub reflection_quads: usize,
    pub parallax_quads: usize,
    pub transient_bytes_used: usize,
    pub upload_bytes_used: usize,
    pub resident_texture_bytes: usize,
    pub fallbacks_used: u32,
}

/// Reusable zero-churn frame packet builder coordinated with AEGIS & Vulkan probes.
pub struct LumenAionPipeline {
    pub config: LumenFeatureConfig,
    pub post_fx: PostProcessConfig,
    pub env_kernel: RegionalEnvironmentKernel,
    pub textures: StreamedTextureCache,
    pub max_transient_quads: usize,
    pub viewport_w: u32,
    pub viewport_h: u32,
    pub orientation_deg: u16,
    lights: Vec<AionLight>,
    sprites: Vec<SpriteSubmission>,
    quad_scratch: Vec<LumenQuadInstance>,
    pub resize_count: u64,
    pub last_stats: LumenFrameStats,
}

impl LumenAionPipeline {
    pub fn new(
        viewport_w: u32,
        viewport_h: u32,
        max_transient_quads: usize,
        max_tex_bytes: usize,
        max_upload_bytes_per_frame: usize,
    ) -> Self {
        let cap = max_transient_quads.clamp(64, 16_384);
        Self {
            config: LumenFeatureConfig::default(),
            post_fx: PostProcessConfig::default(),
            env_kernel: RegionalEnvironmentKernel::new(EnvWeights::default(), 0.08),
            textures: StreamedTextureCache::new(max_tex_bytes, max_upload_bytes_per_frame),
            max_transient_quads: cap,
            viewport_w: viewport_w.max(1),
            viewport_h: viewport_h.max(1),
            orientation_deg: 0,
            lights: Vec::with_capacity(32),
            sprites: Vec::with_capacity(256),
            quad_scratch: Vec::with_capacity(cap),
            resize_count: 0,
            last_stats: LumenFrameStats::default(),
        }
    }

    pub fn handle_resize(&mut self, w: u32, h: u32, orientation_deg: u16) {
        self.viewport_w = w.max(1);
        self.viewport_h = h.max(1);
        self.orientation_deg = orientation_deg % 360;
        self.resize_count = self.resize_count.saturating_add(1);
    }

    pub fn handle_resource_loss(&mut self) {
        self.textures.handle_resource_loss();
        self.quad_scratch.clear();
    }

    pub fn clear_submissions(&mut self) {
        self.lights.clear();
        self.sprites.clear();
        self.textures.begin_frame();
    }

    pub fn submit_light(&mut self, light: AionLight) {
        if self.lights.len() < 64 {
            self.lights.push(light);
        }
    }

    pub fn submit_sprite(&mut self, sprite: SpriteSubmission) {
        if self.sprites.len() < self.max_transient_quads {
            self.sprites.push(sprite);
        }
    }

    pub fn lights(&self) -> &[AionLight] {
        &self.lights
    }

    pub fn last_quads(&self) -> &[LumenQuadInstance] {
        &self.quad_scratch
    }

    /// Build bounded, frustum-culled, state-sorted quad packets with explicit feature toggles
    /// and world-anchored parallax & reflection geometry.
    pub fn build_frame_packets(
        &mut self,
        cam_world_x: f32,
        cam_world_y: f32,
        target_env: EnvWeights,
        water_surface_y: Option<f32>,
        occluder_rects: &[(f32, f32, f32, f32)],
        dt_secs: f32,
    ) -> &[LumenQuadInstance] {
        self.quad_scratch.clear();
        let mut stats = LumenFrameStats::default();
        let vw = self.viewport_w as f32;
        let vh = self.viewport_h as f32;

        // Smooth regional environment blending (skyline never flips from 1-tile spike).
        let env = if self.config.env_blending {
            self.env_kernel.step_toward(target_env, dt_secs)
        } else {
            stats.fallbacks_used += 1;
            self.env_kernel.current
        };

        // 1. Sky backdrop gradient modulated by blended environment weights.
        let sky_top = [
            (0.08 * env.coastal + 0.14 * env.highland + 0.28 * env.arid + 0.04 * env.cavern + 0.26 * env.thermal).clamp(0.02, 0.9),
            (0.18 * env.coastal + 0.24 * env.highland + 0.20 * env.arid + 0.06 * env.cavern + 0.08 * env.thermal).clamp(0.02, 0.9),
            (0.38 * env.coastal + 0.36 * env.highland + 0.18 * env.arid + 0.10 * env.cavern + 0.08 * env.thermal).clamp(0.02, 0.9),
            1.0,
        ];
        let sky_bot = [
            (sky_top[0] * 0.55 + 0.08).clamp(0.0, 1.0),
            (sky_top[1] * 0.65 + 0.10).clamp(0.0, 1.0),
            (sky_top[2] * 0.72 + 0.14).clamp(0.0, 1.0),
            1.0,
        ];
        let post_bit = if self.config.post_processing && self.config.quality_tier >= 1 {
            AION_FX_POST_TONEMAP
        } else {
            if self.config.post_processing {
                stats.fallbacks_used += 1;
            }
            0
        };
        self.push_quad(LumenQuadInstance {
            x0: 0.0, y0: 0.0, x1: vw, y1: vh,
            u0: 0.0, v0: 0.0, u1: 1.0, v1: 1.0,
            tr: sky_top[0], tg: sky_top[1], tb: sky_top[2], ta: sky_top[3],
            br: sky_bot[0], bg: sky_bot[1], bb: sky_bot[2], ba: sky_bot[3],
            flags: post_bit,
        });

        // 2. World-anchored multi-layer parallax ridges (no screen-space swim!).
        if self.config.parallax {
            for layer in 0..3u32 {
                let factor = 0.15 + (layer as f32) * 0.22;
                let span = 64.0 + (layer as f32) * 16.0;
                let offset = -(cam_world_x * factor).rem_euclid(span);
                let base_y = vh * (0.48 + layer as f32 * 0.10);
                let mut x = offset - span;
                let fog_bit = if self.config.layered_fog_weather && self.config.quality_tier >= 1 {
                    AION_FX_LAYERED_PARALLAX_FOG
                } else {
                    0
                };
                while x < vw + span && self.quad_scratch.len() < self.max_transient_quads {
                    let tile_idx = ((x - offset + cam_world_x * factor) / span).floor() as i32;
                    let h = 28.0 + ((tile_idx.wrapping_mul(17) + layer as i32 * 7).rem_euclid(24)) as f32;
                    let shade = 0.16 + (layer as f32) * 0.07;
                    self.push_quad(LumenQuadInstance {
                        x0: x, y0: base_y - h, x1: x + span + 0.5, y1: vh,
                        u0: 0.0, v0: 0.0, u1: 1.0, v1: 1.0,
                        tr: shade + sky_top[0] * 0.25, tg: shade + sky_top[1] * 0.25, tb: shade + sky_top[2] * 0.35, ta: 1.0,
                        br: shade * 0.6, bg: shade * 0.65, bb: shade * 0.78, ba: 1.0,
                        flags: fog_bit | post_bit,
                    });
                    stats.parallax_quads += 1;
                    x += span;
                }
            }
        } else {
            stats.fallbacks_used += 1;
        }

        // 3. Frustum-culled & batch-sorted sprites with shadow occlusion.
        let mut draw_list: Vec<SpriteSubmission> = Vec::with_capacity(self.sprites.len());
        for &sp in &self.sprites {
            let sx = sp.x - cam_world_x;
            let sy = sp.y - cam_world_y;
            if sx + sp.w < 0.0 || sx > vw || sy + sp.h < 0.0 || sy > vh {
                stats.culled_sprites += 1;
                continue;
            }
            draw_list.push(sp);
        }
        if self.config.sprite_batching {
            draw_list.sort_unstable_by_key(|s| (s.layer, s.tex_id));
        }

        let mut last_batch_key: Option<(u8, u32)> = None;
        for sp in &draw_list {
            let key = (sp.layer, sp.tex_id);
            if last_batch_key != Some(key) {
                stats.draw_batches += 1;
                last_batch_key = Some(key);
            }
            let resident = !self.config.streamed_textures || self.textures.ensure_texture(sp.tex_id, 4096);
            let mut rgb = [sp.rgba[0], sp.rgba[1], sp.rgba[2]];
            let mut fx = sp.flags | post_bit;

            if self.config.dynamic_lights {
                let cx = sp.x + sp.w * 0.5;
                let cy = sp.y + sp.h * 0.5;
                let mut lit = [0.22f32, 0.24, 0.28];
                let mut occluded = false;
                for l in &self.lights {
                    let dx = cx - l.x;
                    let dy = cy - l.y;
                    let dist = (dx * dx + dy * dy).sqrt();
                    if dist >= l.radius {
                        continue;
                    }
                    let blocked = self.config.shadows && self.config.quality_tier >= 1 && occluder_rects.iter().any(|&r| segment_hits_rect(l.x, l.y, cx, cy, r));
                    if blocked {
                        occluded = true;
                    } else {
                        let att = (1.0 - dist / l.radius).powi(2) * l.intensity;
                        lit[0] += l.rgb[0] * att;
                        lit[1] += l.rgb[1] * att;
                        lit[2] += l.rgb[2] * att;
                    }
                }
                if occluded {
                    fx |= AION_FX_SHADOW_OCCLUDED;
                    stats.shadowed_quads += 1;
                }
                rgb[0] = (rgb[0] * lit[0]).clamp(0.0, 1.0);
                rgb[1] = (rgb[1] * lit[1]).clamp(0.0, 1.0);
                rgb[2] = (rgb[2] * lit[2]).clamp(0.0, 1.0);
            }
            if !resident {
                stats.fallbacks_used += 1;
            }
            let sx = sp.x - cam_world_x;
            let sy = sp.y - cam_world_y;
            self.push_quad(LumenQuadInstance {
                x0: sx, y0: sy, x1: sx + sp.w, y1: sy + sp.h,
                u0: 0.0, v0: 0.0, u1: 1.0, v1: 1.0,
                tr: rgb[0], tg: rgb[1], tb: rgb[2], ta: sp.rgba[3],
                br: rgb[0] * 0.9, bg: rgb[1] * 0.9, bb: rgb[2] * 0.9, ba: sp.rgba[3],
                flags: fx,
            });
        }

        // 4. Planar water reflections (mirrored across water surface Y).
        if let Some(wy_world) = water_surface_y {
            let wy = wy_world - cam_world_y;
            if wy < vh {
                if self.config.water_reflections && self.config.quality_tier >= 2 {
                    for sp in &draw_list {
                        let sy = sp.y - cam_world_y;
                        if sy + sp.h <= wy {
                            let sx = sp.x - cam_world_x;
                            let ry0 = wy + (wy - (sy + sp.h));
                            let ry1 = ry0 + sp.h;
                            self.push_quad(LumenQuadInstance {
                                x0: sx, y0: ry0, x1: sx + sp.w, y1: ry1,
                                u0: 0.0, v0: 1.0, u1: 1.0, v1: 0.0,
                                tr: sp.rgba[0] * 0.55, tg: sp.rgba[1] * 0.72, tb: sp.rgba[2] * 0.88, ta: 0.42,
                                br: sp.rgba[0] * 0.35, bg: sp.rgba[1] * 0.55, bb: sp.rgba[2] * 0.75, ba: 0.12,
                                flags: AION_FX_WATER_REFRACT_REFLECT | AION_FX_PLANAR_REFLECTION | post_bit,
                            });
                            stats.reflection_quads += 1;
                        }
                    }
                } else {
                    stats.fallbacks_used += 1;
                    self.push_quad(LumenQuadInstance {
                        x0: 0.0, y0: wy.max(0.0), x1: vw, y1: vh,
                        u0: 0.0, v0: 0.0, u1: 1.0, v1: 1.0,
                        tr: 0.12, tg: 0.34, tb: 0.54, ta: 0.55,
                        br: 0.06, bg: 0.18, bb: 0.36, ba: 0.75,
                        flags: post_bit,
                    });
                }
            }
        }

        // 5. Layered atmospheric fog band.
        if self.config.layered_fog_weather && self.config.quality_tier >= 1 {
            self.push_quad(LumenQuadInstance {
                x0: 0.0, y0: vh * 0.65, x1: vw, y1: vh,
                u0: 0.0, v0: 0.0, u1: 1.0, v1: 1.0,
                tr: sky_bot[0], tg: sky_bot[1], tb: sky_bot[2], ta: 0.05,
                br: sky_bot[0], bg: sky_bot[1], bb: sky_bot[2], ba: 0.28,
                flags: AION_FX_VOLUMETRIC_FOG | post_bit,
            });
        }

        if stats.draw_batches == 0 && !self.quad_scratch.is_empty() {
            stats.draw_batches = 1;
        }
        stats.total_quads = self.quad_scratch.len();
        stats.transient_bytes_used = self.quad_scratch.len() * std::mem::size_of::<LumenQuadInstance>();
        stats.upload_bytes_used = self.textures.uploaded_this_frame();
        stats.resident_texture_bytes = self.textures.resident_bytes();
        self.last_stats = stats;
        &self.quad_scratch
    }

    fn push_quad(&mut self, q: LumenQuadInstance) {
        if self.quad_scratch.len() < self.max_transient_quads {
            self.quad_scratch.push(q);
        }
    }

    /// Deterministic CPU reference rasterizer for engine-only headless pixel & seam proofs.
    pub fn rasterize_reference_rgba(&self) -> Vec<u8> {
        let w = self.viewport_w as usize;
        let h = self.viewport_h as usize;
        let mut img = vec![0u8; w * h * 4];
        for q in &self.quad_scratch {
            let x0 = (q.x0.floor() as i32).clamp(0, w as i32) as usize;
            let x1 = (q.x1.ceil() as i32).clamp(0, w as i32) as usize;
            let y0 = (q.y0.floor() as i32).clamp(0, h as i32) as usize;
            let y1 = (q.y1.ceil() as i32).clamp(0, h as i32) as usize;
            let dy = (y1.saturating_sub(y0)).max(1) as f32;
            for y in y0..y1 {
                let t = (y - y0) as f32 / dy;
                let sr = q.tr + (q.br - q.tr) * t;
                let sg = q.tg + (q.bg - q.tg) * t;
                let sb = q.tb + (q.bb - q.tb) * t;
                let sa = (q.ta + (q.ba - q.ta) * t).clamp(0.0, 1.0);
                for x in x0..x1 {
                    let i = (y * w + x) * 4;
                    let dr = f32::from(img[i]) / 255.0;
                    let dg = f32::from(img[i + 1]) / 255.0;
                    let db = f32::from(img[i + 2]) / 255.0;
                    let mut rr = sr * sa + dr * (1.0 - sa);
                    let mut rg = sg * sa + dg * (1.0 - sa);
                    let mut rb = sb * sa + db * (1.0 - sa);
                    if (q.flags & AION_FX_POST_TONEMAP) != 0 {
                        rr = rr / (1.0 + rr * 0.25);
                        rg = rg / (1.0 + rg * 0.25);
                        rb = rb / (1.0 + rb * 0.25);
                    }
                    img[i] = (rr.clamp(0.0, 1.0) * 255.0) as u8;
                    img[i + 1] = (rg.clamp(0.0, 1.0) * 255.0) as u8;
                    img[i + 2] = (rb.clamp(0.0, 1.0) * 255.0) as u8;
                    img[i + 3] = 255;
                }
            }
        }
        img
    }
}

fn segment_hits_rect(x0: f32, y0: f32, x1: f32, y1: f32, r: (f32, f32, f32, f32)) -> bool {
    let (rx0, ry0, rx1, ry1) = r;
    let dx = x1 - x0;
    let dy = y1 - y0;
    let mut tmin = 0.0f32;
    let mut tmax = 1.0f32;
    if dx.abs() < 1e-6 {
        if x0 < rx0 || x0 > rx1 { return false; }
    } else {
        let inv = 1.0 / dx;
        let mut t1 = (rx0 - x0) * inv;
        let mut t2 = (rx1 - x0) * inv;
        if t1 > t2 { core::mem::swap(&mut t1, &mut t2); }
        tmin = tmin.max(t1);
        tmax = tmax.min(t2);
        if tmin > tmax { return false; }
    }
    if dy.abs() < 1e-6 {
        if y0 < ry0 || y0 > ry1 { return false; }
    } else {
        let inv = 1.0 / dy;
        let mut t1 = (ry0 - y0) * inv;
        let mut t2 = (ry1 - y0) * inv;
        if t1 > t2 { core::mem::swap(&mut t1, &mut t2); }
        tmin = tmin.max(t1);
        tmax = tmax.min(t2);
        if tmin > tmax { return false; }
    }
    true
}
