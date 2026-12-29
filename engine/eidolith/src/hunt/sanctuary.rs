// SPDX-License-Identifier: Apache-2.0
//! C4 only. The ward is an actual placed lamp. The idle WLD1 effect word
//! describes the local seam and never adds another save journal or clock.
use super::*;
use crate::worldforge::watershed::COSMO_RIVER;

const SEAM: i32 = 0x4257_0000;
const OPEN: i32 = 5;

pub(super) fn dawnwell(p: &[i32; 28]) -> bool {
    p[19] >> 16 == SEAM >> 16 && p[25] <= 60 && matches!(p[15], 4 | 7)
}

impl VesperWorld {
    // Same exposure as field_shelter: a wall can cut the path to the lamp.
    pub(super) fn resonator_offset(&self, x: i32, y: i32) -> Option<i32> {
        [-1, 1].into_iter().find_map(|side| {
            if self.is_placed_lumen(x + side, y - 1) {
                Some(side)
            } else if self.tile(x + side, y - 1) == TILE_AIR
                && self.is_placed_lumen(x + 2 * side, y - 1)
            {
                Some(2 * side)
            } else {
                None
            }
        })
    }

    // Root the sanctuary in terrain the player can take apart. Light can
    // cross one open square but not a wall. A natural glow is never a post.
    fn second_post(&self, x: i32, y: i32) -> bool {
        // resonator_offset always chooses the west side first.
        self.is_placed_lumen(x + 1, y - 1)
            || (self.tile(x + 1, y - 1) == TILE_AIR && self.is_placed_lumen(x + 2, y - 1))
    }

    pub(super) fn publish_seam(&self, x: i32, y: i32, p: &mut [i32; 28]) {
        if self.terrain_version() < COSMO_RIVER
            || !matches!(p[24], 1..=3)
            || !self.is_grounded()
            || p[20] < 0
        {
            return;
        }
        let lamp = match p[11] {
            7 | 8 => None,
            0 if self.wild.tools & 1 == 0 && self.seam(x, y) => None,
            0 if self.lamp_count > 0 && self.seam_band(x, y) => {
                let Some(dx) = self.resonator_offset(x, y) else {
                    return;
                };
                Some(dx)
            }
            _ => return,
        };
        let Some(cell) = self.continental_cell(x, y) else {
            return;
        };
        let Some((kind, contested)) = self.local_blight(x, y) else {
            return;
        };
        // Only adjacent exposed faces in the same continuous row. Stop at
        // a cut, obstruction, boundary of the band, or edge of this light.
        let mut bed = 1 << 2;
        for sign in [-1, 1] {
            for i in 1..=2 {
                let d = sign * i;
                if self.tile(x + d, y - 1) != TILE_AIR
                    || !self
                        .local_blight(x + d, y)
                        .is_some_and(|(face, _)| face == kind)
                    || !match lamp {
                        Some(dx) => (dx - d).abs() <= 2 && self.seam_band(x + d, y),
                        None => self.seam(x + d, y),
                    }
                {
                    break;
                }
                bed |= 1 << (d + 2);
            }
        }
        let relic = if kind == Blight::Nullbloom {
            Boss::HollowChoir
        } else {
            Boss::HoneySaint
        };
        let mature = self.keeps(relic);
        // 0..4 lamp dx+2, 5 exposed. Then habitat, five rooted faces,
        // and the durable local victory. Duel effect packets bypass this.
        p[19] = SEAM
            | lamp.map_or(OPEN, |dx| dx + 2)
            | ((cell.habitat as i32) << 3)
            | (bed << 8)
            | (i32::from(mature) << 13)
            | (i32::from(p[24] == 3 && kind == Blight::GildedRot) << 15);
        if p[24] == 3 && p[25] <= 60 {
            p[15] = if contested { 3 } else { 0 };
        }
        // The exposed west light is chosen first. Two on the same side
        // never make a pair, and the east path must also be clear.
        let paired = lamp.is_some_and(|dx| dx < 0) && self.second_post(x, y);
        let equipped = self.wild.tools & 1 != 0;
        // Idle word 15 has a two-bit local crossing (0 or 3). Preserve
        // Sundering's signed coordinate and never repurpose a duel timer.
        if mature && p[23] >= 6 && p[25] <= 60 && equipped && paired {
            p[15] |= 4;
        }
        // A birthbound seam can be tended with opposed lamps before the
        // first hunt. The Chime still lets a single lamp do the work.
        let garden = paired && self.wild.history.as_ref().is_some_and(History::is_native);
        if (equipped || garden) && lamp.is_some() && p[16] == 0 && matches!(p[26], 0 | 94) {
            // Reserve the corresponding offering even on old slots whose
            // only moss was meant for a return visit to the Honey Saint.
            let (brew, item) = if kind == Blight::Nullbloom {
                (97, TILE_STONE as usize)
            } else {
                (98, TILE_MOSS as usize)
            };
            if self.inventory[item] > ingredients(relic.profile().offering)[item - 1] {
                p[26] = brew;
            } else {
                p[19] |= 1 << 14;
            }
        }
    }

    // wild_use recomputes the full offer and checks the session, position,
    // and terrain epoch before payment. An old tap can never brew twice.
    pub(super) fn brew(&mut self, v: i32, p: &[i32; 28]) -> bool {
        if p[19] >> 16 != SEAM >> 16 || p[19] & 7 == OPEN || p[26] != v {
            return false;
        }
        let item = if v == 97 { TILE_STONE } else { TILE_MOSS };
        self.inventory[item as usize] -= 1;
        let restored = dawnwell(p);
        if v == 98 || restored {
            self.roots.hearth.hp = (self.roots.hearth.hp + 20).min(100);
        }
        // A paired garden adds a brief impact ward. Keep a longer spell
        // intact. The ward and the normal remedy are both temporary.
        let seconds = if restored {
            self.wild.action.ward = self.wild.action.ward.max(480);
            if p[22] & 16 != 0 {
                90
            } else {
                60
            }
        } else if p[19] & (1 << 13) != 0 {
            45
        } else {
            30
        };
        self.wild.remedy = Some((v, self.clock_ticks.saturating_add(seconds * HZ)));
        self.wild.pulse = 48;
        true
    }
}
