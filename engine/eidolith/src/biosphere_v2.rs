//! BIOSPHERE II — Persistent large-world environmental simulation for EIDOLITH v0.5.0 NOOSPHERE.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external dependencies, MSRV 1.70+.
//!
//! Key guarantees:
//! - Explicit `TopologyMode::{TopDownElevation, SideViewGravity}`:
//!   - `TopDownElevation` runs DEMIURGE-style sparse 16×16 chunks up to `4096×4096` addressable cells
//!     (`16,777,216` cells = `65,536` chunks) with lazy deterministic terrain derivation.
//!   - `SideViewGravity` composes directly with `living_terrain::LivingTerrainWorld2D` so
//!     VESPERWAKE side-view semantics & `ELT1` codecs are preserved with zero duplication.
//! - Exact integer milli-unit water conservation ledger (`initial + rain - evap - outflow == current`).
//! - Double-buffered order-independent cross-chunk flux (chunk iteration order & camera cannot alter results).
//! - Fire/combustion, lava-water quenching + steam ledger, freeze/thaw hysteresis, vegetation/forage regen,
//!   protected structures, hierarchical macro climate grid, causal event log, local sensing queries
//!   for CORTEX agents, sparse delta codec (`BSP2`), and strictly read-only render snapshot.

use crate::living_terrain::LivingTerrainWorld2D;
use crate::mnemosyne::crc32_ieee;
use std::collections::{BTreeMap, BTreeSet};

pub const BIO_CHUNK_SIDE: usize = 16;
pub const BIO_CHUNK_CELLS: usize = BIO_CHUNK_SIDE * BIO_CHUNK_SIDE;
pub const BIO_MAX_SIDE: i32 = 8192;
pub const BIO_MAGIC: &[u8; 4] = b"BSP2";
pub const BIO_CODEC_VERSION: u16 = 1;

pub const BIO_FLAG_PROTECTED: u8 = 1 << 0;
pub const BIO_FLAG_BURNING: u8 = 1 << 1;
pub const BIO_FLAG_FROZEN: u8 = 1 << 2;

/// Explicit world topology policy (no silent reinterpretation of legacy side-view maps).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum TopologyMode {
    TopDownElevation = 0,
    SideViewGravity = 1,
}

/// Boundary condition for cross-edge fluid transfers.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum BioBoundary {
    Closed = 0,
    OpenDrain = 1,
}

/// Compact cell for top-down elevation-driven hydrology, fire, lava, ice & ecology.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BiosphereCell {
    pub elevation: i16,
    pub water: u16,      // integer milli-units (0..=10_000)
    pub lava: u16,       // integer milli-units (0..=10_000)
    pub sediment: u16,
    pub moisture: u16,   // 0..=1000
    pub temp_d10: i16,   // tenths of degree C (200 == 20.0 C)
    pub fuel: u16,       // combustible wood/grass fuel
    pub vegetation: u16, // 0..=1000
    pub flags: u8,
}

impl Default for BiosphereCell {
    fn default() -> Self {
        Self {
            elevation: 0,
            water: 0,
            lava: 0,
            sediment: 0,
            moisture: 300,
            temp_d10: 200,
            fuel: 100,
            vegetation: 200,
            flags: 0,
        }
    }
}

impl BiosphereCell {
    pub fn is_protected(&self) -> bool {
        (self.flags & BIO_FLAG_PROTECTED) != 0
    }
    pub fn is_burning(&self) -> bool {
        (self.flags & BIO_FLAG_BURNING) != 0
    }
    pub fn is_frozen(&self) -> bool {
        (self.flags & BIO_FLAG_FROZEN) != 0
    }
    /// Surface height used by elevation runoff (`elevation + water/10`).
    pub fn water_surface(&self) -> i32 {
        i32::from(self.elevation) + i32::from(self.water / 10)
    }
    /// Whether a standard ground agent can traverse this cell (flooded cells block movement!).
    pub fn is_walkable(&self, max_wade_water: u16) -> bool {
        self.water <= max_wade_water && self.lava == 0 && !self.is_burning()
    }
}

/// Hierarchical coarse climate cell covering one `16×16` chunk.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MacroClimateCell {
    pub temp_d10: i16,
    pub moisture: u16,
    pub fertility: u16,
    pub rainfall_per_tick: u16,
    pub wind_dx: i8,
    pub wind_dy: i8,
    pub carrying_capacity: u16,
}

impl Default for MacroClimateCell {
    fn default() -> Self {
        Self {
            temp_d10: 200,
            moisture: 400,
            fertility: 500,
            rainfall_per_tick: 0,
            wind_dx: 1,
            wind_dy: 0,
            carrying_capacity: 12,
        }
    }
}

/// Exact integer mass/energy source-sink conservation ledger.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct ConservationLedger {
    pub initial_water: i64,
    pub rain_added: i64,
    pub evap_removed: i64,
    pub boundary_outflow: i64,
    pub quenched_water: i64,
    pub steam_produced: i64,
    pub lava_quenched: i64,
    pub cross_chunk_transfers: u64,
}

impl ConservationLedger {
    pub fn expected_water(&self) -> i64 {
        self.initial_water + self.rain_added - self.evap_removed - self.boundary_outflow - self.quenched_water
    }
}

/// Causal environmental event observable by host rules & CORTEX agents.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BiosphereEventKind {
    Flood = 0,
    Recede = 1,
    FireStart = 2,
    FireExtinguish = 3,
    LavaQuench = 4,
    Freeze = 5,
    Thaw = 6,
    Regrowth = 7,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BiosphereEvent {
    pub tick: u64,
    pub x: i32,
    pub y: i32,
    pub kind: BiosphereEventKind,
}

