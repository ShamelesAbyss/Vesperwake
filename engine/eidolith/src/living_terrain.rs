//! WORLDFORGE LIVING TERRAIN — Sparse bounded dirty-region dynamic terrain for EIDOLITH v0.4.0.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.
//! Never simulates an entire Titanic world: only allocated 16×16 chunks inside the dirty
//! budget step per tick (`[u64; 4]` bitmask with `trailing_zeros` iteration).
//! Preserves player structures (`protected`), prevents crystal regen exploits (`player_touched`),
//! and enforces integer matter conservation auditing.

use crate::worldforge::cosmogenesis::materials::CosmoMatter;
use std::collections::BTreeMap;

pub const LIVING_CHUNK_SIZE: usize = 16;
pub const LIVING_CHUNK_CELLS: usize = LIVING_CHUNK_SIZE * LIVING_CHUNK_SIZE;
pub const FLUID_FULL: u16 = 1000;
pub const AMBIENT_TEMP_D10: i16 = 200; // 20.0 C
pub const FREEZE_TEMP_D10: i16 = -20; // -2.0 C
pub const MELT_TEMP_D10: i16 = 30; // +3.0 C
pub const IGNITION_TEMP_D10: i16 = 2400; // 240.0 C
pub const LAVA_TEMP_D10: i16 = 11000; // 1100.0 C

/// Compact physical state of one living terrain cell.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct LivingCell {
    pub matter: CosmoMatter,
    pub fluid_amount: u16,
    pub temp_d10: i16,
    pub moisture: u8,
    pub vegetation: u8,
    pub water_head: u16,
    pub flags: u8,
}

pub const CELL_FLAG_PROTECTED: u8 = 1 << 0;
pub const CELL_FLAG_PLAYER_TOUCHED: u8 = 1 << 1;
pub const CELL_FLAG_WATERFALL: u8 = 1 << 2;
pub const CELL_FLAG_SUNLIT: u8 = 1 << 3;

impl Default for LivingCell {
    fn default() -> Self {
        Self {
            matter: CosmoMatter::Air,
            fluid_amount: 0,
            temp_d10: AMBIENT_TEMP_D10,
            moisture: 0,
            vegetation: 0,
            water_head: 0,
            flags: 0,
        }
    }
}

impl LivingCell {
    pub fn from_matter(m: CosmoMatter) -> Self {
        let fluid_amount = match m {
            CosmoMatter::Water | CosmoMatter::Lava | CosmoMatter::Oil | CosmoMatter::Corrosive => {
                FLUID_FULL
            }
            _ => 0,
        };
        let temp_d10 = match m {
            CosmoMatter::Lava => LAVA_TEMP_D10,
            CosmoMatter::Ice => -100,
            _ => AMBIENT_TEMP_D10,
        };
        let moisture = if m == CosmoMatter::Water { 255 } else { m.props().moisture_retention / 2 };
        Self {
            matter: m,
            fluid_amount,
            temp_d10,
            moisture,
            vegetation: 0,
            water_head: 0,
            flags: 0,
        }
    }

    pub fn is_protected(&self) -> bool {
        (self.flags & CELL_FLAG_PROTECTED) != 0
    }

    pub fn is_player_touched(&self) -> bool {
        (self.flags & CELL_FLAG_PLAYER_TOUCHED) != 0
    }
}

/// Sparse 16×16 terrain chunk with 256-bit dirty cell mask and sleep counter.
#[derive(Debug, Clone)]
pub struct LivingChunk {
    pub cx: i32,
    pub cy: i32,
    pub cells: [LivingCell; LIVING_CHUNK_CELLS],
    pub dirty_mask: [u64; 4],
    pub next_dirty_mask: [u64; 4],
    pub sleep_ticks: u16,
    pub active: bool,
}

impl LivingChunk {
    pub fn new(cx: i32, cy: i32) -> Self {
        Self {
            cx,
            cy,
            cells: [LivingCell::default(); LIVING_CHUNK_CELLS],
            dirty_mask: [0u64; 4],
            next_dirty_mask: [0u64; 4],
            sleep_ticks: 0,
            active: false,
        }
    }

