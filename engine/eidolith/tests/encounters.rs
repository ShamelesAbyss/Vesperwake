use eidolith::{
    cataclysm::{encounters::*, *},
    genesis::*,
};
fn history(blight: Blight) -> History {
    History::new(
        Identity {
            world: World {
                seed: 33,
                size: Size::Medium,
            },
            slot_id: 10,
        },
        Difficulty::Medium,
        blight,
    )
}
#[test]
fn warning_freezes_and_rewards_once() {
    for b in [Blight::Nullbloom, Blight::GildedRot] {
        let mut h = history(b);
        let mut rewards = Vec::new();
        for boss in Boss::ALL {
            let p = boss.profile();
            if !h.admits(boss) {
                continue;
            }
            assert!(
                Fight::summon(&h, boss, Arena::Region(Habitat::Rimepeak), p.offering).is_none()
            );
            let mut fight = Fight::summon(&h, boss, p.arena, p.offering).unwrap();
            assert!(fight.claim(&mut h).is_none());
            assert!(matches!(fight.tick([30, 0]), Step::Approach(_)));
            let max = fight.health();
            for phase in 1..=3 {
                assert_eq!(fight.phase(), phase);
                let Step::Warn(area, ticks) = fight.tick([1, 2]) else {
                    panic!()
                };
                if phase < 3 {
                    fight.hit(max / 3 + 1);
                }
                for _ in 1..ticks {
                    assert_eq!(fight.tick([15, 15]), Step::Windup);
                }
                assert_eq!(fight.tick([15, 15]), Step::Impact(area));
                assert!(
                    area.affects([1, 2], false)
                        && !area.affects([1, 2], true)
                        && !area.hits([15, 15])
                );
                for _ in 0..38 - 6 * fight.phase() {
                    assert_eq!(fight.tick([1, 1]), Step::Recover);
                }
            }
            fight.hit(u32::MAX);
            let (_, Some(relic)) = fight.claim(&mut h).unwrap() else {
                panic!()
            };
            assert!(!rewards.contains(&relic));
            rewards.push(relic);
            assert!(fight.claim(&mut h).is_none());
            let mut repeat = Fight::summon(&h, boss, p.arena, p.offering).unwrap();
            repeat.hit(u32::MAX);
            assert_eq!(repeat.claim(&mut h), Some((Victory::Repeat, None)));
        }
        assert_eq!(rewards.len(), 9);
    }
}
#[test]
fn crafting_and_difficulty() {
    let mut h = history(Blight::Nullbloom);
    let mut stock = Stock {
        silver: 14,
        slag: 6,
        crystal: 5,
        amber: 5,
        forge: false,
    };
    assert!(!stock.craft(&h, Craft::DawnForge));
    for boss in Boss::ALL.iter().take(7) {
        h.defeat(*boss).unwrap();
    }
    assert!(!stock.craft(&h, Craft::Wings));
    assert!(stock.craft(&h, Craft::DawnForge));
    let before = stock.clone();
    assert!(!stock.craft(&h, Craft::MarrowBow));
    assert_eq!(stock, before);
    assert!(stock.craft(&h, Craft::Wings) && stock.craft(&h, Craft::HollowMail));
    let easy = Difficulty::Easy.tuning();
    let hard = h.difficulty().tuning();
    assert!(easy.damage(10) < hard.damage(10) && easy.warning_ticks > hard.warning_ticks);
    assert!(easy.submerged(10, true) > hard.submerged(10, true));
}
