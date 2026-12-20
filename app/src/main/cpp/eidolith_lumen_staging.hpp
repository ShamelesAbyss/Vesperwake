// SPDX-License-Identifier: Apache-2.0
#pragma once

// Off-by-default header-only LUMEN staging & generation-scoped lease state machine.
//
// Enforces Ashlan's Stage B design decisions (Vesperwake PR #125):
//  - Two preallocated staging slots (kStagingSlotCount = 2).
//  - Default max in-flight frames = 1 until reuse/retirement is proven on hardware.
//  - Dual-completion retirement: a slot returns Pending -> Free ONLY when BOTH
//    exact GPU work completion AND presentation/consumer release are proven.
//    A graphics-submit fence alone NEVER recycles a slot.
//  - Surface loss or ambiguous timeout invalidates the surface generation,
//    quarantines all uncertain/in-flight slots (never recycled), and signals
//    Canvas recovery fallback.
//  - Backpressure never overwrites a pending slot; superseded render snapshots
//    coalesce or return BackpressureSkip (simulation, input, and saves are unaffected).
//  - LUMEN consumes an opaque generation-scoped lease; it does NOT own or free
//    the underlying AHardwareBuffer or Vulkan import.

#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>

namespace eidolith::lumen {

inline constexpr std::size_t kStagingSlotCount = 2;
inline constexpr std::size_t kDefaultMaxInFlight = 1;

// Shared 16-byte GPU tile instance using four explicit 32-bit words.
// Layout matches engine/eidolith-ffi/include/eidolith_engine_v2.h byte-for-byte.
struct GpuTileInstance {
    std::uint32_t word0{};
    std::uint32_t word1{};
    std::uint32_t word2{};
    std::uint32_t word3{};

    static constexpr GpuTileInstance pack(
        std::int16_t tile_x,
        std::int16_t tile_y,
        std::uint16_t atlas_index,
        std::uint8_t light_level,
        std::uint8_t flags,
        std::uint32_t tint_rgba,
        std::uint16_t art_epoch,
        std::uint16_t anim_phase) noexcept {
        return GpuTileInstance{
            static_cast<std::uint32_t>(static_cast<std::uint16_t>(tile_x)) |
                (static_cast<std::uint32_t>(static_cast<std::uint16_t>(tile_y)) << 16),
            static_cast<std::uint32_t>(atlas_index) |
                (static_cast<std::uint32_t>(light_level) << 16) |
                (static_cast<std::uint32_t>(flags) << 24),
            tint_rgba,
            static_cast<std::uint32_t>(art_epoch) |
                (static_cast<std::uint32_t>(anim_phase) << 16),
        };
    }

    constexpr std::int16_t tile_x() const noexcept {
        return static_cast<std::int16_t>(static_cast<std::uint16_t>(word0 & 0xFFFFu));
    }
    constexpr std::int16_t tile_y() const noexcept {
        return static_cast<std::int16_t>(static_cast<std::uint16_t>((word0 >> 16) & 0xFFFFu));
    }
    constexpr std::uint16_t atlas_index() const noexcept {
        return static_cast<std::uint16_t>(word1 & 0xFFFFu);
    }
    constexpr std::uint8_t light_level() const noexcept {
        return static_cast<std::uint8_t>((word1 >> 16) & 0xFFu);
    }
    constexpr std::uint8_t flags() const noexcept {
        return static_cast<std::uint8_t>((word1 >> 24) & 0xFFu);
    }
    constexpr std::uint32_t tint_rgba() const noexcept { return word2; }
    constexpr std::uint16_t art_epoch() const noexcept {
        return static_cast<std::uint16_t>(word3 & 0xFFFFu);
    }
    constexpr std::uint16_t anim_phase() const noexcept {
        return static_cast<std::uint16_t>((word3 >> 16) & 0xFFFFu);
    }
};

static_assert(sizeof(GpuTileInstance) == 16, "GpuTileInstance must be 16 bytes");
static_assert(offsetof(GpuTileInstance, word0) == 0, "word0 offset must be 0");
static_assert(offsetof(GpuTileInstance, word1) == 4, "word1 offset must be 4");
static_assert(offsetof(GpuTileInstance, word2) == 8, "word2 offset must be 8");
static_assert(offsetof(GpuTileInstance, word3) == 12, "word3 offset must be 12");

// Opaque generation- and admission-scoped lease. Does NOT own or free the underlying buffer.
// Native retirement receipt; not the C ABI transport struct. An adapter must never
// round-trip this identity through the transport payload.
struct BufferLease {
    std::uint64_t opaque_handle{};
    std::uint64_t surface_generation{};
    std::uint64_t admission_token{};  // Unique non-zero monotonic per-admission token.
    std::uint32_t slot_index{};
    std::uint32_t art_epoch{};
    std::uint64_t session_id{};
};
static_assert(offsetof(BufferLease, opaque_handle) == 0, "opaque_handle offset");
static_assert(offsetof(BufferLease, surface_generation) == 8, "surface_generation offset");
static_assert(offsetof(BufferLease, admission_token) == 16, "admission_token offset");
static_assert(offsetof(BufferLease, slot_index) == 24, "slot_index offset");
static_assert(offsetof(BufferLease, art_epoch) == 28, "art_epoch offset");

// Exact admission-bound teardown witness required to clear a Quarantined slot.
struct QuarantineWitness {
    std::uint32_t slot_index{};
    std::uint64_t surface_generation{};
    std::uint64_t admission_token{};

