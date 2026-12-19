use eidolith::frame::{
    FrameBuilder, FrameError, FrameInput, Material, Viewport, MAX_AXIS, MAX_CELLS,
};

const FIXTURE: &str = include_str!("../../fixtures/viewport-v1.hex");
fn unhex(hex: &str) -> Vec<u8> {
    assert_eq!(hex.len() % 2, 0);
    (0..hex.len())
        .step_by(2)
        .map(|i| u8::from_str_radix(&hex[i..i + 2], 16).unwrap())
        .collect()
}

#[test]
fn kotlin_wire_fixture_retains_coordinates_and_hides_unseen_ore() {
    use Material::*;
    let packet = unhex(FIXTURE.trim());
    let mut builder = FrameBuilder::default();
    let f = builder.prepare_packet(&packet).unwrap();
    assert_eq!(
        f.viewport(),
        Viewport {
            left: -17,
            top: 65,
            width: 3,
            height: 2
        }
    );
    assert_eq!(
        f.materials(),
        &[Air, Stone, NaturalLumen, Bedrock, Stone, InstalledLumen]
    );
    assert_eq!(f.batch(Air), &[]);
    assert_eq!(f.batch(Stone), &[1, 4]);
    assert_eq!(f.batch(NaturalLumen), &[2]);
    assert_eq!(f.batch(InstalledLumen), &[5]);
    assert_eq!(f.batch(Bedrock), &[3]);
    assert_eq!(f.world_position(0), Some((-17, 65)));
    assert_eq!(f.world_position(5), Some((-15, 66)));
    assert_eq!(f.world_position(6), None);
    assert!(NaturalLumen.is_emissive() && InstalledLumen.is_emissive());
    assert!(!Stone.is_emissive() && !Bedrock.is_emissive());
    let viewport = f.viewport();
    let direct = builder
        .prepare(FrameInput {
            viewport,
            tiles: &[0, 4, 4, 5, 3, 4],
            ore: &[0, 0, 1, 0, 0, 2],
        })
        .unwrap();
    assert_eq!(
        direct.materials(),
        &[Air, Stone, NaturalLumen, Bedrock, Stone, InstalledLumen]
    );
}

#[test]
fn invalid_packets_are_rejected_atomically() {
    let mut builder = FrameBuilder::default();
    let packet = unhex(FIXTURE.trim());
    let f = builder.prepare_packet(&packet).unwrap();
    let old_dense = f.materials().to_vec();
    let old_viewport = f.viewport();
    let old_stone = f.batch(Material::Stone).to_vec();

    let cases: &[(usize, &[u8], FrameError)] = &[
        (0, b"EDL2", FrameError::PacketHeader),
        (
            4,
            &[129, 0],
            FrameError::Extent {
                width: 129,
                height: 2,
            },
        ),
        (
            4,
            &[0, 0, 0, 0],
            FrameError::Extent {
                width: 0,
                height: 0,
            },
        ),
        (
            6,
            &[0, 0],
            FrameError::Extent {
                width: 3,
                height: 0,
            },
        ),
        (8, &i32::MAX.to_le_bytes(), FrameError::WorldEdge),
        (12, &i32::MAX.to_le_bytes(), FrameError::WorldEdge),
        (
            16,
            &[255],
            FrameError::Tile {
                index: 0,
                value: 255,
            },
        ),
        (
            17,
            &[1],
            FrameError::MisplacedOre {
                index: 0,
                tile: 0,
                value: 1,
            },
        ),
        (19, &[3], FrameError::Ore { index: 1, value: 3 }),
    ];
    for &(at, replacement, error) in cases {
        let mut bad = packet.clone();
        bad[at..at + replacement.len()].copy_from_slice(replacement);
        assert_eq!(builder.prepare_packet(&bad).unwrap_err(), error);
        let f = builder.current();
        assert_eq!(f.materials(), old_dense);
        assert_eq!(f.viewport(), old_viewport);
        assert_eq!(f.batch(Material::Stone), old_stone);
    }
    for size in [15, 16, 18, 27] {
        let expected = if size < 16 {
            FrameError::PacketHeader
        } else {
            FrameError::PacketLength {
                expected: 28,
                actual: size,
            }
        };
        assert_eq!(
            builder.prepare_packet(&packet[..size]).unwrap_err(),
            expected
        );
    }
    let mut trailing = packet;
    trailing.push(0);
    assert_eq!(
        builder.prepare_packet(&trailing).unwrap_err(),
        FrameError::PacketLength {
            expected: 28,
            actual: 29
        }
    );
    assert_eq!(builder.current().materials(), old_dense);
}

