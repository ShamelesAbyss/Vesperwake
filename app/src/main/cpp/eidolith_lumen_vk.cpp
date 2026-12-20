// SPDX-License-Identifier: Apache-2.0
#include "eidolith_lumen_vk.hpp"

#include <android/log.h>
#include <vulkan/vulkan_android.h>

#include <algorithm>
#include <cmath>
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

} // namespace

DirectVulkanRenderer::~DirectVulkanRenderer() noexcept {
    detachSurface();
    if (device_ != VK_NULL_HANDLE) {
        vkDeviceWaitIdle(device_);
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
    if (instance_ != VK_NULL_HANDLE) {
        vkDestroyInstance(instance_, nullptr);
        instance_ = VK_NULL_HANDLE;
    }
}

bool DirectVulkanRenderer::ensureDevice() noexcept {
    if (device_ != VK_NULL_HANDLE) return true;

    VkApplicationInfo app_info{};
    app_info.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    app_info.pApplicationName = "Vesperwake-EIDOLITH";
    app_info.applicationVersion = VK_MAKE_VERSION(0, 0, 3);
    app_info.pEngineName = "EIDOLITH-LUMEN";
    app_info.engineVersion = VK_MAKE_VERSION(2, 0, 0);
    app_info.apiVersion = VK_API_VERSION_1_1;

    const char* inst_exts[] = {
        VK_KHR_SURFACE_EXTENSION_NAME,
        VK_KHR_ANDROID_SURFACE_EXTENSION_NAME,
    };
    VkInstanceCreateInfo inst_ci{};
    inst_ci.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    inst_ci.pApplicationInfo = &app_info;
    inst_ci.enabledExtensionCount = 2;
    inst_ci.ppEnabledExtensionNames = inst_exts;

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

    const float prio = 1.0f;
    VkDeviceQueueCreateInfo qci{};
    qci.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
    qci.queueFamilyIndex = queue_family_;
    qci.queueCount = 1;
    qci.pQueuePriorities = &prio;

    const char* dev_exts[] = {VK_KHR_SWAPCHAIN_EXTENSION_NAME};
    VkDeviceCreateInfo dci{};
    dci.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
    dci.queueCreateInfoCount = 1;
    dci.pQueueCreateInfos = &qci;
    dci.enabledExtensionCount = 1;
    dci.ppEnabledExtensionNames = dev_exts;

    if (vkCreateDevice(phys_device_, &dci, nullptr, &device_) != VK_SUCCESS) {
        fallback_reason_ = "vkCreateDevice_failed";
        return false;
    }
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
        VkSemaphoreCreateInfo sci{};
        sci.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        VkFenceCreateInfo fci{};
        fci.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        fci.flags = VK_FENCE_CREATE_SIGNALED_BIT;
        if (vkCreateSemaphore(device_, &sci, nullptr, &slot.img_available) != VK_SUCCESS ||
            vkCreateFence(device_, &fci, nullptr, &slot.in_flight) != VK_SUCCESS) {
            fallback_reason_ = "vkCreateSync_failed";
            return false;
        }
    }

    __android_log_print(ANDROID_LOG_INFO, LUMEN_LOG_TAG,
                        "LUMEN Direct Vulkan ready on %s (API %u.%u.%u)",
                        device_name_.c_str(),
                        VK_VERSION_MAJOR(api_version_),
                        VK_VERSION_MINOR(api_version_),
                        VK_VERSION_PATCH(api_version_));
    return true;
}

bool DirectVulkanRenderer::attachSurface(ANativeWindow* window, int32_t width, int32_t height) noexcept {
    if (!window) {
        fallback_reason_ = "null_native_window";
        return false;
    }
    detachSurface();
    if (!ensureDevice()) {
        active_ = false;
        return false;
    }

    window_ = window;
    ANativeWindow_acquire(window_);

    VkAndroidSurfaceCreateInfoKHR sci{};
    sci.sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;
    sci.window = window_;
    if (vkCreateAndroidSurfaceKHR(instance_, &sci, nullptr, &surface_) != VK_SUCCESS) {
        fallback_reason_ = "vkCreateAndroidSurfaceKHR_failed";
        ANativeWindow_release(window_);
        window_ = nullptr;
        active_ = false;
        return false;
    }

    VkBool32 supported = VK_FALSE;
    vkGetPhysicalDeviceSurfaceSupportKHR(phys_device_, queue_family_, surface_, &supported);
    if (!supported) {
        fallback_reason_ = "surface_present_unsupported";
        detachSurface();
        return false;
    }

    if (!createSwapchain(width, height)) {
        detachSurface();
        return false;
    }
    active_ = true;
    fallback_reason_ = "none";
    return true;
}

