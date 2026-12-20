// SPDX-License-Identifier: Apache-2.0
#pragma once

// LUMEN — Direct Vulkan Production Gameplay Renderer for Android (VK_KHR_android_surface).
//
// Architecture guarantees:
//  - Dedicated Vulkan worker thread (`render_thread_`): ZERO Vulkan API calls and ZERO
//    unbounded waits on the Android UI thread.
//  - Preserves #158 per-swapchain-image presentation semaphores and transient frame retry.
//  - Generation-scoped lifecycle (`eidolith_lumen_lifecycle.hpp`):
//      * Graphics submit fence alone NEVER proves presentation retirement.
//      * Independent presentation retirement via VK_EXT_swapchain_maintenance1 present
//        fences (when supported) and same-generation image re-acquisition tracking.
//      * Acquired semaphores whose wait was not consumed by a successful vkQueueSubmit
//        are quarantined and never recycled within the active generation.
//      * Failed vkQueueSubmit after fence reset never waits on the reset fence and
//        fails closed (`retirement_uncertain = true`).
//      * Bounded teardown (no unbounded vkDeviceWaitIdle); uncertain retirements move
//        to `quarantined_retirements_` and fail closed to CANVAS_FALLBACK.
//  - Truthful Direct Vulkan proof: reports "DIRECT_VULKAN" ONLY after an exact
//    VK_SUCCESS vkQueuePresentKHR on the CURRENT surface generation.

#include <android/native_window.h>
#include <vulkan/vulkan.h>

#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>
#include <thread>

#include "eidolith_lumen_lifecycle.hpp"
#include "eidolith_lumen_staging.hpp"

namespace eidolith::lumen {

class DirectVulkanRenderer final {
public:
    DirectVulkanRenderer() noexcept = default;
    ~DirectVulkanRenderer() noexcept;

    DirectVulkanRenderer(const DirectVulkanRenderer&) = delete;
    DirectVulkanRenderer& operator=(const DirectVulkanRenderer&) = delete;

    // Non-blocking UI-thread lifecycle commands (marshaled to `render_thread_`).
    bool attachSurface(ANativeWindow* window, int32_t width, int32_t height) noexcept;
    bool resize(int32_t width, int32_t height) noexcept;
    void setPaused(bool paused) noexcept;
    // Signals detach and waits at most 50 ms for acknowledgement; never hangs UI thread.
    void detachSurface() noexcept;

    // Non-blocking UI-thread mailbox submit. Copies tile grid and returns true ONLY
    // when a fresh VK_SUCCESS present has been proven on the current surface generation.
    bool renderFrame(
        int32_t cols,
        int32_t rows,
        const uint8_t* tiles,
        int32_t tile_count,
        uint8_t ambient_light,
        int32_t hero_col,
        int32_t hero_row,
        float daylight) noexcept;

    bool isActive() const noexcept { return proven_active_.load(std::memory_order_acquire); }
    bool hasSwapchain() const noexcept { return swapchain_ready_.load(std::memory_order_acquire); }
    uint64_t framesPresented() const noexcept { return frames_presented_.load(std::memory_order_relaxed); }
    uint64_t swapchainRecreations() const noexcept { return swapchain_recreations_.load(std::memory_order_relaxed); }
    std::string backendInfoJson() const;

private:
    static constexpr uint64_t kFrameWaitTimeoutNs = 100'000'000ULL;     // 100 ms
    static constexpr uint64_t kTeardownWaitTimeoutNs = 250'000'000ULL;  // 250 ms
    static constexpr uint32_t kDetachAckTimeoutMs = 50u;                // 50 ms UI cap
    static constexpr int32_t kMaxTiles = 128 * 128;

    struct FrameSlot {
        VkCommandBuffer cmd{VK_NULL_HANDLE};
        VkFence in_flight{VK_NULL_HANDLE};
        bool submit_in_flight{false};
        bool submit_failed_after_reset{false};
        int32_t acquire_sem_index{-1};
        VkBuffer staging_buf{VK_NULL_HANDLE};
        VkDeviceMemory staging_mem{VK_NULL_HANDLE};
        void* staging_mapped{nullptr};
        VkDeviceSize staging_capacity{0};
        VkImage src_image{VK_NULL_HANDLE};
        VkDeviceMemory src_mem{VK_NULL_HANDLE};
        int32_t src_w{0};
        int32_t src_h{0};
        bool has_submitted{false};
        BufferLease active_lease{};
    };

    struct AcquireSemEntry {
        VkSemaphore sem{VK_NULL_HANDLE};
        bool in_flight_wait{false};
        bool quarantined{false};
    };

    struct SwapchainImageState {
        VkImage image{VK_NULL_HANDLE};
        VkSemaphore render_finished{VK_NULL_HANDLE};
        VkFence present_fence{VK_NULL_HANDLE};
        bool present_fence_submitted{false};
        VkFence last_submit_fence{VK_NULL_HANDLE};
        SwapchainImageLifecycle lifecycle{};
    };

