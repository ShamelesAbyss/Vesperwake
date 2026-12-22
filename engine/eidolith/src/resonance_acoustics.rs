//! RESONANCE Acoustics — Terrain-occluded procedural sound synthesis & PCM WAV export.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external dependencies, MSRV 1.70+.
//! Deterministic sample generation driven by world geometry (`CosmoMatter`) and
//! impact physics events (`ImpactTrigger`).

use crate::worldforge::cosmogenesis::materials::CosmoMatter;
use std::f32::consts::TAU;
use std::fs::File;
use std::io::{self, Write};
use std::path::Path;

pub const ACOUSTIC_SAMPLE_RATE: u32 = 48_000;

/// Physical impact event emitted by Kinetics or gameplay rules.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ImpactTrigger {
    pub matter: CosmoMatter,
    pub speed: f32,
    pub source_x: i32,
    pub source_y: i32,
    pub listener_x: i32,
    pub listener_y: i32,
    pub seed: u64,
}

/// Measured acoustic environment between source and listener derived from world tiles.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct AcousticPath {
    /// Distance in tile units.
    pub distance: f32,
    /// Transmission gain in `[0.04, 1.0]` after terrain ray-cast occlusion.
    pub occlusion_gain: f32,
    /// Normalized enclosure factor in `[0.0, 1.0]` driving cavern reverb tail & wet mix.
    pub enclosure: f32,
    /// Approximate low-pass filter cutoff factor in `[0.08, 1.0]` (lower = more muffled).
    pub brightness: f32,
    /// Stereo pan in `[-1.0, 1.0]`.
    pub pan: f32,
    /// Solid/occluding tile count along the direct line of sight.
    pub occluded_tiles: u32,
}

fn tile_attenuation(matter: CosmoMatter) -> f32 {
    match matter {
        CosmoMatter::Air | CosmoMatter::Steam | CosmoMatter::Smoke => 0.0,
        CosmoMatter::Water | CosmoMatter::Oil | CosmoMatter::Corrosive => 0.18,
        CosmoMatter::Topsoil | CosmoMatter::Loam | CosmoMatter::Sand | CosmoMatter::Peat => 0.42,
        CosmoMatter::WetClay | CosmoMatter::Silt | CosmoMatter::Gravel | CosmoMatter::Timber => 0.50,
        CosmoMatter::Lava | CosmoMatter::Ash => 0.35,
        _ => 0.68, // Stone, basalt, shale, chalk, crystal, shell band, ore, bedrock
    }
}

fn is_reflective_wall(matter: CosmoMatter) -> bool {
    !matches!(
        matter,
        CosmoMatter::Air | CosmoMatter::Steam | CosmoMatter::Smoke | CosmoMatter::Water
    )
}

/// Cast a deterministic discrete grid ray (Bresenham) from source to listener to
/// compute terrain occlusion, plus 8 radial bounce rays around the source to estimate
/// cavern enclosure / reverb.
pub fn trace_acoustic_path(
    source_x: i32,
    source_y: i32,
    listener_x: i32,
    listener_y: i32,
    mut sample_matter: impl FnMut(i32, i32) -> CosmoMatter,
) -> AcousticPath {
    let dx_f = (source_x - listener_x) as f32;
    let dy_f = (source_y - listener_y) as f32;
    let distance = (dx_f * dx_f + dy_f * dy_f).sqrt();

    // Direct Bresenham line-of-sight occlusion
    let mut x = source_x;
    let mut y = source_y;
    let dx = (listener_x - source_x).abs();
    let dy = -(listener_y - source_y).abs();
    let sx = if source_x < listener_x { 1 } else { -1 };
    let sy = if source_y < listener_y { 1 } else { -1 };
    let mut err = dx + dy;
    let mut atten_sum = 0.0f32;
    let mut occluded_tiles = 0u32;
    let max_steps = (dx - dy).min(256);

    for step in 0..max_steps {
        if x == listener_x && y == listener_y {
            break;
        }
        if step > 0 {
            let m = sample_matter(x, y);
            let a = tile_attenuation(m);
            if a > 0.0 {
                atten_sum += a;
                occluded_tiles += 1;
            }
        }
        let e2 = 2 * err;
        if e2 >= dy {
            err += dy;
            x += sx;
        }
        if e2 <= dx {
            err += dx;
            y += sy;
        }
    }

    // Distance roll-off + exponential occlusion absorption
    let dist_gain = 1.0 / (1.0 + distance * 0.045);
    let occlusion_gain = (dist_gain * (-atten_sum * 0.55).exp()).clamp(0.04, 1.0);
    let brightness = (-atten_sum * 0.35).exp().clamp(0.08, 1.0);
    let pan = (dx_f / (distance.max(1.0) + 2.0)).clamp(-1.0, 1.0);

    // Radial enclosure probe (8 cardinal/diagonal rays up to 16 tiles)
    const DIRS: [(i32, i32); 8] = [
        (1, 0),
        (-1, 0),
        (0, 1),
        (0, -1),
        (1, 1),
        (-1, 1),
        (1, -1),
        (-1, -1),
    ];
    let max_radius = 16i32;
    let mut hit_weight = 0.0f32;
    for &(rx, ry) in &DIRS {
        for r in 1..=max_radius {
            if is_reflective_wall(sample_matter(source_x + rx * r, source_y + ry * r)) {
                hit_weight += 1.0 - (r as f32 / (max_radius as f32 + 1.0)) * 0.5;
                break;
            }
        }
    }
    let enclosure = (hit_weight / (DIRS.len() as f32)).clamp(0.0, 1.0);

    AcousticPath {
        distance,
        occlusion_gain,
        enclosure,
        brightness,
        pan,
        occluded_tiles,
    }
}

