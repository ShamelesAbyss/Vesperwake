// SPDX-License-Identifier: Apache-2.0
#define EIDOLITH_ATLAS_HOST_TEST 1
#include "eidolith_retained_atlas_vk.hpp"
#include <array>
#include <cassert>
#include <cstdint>
#include <cstdio>
#include <type_traits>

namespace {
std::size_t buffers{}, images{}, allocations{}, releases{}, destroyedBuffers{}, destroyedImages{}, uploads{}, barriers{}, flushes{};
VkImage lastImage{};
bool loseOnMap{};
std::array<std::uint8_t, eidolith::chunk_copy::atlasBytes> mapped{};
template<class T> T handle(std::uintptr_t n) {
    if constexpr (std::is_pointer_v<T>) return reinterpret_cast<T>(n);
    else return static_cast<T>(n);
}
}
extern "C" {
VKAPI_ATTR VkResult VKAPI_CALL vkGetPhysicalDeviceImageFormatProperties(VkPhysicalDevice,VkFormat,VkImageType,
    VkImageTiling,VkImageUsageFlags,VkImageCreateFlags,VkImageFormatProperties* props) {
    *props = {{1024, 1024, 1}, 1, 1, VK_SAMPLE_COUNT_1_BIT, 1024 * 1024}; return VK_SUCCESS;
}
VKAPI_ATTR VkResult VKAPI_CALL vkCreateImage(VkDevice,const VkImageCreateInfo* create,const VkAllocationCallbacks*,VkImage* out) {
    assert(create->extent.width == 384 && create->extent.height == 360);
    *out = lastImage = handle<VkImage>(++images); return VK_SUCCESS;
}
VKAPI_ATTR VkResult VKAPI_CALL vkCreateBuffer(VkDevice,const VkBufferCreateInfo* create,const VkAllocationCallbacks*,VkBuffer* out) {
    assert(create->size == mapped.size()); *out = handle<VkBuffer>(++buffers); return VK_SUCCESS;
}
VKAPI_ATTR void VKAPI_CALL vkGetImageMemoryRequirements(VkDevice,VkImage,VkMemoryRequirements* need) { *need = {mapped.size(), 4, 1}; }
VKAPI_ATTR void VKAPI_CALL vkGetBufferMemoryRequirements(VkDevice,VkBuffer,VkMemoryRequirements* need) { *need = {mapped.size(), 4, 2}; }
VKAPI_ATTR void VKAPI_CALL vkGetPhysicalDeviceMemoryProperties(VkPhysicalDevice,VkPhysicalDeviceMemoryProperties* properties) {
    *properties = {};
    properties->memoryTypeCount = 2;
    properties->memoryTypes[0].propertyFlags = VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT;
    properties->memoryTypes[1].propertyFlags = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT;
}
VKAPI_ATTR VkResult VKAPI_CALL vkAllocateMemory(VkDevice,const VkMemoryAllocateInfo*,const VkAllocationCallbacks*,VkDeviceMemory* out) {
    *out = handle<VkDeviceMemory>(++allocations); return VK_SUCCESS;
}
VKAPI_ATTR VkResult VKAPI_CALL vkBindImageMemory(VkDevice,VkImage,VkDeviceMemory,VkDeviceSize) { return VK_SUCCESS; }
VKAPI_ATTR VkResult VKAPI_CALL vkBindBufferMemory(VkDevice,VkBuffer,VkDeviceMemory,VkDeviceSize) { return VK_SUCCESS; }
VKAPI_ATTR VkResult VKAPI_CALL vkMapMemory(VkDevice,VkDeviceMemory,VkDeviceSize,VkDeviceSize,VkMemoryMapFlags,void** out) {
    if (loseOnMap) return VK_ERROR_DEVICE_LOST;
    *out = mapped.data(); return VK_SUCCESS;
}
VKAPI_ATTR VkResult VKAPI_CALL vkFlushMappedMemoryRanges(VkDevice,uint32_t count,const VkMappedMemoryRange* range) {
    assert(count == 1 && range->offset == 0 && range->size == VK_WHOLE_SIZE); ++flushes; return VK_SUCCESS;
}
VKAPI_ATTR void VKAPI_CALL vkUnmapMemory(VkDevice,VkDeviceMemory) {}
VKAPI_ATTR void VKAPI_CALL vkDestroyBuffer(VkDevice,VkBuffer,const VkAllocationCallbacks*) { ++destroyedBuffers; }
VKAPI_ATTR void VKAPI_CALL vkDestroyImage(VkDevice,VkImage,const VkAllocationCallbacks*) { ++destroyedImages; }
VKAPI_ATTR void VKAPI_CALL vkFreeMemory(VkDevice,VkDeviceMemory,const VkAllocationCallbacks*) { ++releases; }
VKAPI_ATTR void VKAPI_CALL vkCmdPipelineBarrier(VkCommandBuffer,VkPipelineStageFlags,VkPipelineStageFlags,VkDependencyFlags,
    uint32_t,const VkMemoryBarrier*,uint32_t,const VkBufferMemoryBarrier*,uint32_t,const VkImageMemoryBarrier*) { ++barriers; }
VKAPI_ATTR void VKAPI_CALL vkCmdCopyBufferToImage(VkCommandBuffer,VkBuffer,VkImage image,VkImageLayout,uint32_t regions,
    const VkBufferImageCopy*) { assert(image == lastImage && regions == 1); ++uploads; }
}