/// Compact read-only local sensory readout consumable by CORTEX agents.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct LocalSensorReading {
    pub center_elevation: f32,
    pub mean_water: f32,
    pub mean_vegetation: f32,
    pub mean_temp_norm: f32,
    pub hazard_fire_or_lava: f32,
    pub walkable_ratio: f32,
}

/// Directional local sensory readout (`[East, West, South, North]`) for foraging/avoidance.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct DirectionalSensorReading {
    pub here_veg: f32,
    pub grad_veg_x: f32,
    pub grad_veg_y: f32,
    pub grad_hazard_x: f32,
    pub grad_hazard_y: f32,
    pub moisture_norm: f32,
    pub walkable_dirs: [bool; 4],
}

/// Immutable read-only snapshot for rendering (strictly `&self`, never mutates simulation).
#[derive(Debug, Clone, PartialEq)]
pub struct BiosphereRenderSnapshot {
    pub tick: u64,
    pub x0: i32,
    pub y0: i32,
    pub width: usize,
    pub height: usize,
    pub elevations: Vec<i16>,
    pub water: Vec<u16>,
    pub vegetation: Vec<u16>,
    pub flags: Vec<u8>,
}

/// One sparse `16×16` chunk of top-down environmental cells.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BiosphereChunk {
    pub cx: i32,
    pub cy: i32,
    pub cells: Box<[BiosphereCell; BIO_CHUNK_CELLS]>,
    pub modified: bool,
}

impl BiosphereChunk {
    fn from_seed(seed: u64, cx: i32, cy: i32) -> Self {
        let mut cells = Box::new([BiosphereCell::default(); BIO_CHUNK_CELLS]);
        for ly in 0..BIO_CHUNK_SIDE {
            for lx in 0..BIO_CHUNK_SIDE {
                let wx = cx * BIO_CHUNK_SIDE as i32 + lx as i32;
                let wy = cy * BIO_CHUNK_SIDE as i32 + ly as i32;
                cells[ly * BIO_CHUNK_SIDE + lx] = derive_cell(seed, wx, wy);
            }
        }
        Self { cx, cy, cells, modified: false }
    }
}

/// Deterministic lazy procedural cell derivation (zero RAM for unmodified Titanic chunks!).
pub fn derive_cell(seed: u64, wx: i32, wy: i32) -> BiosphereCell {
    let mut h = seed
        ^ (wx as i64 as u64).wrapping_mul(0x9e37_79b9_7f4a_7c15)
        ^ (wy as i64 as u64).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    h = (h ^ (h >> 30)).wrapping_mul(0x94d0_49bb_1331_11eb);
    h ^= h >> 31;
    let ridge = ((wx.wrapping_mul(3) + wy.wrapping_mul(5)).rem_euclid(40)) as i16 - 10;
    let elev = ridge + ((h & 15) as i16);
    let veg = (120 + ((h >> 8) & 255) as u16).min(1000);
    BiosphereCell {
        elevation: elev,
        water: 0,
        lava: 0,
        sediment: 0,
        moisture: 350,
        temp_d10: 200,
        fuel: veg / 2,
        vegetation: veg,
        flags: 0,
    }
}

/// Stats returned from one bounded step of `BiosphereWorld`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct BiosphereStepStats {
    pub chunks_stepped: u32,
    pub cells_visited: u32,
    pub cross_chunk_transfers: u64,
    pub reactions: u32,
    pub fires_spread: u32,
    pub regrowth_events: u32,
}

/// Persistent large-world environmental simulation engine.
pub struct BiosphereWorld {
    seed: u64,
    width: i32,
    height: i32,
    boundary: BioBoundary,
    max_resident_chunks: usize,
    max_dirty_chunks_per_tick: usize,
    tick: u64,
    season_phase: u32,
    chunks: BTreeMap<(i32, i32), BiosphereChunk>,
    dirty: BTreeSet<(i32, i32)>,
    climate: BTreeMap<(i32, i32), MacroClimateCell>,
    pub ledger: ConservationLedger,
    pub events: Vec<BiosphereEvent>,
    max_events: usize,
    pub last_stats: BiosphereStepStats,
    pub simulation_debt: u64,
}

impl BiosphereWorld {
    pub fn new(
        seed: u64,
        width: i32,
        height: i32,
        boundary: BioBoundary,
        max_resident_chunks: usize,
        max_dirty_chunks_per_tick: usize,
    ) -> Self {
        let w = width.clamp(16, BIO_MAX_SIDE);
        let h = height.clamp(16, BIO_MAX_SIDE);
        Self {
            seed,
            width: w,
            height: h,
            boundary,
            max_resident_chunks: max_resident_chunks.max(1),
            max_dirty_chunks_per_tick: max_dirty_chunks_per_tick.max(1),
            tick: 0,
            season_phase: 0,
            chunks: BTreeMap::new(),
            dirty: BTreeSet::new(),
            climate: BTreeMap::new(),
            ledger: ConservationLedger::default(),
            events: Vec::new(),
            max_events: 512,
            last_stats: BiosphereStepStats::default(),
            simulation_debt: 0,
        }
    }

    pub fn tick(&self) -> u64 { self.tick }
    pub fn seed(&self) -> u64 { self.seed }
    pub fn dimensions(&self) -> (i32, i32) { (self.width, self.height) }
    pub fn addressable_cells(&self) -> u64 { (self.width as u64) * (self.height as u64) }
    pub fn resident_chunks(&self) -> usize { self.chunks.len() }
    pub fn dirty_chunks(&self) -> usize { self.dirty.len() }

