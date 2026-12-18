// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <vulkan/vulkan.h>
#include <cstring>
#include <vector>

namespace eidolith::ahb {
enum class LoaderSupport { available, absent, error };
inline LoaderSupport androidBufferLoader() noexcept {
    uint32_t version = VK_API_VERSION_1_0;
    const auto enumerate = reinterpret_cast<PFN_vkEnumerateInstanceVersion>(
        vkGetInstanceProcAddr(nullptr, "vkEnumerateInstanceVersion"));
    if (enumerate && enumerate(&version) != VK_SUCCESS) return LoaderSupport::error;
    return !enumerate || version < VK_API_VERSION_1_1 ? LoaderSupport::absent : LoaderSupport::available;
}

enum class AndroidBufferExtensions { supported, absent, error };
inline AndroidBufferExtensions androidBufferExtensions(VkPhysicalDevice device) {
    VkPhysicalDeviceProperties properties{};
    vkGetPhysicalDeviceProperties(device, &properties);
    if (properties.apiVersion < VK_API_VERSION_1_1) return AndroidBufferExtensions::absent;
    uint32_t count = 0;
    if (vkEnumerateDeviceExtensionProperties(device, nullptr, &count, nullptr) != VK_SUCCESS || count > 512)
        return AndroidBufferExtensions::error;
    if (!count) return AndroidBufferExtensions::absent;
    std::vector<VkExtensionProperties> available(count);
    if (vkEnumerateDeviceExtensionProperties(device, nullptr, &count, available.data()) != VK_SUCCESS)
        return AndroidBufferExtensions::error;
    bool ahb = false, foreign = false;
    for (uint32_t i = 0; i < count; ++i) {
        ahb |= std::strcmp(available[i].extensionName, VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME) == 0;
        foreign |= std::strcmp(available[i].extensionName, VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME) == 0;
    }
    return ahb && foreign ? AndroidBufferExtensions::supported : AndroidBufferExtensions::absent;
}
} // namespace eidolith::ahb
