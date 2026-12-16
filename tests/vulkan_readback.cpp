#include <vulkan/vulkan.h>
#include <array>
#include <cstdio>
#include <stdexcept>
#include <vector>

static void check(VkResult r, const char* step) {
    if (r != VK_SUCCESS) {
        std::fprintf(stderr, "%s: VkResult=%d\n", step, static_cast<int>(r));
        throw std::runtime_error(step);
    }
}
struct State {
    VkInstance instance{};
    VkDevice device{};
    VkImage image{};
    VkBuffer buffer{};
    VkDeviceMemory im{}, bm{};
    VkCommandPool pool{};
    VkFence fence{};
    bool mapped = false;
    ~State() {
        if (device) {
            vkDeviceWaitIdle(device);
            if (mapped) vkUnmapMemory(device, bm);
            if (fence) vkDestroyFence(device, fence, nullptr);
            if (pool) vkDestroyCommandPool(device, pool, nullptr);
            if (buffer) vkDestroyBuffer(device, buffer, nullptr);
            if (image) vkDestroyImage(device, image, nullptr);
            if (bm) vkFreeMemory(device, bm, nullptr);
            if (im) vkFreeMemory(device, im, nullptr);
            vkDestroyDevice(device, nullptr);
        }
        if (instance) vkDestroyInstance(instance, nullptr);
    }
};
static uint32_t typeFor(VkPhysicalDevice d, uint32_t mask, VkMemoryPropertyFlags required) {
    VkPhysicalDeviceMemoryProperties p{};
    vkGetPhysicalDeviceMemoryProperties(d, &p);
    for (uint32_t i=0; i<p.memoryTypeCount; ++i)
        if ((mask & (uint32_t{1}<<i)) && (p.memoryTypes[i].propertyFlags & required)==required) return i;
    throw std::runtime_error("required Vulkan memory type unavailable");
}
int main() try {
    State s;
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.pApplicationName="Vesperwake software-only offscreen verification"; app.apiVersion=VK_API_VERSION_1_0;
    VkInstanceCreateInfo ic{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO}; ic.pApplicationInfo=&app;
    check(vkCreateInstance(&ic,nullptr,&s.instance),"create instance");
    uint32_t n=0;
    check(vkEnumeratePhysicalDevices(s.instance,&n,nullptr),"list devices");
    if (!n || n>32) throw std::runtime_error("unexpected device count");
    std::vector<VkPhysicalDevice> devices(n);
    check(vkEnumeratePhysicalDevices(s.instance,&n,devices.data()),"get devices");
    devices.resize(n);
    VkPhysicalDevice d{}; VkPhysicalDeviceProperties chosen{}; uint32_t qf=0;
    for (auto device : devices) {
        VkPhysicalDeviceProperties p{};
        vkGetPhysicalDeviceProperties(device,&p);
        if(p.deviceType!=VK_PHYSICAL_DEVICE_TYPE_CPU) continue;
        uint32_t c=0; vkGetPhysicalDeviceQueueFamilyProperties(device,&c,nullptr);
        if(!c || c>64) continue;
        std::vector<VkQueueFamilyProperties> families(c);
        vkGetPhysicalDeviceQueueFamilyProperties(device,&c,families.data());
        for(uint32_t i=0;i<c;++i) if(families[i].queueCount && (families[i].queueFlags & VK_QUEUE_GRAPHICS_BIT)) {
            d=device; chosen=p; qf=i; break;
        }
        if(d) break;
    }
    if(!d) throw std::runtime_error("no CPU Vulkan device with graphics queue; use lavapipe");
    constexpr uint32_t side=4;
    constexpr VkDeviceSize bytes=side*side*4;
    const float priority=1;
    VkDeviceQueueCreateInfo qc{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    qc.queueFamilyIndex=qf; qc.queueCount=1; qc.pQueuePriorities=&priority;
    VkDeviceCreateInfo dc{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO}; dc.queueCreateInfoCount=1; dc.pQueueCreateInfos=&qc;
    check(vkCreateDevice(d,&dc,nullptr,&s.device),"create device");
    VkQueue queue{}; vkGetDeviceQueue(s.device,qf,0,&queue);
    VkImageCreateInfo ii{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    ii.imageType=VK_IMAGE_TYPE_2D; ii.format=VK_FORMAT_R8G8B8A8_UNORM; ii.extent={side,side,1};
    ii.mipLevels=1; ii.arrayLayers=1; ii.samples=VK_SAMPLE_COUNT_1_BIT; ii.tiling=VK_IMAGE_TILING_OPTIMAL;
    ii.usage=VK_IMAGE_USAGE_TRANSFER_DST_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    check(vkCreateImage(s.device,&ii,nullptr,&s.image),"create image");
    VkMemoryRequirements req{}; vkGetImageMemoryRequirements(s.device,s.image,&req);
    VkMemoryAllocateInfo ma{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO}; ma.allocationSize=req.size; ma.memoryTypeIndex=typeFor(d,req.memoryTypeBits,0);
    check(vkAllocateMemory(s.device,&ma,nullptr,&s.im),"allocate image");
    check(vkBindImageMemory(s.device,s.image,s.im,0),"bind image");
    VkBufferCreateInfo bi{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO}; bi.size=bytes; bi.usage=VK_BUFFER_USAGE_TRANSFER_DST_BIT;
    check(vkCreateBuffer(s.device,&bi,nullptr,&s.buffer),"create readback buffer");
    vkGetBufferMemoryRequirements(s.device,s.buffer,&req);
    ma.allocationSize=req.size; ma.memoryTypeIndex=typeFor(d,req.memoryTypeBits,VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT);
    check(vkAllocateMemory(s.device,&ma,nullptr,&s.bm),"allocate readback");
    check(vkBindBufferMemory(s.device,s.buffer,s.bm,0),"bind readback");
    VkCommandPoolCreateInfo pi{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO}; pi.queueFamilyIndex=qf;
    check(vkCreateCommandPool(s.device,&pi,nullptr,&s.pool),"create pool");
    VkCommandBufferAllocateInfo alloc{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO}; alloc.commandPool=s.pool; alloc.commandBufferCount=1;
    VkCommandBuffer cmd{}; check(vkAllocateCommandBuffers(s.device,&alloc,&cmd),"allocate command buffer");
    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO}; begin.flags=VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    check(vkBeginCommandBuffer(cmd,&begin),"begin command buffer");
    VkImageMemoryBarrier i{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    i.srcQueueFamilyIndex=i.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
    i.image=s.image; i.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
    i.oldLayout=VK_IMAGE_LAYOUT_UNDEFINED; i.newLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL; i.dstAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;
    vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,nullptr,0,nullptr,1,&i);
    VkClearColorValue color{}; color.float32[0]=color.float32[2]=color.float32[3]=1;
    vkCmdClearColorImage(cmd,s.image,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,&color,1,&i.subresourceRange);
    i.oldLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL; i.newLayout=VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    i.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT; i.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT;
    vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,nullptr,0,nullptr,1,&i);
    VkBufferImageCopy copy{};
    copy.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1}; copy.imageExtent={side,side,1};
    vkCmdCopyImageToBuffer(cmd,s.image,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,s.buffer,1,&copy);
    VkBufferMemoryBarrier host{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};
    host.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT; host.dstAccessMask=VK_ACCESS_HOST_READ_BIT;
    host.srcQueueFamilyIndex=host.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED; host.buffer=s.buffer; host.size=VK_WHOLE_SIZE;
    vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_HOST_BIT,0,0,nullptr,1,&host,0,nullptr);
    check(vkEndCommandBuffer(cmd),"end command buffer");
    VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    check(vkCreateFence(s.device,&fi,nullptr,&s.fence),"create fence");
    VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO}; submit.commandBufferCount=1; submit.pCommandBuffers=&cmd;
    check(vkQueueSubmit(queue,1,&submit,s.fence),"submit command buffer");
    check(vkWaitForFences(s.device,1,&s.fence,VK_TRUE,5'000'000'000ULL),"wait for transfer");
    void* ptr=nullptr;
    check(vkMapMemory(s.device,s.bm,0,VK_WHOLE_SIZE,0,&ptr),"map readback"); s.mapped=true;
    VkMappedMemoryRange range{VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE}; range.memory=s.bm; range.size=VK_WHOLE_SIZE;
    check(vkInvalidateMappedMemoryRanges(s.device,1,&range),"invalidate host readback");
    auto data=static_cast<const unsigned char*>(ptr);
    constexpr std::array<unsigned char,4> expected{255,0,255,255};
    for(VkDeviceSize nbyte=0;nbyte<bytes;++nbyte) if(data[nbyte]!=expected[nbyte%4]) {
        std::fprintf(stderr,"readback mismatch at byte %llu\n",static_cast<unsigned long long>(nbyte));
        return 1;
    }
    std::printf("PASS: %s software Vulkan, %u exact RGBA8 pixels ff00ffff\n",chosen.deviceName,side*side);
    return 0;
} catch(const std::exception& e) {
    std::fprintf(stderr,"FAIL: %s\n",e.what()); return 1;
}
