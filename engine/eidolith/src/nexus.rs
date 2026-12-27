//! NEXUS — Modular engine capability registry, versioned configuration,
//! single-owner lifecycle contract, and cross-feature coordination for EIDOLITH v0.6.0 AION.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.

#![forbid(unsafe_code)]

use std::fmt;
use std::thread::{self, ThreadId};

/// Version of `NexusSettingsV1`.
pub const NEXUS_SETTINGS_VERSION: u32 = 1;
/// Engine semantic version constants reported via capability negotiation.
pub const EIDOLITH_VERSION_MAJOR: u32 = 0;
pub const EIDOLITH_VERSION_MINOR: u32 = 6;
pub const EIDOLITH_VERSION_PATCH: u32 = 0;

/// Capability flags identifying each of the eight AION systems.
pub const CAP_CHRONOS: u32 = 1 << 0;
pub const CAP_ATLAS: u32 = 1 << 1;
pub const CAP_AEGIS: u32 = 1 << 2;
pub const CAP_LUMEN_II: u32 = 1 << 3;
pub const CAP_GENESIS: u32 = 1 << 4;
pub const CAP_ENTROPY: u32 = 1 << 5;
pub const CAP_NEXUS: u32 = 1 << 6;
pub const CAP_ORACLE: u32 = 1 << 7;
pub const CAP_ALL_AION: u32 = CAP_CHRONOS
    | CAP_ATLAS
    | CAP_AEGIS
    | CAP_LUMEN_II
    | CAP_GENESIS
    | CAP_ENTROPY
    | CAP_NEXUS
    | CAP_ORACLE;

/// Mode flags constraining invalid combinations at initialization time.
pub const NEXUS_MODE_HEADLESS_STRICT: u32 = 1 << 0;
pub const NEXUS_MODE_SERIAL_ONLY: u32 = 1 << 1;
pub const NEXUS_MODE_ALLOW_AGGREGATION: u32 = 1 << 2;
pub const NEXUS_MODE_DIAGNOSTICS_ENABLED: u32 = 1 << 3;

/// Compute IEEE CRC-32 (integrity check against accidental corruption, not cryptographic auth).
pub fn crc32_ieee(data: &[u8]) -> u32 {
    let mut crc = !0u32;
    for &b in data {
        crc ^= u32::from(b);
        for _ in 0..8 {
            crc = (crc >> 1) ^ (0xedb8_8320 & 0u32.wrapping_sub(crc & 1));
        }
    }
    !crc
}

/// Deterministic FNV-1a mixer shared by AION state hashes and manifests.
#[inline]
pub fn fnv1a_mix(h: &mut u64, bytes: &[u8]) {
    for &b in bytes {
        *h ^= u64::from(b);
        *h = h.wrapping_mul(0x0100_0000_01b3);
    }
}

/// Deterministic SplitMix64 PRNG (isolated per region/subsystem stream).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DeterministicRng {
    state: u64,
}

impl DeterministicRng {
    pub const fn new(seed: u64) -> Self {
        Self { state: seed }
    }

    pub const fn state(&self) -> u64 {
        self.state
    }

    pub fn next_u64(&mut self) -> u64 {
        self.state = self.state.wrapping_add(0x9e37_79b9_7f4a_7c15);
        let mut z = self.state;
        z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
        z ^ (z >> 31)
    }

    pub fn next_bounded(&mut self, bound: u64) -> u64 {
        if bound == 0 {
            return 0;
        }
        ((u128::from(self.next_u64()) * u128::from(bound)) >> 64) as u64
    }

    pub fn next_f32_01(&mut self) -> f32 {
        ((self.next_u64() >> 40) as f32) / ((1u32 << 24) as f32)
    }

    pub fn next_signed_f32(&mut self) -> f32 {
        self.next_f32_01() * 2.0 - 1.0
    }
}

/// Typed bitmask wrapper for AION capability negotiation.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub struct CapabilityFlags(pub u32);

impl CapabilityFlags {
    pub const fn bits(self) -> u32 {
        self.0
    }

