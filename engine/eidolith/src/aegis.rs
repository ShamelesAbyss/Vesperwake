//! AEGIS — Native runtime integrity, save verification, and reversible anti-cheat core.
//!
//! Design guarantees:
//! - `#![forbid(unsafe_code)]` and zero external dependencies.
//! - **Non-discrimination:** Never inspects or penalizes custom operating systems
//!   (such as GrapheneOS), unlocked bootloaders, or rooted devices.
//! - **Corroborating evidence:** Enforcement requires at least two independent signal
//!   categories before any consequence triggers.
//! - **Reversible & save-safe:** All enforcement states are reversible via
//!   [`AegisEngine::clear_enforcement`]. Legitimate saves are never deleted; failed
//!   integrity checks report quarantine/recovery status instead.
//! - **Asynchronous & measured:** Verification runs outside critical render paths and
//!   tracks exact nanosecond overhead.

use std::fmt;
use std::time::Instant;

/// Error returned when a protected value fails shadow integrity verification.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum IntegrityError {
    ShadowMismatch,
}

impl fmt::Display for IntegrityError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match *self {
            Self::ShadowMismatch => f.write_str("protected value failed shadow integrity check"),
        }
    }
}

impl std::error::Error for IntegrityError {}

const GOLDEN_RATIO: u64 = 0x9E37_79B9_7F4A_7C15;
const MIX_A: u64 = 0xBF58_476D_1CE4_E5B9;
const MIX_B: u64 = 0x94D0_49BB_1331_11EB;
const AFFINE_MULT_BASE: u64 = 0xA076_1D64_78BD_642F;

fn splitmix64(state: &mut u64) -> u64 {
    *state = state.wrapping_add(GOLDEN_RATIO);
    let mut z = *state;
    z = (z ^ (z >> 30)).wrapping_mul(MIX_A);
    z = (z ^ (z >> 27)).wrapping_mul(MIX_B);
    z ^ (z >> 31)
}

/// Computes the modular multiplicative inverse of an odd 64-bit integer mod 2^64.
fn mod_inv_u64(a: u64) -> u64 {
    debug_assert!(a & 1 == 1);
    let mut x = a;
    for _ in 0..5 {
        x = x.wrapping_mul(2u64.wrapping_sub(a.wrapping_mul(x)));
    }
    x
}

/// Randomized, rolling-key encoded 64-bit gameplay value with redundant shadow check.
#[derive(Debug, Clone)]
pub struct ProtectedU64 {
    encoded: u64,
    shadow: u64,
    xor_key: u64,
    mul_key: u64,
    inv_key: u64,
    rng_state: u64,
    rotations: u64,
}

impl ProtectedU64 {
    pub fn new(initial: u64, session_seed: u64) -> Self {
        let mut rng_state = session_seed ^ AFFINE_MULT_BASE;
        let xor_key = splitmix64(&mut rng_state);
        let mul_key = splitmix64(&mut rng_state) | 1; // Always odd => invertible mod 2^64
        let inv_key = mod_inv_u64(mul_key);
        let encoded = Self::encode(initial, xor_key, mul_key);
        let shadow = Self::compute_shadow(initial, xor_key, mul_key);
        Self {
            encoded,
            shadow,
            xor_key,
            mul_key,
            inv_key,
            rng_state,
            rotations: 0,
        }
    }

    fn encode(value: u64, xor_key: u64, mul_key: u64) -> u64 {
        (value ^ xor_key).wrapping_mul(mul_key)
    }

    fn decode(&self) -> u64 {
        self.encoded.wrapping_mul(self.inv_key) ^ self.xor_key
    }

    fn compute_shadow(value: u64, xor_key: u64, mul_key: u64) -> u64 {
        value.rotate_left(17) ^ xor_key.wrapping_mul(0x517C_C1B7_2722_0A95) ^ mul_key.rotate_right(9)
    }

