//! Immutable site plans on WorldForge. No new save fields or terrain overlays.
//! An excavated opening, a braced vane and a lamp are ordinary VPC1 edits.
mod belfry;
use crate::{
    genesis::Matter,
    vesper_world::*,
    worldforge::{terrain::TerrainProfile, WorldKey},
};

// An airborne Catch is pressed on one presented TRL1 frame and released on
// another. The player may rise several rows over the same paid ring. Bind
// this one offer to the route and time instead of the changing foot row.
const CATCH_TAP_TICKS: i64 = HZ / 4;

fn catch_revision(f: &[i32; 28], epoch: i64, tick: i64) -> u32 {
    let mut scope = epoch as u32;
    for word in [f[3], f[4], f[20], f[21], f[22], f[24]] {
        scope = scope.rotate_left(7).wrapping_mul(19349663) ^ word as u32;
    }
    (scope ^ (tick as u32).wrapping_mul(0x9e37_79b9)) & 0x7fff_ffff
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Ruin {
    pub kind: i32,
    pub x: i32,
    pub y: i32,
    pub seat: i32,
    pub detail: i32,
}
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Plan(pub [Option<Ruin>; 3]);

// A fixed search budget per world, independent of map area and visit order.
// First generous three-column hollow (not a pocket in a single wall).
fn plan(w: &VesperWorld, key: WorldKey) -> Plan {
    if let Some(p) = w.world_plan().filter(|p|p.watershed.is_some()) {
        return watershed_ruins(w,p);
    }
    let mut ridge = None;
    let mut score = 1;
    let mut cave = None;
    let mut coast = None;
    let profile = TerrainProfile::new(key);
    for x in 14..=86 {
        let y = w.surface(x);
        let drop = w.surface(x - 9) - y;
        let left = w.surface(x - 1);
        if drop > score
            && (left - y).abs() <= 1
            && w.surface(x + 4) >= y - 1
            && w.natural(x, y - 2) == 0
            && w.natural(x - 1, left - 1) == 0
        {
            score = drop;
            ridge = Some(Ruin {
                kind: 1,
                x,
                y,
                seat: left - 1,
                detail: drop,
            });
        }
    }
    'scan: for i in 14..=95 {
        let x = -i;
        let y = w.surface(x);
        for d in 9..=17 {
            if w.natural(x, y + d) != 0 {
                continue;
            }
            // Require an unbroken normal bore to a walkable gallery.
            for t in d + 1..=d + 7 {
                if w.natural(x, y + t) != 0 {
                    if t >= d + 2 && (d..t).all(|j| (-1..=1).all(|s| w.natural(x + s, y + j) == 0))
                    {
                        cave = Some(Ruin {
                            kind: 2,
                            x,
                            y,
                            seat: y + t,
                            detail: d,
                        });
                        break 'scan;
                    }
                    break;
                }
            }
            break;
        }
    }
    let edge = key.size.dimensions().0 / 2;
    let margin = (edge / 16).clamp(24, 128);
    let offset = profile.column(0).unwrap().surface_y - 8;
    for x in edge * 3 / 4 - margin..=edge * 3 / 4 + margin {
        let y = w.surface(x);
        let sea = profile.column(x).unwrap().sea_y - offset;
        if !(2..=6).contains(&(y - sea)) || (w.surface(x - 1) - y).abs() > 1 {
            continue;
        }
        let wet = |xx, yy| {
            w.continental_cell(xx, yy)
                .is_some_and(|c| c.matter == Matter::Water)
        };
        if wet(x, sea)
            && wet(x + 1, sea)
            && wet(x - 1, sea)
            && w.natural(x - 1, w.surface(x - 1)) == TILE_EARTH
        {
            coast = Some(Ruin {
                kind: 3,
                x,
                y,
                seat: w.surface(x - 1) - 1,
                detail: sea,
            });
            break;
        }
    }
    Plan([ridge, cave, coast])
}

