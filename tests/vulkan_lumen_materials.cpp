// SPDX-License-Identifier: Apache-2.0
// Offscreen software Vulkan regression. This draws the shipped LUMEN shaders,
// not the standalone compute probe or a device/gameplay capture.
#include "eidolith_waterlight.hpp"
#include "eidolith_vitrial.hpp"
#include "lumen_quad_frag_spv.hpp"
#include "lumen_quad_vert_spv.hpp"

#include <vulkan/vulkan.h>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <stdexcept>
#include <vector>

namespace water=eidolith::lumen::waterlight;
namespace rock=eidolith::lumen::strata;
namespace beds=eidolith::lumen::beds;
namespace {
struct Quad {
    float x0,y0,x1,y1,u0,v0,u1,v1,tr,tg,tb,ta,br,bg,bb,ba;
    uint32_t flags;
};
static_assert(sizeof(Quad)==68);
constexpr int edges=rock::sprites+15;
constexpr int lights=edges+2*rock::glints;
constexpr int n=lights+28;
constexpr int columns=32;
constexpr int w=columns*16,h=((n+columns-1)/columns)*16;
constexpr int sky[]={23,16,41};
constexpr VkFormat rgba=VK_FORMAT_R8G8B8A8_UNORM;
constexpr VkImageSubresourceRange color{VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
constexpr VkDeviceSize vertices=rock::width*rock::height*4;

void check(VkResult result,const char* what) {
    if(result!=VK_SUCCESS) {
        std::fprintf(stderr,"%s failed (%d)\n",what,int(result));
        throw std::runtime_error(what);
    }
}

struct Fixture {
    std::vector<uint8_t> page=std::vector<uint8_t>(rock::width*rock::head*4,213);
    std::vector<Quad> quads;
    std::vector<int> images;
    Fixture() {
        int height=rock::head;
        rock::append(page,rock::width,height);
        for(int m=1;m<=31;++m) for(int f=0;f<(rock::cycle(m)<0?3:8);++f) {
            for(int mask=0;mask<16;++mask) {
                if(mask&~rock::keep(m))continue;
                tile(m,f,mask,0);
            }
        }
        for(unsigned fill=1;fill<=15;fill++) tile(1,int(fill%8),14,fill);
        for(int direction : {1,4,8,2}) for(unsigned bank : {5u,2u}) {
            for(int f=0;f<6;++f) edge(direction,bank,f);
        }
        for(int i=0;i<28;++i) accent(i);
        if(quads.size()!=n)throw std::runtime_error("missing contact or motion frame");
    }

    // Each strip marker gets its own cell. Its expected atlas position
    // is derived from the fixture index, independent of the submitted UV.
    void accent(int i) {
        const int idx=int(quads.size());
        Quad base{},mark{};
        base.x0=float((idx%columns)*16);
        base.y0=float((idx/columns)*16);
        base.x1=base.x0+16; base.y1=base.y0+16;
        base.ta=base.ba=1.f;
        const rock::Clock clock{0,0,unsigned(i/4)*10};
        if (i<24) {
            water::Sky sky(.74f);
            sky.span=w;
            const bool done=water::illuminate(base,&mark,sky,clock,i%4,0,{-1,1,true},
                                              {14,true,true},false,12,unsigned(i%8));
            if (!done) throw std::runtime_error("missing river reflection");
        } else {
            const int x=217+(i&1)*54,y=106+((i-24)/2)*26;
            constexpr unsigned width=1956;
            base.u0=float(x)/width; base.u1=float(x+24)/width;
            base.flags=2;
            base.y1=base.y0+12;
            for (unsigned height : {312u,364u,416u,468u,520u,572u}) {
                base.v0=float(y)/height; base.v1=float(y+22)/height;
                if (!water::backlight(mark,base,clock,width,height))
                    throw std::runtime_error("missing CRB1 backlight");
            }
        }
        quads.push_back(mark);
    }

    void edge(int direction,unsigned bank,int f) {
        const int idx=int(quads.size());
        const rock::Clock clock{0,0,unsigned(f*6)};
        Quad water{},mark{};
        water.x0=float((idx%columns)*16);
        water.y0=float((idx/columns)*16);
        water.x1=water.x0+16;
        water.y1=water.y0+16;
        water.ta=water.ba=1.f;
        water.flags=1;
        rock::glint(mark,water,clock,0,0,{0,true,false,false,direction,bank},0,.81f);
        quads.push_back(mark);
        const int row=(direction==8 || direction==2 ? 12 : 0)+(bank==2 ? 6 : 0);
        images.push_back(rock::sprites+row+f);
    }

    void tile(int m,int frame,int mask,unsigned fill) {
        const int idx=int(quads.size()), image=rock::slot(m,frame,mask);
        rock::Clock clock{uint32_t(-718),uint32_t(-89),0};
        // Position the sample above the requested cut or animation phase.
        int c=0, probe=0;
        for(;probe<16384;++probe) {
            c=rock::cycle(m)<0 ? probe : 0;
            clock.tick=unsigned(probe*5)%1440u;
            if(rock::motif(clock,c,0,m,mask)==image) break;
        }
        if(probe==16384)throw std::runtime_error("unreachable atlas image");
        const bool liquid=m==1 || (m>=24 && m<=27);
        beds::Bed bed{liquid?-1:129,unsigned(m),!(mask&1),fill};
        Quad q{};
        q.x0=float((idx%columns)*16);
        q.y0=float((idx/columns)*16);
        q.x1=q.x0+16;
        q.y1=q.y0+(fill?15:16);
        rock::paint(q,clock,c,0,bed,{mask,(idx&1)!=0,!(mask&1),!(mask&4)},
            beds::shade(true,unsigned(idx&15),.55f,mask!=15),unsigned(idx&7));
        quads.push_back(q);
        images.push_back(image);
    }

    void compare(const uint8_t* data) const {
        unsigned opaque=0,blended=0,clear=0;
        for(int y=0;y<h;y++) for(int x=0;x<w;x++){
            const int idx=y/16*columns+x/16;
            std::array<int,4> expected{sky[0],sky[1],sky[2],255};
            const bool painted=idx<n && y>=quads[idx].y0 && y<quads[idx].y1;
            if(painted){
                const Quad& q=quads[idx];
                const float t=(float(y)+.5f-q.y0)/(q.y1-q.y0);
                const float tint[]={q.tr+(q.br-q.tr)*t,q.tg+(q.bg-q.tg)*t,q.tb+(q.bb-q.tb)*t};
                // The original row and column come from the chosen motif,
                // independently of the submitted normalized UVs.
                const int facing=idx<edges ? 0 : (idx-edges)/12;
                const int sourceX=facing==3 ? 15-x%16 : x%16;
                const int sourceY=idx>=rock::sprites && idx<edges ?
                    int(.05f+t*((idx-rock::sprites+1)*16.f/15.f-.1f)) :
                    facing==1 ? 15-y%16 : y%16;
                if(idx>=lights && y%16>=rock::strip) throw std::runtime_error("escaped light strip");
                const int offset=idx<lights ? rock::pixelIndex(images[idx],sourceX,sourceY) :
                    4*((rock::cutsEnd+y%16)*rock::width+(idx-lights)*16+x%16);
                const float alpha=page[offset+3]*(q.ta+(q.ba-q.ta)*t);
                if(alpha==255)++opaque; else ++blended;
                for(int channel=0;channel<3;channel++){
                    const float v=page[offset+channel]*tint[channel];
                    expected[channel]=int(std::lround((v*alpha+sky[channel]*(255-alpha))/255.f));
                }
            } else ++clear;
            for(int ch=0;ch<4;ch++){
                const int actual=data[4*(y*w+x)+ch];
                // A UNORM implementation may round before blending. Alpha
                // and unpainted pixels must remain exact.
                const int tolerance=ch==3 || !painted ? 0 : 1;
                if(std::abs(actual-expected[ch])>tolerance){
                    std::fprintf(stderr,"pixel mismatch at %d,%d quad %d channel %d: got %d expected %d\n",
                        x,y,idx,ch,actual,expected[ch]);
                    throw std::runtime_error("LUMEN material readback mismatch");
                }
            }
        }
        if(!opaque || !blended || !clear)throw std::runtime_error("missing coverage");
        std::printf("LUMEN_MATERIAL_PASS %d motifs, 15 fills, 48 wet interfaces, 28 river and CRB1 accents, %u opaque + %u blended + %u clear pixels\n",
            rock::sprites,opaque,blended,clear);
    }
};

struct Texture { VkImage image{}; VkDeviceMemory memory{}; VkImageView view{}; };
template<uint32_t Width=w,uint32_t Height=h,uint32_t Slots=n>
struct Probe {
    static constexpr uint32_t w=Width,h=Height;
    static constexpr VkDeviceSize readback=vertices+Slots*sizeof(Quad);
    static constexpr VkDeviceSize total=readback+w*h*4;
    static_assert(readback%4==0 && w<2048 && h<2048);
    uint32_t submitted=0;
    VkInstance instance{};
    VkPhysicalDevice cpu{};
    uint32_t family{};
    VkDevice device{};
    VkQueue queue{};
    VkCommandPool pool{};
    VkFence fence{};
    VkBuffer buffer{};
    VkDeviceMemory host{};
    void* mapped{};
    Texture atlas{}, target{};
    VkSampler sampler{};
    VkRenderPass pass{};
    VkFramebuffer framebuffer{};
    VkDescriptorPool descriptors{};
    VkDescriptorSetLayout setLayout{};
    VkDescriptorSet set{};
    VkPipelineLayout layout{};
    VkPipeline pipeline{};
    VkShaderModule vert{},frag{};

    ~Probe() {
        if(device){
            vkDeviceWaitIdle(device);
            if(fence)vkDestroyFence(device,fence,nullptr);
            if(pool)vkDestroyCommandPool(device,pool,nullptr);
            if(pipeline)vkDestroyPipeline(device,pipeline,nullptr);
            if(vert)vkDestroyShaderModule(device,vert,nullptr);
            if(frag)vkDestroyShaderModule(device,frag,nullptr);
            if(layout)vkDestroyPipelineLayout(device,layout,nullptr);
            if(descriptors)vkDestroyDescriptorPool(device,descriptors,nullptr);
            if(setLayout)vkDestroyDescriptorSetLayout(device,setLayout,nullptr);
            if(framebuffer)vkDestroyFramebuffer(device,framebuffer,nullptr);
            if(pass)vkDestroyRenderPass(device,pass,nullptr);
            if(sampler)vkDestroySampler(device,sampler,nullptr);
            for(auto t:{atlas,target}){
                if(t.view)vkDestroyImageView(device,t.view,nullptr);
                if(t.image)vkDestroyImage(device,t.image,nullptr);
                if(t.memory)vkFreeMemory(device,t.memory,nullptr);
            }
            if(mapped)vkUnmapMemory(device,host);
            if(buffer)vkDestroyBuffer(device,buffer,nullptr);
            if(host)vkFreeMemory(device,host,nullptr);
            vkDestroyDevice(device,nullptr);
        }
        if(instance)vkDestroyInstance(instance,nullptr);
    }
    void init(){
        VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
        app.pApplicationName="Vesperwake offscreen material verification";
        app.apiVersion=VK_API_VERSION_1_1;
        VkInstanceCreateInfo info{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
        info.pApplicationInfo=&app;
        check(vkCreateInstance(&info,nullptr,&instance),"instance");
        uint32_t count=0;
        check(vkEnumeratePhysicalDevices(instance,&count,nullptr),"count devices");
        std::vector<VkPhysicalDevice> devices(count);
        check(vkEnumeratePhysicalDevices(instance,&count,devices.data()),"enumerate devices");
        for(auto dev:devices){
            VkPhysicalDeviceProperties props{};
            vkGetPhysicalDeviceProperties(dev,&props);
            if(props.deviceType!=VK_PHYSICAL_DEVICE_TYPE_CPU || props.apiVersion<VK_API_VERSION_1_1)continue;
            vkGetPhysicalDeviceQueueFamilyProperties(dev,&count,nullptr);
            std::vector<VkQueueFamilyProperties> families(count);
            vkGetPhysicalDeviceQueueFamilyProperties(dev,&count,families.data());
            for(family=0;family<count;family++)if(families[family].queueFlags&VK_QUEUE_GRAPHICS_BIT)break;
            if(family==count)continue;
            cpu=dev;
            std::printf("Offscreen CPU Vulkan on %s\n",props.deviceName);
            break;
        }
        if(!cpu)throw std::runtime_error("no CPU Vulkan 1.1 graphics queue");
        const float priority=1;
        VkDeviceQueueCreateInfo qc{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,nullptr,0,family,1,&priority};
        VkDeviceCreateInfo dc{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,nullptr,0,1,&qc};
        check(vkCreateDevice(cpu,&dc,nullptr,&device),"CPU device");
        vkGetDeviceQueue(device,family,0,&queue);
    }
    void allocate(VkMemoryRequirements req,VkMemoryPropertyFlags flags,VkDeviceMemory* out){
        VkPhysicalDeviceMemoryProperties types{};
        vkGetPhysicalDeviceMemoryProperties(cpu,&types);
        for(uint32_t i=0;i<types.memoryTypeCount;++i){
            if(!(req.memoryTypeBits&(1u<<i)) || (types.memoryTypes[i].propertyFlags&flags)!=flags)continue;
            VkMemoryAllocateInfo ai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,nullptr,req.size,i};
            check(vkAllocateMemory(device,&ai,nullptr,out),"memory");
            return;
        }
        throw std::runtime_error("no compatible memory");
    }
    void image(Texture& texture,VkExtent3D extent,VkImageUsageFlags usage){
        VkImageCreateInfo ci{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO,nullptr,0,VK_IMAGE_TYPE_2D,rgba,
            extent,1,1,VK_SAMPLE_COUNT_1_BIT,VK_IMAGE_TILING_OPTIMAL,usage,VK_SHARING_MODE_EXCLUSIVE};
        check(vkCreateImage(device,&ci,nullptr,&texture.image),"image");
        VkMemoryRequirements req{};
        vkGetImageMemoryRequirements(device,texture.image,&req);
        allocate(req,VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT,&texture.memory);
        check(vkBindImageMemory(device,texture.image,texture.memory,0),"image memory");
        VkImageViewCreateInfo vi{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO,nullptr,0,texture.image,
            VK_IMAGE_VIEW_TYPE_2D,rgba,{},color};
        check(vkCreateImageView(device,&vi,nullptr,&texture.view),"image view");
    }
    void resources(const Fixture& fixture){
        if(fixture.quads.size()>Slots)throw std::runtime_error("panorama exceeds probe capacity");
        submitted=uint32_t(fixture.quads.size());
        image(atlas,{rock::width,rock::height,1},VK_IMAGE_USAGE_SAMPLED_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT);
        image(target,{w,h,1},VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT);
        VkBufferCreateInfo bc{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO,nullptr,0,total,
            VK_BUFFER_USAGE_VERTEX_BUFFER_BIT|VK_BUFFER_USAGE_TRANSFER_SRC_BIT|VK_BUFFER_USAGE_TRANSFER_DST_BIT};
        check(vkCreateBuffer(device,&bc,nullptr,&buffer),"buffer");
        VkMemoryRequirements req{};
        vkGetBufferMemoryRequirements(device,buffer,&req);
        allocate(req,VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT|VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,&host);
        check(vkBindBufferMemory(device,buffer,host,0),"bind host memory");
        check(vkMapMemory(device,host,0,total,0,&mapped),"map");
        std::memcpy(mapped,fixture.page.data(),vertices);
        std::memcpy(static_cast<uint8_t*>(mapped)+vertices,fixture.quads.data(),submitted*sizeof(Quad));
        VkSamplerCreateInfo sci{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
        sci.minFilter=sci.magFilter=VK_FILTER_NEAREST;
        sci.addressModeU=sci.addressModeV=sci.addressModeW=VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        check(vkCreateSampler(device,&sci,nullptr,&sampler),"sampler");
        // All four bindings are statically used by the shipped shader. Only
        // the terrain binding will be selected by the generated instances.
        constexpr auto type=VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
        VkDescriptorSetLayoutBinding bindings[4]{};
        for(unsigned i=0;i<4;i++) bindings[i]={i,type,1,VK_SHADER_STAGE_FRAGMENT_BIT,nullptr};
        VkDescriptorSetLayoutCreateInfo sl{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO,nullptr,0,4,bindings};
        check(vkCreateDescriptorSetLayout(device,&sl,nullptr,&setLayout),"set layout");
        VkDescriptorPoolSize ps{type,4};
        VkDescriptorPoolCreateInfo pi{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO,nullptr,0,1,1,&ps};
        check(vkCreateDescriptorPool(device,&pi,nullptr,&descriptors),"descriptor pool");
        VkDescriptorSetAllocateInfo si{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO,nullptr,descriptors,1,&setLayout};
        check(vkAllocateDescriptorSets(device,&si,&set),"descriptor set");
        VkDescriptorImageInfo tex{sampler,atlas.view,VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
        VkWriteDescriptorSet writes[4]{};
        for(unsigned i=0;i<4;i++)writes[i]={VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET,nullptr,set,i,0,1,type,&tex};
        vkUpdateDescriptorSets(device,4,writes,0,nullptr);
    }
    void graphics(){
        VkAttachmentDescription attachment{0,rgba,VK_SAMPLE_COUNT_1_BIT,VK_ATTACHMENT_LOAD_OP_CLEAR,
            VK_ATTACHMENT_STORE_OP_STORE,VK_ATTACHMENT_LOAD_OP_DONT_CARE,VK_ATTACHMENT_STORE_OP_DONT_CARE,
            VK_IMAGE_LAYOUT_UNDEFINED,VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
        VkAttachmentReference ref{0,VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
        VkSubpassDescription sub{0,VK_PIPELINE_BIND_POINT_GRAPHICS,0,nullptr,1,&ref};
        VkRenderPassCreateInfo ri{VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO,nullptr,0,1,&attachment,1,&sub};
        check(vkCreateRenderPass(device,&ri,nullptr,&pass),"render pass");
        VkFramebufferCreateInfo fi{VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO,nullptr,0,pass,1,&target.view,w,h,1};
        check(vkCreateFramebuffer(device,&fi,nullptr,&framebuffer),"framebuffer");
        VkPushConstantRange range{VK_SHADER_STAGE_VERTEX_BIT,0,32};
        VkPipelineLayoutCreateInfo li{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO,nullptr,0,1,&setLayout,1,&range};
        check(vkCreatePipelineLayout(device,&li,nullptr,&layout),"pipeline layout");
        using namespace eidolith::lumen;
        VkShaderModuleCreateInfo vs{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO,nullptr,0,kLumenQuadVertSpvSizeBytes,kLumenQuadVertSpv};
        VkShaderModuleCreateInfo fs{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO,nullptr,0,kLumenQuadFragSpvSizeBytes,kLumenQuadFragSpv};
        check(vkCreateShaderModule(device,&vs,nullptr,&vert),"LUMEN vertex shader");
        check(vkCreateShaderModule(device,&fs,nullptr,&frag),"LUMEN fragment shader");
        VkPipelineShaderStageCreateInfo stage[]={
            {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO,nullptr,0,VK_SHADER_STAGE_VERTEX_BIT,vert,"main"},
            {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO,nullptr,0,VK_SHADER_STAGE_FRAGMENT_BIT,frag,"main"}
        };
        constexpr VkFormat vec=VK_FORMAT_R32G32B32A32_SFLOAT;
        VkVertexInputBindingDescription binding{0,sizeof(Quad),VK_VERTEX_INPUT_RATE_INSTANCE};
        VkVertexInputAttributeDescription attrs[]={{0,0,vec,offsetof(Quad,x0)},{1,0,vec,offsetof(Quad,u0)},
            {2,0,vec,offsetof(Quad,tr)},{3,0,vec,offsetof(Quad,br)},{4,0,VK_FORMAT_R32_UINT,offsetof(Quad,flags)}};
        VkPipelineVertexInputStateCreateInfo input{VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO,
            nullptr,0,1,&binding,5,attrs};
        VkPipelineInputAssemblyStateCreateInfo assembly{VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO,
            nullptr,0,VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST};
        VkViewport vp{0,0,float(w),float(h),0,1};
        VkRect2D bounds{{0,0},{w,h}};
        VkPipelineViewportStateCreateInfo viewport{VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO,
            nullptr,0,1,&vp,1,&bounds};
        VkPipelineRasterizationStateCreateInfo raster{VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO};
        raster.lineWidth=1;
        VkPipelineMultisampleStateCreateInfo samples{VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO};
        samples.rasterizationSamples=VK_SAMPLE_COUNT_1_BIT;
        VkPipelineColorBlendAttachmentState blend{VK_TRUE,VK_BLEND_FACTOR_SRC_ALPHA,VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA,
            VK_BLEND_OP_ADD,VK_BLEND_FACTOR_ONE,VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA,VK_BLEND_OP_ADD,15};
        VkPipelineColorBlendStateCreateInfo colors{VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO};
        colors.attachmentCount=1;
        colors.pAttachments=&blend;
        VkGraphicsPipelineCreateInfo ci{VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO};
        ci.layout=layout;
        ci.stageCount=2; ci.pStages=stage;
        ci.pVertexInputState=&input; ci.pInputAssemblyState=&assembly; ci.pViewportState=&viewport;
        ci.pRasterizationState=&raster; ci.pMultisampleState=&samples; ci.pColorBlendState=&colors;
        ci.renderPass=pass;
        check(vkCreateGraphicsPipelines(device,VK_NULL_HANDLE,1,&ci,nullptr,&pipeline),"LUMEN pipeline");
    }
    void execute(){
        VkCommandPoolCreateInfo poolInfo{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,nullptr,0,family};
        check(vkCreateCommandPool(device,&poolInfo,nullptr,&pool),"command pool");
        VkCommandBuffer cmd{};
        VkCommandBufferAllocateInfo ai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,nullptr,pool,
            VK_COMMAND_BUFFER_LEVEL_PRIMARY,1};
        check(vkAllocateCommandBuffers(device,&ai,&cmd),"command buffer");
        VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        check(vkBeginCommandBuffer(cmd,&bi),"begin");
        auto barrier=[&](VkImage im,VkImageLayout from,VkImageLayout to,VkAccessFlags src,VkAccessFlags dst,
                        VkPipelineStageFlags before,VkPipelineStageFlags after) {
            VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER,nullptr,src,dst,from,to,
                VK_QUEUE_FAMILY_IGNORED,VK_QUEUE_FAMILY_IGNORED,im,color};
            vkCmdPipelineBarrier(cmd,before,after,0,0,nullptr,0,nullptr,1,&b);
        };
        barrier(atlas.image,VK_IMAGE_LAYOUT_UNDEFINED,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,0,
            VK_ACCESS_TRANSFER_WRITE_BIT,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT);
        VkBufferImageCopy region{0,0,0,{VK_IMAGE_ASPECT_COLOR_BIT,0,0,1},{},{rock::width,rock::height,1}};
        vkCmdCopyBufferToImage(cmd,buffer,atlas.image,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&region);
        barrier(atlas.image,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
            VK_ACCESS_TRANSFER_WRITE_BIT,VK_ACCESS_SHADER_READ_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        VkClearValue clear{};
        for(int i=0;i<3;i++)clear.color.float32[i]=sky[i]/255.f;
        clear.color.float32[3]=1;
        VkRenderPassBeginInfo begin{VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO,nullptr,pass,framebuffer,{{0,0},{w,h}},1,&clear};
        vkCmdBeginRenderPass(cmd,&begin,VK_SUBPASS_CONTENTS_INLINE);
        vkCmdBindPipeline(cmd,VK_PIPELINE_BIND_POINT_GRAPHICS,pipeline);
        vkCmdBindVertexBuffers(cmd,0,1,&buffer,&vertices);
        vkCmdBindDescriptorSets(cmd,VK_PIPELINE_BIND_POINT_GRAPHICS,layout,0,1,&set,0,nullptr);
        const float push[]={float(w),float(h),0,0,1,0,0,1};
        vkCmdPushConstants(cmd,layout,VK_SHADER_STAGE_VERTEX_BIT,0,sizeof(push),push);
        vkCmdDraw(cmd,6,submitted,0,0);
        vkCmdEndRenderPass(cmd);
        barrier(target.image,VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
            VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,VK_ACCESS_TRANSFER_READ_BIT,VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
            VK_PIPELINE_STAGE_TRANSFER_BIT);
        region.bufferOffset=readback;
        region.imageExtent={w,h,1};
        vkCmdCopyImageToBuffer(cmd,target.image,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,buffer,1,&region);
        VkMemoryBarrier hostRead{VK_STRUCTURE_TYPE_MEMORY_BARRIER,nullptr,VK_ACCESS_TRANSFER_WRITE_BIT,VK_ACCESS_HOST_READ_BIT};
        vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_HOST_BIT,0,1,&hostRead,0,nullptr,0,nullptr);
        check(vkEndCommandBuffer(cmd),"end");
        VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        check(vkCreateFence(device,&fi,nullptr,&fence),"fence");
        VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO,nullptr,0,nullptr,nullptr,1,&cmd};
        check(vkQueueSubmit(queue,1,&submit,fence),"submit");
        check(vkWaitForFences(device,1,&fence,VK_TRUE,10000000000ull),"wait");
    }
};

// Exercise both panoramic regions against the shipped vertex and fragment
// shaders at center screen. Neither sky needs a new sampler or material.
void skyline(Fixture& fixture) {
    using namespace eidolith::lumen;
    constexpr int panel=400;
    static_assert(h>=2*panel && w==512);
    fixture.quads.clear();
    std::array<Quad,kVistaBudget> rows{};
    for(int i=0;i<2;++i) {
        const float top=float(i*panel);
        const uint32_t a=i ? 0xff873e60 : 0xff195288;
        const uint32_t b=i ? 0xffffb757 : 0xffadf1f3;
        using vitrial::channel;
        fixture.quads.push_back({0,top,w,top+280,0,0,0,0,channel(a,16),channel(a,8),channel(a,0),1,
                                 channel(b,16),channel(b,8),channel(b,0),1,0});
        const Quad cmd{i ? -1.f/.012f : 0.f,280,14,0,.7f,0,float(4+i),0,0,0,0,0,0,0,1,1,kVistaCommand};
        const auto count=drawVitrial(cmd,rows.data(),kVistaBudget,w,panel);
        if(!count || count>=kVistaBudget) throw std::runtime_error("invalid panorama count");
        for(unsigned j=0;j<count;++j) {
            auto q=rows[j];
            q.y0+=top;
            q.y1+=top;
            fixture.quads.push_back(q);
        }
    }
    if(fixture.quads.size()>n) throw std::runtime_error("panoramas exceed readback size");
}

void verifySkyline(const uint8_t* data) {
    auto pixel=[&](int x,int y){return data+4*(y*w+x);};
    // A hanging snowfield, the shaded face of its ridge and the dark
    // foothill below it. Compare contrast so UNORM rounding can vary.
    const auto snow=pixel(180,155);
    const auto lee=pixel(192,155);
    const auto low=pixel(180,235);
    if(snow[1]<=lee[1]+80 || snow[2]<222 || lee[2]<=lee[0]+42 || low[1]>=lee[1])
        throw std::runtime_error("missing glacial face, shelf or foothill");
    const auto gap=pixel(256,606);
    const auto arch=pixel(256,588);
    const auto west=pixel(206,606);
    const auto east=pixel(306,606);
    if(gap[1]<=arch[1]+15 || gap[1]<=east[1]+20 || gap[1]<=west[1]+15)
        throw std::runtime_error("sandstone window is filled or missing");
    std::printf("LUMEN_SKYLINE_PASS 2 regions, glacial shelf and sandstone opening\n");
}

// Render one four-panel contact sheet from command 11. This exercises the
// shipped Vulkan pipeline on the CPU. It does not measure gameplay FPS or
// substitute for an Android capture. Each panorama uses a full 640x580
// camera, with only its upper 336 rows selected for the comparison.
int vistaTier(const char* tier,const char* path,bool caves,int atlas=-1,int variant=0,bool weatherline=false) {
    using namespace eidolith::lumen;
    const unsigned cap=!std::strcmp(tier,"800")?800:!std::strcmp(tier,"1600")?1600:
        !std::strcmp(tier,"2048")?2048:!std::strcmp(tier,"4096")?4096:
        !std::strcmp(tier,"8192")?8192:0;
    if(!cap)throw std::runtime_error("expected 800, 1600, 2048, 4096 or 8192");
    constexpr unsigned wide=640,tall=336;
    using Sheet=Probe<2*wide,2*tall,(kVistaMaximum+1)*4>;
    constexpr unsigned upper[]={0xff473662,0xff173059,0xff195288,0xff873e60};
    constexpr unsigned lower[]={0xffffc572,0xff95d8b5,0xffadf1f3,0xffffb757};
    // Two seeds separated by 85 keep the skyline's site projection fixed.
    // The third pass is the first seed at night in a heavy storm.
    constexpr unsigned otherSky[]={0xff282048,0xff274977,0xff100d2b,0xff125378};
    constexpr unsigned otherLand[]={0xffd39386,0xffa1e2dc,0xff37698a,0xff89f1e3};
    constexpr unsigned dusk[]={0xffb76c74,0xff567993,0xff476494,0xffb75656};
    constexpr unsigned otherDusk[]={0xffd39386,0xffa370a5,0xff37698a,0xff485aa2};
    constexpr int otherStyles[]={0,1,7,8};
    // Weather comparisons hold daylight and camera fixed. The shore
    // sheet includes the wetland fallback, salt piers and the alternate
    // Windgrass and Sunscar skylines. Keep both passes on the real draw.
    constexpr int shoreStyles[]={0,8,2,5},shorePalette[]={0,3,0,3};
    constexpr float hillsEyes[]={68.f,181.f,-177.f,-42.f};
    constexpr float shoreEyes[]={181.f,17.f,68.f,-108.f};
    const bool storm=!weatherline && variant==2;
    const bool shore=weatherline && atlas==1;
    const float seed=(weatherline?shore:variant==1)?223.f:138.f;
    const float day=storm?.12f:.65f;
    const float rain=weatherline?(variant?1.f:0.f):(storm?.85f:.1f);
    const float tick=weatherline && variant==2 ? 203.f : 145.f;
    Fixture fixture;
    fixture.quads.clear();
    std::vector<Quad> rows(cap);
    for(int i=0;i<4;++i) {
        using vitrial::channel;
        const auto region=shore?shoreStyles[i]:atlas==1?otherStyles[i]:(caves?10:2)+i;
        const bool enclosed=atlas==1 && (region==0 || region==7);
        const bool outer=atlas==1 && (!weatherline || i<2);
        const int slot=shore?shorePalette[i]:i;
        const auto clearSky=outer?otherSky[slot]:upper[slot];
        const auto noon=outer?otherLand[slot]:lower[slot];
        const auto land=storm?(atlas==1?otherDusk[i]:dusk[i]):noon;
        const auto a=enclosed?clearSky:vitrial::blend(storm?0xff090f30:clearSky,0xff171d3e,rain);
        const auto b=enclosed?land:vitrial::blend(land,0xff8faabb,rain);
        const float x=float(wide*(i%2)),y=float(tall*(i/2));
        fixture.quads.push_back({x,y,x+wide,y+327,0,0,0,0,channel(a,16),channel(a,8),channel(a,0),1,
                                 channel(b,16),channel(b,8),channel(b,0),1,0});
        const float eye=shore?shoreEyes[i]:weatherline?hillsEyes[i]:121.f;
        const Quad cmd{eye,327,20,tick,day,rain==1?1.f:0.f,float(region),seed,0,
                       .87f,.68f,.74f,rain,0,1,1,kVistaCommand};
        VistaStats stats{};
        const auto count=drawVitrial(cmd,rows.data(),cap,wide,580,{},&stats);
        if(!count || count>cap || count!=stats.emitted || stats.dropped || stats.deferred)
            throw std::runtime_error("incomplete vista");
        if(weatherline)std::printf("eye %.0f ",eye);
        std::printf("region %d attempted %u culled %u emitted %u\n",
                    region,stats.attempted,stats.culled,stats.emitted);
        for(unsigned j=0;j<count;++j) {
            auto q=rows[j];
            if(q.y0>=tall || q.y1<=0 || q.x0>=wide || q.x1<=0)continue;
            // Clip the four views before batching. Keep each vertical
            // gradient identical to the one in the uncropped scene.
            const float top=std::max(0.f,q.y0),bottom=std::min(float(tall),q.y1);
            const float start=(top-q.y0)/(q.y1-q.y0),end=(bottom-q.y0)/(q.y1-q.y0);
            auto trim=[&](float& from,float& to) {
                const float d=to-from;
                to=from+d*end;
                from+=d*start;
            };
            trim(q.tr,q.br);trim(q.tg,q.bg);trim(q.tb,q.bb);trim(q.ta,q.ba);
            q.x0=x+std::max(0.f,q.x0);q.x1=x+std::min(float(wide),q.x1);
            q.y0=y+top;q.y1=y+bottom;
            fixture.quads.push_back(q);
        }
    }
    Sheet probe;
    probe.init();
    probe.resources(fixture);
    probe.graphics();
    probe.execute();
    const auto pixels=static_cast<const uint8_t*>(probe.mapped)+Sheet::readback;
    std::ofstream file(path,std::ios::binary);
    file.exceptions(std::ios::failbit|std::ios::badbit);
    file<<"P6\n"<<Sheet::w<<" "<<Sheet::h<<"\n255\n";
    std::array<uint8_t,Sheet::w*3> row{};
    unsigned digest=2166136261u;
    for(unsigned y=0;y<Sheet::h;++y) {
        for(unsigned x=0;x<Sheet::w;++x) {
            const auto at=pixels+4*(y*Sheet::w+x);
            for(unsigned c=0;c<3;++c) {
                row[x*3+c]=at[c];
                digest=(digest^at[c])*16777619u;
            }
        }
        file.write(reinterpret_cast<const char*>(row.data()),row.size());
    }
    file.close();
    std::printf("LUMEN_VISTA_CAPTURE cap %u seed %.0f eye %s tick %.0f day %.2f rain %.2f "
                "instances %u draws 1 RGB digest %08x\n",cap,seed,weatherline?"per-region":"121",
                tick,day,rain,probe.submitted,digest);
    return 0;
}
} // namespace

int main(int argc,char** argv) try {
    if(argc==6 && !std::strcmp(argv[1],"--weatherline")) {
        const int atlas=!std::strcmp(argv[4],"hills")?0:!std::strcmp(argv[4],"shore")?1:-1;
        const int variant=!std::strcmp(argv[5],"clear")?0:!std::strcmp(argv[5],"rain")?1:
                          !std::strcmp(argv[5],"later")?2:-1;
        if(atlas<0 || variant<0)throw std::runtime_error("--weatherline CAP output.ppm hills|shore clear|rain|later");
        return vistaTier(argv[2],argv[3],false,atlas,variant,true);
    }
    if(argc==6 && !std::strcmp(argv[1],"--horizon")) {
        const int atlas=!std::strcmp(argv[4],"inland")?0:!std::strcmp(argv[4],"outer")?1:-1;
        const int variant=!std::strcmp(argv[5],"first")?0:!std::strcmp(argv[5],"second")?1:
                          !std::strcmp(argv[5],"storm")?2:-1;
        if(atlas<0 || variant<0)throw std::runtime_error("--horizon CAP output.ppm inland|outer first|second|storm");
        return vistaTier(argv[2],argv[3],false,atlas,variant);
    }
    if((argc==4 || (argc==5 && !std::strcmp(argv[4],"--grotto"))) && !std::strcmp(argv[1],"--vista-tier"))
        return vistaTier(argv[2],argv[3],argc==5);
    Fixture fixture;
    const bool panorama=argc==2 && std::strcmp(argv[1],"--skyline")==0;
    if(panorama) skyline(fixture);
    else if(argc==2 && std::strcmp(argv[1],"--wrong-uv")==0){
        fixture.quads[0].v0=0;
        fixture.quads[0].v1=.01f;
    } else if(argc!=1)throw std::runtime_error("usage: vulkan-lumen-materials [--wrong-uv | --skyline | --vista-tier CAP output.ppm [--grotto]]");
    Probe<> probe;
    probe.init();
    probe.resources(fixture);
    probe.graphics();
    probe.execute();
    const auto pixels=static_cast<const uint8_t*>(probe.mapped)+Probe<>::readback;
    if(panorama) verifySkyline(pixels);
    else fixture.compare(pixels);
    return 0;
} catch(const std::exception& e) {
    std::fprintf(stderr,"%s\n",e.what());
    return 1;
}
