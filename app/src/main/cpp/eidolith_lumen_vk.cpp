// SPDX-License-Identifier: Apache-2.0
#include "eidolith_lumen_vk.hpp"

#include <android/log.h>
#include <vulkan/vulkan_android.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <thread>

#define LUMEN_LOG_TAG "EIDOLITH-LUMEN"

namespace eidolith::lumen {

namespace {

// Must match core PrismaAtlas.kt byte-for-byte.
constexpr int32_t kTilePx = 24;
constexpr int32_t kAtlasPadding = 2;
constexpr int32_t kAtlasStride = kTilePx + kAtlasPadding * 2; // 28
constexpr int32_t kAtlasCols = 16;
constexpr int32_t kTerrainCount = 240;
constexpr int32_t kMaxColsRows = 128;
constexpr int32_t kMaxTiles = kMaxColsRows * kMaxColsRows;
constexpr uint64_t kFrameWaitTimeoutNs = 100'000'000ULL;    // 100 ms
constexpr uint64_t kTeardownWaitTimeoutNs = 250'000'000ULL; // 250 ms
constexpr uint32_t kDetachAckTimeoutMs = 20u;               // short non-blocking cap (no GPU drain)

// Matches Field.kt light gleam palette intensity scale (0..15).
inline float lightFactor(uint8_t intensity) noexcept {
    const uint8_t lvl = intensity & 0x0Fu;
    if (lvl == 0) return 0.34f;
    return 0.34f + (static_cast<float>(lvl) / 15.0f) * 0.66f;
}

inline uint8_t clampU8(int v) noexcept {
    return static_cast<uint8_t>(v < 0 ? 0 : (v > 255 ? 255 : v));
}

void transitionImage(
    VkCommandBuffer cmd,
    VkImage image,
    VkImageLayout old_layout,
    VkImageLayout new_layout,
    VkAccessFlags src_access,
    VkAccessFlags dst_access,
    VkPipelineStageFlags src_stage,
    VkPipelineStageFlags dst_stage) noexcept {
    VkImageMemoryBarrier barrier{};
    barrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    barrier.oldLayout = old_layout;
    barrier.newLayout = new_layout;
    barrier.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.image = image;
    barrier.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    barrier.subresourceRange.baseMipLevel = 0;
    barrier.subresourceRange.levelCount = 1;
    barrier.subresourceRange.baseArrayLayer = 0;
    barrier.subresourceRange.layerCount = 1;
    barrier.srcAccessMask = src_access;
    barrier.dstAccessMask = dst_access;
    vkCmdPipelineBarrier(cmd, src_stage, dst_stage, 0, 0, nullptr, 0, nullptr, 1, &barrier);
}

bool hasInstanceExt(const char* name) noexcept {
    uint32_t count = 0;
    if (vkEnumerateInstanceExtensionProperties(nullptr, &count, nullptr) != VK_SUCCESS || count == 0) {
        return false;
    }
    std::vector<VkExtensionProperties> exts(count);
    vkEnumerateInstanceExtensionProperties(nullptr, &count, exts.data());
    for (const auto& e : exts) {
        if (std::strcmp(e.extensionName, name) == 0) return true;
    }
    return false;
}

bool hasDeviceExt(VkPhysicalDevice pd, const char* name) noexcept {
    uint32_t count = 0;
    if (vkEnumerateDeviceExtensionProperties(pd, nullptr, &count, nullptr) != VK_SUCCESS || count == 0) {
        return false;
    }
    std::vector<VkExtensionProperties> exts(count);
    vkEnumerateDeviceExtensionProperties(pd, nullptr, &count, exts.data());
    for (const auto& e : exts) {
        if (std::strcmp(e.extensionName, name) == 0) return true;
    }
    return false;
}

} // namespace

struct DirectVulkanRenderer::WorkerState : std::enable_shared_from_this<DirectVulkanRenderer::WorkerState> {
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

    // Complete bundled generation: surface, native window, swapchain, semaphores, and fences
    // ALWAYS stay together until proven retired. Never free part of a quarantined generation.
    struct QuarantinedGeneration {
        VkSwapchainKHR swapchain{VK_NULL_HANDLE};
        VkSurfaceKHR surface{VK_NULL_HANDLE}; // owned if non-null
        ANativeWindow* window{nullptr};       // owned if non-null
        std::vector<VkSemaphore> semaphores;
        std::vector<VkFence> fences;
        std::vector<VkFence> retirement_fences; // subset that must ALL signal before reap
        bool has_unprovable_present{false};
    };

    struct AtlasData {
        int32_t width{0};
        int32_t height{0};
        std::vector<uint8_t> rgba;
        bool valid() const noexcept {
            return width > 0 && height > 0 &&
                   rgba.size() == static_cast<size_t>(width) * static_cast<size_t>(height) * 4u;
        }
    };

    struct PendingFrame {
        bool valid{false};
        uint64_t epoch{0};
        int32_t cols{0};
        int32_t rows{0};
        float origin_x{0.0f};
        float origin_y{0.0f};
        float tile_pitch_px{1.0f};
        int32_t view_w{1};
        int32_t view_h{1};
        int32_t sky_top_argb{0};
        int32_t sky_horizon_argb{0};
        float daylight{1.0f};
        std::vector<int16_t> terrain_ids;
        std::vector<uint8_t> light_levels;
    };

    // Shared mailbox state (protected by mu).
    mutable std::mutex mu;
    std::condition_variable cv;
    std::condition_variable cv_done;
    bool worker_started{false};
    bool shutdown_requested{false};

    uint64_t latest_epoch{1};

    bool has_pending_attach{false};
    ANativeWindow* pending_attach_window{nullptr};
    int32_t pending_attach_w{0};
    int32_t pending_attach_h{0};
    uint64_t pending_attach_epoch{0};

    bool has_pending_resize{false};
    int32_t pending_resize_w{0};
    int32_t pending_resize_h{0};
    uint64_t pending_resize_epoch{0};

    bool paused{false};
    bool has_pending_resume{false};
    uint64_t pending_resume_epoch{0};

    uint64_t detach_requested_seq{0};
    uint64_t detach_completed_seq{0};
    uint64_t detach_epoch{0};

    AtlasData pending_atlas{};
    bool has_pending_atlas{false};
    PendingFrame pending_frame{};

    // Published atomic snapshot for UI thread & diagnostics.
    std::atomic<bool> proven_active{false};
    std::atomic<bool> swapchain_ready{false};
    std::atomic<uint64_t> frames_presented{0};
    std::atomic<uint64_t> swapchain_recreations{0};
    std::string cached_backend_json{
        "{\"active_backend\":\"CANVAS_FALLBACK\",\"device_name\":\"unavailable\","
        "\"api_version\":\"0.0.0\",\"swapchain_ready\":false,\"proven_direct_vulkan\":false,"
        "\"swapchain_width\":0,\"swapchain_height\":0,\"frames_presented\":0,"
        "\"actual_presents_accepted\":0,\"frames_presented_this_gen\":0,"
        "\"display_timing_fps\":\"unmeasured\",\"swapchain_recreations\":0,"
        "\"surface_generation\":0,\"proven_generation\":0,\"request_epoch\":1,"
        "\"retirement_uncertain\":false,\"quarantine_overflow\":false,"
        "\"active_quarantined_generations\":0,\"present_fence_ext\":false,"
        "\"atlas_loaded\":false,\"quarantined_semaphores\":0,\"quarantined_retirements\":0,"
        "\"fallback_reason\":\"surface_not_attached\"}"};

    // Worker-thread-only state.
    StagingRing staging_ring{kStagingSlotCount};
    GenerationTracker lifecycle{};
    AtlasData atlas{};

    VkInstance instance{VK_NULL_HANDLE};
    VkPhysicalDevice phys_device{VK_NULL_HANDLE};
    VkDevice device{VK_NULL_HANDLE};
    VkQueue queue{VK_NULL_HANDLE};
    uint32_t queue_family{0};
    VkCommandPool cmd_pool{VK_NULL_HANDLE};
    bool has_surface_caps2{false};
    bool has_surface_maint1{false};
    bool use_present_fence{false};

    VkSurfaceKHR surface{VK_NULL_HANDLE};
    ANativeWindow* window{nullptr};
    VkSwapchainKHR swapchain{VK_NULL_HANDLE};
    VkFormat swapchain_format{VK_FORMAT_R8G8B8A8_UNORM};
    VkExtent2D swapchain_extent{0, 0};
    std::vector<SwapchainImageState> swapchain_images;
    std::vector<AcquireSemEntry> acquire_semaphores;
    std::vector<QuarantinedGeneration> quarantined_generations;
    FrameSlot slots[kStagingSlotCount]{};
    std::size_t frame_cursor{0};

    uint64_t snapshot_rev{1};
    uint32_t api_version{0};
    std::string device_name{"unavailable"};
    std::string fallback_reason{"surface_not_attached"};

    void ensureWorkerStarted() noexcept {
        if (worker_started) return;
        worker_started = true;
        auto self = shared_from_this();
        std::thread([self]() { self->workerLoop(); }).detach();
    }

