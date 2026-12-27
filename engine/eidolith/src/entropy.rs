//! ENTROPY — Coupled multi-physics environmental simulation extending
//! BIOSPHERE II and Living Terrain for EIDOLITH v0.6.0 AION.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.
//!
//! Explicit fixed-point units (exact integer accounting, zero rounding drift):
//! - `elevation_cm`: centimeters (`i32`)
//! - `water_mu`, `lava_mu`, `ice_mu`, `sediment_suspended_mu`, `erodible_mass_mu`, `deposited_sediment_mu`: milli-units (`u32`)
//! - `temp_d10`: tenths of degree Celsius (`i16`, `200 == 20.0 C`, freeze `<= -20`, melt `>= +30`)
//! - `soil_moisture_mu`, `fuel_mu`, `vegetation_mu`, `durability`, `influence_fields`: `0..=1000` (`u16`)
//!
//! 8-stage fixed update order per tick:
//! 1. Reconcile buffered cross-region edge fluxes & sources/sinks.
//! 2. Fluid flow & hydrostatic pressure equalization (connected chambers / U-tubes).
//! 3. Erosion & sediment transport (conserves erodible solid + suspended + deposited).
//! 4. Heat transfer, freeze/thaw hysteresis & evaporation.
//! 5. Ignition & fire spread (halts at firebreaks & saturated ground; degrades durability).
//! 6. Material durability & bounded structural support collapse cascades.
//! 7. Soil moisture infiltration & vegetation growth/wilt response.
//! 8. Configurable competing influence fields (neutral, zero game-specific lore).

#![forbid(unsafe_code)]

use crate::hyperion::HyperionExecutor;
use crate::nexus::{crc32_ieee, fnv1a_mix};
use std::collections::{BTreeMap, VecDeque};
use std::fmt;

pub const ENTROPY_MAGIC: &[u8; 4] = b"ENT1";
pub const ENTROPY_CODEC_VERSION: u16 = 1;
pub const ENTROPY_MAX_BYTES: usize = 32 * 1024 * 1024;
pub const ENTROPY_REGION_SIDE: i32 = 16;
pub const ENTROPY_MAX_CELLS: usize = 65_536;
pub const ENTROPY_FREEZE_D10: i16 = -20;
pub const ENTROPY_MELT_D10: i16 = 30;
pub const ENTROPY_EVAP_D10: i16 = 600;
pub const ENTROPY_IGNITE_D10: i16 = 2200;
pub const ENTROPY_SATURATED_MOISTURE: u16 = 500;

/// Explicit geometry interpretation rules (no silent side-view vs top-down conflation).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum EntropyGeometry {
    TopDownPlanar = 0,
    SideViewVertical = 1,
}

/// Inactive/unloaded boundary policy keeping conservation exact.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum EdgePolicy {
    ClosedReflective = 0,
    BufferedMailbox = 1,
    OpenDrain = 2,
}

/// Generic physical material classes (zero game-specific factions or items).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[repr(u8)]
pub enum EntropyMaterial {
    Air = 0,
    Soil = 1,
    Stone = 2,
    Timber = 3,
    Sand = 4,
    Rubble = 5,
    FirebreakStone = 6,
    Bedrock = 7,
}

impl EntropyMaterial {
    pub const fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::Air),
            1 => Some(Self::Soil),
            2 => Some(Self::Stone),
            3 => Some(Self::Timber),
            4 => Some(Self::Sand),
            5 => Some(Self::Rubble),
            6 => Some(Self::FirebreakStone),
            7 => Some(Self::Bedrock),
            _ => None,
        }
    }

    pub const fn is_solid(self) -> bool {
        !matches!(self, Self::Air)
    }

    pub const fn is_erodible(self) -> bool {
        matches!(self, Self::Soil | Self::Sand | Self::Rubble)
    }

    pub const fn is_flammable(self) -> bool {
        matches!(self, Self::Timber | Self::Soil)
    }

    pub const fn is_foundation(self) -> bool {
        matches!(self, Self::Bedrock | Self::Stone | Self::FirebreakStone)
    }
}

/// Single deterministic cell in the coupled environmental grid.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct EntropyCell {
    pub elevation_cm: i32,
    pub water_mu: u32,
    pub lava_mu: u32,
    pub ice_mu: u32,
    pub pressure_head: i32,
    pub temp_d10: i16,
    pub erodible_mass_mu: u32,
    pub sediment_suspended_mu: u32,
    pub deposited_sediment_mu: u32,
    pub soil_moisture_mu: u16,
    pub fuel_mu: u16,
    pub vegetation_mu: u16,
    pub durability: u16,
    pub material: EntropyMaterial,
    pub burning: bool,
    pub is_pillar: bool,
    pub ceiling_connected: bool,
    pub conduit_group: u16, // non-zero connects pressurized chambers / U-tubes
    pub influence_fields: [u16; 4],
}

impl Default for EntropyCell {
    fn default() -> Self {
        Self {
            elevation_cm: 0,
            water_mu: 0,
            lava_mu: 0,
            ice_mu: 0,
            pressure_head: 0,
            temp_d10: 200,
            erodible_mass_mu: 0,
            sediment_suspended_mu: 0,
            deposited_sediment_mu: 0,
            soil_moisture_mu: 250,
            fuel_mu: 0,
            vegetation_mu: 0,
            durability: 1000,
            material: EntropyMaterial::Air,
            burning: false,
            is_pillar: false,
            ceiling_connected: false,
            conduit_group: 0,
            influence_fields: [0; 4],
        }
    }
}

