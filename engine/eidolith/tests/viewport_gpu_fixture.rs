// SPDX-License-Identifier: Apache-2.0
#[path = "support/viewport_composite.rs"]
mod compositor;

use compositor::{Camera, plan};
use eidolith::{
    frame::{Frame, FrameBuilder, Material},
    visibility::VisibleChunk,
};
use std::{env, fs, path::Path};

const Q: f64 = 65536.0;
const PALETTE: [[i32; 3]; 7] = [
    [0, 0, 0],
    [82, 108, 87],
    [112, 75, 90],
    [48, 46, 68],
    [29, 23, 43],
    [185, 123, 223],
    [222, 162, 243],
];

fn fixed(x: f64) -> i64 {
    (x * Q) as i64
}

fn bytes(words: &[u32]) -> Vec<u8> {
    words.iter().flat_map(|x| x.to_le_bytes()).collect()
}

fn input(frame: &Frame, camera: Camera, assert_three_columns: bool) -> (Vec<u32>, usize) {
    let rect = frame.viewport();
    let batches = plan(frame, camera).unwrap();
    let mut words = vec![
        camera.width.into(),
        camera.height.into(),
        rect.width.into(),
        rect.height.into(),
        rect.left as u32,
        rect.top as u32,
        batches.len() as u32,
    ];
    for col in 0..=rect.width {
        let tile = VisibleChunk {
            left: col,
            ..VisibleChunk::default()
        };
        words.push(camera.project(rect, tile).left as i32 as u32);
    }
    for row in 0..=rect.height {
        let tile = VisibleChunk {
            top: row,
            ..VisibleChunk::default()
        };
        words.push(camera.project(rect, tile).top as i32 as u32);
    }
    words.extend(frame.materials().iter().map(|&cell| cell as u32));
    if assert_three_columns {
        assert!(
            [-2, -1, 0]
                .iter()
                .all(|&key| batches.iter().any(|batch| batch.source.key.x == key))
        );
    }
    for batch in &batches {
        let scissor = batch.scissor;
        assert!(scissor.left >= batch.destination.left && scissor.right <= batch.destination.right);
        words.extend([
            scissor.left as u32,
            scissor.top as u32,
            scissor.right as u32,
            scissor.bottom as u32,
        ]);
    }
    (words, batches.len())
}

fn scalar(frame: &Frame, camera: Camera) -> Vec<u32> {
    let width = usize::from(camera.width);
    let height = usize::from(camera.height);
    let mut pixels = vec![0; width * height];
    let frame_width = usize::from(frame.viewport().width);

    // Independent, forward per-cell CPU oracle: derive screen edges directly
    // from the camera (exact binary fractions), without chunk rectangles or
    // shader search. Clip each cell at the output boundary.
    let edge = |tile: i32, origin: i64, max: u16| {
        (((tile as f64 - origin as f64 / Q) * (camera.zoom as f64 / Q)).floor() as i32)
            .clamp(0, max.into()) as usize
    };
    let cells = frame.materials();
    for (i, &kind) in cells.iter().enumerate() {
        if kind == Material::Air {
            continue;
        }
        let (x, y) = frame.world_position(i as u16).unwrap();
        let [a, b, c, d] = [
            edge(x, camera.left, camera.width),
            edge(y, camera.top, camera.height),
            edge(x + 1, camera.left, camera.width),
            edge(y + 1, camera.top, camera.height),
        ];
        let left = if i % frame_width == 0 {
            Material::Air
        } else {
            cells[i - 1]
        };
        let above = if i < frame_width {
            Material::Air
        } else {
            cells[i - frame_width]
        };
        let light = if left.is_emissive() || above.is_emissive() {
            [8, 4, 12]
        } else {
            [0; 3]
        };
        let top = ((y as f64 - camera.top as f64 / Q) * (camera.zoom as f64 / Q)).floor() as i32;
        let grain = (i64::from(x) * 13 + i64::from(y) * 29).rem_euclid(4) as i32 - 1;
        for row in b..d {
            let highlight = if row as i32 == top && above == Material::Air {
                [15, 12, 9]
            } else {
                [0; 3]
            };
            let rgb = (0..3).fold(0, |acc, channel| {
                acc | (((PALETTE[kind as usize][channel]
                    + grain
                    + light[channel]
                    + highlight[channel])
                    .clamp(0, 255) as u32)
                    << (8 * channel))
            });
            for col in a..c {
                assert_eq!(pixels[row * width + col], 0, "CPU oracle tiles overlap");
                pixels[row * width + col] = rgb | 0xff00_0000;
            }
        }
    }
    pixels
}

