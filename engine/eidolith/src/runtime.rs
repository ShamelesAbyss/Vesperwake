//! Unified EIDOLITH Engine Runtime — cohesive, reusable orchestrator integrating
//! VELOCITY, KINETIC, STRATA, RESONANCE, AEGIS, and SENTINEL.
//!
//! Ownership contract (eliminates simulation/audio mutable aliasing):
//!   - `EidolithRuntime` is owned exclusively by the simulation/main thread.
//!   - `EidolithAudioStream` is extracted ONCE via `take_audio_stream()` and owned
//!     exclusively by the real-time audio callback thread.
//!   - Communication between them flows solely through `Arc<AudioChannel<128>>`
//!     (out-of-band atomic control registers + wait-free SPSC voice ring).
//!
//! Zero Vesperwake-specific creative content or lore lives in this module.

use crate::aegis::{
    AegisEngine, EnforcementState, InvariantBounds, ProtectedU64, ResponsePolicy,
    SaveIntegritySeal, SaveSealStatus, SimulationInvariantChecker,
};
use crate::kinetic::{
    step_body, KinematicBody, MoveIntent, PhysicsParams, SolidTileQuery, WorldTileCoord,
};
use crate::resonance::{AudioChannel, AudioCommand, AudioFocusState, AudioMixer, BiomeId, SoundId};
use crate::sentinel::{
    FrameSample, LifecycleState, SentinelSummary, SentinelTelemetry, WorkloadKind,
};
use crate::strata::{StrataWorld, VerticalStratum, WorldSizePreset};
use crate::velocity::{FrameArena, PacingDecision, RefreshGovernor, ThermalState};
use crate::vesper_world::{
    BellView, VesperWorld, BELL_QUIET, BELL_STAGGERED, BELL_TELLS, MINE_MINED, PLACE_READY,
};
use std::sync::Arc;
use std::time::Instant;

/// Engine configuration passed once at runtime initialization.
#[derive(Debug, Clone)]
pub struct EngineConfig {
    pub seed: u64,
    pub world_preset: WorldSizePreset,
    pub max_resident_chunks: usize,
    pub display_hz: u32,
    pub sim_tick_hz: u32,
    pub frame_arena_bytes: usize,
    pub sample_rate_hz: f32,
    pub aegis_policy: ResponsePolicy,
    pub workload: WorkloadKind,
}

impl Default for EngineConfig {
    fn default() -> Self {
        Self {
            seed: 1,
            world_preset: WorldSizePreset::Medium,
            max_resident_chunks: 64,
            display_hz: 120,
            sim_tick_hz: 60,
            frame_arena_bytes: 64 * 1024,
            sample_rate_hz: 48_000.0,
            aegis_policy: ResponsePolicy::ObserveOnly,
            workload: WorkloadKind::PlayableEngineValidation,
        }
    }
}

/// Per-frame host input delivered by NEXUS (or any host platform adapter).
#[derive(Debug, Clone, Copy)]
pub struct RuntimeFrameInput {
    pub timestamp_us: u64,
    pub display_hz: u32,
    pub thermal_state: ThermalState,
    pub move_intent: MoveIntent,
    pub audio_focus: AudioFocusState,
    pub gpu_duration_us: Option<u64>,
    pub fold_transition: bool,
}

/// Per-frame runtime output consumed by the renderer/host.
#[derive(Debug, Clone, Copy)]
pub struct RuntimeFrameOutput {
    pub pacing: PacingDecision,
    pub sim_ticks_run: u32,
    pub cpu_duration_us: u64,
    pub aegis_overhead_ns: u64,
    pub enforcement: EnforcementState,
    pub stratum: VerticalStratum,
    pub resident_chunks: usize,
    pub frame_arena_high_water_bytes: usize,
    pub player_anchor: WorldTileCoord,
}

struct StrataSolidQuery<'a> {
    world: &'a StrataWorld,
}

impl<'a> SolidTileQuery for StrataSolidQuery<'a> {
    fn is_solid(&self, coord: WorldTileCoord) -> bool {
        if let Some(mat) = self.world.get_edit(coord.x, coord.y) {
            return mat != 0;
        }
        coord.y >= self.world.surface_height(coord.x)
    }
}

/// Exclusive real-time audio-thread consumer extracted once from `EidolithRuntime`.
/// Safe to send to and own on the AAudio/Oboe callback thread independently of `EidolithRuntime`.
pub struct EidolithAudioStream {
    channel: Arc<AudioChannel<128>>,
    mixer: AudioMixer,
}

impl EidolithAudioStream {
    /// Zero-allocation, non-blocking real-time stereo render callback.
    pub fn render_interleaved_stereo(&mut self, out: &mut [f32]) {
        self.mixer.render_from_channel(&self.channel, out);
    }

    pub fn is_shut_down(&self) -> bool {
        self.mixer.is_shut_down() || self.channel.is_shutdown_requested()
    }
}

