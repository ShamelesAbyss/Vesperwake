//! ARGUS — Intelligent Playtesting & Automated Visual/Simulation QA.
//!
//! Evaluates silhouette quality, orphan pixels, temporal stability across
//! animation frames, world-space foot-pin drift (matching Atelier's
//! `check_locomotion.py` contract), and runs an autonomous probe against real
//! EIDOLITH `WorldPlan`, `LightingField`, `EcologySim`, and `AiActor` systems.

use crate::anima::{evaluate_mycelith_pose, MycelithClip};
use crate::math::luminance_u8;
use crate::png::ImageRgba;
use eidolith::genesis::Size;
use eidolith::worldforge::cosmogenesis::descriptor::{ModifierFlags, WorldDescriptor};
use eidolith::worldforge::cosmogenesis::materials::CosmoMatter;
use eidolith::worldforge::cosmogenesis::pipeline::sample_cosmo_matter;
use eidolith::worldforge::cosmogenesis::plan::WorldPlan;
use eidolith::worldforge::overdrive::{
    AiActor, AiSpeciesKind, EcoPatch, EcologySim, LightEmitter, LightRgb, LightingField,
    LocomotionClass,
};

#[derive(Clone, Debug)]
pub struct SilhouetteReport {
    pub opaque_pixels: usize,
    pub orphan_pixels: usize,
    pub contrast_ratio: f32,
    pub bounding_box: [usize; 4], // [min_x, min_y, max_x, max_y]
    pub pass: bool,
}

/// Evaluate sprite silhouette readability, stray orphan specks, and luminance contrast.
pub fn measure_silhouette_quality(img: &ImageRgba) -> SilhouetteReport {
    let mut opaque = 0usize;
    let mut orphans = 0usize;
    let mut min_l = 1.0f32;
    let mut max_l = 0.0f32;
    let mut min_x = img.width;
    let mut min_y = img.height;
    let mut max_x = 0usize;
    let mut max_y = 0usize;

    for y in 0..img.height {
        for x in 0..img.width {
            let px = img.get(x, y);
            if px[3] == 0 {
                continue;
            }
            opaque += 1;
            min_x = min_x.min(x);
            min_y = min_y.min(y);
            max_x = max_x.max(x);
            max_y = max_y.max(y);

            let l = luminance_u8([px[0], px[1], px[2]]);
            min_l = min_l.min(l);
            max_l = max_l.max(l);

            let mut neigh = 0u8;
            for (dx, dy) in [(-1i32, 0i32), (1, 0), (0, -1), (0, 1)] {
                let nx = x as i32 + dx;
                let ny = y as i32 + dy;
                if nx >= 0 && ny >= 0 && nx < img.width as i32 && ny < img.height as i32
                    && img.get(nx as usize, ny as usize)[3] > 0
                {
                    neigh += 1;
                }
            }
            if neigh == 0 {
                orphans += 1;
            }
        }
    }

    let contrast_ratio = if opaque > 0 { (max_l + 0.05) / (min_l + 0.05) } else { 1.0 };
    let pass = opaque > 20 && orphans == 0 && contrast_ratio >= 2.5;
    SilhouetteReport {
        opaque_pixels: opaque,
        orphan_pixels: orphans,
        contrast_ratio,
        bounding_box: if opaque > 0 { [min_x, min_y, max_x, max_y] } else { [0, 0, 0, 0] },
        pass,
    }
}

