// SPDX-License-Identifier: Apache-2.0
#include "eidolith_lumen_lifecycle.hpp"

#include <cassert>
#include <cstdio>

using eidolith::lumen::GenerationTracker;
using eidolith::lumen::PresentOutcome;
using eidolith::lumen::SwapchainImageLifecycle;

int main() {
    // A single worker wakeup can observe attach+resize or resume+resize.
    // The first swapchain in a generation must use the newest dimensions.
    {
        using eidolith::lumen::requestedExtent;
        const auto original = requestedExtent(540, 1069, false, 0, 0);
        assert(original.width == 540 && original.height == 1069);
        const auto open = requestedExtent(540, 1069, true, 1040, 766);
        assert(open.width == 1040 && open.height == 766);
        const auto closed = requestedExtent(1040, 766, true, 540, 1069);
        assert(closed.width == 540 && closed.height == 1069);
    }
    // 1. Fresh Direct Vulkan proof requires exact VK_SUCCESS on CURRENT generation & epoch.
    {
        GenerationTracker g;
        assert(!g.hasFreshVulkanProof());

        const uint64_t e1 = g.requestEpoch();
        const uint64_t g1 = g.beginGeneration();
        assert(g1 == 1);
        assert(!g.hasFreshVulkanProof());

        g.markSwapchainReady();
        assert(!g.hasFreshVulkanProof()); // Initialized swapchain is NOT proof.

        g.onPresentResult(PresentOutcome::Skipped, e1);
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::OutOfDate, e1);
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Suboptimal, e1);
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Error, e1);
        assert(!g.hasFreshVulkanProof());

        g.onPresentResult(PresentOutcome::Success, e1);
        assert(g.hasFreshVulkanProof());
        assert(g.provenGeneration() == 1);
        assert(g.framesPresentedThisGen() == 1);
        assert(g.framesPresentedTotal() == 1);

        // Failed acquire/submit revokes current proof immediately.
        g.onAcquireOrSubmitFailed();
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Success, e1);
        assert(g.hasFreshVulkanProof());

        // Failed present (OUT_OF_DATE / Error) revokes current proof immediately.
        g.onPresentResult(PresentOutcome::OutOfDate, e1);
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Success, e1);
        assert(g.hasFreshVulkanProof());

        // Stale completion from an earlier request_epoch after pause/resize/detach CANNOT restore proof.
        const uint64_t e2 = g.advanceRequestEpoch();
        assert(e2 > e1);
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Success, e1); // stale!
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Success, e2); // current!
        assert(g.hasFreshVulkanProof());

        // Rebind / resize resets proof until a NEW VK_SUCCESS present on gen 2.
        const uint64_t g2 = g.beginGeneration();
        assert(g2 == 2);
        assert(!g.hasFreshVulkanProof());
        g.markSwapchainReady();
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Suboptimal, e2);
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Success, e2);
        assert(g.hasFreshVulkanProof());
        assert(g.provenGeneration() == 2);
        assert(g.framesPresentedThisGen() == 1);
    }

    // 2. Submit fence alone NEVER proves presentation retirement.
    {
        SwapchainImageLifecycle img;
        img.resetForGeneration(10);
        assert(img.canReusePresentSemaphore());

        assert(!img.onAcquired(10));
        img.onFenceReset();
        img.onSubmitSucceeded();
        img.onPresentSubmitted();
        assert(!img.canReusePresentSemaphore());
        assert(img.shouldWaitOnSubmitFence());

        img.onSubmitFenceSignaled();
        assert(!img.shouldWaitOnSubmitFence());
        assert(!img.canReusePresentSemaphore()); // Submit fence alone is NOT enough!

        // Independent signal #1: VK_EXT_swapchain_maintenance1 present fence completes.
        img.onPresentFenceSignaled();
        assert(img.canReusePresentSemaphore());
    }

    // A slot can carry image B before A is acquired again. Waiting for
    // A's stale submit token would now wait for B and potentially time out.
    {
        using eidolith::lumen::completeSlotSubmit;
        struct Item { unsigned last_submit_fence; SwapchainImageLifecycle lifecycle; };
        Item images[3]{};
        for (auto& image : images) {
            image.lifecycle.resetForGeneration(17);
            image.lifecycle.onAcquired(17);
        }
        auto submit = [](Item& image, unsigned fence) {
            image.last_submit_fence = fence;
            image.lifecycle.onSubmitSucceeded();
            image.lifecycle.onPresentSubmitted();
        };
        submit(images[0], 3);
        submit(images[1], 4);
        completeSlotSubmit(images, 0u);
        assert(images[0].lifecycle.shouldWaitOnSubmitFence());
        completeSlotSubmit(images, 3u);
        assert(!images[0].last_submit_fence);
        assert(!images[0].lifecycle.shouldWaitOnSubmitFence());
        assert(!images[0].lifecycle.canReusePresentSemaphore());
        assert(images[1].lifecycle.shouldWaitOnSubmitFence());
        submit(images[2], 3);
        assert(images[0].lifecycle.onAcquired(17));
        assert(images[0].lifecycle.canReusePresentSemaphore());
        assert(images[2].lifecycle.shouldWaitOnSubmitFence());
        completeSlotSubmit(images, 3u);
        assert(!images[2].lifecycle.canReusePresentSemaphore());
        images[2].lifecycle.onPresentFenceSignaled();
        assert(images[2].lifecycle.canReusePresentSemaphore());
        assert(images[1].last_submit_fence == 4);
    }

    // 3. Independent signal #2: same-generation re-acquire retires prior present.
    {
        SwapchainImageLifecycle img;
        img.resetForGeneration(5);
        img.onAcquired(5);
        img.onFenceReset();
        img.onSubmitSucceeded();
        img.onPresentSubmitted();
        img.onSubmitFenceSignaled();
        assert(!img.canReusePresentSemaphore());

        // Re-acquiring on a DIFFERENT generation does NOT retire the old present or overwrite gen.
        assert(!img.onAcquired(6));
        assert(!img.canReusePresentSemaphore());
        assert(!img.onAcquired(6));
        assert(!img.canReusePresentSemaphore());

        // Re-acquiring on the SAME generation DOES independently prove prior present retired.
        assert(img.onAcquired(5));
        assert(img.canReusePresentSemaphore());
    }

    // 4. Failed submit after fence reset never waits on reset fence, quarantines semaphore, fails closed.
    {
        SwapchainImageLifecycle img;
        GenerationTracker g;
        const uint64_t e = g.requestEpoch();
        g.beginGeneration();
        g.markSwapchainReady();
        g.onPresentResult(PresentOutcome::Success, e);
        assert(g.hasFreshVulkanProof());

        img.resetForGeneration(7);
        img.onAcquired(7);
        img.onFenceReset();
        const bool quarantine = img.onSubmitFailedAfterReset();
        assert(quarantine);
        assert(!img.shouldWaitOnSubmitFence()); // MUST NOT wait on reset fence!
        assert(!img.canReusePresentSemaphore());

        g.recordQuarantinedSemaphore();
        g.invalidateGeneration(true);
        assert(g.retirementUncertain());
        assert(!g.hasFreshVulkanProof());
        // Even a subsequent success cannot clear uncertain fail-closed state.
        g.markSwapchainReady();
        g.onPresentResult(PresentOutcome::Success, e);
        assert(!g.hasFreshVulkanProof());
    }

    // 5. Aborted frame after acquire quarantines unconsumed semaphore.
    {
        SwapchainImageLifecycle img;
        img.resetForGeneration(8);
        img.onAcquired(8);
        assert(img.onAbortedBeforeSubmit());
        assert(!img.onAbortedBeforeSubmit());
    }

    // 6. Bounded quarantine cap prevents unbounded resource accumulation across repeated fold cycles.
    {
        GenerationTracker g;
        for (uint64_t i = 1; i < GenerationTracker::kMaxQuarantinedGenerations; ++i) {
            assert(g.recordQuarantinedRetirement());
            assert(!g.quarantineOverflow());
            assert(g.activeQuarantinedGenerations() == i);
        }
        // Reaching kMaxQuarantinedGenerations latches quarantine_overflow (fail-closed).
        assert(!g.recordQuarantinedRetirement());
        assert(g.quarantineOverflow());
        assert(g.activeQuarantinedGenerations() == GenerationTracker::kMaxQuarantinedGenerations);
        assert(!g.hasFreshVulkanProof());

        // Reaping a completed generation decrements active count cleanly.
        g.onQuarantinedGenerationReaped();
        assert(g.activeQuarantinedGenerations() == GenerationTracker::kMaxQuarantinedGenerations - 1);
    }

    // Presentation timed out at detach, then every presentation fence
    // signalled on the retiring worker. This permits destruction, never reuse.
    {
        GenerationTracker g;
        assert(g.permitsFinalDestruction());
        assert(g.recordQuarantinedRetirement());
        assert(!g.permitsFinalDestruction());
        g.onQuarantinedGenerationReaped();
        assert(g.permitsFinalDestruction());
        assert(g.retirementUncertain());
        g.beginGeneration();
        g.markSwapchainReady();
        assert(!g.swapchainReady() && !g.hasFreshVulkanProof());
        g.invalidateGeneration(true);
        assert(!g.permitsFinalDestruction());
        GenerationTracker lost;
        lost.recordQuarantinedSemaphore();
        assert(!lost.permitsFinalDestruction());
    }

    // 7. Shutdown while a generation is in flight revokes proof and rejects late completion.
    {
        GenerationTracker g;
        const uint64_t e1 = g.requestEpoch();
        g.beginGeneration();
        g.markSwapchainReady();
        g.onPresentResult(PresentOutcome::Success, e1);
        assert(g.hasFreshVulkanProof());

        // Shutdown advances epoch and invalidates generation.
        g.advanceRequestEpoch();
        g.invalidateGeneration(false);
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Success, e1); // late frame in flight
        assert(!g.hasFreshVulkanProof());
    }

    std::puts("EIDOLITH_LUMEN_VK_LIFECYCLE_PASS");
    return 0;
}
