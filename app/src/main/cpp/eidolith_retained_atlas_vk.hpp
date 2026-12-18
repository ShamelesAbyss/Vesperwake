// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_atlas_lease_state.hpp"
#include "eidolith_chunk_copy_vk.hpp"
#include <atomic>
#include <cstring>
#include <exception>
#include <thread>

namespace eidolith::ahb { class Witness; }

namespace eidolith::atlas {
struct VulkanOwner {
    VkPhysicalDevice physical{};
    VkDevice device{};
    VkQueue queue{};
    uint32_t family{VK_QUEUE_FAMILY_IGNORED};
};
enum class Preparation { ready, refused, unsupported, driverFailure, lost };

// Exactly one canonical immutable transfer-source image per art/surface epoch.
// All driver calls below belong to the same Vulkan queue worker. The higher
// owner may discard this lease after retire() and after its single in-flight
// Witness drains. It may not destroy the shared VkDevice earlier.
class RetainedVulkanAtlas final {
public:
    explicit RetainedVulkanAtlas(VulkanOwner owner, Epoch epoch) noexcept
        : owner_(owner), state_(epoch), thread_(std::this_thread::get_id()) {}
    RetainedVulkanAtlas(const RetainedVulkanAtlas&) = delete;
    RetainedVulkanAtlas& operator=(const RetainedVulkanAtlas&) = delete;
    ~RetainedVulkanAtlas() {
        if (!image_ && !staging_ && !imageMemory_ && !stagingMemory_ && state_.drained()) return;
        // An in-flight lease is not a legal teardown. Never solve lifetime
        // bugs by blocking the main thread or adding a GPU idle wait.
        if (!onOwner() || !state_.drained()) std::terminate();
        clearResources();
    }

    bool retire() noexcept {
        if (!onOwner()) return false;
        state_.retire();
        if (!state_.drained()) return false;
        clearResources();
        return true;
    }

    const char* diagnosticReason() const noexcept { return diagnostic_; }

    // Instrumentation can inspect completed upload and reuse counts on owner.
    std::uint64_t uploadedImages() const noexcept { return uploads_.load(std::memory_order_relaxed); }
    std::uint64_t reusedChunks() const noexcept { return reused_.load(std::memory_order_relaxed); }

private:
    friend class ::eidolith::ahb::Witness;
#if defined(EIDOLITH_ATLAS_HOST_TEST)
    friend struct RetainedAtlasHostCheck;
#endif
    VulkanOwner owner_;
    LeaseState state_;
    std::thread::id thread_;
    const char* diagnostic_ = "none";
    VkImage image_{};
    VkDeviceMemory imageMemory_{};
    VkBuffer staging_{};
    VkDeviceMemory stagingMemory_{};
    std::atomic<std::uint64_t> uploads_{0}, reused_{0};
    static constexpr VkImageUsageFlags usage = VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    static constexpr VkFormat format = VK_FORMAT_R8G8B8A8_UNORM;

    bool onOwner() const noexcept { return thread_ == std::this_thread::get_id(); }
    bool matches(VulkanOwner other) const noexcept {
        return onOwner() && owner_.physical && owner_.device && owner_.queue &&
               owner_.physical == other.physical && owner_.device == other.device &&
               owner_.queue == other.queue && owner_.family == other.family;
    }

    Preparation reject(const char* reason) noexcept {
        diagnostic_ = reason;
        return Preparation::unsupported;
    }

    Preparation begin(Epoch key, const std::uint8_t* source, Ticket& token) noexcept {
        diagnostic_ = "none";
        if (!onOwner() || state_.claim(key, source != nullptr, token) != Admission::granted) return Preparation::refused;
        if (!token.upload) return Preparation::ready;
        const auto result = allocateAndStage(source);
        if (result != Preparation::ready) {
            finish(token, result == Preparation::lost ? Outcome::deviceLost : Outcome::notSubmitted);
            token = {};
        }
        return result;
    }

    chunk_copy::RgbaImage description() const noexcept {
        return {image_, {chunk_copy::atlasWidth, chunk_copy::atlasHeight}, format, VK_SAMPLE_COUNT_1_BIT, usage};
    }

    bool recordSource(VkCommandBuffer cmd, Ticket token) noexcept {
        if (!onOwner() || !state_.owns(token) || state_.retiring() || !image_) return false;
        return !token.upload || chunk_copy::recordAtlasUpload(cmd, staging_, chunk_copy::atlasBytes, description());
    }

    void finish(Ticket token, Outcome out) noexcept {
        if (!onOwner() || !state_.finish(token, out)) return;
        if (token.upload) {
            if (out == Outcome::completed) uploads_.fetch_add(1, std::memory_order_relaxed);
            clearStaging();
        } else if (out == Outcome::completed) reused_.fetch_add(1, std::memory_order_relaxed);
        if (state_.retiring() || (token.upload && out != Outcome::completed)) clearResources();
    }

