// SPDX-License-Identifier: Apache-2.0
//! Drystone vaults. The seam consists of real mineable stone in the original
//! world. A cairn points straight down; neither the survey nor the reward
//! installs a tile, reopens a shaft or manufactures a second mining command.
use crate::{
    genesis::Matter,
    materials::material_behavior,
    vesper_world::{VesperWorld, MAX_EDITS, TILE_AIR, TILE_STONE},
    worldforge::{cosmogenesis::CosmoMatter, world_plan::UndergroundBiomeId},
};
use std::sync::OnceLock;

const SPAN: i32 = 64;
const TAKE: i32 = 272;
const TAG: i32 = 0x564c5431; // VLT1
const COUNT: i32 = 2;

#[derive(Debug, Clone, Copy)]
struct Site {
    x: i32,
    surface: i32,
    seal: i32, // bottom of a two-high cut, using local player tile Y
    family: i32,
}

#[derive(Debug, Clone, Default)]
pub(crate) struct Survey(OnceLock<Box<[OnceLock<Option<Site>>]>>);

// Empty ledgers contribute no bytes to the old Hearth record. The slot
// belongs to this world, not to the hero who opened it.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub(super) struct Ledger(Vec<i16>);

impl Ledger {
    pub(super) const MAX: usize = 6 + 2 * (131072 / SPAN as usize);
    pub(super) fn write(&self, out: &mut Vec<u8>) {
        if !self.0.is_empty() {
            out.extend(b"VLT1");
            out.extend((self.0.len() as u16).to_be_bytes());
            for key in &self.0 {
                out.extend(key.to_be_bytes());
            }
        }
    }

    pub(super) fn read(bytes: &mut &[u8], half_width: Option<i32>) -> Result<Self, &'static str> {
        if !bytes.starts_with(b"VLT1") {
            return Ok(Self::default());
        }
        const BAD: &str = "invalid drystone ledger";
        let half = half_width.ok_or(BAD)? / SPAN;
        let count = u16::from_be_bytes(bytes.get(4..6).ok_or(BAD)?.try_into().unwrap()) as usize;
        let n = 6 + count * 2;
        if count == 0 || count > (half * 2) as usize || n > Self::MAX || bytes.len() < n + 59 {
            return Err(BAD);
        }
        let mut claims = Vec::with_capacity(count);
        for pair in bytes[6..n].chunks_exact(2) {
            let key = i16::from_be_bytes(pair.try_into().unwrap());
            if !(-half..half).contains(&i32::from(key)) || claims.last().is_some_and(|&k| k >= key)
            {
                return Err(BAD);
            }
            claims.push(key);
        }
        *bytes = &bytes[n..];
        Ok(Self(claims))
    }
}

