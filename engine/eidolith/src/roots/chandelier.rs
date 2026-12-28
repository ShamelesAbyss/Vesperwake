// SPDX-License-Identifier: Apache-2.0
//! CHN1 is a local reading of a dry cave, never a stored actor or reward.
//! Ore only enters this page if the held pick could work it right now.
use super::VesperWorld;
use crate::materials::CanonicalMaterial;
use crate::vesper_world::{MAX_EDITS, TILE_AIR, TILE_STONE};

type Cell = (i32, i32);

// Centre-to-centre visibility. A diagonal ray must have an open side at
// a corner. The endpoints can be solid (a paid lamp or the ore face).
fn clear(w: &VesperWorld, (mut x, mut y): Cell, end: Cell) -> bool {
    let (dx, dy) = (end.0 - x, end.1 - y);
    let (sx, sy) = (dx.signum(), dy.signum());
    let (dx, dy) = (dx.abs(), dy.abs());
    let (mut tx, mut ty) = (dy, dx);
    while (x, y) != end {
        let (across, down) = (tx <= ty, ty <= tx);
        if across && down && !w.open_dry((x + sx, y)) && !w.open_dry((x, y + sy)) {
            return false;
        }
        if across {
            x += sx;
            tx += 2 * dy;
        }
        if down {
            y += sy;
            ty += 2 * dx;
        }
        if (x, y) != end && !w.open_dry((x, y)) {
            return false;
        }
    }
    true
}

// Follow the local roof up, stopping at the first obstruction. A player
// can make room under a natural roof, but a floating block is not a cave.
fn canopy(w: &VesperWorld, eye: Cell, x: i32) -> Option<i32> {
    let roof = (1..=7)
        .map(|n| eye.1 - n)
        .find(|&row| w.tile(x, row) != TILE_AIR)?;
    let top = roof + 1;
    if w.edits.contains_key(&(x, roof))
        || roof < w.surface(x) + 2
        || !(0..3).all(|row| w.open_dry((x, top + row)))
        || ![-1, 1].into_iter().all(|side| {
            w.open_dry((x + side, top))
                && (w.open_dry((x + side, top + 1)) || w.is_placed_lumen(x + side, top + 1))
        })
        || !clear(w, eye, (x, top + 1))
    {
        return None;
    }
    // Reject narrow shafts that have no floor within the chamber.
    (3..=7)
        .any(|n| w.tile(x, top + n) != TILE_AIR)
        .then_some(top)
}

fn lamp(w: &VesperWorld, x: i32, top: i32) -> Option<Cell> {
    if w.lamp_count == 0 {
        return None;
    }
    for dy in [1, 0, 2, 3, 4] {
        for dx in [0, -1, 1, -2, 2, -3, 3] {
            let bulb = (x + dx, top + dy);
            if w.is_placed_lumen(bulb.0, bulb.1) && clear(w, (x, top + 1), bulb) {
                return Some(bulb);
            }
        }
    }
    None
}

// Probe only the first face on six short rays. The moth cannot find a
// concealed deposit, a replacement block, a spent vein or an unaffordable
// strike. The normal held pick still owns every cut and all inventory.
fn vein(w: &VesperWorld, eye: Cell, x: i32, top: i32, bulb: Cell) -> Option<(i32, Cell)> {
    if w.edits.len() >= MAX_EDITS {
        return None;
    }
    for (ox, oy, dx, dy, limit) in [
        (x, top + 1, -1, 0, 4),
        (x, top + 1, 1, 0, 4),
        (x, top + 2, -1, 0, 4),
        (x, top + 2, 1, 0, 4),
        (x, top, 0, -1, 1),
        (x, top + 2, 0, 1, 4),
    ] {
        for n in 1..=limit {
            let (a, b) = (ox + n * dx, oy + n * dy);
            if w.open_dry((a, b)) {
                continue;
            }
            if w.tile(a, b) == TILE_STONE
                && !w.edits.contains_key(&(a, b))
                && w.reachable(a, b)
                && w.drift_clear(a, b)
                && a.abs_diff(bulb.0) + b.abs_diff(bulb.1) <= 6
                && clear(w, bulb, (a, b))
                && clear(w, eye, (a, b))
            {
                let hint = w.exposed_mineral_hint(a, b);
                if hint != 0 && w.mineable_material(a, b) {
                    return Some((i32::from(hint), (a, b)));
                }
            }
            break;
        }
    }
    None
}

