// SPDX-License-Identifier: Apache-2.0
#include "eidolith_frame_v1.h"
#include "eidolith_engine_v2.h"

#include <cassert>
#include <cstddef>
#include <cstdint>
#include <cstdio>

static_assert(EIDOLITH_ENGINE_V2_ABI_VERSION == 2, "ABI version must be 2");
static_assert(EIDOLITH_LUMEN_STAGING_SLOTS == 2, "Ashlan approved 2 staging slots");
static_assert(EIDOLITH_LUMEN_DEFAULT_IN_FLIGHT == 1, "Default 1 outstanding frame");
static_assert(EIDOLITH_V2_MAX_ART_EPOCH == 0xFFFFu, "Bounded art epoch matching word3");
static_assert(EIDOLITH_TILE_FLAG_INSTALLED_LUMEN == (1u << 4), "Installed lumen flag");

static_assert(sizeof(EidolithGpuTileInstanceV2) == 16, "GPU tile instance must be 16 bytes");
static_assert(offsetof(EidolithGpuTileInstanceV2, word0) == 0, "word0 offset");
static_assert(offsetof(EidolithGpuTileInstanceV2, word1) == 4, "word1 offset");
static_assert(offsetof(EidolithGpuTileInstanceV2, word2) == 8, "word2 offset");
static_assert(offsetof(EidolithGpuTileInstanceV2, word3) == 12, "word3 offset");

static_assert(offsetof(EidolithBufferLeaseV2, opaque_handle) == 0, "lease.opaque_handle");
static_assert(offsetof(EidolithBufferLeaseV2, surface_generation) == 8, "lease.surface_generation");
static_assert(offsetof(EidolithBufferLeaseV2, admission_token) == 16, "lease.admission_token");
static_assert(offsetof(EidolithBufferLeaseV2, slot_index) == 24, "lease.slot_index");
static_assert(offsetof(EidolithBufferLeaseV2, art_epoch) == 28, "lease.art_epoch");
static_assert(sizeof(EidolithBufferLeaseV2) == 32, "lease size");

static_assert(offsetof(EidolithFrameTransportInputV2, abi_version) == 0, "in.abi_version");
static_assert(offsetof(EidolithFrameTransportInputV2, struct_size) == 4, "in.struct_size");
static_assert(offsetof(EidolithFrameTransportInputV2, surface_generation) == 8, "in.surface_generation");
static_assert(offsetof(EidolithFrameTransportInputV2, admission_token) == 16, "in.admission_token");
static_assert(offsetof(EidolithFrameTransportInputV2, snapshot_revision) == 24, "in.snapshot_revision");
static_assert(offsetof(EidolithFrameTransportInputV2, lease) == 32, "in.lease");
static_assert(offsetof(EidolithFrameTransportInputV2, art_epoch) == 80, "in.art_epoch");
static_assert(sizeof(EidolithFrameTransportInputV2) == 96, "input size");

static_assert(offsetof(EidolithFrameTransportOutputV2, abi_version) == 0, "out.abi_version");
static_assert(offsetof(EidolithFrameTransportOutputV2, struct_size) == 4, "out.struct_size");
static_assert(offsetof(EidolithFrameTransportOutputV2, admission_token) == 16, "out.admission_token");
static_assert(offsetof(EidolithFrameTransportOutputV2, batch_offsets) == 48, "out.batch_offsets");
static_assert(sizeof(EidolithFrameTransportOutputV2) == 88, "output size");

int main() {
    // Must match the exact Rust byte fixture in engine_v2.rs::tests.
    const EidolithGpuTileInstanceV2 inst = eidolith_pack_tile_instance_v2(
        static_cast<int16_t>(-3),
        static_cast<int16_t>(12),
        static_cast<uint16_t>(5),
        static_cast<uint8_t>(255),
        static_cast<uint8_t>(EIDOLITH_TILE_FLAG_EMISSIVE | EIDOLITH_TILE_FLAG_EXPOSED),
        0xAABBCCDDu,
        static_cast<uint16_t>(7),
        static_cast<uint16_t>(0x1234)
    );

    assert(inst.word0 == 0x000CFFFDu);
    assert(inst.word1 == 0x03FF0005u);
    assert(inst.word2 == 0xAABBCCDDu);
    assert(inst.word3 == 0x12340007u);

    assert(eidolith_unpack_tile_x_v2(inst) == -3);
    assert(eidolith_unpack_tile_y_v2(inst) == 12);
    assert(eidolith_unpack_atlas_index_v2(inst) == 5);
    assert(eidolith_unpack_light_level_v2(inst) == 255);
    assert(eidolith_unpack_flags_v2(inst) == (EIDOLITH_TILE_FLAG_EMISSIVE | EIDOLITH_TILE_FLAG_EXPOSED));
    assert(eidolith_unpack_tint_rgba_v2(inst) == 0xAABBCCDDu);
    assert(eidolith_unpack_art_epoch_v2(inst) == 7);
    assert(eidolith_unpack_anim_phase_v2(inst) == 0x1234);

    // Ensure v1 constants remain visible and intact alongside v2.
    static_assert(EIDOLITH_FRAME_V1_HEADER_SIZE == 34, "v1 header intact");
    std::puts("EIDOLITH_ENGINE_V2_LAYOUT_PASS");
    return 0;
}
