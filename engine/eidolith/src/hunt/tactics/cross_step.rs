// SPDX-License-Identifier: Apache-2.0
//! A hunt remembers how one successful exit led to the next. One owner,
//! two directed transitions. No store until the first change of side.
use super::Boss;
use crate::mnemosyne::{MemoryBudgetConfig, MemoryStore};

#[derive(Clone, Debug, Default)]
pub(super) struct Crossings(Option<Box<MemoryStore>>);

fn side(lane: i32) -> u16 {
    if lane < 0 {
        1
    } else {
        2
    }
}

impl Crossings {
    pub(super) fn learn(&mut self, boss: Boss, cycle: i32, from: i32, to: i32) {
        let memory = self.0.get_or_insert_with(|| {
            Box::new(MemoryStore::new(MemoryBudgetConfig {
                working_cap: 0,
                spatial_cap: 0,
                associative_cap: 2,
                episodic_cap: 0,
                social_cap: 0,
                skill_cap: 0,
                max_agents: 1,
            }))
        });
        if memory
            .reinforce_association(boss as u64 + 1, side(from), side(to), 1., cycle as u64)
            .is_err()
        {
            self.0 = None;
        }
    }

    pub(super) fn next(&self, boss: Boss, lane: i32) -> Option<i32> {
        // After L -> R we have no evidence about R. After R -> L we can
        // recall what worked from L. An interrupted chain drops both links.
        let owner = boss as u64 + 1;
        let memory = self.0.as_ref()?.read_owned(owner, owner).ok()?;
        let link = memory
            .associative
            .iter()
            .find(|r| r.stimulus_id == side(lane))?;
        Some(if link.action_id == 1 { -1 } else { 1 })
    }
}
