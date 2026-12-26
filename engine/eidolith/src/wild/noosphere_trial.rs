//! Opt-in shadow trial. Observe *after* step_tick. No hooks in the game loop,
//! parallel world, new resident, gameplay command, renderer or save extension.
use super::*;
use crate::{
    cortex::{
        ActivationKind::Relu, AgentHandle, ControllerMode, CortexRuntime, NetworkDescriptor,
        TemplateHandle,
    },
    genesis::{Habitat, Size},
    hereditas::{
        express_phenotype, DominanceRule, GeneSpec, Genome, GenomeSchema, LineageId,
        HEREDITAS_V2_VERSION,
    },
    mnemosyne::{
        decode_genome, encode_genome, MemoryBudgetConfig, MemoryStore, Provenance, SpatialRecord,
    },
    synapse::{inspect_agent, FlightRecord, FlightRecorder},
    vesper_world::{HZ, MINE_MINED, MINE_WORKING},
    worldforge::watershed::UNIFIED,
};
use std::{collections::BTreeMap, time::Instant};

// Home survives transfer between the HUD focus and resident slots. Never index
// an animal by its mutable page, its current pose, or the player's camera.
type Home = ((i32, i32), i32, i32);
fn home(v: &Visitor) -> Home {
    (v.root, v.kind, v.variant)
}

struct Resident {
    handle: AgentHandle,
    memory: MemoryStore,
    genome: Genome,
    marking: f32,
}

#[derive(Default, Debug)]
struct Counts {
    proposals: usize,
    matching_directions: usize,
    walk_to_food: usize,
    feed_here: usize,
    visible_food: usize,
    matching_food: usize,
    sightings: usize,
    remembered: usize,
    inspections: usize,
    retirements: usize,
    markings: u16,
}

struct Observer {
    cortex: CortexRuntime,
    template: TemplateHandle,
    schema: GenomeSchema,
    residents: BTreeMap<Home, Resident>,
    founders: u64,
    flight: FlightRecorder,
}

impl Observer {
    fn new(world: &VesperWorld) -> Self {
        let mut cortex = CortexRuntime::new(world.world_session_id, 11);
        // Three visible food signals (here, left, right) and rain. Reward
        // proximity and mildly favour waiting when it rains. Frozen weights,
        // no recurrence and no policy learned from the game's chosen goal.
        let mut net =
            NetworkDescriptor::dense_seeded(1, 4, 3, 3, false, Relu, Relu, 0, 0.).unwrap();
        for edge in &mut net.ih_edges {
            edge.weight = match (edge.src, edge.dst) {
                (3, 0) => 0.1,
                (s, d) if s == d => 1.,
                _ => 0.,
            };
        }
        net.hidden_bias[0] = 0.05;
        for edge in &mut net.ho_edges {
            if edge.src == edge.dst {
                edge.weight = 1.;
            }
        }
        let template = cortex.register_template(&net).unwrap();
        let schema = GenomeSchema {
            version: HEREDITAS_V2_VERSION,
            schema_id: 1,
            genes: vec![GeneSpec::NumericRange {
                gene_id: 1,
                min: 0.,
                max: 1.,
                default: 0.5,
                mutation_sigma: 0.,
                dominance: DominanceRule::Average,
            }],
        };
        Self {
            cortex,
            template,
            schema,
            residents: BTreeMap::new(),
            founders: 0,
            flight: FlightRecorder::new(32),
        }
    }

