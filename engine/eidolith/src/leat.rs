//! The waterworks is pinned to the Deep Country plan. Only an operated
//! installation costs save space. The receiver owns one transfer in flight.
use crate::{
    cataclysm::Boss,
    river_memory::{
        select_waterworks, RiverChannel, WaterworksFamily, MARL_HYDRATION_THRESHOLD,
        MARL_MAX_CAPACITY, RECIPE_SLUICE_PICK, RECIPE_WATERLINE_LAMP,
    },
    vesper_world::{VesperWorld, PLACE_READY, TILE_AIR, TILE_EARTH, TILE_STONE},
    worldforge::world_plan::ReservationKind,
};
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
            && c.grates
                .iter()
                .all(|(p, &r)| *p == l.regulator() && r == METER)
            && c.waterline_lamps.len() <= 1
            && c.waterline_lamps.iter().all(|&(x, y)| self.editable(x, y))
            && c.sand_plugs.iter().all(|&p| p == l.outlet())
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
        let c = &mut l.water;
        let clear =
            self.tile(point.0, point.1) == TILE_AIR && self.tile(point.0, point.1 + 1) != TILE_AIR;
        if clear {
            c.sand_plugs.remove(&point);
        } else {
            c.sand_plugs.insert(point);
        }
        c.step_conduit();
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
        let flags = i32::from(near)
            | i32::from(seal) << 1
            | i32::from(c.aqueduct_restored) << 2
            | i32::from(c.gate_open) << 3
            | i32::from(c.owns_sluice_pick) << 4
            | i32::from(!c.grates.is_empty()) << 5
            | i32::from(!c.waterline_lamps.is_empty()) << 6
            | i32::from(plugged) << 7
            | i32::from(c.marl_recipe_learned) << 8
            | i32::from(!supported) << 9;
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
            p[3] = if c.gate_open {
                191
            } else if !c.drain_open {
                match c.family {
                    WaterworksFamily::DrownedOrchard => 201,
                    WaterworksFamily::DryEngine => 202,
                    _ => 203,
                }
            } else {
                190
            };
            if seal && !c.aqueduct_restored {
                p[4] = 192
            } else if c.marl_available > 0 || c.dormant_nodules > 0 {
                p[4] = 193
            }
            if c.owns_sluice_pick {
                p[5] = if !c.grates.is_empty() {
                    196
                } else if l.grate_stock > 0 || self.inventory[TILE_EARTH as usize] > 0 {
                    195
                } else {
                    0
                };
            }
            if self.reachable(ox, oy) {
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
        let c = &mut l.water;
        let ok = match v {
            190 | 201..=203 => {
                c.drain_open = true;
                c.gate_open = true;
                true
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
            _ => false,
        };
        if ok || active {
            self.roots.leat = Some(l);
        }
        ok
    }
}