// TRL1 assigns one persistent identity to each mechanism. Rank valid
// candidates across both shores and all inland basins, never by distance
// to the Surveyor. Limit deep probes independently of continental area.
fn watershed_ruins(w:&VesperWorld, plan:&crate::worldforge::world_plan::WorldPlan)->Plan {
    let land=plan.watershed.as_ref().unwrap();
    if let Some(atlas)=&land.atlas {
        let offset=plan.y_offset;
        let (x,y)=atlas.bell;
        let ridge=Ruin{kind:1,x,y:y-offset,seat:y-1-offset,detail:w.surface(x+5)+offset-y};
        let (x,y)=atlas.entrance;
        let seat=atlas.places[7].1;
        let stair=Ruin{kind:2,x,y:y-offset,seat:seat-offset,detail:seat-y-3};
        let (x,y)=atlas.beacon;
        let beacon=Ruin{kind:3,x,y:y-offset,seat:y-1-offset,detail:plan.sea_y-offset};
        return Plan([Some(ridge),Some(stair),Some(beacon)]);
    }
    let mut picked=[None;3];
    let mut ranks=[0;3];
    let mut put=|r:Ruin| {
        let index=r.kind as usize-1;
        let score=land.priority(230+index as u64,r.x,r.y);
        if picked[index].is_none() || score>ranks[index] {
            ranks[index]=score;
            picked[index]=Some(r);
        }
    };
    let half=plan.width/2;
    let stride=(plan.width/1024).max(1);
    let sea=plan.sea_y-plan.y_offset;
    for base in (-half..half).step_by(stride as usize) {
        let x=base+(land.priority(229,base,0)%stride as u64)as i32;
        if x.abs()>=half-6 || plan.reservations.iter().any(|r| (r.left-4..=r.right+4).contains(&x)) { continue; }
        let y=w.surface(x);
        let left=w.surface(x-1);
        let solid=|a,b|!matches!(w.natural(a,b),TILE_AIR|TILE_BEDROCK);
        let dry=|a,b|w.continental_cell(a,b).is_some_and(|c|c.matter==Matter::Air);
        if (2..=6).contains(&(y-sea)) && (left-y).abs()<=1 &&
            (-1..=1).all(|i|w.continental_cell(x+i,sea).is_some_and(|c|c.matter==Matter::Water) && solid(x+i,w.surface(x+i))) &&
            w.natural(x-1,left)==TILE_EARTH {
            put(Ruin{kind:3,x,y,seat:left-1,detail:sea});
            continue;
        }
        if !(-1..=1).all(|i| {
            let a=x+i; let b=w.surface(a);
            b.abs_diff(y)<=1 && solid(a,b) && dry(a,b-1) && dry(a,b-2)
        }) {continue;}
        let drop=(w.surface(x-5).max(w.surface(x+5))-y).max(0);
        if drop>=3 {
            put(Ruin{kind:1,x,y,seat:left-1,detail:drop});
            continue;
        }
        // A collapsed survey room needs an intact dry lintel, a clear bay
        // and three supported standing positions. Leave the roof mineable.
        if land.priority(232,x,y)&3!=0 {continue;}
        for d in 7..=20 {
            if !dry(x,y+d) {continue;}
            if !(0..d).all(|j|solid(x,y+j)) {break;}
            for t in d+2..=d+7 {
                if (-1..=1).all(|i|solid(x+i,y+t) && (d..t).all(|j|dry(x+i,y+j))) {
                    put(Ruin{kind:2,x,y,seat:y+t,detail:d});
                    break;
                }
            }
            break;
        }
    }
    // No chamber underneath a tower and no mooring through its foundation.
    if let [Some(tower),Some(room),_]=picked {
        if tower.x.abs_diff(room.x)<5 {picked[1]=None;}
    }
    Plan(picked)
}

