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
//  4. Fresh Direct Vulkan proof requires an exact PresentSuccess (VK_SUCCESS) on
//     the CURRENT surface generation with !retirement_uncertain and swapchain_ready.
//     Swapchain init, skipped frames, SUBOPTIMAL, OUT_OF_DATE, and errors NEVER
//     satisfy proof. Every attach/resize/detach/resume/rebind resets proof.

#include <cstdint>

namespace eidolith::lumen {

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

class GenerationTracker final {
public:
    uint64_t beginGeneration() noexcept {
        ++surface_generation_;
        if (surface_generation_ == 0) ++surface_generation_;
        swapchain_ready_ = false;
        frames_presented_this_gen_ = 0;
        return surface_generation_;
    }

    void markSwapchainReady() noexcept {
        if (!retirement_uncertain_ && surface_generation_ != 0) {
            swapchain_ready_ = true;
        }
    }

    void invalidateGeneration(bool uncertain) noexcept {
        swapchain_ready_ = false;
        frames_presented_this_gen_ = 0;
        ++surface_generation_;
        if (surface_generation_ == 0) ++surface_generation_;
        if (uncertain) {
            retirement_uncertain_ = true;
        }
    }

    void onPresentResult(PresentOutcome outcome) noexcept {
        if (outcome == PresentOutcome::Success && swapchain_ready_ && !retirement_uncertain_ &&
            surface_generation_ != 0) {
            proven_generation_ = surface_generation_;
            ++frames_presented_this_gen_;
            ++frames_presented_total_;
        }
    }

    void recordQuarantinedSemaphore() noexcept {
        ++quarantined_semaphores_;
    }

    void recordQuarantinedRetirement() noexcept {
        ++quarantined_retirements_;
        retirement_uncertain_ = true;
        swapchain_ready_ = false;
        frames_presented_this_gen_ = 0;
    }

    bool hasFreshVulkanProof() const noexcept {
        return swapchain_ready_ &&
               !retirement_uncertain_ &&
               surface_generation_ != 0 &&
               proven_generation_ == surface_generation_ &&
               frames_presented_this_gen_ > 0;
    }

    uint64_t surfaceGeneration() const noexcept { return surface_generation_; }
    uint64_t provenGeneration() const noexcept { return proven_generation_; }
    uint64_t framesPresentedThisGen() const noexcept { return frames_presented_this_gen_; }
    uint64_t framesPresentedTotal() const noexcept { return frames_presented_total_; }
    bool swapchainReady() const noexcept { return swapchain_ready_; }
    bool retirementUncertain() const noexcept { return retirement_uncertain_; }
    uint64_t quarantinedSemaphores() const noexcept { return quarantined_semaphores_; }
    uint64_t quarantinedRetirements() const noexcept { return quarantined_retirements_; }

private:
    uint64_t surface_generation_{0};
    uint64_t proven_generation_{0};
    uint64_t frames_presented_this_gen_{0};
    uint64_t frames_presented_total_{0};
    bool swapchain_ready_{false};
    bool retirement_uncertain_{false};
    uint64_t quarantined_semaphores_{0};
    uint64_t quarantined_retirements_{0};
};

} // namespace eidolith::lumen
