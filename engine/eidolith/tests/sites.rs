use eidolith::{
    chunk::Chunk,
    genesis::{sites::*, *},
};
#[test]
fn anchors_follow_real_terrain() {
    let w = World {
        size: Size::Tiny,
        seed: 8,
    };
    let mut count = 0;
    let mut layers = [false; 8];
    let mut seas = [false; 2];
    for cy in 0..16 {
        for cx in -16..16 {
            let key = Chunk { x: cx, y: cy };
            let chunk = w.generate(key).unwrap();
            let Some(s) = w.landmark(key, &chunk) else {
                continue;
            };
            count += 1;
            assert_eq!(w.landmark(key, &chunk), Some(s));
            let sample = |x, y| w.cell(x, y).map(|c| c.matter);
            assert!(s.supported(sample));
            assert!(!s.supported(|x, y| if x == s.x && y == s.y + 1 {
                Some(Matter::Air)
            } else {
                sample(x, y)
            }));
            assert!(!s.supported(|x, y| if x == s.x && y == s.y - 1 {
                Some(Matter::Stone)
            } else {
                sample(x, y)
            }));
            assert_eq!(s.piece(s.x, s.y), Some(Piece::Pier));
            layers[w.cell(s.x, s.y).unwrap().layer as usize] = true;
            if s.habitat == Habitat::AuroralSea {
                seas[0] = true;
            }
            if s.habitat == Habitat::Dreadtide {
                seas[1] = true;
            }
            if let Some(mut lock) = s.lock() {
                let mut order = vec![];
                for dx in [-2, 0, 2] {
                    let Some(Piece::Rune(n)) = s.piece(s.x + dx, s.y - 3) else {
                        panic!()
                    };
                    order.push(n);
                }
                assert_eq!(lock.touch(order[1]), Outcome::Reset);
                assert_eq!(lock.touch(order[0]), Outcome::Advance);
                assert_eq!(lock.touch(order[1]), Outcome::Advance);
                assert_eq!(lock.touch(order[2]), Outcome::Unlocked);
                assert_eq!(lock.touch(order[2]), Outcome::AlreadyOpen);
            }
        }
    }
    println!("{count} sites, layers {layers:?}, seas {seas:?}");
    assert!(count > 20 && layers.iter().all(|v| *v) && seas == [true, true]);
}

#[test]
fn infernal_shelves_in_each_profile() {
    for size in Size::ALL {
        for seed in [-1, 0, 8, i64::MAX] {
            let w = World { size, seed };
            let y = size.dimensions().1 * 15 / 16 - 8;
            let mut found = false;
            for x in 0..4 {
                let k = Chunk { x, y: y / 32 };
                let cells = w.generate(k).unwrap();
                if let Some(site) = w.landmark(k, &cells) {
                    assert_eq!(site.habitat, Habitat::Infernum);
                    assert!(site.supported(|x, y| w.cell(x, y).map(|v| v.matter)));
                    found = true;
                }
            }
            assert!(found);
        }
    }
}