    void clearStaging() noexcept {
        if (staging_) vkDestroyBuffer(owner_.device, staging_, nullptr);
        if (stagingMemory_) vkFreeMemory(owner_.device, stagingMemory_, nullptr);
        staging_ = VK_NULL_HANDLE;
        stagingMemory_ = VK_NULL_HANDLE;
    }
    void clearResources() noexcept {
        clearStaging();
        if (image_) vkDestroyImage(owner_.device, image_, nullptr);
        if (imageMemory_) vkFreeMemory(owner_.device, imageMemory_, nullptr);
        image_ = VK_NULL_HANDLE;
        imageMemory_ = VK_NULL_HANDLE;
    }
    static Preparation checked(VkResult result) noexcept {
        if (result == VK_SUCCESS) return Preparation::ready;
        return result == VK_ERROR_DEVICE_LOST ? Preparation::lost : Preparation::driverFailure;
    }
    Preparation allocate(const VkMemoryRequirements& need, VkMemoryPropertyFlags required,
                         VkMemoryPropertyFlags preferred, VkMemoryPropertyFlags& type,
                         VkDeviceMemory& output, const char* domain) noexcept {
        if (!need.size || need.size > 16 * 1024 * 1024) return reject(domain);
        VkPhysicalDeviceMemoryProperties memory{};
        vkGetPhysicalDeviceMemoryProperties(owner_.physical, &memory);
        std::uint32_t chosen = UINT32_MAX;
        for (std::uint32_t i = 0; i < memory.memoryTypeCount && i < 32; ++i) {
            if (!(need.memoryTypeBits & (std::uint32_t{1} << i))) continue;
            const auto flags = memory.memoryTypes[i].propertyFlags;
            if ((flags & required) != required || (flags & VK_MEMORY_PROPERTY_PROTECTED_BIT)) continue;
            if (chosen == UINT32_MAX || (flags & preferred) == preferred) { chosen = i; type = flags; }
            if ((flags & preferred) == preferred) break;
        }
        if (chosen == UINT32_MAX) return reject(domain);
        VkMemoryAllocateInfo request{};
        request.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        request.allocationSize = need.size; request.memoryTypeIndex = chosen;
        return checked(vkAllocateMemory(owner_.device, &request, nullptr, &output));
    }
    Preparation allocateAndStage(const std::uint8_t* bytes) noexcept {
        using namespace chunk_copy;
        if (!bytes || image_ || staging_) return Preparation::refused;
        VkImageFormatProperties props{};
        const auto formatSupport = vkGetPhysicalDeviceImageFormatProperties(owner_.physical, format,
            VK_IMAGE_TYPE_2D, VK_IMAGE_TILING_OPTIMAL, usage, 0, &props);
        if (formatSupport == VK_ERROR_FORMAT_NOT_SUPPORTED) return reject("atlas_format");
        if (formatSupport != VK_SUCCESS) return checked(formatSupport);
        if (props.maxExtent.width < atlasWidth || props.maxExtent.height < atlasHeight ||
            props.maxArrayLayers < 1 || props.maxMipLevels < 1 || !(props.sampleCounts & VK_SAMPLE_COUNT_1_BIT))
            return reject("atlas_limits");
        VkImageCreateInfo image{};
        image.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
        image.imageType = VK_IMAGE_TYPE_2D; image.format = format;
        image.extent = {atlasWidth, atlasHeight, 1}; image.mipLevels = 1; image.arrayLayers = 1;
        image.samples = VK_SAMPLE_COUNT_1_BIT; image.tiling = VK_IMAGE_TILING_OPTIMAL;
        image.usage = usage; image.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        auto outcome = checked(vkCreateImage(owner_.device, &image, nullptr, &image_));
        if (outcome != Preparation::ready) return outcome;
        VkMemoryRequirements need{};
        VkMemoryPropertyFlags flags{};
        vkGetImageMemoryRequirements(owner_.device, image_, &need);
        outcome = allocate(need, 0, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, flags, imageMemory_, "atlas_image_memory_requirements");
        if (outcome != Preparation::ready) return outcome;
        outcome = checked(vkBindImageMemory(owner_.device, image_, imageMemory_, 0));
        if (outcome != Preparation::ready) return outcome;

        VkBufferCreateInfo buffer{};
        buffer.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
        buffer.size = atlasBytes; buffer.usage = VK_BUFFER_USAGE_TRANSFER_SRC_BIT;
        buffer.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        outcome = checked(vkCreateBuffer(owner_.device, &buffer, nullptr, &staging_));
        if (outcome != Preparation::ready) return outcome;
        vkGetBufferMemoryRequirements(owner_.device, staging_, &need);
        if (need.size < atlasBytes) return Preparation::driverFailure;
        flags = 0;
        outcome = allocate(need, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT, VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,
                           flags, stagingMemory_, "atlas_staging_memory_requirements");
        if (outcome != Preparation::ready) return outcome;
        outcome = checked(vkBindBufferMemory(owner_.device, staging_, stagingMemory_, 0));
        if (outcome != Preparation::ready) return outcome;
        void* mapped{};
        outcome = checked(vkMapMemory(owner_.device, stagingMemory_, 0, VK_WHOLE_SIZE, 0, &mapped));
        if (outcome != Preparation::ready) return outcome;
        if (!mapped) { vkUnmapMemory(owner_.device, stagingMemory_); return Preparation::driverFailure; }
        std::memcpy(mapped, bytes, atlasBytes);
        if (!(flags & VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)) {
            VkMappedMemoryRange flush{};
            flush.sType = VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE;
            flush.memory = stagingMemory_; flush.size = VK_WHOLE_SIZE;
            outcome = checked(vkFlushMappedMemoryRanges(owner_.device, 1, &flush));
        }
        vkUnmapMemory(owner_.device, stagingMemory_);
        return outcome;
    }
};
}  // namespace eidolith::atlas