/// SplitMix64 deterministic PRNG for noise transients.
fn next_noise(state: &mut u64) -> f32 {
    *state = state.wrapping_add(0x9E37_79B9_7F4A_7C15);
    let mut z = *state;
    z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    z ^= z >> 31;
    // Map top 24 bits to [-1.0, 1.0]
    let u = (z >> 40) as f32 / ((1u32 << 24) as f32);
    u * 2.0 - 1.0
}

fn material_timbre(matter: CosmoMatter) -> (f32, f32, f32) {
    // (fundamental Hz, overtone ratio, decay rate s^-1)
    match matter {
        CosmoMatter::Timber => (175.0, 2.35, 16.0),
        CosmoMatter::Water | CosmoMatter::Oil | CosmoMatter::Corrosive => (290.0, 1.41, 11.0),
        CosmoMatter::Sand | CosmoMatter::Silt | CosmoMatter::Gravel => (110.0, 3.10, 22.0),
        CosmoMatter::ShellBand | CosmoMatter::Chalk => (520.0, 2.72, 19.0),
        CosmoMatter::OreVein | CosmoMatter::CrystalHost => (680.0, 2.41, 8.5),
        CosmoMatter::Obsidian | CosmoMatter::Basalt => (240.0, 2.95, 13.0),
        _ => (210.0, 1.92, 14.0),
    }
}

/// Synthesize a deterministic stereo PCM buffer (`[L, R, L, R, ...]`) for an impact
/// conditioned by the ray-cast `AcousticPath`. Guaranteed bounded in `[-1.0, 1.0]`
/// via soft tanh headroom limiting.
pub fn synthesize_impact_stereo(
    trigger: ImpactTrigger,
    path: AcousticPath,
    duration_ms: u32,
) -> Vec<f32> {
    let frames = ((u64::from(ACOUSTIC_SAMPLE_RATE) * u64::from(duration_ms)) / 1000) as usize;
    let sr = ACOUSTIC_SAMPLE_RATE as f32;
    let (f0, ratio, decay) = material_timbre(trigger.matter);
    let vel_gain = (trigger.speed.max(0.0) / 14.0).clamp(0.15, 1.25);

    // Pre-allocate simple multi-tap feedback delay buffer for cavern reverb.
    let delay_lens = [
        (sr * 0.043) as usize,
        (sr * 0.071) as usize,
        (sr * 0.113) as usize,
    ];
    let mut delays = [
        vec![0.0f32; delay_lens[0]],
        vec![0.0f32; delay_lens[1]],
        vec![0.0f32; delay_lens[2]],
    ];
    let mut cursors = [0usize; 3];

    let wet_mix = path.enclosure * 0.65;
    let feedback = 0.25 + path.enclosure * 0.42;

    // Equal-power stereo pan
    let angle = (path.pan * 0.5 + 0.5) * std::f32::consts::FRAC_PI_2;
    let pan_l = angle.cos();
    let pan_r = angle.sin();

    // One-pole low-pass state for occlusion muffling
    let mut lp_l = 0.0f32;
    let mut lp_r = 0.0f32;
    let lp_alpha = (0.04 + path.brightness * 0.88).clamp(0.04, 0.96);

    let mut rng = trigger.seed ^ 0x000A_11CE_5EED_0001;
    let mut out = Vec::with_capacity(frames * 2);

    for i in 0..frames {
        let t = i as f32 / sr;
        let env = (-t * decay).exp();
        let noise_env = (-t * (decay * 3.0)).exp();
        let tone = (TAU * f0 * t).sin() * 0.58 + (TAU * f0 * ratio * t).sin() * 0.28;
        let transient = next_noise(&mut rng) * noise_env * 0.55;
        let dry_src = (tone * env + transient) * vel_gain * path.occlusion_gain;

        // Multi-tap cavern reflections
        let mut wet = 0.0f32;
        for (tap, buf) in delays.iter_mut().enumerate() {
            let c = cursors[tap];
            let delayed = buf[c];
            wet += delayed * (0.45 - tap as f32 * 0.08);
            buf[c] = dry_src + delayed * feedback;
            cursors[tap] = (c + 1) % buf.len();
        }

        let mono = dry_src + wet * wet_mix;
        let raw_l = mono * pan_l;
        let raw_r = mono * pan_r;

        // Low-pass filter modelling wall muffling
        lp_l += lp_alpha * (raw_l - lp_l);
        lp_r += lp_alpha * (raw_r - lp_r);

        // Soft-clipping headroom guard (never exceeds [-1.0, 1.0])
        out.push((lp_l * 0.92).tanh());
        out.push((lp_r * 0.92).tanh());
    }

    out
}

