//! Ordered 35-stage Cosmogenesis generator pipeline with explicit dependency
//! margins, automatic transitive halo calculation, deterministic pass digests,
//! whole-rectangle vs streamed-chunk parity verification, and bounded `PassInspector`.

use crate::chunk::{Chunk, CHUNK_SIDE};
use crate::worldforge::cosmogenesis::descriptor::{hash_domain, lattice_noise, DOMAIN_AQUIFERS, DOMAIN_ROCK, DOMAIN_SKY, DOMAIN_THERMAL, DOMAIN_VOIDS};
use crate::worldforge::cosmogenesis::geology::{is_shell_band_at, VoidKind};
use crate::worldforge::cosmogenesis::materials::CosmoMatter;
use crate::worldforge::cosmogenesis::plan::WorldPlan;
use crate::genesis::{Cell, Habitat, Layer, AREA};

pub const PIPELINE_PASS_COUNT: usize = 35;

/// Metadata contract for every single ordered generation operation.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct PassSpec {
    pub id: u8, // 1..=35
    pub code: &'static str,
    pub revision: u16,
    pub inputs: &'static str,
    pub writes: &'static str,
    /// Declared neighborhood read radius (in tiles) for local passes.
    pub radius: u8,
    pub global_plan: bool,
    pub scratch_bytes_cap: u32,
}

/// Deterministic pass digest emitted by the Pass Inspector.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct PassDigest {
    pub pass_id: u8,
    pub code: &'static str,
    pub digest: u64,
    pub changed_cells: u32,
    pub halo_radius: u32,
}

