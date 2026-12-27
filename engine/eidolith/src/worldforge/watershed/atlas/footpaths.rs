// SPDX-License-Identifier: Apache-2.0
//! Exercise published clues as well as exact-address routes. Use the same
//! movement, jump and gated edits as the game. No teleporting, seeded
//! inventory, state edits or awarded victories.
use super::*;
use crate::{
    genesis::Size,
    vesper_world::{VesperWorld, PLACE_READY, TILE_AIR},
};

// The full coordinate-directed matrix keeps its fast edit controls. Public
// expeditions below hold the pick once per physics tick, including on cliffs.
struct Hike<const HELD: bool = false> {
    w: VesperWorld,
    sid: u64,
    event: u64,
    limit: u32,
    steps: u32,
    jumps: u32,
    dug: u32,
    placed: u32,
}

impl<const HELD: bool> Hike<HELD> {
    fn step(&mut self, axis: f64, jump: bool) {
        self.w.step_tick(axis, jump);
        self.steps += 1;
        self.jumps += u32::from(jump);
        assert!(
            self.steps < self.limit && !self.w.blocked(self.w.x, self.w.y),
            "blocked {} {} grounded {} hp {} vy {} stock {:?} steps {}",
            self.w.x,
            self.w.y,
            self.w.is_grounded(),
            self.w.roots_frame(1)[7],
            self.w.vy,
            self.w.inventory,
            self.steps
        );
    }
    fn floor(&self) -> i32 {
        (self.w.y + 0.72).round() as i32
    }
    fn col(&self) -> i32 {
        self.w.x.floor() as i32
    }
    fn mine(&mut self, x: i32, y: i32) -> bool {
        if !HELD {
            self.event += 1;
            let ok = self.w.mine(self.sid, self.event, x, y);
            self.dug += u32::from(ok);
            return ok;
        }
        self.hold_pick(x, y, false)
    }
    fn hold_pick(&mut self, x: i32, y: i32, jump_on_break: bool) -> bool {
        use crate::vesper_world::{MINE_MINED, MINE_WORKING};
        let ticks = self.w.required_mining_ticks(self.w.tile(x, y));
        for tick in 1..=ticks {
            self.step(0., jump_on_break && tick == ticks);
            self.event += 1;
            match self.w.work_mine(self.sid, self.event, x, y) {
                MINE_WORKING => assert!(tick < ticks),
                MINE_MINED => {
                    assert_eq!(tick, ticks, "early strike at {x},{y}");
                    assert_eq!(self.w.tile(x, y), TILE_AIR);
                    self.dug += 1;
                    return true;
                }
                _ => return false,
            }
        }
        false
    }
    fn build(&mut self, x: i32, y: i32) -> bool {
        for tile in [3, 2, 1, 4] {
            self.event += 1;
            if self.w.place(self.sid, self.event, x, y, tile) == PLACE_READY {
                self.placed += 1;
                return true;
            }
        }
        false
    }
    fn rest(&mut self) {
        for _ in 0..12_000 {
            if self.w.is_grounded() {
                return;
            }
            self.step(0., false);
        }
        panic!("No footing at {},{}", self.w.x, self.w.y);
    }
    fn climb(&mut self, lip: i32) -> bool {
        self.rest();
        let x = self.col();
        let y = self.floor();
        self.step(0., false);
        let up = (y - lip).min(2);
        if self.w.inventory.iter().sum::<i32>() == 0 {
            // Take a few loose blocks within reach on either shoulder.
            for dx in [1, -1, 2, -2, 3, -3, 4, -4] {
                for dy in [0, -1, -2, 1, -3, 2, -4] {
                    self.mine(x + dx, y + dy);
                    if self.w.inventory.iter().sum::<i32>() >= 4 {
                        break;
                    }
                }
                if self.w.inventory.iter().sum::<i32>() >= 4 {
                    break;
                }
            }
        }
        if HELD && self.w.inventory.iter().sum::<i32>() == 0 {
            // Out of stock on a temporary pillar. Start the jump on the
            // final pick stroke, while the support still holds our weight.
            // If there is no safe support to reclaim, follow the cave lip.
            if self.w.natural(x, y) != TILE_AIR || self.w.flowing(x, y - up) {
                return false;
            }
            assert!(self.hold_pick(x, y, true), "last foothold {x} {y}");
        } else {
            self.step(0., true);
        }
        for _ in 0..17 {
            if self.w.y + 0.72 < f64::from(y - up) {
                // Reuse a temporary foothold when scaling a tall face.
                // Never mine native rock out from under the landing.
                let recover = self.w.edits.get(&(x, y)).is_some_and(|&t| t != TILE_AIR)
                    && self.w.natural(x, y) == TILE_AIR
                    && !self.w.flowing(x, y - up);
                if recover && !HELD {
                    assert!(self.mine(x, y));
                }
                if !self.build(x, y - up) {
                    assert!(
                        self.w.flowing(x, y - up),
                        "no foothold {x} {} edits {} {:?}",
                        y - up,
                        self.w.edits.len(),
                        self.w.inventory
                    );
                    self.rest();
                    return false;
                }
                self.rest();
                assert_eq!(self.floor(), y - up);
                // A held strike cannot reclaim the lower block in mid-jump.
                // Put the next step down first and recover from firm footing.
                if recover && HELD {
                    // A moving face can become blocked before the second
                    // foothold lands. Leave it, earn fresh material nearby
                    // if needed. Only MINE_MINED contributes any stock.
                    self.mine(x, y);
                }
                return true;
            }
            self.step(0., false);
        }
        panic!(
            "low roof {x} {y}, edits {} stock {:?}",
            self.w.edits.len(),
            self.w.inventory
        );
    }
    fn cut_step(&mut self, next: i32, floor: i32) {
        for up in 2..=4 {
            if self.w.tile(next, floor - up) != TILE_AIR {
                assert!(self.mine(next, floor - up), "wet bank {next} {floor}");
            }
        }
    }
    fn walk(&mut self, x: i32) {
        let target = f64::from(x) + 0.5;
        let mut first = None;
        let mut previous = None;
        for _ in 0..self.limit {
            let col = self.col();
            if col.abs_diff(x) <= 128 && previous != Some(col) {
                previous = Some(col);
                let h = self.w.roots_frame(119);
                if let Some(slot) = (0..9).find(|&s| h[1] & (1 << s) != 0 && h[4 + 2*s] == x) {
                    let pose = (slot, h[5 + 2*slot], (h[3] >> (3*slot)) & 7);
                    if let Some(old) = first {
                        assert_eq!(old,pose,"landmark moved while walking");
                    } else {
                        println!("SIGHT slot={slot} at={col} goal={x} variant={} discovered={}",pose.2,h[24] & (1<<slot)!=0);
                        first = Some(pose);
                    }
                    assert_eq!(h[25] & (1 << slot) != 0, x < col);
                    if h[24] & (1 << slot) == 0 {
                        assert_eq!(&self.w.roots_frame(98)[3+2*slot..5+2*slot], &[0,0]);
                    }
                } else {
                    assert!(first.is_none(),"destination dropped out of a visible approach");
                }
            }
            let delta = target - self.w.x;
            if delta.abs() < 0.07 {
                self.rest();
                return;
            }
            let axis = delta.signum();
            let next = self.col() + axis as i32;
            let floor = self.floor();
            let before = self.w.x;
            self.step(axis, false);
            if self.w.x != before || !self.w.is_grounded() {
                continue;
            }
            // Keep enough headroom to jump back out of a cut.
            for up in 3..=4 {
                if self.w.tile(self.col(), floor - up) != TILE_AIR {
                    assert!(
                        self.mine(self.col(), floor - up),
                        "roof {} {} edits {} stock {:?}",
                        self.col(),
                        floor - up,
                        self.w.edits.len(),
                        self.w.inventory
                    );
                }
            }
            // Follow the upper contour at cliffs instead of tunnelling
            // below the landmarks. Use stone from the wall for a foothold.
            if (3..=4).any(|up| self.w.tile(next, floor - up) != TILE_AIR) {
                if self.w.flowing(self.col(), floor - 2) {
                    // Deep water disallows placing loose dirt. Cut a stair
                    // into the opposite bank and leave the wet cell open.
                    self.cut_step(next, floor);
                    continue;
                }
                if self.w.inventory.iter().sum::<i32>() == 0 {
                    let mut got = false;
                    for tx in [next, self.col() - axis as i32] {
                        for dy in [-3, -2, -1, 0, 1] {
                            if self.mine(tx, floor + dy) {
                                got = true;
                                break;
                            }
                        }
                        if got {
                            break;
                        }
                    }
                    assert!(
                        got,
                        "bank {next} {floor} hp={} {:?}",
                        self.w.roots_frame(1)[7],
                        self.w.mineral_at(next, floor - 3)
                    );
                }
                if !self.climb(floor - 2) {
                    // Water can arrive while airborne.
                    self.cut_step(next, floor);
                }
                continue;
            }
            self.step(axis, true);
            for _ in 0..18 {
                if (target - self.w.x).abs() < 0.07 {
                    break;
                }
                self.step(axis, false);
                if self.col() == next {
                    break;
                }
            }
        }
        panic!(
            "walk stuck {},{} toward {x}, stock {:?}",
            self.w.x, self.w.y, self.w.inventory
        );
    }
    fn descend(&mut self, goal: i32) {
        for _ in 0..4096 {
            let x = self.col();
            let y = self.floor();
            if y >= goal {
                return;
            }
            // Keep a reserve of rubble for the surface cliffs. Take the
            // shoulders of the starter shaft as each wall comes within reach.
            if goal - y > 4 && self.w.inventory.iter().sum::<i32>() < 32 {
                for dx in [-2, -1, 1, 2] {
                    self.mine(x + dx, y + 1);
                }
            }
            assert!(
                self.mine(x, y),
                "bore {x} {y} {:?} {:?}",
                self.w.mineral_at(x, y),
                self.w.inventory
            );
            self.rest();
            assert!(self.floor() > y);
        }
        panic!("descent exceeded bound")
    }
    fn visit(&mut self, i: usize) {
        let skyline = self.w.roots_frame(119);
        assert_eq!(skyline[0], 0x485a4e31);
        assert_ne!(skyline[1] & (1 << i), 0);
        assert_ne!(skyline[24] & (1 << i), 0);
        assert_eq!(skyline[4 + 2*i], self.w.roots_frame(98)[3 + 2*i]);
        if i == 1 || i == 7 {
            assert!(skyline[5 + 2*i] < self.w.roots_frame(98)[4 + 2*i]);
        } else {
            assert_eq!(skyline[5 + 2*i], self.w.roots_frame(98)[4 + 2*i]);
        }
        assert_eq!(
            self.w.roots_frame(98)[2],
            1 + i as i32,
            "wrong current site at {},{}",
            self.col(),
            self.floor()
        );
        assert_ne!(
            self.w.roots_frame(98)[1] & (1 << i),
            0,
            "missed site {i} at {},{}",
            self.col(),
            self.floor()
        );
        // The Android guide sees only prior discoveries. The two live
        // river directions do not disclose hidden WAY1 map coordinates.
        let seen = self.w.roots_frame(98);
        for slot in 0..9 {
            if seen[1] & (1 << slot) == 0 {
                assert_eq!(&seen[3 + 2 * slot..5 + 2 * slot], &[0, 0]);
            }
        }
        // A discovery bit alone cannot tell us whether the player can
        // still use a bank, touch the regulator or see the trail prompt
        // after digging, crossing and building on this particular route.
        if (3..=5).contains(&i) {
            assert_eq!(self.w.test_fishing_bank(), Some(i as i32 - 3));
            // Actual two-plane C4 bytes at a legal cast, including the
            // clear face above the lip. Waylights asks for the same pair.
            let mut picture = [0u8; 12];
            let x = self.col();
            let y = self.floor();
            assert_eq!(
                self.w.sample_basin_field(x - 1, y - 1, 3, 2, &mut picture),
                6
            );
            let wet = if picture[3] == 8 { 0 } else { 2 };
            assert_eq!(
                picture[4],
                if i == 3 { 25 } else { 58 },
                "bank {i} {picture:?}"
            );
            assert_eq!(picture[3 + wet], 8, "missing adjacent water {picture:?}");
            assert_eq!(picture[6 + 3 + wet] & 120, 0, "disturbed pool");
            assert_eq!((picture[1], picture[wet]), (0, 0), "concealed bank");
            assert_eq!(self.w.surface(x), y);
            assert!(self.w.surface(x + wet as i32 - 1) > y);
        }
        match i {
            2 => assert_ne!(self.w.roots_frame(4)[10] & 1, 0, "wheel out of reach"),
            5 => assert_eq!(self.w.field_frame()[2], 3, "missing beacon prompt"),
            6 => assert_eq!(self.w.field_frame()[2], 1, "missing vane prompt"),
            7 => assert_eq!(self.w.field_frame()[2], 2, "missing stair prompt"),
            _ => {}
        }
        let binding = self.w.roots_frame(31);
        let pose = (self.w.x, self.w.y, self.w.inventory, self.w.roots_frame(98));
        let saved = self.w.encode_save();
        self.sid += 1;
        self.w = VesperWorld::decode_save(&saved, self.sid).unwrap();
        assert_eq!(self.w.encode_save(), saved);
        assert_eq!(
            (self.w.x, self.w.y, self.w.inventory, self.w.roots_frame(98)),
            pose
        );
        assert_eq!(self.w.roots_frame(31), binding);
        assert_eq!(self.w.roots_frame(119), skyline);
        assert_eq!(self.w.tool_tier, 2);
        println!(
            "REOPEN site {i} at {},{} mask {:03x}",
            self.col(),
            self.floor(),
            pose.3[1]
        );
    }
}

