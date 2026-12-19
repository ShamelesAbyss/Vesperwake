// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <vulkan/vulkan.h>

namespace eidolith::normalized_wsi {
struct Selection {
    VkSurfaceFormatKHR format{};
    VkSurfaceTransformFlagBitsKHR transform{};
};
constexpr Selection select(const VkSurfaceFormatKHR* available,uint32_t count,
                           VkSurfaceTransformFlagsKHR supported) noexcept {
    if(!available||!count||count>64||!(supported&VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR))return {};
    VkSurfaceFormatKHR bgra{};
    for(uint32_t k=0;k<count;++k) {
        auto f=available[k];
        if(f.colorSpace!=VK_COLOR_SPACE_SRGB_NONLINEAR_KHR)continue;
        if(count==1&&f.format==VK_FORMAT_UNDEFINED)f.format=VK_FORMAT_R8G8B8A8_UNORM;
        if(f.format==VK_FORMAT_R8G8B8A8_UNORM)return {f,VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR};
        if(f.format==VK_FORMAT_B8G8R8A8_UNORM)bgra=f;
    }
    return bgra.format==VK_FORMAT_UNDEFINED?Selection{}:Selection{bgra,VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR};
}
// Strict renderer only: dest is already TRANSFER_DST and extent has been matched.
// RGBA direct uses native GPU-produced byte representation. BGRA goes through
// Vulkan format conversion, never a raw RGBA copy into a BGRA image.
inline void record(VkCommandBuffer cmd,VkBuffer rgba,VkImage intermediate,VkImage dest,VkExtent2D extent) {
    VkBufferImageCopy copy{};
    copy.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1};copy.imageExtent={extent.width,extent.height,1};
    if(!intermediate) {
        vkCmdCopyBufferToImage(cmd,rgba,dest,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&copy);
        return;
    }
    VkImageMemoryBarrier barrier{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    barrier.image=intermediate;barrier.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
    barrier.srcQueueFamilyIndex=barrier.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
    barrier.oldLayout=VK_IMAGE_LAYOUT_UNDEFINED;barrier.newLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    barrier.dstAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;
    vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,
                         0,nullptr,0,nullptr,1,&barrier);
    vkCmdCopyBufferToImage(cmd,rgba,intermediate,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&copy);
    barrier.oldLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;barrier.newLayout=VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    barrier.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;barrier.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT;
    vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,
                         0,nullptr,0,nullptr,1,&barrier);
    VkImageBlit copyConverted{};
    copyConverted.srcSubresource=copyConverted.dstSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1};
    copyConverted.srcOffsets[1]=copyConverted.dstOffsets[1]={
        static_cast<int32_t>(extent.width),static_cast<int32_t>(extent.height),1};
    vkCmdBlitImage(cmd,intermediate,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,dest,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                   1,&copyConverted,VK_FILTER_NEAREST);
}
}
