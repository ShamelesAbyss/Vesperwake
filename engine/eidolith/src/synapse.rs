//! SYNAPSE — Truthful, bounded, read-only neural & simulation observability for EIDOLITH v0.5.0.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external dependencies, MSRV 1.70+.
//!
//! Hard invariants:
//! - Strictly read-only (`&self` on all simulation subsystems): enabling SYNAPSE NEVER
//!   alters authoritative simulation state hashes or timing semantics.
//! - Reports actual computed inputs, hidden activations, recurrent state, sampled weights,
//!   considered scores, proposed action vs executed action, learning deltas, memory occupancy,
//!   lineage links, conservation ledgers, and separate `full/reduced/dormant/aggregated` counts.
//! - Bounded export & graph packet sizes (never emits all edges for all agents every frame).
//! - Projects bounded node/edge graphs directly into LUMEN II overlay-quad bounds.
//! - Zero-dependency JSON & CSV exporters + fixed-capacity `FlightRecorder`.

use crate::biosphere_v2::{BiosphereWorld, ConservationLedger};
use crate::cortex::{AgentHandle, CortexError, CortexRuntime, TemplateHandle};
use crate::hereditas::{Genome, LineageId};
use crate::hyperion::{HyperionWorld, TierBreakdown};
use crate::mnemosyne::MemoryStore;
use std::fmt::Write as _;

pub const SYNAPSE_FORMAT_VERSION: u16 = 1;
pub const MAX_SAMPLED_EDGES: usize = 256;
pub const MAX_HEATMAP_CELLS: usize = 64 * 64;
pub const MAX_FLIGHT_RECORDER_CAP: usize = 4096;

/// Sampled directed edge value for bounded Neural Observatory rendering.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct SampledEdge {
    pub layer: u8, // 0=IH, 1=HH, 2=HO
    pub src: u16,
    pub dst: u16,
    pub base_weight: f32,
    pub delta_weight: f32,
}

/// Truthful read-only neural snapshot for one selected agent at a specific simulation tick.
#[derive(Debug, Clone, PartialEq)]
pub struct NeuralSnapshot {
    pub version: u16,
    pub stable_agent_id: u64,
    pub template_tag: u64,
    pub tick: u64,
    pub inputs: Vec<f32>,
    pub hidden_activations: Vec<f32>,
    pub output_scores: Vec<f32>,
    pub proposed_action: Option<usize>,
    pub executed_action: Option<usize>,
    pub last_reward: f32,
    pub weight_delta_l1: f32,
    pub sampled_edges: Vec<SampledEdge>,
    pub memory_total_records: usize,
    pub lineage_id: Option<LineageId>,
    pub generation: Option<u32>,
}

/// Read-only simulation-wide observability frame.
#[derive(Debug, Clone, PartialEq)]
pub struct SimulationTelemetrySnapshot {
    pub version: u16,
    pub tick: u64,
    pub state_hash: u64,
    pub worker_count: usize,
    pub sim_step_us: u64,
    pub decisions_per_sec: f64,
    pub learning_updates_per_sec: f64,
    pub breakdown: TierBreakdown,
    pub addressable_cells: u64,
    pub resident_regions: usize,
    pub dirty_bio_chunks: usize,
    pub bio_conservation: ConservationLedger,
    pub tracked_cortex_bytes: usize,
    pub tracked_hyperion_bytes: usize,
    pub tracked_mnemosyne_bytes: usize,
    pub tracked_biosphere_bytes: usize,
    pub gpu_timestamp_us: Option<u64>,
    pub present_fps_measured: Option<f64>,
    pub thermal_note: &'static str,
}

/// Minimal quad representation compatible with LUMEN II overlay budgets (`kMaxOverlayQuads`).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct OverlayQuad {
    pub x: f32,
    pub y: f32,
    pub w: f32,
    pub h: f32,
    pub r: u8,
    pub g: u8,
    pub b: u8,
    pub a: u8,
}

/// Bounded node/edge graph packet ready for a game's Neural Observatory UI.
#[derive(Debug, Clone, PartialEq)]
pub struct GraphPacket {
    pub nodes: Vec<(u8, u16, f32)>, // (layer: 0=in,1=hid,2=out, index, activation)
    pub edges: Vec<SampledEdge>,
}

/// Bounded 2D heatmap packet (e.g., water, vegetation, or fire intensity).
#[derive(Debug, Clone, PartialEq)]
pub struct HeatmapPacket {
    pub width: usize,
    pub height: usize,
    pub values: Vec<f32>,
}

