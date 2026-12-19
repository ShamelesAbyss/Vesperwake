// SPDX-License-Identifier: Apache-2.0
#pragma once

#include "eidolith_wide_upload_scratch.hpp"
#include "eidolith_wide_session_gate.hpp"
#include <atomic>
#if defined(VESPER_EIDOLITH_CANONICAL_ATLAS_WSI) && VESPER_EIDOLITH_CANONICAL_ATLAS_WSI
#include "eidolith_atlas_crop.hpp"
#if defined(VESPER_EIDOLITH_VULKAN_SCENE) && VESPER_EIDOLITH_VULKAN_SCENE
#include "eidolith_vulkan_scene.hpp"
#include "eidolith_vulkan_scene_spirv.hpp"
#if defined(VESPER_EIDOLITH_VULKAN_EXPEDITION) && VESPER_EIDOLITH_VULKAN_EXPEDITION
#include "eidolith_expedition_wsi.hpp"
#include "eidolith_expedition_stamp.hpp"
#include "eidolith_expedition_wsi_spirv.hpp"
#endif
#endif
#endif

// Included only by the opt-in WSI translation unit after its Preview helpers.
namespace {
namespace eidolith_wide {
constexpr VkDeviceSize inputCapacity(VkDeviceSize initialBytes, bool canonical) {
#if defined(VESPER_EIDOLITH_CANONICAL_ATLAS_WSI) && VESPER_EIDOLITH_CANONICAL_ATLAS_WSI
#if defined(VESPER_EIDOLITH_VULKAN_SCENE) && VESPER_EIDOLITH_VULKAN_SCENE
    if(canonical) return eidolith::vulkan_scene::capacity*sizeof(uint32_t);
#else
    if(canonical) return (eidolith::atlas_crop::Header+
        eidolith::atlas_crop::WordsPerChunk*eidolith::atlas_crop::MaxChunks)*sizeof(uint32_t);
#endif
#else
    (void)canonical;
#endif
    return initialBytes;
}
struct Buffer {
    VkBuffer handle{};
    VkDeviceMemory memory{};
    void* mapped{};
};

struct Resources {
    Preview& preview;
    std::array<Buffer, 3> buffers{};
    VkImage image{};
    VkDeviceMemory imageMemory{};
    VkDescriptorSetLayout descriptors{};
    VkDescriptorPool descriptorPool{};
    VkDescriptorSet set{};
    VkPipelineLayout layout{};
    VkShaderModule module{};
    VkPipeline pipeline{};

    explicit Resources(Preview& owner) : preview(owner) {}
    Resources(const Resources&) = delete;
    Resources& operator=(const Resources&) = delete;

    ~Resources() {
        const auto device = preview.device;
        if (!device) return;
        // A native worker owns the WSI resources; the UI must never wait here.
        if (preview.submitted) (void)vkDeviceWaitIdle(device);
        vkDestroyPipeline(device,pipeline,nullptr);
        vkDestroyShaderModule(device,module,nullptr);
        vkDestroyPipelineLayout(device,layout,nullptr);
        vkDestroyDescriptorPool(device,descriptorPool,nullptr);
        vkDestroyDescriptorSetLayout(device,descriptors,nullptr);
        for (const auto& buffer : buffers) {
            if (buffer.mapped) vkUnmapMemory(device,buffer.memory);
            vkDestroyBuffer(device,buffer.handle,nullptr);
            vkFreeMemory(device,buffer.memory,nullptr);
        }
        vkDestroyImage(device,image,nullptr);
        vkFreeMemory(device,imageMemory,nullptr);
    }

