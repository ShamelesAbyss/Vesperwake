// SPDX-License-Identifier: Apache-2.0
//! Exact price and failure boundaries. The walking test earns the same
//! repair, bait and salvage using only expedition commands.
use super::*;
use crate::{genesis::Size, worldforge::WorldKey};

fn act(w: &mut VesperWorld, verb: i32) -> bool {
    w.roots_use(w.world_session_id, w.roots_frame(3)[1] as u32, verb)
}

#[test]
fn the_beacon_is_a_live_tariff_at_one_bank() {
    for seed in [51, 70, 117] {
        let key = WorldKey { id: [35; 16], seed, size: Size::Tiny };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        let plan = w.world_plan().unwrap();
        let atlas = plan.watershed.as_ref().unwrap().atlas.as_ref().unwrap();
        let (x, surface) = atlas.places[5];
        let y = surface - plan.y_offset;
        let (bx, depth) = atlas.beacon;
        let by = depth - plan.y_offset;
        w.x = f64::from(x) + 0.5;
        w.y = f64::from(y) - 0.721;
        w.inventory[TILE_MOSS as usize] = 1;
        w.step_tick(0., false);
        assert_ne!(w.roots_frame(3)[27] & DARK, 0);
        assert!(w.change_tile(bx-1, by-1, TILE_LUMEN));
        assert!(w.salvage_lit((x,y)));
        assert!(!w.salvage_lit((x-1,y)) && !w.salvage_lit((x,y-1)));
        assert_ne!(w.roots_frame(119)[2] & 32, 0);
        assert!(act(&mut w, CAST));
        let line = w.roots.hearth.line.unwrap();
        while w.clock_ticks < line.bite + BITE_WINDOW/2 - 1 {
            w.step_tick(0., false);
        }
        assert!(!act(&mut w, DREDGE));
        w.step_tick(0., false);
        w.copper = SLOT;
        assert!(!act(&mut w, DREDGE));
        w.copper -= 1;
        let quote = w.roots_frame(3);
        assert_ne!(quote[27] & WRECK_LIGHT, 0);
        assert!(quote[3..7].contains(&DREDGE));
        let pier = w.tile(bx, by);
        assert!(w.change_tile(bx, by, TILE_AIR));
        assert_eq!(w.roots_frame(119)[2] & 32, 0);
        assert_ne!(w.roots_frame(3)[27] & DARK, 0);
        assert!(!act(&mut w, DREDGE));
        w.inventory[TILE_LUMEN as usize] = 1;
        let unlit = w.roots_frame(3);
        assert!(unlit[3..7].contains(&DREDGE));
        assert!(w.change_tile(bx, by, pier));
        let lit = w.roots_frame(3);
        assert_eq!(&lit[3..7], &unlit[3..7]);
        assert_ne!(lit[1], unlit[1]);
        assert!(!w.roots_use(1, unlit[1] as u32, DREDGE));
        assert!(w.change_tile(bx-1, by-1, TILE_AIR));
        assert!(!w.roots_use(1, lit[1] as u32, DREDGE));
        assert_eq!(w.inventory[TILE_MOSS as usize], 1);
        assert_eq!(w.inventory[TILE_LUMEN as usize], 1);
        w.inventory[TILE_LUMEN as usize] = 0;
        assert!(w.change_tile(bx-1, by-1, TILE_LUMEN));
        assert!(act(&mut w, DREDGE));
        assert_eq!(w.copper, SLOT);
        assert_eq!(w.inventory[TILE_MOSS as usize], 0);
        assert_eq!(w.inventory[TILE_LUMEN as usize], 0);
        assert!(!act(&mut w, DREDGE));
    }
}

