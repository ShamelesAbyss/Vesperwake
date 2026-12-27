//! AEGIS Governor — Adaptive resource management & coordinated single-budget
//! controller for EIDOLITH v0.6.0 AION.
//!
//! Note: Existing `eidolith::aegis` (runtime integrity / anti-cheat) is preserved
//! untouched. This module manages compute, memory, streaming, rendering, and
//! diagnostic budgets under host and OS constraints.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.

#![forbid(unsafe_code)]

use crate::velocity::ThermalState;

/// Hard floor / safety clamps honoring host/OS limits across all profiles.
pub const AEGIS_HARD_MIN_CACHE_BYTES: u64 = 1024 * 1024;
pub const AEGIS_EMERGENCY_MEM_PERMILLE: u16 = 920;
pub const AEGIS_MEM_DEADBAND_PERMILLE: u16 = 120;
pub const AEGIS_DEFAULT_STALE_TELEMETRY_US: u64 = 2_000_000;
pub const AEGIS_DOWNSTEP_CONFIRM_FRAMES: u32 = 3;
pub const AEGIS_UPSTEP_RECOVERY_FRAMES: u32 = 60;

/// User/host-selectable resource profile with documented ceilings.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum AegisProfile {
    Efficiency = 0,
    Balanced = 1,
    Performance = 2,
    Overdrive = 3,
}

impl AegisProfile {
    pub const fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::Efficiency),
            1 => Some(Self::Balanced),
            2 => Some(Self::Performance),
            3 => Some(Self::Overdrive),
            _ => None,
        }
    }

    pub const fn ceilings(self) -> AegisProfileCeilings {
        match self {
            Self::Efficiency => AegisProfileCeilings {
                max_workers: 2,
                max_cache_bytes: 24 * 1024 * 1024,
                max_prefetch_rings: 1,
                max_particles: 512,
                lumen_tier: 0, // Low
                allow_post_fx: false,
                allow_reflections: false,
                shadow_update_stride: 3,
                oracle_sample_stride: 32,
                target_budget_ratio_pct: 55,
            },
            Self::Balanced => AegisProfileCeilings {
                max_workers: 4,
                max_cache_bytes: 64 * 1024 * 1024,
                max_prefetch_rings: 2,
                max_particles: 2048,
                lumen_tier: 1, // Medium
                allow_post_fx: true,
                allow_reflections: false,
                shadow_update_stride: 2,
                oracle_sample_stride: 16,
                target_budget_ratio_pct: 66,
            },
            Self::Performance => AegisProfileCeilings {
                max_workers: 8,
                max_cache_bytes: 128 * 1024 * 1024,
                max_prefetch_rings: 3,
                max_particles: 4096,
                lumen_tier: 2, // High
                allow_post_fx: true,
                allow_reflections: true,
                shadow_update_stride: 1,
                oracle_sample_stride: 8,
                target_budget_ratio_pct: 75,
            },
            Self::Overdrive => AegisProfileCeilings {
                max_workers: 16,
                max_cache_bytes: 256 * 1024 * 1024,
                max_prefetch_rings: 4,
                max_particles: 8192,
                lumen_tier: 3, // Ultra
                allow_post_fx: true,
                allow_reflections: true,
                shadow_update_stride: 1,
                oracle_sample_stride: 4,
                target_budget_ratio_pct: 82,
            },
        }
    }
}

/// Static documented ceiling envelope for a profile.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct AegisProfileCeilings {
    pub max_workers: u32,
    pub max_cache_bytes: u64,
    pub max_prefetch_rings: u8,
    pub max_particles: u32,
    pub lumen_tier: u8,
    pub allow_post_fx: bool,
    pub allow_reflections: bool,
    pub shadow_update_stride: u8,
    pub oracle_sample_stride: u32,
    pub target_budget_ratio_pct: u32,
}