bool DirectVulkanRenderer::createSwapchain(int32_t width, int32_t height) noexcept {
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
    swci.presentMode = VK_PRESENT_MODE_FIFO_KHR; // Always supported by Vulkan spec.
    swci.clipped = VK_TRUE;
    swci.oldSwapchain = VK_NULL_HANDLE;

    if (vkCreateSwapchainKHR(device_, &swci, nullptr, &swapchain_) != VK_SUCCESS) {
        fallback_reason_ = "vkCreateSwapchainKHR_failed";
        return false;
    }
    swapchain_format_ = chosen.format;
    swapchain_extent_ = extent;

    uint32_t sc_count = 0;
    vkGetSwapchainImagesKHR(device_, swapchain_, &sc_count, nullptr);
    swapchain_images_.resize(sc_count);
    vkGetSwapchainImagesKHR(device_, swapchain_, &sc_count, swapchain_images_.data());

    render_finished_semaphores_.assign(sc_count, VK_NULL_HANDLE);
    VkSemaphoreCreateInfo sci{};
    sci.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
    for (uint32_t i = 0; i < sc_count; ++i) {
        if (vkCreateSemaphore(device_, &sci, nullptr, &render_finished_semaphores_[i]) != VK_SUCCESS) {
            fallback_reason_ = "vkCreatePresentSemaphore_failed";
            for (VkSemaphore sem : render_finished_semaphores_) {
                if (sem != VK_NULL_HANDLE) vkDestroySemaphore(device_, sem, nullptr);
            }
            render_finished_semaphores_.clear();
            images_in_flight_.clear();
            vkDestroySwapchainKHR(device_, swapchain_, nullptr);
            swapchain_ = VK_NULL_HANDLE;
            swapchain_images_.clear();
            swapchain_extent_ = {0, 0};
            return false;
        }
    }
    images_in_flight_.assign(sc_count, VK_NULL_HANDLE);
    ++swapchain_recreations_;
    return true;
}

void DirectVulkanRenderer::destroySwapchain() noexcept {
    if (device_ != VK_NULL_HANDLE) {
        vkDeviceWaitIdle(device_);
        for (VkSemaphore sem : render_finished_semaphores_) {
            if (sem != VK_NULL_HANDLE) vkDestroySemaphore(device_, sem, nullptr);
        }
        if (swapchain_ != VK_NULL_HANDLE) {
            vkDestroySwapchainKHR(device_, swapchain_, nullptr);
            swapchain_ = VK_NULL_HANDLE;
        }
    }
    render_finished_semaphores_.clear();
    images_in_flight_.clear();
    swapchain_images_.clear();
    swapchain_extent_ = {0, 0};
}

bool DirectVulkanRenderer::resize(int32_t width, int32_t height) noexcept {
    if (surface_ == VK_NULL_HANDLE || device_ == VK_NULL_HANDLE || width <= 0 || height <= 0) {
        return false;
    }
    staging_ring_.invalidateGeneration(InvalidationReason::LifecycleReset);
    destroySwapchain();
    // Safe retirement after vkDeviceWaitIdle inside destroySwapchain().
    for (auto& slot : slots_) {
        if (slot.has_submitted) {
            staging_ring_.releaseQuarantinedSlot(
                QuarantineWitness::fromLease(slot.active_lease));
            slot.has_submitted = false;
        }
    }
    active_ = createSwapchain(width, height);
    if (active_) fallback_reason_ = "none";
    return active_;
}

