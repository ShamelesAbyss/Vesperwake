// SPDX-License-Identifier: Apache-2.0
#define VK_USE_PLATFORM_ANDROID_KHR 1
#include "eidolith_field_ahb_export_vk.hpp"
#include <cassert>
#include <cstdio>
using namespace eidolith::ahb::field_export;
struct AHardwareBuffer { AHardwareBuffer_Desc d; };
static AHardwareBuffer buffer{{side,side,1,AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM,needed,256,0,0}};
static VkPhysicalDevice physical=reinterpret_cast<VkPhysicalDevice>(10);
static VkDevice device=reinterpret_cast<VkDevice>(11);
static VkImage image=reinterpret_cast<VkImage>(12);
static VkDeviceMemory memory=reinterpret_cast<VkDeviceMemory>(13);
static VkExternalMemoryFeatureFlags features=VK_EXTERNAL_MEMORY_FEATURE_EXPORTABLE_BIT;
static uint64_t usageOut=needed;
static unsigned phase{};
static VkResult binding=VK_SUCCESS;
static bool dropMemoryType{};
VKAPI_ATTR VkResult VKAPI_CALL checkFormat(VkPhysicalDevice p,const VkPhysicalDeviceImageFormatInfo2* in,VkImageFormatProperties2* out) {
    assert(p==physical && in->usage==usage && in->format==format && in->tiling==VK_IMAGE_TILING_OPTIMAL);
    const auto* h=static_cast<const VkPhysicalDeviceExternalImageFormatInfo*>(in->pNext);
    assert(h->handleType==handle);
    auto* ext=static_cast<VkExternalImageFormatProperties*>(out->pNext);
    ext->externalMemoryProperties={features,0,handle};
    static_cast<VkAndroidHardwareBufferUsageANDROID*>(ext->pNext)->androidHardwareBufferUsage=usageOut;
    out->imageFormatProperties={{side,side,1},1,1,VK_SAMPLE_COUNT_1_BIT,1024*1024};
    return VK_SUCCESS;
}
VKAPI_ATTR VkResult VKAPI_CALL exportRef(VkDevice d,const VkMemoryGetAndroidHardwareBufferInfoANDROID* info,AHardwareBuffer** out) {
    assert(d==device&&info->memory==memory&&!info->pNext&&phase++==3);
    *out=&buffer;return VK_SUCCESS;
}
extern "C" {
PFN_vkVoidFunction vkGetDeviceProcAddr(VkDevice d,const char*) {
    assert(d==device);return reinterpret_cast<PFN_vkVoidFunction>(exportRef);
}
void vkGetPhysicalDeviceMemoryProperties(VkPhysicalDevice p,VkPhysicalDeviceMemoryProperties* out) {
    assert(p==physical);
    out->memoryTypeCount=2;
    out->memoryTypes[0].propertyFlags=VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT|VK_MEMORY_PROPERTY_PROTECTED_BIT;
    out->memoryTypes[1].propertyFlags=dropMemoryType ? 0 : VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT;
}
VkResult vkCreateImage(VkDevice d,const VkImageCreateInfo* in,const VkAllocationCallbacks*,VkImage* out) {
    assert(d==device && phase++==0 && in->usage==usage && in->extent.width==side && in->extent.height==side &&
           static_cast<const VkExternalMemoryImageCreateInfo*>(in->pNext)->handleTypes==handle);
    *out=image;return VK_SUCCESS;
}
VkResult vkAllocateMemory(VkDevice d,const VkMemoryAllocateInfo* in,const VkAllocationCallbacks*,VkDeviceMemory* out) {
    assert(d==device&&phase++==1&&in->allocationSize==0&&in->memoryTypeIndex==1);
    const auto* e=static_cast<const VkExportMemoryAllocateInfo*>(in->pNext);
    assert(e->handleTypes==handle&&static_cast<const VkMemoryDedicatedAllocateInfo*>(e->pNext)->image==image);
    *out=memory;return VK_SUCCESS;
}
VkResult vkBindImageMemory(VkDevice d,VkImage i,VkDeviceMemory m,VkDeviceSize offset) {
    assert(d==device&&i==image&&m==memory&&offset==0&&phase++==2);
    return binding;
}
void AHardwareBuffer_describe(const AHardwareBuffer* b,AHardwareBuffer_Desc* out) { *out=b->d; }
}
int main() {
    assert(inspect(&checkFormat,physical)==VK_SUCCESS);
    features=VK_EXTERNAL_MEMORY_FEATURE_IMPORTABLE_BIT;
    assert(inspect(&checkFormat,physical)==VK_ERROR_FORMAT_NOT_SUPPORTED);
    features=VK_EXTERNAL_MEMORY_FEATURE_EXPORTABLE_BIT;
    usageOut|=AHARDWAREBUFFER_USAGE_PROTECTED_CONTENT;
    assert(inspect(&checkFormat,physical)==VK_ERROR_FORMAT_NOT_SUPPORTED);
    VkImage i{};VkDeviceMemory m{};
    auto output=allocate(device,physical,i,m);
    assert(output.status==VK_SUCCESS&&output.reference==&buffer&&phase==4&&i==image&&m==memory);
    assert(consumer(output.reference));buffer.d.usage=AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE;assert(!consumer(output.reference));
    phase=0;binding=VK_ERROR_DEVICE_LOST;
    output=allocate(device,physical,i,m);
    assert(output.status==VK_ERROR_DEVICE_LOST&&!output.reference&&phase==3);
    phase=0;dropMemoryType=true;
    assert(allocate(device,physical,i,m).status==VK_ERROR_FORMAT_NOT_SUPPORTED&&phase==0);
    std::puts("EIDOLITH_FIELD_EXPORT_HOST_PASS: export-only capability, owned staged allocation size zero, bind-before-export, consumer check, no export after device loss");
}