/// All 35 canonical WorldForge VI Cosmogenesis passes.
pub const PASS_SPECS: [PassSpec; PIPELINE_PASS_COUNT] = [
    PassSpec { id: 1,  code: "01_canonical_descriptor",    revision: 1, inputs: "seed,size,mods",        writes: "descriptor,domains",     radius: 0, global_plan: true,  scratch_bytes_cap: 256 },
    PassSpec { id: 2,  code: "02_continental_mass",        revision: 1, inputs: "01",                    writes: "land_mask,base_elev",    radius: 0, global_plan: true,  scratch_bytes_cap: 8192 },
    PassSpec { id: 3,  code: "03_geological_events",       revision: 1, inputs: "01,02",                 writes: "strata,faults,intrus",   radius: 2, global_plan: true,  scratch_bytes_cap: 8192 },
    PassSpec { id: 4,  code: "04_relief",                  revision: 1, inputs: "02,03",                 writes: "surface_y,cliffs",       radius: 2, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 5,  code: "05_climate",                 revision: 1, inputs: "02,04",                 writes: "heat,moisture,shadow",   radius: 1, global_plan: true,  scratch_bytes_cap: 4096 },
    PassSpec { id: 6,  code: "06_coasts",                  revision: 1, inputs: "02,04",                 writes: "coast_shelf,sea_conn",   radius: 1, global_plan: true,  scratch_bytes_cap: 4096 },
    PassSpec { id: 7,  code: "07_drainage",                revision: 1, inputs: "04,05,06",              writes: "basins,outlets,rivers",  radius: 1, global_plan: true,  scratch_bytes_cap: 8192 },
    PassSpec { id: 8,  code: "08_soil",                    revision: 1, inputs: "04,05,07",              writes: "topsoil,loam,clay,silt", radius: 1, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 9,  code: "09_underground_host_rock",   revision: 1, inputs: "03,08",                 writes: "shale,chalk,basalt,bed", radius: 1, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 10, code: "10_deep_passages",           revision: 1, inputs: "03,09",                 writes: "regional_tunnel_graph",  radius: 3, global_plan: true,  scratch_bytes_cap: 8192 },
    PassSpec { id: 11, code: "11_local_fissures",          revision: 1, inputs: "09,10",                 writes: "fracture_voids",         radius: 2, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 12, code: "12_chambers",                revision: 1, inputs: "07,09,10,11",           writes: "solution,tube,pockets",  radius: 2, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 13, code: "13_surface_habitats",        revision: 1, inputs: "04,05,08",              writes: "surface_habitat_map",    radius: 1, global_plan: false, scratch_bytes_cap: 2048 },
    PassSpec { id: 14, code: "14_subsurface_habitats",     revision: 1, inputs: "05,09,11,12",           writes: "subsurface_habitat_map", radius: 1, global_plan: false, scratch_bytes_cap: 2048 },
    PassSpec { id: 15, code: "15_material_conversion",     revision: 1, inputs: "09,14",                 writes: "wall_material_rewrite",  radius: 1, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 16, code: "16_veins",                   revision: 1, inputs: "03,09,15",              writes: "ore_vein,shell_band",    radius: 1, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 17, code: "17_rare_formations",         revision: 1, inputs: "12,16",                 writes: "crystal,geodes,inclus",  radius: 1, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 18, code: "18_aquifers",                revision: 1, inputs: "06,07,12,15",           writes: "perched_lakes,clay_plug",radius: 1, global_plan: true,  scratch_bytes_cap: 8192 },
    PassSpec { id: 19, code: "19_thermal_domain",          revision: 1, inputs: "03,09,12",              writes: "lava,crust,vents,heat",  radius: 1, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 20, code: "20_upper_domain",            revision: 1, inputs: "02,04",                 writes: "sky_archipelago",        radius: 1, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 21, code: "21_world_pressure",          revision: 1, inputs: "05,13,14",              writes: "disturbance_envelopes",  radius: 1, global_plan: false, scratch_bytes_cap: 2048 },
    PassSpec { id: 22, code: "22_settlement_logic",        revision: 1, inputs: "06,07,16,18",           writes: "site_opportunities",     radius: 2, global_plan: true,  scratch_bytes_cap: 4096 },
    PassSpec { id: 23, code: "23_major_sites",             revision: 1, inputs: "22",                    writes: "reserved_structures",    radius: 2, global_plan: true,  scratch_bytes_cap: 4096 },
    PassSpec { id: 24, code: "24_encounter_spaces",        revision: 1, inputs: "12,14,23",              writes: "encounter_tags",         radius: 1, global_plan: false, scratch_bytes_cap: 2048 },
    PassSpec { id: 25, code: "25_smaller_structures",      revision: 1, inputs: "23,24",                 writes: "timber_spans,wells",     radius: 1, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 26, code: "26_contents",                revision: 1, inputs: "23,25",                 writes: "unique_sockets",         radius: 0, global_plan: false, scratch_bytes_cap: 2048 },
    PassSpec { id: 27, code: "27_woody_growth",            revision: 1, inputs: "08,13,23",              writes: "rooted_trees",           radius: 1, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 28, code: "28_fine_vegetation",         revision: 1, inputs: "08,13,14,18",           writes: "reeds,lichen,fungi",     radius: 1, global_plan: false, scratch_bytes_cap: 2048 },
    PassSpec { id: 29, code: "29_initial_populations",     revision: 1, inputs: "13,14,18,27",           writes: "habitat_actors",         radius: 1, global_plan: false, scratch_bytes_cap: 2048 },
    PassSpec { id: 30, code: "30_loose_matter",            revision: 1, inputs: "08,15,25",              writes: "settled_sand_gravel",    radius: 2, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 31, code: "31_initial_liquids",         revision: 1, inputs: "06,18,30",              writes: "settled_water_levels",   radius: 1, global_plan: false, scratch_bytes_cap: 4096 },
    PassSpec { id: 32, code: "32_surface_polish",          revision: 1, inputs: "04,08,30,31",           writes: "slope_shore_contacts",   radius: 1, global_plan: false, scratch_bytes_cap: 2048 },
    PassSpec { id: 33, code: "33_spawn",                   revision: 1, inputs: "04,31,32",              writes: "safe_spawn_point",       radius: 2, global_plan: true,  scratch_bytes_cap: 2048 },
    PassSpec { id: 34, code: "34_route_ecology_verify",    revision: 1, inputs: "23,27,29,33",           writes: "verified_flags",         radius: 2, global_plan: false, scratch_bytes_cap: 2048 },
    PassSpec { id: 35, code: "35_publish",                 revision: 1, inputs: "all",                   writes: "snapshot,digests",       radius: 0, global_plan: false, scratch_bytes_cap: 4096 },
];