    void publishStatus() noexcept {
        const bool proven = lifecycle.hasFreshVulkanProof();
        const bool ready = lifecycle.swapchainReady();
        proven_active.store(proven, std::memory_order_release);
        swapchain_ready.store(ready, std::memory_order_release);
        frames_presented.store(lifecycle.framesPresentedTotal(), std::memory_order_relaxed);

        char buf[1024];
        std::snprintf(
            buf, sizeof(buf),
            "{\"active_backend\":\"%s\",\"device_name\":\"%s\",\"api_version\":\"%u.%u.%u\","
            "\"swapchain_ready\":%s,\"proven_direct_vulkan\":%s,"
            "\"swapchain_width\":%u,\"swapchain_height\":%u,"
            "\"frames_presented\":%llu,\"actual_presents_accepted\":%llu,"
            "\"frames_presented_this_gen\":%llu,\"display_timing_fps\":\"unmeasured\","
            "\"swapchain_recreations\":%llu,"
            "\"surface_generation\":%llu,\"proven_generation\":%llu,"
            "\"request_epoch\":%llu,"
            "\"retirement_uncertain\":%s,\"quarantine_overflow\":%s,"
            "\"active_quarantined_generations\":%llu,\"present_fence_ext\":%s,"
            "\"atlas_loaded\":%s,"
            "\"quarantined_semaphores\":%llu,\"quarantined_retirements\":%llu,"
            "\"fallback_reason\":\"%s\"}",
            proven ? "DIRECT_VULKAN" : "CANVAS_FALLBACK",
            device_name.c_str(),
            VK_VERSION_MAJOR(api_version),
            VK_VERSION_MINOR(api_version),
            VK_VERSION_PATCH(api_version),
            ready ? "true" : "false",
            proven ? "true" : "false",
            swapchain_extent.width,
            swapchain_extent.height,
            static_cast<unsigned long long>(lifecycle.framesPresentedTotal()),
            static_cast<unsigned long long>(lifecycle.framesPresentedTotal()),
            static_cast<unsigned long long>(lifecycle.framesPresentedThisGen()),
            static_cast<unsigned long long>(swapchain_recreations.load(std::memory_order_relaxed)),
            static_cast<unsigned long long>(lifecycle.surfaceGeneration()),
            static_cast<unsigned long long>(lifecycle.provenGeneration()),
            static_cast<unsigned long long>(lifecycle.requestEpoch()),
            lifecycle.retirementUncertain() ? "true" : "false",
            lifecycle.quarantineOverflow() ? "true" : "false",
            static_cast<unsigned long long>(lifecycle.activeQuarantinedGenerations()),
            use_present_fence ? "true" : "false",
            atlas.valid() ? "true" : "false",
            static_cast<unsigned long long>(lifecycle.quarantinedSemaphores()),
            static_cast<unsigned long long>(lifecycle.quarantinedRetirements()),
            fallback_reason.c_str());
        std::lock_guard<std::mutex> lock(mu);
        cached_backend_json = buf;
    }

    uint32_t findMemoryType(uint32_t type_filter, VkMemoryPropertyFlags props) const noexcept {
        VkPhysicalDeviceMemoryProperties mem_props{};
        vkGetPhysicalDeviceMemoryProperties(phys_device, &mem_props);
        for (uint32_t i = 0; i < mem_props.memoryTypeCount; ++i) {
            if ((type_filter & (1u << i)) && ((mem_props.memoryTypes[i].propertyFlags & props) == props)) {
                return i;
            }
        }
        return UINT32_MAX;
    }

    int32_t pickFreeAcquireSemaphore() noexcept {
        for (size_t i = 0; i < acquire_semaphores.size(); ++i) {
            if (!acquire_semaphores[i].quarantined && !acquire_semaphores[i].in_flight_wait) {
                return static_cast<int32_t>(i);
            }
        }
        return -1;
    }

    void destroyQuarantinedEntry(QuarantinedGeneration& q) noexcept {
        if (device != VK_NULL_HANDLE) {
            for (VkSemaphore sem : q.semaphores) {
                if (sem != VK_NULL_HANDLE) vkDestroySemaphore(device, sem, nullptr);
            }
            for (VkFence f : q.fences) {
                if (f != VK_NULL_HANDLE) vkDestroyFence(device, f, nullptr);
            }
            if (q.swapchain != VK_NULL_HANDLE) vkDestroySwapchainKHR(device, q.swapchain, nullptr);
        }
        if (q.surface != VK_NULL_HANDLE && instance != VK_NULL_HANDLE) {
            vkDestroySurfaceKHR(instance, q.surface, nullptr);
        }
        if (q.window) {
            ANativeWindow_release(q.window);
        }
        q = QuarantinedGeneration{};
    }

    // Non-blocking reap of quarantined generations whose retirement fences have all signaled.
    void reapQuarantinedGenerations() noexcept {
        if (device == VK_NULL_HANDLE || quarantined_generations.empty()) return;
        size_t i = 0;
        while (i < quarantined_generations.size()) {
            auto& q = quarantined_generations[i];
            if (q.has_unprovable_present || q.retirement_fences.empty()) {
                ++i;
                continue;
            }
            bool all_done = true;
            for (VkFence f : q.retirement_fences) {
                if (f != VK_NULL_HANDLE && vkGetFenceStatus(device, f) != VK_SUCCESS) {
                    all_done = false;
                    break;
                }
            }
            if (all_done) {
                destroyQuarantinedEntry(q);
                quarantined_generations.erase(quarantined_generations.begin() + static_cast<ptrdiff_t>(i));
                lifecycle.onQuarantinedGenerationReaped();
            } else {
                ++i;
            }
        }
    }

    void pollPresentationRetirements() noexcept {
        if (!use_present_fence || device == VK_NULL_HANDLE) return;
        for (auto& img : swapchain_images) {
            if (img.present_fence_submitted && img.present_fence != VK_NULL_HANDLE) {
                if (vkGetFenceStatus(device, img.present_fence) == VK_SUCCESS) {
                    img.present_fence_submitted = false;
                    img.lifecycle.onPresentFenceSignaled();
                }
            }
        }
    }

    void destroySwapchainObjects(
        VkSwapchainKHR sw,
        std::vector<SwapchainImageState>& imgs,
        std::vector<AcquireSemEntry>& acqs) noexcept {
        if (device == VK_NULL_HANDLE) return;
        for (auto& img : imgs) {
            if (img.render_finished != VK_NULL_HANDLE) {
                vkDestroySemaphore(device, img.render_finished, nullptr);
                img.render_finished = VK_NULL_HANDLE;
            }
            if (img.present_fence != VK_NULL_HANDLE) {
                vkDestroyFence(device, img.present_fence, nullptr);
                img.present_fence = VK_NULL_HANDLE;
            }
        }
        imgs.clear();
        for (auto& a : acqs) {
            if (a.sem != VK_NULL_HANDLE) {
                vkDestroySemaphore(device, a.sem, nullptr);
                a.sem = VK_NULL_HANDLE;
            }
        }
        acqs.clear();
        if (sw != VK_NULL_HANDLE) {
            vkDestroySwapchainKHR(device, sw, nullptr);
        }
    }

    void destroySlotResources(FrameSlot& slot) noexcept {
        if (device == VK_NULL_HANDLE) return;
        if (slot.staging_mapped && slot.staging_mem != VK_NULL_HANDLE) {
            vkUnmapMemory(device, slot.staging_mem);
            slot.staging_mapped = nullptr;
        }
        if (slot.staging_buf != VK_NULL_HANDLE) {
            vkDestroyBuffer(device, slot.staging_buf, nullptr);
            slot.staging_buf = VK_NULL_HANDLE;
        }
        if (slot.staging_mem != VK_NULL_HANDLE) {
            vkFreeMemory(device, slot.staging_mem, nullptr);
            slot.staging_mem = VK_NULL_HANDLE;
        }
        if (slot.src_image != VK_NULL_HANDLE) {
            vkDestroyImage(device, slot.src_image, nullptr);
            slot.src_image = VK_NULL_HANDLE;
        }
        if (slot.src_mem != VK_NULL_HANDLE) {
            vkFreeMemory(device, slot.src_mem, nullptr);
            slot.src_mem = VK_NULL_HANDLE;
        }
        if (slot.in_flight != VK_NULL_HANDLE) {
            vkDestroyFence(device, slot.in_flight, nullptr);
            slot.in_flight = VK_NULL_HANDLE;
        }
        slot.staging_capacity = 0;
        slot.src_w = 0;
        slot.src_h = 0;
        slot.submit_in_flight = false;
        slot.submit_failed_after_reset = false;
        slot.acquire_sem_index = -1;
    }

    void destroyDeviceObjects() noexcept {
        if (device != VK_NULL_HANDLE) {
            // Worker thread only, after UI has already detached and exited.
            reapQuarantinedGenerations();
            // Do NOT blindly destroy quarantined generations with unprovable retirement;
            // only drain cleanly if no submit failed after reset.
            bool any_submit_failed = false;
            for (const auto& slot : slots) {
                if (slot.submit_failed_after_reset) any_submit_failed = true;
            }
            if (!any_submit_failed && !lifecycle.retirementUncertain()) {
                vkDeviceWaitIdle(device);
                for (auto& q : quarantined_generations) {
                    destroyQuarantinedEntry(q);
                }
                quarantined_generations.clear();
                for (auto& slot : slots) {
                    destroySlotResources(slot);
                }
                if (cmd_pool != VK_NULL_HANDLE) {
                    vkDestroyCommandPool(device, cmd_pool, nullptr);
                    cmd_pool = VK_NULL_HANDLE;
                }
                vkDestroyDevice(device, nullptr);
                device = VK_NULL_HANDLE;
            }
        }
        if (surface != VK_NULL_HANDLE && instance != VK_NULL_HANDLE &&
            !lifecycle.retirementUncertain()) {
            vkDestroySurfaceKHR(instance, surface, nullptr);
            surface = VK_NULL_HANDLE;
        }
        if (instance != VK_NULL_HANDLE && device == VK_NULL_HANDLE) {
            vkDestroyInstance(instance, nullptr);
            instance = VK_NULL_HANDLE;
        }
        if (window && !lifecycle.retirementUncertain()) {
            ANativeWindow_release(window);
            window = nullptr;
        }
    }