impl EntropyCell {
    pub fn total_h2o(&self) -> u64 {
        u64::from(self.water_mu) + u64::from(self.ice_mu)
    }

    pub fn total_sediment(&self) -> u64 {
        u64::from(self.erodible_mass_mu)
            + u64::from(self.sediment_suspended_mu)
            + u64::from(self.deposited_sediment_mu)
    }
}

/// Generic competing influence field parameters (zero game lore/faction names).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct FieldConfig {
    pub diffusion_permille: u16,
    pub decay_permille: u16,
    /// `opposition_weights[j]` governs neutralization when this channel overlaps channel `j`.
    pub opposition_weights: [u16; 4],
}

impl Default for FieldConfig {
    fn default() -> Self {
        Self {
            diffusion_permille: 120,
            decay_permille: 0,
            opposition_weights: [0, 500, 0, 0],
        }
    }
}

/// Exact integer conservation ledger covering water, ice, evaporation, sediment & fields.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct EntropyLedger {
    pub initial_h2o_mu: u64,
    pub h2o_added_mu: u64,
    pub evaporated_mu: u64,
    pub drained_h2o_mu: u64,
    pub initial_sediment_mu: u64,
    pub sediment_added_mu: u64,
    pub field_neutralized_total: u64,
    pub structural_collapses: u64,
    pub fires_ignited: u64,
    pub freeze_events: u64,
    pub thaw_events: u64,
    pub pending_edge_flux_h2o: u64,
}

impl EntropyLedger {
    pub fn expected_h2o_mu(&self) -> i128 {
        i128::from(self.initial_h2o_mu)
            + i128::from(self.h2o_added_mu)
            - i128::from(self.evaporated_mu)
            - i128::from(self.drained_h2o_mu)
            - i128::from(self.pending_edge_flux_h2o)
    }

    pub fn expected_sediment_mu(&self) -> u64 {
        self.initial_sediment_mu.saturating_add(self.sediment_added_mu)
    }
}

/// Errors returned by ENTROPY validation and `ENT1` codec.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EntropyError {
    InvalidDimensions,
    OutOfBounds,
    InvalidCodec,
    UnsupportedVersion,
    Truncated,
    Oversized,
    ChecksumMismatch,
    WorkerFailure,
}

impl fmt::Display for EntropyError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{:?}", self)
    }
}

impl std::error::Error for EntropyError {}

/// Multi-physics coupled environmental simulation world.
pub struct EntropyWorld {
    width: i32,
    height: i32,
    geometry: EntropyGeometry,
    edge_policy: EdgePolicy,
    tick: u64,
    max_cascade_cells_per_tick: usize,
    cells: Vec<EntropyCell>,
    field_configs: [FieldConfig; 4],
    pending_cascade_queue: VecDeque<(i32, i32)>,
    buffered_edge_flux: BTreeMap<(i32, i32), i64>,
    pub ledger: EntropyLedger,
}

impl EntropyWorld {
    pub fn new(
        width: i32,
        height: i32,
        geometry: EntropyGeometry,
        edge_policy: EdgePolicy,
        max_cascade_cells_per_tick: usize,
    ) -> Result<Self, EntropyError> {
        if width <= 0 || height <= 0 {
            return Err(EntropyError::InvalidDimensions);
        }
        let total = (width as usize)
            .checked_mul(height as usize)
            .ok_or(EntropyError::InvalidDimensions)?;
        if total > ENTROPY_MAX_CELLS {
            return Err(EntropyError::InvalidDimensions);
        }
        let mut fc = [FieldConfig::default(); 4];
        fc[0].opposition_weights = [0, 500, 0, 0];
        fc[1].opposition_weights = [500, 0, 0, 0];
        fc[2].opposition_weights = [0, 0, 0, 500];
        fc[3].opposition_weights = [0, 0, 500, 0];
        Ok(Self {
            width,
            height,
            geometry,
            edge_policy,
            tick: 0,
            max_cascade_cells_per_tick: max_cascade_cells_per_tick.max(1),
            cells: vec![EntropyCell::default(); total],
            field_configs: fc,
            pending_cascade_queue: VecDeque::new(),
            buffered_edge_flux: BTreeMap::new(),
            ledger: EntropyLedger::default(),
        })
    }

    pub fn dimensions(&self) -> (i32, i32) {
        (self.width, self.height)
    }

    pub fn geometry(&self) -> EntropyGeometry {
        self.geometry
    }

    pub fn edge_policy(&self) -> EdgePolicy {
        self.edge_policy
    }

    pub fn tick(&self) -> u64 {
        self.tick
    }

    pub fn pending_cascade_len(&self) -> usize {
        self.pending_cascade_queue.len()
    }

    pub fn set_field_config(&mut self, channel: usize, cfg: FieldConfig) {
        if channel < 4 {
            self.field_configs[channel] = cfg;
        }
    }

    pub fn in_bounds(&self, x: i32, y: i32) -> bool {
        x >= 0 && x < self.width && y >= 0 && y < self.height
    }

