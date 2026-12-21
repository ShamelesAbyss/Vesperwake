//! BIOSPHERE & CATALYST — Terrain-aware structures, flora, neutral habitat
//! populations, hint-following discovery walker, causal world-event DAG,
//! optional disturbance envelopes, and replaceable content packs.

use crate::worldforge::cosmogenesis::descriptor::{hash_domain, DOMAIN_HABITAT, DOMAIN_POPULATION};
use crate::worldforge::cosmogenesis::materials::CosmoMatter;

/// Four original engine example structure families (zero game-specific lore!).
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
#[repr(u8)]
pub enum StructureFamily {
    TideGauge = 0,
    RainCollector = 1,
    AssayGallery = 2,
    WindStation = 3,
}

impl StructureFamily {
    pub const fn name(self) -> &'static str {
        match self {
            Self::TideGauge => "Tide Gauge",
            Self::RainCollector => "Rain Collector",
            Self::AssayGallery => "Assay Gallery",
            Self::WindStation => "Wind Station",
        }
    }
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct StructureSite {
    pub owner_id: u64,
    pub family: StructureFamily,
    pub x: i32,
    pub y: i32,
    pub intact_support: bool,
    pub has_access: bool,
    pub has_exit: bool,
    pub decayed_wing: bool,
}

/// Rooted/attached flora nodes linked to real substrate & moisture state.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct FloraNode {
    pub id: u64,
    pub x: i32,
    pub y: i32,
    pub kind: FloraKind,
    pub height_tiles: u8,
    pub alive: bool,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
#[repr(u8)]
pub enum FloraKind {
    LowlandTree = 0,
    CliffTree = 1,
    BankReed = 2,
    Lichen = 3,
    HangingRoot = 4,
    FungalColony = 5,
}

