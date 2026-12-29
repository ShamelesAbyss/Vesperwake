//! Authoritative Vesperwake gameplay simulation, terrain edit journal, binary VSPR v1–v3
//! save codec, and Bell Below encounter state machine.
//!
//! Pure, safe Rust (`#![forbid(unsafe_code)]`). Single writer for world state, movement,
//! collision, mining, placement, crafting, inventory, camps, switchbacks, persistence, and
//! the Bell Below encounter when attached through `EidolithRuntime`.

use crate::genesis::{Cell, Habitat, Matter};
use crate::worldforge::{
    deep_country,
    terrain::{Province, TerrainProfile, TERRAIN_PROFILE_VERSION},
    world_plan::{
        DeepCellMeta, DeepMaterialId, ReservationKind,
        TERRAIN_PROFILE_VERSION_DEEP_COUNTRY, WorldPlan,
    },
    WorldKey,
};
use std::collections::{BTreeMap, BTreeSet};


// Transient. An interrupt is never banked in a save or across landings.
#[derive(Clone, Copy, Debug, Default)]
pub(crate) struct Swoop {
    pub remaining: u8,
    pub spent: bool,
    pub contact: Option<(f32, f32)>,
    pub left: bool,
}

pub const TILE_AIR: u8 = 0;
pub const TILE_MOSS: u8 = 1;
pub const TILE_EARTH: u8 = 2;
pub const TILE_STONE: u8 = 3;
pub const TILE_LUMEN: u8 = 4;
pub const TILE_BEDROCK: u8 = 5;

pub const MINE_REJECTED: i32 = 0;
pub const MINE_ALREADY_WORKED: i32 = 1;
pub const MINE_WORKING: i32 = 2;
pub const MINE_MINED: i32 = 3;
pub const MINE_EDIT_LIMIT: i32 = 4;
pub const MINE_STOCK_LIMIT: i32 = 5;
pub const MINE_INSUFFICIENT_TOOL: i32 = 6;
pub const MINE_VEIN_LIMIT: i32 = 7;

pub const PLACE_READY: i32 = 0;
pub const PLACE_INVALID_MATERIAL: i32 = 1;
pub const PLACE_OUT_OF_REACH: i32 = 2;
pub const PLACE_NO_STOCK: i32 = 3;
pub const PLACE_OCCUPIED: i32 = 4;
pub const PLACE_BODY_OVERLAP: i32 = 5;
pub const PLACE_EDIT_LIMIT: i32 = 6;

pub const RECIPE_PRESS_STONE: u32 = 0;
pub const RECIPE_KINDLE_LUMEN: u32 = 1;
pub const RECIPE_FLINT_KNIFE: u32 = 2;
pub const RECIPE_COPPER_PICK: u32 = 3;

pub const BELL_IDLE: i32 = 0;
pub const BELL_TELLS: i32 = 1;
pub const BELL_STAGGERED: i32 = 2;
pub const BELL_BLOCKED: i32 = 3;
pub const BELL_DODGED: i32 = 4;
pub const BELL_HIT: i32 = 5;
pub const BELL_DORMANT: i32 = 6;
pub const BELL_QUIET: i32 = 7;
pub const BELL_RETREATED: i32 = 8;

pub const HZ: i64 = 60;
pub const MAX_EDITS: usize = 8192;
/// Reserved independently from build edits, when a natural ore cell is first cut.
pub const MAX_DEPLETED_VEINS: usize = 20_480;
pub const SWITCHBACK_STONE_COST: i32 = 3;
pub const CAMP_MOSS_COST: i32 = 2;
pub const CAMP_STONE_COST: i32 = 1;
pub const WEATHER_TICKS: i64 = 1_800;
pub const MAX_SAVE_LENGTH: usize = 104 + 9 * MAX_EDITS;
mod continental_save;
mod vein_save;
pub mod forge_preview;
pub use continental_save::MAX_NATIVE_SAVE_LENGTH;
pub const BELL_LANE_REACH: i32 = 7;
const BELL_BREAK: i64 = 48;

const LIMIT: i32 = 1_000_000;
pub(crate) const BODY_RIGHT_EDGE: f64 = 0.279_999;
const VSPR_MAGIC: u32 = 0x5653_5052;

const MIX_A: u64 = (-7_046_029_254_386_353_131i64) as u64;
const MIX_B: u64 = (-4_658_895_280_553_007_687i64) as u64;
const MIX_C: u64 = (-7_723_592_293_110_705_685i64) as u64;

/// Exact IEEE 802.3 CRC32 (matches `java.util.zip.CRC32`), pure safe Rust.
pub fn crc32_ieee(bytes: &[u8]) -> u32 {
    let mut crc = 0xFFFF_FFFFu32;
    for &b in bytes {
        crc ^= u32::from(b);
        for _ in 0..8 {
            let mask = (crc & 1).wrapping_neg();
            crc = (crc >> 1) ^ (0xEDB8_8320u32 & mask);
        }
    }
    !crc
}

