//! Additive C ABI v2 frame-transport slice inside `eidolith-ffi`.
//!
//! Matches `include/eidolith_engine_v2.h` byte-for-byte.
//! `eidolith_frame_v1` and `EDL1`/`EDF1` remain pinned and untouched.

#![deny(unsafe_op_in_unsafe_fn)]

use eidolith::frame::{FrameBuilder, FrameError, Material, MAX_CELLS, PACKET_HEADER_LEN};
use std::cell::RefCell;
use std::mem::size_of;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::slice;

pub const EIDOLITH_ENGINE_V2_ABI_VERSION: u32 = 2;
pub const EIDOLITH_LUMEN_STAGING_SLOTS: u32 = 2;
pub const EIDOLITH_LUMEN_DEFAULT_IN_FLIGHT: u32 = 1;
pub const EIDOLITH_V2_BATCH_COUNT: usize = 6;
pub const EIDOLITH_V2_MAX_ART_EPOCH: u32 = 0xFFFF;

pub const EIDOLITH_V2_OK: i32 = 0;
pub const EIDOLITH_V2_BAD_POINTER: i32 = -1;
pub const EIDOLITH_V2_BAD_VERSION: i32 = -2;
pub const EIDOLITH_V2_BAD_SIZE: i32 = -3;
pub const EIDOLITH_V2_STALE_GENERATION: i32 = -4;
pub const EIDOLITH_V2_BAD_SLOT: i32 = -5;
pub const EIDOLITH_V2_BAD_PACKET: i32 = -6;
pub const EIDOLITH_V2_OUTPUT_TOO_SMALL: i32 = -7;
pub const EIDOLITH_V2_INTERNAL: i32 = -8;
pub const EIDOLITH_V2_EPOCH_MISMATCH: i32 = -9;
pub const EIDOLITH_V2_EPOCH_OVERFLOW: i32 = -10;
pub const EIDOLITH_V2_BAD_TOKEN: i32 = -11;

pub const EIDOLITH_TILE_FLAG_EMISSIVE: u8 = 1 << 0;
pub const EIDOLITH_TILE_FLAG_EXPOSED: u8 = 1 << 1;
pub const EIDOLITH_TILE_FLAG_WET: u8 = 1 << 2;
pub const EIDOLITH_TILE_FLAG_WIND_SWAY: u8 = 1 << 3;
pub const EIDOLITH_TILE_FLAG_INSTALLED_LUMEN: u8 = 1 << 4;

const PRISMA_NORTH: u8 = 1;
const PRISMA_EAST: u8 = 2;
const PRISMA_SOUTH: u8 = 4;
const PRISMA_WEST: u8 = 8;

const MAX_EDL: usize = PACKET_HEADER_LEN + 2 * MAX_CELLS;

thread_local! {
    static V2_BUILDER: RefCell<FrameBuilder> = RefCell::new(FrameBuilder::default());
}

/// Opaque generation- and admission-scoped lease matching `eidolith::lumen::BufferLease` (32 B).
#[repr(C)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct EidolithBufferLeaseV2 {
    pub opaque_handle: u64,
    pub surface_generation: u64,
    pub admission_token: u64,
    pub slot_index: u32,
    pub art_epoch: u32,
}

/// Shared 16-byte GPU tile instance using four explicit `u32` words.
#[repr(C)]
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct EidolithGpuTileInstanceV2 {
    pub word0: u32,
    pub word1: u32,
    pub word2: u32,
    pub word3: u32,
}

impl EidolithGpuTileInstanceV2 {
    #[allow(clippy::too_many_arguments)]
    pub const fn pack(
        tile_x: i16,
        tile_y: i16,
        atlas_index: u16,
        light_level: u8,
        flags: u8,
        tint_rgba: u32,
        art_epoch: u16,
        anim_phase: u16,
    ) -> Self {
        Self {
            word0: (tile_x as u16 as u32) | ((tile_y as u16 as u32) << 16),
            word1: (atlas_index as u32) | ((light_level as u32) << 16) | ((flags as u32) << 24),
            word2: tint_rgba,
            word3: (art_epoch as u32) | ((anim_phase as u32) << 16),
        }
    }

    pub const fn tile_x(self) -> i16 {
        (self.word0 & 0xFFFF) as u16 as i16
    }

    pub const fn tile_y(self) -> i16 {
        ((self.word0 >> 16) & 0xFFFF) as u16 as i16
    }

    pub const fn atlas_index(self) -> u16 {
        (self.word1 & 0xFFFF) as u16
    }

