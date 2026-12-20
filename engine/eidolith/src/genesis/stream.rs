//! Caller-owned STRATA residency. Only canonical differences survive eviction.
use super::*;
use crate::chunk::{plan, Budget, Viewport, MAX_RESIDENT};
use std::collections::BTreeMap;
use crate::worldforge::terrain::TerrainProfile;

type Key = (i32, i32);
type Delta = BTreeMap<(i32, i32, u16), Matter>;
fn address(x: i32, y: i32) -> (i32, i32, u16) {
    let k = Chunk::from_world(x, y);
    (
        k.x,
        k.y,
        (y.rem_euclid(CHUNK_SIDE) * CHUNK_SIDE + x.rem_euclid(CHUNK_SIDE)) as u16,
    )
}
pub struct Stream {
    world: World,
    terrain: Option<TerrainProfile>,
    resident: BTreeMap<Key, Box<[Cell; AREA]>>,
    changes: Delta,
    capacity: usize,
    max_edits: usize,
}
impl Stream {
    pub fn new(world: World, capacity: usize, max_edits: usize) -> Option<Self> {
        if !(1..=MAX_RESIDENT).contains(&capacity) {
            return None;
        }
        Some(Self {
            world,
            terrain: None,
            capacity,
            max_edits,
            resident: BTreeMap::new(),
            changes: BTreeMap::new(),
        })
    }
    pub(crate) fn with_terrain(mut self, terrain: Option<TerrainProfile>) -> Self {
        self.terrain = terrain;
        self
    }

    fn base_cell(&self, x: i32, y: i32) -> Option<Cell> {
        match self.terrain {
            Some(profile) => profile.cell(x, y),
            None => self.world.cell(x, y),
        }
    }