    #[inline]
    pub fn cell_idx(lx: usize, ly: usize) -> usize {
        ly * LIVING_CHUNK_SIZE + lx
    }

    #[inline]
    pub fn mark_dirty_idx(&mut self, idx: usize) {
        self.next_dirty_mask[idx >> 6] |= 1u64 << (idx & 63);
        self.active = true;
        self.sleep_ticks = 0;
    }

    pub fn mark_all_dirty(&mut self) {
        self.dirty_mask = [u64::MAX; 4];
        self.active = true;
        self.sleep_ticks = 0;
    }

    pub fn has_dirty(&self) -> bool {
        (self.dirty_mask[0] | self.dirty_mask[1] | self.dirty_mask[2] | self.dirty_mask[3]) != 0
            || (self.next_dirty_mask[0]
                | self.next_dirty_mask[1]
                | self.next_dirty_mask[2]
                | self.next_dirty_mask[3])
                != 0
    }
}

/// Exact integer conservation snapshot across all loaded chunks.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct ConservationAudit {
    pub water_units: u64,
    pub lava_units: u64,
    pub granular_cells: u64,
    pub obsidian_cells: u64,
    pub ice_cells: u64,
    pub steam_cells: u64,
}

/// Summary metrics from one bounded tick of `LivingTerrainWorld2D`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct LivingStepStats {
    pub chunks_stepped: u32,
    pub cells_visited: u32,
    pub granular_moves: u32,
    pub fluid_transfers: u32,
    pub reactions: u32,
    pub ignitions: u32,
    pub phase_changes: u32,
    pub erosions: u32,
    pub growth_events: u32,
}

/// Sparse deterministic world overlay driving WorldForge Living Terrain.
pub struct LivingTerrainWorld2D {
    chunks: BTreeMap<(i32, i32), LivingChunk>,
    pub max_dirty_chunks_per_tick: usize,
    tick_counter: u64,
    pub last_stats: LivingStepStats,
    chunk_key_scratch: Vec<(i32, i32)>,
}

impl LivingTerrainWorld2D {
    pub fn new(max_dirty_chunks_per_tick: usize) -> Self {
        Self {
            chunks: BTreeMap::new(),
            max_dirty_chunks_per_tick: max_dirty_chunks_per_tick.clamp(1, 256),
            tick_counter: 0,
            last_stats: LivingStepStats::default(),
            chunk_key_scratch: Vec::with_capacity(64),
        }
    }

    #[inline]
    fn world_to_chunk(wx: i32, wy: i32) -> ((i32, i32), usize, usize) {
        let cs = LIVING_CHUNK_SIZE as i32;
        (
            (wx.div_euclid(cs), wy.div_euclid(cs)),
            wx.rem_euclid(cs) as usize,
            wy.rem_euclid(cs) as usize,
        )
    }

    pub fn loaded_chunks(&self) -> usize {
        self.chunks.len()
    }

    pub fn active_chunks(&self) -> usize {
        self.chunks.values().filter(|c| c.active).count()
    }

    pub fn get(&self, wx: i32, wy: i32) -> LivingCell {
        let (ck, lx, ly) = Self::world_to_chunk(wx, wy);
        self.chunks
            .get(&ck)
            .map(|c| c.cells[LivingChunk::cell_idx(lx, ly)])
            .unwrap_or_default()
    }

    pub fn set_cell(&mut self, wx: i32, wy: i32, cell: LivingCell) {
        let (ck, lx, ly) = Self::world_to_chunk(wx, wy);
        let chunk = self
            .chunks
            .entry(ck)
            .or_insert_with(|| LivingChunk::new(ck.0, ck.1));
        let idx = LivingChunk::cell_idx(lx, ly);
        chunk.cells[idx] = cell;
        chunk.dirty_mask[idx >> 6] |= 1u64 << (idx & 63);
        chunk.active = true;
        chunk.sleep_ticks = 0;
        self.wake_neighbors(wx, wy);
    }

    pub fn set_matter(&mut self, wx: i32, wy: i32, matter: CosmoMatter, protected: bool) {
        let mut c = LivingCell::from_matter(matter);
        if protected {
            c.flags |= CELL_FLAG_PROTECTED | CELL_FLAG_PLAYER_TOUCHED;
        }
        self.set_cell(wx, wy, c);
    }