#[test]
fn emit_world_proofs() {
    let hex: String = include_str!("../../fixtures/viewport-composite-seeded.hex")
        .chars()
        .filter(|c| !c.is_whitespace())
        .collect();
    let edl: Vec<u8> = (0..hex.len())
        .step_by(2)
        .map(|i| u8::from_str_radix(&hex[i..i + 2], 16).unwrap())
        .collect();
    let mut builder = FrameBuilder::default();
    let frame = builder.prepare_packet(&edl).unwrap();
    assert!(
        edl[16..]
            .chunks_exact(2)
            .zip(frame.materials())
            .any(|(raw, tile)| raw == [4, 0] && *tile == Material::Stone)
    );
    let mut last = Vec::new();
    for (index, (x, y, zoom)) in [
        (-35.25, -1.125, 3.625),
        (-34.75, -0.875, 3.5),
        (-1.5, 1.25, 3.25),
        (-0.125, 6.75, 0.375),
    ]
    .into_iter()
    .enumerate()
    {
        let camera = Camera {
            left: fixed(x),
            top: fixed(y),
            zoom: fixed(zoom) as u32,
            width: 137,
            height: 73,
        };
        let (serialized, batches) = input(frame, camera, index < 2);
        assert!(batches >= if index < 2 { 3 } else { 1 });
        let pixels = scalar(frame, camera);
        assert!(
            pixels.iter().filter(|&&pixel| pixel != 0).count() > if index < 3 { 100 } else { 0 }
        );
        assert_ne!(last, pixels);
        if let Some(root) = env::var_os("EIDOLITH_GPU_FIXTURE_DIR") {
            let root = Path::new(&root);
            fs::write(root.join(format!("case-{index}.words")), bytes(&serialized)).unwrap();
            fs::write(root.join(format!("case-{index}.rgba")), bytes(&pixels)).unwrap();
        }
        last = pixels;
    }
}

#[test]
fn emit_camera_capacity_proof() {
    use eidolith::frame::{FrameInput, MAX_AXIS, MAX_CELLS, Viewport};
    let mut tiles = Vec::with_capacity(MAX_CELLS);
    let mut ore = Vec::with_capacity(MAX_CELLS);
    for i in 0..MAX_CELLS {
        let col = i % usize::from(MAX_AXIS);
        let row = i / usize::from(MAX_AXIS);
        let index = (col + 3 * row + (col ^ row) / 8) % 8;
        let (tile, flag) = [
            (0, 0),
            (1, 0),
            (2, 0),
            (3, 0),
            (5, 0),
            (4, 0),
            (4, 1),
            (4, 2),
        ][index];
        tiles.push(tile);
        ore.push(flag);
    }
    let mut builder = FrameBuilder::default();
    for (name, x, y, pan_x, pan_y, zoom, count) in [
        // 128x128 cells unaligned to 32-tile boundaries, exposing all 25 batches.
        ("full", i32::MIN + 1, i32::MAX - 128, -0.75, -0.25, 1.0, 25),
        // Many zero-pixel cells at the smallest admitted zoom; opposite signed edges.
        (
            "subpixel",
            i32::MAX - 128,
            i32::MIN + 1,
            0.5,
            0.75,
            0.25,
            16,
        ),
        // At max zoom, a fractional pan spans four independently clipped cells.
        ("zoom", i32::MAX - 129, i32::MIN + 1, 0.625, 0.75, 256.0, 1),
    ] {
        let rect = Viewport {
            left: x,
            top: y,
            width: MAX_AXIS,
            height: MAX_AXIS,
        };
        let frame = builder
            .prepare(FrameInput {
                viewport: rect,
                tiles: &tiles,
                ore: &ore,
            })
            .unwrap();
        let camera = Camera {
            left: fixed(f64::from(x) + pan_x),
            top: fixed(f64::from(y) + pan_y),
            zoom: fixed(zoom) as u32,
            width: 192,
            height: 128,
        };
        let (words, batches) = input(frame, camera, false);
        let pixels = scalar(frame, camera);
        assert_eq!(frame.materials().len(), MAX_CELLS);
        assert_eq!(batches, count, "{name}");
        assert!(pixels.iter().any(|&p| p != 0), "{name}");
        assert!(pixels.contains(&0), "{name}");
        let absent = Camera {
            left: fixed(if x < 0 {
                f64::from(i32::MAX)
            } else {
                f64::from(i32::MIN)
            }),
            ..camera
        };
        assert!(plan(frame, absent).unwrap().is_empty(), "{name}");
        assert!(plan(frame, Camera { width: 0, ..camera }).is_err());
        assert!(
            plan(
                frame,
                Camera {
                    zoom: fixed(256.0) as u32 + 1,
                    ..camera
                }
            )
            .is_err()
        );

        if let Some(root) = env::var_os("EIDOLITH_GPU_FIXTURE_DIR") {
            let root = Path::new(&root);
            fs::write(root.join(format!("capacity-{name}.words")), bytes(&words)).unwrap();
            fs::write(root.join(format!("capacity-{name}.rgba")), bytes(&pixels)).unwrap();
        }
    }
}
