// SPDX-License-Identifier: Apache-2.0
//! Understory. Natural pockets below a one-block breach. A lamp on the
//! outside shelf feeds the gills and softens the adjoining stone only.
use crate::vesper_world::{TILE_EARTH, TILE_MOSS};
use super::{CanonicalMaterial, VesperWorld, COSMO_RIVER, TILE_AIR, TILE_LUMEN};

#[cfg(test)]
mod tests;

const UND1: i32 = 0x554e_4431;
const DIP1: i32 = 0x4449_5031;

#[derive(Clone, Copy, PartialEq, Eq)]
#[repr(i32)]
enum Growth {
    Dim = 0,
    Rooted = 1,
    Planted = 2,
    Bloom = 3,
}

impl Growth {
    // Gameplay priority differs from the wire values. The home shelf
    // wins ties, even when both beds have been planted.
    fn priority(self) -> u8 {
        match self {
            Self::Planted => 3,
            Self::Rooted => 2,
            Self::Bloom => 1,
            Self::Dim => 0,
        }
    }
}

struct Pocket {
    dir: i32,
    depth: i32,
    stage: Growth,
    variant: i32,
    opposite: Option<Growth>,
}

impl VesperWorld {
    // Cheap rejection first. An unbroken roof or a built chute never
    // requires the survey of the surrounding walls.
    fn understory(&self, x: i32, floor: i32, both_shelves: bool) -> Option<Pocket> {
        if !self.roots.active
            || self.terrain_version() < COSMO_RIVER
            || self.roots.hearth.hp <= 0
            || self.road.down()
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || self.sky_duel()
        {
            return None;
        }
        let roof = (4..=6)
            .map(|n| floor - n)
            .find(|&y| self.edits.get(&(x, y)) == Some(&TILE_AIR))?;
        // Keep the Echohover lamp alcoves and both Belfry landings clear.
        if roof < self.surface(x) + 8
            || self.virgin_mineral(x, roof) != CanonicalMaterial::Stone
            || !self.echo_rock(x, floor)
            || !self.echo_clear(x, roof)
            || !self.echo_clear(x, roof - 1)
            || !(roof + 1..floor)
                .all(|row| !self.edits.contains_key(&(x, row)) && self.echo_clear(x, row))
            || [-2, -1, 1, 2]
                .into_iter()
                .any(|n| self.edits.contains_key(&(x + n, roof - 1)))
        {
            return None;
        }
        let variant = ((self.seed as u64 ^ (x as u64).rotate_left(1) ^ floor as u64) & 3) as i32;
        let home = if variant & 1 == 0 { -1 } else { 1 };
        let mut best: Option<Pocket> = None;
        for dir in [home, -home] {
            let lamp = x + 2 * dir;
            let lit = self.is_placed_lumen(lamp, floor - 1);
            let seam = x + dir;
            let stage = match (self.edits.get(&(seam, floor)).copied(), lit) {
                (None, true) => Growth::Rooted,
                (None, false) => Growth::Dim,
                (Some(TILE_EARTH), true) => Growth::Planted,
                (Some(TILE_MOSS), false) => Growth::Bloom,
                _ => continue,
            };
            // A cut needs only the winner. Painting and paired cultivation
            // must also validate the opposite shelf against the same walls.
            if !both_shelves && stage == Growth::Dim && best.is_some() {
                continue;
            }
            let planted = matches!(stage, Growth::Planted | Growth::Bloom);
            if self.virgin_mineral(seam, floor) != CanonicalMaterial::Stone
                || ![seam, lamp].into_iter().all(|u| {
                    (if planted && u == seam {
                        self.load_bearing(u, floor) && !self.has_platform(u, floor)
                            && !self.panel(u, floor) && !self.flowing(u, floor)
                            && !self.generated_water(u, floor)
                    } else {
                        self.echo_rock(u, floor)
                    })
                        && self.echo_rock(u, roof)
                        && (roof + 1..floor).all(|row| {
                            if lit && u == lamp && row == floor - 1 {
                                !self.has_platform(u, row)
                                    && !self.panel(u, row)
                                    && !self.flowing(u, row)
                                    && !self.generated_water(u, row)
                                    && self.natural(u, row) == TILE_AIR
                            } else {
                                !self.edits.contains_key(&(u, row)) && self.echo_clear(u, row)
                            }
                        })
                })
            {
                continue;
            }
            if let Some(primary) = &mut best {
                if primary.stage.priority() >= stage.priority() {
                    primary.opposite = Some(stage);
                    continue;
                }
            }
            best = Some(Pocket {
                dir,
                depth: floor - roof - 1,
                stage,
                // Shape belongs to the shelf, independent of lamp priority.
                variant: if dir == home { variant } else { variant ^ 2 },
                opposite: best.map(|old| old.stage),
            });
            if !both_shelves && stage == Growth::Planted {
                break;
            }
        }
        best
    }

    // Camp supplies the grounded column and foot row, never the nearby
    // pocket chosen for display. Reject ordinary terrain with two lookups
    // before asking the cultivation survey to check both living walls.
    pub(crate) fn thimblewick_table(&self, x: i32, floor: i32) -> bool {
        self.edits.get(&(x - 1, floor)) == Some(&TILE_MOSS)
            && self.edits.get(&(x + 1, floor)) == Some(&TILE_MOSS)
            && !self.wading_at_feet()
            && self.understory(x, floor, true).is_some_and(|p| {
                p.stage == Growth::Bloom && p.opposite == Some(Growth::Bloom)
            })
    }

