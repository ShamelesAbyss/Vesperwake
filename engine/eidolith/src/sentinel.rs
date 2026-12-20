//! SENTINEL — Zero-allocation diagnostics, frame-pacing telemetry, and benchmark reporting.
//!
//! Every report carries an explicit [`WorkloadKind`] label so host CPU measurements are
//! never conflated with standalone interop or physical Pixel 10 Pro Fold gameplay runs.

use crate::velocity::{ThermalState, TARGET_BUDGET_120HZ_US};
use std::fmt::Write as _;

/// Default ring-buffer depth (~17 seconds at 120 FPS, fixed memory).
pub const DEFAULT_RING_CAPACITY: usize = 2048;
/// Intervals above this threshold (150 ms) are classified as pause/picker/recovery gaps,
/// not active steady-state cadence samples.
pub const LONG_RECOVERY_GAP_US: u64 = 150_000;
/// 120 Hz interval threshold with modest jitter headroom (8.33 ms + 0.17 ms).
pub const INTERVAL_120HZ_DEADLINE_US: u64 = 8_500;
/// 60 Hz interval threshold with modest jitter headroom (16.67 ms + 0.33 ms).
pub const INTERVAL_60HZ_DEADLINE_US: u64 = 17_000;

/// Explicit workload provenance required on every SENTINEL report.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum WorkloadKind {
    HostCpuBenchmark,
    StandaloneInterop,
    PlayableEngineValidation,
}

impl WorkloadKind {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::HostCpuBenchmark => "host_cpu_benchmark",
            Self::StandaloneInterop => "standalone_interop",
            Self::PlayableEngineValidation => "playable_engine_validation",
        }
    }
}

/// Exact 120 Hz nominal period (1_000_000 / 120 = 8333.33 -> floor 8333 us).
pub const EXACT_120HZ_PERIOD_US: u64 = 8_333;
/// Exact 60 Hz nominal period (1_000_000 / 60 = 16666.67 -> floor 16667 us).
pub const EXACT_60HZ_PERIOD_US: u64 = 16_667;

/// Explicit lifecycle state attached to every frame sample so long pauses/pickers
/// are NEVER conflated with active-gameplay freezes (> 150 ms).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum LifecycleState {
    #[default]
    ActivePlay = 0,
    Loading = 1,
    PausedMenu = 2,
    Backgrounded = 3,
    DocumentPicker = 4,
    SurfaceRecovery = 5,
}

impl LifecycleState {
    pub const fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Loading,
            2 => Self::PausedMenu,
            3 => Self::Backgrounded,
            4 => Self::DocumentPicker,
            5 => Self::SurfaceRecovery,
            _ => Self::ActivePlay,
        }
    }

    pub const fn as_str(self) -> &'static str {
        match self {
            Self::ActivePlay => "active_play",
            Self::Loading => "loading",
            Self::PausedMenu => "paused_menu",
            Self::Backgrounded => "backgrounded",
            Self::DocumentPicker => "document_picker",
            Self::SurfaceRecovery => "surface_recovery",
        }
    }
}

/// Per-frame timing sample recorded in the SENTINEL ring buffer.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct FrameSample {
    /// Total frame wall duration (microseconds).
    pub total_us: u64,
    /// CPU simulation + preparation duration (microseconds).
    pub cpu_us: u64,
    /// Actual wall-clock interval between consecutive frame callbacks (microseconds).
    /// `None` when no real frame interval was measured (never inferred from `cpu_us`).
    pub frame_interval_us: Option<u64>,
    /// Optional GPU duration (microseconds); `None` when hardware timestamps are unavailable.
    pub gpu_us: Option<u64>,
    /// Optional AEGIS async integrity overhead (nanoseconds).
    pub aegis_ns: Option<u64>,
    /// Active arena high-water mark (bytes).
    pub arena_high_water_bytes: usize,
    /// Resident chunk count at frame end.
    pub resident_chunks: u32,
    /// Lifecycle classification when this interval was sampled.
    pub lifecycle_state: LifecycleState,
}