/// Write interleaved stereo `[-1.0, 1.0]` samples as a standard RIFF/WAVE 16-bit PCM file.
pub fn write_pcm16_wav(path: &Path, stereo_samples: &[f32], sample_rate: u32) -> io::Result<()> {
    let channels: u16 = 2;
    let bits_per_sample: u16 = 16;
    let byte_rate: u32 = sample_rate * u32::from(channels) * u32::from(bits_per_sample / 8);
    let block_align: u16 = channels * (bits_per_sample / 8);
    let data_bytes: u32 = (stereo_samples.len() * 2) as u32;
    let riff_size: u32 = 36u32.saturating_add(data_bytes);

    let mut f = File::create(path)?;
    f.write_all(b"RIFF")?;
    f.write_all(&riff_size.to_le_bytes())?;
    f.write_all(b"WAVE")?;
    f.write_all(b"fmt ")?;
    f.write_all(&16u32.to_le_bytes())?; // PCM fmt chunk size
    f.write_all(&1u16.to_le_bytes())?; // AudioFormat = PCM
    f.write_all(&channels.to_le_bytes())?;
    f.write_all(&sample_rate.to_le_bytes())?;
    f.write_all(&byte_rate.to_le_bytes())?;
    f.write_all(&block_align.to_le_bytes())?;
    f.write_all(&bits_per_sample.to_le_bytes())?;
    f.write_all(b"data")?;
    f.write_all(&data_bytes.to_le_bytes())?;

    let mut pcm_bytes = Vec::with_capacity(stereo_samples.len() * 2);
    for &s in stereo_samples {
        let clamped = s.clamp(-1.0, 1.0);
        let q = (clamped * 32_767.0).round() as i16;
        pcm_bytes.extend_from_slice(&q.to_le_bytes());
    }
    f.write_all(&pcm_bytes)?;
    Ok(())
}

/// Logical mixing buses for engine-neutral audio routing.
#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub enum AudioBusId {
    Master = 0,
    Music = 1,
    Ambience = 2,
    WorldSfx = 3,
    Ui = 4,
    Voice = 5,
}

/// Deterministic 6-bus stereo mixer with per-bus gain, mute, and soft `tanh` headroom limiter.
#[derive(Debug, Clone)]
pub struct BusMixer {
    pub gains: [f32; 6],
    pub muted: [bool; 6],
}

impl Default for BusMixer {
    fn default() -> Self {
        Self {
            gains: [1.0, 0.75, 0.80, 0.95, 0.70, 0.90],
            muted: [false; 6],
        }
    }
}

impl BusMixer {
    pub fn effective_gain(&self, bus: AudioBusId) -> f32 {
        if self.muted[AudioBusId::Master as usize] || self.muted[bus as usize] {
            return 0.0;
        }
        (self.gains[AudioBusId::Master as usize] * self.gains[bus as usize]).clamp(0.0, 2.0)
    }

