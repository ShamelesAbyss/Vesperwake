// SPDX-License-Identifier: Apache-2.0
#include "eidolith_lumen_lifecycle.hpp"

#include <cassert>
#include <cstdio>

using eidolith::lumen::GenerationTracker;
using eidolith::lumen::PresentOutcome;
using eidolith::lumen::SwapchainImageLifecycle;

int main() {
    // 1. Fresh Direct Vulkan proof requires exact VK_SUCCESS on CURRENT generation.
    {
        GenerationTracker g;
        assert(!g.hasFreshVulkanProof());

        const uint64_t g1 = g.beginGeneration();
        assert(g1 == 1);
        assert(!g.hasFreshVulkanProof()); // Not ready yet.

        g.markSwapchainReady();
        assert(!g.hasFreshVulkanProof()); // Initialized swapchain is NOT proof.

        g.onPresentResult(PresentOutcome::Skipped);
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::OutOfDate);
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Suboptimal);
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Error);
        assert(!g.hasFreshVulkanProof());

        g.onPresentResult(PresentOutcome::Success);
        assert(g.hasFreshVulkanProof());
        assert(g.provenGeneration() == 1);
        assert(g.framesPresentedThisGen() == 1);
        assert(g.framesPresentedTotal() == 1);

        // Rebind / resize resets proof until a NEW VK_SUCCESS present on gen 2.
        const uint64_t g2 = g.beginGeneration();
        assert(g2 == 2);
        assert(!g.hasFreshVulkanProof());
        g.markSwapchainReady();
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Suboptimal);
        assert(!g.hasFreshVulkanProof());
        g.onPresentResult(PresentOutcome::Success);
        assert(g.hasFreshVulkanProof());
        assert(g.provenGeneration() == 2);
        assert(g.framesPresentedThisGen() == 1);
        assert(g.framesPresentedTotal() == 2);

        // Uncertain retirement permanently fails closed.
        g.invalidateGeneration(true);
        assert(g.retirementUncertain());
        assert(!g.hasFreshVulkanProof());
        g.markSwapchainReady();
        g.onPresentResult(PresentOutcome::Success);
        assert(!g.hasFreshVulkanProof());
    }

    // 2. Submit fence alone NEVER proves presentation retirement.
    {
        SwapchainImageLifecycle img;
        img.resetForGeneration(10);
        assert(img.canReusePresentSemaphore());

        // Acquire -> submit -> present.
        assert(!img.onAcquired(10));
        img.onFenceReset();
        img.onSubmitSucceeded();
        img.onPresentSubmitted();
        assert(!img.canReusePresentSemaphore());
        assert(img.shouldWaitOnSubmitFence());

        // Submit fence signals, but display has NOT independently retired the image.
        img.onSubmitFenceSignaled();
        assert(!img.shouldWaitOnSubmitFence());
        assert(!img.canReusePresentSemaphore()); // CRITICAL: submit fence alone is NOT enough!

        // Independent signal #1: VK_EXT_swapchain_maintenance1 present fence completes.
        img.onPresentFenceSignaled();
        assert(img.canReusePresentSemaphore());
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

        // Re-acquiring on a DIFFERENT generation does NOT retire the old present.
        assert(!img.onAcquired(6));
        assert(!img.canReusePresentSemaphore());
        assert(!img.onAcquired(6));
        assert(!img.canReusePresentSemaphore());

        // Re-acquiring on the SAME generation DOES independently prove prior present retired.
        assert(img.onAcquired(5));
        assert(img.canReusePresentSemaphore());
    }

    // 4. Failed submit after fence reset never waits on reset fence and quarantines semaphore.
    {
        SwapchainImageLifecycle img;
        img.resetForGeneration(7);
        img.onAcquired(7);
        img.onFenceReset();
        const bool quarantine = img.onSubmitFailedAfterReset();
        assert(quarantine);
        assert(!img.shouldWaitOnSubmitFence()); // MUST NOT wait on reset fence!
        assert(!img.canReusePresentSemaphore());
    }

    // 5. Aborted frame after acquire quarantines unconsumed semaphore.
    {
        SwapchainImageLifecycle img;
        img.resetForGeneration(8);
        img.onAcquired(8);
        assert(img.onAbortedBeforeSubmit());
        assert(!img.onAbortedBeforeSubmit()); // Already quarantined once.
    }

    std::puts("EIDOLITH_LUMEN_VK_LIFECYCLE_PASS");
    return 0;
}
