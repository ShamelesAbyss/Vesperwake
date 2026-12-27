//! ORACLE — Bounded, opt-in, strictly read-only profiling, flight recorder,
//! replay descriptor, and JSON/CSV benchmark comparison for EIDOLITH v0.6.0 AION.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.
//!
//! Hard invariants:
//! - Strictly read-only wrt authoritative simulation state (`disabled == enabled` hash parity).
//! - Explicitly distinguishes `Observed`, `Estimated`, and `Unavailable` metrics.
//! - NEVER translates callbacks or `1e6 / cpu_us` into delivered FPS.
//! - Fixed-capacity ring buffer (`1..=4096`), bounded exports, and saturating counters.

#![forbid(unsafe_code)]

use std::fmt::{self, Write as _};

pub const ORACLE_SCHEMA_VERSION: u16 = 1;
pub const ORACLE_MAX_RECORDER_CAP: usize = 4096;
pub const ORACLE_DEFAULT_MAX_EXPORT_BYTES: usize = 512 * 1024;

/// Provenance-tagged measurement ensuring unavailable or estimated values are never
/// misrepresented as hardware-observed metrics.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum MetricValue<T> {
    Observed(T),
    Estimated(T),
    Unavailable(&'static str),
}

impl<T> MetricValue<T> {
    pub fn is_observed(&self) -> bool {
        matches!(self, Self::Observed(_))
    }

    pub fn observed(&self) -> Option<&T> {
        match self {
            Self::Observed(v) => Some(v),
            _ => None,
        }
    }

    pub fn provenance_str(&self) -> &'static str {
        match self {
            Self::Observed(_) => "observed",
            Self::Estimated(_) => "estimated",
            Self::Unavailable(_) => "unavailable",
        }
    }
}

/// Errors returned by ORACLE bounded exporters and validators.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum OracleError {
    ExportLimitExceeded { required: usize, limit: usize },
    InvalidCapacity,
    EmptyRecorder,
}

impl fmt::Display for OracleError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{self:?}")
    }
}

impl std::error::Error for OracleError {}

/// Per-subsystem wall-clock durations (microseconds) for a single tick.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct SubsystemTimingsUs {
    pub chronos_us: u64,
    pub atlas_us: u64,
    pub aegis_us: u64,
    pub lumen_cpu_us: u64,
    pub genesis_us: u64,
    pub entropy_us: u64,
    pub save_load_us: u64,
    pub total_tick_us: u64,
}

/// Fixed-size diagnostic record stored inside `OracleFlightRecorder`.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct OracleTickRecord {
    pub tick: u64,
    pub state_hash: u64,
    pub timings: SubsystemTimingsUs,
    pub queue_wait_us: u64,
    pub stream_first_visible_us: MetricValue<u64>,
    pub stream_p99_us: MetricValue<u64>,
    pub worker_utilization_permille: MetricValue<u16>,
    pub tracked_alloc_bytes: u64,
    pub cache_pressure_permille: u16,
    pub active_regions_full: u32,
    pub active_regions_reduced: u32,
    pub active_regions_aggregate: u32,
    pub active_regions_dormant: u32,
    pub simulation_backlog_ticks: u64,
    pub aegis_profile_u8: u8,
    pub aegis_reason_u8: u8,
    pub dropped_optional_work: u64,
    pub frame_interval_us: MetricValue<u64>,
    pub gpu_timestamp_us: MetricValue<u64>,
    /// Delivered FPS is ONLY `Observed` when actual swapchain present intervals are supplied.
    pub present_fps: MetricValue<f64>,
}

impl Default for OracleTickRecord {
    fn default() -> Self {
        Self {
            tick: 0,
            state_hash: 0,
            timings: SubsystemTimingsUs::default(),
            queue_wait_us: 0,
            stream_first_visible_us: MetricValue::Unavailable("not_sampled"),
            stream_p99_us: MetricValue::Unavailable("not_sampled"),
            worker_utilization_permille: MetricValue::Unavailable("not_sampled"),
            tracked_alloc_bytes: 0,
            cache_pressure_permille: 0,
            active_regions_full: 0,
            active_regions_reduced: 0,
            active_regions_aggregate: 0,
            active_regions_dormant: 0,
            simulation_backlog_ticks: 0,
            aegis_profile_u8: 0,
            aegis_reason_u8: 0,
            dropped_optional_work: 0,
            frame_interval_us: MetricValue::Unavailable("no_presentation_interval"),
            gpu_timestamp_us: MetricValue::Unavailable("no_gpu_timestamp_query"),
            present_fps: MetricValue::Unavailable("no_swapchain_present_timestamps"),
        }
    }
}

