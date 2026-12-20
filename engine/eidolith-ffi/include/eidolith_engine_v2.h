/* SPDX-License-Identifier: Apache-2.0 */
#ifndef EIDOLITH_ENGINE_V2_H
#define EIDOLITH_ENGINE_V2_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/*
 * EIDOLITH Engine C ABI v2 — Frame Transport Slice Only.
 *
 * Per Ashlan's Stage B design decisions and review on Vesperwake #125 / #128 / #129:
 *  - Lives alongside eidolith_frame_v1 inside the existing eidolith-ffi staticlib.
 *  - eidolith_frame_v1 (EDL1/EDF1) remains pinned and unchanged throughout v0.0.3.
 *  - Audio and save-integrity hooks are explicitly deferred to separate reviews.
 *  - Ownership: NEXUS owns Android lifecycle & surface generations; the native
 *    renderer owns AHardwareBuffer refs, Vulkan imports, and retirement; LUMEN
 *    consumes only the opaque generation- and admission-scoped EidolithBufferLeaseV2
 *    and never owns or frees the underlying buffer.
 *  - Active ownership validation: This stateless transport function validates
 *    consistency of caller-supplied fields (generation, admission_token, art_epoch,
 *    slot_index). Before calling transport or submitting GPU work, the native owner
 *    MUST validate that (surface_generation, admission_token, slot_index) matches an
 *    active Pending slot in StagingRing (eidolith_lumen_staging.hpp).
 *  - Dual-completion rule: A staging/buffer slot may be reused or destroyed ONLY
 *    after both exact GPU work completion AND presentation/consumer release are
 *    proven. A graphics-submit fence alone is not presentation-release evidence.
 *  - Staging depth: 2 preallocated slots; default 1 outstanding frame until reuse
 *    and retirement are proven on target hardware.
 */

enum {
    EIDOLITH_ENGINE_V2_ABI_VERSION = 2,
    EIDOLITH_LUMEN_STAGING_SLOTS = 2,
    EIDOLITH_LUMEN_DEFAULT_IN_FLIGHT = 1,
    EIDOLITH_V2_BATCH_COUNT = 6,
    EIDOLITH_V2_MAX_ART_EPOCH = 0xFFFFu,

    /* Explicit status codes (zero = success, negative = failure with no summary mutation). */
    EIDOLITH_V2_OK = 0,
    EIDOLITH_V2_BAD_POINTER = -1,
    EIDOLITH_V2_BAD_VERSION = -2,
    EIDOLITH_V2_BAD_SIZE = -3,
    EIDOLITH_V2_STALE_GENERATION = -4,
    EIDOLITH_V2_BAD_SLOT = -5,
    EIDOLITH_V2_BAD_PACKET = -6,
    EIDOLITH_V2_OUTPUT_TOO_SMALL = -7,
    EIDOLITH_V2_INTERNAL = -8,
    EIDOLITH_V2_EPOCH_MISMATCH = -9,
    EIDOLITH_V2_EPOCH_OVERFLOW = -10,
    EIDOLITH_V2_BAD_TOKEN = -11,

    /* Tile instance flags packed into word1 bits 24..31. */
    EIDOLITH_TILE_FLAG_EMISSIVE = 1u << 0,
    EIDOLITH_TILE_FLAG_EXPOSED = 1u << 1,
    EIDOLITH_TILE_FLAG_WET = 1u << 2,
    EIDOLITH_TILE_FLAG_WIND_SWAY = 1u << 3,
    /* Distinguishes installed Lumen from natural Lumen while sharing PrismaAtlas IDs 144..191. */
    EIDOLITH_TILE_FLAG_INSTALLED_LUMEN = 1u << 4
};

/*
 * Opaque generation- and admission-scoped buffer lease passed from NEXUS/native
 * renderer to LUMEN. Matches eidolith::lumen::BufferLease byte-for-byte (32 bytes).
 * LUMEN MUST NOT retain, clone, or free `opaque_handle`.
 */
typedef struct EidolithBufferLeaseV2 {
    uint64_t opaque_handle;
    uint64_t surface_generation;
    uint64_t admission_token; /* Unique non-zero monotonic per-admission token. */
    uint32_t slot_index;      /* Must be < EIDOLITH_LUMEN_STAGING_SLOTS (0 or 1). */
    uint32_t art_epoch;       /* Full atlas/art epoch; bounded to <= 0xFFFF for word3 parity. */
} EidolithBufferLeaseV2;

/*
 * Shared 16-byte GPU tile instance using four explicit 32-bit words.
 * Avoids assuming GLSL 8-bit or 16-bit storage buffer extensions.
 *
 * Pack/unpack layout (little-endian logical fields):
 *   word0: bits  0..15 = tile_x (int16_t, two's complement, viewport-local)
 *          bits 16..31 = tile_y (int16_t, two's complement, viewport-local)
 *   word1: bits  0..15 = atlas_index (uint16_t, canonical PrismaAtlas.terrainId 0..239)
 *          bits 16..23 = light_level (uint8_t, 0..255)
 *          bits 24..31 = flags (uint8_t, EIDOLITH_TILE_FLAG_*)
 *   word2: bits  0..31 = tint_rgba (R | (G << 8) | (B << 16) | (A << 24))
 *   word3: bits  0..15 = art_epoch (uint16_t, exact validated epoch <= 0xFFFF)
 *          bits 16..31 = anim_phase (uint16_t)
 */
typedef struct EidolithGpuTileInstanceV2 {
    uint32_t word0;
    uint32_t word1;
    uint32_t word2;
    uint32_t word3;
} EidolithGpuTileInstanceV2;

