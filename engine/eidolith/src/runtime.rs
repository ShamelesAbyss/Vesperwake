//! Unified EIDOLITH Engine Runtime — cohesive, reusable orchestrator integrating
//! VELOCITY, KINETIC, STRATA, RESONANCE, AEGIS, and SENTINEL.
//!
//! Zero Vesperwake-specific creative content or lore lives in this module.
//! Any independent procedural game can configure and drive `EidolithRuntime`.

use crate::aegis::{AegisEngine, EnforcementState, ProtectedU64, ResponsePolicy, SaveIntegritySeal, SaveSealStatus};
use crate::kinetic::{
    step_body, KinematicBody, MoveIntent, PhysicsParams, SolidTileQuery, WorldTileCoord,
};
use crate::resonance::{AudioCommand, AudioCommandQueue, AudioFocusState, AudioMixer, BiomeId};
use crate::sentinel::{FrameSample, SentinelSummary, SentinelTelemetry, WorkloadKind};
use crate::strata::{StrataWorld, VerticalStratum, WorldSizePreset};
use crate::velocity::{FrameArena, PacingDecision, RefreshGovernor, ThermalState};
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

/// Cohesive, reusable EIDOLITH engine runtime instance.
pub struct EidolithRuntime {
    governor: RefreshGovernor,
    arena: FrameArena,
    world: StrataWorld,
    player: KinematicBody,
    physics: PhysicsParams,
    audio_queue: AudioCommandQueue<128>,
    audio_mixer: AudioMixer,
    aegis: AegisEngine,
    protected_stats: [ProtectedU64; 4],
    sentinel: SentinelTelemetry,
    save_seal: SaveIntegritySeal,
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
        Ok(Self {
            governor: RefreshGovernor::new(config.display_hz, config.sim_tick_hz),
            arena,
            world,
            player,
            physics: PhysicsParams::default(),
            audio_queue: AudioCommandQueue::new(),
            audio_mixer: AudioMixer::new(config.sample_rate_hz),
            aegis: AegisEngine::new(config.seed, config.sim_tick_hz, config.aegis_policy),
            protected_stats,
            sentinel: SentinelTelemetry::with_default_capacity(config.workload),
            save_seal: SaveIntegritySeal::new(key),
            initialized: true,
        })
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

    pub fn enqueue_audio(&self, cmd: AudioCommand) -> bool {
        self.audio_queue.try_push(cmd)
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
        let _ = self.audio_queue.try_push(AudioCommand::SetFocusState(input.audio_focus));

        // 1. VELOCITY frame pacing & fixed simulation budget.
        let prev_cpu_est = self.governor.ewma_frame_us().round().max(1.0) as u64;
        let pacing = self.governor.step(input.timestamp_us, prev_cpu_est);

        // 2. KINETIC fixed-step simulation + STRATA chunk streaming.
        let dt = (pacing.sim_step_us as f64 / 1_000_000.0) as f32;
        for _ in 0..pacing.sim_ticks {
            let query = StrataSolidQuery { world: &self.world };
            let _ev = step_body(&mut self.player, input.move_intent, &self.physics, dt, &query);
        }
        let cx = self.player.anchor.x.div_euclid(32);
        let cy = self.player.anchor.y.div_euclid(32);
        self.world.ensure_chunk_loaded(cx, cy);
        let stratum = self.world.classify_stratum(self.player.anchor.y);
        let biome = match stratum {
            VerticalStratum::AstralFrontier | VerticalStratum::EmpyreanReach | VerticalStratum::Surface => BiomeId::Surface,
            VerticalStratum::Rootlands => BiomeId::Lanternfen,
            VerticalStratum::HollowDeeps | VerticalStratum::BuriedAges | VerticalStratum::AbyssalCrust => BiomeId::Cavern,
            VerticalStratum::Infernum => BiomeId::Underworld,
        };
        let _ = self.audio_queue.try_push(AudioCommand::SetBiomeAmbience {
            biome,
            target_gain: 0.4,
        });

        // 3. AEGIS bounded runtime integrity tick.
        let aegis_ns = self.aegis.tick_async_budget(
            input.timestamp_us,
            pacing.sim_ticks,
            &mut self.protected_stats,
        );

        let cpu_us = start.elapsed().as_micros() as u64;
        let total_us = input.gpu_duration_us.map_or(cpu_us, |g| cpu_us.saturating_add(g));
        let resident_chunks = self.world.resident_chunk_count();
        let arena_hw = self.arena.high_water_bytes();

        // 4. SENTINEL ring-buffer telemetry.
        self.sentinel.record(FrameSample {
            total_us,
            cpu_us,
            gpu_us: input.gpu_duration_us,
            aegis_ns: Some(aegis_ns),
            arena_high_water_bytes: arena_hw,
            resident_chunks: resident_chunks as u32,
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

    /// Real-time safe stereo audio render call (drains wait-free SPSC queue, zero allocation).
    pub fn render_audio(&mut self, interleaved_stereo: &mut [f32]) {
        self.audio_mixer.drain_queue(&self.audio_queue);
        self.audio_mixer.render_block(interleaved_stereo);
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
        self.sentinel.export_json()
    }

    pub fn shutdown(&mut self) {
        self.initialized = false;
    }
}
