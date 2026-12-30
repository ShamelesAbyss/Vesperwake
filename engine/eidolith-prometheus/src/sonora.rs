//! SONORA — Computational Audio, Physical Modal Modeling & Formant Vocalization.
//!
//! Directly reuses `eidolith::resonance_acoustics` (`ACOUSTIC_SAMPLE_RATE`,
//! `AcousticPath`, `AudioBusId`, `BusMixer`, `synthesize_ambience_bed`,
//! `trace_acoustic_path`, `write_pcm16_wav`) with zero duplication.

use crate::chroma::MaterialId;
use crate::math::{clamp, lerp, SeedRng, TAU};
use eidolith::resonance_acoustics::{
    synthesize_ambience_bed, AudioBusId, AcousticPath, BusMixer, ACOUSTIC_SAMPLE_RATE,
};

pub const SAMPLE_RATE: u32 = ACOUSTIC_SAMPLE_RATE;

/// Physically informed 5-mode resonant impact synthesizer driven by `CHROMA`.
pub fn synthesize_modal_impact(
    mat: MaterialId,
    velocity: f32,
    path: AcousticPath,
    duration_ms: u32,
    seed: u64,
) -> Vec<f32> {
    let props = mat.acoustic_props();
    let sr = SAMPLE_RATE as f32;
    let frames = ((u64::from(SAMPLE_RATE) * u64::from(duration_ms)) / 1000) as usize;
    let vel = clamp(velocity, 0.1, 2.0);
    let mut rng = SeedRng::new(seed ^ 0xA0D1_0001);

    // Slight seeded detuning for natural variation across strikes
    let mut freqs = props.mode_freqs_hz;
    for f in &mut freqs {
        *f *= 1.0 + rng.signed() * 0.035;
    }

    // Multi-tap cavern delay lines driven by EIDOLITH AcousticPath.enclosure
    let mut d1 = vec![0.0f32; (sr * 0.043) as usize];
    let mut d2 = vec![0.0f32; (sr * 0.071) as usize];
    let mut d3 = vec![0.0f32; (sr * 0.113) as usize];
    let mut c1 = 0usize;
    let mut c2 = 0usize;
    let mut c3 = 0usize;
    let wet_mix = path.enclosure * 0.58;
    let fb = 0.22 + path.enclosure * 0.42;

    let angle = (path.pan * 0.5 + 0.5) * std::f32::consts::FRAC_PI_2;
    let pan_l = angle.cos();
    let pan_r = angle.sin();
    let lp_alpha = clamp(0.05 + path.brightness * props.brightness * 0.90, 0.05, 0.96);
    let mut lp_l = 0.0f32;
    let mut lp_r = 0.0f32;

    let mut out = Vec::with_capacity(frames * 2);
    for i in 0..frames {
        let t = i as f32 / sr;
        let mut modal = 0.0f32;
        for m in 0..5 {
            let decay = props.mode_decays_s[m].max(0.01);
            let env = (-t / decay).exp();
            modal += (TAU * freqs[m] * t).sin() * props.mode_amps[m] * env;
        }
        // Short mallet/contact exciter burst
        let exc_env = (-t / 0.008).exp();
        let exc = rng.signed() * exc_env * props.noise_ratio;
        let dry = (modal * 0.34 + exc * 0.52) * vel * path.occlusion_gain;

        let w1 = d1[c1];
        let w2 = d2[c2];
        let w3 = d3[c3];
        d1[c1] = dry + w1 * fb;
        d2[c2] = dry + w2 * fb;
        d3[c3] = dry + w3 * fb;
        c1 = (c1 + 1) % d1.len();
        c2 = (c2 + 1) % d2.len();
        c3 = (c3 + 1) % d3.len();

        let mono = dry + (w1 * 0.45 + w2 * 0.32 + w3 * 0.23) * wet_mix;
        lp_l += lp_alpha * (mono * pan_l - lp_l);
        lp_r += lp_alpha * (mono * pan_r - lp_r);
        out.push((lp_l * 0.9).tanh());
        out.push((lp_r * 0.9).tanh());
    }
    out
}

#[derive(Clone, Copy, Debug)]
pub enum Waveform {
    Sine,
    Triangle,
    Square,
    Saw,
    Noise,
}

/// Compact `jsfxr`-inspired mathematical SFX parameters (clean public-domain math).
#[derive(Clone, Copy, Debug)]
pub struct SfxParams {
    pub wave: Waveform,
    pub start_freq_hz: f32,
    pub freq_slide_hz_s: f32,
    pub vibrato_hz: f32,
    pub vibrato_depth: f32,
    pub attack_s: f32,
    pub decay_s: f32,
    pub lp_cutoff: f32, // 0.02..1.0
    pub gain: f32,
    pub seed: u64,
}

