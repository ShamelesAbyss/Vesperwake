// SPDX-License-Identifier: Apache-2.0
#pragma once
#ifndef VK_USE_PLATFORM_ANDROID_KHR
#define VK_USE_PLATFORM_ANDROID_KHR 1
#endif
#include <android/hardware_buffer.h>
#include <vulkan/vulkan.h>
#include <cstdint>
#include <chrono>
#include <memory>
#include <exception>
#include <cstring>
#include "eidolith_chunk_copy_vk.hpp"
#include "eidolith_retained_atlas_vk.hpp"

namespace eidolith::ahb {
// This proof is not linked by default. Owned by the worker of an existing Vulkan
// device; caller keeps instance/device and graphics queue alive and externally
// synchronizes vkQueueSubmit. Never create, submit, poll, or destroy on Android UI.
struct Context {
    VkInstance instance{};
    VkPhysicalDevice physical{};
    VkDevice device{};
    VkQueue queue{};
    uint32_t family{VK_QUEUE_FAMILY_IGNORED};
    bool vulkan11{}, androidHardwareBufferEnabled{}, foreignQueueEnabled{};
};

enum class Result { invalidInput, unsupported, allocationFailed, submissionFailed,
                    pending, ready, deviceError, deviceLost, atlasLeaseRefused };

struct ReleaseBuffer {
    void operator()(AHardwareBuffer* value) const noexcept { if (value) AHardwareBuffer_release(value); }
};
using Buffer = std::unique_ptr<AHardwareBuffer, ReleaseBuffer>;

class Witness final {
public:
    explicit Witness(const Context& c) noexcept : c_(c) {}
    Witness(const Witness&) = delete;
    Witness& operator=(const Witness&) = delete;
    ~Witness() {
        if (!c_.device) return;
        // Never wait indefinitely. The isolated lab owner may only destroy this
        // witness once its own fence completed or the device was lost.
        if (!safeToClose()) std::terminate();
        if (fence_) vkDestroyFence(c_.device, fence_, nullptr);
        if (pool_) vkDestroyCommandPool(c_.device, pool_, nullptr);
        if (frame_) vkDestroyFramebuffer(c_.device, frame_, nullptr);
        if (pass_) vkDestroyRenderPass(c_.device, pass_, nullptr);
        if (view_) vkDestroyImageView(c_.device, view_, nullptr);
        if (image_) vkDestroyImage(c_.device, image_, nullptr);
        if (memory_) vkFreeMemory(c_.device, memory_, nullptr);
        if (atlas_) vkDestroyImage(c_.device, atlas_, nullptr);
        if (atlasMemory_) vkFreeMemory(c_.device, atlasMemory_, nullptr);
        if (staging_) vkDestroyBuffer(c_.device, staging_, nullptr);
        if (stagingMemory_) vkFreeMemory(c_.device, stagingMemory_, nullptr);
    }