    fn recruit(&mut self, world: &VesperWorld, v: &Visitor) {
        // Tree variants use the full integer range. Keep the complete key
        // in residents and issue a fresh, session-local founder ID on arrival.
        let (x, y) = v.root;
        self.founders += 1;
        let id = self.founders;
        let mut genome = self.schema.default_genome(LineageId(id), None).unwrap();
        let shade = (x as i64 * 7
            + y as i64 * 3
            + i64::from(v.kind)
            + i64::from(v.variant)
            + world.seed.rem_euclid(9))
        .rem_euclid(9);
        genome.values[0] = crate::hereditas::GeneValue::Numeric(0.3 + shade as f32 * 0.05);
        let light = match world.height_climate(x, y - 1).unwrap() {
            Habitat::Rimepeak | Habitat::Sunscar => 0.2,
            Habitat::Cloudpine | Habitat::Lanternfen => -0.2,
            _ => 0.,
        };
        let marking = express_phenotype(&self.schema, &genome, &[light])
            .unwrap()
            .numeric_traits[0];
        let handle = self
            .cortex
            .create_agent(
                self.template,
                id,
                ControllerMode::FrozenInference,
                false,
                0,
                0.,
            )
            .unwrap();
        let memory = MemoryStore::new(MemoryBudgetConfig {
            max_agents: 1,
            spatial_cap: 4,
            working_cap: 0,
            associative_cap: 0,
            episodic_cap: 0,
            social_cap: 0,
            skill_cap: 0,
        });
        self.residents.insert(
            home(v),
            Resident {
                handle,
                genome,
                marking,
                memory,
            },
        );
    }

    fn sample(&mut self, w: &VesperWorld, counts: &mut Counts, started: Instant) {
        let now = w.clock_ticks;
        if now % 3 != 0 {
            return;
        }
        let present = || {
            w.wild
                .visitor
                .iter()
                .chain(w.wild.neighbours.slots.iter().flatten())
        };
        self.residents.retain(|key, r| {
            if present().any(|v| home(v) == *key) {
                return true;
            }
            self.cortex.destroy_agent(r.handle).unwrap();
            counts.retirements += 1;
            false
        });

        // The 18-tick deadline identifies a fresh normal goal, including the
        // first decision after arrival. Never score an escape, pursuit or strike.
        for v in present().filter(|v| {
            v.kind >= RANGE
                && v.kind % 2 == 0
                && v.variant != -2
                && travel(v.kind) == Travel::Foot
                && v.actor.next == now + 18
                && matches!(v.actor.intent, 1 | FEED)
                && v.climb.is_none()
        }) {
            let (x, y) = (v.actor.x.div_euclid(16), v.actor.y.div_euclid(16));
            if !w.visitor_cell(v.kind, x, y) {
                continue;
            }
            if !self.residents.contains_key(&home(v)) {
                self.recruit(w, v);
            }
            let r = self.residents.get_mut(&home(v)).unwrap();
            let id = r.genome.lineage_id.0;
            counts.markings |= 1 << (r.marking * 10.) as usize;
            let tick = now as u64;
            r.memory.consolidate_tick(tick, 0.95);
            let mut signals = [0., 0., 0., u8::from(w.weather_is_rain(x)) as f32];
            let mut mask = [true, false, false];
            for (action, sign) in [0, -1, 1].into_iter().enumerate() {
                let range = if sign == 0 { 0..=0 } else { 1..=4 };
                for distance in range {
                    let u = x + sign * distance;
                    if distance > 0
                        && (!w.visitor_cell(v.kind, u, y)
                            || w.crowds_neighbour(
                                v.kind,
                                (center(u), v.actor.y),
                                (v.actor.x, v.actor.y),
                            ))
                    {
                        break;
                    }
                    let Some(tag) = w.sprig_at(u, y + 1) else {
                        continue;
                    };
                    // A remembered sprig can break ties only after a fresh
                    // visibility and support check. No omniscient sharing.
                    let known = r.memory.read_owned(id, id).is_ok_and(|m| {
                        m.spatial
                            .iter()
                            .any(|s| (s.cell_x, s.cell_y, s.tag_id) == (u, y + 1, tag as u16))
                    });
                    r.memory
                        .record_spatial(
                            id,
                            SpatialRecord {
                                cell_x: u,
                                cell_y: y + 1,
                                tag_id: tag as u16,
                                observed_tick: tick,
                                expiry_tick: tick + 72,
                                confidence: 1.,
                                priority: 1,
                                provenance: Provenance::ObservedFact,
                            },
                        )
                        .unwrap();
                    counts.sightings += 1;
                    counts.remembered += usize::from(known);
                    signals[action] = 1. - distance as f32 * 0.19 + if known { 0.03 } else { 0. };
                    mask[action] = true;
                    break;
                }
            }
            self.cortex.observe_snapshot(r.handle, &signals).unwrap();
            let p = self.cortex.infer_single(r.handle, tick, &mask).unwrap();
            assert!(mask[p.selected_action] && !p.used_fallback);
            counts.proposals += 1;
            counts.walk_to_food += usize::from(p.selected_action != 0);
            counts.feed_here += usize::from(p.selected_action == 0 && signals[0] > 0.);
            let heading = (v.actor.goal.0.div_euclid(16) - x).signum();
            let matched = [0, -1, 1][p.selected_action] == heading;
            counts.matching_directions += usize::from(matched);
            if signals[..3].iter().any(|s| *s > 0.) {
                counts.visible_food += 1;
                counts.matching_food += usize::from(matched);
            }
        }

        if now % HZ != 0 {
            return;
        }
        // Prefer the focus when eligible, otherwise one other real resident.
        let Some(r) = present().find_map(|v| self.residents.get(&home(v))) else {
            return;
        };
        let snap = inspect_agent(
            &self.cortex,
            self.template,
            r.handle,
            now as u64,
            16,
            Some(&r.memory),
            Some(&r.genome),
        )
        .unwrap();
        assert_eq!(snap.lineage_id, Some(r.genome.lineage_id));
        assert_eq!(snap.sampled_edges.len(), 16);
        assert!(snap.proposed_action.is_some() && snap.executed_action.is_none());
        assert!(snap.memory_total_records <= 4 && snap.weight_delta_l1 == 0.);
        counts.inspections += 1;
        self.flight.record(FlightRecord {
            tick: now as u64,
            state_hash: self.cortex.state_hash(),
            entities: self.cortex.live_agents() as u32,
            sim_us: started.elapsed().as_micros() as u32,
        });
    }

