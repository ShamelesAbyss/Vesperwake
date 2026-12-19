use eidolith::{
    chunk::{Chunk, CHUNK_SIDE},
    genesis::*,
};
#[test]
fn shores_spawn_layers() {
    for size in Size::ALL {
        let (w, h) = size.dimensions();
        for seed in (0..64).chain([i64::MIN, i64::MAX, -1]) {
            let world = World::choose(size, Some(seed), || panic!());
            for (x, b) in [
                (-w / 2, Habitat::AuroralSea),
                (-3 * w / 8 - 1, Habitat::AuroralSea),
                (3 * w / 8, Habitat::Dreadtide),
                (w / 2 - 1, Habitat::Dreadtide),
            ] {
                for y in world.sea()..world.sea() + 4 {
                    let c = world.cell(x, y).unwrap();
                    assert_eq!((c.habitat, c.matter), (b, Matter::Water));
                }
            }
            let mut visited = [false; 8];
            for y in 0..h {
                visited[world.cell(0, y).unwrap().layer as usize] = true;
            }
            assert!(visited.iter().all(|b| *b));
            for x in -8..=8 {
                let at = |dy| world.cell(x, world.sea() - 5 + dy).unwrap().matter;
                assert_eq!(
                    (at(-2), at(-1), at(0)),
                    (Matter::Air, Matter::Air, Matter::Soil)
                );
            }
            assert_eq!(world.cell(0, h - 2).unwrap().matter, Matter::Bedrock);
            assert_eq!(world.cell(0, h - h / 16).unwrap().matter, Matter::Lava);
            assert!(world.cell(w / 2, 0).is_none() && world.cell(0, h).is_none());
            assert!(world.generate(Chunk { x: i32::MAX, y: 0 }).is_none());
        }
    }
}
#[test]
fn replay_across_signed_chunks() {
    for size in Size::ALL {
        let world = World::choose(size, None, || -81);
        assert_eq!(world.seed, -81);
        let (w, h) = size.dimensions();
        for x in [-w / 2, -1, 0, w / 2 - 1] {
            for y in (0..h).step_by(97) {
                let k = Chunk::from_world(x, y);
                let cells = world.generate(k).unwrap();
                for (idx, c) in cells.iter().enumerate() {
                    let i = idx as i32;
                    assert_eq!(
                        Some(*c),
                        world.cell(
                            k.x * CHUNK_SIDE + i % CHUNK_SIDE,
                            k.y * CHUNK_SIDE + i / CHUNK_SIDE
                        )
                    );
                }
            }
        }
    }
}