    void storage(Buffer& out, VkDeviceSize length, VkBufferUsageFlags usage) const {
        const auto device=preview.device;
        VkBufferCreateInfo info{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        info.size=length; info.usage=usage; info.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        check(vkCreateBuffer(device,&info,nullptr,&out.handle),"Wide buffer");
        VkMemoryRequirements req{};
        vkGetBufferMemoryRequirements(device,out.handle,&req);
        VkMemoryAllocateInfo memory{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        memory.allocationSize=req.size;
        memory.memoryTypeIndex=Atlas::type(preview.physical,req.memoryTypeBits,
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT|VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,0);
        if(memory.memoryTypeIndex==UINT32_MAX || req.size>4*1024*1024)
            throw std::runtime_error("Wide coherent buffer bounds");
        check(vkAllocateMemory(device,&memory,nullptr,&out.memory),"Wide buffer memory");
        check(vkBindBufferMemory(device,out.handle,out.memory,0),"Bind wide buffer");
        check(vkMapMemory(device,out.memory,0,length,0,&out.mapped),"Map wide buffer");
    }

    void setup(eidolith_wide_upload::Words shader, eidolith_wide_upload::Words words, VkExtent2D size,
               const uint8_t* bank=nullptr, VkDeviceSize bankBytes=0, bool strictScene=false) {
        const auto device=preview.device;
        constexpr auto sourceFormat=VK_FORMAT_R8G8B8A8_UNORM;
        preview.directField(DirectField::sourceFormat,sourceFormat);
        const bool direct=strictScene&&preview.swapFormat==sourceFormat;
        if(!direct) {
        VkFormatProperties source{},target{};
        vkGetPhysicalDeviceFormatProperties(preview.physical,sourceFormat,&source);
        vkGetPhysicalDeviceFormatProperties(preview.physical,preview.swapFormat,&target);
        if (!(source.optimalTilingFeatures&VK_FORMAT_FEATURE_BLIT_SRC_BIT) ||
            !(target.optimalTilingFeatures&VK_FORMAT_FEATURE_BLIT_DST_BIT))
            throw std::runtime_error("Wide blit format");
        }
        const VkDeviceSize actualBytes=words.size()*sizeof(uint32_t);
        const VkDeviceSize inBytes=inputCapacity(actualBytes,bank!=nullptr), outBytes=size.width*size.height*4;
        storage(buffers[0],inBytes,VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
        storage(buffers[1],outBytes,VK_BUFFER_USAGE_STORAGE_BUFFER_BIT|VK_BUFFER_USAGE_TRANSFER_SRC_BIT);
        std::memcpy(buffers[0].mapped,words.data(),static_cast<size_t>(actualBytes));
        std::memset(buffers[1].mapped,0,static_cast<size_t>(outBytes));
        const uint32_t bindingCount=bank ? 3u : 2u;
        if(bank) {
            storage(buffers[2],bankBytes,VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
            std::memcpy(buffers[2].mapped,bank,static_cast<size_t>(bankBytes));
        }

        if(!direct) {
        VkImageCreateInfo im{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        im.imageType=VK_IMAGE_TYPE_2D; im.format=sourceFormat; im.extent={size.width,size.height,1};
        im.mipLevels=1; im.arrayLayers=1; im.samples=VK_SAMPLE_COUNT_1_BIT;
        im.tiling=VK_IMAGE_TILING_OPTIMAL; im.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        im.usage=VK_IMAGE_USAGE_TRANSFER_DST_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
        check(vkCreateImage(device,&im,nullptr,&image),"Wide blit image");
        VkMemoryRequirements req{};
        vkGetImageMemoryRequirements(device,image,&req);
        VkMemoryAllocateInfo memory{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        memory.allocationSize=req.size;
        memory.memoryTypeIndex=Atlas::type(preview.physical,req.memoryTypeBits,0,VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if(memory.memoryTypeIndex==UINT32_MAX || req.size>4*1024*1024)
            throw std::runtime_error("Wide blit memory bounds");
        check(vkAllocateMemory(device,&memory,nullptr,&imageMemory),"Wide blit memory");
        check(vkBindImageMemory(device,image,imageMemory,0),"Bind wide blit image");
        }

        const std::array<VkDescriptorSetLayoutBinding,3> bindings{{
            {0,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr},
            {1,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr},
            {2,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr},
        }};
        VkDescriptorSetLayoutCreateInfo dl{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        dl.bindingCount=bindingCount; dl.pBindings=bindings.data();
        check(vkCreateDescriptorSetLayout(device,&dl,nullptr,&descriptors),"Wide descriptors");
        const VkDescriptorPoolSize poolSize{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,bindingCount};
        VkDescriptorPoolCreateInfo pool{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        pool.maxSets=1; pool.poolSizeCount=1; pool.pPoolSizes=&poolSize;
        check(vkCreateDescriptorPool(device,&pool,nullptr,&descriptorPool),"Wide pool");
        VkDescriptorSetAllocateInfo ds{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
        ds.descriptorPool=descriptorPool; ds.descriptorSetCount=1; ds.pSetLayouts=&descriptors;
        check(vkAllocateDescriptorSets(device,&ds,&set),"Wide sets");
        const std::array<VkDescriptorBufferInfo,3> fields{{
            {buffers[0].handle,0,actualBytes},{buffers[1].handle,0,outBytes},{buffers[2].handle,0,bankBytes},
        }};
        std::array<VkWriteDescriptorSet,3> writes{};
        for(uint32_t i=0;i<bindingCount;++i) {
            writes[i]={VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
            writes[i].dstBinding=i; writes[i].dstSet=set; writes[i].descriptorCount=1;
            writes[i].descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_BUFFER; writes[i].pBufferInfo=&fields[i];
        }
        vkUpdateDescriptorSets(device,bindingCount,writes.data(),0,nullptr);
        VkPipelineLayoutCreateInfo pl{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        pl.setLayoutCount=1; pl.pSetLayouts=&descriptors;
        check(vkCreatePipelineLayout(device,&pl,nullptr,&layout),"Wide pipeline layout");
        VkShaderModuleCreateInfo sm{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        sm.codeSize=shader.size()*4; sm.pCode=shader.data();
        check(vkCreateShaderModule(device,&sm,nullptr,&module),"Wide shader module");
        VkComputePipelineCreateInfo cp{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        cp.layout=layout; cp.stage={VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO};
        cp.stage.stage=VK_SHADER_STAGE_COMPUTE_BIT; cp.stage.module=module; cp.stage.pName="main";
        check(vkCreateComputePipelines(device,VK_NULL_HANDLE,1,&cp,nullptr,&pipeline),"Wide compute pipeline");
    }

    void setInputRange(VkDeviceSize actualBytes) {
        const VkDescriptorBufferInfo field{buffers[0].handle,0,actualBytes};
        VkWriteDescriptorSet write{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
        write.dstSet=set;write.dstBinding=0;write.descriptorCount=1;
        write.descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;write.pBufferInfo=&field;
        vkUpdateDescriptorSets(preview.device,1,&write,0,nullptr);
    }

    bool present(VkExtent2D size, uint32_t chunks, eidolith::strict_present::Retirement* retirement=nullptr, bool* graphicsPending=nullptr) {
        auto& p=preview;
        const auto device=p.device;
        uint32_t index{};
        p.directStage(DirectStage::acquire);
        const auto acquired=vkAcquireNextImageKHR(device,p.swap,100'000'000,VK_NULL_HANDLE,p.acquire,&index);
        p.directField(DirectField::acquireResult,acquired);
        if (acquired!=VK_SUBOPTIMAL_KHR) check(acquired,"Acquire wide surface");
        p.acquirePending=true;
        if(retirement && !retirement->acquire()) throw std::runtime_error("Strict acquire tracking");
        p.directStage(DirectStage::acquireFence);
        const auto ready=vkWaitForFences(device,1,&p.acquire,VK_TRUE,500'000'000);
        p.directField(DirectField::acquireFenceResult,ready);
        if(ready==VK_SUCCESS || ready==VK_ERROR_DEVICE_LOST) p.acquirePending=false;
        check(ready,"Wait wide surface acquire");
        if(index>=p.imageCount) throw std::runtime_error("Wide acquired image index");
        if(retirement && retirement->pending(index)) {
            check(vkWaitForFences(device,1,&p.presentFences[index],VK_TRUE,500'000'000),"Wait exact image retirement fence");
            if(!retirement->fenceObserved(index)) throw std::runtime_error("Strict present fence identity");
            check(vkResetFences(device,1,&p.presentFences[index]),"Reset exact image retirement fence");
        }

        p.directStage(DirectStage::commands);
        const auto cmd=p.command;
        VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        begin.flags=VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        check(vkBeginCommandBuffer(cmd,&begin),"Begin wide frame");
        vkCmdBindPipeline(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,pipeline);
        vkCmdBindDescriptorSets(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,layout,0,1,&set,0,nullptr);
        vkCmdDispatch(cmd,(size.width+7)/8,(size.height+7)/8,chunks);
        VkBufferMemoryBarrier visible{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};
        visible.srcAccessMask=VK_ACCESS_SHADER_WRITE_BIT;
        visible.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT|VK_ACCESS_HOST_READ_BIT;
        visible.srcQueueFamilyIndex=visible.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
        visible.buffer=buffers[1].handle; visible.size=VK_WHOLE_SIZE;
        vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            VK_PIPELINE_STAGE_TRANSFER_BIT|VK_PIPELINE_STAGE_HOST_BIT,0,0,nullptr,1,&visible,0,nullptr);

        const auto transfer=[&](VkImage handle,VkImageLayout from,VkImageLayout to,VkAccessFlags old,
                VkAccessFlags next,VkPipelineStageFlags source,VkPipelineStageFlags target) {
            VkImageMemoryBarrier i{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
            i.srcQueueFamilyIndex=i.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
            i.image=handle; i.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
            i.oldLayout=from; i.newLayout=to; i.srcAccessMask=old; i.dstAccessMask=next;
            vkCmdPipelineBarrier(cmd,source,target,0,0,nullptr,0,nullptr,1,&i);
        };
        const auto swap=p.images[index];
        if(retirement) {
            transfer(swap,VK_IMAGE_LAYOUT_UNDEFINED,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                0,VK_ACCESS_TRANSFER_WRITE_BIT,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT);
            eidolith::normalized_wsi::record(cmd,buffers[1].handle,image,swap,size);
        } else {
        for (auto target : {image,swap}) {
            transfer(target,VK_IMAGE_LAYOUT_UNDEFINED,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                0,VK_ACCESS_TRANSFER_WRITE_BIT,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT);
        }
        VkBufferImageCopy copy{};
        copy.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1}; copy.imageExtent={size.width,size.height,1};
        vkCmdCopyBufferToImage(cmd,buffers[1].handle,image,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&copy);
        transfer(image,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
            VK_ACCESS_TRANSFER_WRITE_BIT,VK_ACCESS_TRANSFER_READ_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT);
        VkImageBlit blit{};
        blit.srcSubresource=blit.dstSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1};
        blit.srcOffsets[1]={static_cast<int32_t>(size.width),static_cast<int32_t>(size.height),1};
        blit.dstOffsets[1]={static_cast<int32_t>(p.extent.width),static_cast<int32_t>(p.extent.height),1};
        vkCmdBlitImage(cmd,image,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,swap,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
            1,&blit,VK_FILTER_NEAREST);
        }
        transfer(swap,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
            VK_ACCESS_TRANSFER_WRITE_BIT,0,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT);
        check(vkEndCommandBuffer(cmd),"End wide frame");
        VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
        submit.commandBufferCount=1; submit.pCommandBuffers=&cmd;
        submit.signalSemaphoreCount=1; submit.pSignalSemaphores=&p.handoff[index];
        p.directStage(DirectStage::submit);
        const auto submitted=vkQueueSubmit(p.queue,1,&submit,p.rendered);
        p.directField(DirectField::submitResult,submitted);
        check(submitted,"Submit wide frame");
        p.submitted=true;
        if(graphicsPending) *graphicsPending=true;
        VkPresentInfoKHR presentInfo{VK_STRUCTURE_TYPE_PRESENT_INFO_KHR};
        presentInfo.waitSemaphoreCount=1; presentInfo.pWaitSemaphores=&p.handoff[index];
        presentInfo.swapchainCount=1; presentInfo.pSwapchains=&p.swap; presentInfo.pImageIndices=&index;
#if defined(VK_EXT_swapchain_maintenance1) && defined(VK_EXT_surface_maintenance1)
        VkSwapchainPresentFenceInfoEXT presentFence{VK_STRUCTURE_TYPE_SWAPCHAIN_PRESENT_FENCE_INFO_EXT};
        if(retirement && p.presentFencesEnabled) {
            presentFence.swapchainCount=1;
            presentFence.pFences=&p.presentFences[index];
            presentInfo.pNext=&presentFence;
        }
#endif
        p.directStage(DirectStage::present);
        const auto outcome=vkQueuePresentKHR(p.queue,&presentInfo);
        p.directField(DirectField::presentResult,outcome);
        if(retirement) retirement->presented(index,outcome==VK_SUCCESS||outcome==VK_SUBOPTIMAL_KHR,p.presentFencesEnabled);
        if(outcome!=VK_SUBOPTIMAL_KHR) check(outcome,"Queue wide present");
        p.directStage(DirectStage::renderFence);
        const auto rendered=vkWaitForFences(device,1,&p.rendered,VK_TRUE,1'000'000'000);
        p.directField(DirectField::renderFenceResult,rendered);
        check(rendered,"Wait wide frame");
        if(graphicsPending) *graphicsPending=false;
        return acquired==VK_SUCCESS && outcome==VK_SUCCESS;
    }
};

inline bool valid(eidolith_wide_upload::Words words) {
    if(words.size()<7) return false;
    const auto w=words[0],h=words[1],cols=words[2],rows=words[3],count=words[6];
    if(!w||w>192||!h||h>128||!cols||cols>128||!rows||rows>128||!count||count>25) return false;
    const size_t clips=7+cols+1+rows+1+cols*rows;
    if(words.size()!=clips+4*count) return false;
    for(uint32_t n=0;n<count;++n) {
        const auto a=words.data()+clips+4*n;
        if(a[0]>=a[2]||a[1]>=a[3]||a[2]>w||a[3]>h) return false;
        for(uint32_t j=0;j<n;++j) {
            const auto b=words.data()+clips+4*j;
            if(a[0]<b[2]&&b[0]<a[2]&&a[1]<b[3]&&b[1]<a[3]) return false;
        }
    }
    return true;
}
} // namespace eidolith_wide
} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithWideViewportActivity_nativePresentWide(
    JNIEnv* env,jclass,jobject surface,jbyteArray shaderBytes,jbyteArray packet,jbyteArray proof) {
    if(!surface||!shaderBytes||!packet||!proof) return env->NewStringUTF("Unavailable: wide arguments");
    try {
        const auto shaderSize=env->GetArrayLength(shaderBytes), packetSize=env->GetArrayLength(packet);
        if(shaderSize<20||shaderSize>65536||shaderSize%4||packetSize<28||packetSize>68*1024||packetSize%4)
            return env->NewStringUTF("Unavailable: wide encoded size");
        // Each lab Activity's serial worker shuts down with that Activity.
        // Keep only host byte copies per worker; Vulkan objects, surfaces and
        // proof buffers still retire synchronously after each single draw.
        thread_local eidolith_wide_upload::Scratch<65536> shaderUpload;
        thread_local eidolith_wide_upload::Scratch<68*1024> packetUpload;
        const auto shader=shaderUpload.stage(static_cast<size_t>(shaderSize));
        const auto words=packetUpload.stage(static_cast<size_t>(packetSize));
        if(!shader||!words) return env->NewStringUTF("Unavailable: wide staging size");
        env->GetByteArrayRegion(shaderBytes,0,shaderSize,reinterpret_cast<jbyte*>(shader.data()));
        if(env->ExceptionCheck()) return nullptr;
        env->GetByteArrayRegion(packet,0,packetSize,reinterpret_cast<jbyte*>(words.data()));
        if(env->ExceptionCheck()) return nullptr;
        if(shader[0]!=0x07230203||!eidolith_wide::valid(words)) return env->NewStringUTF("Unavailable: wide packet");
        const VkExtent2D size{words[0],words[1]};
        const auto proofSize=static_cast<jsize>(size.width*size.height*4);
        if(env->GetArrayLength(proof)!=proofSize) return env->NewStringUTF("Unavailable: wide proof size");
        Preview preview;
        preview.window=ANativeWindow_fromSurface(env,surface);
        if(env->ExceptionCheck()) return nullptr;
        if(!preview.window) return env->NewStringUTF("Unavailable: missing wide window");
        if(const auto why=initialize(preview,nullptr,true)) return env->NewStringUTF(why);
        if(preview.extent.width!=size.width||preview.extent.height!=size.height)
            return env->NewStringUTF("Unavailable: wide surface extent mismatch");
        eidolith_wide::Resources resources(preview);
        resources.setup(shader,words,size);
        resources.present(size,words[6]);
        env->SetByteArrayRegion(proof,0,proofSize,reinterpret_cast<const jbyte*>(resources.buffers[1].mapped));
        if(env->ExceptionCheck()) return nullptr;
        return env->NewStringUTF("Wide viewport queued");
    } catch(const std::exception& failure) {
        char message[200];
        std::snprintf(message,sizeof(message),"Unavailable: wide viewport %s",failure.what());
        return env->NewStringUTF(message);
    } catch(...) {
        return env->NewStringUTF("Unavailable: unknown wide viewport failure");
    }
}

// Android must bind the current world/view token to generation + serial and
// externally corroborate the consumer notification. No call in this ABI
// establishes compositor presentation or panel scanout.
namespace {
std::atomic_flag wideReusableOccupied=ATOMIC_FLAG_INIT;

struct WideReusableClaim {
    bool held=!wideReusableOccupied.test_and_set(std::memory_order_acquire);
    WideReusableClaim()=default;
    WideReusableClaim(const WideReusableClaim&)=delete;
    WideReusableClaim& operator=(const WideReusableClaim&)=delete;
    ~WideReusableClaim() { if(held) wideReusableOccupied.clear(std::memory_order_release); }
};

struct WideReusable {
    // Reverse destruction retains the claim until all WSI objects/ANativeWindow
    // have retired. A driver stuck retiring cannot start another owner.
    WideReusableClaim claim;
    Preview preview;
    eidolith_wide::Resources resources{preview};
    eidolith_wide_session::SessionGate gate;
    VkExtent2D size{};
    jsize packetSize{};
    jlong artEpoch{}; // Zero is the legacy material sketch ABI.
    bool ownedScene=false;
    bool expedition=false;
    bool graphicsPending=false;
    bool retirementProven=false;
    eidolith::strict_present::Retirement retirement;
    jlong sceneWorld=0,sceneViewport=0,sceneFrame=-1;
    eidolith::direct_trace::Trace sceneOpenTrace;
    explicit WideReusable(jlong generation) : gate(generation), retirement(static_cast<uint64_t>(generation)) {}
};
// A blocked strict scene must outlive its worker; the process-wide claim bounds this quarantine to one.
struct WideReusableDeleter {
    void operator()(WideReusable* session) const noexcept {
        if(!session->ownedScene || session->retirementProven || (session->retirement.noOwnershipStarted() && !session->preview.acquirePending && !session->graphicsPending)) delete session;
    }
};
thread_local std::unique_ptr<WideReusable,WideReusableDeleter> wideReusable;
constexpr jint wideOk=1, wideReject=0, wideFailed=-1;
thread_local eidolith::direct_trace::Trace directTrace;

template<size_t N>
eidolith_wide_upload::Words wideRead(JNIEnv* env,jbyteArray array,jsize minimum,
                                     eidolith_wide_upload::Scratch<N>& storage,bool exactPinnedShader=false) {
    if(!array) return {};
    const auto length=env->GetArrayLength(array);
    if(length<minimum||length%4||static_cast<size_t>(length)>N) return {};
    const auto bytes=static_cast<size_t>(length);
    const auto words=exactPinnedShader ? storage.stagePinnedShader(bytes) : storage.stage(bytes);
    if(!words) return {};
    env->GetByteArrayRegion(array,0,length,reinterpret_cast<jbyte*>(words.data()));
    return env->ExceptionCheck() ? eidolith_wide_upload::Words{} : words;
}
bool wideValid(eidolith_wide_upload::Words words,jlong artEpoch,bool ownedScene,bool expedition) {
    if(expedition) {
#if defined(VESPER_EIDOLITH_VULKAN_EXPEDITION) && VESPER_EIDOLITH_VULKAN_EXPEDITION
        // Only internal immutable rows built by expedition::prepare reach here.
        return words&&ownedScene&&artEpoch>0&&words.size()==512&&words[0]==0x31505845&&
               words[14]>=1&&words[14]<=192&&words[15]>=1&&words[15]<=128;
#else
        return false;
#endif
    }
#if defined(VESPER_EIDOLITH_VULKAN_SCENE) && VESPER_EIDOLITH_VULKAN_SCENE
    if(ownedScene) return artEpoch>0&&eidolith::vulkan_scene::valid(words.data(),words.size());
#else
    if(ownedScene)return false;
#endif
    if(!words) return false;
#if defined(VESPER_EIDOLITH_CANONICAL_ATLAS_WSI) && VESPER_EIDOLITH_CANONICAL_ATLAS_WSI
    if(artEpoch>0) return eidolith::atlas_crop::valid(words.data(),words.size());
#endif
    return artEpoch==0&&eidolith_wide::valid(words);
}

jint wideOpen(JNIEnv* env,jobject surface,jbyteArray shaderBytes,jbyteArray packet,jlong generation,
              const uint8_t* bank,VkDeviceSize bankBytes,jlong artEpoch,bool ownedScene=false,bool expedition=false) {
    if(wideReusable||!surface||generation<=0) return wideReject;
    try {
        thread_local eidolith_wide_upload::Scratch<65536> shaderUpload;
        thread_local eidolith_wide_upload::Scratch<68*1024> packetUpload;
        eidolith_wide_upload::Words shader{};
#if defined(VESPER_EIDOLITH_VULKAN_EXPEDITION) && VESPER_EIDOLITH_VULKAN_EXPEDITION
        if(expedition) {
            // Do not broaden the 64 KiB public/legacy limit for this native-only shader.
            constexpr auto pinnedBytes=sizeof(eidolith::expedition_wsi::spirv);
            static_assert(pinnedBytes<=0x7fffffffU); // Exact Java byte-array length domain.
            thread_local eidolith_wide_upload::Scratch<pinnedBytes> expeditionShaderUpload;
            shader=wideRead(env,shaderBytes,20,expeditionShaderUpload,true);
        } else
#endif
        {
            shader=wideRead(env,shaderBytes,20,shaderUpload);
        }
        if(!shader||shader[0]!=0x07230203) return wideReject;
        const auto words=wideRead(env,packet,artEpoch>0?12:28,packetUpload);
        if(!wideValid(words,artEpoch,ownedScene,expedition)) return wideReject;
        if(ownedScene)directTrace.mark(DirectStage::exclusiveOwner);
        auto session=std::make_unique<WideReusable>(generation);
        if(!session->claim.held) return wideReject;
        auto& preview=session->preview;
        if(ownedScene)preview.directTrace=&directTrace;
        const auto w=words[expedition?14:0],h=words[expedition?15:1];
        preview.directField(DirectField::requestedW,w);preview.directField(DirectField::requestedH,h);
        preview.directStage(DirectStage::nativeWindow);
        preview.window=ANativeWindow_fromSurface(env,surface);
        if(env->ExceptionCheck()||!preview.window) return wideReject;
        if(ownedScene) {
            preview.directField(DirectField::windowW,ANativeWindow_getWidth(preview.window));
            preview.directField(DirectField::windowH,ANativeWindow_getHeight(preview.window));
        }
        if(initialize(preview,nullptr,true,false,nullptr,ownedScene)) return wideFailed;
        session->size={w,h};
        preview.directStage(DirectStage::extent);
        if(preview.extent.width!=session->size.width||preview.extent.height!=session->size.height)
            return wideReject;
        session->packetSize=static_cast<jsize>(eidolith_wide::inputCapacity(words.size()*sizeof(uint32_t),artEpoch>0));
        session->artEpoch=artEpoch;
        session->ownedScene=ownedScene;
        session->expedition=expedition;
#if defined(VESPER_EIDOLITH_VULKAN_SCENE) && VESPER_EIDOLITH_VULKAN_SCENE
        if(ownedScene) session->packetSize=static_cast<jsize>(eidolith::vulkan_scene::capacity*sizeof(uint32_t));
#endif
        preview.directStage(DirectStage::pipeline);
        session->resources.setup(shader,words,session->size,bank,bankBytes,ownedScene);
        preview.directStage(DirectStage::open);
        wideReusable.reset(session.release());
        return wideOk;
    } catch(const VulkanFailure& fail) {
        if(ownedScene)directTrace.value[DirectField::exceptionResult]=fail.result;
        return wideFailed;
    } catch(...) { return wideFailed; }
}

jint widePresent(JNIEnv* env,jbyteArray packet,jbyteArray proof,jlong generation,jlong serial,jlong artEpoch,bool ownedScene=false,bool expedition=false) {
    auto* session=wideReusable.get();
    if(!session||session->ownedScene!=ownedScene||session->expedition!=expedition||session->artEpoch!=artEpoch||!session->gate.ready(generation,serial)||!packet||!proof)
        return wideReject;
    const auto packetBytes=env->GetArrayLength(packet);
    if(artEpoch>0 ? packetBytes>session->packetSize : packetBytes!=session->packetSize) return wideReject;
    const auto size=session->size;
    const auto proofSize=static_cast<jsize>(size.width*size.height*4);
    if(env->GetArrayLength(proof)!=proofSize) return wideReject;
    try {
        thread_local eidolith_wide_upload::Scratch<68*1024> packetUpload;
        const auto words=wideRead(env,packet,artEpoch>0?12:28,packetUpload);
        if(!wideValid(words,artEpoch,ownedScene,expedition)||words[expedition?14:0]!=size.width||words[expedition?15:1]!=size.height)
            return wideReject;
#if defined(VESPER_EIDOLITH_VULKAN_EXPEDITION) && VESPER_EIDOLITH_VULKAN_EXPEDITION
        if(expedition&&!eidolith::expedition_stamp::matches(words.data(),words.size(),generation,serial))return wideReject;
#endif
        auto& p=session->preview;
        p.directStage(DirectStage::reset);
        if(session->gate.reused()) {
            // Success of preceding present() requires previous command fence;
            // acquiring the same image gates its present-wait semaphore separately.
            check(vkResetCommandPool(p.device,p.pool,0),"Reset wide command pool");
            const std::array<VkFence,2> fences{p.acquire,p.rendered};
            check(vkResetFences(p.device,static_cast<uint32_t>(fences.size()),fences.data()),"Reset wide fences");
        }
        // Shader validates packet.words.length() exactly; the range is the payload,
        // not the maximum backing allocation. Prior graphics work retired above.
        if(artEpoch>0)session->resources.setInputRange(static_cast<VkDeviceSize>(packetBytes));
        std::memcpy(session->resources.buffers[0].mapped,words.data(),static_cast<size_t>(packetBytes));
        // The shader skips AIR and uncovered pixels. Clear the coherent staging
        // output every frame; the prior render fence was observed before reuse.
        std::memset(session->resources.buffers[1].mapped,0,static_cast<size_t>(proofSize));
        if(!session->resources.present(size,artEpoch>0?1u:words[6],
            ownedScene?&session->retirement:nullptr,ownedScene?&session->graphicsPending:nullptr)) {
            // A suboptimal swapchain may accept a queue operation but is not a
            // valid candidate witness for this surface generation.
            session->gate.retire();
            return wideFailed;
        }
        p.directStage(DirectStage::queueReceipt);
        if(!session->gate.queued(generation,serial)) {
            session->gate.retire();
            return wideFailed;
        }
        p.directStage(DirectStage::producerCopy);
        env->SetByteArrayRegion(proof,0,proofSize,
            reinterpret_cast<const jbyte*>(session->resources.buffers[1].mapped));
        if(env->ExceptionCheck()) { session->gate.retire(); return wideFailed; }
        p.directStage(DirectStage::queued);
        return wideOk;
    } catch(const VulkanFailure& fail) {
        session->preview.directField(DirectField::exceptionResult,fail.result);
        session->gate.retire();
        return wideFailed;
    } catch(...) {
        // Do not implicitly destroy or release a driver-held resource here.
        // Return promptly to the worker adapter and let it close asynchronously.
        session->gate.retire();
        return wideFailed;
    }
}

}
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithWideViewportSession_nativeOpen(
    JNIEnv* env,jclass,jobject surface,jbyteArray shader,jbyteArray packet,jlong generation) {
    return wideOpen(env,surface,shader,packet,generation,nullptr,0,0);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithWideViewportSession_nativePresent(
    JNIEnv* env,jclass,jbyteArray packet,jbyteArray proof,jlong generation,jlong serial) {
    return widePresent(env,packet,proof,generation,serial,0);
}

#if defined(VESPER_EIDOLITH_CANONICAL_ATLAS_WSI) && VESPER_EIDOLITH_CANONICAL_ATLAS_WSI
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithWideViewportSession_nativeOpenCanonical(
    JNIEnv* env,jclass,jobject surface,jbyteArray shader,jbyteArray packet,jobject art,
    jlong generation,jlong artEpoch) {
    constexpr size_t bytes=eidolith::atlas_crop::AtlasWords*sizeof(uint32_t);
    if(artEpoch<=0||!art||env->GetDirectBufferCapacity(art)!=static_cast<jlong>(bytes)) return wideReject;
    const auto* bank=static_cast<const uint8_t*>(env->GetDirectBufferAddress(art));
    if(!bank||env->ExceptionCheck()) return wideReject;
    // Read borrows a frozen bank only for this call. Resources own the Vulkan copy.
    return wideOpen(env,surface,shader,packet,generation,bank,bytes,artEpoch);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithWideViewportSession_nativePresentCanonical(
    JNIEnv* env,jclass,jbyteArray packet,jbyteArray proof,jlong generation,jlong serial,jlong artEpoch) {
    if(artEpoch<=0) return wideReject;
    return widePresent(env,packet,proof,generation,serial,artEpoch);
}
#endif

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithWideViewportSession_nativeAcknowledge(
    JNIEnv*,jclass,jlong generation,jlong serial) {
    return wideReusable&&!wideReusable->ownedScene&&wideReusable->gate.consumed(generation,serial) ? wideOk : wideReject;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithWideViewportSession_nativeClose(
    JNIEnv*,jclass,jlong generation) {
    if(!wideReusable||wideReusable->ownedScene||!wideReusable->gate.owns(generation)) return wideReject;
    // UI must revoke visibility first and never join this worker. At most one
    // native owner is retained if acquire/driver retirement never returns.
    wideReusable->gate.retire();
    wideReusable.reset();
    return wideOk;
}

#if defined(VESPER_EIDOLITH_VULKAN_SCENE) && VESPER_EIDOLITH_VULKAN_SCENE
namespace {
jbyteArray sceneWords(JNIEnv* env,jbyteArray scene,jlong surface,jlong world,jlong viewport,jlong frame,jlong art) {
    if(!scene||surface<=0||world<=0||viewport<=0||frame<0||art<=0) return nullptr;
    std::array<uint8_t,eidolith::vulkan_scene::maxWireBytes> bytes{};
    const auto n=env->GetArrayLength(scene);
    if(n<=0||static_cast<size_t>(n)>bytes.size()) return nullptr;
    env->GetByteArrayRegion(scene,0,n,reinterpret_cast<jbyte*>(bytes.data()));
    if(env->ExceptionCheck()) return nullptr;
    eidolith::vulkan_scene::GpuPacket p{};
    if(!eidolith::vulkan_scene::encode(bytes.data(),static_cast<size_t>(n),{
        uint64_t(surface),uint64_t(world),uint64_t(viewport),uint64_t(frame),uint64_t(art)},p)) return nullptr;
    const auto size=static_cast<jsize>(p.count*sizeof(uint32_t));
    auto result=env->NewByteArray(size);
    if(!result) return nullptr;
    env->SetByteArrayRegion(result,0,size,reinterpret_cast<const jbyte*>(p.words.data()));
    return env->ExceptionCheck()?nullptr:result;
}
}
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithVulkanSceneSession_nativeOpen(
    JNIEnv* e,jclass,jobject surface,jbyteArray scene,jobject art,
    jlong g,jlong world,jlong viewport,jlong frame,jlong epoch) {
    directTrace.beginOpen(g);
    constexpr auto bankBytes=eidolith::atlas_crop::AtlasWords*sizeof(uint32_t);
    if(!art||e->GetDirectBufferCapacity(art)!=static_cast<jlong>(bankBytes))return wideReject;
    const auto* bank=static_cast<const uint8_t*>(e->GetDirectBufferAddress(art));
    if(!bank||e->ExceptionCheck())return wideReject;
    auto p=sceneWords(e,scene,g,world,viewport,frame,epoch);
    if(!p)return wideReject;
    constexpr auto& pinned=eidolith::vulkan_scene::spirv;
    static_assert(pinned[0]==0x07230203u);
    auto shader=e->NewByteArray(static_cast<jsize>(sizeof(pinned)));
    if(!shader) {e->DeleteLocalRef(p);return wideFailed;}
    e->SetByteArrayRegion(shader,0,static_cast<jsize>(sizeof(pinned)),reinterpret_cast<const jbyte*>(pinned));
    if(e->ExceptionCheck()) {e->DeleteLocalRef(shader);e->DeleteLocalRef(p);return wideFailed;}
    const auto status=wideOpen(e,surface,shader,p,g,bank,bankBytes,epoch,true);
    e->DeleteLocalRef(shader);
    e->DeleteLocalRef(p);
    if(status==wideOk) {
        wideReusable->sceneWorld=world;
        wideReusable->sceneViewport=viewport;
        wideReusable->sceneOpenTrace=directTrace;
    }
    return status;
}
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithVulkanSceneSession_nativePresent(
    JNIEnv* e,jclass,jbyteArray scene,jbyteArray proof,jlong g,jlong world,jlong viewport,jlong frame,jlong epoch,jlong serial) {
    if(wideReusable&&wideReusable->ownedScene&&wideReusable->gate.owns(g))
        directTrace=wideReusable->sceneOpenTrace;
    directTrace.beginFrame(g,serial);
    if(!wideReusable||!wideReusable->ownedScene||wideReusable->expedition||wideReusable->sceneWorld!=world||
       wideReusable->sceneViewport!=viewport||frame<=wideReusable->sceneFrame)return wideReject;
    auto p=sceneWords(e,scene,g,world,viewport,frame,epoch);
    if(!p)return wideReject;
    const auto status=widePresent(e,p,proof,g,serial,epoch,true);
    if(status==wideOk)wideReusable->sceneFrame=frame;
    e->DeleteLocalRef(p);
    return status;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithVulkanSceneSession_nativeAcknowledge(
    JNIEnv*,jclass,jlong g,jlong serial) {
    return wideReusable&&wideReusable->ownedScene&&wideReusable->gate.consumed(g,serial)?wideOk:wideReject;
}
// Drop only logical serial debt, leaving every Vulkan producer/present fence owned.
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithVulkanSceneSession_nativeDiscardUnobserved(
    JNIEnv*,jclass,jlong g,jlong serial) {
    return wideReusable&&wideReusable->ownedScene&&wideReusable->gate.discardUnobserved(g,serial)?wideOk:wideReject;
}
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithVulkanSceneSession_nativeClose(
    JNIEnv*,jclass,jlong g) {
    if(!wideReusable||!wideReusable->ownedScene||!wideReusable->gate.owns(g))return wideReject;
    auto& session=*wideReusable;
    auto& preview=session.preview;
    session.gate.retire();
    if(!session.retirement.requestClose(static_cast<uint64_t>(g))) return wideReject;
    if(preview.acquirePending) return wideFailed;
    if(session.graphicsPending) {
        if(vkGetFenceStatus(preview.device,preview.rendered)!=VK_SUCCESS) return wideFailed;
        session.graphicsPending=false;
    }
    for(uint32_t index=0;index<preview.imageCount;++index) {
        if(session.retirement.pending(index) &&
           vkGetFenceStatus(preview.device,preview.presentFences[index])==VK_SUCCESS)
            session.retirement.fenceObserved(index);
    }
    if(!session.retirement.canDestroy()) return wideFailed;
    preview.submitted=false; // Both independently observed; no deviceWaitIdle reliance.
    session.retirementProven=true;
    wideReusable.reset();
    return wideOk;
}
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithVulkanSceneSession_nativeTrace(
    JNIEnv* e,jclass,jlong g,jlong serial,jlongArray out) {
    constexpr auto n=static_cast<jsize>(eidolith::direct_trace::fields);
    if(!directTrace.matches(g,serial)||!out||e->GetArrayLength(out)!=n)return wideReject;
    std::array<jlong,n> fields{};
    for(jsize i=0;i<n;++i)fields[i]=static_cast<jlong>(directTrace.value[i]);
    e->SetLongArrayRegion(out,0,n,fields.data());
    return e->ExceptionCheck()?wideFailed:wideOk;
}

#if defined(VESPER_EIDOLITH_VULKAN_EXPEDITION) && VESPER_EIDOLITH_VULKAN_EXPEDITION
namespace {
jbyteArray expeditionRow(JNIEnv* e,jbyteArray scene,jbyteArray companion,
                         jlong g,jlong world,jlong viewport,jlong frame,jlong art,jlong serial=0) {
    using namespace eidolith;
    if(!scene||!companion||g<=0||world<=0||viewport<=0||frame<0||art<=0)return nullptr;
    const jsize size=e->GetArrayLength(scene);
    if(size<=0||static_cast<size_t>(size)>vulkan_scene::maxWireBytes||
       e->GetArrayLength(companion)!=static_cast<jsize>(expedition_wsi::companionBytes))return nullptr;
    std::array<uint8_t,vulkan_scene::maxWireBytes> wire{};
    std::array<uint8_t,expedition_wsi::companionBytes> extra{};
    e->GetByteArrayRegion(scene,0,size,reinterpret_cast<jbyte*>(wire.data()));
    if(e->ExceptionCheck())return nullptr;
    e->GetByteArrayRegion(companion,0,static_cast<jsize>(extra.size()),reinterpret_cast<jbyte*>(extra.data()));
    if(e->ExceptionCheck())return nullptr;
    expedition::Row row{};
    if(!expedition_wsi::freeze(wire.data(),static_cast<size_t>(size),{
          uint64_t(g),uint64_t(world),uint64_t(viewport),uint64_t(frame),uint64_t(art)},extra.data(),extra.size(),row))return nullptr;
    if(serial!=0&&!expedition_stamp::tag(row.data(),row.size(),g,serial))return nullptr;
    constexpr jsize rows=static_cast<jsize>(sizeof(row));
    auto output=e->NewByteArray(rows);
    if(!output)return nullptr;
    e->SetByteArrayRegion(output,0,rows,reinterpret_cast<const jbyte*>(row.data()));
    return e->ExceptionCheck()?nullptr:output;
}
}
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithVulkanSceneSession_nativeOpenExpedition(
    JNIEnv* e,jclass,jobject surface,jbyteArray scene,jbyteArray companion,jobject atlas,
    jlong g,jlong world,jlong viewport,jlong frame,jlong epoch) {
    using namespace eidolith;
    directTrace.beginOpen(g);
    if(!atlas||e->GetDirectBufferCapacity(atlas)!=static_cast<jlong>(expedition_wsi::atlasBytes))return wideReject;
    const auto* bank=static_cast<const uint8_t*>(e->GetDirectBufferAddress(atlas));
    if(e->ExceptionCheck()||!expedition_wsi::validAtlas(bank,expedition_wsi::atlasBytes))return wideReject;
    auto row=expeditionRow(e,scene,companion,g,world,viewport,frame,epoch);
    if(!row)return wideReject;
    constexpr auto& pinned=expedition_wsi::spirv;
    static_assert(pinned[0]==0x07230203u);
    auto shader=e->NewByteArray(static_cast<jsize>(sizeof(pinned)));
    if(!shader){e->DeleteLocalRef(row);return wideFailed;}
    e->SetByteArrayRegion(shader,0,static_cast<jsize>(sizeof(pinned)),reinterpret_cast<const jbyte*>(pinned));
    if(e->ExceptionCheck()){e->DeleteLocalRef(shader);e->DeleteLocalRef(row);return wideFailed;}
    const auto status=wideOpen(e,surface,shader,row,g,bank,expedition_wsi::atlasBytes,epoch,true,true);
    e->DeleteLocalRef(shader);e->DeleteLocalRef(row);
    if(status==wideOk) {
        wideReusable->sceneWorld=world;wideReusable->sceneViewport=viewport;wideReusable->sceneOpenTrace=directTrace;
    }
    return status;
}
extern "C" JNIEXPORT jint JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithVulkanSceneSession_nativePresentExpedition(
    JNIEnv* e,jclass,jbyteArray scene,jbyteArray companion,jbyteArray proof,
    jlong g,jlong world,jlong viewport,jlong frame,jlong epoch,jlong serial) {
    if(wideReusable&&wideReusable->expedition&&wideReusable->gate.owns(g))
        directTrace=wideReusable->sceneOpenTrace;
    directTrace.beginFrame(g,serial);
    if(!wideReusable||!wideReusable->expedition||wideReusable->sceneWorld!=world||
       wideReusable->sceneViewport!=viewport||frame<=wideReusable->sceneFrame||serial<=0)return wideReject;
    auto row=expeditionRow(e,scene,companion,g,world,viewport,frame,epoch,serial);
    if(!row)return wideReject;
    const auto status=widePresent(e,row,proof,g,serial,epoch,true,true);
    if(status==wideOk)wideReusable->sceneFrame=frame;
    e->DeleteLocalRef(row);
    return status;
}
#endif
#endif