    fn validate(&self) {
        assert_eq!(self.cortex.live_agents(), self.residents.len());
        assert!(self.flight.len() <= 32);
        for r in self.residents.values() {
            let decoded = decode_genome(&encode_genome(&r.genome)).unwrap();
            assert_eq!(decoded, r.genome);
            decoded.validate(&self.schema).unwrap();
            let mut other = self.schema.clone();
            other.schema_id += 1;
            assert!(decoded.validate(&other).is_err());
            let id = decoded.lineage_id.0;
            assert!(matches!(
                r.memory.read_owned(id ^ 1, id),
                Err(crate::mnemosyne::MnemosyneError::PrivacyDenied)
            ));
        }
    }
}

// Full live poses include decisions, next deadlines, alarms, targets and motion,
// not merely the subset written to a save or included in an engine state hash.
#[derive(PartialEq, Debug)]
struct Frame([Animal; 3], Option<Visitor>, [Option<Visitor>; 10]);

#[derive(Default)]
struct Replay {
    frames: Vec<Frame>,
    saves: Vec<Vec<u8>>,
    steps_ns: Vec<u64>,
    observer_ns: Vec<u64>,
    counts: Counts,
}

fn replay(seed: i64, profile: u16, enabled: bool) -> Replay {
    let mut w = VesperWorld::begin_continental_versioned(
        WorldKey {
            seed,
            size: Size::Tiny,
            id: [44; 16],
        },
        profile,
        1,
    )
    .unwrap();
    let mut trace = Replay::default();
    // Allow the resident population to settle, mine adjacent soil with
    // ordinary held input, then walk, jump, return and reopen for another leg.
    let mut observer = enabled.then(|| Observer::new(&w));
    let mut cut = None;
    let mut mined = false;
    for n in 1..=960 {
        if n == 120 {
            let x = w.x.floor() as i32;
            cut = [x + 1, x - 1, x]
                .into_iter()
                .map(|u| (u, w.surface(u)))
                .find(|&(u, y)| w.reachable(u, y) && w.mineable_material(u, y));
        }
        let axis = match n {
            181..=540 | 841..=960 => 1.,
            541..=720 => -1.,
            _ => 0.,
        };
        let start = Instant::now();
        if let Some((x, y)) = cut {
            let result = w.work_mine(1, 1, x, y);
            assert!(matches!(result, MINE_WORKING | MINE_MINED));
            if result == MINE_MINED {
                cut = None;
                mined = true;
            }
        }
        w.step_tick(axis, axis != 0. && n % 48 == 0);
        let after_step = Instant::now();
        if let Some(trial) = &mut observer {
            trial.sample(&w, &mut trace.counts, start);
        }
        let end = Instant::now();
        trace
            .steps_ns
            .push(end.duration_since(start).as_nanos() as u64);
        if enabled && w.clock_ticks % 3 == 0 {
            trace
                .observer_ns
                .push(end.duration_since(after_step).as_nanos() as u64);
        }
        trace.frames.push(Frame(
            w.wild.animals,
            w.wild.visitor,
            w.wild.neighbours.slots,
        ));
        if n % 120 == 0 {
            trace.saves.push(w.encode_save());
            if n == 720 {
                let bytes = trace.saves.last().unwrap();
                let inventory = w.inventory;
                if let Some(trial) = observer.take() {
                    trial.validate();
                }
                w = VesperWorld::decode_save(bytes, 2).unwrap();
                assert_eq!(w.inventory, inventory);
                assert_eq!(&w.encode_save(), bytes);
                observer = enabled.then(|| Observer::new(&w));
            }
        }
    }
    assert!(mined);
    if let Some(trial) = observer {
        trial.validate();
    }
    trace
}