/// Explicit host overrides (always clamped to host/OS hardware and thermal safety limits).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct AegisOverrides {
    pub workers: Option<u32>,
    pub cache_bytes: Option<u64>,
    pub prefetch_rings: Option<u8>,
    pub lumen_tier: Option<u8>,
    pub post_fx: Option<bool>,
    pub reflections: Option<bool>,
}

/// Host hardware ceilings reported once or updated on environment change.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct HostHardwareLimits {
    pub logical_cpus: u32,
    pub os_memory_budget_bytes: u64,
    pub default_display_hz: u32,
    pub default_width: u32,
    pub default_height: u32,
}

impl HostHardwareLimits {
    pub fn detect(os_memory_budget_bytes: u64) -> Self {
        let cpus = std::thread::available_parallelism()
            .map(|n| n.get() as u32)
            .unwrap_or(1)
            .clamp(1, 16);
        Self {
            logical_cpus: cpus,
            os_memory_budget_bytes: os_memory_budget_bytes.max(AEGIS_HARD_MIN_CACHE_BYTES),
            default_display_hz: 60,
            default_width: 1280,
            default_height: 720,
        }
    }
}

/// Optional host telemetry snapshot; missing fields trigger documented safe fallbacks.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct HostTelemetryInput {
    pub timestamp_us: u64,
    /// `0..=1000` where `1000` == exhausted.
    pub memory_pressure_permille: Option<u16>,
    pub cpu_time_us: Option<u64>,
    pub gpu_time_us: Option<u64>,
    pub thermal: Option<ThermalState>,
    pub battery_pct: Option<u8>,
    pub on_battery: Option<bool>,
    pub display_hz: Option<u32>,
    pub display_size: Option<(u32, u32)>,
}

/// Explicit machine-readable reason codes explaining every budget decision.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum AegisReasonCode {
    Nominal = 0,
    TelemetryMissingFallback = 1,
    TelemetryStaleFallback = 2,
    ThermalThrottling = 3,
    MemoryPressure = 4,
    EmergencyHostClamp = 5,
    BatterySaver = 6,
    FrameOverBudget = 7,
    Recovering = 8,
    Paused = 9,
    WorkerPoolStartupFallback = 10,
    DisplayChanged = 11,
}

/// Coordinated single budget emitted each frame across all EIDOLITH subsystems.
/// Never alters authoritative simulation tick delta, RNG, timestamps, or persistence.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct AegisBudgetDecision {
    pub profile: AegisProfile,
    pub pressure_level: u8, // 0=full ceiling .. 5=maximum safe shedding
    pub reason: AegisReasonCode,
    pub worker_target: u32,
    pub cache_bytes_budget: u64,
    pub prefetch_rings: u8,
    pub max_particles: u32,
    pub lumen_tier: u8,
    pub allow_post_fx: bool,
    pub allow_reflections: bool,
    pub shadow_update_stride: u8,
    pub oracle_sample_stride: u32,
    pub frame_budget_us: u64,
    pub display_hz: u32,
    pub display_size: (u32, u32),
    pub dropped_optional_hint: u32,
    pub paused: bool,
}

/// Stateful hysteresis controller ensuring stable quality without oscillation or starvation.
pub struct AegisGovernor {
    profile: AegisProfile,
    overrides: AegisOverrides,
    host: HostHardwareLimits,
    stale_threshold_us: u64,
    pressure_level: u8,
    downstep_streak: u32,
    upstep_streak: u32,
    last_reason: AegisReasonCode,
    paused: bool,
    worker_pool_failed: bool,
    display_hz: u32,
    display_size: (u32, u32),
    transition_count: u64,
    last_decision: Option<AegisBudgetDecision>,
    ewma_cpu_us: f64,
    last_display_change_frames: u32,
}

