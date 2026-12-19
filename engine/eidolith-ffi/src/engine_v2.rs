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

pub const EIDOLITH_V2_OK: i32 = 0;
pub const EIDOLITH_V2_BAD_POINTER: i32 = -1;
pub const EIDOLITH_V2_BAD_VERSION: i32 = -2;
pub const EIDOLITH_V2_BAD_SIZE: i32 = -3;
pub const EIDOLITH_V2_STALE_GENERATION: i32 = -4;
pub const EIDOLITH_V2_BAD_SLOT: i32 = -5;
pub const EIDOLITH_V2_BAD_PACKET: i32 = -6;
pub const EIDOLITH_V2_OUTPUT_TOO_SMALL: i32 = -7;
pub const EIDOLITH_V2_INTERNAL: i32 = -8;

pub const EIDOLITH_TILE_FLAG_EMISSIVE: u8 = 1 << 0;
pub const EIDOLITH_TILE_FLAG_EXPOSED: u8 = 1 << 1;

const MAX_EDL: usize = PACKET_HEADER_LEN + 2 * MAX_CELLS;

thread_local! {
    static V2_BUILDER: RefCell<FrameBuilder> = RefCell::new(FrameBuilder::default());
}

/// Opaque generation-scoped lease passed from NEXUS/native renderer to LUMEN.
#[repr(C)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct EidolithBufferLeaseV2 {
    pub opaque_handle: u64,
    pub surface_generation: u64,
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
    pub snapshot_revision: u64,
    pub lease: EidolithBufferLeaseV2,
    pub packet: *const u8,
    pub packet_len: usize,
    pub default_tint_rgba: u32,
    pub default_anim_phase: u16,
    pub ambient_light: u8,
    pub reserved: u8,
}