pub fn synthesize_sfx(p: SfxParams, duration_ms: u32) -> Vec<f32> {
    let sr = SAMPLE_RATE as f32;
    let frames = ((u64::from(SAMPLE_RATE) * u64::from(duration_ms)) / 1000) as usize;
    let mut rng = SeedRng::new(p.seed ^ 0x5F10);
    let mut phase = 0.0f32;
    let mut lp = 0.0f32;
    let mut noise_val = 0.0f32;
    let mut out = Vec::with_capacity(frames * 2);

    for i in 0..frames {
        let t = i as f32 / sr;
        let vib = (TAU * p.vibrato_hz * t).sin() * p.vibrato_depth;
        let freq = (p.start_freq_hz + p.freq_slide_hz_s * t).max(30.0) * (1.0 + vib);
        phase += freq / sr;
        if phase >= 1.0 {
            phase -= phase.floor();
            noise_val = rng.signed();
        }
        let raw = match p.wave {
            Waveform::Sine => (TAU * phase).sin(),
            Waveform::Triangle => 1.0 - 4.0 * (phase - 0.5).abs(),
            Waveform::Square => if phase < 0.5 { 1.0 } else { -1.0 },
            Waveform::Saw => 2.0 * phase - 1.0,
            Waveform::Noise => noise_val,
        };
        let env = if t < p.attack_s.max(0.001) {
            t / p.attack_s.max(0.001)
        } else {
            (-(t - p.attack_s) / p.decay_s.max(0.01)).exp()
        };
        let s = raw * env * p.gain;
        lp += clamp(p.lp_cutoff, 0.02, 1.0) * (s - lp);
        let lim = lp.tanh();
        out.push(lim);
        out.push(lim);
    }
    out
}

/// Expressive vocalization type for `Mycelith`.
#[derive(Clone, Copy, Debug)]
pub enum MycelithVoiceKind {
    IdleBreath,
    CuriousChirp,
    SporeBurst,
}

/// Dual-formant resonant vocal tract synthesizer (zero ML weights, pure Rust).
pub fn synthesize_mycelith_voice(kind: MycelithVoiceKind, pan: f32, seed: u64) -> Vec<f32> {
    let sr = SAMPLE_RATE as f32;
    let duration_ms = match kind {
        MycelithVoiceKind::IdleBreath => 420,
        MycelithVoiceKind::CuriousChirp => 340,
        MycelithVoiceKind::SporeBurst => 560,
    };
    let frames = ((u64::from(SAMPLE_RATE) * duration_ms) / 1000) as usize;
    let mut rng = SeedRng::new(seed ^ 0x701C_E001);
    let mut phase = 0.0f32;
    // Two biquad-style resonator states (F1, F2)
    let (mut y1_a, mut y2_a) = (0.0f32, 0.0f32);
    let (mut y1_b, mut y2_b) = (0.0f32, 0.0f32);

    let angle = (clamp(pan, -1.0, 1.0) * 0.5 + 0.5) * std::f32::consts::FRAC_PI_2;
    let pan_l = angle.cos();
    let pan_r = angle.sin();
    let mut out = Vec::with_capacity(frames * 2);

    for i in 0..frames {
        let u = i as f32 / frames.max(1) as f32;
        let t = i as f32 / sr;
        let (f0, f1, f2, breath, env) = match kind {
            MycelithVoiceKind::IdleBreath => (
                195.0,
                lerp(420.0, 360.0, u),
                lerp(980.0, 840.0, u),
                0.78,
                (u * std::f32::consts::PI).sin().powf(1.6) * 0.28,
            ),
            MycelithVoiceKind::CuriousChirp => (
                lerp(360.0, 620.0, u * u),
                lerp(560.0, 980.0, u),
                lerp(1320.0, 2150.0, u),
                0.24,
                (u * std::f32::consts::PI).sin().powf(0.85) * 0.52,
            ),
            MycelithVoiceKind::SporeBurst => (
                lerp(280.0, 120.0, u),
                lerp(720.0, 340.0, u),
                lerp(1680.0, 680.0, u),
                0.92,
                ((-t / 0.16).exp() * (u * 12.0).min(1.0)) * 0.65,
            ),
        };

        phase += f0 / sr;
        if phase >= 1.0 {
            phase -= phase.floor();
        }
        let glottal = (2.0 * phase - 1.0) * (1.0 - breath) + rng.signed() * breath;
        // Two simple second-order resonant bandpass filters
        let r1 = 0.965f32;
        let c1 = 2.0 * r1 * (TAU * f1 / sr).cos();
        let o1 = (1.0 - r1) * glottal + c1 * y1_a - r1 * r1 * y2_a;
        y2_a = y1_a;
        y1_a = o1;

        let r2 = 0.955f32;
        let c2 = 2.0 * r2 * (TAU * f2 / sr).cos();
        let o2 = (1.0 - r2) * glottal + c2 * y1_b - r2 * r2 * y2_b;
        y2_b = y1_b;
        y1_b = o2;

        let s = ((o1 * 0.8 + o2 * 0.55) * env * 2.2).tanh();
        out.push((s * pan_l).tanh());
        out.push((s * pan_r).tanh());
    }
    out
}