impl AegisGovernor {
    pub fn new(profile: AegisProfile, host: HostHardwareLimits) -> Self {
        Self {
            profile,
            overrides: AegisOverrides::default(),
            host,
            stale_threshold_us: AEGIS_DEFAULT_STALE_TELEMETRY_US,
            pressure_level: 0,
            downstep_streak: 0,
            upstep_streak: 0,
            last_reason: AegisReasonCode::Nominal,
            paused: false,
            worker_pool_failed: false,
            display_hz: host.default_display_hz.max(1),
            display_size: (host.default_width.max(1), host.default_height.max(1)),
            transition_count: 0,
            last_decision: None,
            ewma_cpu_us: 0.0,
            last_display_change_frames: 0,
        }
    }

    pub fn profile(&self) -> AegisProfile {
        self.profile
    }

    pub fn set_profile(&mut self, profile: AegisProfile) {
        if self.profile != profile {
            self.profile = profile;
            self.downstep_streak = 0;
            self.upstep_streak = 0;
            self.transition_count = self.transition_count.saturating_add(1);
        }
    }

    pub fn set_overrides(&mut self, overrides: AegisOverrides) {
        self.overrides = overrides;
    }

    pub fn set_stale_threshold_us(&mut self, us: u64) {
        self.stale_threshold_us = us.max(50_000);
    }

    pub fn pressure_level(&self) -> u8 {
        self.pressure_level
    }

    pub fn transition_count(&self) -> u64 {
        self.transition_count
    }

    pub fn last_decision(&self) -> Option<AegisBudgetDecision> {
        self.last_decision
    }

    pub fn on_pause(&mut self) {
        self.paused = true;
        self.downstep_streak = 0;
        self.upstep_streak = 0;
        self.last_reason = AegisReasonCode::Paused;
    }

    pub fn on_resume(&mut self, _now_us: u64) {
        self.paused = false;
        self.downstep_streak = 0;
        self.upstep_streak = 0;
        self.last_reason = AegisReasonCode::Recovering;
    }

    pub fn on_display_resize(&mut self, width: u32, height: u32, hz: u32) {
        self.display_size = (width.max(1), height.max(1));
        self.display_hz = hz.max(1);
        self.last_display_change_frames = 6;
        self.last_reason = AegisReasonCode::DisplayChanged;
    }

    /// Notify governor that OS worker-pool creation failed; locks `worker_target = 1`.
    pub fn on_worker_pool_failure(&mut self) {
        self.worker_pool_failed = true;
        self.last_reason = AegisReasonCode::WorkerPoolStartupFallback;
    }