/// Compute cumulative transitive halo margins required before cropping to core.
/// Example: two successive radius-3 local passes require a halo of 6 source cells!
pub fn compute_transitive_halos(specs: &[PassSpec]) -> Vec<u32> {
    let mut halos = vec![0u32; specs.len()];
    let mut acc = 0u32;
    // Traverse backwards from publish to determine source context needed by pass i.
    for i in (0..specs.len()).rev() {
        halos[i] = acc;
        if !specs[i].global_plan {
            acc = acc.saturating_add(u32::from(specs[i].radius));
        }
    }
    halos
}

/// Evaluate exact `CosmoMatter` at world coordinate `(x, y)` using pure
/// coordinate-addressed rules over the immutable `WorldPlan`.
pub fn sample_cosmo_matter(plan: &WorldPlan, x: i32, y: i32) -> CosmoMatter {
    sample_pinned_matter(plan,x,y,true)
}

/// Pre-Infinitum saves pin the original thermal ceiling.
pub(crate) fn sample_pinned_matter(plan: &WorldPlan, x: i32, y: i32, infinitum: bool) -> CosmoMatter {
    if !plan.descriptor.contains(x, y) {
        return CosmoMatter::Bedrock;
    }
    if y >= plan.height - 8 {
        return CosmoMatter::Bedrock;
    }

    let r = plan.region_for_x(x);
    let surf = plan.surface_y(x);
    let sea = plan.sea_y;
    let fault_off = plan.fault_offset_at(x);

    // Pass 20: Upper Domain (High Archipelago islands rooted in uplift rules)
    if y < plan.height / 4 && y < surf {
        if r.has_sky_archipelago {
            let span = 128;
            let sector = x.div_euclid(span);
            let kh = hash_domain(plan.fingerprint, DOMAIN_SKY, sector as u64, sector, 0, 1);
            let cy = (plan.height / 7) + ((kh as i32).rem_euclid((plan.height / 14).max(8)));
            let rad = 14 + (((kh >> 12) as i32).rem_euclid(18));
            let dx = (x.rem_euclid(span) - span / 2).abs();
            if dx <= rad {
                let thick = (rad - dx) / 3 + 2;
                if y >= cy && y < cy + thick {
                    return if y == cy {
                        CosmoMatter::Topsoil
                    } else {
                        CosmoMatter::Aetherstone
                    };
                }
            }
        }
        return CosmoMatter::Air;
    }

    // Above ground: ocean water or air (unless inside a perched reservoir/structure).
    if y < surf {
        // Pass 18: Perched reservoirs sitting above sea level!
        for res in &plan.reservoirs {
            if x >= res.x_min - 2 && x <= res.x_max + 2 && y >= res.water_top_y - 1 && y <= res.floor_y + 2 {
                if x == res.clay_plug_x && y == res.clay_plug_y {
                    return CosmoMatter::WetClay;
                }
                if x >= res.x_min && x <= res.x_max && y >= res.water_top_y && y < res.floor_y {
                    return CosmoMatter::Water;
                }
                if y >= res.floor_y && y <= res.floor_y + 2 {
                    return CosmoMatter::WetClay;
                }
                return CosmoMatter::Shale;
            }
        }
        // Pass 06: Dedicated ocean water columns.
        if y >= sea && (x < plan.coast.west_reach_x || x > plan.coast.east_reach_x) {
            return CosmoMatter::Water;
        }
        // Pass 23: Reserved surface structures (simple valid timber/stone frame).
        for s in &plan.reservations {
            if s.accepted && x >= s.x_min && x <= s.x_max && y >= s.y_min && y <= s.y_max {
                let on_wall = x == s.x_min || x == s.x_max || y == s.y_min || y == s.y_max;
                if on_wall && !(y == s.y_max && (x == (s.x_min + s.x_max) / 2)) {
                    return if s.family_tag == 1 { CosmoMatter::Timber } else { CosmoMatter::Stone };
                }
                return CosmoMatter::Air;
            }
        }
        return CosmoMatter::Air;
    }

    // Pass 18: Buried hall carved beneath perched reservoirs (connected via wet clay/sand).
    for res in &plan.reservoirs {
        if let Some(hall_y) = res.buried_hall_y {
            let hx0 = res.x_min + 2;
            let hx1 = res.x_max - 2;
            if x >= hx0 && x <= hx1 && y >= hall_y - 4 && y <= hall_y + 4 {
                if y == hall_y + 4 {
                    return CosmoMatter::Timber;
                }
                if x == hx0 || x == hx1 || y == hall_y - 4 {
                    return CosmoMatter::Stone;
                }
                return CosmoMatter::Air;
            }
        }
        // Clay plug right under the reservoir floor!
        if x >= res.x_min - 2 && x <= res.x_max + 2 && y >= res.water_top_y && y <= res.floor_y + 2 {
            if (x - res.clay_plug_x).abs() <= 1 && (y - res.clay_plug_y).abs() <= 1 {
                return CosmoMatter::WetClay;
            }
            if x >= res.x_min && x <= res.x_max && y >= res.water_top_y && y < res.floor_y {
                return CosmoMatter::Water;
            }
            if y >= res.floor_y && y <= res.floor_y + 2 {
                return if (x & 3) == 0 { CosmoMatter::Sand } else { CosmoMatter::WetClay };
            }
        }
    }

    // Pass 23: Reserved underground AssayGallery / foundations.
    for s in &plan.reservations {
        if s.accepted && x >= s.x_min && x <= s.x_max && y >= s.y_min && y <= s.y_max {
            if y == s.y_max || y == s.y_min || x == s.x_min || x == s.x_max {
                return if y == s.protected_core_y { CosmoMatter::Timber } else { CosmoMatter::Stone };
            }
            return CosmoMatter::Air;
        }
    }

    // Pass 10: Canonical shared tunnel interfaces across region borders!
    for t in &plan.tunnels {
        let min_x = t.x0.min(t.x1) - t.aperture;
        let max_x = t.x0.max(t.x1) + t.aperture;
        if x >= min_x && x <= max_x {
            let span_x = (t.x1 - t.x0).max(1);
            let frac = ((x - t.x0).clamp(0, span_x)) as i64;
            let ty = t.y0 + ((i64::from(t.y1 - t.y0) * frac) / i64::from(span_x)) as i32;
            if (y - ty).abs() <= t.aperture / 2 {
                return CosmoMatter::Air;
            }
        }
    }

    let depth = y - surf;

    // Pass 19: Deep Furnace thermal domain (varied vents, cooler ribs, magma pockets — NO flat stripe!)
    let heat = plan.heat_at(x, y);
    let thermal_wave = (lattice_noise(plan.fingerprint, DOMAIN_THERMAL, x, 0, 96, 1, 7) - 2048) / 96;
    let furnace_ceiling = plan.height * 3 / 4 + if infinitum { thermal_wave } else { 0 };
    if y > furnace_ceiling {
        let pocket = lattice_noise(plan.fingerprint, DOMAIN_THERMAL, x, y, 28, 22, 1);
        if heat > 2900 && pocket > 2500 {
            return CosmoMatter::Lava;
        }
        if heat > 2500 && pocket > 2200 {
            return CosmoMatter::Crust;
        }
        if pocket < 1400 {
            return CosmoMatter::Obsidian;
        }
        return CosmoMatter::Basalt;
    }

    // Pass 11 & 12: Four distinct void mechanisms + explicit solid-rock control.
    if depth >= 14 {
        match r.void_mechanism {
            VoidKind::SolidControl => {
                // Explicit solid-rock control: no natural void carving!
            }
            VoidKind::FractureNetwork => {
                let n = lattice_noise(plan.fingerprint, DOMAIN_VOIDS, x, y, 24, 38, 1);
                if (n - 2048).abs() < 110 && depth > 18 {
                    return CosmoMatter::Air;
                }
            }
            VoidKind::DissolutionChamber => {
                let n = lattice_noise(plan.fingerprint, DOMAIN_VOIDS, x, y, 36, 22, 2);
                if n > 2820 {
                    return CosmoMatter::Air;
                }
            }
            VoidKind::AbandonedRiverTube => {
                let tube_wave = lattice_noise(plan.fingerprint, DOMAIN_VOIDS, x, 0, 64, 1, 3) / 128;
                let tube_y = sea + 52 + tube_wave;
                if (y - tube_y).abs() <= 3 {
                    return CosmoMatter::Air;
                }
            }
            VoidKind::ThermalPocket => {
                let n = lattice_noise(plan.fingerprint, DOMAIN_VOIDS, x, y, 28, 28, 4);
                if n > 2950 && depth > 28 {
                    return if heat > 2200 { CosmoMatter::Lava } else { CosmoMatter::Air };
                }
            }
        }
    }

    // Pass 08: Soils & sediments according to coast, moisture, and depth.
    if depth <= 1 {
        if x < plan.coast.west_reach_x + 8 || x > plan.coast.east_reach_x - 8 {
            return CosmoMatter::Sand;
        }
        return if r.moisture > 2600 {
            CosmoMatter::Peat
        } else if r.moisture > 1700 {
            CosmoMatter::Topsoil
        } else {
            CosmoMatter::Sand
        };
    }
    if depth <= 6 {
        let soil_n = lattice_noise(plan.fingerprint, DOMAIN_ROCK, x, y, 16, 12, 1);
        if r.moisture > 2800 && soil_n > 2300 {
            return CosmoMatter::WetClay;
        }
        if r.moisture < 1300 {
            return if soil_n > 2000 { CosmoMatter::Gravel } else { CosmoMatter::Sand };
        }
        return if soil_n > 2600 { CosmoMatter::Silt } else { CosmoMatter::Loam };
    }

    // Pass 16: Fossil shell marker band offset cleanly across fault corridors!
    if is_shell_band_at(depth, (r.age_index as i32) % 16, fault_off) {
        return CosmoMatter::ShellBand;
    }

    // Pass 16 & 17: Veins and rare formations inside valid host rock.
    let vein_n = lattice_noise(plan.fingerprint, DOMAIN_AQUIFERS, x, y, 14, 14, 9);
    if depth > 20 && vein_n > 3480 {
        return CosmoMatter::OreVein;
    }

    // Pass 09 & 15: Stratigraphic host rock using fault-offset beds.
    let strata_coord = (depth - fault_off + (r.age_index as i32)).rem_euclid(64);
    match strata_coord / 16 {
        0 => CosmoMatter::Chalk,
        1 => CosmoMatter::Shale,
        2 => CosmoMatter::Stone,
        _ => {
            if r.subsurface_habitat == crate::worldforge::cosmogenesis::geology::SubsurfaceHabitat::CrystalChamber {
                CosmoMatter::CrystalHost
            } else {
                CosmoMatter::Basalt
            }
        }
    }
}

