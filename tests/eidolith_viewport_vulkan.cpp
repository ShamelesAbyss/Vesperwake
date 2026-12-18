// SPDX-License-Identifier: Apache-2.0
#include <vulkan/vulkan.h>
#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <stdexcept>
#include <vector>

using Word = std::uint32_t;

static void require(bool condition, const char* reason) {
    if (!condition) throw std::runtime_error(reason);
}
static void vk(VkResult code, const char* reason) {
    if (code == VK_SUCCESS) return;
    std::fprintf(stderr, "%s (VkResult %d)\n", reason, static_cast<int>(code));
    throw std::runtime_error(reason);
}
static std::vector<Word> load(const char* path, std::size_t cap) {
    std::ifstream input(path, std::ios::binary | std::ios::ate);
    const auto length = input.tellg();
    require(length > 0 && std::size_t(length) <= cap && length % 4 == 0, "Invalid bounded fixture length");
    std::vector<Word> words(std::size_t(length) / 4);
    input.seekg(0);
    require(bool(input.read(reinterpret_cast<char*>(words.data()), length)), "Short fixture");
    return words;
}
struct Buffer {
    VkBuffer buffer{};
    VkDeviceMemory memory{};
    void* data{};
};
struct Gpu {
    VkInstance instance{};
    VkDevice device{};
    VkDescriptorSetLayout descriptors{};
    VkDescriptorPool descriptor_pool{};
    VkPipelineLayout layout{};
    VkPipeline pipeline{};
    VkShaderModule module{};
    VkCommandPool commands{};
    VkFence fence{};
    std::array<Buffer, 2> storage{};
    ~Gpu() {
        if (device) {
            vkDeviceWaitIdle(device);
            vkDestroyFence(device, fence, nullptr);
            vkDestroyCommandPool(device, commands, nullptr);
            vkDestroyPipeline(device, pipeline, nullptr);
            vkDestroyShaderModule(device, module, nullptr);
            vkDestroyPipelineLayout(device, layout, nullptr);
            vkDestroyDescriptorPool(device, descriptor_pool, nullptr);
            vkDestroyDescriptorSetLayout(device, descriptors, nullptr);
            for (auto& buffer : storage) {
                if (buffer.data) vkUnmapMemory(device, buffer.memory);
                vkDestroyBuffer(device, buffer.buffer, nullptr);
                vkFreeMemory(device, buffer.memory, nullptr);
            }
            vkDestroyDevice(device, nullptr);
        }
        if (instance) vkDestroyInstance(instance, nullptr);
    }
};
static void map_buffer(VkPhysicalDevice physical, VkDevice device, Buffer& buffer, VkDeviceSize size) {
    VkBufferCreateInfo info{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    info.size = size;
    info.usage = VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
    vk(vkCreateBuffer(device, &info, nullptr, &buffer.buffer), "Create storage buffer");
    VkMemoryRequirements req{};
    vkGetBufferMemoryRequirements(device, buffer.buffer, &req);
    VkPhysicalDeviceMemoryProperties memory{};
    vkGetPhysicalDeviceMemoryProperties(physical, &memory);
    const auto wanted = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
    for (Word i = 0; i < memory.memoryTypeCount; ++i) {
        if (!(req.memoryTypeBits & (Word{1} << i)) || (memory.memoryTypes[i].propertyFlags & wanted) != wanted)
            continue;
        VkMemoryAllocateInfo alloc{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        alloc.allocationSize = req.size;
        alloc.memoryTypeIndex = i;
        vk(vkAllocateMemory(device, &alloc, nullptr, &buffer.memory), "Allocate coherent storage");
        vk(vkBindBufferMemory(device, buffer.buffer, buffer.memory, 0), "Bind storage");
        vk(vkMapMemory(device, buffer.memory, 0, size, 0, &buffer.data), "Map storage");
        return;
    }
    throw std::runtime_error("No host-coherent Vulkan buffer memory");
}
static std::pair<VkPhysicalDevice, Word> software_device(VkInstance instance) {
    Word count{};
    vk(vkEnumeratePhysicalDevices(instance, &count, nullptr), "Count Vulkan devices");
    require(count > 0 && count <= 32, "Unexpected Vulkan device count");
    std::array<VkPhysicalDevice, 32> devices{};
    vk(vkEnumeratePhysicalDevices(instance, &count, devices.data()), "Enumerate Vulkan devices");
    for (Word i = 0; i < count; ++i) {
        VkPhysicalDeviceProperties properties{};
        vkGetPhysicalDeviceProperties(devices[i], &properties);
        if (properties.deviceType != VK_PHYSICAL_DEVICE_TYPE_CPU) continue;
        Word families{};
        vkGetPhysicalDeviceQueueFamilyProperties(devices[i], &families, nullptr);
        if (families > 64) continue;
        std::array<VkQueueFamilyProperties, 64> queues{};
        vkGetPhysicalDeviceQueueFamilyProperties(devices[i], &families, queues.data());
        for (Word q = 0; q < families; ++q) {
            if (!queues[q].queueCount || !(queues[q].queueFlags & VK_QUEUE_COMPUTE_BIT)) continue;
            std::printf("Software Vulkan backend: %s\n", properties.deviceName);
            return {devices[i], q};
        }
    }
    throw std::runtime_error("No CPU Vulkan compute queue; use lavapipe");
}

int main(int argc, char** argv) try {
    require(argc == 4, "Usage: viewport-vulkan shader.spv bounded-camera.words oracle.rgba");
    const Word little = 1;
    require(*reinterpret_cast<const std::uint8_t*>(&little) == 1, "Fixture runner requires little endian");
    const auto shader = load(argv[1], 64 * 1024);
    require(shader.size() >= 5 && shader[0] == 0x07230203, "Invalid SPIR-V header");
    const auto input = load(argv[2], 68 * 1024);
    const auto expected = load(argv[3], 192 * 128 * 4);
    require(input.size() >= 7, "Missing viewport fixture header");
    const auto w=input[0], h=input[1], cols=input[2], rows=input[3], chunks=input[6];
    require(w && w<=192 && h && h<=128 && cols && cols<=128 && rows && rows<=128 && chunks && chunks<=25,
            "Invalid viewport bounds");
    const std::size_t clips=7u+cols+1u+rows+1u+cols*rows;
    require(input.size()==clips+4u*chunks && expected.size()==w*h, "Fixture lengths disagree");
    for (Word index=0; index<chunks; ++index) {
        const auto* a=&input[clips+4*index];
        require(a[0]<a[2] && a[1]<a[3] && a[2]<=w && a[3]<=h, "Invalid chunk scissor");
        for (Word prior=0; prior<index; ++prior) {
            const auto* b=&input[clips+4*prior];
            require(a[0]>=b[2] || b[0]>=a[2] || a[1]>=b[3] || b[1]>=a[3], "Overlapping chunk scissors");
        }
    }

    Gpu gpu;
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.pApplicationName = "EIDOLITH viewport seams"; app.apiVersion = VK_API_VERSION_1_0;
    VkInstanceCreateInfo instance{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO}; instance.pApplicationInfo=&app;
    vk(vkCreateInstance(&instance,nullptr,&gpu.instance),"Create Vulkan instance");
    const auto [physical, family]=software_device(gpu.instance);
    float priority=1;
    VkDeviceQueueCreateInfo queue_info{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    queue_info.queueFamilyIndex=family; queue_info.queueCount=1; queue_info.pQueuePriorities=&priority;
    VkDeviceCreateInfo device{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
    device.queueCreateInfoCount=1; device.pQueueCreateInfos=&queue_info;
    vk(vkCreateDevice(physical,&device,nullptr,&gpu.device),"Create compute device");
    VkQueue queue{};
    vkGetDeviceQueue(gpu.device,family,0,&queue);

    const auto in_bytes=input.size()*sizeof(Word), out_bytes=expected.size()*sizeof(Word);
    map_buffer(physical,gpu.device,gpu.storage[0],in_bytes);
    map_buffer(physical,gpu.device,gpu.storage[1],out_bytes);
    std::memcpy(gpu.storage[0].data,input.data(),in_bytes);
    std::memset(gpu.storage[1].data,0,out_bytes);
    const std::array<VkDescriptorSetLayoutBinding,2> bindings{{
        {0,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr},
        {1,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr}
    }};
    VkDescriptorSetLayoutCreateInfo dl{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
    dl.bindingCount=2; dl.pBindings=bindings.data();
    vk(vkCreateDescriptorSetLayout(gpu.device,&dl,nullptr,&gpu.descriptors),"Create storage layout");
    const VkDescriptorPoolSize pool_size{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,2};
    VkDescriptorPoolCreateInfo pool{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
    pool.maxSets=1; pool.poolSizeCount=1; pool.pPoolSizes=&pool_size;
    vk(vkCreateDescriptorPool(gpu.device,&pool,nullptr,&gpu.descriptor_pool),"Create descriptor pool");
    VkDescriptorSetAllocateInfo allocate{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
    allocate.descriptorPool=gpu.descriptor_pool; allocate.descriptorSetCount=1; allocate.pSetLayouts=&gpu.descriptors;
    VkDescriptorSet set{};
    vk(vkAllocateDescriptorSets(gpu.device,&allocate,&set),"Allocate storage descriptors");
    const std::array<VkDescriptorBufferInfo,2> buffer_infos{{
        {gpu.storage[0].buffer,0,in_bytes}, {gpu.storage[1].buffer,0,out_bytes}
    }};
    std::array<VkWriteDescriptorSet,2> writes{};
    for (Word i=0;i<2;++i) {
        writes[i]={VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
        writes[i].dstSet=set; writes[i].dstBinding=i; writes[i].descriptorCount=1;
        writes[i].descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_BUFFER; writes[i].pBufferInfo=&buffer_infos[i];
    }
    vkUpdateDescriptorSets(gpu.device,2,writes.data(),0,nullptr);
    VkPipelineLayoutCreateInfo pipeline_layout{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
    pipeline_layout.setLayoutCount=1; pipeline_layout.pSetLayouts=&gpu.descriptors;
    vk(vkCreatePipelineLayout(gpu.device,&pipeline_layout,nullptr,&gpu.layout),"Create pipeline layout");
    VkShaderModuleCreateInfo module{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
    module.codeSize=shader.size()*4; module.pCode=shader.data();
    vk(vkCreateShaderModule(gpu.device,&module,nullptr,&gpu.module),"Create shader module");
    VkComputePipelineCreateInfo pipeline{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
    pipeline.layout=gpu.layout; pipeline.stage={VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO};
    pipeline.stage.stage=VK_SHADER_STAGE_COMPUTE_BIT; pipeline.stage.module=gpu.module; pipeline.stage.pName="main";
    vk(vkCreateComputePipelines(gpu.device,VK_NULL_HANDLE,1,&pipeline,nullptr,&gpu.pipeline),"Create compute pipeline");
    VkCommandPoolCreateInfo command_pool{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO}; command_pool.queueFamilyIndex=family;
    vk(vkCreateCommandPool(gpu.device,&command_pool,nullptr,&gpu.commands),"Create command pool");
    VkCommandBufferAllocateInfo cb{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
    cb.commandPool=gpu.commands; cb.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY; cb.commandBufferCount=1;
    VkCommandBuffer cmd{};
    vk(vkAllocateCommandBuffers(gpu.device,&cb,&cmd),"Allocate command buffer");
    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    begin.flags=VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vk(vkBeginCommandBuffer(cmd,&begin),"Begin viewport proof");
    vkCmdBindPipeline(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,gpu.pipeline);
    vkCmdBindDescriptorSets(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,gpu.layout,0,1,&set,0,nullptr);
    vkCmdDispatch(cmd,(w+7)/8,(h+7)/8,chunks);
    VkMemoryBarrier host{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
    host.srcAccessMask=VK_ACCESS_SHADER_WRITE_BIT; host.dstAccessMask=VK_ACCESS_HOST_READ_BIT;
    vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,VK_PIPELINE_STAGE_HOST_BIT,
                         0,1,&host,0,nullptr,0,nullptr);
    vk(vkEndCommandBuffer(cmd),"End viewport proof");
    VkFenceCreateInfo f{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    vk(vkCreateFence(gpu.device,&f,nullptr,&gpu.fence),"Create proof fence");
    VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO}; submit.commandBufferCount=1; submit.pCommandBuffers=&cmd;
    vk(vkQueueSubmit(queue,1,&submit,gpu.fence),"Dispatch viewport shader");
    vk(vkWaitForFences(gpu.device,1,&gpu.fence,VK_TRUE,5'000'000'000),"Wait for viewport readback");
    const auto* actual=static_cast<const Word*>(gpu.storage[1].data);
    for (std::size_t at=0; at<expected.size(); ++at) {
        if (actual[at]==expected[at]) continue;
        std::fprintf(stderr,"Viewport differs at (%zu,%zu): GPU=%08x CPU=%08x\n",at%w,at/w,actual[at],expected[at]);
        return 1;
    }
    std::printf("EIDOLITH_VIEWPORT_GPU_PASS: %ux%u; %u disjoint chunk batches; %zu pixels\n",w,h,chunks,expected.size());
    return 0;
} catch (const std::exception& error) {
    std::fprintf(stderr,"%s\n",error.what());
    return 1;
}