    pub(crate) fn understory_assists(&self, x: i32, y: i32, mat: CanonicalMaterial) -> bool {
        let center = self.x.floor() as i32;
        mat == CanonicalMaterial::Stone
            && self.lamp_count > 0
            && x.abs_diff(center) == 1
            && (self.y + 0.72).round() as i32 == y
            && self.is_grounded()
            && !self.wading_at_feet()
            && self.edits.get(&(center + 2 * (x - center), y - 1)) == Some(&TILE_LUMEN)
            && self
                .understory(center, y, false)
                .is_some_and(|p| p.stage == Growth::Rooted && x == center + p.dir)
    }

    // The initiating edit must be a paid lamp lift from the landing.
    // Check the opposite moss while both beds are intact. It can be laid
    // by hand, but the bed being tended must still be earth under a lamp.
    pub(crate) fn goldroot_bed(&self, x: i32, y: i32) -> Option<(i32, i32, bool)> {
        let center = self.x.floor() as i32;
        let floor = (self.y + 0.72).round() as i32;
        if x.abs_diff(center) != 2 || y != floor - 1
            || !self.is_placed_lumen(x, y) || !self.is_grounded() || self.wading_at_feet()
        {
            return None;
        }
        let dir = (x - center).signum();
        if self.edits.get(&(center + dir, floor)) != Some(&TILE_EARTH) {
            return None;
        }
        let moss = self.edits.get(&(center - dir, floor)) == Some(&TILE_MOSS);
        self.understory(center, floor, moss)
            .filter(|p| p.stage == Growth::Planted && p.dir == dir)
            .map(|p| (center + dir, floor, p.opposite == Some(Growth::Bloom)))
    }

    // A wall can still be in view across a broad tablet display. Candidate
    // columns are a hint only. The same current floor, edits, water and roof
    // checks apply at every distance. No stale resident or new saved state.
    fn distant_shafts(&self, x: i32, y: i32) -> [Option<i32>; 8] {
        const REACH: i32 = 24;
        let mut candidates = [None; 8];
        let mut used = 0;
        let left = self.edits.range((x - REACH, i32::MIN)..=(x - 5, i32::MAX));
        let right = self.edits.range((x + 5, i32::MIN)..=(x + REACH, i32::MAX));
        // Up to 64 edited cells on either side. Store the deepest visible
        // cut and a mask of the edited rows below it. A player-made tunnel
        // is not a chamber. Its cleared columns should not displace one.
        let mut section = [(0_u8, 0_u16); 2 * REACH as usize + 1];
        for (&(col, row), &tile) in left.rev().take(64).chain(right.take(64)) {
            let offset = row - (y - 7);
            if (0..=10).contains(&offset) {
                let (cut, edits) = &mut section[(col - x + REACH) as usize];
                *edits |= 1 << offset;
                if tile == TILE_AIR && offset < 8 {
                    *cut = (*cut).max(offset as u8 + 1);
                }
            }
        }
        let mut remaining = [4, 4];
        for distance in 5..=REACH {
            for (side, dx) in [-distance, distance].into_iter().enumerate() {
                let (cut, edits) = section[(dx + REACH) as usize];
                // A shaft has at least three unedited rows below the roof.
                // At distance, omit cuts at the player's feet or waist.
                if (1..=6).contains(&cut) && (edits >> cut) & 7 == 0 && remaining[side] > 0 {
                    candidates[used] = Some(x + dx);
                    used += 1;
                    remaining[side] -= 1;
                }
            }
        }
        candidates
    }

    pub(in crate::roots) fn understory_frame(&self, page: &mut [i32; 28]) {
        if page[15] != 0 {
            return;
        }
        let x = self.x.floor() as i32;
        let y = (self.y + 0.72).round() as i32;
        // The original local survey always wins. On an empty landing, look
        // along the tunnel for a more distant cut. Do not walk every column
        // or scan an unbounded history on a heavily excavated map.
        if self.edits.is_empty() {
            return;
        }
        let local = [0, -1, 1, -2, 2, -3, 3, -4, 4].map(|d| x + d);
        let nearby = self
            .edits
            .range((x - 4, i32::MIN)..=(x + 4, i32::MAX))
            .next()
            .is_some();
        let columns = local.into_iter().take(if nearby { 9 } else { 0 });
        // Defer even the two range lookups until local readings are exhausted.
        let distant = std::iter::once_with(|| self.distant_shafts(x, y))
            .flatten()
            .flatten();
        for col in columns.chain(distant) {
            let Some((&(_, roof), _)) = self
                .edits
                .range((col, y - 7)..=(col, y))
                .rev()
                .find(|&(_, v)| *v == TILE_AIR)
            else {
                continue;
            };
            let Some((floor, p)) = (4..=6)
                .filter_map(|n| {
                    let bottom = roof + n;
                    if bottom < y - 1 || bottom > y + 4 || self.tile(col, bottom) == TILE_AIR {
                        return None;
                    }
                    self.understory(col, bottom, true).map(|p| (bottom, p))
                })
                .next()
            else {
                continue;
            };
            page[15..].copy_from_slice(&[
                UND1,
                col,
                floor,
                p.dir,
                p.depth,
                p.stage as i32,
                self.clock_ticks.rem_euclid(240) as i32,
                p.variant,
                0,
                0,
                0,
                0,
                0,
            ]);
            if let Some(opposite) = p.opposite {
                page[23..26].copy_from_slice(&[DIP1, opposite as i32, p.variant ^ 2]);
            }
            return;
        }
    }
}
