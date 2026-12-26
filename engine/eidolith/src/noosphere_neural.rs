//! NOOSPHERE's bounded fixed-point recurrent inference primitive.
//!
//! A shared immutable model drives independently owned recurrent states.
//! The caller decides which observations and outputs mean anything in its
//! simulation. This module has no world access, scheduler, RNG, allocation,
//! agent registry, learning rule, serialization format or external backend.

/// Q8 value representing 1.0. Sensor and recurrent state range is [-ONE, ONE].
pub const ONE: i16 = 256;
pub const MAX_INPUTS: usize = 32;
pub const MAX_HIDDEN: usize = 32;
pub const MAX_OUTPUTS: usize = 16;
pub const MAX_PARAMETER_ABS: i16 = 1024;

/// Weights and biases are signed Q8. Biases are in the same scale as activated
/// values; each matrix is row-major: one row per destination unit.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Parameters<const I: usize, const H: usize, const O: usize> {
    pub input: [[i16; I]; H],
    pub recurrent: [[i16; H]; H],
    pub hidden_bias: [i16; H],
    pub output: [[i16; H]; O],
    pub output_bias: [i16; O],
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum InferenceError {
    InvalidDimensions,
    InvalidModelTag,
    ParameterOutOfRange,
    WrongModel,
    InvalidHiddenState,
    ObservationOutOfRange,
    NoAvailableOutput,
    StepExhausted,
}

/// The tag is a caller-owned template/version identity, not a fingerprint of
/// the weights. Engines restoring state must provision a one-to-one mapping
/// between nonzero tags and validated parameter blocks.
#[derive(Clone, Debug)]
pub struct RecurrentModel<const I: usize, const H: usize, const O: usize> {
    tag: u64,
    parameters: Parameters<I, H, O>,
}

/// Portable value-level seam for tests and a future owning serializer.
/// It has no promised wire layout or implicit restore into a live agent.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct StateValues<const H: usize> {
    pub model_tag: u64,
    pub completed_steps: u64,
    pub hidden: [i16; H],
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct RecurrentState<const H: usize> {
    values: StateValues<H>,
}

impl<const H: usize> RecurrentState<H> {
    pub fn values(&self) -> StateValues<H> { self.values }
}

/// Q8 logits are wide signed values; unlike hidden activation, they are not
/// clipped to [-ONE, ONE]. Selection is the greatest available score, with
/// lowest output index winning ties. It is a proposal, not an executed action.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Inference<const O: usize> {
    pub scores: [i32; O],
    pub selected: usize,
}

impl<const I: usize, const H: usize, const O: usize> RecurrentModel<I, H, O> {
    pub fn new(tag: u64, parameters: Parameters<I, H, O>) -> Result<Self, InferenceError> {
        if !(1..=MAX_INPUTS).contains(&I) || !(1..=MAX_HIDDEN).contains(&H)
            || !(1..=MAX_OUTPUTS).contains(&O) {
            return Err(InferenceError::InvalidDimensions);
        }
        if tag == 0 { return Err(InferenceError::InvalidModelTag); }
        let p = &parameters;
        if p.input.iter().flatten().chain(p.recurrent.iter().flatten())
            .chain(&p.hidden_bias).chain(p.output.iter().flatten()).chain(&p.output_bias)
            .any(|&w| !(-MAX_PARAMETER_ABS..=MAX_PARAMETER_ABS).contains(&w)) {
            return Err(InferenceError::ParameterOutOfRange);
        }
        Ok(Self { tag, parameters })
    }

    pub fn zero_state(&self) -> RecurrentState<H> {
        RecurrentState { values: StateValues { model_tag: self.tag, completed_steps: 0, hidden: [0; H] } }
    }

    /// Reconstruct a value snapshot after checking the model association and
    /// all recurrent values. Starting at arbitrary bounded hidden values and
    /// timestamps is allowed; the caller owns historical authenticity.
    pub fn restore(&self, values: StateValues<H>) -> Result<RecurrentState<H>, InferenceError> {
        if values.model_tag != self.tag { return Err(InferenceError::WrongModel); }
        if !bounded(&values.hidden) { return Err(InferenceError::InvalidHiddenState); }
        Ok(RecurrentState { values })
    }