    std::uint64_t session_id{};

    static constexpr QuarantineWitness fromLease(const BufferLease& lease) noexcept {
        return QuarantineWitness{lease.slot_index, lease.surface_generation, lease.admission_token, lease.session_id};
    }
};

enum class SlotState : std::uint8_t {
    Free = 0,
    Pending = 1,
    Quarantined = 2,
};

enum class AcquireResult : std::uint8_t {
    Acquired = 0,
    BackpressureSkip = 1,
    NoHealthySlots = 2,
};

enum class InvalidationReason : std::uint8_t {
    SurfaceLost = 0,
    AmbiguousTimeout = 1,
    LifecycleReset = 2,
};

struct StagingSlot {
    SlotState state{SlotState::Free};
    std::uint64_t surface_generation{0};
    std::uint64_t admission_token{0};
    std::uint64_t snapshot_revision{0};
    bool gpu_fence_signaled{false};
    bool presentation_released{false};
};

// Pure, allocation-free staging tracker enforcing dual-completion retirement.
class StagingRing final {
public:
    explicit StagingRing(std::size_t max_in_flight = kDefaultMaxInFlight) noexcept
        : max_in_flight_(clampInFlight(max_in_flight)) {}

    StagingRing(const StagingRing&) = delete;
    StagingRing& operator=(const StagingRing&) = delete;
    StagingRing(StagingRing&&) = delete;
    StagingRing& operator=(StagingRing&&) = delete;

    std::uint64_t currentGeneration() const noexcept { return generation_; }
    std::size_t maxInFlight() const noexcept { return max_in_flight_; }
    bool needsCanvasFallback() const noexcept { return canvas_fallback_required_; }
    std::uint64_t coalescedSnapshotCount() const noexcept { return coalesced_count_; }
    std::uint64_t skippedUploadCount() const noexcept { return skipped_count_; }
    bool hasPendingCoalescedSnapshot() const noexcept { return has_coalesced_snapshot_; }
    std::uint64_t pendingCoalescedRevision() const noexcept { return coalesced_revision_; }
    InvalidationReason lastInvalidationReason() const noexcept { return last_reason_; }

    const StagingSlot& slot(std::size_t index) const noexcept { return slots_[index]; }

    std::size_t pendingCount() const noexcept {
        std::size_t count = 0;
        for (const auto& s : slots_) {
            if (s.state == SlotState::Pending) ++count;
        }
        return count;
    }

    std::size_t quarantinedCount() const noexcept {
        std::size_t count = 0;
        for (const auto& s : slots_) {
            if (s.state == SlotState::Quarantined) ++count;
        }
        return count;
    }

    // Attempt to acquire a Free staging slot for `snapshot_revision`.
    // Never overwrites a Pending or Quarantined slot.
    // Under backpressure, records the latest revision for coalescing and returns BackpressureSkip.
    AcquireResult tryAcquire(
        std::uint64_t snapshot_revision,
        std::uint64_t opaque_handle,
        std::uint32_t art_epoch,
        BufferLease& out_lease) noexcept {
        if (session_id_ == 0 || next_admission_token_ == 0 || generation_ == 0) {
            canvas_fallback_required_ = true;
            return AcquireResult::NoHealthySlots;
        }
        bool any_free = false;
        for (const auto& s : slots_) {
            if (s.state == SlotState::Free) {
                any_free = true;
                break;
            }
        }
        if (!any_free && pendingCount() == 0) {
            canvas_fallback_required_ = true;
            return AcquireResult::NoHealthySlots;
        }
        if (!any_free || pendingCount() >= max_in_flight_) {
            recordCoalesced(snapshot_revision);
            ++skipped_count_;
            return AcquireResult::BackpressureSkip;
        }
        for (std::size_t i = 0; i < kStagingSlotCount; ++i) {
            if (slots_[i].state == SlotState::Free) {
                const std::uint64_t token = allocateAdmissionToken();
                slots_[i] = StagingSlot{
                    SlotState::Pending,
                    generation_,
                    token,
                    snapshot_revision,
                    false,
                    false,
                };
                has_coalesced_snapshot_ = false;
                out_lease = BufferLease{
                    opaque_handle,
                    generation_,
                    token,
                    static_cast<std::uint32_t>(i),
                    art_epoch,
                    session_id_,
                };
                return AcquireResult::Acquired;
            }
        }
        return AcquireResult::BackpressureSkip;
    }