#[test]
fn maximal_frame_matches_reference_and_reuses_its_storage() {
    use Material::*;
    let view = Viewport {
        left: i32::MIN,
        top: -100,
        width: MAX_AXIS,
        height: MAX_AXIS,
    };
    let mut tiles = vec![3; MAX_CELLS];
    let mut ore = vec![0; MAX_CELLS];
    let mut builder = FrameBuilder::default();
    let f = builder
        .prepare(FrameInput {
            viewport: view,
            tiles: &tiles,
            ore: &ore,
        })
        .unwrap();
    let dense = f.materials().as_ptr();
    let order = f.batch(Stone).as_ptr();

    // Exercise mixed-material and in-place mutations, not cached pointer identity.
    let base = [
        Air,
        Moss,
        Earth,
        Stone,
        Bedrock,
        NaturalLumen,
        InstalledLumen,
        Stone,
    ];
    let mut state: u64 = 19;
    for _ in 0..32 {
        let mut expected = Vec::with_capacity(MAX_CELLS);
        for (tile, flag) in tiles.iter_mut().zip(ore.iter_mut()) {
            state = state.wrapping_mul(6364136223846793005).wrapping_add(1);
            let flavor = ((state >> 32) & 7) as usize;
            (*tile, *flag) = [
                (0, 0),
                (1, 0),
                (2, 0),
                (3, 0),
                (5, 0),
                (4, 1),
                (4, 2),
                (4, 0),
            ][flavor];
            expected.push(base[flavor]);
        }
        let f = builder
            .prepare(FrameInput {
                viewport: view,
                tiles: &tiles,
                ore: &ore,
            })
            .unwrap();
        assert_eq!(f.materials(), expected);
        assert_eq!(f.materials().as_ptr(), dense);
        assert_eq!(f.batch(Moss).as_ptr(), order);
        for material in Material::DRAW_ORDER {
            let reference: Vec<u16> = expected
                .iter()
                .enumerate()
                .filter_map(|(i, &cell)| (cell == material).then_some(i as u16))
                .collect();
            assert_eq!(f.batch(material), reference);
        }
        assert_eq!(
            f.world_position((MAX_CELLS - 1) as u16),
            Some((i32::MIN + 127, 27))
        );
    }

    let small = builder
        .prepare(FrameInput {
            viewport: Viewport {
                left: 42,
                top: -5,
                width: 1,
                height: 1,
            },
            tiles: &[3],
            ore: &[0],
        })
        .unwrap();
    assert_eq!(small.materials().as_ptr(), dense);
    assert_eq!(small.batch(Stone).as_ptr(), order);
    assert_eq!(small.world_position(0), Some((42, -5)));
}

#[test]
fn direct_snapshot_lengths_and_negative_ids_are_checked() {
    let mut builder = FrameBuilder::default();
    let view = Viewport {
        width: 1,
        height: 1,
        ..Viewport::default()
    };
    assert_eq!(
        builder
            .prepare(FrameInput {
                viewport: view,
                tiles: &[],
                ore: &[0]
            })
            .unwrap_err(),
        FrameError::Length {
            expected: 1,
            tiles: 0,
            ore: 1
        }
    );
    assert_eq!(
        builder
            .prepare(FrameInput {
                viewport: view,
                tiles: &[-1],
                ore: &[0]
            })
            .unwrap_err(),
        FrameError::Tile {
            index: 0,
            value: -1
        }
    );
    assert_eq!(builder.current().viewport(), Viewport::default());
    assert_eq!(builder.current().world_position(0), None);
}

#[test]
fn equivalent_materials_follow_new_geometry_and_late_errors_are_atomic() {
    let mut builder = FrameBuilder::default();
    let mut packet = unhex(FIXTURE.trim());
    let frame = builder.prepare_packet(&packet).unwrap();
    let dense = frame.materials().to_vec();
    let mut view = frame.viewport();
    view.width = 2;
    view.height = 3;
    view.left = i32::MIN;
    view.top = -8;
    let tiles = [0, 3, 4, 5, 4, 4];
    let ore = [0, 0, 1, 0, 0, 2];
    let moved = builder
        .prepare(FrameInput {
            viewport: view,
            tiles: &tiles,
            ore: &ore,
        })
        .unwrap();
    assert_eq!(moved.materials(), dense);
    assert_eq!(moved.world_position(4), Some((i32::MIN, -6)));
    assert_eq!(moved.batch(Material::Stone), &[1, 4]);

    *packet.last_mut().unwrap() = 3;
    assert_eq!(
        builder.prepare_packet(&packet).unwrap_err(),
        FrameError::Ore { index: 5, value: 3 }
    );
    assert_eq!(builder.current().viewport(), view);
    assert_eq!(builder.current().materials(), dense);
    assert_eq!(builder.current().batch(Material::InstalledLumen), &[5]);

    // Swap natural and installed light. A histogram match must never count as a hit.
    packet[21] = 2;
    packet[27] = 1;
    let edited = builder.prepare_packet(&packet).unwrap();
    assert_eq!(edited.batch(Material::NaturalLumen), &[5]);
    assert_eq!(edited.batch(Material::InstalledLumen), &[2]);
}

#[test]
fn every_single_cell_change_preserves_exact_batch_order() {
    use Material::*;
    let kinds = [
        (0, 0, Air),
        (1, 0, Moss),
        (2, 0, Earth),
        (3, 0, Stone),
        (4, 0, Stone),
        (4, 1, NaturalLumen),
        (4, 2, InstalledLumen),
        (5, 0, Bedrock),
    ];
    let mut builder = FrameBuilder::default();
    let mut tiles = [0; 64];
    let mut ore = [0; 64];
    let mut expected = [Air; 64];
    for i in 0..64 {
        for &(tile, flag, material) in &kinds {
            tiles[i] = tile;
            ore[i] = flag;
            expected[i] = material;
            for (width, height) in [(8, 8), (16, 4)] {
                let frame = builder
                    .prepare(FrameInput {
                        viewport: Viewport {
                            left: -11,
                            top: 15,
                            width,
                            height,
                        },
                        tiles: &tiles,
                        ore: &ore,
                    })
                    .unwrap();
                assert_eq!(frame.materials(), expected);
                for batch in Material::DRAW_ORDER {
                    let indices = expected
                        .iter()
                        .enumerate()
                        .filter_map(|(j, &value)| (value == batch).then_some(j as u16));
                    assert!(frame.batch(batch).iter().copied().eq(indices));
                }
                assert!(frame.batch(Air).is_empty());
            }
        }
    }
}