    #[inline]
    fn idx(&self, x: i32, y: i32) -> usize {
        (y as usize) * (self.width as usize) + (x as usize)
    }

    pub fn get_cell(&self, x: i32, y: i32) -> Option<EntropyCell> {
        self.in_bounds(x, y).then(|| self.cells[self.idx(x, y)])
    }

    pub fn set_cell(&mut self, x: i32, y: i32, cell: EntropyCell) -> Result<(), EntropyError> {
        if !self.in_bounds(x, y) {
            return Err(EntropyError::OutOfBounds);
        }
        let i = self.idx(x, y);
        let old = self.cells[i];
        let new_h2o = cell.total_h2o();
        let old_h2o = old.total_h2o();
        if new_h2o >= old_h2o {
            self.ledger.initial_h2o_mu = self.ledger.initial_h2o_mu.saturating_add(new_h2o - old_h2o);
        } else {
            self.ledger.drained_h2o_mu = self.ledger.drained_h2o_mu.saturating_add(old_h2o - new_h2o);
        }
        let new_sed = cell.total_sediment();
        let old_sed = old.total_sediment();
        if new_sed >= old_sed {
            self.ledger.initial_sediment_mu =
                self.ledger.initial_sediment_mu.saturating_add(new_sed - old_sed);
        } else {
            self.ledger.initial_sediment_mu =
                self.ledger.initial_sediment_mu.saturating_sub(old_sed - new_sed);
        }
        self.cells[i] = cell;
        Ok(())
    }

    pub fn inject_field(&mut self, x: i32, y: i32, channel: usize, value: u16) -> Result<(), EntropyError> {
        if channel >= 4 || !self.in_bounds(x, y) {
            return Err(EntropyError::OutOfBounds);
        }
        let i = self.idx(x, y);
        self.cells[i].influence_fields[channel] =
            self.cells[i].influence_fields[channel].saturating_add(value).min(1000);
        Ok(())
    }

    pub fn queue_edge_flux(&mut self, x: i32, y: i32, amount: u32) {
        *self.buffered_edge_flux.entry((x, y)).or_insert(0) += i64::from(amount);
        self.ledger.pending_edge_flux_h2o =
            self.ledger.pending_edge_flux_h2o.saturating_add(u64::from(amount));
    }

    pub fn total_h2o_mu(&self) -> u64 {
        self.cells.iter().map(|c| c.total_h2o()).sum()
    }

    pub fn total_sediment_mu(&self) -> u64 {
        self.cells.iter().map(|c| c.total_sediment()).sum()
    }

    pub fn tracked_bytes(&self) -> usize {
        self.cells.capacity() * std::mem::size_of::<EntropyCell>()
            + self.pending_cascade_queue.capacity() * std::mem::size_of::<(i32, i32)>()
    }

    /// Remove structural support or damage a cell and enqueue neighbors for bounded collapse.
    pub fn damage_cell(&mut self, x: i32, y: i32, dmg: u16) {
        if !self.in_bounds(x, y) {
            return;
        }
        let i = self.idx(x, y);
        self.cells[i].durability = self.cells[i].durability.saturating_sub(dmg);
        if self.cells[i].durability == 0 && self.cells[i].material.is_solid() {
            self.cells[i].material = EntropyMaterial::Air;
            self.cells[i].is_pillar = false;
            self.cells[i].fuel_mu = 0;
            self.enqueue_cascade_neighbors(x, y);
        }
    }

    fn enqueue_cascade_neighbors(&mut self, x: i32, y: i32) {
        for &(dx, dy) in &[(0, -1), (0, 1), (-1, 0), (1, 0)] {
            let nx = x + dx;
            let ny = y + dy;
            if self.in_bounds(nx, ny) {
                let pt = (nx, ny);
                if !self.pending_cascade_queue.contains(&pt) {
                    self.pending_cascade_queue.push_back(pt);
                }
            }
        }
    }