/// Fixed-capacity flight recorder keeping tick-boundary hashes with zero unbounded growth.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct FlightRecord {
    pub tick: u64,
    pub state_hash: u64,
    pub entities: u32,
    pub sim_us: u32,
}

pub struct FlightRecorder {
    cap: usize,
    buf: Vec<FlightRecord>,
    write_pos: usize,
    total_recorded: u64,
}

impl FlightRecorder {
    pub fn new(capacity: usize) -> Self {
        let cap = capacity.clamp(1, MAX_FLIGHT_RECORDER_CAP);
        Self {
            cap,
            buf: Vec::with_capacity(cap),
            write_pos: 0,
            total_recorded: 0,
        }
    }

    pub fn capacity(&self) -> usize { self.cap }
    pub fn len(&self) -> usize { self.buf.len() }
    pub fn is_empty(&self) -> bool { self.buf.is_empty() }
    pub fn total_recorded(&self) -> u64 { self.total_recorded }

    pub fn record(&mut self, rec: FlightRecord) {
        if self.buf.len() < self.cap {
            self.buf.push(rec);
        } else {
            self.buf[self.write_pos] = rec;
        }
        self.write_pos = (self.write_pos + 1) % self.cap;
        self.total_recorded = self.total_recorded.saturating_add(1);
    }

    pub fn latest(&self) -> Option<FlightRecord> {
        if self.buf.is_empty() {
            return None;
        }
        let idx = if self.write_pos == 0 { self.buf.len() - 1 } else { self.write_pos - 1 };
        Some(self.buf[idx])
    }

    pub fn tracked_bytes(&self) -> usize {
        self.buf.capacity() * std::mem::size_of::<FlightRecord>()
    }
}

/// Capture an exact, read-only neural snapshot for one agent (strictly capped edge sample).
/// Reads directly from runtime state without cloning full population slabs.
pub fn inspect_agent(
    cortex: &CortexRuntime,
    tmpl_handle: TemplateHandle,
    agent: AgentHandle,
    tick: u64,
    max_edges: usize,
    memory: Option<&MemoryStore>,
    genome: Option<&Genome>,
) -> Result<NeuralSnapshot, CortexError> {
    let snap = cortex.snapshot_agent(agent)?;
    let tmpl = cortex.template(tmpl_handle)?;
    let cap = max_edges.min(MAX_SAMPLED_EDGES);
    let mut sampled_edges = Vec::with_capacity(cap.min(tmpl.edge_count));

    let ih_len = tmpl.ih_base_w.len();
    let hh_len = tmpl.hh_base_w.len();
    let ho_off = ih_len + hh_len;

    // Sample HO edges first (most interpretable action links), then IH, then HH, up to cap.
    for dst in 0..tmpl.output_count {
        let s = tmpl.ho_row_ptr[dst] as usize;
        let e = tmpl.ho_row_ptr[dst + 1] as usize;
        for idx in s..e {
            if sampled_edges.len() >= cap { break; }
            let delta = snap.weight_deltas.get(ho_off + idx).copied().unwrap_or(0.0);
            sampled_edges.push(SampledEdge {
                layer: 2,
                src: tmpl.ho_src[idx],
                dst: dst as u16,
                base_weight: tmpl.ho_base_w[idx],
                delta_weight: delta,
            });
        }
    }
    for dst in 0..tmpl.hidden_count {
        let s = tmpl.ih_row_ptr[dst] as usize;
        let e = tmpl.ih_row_ptr[dst + 1] as usize;
        for idx in s..e {
            if sampled_edges.len() >= cap { break; }
            let delta = snap.weight_deltas.get(idx).copied().unwrap_or(0.0);
            sampled_edges.push(SampledEdge {
                layer: 0,
                src: tmpl.ih_src[idx],
                dst: dst as u16,
                base_weight: tmpl.ih_base_w[idx],
                delta_weight: delta,
            });
        }
    }
    if tmpl.recurrent {
        for dst in 0..tmpl.hidden_count {
            let s = tmpl.hh_row_ptr[dst] as usize;
            let e = tmpl.hh_row_ptr[dst + 1] as usize;
            for idx in s..e {
                if sampled_edges.len() >= cap { break; }
                let delta = snap.weight_deltas.get(ih_len + idx).copied().unwrap_or(0.0);
                sampled_edges.push(SampledEdge {
                    layer: 1,
                    src: tmpl.hh_src[idx],
                    dst: dst as u16,
                    base_weight: tmpl.hh_base_w[idx],
                    delta_weight: delta,
                });
            }
        }
    }

    let delta_l1: f32 = snap.weight_deltas.iter().map(|v| v.abs()).sum();
    let mem_count = memory
        .and_then(|m| m.inspect_readonly(snap.stable_agent_id))
        .map(|a| a.total_records())
        .unwrap_or(0);

    Ok(NeuralSnapshot {
        version: SYNAPSE_FORMAT_VERSION,
        stable_agent_id: snap.stable_agent_id,
        template_tag: snap.template_tag,
        tick,
        inputs: snap.last_inputs,
        hidden_activations: snap.hidden_state,
        output_scores: snap.last_outputs,
        proposed_action: snap.last_selected_action,
        executed_action: snap.last_executed_action,
        last_reward: snap.last_reward,
        weight_delta_l1: delta_l1,
        sampled_edges,
        memory_total_records: mem_count,
        lineage_id: genome.map(|g| g.lineage_id),
        generation: genome.map(|g| g.generation),
    })
}