    // Record completion of the exact GPU work fence for `lease`.
    // Does NOT recycle the slot on its own (presentation release is also required).
    bool markGpuFenceSignaled(const BufferLease& lease) noexcept {
        if (!matchesPending(lease)) return false;
        auto& s = slots_[lease.slot_index];
        s.gpu_fence_signaled = true;
        tryRetire(s);
        return true;
    }

    // Record presentation/consumer release for `lease`.
    // Recycles the slot ONLY if the exact GPU fence has also signaled.
    bool markPresentationReleased(const BufferLease& lease) noexcept {
        if (!matchesPending(lease)) return false;
        auto& s = slots_[lease.slot_index];
        s.presentation_released = true;
        tryRetire(s);
        return true;
    }

    // Invalidate current surface generation (surface loss, ambiguous timeout, lifecycle reset).
    // Any Pending slot is quarantined and NEVER recycled automatically.
    void invalidateGeneration(InvalidationReason reason) noexcept {
        last_reason_ = reason;
        if (generation_ != 0) generation_ = successor(generation_);
        has_coalesced_snapshot_ = false;
        for (auto& s : slots_) {
            if (s.state == SlotState::Pending) {
                s.state = SlotState::Quarantined;
            }
        }
        canvas_fallback_required_ = true;
    }

    // Explicit native-renderer hook once a quarantined admission has been externally torn down
    // or proven safely retired by platform teardown. Requires the exact admission witness.
    bool releaseQuarantinedSlot(const QuarantineWitness& witness) noexcept {
        if (witness.session_id != session_id_ || session_id_ == 0 ||
            witness.slot_index >= kStagingSlotCount || witness.admission_token == 0) {
            return false;
        }
        auto& s = slots_[witness.slot_index];
        if (s.state != SlotState::Quarantined ||
            s.surface_generation != witness.surface_generation ||
            s.admission_token != witness.admission_token) {
            return false;
        }
        s = StagingSlot{};
        if (quarantinedCount() == 0 && session_id_ != 0 && generation_ != 0 && next_admission_token_ != 0) {
            canvas_fallback_required_ = false;
        }
        return true;
    }

    // Validate whether a caller-supplied lease matches the currently active Pending admission.
    bool isActivePending(const BufferLease& lease) const noexcept {
        return matchesPending(lease);
    }

private:
    static constexpr std::size_t clampInFlight(std::size_t v) noexcept {
        if (v == 0) return 1;
        return v > kStagingSlotCount ? kStagingSlotCount : v;
    }

    static constexpr std::uint64_t successor(std::uint64_t id) noexcept {
        return id == UINT64_MAX ? 0u : id + 1u;
    }

    static std::uint64_t allocateSessionId() noexcept {
        static std::atomic<std::uint64_t> next{1};
        auto id = next.load(std::memory_order_relaxed);
        while (id != 0 && !next.compare_exchange_weak(id, successor(id), std::memory_order_relaxed)) {}
        return id; // Zero means exhausted, permanently.
    }

    std::uint64_t allocateAdmissionToken() noexcept {
        const std::uint64_t token = next_admission_token_;
        next_admission_token_ = successor(next_admission_token_);
        return token;
    }

    bool matchesPending(const BufferLease& lease) const noexcept {
        if (lease.session_id != session_id_ || session_id_ == 0 ||
            lease.slot_index >= kStagingSlotCount || lease.admission_token == 0) return false;
        const auto& s = slots_[lease.slot_index];
        return s.state == SlotState::Pending &&
               s.surface_generation == lease.surface_generation &&
               s.admission_token != 0 &&
               s.admission_token == lease.admission_token;
    }

    static void tryRetire(StagingSlot& s) noexcept {
        if (s.gpu_fence_signaled && s.presentation_released) {
            s = StagingSlot{};
        }
    }

    void recordCoalesced(std::uint64_t revision) noexcept {
        if (has_coalesced_snapshot_) {
            ++coalesced_count_;
        }
        coalesced_revision_ = revision;
        has_coalesced_snapshot_ = true;
    }

    const std::uint64_t session_id_{allocateSessionId()};
    std::array<StagingSlot, kStagingSlotCount> slots_{};
    std::uint64_t generation_{1};
    std::uint64_t next_admission_token_{1};
    std::size_t max_in_flight_{kDefaultMaxInFlight};
    bool canvas_fallback_required_{false};
    bool has_coalesced_snapshot_{false};
    std::uint64_t coalesced_revision_{0};
    std::uint64_t coalesced_count_{0};
    std::uint64_t skipped_count_{0};
    InvalidationReason last_reason_{InvalidationReason::LifecycleReset};
};

} // namespace eidolith::lumen