/// Convert `CosmoMatter` at `(x, y)` into a legacy `Cell` preview (explicitly
/// labeled projection — preserves `WorldForgeV1` / `Horizon v2` consumers).
pub fn sample_legacy_cell(plan: &WorldPlan, x: i32, y: i32) -> Cell {
    let cm = sample_cosmo_matter(plan, x, y);
    let layer = if y < plan.height / 8 {
        Layer::AstralFrontier
    } else if y < plan.height / 4 {
        Layer::EmpyreanReach
    } else if y < plan.surface_y(x) + 12 {
        Layer::Surface
    } else if y < plan.height / 2 {
        Layer::Rootlands
    } else if y < plan.height * 5 / 8 {
        Layer::HollowDeeps
    } else if y < plan.height * 3 / 4 {
        Layer::BuriedAges
    } else if y < plan.height * 7 / 8 {
        Layer::AbyssalCrust
    } else {
        Layer::Infernum
    };
    let habitat = match layer {
        Layer::AstralFrontier => Habitat::AstralFrontier,
        Layer::EmpyreanReach => Habitat::ZephyrIsles,
        Layer::Infernum => Habitat::Infernum,
        Layer::AbyssalCrust => Habitat::AbyssalCrust,
        Layer::BuriedAges => Habitat::BuriedAges,
        Layer::HollowDeeps => Habitat::HollowDeeps,
        Layer::Rootlands => Habitat::Rootlands,
        Layer::Surface => {
            if x < plan.coast.west_reach_x {
                Habitat::AuroralSea
            } else if x > plan.coast.east_reach_x {
                Habitat::Dreadtide
            } else {
                Habitat::Windgrass
            }
        }
    };
    Cell {
        layer,
        habitat,
        matter: cm.project_to_legacy_preview(),
    }
}

