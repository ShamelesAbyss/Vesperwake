//! Local expeditions. Fight owns profile, HP, attacks, relic and history.
//! Arena pose and pacing belong to the same fixed-tick world as movement.
use crate::{
    cataclysm::{encounters::*, *},
    genesis::{Habitat, Matter},
    materials::CanonicalMaterial,
    vesper_world::*,
    wild::identity,
    worldforge::world_plan::ReservationKind,
};
mod ember;
mod flight;
mod oracle;
mod plates;
pub(crate) mod bed;
mod convergence;
mod sanctuary;
mod tactics;
#[derive(Clone, Debug)]
pub struct Hunt {
    fight: Fight,
    boss: Boss,
    x: i32,
    y: i32,
    center: i32,
    floor: i32,
    radius: i32,
    state: i32,
    life: i32,
    effect: i32,
    timer: i32,
    surface_in: i32,
    answer: i32,
    hit: bool,
    follow_up: bool,
    echo: bool,
    cycle: i32,
    divisor: i32,
    tactics: tactics::Tactics,
    cast: flight::Cast,
}

impl Hunt {
    pub(crate) fn score_id(&self) -> u8 {
        self.boss as u8 + 1
    }

    // A burrow or surge can outlast the impact. Never offer a strike through
    // that interval or after the aperture closes. The clock is the same fixed
    // tick used for movement. Even the shortest opening allows a held tap.
    fn opening(&self, shelter: bool) -> (i32, i32) {
        use Boss::*;
        let phase = i32::from(self.fight.phase());
        let (delay, width) = match self.boss {
            FenCrown => (0, 130),
            BellEater => (0, if self.echo { 128 } else { 104 }),
            PearlWidow => (if self.effect == 5 { 24 } else { 0 }, 84),
            StormKite => (0, 78),
            KilnHeart => (18, 132),
            TideFather => (30, 104),
            HollowChoir => (if self.cycle % 2 == 0 { 26 } else { 4 }, 90),
            HoneySaint => (if self.effect == 10 { 20 } else { 0 }, 120),
            StarWarden => (0, 84 - 6 * (phase - 1)),
            CinderOracle => (if self.effect == 11 { 32 } else { 14 }, 96),
        };
        // Fight::tick recovers for 38-6*phase beats. Equipment and hard
        // shelter keep a core reachable for the entire remaining interval.
        let span = (38 - 6 * phase) * self.divisor;
        if shelter {
            (0, span)
        } else {
            (delay, width.min(span - delay))
        }
    }
}

/// Stock order is the existing moss, earth, stone and Lumen inventory.
/// The offering stays in the pack until Fight::claim commits successfully.
fn ingredients(offering: Offering) -> [i32; 4] {
    use Offering::*;
    match offering {
        WickCrown | EchoChime => [0, 0, 1, 0],
        PearlVeil => [1, 0, 1, 0],
        StormGlass => [0, 0, 1, 1],
        CinderKey => [0, 2, 1, 0],
        TrenchLantern => [0, 1, 1, 1],
        BrokenName => [0, 0, 2, 0],
        AmberHost => [1, 1, 1, 0],
        WingedDial => [0, 0, 2, 1],
        SunlessCoal => [0, 0, 1, 2],
    }
}