#[test]
fn all_nine_from_one_landing() {
    // Exercise the same four worlds on every change, including the
    // holdout. The route uses the atlas to choose goals, never to move.
    for seed in [142_i64, 12, -905, 8] {
        travel(seed, Size::Tiny, false);
        travel(seed, Size::Tiny, true);
    }
}

#[test]
#[ignore = "opt-in traversal of 3.5 million fixed ticks from Small through Titanic"]
fn single_life_across_the_larger_continents() {
    for (seed, size) in [
        (142, Size::Small),
        (12, Size::Medium),
        (-905, Size::Large),
        (8, Size::Vast),
        (1963716225, Size::Colossal),
        (91, Size::Titanic),
    ] {
        travel(seed, size, true);
    }
}

// 142 is the documented starter. The independent signed holdout is
// fixed for regression runs and never passed into a placement algorithm.
const HOLDOUT: i64 = -716_092_311;

#[test]
fn survey_leads_are_playable_from_the_first_river_report() {
    for size in Size::ALL {
        let mut tracks = Vec::new();
        for seed in [142, 12, -905, HOLDOUT] {
            let key = WorldKey {
                size,
                seed,
                id: [27; 16],
            };
            let world = VesperWorld::begin_continental_versioned(key, UNIFIED, 1)
                .unwrap_or_else(|| panic!("landing failed for {size:?} seed={seed}"));
            let plan = world.world_plan().unwrap();
            let atlas = plan.watershed.as_ref().unwrap().atlas.as_ref().unwrap();
            let river = world.roots_frame(4);
            let status = world.roots_frame(98);
            let at = world.x.floor() as i32;
            let low = atlas.chambers[6] - plan.y_offset;
            let high = atlas.shelves[4].1 - plan.y_offset;
            println!(
                "LEADS {size:?} seed={seed} spawn={at} seam={} wheel={} sky={high} furnace={low}",
                river[21], river[15]
            );
            assert_eq!(status[0], 0x57415931);
            assert!(status[1..].iter().all(|&n| n == 0));
            assert_eq!(river[0], crate::roots::RRT1);
            assert!((1..=4).contains(&river[9]));
            assert_eq!(river[17], at);
            assert_eq!(river[21], atlas.entrance.0);
            assert!((7..=10).contains(&at.abs_diff(river[21])));
            assert_eq!(
                (river[15], river[16]),
                (atlas.places[2].0, atlas.places[2].1 - plan.y_offset)
            );
            assert_eq!(atlas.places[8].0 - atlas.places[3].0, 10);
            assert!((-4096..4096).contains(&high) && (-4096..4096).contains(&low));
            if size == Size::Titanic {
                assert!(high < -1024 && low > 1024);
            }
            assert!(!tracks.contains(&atlas.places));
            tracks.push(atlas.places);
            let saved = world.encode_save();
            let back = VesperWorld::decode_save(&saved, 2).unwrap();
            assert_eq!(back.roots_frame(4), river);
            assert_eq!(back.roots_frame(98), status);
            assert_eq!(back.encode_save(), saved);
        }
    }
}