impl VesperWorld {
    pub fn ruins(&self) -> Option<&Plan> {
        let key = self.continental_key()?;
        Some(self.routes.get_or_init(|| plan(self, key)))
    }
    // Single TRL1 habitat index for the published field and native score.
    pub(crate) fn field_region(&self, here:i32, foot:i32,
        biome:crate::worldforge::world_plan::UndergroundBiomeId) -> i32 {
        use crate::genesis::Habitat::*;
        use crate::worldforge::world_plan::UndergroundBiomeId;
        match biome {
            UndergroundBiomeId::FloodedClayChambers => 21,
            UndergroundBiomeId::UnstableSandGalleries => 22,
            UndergroundBiomeId::DeepCrystalShale => 23,
            UndergroundBiomeId::None => self
                .height_climate(here, foot)
                .map_or(0, |habitat| match habitat {
                    Lanternfen => 1,
                    Windgrass => 2,
                    Cloudpine => 3,
                    Rimepeak => 4,
                    Sunscar => 5,
                    VitrialSteppe => 6,
                    Dreadtide => 7,
                    AuroralSea => 8,
                    Rootlands => 9,
                    Sporewood => 10,
                    HollowDeeps => 11,
                    CrystalVault => 12,
                    BuriedAges => 13,
                    AbyssalCrust => 14,
                    Infernum => 15,
                    Cloudgardens => 16,
                    ZephyrIsles => 17,
                    EmpyreanCities => 18,
                    Thunderwreath => 19,
                    AstralFrontier => 20,
                }),
        }
    }

