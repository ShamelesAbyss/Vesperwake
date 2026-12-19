// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_ahb_atlas_copy_plan.hpp"
#include <vulkan/vulkan.h>

namespace eidolith::ahb::atlas_copy {
struct Commands {
    VkCommandBuffer command{}; // Caller begins/ends/reset on its actual device/worker.
    VkPipeline pipeline{};      // Exact pinned canonical atlas compute shader.
    VkPipelineLayout layout{};
    VkDescriptorSet descriptors{}; // 0=frozen packet, 1=rgba output, 2=frozen art bank.
    VkBuffer output{};             // Same binding 1, includes STORAGE_BUFFER | TRANSFER_SRC.
    VkImage target{};              // Owner-negotiated/bound AHB RGBA8, never allocated here.
};

// Caller owns the matched target, descriptor resources, and exact packet bytes.
// For pixelWitness, caller has negotiated TRANSFER_SRC on the target and allocated a separate,
// non-aliasing host-readable TRANSFER_DST buffer. Its bytes are unreadable until fence success.
// Return true means commands were recorded, not submitted/fenced/presented.
inline bool record(const Commands& c, Target target, ReleaseEvidence release,
                   const std::uint32_t* packet, std::size_t packetWords,
                   std::size_t outputBytes, std::size_t atlasBytes, VkBuffer pixelWitness={},
                   std::size_t witnessBytes=0) {
    if(!c.command||!c.pipeline||!c.layout||!c.descriptors||!c.output||!c.target) return false;
    const auto p=plan(target,release,packet,packetWords,outputBytes,atlasBytes);
    if(!p.ready || (pixelWitness ? (pixelWitness==c.output || witnessBytes!=p.outputBytes) : witnessBytes!=0))
        return false;

    VkImageMemoryBarrier image{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    image.image=c.target;
    image.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
    image.oldLayout=p.acquireForeign ? VK_IMAGE_LAYOUT_GENERAL : VK_IMAGE_LAYOUT_UNDEFINED;
    image.newLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    image.srcAccessMask=0;
    image.dstAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;
    image.srcQueueFamilyIndex=p.acquireForeign ? VK_QUEUE_FAMILY_FOREIGN_EXT : VK_QUEUE_FAMILY_IGNORED;
    image.dstQueueFamilyIndex=p.acquireForeign ? target.queueFamily : VK_QUEUE_FAMILY_IGNORED;
    vkCmdPipelineBarrier(c.command,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,
                         0,0,nullptr,0,nullptr,1,&image);

    vkCmdBindPipeline(c.command,VK_PIPELINE_BIND_POINT_COMPUTE,c.pipeline);
    vkCmdBindDescriptorSets(c.command,VK_PIPELINE_BIND_POINT_COMPUTE,c.layout,0,1,&c.descriptors,0,nullptr);
    vkCmdDispatch(c.command,p.groupsX,p.groupsY,1);

    VkBufferMemoryBarrier out{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};
    out.srcAccessMask=VK_ACCESS_SHADER_WRITE_BIT;
    out.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT;
    out.srcQueueFamilyIndex=out.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
    out.buffer=c.output; out.offset=0; out.size=p.outputBytes;
    vkCmdPipelineBarrier(c.command,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,
                         0,0,nullptr,1,&out,0,nullptr);

    VkBufferImageCopy copy{};
    copy.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1};
    copy.imageExtent={p.width,p.height,1}; // exact, tightly packed, no blit/scaling.
    vkCmdCopyBufferToImage(c.command,c.output,c.target,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&copy);

    if(pixelWitness) {
        image.oldLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        image.newLayout=VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
        image.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;
        image.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT;
        image.srcQueueFamilyIndex=image.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
        vkCmdPipelineBarrier(c.command,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,
                             0,0,nullptr,0,nullptr,1,&image);
        // Read the destination AHB image, not the compute shader's output SSBO.
        vkCmdCopyImageToBuffer(c.command,c.target,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                               pixelWitness,1,&copy);
        VkBufferMemoryBarrier host{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};
        host.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT; host.dstAccessMask=VK_ACCESS_HOST_READ_BIT;
        host.srcQueueFamilyIndex=host.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
        host.buffer=pixelWitness; host.offset=0; host.size=p.outputBytes;
        vkCmdPipelineBarrier(c.command,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_HOST_BIT,
                             0,0,nullptr,1,&host,0,nullptr);
    }

    image.oldLayout=pixelWitness ? VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL : VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    image.newLayout=VK_IMAGE_LAYOUT_GENERAL;
    image.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT | (pixelWitness ? VkAccessFlags(VK_ACCESS_TRANSFER_READ_BIT) : VkAccessFlags(0));
    image.dstAccessMask=0;
    image.srcQueueFamilyIndex=target.queueFamily; image.dstQueueFamilyIndex=VK_QUEUE_FAMILY_FOREIGN_EXT;
    vkCmdPipelineBarrier(c.command,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
                         0,0,nullptr,0,nullptr,1,&image);
    return true;
}
}
