use eidolith::{
    chunk::Viewport,
    genesis::{stream::Stream, *},
};
#[test]
fn eviction_and_restart() {
    for size in Size::ALL {
        let w = World {
            size,
            seed: i64::MIN,
        };
        let y = w.sea() - 5;
        let window = |x| Viewport {
            left: x,
            top: y,
            right: x + 1,
            bottom: y,
        };
        let mut a = Stream::new(w, 2, 2).unwrap();
        assert_eq!(a.advance(window(-1), 1), Some(false));
        assert_eq!(a.advance(window(-1), 1), Some(true));
        a.edit(-1, y, Matter::Air).unwrap();
        a.edit(0, y, Matter::Stone).unwrap();
        assert!(a.edit(1, y, Matter::Stone).is_none());
        let bytes = a.snapshot();
        assert_eq!(bytes.len(), 41);
        for x in [-256, 127, -1] {
            assert_eq!(a.advance(window(x), 2), Some(true));
            assert!(a.resident() <= 2);
        }
        assert_eq!(a.get(-1, y).unwrap().matter, Matter::Air);
        let mut b = Stream::restore(w, 2, 2, &bytes).unwrap();
        assert_eq!(b.snapshot(), bytes);
        b.advance(window(-1), 2).unwrap();
        assert_eq!(a.get(0, y), b.get(0, y));
        for x in [-1, 0] {
            b.edit(x, y, Matter::Soil).unwrap();
        }
        assert_eq!(b.snapshot().len(), 19);
        for i in 0..bytes.len() {
            assert!(Stream::restore(w, 2, 2, &bytes[..i]).is_none());
        }
        let mut bad = bytes.clone();
        bad.copy_within(19..30, 30);
        assert!(Stream::restore(w, 2, 2, &bad).is_none());
        assert!(Stream::restore(World { seed: 7, ..w }, 2, 2, &bytes).is_none());
        assert!(Stream::restore(w, 2, 1, &bytes).is_none());
    }
}