#[test]
#[ignore = "full seven-size holdout walk, mine, build and reopen at all nine destinations"]
fn every_size_on_the_same_unseen_route() {
    for size in Size::ALL {
        travel(HOLDOUT, size, false);
    }
}

fn travel(seed: i64, size: Size, sworn: bool) {
    let key = WorldKey {
        size,
        seed,
        id: [73; 16],
    };
    let w = if sworn {
        VesperWorld::begin_oath_versioned(key, [45; 16], UNIFIED, 1)
    } else {
        VesperWorld::begin_continental_versioned(key, UNIFIED, 1)
    }
    .unwrap();
    hike(w, seed, size, sworn);
}

fn hike(w: VesperWorld, seed: i64, size: Size, sworn: bool) {
    assert_eq!(w.roots_frame(31)[1], i32::from(sworn));
    let p = w.world_plan().unwrap();
    let atlas = p.watershed.as_ref().unwrap().atlas.as_ref().unwrap();
    let sites = atlas.places.map(|(x, y)| (x, y - p.y_offset));
    let mut h = Hike::<false> {
        w,
        sid: 1,
        event: 0,
        steps: 0,
        limit: size.dimensions().0 as u32 * 60,
        jumps: 0,
        dug: 0,
        placed: 0,
    };
    println!("START {size:?} {sworn} {seed} {} {sites:?}", h.col());
    // Start on the actual published seam, without the oracle's horizontal
    // coordinate. Only the oracle knows how deep the chamber runs.
    let seam = h.w.roots_frame(4)[21];
    assert_eq!(seam, sites[7].0);
    h.walk(seam);
    let lip = h.floor();
    h.descend(sites[7].1);
    h.earn_pick(seam, sites[7].1);
    while h.floor() > lip {
        assert!(h.climb(lip));
    }
    let mut route = [0, 2, 3, 4, 5, 6, 8];
    // Start with the closer coast, then traverse the continent.
    let side = if h.col() < 0 { 1 } else { -1 };
    route.sort_by_key(|i| side * sites[*i].0);
    for i in route {
        println!(
            "NEXT site={i} {size:?} seed={seed} from={} ticks={} mask={:03x}",
            h.col(),
            h.steps,
            h.w.roots_frame(98)[1]
        );
        let column = if i == 2 {
            h.w.roots_frame(4)[15]
        } else {
            sites[i].0
        };
        assert_eq!(column, sites[i].0);
        h.walk(column);
        // A deep ravine can approach a bank from below its dry shelf.
        // Cut headroom and build up to the landing before claiming it.
        while h.floor() > sites[i].1 {
            let floor = h.floor();
            for up in 3..=4 {
                if h.w.tile(h.col(), floor - up) != TILE_AIR {
                    assert!(h.mine(h.col(), floor - up), "shelf {} {floor}", h.col());
                }
            }
            assert!(h.climb(sites[i].1));
        }
        h.visit(i);
    }
    h.walk(sites[1].0);
    h.descend(sites[1].1);
    h.visit(1);
    assert_eq!(h.w.roots_frame(98)[1], 511);
    println!(
        "FULL_ROUTE {size:?} {sworn} seed={seed} ticks={} jumps={} dug={} built={} mask=511 edits={}",
        h.steps, h.jumps, h.dug, h.placed, h.w.edits.len()
    );
    if sworn {
        let before = h.w.roots_frame(98);
        assert_eq!(h.w.roots_frame(31)[1], 1);
        h.w.hearth_damage(100);
        let mut fallen = VesperWorld::decode_save(&h.w.encode_save(), 100).unwrap();
        assert_eq!(fallen.roots_frame(31)[1], 2);
        let rev = fallen.roots_frame(3)[1] as u32;
        assert!(!fallen.roots_use(100, rev, 160));
        assert!(fallen.roots_use(100, rev, 168));
        let heir = VesperWorld::decode_save(&fallen.encode_save(), 101).unwrap();
        assert_eq!(heir.roots_frame(31)[1], 3);
        assert_eq!(heir.roots_frame(98)[1], before[1]);
        assert_eq!(heir.tool_tier, 2);
    }
}