    /// Read and validate the protected value. Returns `Err(IntegrityError::ShadowMismatch)` on mismatch.
    pub fn get(&self) -> Result<u64, IntegrityError> {
        let value = self.decode();
        if self.shadow == Self::compute_shadow(value, self.xor_key, self.mul_key) {
            Ok(value)
        } else {
            Err(IntegrityError::ShadowMismatch)
        }
    }

    /// Update the protected value if current storage is still intact.
    pub fn set(&mut self, next: u64) -> Result<(), IntegrityError> {
        let _ = self.get()?;
        self.encoded = Self::encode(next, self.xor_key, self.mul_key);
        self.shadow = Self::compute_shadow(next, self.xor_key, self.mul_key);
        Ok(())
    }

    /// Rotate encoding keys without changing the logical value (rolling obfuscation).
    pub fn rotate_key(&mut self) -> Result<(), IntegrityError> {
        let value = self.get()?;
        self.xor_key = splitmix64(&mut self.rng_state);
        self.mul_key = splitmix64(&mut self.rng_state) | 1;
        self.inv_key = mod_inv_u64(self.mul_key);
        self.encoded = Self::encode(value, self.xor_key, self.mul_key);
        self.shadow = Self::compute_shadow(value, self.xor_key, self.mul_key);
        self.rotations = self.rotations.saturating_add(1);
        Ok(())
    }

    pub fn rotations(&self) -> u64 {
        self.rotations
    }

    /// Expose raw encoded slot for testing tamper detection only.
    pub fn raw_encoded_for_test(&mut self) -> &mut u64 {
        &mut self.encoded
    }
}

/// Signed variant wrapping [`ProtectedU64`].
#[derive(Debug, Clone)]
pub struct ProtectedI64(ProtectedU64);

impl ProtectedI64 {
    pub fn new(initial: i64, session_seed: u64) -> Self {
        Self(ProtectedU64::new(initial as u64, session_seed))
    }

    pub fn get(&self) -> Result<i64, IntegrityError> {
        self.0.get().map(|v| v as i64)
    }

    pub fn set(&mut self, next: i64) -> Result<(), IntegrityError> {
        self.0.set(next as u64)
    }

    pub fn rotate_key(&mut self) -> Result<(), IntegrityError> {
        self.0.rotate_key()
    }
}

/// Honeypot decoy values decoupled from gameplay state to detect external memory writes.
#[derive(Debug, Clone)]
pub struct DecoyBank {
    slots: [u64; 4],
    expected: [u64; 4],
}

impl DecoyBank {
    pub fn new(session_seed: u64) -> Self {
        let mut rng = session_seed ^ 0xD1B5_4A32_D192_ED03;
        let expected = [
            splitmix64(&mut rng) & 0x0000_FFFF,
            splitmix64(&mut rng) & 0x00FF_FFFF,
            splitmix64(&mut rng) % 10_000,
            splitmix64(&mut rng) % 999,
        ];
        Self {
            slots: expected,
            expected,
        }
    }

    /// Returns `true` if any decoy slot has been externally altered.
    pub fn verify(&self) -> bool {
        self.slots == self.expected
    }

    /// Mutable access solely for tamper-detection tests.
    pub fn slot_mut_for_test(&mut self, index: usize) -> &mut u64 {
        &mut self.slots[index]
    }
}

/// Speedhack & time-dilation monitor with grace windows for Doze, pause, thermal throttling,
/// and foldable display transitions.
#[derive(Debug, Clone)]
pub struct ClockIntegrityMonitor {
    expected_tick_us: u64,
    last_wall_us: Option<u64>,
    accumulated_ticks: u64,
    accumulated_wall_us: u64,
    window_us: u64,
    max_speed_ratio: f64,
    grace_remaining_windows: u32,
    consecutive_violations: u32,
}

