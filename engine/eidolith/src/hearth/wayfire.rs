//! A sector is owned by immutable land, never by the camera or by the last edit.
//! Only the completion set survives a reload. Patrols belong to the LEV1 session.
use crate::{
    genesis::Matter,
    vesper_world::{VesperWorld, TILE_AIR},
};
use std::sync::OnceLock;
mod gatehouse;

const MAX_SITES: usize = 131072 / 40;
pub(crate) fn spacing(v: i8) -> i32 {
    [128, 112, 96, 64, 56, 48, 40][(v + 3) as usize]
}
const TAG: i32 = 0x46495231; // FIR1
#[derive(Debug, Clone, Copy)]
pub(crate) struct Site {
    sector: i16,
    x: i32,
    floor: i32,
    kind: i32,
    hand: i32,
}
impl Site {
    fn key(self) -> i16 {
        self.sector
    }
    fn bounty(self) -> i64 {
        [35, 55, 45][self.kind as usize]
    }
    fn near(self, w: &VesperWorld, range: f64) -> bool {
        (w.x - self.x as f64 - 0.5).abs() <= range
            && (w.y + 0.72 - self.floor as f64).abs() <= range.min(3.)
    }
    fn intact(self, w: &VesperWorld) -> bool {
        (self.x - 1..=self.x + 1).all(|x| {
            w.tile(x, self.floor) != TILE_AIR
                && (1..=5).all(|h| w.tile(x, self.floor - h) == TILE_AIR)
        })
    }
}

#[derive(Debug, Clone, Default)]
pub(crate) struct Watch {
    sectors: OnceLock<Box<[OnceLock<Option<Site>>]>>,
    pub(crate) fighting: Option<Site>,
    receipt: Option<(Site, i64)>,
}

#[derive(Default, Debug, Clone, PartialEq, Eq)]
pub(super) struct Lights(pub(super) Vec<i16>);

impl Lights {
    pub(super) const MAX: usize = 6 + 2 * MAX_SITES;
    pub(super) fn write(&self, b: &mut Vec<u8>) {
        if self.0.is_empty() {
            return;
        }
        b.extend(b"FIR1");
        b.extend((self.0.len() as u16).to_be_bytes());
        for key in &self.0 {
            b.extend(key.to_be_bytes())
        }
    }
    pub(super) fn read(b: &mut &[u8], half: Option<i32>) -> Result<Self, &'static str> {
        if !b.starts_with(b"FIR1") {
            return Ok(Self::default());
        }
        const BAD: &str = "invalid wayfire ledger";
        let half = half.ok_or(BAD)?;
        let n = u16::from_be_bytes(b.get(4..6).ok_or(BAD)?.try_into().unwrap()) as usize;
        if n == 0 || n > MAX_SITES || n > 2 * half as usize || b.len() < 6 + n * 2 + 59 {
            return Err(BAD);
        }
        let mut out = Vec::with_capacity(n);
        for pair in b[6..6 + n * 2].chunks_exact(2) {
            let key = i16::from_be_bytes(pair.try_into().unwrap());
            if !(-half..half).contains(&(key as i32)) || out.last().is_some_and(|&prev| prev >= key)
            {
                return Err(BAD);
            }
            out.push(key)
        }
        *b = &b[6 + n * 2..];
        Ok(Self(out))
    }
}

impl VesperWorld {
    fn watch_span(&self) -> i32 {
        self.world_plan()
            .and_then(|plan| plan.watershed.as_ref())
            .map_or(64, |w| spacing(w.config.0[23]))
    }
    fn watch_site(&self, key: i32) -> Option<Site> {
        let land = self.world_plan()?.watershed.as_ref()?;
        let span = self.watch_span();
        let half = self.continental_key()?.size.dimensions().0 / 2 / span;
        if !(-half..half).contains(&key) {
            return None;
        }
        let sectors = self
            .roots
            .watch
            .sectors
            .get_or_init(|| (0..half * 2).map(|_| OnceLock::new()).collect());
        *sectors[(key + half) as usize].get_or_init(|| {
            let center = key * span + span / 2;
            // Visit the full candidate band without replacement. First suitable
            // terrace wins. Distinct domains keep placement independent of loot.
            let radius = (span / 4).min(16);
            let band = 2 * radius + 1;
            let start = (land.priority(0x46495231, center, 0) % band as u64) as i32;
            for i in 0..band {
                let x = center + (start + 13 * i) % band - radius;
                let floor = self.surface(x);
                if self.world_plan()?.spawn_x.abs_diff(x) < 14
                    || !(x - 1..=x + 1).all(|tx| {
                        self.surface(tx) == floor
                            && !self.root_owner(tx)
                            && !self.ruin_reserved((tx, floor))
                            && self
                                .continental_cell(tx, floor - 1)
                                .is_some_and(|c| c.matter == Matter::Air)
                            && self.natural(tx, floor) != TILE_AIR
                            && (1..=5).all(|h| self.natural(tx, floor - h) == TILE_AIR)
                    })
                {
                    continue;
                }
                let mut kind = 0;
                for tx in x - 9..=x + 9 {
                    let y = self.surface(tx);
                    if self
                        .continental_cell(tx, y - 1)
                        .is_some_and(|c| c.matter == Matter::Water)
                    {
                        kind = 1;
                        break;
                    }
                    if y >= floor + 3 {
                        kind = 2
                    }
                }
                return Some(Site {
                    x,
                    floor,
                    kind,
                    hand: self.gatehouse_hand(x, floor),
                    sector: key as i16,
                });
            }
            None
        })
    }
    pub(super) fn wayfire_footprint(&self, x: i32) -> bool {
        self.watch_site(x.div_euclid(self.watch_span()))
            .is_some_and(|s| s.x.abs_diff(x) <= 2)
    }