    Result start(uint32_t width, uint32_t height) noexcept {
        return startInternal(width, height, nullptr, nullptr);
    }

#if defined(VESPER_EIDOLITH_AHB_EXPORT_SMOKE) && VESPER_EIDOLITH_AHB_EXPORT_SMOKE
    Result startExportSentinel() noexcept {
        return startExportImage(9,7,nullptr,nullptr,nullptr,{});
    }
#if defined(VESPER_EIDOLITH_AHB_EXPORT_TERRAIN) && VESPER_EIDOLITH_AHB_EXPORT_TERRAIN
    Result startExportTerrain(atlas::RetainedVulkanAtlas& cached, atlas::Epoch epoch,
                              const std::uint8_t* bytes, std::size_t byteCount,
                              const std::int32_t* ids, std::size_t count) noexcept {
        using namespace chunk_copy;
        if ((bytes ? byteCount != atlasBytes : byteCount != 0) || !ids || count!=slotCount)
            return Result::invalidInput;
        if (!cached.matches({c_.physical,c_.device,c_.queue,c_.family}) ||
            cached.state_.inspect(epoch,bytes!=nullptr)!=atlas::Admission::granted)
            return Result::atlasLeaseRefused;
        std::array<std::int32_t,slotCount> sealed{};
        for (std::size_t i=0; i<count; ++i) sealed[i]=ids[i];
        Plan validated;
        if (!plan(sealed.data(),sealed.size(),atlasWidth,atlasHeight,chunkSide,chunkSide,validated))
            return Result::invalidInput;
        const auto result=startExportImage(chunkSide,chunkSide,bytes,sealed.data(),&cached,epoch);
        if (result!=Result::pending) {
            finishRetained(result==Result::deviceLost ? atlas::Outcome::deviceLost : atlas::Outcome::notSubmitted);
            if (result==Result::deviceLost) (void)cached.retire();
        }
        return result;
    }
#endif
private:
    Result startExportImage(uint32_t width,uint32_t height,const std::uint8_t* bytes,
                            const std::int32_t* ids,atlas::RetainedVulkanAtlas* cached,atlas::Epoch epoch) noexcept {
        if (attempted_ || !c_.instance || !c_.physical || !c_.device || !c_.queue ||
            c_.family >= VK_QUEUE_FAMILY_FOREIGN_EXT || !c_.vulkan11 ||
            !c_.androidHardwareBufferEnabled || !c_.foreignQueueEnabled) return Result::unsupported;
        attempted_=true;
        const auto getFormat = reinterpret_cast<PFN_vkGetPhysicalDeviceImageFormatProperties2>(
            vkGetInstanceProcAddr(c_.instance,"vkGetPhysicalDeviceImageFormatProperties2"));
        const auto exportMemory = reinterpret_cast<PFN_vkGetMemoryAndroidHardwareBufferANDROID>(
            vkGetDeviceProcAddr(c_.device,"vkGetMemoryAndroidHardwareBufferANDROID"));
        if (!getFormat || !exportMemory) return Result::unsupported;
        VkPhysicalDeviceExternalImageFormatInfo external{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_IMAGE_FORMAT_INFO};
        external.handleType=handle;
        VkPhysicalDeviceImageFormatInfo2 request{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_FORMAT_INFO_2};
        request.pNext=&external; request.format=format; request.type=VK_IMAGE_TYPE_2D;
        request.tiling=VK_IMAGE_TILING_OPTIMAL;
        request.usage=drawableImageUsage|(ids?VkImageUsageFlags{VK_IMAGE_USAGE_TRANSFER_DST_BIT}:0U);
        VkAndroidHardwareBufferUsageANDROID usage{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_USAGE_ANDROID};
        VkExternalImageFormatProperties properties{VK_STRUCTURE_TYPE_EXTERNAL_IMAGE_FORMAT_PROPERTIES};
        properties.pNext=&usage;
        VkImageFormatProperties2 support{VK_STRUCTURE_TYPE_IMAGE_FORMAT_PROPERTIES_2};
        support.pNext=&properties;
        const auto capability=getFormat(c_.physical,&request,&support);
        if (capability==VK_ERROR_FORMAT_NOT_SUPPORTED) return Result::unsupported;
        if (capability!=VK_SUCCESS) return Result::deviceError;
        constexpr uint64_t required=AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT|AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE;
        constexpr uint64_t rejected=AHARDWAREBUFFER_USAGE_PROTECTED_CONTENT|AHARDWAREBUFFER_USAGE_GPU_MIPMAP_COMPLETE;
        const auto& ext=properties.externalMemoryProperties;
        const auto& limits=support.imageFormatProperties;
        if (!(ext.externalMemoryFeatures&VK_EXTERNAL_MEMORY_FEATURE_EXPORTABLE_BIT) ||
            !(ext.compatibleHandleTypes&handle) || (usage.androidHardwareBufferUsage&required)!=required ||
            (usage.androidHardwareBufferUsage&rejected) || limits.maxExtent.width<width ||
            limits.maxExtent.height<height || !limits.maxExtent.depth || !limits.maxMipLevels ||
            !limits.maxArrayLayers || !(limits.sampleCounts&VK_SAMPLE_COUNT_1_BIT)) return Result::unsupported;
        VkPhysicalDeviceMemoryProperties heaps{};
        vkGetPhysicalDeviceMemoryProperties(c_.physical,&heaps);
        uint32_t index=UINT32_MAX;
        // Khronos VVL ExportImage uses a device-local type without a prebind
        // image requirements query. Fail the isolated proof on any bind error.
        for (uint32_t i=0; i<heaps.memoryTypeCount && i<VK_MAX_MEMORY_TYPES; ++i) {
            const auto flags=heaps.memoryTypes[i].propertyFlags;
            if ((flags&VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT) &&
                !(flags&(VK_MEMORY_PROPERTY_PROTECTED_BIT|VK_MEMORY_PROPERTY_LAZILY_ALLOCATED_BIT))) {
                index=i; break;
            }
        }
        if (index==UINT32_MAX) return Result::unsupported;
        VkExternalMemoryImageCreateInfo externalImage{VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO};
        externalImage.handleTypes=handle;
        VkImageCreateInfo image{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        image.pNext=&externalImage; image.imageType=request.type; image.format=format;
        image.extent={width,height,1}; image.mipLevels=1; image.arrayLayers=1;
        image.samples=VK_SAMPLE_COUNT_1_BIT; image.tiling=request.tiling; image.usage=request.usage;
        image.sharingMode=VK_SHARING_MODE_EXCLUSIVE; image.initialLayout=VK_IMAGE_LAYOUT_UNDEFINED;
        VkImage created{};
        auto status=vkCreateImage(c_.device,&image,nullptr,&created);
        if (status!=VK_SUCCESS) return status==VK_ERROR_DEVICE_LOST ? Result::deviceLost : Result::allocationFailed;
        image_=created;
        VkMemoryDedicatedAllocateInfo dedicated{VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO};
        dedicated.image=image_;
        VkExportMemoryAllocateInfo exportable{VK_STRUCTURE_TYPE_EXPORT_MEMORY_ALLOCATE_INFO};
        exportable.pNext=&dedicated; exportable.handleTypes=handle;
        VkMemoryAllocateInfo allocation{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        allocation.pNext=&exportable;
        allocation.allocationSize=0; // VUID-01874: dedicated AHB image sizes are driver-owned.
        allocation.memoryTypeIndex=index;
        VkDeviceMemory allocated{};
        status=vkAllocateMemory(c_.device,&allocation,nullptr,&allocated);
        if (status!=VK_SUCCESS) return status==VK_ERROR_DEVICE_LOST ? Result::deviceLost : Result::allocationFailed;
        memory_=allocated;
        status=vkBindImageMemory(c_.device,image_,memory_,0);
        if (status!=VK_SUCCESS) return status==VK_ERROR_DEVICE_LOST ? Result::deviceLost : Result::allocationFailed;
        VkMemoryGetAndroidHardwareBufferInfoANDROID info{VK_STRUCTURE_TYPE_MEMORY_GET_ANDROID_HARDWARE_BUFFER_INFO_ANDROID};
        info.memory=memory_;
        AHardwareBuffer* exported{};
        status=exportMemory(c_.device,&info,&exported); // VUID-01883: after binding.
        if (status!=VK_SUCCESS) return status==VK_ERROR_DEVICE_LOST ? Result::deviceLost : Result::deviceError;
        if (!exported) return Result::deviceError;
        backing_.reset(exported); // Each successful export returns exactly one owned reference.
        AHardwareBuffer_Desc actual{};
        AHardwareBuffer_describe(backing_.get(),&actual);
        if (actual.width!=width || actual.height!=height || actual.layers!=1 ||
            actual.format!=AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM ||
            (actual.usage&required)!=required || (actual.usage&rejected)) return Result::deviceError;
        // This image starts Vulkan-owned, not foreign. Its normal end-of-draw
        // release still targets FOREIGN in GENERAL before the same fence.
        if (ids) {
            const auto prep=prepareTerrain(bytes,ids,request.usage,cached,epoch,false);
            if (prep!=Result::pending) return prep;
        } else if (!prepareDraw(width,height,false)) return Result::allocationFailed;
        return submitRecorded();
    }
public:
#endif

    Result startTerrain(const std::uint8_t* bytes, std::size_t byteCount,
                        const std::int32_t* ids, std::size_t count) noexcept {
        if (!bytes || byteCount != chunk_copy::atlasBytes || !ids || count != chunk_copy::slotCount)
            return Result::invalidInput;
        // Seal the only descriptor array before validating or recording. The
        // borrowed Java bytes are copied to Vulkan staging within this call.
        std::array<std::int32_t, chunk_copy::slotCount> sealed{};
        for (std::size_t i = 0; i < count; ++i) sealed[i] = ids[i];
        chunk_copy::Plan plan;
        if (!chunk_copy::plan(sealed.data(), sealed.size(), chunk_copy::atlasWidth, chunk_copy::atlasHeight,
                              chunk_copy::chunkSide, chunk_copy::chunkSide, plan))
            return Result::invalidInput;
        return startInternal(chunk_copy::chunkSide, chunk_copy::chunkSide, bytes, sealed.data());
    }

    // Caller retains the lease object on its serialized worker until this
    // one-shot destination job's fence has been observed or device loss proved.
    // Supply the exact bank only for an empty atlas; reuse uses no CPU bytes.
    Result startTerrainRetained(atlas::RetainedVulkanAtlas& atlasLease, atlas::Epoch epoch,
                                const std::uint8_t* initialBytes, std::size_t byteCount,
                                const std::int32_t* ids, std::size_t count) noexcept {
        if ((initialBytes ? byteCount != chunk_copy::atlasBytes : byteCount != 0) ||
            !ids || count != chunk_copy::slotCount) return Result::invalidInput;
        if (!atlasLease.matches({c_.physical, c_.device, c_.queue, c_.family}) ||
            atlasLease.state_.inspect(epoch, initialBytes != nullptr) != atlas::Admission::granted)
            return Result::atlasLeaseRefused;
        std::array<std::int32_t, chunk_copy::slotCount> sealed{};
        for (std::size_t i = 0; i < count; ++i) sealed[i] = ids[i];
        chunk_copy::Plan plan;
        if (!chunk_copy::plan(sealed.data(), sealed.size(), chunk_copy::atlasWidth, chunk_copy::atlasHeight,
                              chunk_copy::chunkSide, chunk_copy::chunkSide, plan))
            return Result::invalidInput;
        const auto outcome = startInternal(chunk_copy::chunkSide, chunk_copy::chunkSide, initialBytes,
                                           sealed.data(), &atlasLease, epoch);
        if (outcome != Result::pending) {
            finishRetained(outcome == Result::deviceLost ? atlas::Outcome::deviceLost : atlas::Outcome::notSubmitted);
            if (outcome == Result::deviceLost) (void)atlasLease.retire();
        }
        return outcome;
    }

private:
    Result startInternal(uint32_t width, uint32_t height, const std::uint8_t* terrain,
                         const std::int32_t* sealed, atlas::RetainedVulkanAtlas* retained=nullptr,
                         atlas::Epoch epoch={}) noexcept {
        if (attempted_) return Result::unsupported;
        attempted_ = true;  // A published backing buffer is never written again.
        if (width < 2 || height < 2 || width > 256 || height > 256 ||
            !c_.instance || !c_.physical || !c_.device || !c_.queue ||
            c_.family >= VK_QUEUE_FAMILY_FOREIGN_EXT || !c_.vulkan11 ||
            !c_.androidHardwareBufferEnabled || !c_.foreignQueueEnabled) return Result::unsupported;

        const auto getFormat = reinterpret_cast<PFN_vkGetPhysicalDeviceImageFormatProperties2>(
            vkGetInstanceProcAddr(c_.instance, "vkGetPhysicalDeviceImageFormatProperties2"));
        const auto getBuffer = reinterpret_cast<PFN_vkGetAndroidHardwareBufferPropertiesANDROID>(
            vkGetDeviceProcAddr(c_.device, "vkGetAndroidHardwareBufferPropertiesANDROID"));
        if (!getFormat || !getBuffer) return Result::unsupported;
        VkPhysicalDeviceExternalImageFormatInfo external{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_IMAGE_FORMAT_INFO};
        external.handleType = handle;
        VkPhysicalDeviceImageFormatInfo2 request{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_FORMAT_INFO_2};
        request.pNext = &external;
        request.format = format;
        request.type = VK_IMAGE_TYPE_2D;
        request.tiling = VK_IMAGE_TILING_OPTIMAL;
        request.usage = drawableImageUsage | (sealed ? VkImageUsageFlags{VK_IMAGE_USAGE_TRANSFER_DST_BIT} : 0U);
        VkAndroidHardwareBufferUsageANDROID usages{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_USAGE_ANDROID};
        VkExternalImageFormatProperties externalProperties{VK_STRUCTURE_TYPE_EXTERNAL_IMAGE_FORMAT_PROPERTIES};
        externalProperties.pNext = &usages;
        VkImageFormatProperties2 supported{VK_STRUCTURE_TYPE_IMAGE_FORMAT_PROPERTIES_2};
        supported.pNext = &externalProperties;
        const auto formatResult = getFormat(c_.physical, &request, &supported);
        if (formatResult == VK_ERROR_FORMAT_NOT_SUPPORTED) return Result::unsupported;
        if (formatResult != VK_SUCCESS) return Result::deviceError;
        const auto& ext = externalProperties.externalMemoryProperties;
        const auto& limits = supported.imageFormatProperties;
        if (!(ext.externalMemoryFeatures & VK_EXTERNAL_MEMORY_FEATURE_IMPORTABLE_BIT) ||
            !(ext.compatibleHandleTypes & handle) || limits.maxExtent.width < width ||
            limits.maxExtent.height < height || limits.maxArrayLayers < 1 ||
            limits.maxMipLevels < 1 || !(limits.sampleCounts & VK_SAMPLE_COUNT_1_BIT)) return Result::unsupported;

        const uint64_t required = AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT | AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE;
        AHardwareBuffer_Desc desc{};
        desc.width = width; desc.height = height; desc.layers = 1;
        desc.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
        desc.usage = required | usages.androidHardwareBufferUsage;
        // Do not accidentally produce protected or multi-mip storage.
        if (desc.usage & (AHARDWAREBUFFER_USAGE_PROTECTED_CONTENT | AHARDWAREBUFFER_USAGE_GPU_MIPMAP_COMPLETE)) {
            return Result::unsupported;
        }
        AHardwareBuffer* raw{};
        if (AHardwareBuffer_allocate(&desc, &raw) != 0 || !raw) return Result::allocationFailed;
        backing_.reset(raw);
        AHardwareBuffer_Desc actual{};
        AHardwareBuffer_describe(raw, &actual);
        if (actual.width != width || actual.height != height || actual.layers != 1 ||
            actual.format != desc.format || (actual.usage & required) != required) return Result::unsupported;

        VkAndroidHardwareBufferFormatPropertiesANDROID actualFormat{
            VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_FORMAT_PROPERTIES_ANDROID};
        VkAndroidHardwareBufferPropertiesANDROID backingProperties{
            VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID};
        backingProperties.pNext = &actualFormat;
        const auto propertiesResult = getBuffer(c_.device, raw, &backingProperties);
        if (propertiesResult == VK_ERROR_DEVICE_LOST) return Result::deviceLost;
        if (propertiesResult != VK_SUCCESS) return Result::deviceError;
        if (actualFormat.format != format || !backingProperties.allocationSize) return Result::unsupported;
        VkPhysicalDeviceMemoryProperties memoryProperties{};
        vkGetPhysicalDeviceMemoryProperties(c_.physical, &memoryProperties);
        uint32_t choice = UINT32_MAX;
        for (uint32_t i = 0; i < memoryProperties.memoryTypeCount && i < 32; ++i) {
            if (!(backingProperties.memoryTypeBits & (uint32_t{1} << i))) continue;
            if (choice == UINT32_MAX) choice = i;
            if (memoryProperties.memoryTypes[i].propertyFlags & VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT) {
                choice = i; break;
            }
        }
        if (choice == UINT32_MAX) return Result::unsupported;

        VkExternalMemoryImageCreateInfo handles{VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO};
        handles.handleTypes = handle;
        VkImageCreateInfo create{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        create.pNext = &handles; create.imageType = request.type; create.format = format;
        create.extent = {width, height, 1}; create.arrayLayers = 1; create.mipLevels = 1;
        create.samples = VK_SAMPLE_COUNT_1_BIT; create.tiling = request.tiling;
        create.usage = request.usage; create.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        create.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        const auto created = vkCreateImage(c_.device, &create, nullptr, &image_);
        if (created == VK_ERROR_DEVICE_LOST) return Result::deviceLost;
        if (created != VK_SUCCESS) return Result::allocationFailed;
        // Do not query image requirements before an Android external image is bound.
        VkMemoryDedicatedAllocateInfo dedicate{VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO};
        dedicate.image = image_;
        VkImportAndroidHardwareBufferInfoANDROID import{VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID};
        import.pNext = &dedicate; import.buffer = raw;
        VkMemoryAllocateInfo allocate{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        allocate.pNext = &import; allocate.allocationSize = backingProperties.allocationSize;
        allocate.memoryTypeIndex = choice;
        const auto allocated = vkAllocateMemory(c_.device, &allocate, nullptr, &memory_);
        if (allocated == VK_ERROR_DEVICE_LOST) return Result::deviceLost;
        if (allocated != VK_SUCCESS) return Result::allocationFailed;
        const auto bound = vkBindImageMemory(c_.device, image_, memory_, 0);
        if (bound == VK_ERROR_DEVICE_LOST) return Result::deviceLost;
        if (bound != VK_SUCCESS) return Result::allocationFailed;
        if (sealed) {
            const auto prep = prepareTerrain(terrain, sealed, request.usage, retained, epoch);
            if (prep != Result::pending) return prep;
        } else if (!prepareDraw(width, height)) return Result::allocationFailed;

        return submitRecorded();
    }

    Result submitRecorded() noexcept {
    VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
        submit.commandBufferCount = 1; submit.pCommandBuffers = &command_;
        const auto queued = vkQueueSubmit(c_.queue, 1, &submit, fence_);
        if (queued == VK_ERROR_DEVICE_LOST) return Result::deviceLost;
        if (queued != VK_SUCCESS) return Result::submissionFailed;
        submittedAt_ = std::chrono::steady_clock::now();
        submitted_ = true;
        return Result::pending;
    }

public:
    // Poll on producer worker. AHWUI/Android receives exactly one independent
    // AHB reference only after submission completion and FOREIGN release.
    Result tryPublish(Buffer& output) noexcept {
        if (!submitted_ || !backing_ || published_ || output) return Result::unsupported;
        const auto result = vkGetFenceStatus(c_.device, fence_);
        if (result == VK_NOT_READY) return Result::pending;
        if (result == VK_ERROR_DEVICE_LOST) {
            submitted_ = false;
            lostDevice_ = true;
            finishRetained(atlas::Outcome::deviceLost);
            return Result::deviceLost;
        }
        if (result != VK_SUCCESS) return Result::deviceError;
        fenceAgeNs_ = std::chrono::duration_cast<std::chrono::nanoseconds>(
            std::chrono::steady_clock::now() - submittedAt_).count();
        submitted_ = false;
        finishRetained(atlas::Outcome::completed);
        published_ = true;
        AHardwareBuffer_acquire(backing_.get());
        output.reset(backing_.get());
        return Result::ready;
    }

    // CPU clock between vkQueueSubmit returning and the worker observing a
    // signalled fence. Never interpret as GPU timestamps or frame pacing.
    std::int64_t observedFenceAgeNanos() const noexcept { return fenceAgeNs_; }

    bool observedDeviceLoss() const noexcept { return lostDevice_; }

    bool safeToClose() noexcept {
        if (!submitted_) return true;
        const auto result = vkGetFenceStatus(c_.device, fence_);
        if (result != VK_SUCCESS && result != VK_ERROR_DEVICE_LOST) return false;
        submitted_ = false;
        lostDevice_ = result == VK_ERROR_DEVICE_LOST;
        finishRetained(result == VK_SUCCESS ? atlas::Outcome::completed : atlas::Outcome::deviceLost);
        return true;
    }

private:
    static constexpr VkFormat format = VK_FORMAT_R8G8B8A8_UNORM;
    static constexpr VkExternalMemoryHandleTypeFlagBits handle =
        VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;
    static constexpr VkImageUsageFlags drawableImageUsage =
        VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
    static constexpr VkImageSubresourceRange range{VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    Context c_;
    Buffer backing_;
    VkImage image_{};
    VkDeviceMemory memory_{};
    VkImage atlas_{};
    VkDeviceMemory atlasMemory_{};
    VkBuffer staging_{};
    VkDeviceMemory stagingMemory_{};
    VkImageView view_{};
    VkRenderPass pass_{};
    VkFramebuffer frame_{};
    VkCommandPool pool_{};
    VkCommandBuffer command_{};
    VkFence fence_{};
    bool attempted_{}, submitted_{}, published_{}, lostDevice_{};
    std::chrono::steady_clock::time_point submittedAt_{};
    std::int64_t fenceAgeNs_{};
    atlas::RetainedVulkanAtlas* retained_{};
    atlas::Ticket retainedTicket_{};

    void finishRetained(atlas::Outcome outcome) noexcept {
        if (!retained_) return;
        retained_->finish(retainedTicket_, outcome);
        retained_ = nullptr;
        retainedTicket_ = {};
    }

    static constexpr VkImageUsageFlags atlasUsage =
        VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;

    VkResult setupCommandsResult() noexcept {
        VkCommandPoolCreateInfo pool{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
        pool.flags = VK_COMMAND_POOL_CREATE_TRANSIENT_BIT;
        pool.queueFamilyIndex = c_.family;
        auto result = vkCreateCommandPool(c_.device, &pool, nullptr, &pool_);
        if (result != VK_SUCCESS) return result;
        VkCommandBufferAllocateInfo command{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
        command.commandPool = pool_; command.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY; command.commandBufferCount = 1;
        result = vkAllocateCommandBuffers(c_.device, &command, &command_);
        if (result != VK_SUCCESS) return result;
        VkFenceCreateInfo fence{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        result = vkCreateFence(c_.device, &fence, nullptr, &fence_);
        if (result != VK_SUCCESS) return result;
        VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        return vkBeginCommandBuffer(command_, &begin);
    }

    bool setupCommands() noexcept { return setupCommandsResult() == VK_SUCCESS; }

    std::uint32_t allocateType(std::uint32_t types, VkMemoryPropertyFlags required,
                               VkMemoryPropertyFlags preferred, VkMemoryPropertyFlags& actual) const noexcept {
        VkPhysicalDeviceMemoryProperties all{};
        vkGetPhysicalDeviceMemoryProperties(c_.physical, &all);
        std::uint32_t result = UINT32_MAX;
        for (std::uint32_t i = 0; i < all.memoryTypeCount && i < 32; ++i) {
            if (!(types & (std::uint32_t{1} << i))) continue;
            const auto flags = all.memoryTypes[i].propertyFlags;
            if ((flags & required) != required || (flags & VK_MEMORY_PROPERTY_PROTECTED_BIT)) continue;
            if (result == UINT32_MAX || (flags & preferred) == preferred) {
                result = i;
                actual = flags;
            }
            if ((flags & preferred) == preferred) break;
        }
        return result;
    }

    bool allocateLocal(const VkMemoryRequirements& requirements, VkMemoryPropertyFlags required,
                       VkMemoryPropertyFlags preferred, VkMemoryPropertyFlags& actual,
                       VkDeviceMemory& memory) noexcept {
        if (!requirements.size || requirements.size > 16 * 1024 * 1024) return false;
        const auto idx = allocateType(requirements.memoryTypeBits, required, preferred, actual);
        if (idx == UINT32_MAX) return false;
        VkMemoryAllocateInfo allocate{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        allocate.allocationSize = requirements.size;
        allocate.memoryTypeIndex = idx;
        return vkAllocateMemory(c_.device, &allocate, nullptr, &memory) == VK_SUCCESS;
    }

    Result prepareTerrain(const std::uint8_t* terrain, const std::int32_t* ids,
                          VkImageUsageFlags destinationUsage, atlas::RetainedVulkanAtlas* retained,
                          atlas::Epoch epoch, bool acquiredFromForeign=true) noexcept {
        using namespace chunk_copy;
        std::uint32_t queueCount = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(c_.physical, &queueCount, nullptr);
        std::array<VkQueueFamilyProperties, 64> queueFamilies{};
        if (!queueCount || queueCount > queueFamilies.size() || c_.family >= queueCount) return Result::unsupported;
        vkGetPhysicalDeviceQueueFamilyProperties(c_.physical, &queueCount, queueFamilies.data());
        const auto granularity = queueFamilies[c_.family].minImageTransferGranularity;
        if (!granularity.width || !granularity.height || granularity.depth != 1 ||
            tile % granularity.width || tile % granularity.height) return Result::unsupported;
        if (retained) {
            const auto prep = retained->begin(epoch, terrain, retainedTicket_);
            switch (prep) {
                case atlas::Preparation::refused: return Result::atlasLeaseRefused;
                case atlas::Preparation::unsupported: return Result::unsupported;
                case atlas::Preparation::lost: return Result::deviceLost;
                case atlas::Preparation::driverFailure: return Result::deviceError;
                case atlas::Preparation::ready: break;
            }
            retained_ = retained;
            const auto commands = setupCommandsResult();
            if (commands == VK_ERROR_DEVICE_LOST) return Result::deviceLost;
            if (commands != VK_SUCCESS) return Result::allocationFailed;
            const auto source = retained->description();
            return recordTerrain(ids, source, destinationUsage,
                [&] { return retained->recordSource(command_, retainedTicket_); },acquiredFromForeign);
        }
        VkImageFormatProperties props{};
        const auto proof = vkGetPhysicalDeviceImageFormatProperties(c_.physical, format, VK_IMAGE_TYPE_2D,
            VK_IMAGE_TILING_OPTIMAL, atlasUsage, 0, &props);
        if (proof == VK_ERROR_FORMAT_NOT_SUPPORTED) return Result::unsupported;
        if (proof != VK_SUCCESS) return Result::deviceError;
        if (props.maxExtent.width < atlasWidth || props.maxExtent.height < atlasHeight ||
            props.maxArrayLayers < 1 || props.maxMipLevels < 1 || !(props.sampleCounts & VK_SAMPLE_COUNT_1_BIT))
            return Result::unsupported;

        VkBufferCreateInfo buffer{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        buffer.size = atlasBytes; buffer.usage = VK_BUFFER_USAGE_TRANSFER_SRC_BIT;
        buffer.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        if (vkCreateBuffer(c_.device, &buffer, nullptr, &staging_) != VK_SUCCESS) return Result::allocationFailed;
        VkMemoryRequirements requirements{};
        vkGetBufferMemoryRequirements(c_.device, staging_, &requirements);
        VkMemoryPropertyFlags stagingFlags{};
        if (requirements.size < atlasBytes ||
            !allocateLocal(requirements, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT, VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,
                           stagingFlags, stagingMemory_) ||
            vkBindBufferMemory(c_.device, staging_, stagingMemory_, 0) != VK_SUCCESS)
            return Result::allocationFailed;
        void* mapped{};
        if (vkMapMemory(c_.device, stagingMemory_, 0, VK_WHOLE_SIZE, 0, &mapped) != VK_SUCCESS || !mapped)
            return Result::allocationFailed;
        std::memcpy(mapped, terrain, atlasBytes);
        VkResult flushResult = VK_SUCCESS;
        if (!(stagingFlags & VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)) {
            VkMappedMemoryRange flush{VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE};
            flush.memory = stagingMemory_; flush.size = VK_WHOLE_SIZE;
            flushResult = vkFlushMappedMemoryRanges(c_.device, 1, &flush);
        }
        vkUnmapMemory(c_.device, stagingMemory_);
        if (flushResult != VK_SUCCESS) return Result::deviceError;

        VkImageCreateInfo source{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        source.imageType = VK_IMAGE_TYPE_2D; source.format = format;
        source.extent = {atlasWidth, atlasHeight, 1}; source.mipLevels = 1; source.arrayLayers = 1;
        source.samples = VK_SAMPLE_COUNT_1_BIT; source.tiling = VK_IMAGE_TILING_OPTIMAL;
        source.usage = atlasUsage; source.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        source.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        if (vkCreateImage(c_.device, &source, nullptr, &atlas_) != VK_SUCCESS) return Result::allocationFailed;
        vkGetImageMemoryRequirements(c_.device, atlas_, &requirements);
        VkMemoryPropertyFlags atlasFlags{};
        if (!allocateLocal(requirements, 0, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, atlasFlags, atlasMemory_) ||
            vkBindImageMemory(c_.device, atlas_, atlasMemory_, 0) != VK_SUCCESS ||
            !setupCommands()) return Result::allocationFailed;

        const RgbaImage src{atlas_, {atlasWidth, atlasHeight}, format, VK_SAMPLE_COUNT_1_BIT, atlasUsage};
        return recordTerrain(ids, src, destinationUsage,
            [&] { return recordAtlasUpload(command_, staging_, atlasBytes, src); },acquiredFromForeign);
    }

    template<class RecordSource>
    Result recordTerrain(const std::int32_t* ids, const chunk_copy::RgbaImage& src,
                         VkImageUsageFlags destinationUsage, RecordSource recordSource,bool acquiredFromForeign) noexcept {
        using namespace chunk_copy;
        VkImageMemoryBarrier barrier{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
        barrier.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        barrier.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        barrier.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        barrier.srcQueueFamilyIndex = acquiredFromForeign ? VK_QUEUE_FAMILY_FOREIGN_EXT : VK_QUEUE_FAMILY_IGNORED;
        barrier.dstQueueFamilyIndex = acquiredFromForeign ? c_.family : VK_QUEUE_FAMILY_IGNORED;
        barrier.image = image_; barrier.subresourceRange = range;
        vkCmdPipelineBarrier(command_, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                             0, 0, nullptr, 0, nullptr, 1, &barrier);
        const RgbaImage dst{image_, {chunkSide, chunkSide}, format, VK_SAMPLE_COUNT_1_BIT, destinationUsage};
        if (!recordSource() || !record(command_, src, dst, ids, slotCount)) return Result::invalidInput;
        // Same command buffer: barrier/transfer-upload/clear/copy/release; the
        // single producer submission fence protects staging and Java ownership.
        barrier.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT; barrier.dstAccessMask = 0;
        barrier.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL; barrier.newLayout = VK_IMAGE_LAYOUT_GENERAL;
        barrier.srcQueueFamilyIndex = c_.family; barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_FOREIGN_EXT;
        vkCmdPipelineBarrier(command_, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
                             0, 0, nullptr, 0, nullptr, 1, &barrier);
        const auto finished = vkEndCommandBuffer(command_);
        if (finished == VK_ERROR_DEVICE_LOST) return Result::deviceLost;
        return finished == VK_SUCCESS ? Result::pending : Result::submissionFailed;
    }

    bool prepareDraw(uint32_t width, uint32_t height, bool acquiredFromForeign=true) noexcept {
        VkImageViewCreateInfo view{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        view.image = image_; view.viewType = VK_IMAGE_VIEW_TYPE_2D; view.format = format;
        view.subresourceRange = range;
        if (vkCreateImageView(c_.device, &view, nullptr, &view_) != VK_SUCCESS) return false;
        VkAttachmentDescription color{};
        color.format = format; color.samples = VK_SAMPLE_COUNT_1_BIT;
        color.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR; color.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        color.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE; color.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        color.initialLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL; color.finalLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        VkAttachmentReference reference{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
        VkSubpassDescription subpass{};
        subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        subpass.colorAttachmentCount = 1; subpass.pColorAttachments = &reference;
        VkRenderPassCreateInfo pass{VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO};
        pass.attachmentCount = 1; pass.pAttachments = &color;
        pass.subpassCount = 1; pass.pSubpasses = &subpass;
        if (vkCreateRenderPass(c_.device, &pass, nullptr, &pass_) != VK_SUCCESS) return false;
        VkFramebufferCreateInfo frame{VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO};
        frame.renderPass = pass_; frame.attachmentCount = 1; frame.pAttachments = &view_;
        frame.width = width; frame.height = height; frame.layers = 1;
        if (vkCreateFramebuffer(c_.device, &frame, nullptr, &frame_) != VK_SUCCESS) return false;
        if (!setupCommands()) return false;
        // Fresh AHB has no consumer writes. Explicit ownership acquisition
        // discards all allocator contents before the first framebuffer access.
        VkImageMemoryBarrier acquire{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
        acquire.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        acquire.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        acquire.newLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        acquire.srcQueueFamilyIndex = acquiredFromForeign ? VK_QUEUE_FAMILY_FOREIGN_EXT : VK_QUEUE_FAMILY_IGNORED;
        acquire.dstQueueFamilyIndex = acquiredFromForeign ? c_.family : VK_QUEUE_FAMILY_IGNORED;
        acquire.image = image_; acquire.subresourceRange = range;
        vkCmdPipelineBarrier(command_, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
                             0, 0, nullptr, 0, nullptr, 1, &acquire);
        VkClearValue transparent{};
        VkRenderPassBeginInfo draw{VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO};
        draw.renderPass = pass_; draw.framebuffer = frame_; draw.renderArea = {{0, 0}, {width, height}};
        draw.clearValueCount = 1; draw.pClearValues = &transparent;
        vkCmdBeginRenderPass(command_, &draw, VK_SUBPASS_CONTENTS_INLINE);
        const uint32_t mx = width / 2, my = height / 2;
        quad(mx, 0, width - mx, my, 0);              // upper right = opaque red
        quad(0, my, mx, height - my, 1);             // lower left = opaque green
        quad(mx, my, width - mx, height - my, 2);    // lower right = opaque blue
        vkCmdEndRenderPass(command_);
        VkImageMemoryBarrier release{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
        release.srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        release.oldLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL; release.newLayout = VK_IMAGE_LAYOUT_GENERAL;
        release.srcQueueFamilyIndex = c_.family; release.dstQueueFamilyIndex = VK_QUEUE_FAMILY_FOREIGN_EXT;
        release.image = image_; release.subresourceRange = range;
        vkCmdPipelineBarrier(command_, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
                             0, 0, nullptr, 0, nullptr, 1, &release);
        return vkEndCommandBuffer(command_) == VK_SUCCESS;
    }

    void quad(uint32_t x, uint32_t y, uint32_t w, uint32_t h, uint32_t channel) const noexcept {
        VkClearAttachment color{};
        color.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
        color.clearValue.color.float32[channel] = 1.0f;
        color.clearValue.color.float32[3] = 1.0f;
        VkClearRect rect{{{static_cast<int32_t>(x), static_cast<int32_t>(y)}, {w, h}}, 0, 1};
        vkCmdClearAttachments(command_, 1, &color, 1, &rect);
    }
};
} // namespace eidolith::ahb