/// Reproducible replay settings emitted alongside JSON exports.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct OracleReplaySettings {
    pub schema_version: u16,
    pub scenario_id: &'static str,
    pub seed: u64,
    pub workers: u32,
    pub aegis_profile: u8,
    pub capability_mask: u32,
    pub git_sha: &'static str,
    pub hardware_class: &'static str,
}

/// Fixed-capacity ring buffer recorder with zero allocations after construction.
pub struct OracleFlightRecorder {
    cap: usize,
    buf: Vec<OracleTickRecord>,
    write_pos: usize,
    total_recorded: u64,
    wrapped_count: u64,
    overflow_saturated: bool,
}

impl OracleFlightRecorder {
    pub fn new(capacity: usize) -> Result<Self, OracleError> {
        if capacity == 0 || capacity > ORACLE_MAX_RECORDER_CAP {
            return Err(OracleError::InvalidCapacity);
        }
        Ok(Self {
            cap: capacity,
            buf: Vec::with_capacity(capacity),
            write_pos: 0,
            total_recorded: 0,
            wrapped_count: 0,
            overflow_saturated: false,
        })
    }

    pub fn capacity(&self) -> usize {
        self.cap
    }

    pub fn len(&self) -> usize {
        self.buf.len()
    }

    pub fn is_empty(&self) -> bool {
        self.buf.is_empty()
    }

    pub fn total_recorded(&self) -> u64 {
        self.total_recorded
    }

    pub fn wrapped_count(&self) -> u64 {
        self.wrapped_count
    }

    pub fn overflow_saturated(&self) -> bool {
        self.overflow_saturated
    }

    pub fn tracked_bytes(&self) -> usize {
        self.buf.capacity() * std::mem::size_of::<OracleTickRecord>()
    }

    pub fn push(&mut self, rec: OracleTickRecord) {
        if self.buf.len() < self.cap {
            self.buf.push(rec);
        } else {
            self.buf[self.write_pos] = rec;
            self.wrapped_count = self.wrapped_count.saturating_add(1);
        }
        self.write_pos = (self.write_pos + 1) % self.cap;
        match self.total_recorded.checked_add(1) {
            Some(next) => self.total_recorded = next,
            None => {
                self.total_recorded = u64::MAX;
                self.overflow_saturated = true;
            }
        }
    }

    pub fn clear(&mut self) {
        self.buf.clear();
        self.write_pos = 0;
        self.total_recorded = 0;
        self.wrapped_count = 0;
        self.overflow_saturated = false;
    }

    /// Iterate recorded entries oldest-to-newest without allocating.
    pub fn iter_chronological(&self) -> impl Iterator<Item = &OracleTickRecord> {
        let len = self.buf.len();
        let start = if len < self.cap { 0 } else { self.write_pos };
        (0..len).map(move |i| &self.buf[(start + i) % len])
    }

    pub fn latest(&self) -> Option<&OracleTickRecord> {
        if self.buf.is_empty() {
            return None;
        }
        let idx = if self.write_pos == 0 {
            self.buf.len() - 1
        } else {
            self.write_pos - 1
        };
        Some(&self.buf[idx])
    }
}

/// Summary statistics derived strictly from recorded samples.
#[derive(Debug, Clone, PartialEq)]
pub struct OracleSummaryStats {
    pub samples: usize,
    pub total_ticks_observed: u64,
    pub p50_tick_us: u64,
    pub p95_tick_us: u64,
    pub p99_tick_us: u64,
    pub worst_tick_us: u64,
    pub mean_tick_us: f64,
    pub peak_alloc_bytes: u64,
    pub mean_alloc_bytes: f64,
    pub total_dropped_work: u64,
    pub total_saves: u64,
    pub total_loads: u64,
    pub max_backlog_ticks: u64,
    pub observed_gpu_samples: usize,
    pub observed_present_fps_samples: usize,
    pub counter_overflow_saturated: bool,
    pub last_state_hash: u64,
}