/// Aggregated statistical summary computed from the SENTINEL ring buffer.
#[derive(Debug, Clone, PartialEq)]
pub struct SentinelSummary {
    pub workload: WorkloadKind,
    pub total_frames: u64,
    pub window_frames: usize,
    pub min_us: u64,
    pub max_us: u64,
    pub mean_us: f64,
    pub p50_us: u64,
    pub p95_us: u64,
    pub p99_us: u64,
    pub p99_9_us: u64,
    /// Mean wall-clock interval between consecutive frames (`None` when unmeasured).
    pub frame_interval_mean_us: Option<f64>,
    pub frame_interval_p50_us: Option<u64>,
    pub frame_interval_p95_us: Option<u64>,
    pub frame_interval_p99_us: Option<u64>,
    pub frame_interval_max_us: Option<u64>,
    pub interval_sample_count: u64,
    /// Derived strictly from measured `frame_interval_us`, NEVER from `1e6 / cpu_us`.
    pub sustained_fps: Option<f64>,
    pub missed_120hz_deadlines: u64,
    pub intervals_over_60hz_target: u64,
    pub long_recovery_gaps: u64,
    pub active_play_freezes: u64,
    pub window_missed_120hz: u64,
    pub window_over_60hz: u64,
    pub window_over_8333us: u64,
    pub window_over_16667us: u64,
    pub worst_active_stall_us: u64,
    pub worst_active_stall_frame_id: u64,
    pub worst_active_stall_state: LifecycleState,
    pub missed_budget_5_5ms: u64,
    pub cpu_mean_us: f64,
    pub gpu_mean_us: Option<f64>,
    pub aegis_mean_ns: Option<f64>,
    pub peak_arena_bytes: usize,
    pub peak_resident_chunks: u32,
    pub thermal_transitions: u32,
    pub fold_transitions: u32,
    pub max_thermal_state: ThermalState,
}

/// Zero-allocation ring-buffer frame-time recorder.
///
/// Pre-allocates both the sample ring and scratch sort buffer once at construction.
/// Calling [`Self::record`] or [`Self::summarize`] performs zero heap allocations.
#[derive(Debug)]
pub struct SentinelTelemetry {
    workload: WorkloadKind,
    ring: Vec<FrameSample>,
    sort_scratch: Vec<u64>,
    interval_scratch: Vec<u64>,
    write_idx: usize,
    filled: usize,
    total_frames: u64,
    missed_120hz_deadlines: u64,
    intervals_over_60hz_target: u64,
    long_recovery_gaps: u64,
    active_play_freezes: u64,
    worst_active_stall_us: u64,
    worst_active_stall_frame_id: u64,
    worst_active_stall_state: LifecycleState,
    missed_budget_5_5ms: u64,
    peak_arena_bytes: usize,
    peak_resident_chunks: u32,
    thermal_transitions: u32,
    fold_transitions: u32,
    last_thermal_state: ThermalState,
    max_thermal_state: ThermalState,
}

impl SentinelTelemetry {
    pub fn new(workload: WorkloadKind, ring_capacity: usize) -> Self {
        let cap = ring_capacity.max(1);
        Self {
            workload,
            ring: vec![FrameSample::default(); cap],
            sort_scratch: vec![0u64; cap],
            interval_scratch: vec![0u64; cap],
            write_idx: 0,
            filled: 0,
            total_frames: 0,
            missed_120hz_deadlines: 0,
            intervals_over_60hz_target: 0,
            long_recovery_gaps: 0,
            active_play_freezes: 0,
            worst_active_stall_us: 0,
            worst_active_stall_frame_id: 0,
            worst_active_stall_state: LifecycleState::ActivePlay,
            missed_budget_5_5ms: 0,
            peak_arena_bytes: 0,
            peak_resident_chunks: 0,
            thermal_transitions: 0,
            fold_transitions: 0,
            last_thermal_state: ThermalState::Nominal,
            max_thermal_state: ThermalState::Nominal,
        }
    }