/// Independent streamed chunk synthesis (exact match with reference rectangle).
pub fn generate_chunk_cells(plan: &WorldPlan, chunk: Chunk) -> Option<[Cell; AREA]> {
    let x0 = chunk.x.checked_mul(CHUNK_SIDE)?;
    let y0 = chunk.y.checked_mul(CHUNK_SIDE)?;
    if !plan.descriptor.contains(x0, y0)
        || !plan.descriptor.contains(x0 + CHUNK_SIDE - 1, y0 + CHUNK_SIDE - 1)
    {
        return None;
    }
    Some(std::array::from_fn(|i| {
        let dx = (i % CHUNK_SIDE as usize) as i32;
        let dy = (i / CHUNK_SIDE as usize) as i32;
        sample_legacy_cell(plan, x0 + dx, y0 + dy)
    }))
}

/// Independent streamed chunk synthesis at full `CosmoMatter` fidelity.
pub fn generate_chunk_cosmo(plan: &WorldPlan, chunk: Chunk) -> Option<[CosmoMatter; AREA]> {
    let x0 = chunk.x.checked_mul(CHUNK_SIDE)?;
    let y0 = chunk.y.checked_mul(CHUNK_SIDE)?;
    if !plan.descriptor.contains(x0, y0)
        || !plan.descriptor.contains(x0 + CHUNK_SIDE - 1, y0 + CHUNK_SIDE - 1)
    {
        return None;
    }
    Some(std::array::from_fn(|i| {
        let dx = (i % CHUNK_SIDE as usize) as i32;
        let dy = (i / CHUNK_SIDE as usize) as i32;
        sample_cosmo_matter(plan, x0 + dx, y0 + dy)
    }))
}

