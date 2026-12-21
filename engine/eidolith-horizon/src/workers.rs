//! Bounded multi-worker chunk preparation pool with strict session receipts,
//! demand prioritization, coalescing, cancellation, and non-blocking shutdown.

use crate::error::{HorizonError, Result};
use eidolith::chunk::Chunk;
use eidolith::genesis::{Cell, AREA};
use eidolith::worldforge::{terrain::TerrainProfile, Profile, WorldKey};
use std::collections::{HashMap, VecDeque};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{mpsc, Arc, Condvar, Mutex};
use std::thread::{self, JoinHandle};

/// Priority demand class guaranteeing foreground and collision loads are never
/// starved by speculative prefetching.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash, Ord, PartialOrd)]
pub enum DemandClass {
    /// Mandatory immediate collision geometry.
    Collision = 0,
    /// Currently visible viewport tiles.
    Visible = 1,
    /// Motion-predicted leading-edge prefetch.
    Prefetch = 2,
    /// Distant optional background preparation.
    Background = 3,
}

/// Complete receipt identifying a dispatched chunk preparation job.
/// Includes `session_gen` so reopening the exact same durable world ID still
/// invalidates every delayed result from the prior session.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct JobReceipt {
    pub session_gen: u64,
    pub epoch: u64,
    pub issue: u64,
    pub world: WorldKey,
    pub profile: Profile,
    pub chunk: Chunk,
    pub demand: DemandClass,
}

/// Completed chunk payload returned from a worker.
pub struct PreparedResult {
    pub receipt: JobReceipt,
    pub cells: Option<Box<[Cell; AREA]>>,
    pub cancelled: bool,
    pub failed: bool,
}

/// Conservation ledger tracking every dispatched job through settlement.
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct WorkerLedger {
    pub queued: u64,
    pub running: u64,
    pub completed: u64,
    pub admitted: u64,
    pub discarded: u64,
    pub failed: u64,
    pub canceled: u64,
    pub coalesced: u64,
    pub reprioritized: u64,
    pub stale_rejected: u64,
}

struct QueuedJob {
    receipt: JobReceipt,
    cancel_flag: Arc<AtomicBool>,
}

struct SharedQueue {
    items: VecDeque<QueuedJob>,
    shutdown: bool,
    max_queue: usize,
    running: u64,
    canceled_in_queue: u64,
    dropped_keys: Vec<(u64, i32, i32)>,
}

/// Bounded worker pool supporting deterministic inline mode (`worker_count = 0`)
/// and real multi-worker execution (`1, 2, 4, ...`).
///
/// Shutdown never blocks on a full completion channel: workers check the
/// `shutdown` flag before sending and abandon into the ledger if the receiver
/// is full or dropped.
pub struct WorkerPool {
    worker_count: usize,
    shared: Arc<(Mutex<SharedQueue>, Condvar)>,
    result_rx: mpsc::Receiver<PreparedResult>,
    /// Retained clone used only in inline mode or dropped at shutdown.
    inline_tx: mpsc::SyncSender<PreparedResult>,
    handles: Vec<JoinHandle<()>>,
    /// Active cancel flags by `(session_gen, chunk_x, chunk_y)` for coalescing & reprioritization.
    active: HashMap<(u64, i32, i32), (JobReceipt, Arc<AtomicBool>)>,
    /// Latest completed queue capacity.
    max_completed: usize,
    pub ledger: WorkerLedger,
}

impl WorkerPool {
    pub fn new(worker_count: usize, max_queue: usize, max_completed: usize) -> Result<Self> {
        let max_queue = max_queue.max(1);
        let max_completed = max_completed.max(1);
        let (tx, rx) = mpsc::sync_channel(max_completed);
        let shared = Arc::new((
            Mutex::new(SharedQueue {
                items: VecDeque::new(),
                shutdown: false,
                max_queue,
                running: 0,
                canceled_in_queue: 0,
                dropped_keys: Vec::new(),
            }),
            Condvar::new(),
        ));

        let mut handles = Vec::with_capacity(worker_count);
        for idx in 0..worker_count {
            let shared_c = Arc::clone(&shared);
            let tx_c = tx.clone();
            let handle = thread::Builder::new()
                .name(format!("eidolith-horizon-w{idx}"))
                .spawn(move || worker_loop(shared_c, tx_c))
                .map_err(|e| HorizonError::Io {
                    op: "spawn worker",
                    kind: format!("{:?}", e.kind()),
                    detail: e.to_string(),
                })?;
            handles.push(handle);
        }

        Ok(Self {
            worker_count,
            shared,
            result_rx: rx,
            inline_tx: tx,
            handles,
            active: HashMap::new(),
            max_completed,
            ledger: WorkerLedger::default(),
        })
    }

