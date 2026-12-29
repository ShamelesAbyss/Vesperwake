//! The waterworks is pinned to the Deep Country plan. Only an operated
//! installation costs save space. The receiver owns one transfer in flight.
use crate::{
    cataclysm::Boss,
    river_memory::{
        select_waterworks, RiverChannel, WaterworksFamily, MARL_HYDRATION_THRESHOLD,
        MARL_MAX_CAPACITY, RECIPE_SLUICE_PICK, RECIPE_WATERLINE_LAMP,
    },
    vesper_world::{VesperWorld, PLACE_READY, TILE_AIR, TILE_EARTH, TILE_MOSS, TILE_STONE},
    worldforge::world_plan::ReservationKind,
};
mod irrigation;

pub const MAX_LEAT: usize = 512;
const METER: u16 = 25;
type Point = (i32, i32);
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Leat {
    pub x: i32,
    pub y: i32,
    pub water: RiverChannel,
    pub marl: u32,
    pub grate_stock: u32,
}
impl Leat {
    // The location of the one fitted grate is also the route selector.
    // The same component cannot operate both receivers.
    fn pilot(&self, home: i32) -> Point {
        (home + (self.x - home).signum(), self.y + 1)
    }
    fn source(&self) -> (i32, i32, u8) {
        match self.water.family {
            WaterworksFamily::DrownedOrchard => (self.x + 3 * self.x.signum(), self.y, TILE_AIR),
            family => (
                self.x - 2 * self.x.signum(),
                self.y - 1,
                match family {
                    WaterworksFamily::DryEngine => TILE_EARTH,
                    WaterworksFamily::SalvagedIntake => TILE_STONE,
                    _ => TILE_AIR,
                },
            ),
        }
    }
    fn outlet(&self) -> Point {
        (self.x + self.x.signum() * 2, self.y - 1)
    }
    fn regulator(&self) -> Point {
        (self.x, self.y - 1)
    }
    pub(crate) fn append(&self, out: &mut Vec<u8>, id: [u8; 16]) {
        let body = self.water.encode();
        out.extend(*b"LET1");
        out.extend(((44 + body.len()) as u32).to_be_bytes());
        out.extend(id);
        for v in [
            self.x as u32,
            self.y as u32,
            self.marl,
            self.grate_stock,
            self.water.prev_flow_rate,
        ] {
            out.extend(v.to_be_bytes());
        }
        out.extend(body);
    }
    pub(crate) fn read(bytes: &[u8], id: [u8; 16]) -> Result<Self, &'static str> {
        if !(44..=MAX_LEAT).contains(&bytes.len()) || bytes[8..24] != id {
            return Err("foreign waterworks");
        }
        let word = |i: usize| u32::from_be_bytes(bytes[i..i + 4].try_into().unwrap());
        let mut water = RiverChannel::decode(&bytes[44..])?;
        water.prev_flow_rate = word(40);
        Ok(Self {
            x: word(24) as i32,
            y: word(28) as i32,
            marl: word(32),
            grate_stock: word(36),
            water,
        })
    }
}
impl VesperWorld {
    fn intake(&self) -> Option<Leat> {
        self.world_plan()?.reservation(ReservationKind::AqueductSpan)?;
        let s = select_waterworks(self.world_plan()?);
        Some(Leat {
            x: s.anchor_x,
            y: s.anchor_y,
            water: RiverChannel::new(s.family),
            marl: 0,
            grate_stock: 0,
        })
    }
    fn has_seal(&self) -> bool {
        self.wild
            .history
            .as_ref()
            .is_some_and(|h| h.has(Boss::FenCrown))
    }
    pub(crate) fn valid_leat(&self) -> bool {
        let Some(l) = self.roots.leat.as_ref() else {
            return true;
        };
        let Some(original) = self.intake() else {
            return false;
        };
        let c = &l.water;
        let gained = c.marl_harvested_total + 2 - c.dormant_nodules;
        let used = u32::from(c.owns_sluice_pick) + c.waterline_lamps.len() as u32;
        let matured = (c.marl_hydration_ticks / MARL_HYDRATION_THRESHOLD).min(MARL_MAX_CAPACITY);
        (l.x, l.y, c.family) == (original.x, original.y, original.water.family)
            && c.regent_claimed == c.aqueduct_restored
            && (!c.regent_claimed || self.has_seal())
            && c.marl_harvested_total + c.marl_available == matured
            && (matured == 0 || c.aqueduct_restored)
            && c.marl_recipe_learned == (c.marl_harvested_total > 0)
            && (used == 0 || c.marl_recipe_learned)
            && l.marl <= gained
            && l.marl + used == gained
            && c.tick <= self.clock_ticks as u64 / 6
            && c.prev_flow_rate <= 100
            && c.buffered_volume == 0
            && c.boundary_handoff_pending <= 100
            && c.grates.len() <= 1
            && l.grate_stock <= 1
            && c.grates.len() as u32 + l.grate_stock <= u32::from(c.owns_sluice_pick)
            && c.grates.iter().all(|(p, &r)| {
                (*p == l.regulator() || *p == l.pilot(self.home_bank())) && r == METER
            })
            && c.waterline_lamps.len() <= 1
            && c.waterline_lamps.iter().all(|&(x, y)| self.editable(x, y))
            && c.sand_plugs.iter().all(|&p| p == l.outlet())
    }
    fn home_bank(&self) -> i32 {
        self.world_plan().map_or(0, |plan| {
            if plan.watershed.is_some() {
                if let Some(site)=plan.reservation(ReservationKind::AqueductSpan) {return site.anchor_x-3*site.anchor_x.signum();}
            }
            plan.spawn_x
        })
    }
    // Regrowth must not fill a deliberately drained orchard or a pilot shaft.
    pub(crate) fn leat_cut(&self, x: i32, y: i32) -> bool {
        self.roots.leat.as_ref().is_some_and(|l| {
            (l.water.family == WaterworksFamily::DrownedOrchard
                && l.water.drain_open
                && l.source() == (x, y, TILE_AIR))
                || (l.water.owns_sluice_pick && (x, y) == (self.home_bank(), l.y))
        })
    }
    fn shaft_open(&self, l: &Leat) -> bool {
        let home = self.home_bank();
        self.tile(home, l.y) == TILE_AIR
            && self.tile(home, l.y + 1) == TILE_AIR
            && self.tile(home, l.y + 2) != TILE_AIR
            && self.tile(l.pilot(home).0, l.y + 2) != TILE_AIR
    }
    fn source_fault(&self, l: &Leat) -> bool {
        let (x, y, target) = l.source();
        self.tile(x, y) != target
    }
    fn branch_ready(&self, l: &Leat) -> bool {
        let (x, y, target) = l.source();
        if !self.reachable(x, y) {
            return false;
        }
        if self.tile(x, y) == target {
            return true;
        }
        if target == TILE_AIR {
            self.mineable_material(x, y) && self.drift_clear(x, y)
        } else {
            self.placement_check(x, y, target) == PLACE_READY
        }
    }
    // First failed cross section of the selected run. True means missing
    // support, false means obstructed headroom. A liner IS the inlet.
    fn run_fault(&self, l: &Leat, homeward: bool) -> Option<(i32, bool)> {
        let home = self.home_bank();
        let (sx, sy, liner) = l.source();
        let dir = l.x.signum();
        let a = l.x - 2 * dir;
        let b = if homeward {
            l.pilot(home).0
        } else {
            l.outlet().0
        };
        let start = if homeward { l.x } else { a };
        for x in start.min(b)..=start.max(b) {
            if self.tile(x, l.y) == TILE_AIR {
                return Some((x, true));
            }
            let allowed = if (x, l.y - 1) == (sx, sy) {
                liner
            } else {
                TILE_AIR
            };
            let t = self.tile(x, l.y - 1);
            if t != TILE_AIR && t != allowed {
                return Some((x, false));
            }
        }
        if homeward && l.water.grates.contains_key(&l.pilot(home)) {
            if !self.shaft_open(l) {
                return Some((home, false));
            }
            if self.tile(b, l.y + 1) != TILE_AIR {
                return Some((b, false));
            }
        }
        None
    }
    fn can_patch_run(&self, x: i32, y: i32) -> bool {
        if self
            .continental_cell(x, y)
            .is_some_and(|c| c.matter == crate::genesis::Matter::Water)
        {
            return false;
        }
        if self.roots.timber > 0 {
            self.reachable(x, y)
                && self.tile(x, y) == TILE_AIR
                && ((self.x - x as f64 - 0.5).abs() >= 0.78
                    || (self.y - y as f64 - 0.5).abs() >= 1.22)
        } else {
            self.placement_check(x, y, TILE_EARTH) == PLACE_READY
        }
    }
    // Pin the signal to the same clock as gravity. There is no catch-up on resume.
    pub(crate) fn river_tick(&mut self) {
        if self.clock_ticks % 6 != 0 {
            return;
        }
        let Some(mut l) = self.roots.leat.take() else {
            return;
        };
        let point = l.outlet();
        let homeward = l.water.grates.contains_key(&l.pilot(self.home_bank()));
        let primed = !self.source_fault(&l);
        let clear = primed && self.run_fault(&l, homeward).is_none();
        let c = &mut l.water;
        c.source_enabled = primed;
        if clear {
            c.sand_plugs.remove(&point);
        } else {
            c.sand_plugs.insert(point);
        }
        c.step_conduit();
        if homeward {
            c.wheel_rpm = 0;
        }
        self.roots.leat = Some(l);
    }
    fn prompt_here(&self, l: &Leat) -> bool {
        let (x, y) = l.regulator();
        if !self.reachable(x, y) || self.tile(x, y) != TILE_AIR {
            return false;
        }
        let dx = x as f64 + 0.5 - self.x;
        let dy = y as f64 + 0.5 - self.y;
        (1..10).all(|i| {
            self.tile(
                (self.x + dx * i as f64 / 10.).floor() as i32,
                (self.y + dy * i as f64 / 10.).floor() as i32,
            ) == TILE_AIR
        })
    }
    pub(crate) fn river_frame(&self, p: &mut [i32; 28]) {
        let inactive;
        let l = if let Some(l) = &self.roots.leat {
            l
        } else if let Some(s) = self.intake() {
            inactive = s;
            &inactive
        } else {
            return;
        };
        let c = &l.water;
        let ore = self
            .world_plan()
            .and_then(|a| a.reservation(ReservationKind::EarlyDiscovery))
            .map_or(0, |r| r.anchor_x);
        let (ox, oy) = l.outlet();
        let near = self.prompt_here(l);
        let seal = self.has_seal();
        let plugged = self.tile(ox, oy) != TILE_AIR;
        let supported = self.tile(ox, oy + 1) != TILE_AIR;
        let home = self.home_bank();
        let pilot = l.pilot(home);
        let routed = c.grates.contains_key(&pilot);
        let home_lamp = c.waterline_lamps.contains(&(home, l.y + 1));
        let at_home = self.reachable(pilot.0, pilot.1) && (self.x.floor() as i32 - home).abs() <= 2;
        let can_bore = self.shaft_open(l)
            && self.x.floor() as i32 == home
            && (self.y + 0.72).round() as i32 == l.y + 2
            && !self
                .continental_cell(pilot.0, pilot.1)
                .is_some_and(|v| v.matter == crate::genesis::Matter::Water)
            && (self.tile(pilot.0, pilot.1) == TILE_AIR
                || (self.tile(pilot.0, pilot.1) == TILE_EARTH
                    && self.mineable_material(pilot.0, pilot.1)
                    && self.drift_clear(pilot.0, pilot.1)));
        let fault = self.run_fault(l, routed || l.grate_stock > 0);
        let source_fault = self.source_fault(l);
        let flowing = routed
            && !source_fault
            && fault.is_none()
            && c.active_flow_rate > 0
            && c.wheel_rpm == 0;
        let first = fault.map_or(home, |v| v.0);
        let gap = fault.is_some_and(|v| v.1);
        let patch = gap && self.can_patch_run(first, l.y);
        // Two natural flakes of the EarlyDiscovery reservation. Probe at
        // most two cells, and only reveal a face that is open to the air.
        let flint_face = |y| {
            self.tile(ore, y - 1) == TILE_AIR
                && self.mineral_at(ore, y) == crate::materials::CanonicalMaterial::FlintDeposit
        };
        let flags = i32::from(near)
            | i32::from(seal) << 1
            | i32::from(c.aqueduct_restored) << 2
            | i32::from(c.gate_open) << 3
            | i32::from(c.owns_sluice_pick) << 4
            | i32::from(!c.grates.is_empty()) << 5
            | i32::from(!c.waterline_lamps.is_empty()) << 6
            | i32::from(plugged) << 7
            | i32::from(c.marl_recipe_learned) << 8
            | i32::from(!supported) << 9
            | i32::from(source_fault) << 10
            | i32::from(routed) << 11
            | i32::from(at_home) << 12
            | i32::from(gap) << 13
            | i32::from(l.grate_stock > 0) << 14
            | i32::from(home_lamp) << 15
            | i32::from(flowing) << 16
            | i32::from(fault.is_some() && !gap) << 17
            | i32::from(can_bore) << 18
            | i32::from(c.drain_open) << 19
            | i32::from(patch) << 20
            | i32::from(flint_face(l.y)) << 21
            | i32::from(flint_face(l.y + 1)) << 22
            // Bit 23 indicates bank cultivation exists in this world. The
            // actual root and harvest quote remain on IRG1 and Grove.
            | i32::from(self.terrain_version() == crate::worldforge::watershed::UNIFIED) << 23
            | (first << 24);
        p[9] = c.family as i32;
        p[10] = flags;
        p[13] = c.stored_volume as i32;
        p[14] = i32::from(c.wheel_rpm);
        p[15] = l.x;
        p[16] = l.y;
        p[17] = self.x.floor() as i32;
        p[18] = c.marl_available as i32;
        p[19] = l.marl as i32;
        p[20] = c.dormant_nodules as i32;
        p[21] = ore;
        p[22] = self.flint;
        p[23] = i32::from(self.tool_tier);
        if let Some(&(x, y)) = c.waterline_lamps.first() {
            p[24] = x;
            p[25] = y;
        }
        p[26] = c.tick as i32;
        p[27] = c.boundary_handoff_pending as i32;
        if self.flint >= 2 && self.tool_tier == 0 && self.inventory[TILE_STONE as usize] > 0 {
            p[5] = 204;
        } else if self.copper >= 3 && self.tool_tier < 2 && self.inventory[TILE_STONE as usize] >= 2
        {
            p[5] = 205;
        }
        if near {
            p[3] = if (!c.drain_open || source_fault)
                && c.family != WaterworksFamily::HighLeat
                && self.branch_ready(l)
            {
                match c.family {
                    WaterworksFamily::DrownedOrchard => 201,
                    WaterworksFamily::DryEngine => 202,
                    _ => 203,
                }
            } else if c.gate_open {
                191
            } else if !c.drain_open || source_fault {
                0
            } else {
                190
            };
            if seal && !c.aqueduct_restored {
                p[4] = 192
            } else if !routed && (c.marl_available > 0 || c.dormant_nodules > 0) {
                p[4] = 193
            }
            if c.owns_sluice_pick && !routed {
                p[5] = if !c.grates.is_empty() {
                    196
                } else if l.grate_stock > 0 || self.inventory[TILE_EARTH as usize] > 0 {
                    195
                } else {
                    0
                };
            }
            if !routed && self.reachable(ox, oy) {
                if plugged && self.mineable_material(ox, oy) && self.drift_clear(ox, oy) {
                    p[6] = 199
                } else if supported && self.placement_check(ox, oy, TILE_EARTH) == PLACE_READY {
                    p[6] = 198
                } else if !supported && self.placement_check(ox, oy + 1, TILE_EARTH) == PLACE_READY
                {
                    p[6] = 200
                }
            }
        }
        if c.marl_recipe_learned && l.marl > 0 {
            if !c.owns_sluice_pick && self.tool_tier > 0 && self.inventory[TILE_STONE as usize] > 0
            {
                p[5] = 194
            }
            if c.waterline_lamps.is_empty()
                && self.inventory[TILE_EARTH as usize] > 0
                && self.tile(p[17], self.y.floor() as i32) == TILE_AIR
            {
                p[6] = 197
            }
        }
        if at_home && c.owns_sluice_pick {
            if routed {
                p[3] = 207;
                if flowing && home_lamp && c.marl_available > 0 {
                    p[4] = 193
                }
            } else if l.grate_stock > 0 && can_bore {
                p[3] = 206;
            }
            if (routed || l.grate_stock > 0)
                && can_bore
                && !home_lamp
                && !c.waterline_lamps.is_empty()
            {
                p[6] = 208
            }
        }
        if patch && p[6] != 200 {
            p[6] = 209
        }
    }
    pub(crate) fn river_use(&mut self, v: i32) -> bool {
        if v == 204 {
            return self.craft_mineral_tool(crate::vesper_world::RECIPE_FLINT_KNIFE);
        }
        if v == 205 {
            return self.craft_mineral_tool(crate::vesper_world::RECIPE_COPPER_PICK);
        }
        let active = self.roots.leat.is_some();
        let Some(mut l) = self.roots.leat.take().or_else(|| self.intake()) else {
            return false;
        };
        let (x, y) = l.regulator();
        let (ox, oy) = l.outlet();
        let home = self.home_bank();
        let pilot = l.pilot(home);
        let (sx, sy, target) = l.source();
        let fault = self.run_fault(&l, l.water.grates.contains_key(&pilot) || l.grate_stock > 0);
        let c = &mut l.water;
        let ok = match v {
            190 | 201..=203 => {
                let ready = if self.tile(sx, sy) == target {
                    true
                } else if v == 201 {
                    self.mine_material(sx, sy)
                } else if matches!(v, 202 | 203) && self.change_tile(sx, sy, target) {
                    self.inventory[target as usize] -= 1;
                    true
                } else {
                    false
                };
                if ready {
                    c.drain_open = true;
                    c.gate_open = true;
                }
                ready
            }
            191 => {
                c.gate_open = false;
                true
            }
            192 => {
                c.regent_claimed = true;
                c.aqueduct_restored = true;
                self.terrain_epoch += 1;
                true
            }
            193 => {
                let took = c.harvest_marl();
                if took {
                    l.marl += 1
                };
                took
            }
            194 | 197 => {
                let recipe = if v == 194 {
                    RECIPE_SLUICE_PICK
                } else {
                    RECIPE_WATERLINE_LAMP
                };
                if recipe == RECIPE_SLUICE_PICK {
                    c.owns_sluice_pick = true;
                    self.inventory[TILE_STONE as usize] -= 1;
                } else {
                    c.waterline_lamps
                        .push((self.x.floor() as i32, self.y.floor() as i32));
                    self.inventory[TILE_EARTH as usize] -= 1;
                }
                l.marl -= 1;
                true
            }
            195 => {
                let put = c.install_grate(x, y, METER, false).is_ok();
                if put {
                    if l.grate_stock != 0 {
                        l.grate_stock -= 1
                    } else {
                        self.inventory[TILE_EARTH as usize] -= 1
                    }
                }
                put
            }
            196 => {
                let took = c.remove_grate(x, y).is_ok();
                if took {
                    l.grate_stock += 1
                }
                took
            }
            198 | 200 => {
                let placed = self.change_tile(ox, oy + i32::from(v == 200), TILE_EARTH);
                if placed {
                    self.inventory[TILE_EARTH as usize] -= 1;
                }
                placed
            }
            199 => self.mine_material(ox, oy),
            206 => {
                let (px, py) = pilot;
                let put = l.grate_stock == 1
                    && c.grates.is_empty()
                    && c.owns_sluice_pick
                    && (self.tile(px, py) == TILE_AIR || self.mine_material(px, py))
                    && c.install_grate(px, py, METER, false).is_ok();
                if put {
                    // Re-seat the previous wheel packet in the tank. It must
                    // never arrive as a 100-unit burst in a 25-unit pilot.
                    c.stored_volume += std::mem::take(&mut c.boundary_handoff_pending);
                    l.grate_stock -= 1
                }
                put
            }
            207 => {
                let took = c.remove_grate(pilot.0, pilot.1).is_ok();
                if took {
                    l.grate_stock += 1
                }
                took
            }
            208 => {
                c.waterline_lamps[0] = (home, l.y + 1);
                true
            }
            209 => fault.is_some_and(|(x, gap)| {
                let wood = self.roots.timber > 0;
                if !gap
                    || !self.can_patch_run(x, l.y)
                    || !self.change_tile(x, l.y, if wood { TILE_MOSS } else { TILE_EARTH })
                {
                    return false;
                }
                if wood {
                    self.roots.timber -= 1
                } else {
                    self.inventory[TILE_EARTH as usize] -= 1
                }
                true
            }),
            _ => false,
        };
        if ok || active {
            self.roots.leat = Some(l);
        }
        ok
    }
}
