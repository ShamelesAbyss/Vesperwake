// SPDX-License-Identifier: Apache-2.0
//! Host replay of authorized disposable Canvas captures. No Android running here.
#[path = "../tests/support/viewport_composite.rs"]
mod compositor;
use compositor::{Camera, plan};
use eidolith::{
    frame::{Frame, FrameBuilder, Viewport},
    visibility::VisibleChunk,
};
use std::{
    env,
    fs::{self, File},
    io::Read,
    path::Path,
};

const Q: i64 = 65536;
const PALETTE: [[i32; 3]; 7] = [
    [0, 0, 0],
    [82, 108, 87],
    [112, 75, 90],
    [48, 46, 68],
    [29, 23, 43],
    [185, 123, 223],
    [222, 162, 243],
];

struct Sample {
    edl: Vec<u8>,
    canvas: Vec<u8>,
    rect: Viewport,
    tick: i64,
    epoch: i64,
}

fn read(root: &Path, name: &str, limit: usize) -> Vec<u8> {
    let mut bytes = Vec::new();
    File::open(root.join(name))
        .expect("capture member missing")
        .take((limit + 1) as u64)
        .read_to_end(&mut bytes)
        .expect("capture unreadable");
    assert!(
        !bytes.is_empty() && bytes.len() <= limit,
        "unbounded capture member"
    );
    bytes
}

impl Sample {
    fn load(dir: &Path, phase: &str) -> Self {
        let meta = read(dir, &format!("{phase}.txt"), 256);
        let values: Vec<i64> = std::str::from_utf8(&meta)
            .unwrap()
            .split_ascii_whitespace()
            .map(|s| s.parse().unwrap())
            .collect();
        let [tick, epoch, left, top, w, h, batches] = values.as_slice() else {
            panic!("wrong witness shape")
        };
        assert!(
            *tick >= 0
                && *epoch >= 0
                && *batches > 0
                && (1..=96).contains(w)
                && (1..=64).contains(h)
        );
        let rect = Viewport {
            left: i32::try_from(*left).unwrap(),
            top: i32::try_from(*top).unwrap(),
            width: *w as u16,
            height: *h as u16,
        };
        let cells = usize::from(rect.width) * usize::from(rect.height);
        let edl = read(dir, &format!("{phase}.edl1"), 16 + 2 * cells);
        let canvas = read(dir, &format!("{phase}.canvas"), cells);
        assert_eq!(canvas.len(), cells);
        assert!(canvas.iter().all(|&c| c <= 6));
        Self {
            edl,
            canvas,
            rect,
            tick: *tick,
            epoch: *epoch,
        }
    }

    fn index(&self, x: i64, y: i64) -> usize {
        (y - i64::from(self.rect.top)) as usize * usize::from(self.rect.width)
            + (x - i64::from(self.rect.left)) as usize
    }
}

fn scalar_edge(tile: i64, origin: i64, zoom: u32) -> i64 {
    // Separate from the compositor: forward per-cell, not chunk or shader lookup.
    (((tile as f64 - origin as f64 / Q as f64) * (f64::from(zoom) / Q as f64)).floor()) as i64
}

fn raster(sample: &Sample, camera: Camera) -> Vec<u32> {
    let mut image = vec![0; usize::from(camera.width) * usize::from(camera.height)];
    let w = usize::from(sample.rect.width);
    let edge_x = |x| scalar_edge(x, camera.left, camera.zoom);
    let edge_y = |y| scalar_edge(y, camera.top, camera.zoom);
    for (i, &material) in sample.canvas.iter().enumerate() {
        if material == 0 {
            continue;
        }
        let x = i64::from(sample.rect.left) + (i % w) as i64;
        let y = i64::from(sample.rect.top) + (i / w) as i64;
        let above = if i < w { 0 } else { sample.canvas[i - w] };
        let left = if i % w == 0 { 0 } else { sample.canvas[i - 1] };
        let grain = (x * 13 + y * 29).rem_euclid(4) as i32 - 1;
        let light = if left >= 5 || above >= 5 {
            [8, 4, 12]
        } else {
            [0; 3]
        };
        let top = edge_y(y);
        for sy in top.max(0)..edge_y(y + 1).min(i64::from(camera.height)) {
            let highlight = if sy == top && above == 0 {
                [15, 12, 9]
            } else {
                [0; 3]
            };
            let color = (0..3).fold(0xff00_0000, |c, ch| {
                c | ((PALETTE[material as usize][ch] + grain + light[ch] + highlight[ch])
                    .clamp(0, 255) as u32)
                    << (ch * 8)
            });
            for sx in edge_x(x).max(0)..edge_x(x + 1).min(i64::from(camera.width)) {
                let p = &mut image[sy as usize * usize::from(camera.width) + sx as usize];
                assert_eq!(*p, 0, "CPU oracle produced overlapping cells");
                *p = color;
            }
        }
    }
    image
}