impl VesperWorld {
    fn survey_vault(&self, col: i32) -> Option<Site> {
        let p = self.world_plan()?;
        let land = p.watershed.as_ref()?;
        let atlas = land.atlas.as_ref()?;
        let sector = col.div_euclid(SPAN);
        let half = p.width / 2 / SPAN;
        if !(-half..half).contains(&sector) {
            return None;
        }
        let center = sector * SPAN + SPAN / 2;
        if center < p.west_ocean_end - 12 || center > p.east_ocean_start + 12 {
            return None;
        }
        let slots = self
            .roots
            .vaults
            .0
            .get_or_init(|| (0..half * 2).map(|_| OnceLock::new()).collect());
        // One deterministic, bounded survey per sector per session. Use only
        // virgin stone, static reservations, climate and the generated relief.
        *slots.get((sector + half) as usize)?.get_or_init(|| {
            let start = (land.priority(0x564c54, center, 1) % 31) as i32;
            for i in 0..12 {
                let x = center + (start + i * 13) % 31 - 15;
                let surface = self.surface(x);
                if x <= p.west_ocean_end + 7
                    || x >= p.east_ocean_start - 7
                    || x.abs_diff(p.spawn_x) < 15
                    || atlas.places.iter().any(|&(a, _)| x.abs_diff(a) <= 10)
                    || self.root_owner(x)
                    || self.ruin_reserved((x, surface))
                    || self.surface(x - 1).abs_diff(surface) > 2
                    || self.surface(x + 1).abs_diff(surface) > 2
                    || self.natural(x, surface) == TILE_AIR
                    || self.continental_cell(x, surface - 1)?.matter != Matter::Air
                    || self.wayfire_footprint(x)
                {
                    continue;
                }
                let base = surface + 10 + (land.priority(0x564c54, x, 2) % 10) as i32;
                for seal in [base, base + 4, base + 8] {
                    let wy = seal + p.y_offset;
                    let family = match land.zone(x, wy) {
                        UndergroundBiomeId::DeepCrystalShale => 3,
                        UndergroundBiomeId::FloodedClayChambers => 2,
                        _ if land.stratum(x, wy) == Some(CosmoMatter::Chalk) => 1,
                        _ => continue,
                    };
                    if !(seal - 1..=seal + 1).all(|y| {
                        self.natural(x, y) == TILE_STONE
                            && self
                                .continental_cell(x, y)
                                .is_some_and(|b| b.matter == Matter::Stone)
                    }) {
                        continue;
                    }
                    // No blind drops, fluid columns or ore harder than the
                    // advertised tool along the approach. Leave roads intact.
                    if (surface..=seal).all(|y| {
                        !self.ruin_reserved((x, y))
                            && self.continental_cell(x, y).is_some_and(|c| {
                                !matches!(
                                    c.matter,
                                    Matter::Water | Matter::Lava | Matter::Air | Matter::Bedrock
                                )
                            })
                            && i32::from(
                                material_behavior(self.virgin_mineral(x, y)).required_tool_tier,
                            ) < family
                    }) {
                        return Some(Site {
                            x,
                            surface,
                            seal,
                            family,
                        });
                    }
                }
            }
            None
        })
    }

    pub(super) fn vault_mouth(&self, x: i32) -> bool {
        self.survey_vault(x).is_some_and(|s| s.x == x)
    }

    fn vault_view(&self, x: i32, y: i32) -> bool {
        let dx = f64::from(x) + 0.5 - self.x;
        let dy = f64::from(y) + 0.5 - self.y;
        if dx * dx + dy * dy > 64. {
            return false;
        }
        let steps = (dx.abs().max(dy.abs()) * 4.).ceil() as i32;
        (1..=steps).all(|i| {
            let t = f64::from(i) / f64::from(steps);
            let at = (
                (self.x + t * dx).floor() as i32,
                (self.y + t * dy).floor() as i32,
            );
            at == (x, y) || self.tile(at.0, at.1) == TILE_AIR
        })
    }

    /// VLR1, paused journal only. A receipt points at an original cairn,
    /// never an unclaimed seam, a safe descent, or permission to take again.
    /// Compare only the containing sector and the closest paid one on
    /// either side. Ordered disjoint sectors bound the search on large maps.
    pub(crate) fn vault_record(&self) -> [i32; 28] {
        let mut out = [0; 28];
        let claims = &self.roots.hearth.vaults.0;
        if claims.is_empty() {
            return out;
        }
        let col = self.x.floor() as i32;
        let sector = col.div_euclid(SPAN);
        let i = claims.partition_point(|&key| i32::from(key) < sector);
        let here = claims.get(i).is_some_and(|&key| i32::from(key) == sector);
        let end = claims.len().min(i + 1 + usize::from(here));
        let site = claims[i.saturating_sub(1)..end]
            .iter()
            .filter_map(|&key| self.survey_vault(i32::from(key) * SPAN))
            .min_by_key(|s| (s.x.abs_diff(col), s.x));
        if let Some(s) = site {
            out[..7].copy_from_slice(&[
                0x564c_5231,
                claims.len() as i32,
                s.x,
                s.surface,
                s.seal,
                s.family,
                COUNT,
            ]);
        }
        out
    }