    /// Mix a bus stem into `master_stereo` (interleaved `[L, R, ...]`) with click-free
    /// linear ramp-in over the first 64 samples and soft limiting.
    pub fn mix_into(&self, master_stereo: &mut [f32], bus: AudioBusId, stem: &[f32]) {
        let g = self.effective_gain(bus);
        if g <= 0.0 {
            return;
        }
        let n = master_stereo.len().min(stem.len());
        let ramp_len = 128usize.min(n);
        for i in 0..n {
            let ramp = if i < ramp_len { i as f32 / ramp_len as f32 } else { 1.0 };
            let sum = master_stereo[i] + stem[i] * g * ramp;
            master_stereo[i] = sum.tanh();
        }
    }
}

/// Bounded ring deduplicator preventing duplicate sounds on reload or replay.
#[derive(Debug, Clone)]
pub struct AudioEventDeduplicator {
    ring: Vec<u64>,
    cursor: usize,
}

impl AudioEventDeduplicator {
    pub fn new(capacity: usize) -> Self {
        Self {
            ring: Vec::with_capacity(capacity.max(8)),
            cursor: 0,
        }
    }

    /// Returns `true` if `event_id` is new and should play; `false` if already seen.
    pub fn admit(&mut self, event_id: u64) -> bool {
        if self.ring.contains(&event_id) {
            return false;
        }
        let cap = self.ring.capacity();
        if self.ring.len() < cap {
            self.ring.push(event_id);
        } else {
            self.ring[self.cursor] = event_id;
            self.cursor = (self.cursor + 1) % cap;
        }
        true
    }
}

/// Synthesize a smooth, click-free stereo ambient soundscape bed combining
/// open wind, subterranean water stream, and cavern resonance.
pub fn synthesize_ambience_bed(
    enclosure: f32,
    wind_intensity: f32,
    water_proximity: f32,
    duration_ms: u32,
    seed: u64,
) -> Vec<f32> {
    let frames = ((u64::from(ACOUSTIC_SAMPLE_RATE) * u64::from(duration_ms)) / 1000) as usize;
    let sr = ACOUSTIC_SAMPLE_RATE as f32;
    let encl = enclosure.clamp(0.0, 1.0);
    let wind = wind_intensity.clamp(0.0, 1.0) * (1.0 - encl * 0.65);
    let water = water_proximity.clamp(0.0, 1.0);

    let mut rng_l = seed ^ 0x51A7_0001;
    let mut rng_r = seed ^ 0x51A7_0002;
    let mut lp_wind_l = 0.0f32;
    let mut lp_wind_r = 0.0f32;
    let mut lp_water_l = 0.0f32;
    let mut lp_water_r = 0.0f32;
    let fade_frames = (sr * 0.04) as usize;

    let mut out = Vec::with_capacity(frames * 2);
    for i in 0..frames {
        let t = i as f32 / sr;
        let swell = 0.65 + 0.35 * (TAU * 0.22 * t).sin();
        let fade_in = if i < fade_frames { i as f32 / fade_frames as f32 } else { 1.0 };
        let fade_out = if i + fade_frames > frames {
            frames.saturating_sub(i) as f32 / fade_frames as f32
        } else {
            1.0
        };
        let env = fade_in * fade_out;

        // Soft filtered wind
        lp_wind_l += 0.018 * (next_noise(&mut rng_l) - lp_wind_l);
        lp_wind_r += 0.018 * (next_noise(&mut rng_r) - lp_wind_r);

        // Brighter rushing water shimmer
        lp_water_l += 0.11 * (next_noise(&mut rng_l) - lp_water_l);
        lp_water_r += 0.11 * (next_noise(&mut rng_r) - lp_water_r);

        // Subtle subterranean drone proportional to cavern enclosure
        let hum = (TAU * 58.0 * t).sin() * 0.03 * encl + (TAU * 87.0 * t).sin() * 0.015 * encl;

        let l = (lp_wind_l * wind * swell * 0.35 + lp_water_l * water * 0.18 + hum) * env;
        let r = (lp_wind_r * wind * swell * 0.35 + lp_water_r * water * 0.18 + hum) * env;
        out.push(l.tanh());
        out.push(r.tanh());
    }
    out
}