// Loose salvage comes from the first binding of each relic in River.
// The permanent relic lives in History. The pickup toast is transient.
// Amounts use existing VSPR stacks only. Rare seam provenance is untouched.
fn salvage(boss: Boss) -> [i32; 4] {
    use Boss::*;
    // Moss, Lumen, copper ore, iron ore.
    match boss {
        FenCrown => [3, 0, 0, 0],
        BellEater => [0, 0, 3, 0],
        PearlWidow => [1, 2, 0, 0],
        StormKite => [0, 4, 0, 0],
        KilnHeart => [0, 0, 0, 2],
        TideFather => [2, 1, 0, 0],
        HollowChoir => [0, 2, 1, 0],
        HoneySaint => [4, 0, 0, 0],
        StarWarden => [0, 3, 0, 1],
        CinderOracle => [0, 2, 1, 1],
    }
}
fn room_for_salvage(stock: [i32; 4], loot: [i32; 4]) -> bool {
    stock
        .into_iter()
        .zip(loot)
        .all(|(held, amount)| held <= MAX_EDITS as i32 - amount)
}
#[test]
fn every_bundle_fits_exactly_or_returns_a_spent_stone() {
    for boss in Boss::ALL {
        let loot = salvage(boss);
        let limit = loot.map(|amount| MAX_EDITS as i32 - amount);
        assert!(room_for_salvage(limit, loot));
        for i in 0..4 {
            if loot[i] > 0 {
                let mut full = limit;
                full[i] += 1;
                assert!(!room_for_salvage(full, loot));
            }
        }
        assert!(ingredients(boss.profile().offering)[2] >= 1);
    }
}
impl VesperWorld {
    fn first_salvage(&mut self, victory: Victory) {
        self.wild.salvage = None;
        if self.terrain_version() < crate::worldforge::watershed::COSMO_RIVER {
            return;
        }
        let boss = match victory {
            Victory::First(boss) | Victory::Sundering(boss) => boss,
            Victory::Repeat => return,
        };
        let loot = salvage(boss);
        let stock = [self.inventory[1], self.inventory[4], self.copper, self.iron];
        let receipt = if room_for_salvage(stock, loot) {
            self.inventory[1] += loot[0];
            self.inventory[4] += loot[1];
            self.copper += loot[2];
            self.iron += loot[3];
            boss as i32 + 1
        } else {
            // Every offering just spent at least one stone. There is
            // always room to return that stone if the entire bundle won't fit.
            self.inventory[3] += 1;
            11
        };
        self.wild.salvage = Some((receipt, self.clock_ticks.saturating_add(120)));
    }
    fn ready_offering(&self, boss: Boss) -> Option<[i32; 4]> {
        let cost = if self.world_plan().is_some() {
            ingredients(boss.profile().offering)
        } else {
            [0, 0, 1, 0]
        };
        self.inventory[1..5]
            .iter()
            .zip(cost)
            .all(|(&stock, need)| stock >= need)
            .then_some(cost)
    }
    fn foot(&self) -> (i32, i32) {
        (self.x.floor() as i32, (self.y + 0.72).round() as i32)
    }
    pub(crate) fn absolute(&self, y: i32) -> i32 {
        if let Some(plan) = self.world_plan() {
            return y + plan.y_offset;
        }
        let k = self.continental_key().unwrap();
        y + crate::worldforge::terrain::TerrainProfile::new(k)
            .column(0)
            .unwrap()
            .surface_y
            - 8
    }
    fn resonance(&self, x: i32, y: i32) -> i32 {
        // Only a structural response. Never sample an ore identity.
        let range = if self.world_plan().is_some() && self.keeps(Boss::BellEater) {
            7
        } else {
            4
        };
        for d in 1..=range {
            if [(-d, 0), (d, 0), (0, d)]
                .iter()
                .any(|&(i, j)| self.tile(x + i, y + j) == 0 && self.tile(x + i, y + j + 1) == 0)
            {
                return d;
            }
        }
        0
    }
    fn vault(&self, x: i32, y: i32) -> bool {
        self.tile(x, y) != 0 && (-1..=1).all(|i| (1..=2).all(|d| self.tile(x + i, y - d) == 0))
    }
    pub(crate) fn station(&self, x: i32, y: i32) -> Option<Boss> {
        let h = self.wild.history.as_ref()?;
        let ground = self.is_grounded();
        let cell = self.continental_cell(x, y)?;
        let k = self.continental_key()?;
        let real = self.absolute(y);
        let sky = real < k.size.dimensions().1 / 4 && y < self.surface(x) - 8;
        if sky && self.tile(x, y) == 0 {
            // The terrain profile preserves only the highest island band. Use
            // Genesis climate in open air, never replace WorldForge collision.
            let climate = if self.watershed_rules() {
                cell.habitat
            } else {
                identity(k).world.cell(x, real)?.habitat
            };
            if climate == Habitat::Thunderwreath {
                return Some(Boss::StormKite);
            }
            if climate == Habitat::AstralFrontier && h.age() == Age::Ascension {
                return Some(Boss::StarWarden);
            }
        }
        if !ground || self.shifting_floor(x, y) {
            return None;
        }
        let wet = self
            .continental_cell(x, y - 1)
            .is_some_and(|c| c.matter == Matter::Water);
        if wet && cell.habitat == Habitat::AuroralSea {
            return Some(Boss::PearlWidow);
        }
        if wet && cell.habitat == Habitat::Dreadtide {
            return Some(Boss::TideFather);
        }
        if cell.habitat == Habitat::HollowDeeps && self.vault(x, y) {
            return Some(Boss::BellEater);
        }
        if cell.habitat == Habitat::Infernum {
            return Some(
                if h.age() == Age::Ascension && h.has(Boss::KilnHeart) && x.rem_euclid(2) == 0 {
                    Boss::CinderOracle
                } else {
                    Boss::KilnHeart
                },
            );
        }
        // V1 has no protected span. On Deep Country the surrounding plateau
        // is also fen, so habitat alone would offer the crown at spawn.
        let at_intake = self.world_plan().map_or(true, |plan| {
            if plan.watershed.is_some() {
                return (-2..=2).all(|dx| self.surface(x + dx).abs_diff(y) <= 1)
                    && self.surface(x) == y;
            }
            plan.reservation(ReservationKind::AqueductSpan)
                .is_some_and(|span| {
                    (span.left..=span.right).contains(&x)
                        && real.abs_diff(span.anchor_y) <= 1
                        && self.tile(x, y) != TILE_AIR
                })
        });
        if cell.habitat == Habitat::Lanternfen && !wet && at_intake {
            return Some(Boss::FenCrown);
        }
        if self.seam(x, y) {
            return self.local_blight(x, y).map(|(kind, _)| {
                if kind == Blight::Nullbloom {
                    Boss::HollowChoir
                } else {
                    Boss::HoneySaint
                }
            });
        }
        // Weather can call the Scribe to a player-built eyrie. An
        // existing natural station always gets the first claim.
        self.squall_perch(x, y).then_some(Boss::StormKite)
    }

