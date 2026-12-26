use eidolith::noosphere_checkpoint::{encode, Checkpoint, Header, Input, Limits, Section, SectionKey};
use eidolith::noosphere_learning::{LearningLimits, PolicyOverlay};
use eidolith::noosphere_neural::{Parameters, RecurrentModel};

const HEADER: Header = Header { schema: 17, world_seed: 42, checkpoint_tick: 0 };
const ADD_FOOD: u16 = 7;
const CLEAR_FOOD: u16 = 8;

fn run(checkpoint: &[u8], gain: u8) -> [usize; 2] {
    let state = Checkpoint::open(checkpoint, HEADER.schema, Limits::default()).unwrap();
    let mut food = state.sections().next().unwrap().bytes[0];
    let mut events = state.inputs().peekable();
    let model = RecurrentModel::<1, 1, 2>::new(11, Parameters {
        input: [[0]], recurrent: [[0]], hidden_bias: [0],
        output: [[0], [0]], output_bias: [4, 0],
    }).unwrap();
    let mut brain = model.zero_state();
    let mut policy = PolicyOverlay::new(1, 11, LearningLimits { gain, bias_abs_max: 64 }).unwrap();

    std::array::from_fn(|index| {
        let tick = index as u64 + 1;
        while events.peek().is_some_and(|event| event.tick == tick) {
            match events.next().unwrap().opcode {
                ADD_FOOD => food = food.saturating_add(1),
                CLEAR_FOOD => food = 0,
                _ => unreachable!(),
            }
        }
        let raw = model.advance(&mut brain, &[0], &[true, true]).unwrap();
        let choice = policy.begin_step(11, brain.values().completed_steps, &raw, &[true, true]).unwrap();
        let selected = choice.token.selected();
        // Proposal 0 is forage. Reward only follows the committed fixture action:
        // the stock must actually decrement; a failed foraging attempt incurs cost.
        let before = food;
        if selected == 0 { food = food.saturating_sub(1); }
        let reward = if food < before { 8 } else if selected == 0 { -8 } else { 0 };
        policy.settle(choice.token, reward).unwrap();
        selected
    })
}

#[test]
fn restored_command_order_and_actual_outcomes_control_independent_learning() {
    let checkpoint = |ops: [u16; 2]| encode(
        HEADER,
        &[Section { key: SectionKey { kind: 1, shard: 0 }, bytes: &[0] }],
        &ops.map(|opcode| Input { tick: 1, opcode, bytes: &[0] }),
        Limits::default(),
    ).unwrap();
    let laid_then_removed = checkpoint([ADD_FOOD, CLEAR_FOOD]);
    let removed_then_laid = checkpoint([CLEAR_FOOD, ADD_FOOD]);
    assert_eq!(run(&laid_then_removed, 2), [0, 1]);
    assert_eq!(run(&removed_then_laid, 2), [0, 0]);
    assert_eq!(run(&laid_then_removed, 0), [0, 0]);
    assert_eq!(run(&removed_then_laid, 0), [0, 0]);
    for _ in 0..20 {
        assert_eq!(run(&laid_then_removed, 2), [0, 1]);
        assert_eq!(run(&removed_then_laid, 2), [0, 0]);
    }
}
