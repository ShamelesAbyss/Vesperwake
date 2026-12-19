//! Presentation-only terrain preparation for a bounded, immutable viewport.
//! Neither the simulation nor its save format depends on this representation.

use std::fmt;

/// Independent caps on both axes keep addressing and allocation predictable.
pub const MAX_AXIS: u16 = 128;
pub const MAX_CELLS: usize = (MAX_AXIS as usize) * (MAX_AXIS as usize);
const BATCH_COUNT: usize = 6;
const LUMEN: i32 = 4;
pub const PACKET_MAGIC: &[u8; 4] = b"EDL1";
pub const PACKET_HEADER_LEN: usize = 16;

/// The rectangle is defined in world tiles, with an exclusive right/bottom edge.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct Viewport {
    pub left: i32,
    pub top: i32,
    pub width: u16,
    pub height: u16,
}

impl Viewport {
    fn checked_area(self) -> Result<usize, FrameError> {
        if !(1..=MAX_AXIS).contains(&self.width) || !(1..=MAX_AXIS).contains(&self.height) {
            return Err(FrameError::Extent {
                width: self.width,
                height: self.height,
            });
        }
        self.left
            .checked_add(i32::from(self.width))
            .ok_or(FrameError::WorldEdge)?;
        self.top
            .checked_add(i32::from(self.height))
            .ok_or(FrameError::WorldEdge)?;
        Ok(usize::from(self.width) * usize::from(self.height))
    }
}

/// Kotlin's current tile ordinal is transported explicitly as a signed integer.
/// Ore appearance is presentation metadata; 0 is hidden, 1 natural, 2 installed.
#[derive(Debug, Clone, Copy)]
pub struct FrameInput<'a> {
    pub viewport: Viewport,
    pub tiles: &'a [i32],
    pub ore: &'a [u8],
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FrameError {
    Extent {
        width: u16,
        height: u16,
    },
    WorldEdge,
    PacketHeader,
    PacketLength {
        expected: usize,
        actual: usize,
    },
    Length {
        expected: usize,
        tiles: usize,
        ore: usize,
    },
    Tile {
        index: usize,
        value: i32,
    },
    Ore {
        index: usize,
        value: u8,
    },
    MisplacedOre {
        index: usize,
        tile: i32,
        value: u8,
    },
    Allocation,
}

impl fmt::Display for FrameError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match *self {
            Self::Extent { width, height } => {
                write!(f, "invalid terrain viewport {width}x{height}")
            }
            Self::WorldEdge => f.write_str("terrain viewport exceeds signed world bounds"),
            Self::PacketHeader => f.write_str("missing or invalid EDL1 packet header"),
            Self::PacketLength { expected, actual } => {
                write!(f, "expected {expected} packet bytes, got {actual}")
            }
            Self::Length {
                expected,
                tiles,
                ore,
            } => {
                write!(
                    f,
                    "expected {expected} cells, got {tiles} tiles and {ore} flags"
                )
            }
            Self::Tile { index, value } => write!(f, "unknown tile {value} at cell {index}"),
            Self::Ore { index, value } => {
                write!(f, "unknown ore appearance {value} at cell {index}")
            }
            Self::MisplacedOre { index, tile, value } => {
                write!(
                    f,
                    "ore appearance {value} on non-lumen tile {tile} at cell {index}"
                )
            }
            Self::Allocation => f.write_str("bounded frame allocation unavailable"),
        }
    }
}
impl std::error::Error for FrameError {}

/// Stable presentation discriminants; they are not tile IDs and never enter saves.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum Material {
    Air = 0,
    Moss = 1,
    Earth = 2,
    Stone = 3,
    Bedrock = 4,
    NaturalLumen = 5,
    InstalledLumen = 6,
}

impl Material {
    pub const DRAW_ORDER: [Self; BATCH_COUNT] = [
        Self::Moss,
        Self::Earth,
        Self::Stone,
        Self::Bedrock,
        Self::NaturalLumen,
        Self::InstalledLumen,
    ];