/// Outcome of comparing a baseline run against a candidate run.
#[derive(Debug, Clone, PartialEq)]
pub struct OracleComparisonReport {
    pub baseline_p50_us: u64,
    pub candidate_p50_us: u64,
    pub p50_delta_pct: f64,
    pub baseline_p95_us: u64,
    pub candidate_p95_us: u64,
    pub p95_delta_pct: f64,
    pub peak_mem_delta_bytes: i64,
    pub state_hash_match: bool,
    pub dropped_work_delta: i64,
}

/// Compute a reproducible comparison between two ORACLE summaries.
pub fn compare_runs(base: &OracleSummaryStats, cand: &OracleSummaryStats) -> OracleComparisonReport {
    let pct = |b: u64, c: u64| -> f64 {
        if b == 0 {
            0.0
        } else {
            (c as f64 - b as f64) * 100.0 / (b as f64)
        }
    };
    OracleComparisonReport {
        baseline_p50_us: base.p50_tick_us,
        candidate_p50_us: cand.p50_tick_us,
        p50_delta_pct: pct(base.p50_tick_us, cand.p50_tick_us),
        baseline_p95_us: base.p95_tick_us,
        candidate_p95_us: cand.p95_tick_us,
        p95_delta_pct: pct(base.p95_tick_us, cand.p95_tick_us),
        peak_mem_delta_bytes: cand.peak_alloc_bytes as i64 - base.peak_alloc_bytes as i64,
        state_hash_match: base.last_state_hash == cand.last_state_hash,
        dropped_work_delta: cand.total_dropped_work as i64 - base.total_dropped_work as i64,
    }
}

/// Opt-in bounded profiler aggregating subsystem timings, counters, and flight recorder.
pub struct OracleProfiler {
    enabled: bool,
    sample_stride: u32,
    recorder: OracleFlightRecorder,
    total_ticks_observed: u64,
    total_dropped_work: u64,
    total_saves: u64,
    total_loads: u64,
    counter_overflow_saturated: bool,
    sort_scratch: Vec<u64>,
}

impl OracleProfiler {
    pub fn new(enabled: bool, recorder_capacity: usize, sample_stride: u32) -> Result<Self, OracleError> {
        let recorder = OracleFlightRecorder::new(recorder_capacity)?;
        Ok(Self {
            enabled,
            sample_stride: sample_stride.max(1),
            recorder,
            total_ticks_observed: 0,
            total_dropped_work: 0,
            total_saves: 0,
            total_loads: 0,
            counter_overflow_saturated: false,
            sort_scratch: Vec::with_capacity(recorder_capacity),
        })
    }

    pub fn is_enabled(&self) -> bool {
        self.enabled
    }

    pub fn set_enabled(&mut self, enabled: bool) {
        self.enabled = enabled;
    }

    pub fn set_sample_stride(&mut self, stride: u32) {
        self.sample_stride = stride.max(1);
    }

    pub fn sample_stride(&self) -> u32 {
        self.sample_stride
    }

    pub fn recorder(&self) -> &OracleFlightRecorder {
        &self.recorder
    }

    pub fn tracked_bytes(&self) -> usize {
        self.recorder.tracked_bytes() + self.sort_scratch.capacity() * std::mem::size_of::<u64>()
    }

    pub fn total_ticks_observed(&self) -> u64 {
        self.total_ticks_observed
    }

    pub fn total_dropped_work(&self) -> u64 {
        self.total_dropped_work
    }

    pub fn counter_overflow_saturated(&self) -> bool {
        self.counter_overflow_saturated || self.recorder.overflow_saturated()
    }

    /// Record one tick if profiling is enabled. Strictly read-only wrt simulation state.
    pub fn record_tick(&mut self, rec: OracleTickRecord) {
        if !self.enabled {
            return;
        }
        match self.total_ticks_observed.checked_add(1) {
            Some(v) => self.total_ticks_observed = v,
            None => {
                self.total_ticks_observed = u64::MAX;
                self.counter_overflow_saturated = true;
            }
        }
        match self.total_dropped_work.checked_add(rec.dropped_optional_work) {
            Some(v) => self.total_dropped_work = v,
            None => {
                self.total_dropped_work = u64::MAX;
                self.counter_overflow_saturated = true;
            }
        }
        if (rec.tick % u64::from(self.sample_stride)) == 0 {
            self.recorder.push(rec);
        }
    }