    pub const fn light_level(self) -> u8 {
        ((self.word1 >> 16) & 0xFF) as u8
    }

    pub const fn flags(self) -> u8 {
        ((self.word1 >> 24) & 0xFF) as u8
    }

    pub const fn tint_rgba(self) -> u32 {
        self.word2
    }

    pub const fn art_epoch(self) -> u16 {
        (self.word3 & 0xFFFF) as u16
    }

    pub const fn anim_phase(self) -> u16 {
        ((self.word3 >> 16) & 0xFFFF) as u16
    }
}

/// Versioned, sized frame-transport input matching `eidolith_engine_v2.h`.
#[repr(C)]
#[derive(Debug, Clone, Copy)]
pub struct EidolithFrameTransportInputV2 {
    pub abi_version: u32,
    pub struct_size: u32,
    pub surface_generation: u64,
    pub admission_token: u64,
    pub snapshot_revision: u64,
    pub lease: EidolithBufferLeaseV2,
    pub packet: *const u8,
    pub packet_len: usize,
    pub art_epoch: u32,
    pub default_tint_rgba: u32,
    pub default_anim_phase: u16,
    pub ambient_light: u8,
    pub reserved: u8,
    pub reserved2: u32,
}

/// Versioned, sized frame-transport summary matching `eidolith_engine_v2.h`.
#[repr(C)]
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct EidolithFrameTransportOutputV2 {
    pub abi_version: u32,
    pub struct_size: u32,
    pub surface_generation: u64,
    pub admission_token: u64,
    pub snapshot_revision: u64,
    pub staging_slot: u32,
    pub art_epoch: u32,
    pub instance_count: u32,
    pub emissive_count: u32,
    pub batch_offsets: [u32; EIDOLITH_V2_BATCH_COUNT + 1],
    pub viewport_left: i32,
    pub viewport_top: i32,
    pub viewport_width: u16,
    pub viewport_height: u16,
}

/// Map resolved `Material` to canonical `PrismaAtlas` tile ordinal (`0..=5`).
/// Hidden Lumen is already resolved to `Material::Stone` (3) by `FrameBuilder`.
const fn prisma_tile_ordinal(material: Material) -> u8 {
    match material {
        Material::Air => 0,
        Material::Moss => 1,
        Material::Earth => 2,
        Material::Stone => 3,
        Material::NaturalLumen | Material::InstalledLumen => 4,
        Material::Bedrock => 5,
    }
}

/// Matches `PrismaAtlas.connects(a, b)`: Moss (1) and Earth (2) form one connected mass.
const fn prisma_connects(a: u8, b: u8) -> bool {
    a != 0 && (a == b || ((a == 1 || a == 2) && (b == 1 || b == 2)))
}

/// Matches `PrismaAtlas.mask(...)`: unknown neighbors at viewport edges connect.
fn prisma_mask(mats: &[Material], width: usize, height: usize, col: usize, row: usize) -> u8 {
    let tile = prisma_tile_ordinal(mats[row * width + col]);
    if tile == 0 {
        return 0;
    }
    let mut mask = 0u8;
    if row == 0 || prisma_connects(tile, prisma_tile_ordinal(mats[(row - 1) * width + col])) {
        mask |= PRISMA_NORTH;
    }
    if col + 1 == width || prisma_connects(tile, prisma_tile_ordinal(mats[row * width + col + 1])) {
        mask |= PRISMA_EAST;
    }
    if row + 1 == height || prisma_connects(tile, prisma_tile_ordinal(mats[(row + 1) * width + col]))
    {
        mask |= PRISMA_SOUTH;
    }
    if col == 0 || prisma_connects(tile, prisma_tile_ordinal(mats[row * width + col - 1])) {
        mask |= PRISMA_WEST;
    }
    mask
}

/// Matches `PrismaAtlas.variant(worldX, worldY, tile)` using JVM 32-bit wrapping semantics.
const fn prisma_variant(world_x: i32, world_y: i32, tile: u8) -> u16 {
    let mut h = (world_x.wrapping_mul(0x1f12_3bb5_u32 as i32)
        ^ world_y.wrapping_mul(0x159a_55e5_u32 as i32)
        ^ (tile as i32).wrapping_mul(0x511)) as u32;
    h = (h ^ (h >> 16)).wrapping_mul(0x045d_9f3b);
    (((h ^ (h >> 16)) >> 1) % 3) as u16
}