    pub fn with_default_capacity(workload: WorkloadKind) -> Self {
        Self::new(workload, DEFAULT_RING_CAPACITY)
    }

    pub fn workload(&self) -> WorkloadKind {
        self.workload
    }

    pub fn total_frames(&self) -> u64 {
        self.total_frames
    }

    pub fn window_len(&self) -> usize {
        self.filled
    }

    /// Record a frame sample in O(1) with zero allocation.
    pub fn record(&mut self, sample: FrameSample) {
        self.ring[self.write_idx] = sample;
        self.write_idx = (self.write_idx + 1) % self.ring.len();
        if self.filled < self.ring.len() {
            self.filled += 1;
        }
        self.total_frames = self.total_frames.saturating_add(1);
        // Count 120 Hz / 60 Hz pacing misses from ACTUAL callback intervals, never narrow cpu_us.
        // Classify > 150 ms gaps by LifecycleState: active-play freezes are NEVER discarded!
        if let Some(iv) = sample.frame_interval_us {
            let is_active = sample.lifecycle_state == LifecycleState::ActivePlay;
            if is_active && iv > self.worst_active_stall_us {
                self.worst_active_stall_us = iv;
                self.worst_active_stall_frame_id = self.total_frames;
                self.worst_active_stall_state = sample.lifecycle_state;
            }
            if iv > LONG_RECOVERY_GAP_US {
                if is_active {
                    self.active_play_freezes = self.active_play_freezes.saturating_add(1);
                    self.missed_120hz_deadlines = self.missed_120hz_deadlines.saturating_add(1);
                    self.intervals_over_60hz_target =
                        self.intervals_over_60hz_target.saturating_add(1);
                } else {
                    self.long_recovery_gaps = self.long_recovery_gaps.saturating_add(1);
                }
            } else if iv > 0 {
                if iv > INTERVAL_120HZ_DEADLINE_US {
                    self.missed_120hz_deadlines = self.missed_120hz_deadlines.saturating_add(1);
                }
                if iv > INTERVAL_60HZ_DEADLINE_US {
                    self.intervals_over_60hz_target =
                        self.intervals_over_60hz_target.saturating_add(1);
                }
            }
        }
        if sample.total_us > TARGET_BUDGET_120HZ_US {
            self.missed_budget_5_5ms = self.missed_budget_5_5ms.saturating_add(1);
        }
        if sample.arena_high_water_bytes > self.peak_arena_bytes {
            self.peak_arena_bytes = sample.arena_high_water_bytes;
        }
        if sample.resident_chunks > self.peak_resident_chunks {
            self.peak_resident_chunks = sample.resident_chunks;
        }
    }

    /// Record a thermal state observation and count transitions.
    pub fn record_thermal(&mut self, state: ThermalState) {
        if state != self.last_thermal_state {
            self.last_thermal_state = state;
            self.thermal_transitions = self.thermal_transitions.saturating_add(1);
        }
        if state > self.max_thermal_state {
            self.max_thermal_state = state;
        }
    }

    /// Record a foldable posture / hinge transition.
    pub fn record_fold_transition(&mut self) {
        self.fold_transitions = self.fold_transitions.saturating_add(1);
    }

    /// Reset all counters and ring contents while keeping pre-allocated capacity.
    pub fn reset(&mut self) {
        self.write_idx = 0;
        self.filled = 0;
        self.total_frames = 0;
        self.missed_120hz_deadlines = 0;
        self.intervals_over_60hz_target = 0;
        self.long_recovery_gaps = 0;
        self.active_play_freezes = 0;
        self.worst_active_stall_us = 0;
        self.worst_active_stall_frame_id = 0;
        self.worst_active_stall_state = LifecycleState::ActivePlay;
        self.missed_budget_5_5ms = 0;
        self.peak_arena_bytes = 0;
        self.peak_resident_chunks = 0;
        self.thermal_transitions = 0;
        self.fold_transitions = 0;
        self.last_thermal_state = ThermalState::Nominal;
        self.max_thermal_state = ThermalState::Nominal;
    }

