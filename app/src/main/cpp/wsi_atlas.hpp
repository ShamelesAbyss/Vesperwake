#pragma once
#include <vulkan/vulkan.h>
#include "atlas_grid.hpp"
#include <cstdint>
#include <initializer_list>
#include <vector>

/** Optional 32x32 atlas. Commands and memory live on the one isolated WSI worker. */
struct Atlas {
    static constexpr uint32_t side = 32;
    static constexpr uint32_t bytes = side*side*4;
    VkImage image{};
    VkDeviceMemory imageMemory{};
    VkImageView view{};
    VkBuffer readback{};
    VkDeviceMemory readMemory{};
    VkDescriptorSetLayout descriptors{};
    VkDescriptorPool descriptorPool{};
    VkDescriptorSet set{};
    VkPipelineLayout layout{};
    VkShaderModule shader{};
    VkPipeline pipeline{};

    static uint32_t type(VkPhysicalDevice physical, uint32_t allowed, VkMemoryPropertyFlags required,
        VkMemoryPropertyFlags preferred) {
        VkPhysicalDeviceMemoryProperties memory{};
        vkGetPhysicalDeviceMemoryProperties(physical,&memory);
        for (auto flags : { required | preferred, required }) {
            for(uint32_t i=0;i<memory.memoryTypeCount;++i)
                if((allowed&(1u<<i)) && (memory.memoryTypes[i].propertyFlags&flags)==flags) return i;
        }
        return UINT32_MAX;
    }
    bool setup(VkPhysicalDevice physical,VkDevice dev,VkFormat target,const std::vector<uint32_t>& words,
               void (*verify)(VkResult,const char*)) {
        VkFormatProperties src{}, dst{};
        vkGetPhysicalDeviceFormatProperties(physical,VK_FORMAT_R8G8B8A8_UNORM,&src);
        vkGetPhysicalDeviceFormatProperties(physical,target,&dst);
        if ((src.optimalTilingFeatures&(VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT|VK_FORMAT_FEATURE_BLIT_SRC_BIT)) !=
            (VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT|VK_FORMAT_FEATURE_BLIT_SRC_BIT) ||
            !(dst.optimalTilingFeatures&VK_FORMAT_FEATURE_BLIT_DST_BIT)) return false;
        VkPhysicalDeviceProperties caps{};
        vkGetPhysicalDeviceProperties(physical,&caps);
        if(caps.limits.maxImageDimension2D<side || caps.limits.maxComputeWorkGroupInvocations<64 ||
           caps.limits.maxComputeWorkGroupSize[0]<8 || caps.limits.maxComputeWorkGroupSize[1]<8) return false;

        VkImageCreateInfo im{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        im.imageType=VK_IMAGE_TYPE_2D; im.format=VK_FORMAT_R8G8B8A8_UNORM; im.extent={side,side,1};
        im.mipLevels=1; im.arrayLayers=1; im.samples=VK_SAMPLE_COUNT_1_BIT;
        im.tiling=VK_IMAGE_TILING_OPTIMAL;
        im.usage=VK_IMAGE_USAGE_STORAGE_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT; im.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        im.initialLayout=VK_IMAGE_LAYOUT_UNDEFINED;
        verify(vkCreateImage(dev,&im,nullptr,&image),"Atlas image");
        VkMemoryRequirements needed{};
        vkGetImageMemoryRequirements(dev,image,&needed);
        VkMemoryAllocateInfo memory{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        memory.allocationSize=needed.size;
        memory.memoryTypeIndex=type(physical,needed.memoryTypeBits,0,VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if(memory.memoryTypeIndex==UINT32_MAX || needed.size>4*1024*1024) return false;
        verify(vkAllocateMemory(dev,&memory,nullptr,&imageMemory),"Atlas image memory");
        verify(vkBindImageMemory(dev,image,imageMemory,0),"Bind atlas");
        VkImageViewCreateInfo v{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        v.image=image; v.viewType=VK_IMAGE_VIEW_TYPE_2D; v.format=im.format;
        v.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
        verify(vkCreateImageView(dev,&v,nullptr,&view),"Atlas image view");

        VkBufferCreateInfo b{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        b.size=bytes; b.usage=VK_BUFFER_USAGE_TRANSFER_DST_BIT; b.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        verify(vkCreateBuffer(dev,&b,nullptr,&readback),"Atlas readback buffer");
        vkGetBufferMemoryRequirements(dev,readback,&needed);
        memory.allocationSize=needed.size;
        memory.memoryTypeIndex=type(physical,needed.memoryTypeBits,
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT|VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,0);
        if(memory.memoryTypeIndex==UINT32_MAX || needed.size>4*1024*1024) return false;
        verify(vkAllocateMemory(dev,&memory,nullptr,&readMemory),"Atlas readback memory");
        verify(vkBindBufferMemory(dev,readback,readMemory,0),"Bind atlas readback");

        VkDescriptorSetLayoutBinding bind{};
        bind.binding=0; bind.descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_IMAGE; bind.descriptorCount=1; bind.stageFlags=VK_SHADER_STAGE_COMPUTE_BIT;
        VkDescriptorSetLayoutCreateInfo d{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        d.bindingCount=1; d.pBindings=&bind;
        verify(vkCreateDescriptorSetLayout(dev,&d,nullptr,&descriptors),"Atlas descriptor layout");
        VkDescriptorPoolSize poolSize{VK_DESCRIPTOR_TYPE_STORAGE_IMAGE,1};
        VkDescriptorPoolCreateInfo pi{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        pi.maxSets=1; pi.poolSizeCount=1; pi.pPoolSizes=&poolSize;
        verify(vkCreateDescriptorPool(dev,&pi,nullptr,&descriptorPool),"Atlas descriptor pool");
        VkDescriptorSetAllocateInfo alloc{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
        alloc.descriptorPool=descriptorPool; alloc.descriptorSetCount=1; alloc.pSetLayouts=&descriptors;
        verify(vkAllocateDescriptorSets(dev,&alloc,&set),"Atlas descriptor allocation");
        VkDescriptorImageInfo targetImage{}; targetImage.imageView=view; targetImage.imageLayout=VK_IMAGE_LAYOUT_GENERAL;
        VkWriteDescriptorSet write{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
        write.dstSet=set; write.dstBinding=0; write.descriptorCount=1;
        write.descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_IMAGE; write.pImageInfo=&targetImage;
        vkUpdateDescriptorSets(dev,1,&write,0,nullptr);

        VkPushConstantRange push{VK_SHADER_STAGE_COMPUTE_BIT,0,vesper::atlas::PushBytes};
        VkPipelineLayoutCreateInfo pl{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        pl.setLayoutCount=1; pl.pSetLayouts=&descriptors; pl.pushConstantRangeCount=1; pl.pPushConstantRanges=&push;
        verify(vkCreatePipelineLayout(dev,&pl,nullptr,&layout),"Atlas pipeline layout");
        VkShaderModuleCreateInfo sh{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        sh.codeSize=words.size()*sizeof(uint32_t); sh.pCode=words.data();
        verify(vkCreateShaderModule(dev,&sh,nullptr,&shader),"Atlas SPIR-V");
        VkComputePipelineCreateInfo pipelineInfo{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        pipelineInfo.stage={VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO};
        pipelineInfo.stage.stage=VK_SHADER_STAGE_COMPUTE_BIT; pipelineInfo.stage.module=shader;
        pipelineInfo.stage.pName="main"; pipelineInfo.layout=layout;
        verify(vkCreateComputePipelines(dev,VK_NULL_HANDLE,1,&pipelineInfo,nullptr,&pipeline),"Atlas compute pipeline");
        return true;
    }

    void record(VkCommandBuffer cmd,VkImage swap,VkExtent2D extent,
                const vesper::atlas::PushRows& rows, bool captureProof = true) const {
        const VkImageSubresourceRange color{VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
        auto barrier=[&](VkImage target,VkImageLayout before,VkImageLayout after,VkAccessFlags from,VkAccessFlags to,
                         VkPipelineStageFlags source,VkPipelineStageFlags dest) {
            VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
            b.srcAccessMask=from; b.dstAccessMask=to; b.oldLayout=before; b.newLayout=after;
            b.srcQueueFamilyIndex=b.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED; b.image=target; b.subresourceRange=color;
            vkCmdPipelineBarrier(cmd,source,dest,0,0,nullptr,0,nullptr,1,&b);
        };
        barrier(image,VK_IMAGE_LAYOUT_UNDEFINED,VK_IMAGE_LAYOUT_GENERAL,0,VK_ACCESS_SHADER_WRITE_BIT,
                VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
        vkCmdBindPipeline(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,pipeline);
        vkCmdBindDescriptorSets(cmd,VK_PIPELINE_BIND_POINT_COMPUTE,layout,0,1,&set,0,nullptr);
        vkCmdPushConstants(cmd,layout,VK_SHADER_STAGE_COMPUTE_BIT,0,vesper::atlas::PushBytes,
                           rows.data());
        vkCmdDispatch(cmd,4,4,1);
        barrier(image,VK_IMAGE_LAYOUT_GENERAL,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,VK_ACCESS_SHADER_WRITE_BIT,VK_ACCESS_TRANSFER_READ_BIT,
                VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT);
        // Proof and timing use the same shader and visible blit. Timing does
        // not record a copy to host memory or a host-read dependency.
        if (captureProof) {
            VkBufferImageCopy copy{};
            copy.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1}; copy.imageExtent={side,side,1};
            vkCmdCopyImageToBuffer(cmd,image,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,readback,1,&copy);
            VkBufferMemoryBarrier host{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};
            host.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT; host.dstAccessMask=VK_ACCESS_HOST_READ_BIT;
            host.srcQueueFamilyIndex=host.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED; host.buffer=readback; host.size=bytes;
            vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_HOST_BIT,0,0,nullptr,1,&host,0,nullptr);
        }
        barrier(swap,VK_IMAGE_LAYOUT_UNDEFINED,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,0,VK_ACCESS_TRANSFER_WRITE_BIT,
                VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT);
        VkImageBlit blit{};
        blit.srcSubresource=blit.dstSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1};
        blit.srcOffsets[1]={side,side,1};
        blit.dstOffsets[1]={static_cast<int32_t>(extent.width),static_cast<int32_t>(extent.height),1};
        vkCmdBlitImage(cmd,image,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,swap,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&blit,VK_FILTER_NEAREST);
        barrier(swap,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,VK_ACCESS_TRANSFER_WRITE_BIT,0,
                VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT);
    }
    void release(VkDevice dev) noexcept {
        if(pipeline) vkDestroyPipeline(dev,pipeline,nullptr);
        if(layout) vkDestroyPipelineLayout(dev,layout,nullptr);
        if(descriptorPool) vkDestroyDescriptorPool(dev,descriptorPool,nullptr);
        if(descriptors) vkDestroyDescriptorSetLayout(dev,descriptors,nullptr);
        if(shader) vkDestroyShaderModule(dev,shader,nullptr);
        if(view) vkDestroyImageView(dev,view,nullptr);
        if(image) vkDestroyImage(dev,image,nullptr);
        if(imageMemory) vkFreeMemory(dev,imageMemory,nullptr);
        if(readback) vkDestroyBuffer(dev,readback,nullptr);
        if(readMemory) vkFreeMemory(dev,readMemory,nullptr);
    }
};