/// Overlay a stereo clip into `master` starting at `start_ms` with soft `tanh` limiting.
pub fn stamp_stereo(master: &mut [f32], clip: &[f32], start_ms: u32, gain: f32) {
    let start_frame = ((u64::from(SAMPLE_RATE) * u64::from(start_ms)) / 1000) as usize;
    let start_idx = start_frame * 2;
    let n = clip.len().min(master.len().saturating_sub(start_idx));
    for i in 0..n {
        master[start_idx + i] = (master[start_idx + i] + clip[i] * gain).tanh();
    }
}

/// Synthesize a cohesive multi-second stereo sanctuary soundscape combining
/// EIDOLITH `synthesize_ambience_bed`, crystal pentatonic chimes, Mycelith
/// mossy footsteps, and curious creature vocalization via `BusMixer`.
pub fn synthesize_sanctuary_soundscape(duration_ms: u32, seed: u64) -> Vec<f32> {
    let frames = ((u64::from(SAMPLE_RATE) * u64::from(duration_ms)) / 1000) as usize;
    let mut master = vec![0.0f32; frames * 2];
    let mixer = BusMixer::default();

    let amb = synthesize_ambience_bed(0.78, 0.35, 0.55, duration_ms, seed);
    mixer.mix_into(&mut master, AudioBusId::Ambience, &amb);

    let mut music = vec![0.0f32; frames * 2];
    // Original subterranean crystal motif (D minor pentatonic frequencies)
    let notes = [293.66f32, 349.23, 392.00, 440.00, 523.25, 587.33];
    let times = [350u32, 1150, 1950, 2900, 3850, 4700];
    let pans = [-0.55f32, 0.35, -0.25, 0.60, -0.15, 0.42];
    for i in 0..notes.len() {
        if times[i] >= duration_ms {
            continue;
        }
        let sfx = synthesize_sfx(
            SfxParams {
                wave: Waveform::Sine,
                start_freq_hz: notes[i],
                freq_slide_hz_s: -1.5,
                vibrato_hz: 4.5,
                vibrato_depth: 0.004,
                attack_s: 0.012,
                decay_s: 0.65,
                lp_cutoff: 0.55,
                gain: 0.30,
                seed: seed ^ (i as u64 + 17),
            },
            900,
        );
        // Pan into stereo music stem
        let ang = (pans[i] * 0.5 + 0.5) * std::f32::consts::FRAC_PI_2;
        let start = ((u64::from(SAMPLE_RATE) * u64::from(times[i])) / 1000) as usize * 2;
        let count = (sfx.len() / 2).min((music.len().saturating_sub(start)) / 2);
        for f in 0..count {
            music[start + f * 2] = (music[start + f * 2] + sfx[f * 2] * ang.cos()).tanh();
            music[start + f * 2 + 1] = (music[start + f * 2 + 1] + sfx[f * 2 + 1] * ang.sin()).tanh();
        }
    }
    mixer.mix_into(&mut master, AudioBusId::Music, &music);

    // Mossy Mycelith footsteps across the clearing
    let mut sfx_bus = vec![0.0f32; frames * 2];
    let step_times = [700u32, 1200, 1700, 2200, 3400, 3900];
    for (i, &t_ms) in step_times.iter().enumerate() {
        if t_ms >= duration_ms {
            continue;
        }
        let path = AcousticPath {
            distance: 6.0,
            occlusion_gain: 0.78,
            enclosure: 0.72,
            brightness: 0.68,
            pan: -0.4 + i as f32 * 0.14,
            occluded_tiles: 0,
        };
        let step = synthesize_modal_impact(MaterialId::Moss, 0.75, path, 220, seed ^ (i as u64 * 31));
        stamp_stereo(&mut sfx_bus, &step, t_ms, 0.65);
    }
    // Curious crystal tap
    let crystal_path = AcousticPath {
        distance: 8.0,
        occlusion_gain: 0.82,
        enclosure: 0.84,
        brightness: 0.90,
        pan: 0.35,
        occluded_tiles: 0,
    };
    let tap = synthesize_modal_impact(MaterialId::Crystal, 0.9, crystal_path, 1200, seed ^ 777);
    stamp_stereo(&mut sfx_bus, &tap, 2550, 0.58);
    mixer.mix_into(&mut master, AudioBusId::WorldSfx, &sfx_bus);

    // Expressive Mycelith voice
    let mut voice_bus = vec![0.0f32; frames * 2];
    let chirp = synthesize_mycelith_voice(MycelithVoiceKind::CuriousChirp, -0.15, seed ^ 999);
    stamp_stereo(&mut voice_bus, &chirp, 2850, 0.72);
    let breath = synthesize_mycelith_voice(MycelithVoiceKind::IdleBreath, 0.1, seed ^ 1001);
    stamp_stereo(&mut voice_bus, &breath, 4450, 0.55);
    mixer.mix_into(&mut master, AudioBusId::Voice, &voice_bus);

    master
}