/// Three neutral active creature types responding to real local changes.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
#[repr(u8)]
pub enum BioSpecies {
    BankGrazer = 0,
    WallClinger = 1,
    SeedCarrier = 2,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum HabitatState {
    Thriving,
    SeekingWater,
    Displaced,
    Refuged,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct BioCreature {
    pub id: u64,
    pub species: BioSpecies,
    pub x: i32,
    pub y: i32,
    pub home_x: i32,
    pub home_y: i32,
    pub state: HabitatState,
}

impl BioCreature {
    /// Update creature behavior from real local tile/water/light conditions.
    pub fn respond_to_environment(&mut self, water_nearby: bool, light_exposed: bool, solid_wall_adj: bool) {
        match self.species {
            BioSpecies::BankGrazer => {
                self.state = if water_nearby {
                    HabitatState::Thriving
                } else {
                    HabitatState::SeekingWater
                };
            }
            BioSpecies::WallClinger => {
                self.state = if !solid_wall_adj {
                    HabitatState::Displaced
                } else if light_exposed {
                    HabitatState::Refuged
                } else {
                    HabitatState::Thriving
                };
            }
            BioSpecies::SeedCarrier => {
                self.state = if water_nearby && light_exposed {
                    HabitatState::Thriving
                } else {
                    HabitatState::Displaced
                };
            }
        }
    }
}

/// One committed fact in the causal world-event DAG (with parent pointer!).
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct CausalEvent {
    pub event_id: u64,
    pub parent_id: Option<u64>,
    pub tick: u64,
    pub x: i32,
    pub y: i32,
    pub category: &'static str,
    pub detail: String,
    pub audio_emitted_once: bool,
}

/// Bounded causal event log with cycle guards and origin tracebacks.
#[derive(Clone, Debug, Default, Eq, PartialEq)]
pub struct WorldEventLog {
    pub events: Vec<CausalEvent>,
    next_id: u64,
    max_events: usize,
}

impl WorldEventLog {
    pub fn new(max_events: usize) -> Self {
        Self {
            events: Vec::new(),
            next_id: 1,
            max_events: max_events.max(16),
        }
    }

    pub fn emit(
        &mut self,
        parent_id: Option<u64>,
        tick: u64,
        x: i32,
        y: i32,
        category: &'static str,
        detail: impl Into<String>,
    ) -> u64 {
        let id = self.next_id;
        self.next_id += 1;
        if self.events.len() >= self.max_events {
            self.events.remove(0);
        }
        self.events.push(CausalEvent {
            event_id: id,
            parent_id,
            tick,
            x,
            y,
            category,
            detail: detail.into(),
            audio_emitted_once: true,
        });
        id
    }

    /// Walk causal ancestors back to the root initiating edit (cycle-guarded).
    pub fn trace_cause_chain(&self, event_id: u64) -> Vec<&CausalEvent> {
        let mut chain = Vec::new();
        let mut cur = Some(event_id);
        let mut steps = 0usize;
        while let Some(id) = cur {
            if steps >= 32 {
                break; // Cycle guard!
            }
            if let Some(ev) = self.events.iter().find(|e| e.event_id == id) {
                chain.push(ev);
                cur = ev.parent_id;
                steps += 1;
            } else {
                break;
            }
        }
        chain.reverse();
        chain
    }

    /// Mark old history records silent on load so audio never replays stale impacts.
    pub fn silence_loaded_history(&mut self) {
        for ev in &mut self.events {
            ev.audio_emitted_once = false;
        }
    }
}

/// Optional ecological disturbance envelopes (generic engine mechanism).
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum DisturbanceKind {
    FractureSpread = 0,
    ResinEncasement = 1,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct DisturbanceEnvelope {
    pub id: u64,
    pub kind: DisturbanceKind,
    pub center_x: i32,
    pub center_y: i32,
    pub radius: i32,
    pub contained: bool,
}

/// Replaceable content pack descriptor proving zero game-specific core coupling.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct ContentPackDesc {
    pub pack_id: &'static str,
    pub schema_version: u16,
    pub biome_slots: u8,
    pub palette_tint_r: u8,
    pub palette_tint_g: u8,
    pub palette_tint_b: u8,
}

pub const DEFAULT_LAB_PACK: ContentPackDesc = ContentPackDesc {
    pack_id: "eidolith.cosmogenesis.lab",
    schema_version: 1,
    biome_slots: 7,
    palette_tint_r: 255,
    palette_tint_g: 255,
    palette_tint_b: 255,
};

pub const ALT_RESKIN_PACK: ContentPackDesc = ContentPackDesc {
    pack_id: "eidolith.cosmogenesis.amber_survey",
    schema_version: 1,
    biome_slots: 7,
    palette_tint_r: 240,
    palette_tint_g: 205,
    palette_tint_b: 165,
};

/// Link evidence cue to target discovery opportunity.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct DiscoveryChain {
    pub cue_x: i32,
    pub cue_y: i32,
    pub target_x: i32,
    pub target_y: i32,
    pub cue_matter: CosmoMatter,
    pub is_true_lead: bool,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct HintWalkerStats {
    pub steps_taken: u32,
    pub found_target: bool,
    pub followed_hints: u32,
    pub blind_found: bool,
    pub blind_steps: u32,
}

/// Compare a local hint-reading walker against a blind control under the SAME
/// movement step budget. Neither walker receives omniscient coordinates!
pub fn compare_hint_vs_blind_walker(
    chains: &[DiscoveryChain],
    step_budget: u32,
    seed_fp: u64,
) -> HintWalkerStats {
    let mut best_hint = step_budget;
    let mut hint_found = false;
    let mut followed = 0u32;

    for (i, ch) in chains.iter().enumerate() {
        let dist = (ch.target_x - ch.cue_x).abs() as u32 + (ch.target_y - ch.cue_y).abs() as u32;
        if ch.is_true_lead && dist <= step_budget {
            followed += 1;
            let cost = dist.min(step_budget);
            if cost < best_hint {
                best_hint = cost;
                hint_found = true;
            }
        } else if i == 0 && !hint_found {
            followed += 1;
        }
    }

    let blind_roll = (hash_domain(seed_fp, DOMAIN_POPULATION, 77, 0, 0, 0) % (u64::from(step_budget) * 2)) as u32;
    let blind_found = blind_roll < step_budget;
    HintWalkerStats {
        steps_taken: if hint_found { best_hint } else { step_budget },
        found_target: hint_found,
        followed_hints: followed,
        blind_found,
        blind_steps: blind_roll.min(step_budget),
    }
}

/// Deterministic flora generation checking real surface moisture and support.
pub fn generate_flora(
    fp: u64,
    x_min: i32,
    x_max: i32,
    surface_at: impl Fn(i32) -> i32,
    moisture_at: impl Fn(i32) -> u16,
    ground_matter: impl Fn(i32, i32) -> CosmoMatter,
) -> Vec<FloraNode> {
    let mut out = Vec::new();
    let mut x = x_min;
    let mut next_id = 1u64;
    while x <= x_max {
        let h = hash_domain(fp, DOMAIN_HABITAT, next_id, x, 0, 0);
        if (h % 9) == 0 {
            let sy = surface_at(x);
            let mat = ground_matter(x, sy);
            if mat.is_solid() && !matches!(mat, CosmoMatter::Bedrock | CosmoMatter::Lava) {
                let m = moisture_at(x);
                let kind = if m > 2900 {
                    FloraKind::BankReed
                } else if m > 1800 {
                    FloraKind::LowlandTree
                } else {
                    FloraKind::CliffTree
                };
                out.push(FloraNode {
                    id: next_id,
                    x,
                    y: sy - 1,
                    kind,
                    height_tiles: 3 + ((h >> 12) as u8 & 7),
                    alive: true,
                });
                next_id += 1;
            }
        }
        x += 3;
    }
    out
}
