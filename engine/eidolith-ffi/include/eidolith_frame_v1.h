/* SPDX-License-Identifier: Apache-2.0 */
#ifndef EIDOLITH_FRAME_V1_H
#define EIDOLITH_FRAME_V1_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Maximum caller-visible sizes for a single 128x128 frame. */
enum {
    EIDOLITH_FRAME_V1_MAX_INPUT = 32784,
    EIDOLITH_FRAME_V1_HEADER_SIZE = 34,
    EIDOLITH_FRAME_V1_MAX_OUTPUT = 49186,
    EIDOLITH_FRAME_V1_BAD_BUFFER = -1,
    EIDOLITH_FRAME_V1_BAD_PACKET = -2,
    EIDOLITH_FRAME_V1_OUTPUT_TOO_SMALL = -3,
    EIDOLITH_FRAME_V1_INTERNAL = -4
};

/*
 * One CPU preparation call. Input is EDL1:
 *  0..4   ASCII EDL1
 *  4..6   width (u16 LE, 1..128)
 *  6..8   height (u16 LE, 1..128)
 *  8..12  left (i32 LE)
 * 12..16  top (i32 LE)
 * 16..end interleaved (tile id, ore appearance), 2 bytes/cell, row major
 * No padding/trailing bytes, and the exclusive right/bottom edges must fit i32.
 * Input tile IDs: Air=0, Moss=1, Earth=2, Stone=3, Lumen=4, Bedrock=5.
 * Ore: hidden=0, natural=1, installed=2. Only Lumen may use 1 or 2.
 *
 * Success returns the number of bytes written. Output is EDF1:
 *  0..4   ASCII EDF1
 *  4..16  width, height, left, top in the same layout as EDL1
 * 16..18  number of dense material bytes (u16 LE, width * height)
 * 18..20  number of draw indices (u16 LE, <= dense bytes)
 * 20..34  seven batch offsets (u16 LE, first 0 and last draw count)
 * 34..+   row-major material IDs, 1 byte/cell; follows: u16 LE local draw
 *         indices packed in batch order, row-major within each batch.
 * IDs: Air=0, Moss=1, Earth=2, Stone=3, Bedrock=4, Natural Lumen=5,
 * Installed Lumen=6. Non-air IDs 1..6 correspond to batches 0..5 with
 * offsets [b]..[b+1]; indices address dense cells. Hidden Lumen is Stone.
 * Decode bytewise (indices need not be aligned). Output is independent of
 * the CPU endianness. Unknown versions have no implicit fallback.
 *
 * Input must point to a live readable region initialized for packet_len
 * bytes; out must point to a live writable region for out_cap bytes.
 * They may be unaligned, must be non-null and disjoint, and must remain
 * immutable input/exclusive output during the call. Do not pass dangling
 * pointers, lie about lengths, or race another reader/writer; address checks
 * cannot establish the validity of foreign allocations. The caller owns both
 * buffers, and out may be uninitialized. No caller pointer is retained.
 *
 * Negative results write no output. On success only the returned prefix
 * is written. Independent C threads may call in parallel with disjoint
 * buffers. Each uses bounded private staging released at thread exit.
 * Use EIDOLITH_FRAME_V1_MAX_OUTPUT for a reusable output buffer.
 */
int32_t eidolith_frame_v1(const uint8_t *packet, size_t packet_len,
                         uint8_t *out, size_t out_cap);

#ifdef __cplusplus
}
#endif
#endif
