// SPDX-License-Identifier: Apache-2.0
#pragma once

// Pure C++17 generation-scoped Vulkan presentation lifecycle & retirement tracker.
//
// Invariants enforced independently of any GPU driver:
//  1. A graphics submit fence alone NEVER proves presentation has released an image
//     or its presentation semaphore. Retirement requires an independent presentation
//     signal: either VK_EXT_swapchain_maintenance1 present_fence completion OR a
//     subsequent vkAcquireNextImageKHR returning the same image index on the same
//     surface generation.
//  2. Acquired semaphores whose wait was not consumed by a successful vkQueueSubmit
//     are quarantined and never recycled within the active generation.
//  3. Resetting a fence before a vkQueueSubmit that subsequently fails marks
//     submit_failed_after_reset = true (caller MUST NOT wait on that reset fence)
//     and sets retirement_uncertain = true (fail-closed).
//  4. Request epoch gating: every pause/resize/detach/attach advances `request_epoch`.
//     A late worker result from an earlier epoch can NEVER restore DIRECT_VULKAN proof.
//  5. Failed acquire/submit/present paths explicitly revoke current Vulkan proof.
//  6. Bounded quarantine cap: if active quarantined generations reach
//     `kMaxQuarantinedGenerations`, `quarantine_overflow` latches and fails closed so
//     repeated fold cycles cannot accumulate resources without bound.
//  7. Fresh Direct Vulkan proof requires an exact PresentSuccess (VK_SUCCESS) on
//     the CURRENT surface generation AND CURRENT request epoch with
//     !retirement_uncertain and swapchain_ready.

#include <cstdint>

namespace eidolith::lumen {

// Attach clears any older resize under WorkerState::mu. A resize dequeued
// with attach or resume therefore supersedes its earlier dimensions.
struct RequestedExtent { int32_t width, height; };
constexpr RequestedExtent requestedExtent(int32_t width, int32_t height,
                                           bool resized, int32_t new_width,
                                           int32_t new_height) noexcept {
    return resized ? RequestedExtent{new_width, new_height}
                   : RequestedExtent{width, height};
}

enum class PresentOutcome : uint8_t {
    Success = 0,
    Suboptimal = 1,
    OutOfDate = 2,
    Skipped = 3,
    Error = 4,
};

struct SwapchainImageLifecycle {
    uint64_t generation{0};
    bool submit_in_flight{false};
    bool present_pending{false};
    bool presentation_retired{true};
    bool has_unconsumed_acquire_sem{false};
    bool submit_failed_after_reset{false};

    void resetForGeneration(uint64_t gen) noexcept {
        generation = gen;
        submit_in_flight = false;
        present_pending = false;
        presentation_retired = true;
        has_unconsumed_acquire_sem = false;
        submit_failed_after_reset = false;
    }

    // Returns true if acquiring this image on `gen` independently retired a prior present.
    bool onAcquired(uint64_t gen) noexcept {
        bool retired_by_reacquire = false;
        if (gen == generation && present_pending) {
            present_pending = false;
            presentation_retired = true;
            retired_by_reacquire = true;
        } else if (!present_pending) {
            generation = gen;
        }
        has_unconsumed_acquire_sem = true;
        return retired_by_reacquire;
    }

    void onFenceReset() noexcept {
        submit_in_flight = false;
        submit_failed_after_reset = false;
    }

    void onSubmitSucceeded() noexcept {
        has_unconsumed_acquire_sem = false;
        submit_in_flight = true;
        present_pending = false;
        presentation_retired = false;
        submit_failed_after_reset = false;
    }

    // Must never wait on the reset fence after a failed submit.
    // Returns true if an unconsumed acquire semaphore must be quarantined.
    bool onSubmitFailedAfterReset() noexcept {
        submit_in_flight = false;
        submit_failed_after_reset = true;
        const bool quarantine_acq = has_unconsumed_acquire_sem;
        has_unconsumed_acquire_sem = false;
        return quarantine_acq;
    }

    // Called on pre-submit failure after acquire (e.g., reset/record failure).
    // Returns true if an unconsumed acquire semaphore must be quarantined.
    bool onAbortedBeforeSubmit() noexcept {
        const bool quarantine_acq = has_unconsumed_acquire_sem;
        has_unconsumed_acquire_sem = false;
        return quarantine_acq;
    }

    // Graphics submit fence completion alone MUST NOT mark presentation_retired = true.
    void onSubmitFenceSignaled() noexcept {
        submit_in_flight = false;
    }

    void onPresentSubmitted() noexcept {
        present_pending = true;
        presentation_retired = false;
    }

    // Independent presentation retirement signal (e.g., VK_EXT_swapchain_maintenance1 present fence).
    void onPresentFenceSignaled() noexcept {
        present_pending = false;
        presentation_retired = true;
    }

    bool shouldWaitOnSubmitFence() const noexcept {
        return submit_in_flight && !submit_failed_after_reset;
    }

    bool canReusePresentSemaphore() const noexcept {
        return !submit_in_flight && !present_pending && presentation_retired && !submit_failed_after_reset;
    }
};

// The frame slot owns its submit fence. A swapchain image borrows it
// only until that particular graphics submission finishes. Forget the
// loan before the owner resets it to submit a different image.
template<class Images, class Fence>
void completeSlotSubmit(Images& images, Fence completed) noexcept {
    if (completed == Fence{}) return;
    for (auto& image : images) {
        if (image.last_submit_fence != completed) continue;
        if (image.lifecycle.shouldWaitOnSubmitFence()) {
            image.lifecycle.onSubmitFenceSignaled();
        }
        image.last_submit_fence = Fence{};
    }
}

class GenerationTracker final {
public:
    static constexpr uint64_t kMaxQuarantinedGenerations = 4;