    bool ensureDevice() noexcept {
        if (device != VK_NULL_HANDLE) return true;

        // Validate mandatory instance extensions before vkCreateInstance.
        if (!hasInstanceExt(VK_KHR_SURFACE_EXTENSION_NAME) ||
            !hasInstanceExt(VK_KHR_ANDROID_SURFACE_EXTENSION_NAME)) {
            fallback_reason = "missing_required_surface_extensions";
            return false;
        }

        // Optional maintenance1 dependency chain: requires VK_KHR_get_surface_capabilities2.
        has_surface_caps2 = hasInstanceExt(VK_KHR_GET_SURFACE_CAPABILITIES_2_EXTENSION_NAME);
        has_surface_maint1 = has_surface_caps2 && hasInstanceExt(VK_EXT_SURFACE_MAINTENANCE_1_EXTENSION_NAME);

        std::vector<const char*> inst_exts = {
            VK_KHR_SURFACE_EXTENSION_NAME,
            VK_KHR_ANDROID_SURFACE_EXTENSION_NAME,
        };
        if (has_surface_maint1) {
            inst_exts.push_back(VK_KHR_GET_SURFACE_CAPABILITIES_2_EXTENSION_NAME);
            inst_exts.push_back(VK_EXT_SURFACE_MAINTENANCE_1_EXTENSION_NAME);
        }

        VkApplicationInfo app_info{};
        app_info.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
        app_info.pApplicationName = "Vesperwake-EIDOLITH";
        app_info.applicationVersion = VK_MAKE_VERSION(0, 0, 3);
        app_info.pEngineName = "EIDOLITH-LUMEN";
        app_info.engineVersion = VK_MAKE_VERSION(2, 2, 0);
        app_info.apiVersion = VK_API_VERSION_1_1;

        VkInstanceCreateInfo inst_ci{};
        inst_ci.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
        inst_ci.pApplicationInfo = &app_info;
        inst_ci.enabledExtensionCount = static_cast<uint32_t>(inst_exts.size());
        inst_ci.ppEnabledExtensionNames = inst_exts.data();

        if (vkCreateInstance(&inst_ci, nullptr, &instance) != VK_SUCCESS) {
            fallback_reason = "vkCreateInstance_failed";
            return false;
        }

        uint32_t dev_count = 0;
        if (vkEnumeratePhysicalDevices(instance, &dev_count, nullptr) != VK_SUCCESS || dev_count == 0) {
            fallback_reason = "no_vulkan_physical_device";
            return false;
        }
        std::vector<VkPhysicalDevice> devices(dev_count);
        vkEnumeratePhysicalDevices(instance, &dev_count, devices.data());
        phys_device = devices[0];

        VkPhysicalDeviceProperties props{};
        vkGetPhysicalDeviceProperties(phys_device, &props);
        device_name = props.deviceName;
        api_version = props.apiVersion;

        // Validate mandatory device extension before vkCreateDevice.
        if (!hasDeviceExt(phys_device, VK_KHR_SWAPCHAIN_EXTENSION_NAME)) {
            fallback_reason = "missing_vk_khr_swapchain";
            return false;
        }

        uint32_t qf_count = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(phys_device, &qf_count, nullptr);
        std::vector<VkQueueFamilyProperties> qfs(qf_count);
        vkGetPhysicalDeviceQueueFamilyProperties(phys_device, &qf_count, qfs.data());
        bool found = false;
        for (uint32_t i = 0; i < qf_count; ++i) {
            if ((qfs[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) &&
                (qfs[i].queueFlags & VK_QUEUE_TRANSFER_BIT)) {
                queue_family = i;
                found = true;
                break;
            }
        }
        if (!found) {
            fallback_reason = "no_graphics_transfer_queue";
            return false;
        }

        bool enable_swap_maint1 = false;
        VkPhysicalDeviceSwapchainMaintenance1FeaturesEXT sm1_features{};
        sm1_features.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SWAPCHAIN_MAINTENANCE_1_FEATURES_EXT;
        if (has_surface_maint1 && hasDeviceExt(phys_device, VK_EXT_SWAPCHAIN_MAINTENANCE_1_EXTENSION_NAME)) {
            auto get_features2 = reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures2>(
                vkGetInstanceProcAddr(instance, "vkGetPhysicalDeviceFeatures2"));
            if (!get_features2) {
                get_features2 = reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures2>(
                    vkGetInstanceProcAddr(instance, "vkGetPhysicalDeviceFeatures2KHR"));
            }
            if (get_features2) {
                VkPhysicalDeviceFeatures2 f2{};
                f2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
                f2.pNext = &sm1_features;
                get_features2(phys_device, &f2);
                if (sm1_features.swapchainMaintenance1 == VK_TRUE) {
                    enable_swap_maint1 = true;
                }
            }
        }

        std::vector<const char*> dev_exts = {VK_KHR_SWAPCHAIN_EXTENSION_NAME};
        if (enable_swap_maint1) {
            dev_exts.push_back(VK_EXT_SWAPCHAIN_MAINTENANCE_1_EXTENSION_NAME);
        }

        const float prio = 1.0f;
        VkDeviceQueueCreateInfo qci{};
        qci.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
        qci.queueFamilyIndex = queue_family;
        qci.queueCount = 1;
        qci.pQueuePriorities = &prio;

        VkDeviceCreateInfo dci{};
        dci.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
        dci.pNext = enable_swap_maint1 ? &sm1_features : nullptr;
        dci.queueCreateInfoCount = 1;
        dci.pQueueCreateInfos = &qci;
        dci.enabledExtensionCount = static_cast<uint32_t>(dev_exts.size());
        dci.ppEnabledExtensionNames = dev_exts.data();

        if (vkCreateDevice(phys_device, &dci, nullptr, &device) != VK_SUCCESS) {
            fallback_reason = "vkCreateDevice_failed";
            return false;
        }
        use_present_fence = enable_swap_maint1;
        vkGetDeviceQueue(device, queue_family, 0, &queue);

        VkCommandPoolCreateInfo pci{};
        pci.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        pci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        pci.queueFamilyIndex = queue_family;
        if (vkCreateCommandPool(device, &pci, nullptr, &cmd_pool) != VK_SUCCESS) {
            fallback_reason = "vkCreateCommandPool_failed";
            return false;
        }

        for (auto& slot : slots) {
            VkCommandBufferAllocateInfo cbai{};
            cbai.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
            cbai.commandPool = cmd_pool;
            cbai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
            cbai.commandBufferCount = 1;
            if (vkAllocateCommandBuffers(device, &cbai, &slot.cmd) != VK_SUCCESS) {
                fallback_reason = "vkAllocateCommandBuffers_failed";
                return false;
            }
            VkFenceCreateInfo fci{};
            fci.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
            fci.flags = VK_FENCE_CREATE_SIGNALED_BIT;
            if (vkCreateFence(device, &fci, nullptr, &slot.in_flight) != VK_SUCCESS) {
                fallback_reason = "vkCreateSync_failed";
                return false;
            }
        }

        __android_log_print(ANDROID_LOG_INFO, LUMEN_LOG_TAG,
                            "LUMEN Direct Vulkan ready on %s (API %u.%u.%u, present_fence=%s)",
                            device_name.c_str(),
                            VK_VERSION_MAJOR(api_version),
                            VK_VERSION_MINOR(api_version),
                            VK_VERSION_PATCH(api_version),
                            use_present_fence ? "enabled" : "reacquire_fallback");
        return true;
    }

    bool createSwapchain(int32_t width, int32_t height, uint64_t generation, VkSwapchainKHR old_swapchain) noexcept {
        VkSurfaceCapabilitiesKHR caps{};
        if (vkGetPhysicalDeviceSurfaceCapabilitiesKHR(phys_device, surface, &caps) != VK_SUCCESS) {
            fallback_reason = "surface_caps_failed";
            return false;
        }
        VkExtent2D extent{};
        if (caps.currentExtent.width != UINT32_MAX && caps.currentExtent.height != UINT32_MAX) {
            extent = caps.currentExtent;
        } else {
            extent.width = std::clamp(static_cast<uint32_t>(std::max(1, width)), caps.minImageExtent.width, caps.maxImageExtent.width);
            extent.height = std::clamp(static_cast<uint32_t>(std::max(1, height)), caps.minImageExtent.height, caps.maxImageExtent.height);
        }

        uint32_t fmt_count = 0;
        vkGetPhysicalDeviceSurfaceFormatsKHR(phys_device, surface, &fmt_count, nullptr);
        if (fmt_count == 0) {
            fallback_reason = "no_surface_formats";
            return false;
        }
        std::vector<VkSurfaceFormatKHR> formats(fmt_count);
        vkGetPhysicalDeviceSurfaceFormatsKHR(phys_device, surface, &fmt_count, formats.data());
        VkSurfaceFormatKHR chosen = formats[0];
        for (const auto& f : formats) {
            if (f.format == VK_FORMAT_R8G8B8A8_UNORM && f.colorSpace == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR) {
                chosen = f;
                break;
            }
        }

        uint32_t img_count = caps.minImageCount + 1;
        if (caps.maxImageCount > 0 && img_count > caps.maxImageCount) {
            img_count = caps.maxImageCount;
        }

        VkImageUsageFlags usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
        if (caps.supportedUsageFlags & VK_IMAGE_USAGE_TRANSFER_DST_BIT) {
            usage |= VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        } else {
            fallback_reason = "swapchain_missing_transfer_dst";
            return false;
        }

        VkSwapchainCreateInfoKHR swci{};
        swci.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;
        swci.surface = surface;
        swci.minImageCount = img_count;
        swci.imageFormat = chosen.format;
        swci.imageColorSpace = chosen.colorSpace;
        swci.imageExtent = extent;
        swci.imageArrayLayers = 1;
        swci.imageUsage = usage;
        swci.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE;
        swci.preTransform = caps.currentTransform;
        swci.compositeAlpha = (caps.supportedCompositeAlpha & VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR)
            ? VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR
            : VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR;
        swci.presentMode = VK_PRESENT_MODE_FIFO_KHR;
        swci.clipped = VK_TRUE;
        swci.oldSwapchain = old_swapchain;

        VkSwapchainKHR new_sw = VK_NULL_HANDLE;
        if (vkCreateSwapchainKHR(device, &swci, nullptr, &new_sw) != VK_SUCCESS) {
            fallback_reason = "vkCreateSwapchainKHR_failed";
            return false;
        }

        uint32_t sc_count = 0;
        vkGetSwapchainImagesKHR(device, new_sw, &sc_count, nullptr);
        std::vector<VkImage> raw_imgs(sc_count);
        vkGetSwapchainImagesKHR(device, new_sw, &sc_count, raw_imgs.data());

        std::vector<SwapchainImageState> img_states(sc_count);
        VkSemaphoreCreateInfo sci{};
        sci.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        VkFenceCreateInfo fci{};
        fci.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        fci.flags = VK_FENCE_CREATE_SIGNALED_BIT;

        for (uint32_t i = 0; i < sc_count; ++i) {
            img_states[i].image = raw_imgs[i];
            img_states[i].lifecycle.resetForGeneration(generation);
            if (vkCreateSemaphore(device, &sci, nullptr, &img_states[i].render_finished) != VK_SUCCESS) {
                fallback_reason = "vkCreatePresentSemaphore_failed";
                std::vector<AcquireSemEntry> empty_acq;
                destroySwapchainObjects(new_sw, img_states, empty_acq);
                return false;
            }
            if (use_present_fence) {
                if (vkCreateFence(device, &fci, nullptr, &img_states[i].present_fence) != VK_SUCCESS) {
                    fallback_reason = "vkCreatePresentFence_failed";
                    std::vector<AcquireSemEntry> empty_acq;
                    destroySwapchainObjects(new_sw, img_states, empty_acq);
                    return false;
                }
            }
        }

        const uint32_t acq_count = sc_count + 2;
        std::vector<AcquireSemEntry> acq_sems(acq_count);
        for (uint32_t i = 0; i < acq_count; ++i) {
            if (vkCreateSemaphore(device, &sci, nullptr, &acq_sems[i].sem) != VK_SUCCESS) {
                fallback_reason = "vkCreateAcquireSemaphore_failed";
                destroySwapchainObjects(new_sw, img_states, acq_sems);
                return false;
            }
        }

        swapchain = new_sw;
        swapchain_format = chosen.format;
        swapchain_extent = extent;
        swapchain_images = std::move(img_states);
        acquire_semaphores = std::move(acq_sems);
        swapchain_recreations.fetch_add(1, std::memory_order_relaxed);
        return true;
    }

    // Bundles surface + window + swapchain + sync objects together when quarantining.
    bool retireCurrentSwapchain(bool is_detach, bool keep_old_for_recreate, VkSwapchainKHR* out_old) noexcept {
        if (out_old) *out_old = VK_NULL_HANDLE;
        if (swapchain == VK_NULL_HANDLE || device == VK_NULL_HANDLE) return true;

        staging_ring.invalidateGeneration(is_detach ? InvalidationReason::SurfaceLost : InvalidationReason::LifecycleReset);

        bool all_submit_safe = true;
        for (auto& slot : slots) {
            if (slot.submit_failed_after_reset) {
                all_submit_safe = false;
                continue;
            }
            if (slot.submit_in_flight && slot.in_flight != VK_NULL_HANDLE) {
                if (vkWaitForFences(device, 1, &slot.in_flight, VK_TRUE, kTeardownWaitTimeoutNs) != VK_SUCCESS) {
                    all_submit_safe = false;
                } else {
                    slot.submit_in_flight = false;
                    if (slot.acquire_sem_index >= 0 &&
                        static_cast<size_t>(slot.acquire_sem_index) < acquire_semaphores.size()) {
                        acquire_semaphores[slot.acquire_sem_index].in_flight_wait = false;
                    }
                    slot.acquire_sem_index = -1;
                }
            }
        }

        bool all_present_retired = true;
        bool has_unprovable = false;
        std::vector<VkFence> pending_retire_fences;
        for (auto& img : swapchain_images) {
            if (img.present_fence_submitted && img.present_fence != VK_NULL_HANDLE) {
                if (vkWaitForFences(device, 1, &img.present_fence, VK_TRUE, kTeardownWaitTimeoutNs) != VK_SUCCESS) {
                    all_present_retired = false;
                    pending_retire_fences.push_back(img.present_fence);
                } else {
                    img.present_fence_submitted = false;
                    img.lifecycle.onPresentFenceSignaled();
                }
            } else if (img.lifecycle.present_pending) {
                all_present_retired = false;
                has_unprovable = true;
            }
        }

        if (all_submit_safe && all_present_retired) {
            for (auto& slot : slots) {
                if (slot.has_submitted) {
                    staging_ring.releaseQuarantinedSlot(QuarantineWitness::fromLease(slot.active_lease));
                    slot.has_submitted = false;
                }
            }
            destroySwapchainObjects(swapchain, swapchain_images, acquire_semaphores);
            swapchain = VK_NULL_HANDLE;
            return true;
        }

        // Complete generation bundle: keep swapchain, surface (on detach), window (on detach),
        // semaphores, and fences TOGETHER so nothing in flight is partially freed.
        QuarantinedGeneration q{};
        q.swapchain = swapchain;
        swapchain = VK_NULL_HANDLE;
        q.has_unprovable_present = has_unprovable || !all_submit_safe;
        q.retirement_fences = std::move(pending_retire_fences);
        if (is_detach) {
            q.surface = surface;
            surface = VK_NULL_HANDLE;
            q.window = window;
            window = nullptr;
        }
        for (auto& img : swapchain_images) {
            if (img.render_finished != VK_NULL_HANDLE) q.semaphores.push_back(img.render_finished);
            if (img.present_fence != VK_NULL_HANDLE) q.fences.push_back(img.present_fence);
        }
        for (auto& a : acquire_semaphores) {
            if (a.sem != VK_NULL_HANDLE) q.semaphores.push_back(a.sem);
        }
        swapchain_images.clear();
        acquire_semaphores.clear();

        if (all_submit_safe && keep_old_for_recreate && !use_present_fence && out_old) {
            *out_old = q.swapchain;
        }
        quarantined_generations.push_back(std::move(q));
        if (!lifecycle.recordQuarantinedRetirement()) {
            fallback_reason = "quarantine_cap_exceeded_fail_closed";
            return false;
        }
        if (all_submit_safe && keep_old_for_recreate && !use_present_fence && out_old) {
            // Live resize passed oldSwapchain to driver; keep fail-closed unless maintenance1 proves retirement.
            fallback_reason = "retirement_uncertain_no_present_fence";
            return false;
        }
        fallback_reason = "retirement_uncertain_fail_closed";
        return false;
    }

    bool ensureSlotResources(FrameSlot& slot, int32_t w, int32_t h) noexcept {
        const VkDeviceSize needed = static_cast<VkDeviceSize>(w) * static_cast<VkDeviceSize>(h) * 4u;
        if (slot.src_w == w && slot.src_h == h && slot.staging_capacity >= needed &&
            slot.staging_buf != VK_NULL_HANDLE && slot.src_image != VK_NULL_HANDLE) {
            return true;
        }
        if (slot.staging_mapped && slot.staging_mem != VK_NULL_HANDLE) {
            vkUnmapMemory(device, slot.staging_mem);
            slot.staging_mapped = nullptr;
        }
        if (slot.staging_buf != VK_NULL_HANDLE) vkDestroyBuffer(device, slot.staging_buf, nullptr);
        if (slot.staging_mem != VK_NULL_HANDLE) vkFreeMemory(device, slot.staging_mem, nullptr);
        if (slot.src_image != VK_NULL_HANDLE) vkDestroyImage(device, slot.src_image, nullptr);
        if (slot.src_mem != VK_NULL_HANDLE) vkFreeMemory(device, slot.src_mem, nullptr);
        slot.staging_buf = VK_NULL_HANDLE;
        slot.staging_mem = VK_NULL_HANDLE;
        slot.src_image = VK_NULL_HANDLE;
        slot.src_mem = VK_NULL_HANDLE;

        VkBufferCreateInfo bci{};
        bci.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
        bci.size = needed;
        bci.usage = VK_BUFFER_USAGE_TRANSFER_SRC_BIT;
        bci.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        if (vkCreateBuffer(device, &bci, nullptr, &slot.staging_buf) != VK_SUCCESS) return false;

        VkMemoryRequirements req{};
        vkGetBufferMemoryRequirements(device, slot.staging_buf, &req);
        const uint32_t mt = findMemoryType(
            req.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        if (mt == UINT32_MAX) return false;

        VkMemoryAllocateInfo mai{};
        mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        mai.allocationSize = req.size;
        mai.memoryTypeIndex = mt;
        if (vkAllocateMemory(device, &mai, nullptr, &slot.staging_mem) != VK_SUCCESS) return false;
        if (vkBindBufferMemory(device, slot.staging_buf, slot.staging_mem, 0) != VK_SUCCESS) return false;
        if (vkMapMemory(device, slot.staging_mem, 0, needed, 0, &slot.staging_mapped) != VK_SUCCESS) return false;
        slot.staging_capacity = needed;

        VkImageCreateInfo ici{};
        ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
        ici.imageType = VK_IMAGE_TYPE_2D;
        ici.format = VK_FORMAT_R8G8B8A8_UNORM;
        ici.extent = {static_cast<uint32_t>(w), static_cast<uint32_t>(h), 1};
        ici.mipLevels = 1;
        ici.arrayLayers = 1;
        ici.samples = VK_SAMPLE_COUNT_1_BIT;
        ici.tiling = VK_IMAGE_TILING_OPTIMAL;
        ici.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
        ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        if (vkCreateImage(device, &ici, nullptr, &slot.src_image) != VK_SUCCESS) return false;

        VkMemoryRequirements ireq{};
        vkGetImageMemoryRequirements(device, slot.src_image, &ireq);
        const uint32_t imt = findMemoryType(ireq.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (imt == UINT32_MAX) return false;

        VkMemoryAllocateInfo imai{};
        imai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        imai.allocationSize = ireq.size;
        imai.memoryTypeIndex = imt;
        if (vkAllocateMemory(device, &imai, nullptr, &slot.src_mem) != VK_SUCCESS) return false;
        if (vkBindImageMemory(device, slot.src_image, slot.src_mem, 0) != VK_SUCCESS) return false;
        slot.src_w = w;
        slot.src_h = h;
        return true;
    }

    // Rasterize exact PrismaAtlas 24x24 tiles + sky gradient + cave lighting into staging RGBA.
    // ZERO hero marker drawn here — Field owns Surveyor animation, equipment, reticle, and HUD.
    void rasterizePrismaAtlasTiles(uint8_t* rgba, const PendingFrame& frame) const noexcept {
        const int32_t cols = frame.cols;
        const int32_t rows = frame.rows;
        const int32_t dst_w = cols * kTilePx;
        const float day = std::clamp(frame.daylight, 0.0f, 1.0f);

        const float top_r = static_cast<float>((frame.sky_top_argb >> 16) & 0xFF);
        const float top_g = static_cast<float>((frame.sky_top_argb >> 8) & 0xFF);
        const float top_b = static_cast<float>(frame.sky_top_argb & 0xFF);
        const float hor_r = static_cast<float>((frame.sky_horizon_argb >> 16) & 0xFF);
        const float hor_g = static_cast<float>((frame.sky_horizon_argb >> 8) & 0xFF);
        const float hor_b = static_cast<float>(frame.sky_horizon_argb & 0xFF);
        const float tint_a = (25.0f + 96.0f * (1.0f - day)) / 255.0f;

        const bool have_atlas = atlas.valid();

        for (int32_t r = 0; r < rows; ++r) {
            const float t = static_cast<float>(r) / static_cast<float>(std::max(1, rows - 1));
            const float br = (top_r + (hor_r - top_r) * t) * (1.0f - tint_a) + 10.0f * tint_a;
            const float bg = (top_g + (hor_g - top_g) * t) * (1.0f - tint_a) + 7.0f * tint_a;
            const float bb = (top_b + (hor_b - top_b) * t) * (1.0f - tint_a) + 29.0f * tint_a;
            const uint8_t sky_r = clampU8(static_cast<int>(br));
            const uint8_t sky_g = clampU8(static_cast<int>(bg));
            const uint8_t sky_b = clampU8(static_cast<int>(bb));

            for (int32_t c = 0; c < cols; ++c) {
                const size_t cell_idx = static_cast<size_t>(r) * static_cast<size_t>(cols) + static_cast<size_t>(c);
                const int16_t tid = (cell_idx < frame.terrain_ids.size()) ? frame.terrain_ids[cell_idx] : -1;
                const uint8_t lbyte = (cell_idx < frame.light_levels.size()) ? frame.light_levels[cell_idx] : 0;
                const bool deep_air = (lbyte & 0x80u) != 0;
                const uint8_t light_lvl = lbyte & 0x0Fu;

                if (tid < 0 || tid >= kTerrainCount || !have_atlas) {
                    // Air (blend deep cavern backdrop 0xc0161029 for wy > 13, plus faint glow if lit).
                    uint8_t ar = sky_r, ag = sky_g, ab = sky_b;
                    if (deep_air) {
                        ar = clampU8(static_cast<int>(ar * 0.25f + 22.0f * 0.75f));
                        ag = clampU8(static_cast<int>(ag * 0.25f + 16.0f * 0.75f));
                        ab = clampU8(static_cast<int>(ab * 0.25f + 41.0f * 0.75f));
                    }
                    if (light_lvl > 0) {
                        const float ga = (static_cast<float>(light_lvl) / 15.0f) * 0.28f;
                        ar = clampU8(static_cast<int>(ar * (1.0f - ga) + 255.0f * ga));
                        ag = clampU8(static_cast<int>(ag * (1.0f - ga) + 218.0f * ga));
                        ab = clampU8(static_cast<int>(ab * (1.0f - ga) + 150.0f * ga));
                    }
                    for (int32_t py = 0; py < kTilePx; ++py) {
                        uint8_t* dst = rgba + ((static_cast<size_t>(r) * kTilePx + py) * dst_w +
                                               static_cast<size_t>(c) * kTilePx) * 4u;
                        for (int32_t px = 0; px < kTilePx; ++px) {
                            dst[px * 4u + 0] = ar;
                            dst[px * 4u + 1] = ag;
                            dst[px * 4u + 2] = ab;
                            dst[px * 4u + 3] = 255;
                        }
                    }
                    continue;
                }

                // Exact PrismaAtlas.terrain(tid) coordinates.
                const int32_t src_x0 = (tid % kAtlasCols) * kAtlasStride + kAtlasPadding;
                const int32_t src_y0 = (tid / kAtlasCols) * kAtlasStride + kAtlasPadding;
                const bool is_lumen = (tid >= 3 * 48 && tid < 4 * 48);
                const float mul = is_lumen ? 1.0f : lightFactor(light_lvl);

                for (int32_t py = 0; py < kTilePx; ++py) {
                    const uint8_t* src = atlas.rgba.data() +
                        ((static_cast<size_t>(src_y0 + py) * atlas.width) + src_x0) * 4u;
                    uint8_t* dst = rgba + ((static_cast<size_t>(r) * kTilePx + py) * dst_w +
                                           static_cast<size_t>(c) * kTilePx) * 4u;
                    for (int32_t px = 0; px < kTilePx; ++px) {
                        const uint8_t sa = src[px * 4u + 3];
                        if (sa == 255) {
                            dst[px * 4u + 0] = clampU8(static_cast<int>(src[px * 4u + 0] * mul));
                            dst[px * 4u + 1] = clampU8(static_cast<int>(src[px * 4u + 1] * mul));
                            dst[px * 4u + 2] = clampU8(static_cast<int>(src[px * 4u + 2] * mul));
                            dst[px * 4u + 3] = 255;
                        } else if (sa == 0) {
                            dst[px * 4u + 0] = sky_r;
                            dst[px * 4u + 1] = sky_g;
                            dst[px * 4u + 2] = sky_b;
                            dst[px * 4u + 3] = 255;
                        } else {
                            const float af = static_cast<float>(sa) / 255.0f;
                            dst[px * 4u + 0] = clampU8(static_cast<int>(src[px * 4u + 0] * mul * af + sky_r * (1.0f - af)));
                            dst[px * 4u + 1] = clampU8(static_cast<int>(src[px * 4u + 1] * mul * af + sky_g * (1.0f - af)));
                            dst[px * 4u + 2] = clampU8(static_cast<int>(src[px * 4u + 2] * mul * af + sky_b * (1.0f - af)));
                            dst[px * 4u + 3] = 255;
                        }
                    }
                }
            }
        }
    }

    void workerRenderFrame(const PendingFrame& frame) noexcept {
        if (frame.epoch != lifecycle.requestEpoch()) {
            // Stale frame from an earlier pause/resize/detach epoch.
            return;
        }
        if (!lifecycle.swapchainReady() || lifecycle.retirementUncertain() ||
            lifecycle.quarantineOverflow() || swapchain == VK_NULL_HANDLE ||
            frame.cols <= 0 || frame.rows <= 0 || frame.tile_pitch_px <= 0.0f) {
            return;
        }
        if (!atlas.valid()) {
            fallback_reason = "awaiting_terrain_atlas";
            return;
        }

        pollPresentationRetirements();
        reapQuarantinedGenerations();

        auto& slot = slots[frame_cursor];
        if (slot.submit_failed_after_reset) {
            lifecycle.invalidateGeneration(true);
            fallback_reason = "submit_failed_after_reset_fail_closed";
            return;
        }

        if (slot.submit_in_flight) {
            VkResult wait_res = vkWaitForFences(device, 1, &slot.in_flight, VK_TRUE, kFrameWaitTimeoutNs);
            if (wait_res == VK_TIMEOUT) return;
            if (wait_res != VK_SUCCESS) {
                lifecycle.onAcquireOrSubmitFailed();
                fallback_reason = "vkWaitForFences_failed";
                return;
            }
            slot.submit_in_flight = false;
            if (slot.acquire_sem_index >= 0 &&
                static_cast<size_t>(slot.acquire_sem_index) < acquire_semaphores.size()) {
                acquire_semaphores[slot.acquire_sem_index].in_flight_wait = false;
            }
            slot.acquire_sem_index = -1;
            if (slot.has_submitted) {
                staging_ring.markGpuFenceSignaled(slot.active_lease);
                staging_ring.markPresentationReleased(slot.active_lease);
                slot.has_submitted = false;
            }
        }

        const int32_t acq_idx = pickFreeAcquireSemaphore();
        if (acq_idx < 0) {
            lifecycle.onAcquireOrSubmitFailed();
            fallback_reason = "no_free_acquire_semaphore";
            return;
        }
        VkSemaphore acq_sem = acquire_semaphores[acq_idx].sem;

        BufferLease lease{};
        if (staging_ring.tryAcquire(++snapshot_rev, reinterpret_cast<uint64_t>(&slot), 1, lease) != AcquireResult::Acquired) {
            return;
        }

        const int32_t src_w = frame.cols * kTilePx;
        const int32_t src_h = frame.rows * kTilePx;
        if (!ensureSlotResources(slot, src_w, src_h)) {
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.onAcquireOrSubmitFailed();
            fallback_reason = "slot_resource_alloc_failed";
            return;
        }

        rasterizePrismaAtlasTiles(static_cast<uint8_t*>(slot.staging_mapped), frame);

        uint32_t img_idx = 0;
        VkResult acq = vkAcquireNextImageKHR(device, swapchain, kFrameWaitTimeoutNs, acq_sem, VK_NULL_HANDLE, &img_idx);
        if (acq == VK_TIMEOUT || acq == VK_NOT_READY) {
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            return;
        }
        if (acq == VK_ERROR_OUT_OF_DATE_KHR) {
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.onAcquireOrSubmitFailed();
            const uint64_t gen = lifecycle.beginGeneration();
            VkSwapchainKHR old_sw = VK_NULL_HANDLE;
            if (retireCurrentSwapchain(false, true, &old_sw) &&
                !lifecycle.retirementUncertain() &&
                createSwapchain(static_cast<int32_t>(swapchain_extent.width),
                                static_cast<int32_t>(swapchain_extent.height),
                                gen, old_sw)) {
                lifecycle.markSwapchainReady();
                fallback_reason = "awaiting_fresh_present_proof_after_out_of_date";
            }
            return;
        }
        if (acq != VK_SUCCESS && acq != VK_SUBOPTIMAL_KHR) {
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.onAcquireOrSubmitFailed();
            fallback_reason = "vkAcquireNextImageKHR_failed";
            return;
        }

        if (img_idx >= swapchain_images.size()) {
            acquire_semaphores[acq_idx].quarantined = true;
            lifecycle.recordQuarantinedSemaphore();
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.invalidateGeneration(true);
            fallback_reason = "swapchain_image_index_oob_fail_closed";
            return;
        }

        auto& img = swapchain_images[img_idx];
        img.lifecycle.onAcquired(lifecycle.surfaceGeneration());

        if (!img.lifecycle.canReusePresentSemaphore()) {
            if (img.present_fence_submitted && img.present_fence != VK_NULL_HANDLE) {
                if (vkWaitForFences(device, 1, &img.present_fence, VK_TRUE, kFrameWaitTimeoutNs) != VK_SUCCESS) {
                    acquire_semaphores[acq_idx].quarantined = true;
                    lifecycle.recordQuarantinedSemaphore();
                    staging_ring.markGpuFenceSignaled(lease);
                    staging_ring.markPresentationReleased(lease);
                    lifecycle.invalidateGeneration(true);
                    fallback_reason = "present_fence_timeout_fail_closed";
                    return;
                }
                img.present_fence_submitted = false;
                img.lifecycle.onPresentFenceSignaled();
            }
            if (img.lifecycle.shouldWaitOnSubmitFence() && img.last_submit_fence != VK_NULL_HANDLE) {
                if (vkWaitForFences(device, 1, &img.last_submit_fence, VK_TRUE, kFrameWaitTimeoutNs) != VK_SUCCESS) {
                    acquire_semaphores[acq_idx].quarantined = true;
                    lifecycle.recordQuarantinedSemaphore();
                    staging_ring.markGpuFenceSignaled(lease);
                    staging_ring.markPresentationReleased(lease);
                    lifecycle.invalidateGeneration(true);
                    fallback_reason = "image_submit_fence_timeout_fail_closed";
                    return;
                }
                img.lifecycle.onSubmitFenceSignaled();
            }
            if (!img.lifecycle.canReusePresentSemaphore()) {
                acquire_semaphores[acq_idx].quarantined = true;
                lifecycle.recordQuarantinedSemaphore();
                staging_ring.markGpuFenceSignaled(lease);
                staging_ring.markPresentationReleased(lease);
                fallback_reason = "present_semaphore_not_retired";
                return;
            }
        }

        if (vkResetFences(device, 1, &slot.in_flight) != VK_SUCCESS ||
            vkResetCommandBuffer(slot.cmd, 0) != VK_SUCCESS) {
            if (img.lifecycle.onAbortedBeforeSubmit()) {
                acquire_semaphores[acq_idx].quarantined = true;
                lifecycle.recordQuarantinedSemaphore();
            }
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.onAcquireOrSubmitFailed();
            fallback_reason = "vkReset_failed";
            return;
        }
        img.lifecycle.onFenceReset();

        VkCommandBufferBeginInfo bi{};
        bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
        bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        if (vkBeginCommandBuffer(slot.cmd, &bi) != VK_SUCCESS) {
            if (img.lifecycle.onAbortedBeforeSubmit()) {
                acquire_semaphores[acq_idx].quarantined = true;
                lifecycle.recordQuarantinedSemaphore();
            }
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.onAcquireOrSubmitFailed();
            fallback_reason = "vkBeginCommandBuffer_failed";
            return;
        }

        transitionImage(slot.cmd, slot.src_image,
                        VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                        0, VK_ACCESS_TRANSFER_WRITE_BIT,
                        VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);

        VkBufferImageCopy region{};
        region.imageSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
        region.imageSubresource.layerCount = 1;
        region.imageExtent = {static_cast<uint32_t>(src_w), static_cast<uint32_t>(src_h), 1};
        vkCmdCopyBufferToImage(slot.cmd, slot.staging_buf, slot.src_image,
                               VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &region);

        transitionImage(slot.cmd, slot.src_image,
                        VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                        VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT,
                        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);

        VkImage dst_img = img.image;
        transitionImage(slot.cmd, dst_img,
                        VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                        0, VK_ACCESS_TRANSFER_WRITE_BIT,
                        VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);

        // Clear backdrop to sky color so any margin outside the tile grid blends seamlessly.
        const float day = std::clamp(frame.daylight, 0.0f, 1.0f);
        const float tint_a = (25.0f + 96.0f * (1.0f - day)) / 255.0f;
        const float cr = (static_cast<float>((frame.sky_top_argb >> 16) & 0xFF) * (1.0f - tint_a) + 10.0f * tint_a) / 255.0f;
        const float cg = (static_cast<float>((frame.sky_top_argb >> 8) & 0xFF) * (1.0f - tint_a) + 7.0f * tint_a) / 255.0f;
        const float cb = (static_cast<float>(frame.sky_top_argb & 0xFF) * (1.0f - tint_a) + 29.0f * tint_a) / 255.0f;
        VkClearColorValue clear_color{{cr, cg, cb, 1.0f}};
        VkImageSubresourceRange clear_range{VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        vkCmdClearColorImage(slot.cmd, dst_img, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, &clear_color, 1, &clear_range);

        // Unified camera transform: map exact Field screen coordinates into swapchain extent.
        const float sw_w = static_cast<float>(swapchain_extent.width);
        const float sw_h = static_cast<float>(swapchain_extent.height);
        const float scale_x = frame.view_w > 0 ? sw_w / static_cast<float>(frame.view_w) : 1.0f;
        const float scale_y = frame.view_h > 0 ? sw_h / static_cast<float>(frame.view_h) : 1.0f;

        const float dst_left_f = frame.origin_x * scale_x;
        const float dst_top_f = frame.origin_y * scale_y;
        const float dst_right_f = (frame.origin_x + static_cast<float>(frame.cols) * frame.tile_pitch_px) * scale_x;
        const float dst_bottom_f = (frame.origin_y + static_cast<float>(frame.rows) * frame.tile_pitch_px) * scale_y;

        const float dst_w_f = std::max(1.0f, dst_right_f - dst_left_f);
        const float dst_h_f = std::max(1.0f, dst_bottom_f - dst_top_f);

        const float clip_l = std::clamp(dst_left_f, 0.0f, sw_w);
        const float clip_t = std::clamp(dst_top_f, 0.0f, sw_h);
        const float clip_r = std::clamp(dst_right_f, 0.0f, sw_w);
        const float clip_b = std::clamp(dst_bottom_f, 0.0f, sw_h);

        if (clip_r > clip_l && clip_b > clip_t) {
            const float u0 = (clip_l - dst_left_f) / dst_w_f;
            const float v0 = (clip_t - dst_top_f) / dst_h_f;
            const float u1 = (clip_r - dst_left_f) / dst_w_f;
            const float v1 = (clip_b - dst_top_f) / dst_h_f;

            VkImageBlit blit{};
            blit.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
            blit.srcOffsets[0] = {
                std::clamp(static_cast<int32_t>(std::lround(u0 * src_w)), 0, src_w),
                std::clamp(static_cast<int32_t>(std::lround(v0 * src_h)), 0, src_h),
                0};
            blit.srcOffsets[1] = {
                std::clamp(static_cast<int32_t>(std::lround(u1 * src_w)), 1, src_w),
                std::clamp(static_cast<int32_t>(std::lround(v1 * src_h)), 1, src_h),
                1};
            blit.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
            blit.dstOffsets[0] = {static_cast<int32_t>(std::lround(clip_l)), static_cast<int32_t>(std::lround(clip_t)), 0};
            blit.dstOffsets[1] = {static_cast<int32_t>(std::lround(clip_r)), static_cast<int32_t>(std::lround(clip_b)), 1};
            vkCmdBlitImage(slot.cmd, slot.src_image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                           dst_img, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                           1, &blit, VK_FILTER_NEAREST);
        }

        transitionImage(slot.cmd, dst_img,
                        VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                        VK_ACCESS_TRANSFER_WRITE_BIT, 0,
                        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT);

        if (vkEndCommandBuffer(slot.cmd) != VK_SUCCESS) {
            if (img.lifecycle.onAbortedBeforeSubmit()) {
                acquire_semaphores[acq_idx].quarantined = true;
                lifecycle.recordQuarantinedSemaphore();
            }
            staging_ring.markGpuFenceSignaled(lease);
            staging_ring.markPresentationReleased(lease);
            lifecycle.onAcquireOrSubmitFailed();
            fallback_reason = "vkEndCommandBuffer_failed";
            return;
        }

        const VkPipelineStageFlags wait_stage = VK_PIPELINE_STAGE_TRANSFER_BIT;
        VkSubmitInfo si{};
        si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
        si.waitSemaphoreCount = 1;
        si.pWaitSemaphores = &acq_sem;
        si.pWaitDstStageMask = &wait_stage;
        si.commandBufferCount = 1;
        si.pCommandBuffers = &slot.cmd;
        si.signalSemaphoreCount = 1;
        si.pSignalSemaphores = &img.render_finished;

        if (vkQueueSubmit(queue, 1, &si, slot.in_flight) != VK_SUCCESS) {
            slot.submit_in_flight = false;
            slot.submit_failed_after_reset = true;
            if (img.lifecycle.onSubmitFailedAfterReset()) {
                acquire_semaphores[acq_idx].quarantined = true;
                lifecycle.recordQuarantinedSemaphore();
            }
            staging_ring.invalidateGeneration(InvalidationReason::AmbiguousTimeout);
            lifecycle.invalidateGeneration(true);
            fallback_reason = "vkQueueSubmit_failed_fail_closed";
            return;
        }

        img.lifecycle.onSubmitSucceeded();
        img.last_submit_fence = slot.in_flight;
        acquire_semaphores[acq_idx].in_flight_wait = true;
        slot.submit_in_flight = true;
        slot.submit_failed_after_reset = false;
        slot.acquire_sem_index = acq_idx;
        slot.active_lease = lease;
        slot.has_submitted = true;
        frame_cursor = (frame_cursor + 1) % kStagingSlotCount;

        VkSwapchainPresentFenceInfoEXT present_fence_info{};
        void* present_pnext = nullptr;
        if (use_present_fence && img.present_fence != VK_NULL_HANDLE) {
            if (vkResetFences(device, 1, &img.present_fence) == VK_SUCCESS) {
                present_fence_info.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_PRESENT_FENCE_INFO_EXT;
                present_fence_info.swapchainCount = 1;
                present_fence_info.pFences = &img.present_fence;
                present_pnext = &present_fence_info;
                img.present_fence_submitted = true;
            }
        }

        VkPresentInfoKHR pi{};
        pi.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
        pi.pNext = present_pnext;
        pi.waitSemaphoreCount = 1;
        pi.pWaitSemaphores = &img.render_finished;
        pi.swapchainCount = 1;
        pi.pSwapchains = &swapchain;
        pi.pImageIndices = &img_idx;

        VkResult pres = vkQueuePresentKHR(queue, &pi);
        img.lifecycle.onPresentSubmitted();
        if (pres == VK_SUCCESS) {
            lifecycle.onPresentResult(PresentOutcome::Success, frame.epoch);
            if (lifecycle.hasFreshVulkanProof()) fallback_reason = "none";
        } else if (pres == VK_SUBOPTIMAL_KHR || pres == VK_ERROR_OUT_OF_DATE_KHR) {
            lifecycle.onPresentResult(
                pres == VK_SUBOPTIMAL_KHR ? PresentOutcome::Suboptimal : PresentOutcome::OutOfDate,
                frame.epoch);
            fallback_reason = pres == VK_SUBOPTIMAL_KHR
                ? "present_suboptimal_recreating"
                : "present_out_of_date_recreating";
            const uint64_t gen = lifecycle.beginGeneration();
            VkSwapchainKHR old_sw = VK_NULL_HANDLE;
            if (retireCurrentSwapchain(false, true, &old_sw) &&
                !lifecycle.retirementUncertain() &&
                createSwapchain(static_cast<int32_t>(swapchain_extent.width),
                                static_cast<int32_t>(swapchain_extent.height),
                                gen, old_sw)) {
                lifecycle.markSwapchainReady();
            }
        } else {
            lifecycle.onPresentResult(PresentOutcome::Error, frame.epoch);
            lifecycle.invalidateGeneration(true);
            fallback_reason = "vkQueuePresentKHR_failed_fail_closed";
        }
    }

    void workerLoop() noexcept {
        PendingFrame local_frame{};
        for (;;) {
            bool do_shutdown = false;
            bool do_detach = false;
            uint64_t detach_seq = 0;
            bool do_attach = false;
            ANativeWindow* attach_win = nullptr;
            int32_t attach_w = 0, attach_h = 0;
            bool do_resize = false;
            int32_t resize_w = 0, resize_h = 0;
            bool do_resume = false;
            bool do_frame = false;
            bool is_paused = false;

            {
                std::unique_lock<std::mutex> lock(mu);
                cv.wait(lock, [this]() {
                    return shutdown_requested ||
                           has_pending_atlas ||
                           detach_requested_seq > detach_completed_seq ||
                           has_pending_attach ||
                           has_pending_resize ||
                           has_pending_resume ||
                           (pending_frame.valid && !paused);
                });
                // Sync worker request epoch with UI's monotonic latest_epoch.
                while (lifecycle.requestEpoch() < latest_epoch) {
                    lifecycle.advanceRequestEpoch();
                }
                if (has_pending_atlas) {
                    atlas = std::move(pending_atlas);
                    has_pending_atlas = false;
                }
                do_shutdown = shutdown_requested;
                if (detach_requested_seq > detach_completed_seq) {
                    do_detach = true;
                    detach_seq = detach_requested_seq;
                }
                if (has_pending_attach) {
                    do_attach = true;
                    attach_win = pending_attach_window;
                    pending_attach_window = nullptr;
                    attach_w = pending_attach_w;
                    attach_h = pending_attach_h;
                    has_pending_attach = false;
                }
                if (has_pending_resize) {
                    do_resize = true;
                    resize_w = pending_resize_w;
                    resize_h = pending_resize_h;
                    has_pending_resize = false;
                }
                if (has_pending_resume) {
                    do_resume = true;
                    has_pending_resume = false;
                }
                is_paused = paused;
                if (!is_paused && pending_frame.valid && !do_shutdown && !do_detach) {
                    local_frame = std::move(pending_frame);
                    pending_frame.valid = false;
                    do_frame = true;
                }
            }

            reapQuarantinedGenerations();

            if (do_shutdown) {
                if (attach_win) ANativeWindow_release(attach_win);
                if (swapchain != VK_NULL_HANDLE) {
                    retireCurrentSwapchain(true, false, nullptr);
                }
                destroyDeviceObjects();
                publishStatus();
                std::lock_guard<std::mutex> lock(mu);
                detach_completed_seq = detach_requested_seq;
                cv_done.notify_all();
                return;
            }

            if (do_detach) {
                lifecycle.invalidateGeneration(false);
                if (swapchain != VK_NULL_HANDLE) {
                    retireCurrentSwapchain(true, false, nullptr);
                }
                // Only destroy surface & release window if they were NOT moved into a quarantine bundle.
                if (surface != VK_NULL_HANDLE && instance != VK_NULL_HANDLE) {
                    vkDestroySurfaceKHR(instance, surface, nullptr);
                    surface = VK_NULL_HANDLE;
                }
                if (window) {
                    ANativeWindow_release(window);
                    window = nullptr;
                }
                if (!lifecycle.retirementUncertain()) {
                    fallback_reason = "surface_detached";
                }
                publishStatus();
                {
                    std::lock_guard<std::mutex> lock(mu);
                    detach_completed_seq = detach_seq;
                }
                cv_done.notify_all();
                if (!do_attach) continue;
            }

            if (do_attach) {
                lifecycle.invalidateGeneration(false);
                if (swapchain != VK_NULL_HANDLE) {
                    retireCurrentSwapchain(true, false, nullptr);
                }
                if (surface != VK_NULL_HANDLE && instance != VK_NULL_HANDLE) {
                    vkDestroySurfaceKHR(instance, surface, nullptr);
                    surface = VK_NULL_HANDLE;
                }
                if (window) {
                    ANativeWindow_release(window);
                    window = nullptr;
                }

                if (lifecycle.retirementUncertain() || lifecycle.quarantineOverflow()) {
                    if (attach_win) ANativeWindow_release(attach_win);
                    if (lifecycle.quarantineOverflow()) {
                        fallback_reason = "quarantine_cap_exceeded_fail_closed";
                    } else {
                        fallback_reason = "retirement_uncertain_fail_closed";
                    }
                    publishStatus();
                    continue;
                }

                if (!ensureDevice()) {
                    if (attach_win) ANativeWindow_release(attach_win);
                    publishStatus();
                    continue;
                }

                window = attach_win;
                VkAndroidSurfaceCreateInfoKHR sci{};
                sci.sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;
                sci.window = window;
                if (vkCreateAndroidSurfaceKHR(instance, &sci, nullptr, &surface) != VK_SUCCESS) {
                    fallback_reason = "vkCreateAndroidSurfaceKHR_failed";
                    ANativeWindow_release(window);
                    window = nullptr;
                    publishStatus();
                    continue;
                }

                VkBool32 supported = VK_FALSE;
                vkGetPhysicalDeviceSurfaceSupportKHR(phys_device, queue_family, surface, &supported);
                if (!supported) {
                    fallback_reason = "surface_present_unsupported";
                    vkDestroySurfaceKHR(instance, surface, nullptr);
                    surface = VK_NULL_HANDLE;
                    ANativeWindow_release(window);
                    window = nullptr;
                    publishStatus();
                    continue;
                }

                const uint64_t gen = lifecycle.beginGeneration();
                if (createSwapchain(attach_w, attach_h, gen, VK_NULL_HANDLE)) {
                    lifecycle.markSwapchainReady();
                    fallback_reason = "awaiting_fresh_present_proof";
                }
                publishStatus();
                continue;
            }

            if (do_resume && surface != VK_NULL_HANDLE &&
                !lifecycle.retirementUncertain() && !lifecycle.quarantineOverflow()) {
                const int32_t rw = static_cast<int32_t>(swapchain_extent.width);
                const int32_t rh = static_cast<int32_t>(swapchain_extent.height);
                const uint64_t gen = lifecycle.beginGeneration();
                VkSwapchainKHR old_sw = VK_NULL_HANDLE;
                if (swapchain != VK_NULL_HANDLE) {
                    retireCurrentSwapchain(false, true, &old_sw);
                }
                if (!lifecycle.retirementUncertain() && !lifecycle.quarantineOverflow() &&
                    rw > 0 && rh > 0 && createSwapchain(rw, rh, gen, old_sw)) {
                    lifecycle.markSwapchainReady();
                    fallback_reason = "awaiting_fresh_present_proof_after_resume";
                }
                publishStatus();
                continue;
            }

            if (do_resize && surface != VK_NULL_HANDLE &&
                !lifecycle.retirementUncertain() && !lifecycle.quarantineOverflow()) {
                const uint64_t gen = lifecycle.beginGeneration();
                VkSwapchainKHR old_sw = VK_NULL_HANDLE;
                if (swapchain != VK_NULL_HANDLE) {
                    retireCurrentSwapchain(false, true, &old_sw);
                }
                if (!lifecycle.retirementUncertain() && !lifecycle.quarantineOverflow() &&
                    createSwapchain(resize_w, resize_h, gen, old_sw)) {
                    lifecycle.markSwapchainReady();
                    fallback_reason = "awaiting_fresh_present_proof_after_resize";
                }
                publishStatus();
                continue;
            }

            if (do_frame && !is_paused) {
                workerRenderFrame(local_frame);
                publishStatus();
            }
        }
    }
};

DirectVulkanRenderer::DirectVulkanRenderer() noexcept
    : state_(std::make_shared<WorkerState>()) {}

DirectVulkanRenderer::~DirectVulkanRenderer() noexcept {
    // NEVER call thread::join() or vkDeviceWaitIdle() on the Android UI thread!
    // Worker holds its own shared_ptr<WorkerState> and exits cleanly on background thread.
    if (!state_) return;
    std::lock_guard<std::mutex> lock(state_->mu);
    state_->shutdown_requested = true;
    ++state_->latest_epoch;
    if (state_->pending_attach_window) {
        ANativeWindow_release(state_->pending_attach_window);
        state_->pending_attach_window = nullptr;
    }
    state_->has_pending_attach = false;
    state_->pending_frame.valid = false;
    state_->proven_active.store(false, std::memory_order_release);
    state_->cv.notify_all();
}

bool DirectVulkanRenderer::uploadTerrainAtlas(
    int32_t width,
    int32_t height,
    const uint8_t* rgba,
    int32_t byte_len) noexcept {
    if (!state_ || width <= 0 || height <= 0 || !rgba || byte_len <= 0) return false;
    const size_t expected = static_cast<size_t>(width) * static_cast<size_t>(height) * 4u;
    if (static_cast<size_t>(byte_len) != expected) return false;
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) return false;
    state_->pending_atlas.width = width;
    state_->pending_atlas.height = height;
    state_->pending_atlas.rgba.assign(rgba, rgba + expected);
    state_->has_pending_atlas = true;
    state_->cv.notify_one();
    return true;
}

bool DirectVulkanRenderer::attachSurface(ANativeWindow* window, int32_t width, int32_t height) noexcept {
    if (!state_ || !window || width <= 0 || height <= 0) return false;
    ANativeWindow_acquire(window);
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) {
        ANativeWindow_release(window);
        return false;
    }
    state_->ensureWorkerStarted();
    if (state_->pending_attach_window) {
        ANativeWindow_release(state_->pending_attach_window);
    }
    state_->pending_attach_window = window;
    state_->pending_attach_w = width;
    state_->pending_attach_h = height;
    state_->pending_attach_epoch = ++state_->latest_epoch;
    state_->has_pending_attach = true;
    state_->has_pending_resize = false;
    state_->pending_frame.valid = false;
    state_->proven_active.store(false, std::memory_order_release);
    state_->cv.notify_all();
    return true;
}

bool DirectVulkanRenderer::resize(int32_t width, int32_t height) noexcept {
    if (!state_ || width <= 0 || height <= 0) return false;
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) return false;
    state_->ensureWorkerStarted();
    state_->pending_resize_w = width;
    state_->pending_resize_h = height;
    state_->pending_resize_epoch = ++state_->latest_epoch;
    state_->has_pending_resize = true;
    state_->pending_frame.valid = false;
    state_->proven_active.store(false, std::memory_order_release);
    state_->cv.notify_all();
    return true;
}

void DirectVulkanRenderer::setPaused(bool paused) noexcept {
    if (!state_) return;
    std::lock_guard<std::mutex> lock(state_->mu);
    if (state_->shutdown_requested) return;
    const bool was_paused = state_->paused;
    state_->paused = paused;
    if (paused) {
        ++state_->latest_epoch;
        state_->pending_frame.valid = false;
        state_->proven_active.store(false, std::memory_order_release);
    } else if (was_paused) {
        state_->pending_resume_epoch = ++state_->latest_epoch;
        state_->has_pending_resume = true;
        state_->proven_active.store(false, std::memory_order_release);
    }
    state_->cv.notify_all();
}

void DirectVulkanRenderer::detachSurface() noexcept {
    if (!state_) return;
    std::unique_lock<std::mutex> lock(state_->mu);
    state_->detach_epoch = ++state_->latest_epoch;
    if (state_->pending_attach_window) {
        ANativeWindow_release(state_->pending_attach_window);
        state_->pending_attach_window = nullptr;
    }
    state_->has_pending_attach = false;
    state_->has_pending_resize = false;
    state_->pending_frame.valid = false;
    state_->proven_active.store(false, std::memory_order_release);
    state_->swapchain_ready.store(false, std::memory_order_release);
    if (!state_->worker_started) return;
    const uint64_t target_seq = ++state_->detach_requested_seq;
    state_->cv.notify_all();
    // Very short bounded ack wait; never joins or drains GPU on UI thread.
    state_->cv_done.wait_for(lock, std::chrono::milliseconds(kDetachAckTimeoutMs), [this, target_seq]() {
        return state_->detach_completed_seq >= target_seq || state_->shutdown_requested;
    });
}

bool DirectVulkanRenderer::renderFrame(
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
    float daylight) noexcept {
    if (!state_ || cols <= 0 || rows <= 0 || cols > kMaxColsRows || rows > kMaxColsRows ||
        !terrain_ids || !light_levels || view_w <= 0 || view_h <= 0 || tile_pitch_px <= 0.0f) {
        return false;
    }
    const int32_t needed = cols * rows;
    if (needed <= 0 || needed > kMaxTiles || id_count < needed || light_count < needed) {
        return false;
    }
    {
        std::lock_guard<std::mutex> lock(state_->mu);
        if (state_->shutdown_requested || state_->paused) return false;
        auto& pf = state_->pending_frame;
        if (pf.terrain_ids.size() != static_cast<size_t>(needed)) {
            pf.terrain_ids.resize(static_cast<size_t>(needed));
        }
        if (pf.light_levels.size() != static_cast<size_t>(needed)) {
            pf.light_levels.resize(static_cast<size_t>(needed));
        }
        std::memcpy(pf.terrain_ids.data(), terrain_ids, static_cast<size_t>(needed) * sizeof(int16_t));
        std::memcpy(pf.light_levels.data(), light_levels, static_cast<size_t>(needed));
        pf.cols = cols;
        pf.rows = rows;
        pf.origin_x = origin_x;
        pf.origin_y = origin_y;
        pf.tile_pitch_px = tile_pitch_px;
        pf.view_w = view_w;
        pf.view_h = view_h;
        pf.sky_top_argb = sky_top_argb;
        pf.sky_horizon_argb = sky_horizon_argb;
        pf.daylight = daylight;
        pf.epoch = state_->latest_epoch;
        pf.valid = true;
        state_->cv.notify_one();
    }
    return state_->proven_active.load(std::memory_order_acquire);
}

bool DirectVulkanRenderer::isActive() const noexcept {
    return state_ && state_->proven_active.load(std::memory_order_acquire);
}

bool DirectVulkanRenderer::hasSwapchain() const noexcept {
    return state_ && state_->swapchain_ready.load(std::memory_order_acquire);
}

uint64_t DirectVulkanRenderer::framesPresented() const noexcept {
    return state_ ? state_->frames_presented.load(std::memory_order_relaxed) : 0;
}

uint64_t DirectVulkanRenderer::swapchainRecreations() const noexcept {
    return state_ ? state_->swapchain_recreations.load(std::memory_order_relaxed) : 0;
}

std::string DirectVulkanRenderer::backendInfoJson() const {
    if (!state_) return "{\"active_backend\":\"UNINITIALIZED\"}";
    std::lock_guard<std::mutex> lock(state_->mu);
    return state_->cached_backend_json;
}

} // namespace eidolith::lumen