    pub fn wake_neighbors(&mut self, wx: i32, wy: i32) {
        for (dx, dy) in [(0, -1), (0, 1), (-1, 0), (1, 0)] {
            let (ck, lx, ly) = Self::world_to_chunk(wx + dx, wy + dy);
            if let Some(chunk) = self.chunks.get_mut(&ck) {
                let idx = LivingChunk::cell_idx(lx, ly);
                chunk.dirty_mask[idx >> 6] |= 1u64 << (idx & 63);
                chunk.active = true;
                chunk.sleep_ticks = 0;
            }
        }
    }

    /// Audit total integer quantities across all loaded chunks.
    pub fn audit_conservation(&self) -> ConservationAudit {
        let mut a = ConservationAudit::default();
        for chunk in self.chunks.values() {
            for cell in &chunk.cells {
                match cell.matter {
                    CosmoMatter::Water => a.water_units += u64::from(cell.fluid_amount),
                    CosmoMatter::Lava => a.lava_units += u64::from(cell.fluid_amount),
                    CosmoMatter::Sand | CosmoMatter::Silt | CosmoMatter::Gravel | CosmoMatter::Ash => {
                        a.granular_cells += 1
                    }
                    CosmoMatter::Obsidian => a.obsidian_cells += 1,
                    CosmoMatter::Ice => a.ice_cells += 1,
                    CosmoMatter::Steam => a.steam_cells += 1,
                    _ => {}
                }
            }
        }
        a
    }

    /// Advance up to `max_dirty_chunks_per_tick` active chunks deterministically.
    pub fn step(&mut self) -> LivingStepStats {
        let mut stats = LivingStepStats::default();
        self.tick_counter = self.tick_counter.wrapping_add(1);
        let tick = self.tick_counter;

        self.chunk_key_scratch.clear();
        for (&key, chunk) in &self.chunks {
            if chunk.active {
                self.chunk_key_scratch.push(key);
                if self.chunk_key_scratch.len() >= self.max_dirty_chunks_per_tick {
                    break;
                }
            }
        }

        for ki in 0..self.chunk_key_scratch.len() {
            let ck = self.chunk_key_scratch[ki];
            let mask = {
                let Some(chunk) = self.chunks.get_mut(&ck) else {
                    continue;
                };
                // Merge any newly dirtied cells into current tick mask.
                let mut m = [0u64; 4];
                for w in 0..4 {
                    m[w] = chunk.dirty_mask[w] | chunk.next_dirty_mask[w];
                    chunk.dirty_mask[w] = 0;
                    chunk.next_dirty_mask[w] = 0;
                }
                m
            };
            if (mask[0] | mask[1] | mask[2] | mask[3]) == 0 {
                if let Some(chunk) = self.chunks.get_mut(&ck) {
                    chunk.sleep_ticks = chunk.sleep_ticks.saturating_add(1);
                    if chunk.sleep_ticks >= 12 {
                        chunk.active = false;
                    }
                }
                continue;
            }
            stats.chunks_stepped += 1;
            let base_x = ck.0 * LIVING_CHUNK_SIZE as i32;
            let base_y = ck.1 * LIVING_CHUNK_SIZE as i32;

            // Iterate set bits deterministically from bottom row to top row (gravity stability).
            for w in (0..4).rev() {
                let mut bits = mask[w];
                while bits != 0 {
                    let tz = bits.trailing_zeros() as usize;
                    bits &= bits - 1;
                    let idx = (w << 6) + tz;
                    let lx = (idx % LIVING_CHUNK_SIZE) as i32;
                    let ly = (idx / LIVING_CHUNK_SIZE) as i32;
                    let wx = base_x + lx;
                    let wy = base_y + ly;
                    stats.cells_visited += 1;
                    self.process_cell(wx, wy, tick, &mut stats);
                }
            }
        }

        self.last_stats = stats;
        stats
    }