    // Only a claimed vault with a continuous run of paid boards gets a
    // guild lamp. This is a reading of the current shaft, never a saved flag.
    fn vault_steps(&self, s: Site) -> bool {
        let x = s.x;
        if !self.has_platform(x, s.surface)
            || !self.vault_view(x, s.surface - 1)
            || !self.vault_view(x, s.surface - 2)
            || !self.open_dry((x, s.surface - 1))
            || !self.open_dry((x, s.surface - 2))
            || self.tile(x, s.seal + 1) == TILE_AIR
        {
            return false;
        }
        // These original cells were solid and dry at generation. Water after
        // excavation only comes from a live pool. At most 28 edited cells.
        let mut last = s.surface;
        for y in s.surface..=s.seal {
            if self.edits.get(&(x, y)) != Some(&TILE_AIR) || self.flowing(x, y) {
                return false;
            }
            if self.has_platform(x, y) {
                last = y;
            } else if y - last >= 2 {
                return false;
            }
        }
        true
    }

    pub(crate) fn vault_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if self.roots.hearth.hp <= 0
            || self.road.down()
            || self.qa_force_reject_edits
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
        {
            return p;
        }
        let col = self.x.floor() as i32;
        let Some(s) = self.survey_vault(col).filter(|s| s.x.abs_diff(col) <= 8) else {
            return p;
        };
        if self.y < f64::from(s.surface - 9) || self.y > f64::from(s.seal + 8) {
            return p;
        }
        let x = s.x;
        let tier = s.family - 1;
        let key = x.div_euclid(SPAN) as i16;
        let spent = self.roots.hearth.vaults.0.binary_search(&key).is_ok();
        let stock = match s.family {
            1 => self.flint,
            2 => self.copper,
            _ => self.iron,
        };
        let mined = |y| self.edits.get(&(x, y)) == Some(&TILE_AIR) && self.tile(x, y) == TILE_AIR;
        let remaining = 2 - i32::from(mined(s.seal - 1)) - i32::from(mined(s.seal));
        let (stage, y) = if spent && remaining == 0 && self.vault_steps(s) {
            (9, s.surface)
        } else if remaining == 0 {
            // Both original faces must have been physically cut. A resealed
            // wall, a neighbouring tunnel or changed footing cannot collect.
            if !self.hearth_reach((x, s.seal)) || !self.vault_view(x, s.seal - 1) {
                return p;
            }
            let state = if spent {
                6
            } else if !self.is_grounded()
                || self.wild.action.anchor.is_some()
                || self.wild.action.riding
                || self.flowing(x, s.seal)
                || self.flowing(x, s.seal - 1)
            {
                8
            } else if i32::from(self.tool_tier) < tier {
                7
            } else if stock > MAX_EDITS as i32 - COUNT {
                5
            } else {
                4
            };
            (state, s.seal)
        } else {
            if spent {
                return p;
            }
            let exposed = |y| {
                // The virgin approach was intact. A new clue must have
                // actual open headroom left by a persistent terrain edit.
                (y == s.surface || self.edits.get(&(x, y - 1)) == Some(&TILE_AIR))
                    && self.tile(x, y) != TILE_AIR
                    && self.tile(x, y - 1) == TILE_AIR
                    && !self.flowing(x, y - 1)
                    && self.vault_view(x, y - 1)
                    && self.vault_view(x, y)
            };
            let seal = if mined(s.seal - 1) {
                s.seal
            } else {
                s.seal - 1
            };
            if exposed(seal) && self.tile(x, seal) == TILE_STONE {
                (if remaining == 2 { 2 } else { 3 }, seal)
            } else if let Some(floor) = (s.surface..s.seal - 1).find(|&y| exposed(y)) {
                (1, floor)
            } else {
                return p;
            }
        };
        p[0] = TAG;
        p[2] = s.family;
        if stage == 4 {
            p[3] = TAKE;
        }
        p[7..14].copy_from_slice(&[
            stage,
            x,
            y,
            tier,
            COUNT,
            i32::from(self.tool_tier),
            remaining,
        ]);
        // Plumbline measures the exposed face back to the original mouth.
        // Even a side approach needs a continuous, dry cut. The deepest
        // survey is 19 + 8 tiles, with the final two reserved for seals.
        // Leave board costs to ARC1, which checks each reachable placement.
        let depth = y - s.surface;
        if stage == 1
            && (1..=25).contains(&depth)
            && self.open_dry((x, s.surface - 1))
            && (s.surface..y).all(|row| {
                self.edits.get(&(x, row)) == Some(&TILE_AIR)
                    && !self.flowing(x, row)
                    && !self.has_platform(x, row)
            })
        {
            p[14] = depth;
        }
        let mut rev = self.roots.serial ^ self.terrain_epoch as u32;
        for v in [
            TAG,
            x,
            y,
            stage,
            s.family,
            stock,
            i32::from(self.tool_tier),
            self.x.floor() as i32,
            (self.y + 0.72).round() as i32,
        ] {
            rev = rev.rotate_left(7) ^ (v as u32).wrapping_mul(0x7f4a7c15);
        }
        p[1] = (rev & 0x7fff_ffff) as i32;
        p
    }

    // Only reachable through roots_command after checking the current offer,
    // player, revision, capacity, landing, visibility, seal and tool.
    pub(crate) fn take_vault(&mut self, p: &[i32; 28]) -> bool {
        if p[0] != TAG || p[3] != TAKE || p[7] != 4 {
            return false;
        }
        // Older RRT1 worlds can have an active but unanchored Hearth.
        if self.roots.hearth.home.is_none() {
            self.hearth_anchor();
        }
        let sector = p[8].div_euclid(SPAN) as i16;
        let claims = &mut self.roots.hearth.vaults.0;
        let Err(index) = claims.binary_search(&sector) else {
            return false;
        };
        let stock = match p[2] {
            1 => &mut self.flint,
            2 => &mut self.copper,
            3 => &mut self.iron,
            _ => return false,
        };
        if *stock > MAX_EDITS as i32 - COUNT {
            return false;
        }
        claims.insert(index, sector);
        *stock += COUNT;
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{
        genesis::Size,
        worldforge::{watershed::ForgeConfig, WorldKey},
    };

    #[test]
    fn journal_never_reveals_an_unpaid_shaft_and_tracks_nearest_paid_mouth() {
        let mut comparisons = 0;
        for seed in [101, 142, -716_092_311] {
            let key = WorldKey {
                seed,
                size: Size::Tiny,
                id: [73; 16],
            };
            let mut w = VesperWorld::begin_forged(key, 1, ForgeConfig::default()).unwrap();
            let sites: Vec<_> = (-8..8).filter_map(|k| w.survey_vault(k * SPAN)).collect();
            assert_eq!(w.roots_frame(123), [0; 28]);
            // Synthetic ledger subsets exercise lookup only. The walking
            // tests below the public adapter pay for the real claims.
            for skip in 1..=3 {
                let claimed: Vec<_> = sites.iter().step_by(skip).collect();
                if claimed.len() < 2 {
                    continue;
                }
                w.roots.hearth.vaults.0 = claimed
                    .iter()
                    .map(|s| s.x.div_euclid(SPAN) as i16)
                    .collect();
                for x in -512..512 {
                    w.x = f64::from(x) + 0.5;
                    let nearest = claimed
                        .iter()
                        .min_by_key(|s| (s.x.abs_diff(x), s.x))
                        .unwrap();
                    let got = w.roots_frame(123);
                    assert_eq!(got[1] as usize, claimed.len());
                    assert_eq!(got[2..5], [nearest.x, nearest.surface, nearest.seal]);
                    assert_eq!((got[5], got[6]), (nearest.family, COUNT));
                    assert_eq!(got[7..], [0; 21]);
                    comparisons += 1;
                }
            }
        }
        assert!(comparisons >= 3072);
    }

    #[test]
    fn survey_uses_the_same_stone_after_reopen_and_avoids_reserved_grounds() {
        let mut families = 0;
        for seed in [142, 12, -905, 8, -716_092_311, 101] {
            let key = WorldKey {
                seed,
                size: Size::Tiny,
                id: [73; 16],
            };
            for cfg in [ForgeConfig::default(), ForgeConfig([3; 24])] {
                let w = VesperWorld::begin_forged(key, 1, cfg).unwrap();
                let original = w.encode_save();
                let reopened = VesperWorld::decode_save(&original, 2).unwrap();
                for k in -8..8 {
                    let other = reopened.survey_vault(k * SPAN);
                    let Some(s) = w.survey_vault(k * SPAN) else {
                        assert!(other.is_none());
                        continue;
                    };
                    let other = other.unwrap();
                    assert_eq!((s.x, s.seal, s.family), (other.x, other.seal, other.family));
                    families |= 1 << s.family;
                    assert!(!w.wayfire_footprint(s.x));
                    assert!(!w.root_owner(s.x));
                    for y in s.surface..=s.seal {
                        assert!(!w.ruin_reserved((s.x, y)));
                        assert_ne!(w.natural(s.x, y), TILE_AIR);
                    }
                    let p = w.world_plan().unwrap();
                    let land = p.watershed.as_ref().unwrap();
                    let wy = s.seal + p.y_offset;
                    match s.family {
                        1 => assert_eq!(land.stratum(s.x, wy), Some(CosmoMatter::Chalk)),
                        2 => {
                            assert_eq!(land.zone(s.x, wy), UndergroundBiomeId::FloodedClayChambers)
                        }
                        3 => assert_eq!(land.zone(s.x, wy), UndergroundBiomeId::DeepCrystalShale),
                        _ => unreachable!(),
                    }
                }
                assert_eq!(w.encode_save(), original);
            }
        }
        assert_eq!(families, 14);
    }

    #[test]
    fn ledger_is_optional_bounded_and_composes_with_wayfires_and_oaths() {
        use crate::hearth::Hearth;
        let key = WorldKey {
            seed: 101,
            size: Size::Tiny,
            id: [73; 16],
        };
        let w = VesperWorld::begin_forged_oath(key, [4; 16], 1, ForgeConfig::default()).unwrap();
        let mut h = w.roots.hearth.clone();
        h.lights.0.push(1);
        let prior = h.encode();
        let decode = |bytes: &[u8]| Hearth::decode_for(bytes, Some(512), 64);
        assert_eq!(decode(&prior).unwrap().encode(), prior);
        assert_eq!(&prior[8..12], b"HRT2");
        h.vaults.0 = vec![-8, 3, 7];
        let combined = h.encode();
        assert_eq!(&combined[..8], &prior[..8]);
        assert_eq!(&combined[8..12], b"VLT1");
        assert_eq!(&combined[20..], &prior[8..]);
        assert_eq!(decode(&combined).unwrap(), h);
        for end in 1..combined.len() {
            assert!(
                decode(&combined[..end]).is_err(),
                "accepted truncation {end}"
            );
        }
        for (i, value) in [
            (12, 0i16),
            (12, 17),
            (12, -1),
            (14, -9),
            (16, -8),
            (18, 2),
            (18, 8),
        ] {
            let mut bad = combined.clone();
            bad[i..i + 2].copy_from_slice(&value.to_be_bytes());
            assert!(decode(&bad).is_err());
        }
        assert!(Hearth::decode(&combined).is_err());
        h.vaults.0 = (-1024..1024).collect();
        let max = h.encode();
        assert_eq!(max.len(), prior.len() + Ledger::MAX);
        assert_eq!(Hearth::decode_for(&max, Some(65536), 64).unwrap(), h);
    }
}
