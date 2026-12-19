use eidolith::genesis::{ecology::Weather, *};
#[test]
fn rain_tracks_edits_and_gaps() {
    for size in Size::ALL {
        let w = World { size, seed: 17 };
        let get = |x, y| w.cell(x, y).map(|c| c.matter);
        let mut falls = 0;
        for x in -512..512 {
            if let Some(f) = w.cascade(x, Weather::Storm, get) {
                falls += 1;
                assert!(w.cascade(x, Weather::Clear, get).is_none());
                assert!(w.cascade(x, Weather::Rain, |_, _| None).is_none());
                assert!(w
                    .cascade(x, Weather::Storm, |a, b| if a != x {
                        Some(Matter::Air)
                    } else {
                        get(a, b)
                    })
                    .is_none());
                assert_eq!(
                    w.cascade(x, Weather::Storm, |a, b| if a == x && b == f.spring + 3 {
                        Some(Matter::Stone)
                    } else {
                        get(a, b)
                    })
                    .unwrap()
                    .end_exclusive,
                    f.spring + 3
                );
                for y in f.spring..f.end_exclusive {
                    assert_eq!(get(x, y), Some(Matter::Air));
                }
            }
        }
        assert_eq!(falls, 4);
        let climate = |t| w.weather(0, t).unwrap();
        assert!((1..256).any(|i| climate(0) != climate(i * 720)));
    }
}
