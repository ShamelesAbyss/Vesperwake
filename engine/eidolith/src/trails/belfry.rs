// SPDX-License-Identifier: Apache-2.0
//! A wind belfry can look up to a second ruin on a real Aetherstone ledge.
//! Both sockets are ordinary player tile edits. A gust still uses the
//! collision sweeps in step_tick, never a relocation or a second clock.
use super::*;
use crate::worldforge::watershed::COSMO_RIVER;

// TRL1 kind 1 only. Other kinds use the same words for bathymetry.
const LOWER: i32 = 0x534b01;
const PAIRED: i32 = 0x534b02;
const HIGH: i32 = 0x534b03;

impl VesperWorld {
    // No planning during generation or for distant travellers. Cache both
    // hits and misses. Use the original geology only, independent of edits.
    pub(crate) fn sky_landing(&self, p: &Plan, here: i32, foot: i32) -> Option<Ruin> {
        let ridge = p.0[0]?;
        if self.terrain_version() < COSMO_RIVER
            || here.abs_diff(ridge.x) > 12
            || here.abs_diff(ridge.x) > 3 && foot > ridge.y - 8
        {
            return None;
        }
        *self.sky_belfry.get_or_init(|| self.find_landing(ridge))
    }

    fn find_landing(&self, ridge: Ruin) -> Option<Ruin> {
        let plan = self.world_plan()?;
        let boundary = plan.height / 4 - plan.y_offset;
        let bottom = (boundary - 1).min(ridge.y - 16);
        let top = (bottom - 85).max(25 - plan.y_offset);
        let dry = |x, y| {
            self.continental_cell(x, y)
                .is_some_and(|c| c.matter == Matter::Air)
        };
        let stone = |x, y| {
            self.continental_cell(x, y)
                .is_some_and(|c| c.matter == Matter::Aetherstone)
        };
        // Only the upper domain can put solid rock above this dry ridge.
        // Stop at the first obstruction. Never look past 86 candidate rows.
        let mut checked = boundary;
        for y in (top..=bottom).rev() {
            while checked > y - 14 {
                checked -= 1;
                if !dry(ridge.x, checked) {
                    return None;
                }
            }
            for dx in [2, -2, 3, -3, 4, -4, 5, -5, 6, -6] {
                let x = ridge.x + dx;
                if !stone(x, y) || !stone(x - 1, y) || !stone(x + 1, y) {
                    continue;
                }
                // Two intact piers, room to steer over the lip and eight
                // clear rows above the landing for the arch and its bell.
                if !(x - 1..=x + 1).all(|a| (1..=8).all(|b| dry(a, y - b)))
                    || !(x.min(ridge.x)..=x.max(ridge.x)).all(|a| (3..=14).all(|b| dry(a, y - b)))
                {
                    continue;
                }
                return Some(Ruin {
                    kind: 1,
                    x,
                    y,
                    seat: y - 1,
                    detail: ridge.y - y,
                });
            }
        }
        None
    }

    // Only the Unified Atlas has a series of engineered sky shelves. The
    // original paid pier can be one column off the first shelf's centre.
    // Never move that socket or reconstruct the arrangement from the seed.
    pub(super) fn sky_route(
        &self,
        first: Ruin,
        here: i32,
        foot: i32,
    ) -> Option<(Ruin, i32, i32, i32)> {
        if self.roots.discoveries & (1 << 6) == 0 {
            return None;
        }
        let plan = self.world_plan()?;
        let atlas = plan.watershed.as_ref()?.atlas.as_ref()?;
        let shelf = atlas.wind_shelves();
        let offset = plan.y_offset;
        let (x, y) = (atlas.bell.0, atlas.bell.1 - offset);
        let braced = |a, b| {
            matches!(
                self.edits.get(&(a - 1, b - 1)).copied(),
                Some(TILE_MOSS | TILE_EARTH | TILE_STONE)
            )
        };
        if first.y != shelf[0].1 - offset
            || first.x.abs_diff(shelf[0].0) > 1
            || !braced(x, y)
            || !braced(first.x, first.y)
            || self.tile(x, y) == 0
            || self.tile(x - 1, y) == 0
            || !(-1..=1).all(|dx| self.tile(first.x + dx, first.y) == TILE_STONE)
        {
            return None;
        }
        // Display the next ring on approach. An airborne catch is valid
        // only in the vertical above a paid ring. Keep the original ascent
        // from the first bell when no higher platform is being visited.
        let mut tier = 1;
        for (i, &(a, h)) in shelf.iter().enumerate().skip(1) {
            let b = h - offset;
            if here.abs_diff(a) <= 2 && (-3..=2).contains(&(foot - b)) {
                tier = i + 1;
                break;
            }
            // Keep the originating ring in view during the lateral crossing.
            // A turn changes neither the target nor the steering instruction.
            // The action itself still requires the exact vertical in TRL1.
            if i < 4 && foot < b && foot >= shelf[i + 1].1 - offset - 14 && braced(a, b) {
                tier = i + 1;
            }
        }
        let current = if tier == 1 {
            first
        } else {
            let (a, h) = shelf[tier - 1];
            let b = h - offset;
            Ruin {
                kind: 1,
                x: a,
                y: b,
                seat: b - 1,
                detail: y - b,
            }
        };
        let (tx, ty) = shelf[tier.min(4)];
        Some((current, tier as i32, tx, ty - offset))
    }

    pub(super) fn publish_belfry(&self, f: &mut [i32; 28], high: bool, landing: Option<Ruin>) {
        if self.terrain_version() < COSMO_RIVER {
            return;
        }
        let Some(plan) = self.world_plan() else {
            return;
        };
        let Some(sky) = landing else {
            f[20] = LOWER;
            f[23] = 50;
            return;
        };
        f[20] = if high { HIGH } else { PAIRED };
        f[21] = sky.x;
        f[22] = if high { 8 - plan.y_offset } else { sky.y };
        Self::aim_gust(f);
    }

    pub(super) fn aim_gust(f: &mut [i32; 28]) {
        let distance = f[4] + f[9] - f[22];
        // A final gust ends ten rows above a shelf, enough time to
        // steer six columns as gravity takes over. Tall worlds have
        // intermediate catches on the same vertical, paid column.
        f[23] = if distance > 66 {
            180
        } else {
            ((distance + 10) * 10 + 2).div_euclid(3).clamp(1, 255)
        };
    }
}

pub(super) fn relay(f: &[i32; 28]) -> bool {
    matches!(f[20], PAIRED | HIGH) && f[9] < -2 && f[4] + f[9] > f[22] + 10
}

pub(super) fn ride(f: &[i32; 28]) -> u8 {
    if matches!(f[20], LOWER | PAIRED | HIGH) {
        f[23] as u8
    } else {
        17
    }
}