    /// Inspect the proposal without stepping the state. Does not advance a
    /// simulation clock. Repeating this read cannot accumulate neural memory.
    pub fn preview(&self, state: &RecurrentState<H>, observations: &[i16; I], available: &[bool; O])
        -> Result<Inference<O>, InferenceError>
    {
        self.infer(state, observations, available).map(|(_, output)| output)
    }

    /// Commit one recurrent transition after every validation succeeds.
    /// On error the caller receives the identical state back in place.
    pub fn advance(&self, state: &mut RecurrentState<H>, observations: &[i16; I], available: &[bool; O])
        -> Result<Inference<O>, InferenceError>
    {
        let (hidden, output) = self.infer(state, observations, available)?;
        let completed_steps = state.values.completed_steps.checked_add(1).ok_or(InferenceError::StepExhausted)?;
        state.values = StateValues { model_tag: self.tag, completed_steps, hidden };
        Ok(output)
    }

    fn infer(&self, state: &RecurrentState<H>, observations: &[i16; I], available: &[bool; O])
        -> Result<([i16; H], Inference<O>), InferenceError>
    {
        if state.values.model_tag != self.tag { return Err(InferenceError::WrongModel); }
        if !bounded(observations) { return Err(InferenceError::ObservationOutOfRange); }
        if !available.iter().any(|&v| v) { return Err(InferenceError::NoAvailableOutput); }
        let p = &self.parameters;
        let divisor = i32::from(ONE);
        // Max magnitude of the combined product sum is 2*32*1024*256 = 2^24.
        // Divide before applying Q8 bias. All signed division rounds toward zero.
        let hidden = core::array::from_fn(|i| {
            let sum = dot(&p.input[i], observations) + dot(&p.recurrent[i], &state.values.hidden);
            let pre_activation = sum / divisor + i32::from(p.hidden_bias[i]);
            pre_activation.clamp(-divisor, divisor) as i16
        });
        let scores = core::array::from_fn(|i| {
            dot(&p.output[i], &hidden) / divisor + i32::from(p.output_bias[i])
        });
        let mut selected = None;
        for i in 0..O {
            if available[i] && selected.map_or(true, |j: usize| scores[i] > scores[j]) {
                selected = Some(i);
            }
        }
        Ok((hidden, Inference { scores, selected: selected.expect("availability checked") }))
    }
}

fn bounded(values: &[i16]) -> bool {
    values.iter().all(|v| (-ONE..=ONE).contains(v))
}

