//! Fixed-size render-only chunk admission state. This cache stores metadata
//! about complete presentation chunks, never tiles from a save or mutable world.

use crate::chunk::{self, Budget, Chunk, Plan, PlanError, Viewport, CHUNK_SIDE, MAX_RESIDENT};
use crate::frame::Material;

const CHUNK_CELLS: u16 = (CHUNK_SIDE * CHUNK_SIDE) as u16;
const MATERIAL_HASH_OFFSET: u64 = 0xcbf29ce484222325;
const MATERIAL_HASH_PRIME: u64 = 0x100000001b3;

/// Summary of one complete row-major presentation chunk.
/// `Cache::apply_materials` derives it from resolved Material values using
/// stable FNV-1a; the fingerprint is an identity hint, not proof of integrity.
/// The lower-level `Cache::apply` accepts caller-provided summaries directly.
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct RenderChunk {
    pub key: Chunk,
    pub material_fingerprint: u64,
    pub drawable: u16,
    pub emissive: u16,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum CacheError {
    InvalidCapacity,
    InvalidGeneration,
    EpochExhausted,
    Planner(PlanError),
    StaleAdmission,
    InvalidInvalidationSet,
    InvalidPayload,
}

#[derive(Debug, Eq, PartialEq)]
pub struct Admission {
    resident_limit: usize,
    revision: u64,
    generation: u64,
    snapshot: [Option<RenderChunk>; MAX_RESIDENT],
    plan: Plan,
}

impl Admission {
    pub fn loads(&self) -> &[Chunk] {
        self.plan.loads()
    }

    pub fn evictions(&self) -> &[Chunk] {
        self.plan.evictions()
    }

    /// All submitted payloads must come from exactly this presentation generation.
    pub fn generation(&self) -> u64 {
        self.generation
    }
}

pub struct Cache {
    resident_limit: usize,
    generation: u64,
    revision: u64,
    slots: [Option<RenderChunk>; MAX_RESIDENT],
}

impl Cache {
    pub fn new(resident_limit: usize, generation: u64) -> Result<Self, CacheError> {
        if !(1..=MAX_RESIDENT).contains(&resident_limit) {
            return Err(CacheError::InvalidCapacity);
        }
        Ok(Self {
            resident_limit,
            generation,
            revision: 0,
            slots: [None; MAX_RESIDENT],
        })
    }

    pub fn get(&self, key: Chunk) -> Option<RenderChunk> {
        self.slots[..self.resident_limit]
            .iter()
            .flatten()
            .find(|entry| entry.key == key)
            .copied()
    }

    /// Admit complete row-major material chunks without trusting caller-built
    /// fingerprints or counts. Each slice must contain exactly 32×32 resolved
    /// `Material` values; summaries are built in bounded stack storage before
    /// the cache changes. Partial viewport spans are deliberately rejected.
    pub fn apply_materials(
        &mut self,
        admission: &Admission,
        payload_generation: u64,
        payloads: &[(Chunk, &[Material])],
    ) -> Result<(), CacheError> {
        self.validate_admission(admission, payload_generation)?;
        if admission.loads().len() != payloads.len() {
            return Err(CacheError::InvalidPayload);
        }

        let mut summaries = [RenderChunk::default(); MAX_RESIDENT];
        for (index, (key, materials)) in payloads.iter().enumerate() {
            if admission.loads()[index] != *key || materials.len() != usize::from(CHUNK_CELLS) {
                return Err(CacheError::InvalidPayload);
            }
            let mut summary = RenderChunk {
                key: *key,
                material_fingerprint: MATERIAL_HASH_OFFSET,
                drawable: 0,
                emissive: 0,
            };
            for &material in *materials {
                summary.material_fingerprint = (summary.material_fingerprint
                    ^ u64::from(material as u8))
                .wrapping_mul(MATERIAL_HASH_PRIME);
                summary.drawable += u16::from(material != Material::Air);
                summary.emissive += u16::from(material.is_emissive());
            }
            summaries[index] = summary;
        }
        self.apply(admission, payload_generation, &summaries[..payloads.len()])
    }

    pub fn plan(
        &self,
        view: Viewport,
        prefetch_rings: u8,
        max_loads: usize,
        max_evictions: usize,
    ) -> Result<Admission, CacheError> {
        let mut keys = [Chunk::default(); MAX_RESIDENT];
        let mut n = 0;
        for slot in self.slots[..self.resident_limit].iter().flatten() {
            keys[n] = slot.key;
            n += 1;
        }
        let plan = chunk::plan(
            view,
            &keys[..n],
            Budget {
                prefetch_rings,
                resident_limit: self.resident_limit,
                max_loads,
                max_evictions,
            },
        )
        .map_err(CacheError::Planner)?;
        Ok(Admission {
            resident_limit: self.resident_limit,
            revision: self.revision,
            generation: self.generation,
            snapshot: self.slots,
            plan,
        })
    }

    /// Apply the complete result in load order or leave the previous cache intact.
    /// The caller passes the generation actually used to prepare the payloads.
    pub fn apply(
        &mut self,
        admission: &Admission,
        payload_generation: u64,
        payloads: &[RenderChunk],
    ) -> Result<(), CacheError> {
        self.validate_admission(admission, payload_generation)?;
        if admission.loads().len() != payloads.len()
            || admission.loads().iter().zip(payloads).any(|(key, p)| {
                *key != p.key || p.drawable > CHUNK_CELLS || p.emissive > p.drawable
            })
        {
            return Err(CacheError::InvalidPayload);
        }
        if payloads.is_empty() {
            return Ok(());
        }
        let revision = self
            .revision
            .checked_add(1)
            .ok_or(CacheError::EpochExhausted)?;
        let mut next = self.slots;
        for victim in admission.evictions() {
            let slot = next[..self.resident_limit]
                .iter_mut()
                .find(|slot| slot.is_some_and(|entry| entry.key == *victim))
                .ok_or(CacheError::StaleAdmission)?;
            *slot = None;
        }
        for &payload in payloads {
            let slot = next[..self.resident_limit]
                .iter_mut()
                .find(|slot| slot.is_none())
                .ok_or(CacheError::InvalidPayload)?;
            *slot = Some(payload);
        }
        self.slots = next;
        self.revision = revision;
        Ok(())
    }

    fn validate_admission(
        &self,
        admission: &Admission,
        payload_generation: u64,
    ) -> Result<(), CacheError> {
        if admission.resident_limit != self.resident_limit
            || admission.generation != self.generation
            || payload_generation != self.generation
            || admission.revision != self.revision
            || admission.snapshot != self.slots
        {
            return Err(CacheError::StaleAdmission);
        }
        Ok(())
    }

    /// Advance the world-supplied presentation generation and discard every
    /// cached chunk. Unknown changed regions cannot leave stale render data.
    /// This deliberately conservative operation requires strictly increasing
    /// generations and never touches authoritative simulation or save state.
    pub fn invalidate(&mut self, generation: u64) -> Result<(), CacheError> {
        if generation <= self.generation {
            return Err(CacheError::InvalidGeneration);
        }
        self.slots.fill(None);
        self.generation = generation;
        self.revision = 0;
        Ok(())
    }

    /// Advance the presentation generation and discard only listed resident
    /// chunks. `changed` must be the complete set of chunks whose resolved
    /// render materials could change, including neighbor/light dependencies.
    /// If that set is unknown or incomplete, use [`Self::invalidate`] instead.
    /// The list must be unique, addressable, and no larger than the resident cap.
    pub fn invalidate_chunks(
        &mut self,
        generation: u64,
        changed: &[Chunk],
    ) -> Result<(), CacheError> {
        if generation <= self.generation {
            return Err(CacheError::InvalidGeneration);
        }
        if changed.len() > MAX_RESIDENT
            || changed
                .iter()
                .enumerate()
                .any(|(index, key)| !key.is_addressable() || changed[..index].contains(key))
        {
            return Err(CacheError::InvalidInvalidationSet);
        }

        let mut next = self.slots;
        for slot in &mut next[..self.resident_limit] {
            if slot.is_some_and(|entry| changed.contains(&entry.key)) {
                *slot = None;
            }
        }
        self.slots = next;
        self.generation = generation;
        self.revision = 0;
        Ok(())
    }
}
