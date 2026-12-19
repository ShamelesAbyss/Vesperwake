use eidolith::frame::{FrameBuilder, FrameError, FrameInput, Material, Viewport};

fn viewport(left: i32) -> Viewport {
    Viewport {
        left,
        top: 7,
        width: 2,
        height: 2,
    }
}

fn prepare<'a>(
    builder: &'a mut FrameBuilder,
    view: Viewport,
    tiles: &[i32; 4],
    ore: &[u8; 4],
) -> &'a eidolith::frame::Frame {
    builder
        .prepare(FrameInput {
            viewport: view,
            tiles,
            ore,
        })
        .unwrap()
}

#[test]
fn reports_only_changed_dense_cells_and_clears_them_on_noop() {
    let mut builder = FrameBuilder::default();
    let view = viewport(10);
    prepare(&mut builder, view, &[3, 3, 3, 3], &[0; 4]);
    assert!(builder.delta().viewport_changed);
    assert_eq!(builder.delta().changed_cells, &[0, 1, 2, 3]);
    assert_eq!(builder.current().materials(), &[Material::Stone; 4]);

    prepare(&mut builder, view, &[3, 3, 3, 0], &[0; 4]);
    assert!(!builder.delta().viewport_changed);
    assert_eq!(builder.delta().changed_cells, &[3]);
    assert_eq!(builder.current().materials()[3], Material::Air);

    prepare(&mut builder, view, &[3, 3, 3, 0], &[0; 4]);
    assert!(!builder.delta().viewport_changed);
    assert!(builder.delta().changed_cells.is_empty());

    prepare(&mut builder, view, &[3, 3, 3, 3], &[0; 4]);
    assert_eq!(builder.delta().changed_cells, &[3]);
}

#[test]
fn delta_tracks_resolved_materials_not_hidden_ore_or_raw_tile_identity() {
    let mut builder = FrameBuilder::default();
    let view = Viewport {
        width: 1,
        height: 1,
        ..Viewport::default()
    };
    builder
        .prepare(FrameInput {
            viewport: view,
            tiles: &[4],
            ore: &[0],
        })
        .unwrap();
    assert_eq!(builder.current().materials(), &[Material::Stone]);

    builder
        .prepare(FrameInput {
            viewport: view,
            tiles: &[3],
            ore: &[0],
        })
        .unwrap();
    assert!(builder.delta().changed_cells.is_empty());

    builder
        .prepare(FrameInput {
            viewport: view,
            tiles: &[4],
            ore: &[1],
        })
        .unwrap();
    assert_eq!(builder.delta().changed_cells, &[0]);
    assert_eq!(builder.current().materials(), &[Material::NaturalLumen]);
}

#[test]
fn viewport_change_forces_full_refresh_and_rejected_input_preserves_last_delta() {
    let mut builder = FrameBuilder::default();
    let view = viewport(10);
    prepare(&mut builder, view, &[3, 3, 3, 3], &[0; 4]);
    prepare(&mut builder, view, &[3, 0, 3, 3], &[0; 4]);
    let materials = builder.current().materials().to_vec();
    assert_eq!(builder.delta().changed_cells, &[1]);
    assert!(!builder.delta().viewport_changed);

    assert_eq!(
        builder
            .prepare(FrameInput {
                viewport: view,
                tiles: &[3, 0, 3, 3],
                ore: &[0, 0, 3, 0],
            })
            .unwrap_err(),
        FrameError::Ore { index: 2, value: 3 }
    );
    assert_eq!(builder.current().materials(), materials);
    assert_eq!(builder.delta().changed_cells, &[1]);
    assert!(!builder.delta().viewport_changed);

    prepare(&mut builder, viewport(11), &[3, 0, 3, 3], &[0; 4]);
    assert!(builder.delta().viewport_changed);
    assert_eq!(builder.delta().changed_cells, &[0, 1, 2, 3]);
}