/// Cohesive, reusable EIDOLITH engine runtime instance (simulation/main thread owner).
pub struct EidolithRuntime {
    governor: RefreshGovernor,
    arena: FrameArena,
    world: StrataWorld,
    player: KinematicBody,
    physics: PhysicsParams,
    audio_channel: Arc<AudioChannel<128>>,
    audio_stream_pending: Option<EidolithAudioStream>,
    aegis: AegisEngine,
    invariants: SimulationInvariantChecker,
    protected_stats: [ProtectedU64; 4],
    sentinel: SentinelTelemetry,
    save_seal: SaveIntegritySeal,
    voice_seq: u32,
    tile_edits_applied: u64,
    last_edit_event_id: u64,
    world_session_id: u64,
    qa_force_reject_edits: bool,
    vesper_authoritative: bool,
    sky: crate::regional_sky::RegionalSky,
    vesper: VesperWorld,
    field_recorder: crate::field_recorder::FieldRecorder,
    audio_events_sent: u64,
    /// Optional GPU pass duration fed back from the previous completed fence slot.
    last_gpu_us: Option<u64>,
    lifecycle_state: LifecycleState,
    last_timestamp_us: Option<u64>,
    initialized: bool,
}

impl EidolithRuntime {
    pub fn new(config: EngineConfig) -> Result<Self, &'static str> {
        let arena = FrameArena::with_capacity(config.frame_arena_bytes)
            .map_err(|_| "failed to allocate frame arena")?;
        let mut world = StrataWorld::new(
            config.seed,
            config.world_preset,
            config.max_resident_chunks,
        );
        let spawn_y = world.surface_height(0) - 2;
        world.ensure_chunk_loaded(0, spawn_y.div_euclid(32));
        let player = KinematicBody::new(WorldTileCoord::new(0, spawn_y), 0.4, 0.9);
        let protected_stats = [
            ProtectedU64::new(100, config.seed ^ 0x11), // health
            ProtectedU64::new(0, config.seed ^ 0x22),   // score / currency
            ProtectedU64::new(1, config.seed ^ 0x33),   // tier
            ProtectedU64::new(0, config.seed ^ 0x44),   // edits counter
        ];
        let mut key = [0u8; 32];
        for (i, b) in key.iter_mut().enumerate() {
            *b = ((config.seed >> ((i % 8) * 8)) as u8).wrapping_add(i as u8);
        }
        let audio_channel = Arc::new(AudioChannel::new());
        audio_channel.set_listener(0.0, spawn_y as f32, 24.0);
        let audio_stream_pending = Some(EidolithAudioStream {
            channel: Arc::clone(&audio_channel),
            mixer: AudioMixer::new(config.sample_rate_hz),
        });
        Ok(Self {
            governor: RefreshGovernor::new(config.display_hz, config.sim_tick_hz),
            arena,
            world,
            player,
            physics: PhysicsParams::default(),
            audio_channel,
            audio_stream_pending,
            aegis: AegisEngine::new(config.seed, config.sim_tick_hz, config.aegis_policy),
            invariants: SimulationInvariantChecker::new(InvariantBounds::default()),
            protected_stats,
            sentinel: SentinelTelemetry::with_default_capacity(config.workload),
            save_seal: SaveIntegritySeal::new(key),
            voice_seq: 1,
            tile_edits_applied: 0,
            last_edit_event_id: 0,
            world_session_id: 1,
            qa_force_reject_edits: false,
            vesper_authoritative: false,
            sky: Default::default(),
            vesper: VesperWorld::begin(config.seed as i64, 1),
            field_recorder: Default::default(),
            audio_events_sent: 0,
            last_gpu_us: None,
            lifecycle_state: LifecycleState::ActivePlay,
            last_timestamp_us: None,
            initialized: true,
        })
    }

    /// Hand off exclusive ownership of the audio consumer stream to the audio thread.
    /// Returns `Some` at most once; subsequent calls return `None`.
    pub fn take_audio_stream(&mut self) -> Option<EidolithAudioStream> {
        self.audio_stream_pending.take()
    }

    pub fn is_initialized(&self) -> bool {
        self.initialized
    }

    pub fn world(&self) -> &StrataWorld {
        &self.world
    }

    pub fn world_mut(&mut self) -> &mut StrataWorld {
        &mut self.world
    }

    pub fn player(&self) -> &KinematicBody {
        &self.player
    }

    pub fn set_audio_paused(&self, paused: bool) {
        self.audio_channel.set_paused(paused);
    }

    pub fn set_audio_volumes(&self, master: u8, music: u8, ambience: u8, sfx: u8, muted: bool) {
        self.audio_channel.set_volumes(master, music, ambience, sfx, muted);
    }

    pub fn set_audio_mix(&self, levels: [u8;5], muted: bool) {
        self.audio_channel.set_mix(levels,muted);
    }

    pub fn set_music_state(&self, track_id: u8, target_gain_pct: u8) {
        self.audio_channel
            .set_music_state(track_id, (target_gain_pct.min(100) as f32) / 100.0);
    }

    pub fn set_ambience_state(&self, biome_id: u8, rain_pct: u8, underground: bool, target_gain_pct: u8) {
        let biome = match biome_id {
            1 => BiomeId::Lanternfen,
            2 => BiomeId::Cavern,
            3 => BiomeId::Underworld,
            _ => BiomeId::Surface,
        };
        self.audio_channel
            .set_biome_ambience(biome, (target_gain_pct.min(100) as f32) / 100.0);
        self.audio_channel.set_rain_and_depth(rain_pct, underground);
    }

    pub fn audio_event_counters(&self) -> (u64, u64, u64) {
        self.audio_channel.event_counters()
    }

    pub fn stop_all_audio(&self) {
        self.audio_channel.stop_all();
    }

    pub fn enqueue_audio(&self, cmd: AudioCommand) -> bool {
        self.audio_channel.try_push_voice(cmd)
    }

    pub fn tile_edits_applied(&self) -> u64 {
        self.tile_edits_applied
    }

    pub fn audio_events_sent(&self) -> u64 {
        self.audio_events_sent
    }

    /// Synchronize authoritative world/hero/inventory state into STRATA, KINETIC, and AEGIS.
    pub fn sync_world_state(
        &mut self,
        seed: u64,
        player_x: i64,
        player_y: i64,
        hp: u64,
        inv_count: u64,
    ) {
        if self.world.seed() != seed {
            let preset = self.world.preset();
            self.world = StrataWorld::new(seed, preset, 32);
        }
        self.player.anchor = WorldTileCoord::new(player_x, player_y);
        self.audio_channel
            .set_listener(player_x as f32, player_y as f32, 24.0);
        self.world
            .ensure_chunk_loaded(player_x.div_euclid(32), player_y.div_euclid(32));
        let _ = self.protected_stats[0].set(hp);
        let _ = self.protected_stats[1].set(inv_count);
    }

    /// Advance the authoritative world session (invalidates stale edit requests from prior worlds).
    pub fn begin_world_session(&mut self, seed: u64) -> u64 {
        let preset = self.world.preset();
        self.world = StrataWorld::new(seed, preset, 32);
        self.last_edit_event_id = 0;
        self.world_session_id = self.world_session_id.saturating_add(1).max(1);
        self.world_session_id
    }

    pub fn world_session_id(&self) -> u64 {
        self.world_session_id
    }

    /// QA negative-control hook: when true, every tile-edit authorization is refused.
    pub fn set_qa_force_reject_edits(&mut self, reject: bool) {
        self.qa_force_reject_edits = reject;
        self.vesper.qa_force_reject_edits = reject;
    }

    /// Access authoritative VesperWorld state (read-only).
    pub fn vesper(&self) -> &VesperWorld {
        &self.vesper
    }

    /// Start a new authoritative VesperWorld expedition on `seed` with a fresh session ID.
    pub fn vesper_begin(&mut self, seed: i64) -> u64 {
        let next_sid = self.world_session_id.saturating_add(1).max(1);
        self.world_session_id = next_sid;
        self.last_edit_event_id = 0;
        self.vesper_authoritative = true;
        self.vesper = VesperWorld::begin(seed, next_sid);
        self.field_recorder=Default::default();
        self.audio_channel.stop_all();
        self.sky=Default::default();
        self.publish_acoustics();
        self.vesper.qa_force_reject_edits = self.qa_force_reject_edits;
        self.audio_channel
            .set_listener(self.vesper.x as f32, self.vesper.y as f32, 24.0);
        next_sid
    }

    pub fn vesper_begin_continental(&mut self, key: crate::worldforge::WorldKey) -> Option<u64> {
        let next = self.world_session_id.checked_add(1)?.max(1);
        let mut world = VesperWorld::begin_deep_country(key, next)?;
        world.qa_force_reject_edits = self.qa_force_reject_edits;
        self.world_session_id = next;
        self.last_edit_event_id = 0;
        self.vesper_authoritative = true;
        self.vesper = world;
        self.field_recorder=Default::default();
        self.audio_channel.stop_all();
        self.sky=Default::default();
        self.publish_acoustics();
        self.publish_waterworks();
        self.audio_channel.set_listener(self.vesper.x as f32, self.vesper.y as f32, 24.0);
        Some(next)
    }

    /// Decode and adopt a saved `VSPR` v1/v2/v3 world as the single Rust authority.
    pub fn vesper_decode(&mut self, bytes: &[u8]) -> Result<u64, &'static str> {
        let next_sid = self.world_session_id.saturating_add(1).max(1);
        let started = std::time::Instant::now();
        let mut decoded = VesperWorld::decode_save(bytes, next_sid)?;
        let decode_us = started.elapsed().as_micros().min(i32::MAX as u128) as i32;
        decoded.qa_force_reject_edits = self.qa_force_reject_edits;
        self.world_session_id = next_sid;
        self.last_edit_event_id = 0;
        self.vesper_authoritative = true;
        self.vesper = decoded;
        self.field_recorder=Default::default();
        self.field_recorder.decode_us=decode_us;
        self.audio_channel.stop_all();
        self.sky=Default::default();
        self.publish_acoustics();
        self.publish_waterworks();
        self.audio_channel
            .set_listener(self.vesper.x as f32, self.vesper.y as f32, 24.0);
        Ok(next_sid)
    }

    /// Encode the authoritative Rust VesperWorld to `VSPR` v3 bytes.
    pub fn vesper_encode(&self) -> Vec<u8> {
        let started = std::time::Instant::now();
        let bytes = self.vesper.encode_save();
        self.field_recorder.encode_us.store(started.elapsed().as_micros().min(i32::MAX as u128) as i32,
            std::sync::atomic::Ordering::Relaxed);
        bytes
    }

    fn publish_waterworks(&self) {
        if let Some(l) = &self.vesper.roots.leat {
            let c = &l.water;
            if let Some((x, y)) = Self::flowing_pilot(l) {
                self.audio_channel.pilot_stream(x as i16, y as i16);
            } else {
                self.audio_channel.waterworks(l.x as i16, l.y as i16, c.wheel_rpm,
                    c.active_flow_rate == 0 && c.stored_volume > 0);
            }
        } else if let Some(plan) = self.vesper.world_plan() {
            // Even an untouched intake has a bounded initial head. Publish its
            // position on arrival without operating it or creating save state.
            let s = crate::river_memory::select_waterworks(plan);
            let held = crate::river_memory::RiverChannel::new(s.family).stored_volume > 0;
            self.audio_channel.waterworks(s.anchor_x as i16, s.anchor_y as i16, 0, held);
        }
    }

    fn flowing_pilot(l: &crate::leat::Leat) -> Option<(i32, i32)> {
        let c = &l.water;
        if c.active_flow_rate == 0 || c.wheel_rpm != 0 {
            return None;
        }
        c.grates.keys().copied().find(|&(_, y)| y == l.y + 1)
    }

    // Bounded simulation-lane observation. No rendering-thread world reads.
    pub fn aion_host(&mut self, input: u32) -> [i32; 28] {
        if !self.initialized { return [0; 28]; }
        let mut report = crate::aion_host::observe(&mut self.field_recorder.director, &self.vesper, input);
        if input == 1 && report[0] == crate::aion_host::AION {
            report[19..23].copy_from_slice(&self.vesper.arbor_reading());
            report[23]=self.field_recorder.encode_us.load(std::sync::atomic::Ordering::Relaxed);
            report[24]=self.field_recorder.decode_us;
        }
        report
    }

    pub fn presentation_page(&self,page:i32)->[i32;28] {
        // Read-only HK query. Two signed bytes carry the exact normalized
        // axes of verb 259. Keep ordinary RRT1 pages and commands untouched.
        if page >> 16 == 0x484b {
            let w = &self.vesper;
            let mut out = [0; 28];
            if self.vesper_authoritative && w.continental_key().is_some()
                && !w.qa_force_reject_edits && w.roots.hearth.hp > 0
            {
                let dx = i32::from((page >> 8) as i8);
                let dy = i32::from(page as i8);
                if let Some((x, y)) = w.grapple_anchor(dx, dy) {
                    out[..3].copy_from_slice(&[page, x, y]);
                }
            }
            return out;
        }
        if page==107 {
            return self.vesper.irrigation_page();
        }
        if page==crate::field_recorder::PAGE {
            return self.field_recorder.page(&self.vesper);
        }
        let mut words=self.vesper.roots_frame(page);
        if page==96 && self.vesper.continental_key().is_some(){self.sky.report(&mut words);self.vesper.action_report(&mut words);}
        words
    }

    fn publish_acoustics(&mut self) {
        let world = &self.vesper;
        let x = world.x.floor() as i32;
        let y = (world.y + 0.72).round() as i32;
        let night = (7920..13392).contains(&world.clock_ticks.rem_euclid(14_400));
        let roof = world.weather_is_rain(x) && world.is_sheltered_at(x, y - 1);
        if world.continental_key().is_none() {
            // Classic already supplies RegionClimate via set_ambience_state.
            self.audio_channel.set_classic_scene(night, roof);
            return;
        }
        self.sky.observe(world,x,y);
        let region = self.sky.region();
        self.audio_channel.set_landscape(region, night, roof, world.wild.hunt.as_ref().map_or(0, |hunt| hunt.score_id()),Some(self.sky.approach()));
    }

    /// Advance the authoritative VesperWorld tick (movement, collision, gravity, clock, rain regrowth).
    pub fn vesper_step_tick(&mut self, move_axis: f64, jump_pressed: bool) -> (f64, f64, f64, i64, i64, i32) {
        let previous=self.vesper.roots.leat.as_ref().map(|l|(l.water.tick,l.water.active_flow_rate,l.water.marl_available));
        let stopwatch=self.field_recorder.start(&self.vesper);
        self.vesper.step_tick(move_axis, jump_pressed);
        if let Some(start)=stopwatch { self.field_recorder.finish(&self.vesper,start); }
        if self.vesper.clock_ticks % 6 == 1 { self.publish_acoustics(); }
        if let (Some((tick,flow,marl)),Some(l))=(previous,&self.vesper.roots.leat){
            if tick!=l.water.tick {
                self.publish_waterworks();
                let sound=if flow==0 && l.water.active_flow_rate>0 {Some(SoundId::WaterBreakthrough)}
                    else if l.water.marl_available>marl {Some(SoundId::LanternMarlChime)}else{None};
                if let Some(sound)=sound{
                    let (x, y) = Self::flowing_pilot(l).unwrap_or((l.x, l.y));
                    self.play_gameplay_sound(sound,6,0.60,x as f32 + 0.5-self.vesper.x as f32,y as f32 + 0.5-self.vesper.y as f32);
                }
            }
        }
        self.player.anchor = WorldTileCoord::new(self.vesper.x.floor() as i64, self.vesper.y.floor() as i64);
        self.audio_channel
            .set_listener(self.vesper.x as f32, self.vesper.y as f32, 24.0);
        let flags = i32::from(self.vesper.is_grounded())
            | (i32::from(self.vesper.jump_held) << 1)
            | (i32::from(self.vesper.grounded_last_tick) << 2);
        (
            self.vesper.x,
            self.vesper.y,
            self.vesper.vy,
            self.vesper.clock_ticks,
            self.vesper.terrain_epoch,
            flags,
        )
    }

    /// Emit exactly one strike on commit. Inspect the credited material, since
    /// the actual tile and its ore marker have already gone by that point.
    pub fn vesper_mut(&mut self) -> &mut VesperWorld {
        &mut self.vesper
    }

    pub fn vesper_work_mine(&mut self, session_id: u64, event_id: u64, tx: i32, ty: i32) -> i32 {
        use crate::vesper_world::{TILE_EARTH, TILE_LUMEN, TILE_MOSS};
        let inventory = self.vesper.inventory;
        let ore = self.vesper_mineral_state();
        let res = self.vesper.work_mine(session_id, event_id, tx, ty);
        if res == MINE_MINED {
            self.tile_edits_applied = self.tile_edits_applied.saturating_add(1);
            let dx = tx as f32 - self.vesper.x as f32;
            let dy = ty as f32 - self.vesper.y as f32;
            let gained = |id: u8| self.vesper.inventory[id as usize] > inventory[id as usize];
            let sound = if gained(TILE_LUMEN) || self.vesper_mineral_state() != ore {
                SoundId::VeinBreak
            } else if gained(TILE_MOSS) || gained(TILE_EARTH) {
                SoundId::EarthCut
            } else {
                SoundId::MiningImpact
            };
            self.play_gameplay_sound(sound, 6, 0.85, dx, dy);
        }
        res
    }

    /// Authoritative placement; emits RESONANCE Placement strictly on commit.
    pub fn vesper_place(&mut self, session_id: u64, event_id: u64, tx: i32, ty: i32, tile: u8) -> i32 {
        let res = self.vesper.place(session_id, event_id, tx, ty, tile);
        if res == PLACE_READY {
            self.tile_edits_applied = self.tile_edits_applied.saturating_add(1);
            let dx = tx as f32 - self.vesper.x as f32;
            let dy = ty as f32 - self.vesper.y as f32;
            self.play_gameplay_sound(SoundId::Placement, 6, 0.80, dx, dy);
        }
        res
    }

    pub fn road_use(&mut self, sid: u64, revision: u32, verb: i32, rune: i32) -> bool {
        self.vesper_authoritative && if self.vesper.continental_key().is_some() {
            // One movement sample for this tick only. Never let a delayed
            // hold cross a generation, jump, menu pause or world switch.
            if verb == 264 {
                let w = &mut self.vesper;
                sid != 0 && sid == w.world_session_id && !w.qa_force_reject_edits
                    && rune == 1 && revision == w.clock_ticks as u32 && w.queue_down()
            } else if verb == 267 {
                // A field dodge has one signed direction, never a packed aim vector.
                let w = &mut self.vesper;
                sid != 0 && sid == w.world_session_id && !w.qa_force_reject_edits
                    && matches!(rune, -1 | 1) && w.wild_frame()[10] as u32 == revision
                    && w.begin_field_dodge(rune)
            } else if (259..=263).contains(&verb) {
                let w = &mut self.vesper;
                sid != 0 && sid == w.world_session_id && !w.qa_force_reject_edits
                    && w.roots.hearth.hp > 0 && w.wild_frame()[10] as u32 == revision
                    && w.action_use(verb,rune >> 16,i32::from(rune as i16))
            } else if verb == 281 {
                // A fresh, manually aimed downward field stroke. Like 264,
                // this intent expires with the movement tick that issued it.
                let w = &mut self.vesper;
                sid != 0 && sid == w.world_session_id && !w.qa_force_reject_edits
                    && w.roots.hearth.hp > 0 && revision == w.clock_ticks as u32
                    && w.sun_strike(rune >> 16, i32::from(rune as i16))
            } else if verb == 258 {
                // Signed aim axes share the existing Water Road command envelope.
                // Works both in boss hunts and in open-world directional combat.
                let w = &mut self.vesper;
                sid != 0 && sid == w.world_session_id && !w.qa_force_reject_edits
                    && w.roots.hearth.hp > 0
                    && w.wild_frame()[10] as u32 == revision
                    && w.try_hunt_attack(rune >> 16, i32::from(rune as i16))
            } else if verb>=120 { self.vesper.roots_command(sid,revision,verb,rune) }
            else if self.vesper.roots.hearth.hp<=0 { false }
            else if verb>=80 { self.vesper.wild_use(sid,revision,verb) } else if self.vesper.wild.hunt.is_some() {false} else {self.vesper.trail_use(sid, revision, verb)}
        } else {
            self.vesper.road_use(sid, revision, verb, rune)
        }
    }

    pub fn vesper_craft(&mut self, recipe_id: u32, amount: i32) -> bool {
        let ok = match recipe_id {
            crate::vesper_world::RECIPE_FLINT_KNIFE
            | crate::vesper_world::RECIPE_COPPER_PICK => {
                amount == 1 && self.vesper.craft_mineral_tool(recipe_id)
            }
            _ => self.vesper.craft(recipe_id, amount),
        };
        if ok {
            self.play_gameplay_sound(SoundId::Craft, 5, 0.75, 0.0, 0.0);
        }
        ok
    }

    pub fn vesper_mineral_state(&self) -> [i32; 4] {
        [
            i32::from(self.vesper.tool_tier),
            self.vesper.flint,
            self.vesper.copper,
            self.vesper.iron,
        ]
    }

    pub fn vesper_craft_pick(&mut self) -> bool {
        let ok = self.vesper.craft_mossbound_pick();
        if ok {
            self.play_gameplay_sound(SoundId::Craft, 6, 0.85, 0.0, 0.0);
        }
        ok
    }

    pub fn vesper_build_camp(&mut self, x0: i32, y0: i32) -> bool {
        let ok = self.vesper.build_camp(x0, y0);
        if ok {
            self.play_gameplay_sound(SoundId::Placement, 6, 0.85, x0 as f32 - self.vesper.x as f32, y0 as f32 - self.vesper.y as f32);
        }
        ok
    }

    pub fn vesper_build_switchback(&mut self, x0: i32, y0: i32, dir: i32) -> bool {
        let ok = self.vesper.build_switchback(x0, y0, dir);
        if ok {
            self.play_gameplay_sound(SoundId::Placement, 6, 0.85, x0 as f32 - self.vesper.x as f32, y0 as f32 - self.vesper.y as f32);
        }
        ok
    }

    pub fn vesper_pilot_cut(&mut self, tx: i32, ty: i32, dir: i32) -> bool {
        let ok = self.vesper.pilot_cut(tx, ty, dir);
        if ok {
            self.play_gameplay_sound(SoundId::MiningImpact, 6, 0.85, tx as f32 - self.vesper.x as f32, ty as f32 - self.vesper.y as f32);
        }
        ok
    }

    pub fn vesper_spend_lumen(&mut self) -> bool {
        self.vesper.spend_lumen_charge()
    }

    #[cfg(feature = "horizon-comparison")]
    pub fn horizon_view_stats(&self) -> Option<[u64; 6]> {
        self.vesper.horizon_view_stats()
    }

    pub fn river_view_stats(&self) -> Option<[u64; 8]> {
        self.vesper.river_view_stats()
    }

    pub fn vesper_sample_viewport(&self, left: i32, top: i32, cols: usize, rows: usize, out: &mut [u8]) -> usize {
        self.vesper.sample_viewport(left, top, cols, rows, out)
    }

    pub fn vesper_sample_basin(&self, left:i32, top:i32, cols:usize, rows:usize, out:&mut [u8]) -> usize {
        self.vesper.sample_basin_field(left,top,cols,rows,out)
    }

    pub fn vesper_sample_lit(&self, left:i32, top:i32, cols:usize, rows:usize, out:&mut [u8]) -> usize {
        self.vesper.sample_lit_field(left,top,cols,rows,out)
    }

    pub fn river_glow_stats(&self) -> [u64;4] {
        self.vesper.river_glow_stats()
    }

    pub fn vesper_sample_field(&self, left: i32, top: i32, cols: usize, rows: usize, out: &mut [u8]) -> usize {
        self.vesper.sample_field(left, top, cols, rows, out)
    }

    pub fn vesper_bell_begin(&mut self, x: i32, y: i32, lamp_x: i32, warning_window: i32) -> bool {
        let ok = self.vesper.bell_begin(x, y, lamp_x, warning_window);
        if ok {
            self.play_gameplay_sound(SoundId::Bell, 7, 0.80, x as f32 - self.vesper.x as f32, y as f32 - self.vesper.y as f32);
        }
        ok
    }

    pub fn vesper_bell_tick(&mut self, guard_pressed: bool) -> BellView {
        let before = self.vesper.bell.view;
        let view = self.vesper.bell_tick(guard_pressed);
        if view.state != before.state {
            match view.state {
                BELL_STAGGERED => {
                    self.play_gameplay_sound(SoundId::Echo, 7, 0.85, 0.0, 0.0);
                }
                BELL_QUIET => {
                    self.play_gameplay_sound(SoundId::WayYouMade, 8, 0.90, 0.0, 0.0);
                }
                _ => {}
            }
        } else if view.state == BELL_TELLS && view.guard_window && !before.guard_window {
            self.play_gameplay_sound(SoundId::Bell, 7, 0.75, 0.0, 0.0);
        }
        view
    }

    pub fn vesper_bell_cancel(&mut self) {
        self.vesper.bell_cancel();
    }

    /// Authoritative pre-commit gate verifying session, monotonic event_id, QA reject flag,
    /// and AEGIS reach invariant before committing in STRATA and emitting a single audio cue.
    #[allow(clippy::too_many_arguments)]
    pub fn authorize_tile_edit(
        &mut self,
        session_id: u64,
        event_id: u64,
        tile_x: i64,
        tile_y: i64,
        new_material: u16,
        player_x: f32,
        player_y: f32,
    ) -> Result<u64, &'static str> {
        if self.qa_force_reject_edits {
            return Err("rejected by native QA negative control");
        }
        if session_id == 0 || session_id != self.world_session_id {
            return Err("stale world session");
        }
        self.apply_tile_edit_with_event_id(event_id, tile_x, tile_y, new_material, player_x, player_y)
    }

    /// Authoritative deterministic 4-substep kinematic tick (matching Vesperwake physics constants)
    /// executed inside Rust/KINETIC against the local 5x5 solid bitmask centered at `(floor(x), floor(y))`.
    /// Bit layout: `bit = (dy + 2) * 5 + (dx + 2)` for `dx, dy in -2..=2`.
    #[allow(clippy::too_many_arguments)]
    pub fn step_authoritative_body(
        &mut self,
        x: f64,
        y: f64,
        vy: f64,
        jump_held: bool,
        move_axis: f64,
        jump_pressed: bool,
        solid_mask_5x5: u32,
    ) -> (f64, f64, f64, bool, bool) {
        let base_x = x.floor() as i64;
        let base_y = y.floor() as i64;
        let blocked = |px: f64, py: f64| -> bool {
            let y0 = (py - 0.72).floor() as i64;
            let y1 = (py + 0.719_999).floor() as i64;
            let x0 = (px - 0.28).floor() as i64;
            let x1 = (px + 0.279_999).floor() as i64;
            for ty in y0..=y1 {
                for tx in x0..=x1 {
                    let dx = tx - base_x;
                    let dy = ty - base_y;
                    if (-2..=2).contains(&dx) && (-2..=2).contains(&dy) {
                        let bit = ((dy + 2) * 5 + (dx + 2)) as u32;
                        if (solid_mask_5x5 & (1u32 << bit)) != 0 {
                            return true;
                        }
                    }
                }
            }
            false
        };

        let axis = if move_axis.is_finite() {
            move_axis.clamp(-1.0, 1.0)
        } else {
            0.0
        };
        let mut px = x;
        let mut py = y;
        let next_x = px + axis * 0.11;
        if !blocked(next_x, py) {
            px = next_x;
        }
        let mut vel_y = vy;
        if jump_pressed && !jump_held && blocked(px, py + 0.04) {
            vel_y = -0.30;
        }
        vel_y = (vel_y + 0.018).min(0.42);
        let mut grounded = false;
        for _ in 0..4 {
            let step = vel_y / 4.0;
            if !blocked(px, py + step) {
                py += step;
            } else {
                if step > 0.0 {
                    grounded = true;
                }
                vel_y = 0.0;
            }
        }
        self.player.anchor = WorldTileCoord::new(px.floor() as i64, py.floor() as i64);
        (px, py, vel_y, jump_pressed, grounded)
    }

    /// Atomic tile-edit transaction with monotonic `event_id` deduplication.
    /// Rejects stale/replayed event IDs (`event_id <= last_edit_event_id` when `last_edit_event_id > 0`)
    /// and out-of-reach edits without mutating terrain, counters, or queuing audio.
    pub fn apply_tile_edit_with_event_id(
        &mut self,
        event_id: u64,
        tile_x: i64,
        tile_y: i64,
        new_material: u16,
        player_x: f32,
        player_y: f32,
    ) -> Result<u64, &'static str> {
        if event_id == 0 || (self.last_edit_event_id > 0 && event_id <= self.last_edit_event_id) {
            return Err("stale or replayed edit event_id");
        }
        let rev = self.apply_tile_edit(tile_x, tile_y, new_material, player_x, player_y)?;
        self.last_edit_event_id = event_id;
        Ok(rev)
    }

    pub fn last_edit_event_id(&self) -> u64 {
        self.last_edit_event_id
    }

    /// Validate mining/placement reach via AEGIS, commit sparse edit in STRATA,
    /// increment protected edit counter, and dispatch real RESONANCE gameplay audio.
    pub fn apply_tile_edit(
        &mut self,
        tile_x: i64,
        tile_y: i64,
        new_material: u16,
        player_x: f32,
        player_y: f32,
    ) -> Result<u64, &'static str> {
        let tx = tile_x.clamp(i32::MIN as i64, i32::MAX as i64) as i32;
        let ty = tile_y.clamp(i32::MIN as i64, i32::MAX as i64) as i32;
        if !self.invariants.check_mining_reach(player_x, player_y, tx, ty) {
            return Err("tile edit out of reach");
        }
        let rev = self.world.set_edit(tile_x, tile_y, new_material);
        self.tile_edits_applied = self.tile_edits_applied.saturating_add(1);
        let prev = self.protected_stats[3].get().unwrap_or(0);
        let _ = self.protected_stats[3].set(prev.saturating_add(1));

        let sound = if new_material == 0 {
            SoundId::MiningImpact
        } else {
            SoundId::Landing
        };
        let dx = (tile_x as f32) - player_x;
        let dy = (tile_y as f32) - player_y;
        self.play_gameplay_sound(sound, 6, 0.85, dx, dy);
        Ok(rev)
    }

    /// Queue a real gameplay sound event into RESONANCE (non-blocking, wait-free SPSC).
    pub fn play_gameplay_sound(
        &mut self,
        sound: SoundId,
        priority: u8,
        gain: f32,
        dx: f32,
        dy: f32,
    ) -> bool {
        let gain = if self.vesper_authoritative {
            gain * crate::regional_sky::spatial_gain(&self.vesper,dx,dy)
        } else {gain};
        let tag = self.voice_seq;
        self.voice_seq = self.voice_seq.wrapping_add(1).max(1);
        let ok = self.audio_channel.try_push_voice(AudioCommand::PlayVoice {
            voice_tag: tag,
            sound,
            priority,
            gain,
            world_x: if self.vesper_authoritative { self.vesper.x as f32 } else { self.player.anchor.x as f32 } + dx,
            world_y: if self.vesper_authoritative { self.vesper.y as f32 } else { self.player.anchor.y as f32 } + dy,
            seed: tag.wrapping_mul(2_654_435_761),
        });
        if ok {
            self.audio_events_sent = self.audio_events_sent.saturating_add(1);
        }
        ok
    }

    /// Seal arbitrary serialized save bytes with AEGIS HMAC-SHA256.
    pub fn seal_save_bytes(&self, payload: &[u8]) -> [u8; 32] {
        self.save_seal.seal(payload)
    }

    /// Verify serialized save bytes against an AEGIS HMAC-SHA256 tag.
    pub fn verify_save_bytes(&self, payload: &[u8], tag: &[u8; 32]) -> SaveSealStatus {
        self.save_seal.verify(payload, tag)
    }

    pub fn set_lifecycle_state(&mut self, state: LifecycleState) {
        self.lifecycle_state = state;
    }

    pub fn set_last_gpu_duration_us(&mut self, gpu_us: Option<u64>) {
        self.last_gpu_us = gpu_us;
    }

    /// Execute one unified frame across VELOCITY, KINETIC, STRATA, RESONANCE, AEGIS, and SENTINEL.
    pub fn step_frame(&mut self, input: RuntimeFrameInput) -> RuntimeFrameOutput {
        let start = Instant::now();
        self.arena.reset();
        self.governor.set_display_hz(input.display_hz);
        self.governor.set_thermal_state(input.thermal_state);
        self.sentinel.record_thermal(input.thermal_state);
        if input.fold_transition {
            self.sentinel.record_fold_transition();
        }
        // Out-of-band atomic control update (guaranteed even if transient voice ring is full).
        self.audio_channel.set_focus(input.audio_focus);

        // 1. VELOCITY frame pacing & fixed simulation budget.
        let prev_cpu_est = self.governor.ewma_frame_us().round().max(1.0) as u64;
        let pacing = self.governor.step(input.timestamp_us, prev_cpu_est);

        // 2. KINETIC fixed-step simulation + STRATA chunk streaming.
        // Single-authority guarantee: when VesperWorld owns the live player, step_frame
        // never runs a second KINETIC player tick behind vesper_step_tick.
        if !self.vesper_authoritative {
            let dt = (pacing.sim_step_us as f64 / 1_000_000.0) as f32;
            for _ in 0..pacing.sim_ticks {
                let query = StrataSolidQuery { world: &self.world };
                let _ev = step_body(&mut self.player, input.move_intent, &self.physics, dt, &query);
            }
        }
        let cx = self.player.anchor.x.div_euclid(32);
        let cy = self.player.anchor.y.div_euclid(32);
        self.world.ensure_chunk_loaded(cx, cy);
        let stratum = self.world.classify_stratum(if self.vesper_authoritative {
            self.vesper.y as i64
        } else {
            self.player.anchor.y
        });
        if !self.vesper_authoritative {
            let biome = match stratum {
                VerticalStratum::AstralFrontier
                | VerticalStratum::EmpyreanReach
                | VerticalStratum::Surface => BiomeId::Surface,
                VerticalStratum::Rootlands => BiomeId::Lanternfen,
                VerticalStratum::HollowDeeps
                | VerticalStratum::BuriedAges
                | VerticalStratum::AbyssalCrust => BiomeId::Cavern,
                VerticalStratum::Infernum => BiomeId::Underworld,
            };
            self.audio_channel.set_biome_ambience(biome, 0.4);
            self.audio_channel.set_listener(
                self.player.anchor.x as f32 + self.player.local_x,
                self.player.anchor.y as f32 + self.player.local_y,
                24.0,
            );
        }

        // 3. AEGIS bounded runtime integrity tick.
        let aegis_ns = self.aegis.tick_async_budget(
            input.timestamp_us,
            pacing.sim_ticks,
            &mut self.protected_stats,
        );

        let cpu_us = start.elapsed().as_micros() as u64;
        let frame_interval_us = self
            .last_timestamp_us
            .and_then(|prev| input.timestamp_us.checked_sub(prev))
            .filter(|&dt| dt > 0 && dt <= 1_000_000);
        self.last_timestamp_us = Some(input.timestamp_us);
        let gpu_us = input.gpu_duration_us.or(self.last_gpu_us.take());
        let total_us = gpu_us.map_or(cpu_us, |g| cpu_us.saturating_add(g));
        let resident_chunks = self.world.resident_chunk_count();
        let arena_hw = self.arena.high_water_bytes();

        // 4. SENTINEL ring-buffer telemetry.
        self.sentinel.record(FrameSample {
            total_us,
            cpu_us,
            frame_interval_us,
            gpu_us,
            aegis_ns: Some(aegis_ns),
            arena_high_water_bytes: arena_hw,
            resident_chunks: resident_chunks as u32,
            lifecycle_state: self.lifecycle_state,
        });

        RuntimeFrameOutput {
            pacing,
            sim_ticks_run: pacing.sim_ticks,
            cpu_duration_us: cpu_us,
            aegis_overhead_ns: aegis_ns,
            enforcement: self.aegis.enforcement(),
            stratum,
            resident_chunks,
            frame_arena_high_water_bytes: arena_hw,
            player_anchor: self.player.anchor,
        }
    }

    /// Export sparse world snapshot sealed with AEGIS HMAC-SHA256.
    pub fn export_sealed_world_snapshot(&self) -> (Vec<u8>, [u8; 32]) {
        let data = self.world.export_sparse_snapshot();
        let tag = self.save_seal.seal(&data);
        (data, tag)
    }

    pub fn verify_world_snapshot(&self, data: &[u8], tag: &[u8; 32]) -> SaveSealStatus {
        self.save_seal.verify(data, tag)
    }

    pub fn sentinel_summary(&mut self) -> SentinelSummary {
        self.sentinel.summarize()
    }

    pub fn export_sentinel_json(&mut self) -> String {
        use std::fmt::Write;
        let mut json = self.sentinel.export_json();
        let (track, pct, frames) = self.audio_channel.rendered_music();
        let (mode, rpm, voices, water_frames) = self.audio_channel.rendered_water();
        if json.ends_with('}') {
            json.pop();
            let _ = write!(json, r#","water_mode":{mode},"water_rpm":{rpm},"water_voices":{voices},"water_frames":{water_frames}"#);
            let _ = write!(json, r#","music_track":{track},"music_gain_pct":{pct},"music_frames":{frames}}}"#);
        }
        json
    }

    /// Request permanent audio shutdown and mark runtime uninitialized.
    pub fn shutdown(&mut self) {
        self.field_recorder.director = None;
        self.audio_channel.request_shutdown();
        self.initialized = false;
    }
}

impl Drop for EidolithRuntime {
    fn drop(&mut self) {
        self.audio_channel.request_shutdown();
    }
}