    fn process_cell(&mut self, wx: i32, wy: i32, tick: u64, stats: &mut LivingStepStats) {
        let mut cell = self.get(wx, wy);

        // 1. Environmental ignition of flammable unprotected cells (before cooling diffusion).
        if cell.matter.is_flammable() && !cell.is_protected() && cell.temp_d10 >= IGNITION_TEMP_D10 {
            cell.matter = if cell.matter == CosmoMatter::Timber {
                CosmoMatter::CharredWood
            } else {
                CosmoMatter::Ash
            };
            cell.fluid_amount = 0;
            cell.temp_d10 = 4200;
            self.write_raw(wx, wy, cell);
            let above = self.get(wx, wy - 1);
            if above.matter == CosmoMatter::Air {
                self.write_raw(wx, wy - 1, LivingCell::from_matter(CosmoMatter::Smoke));
            }
            stats.ignitions += 1;
            self.wake_neighbors(wx, wy);
            return;
        }

        // 2. Heat conduction (integer discrete diffusion)
        let mut sum_t = i32::from(cell.temp_d10) * 4;
        let mut count_t = 4i32;
        for (dx, dy) in [(0, -1), (0, 1), (-1, 0), (1, 0)] {
            let n = self.get(wx + dx, wy + dy);
            sum_t += i32::from(n.temp_d10);
            count_t += 1;
        }
        let target_t = (sum_t / count_t) as i16;
        if target_t != cell.temp_d10 && cell.matter != CosmoMatter::Lava {
            cell.temp_d10 += (target_t - cell.temp_d10).signum()
                * ((target_t - cell.temp_d10).abs() / 2).max(1);
            self.write_raw(wx, wy, cell);
            if (cell.temp_d10 - AMBIENT_TEMP_D10).abs() > 80 {
                self.wake_neighbors(wx, wy);
            }
        }

        // 3. Ice freeze/melt hysteresis
        if cell.matter == CosmoMatter::Water
            && cell.fluid_amount >= FLUID_FULL / 2
            && cell.temp_d10 <= FREEZE_TEMP_D10
        {
            cell.matter = CosmoMatter::Ice;
            cell.fluid_amount = 0;
            self.write_raw(wx, wy, cell);
            stats.phase_changes += 1;
            self.wake_neighbors(wx, wy);
            return;
        }
        if cell.matter == CosmoMatter::Ice && cell.temp_d10 >= MELT_TEMP_D10 {
            cell.matter = CosmoMatter::Water;
            cell.fluid_amount = FLUID_FULL;
            self.write_raw(wx, wy, cell);
            stats.phase_changes += 1;
            self.wake_neighbors(wx, wy);
            return;
        }

        // 4. Granular falling (Sand, Silt, Ash, Gravel with arch jamming)
        if cell.matter.is_granular() {
            let below = self.get(wx, wy + 1);
            if below.matter == CosmoMatter::Air || below.matter == CosmoMatter::Steam || below.matter == CosmoMatter::Smoke {
                self.write_raw(wx, wy + 1, cell);
                self.write_raw(wx, wy, LivingCell::default());
                self.wake_neighbors(wx, wy);
                self.wake_neighbors(wx, wy + 1);
                stats.granular_moves += 1;
                return;
            }
            // Sand sinks cleanly through water (buoyancy swap)
            if below.matter == CosmoMatter::Water {
                self.write_raw(wx, wy + 1, cell);
                self.write_raw(wx, wy, below);
                self.wake_neighbors(wx, wy);
                self.wake_neighbors(wx, wy + 1);
                stats.granular_moves += 1;
                return;
            }
            // Gravel arch jam: only slides diagonally if NOT supported on both lower sides
            let dl = self.get(wx - 1, wy + 1);
            let dr = self.get(wx + 1, wy + 1);
            let dl_open = dl.matter == CosmoMatter::Air;
            let dr_open = dr.matter == CosmoMatter::Air;
            let can_talus = cell.matter != CosmoMatter::Gravel || (dl_open ^ dr_open);
            if can_talus {
                let first_left = ((wx ^ wy) as u64 ^ tick) & 1 == 0;
                let order = if first_left { [-1, 1] } else { [1, -1] };
                for dx in order {
                    let diag = self.get(wx + dx, wy + 1);
                    let side = self.get(wx + dx, wy);
                    if diag.matter == CosmoMatter::Air && side.matter == CosmoMatter::Air {
                        self.write_raw(wx + dx, wy + 1, cell);
                        self.write_raw(wx, wy, LivingCell::default());
                        self.wake_neighbors(wx, wy);
                        self.wake_neighbors(wx + dx, wy + 1);
                        stats.granular_moves += 1;
                        return;
                    }
                }
            }
            return;
        }

        // 5. Fluid dynamics (Water & Lava)
        if cell.matter == CosmoMatter::Water || cell.matter == CosmoMatter::Lava {
            if cell.fluid_amount == 0 {
                self.write_raw(wx, wy, LivingCell::default());
                return;
            }
            let is_lava = cell.matter == CosmoMatter::Lava;
            // Lava moves slower (viscous)
            if is_lava && (tick & 1) != 0 {
                self.mark_dirty(wx, wy);
                return;
            }

            // Water + Lava quenching reaction!
            for (dx, dy) in [(0, 1), (-1, 0), (1, 0), (0, -1)] {
                let n = self.get(wx + dx, wy + dy);
                if (is_lava && n.matter == CosmoMatter::Water)
                    || (!is_lava && n.matter == CosmoMatter::Lava)
                {
                    let (lx, ly, lava_amt) = if is_lava {
                        (wx, wy, cell.fluid_amount)
                    } else {
                        (wx + dx, wy + dy, n.fluid_amount)
                    };
                    let formed = if lava_amt >= 500 {
                        CosmoMatter::Obsidian
                    } else {
                        CosmoMatter::Stone
                    };
                    let mut rock = LivingCell::from_matter(formed);
                    rock.temp_d10 = 1800;
                    self.write_raw(lx, ly, rock);
                    let (tx, ty) = if is_lava { (wx + dx, wy + dy) } else { (wx, wy) };
                    let mut water_cell = self.get(tx, ty);
                    water_cell.fluid_amount = water_cell.fluid_amount.saturating_sub(500);
                    if water_cell.fluid_amount == 0 {
                        water_cell = LivingCell::from_matter(CosmoMatter::Steam);
                    }
                    self.write_raw(tx, ty, water_cell);
                    let above = self.get(lx, ly - 1);
                    if above.matter == CosmoMatter::Air {
                        self.write_raw(lx, ly - 1, LivingCell::from_matter(CosmoMatter::Steam));
                    }
                    stats.reactions += 1;
                    self.wake_neighbors(lx, ly);
                    self.wake_neighbors(tx, ty);
                    return;
                }
            }

            // Downward gravity flow + waterfall classification & erosion
            let mut below = self.get(wx, wy + 1);
            if below.matter == CosmoMatter::Air || (below.matter == cell.matter && below.fluid_amount < FLUID_FULL) {
                let cap = if below.matter == CosmoMatter::Air {
                    FLUID_FULL
                } else {
                    FLUID_FULL - below.fluid_amount
                };
                let move_amt = cell.fluid_amount.min(cap).min(if is_lava { 250 } else { FLUID_FULL });
                if move_amt > 0 {
                    below.matter = cell.matter;
                    below.fluid_amount += move_amt;
                    below.temp_d10 = cell.temp_d10;
                    below.water_head = cell.water_head.saturating_add(1);
                    if !is_lava {
                        below.flags |= CELL_FLAG_WATERFALL;
                    }
                    cell.fluid_amount -= move_amt;
                    if cell.fluid_amount == 0 {
                        cell = LivingCell::default();
                    }
                    self.write_raw(wx, wy, cell);
                    self.write_raw(wx, wy + 1, below);
                    stats.fluid_transfers += 1;
                    self.wake_neighbors(wx, wy);
                    self.wake_neighbors(wx, wy + 1);

                    // Localized waterfall erosion on unprotected soft banks
                    if !is_lava && (tick % 16 == 0) {
                        for dx in [-1, 1] {
                            let mut bank = self.get(wx + dx, wy + 1);
                            if bank.matter.props().erodibility >= 220 && !bank.is_protected() {
                                bank.matter = CosmoMatter::Air;
                                bank.fluid_amount = 0;
                                self.write_raw(wx + dx, wy + 1, bank);
                                stats.erosions += 1;
                                self.wake_neighbors(wx + dx, wy + 1);
                            }
                        }
                    }
                    return;
                }
            } else if !is_lava && (cell.flags & CELL_FLAG_WATERFALL) != 0 {
                cell.flags &= !CELL_FLAG_WATERFALL;
                self.write_raw(wx, wy, cell);
            }

            // Lateral leveling (and moisture seepage into adjacent soil)
            let max_step = if is_lava { 125u16 } else { 333u16 };
            for dx in [-1, 1] {
                let mut side = self.get(wx + dx, wy);
                if side.matter == CosmoMatter::Air || (side.matter == cell.matter && side.fluid_amount + 2 < cell.fluid_amount) {
                    let s_amt = if side.matter == CosmoMatter::Air { 0 } else { side.fluid_amount };
                    let diff = (cell.fluid_amount.saturating_sub(s_amt)) / 2;
                    let transfer = diff.min(max_step);
                    if transfer > 0 {
                        side.matter = cell.matter;
                        side.fluid_amount = s_amt + transfer;
                        side.temp_d10 = cell.temp_d10;
                        side.water_head = cell.water_head.saturating_sub(1);
                        cell.fluid_amount -= transfer;
                        self.write_raw(wx + dx, wy, side);
                        self.write_raw(wx, wy, if cell.fluid_amount == 0 { LivingCell::default() } else { cell });
                        stats.fluid_transfers += 1;
                        self.wake_neighbors(wx, wy);
                        self.wake_neighbors(wx + dx, wy);
                        if cell.fluid_amount == 0 {
                            return;
                        }
                    }
                } else if !is_lava
                    && matches!(side.matter, CosmoMatter::Topsoil | CosmoMatter::Loam | CosmoMatter::Soil)
                    && side.moisture < 240
                {
                    side.moisture = side.moisture.saturating_add(16);
                    self.write_raw(wx + dx, wy, side);
                    self.mark_dirty(wx + dx, wy);
                }
            }

            // Hydrostatic communicating-vessel equalization: push water upward when pressure head > 1
            if !is_lava && cell.fluid_amount == FLUID_FULL && cell.water_head > 1 {
                let mut above = self.get(wx, wy - 1);
                if above.matter == CosmoMatter::Air || (above.matter == CosmoMatter::Water && above.fluid_amount < FLUID_FULL) {
                    let lift = (cell.water_head.min(200)).min(cell.fluid_amount / 4);
                    if lift > 0 && (above.matter == CosmoMatter::Air || above.fluid_amount + lift <= FLUID_FULL) {
                        above.matter = CosmoMatter::Water;
                        above.fluid_amount = if above.matter == CosmoMatter::Water {
                            above.fluid_amount + lift
                        } else {
                            lift
                        };
                        above.water_head = cell.water_head.saturating_sub(1);
                        cell.fluid_amount -= lift;
                        self.write_raw(wx, wy, cell);
                        self.write_raw(wx, wy - 1, above);
                        stats.fluid_transfers += 1;
                        self.wake_neighbors(wx, wy - 1);
                    }
                }
            }
            return;
        }

        // 6. Rising gas dissipation (Steam / Smoke)
        if matches!(cell.matter, CosmoMatter::Steam | CosmoMatter::Smoke) {
            let above = self.get(wx, wy - 1);
            if above.matter == CosmoMatter::Air {
                self.write_raw(wx, wy - 1, cell);
                self.write_raw(wx, wy, LivingCell::default());
                self.mark_dirty(wx, wy - 1);
            } else if tick % 20 == 0 {
                self.write_raw(wx, wy, LivingCell::default());
            }
            return;
        }

        // 7. Vegetation growth & untouched crystal resource regeneration
        if tick % 30 == 0
            && matches!(cell.matter, CosmoMatter::Topsoil | CosmoMatter::Loam)
            && cell.moisture >= 100
            && cell.temp_d10 >= 50
            && cell.temp_d10 <= 450
            && cell.vegetation < 255
        {
            cell.vegetation = cell.vegetation.saturating_add(5);
            self.write_raw(wx, wy, cell);
            stats.growth_events += 1;
            self.mark_dirty(wx, wy);
        } else if tick % 120 == 0
            && cell.matter == CosmoMatter::CrystalHost
            && !cell.is_player_touched()
            && cell.vegetation < 255
        {
            cell.vegetation = cell.vegetation.saturating_add(1);
            self.write_raw(wx, wy, cell);
            stats.growth_events += 1;
        }
    }

