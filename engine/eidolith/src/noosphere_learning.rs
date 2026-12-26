//! A bounded per-owner policy overlay for NOOSPHERE recurrence.
//!
//! Reward adjusts only the chosen output's local integer bias. It does not
//! mutate the shared model or learn recurrent weights. The game or other host
//! owns action availability, execution, accounting and how observed outcomes
//! become rewards. Scores and learning deltas remain explicitly inspectable.

use crate::noosphere_neural::{Inference, MAX_OUTPUTS};

/// Maximum magnitude of an externally reported reward.
pub const MAX_REWARD_ABS: i16 = 32;
/// Safe configuration ceilings. Biases use the same Q8 integer units as
/// the underlying output scores.
pub const MAX_GAIN: u8 = 32;
pub const MAX_BIAS: i16 = 1024;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct LearningLimits {
    /// Reward-to-bias integer multiplier; zero is the no-learning control.
    pub gain: u8,
    pub bias_abs_max: i16,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum LearningError {
    InvalidOutputCount,
    InvalidIdentity,
    InvalidLimits,
    InvalidState,
    WrongModel,
    InvalidBaseInference,
    NoAvailableOutput,
    UnresolvedChoice,
    OutOfOrderStep,
    StepExhausted,
    ScoreOverflow,
    NoPendingChoice,
    WrongOutcome,
    InvalidReward,
}

/// Receipt for exactly one selected output. Do not settle it until the
/// deterministic host confirms that this exact output was executed.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct ChoiceToken {
    owner: u64,
    model_tag: u64,
    step: u64,
    selected: usize,
}