// Dry roofs above a tidal pocket can host a Glassreef. A player can
// cultivate a second colony by raising a moss shelf on solid stone.
// Stop at the first floor or water surface, never see through a wall.
fn reef(w: &VesperWorld, x: i32, top: i32) -> bool {
    use crate::vesper_world::TILE_MOSS;
    use crate::worldforge::world_plan::UndergroundBiomeId;
    if w.deep_cell_meta(x, top).biome == UndergroundBiomeId::FloodedClayChambers {
        return true;
    }
    for side in [0, -2, 2, -1, 1] {
        let col = x + side;
        for row in top..top + 7 {
            if w.open_dry((col, row)) {
                continue;
            }
            let tile = w.tile(col, row);
            if (tile == TILE_AIR || (tile == TILE_MOSS && w.tile(col, row + 1) == TILE_STONE))
                && clear(w, (x, top + 1), (col, row))
            {
                return true;
            }
            break;
        }
    }
    false
}

// An iron face and three worked copper sockets form a single instrument.
// The lamp hangs one step inside the iron wall, above both sounding rows.
// The signed interval is measured from the iron, not the moving observer.
fn overtone(w: &VesperWorld, x: i32, top: i32, iron: Cell) -> i32 {
    if !w.roots.active
        || w.wild.tools & 1 == 0
        || w.wild.history.is_none()
        || w.copper >= MAX_EDITS as i32
    {
        return 0;
    }
    sounding_interval(
        (x, top),
        iron,
        |x, y| w.is_placed_lumen(x, y),
        |x, y| w.spent_copper_socket(x, y),
        |x, y| w.open_dry((x, y)),
    )
}

fn sounding_interval(
    (x, top): Cell,
    (iron, y): Cell,
    lamp: impl FnOnce(i32, i32) -> bool,
    socket: impl Fn(i32, i32) -> bool,
    dry: impl Fn(i32, i32) -> bool,
) -> i32 {
    if y != top + 1 || !(2..=4).contains(&iron.abs_diff(x)) {
        return 0;
    }
    let side = (x - iron).signum();
    let offset = side * 8;
    let mouth = iron + offset;
    if !lamp(iron + side, top)
        || !socket(mouth, y)
        || !socket(mouth, y + 1)
        || !socket(mouth + side, y + 1)
    {
        return 0;
    }
    for n in 1..8 {
        let col = iron + n * side;
        if !dry(col, y) || !dry(col, y + 1) {
            return 0;
        }
    }
    offset
}

impl VesperWorld {
    // Read the very same guide as the player. Check only on a completed
    // natural ore cut. Depletion belongs to the original edit transaction.
    pub(crate) fn cave_yield(&self, x: i32, y: i32) -> Option<CanonicalMaterial> {
        if self.lamp_count == 0 {
            return None;
        }
        let p = self.chandelier_frame();
        if p[3] != 2 {
            return None;
        }
        match p[0] {
            0x4348_4e31 if self.roots.active && (p[5], p[6]) == (x, y) => match (p[8], p[9]) {
                (3, _) => Some(CanonicalMaterial::Moss),
                (0..=2, -8 | 8) => Some(CanonicalMaterial::CopperOre),
                _ => None,
            },
            super::whalefall::WHL if (p[1], p[2]) == (x, y) => {
                Some(CanonicalMaterial::NaturalLumenSeam)
            }
            _ => None,
        }
    }