    pub fn worker_count(&self) -> usize {
        self.worker_count
    }

    pub fn max_completed(&self) -> usize {
        self.max_completed
    }

    pub fn active_count(&self) -> usize {
        self.active.len()
    }

    pub fn queue_depth(&self) -> usize {
        self.shared.0.lock().unwrap().items.len()
    }

    pub fn running_count(&self) -> u64 {
        self.shared.0.lock().unwrap().running
    }

    /// Submit a job, coalescing duplicates for the same `(session_gen, chunk)`
    /// and upgrading priority in-place if the new demand is higher urgency.
    pub fn submit(&mut self, receipt: JobReceipt) -> Result<bool> {
        let key = (receipt.session_gen, receipt.chunk.x, receipt.chunk.y);
        if let Some((existing, _)) = self.active.get_mut(&key) {
            if receipt.demand < existing.demand {
                existing.demand = receipt.demand;
                existing.epoch = receipt.epoch;
                let (lock, _) = &*self.shared;
                let mut q = lock.lock().unwrap();
                if let Some(pos) = q
                    .items
                    .iter()
                    .position(|j| j.receipt.session_gen == receipt.session_gen && j.receipt.chunk == receipt.chunk)
                {
                    q.items[pos].receipt.demand = receipt.demand;
                    q.items[pos].receipt.epoch = receipt.epoch;
                    sort_queue(&mut q.items);
                }
                self.ledger.reprioritized = self.ledger.reprioritized.saturating_add(1);
            }
            self.ledger.coalesced = self.ledger.coalesced.saturating_add(1);
            return Ok(false);
        }

        let cancel_flag = Arc::new(AtomicBool::new(false));
        if self.worker_count == 0 {
            let res = run_job(receipt, &cancel_flag);
            if self.inline_tx.try_send(res).is_err() {
                self.ledger.discarded = self.ledger.discarded.saturating_add(1);
                return Ok(false);
            }
            self.active.insert(key, (receipt, cancel_flag));
            self.ledger.queued = self.ledger.queued.saturating_add(1);
            return Ok(true);
        }

        let (lock, cvar) = &*self.shared;
        let mut q = lock.lock().unwrap();
        if q.shutdown {
            return Err(HorizonError::Closed);
        }
        if q.items.len() >= q.max_queue {
            return Err(HorizonError::Backpressure("worker request queue is full"));
        }
        q.items.push_back(QueuedJob {
            receipt,
            cancel_flag: Arc::clone(&cancel_flag),
        });
        sort_queue(&mut q.items);
        self.active.insert(key, (receipt, cancel_flag));
        self.ledger.queued = self.ledger.queued.saturating_add(1);
        cvar.notify_one();
        Ok(true)
    }

    /// Cancel queued or in-progress jobs that do not match the given session/epoch.
    pub fn cancel_stale(&mut self, valid_session_gen: u64, min_epoch: u64) {
        let mut dropped = Vec::new();
        for (&k, (receipt, flag)) in &self.active {
            if receipt.session_gen != valid_session_gen || receipt.epoch < min_epoch {
                flag.store(true, Ordering::Release);
                dropped.push(k);
            }
        }
        if !dropped.is_empty() {
            let (lock, _) = &*self.shared;
            let mut q = lock.lock().unwrap();
            let mut removed_keys = Vec::new();
            q.items.retain(|j| {
                if j.receipt.session_gen != valid_session_gen || j.receipt.epoch < min_epoch {
                    j.cancel_flag.store(true, Ordering::Release);
                    removed_keys.push((j.receipt.session_gen, j.receipt.chunk.x, j.receipt.chunk.y));
                    false
                } else {
                    true
                }
            });
            let removed = removed_keys.len() as u64;
            q.canceled_in_queue = q.canceled_in_queue.saturating_add(removed);
            self.ledger.canceled = self.ledger.canceled.saturating_add(removed);
            for k in removed_keys {
                self.active.remove(&k);
            }
            // In-flight workers will finish, send their cancelled result, and drain_ready removes them.
        }
    }