    pub const fn contains(self, other: u32) -> bool {
        (self.0 & other) == other
    }

    pub const fn union(self, other: Self) -> Self {
        Self(self.0 | other.0)
    }

    pub const fn intersection(self, other: Self) -> Self {
        Self(self.0 & other.0)
    }

    pub const fn is_empty(self) -> bool {
        self.0 == 0
    }
}

/// Explicit errors produced by NEXUS validation, lifecycle, and ownership guards.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum NexusError {
    UnsupportedVersion,
    InvalidStructSize,
    InvalidDimensions,
    InvalidWorkerCount,
    InvalidBudget,
    InvalidCombination,
    MissingDependency { capability: u32, required: u32 },
    CapabilityUnavailable(u32),
    ThreadAffinityViolation,
    InvalidState { expected: NexusLifecycleState, actual: NexusLifecycleState },
    AlreadyShutDown,
    BufferTooSmall { required: usize, provided: usize },
    CorruptPayload,
}

impl fmt::Display for NexusError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{self:?}")
    }
}

impl std::error::Error for NexusError {}

/// Single-owner lifecycle states for `NexusEngine`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum NexusLifecycleState {
    Initialized = 0,
    Running = 1,
    Paused = 2,
    Cancelled = 3,
    ShutDown = 4,
}

/// Static dependency graph and compile-time availability registry.
pub struct CapabilityRegistry;

impl CapabilityRegistry {
    /// Return the exact bitmask of AION capabilities compiled into this build.
    pub const fn compiled_capabilities() -> CapabilityFlags {
        let mut bits = 0u32;
        #[cfg(feature = "nexus-core")]
        {
            bits |= CAP_NEXUS;
        }
        #[cfg(feature = "aegis-resource")]
        {
            bits |= CAP_AEGIS;
        }
        #[cfg(feature = "oracle-diagnostics")]
        {
            bits |= CAP_ORACLE;
        }
        #[cfg(feature = "chronos")]
        {
            bits |= CAP_CHRONOS;
        }
        #[cfg(feature = "atlas")]
        {
            bits |= CAP_ATLAS;
        }
        #[cfg(feature = "lumen-render")]
        {
            bits |= CAP_LUMEN_II;
        }
        #[cfg(feature = "entropy")]
        {
            bits |= CAP_ENTROPY;
        }
        #[cfg(feature = "genesis-alife")]
        {
            bits |= CAP_GENESIS;
        }
        CapabilityFlags(bits)
    }

    /// Return the transitive required dependency bitmask for a single capability bit.
    pub const fn required_dependencies(cap: u32) -> CapabilityFlags {
        let mut req = CAP_NEXUS;
        if (cap & CAP_AEGIS) != 0 {
            req |= CAP_AEGIS;
        }
        if (cap & CAP_ORACLE) != 0 {
            req |= CAP_ORACLE;
        }
        if (cap & CAP_CHRONOS) != 0 {
            req |= CAP_CHRONOS | CAP_AEGIS;
        }
        if (cap & CAP_ATLAS) != 0 {
            req |= CAP_ATLAS | CAP_AEGIS;
        }
        if (cap & CAP_LUMEN_II) != 0 {
            req |= CAP_LUMEN_II | CAP_AEGIS;
        }
        if (cap & CAP_ENTROPY) != 0 {
            req |= CAP_ENTROPY | CAP_CHRONOS | CAP_ATLAS | CAP_AEGIS;
        }
        if (cap & CAP_GENESIS) != 0 {
            req |= CAP_GENESIS | CAP_ENTROPY | CAP_CHRONOS | CAP_ATLAS | CAP_AEGIS;
        }
        CapabilityFlags(req)
    }