/// Capture read-only simulation-wide telemetry across all subsystems.
/// Computes the full cross-system `state_hash` only when `include_full_hash` is true
/// (avoiding O(total_state) hashing on every frame when running high-rate telemetry).
pub fn capture_simulation_telemetry_with_options(
    hyperion: &HyperionWorld,
    cortex: &CortexRuntime,
    mnemosyne: &MemoryStore,
    biosphere: &BiosphereWorld,
    worker_count: usize,
    sim_step_us: u64,
    decisions_per_sec: f64,
    learning_updates_per_sec: f64,
    include_full_hash: bool,
) -> SimulationTelemetrySnapshot {
    let combined_hash = if include_full_hash {
        hyperion.state_hash()
            ^ cortex.state_hash().rotate_left(13)
            ^ mnemosyne.state_hash().rotate_left(29)
            ^ biosphere.state_hash().rotate_left(41)
    } else {
        0
    };
    SimulationTelemetrySnapshot {
        version: SYNAPSE_FORMAT_VERSION,
        tick: hyperion.tick(),
        state_hash: combined_hash,
        worker_count,
        sim_step_us,
        decisions_per_sec,
        learning_updates_per_sec,
        breakdown: hyperion.tier_breakdown(),
        addressable_cells: hyperion.config().addressable_cells(),
        resident_regions: hyperion.resident_region_count(),
        dirty_bio_chunks: biosphere.dirty_chunks(),
        bio_conservation: biosphere.ledger,
        tracked_cortex_bytes: cortex.tracked_memory_bytes(),
        tracked_hyperion_bytes: hyperion.tracked_memory_bytes(),
        tracked_mnemosyne_bytes: mnemosyne.tracked_bytes(),
        tracked_biosphere_bytes: biosphere.tracked_bytes(),
        gpu_timestamp_us: None,
        present_fps_measured: None,
        thermal_note: "unmeasured_host_api_not_attached",
    }
}

/// Capture read-only simulation-wide telemetry across all subsystems (includes full deterministic hash).
pub fn capture_simulation_telemetry(
    hyperion: &HyperionWorld,
    cortex: &CortexRuntime,
    mnemosyne: &MemoryStore,
    biosphere: &BiosphereWorld,
    worker_count: usize,
    sim_step_us: u64,
    decisions_per_sec: f64,
    learning_updates_per_sec: f64,
) -> SimulationTelemetrySnapshot {
    capture_simulation_telemetry_with_options(
        hyperion, cortex, mnemosyne, biosphere, worker_count, sim_step_us,
        decisions_per_sec, learning_updates_per_sec, true,
    )
}

/// Build a bounded `GraphPacket` directly from a `NeuralSnapshot`.
pub fn build_graph_packet(snap: &NeuralSnapshot) -> GraphPacket {
    let mut nodes = Vec::with_capacity(snap.inputs.len() + snap.hidden_activations.len() + snap.output_scores.len());
    for (i, &v) in snap.inputs.iter().enumerate() { nodes.push((0, i as u16, v)); }
    for (i, &v) in snap.hidden_activations.iter().enumerate() { nodes.push((1, i as u16, v)); }
    for (i, &v) in snap.output_scores.iter().enumerate() { nodes.push((2, i as u16, v)); }
    GraphPacket { nodes, edges: snap.sampled_edges.clone() }
}