    pub(super) fn chandelier_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        let eye = (self.x.floor() as i32, self.y.floor() as i32);
        if self.roots.hearth.hp <= 0
            || self.road.down()
            || self.wild.hunt.is_some()
            || self.bell.view.site.is_some()
            || eye.1 < self.surface(eye.0) + 4
        {
            return p;
        }
        if !self.open_dry(eye) {
            // A successful wash can flood the bank under the observer.
            return if self.flowing(eye.0, eye.1) { self.siltbell(eye) } else { p };
        }
        // Prefer a lit ceiling beside a bore. Resolve ties by a fixed
        // world address, so walking beneath it doesn't drag the organism
        // along the roof. Only the selected pendant searches for ore.
        let mut best = None;
        let mut rank = (false, false, false, 0);
        for x in eye.0 - 2..=eye.0 + 2 {
            let Some(top) = canopy(self, eye, x) else {
                continue;
            };
            let light = lamp(self, x, top);
            let priority = (
                light.is_some(),
                self.tile(x + 1, top - 1) == TILE_AIR,
                self.tile(x - 1, top - 1) == TILE_AIR,
                x.rem_euclid(5),
            );
            if best.is_none() || priority > rank {
                rank = priority;
                best = Some((x, top, light));
            }
        }
        if let Some((x, top, light)) = best {
            p[0] = 0x4348_4e31;
            p[1] = x;
            p[2] = top;
            p[3] = i32::from(light.is_some());
            p[7] = self.clock_ticks.rem_euclid(240) as i32;
            p[8] = if reef(self, x, top) {
                3
            } else {
                (self.seed ^ i64::from(x) ^ i64::from(top)).rem_euclid(3) as i32
            };
            if let Some((kind, (tx, ty))) = light.and_then(|bulb| vein(self, eye, x, top, bulb)) {
                p[3] = 2;
                p[4] = kind;
                p[5] = tx;
                p[6] = ty;
                // Only a visible, currently workable iron target can sing.
                // A Glassreef keeps its own harvest and ordinary packet.
                if kind == 3 && p[8] != 3 {
                    p[9] = overtone(self, x, top, (tx, ty));
                }
            }
        }
        if p[0] != 0 {
            return p;
        }
        let sun = self.hollow_sun(eye);
        if sun[0] != 0 {
            return sun;
        }
        let whale = self.whalefall(eye);
        if whale[0] != 0 {
            return whale;
        }
        self.siltbell(eye)
    }
}

#[cfg(test)]
mod tests {
    use super::super::horizon::hike::*;
    use super::*;
    use crate::vesper_world::*;

    mod overtones;

    fn buy_light(seed: i64) -> VesperWorld {
        orchard(seed, false)
    }

    fn orchard(seed: i64, bring_moss: bool) -> VesperWorld {
        let mut w = landing(seed);
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        assert_eq!(w.inventory, [0; 6]);
        assert_eq!(w.roots_frame(126), [0; 28]);
        let spawn = w.x.floor() as i32;
        let centre = w.roots_frame(4)[21];
        let invoke = |w: &mut VesperWorld, page, verb| {
            let p = w.roots_frame(page);
            assert!(p[3..7].contains(&verb), "{seed} {verb} {p:?}");
            assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
        };
        for verb in 120..=123 {
            invoke(&mut w, 1, verb);
        }
        walk(&mut w, spawn + 4 * (centre - spawn).signum());
        for _ in 0..w.roots_frame(1)[19] {
            invoke(&mut w, 1, 124);
            for _ in 0..15 {
                w.step_tick(0., false);
            }
        }
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        invoke(&mut w, 1, 125);
        walk(&mut w, spawn);
        invoke(&mut w, 3, 163);
        invoke(&mut w, 3, 164);
        assert_eq!(w.inventory[4], 1);
        if bring_moss {
            let y = floor(&w);
            pick(&mut w, spawn - (centre - spawn).signum(), y);
            assert_eq!(w.inventory[1], 1);
        }
        walk(&mut w, centre);
        descend(&mut w, centre, 7);
        w
    }

