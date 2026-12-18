// SPDX-License-Identifier: Apache-2.0
#include "eidolith_chunk_copy_vk.hpp"

#include <algorithm>
#include <array>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <stdexcept>
#include <vector>

using namespace eidolith::chunk_copy;
using Ids = std::array<std::int32_t, slotCount>;
using Bytes = std::vector<std::uint8_t>;
constexpr VkImageUsageFlags use = VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
constexpr VkDeviceSize chunkBytes = static_cast<VkDeviceSize>(chunkSide) * chunkSide * 4;
constexpr VkImageSubresourceRange colorRange{VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
constexpr VkImageSubresourceLayers colorLayers{VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};

void require(bool passed, const char* reason) {
    if (!passed) throw std::runtime_error(reason);
}
void vk(VkResult result,const char* reason) {
    if (result == VK_SUCCESS) return;
    std::fprintf(stderr, "%s: VkResult %d\n", reason, result);
    throw std::runtime_error(reason);
}

struct CpuBuffer {
    VkBuffer buffer{};
    VkDeviceMemory memory{};
    std::uint8_t* bytes{};
};
struct Image {
    RgbaImage rgba{};
    VkDeviceMemory memory{};
};
struct Test {
    VkInstance instance{};
    VkPhysicalDevice physical{};
    VkDevice device{};
    VkQueue queue{};
    VkCommandPool pool{};
    VkCommandBuffer cmd{};
    VkFence fence{};
    CpuBuffer staging{}, readback{};
    Image atlas{}, chunk{};
    bool initializedChunk{};
    unsigned submissions{}, uploads{};

    void destroy(CpuBuffer& b) noexcept {
        if (b.bytes) vkUnmapMemory(device, b.memory);
        if (b.buffer) vkDestroyBuffer(device, b.buffer, nullptr);
        if (b.memory) vkFreeMemory(device, b.memory, nullptr);
        b = {};
    }
    void destroy(Image& img) noexcept {
        if (img.rgba.image) vkDestroyImage(device, img.rgba.image, nullptr);
        if (img.memory) vkFreeMemory(device, img.memory, nullptr);
        img = {};
    }
    ~Test() {
        // Every submitted batch must have completed, otherwise submit() exits
        // without touching in-flight objects. No queue/device idle wait.
        if (device) {
            destroy(staging); destroy(readback); destroy(atlas); destroy(chunk);
            if (fence) vkDestroyFence(device,fence,nullptr);
            if (pool) vkDestroyCommandPool(device,pool,nullptr);
            vkDestroyDevice(device,nullptr);
        }
        if (instance) vkDestroyInstance(instance,nullptr);
    }

    std::uint32_t support(std::uint32_t available,VkMemoryPropertyFlags flags) const {
        VkPhysicalDeviceMemoryProperties p{};
        vkGetPhysicalDeviceMemoryProperties(physical,&p);
        for(std::uint32_t i=0;i<p.memoryTypeCount && i<32;++i)
            if((available&(std::uint32_t{1}<<i)) && (p.memoryTypes[i].propertyFlags&flags)==flags) return i;
        throw std::runtime_error("Required software Vulkan memory type unavailable");
    }
    void make(CpuBuffer& b,VkDeviceSize size,VkBufferUsageFlagBits usage) {
        VkBufferCreateInfo i{}; i.sType=VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
        i.size=size; i.usage=usage; i.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        vk(vkCreateBuffer(device,&i,nullptr,&b.buffer),"create host buffer");
        VkMemoryRequirements req{}; vkGetBufferMemoryRequirements(device,b.buffer,&req);
        VkMemoryAllocateInfo a{}; a.sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        a.allocationSize=req.size;
        a.memoryTypeIndex=support(req.memoryTypeBits,VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT|VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        vk(vkAllocateMemory(device,&a,nullptr,&b.memory),"allocate coherent host buffer");
        vk(vkBindBufferMemory(device,b.buffer,b.memory,0),"bind host buffer");
        void* bytes{}; vk(vkMapMemory(device,b.memory,0,size,0,&bytes),"map host buffer");
        b.bytes=static_cast<std::uint8_t*>(bytes);
        std::fill_n(b.bytes,static_cast<std::size_t>(size),std::uint8_t{0x5a});
    }
    void make(Image& out,std::uint32_t width,std::uint32_t height) {
        VkImageCreateInfo i{}; i.sType=VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
        i.imageType=VK_IMAGE_TYPE_2D; i.format=VK_FORMAT_R8G8B8A8_UNORM;
        i.extent={width,height,1}; i.mipLevels=1; i.arrayLayers=1; i.samples=VK_SAMPLE_COUNT_1_BIT;
        i.tiling=VK_IMAGE_TILING_OPTIMAL; i.usage=use; i.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        i.initialLayout=VK_IMAGE_LAYOUT_UNDEFINED;
        out.rgba={VK_NULL_HANDLE,{width,height},i.format,i.samples,i.usage};
        vk(vkCreateImage(device,&i,nullptr,&out.rgba.image),"create ordinary RGBA8 image");
        VkMemoryRequirements req{}; vkGetImageMemoryRequirements(device,out.rgba.image,&req);
        VkMemoryAllocateInfo a{}; a.sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        a.allocationSize=req.size; a.memoryTypeIndex=support(req.memoryTypeBits,VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        vk(vkAllocateMemory(device,&a,nullptr,&out.memory),"allocate local RGBA8 image");
        vk(vkBindImageMemory(device,out.rgba.image,out.memory,0),"bind local RGBA8 image");
    }
    void init() {
        VkApplicationInfo app{}; app.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO;
        app.pApplicationName="EIDOLITH copy (Linux software Vulkan witness only)";
        app.apiVersion=VK_API_VERSION_1_1;
        VkInstanceCreateInfo init{}; init.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
        init.pApplicationInfo=&app;
        vk(vkCreateInstance(&init,nullptr,&instance),"create Vulkan 1.1 instance");
        std::uint32_t count=0;
        vk(vkEnumeratePhysicalDevices(instance,&count,nullptr),"enumerate CPU software Vulkan devices");
        require(count>0 && count<=16,"unexpected number of Vulkan devices");
        std::array<VkPhysicalDevice,16> devices{};
        vk(vkEnumeratePhysicalDevices(instance,&count,devices.data()),"read CPU software Vulkan devices");
        std::uint32_t family=UINT32_MAX;
        for(std::uint32_t i=0;i<count && !physical;++i) {
            VkPhysicalDeviceProperties p{}; vkGetPhysicalDeviceProperties(devices[i],&p);
            if(p.deviceType!=VK_PHYSICAL_DEVICE_TYPE_CPU || p.apiVersion<VK_API_VERSION_1_1 ||
               !std::strstr(p.deviceName,"llvmpipe")) continue;
            VkFormatProperties formats{}; vkGetPhysicalDeviceFormatProperties(devices[i],VK_FORMAT_R8G8B8A8_UNORM,&formats);
            const auto useful=VK_FORMAT_FEATURE_TRANSFER_SRC_BIT|VK_FORMAT_FEATURE_TRANSFER_DST_BIT;
            if((formats.optimalTilingFeatures&useful)!=static_cast<VkFormatFeatureFlags>(useful)) continue;
            std::uint32_t jn=0; vkGetPhysicalDeviceQueueFamilyProperties(devices[i],&jn,nullptr);
            std::array<VkQueueFamilyProperties,64> queues{};
            require(jn>0 && jn<=queues.size(),"unbounded or absent queue families");
            vkGetPhysicalDeviceQueueFamilyProperties(devices[i],&jn,queues.data());
            for(std::uint32_t j=0;j<jn;++j) {
                const auto g=queues[j].minImageTransferGranularity;
                if(queues[j].queueCount && (queues[j].queueFlags&VK_QUEUE_GRAPHICS_BIT) && g.width && g.height &&
                   g.depth==1 && tile%g.width==0 && tile%g.height==0) {
                    family=j; physical=devices[i]; std::printf("linux_software_device=%s\n",p.deviceName); break;
                }
            }
        }
        require(physical && family!=UINT32_MAX,"Lavapipe CPU software device with RGBA8 transfer not available");
        const float priority=1.f;
        VkDeviceQueueCreateInfo q{}; q.sType=VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
        q.queueFamilyIndex=family; q.queueCount=1; q.pQueuePriorities=&priority;
        VkDeviceCreateInfo dc{}; dc.sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
        dc.queueCreateInfoCount=1; dc.pQueueCreateInfos=&q;
        vk(vkCreateDevice(physical,&dc,nullptr,&device),"create software Vulkan device");
        vkGetDeviceQueue(device,family,0,&queue);
        require(queue,"missing graphics/transfer queue");
        VkCommandPoolCreateInfo pc{}; pc.sType=VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        pc.queueFamilyIndex=family;
        vk(vkCreateCommandPool(device,&pc,nullptr,&pool),"create reusable command pool");
        VkCommandBufferAllocateInfo ci{}; ci.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        ci.commandPool=pool; ci.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY; ci.commandBufferCount=1;
        vk(vkAllocateCommandBuffers(device,&ci,&cmd),"allocate command buffer");
        VkFenceCreateInfo fc{}; fc.sType=VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        vk(vkCreateFence(device,&fc,nullptr,&fence),"create completion fence");
        make(staging,atlasBytes,VK_BUFFER_USAGE_TRANSFER_SRC_BIT);
        make(readback,chunkBytes,VK_BUFFER_USAGE_TRANSFER_DST_BIT);
        make(atlas,atlasWidth,atlasHeight); make(chunk,chunkSide,chunkSide);
    }

    void transition(VkImageLayout prior,VkImageLayout next,VkAccessFlags src,VkAccessFlags dst,
                    VkPipelineStageFlagBits sourceStage) const {
        VkImageMemoryBarrier b{}; b.sType=VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
        b.srcAccessMask=src; b.dstAccessMask=dst; b.oldLayout=prior; b.newLayout=next;
        b.srcQueueFamilyIndex=b.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
        b.image=chunk.rgba.image; b.subresourceRange=colorRange;
        vkCmdPipelineBarrier(cmd,sourceStage,VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,nullptr,0,nullptr,1,&b);
    }
    void batch(const Ids& ids,bool cold,bool expectRecord) {
        vk(vkResetCommandPool(device,pool,0),"reset completed command pool");
        vk(vkResetFences(device,1,&fence),"reset completed fence");
        VkCommandBufferBeginInfo begin{}; begin.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
        begin.flags=VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        vk(vkBeginCommandBuffer(cmd,&begin),"begin copy batch");
        if(cold) {
            require(uploads==0 && staging.buffer,"cold atlas texture can be uploaded exactly once");
            require(recordAtlasUpload(cmd,staging.buffer,atlasBytes,atlas.rgba),"cold atlas upload rejected");
            ++uploads;
        } else require(uploads==1 && !staging.buffer,"warm batch cannot access or reupload staging");
        transition(initializedChunk ? VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL : VK_IMAGE_LAYOUT_UNDEFINED,
                   VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,initializedChunk ? VK_ACCESS_TRANSFER_READ_BIT : 0,
                   VK_ACCESS_TRANSFER_WRITE_BIT,
                   initializedChunk ? VK_PIPELINE_STAGE_TRANSFER_BIT : VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT);
        const auto emitted=record(cmd,atlas.rgba,chunk.rgba,ids.data(),ids.size());
        require(emitted==expectRecord,"chunk production admission mismatch");
        transition(VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                   VK_ACCESS_TRANSFER_WRITE_BIT,VK_ACCESS_TRANSFER_READ_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT);
        VkBufferImageCopy copy{}; copy.imageSubresource=colorLayers; copy.imageExtent={chunkSide,chunkSide,1};
        vkCmdCopyImageToBuffer(cmd,chunk.rgba.image,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,readback.buffer,1,&copy);
        VkBufferMemoryBarrier host{}; host.sType=VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER;
        host.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT; host.dstAccessMask=VK_ACCESS_HOST_READ_BIT;
        host.srcQueueFamilyIndex=host.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
        host.buffer=readback.buffer; host.size=chunkBytes;
        vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_HOST_BIT,0,0,nullptr,1,&host,0,nullptr);
        vk(vkEndCommandBuffer(cmd),"end copy batch");
        VkSubmitInfo submit{}; submit.sType=VK_STRUCTURE_TYPE_SUBMIT_INFO;
        submit.commandBufferCount=1; submit.pCommandBuffers=&cmd;
        vk(vkQueueSubmit(queue,1,&submit,fence),"submit single fenced copy batch");
        if(vkWaitForFences(device,1,&fence,VK_TRUE,5'000'000'000ULL)!=VK_SUCCESS) {
            std::fprintf(stderr,"Software Vulkan transfer fence failed; no destruction of in-flight objects\n");
            std::_Exit(EXIT_FAILURE);
        }
        ++submissions;
        initializedChunk=true;
        if(cold) destroy(staging);
    }
};

Bytes canonicalAtlas() {
    Bytes data(static_cast<std::size_t>(atlasBytes));
    for(int y=0;y<atlasHeight;++y) for(int x=0;x<atlasWidth;++x) {
        const int id=(y/tile)*atlasCols+x/tile, a=(id*37+x*11+y*7)&255;
        const auto at=(y*atlasWidth+x)*4;
        data[at]=static_cast<std::uint8_t>(((id*17+x)&255)*a/255);
        data[at+1]=static_cast<std::uint8_t>(((id*97+y)&255)*a/255);
        data[at+2]=static_cast<std::uint8_t>(((x*y+id*33)&255)*a/255);
        data[at+3]=static_cast<std::uint8_t>(a);
    }
    return data;
}
void verifyPixels(const std::uint8_t* image,const Bytes& atlas,const Ids& ids,const char* phase) {
    unsigned opaque=0, transparent=0, premult=0;
    for(int y=0;y<chunkSide;++y) for(int x=0;x<chunkSide;++x) {
        const int id=ids[(y/24)*8+x/24];
        const auto dst=(y*192+x)*4;
        const auto source=static_cast<std::size_t>(((id/16*24+y%24)*384+(id%16*24+x%24))*4);
        for(unsigned c=0;c<4;++c) {
            const auto expected=id<0 ? 0 : atlas.at(source+c);
            if(image[dst+c]!=expected) {
                std::fprintf(stderr,"%s mismatch at (%d,%d) channel=%u descriptor=%d, found=%u wanted=%d\n",
                             phase,x,y,c,id,image[dst+c],expected);
                throw std::runtime_error("real-driver RGBA byte mismatch");
            }
        }
        if(id<0) ++transparent;
        else {
            ++opaque;
            if(image[dst+3]>0 && image[dst+3]<255) ++premult;
        }
    }
    if(opaque!=0) require(premult>0 && transparent>0,"positive fixture missed translucent or AIR pixels");
    std::printf("%s exact=%u bytes; copied_cells_pixels=%u; AIR_pixels=%u\n",phase,192u*192u*4u,opaque,transparent);
}

int main() {
    try {
        Test t; t.init();
        const auto atlas=canonicalAtlas();
        std::memcpy(t.staging.bytes,atlas.data(),atlas.size());
        Ids cold{},warm{},air{};
        for(std::size_t i=0;i<slotCount;++i) {
            cold[i]=i%5==0 ? -1 : (i%7==0 ? 239 : static_cast<int>(i*59)%240);
            warm[i]=i%3==0 ? -1 : (i%7==0 ? 0 : static_cast<int>(i*179+31)%240);
        }
        t.batch(cold,true,true); verifyPixels(t.readback.bytes,atlas,cold,"cold_one_submit");
        t.batch(warm,false,true); verifyPixels(t.readback.bytes,atlas,warm,"warm_reused_atlas");
        Ids bad=warm; bad.back()=240;
        t.batch(bad,false,false); verifyPixels(t.readback.bytes,atlas,warm,"invalid_upper_keeps_pixels");
        bad.back()=-2;
        t.batch(bad,false,false); verifyPixels(t.readback.bytes,atlas,warm,"invalid_negative_keeps_pixels");
        air.fill(-1);
        t.batch(air,false,true); verifyPixels(t.readback.bytes,atlas,air,"empty_clears_prior_pixels");
        require(t.uploads==1 && t.submissions==5,"unexpected submissions or atlas uploads");
        std::puts("EIDOLITH_LAVAPIPE_TRANSFER_PASS: 737280 bytes; one cold upload, warm reuse, invalid neutral, transparent AIR; non-AHB");
        return EXIT_SUCCESS;
    } catch(const std::exception& e) {
        std::fprintf(stderr,"EIDOLITH_LAVAPIPE_TRANSFER_FAIL: %s\n",e.what());
        return EXIT_FAILURE;
    }
}