/// Project a `GraphPacket` into bounded LUMEN II overlay quads (`max_quads <= 16_384`).
pub fn to_lumen_overlay_quads(packet: &GraphPacket, max_quads: usize) -> Vec<OverlayQuad> {
    let cap = max_quads.min(16_384);
    let mut quads = Vec::with_capacity(packet.nodes.len().min(cap));
    for &(layer, idx, act) in &packet.nodes {
        if quads.len() >= cap { break; }
        let intensity = (act.abs().clamp(0.0, 1.0) * 255.0) as u8;
        let (r, g, b) = if act >= 0.0 { (40, intensity, 200) } else { (intensity, 50, 60) };
        quads.push(OverlayQuad {
            x: layer as f32 * 48.0,
            y: idx as f32 * 12.0,
            w: 8.0,
            h: 8.0,
            r,
            g,
            b,
            a: 220,
        });
    }
    quads
}

/// Build a bounded water/vegetation heatmap packet from BIOSPHERE II.
pub fn build_biosphere_heatmap(bio: &BiosphereWorld, x0: i32, y0: i32, width: usize, height: usize) -> HeatmapPacket {
    let w = width.min(64);
    let h = height.min(64);
    let snap = bio.capture_render_snapshot(x0, y0, w, h);
    let values = snap.water.iter().map(|&v| (v as f32 / 1000.0).clamp(0.0, 1.0)).collect();
    HeatmapPacket { width: w, height: h, values }
}

/// Zero-dependency deterministic JSON export for a `SimulationTelemetrySnapshot`.
pub fn export_telemetry_json(s: &SimulationTelemetrySnapshot, scenario_id: &str, seed: u64, git_sha: &str) -> String {
    let mut out = String::with_capacity(512);
    let _ = write!(
        out,
        "{{\"schema_version\":{},\"scenario_id\":\"{}\",\"seed\":{},\"git_sha\":\"{}\",\"tick\":{},\"state_hash\":\"{:016x}\",\"workers\":{},\"sim_step_us\":{},\"decisions_per_sec\":{:.1},\"learning_updates_per_sec\":{:.1},\"full_entities\":{},\"reduced_entities\":{},\"dormant_entities\":{},\"aggregated_pop_estimate\":{},\"addressable_cells\":{},\"resident_regions\":{},\"dirty_bio_chunks\":{},\"water_expected\":{},\"tracked_bytes\":{{\"cortex\":{},\"hyperion\":{},\"mnemosyne\":{},\"biosphere\":{}}},\"present_fps_measured\":null,\"gpu_timestamp_us\":null,\"thermal_note\":\"{}\"}}",
        s.version,
        scenario_id,
        seed,
        git_sha,
        s.tick,
        s.state_hash,
        s.worker_count,
        s.sim_step_us,
        s.decisions_per_sec,
        s.learning_updates_per_sec,
        s.breakdown.full_entities,
        s.breakdown.reduced_entities,
        s.breakdown.dormant_entities,
        s.breakdown.aggregated_population_estimate,
        s.addressable_cells,
        s.resident_regions,
        s.dirty_bio_chunks,
        s.bio_conservation.expected_water(),
        s.tracked_cortex_bytes,
        s.tracked_hyperion_bytes,
        s.tracked_mnemosyne_bytes,
        s.tracked_biosphere_bytes,
        s.thermal_note,
    );
    out
}

/// CSV header + row helper for bounded benchmark evidence export.
pub fn telemetry_csv_header() -> &'static str {
    "tick,workers,sim_step_us,decisions_per_sec,full_entities,reduced_entities,dormant_entities,aggregated_pop_estimate,resident_regions,dirty_bio_chunks,cortex_bytes,hyperion_bytes,mnemosyne_bytes,biosphere_bytes,state_hash"
}