#[inline]
fn biome_for_column(x: i32) -> (i32, i64) {
    // Matches RegionClimate.at(x): (rainThreshold, regrowTicks)
    match (x.div_euclid(96) + 1).rem_euclid(4) {
        0 | 1 => (3, 60), // LANTERNFEN
        _ => (1, 240),    // VITRIAL_STEPPE
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BellSite {
    pub x: i32,
    pub y: i32,
    pub lamp_x: i32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BellView {
    pub state: i32,
    pub site: Option<BellSite>,
    pub resonance: i32,
    pub focus: i32,
    pub remaining: i64,
    pub guard_window: bool,
}

impl Default for BellView {
    fn default() -> Self {
        Self {
            state: BELL_IDLE,
            site: None,
            resonance: 3,
            focus: 3,
            remaining: 0,
            guard_window: false,
        }
    }
}

#[derive(Debug, Clone)]
pub struct BellTrial {
    // view.site is the live field lock. The last result can still identify
    // its lamp for the Android notice after ordinary play has resumed.
    finished_site: Option<BellSite>,
    session_id: u64,
    ends: i64,
    last: i64,
    rest_until: i64,
    guard_lead: i32,
    held: bool,
    primed: bool,
    signals: i32,
    focus: i32,
    pub view: BellView,
}

impl Default for BellTrial {
    fn default() -> Self {
        Self {
            finished_site: None,
            session_id: 0,
            ends: 0,
            last: -1,
            rest_until: 0,
            guard_lead: 20,
            held: false,
            primed: false,
            signals: 3,
            focus: 3,
            view: BellView::default(),
        }
    }
}

impl BellTrial {
    fn result(&self) -> BellView {
        BellView {
            site: self.view.site.or(self.finished_site),
            ..self.view
        }
    }

    fn finish(&mut self, state: i32) -> BellView {
        if let Some(site) = self.view.site {
            self.finished_site = Some(site);
            self.view = BellView {
                state,
                site: None,
                resonance: self.signals,
                focus: self.focus,
                remaining: 0,
                guard_window: false,
            };
        }
        self.result()
    }
}

/// An immutable generator and coordinate transform, not a second edit owner.
/// Pins `terrain_version` (`1` = legacy Continental, `2` = Deep Country) so old
/// saves always reopen against the exact generator that created them.
#[derive(Debug, Clone)]
struct ContinentalTerrain {
    key: WorldKey,
    terrain_version: u16,
    terrain: TerrainProfile,
    plan: Option<WorldPlan>,
    y_offset: i32,
    width: i32,
    height: i32,
}

use crate::worldforge::watershed::ForgeConfig;
impl ContinentalTerrain {
    fn new_versioned(key: WorldKey, terrain_version: u16, forge: ForgeConfig) -> Option<Self> {
        if !forge.valid() || terrain_version != crate::worldforge::watershed::UNIFIED && forge != ForgeConfig::default() {
            return None;
        }
        if key.id == [0; 16] {
            return None;
        }
        if !matches!(
            terrain_version,
            TERRAIN_PROFILE_VERSION | TERRAIN_PROFILE_VERSION_DEEP_COUNTRY | crate::worldforge::watershed::VERSION | crate::worldforge::watershed::COSMO_RIVER | crate::worldforge::watershed::UNIFIED
        ) {
            return None;
        }
        let terrain = TerrainProfile::new(key);
        let (width, height) = key.size.dimensions();
        let plan = if terrain_version == crate::worldforge::watershed::VERSION {
            Some(crate::worldforge::watershed::Watershed::build(key)?)
        } else if terrain_version == crate::worldforge::watershed::UNIFIED {
            Some(crate::worldforge::watershed::Watershed::configured(key,forge)?)
        } else if terrain_version == crate::worldforge::watershed::COSMO_RIVER {
            Some(crate::worldforge::watershed::Watershed::overdrive(key)?)
        } else if terrain_version == TERRAIN_PROFILE_VERSION_DEEP_COUNTRY {
            Some(WorldPlan::build(key)?)
        } else {
            None
        };
        let y_offset = plan
            .as_ref()
            .map_or_else(|| terrain.column(0).map(|c| c.surface_y - 8), |p| Some(p.y_offset))?;
        Some(Self {
            key,
            terrain_version,
            terrain,
            plan,
            y_offset,
            width,
            height,
        })
    }

    fn cell(&self, x: i32, y: i32) -> Option<Cell> {
        let wy = y.checked_add(self.y_offset)?;
        if let Some(ref plan) = self.plan {
            deep_country::sample_cell(self.terrain, plan, x, wy)
        } else {
            self.terrain.cell(x, wy)
        }
    }

    fn surface(&self, x: i32) -> Option<i32> {
        if let Some(ref plan) = self.plan {
            if let Some(w) = &plan.watershed { return Some(w.column(x)?.surface_y - self.y_offset); }
            if let Some(reserved_y) = plan.reserved_surface_y(x) {
                return Some(reserved_y - self.y_offset);
            }
        }
        Some(self.terrain.column(x)?.surface_y - self.y_offset)
    }

    pub(crate) fn editable(&self, x: i32, y: i32) -> bool {
        (-self.width / 2..self.width / 2).contains(&x)
            && (-self.y_offset..self.height - 2 - self.y_offset).contains(&y)
    }

    fn deep_meta(&self, x: i32, y: i32) -> DeepCellMeta {
        let Some(ref plan) = self.plan else {
            return DeepCellMeta::default();
        };
        let Some(wy) = y.checked_add(self.y_offset) else {
            return DeepCellMeta::default();
        };
        deep_country::cell_meta(plan, x, wy)
    }
}

#[derive(Debug, Clone)]
pub struct VesperWorld {
    pub(crate) river_glow: crate::river_glow::RiverGlow,
    pub(crate) river_view: crate::river_view::RiverView,
    #[cfg(feature = "horizon-comparison")]
    pub(crate) horizon: crate::horizon_view::HorizonView,
    continental: Option<ContinentalTerrain>,

    pub seed: i64,
    pub x: f64,
    pub y: f64,
    pub vy: f64,
    pub jump_held: bool,
    pub grounded_last_tick: bool,
    pub clock_ticks: i64,
    pub terrain_epoch: i64,
    pub owns_mossbound_pick: bool,
    pub inventory: [i32; 6],
    pub(crate) edits: BTreeMap<(i32, i32), u8>,
    pub lamp_count: i64,
    mining_x: i32,
    mining_y: i32,
    mining_tile: u8,
    pub mining_progress: i32,
    // Presentation only. Never serialized or reused to award the next strike.
    mining_assisted: bool,
    last_mining_tick: i64,
    pub world_session_id: u64,
    pub last_edit_event_id: u64,
    pub qa_force_reject_edits: bool,
    pub bell: BellTrial,
    pub(crate) road: crate::water_road::Road,
    // Derived Classic plan and inspection only. Never written to VSPR.
    pub(crate) works: std::sync::OnceLock<Option<crate::water_sites::Site>>,
    pub(crate) lift_ticks: u8,
    // Live Wellrise source (seal column, floor, bank side). The ordinary
    // lift clock owns the drive. Neither it nor this anchor enters a save.
    pub(crate) wellrise: Option<(i32, i32, i32)>,
    // Only the paid hardware persists. A returning hero must choose to ride again.
    pub(crate) winding: bool,
    // The grove journal owns the bond. No flight state enters a save.
    pub(crate) gliding: bool,
    pub(crate) wing_left: bool,
    pub(crate) wing_farewell: u8,
    pub(crate) swoop: Swoop,
    pub wild: crate::wild::Wild,
    pub roots: crate::roots::Roots,
    pub(crate) routes: std::sync::OnceLock<crate::trails::Plan>,
    // Optional high landing above a wind belfry. Derived only on approach.
    pub(crate) sky_belfry: std::sync::OnceLock<Option<crate::trails::Ruin>>,
    pub(crate) rating: Option<(i64,crate::water_sites::Status)>,
    /// Canonical `WorldSizePreset` ordinal (default `2` = Medium for legacy & standard worlds).
    pub geometry_preset: u8,
    /// Living Planet tool tier: `0` = hands/base, `1` = Flint Knife, `2` = Copper Pick.
    pub tool_tier: u8,
    /// Living Planet mineral reserves (bounded `0..=MAX_EDITS`).
    pub flint: i32,
    pub copper: i32,
    pub iron: i32,
    /// Open seams are recoverable from old edit journals. Refilled seams need v6.
    /// A restored tile never consumes a terrain edit, even with a full vein journal.
    depleted_veins: BTreeSet<(i32, i32)>,
    pub leviathan: crate::leviathan_bridge::LeviathanCell,
}

impl VesperWorld {
    pub fn new(seed: i64, session_id: u64) -> Self {
        let mut w = Self {
            #[cfg(feature = "horizon-comparison")]
            horizon: Default::default(),
            river_glow: Default::default(),
            river_view: Default::default(),
            continental: None,
            seed,
            x: 0.5,
            y: 0.0,
            vy: 0.0,
            jump_held: false,
            grounded_last_tick: false,
            clock_ticks: 0,
            terrain_epoch: 0,
            owns_mossbound_pick: false,
            inventory: [0; 6],
            edits: BTreeMap::new(),
            lamp_count: 0,
            mining_x: 0,
            mining_y: 0,
            mining_tile: TILE_AIR,
            mining_progress: 0,
            mining_assisted: false,
            last_mining_tick: -1,
            world_session_id: session_id.max(1),
            last_edit_event_id: 0,
            qa_force_reject_edits: false,
            bell: BellTrial::default(),
            road: Default::default(),
            works: Default::default(),
            rating: None,
            lift_ticks: 0,
            wellrise: None,
            winding: false,
            gliding: false,
            wing_left: false,
            wing_farewell: 0,
            swoop: Swoop::default(),
            wild: Default::default(),
            roots: Default::default(),
            routes: Default::default(),
            sky_belfry: Default::default(),
            geometry_preset: crate::strata::WorldSizePreset::Medium as u8,
            tool_tier: 0,
            flint: 0,
            copper: 0,
            iron: 0,
            depleted_veins: BTreeSet::new(),
            leviathan: Default::default(),
        };
        w.y = f64::from(w.surface(0)) - 1.0;
        w
    }

    /// Exact match to Kotlin `Sandbox.begin(seed)`.
    pub fn begin(seed: i64, session_id: u64) -> Self {
        Self::new(seed, session_id).find_spawn()
    }

    /// Load the explicit opt-in generator pinned to an exact terrain profile version.
    /// Does not open or mutate Classic.
    pub fn new_continental_versioned(
        key: WorldKey,
        terrain_version: u16,
        session_id: u64,
    ) -> Option<Self> {
        Self::new_forged(key, terrain_version, session_id, ForgeConfig::default())
    }

    fn new_forged(key: WorldKey, terrain_version: u16, session_id: u64, forge: ForgeConfig) -> Option<Self> {
        let continental = ContinentalTerrain::new_versioned(key, terrain_version, forge)?;
        let mut world = Self::new(key.seed, session_id);
        world.continental = Some(continental);
        world.y = f64::from(world.surface(0)) - 1.0;
        Some(world)
    }

    pub fn begin_continental_versioned(
        key: WorldKey,
        terrain_version: u16,
        session_id: u64,
    ) -> Option<Self> {
        Self::start_forged(key, terrain_version, session_id, ForgeConfig::default())
    }

    pub fn begin_forged(key: WorldKey, session_id: u64, forge: ForgeConfig) -> Option<Self> {
        Self::start_forged(key, crate::worldforge::watershed::UNIFIED, session_id, forge)
    }

    fn start_forged(key: WorldKey, terrain_version: u16, session_id: u64, forge: ForgeConfig) -> Option<Self> {
        let mut world = Self::new_forged(key, terrain_version, session_id, forge)?;
        if let Some(plan) = world.continental.as_ref().and_then(|c| c.plan.as_ref()) {
            world.x = f64::from(plan.spawn_x) + 0.5;
            world.y = f64::from(plan.spawn_y - plan.y_offset) - 1.0;
            if !world.blocked(world.x, world.y) {
                world.hearth_anchor();
                return Some(world);
            }
        }
        if matches!(terrain_version,3..=5) { return None; }
        let mut world=world.find_spawn(); world.hearth_anchor(); Some(world)
    }

    /// Load a Continental world using the Deep Country v2 default generator.
    /// Old VPC1 v1 saves always decode through `new_continental_versioned(key, 1, sid)`.
    pub fn new_continental(key: WorldKey, session_id: u64) -> Option<Self> {
        Self::new_continental_versioned(key, TERRAIN_PROFILE_VERSION, session_id)
    }

    pub fn begin_continental(key: WorldKey, session_id: u64) -> Option<Self> {
        Self::begin_continental_versioned(key, TERRAIN_PROFILE_VERSION, session_id)
    }

    /// Create a brand-new v0.0.4 Deep Country (Continental v2) world with pre-stream `WorldPlan`.
    pub fn begin_deep_country(key: WorldKey, session_id: u64) -> Option<Self> {
        Self::begin_continental_versioned(key, TERRAIN_PROFILE_VERSION_DEEP_COUNTRY, session_id)
    }

    pub(crate) fn watershed_rules(&self) -> bool {
        self.world_plan().is_some_and(|p|p.watershed.is_some())
    }
    pub fn terrain_version(&self) -> u16 {
        self.continental.as_ref().map_or(0, |c| c.terrain_version)
    }

    pub fn world_plan(&self) -> Option<&WorldPlan> {
        self.continental.as_ref()?.plan.as_ref()
    }

    /// Stable Deep Country metadata (`biome`, `material`, `background`, `hazard`, `reward_tier`)
    /// directly consumable by LUMEN and Astra's art/tree/sand layers.
    pub fn deep_cell_meta(&self, x: i32, y: i32) -> DeepCellMeta {
        self.continental
            .as_ref()
            .map_or_else(DeepCellMeta::default, |c| c.deep_meta(x, y))
    }

    /// True once the Reed Regent is claimed or the aqueduct/mill is restored, opening
    /// the sealed `SluiceChamber` shortcut directly into Flooded Clay Chambers.
    pub fn aqueduct_sluice_open(&self) -> bool {
        self.road.regent_claimed() || self.road.aqueduct_restored() || self.roots.leat.as_ref().is_some_and(|l|l.water.aqueduct_restored)
    }

    pub fn continental_key(&self) -> Option<WorldKey> {
        self.continental.as_ref().map(|terrain| terrain.key)
    }

    /// Generator terrain metadata; player edits remain in the Vesper journal.
    /// Presenters must still read tile() for actual collision/solid art.
    pub fn continental_cell(&self, x: i32, y: i32) -> Option<Cell> {
        self.continental.as_ref()?.cell(x, y)
    }

    fn find_spawn(mut self) -> Self {
        let w = &mut self;
        for width in (1..=3).rev() {
            for distance in 0..=48 {
                for dir in [-1i32, 1i32] {
                    if distance == 0 && dir == 1 {
                        continue;
                    }
                    let sx = distance * dir;
                    let surf = w.surface(sx);
                    if ((sx - width)..=(sx + width)).all(|cx| w.surface(cx) == surf) {
                        let px = f64::from(sx) + 0.5;
                        let py = f64::from(surf) - 1.0;
                        if w.continental.is_some() && w.blocked(px, py) {
                            continue;
                        }
                        w.x = px;
                        w.y = py;
                        return self;
                    }
                }
            }
        }
        self
    }

    #[inline]
    fn hash(&self, x: i32, y: i32, salt: i32) -> i32 {
        Self::seed_hash(self.seed, x, y, salt)
    }

    #[inline]
    fn seed_hash(seed: i64, x: i32, y: i32, salt: i32) -> i32 {
        let mut v = (seed as u64)
            ^ ((x as i64 as u64).wrapping_mul(MIX_A))
            ^ ((y as i64 as u64).wrapping_mul(MIX_B))
            ^ (salt as i64 as u64);
        v = (v ^ (v >> 30)).wrapping_mul(MIX_B);
        v = (v ^ (v >> 27)).wrapping_mul(MIX_C);
        let lo = (v ^ (v >> 31)) as u32;
        (lo >> 1) as i32
    }

    #[inline]
    pub fn surface(&self, x: i32) -> i32 {
        if let Some(ref terrain) = self.continental {
            return terrain.surface(x).unwrap_or(8);
        }
        let c = x.div_euclid(16);
        let offset = x.rem_euclid(16);
        let a = (self.hash(c, 0, 7) % 9) - 4;
        let b = (self.hash(c + 1, 0, 7) % 9) - 4;
        8 + (a * (16 - offset) + b * offset).div_euclid(16)
    }

    #[inline]
    pub(crate) fn editable(&self, x: i32, y: i32) -> bool {
        if let Some(ref terrain) = self.continental {
            return terrain.editable(x, y);
        }
        x > -LIMIT && x < LIMIT && (-96..=127).contains(&y)
    }

    #[inline]
    fn natural_at_datum(&self, x: i32, y: i32, datum: i32) -> u8 {
        let depth = y - datum;
        if depth < 0 {
            return TILE_AIR;
        }
        if depth == 0 {
            return TILE_MOSS;
        }
        if depth <= 4 {
            return TILE_EARTH;
        }
        let cx = x.div_euclid(12);
        let cy = y.div_euclid(8);
        let lx = x.rem_euclid(12) - 5;
        let ly = y.rem_euclid(8) - 3;
        if depth >= 8 && self.hash(cx, cy, 83) % 3 == 0 && lx * lx + 2 * ly * ly < 20 {
            return TILE_AIR;
        }
        if self.hash(x, y, 41) % 57 < 3 {
            TILE_LUMEN
        } else {
            TILE_STONE
        }
    }

    #[inline]
    pub fn natural(&self, x: i32, y: i32) -> u8 {
        self.natural_classified(x, y, &mut 0)
    }

    pub(crate) fn natural_classified(&self, x: i32, y: i32, material: &mut u8) -> u8 {
        *material = 0;
        if let Some(ref terrain) = self.continental {
            return Self::classify_land(terrain, self.seed, self.aqueduct_sluice_open(), x, y, material);
        }
        if !self.editable(x, y) {
            TILE_BEDROCK
        } else {
            self.natural_at_datum(x, y, self.surface(x))
        }
    }

    /// Give HYPERION only the immutable generator metadata (the watershed
    /// itself is Arc-backed). No game state, edits or cache lock on workers.
    pub(crate) fn land_reader(&self) -> Option<impl Fn(i32, i32) -> u8 + Send + Sync + 'static> {
        let terrain = self.continental.clone()?;
        let seed = self.seed;
        let sluice = self.aqueduct_sluice_open();
        Some(move |x, y| {
            let mut material = 0;
            let tile = Self::classify_land(&terrain, seed, sluice, x, y, &mut material);
            tile | (material << 3)
        })
    }

    fn classify_land(
        terrain: &ContinentalTerrain,
        seed: i64,
        sluice: bool,
        x: i32,
        y: i32,
        material: &mut u8,
    ) -> u8 {
        // Dynamic Reed Regent / aqueduct sluice: when restored, break the 2-tile
        // stone seal at the top of `SluiceChamber` so a new shortcut route opens.
        if let Some(ref plan) = terrain.plan {
            if sluice {
                if let Some(wy) = y.checked_add(terrain.y_offset) {
                    if let Some(sc) = plan.reservation(ReservationKind::SluiceChamber) {
                        let dy = wy - if plan.watershed.is_some() { sc.top - 2 } else { plan.spawn_y };
                        if (2..=3).contains(&dy) && (x == sc.anchor_x || x == sc.anchor_x + 1) {
                            return TILE_AIR;
                        }
                    }
                }
            }
        }
        let mut source = None;
        let cell = if terrain.terrain_version >= crate::worldforge::watershed::COSMO_RIVER {
            terrain.plan.as_ref().and_then(|plan| {
                plan.watershed.as_ref()?.classified_cell(plan, x, y.checked_add(terrain.y_offset)?, &mut source)
            })
        } else {
            terrain.cell(x, y)
        };
        let Some(cell) = cell else {
            return TILE_BEDROCK;
        };
        if terrain.terrain_version >= crate::worldforge::watershed::COSMO_RIVER {
            // The first eleven Genesis materials have the same discriminants
            // in both enums. Neither is a game Tile or an inventory index.
            *material = source.map_or(cell.matter as u8, |m| m as u8);
        }
        // v0.0.3's inventory and renderer both use the same six-value
        // vocabulary. Project ocean water to air and lava to an immutable
        // barrier rather than presenting unsupported tags as mineable.
        match cell.matter {
            Matter::Air | Matter::Water => TILE_AIR,
            Matter::Bedrock | Matter::Lava => TILE_BEDROCK,
            Matter::Soil if terrain.surface(x) == Some(y) => TILE_MOSS,
            Matter::Soil | Matter::Sand => TILE_EARTH,
            // A Lumen fleck must not consume either of the two guaranteed
            // starter knife charges. Keep legacy profiles and edits intact.
            Matter::Stone if terrain.plan.as_ref().is_some_and(|p|
                p.watershed.as_ref().map_or_else(||p.reservation(ReservationKind::EarlyDiscovery).is_some_and(|ed|
                  ed.anchor_x==x && (p.spawn_y..=p.spawn_y+1).contains(&(y+terrain.y_offset))),|w|w.flint(x,y+terrain.y_offset)
                    || w.atlas.as_deref().is_some_and(|a|a.ore(x,y+terrain.y_offset).is_some()))) => TILE_STONE,
            Matter::Stone if {
                let threshold = if cell.habitat == Habitat::CrystalVault { 12 } else { 3 };
                Self::seed_hash(seed, x, y, 41) % 57 < threshold
            } => TILE_LUMEN,
            _ => TILE_STONE,
        }
    }

    #[inline]
    pub fn tile(&self, x: i32, y: i32) -> u8 {
        self.edits
            .get(&(x, y))
            .copied()
            .unwrap_or_else(|| self.natural(x, y))
    }

    #[inline]
    pub fn is_placed_lumen(&self, x: i32, y: i32) -> bool {
        self.edits.get(&(x, y)).copied() == Some(TILE_LUMEN) && self.natural(x, y) != TILE_LUMEN
    }

    // A hollow in ordinary stone cannot stand in for an extracted vein.
    fn worked_copper(&self, x: i32, y: i32) -> bool {
        self.depleted_veins.contains(&(x, y))
            && self.virgin_mineral(x, y) == crate::materials::CanonicalMaterial::CopperOre
    }

    pub(crate) fn spent_copper_socket(&self, x: i32, y: i32) -> bool {
        self.open_dry((x, y)) && self.worked_copper(x, y)
    }

    pub(crate) fn mossed_copper_socket(&self, x: i32, y: i32) -> bool {
        self.edits.get(&(x, y)) == Some(&TILE_MOSS)
            && self.worked_copper(x, y)
            && !self.wet((x, y))
    }

    // The rear of a worked iron pocket can hold either air or a paid lamp.
    pub(crate) fn spent_iron_socket(&self, x: i32, y: i32) -> bool {
        self.depleted_veins.contains(&(x, y))
            && self.virgin_mineral(x, y) == crate::materials::CanonicalMaterial::IronOre
    }

    /// Canonical mineral resolution for a cell:
    /// - Edited cells NEVER generate natural ore (player-placed stone stays stone;
    ///   reinstalled lamps preserve provenance).
    /// - Continental worlds inspect real `Matter::Stone` + `Habitat` with bounded
    ///   local vein clustering (no unrelated second lottery over Air/Water/Soil/Lava).
    /// - Classic worlds keep their exact M2 mineral distribution untouched.
    #[inline]
    pub fn mineral_at(&self, x: i32, y: i32) -> crate::materials::CanonicalMaterial {
        use crate::materials::CanonicalMaterial;
        if let Some(&raw) = self.edits.get(&(x, y)) {
            let placed = raw == TILE_LUMEN && self.natural(x, y) != TILE_LUMEN;
            return crate::materials::from_legacy_tile(raw, placed).unwrap_or(CanonicalMaterial::Stone);
        }
        if self.depleted_veins.contains(&(x, y)) {
            return if self.natural(x, y) == TILE_AIR {
                CanonicalMaterial::Air
            } else {
                CanonicalMaterial::Stone
            };
        }
        self.virgin_mineral(x,y)
    }

    pub(crate) fn virgin_mineral(&self,x:i32,y:i32)->crate::materials::CanonicalMaterial {
        use crate::materials::CanonicalMaterial;
        if let Some(ref terrain) = self.continental {
            let Some(cell) = terrain.cell(x, y) else {
                return CanonicalMaterial::Bedrock;
            };
            let raw = self.natural(x, y);
            if raw != TILE_STONE || cell.matter != Matter::Stone {
                return crate::materials::from_legacy_tile(raw, false).unwrap_or(CanonicalMaterial::Bedrock);
            }
            // Deep Country deterministic reservations & biome-linked mineral families.
            if let Some(ref plan) = terrain.plan {
                if let Some(wy) = y.checked_add(terrain.y_offset) {
                    if let Some(land)=&plan.watershed {
                        if let Some(ore)=land.atlas.as_deref().and_then(|a|a.ore(x,wy)) { return ore; }
                        if land.flint(x,wy) { return CanonicalMaterial::FlintDeposit; }
                    } else if let Some(ed) = plan.reservation(ReservationKind::EarlyDiscovery) {
                        if x == ed.anchor_x && (wy == plan.spawn_y || wy == plan.spawn_y + 1) {
                            return CanonicalMaterial::FlintDeposit;
                        }
                    }
                    let meta = deep_country::cell_meta(plan, x, wy);
                    match meta.material {
                        DeepMaterialId::SiltCopperVein => return CanonicalMaterial::CopperOre,
                        DeepMaterialId::CrystalIronVein => return CanonicalMaterial::IronOre,
                        _ => {}
                    }
                }
            }
            if self.watershed_rules() { return CanonicalMaterial::Stone; }
            let surf = terrain.surface(x).unwrap_or(8);
            let depth = y - surf;
            let vx = x.div_euclid(4);
            let vy = y.div_euclid(3);
            let flint_mod = 9;
            let copper_mod = match cell.habitat {
                Habitat::HollowDeeps | Habitat::CrystalVault | Habitat::AbyssalCrust => 7,
                _ => 12,
            };
            let iron_mod = match cell.habitat {
                Habitat::AbyssalCrust | Habitat::Infernum | Habitat::HollowDeeps => 8,
                _ => 15,
            };
            if (1..=16).contains(&depth)
                && self.hash(vx, vy, 0x464C_4E54) % flint_mod == 0
                && self.hash(x, y, 0x464C_4E55) % 3 == 0
            {
                return CanonicalMaterial::FlintDeposit;
            }
            if depth >= 5
                && self.hash(vx, vy, 0x434F_5050) % copper_mod == 0
                && self.hash(x, y, 0x434F_5051) % 3 == 0
            {
                return CanonicalMaterial::CopperOre;
            }
            if depth >= 10
                && self.hash(vx, vy, 0x4952_4F4E) % iron_mod == 0
                && self.hash(x, y, 0x4952_4F4F) % 3 == 0
            {
                return CanonicalMaterial::IronOre;
            }
            return CanonicalMaterial::Stone;
        }
        let raw = self.natural(x, y);
        if raw != TILE_STONE {
            return crate::materials::from_legacy_tile(raw, false).unwrap_or(CanonicalMaterial::Stone);
        }
        let depth = y - self.surface(x);
        if (2..=18).contains(&depth) && self.hash(x, y, 0x464C_4E54) % 13 == 0 {
            return CanonicalMaterial::FlintDeposit;
        }
        if depth >= 6 && self.hash(x, y, 0x434F_5050) % 17 == 0 {
            return CanonicalMaterial::CopperOre;
        }
        if depth >= 12 && self.hash(x, y, 0x4952_4F4E) % 23 == 0 {
            return CanonicalMaterial::IronOre;
        }
        CanonicalMaterial::Stone
    }

    /// True if solid terrain directly overhead (up to 32 cells above) shelters `(x, y)`
    /// from local rain. Breaking a skylight immediately flips this back to `false`.
    #[inline]
    pub fn is_sheltered_at(&self, x: i32, y: i32) -> bool {
        let min_y = self.continental.as_ref().map_or(-96, |t| -t.y_offset);
        for step in 1..=32 {
            let cy = y - step;
            if cy < min_y {
                break;
            }
            if self.tile(x, cy) != TILE_AIR {
                return true;
            }
        }
        false
    }

    /// Returns a visible mineral selector (`0=none/concealed, 1=Flint, 2=Copper, 3=Iron`)
    /// strictly when the cell is an unedited mineral seam AND touches at least one
    /// adjacent `TILE_AIR` cell — ensuring concealed underground ore NEVER leaks.
    #[inline]
    pub fn exposed_mineral_hint(&self, x: i32, y: i32) -> u8 {
        use crate::materials::CanonicalMaterial;
        let exposed = self.tile(x - 1, y) == TILE_AIR
            || self.tile(x + 1, y) == TILE_AIR
            || self.tile(x, y - 1) == TILE_AIR
            || self.tile(x, y + 1) == TILE_AIR;
        if !exposed {
            return 0;
        }
        match self.mineral_at(x, y) {
            CanonicalMaterial::FlintDeposit => 1,
            CanonicalMaterial::CopperOre => 2,
            CanonicalMaterial::IronOre => 3,
            _ => 0,
        }
    }

    #[inline]
    fn mineral_stock_ok(&self, mat: crate::materials::CanonicalMaterial) -> bool {
        use crate::materials::CanonicalMaterial;
        match mat {
            CanonicalMaterial::FlintDeposit => self.flint < MAX_EDITS as i32,
            CanonicalMaterial::CopperOre => self.copper < MAX_EDITS as i32,
            CanonicalMaterial::IronOre => self.iron < MAX_EDITS as i32,
            _ => true,
        }
    }

    #[inline]
    fn award_mineral(&mut self, mat: crate::materials::CanonicalMaterial) {
        use crate::materials::CanonicalMaterial;
        match mat {
            CanonicalMaterial::FlintDeposit => self.flint = (self.flint + 1).min(MAX_EDITS as i32),
            CanonicalMaterial::CopperOre => self.copper = (self.copper + 1).min(MAX_EDITS as i32),
            CanonicalMaterial::IronOre => self.iron = (self.iron + 1).min(MAX_EDITS as i32),
            _ => {}
        }
    }

    pub fn edit_count(&self) -> usize {
        self.edits.len()
    }

    pub fn weather_is_rain(&self, column: i32) -> bool {
        let episode = self.clock_ticks / WEATHER_TICKS;
        let mixed = (episode ^ (episode >> 32)) as i32;
        let region = column.div_euclid(96);
        let roll = self.hash(region, mixed, 0x5745_4154) % 5;
        let (threshold, _) = self.climate(column);
        roll >= 0 && roll < threshold
    }

    fn climate(&self, x: i32) -> (i32, i64) {
        match self.continental.as_ref().and_then(|t| t.plan.as_ref().and_then(|p|p.watershed.as_ref()).map_or_else(||t.terrain.column(x),|w|w.column(x))) {
            Some(c) => match c.province {
                Province::Wetland | Province::Shore | Province::Ocean => (4, 60),
                Province::Forest => (3, 90),
                Province::DryBasin => (0, 240),
                _ => (1, 240),
            },
            None => biome_for_column(x),
        }
    }

    fn regrow_moss_in_rain(&mut self) {

        if self.edits.is_empty() {
            return;
        }
        let center = self.x.floor() as i32;
        for col in (center - 12)..=(center + 12) {
            let (_, regrow_ticks) = self.climate(col);
            if self.clock_ticks <= 0 || self.clock_ticks % regrow_ticks != 0 {
                continue;
            }
            let top = self.surface(col);
            if self.leat_cut(col,top) || self.native_wick_bed(col, top) { continue; }
            if self.edits.get(&(col, top)).copied() != Some(TILE_AIR) {
                continue;
            }
            let below = if self.continental.is_some() {
                if self.natural(col, top) != TILE_MOSS {
                    continue;
                }
                self.tile(col, top + 1)
            } else {
                self.edits.get(&(col, top + 1)).copied().unwrap_or(TILE_EARTH)
            };

            if below != TILE_EARTH || !self.weather_is_rain(col) {
                continue;
            }
            if f64::from(col + 1) > self.x - 0.28
                && f64::from(col) < self.x + 0.28
                && f64::from(top + 1) > self.y - 0.72
                && f64::from(top) < self.y + 0.72
            {
                continue;
            }
            let mut exposed = true;
            let sky = self.continental.as_ref().map_or(-96, |t| -t.y_offset);
            for ty in (sky..top).rev() {

                if self.edits.contains_key(&(col, ty)) {
                    exposed = false;
                    break;
                }
            }
            // Excavated mill drains are persistent construction, not bare moss.
            if exposed && !self.flowing(col,top) && !self.works.get().copied().flatten().is_some_and(|site| site.is_drain(col,top))
                && !self.wildlife_occupies(col,top) {
                self.edits.remove(&(col, top));
                self.catchment_edit(col,top,true);
                self.terrain_epoch += 1;
            }
        }
    }

    #[inline]
    pub fn blocked(&self, px: f64, py: f64) -> bool {
        let y0 = (py - 0.72).floor() as i32;
        let y1 = (py + 0.719_999).floor() as i32;
        let x0 = (px - 0.28).floor() as i32;
        let x1 = (px + BODY_RIGHT_EDGE).floor() as i32;
        for ty in y0..=y1 {
            for tx in x0..=x1 {
                if self.tile(tx, ty) != TILE_AIR {
                    return true;
                }
            }
        }
        false
    }

    #[inline]
    pub fn is_grounded(&self) -> bool {

        self.vy >= 0.0 && (self.blocked(self.x, self.y + 0.04) || self.deck_crossing(0.04).is_some())
    }

    /// A reader must validate the actual wire velocity, never repair it.
    pub fn save_pose_valid(&self) -> bool {
        self.valid_pose_with_velocity(self.vy)
    }

    /// Check the exact pose that encode_vspr will write, including terrain.
    pub fn export_pose_valid(&self) -> bool {
        self.valid_pose_with_velocity(self.snapshot_vy())
    }

    fn valid_pose_with_velocity(&self, vy: f64) -> bool {
        self.pose_in_bounds()
            && (-0.30..=0.42).contains(&vy)
            && !self.blocked(self.x, self.y)
    }

    // Mount and tether are transient Continental actions. Their upward
    // momentum can outlast release, down to step_tick's -0.42 limit. The
    // VSPR readers in Rust and Kotlin only accept an ordinary jump on
    // reopen. Limit that one saved component before both checksums, never
    // move the hero, advance the clock or change the live trajectory.
    fn snapshot_vy(&self) -> f64 {
        if self.continental.is_some() && (-0.42..-0.30).contains(&self.vy) {
            -0.30
        } else {
            self.vy
        }
    }

    // Save readers select the generator before validating position or edits.
    fn pose_in_bounds(&self) -> bool {
        if !self.x.is_finite() || !self.y.is_finite() || !self.vy.is_finite() {
            return false;
        }
        if let Some(ref t) = self.continental {
            (f64::from(-t.width / 2) + 0.28..=f64::from(t.width / 2) - BODY_RIGHT_EDGE)
                .contains(&self.x)
                && (f64::from(-t.y_offset)..=f64::from(t.height - t.y_offset))
                    .contains(&self.y)
        } else {
            (f64::from(-LIMIT) + 0.28..=f64::from(LIMIT) - BODY_RIGHT_EDGE).contains(&self.x)
                && (-96.0..=128.0).contains(&self.y)
        }
    }

    pub(crate) fn wading_cell(&self) -> (i32, i32) {
        (self.x.floor() as i32, (self.y + 0.65).floor() as i32)
    }

    pub(crate) fn wading_at_feet(&self) -> bool {
        let (x, y) = self.wading_cell();
        self.pool_depth(x, y).is_some_and(|depth| depth >= 250)
    }

    /// Authoritative fixed-rate tick against Rust's own terrain & edit journal.
    pub fn step_tick(&mut self, raw_axis: f64, jump: bool) {
        if self.road.down() || self.roots.hearth.hp<=0 { return; }
        let axis = if raw_axis.is_finite() {
            raw_axis.clamp(-1.0, 1.0)
        } else {
            0.0
        };
        let wading = self.wading_at_feet();
        let edge = jump && !self.jump_held;
        // Read the same wet bank as the HUD, before jump can release a
        // crouch or a line. Only an unoccupied launch can own this edge.
        let spring = edge && wading && self.lamp_count > 0 && self.wellrise_ready();
        // A paired lamp vault is a grounded jump, not a second lift clock.
        // Read the starting position before stance and rope cancellation.
        let belfry = edge && !wading && self.lamp_count >= 2 && self.belfry_ready();
        let silk = edge && !wading && self.lamp_count > 0 && self.loomwood_ready();
        let dive = self.gliding && !self.wild.action.down_held;
        let descending = self.lower_stance(jump);
        let axis = if self.wild.action.crouched { axis * 0.32 } else { axis };
        self.wind_hook(jump);
        let (drift, pull) = self.action_step(axis);
        let riding = self.wild.action.riding;
        let saddle = (self.x, self.y, self.grounded_last_tick);
        let dodge = self.dodge_step(axis, wading);
        let wingover = self.wingover_stride(axis, edge || descending || dodge.is_some() || drift != 0.);
        let next_x = if let Some(impulse) = dodge {
            self.x + impulse
        } else if wingover {
            self.x + axis * 0.23
        } else {
            self.x + drift + axis * if wading {0.068} else if riding {0.155} else {0.11}
        };
        if !self.blocked(next_x, self.y) {
            self.x = next_x;
        } else if dodge.is_some() {
            // An evasive step cannot climb a riser or push through a wall.
            self.wild.action.dodge.interrupt();
        } else if !jump && axis != 0.0 {
            if let Some(raised) = self.stride_up(next_x) {
                self.y = raised;
                self.x = next_x;
                self.vy = 0.0;
            }
        }
        let winding_before = self.winding;
        let winch = self.winding_step(edge, descending || self.wild.action.crouched);
        self.nightjar_step(edge, axis, winding_before || winch || descending || dodge.is_some() || wading);
        if self.wellrise.is_some() {
            self.wellrise_step(edge);
        } else if spring && !winch && !winding_before && dodge.is_none() {
            self.start_wellrise();
        }
        if edge && !winch && self.is_grounded() {
            self.vy = if riding {
                -0.37
            } else if !wading && !winding_before && dodge.is_none() && self.take_bellvault() {
                -0.40
            } else if belfry && !winding_before && dodge.is_none() && self.belfry_ready() {
                -0.42
            } else {
                -0.30
            };
        } else if silk && !winch && !winding_before && !descending && dodge.is_none()
            && !self.gliding && self.loomwood_ready()
        {
            self.vy = -0.36;
        }
        self.jump_held = jump;
        // Transient wind assistance uses the ordinary four swept collision steps.
        // The installed vane and opened shaft survive a restart, a gust does not.
        if winch {
            self.vy = -0.30;
        } else if self.sky_duel() { self.vy=0.; } else if self.lift_ticks>0 {
            self.lift_ticks-=1;
            self.vy = -0.30;
            if self.blocked(self.x,self.y-0.31){ self.lift_ticks=0; }
        } else {
            let gravity = if descending { 0.036 } else { 0.018 };
            self.vy = (self.vy + gravity + pull).min(0.42);
            if self.gliding {
                // Only the same exposed column that emits seed wings can
                // add lift. Preserve the ordinary sweep and player steering.
                self.vy = self.sail_velocity(self.vy);
            }
            if pull < 0.0 {
                self.vy = self.vy.max(-0.42);
            }
        }
        self.grounded_last_tick = false;
        for _ in 0..4 {
            let step = self.vy / 4.0;
            if !self.blocked(self.x, self.y + step) {
                if let Some(row) = self.deck_crossing(step) {
                    self.y = f64::from(row) - 0.72;
                    self.grounded_last_tick = true;
                    self.vy = 0.0;
                    break;
                }
                self.y += step;
            } else {
                if step > 0.0 {
                    self.grounded_last_tick = true;
                }
                self.vy = 0.0;
            }
        }
        // The swept actor is also the brake. The first ceiling, including
        // an ordinary block placed in the bore, stops the drive entirely.
        if winch && self.vy == 0.0 { self.winding = false; }
        if self.lift_ticks == 0 { self.wellrise = None; }
        if self.gliding && (self.grounded_last_tick || self.is_grounded()) {
            self.gliding = false;
            self.wing_farewell = 18;
        }
        self.swoop_tick(dive && descending);
        if riding || self.wild.action.ride_stride != 0 {
            self.measure_courser(saddle, wading);
        }
        self.measure_bellvault(saddle, wading);
        // One substep can settle toward the same stone floor without
        // colliding yet. Do not lift a held crouch for that single tick.
        // Preserve the original sweep, feet probe, velocity and jump rules.
        if self.wild.action.crouched && !self.grounded_last_tick && !self.is_grounded() {
            self.wild.action.crouched = false;
        }
        if self.wild.action.span_departure.is_some_and(|tick| {
            self.grounded_last_tick || self.vy <= 0. || self.clock_ticks.saturating_sub(tick) >= 8
        }) {
            self.wild.action.span_departure = None;
        }
        self.clock_ticks = self.clock_ticks.saturating_add(1);
        self.road_tick();
        self.wildlife_tick();
        self.battle_tick();
        self.roots_tick();
        self.discover_sites();
        self.flow_tick();
        self.step_leviathan();
        if self.clock_ticks % HZ == 0 {
            self.regrow_moss_in_rain();
        }
    }

    #[inline]
    pub fn reachable(&self, tx: i32, ty: i32) -> bool {
        let dx = f64::from(tx) + 0.5 - self.x;
        let dy = f64::from(ty) + 0.5 - self.y;
        self.roots.hearth.hp>0 && self.editable(tx, ty) && dx * dx + dy * dy <= 25.0
    }

    fn check_edit_gate(&mut self, session_id: u64, event_id: u64) -> bool {
        if self.qa_force_reject_edits {
            return false;
        }
        if session_id != self.world_session_id {
            return false;
        }
        if event_id == 0 || event_id <= self.last_edit_event_id {
            return false;
        }
        self.last_edit_event_id = event_id;
        true
    }

    pub(crate) fn change_tile(&mut self, x: i32, y: i32, t: u8) -> bool {
        let base = self.natural(x, y);
        let prev = self.edits.get(&(x, y)).copied();
        if prev.unwrap_or(base) == t {
            return true;
        }
        if t != base && prev.is_none() && self.edits.len() >= MAX_EDITS { return false; }
        if t != TILE_AIR && self.flowing(x,y) && (t != TILE_STONE || !self.face_pool(x,y)) {
            return false;
        }
        if base == TILE_STONE && prev.is_none() && self.fresh_vein(x, y) {
            if self.depleted_veins.len() >= MAX_DEPLETED_VEINS {
                return false;
            }
            self.depleted_veins.insert((x, y));
        }
        if t == base {
            self.edits.remove(&(x, y));
        } else {
            self.edits.insert((x, y), t);
        }
        if prev == Some(TILE_LUMEN) {
            self.lamp_count -= 1;
        }
        if t == TILE_LUMEN && t != base {
            self.lamp_count += 1;
        }
        self.terrain_epoch += 1;
        self.catchment_edit(x,y,t != TILE_AIR);
        self.disturb(x,y);
        if self.roots.active || self.terrain_version()>=2 { self.drift_changed(x,y); }
        true
    }

    /// MIN1 only describes this tick's unfinished strike. The host uses it
    /// to draw work and time the inventory sample. It never awards work.
    pub(crate) fn mining_receipt(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if self.last_mining_tick == self.clock_ticks && self.mining_progress > 0 {
            p[..6].copy_from_slice(&[
                0x4d49_4e31,
                self.mining_x,
                self.mining_y,
                i32::from(self.mining_tile),
                self.mining_progress,
                i32::from(self.mining_assisted),
            ]);
        }
        p
    }

    pub fn cancel_mining(&mut self) {
        self.mining_progress = 0;
        self.mining_assisted = false;
        self.mining_tile = TILE_AIR;
    }

    pub fn required_mining_ticks(&self, t: u8) -> i32 {
        match t {
            TILE_MOSS => 1,
            TILE_EARTH => if self.owns_mossbound_pick { 3 } else { 5 },
            TILE_STONE => if self.owns_mossbound_pick { 7 } else { 15 },
            TILE_LUMEN => if self.owns_mossbound_pick { 10 } else { 22 },
            _ => 0,
        }
    }

    pub fn work_mine(&mut self, session_id: u64, event_id: u64, x: i32, y: i32) -> i32 {
        if !self.reachable(x, y) || (self.roots.active && !self.drift_clear(x,y)) {
            self.cancel_mining();
            return MINE_REJECTED;
        }
        let t = self.tile(x, y);
        let need = self.required_mining_ticks(t);
        if need == 0 {
            self.cancel_mining();
            return MINE_REJECTED;
        }
        let mat = self.mineral_at(x, y);
        if self.depleted_veins.len() >= MAX_DEPLETED_VEINS && Self::ore(mat) {
            self.cancel_mining();
            return MINE_VEIN_LIMIT;
        }
        let beh = crate::materials::material_behavior(mat);
        if matches!(
            mat,
            crate::materials::CanonicalMaterial::FlintDeposit
                | crate::materials::CanonicalMaterial::CopperOre
                | crate::materials::CanonicalMaterial::IronOre
        ) && self.tool_tier < beh.required_tool_tier
        {
            self.cancel_mining();
            return MINE_INSUFFICIENT_TOOL;
        }
        if self.inventory[usize::from(t)] >= MAX_EDITS as i32 || !self.mineral_stock_ok(mat) {
            self.cancel_mining();
            return MINE_STOCK_LIMIT;
        }
        if self.edits.len() >= MAX_EDITS && !self.edits.contains_key(&(x, y)) {
            self.cancel_mining();
            return MINE_EDIT_LIMIT;
        }
        if self.last_mining_tick == self.clock_ticks {
            return MINE_ALREADY_WORKED;
        }
        if self.mining_x != x
            || self.mining_y != y
            || self.mining_tile != t
            || self.last_mining_tick != self.clock_ticks - 1
        {
            self.cancel_mining();
        }
        self.last_mining_tick = self.clock_ticks;
        self.mining_x = x;
        self.mining_y = y;
        self.mining_tile = t;
        // Credit only strokes made under a hoist or by a lit seam. Neither
        // completing it late nor moving inside discounts earlier work.
        let assisted = session_id == self.world_session_id
            && event_id > self.last_edit_event_id
            && !self.qa_force_reject_edits
            && (self.pithead_assists(x, y, mat) || self.understory_assists(x, y, mat));
        self.mining_assisted = assisted;
        self.mining_progress += 1 + i32::from(assisted);
        if self.mining_progress < need {
            return MINE_WORKING;
        }
        self.cancel_mining();
        if self.mine(session_id, event_id, x, y) {
            MINE_MINED
        } else {
            MINE_REJECTED
        }
    }

    pub fn mine(&mut self, session_id: u64, event_id: u64, x: i32, y: i32) -> bool {
        if !self.reachable(x, y) || (self.roots.active && !self.drift_clear(x,y)) {
            return false;
        }
        if !self.mineable_material(x,y) || !self.check_edit_gate(session_id,event_id) {
            return false;
        }
        let planted = self.goldroot_bed(x, y);
        if !self.mine_material(x,y) {
            return false;
        }
        // The earth-to-moss edit is the receipt. Mining moss, replacing a
        // lamp or reopening two finished beds cannot pay another seed.
        if let Some((u, v, paired)) = planted {
            let grew = self.edits.get(&(u, v)) == Some(&TILE_EARTH)
                && self.change_tile(u, v, TILE_MOSS);
            if grew && paired {
                self.collect_goldroot_seed();
            }
        }
        true
    }

    pub(crate) fn mineable_material(&self,x:i32,y:i32)->bool {
        let t = self.tile(x, y);
        let mat = self.mineral_at(x, y);
        let beh = crate::materials::material_behavior(mat);
        if matches!(
            mat,
            crate::materials::CanonicalMaterial::FlintDeposit
                | crate::materials::CanonicalMaterial::CopperOre
                | crate::materials::CanonicalMaterial::IronOre
        ) && self.tool_tier < beh.required_tool_tier
        {
            return false;
        }
        if t == TILE_AIR
            || t == TILE_BEDROCK
            || self.inventory[usize::from(t)] >= MAX_EDITS as i32
            || !self.mineral_stock_ok(mat)
            || (self.depleted_veins.len() >= MAX_DEPLETED_VEINS && Self::ore(mat))
        {
            return false;
        }
        true
    }

    // A validated Roots action has its own ordered serial. Both command paths
    // still enforce identical tool requirements, stock and vein provenance.
    pub(crate) fn mine_material(&mut self,x:i32,y:i32)->bool {
        if !self.mineable_material(x,y) {return false;}
        let t = self.tile(x,y);
        let mat = self.mineral_at(x,y);
        let ripe = self.ripe_cap(x,y);
        let bounty = if Self::ore(mat) { self.cave_yield(x,y) } else { None };
        let lens = (t == TILE_STONE).then(||self.sun_lens(x,y)).flatten();
        let wash = t == TILE_EARTH && self.siltbell_ready(x, y);
        if !self.change_tile(x, y, TILE_AIR) {
            return false;
        }
        if wash && self.catchment_origin(x, y) {
            self.flint += 2;
        }
        // A primed Hollow Sun has room for both edits. Its second
        // harvest is the actual neighboring crystal, never minted stock.
        if let Some(u) = lens {
            if self.change_tile(u, y, TILE_AIR) {
                self.inventory[usize::from(TILE_LUMEN)] += 1;
            }
        }
        if let Some(g) = ripe { self.reap_cap(x,y,g); }
        self.inventory[usize::from(t)] += 1;
        self.award_mineral(mat);
        if let Some(bonus) = bounty {
            if let Some(tile) = crate::materials::to_legacy_tile(bonus) {
                let stock = &mut self.inventory[usize::from(tile)];
                *stock = (*stock + 1).min(MAX_EDITS as i32);
            } else {
                self.award_mineral(bonus);
            }
        }
        true
    }

    pub(crate) fn placement_overlaps_body(&self, x: i32, y: i32) -> bool {
        f64::from(x + 1) > self.x - 0.28
            && f64::from(x) < self.x + 0.28
            && f64::from(y + 1) > self.y - 0.72
            && f64::from(y) < self.y + 0.72
    }

    pub fn placement_check(&self, x: i32, y: i32, t: u8) -> i32 {
        if t == TILE_AIR || t >= TILE_BEDROCK {
            return PLACE_INVALID_MATERIAL;
        }
        if !self.reachable(x, y) {
            return PLACE_OUT_OF_REACH;
        }
        if self.inventory[usize::from(t)] == 0 {
            return PLACE_NO_STOCK;
        }
        if self.tile(x, y) != TILE_AIR || (self.flowing(x,y) && (t != TILE_STONE || !self.can_face_pool(x,y))) {
            return PLACE_OCCUPIED;
        }
        if self.placement_overlaps_body(x, y) {
            return PLACE_BODY_OVERLAP;
        }
        if self.edits.len() >= MAX_EDITS && !self.edits.contains_key(&(x, y)) {
            return PLACE_EDIT_LIMIT;
        }
        PLACE_READY
    }

    pub fn place(&mut self, session_id: u64, event_id: u64, x: i32, y: i32, t: u8) -> i32 {
        let admission = self.placement_check(x, y, t);
        if admission != PLACE_READY {
            return admission;
        }
        if !self.check_edit_gate(session_id, event_id) {
            return PLACE_OUT_OF_REACH;
        }
        if !self.change_tile(x, y, t) {
            return PLACE_EDIT_LIMIT;
        }
        self.inventory[usize::from(t)] -= 1;
        PLACE_READY
    }

    pub fn max_craft_batch(&self, recipe_id: u32) -> i32 {
        let (output, units, costs): (usize, i32, [i32; 6]) = match recipe_id {
            RECIPE_PRESS_STONE => (usize::from(TILE_STONE), 1, [0, 0, 2, 0, 0, 0]),
            RECIPE_KINDLE_LUMEN => (usize::from(TILE_LUMEN), 2, [0, 1, 0, 1, 1, 0]),
            _ => return 0,
        };
        let mut limit = MAX_EDITS as i32;
        for i in (TILE_MOSS as usize)..=(TILE_LUMEN as usize) {
            let held = self.inventory[i];
            let req = costs[i];
            if held < req {
                return 0;
            }
            let delta = (if i == output { units } else { 0 }) - req;
            let cap = if delta > 0 {
                (MAX_EDITS as i32 - held) / delta
            } else if delta < 0 {
                1 + (held - req) / (-delta)
            } else {
                MAX_EDITS as i32
            };
            limit = limit.min(cap);
        }
        limit
    }

    pub fn craft(&mut self, recipe_id: u32, amount: i32) -> bool {
        if self.roots.hearth.hp<=0 {return false;}
        if !(1..=MAX_EDITS as i32).contains(&amount) || amount > self.max_craft_batch(recipe_id) {
            return false;
        }
        let (output, units, costs): (usize, i32, [i32; 6]) = match recipe_id {
            RECIPE_PRESS_STONE => (usize::from(TILE_STONE), 1, [0, 0, 2, 0, 0, 0]),
            RECIPE_KINDLE_LUMEN => (usize::from(TILE_LUMEN), 2, [0, 1, 0, 1, 1, 0]),
            _ => return false,
        };
        for i in (TILE_MOSS as usize)..=(TILE_LUMEN as usize) {
            let delta = (if i == output { units } else { 0 }) - costs[i];
            self.inventory[i] = (i64::from(self.inventory[i]) + i64::from(delta) * i64::from(amount)) as i32;
        }
        true
    }

    pub fn craft_mossbound_pick(&mut self) -> bool {
        if self.owns_mossbound_pick
            || self.inventory[usize::from(TILE_STONE)] < 2
            || self.inventory[usize::from(TILE_MOSS)] < 1
        {
            return false;
        }
        self.inventory[usize::from(TILE_STONE)] -= 2;
        self.inventory[usize::from(TILE_MOSS)] -= 1;
        self.owns_mossbound_pick = true;
        self.cancel_mining();
        true
    }

    /// Atomic Living Planet tool crafting on the authoritative `VesperWorld`.
    /// - `RECIPE_FLINT_KNIFE` (2): 2 Flint + 1 Stone -> raises `tool_tier` to 1.
    /// - `RECIPE_COPPER_PICK` (3): 3 Copper + 2 Stone -> raises `tool_tier` to 2.
    pub fn craft_mineral_tool(&mut self, recipe_id: u32) -> bool {
        match recipe_id {
            RECIPE_FLINT_KNIFE => {
                if self.tool_tier >= 1
                    || self.flint < 2
                    || self.inventory[usize::from(TILE_STONE)] < 1
                {
                    return false;
                }
                self.flint -= 2;
                self.inventory[usize::from(TILE_STONE)] -= 1;
                self.tool_tier = 1;
                self.cancel_mining();
                true
            }
            RECIPE_COPPER_PICK => {
                if self.tool_tier >= 2
                    || self.copper < 3
                    || self.inventory[usize::from(TILE_STONE)] < 2
                {
                    return false;
                }
                self.copper -= 3;
                self.inventory[usize::from(TILE_STONE)] -= 2;
                self.tool_tier = 2;
                self.cancel_mining();
                true
            }
            _ => false,
        }
    }

    pub fn spend_lumen_charge(&mut self) -> bool {
        let slot = usize::from(TILE_LUMEN);
        if self.inventory[slot] <= 0 {
            return false;
        }
        self.inventory[slot] -= 1;
        true
    }

    fn camp_footing(&self, tx: i32, ty: i32) -> bool {
        self.editable(tx, ty) && self.tile(tx, ty) != TILE_AIR
    }

    pub fn build_camp(&mut self, x0: i32, y0: i32) -> bool {
        if !self.reachable(x0, y0) || !self.reachable(x0 + 1, y0) {
            return false;
        }
        if self.inventory[usize::from(TILE_MOSS)] < CAMP_MOSS_COST
            || self.inventory[usize::from(TILE_STONE)] < CAMP_STONE_COST
        {
            return false;
        }
        for col in x0..=(x0 + 1) {
            if self.tile(col, y0) != TILE_AIR || self.flowing(col,y0)
                || self.natural(col, y0) != TILE_AIR
                || !self.camp_footing(col, y0 + 1)
            {
                return false;
            }
            if f64::from(col + 1) > self.x - 0.28
                && f64::from(col) < self.x + 0.28
                && f64::from(y0 + 1) > self.y - 0.72
                && f64::from(y0) < self.y + 0.72
            {
                return false;
            }
        }
        if self.edits.len() > MAX_EDITS - 2 {
            return false;
        }
        self.edits.insert((x0, y0), TILE_STONE);
        self.edits.insert((x0 + 1, y0), TILE_MOSS);
        for x in x0..=x0+1 { self.catchment_edit(x,y0,true); }
        self.inventory[usize::from(TILE_STONE)] -= CAMP_STONE_COST;
        self.inventory[usize::from(TILE_MOSS)] -= CAMP_MOSS_COST;
        self.terrain_epoch += 1;
        true
    }

    pub fn build_switchback(&mut self, x0: i32, y0: i32, dir: i32) -> bool {
        if dir != 1 && dir != -1 {
            return false;
        }
        let rise_x = x0 + dir;
        if !self.reachable(x0, y0)
            || !self.reachable(rise_x, y0)
            || !self.reachable(rise_x, y0 - 1)
        {
            return false;
        }
        if self.inventory[usize::from(TILE_STONE)] < SWITCHBACK_STONE_COST {
            return false;
        }
        if self.tile(x0, y0) != TILE_AIR
            || self.tile(rise_x, y0) != TILE_AIR
            || self.tile(rise_x, y0 - 1) != TILE_AIR
        {
            return false;
        }
        if !self.camp_footing(x0, y0 + 1) || !self.camp_footing(rise_x, y0 + 1) {
            return false;
        }
        if self.tile(x0, y0 - 1) != TILE_AIR
            || self.tile(x0, y0 - 2) != TILE_AIR
            || self.tile(rise_x, y0 - 2) != TILE_AIR
            || self.tile(rise_x, y0 - 3) != TILE_AIR
        {
            return false;
        }
        let overlaps = |tx: i32, ty: i32| {
            f64::from(tx + 1) > self.x - 0.28
                && f64::from(tx) < self.x + 0.28
                && f64::from(ty + 1) > self.y - 0.72
                && f64::from(ty) < self.y + 0.72
        };
        if self.flowing(x0,y0) || self.flowing(rise_x,y0) || self.flowing(rise_x,y0-1) { return false; }
        if overlaps(x0, y0) || overlaps(rise_x, y0) || overlaps(rise_x, y0 - 1) {
            return false;
        }
        let delta_for = |tx: i32, ty: i32| -> isize {
            isize::from(self.natural(tx, ty) != TILE_STONE)
                - isize::from(self.edits.contains_key(&(tx, ty)))
        };
        let final_count = self.edits.len() as isize
            + delta_for(x0, y0)
            + delta_for(rise_x, y0)
            + delta_for(rise_x, y0 - 1);
        if final_count > MAX_EDITS as isize {
            return false;
        }
        for (tx, ty) in [(x0, y0), (rise_x, y0), (rise_x, y0 - 1)] {
            if self.natural(tx, ty) == TILE_STONE {
                self.edits.remove(&(tx, ty));
            } else {
                self.edits.insert((tx, ty), TILE_STONE);
            }
            self.catchment_edit(tx,ty,true);
        }
        self.inventory[usize::from(TILE_STONE)] -= SWITCHBACK_STONE_COST;
        self.terrain_epoch += 1;
        true
    }

    pub fn pilot_cut(&mut self, tx: i32, ty: i32, dir: i32) -> bool {
        if dir != 1 && dir != -1 {
            return false;
        }
        if !self.owns_mossbound_pick
            || self.inventory[usize::from(TILE_MOSS)] < 1
            || self.inventory[usize::from(TILE_STONE)] > MAX_EDITS as i32 - 2
            || !self.reachable(tx, ty)
        {
            return false;
        }
        let farther = tx + dir;
        let approach = tx - dir;
        if !self.reachable(farther, ty)
            || !self.editable(approach, ty)
            || self.tile(approach, ty) != TILE_AIR
            || self.tile(approach, ty - 1) != TILE_AIR
        {
            return false;
        }
        let mut final_edits = self.edits.len() as isize;
        let mut cuts = [None; 2];
        for col in tx.min(farther)..=tx.max(farther) {
            if self.tile(col, ty) != TILE_STONE || self.tile(col, ty - 1) != TILE_AIR {
                return false;
            }
            let foot = self.tile(col, ty + 1);
            if foot == TILE_AIR || foot == TILE_BEDROCK {
                return false;
            }
            if self.edits.contains_key(&(col, ty)) {
                final_edits -= 1;
            }
            if self.natural(col, ty) != TILE_AIR {
                final_edits += 1;
            }
            if self.fresh_vein(col, ty) {
                cuts[usize::from(col != tx)] = Some((col, ty));
            }
        }
        if final_edits > MAX_EDITS as isize
            || self.depleted_veins.len() + cuts.iter().flatten().count() > MAX_DEPLETED_VEINS
        {
            return false;
        }
        self.depleted_veins.extend(cuts.into_iter().flatten());
        for col in tx.min(farther)..=tx.max(farther) {
            if self.natural(col, ty) == TILE_AIR {
                self.edits.remove(&(col, ty));
            } else {
                self.edits.insert((col, ty), TILE_AIR);
            }
            self.catchment_edit(col,ty,false);
        }
        self.inventory[usize::from(TILE_MOSS)] -= 1;
        self.inventory[usize::from(TILE_STONE)] += 2;
        self.cancel_mining();
        self.terrain_epoch += 1;
        true
    }

    /// Serialize Classic (v3–v5 unchanged unless a vein is refilled), or pin Continental VPC1 metadata
    /// (including `terrain_version`: `1` legacy, `2` Deep Country) to the same state.
    pub fn encode_save(&self) -> Vec<u8> {
        let body = self.encode_vspr();
        match self.continental.as_ref() {
            Some(c) => continental_save::wrap(c.key, c.terrain_version,
                c.plan.as_ref().and_then(|p|p.watershed.as_deref()), &body, &self.wild, &self.roots),
            None => body,
        }
    }

    /// Inner VSPR codec used by both world profiles.
    fn encode_vspr(&self) -> Vec<u8> {
        let needs_v5 = self.tool_tier > 0
            || self.flint > 0
            || self.copper > 0
            || self.iron > 0
            || self.geometry_preset != (crate::strata::WorldSizePreset::Medium as u8);
        let version = if self.depleted_veins.iter().any(|p| !self.edits.contains_key(p)) {
            6u32
        } else if needs_v5 {
            5u32
        } else if self.road.started() {
            4u32
        } else {
            3u32
        };
        let cap = match version {
            6 => vein_save::size(self.edits.len(), self.depleted_veins.len(), self.continental.is_some()),
            5 => 104 + 9 * self.edits.len(),
            4 => 90 + 9 * self.edits.len(),
            _ => 74 + 9 * self.edits.len(),
        };
        let mut out = Vec::with_capacity(cap);
        out.extend_from_slice(&VSPR_MAGIC.to_be_bytes());
        out.extend_from_slice(&version.to_be_bytes());
        out.extend_from_slice(&self.seed.to_be_bytes());
        out.extend_from_slice(&self.x.to_be_bytes());
        out.extend_from_slice(&self.y.to_be_bytes());
        out.extend_from_slice(&self.snapshot_vy().to_be_bytes());
        out.push(u8::from(self.jump_held));
        for &item in &self.inventory[(TILE_MOSS as usize)..=(TILE_LUMEN as usize)] {
            out.extend_from_slice(&item.to_be_bytes());
        }
        if version == 6 {
            self.write_vein_journal(&mut out);
        } else {
            out.extend_from_slice(&(self.edits.len() as i32).to_be_bytes());
            for (&(tx, ty), &mat) in &self.edits {
                out.extend_from_slice(&tx.to_be_bytes());
                out.extend_from_slice(&ty.to_be_bytes());
                out.push(mat);
            }
        }
        out.extend_from_slice(&self.clock_ticks.to_be_bytes());
        out.push(u8::from(self.owns_mossbound_pick));
        if version >= 4 {
            self.road.write(&mut out);
        }
        if version >= 5 {
            out.push(self.geometry_preset);
            out.push(self.tool_tier);
            out.extend_from_slice(&self.flint.to_be_bytes());
            out.extend_from_slice(&self.copper.to_be_bytes());
            out.extend_from_slice(&self.iron.to_be_bytes());
        }
        let crc = crc32_ieee(&out);
        out.extend_from_slice(&crc.to_be_bytes());
        out
    }

    /// Validate and restore the generator before interpreting the edit records or pose (`VPC1` or `VSPR` v1–v5).
    pub fn decode_save(bytes: &[u8], session_id: u64) -> Result<Self, &'static str> {
        if continental_save::matches(bytes) {
            let (key, terrain_version, body, wild, roots, forge) = continental_save::unwrap(bytes)?;
            let mut world = Self::decode_vspr(body, session_id, Some((key, terrain_version, bytes[33], forge)))?;
            world.wild = wild;
            world.roots=roots;
            if !world.valid_family() {return Err("invalid nursery binding");}
            world.reconnect_beds()?;
            if !world.roots.kit.valid_for(&world) { return Err("kit provenance"); }
            if !world.valid_leat(){return Err("inconsistent waterworks");}
            if !world.roots.active { world.hearth_anchor(); }
            if !world.hearth_valid() {return Err("invalid home or recovery");}
            Ok(world)
        } else {
            Self::decode_vspr(bytes, session_id, None)
        }
    }

    fn decode_vspr(
        bytes: &[u8],
        session_id: u64,
        continental_info: Option<(crate::worldforge::WorldKey, u16, u8, ForgeConfig)>,
    ) -> Result<Self, &'static str> {
        if !(65..=MAX_SAVE_LENGTH).contains(&bytes.len()) {
            return Err("invalid save length");
        }
        let body = &bytes[..bytes.len() - 4];
        let stored_crc = u32::from_be_bytes(bytes[bytes.len() - 4..].try_into().unwrap());
        if stored_crc != crc32_ieee(body) {
            return Err("save crc mismatch");
        }
        let mut cur = 0usize;
        let read_u32 = |c: &mut usize| -> Result<u32, &'static str> {
            let b = body.get(*c..*c + 4).ok_or("truncated u32")?;
            *c += 4;
            Ok(u32::from_be_bytes(b.try_into().unwrap()))
        };
        let read_i32 = |c: &mut usize| -> Result<i32, &'static str> {
            Ok(read_u32(c)? as i32)
        };
        let read_i64 = |c: &mut usize| -> Result<i64, &'static str> {
            let b = body.get(*c..*c + 8).ok_or("truncated i64")?;
            *c += 8;
            Ok(i64::from_be_bytes(b.try_into().unwrap()))
        };
        let read_f64 = |c: &mut usize| -> Result<f64, &'static str> {
            Ok(f64::from_bits(read_i64(c)? as u64))
        };
        let read_u8 = |c: &mut usize| -> Result<u8, &'static str> {
            let b = *body.get(*c).ok_or("truncated u8")?;
            *c += 1;
            Ok(b)
        };

        if read_u32(&mut cur)? != VSPR_MAGIC {
            return Err("bad save magic");
        }
        let version = read_i32(&mut cur)?;
        if !(1..=6).contains(&version) {
            return Err("unsupported save version");
        }
        let seed = read_i64(&mut cur)?;
        let mut w = match continental_info {
            Some((key, terrain_version, _, forge)) => {
                Self::new_forged(key, terrain_version, session_id, forge)
                    .ok_or("invalid Continental world key or terrain version")?
            }
            None => Self::new(seed, session_id),
        };
        // Select the old ceiling before resolving a single edit or pose.
        if let Some((_, crate::worldforge::watershed::UNIFIED, b'U', _)) = continental_info {
            let land = w.continental.as_mut().and_then(|c| c.plan.as_mut())
                .and_then(|p|p.watershed.as_mut()).and_then(std::sync::Arc::get_mut)
                .ok_or("missing original Nightfall generator")?;
            land.infinitum=false;
        }
        w.x = read_f64(&mut cur)?;
        w.y = read_f64(&mut cur)?;
        w.vy = read_f64(&mut cur)?;
        let jump = read_u8(&mut cur)?;
        if jump > 1 {
            return Err("invalid jump flag");
        }
        w.jump_held = jump == 1;
        for slot in &mut w.inventory[(TILE_MOSS as usize)..=(TILE_LUMEN as usize)] {
            let count = read_i32(&mut cur)?;
            if !(0..=MAX_EDITS as i32).contains(&count) {
                return Err("inventory out of bounds");
            }
            *slot = count;
        }
        let counts = read_u32(&mut cur)?;
        let header_and_tail = match version {
            1 => 65usize,
            2 => 73usize,
            3 => 74usize,
            4 => 90usize,
            _ => 104usize,
        };
        let (n, veins) = if version == 6 {
            ((counts & 0xffff) as usize, (counts >> 16) as usize)
        } else {
            (counts as usize, 0)
        };
        if n > MAX_EDITS || veins > MAX_DEPLETED_VEINS || (version == 6 && veins == 0)
            || bytes.len() != if version == 6 { vein_save::size(n, veins, continental_info.is_some()) } else { header_and_tail + n * 9 }
        {
            return Err("edit count mismatch");
        }
        if version == 6 {
            if read_i64(&mut cur)? != seed {
                return Err("vein seed mismatch");
            }
            if let Some(key) = w.continental_key() {
                if body[cur..cur + 16] != key.id {
                    return Err("vein world mismatch");
                }
                cur += 16;
            }
        }
        let mut positions = vein_save::Positions::read(body, &mut cur, if version == 6 { n } else { 0 })?;
        for _ in 0..n {
            let (tx, ty) = if version == 6 {
                let p = w.unpack_cell(positions.next(body, &mut cur)?)?;
                if w.edits.last_key_value().is_some_and(|(last, _)| *last >= p) {
                    return Err("unsorted edit journal");
                }
                p
            } else {
                (read_i32(&mut cur)?, read_i32(&mut cur)?)
            };
            let mat = read_u8(&mut cur)?;
            if !w.editable(tx, ty) || mat > TILE_LUMEN {
                return Err("invalid edit record");
            }
            let base = w.natural(tx, ty);
            if base == mat || (continental_info.is_some() && base == TILE_BEDROCK) {
                return Err("invalid edit record");
            }
            if w.edits.insert((tx, ty), mat).is_some() {
                return Err("duplicate edit record");
            }
            if mat == TILE_LUMEN {
                w.lamp_count += 1;
            }
            // A legacy non-natural edit over ore may have been opened before the
            // upgrade. Reserve its original deposit even if the hole is still open.
            if base == TILE_STONE && Self::ore(w.virgin_mineral(tx, ty)) {
                w.depleted_veins.insert((tx, ty));
            }
        }
        if version == 6 {
            w.read_vein_journal(body, &mut cur, veins)?;
        }
        if version >= 2 {
            w.clock_ticks = read_i64(&mut cur)?;
            if w.clock_ticks < 0 {
                return Err("negative clock ticks");
            }
        }
        if version >= 3 {
            let owns = read_u8(&mut cur)?;
            if owns > 1 {
                return Err("invalid pick flag");
            }
            w.owns_mossbound_pick = owns == 1;
        }
        if version >= 4 {
            w.road = crate::water_road::Road::read(read_u32(&mut cur)?, read_u32(&mut cur)?, read_i64(&mut cur)?, w.clock_ticks)?;
        }
        if version >= 5 {
            let preset = read_u8(&mut cur)?;
            let tier = read_u8(&mut cur)?;
            let flint = read_i32(&mut cur)?;
            let copper = read_i32(&mut cur)?;
            let iron = read_i32(&mut cur)?;
            let max_i = MAX_EDITS as i32;
            if preset > 6
                || tier > 2
                || !(0..=max_i).contains(&flint)
                || !(0..=max_i).contains(&copper)
                || !(0..=max_i).contains(&iron)
            {
                return Err("invalid living planet tail");
            }
            w.geometry_preset = preset;
            w.tool_tier = tier;
            w.flint = flint;
            w.copper = copper;
            w.iron = iron;
        }
        if !w.save_pose_valid() {
            return Err("invalid pose in save");
        }
        // The save has no dive flag. Airborne restores can open the
        // glide immediately but need solid footing to earn a new Swoop.
        w.swoop.spent = !w.is_grounded();
        Ok(w)
    }

    /// Direct authoritative viewport snapshot (same single world consumed by C++/Vulkan).
    pub fn sample_viewport(&self, left: i32, top: i32, cols: usize, rows: usize, out: &mut [u8]) -> usize {
        let total = cols.saturating_mul(rows).min(out.len());
        if cols == 0 || total == 0 {
            return 0;
        }
        #[cfg(feature = "horizon-comparison")]
        if self.sample_horizon(left, top, cols, rows, &mut out[..total]) {
            return total;
        }
        if self.river_strip(left, top, cols, rows, &mut out[..total]).is_some() {
            if self.terrain_version() >= crate::worldforge::watershed::COSMO_RIVER {
                for cell in &mut out[..total] { *cell &= 7; }
            }
            return total;
        }
        for r in 0..rows {
            let wy = top.wrapping_add(r as i32);
            let row_off = r * cols;
            for c in 0..cols {
                let idx = row_off + c;
                if idx >= total {
                    return total;
                }
                let wx = left.wrapping_add(c as i32);
                out[idx] = self.tile(wx, wy);
            }
        }
        total
    }

    fn bell_clear_lane(&self, x: i32, end: i32, y: i32) -> bool {
        if !(-999_999..=999_999).contains(&x)
            || !(-999_999..=999_999).contains(&end)
            || !(-95..=126).contains(&y)
            || (end - x).abs() > BELL_LANE_REACH
        {
            return false;
        }
        let step = if end >= x { 1 } else { -1 };
        for i in 0..=(end - x).abs() {
            if self.tile(x + i * step, y) != TILE_AIR {
                return false;
            }
        }
        true
    }

    fn bell_fueled(&self, s: BellSite) -> bool {
        if !(-999_997..=999_997).contains(&s.x)
            || !(-95..=126).contains(&s.y)
            || !(-999_999..=999_999).contains(&s.lamp_x)
            || !(1..=2).contains(&(s.lamp_x - s.x).abs())
            || !self.is_placed_lumen(s.lamp_x, s.y)
        {
            return false;
        }
        let toward = if s.lamp_x > s.x { 1 } else { -1 };
        self.bell_clear_lane(s.x, s.lamp_x - toward, s.y)
    }

    fn bell_near(&self, s: BellSite) -> bool {
        (self.x - (f64::from(s.x) + 0.5)).abs() <= f64::from(BELL_LANE_REACH)
            && (self.y - (f64::from(s.y) + 0.5)).abs() <= 4.0
    }

    fn bell_in_lane(&self, s: BellSite) -> bool {
        (self.y - (f64::from(s.y) + 0.5)).abs() <= 0.68
            && self.bell_clear_lane(s.x, self.x.floor() as i32, s.y)
    }

    /// Begin the authoritative Bell Below trial inside Rust.
    pub fn bell_begin(&mut self, x: i32, y: i32, lamp_x: i32, warning_window: i32) -> bool {
        let s = BellSite { x, y, lamp_x };
        if self.bell.view.site.is_some()
            || self.clock_ticks > i64::MAX - 256
            || !self.bell_fueled(s)
            || !self.bell_near(s)
        {
            return false;
        }
        self.bell.guard_lead = warning_window.clamp(20, 32);
        self.bell.session_id = self.world_session_id;
        self.bell.finished_site = None;
        self.bell.last = self.clock_ticks;
        self.bell.ends = self.clock_ticks + 42;
        self.bell.rest_until = 0;
        self.bell.held = false;
        self.bell.primed = false;
        self.bell.signals = 3;
        self.bell.focus = 3;
        self.bell.view = BellView {
            state: BELL_TELLS,
            site: Some(s),
            resonance: 3,
            focus: 3,
            remaining: 42,
            guard_window: false,
        };
        true
    }

    pub fn bell_cancel(&mut self) {
        self.bell.finish(BELL_RETREATED);
    }

    /// Advance the authoritative Bell Below encounter one tick.
    pub fn bell_tick(&mut self, guard: bool) -> BellView {
        let Some(s) = self.bell.view.site else {
            return self.bell.result();
        };
        let t = self.clock_ticks;
        if self.bell.session_id != self.world_session_id || !self.bell_near(s) || t > i64::MAX - 100 {
            return self.bell.finish(BELL_RETREATED);
        }
        if t <= self.bell.last {
            return self.bell.view;
        }
        if t - self.bell.last != 1 {
            return self.bell.finish(BELL_RETREATED);
        }
        self.bell.last = t;
        if !self.bell_fueled(s) {
            return self.bell.finish(BELL_DORMANT);
        }
        let rising = guard && !self.bell.held;
        self.bell.held = guard;
        if self.bell.rest_until != 0 {
            if t < self.bell.rest_until {
                return self.bell.view;
            }
            self.bell.rest_until = 0;
            self.bell.primed = false;
            let tell = match self.bell.signals {
                3 => 42,
                2 => 38,
                _ => 34,
            };
            self.bell.ends = t + tell;
            self.bell.view = BellView {
                state: BELL_TELLS,
                site: Some(s),
                resonance: self.bell.signals,
                focus: self.bell.focus,
                remaining: tell,
                guard_window: false,
            };
            return self.bell.view;
        }
        let left = self.bell.ends - t;
        let window = left >= 1 && left <= i64::from(self.bell.guard_lead);
        if rising && window && self.bell_in_lane(s) {
            self.bell.primed = true;
        }
        if left > 0 {
            self.bell.view = BellView {
                state: BELL_TELLS,
                site: Some(s),
                resonance: self.bell.signals,
                focus: self.bell.focus,
                remaining: left,
                guard_window: window,
            };
            return self.bell.view;
        }
        let state = if !self.bell_clear_lane(s.x, self.x.floor() as i32, s.y) {
            BELL_BLOCKED
        } else if !self.bell_in_lane(s) {
            BELL_DODGED
        } else if self.bell.primed {
            self.bell.signals -= 1;
            if self.bell.signals == 0 {
                return self.bell.finish(BELL_QUIET);
            }
            BELL_STAGGERED
        } else {
            self.bell.focus -= 1;
            if self.bell.focus == 0 {
                return self.bell.finish(BELL_RETREATED);
            }
            BELL_HIT
        };
        self.bell.rest_until = t + BELL_BREAK;
        self.bell.view = BellView {
            state,
            site: Some(s),
            resonance: self.bell.signals,
            focus: self.bell.focus,
            remaining: 0,
            guard_window: false,
        };
        self.bell.view
    }
}