    /// Execute one deterministic 8-stage coupled physics tick.
    /// Optional `HyperionExecutor` accelerates read-only flux evaluation identically across `1/2/4/8` workers.
    pub fn step_tick(&mut self, executor: Option<&mut HyperionExecutor>) -> Result<(), EntropyError> {
        self.tick = self.tick.saturating_add(1);
        let w = self.width;
        let h = self.height;

        // Stage 1: Reconcile buffered cross-region edge fluxes.
        let pending = std::mem::take(&mut self.buffered_edge_flux);
        for ((x, y), amt) in pending {
            if amt > 0 && self.in_bounds(x, y) {
                let i = self.idx(x, y);
                self.cells[i].water_mu = self.cells[i].water_mu.saturating_add(amt as u32);
                self.ledger.pending_edge_flux_h2o =
                    self.ledger.pending_edge_flux_h2o.saturating_sub(amt as u64);
            }
        }

        // Snapshot double buffer for exact order-independence & parallel safety.
        let snap = self.cells.clone();

        // Stage 2: Fluid flow & connected-chamber hydrostatic pressure equalization.
        let row_indices: Vec<usize> = (0..(h as usize)).collect();
        let snap_arc: std::sync::Arc<[EntropyCell]> = snap.clone().into();
        let geom = self.geometry;
        let edge_pol = self.edge_policy;

        let compute_row = move |_idx: usize, row: &usize| -> Vec<(usize, usize, i64, u32)> {
            let y = *row as i32;
            let mut out = Vec::new();
            for x in 0..w {
                let i = (y as usize) * (w as usize) + (x as usize);
                let c = snap_arc[i];
                if c.water_mu == 0 {
                    continue;
                }
                let my_head = c.elevation_cm.saturating_mul(10) + c.water_mu as i32;
                let mut targets: Vec<(usize, i32)> = Vec::new();
                for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
                    let nx = x + dx;
                    let ny = y + dy;
                    if nx < 0 || nx >= w || ny < 0 || ny >= h {
                        if edge_pol == EdgePolicy::OpenDrain {
                            out.push((i, usize::MAX, -i64::from((c.water_mu / 8).max(1)), 0));
                        }
                        continue;
                    }
                    let ni = (ny as usize) * (w as usize) + (nx as usize);
                    let nb = snap_arc[ni];
                    if geom == EntropyGeometry::SideViewVertical && nb.material.is_solid() && nb.conduit_group == 0 {
                        continue;
                    }
                    let n_head = nb.elevation_cm.saturating_mul(10) + nb.water_mu as i32;
                    if my_head - n_head >= 2 {
                        targets.push((ni, my_head - n_head));
                    }
                }
                // Connected pressurized chambers (U-tube equalization across conduit_group).
                if c.conduit_group != 0 {
                    for (ni, nb) in snap_arc.iter().enumerate() {
                        if ni != i && nb.conduit_group == c.conduit_group {
                            let n_head = nb.elevation_cm.saturating_mul(10) + nb.water_mu as i32;
                            if my_head - n_head >= 2 && !targets.iter().any(|&(ti, _)| ti == ni) {
                                targets.push((ni, my_head - n_head));
                            }
                        }
                    }
                }
                if !targets.is_empty() {
                    let min_diff = targets.iter().map(|t| t.1).min().unwrap_or(0);
                    let n_cnt = targets.len() as i32;
                    // Integer remainder remains in source cell -> exact conservation!
                    let max_send = (c.water_mu / 4).max(1);
                    let eq = ((min_diff / (n_cnt + 1)).max(1)) as u32;
                    let per = (max_send / (targets.len() as u32)).max(1).min(eq);
                    let mut sent_total = 0u32;
                    for (ni, _) in targets {
                        if sent_total.saturating_add(per) > c.water_mu {
                            break;
                        }
                        out.push((i, ni, i64::from(per), per));
                        sent_total = sent_total.saturating_add(per);
                    }
                }
            }
            out
        };

        let row_fluxes = if let Some(exec) = executor {
            exec.map_indexed_deterministic(&row_indices, 4, move |idx, r| compute_row(idx, r))
                .map_err(|_| EntropyError::WorkerFailure)?
        } else {
            row_indices
                .iter()
                .enumerate()
                .map(|(idx, r)| compute_row(idx, r))
                .collect()
        };

        // Accumulate flux deterministically without exceeding source cell water.
        let mut water_flux_mag = vec![0u32; self.cells.len()];
        let mut out_used = vec![0u32; self.cells.len()];
        for row_vec in row_fluxes {
            for (src, dst, delta, mag) in row_vec {
                if dst == usize::MAX {
                    let drain = (-delta).max(0) as u32;
                    let avail = self.cells[src].water_mu.saturating_sub(0);
                    let actual = drain.min(avail);
                    self.cells[src].water_mu -= actual;
                    self.ledger.drained_h2o_mu =
                        self.ledger.drained_h2o_mu.saturating_add(u64::from(actual));
                } else {
                    let avail = snap[src].water_mu.saturating_sub(out_used[src]);
                    let send = (delta.max(0) as u32).min(avail);
                    if send > 0 {
                        out_used[src] += send;
                        self.cells[src].water_mu -= send;
                        self.cells[dst].water_mu += send;
                        water_flux_mag[src] = water_flux_mag[src].saturating_add(mag);
                        water_flux_mag[dst] = water_flux_mag[dst].saturating_add(mag);
                    }
                }
            }
        }
        // Refresh pressure heads.
        for c in &mut self.cells {
            c.pressure_head = c.elevation_cm.saturating_mul(10) + c.water_mu as i32;
        }

        // Stage 3: Erosion & sediment transport (exact integer conservation).
        let len = self.cells.len();
        for i in 0..len {
            let flux = water_flux_mag[i];
            if flux >= 20 && self.cells[i].material.is_erodible() && self.cells[i].erodible_mass_mu > 0 {
                let erode = (flux / 10).min(self.cells[i].erodible_mass_mu);
                self.cells[i].erodible_mass_mu -= erode;
                self.cells[i].sediment_suspended_mu =
                    self.cells[i].sediment_suspended_mu.saturating_add(erode);
                self.cells[i].elevation_cm = self.cells[i].elevation_cm.saturating_sub((erode / 10) as i32);
                self.cells[i].durability = self.cells[i].durability.saturating_sub((erode / 5) as u16);
                // Move fraction of suspended sediment downstream to lower neighbor with water.
                if let Some(low_ni) = self.lowest_wet_neighbor(i) {
                    let carry = self.cells[i].sediment_suspended_mu / 2;
                    if carry > 0 {
                        self.cells[i].sediment_suspended_mu -= carry;
                        self.cells[low_ni].sediment_suspended_mu += carry;
                    }
                }
            } else if flux < 10 && self.cells[i].sediment_suspended_mu > 0 {
                let dep = (self.cells[i].sediment_suspended_mu / 2).max(1);
                self.cells[i].sediment_suspended_mu -= dep;
                self.cells[i].deposited_sediment_mu =
                    self.cells[i].deposited_sediment_mu.saturating_add(dep);
            }
        }