    pub fn record_save(&mut self) {
        if !self.enabled {
            return;
        }
        match self.total_saves.checked_add(1) {
            Some(v) => self.total_saves = v,
            None => {
                self.total_saves = u64::MAX;
                self.counter_overflow_saturated = true;
            }
        }
    }

    pub fn record_load(&mut self) {
        if !self.enabled {
            return;
        }
        match self.total_loads.checked_add(1) {
            Some(v) => self.total_loads = v,
            None => {
                self.total_loads = u64::MAX;
                self.counter_overflow_saturated = true;
            }
        }
    }

    /// Test-accessible saturating counter injection to verify overflow flags cleanly.
    pub fn set_cumulative_counters_for_test(&mut self, ticks: u64, dropped: u64) {
        self.total_ticks_observed = ticks;
        self.total_dropped_work = dropped;
    }

    pub fn reset_counters(&mut self) {
        self.recorder.clear();
        self.total_ticks_observed = 0;
        self.total_dropped_work = 0;
        self.total_saves = 0;
        self.total_loads = 0;
        self.counter_overflow_saturated = false;
    }

    /// Summarize recorded samples without allocating (reuses pre-sized `sort_scratch`).
    pub fn summarize(&mut self) -> OracleSummaryStats {
        let n = self.recorder.len();
        if n == 0 {
            return OracleSummaryStats {
                samples: 0,
                total_ticks_observed: self.total_ticks_observed,
                p50_tick_us: 0,
                p95_tick_us: 0,
                p99_tick_us: 0,
                worst_tick_us: 0,
                mean_tick_us: 0.0,
                peak_alloc_bytes: 0,
                mean_alloc_bytes: 0.0,
                total_dropped_work: self.total_dropped_work,
                total_saves: self.total_saves,
                total_loads: self.total_loads,
                max_backlog_ticks: 0,
                observed_gpu_samples: 0,
                observed_present_fps_samples: 0,
                counter_overflow_saturated: self.counter_overflow_saturated(),
                last_state_hash: 0,
            };
        }
        self.sort_scratch.clear();
        let mut tick_sum = 0u128;
        let mut alloc_sum = 0u128;
        let mut peak_alloc = 0u64;
        let mut max_backlog = 0u64;
        let mut gpu_obs = 0usize;
        let mut fps_obs = 0usize;
        let mut last_hash = 0u64;

        for r in self.recorder.iter_chronological() {
            self.sort_scratch.push(r.timings.total_tick_us);
            tick_sum += u128::from(r.timings.total_tick_us);
            alloc_sum += u128::from(r.tracked_alloc_bytes);
            if r.tracked_alloc_bytes > peak_alloc {
                peak_alloc = r.tracked_alloc_bytes;
            }
            if r.simulation_backlog_ticks > max_backlog {
                max_backlog = r.simulation_backlog_ticks;
            }
            if r.gpu_timestamp_us.is_observed() {
                gpu_obs += 1;
            }
            if r.present_fps.is_observed() {
                fps_obs += 1;
            }
            last_hash = r.state_hash;
        }
        self.sort_scratch.sort_unstable();
        let at = |pct: usize| self.sort_scratch[(n * pct / 100).min(n - 1)];
        OracleSummaryStats {
            samples: n,
            total_ticks_observed: self.total_ticks_observed,
            p50_tick_us: at(50),
            p95_tick_us: at(95),
            p99_tick_us: at(99),
            worst_tick_us: self.sort_scratch[n - 1],
            mean_tick_us: tick_sum as f64 / n as f64,
            peak_alloc_bytes: peak_alloc,
            mean_alloc_bytes: alloc_sum as f64 / n as f64,
            total_dropped_work: self.total_dropped_work,
            total_saves: self.total_saves,
            total_loads: self.total_loads,
            max_backlog_ticks: max_backlog,
            observed_gpu_samples: gpu_obs,
            observed_present_fps_samples: fps_obs,
            counter_overflow_saturated: self.counter_overflow_saturated(),
            last_state_hash: last_hash,
        }
    }

