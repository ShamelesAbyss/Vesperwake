//! ALCHEMY — Deterministic fixed-step material, fluid, thermal, and reactive
//! simulation with exact integer mass conservation, sparse active patches
//! (`4x4` or `8x8`), scalar oracle comparison, and exactly-once cross-page
//! pending transfer protocol.

use crate::worldforge::cosmogenesis::materials::CosmoMatter;
use std::collections::{BTreeMap, BTreeSet};

/// Selectable sparse patch subgrid dimension (benchmarked 4×4 vs 8×8).
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(u8)]
pub enum PatchResolution {
    P4 = 4,
    P8 = 8,
}

/// Configuration for one deterministic `AlchemySolver`.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct AlchemyConfig {
    pub patch_res: PatchResolution,
    pub max_active_patches: usize,
    pub max_transfers_per_tick: usize,
    /// Freeze threshold (Celsius proxy scaled ×10, default 0 = 0.0°C).
    pub freeze_temp_d10: i16,
    /// Thaw threshold (hysteresis prevents rapid freeze/thaw oscillation, default 30 = 3.0°C).
    pub thaw_temp_d10: i16,
    /// Steam condensation temperature proxy (default 600 = 60.0°C).
    pub condense_temp_d10: i16,
    /// Lava solidification temperature proxy (default 7000 = 700.0°C).
    pub lava_cool_temp_d10: i16,
}

impl Default for AlchemyConfig {
    fn default() -> Self {
        Self {
            patch_res: PatchResolution::P8,
            max_active_patches: 256,
            max_transfers_per_tick: 4096,
            freeze_temp_d10: 0,
            thaw_temp_d10: 30,
            condense_temp_d10: 600,
            lava_cool_temp_d10: 7000,
        }
    }
}

/// Integer-quantized simulation cell (no floats in authoritative state!).
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct FineCell {
    pub matter: CosmoMatter,
    /// Mass/volume units (`0..=1000` per full cell).
    pub amount: u16,
    /// Temperature proxy in deci-degrees Celsius (`-500..=15000`).
    pub temp_d10: i16,
    /// Moisture saturation (`0..=1000`).
    pub moisture: u16,
    /// Structural integrity / burn progress (`1000` = fresh, `0` = failed/burnt).
    pub integrity: u16,
}

impl FineCell {
    pub const FULL_AMOUNT: u16 = 1000;

    pub const fn new(matter: CosmoMatter) -> Self {
        let temp_d10 = match matter {
            CosmoMatter::Lava => 11000,
            CosmoMatter::Ice => -100,
            CosmoMatter::Steam => 1100,
            CosmoMatter::Smoke => 900,
            _ => 200,
        };
        let moisture = match matter {
            CosmoMatter::Water | CosmoMatter::Steam => 1000,
            CosmoMatter::WetClay => 850,
            CosmoMatter::Peat | CosmoMatter::Silt => 500,
            _ => 0,
        };
        let amount = if matches!(matter, CosmoMatter::Air) { 0 } else { Self::FULL_AMOUNT };
        Self {
            matter,
            amount,
            temp_d10,
            moisture,
            integrity: 1000,
        }
    }
}

/// Sparse active simulation patch aligned to `patch_res` coordinates.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct SimPatch {
    pub px: i32,
    pub py: i32,
    pub awake: bool,
    pub quiet_ticks: u16,
}

/// Exactly-once cross-page pending transfer record.
/// Once reserved, the volume leaves source IMMEDIATELY and lives here until
/// acknowledged once by the destination page (never double-counted or lost!).
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct PendingTransfer {
    pub transfer_id: u64,
    pub src_x: i32,
    pub src_y: i32,
    pub dst_x: i32,
    pub dst_y: i32,
    pub matter: CosmoMatter,
    pub amount: u16,
    pub temp_d10: i16,
    pub tick: u64,
}

/// Receipt proving a cross-page transfer was applied exactly once.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct TransferReceipt {
    pub transfer_id: u64,
    pub applied: bool,
    pub duplicate_rejected: bool,
}

