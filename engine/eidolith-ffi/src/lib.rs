//! Versioned C ABI for the renderer frame, not world or save state.
#![deny(unsafe_op_in_unsafe_fn)]

pub mod engine_v2;
pub mod runtime_v2;
mod continental_archive;
mod forge;

use eidolith::frame::{Frame, FrameBuilder, FrameError, Material, MAX_CELLS, PACKET_HEADER_LEN};
use std::cell::RefCell;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::{ptr, slice};

const BAD_BUFFER: i32 = -1;
const BAD_PACKET: i32 = -2;
const OUTPUT_TOO_SMALL: i32 = -3;
const INTERNAL: i32 = -4;
const EDF_HEADER: usize = 34;
const MAX_EDL: usize = PACKET_HEADER_LEN + 2 * MAX_CELLS;
const MAX_EDF: usize = EDF_HEADER + 3 * MAX_CELLS;

#[derive(Default)]
struct Scratch {
    builder: FrameBuilder,
    wire: Vec<u8>,
}

thread_local! {
    static SCRATCH: RefCell<Scratch> = RefCell::new(Scratch::default());
}

/// Prepare one EDL1 frame and return the number of EDF1 bytes written, or a
/// negative status. See `include/eidolith_frame_v1.h` for the wire contract.
///
/// # Safety
/// Input and output must be valid regions within live C objects for their full
/// declared lengths. Keep input readable and immutable and give this call
/// exclusive access to writable output. Regions must not overlap. The caller
/// may leave output uninitialized. The call does not retain either pointer.
/// Runtime null/address checks are not a substitute for the validity and
/// aliasing guarantees that only the C caller can supply.
#[no_mangle]
pub unsafe extern "C" fn eidolith_frame_v1(
    packet: *const u8,
    packet_len: usize,
    output: *mut u8,
    output_cap: usize,
) -> i32 {
    if packet.is_null()
        || output.is_null()
        || packet_len > isize::MAX as usize
        || output_cap > isize::MAX as usize
    {
        return BAD_BUFFER;
    }
    let src = packet as usize;
    let dst = output as usize;
    let (Some(src_end), Some(dst_end)) = (src.checked_add(packet_len), dst.checked_add(output_cap))
    else {
        return BAD_BUFFER;
    };
    if output_cap != 0 && packet_len != 0 && src < dst_end && dst < src_end {
        return BAD_BUFFER;
    }
    if !(PACKET_HEADER_LEN..=MAX_EDL).contains(&packet_len) {
        return BAD_PACKET;
    }
    if output_cap < EDF_HEADER {
        return OUTPUT_TOO_SMALL;
    }

    // SAFETY: the foreign caller guarantees the region is live and immutable.
    // Null, addressing, overlap and length were independently checked above.
    let input = unsafe { slice::from_raw_parts(packet, packet_len) };
    let result = catch_unwind(AssertUnwindSafe(|| {
        SCRATCH
            .try_with(|slot| {
                let mut held = slot.try_borrow_mut().map_err(|_| INTERNAL)?;
                let scratch = &mut *held;
                let frame = scratch.builder.prepare_packet(input).map_err(|err| {
                    if err == FrameError::Allocation {
                        INTERNAL
                    } else {
                        BAD_PACKET
                    }
                })?;
                serialize(frame, &mut scratch.wire, output_cap)?;
                let written = scratch.wire.len();
                // SAFETY: these are ordinary byte objects; the caller supplies
                // exclusive writable output, including when it is uninitialized.
                // `serialize` bounds written by both the ABI limit and output_cap.
                // The Rust-owned staging allocation cannot alias a valid caller buffer.
                unsafe { ptr::copy_nonoverlapping(scratch.wire.as_ptr(), output, written) };
                Ok(written as i32)
            })
            .map_err(|_| INTERNAL)?
    }));
    match result {
        Ok(Ok(written)) => written,
        Ok(Err(code)) => code,
        Err(payload) => {
            // Dropping an arbitrary panic payload may panic again. Nothing from
            // the failure path is allowed to unwind through the C ABI.
            std::mem::forget(payload);
            INTERNAL
        }
    }
}

fn serialize(frame: &Frame, wire: &mut Vec<u8>, out_cap: usize) -> Result<(), i32> {
    let count = frame.materials().len();
    let mut offsets = [0u16; 7];
    for (i, material) in Material::DRAW_ORDER.iter().copied().enumerate() {
        offsets[i + 1] = offsets[i]
            .checked_add(u16::try_from(frame.batch(material).len()).map_err(|_| INTERNAL)?)
            .ok_or(INTERNAL)?;
    }
    let draws = offsets[6];
    let written = EDF_HEADER + count + 2 * usize::from(draws);
    if written > MAX_EDF || usize::from(draws) > count {
        return Err(INTERNAL);
    }
    if written > out_cap {
        return Err(OUTPUT_TOO_SMALL);
    }
    wire.clear();
    if wire.capacity() < written {
        let target = written.max(wire.capacity().saturating_mul(2)).min(MAX_EDF);
        wire.try_reserve_exact(target).map_err(|_| INTERNAL)?;
    }

    let view = frame.viewport();
    wire.extend_from_slice(b"EDF1");
    wire.extend_from_slice(&view.width.to_le_bytes());
    wire.extend_from_slice(&view.height.to_le_bytes());
    wire.extend_from_slice(&view.left.to_le_bytes());
    wire.extend_from_slice(&view.top.to_le_bytes());
    wire.extend_from_slice(&u16::try_from(count).map_err(|_| INTERNAL)?.to_le_bytes());
    wire.extend_from_slice(&draws.to_le_bytes());
    for offset in offsets {
        wire.extend_from_slice(&offset.to_le_bytes());
    }
    wire.extend(frame.materials().iter().map(|material| *material as u8));
    // Size the entire index section once instead of growing the vector per draw.
    // Keep byte alignment and endian conversion explicit even for odd cell counts.
    let start = wire.len();
    if start != EDF_HEADER + count {
        return Err(INTERNAL);
    }
    wire.resize(written, 0);
    let mut remaining = &mut wire[start..];
    for material in Material::DRAW_ORDER {
        let batch = frame.batch(material);
        let (bytes, tail) = remaining.split_at_mut(2 * batch.len());
        for (dst, local) in bytes.chunks_exact_mut(2).zip(batch) {
            dst.copy_from_slice(&local.to_le_bytes());
        }
        remaining = tail;
    }
    if !remaining.is_empty() {
        return Err(INTERNAL);
    }
    Ok(())
}

#[cfg(test)]
mod river_ffi;
