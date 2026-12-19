// SPDX-License-Identifier: Apache-2.0
#ifndef VK_USE_PLATFORM_ANDROID_KHR
#define VK_USE_PLATFORM_ANDROID_KHR 1
#endif
#include "eidolith_ahb_pair_bridge_owner.hpp"
#include "eidolith_ahb_rect_bootstrap_vk.hpp"
#include "eidolith_surface_canonical_spirv.hpp"
#include <array>
#include <memory>
#include <new>
#include <utility>

namespace eidolith::ahb::pair_bridge {
namespace {
class CanonicalOwner final : public PinnedOwner {
    std::unique_ptr<rect_bootstrap::ContextOwner> device_;
    rect_worker::PinnedPipeline pipeline_{};
public:
    explicit CanonicalOwner(std::unique_ptr<rect_bootstrap::ContextOwner> d) noexcept:device_(std::move(d)){}
    ~CanonicalOwner() override {
        const auto d=device_->context().device;
        if(pipeline_.pipeline) vkDestroyPipeline(d,pipeline_.pipeline,nullptr);
        if(pipeline_.layout) vkDestroyPipelineLayout(d,pipeline_.layout,nullptr);
        if(pipeline_.set) vkDestroyDescriptorSetLayout(d,pipeline_.set,nullptr);
        // ContextOwner now destroys device+instance. Worker has already retired.
    }
    rect_worker::Context context() const noexcept override {return device_->context();}
    rect_worker::PinnedPipeline pipeline() const noexcept override {return pipeline_;}
    VkResult prepare() noexcept {
        const auto c=context();
        VkPhysicalDeviceProperties props{};
        vkGetPhysicalDeviceProperties(c.physical,&props);
        if(props.limits.maxPerStageDescriptorStorageBuffers<3||props.limits.maxDescriptorSetStorageBuffers<3||
           props.limits.maxComputeWorkGroupInvocations<64||props.limits.maxComputeWorkGroupSize[0]<8||
           props.limits.maxComputeWorkGroupSize[1]<8)
            return VK_ERROR_FEATURE_NOT_PRESENT;
        std::array<VkDescriptorSetLayoutBinding,3> bindings{};
        for(std::uint32_t i=0;i<bindings.size();++i)
            bindings[i]={i,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr};
        VkDescriptorSetLayoutCreateInfo set{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        set.bindingCount=static_cast<std::uint32_t>(bindings.size());set.pBindings=bindings.data();
        auto r=vkCreateDescriptorSetLayout(c.device,&set,nullptr,&pipeline_.set);
        if(r!=VK_SUCCESS)return r;
        VkPipelineLayoutCreateInfo layout{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        layout.setLayoutCount=1;layout.pSetLayouts=&pipeline_.set;
        r=vkCreatePipelineLayout(c.device,&layout,nullptr,&pipeline_.layout);
        if(r!=VK_SUCCESS)return r;
        static_assert(sizeof(canonicalSpirv)>5*sizeof(std::uint32_t)&&canonicalSpirv[0]==0x07230203u&&
                      canonicalSpirv[1]==0x00010300u,"expected Vulkan 1.1 compatible SPIR-V 1.3");
        VkShaderModuleCreateInfo shader{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        shader.codeSize=sizeof(canonicalSpirv);shader.pCode=canonicalSpirv;
        VkShaderModule module{};
        r=vkCreateShaderModule(c.device,&shader,nullptr,&module);
        if(r!=VK_SUCCESS)return r;
        VkComputePipelineCreateInfo compute{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        compute.stage.sType=VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        compute.stage.stage=VK_SHADER_STAGE_COMPUTE_BIT;compute.stage.module=module;
        compute.stage.pName="main";compute.layout=pipeline_.layout;compute.basePipelineIndex=-1;
        r=vkCreateComputePipelines(c.device,VK_NULL_HANDLE,1,&compute,nullptr,&pipeline_.pipeline);
        vkDestroyShaderModule(c.device,module,nullptr);
        return r;
    }
};
}

std::unique_ptr<PinnedOwner> openPinnedOwner(rect::Size size,VkResult& result) {
    auto device=rect_bootstrap::ContextOwner::open(size,result);
    if(!device)return {};
    auto owner=std::unique_ptr<CanonicalOwner>(new(std::nothrow) CanonicalOwner(std::move(device)));
    if(!owner) {result=VK_ERROR_OUT_OF_HOST_MEMORY;return {};}
    result=owner->prepare();
    if(result!=VK_SUCCESS)return {};
    return owner;
}
}