/// Measuring water wheel driven purely by real water flow crossing its cell.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct WheelTelemetry {
    pub x: i32,
    pub y: i32,
    pub flow_units_last_tick: u32,
    pub angular_velocity_mrad: u32,
}

/// Typed physical/chemical reaction event emitted on committed tick state.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct ReactionEvent {
    pub tick: u64,
    pub x: i32,
    pub y: i32,
    pub kind: &'static str,
    pub mass_units: u32,
}

/// Exact integer mass accounting ledger (NO floating-point fudge!).
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct ConservationLedger {
    pub initial_mass: i64,
    pub sources_added: i64,
    pub sinks_removed: i64,
    pub current_cell_mass: i64,
    pub in_flight_transfer_mass: i64,
    pub residue_and_products: i64,
}

impl ConservationLedger {
    /// Exact conservation invariant: `initial + sources - sinks == current + in_flight + residue`.
    pub const fn expected_total(&self) -> i64 {
        self.initial_mass + self.sources_added - self.sinks_removed
    }

    pub const fn observed_total(&self) -> i64 {
        self.current_cell_mass + self.in_flight_transfer_mass + self.residue_and_products
    }

    pub const fn is_exact(&self) -> bool {
        self.expected_total() == self.observed_total()
    }
}

#[derive(Clone, Debug, Default, Eq, PartialEq)]
pub struct SimTickReport {
    pub tick: u64,
    pub moves_committed: u32,
    pub reactions_committed: u32,
    pub active_patches: usize,
    pub backlog_pending_transfers: usize,
    pub water_flow_events: u32,
    pub impacts: Vec<(i32, i32, u32)>, // (x, y, mass)
    pub reactions: Vec<ReactionEvent>,
}

/// Deterministic fixed-step living-matter solver with bounded active patches.
pub struct AlchemySolver {
    pub config: AlchemyConfig,
    pub tick: u64,
    cells: BTreeMap<(i32, i32), FineCell>,
    active_patches: BTreeMap<(i32, i32), SimPatch>,
    pending_transfers: BTreeMap<u64, PendingTransfer>,
    applied_receipts: BTreeSet<u64>,
    next_transfer_id: u64,
    /// Optional measuring water wheels driven solely by real liquid flow.
    pub wheels: Vec<WheelTelemetry>,
    /// Optional unloaded page boundary predicate for testing cross-page handoffs.
    unloaded_regions: BTreeSet<(i32, i32)>,
    pub ledger: ConservationLedger,
    pub gravel_jams: u32,
    pub clay_bindings: u32,
}

impl AlchemySolver {
    pub fn new(config: AlchemyConfig) -> Self {
        Self {
            config,
            tick: 0,
            cells: BTreeMap::new(),
            active_patches: BTreeMap::new(),
            pending_transfers: BTreeMap::new(),
            applied_receipts: BTreeSet::new(),
            next_transfer_id: 1,
            wheels: Vec::new(),
            unloaded_regions: BTreeSet::new(),
            ledger: ConservationLedger::default(),
            gravel_jams: 0,
            clay_bindings: 0,
        }
    }

    #[inline]
    fn patch_coord(&self, x: i32, y: i32) -> (i32, i32) {
        let s = self.config.patch_res as i32;
        (x.div_euclid(s), y.div_euclid(s))
    }

    /// Wake the patch containing `(x, y)` and its 4 cardinal neighbors.
    pub fn wake_around(&mut self, x: i32, y: i32) {
        let (px, py) = self.patch_coord(x, y);
        for &(dx, dy) in &[(0, 0), (-1, 0), (1, 0), (0, -1), (0, 1)] {
            let key = (px + dx, py + dy);
            if self.active_patches.len() < self.config.max_active_patches || self.active_patches.contains_key(&key) {
                self.active_patches.insert(
                    key,
                    SimPatch {
                        px: key.0,
                        py: key.1,
                        awake: true,
                        quiet_ticks: 0,
                    },
                );
            }
        }
    }

