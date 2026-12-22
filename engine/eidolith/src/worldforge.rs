//! Versioned, opt-in procedural worlds. No VSPR, JNI, renderer or disk dependencies.
//! The host allocates a durable world ID independent of the seed and owns atomic I/O.
use crate::chunk::{Chunk, Viewport, CHUNK_SIDE};
use crate::genesis::{self, stream::Stream, Cell, Habitat, Matter, Size};

pub mod cosmogenesis;
pub mod discovery;
pub mod render_snapshot;
pub mod overdrive;
pub mod deep_country;
pub mod population;
pub mod region_store;
pub mod scheduling;
pub mod terrain;
pub mod world_plan;
pub mod watershed;

pub const GENERATOR_VERSION: u16 = 1;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(u16)]
pub enum Profile {
    Classic = GENERATOR_VERSION,
    Continental = 2,
    Cosmogenesis = 3,
}

impl Profile {
    fn terrain(self, key: WorldKey) -> Option<terrain::TerrainProfile> {
        match self {
            Self::Classic | Self::Cosmogenesis => None,
            Self::Continental => Some(terrain::TerrainProfile::new(key)),
        }
    }
}
const MAGIC: &[u8; 4] = b"EWFG";
const HEADER: usize = 4 + 2 + 16 + 8 + 1;
pub const MAX_EDITS: usize = 262_144;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct WorldKey {
    pub id: [u8; 16],
    pub seed: i64,
    pub size: Size,
}

impl WorldKey {
    pub fn choose(id: [u8; 16], size: Size, custom: Option<i64>, entropy: impl FnOnce() -> i64) -> Self {
        Self { id, size, seed: custom.unwrap_or_else(entropy) }
    }

    fn base(self) -> genesis::World {
        genesis::World { size: self.size, seed: self.seed }
    }

