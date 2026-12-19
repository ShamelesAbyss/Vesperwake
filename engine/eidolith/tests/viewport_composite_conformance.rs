// SPDX-License-Identifier: Apache-2.0
#[path = "support/viewport_composite.rs"]
mod compositor;

use compositor::{plan, Camera, Rect, Rejection};
use eidolith::{
    frame::{Frame, FrameBuilder, FrameInput, Material, Viewport},
    visibility::VisibleChunk,
};

const Q: i64 = 65_536;

fn fixed(number: f64) -> i64 {
    (number * Q as f64) as i64
}

fn clip(rect: Rect, cam: Camera) -> Rect {
    Rect {
        left: rect.left.max(0),
        top: rect.top.max(0),
        right: rect.right.min(i64::from(cam.width)),
        bottom: rect.bottom.min(i64::from(cam.height)),
    }
}

fn decode_fixture() -> Vec<u8> {
    let text: String = include_str!("../../fixtures/viewport-composite-seeded.hex")
        .chars()
        .filter(|ch| !ch.is_whitespace())
        .collect();
    (0..text.len())
        .step_by(2)
        .map(|i| u8::from_str_radix(&text[i..i + 2], 16).unwrap())
        .collect()
}

fn image_len(camera: Camera) -> usize {
    usize::from(camera.width) * usize::from(camera.height)
}

fn reference_image(frame: &Frame, camera: Camera) -> Vec<Option<Material>> {
    // Independent direct per-cell projection. Test coordinates are small and
    // exactly representable binary fractions, so no near-boundary float ambiguity.
    let scale = f64::from(camera.zoom) / Q as f64;
    let edge = |tile: i32, camera: i64| {
        ((f64::from(tile) - camera as f64 / Q as f64) * scale).floor() as i64
    };
    let mut image = vec![None; image_len(camera)];
    for (index, &material) in frame.materials().iter().enumerate() {
        if material == Material::Air {
            continue;
        }
        let (x, y) = frame.world_position(index as u16).unwrap();
        let clipped = clip(
            Rect {
                left: edge(x, camera.left),
                top: edge(y, camera.top),
                right: edge(x + 1, camera.left),
                bottom: edge(y + 1, camera.top),
            },
            camera,
        );
        for screen_y in clipped.top..clipped.bottom {
            for screen_x in clipped.left..clipped.right {
                let at = screen_y as usize * usize::from(camera.width) + screen_x as usize;
                assert!(image[at].replace(material).is_none());
            }
        }
    }
    image
}

fn composited_image(frame: &Frame, camera: Camera) -> Vec<Option<Material>> {
    let mut image = vec![None; image_len(camera)];
    for batch in plan(frame, camera).unwrap() {
        assert_eq!(batch.scissor, clip(batch.destination, camera));
        for local_y in batch.source.top..batch.source.bottom {
            for local_x in batch.source.left..batch.source.right {
                let material = frame.materials()[usize::from(local_y)
                    * usize::from(frame.viewport().width)
                    + usize::from(local_x)];
                if material == Material::Air {
                    continue;
                }
                let tile = VisibleChunk {
                    left: local_x,
                    top: local_y,
                    right: local_x + 1,
                    bottom: local_y + 1,
                    ..batch.source
                };
                let rect = camera.project(frame.viewport(), tile);
                for y in rect.top.max(batch.scissor.top)..rect.bottom.min(batch.scissor.bottom) {
                    for x in rect.left.max(batch.scissor.left)..rect.right.min(batch.scissor.right)
                    {
                        let at = y as usize * usize::from(camera.width) + x as usize;
                        assert!(
                            image[at].replace(material).is_none(),
                            "batch overlap at {x},{y}"
                        );
                    }
                }
            }
        }
    }
    image
}