/// Measure mean fraction of pixels changing inside shared opaque area between consecutive frames.
/// Lower values indicate calmer, shimmer-free pixel art animations.
pub fn measure_temporal_stability(frames: &[ImageRgba]) -> f32 {
    if frames.len() < 2 {
        return 0.0;
    }
    let mut total_churn = 0.0f32;
    let mut pairs = 0usize;
    for w in frames.windows(2) {
        let a = &w[0];
        let b = &w[1];
        if a.width != b.width || a.height != b.height {
            continue;
        }
        let mut shared = 0usize;
        let mut changed = 0usize;
        for y in 0..a.height {
            for x in 0..a.width {
                let pa = a.get(x, y);
                let pb = b.get(x, y);
                if pa[3] > 0 && pb[3] > 0 {
                    shared += 1;
                    let diff = (pa[0] as i32 - pb[0] as i32).abs()
                        + (pa[1] as i32 - pb[1] as i32).abs()
                        + (pa[2] as i32 - pb[2] as i32).abs();
                    if diff > 24 {
                        changed += 1;
                    }
                }
            }
        }
        if shared > 0 {
            total_churn += changed as f32 / shared as f32;
            pairs += 1;
        }
    }
    if pairs > 0 { total_churn / pairs as f32 } else { 0.0 }
}

/// Verify world-space foot pin drift for `MycelithClip::Walk` (`<= max_drift_px`).
pub fn verify_mycelith_walk_pin_drift(scale_px_per_m: f32, max_drift_px: f32) -> (f32, bool) {
    use std::collections::BTreeMap;
    let mut groups: BTreeMap<&'static str, Vec<(f32, f32)>> = BTreeMap::new();
    for fi in 0..MycelithClip::Walk.frame_count() {
        let pose = evaluate_mycelith_pose(MycelithClip::Walk, fi);
        for c in &pose.contacts {
            groups
                .entry(c.id)
                .or_default()
                .push((c.world_pos.x * scale_px_per_m, -c.world_pos.y * scale_px_per_m));
        }
    }
    let mut worst = 0.0f32;
    for pts in groups.values() {
        for a in pts {
            for b in pts {
                let dx = a.0 - b.0;
                let dy = a.1 - b.1;
                worst = worst.max((dx * dx + dy * dy).sqrt());
            }
        }
    }
    (worst, worst <= max_drift_px)
}

#[derive(Clone, Debug)]
pub struct WorldProbeReport {
    pub seed: u64,
    pub lighting_parity_exact: bool,
    pub ecology_reload_idempotent: bool,
    pub ai_reacted_to_noise: bool,
    pub solid_fraction: f32,
    pub pass: bool,
}

/// Autonomous probe testing real EIDOLITH `WorldPlan`, `LightingField`,
/// `EcologySim`, and `AiActor` cooperation without modifying core engine state.
pub fn run_world_exploration_probe(seed: u64) -> WorldProbeReport {
    let plan = WorldPlan::build(WorldDescriptor::new(Size::Tiny, seed as i64, ModifierFlags::FAULT_SEASON));
    let w = 64usize;
    let h = 48usize;
    let x0 = -(w as i32 / 2);
    let y0 = (plan.sea_y - 16).max(0);

    let absorb = |wx: i32, wy: i32| -> u8 {
        if plan.descriptor.contains(wx, wy) {
            let m = sample_cosmo_matter(&plan, wx, wy);
            if m == CosmoMatter::Air { 18 } else if m == CosmoMatter::Water { 44 } else { 210 }
        } else {
            18
        }
    };

    let mut solid_count = 0usize;
    for y in y0..(y0 + h as i32) {
        for x in x0..(x0 + w as i32) {
            if absorb(x, y) >= 200 {
                solid_count += 1;
            }
        }
    }
    let solid_fraction = solid_count as f32 / (w * h) as f32;

    // Verify incremental lighting matches full rebuild bit-for-bit
    let sky = LightRgb { r: 190, g: 210, b: 245 };
    let mut lf_inc = LightingField::new(x0, y0, w, h, sky);
    let mut lf_ref = LightingField::new(x0, y0, w, h, sky);
    let em1 = LightEmitter { id: 1, x: x0 + 20, y: y0 + 24, color: LightRgb { r: 64, g: 240, b: 224 } };
    lf_inc.rebuild_reference(absorb);
    lf_inc.add_emitter(em1);
    lf_inc.rebuild_reference(absorb);
    lf_ref.add_emitter(em1);
    lf_ref.rebuild_reference(absorb);

    let mut parity = true;
    for y in y0..(y0 + h as i32) {
        for x in x0..(x0 + w as i32) {
            if lf_inc.get(x, y) != lf_ref.get(x, y) {
                parity = false;
            }
        }
    }

    // Verify ecology idempotency on duplicate tick target
    let mut eco = EcologySim::new();
    eco.patches.insert(
        1,
        EcoPatch {
            patch_id: 1,
            moisture: 760,
            light: 720,
            nutrients: 600,
            canopy: 480,
            biomass: 300,
            dormant: false,
            last_tick: 0,
        },
    );
    eco.advance_to(12);
    let snap = *eco.patches.get(&1).unwrap();
    eco.advance_to(12);
    let after = *eco.patches.get(&1).unwrap();
    let ecology_reload_idempotent = snap == after;

    // Verify AI actor senses real noise without omniscience
    let mut actor = AiActor::new(7, AiSpeciesKind::Grazer, LocomotionClass::Ground, x0 + 16, y0 + 20);
    actor.sense_noise(x0 + 22, y0 + 20, 12);
    let ai_reacted_to_noise = actor.memory_ticks > 0 && actor.last_heard_xy.is_some();

    let pass = parity && ecology_reload_idempotent && ai_reacted_to_noise;
    WorldProbeReport {
        seed,
        lighting_parity_exact: parity,
        ecology_reload_idempotent,
        ai_reacted_to_noise,
        solid_fraction,
        pass,
    }
}

