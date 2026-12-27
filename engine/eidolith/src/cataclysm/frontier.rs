//! Synchronous propagation: read one immutable epoch including cardinal halos,
//! publish the next only after all admitted chunks finish. Never writes terrain.
use super::*;
// Upstream resident.rs is hash-pinned.
#[allow(clippy::unnecessary_map_or)]
mod resident;
pub use resident::{EpochProgress, FrontierError, ResidentFrontier};
use crate::{
    chunk::{Chunk, CHUNK_SIDE},
    genesis::AREA,
};
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Ward {
    None,
    Resonator,
    Firebreak,
}
#[derive(Clone, Copy, Debug)]
pub struct Ground {
    pub material: Matter,
    pub protected: bool,
    pub damp: bool,
    pub ward: Ward,
}
impl Ground {
    fn accepts(self, b: Blight) -> bool {
        if self.protected {
            return false;
        }
        match b {
            Blight::Nullbloom => {
                self.ward != Ward::Resonator
                    && matches!(
                        self.material,
                        Matter::Stone | Matter::Aetherstone | Matter::Obsidian
                    )
            }
            Blight::GildedRot => {
                self.ward != Ward::Firebreak
                    && matches!(self.material, Matter::Soil | Matter::Reef | Matter::Stone)
            }
            Blight::Convergence => false,
        }
    }
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Mutation {
    VoidOrchid,
    BlackPrism,
    AmberVine,
    LivingGeode,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Hostile {
    HollowHart,
    ChoirShade,
    Waxling,
    SporeMatron,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Exposure {
    Disorient(u8),
    Infect(u8),
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Manifestation {
    pub growth: Mutation,
    pub enemy: Hostile,
    pub exposure: Exposure,
    pub boss: Boss,
    pub awakened_site: bool,
    pub strength: u8,
}
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Field {
    id: Identity,
    kind: Blight,
    key: Chunk,
    epoch: u64,
    levels: [u8; AREA],
}
fn index(x: i32, y: i32) -> usize {
    (x.rem_euclid(CHUNK_SIDE) + CHUNK_SIDE * y.rem_euclid(CHUNK_SIDE)) as usize
}
impl Field {
    pub fn empty(h: &History, key: Chunk) -> Option<Self> {
        Self::in_territory(h, key, h.blight)
    }
    pub(crate) fn in_territory(h: &History, key: Chunk, kind: Blight) -> Option<Self> {
        if !h.blight.includes(kind)
            || !h.id.world.contains(
                key.x.checked_mul(CHUNK_SIDE)?,
                key.y.checked_mul(CHUNK_SIDE)?,
            )
        {
            return None;
        }
        Some(Self {
            id: h.id,
            kind,
            key,
            epoch: 0,
            levels: [0; AREA],
        })
    }
    /// Consume an unloaded field on admission at the owner's next tick barrier.
    /// Dormant growth is frozen. Never rewind or relabel a live halo.
    pub fn resume(mut self, epoch: u64) -> Option<Self> {
        if epoch < self.epoch {
            return None;
        }
        self.epoch = epoch;
        Some(self)
    }
    pub fn level(&self, x: i32, y: i32) -> Option<u8> {
        (Chunk::from_world(x, y) == self.key).then(|| self.levels[index(x, y)])
    }
    pub fn harvest(&mut self, x: i32, y: i32, g: Ground) -> Option<Blight> {
        if !g.accepts(self.kind) || self.level(x, y)? < 8 {
            return None;
        }
        self.levels[index(x, y)] = 0;
        Some(self.kind)
    }
    pub fn plant(&mut self, x: i32, y: i32, g: Ground) -> bool {
        if self.level(x, y) != Some(0)
            || !g.accepts(self.kind)
            || (self.kind == Blight::GildedRot && g.material == Matter::Stone)
        {
            return false;
        }
        self.levels[index(x, y)] = 1;
        true
    }
    /// Source strengths from adjacent chunks are ignored on stale or foreign epochs.
    pub fn compatible_level(&self, other: &Self, x: i32, y: i32) -> Option<u8> {
        if self.id != other.id || self.kind != other.kind || self.epoch != other.epoch {
            return None;
        }
        other.level(x, y)
    }
    pub fn advance(
        &self,
        h: &History,
        wind_east: bool,
        ground: impl Fn(i32, i32) -> Option<Ground>,
        halo: impl Fn(i32, i32) -> Option<u8>,
    ) -> Option<Self> {
        if self.id != h.id || !h.blight.includes(self.kind) {
            return None;
        }
        let evolved = h.age() == Age::Ascension;
        let mut out = self.clone();
        out.epoch = self.epoch.checked_add(1)?;
        for i in 0..AREA {
            let x = self.key.x * CHUNK_SIDE + i as i32 % CHUNK_SIDE;
            let y = self.key.y * CHUNK_SIDE + i as i32 / CHUNK_SIDE;
            let Some(g) = ground(x, y) else { continue };
            if g.protected {
                out.levels[i] = 0;
                continue;
            }
            if !g.accepts(self.kind) {
                out.levels[i] = 0;
                continue;
            }
            let prev = self.levels[i];
            if prev != 0 {
                out.levels[i] = prev.saturating_add(if evolved { 2 } else { 1 }).min(15);
                continue;
            }
            let mut chance = 0;
            for (dx, dy) in [(-1, 0), (1, 0), (0, -1), (0, 1)] {
                let (a, b) = (x + dx, y + dy);
                if !self.id.world.contains(a, b) {
                    continue;
                }
                let Some(src) = ground(a, b) else { continue };
                if !src.accepts(self.kind) {
                    continue;
                }
                let level = self.level(a, b).or_else(|| halo(a, b)).unwrap_or(0);
                if !(2..=15).contains(&level) {
                    continue;
                }
                chance += match self.kind {
                    // Crystals track mineral seams and prefer descending fractures.
                    Blight::Nullbloom => {
                        if dy == -1 {
                            36
                        } else if dx != 0 {
                            14
                        } else {
                            6
                        }
                    }
                    // Spores ride the wind. Dry stone needs Ascension to host a geode.
                    Blight::GildedRot => {
                        if g.material == Matter::Stone && !evolved {
                            0
                        } else {
                            (if dx == if wind_east { -1 } else { 1 } {
                                28
                            } else {
                                5
                            }) + if g.damp { 17 } else { 0 }
                        }
                    }
                    Blight::Convergence => return None,
                };
            }
            if chance > 0 {
                let mut z = (self.id.world.seed as u64)
                    ^ self.epoch.wrapping_mul(0x9e3779b97f4a7c15)
                    ^ (x as u32 as u64 | ((y as u32 as u64) << 32));
                z = (z ^ (z >> 30)).wrapping_mul(0xbf58476d1ce4e5b9);
                z = (z ^ (z >> 27)).wrapping_mul(0x94d049bb133111eb);
                if (z ^ (z >> 31)) % 100 < chance * if evolved { 2 } else { 1 } {
                    out.levels[i] = 1;
                }
            }
        }
        Some(out)
    }
    pub fn manifestation(
        &self,
        h: &History,
        x: i32,
        y: i32,
        g: Ground,
        site: bool,
    ) -> Option<Manifestation> {
        let s = self.level(x, y)?;
        if self.id != h.id || !h.blight.includes(self.kind) || !g.accepts(self.kind) || s == 0 {
            return None;
        }
        let evolved = h.age() == Age::Ascension;
        let (growth, enemy, exposure, boss) = match self.kind {
            Blight::Nullbloom => (
                if evolved {
                    Mutation::BlackPrism
                } else {
                    Mutation::VoidOrchid
                },
                if evolved {
                    Hostile::ChoirShade
                } else {
                    Hostile::HollowHart
                },
                Exposure::Disorient(s),
                Boss::HollowChoir,
            ),
            Blight::GildedRot => (
                if evolved {
                    Mutation::LivingGeode
                } else {
                    Mutation::AmberVine
                },
                if evolved {
                    Hostile::SporeMatron
                } else {
                    Hostile::Waxling
                },
                Exposure::Infect(s),
                Boss::HoneySaint,
            ),
            Blight::Convergence => return None,
        };
        Some(Manifestation {
            growth,
            enemy,
            exposure,
            boss,
            awakened_site: site && evolved && s >= 8,
            strength: s,
        })
    }
    /// Sparse records for the verified envelope. Save all changed chunks at the same epoch.
    pub fn encode(&self) -> Vec<u8> {
        let mut v = b"BLGT\x01".to_vec();
        v.extend(self.id.slot_id.to_le_bytes());
        v.extend(self.id.world.seed.to_le_bytes());
        v.extend([self.id.world.size as u8, self.kind as u8]);
        v.extend(self.key.x.to_le_bytes());
        v.extend(self.key.y.to_le_bytes());
        v.extend(self.epoch.to_le_bytes());
        v.extend((self.levels.iter().filter(|i| **i != 0).count() as u16).to_le_bytes());
        for (i, &s) in self.levels.iter().enumerate() {
            if s > 0 {
                v.extend((i as u16).to_le_bytes());
                v.push(s);
            }
        }
        v
    }
    pub fn decode(h: &History, key: Chunk, v: &[u8]) -> Option<Self> {
        let mut f = Self::empty(h, key)?;
        if v.get(..39)? != &f.encode()[..39] {
            return None;
        }
        f.epoch = u64::from_le_bytes(v.get(39..47)?.try_into().ok()?);
        let n = u16::from_le_bytes(v.get(47..49)?.try_into().ok()?) as usize;
        if n > AREA || v.len() != 49 + n * 3 {
            return None;
        }
        for record in v[49..].chunks_exact(3) {
            let i = u16::from_le_bytes([record[0], record[1]]) as usize;
            if !(1..=15).contains(&record[2]) {
                return None;
            }
            *f.levels.get_mut(i)? = record[2];
        }
        (f.encode() == v).then_some(f)
    }
}

impl Field {
    /// AURORA visual byte: intensity 0..15, bit 4 Rot, bit 5 Ascension.
    /// Unknown, unseen, protected and inactive positions stay transparent.
    pub fn visual(&self, h: &History, x: i32, y: i32, g: Ground, visible: bool) -> u8 {
        if !visible {
            return 0;
        }
        let Some(m) = self.manifestation(h, x, y, g, false) else {
            return 0;
        };
        m.strength
            | ((self.kind == Blight::GildedRot) as u8) << 4
            | ((h.age() == Age::Ascension) as u8) << 5
    }
}