    /// Evaluate a single coordinated budget decision with strict shedding order and hysteresis.
    pub fn evaluate(
        &mut self,
        now_us: u64,
        telemetry: Option<HostTelemetryInput>,
        queue_depth: usize,
        _cache_used_bytes: u64,
    ) -> AegisBudgetDecision {
        if self.paused {
            let d = self.build_decision(5, AegisReasonCode::Paused, 0, true);
            self.last_decision = Some(d);
            return d;
        }

        if let Some(ref t) = telemetry {
            if let Some(hz) = t.display_hz {
                let clamped = hz.max(1);
                if clamped != self.display_hz {
                    self.display_hz = clamped;
                    self.last_display_change_frames = 6;
                }
            }
            if let Some((w, h)) = t.display_size {
                self.display_size = (w.max(1), h.max(1));
            }
            if let Some(cpu_us) = t.cpu_time_us {
                if self.ewma_cpu_us == 0.0 {
                    self.ewma_cpu_us = cpu_us as f64;
                } else {
                    self.ewma_cpu_us = self.ewma_cpu_us * 0.8 + (cpu_us as f64) * 0.2;
                }
            }
        }

        let ceil = self.profile.ceilings();
        let period_us = 1_000_000u64 / u64::from(self.display_hz.max(1));
        let frame_budget_us = period_us * u64::from(ceil.target_budget_ratio_pct) / 100;

        // Classify pressure target and reason code.
        let (target_level, reason, emergency) = match telemetry {
            None => (1u8, AegisReasonCode::TelemetryMissingFallback, false),
            Some(t) => {
                let stale = now_us.saturating_sub(t.timestamp_us) > self.stale_threshold_us;
                if stale {
                    (2u8, AegisReasonCode::TelemetryStaleFallback, false)
                } else {
                    let mem = t.memory_pressure_permille;
                    let therm = t.thermal;
                    let bat_low = t.on_battery == Some(true)
                        && t.battery_pct.map_or(false, |b| b <= 20);
                    let any_missing = mem.is_none() || therm.is_none();

                    if therm == Some(ThermalState::Critical)
                        || mem.map_or(false, |m| m >= AEGIS_EMERGENCY_MEM_PERMILLE)
                    {
                        (5u8, AegisReasonCode::EmergencyHostClamp, true)
                    } else if therm == Some(ThermalState::Severe) {
                        (4u8, AegisReasonCode::ThermalThrottling, false)
                    } else if mem.map_or(false, |m| m >= 800) {
                        (3u8, AegisReasonCode::MemoryPressure, false)
                    } else if therm == Some(ThermalState::Moderate) {
                        (2u8, AegisReasonCode::ThermalThrottling, false)
                    } else if bat_low {
                        (2u8, AegisReasonCode::BatterySaver, false)
                    } else if self.ewma_cpu_us > frame_budget_us as f64 * 1.15
                        || t.gpu_time_us.map_or(false, |g| g > frame_budget_us * 115 / 100)
                        || queue_depth > 48
                    {
                        (
                            (self.pressure_level + 1).min(4),
                            AegisReasonCode::FrameOverBudget,
                            false,
                        )
                    } else if any_missing {
                        (1u8, AegisReasonCode::TelemetryMissingFallback, false)
                    } else if mem.map_or(true, |m| m + AEGIS_MEM_DEADBAND_PERMILLE < 800)
                        && self.ewma_cpu_us <= frame_budget_us as f64 * 0.85
                    {
                        (0u8, AegisReasonCode::Nominal, false)
                    } else {
                        (self.pressure_level, self.last_reason, false)
                    }
                }
            }
        };

        // Emergency clamps bypass confirmation wait to protect host OS immediately.
        if emergency {
            if self.pressure_level != target_level {
                self.pressure_level = target_level;
                self.transition_count = self.transition_count.saturating_add(1);
            }
            self.downstep_streak = 0;
            self.upstep_streak = 0;
            self.last_reason = reason;
        } else if target_level > self.pressure_level {
            self.upstep_streak = 0;
            self.downstep_streak = self.downstep_streak.saturating_add(1);
            if self.downstep_streak >= AEGIS_DOWNSTEP_CONFIRM_FRAMES {
                self.pressure_level = self.pressure_level.saturating_add(1).min(5);
                self.downstep_streak = 0;
                self.last_reason = reason;
                self.transition_count = self.transition_count.saturating_add(1);
            }
        } else if target_level < self.pressure_level {
            self.downstep_streak = 0;
            self.upstep_streak = self.upstep_streak.saturating_add(1);
            if self.upstep_streak >= AEGIS_UPSTEP_RECOVERY_FRAMES {
                self.pressure_level = self.pressure_level.saturating_sub(1);
                self.upstep_streak = 0;
                self.last_reason = if self.pressure_level == 0 {
                    AegisReasonCode::Nominal
                } else {
                    AegisReasonCode::Recovering
                };
                self.transition_count = self.transition_count.saturating_add(1);
            }
        } else {
            self.downstep_streak = 0;
            self.upstep_streak = 0;
            if self.last_display_change_frames == 0 {
                self.last_reason = if self.worker_pool_failed {
                    AegisReasonCode::WorkerPoolStartupFallback
                } else {
                    reason
                };
            }
        }

        if self.last_display_change_frames > 0 {
            self.last_display_change_frames -= 1;
            if self.last_display_change_frames == 5 && !emergency {
                self.last_reason = AegisReasonCode::DisplayChanged;
            }
        }

        let effective_reason = if self.worker_pool_failed && !emergency {
            AegisReasonCode::WorkerPoolStartupFallback
        } else {
            self.last_reason
        };

        let dropped_hint = if self.pressure_level >= 2 {
            u32::from(self.pressure_level - 1)
        } else {
            0
        };
        let decision = self.build_decision(self.pressure_level, effective_reason, dropped_hint, false);
        self.last_decision = Some(decision);
        decision
    }