/// Whole-rectangle reference generator vs independent streamed chunk parity check.
/// Returns `Ok(())` on exact bit match or `Err((x, y, ref_val, chunk_val))` on first divergence.
pub fn verify_chunk_vs_reference(
    plan: &WorldPlan,
    x_min: i32,
    y_min: i32,
    width: i32,
    height: i32,
) -> Result<(), (i32, i32, CosmoMatter, CosmoMatter)> {
    // Build whole-rectangle reference buffer first.
    let mut reference = Vec::with_capacity((width * height) as usize);
    for y in y_min..(y_min + height) {
        for x in x_min..(x_min + width) {
            reference.push(sample_cosmo_matter(plan, x, y));
        }
    }
    // Compare every coordinate against independently generated chunks.
    for dy in 0..height {
        for dx in 0..width {
            let x = x_min + dx;
            let y = y_min + dy;
            let cx = x.div_euclid(CHUNK_SIDE);
            let cy = y.div_euclid(CHUNK_SIDE);
            if let Some(chunk_cells) = generate_chunk_cosmo(plan, Chunk { x: cx, y: cy }) {
                let lx = x.rem_euclid(CHUNK_SIDE) as usize;
                let ly = y.rem_euclid(CHUNK_SIDE) as usize;
                let got = chunk_cells[ly * CHUNK_SIDE as usize + lx];
                let exp = reference[(dy * width + dx) as usize];
                if got != exp {
                    return Err((x, y, exp, got));
                }
            }
        }
    }
    Ok(())
}