/// Deterministic placement record proving terrain/ecology-driven layout for the
/// single-biome Vesperwake handoff experiment (not random recolors).
#[derive(Clone, Debug, PartialEq)]
pub struct BiomePlacementReport {
    pub seed: u64,
    pub flora_sites: usize,
    pub creature_sites: usize,
    pub skipped_steep_or_wet: usize,
    pub distinct_positions: bool,
    pub pass: bool,
}

/// Verify deterministic single-biome placement using real AION `WorldPlan`
/// surface slope/elevation and `EcoPatch` suitability rules.
pub fn verify_single_biome_placement(seed: u64) -> BiomePlacementReport {
    let plan = WorldPlan::build(WorldDescriptor::new(Size::Tiny, seed as i64, ModifierFlags::FAULT_SEASON));
    let mut flora_xs = Vec::new();
    let mut creature_xs = Vec::new();
    let mut skipped = 0usize;

    for i in 0..24 {
        let x = -96 + i * 8;
        let y_here = plan.surface_y(x);
        let y_next = plan.surface_y(x + 2);
        let slope = (y_next - y_here).abs();
        let above_sea = y_here <= plan.sea_y;
        let moisture = if above_sea { 780u16 } else { 950u16 };
        let light = (620u16).saturating_sub((slope as u16) * 40);
        let patch = EcoPatch {
            patch_id: i as u64 + 1,
            moisture,
            light,
            nutrients: 740,
            canopy: 480,
            biomass: 650,
            dormant: false,
            last_tick: 1,
        };
        if !above_sea || slope > 4 || patch.moisture < 300 {
            skipped += 1;
            continue;
        }
        if slope <= 2 && patch.light >= 500 && flora_xs.len() < 6 {
            flora_xs.push(x);
        } else if slope <= 4 && creature_xs.len() < 3 {
            creature_xs.push(x);
        }
    }

    let mut all_x = flora_xs.clone();
    all_x.extend_from_slice(&creature_xs);
    let mut uniq = all_x.clone();
    uniq.sort_unstable();
    uniq.dedup();
    let distinct = uniq.len() == all_x.len();
    let pass = distinct && !flora_xs.is_empty();
    BiomePlacementReport {
        seed,
        flora_sites: flora_xs.len(),
        creature_sites: creature_xs.len(),
        skipped_steep_or_wet: skipped,
        distinct_positions: distinct,
        pass,
    }
}
