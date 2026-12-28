// SPDX-License-Identifier: Apache-2.0
//! WHL1. A copper or iron tooth in the floor of a vaulted, dry beach.
//! The vein is the resource. The ordinary pick, tool checks, and depletion
//! record own the entire cut, including after the player refills the hole.
use super::VesperWorld;
use crate::genesis::Matter;
use crate::materials::CanonicalMaterial;
use crate::vesper_world::{MAX_EDITS, TILE_LUMEN, TILE_STONE};

pub(super) const WHL: i32 = 0x5748_4c31;

impl VesperWorld {
    // A natural ten-by-ten gallery. Exclude the player's cut rooms and
    // constructed walls. The one exception is a lamp in the eye socket.
    fn whale_hall(&self, x: i32, y: i32, side: i32) -> bool {
        let left = x - if side > 0 { 3 } else { 6 };
        let dry_air = self.view_proves_air(left, y - 10, 10);
        for u in -3..=6 {
            let col = x + u * side;
            if self.edits.contains_key(&(col, y)) || self.tile(col, y) != TILE_STONE {
                return false;
            }
            for rise in 1..=10 {
                let row = y - rise;
                if !dry_air
                    && !self
                        .continental_cell(col, row)
                        .is_some_and(|c| c.matter == Matter::Air)
                    || self.flowing(col, row)
                    || self.has_platform(col, row)
                    || self.panel(col, row)
                    || self.edits.contains_key(&(col, row))
                        && !(u == 2 && rise == 1 && self.is_placed_lumen(col, row))
                {
                    return false;
                }
            }
        }
        true
    }

    // Only the first dry landing below the observer. A solid ledge or
    // water column blocks the search. No chamber scan until a real ore.
    pub(super) fn whalefall(&self, eye: (i32, i32)) -> [i32; 28] {
        let mut page = [0; 28];
        let mut y = eye.1 + 1;
        if self.terrain_version() < 2 || y < self.surface(eye.0) + 16 {
            return page;
        }
        while y <= eye.1 + 4 && (self.open_dry((eye.0, y)) || self.is_placed_lumen(eye.0, y)) {
            y += 1;
        }
        if self.tile(eye.0, y) != TILE_STONE {
            return page;
        }
        // Keep the original skull candidates first, then cover the end
        // of the tail, including the mirrored silhouette.
        let cx = eye.0;
        let land = self.world_plan().and_then(|p| p.watershed.as_ref());
        let row = self.absolute(y);
        for x in (cx - 3..=cx + 3)
            .chain(cx - 6..cx - 3)
            .chain(cx + 4..=cx + 6)
        {
            // A cheap rejection only. The live seam and tool checks below
            // still decide whether a deposit exists and can be cut.
            if self.edits.contains_key(&(x, y))
                || land.is_some_and(|w| {
                    !w.vein(x, row) && w.atlas.as_deref().and_then(|a| a.ore(x, row)).is_none()
                })
            {
                continue;
            }
            let kind = match self.mineral_at(x, y) {
                CanonicalMaterial::CopperOre => 2,
                CanonicalMaterial::IronOre => 3,
                _ => continue,
            };
            // One head per exposed seam. Use the original vein even after
            // mining so an adjacent tooth cannot re-light the same fossil.
            if matches!(
                self.virgin_mineral(x - 1, y),
                CanonicalMaterial::CopperOre | CanonicalMaterial::IronOre
            ) {
                continue;
            }
            let side = if matches!(
                self.virgin_mineral(x + 1, y),
                CanonicalMaterial::CopperOre | CanonicalMaterial::IronOre
            ) {
                -1
            } else {
                1
            };
            if !(-3..=6).contains(&((cx - x) * side)) || !self.whale_hall(x, y, side) {
                continue;
            }
            let socket = x + 2 * side;
            let seat = x + side;
            page[..9].copy_from_slice(&[
                WHL,
                x,
                y,
                0,
                side,
                socket,
                y - 1,
                self.clock_ticks.rem_euclid(240) as i32,
                kind,
            ]);
            if self.is_placed_lumen(socket, y - 1) {
                page[3] = 1;
                if eye == (seat, y - 1)
                    && (self.x - (f64::from(seat) + 0.5)).abs() <= 0.21
                    && self.is_grounded()
                    && self.reachable(x, y)
                    && !self.wildlife_occupies(x, y - 1)
                    && self.inventory[usize::from(TILE_LUMEN)] < MAX_EDITS as i32
                    && self.edits.len() < MAX_EDITS
                    && self.mineable_material(x, y)
                    && self.drift_clear(x, y)
                {
                    page[3] = 2;
                }
            }
            break;
        }
        page
    }
}