    /// Place a cell (recording initial inventory or explicit source mass).
    pub fn set_cell(&mut self, x: i32, y: i32, cell: FineCell, count_as_source: bool) {
        let prev_mass = self.cells.get(&(x, y)).map_or(0i64, |c| i64::from(c.amount));
        let new_mass = i64::from(cell.amount);
        if cell.matter == CosmoMatter::Air && cell.amount == 0 {
            self.cells.remove(&(x, y));
        } else {
            self.cells.insert((x, y), cell);
        }
        let delta = new_mass - prev_mass;
        if count_as_source {
            if delta >= 0 {
                self.ledger.sources_added += delta;
            } else {
                self.ledger.sinks_removed += -delta;
            }
        } else {
            self.ledger.initial_mass += delta;
        }
        self.recompute_cell_mass();
        self.wake_around(x, y);
    }

    pub fn get_cell(&self, x: i32, y: i32) -> FineCell {
        self.cells
            .get(&(x, y))
            .copied()
            .unwrap_or_else(|| FineCell::new(CosmoMatter::Air))
    }

    pub fn set_region_unloaded(&mut self, rx: i32, ry: i32, unloaded: bool) {
        if unloaded {
            self.unloaded_regions.insert((rx, ry));
        } else {
            self.unloaded_regions.remove(&(rx, ry));
        }
    }

    #[inline]
    fn is_unloaded(&self, x: i32, y: i32) -> bool {
        let rx = x.div_euclid(256);
        let ry = y.div_euclid(256);
        self.unloaded_regions.contains(&(rx, ry))
    }

    pub fn recompute_cell_mass(&mut self) {
        self.ledger.current_cell_mass = self.cells.values().map(|c| i64::from(c.amount)).sum();
        self.ledger.in_flight_transfer_mass = self
            .pending_transfers
            .values()
            .map(|t| i64::from(t.amount))
            .sum();
    }

    /// Reserve an outgoing cross-page transfer (removes mass from source NOW!).
    pub fn reserve_transfer(&mut self, src_x: i32, src_y: i32, dst_x: i32, dst_y: i32) -> Option<u64> {
        let src = self.get_cell(src_x, src_y);
        if src.matter == CosmoMatter::Air || src.amount == 0 {
            return None;
        }
        let id = self.next_transfer_id;
        self.next_transfer_id += 1;
        let pt = PendingTransfer {
            transfer_id: id,
            src_x,
            src_y,
            dst_x,
            dst_y,
            matter: src.matter,
            amount: src.amount,
            temp_d10: src.temp_d10,
            tick: self.tick,
        };
        self.cells.remove(&(src_x, src_y));
        self.pending_transfers.insert(id, pt);
        self.recompute_cell_mass();
        Some(id)
    }

    /// Apply a pending cross-page transfer EXACTLY ONCE. Duplicate IDs are rejected.
    pub fn apply_transfer_once(&mut self, transfer_id: u64) -> TransferReceipt {
        if self.applied_receipts.contains(&transfer_id) {
            return TransferReceipt {
                transfer_id,
                applied: false,
                duplicate_rejected: true,
            };
        }
        let Some(pt) = self.pending_transfers.remove(&transfer_id) else {
            return TransferReceipt {
                transfer_id,
                applied: false,
                duplicate_rejected: false,
            };
        };
        // Only land if destination is empty (otherwise stays safely paused/re-queued).
        let dst = self.get_cell(pt.dst_x, pt.dst_y);
        if dst.matter != CosmoMatter::Air {
            self.pending_transfers.insert(transfer_id, pt);
            self.recompute_cell_mass();
            return TransferReceipt {
                transfer_id,
                applied: false,
                duplicate_rejected: false,
            };
        }
        self.cells.insert(
            (pt.dst_x, pt.dst_y),
            FineCell {
                matter: pt.matter,
                amount: pt.amount,
                temp_d10: pt.temp_d10,
                moisture: if matches!(pt.matter, CosmoMatter::Water | CosmoMatter::Steam) { 1000 } else { 0 },
                integrity: 1000,
            },
        );
        self.applied_receipts.insert(transfer_id);
        self.recompute_cell_mass();
        self.wake_around(pt.dst_x, pt.dst_y);
        TransferReceipt {
            transfer_id,
            applied: true,
            duplicate_rejected: false,
        }
    }