    fn lit(&self, site: Site) -> bool {
        self.roots
            .hearth
            .lights
            .0
            .binary_search(&site.key())
            .is_ok()
    }
    fn watch_stage(&self, site: Site) -> i32 {
        if self.lit(site) {
            2
        } else if self
            .roots
            .watch
            .fighting
            .is_some_and(|s| s.key() == site.key())
        {
            1
        } else {
            0
        }
    }
    pub(super) fn kiln_site(&self) -> Option<(i32, i32, i32, i32, bool)> {
        let site = self.watch_site((self.x.floor() as i32).div_euclid(self.watch_span()))?;
        if !site.near(self, 5.) || !site.intact(self) {
            return None;
        }
        let lit = self.lit(site);
        let keeper = lit && self.inside_gatehouse(site);
        let status = if !lit {
            1
        } else if keeper || self.hearth_reach((site.x, site.floor - 1)) {
            3
        } else {
            2
        };
        Some((site.x, site.floor, site.kind, status, keeper))
    }

    pub(crate) fn challenge(&self) -> Option<Site> {
        let site = self.watch_site((self.x.floor() as i32).div_euclid(self.watch_span()))?;
        (site.near(self, 5.)
            && !self.lit(site)
            && site.intact(self)
            && self.roots.hearth.coins <= super::MAX_COINS - site.bounty())
        .then_some(site)
    }
    pub(crate) fn settle_watch(&mut self) {
        let Some(site) = self.roots.watch.fighting else {
            return;
        };
        if self.roots.hearth.hp <= 0
            || self.road.down()
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || (self.x - site.x as f64 - 0.5).abs() > 24.
            || (self.y - site.floor as f64).abs() > 16.
        {
            self.roots.watch.fighting = None;
            return;
        }
        let Some(s) = self.leviathan.get() else {
            self.roots.watch.fighting = None;
            return;
        };
        let count = s.ecosystem.entity_count();
        if s.ecosystem.alive[..count].iter().any(|&v| v) {
            return;
        }
        self.roots.watch.fighting = None;
        if count == 0
            || !site.intact(self)
            || self.roots.hearth.coins > super::MAX_COINS - site.bounty()
        {
            return;
        }
        if let Err(index) = self.roots.hearth.lights.0.binary_search(&site.key()) {
            self.hearth_anchor();
            self.roots.hearth.lights.0.insert(index, site.key());
            self.roots.hearth.coins += site.bounty();
            self.roots.active = true;
            self.roots.serial = self.roots.serial.wrapping_add(1);
            self.roots.watch.receipt = Some((site, self.clock_ticks));
        }
    }
    pub(crate) fn watch_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if !self.watershed_rules() {
            return p;
        }
        p[0] = TAG;
        p[1] = self.roots.hearth.lights.0.len() as i32;
        if let Some((site, tick)) = self.roots.watch.receipt {
            if (0..180).contains(&(self.clock_ticks - tick)) {
                p[2] = site.bounty() as i32
            }
        }
        let center = (self.x.floor() as i32).div_euclid(self.watch_span());
        for key in center - 1..=center + 1 {
            let Some(site) = self.watch_site(key) else {
                continue;
            };
            if (self.x - site.x as f64 - 0.5).abs() > 76.
                || (self.y - site.floor as f64).abs() > 50.
                || !site.intact(self)
            {
                continue;
            }
            let stage = self.watch_stage(site);
            let index = 4 + p[3] as usize * 6;
            p[index..index + 6].copy_from_slice(&[
                site.x,
                site.floor,
                site.kind,
                stage,
                site.bounty() as i32,
                if !site.near(self, 5.) {
                    0
                } else if self.roots.hearth.coins > super::MAX_COINS - site.bounty() {
                    -1
                } else {
                    1
                },
            ]);
            p[3] += 1;
        }
        p
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn malformed_claims_do_not_admit_truncated_or_repeated_payments() {
        let payload = [0u8; 59];
        let mut prefix = Vec::new();
        Lights(vec![-8, 0, 7]).write(&mut prefix);
        let mut bytes = prefix.clone();
        bytes.extend(payload);
        let mut src = bytes.as_slice();
        assert_eq!(Lights::read(&mut src, Some(8)).unwrap().0, [-8, 0, 7]);
        assert_eq!(src, payload);
        for n in 4..bytes.len() {
            assert!(Lights::read(&mut &bytes[..n], Some(8)).is_err())
        }
        for keys in [vec![1, 1], vec![4, 3], vec![8], vec![-9]] {
            let mut b = vec![];
            Lights(keys).write(&mut b);
            b.extend(payload);
            assert!(Lights::read(&mut b.as_slice(), Some(8)).is_err());
        }
    }
    #[test]
    fn changing_the_platform_does_not_relocate_or_rearm_a_watch() {
        let mut w = VesperWorld::begin_continental_versioned(
            crate::worldforge::WorldKey {
                seed: 106,
                id: [9; 16],
                size: crate::genesis::Size::Small,
            },
            5,
            7,
        )
        .unwrap();
        let site = w.watch_site(0).unwrap();
        w.x = f64::from(site.x) + 0.5;
        w.y = f64::from(site.floor) - 0.72;
        assert!(w.challenge().is_some());
        w.edits.insert((site.x, site.floor), TILE_AIR);
        assert!(w.challenge().is_none());
        assert_eq!(site.x, w.watch_site(0).unwrap().x);
        w.edits.clear();
        w.roots.hearth.coins = super::super::MAX_COINS;
        assert!(w.challenge().is_none());
        w.roots.hearth.coins = 0;
        w.roots.hearth.lights.0.push(site.key());
        assert!(w.challenge().is_none());
    }
}