    fn squall_perch(&self, x: i32, y: i32) -> bool {
        // Stay cheap on ordinary terrain. Only a built stone platform
        // needs the bounded wind and headroom checks. No sky scan.
        if self.world_plan().is_none()
            || self.edits.get(&(x, y)) != Some(&TILE_STONE)
            || self.surface(x) - y < 3
            || !self.weather_is_rain(x)
        {
            return false;
        }
        (-1..=1).all(|dx| {
            let col = x + dx;
            self.edits.get(&(col, y)) == Some(&TILE_STONE)
                && (dx == 0 || (1..=2).all(|d| self.open_dry((col, y + d))))
                && (1..=6).all(|d| self.open_dry((col, y - d)))
        })
    }

    fn seam_band(&self, x: i32, y: i32) -> bool {
        // Small, bounded bands. An edited floor or a placed lamp insulates the seam.
        if self.wild.history.as_ref().is_some_and(History::is_native) {
            return self.native_band(x, y)
                && self.tile(x, y) > 0
                && self.tile(x, y) == self.natural(x, y);
        }
        (x.abs() > 8 || y - self.surface(x) > 8)
            && ((i64::from(x.div_euclid(7)) + self.seed.rem_euclid(7)).rem_euclid(7) == 0
                || self.world_plan().and_then(|p|p.watershed.as_ref()?.atlas.as_deref())
                    .is_some_and(|a|a.places[1].0.abs_diff(x)<=2 && a.places[1].1==self.absolute(y)))
            && self.tile(x, y) == self.natural(x, y)
            && self.tile(x, y) > 0
    }
    fn seam(&self, x: i32, y: i32) -> bool {
        self.seam_band(x, y) && !(-2..=2).any(|i| self.is_placed_lumen(x + i, y - 1))
    }
    // Anchor is the open tile immediately above the summon floor, including
    // in a sky duel. A wall built during the hunt can block collection. The
    // token remains at the original site until collected or withdrawn.
    fn core_in_reach(&self, hunt: &Hunt, range: i32) -> bool {
        if self.world_plan().is_none() {
            return true;
        }
        let (x, y) = self.foot();
        let (dx, dy) = (hunt.x - x, hunt.y - y);
        // A loaded bow reaches beyond the interaction radius, still tracing
        // every half-tile for cover. Picking up an offering stays local.
        if dx * dx + dy * dy > range * range || (range <= 5 && !self.reachable(hunt.x, hunt.y - 1))
        {
            return false;
        }
        let steps = 2 * dx.abs().max(dy.abs()).max(1);
        (1..=steps).all(|i| {
            let column = x + (dx * i + steps / 2).div_euclid(steps);
            let row = y - 1 + (dy * i + steps / 2).div_euclid(steps);
            self.tile(column, row) == TILE_AIR
        })
    }
    fn nearby_resonator(&self, x: i32, y: i32) -> bool {
        self.resonator_offset(x, y).is_some()
    }
    fn wild_cuttable(&self, x: i32, y: i32) -> bool {
        // Wild cuts pay out a legacy tile. Leave actual ore for held mining
        // so tool tier, depletion, and mineral stock are handled together.
        matches!(self.tile(x, y), 1..=4)
            && (!self.roots.active || self.drift_clear(x, y))
            && (self.world_plan().is_none()
                || !matches!(
                    self.mineral_at(x, y),
                    CanonicalMaterial::FlintDeposit
                        | CanonicalMaterial::CopperOre
                        | CanonicalMaterial::IronOre
                ))
    }
    // Keep the slate and its command on the same edit rules. A Hollow
    // Deeps wall of protected ore can look solid yet have no legal chip.
    pub(crate) fn can_chip(&self, x: i32, y: i32) -> bool {
        self.wild_cuttable(x, y)
            && self.reachable(x, y)
            && self.inventory[self.tile(x, y) as usize] < MAX_EDITS as i32
            && (self.edits.len() < MAX_EDITS || self.edits.contains_key(&(x, y)))
    }
    pub(crate) fn publish_hunt(&self, p: &mut [i32; 28]) {
        if self.roots.hearth.hp <= 0 {
            return;
        }
        let (x, y) = self.foot();
        p[21] = y - self.surface(x);
        p[22] = self.wild.tools as i32;
        if let Some((receipt, _)) = self
            .wild
            .salvage
            .filter(|&(_, until)| self.clock_ticks < until)
        {
            p[22] |= receipt << 5;
        }
        if let Some((v, expires)) = self.wild.remedy {
            if expires > self.clock_ticks {
                p[16] = v
            }
        }
        p[25] = self.wild.pulse as i32;
        if self.wild.pulse > 60 {
            if let Some((x, y)) = self.wild.sundering {
                p[13] = x;
                p[15] = y;
            }
        }
        if let Some(h) = self
            .wild
            .history
            .as_ref()
            .filter(|h| h.is_native() || self.wild.tools & 1 != 0)
        {
            p[23] = h.count() as i32;
            p[24] = h.blight() as i32;
            // Regional harvests are earned in birthbound worlds only. Idle
            // bit 3 leaves the receipt above bit 4 and duel Y untouched.
            if h.is_native() && (h.has(Boss::HollowChoir) || h.has(Boss::HoneySaint)) {
                p[22] |= 1 << 3;
            }
            if h.ending().is_some() {
                // Idle WLD1 only. This is derived display metadata. Keep
                // the durable tool mask and the active duel's Y untouched.
                p[22] |= 1 << 4;
            }
            // Inactive branch of WLD1. Distinct from health in a live duel.
            p[12] = Boss::ALL
                .iter()
                .fold(0, |mask, &b| mask | ((h.has(b) as i32) << b as i32));
        }
        if let Some(a) = &self.wild.hunt {
            if a.state > 0 {
                a.publish_tactics(p);
            }
            p[11] = a.boss as i32 + 1;
            p[12] = a.fight.health() as i32;
            p[13] = a.fight.phase() as i32;
            p[14] = a.state;
            p[15] = if a.surface_in > 0 {
                -a.surface_in
            } else {
                a.timer
            };
            p[16] = a.life;
            p[17] = a.center;
            p[18] = a.floor;
            p[19] = a.effect;
            p[20] = a.radius;
            p[21] = a.x;
            p[22] = a.y;
            p[26] = 90;
            match a.state {
                1 => {
                    p[8] = 86;
                    p[9] = 87;
                }
                3 if a.ember_open() => {
                    if self.ember_in_reach(a) {
                        p[8] = 88;
                    } else {
                        p[5] &= !1;
                    }
                }
                3 if !a.hit
                    && a.tactics.rearm == 0
                    && a.surface_in == 0
                    && (self.world_plan().is_none() || a.timer > 0)
                    && self.core_in_reach(a, self.roots.kit.reach()) =>
                {
                    p[8] = 88
                }
                4 if self.ready_offering(a.boss).is_some() && self.core_in_reach(a, 3) => {
                    p[8] = 89;
                    p[26] = 0;
                }
                5 => p[8] = 91,
                _ => (),
            }
            p[10] = a.revision(self.wild.serial);
            return;
        }
        p[20] = if self.is_grounded() && self.shifting_floor(x, y) {
            -1
        } else {
            self.resonance(x, y)
        };
        let centered = (self.x - (x as f64 + 0.5)).abs() < 0.23;
        let grounded = self.is_grounded();
        let mineable = grounded && self.can_chip(x, y);
        if grounded && centered && mineable {
            p[8] = 80
        }
        let equipped = self.wild.tools & 1 != 0;
        // A birthbound world already has its own ecology. A hand-made lamp,
        // a hollow cut and a hunt belong to the local terrain. The original
        // undecided worlds still need the owner's explicit choice of blight.
        if let Some(h) = self
            .wild
            .history
            .as_ref()
            .filter(|h| equipped || h.is_native())
        {
            if !equipped && self.inventory[3] >= 3 {
                p[9] = 99;
            } else if equipped && self.lift_ticks == 0 {
                p[9] = if h.has(Boss::BellEater) { 92 } else { 83 }
            }
            let hab = self.continental_cell(x, y).map(|c| c.habitat);
            if let Some(b) = self.station(x, y) {
                let ready = self.ready_offering(b).is_some();
                // Don't reveal an undiscovered station to an empty-handed
                // traveller. The crafted tool still surveys unprepared sites.
                if equipped || ready {
                    p[11] = b as i32 + 1;
                }
                if b == Boss::KilnHeart
                    && h.age() == Age::Ascension
                    && h.has(Boss::KilnHeart)
                    && !h.has(Boss::CinderOracle)
                    && p[25] <= 60
                {
                    self.publish_oracle_passage(x, y, p);
                }
                if ready {
                    p[26] = 85
                }
            } else if grounded
                && hab == Some(Habitat::HollowDeeps)
                && !self.vault(x, y)
                && [-1, 1]
                    .into_iter()
                    .any(|i| (1..=2).any(|d| self.can_chip(x + i, y - d)))
            {
                p[26] = 84
            } else if h.age() == Age::Ascension
                && self.wild.tools & 2 == 0
                && self.inventory[3] >= 12
                && self.inventory[4] >= 1
            {
                p[26] = 93
            } else if grounded
                && self.inventory[3] > 0
                && self.inventory[2] > 0
                && self.tile(x + 1, y - 1) == 0
                && self.x <= f64::from(x) + 0.71
            {
                p[26] = 94
            }
            // A bearing to a *band*, never buried resources or an unseen
            // walkable target. The last step still tests the real floor.
            if equipped && self.world_plan().is_some() && p[25] <= 60 && p[11] == 0 && grounded {
                if h.blight() == Blight::Convergence {
                    self.publish_front(x, h, p);
                } else if !h.has(Boss::HollowChoir) && !h.has(Boss::HoneySaint) {
                    let local = (x + self.seed.rem_euclid(7) as i32 * 7).rem_euclid(49);
                    p[13] = match local {
                        0..=6 => 0,
                        7..=27 => 6 - local,
                        _ => 49 - local,
                    };
                }
            }
        } else if self.inventory[3] >= 3 {
            p[9] = 81;
            p[26] = 82
        }
        if grounded && !centered && p[8] == 0 {
            p[8] = 95;
        }
        self.publish_seam(x, y, p);
        if grounded && (p[26] == 0 || p[26] == 94) {
            if let Some((v, tx, ty)) = self.sample_ledge(x, y) {
                if self.can_chip(tx, ty) {
                    p[17] = tx;
                    p[18] = ty;
                    p[26] = v
                }
            }
        }
        if matches!(p[11], 7 | 8)
            && self.inventory[4] > 0
            && self.placement_check(x + 1, y - 1, TILE_LUMEN) == PLACE_READY
        {
            p[8] = 96;
        }
        // Before the first relic, a complete offering can point toward its
        // own band. Leave sites, gardens, ledge cuts and the Sundering alone.
        // The bearing is a hint only. It never puts Call on the slate.
        if p[22] == 0
            && p[24] == Blight::Convergence as i32
            && p[12] == 0
            && p[23] == 0
            && self.inventory[TILE_STONE as usize] > 0
            && grounded
            && p[20] >= 0
            && p[25] <= 60
            && p[11] == 0
            && p[19] == 0
            && matches!(p[26], 0 | 94)
            && self.bell.view.site.is_none()
            && self.world_plan().is_some()
        {
            if let Some(h) = self.wild.history.as_ref() {
                self.publish_front(x, h, p);
            }
        }
        // A touch spans several air cells. Keep the address valid inside one
        // climate band, but recheck the current station before every summon.
        let band = if matches!(p[11], 4 | 9) { -p[11] } else { y };
        // Bind a side cut to the shown face even if only the pack or water changed.
        let face = if p[8] == 84 { p[13] } else { 0 };
        // Rain can change a contested seam without changing terrain.
        // A stale summons must not open the other boss or spend its offer.
        let frontier = if p[24] == 3 {
            p[11].rotate_left(22) ^ (p[19] & 0x8000)
        } else {
            0
        };
        p[10] = (x.wrapping_mul(173)
            ^ frontier
            ^ if sanctuary::dawnwell(p) { 0x4457_4c31 } else { 0 }
            ^ face.wrapping_mul(486187739)
            ^ band.wrapping_mul(73856093)
            ^ p[17].wrapping_mul(16777619)
            ^ p[18].rotate_left(7)
            ^ self.terrain_epoch as i32
            ^ self.wild.serial.wrapping_mul(99991))
            & 0x7fffffff;
    }
    fn chip(&mut self, x: i32, y: i32) -> bool {
        let t = self.tile(x, y) as usize;
        if !self.can_chip(x, y) {
            return false;
        }
        // A native wild cut can take a ripe cap just like held mining. Keep
        // legacy digs unchanged and leave protected ore to the full tool path.
        let ripe = if self.wild.history.as_ref().is_some_and(History::is_native) {
            self.ripe_cap(x, y)
        } else {
            None
        };
        if !self.change_tile(x, y, 0) {
            return false;
        }
        if let Some(cap) = ripe {
            self.reap_cap(x, y, cap);
        }
        self.inventory[t] += 1;
        self.cancel_mining();
        true
    }
    pub fn wild_use(&mut self, sid: u64, rev: u32, v: i32) -> bool {
        if self.world_session_id != sid
            || self.roots.hearth.hp <= 0
            || self.qa_force_reject_edits
            || self.bell.view.site.is_some()
            || self.continental_key().is_none()
        {
            return false;
        }
        let p = self.wild_frame();
        if v < 80 || p[10] as u32 != rev || ![p[8], p[9], p[26]].contains(&v) {
            return false;
        }
        let (x, y) = self.foot();
        match v {
            80 => {
                if !self.chip(x, y) {
                    return false;
                }
                let power = if self.wild.tools & 2 != 0 {
                    if self.keeps(Boss::KilnHeart) {
                        7
                    } else {
                        5
                    }
                } else if self.wild.tools & 1 != 0 {
                    4
                } else if self.owns_mossbound_pick {
                    2
                } else {
                    1
                };
                for d in 1..power {
                    if !self.chip(x, y + d) {
                        break;
                    }
                }
                self.wild.pulse = 36;
            }
            99 => {
                if self.wild.tools != 0
                    || !self.wild.history.as_ref().is_some_and(History::is_native)
                {
                    return false;
                }
                self.inventory[3] -= 3;
                self.wild.tools = 1;
                self.wild.pulse = 54;
            }
            81 | 82 => {
                if self.wild.history.as_ref().is_some_and(History::is_native) {
                    return false;
                }
                self.inventory[3] -= 3;
                self.wild.history = Some(History::new(
                    identity(self.continental_key().unwrap()),
                    self.wild
                        .history
                        .as_ref()
                        .map_or(Difficulty::Medium, History::difficulty),
                    if v == 81 {
                        Blight::Nullbloom
                    } else {
                        Blight::GildedRot
                    },
                ));
                self.wild.tools = 1;
                self.wild.pulse = 54;
            }
            83 | 92 => {
                self.lift_ticks = if self.keeps(Boss::StarWarden) {
                    190
                } else if v == 92 {
                    140
                } else if self
                    .wild
                    .remedy
                    .is_some_and(|(_, until)| until > self.clock_ticks)
                {
                    if self.wild.remedy.is_some_and(|(v, _)| v == 97) {
                        75
                    } else {
                        50
                    }
                } else {
                    30
                };
                if self.keeps(Boss::StormKite) && y < self.surface(x) - 2 {
                    self.lift_ticks += 20;
                }
                self.lift_ticks = self.lift_ticks.saturating_add(self.roots.kit.lift());
                self.vy = -0.30;
                self.wild.pulse = 45;
            }
            84 if p[8] == 84 => {
                // The live frame above checked the entire two-cell capacity.
                // Only remove plain stone, preserving both the floor and the far wall.
                let column = x + p[13];
                for row in [y - 1, y - 2] {
                    if self.tile(column, row) != TILE_AIR && !self.chip(column, row) {
                        return false;
                    }
                }
                self.wild.pulse = 45;
            }
            84 => {
                let mut cut = false;
                for i in [-1, 1] {
                    for d in 1..=2 {
                        cut |= self.chip(x + i, y - d)
                    }
                }
                if !cut {
                    return false;
                }
                self.wild.pulse = 45;
            }
            85 => {
                let Some(b) = self.station(x, y) else {
                    return false;
                };
                let prof = b.profile();
                let Some(fight) = Fight::summon(
                    self.wild.history.as_ref().unwrap(),
                    b,
                    prof.arena,
                    prof.offering,
                ) else {
                    return false;
                };
                let treated = self
                    .wild
                    .remedy
                    .is_some_and(|(_, until)| until > self.clock_ticks);
                // Permanent rematch gifts. A ten-relic Convergence earns
                // both once, with no stacking on repeat claims or reopen.
                let ending = self.wild.history.as_ref().and_then(History::ending);
                // A claimed or abandoned boss can be summoned again before
                // another tick. A rematch must never inherit its broken plate.
                if let Some(s) = self.leviathan.get_mut() {
                    s.boss_rig = None;
                    s.boss_kind = None;
                }
                self.wild.hunt = Some(Hunt {
                    boss: b,
                    fight,
                    x,
                    y,
                    center: x,
                    floor: y,
                    radius: 1,
                    state: 0,
                    life: 3 - i32::from(
                        self.wild
                            .history
                            .as_ref()
                            .is_some_and(|h| h.difficulty() == Difficulty::Hard),
                    ) + i32::from(self.keeps(Boss::FenCrown))
                        + i32::from(treated)
                        + self.roots.kit.life()
                        + i32::from(ending.is_some_and(|b| b.includes(Blight::GildedRot))),
                    effect: 0,
                    timer: 0,
                    surface_in: 0,
                    answer: 0,
                    hit: false,
                    follow_up: false,
                    echo: false,
                    cycle: 0,
                    tactics: tactics::Tactics::default(),
                    cast: flight::Cast::default(),
                    divisor: match self.wild.history.as_ref().map(History::difficulty) {
                        Some(Difficulty::Easy) => 6,
                        _ => 5,
                    } + self.roots.kit.warning()
                        + i32::from(self.keeps(Boss::HollowChoir))
                        + i32::from(ending.is_some_and(|b| b.includes(Blight::Nullbloom)))
                        + i32::from(treated && self.world_plan().is_some()),
                });
                if !self.keeps(Boss::HoneySaint) {
                    self.wild.remedy = None;
                }
                self.lift_ticks = 0;
            }
            86 | 87 => {
                let a = self.wild.hunt.as_mut().unwrap();
                let correct = if a.effect % 2 == 1 { 86 } else { 87 };
                a.answer = if v == correct { 1 } else { -1 };
                a.state = 2;
            }
            88 => {
                self.strike_open_core();
            }
            89 => {
                let Some(cost) = self.ready_offering(self.wild.hunt.as_ref().unwrap().boss) else {
                    return false;
                };
                let a = self.wild.hunt.as_mut().unwrap();
                let Some((victory, _)) = a.fight.claim(self.wild.history.as_mut().unwrap()) else {
                    return false;
                };
                for (stock, needed) in self.inventory[1..5].iter_mut().zip(cost) {
                    *stock -= needed;
                }
                let site = (a.x, a.y);
                self.wild.hunt = None;
                // The first claimed relic carries the same lift and deep
                // cutting as a forged Chime. Commit the existing WLD1 bit
                // together with the victory. A call or retreat earns neither.
                self.wild.tools |= 1;
                self.first_salvage(victory);
                if matches!(victory, Victory::Sundering(_)) && self.world_plan().is_some() {
                    self.wild.sundering = Some(site);
                    self.wild.pulse = 210;
                } else {
                    self.wild.pulse = 60;
                }
            }
            90 | 91 => self.wild.hunt = None,
            93 => {
                self.inventory[3] -= 12;
                self.inventory[4] -= 1;
                self.wild.tools |= 2;
                self.wild.pulse = 60;
            }
            94 => {
                if !self.reachable(x + 1, y - 1)
                    || self.tile(x + 1, y - 1) != 0
                    || self.inventory[4] >= MAX_EDITS as i32
                    || !self.change_tile(x + 1, y - 1, TILE_LUMEN)
                {
                    return false;
                }
                self.inventory[3] -= 1;
                self.inventory[2] -= 1;
            }
            96 => {
                if self.placement_check(x + 1, y - 1, TILE_LUMEN) != PLACE_READY
                    || !self.change_tile(x + 1, y - 1, TILE_LUMEN)
                {
                    return false;
                }
                self.inventory[4] -= 1;
                self.wild.pulse = 60;
            }
            97 | 98 => {
                if !self.brew(v, &p) {
                    return false;
                }
            }
            100..=119 => {
                let Some((verb, tx, ty)) = self.sample_ledge(x, y) else {
                    return false;
                };
                if verb != v || !self.chip(tx, ty) {
                    return false;
                }
                self.wild.pulse = 60;
                // Use the local cutting immediately for a temporary field treatment.
                self.wild.remedy = Some((v, self.clock_ticks.saturating_add(1800)));
            }
            95 => {
                let px = x as f64 + 0.5;
                if self.blocked(px, self.y) {
                    return false;
                }
                self.x = px;
            }
            _ => return false,
        }
        if v != 89 && self.wild.sundering.take().is_some() && self.wild.pulse > 60 {
            self.wild.pulse = 0;
        }
        self.wild.serial = (self.wild.serial + 1) % 100000;
        true
    }
    fn keeps(&self, boss: Boss) -> bool {
        self.wild.history.as_ref().is_some_and(|h| h.has(boss))
    }
    // Re-evaluate shelter on impact. Nothing in the warning reserves a tile
    // or mutates the player's structures. A newly built ward works at once.
    fn field_shelter(&self, hunt: &Hunt, x: i32, y: i32) -> bool {
        if self.world_plan().is_none() {
            return false;
        }
        let effect = hunt.effect;
        let on_ground = self.is_grounded();
        match hunt.boss {
            Boss::PearlWidow | Boss::TideFather if effect == Effect::Undertow as i32 + 1 => {
                on_ground
                    && self
                        .continental_cell(x, y - 1)
                        .is_some_and(|c| c.matter != Matter::Water)
            }
            Boss::KilnHeart if effect == Effect::Quake as i32 + 1 => {
                on_ground && self.tile(x, y) == TILE_EARTH
            }
            Boss::HollowChoir if effect == Effect::Fracture as i32 + 1 => {
                self.nearby_resonator(x, y)
            }
            Boss::HoneySaint if effect == Effect::Spores as i32 + 1 => {
                on_ground && self.tile(x, y) == TILE_MOSS
            }
            _ => false,
        }
    }
    pub(crate) fn battle_tick(&mut self) {
        self.flight_step();
        self.wild.pulse = self.wild.pulse.saturating_sub(1);
        if self.wild.pulse <= 60 {
            self.wild.sundering = None;
        }
        let (x, y) = self.foot();
        let deep = self.world_plan().is_some();
        let reads_exits = self.terrain_version() >= crate::worldforge::watershed::COSMO_RIVER;
        if let Some(a) = self.wild.hunt.as_ref() {
            a.sync_rig(&mut self.leviathan);
        } else if let Some(s) = self.leviathan.get_mut() {
            s.boss_rig = None;
            s.boss_kind = None;
        }
        let Some(a) = &mut self.wild.hunt else { return };
        if (x - a.x).abs() > 10 || (y - a.y).abs() > 9 {
            self.wild.hunt = None;
            return;
        }
        a.tactics.rearm = (a.tactics.rearm - 1).max(0);
        a.tactics.flash = (a.tactics.flash - 1).max(0);
        a.tactics.defense_ticks = (a.tactics.defense_ticks - 1).max(0);
        if a.tactics.defense_ticks == 0 {
            a.tactics.defense = 0;
        }
        if a.state >= 4 {
            return;
        }
        if a.surface_in > 0 {
            a.surface_in -= 1;
        } else if a.timer > 0 {
            a.timer -= 1;
        }
        if matches!(a.state, 1 | 2) && a.in_danger(x, y) {
            a.tactics.last_danger = a.timer;
        }
        if self.clock_ticks % i64::from(a.divisor) != 0 {
            return;
        }
        match a.fight.tick([(x - a.x) as i16, (y - a.y) as i16]) {
            Step::Warn(at, n) => {
                a.state = 1;
                a.surface_in = 0;
                a.cycle = a.cycle.wrapping_add(1);
                a.timer = i32::from(n) * a.divisor;
                a.effect = at.effect as i32 + 1;
                // A lightning stroke or ashfall returns to the previous
                // mark. Choir and Keeper alternate their fracture flank.
                // Publish the complete footprint *before* the windup.
                let previous = deep
                    && a.cycle > 1
                    && matches!(
                        (a.boss, at.effect),
                        (Boss::StormKite, Effect::Lightning) | (Boss::CinderOracle, Effect::Meteor)
                    );
                if !previous {
                    a.center = x;
                    a.floor = y;
                }
                a.radius = at.radius as i32;
                if deep {
                    match (a.boss, at.effect) {
                        // The Regent hooks the player back toward the intake.
                        (Boss::FenCrown, Effect::Snare) => a.center += (a.x - x).signum(),
                        // The Widow snares the seaward edge. The Scribe's
                        // wake is blown inward. Both retain one clear flank.
                        (Boss::PearlWidow, Effect::Snare) => a.center += a.x.signum(),
                        (Boss::StormKite, Effect::Gust) => a.center -= a.x.signum(),
                        (Boss::CinderOracle, Effect::Ember) => {
                            a.center += if a.cycle % 2 == 0 { 1 } else { -1 }
                        }
                        (Boss::HollowChoir | Boss::StarWarden, Effect::Fracture) => {
                            a.center += if a.cycle % 2 == 0 { 1 } else { -1 };
                        }
                        (Boss::TideFather, Effect::Undertow)
                        | (Boss::KilnHeart, Effect::Quake)
                        | (Boss::HoneySaint, Effect::Snare) => a.radius += 1,
                        _ => (),
                    }
                }
                a.answer = 0;
                a.hit = false;
                a.follow_up = false;
                a.begin_windup(deep, reads_exits, x, y);
                a.sync_rig(&mut self.leviathan);
            }
            Step::Impact(_) => {
                let Some(view) = self.wild.hunt.as_ref() else {
                    return;
                };
                let lamp = view.fight.phase() == 3
                    && if self.world_plan().is_some() {
                        self.nearby_resonator(x, y)
                    } else {
                        (-2..=2).any(|dx| self.is_placed_lumen(x + dx, y - 1))
                    };
                let silk =
                    view.effect == Effect::Undertow as i32 + 1 && self.keeps(Boss::PearlWidow);
                let lens =
                    view.effect == Effect::Silence as i32 + 1 && self.keeps(Boss::TideFather);
                let glass = view.effect == Effect::Ember as i32 + 1
                    && (self.keeps(Boss::CinderOracle) || self.roots.kit.fireproof());
                let cover =
                    matches!(view.effect, 6 | 8 | 11) && (3..=5).any(|d| self.tile(x, y - d) != 0);

                let shelter = self.field_shelter(view, x, y);
                // Correct guards let the Quill pin a diving core and the
                // Crucible hold open a heated shell. The Mantle catches a
                // meteor before it can bury the Oracle. No passive parry.
                let sustained = deep
                    && view.answer == 1
                    && match view.effect {
                        6 | 7 => self.keeps(Boss::StormKite),
                        8 => self.keeps(Boss::KilnHeart),
                        11 => self.keeps(Boss::StarWarden),
                        _ => false,
                    };

                let a = view;
                let avoided = !a.in_danger(x, y);
                // The Star Mantle widens the perfect escape interval from
                // one third to half a second, including on old victories.
                let window = if self.keeps(Boss::StarWarden) { 30 } else { 20 };
                // An accurately timed Wire Sword strike sets up a riposte
                // during either half of this warning's live guard window.
                let prepared = a.tactics.wire_open && self.roots.kit.wire_sword();
                let guard_threshold = if prepared { 1 } else { 13 };
                let parry = !avoided && self.wild.action.guard >= guard_threshold;
                let unguarded_exit =
                    avoided && self.wild.action.guard == 0 && self.wild.action.ward == 0;
                let dodge = parry
                    || deep && avoided && a.tactics.last_danger <= window
                    || deep && unguarded_exit && a.split_cross_step(x, y);
                let safe = avoided || self.wild.action.guard > 0 || self.wild.action.ward > 0
                    || silk
                    || lens
                    || glass
                    || a.answer == 1
                    || cover
                    || shelter
                    || (a.effect == 3 && lamp);
                if !safe && matches!(a.effect, 5 | 7) {
                    let direction = if deep && a.effect == 5 {
                        // Both seas pull away from the dry interior.
                        a.x.signum() as f64
                    } else if a.effect == 5 {
                        -1.
                    } else {
                        1.
                    };
                    let steps = if !deep {
                        1
                    } else if a.boss == Boss::TideFather {
                        6
                    } else {
                        4
                    };
                    for _ in 0..self.roots.kit.push(steps) {
                        let px = self.x + 0.18 * direction;
                        if self.blocked(px, self.y) {
                            break;
                        }
                        self.x = px;
                    }
                }
                let a = self.wild.hunt.as_mut().unwrap();
                a.observe_exit(x, y, unguarded_exit);
                a.tactics.defense = if parry {
                    1 // precise shield timing
                } else if dodge {
                    2 // left the mark during the final beats
                } else if !safe {
                    3
                } else if !avoided && self.wild.action.guard > 0 {
                    4
                } else if !avoided && self.wild.action.ward > 0 {
                    5
                } else {
                    0
                };
                a.tactics.defense_ticks = if a.tactics.defense > 0 { 15 } else { 0 };
                if !avoided && self.wild.action.guard == 0 { self.wild.action.ward = 0; }
                a.tactics.dodge = dodge;
                if dodge {
                    a.cast.refund();
                }
                if !safe {
                    a.life -= 1;
                    a.echo = false;
                }
                a.hit = !safe;
                a.state = if a.life == 0 { 5 } else { 3 };
                (a.surface_in, a.timer) = if deep && safe {
                    a.opening(a.tactics.stagger || sustained || shelter || cover || silk || lens || glass || avoided)
                } else {
                    (0, 100)
                };
                a.tactics.span = a.timer;
            }
            _ => (),
        }
    }
    pub(crate) fn sky_duel(&self) -> bool {
        self.wild
            .hunt
            .as_ref()
            .is_some_and(|a| matches!(a.boss, Boss::StormKite | Boss::StarWarden))
    }
}