    pub fn tracked_bytes(&self) -> usize {
        self.chunks.len() * (std::mem::size_of::<BiosphereChunk>() + BIO_CHUNK_CELLS * std::mem::size_of::<BiosphereCell>())
            + self.climate.len() * (std::mem::size_of::<MacroClimateCell>() + 32)
            + self.events.capacity() * std::mem::size_of::<BiosphereEvent>()
    }

    #[inline]
    fn to_chunk(wx: i32, wy: i32) -> ((i32, i32), usize, usize) {
        let cs = BIO_CHUNK_SIDE as i32;
        ((wx.div_euclid(cs), wy.div_euclid(cs)), wx.rem_euclid(cs) as usize, wy.rem_euclid(cs) as usize)
    }

    pub fn in_bounds(&self, wx: i32, wy: i32) -> bool {
        wx >= 0 && wx < self.width && wy >= 0 && wy < self.height
    }

    /// Read cell without mutating or allocating unmodified chunks (lazy derivation!).
    pub fn get_cell(&self, wx: i32, wy: i32) -> BiosphereCell {
        let (ck, lx, ly) = Self::to_chunk(wx, wy);
        self.chunks
            .get(&ck)
            .map(|c| c.cells[ly * BIO_CHUNK_SIDE + lx])
            .unwrap_or_else(|| derive_cell(self.seed, wx, wy))
    }

    /// Mutate a cell, updating exact initial water ledger and dirty tracking.
    pub fn set_cell(&mut self, wx: i32, wy: i32, cell: BiosphereCell) -> bool {
        if !self.in_bounds(wx, wy) {
            return false;
        }
        let (ck, lx, ly) = Self::to_chunk(wx, wy);
        if !self.chunks.contains_key(&ck) {
            if self.chunks.len() >= self.max_resident_chunks {
                return false;
            }
            self.chunks.insert(ck, BiosphereChunk::from_seed(self.seed, ck.0, ck.1));
        }
        let ch = self.chunks.get_mut(&ck).unwrap();
        let idx = ly * BIO_CHUNK_SIDE + lx;
        let old_water = i64::from(ch.cells[idx].water);
        ch.cells[idx] = cell;
        ch.modified = true;
        self.ledger.initial_water += i64::from(cell.water) - old_water;
        self.dirty.insert(ck);
        // Mark neighbors dirty if on a seam.
        for &(dx, dy) in &[(-1, 0), (1, 0), (0, -1), (0, 1)] {
            if self.in_bounds(wx + dx, wy + dy) {
                let (nk, _, _) = Self::to_chunk(wx + dx, wy + dy);
                if nk != ck && self.chunks.contains_key(&nk) {
                    self.dirty.insert(nk);
                }
            }
        }
        true
    }

    pub fn set_climate(&mut self, cx: i32, cy: i32, cell: MacroClimateCell) {
        self.climate.insert((cx, cy), cell);
    }

    pub fn climate(&self, cx: i32, cy: i32) -> MacroClimateCell {
        self.climate.get(&(cx, cy)).copied().unwrap_or_default()
    }

    /// Exact integer water sum across all resident chunks (should equal `ledger.expected_water()`).
    pub fn total_water_mass(&self) -> i64 {
        self.chunks
            .values()
            .flat_map(|c| c.cells.iter())
            .map(|cell| i64::from(cell.water))
            .sum()
    }

