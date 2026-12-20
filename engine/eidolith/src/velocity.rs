//! VELOCITY — Hardware optimization, zero-allocation hot-loop storage, and adaptive frame pacing.
//!
//! All primitives in this module are `#![forbid(unsafe_code)]`, zero-external-dependency,
//! and impose no artificial refresh-rate ceiling.

use std::fmt;

/// Target refresh period for 120 Hz displays (microseconds, rounded down).
pub const TARGET_PERIOD_120HZ_US: u64 = 8_333;
/// Default processing budget target for sustained 120 FPS headroom (microseconds).
pub const TARGET_BUDGET_120HZ_US: u64 = 5_500;
/// Maximum allowed simulation catch-up ticks per frame (spiral-of-death guard).
pub const MAX_SUBSTEPS_PER_FRAME: u32 = 8;

/// Error returned when an arena or pool operation cannot be satisfied without violating bounds.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MemoryError {
    CapacityExceeded,
    InvalidAlignment,
    PoolExhausted,
    InvalidHandle,
    AllocationFailed,
}

impl fmt::Display for MemoryError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match *self {
            Self::CapacityExceeded => f.write_str("arena capacity exceeded"),
            Self::InvalidAlignment => f.write_str("arena alignment must be a power of two"),
            Self::PoolExhausted => f.write_str("object pool exhausted"),
            Self::InvalidHandle => f.write_str("stale or out-of-range pool handle"),
            Self::AllocationFailed => f.write_str("bounded backing allocation failed"),
        }
    }
}

impl std::error::Error for MemoryError {}

/// Pre-warmed, reusable bump/scratch byte arena for zero-allocation hot loops.
///
/// Storage is allocated once up to `capacity` bytes (bounded, never grows silently in hot paths).
/// Calling [`Self::reset`] rewinds the cursor in O(1) without releasing backing memory.
#[derive(Debug)]
pub struct FrameArena {
    storage: Vec<u8>,
    cursor: usize,
    high_water: usize,
    alloc_count: u64,
}

impl FrameArena {
    /// Allocate a new arena with exact fixed capacity in bytes.
    pub fn with_capacity(capacity: usize) -> Result<Self, MemoryError> {
        let mut storage = Vec::new();
        storage
            .try_reserve_exact(capacity)
            .map_err(|_| MemoryError::AllocationFailed)?;
        storage.resize(capacity, 0);
        Ok(Self {
            storage,
            cursor: 0,
            high_water: 0,
            alloc_count: 0,
        })
    }

    /// Total fixed backing capacity in bytes.
    pub fn capacity(&self) -> usize {
        self.storage.len()
    }

    /// Currently consumed bytes since the last [`Self::reset`].
    pub fn used_bytes(&self) -> usize {
        self.cursor
    }

    /// Remaining bytes available before [`Self::reset`].
    pub fn remaining_bytes(&self) -> usize {
        self.storage.len().saturating_sub(self.cursor)
    }

    /// Peak bytes simultaneously consumed since arena creation or [`Self::reset_stats`].
    pub fn high_water_bytes(&self) -> usize {
        self.high_water
    }

    /// Number of successful scratch allocations since creation or [`Self::reset_stats`].
    pub fn alloc_count(&self) -> u64 {
        self.alloc_count
    }

    /// Rewind the arena in O(1) without freeing backing storage.
    pub fn reset(&mut self) {
        self.cursor = 0;
    }

    /// Clear peak and allocation counters.
    pub fn reset_stats(&mut self) {
        self.high_water = self.cursor;
        self.alloc_count = 0;
    }

    /// Carve an aligned, zeroed mutable byte slice from the arena.
    pub fn alloc_bytes(&mut self, len: usize, align: usize) -> Result<&mut [u8], MemoryError> {
        if align == 0 || !align.is_power_of_two() {
            return Err(MemoryError::InvalidAlignment);
        }
        let mask = align - 1;
        let aligned = self
            .cursor
            .checked_add(mask)
            .ok_or(MemoryError::CapacityExceeded)?
            & !mask;
        let end = aligned
            .checked_add(len)
            .ok_or(MemoryError::CapacityExceeded)?;
        if end > self.storage.len() {
            return Err(MemoryError::CapacityExceeded);
        }
        self.cursor = end;
        if end > self.high_water {
            self.high_water = end;
        }
        self.alloc_count = self.alloc_count.saturating_add(1);
        let slice = &mut self.storage[aligned..end];
        slice.fill(0);
        Ok(slice)
    }

