//! Executor-neutral WorldForge preparation. Worker threads, publication and
//! edit reconciliation are host responsibilities; no thread or disk I/O here.
//! This planner only prepares the frozen GENESIS v1 base cell plane.
use std::sync::atomic::{AtomicU64, Ordering};

use super::{Profile, WorldKey};
use crate::chunk::{Chunk, Viewport, CHUNK_SIDE, MAX_CANDIDATES, MAX_RESIDENT, MAX_RING};
use crate::genesis::{Cell, AREA};

static NEXT_SCHEDULER: AtomicU64 = AtomicU64::new(1);

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Error {
    InvalidCaps,
    InvalidTarget,
    CandidateLimit,
    InvalidResidency,
    SequenceExhausted,
    NoTarget,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Priority {
    Visible,
    Prefetch,
}

/// Opaque, scheduler-local dispatch receipt. Reissuing a chunk produces a
/// distinct receipt, including after a viewport returns to the same position.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Job {
    owner: u64,
    epoch: u64,
    issue: u64,
    world: WorldKey,
    profile: Profile,
    chunk: Chunk,
    priority: Priority,
}

impl Job {
    pub fn world(self) -> WorldKey {
        self.world
    }

    pub fn profile(self) -> Profile {
        self.profile
    }

    pub fn chunk(self) -> Chunk {
        self.chunk
    }

    pub fn priority(self) -> Priority {
        self.priority
    }

    /// Can be run outside the scheduler owner, including on a worker.
    /// No edits are applied here: overlay the current edits at publication.
    pub fn prepare(self) -> Option<PreparedChunk> {
        let cells = Box::new(match self.profile.terrain(self.world) {
            Some(terrain) => terrain.generate(self.chunk),
            None => self.world.base().generate(self.chunk),
        }?);
        Some(PreparedChunk { job: self, cells })
    }
}

pub struct PreparedChunk {
    job: Job,
    cells: Box<[Cell; AREA]>,
}

impl PreparedChunk {
    pub fn job(&self) -> Job {
        self.job
    }