    /// Compute summary percentiles using the pre-allocated scratch buffer.
    pub fn summarize(&mut self) -> SentinelSummary {
        if self.filled == 0 {
            return SentinelSummary {
                workload: self.workload,
                total_frames: 0,
                window_frames: 0,
                min_us: 0,
                max_us: 0,
                mean_us: 0.0,
                p50_us: 0,
                p95_us: 0,
                p99_us: 0,
                p99_9_us: 0,
                frame_interval_mean_us: None,
                frame_interval_p50_us: None,
                frame_interval_p95_us: None,
                frame_interval_p99_us: None,
                frame_interval_max_us: None,
                interval_sample_count: 0,
                sustained_fps: None,
                missed_120hz_deadlines: 0,
                intervals_over_60hz_target: 0,
                long_recovery_gaps: 0,
                active_play_freezes: 0,
                window_missed_120hz: 0,
                window_over_60hz: 0,
                window_over_8333us: 0,
                window_over_16667us: 0,
                worst_active_stall_us: 0,
                worst_active_stall_frame_id: 0,
                worst_active_stall_state: LifecycleState::ActivePlay,
                missed_budget_5_5ms: 0,
                cpu_mean_us: 0.0,
                gpu_mean_us: None,
                aegis_mean_ns: None,
                peak_arena_bytes: self.peak_arena_bytes,
                peak_resident_chunks: self.peak_resident_chunks,
                thermal_transitions: self.thermal_transitions,
                fold_transitions: self.fold_transitions,
                max_thermal_state: self.max_thermal_state,
            };
        }

        let n = self.filled;
        let mut total_sum = 0u128;
        let mut cpu_sum = 0u128;
        let mut interval_sum = 0u128;
        let mut interval_count = 0usize;
        let mut gpu_sum = 0u128;
        let mut gpu_count = 0u64;
        let mut aegis_sum = 0u128;
        let mut aegis_count = 0u64;

        let mut window_missed_120hz = 0u64;
        let mut window_over_60hz = 0u64;
        let mut window_over_8333us = 0u64;
        let mut window_over_16667us = 0u64;

        for (i, sample) in self.ring[..n].iter().enumerate() {
            self.sort_scratch[i] = sample.total_us;
            total_sum += u128::from(sample.total_us);
            cpu_sum += u128::from(sample.cpu_us);
            if let Some(iv) = sample.frame_interval_us {
                let is_active = sample.lifecycle_state == LifecycleState::ActivePlay;
                if iv > 0 && (iv <= LONG_RECOVERY_GAP_US || is_active) {
                    self.interval_scratch[interval_count] = iv;
                    interval_sum += u128::from(iv);
                    interval_count += 1;
                    if iv > INTERVAL_120HZ_DEADLINE_US {
                        window_missed_120hz += 1;
                    }
                    if iv > INTERVAL_60HZ_DEADLINE_US {
                        window_over_60hz += 1;
                    }
                    if iv > EXACT_120HZ_PERIOD_US {
                        window_over_8333us += 1;
                    }
                    if iv > EXACT_60HZ_PERIOD_US {
                        window_over_16667us += 1;
                    }
                }
            }
            if let Some(g) = sample.gpu_us {
                gpu_sum += u128::from(g);
                gpu_count += 1;
            }
            if let Some(a) = sample.aegis_ns {
                aegis_sum += u128::from(a);
                aegis_count += 1;
            }
        }

        let sorted = &mut self.sort_scratch[..n];
        sorted.sort_unstable();

        let mean_us = (total_sum as f64) / (n as f64);
        let (frame_interval_mean_us, iv_p50, iv_p95, iv_p99, iv_max) = if interval_count > 0 {
            let iv_sorted = &mut self.interval_scratch[..interval_count];
            iv_sorted.sort_unstable();
            (
                Some((interval_sum as f64) / (interval_count as f64)),
                Some(percentile(iv_sorted, 50.0)),
                Some(percentile(iv_sorted, 95.0)),
                Some(percentile(iv_sorted, 99.0)),
                Some(iv_sorted[interval_count - 1]),
            )
        } else {
            (None, None, None, None, None)
        };
        let sustained_fps = frame_interval_mean_us.and_then(|iv| {
            if iv > 0.0 {
                Some(1_000_000.0 / iv)
            } else {
                None
            }
        });

        SentinelSummary {
            workload: self.workload,
            total_frames: self.total_frames,
            window_frames: n,
            min_us: sorted[0],
            max_us: sorted[n - 1],
            mean_us,
            p50_us: percentile(sorted, 50.0),
            p95_us: percentile(sorted, 95.0),
            p99_us: percentile(sorted, 99.0),
            p99_9_us: percentile(sorted, 99.9),
            frame_interval_mean_us,
            frame_interval_p50_us: iv_p50,
            frame_interval_p95_us: iv_p95,
            frame_interval_p99_us: iv_p99,
            frame_interval_max_us: iv_max,
            interval_sample_count: interval_count as u64,
            sustained_fps,
            missed_120hz_deadlines: self.missed_120hz_deadlines,
            intervals_over_60hz_target: self.intervals_over_60hz_target,
            long_recovery_gaps: self.long_recovery_gaps,
            active_play_freezes: self.active_play_freezes,
            window_missed_120hz,
            window_over_60hz,
            window_over_8333us,
            window_over_16667us,
            worst_active_stall_us: self.worst_active_stall_us,
            worst_active_stall_frame_id: self.worst_active_stall_frame_id,
            worst_active_stall_state: self.worst_active_stall_state,
            missed_budget_5_5ms: self.missed_budget_5_5ms,
            cpu_mean_us: (cpu_sum as f64) / (n as f64),
            gpu_mean_us: if gpu_count > 0 {
                Some((gpu_sum as f64) / (gpu_count as f64))
            } else {
                None
            },
            aegis_mean_ns: if aegis_count > 0 {
                Some((aegis_sum as f64) / (aegis_count as f64))
            } else {
                None
            },
            peak_arena_bytes: self.peak_arena_bytes,
            peak_resident_chunks: self.peak_resident_chunks,
            thermal_transitions: self.thermal_transitions,
            fold_transitions: self.fold_transitions,
            max_thermal_state: self.max_thermal_state,
        }
    }