    /// Drain all currently ready completions without blocking.
    pub fn drain_ready(&mut self, limit: usize) -> Vec<PreparedResult> {
        {
            let mut q = self.shared.0.lock().unwrap();
            for k in q.dropped_keys.drain(..) {
                self.active.remove(&k);
                self.ledger.discarded = self.ledger.discarded.saturating_add(1);
            }
        }
        let mut out = Vec::new();
        for _ in 0..limit {
            match self.result_rx.try_recv() {
                Ok(res) => {
                    let key = (res.receipt.session_gen, res.receipt.chunk.x, res.receipt.chunk.y);
                    self.active.remove(&key);
                    self.ledger.completed = self.ledger.completed.saturating_add(1);
                    if res.cancelled {
                        self.ledger.canceled = self.ledger.canceled.saturating_add(1);
                    } else if res.failed {
                        self.ledger.failed = self.ledger.failed.saturating_add(1);
                    }
                    out.push(res);
                }
                Err(mpsc::TryRecvError::Empty) | Err(mpsc::TryRecvError::Disconnected) => break,
            }
        }
        out
    }

    /// Gracefully stop all workers without deadlocking even if the completion
    /// channel is completely full.
    pub fn shutdown(&mut self) {
        {
            let (lock, cvar) = &*self.shared;
            let mut q = lock.lock().unwrap();
            q.shutdown = true;
            for j in q.items.drain(..) {
                j.cancel_flag.store(true, Ordering::Release);
                self.ledger.canceled = self.ledger.canceled.saturating_add(1);
            }
            cvar.notify_all();
        }
        for (_, flag) in self.active.values() {
            flag.store(true, Ordering::Release);
        }
        // Drain opportunistically before joining so workers are unblocked.
        let _ = self.drain_ready(self.max_completed * 4);
        for handle in self.handles.drain(..) {
            let _ = handle.join();
        }
        // Final non-blocking drain after join.
        let _ = self.drain_ready(self.max_completed * 4);
        self.active.clear();
    }
}

impl Drop for WorkerPool {
    fn drop(&mut self) {
        self.shutdown();
    }
}

fn sort_queue(items: &mut VecDeque<QueuedJob>) {
    let slice = items.make_contiguous();
    slice.sort_by_key(|j| (j.receipt.demand, j.receipt.issue));
}

fn run_job(receipt: JobReceipt, cancel_flag: &AtomicBool) -> PreparedResult {
    if cancel_flag.load(Ordering::Acquire) {
        return PreparedResult {
            receipt,
            cells: None,
            cancelled: true,
            failed: false,
        };
    }
    let generated = match receipt.profile {
        Profile::Classic => receipt.world.size.dimensions().0.checked_mul(1).and_then(|_| {
            eidolith::genesis::World {
                size: receipt.world.size,
                seed: receipt.world.seed,
            }
            .generate(receipt.chunk)
        }),
        Profile::Continental => TerrainProfile::new(receipt.world).generate(receipt.chunk),
    };
    if cancel_flag.load(Ordering::Acquire) {
        return PreparedResult {
            receipt,
            cells: None,
            cancelled: true,
            failed: false,
        };
    }
    match generated {
        Some(cells) => PreparedResult {
            receipt,
            cells: Some(Box::new(cells)),
            cancelled: false,
            failed: false,
        },
        None => PreparedResult {
            receipt,
            cells: None,
            cancelled: false,
            failed: true,
        },
    }
}

fn worker_loop(
    shared: Arc<(Mutex<SharedQueue>, Condvar)>,
    tx: mpsc::SyncSender<PreparedResult>,
) {
    loop {
        let job = {
            let (lock, cvar) = &*shared;
            let mut q = lock.lock().unwrap();
            loop {
                if q.shutdown {
                    return;
                }
                if let Some(j) = q.items.pop_front() {
                    q.running = q.running.saturating_add(1);
                    break j;
                }
                q = cvar.wait(q).unwrap();
            }
        };

        let result = run_job(job.receipt, &job.cancel_flag);
        let shutting_down = shared.0.lock().unwrap().shutdown;
        // Non-blocking send: if channel is full during shutdown or receiver dropped,
        // abandon safely instead of deadlocking the owner thread.
        if shutting_down {
            let mut q = shared.0.lock().unwrap();
            q.running = q.running.saturating_sub(1);
            return;
        }
        let dropped_key = (
            result.receipt.session_gen,
            result.receipt.chunk.x,
            result.receipt.chunk.y,
        );
        let send_failed = tx.try_send(result).is_err();
        {
            let mut q = shared.0.lock().unwrap();
            if send_failed {
                q.dropped_keys.push(dropped_key);
            }
            q.running = q.running.saturating_sub(1);
        }
    }
}
