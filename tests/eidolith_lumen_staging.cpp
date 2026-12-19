// SPDX-License-Identifier: Apache-2.0
#include "eidolith_lumen_staging.hpp"

#include <cassert>
#include <type_traits>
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
    assert(leaseA.admission_token != 0);
    assert(ring.isActivePending(leaseA));
    assert(ring.pendingCount() == 1);

    // 2. Backpressure: never overwrites pending slot; coalesces superseded snapshots.
    BufferLease leaseB{};
    assert(ring.tryAcquire(101, 0xB001, 3, leaseB) == AcquireResult::BackpressureSkip);
    assert(ring.tryAcquire(102, 0xB002, 3, leaseB) == AcquireResult::BackpressureSkip);
    assert(ring.skippedUploadCount() == 2);
    assert(ring.coalescedSnapshotCount() == 1);
    assert(ring.hasPendingCoalescedSnapshot());
    assert(ring.pendingCoalescedRevision() == 102);

    // 3. Graphics-submit fence ALONE does NOT recycle the slot.
    assert(ring.markGpuFenceSignaled(leaseA));
    assert(ring.slot(0).state == SlotState::Pending);
    assert(ring.pendingCount() == 1);
    assert(ring.tryAcquire(103, 0xC001, 3, leaseB) == AcquireResult::BackpressureSkip);

    // 4. Presentation release completes dual-completion -> slot becomes Free.
    assert(ring.markPresentationReleased(leaseA));
    assert(ring.slot(0).state == SlotState::Free);
    assert(ring.pendingCount() == 0);
    assert(!ring.isActivePending(leaseA));

    // 5. Same-generation A -> B reuse regression (Ashlan & MSVC review blocker):
    //    (a) Different handle & epoch, replaying late duplicate fence A and release A.
    BufferLease leaseReusedDiff{};
    assert(ring.tryAcquire(101, 22, 4, leaseReusedDiff) == AcquireResult::Acquired);
    assert(leaseReusedDiff.slot_index == leaseA.slot_index);
    assert(leaseReusedDiff.surface_generation == leaseA.surface_generation);
    assert(leaseReusedDiff.admission_token != leaseA.admission_token);
    assert(!ring.markGpuFenceSignaled(leaseA));
    assert(!ring.markPresentationReleased(leaseA));
    assert(ring.pendingCount() == 1);
    assert(ring.slot(0).state == SlotState::Pending);
    // Complete B in presentation-then-fence order.
    assert(ring.markPresentationReleased(leaseReusedDiff));
    assert(ring.slot(0).state == SlotState::Pending);
    assert(ring.pendingCount() == 1);
    assert(ring.markGpuFenceSignaled(leaseReusedDiff));
    assert(ring.slot(0).state == SlotState::Free);
    assert(ring.pendingCount() == 0);

    //    (b) Identical reused snapshot revision, handle, AND epoch; replay stale B callbacks.
    BufferLease leaseReusedSame{};
    assert(ring.tryAcquire(101, 22, 4, leaseReusedSame) == AcquireResult::Acquired);
    assert(leaseReusedSame.admission_token != leaseReusedDiff.admission_token);
    assert(!ring.markGpuFenceSignaled(leaseReusedDiff));
    assert(!ring.markPresentationReleased(leaseReusedDiff));
    assert(ring.pendingCount() == 1);
    // Complete in fence-then-release order.
    assert(ring.markGpuFenceSignaled(leaseReusedSame));
    assert(ring.slot(0).state == SlotState::Pending);
    assert(ring.markPresentationReleased(leaseReusedSame));
    assert(ring.slot(0).state == SlotState::Free);

    //    (c) Zero admission token is always rejected.
    BufferLease zeroTok{0xDEAD, 1, 0, 0, 1};
    assert(!ring.markGpuFenceSignaled(zeroTok));
    assert(!ring.markPresentationReleased(zeroTok));

    // 6. Surface loss / ambiguous timeout invalidates generation & quarantines in-flight slots.
    BufferLease leaseD{};
    assert(ring.tryAcquire(105, 0xE001, 3, leaseD) == AcquireResult::Acquired);
    ring.invalidateGeneration(InvalidationReason::SurfaceLost);
    assert(ring.currentGeneration() == 2);
    assert(ring.needsCanvasFallback());
    assert(ring.slot(0).state == SlotState::Quarantined);
    assert(ring.quarantinedCount() == 1);
    // Stale callbacks after generation change are rejected.
    assert(!ring.markGpuFenceSignaled(leaseD));
    assert(!ring.markPresentationReleased(leaseD));

    // Quarantine clearing requires exact (slot_index, surface_generation, admission_token) witness.
    assert(!ring.releaseQuarantinedSlot(QuarantineWitness{1, leaseD.surface_generation, leaseD.admission_token}));
    assert(!ring.releaseQuarantinedSlot(QuarantineWitness{0, leaseD.surface_generation + 1, leaseD.admission_token}));
    assert(!ring.releaseQuarantinedSlot(QuarantineWitness{0, leaseD.surface_generation, leaseD.admission_token + 99}));
    assert(!ring.releaseQuarantinedSlot(QuarantineWitness{0, leaseD.surface_generation, 0}));
    assert(ring.quarantinedCount() == 1);
    assert(ring.releaseQuarantinedSlot(QuarantineWitness::fromLease(leaseD)));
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
    assert(l0.admission_token != l1.admission_token);
    dual.invalidateGeneration(InvalidationReason::AmbiguousTimeout);
    BufferLease l2{};
    assert(dual.tryAcquire(3, 30, 1, l2) == AcquireResult::NoHealthySlots);
    assert(dual.needsCanvasFallback());

    static_assert(!std::is_copy_constructible_v<StagingRing>);
    static_assert(!std::is_move_constructible_v<StagingRing>);
    static_assert(!std::is_copy_assignable_v<StagingRing>);
    static_assert(!std::is_move_assignable_v<StagingRing>);
    StagingRing first, second;
    BufferLease left{}, right{};
    assert(first.tryAcquire(1, 10, 1, left) == AcquireResult::Acquired);
    assert(second.tryAcquire(1, 10, 1, right) == AcquireResult::Acquired);
    assert(left.session_id != 0 && right.session_id != 0 && left.session_id != right.session_id);
    assert(left.slot_index == right.slot_index && left.surface_generation == right.surface_generation);
    assert(left.admission_token == right.admission_token);
    assert(!second.isActivePending(left));
    assert(!second.markGpuFenceSignaled(left));
    assert(!second.markPresentationReleased(left));
    assert(!first.markPresentationReleased(right));
    assert(second.markGpuFenceSignaled(right));
    assert(second.pendingCount() == 1);
    assert(second.markPresentationReleased(right));
    assert(second.pendingCount() == 0);
    assert(second.tryAcquire(2, 10, 1, right) == AcquireResult::Acquired);
    first.invalidateGeneration(InvalidationReason::SurfaceLost);
    second.invalidateGeneration(InvalidationReason::SurfaceLost);
    auto crossed = QuarantineWitness::fromLease(right);
    crossed.session_id = left.session_id; // All other witness fields match the quarantined admission.
    assert(!second.releaseQuarantinedSlot(crossed));
    assert(second.quarantinedCount() == 1);
    assert(second.releaseQuarantinedSlot(QuarantineWitness::fromLease(right)));
    assert(first.releaseQuarantinedSlot(QuarantineWitness::fromLease(left)));
    std::puts("EIDOLITH_LUMEN_STAGING_PASS");
    return 0;
}