    /// Render a deterministic JSON report without external serialization dependencies.
    /// Unavailable hardware fields are emitted explicitly as `"unmeasured"`.
    pub fn export_json(&mut self) -> String {
        let s = self.summarize();
        let mut out = String::with_capacity(512);
        let interval_field = match s.frame_interval_mean_us {
            Some(v) => format!("{v:.2}"),
            None => "\"unmeasured\"".to_string(),
        };
        let fps_field = match s.sustained_fps {
            Some(v) => format!("{v:.2}"),
            None => "\"unmeasured\"".to_string(),
        };
        let gpu_field = match s.gpu_mean_us {
            Some(v) => format!("{v:.2}"),
            None => "\"unmeasured\"".to_string(),
        };
        let aegis_field = match s.aegis_mean_ns {
            Some(v) => format!("{v:.2}"),
            None => "\"unmeasured\"".to_string(),
        };
        let opt_u64 = |v: Option<u64>| match v {
            Some(x) => x.to_string(),
            None => "\"unmeasured\"".to_string(),
        };
        let _ = write!(
            out,
            "{{\"schema\":\"eidolith.sentinel.v4\",\
\"workload\":\"{}\",\
\"total_frames\":{},\
\"window_frames\":{},\
\"interval_sample_count\":{},\
\"min_us\":{},\
\"max_us\":{},\
\"mean_us\":{:.2},\
\"p50_us\":{},\
\"p95_us\":{},\
\"p99_us\":{},\
\"p99_9_us\":{},\
\"frame_interval_mean_us\":{},\
\"frame_interval_p50_us\":{},\
\"frame_interval_p95_us\":{},\
\"frame_interval_p99_us\":{},\
\"frame_interval_max_us\":{},\
\"sustained_fps\":{},\
\"callback_interval_fps\":{},\
\"panel_fps\":\"unmeasured\",\
\"missed_120hz_deadlines\":{},\
\"intervals_over_60hz_target\":{},\
\"long_recovery_gaps\":{},\
\"active_play_freezes\":{},\
\"window_missed_120hz\":{},\
\"window_over_60hz\":{},\
\"window_over_8333us\":{},\
\"window_over_16667us\":{},\
\"worst_active_stall_us\":{},\
\"worst_active_stall_frame_id\":{},\
\"worst_active_stall_state\":\"{}\",\
\"missed_budget_5_5ms\":{},\
\"cpu_mean_us\":{:.2},\
\"gpu_mean_us\":{},\
\"aegis_mean_ns\":{},\
\"peak_arena_bytes\":{},\
\"peak_resident_chunks\":{},\
\"thermal_transitions\":{},\
\"fold_transitions\":{},\
\"max_thermal_state\":{}}}",
            s.workload.as_str(),
            s.total_frames,
            s.window_frames,
            s.interval_sample_count,
            s.min_us,
            s.max_us,
            s.mean_us,
            s.p50_us,
            s.p95_us,
            s.p99_us,
            s.p99_9_us,
            interval_field,
            opt_u64(s.frame_interval_p50_us),
            opt_u64(s.frame_interval_p95_us),
            opt_u64(s.frame_interval_p99_us),
            opt_u64(s.frame_interval_max_us),
            fps_field,
            fps_field,
            s.missed_120hz_deadlines,
            s.intervals_over_60hz_target,
            s.long_recovery_gaps,
            s.active_play_freezes,
            s.window_missed_120hz,
            s.window_over_60hz,
            s.window_over_8333us,
            s.window_over_16667us,
            s.worst_active_stall_us,
            s.worst_active_stall_frame_id,
            s.worst_active_stall_state.as_str(),
            s.missed_budget_5_5ms,
            s.cpu_mean_us,
            gpu_field,
            aegis_field,
            s.peak_arena_bytes,
            s.peak_resident_chunks,
            s.thermal_transitions,
            s.fold_transitions,
            s.max_thermal_state as u8,
        );
        out
    }