    /// Validate a caller's requested capability selection against dependencies,
    /// mode constraints, and the capabilities actually compiled into this binary.
    pub fn validate_selection(
        requested: CapabilityFlags,
        mode_flags: u32,
    ) -> Result<CapabilityFlags, NexusError> {
        let unknown = requested.bits() & !CAP_ALL_AION;
        if unknown != 0 {
            return Err(NexusError::CapabilityUnavailable(unknown));
        }
        if requested.is_empty() {
            return Err(NexusError::InvalidCombination);
        }
        let compiled = Self::compiled_capabilities();
        let missing_compiled = requested.bits() & !compiled.bits();
        if missing_compiled != 0 {
            return Err(NexusError::CapabilityUnavailable(missing_compiled));
        }
        // Strict headless mode explicitly forbids rendering subsystem activation.
        if (mode_flags & NEXUS_MODE_HEADLESS_STRICT) != 0 && requested.contains(CAP_LUMEN_II) {
            return Err(NexusError::InvalidCombination);
        }
        // Every selected capability must explicitly include its required dependencies.
        for bit_idx in 0..8u32 {
            let cap = 1u32 << bit_idx;
            if requested.contains(cap) {
                let deps = Self::required_dependencies(cap);
                let missing = deps.bits() & !requested.bits();
                if missing != 0 {
                    return Err(NexusError::MissingDependency {
                        capability: cap,
                        required: missing,
                    });
                }
            }
        }
        Ok(requested)
    }

    /// Expand a requested bitmask with all transitive dependencies (if compiled).
    pub fn resolve_dependencies(requested: CapabilityFlags) -> Result<CapabilityFlags, NexusError> {
        let unknown = requested.bits() & !CAP_ALL_AION;
        if unknown != 0 || requested.is_empty() {
            return Err(NexusError::CapabilityUnavailable(unknown));
        }
        let full = Self::required_dependencies(requested.bits());
        let compiled = Self::compiled_capabilities();
        let unavailable = full.bits() & !compiled.bits();
        if unavailable != 0 {
            return Err(NexusError::CapabilityUnavailable(unavailable));
        }
        Ok(full)
    }
}

/// Versioned configuration passed to `NexusEngine::initialize`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct NexusSettingsV1 {
    pub version: u32,
    pub struct_size: u32,
    pub world_seed: u64,
    pub world_width: i32,
    pub world_height: i32,
    pub requested_capabilities: CapabilityFlags,
    pub mode_flags: u32,
    pub worker_count: u32,
    pub aegis_profile: u8,
    pub max_memory_bytes: u64,
    pub max_agents: u32,
    pub max_resident_regions: u32,
    pub tick_hz: u32,
}

impl NexusSettingsV1 {
    pub const EXPECTED_SIZE: u32 = std::mem::size_of::<Self>() as u32;

    pub fn minimal_headless(world_seed: u64) -> Self {
        Self {
            version: NEXUS_SETTINGS_VERSION,
            struct_size: Self::EXPECTED_SIZE,
            world_seed,
            world_width: 256,
            world_height: 256,
            requested_capabilities: CapabilityFlags(
                CAP_NEXUS | CAP_AEGIS | CAP_CHRONOS | CAP_ATLAS,
            ),
            mode_flags: NEXUS_MODE_HEADLESS_STRICT | NEXUS_MODE_SERIAL_ONLY,
            worker_count: 1,
            aegis_profile: 0, // Efficiency
            max_memory_bytes: 16 * 1024 * 1024,
            max_agents: 0,
            max_resident_regions: 32,
            tick_hz: 60,
        }
    }

    pub fn renderer_only(world_seed: u64) -> Self {
        Self {
            version: NEXUS_SETTINGS_VERSION,
            struct_size: Self::EXPECTED_SIZE,
            world_seed,
            world_width: 256,
            world_height: 256,
            requested_capabilities: CapabilityFlags(CAP_NEXUS | CAP_AEGIS | CAP_LUMEN_II),
            mode_flags: NEXUS_MODE_SERIAL_ONLY,
            worker_count: 1,
            aegis_profile: 1, // Balanced
            max_memory_bytes: 32 * 1024 * 1024,
            max_agents: 0,
            max_resident_regions: 16,
            tick_hz: 60,
        }
    }

