// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <array>
#include <cstdint>
#include <cstring>
#include <vulkan/vulkan.h>

namespace eidolith::experimental::wsi {
enum class Capability { absent, offered, fault };

inline constexpr std::array instance_dependencies={
    VK_KHR_GET_PHYSICAL_DEVICE_PROPERTIES_2_EXTENSION_NAME,
    VK_KHR_GET_SURFACE_CAPABILITIES_2_EXTENSION_NAME,
    VK_EXT_SURFACE_MAINTENANCE_1_EXTENSION_NAME
};
inline constexpr std::array device_dependencies={
    VK_KHR_SWAPCHAIN_EXTENSION_NAME, VK_EXT_SWAPCHAIN_MAINTENANCE_1_EXTENSION_NAME
};

template<class Enumerate,std::size_t N>
Capability extensions(Enumerate enumerate,const std::array<const char*,N>& required) {
    // No retries or heap here. INCOMPLETE and contradictory driver replies
    // are probe failures rather than the absence of a device feature.
    std::array<VkExtensionProperties,256> properties{};
    std::uint32_t count=0;
    if(enumerate(&count,nullptr)!=VK_SUCCESS || count>properties.size()) return Capability::fault;
    if(!count) return Capability::absent;
    const auto bounded=count;
    if(enumerate(&count,properties.data())!=VK_SUCCESS || count>bounded) return Capability::fault;
    for(std::uint32_t i=0;i<count;++i)
        if(!std::memchr(properties[i].extensionName,0,VK_MAX_EXTENSION_NAME_SIZE)) return Capability::fault;
    for(const char* name:required) {
        bool found=false;
        for(std::uint32_t i=0;i<count;++i)
            found=found || std::strcmp(properties[i].extensionName,name)==0;
        if(!found) return Capability::absent;
    }
    return Capability::offered;
}

inline Capability instance_capability(PFN_vkEnumerateInstanceExtensionProperties enumerate) {
    if(!enumerate) return Capability::fault;
    return extensions([&](std::uint32_t* n,VkExtensionProperties* values) {
        return enumerate(nullptr,n,values);
    },instance_dependencies);
}

inline Capability device_capability(
    bool instance_dependencies_enabled,VkPhysicalDevice physical,
    PFN_vkEnumerateDeviceExtensionProperties enumerate,PFN_vkGetPhysicalDeviceFeatures2KHR get) {
    if(!instance_dependencies_enabled) return Capability::absent;
    if(!enumerate || !get || !physical) return Capability::fault;
    const auto names=extensions([&](std::uint32_t* n,VkExtensionProperties* values) {
        return enumerate(physical,nullptr,n,values);
    },device_dependencies);
    if(names!=Capability::offered) return names;
    VkPhysicalDeviceSwapchainMaintenance1FeaturesEXT maintenance{};
    maintenance.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SWAPCHAIN_MAINTENANCE_1_FEATURES_EXT;
    VkPhysicalDeviceFeatures2 feature{};
    feature.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
    feature.pNext=&maintenance;
    get(physical,&feature);
    if(maintenance.swapchainMaintenance1==VK_TRUE) return Capability::offered;
    return maintenance.swapchainMaintenance1==VK_FALSE ? Capability::absent : Capability::fault;
}

// Discovery alone is not enablement. The caller must include that device
// extension and this feature in VkDeviceCreateInfo and prove successful create.
inline VkPhysicalDeviceSwapchainMaintenance1FeaturesEXT enable_maintenance(Capability result) {
    VkPhysicalDeviceSwapchainMaintenance1FeaturesEXT features{};
    features.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SWAPCHAIN_MAINTENANCE_1_FEATURES_EXT;
    features.swapchainMaintenance1=result==Capability::offered ? VK_TRUE : VK_FALSE;
    return features;
}

// A frozen helper kept alive across vkQueuePresentKHR. Do not move/copy the
// chain while VkPresentInfoKHR points into it. Chaining is not proof of signal.
class PresentFenceChain final {
public:
    PresentFenceChain(bool device_enabled,VkFence unsignaled_fence):fence_(device_enabled ? unsignaled_fence : VK_NULL_HANDLE) {
        info_.sType=VK_STRUCTURE_TYPE_SWAPCHAIN_PRESENT_FENCE_INFO_EXT;
        info_.swapchainCount=1;
        info_.pFences=&fence_;
    }
    bool arm(VkPresentInfoKHR& submit) {
        if(armed_ || !fence_ || submit.sType!=VK_STRUCTURE_TYPE_PRESENT_INFO_KHR || submit.swapchainCount!=1 ||
           !submit.pSwapchains || !*submit.pSwapchains || !submit.pImageIndices) return false;
        info_.pNext=submit.pNext;
        submit.pNext=&info_;
        armed_=true;
        return true;
    }
    PresentFenceChain(const PresentFenceChain&)=delete;
    PresentFenceChain& operator=(const PresentFenceChain&)=delete;
private:
    VkFence fence_{};
    VkSwapchainPresentFenceInfoEXT info_{};
    bool armed_=false;
};

// Out-of-date/surface-lost requests still enqueue wait operations. In
// particular, success of the render fence alone cannot retire these calls.
// Other errors conservatively lack a completed-presentation guarantee.
constexpr bool enqueued_present_result(VkResult result) {
    return result==VK_SUCCESS || result==VK_SUBOPTIMAL_KHR ||
           result==VK_ERROR_OUT_OF_DATE_KHR || result==VK_ERROR_SURFACE_LOST_KHR;
}

enum class Retirement { waiting, retireable, quarantine };

template<std::size_t MaxImages,unsigned MaxRounds=8>
class RetirementProof final {
public:
    static_assert(MaxImages>0 && MaxRounds>0);
    struct Inputs {
        bool new_submissions_blocked{};
        bool surface_generation_sealed{};
        bool no_acquired_image_unaccounted_for{};
        VkFence last_render{}; // last queue submit on the existing single lane
        bool render_submitted{};
        bool any_present_attempted{};
        // Every unresolved presented image has one exact latest present fence.
        // Caller establishes prior per-image fence retirement before resetting
        // fences. No ownership proof may be replaced by a guessed fence.
        std::array<VkFence,MaxImages> presents{};
        std::size_t pending_presents{};
        bool explicit_present_fences_enabled{};
        bool every_present_accounted_for{};
    };

