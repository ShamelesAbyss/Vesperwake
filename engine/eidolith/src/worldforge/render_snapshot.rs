//! Bounded, non-persistent view of authoritative WorldForge terrain for renderers.
use super::{Profile, WorldKey, WorldSession};
use crate::{
    chunk::{Chunk, Viewport, CHUNK_SIDE},
    genesis::Matter,
};

pub const FORMAT_VERSION: u16 = 1;
pub const MAX_SIDE: usize = 256;
pub const CELL_BYTES: usize = 4;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum SnapshotError {
    Viewport,
    OutputTooShort,
    NotResident,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Snapshot {
    pub format_version: u16,
    pub world: WorldKey,
    pub profile: Profile,
    pub viewport: Viewport,
    pub width: u16,
    pub height: u16,
    pub bytes_written: usize,
}

impl WorldSession {
    /// Writes [material, moisture, light, geology] per tile, in row-major order.
    /// Applies resident terrain edits, never encodes hidden deposit identities,
    /// and leaves the entire output unchanged if validation fails.
    /// Raw cave geometry is not fog-of-war filtered. Asynchronous hosts must
    /// check their session/request epoch before publishing a completed view.
    pub fn write_render_snapshot(
        &self,
        view: Viewport,
        out: &mut [u8],
    ) -> Result<Snapshot, SnapshotError> {
        let world = self.key.base();
        let dimension = |lo: i32, hi: i32| {
            let n = i64::from(hi) - i64::from(lo) + 1;
            usize::try_from(n).ok().filter(|n| (1..=MAX_SIDE).contains(n))
        };
        let width = dimension(view.left, view.right).ok_or(SnapshotError::Viewport)?;
        let height = dimension(view.top, view.bottom).ok_or(SnapshotError::Viewport)?;
        if !world.contains(view.left, view.top) || !world.contains(view.right, view.bottom) {
            return Err(SnapshotError::Viewport);
        }
        let bytes_written = width * height * CELL_BYTES;
        if out.len() < bytes_written {
            return Err(SnapshotError::OutputTooShort);
        }
        let left = Chunk::from_world(view.left, view.top);
        let right = Chunk::from_world(view.right, view.bottom);
        for cy in left.y..=right.y {
            for cx in left.x..=right.x {
                self.stream
                    .get(cx * CHUNK_SIDE, cy * CHUNK_SIDE)
                    .ok_or(SnapshotError::NotResident)?;
            }
        }

        let mut columns = [(0, 0u8); MAX_SIDE];
        for (dx, x) in (view.left..=view.right).enumerate() {
            columns[dx] = match self.terrain.and_then(|t| t.column(x)) {
                Some(col) => (col.surface_y, (u32::from(col.moisture) * 255 / 4096) as u8),
                None => (
                    world.surface(x).expect("validated world column"),
                    u8::try_from(world.field(x, 0, 224, 1, 221).clamp(0, 255)).unwrap_or(0),
                ),
            };
        }
        for (dy, y) in (view.top..=view.bottom).enumerate() {
            for (dx, x) in (view.left..=view.right).enumerate() {
                let (surface, moisture) = columns[dx];
                let depth = (y - surface).max(0);
                let matter = self.stream.get(x, y).expect("validated resident chunk").matter;
                let material = match matter {
                    Matter::Air if depth > 0 => 11,
                    Matter::Air => 0,
                    Matter::Water => 1,
                    Matter::Lava => 2,
                    Matter::Soil => 3,
                    Matter::Stone => 4,
                    Matter::Ice => 5,
                    Matter::Reef => 6,
                    Matter::Sand => 7,
                    Matter::Aetherstone => 8,
                    Matter::Obsidian => 9,
                    Matter::Bedrock => 10,
                };
                // Ambient depth cue for this preview, not a dynamic light solve.
                let light = if matter == Matter::Lava {
                    255
                } else {
                    (238 - depth.min(170) * 6 / 5).max(34) as u8
                };
                // Field follows world coordinates, never the camera, chunk, or frame.
                let coarse = world.field(x, y, 43, 19, 222);
                let bands = world.field(x, y, 23, 5, 223);
                let geology = ((coarse * 2 + bands) / 3).clamp(0, 255) as u8;
                let i = (dy * width + dx) * CELL_BYTES;
                out[i..i + CELL_BYTES].copy_from_slice(&[material, moisture, light, geology]);
            }
        }
        Ok(Snapshot {
            format_version: FORMAT_VERSION,
            world: self.key,
            profile: self.profile,
            viewport: view,
            width: width as u16,
            height: height as u16,
            bytes_written,
        })
    }
}