pub fn export_telemetry_csv_row(s: &SimulationTelemetrySnapshot) -> String {
    format!(
        "{},{},{},{:.1},{},{},{},{},{},{},{},{},{},{},{:016x}",
        s.tick,
        s.worker_count,
        s.sim_step_us,
        s.decisions_per_sec,
        s.breakdown.full_entities,
        s.breakdown.reduced_entities,
        s.breakdown.dormant_entities,
        s.breakdown.aggregated_population_estimate,
        s.resident_regions,
        s.dirty_bio_chunks,
        s.tracked_cortex_bytes,
        s.tracked_hyperion_bytes,
        s.tracked_mnemosyne_bytes,
        s.tracked_biosphere_bytes,
        s.state_hash,
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::biosphere_v2::BioBoundary;
    use crate::cortex::{ActivationKind, ControllerMode, NetworkDescriptor};
    use crate::hyperion::{EntityId, FidelityTier, HyperionConfig};
    use crate::mnemosyne::MemoryBudgetConfig;

    #[test]
    fn neural_snapshot_matches_internal_state_and_learning_delta() {
        let desc = NetworkDescriptor::dense_seeded(
            77, 2, 4, 2, true, ActivationKind::Tanh, ActivationKind::Tanh, 123, 0.3,
        )
        .unwrap();
        let mut rt = CortexRuntime::new(1, 8);
        let t = rt.register_template(&desc).unwrap();
        let a = rt.create_agent(t, 1, ControllerMode::ActiveLearning, true, 1, 0.0).unwrap();
        let b = rt.create_agent(t, 2, ControllerMode::ActiveLearning, true, 1, 0.0).unwrap();

        rt.observe_snapshot(a, &[0.5, -0.5]).unwrap();
        rt.observe_snapshot(b, &[0.5, -0.5]).unwrap();
        let pa = rt.infer_single(a, 1, &[true, true]).unwrap();
        let pb = rt.infer_single(b, 1, &[true, true]).unwrap();

        let before = inspect_agent(&rt, t, a, 1, 64, None, None).unwrap();
        assert_eq!(before.output_scores, pa.scores);
        assert_eq!(before.weight_delta_l1, 0.0);

        rt.record_outcome(a, pa.selected_action, 1.0, 1).unwrap();
        rt.apply_learning_budgeted(a, 1).unwrap();
        rt.record_outcome(b, pb.selected_action, -1.0, 1).unwrap();
        rt.apply_learning_budgeted(b, 1).unwrap();

        let after_a = inspect_agent(&rt, t, a, 1, 64, None, None).unwrap();
        let after_b = inspect_agent(&rt, t, b, 1, 64, None, None).unwrap();
        assert!(after_a.weight_delta_l1 > 0.0);
        assert_ne!(after_a.sampled_edges, after_b.sampled_edges);
        assert_eq!(after_a.executed_action, Some(pa.selected_action));

        let packet = build_graph_packet(&after_a);
        assert_eq!(packet.nodes.len(), 2 + 4 + 2);
        let quads = to_lumen_overlay_quads(&packet, 16);
        assert_eq!(quads.len(), 8);
    }

    #[test]
    fn diagnostics_parity_and_bounded_flight_recorder() {
        let run = |with_synapse: bool| -> u64 {
            let desc = NetworkDescriptor::dense_seeded(
                10, 2, 4, 2, false, ActivationKind::Tanh, ActivationKind::Tanh, 9, 0.2,
            )
            .unwrap();
            let mut rt = CortexRuntime::new(1, 4);
            let t = rt.register_template(&desc).unwrap();
            let a = rt.create_agent(t, 1, ControllerMode::ActiveLearning, true, 9, 0.0).unwrap();
            let mut hyp = HyperionWorld::new(HyperionConfig::square(64, 8)).unwrap();
            hyp.spawn_entity(EntityId(1), 5, 5, 50, 0, FidelityTier::Full).unwrap();
            let mem = MemoryStore::new(MemoryBudgetConfig::compact());
            let mut bio = BiosphereWorld::new(1, 64, 64, BioBoundary::Closed, 8, 8);
            let mut rec = FlightRecorder::new(4);

            for tick in 0..20u64 {
                rt.observe_snapshot(a, &[0.3, 0.7]).unwrap();
                let p = rt.infer_single(a, tick, &[true, true]).unwrap();
                rt.record_outcome(a, p.selected_action, 0.5, tick).unwrap();
                rt.apply_learning_budgeted(a, tick).unwrap();
                hyp.step_tick().unwrap();
                bio.step_tick();
                if with_synapse {
                    let _ = inspect_agent(&rt, t, a, tick, 16, Some(&mem), None).unwrap();
                    let tel = capture_simulation_telemetry(&hyp, &rt, &mem, &bio, 1, 50, 1000.0, 1000.0);
                    rec.record(FlightRecord { tick, state_hash: tel.state_hash, entities: 1, sim_us: 50 });
                    let _ = export_telemetry_json(&tel, "parity", 1, "test");
                }
            }
            if with_synapse {
                assert_eq!(rec.len(), 4, "flight recorder must remain strictly bounded");
                assert_eq!(rec.total_recorded(), 20);
            }
            hyp.state_hash() ^ rt.state_hash() ^ mem.state_hash() ^ bio.state_hash()
        };
        assert_eq!(run(false), run(true), "SYNAPSE must never alter authoritative state");
    }
}