#[cfg(test)]
mod sporelight;

#[cfg(test)]
mod tests {
    use super::super::horizon::hike::*;
    use super::*;
    use crate::vesper_world::{RECIPE_FLINT_KNIFE, TILE_AIR};

    fn cross(w: &mut VesperWorld, x: i32) {
        for _ in 0..1200 {
            let dx = f64::from(x) + 0.5 - w.x;
            let on = w.is_grounded();
            if dx.abs() < 0.02 && on {
                return;
            }
            w.step_tick((dx / 0.11).clamp(-1., 1.), on && dx.abs() > 1.2);
        }
        panic!("blocked before {x}");
    }

    pub(super) fn shore(knife: bool) -> VesperWorld {
        let mut w = landing(142);
        for _ in 0..30 {
            w.step_tick(0., false);
        }
        if knife {
            cross(&mut w, 43);
            pick(&mut w, 42, 2);
            pick(&mut w, 41, 2);
            assert!(w.craft_mineral_tool(RECIPE_FLINT_KNIFE));
        }
        cross(&mut w, -9);
        for y in 0..=24 {
            assert_eq!(floor(&w), y);
            pick(&mut w, -9, y);
            settle(&mut w);
        }
        assert_eq!(floor(&w), 44);
        assert_eq!(w.inventory, [0, 1, 16, if knife { 8 } else { 7 }, 1, 0]);
        assert_eq!(&w.roots_frame(126)[..7], &[WHL, -10, 44, 0, 1, -8, 43]);
        w.step_tick(0., false);
        build(&mut w, -8, 43, TILE_LUMEN);
        assert_eq!(w.roots_frame(126)[3], if knife { 2 } else { 1 });
        w
    }

    #[test]
    fn a_paid_lamp_guides_one_tooth() {
        let mut w = reopen(&shore(true));
        let epoch = w.terrain_epoch;
        assert_eq!((w.copper, w.inventory[4]), (0, 0));
        let before = w.encode_save();
        assert!(!w.mine(w.world_session_id + 1, 99999, -10, 44));
        assert_eq!(before, w.encode_save());
        pick(&mut w, -10, 44);
        assert_eq!(w.terrain_epoch, epoch + 1);
        assert_eq!(w.inventory, [0, 1, 16, 9, 1, 0]);
        assert!(w.is_grounded() && w.is_placed_lumen(-8, 43));
        assert_eq!(w.copper, 1);
        assert_eq!(w.tile(-10, 44), TILE_AIR);
        let mut w = reopen(&w);
        w.step_tick(0., false);
        build(&mut w, -10, 44, TILE_STONE);
        let mut w = reopen(&w);
        assert_ne!(w.roots_frame(126)[0], WHL);
        pick(&mut w, -10, 44);
        assert_eq!((w.copper, w.inventory[4]), (1, 1));
    }

    #[test]
    fn the_socket_is_not_a_tool_and_requires_a_clear_gallery() {
        let mut unarmed = shore(false);
        assert_eq!(
            unarmed.work_mine(
                unarmed.world_session_id,
                unarmed.clock_ticks as u64 + 1,
                -10,
                44
            ),
            crate::vesper_world::MINE_INSUFFICIENT_TOOL
        );
        assert_eq!((unarmed.copper, unarmed.inventory[4]), (0, 0));

        let mut w = shore(true);
        let mut full = reopen(&w);
        full.inventory[4] = MAX_EDITS as i32;
        assert_eq!(full.roots_frame(126)[3], 1);
        assert_eq!(full.cave_yield(-10, 44), None);
        w.step_tick(0., true);
        assert_eq!(w.roots_frame(126)[3], 1);
        settle(&mut w);
        assert_eq!(w.roots_frame(126)[3], 2);
        w.step_tick(0., false);
        build(&mut w, -11, 41, TILE_STONE);
        assert_ne!(w.roots_frame(126)[0], WHL);
        let mut obstructed = reopen(&w);
        pick(&mut obstructed, -10, 44);
        assert_eq!((obstructed.copper, obstructed.inventory[4]), (1, 0));
        pick(&mut w, -11, 41);
        assert_eq!(w.roots_frame(126)[3], 2);
        pick(&mut w, -8, 43);
        assert_eq!(&w.roots_frame(126)[..4], &[WHL, -10, 44, 0]);
        pick(&mut w, -10, 44);
        assert_eq!((w.copper, w.inventory[4]), (1, 1));
    }

