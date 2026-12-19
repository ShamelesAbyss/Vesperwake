// SPDX-License-Identifier: Apache-2.0
use eidolith::{
    frame::{Frame, Viewport},
    visibility::{Visibility, VisibleChunk},
};

const UNIT: i64 = 1 << 16;
const MIN_ZOOM: u32 = 1 << 14;
const MAX_ZOOM: u32 = 256 << 16;
const MAX_SURFACE: u16 = 4096;

/// Camera describes the world location at screen origin, not its center.
/// Position is in Q16 tiles; zoom is Q16 pixels per tile.
#[derive(Clone, Copy, Debug)]
pub struct Camera {
    pub left: i64,
    pub top: i64,
    pub zoom: u32,
    pub width: u16,
    pub height: u16,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Rect {
    pub left: i64,
    pub top: i64,
    pub right: i64,
    pub bottom: i64,
}

#[derive(Clone, Copy, Debug)]
pub struct Batch {
    pub source: VisibleChunk,
    /// Unclipped world projection. Keep the original sampling phase when using this rect.
    pub destination: Rect,
    /// Half-open screen scissor. Do not stretch the source to fit the scissor.
    pub scissor: Rect,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Rejection {
    Camera,
    NoFrame,
}

impl Camera {
    fn valid(self) -> bool {
        (MIN_ZOOM..=MAX_ZOOM).contains(&self.zoom)
            && (1..=MAX_SURFACE).contains(&self.width)
            && (1..=MAX_SURFACE).contains(&self.height)
            && (i64::from(i32::MIN) * UNIT..=i64::from(i32::MAX) * UNIT).contains(&self.left)
            && (i64::from(i32::MIN) * UNIT..=i64::from(i32::MAX) * UNIT).contains(&self.top)
    }

    fn edge(self, tile: i64, origin: i64) -> i64 {
        // One exact phase for both adjacent batches. Euclidean division rounds
        // down even for signed world/screen edges; i128 avoids multiply overflow.
        let fixed =
            (i128::from(tile) * i128::from(UNIT) - i128::from(origin)) * i128::from(self.zoom);
        fixed.div_euclid(i128::from(UNIT) * i128::from(UNIT)) as i64
    }

    pub fn project(self, viewport: Viewport, source: VisibleChunk) -> Rect {
        Rect {
            left: self.edge(i64::from(viewport.left) + i64::from(source.left), self.left),
            top: self.edge(i64::from(viewport.top) + i64::from(source.top), self.top),
            right: self.edge(
                i64::from(viewport.left) + i64::from(source.right),
                self.left,
            ),
            bottom: self.edge(i64::from(viewport.top) + i64::from(source.bottom), self.top),
        }
    }

    fn clip(self, rect: Rect) -> Option<Rect> {
        let rect = Rect {
            left: rect.left.max(0),
            top: rect.top.max(0),
            right: rect.right.min(i64::from(self.width)),
            bottom: rect.bottom.min(i64::from(self.height)),
        };
        (rect.left < rect.right && rect.top < rect.bottom).then_some(rect)
    }
}

/// Reuse the engine's validated chunk intersections. No residency decisions,
/// state reads, file IO, textures, or simulation changes occur here.
pub fn plan(frame: &Frame, camera: Camera) -> Result<Vec<Batch>, Rejection> {
    if !camera.valid() {
        return Err(Rejection::Camera);
    }
    let chunks = Visibility::from_frame(frame).ok_or(Rejection::NoFrame)?;
    Ok(chunks
        .chunks()
        .iter()
        .filter(|chunk| chunk.drawable != 0)
        .filter_map(|&source| {
            let destination = camera.project(frame.viewport(), source);
            camera.clip(destination).map(|scissor| Batch {
                source,
                destination,
                scissor,
            })
        })
        .collect())
}