    pub fn resident(&self) -> usize {
        self.resident.len()
    }
    /// Returns true when the whole view is available. Invalid requests are inert.
    pub fn advance(&mut self, view: Viewport, limit: usize) -> Option<bool> {
        if limit == 0
            || limit > self.capacity
            || !self.world.contains(view.left, view.top)
            || !self.world.contains(view.right, view.bottom)
            || view.left > view.right
            || view.top > view.bottom
        {
            return None;
        }
        let a = Chunk::from_world(view.left, view.top);
        let b = Chunk::from_world(view.right, view.bottom);
        let needed = ((b.x - a.x + 1) * (b.y - a.y + 1)) as usize;
        if needed > self.capacity {
            return None;
        }
        let mut keys = [Chunk::default(); MAX_RESIDENT];
        let mut visible = 0;
        for (dest, &(x, y)) in keys.iter_mut().zip(self.resident.keys()) {
            *dest = Chunk { x, y };
            if (a.x..=b.x).contains(&x) && (a.y..=b.y).contains(&y) {
                visible += 1;
            }
        }
        let schedule = plan(
            view,
            &keys[..self.resident.len()],
            Budget {
                prefetch_rings: 0,
                resident_limit: self.capacity,
                max_loads: limit,
                max_evictions: limit,
            },
        )
        .ok()?;
        for k in schedule.evictions() {
            self.resident.remove(&(k.x, k.y));
        }
        for &k in schedule.loads() {
            let generated = match self.terrain {
                Some(profile) => profile.generate(k),
                None => self.world.generate(k),
            }?;
            let mut cells = Box::new(generated);
            for (&(_, _, offset), &matter) in
                self.changes.range((k.x, k.y, 0)..=(k.x, k.y, u16::MAX))
            {
                cells[offset as usize].matter = matter;
            }
            self.resident.insert((k.x, k.y), cells);
        }
        Some(visible + schedule.loads().len() == needed)
    }
    pub(crate) fn resident_keys(&self) -> impl Iterator<Item = Chunk> + '_ {
        self.resident.keys().map(|&(x, y)| Chunk { x, y })
    }
    pub(crate) fn admit_prepared(&mut self, k: Chunk, mut cells: Box<[Cell; AREA]>) -> bool {
        // Never evict visible terrain, replace resident cells or discard edits
        // just to admit prefetch. The owner handles eviction separately.
        if self.resident.len() >= self.capacity || self.resident.contains_key(&(k.x, k.y)) {
            return false;
        }
        for (&(_, _, offset), &matter) in
            self.changes.range((k.x, k.y, 0)..=(k.x, k.y, u16::MAX))
        {
            cells[offset as usize].matter = matter;
        }
        self.resident.insert((k.x, k.y), cells);
        true
    }
    pub fn get(&self, x: i32, y: i32) -> Option<Cell> {
        let (cx, cy, i) = address(x, y);
        Some(self.resident.get(&(cx, cy))?[i as usize])
    }
    pub(crate) fn resolved_matter(&self, x: i32, y: i32) -> Option<Matter> {
        let base = self.base_cell(x, y)?.matter;
        Some(self.changes.get(&address(x, y)).copied().unwrap_or(base))
    }
    /// Caller validates gameplay permissions. Never mutate immutable basement.
    pub fn edit(&mut self, x: i32, y: i32, value: Matter) -> Option<()> {
        let natural = self.base_cell(x, y)?.matter;
        if natural == Matter::Bedrock || value == Matter::Bedrock {
            return None;
        }
        let key = address(x, y);
        let block = self.resident.get_mut(&(key.0, key.1))?;
        if value == natural {
            self.changes.remove(&key);
        } else {
            if self.changes.len() >= self.max_edits && !self.changes.contains_key(&key) {
                return None;
            }
            self.changes.insert(key, value);
        }
        block[key.2 as usize].matter = value;
        Some(())
    }
    /// Body for the existing save owner's verified envelope. No disk IO here.
    pub fn snapshot(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(19 + self.changes.len() * 11);
        out.extend_from_slice(b"GENS");
        out.extend(VERSION.to_le_bytes());
        out.push(self.world.size as u8);
        out.extend(self.world.seed.to_le_bytes());
        out.extend((self.changes.len() as u32).to_le_bytes());
        for (&(cx, cy, i), &m) in &self.changes {
            out.extend(cx.to_le_bytes());
            out.extend(cy.to_le_bytes());
            out.extend(i.to_le_bytes());
            out.push(m as u8);
        }
        out
    }
    pub fn restore(world: World, capacity: usize, max_edits: usize, bytes: &[u8]) -> Option<Self> {
        Self::restore_with_terrain(world, capacity, max_edits, bytes, None)
    }

    pub(crate) fn restore_with_terrain(
        world: World,
        capacity: usize,
        max_edits: usize,
        bytes: &[u8],
        terrain: Option<TerrainProfile>,
    ) -> Option<Self> {
        let mut s = Self::new(world, capacity, max_edits)?.with_terrain(terrain);
        if bytes.get(..15)? != &s.snapshot()[..15] {
            return None;
        }
        let n = u32::from_le_bytes(bytes.get(15..19)?.try_into().ok()?) as usize;
        if n > max_edits || bytes.len() != 19usize.checked_add(n.checked_mul(11)?)? {
            return None;
        }
        use Matter::*;
        let allowed = [
            Air,
            Water,
            Lava,
            Soil,
            Stone,
            Ice,
            Reef,
            Sand,
            Aetherstone,
            Obsidian,
        ];
        for record in bytes[19..].chunks_exact(11) {
            let cx = i32::from_le_bytes(record[..4].try_into().ok()?);
            let cy = i32::from_le_bytes(record[4..8].try_into().ok()?);
            let i = u16::from_le_bytes([record[8], record[9]]);
            let key = (cx, cy, i);
            if usize::from(i) >= AREA
                || s.changes
                    .keys()
                    .next_back()
                    .is_some_and(|last| *last >= key)
            {
                return None;
            }
            let x = cx.checked_mul(CHUNK_SIDE)? + i32::from(i) % CHUNK_SIDE;
            let y = cy.checked_mul(CHUNK_SIDE)? + i32::from(i) / CHUNK_SIDE;
            let m = *allowed.get(record[10] as usize)?;
            let base = s.base_cell(x, y)?.matter;
            if base == Bedrock || m == base {
                return None;
            }
            s.changes.insert(key, m);
        }
        Some(s)
    }
}