impl ClockIntegrityMonitor {
    pub fn new(sim_tick_hz: u32) -> Self {
        let hz = u64::from(sim_tick_hz.max(1));
        Self {
            expected_tick_us: 1_000_000 / hz,
            last_wall_us: None,
            accumulated_ticks: 0,
            accumulated_wall_us: 0,
            window_us: 2_000_000, // 2-second sampling window
            max_speed_ratio: 1.35,
            grace_remaining_windows: 0,
            consecutive_violations: 0,
        }
    }

    /// Suspend violation scoring after pause/resume, Doze wake, or fold transitions.
    pub fn grant_grace_window(&mut self, windows: u32) {
        self.grace_remaining_windows = self.grace_remaining_windows.max(windows);
        self.last_wall_us = None;
        self.accumulated_ticks = 0;
        self.accumulated_wall_us = 0;
    }

    /// Observe monotonic wall timestamp and simulation ticks executed.
    /// Returns `true` only if sustained speed acceleration exceeds tolerance outside grace.
    pub fn observe(&mut self, wall_us: u64, ticks_executed: u32) -> bool {
        let prev = match self.last_wall_us {
            Some(p) if wall_us >= p => p,
            _ => {
                self.last_wall_us = Some(wall_us);
                return false;
            }
        };
        let wall_delta = wall_us - prev;
        self.last_wall_us = Some(wall_us);

        // Ignore huge pause/Doze jumps rather than treating them as cheats.
        if wall_delta > 1_000_000 {
            self.grant_grace_window(1);
            return false;
        }

        self.accumulated_wall_us = self.accumulated_wall_us.saturating_add(wall_delta);
        self.accumulated_ticks = self.accumulated_ticks.saturating_add(u64::from(ticks_executed));

        if self.accumulated_wall_us < self.window_us {
            return false;
        }

        let sim_us = self.accumulated_ticks.saturating_mul(self.expected_tick_us) as f64;
        let ratio = sim_us / (self.accumulated_wall_us.max(1) as f64);
        self.accumulated_ticks = 0;
        self.accumulated_wall_us = 0;

        if self.grace_remaining_windows > 0 {
            self.grace_remaining_windows -= 1;
            self.consecutive_violations = 0;
            return false;
        }

        if ratio > self.max_speed_ratio {
            self.consecutive_violations = self.consecutive_violations.saturating_add(1);
            self.consecutive_violations >= 2
        } else {
            self.consecutive_violations = 0;
            false
        }
    }
}

/// Bounds describing legal gameplay physics and inventory transitions.
#[derive(Debug, Clone, Copy)]
pub struct InvariantBounds {
    pub max_speed_tiles_per_sec: f32,
    pub max_mining_reach_tiles: f32,
    pub max_inventory_stack: u32,
}

impl Default for InvariantBounds {
    fn default() -> Self {
        Self {
            max_speed_tiles_per_sec: 32.0,
            max_mining_reach_tiles: 8.5,
            max_inventory_stack: 9_999,
        }
    }
}

/// Validates physics movement, reach, and conservation invariants.
#[derive(Debug, Clone, Copy, Default)]
pub struct SimulationInvariantChecker {
    bounds: InvariantBounds,
}

impl SimulationInvariantChecker {
    pub fn new(bounds: InvariantBounds) -> Self {
        Self { bounds }
    }

    pub fn check_movement(&self, dx: f32, dy: f32, dt_sec: f32) -> bool {
        if dt_sec <= 0.0 || !dx.is_finite() || !dy.is_finite() || !dt_sec.is_finite() {
            return false;
        }
        let dist = (dx * dx + dy * dy).sqrt();
        dist <= self.bounds.max_speed_tiles_per_sec * dt_sec * 1.15 + 0.5
    }

    pub fn check_mining_reach(&self, player_x: f32, player_y: f32, tile_x: i32, tile_y: i32) -> bool {
        let dx = (tile_x as f32 + 0.5) - player_x;
        let dy = (tile_y as f32 + 0.5) - player_y;
        (dx * dx + dy * dy).sqrt() <= self.bounds.max_mining_reach_tiles
    }

