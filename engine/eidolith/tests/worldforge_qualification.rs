use eidolith::chunk::{Viewport, CHUNK_SIDE};
use eidolith::genesis::{Matter, Size};
use eidolith::worldforge::{Deposit, Growth, Sample, SaveError, WorldKey, WorldSession};

fn key(id: u8, seed: i64, size: Size) -> WorldKey {
    WorldKey {
        id: [id; 16],
        seed,
        size,
    }
}

fn point(x: i32, y: i32) -> Viewport {
    Viewport { left: x, top: y, right: x, bottom: y }
}

// This is deliberately independent of Rust Hash, debug text and native byte order.
// GENESIS descriptor IDs have explicit u8 representation; map WorldForge enums
// explicitly rather than relying on their declaration order.
fn absorb(h: &mut u64, bytes: impl IntoIterator<Item = u8>) {
    for b in bytes {
        *h = (*h ^ u64::from(b)).wrapping_mul(0x0000_0100_0000_01b3);
    }
}

fn absorb_sample(h: &mut u64, s: Sample) {
    let ore = match s.deposit {
        None => 0,
        Some(Deposit::RootAmber) => 1,
        Some(Deposit::PrismQuartz) => 2,
        Some(Deposit::BasaltIron) => 3,
    };
    let flora = match s.growth {
        None => 0,
        Some(Growth::ReedColony) => 1,
        Some(Growth::FrostPine) => 2,
        Some(Growth::GlowShelf) => 3,
    };
    absorb(h, [s.cell.layer as u8, s.cell.habitat as u8, s.cell.matter as u8, ore, flora]);
}

#[test]
fn frozen_v1_cross_seam_signatures() {
    // Both axes cross 32-tile boundaries; x includes negative chunk addressing.
    const VIEW: Viewport = Viewport { left: -65, top: 159, right: 32, bottom: 321 };
    for (seed, expected) in [
        (82, 0xcd90_29fa_b86b_4c13),
        (-17, 0x8cfa_9901_f218_0889),
        (i64::MIN, 0x17b3_4859_168f_9aed),
        (i64::MAX, 0xdc2c_7cfb_f215_73ab),
    ] {
        let k = key(9, seed, Size::Tiny);
        let mut w = WorldSession::new(k, 36, 0).unwrap();
        let mut ready = false;
        for _ in 0..12 {
            if w.advance(VIEW, 3) == Some(true) {
                ready = true;
                break;
            }
        }
        assert!(ready);
        let mut h = 0xcbf2_9ce4_8422_2325;
        for x in VIEW.left..=VIEW.right {
            absorb(&mut h, w.surface(x).unwrap().to_le_bytes());
            for y in VIEW.top..=VIEW.bottom {
                absorb_sample(&mut h, w.sample(x, y).unwrap());
            }
        }
        eprintln!("seed={seed} v1={h:#018x}");
        assert_eq!(h, expected, "v1 changed for seed {seed}");
    }
}

