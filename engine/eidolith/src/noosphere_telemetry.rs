// SPDX-License-Identifier: Apache-2.0
//! Bounded, single-owner decision observations. This does not sample clocks,
//! own gameplay state, or infer reasons. Renderer measurements stay in SENTINEL.

#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd)]
pub struct Lineage {
    /// New owning campaign or restored session (not observer selection).
    pub owner: u64,
    /// World generation within the owner (not renderer surface generation).
    pub world_generation: u64,
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum ObservationError { StaleLineage, InvalidLineage, OutOfOrder }

/// The authoritative policy owner supplies codes and captured evidence. Unknown
/// evidence remains None. Codes are versioned and decoded by that owner.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct DecisionFact {
    pub sequence: u64,
    pub tick: u64,
    pub stable_actor: u64,
    pub action_code: u16,
    pub reason_code: u16,
    pub evidence_i32: Option<i32>,
}

pub struct DecisionObservatory<const N: usize> {
    lineage: Option<Lineage>,
    decisions: [Option<DecisionFact>; N],
    write: usize,
    len: usize,
    watermark: Option<(u64, u64)>,
}
impl<const N: usize> Default for DecisionObservatory<N> { fn default() -> Self { Self::new() } }

impl<const N: usize> DecisionObservatory<N> {
    pub fn new() -> Self {
        assert!(N > 0 && N <= 256, "observation window must hold 1..=256 values");
        Self { lineage: None, decisions: [None; N], write: 0, len: 0, watermark: None }
    }
    pub fn begin(&mut self, key: Lineage) -> Result<(), ObservationError> {
        if key.owner == 0 || key.world_generation == 0 { return Err(ObservationError::InvalidLineage); }
        if self.lineage.is_some_and(|current| key <= current) { return Err(ObservationError::StaleLineage); }
        self.lineage = Some(key);
        self.decisions = [None; N];
        self.write = 0;
        self.len = 0;
        self.watermark = None;
        Ok(())
    }
    fn check(&self, key: Lineage) -> Result<(), ObservationError> {
        if Some(key) == self.lineage { Ok(()) } else { Err(ObservationError::StaleLineage) }
    }
    pub fn record(&mut self, key: Lineage, fact: DecisionFact) -> Result<(), ObservationError> {
        self.check(key)?;
        if fact.sequence == 0 || self.watermark.is_some_and(|(sequence,tick)| {
            fact.sequence <= sequence || fact.tick < tick
        }) {
            return Err(ObservationError::OutOfOrder);
        }
        self.decisions[self.write] = Some(fact);
        self.write = (self.write + 1) % N;
        self.len = (self.len + 1).min(N);
        self.watermark = Some((fact.sequence, fact.tick));
        Ok(())
    }
    /// Zero is latest; absent or overwritten returns None, never fabricated.
    pub fn newest(&self, key: Lineage, age: usize) -> Result<Option<DecisionFact>, ObservationError> {
        self.check(key)?;
        Ok(if age < self.len { self.decisions[(self.write + N - 1 - age) % N] } else { None })
    }
    /// Bounded newest-first scan; ignores actors no longer in the observed window.
    pub fn latest_for(&self, key: Lineage, actor: u64) -> Result<Option<DecisionFact>, ObservationError> {
        self.check(key)?;
        Ok((0..self.len).filter_map(|age| self.decisions[(self.write + N - 1 - age) % N])
            .find(|fact| fact.stable_actor == actor))
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    const A: Lineage = Lineage { owner: 1, world_generation: 2 };
    const B: Lineage = Lineage { owner: 1, world_generation: 3 };
    fn fact(sequence: u64, tick: u64, stable_actor: u64, evidence_i32: Option<i32>) -> DecisionFact {
        DecisionFact { sequence, tick, stable_actor, action_code: 9, reason_code: 4, evidence_i32 }
    }
    #[test]
    fn facts_exact_and_unobserved_evidence_is_not_guessed() {
        let mut obs = DecisionObservatory::<2>::new();
        obs.begin(A).unwrap();
        assert_eq!(obs.newest(A,0),Ok(None));
        obs.record(A,fact(1,7,50,None)).unwrap();
        obs.record(A,fact(2,7,51,Some(0))).unwrap();
        assert_eq!(obs.latest_for(A,50),Ok(Some(fact(1,7,50,None))));
        assert_eq!(obs.latest_for(A,51),Ok(Some(fact(2,7,51,Some(0)))));
        assert_eq!(obs.latest_for(A,100),Ok(None));
    }
    #[test]
    fn bounded_wrap_retains_newest_first() {
        let mut obs = DecisionObservatory::<2>::new();
        obs.begin(A).unwrap();
        for i in 1..=3 { obs.record(A,fact(i,i,i,None)).unwrap(); }
        assert_eq!(obs.newest(A,0),Ok(Some(fact(3,3,3,None))));
        assert_eq!(obs.newest(A,1),Ok(Some(fact(2,2,2,None))));
        assert_eq!(obs.newest(A,2),Ok(None));
        assert_eq!(obs.latest_for(A,1),Ok(None));
    }
    #[test]
    fn accepts_same_tick_ordered_facts_not_replay_or_rewind() {
        let mut obs = DecisionObservatory::<1>::new();
        obs.begin(A).unwrap();
        assert_eq!(obs.record(A,fact(0,7,50,None)),Err(ObservationError::OutOfOrder));
        obs.record(A,fact(1,7,50,None)).unwrap();
        assert_eq!(obs.record(A,fact(1,7,50,None)),Err(ObservationError::OutOfOrder));
        assert_eq!(obs.record(A,fact(2,6,50,None)),Err(ObservationError::OutOfOrder));
        obs.record(A,fact(2,7,51,Some(-2))).unwrap();
        assert_eq!(obs.newest(A,0),Ok(Some(fact(2,7,51,Some(-2)))));
    }
    #[test]
    fn swapping_world_lineage_clears_records_and_rejects_stale_reads_writes() {
        let mut obs = DecisionObservatory::<2>::new();
        assert_eq!(obs.begin(Lineage{owner:0,world_generation:1}),Err(ObservationError::InvalidLineage));
        obs.begin(A).unwrap();
        obs.record(A,fact(1,7,50,None)).unwrap();
        obs.begin(B).unwrap();
        assert_eq!(obs.begin(A),Err(ObservationError::StaleLineage));
        assert_eq!(obs.record(A,fact(2,7,50,None)),Err(ObservationError::StaleLineage));
        assert_eq!(obs.latest_for(A,50),Err(ObservationError::StaleLineage));
        assert_eq!(obs.newest(B,0),Ok(None));
        obs.record(B,fact(1,0,50,None)).unwrap();
        assert_eq!(obs.newest(B,0),Ok(Some(fact(1,0,50,None))));
    }
}
