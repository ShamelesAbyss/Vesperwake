//! Explicit byte- and count-based memory contract for the Horizon runtime.
//!
//! Every category is reserved prior to dispatch or decode and released via RAII
//! permits on all exit paths. Process RSS is tracked separately and labeled as
//! an OS measurement rather than logical engine accounting.

use crate::error::{HorizonError, Result};
use std::sync::{Arc, Mutex};

/// Allocation categories tracked by the runtime's memory contract.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
pub enum BudgetCategory {
    ResidentTerrain,
    ActiveEditPages,
    DirtyData,
    InFlightPayloads,
    ReadyResults,
    DecodeScratch,
    PinnedSnapshots,
    CacheMetadata,
    CheckpointBuffers,
    RenderStaging,
}

impl BudgetCategory {
    pub fn name(self) -> &'static str {
        match self {
            Self::ResidentTerrain => "resident_terrain",
            Self::ActiveEditPages => "active_edit_pages",
            Self::DirtyData => "dirty_data",
            Self::InFlightPayloads => "in_flight_payloads",
            Self::ReadyResults => "ready_results",
            Self::DecodeScratch => "decode_scratch",
            Self::PinnedSnapshots => "pinned_snapshots",
            Self::CacheMetadata => "cache_metadata",
            Self::CheckpointBuffers => "checkpoint_buffers",
            Self::RenderStaging => "render_staging",
        }
    }
}

/// Configured hard ceilings for engine-controlled memory.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct MemoryBudget {
    /// Total ceiling across all categories combined.
    pub total_bytes: usize,
    /// Maximum resident render chunks (`32 x 32` cells each).
    pub max_resident_chunks: usize,
    /// Maximum resident decoded edit pages (`256 x 256` overlays).
    pub max_edit_pages: usize,
    /// Maximum dirty overlay bytes retained before checkpoint pressure.
    pub max_dirty_bytes: usize,
    /// Maximum concurrent pinned viewport leases.
    pub max_leases: usize,
    /// Maximum in-flight worker payload bytes.
    pub max_in_flight_bytes: usize,
    /// Maximum ready-but-unconsumed completion bytes.
    pub max_ready_bytes: usize,
}

impl MemoryBudget {
    /// Minimum bytes required to hold a single chunk and minimal decode scratch.
    pub const HARD_FLOOR_BYTES: usize = 512 * 1024;

    /// Tight profile suited for low-memory experiments (16 MiB controlled).
    pub fn constrained_16m() -> Self {
        Self {
            total_bytes: 16 * 1024 * 1024,
            max_resident_chunks: 128,
            max_edit_pages: 32,
            max_dirty_bytes: 4 * 1024 * 1024,
            max_leases: 4,
            max_in_flight_bytes: 2 * 1024 * 1024,
            max_ready_bytes: 2 * 1024 * 1024,
        }
    }

    /// Everyday mobile target (32 MiB controlled).
    pub fn mobile_32m() -> Self {
        Self {
            total_bytes: 32 * 1024 * 1024,
            max_resident_chunks: 256,
            max_edit_pages: 64,
            max_dirty_bytes: 8 * 1024 * 1024,
            max_leases: 8,
            max_in_flight_bytes: 4 * 1024 * 1024,
            max_ready_bytes: 4 * 1024 * 1024,
        }
    }

    /// Generous desktop profile (64 MiB controlled).
    pub fn desktop_64m() -> Self {
        Self {
            total_bytes: 64 * 1024 * 1024,
            max_resident_chunks: 512,
            max_edit_pages: 128,
            max_dirty_bytes: 16 * 1024 * 1024,
            max_leases: 16,
            max_in_flight_bytes: 8 * 1024 * 1024,
            max_ready_bytes: 8 * 1024 * 1024,
        }
    }