    struct QuarantinedRetirement {
        VkSwapchainKHR swapchain{VK_NULL_HANDLE};
        std::vector<VkSemaphore> semaphores;
        std::vector<VkFence> fences;
    };

    struct PendingFrame {
        bool valid{false};
        int32_t cols{0};
        int32_t rows{0};
        uint8_t ambient_light{255};
        int32_t hero_col{0};
        int32_t hero_row{0};
        float daylight{1.0f};
        std::vector<uint8_t> tiles;
    };

    void ensureWorkerStarted() noexcept;
    void workerLoop() noexcept;

    // Worker-thread-only Vulkan helpers.
    bool ensureDevice() noexcept;
    bool createSwapchain(int32_t width, int32_t height, uint64_t generation, VkSwapchainKHR old_swapchain) noexcept;
    bool retireCurrentSwapchain(bool is_detach, bool keep_old_for_recreate, VkSwapchainKHR* out_old) noexcept;
    void destroySwapchainObjects(VkSwapchainKHR sw, std::vector<SwapchainImageState>& imgs, std::vector<AcquireSemEntry>& acqs) noexcept;
    void destroyDeviceObjects() noexcept;
    bool ensureSlotResources(FrameSlot& slot, int32_t w, int32_t h) noexcept;
    void destroySlotResources(FrameSlot& slot) noexcept;
    uint32_t findMemoryType(uint32_t type_filter, VkMemoryPropertyFlags props) const noexcept;
    int32_t pickFreeAcquireSemaphore() noexcept;
    void pollPresentationRetirements() noexcept;
    void rasterizeTilesToStaging(
        uint8_t* rgba,
        int32_t cols,
        int32_t rows,
        const uint8_t* tiles,
        int32_t tile_count,
        uint8_t ambient_light,
        int32_t hero_col,
        int32_t hero_row,
        float daylight) const noexcept;
    void workerRenderFrame(const PendingFrame& frame) noexcept;
    void publishStatusLocked() noexcept;

    // Shared mailbox state (protected by mu_).
    mutable std::mutex mu_;
    std::condition_variable cv_;
    std::condition_variable cv_done_;
    std::thread render_thread_;
    bool worker_started_{false};
    bool shutdown_requested_{false};

    bool has_pending_attach_{false};
    ANativeWindow* pending_attach_window_{nullptr};
    int32_t pending_attach_w_{0};
    int32_t pending_attach_h_{0};

    bool has_pending_resize_{false};
    int32_t pending_resize_w_{0};
    int32_t pending_resize_h_{0};

    bool paused_{false};
    bool has_pending_resume_{false};

    uint64_t detach_requested_seq_{0};
    uint64_t detach_completed_seq_{0};

    PendingFrame pending_frame_{};

    // Published snapshot for lock-free/minimal-lock queries from UI/diagnostics threads.
    std::atomic<bool> proven_active_{false};
    std::atomic<bool> swapchain_ready_{false};
    std::atomic<uint64_t> frames_presented_{0};
    std::atomic<uint64_t> swapchain_recreations_{0};
    std::string cached_backend_json_{"{\"active_backend\":\"CANVAS_FALLBACK\",\"device_name\":\"unavailable\",\"api_version\":\"0.0.0\",\"swapchain_ready\":false,\"proven_direct_vulkan\":false,\"swapchain_width\":0,\"swapchain_height\":0,\"frames_presented\":0,\"frames_presented_this_gen\":0,\"swapchain_recreations\":0,\"surface_generation\":0,\"proven_generation\":0,\"retirement_uncertain\":false,\"present_fence_ext\":false,\"quarantined_semaphores\":0,\"quarantined_retirements\":0,\"fallback_reason\":\"surface_not_attached\"}"};

    // Worker-thread-only Vulkan state.
    StagingRing staging_ring_{kStagingSlotCount};
    GenerationTracker lifecycle_{};
    VkInstance instance_{VK_NULL_HANDLE};
    VkPhysicalDevice phys_device_{VK_NULL_HANDLE};
    VkDevice device_{VK_NULL_HANDLE};
    VkQueue queue_{VK_NULL_HANDLE};
    uint32_t queue_family_{0};
    VkCommandPool cmd_pool_{VK_NULL_HANDLE};
    bool has_surface_maintenance1_{false};
    bool use_present_fence_{false};

    VkSurfaceKHR surface_{VK_NULL_HANDLE};
    VkSwapchainKHR swapchain_{VK_NULL_HANDLE};
    VkFormat swapchain_format_{VK_FORMAT_R8G8B8A8_UNORM};
    VkExtent2D swapchain_extent_{0, 0};
    std::vector<SwapchainImageState> swapchain_images_;
    std::vector<AcquireSemEntry> acquire_semaphores_;
    std::vector<QuarantinedRetirement> quarantined_retirements_;
    FrameSlot slots_[kStagingSlotCount]{};
    std::size_t frame_cursor_{0};

    ANativeWindow* window_{nullptr};
    uint64_t snapshot_rev_{1};
    uint32_t api_version_{0};
    std::string device_name_{"unavailable"};
    std::string fallback_reason_{"surface_not_attached"};
};

} // namespace eidolith::lumen
