// SPDX-License-Identifier: Apache-2.0
#include "../engine/eidolith-experiments/wsi_retirement.hpp"
#include <cassert>
#include <cstdio>

using namespace eidolith::experimental::wsi;
using Pool=RetirementProof<3,3>;
enum class Probe { available, absent, error, too_many, malformed, feature_absent };
Probe mode=Probe::available;
unsigned feature_reads=0, reads=0;
VkResult gpu[4]{};
VkDevice device=reinterpret_cast<VkDevice>(1);
VkPhysicalDevice physical=reinterpret_cast<VkPhysicalDevice>(2);
VkFence fence(unsigned index) {
#if VK_USE_64_BIT_PTR_DEFINES
    return reinterpret_cast<VkFence>(static_cast<std::uintptr_t>(index));
#else
    return static_cast<VkFence>(index);
#endif
}
template<std::size_t N>
VkResult fakeExt(const std::array<const char*,N>& names,std::uint32_t *count,VkExtensionProperties* values) {
    if(!values) { *count=(mode==Probe::too_many ? 257 : N); return VK_SUCCESS; }
    if(mode==Probe::error) return VK_INCOMPLETE;
    for(std::size_t i=0;i<N;++i) {
        std::strcpy(values[i].extensionName,names[i]);
        if(mode==Probe::malformed) std::memset(values[i].extensionName,'x',VK_MAX_EXTENSION_NAME_SIZE);
    }
    if(mode==Probe::absent) *count=N-1;
    return VK_SUCCESS;
}
VKAPI_ATTR VkResult VKAPI_CALL instance(const char*,std::uint32_t* n,VkExtensionProperties* values) {
    return fakeExt(instance_dependencies,n,values);
}
VKAPI_ATTR VkResult VKAPI_CALL dev(VkPhysicalDevice,const char*,std::uint32_t* n,VkExtensionProperties* values) {
    return fakeExt(device_dependencies,n,values);
}
VKAPI_ATTR void VKAPI_CALL features(VkPhysicalDevice,VkPhysicalDeviceFeatures2* payload) {
    ++feature_reads;
    assert(payload->sType==VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2);
    auto* f=static_cast<VkPhysicalDeviceSwapchainMaintenance1FeaturesEXT*>(payload->pNext);
    assert(f->sType==VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SWAPCHAIN_MAINTENANCE_1_FEATURES_EXT);
    f->swapchainMaintenance1=(mode==Probe::feature_absent ? VK_FALSE : VK_TRUE);
}
VKAPI_ATTR VkResult VKAPI_CALL checkFence(VkDevice,VkFence f) {
    ++reads;
    for(unsigned i=1;i<=4;++i) if(f==fence(i)) return gpu[i-1];
    assert(false); return VK_ERROR_DEVICE_LOST;
}
int main() {
    assert(instance_capability(instance)==Capability::offered);
    assert(device_capability(false,physical,dev,features)==Capability::absent && feature_reads==0);
    assert(device_capability(true,physical,dev,nullptr)==Capability::fault && feature_reads==0);
    assert(device_capability(true,physical,dev,features)==Capability::offered && feature_reads==1);
    assert(enable_maintenance(Capability::offered).swapchainMaintenance1==VK_TRUE);
    assert(enable_maintenance(Capability::fault).swapchainMaintenance1==VK_FALSE);
    for(auto m:{Probe::error,Probe::too_many,Probe::malformed}) {
        mode=m;
        assert(instance_capability(instance)==Capability::fault);
        assert(device_capability(true,physical,dev,features)==Capability::fault && feature_reads==1);
    }
    mode=Probe::absent;
    assert(instance_capability(instance)==Capability::absent);
    assert(device_capability(true,physical,dev,features)==Capability::absent && feature_reads==1);
    mode=Probe::feature_absent;
    assert(device_capability(true,physical,dev,features)==Capability::absent && feature_reads==2);

#if VK_USE_64_BIT_PTR_DEFINES
    VkSwapchainKHR swap=reinterpret_cast<VkSwapchainKHR>(7);
#else
    VkSwapchainKHR swap=7;
#endif
    std::uint32_t index=2;
    VkBaseInStructure other{};
    VkPresentInfoKHR present{};
    present.sType=VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
    present.swapchainCount=1;
    present.pSwapchains=&swap;
    present.pImageIndices=&index;
    present.pNext=&other;
    PresentFenceChain disabled(false,fence(1)), active(true,fence(2));
    assert(!disabled.arm(present) && present.pNext==&other);
    present.swapchainCount=2;
    assert(!active.arm(present) && present.pNext==&other);
    present.swapchainCount=1;
    assert(active.arm(present) && !active.arm(present));
    const auto* chain=static_cast<const VkSwapchainPresentFenceInfoEXT*>(present.pNext);
    assert(chain->sType==VK_STRUCTURE_TYPE_SWAPCHAIN_PRESENT_FENCE_INFO_EXT);
    assert(chain->pNext==&other && chain->swapchainCount==1 && *chain->pFences==fence(2));
    assert(enqueued_present_result(VK_SUCCESS) && enqueued_present_result(VK_SUBOPTIMAL_KHR));
    assert(enqueued_present_result(VK_ERROR_OUT_OF_DATE_KHR) && enqueued_present_result(VK_ERROR_SURFACE_LOST_KHR));
    assert(!enqueued_present_result(VK_ERROR_DEVICE_LOST) && !enqueued_present_result(VK_ERROR_OUT_OF_HOST_MEMORY));

    Pool::Inputs input;
    input.new_submissions_blocked=true;
    input.surface_generation_sealed=true;
    input.no_acquired_image_unaccounted_for=true;
    Pool empty(nullptr,nullptr,input);
    assert(empty.step()==Retirement::retireable && reads==0);

    input.any_present_attempted=true;
    input.render_submitted=true;
    input.last_render=fence(1);
    {
        Pool no_proof(device,checkFence,input);
        assert(no_proof.step()==Retirement::quarantine && reads==0);
    }
    input.explicit_present_fences_enabled=true;
    {
        Pool no_coverage(device,checkFence,input);
        assert(no_coverage.step()==Retirement::quarantine && reads==0);
    }
    input.every_present_accounted_for=true;
    input.pending_presents=1;
    {
        Pool null_record(device,checkFence,input);
        assert(null_record.step()==Retirement::quarantine && reads==0);
        input.presents[0]=fence(1);
        Pool aliased_record(device,checkFence,input);
        assert(aliased_record.step()==Retirement::quarantine && reads==0);
    }
    input.presents[0]=fence(2);
    input.pending_presents=2;
    input.presents[1]=fence(3);
    gpu[0]=VK_SUCCESS; gpu[1]=VK_NOT_READY; gpu[2]=VK_SUCCESS;
    {
        Pool proof(device,checkFence,input);
        assert(proof.step()==Retirement::waiting && reads==3);
        assert(proof.step()==Retirement::waiting && reads==4);
        gpu[1]=VK_SUCCESS;
        assert(proof.step()==Retirement::retireable && reads==5);
        assert(proof.step()==Retirement::retireable && reads==5);
    }

    gpu[1]=VK_NOT_READY;
    {
        Pool timeout(device,checkFence,input);
        assert(timeout.step()==Retirement::waiting);
        assert(timeout.step()==Retirement::waiting);
        assert(timeout.step()==Retirement::quarantine && reads==10);
        assert(timeout.step()==Retirement::quarantine && reads==10);
    }
    gpu[1]=VK_ERROR_DEVICE_LOST;
    {
        Pool error(device,checkFence,input);
        assert(error.step()==Retirement::quarantine && reads==12);
        assert(error.step()==Retirement::quarantine && reads==12);
    }

    input.no_acquired_image_unaccounted_for=false;
    Pool unaccounted(device,checkFence,input);
    assert(unaccounted.step()==Retirement::quarantine && reads==12);
    std::puts("EIDOLITH_WSI_RETIREMENT_PASS: bounded positive fence proof; no Android runtime");
}
