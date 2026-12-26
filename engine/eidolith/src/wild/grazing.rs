//! A single stateless, frozen food scorer shared by ordinary foot grazers.
//! The visitor owns its gait. Collision, alarms and approach deadlines still
//! belong to advance_range. No generated destinations or additional clock.
use super::*;
use crate::{
    cortex::{
        ActivationKind::Relu, AgentHandle, ControllerMode, CortexError, CortexRuntime,
        NetworkDescriptor,
    },
    genesis::Habitat,
    hereditas::{
        express_phenotype, DominanceRule, GeneSpec, GeneValue, GenomeSchema, LineageId,
        HEREDITAS_V2_VERSION,
    },
    worldforge::watershed::UNIFIED,
};

// Measured by noosphere_trial. The four inputs are food here, to the left,
// to the right and rain. The first output is stay, the other two are walks.
pub(super) fn feeding_template() -> Result<NetworkDescriptor, CortexError> {
    let mut net = NetworkDescriptor::dense_seeded(1, 4, 3, 3, false, Relu, Relu, 0, 0.)?;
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
    Ok(net)
}

struct Scorer {
    cortex: CortexRuntime,
    scratch: AgentHandle,
    schema: GenomeSchema,
}

impl Scorer {
    fn new(session: u64) -> Result<Self, CortexError> {
        let mut cortex = CortexRuntime::new(session, 1);
        let template = cortex.register_template(&feeding_template()?)?;
        let scratch = cortex.create_agent(template, 1, ControllerMode::Evaluation, false, 0, 0.)?;
        let schema = GenomeSchema {
            version: HEREDITAS_V2_VERSION,
            schema_id: u64::from_be_bytes(*b"GRAZE001"),
            genes: vec![GeneSpec::NumericRange {
                gene_id: 1,
                min: 0.,
                max: 1.,
                default: 0.5,
                mutation_sigma: 0.,
                dominance: DominanceRule::Average,
            }],
        };
        Ok(Self {
            cortex,
            scratch,
            schema,
        })
    }

    // A founder's disposition follows its species and home, not its current
    // position, HUD slot, spawn order, weather, or mutable tree record.
    fn temperament(&self, seed: i64, v: Visitor) -> Option<u8> {
        let (x, y) = v.root;
        let key = (seed as u64).rotate_left(23)
            ^ ((x as u32 as u64) << 32)
            ^ (y as u32 as u64)
            ^ (v.kind as u64).rotate_left(48);
        let marks = key.wrapping_mul(0x9e3779b97f4a7c15);
        let mut founder = self.schema.default_genome(LineageId(key), None).ok()?;
        founder.values[0] = GeneValue::Numeric((marks >> 56) as f32 / 255.);
        let adaptation = match COMMUNITIES[((v.kind - RANGE) / 2) as usize].habitat {
            Habitat::Sunscar => 0.1,
            Habitat::Rimepeak => -0.1,
            _ => 0.,
        };
        let drive = express_phenotype(&self.schema, &founder, &[adaptation])
            .ok()?
            .numeric_traits[0];
        Some(1 + (drive * 4.).round() as u8)
    }

    fn direction(
        &mut self,
        distances: [i32; 2],
        rain: bool,
        drive: f32,
        tick: i64,
    ) -> Option<usize> {
        let [left, right] = distances;
        let legal = [true, left > 0, right > 0];
        let scent = |d: i32| {
            if d == 0 {
                0.
            } else {
                (1. - d as f32 * 0.19) * drive
            }
        };
        let signals = [0., scent(left), scent(right), u8::from(rain) as f32];
        self.cortex.observe_snapshot(self.scratch, &signals).ok()?;
        let p = self
            .cortex
            .infer_single(self.scratch, tick as u64, &legal)
            .ok()?;
        (!p.used_fallback && legal.get(p.selected_action) == Some(&true))
            .then_some(p.selected_action)
    }
}

