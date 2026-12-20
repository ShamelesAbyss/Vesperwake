// SPDX-License-Identifier: Apache-2.0
//! Produce real VSPR snapshots and independent viewport oracles from T8's sole owner.
use eidolith::vesper_world;
use std::{fs, path::PathBuf};
use vesper_world::*;

fn capture(world: &VesperWorld, label: &str) {
    let dir = PathBuf::from(std::env::args_os().nth(1).unwrap());
    fs::create_dir_all(&dir).unwrap();
    let packet: Vec<u8> = world
        .road_frame()
        .iter()
        .flat_map(|x| x.to_le_bytes())
        .collect();
    fs::write(dir.join(format!("{label}.road")), packet).unwrap();
    fs::write(dir.join(format!("{label}.vspr")), world.encode_save()).unwrap();
    let mut tiles = [0; 64 * 64];
    assert_eq!(
        world.sample_viewport(-32, -22, 64, 64, &mut tiles),
        tiles.len()
    );
    fs::write(dir.join(format!("{label}.tiles")), tiles).unwrap();
}

fn main() {
    let mut world = VesperWorld::begin(8, 1);
    for _ in 0..20 {
        world.step_tick(0., false);
    }
    capture(&world, "surface");
    for _ in 0..32 {
        world.step_tick(1., false);
    }
    let x = 4;
    let y = world.surface(x);
    assert_eq!(world.x.floor() as i32, x);
    assert_eq!(world.tile(x, y), TILE_MOSS);
    let start = world.inventory;
    capture(&world, "walk");
    assert_eq!(world.work_mine(1, 1, x, y), MINE_MINED);
    assert_eq!(world.tile(x, y), TILE_AIR);
    assert_eq!(world.inventory[1], start[1] + 1);
    assert_ne!(world.place(1, 1, x, y, TILE_MOSS), PLACE_READY);
    assert_eq!(world.inventory[1], start[1] + 1);
    capture(&world, "mined");
    assert_eq!(world.place(1, 2, x, y, TILE_MOSS), PLACE_READY);
    assert_eq!(world.inventory, start);
    for axis in [1., -1.] {
        for _ in 0..4 {
            world.step_tick(axis, false);
        }
    }
    let mut reopened = VesperWorld::decode_save(&world.encode_save(), 2).unwrap();
    assert_eq!(reopened.inventory, start);
    assert_eq!(reopened.tile(x, y), TILE_MOSS);
    capture(&reopened, "restored");
    while reopened.clock_ticks < 5400 {
        reopened.step_tick(0., false);
    }
    capture(&reopened, "clear");
    println!("T8_VESPER_WORLD_ROUTE_PASS");
}