// No plan, reservation, hidden WAY1 address, or map oracle. Walk beside
// the exposed surface. Read only from the public player frames until
// an arrival is confirmed. The cap can be recognized in either direction.
fn public_route(size: Size, seed: i64, style: usize) {
    let key = WorldKey {
        size,
        seed,
        id: [35; 16],
    };
    let mut h = Hike::<true> {
        w: VesperWorld::begin_forged(key, 1, preset(style)).unwrap(),
        sid: 1,
        event: 0,
        steps: 0,
        limit: size.dimensions().0 as u32 * 90,
        jumps: 0,
        dug: 0,
        placed: 0,
    };
    println!("SCOUT style={style} {size:?} seed={seed} start={}", h.col());
    let seam = h.w.roots_frame(4)[21];
    h.walk(seam);
    let lip = h.floor();
    h.dig_to_discovery(7);
    let depth = h.w.roots_frame(98)[18];
    h.descend(depth);
    h.earn_pick(seam, depth);
    while h.floor() > lip {
        assert!(h.climb(lip));
    }
    let check_bank = size == Size::Tiny && style == 0;
    let mut lit = false;
    let mut sign = None;
    let mut direction = if h.col() < 0 { -1 } else { 1 };
    let mut mask = h.w.roots_frame(98)[1];
    let mut prior = None;
    use crate::{
        genesis::Matter,
        vesper_world::{TILE_EARTH, TILE_STONE},
    };
    const S: u8 = ((Matter::Sand as u8) << 3) | TILE_EARTH;
    const F: u8 = ((Matter::Stone as u8) << 3) | TILE_STONE;
    const CAP: [u8; 9] = [S, F, F, F, F, F, F, F, S];
    assert_eq!((S, F), (58, 35), "Android FieldSigns classification");
    let mut band = [0u8; 9];
    for _ in 0..size.dimensions().0 * 2 {
        let x = h.col() + direction;
        h.walk(x);
        // Don't keep following a cave under a ridge and end up chiselling
        // through an unobserved landmark from below. Stand at the entrance
        // and climb past an overhead lip while it is still within reach.
        while (3..=12).any(|up| h.w.tile(x, h.floor() - up) != TILE_AIR) {
            let before = h.floor();
            for up in 3..=4 {
                if h.w.tile(x, before - up) != TILE_AIR {
                    assert!(h.mine(x, before - up), "roof at {x} {before}");
                }
            }
            if !h.climb(before - 2) {
                break;
            }
        }
        let y = h.floor();
        if prior != Some(y) {
            band.fill(0);
            prior = Some(y);
        }
        // One classified ground face at the player's feet. Player edits
        // cannot synthesize the original stone or sand material tag.
        let mut face = [0u8; 1];
        assert_eq!(h.w.sample_field(x, y, 1, 1, &mut face), 1);
        band.rotate_left(1);
        band[8] = face[0];
        if band == CAP {
            let center = x - 4 * direction;
            // Verify the same ground row and packed field the Android
            // chart sees. Never take a bearing from a hidden WAY1 word.
            assert_eq!(h.w.field_frame()[16], y);
            let mut raster = [0u8; 2 * 17 * 13];
            assert_eq!(
                h.w.sample_lit_field(x - 8, y - 7, 17, 13, &mut raster),
                17 * 13
            );
            let left = 7 * 17 + (center - 4 - (x - 8)) as usize;
            assert_eq!(raster[left..left + 9], CAP);
            // Both end faces carry exposed sand and stone, viewed
            // from either direction. Check the Android basin path too.
            assert_eq!(
                h.w.sample_basin_field(x - 8, y - 7, 17, 13, &mut raster),
                17 * 13
            );
            assert_eq!(raster[left..left + 9], CAP);
            assert_eq!(raster[left - 17..left - 17 + 9], [0; 9], "concealed flint");
            assert!(
                sign.is_none() || sign == Some(center),
                "ambiguous cap {sign:?} and {center}"
            );
            sign = Some(center);
            println!("SURFACE_SIGN x={center} y={y} direction={direction}");
        }
        let seen = h.w.roots_frame(98);
        if !lit && check_bank && seen[1] & 8 != 0 && x == seen[9] && y == seen[10] {
            h.light_the_bank(seed);
            lit = true;
        }
        if seen[1] != mask {
            println!(
                "SCOUT_MAP x={} y={y} mask={:03x} ticks={}",
                h.col(),
                seen[1],
                h.steps
            );
            let shore = (seen[1] ^ mask) & 0x30 != 0;
            mask = seen[1];
            if mask & 0x30 == 0x30 {
                break;
            }
            if shore {
                direction = -direction;
                band.fill(0);
            }
        }
    }
    assert_eq!(
        mask, 0x1fd,
        "surface sweep missed sites {size:?} {seed} mask={mask:03x}"
    );
    assert!(
        !check_bank || lit,
        "walk missed the exact Lantern Supper bank"
    );
    let shaft = sign.expect("no exposed seven-stone cap between both coasts");
    h.walk(shaft);
    h.dig_to_discovery(1);
    assert_eq!(h.w.roots_frame(98)[1], 0x1ff);
    h.visit(1);
    println!(
        "PUBLIC_ROUTE style={style} {size:?} seed={seed} ticks={} jumps={} held={} built={} mask=511",
        h.steps, h.jumps, h.dug, h.placed
    );
}