impl ChoiceToken {
    pub fn owner(self) -> u64 { self.owner }
    pub fn model_tag(self) -> u64 { self.model_tag }
    pub fn step(self) -> u64 { self.step }
    pub fn selected(self) -> usize { self.selected }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct PolicyDecision<const O: usize> {
    pub base: Inference<O>,
    pub adjusted_scores: [i32; O],
    pub token: ChoiceToken,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Reinforcement {
    pub selected: usize,
    pub reward: i16,
    pub before: i16,
    pub after: i16,
}

/// Portable values for future host-owned serialization, not a wire format.
/// Identity is provided by the host and must be stable and unique within
/// the host's session, including across restore.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct PolicyValues<const O: usize> {
    pub owner: u64,
    pub model_tag: u64,
    pub limits: LearningLimits,
    /// Last successfully proposed neural step, settled or not. Starts at 0.
    pub last_step: u64,
    pub output_bias: [i16; O],
    pub pending_output: Option<usize>,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct PolicyOverlay<const O: usize> {
    values: PolicyValues<O>,
}

impl<const O: usize> PolicyOverlay<O> {
    pub fn new(owner: u64, model_tag: u64, limits: LearningLimits) -> Result<Self, LearningError> {
        Self::restore(PolicyValues {
            owner,
            model_tag,
            limits,
            last_step: 0,
            output_bias: [0; O],
            pending_output: None,
        })
    }

    pub fn restore(values: PolicyValues<O>) -> Result<Self, LearningError> {
        if !(1..=MAX_OUTPUTS).contains(&O) {
            return Err(LearningError::InvalidOutputCount);
        }
        if values.owner == 0 || values.model_tag == 0 {
            return Err(LearningError::InvalidIdentity);
        }
        let limit = values.limits.bias_abs_max;
        if !(1..=MAX_BIAS).contains(&limit) || values.limits.gain > MAX_GAIN {
            return Err(LearningError::InvalidLimits);
        }
        if values.pending_output.map_or(false, |i| i >= O || values.last_step == 0)
            || values.output_bias.iter().any(|b| !(-limit..=limit).contains(b))
            || ((values.limits.gain == 0 || values.last_step == 0)
                && values.output_bias.iter().any(|&b| b != 0))
        {
            return Err(LearningError::InvalidState);
        }
        Ok(Self { values })
    }

    pub fn values(&self) -> PolicyValues<O> { self.values }

    /// Rebuild an outstanding receipt when restoring the owning policy.
    pub fn pending(&self) -> Option<ChoiceToken> {
        self.values.pending_output.map(|selected| ChoiceToken {
            owner: self.values.owner,
            model_tag: self.values.model_tag,
            step: self.values.last_step,
            selected,
        })
    }

    /// Apply local additive biases to a validated neural step's raw inference.
    /// The caller associates the inference with this model tag and supplies the
    /// exact availability mask used by neural inference, unchanged. The base
    /// choice is checked against the supplied scores and mask. For both base
    /// and adjusted scores, lowest available index wins ties.
    ///
    /// This call never mutates the base inference or the recurrent model. No
    /// new proposal is accepted until the previous one settles or is discarded.
    pub fn begin_step(
        &mut self,
        model_tag: u64,
        neural_step: u64,
        base: &Inference<O>,
        available: &[bool; O],
    ) -> Result<PolicyDecision<O>, LearningError> {
        if model_tag != self.values.model_tag {
            return Err(LearningError::WrongModel);
        }
        if self.values.pending_output.is_some() {
            return Err(LearningError::UnresolvedChoice);
        }
        let expected = self.values.last_step.checked_add(1).ok_or(LearningError::StepExhausted)?;
        if neural_step != expected {
            return Err(LearningError::OutOfOrderStep);
        }
        let base_selected = argmax(&base.scores, available).ok_or(LearningError::NoAvailableOutput)?;
        if base_selected != base.selected {
            return Err(LearningError::InvalidBaseInference);
        }
        let mut adjusted_scores = base.scores;
        for (score, &bias) in adjusted_scores.iter_mut().zip(&self.values.output_bias) {
            *score = score.checked_add(i32::from(bias)).ok_or(LearningError::ScoreOverflow)?;
        }
        let selected = argmax(&adjusted_scores, available).expect("availability was checked");
        let token = ChoiceToken { owner: self.values.owner, model_tag, step: neural_step, selected };
        self.values.last_step = neural_step;
        self.values.pending_output = Some(selected);
        Ok(PolicyDecision { base: *base, adjusted_scores, token })
    }

    /// Acknowledge an exact previously selected output with a clamped local
    /// additive update. The reward itself must already be within bounds.
    /// A reward of zero commits the outcome without changing a bias.
    pub fn settle(&mut self, token: ChoiceToken, reward: i16) -> Result<Reinforcement, LearningError> {
        self.check_token(token)?;
        if !(-MAX_REWARD_ABS..=MAX_REWARD_ABS).contains(&reward) {
            return Err(LearningError::InvalidReward);
        }
        let before = self.values.output_bias[token.selected];
        let limit = i32::from(self.values.limits.bias_abs_max);
        let delta = i32::from(reward) * i32::from(self.values.limits.gain);
        let after = (i32::from(before) + delta).clamp(-limit, limit) as i16;
        self.values.output_bias[token.selected] = after;
        self.values.pending_output = None;
        Ok(Reinforcement { selected: token.selected, reward, before, after })
    }

    /// Close the exact receipt without learning when the host cannot execute
    /// the proposal. The neural decision step remains consumed.
    pub fn discard(&mut self, token: ChoiceToken) -> Result<(), LearningError> {
        self.check_token(token)?;
        self.values.pending_output = None;
        Ok(())
    }

    fn check_token(&self, token: ChoiceToken) -> Result<(), LearningError> {
        let expected = self.pending().ok_or(LearningError::NoPendingChoice)?;
        if expected != token {
            return Err(LearningError::WrongOutcome);
        }
        Ok(())
    }
}

fn argmax<const O: usize>(scores: &[i32; O], available: &[bool; O]) -> Option<usize> {
    let mut best = None;
    for i in 0..O {
        if available[i] && best.map_or(true, |j: usize| scores[i] > scores[j]) {
            best = Some(i);
        }
    }
    best
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::noosphere_neural::{Parameters, RecurrentModel};

    const TAG: u64 = 91;
    const GO: [bool; 3] = [true; 3];
    const TRAIN: [bool; 3] = [true, false, false];
    const LIMITED: LearningLimits = LearningLimits { gain: 3, bias_abs_max: 96 };

    fn model() -> RecurrentModel<1, 1, 3> {
        RecurrentModel::new(TAG, Parameters {
            input: [[128]],
            recurrent: [[96]],
            hidden_bias: [0],
            output: [[64], [0], [0]],
            output_bias: [6, 4, -3],
        }).unwrap()
    }

    #[test]
    fn different_experiences_change_only_independent_policies() {
        let model = model();
        let mut state = model.zero_state();
        let mut good = PolicyOverlay::new(1, TAG, LIMITED).unwrap();
        let mut bad = PolicyOverlay::new(2, TAG, LIMITED).unwrap();
        let off = LearningLimits { gain: 0, ..LIMITED };
        let mut off_good = PolicyOverlay::new(3, TAG, off).unwrap();
        let mut off_bad = PolicyOverlay::new(4, TAG, off).unwrap();

        for tick in 1..=4 {
            let base = model.advance(&mut state, &[64], &TRAIN).unwrap();
            assert_eq!(base.selected, 0);
            for (p, reward) in [(&mut good, 13), (&mut bad, -13), (&mut off_good, 13), (&mut off_bad, -13)] {
                let proposal = p.begin_step(TAG, tick, &base, &TRAIN).unwrap();
                assert_eq!(proposal.token.selected(), 0);
                p.settle(proposal.token, reward).unwrap();
            }
        }
        let base = model.advance(&mut state, &[64], &GO).unwrap();
        let mut compare = model.restore(state.values()).unwrap();
        assert_eq!(model.preview(&compare, &[64], &GO), model.preview(&state, &[64], &GO));

        let a = good.begin_step(TAG, 5, &base, &GO).unwrap();
        let b = bad.begin_step(TAG, 5, &base, &GO).unwrap();
        let x = off_good.begin_step(TAG, 5, &base, &GO).unwrap();
        let y = off_bad.begin_step(TAG, 5, &base, &GO).unwrap();
        assert_eq!(base.scores, [18, 4, -3]);
        assert_eq!(a.adjusted_scores, [114, 4, -3]);
        assert_eq!(b.adjusted_scores, [-78, 4, -3]);
        assert_eq!((a.token.selected(), b.token.selected()), (0, 1));
        assert_eq!(x.adjusted_scores, base.scores);
        assert_eq!(x.adjusted_scores, y.adjusted_scores);
        assert_eq!((x.token.selected(), y.token.selected()), (0, 0));
        assert_eq!(good.values().output_bias, [96, 0, 0]);
        assert_eq!(bad.values().output_bias, [-96, 0, 0]);
        assert_eq!(model.advance(&mut state, &[64], &GO), model.advance(&mut compare, &[64], &GO));
    }

    #[test]
    fn wrong_outcome_order_identity_and_action_are_atomic() {
        let model = model();
        let mut p = PolicyOverlay::new(20, TAG, LIMITED).unwrap();
        let base = model.preview(&model.zero_state(), &[0], &GO).unwrap();
        let initial = p.values();
        assert_eq!(p.begin_step(TAG, 2, &base, &GO), Err(LearningError::OutOfOrderStep));
        assert_eq!(p.begin_step(TAG + 1, 1, &base, &GO), Err(LearningError::WrongModel));
        assert_eq!(p.begin_step(TAG, 1, &base, &[false; 3]), Err(LearningError::NoAvailableOutput));
        assert_eq!(p.begin_step(TAG, 1, &Inference { selected: 99, ..base }, &GO), Err(LearningError::InvalidBaseInference));
        assert_eq!(p.values(), initial);

        let token = p.begin_step(TAG, 1, &base, &GO).unwrap().token;
        let pending = p.values();
        assert_eq!(p.begin_step(TAG, 2, &base, &GO), Err(LearningError::UnresolvedChoice));
        for wrong in [
            ChoiceToken { owner: 21, ..token },
            ChoiceToken { model_tag: TAG + 1, ..token },
            ChoiceToken { step: 2, ..token },
            ChoiceToken { selected: 1, ..token },
        ] {
            assert_eq!(p.settle(wrong, 1), Err(LearningError::WrongOutcome));
            assert_eq!(p.discard(wrong), Err(LearningError::WrongOutcome));
            assert_eq!(p.values(), pending);
        }
        assert_eq!(p.settle(token, MAX_REWARD_ABS + 1), Err(LearningError::InvalidReward));
        assert_eq!(p.values(), pending);
        assert_eq!(p.settle(token, 0).unwrap().after, 0);
        assert_eq!(p.settle(token, 1), Err(LearningError::NoPendingChoice));
        let later = p.begin_step(TAG, 2, &base, &GO).unwrap().token;
        assert_eq!(p.settle(token, 1), Err(LearningError::WrongOutcome));
        p.discard(later).unwrap();
        assert_eq!(p.values().output_bias, [0; 3]);
    }

    #[test]
    fn restore_pending_and_replay_both_state_tracks_exactly() {
        let model = model();
        let mut state = model.zero_state();
        let mut p = PolicyOverlay::new(9, TAG, LIMITED).unwrap();
        let initial = model.advance(&mut state, &[54], &GO).unwrap();
        let outstanding = p.begin_step(TAG, 1, &initial, &GO).unwrap().token;
        let mut restored = PolicyOverlay::restore(p.values()).unwrap();
        let mut restored_state = model.restore(state.values()).unwrap();
        assert_eq!(restored.pending(), Some(outstanding));
        assert_eq!(p.settle(outstanding, -11), restored.settle(outstanding, -11));

        for tick in 2..=257 {
            let observation = [((tick * 19) % 512) as i16 - 256];
            let legal = [tick % 3 != 0, true, tick % 5 != 0];
            let lhs = model.advance(&mut state, &observation, &legal).unwrap();
            let rhs = model.advance(&mut restored_state, &observation, &legal).unwrap();
            assert_eq!(lhs, rhs);
            let ld = p.begin_step(TAG, tick, &lhs, &legal).unwrap();
            let rd = restored.begin_step(TAG, tick, &rhs, &legal).unwrap();
            assert_eq!(ld, rd);
            let r = (tick % 65) as i16 - 32;
            assert_eq!(p.settle(ld.token, r), restored.settle(rd.token, r));
            assert_eq!(p.values(), restored.values());
            assert_eq!(state.values(), restored_state.values());
        }
    }

    #[test]
    fn guardrails_reject_malformed_state_and_overflow_without_mutation() {
        let p = PolicyOverlay::<3>::new(9, TAG, LIMITED).unwrap().values();
        assert_eq!(PolicyOverlay::<0>::new(9, TAG, LIMITED), Err(LearningError::InvalidOutputCount));
        assert_eq!(PolicyOverlay::restore(PolicyValues { owner: 0, ..p }), Err(LearningError::InvalidIdentity));
        assert_eq!(PolicyOverlay::restore(PolicyValues { limits: LearningLimits { gain: 33, ..LIMITED }, ..p }), Err(LearningError::InvalidLimits));
        assert_eq!(PolicyOverlay::restore(PolicyValues { pending_output: Some(0), ..p }), Err(LearningError::InvalidState));
        assert_eq!(PolicyOverlay::restore(PolicyValues { last_step: 1, pending_output: Some(3), ..p }), Err(LearningError::InvalidState));
        assert_eq!(PolicyOverlay::restore(PolicyValues { last_step: 1, output_bias: [97, 0, 0], ..p }), Err(LearningError::InvalidState));
        let base = Inference { scores: [i32::MAX, 1, 0], selected: 0 };
        let mut near = PolicyOverlay::restore(PolicyValues { last_step: 2, output_bias: [1, 0, 0], ..p }).unwrap();
        let before = near.values();
        assert_eq!(near.begin_step(TAG, 3, &base, &GO), Err(LearningError::ScoreOverflow));
        assert_eq!(near.values(), before);
        let mut end = PolicyOverlay::restore(PolicyValues { last_step: u64::MAX, ..p }).unwrap();
        assert_eq!(end.begin_step(TAG, u64::MAX, &base, &GO), Err(LearningError::StepExhausted));
        assert_eq!(end.values().last_step, u64::MAX);
    }
}
