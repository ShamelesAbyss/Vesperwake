use eidolith::{cataclysm::*, genesis::*};
fn identity() -> Identity {
    Identity {
        world: World {
            size: Size::Tiny,
            seed: -10,
        },
        slot_id: 17,
    }
}
#[test]
fn history_survives_every_checkpoint() {
    let id = identity();
    for difficulty in [Difficulty::Easy, Difficulty::Medium, Difficulty::Hard] {
        for blight in [Blight::Nullbloom, Blight::GildedRot] {
            for offset in 0..7 {
                let mut h = History::new(id, difficulty, blight);
                let eligible: Vec<_> = Boss::ALL.into_iter().filter(|b| h.admits(*b)).collect();
                assert_eq!(eligible.len(), 7);
                for i in 0..7 {
                    if i < 6 {
                        assert!(h.defeat(Boss::StarWarden).is_none());
                        assert_eq!(h.difficulty(), difficulty);
                    }
                    let b = eligible[(i + offset) % 7];
                    let event = h.defeat(b);
                    assert_eq!(
                        event,
                        Some(if i == 5 {
                            Victory::Sundering(b)
                        } else {
                            Victory::First(b)
                        })
                    );
                    h = History::decode(id, &h.encode()).unwrap();
                    assert_eq!(h.count(), i + 1);
                    assert_eq!(h.age() == Age::Ascension, i >= 5);
                    let bytes = h.encode();
                    assert_eq!(h.defeat(b), Some(Victory::Repeat));
                    assert_eq!(h.encode(), bytes);
                }
                assert_eq!(h.difficulty(), Difficulty::Hard);
                assert!(h.defeat(Boss::StarWarden).is_some());
                assert_eq!(h.count(), 7);
                assert_eq!(History::decode(id, &h.encode()).unwrap(), h);
                assert!(matches!(
                    h.difficulty().tuning().death(HeroRule::default(), u64::MAX),
                    Death::Return { .. }
                ));
                assert_eq!(
                    difficulty.tuning().death(HeroRule::PermanentDeath, 0),
                    Death::RetireHero
                );
            }
        }
    }
}
#[test]
fn reject_foreign_or_impossible() {
    let id = identity();
    let bytes = History::new(id, Difficulty::Easy, Blight::Nullbloom).encode();
    for i in 0..bytes.len() {
        assert!(History::decode(id, &bytes[..i]).is_none());
    }
    assert!(History::decode(Identity { slot_id: 18, ..id }, &bytes).is_none());
    for (i, n) in [(4, 2), (32, 3), (33, 0), (34, 128), (35, 1), (41, 255)] {
        let mut bad = bytes.clone();
        bad[i] = n;
        assert!(History::decode(id, &bad).is_none());
    }
}
#[test]
fn resources_are_non_destructive() {
    let id = identity();
    let mut h = History::new(id, Difficulty::Medium, Blight::GildedRot);
    let old = h.clone();
    for b in Boss::ALL.iter().take(6) {
        h.defeat(*b).unwrap();
    }
    let mut seen = [false; 2];
    for y in 180..510 {
        for x in -100..100 {
            if let Some(m) = h.deposit(x, y, false) {
                seen[m as usize] = true;
                assert!(old.deposit(x, y, false).is_none() && h.deposit(x, y, true).is_none());
                assert_eq!(h.deposit(x, y, false), Some(m));
            }
        }
    }
    assert_eq!(seen, [true, true]);
}
