// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_ahb_rect_bootstrap_policy.hpp"
#include "eidolith_ahb_rect_worker_vk.hpp"
#include <array>
#include <cstring>
#include <memory>
#include <new>

namespace eidolith::ahb::rect_bootstrap {
// Diagnostic only. Keep owner alive until all dependent Worker/PinnedPipeline
// resources retire. On uncertain retirement quarantine the enclosing owner.
class ContextOwner final {
public:
    struct Capability {
        std::uint32_t loader{}, instance{}, physical{}, active{}, vendor{}, device{}, driver{}, family{};
        VkQueueFlags queueFlags{};
        Requirements requirements=Requirements::unavailable;
        bool ahbAndForeign=false;
    };
    ContextOwner()=default;
    ContextOwner(const ContextOwner&)=delete;
    ContextOwner& operator=(const ContextOwner&)=delete;
    ~ContextOwner() {
        if(context_.device)vkDestroyDevice(context_.device,nullptr);
        if(instance_)vkDestroyInstance(instance_,nullptr);
    }
    const rect_worker::Context& context() const noexcept { return context_; }
    const Capability& capability() const noexcept { return capability_; }
    static std::unique_ptr<ContextOwner> open(rect::Size size,VkResult& result) noexcept {
        result=VK_ERROR_INITIALIZATION_FAILED;
        if(!rect::valid(size)){result=VK_ERROR_FORMAT_NOT_SUPPORTED;return {};}
        auto owner=std::unique_ptr<ContextOwner>(new(std::nothrow) ContextOwner);
        if(!owner){result=VK_ERROR_OUT_OF_HOST_MEMORY;return {};}
        const auto enumerateVersion=reinterpret_cast<PFN_vkEnumerateInstanceVersion>(
            vkGetInstanceProcAddr(VK_NULL_HANDLE,"vkEnumerateInstanceVersion"));
        std::uint32_t loader{};
        if(!enumerateVersion){result=VK_ERROR_INCOMPATIBLE_DRIVER;return {};}
        result=enumerateVersion(&loader);
        if(result!=VK_SUCCESS)return {};
        if(!supports(loader,api(1,1))){result=VK_ERROR_INCOMPATIBLE_DRIVER;return {};}
        const auto instanceApi=capped(loader,api(1,3));
        VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
        app.pApplicationName="EIDOLITH AHB rectangular diagnostic";
        app.apiVersion=instanceApi;
        VkInstanceCreateInfo create{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};create.pApplicationInfo=&app;
        result=vkCreateInstance(&create,nullptr,&owner->instance_);
        if(result!=VK_SUCCESS)return {};
        const auto features=reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures2>(
            vkGetInstanceProcAddr(owner->instance_,"vkGetPhysicalDeviceFeatures2"));
        const auto format=reinterpret_cast<PFN_vkGetPhysicalDeviceImageFormatProperties2>(
            vkGetInstanceProcAddr(owner->instance_,"vkGetPhysicalDeviceImageFormatProperties2"));
        if(!features||!format){result=VK_ERROR_INITIALIZATION_FAILED;return {};}

        std::array<VkPhysicalDevice,MaxDevices> devices{};
        std::uint32_t count{};
        result=vkEnumeratePhysicalDevices(owner->instance_,&count,nullptr);
        if(result!=VK_SUCCESS)return {};
        if(!count||count>devices.size()){result=VK_ERROR_INITIALIZATION_FAILED;return {};}
        result=vkEnumeratePhysicalDevices(owner->instance_,&count,devices.data());
        if(result!=VK_SUCCESS)return {};
        if(!count||count>devices.size()){result=VK_ERROR_INITIALIZATION_FAILED;return {};}
        result=VK_ERROR_FEATURE_NOT_PRESENT;
        for(std::uint32_t i=0;i<count;++i) {
            const auto p=devices[i];
            VkPhysicalDeviceProperties props{};vkGetPhysicalDeviceProperties(p,&props);
            if(!supports(props.apiVersion,api(1,1)))continue;
            std::array<VkQueueFamilyProperties,MaxFamilies> families{};
            std::uint32_t familyCount{};vkGetPhysicalDeviceQueueFamilyProperties(p,&familyCount,nullptr);
            if(!familyCount||familyCount>families.size())continue;
            vkGetPhysicalDeviceQueueFamilyProperties(p,&familyCount,families.data());
            if(!familyCount||familyCount>families.size())continue;
            std::uint32_t family=0;
            for(;family<familyCount;++family)
                if(families[family].queueCount&&(families[family].queueFlags&VK_QUEUE_COMPUTE_BIT))break;
            if(family==familyCount)continue;
            std::array<VkExtensionProperties,MaxExtensions> extensionProps{};
            std::uint32_t extensionCount{};
            if(vkEnumerateDeviceExtensionProperties(p,nullptr,&extensionCount,nullptr)!=VK_SUCCESS||
               !extensionCount||extensionCount>extensionProps.size()) continue;
            if(vkEnumerateDeviceExtensionProperties(p,nullptr,&extensionCount,extensionProps.data())!=VK_SUCCESS||
               extensionCount>extensionProps.size()) continue;
            constexpr const char* ahb=VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME;
            constexpr const char* foreign=VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME;
            constexpr const char* m4=VK_KHR_MAINTENANCE_4_EXTENSION_NAME;
            const auto has=[&](const char* name) {
                for(std::uint32_t e=0;e<extensionCount;++e)
                    if(std::strcmp(extensionProps[e].extensionName,name)==0)return true;
                return false;
            };
            const bool hasAhb=has(ahb),hasForeign=has(foreign),hasM4=has(m4);
            if(!hasAhb||!hasForeign||(!hasM4&&capped(instanceApi,props.apiVersion)<api(1,3)))continue;
            // Core and KHR feature structs are aliases with the same sType.
            VkPhysicalDeviceMaintenance4Features supported{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_4_FEATURES};
            VkPhysicalDeviceFeatures2 featureChain{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2};
            featureChain.pNext=&supported;features(p,&featureChain);
            const auto mode=choose({instanceApi,props.apiVersion,hasAhb,hasForeign,true,hasM4,supported.maintenance4==VK_TRUE});
            if(mode==Requirements::unavailable)continue;
            const auto assessment=rect::inspect(format,p,size,true,true);
            if(assessment.status!=VK_SUCCESS){result=assessment.status;continue;}
            const float priority=1.f;
            VkDeviceQueueCreateInfo qc{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
            qc.queueFamilyIndex=family;qc.queueCount=1;qc.pQueuePriorities=&priority;
            const char* enable[]={ahb,foreign,m4};
            VkPhysicalDeviceMaintenance4Features enabling{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MAINTENANCE_4_FEATURES};
            enabling.maintenance4=VK_TRUE;
            VkDeviceCreateInfo dc{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
            dc.pNext=&enabling;dc.queueCreateInfoCount=1;dc.pQueueCreateInfos=&qc;
            dc.enabledExtensionCount=mode==Requirements::core13?2u:3u;dc.ppEnabledExtensionNames=enable;
            VkDevice device{};
            result=vkCreateDevice(p,&dc,nullptr,&device);
            if(result!=VK_SUCCESS)continue;
            const auto name=mode==Requirements::core13
                ?"vkGetDeviceImageMemoryRequirements":"vkGetDeviceImageMemoryRequirementsKHR";
            const auto req=reinterpret_cast<PFN_vkGetDeviceImageMemoryRequirements>(vkGetDeviceProcAddr(device,name));
            const auto exported=vkGetDeviceProcAddr(device,"vkGetMemoryAndroidHardwareBufferANDROID");
            VkQueue queue{};vkGetDeviceQueue(device,family,0,&queue);
            if(!req||!exported||!queue){vkDestroyDevice(device,nullptr);result=VK_ERROR_INITIALIZATION_FAILED;continue;}
            owner->context_={p,device,queue,family,true,format,req};
            owner->capability_={loader,instanceApi,props.apiVersion,capped(instanceApi,props.apiVersion),
                props.vendorID,props.deviceID,props.driverVersion,family,families[family].queueFlags,mode,true};
            result=VK_SUCCESS;return owner;
        }
        return {};
    }
private:
    VkInstance instance_{};
    rect_worker::Context context_{};
    Capability capability_{};
};
}
