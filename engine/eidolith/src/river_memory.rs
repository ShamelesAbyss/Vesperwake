//! LIVING PLANET V — The River Remembers.
//!
//! Pure, safe Rust (`#![forbid(unsafe_code)]`) bounded hydraulic channel, waterworks
//! family selection, Lantern Marl eligibility, Sluice Pick metered grates, and
//! Waterline Lamp state. Uses conservative integer accounting only.

use std::collections::{BTreeMap, BTreeSet};

use crate::vesper_world::crc32_ieee;
use crate::worldforge::terrain::Province;
use crate::worldforge::world_plan::{ReservationKind, WorldPlan};

pub const RIVER_MAGIC: &[u8; 4] = b"RVR1";
pub const RIVER_VERSION: u16 = 1;
pub const CHANNEL_MAX_CAPACITY: u32 = 10_000;
pub const MARL_HYDRATION_THRESHOLD: u32 = 30;
pub const MARL_MAX_CAPACITY: u32 = 12;
pub const DEFAULT_GRATE_RATE: u16 = 120;

/// Recipe IDs extending `vesper_world::RECIPE_*` (`0..=3`).
pub const RECIPE_SLUICE_PICK: u32 = 4;
pub const RECIPE_WATERLINE_LAMP: u32 = 5;

#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash)]
#[repr(u8)]
pub enum WaterworksFamily {
    HighLeat = 1,
    DrownedOrchard = 2,
    DryEngine = 3,
    /// Fallback when a seed has no ideal natural site family.
    SalvagedIntake = 4,
}

impl WaterworksFamily {
    pub fn label(self) -> &'static str {
        match self {
            Self::HighLeat => "High Leat",
            Self::DrownedOrchard => "Drowned Orchard",
            Self::DryEngine => "Dry Engine",
            Self::SalvagedIntake => "Salvaged Intake",
        }
    }
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct SiteSelection {
    pub family: WaterworksFamily,
    pub anchor_x: i32,
    pub anchor_y: i32,
    pub rejected_reasons: Vec<&'static str>,
}

