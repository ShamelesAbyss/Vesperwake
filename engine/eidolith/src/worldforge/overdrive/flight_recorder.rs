//! Bounded Flight Recorder (WorldForge VII — Overdrive).
//! Keeps a ring buffer of recent frames and latches on severe stalls, missed
//! cadence bursts, emergency trims, swapchain loops, or failed checkpoints.
//! Zero personal data, zero dynamic allocation on steady-state pushes!

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum FlightTrigger {
    None,
    SevereStall,
    MissedCadenceBurst,
    EmergencyTrim,
    SwapchainLoop,
    FailedCheckpoint,
}

#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct FlightEvent {
    pub frame_id: u64,
    pub world_tag: u32,
    pub session_gen: u64,
    pub frame_us: u64,
    pub gpu_us: u64,
    pub bytes_uploaded: u64,
    pub draw_or_dispatch_count: u32,
    pub missing_tiles: u32,
    pub swapchain_recreations: u32,
}

pub struct FlightRecorder {
    ring: Vec<FlightEvent>,
    head: usize,
    count: usize,
    pub trigger: FlightTrigger,
    pub latched_snapshot: Vec<FlightEvent>,
    pub stall_threshold_us: u64,
}

impl FlightRecorder {
    pub fn new(capacity: usize, stall_threshold_us: u64) -> Self {
        Self {
            ring: vec![FlightEvent::default(); capacity.max(8)],
            head: 0,
            count: 0,
            trigger: FlightTrigger::None,
            latched_snapshot: Vec::new(),
            stall_threshold_us,
        }
    }

    /// Record one frame with zero heap allocation unless a trigger fires!
    pub fn record(&mut self, ev: FlightEvent) {
        self.ring[self.head] = ev;
        self.head = (self.head + 1) % self.ring.len();
        if self.count < self.ring.len() {
            self.count += 1;
        }
        if self.trigger == FlightTrigger::None && ev.frame_us > self.stall_threshold_us {
            self.latch(FlightTrigger::SevereStall);
        }
    }

    pub fn latch(&mut self, reason: FlightTrigger) {
        if self.trigger != FlightTrigger::None {
            return;
        }
        self.trigger = reason;
        self.latched_snapshot.clear();
        self.latched_snapshot.reserve(self.count);
        let start = if self.count < self.ring.len() { 0 } else { self.head };
        for i in 0..self.count {
            let idx = (start + i) % self.ring.len();
            self.latched_snapshot.push(self.ring[idx]);
        }
    }

    pub fn reset(&mut self) {
        self.head = 0;
        self.count = 0;
        self.trigger = FlightTrigger::None;
        self.latched_snapshot.clear();
    }
}
