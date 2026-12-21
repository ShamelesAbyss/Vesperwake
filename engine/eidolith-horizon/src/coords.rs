//! Stable signed Euclidean coordinate conversions between tiles, chunks, and regions.
//!
//! Storage regions (`256 x 256` tiles), render chunks (`32 x 32` tiles), and
//! population regions are distinct grids and never share implicit assumptions.

use crate::error::{HorizonError, Result};
use eidolith::chunk::{Chunk, Viewport, CHUNK_SIDE};
use eidolith::worldforge::WorldKey;

/// Side length of one durable edit storage region in tiles.
pub const REGION_SIDE: i32 = 256;
/// Number of tiles inside one storage region (`256 * 256`).
pub const REGION_AREA: usize = (REGION_SIDE as usize) * (REGION_SIDE as usize);
/// Number of render chunks along each axis of one storage region (`256 / 32 = 8`).
pub const CHUNKS_PER_REGION: i32 = REGION_SIDE / CHUNK_SIDE;

/// Signed tile coordinate.
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq, Hash, Ord, PartialOrd)]
pub struct TileCoord {
    pub x: i32,
    pub y: i32,
}

/// Signed storage-region coordinate (`256 x 256` tiles).
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq, Hash, Ord, PartialOrd)]
pub struct RegionCoord {
    pub x: i32,
    pub y: i32,
}

impl RegionCoord {
    /// Convert any signed tile coordinate to its enclosing storage region using
    /// Euclidean floor division so negative coordinates never alias toward zero.
    pub fn from_tile(x: i32, y: i32) -> Self {
        Self {
            x: x.div_euclid(REGION_SIDE),
            y: y.div_euclid(REGION_SIDE),
        }
    }

    /// Convert a render chunk coordinate to its enclosing storage region.
    pub fn from_chunk(chunk: Chunk) -> Self {
        Self {
            x: chunk.x.div_euclid(CHUNKS_PER_REGION),
            y: chunk.y.div_euclid(CHUNKS_PER_REGION),
        }
    }

    /// Top-left tile coordinate of this region, checked against `i32` overflow.
    pub fn origin_tile(self) -> Result<TileCoord> {
        Ok(TileCoord {
            x: self
                .x
                .checked_mul(REGION_SIDE)
                .ok_or(HorizonError::InvalidCoords)?,
            y: self
                .y
                .checked_mul(REGION_SIDE)
                .ok_or(HorizonError::InvalidCoords)?,
        })
    }

    /// Inclusive tile bounds `[left, top, right, bottom]` of this region.
    pub fn tile_bounds(self) -> Result<Viewport> {
        let origin = self.origin_tile()?;
        Ok(Viewport {
            left: origin.x,
            top: origin.y,
            right: origin
                .x
                .checked_add(REGION_SIDE - 1)
                .ok_or(HorizonError::InvalidCoords)?,
            bottom: origin
                .y
                .checked_add(REGION_SIDE - 1)
                .ok_or(HorizonError::InvalidCoords)?,
        })
    }

    /// Returns true if this region overlaps the finite bounds of `world`.
    pub fn overlaps_world(self, world: WorldKey) -> bool {
        let (width, height) = world.size.dimensions();
        let Ok(bounds) = self.tile_bounds() else {
            return false;
        };
        let min_x = -width / 2;
        let max_x = width / 2 - 1;
        let min_y = 0;
        let max_y = height - 1;
        bounds.right >= min_x && bounds.left <= max_x && bounds.bottom >= min_y && bounds.top <= max_y
    }
}

/// Convert a tile coordinate into `(RegionCoord, local_index)` where
/// `local_index = ly * 256 + lx` in `0..65536`.
pub fn tile_to_region_local(x: i32, y: i32) -> (RegionCoord, u16) {
    let region = RegionCoord::from_tile(x, y);
    let lx = x.rem_euclid(REGION_SIDE) as u16;
    let ly = y.rem_euclid(REGION_SIDE) as u16;
    (region, ly * (REGION_SIDE as u16) + lx)
}