static inline EidolithGpuTileInstanceV2 eidolith_pack_tile_instance_v2(
    int16_t tile_x,
    int16_t tile_y,
    uint16_t atlas_index,
    uint8_t light_level,
    uint8_t flags,
    uint32_t tint_rgba,
    uint16_t art_epoch,
    uint16_t anim_phase
) {
    EidolithGpuTileInstanceV2 inst;
    inst.word0 = ((uint32_t)(uint16_t)tile_x) | (((uint32_t)(uint16_t)tile_y) << 16);
    inst.word1 = ((uint32_t)atlas_index)
               | (((uint32_t)light_level) << 16)
               | (((uint32_t)flags) << 24);
    inst.word2 = tint_rgba;
    inst.word3 = ((uint32_t)art_epoch) | (((uint32_t)anim_phase) << 16);
    return inst;
}

static inline int16_t eidolith_unpack_tile_x_v2(EidolithGpuTileInstanceV2 inst) {
    return (int16_t)(uint16_t)(inst.word0 & 0xFFFFu);
}

static inline int16_t eidolith_unpack_tile_y_v2(EidolithGpuTileInstanceV2 inst) {
    return (int16_t)(uint16_t)((inst.word0 >> 16) & 0xFFFFu);
}

static inline uint16_t eidolith_unpack_atlas_index_v2(EidolithGpuTileInstanceV2 inst) {
    return (uint16_t)(inst.word1 & 0xFFFFu);
}

static inline uint8_t eidolith_unpack_light_level_v2(EidolithGpuTileInstanceV2 inst) {
    return (uint8_t)((inst.word1 >> 16) & 0xFFu);
}

static inline uint8_t eidolith_unpack_flags_v2(EidolithGpuTileInstanceV2 inst) {
    return (uint8_t)((inst.word1 >> 24) & 0xFFu);
}

static inline uint32_t eidolith_unpack_tint_rgba_v2(EidolithGpuTileInstanceV2 inst) {
    return inst.word2;
}

static inline uint16_t eidolith_unpack_art_epoch_v2(EidolithGpuTileInstanceV2 inst) {
    return (uint16_t)(inst.word3 & 0xFFFFu);
}

static inline uint16_t eidolith_unpack_anim_phase_v2(EidolithGpuTileInstanceV2 inst) {
    return (uint16_t)((inst.word3 >> 16) & 0xFFFFu);
}

/*
 * Versioned, sized frame-transport input.
 * Caller owns `packet` bytes (EDL1 format) and keeps them immutable during the call.
 */
typedef struct EidolithFrameTransportInputV2 {
    uint32_t abi_version;         /* Must equal EIDOLITH_ENGINE_V2_ABI_VERSION (2). */
    uint32_t struct_size;         /* Must equal sizeof(EidolithFrameTransportInputV2). */
    uint64_t surface_generation;  /* Must match lease.surface_generation. */
    uint64_t admission_token;     /* Non-zero; must match lease.admission_token. */
    uint64_t snapshot_revision;   /* Monotonic snapshot ID for coalescing/stale detection. */
    EidolithBufferLeaseV2 lease;
    const uint8_t *packet;        /* Non-null EDL1 packet bytes. */
    size_t packet_len;
    uint32_t art_epoch;           /* Full epoch; must equal lease.art_epoch and be <= 0xFFFF. */
    uint32_t default_tint_rgba;   /* Baseline tint (typically 0xFFFFFFFF). */
    uint16_t default_anim_phase;  /* Frame-scoped deterministic animation phase. */
    uint8_t ambient_light;        /* Baseline ambient light 0..255. */
    uint8_t reserved;             /* Must be 0. */
    uint32_t reserved2;           /* Must be 0 (explicit alignment padding). */
} EidolithFrameTransportInputV2;

/*
 * Versioned, sized frame-transport summary written on EIDOLITH_V2_OK.
 */
typedef struct EidolithFrameTransportOutputV2 {
    uint32_t abi_version;          /* Caller sets 2; callee verifies & preserves. */
    uint32_t struct_size;          /* Caller sets sizeof(EidolithFrameTransportOutputV2). */
    uint64_t surface_generation;
    uint64_t admission_token;
    uint64_t snapshot_revision;
    uint32_t staging_slot;
    uint32_t art_epoch;
    uint32_t instance_count;       /* Total instances written to instances_out. */
    uint32_t emissive_count;       /* Count of Natural/Installed Lumen instances. */
    uint32_t batch_offsets[EIDOLITH_V2_BATCH_COUNT + 1]; /* [0] == 0, [6] == instance_count. */
    int32_t viewport_left;
    int32_t viewport_top;
    uint16_t viewport_width;
    uint16_t viewport_height;
} EidolithFrameTransportOutputV2;

/*
 * One coarse CPU frame-transport call.
 * Converts a validated EDL1 packet into packed 16-byte GPU tile instances in
 * eidolith::frame::Material::DRAW_ORDER (Air omitted; hidden Lumen -> Stone).
 *
 * `atlas_index` resolves the canonical PrismaAtlas.terrainId (0..239) using the
 * resolved neighbor mask (with Moss/Earth connectivity; viewport edges connect)
 * and world-coordinate variant hash matching PrismaAtlas.kt.
 * Natural Lumen and Installed Lumen share terrain IDs 144..191 and are kept
 * distinct via EIDOLITH_TILE_FLAG_INSTALLED_LUMEN.
 *
 * Thread safety: Independent threads may call concurrently with disjoint buffers.
 * No caller pointer is retained after return. Never unwinds across the C ABI.
 */
int32_t eidolith_transport_frame_v2(
    const EidolithFrameTransportInputV2 *input,
    EidolithGpuTileInstanceV2 *instances_out,
    size_t instances_cap,
    EidolithFrameTransportOutputV2 *summary_out
);

#ifdef __cplusplus
}
#endif
#endif