        // Stage 4: Heat transfer, freeze/thaw hysteresis & evaporation.
        let temp_snap: Vec<i16> = self.cells.iter().map(|c| c.temp_d10).collect();
        for y in 0..h {
            for x in 0..w {
                let i = self.idx(x, y);
                let mut sum = i32::from(temp_snap[i]) * 4;
                let mut cnt = 4i32;
                for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
                    let nx = x + dx;
                    let ny = y + dy;
                    if self.in_bounds(nx, ny) {
                        sum += i32::from(temp_snap[self.idx(nx, ny)]);
                        cnt += 1;
                    }
                }
                let avg = (sum / cnt) as i16;
                let c = &mut self.cells[i];
                if !c.burning {
                    c.temp_d10 = c.temp_d10 + (avg - c.temp_d10) / 2;
                }
                // Freeze / thaw exact integer exchange between water_mu and ice_mu.
                if c.temp_d10 <= ENTROPY_FREEZE_D10 && c.water_mu > 0 {
                    let freeze = (c.water_mu / 2).max(1);
                    c.water_mu -= freeze;
                    c.ice_mu += freeze;
                    self.ledger.freeze_events = self.ledger.freeze_events.saturating_add(1);
                } else if c.temp_d10 >= ENTROPY_MELT_D10 && c.ice_mu > 0 {
                    let melt = (c.ice_mu / 2).max(1);
                    c.ice_mu -= melt;
                    c.water_mu += melt;
                    self.ledger.thaw_events = self.ledger.thaw_events.saturating_add(1);
                }
                // Evaporation sink (explicitly accounted in ledger!).
                if c.temp_d10 >= ENTROPY_EVAP_D10 && c.water_mu > 0 {
                    let evap = ((c.temp_d10 - ENTROPY_EVAP_D10) as u32 / 100 + 1).min(c.water_mu);
                    c.water_mu -= evap;
                    c.soil_moisture_mu = c.soil_moisture_mu.saturating_add(evap.min(10) as u16).min(1000);
                    self.ledger.evaporated_mu =
                        self.ledger.evaporated_mu.saturating_add(u64::from(evap));
                }
            }
        }

        // Stage 5: Ignition & fire spread (halts at firebreaks & saturated ground).
        let fire_snap: Vec<bool> = self.cells.iter().map(|c| c.burning).collect();
        let mut to_ignite = Vec::new();
        for y in 0..h {
            for x in 0..w {
                let i = self.idx(x, y);
                let c = self.cells[i];
                if fire_snap[i] {
                    for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
                        let nx = x + dx;
                        let ny = y + dy;
                        if !self.in_bounds(nx, ny) {
                            continue;
                        }
                        let ni = self.idx(nx, ny);
                        let nb = self.cells[ni];
                        if nb.material != EntropyMaterial::FirebreakStone
                            && !nb.burning
                            && nb.fuel_mu >= 10
                            && nb.water_mu == 0
                            && nb.soil_moisture_mu < ENTROPY_SATURATED_MOISTURE
                        {
                            to_ignite.push(ni);
                        }
                    }
                } else if c.temp_d10 >= ENTROPY_IGNITE_D10
                    && c.material.is_flammable()
                    && c.fuel_mu >= 10
                    && c.water_mu == 0
                    && c.soil_moisture_mu < ENTROPY_SATURATED_MOISTURE
                {
                    to_ignite.push(i);
                }
            }
        }
        to_ignite.sort_unstable();
        to_ignite.dedup();
        for ni in to_ignite {
            let c = &mut self.cells[ni];
            c.burning = true;
            c.temp_d10 = c.temp_d10.max(2800);
            self.ledger.fires_ignited = self.ledger.fires_ignited.saturating_add(1);
        }
        for i in 0..len {
            if self.cells[i].burning {
                if self.cells[i].water_mu > 0 || self.cells[i].soil_moisture_mu >= ENTROPY_SATURATED_MOISTURE || self.cells[i].fuel_mu == 0 {
                    self.cells[i].burning = false;
                } else {
                    self.cells[i].fuel_mu = self.cells[i].fuel_mu.saturating_sub(25);
                    self.cells[i].vegetation_mu = self.cells[i].vegetation_mu.saturating_sub(30);
                    self.cells[i].durability = self.cells[i].durability.saturating_sub(40);
                    if self.cells[i].durability == 0 && self.cells[i].material.is_solid() {
                        let x = (i as i32) % w;
                        let y = (i as i32) / w;
                        self.cells[i].material = EntropyMaterial::Air;
                        self.cells[i].burning = false;
                        self.enqueue_cascade_neighbors(x, y);
                    }
                }
            }
        }

        // Stage 6: Bounded structural support cascade.
        for _ in 0..self.max_cascade_cells_per_tick {
            let Some((x, y)) = self.pending_cascade_queue.pop_front() else {
                break;
            };
            if !self.in_bounds(x, y) {
                continue;
            }
            let i = self.idx(x, y);
            let mat = self.cells[i].material;
            if !mat.is_solid() || mat.is_foundation() || self.cells[i].is_pillar {
                continue;
            }
            if !self.has_structural_support(x, y) {
                self.cells[i].material = EntropyMaterial::Air;
                self.cells[i].durability = 0;
                self.cells[i].fuel_mu = 0;
                self.cells[i].erodible_mass_mu = self.cells[i].erodible_mass_mu; // conserved
                self.ledger.structural_collapses =
                    self.ledger.structural_collapses.saturating_add(1);
                self.enqueue_cascade_neighbors(x, y);
            }
        }

        // Stage 7: Soil moisture infiltration & vegetation response.
        for y in 0..h {
            for x in 0..w {
                let i = self.idx(x, y);
                let mut wet_adj = self.cells[i].water_mu > 0;
                if !wet_adj {
                    for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
                        if self.in_bounds(x + dx, y + dy)
                            && self.cells[self.idx(x + dx, y + dy)].water_mu > 0
                        {
                            wet_adj = true;
                            break;
                        }
                    }
                }
                let c = &mut self.cells[i];
                if wet_adj {
                    c.soil_moisture_mu = c.soil_moisture_mu.saturating_add(15).min(1000);
                } else if c.temp_d10 > 350 {
                    c.soil_moisture_mu = c.soil_moisture_mu.saturating_sub(5);
                }
                if c.burning || c.temp_d10 <= ENTROPY_FREEZE_D10 || c.soil_moisture_mu < 100 || c.influence_fields[3] > 200 {
                    c.vegetation_mu = c.vegetation_mu.saturating_sub(8);
                } else if c.soil_moisture_mu >= 250 && c.water_mu == 0 && c.vegetation_mu < 950 {
                    c.vegetation_mu = c.vegetation_mu.saturating_add(3).min(1000);
                }
            }
        }

        // Stage 8: Configurable competing influence fields (neutral, zero lore).
        let f_snap: Vec<[u16; 4]> = self.cells.iter().map(|c| c.influence_fields).collect();
        for ch in 0..4 {
            let cfg = self.field_configs[ch];
            for y in 0..h {
                for x in 0..w {
                    let i = self.idx(x, y);
                    let cur = f_snap[i][ch];
                    let mut sum = u32::from(cur);
                    let mut cnt = 1u32;
                    for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
                        if self.in_bounds(x + dx, y + dy) {
                            sum += u32::from(f_snap[self.idx(x + dx, y + dy)][ch]);
                            cnt += 1;
                        }
                    }
                    let avg = (sum / cnt) as i32;
                    let diff = (avg - i32::from(cur)) * i32::from(cfg.diffusion_permille) / 1000;
                    let decayed = (i32::from(cur) + diff).clamp(0, 1000) as u16;
                    let next = decayed.saturating_sub((u32::from(decayed) * u32::from(cfg.decay_permille) / 1000) as u16);
                    self.cells[i].influence_fields[ch] = next;
                }
            }
        }
        // Mutual opposition neutralization between configured channel pairs.
        for c in &mut self.cells {
            for ch in 0..4 {
                for opp in (ch + 1)..4 {
                    let w_opp = self.field_configs[ch].opposition_weights[opp];
                    if w_opp > 0 && c.influence_fields[ch] > 0 && c.influence_fields[opp] > 0 {
                        let overlap = c.influence_fields[ch].min(c.influence_fields[opp]);
                        let cancel = ((u32::from(overlap) * u32::from(w_opp)) / 1000).max(1) as u16;
                        let applied = cancel.min(c.influence_fields[ch]).min(c.influence_fields[opp]);
                        c.influence_fields[ch] -= applied;
                        c.influence_fields[opp] -= applied;
                        self.ledger.field_neutralized_total =
                            self.ledger.field_neutralized_total.saturating_add(u64::from(applied) * 2);
                    }
                }
            }
        }
        Ok(())
    }

    fn lowest_wet_neighbor(&self, i: usize) -> Option<usize> {
        let x = (i as i32) % self.width;
        let y = (i as i32) / self.width;
        let my_h = self.cells[i].elevation_cm;
        let mut best: Option<(i32, usize)> = None;
        for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
            let nx = x + dx;
            let ny = y + dy;
            if !self.in_bounds(nx, ny) {
                continue;
            }
            let ni = self.idx(nx, ny);
            let nh = self.cells[ni].elevation_cm;
            if nh < my_h && best.map_or(true, |(bh, _)| nh < bh) {
                best = Some((nh, ni));
            }
        }
        best.map(|(_, ni)| ni)
    }

    fn has_structural_support(&self, x: i32, y: i32) -> bool {
        match self.geometry {
            EntropyGeometry::SideViewVertical => {
                // Directly supported from below OR resting next to a pillar/foundation (cantilever span 1).
                if y + 1 >= self.height {
                    return true;
                }
                let below = self.cells[self.idx(x, y + 1)];
                if below.material.is_solid() && (below.is_pillar || below.material.is_foundation()) {
                    return true;
                }
                for dx in [-1, 1] {
                    let nx = x + dx;
                    if self.in_bounds(nx, y) {
                        let nb = self.cells[self.idx(nx, y)];
                        if nb.is_pillar || nb.material.is_foundation() {
                            return true;
                        }
                    }
                }
                false
            }
            EntropyGeometry::TopDownPlanar => {
                // Roof/bridge supported if any orthogonal neighbor is pillar or foundation.
                for &(dx, dy) in &[(1, 0), (-1, 0), (0, 1), (0, -1)] {
                    let nx = x + dx;
                    let ny = y + dy;
                    if self.in_bounds(nx, ny) {
                        let nb = self.cells[self.idx(nx, ny)];
                        if nb.is_pillar || nb.material.is_foundation() {
                            return true;
                        }
                    }
                }
                false
            }
        }
    }

    pub fn state_hash(&self) -> u64 {
        let mut h = 0xcbf2_9ce4_8422_2325_u64;
        fnv1a_mix(&mut h, &self.tick.to_le_bytes());
        fnv1a_mix(&mut h, &[self.geometry as u8, self.edge_policy as u8]);
        fnv1a_mix(&mut h, &self.width.to_le_bytes());
        fnv1a_mix(&mut h, &self.height.to_le_bytes());
        for c in &self.cells {
            fnv1a_mix(&mut h, &c.elevation_cm.to_le_bytes());
            fnv1a_mix(&mut h, &c.water_mu.to_le_bytes());
            fnv1a_mix(&mut h, &c.ice_mu.to_le_bytes());
            fnv1a_mix(&mut h, &c.temp_d10.to_le_bytes());
            fnv1a_mix(&mut h, &c.erodible_mass_mu.to_le_bytes());
            fnv1a_mix(&mut h, &c.sediment_suspended_mu.to_le_bytes());
            fnv1a_mix(&mut h, &c.deposited_sediment_mu.to_le_bytes());
            fnv1a_mix(&mut h, &c.soil_moisture_mu.to_le_bytes());
            fnv1a_mix(&mut h, &c.fuel_mu.to_le_bytes());
            fnv1a_mix(&mut h, &c.vegetation_mu.to_le_bytes());
            fnv1a_mix(&mut h, &c.durability.to_le_bytes());
            fnv1a_mix(&mut h, &[c.material as u8, u8::from(c.burning), u8::from(c.is_pillar)]);
            for f in c.influence_fields {
                fnv1a_mix(&mut h, &f.to_le_bytes());
            }
        }
        h
    }

    /// Encode full ENTROPY state in versioned `ENT1` format with CRC-32.
    pub fn encode_ent1(&self) -> Result<Vec<u8>, EntropyError> {
        let mut out = Vec::with_capacity(128 + self.cells.len() * 48);
        out.extend_from_slice(ENTROPY_MAGIC);
        out.extend_from_slice(&ENTROPY_CODEC_VERSION.to_le_bytes());
        out.extend_from_slice(&self.width.to_le_bytes());
        out.extend_from_slice(&self.height.to_le_bytes());
        out.push(self.geometry as u8);
        out.push(self.edge_policy as u8);
        out.extend_from_slice(&self.tick.to_le_bytes());
        out.extend_from_slice(&(self.max_cascade_cells_per_tick as u32).to_le_bytes());
        out.extend_from_slice(&self.ledger.initial_h2o_mu.to_le_bytes());
        out.extend_from_slice(&self.ledger.h2o_added_mu.to_le_bytes());
        out.extend_from_slice(&self.ledger.evaporated_mu.to_le_bytes());
        out.extend_from_slice(&self.ledger.drained_h2o_mu.to_le_bytes());
        out.extend_from_slice(&self.ledger.initial_sediment_mu.to_le_bytes());
        out.extend_from_slice(&self.ledger.sediment_added_mu.to_le_bytes());
        out.extend_from_slice(&self.ledger.field_neutralized_total.to_le_bytes());
        out.extend_from_slice(&self.ledger.structural_collapses.to_le_bytes());
        out.extend_from_slice(&self.ledger.fires_ignited.to_le_bytes());
        out.extend_from_slice(&self.ledger.freeze_events.to_le_bytes());
        out.extend_from_slice(&self.ledger.thaw_events.to_le_bytes());
        out.extend_from_slice(&self.ledger.pending_edge_flux_h2o.to_le_bytes());
        for c in &self.cells {
            out.extend_from_slice(&c.elevation_cm.to_le_bytes());
            out.extend_from_slice(&c.water_mu.to_le_bytes());
            out.extend_from_slice(&c.lava_mu.to_le_bytes());
            out.extend_from_slice(&c.ice_mu.to_le_bytes());
            out.extend_from_slice(&c.pressure_head.to_le_bytes());
            out.extend_from_slice(&c.temp_d10.to_le_bytes());
            out.extend_from_slice(&c.erodible_mass_mu.to_le_bytes());
            out.extend_from_slice(&c.sediment_suspended_mu.to_le_bytes());
            out.extend_from_slice(&c.deposited_sediment_mu.to_le_bytes());
            out.extend_from_slice(&c.soil_moisture_mu.to_le_bytes());
            out.extend_from_slice(&c.fuel_mu.to_le_bytes());
            out.extend_from_slice(&c.vegetation_mu.to_le_bytes());
            out.extend_from_slice(&c.durability.to_le_bytes());
            out.push(c.material as u8);
            out.push(u8::from(c.burning));
            out.push(u8::from(c.is_pillar));
            out.push(u8::from(c.ceiling_connected));
            out.extend_from_slice(&c.conduit_group.to_le_bytes());
            for f in c.influence_fields {
                out.extend_from_slice(&f.to_le_bytes());
            }
        }
        if out.len().saturating_add(4) > ENTROPY_MAX_BYTES {
            return Err(EntropyError::Oversized);
        }
        let crc = crc32_ieee(&out);
        out.extend_from_slice(&crc.to_le_bytes());
        Ok(out)
    }

    pub fn decode_ent1(bytes: &[u8]) -> Result<Self, EntropyError> {
        if bytes.len() > ENTROPY_MAX_BYTES {
            return Err(EntropyError::Oversized);
        }
        if bytes.len() < 4 + 2 + 4 {
            return Err(EntropyError::Truncated);
        }
        let body = &bytes[..bytes.len() - 4];
        let crc = u32::from_le_bytes(bytes[bytes.len() - 4..].try_into().unwrap());
        if crc32_ieee(body) != crc {
            return Err(EntropyError::ChecksumMismatch);
        }
        let mut p = 0usize;
        if &body[p..p + 4] != ENTROPY_MAGIC {
            return Err(EntropyError::InvalidCodec);
        }
        p += 4;
        let ver = u16::from_le_bytes([body[p], body[p + 1]]);
        p += 2;
        if ver != ENTROPY_CODEC_VERSION {
            return Err(EntropyError::UnsupportedVersion);
        }
        let mut cur = EntCur { b: body, p };
        let width = cur.i32()?;
        let height = cur.i32()?;
        let geom = match cur.u8()? {
            0 => EntropyGeometry::TopDownPlanar,
            1 => EntropyGeometry::SideViewVertical,
            _ => return Err(EntropyError::InvalidCodec),
        };
        let edge = match cur.u8()? {
            0 => EdgePolicy::ClosedReflective,
            1 => EdgePolicy::BufferedMailbox,
            2 => EdgePolicy::OpenDrain,
            _ => return Err(EntropyError::InvalidCodec),
        };
        let tick = cur.u64()?;
        let max_casc = cur.u32()? as usize;
        let mut w = Self::new(width, height, geom, edge, max_casc)?;
        w.tick = tick;
        w.ledger = EntropyLedger {
            initial_h2o_mu: cur.u64()?,
            h2o_added_mu: cur.u64()?,
            evaporated_mu: cur.u64()?,
            drained_h2o_mu: cur.u64()?,
            initial_sediment_mu: cur.u64()?,
            sediment_added_mu: cur.u64()?,
            field_neutralized_total: cur.u64()?,
            structural_collapses: cur.u64()?,
            fires_ignited: cur.u64()?,
            freeze_events: cur.u64()?,
            thaw_events: cur.u64()?,
            pending_edge_flux_h2o: cur.u64()?,
        };
        for cell in &mut w.cells {
            cell.elevation_cm = cur.i32()?;
            cell.water_mu = cur.u32()?;
            cell.lava_mu = cur.u32()?;
            cell.ice_mu = cur.u32()?;
            cell.pressure_head = cur.i32()?;
            cell.temp_d10 = cur.i16()?;
            cell.erodible_mass_mu = cur.u32()?;
            cell.sediment_suspended_mu = cur.u32()?;
            cell.deposited_sediment_mu = cur.u32()?;
            cell.soil_moisture_mu = cur.u16()?;
            cell.fuel_mu = cur.u16()?;
            cell.vegetation_mu = cur.u16()?;
            cell.durability = cur.u16()?;
            cell.material = EntropyMaterial::from_u8(cur.u8()?).ok_or(EntropyError::InvalidCodec)?;
            cell.burning = cur.u8()? != 0;
            cell.is_pillar = cur.u8()? != 0;
            cell.ceiling_connected = cur.u8()? != 0;
            cell.conduit_group = cur.u16()?;
            for f in &mut cell.influence_fields {
                *f = cur.u16()?;
            }
        }
        if cur.p != body.len() {
            return Err(EntropyError::InvalidCodec);
        }
        Ok(w)
    }
}

