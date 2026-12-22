use eidolith::chunk::Viewport;
use eidolith::genesis::{Matter, Size};
use eidolith::worldforge::{SaveError, WorldKey, WorldSession};

fn key(slot: u8, seed: i64, size: Size) -> WorldKey {
    WorldKey::choose([slot; 16], size, Some(seed), || panic!("custom seed consumed entropy"))
}
fn view(x: i32, y: i32) -> Viewport {
    Viewport { left: x, top: y, right: x, bottom: y }
}
fn load(w: &mut WorldSession, x: i32, y: i32) {
    assert_eq!(w.advance(view(x, y), 1), Some(true));
}

#[test]
fn same_seed_slots_and_edits_stay_independent_through_eviction_and_reopen() {
    let a = key(1, -17, Size::Titanic);
    let b = key(2, -17, Size::Titanic);
    let mut x = WorldSession::new(a, 1, 10).unwrap();
    let mut y = WorldSession::new(b, 1, 10).unwrap();
    let ground = x.surface(0).unwrap();
    load(&mut x, 0, ground);
    load(&mut y, 0, ground);
    let natural = y.sample(0, ground).unwrap();
    assert_eq!(x.sample(0, ground), Some(natural));
    x.edit(0, ground, Matter::Air).unwrap();
    load(&mut x, 4000, ground);
    assert_eq!(x.resident_chunks(), 1);
    assert!(x.sample(0, ground).is_none());
    let saved = x.snapshot();
    assert_eq!(WorldSession::reopen(b, 1, 10, &saved).err(), Some(SaveError::WrongWorld));
    let mut x = WorldSession::reopen(a, 1, 10, &saved).unwrap();
    load(&mut x, 0, ground);
    assert_eq!(x.sample(0, ground).unwrap().cell.matter, Matter::Air);
    assert_eq!(y.sample(0, ground), Some(natural));
    x.edit(0, ground, natural.cell.matter).unwrap();
    assert_eq!(x.snapshot(), WorldSession::new(a, 1, 10).unwrap().snapshot());
}

#[test]
fn chunk_seams_match_when_traversal_order_and_residency_differ() {
    let k = key(7, i64::MIN, Size::Tiny);
    let mut solo = WorldSession::new(k, 1, 0).unwrap();
    let mut broad = WorldSession::new(k, 6, 0).unwrap();
    let span = Viewport { left: -33, right: 32, top: 300, bottom: 303 };
    for i in 0..4 {
        let ready = broad.advance(span, 1).unwrap();
        assert_eq!(ready, i == 3);
    }
    for x in (-33..=32).rev() {
        for y in 300..=303 {
            load(&mut solo, x, y);
            assert_eq!(solo.sample(x, y), broad.sample(x, y));
        }
    }
}

#[test]
fn seven_sizes_distinct_seeds_and_bad_headers() {
    let random = WorldKey::choose([1; 16], Size::Tiny, None, || 123);
    assert_eq!(random.seed, 123);
    for size in Size::ALL {
        let k = key(1, 123, size);
        let w = WorldSession::new(k, 1, 0).unwrap();
        let other = WorldSession::new(key(1, 456, size), 1, 0).unwrap();
        assert!((-310..310).any(|x| w.surface(x) != other.surface(x)));
        let mut bytes = w.snapshot();
        bytes[4] = 200;
        assert_eq!(WorldSession::reopen(k, 1, 0, &bytes).err(), Some(SaveError::UnsupportedGenerator));
        bytes[4] = 1;
        bytes.pop();
        assert_eq!(WorldSession::reopen(k, 1, 0, &bytes).err(), Some(SaveError::InvalidBody));
        assert_eq!(WorldSession::reopen(k, 1, 0, b"VSPR").err(), Some(SaveError::ForeignFormat));
    }
}

#[cfg(feature = "vesperwake-adapter")]
#[test]
fn legacy_vesperwake_save_round_trips_on_its_own_decoder() {
    use eidolith::vesper_world::VesperWorld;
    let legacy = VesperWorld::new(8, 1).encode_save();
    let k = key(1, 8, Size::Tiny);
    assert_eq!(WorldSession::reopen(k, 1, 32, &legacy).err(), Some(SaveError::ForeignFormat));
    let reopened = VesperWorld::decode_save(&legacy, 1).unwrap();
    assert_eq!(reopened.encode_save(), legacy);
    assert!(VesperWorld::decode_save(&WorldSession::new(k, 1, 32).unwrap().snapshot(), 1).is_err());
}