    /// Validate that the budget meets structural minimums.
    pub fn validate(&self) -> Result<()> {
        if self.total_bytes < Self::HARD_FLOOR_BYTES {
            return Err(HorizonError::BudgetExceeded {
                category: "total_bytes",
                required: self.total_bytes,
                limit: Self::HARD_FLOOR_BYTES,
                suggested_min: Self::HARD_FLOOR_BYTES,
            });
        }
        if self.max_resident_chunks == 0 || self.max_edit_pages == 0 || self.max_leases == 0 {
            return Err(HorizonError::InvalidInput("budget counts must be nonzero"));
        }
        Ok(())
    }
}

/// Snapshot of logical accounting across all memory categories.
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct MemoryAccounting {
    pub resident_terrain: usize,
    pub active_edit_pages: usize,
    pub dirty_data: usize,
    pub in_flight_payloads: usize,
    pub ready_results: usize,
    pub decode_scratch: usize,
    pub pinned_snapshots: usize,
    pub cache_metadata: usize,
    pub checkpoint_buffers: usize,
    pub render_staging: usize,
    pub peak_total: usize,
    pub total_limit: usize,
    pub rejected_requests: u64,
}

impl MemoryAccounting {
    pub fn total_live(&self) -> usize {
        self.resident_terrain
            .saturating_add(self.active_edit_pages)
            .saturating_add(self.dirty_data)
            .saturating_add(self.in_flight_payloads)
            .saturating_add(self.ready_results)
            .saturating_add(self.decode_scratch)
            .saturating_add(self.pinned_snapshots)
            .saturating_add(self.cache_metadata)
            .saturating_add(self.checkpoint_buffers)
            .saturating_add(self.render_staging)
    }

    fn slot_mut(&mut self, cat: BudgetCategory) -> &mut usize {
        match cat {
            BudgetCategory::ResidentTerrain => &mut self.resident_terrain,
            BudgetCategory::ActiveEditPages => &mut self.active_edit_pages,
            BudgetCategory::DirtyData => &mut self.dirty_data,
            BudgetCategory::InFlightPayloads => &mut self.in_flight_payloads,
            BudgetCategory::ReadyResults => &mut self.ready_results,
            BudgetCategory::DecodeScratch => &mut self.decode_scratch,
            BudgetCategory::PinnedSnapshots => &mut self.pinned_snapshots,
            BudgetCategory::CacheMetadata => &mut self.cache_metadata,
            BudgetCategory::CheckpointBuffers => &mut self.checkpoint_buffers,
            BudgetCategory::RenderStaging => &mut self.render_staging,
        }
    }
}

struct LedgerInner {
    budget: MemoryBudget,
    accounting: MemoryAccounting,
}

/// Thread-safe shared memory ledger issuing RAII reservation permits.
#[derive(Clone)]
pub struct BudgetLedger {
    inner: Arc<Mutex<LedgerInner>>,
}

impl BudgetLedger {
    pub fn new(budget: MemoryBudget) -> Result<Self> {
        budget.validate()?;
        let accounting = MemoryAccounting {
            total_limit: budget.total_bytes,
            ..MemoryAccounting::default()
        };
        Ok(Self {
            inner: Arc::new(Mutex::new(LedgerInner { budget, accounting })),
        })
    }

    pub fn budget(&self) -> MemoryBudget {
        self.inner.lock().unwrap().budget
    }

    pub fn set_budget(&self, budget: MemoryBudget) -> Result<()> {
        budget.validate()?;
        let mut guard = self.inner.lock().unwrap();
        guard.budget = budget;
        guard.accounting.total_limit = budget.total_bytes;
        Ok(())
    }

    pub fn snapshot(&self) -> MemoryAccounting {
        self.inner.lock().unwrap().accounting
    }