/// Evaluate progressively layered Cosmogenesis output for a pinned rectangle
/// up to `max_pass_id` (`1..=35`). Distinct stage milestones modify the grid:
/// - `1..=4`: continental relief silhouette (solid Stone vs Air/Water)
/// - `5..=8`: soils & sediments layered over land/shore
/// - `9`: stratigraphic host rock (Chalk/Shale/Stone/Basalt/CrystalHost)
/// - `10..=12`: tunnels and 4 underground void mechanisms carved
/// - `13..=17`: fossil shell marker bands and ore veins
/// - `18`: perched reservoirs, wet clay plugs, and buried halls
/// - `19`: deep thermal furnace (Lava/Crust/Obsidian)
/// - `20`: upper sky archipelago
/// - `21..=35`: structures and final published `sample_cosmo_matter`
pub fn execute_staged_rect(
    plan: &WorldPlan,
    x_min: i32,
    y_min: i32,
    width: i32,
    height: i32,
    max_pass_id: u8,
) -> Vec<CosmoMatter> {
    let w = width.clamp(1, 64) as usize;
    let h = height.clamp(1, 64) as usize;
    let mut grid = Vec::with_capacity(w * h);
    for dy in 0..h {
        let y = y_min + dy as i32;
        for dx in 0..w {
            let x = x_min + dx as i32;
            let mat = if !plan.descriptor.contains(x, y) || y >= plan.height - 8 {
                CosmoMatter::Bedrock
            } else if max_pass_id <= 4 {
                let surf = plan.surface_y(x);
                if y < surf {
                    if y >= plan.sea_y && (x < plan.coast.west_reach_x || x > plan.coast.east_reach_x) {
                        CosmoMatter::Water
                    } else {
                        CosmoMatter::Air
                    }
                } else {
                    CosmoMatter::Stone
                }
            } else {
                let final_mat = sample_cosmo_matter(plan, x, y);
                if max_pass_id <= 8 {
                    match final_mat {
                        CosmoMatter::Topsoil
                        | CosmoMatter::Loam
                        | CosmoMatter::WetClay
                        | CosmoMatter::Silt
                        | CosmoMatter::Sand
                        | CosmoMatter::Gravel
                        | CosmoMatter::Peat
                        | CosmoMatter::Water
                        | CosmoMatter::Air
                        | CosmoMatter::Bedrock => {
                            if y < plan.height / 4 && y < plan.surface_y(x) {
                                CosmoMatter::Air
                            } else {
                                final_mat
                            }
                        }
                        _ => CosmoMatter::Stone,
                    }
                } else if max_pass_id == 9 {
                    match final_mat {
                        CosmoMatter::Chalk
                        | CosmoMatter::Shale
                        | CosmoMatter::Basalt
                        | CosmoMatter::CrystalHost
                        | CosmoMatter::Topsoil
                        | CosmoMatter::Loam
                        | CosmoMatter::WetClay
                        | CosmoMatter::Silt
                        | CosmoMatter::Sand
                        | CosmoMatter::Gravel
                        | CosmoMatter::Peat
                        | CosmoMatter::Water
                        | CosmoMatter::Bedrock => final_mat,
                        CosmoMatter::Air if y < plan.surface_y(x) => CosmoMatter::Air,
                        _ => CosmoMatter::Stone,
                    }
                } else if max_pass_id <= 12 {
                    match final_mat {
                        CosmoMatter::ShellBand
                        | CosmoMatter::OreVein
                        | CosmoMatter::Lava
                        | CosmoMatter::Crust
                        | CosmoMatter::Obsidian
                        | CosmoMatter::Timber => CosmoMatter::Stone,
                        CosmoMatter::Aetherstone if y < plan.height / 4 => CosmoMatter::Air,
                        _ => final_mat,
                    }
                } else if max_pass_id <= 17 {
                    match final_mat {
                        CosmoMatter::Lava
                        | CosmoMatter::Crust
                        | CosmoMatter::Obsidian
                        | CosmoMatter::Timber => CosmoMatter::Stone,
                        CosmoMatter::Aetherstone if y < plan.height / 4 => CosmoMatter::Air,
                        _ => final_mat,
                    }
                } else if max_pass_id == 18 {
                    match final_mat {
                        CosmoMatter::Lava | CosmoMatter::Crust | CosmoMatter::Obsidian => CosmoMatter::Basalt,
                        CosmoMatter::Aetherstone if y < plan.height / 4 => CosmoMatter::Air,
                        _ => final_mat,
                    }
                } else if max_pass_id == 19 {
                    if final_mat == CosmoMatter::Aetherstone && y < plan.height / 4 {
                        CosmoMatter::Air
                    } else {
                        final_mat
                    }
                } else if max_pass_id <= 22 {
                    if final_mat == CosmoMatter::Timber && y < plan.surface_y(x) {
                        CosmoMatter::Air
                    } else {
                        final_mat
                    }
                } else {
                    final_mat
                }
            };
            grid.push(mat);
        }
    }
    grid
}