    pub fn into_cells(self) -> Box<[Cell; AREA]> {
        self.cells
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum CompletionError {
    Stale,
    ForeignOrDuplicate,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
struct Target {
    world: WorldKey,
    profile: Profile,
    view: Viewport,
}

pub struct Scheduler {
    owner: u64,
    epoch: u64,
    issue: u64,
    prefetch_rings: u8,
    max_in_flight: usize,
    target: Option<Target>,
    wanted: Vec<(Chunk, Priority)>,
    in_flight: Vec<Job>,
}

impl Scheduler {
    pub fn new(prefetch_rings: u8, max_in_flight: usize) -> Result<Self, Error> {
        if prefetch_rings > MAX_RING || !(1..=MAX_RESIDENT).contains(&max_in_flight) {
            return Err(Error::InvalidCaps);
        }
        let mut candidate = NEXT_SCHEDULER.load(Ordering::Relaxed);
        let owner = loop {
            let next = candidate.checked_add(1).ok_or(Error::SequenceExhausted)?;
            match NEXT_SCHEDULER.compare_exchange_weak(
                candidate, next, Ordering::Relaxed, Ordering::Relaxed,
            ) {
                Ok(owner) => break owner,
                Err(observed) => candidate = observed,
            }
        };
        Ok(Self {
            owner,
            epoch: 0,
            issue: 0,
            prefetch_rings,
            max_in_flight,
            target: None,
            wanted: Vec::new(),
            in_flight: Vec::with_capacity(max_in_flight),
        })
    }

    /// Changes generation only for a different valid world or chunk rectangle.
    /// Sub-chunk movement retains useful work. Old jobs remain
    /// charged until acknowledged, so repeated pan/world switches cannot grow
    /// the physical work backlog. Invalid targets leave current work intact.
    pub fn retarget(&mut self, world: WorldKey, view: Viewport) -> Result<(), Error> {
        self.retarget_with_profile(world, Profile::Classic, view)
    }

    pub fn retarget_with_profile(
        &mut self, world: WorldKey, profile: Profile, view: Viewport,
    ) -> Result<(), Error> {
        let target = Target { world, profile, view };
        if self.target == Some(target) {
            return Ok(());
        }
        let base = world.base();
        if world.id == [0; 16]
            || !base.contains(view.left, view.top)
            || !base.contains(view.right, view.bottom)
            || view.left > view.right
            || view.top > view.bottom
        {
            return Err(Error::InvalidTarget);
        }

        let min = Chunk::from_world(view.left, view.top);
        let max = Chunk::from_world(view.right, view.bottom);
        if self.target.is_some_and(|old| {
            old.world == world && old.profile == profile
                && Chunk::from_world(old.view.left, old.view.top) == min
                && Chunk::from_world(old.view.right, old.view.bottom) == max
        }) {
            self.target = Some(target);
            return Ok(());
        }
        let (w, h) = world.size.dimensions();
        let world_min = Chunk::from_world(-w / 2, 0);
        let world_max = Chunk::from_world(w / 2 - 1, h - 1);
        let ring = i32::from(self.prefetch_rings);
        let left = (min.x - ring).max(world_min.x);
        let top = (min.y - ring).max(world_min.y);
        let right = (max.x + ring).min(world_max.x);
        let bottom = (max.y + ring).min(world_max.y);
        let count = i64::from(right - left + 1) * i64::from(bottom - top + 1);
        if count > MAX_CANDIDATES as i64 {
            return Err(Error::CandidateLimit);
        }

        let epoch = self.epoch.checked_add(1).ok_or(Error::SequenceExhausted)?;
        let mut wanted = Vec::with_capacity(count as usize);
        let priority = |k: Chunk| {
            let dx = (min.x - k.x).max(k.x - max.x).max(0);
            let dy = (min.y - k.y).max(k.y - max.y).max(0);
            let dist = (2 * k.x - min.x - max.x).abs() + (2 * k.y - min.y - max.y).abs();
            (dx.max(dy), dist, k.y, k.x)
        };
        for y in top..=bottom {
            for x in left..=right {
                let chunk = Chunk { x, y };
                let p = if priority(chunk).0 == 0 {
                    Priority::Visible
                } else {
                    Priority::Prefetch
                };
                wanted.push((chunk, p));
            }
        }
        wanted.sort_unstable_by_key(|&(chunk, _)| priority(chunk));
        self.epoch = epoch;
        self.wanted = wanted;
        self.target = Some(target);
        Ok(())
    }

    /// All not-yet-acknowledged work, including stale jobs still on workers.
    pub fn in_flight(&self) -> usize {
        self.in_flight.len()
    }

    /// Dispatch up to the caller's per-call budget and available flight slots.
    /// `resident` belongs to the current target world and must include any
    /// accepted results the caller wants excluded from redispatch.
    /// Resident admission/eviction remains a separate host policy.
    pub fn dispatch(&mut self, budget: usize, resident: &[Chunk]) -> Result<Vec<Job>, Error> {
        let target = self.target.ok_or(Error::NoTarget)?;
        let base = target.world.base();
        if resident.len() > MAX_RESIDENT
            || resident.iter().enumerate().any(|(i, chunk)| {
                match (chunk.x.checked_mul(CHUNK_SIDE), chunk.y.checked_mul(CHUNK_SIDE)) {
                    (Some(x), Some(y)) => !base.contains(x, y) || resident[..i].contains(chunk),
                    _ => true,
                }
            })
        {
            return Err(Error::InvalidResidency);
        }

        let slots = budget.min(self.max_in_flight - self.in_flight.len());
        let mut next = Vec::with_capacity(slots);
        for &(chunk, priority) in self.wanted.iter().filter(|(chunk, _)| {
            !resident.contains(chunk)
                && !self.in_flight.iter().any(|job| job.epoch == self.epoch && job.chunk == *chunk)
        }).take(slots) {
            let issue = self.issue.checked_add(next.len() as u64 + 1)
                .ok_or(Error::SequenceExhausted)?;
            next.push(Job {
                owner: self.owner,
                epoch: self.epoch,
                issue,
                world: target.world,
                profile: target.profile,
                chunk,
                priority,
            });
        }
        if let Some(job) = next.last() {
            self.issue = job.issue;
        }
        self.in_flight.extend_from_slice(&next);
        Ok(next)
    }

    /// Use before launching queued work. A false result means the job is
    /// obsolete, foreign, or already acknowledged. An executor still must
    /// acknowledge cancellation to release an occupied slot.
    pub fn is_current(&self, job: Job) -> bool {
        job.epoch == self.epoch && self.in_flight.contains(&job)
    }

    fn acknowledge(&mut self, job: Job) -> Result<(), CompletionError> {
        let index = self
            .in_flight
            .iter()
            .position(|candidate| *candidate == job)
            .ok_or(CompletionError::ForeignOrDuplicate)?;
        self.in_flight.swap_remove(index);
        if job.epoch != self.epoch {
            return Err(CompletionError::Stale);
        }
        Ok(())
    }

    /// Validate and take prepared worlds on the owning thread before publishing.
    /// Stale, duplicate and cross-scheduler results are never returned to the host.
    pub fn finish(&mut self, chunk: PreparedChunk) -> Result<PreparedChunk, CompletionError> {
        self.acknowledge(chunk.job)?;
        Ok(chunk)
    }

    /// Release a failed/cancelled job only after the executor acknowledges that
    /// its slot is no longer in use. Stale acknowledgements also free capacity.
    pub fn abandon(&mut self, job: Job) -> Result<(), CompletionError> {
        self.acknowledge(job)
    }
}
