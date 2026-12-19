use eidolith::genesis::{ecology::*, *};
#[test]
fn live_shores_and_support() {
    let w = World {
        size: Size::Tiny,
        seed: 33,
    };
    let mut dive = Dive {
        breath: 4,
        capacity: 4,
    };
    for (x, dir) in [(-512, 1), (511, -1)] {
        let c = w.cell(x, w.sea()).unwrap();
        let s = dive.step(c, 1, 8, Weather::Storm).unwrap();
        assert_eq!((s.current, s.vertical), (dir, 1));
    }
    assert!(
        dive.step(w.cell(470, w.sea() + 24).unwrap(), 24, -1, Weather::Clear)
            .unwrap()
            .drowning
    );
    dive.step(w.cell(0, w.sea() - 6).unwrap(), 0, 0, Weather::Clear);
    assert_eq!(dive.breath, 4);
    let mut plants = 0;
    for x in -300..300 {
        let y = w.surface(x).unwrap() - 1;
        let sample = |weather, below, stable_ticks| {
            w.patch(Observation {
                x,
                y,
                current: w.cell(x, y).unwrap(),
                below,
                weather,
                tick: 500,
                stable_ticks,
            })
            .unwrap()
        };
        let support = w.cell(x, y + 1);
        let period = community(w.cell(x, y).unwrap().habitat)
            .unwrap()
            .growth_period;
        if sample(Weather::Rain, support, period / 2).plant.is_some() {
            plants += 1;
            assert!(sample(Weather::Clear, support, period / 2).plant.is_none());
            assert!(sample(Weather::Rain, None, 500).plant.is_none());
            assert!(sample(Weather::Rain, support, 0).plant.is_none());
        }
    }
    assert!(plants > 50);
}
#[test]
fn populations_and_responses() {
    let w = World {
        size: Size::Tiny,
        seed: 8,
    };
    for c in COMMUNITIES {
        assert_eq!(community(c.habitat).unwrap().plant, c.plant);
        let predator = c.fauna[1];
        assert_eq!(predator.intent(1, 0, Weather::Clear, 0), Intent::Telegraph);
        assert_eq!(predator.intent(1, 0, Weather::Clear, 50), Intent::Strike);
        assert_eq!(c.fauna[0].intent(1, 0, Weather::Clear, 0), Intent::Flee);
    }
    let mut names = std::collections::BTreeSet::new();
    for x in -512..512 {
        for y in 0..512 {
            let current = w.cell(x, y).unwrap();
            let p = w
                .patch(Observation {
                    x,
                    y,
                    current,
                    below: w.cell(x, y + 1),
                    tick: 480,
                    weather: Weather::Clear,
                    stable_ticks: 480,
                })
                .unwrap();
            if let Some(s) = p.spawn {
                assert!(community(current.habitat)
                    .unwrap()
                    .fauna
                    .iter()
                    .any(|a| a.name == s.name));
                assert!(matches!(current.matter, Matter::Water | Matter::Air));
                names.insert(s.name);
            }
        }
    }
    assert!(names.len() > 12);
}