    /// Concise human-readable summary disclosing provenance explicitly.
    pub fn format_concise_summary(&mut self) -> String {
        let s = self.summarize();
        let gpu_label = if s.observed_gpu_samples > 0 {
            "observed"
        } else {
            "unavailable"
        };
        let fps_label = if s.observed_present_fps_samples > 0 {
            "observed"
        } else {
            "unavailable"
        };
        format!(
            "ORACLE[samples={} ticks={} p50={}us p95={}us p99={}us max={}us peak_mem={}B dropped={} backlog_max={} gpu={} present_fps={} saturated={} hash={:016x}]",
            s.samples,
            s.total_ticks_observed,
            s.p50_tick_us,
            s.p95_tick_us,
            s.p99_tick_us,
            s.worst_tick_us,
            s.peak_alloc_bytes,
            s.total_dropped_work,
            s.max_backlog_ticks,
            gpu_label,
            fps_label,
            s.counter_overflow_saturated,
            s.last_state_hash
        )
    }

    /// Machine-readable bounded JSON export including replay metadata and provenance tags.
    pub fn export_oracle_json(
        &mut self,
        replay: &OracleReplaySettings,
        max_bytes: usize,
    ) -> Result<String, OracleError> {
        let limit = max_bytes.min(ORACLE_DEFAULT_MAX_EXPORT_BYTES);
        let s = self.summarize();
        let mut out = String::with_capacity(512.min(limit));
        let _ = write!(
            out,
            "{{\"schema_version\":{},\"replay\":{{\"scenario_id\":\"{}\",\"seed\":{},\"workers\":{},\"aegis_profile\":{},\"capability_mask\":{},\"git_sha\":\"{}\",\"hardware_class\":\"{}\"}},\"summary\":{{\"samples\":{},\"total_ticks_observed\":{},\"p50_tick_us\":{},\"p95_tick_us\":{},\"p99_tick_us\":{},\"worst_tick_us\":{},\"mean_tick_us\":{:.2},\"peak_alloc_bytes\":{},\"mean_alloc_bytes\":{:.1},\"total_dropped_work\":{},\"total_saves\":{},\"total_loads\":{},\"max_backlog_ticks\":{},\"observed_gpu_samples\":{},\"observed_present_fps_samples\":{},\"counter_overflow_saturated\":{},\"last_state_hash\":\"{:016x}\"}},\"records\":[",
            replay.schema_version,
            replay.scenario_id,
            replay.seed,
            replay.workers,
            replay.aegis_profile,
            replay.capability_mask,
            replay.git_sha,
            replay.hardware_class,
            s.samples,
            s.total_ticks_observed,
            s.p50_tick_us,
            s.p95_tick_us,
            s.p99_tick_us,
            s.worst_tick_us,
            s.mean_tick_us,
            s.peak_alloc_bytes,
            s.mean_alloc_bytes,
            s.total_dropped_work,
            s.total_saves,
            s.total_loads,
            s.max_backlog_ticks,
            s.observed_gpu_samples,
            s.observed_present_fps_samples,
            s.counter_overflow_saturated,
            s.last_state_hash,
        );
        if out.len() > limit {
            return Err(OracleError::ExportLimitExceeded {
                required: out.len(),
                limit,
            });
        }
        let mut first = true;
        for r in self.recorder.iter_chronological() {
            let mut row = String::with_capacity(256);
            let gpu_json = match r.gpu_timestamp_us {
                MetricValue::Observed(v) => format!("{{\"status\":\"observed\",\"value\":{v}}}"),
                MetricValue::Estimated(v) => format!("{{\"status\":\"estimated\",\"value\":{v}}}"),
                MetricValue::Unavailable(reason) => {
                    format!("{{\"status\":\"unavailable\",\"reason\":\"{reason}\"}}")
                }
            };
            let fps_json = match r.present_fps {
                MetricValue::Observed(v) => {
                    format!("{{\"status\":\"observed\",\"value\":{v:.2}}}")
                }
                MetricValue::Estimated(v) => {
                    format!("{{\"status\":\"estimated\",\"value\":{v:.2}}}")
                }
                MetricValue::Unavailable(reason) => {
                    format!("{{\"status\":\"unavailable\",\"reason\":\"{reason}\"}}")
                }
            };
            let _ = write!(
                row,
                "{{\"tick\":{},\"hash\":\"{:016x}\",\"total_us\":{},\"chronos_us\":{},\"atlas_us\":{},\"aegis_us\":{},\"lumen_cpu_us\":{},\"genesis_us\":{},\"entropy_us\":{},\"queue_wait_us\":{},\"alloc_bytes\":{},\"cache_pm\":{},\"reg_full\":{},\"reg_red\":{},\"reg_agg\":{},\"reg_dorm\":{},\"backlog\":{},\"dropped\":{},\"gpu\":{},\"present_fps\":{}}}",
                r.tick,
                r.state_hash,
                r.timings.total_tick_us,
                r.timings.chronos_us,
                r.timings.atlas_us,
                r.timings.aegis_us,
                r.timings.lumen_cpu_us,
                r.timings.genesis_us,
                r.timings.entropy_us,
                r.queue_wait_us,
                r.tracked_alloc_bytes,
                r.cache_pressure_permille,
                r.active_regions_full,
                r.active_regions_reduced,
                r.active_regions_aggregate,
                r.active_regions_dormant,
                r.simulation_backlog_ticks,
                r.dropped_optional_work,
                gpu_json,
                fps_json,
            );
            let needed = out.len() + usize::from(!first) + row.len() + 2;
            if needed > limit {
                return Err(OracleError::ExportLimitExceeded {
                    required: needed,
                    limit,
                });
            }
            if !first {
                out.push(',');
            }
            first = false;
            out.push_str(&row);
        }
        out.push_str("]}");
        Ok(out)
    }

