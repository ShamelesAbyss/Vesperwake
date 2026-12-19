// SPDX-License-Identifier: Apache-2.0
#include "eidolith_lumen_staging.hpp"

#include <cassert>
#include <cstdio>

using namespace eidolith::lumen;

int main() {
    // 1. Default depth is 2 preallocated slots, 1 outstanding frame.
    StagingRing ring;
    assert(ring.maxInFlight() == 1);
    assert(ring.currentGeneration() == 1);
    assert(!ring.needsCanvasFallback());

    BufferLease leaseA{};
    assert(ring.tryAcquire(100, 0xA001, 3, leaseA) == AcquireResult::Acquired);
    assert(leaseA.slot_index == 0);
    assert(leaseA.surface_generation == 1);
    assert(ring.pendingCount() == 1);

    // 2. Backpressure: never overwrites pending slot; coalesces superseded snapshots.
    BufferLease leaseB{};
    assert(ring.tryAcquire(101, 0xB001, 3, leaseB) == AcquireResult::BackpressureSkip);
    assert(ring.tryAcquire(102, 0xB002, 3, leaseB) == AcquireResult::BackpressureSkip);
    assert(ring.skippedUploadCount() == 2);
    assert(ring.coalescedSnapshotCount() == 1);
    assert(ring.hasPendingCoalescedSnapshot());
    assert(ring.pendingCoalescedRevision() == 102);

    // 3. Graphics-submit fence ALONE does NOT recycle the slot!
    assert(ring.markGpuFenceSignaled(leaseA));
    assert(ring.slot(0).state == SlotState::Pending);
    assert(ring.pendingCount() == 1);
    assert(ring.tryAcquire(103, 0xC001, 3, leaseB) == AcquireResult::BackpressureSkip);

    // 4. Presentation release completes dual-completion -> slot becomes Free.
    assert(ring.markPresentationReleased(leaseA));
    assert(ring.slot(0).state == SlotState::Free);
    assert(ring.pendingCount() == 0);

    // 5. Presentation release BEFORE GPU fence also waits for GPU fence.
    BufferLease leaseC{};
    assert(ring.tryAcquire(104, 0xD001, 3, leaseC) == AcquireResult::Acquired);
    assert(ring.markPresentationReleased(leaseC));
    assert(ring.slot(0).state == SlotState::Pending);
    assert(ring.markGpuFenceSignaled(leaseC));
    assert(ring.slot(0).state == SlotState::Free);

    // 6. Surface loss / ambiguous timeout invalidates generation & quarantines in-flight slots.
    BufferLease leaseD{};
    assert(ring.tryAcquire(105, 0xE001, 3, leaseD) == AcquireResult::Acquired);
    ring.invalidateGeneration(InvalidationReason::SurfaceLost);
    assert(ring.currentGeneration() == 2);
    assert(ring.needsCanvasFallback());
    assert(ring.slot(0).state == SlotState::Quarantined);
    assert(ring.quarantinedCount() == 1);
    // Stale lease completions are rejected.
    assert(!ring.markGpuFenceSignaled(leaseD));
    assert(!ring.markPresentationReleased(leaseD));

    // Quarantined slot is never recycled until explicit external release.
    assert(ring.releaseQuarantinedSlot(0));
    assert(ring.quarantinedCount() == 0);
    assert(!ring.needsCanvasFallback());

    // 7. Exact 4x32-bit byte fixture parity with Rust engine_v2.rs.
    const GpuTileInstance inst = GpuTileInstance::pack(
        static_cast<std::int16_t>(-3),
        static_cast<std::int16_t>(12),
        static_cast<std::uint16_t>(5),
        static_cast<std::uint8_t>(255),
        static_cast<std::uint8_t>(0x03),
        0xAABBCCDDu,
        static_cast<std::uint16_t>(7),
        static_cast<std::uint16_t>(0x1234));
    assert(inst.word0 == 0x000CFFFDu);
    assert(inst.word1 == 0x03FF0005u);
    assert(inst.word2 == 0xAABBCCDDu);
    assert(inst.word3 == 0x12340007u);
    assert(inst.tile_x() == -3);
    assert(inst.tile_y() == 12);
    assert(inst.atlas_index() == 5);
    assert(inst.light_level() == 255);
    assert(inst.flags() == 0x03);
    assert(inst.tint_rgba() == 0xAABBCCDDu);
    assert(inst.art_epoch() == 7);
    assert(inst.anim_phase() == 0x1234);

    // 8. When both slots are quarantined, acquire reports NoHealthySlots (Canvas recovery).
    StagingRing dual(2);
    BufferLease l0{}, l1{};
    assert(dual.tryAcquire(1, 10, 1, l0) == AcquireResult::Acquired);
    assert(dual.tryAcquire(2, 20, 1, l1) == AcquireResult::Acquired);
    dual.invalidateGeneration(InvalidationReason::AmbiguousTimeout);
    BufferLease l2{};
    assert(dual.tryAcquire(3, 30, 1, l2) == AcquireResult::NoHealthySlots);
    assert(dual.needsCanvasFallback());

    std::puts("EIDOLITH_LUMEN_STAGING_PASS");
    return 0;
}