    /// Copy an input byte slice into aligned arena storage and return the mutable copy.
    pub fn copy_from_slice(
        &mut self,
        src: &[u8],
        align: usize,
    ) -> Result<&mut [u8], MemoryError> {
        let dst = self.alloc_bytes(src.len(), align)?;
        dst.copy_from_slice(src);
        Ok(dst)
    }
}

/// Generational handle addressing an entry inside [`ObjectPool`].
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub struct PoolHandle {
    index: u32,
    generation: u32,
}

impl PoolHandle {
    pub fn index(self) -> usize {
        self.index as usize
    }

    pub fn generation(self) -> u32 {
        self.generation
    }
}

#[derive(Debug)]
struct PoolSlot<T> {
    generation: u32,
    value: Option<T>,
}

/// Fixed-capacity generational free-list object pool (zero hot-loop heap allocation).
#[derive(Debug)]
pub struct ObjectPool<T> {
    slots: Vec<PoolSlot<T>>,
    free_list: Vec<u32>,
    active: usize,
}

impl<T> ObjectPool<T> {
    /// Pre-allocate a pool with exact fixed slot capacity.
    pub fn with_capacity(capacity: usize) -> Result<Self, MemoryError> {
        if capacity > u32::MAX as usize {
            return Err(MemoryError::CapacityExceeded);
        }
        let mut slots = Vec::new();
        slots
            .try_reserve_exact(capacity)
            .map_err(|_| MemoryError::AllocationFailed)?;
        let mut free_list = Vec::new();
        free_list
            .try_reserve_exact(capacity)
            .map_err(|_| MemoryError::AllocationFailed)?;
        for i in 0..capacity {
            slots.push(PoolSlot {
                generation: 1,
                value: None,
            });
            // Reverse order so initial allocations yield indices 0, 1, 2, ...
            free_list.push((capacity - 1 - i) as u32);
        }
        Ok(Self {
            slots,
            free_list,
            active: 0,
        })
    }

    pub fn capacity(&self) -> usize {
        self.slots.len()
    }

    pub fn len(&self) -> usize {
        self.active
    }

    pub fn is_empty(&self) -> bool {
        self.active == 0
    }

    /// Insert a value into a recycled slot without allocating.
    pub fn insert(&mut self, value: T) -> Result<PoolHandle, MemoryError> {
        let index = self.free_list.pop().ok_or(MemoryError::PoolExhausted)?;
        let slot = &mut self.slots[index as usize];
        slot.value = Some(value);
        self.active += 1;
        Ok(PoolHandle {
            index,
            generation: slot.generation,
        })
    }

    /// Borrow a live value if the handle generation matches.
    pub fn get(&self, handle: PoolHandle) -> Option<&T> {
        let slot = self.slots.get(handle.index as usize)?;
        if slot.generation != handle.generation {
            return None;
        }
        slot.value.as_ref()
    }

    /// Mutably borrow a live value if the handle generation matches.
    pub fn get_mut(&mut self, handle: PoolHandle) -> Option<&mut T> {
        let slot = self.slots.get_mut(handle.index as usize)?;
        if slot.generation != handle.generation {
            return None;
        }
        slot.value.as_mut()
    }

    /// Remove and return a live value, advancing the slot generation to invalidate stale handles.
    pub fn remove(&mut self, handle: PoolHandle) -> Result<T, MemoryError> {
        let slot = self
            .slots
            .get_mut(handle.index as usize)
            .ok_or(MemoryError::InvalidHandle)?;
        if slot.generation != handle.generation {
            return Err(MemoryError::InvalidHandle);
        }
        let value = slot.value.take().ok_or(MemoryError::InvalidHandle)?;
        // Wrap around non-zero generations so 0 is reserved.
        slot.generation = slot.generation.wrapping_add(1).max(1);
        self.free_list.push(handle.index);
        self.active -= 1;
        Ok(value)
    }

    /// Release all live entries and reset the free-list in O(capacity) without freeing memory.
    pub fn clear(&mut self) {
        self.free_list.clear();
        let cap = self.slots.len();
        for i in (0..cap).rev() {
            let slot = &mut self.slots[i];
            if slot.value.take().is_some() {
                slot.generation = slot.generation.wrapping_add(1).max(1);
            }
            self.free_list.push(i as u32);
        }
        self.active = 0;
    }
}

/// Platform thermal state mapped from Android `PowerManager` thermal severity.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
#[repr(u8)]
pub enum ThermalState {
    Nominal = 0,
    Light = 1,
    Moderate = 2,
    Severe = 3,
    Critical = 4,
}