namespace eidolith::atlas {
struct RetainedAtlasHostCheck {
    static void run() {
        const VulkanOwner owner{handle<VkPhysicalDevice>(101), handle<VkDevice>(102), handle<VkQueue>(103), 0};
        constexpr Epoch epoch{2, 6};
        RetainedVulkanAtlas atlas(owner, epoch);
        auto wrong = owner; wrong.device = handle<VkDevice>(200);
        assert(atlas.matches(owner) && !atlas.matches(wrong));
        Ticket first, second;
        const VkCommandBuffer cmd = handle<VkCommandBuffer>(99);
        std::array<std::uint8_t, chunk_copy::atlasBytes> bank{};
        for (std::size_t i=0; i<bank.size(); ++i) bank[i] = static_cast<std::uint8_t>(i*79 + 11);
        assert(atlas.begin(epoch, nullptr, first) == Preparation::refused && images == 0);
        assert(atlas.begin(epoch, bank.data(), first) == Preparation::ready);
        assert(first.upload && atlas.description().image == lastImage);
        assert(mapped == bank && flushes == 1);
        assert(atlas.recordSource(cmd, first));
        assert(!atlas.recordSource(cmd, {first.serial + 1, true}));
        assert(atlas.uploadedImages() == 0 && images == 1 && buffers == 1 && uploads == 1 && barriers == 2);
        assert(atlas.begin(epoch, nullptr, second) == Preparation::refused && destroyedBuffers == 0);
        atlas.finish(first, Outcome::completed);
        assert(atlas.uploadedImages() == 1 && atlas.reusedChunks() == 0);
        assert(destroyedBuffers == 1 && destroyedImages == 0 && releases == 1);
        assert(atlas.begin({2,7}, nullptr, second) == Preparation::refused);
        assert(atlas.begin(epoch, bank.data(), second) == Preparation::refused);
        for (int i=0; i<8; ++i) {
            assert(atlas.begin(epoch, nullptr, second) == Preparation::ready && !second.upload);
            assert(atlas.description().image == lastImage && atlas.recordSource(cmd, second));
            atlas.finish(second, Outcome::completed);
        }
        assert(atlas.uploadedImages() == 1 && atlas.reusedChunks() == 8);
        assert(images == 1 && buffers == 1 && uploads == 1 && barriers == 2);
        assert(atlas.begin(epoch, nullptr, second) == Preparation::ready);
        assert(!atlas.retire() && destroyedImages == 0);
        atlas.finish(second, Outcome::deviceLost);
        assert(atlas.begin(epoch, nullptr, second) == Preparation::refused);
        assert(destroyedImages == 1 && releases == 2);

        loseOnMap = true;
        RetainedVulkanAtlas losing(owner, {2,7});
        assert(losing.begin({2,7}, bank.data(), first) == Preparation::lost);
        assert(!first.serial && losing.begin({2,7}, bank.data(), first) == Preparation::refused);
        assert(destroyedImages == 2 && destroyedBuffers == 2 && releases == 4 && uploads == 1);
    }
};
}  // namespace eidolith::atlas

int main() {
    eidolith::atlas::RetainedAtlasHostCheck::run();
    std::puts("EIDOLITH_RETAINED_VULKAN_ATLAS_MOCK_PASS: one exact upload, eight reuse jobs, no reacquire after device loss");
}