    fn header(self, profile: Profile) -> [u8; HEADER] {
        let mut bytes = [0; HEADER];
        bytes[..4].copy_from_slice(MAGIC);
        bytes[4..6].copy_from_slice(&(profile as u16).to_le_bytes());
        bytes[6..22].copy_from_slice(&self.id);
        bytes[22..30].copy_from_slice(&self.seed.to_le_bytes());
        bytes[30] = self.size as u8;
        bytes
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Deposit {
    RootAmber,
    PrismQuartz,
    BasaltIron,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Growth {
    ReedColony,
    FrostPine,
    GlowShelf,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Sample {
    pub cell: Cell,
    /// Never an atlas index. Host defines art, drops, sounds, and crafting.
    pub deposit: Option<Deposit>,
    pub growth: Option<Growth>,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum SaveError {
    ForeignFormat,
    UnsupportedGenerator,
    WrongWorld,
    InvalidBody,
}

pub struct WorldSession {
    key: WorldKey,
    profile: Profile,
    terrain: Option<terrain::TerrainProfile>,
    stream: Stream,
}

impl WorldSession {
    pub fn new(key: WorldKey, resident_cap: usize, edit_cap: usize) -> Option<Self> {
        Self::new_with_profile(key, resident_cap, edit_cap, Profile::Classic)
    }

    pub fn new_with_profile(
        key: WorldKey,
        resident_cap: usize,
        edit_cap: usize,
        profile: Profile,
    ) -> Option<Self> {
        if key.id == [0; 16] || edit_cap > MAX_EDITS {
            return None;
        }
        let terrain = profile.terrain(key);
        let stream = Stream::new(key.base(), resident_cap, edit_cap)?.with_terrain(terrain);
        Some(Self { key, profile, terrain, stream })
    }

    pub fn key(&self) -> WorldKey {
        self.key
    }

    pub fn surface(&self, x: i32) -> Option<i32> {
        match self.terrain {
            Some(terrain) => terrain.column(x).map(|column| column.surface_y),
            None => self.key.base().surface(x),
        }
    }

    pub fn advance(&mut self, view: Viewport, chunk_budget: usize) -> Option<bool> {
        self.stream.advance(view, chunk_budget)
    }

    pub fn resident_chunks(&self) -> usize {
        self.stream.resident()
    }

    pub fn resident_keys(&self) -> impl Iterator<Item = Chunk> + '_ {
        self.stream.resident_keys()
    }

    /// Load a finished worker result only after its ticket is accepted by the
    /// issuing scheduler. Reapply session edits at the point of publication.
    pub fn publish_prepared(
        &mut self,
        scheduler: &mut scheduling::Scheduler,
        prepared: scheduling::PreparedChunk,
    ) -> Result<bool, scheduling::CompletionError> {
        let ready = scheduler.finish(prepared)?;
        let job = ready.job();
        if job.world() != self.key || job.profile() != self.profile {
            return Ok(false);
        }
        Ok(self.stream.admit_prepared(job.chunk(), ready.into_cells()))
    }

    pub fn sample(&self, x: i32, y: i32) -> Option<Sample> {
        let cell = self.stream.get(x, y)?;
        let base = self.key.base();
        let depth = y - self.surface(x)?;
        // Shared continuous lattice; descriptor placement is independent of camera,
        // chunk order, edit order, and region load timing.
        let province = base.field(x, y, 224, 112, 200);
        let deposit = if cell.matter == Matter::Stone && depth >= 10 && province >= 80 {
            match cell.habitat {
                Habitat::Rootlands | Habitat::Sporewood
                    if base.field(x, y, 18, 10, 201) > 184 => Some(Deposit::RootAmber),
                Habitat::CrystalVault
                    if base.field(x, y, 27, 17, 202) > 166 => Some(Deposit::PrismQuartz),
                Habitat::BuriedAges | Habitat::AbyssalCrust
                    if base.field(x, y, 41, 12, 203) > 194 => Some(Deposit::BasaltIron),
                _ => None,
            }
        } else { None };
        let growth = {
            match (cell.habitat, cell.matter, depth) {
                (Habitat::Lanternfen, Matter::Soil, 0) if base.field(x, y, 14, 7, 211) > 153 => Some(Growth::ReedColony),
                (Habitat::Rimepeak, Matter::Ice, 0) | (Habitat::Cloudpine, Matter::Soil, 0) if base.field(x, y, 29, 5, 212) > 174 => Some(Growth::FrostPine),
                (Habitat::Sporewood, Matter::Stone, _) if y > 0
                    && base.field(x, y, 13, 7, 213) > 172
                    && self.stream.resolved_matter(x, y - 1)
                        .is_some_and(|above| above == Matter::Air) => Some(Growth::GlowShelf),
                _ => None,
            }
        };
        Some(Sample { cell, deposit, growth })
    }

    /// Call after the game validates reach, inventory, and permissions.
    pub fn edit(&mut self, x: i32, y: i32, value: Matter) -> Option<()> {
        self.stream.edit(x, y, value)
    }
    /// Project a ready viewport into the row-major byte plane used by current
    /// hosts. The caller owns the material table and ore-visibility policy.
    /// Never publishes a partial plane if a chunk is still loading.
    pub fn write_viewport(
        &self,
        view: Viewport,
        out: &mut [u8],
        mut material_id: impl FnMut(i32, i32, Sample) -> u8,
    ) -> Option<usize> {
        let world = self.key.base();
        if !world.contains(view.left, view.top)
            || !world.contains(view.right, view.bottom)
            || view.left > view.right
            || view.top > view.bottom
        {
            return None;
        }
        let cols = usize::try_from(view.right - view.left + 1).ok()?;
        let rows = usize::try_from(view.bottom - view.top + 1).ok()?;
        let count = cols.checked_mul(rows)?;
        if count > out.len() {
            return None;
        }
        let first = Chunk::from_world(view.left, view.top);
        let last = Chunk::from_world(view.right, view.bottom);
        for cy in first.y..=last.y {
            for cx in first.x..=last.x {
                self.stream.get(cx * CHUNK_SIDE, cy * CHUNK_SIDE)?;
            }
        }
        for (dst, (x, y)) in out[..count].iter_mut().zip(
            (view.top..=view.bottom)
                .flat_map(|y| (view.left..=view.right).map(move |x| (x, y))),
        ) {
            *dst = material_id(x, y, self.sample(x, y)?);
        }
        Some(count)
    }


    /// Body for the host's atomic save transaction, not an authentication format.
    pub fn snapshot(&self) -> Vec<u8> {
        let body = self.stream.snapshot();
        let mut bytes = Vec::with_capacity(HEADER + body.len());
        bytes.extend(self.key.header(self.profile));
        bytes.extend(body);
        bytes
    }

    /// Requires the expected ID, seed and size from the host's world catalog.
    /// Old saves must continue through the host's existing reader.
    pub fn reopen(key: WorldKey, resident_cap: usize, edit_cap: usize, bytes: &[u8]) -> Result<Self, SaveError> {
        Self::reopen_with_profile(key, resident_cap, edit_cap, Profile::Classic, bytes)
    }

    pub fn reopen_with_profile(
        key: WorldKey,
        resident_cap: usize,
        edit_cap: usize,
        profile: Profile,
        bytes: &[u8],
    ) -> Result<Self, SaveError> {
        if bytes.get(..4) != Some(MAGIC) {
            return Err(SaveError::ForeignFormat);
        }
        if bytes.get(4..6) != Some(&(profile as u16).to_le_bytes()) {
            return Err(SaveError::UnsupportedGenerator);
        }
        if bytes.get(..HEADER) != Some(&key.header(profile)) {
            return Err(SaveError::WrongWorld);
        }
        if key.id == [0; 16] || edit_cap > MAX_EDITS {
            return Err(SaveError::InvalidBody);
        }
        let terrain = profile.terrain(key);
        let stream = Stream::restore_with_terrain(
            key.base(), resident_cap, edit_cap, &bytes[HEADER..], terrain,
        ).ok_or(SaveError::InvalidBody)?;
        Ok(Self { key, profile, terrain, stream })
    }
}