#[test]
fn brineglass_reprices_only_above_a_deep_lit_wreck() {
    for seed in [51, 70, 117] {
        let key = WorldKey { id: [35; 16], seed, size: Size::Tiny };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        let plan = w.world_plan().unwrap();
        let atlas = plan.watershed.as_ref().unwrap().atlas.as_ref().unwrap();
        let (x, surface) = atlas.places[5];
        let y = surface - plan.y_offset;
        let (bx, depth) = atlas.beacon;
        let by = depth - plan.y_offset;
        w.x = f64::from(x) + 0.5;
        w.y = f64::from(y) - 0.721;
        w.inventory[TILE_MOSS as usize] = 1;
        w.step_tick(0., false);
        assert_ne!(w.roots_frame(3)[27] & DARK, 0);
        assert!(w.change_tile(bx-1, by-1, TILE_LUMEN));
        assert!(w.salvage_lit((x,y)));
        assert!(!w.salvage_lit((x-1,y)) && !w.salvage_lit((x,y-1)));
        assert_ne!(w.roots_frame(119)[2] & 32, 0);
        assert!(act(&mut w, CAST));
        let line = w.roots.hearth.line.unwrap();
        while w.clock_ticks < line.bite + BITE_WINDOW / 2 {
            w.step_tick(0., false);
        }
        let waiting = w.roots_frame(3);
        assert_eq!(waiting[27] & (CRAB | PEARL), CRAB, "seed {seed} at {:?}", line.float);
        let mut early = w.clone();
        assert!(act(&mut early, DREDGE));
        assert_eq!(early.copper, 1);
        for _ in 1..CLIMB {
            w.step_tick(0., false);
        }
        assert_eq!(w.roots_frame(3)[27] & (CRAB | PEARL), CRAB);
        w.step_tick(0., false);
        let raised = w.roots_frame(3);
        assert_eq!(raised[27] & (CRAB | PEARL), CRAB | PEARL);
        assert_ne!(waiting[1], raised[1]);
        assert!(!w.roots_use(1, waiting[1] as u32, DREDGE));
        assert_eq!(w.inventory[TILE_MOSS as usize], 1);

        let mut capped = w.clone();
        capped.copper = SLOT - 1;
        assert_eq!(capped.roots_frame(3)[27] & (CRAB | PEARL), 0);
        assert!(!capped.roots_use(1, raised[1] as u32, DREDGE));
        assert!(act(&mut capped, DREDGE));
        assert_eq!(capped.copper, SLOT);

        let mut shelf = w.clone();
        assert!(shelf.change_tile(line.float.0, line.float.1 + 2, crate::vesper_world::TILE_STONE));
        let lower = shelf.roots_frame(3);
        assert_eq!(lower[27] & (CRAB | PEARL), 0);
        assert!(!shelf.roots_use(1, raised[1] as u32, DREDGE));
        assert!(act(&mut shelf, DREDGE));
        assert_eq!(shelf.copper, 1);

        let mut dark = w.clone();
        assert!(dark.change_tile(bx - 1, by - 1, TILE_AIR));
        assert_eq!(dark.roots_frame(3)[27] & (WRECK_LIGHT | CRAB | PEARL), 0);
        assert!(!dark.roots_use(1, raised[1] as u32, DREDGE));
        assert_eq!(dark.inventory[TILE_MOSS as usize], 1);

        let mut timeout = w.clone();
        while timeout.clock_ticks < line.end {
            timeout.step_tick(0., false);
        }
        assert!(!act(&mut timeout, DREDGE));
        assert_eq!((timeout.copper, timeout.inventory[TILE_MOSS as usize]), (0, 1));
        let mut cold = VesperWorld::decode_save(&w.encode_save(), 2).unwrap();
        assert!(!act(&mut cold, DREDGE));
        assert_eq!(cold.inventory[TILE_MOSS as usize], 1);

        assert!(act(&mut w, DREDGE));
        assert!(!act(&mut w, DREDGE));
        let back = VesperWorld::decode_save(&w.encode_save(), 3).unwrap();
        assert_eq!((back.copper, back.inventory[TILE_MOSS as usize]), (2, 0));
        assert_eq!(back.inventory[TILE_LUMEN as usize], 0);
        println!("BRINEGLASS {seed} at {:?} tick {}", line.float, w.clock_ticks);
    }
}