impl ThermalState {
    pub fn from_android_severity(code: u8) -> Self {
        match code {
            0 => Self::Nominal,
            1 => Self::Light,
            2 => Self::Moderate,
            3 => Self::Severe,
            _ => Self::Critical,
        }
    }

    /// Recommended effect/resolution quality scale (`0.0..=1.0`) for sustained pacing.
    pub const fn max_quality_scale(self) -> f32 {
        match self {
            Self::Nominal => 1.0,
            Self::Light => 0.95,
            Self::Moderate => 0.85,
            Self::Severe => 0.70,
            Self::Critical => 0.50,
        }
    }
}

/// Target hardware capability hints for scheduling and memory-bandwidth budgeting.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct HardwareProfile {
    pub name: &'static str,
    pub target_fps: u32,
    pub sim_tick_hz: u32,
    pub target_frame_budget_us: u64,
    pub preferred_worker_threads: u8,
    pub tile_based_gpu: bool,
    pub simd_width_bytes: u8,
}

impl HardwareProfile {
    /// Target profile for Google Pixel 10 Pro Fold (Tensor G5, 120 Hz LTPO OLED, ARM64 NEON).
    pub const PIXEL_10_PRO_FOLD_TENSOR_G5: Self = Self {
        name: "pixel-10-pro-fold-tensor-g5",
        target_fps: 120,
        sim_tick_hz: 120,
        target_frame_budget_us: TARGET_BUDGET_120HZ_US,
        preferred_worker_threads: 4,
        tile_based_gpu: true,
        simd_width_bytes: 16,
    };

    /// Conservative cross-device Android fallback profile (still no artificial refresh ceiling).
    pub const GENERIC_ANDROID: Self = Self {
        name: "generic-android",
        target_fps: 60,
        sim_tick_hz: 60,
        target_frame_budget_us: 12_000,
        preferred_worker_threads: 2,
        tile_based_gpu: true,
        simd_width_bytes: 16,
    };
}

/// Result of advancing [`RefreshGovernor`] for a single presented frame.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct PacingDecision {
    /// Display refresh period in microseconds (derived from live display Hz; no ceiling).
    pub display_period_us: u64,
    /// Target CPU+GPU processing budget in microseconds (leaves headroom for compositor/vsync).
    pub frame_budget_us: u64,
    /// Number of decoupled fixed-timestep simulation ticks to execute this frame.
    pub sim_ticks: u32,
    /// Fixed simulation step duration in microseconds.
    pub sim_step_us: u64,
    /// Interpolation factor `0.0..1.0` between previous and current simulation state.
    pub render_alpha: f32,
    /// Adaptive visual quality scale `0.50..=1.0`.
    pub quality_scale: f32,
    /// Current thermal state applied to this decision.
    pub thermal_state: ThermalState,
    /// True if EWMA frame time exceeded the frame budget target.
    pub over_budget: bool,
    /// True if the spiral-of-death accumulator clamp dropped excess backlog time.
    pub clamped_backlog: bool,
}

/// Adaptive frame-pacing governor with decoupled fixed-timestep simulation.
///
/// Supports arbitrary display refresh rates (60, 90, 120, 144, 165, 240+ Hz) with no
/// artificial FPS cap. Targets a 66% processing-to-period budget (~5.5 ms at 120 Hz)
/// and scales visual quality smoothly under thermal pressure or sustained overruns.
#[derive(Debug, Clone)]
pub struct RefreshGovernor {
    display_hz: u32,
    sim_tick_hz: u32,
    budget_ratio_pct: u32,
    ewma_frame_us: f64,
    accumulator_us: u64,
    quality_scale: f32,
    thermal_state: ThermalState,
    last_timestamp_us: Option<u64>,
    thermal_transitions: u32,
    refresh_transitions: u32,
    clamped_frames: u64,
}

impl RefreshGovernor {
    /// Create a governor from a display refresh rate (Hz) and fixed simulation rate (Hz).
    /// Zero values are clamped safely to 1 Hz; there is no upper refresh-rate ceiling.
    pub fn new(display_hz: u32, sim_tick_hz: u32) -> Self {
        let hz = display_hz.max(1);
        let sim_hz = sim_tick_hz.max(1);
        let period = Self::period_us_for(hz);
        Self {
            display_hz: hz,
            sim_tick_hz: sim_hz,
            budget_ratio_pct: 66,
            ewma_frame_us: period as f64 * 0.5,
            accumulator_us: 0,
            quality_scale: 1.0,
            thermal_state: ThermalState::Nominal,
            last_timestamp_us: None,
            thermal_transitions: 0,
            refresh_transitions: 0,
            clamped_frames: 0,
        }
    }