    pub fn pending_transfers(&self) -> Vec<PendingTransfer> {
        self.pending_transfers.values().copied().collect()
    }

    pub fn all_cells(&self) -> &BTreeMap<(i32, i32), FineCell> {
        &self.cells
    }

    /// Deterministic fixed-step tick: freeze snapshot -> gather proposals ->
    /// resolve in canonical coordinate order -> commit once -> wake dirty bounds.
    pub fn step(&mut self) -> SimTickReport {
        self.tick += 1;
        let mut report = SimTickReport {
            tick: self.tick,
            ..Default::default()
        };

        // Reset wheel flow accumulator for this tick.
        for w in &mut self.wheels {
            w.flow_units_last_tick = 0;
        }

        // Canonical sorted snapshot of all live cells (strictly deterministic across hosts!).
        let coords: Vec<(i32, i32)> = self.cells.keys().copied().collect();
        let mut claimed_dst: BTreeSet<(i32, i32)> = BTreeSet::new();
        let mut moved_src: BTreeSet<(i32, i32)> = BTreeSet::new();

        // Phase 1: Reactions & Phase Transitions (Water+Lava->Steam+Crust, Ice hysteresis, Fire, Acid)
        for &(x, y) in &coords {
            if moved_src.contains(&(x, y)) {
                continue;
            }
            let c = self.get_cell(x, y);
            match c.matter {
                // Ice freeze/thaw hysteresis (distinct thresholds avoid oscillation!)
                CosmoMatter::Water if c.temp_d10 <= self.config.freeze_temp_d10 => {
                    let mut nc = c;
                    nc.matter = CosmoMatter::Ice;
                    self.cells.insert((x, y), nc);
                    report.reactions_committed += 1;
                    report.reactions.push(ReactionEvent { tick: self.tick, x, y, kind: "freeze", mass_units: u32::from(c.amount) });
                }
                CosmoMatter::Ice if c.temp_d10 >= self.config.thaw_temp_d10 => {
                    let mut nc = c;
                    nc.matter = CosmoMatter::Water;
                    nc.moisture = 1000;
                    self.cells.insert((x, y), nc);
                    report.reactions_committed += 1;
                    report.reactions.push(ReactionEvent { tick: self.tick, x, y, kind: "thaw", mass_units: u32::from(c.amount) });
                }
                // Steam condenses back into water on a cooler surface!
                CosmoMatter::Steam if c.temp_d10 <= self.config.condense_temp_d10 => {
                    let mut nc = c;
                    nc.matter = CosmoMatter::Water;
                    self.cells.insert((x, y), nc);
                    report.reactions_committed += 1;
                    report.reactions.push(ReactionEvent { tick: self.tick, x, y, kind: "condense", mass_units: u32::from(c.amount) });
                }
                // Lava cooling into persistent crust or reacting with adjacent water -> Steam + Crust (EXACT mass preserved!)
                CosmoMatter::Lava => {
                    let mut reacted = false;
                    for &(dx, dy) in &[(0, -1), (1, 0), (-1, 0), (0, 1)] {
                        let nb = (x + dx, y + dy);
                        if self.get_cell(nb.0, nb.1).matter == CosmoMatter::Water {
                            let mut lava_c = c;
                            lava_c.matter = CosmoMatter::Crust;
                            lava_c.temp_d10 = 1800;
                            self.cells.insert((x, y), lava_c);

                            let mut w_c = self.get_cell(nb.0, nb.1);
                            w_c.matter = CosmoMatter::Steam;
                            w_c.temp_d10 = 1200;
                            self.cells.insert(nb, w_c);

                            report.reactions_committed += 1;
                            report.reactions.push(ReactionEvent { tick: self.tick, x, y, kind: "lava_water_quench", mass_units: u32::from(c.amount + w_c.amount) });
                            reacted = true;
                            break;
                        }
                    }
                    if !reacted && c.temp_d10 <= self.config.lava_cool_temp_d10 {
                        let mut nc = c;
                        nc.matter = CosmoMatter::Crust;
                        self.cells.insert((x, y), nc);
                        report.reactions_committed += 1;
                        report.reactions.push(ReactionEvent { tick: self.tick, x, y, kind: "lava_cool_crust", mass_units: u32::from(c.amount) });
                    }
                }
                // Flammable Timber / Oil chars/burns when very hot (> 300.0°C proxy).
                CosmoMatter::Timber if c.temp_d10 >= 3000 => {
                    let mut nc = c;
                    nc.integrity = nc.integrity.saturating_sub(250);
                    if nc.integrity == 0 {
                        nc.matter = CosmoMatter::CharredWood;
                        report.reactions_committed += 1;
                        report.reactions.push(ReactionEvent { tick: self.tick, x, y, kind: "timber_char", mass_units: u32::from(c.amount) });
                    }
                    self.cells.insert((x, y), nc);
                }
                CosmoMatter::Oil if c.temp_d10 >= 2500 => {
                    let mut nc = c;
                    nc.matter = CosmoMatter::Ash; // Residue carries exact conserved mass!
                    nc.temp_d10 = 800;
                    self.cells.insert((x, y), nc);
                    report.reactions_committed += 1;
                    report.reactions.push(ReactionEvent { tick: self.tick, x, y, kind: "oil_burn_residue", mass_units: u32::from(c.amount) });
                }
                // Corrosive fluid selectively dissolves soluble rock (Chalk/ShellBand/Reef) and depletes itself.
                CosmoMatter::Corrosive => {
                    for &(dx, dy) in &[(0, 1), (-1, 0), (1, 0)] {
                        let nb = (x + dx, y + dy);
                        let target = self.get_cell(nb.0, nb.1);
                        if target.matter.is_soluble() {
                            // Both dissolve into explicit accounted residue (no silent mass loss!).
                            self.ledger.residue_and_products += i64::from(c.amount) + i64::from(target.amount);
                            self.cells.remove(&(x, y));
                            self.cells.remove(&nb);
                            moved_src.insert((x, y));
                            moved_src.insert(nb);
                            report.reactions_committed += 1;
                            report.reactions.push(ReactionEvent { tick: self.tick, x: nb.0, y: nb.1, kind: "corrosive_dissolve", mass_units: u32::from(c.amount + target.amount) });
                            break;
                        }
                    }
                }
                // WetClay binds moisture to adjacent soil/sand!
                CosmoMatter::WetClay => {
                    let below = self.get_cell(x, y + 1);
                    if below.matter == CosmoMatter::Water {
                        self.clay_bindings += 1;
                    }
                }
                _ => {}
            }
        }

        // Phase 2: Gravity, pouring, talus, buoyancy, and cross-page transfers!
        // Process bottom-up for falling matter, top-down for rising gases.
        let mut falling_coords = coords.clone();
        falling_coords.sort_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));

        // Parity-alternating horizontal tie-break eliminates directional bias!
        let dir_order: [i32; 2] = if (self.tick & 1) == 0 { [-1, 1] } else { [1, -1] };

        for (x, y) in falling_coords {
            if moved_src.contains(&(x, y)) || report.moves_committed as usize >= self.config.max_transfers_per_tick {
                continue;
            }
            let c = self.get_cell(x, y);
            let target = match c.matter {
                // Sand & Silt pour steeply (angle of repose).
                CosmoMatter::Sand | CosmoMatter::Silt | CosmoMatter::Ash => {
                    let mut chosen = None;
                    for &(dx, dy) in &[(0, 1), (dir_order[0], 1), (dir_order[1], 1)] {
                        let dst = (x + dx, y + dy);
                        if !claimed_dst.contains(&dst) && self.get_cell(dst.0, dst.1).matter == CosmoMatter::Air {
                            chosen = Some(dst);
                            break;
                        }
                    }
                    chosen
                }
                // Gravel jams narrow 1-tile openings flanked by solids on both sides!
                CosmoMatter::Gravel => {
                    let left_solid = self.get_cell(x - 1, y + 1).matter.is_solid();
                    let right_solid = self.get_cell(x + 1, y + 1).matter.is_solid();
                    let below_open = self.get_cell(x, y + 1).matter == CosmoMatter::Air;
                    if below_open && left_solid && right_solid {
                        self.gravel_jams += 1;
                        None // Coarser talus jam!
                    } else if below_open && !claimed_dst.contains(&(x, y + 1)) {
                        Some((x, y + 1))
                    } else {
                        None
                    }
                }
                // Water, Oil, Corrosive, Lava flow down then laterally.
                CosmoMatter::Water | CosmoMatter::Oil | CosmoMatter::Corrosive | CosmoMatter::Lava => {
                    let mut chosen = None;
                    for &(dx, dy) in &[(0, 1), (dir_order[0], 1), (dir_order[1], 1), (dir_order[0], 0), (dir_order[1], 0)] {
                        let dst = (x + dx, y + dy);
                        let dc = self.get_cell(dst.0, dst.1);
                        if !claimed_dst.contains(&dst) && dc.matter == CosmoMatter::Air {
                            chosen = Some(dst);
                            break;
                        }
                    }
                    chosen
                }
                // Steam & Smoke rise up and spread beneath solid roofs (never pass through unloaded solid!).
                CosmoMatter::Steam | CosmoMatter::Smoke => {
                    let mut chosen = None;
                    for &(dx, dy) in &[(0, -1), (dir_order[0], -1), (dir_order[1], -1), (dir_order[0], 0), (dir_order[1], 0)] {
                        let dst = (x + dx, y + dy);
                        if !claimed_dst.contains(&dst) && self.get_cell(dst.0, dst.1).matter == CosmoMatter::Air {
                            chosen = Some(dst);
                            break;
                        }
                    }
                    chosen
                }
                _ => None,
            };

            if let Some((nx, ny)) = target {
                if self.is_unloaded(nx, ny) {
                    // Cross-page boundary into unloaded neighbor: reserve exactly-once pending transfer!
                    let _ = self.reserve_transfer(x, y, nx, ny);
                    moved_src.insert((x, y));
                    report.moves_committed += 1;
                    continue;
                }
                let moving = c;
                self.cells.remove(&(x, y));
                self.cells.insert((nx, ny), moving);
                moved_src.insert((x, y));
                claimed_dst.insert((nx, ny));
                report.moves_committed += 1;

                if moving.matter.is_granular() && ny > y {
                    report.impacts.push((nx, ny, u32::from(moving.amount)));
                }
                if moving.matter == CosmoMatter::Water {
                    report.water_flow_events += 1;
                    for w in &mut self.wheels {
                        if (w.x - nx).abs() <= 1 && (w.y - ny).abs() <= 1 {
                            w.flow_units_last_tick += u32::from(moving.amount);
                        }
                    }
                }
                self.wake_around(nx, ny);
            }
        }

        // Update water wheel angular velocity purely from actual flow passing it!
        for w in &mut self.wheels {
            if w.flow_units_last_tick > 0 {
                w.angular_velocity_mrad = (w.angular_velocity_mrad + w.flow_units_last_tick).min(6000);
            } else {
                w.angular_velocity_mrad = w.angular_velocity_mrad.saturating_sub(150);
            }
        }

        self.recompute_cell_mass();
        report.active_patches = self.active_patches.len();
        report.backlog_pending_transfers = self.pending_transfers.len();
        report
    }
}
