//! RESONANCE — Bounded, allocation-free native audio mixer and wait-free SPSC command queue.
//!
//! Pure, safe Rust (`#![forbid(unsafe_code)]`). Designed for real-time audio callbacks (AAudio/Oboe):
//! zero heap allocation, zero blocking locks, zero mutexes, zero file I/O in `render_block`.

use std::f32::consts::FRAC_PI_2;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, AtomicU8, AtomicUsize, Ordering};

mod night;
mod calls;

pub const MAX_VOICES: usize = 32;
pub const DEFAULT_SAMPLE_RATE: f32 = 48_000.0;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SoundId {
    Footstep,
    Jump,
    Landing,
    MiningImpact,
    CaveAmbience,
    Placement,
    UiClick,
    Craft,
    Echo,
    Bell,
    WayYouMade,
    WaterBehindWall,
    WaterBreakthrough,
    AqueductWheelLoop,
    LanternMarlChime,
    PilotStream,
    EarthCut,
    VeinBreak,
    MossStep,
    EarthStep,
    StoneStep,
    Swing,
    Arrow,
    Parry,
    CreatureCall,
    VisitorCall(calls::Visitor),
    PackClasp,
    Axe,
    Hurt,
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
                SoundId::Placement => 5u64,
                SoundId::UiClick => 6u64,
                SoundId::Craft => 7u64,
                SoundId::Echo => 8u64,
                SoundId::Bell => 9u64,
                SoundId::WayYouMade => 10u64,
                SoundId::WaterBehindWall => 11u64,
                SoundId::WaterBreakthrough => 12u64,
                SoundId::AqueductWheelLoop => 13u64,
                SoundId::LanternMarlChime => 14u64,
                SoundId::PilotStream => 15u64,
                SoundId::EarthCut => 16u64,
                SoundId::VeinBreak => 17u64,
                SoundId::MossStep => 18u64,
                SoundId::EarthStep => 19u64,
                SoundId::StoneStep => 20u64,
                SoundId::Swing => 21u64,
                SoundId::Arrow => 22u64,
                SoundId::Parry => 23u64,
                SoundId::CreatureCall => 24u64,
                SoundId::VisitorCall(visitor) => u64::from(visitor.code()),
                SoundId::PackClasp => 25u64,
                SoundId::Axe => 26u64,
                SoundId::Hurt => 27u64,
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
                5 => SoundId::Placement,
                6 => SoundId::UiClick,
                7 => SoundId::Craft,
                8 => SoundId::Echo,
                9 => SoundId::Bell,
                10 => SoundId::WayYouMade,
                11 => SoundId::WaterBehindWall,
                12 => SoundId::WaterBreakthrough,
                13 => SoundId::AqueductWheelLoop,
                14 => SoundId::LanternMarlChime,
                15 => SoundId::PilotStream,
                16 => SoundId::EarthCut,
                17 => SoundId::VeinBreak,
                18 => SoundId::MossStep,
                19 => SoundId::EarthStep,
                20 => SoundId::StoneStep,
                21 => SoundId::Swing,
                22 => SoundId::Arrow,
                23 => SoundId::Parry,
                24 => SoundId::CreatureCall,
                25 => SoundId::PackClasp,
                26 => SoundId::Axe,
                27 => SoundId::Hurt,
                id @ 128..=167 => SoundId::visitor_call(u32::from(id))?,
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

/// Shared simulation-to-audio transport combining:
/// 1. Dedicated out-of-band atomic control registers for ESSENTIAL state (focus loss, pause,
///    stop-all, shutdown, listener, biome ambience) — guaranteed delivered even when the
///    transient command ring is 100% saturated.
/// 2. A wait-free SPSC ring buffer for transient voice commands.
pub struct AudioChannel<const N: usize> {
    commands: AudioCommandQueue<N>,
    focus_state: AtomicU8,
    paused: AtomicBool,
    shutdown: AtomicBool,
    stop_all_epoch: AtomicU64,
    stop_tail: AtomicUsize,
    waterworks: AtomicU64,
    rendered_water: AtomicU64,
    listener_x_bits: AtomicU32,
    listener_y_bits: AtomicU32,
    listener_radius_bits: AtomicU32,
    biome_packed: AtomicU64, // low 8 bits = biome ordinal, bits 32..64 = target_gain f32 bits
    // Single callback writer, coherent track/gain/frame witness for diagnostics.
    rendered_music: AtomicU64,
    music_packed: AtomicU64, // low 8 bits = track_id (0=off,1=lanternfen,2=steppe,3=cave,4=night), bits 32..64 = gain f32 bits
    scene: AtomicU32,
    rain_packed: AtomicU64,  // b0 = rain_pct (0..=100), b1 = underground (0/1)
    volumes_packed: AtomicU64, // b0=master%, b1=music%, b2=ambience%, b3=sfx%, b4=muted(0/1), b5=creatures%
    emitted_events: AtomicU64,
    accepted_events: AtomicU64,
    dropped_events: AtomicU64,
}

impl<const N: usize> AudioChannel<N> {
    pub fn new() -> Self {
        let default_vols = 100u64 | (100u64 << 8) | (100u64 << 16) | (100u64 << 24) | (100u64 << 40);
        Self {
            commands: AudioCommandQueue::new(),
            focus_state: AtomicU8::new(0),
            paused: AtomicBool::new(false),
            shutdown: AtomicBool::new(false),
            stop_all_epoch: AtomicU64::new(0),
            stop_tail: AtomicUsize::new(0),
            waterworks: AtomicU64::new(0),
            rendered_water: AtomicU64::new(0),
            listener_x_bits: AtomicU32::new(0.0f32.to_bits()),
            listener_y_bits: AtomicU32::new(0.0f32.to_bits()),
            listener_radius_bits: AtomicU32::new(24.0f32.to_bits()),
            biome_packed: AtomicU64::new(0),
            rendered_music: AtomicU64::new(0),
            music_packed: AtomicU64::new(0),
            scene: AtomicU32::new(0),
            rain_packed: AtomicU64::new(0),
            volumes_packed: AtomicU64::new(default_vols),
            emitted_events: AtomicU64::new(0),
            accepted_events: AtomicU64::new(0),
            dropped_events: AtomicU64::new(0),
        }
    }

    pub fn set_volumes(&self, master: u8, music: u8, ambience: u8, sfx: u8, muted: bool) {
        self.set_mix([master,music,ambience,sfx,sfx], muted);
    }

    /// A single atomic update for all sliders. Legacy clients use SFX for calls.
    pub fn set_mix(&self, [master,music,ambience,sfx,creatures]: [u8;5], muted: bool) {
        let packed = u64::from(master.min(100))
            | (u64::from(music.min(100)) << 8)
            | (u64::from(ambience.min(100)) << 16)
            | (u64::from(sfx.min(100)) << 24)
            | (u64::from(muted) << 32)
            | (u64::from(creatures.min(100)) << 40);
        self.volumes_packed.store(packed, Ordering::Release);
    }

    pub fn rendered_music(&self) -> (u8,u8,u64) {
        let word = self.rendered_music.load(Ordering::Acquire);
        (word as u8, (word >> 8) as u8, word >> 16)
    }

    pub fn set_music_state(&self, track_id: u8, target_gain: f32) {
        let g = sanitize_finite(target_gain, 0.0).clamp(0.0, 1.0);
        let packed = u64::from(track_id) | (u64::from(g.to_bits()) << 32);
        self.music_packed.store(packed, Ordering::Release);
    }

    pub fn set_rain_and_depth(&self, rain_pct: u8, underground: bool) {
        let packed = u64::from(rain_pct.min(100)) | (u64::from(underground) << 8);
        self.rain_packed.store(packed, Ordering::Release);
    }

    pub fn event_counters(&self) -> (u64, u64, u64) {
        (
            self.emitted_events.load(Ordering::Relaxed),
            self.accepted_events.load(Ordering::Relaxed),
            self.dropped_events.load(Ordering::Relaxed),
        )
    }

    pub fn try_push_voice(&self, cmd: AudioCommand) -> bool {
        self.emitted_events.fetch_add(1, Ordering::Relaxed);
        let ok = match cmd {
            AudioCommand::SetFocusState(s) => {
                self.set_focus(s);
                true
            }
            AudioCommand::SetListener {
                world_x,
                world_y,
                hearing_radius,
            } => {
                self.set_listener(world_x, world_y, hearing_radius);
                true
            }
            AudioCommand::SetBiomeAmbience { biome, target_gain } => {
                self.set_biome_ambience(biome, target_gain);
                true
            }
            other => self.commands.try_push(other),
        };
        if ok {
            self.accepted_events.fetch_add(1, Ordering::Relaxed);
        } else {
            self.dropped_events.fetch_add(1, Ordering::Relaxed);
        }
        ok
    }

    pub fn set_focus(&self, state: AudioFocusState) {
        let code = match state {
            AudioFocusState::Gain => 0u8,
            AudioFocusState::Duck => 1u8,
            AudioFocusState::Loss => 2u8,
        };
        self.focus_state.store(code, Ordering::Release);
    }

    pub fn set_paused(&self, paused: bool) {
        self.paused.store(paused, Ordering::Release);
    }

    pub fn request_shutdown(&self) {
        self.shutdown.store(true, Ordering::Release);
        self.paused.store(true, Ordering::Release);
        self.stop_all();
    }

    pub fn is_shutdown_requested(&self) -> bool {
        self.shutdown.load(Ordering::Acquire)
    }

    /// Reserved sites sit close to spawn. A coherent mailbox, independent of
    /// the transient ring, is consumed once per callback even after focus loss.
    pub fn waterworks(&self,x:i16,y:i16,rpm:u16,sealed:bool) {
        let value=u64::from(x as u16) | (u64::from(y as u16)<<16) |
            (u64::from(rpm.min(90))<<32) | (u64::from(sealed && rpm == 0)<<48);
        self.waterworks.store(value,Ordering::Release);
    }

    pub(crate) fn pilot_stream(&self, x: i16, y: i16) {
        let value = u64::from(x as u16) | (u64::from(y as u16) << 16) | (1 << 49);
        self.waterworks.store(value, Ordering::Release);
    }

    /// Last mixed block. The consumer alone owns the cumulative frame count.
    pub fn rendered_water(&self) -> (u8, u8, u8, u64) {
        let word = self.rendered_water.load(Ordering::Acquire);
        (word as u8, (word >> 8) as u8, (word >> 16) as u8, word >> 24)
    }

    pub fn stop_all(&self) {
        self.waterworks.store(0, Ordering::Release);
        self.scene.store(0, Ordering::Release);
        // Only the consumer may advance head. Record the queue boundary so
        // pending impacts from the previous save do not play in its successor.
        self.stop_tail.store(self.commands.tail.load(Ordering::Acquire), Ordering::Release);
        self.stop_all_epoch.fetch_add(1, Ordering::Release);
    }

    pub fn set_listener(&self, world_x: f32, world_y: f32, hearing_radius: f32) {
        self.listener_x_bits.store(world_x.to_bits(), Ordering::Release);
        self.listener_y_bits.store(world_y.to_bits(), Ordering::Release);
        self.listener_radius_bits.store(hearing_radius.to_bits(), Ordering::Release);
    }

    pub fn set_biome_ambience(&self, biome: BiomeId, target_gain: f32) {
        let bid = match biome {
            BiomeId::Surface => 0u64,
            BiomeId::Lanternfen => 1u64,
            BiomeId::Cavern => 2u64,
            BiomeId::Underworld => 3u64,
        };
        let packed = bid | (u64::from(target_gain.to_bits()) << 32);
        self.biome_packed.store(packed, Ordering::Release);
    }

    pub fn command_queue(&self) -> &AudioCommandQueue<N> {
        &self.commands
    }
}

impl<const N: usize> Default for AudioChannel<N> {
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
    paddle_phase: f32,
    paddle_step: f32,
    filtered_noise: f32,
    contact: night::Contact,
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
            paddle_phase: 0.0,
            paddle_step: 0.0,
            filtered_noise: 0.0,
            contact: night::Contact::DRY,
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
    music_frames: u64,
    music_track: u8,
    music_gain: f32,
    music_target_gain: f32,
    music_phase: f32,
    scene: u32,
    score: night::Score,
    air: night::Air,
    warning: f32,
    room: night::Room,
    rain_gain: f32,
    rain_target_gain: f32,
    underground: bool,
    music_scale: f32,
    ambience_scale: f32,
    sfx_scale: f32,
    creature_scale: f32,
    stolen_count: u64,
    sanitized_count: u64,
    last_stop_all_epoch: u64,
    water_frames: u64,
    paused: bool,
    shut_down: bool,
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
            music_frames: 0,
            music_track: 0,
            music_gain: 0.0,
            music_target_gain: 0.0,
            music_phase: 0.0,
            scene: 0,
            score: night::Score::default(),
            air: night::Air::default(),
            warning: 0.0,
            room: night::Room::new(sr),
            rain_gain: 0.0,
            rain_target_gain: 0.0,
            underground: false,
            music_scale: 1.0,
            ambience_scale: 1.0,
            sfx_scale: 1.0,
            creature_scale: 1.0,
            stolen_count: 0,
            sanitized_count: 0,
            last_stop_all_epoch: 0,
            water_frames: 0,
            paused: false,
            shut_down: false,
        }
    }

    pub fn is_paused(&self) -> bool {
        self.paused
    }

    pub fn is_shut_down(&self) -> bool {
        self.shut_down
    }

    /// Apply essential out-of-band atomic controls from `channel` even if the ring queue is full.
    pub fn sync_controls<const N: usize>(&mut self, channel: &AudioChannel<N>) {
        let stop_epoch = channel.stop_all_epoch.load(Ordering::Acquire);
        if stop_epoch != self.last_stop_all_epoch {
            self.last_stop_all_epoch = stop_epoch;
            self.room.clear();
            self.air = night::Air::default();
            self.warning = 0.0;
            self.score = night::Score::default();
            self.music_gain = 0.0;
            self.music_phase = 0.0;
            self.rain_gain = 0.0;
            let cut = channel.stop_tail.load(Ordering::Acquire);
            let head = channel.commands.head.load(Ordering::Relaxed);
            if cut.wrapping_sub(head) <= N {
                channel.commands.head.store(cut, Ordering::Release);
            }
            for v in &mut self.voices {
                v.active = false;
            }
            for ch in &mut self.ambience {
                ch.gain = 0.0;
                ch.target_gain = 0.0;
            }
        }
        let fs = match channel.focus_state.load(Ordering::Acquire) {
            1 => AudioFocusState::Duck,
            2 => AudioFocusState::Loss,
            _ => AudioFocusState::Gain,
        };
        self.focus_state = fs;
        if fs == AudioFocusState::Loss {
            self.focus_gain = 0.0;
        }
        self.paused = channel.paused.load(Ordering::Acquire);
        self.shut_down = channel.shutdown.load(Ordering::Acquire);

        let lx = f32::from_bits(channel.listener_x_bits.load(Ordering::Acquire));
        let ly = f32::from_bits(channel.listener_y_bits.load(Ordering::Acquire));
        let lr = f32::from_bits(channel.listener_radius_bits.load(Ordering::Acquire));
        self.listener_x = sanitize_finite(lx, self.listener_x);
        self.listener_y = sanitize_finite(ly, self.listener_y);
        self.hearing_radius = sanitize_finite(lr, 24.0).clamp(1.0, 512.0);

        let packed = channel.biome_packed.load(Ordering::Acquire);
        let biome = match (packed & 0xFF) as u8 {
            1 => BiomeId::Lanternfen,
            2 => BiomeId::Cavern,
            3 => BiomeId::Underworld,
            _ => BiomeId::Surface,
        };
        let target_gain = sanitize_finite(f32::from_bits((packed >> 32) as u32), 0.0).clamp(0.0, 1.0);
        for ch in &mut self.ambience {
            ch.target_gain = if ch.biome == biome { target_gain } else { 0.0 };
        }
        let mpacked = channel.music_packed.load(Ordering::Acquire);
        self.music_track = (mpacked & 0xFF) as u8;
        self.scene = night::resolve(channel.scene.load(Ordering::Acquire), biome);
        self.music_target_gain = sanitize_finite(f32::from_bits((mpacked >> 32) as u32), 0.0).clamp(0.0, 1.0);
        let rpacked = channel.rain_packed.load(Ordering::Acquire);
        self.rain_target_gain = ((rpacked & 0xFF) as f32) / 100.0;
        self.underground = ((rpacked >> 8) & 1) != 0;
    }

    /// Real-time audio callback entry point: guarantees out-of-band controls even when queue is full.
    pub fn render_from_channel<const N: usize>(
        &mut self,
        channel: &AudioChannel<N>,
        interleaved_stereo: &mut [f32],
    ) {
        self.sync_controls(channel);
        let vols = channel.volumes_packed.load(Ordering::Acquire);
        let master = ((vols & 0xFF) as f32) / 100.0;
        let music_scale = (((vols >> 8) & 0xFF) as f32) / 100.0;
        let ambience_scale = (((vols >> 16) & 0xFF) as f32) / 100.0;
        let sfx_scale = (((vols >> 24) & 0xFF) as f32) / 100.0;
        let muted = ((vols >> 32) & 1) != 0;
        self.music_scale = music_scale;
        self.ambience_scale = ambience_scale;
        self.sfx_scale = sfx_scale;
        self.creature_scale = (((vols >> 40) & 0xFF) as f32) / 100.0;
        if self.shut_down || self.paused || self.focus_state == AudioFocusState::Loss || muted || master <= 0.0 {
            // Drain transient voices while silent so stale sounds don't burst on resume.
            self.room.clear();
            self.warning = 0.0;
            let mut drained = 0usize;
            while drained < N && channel.commands.try_pop().is_some() {
                drained += 1;
            }
            for voice in &mut self.voices {
                voice.active = false;
            }
            channel.rendered_water.store(self.water_frames << 24, Ordering::Release);
            for s in interleaved_stereo.iter_mut() {
                *s = 0.0;
            }
            return;
        }
        self.drain_queue(&channel.commands);
        let state=channel.waterworks.load(Ordering::Acquire);
        let x=state as i16 as f32 + 0.5;
        let y=(state>>16) as i16 as f32 + 0.5;
        let rpm=(state>>32) as u16;
        for (tag,sound,wanted,gain) in [
            (VOICE_TAG_AQUEDUCT_WHEEL,SoundId::AqueductWheelLoop,rpm!=0,0.25+0.36*f32::from(rpm)/60.0),
            (VOICE_TAG_WATER_WALL,SoundId::WaterBehindWall,state & (1<<48)!=0,0.3),
            (VOICE_TAG_PILOT,SoundId::PilotStream,state & (1<<49)!=0,0.52)
        ] {
            let mut found=false;
            for voice in &mut self.voices {
                if voice.active && voice.tag==tag && voice.sound==sound {
                    voice.active=wanted && !found;
                    voice.world_x=x;
                    voice.world_y=y;
                    voice.gain=gain;
                    found=true;
                }
            }
            if wanted && !found {
                self.apply_command(AudioCommand::PlayVoice{voice_tag:tag,sound,priority:5,gain,world_x:x,world_y:y,seed:0x7147});
            }
        }
        // Read the winning voices, not just the request. The bounded voice
        // pool may have refused a loop. Count only spatially mixed frames.
        let (mut mode, mut voices) = (0u64, 0u64);
        for v in &mut self.voices {
            if !v.active || !v.is_water_loop() { continue; }
            if v.sound == SoundId::AqueductWheelLoop {
                v.paddle_step = f32::from(rpm) * 8.0 / (60.0 * self.sample_rate);
            }
            let (left, right) = spatial_gains(v.world_x - self.listener_x, v.world_y - self.listener_y, self.hearing_radius);
            if (left + right) * v.gain * self.sfx_scale > 0.0 && interleaved_stereo.len() >= 2 {
                voices += 1;
                mode = match v.sound {
                    SoundId::WaterBehindWall => 1,
                    SoundId::AqueductWheelLoop => 2,
                    _ => 3,
                };
            }
        }
        self.render_block(interleaved_stereo);
        if voices > 0 {
            self.water_frames = self.water_frames.saturating_add((interleaved_stereo.len() / 2) as u64);
        }
        let speed = if mode == 2 { u64::from(rpm) } else { 0 };
        channel.rendered_water.store(
            (self.water_frames << 24) | (voices << 16) | (speed << 8) | mode,
            Ordering::Release,
        );
        let pct = (self.music_target_gain * 100.0).round() as u64;
        channel.rendered_music.store((self.music_frames << 16) | (pct << 8) |
            u64::from(self.music_track), Ordering::Release);
        if (master - 1.0).abs() > 1e-4 {
            for s in interleaved_stereo.iter_mut() {
                *s *= master;
            }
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
                        paddle_phase: 0.0,
                        paddle_step: 8.0 / self.sample_rate,
                        filtered_noise: 0.0,
                        contact: night::Contact::at(self.scene, self.underground, self.rain_target_gain),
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
        let regional = self.scene & night::REGION != 0;
        if !regional || self.sfx_scale <= 0.0 { self.warning = 0.0; }
        let reflect = regional && (self.underground || self.room.audible()) && self.sfx_scale > 0.0;
        if !reflect { self.room.clear(); }
        let regional_music = regional && self.scene & night::CLASSIC == 0;
        if regional_music { self.score.prepare(self.scene, self.music_track, self.sample_rate); }
        let hz = self.sample_rate.recip();

        // Listener and voice coordinates stay fixed throughout this callback.
        // Compute equal-power panning once per active slot, not once per sample.
        let mut pans = [(0.0, 0.0, 0.0); MAX_VOICES];
        for (v, pan) in self.voices.iter().zip(&mut pans) {
            if v.active {
                let (left,right) = spatial_gains(
                    v.world_x - self.listener_x,
                    v.world_y - self.listener_y,
                    self.hearing_radius,
                );
                let level = match v.sound {
                    SoundId::CreatureCall | SoundId::VisitorCall(_) => self.creature_scale,
                    _ => self.sfx_scale,
                };
                *pan=(left,right,level);
            }
        }

        for f in 0..frames {
            self.focus_gain += (focus_target - self.focus_gain) * smooth;
            let mut left = 0.0f32;
            let mut right = 0.0f32;

            // Spatialized voices
            let mut warning = 0.0f32;
            for (v, &(lg, rg, level)) in self.voices.iter_mut().zip(&pans) {
                if !v.active {
                    continue;
                }
                let sample = synth_voice_sample(v, self.sample_rate) * v.gain * level;
                // Only the strongest audible alert takes space. A distant,
                // stolen or muted cue must not suppress the environment.
                if regional && v.priority >= 7 &&
                    matches!(v.sound, SoundId::Parry | SoundId::Hurt | SoundId::Bell | SoundId::Echo)
                {
                    warning = warning.max((lg + rg) * v.gain * self.sfx_scale);
                }
                left += sample * lg;
                right += sample * rg;
                v.samples_played = v.samples_played.saturating_add(1);
                if v.samples_played >= v.duration_samples {
                    if v.is_water_loop() {
                        v.samples_played=0;
                    }else{v.active = false;}
                }
            }

            if reflect {
                let (l, r) = self.room.process(left, right, self.underground);
                left += l;
                right += r;
            }

            // Crossfaded biome ambience + rain bed
            let noise = next_noise_f32(&mut self.ambience_rng);
            self.rain_gain += (self.rain_target_gain - self.rain_gain) * amb_smooth;
            if !regional && self.rain_gain > 1e-4 && !self.underground && self.ambience_scale > 0.0 {
                let rain_bed = noise * 0.06 * self.rain_gain * self.ambience_scale;
                left += rain_bed * 0.92;
                right += rain_bed;
            }
            let mut ambience = 0.0;
            for ch in &mut self.ambience {
                ch.gain += (ch.target_gain - ch.gain) * amb_smooth;
                if ch.gain < 1e-4 || self.ambience_scale <= 0.0 {
                    continue;
                }
                if regional {
                    ambience += ch.gain * self.ambience_scale;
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
                let bed = (drone * 0.65 + noise * 0.35) * 0.08 * ch.gain * self.ambience_scale;
                left += bed;
                right += bed;
            }

            // 8 ms attack and 160 ms release on the regional ambience bus.
            // User channel levels, score and persistent water loops stay intact.
            if warning > 0.0 || self.warning > 0.0 {
                let rate = if warning > self.warning { 125.0 } else { 6.25 };
                self.warning += (warning.min(1.0) - self.warning) * rate * hz;
                if self.warning < 1e-6 && warning == 0.0 { self.warning = 0.0; }
            }
            if ambience > 0.0 {
                ambience *= 1.0 - 0.58 * self.warning;
                let (l, r) = self.air.sample(self.scene, hz, noise, self.rain_gain, self.underground);
                left += l * ambience;
                right += r * ambience;
            }

            // The title and legacy hosts keep the original four pads.
            let m_target = if self.music_track == 0 { 0.0 } else { self.music_target_gain };
            self.music_gain += (m_target - self.music_gain) * amb_smooth;
            if self.music_gain > 1e-4 && self.music_scale > 0.0 {
                self.music_frames = self.music_frames.wrapping_add(1);
                if regional_music {
                    let (l, r) = self.score.sample();
                    left += l * self.music_gain * self.music_scale;
                    right += r * self.music_gain * self.music_scale;
                } else {
                    let root = match self.music_track {
                        1 => 146.83, // Lanternfen (D3)
                        2 => 164.81, // Vitrial Steppe (E3)
                        3 => 130.81, // Under Stone (C3)
                        _ => 110.0,  // Clear Night (A2)
                    };
                    self.music_phase = (self.music_phase + root / self.sample_rate).fract();
                    let p = self.music_phase * std::f32::consts::TAU;
                    let pad_l = (p.sin() * 0.50 + (p * 1.5).sin() * 0.30) * 0.06 * self.music_gain * self.music_scale;
                    let pad_r = (p.sin() * 0.45 + (p * 1.25).sin() * 0.35) * 0.06 * self.music_gain * self.music_scale;
                    left += pad_l;
                    right += pad_r;
                }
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
        SoundId::Placement => 0.10,
        SoundId::UiClick => 0.04,
        SoundId::Craft => 0.22,
        SoundId::Echo => 0.35,
        SoundId::Bell => 0.45,
        SoundId::WayYouMade => 0.60,
        SoundId::WaterBehindWall => 0.40,
        SoundId::WaterBreakthrough => 0.55,
        SoundId::AqueductWheelLoop => 0.65,
        SoundId::LanternMarlChime => 0.35,
        SoundId::PilotStream => 0.5,
        SoundId::EarthCut => 0.105,
        SoundId::VeinBreak => 0.18,
        SoundId::MossStep | SoundId::EarthStep | SoundId::StoneStep => 0.105,
        SoundId::Swing | SoundId::Arrow | SoundId::Axe => 0.23,
        SoundId::Parry => 0.34,
        SoundId::CreatureCall | SoundId::VisitorCall(_) => 0.46,
        SoundId::PackClasp => 0.15,
        SoundId::Hurt => 0.31,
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
        SoundId::MossStep | SoundId::EarthStep | SoundId::StoneStep => {
            let (pitch, cut, ring) = match v.sound {
                SoundId::MossStep => (94.0, 0.09, 0.0),
                SoundId::EarthStep => (135.0, 0.35, 0.0),
                _ => (205.0, 0.58, 0.11),
            };
            let grit = next_noise_f32(&mut v.rng_state);
            v.filtered_noise += cut * (grit - v.filtered_noise);
            v.phase = (v.phase + (pitch - 40.0 * t) / sample_rate).fract();
            let p = v.phase * std::f32::consts::TAU;
            let grain = v.contact.sample(t, grit, v.filtered_noise, sample_rate.recip());
            (p.sin() * 0.24 + v.filtered_noise * 0.5 + (p * 6.0).sin() * ring * env + grain) * env
        }
        SoundId::Swing | SoundId::Arrow | SoundId::Axe => {
            let noise = next_noise_f32(&mut v.rng_state);
            let impact = (1.0 - (t - 0.37).abs() * 8.0).max(0.0);
            let arrow = v.sound == SoundId::Arrow;
            let freq = if arrow { 740.0 - t * 420.0 }
                else if v.sound == SoundId::Axe { 158.0 - t * 70.0 }
                else { 215.0 + t * 365.0 };
            v.filtered_noise += (0.12 + 0.48 * impact) * (noise - v.filtered_noise);
            v.phase = (v.phase + freq / sample_rate).fract();
            let p = v.phase * std::f32::consts::TAU;
            let edge = if arrow { 0.16 * env } else { 0.28 * impact };
            ((v.filtered_noise * 0.9 + p.sin() * 0.18) * env + (p * 3.0).sin() * edge) * env
        }
        SoundId::Parry => {
            v.phase = (v.phase + 527.0 / sample_rate).fract();
            let p = v.phase * std::f32::consts::TAU;
            (0.28 * p.sin() + 0.18 * (p * 3.0).sin()
                + next_noise_f32(&mut v.rng_state) * env * 0.2) * env
        }
        SoundId::VisitorCall(visitor) => calls::sample(visitor, v, t, sample_rate),
        SoundId::CreatureCall => {
            let chirp = (t * 2.0).fract();
            let attack = (chirp * 14.0).min(1.0);
            let base = if t < 0.5 { 890.0 } else { 735.0 };
            let bend = (v.rng_state & 255) as f32;
            v.phase = (v.phase + (base + bend + 780.0 * chirp * (1.0 - chirp)) / sample_rate).fract();
            (v.phase * std::f32::consts::TAU).sin() * attack * (1.0 - chirp) * (1.0 - t) * 0.38
        }
        SoundId::PackClasp => {
            let u = (t * 2.0).fract();
            let pitch = if t < 0.5 { 880.0 } else { 1320.0 };
            v.phase = (v.phase + pitch / sample_rate).fract();
            let click = next_noise_f32(&mut v.rng_state);
            ((v.phase * std::f32::consts::TAU).sin() + click * 0.65)
                * (1.0 - u).powi(4) * (1.0 - t) * 0.31
        }
        SoundId::Hurt => {
            v.phase = (v.phase + (155.0 - 95.0 * t) / sample_rate).fract();
            let grit = next_noise_f32(&mut v.rng_state);
            v.filtered_noise += 0.13 * (grit - v.filtered_noise);
            ((v.phase * std::f32::consts::TAU).sin() * 0.36 + v.filtered_noise * 0.52) * env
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
            v.filtered_noise += 0.29 * (n - v.filtered_noise);
            let grain = v.contact.sample(t, n, v.filtered_noise, sample_rate.recip());
            ((v.phase * std::f32::consts::TAU).sin() * 0.7 + n * 0.3 + grain) * env * 0.6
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
        SoundId::Placement => {
            let freq = 260.0 - 90.0 * t;
            v.phase = (v.phase + freq / sample_rate).fract();
            (v.phase * std::f32::consts::TAU).sin() * env * 0.45
        }
        SoundId::UiClick => {
            v.phase = (v.phase + 880.0 / sample_rate).fract();
            (v.phase * std::f32::consts::TAU).sin() * env * 0.25
        }
        SoundId::Craft => {
            let freq = if t < 0.5 { 440.0 } else { 587.33 };
            v.phase = (v.phase + freq / sample_rate).fract();
            (v.phase * std::f32::consts::TAU).sin() * env * 0.45
        }
        SoundId::Echo => {
            v.phase = (v.phase + 523.25 / sample_rate).fract();
            let pulse = (t * std::f32::consts::TAU * 3.0).sin().abs();
            (v.phase * std::f32::consts::TAU).sin() * env * pulse * 0.40
        }
        SoundId::Bell => {
            v.phase = (v.phase + 329.63 / sample_rate).fract();
            let h2 = ((v.phase * 2.756) * std::f32::consts::TAU).sin() * 0.35;
            ((v.phase * std::f32::consts::TAU).sin() * 0.65 + h2) * env * 0.55
        }
        SoundId::WayYouMade => {
            let freq = if t < 0.33 { 392.0 } else if t < 0.66 { 493.88 } else { 587.33 };
            v.phase = (v.phase + freq / sample_rate).fract();
            (v.phase * std::f32::consts::TAU).sin() * env * 0.40
        }
        SoundId::EarthCut => {
            let n = next_noise_f32(&mut v.rng_state);
            v.filtered_noise += 0.29 * (n - v.filtered_noise);
            v.phase = (v.phase + (172.0 - 85.0 * t) / sample_rate).fract();
            ((v.phase * std::f32::consts::TAU).sin() * 0.19 + v.filtered_noise * 0.85) * env
        }
        SoundId::VeinBreak => {
            let n = next_noise_f32(&mut v.rng_state);
            v.phase = (v.phase + 762.0 / sample_rate).fract();
            let angle = v.phase * std::f32::consts::TAU;
            (angle.sin() * 0.24 + (angle * 3.0).sin() * 0.12 + n * env * 0.33) * env
        }
        SoundId::PilotStream => {
            let n = next_noise_f32(&mut v.rng_state);
            v.filtered_noise += 0.18 * (n - v.filtered_noise);
            v.phase = (v.phase + (420.0 + v.filtered_noise * 340.0) / sample_rate).fract();
            v.filtered_noise * 0.35 + (v.phase * std::f32::consts::TAU).sin() * 0.025
        }
        SoundId::WaterBehindWall => {
            let n = next_noise_f32(&mut v.rng_state);
            v.filtered_noise += 0.035 * (n - v.filtered_noise);
            v.phase = (v.phase + 68.0 / sample_rate).fract();
            ((v.phase * std::f32::consts::TAU).sin() * 0.63 + v.filtered_noise * 1.3) * 0.22
        }
        SoundId::WaterBreakthrough => {
            // Bright rushing surge transitioning from impact down to open stream.
            let n = next_noise_f32(&mut v.rng_state);
            let freq = 320.0 + 180.0 * (1.0 - t);
            v.phase = (v.phase + freq / sample_rate).fract();
            ((v.phase * std::f32::consts::TAU).sin() * 0.35 + n * 0.65) * env * 0.60
        }
        SoundId::AqueductWheelLoop => {
            // Rhythmic wooden paddle turn scaled to operating channel state.
            // Eight paddles per revolution. Preserve angular phase on speed changes.
            v.paddle_phase = (v.paddle_phase + v.paddle_step).fract();
            let pulse = (v.paddle_phase * std::f32::consts::PI).sin();
            v.phase = (v.phase + 115.0 / sample_rate).fract();
            let n = next_noise_f32(&mut v.rng_state);
            ((v.phase * std::f32::consts::TAU).sin() * 0.6 + n * 0.4) * (0.25 + 0.75 * pulse) * 0.28
        }
        SoundId::LanternMarlChime => {
            // Subtle crystalline harmonic chime when regulated flow matures Marl.
            v.phase = (v.phase + 659.25 / sample_rate).fract();
            let h2 = ((v.phase * 2.0) * std::f32::consts::TAU).sin() * 0.3;
            ((v.phase * std::f32::consts::TAU).sin() * 0.7 + h2) * env * 0.36
        }
    }
}

/// Fixed voice tag reserved for the single-owner aqueduct wheel loop so
/// reopening a flowing world starts the loop once rather than stacking voices.
pub const VOICE_TAG_AQUEDUCT_WHEEL: u32 = 0xA001;
pub const VOICE_TAG_WATER_WALL: u32 = 0xA002;
const VOICE_TAG_PILOT: u32 = 0xA003;

impl Voice {
    fn is_water_loop(&self) -> bool {
        matches!((self.tag, self.sound),
            (VOICE_TAG_AQUEDUCT_WHEEL, SoundId::AqueductWheelLoop)
            | (VOICE_TAG_WATER_WALL, SoundId::WaterBehindWall)
            | (VOICE_TAG_PILOT, SoundId::PilotStream))
    }
}

/// Single-owner acoustic state tracker for the aqueduct.
/// Emits exact non-stacking commands when flow starts, stops, is plugged, or breaches.
#[derive(Debug, Clone, Copy, Default, Eq, PartialEq)]
pub struct AqueductAcousticState {
    pub wheel_playing: bool,
    pub wall_rumble_playing: bool,
}

impl AqueductAcousticState {
    /// Compute the exact commands needed to match live channel state without stacking voices.
    pub fn sync(
        &mut self,
        flowing: bool,
        sealed_water_behind_wall: bool,
        breakthrough: bool,
        world_x: f32,
        world_y: f32,
    ) -> Vec<AudioCommand> {
        let mut cmds = Vec::new();
        if breakthrough {
            if self.wall_rumble_playing {
                cmds.push(AudioCommand::StopVoice { voice_tag: VOICE_TAG_WATER_WALL });
                self.wall_rumble_playing = false;
            }
            cmds.push(AudioCommand::PlayVoice {
                voice_tag: VOICE_TAG_WATER_WALL,
                sound: SoundId::WaterBreakthrough,
                priority: 8,
                gain: 0.75,
                world_x,
                world_y,
                seed: 0xB8EA,
            });
        } else if sealed_water_behind_wall && !self.wall_rumble_playing {
            self.wall_rumble_playing = true;
            cmds.push(AudioCommand::PlayVoice {
                voice_tag: VOICE_TAG_WATER_WALL,
                sound: SoundId::WaterBehindWall,
                priority: 4,
                gain: 0.35,
                world_x,
                world_y,
                seed: 0x7147,
            });
        } else if !sealed_water_behind_wall && self.wall_rumble_playing {
            self.wall_rumble_playing = false;
            cmds.push(AudioCommand::StopVoice { voice_tag: VOICE_TAG_WATER_WALL });
        }

        if flowing && !self.wheel_playing {
            self.wheel_playing = true;
            cmds.push(AudioCommand::PlayVoice {
                voice_tag: VOICE_TAG_AQUEDUCT_WHEEL,
                sound: SoundId::AqueductWheelLoop,
                priority: 6,
                gain: 0.55,
                world_x,
                world_y,
                seed: 0xA001,
            });
        } else if !flowing && self.wheel_playing {
            self.wheel_playing = false;
            cmds.push(AudioCommand::StopVoice { voice_tag: VOICE_TAG_AQUEDUCT_WHEEL });
        }
        cmds
    }
}
