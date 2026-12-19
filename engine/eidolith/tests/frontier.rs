use eidolith::{
    cataclysm::{frontier::*, *},
    chunk::Chunk,
    genesis::*,
};
fn history(b: Blight) -> History {
    History::new(
        Identity {
            world: World {
                size: Size::Tiny,
                seed: 8,
            },
            slot_id: 1,
        },
        Difficulty::Easy,
        b,
    )
}
fn ground(b: Blight) -> Ground {
    Ground {
        material: if b == Blight::Nullbloom {
            Matter::Stone
        } else {
            Matter::Soil
        },
        protected: false,
        ward: Ward::None,
        damp: true,
    }
}
#[test]
fn spread_and_containment() {
    for kind in [Blight::Nullbloom, Blight::GildedRot] {
        let mut h = history(kind);
        let g = ground(kind);
        let key = Chunk { x: -1, y: 6 };
        let mut left = Field::empty(&h, key).unwrap();
        let mut right = Field::empty(&h, Chunk { x: 0, y: 6 }).unwrap();
        for y in 192..224 {
            assert!(left.plant(-1, y, g));
        }
        let protected = Ground {
            protected: true,
            ..g
        };
        let ward = Ground {
            ward: if kind == Blight::Nullbloom {
                Ward::Resonator
            } else {
                Ward::Firebreak
            },
            ..g
        };
        let sample = |x, y| {
            Some(if x == 1 {
                ward
            } else if y == 195 {
                protected
            } else {
                g
            })
        };
        for _ in 0..12 {
            let l = left
                .advance(&h, true, sample, |x, y| left.compatible_level(&right, x, y))
                .unwrap();
            let r = right
                .advance(&h, true, sample, |x, y| right.compatible_level(&left, x, y))
                .unwrap();
            assert!(l.compatible_level(&right, 0, 193).is_none());
            let restored = Field::decode(&h, key, &left.encode()).unwrap();
            assert_eq!(
                l,
                restored
                    .advance(&h, true, sample, |x, y| restored
                        .compatible_level(&right, x, y))
                    .unwrap()
            );
            left = l;
            right = r;
        }
        assert!((192..224).any(|y| right.level(0, y).unwrap() > 0));
        for y in 192..224 {
            assert_eq!(right.level(1, y), Some(0));
            assert_eq!(right.level(2, y), Some(0));
        }
        assert_eq!(left.level(-1, 195), Some(0));
        let old = left.manifestation(&h, -1, 193, g, true).unwrap();
        for b in Boss::ALL.iter().take(6) {
            h.defeat(*b).unwrap();
        }
        let new = left.manifestation(&h, -1, 193, g, true).unwrap();
        assert_ne!(old.growth, new.growth);
        assert_ne!(old.enemy, new.enemy);
        assert!(!old.awakened_site && new.awakened_site);
        assert!(left.manifestation(&h, -1, 193, protected, true).is_none());
        assert_eq!(left.harvest(-1, 193, g), Some(kind));
        assert_eq!(left.harvest(-1, 193, g), None);
        let bytes = left.encode();
        for n in 0..bytes.len() {
            assert!(Field::decode(&h, key, &bytes[..n]).is_none());
        }
        assert!(Field::decode(&h, Chunk { x: 0, y: 6 }, &bytes).is_none());
    }
}
#[test]
fn storm_direction_and_age_diverge() {
    let k = Chunk { x: 0, y: 4 };
    for b in [Blight::Nullbloom, Blight::GildedRot] {
        let mut h = history(b);
        let g = ground(b);
        let mut f = Field::empty(&h, k).unwrap();
        for y in 128..160 {
            f.plant(15, y, g);
        }
        let ground = |_, _| Some(g);
        let f = f.advance(&h, true, ground, |_, _| None).unwrap();
        let a = f.advance(&h, true, ground, |_, _| None).unwrap();
        let z = f.advance(&h, false, ground, |_, _| None).unwrap();
        assert_eq!(a == z, b == Blight::Nullbloom);
        for boss in Boss::ALL.iter().take(6) {
            h.defeat(*boss).unwrap();
        }
        let evolved = f.advance(&h, true, ground, |_, _| None).unwrap();
        assert!(evolved.encode().len() > a.encode().len());
    }
}

#[test]
fn delayed_admission() {
    let h = history(Blight::Nullbloom);
    let mut a = Field::empty(&h, Chunk { x: 0, y: 1 }).unwrap();
    let g = ground(h.blight());
    assert!(a.plant(31, 40, g));
    let a = a.resume(51).unwrap();
    let b = Field::empty(&h, Chunk { x: 1, y: 1 }).unwrap();
    assert_eq!(b.compatible_level(&a, 31, 40), None);
    let b = b.resume(51).unwrap();
    assert_eq!(b.compatible_level(&a, 31, 40), Some(1));
    assert!(a.resume(50).is_none());
}