    pub fn full_simulation(world_seed: u64) -> Self {
        Self {
            version: NEXUS_SETTINGS_VERSION,
            struct_size: Self::EXPECTED_SIZE,
            world_seed,
            world_width: 512,
            world_height: 512,
            requested_capabilities: CapabilityFlags(CAP_ALL_AION),
            mode_flags: NEXUS_MODE_ALLOW_AGGREGATION | NEXUS_MODE_DIAGNOSTICS_ENABLED,
            worker_count: 4,
            aegis_profile: 1, // Balanced
            max_memory_bytes: 128 * 1024 * 1024,
            max_agents: 256,
            max_resident_regions: 64,
            tick_hz: 60,
        }
    }

    pub fn validate(&self) -> Result<CapabilityFlags, NexusError> {
        if self.version != NEXUS_SETTINGS_VERSION {
            return Err(NexusError::UnsupportedVersion);
        }
        if self.struct_size < Self::EXPECTED_SIZE {
            return Err(NexusError::InvalidStructSize);
        }
        if self.world_width < 16
            || self.world_height < 16
            || self.world_width > 16_384
            || self.world_height > 16_384
        {
            return Err(NexusError::InvalidDimensions);
        }
        if self.worker_count == 0 || self.worker_count > 16 {
            return Err(NexusError::InvalidWorkerCount);
        }
        if (self.mode_flags & NEXUS_MODE_SERIAL_ONLY) != 0 && self.worker_count > 1 {
            return Err(NexusError::InvalidCombination);
        }
        if self.max_memory_bytes < 64 * 1024 || self.max_resident_regions == 0 || self.tick_hz == 0 {
            return Err(NexusError::InvalidBudget);
        }
        if self.aegis_profile > 3 {
            return Err(NexusError::InvalidBudget);
        }
        CapabilityRegistry::validate_selection(self.requested_capabilities, self.mode_flags)
    }
}

/// Immutable snapshot view with explicit independent lifetime and epoch.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct NexusReadSnapshot {
    pub settings_version: u32,
    pub snapshot_epoch: u64,
    pub tick: u64,
    pub state_hash: u64,
    pub active_capabilities: CapabilityFlags,
    pub lifecycle: NexusLifecycleState,
    pub allocated_workers: u32,
    pub tracked_bytes: u64,
    pub cancelled_ops: u64,
}

/// Single authoritative owner coordinating lifecycle, thread affinity, and lazy subsystem slots.
pub struct NexusEngine {
    settings: NexusSettingsV1,
    active_caps: CapabilityFlags,
    owner_thread: ThreadId,
    lifecycle: NexusLifecycleState,
    tick: u64,
    snapshot_epoch: u64,
    cancelled_ops: u64,
    allocated_workers: u32,
    tracked_bytes: u64,
    state_hash: u64,
}

impl NexusEngine {
    /// Initialize a new single-owner engine instance.
    /// No background workers or unused subsystem allocations are created at init.
    pub fn initialize(settings: NexusSettingsV1) -> Result<Self, NexusError> {
        let active_caps = settings.validate()?;
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fnv1a_mix(&mut h, &settings.world_seed.to_le_bytes());
        fnv1a_mix(&mut h, &active_caps.bits().to_le_bytes());
        fnv1a_mix(&mut h, &settings.mode_flags.to_le_bytes());
        // Track only baseline metadata cost; subsystems charge only when enabled/used.
        let base_bytes = std::mem::size_of::<Self>() as u64;
        Ok(Self {
            settings,
            active_caps,
            owner_thread: thread::current().id(),
            lifecycle: NexusLifecycleState::Initialized,
            tick: 0,
            snapshot_epoch: 1,
            cancelled_ops: 0,
            allocated_workers: if settings.worker_count > 1 {
                settings.worker_count
            } else {
                0
            },
            tracked_bytes: base_bytes,
            state_hash: h,
        })
    }

    pub fn settings(&self) -> NexusSettingsV1 {
        self.settings
    }

    pub fn active_capabilities(&self) -> CapabilityFlags {
        self.active_caps
    }

    pub fn lifecycle(&self) -> NexusLifecycleState {
        self.lifecycle
    }

    pub fn owner_thread(&self) -> ThreadId {
        self.owner_thread
    }

    pub fn tick(&self) -> u64 {
        self.tick
    }