    pub const fn is_emissive(self) -> bool {
        matches!(self, Self::NaturalLumen | Self::InstalledLumen)
    }

    fn batch_index(self) -> Option<usize> {
        (self as usize).checked_sub(1)
    }

    // Called only after both inputs pass validation. Unknown values are not
    // rendered as fallback art, where they could reveal nominally hidden ore.
    fn known(tile: i32, appearance: u8) -> Self {
        match tile {
            0 => Self::Air,
            1 => Self::Moss,
            2 => Self::Earth,
            3 => Self::Stone,
            LUMEN if appearance == 1 => Self::NaturalLumen,
            LUMEN if appearance == 2 => Self::InstalledLumen,
            LUMEN => Self::Stone,
            5 => Self::Bedrock,
            _ => unreachable!("validated tile discriminant"),
        }
    }
}

#[derive(Debug, Default)]
pub struct Frame {
    viewport: Viewport,
    materials: Vec<Material>,
    order: Vec<u16>,
    offsets: [usize; BATCH_COUNT + 1],
}

impl Frame {
    pub fn viewport(&self) -> Viewport {
        self.viewport
    }

    /// Dense row-major cells, including air. Useful for neighbor-dependent art.
    pub fn materials(&self) -> &[Material] {
        &self.materials
    }

    /// Row-major local indices for a single material. Air never draws.
    pub fn batch(&self, material: Material) -> &[u16] {
        material
            .batch_index()
            .map_or(&[], |b| &self.order[self.offsets[b]..self.offsets[b + 1]])
    }

    /// Resolve a batch index or dense cell to its signed logical world position.
    pub fn world_position(&self, index: u16) -> Option<(i32, i32)> {
        if usize::from(index) >= self.materials.len() {
            return None;
        }
        let col = index % self.viewport.width;
        let row = index / self.viewport.width;
        Some((
            self.viewport.left + i32::from(col),
            self.viewport.top + i32::from(row),
        ))
    }
}

/// Resolved-material changes from the most recent successful frame prepare.
/// Indices are dense row-major positions in the new frame. When the viewport
/// changes, every current cell is listed so renderers can conservatively rebuild.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct FrameDelta<'a> {
    pub viewport_changed: bool,
    pub changed_cells: &'a [u16],
}

/// Owns bounded reusable buffers for materials, draw order, and frame deltas.
/// Returned frame references cannot outlive the next mutable prepare.
/// Steady-state calls fit inside existing capacity.
#[derive(Debug, Default)]
pub struct FrameBuilder {
    current: Frame,
    changed_cells: Vec<u16>,
    viewport_changed: bool,
}

impl FrameBuilder {
    pub fn current(&self) -> &Frame {
        &self.current
    }

