// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_expedition_wsi.hpp"
#include "../app/src/main/cpp/aurora_pixels.h"
#include "../app/src/main/cpp/eidolith_normalized_wsi.hpp"
#include <vulkan/vulkan.h>
#include <array>
#include <cassert>
#include <cstdio>
#include <cstdlib>
#include <dlfcn.h>
#include <cstring>
#include <vector>
using namespace eidolith;
using namespace eidolith::aurora;
struct Reference { const uint* data; uint word(int i) {return data[i];}
#include "../shaders/expedition.glsl"
};
namespace {
constexpr uint32_t W=64,H=48,BG=0xff20160du;
constexpr uint32_t rgba(unsigned r,unsigned g,unsigned b,unsigned a=255){return r|(g<<8)|(b<<16)|(a<<24);}
constexpr uint32_t DARK=rgba(36,23,59),BLUE=rgba(74,143,179),GOLD=rgba(247,176,87);
void check(VkResult r) {if(r!=VK_SUCCESS) {std::fprintf(stderr,"Vulkan status: %d\n",int(r));std::abort();}}
struct Buffer {VkBuffer b{};VkDeviceMemory m{};void* bytes{};};
struct Image {VkImage i{};VkDeviceMemory m{};};
}
int main(int argc,char** argv) {
    assert(argc==2||argc==3);
    FILE* f=std::fopen(argv[1],"rb");assert(f);
    assert(!std::fseek(f,0,SEEK_END));const auto len=std::ftell(f);assert(len>20&&len%4==0);
    assert(!std::fseek(f,0,SEEK_SET));std::vector<uint32_t> shader(size_t(len)/4);
    assert(std::fread(shader.data(),4,shader.size(),f)==shader.size());std::fclose(f);
    VkApplicationInfo ai{VK_STRUCTURE_TYPE_APPLICATION_INFO};ai.apiVersion=VK_API_VERSION_1_1;
    VkInstanceCreateInfo ic{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};ic.pApplicationInfo=&ai;
    void* library=nullptr;
    const char* ext=VK_LUNARG_DIRECT_DRIVER_LOADING_EXTENSION_NAME;
    VkDirectDriverLoadingInfoLUNARG driver{VK_STRUCTURE_TYPE_DIRECT_DRIVER_LOADING_INFO_LUNARG};
    VkDirectDriverLoadingListLUNARG list{VK_STRUCTURE_TYPE_DIRECT_DRIVER_LOADING_LIST_LUNARG};
    if(argc==3) {
        library=dlopen(argv[2],RTLD_NOW|RTLD_LOCAL);
        if(!library){std::fprintf(stderr,"llvmpipe dlopen: %s\n",dlerror());std::abort();}
        driver.pfnGetInstanceProcAddr=reinterpret_cast<PFN_vkGetInstanceProcAddrLUNARG>(
            dlsym(library,"vk_icdGetInstanceProcAddr"));
        assert(driver.pfnGetInstanceProcAddr);
        list.mode=VK_DIRECT_DRIVER_LOADING_MODE_EXCLUSIVE_LUNARG;list.driverCount=1;list.pDrivers=&driver;
        ic.pNext=&list;ic.enabledExtensionCount=1;ic.ppEnabledExtensionNames=&ext;
    }
    VkInstance instance{};check(vkCreateInstance(&ic,nullptr,&instance));
    uint32_t count=0;check(vkEnumeratePhysicalDevices(instance,&count,nullptr));assert(count);
    std::vector<VkPhysicalDevice> devices(count);check(vkEnumeratePhysicalDevices(instance,&count,devices.data()));
    VkPhysicalDevice physical{};VkPhysicalDeviceProperties properties{};
    for(const auto d:devices) {
        vkGetPhysicalDeviceProperties(d,&properties);
        if(properties.deviceType==VK_PHYSICAL_DEVICE_TYPE_CPU&&std::strstr(properties.deviceName,"llvmpipe")){physical=d;break;}
    }
    assert(physical);std::printf("Software Vulkan device: %s\n",properties.deviceName);
    uint32_t families=0;vkGetPhysicalDeviceQueueFamilyProperties(physical,&families,nullptr);
    std::vector<VkQueueFamilyProperties> family(families);vkGetPhysicalDeviceQueueFamilyProperties(physical,&families,family.data());
    uint32_t index=0;while(index<families&&!(family[index].queueFlags&VK_QUEUE_COMPUTE_BIT))++index;assert(index<families);
    const float priority=1.f;VkDeviceQueueCreateInfo qc{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    qc.queueFamilyIndex=index;qc.queueCount=1;qc.pQueuePriorities=&priority;
    VkDeviceCreateInfo dc{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};dc.queueCreateInfoCount=1;dc.pQueueCreateInfos=&qc;
    VkDevice device{};check(vkCreateDevice(physical,&dc,nullptr,&device));
    VkQueue queue{};vkGetDeviceQueue(device,index,0,&queue);
    VkPhysicalDeviceMemoryProperties mp{};vkGetPhysicalDeviceMemoryProperties(physical,&mp);
    const auto buffer=[&](size_t size,VkBufferUsageFlags usage=VK_BUFFER_USAGE_STORAGE_BUFFER_BIT) {
        Buffer b{};VkBufferCreateInfo bc{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        bc.size=size;bc.usage=usage;bc.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        check(vkCreateBuffer(device,&bc,nullptr,&b.b));VkMemoryRequirements req{};vkGetBufferMemoryRequirements(device,b.b,&req);
        uint32_t m=0;const auto flags=VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT|VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
        while(m<mp.memoryTypeCount&&(!(req.memoryTypeBits&(1u<<m))||(mp.memoryTypes[m].propertyFlags&flags)!=flags))++m;
        assert(m<mp.memoryTypeCount);VkMemoryAllocateInfo a{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        a.allocationSize=req.size;a.memoryTypeIndex=m;check(vkAllocateMemory(device,&a,nullptr,&b.m));
        check(vkBindBufferMemory(device,b.b,b.m,0));check(vkMapMemory(device,b.m,0,size,0,&b.bytes));return b;
    };
    const auto in=buffer(sizeof(expedition::Row)),out=buffer(W*H*4,
        VK_BUFFER_USAGE_STORAGE_BUFFER_BIT|VK_BUFFER_USAGE_TRANSFER_SRC_BIT),bank=buffer(expedition_wsi::atlasBytes);
    const auto rOut=buffer(W*H*4,VK_BUFFER_USAGE_TRANSFER_DST_BIT),bOut=buffer(W*H*4,VK_BUFFER_USAGE_TRANSFER_DST_BIT);
    const auto makeImage=[&](VkFormat format) {
        Image target{};VkImageCreateInfo ci{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        ci.imageType=VK_IMAGE_TYPE_2D;ci.format=format;ci.extent={W,H,1};ci.mipLevels=1;ci.arrayLayers=1;
        ci.samples=VK_SAMPLE_COUNT_1_BIT;ci.tiling=VK_IMAGE_TILING_OPTIMAL;ci.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        ci.usage=VK_IMAGE_USAGE_TRANSFER_DST_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
        check(vkCreateImage(device,&ci,nullptr,&target.i));
        VkMemoryRequirements req{};vkGetImageMemoryRequirements(device,target.i,&req);
        uint32_t i=0;while(i<mp.memoryTypeCount&&!(req.memoryTypeBits&(1u<<i)))++i;
        assert(i<mp.memoryTypeCount);VkMemoryAllocateInfo a{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        a.allocationSize=req.size;a.memoryTypeIndex=i;check(vkAllocateMemory(device,&a,nullptr,&target.m));
        check(vkBindImageMemory(device,target.i,target.m,0));return target;
    };
    const auto targetR=makeImage(VK_FORMAT_R8G8B8A8_UNORM),targetB=makeImage(VK_FORMAT_B8G8R8A8_UNORM);
    const auto intermediate=makeImage(VK_FORMAT_R8G8B8A8_UNORM);
    auto* pixels=static_cast<uint32_t*>(bank.bytes);
    std::memset(bank.bytes,0,expedition_wsi::atlasBytes);
    const auto stone=[](unsigned x,unsigned y){return rgba(20+x,30+y,90);};
    for(unsigned y=0;y<24;++y)for(unsigned x=0;x<24;++x) {
        pixels[(6*28+2+y)*448+2+x]=stone(x,y); // atlas descriptor 96
        pixels[(9*28+2+y)*448+2+x]=rgba(140,42,210,128); // straight-alpha revealed material
    }
    auto* art=static_cast<uint8_t*>(bank.bytes);
    assert(expedition_wsi::validAtlas(art,expedition_wsi::atlasBytes));
    art[expedition_wsi::atlasBytes-1]=1;
    assert(!expedition_wsi::validAtlas(art,expedition_wsi::atlasBytes));art[expedition_wsi::atlasBytes-1]=0;
    VkDescriptorSetLayoutBinding binds[3]{};
    for(uint32_t i=0;i<3;++i)binds[i]={i,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr};
    VkDescriptorSetLayoutCreateInfo lc{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};lc.bindingCount=3;lc.pBindings=binds;
    VkDescriptorSetLayout dsl{};check(vkCreateDescriptorSetLayout(device,&lc,nullptr,&dsl));
    VkPipelineLayoutCreateInfo pc{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};pc.setLayoutCount=1;pc.pSetLayouts=&dsl;
    VkPipelineLayout pl{};check(vkCreatePipelineLayout(device,&pc,nullptr,&pl));
    VkShaderModuleCreateInfo mi{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};mi.codeSize=shader.size()*4;mi.pCode=shader.data();
    VkShaderModule module{};check(vkCreateShaderModule(device,&mi,nullptr,&module));
    VkComputePipelineCreateInfo cp{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
    cp.layout=pl;cp.basePipelineIndex=-1;cp.stage.sType=VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    cp.stage.module=module;cp.stage.stage=VK_SHADER_STAGE_COMPUTE_BIT;cp.stage.pName="main";
    VkPipeline pipe{};check(vkCreateComputePipelines(device,VK_NULL_HANDLE,1,&cp,nullptr,&pipe));
    VkDescriptorPoolSize ps{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,3};VkDescriptorPoolCreateInfo pi{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
    pi.maxSets=1;pi.poolSizeCount=1;pi.pPoolSizes=&ps;VkDescriptorPool pool{};check(vkCreateDescriptorPool(device,&pi,nullptr,&pool));
    VkDescriptorSetAllocateInfo da{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
    da.descriptorPool=pool;da.descriptorSetCount=1;da.pSetLayouts=&dsl;VkDescriptorSet ds{};check(vkAllocateDescriptorSets(device,&da,&ds));
    VkCommandPoolCreateInfo ci{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};ci.queueFamilyIndex=index;
    ci.flags=VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;VkCommandPool commands{};check(vkCreateCommandPool(device,&ci,nullptr,&commands));
    VkCommandBufferAllocateInfo ca{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};ca.commandPool=commands;
    ca.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY;ca.commandBufferCount=1;VkCommandBuffer cmd{};check(vkAllocateCommandBuffers(device,&ca,&cmd));
    VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};VkFence fence{};check(vkCreateFence(device,&fi,nullptr,&fence));
    std::array<uint8_t,68+12+272+28+12> b{};
    const auto word=[&](size_t i,uint32_t v){for(unsigned j=0;j<4;++j)b[4*i+j]=uint8_t(v>>(8*j));};
    word(0,0x31535745);word(1,1);for(unsigned j=0;j<5;++j)word(2+j*2,j+1);
    word(12,W);word(13,H);word(14,284);word(15,28);word(16,12);
    word(17,W);word(18,H);word(19,1);word(22,64);word(23,64);
    for(unsigned j=24;j<88;++j)word(j,0xffffffff);
    word(24,96);word(25,144);word(26,96);
    word(88,uint32_t(-3));word(89,20);word(90,8);word(91,12);word(92,1);word(93,2);word(94,1);
    word(95,40);word(96,30);word(97,1);
    std::array<uint8_t,expedition_wsi::companionBytes> companion{};
    const auto patch=[&](size_t i,uint32_t v){for(unsigned j=0;j<4;++j)companion[4*i+j]=uint8_t(v>>(8*j));};
    patch(14,0x31505845);patch(15,8);patch(23,50);patch(24,3);
    for(unsigned i=0;i<expedition::cells;++i)patch(28+i,3u<<8u);
    std::vector<uint> referenceData(512u*expedition::rows);
    std::memcpy(referenceData.data()+512,bank.bytes,expedition_wsi::atlasBytes);
    Reference reference{referenceData.data()};
    std::array<uint32_t,W*H> previous{};
    for(unsigned frame=0;frame<2;++frame) {
        word(8,4+frame); if(frame)word(24,0xffffffff);
        std::memcpy(companion.data(),b.data(),56);
        const ews::Revision rev{1,2,3,4+frame,5};
        expedition::Row row{};
        assert(!expedition_wsi::freeze(b.data(),b.size(),{1,2,3,3+frame,5},companion.data(),companion.size(),row));
        companion[32]^=1;
        assert(!expedition_wsi::freeze(b.data(),b.size(),rev,companion.data(),companion.size(),row));
        companion[32]^=1;companion[112]=1;
        assert(!expedition_wsi::freeze(b.data(),b.size(),rev,companion.data(),companion.size(),row));
        companion[112]=0;
        assert(expedition_wsi::freeze(b.data(),b.size(),rev,companion.data(),companion.size(),row));
        assert((row[32]&255u)==(frame?0u:3u));
        std::memcpy(in.bytes,row.data(),sizeof(row));std::memset(out.bytes,0xcd,W*H*4);
        std::copy(row.begin(),row.end(),referenceData.begin());
        const auto golden=[&](unsigned xx,unsigned yy){return reference.expedition(static_cast<int>(xx),static_cast<int>(yy));};
        VkDescriptorBufferInfo info[3]{{in.b,0,sizeof(row)},{out.b,0,W*H*4},{bank.b,0,expedition_wsi::atlasBytes}};
        VkWriteDescriptorSet dw[3]{};
        for(uint32_t j=0;j<3;++j){dw[j].sType=VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;dw[j].dstSet=ds;
            dw[j].dstBinding=j;dw[j].descriptorCount=1;dw[j].descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;dw[j].pBufferInfo=&info[j];}
        vkUpdateDescriptorSets(device,3,dw,0,nullptr);
        VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};check(vkBeginCommandBuffer(cmd,&bi));
        vkCmdBindPipeline(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,pipe);vkCmdBindDescriptorSets(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,pl,0,1,&ds,0,nullptr);
        vkCmdDispatch(cmd,W/8,H/8,1);
        VkBufferMemoryBarrier host{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};host.buffer=out.b;host.size=W*H*4;
        host.srcAccessMask=VK_ACCESS_SHADER_WRITE_BIT;host.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT|VK_ACCESS_HOST_READ_BIT;
        host.srcQueueFamilyIndex=host.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
        vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT|VK_PIPELINE_STAGE_HOST_BIT,
                             0,0,nullptr,1,&host,0,nullptr);
        std::array<VkBufferMemoryBarrier,2> readable{};
        for(unsigned k=0;k<2;++k) {
            VkImageMemoryBarrier img{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
            img.image=k?targetB.i:targetR.i;img.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
            img.srcQueueFamilyIndex=img.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
            img.oldLayout=VK_IMAGE_LAYOUT_UNDEFINED;img.newLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
            img.dstAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;
            vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,
                                 0,0,nullptr,0,nullptr,1,&img);
            normalized_wsi::record(cmd,out.b,k?intermediate.i:VK_NULL_HANDLE,img.image,{W,H});
            img.oldLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;img.newLayout=VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
            img.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;img.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT;
            vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,
                                 0,0,nullptr,0,nullptr,1,&img);
            VkBufferImageCopy copy{};
            copy.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1};copy.imageExtent={W,H,1};
            const auto dst=k?bOut.b:rOut.b;
            vkCmdCopyImageToBuffer(cmd,img.image,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,dst,1,&copy);
            readable[k]=host;readable[k].buffer=dst;
            readable[k].srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;readable[k].dstAccessMask=VK_ACCESS_HOST_READ_BIT;
        }
        vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_HOST_BIT,
                             0,0,nullptr,2,readable.data(),0,nullptr);
        check(vkEndCommandBuffer(cmd));VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
        submit.commandBufferCount=1;submit.pCommandBuffers=&cmd;check(vkQueueSubmit(queue,1,&submit,fence));
        check(vkWaitForFences(device,1,&fence,VK_TRUE,2'000'000'000));
        const auto* pxa=static_cast<const uint32_t*>(out.bytes);
        for(unsigned y=0;y<H;++y)for(unsigned x=0;x<W;++x)if(pxa[y*W+x]!=golden(x,y)){
            std::fprintf(stderr,"frame %u (%u,%u) actual %08x expected %08x\n",frame,x,y,pxa[y*W+x],golden(x,y));std::abort();
        }
        const auto* ra=static_cast<const uint32_t*>(rOut.bytes);
        const auto* ba=static_cast<const uint32_t*>(bOut.bytes);
        for(unsigned y=0;y<H;++y)for(unsigned x=0;x<W;++x) {
            const auto px=golden(x,y);const auto swapped=(px&0xff00ff00u)|((px&255u)<<16)|((px>>16)&255u);
            if(ra[y*W+x]!=px||ba[y*W+x]!=swapped) {
                std::fprintf(stderr,"image pixel mismatch frame %u x%u y%u RGBA=%08x BGRA=%08x\n",frame,x,y,ra[y*W+x],ba[y*W+x]);
                std::abort();
            }
        }
        if(frame==0)std::copy(pxa,pxa+W*H,previous.begin());
        else {
            assert(pxa[1*W+1]!=previous[1*W+1]); // mine changed target
            assert(pxa[1*W+18]==previous[1*W+18]); // untouched nearby stone unchanged
        }
        check(vkResetFences(device,1,&fence));check(vkResetCommandBuffer(cmd,0));
    }
    vkDestroyFence(device,fence,nullptr);vkDestroyCommandPool(device,commands,nullptr);
    vkDestroyDescriptorPool(device,pool,nullptr);vkDestroyPipeline(device,pipe,nullptr);
    vkDestroyShaderModule(device,module,nullptr);vkDestroyPipelineLayout(device,pl,nullptr);vkDestroyDescriptorSetLayout(device,dsl,nullptr);
    for(auto target:{intermediate,targetB,targetR}) {vkDestroyImage(device,target.i,nullptr);vkFreeMemory(device,target.m,nullptr);}
    for(auto b0:{bOut,rOut,bank,out,in}) {vkUnmapMemory(device,b0.m);vkDestroyBuffer(device,b0.b,nullptr);vkFreeMemory(device,b0.m,nullptr);}
    vkDestroyDevice(device,nullptr);vkDestroyInstance(instance,nullptr);
    if(library)dlclose(library);
    std::puts("Expedition matched 6144 producer and 12288 image pixels; pair negatives, mine/cave and unchanged stone checks passed.");
}