#[test]
fn the_generator_places_distinct_deposits_in_their_own_geology() {
    use eidolith::genesis::Habitat;
    use eidolith::worldforge::Deposit;
    let mut w = WorldSession::new(key(3, 82, Size::Tiny), 1, 0).unwrap();
    let mut seen = [false; 3];
    for left in (-512..512).step_by(32) {
        for top in (160..480).step_by(32) {
            load(&mut w, left, top);
            for x in left..left + 32 {
                for y in top..top + 32 {
                    let s = w.sample(x, y).unwrap();
                    let slot = match s.deposit {
                        Some(Deposit::RootAmber) => {
                            assert!(matches!(s.cell.habitat, Habitat::Rootlands | Habitat::Sporewood));
                            0
                        }
                        Some(Deposit::PrismQuartz) => {
                            assert_eq!(s.cell.habitat, Habitat::CrystalVault);
                            1
                        }
                        Some(Deposit::BasaltIron) => {
                            assert!(matches!(s.cell.habitat, Habitat::BuriedAges | Habitat::AbyssalCrust));
                            2
                        }
                        None => continue,
                    };
                    assert_eq!(s.cell.matter, Matter::Stone);
                    seen[slot] = true;
                }
            }
            if seen.iter().all(|v| *v) { return; }
        }
    }
    assert_eq!(seen, [true; 3]);
}

#[test]
fn host_projection_writes_one_complete_row_major_plane_only() {
    let mut w = WorldSession::new(key(1, 18, Size::Tiny), 4, 8).unwrap();
    let seam = Viewport { left: -2, top: 191, right: 2, bottom: 193 };
    let mut plane = [255; 16];
    assert_eq!(w.advance(seam, 1), Some(false));
    assert_eq!(w.write_viewport(seam, &mut plane, |_, _, _| panic!("partial projection")), None);
    assert_eq!(plane, [255; 16]);
    assert_eq!(w.advance(seam, 3), Some(true));
    assert_eq!(w.write_viewport(seam, &mut plane[..14], |_, _, _| panic!("short output")), None);
    assert_eq!(plane, [255; 16]);
    assert_eq!(w.write_viewport(seam, &mut plane, |x, y, _| ((y - 191) * 5 + x + 2) as u8), Some(15));
    assert_eq!(plane, [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 255]);
    let invalid = Viewport { left: i32::MIN, right: i32::MAX, ..seam };
    assert_eq!(w.write_viewport(invalid, &mut plane, |_, _, _| panic!("invalid bounds")), None);
}

#[test]
fn continental_profile_streams_its_own_cells_and_refuses_classic_reopen() {
    use eidolith::worldforge::terrain::TerrainProfile;
    use eidolith::worldforge::Profile;
    let k = key(2, -17, Size::Medium);
    let classic = WorldSession::new(k, 1, 16).unwrap();
    let profile = TerrainProfile::new(k);
    let mut inland = WorldSession::new_with_profile(k, 1, 16, Profile::Continental).unwrap();
    let x = (-1000..1000).find(|&x| classic.surface(x) != inland.surface(x)).unwrap();
    let y = inland.surface(x).unwrap();
    load(&mut inland, x, y);
    let base = profile.cell(x, y).unwrap();
    assert_eq!(inland.sample(x, y).unwrap().cell, base);
    assert_ne!(base.matter, Matter::Air);
    inland.edit(x, y, Matter::Air).unwrap();
    let save = inland.snapshot();
    assert_eq!(save.get(4..6), Some(&[2u8, 0][..]));
    assert_eq!(WorldSession::reopen(k, 1, 16, &save).err(), Some(SaveError::UnsupportedGenerator));
    assert_eq!(
        WorldSession::reopen_with_profile(k, 1, 16, Profile::Continental, &classic.snapshot()).err(),
        Some(SaveError::UnsupportedGenerator)
    );
    let mut inland = WorldSession::reopen_with_profile(k, 1, 16, Profile::Continental, &save).unwrap();
    load(&mut inland, x, y);
    assert_eq!(inland.sample(x, y).unwrap().cell.matter, Matter::Air);
    inland.edit(x, y, base.matter).unwrap();
    assert_eq!(inland.sample(x, y).unwrap().cell, base);
}