fn shader_packet(frame: &Frame, camera: Camera) -> Vec<u32> {
    let rect = frame.viewport();
    let batches = plan(frame, camera).expect("camera cannot project EDL1 frame");
    assert!(
        (1..=25).contains(&batches.len()),
        "wrong shader batch count"
    );
    let mut words = vec![
        camera.width.into(),
        camera.height.into(),
        rect.width.into(),
        rect.height.into(),
        rect.left as u32,
        rect.top as u32,
        batches.len() as u32,
    ];
    for left in 0..=rect.width {
        words.push(
            camera
                .project(
                    rect,
                    VisibleChunk {
                        left,
                        ..VisibleChunk::default()
                    },
                )
                .left as i32 as u32,
        );
    }
    for top in 0..=rect.height {
        words.push(
            camera
                .project(
                    rect,
                    VisibleChunk {
                        top,
                        ..VisibleChunk::default()
                    },
                )
                .top as i32 as u32,
        );
    }
    words.extend(frame.materials().iter().map(|m| *m as u32));
    for b in batches {
        let r = b.scissor;
        assert!(b.source.left < b.source.right && b.source.top < b.source.bottom);
        assert!(
            r.left >= b.destination.left
                && r.top >= b.destination.top
                && r.right <= b.destination.right
                && r.bottom <= b.destination.bottom
        );
        words.extend([r.left as u32, r.top as u32, r.right as u32, r.bottom as u32]);
    }
    words
}

fn emit(root: &Path, out: &Path) {
    let old = Sample::load(root, "before");
    let new = Sample::load(root, "after");
    assert!(new.tick > old.tick && new.epoch > old.epoch);
    let end = |base: i32, size: u16| i64::from(base) + i64::from(size);
    let a = old.rect;
    let b = new.rect;
    let mut mined = Vec::new();
    for y in i64::from(a.top.max(b.top))..end(a.top, a.height).min(end(b.top, b.height)) {
        for x in i64::from(a.left.max(b.left))..end(a.left, a.width).min(end(b.left, b.width)) {
            if old.canvas[old.index(x, y)] != 0 && new.canvas[new.index(x, y)] == 0 {
                mined.push((x, y));
            }
        }
    }
    let &(x_lo, _) = mined
        .iter()
        .min_by_key(|p| p.0)
        .expect("no shared world mining edit");
    let &(_, y_lo) = mined.iter().min_by_key(|p| p.1).unwrap();
    let camera = Camera {
        left: x_lo * Q - 7 * Q - Q / 4,
        top: y_lo * Q - 5 * Q - Q / 8,
        // Fixed fractional camera, identical for both views. Differences cannot be camera shift.
        zoom: 3 * Q as u32 + Q as u32 / 2,
        width: 137,
        height: 73,
    };
    let images = [raster(&old, camera), raster(&new, camera)];
    let mut visible_edits = 0;
    for (x, y) in mined.iter().copied() {
        let sx = scalar_edge(x, camera.left, camera.zoom) + 1;
        let sy = scalar_edge(y, camera.top, camera.zoom) + 1;
        if (0..i64::from(camera.width)).contains(&sx) && (0..i64::from(camera.height)).contains(&sy)
        {
            let pixel = sy as usize * usize::from(camera.width) + sx as usize;
            assert!(
                images[0][pixel] != 0 && images[1][pixel] == 0,
                "raster lost mining witness"
            );
            visible_edits += 1;
        }
    }
    assert!(visible_edits > 0, "fixed camera missed the mining evidence");
    for (i, sample) in [old, new].iter().enumerate() {
        let mut builder = FrameBuilder::default();
        let frame = builder
            .prepare_packet(&sample.edl)
            .expect("bad Vulkan input EDL1");
        assert_eq!(frame.viewport(), sample.rect);
        assert!(
            frame
                .materials()
                .iter()
                .map(|m| *m as u8)
                .eq(sample.canvas.iter().copied()),
            "Canvas and Rust materials differ"
        );
        for (ext, words) in [
            ("words", shader_packet(frame, camera)),
            ("rgba", images[i].clone()),
        ] {
            let bytes: Vec<u8> = words.into_iter().flat_map(u32::to_le_bytes).collect();
            fs::write(out.join(format!("live-{i}.{ext}")), bytes).unwrap();
        }
    }
    println!(
        "EIDOLITH_LIVE_GPU_PACK: same-camera {visible_edits}/{} mined cells visible; footprint 137x73 per phase",
        mined.len()
    );
}

fn main() {
    let a: Vec<_> = env::args_os().skip(1).collect();
    assert_eq!(
        a.len(),
        2,
        "usage: viewport_live_gpu_replay CAPTURE_DIRECTORY OUTPUT_DIRECTORY"
    );
    emit(Path::new(&a[0]), Path::new(&a[1]));
}