    // Geometry probe only. Place the observer in open air in the original
    // unedited plan to test the wild habitat independently of gardening.
    #[test]
    fn wild_glassreefs_use_dry_footholds_in_the_unedited_clay_chambers() {
        use crate::worldforge::world_plan::UndergroundBiomeId;
        for (seed, x, y, roof, top) in [
            (142, -198, 60, -198, 58),
            (12, -456, 66, -455, 62),
            (541, -306, 71, -305, 67),
            (-905, -489, 120, -491, 116),
            (51, -216, 68, -216, 66),
            (21, -504, 127, -505, 126),
            (-71432969, -447, 112, -446, 108),
        ] {
            let mut w = landing(seed);
            assert_eq!(
                w.deep_cell_meta(x, y).biome,
                UndergroundBiomeId::FloodedClayChambers
            );
            assert!(w.open_dry((x, y)) && w.open_dry((x, y - 1)) && w.tile(x, y + 1) != TILE_AIR);
            w.x = f64::from(x) + 0.5;
            w.y = f64::from(y) + 0.2775;
            let before = w.encode_save();
            let p = w.roots_frame(126);
            assert_eq!(&p[..7], &[0x4348_4e31, roof, top, 0, 0, 0, 0]);
            assert_eq!(p[8], 3);
            assert_eq!(w.encode_save(), before);
            assert_eq!(reopen(&w).roots_frame(126), p);
        }
    }

    #[test]
    fn reef_shelf_cycles_one_spent_moss_into_a_bait_crop_on_four_expeditions() {
        for seed in [142, 12, 541, -905] {
            let mut w = orchard(seed, true);
            let x = w.x.floor() as i32;
            let y = floor(&w);
            w.step_tick(0., false);
            build(&mut w, x - 3, y - 3, TILE_LUMEN);
            assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
            let guide = w.roots_frame(126);
            assert_ne!(guide[8], 3);
            assert_eq!(&guide[3..7], &[2, 2, x - 4, y - 2]);
            let shelf = x + 1;
            w.step_tick(0., false);
            build(&mut w, shelf, y - 1, TILE_STONE);
            assert_ne!(w.roots_frame(126)[8], 3);
            w.step_tick(0., false);
            build(&mut w, shelf, y - 2, TILE_MOSS);
            assert_eq!(w.inventory[1], 0);
            let mut w = reopen(&w);
            let p = w.roots_frame(126);
            assert_eq!(p[8], 3);
            assert_eq!(&p[3..7], &guide[3..7]);
            let mut dark = reopen(&w);
            pick(&mut dark, x - 3, y - 3);
            pick(&mut dark, p[5], p[6]);
            assert_eq!((dark.copper, dark.inventory[1]), (1, 0));
            let mut dismantled = reopen(&w);
            pick(&mut dismantled, shelf, y - 1);
            assert_ne!(dismantled.roots_frame(126)[8], 3);
            pick(&mut dismantled, p[5], p[6]);
            assert_eq!((dismantled.copper, dismantled.inventory[1]), (1, 0));
            let mut rejected = reopen(&w);
            assert!(!rejected.mine(rejected.world_session_id, 0, p[5], p[6]));
            assert_eq!((rejected.copper, rejected.inventory[1]), (0, 0));
            let mut capped = reopen(&w);
            capped.inventory[1] = MAX_EDITS as i32;
            pick(&mut capped, p[5], p[6]);
            assert_eq!((capped.copper, capped.inventory[1]), (1, MAX_EDITS as i32));
            let mut wrong = reopen(&w);
            pick(&mut wrong, x - 4, y - 1);
            assert_eq!((wrong.copper, wrong.inventory[1]), (1, 0));
            pick(&mut w, p[5], p[6]);
            let mut w = reopen(&w);
            assert_eq!((w.copper, w.inventory[1]), (1, 1));
            w.step_tick(0., false);
            build(&mut w, p[5], p[6], TILE_STONE);
            let mut w = reopen(&w);
            pick(&mut w, p[5], p[6]);
            assert_eq!((w.copper, w.inventory[1]), (1, 1));
            pick(&mut w, shelf, y - 2);
            assert_eq!(reopen(&w).inventory[1], 2);
        }
    }

