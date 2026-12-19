// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_ahb_rect_worker_gate.hpp"
#include "eidolith_ahb_rect_export_vk.hpp"
#include "eidolith_ahb_atlas_copy_vk.hpp"
#include <array>
#include <cstring>
#include <exception>
#include <thread>

namespace eidolith::ahb::rect_worker {
struct Context {
    VkPhysicalDevice physical{}; VkDevice device{}; VkQueue queue{}; std::uint32_t family{};
    bool ahbAndForeignEnabled{};
    PFN_vkGetPhysicalDeviceImageFormatProperties2 formatQuery{};
    PFN_vkGetDeviceImageMemoryRequirements exactRequirements{}; // enabled core 1.3/maintenance4
};
// Construct only in the diagnostic's native pinned-atlas pipeline factory.
// All pipeline objects must stay valid until this worker is retired.
struct PinnedPipeline { VkPipeline pipeline{}; VkPipelineLayout layout{}; VkDescriptorSetLayout set{}; };

enum class PixelOutcome { disabled, notMeasured, pending, exact, mismatch };
struct PixelEvidence {
    Key key{}; // Attempt identity only; not a producer receipt.
    PixelOutcome outcome=PixelOutcome::notMeasured;
    std::size_t bytesCompared=0, firstMismatch=0;
};

class Worker final {
    struct Image { VkImage handle{}; VkDeviceMemory memory{}; rect::Output exportInfo{VK_NOT_READY}; };
    struct Buffer { VkBuffer handle{}; VkDeviceMemory memory{}; void* mapped{}; };
    const Context ctx_;
    const PinnedPipeline pinned_;
    const rect::Size size_;
    const bool measureImage_;
    Gate gate_;
    const std::thread::id thread_=std::this_thread::get_id();
    std::array<Image,2> images_{};
    Buffer in_{},out_{},bank_{},readback_{};
    std::array<std::uint8_t,atlas_crop::MaxWidth*atlas_crop::MaxHeight*4> expected_{};
    std::array<PixelEvidence,2> evidence_{};
    Key lastChecked_{};
    VkDescriptorPool descriptors_{};
    VkDescriptorSet set_{};
    VkCommandPool commands_{};
    VkCommandBuffer command_{};
    VkFence fence_{};
    rect::Check lastLayout_=rect::Check::ok;
    bool attempted_=false,open_=false,quarantine_=false,deviceLost_=false;
    bool owner() const noexcept { return thread_==std::this_thread::get_id(); }
    static constexpr std::size_t packetWords=atlas_crop::Header+atlas_crop::WordsPerChunk*atlas_crop::MaxChunks;
    static constexpr std::size_t bankBytes=atlas_crop::AtlasWords*4;
    std::size_t outputBytes() const noexcept { return std::size_t{size_.width}*size_.height*4; }
    VkResult fail(VkResult r,bool uncertain=false) noexcept {
        if(r==VK_ERROR_DEVICE_LOST) deviceLost_=true;
        if(uncertain) quarantine_=true;
        return r;
    }
    VkResult buffer(Buffer& b,std::size_t bytes,VkBufferUsageFlags usage,bool host) {
        VkBufferCreateInfo create{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        create.size=bytes; create.usage=usage; create.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        auto r=vkCreateBuffer(ctx_.device,&create,nullptr,&b.handle);
        if(r!=VK_SUCCESS) return r;
        VkMemoryRequirements req{}; vkGetBufferMemoryRequirements(ctx_.device,b.handle,&req);
        VkPhysicalDeviceMemoryProperties mp{}; vkGetPhysicalDeviceMemoryProperties(ctx_.physical,&mp);
        const VkMemoryPropertyFlags required=host ?
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT|VK_MEMORY_PROPERTY_HOST_COHERENT_BIT :
            VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT;
        std::uint32_t type=UINT32_MAX;
        for(std::uint32_t i=0;i<mp.memoryTypeCount&&i<32;++i) {
            const auto f=mp.memoryTypes[i].propertyFlags;
            if((req.memoryTypeBits&(std::uint32_t{1}<<i)) && (f&required)==required &&
               !(f&(VK_MEMORY_PROPERTY_PROTECTED_BIT|VK_MEMORY_PROPERTY_LAZILY_ALLOCATED_BIT))) {
                type=i; break;
            }
        }
        if(type==UINT32_MAX) return VK_ERROR_FEATURE_NOT_PRESENT;
        VkMemoryAllocateInfo a{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        a.allocationSize=req.size; a.memoryTypeIndex=type;
        r=vkAllocateMemory(ctx_.device,&a,nullptr,&b.memory);
        if(r!=VK_SUCCESS) return r;
        r=vkBindBufferMemory(ctx_.device,b.handle,b.memory,0);
        if(r!=VK_SUCCESS||!host) return r;
        return vkMapMemory(ctx_.device,b.memory,0,bytes,0,&b.mapped);
    }
    void clean(Buffer& b) noexcept {
        if(b.mapped) vkUnmapMemory(ctx_.device,b.memory);
        if(b.handle) vkDestroyBuffer(ctx_.device,b.handle,nullptr);
        if(b.memory) vkFreeMemory(ctx_.device,b.memory,nullptr);
    }
public:
    Worker(Context c,PinnedPipeline pinned,rect::Size z,std::uint64_t generation,std::uint64_t art,
           bool measureImage=false)
      :ctx_(c),pinned_(pinned),size_(z),measureImage_(measureImage),gate_(generation,art){}
    Worker(const Worker&)=delete;
    Worker& operator=(const Worker&)=delete;
    bool safeToRetire() const noexcept { return owner() && (deviceLost_ || (!quarantine_&&gate_.canRetire())); }
    ~Worker() {
        if(!safeToRetire()) std::terminate(); // owner retains/quarantines if unresolved, no implicit wait
        if(!ctx_.device) return;
        if(fence_) vkDestroyFence(ctx_.device,fence_,nullptr);
        if(commands_) vkDestroyCommandPool(ctx_.device,commands_,nullptr);
        if(descriptors_) vkDestroyDescriptorPool(ctx_.device,descriptors_,nullptr);
        clean(readback_);clean(bank_);clean(out_);clean(in_);
        for(auto& i:images_) {
            if(i.exportInfo.reference) AHardwareBuffer_release(i.exportInfo.reference);
            if(i.handle) vkDestroyImage(ctx_.device,i.handle,nullptr);
            if(i.memory) vkFreeMemory(ctx_.device,i.memory,nullptr);
        }
    }
    rect::Check lastMetadata() const noexcept { return owner()?lastLayout_:rect::Check::disallowed; }
    VkResult open(const std::uint32_t* canonicalBank,std::size_t artWords) {
        if(!owner()||attempted_||!gate_.key(0).generation||!gate_.key(0).artEpoch||!rect::valid(size_)||!canonicalBank||artWords!=atlas_crop::AtlasWords||
           !ctx_.device||!ctx_.physical||!ctx_.queue||!ctx_.ahbAndForeignEnabled||
           ctx_.family>=VK_QUEUE_FAMILY_FOREIGN_EXT||!pinned_.pipeline||!pinned_.layout||!pinned_.set)
            return VK_ERROR_INITIALIZATION_FAILED;
        attempted_=true;
        if(!ctx_.exactRequirements) return VK_ERROR_FEATURE_NOT_PRESENT;
        VkPhysicalDeviceProperties props{}; vkGetPhysicalDeviceProperties(ctx_.physical,&props);
        if(props.limits.maxStorageBufferRange<bankBytes) return VK_ERROR_FEATURE_NOT_PRESENT;
        for(auto& i:images_) {
            i.exportInfo=rect::allocate(ctx_.formatQuery,ctx_.exactRequirements,ctx_.device,
                ctx_.physical,size_,measureImage_,i.handle,i.memory,measureImage_);
            lastLayout_=i.exportInfo.metadata;
            if(i.exportInfo.status!=VK_SUCCESS) return fail(i.exportInfo.status);
        }
        if(images_[0].exportInfo.reference==images_[1].exportInfo.reference) return VK_ERROR_INITIALIZATION_FAILED;
        auto r=buffer(in_,packetWords*4,VK_BUFFER_USAGE_STORAGE_BUFFER_BIT,true);
        if(r!=VK_SUCCESS) return fail(r);
        r=buffer(out_,outputBytes(),VK_BUFFER_USAGE_STORAGE_BUFFER_BIT|VK_BUFFER_USAGE_TRANSFER_SRC_BIT,false);
        if(r!=VK_SUCCESS) return fail(r);
        r=buffer(bank_,bankBytes,VK_BUFFER_USAGE_STORAGE_BUFFER_BIT,true);
        if(r!=VK_SUCCESS) return fail(r);
        if(measureImage_) {
            r=buffer(readback_,outputBytes(),VK_BUFFER_USAGE_TRANSFER_DST_BIT,true);
            if(r!=VK_SUCCESS) return fail(r);
            if(readback_.handle==out_.handle||readback_.memory==out_.memory) return VK_ERROR_INITIALIZATION_FAILED;
        }
        std::memcpy(bank_.mapped,canonicalBank,bankBytes);
        VkDescriptorPoolSize poolSize{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,3};
        VkDescriptorPoolCreateInfo pool{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        pool.maxSets=1; pool.poolSizeCount=1; pool.pPoolSizes=&poolSize;
        r=vkCreateDescriptorPool(ctx_.device,&pool,nullptr,&descriptors_);
        if(r!=VK_SUCCESS) return fail(r);
        VkDescriptorSetAllocateInfo sets{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
        sets.descriptorPool=descriptors_; sets.descriptorSetCount=1; sets.pSetLayouts=&pinned_.set;
        r=vkAllocateDescriptorSets(ctx_.device,&sets,&set_);
        if(r!=VK_SUCCESS) return fail(r);
        VkDescriptorBufferInfo bound[3]{{in_.handle,0,packetWords*4},{out_.handle,0,outputBytes()},
                                       {bank_.handle,0,bankBytes}};
        VkWriteDescriptorSet writes[3]{};
        for(std::uint32_t p=0;p<3;++p) {
            writes[p].sType=VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            writes[p].dstSet=set_; writes[p].dstBinding=p; writes[p].descriptorCount=1;
            writes[p].descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_BUFFER; writes[p].pBufferInfo=&bound[p];
        }
        vkUpdateDescriptorSets(ctx_.device,3,writes,0,nullptr);
        VkCommandPoolCreateInfo cp{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
        cp.flags=VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;cp.queueFamilyIndex=ctx_.family;
        r=vkCreateCommandPool(ctx_.device,&cp,nullptr,&commands_);
        if(r!=VK_SUCCESS) return fail(r);
        VkCommandBufferAllocateInfo cmd{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
        cmd.commandPool=commands_;cmd.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY;cmd.commandBufferCount=1;
        r=vkAllocateCommandBuffers(ctx_.device,&cmd,&command_);
        if(r!=VK_SUCCESS) return fail(r);
        VkFenceCreateInfo fc{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        r=vkCreateFence(ctx_.device,&fc,nullptr,&fence_);
        if(r!=VK_SUCCESS) return fail(r);
        open_=true;return VK_SUCCESS;
    }
    // Caller pins window/placement and serializes access to actual queue. No Java handles/actions here.
    VkResult submit(unsigned slot,std::uint64_t gen,std::uint64_t art,std::uint64_t serial,
                    const std::uint32_t* words,std::size_t count,rect::Size hostRegion,bool premultipliedUnscaled,
                    const std::uint8_t* fixtureRgba=nullptr,std::size_t fixtureBytes=0) {
        // In diagnostic mode only the trusted native, independently fixed CPU fixture supplies these bytes.
        // Do not expose these arguments as a JNI request or derive them from any GPU buffer.
        if(!owner()||!open_||quarantine_||deviceLost_||!gate_.admitted(slot,gen,art,serial)||!words||
           count<atlas_crop::Header||count>packetWords||!premultipliedUnscaled||
           hostRegion.width!=size_.width||hostRegion.height!=size_.height) return VK_NOT_READY;
        if(measureImage_ ? (!fixtureRgba || fixtureBytes!=outputBytes()) : (fixtureRgba || fixtureBytes))
            return VK_ERROR_INITIALIZATION_FAILED;
        // Caller owns immutable input through this copy; no JNI direct buffer mutability contract here.
        std::array<std::uint32_t,packetWords> sealed{};
        std::memcpy(sealed.data(),words,count*4);
        const auto prev=gate_.key(slot);
        const bool reused=gate_.state(slot)==State::released;
        const Target target{prev,serial,size_.width,size_.height,ctx_.family,
            reused?Prior::ForeignPublished:Prior::FreshVulkanExport,true,true,true};
        const ReleaseEvidence release{prev,reused};
        if(!plan(target,release,sealed.data(),count,outputBytes(),bankBytes).ready)
            return VK_ERROR_INITIALIZATION_FAILED;
        std::memcpy(in_.mapped,sealed.data(),sealed.size()*4);
        if(measureImage_) {
            lastChecked_={};
            std::memcpy(expected_.data(),fixtureRgba,fixtureBytes);
            auto* dst=static_cast<std::uint8_t*>(readback_.mapped);
            // A skipped, stale or partial transfer cannot match the same pixel left as poison.
            for(std::size_t i=0;i<fixtureBytes;++i) dst[i]=expected_[i]^std::uint8_t{0xff};
        }
        auto r=vkResetCommandBuffer(command_,0);
        if(r!=VK_SUCCESS) return fail(r);
        VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        begin.flags=VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        r=vkBeginCommandBuffer(command_,&begin);
        if(r!=VK_SUCCESS) return fail(r);
        if(!record({command_,pinned_.pipeline,pinned_.layout,set_,out_.handle,images_[slot].handle},
            target,release,sealed.data(),count,outputBytes(),bankBytes,readback_.handle,
            measureImage_?outputBytes():0)) return VK_ERROR_INITIALIZATION_FAILED;
        r=vkEndCommandBuffer(command_);
        if(r!=VK_SUCCESS) return fail(r);
        r=vkResetFences(ctx_.device,1,&fence_);
        if(r!=VK_SUCCESS) return fail(r);
        VkSubmitInfo sub{VK_STRUCTURE_TYPE_SUBMIT_INFO};
        sub.commandBufferCount=1;sub.pCommandBuffers=&command_;
        r=vkQueueSubmit(ctx_.queue,1,&sub,fence_);
        if(r!=VK_SUCCESS) return fail(r,true);
        if(!gate_.submitted(slot,gen,art,serial)) return fail(VK_ERROR_UNKNOWN,true);
        if(measureImage_) evidence_[slot]={gate_.key(slot),PixelOutcome::pending,0,0};
        return VK_SUCCESS;
    }
    VkResult poll() noexcept {
        if(!owner()||gate_.running()>=2||quarantine_||deviceLost_) return VK_NOT_READY;
        const auto r=vkGetFenceStatus(ctx_.device,fence_);
        if(r==VK_SUCCESS) {
            const auto slot=gate_.running();
            gate_.observed(Fence::complete);
            if(measureImage_) {
                const auto count=outputBytes();
                const auto* pixels=static_cast<const std::uint8_t*>(readback_.mapped);
                auto& e=evidence_[slot];
                lastChecked_=gate_.key(slot);
                e={gate_.key(slot),PixelOutcome::exact,count,count};
                for(std::size_t i=0;i<count;++i) {
                    if(pixels[i]!=expected_[i] && e.outcome==PixelOutcome::exact) {
                        e.firstMismatch=i;
                        e.outcome=PixelOutcome::mismatch;
                    }
                }
            }
        }
        else if(r!=VK_NOT_READY) { gate_.observed(r==VK_ERROR_DEVICE_LOST?Fence::lost:Fence::unknown);return fail(r,true); }
        return r;
    }
    PixelEvidence measured(unsigned slot) const noexcept {
        if(!owner()||slot>=2||quarantine_||deviceLost_) return {};
        return measureImage_?evidence_[slot]:PixelEvidence{{},PixelOutcome::disabled,0,0};
    }
    Producer completed(unsigned slot) const noexcept {
        if(!owner()||slot>=2||quarantine_||deviceLost_||
           (measureImage_&&evidence_[slot].outcome!=PixelOutcome::exact)) return {};
        return gate_.completed(slot);
    }
    // Pre-adoption offer only. Never authorizes setBuffer or a compositor handoff.
    const rect::Output* unopenedSlotForBridge(unsigned slot) const noexcept {
        return owner()&&open_&&measureImage_&&slot<2&&!quarantine_&&!deviceLost_&&
            gate_.state(slot)==State::fresh ? &images_[slot].exportInfo : nullptr;
    }
    bool copyCheckedPixels(Producer p,std::uint8_t* dst,std::size_t bytes) const noexcept {
        if(!dst||!measureImage_||p.slot>=2||bytes!=outputBytes()||
           !completed(p.slot).key.same(p.key)||!lastChecked_.same(p.key)||!p.key.publication) return false;
        std::memcpy(dst,readback_.mapped,bytes);return true;
    }
    // Consumes producer receipt. Returned reference is borrowed; JNI creates its own managed reference.
    const rect::Output* beginTrustedHandoff(Producer p) noexcept {
        return p.slot<2&&completed(p.slot).key.same(p.key)&&
               gate_.handoff(p)?&images_[p.slot].exportInfo:nullptr;
    }
    // No JNI exposure: native release-fence authority calls only after matching positive wait.
    bool trustedRelease(Producer p) noexcept { return owner()&&gate_.release(p); }
};
}