impl<const HELD: bool> Hike<HELD> {
    // Branch the existing coast-to-coast walk at the recorded bank. All
    // mining, casting, placement and reloading below use the earned state.
    // Keep the main route unchanged so the same walker can test both coasts.
    fn light_the_bank(&self, seed: i64) {
        use crate::vesper_world::{TILE_LUMEN, TILE_MOSS};
        let mut h = Hike::<true> {
            w: self.w.clone(),
            sid: self.sid,
            event: self.event,
            steps: self.steps,
            limit: self.limit,
            jumps: self.jumps,
            dug: self.dug,
            placed: self.placed,
        };
        let (x, y) = (h.col(), h.floor());
        let before = h.w.roots_frame(119);
        assert_eq!(before[23] & before[24] & 8, 8);
        assert_eq!(before[2] & 8, 0);
        let hand = if before[22] & 8 == 0 { -1 } else { 1 };
        let post = (x + hand * 2, y - 4);
        let moss = TILE_MOSS as usize;
        let lamp = TILE_LUMEN as usize;
        let stock = h.w.inventory;
        for dx in [1, 2] {
            assert_eq!(h.w.tile(x - dx, y), TILE_MOSS);
            assert!(h.mine(x - dx, y));
        }
        assert_eq!(h.w.inventory[moss], stock[moss] + 2);
        let reel = |h: &mut Hike<true>, lit: bool| {
            let offer = h.w.roots_frame(3);
            assert!(offer[3..7].contains(&169));
            assert_eq!(offer[27] & (1 << 25) != 0, lit);
            let wait = if h.w.weather_is_rain(x) { 60 } else { 120 };
            let delay = if lit { wait / 2 } else { wait };
            assert!(h.w.roots_use(h.sid, offer[1] as u32, 169));
            for _ in 0..delay {
                assert_eq!(h.w.roots_frame(3)[27] & 1024, 0);
                h.step(0., false);
            }
            let bite = h.w.roots_frame(3);
            assert_ne!(bite[27] & 1024, 0);
            assert!(h.w.roots_use(h.sid, bite[1] as u32, 170));
            assert!(!h.w.roots_use(h.sid, bite[1] as u32, 170));
            delay
        };
        let first = reel(&mut h, false);
        assert_eq!(h.w.inventory[lamp], stock[lamp] + 1);
        h.event += 1;
        assert_eq!(
            h.w.place(h.sid, h.event, post.0, post.1, TILE_LUMEN),
            PLACE_READY
        );
        assert_eq!(h.w.inventory[lamp], stock[lamp]);
        let bytes = h.w.encode_save();
        h.sid += 1;
        h.w = VesperWorld::decode_save(&bytes, h.sid).unwrap();
        assert_eq!(h.w.encode_save(), bytes);
        assert_ne!(h.w.roots_frame(119)[2] & 8, 0);
        let second = reel(&mut h, true);
        assert_eq!(h.w.inventory[moss], stock[moss]);
        assert_eq!(h.w.inventory[lamp], stock[lamp] + 1);
        println!("LIT_BANK seed={seed} at {x},{y} lamp={post:?} arrival={} waits={first},{second} earned=1", self.steps);
    }