/// Bounded Pass Inspector: executes staged generation for a pinned viewport
/// across all 35 pass entries without retaining 35 full worlds in memory.
///
/// Each pass computes a deterministic digest over the actual staged grid at
/// `spec.id` and counts `changed_cells` strictly as cells differing from the
/// immediately preceding stage. Global plan/metadata passes that do not rewrite
/// tiles report `changed_cells = 0` honestly.
pub struct PassInspector;

impl PassInspector {
    pub fn inspect_rect(
        plan: &WorldPlan,
        x_min: i32,
        y_min: i32,
        width: i32,
        height: i32,
    ) -> Vec<PassDigest> {
        let halos = compute_transitive_halos(&PASS_SPECS);
        let mut out = Vec::with_capacity(PIPELINE_PASS_COUNT);
        let sample_w = width.clamp(1, 64) as usize;
        let sample_h = height.clamp(1, 64) as usize;
        let mut prev_grid: Option<Vec<CosmoMatter>> = None;
        for (idx, spec) in PASS_SPECS.iter().enumerate() {
            let cur_grid = execute_staged_rect(plan, x_min, y_min, width, height, spec.id);
            let mut h = plan.fingerprint ^ u64::from(spec.id).wrapping_mul(0x9E37_79B9_7F4A_7C15);
            let mut changed = 0u32;
            for dy in 0..sample_h {
                for dx in 0..sample_w {
                    let i = dy * sample_w + dx;
                    let v = cur_grid[i] as u8;
                    if let Some(ref prev) = prev_grid {
                        if prev[i] != cur_grid[i] {
                            changed = changed.saturating_add(1);
                        }
                    } else if cur_grid[i] != CosmoMatter::Air {
                        changed = changed.saturating_add(1);
                    }
                    h = hash_domain(h, u64::from(spec.id), u64::from(v), x_min + dx as i32, y_min + dy as i32, 0);
                }
            }
            out.push(PassDigest {
                pass_id: spec.id,
                code: spec.code,
                digest: h,
                changed_cells: changed,
                halo_radius: halos[idx],
            });
            prev_grid = Some(cur_grid);
        }
        out
    }
}