    /// Render a human-readable diagnostic summary.
    pub fn export_text(&mut self) -> String {
        let s = self.summarize();
        let fps = match s.sustained_fps {
            Some(v) => format!("{v:.2}"),
            None => "unmeasured".to_string(),
        };
        let gpu = match s.gpu_mean_us {
            Some(v) => format!("{v:.2} us"),
            None => "unmeasured".to_string(),
        };
        let aegis = match s.aegis_mean_ns {
            Some(v) => format!("{v:.2} ns"),
            None => "unmeasured".to_string(),
        };
        format!(
            "SENTINEL Report [workload={}]\n\
frames={} (window={})\n\
frame_us: min={} p50={} p95={} p99={} p99.9={} max={} mean={:.2}\n\
sustained_fps={} panel_fps=unmeasured missed_120hz={} missed_5.5ms={}\n\
cpu_mean={:.2} us gpu_mean={} aegis_mean={}\n\
peak_arena={} B peak_chunks={} thermal_transitions={} fold_transitions={} max_thermal={:?}",
            s.workload.as_str(),
            s.total_frames,
            s.window_frames,
            s.min_us,
            s.p50_us,
            s.p95_us,
            s.p99_us,
            s.p99_9_us,
            s.max_us,
            s.mean_us,
            fps,
            s.missed_120hz_deadlines,
            s.missed_budget_5_5ms,
            s.cpu_mean_us,
            gpu,
            aegis,
            s.peak_arena_bytes,
            s.peak_resident_chunks,
            s.thermal_transitions,
            s.fold_transitions,
            s.max_thermal_state,
        )
    }
}

fn percentile(sorted: &[u64], pct: f64) -> u64 {
    if sorted.is_empty() {
        return 0;
    }
    let idx = ((pct / 100.0) * ((sorted.len() - 1) as f64)).ceil() as usize;
    sorted[idx.min(sorted.len() - 1)]
}
