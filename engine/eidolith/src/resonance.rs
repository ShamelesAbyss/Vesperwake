//! RESONANCE — Bounded, allocation-free native audio mixer and wait-free SPSC command queue.
//!
//! Pure, safe Rust (`#![forbid(unsafe_code)]`). Designed for real-time audio callbacks (AAudio/Oboe):
//! zero heap allocation, zero blocking locks, zero mutexes, zero file I/O in `render_block`.

use std::f32::consts::FRAC_PI_2;
use std::sync::atomic::{AtomicU64, AtomicUsize, Ordering};

pub const MAX_VOICES: usize = 32;
pub const DEFAULT_SAMPLE_RATE: f32 = 48_000.0;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SoundId {
    Footstep,
    Jump,
    Landing,
    MiningImpact,
    CaveAmbience,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AudioFocusState {
    Gain,
    Duck,
    Loss,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BiomeId {
    Surface,
    Lanternfen,
    Cavern,
    Underworld,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum AudioCommand {
    PlayVoice {
        voice_tag: u32,
        sound: SoundId,
        priority: u8,
        gain: f32,
        world_x: f32,
        world_y: f32,
        seed: u32,
    },
    StopVoice {
        voice_tag: u32,
    },
    SetListener {
        world_x: f32,
        world_y: f32,
        hearing_radius: f32,
    },
    SetBiomeAmbience {
        biome: BiomeId,
        target_gain: f32,
    },
    SetFocusState(AudioFocusState),
}

struct PackedCommandSlot {
    w0: AtomicU64,
    w1: AtomicU64,
    w2: AtomicU64,
    w3: AtomicU64,
}

impl PackedCommandSlot {
    const fn empty() -> Self {
        Self {
            w0: AtomicU64::new(0),
            w1: AtomicU64::new(0),
            w2: AtomicU64::new(0),
            w3: AtomicU64::new(0),
        }
    }

    fn store(&self, cmd: AudioCommand) {
        let (a, b, c, d) = pack_command(cmd);
        self.w0.store(a, Ordering::Relaxed);
        self.w1.store(b, Ordering::Relaxed);
        self.w2.store(c, Ordering::Relaxed);
        self.w3.store(d, Ordering::Relaxed);
    }

    fn load(&self) -> Option<AudioCommand> {
        let a = self.w0.load(Ordering::Relaxed);
        let b = self.w1.load(Ordering::Relaxed);
        let c = self.w2.load(Ordering::Relaxed);
        let d = self.w3.load(Ordering::Relaxed);
        unpack_command(a, b, c, d)
    }
}

fn pack_command(cmd: AudioCommand) -> (u64, u64, u64, u64) {
    match cmd {
        AudioCommand::PlayVoice {
            voice_tag,
            sound,
            priority,
            gain,
            world_x,
            world_y,
            seed,
        } => {
            let sid = match sound {
                SoundId::Footstep => 0u64,
                SoundId::Jump => 1u64,
                SoundId::Landing => 2u64,
                SoundId::MiningImpact => 3u64,
                SoundId::CaveAmbience => 4u64,
            };
            let w0 = 1u64 | (sid << 8) | (u64::from(priority) << 16) | (u64::from(voice_tag) << 32);
            let w1 = u64::from(gain.to_bits()) | (u64::from(seed) << 32);
            let w2 = u64::from(world_x.to_bits());
            let w3 = u64::from(world_y.to_bits());
            (w0, w1, w2, w3)
        }
        AudioCommand::StopVoice { voice_tag } => (2u64 | (u64::from(voice_tag) << 32), 0, 0, 0),
        AudioCommand::SetListener {
            world_x,
            world_y,
            hearing_radius,
        } => (
            3u64,
            u64::from(hearing_radius.to_bits()),
            u64::from(world_x.to_bits()),
            u64::from(world_y.to_bits()),
        ),
        AudioCommand::SetBiomeAmbience { biome, target_gain } => {
            let bid = match biome {
                BiomeId::Surface => 0u64,
                BiomeId::Lanternfen => 1u64,
                BiomeId::Cavern => 2u64,
                BiomeId::Underworld => 3u64,
            };
            (4u64 | (bid << 8), u64::from(target_gain.to_bits()), 0, 0)
        }
        AudioCommand::SetFocusState(state) => {
            let fs = match state {
                AudioFocusState::Gain => 0u64,
                AudioFocusState::Duck => 1u64,
                AudioFocusState::Loss => 2u64,
            };
            (5u64 | (fs << 8), 0, 0, 0)
        }
    }
}

fn unpack_command(w0: u64, w1: u64, w2: u64, w3: u64) -> Option<AudioCommand> {
    let tag = (w0 & 0xFF) as u8;
    match tag {
        1 => {
            let sound = match ((w0 >> 8) & 0xFF) as u8 {
                0 => SoundId::Footstep,
                1 => SoundId::Jump,
                2 => SoundId::Landing,
                3 => SoundId::MiningImpact,
                4 => SoundId::CaveAmbience,
                _ => return None,
            };
            Some(AudioCommand::PlayVoice {
                voice_tag: (w0 >> 32) as u32,
                sound,
                priority: ((w0 >> 16) & 0xFF) as u8,
                gain: f32::from_bits(w1 as u32),
                world_x: f32::from_bits(w2 as u32),
                world_y: f32::from_bits(w3 as u32),
                seed: (w1 >> 32) as u32,
            })
        }
        2 => Some(AudioCommand::StopVoice {
            voice_tag: (w0 >> 32) as u32,
        }),
        3 => Some(AudioCommand::SetListener {
            world_x: f32::from_bits(w2 as u32),
            world_y: f32::from_bits(w3 as u32),
            hearing_radius: f32::from_bits(w1 as u32),
        }),
        4 => {
            let biome = match ((w0 >> 8) & 0xFF) as u8 {
                0 => BiomeId::Surface,
                1 => BiomeId::Lanternfen,
                2 => BiomeId::Cavern,
                3 => BiomeId::Underworld,
                _ => return None,
            };
            Some(AudioCommand::SetBiomeAmbience {
                biome,
                target_gain: f32::from_bits(w1 as u32),
            })
        }
        5 => {
            let state = match ((w0 >> 8) & 0xFF) as u8 {
                0 => AudioFocusState::Gain,
                1 => AudioFocusState::Duck,
                2 => AudioFocusState::Loss,
                _ => return None,
            };
            Some(AudioCommand::SetFocusState(state))
        }
        _ => None,
    }
}

/// Wait-free, zero-allocation single-producer/single-consumer (SPSC) command queue.
///
/// Strictly `#![forbid(unsafe_code)]`: each slot stores four `AtomicU64` words.
/// Memory ordering contract (SPSC):
///   - Producer writes payload words with `Relaxed`, then publishes `tail` with `Release`.
///   - Consumer loads `tail` with `Acquire`, reads payload words with `Relaxed`, then
///     advances `head` with `Release`.
///   - Zero mutexes, zero syscalls, zero heap allocations on push or pop.
pub struct AudioCommandQueue<const N: usize> {
    slots: Box<[PackedCommandSlot]>,
    head: AtomicUsize,
    tail: AtomicUsize,
}

impl<const N: usize> AudioCommandQueue<N> {
    pub fn new() -> Self {
        assert!(N >= 2, "AudioCommandQueue capacity must be >= 2");
        let mut v = Vec::with_capacity(N);
        for _ in 0..N {
            v.push(PackedCommandSlot::empty());
        }
        Self {
            slots: v.into_boxed_slice(),
            head: AtomicUsize::new(0),
            tail: AtomicUsize::new(0),
        }
    }

    /// Wait-free enqueue from the single producer thread. Returns `false` if full.
    pub fn try_push(&self, cmd: AudioCommand) -> bool {
        let tail = self.tail.load(Ordering::Relaxed);
        let head = self.head.load(Ordering::Acquire);
        if tail.wrapping_sub(head) >= N {
            return false;
        }
        self.slots[tail % N].store(cmd);
        self.tail.store(tail.wrapping_add(1), Ordering::Release);
        true
    }

    /// Wait-free dequeue from the single consumer (audio callback) thread.
    pub fn try_pop(&self) -> Option<AudioCommand> {
        let head = self.head.load(Ordering::Relaxed);
        let tail = self.tail.load(Ordering::Acquire);
        if head == tail {
            return None;
        }
        let cmd = self.slots[head % N].load();
        self.head.store(head.wrapping_add(1), Ordering::Release);
        cmd
    }

    pub fn len(&self) -> usize {
        let tail = self.tail.load(Ordering::Acquire);
        let head = self.head.load(Ordering::Acquire);
        tail.wrapping_sub(head)
    }

    pub fn is_empty(&self) -> bool {
        self.len() == 0
    }
}

impl<const N: usize> Default for AudioCommandQueue<N> {
    fn default() -> Self {
        Self::new()
    }
}

#[derive(Debug, Clone, Copy)]
struct Voice {
    active: bool,
    tag: u32,
    sound: SoundId,
    priority: u8,
    gain: f32,
    world_x: f32,
    world_y: f32,
    samples_played: u32,
    duration_samples: u32,
    phase: f32,
    rng_state: u32,
}

impl Voice {
    const fn empty() -> Self {
        Self {
            active: false,
            tag: 0,
            sound: SoundId::Footstep,
            priority: 0,
            gain: 0.0,
            world_x: 0.0,
            world_y: 0.0,
            samples_played: 0,
            duration_samples: 0,
            phase: 0.0,
            rng_state: 1,
        }
    }
}

#[derive(Debug, Clone, Copy)]
struct AmbienceChannel {
    biome: BiomeId,
    gain: f32,
    target_gain: f32,
    phase: f32,
}

impl AmbienceChannel {
    const fn new(biome: BiomeId) -> Self {
        Self {
            biome,
            gain: 0.0,
            target_gain: 0.0,
            phase: 0.0,
        }
    }
}

/// Real-time safe stereo audio mixer with bounded 32-voice pool, priority stealing,
/// 2D spatial equal-power panning, biome ambience crossfade, and audio-focus ducking.
pub struct AudioMixer {
    sample_rate: f32,
    voices: [Voice; MAX_VOICES],
    listener_x: f32,
    listener_y: f32,
    hearing_radius: f32,
    focus_state: AudioFocusState,
    focus_gain: f32,
    ambience: [AmbienceChannel; 4],
    ambience_rng: u32,
    stolen_count: u64,
    sanitized_count: u64,
}

impl AudioMixer {
    pub fn new(sample_rate: f32) -> Self {
        let sr = if sample_rate.is_finite() && sample_rate >= 8_000.0 {
            sample_rate
        } else {
            DEFAULT_SAMPLE_RATE
        };
        Self {
            sample_rate: sr,
            voices: [Voice::empty(); MAX_VOICES],
            listener_x: 0.0,
            listener_y: 0.0,
            hearing_radius: 24.0,
            focus_state: AudioFocusState::Gain,
            focus_gain: 1.0,
            ambience: [
                AmbienceChannel::new(BiomeId::Surface),
                AmbienceChannel::new(BiomeId::Lanternfen),
                AmbienceChannel::new(BiomeId::Cavern),
                AmbienceChannel::new(BiomeId::Underworld),
            ],
            ambience_rng: 0x6D2B_79F5,
            stolen_count: 0,
            sanitized_count: 0,
        }
    }

    pub fn active_voice_count(&self) -> usize {
        self.voices.iter().filter(|v| v.active).count()
    }

    pub fn stolen_voice_count(&self) -> u64 {
        self.stolen_count
    }

    pub fn sanitized_sample_count(&self) -> u64 {
        self.sanitized_count
    }

    pub fn focus_gain(&self) -> f32 {
        self.focus_gain
    }

    pub fn apply_command(&mut self, cmd: AudioCommand) {
        match cmd {
            AudioCommand::PlayVoice {
                voice_tag,
                sound,
                priority,
                gain,
                world_x,
                world_y,
                seed,
            } => {
                let clean_gain = sanitize_finite(gain, 0.0).clamp(0.0, 2.0);
                let wx = sanitize_finite(world_x, self.listener_x);
                let wy = sanitize_finite(world_y, self.listener_y);
                let dur = (sound_duration_secs(sound) * self.sample_rate).round().max(1.0) as u32;
                let slot_idx = self.pick_voice_slot(priority);
                if let Some(idx) = slot_idx {
                    self.voices[idx] = Voice {
                        active: true,
                        tag: voice_tag,
                        sound,
                        priority,
                        gain: clean_gain,
                        world_x: wx,
                        world_y: wy,
                        samples_played: 0,
                        duration_samples: dur,
                        phase: 0.0,
                        rng_state: seed.max(1),
                    };
                }
            }
            AudioCommand::StopVoice { voice_tag } => {
                for v in &mut self.voices {
                    if v.active && v.tag == voice_tag {
                        v.active = false;
                    }
                }
            }
            AudioCommand::SetListener {
                world_x,
                world_y,
                hearing_radius,
            } => {
                self.listener_x = sanitize_finite(world_x, self.listener_x);
                self.listener_y = sanitize_finite(world_y, self.listener_y);
                self.hearing_radius = sanitize_finite(hearing_radius, 24.0).clamp(1.0, 512.0);
            }
            AudioCommand::SetBiomeAmbience { biome, target_gain } => {
                let g = sanitize_finite(target_gain, 0.0).clamp(0.0, 1.0);
                for ch in &mut self.ambience {
                    ch.target_gain = if ch.biome == biome { g } else { 0.0 };
                }
            }
            AudioCommand::SetFocusState(state) => {
                self.focus_state = state;
            }
        }
    }

    pub fn drain_queue<const N: usize>(&mut self, queue: &AudioCommandQueue<N>) {
        let mut processed = 0usize;
        while processed < N {
            match queue.try_pop() {
                Some(cmd) => {
                    self.apply_command(cmd);
                    processed += 1;
                }
                None => break,
            }
        }
    }

    /// Render interleaved stereo PCM frames `[L0, R0, L1, R1, ...]` with zero allocations.
    pub fn render_block(&mut self, interleaved_stereo: &mut [f32]) {
        let frames = interleaved_stereo.len() / 2;
        let focus_target = match self.focus_state {
            AudioFocusState::Gain => 1.0,
            AudioFocusState::Duck => 0.25,
            AudioFocusState::Loss => 0.0,
        };
        let smooth = (1.0 / (self.sample_rate * 0.015)).clamp(0.0005, 0.1);
        let amb_smooth = (1.0 / (self.sample_rate * 0.08)).clamp(0.0002, 0.05);

        for f in 0..frames {
            self.focus_gain += (focus_target - self.focus_gain) * smooth;
            let mut left = 0.0f32;
            let mut right = 0.0f32;

            // Spatialized voices
            for v in &mut self.voices {
                if !v.active {
                    continue;
                }
                let (lg, rg) = spatial_gains(
                    v.world_x - self.listener_x,
                    v.world_y - self.listener_y,
                    self.hearing_radius,
                );
                let sample = synth_voice_sample(v, self.sample_rate) * v.gain;
                left += sample * lg;
                right += sample * rg;
                v.samples_played = v.samples_played.saturating_add(1);
                if v.samples_played >= v.duration_samples {
                    v.active = false;
                }
            }

            // Crossfaded biome ambience
            let noise = next_noise_f32(&mut self.ambience_rng);
            for ch in &mut self.ambience {
                ch.gain += (ch.target_gain - ch.gain) * amb_smooth;
                if ch.gain < 1e-4 {
                    continue;
                }
                let base_hz = match ch.biome {
                    BiomeId::Surface => 110.0,
                    BiomeId::Lanternfen => 146.83,
                    BiomeId::Cavern => 73.42,
                    BiomeId::Underworld => 55.0,
                };
                ch.phase = (ch.phase + base_hz / self.sample_rate).fract();
                let drone = (ch.phase * std::f32::consts::TAU).sin();
                let bed = (drone * 0.65 + noise * 0.35) * 0.08 * ch.gain;
                left += bed;
                right += bed;
            }

            let out_l = self.sanitize_and_limit(left * self.focus_gain);
            let out_r = self.sanitize_and_limit(right * self.focus_gain);
            interleaved_stereo[f * 2] = out_l;
            interleaved_stereo[f * 2 + 1] = out_r;
        }
    }

    fn pick_voice_slot(&mut self, incoming_priority: u8) -> Option<usize> {
        if let Some((idx, _)) = self.voices.iter().enumerate().find(|(_, v)| !v.active) {
            return Some(idx);
        }
        // Pool full: steal lowest-priority (tie-break oldest) voice if strictly <= incoming priority.
        let mut best: Option<(usize, u8, u32)> = None;
        for (i, v) in self.voices.iter().enumerate() {
            if v.priority <= incoming_priority {
                match best {
                    None => best = Some((i, v.priority, v.samples_played)),
                    Some((_, bp, bage))
                        if v.priority < bp || (v.priority == bp && v.samples_played > bage) =>
                    {
                        best = Some((i, v.priority, v.samples_played));
                    }
                    _ => {}
                }
            }
        }
        if let Some((idx, _, _)) = best {
            self.stolen_count = self.stolen_count.saturating_add(1);
            Some(idx)
        } else {
            None
        }
    }

    fn sanitize_and_limit(&mut self, s: f32) -> f32 {
        if !s.is_finite() {
            self.sanitized_count = self.sanitized_count.saturating_add(1);
            return 0.0;
        }
        // Smooth soft-clipper keeping output strictly within [-1.0, 1.0].
        s.tanh()
    }
}

fn sanitize_finite(v: f32, fallback: f32) -> f32 {
    if v.is_finite() {
        v
    } else {
        fallback
    }
}

/// Equal-power 2D spatial attenuation and stereo panning.
pub fn spatial_gains(dx: f32, dy: f32, hearing_radius: f32) -> (f32, f32) {
    let r = hearing_radius.max(1.0);
    let dist = (dx * dx + dy * dy).sqrt();
    if dist >= r {
        return (0.0, 0.0);
    }
    let atten = 1.0 - (dist / r);
    let atten_sq = atten * atten;
    let pan = (dx / r).clamp(-1.0, 1.0); // -1 = full left, 0 = center, +1 = full right
    let angle = (pan * 0.5 + 0.5) * FRAC_PI_2;
    (angle.cos() * atten_sq, angle.sin() * atten_sq)
}

const fn sound_duration_secs(sound: SoundId) -> f32 {
    match sound {
        SoundId::Footstep => 0.08,
        SoundId::Jump => 0.14,
        SoundId::Landing => 0.11,
        SoundId::MiningImpact => 0.09,
        SoundId::CaveAmbience => 0.50,
    }
}

fn next_noise_f32(state: &mut u32) -> f32 {
    let mut x = *state;
    if x == 0 {
        x = 0x9E37_79B9;
    }
    x ^= x << 13;
    x ^= x >> 17;
    x ^= x << 5;
    *state = x;
    ((x as f32) / (u32::MAX as f32)) * 2.0 - 1.0
}

fn synth_voice_sample(v: &mut Voice, sample_rate: f32) -> f32 {
    let t = (v.samples_played as f32) / (v.duration_samples.max(1) as f32);
    let env = (1.0 - t).max(0.0) * (1.0 - t).max(0.0);
    match v.sound {
        SoundId::Footstep => {
            let n = next_noise_f32(&mut v.rng_state);
            v.phase = (v.phase + 140.0 / sample_rate).fract();
            let thud = (v.phase * std::f32::consts::TAU).sin();
            (n * 0.45 + thud * 0.55) * env * 0.5
        }
        SoundId::Jump => {
            let freq = 180.0 + 260.0 * t;
            v.phase = (v.phase + freq / sample_rate).fract();
            (v.phase * std::f32::consts::TAU).sin() * env * 0.4
        }
        SoundId::Landing => {
            let freq = 130.0 - 60.0 * t;
            v.phase = (v.phase + freq / sample_rate).fract();
            let n = next_noise_f32(&mut v.rng_state);
            ((v.phase * std::f32::consts::TAU).sin() * 0.7 + n * 0.3) * env * 0.6
        }
        SoundId::MiningImpact => {
            let freq = 620.0 - 220.0 * t;
            v.phase = (v.phase + freq / sample_rate).fract();
            let n = next_noise_f32(&mut v.rng_state);
            ((v.phase * std::f32::consts::TAU).sin() * 0.6 + n * 0.4) * env * 0.55
        }
        SoundId::CaveAmbience => {
            v.phase = (v.phase + 92.5 / sample_rate).fract();
            let n = next_noise_f32(&mut v.rng_state);
            ((v.phase * std::f32::consts::TAU).sin() * 0.5 + n * 0.5) * 0.25
        }
    }
}
