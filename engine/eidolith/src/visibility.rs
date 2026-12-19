//! Bridge validated terrain frames to streaming and renderer chunk culling.

use crate::{chunk, frame};
use chunk::{Budget, Chunk, Plan, PlanError, CHUNK_SIDE};
use frame::{Frame, Material, MAX_AXIS};

// An unaligned viewport can touch one more chunk than its aligned span.
const MAX_CHUNKS_PER_AXIS: usize =
    ((MAX_AXIS as usize + CHUNK_SIDE as usize - 2) / CHUNK_SIDE as usize) + 1;
const MAX_VISIBLE_CHUNKS: usize = MAX_CHUNKS_PER_AXIS * MAX_CHUNKS_PER_AXIS;

/// Half-open rectangle in frame-local tiles, clipped to the available evidence.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct VisibleChunk {
    pub key: Chunk,
    pub left: u16,
    pub top: u16,
    pub right: u16,
    pub bottom: u16,
    pub drawable: u16,
    pub emissive: u16,
}

#[derive(Debug, PartialEq, Eq)]
pub struct Visibility {
    bounds: chunk::Viewport,
    chunks: [VisibleChunk; MAX_VISIBLE_CHUNKS],
    count: usize,
}

impl Visibility {
    /// Default/unprepared frames have no visibility. Prepared frames keep
    /// hidden ore masked because only the frame's validated materials are read.
    pub fn from_frame(frame: &Frame) -> Option<Self> {
        let v = frame.viewport();
        let width = usize::from(v.width);
        if width == 0 || v.height == 0 {
            return None;
        }
        let right = v.left.checked_add(i32::from(v.width) - 1)?;
        let bottom = v.top.checked_add(i32::from(v.height) - 1)?;
        let mut result = Self {
            bounds: chunk::Viewport {
                left: v.left,
                top: v.top,
                right,
                bottom,
            },
            chunks: [VisibleChunk::default(); MAX_VISIBLE_CHUNKS],
            count: 0,
        };
        let first = Chunk::from_world(v.left, v.top);
        let last = Chunk::from_world(right, bottom);
        let intersection = |key: i32, origin: i32, end: i32| {
            // Use i64 so the exclusive upper edge of the final signed chunk is representable.
            let start = i64::from(key) * i64::from(CHUNK_SIDE);
            let finish = start + i64::from(CHUNK_SIDE);
            let origin = i64::from(origin);
            (
                (start.max(origin) - origin) as u16,
                (finish.min(i64::from(end) + 1) - origin) as u16,
            )
        };
        for cy in first.y..=last.y {
            let (y0, y1) = intersection(cy, v.top, bottom);
            for cx in first.x..=last.x {
                let (x0, x1) = intersection(cx, v.left, right);
                let mut span = VisibleChunk {
                    key: Chunk { x: cx, y: cy },
                    left: x0,
                    top: y0,
                    right: x1,
                    bottom: y1,
                    drawable: 0,
                    emissive: 0,
                };
                for y in usize::from(y0)..usize::from(y1) {
                    let a = y * width + usize::from(x0);
                    let b = y * width + usize::from(x1);
                    for &material in &frame.materials()[a..b] {
                        span.drawable += u16::from(material != Material::Air);
                        span.emissive += u16::from(material.is_emissive());
                    }
                }
                result.chunks[result.count] = span;
                result.count += 1;
            }
        }
        Some(result)
    }

    /// Row-major visible intersections. An all-air intersection may skip
    /// drawing, but is still visible to streaming and not proof of an empty chunk.
    pub fn chunks(&self) -> &[VisibleChunk] {
        &self.chunks[..self.count]
    }

    pub fn admission(&self, resident: &[Chunk], budget: Budget) -> Result<Plan, PlanError> {
        chunk::plan(self.bounds, resident, budget)
    }

    /// Plan while protecting resident chunks used by in-flight renderer work.
    /// Pinned chunks remain part of the resident budget and are never evicted.
    pub fn admission_with_pins(
        &self,
        resident: &[Chunk],
        pinned: &[Chunk],
        budget: Budget,
    ) -> Result<Plan, PlanError> {
        chunk::plan_with_pins(self.bounds, resident, pinned, budget)
    }
}