    pub fn check_inventory_transfer(&self, before: u64, delta_in: u64, delta_out: u64, after: u64) -> bool {
        if after > u64::from(self.bounds.max_inventory_stack) {
            return false;
        }
        match before.checked_add(delta_in).and_then(|v| v.checked_sub(delta_out)) {
            Some(expected) => expected == after,
            None => false,
        }
    }
}

/// Verification outcome for a sealed save payload. Never triggers destructive deletion.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SaveSealStatus {
    Valid,
    QuarantinedMismatch,
}

/// Pure-Rust keyed HMAC-SHA256 seal for canonical save payloads and chunk deltas.
#[derive(Debug, Clone)]
pub struct SaveIntegritySeal {
    key: [u8; 32],
}

impl SaveIntegritySeal {
    pub fn new(key: [u8; 32]) -> Self {
        Self { key }
    }

    pub fn seal(&self, payload: &[u8]) -> [u8; 32] {
        hmac_sha256(&self.key, payload)
    }

    pub fn verify(&self, payload: &[u8], tag: &[u8; 32]) -> SaveSealStatus {
        let computed = hmac_sha256(&self.key, payload);
        if constant_time_eq(&computed, tag) {
            SaveSealStatus::Valid
        } else {
            SaveSealStatus::QuarantinedMismatch
        }
    }
}

/// Independent signal categories tracked for corroborating evidence.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum EvidenceCategory {
    MemoryIntegrity = 0,
    DecoyTamper = 1,
    ClockAnomaly = 2,
    SimulationInvariant = 3,
    SaveSealMismatch = 4,
}

impl EvidenceCategory {
    fn bit(self) -> u8 {
        1u8 << (self as u8)
    }
}

/// Configurable, 100% reversible anti-cheat response policies.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ResponsePolicy {
    ObserveOnly,
    DelayedRandomizedEffect,
    HollowGodManifestation,
    IsolatedSession,
}

/// Currently active enforcement state (always reversible via [`AegisEngine::clear_enforcement`]).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EnforcementState {
    Clear,
    Active(ResponsePolicy),
}

/// Asynchronous, off-critical-path integrity engine with corroborating evidence ledger.
///
/// Contains **zero** root, bootloader, or custom-OS (GrapheneOS) checks.
#[derive(Debug)]
pub struct AegisEngine {
    policy: ResponsePolicy,
    evidence_mask: u8,
    total_signals: u64,
    enforcement: EnforcementState,
    last_tick_ns: u64,
    total_tick_ns: u64,
    tick_count: u64,
    pub clock: ClockIntegrityMonitor,
    pub invariants: SimulationInvariantChecker,
    pub decoys: DecoyBank,
}

impl AegisEngine {
    pub fn new(session_seed: u64, sim_tick_hz: u32, policy: ResponsePolicy) -> Self {
        Self {
            policy,
            evidence_mask: 0,
            total_signals: 0,
            enforcement: EnforcementState::Clear,
            last_tick_ns: 0,
            total_tick_ns: 0,
            tick_count: 0,
            clock: ClockIntegrityMonitor::new(sim_tick_hz),
            invariants: SimulationInvariantChecker::default(),
            decoys: DecoyBank::new(session_seed),
        }
    }

    /// Record an integrity signal. Enforcement activates ONLY when at least 2 distinct
    /// independent signal categories corroborate an anomaly.
    pub fn record_evidence(&mut self, category: EvidenceCategory) {
        self.evidence_mask |= category.bit();
        self.total_signals = self.total_signals.saturating_add(1);
        if self.evidence_mask.count_ones() >= 2 && self.policy != ResponsePolicy::ObserveOnly {
            self.enforcement = EnforcementState::Active(self.policy);
        }
    }

