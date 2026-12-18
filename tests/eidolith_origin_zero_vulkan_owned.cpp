// SPDX-License-Identifier: Apache-2.0
#include <vulkan/vulkan.h>
#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <stdexcept>
#include <string>
#include <vector>

using Bytes=std::vector<std::uint8_t>;
static void require(bool b,const char* m) { if(!b) throw std::runtime_error(m); }
static void check(VkResult r,const char* m) {
    if(r!=VK_SUCCESS) { std::fprintf(stderr,"%s: %d\n",m,r); throw std::runtime_error(m); }
}
static Bytes read(const std::string& path,std::size_t limit) {
    std::ifstream f(path,std::ios::binary|std::ios::ate);
    const auto end=f.tellg();
    require(end>0 && std::uint64_t(end)<=limit,"invalid fixture size");
    Bytes result(static_cast<std::size_t>(end));
    f.seekg(0);
    require(bool(f.read(reinterpret_cast<char*>(result.data()),result.size())),"fixture read failed");
    return result;
}
static std::uint32_t u32(const Bytes& data,std::size_t word) {
    const auto i=word*4;
    return data[i]|(std::uint32_t(data[i+1])<<8)|(std::uint32_t(data[i+2])<<16)|(std::uint32_t(data[i+3])<<24);
}
static int i32(const Bytes& data,std::size_t word) {
    const auto v=u32(data,word);
    std::int32_t s;
    std::memcpy(&s,&v,4);
    return s;
}
struct Rect { int l,t,r,b; };
struct Dispatch { std::uint32_t x,y,z; std::size_t bytes; };
static Dispatch inspect(const Bytes& data) {
    require(data.size()>=144 && u32(data,0)==0x50544445u && u32(data,1)==0x00900001u,"EDTP v1 header");
    const auto w=u32(data,14),h=u32(data,15),n=u32(data,27);
    require(w>0 && h>0 && w<=4096 && h<=4096 && std::uint64_t(w)*h<=8388608 &&
        n>0 && n<=289 && data.size()==144+152*n,"EDTP fixture limits");
    Rect clip{i32(data,16),i32(data,17),i32(data,18),i32(data,19)};
    require(clip.l>=0 && clip.t>=0 && clip.r>clip.l && clip.b>clip.t &&
        clip.r<=int(w) && clip.b<=int(h),"EDTP fixture clip");
    std::array<Rect,289> records{};
    int biggestW=0,biggestH=0;
    for(std::uint32_t i=0;i<n;++i) {
        const auto j=36+38*i;
        Rect dst{i32(data,j+2),i32(data,j+3),i32(data,j+4),i32(data,j+5)};
        require(std::int64_t(dst.r)-dst.l>0 && std::int64_t(dst.r)-dst.l<=65535 &&
                std::int64_t(dst.b)-dst.t>0 && std::int64_t(dst.b)-dst.t<=65535,"unsafe raster extent");
        Rect vis{std::max(dst.l,clip.l),std::max(dst.t,clip.t),std::min(dst.r,clip.r),std::min(dst.b,clip.b)};
        require(vis.r>vis.l && vis.b>vis.t,"fixture has missing intersected record");
        for(std::uint32_t k=0;k<i;++k) {
            const auto prior=records[k];
            require(!(vis.l<prior.r && prior.l<vis.r && vis.t<prior.b && prior.t<vis.b),"overlapping GPU writes");
        }
        records[i]=vis;
        for(unsigned k=0;k<64;++k) {
            auto id=(u32(data,j+6+k/2)>>(16*(k%2)))&65535u;
            require(id<240 || id==65535,"EDTP canonical tile range");
        }
        biggestW=std::max(biggestW,vis.r-vis.l); biggestH=std::max(biggestH,vis.b-vis.t);
    }
    return {std::uint32_t((biggestW+7)/8),std::uint32_t((biggestH+7)/8),n,std::size_t(w)*h*4};
}
struct Buffer { VkBuffer buffer{}; VkDeviceMemory memory{}; void* mapping{}; };
struct Run {
    VkInstance instance{}; VkPhysicalDevice physical{}; VkDevice device{}; VkQueue queue{};
    VkPhysicalDeviceProperties props{};
    VkDescriptorSetLayout dsl{}; VkDescriptorPool descriptors{}; VkDescriptorSet set{};
    VkPipelineLayout layout{}; VkShaderModule module{}; VkPipeline pipeline{};
    VkCommandPool commands{}; VkCommandBuffer cmd{}; VkFence fence{};
    Buffer wire{}, atlas{}, output{};
    unsigned uploads=0,submissions=0;
    ~Run() {
        if(device) {
            if(pipeline) vkDestroyPipeline(device,pipeline,nullptr);
            if(module) vkDestroyShaderModule(device,module,nullptr);
            if(layout) vkDestroyPipelineLayout(device,layout,nullptr);
            if(descriptors) vkDestroyDescriptorPool(device,descriptors,nullptr);
            if(dsl) vkDestroyDescriptorSetLayout(device,dsl,nullptr);
            if(fence) vkDestroyFence(device,fence,nullptr);
            if(commands) vkDestroyCommandPool(device,commands,nullptr);
            destroy(wire); destroy(atlas); destroy(output);
            vkDestroyDevice(device,nullptr);
        }
        if(instance) vkDestroyInstance(instance,nullptr);
    }
    void destroy(Buffer& b) {
        if(b.mapping) vkUnmapMemory(device,b.memory);
        if(b.buffer) vkDestroyBuffer(device,b.buffer,nullptr);
        if(b.memory) vkFreeMemory(device,b.memory,nullptr);
    }
    void allocate(Buffer& out,VkDeviceSize n,VkBufferUsageFlags use) {
        require(n<=props.limits.maxStorageBufferRange,"storage range exceeds device");
        VkBufferCreateInfo buf{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        buf.size=n; buf.usage=use; buf.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        check(vkCreateBuffer(device,&buf,nullptr,&out.buffer),"create SSBO");
        VkMemoryRequirements req{};
        vkGetBufferMemoryRequirements(device,out.buffer,&req);
        VkPhysicalDeviceMemoryProperties mp{};
        vkGetPhysicalDeviceMemoryProperties(physical,&mp);
        auto memory=VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT|VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
        std::uint32_t type=UINT32_MAX;
        for(std::uint32_t i=0;i<mp.memoryTypeCount;++i)
            if((req.memoryTypeBits&(1u<<i)) && (mp.memoryTypes[i].propertyFlags&memory)==std::uint32_t(memory)) {type=i;break;}
        require(type!=UINT32_MAX,"coherent host memory unavailable");
        VkMemoryAllocateInfo mem{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        mem.allocationSize=req.size; mem.memoryTypeIndex=type;
        check(vkAllocateMemory(device,&mem,nullptr,&out.memory),"allocate coherent SSBO");
        check(vkBindBufferMemory(device,out.buffer,out.memory,0),"bind SSBO");
        check(vkMapMemory(device,out.memory,0,n,0,&out.mapping),"map SSBO");
    }
    void open(const Bytes& spirv,const Bytes& bank,std::size_t inputMax,std::size_t outputMax) {
        const std::uint32_t endian=1;
        require(*reinterpret_cast<const std::uint8_t*>(&endian)==1 && bank.size()==552960 &&
            spirv.size()%4==0 && u32(spirv,0)==0x07230203u,"fixture bank or SPIR-V or endian");
        VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
        app.pApplicationName="EIDOLITH EDTP CPU software Vulkan witness"; app.apiVersion=VK_API_VERSION_1_1;
        VkInstanceCreateInfo create{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO}; create.pApplicationInfo=&app;
        check(vkCreateInstance(&create,nullptr,&instance),"create Vulkan instance");
        std::array<VkPhysicalDevice,16> devices{}; std::uint32_t count=devices.size();
        check(vkEnumeratePhysicalDevices(instance,&count,devices.data()),"enumerate Vulkan");
        std::uint32_t family=UINT32_MAX;
        for(std::uint32_t i=0;i<count && !physical;++i) {
            vkGetPhysicalDeviceProperties(devices[i],&props);
            if(props.deviceType!=VK_PHYSICAL_DEVICE_TYPE_CPU || !std::strstr(props.deviceName,"llvmpipe") ||
               props.apiVersion<VK_API_VERSION_1_1) continue;
            std::uint32_t n=0;
            vkGetPhysicalDeviceQueueFamilyProperties(devices[i],&n,nullptr);
            std::array<VkQueueFamilyProperties,64> families{};
            require(n<=families.size(),"queue family bound");
            vkGetPhysicalDeviceQueueFamilyProperties(devices[i],&n,families.data());
            for(std::uint32_t j=0;j<n;++j) if(families[j].queueCount && (families[j].queueFlags&VK_QUEUE_COMPUTE_BIT)) {
                physical=devices[i]; family=j; break;
            }
        }
        require(physical && family!=UINT32_MAX,"Lavapipe CPU Vulkan compute unavailable");
        std::printf("device_type=CPU software_driver=%s API=%u.%u.%u\n",props.deviceName,
            VK_API_VERSION_MAJOR(props.apiVersion),VK_API_VERSION_MINOR(props.apiVersion),VK_API_VERSION_PATCH(props.apiVersion));
        const float priority=1.f;
        VkDeviceQueueCreateInfo q{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
        q.queueFamilyIndex=family; q.queueCount=1; q.pQueuePriorities=&priority;
        VkDeviceCreateInfo dc{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO}; dc.queueCreateInfoCount=1; dc.pQueueCreateInfos=&q;
        check(vkCreateDevice(physical,&dc,nullptr,&device),"create software Vulkan device");
        vkGetDeviceQueue(device,family,0,&queue);
        allocate(wire,inputMax,VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
        allocate(atlas,bank.size(),VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
        allocate(output,outputMax,VK_BUFFER_USAGE_STORAGE_BUFFER_BIT|VK_BUFFER_USAGE_TRANSFER_DST_BIT);
        // Exactly one immutable input upload; never updated by draw.
        std::memcpy(atlas.mapping,bank.data(),bank.size()); ++uploads;
        std::array<VkDescriptorSetLayoutBinding,3> fields{};
        for(std::uint32_t i=0;i<fields.size();++i)
            fields[i]={i,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr};
        VkDescriptorSetLayoutCreateInfo ds{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        ds.bindingCount=fields.size(); ds.pBindings=fields.data();
        check(vkCreateDescriptorSetLayout(device,&ds,nullptr,&dsl),"descriptor layout");
        VkDescriptorPoolSize spec{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,3};
        VkDescriptorPoolCreateInfo pool{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        pool.maxSets=1; pool.poolSizeCount=1; pool.pPoolSizes=&spec;
        check(vkCreateDescriptorPool(device,&pool,nullptr,&descriptors),"descriptor pool");
        VkDescriptorSetAllocateInfo alloc{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
        alloc.descriptorPool=descriptors; alloc.descriptorSetCount=1; alloc.pSetLayouts=&dsl;
        check(vkAllocateDescriptorSets(device,&alloc,&set),"descriptor set");
        VkPipelineLayoutCreateInfo pl{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        pl.setLayoutCount=1; pl.pSetLayouts=&dsl;
        check(vkCreatePipelineLayout(device,&pl,nullptr,&layout),"pipeline layout");
        std::vector<std::uint32_t> words(spirv.size()/4);
        std::memcpy(words.data(),spirv.data(),spirv.size());
        VkShaderModuleCreateInfo sm{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        sm.codeSize=spirv.size(); sm.pCode=words.data();
        check(vkCreateShaderModule(device,&sm,nullptr,&module),"SPIR-V module");
        VkComputePipelineCreateInfo cp{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        cp.layout=layout; cp.stage={VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO};
        cp.stage.stage=VK_SHADER_STAGE_COMPUTE_BIT; cp.stage.module=module; cp.stage.pName="main";
        check(vkCreateComputePipelines(device,VK_NULL_HANDLE,1,&cp,nullptr,&pipeline),"compute pipeline");
        VkCommandPoolCreateInfo cmdPool{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
        cmdPool.queueFamilyIndex=family;
        check(vkCreateCommandPool(device,&cmdPool,nullptr,&commands),"command pool");
        VkCommandBufferAllocateInfo ca{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
        ca.commandPool=commands; ca.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY; ca.commandBufferCount=1;
        check(vkAllocateCommandBuffers(device,&ca,&cmd),"command buffer");
        VkFenceCreateInfo fc{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        check(vkCreateFence(device,&fc,nullptr,&fence),"render fence");
    }
    Bytes draw(const char* name,const Bytes& packet,const Bytes& bank,const Bytes& expected) {
        const auto configuration=inspect(packet);
        require(expected.size()==configuration.bytes,"CPU witness size");
        const auto& max=props.limits.maxComputeWorkGroupCount;
        require(configuration.x<=max[0] && configuration.y<=max[1] && configuration.z<=max[2],"compute grid exceeds device");
        std::memcpy(wire.mapping,packet.data(),packet.size());
        const std::array<VkDescriptorBufferInfo,3> ranges{
            VkDescriptorBufferInfo{wire.buffer,0,packet.size()}, {atlas.buffer,0,bank.size()}, {output.buffer,0,expected.size()}
        };
        std::array<VkWriteDescriptorSet,3> writes{};
        for(std::uint32_t i=0;i<writes.size();++i) {
            auto& w=writes[i]; w.sType=VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            w.dstSet=set; w.dstBinding=i; w.descriptorCount=1;
            w.descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_BUFFER; w.pBufferInfo=&ranges[i];
        }
        vkUpdateDescriptorSets(device,writes.size(),writes.data(),0,nullptr);
        check(vkResetCommandPool(device,commands,0),"reset command pool");
        VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        begin.flags=VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        check(vkBeginCommandBuffer(cmd,&begin),"begin command");
        vkCmdFillBuffer(cmd,output.buffer,0,expected.size(),0);
        VkMemoryBarrier compute{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
        compute.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;
        compute.dstAccessMask=VK_ACCESS_SHADER_WRITE_BIT;
        vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            0,1,&compute,0,nullptr,0,nullptr);
        vkCmdBindPipeline(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,pipeline);
        vkCmdBindDescriptorSets(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,layout,0,1,&set,0,nullptr);
        vkCmdDispatch(cmd,configuration.x,configuration.y,configuration.z);
        VkMemoryBarrier readback{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
        readback.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT|VK_ACCESS_SHADER_WRITE_BIT;
        readback.dstAccessMask=VK_ACCESS_HOST_READ_BIT;
        vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT|VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            VK_PIPELINE_STAGE_HOST_BIT,0,1,&readback,0,nullptr,0,nullptr);
        check(vkEndCommandBuffer(cmd),"end command");
        VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO}; submit.commandBufferCount=1; submit.pCommandBuffers=&cmd;
        check(vkQueueSubmit(queue,1,&submit,fence),"submit compute");
        if(vkWaitForFences(device,1,&fence,VK_TRUE,3'000'000'000)!=VK_SUCCESS) {
            std::fputs("Vulkan compute completion failed; do not destroy work with uncertain retirement\n",stderr);
            std::_Exit(2);
        }
        check(vkResetFences(device,1,&fence),"reset proven fence");
        ++submissions;
        const auto* mapped=static_cast<const std::uint8_t*>(output.mapping);
        // Acquire exact fenced result into distinct CPU-owned storage before
        // any command can overwrite or destroy the mapped Vulkan buffer.
        const Bytes snapshot(mapped,mapped+expected.size());
        const auto mismatch=std::mismatch(expected.begin(),expected.end(),snapshot.begin());
        if(mismatch.first!=expected.end()) {
            std::fprintf(stderr,"%s mismatch at byte %zu CPU=%02x VK=%02x\n",name,
                std::size_t(mismatch.first-expected.begin()),*mismatch.first,*mismatch.second);
            throw std::runtime_error("Vulkan byte witness mismatch");
        }
        require(std::memcmp(atlas.mapping,bank.data(),bank.size())==0,"immutable bank changed");
        std::printf("%s exact_rgba_bytes=%zu workgroups=%ux%ux%u atlas_uploads=%u\n",
            name,expected.size(),configuration.x,configuration.y,configuration.z,uploads);
        return snapshot;
    }
};
static void write(const std::string& path,const Bytes& snapshot) {
    std::ofstream f(path,std::ios::binary|std::ios::trunc);
    require(bool(f.write(reinterpret_cast<const char*>(snapshot.data()),snapshot.size())),"snapshot write");
    f.close();
    require(bool(f),"snapshot close");
}
int main(int argc,char** argv) try {
    require(argc==4,"usage: witness shader.spv fixture-directory empty-output-directory");
    const auto dir=std::string(argv[2])+"/";
    const auto out=std::string(argv[3])+"/";
    const auto shader=read(argv[1],1024*1024);
    const auto bank=read(dir+"canonical-finished-srgb-bank.rgba",552960);
    const auto c=read(dir+"compact.edtp",144+3*152), f=read(dir+"fold-size.edtp",144+18*152);
    const auto compact=read(dir+"compact.rgba",3*192*192*4);
    const auto fold=read(dir+"fold-size.rgba",18*192*192*4);
    Run vk;
    vk.open(shader,bank,std::max(c.size(),f.size()),std::max(compact.size(),fold.size()));
    const auto c0=vk.draw("compact origin-zero",c,bank,compact);
    const auto f0=vk.draw("fold-size origin-zero",f,bank,fold);
    const auto c1=vk.draw("compact origin-zero after overwrite",c,bank,compact);
    require(c0==compact && f0==fold && c1==c0,"returned CPU snapshot did not retain independent bytes");
    require(vk.uploads==1 && vk.submissions==3,"incorrect atlas residency");
    write(out+"compact.rgba",c0);
    write(out+"fold-size.rgba",f0);
    std::printf("EIDOLITH_ORIGIN_ZERO_VULKAN_SNAPSHOTS_PASS: %zu pinned bytes after subsequent submits; 3 bounded serialized diagnostic copies; no presentation\n",
        compact.size()+fold.size());
    return 0;
} catch(const std::exception& error) {
    std::fprintf(stderr,"EIDOLITH_ORIGIN_ZERO_VULKAN_SNAPSHOTS_FAIL: %s\n",error.what());
    return 1;
}