void DirectVulkanRenderer::detachSurface() noexcept {
    active_ = false;
    staging_ring_.invalidateGeneration(InvalidationReason::SurfaceLost);
    if (device_ != VK_NULL_HANDLE) {
        destroySwapchain();
    }
    // Safe retirement after vkDeviceWaitIdle inside destroySwapchain().
    for (auto& slot : slots_) {
        if (slot.has_submitted) {
            staging_ring_.releaseQuarantinedSlot(
                QuarantineWitness::fromLease(slot.active_lease));
            slot.has_submitted = false;
        }
    }
    if (surface_ != VK_NULL_HANDLE && instance_ != VK_NULL_HANDLE) {
        vkDestroySurfaceKHR(instance_, surface_, nullptr);
        surface_ = VK_NULL_HANDLE;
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
    if (slot.img_available != VK_NULL_HANDLE) {
        vkDestroySemaphore(device_, slot.img_available, nullptr);
        slot.img_available = VK_NULL_HANDLE;
    }
    if (slot.in_flight != VK_NULL_HANDLE) {
        vkDestroyFence(device_, slot.in_flight, nullptr);
        slot.in_flight = VK_NULL_HANDLE;
    }
    slot.staging_capacity = 0;
    slot.src_w = 0;
    slot.src_h = 0;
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
                    case 1: cr = clampU8(static_cast<int>((74 + grain) * light_mul)); cg = clampU8(static_cast<int>((118 + grain) * light_mul)); cb = clampU8(static_cast<int>((88 + grain) * light_mul)); break; // Moss
                    case 2: cr = clampU8(static_cast<int>((104 + grain) * light_mul)); cg = clampU8(static_cast<int>((78 + grain) * light_mul)); cb = clampU8(static_cast<int>((68 + grain) * light_mul)); break; // Earth
                    case 3: cr = clampU8(static_cast<int>((86 + grain) * light_mul)); cg = clampU8(static_cast<int>((82 + grain) * light_mul)); cb = clampU8(static_cast<int>((108 + grain) * light_mul)); break; // Stone
                    case 4: cr = clampU8(152 + grain); cg = clampU8(232 + (grain / 2)); cb = 255; break; // Natural Lumen (emissive)
                    case 5: cr = 255; cg = clampU8(226 + (grain / 2)); cb = clampU8(146 + grain); break; // Installed Lumen (warm emissive)
                    default: cr = clampU8(static_cast<int>((42 + grain / 2) * light_mul)); cg = clampU8(static_cast<int>((36 + grain / 2) * light_mul)); cb = clampU8(static_cast<int>((56 + grain / 2) * light_mul)); break; // Bedrock
                }
            }
            if (c == hero_col && (r == hero_row || r == hero_row - 1)) {
                cr = 248;
                cg = 216;
                cb = 160;
            }
            // Write crisp pixel block (kMinTilePx is kept small for high FPS + clean nearest blit).
            for (uint32_t py = 0; py < kMinTilePx; ++py) {
                uint8_t* row_ptr = rgba + ((static_cast<size_t>(r) * kMinTilePx + py) * static_cast<size_t>(cols) * kMinTilePx + static_cast<size_t>(c) * kMinTilePx) * 4u;
                for (uint32_t px = 0; px < kMinTilePx; ++px) {
                    writePixel(row_ptr + px * 4u, cr, cg, cb, 255);
                }
            }
        }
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
    if (!active_ || swapchain_ == VK_NULL_HANDLE || cols <= 0 || rows <= 0 ||
        cols > 128 || rows > 128) {
        return false;
    }

    auto& slot = slots_[frame_cursor_];

    // Bounded wait strictly on THIS slot's fence (no vkDeviceWaitIdle or infinite wait in frame loop).
    VkResult wait_res = vkWaitForFences(device_, 1, &slot.in_flight, VK_TRUE, kFrameWaitTimeoutNs);
    if (wait_res == VK_TIMEOUT) {
        return false;
    }
    if (wait_res != VK_SUCCESS) {
        fallback_reason_ = "vkWaitForFences_failed";
        return false;
    }
    if (slot.has_submitted) {
        staging_ring_.markGpuFenceSignaled(slot.active_lease);
        staging_ring_.markPresentationReleased(slot.active_lease);
        slot.has_submitted = false;
    }

    BufferLease lease{};
    if (staging_ring_.tryAcquire(++snapshot_rev_, reinterpret_cast<uint64_t>(&slot), 1, lease) != AcquireResult::Acquired) {
        return false;
    }

    const int32_t src_w = cols * static_cast<int32_t>(kMinTilePx);
    const int32_t src_h = rows * static_cast<int32_t>(kMinTilePx);
    if (!ensureSlotResources(slot, src_w, src_h)) {
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        fallback_reason_ = "slot_resource_alloc_failed";
        return false;
    }

    rasterizeTilesToStaging(
        static_cast<uint8_t*>(slot.staging_mapped),
        cols, rows, tiles, tile_count, ambient_light, hero_col, hero_row, daylight);

    uint32_t img_idx = 0;
    VkResult acq = vkAcquireNextImageKHR(device_, swapchain_, kFrameWaitTimeoutNs, slot.img_available, VK_NULL_HANDLE, &img_idx);
    if (acq == VK_TIMEOUT || acq == VK_NOT_READY) {
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        return false;
    }
    if (acq == VK_ERROR_OUT_OF_DATE_KHR) {
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        resize(static_cast<int32_t>(swapchain_extent_.width), static_cast<int32_t>(swapchain_extent_.height));
        return false;
    }
    if (acq != VK_SUCCESS && acq != VK_SUBOPTIMAL_KHR) {
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        fallback_reason_ = "vkAcquireNextImageKHR_failed";
        return false;
    }

    if (img_idx >= swapchain_images_.size() || img_idx >= render_finished_semaphores_.size() ||
        img_idx >= images_in_flight_.size()) {
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        fallback_reason_ = "swapchain_image_index_oob";
        resize(static_cast<int32_t>(swapchain_extent_.width), static_cast<int32_t>(swapchain_extent_.height));
        return false;
    }

    // Ensure the acquired swapchain image (and its dedicated presentation semaphore)
    // is no longer in flight on any earlier submission.
    if (images_in_flight_[img_idx] != VK_NULL_HANDLE && images_in_flight_[img_idx] != slot.in_flight) {
        VkResult img_wait = vkWaitForFences(device_, 1, &images_in_flight_[img_idx], VK_TRUE, kFrameWaitTimeoutNs);
        if (img_wait != VK_SUCCESS) {
            staging_ring_.markGpuFenceSignaled(lease);
            staging_ring_.markPresentationReleased(lease);
            resize(static_cast<int32_t>(swapchain_extent_.width), static_cast<int32_t>(swapchain_extent_.height));
            return false;
        }
    }

    if (vkResetFences(device_, 1, &slot.in_flight) != VK_SUCCESS ||
        vkResetCommandBuffer(slot.cmd, 0) != VK_SUCCESS) {
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        fallback_reason_ = "vkReset_failed";
        resize(static_cast<int32_t>(swapchain_extent_.width), static_cast<int32_t>(swapchain_extent_.height));
        return false;
    }

    VkCommandBufferBeginInfo bi{};
    bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    if (vkBeginCommandBuffer(slot.cmd, &bi) != VK_SUCCESS) {
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        fallback_reason_ = "vkBeginCommandBuffer_failed";
        resize(static_cast<int32_t>(swapchain_extent_.width), static_cast<int32_t>(swapchain_extent_.height));
        return false;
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

    VkImage dst_img = swapchain_images_[img_idx];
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
        staging_ring_.markGpuFenceSignaled(lease);
        staging_ring_.markPresentationReleased(lease);
        fallback_reason_ = "vkEndCommandBuffer_failed";
        resize(static_cast<int32_t>(swapchain_extent_.width), static_cast<int32_t>(swapchain_extent_.height));
        return false;
    }

    VkSemaphore present_sem = render_finished_semaphores_[img_idx];
    const VkPipelineStageFlags wait_stage = VK_PIPELINE_STAGE_TRANSFER_BIT;
    VkSubmitInfo si{};
    si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    si.waitSemaphoreCount = 1;
    si.pWaitSemaphores = &slot.img_available;
    si.pWaitDstStageMask = &wait_stage;
    si.commandBufferCount = 1;
    si.pCommandBuffers = &slot.cmd;
    si.signalSemaphoreCount = 1;
    si.pSignalSemaphores = &present_sem;

    if (vkQueueSubmit(queue_, 1, &si, slot.in_flight) != VK_SUCCESS) {
        staging_ring_.invalidateGeneration(InvalidationReason::AmbiguousTimeout);
        fallback_reason_ = "vkQueueSubmit_failed";
        return false;
    }

    images_in_flight_[img_idx] = slot.in_flight;
    slot.active_lease = lease;
    slot.has_submitted = true;
    frame_cursor_ = (frame_cursor_ + 1) % kStagingSlotCount;

    VkPresentInfoKHR pi{};
    pi.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
    pi.waitSemaphoreCount = 1;
    pi.pWaitSemaphores = &present_sem;
    pi.swapchainCount = 1;
    pi.pSwapchains = &swapchain_;
    pi.pImageIndices = &img_idx;

    VkResult pres = vkQueuePresentKHR(queue_, &pi);
    if (pres == VK_ERROR_OUT_OF_DATE_KHR || pres == VK_SUBOPTIMAL_KHR) {
        resize(static_cast<int32_t>(swapchain_extent_.width), static_cast<int32_t>(swapchain_extent_.height));
        return true;
    }
    if (pres != VK_SUCCESS) {
        fallback_reason_ = "vkQueuePresentKHR_failed";
        return false;
    }
    ++frames_presented_;
    return true;
}

std::string DirectVulkanRenderer::backendInfoJson() const {
    char buf[512];
    std::snprintf(
        buf, sizeof(buf),
        "{\"active_backend\":\"%s\",\"device_name\":\"%s\",\"api_version\":\"%u.%u.%u\","
        "\"swapchain_width\":%u,\"swapchain_height\":%u,\"frames_presented\":%llu,"
        "\"swapchain_recreations\":%llu,\"surface_generation\":%llu,\"fallback_reason\":\"%s\"}",
        active_ ? "DIRECT_VULKAN" : "CANVAS_FALLBACK",
        device_name_.c_str(),
        VK_VERSION_MAJOR(api_version_),
        VK_VERSION_MINOR(api_version_),
        VK_VERSION_PATCH(api_version_),
        swapchain_extent_.width,
        swapchain_extent_.height,
        static_cast<unsigned long long>(frames_presented_),
        static_cast<unsigned long long>(swapchain_recreations_),
        static_cast<unsigned long long>(staging_ring_.currentGeneration()),
        fallback_reason_.c_str());
    return std::string(buf);
}

} // namespace eidolith::lumen