/// Deterministically select a Continental waterworks family from the pre-stream `WorldPlan`.
/// Tracks explicit rejection reasons for proposals that do not fit the seed's geography.
pub fn select_waterworks(plan: &WorldPlan) -> SiteSelection {
    let mut rejected = Vec::new();
    let aq = plan.reservation(ReservationKind::AqueductSpan);
    let anchor_x = aq.map_or(plan.spawn_x + 12, |r| r.anchor_x);
    let altitude=if plan.watershed.is_some() { aq.map_or(plan.spawn_y, |r|r.anchor_y) } else {plan.spawn_y};
    let anchor_y = altitude - plan.y_offset;

    let prov = plan
        .surface_regions
        .iter()
        .find(|s| anchor_x >= s.left && anchor_x <= s.right)
        .map(|s| s.province)
        .unwrap_or(Province::Meadow);

    let relief = plan.sea_y - altitude;
    let family = match prov {
        Province::Highlands | Province::Alpine if relief >= 14 => WaterworksFamily::HighLeat,
        Province::Wetland | Province::Shore => {
            rejected.push("high_leat_insufficient_drop");
            WaterworksFamily::DrownedOrchard
        }
        Province::DryBasin => {
            rejected.push("high_leat_insufficient_drop");
            rejected.push("drowned_orchard_no_standing_basin");
            WaterworksFamily::DryEngine
        }
        Province::Forest | Province::Meadow if relief >= 12 => WaterworksFamily::HighLeat,
        Province::Forest | Province::Meadow => {
            rejected.push("high_leat_insufficient_drop");
            rejected.push("drowned_orchard_not_wetland");
            WaterworksFamily::DryEngine
        }
        _ => {
            rejected.push("no_ideal_natural_family");
            WaterworksFamily::SalvagedIntake
        }
    };

    SiteSelection {
        family,
        anchor_x,
        anchor_y,
        rejected_reasons: rejected,
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum GrateError {
    NotOwned,
    OutOfRange,
    Protected,
    AlreadyGrated,
    NoComponent,
    InsufficientDisplacementCapacity,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum MarlStatus {
    InertNoFlow,
    DormantNodules { progress: u32, needed: u32 },
    HydratedReady { available: u32 },
    DepletedAtCapacity,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct WaterlineReading {
    pub x: i32,
    pub y: i32,
    pub level: u16,
    pub rising: bool,
    pub alert: bool,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct RiverStepReport {
    pub transferred: u32,
    pub drained: u32,
    pub active_flow_rate: u32,
    pub wheel_rpm: u16,
    pub marl_matured: bool,
    pub acoustic_breakthrough: bool,
}

/// Conservative, deterministic, bounded hydraulic channel for one Continental world.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct RiverChannel {
    pub family: WaterworksFamily,
    // --- Durable facts (persist across dry spells & reloads) ---
    pub regent_claimed: bool,
    pub aqueduct_restored: bool,
    pub marl_recipe_learned: bool,
    pub owns_sluice_pick: bool,
    pub marl_harvested_total: u32,
    pub prepared_clay_beds: BTreeSet<(i32, i32)>,
    pub grates: BTreeMap<(i32, i32), u16>,
    pub waterline_lamps: Vec<(i32, i32)>,
    // --- Live operating state (conserved integer accounting) ---
    pub source_enabled: bool,
    pub gate_open: bool,
    pub drain_open: bool,
    pub sand_plugs: BTreeSet<(i32, i32)>,
    pub initial_volume: u64,
    pub total_sourced: u64,
    pub total_drained: u64,
    pub total_evaporated: u64,
    pub stored_volume: u32,
    pub buffered_volume: u32,
    pub reservoir_capacity: u32,
    pub source_rate: u32,
    pub drain_rate: u32,
    pub active_flow_rate: u32,
    pub prev_flow_rate: u32,
    pub wheel_rpm: u16,
    pub marl_hydration_ticks: u32,
    pub marl_available: u32,
    pub dormant_nodules: u32,
    pub tick: u64,
    /// Cross-region single-owner pending handoff counter (no duplication across border oscillation).
    pub boundary_handoff_pending: u32,
    pub last_waterline_level: u16,
}

impl RiverChannel {
    pub fn new(family: WaterworksFamily) -> Self {
        let initial = match family {
            WaterworksFamily::DrownedOrchard => 2_400,
            WaterworksFamily::HighLeat => 1_200,
            WaterworksFamily::DryEngine => 200,
            WaterworksFamily::SalvagedIntake => 600,
        };
        Self {
            family,
            regent_claimed: false,
            aqueduct_restored: false,
            marl_recipe_learned: false,
            owns_sluice_pick: false,
            marl_harvested_total: 0,
            prepared_clay_beds: BTreeSet::new(),
            grates: BTreeMap::new(),
            waterline_lamps: Vec::new(),
            source_enabled: true,
            gate_open: false,
            drain_open: family == WaterworksFamily::HighLeat,
            sand_plugs: BTreeSet::new(),
            initial_volume: u64::from(initial),
            total_sourced: 0,
            total_drained: 0,
            total_evaporated: 0,
            stored_volume: initial,
            buffered_volume: 0,
            reservoir_capacity: CHANNEL_MAX_CAPACITY,
            source_rate: match family {
                WaterworksFamily::DryEngine => 40,
                _ => 120,
            },
            drain_rate: 100,
            active_flow_rate: 0,
            prev_flow_rate: 0,
            wheel_rpm: 0,
            marl_hydration_ticks: 0,
            marl_available: 0,
            dormant_nodules: 2, // early excavators can collect inert nodules before victory
            tick: 0,
            boundary_handoff_pending: 0,
            last_waterline_level: (initial / 10) as u16,
        }
    }

    /// Exact mass conservation check: LHS == RHS always.
    #[inline]
    pub fn conservation_holds(&self) -> bool {
        let lhs = u128::from(self.stored_volume)
            + u128::from(self.buffered_volume)
            + u128::from(self.boundary_handoff_pending)
            + u128::from(self.total_drained)
            + u128::from(self.total_evaporated);
        let rhs = u128::from(self.initial_volume) + u128::from(self.total_sourced);
        lhs == rhs
    }

    /// Advance one fixed simulation tick.
    /// Guarantees:
    /// - A full stagnant pool (`!drain_open` or plugged) NEVER powers the wheel (`wheel_rpm == 0`).
    /// - Sand plugs halt flow immediately and restarting resumes cleanly when cleared.
    /// - No infinite resource minting from threshold oscillation.
    pub fn step(&mut self) -> RiverStepReport {self.advance(false)}

    // The production span has a distinct outlet. Transfer exactly once, then
    // let the wheel and the beds respond to arrival on the following beat.
    pub(crate) fn step_conduit(&mut self)->RiverStepReport{self.advance(true)}
    fn advance(&mut self,span:bool)->RiverStepReport {
        self.tick = self.tick.saturating_add(1);
        self.prev_flow_rate = self.active_flow_rate;
        let prev_level = self.waterline_level();

        // 1. Source intake into reservoir (bounded by capacity).
        if self.source_enabled && self.sand_plugs.is_empty() {
            let room = self
                .reservoir_capacity
                .saturating_sub(self.stored_volume + self.buffered_volume + self.boundary_handoff_pending);
            let inflow = self.source_rate.min(room);
            self.stored_volume += inflow;
            self.total_sourced += u64::from(inflow);
        }

        // 2. Active channel transfer: requires open gate + no sand plugs + open downstream capacity.
        let min_grate = self
            .grates
            .values()
            .copied()
            .map(u32::from)
            .min()
            .unwrap_or(u32::MAX);
        let max_transfer = if self.gate_open && self.sand_plugs.is_empty() && self.drain_open {
            self.drain_rate.min(min_grate)
        } else {
            0
        };

        let transferred = self.stored_volume.min(max_transfer);
        self.stored_volume -= transferred;
        self.buffered_volume += transferred;

        // 3. Downstream drain releases buffered water when flowing.
        let drained = if span {
            let arrived = if self.drain_open && self.sand_plugs.is_empty() {
                self.commit_boundary_handoff(self.drain_rate)
            } else {0};
            self.begin_boundary_handoff(transferred);
            arrived
        } else if self.drain_open && self.sand_plugs.is_empty() {
            let d = self.buffered_volume.min(self.drain_rate);
            self.buffered_volume -= d;
            self.total_drained += u64::from(d);
            d
        } else {
            0
        };

        let delivered=if span{drained}else{transferred};
        self.active_flow_rate = delivered;
        // Stagnant full pool produces ZERO RPM.
        self.wheel_rpm = if delivered > 0 {
            ((delivered * 60) / self.drain_rate.max(1)).clamp(6, 90) as u16
        } else {
            0
        };

        // 4. Lantern Marl hydration advances ONLY under sustained regulated flow + Marsh Seal.
        let mut marl_matured = false;
        if self.regent_claimed && self.aqueduct_restored && delivered >= 20 {
            self.marl_hydration_ticks = self.marl_hydration_ticks.saturating_add(1);
            let expected = (self.marl_hydration_ticks / MARL_HYDRATION_THRESHOLD)
                .min(MARL_MAX_CAPACITY);
            if expected > self.marl_harvested_total + self.marl_available {
                self.marl_available = expected - self.marl_harvested_total;
                marl_matured = true;
            }
        }

        let breakthrough = self.prev_flow_rate == 0 && delivered > 0;
        self.last_waterline_level = prev_level;
        RiverStepReport {
            transferred,
            drained,
            active_flow_rate: self.active_flow_rate,
            wheel_rpm: self.wheel_rpm,
            marl_matured,
            acoustic_breakthrough: breakthrough,
        }
    }

    /// Mass-conserving solid placement inside the channel. Refuses placement if it would erase water.
    pub fn try_place_solid(&mut self, displace_units: u32) -> Result<(), GrateError> {
        let free = self
            .reservoir_capacity
            .saturating_sub(self.stored_volume + self.buffered_volume + self.boundary_handoff_pending);
        if displace_units > free {
            return Err(GrateError::InsufficientDisplacementCapacity);
        }
        Ok(())
    }

    /// Transfer a chunk-border quantum under single-owner accounting (never duplicated).
    pub fn begin_boundary_handoff(&mut self, units: u32) -> u32 {
        let take = self.buffered_volume.min(units);
        self.buffered_volume -= take;
        self.boundary_handoff_pending += take;
        take
    }

    pub fn commit_boundary_handoff(&mut self, units: u32) -> u32 {
        let done = self.boundary_handoff_pending.min(units);
        self.boundary_handoff_pending -= done;
        self.total_drained += u64::from(done);
        done
    }

    /// Query Lantern Marl growth status without mutating state.
    pub fn marl_status(&self) -> MarlStatus {
        if self.marl_available > 0 {
            return MarlStatus::HydratedReady {
                available: self.marl_available,
            };
        }
        if self.marl_harvested_total >= MARL_MAX_CAPACITY {
            return MarlStatus::DepletedAtCapacity;
        }
        if self.regent_claimed && self.aqueduct_restored && self.active_flow_rate >= 20 {
            return MarlStatus::DormantNodules {
                progress: self.marl_hydration_ticks % MARL_HYDRATION_THRESHOLD,
                needed: MARL_HYDRATION_THRESHOLD,
            };
        }
        MarlStatus::InertNoFlow
    }

    /// Harvest one Lantern Marl (either hydrated post-restoration OR inert nodule early).
    /// Early-harvested nodules remain usable after restoration.
    pub fn harvest_marl(&mut self) -> bool {
        if self.marl_available > 0 {
            self.marl_available -= 1;
            self.marl_harvested_total += 1;
            self.marl_recipe_learned = true;
            return true;
        }
        if self.dormant_nodules > 0 {
            self.dormant_nodules -= 1;
            return true;
        }
        false
    }

    /// Install a metered drainage grate with the Sluice Pick.
    pub fn install_grate(&mut self, x: i32, y: i32, max_rate: u16, protected: bool) -> Result<(), GrateError> {
        if !self.owns_sluice_pick {
            return Err(GrateError::NotOwned);
        }
        if protected {
            return Err(GrateError::Protected);
        }
        if self.grates.contains_key(&(x, y)) {
            return Err(GrateError::AlreadyGrated);
        }
        self.grates.insert((x, y), max_rate.max(10));
        Ok(())
    }

    /// Remove a metered grate and return recovery success so components are never lost.
    pub fn remove_grate(&mut self, x: i32, y: i32) -> Result<u16, GrateError> {
        self.grates.remove(&(x, y)).ok_or(GrateError::NoComponent)
    }

    #[inline]
    pub fn waterline_level(&self) -> u16 {
        ((self.stored_volume + self.buffered_volume) / 10).min(u32::from(u16::MAX)) as u16
    }

    pub fn waterline_readings(&self) -> Vec<WaterlineReading> {
        let level = self.waterline_level();
        let rising = level > self.last_waterline_level;
        let alert = level >= 180;
        self.waterline_lamps
            .iter()
            .map(|&(x, y)| WaterlineReading {
                x,
                y,
                level,
                rising,
                alert,
            })
            .collect()
    }

    /// Compact deterministic binary codec for mid-flow save/reopen continuity.
    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(96 + self.grates.len() * 10 + self.waterline_lamps.len() * 8);
        out.extend_from_slice(RIVER_MAGIC);
        out.extend_from_slice(&RIVER_VERSION.to_be_bytes());
        out.push(self.family as u8);
        let flags = u8::from(self.regent_claimed)
            | (u8::from(self.aqueduct_restored) << 1)
            | (u8::from(self.marl_recipe_learned) << 2)
            | (u8::from(self.owns_sluice_pick) << 3)
            | (u8::from(self.source_enabled) << 4)
            | (u8::from(self.gate_open) << 5)
            | (u8::from(self.drain_open) << 6);
        out.push(flags);
        out.extend_from_slice(&self.initial_volume.to_be_bytes());
        out.extend_from_slice(&self.total_sourced.to_be_bytes());
        out.extend_from_slice(&self.total_drained.to_be_bytes());
        out.extend_from_slice(&self.total_evaporated.to_be_bytes());
        out.extend_from_slice(&self.stored_volume.to_be_bytes());
        out.extend_from_slice(&self.buffered_volume.to_be_bytes());
        out.extend_from_slice(&self.boundary_handoff_pending.to_be_bytes());
        out.extend_from_slice(&self.active_flow_rate.to_be_bytes());
        out.extend_from_slice(&self.wheel_rpm.to_be_bytes());
        out.extend_from_slice(&self.last_waterline_level.to_be_bytes());
        out.extend_from_slice(&self.marl_hydration_ticks.to_be_bytes());
        out.extend_from_slice(&self.marl_available.to_be_bytes());
        out.extend_from_slice(&self.marl_harvested_total.to_be_bytes());
        out.extend_from_slice(&self.dormant_nodules.to_be_bytes());
        out.extend_from_slice(&self.tick.to_be_bytes());
        out.extend_from_slice(&(self.grates.len() as u16).to_be_bytes());
        for (&(x, y), &rate) in &self.grates {
            out.extend_from_slice(&x.to_be_bytes());
            out.extend_from_slice(&y.to_be_bytes());
            out.extend_from_slice(&rate.to_be_bytes());
        }
        out.extend_from_slice(&(self.sand_plugs.len() as u16).to_be_bytes());
        for &(x, y) in &self.sand_plugs {
            out.extend_from_slice(&x.to_be_bytes());
            out.extend_from_slice(&y.to_be_bytes());
        }
        out.extend_from_slice(&(self.waterline_lamps.len() as u16).to_be_bytes());
        for &(x, y) in &self.waterline_lamps {
            out.extend_from_slice(&x.to_be_bytes());
            out.extend_from_slice(&y.to_be_bytes());
        }
        let crc = crc32_ieee(&out);
        out.extend_from_slice(&crc.to_be_bytes());
        out
    }

    pub fn decode(bytes: &[u8]) -> Result<Self, &'static str> {
        if bytes.len() < 86 {
            return Err("river state truncated");
        }
        let body = &bytes[..bytes.len() - 4];
        let stored_crc = u32::from_be_bytes(bytes[bytes.len() - 4..].try_into().unwrap());
        if stored_crc != crc32_ieee(body) {
            return Err("river state crc mismatch");
        }
        if &body[..4] != RIVER_MAGIC {
            return Err("bad river magic");
        }
        let ver = u16::from_be_bytes(body[4..6].try_into().unwrap());
        if ver != RIVER_VERSION {
            return Err("unsupported river version");
        }
        let family = match body[6] {
            1 => WaterworksFamily::HighLeat,
            2 => WaterworksFamily::DrownedOrchard,
            3 => WaterworksFamily::DryEngine,
            4 => WaterworksFamily::SalvagedIntake,
            _ => return Err("unknown waterworks family"),
        };
        let flags = body[7];
        let mut cur = 8usize;
        let read_u64 = |c: &mut usize| -> Result<u64, &'static str> {
            let b = body.get(*c..*c + 8).ok_or("trunc u64")?;
            *c += 8;
            Ok(u64::from_be_bytes(b.try_into().unwrap()))
        };
        let read_u32 = |c: &mut usize| -> Result<u32, &'static str> {
            let b = body.get(*c..*c + 4).ok_or("trunc u32")?;
            *c += 4;
            Ok(u32::from_be_bytes(b.try_into().unwrap()))
        };
        let read_i32 = |c: &mut usize| -> Result<i32, &'static str> {
            Ok(read_u32(c)? as i32)
        };
        let read_u16 = |c: &mut usize| -> Result<u16, &'static str> {
            let b = body.get(*c..*c + 2).ok_or("trunc u16")?;
            *c += 2;
            Ok(u16::from_be_bytes(b.try_into().unwrap()))
        };

        let mut ch = Self::new(family);
        ch.regent_claimed = flags & 1 != 0;
        ch.aqueduct_restored = flags & 2 != 0;
        ch.marl_recipe_learned = flags & 4 != 0;
        ch.owns_sluice_pick = flags & 8 != 0;
        ch.source_enabled = flags & 16 != 0;
        ch.gate_open = flags & 32 != 0;
        ch.drain_open = flags & 64 != 0;
        ch.initial_volume = read_u64(&mut cur)?;
        ch.total_sourced = read_u64(&mut cur)?;
        ch.total_drained = read_u64(&mut cur)?;
        ch.total_evaporated = read_u64(&mut cur)?;
        ch.stored_volume = read_u32(&mut cur)?;
        ch.buffered_volume = read_u32(&mut cur)?;
        ch.boundary_handoff_pending = read_u32(&mut cur)?;
        ch.active_flow_rate = read_u32(&mut cur)?;
        ch.prev_flow_rate = ch.active_flow_rate;
        ch.wheel_rpm = read_u16(&mut cur)?;
        ch.last_waterline_level = read_u16(&mut cur)?;
        ch.marl_hydration_ticks = read_u32(&mut cur)?;
        ch.marl_available = read_u32(&mut cur)?;
        ch.marl_harvested_total = read_u32(&mut cur)?;
        ch.dormant_nodules = read_u32(&mut cur)?;
        ch.tick = read_u64(&mut cur)?;
        ch.grates.clear();
        let ng = read_u16(&mut cur)? as usize;
        for _ in 0..ng {
            let x = read_i32(&mut cur)?;
            let y = read_i32(&mut cur)?;
            let r = read_u16(&mut cur)?;
            ch.grates.insert((x, y), r);
        }
        ch.sand_plugs.clear();
        let np = read_u16(&mut cur)? as usize;
        for _ in 0..np {
            let x = read_i32(&mut cur)?;
            let y = read_i32(&mut cur)?;
            ch.sand_plugs.insert((x, y));
        }
        ch.waterline_lamps.clear();
        let nl = read_u16(&mut cur)? as usize;
        for _ in 0..nl {
            let x = read_i32(&mut cur)?;
            let y = read_i32(&mut cur)?;
            ch.waterline_lamps.push((x, y));
        }
        if cur != body.len() {
            return Err("river state trailing bytes");
        }
        let defaults=Self::new(family);
        if flags & 128 != 0 || ch.initial_volume!=defaults.initial_volume
           || ch.total_sourced>i64::MAX as u64 || ch.tick>i64::MAX as u64
           || ch.dormant_nodules>2 || ch.marl_available>MARL_MAX_CAPACITY
           || ch.marl_harvested_total>MARL_MAX_CAPACITY
           || ch.active_flow_rate>ch.drain_rate || ch.wheel_rpm>90
           || ch.grates.len()!=ng || ch.sand_plugs.len()!=np
           || ch.grates.values().any(|&r|r<10)
           || ch.waterline_lamps.iter().collect::<BTreeSet<_>>().len()!=nl
           || u64::from(ch.stored_volume)+u64::from(ch.buffered_volume)+u64::from(ch.boundary_handoff_pending)>u64::from(CHANNEL_MAX_CAPACITY)
        {return Err("invalid river counters or duplicate device");}
        if !ch.conservation_holds() {
            return Err("river conservation invariant violated");
        }
        Ok(ch)
    }
}