    pub fn from_profile(profile: HardwareProfile) -> Self {
        Self::new(profile.target_fps, profile.sim_tick_hz)
    }

    pub fn display_hz(&self) -> u32 {
        self.display_hz
    }

    pub fn sim_tick_hz(&self) -> u32 {
        self.sim_tick_hz
    }

    pub fn ewma_frame_us(&self) -> f64 {
        self.ewma_frame_us
    }

    pub fn quality_scale(&self) -> f32 {
        self.quality_scale
    }

    pub fn thermal_state(&self) -> ThermalState {
        self.thermal_state
    }

    pub fn thermal_transitions(&self) -> u32 {
        self.thermal_transitions
    }

    pub fn refresh_transitions(&self) -> u32 {
        self.refresh_transitions
    }

    pub fn clamped_frames(&self) -> u64 {
        self.clamped_frames
    }

    pub fn period_us_for(hz: u32) -> u64 {
        1_000_000u64 / u64::from(hz.max(1))
    }

    pub fn frame_budget_us(&self) -> u64 {
        let period = Self::period_us_for(self.display_hz);
        (period.saturating_mul(u64::from(self.budget_ratio_pct))) / 100
    }

    /// Update the live display refresh rate without resetting simulation state.
    /// Accepts any positive Hz value (60, 90, 120, 144, 165, 240, 360, ...).
    pub fn set_display_hz(&mut self, hz: u32) {
        let next = hz.max(1);
        if next != self.display_hz {
            self.display_hz = next;
            self.refresh_transitions = self.refresh_transitions.saturating_add(1);
        }
    }

    /// Update thermal headroom state from platform telemetry.
    pub fn set_thermal_state(&mut self, state: ThermalState) {
        if state != self.thermal_state {
            self.thermal_state = state;
            self.thermal_transitions = self.thermal_transitions.saturating_add(1);
            let cap = state.max_quality_scale();
            if self.quality_scale > cap {
                self.quality_scale = cap;
            }
        }
    }

    /// Reset the monotonic clock anchor after pause/resume or foldable surface recreation.
    pub fn reset_clock_anchor(&mut self) {
        self.last_timestamp_us = None;
        self.accumulator_us = 0;
    }

    /// Advance pacing using a monotonic frame timestamp and the previous frame's work duration.
    pub fn step(&mut self, timestamp_us: u64, measured_work_us: u64) -> PacingDecision {
        const EWMA_ALPHA: f64 = 0.15;
        let display_period_us = Self::period_us_for(self.display_hz);
        let frame_budget_us = self.frame_budget_us();
        let sim_step_us = Self::period_us_for(self.sim_tick_hz);

        let delta_us = match self.last_timestamp_us {
            Some(prev) if timestamp_us >= prev => timestamp_us - prev,
            Some(_) => display_period_us, // Guard against non-monotonic caller bug
            None => sim_step_us,
        };
        self.last_timestamp_us = Some(timestamp_us);

        self.ewma_frame_us =
            EWMA_ALPHA * (measured_work_us as f64) + (1.0 - EWMA_ALPHA) * self.ewma_frame_us;

        let max_accum = sim_step_us.saturating_mul(u64::from(MAX_SUBSTEPS_PER_FRAME));
        let mut clamped_backlog = false;
        let candidate_accum = self.accumulator_us.saturating_add(delta_us);
        self.accumulator_us = if candidate_accum > max_accum {
            clamped_backlog = true;
            self.clamped_frames = self.clamped_frames.saturating_add(1);
            max_accum
        } else {
            candidate_accum
        };

        let mut sim_ticks = 0u32;
        while self.accumulator_us >= sim_step_us && sim_ticks < MAX_SUBSTEPS_PER_FRAME {
            self.accumulator_us -= sim_step_us;
            sim_ticks += 1;
        }
        let render_alpha = (self.accumulator_us as f32 / sim_step_us as f32).clamp(0.0, 1.0);

        let over_budget = self.ewma_frame_us > frame_budget_us as f64;
        let thermal_cap = self.thermal_state.max_quality_scale();
        if over_budget {
            self.quality_scale = (self.quality_scale - 0.02).max(0.50).min(thermal_cap);
        } else if self.ewma_frame_us < (frame_budget_us as f64) * 0.80 {
            self.quality_scale = (self.quality_scale + 0.005).min(thermal_cap);
        }

        PacingDecision {
            display_period_us,
            frame_budget_us,
            sim_ticks,
            sim_step_us,
            render_alpha,
            quality_scale: self.quality_scale,
            thermal_state: self.thermal_state,
            over_budget,
            clamped_backlog,
        }
    }
}