    /// Advance one bounded, double-buffered, order-independent environmental tick.
    pub fn step_tick(&mut self) -> BiosphereStepStats {
        self.tick = self.tick.saturating_add(1);
        self.season_phase = (self.season_phase + 1) % 360;
        let mut stats = BiosphereStepStats::default();

        // Collect bounded dirty chunk batch in canonical sorted order.
        let batch: Vec<(i32, i32)> = self.dirty.iter().copied().take(self.max_dirty_chunks_per_tick).collect();
        if self.dirty.len() > batch.len() {
            self.simulation_debt = self.simulation_debt.saturating_add((self.dirty.len() - batch.len()) as u64);
        }
        for &ck in &batch {
            self.dirty.remove(&ck);
        }

        // Snapshot water & state of all cells in the active batch (double buffer: order-independent!).
        let mut water_deltas: BTreeMap<(i32, i32), i64> = BTreeMap::new();
        let mut ignite_coords: Vec<(i32, i32)> = Vec::new();
        let mut quench_coords: Vec<(i32, i32)> = Vec::new();
        let mut next_dirty: Vec<(i32, i32)> = Vec::new();

        for &ck in &batch {
            let Some(chunk) = self.chunks.get(&ck) else { continue };
            stats.chunks_stepped += 1;
            let climate = self.climate(ck.0, ck.1);

            for ly in 0..BIO_CHUNK_SIDE {
                for lx in 0..BIO_CHUNK_SIDE {
                    let wx = ck.0 * BIO_CHUNK_SIDE as i32 + lx as i32;
                    let wy = ck.1 * BIO_CHUNK_SIDE as i32 + ly as i32;
                    if !self.in_bounds(wx, wy) {
                        continue;
                    }
                    let c = chunk.cells[ly * BIO_CHUNK_SIDE + lx];
                    stats.cells_visited += 1;

                    // 1. Water outflow flux to strictly lower neighbors (monotone, slosh-free equalization).
                    if c.water > 0 && !c.is_frozen() {
                        let my_h = i32::from(c.elevation) * 100 + i32::from(c.water);
                        let mut lower_neighbors: Vec<(i32, i32, i32)> = Vec::new();
                        let mut out_drain = false;
                        for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
                            let nx = wx + dx;
                            let ny = wy + dy;
                            if !self.in_bounds(nx, ny) {
                                if self.boundary == BioBoundary::OpenDrain {
                                    out_drain = true;
                                }
                                continue;
                            }
                            let nb = self.get_cell(nx, ny);
                            let nh = i32::from(nb.elevation) * 100 + i32::from(nb.water);
                            if my_h - nh >= 2 {
                                lower_neighbors.push((nx, ny, my_h - nh));
                            }
                        }
                        if !lower_neighbors.is_empty() {
                            let min_diff = lower_neighbors.iter().map(|t| t.2).min().unwrap_or(0);
                            let n_cnt = lower_neighbors.len() as i32;
                            let max_send = (c.water / 4).max(1);
                            let eq_bound = (min_diff / (n_cnt + 1)).max(1) as u16;
                            let per = ((max_send as usize / lower_neighbors.len()).max(1) as u16).min(eq_bound);
                            let mut sent_total = 0i64;
                            for (nx, ny, _) in lower_neighbors {
                                if sent_total + i64::from(per) > i64::from(c.water) {
                                    break;
                                }
                                *water_deltas.entry((nx, ny)).or_insert(0) += i64::from(per);
                                sent_total += i64::from(per);
                                let (nk, _, _) = Self::to_chunk(nx, ny);
                                if nk != ck {
                                    stats.cross_chunk_transfers += 1;
                                    self.ledger.cross_chunk_transfers += 1;
                                }
                                next_dirty.push(nk);
                            }
                            if sent_total > 0 {
                                *water_deltas.entry((wx, wy)).or_insert(0) -= sent_total;
                                next_dirty.push(ck);
                            }
                        } else if out_drain {
                            let drained = i64::from((c.water / 8).max(1));
                            *water_deltas.entry((wx, wy)).or_insert(0) -= drained;
                            self.ledger.boundary_outflow += drained;
                            next_dirty.push(ck);
                        }
                    }

                    // 2. Lava + water quenching reaction detection.
                    if c.lava > 0 && c.water > 0 {
                        quench_coords.push((wx, wy));
                    }

                    // 3. Fire propagation along wind/neighbors (respects protected cells & wet tiles).
                    if c.is_burning() {
                        for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
                            let nx = wx + dx;
                            let ny = wy + dy;
                            if !self.in_bounds(nx, ny) { continue; }
                            let nb = self.get_cell(nx, ny);
                            let wind_boost = dx == i32::from(climate.wind_dx.signum())
                                && dy == i32::from(climate.wind_dy.signum());
                            if !nb.is_protected() && !nb.is_burning() && nb.water == 0 && nb.fuel >= 20
                                && (wind_boost || (self.tick % 2 == 0))
                            {
                                ignite_coords.push((nx, ny));
                            }
                        }
                    }
                }
            }
        }

        // Commit phase: apply water deltas atomically.
        for ((wx, wy), delta) in water_deltas {
            if delta == 0 { continue; }
            let (ck, lx, ly) = Self::to_chunk(wx, wy);
            if !self.chunks.contains_key(&ck) {
                if self.chunks.len() < self.max_resident_chunks {
                    self.chunks.insert(ck, BiosphereChunk::from_seed(self.seed, ck.0, ck.1));
                } else {
                    // Revert outflow conservatively if destination cannot load.
                    self.ledger.boundary_outflow += delta;
                    continue;
                }
            }
            let ch = self.chunks.get_mut(&ck).unwrap();
            let cell = &mut ch.cells[ly * BIO_CHUNK_SIDE + lx];
            let prev = cell.water;
            let next = (i64::from(prev) + delta).clamp(0, 10_000) as u16;
            if next != prev {
                ch.modified = true;
            }
            // Account clamping residual conservatively.
            let applied = i64::from(next) - i64::from(prev);
            if applied != delta {
                self.ledger.evap_removed += delta - applied;
            }
            cell.water = next;
            if prev < 200 && next >= 200 {
                self.push_event(BiosphereEvent { tick: self.tick, x: wx, y: wy, kind: BiosphereEventKind::Flood });
            } else if prev >= 200 && next < 200 {
                self.push_event(BiosphereEvent { tick: self.tick, x: wx, y: wy, kind: BiosphereEventKind::Recede });
            }
        }

        // Commit lava-water quenching.
        for (wx, wy) in quench_coords {
            let (ck, lx, ly) = Self::to_chunk(wx, wy);
            if let Some(ch) = self.chunks.get_mut(&ck) {
                let cell = &mut ch.cells[ly * BIO_CHUNK_SIDE + lx];
                let q = cell.water.min(cell.lava).min(200);
                if q > 0 {
                    cell.water -= q;
                    cell.lava -= q;
                    self.ledger.quenched_water += i64::from(q);
                    self.ledger.lava_quenched += i64::from(q);
                    self.ledger.steam_produced += i64::from(q);
                    stats.reactions += 1;
                    next_dirty.push(ck);
                    self.push_event(BiosphereEvent { tick: self.tick, x: wx, y: wy, kind: BiosphereEventKind::LavaQuench });
                }
            }
        }

        // Commit fire ignitions.
        for (wx, wy) in ignite_coords {
            let (ck, lx, ly) = Self::to_chunk(wx, wy);
            if !self.chunks.contains_key(&ck) && self.chunks.len() < self.max_resident_chunks {
                self.chunks.insert(ck, BiosphereChunk::from_seed(self.seed, ck.0, ck.1));
            }
            if let Some(ch) = self.chunks.get_mut(&ck) {
                let cell = &mut ch.cells[ly * BIO_CHUNK_SIDE + lx];
                if !cell.is_protected() && !cell.is_burning() && cell.water == 0 && cell.fuel >= 20 {
                    cell.flags |= BIO_FLAG_BURNING;
                    cell.temp_d10 = cell.temp_d10.saturating_add(1200).min(8000);
                    ch.modified = true;
                    stats.fires_spread += 1;
                    next_dirty.push(ck);
                    self.push_event(BiosphereEvent { tick: self.tick, x: wx, y: wy, kind: BiosphereEventKind::FireStart });
                }
            }
        }

        // Per-cell fire burn-down, rain/evap, freeze/thaw hysteresis, and vegetation regrowth.
        let mut pending_events: Vec<BiosphereEvent> = Vec::new();
        let w_bound = self.width;
        let h_bound = self.height;
        let cur_tick = self.tick;
        for &ck in &batch {
            let climate = self.climate(ck.0, ck.1);
            let Some(ch) = self.chunks.get_mut(&ck) else { continue };
            let mut changed = false;
            for ly in 0..BIO_CHUNK_SIDE {
                for lx in 0..BIO_CHUNK_SIDE {
                    let wx = ck.0 * BIO_CHUNK_SIDE as i32 + lx as i32;
                    let wy = ck.1 * BIO_CHUNK_SIDE as i32 + ly as i32;
                    if wx < 0 || wx >= w_bound || wy < 0 || wy >= h_bound { continue; }
                    let cell = &mut ch.cells[ly * BIO_CHUNK_SIDE + lx];

                    // Rainfall source.
                    if climate.rainfall_per_tick > 0 && cell.water < 10_000 {
                        let add = climate.rainfall_per_tick.min(10_000 - cell.water);
                        cell.water += add;
                        self.ledger.rain_added += i64::from(add);
                        changed = true;
                    }
                    // Gentle ambient temperature clamp (prevents runaway temperatures!).
                    let target_t = climate.temp_d10.clamp(-500, 600);
                    if cell.temp_d10 > target_t {
                        cell.temp_d10 = (cell.temp_d10 - 20).max(target_t);
                    } else if cell.temp_d10 < target_t {
                        cell.temp_d10 = (cell.temp_d10 + 10).min(target_t);
                    }
                    // Freeze / thaw hysteresis.
                    if cell.water > 0 && cell.temp_d10 <= -20 && !cell.is_frozen() {
                        cell.flags |= BIO_FLAG_FROZEN;
                        changed = true;
                        pending_events.push(BiosphereEvent { tick: cur_tick, x: wx, y: wy, kind: BiosphereEventKind::Freeze });
                    } else if cell.is_frozen() && cell.temp_d10 >= 30 {
                        cell.flags &= !BIO_FLAG_FROZEN;
                        changed = true;
                        pending_events.push(BiosphereEvent { tick: cur_tick, x: wx, y: wy, kind: BiosphereEventKind::Thaw });
                    }
                    // Burn down active fires.
                    if cell.is_burning() {
                        if cell.water > 0 || cell.fuel == 0 {
                            cell.flags &= !BIO_FLAG_BURNING;
                            pending_events.push(BiosphereEvent { tick: cur_tick, x: wx, y: wy, kind: BiosphereEventKind::FireExtinguish });
                        } else {
                            cell.fuel = cell.fuel.saturating_sub(15);
                            cell.vegetation = cell.vegetation.saturating_sub(20);
                        }
                        changed = true;
                    } else if cell.moisture >= 200 && cell.vegetation < 900 && cell.water < 500 && cur_tick % 4 == 0 {
                        cell.vegetation = (cell.vegetation + 4).min(1000);
                        cell.fuel = cell.fuel.saturating_add(2).min(500);
                        stats.regrowth_events += 1;
                    }
                }
            }
            if changed {
                ch.modified = true;
                next_dirty.push(ck);
            }
        }
        for ev in pending_events {
            self.push_event(ev);
        }

        for ck in next_dirty {
            if self.chunks.contains_key(&ck) {
                self.dirty.insert(ck);
            }
        }
        self.last_stats = stats;
        stats
    }

    /// Harvest finite vegetation/forage from a walkable cell, marking the chunk dirty for regrowth.
    pub fn harvest_vegetation(&mut self, wx: i32, wy: i32, max_amount: u16) -> u16 {
        if !self.in_bounds(wx, wy) || max_amount == 0 {
            return 0;
        }
        let (ck, lx, ly) = Self::to_chunk(wx, wy);
        if !self.chunks.contains_key(&ck) {
            if self.chunks.len() >= self.max_resident_chunks {
                return 0;
            }
            self.chunks.insert(ck, BiosphereChunk::from_seed(self.seed, ck.0, ck.1));
        }
        let ch = self.chunks.get_mut(&ck).unwrap();
        let cell = &mut ch.cells[ly * BIO_CHUNK_SIDE + lx];
        if cell.vegetation == 0 || cell.lava > 0 || cell.is_burning() {
            return 0;
        }
        let taken = cell.vegetation.min(max_amount);
        cell.vegetation -= taken;
        cell.fuel = cell.fuel.saturating_sub(taken / 2);
        ch.modified = true;
        self.dirty.insert(ck);
        taken
    }

    /// Directional local gradient & legality sensing (`[East, West, South, North]`).
    pub fn sense_directional(&self, cx: i32, cy: i32, radius: i32, max_wade_water: u16) -> DirectionalSensorReading {
        let r = radius.clamp(1, 4);
        let here = self.get_cell(cx, cy);
        let mut vx = 0.0f32;
        let mut vy = 0.0f32;
        let mut hx = 0.0f32;
        let mut hy = 0.0f32;
        for dy in -r..=r {
            for dx in -r..=r {
                if dx == 0 && dy == 0 { continue; }
                let nx = cx + dx;
                let ny = cy + dy;
                if !self.in_bounds(nx, ny) { continue; }
                let c = self.get_cell(nx, ny);
                let inv_d = 1.0 / ((dx.abs() + dy.abs()) as f32);
                let veg = c.vegetation as f32 / 1000.0;
                let haz = if c.is_burning() || c.lava > 0 || c.water > max_wade_water { 1.0 } else { 0.0 };
                vx += (dx as f32) * inv_d * veg;
                vy += (dy as f32) * inv_d * veg;
                hx += (dx as f32) * inv_d * haz;
                hy += (dy as f32) * inv_d * haz;
            }
        }
        let dirs = [(1, 0), (-1, 0), (0, 1), (0, -1)];
        let mut walkable_dirs = [false; 4];
        for (i, &(dx, dy)) in dirs.iter().enumerate() {
            let nx = cx + dx;
            let ny = cy + dy;
            walkable_dirs[i] = self.in_bounds(nx, ny) && self.get_cell(nx, ny).is_walkable(max_wade_water);
        }
        let norm = (r as f32) * 2.0;
        DirectionalSensorReading {
            here_veg: here.vegetation as f32 / 1000.0,
            grad_veg_x: (vx / norm).clamp(-1.0, 1.0),
            grad_veg_y: (vy / norm).clamp(-1.0, 1.0),
            grad_hazard_x: (hx / norm).clamp(-1.0, 1.0),
            grad_hazard_y: (hy / norm).clamp(-1.0, 1.0),
            moisture_norm: here.moisture as f32 / 1000.0,
            walkable_dirs,
        }
    }

    /// Explicit evaporation sink with exact ledger update.
    pub fn apply_evaporation(&mut self, wx: i32, wy: i32, amount: u16) -> u16 {
        let (ck, lx, ly) = Self::to_chunk(wx, wy);
        let Some(ch) = self.chunks.get_mut(&ck) else { return 0 };
        let cell = &mut ch.cells[ly * BIO_CHUNK_SIDE + lx];
        let removed = cell.water.min(amount);
        cell.water -= removed;
        self.ledger.evap_removed += i64::from(removed);
        if removed > 0 {
            ch.modified = true;
            self.dirty.insert(ck);
        }
        removed
    }

    /// Read-only local sensory query consumable by CORTEX agents.
    pub fn sense_neighborhood(&self, cx: i32, cy: i32, radius: i32, max_wade_water: u16) -> LocalSensorReading {
        let r = radius.clamp(0, 6);
        let mut count = 0u32;
        let mut sum_water = 0.0f32;
        let mut sum_veg = 0.0f32;
        let mut sum_temp = 0.0f32;
        let mut hazard = 0.0f32;
        let mut walkable = 0u32;
        for dy in -r..=r {
            for dx in -r..=r {
                let c = self.get_cell(cx + dx, cy + dy);
                sum_water += (c.water as f32 / 1000.0).clamp(0.0, 1.0);
                sum_veg += c.vegetation as f32 / 1000.0;
                sum_temp += (c.temp_d10 as f32 / 500.0).clamp(-1.0, 1.0);
                if c.is_burning() || c.lava > 0 {
                    hazard += 1.0;
                }
                if c.is_walkable(max_wade_water) {
                    walkable += 1;
                }
                count += 1;
            }
        }
        let n = count.max(1) as f32;
        LocalSensorReading {
            center_elevation: (self.get_cell(cx, cy).elevation as f32 / 100.0).clamp(-1.0, 1.0),
            mean_water: sum_water / n,
            mean_vegetation: sum_veg / n,
            mean_temp_norm: sum_temp / n,
            hazard_fire_or_lava: (hazard / n).clamp(0.0, 1.0),
            walkable_ratio: walkable as f32 / n,
        }
    }

    /// Strictly read-only render snapshot (cannot advance or mutate authoritative simulation).
    pub fn capture_render_snapshot(&self, x0: i32, y0: i32, width: usize, height: usize) -> BiosphereRenderSnapshot {
        let w = width.min(256);
        let h = height.min(256);
        let cap = w * h;
        let mut elevations = Vec::with_capacity(cap);
        let mut water = Vec::with_capacity(cap);
        let mut vegetation = Vec::with_capacity(cap);
        let mut flags = Vec::with_capacity(cap);
        for dy in 0..h {
            for dx in 0..w {
                let c = self.get_cell(x0 + dx as i32, y0 + dy as i32);
                elevations.push(c.elevation);
                water.push(c.water);
                vegetation.push(c.vegetation);
                flags.push(c.flags);
            }
        }
        BiosphereRenderSnapshot { tick: self.tick, x0, y0, width: w, height: h, elevations, water, vegetation, flags }
    }

    /// Sparse delta persistence (only modified chunks + ledger + clocks; independent of Titanic size).
    pub fn encode_sparse_delta(&self) -> Vec<u8> {
        let modified: Vec<&BiosphereChunk> = self.chunks.values().filter(|c| c.modified).collect();
        let mut out = Vec::with_capacity(64 + modified.len() * (12 + BIO_CHUNK_CELLS * 14));
        out.extend_from_slice(BIO_MAGIC);
        out.extend_from_slice(&BIO_CODEC_VERSION.to_le_bytes());
        out.extend_from_slice(&self.seed.to_le_bytes());
        out.extend_from_slice(&self.width.to_le_bytes());
        out.extend_from_slice(&self.height.to_le_bytes());
        out.extend_from_slice(&(self.boundary as u8).to_le_bytes());
        out.extend_from_slice(&self.tick.to_le_bytes());
        out.extend_from_slice(&self.ledger.initial_water.to_le_bytes());
        out.extend_from_slice(&self.ledger.rain_added.to_le_bytes());
        out.extend_from_slice(&self.ledger.evap_removed.to_le_bytes());
        out.extend_from_slice(&self.ledger.boundary_outflow.to_le_bytes());
        out.extend_from_slice(&self.ledger.quenched_water.to_le_bytes());
        out.extend_from_slice(&(modified.len() as u32).to_le_bytes());
        for ch in modified {
            out.extend_from_slice(&ch.cx.to_le_bytes());
            out.extend_from_slice(&ch.cy.to_le_bytes());
            for c in ch.cells.iter() {
                out.extend_from_slice(&c.elevation.to_le_bytes());
                out.extend_from_slice(&c.water.to_le_bytes());
                out.extend_from_slice(&c.lava.to_le_bytes());
                out.extend_from_slice(&c.sediment.to_le_bytes());
                out.extend_from_slice(&c.moisture.to_le_bytes());
                out.extend_from_slice(&c.temp_d10.to_le_bytes());
                out.extend_from_slice(&c.fuel.to_le_bytes());
                out.extend_from_slice(&c.vegetation.to_le_bytes());
                out.push(c.flags);
            }
        }
        let crc = crc32_ieee(&out);
        out.extend_from_slice(&crc.to_le_bytes());
        out
    }

    pub fn decode_sparse_delta(bytes: &[u8], max_resident_chunks: usize) -> Result<Self, &'static str> {
        if bytes.len() < 4 + 2 + 8 + 4 + 4 + 1 + 8 + 40 + 4 + 4 {
            return Err("truncated");
        }
        let body = &bytes[..bytes.len() - 4];
        let crc = u32::from_le_bytes(bytes[bytes.len() - 4..].try_into().unwrap());
        if crc32_ieee(body) != crc {
            return Err("checksum");
        }
        let mut p = 0usize;
        if &body[p..p + 4] != BIO_MAGIC { return Err("magic"); }
        p += 4;
        let ver = u16::from_le_bytes(body[p..p + 2].try_into().unwrap()); p += 2;
        if ver != BIO_CODEC_VERSION { return Err("version"); }
        let seed = u64::from_le_bytes(body[p..p + 8].try_into().unwrap()); p += 8;
        let width = i32::from_le_bytes(body[p..p + 4].try_into().unwrap()); p += 4;
        let height = i32::from_le_bytes(body[p..p + 4].try_into().unwrap()); p += 4;
        let boundary = if body[p] == 1 { BioBoundary::OpenDrain } else { BioBoundary::Closed }; p += 1;
        let tick = u64::from_le_bytes(body[p..p + 8].try_into().unwrap()); p += 8;
        let initial_water = i64::from_le_bytes(body[p..p + 8].try_into().unwrap()); p += 8;
        let rain_added = i64::from_le_bytes(body[p..p + 8].try_into().unwrap()); p += 8;
        let evap_removed = i64::from_le_bytes(body[p..p + 8].try_into().unwrap()); p += 8;
        let boundary_outflow = i64::from_le_bytes(body[p..p + 8].try_into().unwrap()); p += 8;
        let quenched_water = i64::from_le_bytes(body[p..p + 8].try_into().unwrap()); p += 8;
        let chunk_count = u32::from_le_bytes(body[p..p + 4].try_into().unwrap()) as usize; p += 4;
        if chunk_count > max_resident_chunks { return Err("residency_cap"); }

        let mut world = Self::new(seed, width, height, boundary, max_resident_chunks, 64);
        world.tick = tick;
        world.ledger.initial_water = initial_water;
        world.ledger.rain_added = rain_added;
        world.ledger.evap_removed = evap_removed;
        world.ledger.boundary_outflow = boundary_outflow;
        world.ledger.quenched_water = quenched_water;
        let cell_stride = 17usize;
        for _ in 0..chunk_count {
            if p + 8 + BIO_CHUNK_CELLS * cell_stride > body.len() { return Err("truncated_chunk"); }
            let cx = i32::from_le_bytes(body[p..p + 4].try_into().unwrap()); p += 4;
            let cy = i32::from_le_bytes(body[p..p + 4].try_into().unwrap()); p += 4;
            let mut cells = Box::new([BiosphereCell::default(); BIO_CHUNK_CELLS]);
            for c in cells.iter_mut() {
                c.elevation = i16::from_le_bytes(body[p..p + 2].try_into().unwrap()); p += 2;
                c.water = u16::from_le_bytes(body[p..p + 2].try_into().unwrap()); p += 2;
                c.lava = u16::from_le_bytes(body[p..p + 2].try_into().unwrap()); p += 2;
                c.sediment = u16::from_le_bytes(body[p..p + 2].try_into().unwrap()); p += 2;
                c.moisture = u16::from_le_bytes(body[p..p + 2].try_into().unwrap()); p += 2;
                c.temp_d10 = i16::from_le_bytes(body[p..p + 2].try_into().unwrap()); p += 2;
                c.fuel = u16::from_le_bytes(body[p..p + 2].try_into().unwrap()); p += 2;
                c.vegetation = u16::from_le_bytes(body[p..p + 2].try_into().unwrap()); p += 2;
                c.flags = body[p]; p += 1;
            }
            world.chunks.insert((cx, cy), BiosphereChunk { cx, cy, cells, modified: true });
            world.dirty.insert((cx, cy));
        }
        Ok(world)
    }

    pub fn state_hash(&self) -> u64 {
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fn mix(h: &mut u64, bytes: &[u8]) {
            for &b in bytes {
                *h ^= u64::from(b);
                *h = h.wrapping_mul(0x100_0000_01b3);
            }
        }
        mix(&mut h, &self.tick.to_le_bytes());
        mix(&mut h, &self.ledger.expected_water().to_le_bytes());
        for (&(cx, cy), ch) in &self.chunks {
            mix(&mut h, &cx.to_le_bytes());
            mix(&mut h, &cy.to_le_bytes());
            for c in ch.cells.iter() {
                mix(&mut h, &c.water.to_le_bytes());
                mix(&mut h, &c.lava.to_le_bytes());
                mix(&mut h, &c.vegetation.to_le_bytes());
                mix(&mut h, &[c.flags]);
            }
        }
        h
    }

    fn push_event(&mut self, ev: BiosphereEvent) {
        if self.events.len() >= self.max_events {
            self.events.remove(0);
        }
        self.events.push(ev);
    }
}