#[test]
fn kotlin_seeded_world_composites_without_seams_across_signed_chunk_edges() {
    let mut b = FrameBuilder::default();
    let packet = decode_fixture();
    let frame = b.prepare_packet(&packet).unwrap();
    assert_eq!(
        frame.viewport(),
        Viewport {
            left: -36,
            top: -8,
            width: 48,
            height: 32
        }
    );
    assert!(
        packet[16..]
            .chunks_exact(2)
            .zip(frame.materials())
            .any(|(edl, material)| { edl == [4, 0] && *material == Material::Stone }),
        "fixture must exercise concealed Lumen"
    );

    let mut last = None;
    let mut crossed_three_columns = false;
    let mut saw_clipping = false;
    for (x, y, zoom) in [
        (-35.25, -1.125, 2.625),
        (-34.75, -0.875, 2.5),
        (-32.25, 0.125, 1.75),
        (-1.5, 1.25, 3.25),
        (-0.125, 6.75, 0.375),
        (0.125, 6.25, 1.125),
    ] {
        let camera = Camera {
            left: fixed(x),
            top: fixed(y),
            zoom: fixed(zoom) as u32,
            width: 100,
            height: 54,
        };
        let batches = plan(frame, camera).unwrap();
        crossed_three_columns |= [-2, -1, 0]
            .into_iter()
            .all(|expected| batches.iter().any(|batch| batch.source.key.x == expected));
        saw_clipping |= batches
            .iter()
            .any(|batch| batch.scissor != batch.destination);
        let image = composited_image(frame, camera);
        assert_eq!(
            image,
            reference_image(frame, camera),
            "pan {x},{y}; zoom {zoom}"
        );
        assert!(image.iter().any(Option::is_some));
        assert_ne!(last.as_ref(), Some(&image));
        last = Some(image);
    }
    assert!(crossed_three_columns && saw_clipping);
}

#[test]
fn clipped_scissor_preserves_source_phase_and_zero_width_tiles_absorb_no_pixels() {
    let mut builder = FrameBuilder::default();
    let frame = builder
        .prepare(FrameInput {
            viewport: Viewport {
                left: -1,
                top: -1,
                width: 2,
                height: 2,
            },
            tiles: &[2, 1, 3, 5],
            ore: &[0; 4],
        })
        .unwrap();
    let camera = Camera {
        left: fixed(-0.5),
        top: fixed(-0.5),
        zoom: fixed(3.5) as u32,
        width: 3,
        height: 3,
    };
    let batches = plan(frame, camera).unwrap();
    assert_eq!(batches.len(), 4);
    assert_eq!(
        batches[0].destination,
        Rect {
            left: -2,
            top: -2,
            right: 1,
            bottom: 1
        }
    );
    assert_eq!(
        batches[0].scissor,
        Rect {
            left: 0,
            top: 0,
            right: 1,
            bottom: 1
        }
    );
    assert_eq!(batches[0].destination.right, batches[1].destination.left);
    assert_eq!(batches[0].destination.bottom, batches[2].destination.top);
    assert_eq!(
        composited_image(frame, camera),
        reference_image(frame, camera)
    );

    let tiny = Camera {
        left: fixed(-1.0),
        top: fixed(-1.0),
        zoom: fixed(0.625) as u32,
        ..camera
    };
    let tiny_image = composited_image(frame, tiny);
    assert_eq!(tiny_image, reference_image(frame, tiny));
    assert_eq!(tiny_image.iter().flatten().count(), 1);
}

#[test]
fn rejects_invalid_projection_and_handles_opposite_world_extremes() {
    let mut builder = FrameBuilder::default();
    let camera = Camera {
        left: i64::from(i32::MAX) * Q,
        top: i64::from(i32::MAX) * Q,
        zoom: 256 << 16,
        width: 64,
        height: 64,
    };
    assert_eq!(
        plan(builder.current(), camera).unwrap_err(),
        Rejection::NoFrame
    );
    for invalid in [
        Camera { width: 0, ..camera },
        Camera {
            height: 4097,
            ..camera
        },
        Camera {
            left: i64::MAX,
            ..camera
        },
        Camera { zoom: 0, ..camera },
        Camera {
            zoom: (256 << 16) + 1,
            ..camera
        },
    ] {
        assert_eq!(
            plan(builder.current(), invalid).unwrap_err(),
            Rejection::Camera
        );
    }
    let frame = builder
        .prepare(FrameInput {
            viewport: Viewport {
                left: i32::MIN,
                top: i32::MIN,
                width: 1,
                height: 1,
            },
            tiles: &[2],
            ore: &[0],
        })
        .unwrap();
    assert!(plan(frame, camera).unwrap().is_empty());
    let at_min = Camera {
        left: i64::from(i32::MIN) * Q,
        top: i64::from(i32::MIN) * Q,
        ..camera
    };
    let hit = plan(frame, at_min).unwrap();
    assert_eq!(hit.len(), 1);
    assert_eq!(hit[0].destination.right, 256);
    assert_eq!(hit[0].scissor.right, 64);
}
