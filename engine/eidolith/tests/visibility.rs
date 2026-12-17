use eidolith::{
    chunk::{Budget, Chunk},
    frame::{FrameBuilder, FrameInput, Viewport},
    visibility::Visibility,
};

#[test]
fn real_packet_counts_drawable_and_emissive_using_only_render_material() {
    let hex = include_str!("../../fixtures/viewport-v1.hex").trim();
    let fixture: Vec<_> = (0..hex.len())
        .step_by(2)
        .map(|i| u8::from_str_radix(&hex[i..i + 2], 16).unwrap())
        .collect();
    let mut builder = FrameBuilder::default();
    assert!(Visibility::from_frame(builder.current()).is_none());
    let frame = builder.prepare_packet(&fixture).unwrap();
    let vis = Visibility::from_frame(frame).unwrap();
    let [span] = vis.chunks() else {
        panic!("fixture is a single chunk");
    };
    assert_eq!(span.key, Chunk { x: -1, y: 2 });
    assert_eq!((span.left, span.top, span.right, span.bottom), (0, 0, 3, 2));
    assert_eq!((span.drawable, span.emissive), (5, 2));
    let plan = vis
        .admission(
            &[],
            Budget {
                prefetch_rings: 1,
                resident_limit: 1,
                max_loads: 1,
                max_evictions: 0,
            },
        )
        .unwrap();
    assert_eq!(plan.loads(), &[span.key]);
}

#[test]
fn negative_corner_and_exact_boundaries_do_not_duplicate_tiles() {
    let mut b = FrameBuilder::default();
    let frame = b
        .prepare(FrameInput {
            viewport: Viewport {
                left: -1,
                top: -1,
                width: 2,
                height: 2,
            },
            tiles: &[0, 4, 4, 3],
            ore: &[0, 0, 2, 0],
        })
        .unwrap();
    let v = Visibility::from_frame(frame).unwrap();
    assert_eq!(
        v.chunks()
            .iter()
            .map(|c| (c.key.x, c.key.y, c.drawable, c.emissive))
            .collect::<Vec<_>>(),
        vec![(-1, -1, 0, 0), (0, -1, 1, 0), (-1, 0, 1, 1), (0, 0, 1, 0)]
    );
    let frame = b
        .prepare(FrameInput {
            viewport: Viewport {
                left: -32,
                top: -32,
                width: 32,
                height: 32,
            },
            tiles: &[1; 1024],
            ore: &[0; 1024],
        })
        .unwrap();
    assert_eq!(
        Visibility::from_frame(frame).unwrap().chunks()[0].drawable,
        1024
    );
    assert_eq!(Visibility::from_frame(frame).unwrap().chunks().len(), 1);
}

#[test]
fn maximum_misaligned_view_is_lossless_near_signed_world_edges() {
    let mut b = FrameBuilder::default();
    let frame = b
        .prepare(FrameInput {
            viewport: Viewport {
                left: i32::MIN + 1,
                top: i32::MAX - 128,
                width: 128,
                height: 128,
            },
            tiles: &[4; 16384],
            ore: &[1; 16384],
        })
        .unwrap();
    let v = Visibility::from_frame(frame).unwrap();
    assert_eq!(v.chunks().len(), 25);
    let mut marks = [0u8; 16384];
    for span in v.chunks() {
        assert_eq!(span.drawable, span.emissive);
        for y in span.top..span.bottom {
            for x in span.left..span.right {
                marks[usize::from(y) * 128 + usize::from(x)] += 1;
            }
        }
    }
    assert!(marks.into_iter().all(|count| count == 1));
    assert_eq!(
        v.chunks()
            .iter()
            .map(|s| usize::from(s.emissive))
            .sum::<usize>(),
        16384
    );
}