    #[test]
    fn an_earned_jump_keeps_the_tail_visible_with_or_without_a_viewport() {
        let mut w = reopen(&shore(true));
        let mut cold = w.clone();
        let mut view = [0; 32 * 24];
        assert_eq!(w.sample_field(-24, 30, 32, 24, &mut view), view.len());
        assert!(w.view_proves_air(-13, 34, 10));
        let before = w.river_view_stats();
        let mut far = false;
        for tick in 0..80 {
            let axis = if tick < 37 { 1. } else { -1. };
            let jump = tick == 1 || tick == 45;
            w.step_tick(axis, jump);
            cold.step_tick(axis, jump);
            let page = w.roots_frame(126);
            assert_eq!(page, cold.roots_frame(126));
            assert_eq!(&page[..3], &[WHL, -10, 44], "lost the whale at tick {tick}");
            far |= w.x > -5.5;
        }
        assert!(far);
        assert_eq!(before, w.river_view_stats());
    }

    #[test]
    fn a_stationary_view_rechecks_every_edit_and_the_entire_lamp_cycle() {
        let mut w = shore(true);
        let mut view = [0; 32 * 24];
        w.sample_field(-24, 30, 32, 24, &mut view);
        let before = w.river_view_stats();
        w.step_tick(0., false);
        build(&mut w, -11, 41, TILE_STONE);
        assert_ne!(w.roots_frame(126)[0], WHL);
        pick(&mut w, -11, 41);
        assert_eq!(w.roots_frame(126)[3], 2);
        pick(&mut w, -8, 43);
        assert_eq!(w.roots_frame(126)[3], 0);
        w.step_tick(0., false);
        build(&mut w, -8, 43, TILE_LUMEN);
        assert_eq!(w.roots_frame(126)[3], 2);
        pick(&mut w, -10, 44);
        w.step_tick(0., false);
        build(&mut w, -10, 44, TILE_STONE);
        assert_ne!(w.roots_frame(126)[0], WHL);
        assert_eq!((w.copper, w.inventory[4]), (1, 1));
        assert_eq!(before, w.river_view_stats());
    }

    #[test]
    fn raw_water_or_a_partial_view_cannot_prove_a_hidden_hall_is_dry() {
        let mut w = landing(142);
        w.x = -17.5;
        w.y = 7.5;
        assert_eq!(w.continental_cell(-18, 7).unwrap().matter, Matter::Water);
        let mut view = [0; 32 * 24];
        w.sample_field(-26, 1, 32, 24, &mut view);
        assert!(!w.view_proves_air(-18, 7, 1));
        assert_eq!(w.roots_frame(126), [0; 28]);
        let w = shore(true);
        w.sample_field(-12, 30, 32, 24, &mut view);
        assert!(!w.view_proves_air(-13, 34, 10));
        assert_eq!(&w.roots_frame(126)[..4], &[WHL, -10, 44, 2]);
    }

    #[test]
    fn surveyed_galleries_have_a_dry_silhouette_and_a_visible_vein() {
        // Geometry fixtures only. Move the observer, never a terrain cell.
        for (seed, x, y, side, kind) in [
            (142, -10, 44, 1, 2),
            (-905, 179, 30, -1, 2),
            (131, -117, 9, -1, 2),
            (137, -78, 28, 1, 3),
        ] {
            let mut w = landing(seed);
            w.x = f64::from(x + side) + 0.5;
            w.y = f64::from(y) - 0.7225;
            assert!(w.is_grounded() && w.edits.is_empty());
            let before = w.encode_save();
            let p = w.roots_frame(126);
            assert_eq!(&p[..7], &[WHL, x, y, 0, side, x + 2 * side, y - 1]);
            assert_eq!(p[8], kind);
            assert_eq!(i32::from(w.exposed_mineral_hint(x, y)), kind);
            for u in -3..=6 {
                let col = x + u * side;
                assert_eq!(w.natural(col, y), TILE_STONE);
                assert!((1..=10).all(|rise| w.open_dry((col, y - rise))));
            }
            assert_eq!(w.encode_save(), before);
            assert_eq!(reopen(&w).roots_frame(126), p);
        }
    }

    #[test]
    fn a_live_sun_still_owns_the_page_beside_an_exposed_iron_bed() {
        let mut w = landing(-71432969);
        w.x = 239.5;
        w.y = 34.2775;
        assert_eq!(w.exposed_mineral_hint(240, 35), 3);
        assert_eq!(&w.roots_frame(126)[..3], &[0x5355_4e31, 237, 35]);
    }
}
