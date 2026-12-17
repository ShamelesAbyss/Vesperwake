#include <vulkan/vulkan.h>
#include "../app/src/main/cpp/atlas_grid.hpp"
#include <array>
#include <cstdio>
#include <fstream>
#include <stdexcept>
#include <string_view>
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
    VkImageView view{};
    VkDescriptorSetLayout setLayout{};
    VkDescriptorPool descriptors{};
    VkPipelineLayout layout{};
    VkPipeline pipeline{};
    VkShaderModule module{};
    bool mapped = false;
    ~State() {
        if (device) {
            vkDeviceWaitIdle(device);
            if (mapped) vkUnmapMemory(device, bm);
            if (fence) vkDestroyFence(device, fence, nullptr);
            if (pool) vkDestroyCommandPool(device, pool, nullptr);
            if (buffer) vkDestroyBuffer(device, buffer, nullptr);
            if (pipeline) vkDestroyPipeline(device,pipeline,nullptr);
            if (module) vkDestroyShaderModule(device,module,nullptr);
            if (layout) vkDestroyPipelineLayout(device,layout,nullptr);
            if (descriptors) vkDestroyDescriptorPool(device,descriptors,nullptr);
            if (setLayout) vkDestroyDescriptorSetLayout(device,setLayout,nullptr);
            if (view) vkDestroyImageView(device,view,nullptr);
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
static std::vector<uint32_t> readSpirv(const char* path) {
    std::ifstream in(path,std::ios::binary|std::ios::ate);
    const std::streamoff bytes=in.tellg();
    if(bytes<20 || bytes>(1<<20) || bytes%4) throw std::runtime_error("invalid SPIR-V size");
    std::vector<uint32_t> words(static_cast<size_t>(bytes/4));
    in.seekg(0);
    if(!in.read(reinterpret_cast<char*>(words.data()),bytes) || words[0]!=0x07230203)
        throw std::runtime_error("invalid SPIR-V header");
    return words;
}
// Optional 32 hex digits encode 16 row-major tile IDs, not serialized host endianness.
static vesper::atlas::PushRows readGrid(std::string_view encoded) {
    if(encoded.size()!=32) throw std::runtime_error("atlas grid needs exactly 32 hex digits");
    auto nibble=[](char c)->uint32_t {
        if(c>='0' && c<='9') return static_cast<uint32_t>(c-'0');
        if(c>='a' && c<='f') return static_cast<uint32_t>(c-'a'+10);
        if(c>='A' && c<='F') return static_cast<uint32_t>(c-'A'+10);
        throw std::runtime_error("atlas grid contains a non-hex digit");
    };
    vesper::atlas::Tiles tiles{};
    for(size_t i=0;i<tiles.size();++i)
        tiles[i]=static_cast<uint8_t>((nibble(encoded[i*2])<<4)|nibble(encoded[i*2+1]));
    return vesper::atlas::packRows(tiles);
}
int main(int argc,char** argv) try {
    const bool batch=argc>1 && std::string_view(argv[1])=="--batch";
    const bool raw=batch && argc==9 && std::string_view(argv[8])=="--rgba-stdout";
    if(raw) --argc;
    if(batch ? argc!=8 : (argc!=1 && argc!=3 && argc!=4))
        throw std::runtime_error("usage: vulkan-readback [shader.spv expected.rgba [32-hex-grid]] or vulkan-readback --batch shader.spv expected.rgba grid0 grid1 grid2 grid3 [--rgba-stdout]");
    const bool atlas=argc>=3;
    const uint32_t layers=batch?4:1;
    const char* shader=atlas?argv[batch?2:1]:nullptr;
    const char* oraclePath=atlas?argv[batch?3:2]:nullptr;
    const auto rows=!batch && argc==4 ? readGrid(argv[3]) : vesper::atlas::DiagnosticRows;
    std::array<uint32_t,16> batchRows{};
    if(batch) for(size_t layer=0;layer<4;++layer) {
        const auto grid=readGrid(argv[4+layer]);
        for(size_t row=0;row<4;++row) batchRows[layer*4+row]=grid[row];
    }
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
        for(uint32_t i=0;i<c;++i) if(families[i].queueCount && (families[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) && (!atlas || (families[i].queueFlags & VK_QUEUE_COMPUTE_BIT))) {
            d=device; chosen=p; qf=i; break;
        }
        if(d) break;
    }
    if(!d) throw std::runtime_error("no CPU Vulkan device with graphics queue; use lavapipe");
    const uint32_t side=atlas?32:4;
    const VkDeviceSize bytes=side*side*4*layers;
    const float priority=1;
    VkDeviceQueueCreateInfo qc{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    qc.queueFamilyIndex=qf; qc.queueCount=1; qc.pQueuePriorities=&priority;
    VkDeviceCreateInfo dc{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO}; dc.queueCreateInfoCount=1; dc.pQueueCreateInfos=&qc;
    check(vkCreateDevice(d,&dc,nullptr,&s.device),"create device");
    VkQueue queue{}; vkGetDeviceQueue(s.device,qf,0,&queue);
    VkImageCreateInfo ii{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    ii.imageType=VK_IMAGE_TYPE_2D; ii.format=VK_FORMAT_R8G8B8A8_UNORM; ii.extent={side,side,1};
    ii.mipLevels=1; ii.arrayLayers=layers; ii.samples=VK_SAMPLE_COUNT_1_BIT; ii.tiling=VK_IMAGE_TILING_OPTIMAL;
    ii.usage=VK_IMAGE_USAGE_TRANSFER_DST_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    if(atlas) {
        VkFormatProperties pf{};
        vkGetPhysicalDeviceFormatProperties(d,ii.format,&pf);
        if(!(pf.optimalTilingFeatures & VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT))
            throw std::runtime_error("RGBA8 storage image unsupported");
        ii.usage|=VK_IMAGE_USAGE_STORAGE_BIT;
    }
    check(vkCreateImage(s.device,&ii,nullptr,&s.image),"create image");
    VkMemoryRequirements req{}; vkGetImageMemoryRequirements(s.device,s.image,&req);
    VkMemoryAllocateInfo ma{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO}; ma.allocationSize=req.size; ma.memoryTypeIndex=typeFor(d,req.memoryTypeBits,0);
    check(vkAllocateMemory(s.device,&ma,nullptr,&s.im),"allocate image");
    check(vkBindImageMemory(s.device,s.image,s.im,0),"bind image");
    VkDescriptorSet set{};
    if(atlas) {
        VkImageViewCreateInfo vi{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        vi.image=s.image; vi.viewType=batch?VK_IMAGE_VIEW_TYPE_2D_ARRAY:VK_IMAGE_VIEW_TYPE_2D; vi.format=ii.format;
        vi.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,layers};
        check(vkCreateImageView(s.device,&vi,nullptr,&s.view),"create atlas view");
        const VkDescriptorSetLayoutBinding binding{0,VK_DESCRIPTOR_TYPE_STORAGE_IMAGE,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr};
        VkDescriptorSetLayoutCreateInfo dl{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        dl.bindingCount=1; dl.pBindings=&binding;
        check(vkCreateDescriptorSetLayout(s.device,&dl,nullptr,&s.setLayout),"create atlas descriptor layout");
        const VkDescriptorPoolSize size{VK_DESCRIPTOR_TYPE_STORAGE_IMAGE,1};
        VkDescriptorPoolCreateInfo pc{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        pc.maxSets=1; pc.poolSizeCount=1; pc.pPoolSizes=&size;
        check(vkCreateDescriptorPool(s.device,&pc,nullptr,&s.descriptors),"create descriptor pool");
        VkDescriptorSetAllocateInfo sa{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
        sa.descriptorPool=s.descriptors; sa.descriptorSetCount=1; sa.pSetLayouts=&s.setLayout;
        check(vkAllocateDescriptorSets(s.device,&sa,&set),"allocate atlas descriptor set");
        const VkDescriptorImageInfo tex{VK_NULL_HANDLE,s.view,VK_IMAGE_LAYOUT_GENERAL};
        VkWriteDescriptorSet write{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
        write.dstSet=set; write.dstBinding=0; write.descriptorCount=1; write.descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
        write.pImageInfo=&tex; vkUpdateDescriptorSets(s.device,1,&write,0,nullptr);
        const VkPushConstantRange pcRange{VK_SHADER_STAGE_COMPUTE_BIT,0,(batch?4u:1u)*vesper::atlas::PushBytes};
        VkPipelineLayoutCreateInfo ly{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        ly.setLayoutCount=1; ly.pSetLayouts=&s.setLayout; ly.pushConstantRangeCount=1; ly.pPushConstantRanges=&pcRange;
        check(vkCreatePipelineLayout(s.device,&ly,nullptr,&s.layout),"create atlas pipeline layout");
        auto spirv=readSpirv(shader);
        VkShaderModuleCreateInfo sm{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        sm.codeSize=spirv.size()*sizeof(uint32_t); sm.pCode=spirv.data();
        check(vkCreateShaderModule(s.device,&sm,nullptr,&s.module),"create atlas shader module");
        VkComputePipelineCreateInfo cp{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        cp.layout=s.layout; cp.stage.sType=VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        cp.stage.stage=VK_SHADER_STAGE_COMPUTE_BIT; cp.stage.module=s.module; cp.stage.pName="main";
        check(vkCreateComputePipelines(s.device,VK_NULL_HANDLE,1,&cp,nullptr,&s.pipeline),"create atlas pipeline");
    }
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
    i.image=s.image; i.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,layers};
    const VkImageLayout genLayout=atlas?VK_IMAGE_LAYOUT_GENERAL:VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    const VkPipelineStageFlags genStage=atlas?VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT:VK_PIPELINE_STAGE_TRANSFER_BIT;
    const VkAccessFlags genWrite=atlas?VK_ACCESS_SHADER_WRITE_BIT:VK_ACCESS_TRANSFER_WRITE_BIT;
    i.oldLayout=VK_IMAGE_LAYOUT_UNDEFINED; i.newLayout=genLayout; i.dstAccessMask=genWrite;
    vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,genStage,0,0,nullptr,0,nullptr,1,&i);
    if(atlas) {
        vkCmdBindPipeline(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,s.pipeline);
        vkCmdBindDescriptorSets(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,s.layout,0,1,&set,0,nullptr);
        if(batch) vkCmdPushConstants(cmd,s.layout,VK_SHADER_STAGE_COMPUTE_BIT,0,sizeof batchRows,batchRows.data());
        else vkCmdPushConstants(cmd,s.layout,VK_SHADER_STAGE_COMPUTE_BIT,0,sizeof rows,rows.data());
        vkCmdDispatch(cmd,4,4,layers);
    } else {
        VkClearColorValue color{};
        color.float32[0]=color.float32[2]=color.float32[3]=1;
        vkCmdClearColorImage(cmd,s.image,genLayout,&color,1,&i.subresourceRange);
    }
    i.oldLayout=genLayout; i.newLayout=VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    i.srcAccessMask=genWrite; i.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT;
    vkCmdPipelineBarrier(cmd,genStage,VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,nullptr,0,nullptr,1,&i);
    VkBufferImageCopy copy{};
    copy.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,layers}; copy.imageExtent={side,side,1};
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
    std::vector<unsigned char> oracle;
    if(atlas) {
        std::ifstream in(oraclePath,std::ios::binary|std::ios::ate);
        if(in.tellg()!=static_cast<std::streamoff>(bytes)) throw std::runtime_error("invalid oracle length");
        oracle.resize(static_cast<size_t>(bytes));
        in.seekg(0);
        if(!in.read(reinterpret_cast<char*>(oracle.data()),static_cast<std::streamsize>(bytes)))
            throw std::runtime_error("could not read oracle");
    }
    for(VkDeviceSize nbyte=0;nbyte<bytes;++nbyte) if(data[nbyte]!=(atlas?oracle[nbyte]:expected[nbyte%4])) {
        std::fprintf(stderr,"readback mismatch at byte %llu\n",static_cast<unsigned long long>(nbyte));
        return 1;
    }
    // The evidence stream contains the mapped Vulkan readback, never the oracle bytes.
    if(raw && (std::fwrite(data,1,static_cast<size_t>(bytes),stdout)!=bytes || std::fflush(stdout)!=0))
        throw std::runtime_error("could not write qualified readback bytes");
    std::fprintf(raw?stderr:stdout,"PASS: %s software Vulkan, %u exact RGBA8 pixels (%s)\n",
        chosen.deviceName,side*side*layers,batch?"four atlas layers, one dispatch":atlas?"terrain atlas":"flat color ff00ffff");
    return 0;
} catch(const std::exception& e) {
    std::fprintf(stderr,"FAIL: %s\n",e.what()); return 1;
}
