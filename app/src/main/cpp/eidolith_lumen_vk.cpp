// SPDX-License-Identifier: Apache-2.0
#include "eidolith_lumen_vk.hpp"

#include <android/log.h>
#include <vulkan/vulkan_android.h>

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstring>

#define LUMEN_LOG_TAG "EIDOLITH-LUMEN"

namespace eidolith::lumen {

namespace {

constexpr uint32_t kMinTilePx = 16;

inline void writePixel(uint8_t* dst, uint8_t r, uint8_t g, uint8_t b, uint8_t a) noexcept {
    dst[0] = r;
    dst[1] = g;
    dst[2] = b;
    dst[3] = a;
}

inline uint8_t clampU8(int v) noexcept {
    return static_cast<uint8_t>(v < 0 ? 0 : (v > 255 ? 255 : v));
}

inline uint32_t tileHash(int x, int y) noexcept {
    uint32_t h = static_cast<uint32_t>(x * 0x1f123bb5) ^ static_cast<uint32_t>(y * 0x159a55e5);
    h = (h ^ (h >> 16)) * 0x045d9f3bu;
    return h ^ (h >> 16);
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

DirectVulkanRenderer::~DirectVulkanRenderer() noexcept {
    std::thread to_join;
    {
        std::lock_guard<std::mutex> lock(mu_);
        shutdown_requested_ = true;
        if (pending_attach_window_) {
            ANativeWindow_release(pending_attach_window_);
            pending_attach_window_ = nullptr;
        }
        has_pending_attach_ = false;
        cv_.notify_all();
        if (worker_started_ && render_thread_.joinable()) {
            to_join = std::move(render_thread_);
            worker_started_ = false;
        }
    }
    if (to_join.joinable()) {
        to_join.join();
    }
}

void DirectVulkanRenderer::ensureWorkerStarted() noexcept {
    if (worker_started_) return;
    worker_started_ = true;
    render_thread_ = std::thread([this]() { workerLoop(); });
}

bool DirectVulkanRenderer::attachSurface(ANativeWindow* window, int32_t width, int32_t height) noexcept {
    if (!window || width <= 0 || height <= 0) {
        return false;
    }
    ANativeWindow_acquire(window);
    std::lock_guard<std::mutex> lock(mu_);
    if (shutdown_requested_) {
        ANativeWindow_release(window);
        return false;
    }
    ensureWorkerStarted();
    if (pending_attach_window_) {
        ANativeWindow_release(pending_attach_window_);
    }
    pending_attach_window_ = window;
    pending_attach_w_ = width;
    pending_attach_h_ = height;
    has_pending_attach_ = true;
    has_pending_resize_ = false;
    pending_frame_.valid = false;
    // Immediately revoke proven flag on UI thread until worker proves a fresh frame.
    proven_active_.store(false, std::memory_order_release);
    cv_.notify_all();
    return true;
}

bool DirectVulkanRenderer::resize(int32_t width, int32_t height) noexcept {
    if (width <= 0 || height <= 0) return false;
    std::lock_guard<std::mutex> lock(mu_);
    if (shutdown_requested_) return false;
    ensureWorkerStarted();
    pending_resize_w_ = width;
    pending_resize_h_ = height;
    has_pending_resize_ = true;
    proven_active_.store(false, std::memory_order_release);
    cv_.notify_all();
    return true;
}

void DirectVulkanRenderer::setPaused(bool paused) noexcept {
    std::lock_guard<std::mutex> lock(mu_);
    if (shutdown_requested_) return;
    const bool was_paused = paused_;
    paused_ = paused;
    if (paused) {
        pending_frame_.valid = false;
        proven_active_.store(false, std::memory_order_release);
    } else if (was_paused) {
        has_pending_resume_ = true;
        proven_active_.store(false, std::memory_order_release);
    }
    cv_.notify_all();
}

void DirectVulkanRenderer::detachSurface() noexcept {
    uint64_t target_seq = 0;
    {
        std::unique_lock<std::mutex> lock(mu_);
        if (pending_attach_window_) {
            ANativeWindow_release(pending_attach_window_);
            pending_attach_window_ = nullptr;
        }
        has_pending_attach_ = false;
        has_pending_resize_ = false;
        pending_frame_.valid = false;
        proven_active_.store(false, std::memory_order_release);
        swapchain_ready_.store(false, std::memory_order_release);
        if (!worker_started_) return;
        target_seq = ++detach_requested_seq_;
        cv_.notify_all();
        // Bounded wait so Android UI thread can never hang on surface detach.
        cv_done_.wait_for(lock, std::chrono::milliseconds(kDetachAckTimeoutMs), [this, target_seq]() {
            return detach_completed_seq_ >= target_seq || shutdown_requested_;
        });
    }
}

bool DirectVulkanRenderer::renderFrame(
    int32_t cols,
    int32_t rows,
    const uint8_t* tiles,
    int32_t tile_count,
    uint8_t ambient_light,
    int32_t hero_col,
    int32_t hero_row,
    float daylight) noexcept {
    if (cols <= 0 || rows <= 0 || cols > 128 || rows > 128 || !tiles || tile_count <= 0) {
        return false;
    }
    const int32_t needed = cols * rows;
    if (needed <= 0 || needed > kMaxTiles || tile_count < needed) {
        return false;
    }
    {
        std::lock_guard<std::mutex> lock(mu_);
        if (shutdown_requested_ || paused_) {
            return false;
        }
        if (pending_frame_.tiles.size() != static_cast<size_t>(needed)) {
            pending_frame_.tiles.resize(static_cast<size_t>(needed));
        }
        std::memcpy(pending_frame_.tiles.data(), tiles, static_cast<size_t>(needed));
        pending_frame_.cols = cols;
        pending_frame_.rows = rows;
        pending_frame_.ambient_light = ambient_light;
        pending_frame_.hero_col = hero_col;
        pending_frame_.hero_row = hero_row;
        pending_frame_.daylight = daylight;
        pending_frame_.valid = true;
        cv_.notify_one();
    }
    // Returns true ONLY when a fresh VK_SUCCESS present has been proven on current generation.
    return proven_active_.load(std::memory_order_acquire);
}

std::string DirectVulkanRenderer::backendInfoJson() const {
    std::lock_guard<std::mutex> lock(mu_);
    return cached_backend_json_;
}

void DirectVulkanRenderer::publishStatusLocked() noexcept {
    const bool proven = lifecycle_.hasFreshVulkanProof();
    const bool ready = lifecycle_.swapchainReady();
    proven_active_.store(proven, std::memory_order_release);
    swapchain_ready_.store(ready, std::memory_order_release);
    frames_presented_.store(lifecycle_.framesPresentedTotal(), std::memory_order_relaxed);

    char buf[768];
    std::snprintf(
        buf, sizeof(buf),
        "{\"active_backend\":\"%s\",\"device_name\":\"%s\",\"api_version\":\"%u.%u.%u\","
        "\"swapchain_ready\":%s,\"proven_direct_vulkan\":%s,"
        "\"swapchain_width\":%u,\"swapchain_height\":%u,"
        "\"frames_presented\":%llu,\"frames_presented_this_gen\":%llu,"
        "\"swapchain_recreations\":%llu,"
        "\"surface_generation\":%llu,\"proven_generation\":%llu,"
        "\"retirement_uncertain\":%s,\"present_fence_ext\":%s,"
        "\"quarantined_semaphores\":%llu,\"quarantined_retirements\":%llu,"
        "\"fallback_reason\":\"%s\"}",
        proven ? "DIRECT_VULKAN" : "CANVAS_FALLBACK",
        device_name_.c_str(),
        VK_VERSION_MAJOR(api_version_),
        VK_VERSION_MINOR(api_version_),
        VK_VERSION_PATCH(api_version_),
        ready ? "true" : "false",
        proven ? "true" : "false",
        swapchain_extent_.width,
        swapchain_extent_.height,
        static_cast<unsigned long long>(lifecycle_.framesPresentedTotal()),
        static_cast<unsigned long long>(lifecycle_.framesPresentedThisGen()),
        static_cast<unsigned long long>(swapchain_recreations_.load(std::memory_order_relaxed)),
        static_cast<unsigned long long>(lifecycle_.surfaceGeneration()),
        static_cast<unsigned long long>(lifecycle_.provenGeneration()),
        lifecycle_.retirementUncertain() ? "true" : "false",
        use_present_fence_ ? "true" : "false",
        static_cast<unsigned long long>(lifecycle_.quarantinedSemaphores()),
        static_cast<unsigned long long>(lifecycle_.quarantinedRetirements()),
        fallback_reason_.c_str());
    std::lock_guard<std::mutex> lock(mu_);
    cached_backend_json_ = buf;
}

void DirectVulkanRenderer::workerLoop() noexcept {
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
            std::unique_lock<std::mutex> lock(mu_);
            cv_.wait(lock, [this]() {
                return shutdown_requested_ ||
                       detach_requested_seq_ > detach_completed_seq_ ||
                       has_pending_attach_ ||
                       has_pending_resize_ ||
                       has_pending_resume_ ||
                       (pending_frame_.valid && !paused_);
            });
            do_shutdown = shutdown_requested_;
            if (detach_requested_seq_ > detach_completed_seq_) {
                do_detach = true;
                detach_seq = detach_requested_seq_;
            }
            if (has_pending_attach_) {
                do_attach = true;
                attach_win = pending_attach_window_;
                pending_attach_window_ = nullptr;
                attach_w = pending_attach_w_;
                attach_h = pending_attach_h_;
                has_pending_attach_ = false;
            }
            if (has_pending_resize_) {
                do_resize = true;
                resize_w = pending_resize_w_;
                resize_h = pending_resize_h_;
                has_pending_resize_ = false;
            }
            if (has_pending_resume_) {
                do_resume = true;
                has_pending_resume_ = false;
            }
            is_paused = paused_;
            if (!is_paused && pending_frame_.valid && !do_shutdown && !do_detach) {
                local_frame.cols = pending_frame_.cols;
                local_frame.rows = pending_frame_.rows;
                local_frame.ambient_light = pending_frame_.ambient_light;
                local_frame.hero_col = pending_frame_.hero_col;
                local_frame.hero_row = pending_frame_.hero_row;
                local_frame.daylight = pending_frame_.daylight;
                local_frame.tiles = std::move(pending_frame_.tiles);
                local_frame.valid = true;
                pending_frame_.valid = false;
                do_frame = true;
            }
        }

        if (do_shutdown) {
            if (attach_win) ANativeWindow_release(attach_win);
            if (swapchain_ != VK_NULL_HANDLE) {
                retireCurrentSwapchain(true, false, nullptr);
            }
            destroyDeviceObjects();
            publishStatusLocked();
            std::lock_guard<std::mutex> lock(mu_);
            detach_completed_seq_ = detach_requested_seq_;
            cv_done_.notify_all();
            return;
        }

        if (do_detach) {
            lifecycle_.invalidateGeneration(false);
            if (swapchain_ != VK_NULL_HANDLE) {
                retireCurrentSwapchain(true, false, nullptr);
            }
            if (surface_ != VK_NULL_HANDLE && instance_ != VK_NULL_HANDLE) {
                vkDestroySurfaceKHR(instance_, surface_, nullptr);
                surface_ = VK_NULL_HANDLE;
            }
            if (window_) {
                ANativeWindow_release(window_);
                window_ = nullptr;
            }
            if (!lifecycle_.retirementUncertain()) {
                fallback_reason_ = "surface_detached";
            }
            publishStatusLocked();
            {
                std::lock_guard<std::mutex> lock(mu_);
                detach_completed_seq_ = detach_seq;
            }
            cv_done_.notify_all();
            if (!do_attach) continue;
        }

        if (do_attach) {
            lifecycle_.invalidateGeneration(false);
            if (swapchain_ != VK_NULL_HANDLE) {
                retireCurrentSwapchain(true, false, nullptr);
            }
            if (surface_ != VK_NULL_HANDLE && instance_ != VK_NULL_HANDLE) {
                vkDestroySurfaceKHR(instance_, surface_, nullptr);
                surface_ = VK_NULL_HANDLE;
            }
            if (window_) {
                ANativeWindow_release(window_);
                window_ = nullptr;
            }

            if (lifecycle_.retirementUncertain()) {
                if (attach_win) ANativeWindow_release(attach_win);
                fallback_reason_ = "retirement_uncertain_fail_closed";
                publishStatusLocked();
                continue;
            }

            if (!ensureDevice()) {
                if (attach_win) ANativeWindow_release(attach_win);
                publishStatusLocked();
                continue;
            }

            window_ = attach_win; // Ownership transferred (already acquired).
            VkAndroidSurfaceCreateInfoKHR sci{};
            sci.sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;
            sci.window = window_;
            if (vkCreateAndroidSurfaceKHR(instance_, &sci, nullptr, &surface_) != VK_SUCCESS) {
                fallback_reason_ = "vkCreateAndroidSurfaceKHR_failed";
                ANativeWindow_release(window_);
                window_ = nullptr;
                publishStatusLocked();
                continue;
            }

            VkBool32 supported = VK_FALSE;
            vkGetPhysicalDeviceSurfaceSupportKHR(phys_device_, queue_family_, surface_, &supported);
            if (!supported) {
                fallback_reason_ = "surface_present_unsupported";
                vkDestroySurfaceKHR(instance_, surface_, nullptr);
                surface_ = VK_NULL_HANDLE;
                ANativeWindow_release(window_);
                window_ = nullptr;
                publishStatusLocked();
                continue;
            }

            const uint64_t gen = lifecycle_.beginGeneration();
            if (createSwapchain(attach_w, attach_h, gen, VK_NULL_HANDLE)) {
                lifecycle_.markSwapchainReady();
                fallback_reason_ = "awaiting_fresh_present_proof";
            }
            publishStatusLocked();
            continue;
        }

        if (do_resume && surface_ != VK_NULL_HANDLE && !lifecycle_.retirementUncertain()) {
            // Require a fresh proven Direct Vulkan frame after resume.
            const int32_t rw = static_cast<int32_t>(swapchain_extent_.width);
            const int32_t rh = static_cast<int32_t>(swapchain_extent_.height);
            const uint64_t gen = lifecycle_.beginGeneration();
            VkSwapchainKHR old_sw = VK_NULL_HANDLE;
            if (swapchain_ != VK_NULL_HANDLE) {
                retireCurrentSwapchain(false, true, &old_sw);
            }
            if (!lifecycle_.retirementUncertain() && rw > 0 && rh > 0 &&
                createSwapchain(rw, rh, gen, old_sw)) {
                lifecycle_.markSwapchainReady();
                fallback_reason_ = "awaiting_fresh_present_proof_after_resume";
            }
            publishStatusLocked();
            continue;
        }

        if (do_resize && surface_ != VK_NULL_HANDLE && !lifecycle_.retirementUncertain()) {
            const uint64_t gen = lifecycle_.beginGeneration();
            VkSwapchainKHR old_sw = VK_NULL_HANDLE;
            if (swapchain_ != VK_NULL_HANDLE) {
                retireCurrentSwapchain(false, true, &old_sw);
            }
            if (!lifecycle_.retirementUncertain() &&
                createSwapchain(resize_w, resize_h, gen, old_sw)) {
                lifecycle_.markSwapchainReady();
                fallback_reason_ = "awaiting_fresh_present_proof_after_resize";
            }
            publishStatusLocked();
            continue;
        }

        if (do_frame && !is_paused) {
            workerRenderFrame(local_frame);
            publishStatusLocked();
        }
    }
}

bool DirectVulkanRenderer::ensureDevice() noexcept {
    if (device_ != VK_NULL_HANDLE) return true;

    has_surface_maintenance1_ = hasInstanceExt(VK_EXT_SURFACE_MAINTENANCE_1_EXTENSION_NAME);
    std::vector<const char*> inst_exts = {
        VK_KHR_SURFACE_EXTENSION_NAME,
        VK_KHR_ANDROID_SURFACE_EXTENSION_NAME,
    };
    if (has_surface_maintenance1_) {
        inst_exts.push_back(VK_EXT_SURFACE_MAINTENANCE_1_EXTENSION_NAME);
    }

    VkApplicationInfo app_info{};
    app_info.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    app_info.pApplicationName = "Vesperwake-EIDOLITH";
    app_info.applicationVersion = VK_MAKE_VERSION(0, 0, 3);
    app_info.pEngineName = "EIDOLITH-LUMEN";
    app_info.engineVersion = VK_MAKE_VERSION(2, 1, 0);
    app_info.apiVersion = VK_API_VERSION_1_1;

    VkInstanceCreateInfo inst_ci{};
    inst_ci.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    inst_ci.pApplicationInfo = &app_info;
    inst_ci.enabledExtensionCount = static_cast<uint32_t>(inst_exts.size());
    inst_ci.ppEnabledExtensionNames = inst_exts.data();

    if (vkCreateInstance(&inst_ci, nullptr, &instance_) != VK_SUCCESS) {
        fallback_reason_ = "vkCreateInstance_failed";
        return false;
    }

    uint32_t dev_count = 0;
    vkEnumeratePhysicalDevices(instance_, &dev_count, nullptr);
    if (dev_count == 0) {
        fallback_reason_ = "no_vulkan_physical_device";
        return false;
    }
    std::vector<VkPhysicalDevice> devices(dev_count);
    vkEnumeratePhysicalDevices(instance_, &dev_count, devices.data());
    phys_device_ = devices[0];

    VkPhysicalDeviceProperties props{};
    vkGetPhysicalDeviceProperties(phys_device_, &props);
    device_name_ = props.deviceName;
    api_version_ = props.apiVersion;

    uint32_t qf_count = 0;
    vkGetPhysicalDeviceQueueFamilyProperties(phys_device_, &qf_count, nullptr);
    std::vector<VkQueueFamilyProperties> qfs(qf_count);
    vkGetPhysicalDeviceQueueFamilyProperties(phys_device_, &qf_count, qfs.data());
    bool found = false;
    for (uint32_t i = 0; i < qf_count; ++i) {
        if ((qfs[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) &&
            (qfs[i].queueFlags & VK_QUEUE_TRANSFER_BIT)) {
            queue_family_ = i;
            found = true;
            break;
        }
    }
    if (!found) {
        fallback_reason_ = "no_graphics_transfer_queue";
        return false;
    }

    bool enable_swap_maint1 = false;
    VkPhysicalDeviceSwapchainMaintenance1FeaturesEXT sm1_features{};
    sm1_features.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SWAPCHAIN_MAINTENANCE_1_FEATURES_EXT;
    if (has_surface_maintenance1_ && hasDeviceExt(phys_device_, VK_EXT_SWAPCHAIN_MAINTENANCE_1_EXTENSION_NAME)) {
        auto get_features2 = reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures2>(
            vkGetInstanceProcAddr(instance_, "vkGetPhysicalDeviceFeatures2"));
        if (!get_features2) {
            get_features2 = reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures2>(
                vkGetInstanceProcAddr(instance_, "vkGetPhysicalDeviceFeatures2KHR"));
        }
        if (get_features2) {
            VkPhysicalDeviceFeatures2 f2{};
            f2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
            f2.pNext = &sm1_features;
            get_features2(phys_device_, &f2);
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
    qci.queueFamilyIndex = queue_family_;
    qci.queueCount = 1;
    qci.pQueuePriorities = &prio;

    VkDeviceCreateInfo dci{};
    dci.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
    dci.pNext = enable_swap_maint1 ? &sm1_features : nullptr;
    dci.queueCreateInfoCount = 1;
    dci.pQueueCreateInfos = &qci;
    dci.enabledExtensionCount = static_cast<uint32_t>(dev_exts.size());
    dci.ppEnabledExtensionNames = dev_exts.data();

    if (vkCreateDevice(phys_device_, &dci, nullptr, &device_) != VK_SUCCESS) {
        fallback_reason_ = "vkCreateDevice_failed";
        return false;
    }
    use_present_fence_ = enable_swap_maint1;
    vkGetDeviceQueue(device_, queue_family_, 0, &queue_);

    VkCommandPoolCreateInfo pci{};
    pci.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
    pci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    pci.queueFamilyIndex = queue_family_;
    if (vkCreateCommandPool(device_, &pci, nullptr, &cmd_pool_) != VK_SUCCESS) {
        fallback_reason_ = "vkCreateCommandPool_failed";
        return false;
    }

    for (auto& slot : slots_) {
        VkCommandBufferAllocateInfo cbai{};
        cbai.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        cbai.commandPool = cmd_pool_;
        cbai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        cbai.commandBufferCount = 1;
        if (vkAllocateCommandBuffers(device_, &cbai, &slot.cmd) != VK_SUCCESS) {
            fallback_reason_ = "vkAllocateCommandBuffers_failed";
            return false;
        }
        VkFenceCreateInfo fci{};
        fci.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        fci.flags = VK_FENCE_CREATE_SIGNALED_BIT;
        if (vkCreateFence(device_, &fci, nullptr, &slot.in_flight) != VK_SUCCESS) {
            fallback_reason_ = "vkCreateSync_failed";
            return false;
        }
    }

    __android_log_print(ANDROID_LOG_INFO, LUMEN_LOG_TAG,
                        "LUMEN Direct Vulkan ready on %s (API %u.%u.%u, present_fence=%s)",
                        device_name_.c_str(),
                        VK_VERSION_MAJOR(api_version_),
                        VK_VERSION_MINOR(api_version_),
                        VK_VERSION_PATCH(api_version_),
                        use_present_fence_ ? "enabled" : "reacquire_fallback");
    return true;
}

bool DirectVulkanRenderer::createSwapchain(
    int32_t width,
    int32_t height,
    uint64_t generation,
    VkSwapchainKHR old_swapchain) noexcept {
    VkSurfaceCapabilitiesKHR caps{};
    if (vkGetPhysicalDeviceSurfaceCapabilitiesKHR(phys_device_, surface_, &caps) != VK_SUCCESS) {
        fallback_reason_ = "surface_caps_failed";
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
    vkGetPhysicalDeviceSurfaceFormatsKHR(phys_device_, surface_, &fmt_count, nullptr);
    if (fmt_count == 0) {
        fallback_reason_ = "no_surface_formats";
        return false;
    }
    std::vector<VkSurfaceFormatKHR> formats(fmt_count);
    vkGetPhysicalDeviceSurfaceFormatsKHR(phys_device_, surface_, &fmt_count, formats.data());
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
        fallback_reason_ = "swapchain_missing_transfer_dst";
        return false;
    }

    VkSwapchainCreateInfoKHR swci{};
    swci.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;
    swci.surface = surface_;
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
    if (vkCreateSwapchainKHR(device_, &swci, nullptr, &new_sw) != VK_SUCCESS) {
        fallback_reason_ = "vkCreateSwapchainKHR_failed";
        return false;
    }

    uint32_t sc_count = 0;
    vkGetSwapchainImagesKHR(device_, new_sw, &sc_count, nullptr);
    std::vector<VkImage> raw_imgs(sc_count);
    vkGetSwapchainImagesKHR(device_, new_sw, &sc_count, raw_imgs.data());

    std::vector<SwapchainImageState> img_states(sc_count);
    VkSemaphoreCreateInfo sci{};
    sci.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
    VkFenceCreateInfo fci{};
    fci.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
    fci.flags = VK_FENCE_CREATE_SIGNALED_BIT;

    for (uint32_t i = 0; i < sc_count; ++i) {
        img_states[i].image = raw_imgs[i];
        img_states[i].lifecycle.resetForGeneration(generation);
        if (vkCreateSemaphore(device_, &sci, nullptr, &img_states[i].render_finished) != VK_SUCCESS) {
            fallback_reason_ = "vkCreatePresentSemaphore_failed";
            std::vector<AcquireSemEntry> empty_acq;
            destroySwapchainObjects(new_sw, img_states, empty_acq);
            return false;
        }
        if (use_present_fence_) {
            if (vkCreateFence(device_, &fci, nullptr, &img_states[i].present_fence) != VK_SUCCESS) {
                fallback_reason_ = "vkCreatePresentFence_failed";
                std::vector<AcquireSemEntry> empty_acq;
                destroySwapchainObjects(new_sw, img_states, empty_acq);
                return false;
            }
        }
    }

    const uint32_t acq_count = sc_count + 2;
    std::vector<AcquireSemEntry> acq_sems(acq_count);
    for (uint32_t i = 0; i < acq_count; ++i) {
        if (vkCreateSemaphore(device_, &sci, nullptr, &acq_sems[i].sem) != VK_SUCCESS) {
            fallback_reason_ = "vkCreateAcquireSemaphore_failed";
            destroySwapchainObjects(new_sw, img_states, acq_sems);
            return false;
        }
    }

    swapchain_ = new_sw;
    swapchain_format_ = chosen.format;
    swapchain_extent_ = extent;
    swapchain_images_ = std::move(img_states);
    acquire_semaphores_ = std::move(acq_sems);
    swapchain_recreations_.fetch_add(1, std::memory_order_relaxed);
    return true;
}

void DirectVulkanRenderer::destroySwapchainObjects(
    VkSwapchainKHR sw,
    std::vector<SwapchainImageState>& imgs,
    std::vector<AcquireSemEntry>& acqs) noexcept {
    if (device_ == VK_NULL_HANDLE) return;
    for (auto& img : imgs) {
        if (img.render_finished != VK_NULL_HANDLE) {
            vkDestroySemaphore(device_, img.render_finished, nullptr);
            img.render_finished = VK_NULL_HANDLE;
        }
        if (img.present_fence != VK_NULL_HANDLE) {
            vkDestroyFence(device_, img.present_fence, nullptr);
            img.present_fence = VK_NULL_HANDLE;
        }
    }
    imgs.clear();
    for (auto& a : acqs) {
        if (a.sem != VK_NULL_HANDLE) {
            vkDestroySemaphore(device_, a.sem, nullptr);
            a.sem = VK_NULL_HANDLE;
        }
    }
    acqs.clear();
    if (sw != VK_NULL_HANDLE) {
        vkDestroySwapchainKHR(device_, sw, nullptr);
    }
}

bool DirectVulkanRenderer::retireCurrentSwapchain(
    bool is_detach,
    bool keep_old_for_recreate,
    VkSwapchainKHR* out_old) noexcept {
    if (out_old) *out_old = VK_NULL_HANDLE;
    if (swapchain_ == VK_NULL_HANDLE || device_ == VK_NULL_HANDLE) return true;

    staging_ring_.invalidateGeneration(is_detach ? InvalidationReason::SurfaceLost : InvalidationReason::LifecycleReset);

    bool all_submit_safe = true;
    for (auto& slot : slots_) {
        if (slot.submit_failed_after_reset) {
            all_submit_safe = false;
            continue;
        }
        if (slot.submit_in_flight && slot.in_flight != VK_NULL_HANDLE) {
            if (vkWaitForFences(device_, 1, &slot.in_flight, VK_TRUE, kTeardownWaitTimeoutNs) != VK_SUCCESS) {
                all_submit_safe = false;
            } else {
                slot.submit_in_flight = false;
                if (slot.acquire_sem_index >= 0 &&
                    static_cast<size_t>(slot.acquire_sem_index) < acquire_semaphores_.size()) {
                    acquire_semaphores_[slot.acquire_sem_index].in_flight_wait = false;
                }
                slot.acquire_sem_index = -1;
            }
        }
    }

    bool all_present_retired = true;
    for (auto& img : swapchain_images_) {
        if (img.present_fence_submitted && img.present_fence != VK_NULL_HANDLE) {
            if (vkWaitForFences(device_, 1, &img.present_fence, VK_TRUE, kTeardownWaitTimeoutNs) != VK_SUCCESS) {
                all_present_retired = false;
            } else {
                img.present_fence_submitted = false;
                img.lifecycle.onPresentFenceSignaled();
            }
        } else if (img.lifecycle.present_pending) {
            // No independent present fence was attached and image wasn't re-acquired.
            all_present_retired = false;
        }
    }

    if (all_submit_safe && all_present_retired) {
        for (auto& slot : slots_) {
            if (slot.has_submitted) {
                staging_ring_.releaseQuarantinedSlot(QuarantineWitness::fromLease(slot.active_lease));
                slot.has_submitted = false;
            }
        }
        destroySwapchainObjects(swapchain_, swapchain_images_, acquire_semaphores_);
        swapchain_ = VK_NULL_HANDLE;
        return true;
    }

    // Without VK_EXT_swapchain_maintenance1 on a live resize (all submits complete),
    // pass oldSwapchain to vkCreateSwapchainKHR and quarantine old sync objects cleanly
    // instead of calling unbounded vkDeviceWaitIdle or reusing unretired semaphores.
    if (all_submit_safe && keep_old_for_recreate && !use_present_fence_ && out_old) {
        *out_old = swapchain_;
        swapchain_ = VK_NULL_HANDLE;
        QuarantinedRetirement q{};
        q.swapchain = *out_old;
        for (auto& img : swapchain_images_) {
            if (img.render_finished != VK_NULL_HANDLE) q.semaphores.push_back(img.render_finished);
            if (img.present_fence != VK_NULL_HANDLE) q.fences.push_back(img.present_fence);
        }
        for (auto& a : acquire_semaphores_) {
            if (a.sem != VK_NULL_HANDLE) q.semaphores.push_back(a.sem);
        }
        swapchain_images_.clear();
        acquire_semaphores_.clear();
        quarantined_retirements_.push_back(std::move(q));
        for (auto& slot : slots_) {
            if (slot.has_submitted) {
                staging_ring_.releaseQuarantinedSlot(QuarantineWitness::fromLease(slot.active_lease));
                slot.has_submitted = false;
            }
        }
        return true;
    }

    // Uncertain retirement: fail closed. Move all old swapchain/sync objects into
    // quarantine and never reuse them.
    QuarantinedRetirement q{};
    q.swapchain = swapchain_;
    swapchain_ = VK_NULL_HANDLE;
    for (auto& img : swapchain_images_) {
        if (img.render_finished != VK_NULL_HANDLE) q.semaphores.push_back(img.render_finished);
        if (img.present_fence != VK_NULL_HANDLE) q.fences.push_back(img.present_fence);
    }
    for (auto& a : acquire_semaphores_) {
        if (a.sem != VK_NULL_HANDLE) q.semaphores.push_back(a.sem);
    }
    swapchain_images_.clear();
    acquire_semaphores_.clear();
    quarantined_retirements_.push_back(std::move(q));
    lifecycle_.recordQuarantinedRetirement();
    fallback_reason_ = "retirement_uncertain_fail_closed";
    return false;
}

void DirectVulkanRenderer::destroyDeviceObjects() noexcept {
    if (device_ != VK_NULL_HANDLE) {
        // Final teardown only (after UI has exited in onDestroy).
        vkDeviceWaitIdle(device_);
        for (auto& q : quarantined_retirements_) {
            for (VkSemaphore sem : q.semaphores) {
                if (sem != VK_NULL_HANDLE) vkDestroySemaphore(device_, sem, nullptr);
            }
            for (VkFence f : q.fences) {
                if (f != VK_NULL_HANDLE) vkDestroyFence(device_, f, nullptr);
            }
            if (q.swapchain != VK_NULL_HANDLE) vkDestroySwapchainKHR(device_, q.swapchain, nullptr);
        }
        quarantined_retirements_.clear();
        for (auto& slot : slots_) {
            destroySlotResources(slot);
        }
        if (cmd_pool_ != VK_NULL_HANDLE) {
            vkDestroyCommandPool(device_, cmd_pool_, nullptr);
            cmd_pool_ = VK_NULL_HANDLE;
        }
        vkDestroyDevice(device_, nullptr);
        device_ = VK_NULL_HANDLE;
    }
    if (surface_ != VK_NULL_HANDLE && instance_ != VK_NULL_HANDLE) {
        vkDestroySurfaceKHR(instance_, surface_, nullptr);
        surface_ = VK_NULL_HANDLE;
    }
    if (instance_ != VK_NULL_HANDLE) {
        vkDestroyInstance(instance_, nullptr);
        instance_ = VK_NULL_HANDLE;
    }
    if (window_) {
        ANativeWindow_release(window_);
        window_ = nullptr;
    }
}

uint32_t DirectVulkanRenderer::findMemoryType(uint32_t type_filter, VkMemoryPropertyFlags props) const noexcept {
    VkPhysicalDeviceMemoryProperties mem_props{};
    vkGetPhysicalDeviceMemoryProperties(phys_device_, &mem_props);
    for (uint32_t i = 0; i < mem_props.memoryTypeCount; ++i) {
        if ((type_filter & (1u << i)) && ((mem_props.memoryTypes[i].propertyFlags & props) == props)) {
            return i;
        }
    }
    return UINT32_MAX;
}

int32_t DirectVulkanRenderer::pickFreeAcquireSemaphore() noexcept {
    for (size_t i = 0; i < acquire_semaphores_.size(); ++i) {
        if (!acquire_semaphores_[i].quarantined && !acquire_semaphores_[i].in_flight_wait) {
            return static_cast<int32_t>(i);
        }
    }
    return -1;
}

void DirectVulkanRenderer::pollPresentationRetirements() noexcept {
    if (!use_present_fence_ || device_ == VK_NULL_HANDLE) return;
    for (auto& img : swapchain_images_) {
        if (img.present_fence_submitted && img.present_fence != VK_NULL_HANDLE) {
            if (vkGetFenceStatus(device_, img.present_fence) == VK_SUCCESS) {
                img.present_fence_submitted = false;
                img.lifecycle.onPresentFenceSignaled();
            }
        }
    }
}

void DirectVulkanRenderer::destroySlotResources(FrameSlot& slot) noexcept {
    if (device_ == VK_NULL_HANDLE) return;
    if (slot.staging_mapped && slot.staging_mem != VK_NULL_HANDLE) {
        vkUnmapMemory(device_, slot.staging_mem);
        slot.staging_mapped = nullptr;
    }
    if (slot.staging_buf != VK_NULL_HANDLE) {
        vkDestroyBuffer(device_, slot.staging_buf, nullptr);
        slot.staging_buf = VK_NULL_HANDLE;
    }
    if (slot.staging_mem != VK_NULL_HANDLE) {
        vkFreeMemory(device_, slot.staging_mem, nullptr);
        slot.staging_mem = VK_NULL_HANDLE;
    }
    if (slot.src_image != VK_NULL_HANDLE) {
        vkDestroyImage(device_, slot.src_image, nullptr);
        slot.src_image = VK_NULL_HANDLE;
    }
    if (slot.src_mem != VK_NULL_HANDLE) {
        vkFreeMemory(device_, slot.src_mem, nullptr);
        slot.src_mem = VK_NULL_HANDLE;
    }
    if (slot.in_flight != VK_NULL_HANDLE) {
        vkDestroyFence(device_, slot.in_flight, nullptr);
        slot.in_flight = VK_NULL_HANDLE;
    }
    slot.staging_capacity = 0;
    slot.src_w = 0;
    slot.src_h = 0;
    slot.submit_in_flight = false;
    slot.submit_failed_after_reset = false;
    slot.acquire_sem_index = -1;
}

bool DirectVulkanRenderer::ensureSlotResources(FrameSlot& slot, int32_t w, int32_t h) noexcept {
    const VkDeviceSize needed = static_cast<VkDeviceSize>(w) * static_cast<VkDeviceSize>(h) * 4u;
    if (slot.src_w == w && slot.src_h == h && slot.staging_capacity >= needed &&
        slot.staging_buf != VK_NULL_HANDLE && slot.src_image != VK_NULL_HANDLE) {
        return true;
    }
    if (slot.staging_mapped && slot.staging_mem != VK_NULL_HANDLE) {
        vkUnmapMemory(device_, slot.staging_mem);
        slot.staging_mapped = nullptr;
    }
    if (slot.staging_buf != VK_NULL_HANDLE) vkDestroyBuffer(device_, slot.staging_buf, nullptr);
    if (slot.staging_mem != VK_NULL_HANDLE) vkFreeMemory(device_, slot.staging_mem, nullptr);
    if (slot.src_image != VK_NULL_HANDLE) vkDestroyImage(device_, slot.src_image, nullptr);
    if (slot.src_mem != VK_NULL_HANDLE) vkFreeMemory(device_, slot.src_mem, nullptr);
    slot.staging_buf = VK_NULL_HANDLE;
    slot.staging_mem = VK_NULL_HANDLE;
    slot.src_image = VK_NULL_HANDLE;
    slot.src_mem = VK_NULL_HANDLE;

    VkBufferCreateInfo bci{};
    bci.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
    bci.size = needed;
    bci.usage = VK_BUFFER_USAGE_TRANSFER_SRC_BIT;
    bci.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    if (vkCreateBuffer(device_, &bci, nullptr, &slot.staging_buf) != VK_SUCCESS) return false;

    VkMemoryRequirements req{};
    vkGetBufferMemoryRequirements(device_, slot.staging_buf, &req);
    const uint32_t mt = findMemoryType(
        req.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
    if (mt == UINT32_MAX) return false;

    VkMemoryAllocateInfo mai{};
    mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    mai.allocationSize = req.size;
    mai.memoryTypeIndex = mt;
    if (vkAllocateMemory(device_, &mai, nullptr, &slot.staging_mem) != VK_SUCCESS) return false;
    if (vkBindBufferMemory(device_, slot.staging_buf, slot.staging_mem, 0) != VK_SUCCESS) return false;
    if (vkMapMemory(device_, slot.staging_mem, 0, needed, 0, &slot.staging_mapped) != VK_SUCCESS) return false;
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
    if (vkCreateImage(device_, &ici, nullptr, &slot.src_image) != VK_SUCCESS) return false;

    VkMemoryRequirements ireq{};
    vkGetImageMemoryRequirements(device_, slot.src_image, &ireq);
    const uint32_t imt = findMemoryType(ireq.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    if (imt == UINT32_MAX) return false;

    VkMemoryAllocateInfo imai{};
    imai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    imai.allocationSize = ireq.size;
    imai.memoryTypeIndex = imt;
    if (vkAllocateMemory(device_, &imai, nullptr, &slot.src_mem) != VK_SUCCESS) return false;
    if (vkBindImageMemory(device_, slot.src_image, slot.src_mem, 0) != VK_SUCCESS) return false;
    slot.src_w = w;
    slot.src_h = h;
    return true;
}

void DirectVulkanRenderer::rasterizeTilesToStaging(
    uint8_t* rgba,
    int32_t cols,
    int32_t rows,
    const uint8_t* tiles,
    int32_t tile_count,
    uint8_t ambient_light,
    int32_t hero_col,
    int32_t hero_row,
    float daylight) const noexcept {
    const float day = std::clamp(daylight, 0.0f, 1.0f);
    const float light_mul = std::clamp(static_cast<float>(ambient_light) / 255.0f, 0.15f, 1.0f);

    for (int32_t r = 0; r < rows; ++r) {
        const float sky_t = static_cast<float>(r) / static_cast<float>(std::max(1, rows));
        const uint8_t sky_r = clampU8(static_cast<int>((18.0f + 56.0f * day) * (1.0f - sky_t * 0.35f)));
        const uint8_t sky_g = clampU8(static_cast<int>((14.0f + 36.0f * day) * (1.0f - sky_t * 0.35f)));
        const uint8_t sky_b = clampU8(static_cast<int>((38.0f + 78.0f * day) * (1.0f - sky_t * 0.25f)));
        for (int32_t c = 0; c < cols; ++c) {
            const int32_t idx = r * cols + c;
            const uint8_t mat = (tiles && idx < tile_count) ? tiles[idx] : 0;
            uint8_t cr = sky_r, cg = sky_g, cb = sky_b;
            if (mat != 0) {
                const int grain = static_cast<int>(tileHash(c, r) & 0x0F) - 8;
                switch (mat) {
                    case 1: cr = clampU8(static_cast<int>((74 + grain) * light_mul)); cg = clampU8(static_cast<int>((118 + grain) * light_mul)); cb = clampU8(static_cast<int>((88 + grain) * light_mul)); break;
                    case 2: cr = clampU8(static_cast<int>((104 + grain) * light_mul)); cg = clampU8(static_cast<int>((78 + grain) * light_mul)); cb = clampU8(static_cast<int>((68 + grain) * light_mul)); break;
                    case 3: cr = clampU8(static_cast<int>((86 + grain) * light_mul)); cg = clampU8(static_cast<int>((82 + grain) * light_mul)); cb = clampU8(static_cast<int>((108 + grain) * light_mul)); break;
                    case 4: cr = clampU8(152 + grain); cg = clampU8(232 + (grain / 2)); cb = 255; break;
                    case 5: cr = 255; cg = clampU8(226 + (grain / 2)); cb = clampU8(146 + grain); break;
                    default: cr = clampU8(static_cast<int>((42 + grain / 2) * light_mul)); cg = clampU8(static_cast<int>((36 + grain / 2) * light_mul)); cb = clampU8(static_cast<int>((56 + grain / 2) * light_mul)); break;
                }
            }
            if (c == hero_col && (r == hero_row || r == hero_row - 1)) {
                cr = 248;
                cg = 216;
                cb = 160;
            }
            for (uint32_t py = 0; py < kMinTilePx; ++py) {
                uint8_t* row_ptr = rgba + ((static_cast<size_t>(r) * kMinTilePx + py) * static_cast<size_t>(cols) * kMinTilePx + static_cast<size_t>(c) * kMinTilePx) * 4u;
                for (uint32_t px = 0; px < kMinTilePx; ++px) {
                    writePixel(row_ptr + px * 4u, cr, cg, cb, 255);
                }
            }
        }
    }
}

void DirectVulkanRenderer::workerRenderFrame(const PendingFrame& frame) noexcept {
    if (!lifecycle_.swapchainReady() || lifecycle_.retirementUncertain() ||
        swapchain_ == VK_NULL_HANDLE || frame.cols <= 0 || frame.rows <= 0) {
        return;
    }

    pollPresentationRetirements();

    auto& slot = slots_[frame_cursor_];
    if (slot.submit_failed_after_reset) {
        // Never wait on a fence reset for a failed submit.
        lifecycle_.invalidateGeneration(true);
        fallback_reason_ = "submit_failed_after_reset_fail_closed";
        return;
    }

    if (slot.submit_in_flight) {
        VkResult wait_res = vkWaitForFences(device_, 1, &slot.in_flight, VK_TRUE, kFrameWaitTimeoutNs);
        if (wait_res == VK_TIMEOUT) {
            return;
        }
        if (wait_res != VK_SUCCESS) {
            fallback_reason_ = "vkWaitForFences_failed";
            return;
        }
        slot.submit_in_flight = false;
        if (slot.acquire_sem_index >= 0 &&
            static_cast<size_t>(slot.acquire_sem_index) < acquire_semaphores_.size()) {
            acquire_semaphores_[slot.acquire_sem_index].in_flight_wait = false;
        }
        slot.acquire_sem_index = -1;
        if (slot.has_submitted) {
            staging_ring_.markGpuFenceSignaled(slot.active_lease);
            // Independent presentation retirement is tracked per swapchain image;
            // only release the staging slot when not held by an unretired present.
            staging_ring_.markPresentationReleased(slot.active_lease);
            slot.has_submitted = false;
        }
    }

    const int32_t acq_idx = pickFreeAcquireSemaphore();
    if (acq_idx < 0) {
        fallback_reason_ = "no_free_acquire_semaphore";
        return;
    }
    VkSemaphore acq_sem = acquire_semaphores_[acq_idx].sem;

    BufferLease lease{};
    if (staging_ring_.tryAcquire(++snapshot_rev_, reinterpret_cast<uint64_t>(&slot), 1, lease) != AcquireResult::Acquired) {
        return;
    }

    const int32_t src_w = frame.cols * static_cast<int32_t>(kMinTilePx);
    const int32_t src_h = frame.rows * static_cast<int32_t>(kMinTilePx);
    if (!ensureSlotResources(slot, src_w, src_h)) {
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        fallback_reason_ = "slot_resource_alloc_failed";
        return;
    }

    rasterizeTilesToStaging(
        static_cast<uint8_t*>(slot.staging_mapped),
        frame.cols, frame.rows, frame.tiles.data(), static_cast<int32_t>(frame.tiles.size()),
        frame.ambient_light, frame.hero_col, frame.hero_row, frame.daylight);

    uint32_t img_idx = 0;
    VkResult acq = vkAcquireNextImageKHR(device_, swapchain_, kFrameWaitTimeoutNs, acq_sem, VK_NULL_HANDLE, &img_idx);
    if (acq == VK_TIMEOUT || acq == VK_NOT_READY) {
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        return;
    }
    if (acq == VK_ERROR_OUT_OF_DATE_KHR) {
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        const uint64_t gen = lifecycle_.beginGeneration();
        VkSwapchainKHR old_sw = VK_NULL_HANDLE;
        if (retireCurrentSwapchain(false, true, &old_sw) &&
            !lifecycle_.retirementUncertain() &&
            createSwapchain(static_cast<int32_t>(swapchain_extent_.width),
                            static_cast<int32_t>(swapchain_extent_.height),
                            gen, old_sw)) {
            lifecycle_.markSwapchainReady();
            fallback_reason_ = "awaiting_fresh_present_proof_after_out_of_date";
        }
        return;
    }
    if (acq != VK_SUCCESS && acq != VK_SUBOPTIMAL_KHR) {
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        fallback_reason_ = "vkAcquireNextImageKHR_failed";
        return;
    }

    if (img_idx >= swapchain_images_.size()) {
        // Acquired semaphore wait was not consumed: quarantine it and fail closed.
        acquire_semaphores_[acq_idx].quarantined = true;
        lifecycle_.recordQuarantinedSemaphore();
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        lifecycle_.invalidateGeneration(true);
        fallback_reason_ = "swapchain_image_index_oob_fail_closed";
        return;
    }

    auto& img = swapchain_images_[img_idx];
    // Re-acquiring img_idx on the same generation is an independent presentation retirement signal.
    img.lifecycle.onAcquired(lifecycle_.surfaceGeneration());

    if (!img.lifecycle.canReusePresentSemaphore()) {
        // Wait boundedly on independent present_fence (if enabled) and submit fence.
        if (img.present_fence_submitted && img.present_fence != VK_NULL_HANDLE) {
            if (vkWaitForFences(device_, 1, &img.present_fence, VK_TRUE, kFrameWaitTimeoutNs) != VK_SUCCESS) {
                acquire_semaphores_[acq_idx].quarantined = true;
                lifecycle_.recordQuarantinedSemaphore();
                staging_ring_.markGpuFenceSignaled(lease);
                staging_ring_.markPresentationReleased(lease);
                lifecycle_.invalidateGeneration(true);
                fallback_reason_ = "present_fence_timeout_fail_closed";
                return;
            }
            img.present_fence_submitted = false;
            img.lifecycle.onPresentFenceSignaled();
        }
        if (img.lifecycle.shouldWaitOnSubmitFence() && img.last_submit_fence != VK_NULL_HANDLE) {
            if (vkWaitForFences(device_, 1, &img.last_submit_fence, VK_TRUE, kFrameWaitTimeoutNs) != VK_SUCCESS) {
                acquire_semaphores_[acq_idx].quarantined = true;
                lifecycle_.recordQuarantinedSemaphore();
                staging_ring_.markGpuFenceSignaled(lease);
                staging_ring_.markPresentationReleased(lease);
                lifecycle_.invalidateGeneration(true);
                fallback_reason_ = "image_submit_fence_timeout_fail_closed";
                return;
            }
            img.lifecycle.onSubmitFenceSignaled();
        }
        if (!img.lifecycle.canReusePresentSemaphore()) {
            // Quarantine unconsumed acquire semaphore; never recycle.
            acquire_semaphores_[acq_idx].quarantined = true;
            lifecycle_.recordQuarantinedSemaphore();
            staging_ring_.markGpuFenceSignaled(lease);
            staging_ring_.markPresentationReleased(lease);
            fallback_reason_ = "present_semaphore_not_retired";
            return;
        }
    }

    if (vkResetFences(device_, 1, &slot.in_flight) != VK_SUCCESS ||
        vkResetCommandBuffer(slot.cmd, 0) != VK_SUCCESS) {
        if (img.lifecycle.onAbortedBeforeSubmit()) {
            acquire_semaphores_[acq_idx].quarantined = true;
            lifecycle_.recordQuarantinedSemaphore();
        }
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        fallback_reason_ = "vkReset_failed";
        return;
    }
    img.lifecycle.onFenceReset();

    VkCommandBufferBeginInfo bi{};
    bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    if (vkBeginCommandBuffer(slot.cmd, &bi) != VK_SUCCESS) {
        if (img.lifecycle.onAbortedBeforeSubmit()) {
            acquire_semaphores_[acq_idx].quarantined = true;
            lifecycle_.recordQuarantinedSemaphore();
        }
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        fallback_reason_ = "vkBeginCommandBuffer_failed";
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

    VkImageBlit blit{};
    blit.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    blit.srcOffsets[1] = {src_w, src_h, 1};
    blit.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    blit.dstOffsets[1] = {static_cast<int32_t>(swapchain_extent_.width),
                          static_cast<int32_t>(swapchain_extent_.height), 1};
    vkCmdBlitImage(slot.cmd, slot.src_image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                   dst_img, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                   1, &blit, VK_FILTER_NEAREST);

    transitionImage(slot.cmd, dst_img,
                    VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                    VK_ACCESS_TRANSFER_WRITE_BIT, 0,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT);

    if (vkEndCommandBuffer(slot.cmd) != VK_SUCCESS) {
        if (img.lifecycle.onAbortedBeforeSubmit()) {
            acquire_semaphores_[acq_idx].quarantined = true;
            lifecycle_.recordQuarantinedSemaphore();
        }
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        fallback_reason_ = "vkEndCommandBuffer_failed";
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

    if (vkQueueSubmit(queue_, 1, &si, slot.in_flight) != VK_SUCCESS) {
        // NEVER wait on the fence reset for a submit that failed; quarantine unconsumed semaphore & fail closed.
        slot.submit_in_flight = false;
        slot.submit_failed_after_reset = true;
        if (img.lifecycle.onSubmitFailedAfterReset()) {
            acquire_semaphores_[acq_idx].quarantined = true;
            lifecycle_.recordQuarantinedSemaphore();
        }
        staging_ring_.invalidateGeneration(InvalidationReason::AmbiguousTimeout);
        lifecycle_.invalidateGeneration(true);
        fallback_reason_ = "vkQueueSubmit_failed_fail_closed";
        return;
    }

    img.lifecycle.onSubmitSucceeded();
    img.last_submit_fence = slot.in_flight;
    acquire_semaphores_[acq_idx].in_flight_wait = true;
    slot.submit_in_flight = true;
    slot.submit_failed_after_reset = false;
    slot.acquire_sem_index = acq_idx;
    slot.active_lease = lease;
    slot.has_submitted = true;
    frame_cursor_ = (frame_cursor_ + 1) % kStagingSlotCount;

    VkSwapchainPresentFenceInfoEXT present_fence_info{};
    void* present_pnext = nullptr;
    if (use_present_fence_ && img.present_fence != VK_NULL_HANDLE) {
        if (vkResetFences(device_, 1, &img.present_fence) == VK_SUCCESS) {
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
    pi.pSwapchains = &swapchain_;
    pi.pImageIndices = &img_idx;

    VkResult pres = vkQueuePresentKHR(queue_, &pi);
    img.lifecycle.onPresentSubmitted();
    if (pres == VK_SUCCESS) {
        lifecycle_.onPresentResult(PresentOutcome::Success);
        fallback_reason_ = "none";
    } else if (pres == VK_SUBOPTIMAL_KHR) {
        lifecycle_.onPresentResult(PresentOutcome::Suboptimal);
        fallback_reason_ = "present_suboptimal_recreating";
        const uint64_t gen = lifecycle_.beginGeneration();
        VkSwapchainKHR old_sw = VK_NULL_HANDLE;
        if (retireCurrentSwapchain(false, true, &old_sw) &&
            !lifecycle_.retirementUncertain() &&
            createSwapchain(static_cast<int32_t>(swapchain_extent_.width),
                            static_cast<int32_t>(swapchain_extent_.height),
                            gen, old_sw)) {
            lifecycle_.markSwapchainReady();
        }
    } else if (pres == VK_ERROR_OUT_OF_DATE_KHR) {
        lifecycle_.onPresentResult(PresentOutcome::OutOfDate);
        fallback_reason_ = "present_out_of_date_recreating";
        const uint64_t gen = lifecycle_.beginGeneration();
        VkSwapchainKHR old_sw = VK_NULL_HANDLE;
        if (retireCurrentSwapchain(false, true, &old_sw) &&
            !lifecycle_.retirementUncertain() &&
            createSwapchain(static_cast<int32_t>(swapchain_extent_.width),
                            static_cast<int32_t>(swapchain_extent_.height),
                            gen, old_sw)) {
            lifecycle_.markSwapchainReady();
        }
    } else {
        lifecycle_.onPresentResult(PresentOutcome::Error);
        lifecycle_.invalidateGeneration(true);
        fallback_reason_ = "vkQueuePresentKHR_failed_fail_closed";
    }
}

} // namespace eidolith::lumen
