// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_ahb_rect_export_plan.hpp"
#include <android/hardware_buffer.h>
#include <vulkan/vulkan.h>

namespace eidolith::ahb::rect {
constexpr auto handle=VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;
constexpr auto format=VK_FORMAT_R8G8B8A8_UNORM;
constexpr VkImageUsageFlags usage(bool color,bool imageReadback=false) noexcept {
    return VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT |
          (imageReadback ? VkImageUsageFlags(VK_IMAGE_USAGE_TRANSFER_SRC_BIT) : VkImageUsageFlags(0)) |
          (color ? VkImageUsageFlags(VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT) : VkImageUsageFlags(0));
}
constexpr Flags flags{AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM,
    AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE, AHARDWAREBUFFER_USAGE_COMPOSER_OVERLAY,
    AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT,
    AHARDWAREBUFFER_USAGE_PROTECTED_CONTENT | AHARDWAREBUFFER_USAGE_GPU_MIPMAP_COMPLETE |
    AHARDWAREBUFFER_USAGE_CPU_READ_MASK | AHARDWAREBUFFER_USAGE_CPU_WRITE_MASK};
struct Assessment { VkResult status; Check metadata=Check::ok; };
inline Assessment inspect(PFN_vkGetPhysicalDeviceImageFormatProperties2 query,VkPhysicalDevice physical,Size size,bool color,bool imageReadback=false) noexcept {
    if (!valid(size)) return {VK_ERROR_FORMAT_NOT_SUPPORTED,Check::extent};
    if (!query || !physical) return {VK_ERROR_INITIALIZATION_FAILED};
    VkPhysicalDeviceExternalImageFormatInfo type{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_IMAGE_FORMAT_INFO};
    type.handleType=handle;
    VkPhysicalDeviceImageFormatInfo2 request{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_FORMAT_INFO_2};
    request.pNext=&type; request.format=format;request.type=VK_IMAGE_TYPE_2D;
    request.tiling=VK_IMAGE_TILING_OPTIMAL;request.usage=usage(color,imageReadback);
    VkAndroidHardwareBufferUsageANDROID android{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_USAGE_ANDROID};
    VkExternalImageFormatProperties external{VK_STRUCTURE_TYPE_EXTERNAL_IMAGE_FORMAT_PROPERTIES};
    external.pNext=&android;
    VkImageFormatProperties2 support{VK_STRUCTURE_TYPE_IMAGE_FORMAT_PROPERTIES_2};
    support.pNext=&external;
    const auto result=query(physical,&request,&support);
    if (result!=VK_SUCCESS) return {result};
    const auto& ext=external.externalMemoryProperties;
    const auto& image=support.imageFormatProperties;
    if (!(ext.externalMemoryFeatures&VK_EXTERNAL_MEMORY_FEATURE_EXPORTABLE_BIT) ||
        !(ext.compatibleHandleTypes&handle) || !image.maxExtent.depth || !image.maxMipLevels ||
        !image.maxArrayLayers || !(image.sampleCounts&VK_SAMPLE_COUNT_1_BIT))
        return {VK_ERROR_FORMAT_NOT_SUPPORTED};
    if (image.maxExtent.width<size.width || image.maxExtent.height<size.height)
        return {VK_ERROR_FORMAT_NOT_SUPPORTED,Check::extent};
    const auto m=check(size,color,{size,flags.rgba8,1,android.androidHardwareBufferUsage},flags,false);
    return {m==Check::ok ? VK_SUCCESS : VK_ERROR_FORMAT_NOT_SUPPORTED,m};
}

struct Output { VkResult status; Check metadata=Check::ok; AHardwareBuffer* reference{}; Meta actual{}; };

inline Meta describe(AHardwareBuffer* buffer) noexcept {
    AHardwareBuffer_Desc d{};
    if (buffer) AHardwareBuffer_describe(buffer,&d);
    return {{d.width,d.height},d.format,d.layers,d.usage};
}

// A subsequent Java wrapper must come from the exact acquired reference via trusted JNI.
// Metadata equality is a consistency check, never an identity/presentation/fence proof.
inline bool matches_wrapped_java(const Output& o,Meta java) noexcept {
    return o.status==VK_SUCCESS && o.reference && same(o.actual,java);
}

// On failure the caller still owns any successfully created image/memory.
// Returned AHB holds one acquired reference; no CPU usage is requested.
// requirements must be the enabled Vulkan 1.3 or VK_KHR_maintenance4 entry point.
inline Output allocate(PFN_vkGetPhysicalDeviceImageFormatProperties2 query,
                       PFN_vkGetDeviceImageMemoryRequirements requirements,VkDevice device,
                       VkPhysicalDevice physical,Size size,bool color,
                       VkImage& image,VkDeviceMemory& memory,bool imageReadback=false) noexcept {
    if (!device || image || memory) return {VK_ERROR_INITIALIZATION_FAILED};
    if (!requirements) return {VK_ERROR_FEATURE_NOT_PRESENT};
    if (imageReadback && !color) return {VK_ERROR_FORMAT_NOT_SUPPORTED,Check::color};
    const auto supported=inspect(query,physical,size,color,imageReadback);
    if (supported.status!=VK_SUCCESS) return {supported.status,supported.metadata};
    const auto exportMemory=reinterpret_cast<PFN_vkGetMemoryAndroidHardwareBufferANDROID>(
        vkGetDeviceProcAddr(device,"vkGetMemoryAndroidHardwareBufferANDROID"));
    if (!exportMemory) return {VK_ERROR_FORMAT_NOT_SUPPORTED};
    VkPhysicalDeviceMemoryProperties heaps{};
    vkGetPhysicalDeviceMemoryProperties(physical,&heaps);
    uint32_t types[VK_MAX_MEMORY_TYPES]{};
    for (uint32_t i=0;i<heaps.memoryTypeCount && i<VK_MAX_MEMORY_TYPES;++i)
        types[i]=heaps.memoryTypes[i].propertyFlags;
    VkExternalMemoryImageCreateInfo external{VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO};
    external.handleTypes=handle;
    VkImageCreateInfo request{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    request.pNext=&external;request.imageType=VK_IMAGE_TYPE_2D;request.format=format;
    request.extent={size.width,size.height,1};request.mipLevels=1;request.arrayLayers=1;
    request.samples=VK_SAMPLE_COUNT_1_BIT;request.tiling=VK_IMAGE_TILING_OPTIMAL;
    request.usage=usage(color,imageReadback);request.sharingMode=VK_SHARING_MODE_EXCLUSIVE;request.initialLayout=VK_IMAGE_LAYOUT_UNDEFINED;
    // Maintenance4 queries exact create info without an unbound VkImage (01897).
    // This is a standard Vulkan format with no VkExternalFormatANDROID (06996).
    VkDeviceImageMemoryRequirements deviceQuery{VK_STRUCTURE_TYPE_DEVICE_IMAGE_MEMORY_REQUIREMENTS};
    deviceQuery.pCreateInfo=&request;
    VkMemoryRequirements2 supportedMemory{VK_STRUCTURE_TYPE_MEMORY_REQUIREMENTS_2};
    requirements(device,&deviceQuery,&supportedMemory);
    const auto index=memory_type(types,heaps.memoryTypeCount,supportedMemory.memoryRequirements.memoryTypeBits,
        {VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT,VK_MEMORY_PROPERTY_PROTECTED_BIT,
         VK_MEMORY_PROPERTY_LAZILY_ALLOCATED_BIT,VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT});
    if (index==UINT32_MAX) return {VK_ERROR_FEATURE_NOT_PRESENT};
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
    if (result!=VK_SUCCESS) return {result};
    if (!buffer) return {VK_ERROR_INITIALIZATION_FAILED};
    const auto actual=describe(buffer);
    const auto m=check(size,color,actual,flags,true);
    if (m!=Check::ok) {
        AHardwareBuffer_release(buffer);
        return {VK_ERROR_FORMAT_NOT_SUPPORTED,m,nullptr,actual};
    }
    return {VK_SUCCESS,Check::ok,buffer,actual};
}
}