    fn earn_pick(&mut self, bore: i32, depth: i32) {
        // First Light Below has flint in its cap, then copper on the
        // west wall. Earn the pick before going down to Honey Saint.
        use crate::vesper_world::{RECIPE_COPPER_PICK, RECIPE_FLINT_KNIFE};
        assert!(self.w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
        self.walk(bore - 3);
        for (dx, dy) in [(-4, -1), (-4, -2), (-5, -1)] {
            assert!(
                self.mine(bore + dx, depth + dy),
                "wall {dx} {dy} at {},{}",
                self.w.x,
                self.w.y
            );
        }
        assert!(self.w.craft_mineral_tool(RECIPE_COPPER_PICK));
        self.walk(bore);
        self.visit(7);
    }
    fn dig_to_discovery(&mut self, site: u32) {
        for _ in 0..4096 {
            if self.w.roots_frame(98)[1] & (1 << site) != 0 {
                return;
            }
            self.descend(self.floor() + 1);
        }
        panic!("site {site} missing under visible entrance {}", self.col());
    }
}

#[test]
fn public_signs_from_landing_to_both_coasts_and_the_vault() {
    for seed in [142, 12, -905, HOLDOUT] {
        public_route(Size::Tiny, seed, 0);
    }
}

#[test]
#[ignore = "opt-in coast-to-coast player survey through Titanic"]
fn public_signs_on_larger_continents() {
    for size in Size::ALL.into_iter().skip(1) {
        public_route(size, HOLDOUT, 0);
    }
}

// ForgeSpec defaults, expressed as the public terrain vector. Do not
// pass hidden locations to generation, change inventory or relocate a hero.
pub(super) const STYLES: &[&[(usize, i8)]] = &[
    &[],
    &[(0, -1), (6, 3), (9, 2), (19, 3), (7, 1)],
    &[(1, 2), (2, 3), (5, 2), (11, 1), (17, 3), (21, 2)],
    &[(3, 3), (4, 3), (20, 2), (9, 1)],
    &[(0, 2), (1, 3), (2, 1), (7, 2), (10, 3)],
    &[(11, 3), (12, 2), (13, 3), (16, 2), (22, 1)],
    &[(0, 1), (1, 1), (14, 3), (18, 1)],
    &[(7, 2), (15, 1), (22, -2), (23, 3)],
    &[(8, 2), (10, 1), (15, -2), (18, 3), (22, 2), (23, -2)],
];

fn preset(style: usize) -> ForgeConfig {
    let mut config = ForgeConfig::default();
    for &(slot, value) in STYLES[style] {
        config.0[slot] = value;
    }
    config
}

#[test]
fn forged_public_signs_and_held_pick() {
    for style in 1..STYLES.len() {
        public_route(Size::Tiny, [142, -905, HOLDOUT][style % 3], style);
    }
}

#[test]
#[ignore = "opt-in timed expeditions with only public bearings through Titanic"]
fn forged_public_signs_and_held_pick_on_larger_continents() {
    for (style, size) in [1, 2, 4, 5, 8, 3]
        .into_iter()
        .zip(Size::ALL.into_iter().skip(1))
    {
        public_route(size, HOLDOUT, style);
    }
}

fn forged(style: usize, size: Size, seed: i64, sworn: bool) {
    let config = preset(style);
    let key = WorldKey {
        size,
        seed,
        id: [73; 16],
    };
    let w = if sworn {
        VesperWorld::begin_forged_oath(key, [45; 16], 1, config)
    } else {
        VesperWorld::begin_forged(key, 1, config)
    }
    .unwrap();
    assert_eq!(
        w.world_plan().unwrap().watershed.as_ref().unwrap().config,
        config
    );
    println!("FORGE style={style} size={size:?} seed={seed} sworn={sworn}");
    hike(w, seed, size, sworn);
}

#[test]
fn forged_styles_keep_nine_real_stops() {
    for style in 0..STYLES.len() {
        let seed = [142, -905, HOLDOUT][style % 3];
        forged(style, Size::Tiny, seed, style % 2 == 0);
    }
}

#[test]
#[ignore = "long opt-in traversal of configured worlds from Small through Titanic"]
fn forged_styles_scale_to_titanic() {
    for (style, size, seed) in [
        (1, Size::Small, -905),
        (2, Size::Medium, HOLDOUT),
        (4, Size::Large, 142),
        (5, Size::Vast, -905),
        (8, Size::Colossal, HOLDOUT),
        (3, Size::Titanic, -905),
    ] {
        forged(style, size, seed, true);
    }
}

#[test]
#[ignore = "opt-in long traversal of steep continental fault lines"]
fn forged_cliff_overdrive() {
    forged(2, Size::Titanic, 142, true);
}
#[test]
#[ignore = "opt-in long traversal of high mountain passes"]
fn forged_cliff_highlands() {
    forged(4, Size::Titanic, HOLDOUT, true);
}
#[test]
#[ignore = "opt-in long traversal of maximal settings"]
fn forged_cliff_extreme() {
    let seed = -905;
    let size = Size::Titanic;
    let key = WorldKey {
        size,
        seed,
        id: [73; 16],
    };
    let w = VesperWorld::begin_forged(key, 1, ForgeConfig([3; 24])).unwrap();
    hike(w, seed, size, false);
}

mod vault;
