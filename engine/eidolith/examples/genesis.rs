use eidolith::{
    chunk::{Chunk, MAX_RESIDENT},
    genesis::*,
};
use std::{hint::black_box, time::Instant};
fn main() {
    println!(
        "max resident cell payload {}",
        MAX_RESIDENT * std::mem::size_of::<[Cell; AREA]>()
    );
    for size in Size::ALL {
        let world = World { size, seed: 8 };
        let (w, h) = size.dimensions();
        let mut times = [0u128; 512];
        for (n, t) in times.iter_mut().enumerate() {
            let i = n as i32;
            let k = Chunk::from_world((i * 7919) % w - w / 2, (i * 137) % h);
            let start = Instant::now();
            black_box(world.generate(k).unwrap());
            *t = start.elapsed().as_nanos();
        }
        times.sort_unstable();
        println!(
            "{size:?} {w}x{h} ns median {} p95 {}",
            times[255], times[486]
        );
    }
}