struct EntCur<'a> { b: &'a [u8], p: usize }
impl<'a> EntCur<'a> {
    fn slice(&mut self, n: usize) -> Result<&'a [u8], EntropyError> {
        let e = self.p.checked_add(n).ok_or(EntropyError::Oversized)?;
        if e > self.b.len() { return Err(EntropyError::Truncated); }
        let s = &self.b[self.p..e];
        self.p = e;
        Ok(s)
    }
    fn u8(&mut self) -> Result<u8, EntropyError> { Ok(self.slice(1)?[0]) }
    fn i16(&mut self) -> Result<i16, EntropyError> { Ok(i16::from_le_bytes(self.slice(2)?.try_into().unwrap())) }
    fn u16(&mut self) -> Result<u16, EntropyError> { Ok(u16::from_le_bytes(self.slice(2)?.try_into().unwrap())) }
    fn i32(&mut self) -> Result<i32, EntropyError> { Ok(i32::from_le_bytes(self.slice(4)?.try_into().unwrap())) }
    fn u32(&mut self) -> Result<u32, EntropyError> { Ok(u32::from_le_bytes(self.slice(4)?.try_into().unwrap())) }
    fn u64(&mut self) -> Result<u64, EntropyError> { Ok(u64::from_le_bytes(self.slice(8)?.try_into().unwrap())) }
}