fn dot<const N: usize>(a: &[i16; N], b: &[i16; N]) -> i32 {
    a.iter().zip(b).map(|(&a, &b)| i32::from(a) * i32::from(b)).sum()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn template(tag: u64) -> RecurrentModel<2, 2, 3> {
        RecurrentModel::new(tag, Parameters {
            input: [[256,0],[0,256]], recurrent: [[128,0],[0,-128]],
            hidden_bias: [0,0], output: [[256,0],[0,256],[0,0]], output_bias: [0,0,0],
        }).unwrap()
    }

    #[test]
    fn exact_step_preview_selection_and_recurrent_examples() {
        let model = template(7);
        let mut state = model.zero_state();
        let before = state.values();
        let a = model.preview(&state, &[111,-56], &[true;3]).unwrap();
        assert_eq!(a, Inference { scores: [111,-56,0], selected: 0 });
        assert_eq!(state.values(), before);
        assert_eq!(model.advance(&mut state, &[111,-56], &[true;3]).unwrap(), a);
        assert_eq!(state.values().hidden, [111,-56]);
        let b = model.advance(&mut state, &[0,0], &[true;3]).unwrap();
        assert_eq!(b.scores, [55,28,0]);
        assert_eq!(state.values().completed_steps, 2);
        let out = model.preview(&state, &[0,0], &[false,true,true]).unwrap();
        assert_eq!(out.scores, [27,-14,0]);
        assert_eq!(out.selected, 2);
        assert_eq!(model.preview(&model.zero_state(), &[0,0], &[false,true,true]).unwrap().selected, 1);
    }

    #[test]
    fn independently_owned_states_evolve_differently_under_same_probe() {
        let model = template(5);
        let mut a = model.zero_state();
        let mut b = model.zero_state();
        model.advance(&mut a, &[256,0], &[true;3]).unwrap();
        model.advance(&mut b, &[-256,0], &[true;3]).unwrap();
        let positive = model.preview(&a, &[0,0], &[true;3]).unwrap();
        let negative = model.preview(&b, &[0,0], &[true;3]).unwrap();
        assert_eq!(positive.scores, [128,0,0]);
        assert_eq!(negative.scores, [-128,0,0]);
        assert_eq!((positive.selected, negative.selected), (0,1));
        assert_eq!(b.values().hidden, [-256,0]);
    }

    #[test]
    fn invalid_requests_are_atomic_and_restore_is_model_bound() {
        let model = template(11);
        let other = template(12);
        let mut state = model.zero_state();
        let before = state.values();
        assert_eq!(model.advance(&mut state,&[257,0],&[true;3]),Err(InferenceError::ObservationOutOfRange));
        assert_eq!(model.advance(&mut state,&[0,0],&[false;3]),Err(InferenceError::NoAvailableOutput));
        assert_eq!(other.advance(&mut state,&[0,0],&[true;3]),Err(InferenceError::WrongModel));
        assert_eq!(state.values(), before);
        assert_eq!(other.restore(before),Err(InferenceError::WrongModel));
        assert_eq!(model.restore(StateValues { hidden: [-257,0], ..before }),Err(InferenceError::InvalidHiddenState));
        let last = StateValues { completed_steps: u64::MAX, ..before };
        let mut at_end = model.restore(last).unwrap();
        assert_eq!(model.advance(&mut at_end,&[0,0],&[true;3]),Err(InferenceError::StepExhausted));
        assert_eq!(at_end.values(),last);
    }

    #[test]
    fn bounded_parameters_avoid_overflow_and_reject_illegal_shapes() {
        let p = Parameters::<32,32,16> {
            input: [[1024;32];32], recurrent: [[1024;32];32], hidden_bias: [1024;32],
            output: [[1024;32];16], output_bias: [1024;16],
        };
        let model = RecurrentModel::new(2,p.clone()).unwrap();
        let mut state = model.zero_state();
        assert_eq!(model.advance(&mut state,&[256;32],&[true;16]).unwrap().scores,[33792;16]);
        assert_eq!(state.values().hidden,[256;32]);
        assert_eq!(model.advance(&mut state,&[256;32],&[true;16]).unwrap().scores,[33792;16]);
        assert_eq!(RecurrentModel::new(0,p.clone()).unwrap_err(),InferenceError::InvalidModelTag);
        let mut bad = p;
        bad.recurrent[0][0] = i16::MIN;
        assert_eq!(RecurrentModel::new(1,bad).unwrap_err(),InferenceError::ParameterOutOfRange);
        let empty = Parameters::<0,1,1> { input: [[]], recurrent:[[0]], hidden_bias:[0], output:[[0]], output_bias:[0] };
        assert_eq!(RecurrentModel::new(1,empty).unwrap_err(),InferenceError::InvalidDimensions);
    }

    #[test]
    fn state_values_restore_and_continue_exactly_over_many_sequences() {
        let model = template(13);
        let mut baseline = model.zero_state();
        for phase in 0..8_i16 {
            let input = [phase * 9, -phase * 13];
            model.advance(&mut baseline,&input,&[true;3]).unwrap();
        }
        let starting = baseline.values();
        let mut restored = model.restore(starting).unwrap();
        for phase in 0..256_i16 {
            let input = [phase - 128, 121 - phase];
            let available = [phase % 7 != 1, phase % 5 != 2, true];
            let left = model.advance(&mut baseline,&input,&available).unwrap();
            let right = model.advance(&mut restored,&input,&available).unwrap();
            assert_eq!(left,right);
            assert_eq!(baseline.values(),restored.values());
        }
        assert_eq!(baseline.values().completed_steps,264);
    }
}
