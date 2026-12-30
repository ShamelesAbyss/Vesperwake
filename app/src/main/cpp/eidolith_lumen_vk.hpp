// SPDX-License-Identifier: Apache-2.0
#pragma once

// LUMEN — Direct Vulkan Production Gameplay Renderer for Android (VK_KHR_android_surface).
//
// Operation Transcendence VI architecture guarantees:
//  - ZERO Vulkan calls, ZERO thread::join(), and ZERO vkDeviceWaitIdle() on the Android UI thread.
//  - All mutable worker state lives in `std::shared_ptr<WorkerState>` so the destructor can
//    signal shutdown and detach immediately without blocking Activity destruction.
//  - Complete generation bundling: each QuarantinedGeneration holds its VkSwapchainKHR,
//    VkSurfaceKHR, ANativeWindow*, semaphores, and fences together until all retirement
//    fences prove completion. Bounded by GenerationTracker::kMaxQuarantinedGenerations.
//  - Request epoch gating: every attach/resize/pause/detach advances `request_epoch` so late
//    worker results from an earlier epoch can never restore DIRECT_VULKAN proof.
//  - Strict extension dependency validation before use (including VK_KHR_get_surface_capabilities2
//    + VK_EXT_surface_maintenance1 + VK_EXT_swapchain_maintenance1 + PFN_vkGetPhysicalDeviceFeatures2).
//  - Real PrismaAtlas 24x24 textured terrain + cave lighting + unified camera transform
//    (zero duplicate hero marker; Field owns Surveyor, reticle, mining bar, and HUD overlays).
//  - Separates accepted `vkQueuePresentKHR` calls from unmeasured `"display_timing_fps"`.

#include <android/native_window.h>
#include <vulkan/vulkan.h>

#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "eidolith_lumen_lifecycle.hpp"
#include "eidolith_lumen_staging.hpp"

namespace eidolith::lumen {

class DirectVulkanRenderer final {
public:
    DirectVulkanRenderer() noexcept;
    ~DirectVulkanRenderer() noexcept;

    DirectVulkanRenderer(const DirectVulkanRenderer&) = delete;
    DirectVulkanRenderer& operator=(const DirectVulkanRenderer&) = delete;

    // Upload the source-resolution PrismaAtlas terrain RGBA8888 texture once (448x420).
    bool uploadTerrainAtlas(int32_t width, int32_t height, const uint8_t* rgba, int32_t byte_len) noexcept;
    // Upload the tailored Surveyor and Trail poses as a single RGBA8888 texture.
    bool uploadSurveyorAtlas(int32_t width, int32_t height, const uint8_t* rgba, int32_t byte_len) noexcept;
    // Upload the cached LUMEN UI glyph RGBA8888 atlas texture (linear-filtered alpha/color).
    bool uploadSceneAtlas(const uint8_t* rgba, int32_t byte_len) noexcept;
    bool uploadUiAtlas(int32_t width, int32_t height, const uint8_t* rgba, int32_t byte_len) noexcept;

    // Non-blocking UI-thread lifecycle commands (marshaled to detached worker thread).
    bool attachSurface(ANativeWindow* window, int32_t width, int32_t height) noexcept;
    bool resize(int32_t width, int32_t height) noexcept;
    void setPaused(bool paused) noexcept;
    // Non-blocking detach: advances epoch, revokes proof immediately, and signals worker.
    void detachSurface() noexcept;
    // Final, idempotent retirement. Signal only, never join on Android.
    void beginRetirement() noexcept;

    // Non-blocking UI-thread mailbox submit using exact Field camera transform, PrismaAtlas IDs,
    // and optional painter-ordered background/foreground/UI quad streams (16 floats + 1 uint flag per quad).
    // Returns true ONLY when a fresh VK_SUCCESS present is proven on the current generation & epoch.
    // When terrain_dirty / lights_dirty is false and cached dims match, callers may pass nullptr
    // to skip redundant JNI array pins/copies and reuse immutable cached snapshots.
    struct CachedLayers { bool terrain = false; bool light = false; };
    CachedLayers cachedLayers(int32_t cols, int32_t rows) const noexcept;
    bool renderFrame(
        int32_t cols,
        int32_t rows,
        const int16_t* terrain_ids,
        int32_t id_count,
        const uint8_t* light_levels,
        int32_t light_count,
        float origin_x,
        float origin_y,
        float tile_pitch_px,
        int32_t view_w,
        int32_t view_h,
        int32_t sky_top_argb,
        int32_t sky_horizon_argb,
        float daylight,
        const float* bg_quad_floats = nullptr,
        const int32_t* bg_quad_flags = nullptr,
        int32_t bg_quad_count = 0,
        const float* fg_quad_floats = nullptr,
        const int32_t* fg_quad_flags = nullptr,
        int32_t fg_quad_count = 0,
        bool terrain_dirty = true,
        bool lights_dirty = true) noexcept;

    bool isActive() const noexcept;
    bool hasSwapchain() const noexcept;
    uint64_t framesPresented() const noexcept;
    uint64_t swapchainRecreations() const noexcept;
    // Writes [proven(0/1), request_epoch, swapchain_generation, frames_presented].
    void proofSnapshot(uint64_t out[4], int64_t* costs = nullptr) const noexcept;
    // Returns latest completed GPU render-pass duration in microseconds, or -1 if unsupported/pending.
    int64_t lastGpuPassUs() const noexcept;
    std::string backendInfoJson() const;

private:
    struct WorkerState;
    std::shared_ptr<WorkerState> state_;
};

} // namespace eidolith::lumen