/// Reconstruct the signed world tile coordinate from `(RegionCoord, local_index)`.
pub fn region_local_to_tile(region: RegionCoord, local_index: u16) -> Result<TileCoord> {
    if usize::from(local_index) >= REGION_AREA {
        return Err(HorizonError::InvalidCoords);
    }
    let origin = region.origin_tile()?;
    let lx = i32::from(local_index % (REGION_SIDE as u16));
    let ly = i32::from(local_index / (REGION_SIDE as u16));
    Ok(TileCoord {
        x: origin.x.checked_add(lx).ok_or(HorizonError::InvalidCoords)?,
        y: origin.y.checked_add(ly).ok_or(HorizonError::InvalidCoords)?,
    })
}

/// Convert a tile coordinate into `(Chunk, chunk_local_index)` where
/// `chunk_local_index` is in `0..1024`.
pub fn tile_to_chunk_local(x: i32, y: i32) -> (Chunk, u16) {
    let chunk = Chunk::from_world(x, y);
    let lx = x.rem_euclid(CHUNK_SIDE) as u16;
    let ly = y.rem_euclid(CHUNK_SIDE) as u16;
    (chunk, ly * (CHUNK_SIDE as u16) + lx)
}

/// Reconstruct the signed world tile coordinate from `(Chunk, chunk_local_index)`.
pub fn chunk_local_to_tile(chunk: Chunk, local_index: u16) -> Result<TileCoord> {
    let area = (CHUNK_SIDE * CHUNK_SIDE) as usize;
    if usize::from(local_index) >= area {
        return Err(HorizonError::InvalidCoords);
    }
    let ox = chunk
        .x
        .checked_mul(CHUNK_SIDE)
        .ok_or(HorizonError::InvalidCoords)?;
    let oy = chunk
        .y
        .checked_mul(CHUNK_SIDE)
        .ok_or(HorizonError::InvalidCoords)?;
    let lx = i32::from(local_index % (CHUNK_SIDE as u16));
    let ly = i32::from(local_index / (CHUNK_SIDE as u16));
    Ok(TileCoord {
        x: ox.checked_add(lx).ok_or(HorizonError::InvalidCoords)?,
        y: oy.checked_add(ly).ok_or(HorizonError::InvalidCoords)?,
    })
}

/// Validate that `(x, y)` lies inside the finite world bounds.
pub fn world_contains(world: WorldKey, x: i32, y: i32) -> bool {
    let (w, h) = world.size.dimensions();
    (-w / 2..w / 2).contains(&x) && (0..h).contains(&y)
}

/// Validate a viewport rectangle against world bounds and checked dimensions.
pub fn validate_viewport(world: WorldKey, view: Viewport) -> Result<(usize, usize)> {
    if view.left > view.right || view.top > view.bottom {
        return Err(HorizonError::InvalidCoords);
    }
    if !world_contains(world, view.left, view.top) || !world_contains(world, view.right, view.bottom)
    {
        return Err(HorizonError::InvalidCoords);
    }
    let w = i64::from(view.right)
        .checked_sub(i64::from(view.left))
        .and_then(|d| d.checked_add(1))
        .ok_or(HorizonError::InvalidCoords)?;
    let h = i64::from(view.bottom)
        .checked_sub(i64::from(view.top))
        .and_then(|d| d.checked_add(1))
        .ok_or(HorizonError::InvalidCoords)?;
    let wu = usize::try_from(w).map_err(|_| HorizonError::InvalidCoords)?;
    let hu = usize::try_from(h).map_err(|_| HorizonError::InvalidCoords)?;
    Ok((wu, hu))
}

/// Collect all storage regions touched by an inclusive viewport rectangle.
pub fn regions_in_viewport(view: Viewport) -> Result<Vec<RegionCoord>> {
    if view.left > view.right || view.top > view.bottom {
        return Err(HorizonError::InvalidCoords);
    }
    let r0 = RegionCoord::from_tile(view.left, view.top);
    let r1 = RegionCoord::from_tile(view.right, view.bottom);
    let cols = i64::from(r1.x) - i64::from(r0.x) + 1;
    let rows = i64::from(r1.y) - i64::from(r0.y) + 1;
    let count = cols.checked_mul(rows).ok_or(HorizonError::InvalidCoords)?;
    if count > 4096 {
        return Err(HorizonError::CapacityExceeded("too many regions in viewport"));
    }
    let mut out = Vec::with_capacity(count as usize);
    for ry in r0.y..=r1.y {
        for rx in r0.x..=r1.x {
            out.push(RegionCoord { x: rx, y: ry });
        }
    }
    Ok(out)
}
