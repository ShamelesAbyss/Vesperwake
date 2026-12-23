// SPDX-License-Identifier: Apache-2.0
//! Navigation oracle only. Use the same movement, jump and gated edits as the
//! game. No teleporting, seeded inventory, state edits or awarded victories.
use super::*;
use crate::{
    genesis::Size,
    vesper_world::{VesperWorld, PLACE_READY, TILE_AIR},
};

struct Hike {
    w: VesperWorld,
    sid: u64,
    event: u64,
    limit: u32,
    steps: u32,
    jumps: u32,
    dug: u32,
    placed: u32,
}

impl Hike {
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
        self.event += 1;
        let ok = self.w.mine(self.sid, self.event, x, y);
        self.dug += u32::from(ok);
        ok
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
        self.step(0., true);
        for _ in 0..17 {
            if self.w.y + 0.72 < f64::from(y - up) {
                // Reuse a temporary foothold when scaling a tall face.
                // Never mine native rock out from under the landing.
                if self.w.edits.get(&(x, y)).is_some_and(|&t| t != TILE_AIR)
                    && self.w.natural(x, y) == TILE_AIR
                    && !self.w.flowing(x, y - up)
                {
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
                return true;
            }
            self.step(0., false);
        }
        panic!("low roof {x} {y}");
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
        for _ in 0..self.limit {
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
                        "roof {} {}",
                        self.col(),
                        floor - up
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
    assert_eq!(w.roots_frame(31)[1], i32::from(sworn));
    let p = w.world_plan().unwrap();
    let atlas = p.watershed.as_ref().unwrap().atlas.as_ref().unwrap();
    let sites = atlas.places.map(|(x, y)| (x, y - p.y_offset));
    let mut h = Hike {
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
    h.walk(sites[7].0);
    let lip = h.floor();
    h.descend(sites[7].1);
    // First Light Below has flint in its cap, then copper on the
    // west wall. Earn the pick before going down to Honey Saint.
    use crate::vesper_world::{RECIPE_COPPER_PICK, RECIPE_FLINT_KNIFE};
    let (bore, depth) = sites[7];
    assert!(h.w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
    h.walk(bore - 3);
    for (dx, dy) in [(-4, -1), (-4, -2), (-5, -1)] {
        assert!(
            h.mine(bore + dx, depth + dy),
            "wall {dx} {dy} at {},{}",
            h.w.x,
            h.w.y
        );
    }
    assert!(h.w.craft_mineral_tool(RECIPE_COPPER_PICK));
    h.walk(bore);
    h.visit(7);
    while h.floor() > lip {
        assert!(h.climb(lip));
    }
    let mut route = [0, 2, 3, 4, 5, 6, 8];
    // Start with the closer coast, then traverse the continent.
    let side = if h.col() < 0 { 1 } else { -1 };
    route.sort_by_key(|i| side * sites[*i].0);
    for i in route {
        h.walk(sites[i].0);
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