    fn write_raw(&mut self, wx: i32, wy: i32, cell: LivingCell) {
        let (ck, lx, ly) = Self::world_to_chunk(wx, wy);
        let chunk = self
            .chunks
            .entry(ck)
            .or_insert_with(|| LivingChunk::new(ck.0, ck.1));
        let idx = LivingChunk::cell_idx(lx, ly);
        chunk.cells[idx] = cell;
        chunk.mark_dirty_idx(idx);
    }

    fn mark_dirty(&mut self, wx: i32, wy: i32) {
        let (ck, lx, ly) = Self::world_to_chunk(wx, wy);
        if let Some(chunk) = self.chunks.get_mut(&ck) {
            chunk.mark_dirty_idx(LivingChunk::cell_idx(lx, ly));
        }
    }

    /// Encode sparse loaded chunks into `ELT1` binary format.
    pub fn save_bytes(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(12 + self.chunks.len() * (12 + LIVING_CHUNK_CELLS * 8));
        out.extend_from_slice(b"ELT1");
        out.extend_from_slice(&1u32.to_le_bytes());
        out.extend_from_slice(&(self.chunks.len() as u32).to_le_bytes());
        for (&(cx, cy), chunk) in &self.chunks {
            out.extend_from_slice(&cx.to_le_bytes());
            out.extend_from_slice(&cy.to_le_bytes());
            out.push(u8::from(chunk.active));
            out.extend_from_slice(&[0u8; 3]);
            for cell in &chunk.cells {
                out.push(cell.matter as u8);
                out.push(cell.moisture);
                out.push(cell.vegetation);
                out.push(cell.flags);
                out.extend_from_slice(&cell.fluid_amount.to_le_bytes());
                out.extend_from_slice(&cell.temp_d10.to_le_bytes());
            }
        }
        out
    }