    uint64_t advanceRequestEpoch() noexcept {
        ++request_epoch_;
        if (request_epoch_ == 0) ++request_epoch_;
        proven_generation_ = 0;
        frames_presented_this_gen_ = 0;
        return request_epoch_;
    }

    uint64_t beginGeneration() noexcept {
        ++surface_generation_;
        if (surface_generation_ == 0) ++surface_generation_;
        swapchain_ready_ = false;
        proven_generation_ = 0;
        frames_presented_this_gen_ = 0;
        return surface_generation_;
    }

    void markSwapchainReady() noexcept {
        if (!retirement_uncertain_ && !quarantine_overflow_ && surface_generation_ != 0) {
            swapchain_ready_ = true;
        }
    }

    void invalidateGeneration(bool uncertain) noexcept {
        swapchain_ready_ = false;
        proven_generation_ = 0;
        frames_presented_this_gen_ = 0;
        ++surface_generation_;
        if (surface_generation_ == 0) ++surface_generation_;
        if (uncertain) {
            retirement_uncertain_ = true;
            ambiguous_failure_ = true;
        }
    }

    void onAcquireOrSubmitFailed() noexcept {
        proven_generation_ = 0;
        frames_presented_this_gen_ = 0;
    }

    // Backward-compatible overload uses current request epoch.
    void onPresentResult(PresentOutcome outcome) noexcept {
        onPresentResult(outcome, request_epoch_);
    }

    void onPresentResult(PresentOutcome outcome, uint64_t epoch) noexcept {
        if (epoch != request_epoch_) {
            // Stale worker result from an earlier pause/resize/detach/attach epoch: ignore.
            return;
        }
        if (outcome == PresentOutcome::Success && swapchain_ready_ && !retirement_uncertain_ &&
            !quarantine_overflow_ && surface_generation_ != 0) {
            proven_generation_ = surface_generation_;
            proven_epoch_ = epoch;
            ++frames_presented_this_gen_;
            ++frames_presented_total_;
        } else if (outcome != PresentOutcome::Success && outcome != PresentOutcome::Skipped) {
            // Failed/out-of-date/suboptimal present explicitly revokes current Vulkan proof.
            proven_generation_ = 0;
            frames_presented_this_gen_ = 0;
        }
    }

    void recordQuarantinedSemaphore() noexcept {
        ++quarantined_semaphores_;
    }

    // Returns false if quarantine overflow latched (fail-closed).
    bool recordQuarantinedRetirement() noexcept {
        ++quarantined_retirements_total_;
        ++active_quarantined_generations_;
        retirement_uncertain_ = true;
        swapchain_ready_ = false;
        proven_generation_ = 0;
        frames_presented_this_gen_ = 0;
        if (active_quarantined_generations_ >= kMaxQuarantinedGenerations) {
            quarantine_overflow_ = true;
            return false;
        }
        return true;
    }

    void onQuarantinedGenerationReaped() noexcept {
        if (active_quarantined_generations_ > 0) {
            --active_quarantined_generations_;
        }
    }

    bool hasFreshVulkanProof() const noexcept {
        return swapchain_ready_ &&
               !retirement_uncertain_ &&
               !quarantine_overflow_ &&
               surface_generation_ != 0 &&
               proven_generation_ == surface_generation_ &&
               proven_epoch_ == request_epoch_ &&
               frames_presented_this_gen_ > 0;
    }

    uint64_t requestEpoch() const noexcept { return request_epoch_; }
    uint64_t surfaceGeneration() const noexcept { return surface_generation_; }
    uint64_t provenGeneration() const noexcept { return proven_generation_; }
    uint64_t framesPresentedThisGen() const noexcept { return frames_presented_this_gen_; }
    uint64_t framesPresentedTotal() const noexcept { return frames_presented_total_; }
    bool swapchainReady() const noexcept { return swapchain_ready_; }
    bool retirementUncertain() const noexcept { return retirement_uncertain_; }
    // A reaped presentation is a destruction witness only. It must never
    // revive this swapchain or clear the sticky renderer failure.
    bool permitsFinalDestruction() const noexcept {
        return !ambiguous_failure_ && !quarantine_overflow_ &&
            quarantined_semaphores_ == 0 && active_quarantined_generations_ == 0;
    }
    bool quarantineOverflow() const noexcept { return quarantine_overflow_; }
    uint64_t quarantinedSemaphores() const noexcept { return quarantined_semaphores_; }
    uint64_t quarantinedRetirements() const noexcept { return quarantined_retirements_total_; }
    uint64_t activeQuarantinedGenerations() const noexcept { return active_quarantined_generations_; }

private:
    uint64_t request_epoch_{1};
    uint64_t proven_epoch_{0};
    uint64_t surface_generation_{0};
    uint64_t proven_generation_{0};
    uint64_t frames_presented_this_gen_{0};
    uint64_t frames_presented_total_{0};
    bool swapchain_ready_{false};
    bool retirement_uncertain_{false};
    bool ambiguous_failure_{false};
    bool quarantine_overflow_{false};
    uint64_t quarantined_semaphores_{0};
    uint64_t quarantined_retirements_total_{0};
    uint64_t active_quarantined_generations_{0};
};

} // namespace eidolith::lumen