    /// Bounded CSV export with explicit provenance columns.
    pub fn export_oracle_csv(&self, max_bytes: usize) -> Result<String, OracleError> {
        let limit = max_bytes.min(ORACLE_DEFAULT_MAX_EXPORT_BYTES);
        let header = "tick,state_hash,total_us,chronos_us,atlas_us,aegis_us,lumen_cpu_us,genesis_us,entropy_us,save_load_us,queue_wait_us,alloc_bytes,cache_pm,reg_full,reg_red,reg_agg,reg_dorm,backlog,aegis_profile,aegis_reason,dropped,gpu_status,gpu_us,fps_status,present_fps\n";
        if header.len() > limit {
            return Err(OracleError::ExportLimitExceeded {
                required: header.len(),
                limit,
            });
        }
        let mut out = String::from(header);
        for r in self.recorder.iter_chronological() {
            let gpu_val = match r.gpu_timestamp_us {
                MetricValue::Observed(v) | MetricValue::Estimated(v) => v.to_string(),
                MetricValue::Unavailable(_) => String::new(),
            };
            let fps_val = match r.present_fps {
                MetricValue::Observed(v) | MetricValue::Estimated(v) => format!("{v:.2}"),
                MetricValue::Unavailable(_) => String::new(),
            };
            let line = format!(
                "{},{:016x},{},{},{},{},{},{},{},{},{},{},{},{},{},{},{},{},{},{},{},{},{},{},{}\n",
                r.tick,
                r.state_hash,
                r.timings.total_tick_us,
                r.timings.chronos_us,
                r.timings.atlas_us,
                r.timings.aegis_us,
                r.timings.lumen_cpu_us,
                r.timings.genesis_us,
                r.timings.entropy_us,
                r.timings.save_load_us,
                r.queue_wait_us,
                r.tracked_alloc_bytes,
                r.cache_pressure_permille,
                r.active_regions_full,
                r.active_regions_reduced,
                r.active_regions_aggregate,
                r.active_regions_dormant,
                r.simulation_backlog_ticks,
                r.aegis_profile_u8,
                r.aegis_reason_u8,
                r.dropped_optional_work,
                r.gpu_timestamp_us.provenance_str(),
                gpu_val,
                r.present_fps.provenance_str(),
                fps_val,
            );
            let needed = out.len() + line.len();
            if needed > limit {
                return Err(OracleError::ExportLimitExceeded {
                    required: needed,
                    limit,
                });
            }
            out.push_str(&line);
        }
        Ok(out)
    }
}