#[test]
fn world_identity_reopen_and_failed_edits_are_isolated() {
    let a = key(1, -17, Size::Tiny);
    let b = key(2, -17, Size::Tiny);
    let mut left = WorldSession::new(a, 1, 1).unwrap();
    let mut right = WorldSession::new(b, 1, 1).unwrap();
    let x = -32;
    let y = left.surface(x).unwrap();
    let p = point(x, y);
    assert_eq!(left.advance(p, 1), Some(true));
    assert_eq!(right.advance(p, 1), Some(true));
    let base = left.sample(x, y).unwrap();
    assert_ne!(base.cell.matter, Matter::Air);
    assert_eq!(right.sample(x, y), Some(base));
    assert_eq!(left.edit(x, y, Matter::Air), Some(()));
    let save = left.snapshot();
    let adjacent = left.sample(x + 1, y).unwrap();
    let replacement = if adjacent.cell.matter == Matter::Water { Matter::Air } else { Matter::Water };
    assert_ne!(adjacent.cell.matter, Matter::Bedrock);
    assert_eq!(left.edit(x + 1, y, replacement), None);
    assert_eq!(left.sample(x + 1, y), Some(adjacent));
    assert_eq!(left.snapshot(), save);
    assert_eq!(right.sample(x, y), Some(base));

    assert_eq!(left.advance(point(x + CHUNK_SIDE, y), 1), Some(true));
    assert!(left.sample(x, y).is_none());
    assert_eq!(left.snapshot(), save);
    assert_eq!(left.advance(p, 1), Some(true));
    assert_eq!(left.sample(x, y).unwrap().cell.matter, Matter::Air);
    for other in [b, key(1, 17, Size::Tiny), key(1, -17, Size::Small)] {
        assert!(matches!(WorldSession::reopen(other, 1, 1, &save), Err(SaveError::WrongWorld)));
    }
    assert!(matches!(WorldSession::reopen(a, 1, 0, &save), Err(SaveError::InvalidBody)));
    let mut truncated = save.clone();
    truncated.pop();
    assert!(matches!(WorldSession::reopen(a, 1, 1, &truncated), Err(SaveError::InvalidBody)));

    let mut reopened = WorldSession::reopen(a, 1, 1, &save).unwrap();
    assert_eq!(reopened.resident_chunks(), 0);
    assert_eq!(reopened.advance(p, 1), Some(true));
    assert_eq!(reopened.sample(x, y).unwrap().cell.matter, Matter::Air);
    assert_eq!(reopened.snapshot(), save);
    assert_eq!(reopened.edit(x, y, base.cell.matter), Some(()));
    assert_eq!(reopened.sample(x, y), Some(base));
    assert_eq!(reopened.snapshot(), WorldSession::new(a, 1, 1).unwrap().snapshot());
}

#[test]
fn four_chunk_viewport_publishes_only_when_complete_within_budget() {
    let mut w = WorldSession::new(key(3, 82, Size::Tiny), 4, 0).unwrap();
    let view = Viewport { left: -1, top: 159, right: 0, bottom: 160 };
    let mut dst = [0xa5; 5];
    for i in 1..=4 {
        assert_eq!(w.advance(view, 1), Some(i == 4));
        assert_eq!(w.resident_chunks(), i);
        let got = w.write_viewport(view, &mut dst, |x, y, _| (x + 1 + (y - 159) * 2) as u8);
        if i < 4 {
            assert_eq!(got, None);
            assert_eq!(dst, [0xa5; 5]);
        } else {
            assert_eq!(got, Some(4));
            assert_eq!(dst, [0, 1, 2, 3, 0xa5]);
        }
    }
}

#[test]
fn fixed_seed_worldwide_composition_is_distinct_under_single_chunk_residency() {
    const EXPECTED: [(i64, [usize; 4]); 2] = [
        (82, [6335, 7522, 5848, 3249]),
        (-17, [6199, 3902, 1925, 10046]),
    ];
    for (seed, expected) in EXPECTED {
        let mut w = WorldSession::new(key(4, seed, Size::Tiny), 1, 0).unwrap();
        let (width, height) = Size::Tiny.dimensions();
        let mut totals = [0; 4];
        for left in (-width / 2..width / 2).step_by(CHUNK_SIDE as usize) {
            for top in (0..height).step_by(CHUNK_SIDE as usize) {
                assert_eq!(w.advance(point(left, top), 1), Some(true));
                assert_eq!(w.resident_chunks(), 1);
                for x in left..left + CHUNK_SIDE {
                    for y in top..top + CHUNK_SIDE {
                        let s = w.sample(x, y).unwrap();
                        totals[0] += usize::from(s.cell.matter == Matter::Water);
                        match s.deposit {
                            Some(Deposit::RootAmber) => totals[1] += 1,
                            Some(Deposit::PrismQuartz) => totals[2] += 1,
                            Some(Deposit::BasaltIron) => totals[3] += 1,
                            None => (),
                        }
                    }
                }
            }
        }
        eprintln!("seed={seed} totals={totals:?}");
        assert!(totals.iter().all(|n| *n > 0));
        assert_eq!(totals, expected, "v1 coast-to-coast composition changed for {seed}");
    }
}
