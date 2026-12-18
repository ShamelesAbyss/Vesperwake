// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_chunk_copy_plan.hpp"
#include <android/hardware_buffer.h>
#include <vulkan/vulkan.h>

namespace eidolith::ahb::field_export {
constexpr auto handle=VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;
constexpr auto format=VK_FORMAT_R8G8B8A8_UNORM;
constexpr auto side=chunk_copy::chunkSide;
constexpr VkImageUsageFlags usage=VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT |
                                 VK_IMAGE_USAGE_TRANSFER_DST_BIT;
constexpr uint64_t needed=AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE|AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;
constexpr uint64_t refused=AHARDWAREBUFFER_USAGE_PROTECTED_CONTENT|AHARDWAREBUFFER_USAGE_GPU_MIPMAP_COMPLETE;

inline VkResult inspect(PFN_vkGetPhysicalDeviceImageFormatProperties2 query,VkPhysicalDevice physical) noexcept {
    VkPhysicalDeviceExternalImageFormatInfo type{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_IMAGE_FORMAT_INFO};
    type.handleType=handle;
    VkPhysicalDeviceImageFormatInfo2 request{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_FORMAT_INFO_2};
    request.pNext=&type; request.format=format;request.type=VK_IMAGE_TYPE_2D;
    request.tiling=VK_IMAGE_TILING_OPTIMAL;request.usage=usage;
    VkAndroidHardwareBufferUsageANDROID android{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_USAGE_ANDROID};
    VkExternalImageFormatProperties external{VK_STRUCTURE_TYPE_EXTERNAL_IMAGE_FORMAT_PROPERTIES};
    external.pNext=&android;
    VkImageFormatProperties2 support{VK_STRUCTURE_TYPE_IMAGE_FORMAT_PROPERTIES_2};
    support.pNext=&external;
    const auto result=query(physical,&request,&support);
    if (result!=VK_SUCCESS) return result;
    const auto& ext=external.externalMemoryProperties;
    const auto& image=support.imageFormatProperties;
    return (ext.externalMemoryFeatures&VK_EXTERNAL_MEMORY_FEATURE_EXPORTABLE_BIT) &&
           (ext.compatibleHandleTypes&handle) && (android.androidHardwareBufferUsage&needed)==needed &&
           !(android.androidHardwareBufferUsage&refused) && image.maxExtent.width>=side &&
           image.maxExtent.height>=side && image.maxExtent.depth && image.maxMipLevels &&
           image.maxArrayLayers && (image.sampleCounts&VK_SAMPLE_COUNT_1_BIT)
           ? VK_SUCCESS : VK_ERROR_FORMAT_NOT_SUPPORTED;
}

struct Output { VkResult status; AHardwareBuffer* reference{}; };

// On failure the caller still owns any successfully created image/memory.
// Returned AHB holds one acquired reference; no CPU usage is requested.
inline Output allocate(VkDevice device,VkPhysicalDevice physical,VkImage& image,VkDeviceMemory& memory) noexcept {
    const auto exportMemory=reinterpret_cast<PFN_vkGetMemoryAndroidHardwareBufferANDROID>(
        vkGetDeviceProcAddr(device,"vkGetMemoryAndroidHardwareBufferANDROID"));
    if (!exportMemory) return {VK_ERROR_FORMAT_NOT_SUPPORTED};
    VkPhysicalDeviceMemoryProperties heaps{};
    vkGetPhysicalDeviceMemoryProperties(physical,&heaps);
    uint32_t index=UINT32_MAX;
    for (uint32_t i=0;i<heaps.memoryTypeCount && i<VK_MAX_MEMORY_TYPES;++i) {
        const auto flags=heaps.memoryTypes[i].propertyFlags;
        if ((flags&VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT) &&
            !(flags&(VK_MEMORY_PROPERTY_PROTECTED_BIT|VK_MEMORY_PROPERTY_LAZILY_ALLOCATED_BIT))) {
            index=i; break;
        }
    }
    if (index==UINT32_MAX) return {VK_ERROR_FORMAT_NOT_SUPPORTED};
    VkExternalMemoryImageCreateInfo external{VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO};
    external.handleTypes=handle;
    VkImageCreateInfo request{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    request.pNext=&external;request.imageType=VK_IMAGE_TYPE_2D;request.format=format;
    request.extent={side,side,1};request.mipLevels=1;request.arrayLayers=1;
    request.samples=VK_SAMPLE_COUNT_1_BIT;request.tiling=VK_IMAGE_TILING_OPTIMAL;
    request.usage=usage;request.sharingMode=VK_SHARING_MODE_EXCLUSIVE;request.initialLayout=VK_IMAGE_LAYOUT_UNDEFINED;
    VkImage imageOut{};
    auto result=vkCreateImage(device,&request,nullptr,&imageOut);
    if (result!=VK_SUCCESS) return {result};
    image=imageOut;
    VkMemoryDedicatedAllocateInfo dedicated{VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO};
    dedicated.image=image;
    VkExportMemoryAllocateInfo exportable{VK_STRUCTURE_TYPE_EXPORT_MEMORY_ALLOCATE_INFO};
    exportable.pNext=&dedicated;exportable.handleTypes=handle;
    VkMemoryAllocateInfo allocation{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    allocation.pNext=&exportable;
    allocation.allocationSize=0; // VUID-01874; no unbound image memory query.
    allocation.memoryTypeIndex=index;
    VkDeviceMemory memoryOut{};
    result=vkAllocateMemory(device,&allocation,nullptr,&memoryOut);
    if (result!=VK_SUCCESS) return {result};
    memory=memoryOut;
    result=vkBindImageMemory(device,image,memory,0);
    if (result!=VK_SUCCESS) return {result};
    VkMemoryGetAndroidHardwareBufferInfoANDROID info{VK_STRUCTURE_TYPE_MEMORY_GET_ANDROID_HARDWARE_BUFFER_INFO_ANDROID};
    info.memory=memory;
    AHardwareBuffer* buffer{};
    result=exportMemory(device,&info,&buffer); // VUID-01883; bind precedes export.
    return {result, result==VK_SUCCESS ? buffer : nullptr};
}

inline bool consumer(AHardwareBuffer* buffer) noexcept {
    if (!buffer) return false;
    AHardwareBuffer_Desc d{};
    AHardwareBuffer_describe(buffer,&d);
    return d.width==side && d.height==side && d.layers==1 &&
           d.format==AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM && (d.usage&needed)==needed && !(d.usage&refused);
}
}