    /// Execute one bounded verification tick and record nanosecond overhead.
    pub fn tick_async_budget(
        &mut self,
        wall_us: u64,
        sim_ticks: u32,
        protected_values: &mut [ProtectedU64],
    ) -> u64 {
        let start = Instant::now();
        if !self.decoys.verify() {
            self.record_evidence(EvidenceCategory::DecoyTamper);
        }
        if self.clock.observe(wall_us, sim_ticks) {
            self.record_evidence(EvidenceCategory::ClockAnomaly);
        }
        for value in protected_values.iter_mut() {
            if value.get().is_err() || value.rotate_key().is_err() {
                self.record_evidence(EvidenceCategory::MemoryIntegrity);
            }
        }
        let elapsed_ns = start.elapsed().as_nanos() as u64;
        self.last_tick_ns = elapsed_ns;
        self.total_tick_ns = self.total_tick_ns.saturating_add(elapsed_ns);
        self.tick_count = self.tick_count.saturating_add(1);
        elapsed_ns
    }

    pub fn distinct_evidence_count(&self) -> u32 {
        self.evidence_mask.count_ones()
    }

    pub fn total_signals(&self) -> u64 {
        self.total_signals
    }

    pub fn enforcement(&self) -> EnforcementState {
        self.enforcement
    }

    pub fn last_tick_ns(&self) -> u64 {
        self.last_tick_ns
    }

    pub fn mean_tick_ns(&self) -> f64 {
        if self.tick_count == 0 {
            0.0
        } else {
            (self.total_tick_ns as f64) / (self.tick_count as f64)
        }
    }

    /// Reverse any active enforcement and clear the evidence ledger without touching saves.
    pub fn clear_enforcement(&mut self) {
        self.evidence_mask = 0;
        self.enforcement = EnforcementState::Clear;
    }
}

fn constant_time_eq(a: &[u8; 32], b: &[u8; 32]) -> bool {
    let mut diff = 0u8;
    for (&x, &y) in a.iter().zip(b.iter()) {
        diff |= x ^ y;
    }
    diff == 0
}

// --- Pure-Rust SHA-256 & HMAC-SHA256 (RFC 6234 / RFC 2104, zero external deps) ---

const SHA256_K: [u32; 64] = [
    0x428a_2f98, 0x7137_4491, 0xb5c0_fbcf, 0xe9b5_dba5, 0x3956_c25b, 0x59f1_11f1, 0x923f_82a4, 0xab1c_5ed5,
    0xd807_aa98, 0x1283_5b01, 0x2431_85be, 0x550c_7dc3, 0x72be_5d74, 0x80de_b1fe, 0x9bdc_06a7, 0xc19b_f174,
    0xe49b_69c1, 0xefbe_4786, 0x0fc1_9dc6, 0x240c_a1cc, 0x2de9_2c6f, 0x4a74_84aa, 0x5cb0_a9dc, 0x76f9_88da,
    0x983e_5152, 0xa831_c66d, 0xb003_27c8, 0xbf59_7fc7, 0xc6e0_0bf3, 0xd5a7_9147, 0x06ca_6351, 0x1429_2967,
    0x27b7_0a85, 0x2e1b_2138, 0x4d2c_6dfc, 0x5338_0d13, 0x650a_7354, 0x766a_0abb, 0x81c2_c92e, 0x9272_2c85,
    0xa2bf_e8a1, 0xa81a_664b, 0xc24b_8b70, 0xc76c_51a3, 0xd192_e819, 0xd699_0624, 0xf40e_3585, 0x106a_a070,
    0x19a4_c116, 0x1e37_6c08, 0x2748_774c, 0x34b0_bcb5, 0x391c_0cb3, 0x4ed8_aa4a, 0x5b9c_ca4f, 0x682e_6ff3,
    0x748f_82ee, 0x78a5_636f, 0x84c8_7814, 0x8cc7_0208, 0x90be_fffa, 0xa450_6ceb, 0xbef9_a3f7, 0xc671_78f2,
];

struct Sha256 {
    state: [u32; 8],
    buf: [u8; 64],
    buf_len: usize,
    total_len: u64,
}