/// Matches `PrismaAtlas.terrainId(tile, mask, variant)` (`0..239`).
const fn prisma_terrain_id(tile: u8, mask: u8, variant: u16) -> u16 {
    ((tile - 1) as u16) * 48 + (mask as u16) * 3 + variant
}

fn ranges_overlap(a: usize, a_len: usize, b: usize, b_len: usize) -> bool {
    if a_len == 0 || b_len == 0 {
        return false;
    }
    match (a.checked_add(a_len), b.checked_add(b_len)) {
        (Some(a_end), Some(b_end)) => a < b_end && b < a_end,
        _ => true,
    }
}

/// Coarse frame-transport entry point.
///
/// # Safety
/// Caller guarantees `input` and `summary_out` point to valid initialized structs of their
/// respective types, `input.packet` is readable for `input.packet_len` bytes, and
/// `instances_out` is writable for `instances_cap` elements of `EidolithGpuTileInstanceV2`.
/// All buffers must be disjoint and exclusively accessible during the call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_transport_frame_v2(
    input: *const EidolithFrameTransportInputV2,
    instances_out: *mut EidolithGpuTileInstanceV2,
    instances_cap: usize,
    summary_out: *mut EidolithFrameTransportOutputV2,
) -> i32 {
    if input.is_null() || summary_out.is_null() || (instances_cap > 0 && instances_out.is_null()) {
        return EIDOLITH_V2_BAD_POINTER;
    }

    // SAFETY: Caller guarantees non-null valid pointers to input and summary_out.
    let inp = unsafe { &*input };
    let sum_header = unsafe { &*summary_out };

    if inp.abi_version != EIDOLITH_ENGINE_V2_ABI_VERSION
        || sum_header.abi_version != EIDOLITH_ENGINE_V2_ABI_VERSION
    {
        return EIDOLITH_V2_BAD_VERSION;
    }
    if inp.struct_size as usize != size_of::<EidolithFrameTransportInputV2>()
        || sum_header.struct_size as usize != size_of::<EidolithFrameTransportOutputV2>()
    {
        return EIDOLITH_V2_BAD_SIZE;
    }
    if inp.reserved != 0 || inp.reserved2 != 0 {
        return EIDOLITH_V2_BAD_PACKET;
    }
    if inp.lease.surface_generation != inp.surface_generation {
        return EIDOLITH_V2_STALE_GENERATION;
    }
    if inp.admission_token == 0 || inp.lease.admission_token != inp.admission_token {
        return EIDOLITH_V2_BAD_TOKEN;
    }
    if inp.art_epoch != inp.lease.art_epoch {
        return EIDOLITH_V2_EPOCH_MISMATCH;
    }
    if inp.art_epoch > EIDOLITH_V2_MAX_ART_EPOCH {
        return EIDOLITH_V2_EPOCH_OVERFLOW;
    }
    if inp.lease.slot_index >= EIDOLITH_LUMEN_STAGING_SLOTS {
        return EIDOLITH_V2_BAD_SLOT;
    }
    if inp.packet.is_null()
        || inp.packet_len > isize::MAX as usize
        || !(PACKET_HEADER_LEN..=MAX_EDL).contains(&inp.packet_len)
    {
        return EIDOLITH_V2_BAD_PACKET;
    }

    let inst_bytes = match instances_cap.checked_mul(size_of::<EidolithGpuTileInstanceV2>()) {
        Some(b) if b <= isize::MAX as usize => b,
        _ => return EIDOLITH_V2_BAD_POINTER,
    };
    let pkt_addr = inp.packet as usize;
    let out_addr = instances_out as usize;
    let sum_addr = summary_out as usize;
    if ranges_overlap(pkt_addr, inp.packet_len, out_addr, inst_bytes)
        || ranges_overlap(
            pkt_addr,
            inp.packet_len,
            sum_addr,
            size_of::<EidolithFrameTransportOutputV2>(),
        )
        || ranges_overlap(
            out_addr,
            inst_bytes,
            sum_addr,
            size_of::<EidolithFrameTransportOutputV2>(),
        )
    {
        return EIDOLITH_V2_BAD_POINTER;
    }

    // SAFETY: pointer validity, length, and disjointness checked above.
    let packet = unsafe { slice::from_raw_parts(inp.packet, inp.packet_len) };
    let out_slice = if instances_cap == 0 {
        &mut [][..]
    } else {
        // SAFETY: instances_out is non-null, properly sized, and disjoint.
        unsafe { slice::from_raw_parts_mut(instances_out, instances_cap) }
    };

    let result = catch_unwind(AssertUnwindSafe(|| {
        V2_BUILDER
            .try_with(|slot| {
                let mut builder = slot.try_borrow_mut().map_err(|_| EIDOLITH_V2_INTERNAL)?;
                let frame = builder.prepare_packet(packet).map_err(|err| {
                    if err == FrameError::Allocation {
                        EIDOLITH_V2_INTERNAL
                    } else {
                        EIDOLITH_V2_BAD_PACKET
                    }
                })?;

                let mut offsets = [0u32; EIDOLITH_V2_BATCH_COUNT + 1];
                let mut total: u32 = 0;
                for (i, mat) in Material::DRAW_ORDER.iter().copied().enumerate() {
                    let count =
                        u32::try_from(frame.batch(mat).len()).map_err(|_| EIDOLITH_V2_INTERNAL)?;
                    total = total.checked_add(count).ok_or(EIDOLITH_V2_INTERNAL)?;
                    offsets[i + 1] = total;
                }
                if (total as usize) > out_slice.len() {
                    return Err(EIDOLITH_V2_OUTPUT_TOO_SMALL);
                }

                let view = frame.viewport();
                let width = usize::from(view.width);
                let height = usize::from(view.height);
                let mats = frame.materials();
                let art_epoch = inp.art_epoch as u16; // Already proven <= 0xFFFF above.
                let mut write_idx = 0usize;
                let mut emissive_count = 0u32;

                for mat in Material::DRAW_ORDER {
                    let is_emissive = mat.is_emissive();
                    let tile_ord = prisma_tile_ordinal(mat);
                    for &cell_idx in frame.batch(mat) {
                        let idx = usize::from(cell_idx);
                        let col = idx % width;
                        let row = idx / width;
                        let world_x = view.left.wrapping_add(col as i32);
                        let world_y = view.top.wrapping_add(row as i32);
                        let mask = prisma_mask(mats, width, height, col, row);
                        let variant = prisma_variant(world_x, world_y, tile_ord);
                        let atlas_index = prisma_terrain_id(tile_ord, mask, variant);

                        let exposed = row == 0
                            || mats
                                .get(idx.saturating_sub(width))
                                .is_some_and(|above| *above == Material::Air);
                        let mut flags = 0u8;
                        if is_emissive {
                            flags |= EIDOLITH_TILE_FLAG_EMISSIVE;
                            emissive_count = emissive_count.saturating_add(1);
                        }
                        if mat == Material::InstalledLumen {
                            flags |= EIDOLITH_TILE_FLAG_INSTALLED_LUMEN;
                        }
                        if exposed {
                            flags |= EIDOLITH_TILE_FLAG_EXPOSED;
                        }
                        let light = if is_emissive {
                            255u8
                        } else {
                            inp.ambient_light
                        };
                        out_slice[write_idx] = EidolithGpuTileInstanceV2::pack(
                            col as i16,
                            row as i16,
                            atlas_index,
                            light,
                            flags,
                            inp.default_tint_rgba,
                            art_epoch,
                            inp.default_anim_phase,
                        );
                        write_idx += 1;
                    }
                }

                let summary = EidolithFrameTransportOutputV2 {
                    abi_version: EIDOLITH_ENGINE_V2_ABI_VERSION,
                    struct_size: size_of::<EidolithFrameTransportOutputV2>() as u32,
                    surface_generation: inp.surface_generation,
                    admission_token: inp.admission_token,
                    snapshot_revision: inp.snapshot_revision,
                    staging_slot: inp.lease.slot_index,
                    art_epoch: inp.art_epoch,
                    instance_count: total,
                    emissive_count,
                    batch_offsets: offsets,
                    viewport_left: view.left,
                    viewport_top: view.top,
                    viewport_width: view.width,
                    viewport_height: view.height,
                };
                Ok(summary)
            })
            .map_err(|_| EIDOLITH_V2_INTERNAL)?
    }));

    match result {
        Ok(Ok(summary)) => {
            // SAFETY: summary_out is valid, writable, and disjoint from all other buffers.
            unsafe { *summary_out = summary };
            EIDOLITH_V2_OK
        }
        Ok(Err(code)) => code,
        Err(payload) => {
            std::mem::forget(payload);
            EIDOLITH_V2_INTERNAL
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::eidolith_frame_v1;

    fn make_edl1(left: i32, top: i32, width: u16, height: u16, cells: &[(u8, u8)]) -> Vec<u8> {
        let mut pkt = Vec::with_capacity(PACKET_HEADER_LEN + cells.len() * 2);
        pkt.extend_from_slice(b"EDL1");
        pkt.extend_from_slice(&width.to_le_bytes());
        pkt.extend_from_slice(&height.to_le_bytes());
        pkt.extend_from_slice(&left.to_le_bytes());
        pkt.extend_from_slice(&top.to_le_bytes());
        for &(tile, ore) in cells {
            pkt.push(tile);
            pkt.push(ore);
        }
        pkt
    }

    fn base_input(pkt: &[u8]) -> EidolithFrameTransportInputV2 {
        EidolithFrameTransportInputV2 {
            abi_version: EIDOLITH_ENGINE_V2_ABI_VERSION,
            struct_size: size_of::<EidolithFrameTransportInputV2>() as u32,
            surface_generation: 42,
            admission_token: 777,
            snapshot_revision: 9,
            lease: EidolithBufferLeaseV2 {
                opaque_handle: 0xDEAD_BEEF,
                surface_generation: 42,
                admission_token: 777,
                slot_index: 1,
                art_epoch: 3,
            },
            packet: pkt.as_ptr(),
            packet_len: pkt.len(),
            art_epoch: 3,
            default_tint_rgba: 0xFFFF_FFFF,
            default_anim_phase: 11,
            ambient_light: 128,
            reserved: 0,
            reserved2: 0,
        }
    }

    fn base_summary() -> EidolithFrameTransportOutputV2 {
        EidolithFrameTransportOutputV2 {
            abi_version: EIDOLITH_ENGINE_V2_ABI_VERSION,
            struct_size: size_of::<EidolithFrameTransportOutputV2>() as u32,
            ..Default::default()
        }
    }

    #[test]
    fn gpu_tile_instance_is_16_bytes_and_matches_byte_fixture() {
        assert_eq!(size_of::<EidolithBufferLeaseV2>(), 32);
        assert_eq!(size_of::<EidolithGpuTileInstanceV2>(), 16);
        assert_eq!(size_of::<EidolithFrameTransportInputV2>(), 96);
        assert_eq!(size_of::<EidolithFrameTransportOutputV2>(), 88);

        let inst = EidolithGpuTileInstanceV2::pack(
            -3,
            12,
            5,
            255,
            EIDOLITH_TILE_FLAG_EMISSIVE | EIDOLITH_TILE_FLAG_EXPOSED,
            0xAABB_CCDD,
            7,
            0x1234,
        );
        // Exact deterministic word fixture shared with tests/engine_v2_layout.cpp.
        assert_eq!(inst.word0, 0x000C_FFFD);
        assert_eq!(inst.word1, 0x03FF_0005);
        assert_eq!(inst.word2, 0xAABB_CCDD);
        assert_eq!(inst.word3, 0x1234_0007);
    }

    #[test]
    fn transport_v2_resolves_prisma_atlas_ids_and_keeps_lumen_variants_distinct() {
        // 3x2 viewport:
        // Row 0: Air(0,0)             Moss(1,0)           Earth(2,0)
        // Row 1: HiddenLumen(4,0)     NaturalLumen(4,1)   InstalledLumen(4,2)
        let pkt = make_edl1(
            -10,
            5,
            3,
            2,
            &[(0, 0), (1, 0), (2, 0), (4, 0), (4, 1), (4, 2)],
        );

        // Verify v1 still works unchanged.
        let mut edf = vec![0u8; 4096];
        let v1_len =
            unsafe { eidolith_frame_v1(pkt.as_ptr(), pkt.len(), edf.as_mut_ptr(), edf.len()) };
        assert!(v1_len > 0);
        assert_eq!(u16::from_le_bytes([edf[18], edf[19]]) as usize, 5);

        let inp = base_input(&pkt);
        let mut instances = [EidolithGpuTileInstanceV2::default(); 6];
        let mut summary = base_summary();
        let rc = unsafe {
            eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), instances.len(), &mut summary)
        };
        assert_eq!(rc, EIDOLITH_V2_OK);
        assert_eq!(summary.instance_count, 5);
        assert_eq!(summary.emissive_count, 2);
        assert_eq!(summary.admission_token, 777);
        assert_eq!(summary.art_epoch, 3);
        assert_eq!(summary.batch_offsets, [0, 1, 2, 3, 3, 4, 5]);

        // Moss at (1,0) connects to North edge, East Earth, NOT South NaturalLumen, NOT West Air => mask 3
        let moss_id = instances[0].atlas_index();
        assert!((0..48).contains(&moss_id), "moss_id={moss_id}");
        assert_eq!(
            moss_id,
            prisma_terrain_id(1, PRISMA_NORTH | PRISMA_EAST, prisma_variant(-9, 5, 1))
        );

        // Earth at (2,0) connects to North/East edges and West Moss => mask 11 (N|E|W)
        let earth_id = instances[1].atlas_index();
        assert!((48..96).contains(&earth_id), "earth_id={earth_id}");
        assert_eq!(
            earth_id,
            prisma_terrain_id(
                2,
                PRISMA_NORTH | PRISMA_EAST | PRISMA_WEST,
                prisma_variant(-8, 5, 2)
            )
        );

        // Hidden Lumen at (0,1) resolves to Stone (96..143), NOT Moss (0..47) and NOT Lumen (144..191)
        let hidden_id = instances[2].atlas_index();
        assert!((96..144).contains(&hidden_id), "hidden_id={hidden_id}");
        assert_eq!(instances[2].light_level(), 128);
        assert_eq!(instances[2].flags(), EIDOLITH_TILE_FLAG_EXPOSED);

        // Natural Lumen at (1,1) -> PrismaAtlas Lumen (144..191), EMISSIVE only
        let nat_id = instances[3].atlas_index();
        assert!((144..192).contains(&nat_id), "nat_id={nat_id}");
        assert_eq!(instances[3].light_level(), 255);
        assert_eq!(instances[3].flags(), EIDOLITH_TILE_FLAG_EMISSIVE);

        // Installed Lumen at (2,1) -> PrismaAtlas Lumen (144..191), EMISSIVE | INSTALLED_LUMEN
        let inst_id = instances[4].atlas_index();
        assert!((144..192).contains(&inst_id), "inst_id={inst_id}");
        assert_eq!(instances[4].light_level(), 255);
        assert_eq!(
            instances[4].flags(),
            EIDOLITH_TILE_FLAG_EMISSIVE | EIDOLITH_TILE_FLAG_INSTALLED_LUMEN
        );
    }

    #[test]
    fn rejects_epoch_token_generation_slot_version_and_size_errors() {
        let pkt = make_edl1(0, 0, 1, 1, &[(5, 0)]); // Bedrock
        let mut instances = [EidolithGpuTileInstanceV2::default(); 1];
        let mut summary = base_summary();

        // Bedrock maps to 192..239 when valid.
        let ok_inp = base_input(&pkt);
        assert_eq!(
            unsafe {
                eidolith_transport_frame_v2(&ok_inp, instances.as_mut_ptr(), 1, &mut summary)
            },
            EIDOLITH_V2_OK
        );
        assert!((192..240).contains(&instances[0].atlas_index()));

        let mut inp = base_input(&pkt);
        inp.admission_token = 0;
        assert_eq!(
            unsafe { eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary) },
            EIDOLITH_V2_BAD_TOKEN
        );

        inp = base_input(&pkt);
        inp.lease.admission_token = 888;
        assert_eq!(
            unsafe { eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary) },
            EIDOLITH_V2_BAD_TOKEN
        );

        inp = base_input(&pkt);
        inp.art_epoch = 4;
        assert_eq!(
            unsafe { eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary) },
            EIDOLITH_V2_EPOCH_MISMATCH
        );

        inp = base_input(&pkt);
        inp.art_epoch = 0x1_0000;
        inp.lease.art_epoch = 0x1_0000;
        assert_eq!(
            unsafe { eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary) },
            EIDOLITH_V2_EPOCH_OVERFLOW
        );

        inp = base_input(&pkt);
        inp.lease.surface_generation = 41;
        assert_eq!(
            unsafe { eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary) },
            EIDOLITH_V2_STALE_GENERATION
        );

        inp = base_input(&pkt);
        inp.lease.slot_index = EIDOLITH_LUMEN_STAGING_SLOTS;
        assert_eq!(
            unsafe { eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary) },
            EIDOLITH_V2_BAD_SLOT
        );

        inp = base_input(&pkt);
        inp.abi_version = 99;
        assert_eq!(
            unsafe { eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary) },
            EIDOLITH_V2_BAD_VERSION
        );

        inp = base_input(&pkt);
        inp.struct_size = 12;
        assert_eq!(
            unsafe { eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary) },
            EIDOLITH_V2_BAD_SIZE
        );
    }
}