    pub fn allocated_workers(&self) -> u32 {
        self.allocated_workers
    }

    pub fn tracked_bytes(&self) -> u64 {
        self.tracked_bytes
    }

    pub fn state_hash(&self) -> u64 {
        self.state_hash
    }

    pub fn check_thread_affinity(&self) -> Result<(), NexusError> {
        if thread::current().id() != self.owner_thread {
            return Err(NexusError::ThreadAffinityViolation);
        }
        Ok(())
    }

    pub fn start(&mut self) -> Result<(), NexusError> {
        self.check_thread_affinity()?;
        match self.lifecycle {
            NexusLifecycleState::Initialized
            | NexusLifecycleState::Paused
            | NexusLifecycleState::Cancelled => {
                self.lifecycle = NexusLifecycleState::Running;
                Ok(())
            }
            NexusLifecycleState::Running => Ok(()),
            NexusLifecycleState::ShutDown => Err(NexusError::AlreadyShutDown),
        }
    }

    pub fn pause(&mut self) -> Result<(), NexusError> {
        self.check_thread_affinity()?;
        match self.lifecycle {
            NexusLifecycleState::ShutDown => Err(NexusError::AlreadyShutDown),
            _ => {
                self.lifecycle = NexusLifecycleState::Paused;
                Ok(())
            }
        }
    }

    pub fn resume(&mut self) -> Result<(), NexusError> {
        self.start()
    }

    pub fn cancel_work(&mut self) -> Result<u64, NexusError> {
        self.check_thread_affinity()?;
        if self.lifecycle == NexusLifecycleState::ShutDown {
            return Err(NexusError::AlreadyShutDown);
        }
        self.lifecycle = NexusLifecycleState::Cancelled;
        self.cancelled_ops = self.cancelled_ops.saturating_add(1);
        self.snapshot_epoch = self.snapshot_epoch.saturating_add(1);
        Ok(self.cancelled_ops)
    }

    pub fn record_tracked_bytes(&mut self, bytes: u64) {
        self.tracked_bytes = (std::mem::size_of::<Self>() as u64).saturating_add(bytes);
    }

    pub fn advance_tick(&mut self, subsystem_hash: u64) -> Result<NexusReadSnapshot, NexusError> {
        self.check_thread_affinity()?;
        match self.lifecycle {
            NexusLifecycleState::Initialized => {
                self.lifecycle = NexusLifecycleState::Running;
            }
            NexusLifecycleState::Running => {}
            NexusLifecycleState::ShutDown => return Err(NexusError::AlreadyShutDown),
            other => {
                return Err(NexusError::InvalidState {
                    expected: NexusLifecycleState::Running,
                    actual: other,
                });
            }
        }
        self.tick = self.tick.saturating_add(1);
        self.snapshot_epoch = self.snapshot_epoch.saturating_add(1);
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fnv1a_mix(&mut h, &self.settings.world_seed.to_le_bytes());
        fnv1a_mix(&mut h, &self.tick.to_le_bytes());
        fnv1a_mix(&mut h, &subsystem_hash.to_le_bytes());
        self.state_hash = h;
        Ok(self.capture_snapshot())
    }

    pub fn capture_snapshot(&self) -> NexusReadSnapshot {
        NexusReadSnapshot {
            settings_version: self.settings.version,
            snapshot_epoch: self.snapshot_epoch,
            tick: self.tick,
            state_hash: self.state_hash,
            active_capabilities: self.active_caps,
            lifecycle: self.lifecycle,
            allocated_workers: self.allocated_workers,
            tracked_bytes: self.tracked_bytes,
            cancelled_ops: self.cancelled_ops,
        }
    }

    /// Idempotent clean shutdown releasing tracked worker accounting.
    pub fn shutdown(&mut self) -> Result<(), NexusError> {
        self.check_thread_affinity()?;
        self.allocated_workers = 0;
        self.lifecycle = NexusLifecycleState::ShutDown;
        self.snapshot_epoch = self.snapshot_epoch.saturating_add(1);
        Ok(())
    }
}