fn compare(seed: i64, profile: u16, reverse: bool) -> (Replay, Replay) {
    let a = replay(seed, profile, reverse);
    let b = replay(seed, profile, !reverse);
    let (base, watched) = if reverse { (b, a) } else { (a, b) };
    for (i, frame) in base.frames.iter().enumerate() {
        assert_eq!(frame, &watched.frames[i], "seed {seed}, tick {}", i + 1);
    }
    assert_eq!(base.saves, watched.saves, "seed {seed}");
    println!(
        "seed={seed} profile={profile} {} frames, {} saves equal. {:?}",
        base.frames.len(),
        base.saves.len(),
        watched.counts
    );
    (base, watched)
}

#[test]
fn shadow_observer_preserves_river_decisions_and_saves() {
    let (_, r) = compare(1, COSMO_RIVER, false);
    assert!(r.counts.proposals > 0 && r.counts.inspections > 0);
    assert!(r.counts.walk_to_food > 0 && r.counts.remembered > 0);
    assert!(r.counts.markings.count_ones() > 1);
    let (_, settled) = compare(3, COSMO_RIVER, true);
    assert!(settled.counts.feed_here > 0 && settled.counts.remembered > 0);
}

fn quantiles(mut ns: Vec<u64>) -> (u64, u64) {
    ns.sort_unstable();
    let at = |p| ns[(ns.len() * p + 99) / 100 - 1];
    (at(50), at(95))
}

#[test]
#[ignore = "opt-in host timing, run --release --ignored --nocapture --test-threads=1"]
fn noosphere_sequential_cost() {
    let (mut off, mut on, mut samples) = (Vec::new(), Vec::new(), Vec::new());
    let mut total = 0;
    let mut agrees = 0;
    let (mut visible, mut matching) = (0, 0);
    let mut retirements = 0;
    for (i, seed) in [1, 3, 4, -716092311].into_iter().enumerate() {
        for profile in [COSMO_RIVER, UNIFIED] {
            let (baseline, watched) = compare(seed, profile, (i % 2 == 1) ^ (profile == UNIFIED));
            assert!(watched.counts.proposals > 0 && watched.counts.inspections > 0);
            visible += watched.counts.visible_food;
            matching += watched.counts.matching_food;
            retirements += watched.counts.retirements;
            total += watched.counts.proposals;
            agrees += watched.counts.matching_directions;
            off.extend(baseline.steps_ns);
            on.extend(watched.steps_ns);
            samples.extend(watched.observer_ns);
        }
    }
    assert!(visible > 0 && retirements > 0);
    println!(
        "host p50/p95 ns, {} steps per mode, {} wildlife samples, baseline {:?}, enabled {:?}, observer alone {:?}, advisory headings {agrees}/{total} agree ({matching}/{visible} with food in view)",
        off.len(), samples.len(), quantiles(off), quantiles(on), quantiles(samples)
    );
}
