// SPDX-License-Identifier: Apache-2.0
#include "eidolith_chunk_copy_vk.hpp"
#include <array>
#include <cassert>
#include <cstdint>
#include <iostream>
#include <type_traits>

using namespace eidolith::chunk_copy;
static int steps = 0;
template<class T> T token(std::uintptr_t n) {
    if constexpr (std::is_pointer_v<T>) return reinterpret_cast<T>(n);
    else return static_cast<T>(n);
}
extern "C" VKAPI_ATTR void VKAPI_CALL vkCmdPipelineBarrier(
    VkCommandBuffer, VkPipelineStageFlags from, VkPipelineStageFlags to, VkDependencyFlags,
    uint32_t, const VkMemoryBarrier*, uint32_t, const VkBufferMemoryBarrier*,
    uint32_t count, const VkImageMemoryBarrier* b) {
    assert(count == 1 && to == VK_PIPELINE_STAGE_TRANSFER_BIT);
    assert(b->srcQueueFamilyIndex == VK_QUEUE_FAMILY_IGNORED && b->dstQueueFamilyIndex == VK_QUEUE_FAMILY_IGNORED);
    if (steps == 0) {
        assert(from == VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT && b->oldLayout == VK_IMAGE_LAYOUT_UNDEFINED &&
               b->newLayout == VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL && b->dstAccessMask == VK_ACCESS_TRANSFER_WRITE_BIT);
    } else if (steps == 2) {
        assert(from == VK_PIPELINE_STAGE_TRANSFER_BIT && b->oldLayout == VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL &&
               b->newLayout == VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL && b->dstAccessMask == VK_ACCESS_TRANSFER_READ_BIT);
    } else {
        assert(steps == 4 && b->oldLayout == VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL &&
               b->newLayout == b->oldLayout && b->dstAccessMask == VK_ACCESS_TRANSFER_WRITE_BIT);
    }
    ++steps;
}
extern "C" VKAPI_ATTR void VKAPI_CALL vkCmdCopyBufferToImage(
    VkCommandBuffer, VkBuffer, VkImage, VkImageLayout layout, uint32_t count, const VkBufferImageCopy* r) {
    assert(steps++ == 1 && layout == VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL && count == 1);
    assert(r->bufferRowLength == 0 && r->bufferImageHeight == 0 && r->imageExtent.width == atlasWidth &&
           r->imageExtent.height == atlasHeight);
}
extern "C" VKAPI_ATTR void VKAPI_CALL vkCmdClearColorImage(
    VkCommandBuffer, VkImage, VkImageLayout layout, const VkClearColorValue* rgba,
    uint32_t count, const VkImageSubresourceRange* range) {
    assert((steps == 3 || steps == 6) && layout == VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL && count == 1);
    ++steps;
    assert(range->layerCount == 1 && range->levelCount == 1);
    for (float value : rgba->float32) assert(value == 0.f);
}
extern "C" VKAPI_ATTR void VKAPI_CALL vkCmdCopyImage(
    VkCommandBuffer, VkImage src, VkImageLayout sl, VkImage dst, VkImageLayout dl,
    uint32_t count, const VkImageCopy* r) {
    assert(steps++ == 5 && src != dst && sl == VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL &&
           dl == VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL && count == 2);
    assert(r[0].srcOffset.x == 0 && r[0].dstOffset.x == 0);
    assert(r[1].srcOffset.x == 360 && r[1].srcOffset.y == 336);
    assert(r[1].dstOffset.x == 168 && r[1].dstOffset.y == 168);
}
int main() {
    auto cmd = token<VkCommandBuffer>(1);
    auto staging = token<VkBuffer>(2);
    const RgbaImage atlas{token<VkImage>(3), {384,360}, VK_FORMAT_R8G8B8A8_UNORM,
                          VK_SAMPLE_COUNT_1_BIT, VK_IMAGE_USAGE_TRANSFER_SRC_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT};
    const RgbaImage chunk{token<VkImage>(4), {192,192}, VK_FORMAT_R8G8B8A8_UNORM,
                          VK_SAMPLE_COUNT_1_BIT, VK_IMAGE_USAGE_TRANSFER_DST_BIT};
    assert(!recordAtlasUpload(cmd, staging, atlasBytes-1, atlas) && steps == 0);
    assert(recordAtlasUpload(cmd, staging, atlasBytes, atlas) && steps == 3);
    std::array<std::int32_t,64> ids;
    ids.fill(-1);
    ids[63] = 240;
    assert(!record(cmd, atlas, chunk, ids.data(), ids.size()) && steps == 3);
    ids[63] = 239;
    ids[0] = 0;
    assert(record(cmd, atlas, chunk, ids.data(), ids.size()) && steps == 6);
    ids.fill(-1);
    assert(record(cmd, atlas, chunk, ids.data(), ids.size()) && steps == 7);
    std::cout << "EIDOLITH_CHUNK_TRANSFER_COMMANDS_PASS: one upload, ordered barriers, one batched copy, empty clear only\n";
}