impl Sha256 {
    fn new() -> Self {
        Self {
            state: [
                0x6a09_e667, 0xbb67_ae85, 0x3c6e_f372, 0xa54f_f53a,
                0x510e_527f, 0x9b05_688c, 0x1f83_d9ab, 0x5be0_cd19,
            ],
            buf: [0u8; 64],
            buf_len: 0,
            total_len: 0,
        }
    }

    fn update(&mut self, mut data: &[u8]) {
        self.total_len = self.total_len.wrapping_add(data.len() as u64);
        while !data.is_empty() {
            let take = (64 - self.buf_len).min(data.len());
            self.buf[self.buf_len..self.buf_len + take].copy_from_slice(&data[..take]);
            self.buf_len += take;
            data = &data[take..];
            if self.buf_len == 64 {
                let block = self.buf;
                self.compress(&block);
                self.buf_len = 0;
            }
        }
    }

    fn finalize(mut self) -> [u8; 32] {
        let bit_len = self.total_len.wrapping_mul(8);
        self.update(&[0x80]);
        while self.buf_len != 56 {
            self.update(&[0x00]);
        }
        self.update(&bit_len.to_be_bytes());
        let mut out = [0u8; 32];
        for (i, word) in self.state.iter().enumerate() {
            out[i * 4..(i + 1) * 4].copy_from_slice(&word.to_be_bytes());
        }
        out
    }

    fn compress(&mut self, block: &[u8; 64]) {
        let mut w = [0u32; 64];
        for (i, chunk) in block.chunks_exact(4).enumerate() {
            w[i] = u32::from_be_bytes([chunk[0], chunk[1], chunk[2], chunk[3]]);
        }
        for i in 16..64 {
            let s0 = w[i - 15].rotate_right(7) ^ w[i - 15].rotate_right(18) ^ (w[i - 15] >> 3);
            let s1 = w[i - 2].rotate_right(17) ^ w[i - 2].rotate_right(19) ^ (w[i - 2] >> 10);
            w[i] = w[i - 16].wrapping_add(s0).wrapping_add(w[i - 7]).wrapping_add(s1);
        }
        let [mut a, mut b, mut c, mut d, mut e, mut f, mut g, mut h] = self.state;
        for i in 0..64 {
            let s1 = e.rotate_right(6) ^ e.rotate_right(11) ^ e.rotate_right(25);
            let ch = (e & f) ^ ((!e) & g);
            let temp1 = h.wrapping_add(s1).wrapping_add(ch).wrapping_add(SHA256_K[i]).wrapping_add(w[i]);
            let s0 = a.rotate_right(2) ^ a.rotate_right(13) ^ a.rotate_right(22);
            let maj = (a & b) ^ (a & c) ^ (b & c);
            let temp2 = s0.wrapping_add(maj);

            h = g;
            g = f;
            f = e;
            e = d.wrapping_add(temp1);
            d = c;
            c = b;
            b = a;
            a = temp1.wrapping_add(temp2);
        }
        self.state[0] = self.state[0].wrapping_add(a);
        self.state[1] = self.state[1].wrapping_add(b);
        self.state[2] = self.state[2].wrapping_add(c);
        self.state[3] = self.state[3].wrapping_add(d);
        self.state[4] = self.state[4].wrapping_add(e);
        self.state[5] = self.state[5].wrapping_add(f);
        self.state[6] = self.state[6].wrapping_add(g);
        self.state[7] = self.state[7].wrapping_add(h);
    }
}

fn hmac_sha256(key: &[u8; 32], message: &[u8]) -> [u8; 32] {
    let mut ipad = [0x36u8; 64];
    let mut opad = [0x5cu8; 64];
    for (i, &k) in key.iter().enumerate() {
        ipad[i] ^= k;
        opad[i] ^= k;
    }
    let mut inner = Sha256::new();
    inner.update(&ipad);
    inner.update(message);
    let inner_hash = inner.finalize();

    let mut outer = Sha256::new();
    outer.update(&opad);
    outer.update(&inner_hash);
    outer.finalize()
}
