//! Opt-in, fixed-tick population decision scheduler.
//!
//! This is a scheduling primitive, not AI, movement, physics, or a clock.
//! It consumes the simulation's integer tick; never feed it visible frame
//! numbers or wall-clock time. Tier membership must be simulation-authoritative
//! for gameplay decisions to replay deterministically. The camera may drive
//! cosmetic work only. No population-wide scan or allocation occurs per tick.

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(u8)]
pub enum AgentTier {
    Near = 0,
    Mid = 1,
    Far = 2,
    Background = 3,
}

const TIERS: [AgentTier; 4] = [AgentTier::Near, AgentTier::Mid, AgentTier::Far, AgentTier::Background];

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct AgentMembership {
    /// Stable game-owned identity, not a storage offset or pointer.
    pub id: u64,
    pub tier: AgentTier,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct TierBudget {
    /// Nonzero integral simulation cadence. A tier is due when tick % interval == phase.
    pub interval: u32,
    pub phase: u32,
    /// Zero deliberately disables decision work for this tier.
    pub max_decisions: u32,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum PopulationScheduleError {
    InvalidPolicy,
    RosterOutOfOrder,
    PopulationLimit,
    AllocationFailed,
    WrongTick { expected: u64, supplied: u64 },
    TickExhausted,
    OutputTooSmall { needed: usize },
}

/// Runtime work owned by the caller. No elapsed-delta catch-up is implied.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct DecisionStep {
    pub agent: AgentMembership,
    pub tick: u64,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct DecisionReport {
    pub scheduled_slots: [usize; 4],
    /// Number of eligible members left unselected *on this eligible tick*.
    /// Telemetry only: work is not queued or replayed as decision debt.
    pub deferred_members: [usize; 4],
}

impl DecisionReport {
    pub fn len(self) -> usize {
        self.scheduled_slots.iter().sum()
    }

    pub fn is_empty(self) -> bool {
        self.len() == 0
    }
}

/// Keep this between ticks, and across an authoritative save if required.
/// Resume with the same roster and policy to preserve an exact replay.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct ScheduleCursor {
    pub next_tick: u64,
    pub next_agent_by_tier: [Option<u64>; 4],
}

#[derive(Debug)]
pub struct PopulationScheduler {
    policy: [TierBudget; 4],
    members: [Vec<u64>; 4],
    cursor: [usize; 4],
    next_tick: u64,
    population_limit: usize,
}

impl PopulationScheduler {
    /// Construct/rebuild outside the fixed-tick hot loop. The input must be
    /// strictly sorted by globally unique stable identity, independent of tier.
    pub fn new(
        policy: [TierBudget; 4],
        population_limit: usize,
        first_tick: u64,
        roster: &[AgentMembership],
    ) -> Result<Self, PopulationScheduleError> {
        if policy.iter().any(|p| p.interval == 0 || p.phase >= p.interval) {
            return Err(PopulationScheduleError::InvalidPolicy);
        }
        if roster.len() > population_limit {
            return Err(PopulationScheduleError::PopulationLimit);
        }
        if roster.windows(2).any(|pair| pair[0].id >= pair[1].id) {
            return Err(PopulationScheduleError::RosterOutOfOrder);
        }
        let mut counts = [0; 4];
        for item in roster {
            counts[item.tier as usize] += 1;
        }
        let mut members: [Vec<u64>; 4] = [Vec::new(), Vec::new(), Vec::new(), Vec::new()];
        for (tier, count) in members.iter_mut().zip(counts) {
            tier.try_reserve_exact(count).map_err(|_| PopulationScheduleError::AllocationFailed)?;
        }
        for item in roster {
            members[item.tier as usize].push(item.id);
        }
        Ok(Self { policy, members, cursor: [0; 4], next_tick: first_tick, population_limit })
    }

    pub fn cursor_state(&self) -> ScheduleCursor {
        ScheduleCursor {
            next_tick: self.next_tick,
            next_agent_by_tier: std::array::from_fn(|i| self.members[i].get(self.cursor[i]).copied()),
        }
    }

    /// Rebuild a new roster at the next tick boundary, preserving the next
    /// stable-ID turn if still present. The current scheduler is unchanged on
    /// error. Memory is O(population); callers choose rebuild frequency.
    pub fn replace_roster(&mut self, roster: &[AgentMembership]) -> Result<(), PopulationScheduleError> {
        let state = self.cursor_state();
        let replacement = Self::from_cursor(self.policy,self.population_limit,state,roster)?;
        *self = replacement;
        Ok(())
    }

    /// Resume a previously snapshotted turn. When a member disappeared, its
    /// successor in sorted order becomes next, wrapping when necessary.
    pub fn from_cursor(
        policy: [TierBudget; 4],
        population_limit: usize,
        state: ScheduleCursor,
        roster: &[AgentMembership],
    ) -> Result<Self, PopulationScheduleError> {
        let mut s=Self::new(policy,population_limit,state.next_tick,roster)?;
        for (i, maybe) in state.next_agent_by_tier.into_iter().enumerate() {
            if let Some(id)=maybe {
                let at=s.members[i].partition_point(|&item| item<id);
                if at<s.members[i].len() { s.cursor[i]=at; }
            }
        }
        Ok(s)
    }

    /// Maximum number of steps this roster could emit even if every tier is
    /// due on the same tick. Caller may preallocate and retain this buffer.
    pub fn max_output_slots(&self) -> usize {
        (0..4).map(|i|self.members[i].len().min(self.policy[i].max_decisions as usize)).sum()
    }

    /// Consume exactly one sequential simulation tick. Emits canonical tier
    /// order and each tier's round-robin steps, into caller-owned storage.
    /// Any error leaves scheduler state and the output untouched.
    pub fn schedule(
        &mut self,
        tick: u64,
        out: &mut [DecisionStep],
    ) -> Result<DecisionReport, PopulationScheduleError> {
        if tick != self.next_tick {
            return Err(PopulationScheduleError::WrongTick { expected: self.next_tick, supplied: tick });
        }
        let next_tick=tick.checked_add(1).ok_or(PopulationScheduleError::TickExhausted)?;
        let mut report=DecisionReport {scheduled_slots:[0;4],deferred_members:[0;4]};
        for i in 0..4 {
            let p=self.policy[i];
            if p.max_decisions!=0 && tick % u64::from(p.interval)==u64::from(p.phase) {
                let population=self.members[i].len();
                let count=population.min(p.max_decisions as usize);
                report.scheduled_slots[i]=count;
                report.deferred_members[i]=population-count;
            }
        }
        let needed=report.len();
        if out.len()<needed { return Err(PopulationScheduleError::OutputTooSmall{needed}); }
        let mut n=0;
        for (i,tier) in TIERS.into_iter().enumerate() {
            for _ in 0..report.scheduled_slots[i] {
                let at=self.cursor[i];
                out[n]=DecisionStep{agent:AgentMembership{id:self.members[i][at],tier},tick};
                n+=1;
                self.cursor[i]=if at+1==self.members[i].len(){0}else{at+1};
            }
        }
        self.next_tick=next_tick;
        Ok(report)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const POLICY: [TierBudget;4]=[
        TierBudget{interval:1,phase:0,max_decisions:3},
        TierBudget{interval:4,phase:1,max_decisions:2},
        TierBudget{interval:16,phase:5,max_decisions:2},
        TierBudget{interval:60,phase:9,max_decisions:0},
    ];
    const EMPTY:DecisionStep=DecisionStep{agent:AgentMembership{id:0,tier:AgentTier::Near},tick:0};
    fn roster(n:u64)->Vec<AgentMembership> {
        (0..n).map(|id|AgentMembership{id,tier:TIERS[(id%4) as usize]}).collect()
    }

    #[test]
    fn budgets_cadence_and_fairness_are_deterministic() {
        let items=roster(40);
        let mut schedule=PopulationScheduler::new(POLICY,40,0,&items).unwrap();
        let mut out=[EMPTY;7];
        let mut first_cycle=[None;40];
        for tick in 0..90 {
            let report=schedule.schedule(tick,&mut out).unwrap();
            assert_eq!(report.scheduled_slots,[3,if tick%4==1{2}else{0},if tick%16==5{2}else{0},0]);
            assert_eq!(report.deferred_members[0],7);
            for step in &out[..report.len()] {
                assert_eq!(step.tick,tick);
                first_cycle[step.agent.id as usize].get_or_insert(tick);
            }
        }
        for (id,seen) in first_cycle.into_iter().enumerate() {
            match id%4 {
                0=>assert!(seen.unwrap()<=3),
                1=>assert!(seen.unwrap()<=17),
                2=>assert!(seen.unwrap()<=69),
                _=>assert!(seen.is_none()),
            }
        }
    }

    #[test]
    fn wrong_tick_or_small_buffer_cannot_consume_state_or_emit() {
        let items=roster(40);
        let mut s=PopulationScheduler::new(POLICY,40,0,&items).unwrap();
        let initial=s.cursor_state();
        let mut out=[EMPTY;2];
        assert_eq!(s.schedule(1,&mut out),Err(PopulationScheduleError::WrongTick{expected:0,supplied:1}));
        assert_eq!(s.schedule(0,&mut out),Err(PopulationScheduleError::OutputTooSmall{needed:3}));
        assert_eq!(s.cursor_state(),initial);
        assert_eq!(out,[EMPTY;2]);
        let mut terminal=PopulationScheduler::new(POLICY,40,u64::MAX,&items).unwrap();
        assert_eq!(terminal.schedule(u64::MAX,&mut out),Err(PopulationScheduleError::TickExhausted));
        assert_eq!(terminal.cursor_state().next_tick,u64::MAX);
    }

    #[test]
    fn reclassify_or_restore_preserves_next_turn() {
        let items=roster(40);
        let mut s=PopulationScheduler::new(POLICY,50,0,&items).unwrap();
        let mut a=[EMPTY;7];
        for t in 0..9 { s.schedule(t,&mut a).unwrap(); }
        let snap=s.cursor_state();
        let mut restored=PopulationScheduler::from_cursor(POLICY,50,snap,&items).unwrap();
        assert_eq!(snap,restored.cursor_state());
        let mut b=[EMPTY;7];
        for t in 9..96 {
            let x=s.schedule(t,&mut a).unwrap();
            let y=restored.schedule(t,&mut b).unwrap();
            assert_eq!(x,y);
            assert_eq!(a[..x.len()],b[..y.len()]);
        }
        let next=s.cursor_state().next_agent_by_tier[0].unwrap();
        let mut removed=items.clone();
        removed.retain(|x|x.id!=next);
        let successor=removed.iter().filter(|a|a.tier==AgentTier::Near).find(|a|a.id>next)
            .unwrap_or_else(||removed.iter().find(|a|a.tier==AgentTier::Near).unwrap()).id;
        s.replace_roster(&removed).unwrap();
        assert_eq!(s.cursor_state().next_agent_by_tier[0],Some(successor));
    }

    #[test]
    fn batched_reclassification_moves_identity_out_of_the_old_tier() {
        let mut items = roster(16);
        let simultaneous = [TierBudget { interval: 1, phase: 0, max_decisions: 4 }; 4];
        let mut scheduler = PopulationScheduler::new(simultaneous, 16, 0, &items).unwrap();
        items[2].tier = AgentTier::Near;
        scheduler.replace_roster(&items).unwrap();
        let mut out = [EMPTY; 16];
        let report = scheduler.schedule(0, &mut out).unwrap();
        assert_eq!(report.scheduled_slots, [4, 4, 3, 4]);
        assert_eq!(report.deferred_members, [1, 0, 0, 0]);
        let moved: Vec<_> = out[..report.len()].iter().filter(|step| step.agent.id == 2).collect();
        assert_eq!(moved.len(), 1);
        assert_eq!(moved[0].agent.tier, AgentTier::Near);
    }

    #[test]
    fn no_unbounded_catchup_even_with_100k_agents() {
        let items=roster(100_000);
        let mut schedule=PopulationScheduler::new(POLICY,100_000,0,&items).unwrap();
        let cap=schedule.max_output_slots();
        assert_eq!(cap,7);
        let mut out=[EMPTY;7];
        for tick in 0..1000 {
            let r=schedule.schedule(tick,&mut out).unwrap();
            assert!(r.len()<=cap);
            assert_eq!(r.deferred_members[0],24_997);
        }
    }

    #[test]
    fn reject_noncanonical_roster_and_policy() {
        let mut items=roster(4);
        items[1].id=items[0].id;
        assert_eq!(PopulationScheduler::new(POLICY,4,0,&items).unwrap_err(),PopulationScheduleError::RosterOutOfOrder);
        assert_eq!(PopulationScheduler::new(POLICY,3,0,&items).unwrap_err(),PopulationScheduleError::PopulationLimit);
        let mut bad=POLICY;
        bad[2].phase=bad[2].interval;
        assert_eq!(PopulationScheduler::new(bad,4,0,&[]).unwrap_err(),PopulationScheduleError::InvalidPolicy);
    }
}
