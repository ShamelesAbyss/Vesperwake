//! Cross-module regression. No independent save writer or gameplay activation.
use eidolith::{
    cataclysm::{encounters::*, frontier::*, *},
    chunk::{Chunk, Viewport},
    genesis::{stream::Stream, *},
};

#[test]
fn sixth_victory_changes_art_without_replacing_a_build() {
    let world = World {
        size: Size::Tiny,
        seed: 8,
    };
    let id = Identity { world, slot_id: 17 };
    for kind in [Blight::Nullbloom, Blight::GildedRot] {
        let mut history = History::new(id, Difficulty::Easy, kind);
        let y = world.surface(0).unwrap() + if kind == Blight::Nullbloom { 5 } else { 0 };
        let key = Chunk::from_world(0, y);
        let mut stream = Stream::new(world, 1, 2).unwrap();
        let view = Viewport {
            left: 0,
            right: 1,
            top: y,
            bottom: y,
        };
        assert_eq!(stream.advance(view, 1), Some(true));
        let material = stream.get(0, y).unwrap().matter;
        let g = Ground {
            material,
            protected: false,
            damp: true,
            ward: Ward::None,
        };
        let mut field = Field::empty(&history, key).unwrap();
        assert!(field.plant(0, y, g));
        stream.edit(1, y, Matter::Ice).unwrap();
        let edits = stream.snapshot();
        let blight = field.encode();
        let mut stock = Stock {
            silver: 11,
            slag: 4,
            ..Stock::default()
        };
        let before = field.visual(&history, 0, y, g, true);
        assert_eq!(before, if kind == Blight::Nullbloom { 1 } else { 17 });
        for (i, boss) in Boss::ALL.into_iter().take(6).enumerate() {
            let p = boss.profile();
            let mut f = Fight::summon(&history, boss, p.arena, p.offering).unwrap();
            assert!(!stock.craft(&history, Craft::DawnForge));
            f.hit(f.health());
            let (event, relic) = f.claim(&mut history).unwrap();
            assert_eq!(relic, Some(p.relic));
            assert_eq!(matches!(event, Victory::Sundering(_)), i == 5);
            history = History::decode(id, &history.encode()).unwrap();
            assert_eq!(
                field.visual(&history, 0, y, g, true),
                if i == 5 { before | 32 } else { before }
            );
        }
        assert!(stock.craft(&history, Craft::DawnForge));
        assert!(stock.craft(&history, Craft::Wings));
        let loaded = Field::decode(&history, key, &blight).unwrap();
        assert_eq!(loaded.visual(&history, 0, y, g, true), before | 32);
        assert_eq!(loaded.visual(&history, 0, y, g, false), 0);
        assert_eq!(
            loaded.visual(
                &history,
                0,
                y,
                Ground {
                    protected: true,
                    ..g
                },
                true
            ),
            0
        );
        assert_eq!(stream.snapshot(), edits);
        let mut restored = Stream::restore(world, 1, 2, &edits).unwrap();
        restored.advance(view, 1).unwrap();
        assert_eq!(restored.get(1, y).unwrap().matter, Matter::Ice);
        assert!(matches!(
            history
                .difficulty()
                .tuning()
                .death(HeroRule::default(), 100),
            Death::Return { .. }
        ));
    }
}