/// Versioned, sized frame-transport summary matching `eidolith_engine_v2.h`.
#[repr(C)]
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct EidolithFrameTransportOutputV2 {
    pub abi_version: u32,
    pub struct_size: u32,
    pub surface_generation: u64,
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
    if inp.reserved != 0 {
        return EIDOLITH_V2_BAD_PACKET;
    }
    if inp.lease.surface_generation != inp.surface_generation {
        return EIDOLITH_V2_STALE_GENERATION;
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
                let mats = frame.materials();
                let art_epoch = (inp.lease.art_epoch & 0xFFFF) as u16;
                let mut write_idx = 0usize;
                let mut emissive_count = 0u32;

                for mat in Material::DRAW_ORDER {
                    let is_emissive = mat.is_emissive();
                    let atlas_index = mat as u16;
                    for &cell_idx in frame.batch(mat) {
                        let idx = usize::from(cell_idx);
                        let col = (idx % width) as i16;
                        let row = (idx / width) as i16;
                        let exposed = row == 0
                            || mats
                                .get(idx.saturating_sub(width))
                                .is_some_and(|above| *above == Material::Air);
                        let mut flags = 0u8;
                        if is_emissive {
                            flags |= EIDOLITH_TILE_FLAG_EMISSIVE;
                            emissive_count = emissive_count.saturating_add(1);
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
                            col,
                            row,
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
                    snapshot_revision: inp.snapshot_revision,
                    staging_slot: inp.lease.slot_index,
                    art_epoch: inp.lease.art_epoch,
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

    #[test]
    fn gpu_tile_instance_is_16_bytes_and_matches_byte_fixture() {
        assert_eq!(size_of::<EidolithGpuTileInstanceV2>(), 16);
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

        assert_eq!(inst.tile_x(), -3);
        assert_eq!(inst.tile_y(), 12);
        assert_eq!(inst.atlas_index(), 5);
        assert_eq!(inst.light_level(), 255);
        assert_eq!(
            inst.flags(),
            EIDOLITH_TILE_FLAG_EMISSIVE | EIDOLITH_TILE_FLAG_EXPOSED
        );
        assert_eq!(inst.tint_rgba(), 0xAABB_CCDD);
        assert_eq!(inst.art_epoch(), 7);
        assert_eq!(inst.anim_phase(), 0x1234);
    }

    #[test]
    fn transport_v2_matches_v1_batching_and_hides_concealed_lumen() {
        // 2x2 viewport:
        // (0,0) Air(0,0)          (1,0) Moss(1,0)
        // (0,1) HiddenLumen(4,0)  (1,1) NaturalLumen(4,1)
        let pkt = make_edl1(10, -5, 2, 2, &[(0, 0), (1, 0), (4, 0), (4, 1)]);

        // Verify v1 still works unchanged.
        let mut edf = vec![0u8; 4096];
        let v1_len = unsafe { eidolith_frame_v1(pkt.as_ptr(), pkt.len(), edf.as_mut_ptr(), edf.len()) };
        assert!(v1_len > 0);
        let v1_draws = u16::from_le_bytes([edf[18], edf[19]]) as usize;
        assert_eq!(v1_draws, 3);

        let inp = EidolithFrameTransportInputV2 {
            abi_version: EIDOLITH_ENGINE_V2_ABI_VERSION,
            struct_size: size_of::<EidolithFrameTransportInputV2>() as u32,
            surface_generation: 42,
            snapshot_revision: 9,
            lease: EidolithBufferLeaseV2 {
                opaque_handle: 0xDEAD_BEEF,
                surface_generation: 42,
                slot_index: 1,
                art_epoch: 3,
            },
            packet: pkt.as_ptr(),
            packet_len: pkt.len(),
            default_tint_rgba: 0xFFFF_FFFF,
            default_anim_phase: 11,
            ambient_light: 128,
            reserved: 0,
        };
        let mut instances = [EidolithGpuTileInstanceV2::default(); 4];
        let mut summary = EidolithFrameTransportOutputV2 {
            abi_version: EIDOLITH_ENGINE_V2_ABI_VERSION,
            struct_size: size_of::<EidolithFrameTransportOutputV2>() as u32,
            ..Default::default()
        };

        let rc = unsafe {
            eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), instances.len(), &mut summary)
        };
        assert_eq!(rc, EIDOLITH_V2_OK);
        assert_eq!(summary.instance_count, 3);
        assert_eq!(summary.emissive_count, 1);
        assert_eq!(summary.staging_slot, 1);
        assert_eq!(summary.art_epoch, 3);
        assert_eq!(summary.batch_offsets, [0, 1, 1, 2, 2, 3, 3]);

        // Moss at (1,0)
        assert_eq!(instances[0].atlas_index(), Material::Moss as u16);
        assert_eq!(instances[0].tile_x(), 1);
        assert_eq!(instances[0].tile_y(), 0);
        assert_eq!(instances[0].flags() & EIDOLITH_TILE_FLAG_EMISSIVE, 0);

        // Hidden Lumen at (0,1) MUST resolve to Stone (not emissive, exposed below Air)
        assert_eq!(instances[1].atlas_index(), Material::Stone as u16);
        assert_eq!(instances[1].light_level(), 128);
        assert_eq!(instances[1].flags(), EIDOLITH_TILE_FLAG_EXPOSED);

        // Natural Lumen at (1,1) MUST be emissive with full light
        assert_eq!(instances[2].atlas_index(), Material::NaturalLumen as u16);
        assert_eq!(instances[2].light_level(), 255);
        assert_eq!(instances[2].flags(), EIDOLITH_TILE_FLAG_EMISSIVE);
    }

    #[test]
    fn rejects_stale_generation_bad_slot_and_bad_version() {
        let pkt = make_edl1(0, 0, 1, 1, &[(1, 0)]);
        let mut instances = [EidolithGpuTileInstanceV2::default(); 1];
        let mut summary = EidolithFrameTransportOutputV2 {
            abi_version: EIDOLITH_ENGINE_V2_ABI_VERSION,
            struct_size: size_of::<EidolithFrameTransportOutputV2>() as u32,
            ..Default::default()
        };
        let mut inp = EidolithFrameTransportInputV2 {
            abi_version: EIDOLITH_ENGINE_V2_ABI_VERSION,
            struct_size: size_of::<EidolithFrameTransportInputV2>() as u32,
            surface_generation: 5,
            snapshot_revision: 1,
            lease: EidolithBufferLeaseV2 {
                opaque_handle: 1,
                surface_generation: 4, // stale!
                slot_index: 0,
                art_epoch: 1,
            },
            packet: pkt.as_ptr(),
            packet_len: pkt.len(),
            default_tint_rgba: 0xFFFF_FFFF,
            default_anim_phase: 0,
            ambient_light: 100,
            reserved: 0,
        };
        assert_eq!(
            unsafe {
                eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary)
            },
            EIDOLITH_V2_STALE_GENERATION
        );

        inp.lease.surface_generation = 5;
        inp.lease.slot_index = EIDOLITH_LUMEN_STAGING_SLOTS; // out of range (2 slots: 0,1)
        assert_eq!(
            unsafe {
                eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary)
            },
            EIDOLITH_V2_BAD_SLOT
        );

        inp.lease.slot_index = 0;
        inp.abi_version = 99;
        assert_eq!(
            unsafe {
                eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary)
            },
            EIDOLITH_V2_BAD_VERSION
        );

        inp.abi_version = EIDOLITH_ENGINE_V2_ABI_VERSION;
        inp.struct_size = 12;
        assert_eq!(
            unsafe {
                eidolith_transport_frame_v2(&inp, instances.as_mut_ptr(), 1, &mut summary)
            },
            EIDOLITH_V2_BAD_SIZE
        );
    }
}