    #[test]
    fn a_real_lamp_and_flint_knife_find_working_copper_on_both_coasts() {
        for seed in [142, 12, 541, -905] {
            let mut w = buy_light(seed);
            let x = w.x.floor() as i32;
            let y = floor(&w);
            let dark = w.roots_frame(126);
            assert_eq!(dark[0], 0x4348_4e31);
            assert_eq!(&dark[3..7], &[0; 4]);
            w.step_tick(0., false);
            build(&mut w, x - 3, y - 3, TILE_LUMEN);
            assert_eq!(&w.roots_frame(126)[3..7], &[1, 0, 0, 0]);
            assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
            let offer = w.roots_frame(126);
            println!("CHN1 {seed} {x} {y} copper {:?}", &offer[1..7]);
            assert_eq!(&offer[3..7], &[2, 2, x - 4, y - 2]);
            let mut w = reopen(&w);
            assert_eq!(w.roots_frame(126), offer);
            let mut moving = reopen(&w);
            walk(&mut moving, x - 2);
            assert_eq!(&moving.roots_frame(126)[1..7], &offer[1..7]);
            let mut dark = reopen(&w);
            pick(&mut dark, x - 3, y - 3);
            assert_eq!(&dark.roots_frame(126)[3..7], &[0; 4]);
            let mut blocked = reopen(&w);
            blocked.step_tick(0., false);
            build(&mut blocked, x - 3, y - 2, TILE_STONE);
            assert_ne!(&blocked.roots_frame(126)[5..7], &offer[5..7]);
            let mut covered = reopen(&w);
            covered.step_tick(0., false);
            build(&mut covered, offer[1], offer[2], TILE_STONE);
            assert_ne!(&covered.roots_frame(126)[1..3], &offer[1..3]);
            let before = w.encode_save();
            assert_eq!(w.roots_frame(126), offer);
            assert_eq!(w.encode_save(), before);
            pick(&mut w, offer[5], offer[6]);
            assert_eq!(w.copper, 1);
            let mut w = reopen(&w);
            assert_ne!(&w.roots_frame(126)[5..7], &offer[5..7]);
            w.step_tick(0., false);
            build(&mut w, offer[5], offer[6], TILE_STONE);
            let mut w = reopen(&w);
            assert_ne!(&w.roots_frame(126)[5..7], &offer[5..7]);
            pick(&mut w, offer[5], offer[6]);
            assert_eq!(reopen(&w).copper, 1);
        }
    }

    fn worked_pit(seed: i64) -> (VesperWorld, i32, i32) {
        let mut w = buy_light(seed);
        let (x, y) = (w.x.floor() as i32, floor(&w));
        assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
        w.step_tick(0., false);
        build(&mut w, x - 3, y - 3, TILE_LUMEN);
        walk(&mut w, x - 2);
        for (dx, dy) in [(-4, -2), (-4, -1), (-5, -1)] {
            pick(&mut w, x + dx, y + dy);
        }
        assert_eq!(w.copper, 3);
        pick(&mut w, x - 3, y - 3);
        walk(&mut w, x);
        w.step_tick(0., false);
        build(&mut w, x + 3, y - 3, TILE_LUMEN);
        assert_eq!(&w.roots_frame(126)[3..7], &[1, 0, 0, 0]);
        (w, x, y)
    }

    #[test]
    fn move_the_same_lamp_across_the_pit_after_crafting_a_copper_pick() {
        let (mut w, x, y) = worked_pit(142);
        assert_eq!((x, y), (42, 17));
        assert!(w.craft_mineral_tool(RECIPE_COPPER_PICK));
        let mut w = reopen(&w);
        let iron = w.roots_frame(126);
        assert_eq!(&iron[3..7], &[2, 3, x + 4, y - 2]);
        assert_eq!(iron[9], 0);
        pick(&mut w, iron[5], iron[6]);
        let w = reopen(&w);
        assert_eq!((w.iron, w.copper, w.inventory[4]), (1, 0, 0));
    }

    #[test]
    fn twin_lamps_light_a_pendant_without_publishing_any_hidden_ore() {
        let mut w = landing(142);
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        walk(&mut w, 301);
        descend(&mut w, 301, 1);
        assert_eq!(floor(&w), 76);
        for x in [299, 303] {
            w.step_tick(0., false);
            build(&mut w, x, 73, TILE_LUMEN);
        }
        let p = w.roots_frame(126);
        assert_eq!(&p[1..3], &[300, 72]);
        assert_eq!(p[0], 0x4348_4e31);
        assert_eq!(&p[3..7], &[1, 0, 0, 0]);
        assert_eq!(reopen(&w).roots_frame(126), p);
    }
}
