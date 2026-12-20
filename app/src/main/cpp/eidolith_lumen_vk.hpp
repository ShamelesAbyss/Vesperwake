// SPDX-License-Identifier: Apache-2.0
#pragma once

// LUMEN — Direct Vulkan Production Gameplay Renderer for Android (VK_KHR_android_surface).
//
// Design guarantees:
//  - Uses eidolith::lumen::StagingRing (2 preallocated slots, session-scoped leases).
//  - Zero vkDeviceWaitIdle() calls in the steady-state frame loop (strict per-slot fence wait).
//  - Explicit VkImageMemoryBarrier transitions: UNDEFINED -> TRANSFER_DST -> PRESENT_SRC.
//  - Crisp nearest-neighbor VkCmdBlitImage scaling from the live gameplay tile raster buffer
//    to the acquired swapchain image (preserving pixel-art clarity across compact/expanded/rotated Fold).
//  - Clean swapchain recreation on resize / OUT_OF_DATE / SUBOPTIMAL / fold transitions.
//  - Never masks fallback: reports "DIRECT_VULKAN" ONLY when real swapchain frames are presented.

#include <android/native_window.h>
#include <vulkan/vulkan.h>

#include <cstdint>
#include <string>
#include <vector>

#include "eidolith_lumen_staging.hpp"

namespace eidolith::lumen {

class DirectVulkanRenderer final {
public:
    DirectVulkanRenderer() noexcept = default;
    ~DirectVulkanRenderer() noexcept;

    DirectVulkanRenderer(const DirectVulkanRenderer&) = delete;
    DirectVulkanRenderer& operator=(const DirectVulkanRenderer&) = delete;

    // Attach or replace the Android surface; creates VkInstance/VkDevice on first attach.
    bool attachSurface(ANativeWindow* window, int32_t width, int32_t height) noexcept;

    // Handle surface resize / rotation / fold posture change.
    bool resize(int32_t width, int32_t height) noexcept;

    // Retire swapchain and surface cleanly without destroying persistent VkInstance/VkDevice.
    void detachSurface() noexcept;

    // Submit and present one live gameplay tile frame directly via Vulkan.
    // `tiles` holds `cols * rows` bytes of canonical material IDs:
    //   0=Air, 1=Moss, 2=Earth, 3=Stone, 4=NaturalLumen, 5=InstalledLumen, 6=Bedrock
    bool renderFrame(
        int32_t cols,
        int32_t rows,
        const uint8_t* tiles,
        int32_t tile_count,
        uint8_t ambient_light,
        int32_t hero_col,
        int32_t hero_row,
        float daylight) noexcept;

    bool isActive() const noexcept { return active_; }
    uint64_t framesPresented() const noexcept { return frames_presented_; }
    uint64_t swapchainRecreations() const noexcept { return swapchain_recreations_; }
    std::string backendInfoJson() const;

private:
    struct FrameSlot {
        VkCommandBuffer cmd{VK_NULL_HANDLE};
        VkSemaphore img_available{VK_NULL_HANDLE};
        VkFence in_flight{VK_NULL_HANDLE};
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

    // Bounded wait to prevent stalling the Android UI thread on driver/display hangs.
    static constexpr uint64_t kFrameWaitTimeoutNs = 100'000'000ULL; // 100 ms

    bool ensureDevice() noexcept;
    bool createSwapchain(int32_t width, int32_t height) noexcept;
    void destroySwapchain() noexcept;
    bool ensureSlotResources(FrameSlot& slot, int32_t w, int32_t h) noexcept;
    void destroySlotResources(FrameSlot& slot) noexcept;
    uint32_t findMemoryType(uint32_t type_filter, VkMemoryPropertyFlags props) const noexcept;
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

    StagingRing staging_ring_{kStagingSlotCount};
    VkInstance instance_{VK_NULL_HANDLE};
    VkPhysicalDevice phys_device_{VK_NULL_HANDLE};
    VkDevice device_{VK_NULL_HANDLE};
    VkQueue queue_{VK_NULL_HANDLE};
    uint32_t queue_family_{0};
    VkCommandPool cmd_pool_{VK_NULL_HANDLE};

    VkSurfaceKHR surface_{VK_NULL_HANDLE};
    VkSwapchainKHR swapchain_{VK_NULL_HANDLE};
    VkFormat swapchain_format_{VK_FORMAT_R8G8B8A8_UNORM};
    VkExtent2D swapchain_extent_{0, 0};
    std::vector<VkImage> swapchain_images_;
    // Indexed strictly by swapchain image index (NOT frame slot) so presentation
    // semaphores are never reused before the display releases that image.
    std::vector<VkSemaphore> render_finished_semaphores_;
    std::vector<VkFence> images_in_flight_;
    FrameSlot slots_[kStagingSlotCount]{};
    std::size_t frame_cursor_{0};

    ANativeWindow* window_{nullptr};
    bool active_{false};
    uint64_t frames_presented_{0};
    uint64_t swapchain_recreations_{0};
    uint64_t snapshot_rev_{1};
    uint32_t api_version_{0};
    std::string device_name_{"unavailable"};
    std::string fallback_reason_{"surface_not_attached"};
};

} // namespace eidolith::lumen