/// Thin adapter composing VESPERWAKE's side-view `LivingTerrainWorld2D` without duplicating rules.
pub struct SideViewBiosphereAdapter<'a> {
    pub inner: &'a mut LivingTerrainWorld2D,
}

impl<'a> SideViewBiosphereAdapter<'a> {
    pub fn topology(&self) -> TopologyMode {
        TopologyMode::SideViewGravity
    }

    pub fn step(&mut self) -> crate::living_terrain::LivingStepStats {
        self.inner.step()
    }

    pub fn conservation(&self) -> crate::living_terrain::ConservationAudit {
        self.inner.audit_conservation()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::worldforge::cosmogenesis::materials::CosmoMatter;

    #[test]
    fn cross_chunk_hydrology_exact_conservation_and_order_independence() {
        let mut w = BiosphereWorld::new(42, 64, 64, BioBoundary::Closed, 16, 16);
        // Flat slope across chunk seam x=15 -> x=16.
        for x in 12..=20 {
            w.set_cell(x, 8, BiosphereCell { elevation: (20 - x) as i16 * 5, water: 0, ..Default::default() });
        }
        w.set_cell(15, 8, BiosphereCell { elevation: 25, water: 800, ..Default::default() });
        let before = w.total_water_mass();
        assert_eq!(before, w.ledger.expected_water());
        for _ in 0..12 {
            w.step_tick();
        }
        let after = w.total_water_mass();
        assert_eq!(after, w.ledger.expected_water(), "water mass must conserve exactly");
        assert!(w.ledger.cross_chunk_transfers > 0, "water must cross chunk seam 15->16");
        assert!(w.get_cell(16, 8).water > 0);
    }

    #[test]
    fn flood_recovery_fire_regrowth_and_protected_tiles() {
        let mut w = BiosphereWorld::new(7, 64, 64, BioBoundary::Closed, 16, 16);
        w.set_cell(10, 10, BiosphereCell { elevation: 0, water: 900, ..Default::default() });
        assert!(!w.get_cell(10, 10).is_walkable(200));
        w.apply_evaporation(10, 10, 800);
        assert!(w.get_cell(10, 10).is_walkable(200));

        // Fire respects protected tile and spreads across unprotected fuel seam (15 -> 16).
        w.set_cell(15, 5, BiosphereCell { elevation: 0, fuel: 200, flags: BIO_FLAG_BURNING, ..Default::default() });
        w.set_cell(16, 5, BiosphereCell { elevation: 0, fuel: 200, ..Default::default() });
        w.set_cell(14, 5, BiosphereCell { elevation: 0, fuel: 200, flags: BIO_FLAG_PROTECTED, ..Default::default() });
        for _ in 0..4 {
            w.step_tick();
        }
        assert!(!w.get_cell(14, 5).is_burning(), "protected structure must not burn");
        assert!(w.get_cell(16, 5).is_burning() || w.get_cell(16, 5).fuel < 200, "fire should cross seam 15->16");
    }

    #[test]
    fn titanic_sparse_delta_roundtrip_and_side_view_adapter() {
        let mut big = BiosphereWorld::new(999, 4096, 4096, BioBoundary::Closed, 32, 32);
        assert_eq!(big.addressable_cells(), 16_777_216);
        assert_eq!(big.resident_chunks(), 0);
        big.set_cell(4000, 4000, BiosphereCell { elevation: 12, water: 500, ..Default::default() });
        let snap = big.capture_render_snapshot(3998, 3998, 4, 4);
        assert_eq!(snap.tick, 0);
        let delta = big.encode_sparse_delta();
        assert!(delta.len() < 16_384, "sparse delta must not scale with 4096x4096 map");
        let restored = BiosphereWorld::decode_sparse_delta(&delta, 32).unwrap();
        assert_eq!(big.state_hash(), restored.state_hash());

        // Side-view LivingTerrainWorld2D compatibility check
        let mut lt = LivingTerrainWorld2D::new(8);
        lt.set_matter(5, 5, CosmoMatter::Water, false);
        let mut adapter = SideViewBiosphereAdapter { inner: &mut lt };
        assert_eq!(adapter.topology(), TopologyMode::SideViewGravity);
        let before = adapter.conservation();
        adapter.step();
        assert_eq!(before.water_units, adapter.conservation().water_units);
    }
}