    // Collect a frozen snapshot, one generation at a time. No close/destruct
    // and no waiting in this class. Quarantine retains all real resources.
    RetirementProof(VkDevice device,PFN_vkGetFenceStatus status,const Inputs& input)
        :device_(device),status_(status) {
        if(!input.new_submissions_blocked || !input.surface_generation_sealed ||
           !input.no_acquired_image_unaccounted_for || input.pending_presents>MaxImages) return;
        if(input.render_submitted!=static_cast<bool>(input.last_render)) return;
        if((input.pending_presents && !input.any_present_attempted) ||
           (input.any_present_attempted &&
            (!input.explicit_present_fences_enabled || !input.every_present_accounted_for))) return;
        if(input.last_render) fences_[size_++]=input.last_render;
        for(std::size_t i=0;i<input.pending_presents;++i) {
            const auto f=input.presents[i];
            if(!f) return;
            for(std::size_t j=0;j<size_;++j) if(f==fences_[j]) return;
            fences_[size_++]=f;
        }
        if(size_==0) state_=Retirement::retireable;
        else if(device_ && status_) state_=Retirement::waiting;
    }

    Retirement step() {
        if(state_!=Retirement::waiting) return state_;
        bool pending=false;
        for(std::size_t i=0;i<size_;++i) {
            if(complete_[i]) continue;
            const auto result=status_(device_,fences_[i]);
            if(result==VK_SUCCESS) complete_[i]=true;
            else if(result==VK_NOT_READY) pending=true;
            else return state_=Retirement::quarantine;
        }
        if(!pending) return state_=Retirement::retireable;
        if(++rounds_>=MaxRounds) state_=Retirement::quarantine;
        return state_;
    }

    RetirementProof(const RetirementProof&)=delete;
    RetirementProof& operator=(const RetirementProof&)=delete;

private:
    VkDevice device_{};
    PFN_vkGetFenceStatus status_{};
    std::array<VkFence,MaxImages+1> fences_{};
    std::array<bool,MaxImages+1> complete_{};
    std::size_t size_=0;
    unsigned rounds_=0;
    Retirement state_=Retirement::quarantine;
};
}