    fn build_decision(
        &self,
        level: u8,
        reason: AegisReasonCode,
        dropped_hint: u32,
        paused: bool,
    ) -> AegisBudgetDecision {
        let ceil = self.profile.ceilings();
        let ov = self.overrides;

        // Apply overrides, then clamp to host/OS hard ceilings.
        let mut workers = ov.workers.unwrap_or(ceil.max_workers).clamp(1, self.host.logical_cpus.max(1));
        let mut cache_bytes = ov
            .cache_bytes
            .unwrap_or(ceil.max_cache_bytes)
            .clamp(AEGIS_HARD_MIN_CACHE_BYTES, self.host.os_memory_budget_bytes);
        let mut prefetch_rings = ov.prefetch_rings.unwrap_or(ceil.max_prefetch_rings).min(4);
        let mut lumen_tier = ov.lumen_tier.unwrap_or(ceil.lumen_tier).min(3);
        let mut allow_post_fx = ov.post_fx.unwrap_or(ceil.allow_post_fx);
        let mut allow_reflections = ov.reflections.unwrap_or(ceil.allow_reflections);
        let mut max_particles = ceil.max_particles;
        let mut shadow_stride = ceil.shadow_update_stride;
        let mut oracle_stride = ceil.oracle_sample_stride;

        // Strict shedding order:
        // Level 1: Diagnostics stride only.
        if level >= 1 {
            oracle_stride = oracle_stride.saturating_mul(2).max(16);
        }
        // Level 2: Speculative terrain prefetch rings.
        if level >= 2 {
            prefetch_rings = prefetch_rings.saturating_sub(1);
            oracle_stride = oracle_stride.max(32);
        }
        // Level 3: Cosmetic render effects (post-FX, reflections, particles, shadow cadence).
        if level >= 3 {
            allow_post_fx = false;
            allow_reflections = false;
            max_particles = (max_particles / 2).max(128);
            lumen_tier = lumen_tier.min(1);
            shadow_stride = shadow_stride.max(2);
            prefetch_rings = 0;
        }
        // Level 4: Unpinned clean terrain cache.
        if level >= 4 {
            cache_bytes = (cache_bytes / 2).max(AEGIS_HARD_MIN_CACHE_BYTES);
            max_particles = max_particles.min(256);
            lumen_tier = 0;
            shadow_stride = 4;
            oracle_stride = oracle_stride.max(64);
        }
        // Level 5: Background worker target (emergency / pause).
        if level >= 5 {
            cache_bytes = (cache_bytes / 2).max(AEGIS_HARD_MIN_CACHE_BYTES);
            workers = 1;
            prefetch_rings = 0;
            max_particles = if paused { 0 } else { 128 };
            lumen_tier = 0;
            allow_post_fx = false;
            allow_reflections = false;
            shadow_stride = 4;
        }

        if self.worker_pool_failed {
            workers = 1;
        }
        let period_us = 1_000_000u64 / u64::from(self.display_hz.max(1));
        let frame_budget_us = period_us * u64::from(ceil.target_budget_ratio_pct) / 100;

        AegisBudgetDecision {
            profile: self.profile,
            pressure_level: level,
            reason,
            worker_target: workers,
            cache_bytes_budget: cache_bytes,
            prefetch_rings,
            max_particles,
            lumen_tier,
            allow_post_fx,
            allow_reflections,
            shadow_update_stride: shadow_stride,
            oracle_sample_stride: oracle_stride,
            frame_budget_us,
            display_hz: self.display_hz,
            display_size: self.display_size,
            dropped_optional_hint: dropped_hint,
            paused,
        }
    }
}