    /// Decode `ELT1` sparse chunks with strict validation.
    pub fn load_bytes(bytes: &[u8], max_dirty_chunks_per_tick: usize) -> Result<Self, &'static str> {
        if bytes.len() < 12 || &bytes[0..4] != b"ELT1" {
            return Err("invalid ELT1 magic");
        }
        let ver = u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]);
        if ver != 1 {
            return Err("unsupported ELT1 version");
        }
        let count = u32::from_le_bytes([bytes[8], bytes[9], bytes[10], bytes[11]]) as usize;
        let rec = 12 + LIVING_CHUNK_CELLS * 8;
        let expected = count
            .checked_mul(rec)
            .and_then(|n| n.checked_add(12))
            .ok_or("ELT1 size overflow")?;
        if bytes.len() != expected {
            return Err("ELT1 byte length mismatch");
        }
        let mut world = Self::new(max_dirty_chunks_per_tick);
        let mut off = 12;
        for _ in 0..count {
            let cx = i32::from_le_bytes([bytes[off], bytes[off + 1], bytes[off + 2], bytes[off + 3]]);
            let cy = i32::from_le_bytes([bytes[off + 4], bytes[off + 5], bytes[off + 6], bytes[off + 7]]);
            let active = bytes[off + 8] != 0;
            off += 12;
            let mut chunk = LivingChunk::new(cx, cy);
            chunk.active = active;
            for cell in &mut chunk.cells {
                let matter = CosmoMatter::from_u8(bytes[off]).ok_or("unknown ELT1 matter id")?;
                let moisture = bytes[off + 1];
                let vegetation = bytes[off + 2];
                let flags = bytes[off + 3];
                let fluid_amount = u16::from_le_bytes([bytes[off + 4], bytes[off + 5]]);
                let temp_d10 = i16::from_le_bytes([bytes[off + 6], bytes[off + 7]]);
                off += 8;
                *cell = LivingCell {
                    matter,
                    fluid_amount,
                    temp_d10,
                    moisture,
                    vegetation,
                    water_head: 0,
                    flags,
                };
            }
            if active {
                chunk.mark_all_dirty();
            }
            world.chunks.insert((cx, cy), chunk);
        }
        Ok(world)
    }
}
