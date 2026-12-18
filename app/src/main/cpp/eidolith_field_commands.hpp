// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <vulkan/vulkan.h>
#include <exception>
#include <thread>

namespace eidolith::ahb {
// Exactly one serialized worker and at most one borrowed command chain.
// Imported destination memory is not part of this cache.
class FieldCommands final {
public:
    FieldCommands(VkDevice device, uint32_t family) noexcept :
        device_(device), family_(family), worker_(std::this_thread::get_id()) {}
    FieldCommands(const FieldCommands&) = delete;
    FieldCommands& operator=(const FieldCommands&) = delete;
    ~FieldCommands() {
        if (std::this_thread::get_id() != worker_ || borrowed_) std::terminate();
        if (fence_) vkDestroyFence(device_, fence_, nullptr);
        if (pool_) vkDestroyCommandPool(device_, pool_, nullptr);
    }

    VkResult begin(VkDevice device, uint32_t family, VkCommandBuffer& command,
                   VkFence& fence) noexcept {
        if (std::this_thread::get_id() != worker_ || device != device_ || family != family_ ||
            !device_ || borrowed_ || poisoned_) return VK_ERROR_INITIALIZATION_FAILED;
        VkResult result = VK_SUCCESS;
        if (!pool_) {
            VkCommandPoolCreateInfo pool{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
            pool.flags = VK_COMMAND_POOL_CREATE_TRANSIENT_BIT;
            pool.queueFamilyIndex = family_;
            VkCommandPool poolHandle{};
            result = vkCreateCommandPool(device_, &pool, nullptr, &poolHandle);
            if (result != VK_SUCCESS) return fail(result);
            pool_ = poolHandle;
            VkCommandBufferAllocateInfo alloc{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
            alloc.commandPool = pool_;
            alloc.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
            alloc.commandBufferCount = 1;
            result = vkAllocateCommandBuffers(device_, &alloc, &command_);
            if (result != VK_SUCCESS) return fail(result);
            VkFenceCreateInfo info{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
            VkFence fenceHandle{};
            result = vkCreateFence(device_, &info, nullptr, &fenceHandle);
            if (result != VK_SUCCESS) return fail(result);
            fence_ = fenceHandle;
        } else {
            // Borrower released only after observed completion or no submit.
            result = vkResetCommandPool(device_, pool_, 0);
            if (result != VK_SUCCESS) return fail(result);
            if (signaled_) {
                result = vkResetFences(device_, 1, &fence_);
                if (result != VK_SUCCESS) return fail(result);
                signaled_ = false;
            }
        }
        VkCommandBufferBeginInfo info{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        info.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        result = vkBeginCommandBuffer(command_, &info);
        if (result != VK_SUCCESS) return fail(result);
        borrowed_ = true;
        command = command_;
        fence = fence_;
        return VK_SUCCESS;
    }

    enum class Completion { noSubmit, fenceObserved, deviceLost };
    void retire(Completion outcome) noexcept {
        if (std::this_thread::get_id() != worker_ || !borrowed_) std::terminate();
        borrowed_ = false;
        signaled_ = outcome == Completion::fenceObserved;
        poisoned_ = outcome == Completion::deviceLost;
    }

private:
    VkResult fail(VkResult result) noexcept {
        // Failed Vulkan create/allocate outputs are unspecified. Only destroy
        // handles successfully installed by the corresponding driver call.
        poisoned_ = true;
        return result;
    }
    VkDevice device_{};
    uint32_t family_{};
    std::thread::id worker_;
    VkCommandPool pool_{};
    VkCommandBuffer command_{};
    VkFence fence_{};
    bool borrowed_{}, signaled_{}, poisoned_{};
};
}