    // The original road packet stays completely dark on Continental. Only the
    // versioned field adapter dispatches its disjoint set of verbs (60..79).
    pub fn field_frame(&self) -> [i32; 28] {
        let Some(p) = self.ruins() else {
            return self.road_frame();
        };
        let mut f = [0; 28];
        f[27] = 0x54524c31;
        let here = self.x.floor() as i32;
        let foot = (self.y + 0.72).round() as i32;
        use crate::worldforge::world_plan::UndergroundBiomeId;
        let deep = self.deep_cell_meta(here, foot);
        f[16] = self.surface(here);
        f[25] = deep.background as i32;
        f[26] = deep.hazard as i32;
        f[10] = self.field_region(here, foot, deep.biome);
        let Some(s) = p.0.iter().flatten().min_by_key(|r| (r.x - here).abs()) else {
            return f;
        };
        // Only a C4 ridge can have a companion ruin in the sky.
        let landing = self.sky_landing(p, here, foot);
        let upper = landing.filter(|r| foot <= r.y + 10);
        let route = upper.and_then(|first| self.sky_route(first, here, foot));
        let upper = route.map(|(origin, ..)| origin).or(upper);
        let s = upper.as_ref().unwrap_or(s);
        if self.watershed_rules() && here.abs_diff(s.x)>12 {return f;}
        let x = s.x;
        let y = s.y;
        let near = here == x && (self.x - (x as f64 + 0.5)).abs() < 0.31;
        let below = foot - y;
        let on_top = self.is_grounded() && foot == y;
        let socket = self.tile(x - 1, s.seat);
        let paid = match s.kind {
            1 => matches!(socket, TILE_MOSS | TILE_EARTH | TILE_STONE),
            2 => self.owns_mossbound_pick,
            _ => socket == TILE_LUMEN,
        };
        let phase = (self.clock_ticks % 240) as i32;
        let mat = (1..=3).find(|&i| self.inventory[i] > 0).unwrap_or(0);
        let sw = self.surface(x + 2);
        let intact = self.tile(x, y) != 0 && self.tile(x - 1, s.seat + 1) != 0
            && (upper.is_none() || (-1..=1).all(|i| self.tile(x+i,y)==TILE_STONE));
        f[2] = s.kind;
        f[3] = x;
        f[4] = y;
        f[5] = s.seat;
        f[6] = s.detail;
        f[7] = i32::from(paid);
        f[8] = x - here;
        f[9] = below;
        f[11] = mat as i32;
        f[12] = sw;
        f[13] = i32::from(intact);
        f[14] = self.inventory[4];
        f[15] = self.inventory[2];

        f[17] = p.0[2].map_or(0, |sea| sea.x - here);
        f[18] = p.0[1].map_or(0, |c| c.x - here);
        f[19] = p.0[0].map_or(0, |r| r.x - here);
        if self.watershed_rules() {
            for dx in &mut f[17..=19] { if dx.unsigned_abs()>12 { *dx=0; } }
        }
        // 14 columns clipped to the real sea surface, never a rendered inland river.
        if s.kind == 3 && (here - x).abs() < 32 {
            for i in 0..=6 {
                let xx = x + i * 2 - 6;
                f[20 + i as usize] = (self.surface(xx) - s.detail).clamp(0, 255)
                    | ((self.surface(xx + 1) - s.detail).clamp(0, 255) << 8);
            }
        }
        // Keep Deep Country underground background/hazard IDs authoritative whenever underground.
        if deep.biome != UndergroundBiomeId::None {
            f[25] = deep.background as i32;
            f[26] = deep.hazard as i32;
        }
        if s.kind == 1 {
            self.publish_belfry(&mut f, upper.is_some(), landing);
            if let Some((_, tier, tx, ty)) = route {
                // TRL1 kind 1 only. The fifth shelf is a destination.
                f[21] = tx;
                f[22] = ty;
                f[24] = tier;
                // HIGH with a real next shelf only. Preserve the original
                // height in the low 16 bits. The high word is a draw receipt,
                // never an offer to use the next bell from this platform.
                if tier < 5 && foot.abs_diff(ty) <= 80 {
                    let sound = (-1..=1).all(|dx| self.tile(tx + dx, ty) == TILE_STONE);
                    let fitted = tier < 4 && matches!(
                        self.tile(tx - 1, ty - 1), TILE_MOSS | TILE_EARTH | TILE_STONE
                    );
                    f[6] |= (4 + 2 * i32::from(sound) + i32::from(fitted)) << 16;
                }
                Self::aim_gust(&mut f);
            }
        }
        let lane = s.kind == 2 && near && below >= 1 && foot <= s.seat + 1;
        let animal = self.wild.animals[(s.kind - 1) as usize];
        // A disturbed animal holds the opening until it settles. Absent actors never gate progress.
        let open = upper.is_some() || !animal.awake || (animal.intent != 3 && (104..192).contains(&phase));
        f[0] = if self.lift_ticks > 0 {
            69
        } else if !near || (s.kind == 1 && f[24] == 5) {
            60
        } else if lane && (self.is_grounded() && (foot >= s.seat || below >= s.detail)) {
            if !paid && foot == s.seat && self.is_grounded() && self.tile(x, foot) != 0 {
                if open {
                    66
                } else {
                    67
                }
            } else if self.vy >= -0.10 && !self.blocked(self.x, self.y - 0.24) {
                68
            } else {
                69
            }
        } else if s.kind == 2
            && self.is_grounded()
            && (0..s.detail).contains(&below)
            && self.tile(x, foot) != 0
            && self.tile(x, foot) < TILE_BEDROCK
        {
            if self.inventory[self.tile(x, foot) as usize] >= MAX_EDITS as i32 {
                76
            } else {
                65
            }
        } else if s.kind == 1 && paid && intact && !self.is_grounded()
            && belfry::relay(&f) && !self.blocked(self.x,self.y-0.31) {
            64
        } else if !on_top || s.kind == 2 {
            60
        } else if !intact {
            75
        } else if paid {
            if s.kind == 1 {
                64
            } else if self.watershed_rules() && s.kind == 3
                && (4..=6).contains(&(y - s.detail))
                && (1..=y - s.detail + 2).all(|dy| !self.blocked(self.x, self.y - f64::from(dy)))
            {
                // The Atlas beacon stands three columns offshore. Its paid
                // line lifts a diver high enough to steer back to the bank.
                68
            } else {
                74
            }
        } else if socket != 0 {
            75
        } else if self.placement_overlaps_body(x - 1, s.seat) {
            // Inside the interaction radius, the player's western edge may
            // still cross the empty socket. Ask them to center before paying.
            60
        } else if s.kind == 1 {
            if mat == 0 {
                if upper.is_none() && (sw - y).abs() <= 2 && (1..=3).contains(&self.tile(x + 2, sw)) {
                    61
                } else {
                    77
                }
            } else if open {
                63
            } else {
                62
            }
        } else if self.inventory[2] < 1 {
            if self.tile(x + 2, sw) == TILE_EARTH && (sw - y).abs() <= 2 {
                70
            } else {
                78
            }
        } else if self.inventory[4] > MAX_EDITS as i32 - 2 {
            76
        } else if open {
            72
        } else {
            71
        };
        f[1] = if f[0] == 64 && belfry::relay(&f) {
            catch_revision(&f, self.terrain_epoch, self.clock_ticks) as i32
        } else {
            (x.wrapping_mul(73856093)
                ^ (self.terrain_epoch as i32).wrapping_mul(19349663)
                ^ foot.wrapping_mul(17)
                ^ f[0])
                & 0x7fffffff
        };
        f
    }
    pub fn trail_use(&mut self, sid: u64, rev: u32, verb: i32) -> bool {
        if sid != self.world_session_id
            || self.qa_force_reject_edits
            || self.bell.view.site.is_some()
            || self.continental_key().is_none()
        {
            return false;
        }
        if matches!(verb,63 | 64) && (self.wild.hunt.is_some() || self.roots.hearth.hp <= 0) {
            return false;
        }
        let f = self.field_frame();
        if f[0] != verb {
            return false;
        }
        // Live 64 still requires a clear, centred, intact, paid crossing
        // outside the active gust. Use the current pose for its duration.
        if f[1] as u32 != rev {
            let fresh_catch = verb == 64
                && belfry::relay(&f)
                && (1..=CATCH_TAP_TICKS.min(self.clock_ticks)).any(|age| {
                    catch_revision(&f, self.terrain_epoch, self.clock_ticks - age) == rev
                });
            if !fresh_catch {
                return false;
            }
        }
        let x = f[3];
        match verb {
            61 | 65 | 70 => {
                let (a, b) = if verb == 65 {
                    (x, f[4] + f[9])
                } else {
                    (x + 2, f[12])
                };
                let t = self.tile(a, b) as usize;
                if !self.reachable(a, b)
                    || t == 0
                    || t >= 5
                    || self.inventory[t] >= MAX_EDITS as i32
                    || !self.change_tile(a, b, 0)
                {
                    return false;
                }
                self.inventory[t] += 1;
                self.cancel_mining();
            }
            63 | 72 => {
                let material = if verb == 63 { f[11] as u8 } else { TILE_EARTH };
                let tile = if verb == 63 { material } else { TILE_LUMEN };
                // The beacon spends earth and creates Lumen. A vane spends
                // the actual block, so use full placement admission for it.
                if self.placement_overlaps_body(x - 1, f[5])
                    || (verb == 63 && self.placement_check(x - 1, f[5], tile) != PLACE_READY)
                    || !self.reachable(x - 1, f[5])
                    || !self.change_tile(x - 1, f[5], tile)
                {
                    return false;
                }
                self.inventory[material as usize] -= 1;
                if verb == 72 {
                    self.inventory[4] += 2;
                }
            }
            66 => self.owns_mossbound_pick = true,
            64 | 68 => {
                self.lift_ticks = if verb == 64 {
                    belfry::ride(&f)
                } else if f[2] == 3 {
                    // Leave steering with the player. step_tick sweeps all
                    // four substeps, including edits added during the ride.
                    (((f[4] - f[6] + 2) * 10 + 2) / 3).clamp(1, 30) as u8
                } else {
                    ((f[9] * 10 + 2) / 3).clamp(1, 90) as u8
                };
                self.vy = -0.30;
                self.grounded_last_tick = false;
            }
            _ => return false,
        }
        true
    }
}
