// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_chunk_copy_plan.hpp"
#include <vulkan/vulkan.h>

namespace eidolith::chunk_copy {
struct RgbaImage {
    VkImage image;
    VkExtent2D extent;
    VkFormat format;
    VkSampleCountFlagBits samples;
    VkImageUsageFlags usage;
};

constexpr VkDeviceSize atlasBytes = static_cast<VkDeviceSize>(atlasWidth) * atlasHeight * 4;

// First upload in the same command buffer as the first chunk batch. Retain
// staging storage until the batch fence, and never reupload an in-use atlas.
inline bool recordAtlasUpload(VkCommandBuffer cmd, VkBuffer staging, VkDeviceSize bytes,
                              const RgbaImage& atlas) noexcept {
    if (!cmd || !staging || !atlas.image || bytes != atlasBytes ||
        atlas.extent.width != atlasWidth || atlas.extent.height != atlasHeight ||
        atlas.format != VK_FORMAT_R8G8B8A8_UNORM || atlas.samples != VK_SAMPLE_COUNT_1_BIT ||
        !(atlas.usage & VK_IMAGE_USAGE_TRANSFER_DST_BIT) ||
        !(atlas.usage & VK_IMAGE_USAGE_TRANSFER_SRC_BIT)) return false;
    VkImageMemoryBarrier barrier{};
    barrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    barrier.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    barrier.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    barrier.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    barrier.srcQueueFamilyIndex = barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.image = atlas.image;
    barrier.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                         0, 0, nullptr, 0, nullptr, 1, &barrier);
    VkBufferImageCopy region{};
    region.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    region.imageExtent = {atlasWidth, atlasHeight, 1};
    vkCmdCopyBufferToImage(cmd, staging, atlas.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &region);
    barrier.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    barrier.dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
    barrier.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    barrier.newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                         0, 0, nullptr, 0, nullptr, 1, &barrier);
    return true;
}

// Producer supplies two RGBA8 2D, single-mip/single-layer images with layouts
// already transitioned to TransferSrc/TransferDst. These commands do not own
// queue transfers or final fences. No allocation, CPU copies or sRGB filtering.
inline bool record(VkCommandBuffer cmd, const RgbaImage& src, const RgbaImage& dst,
                   const std::int32_t* ids, std::size_t count) noexcept {
    if (!cmd || !src.image || !dst.image || src.image == dst.image ||
        src.format != VK_FORMAT_R8G8B8A8_UNORM || dst.format != src.format ||
        src.samples != VK_SAMPLE_COUNT_1_BIT || dst.samples != VK_SAMPLE_COUNT_1_BIT ||
        !(src.usage & VK_IMAGE_USAGE_TRANSFER_SRC_BIT) || !(dst.usage & VK_IMAGE_USAGE_TRANSFER_DST_BIT) ||
        src.extent.width != atlasWidth || src.extent.height != atlasHeight ||
        dst.extent.width != chunkSide || dst.extent.height != chunkSide) return false;
    Plan p;
    if (!plan(ids, count, atlasWidth, atlasHeight, chunkSide, chunkSide, p)) return false;
    const VkImageSubresourceRange range{VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    const VkClearColorValue clear{};
    vkCmdClearColorImage(cmd, dst.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, &clear, 1, &range);
    if (!p.count) return true;
    VkImageMemoryBarrier barrier{};
    barrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    barrier.srcAccessMask = barrier.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    barrier.oldLayout = barrier.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    barrier.srcQueueFamilyIndex = barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.image = dst.image; barrier.subresourceRange = range;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                         0, 0, nullptr, 0, nullptr, 1, &barrier);
    const VkImageSubresourceLayers layer{VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    std::array<VkImageCopy, slotCount> regions{};
    for (std::uint32_t i = 0; i < p.count; ++i) {
        const auto& b = p.boxes[i];
        regions[i] = {layer, {b.srcX,b.srcY,0}, layer, {b.dstX,b.dstY,0}, {tile,tile,1}};
    }
    vkCmdCopyImage(cmd, src.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                   dst.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, p.count, regions.data());
    return true;
}
}