    /// Delta metadata for the most recent successful `prepare` or `prepare_packet`.
    /// Rejected input leaves both the current frame and this delta unchanged.
    pub fn delta(&self) -> FrameDelta<'_> {
        FrameDelta {
            viewport_changed: self.viewport_changed,
            changed_cells: &self.changed_cells,
        }
    }

    pub fn prepare(&mut self, input: FrameInput<'_>) -> Result<&Frame, FrameError> {
        let area = input.viewport.checked_area()?;
        if input.tiles.len() != area || input.ore.len() != area {
            return Err(FrameError::Length {
                expected: area,
                tiles: input.tiles.len(),
                ore: input.ore.len(),
            });
        }
        let cells = input.tiles.iter().copied().zip(input.ore.iter().copied());
        self.prepare_cells(input.viewport, area, cells)
    }

    /// Accept a ready-to-upload EDL1 snapshot without copying or unpacking it.
    ///
    /// 0..4 magic; 4..6 width u16 LE; 6..8 height u16 LE; 8..12 left i32 LE;
    /// 12..16 top i32 LE; remaining bytes are row-major (tile, ore) pairs.
    /// This is a renderer interchange packet, not a save or network protocol.
    pub fn prepare_packet(&mut self, packet: &[u8]) -> Result<&Frame, FrameError> {
        if packet.len() < PACKET_HEADER_LEN || &packet[..4] != PACKET_MAGIC {
            return Err(FrameError::PacketHeader);
        }
        let viewport = Viewport {
            width: u16::from_le_bytes([packet[4], packet[5]]),
            height: u16::from_le_bytes([packet[6], packet[7]]),
            left: i32::from_le_bytes([packet[8], packet[9], packet[10], packet[11]]),
            top: i32::from_le_bytes([packet[12], packet[13], packet[14], packet[15]]),
        };
        let area = viewport.checked_area()?;
        let expected = PACKET_HEADER_LEN + 2 * area;
        if packet.len() != expected {
            return Err(FrameError::PacketLength {
                expected,
                actual: packet.len(),
            });
        }
        let cells = packet[PACKET_HEADER_LEN..]
            .chunks_exact(2)
            .map(|pair| (i32::from(pair[0]), pair[1]));
        self.prepare_cells(viewport, area, cells)
    }

    fn prepare_cells(
        &mut self,
        viewport: Viewport,
        area: usize,
        cells: impl Iterator<Item = (i32, u8)> + Clone,
    ) -> Result<&Frame, FrameError> {
        let mut counts = [0usize; BATCH_COUNT];
        for (index, (tile, flag)) in cells.clone().enumerate() {
            if !(0..6).contains(&tile) {
                return Err(FrameError::Tile { index, value: tile });
            }
            if flag > 2 {
                return Err(FrameError::Ore { index, value: flag });
            }
            if tile != LUMEN && flag != 0 {
                return Err(FrameError::MisplacedOre {
                    index,
                    tile,
                    value: flag,
                });
            }
            if let Some(b) = Material::known(tile, flag).batch_index() {
                counts[b] += 1;
            }
        }
        let mut offsets = [0; BATCH_COUNT + 1];
        for (b, count) in counts.into_iter().enumerate() {
            offsets[b + 1] = offsets[b] + count;
        }
        let draw_count = offsets[BATCH_COUNT];

        // Reserve before changing any logical frame or delta data. Failure may
        // grow capacity but preserves the previously prepared result.
        reserve_len(&mut self.changed_cells, area)?;
        reserve_len(&mut self.current.materials, area)?;
        reserve_len(&mut self.current.order, draw_count)?;

        let viewport_changed = self.current.viewport != viewport;
        self.changed_cells.clear();
        if viewport_changed {
            self.changed_cells
                .extend((0..area).map(|index| index as u16));
        }
        self.viewport_changed = viewport_changed;

        let frame = &mut self.current;
        if viewport_changed {
            frame.materials.clear();
        }
        frame.order.resize(draw_count, 0);

        // Stable counting sort: no per-material allocation and no comparison sort.
        let mut write_at = offsets;
        for (index, (tile, flag)) in cells.enumerate() {
            let material = Material::known(tile, flag);
            if viewport_changed {
                frame.materials.push(material);
            } else {
                if frame.materials[index] != material {
                    self.changed_cells.push(index as u16);
                }
                frame.materials[index] = material;
            }
            if let Some(b) = material.batch_index() {
                frame.order[write_at[b]] = index as u16; // viewport at most 16,384 cells
                write_at[b] += 1;
            }
        }
        frame.viewport = viewport;
        frame.offsets = offsets;
        Ok(frame)
    }
}

fn reserve_len<T>(buffer: &mut Vec<T>, requested: usize) -> Result<(), FrameError> {
    if buffer.capacity() < requested {
        // Geometric growth amortizes changing view sizes without exceeding MAX_CELLS.
        let target = requested
            .max(buffer.capacity().saturating_mul(2))
            .min(MAX_CELLS);
        buffer
            .try_reserve_exact(target - buffer.len())
            .map_err(|_| FrameError::Allocation)?;
    }
    Ok(())
}
