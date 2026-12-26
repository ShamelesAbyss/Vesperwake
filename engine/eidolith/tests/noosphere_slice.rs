use eidolith::agent_budget::{AgentMembership, AgentTier, DecisionStep, PopulationScheduler, ScheduleCursor, TierBudget};
use eidolith::noosphere_neural::{Parameters, RecurrentModel, RecurrentState, StateValues, ONE};

use eidolith::noosphere_checkpoint::{encode, Checkpoint, Header, Limits, Section, SectionKey};
use eidolith::noosphere_telemetry::{DecisionFact, DecisionObservatory, Lineage};

const ROSTER: [AgentMembership; 2] = [
    AgentMembership { id: 14, tier: AgentTier::Near },
    AgentMembership { id: 89, tier: AgentTier::Near },
];
const POLICY: [TierBudget; 4] = [TierBudget { interval: 1, phase: 0, max_decisions: 1 }; 4];
type Model = RecurrentModel<1, 1, 2>;

fn drive(
    model: &Model,
    schedule: &mut PopulationScheduler,
    brains: &mut [RecurrentState<1>; 2],
    first: u64,
    last: u64,
) -> Vec<(u64, u64, usize, i16)> {
    let mut out = [DecisionStep { agent: ROSTER[0], tick: 0 }];
    (first..last)
        .map(|tick| {
            assert_eq!(schedule.schedule(tick, &mut out).unwrap().len(), 1);
            let slot = usize::from(out[0].agent.id == ROSTER[1].id);
            let sensed = match (tick, slot) {
                (0, _) => ONE,
                (1, _) => -ONE,
                _ => 0,
            };
            let result = model.advance(&mut brains[slot], &[sensed], &[true, true]).unwrap();
            (tick, out[0].agent.id, result.selected, brains[slot].values().hidden[0])
        })
        .collect()
}

#[test]
fn two_independent_brains_replay_with_same_model_and_restored_schedule() {
    let model = Model::new(1, Parameters {
        input: [[ONE]], recurrent: [[ONE]], hidden_bias: [0], output: [[ONE], [-ONE]], output_bias: [0, 0],
    }).unwrap();
    let mut schedule = PopulationScheduler::new(POLICY, 2, 0, &ROSTER).unwrap();
    let mut brains = [model.zero_state(), model.zero_state()];
    assert_eq!(drive(&model, &mut schedule, &mut brains, 0, 3), vec![
        (0, 14, 0, ONE), (1, 89, 1, -ONE), (2, 14, 0, ONE)
    ]);
    let cursor = schedule.cursor_state();
    let values = [brains[0].values(), brains[1].values()];
    // Fixture-owned LE schema. The generic envelope doesn't know our agent model.
    let mut brain_bytes = Vec::new();
    for v in values {
        brain_bytes.extend(v.model_tag.to_le_bytes());
        brain_bytes.extend(v.completed_steps.to_le_bytes());
        brain_bytes.extend(v.hidden[0].to_le_bytes());
    }
    let cursor_bytes = cursor.next_agent_by_tier[0].unwrap().to_le_bytes();
    let schema = 0x4e4f4f32;
    let limits = Limits::default();
    let checkpoint = encode(
        Header { schema, world_seed: 27, checkpoint_tick: cursor.next_tick - 1 },
        &[
            Section { key: SectionKey { kind: 1, shard: 0 }, bytes: &cursor_bytes },
            Section { key: SectionKey { kind: 2, shard: 0 }, bytes: &brain_bytes },
        ],
        &[],
        limits,
    ).unwrap();
    let loaded = Checkpoint::open(&checkpoint, schema, limits).unwrap();
    let mut entries = loaded.sections();
    let next_agent = u64::from_le_bytes(entries.next().unwrap().bytes.try_into().unwrap());
    let decoded = entries.next().unwrap().bytes;
    let decode_brain = |i: usize| {
        let b = &decoded[i * 18..i * 18 + 18];
        model.restore(StateValues {
            model_tag: u64::from_le_bytes(b[..8].try_into().unwrap()),
            completed_steps: u64::from_le_bytes(b[8..16].try_into().unwrap()),
            hidden: [i16::from_le_bytes(b[16..18].try_into().unwrap())],
        }).unwrap()
    };
    let mut restored = PopulationScheduler::from_cursor(POLICY, 2, ScheduleCursor {
        next_tick: loaded.header().checkpoint_tick + 1,
        next_agent_by_tier: [Some(next_agent), None, None, None],
    }, &ROSTER).unwrap();
    let mut restored_brains = [decode_brain(0), decode_brain(1)];
    let suffix = drive(&model, &mut schedule, &mut brains, 3, 257);
    assert_eq!(suffix, drive(&model, &mut restored, &mut restored_brains, 3, 257));
    assert_eq!(&suffix[..2], &[(3, 89, 1, -ONE), (4, 14, 0, ONE)]);
    let current = Lineage { owner: 1, world_generation: 2 };
    let mut observations = DecisionObservatory::<4>::new();
    observations.begin(current).unwrap();
    for &(tick, actor, choice, activation) in &suffix[..2] {
        observations.record(current, DecisionFact {
            sequence: tick + 1, tick, stable_actor: actor, action_code: choice as u16,
            reason_code: 1, evidence_i32: Some(i32::from(activation)),
        }).unwrap();
    }
    let observed = observations.latest_for(current, ROSTER[1].id).unwrap().unwrap();
    assert_eq!((observed.action_code, observed.evidence_i32), (1, Some(-i32::from(ONE))));
    assert_eq!(brains, restored_brains);
    assert_eq!(schedule.cursor_state(), restored.cursor_state());

    // Equal observations with the history removed produce the wrong choice for 89.
    assert_eq!(model.preview(&model.zero_state(), &[0], &[true, true]).unwrap().selected, 0);
}