#[derive(Default)]
pub(super) struct Forage {
    scorer: Option<Box<Scorer>>,
    #[cfg(test)]
    paused: bool,
    #[cfg(test)]
    proposals: usize,
    #[cfg(test)]
    pauses: usize,
}

impl std::fmt::Debug for Forage {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("Forage")
            .field("ready", &self.scorer.is_some())
            .finish()
    }
}

// Never copy an engine handle into another world. There is no hidden state:
// Evaluation overwrites the four signals each call and never learns.
impl Clone for Forage {
    fn clone(&self) -> Self {
        Self::default()
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub(super) struct Gait {
    drive: u8,
    pub(super) approaching: bool,
}

impl Gait {
    pub(super) fn pace(self, now: i64) -> i32 {
        // Keep the normal graze-pause rhythm. Bolder animals take a longer
        // stride and spend an extra beat walking, never faster than escape.
        let (stride, beat) = match self.drive {
            1 | 2 => (2, 9),
            4 | 5 => (4, 12),
            _ => (3, 9),
        };
        if now % 24 < beat {
            stride
        } else {
            0
        }
    }
}

impl VesperWorld {
    pub(super) fn follow_sprig(
        &mut self,
        v: Visitor,
        actor: &mut Animal,
        gait: &mut Gait,
        side: i32,
        rain: bool,
    ) -> bool {
        let (x, y) = (actor.x.div_euclid(16), actor.y.div_euclid(16));
        if self.sprig_at(x, y + 1).is_some() {
            actor.goal = (center(x), center(y));
            actor.intent = FEED;
            return true;
        }

        let eligible = self.terrain_version() == UNIFIED
            && species(v.kind).behavior == Behavior::Graze
            && v.variant != -2
            && self.wild.hunt.is_none()
            && self.bell.view.site.is_none()
            && !(8700..=13200).contains(&self.clock_ticks.rem_euclid(14400));
        #[cfg(test)]
        let eligible = eligible && !self.wild.forage.paused;

        let mut distances = [0, 0];
        let mut first = None;
        for sign in [side, -side] {
            for step in 1..=4 {
                let u = x + sign * step;
                if !self.visitor_cell(v.kind, u, y)
                    || (eligible
                        && self.crowds_neighbour(v.kind, (center(u), actor.y), (actor.x, actor.y)))
                {
                    break;
                }
                if self.sprig_at(u, y + 1).is_some() {
                    if !eligible {
                        actor.goal = (center(u), center(y));
                        return true;
                    }
                    first.get_or_insert(u);
                    distances[usize::from(sign > 0)] = step;
                    break;
                }
            }
        }
        let Some(fallback) = first else { return false };
        // A failed scorer keeps the first reachable treatment in the game's
        // original search order. No synthetic FEED and no stale destination.
        actor.goal = (center(fallback), center(y));
        let forage = &mut self.wild.forage;
        if forage.scorer.is_none() {
            forage.scorer = Scorer::new(self.world_session_id).ok().map(Box::new);
        }
        let Some(scorer) = forage.scorer.as_mut() else {
            return true;
        };
        if gait.drive == 0 {
            let Some(drive) = scorer.temperament(self.seed, v) else {
                return true;
            };
            gait.drive = drive;
        }
        // A wary animal may stop to listen once. After resting, revalidate
        // the whole ledge and offer full-strength signals to avoid a stall.
        let drive = if v.actor.intent == neighbours::REST {
            1.
        } else {
            f32::from(gait.drive) / 5.
        };
        let Some(choice) = scorer.direction(distances, rain, drive, self.clock_ticks) else {
            return true;
        };
        #[cfg(test)]
        {
            forage.proposals += 1;
            forage.pauses += usize::from(choice == 0);
        }
        if choice == 0 {
            actor.intent = neighbours::REST;
            actor.goal = (actor.x, actor.y);
        } else {
            gait.approaching = true;
            let u = if choice == 1 {
                x - distances[0]
            } else {
                x + distances[1]
            };
            actor.goal = (center(u), center(y));
        }
        true
    }
}

#[cfg(test)]
mod tests;