    pub fn try_reserve(&self, category: BudgetCategory, bytes: usize) -> Result<BudgetPermit> {
        let mut guard = self.inner.lock().unwrap();
        let current = guard.accounting.total_live();
        let next = current.checked_add(bytes).ok_or_else(|| {
            guard.accounting.rejected_requests = guard.accounting.rejected_requests.saturating_add(1);
            HorizonError::BudgetExceeded {
                category: category.name(),
                required: bytes,
                limit: guard.budget.total_bytes,
                suggested_min: usize::MAX,
            }
        })?;
        let cat_limit = match category {
            BudgetCategory::InFlightPayloads => guard.budget.max_in_flight_bytes,
            BudgetCategory::ReadyResults => guard.budget.max_ready_bytes,
            BudgetCategory::DirtyData => guard.budget.max_dirty_bytes,
            _ => guard.budget.total_bytes,
        };
        let cat_live = *guard.accounting.slot_mut(category);
        let cat_next = cat_live.saturating_add(bytes);
        if next > guard.budget.total_bytes || cat_next > cat_limit {
            guard.accounting.rejected_requests = guard.accounting.rejected_requests.saturating_add(1);
            let suggested_min = next.max(MemoryBudget::HARD_FLOOR_BYTES);
            return Err(HorizonError::BudgetExceeded {
                category: category.name(),
                required: bytes,
                limit: guard.budget.total_bytes.min(cat_limit),
                suggested_min,
            });
        }
        *guard.accounting.slot_mut(category) = cat_next;
        if next > guard.accounting.peak_total {
            guard.accounting.peak_total = next;
        }
        Ok(BudgetPermit {
            ledger: Arc::clone(&self.inner),
            category,
            bytes,
        })
    }

    /// Manually record an accounting delta for owned internal structures.
    pub fn record_add(&self, category: BudgetCategory, bytes: usize) {
        let mut guard = self.inner.lock().unwrap();
        let slot = guard.accounting.slot_mut(category);
        *slot = slot.saturating_add(bytes);
        let total = guard.accounting.total_live();
        if total > guard.accounting.peak_total {
            guard.accounting.peak_total = total;
        }
    }

    pub fn record_sub(&self, category: BudgetCategory, bytes: usize) {
        let mut guard = self.inner.lock().unwrap();
        let slot = guard.accounting.slot_mut(category);
        *slot = slot.saturating_sub(bytes);
    }
}

/// RAII reservation released automatically on every exit path.
pub struct BudgetPermit {
    ledger: Arc<Mutex<LedgerInner>>,
    category: BudgetCategory,
    bytes: usize,
}

impl BudgetPermit {
    pub fn bytes(&self) -> usize {
        self.bytes
    }

    pub fn category(&self) -> BudgetCategory {
        self.category
    }

    /// Resize the reservation cleanly (for example, shrinking after decode).
    pub fn shrink_to(&mut self, new_bytes: usize) {
        if new_bytes >= self.bytes {
            return;
        }
        let delta = self.bytes - new_bytes;
        let mut guard = self.ledger.lock().unwrap();
        let slot = guard.accounting.slot_mut(self.category);
        *slot = slot.saturating_sub(delta);
        self.bytes = new_bytes;
    }
}

impl Drop for BudgetPermit {
    fn drop(&mut self) {
        if self.bytes > 0 {
            let mut guard = self.ledger.lock().unwrap();
            let slot = guard.accounting.slot_mut(self.category);
            *slot = slot.saturating_sub(self.bytes);
            self.bytes = 0;
        }
    }
}

/// Best-effort OS process resident set size in bytes (label as external estimate).
/// Returns `None` on platforms without a dependency-free reader.
pub fn read_process_rss_bytes() -> Option<u64> {
    #[cfg(target_os = "linux")]
    {
        let statm = std::fs::read_to_string("/proc/self/status").ok()?;
        for line in statm.lines() {
            if let Some(rest) = line.strip_prefix("VmRSS:") {
                let kb: u64 = rest.split_whitespace().next()?.parse().ok()?;
                return Some(kb * 1024);
            }
        }
        None
    }
    #[cfg(not(target_os = "linux"))]
    {
        None
    }
}
