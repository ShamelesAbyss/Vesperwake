// SPDX-License-Identifier: Apache-2.0
#include "eidolith_field_commands.hpp"
#include <cassert>
#include <cstdio>
#include <thread>
using namespace eidolith::ahb;
static const auto device = reinterpret_cast<VkDevice>(8);
static const auto pool = reinterpret_cast<VkCommandPool>(9);
static const auto cmd = reinterpret_cast<VkCommandBuffer>(10);
static const auto fence = reinterpret_cast<VkFence>(11);
static int pools{}, buffers{}, fences{}, poolResets{}, fenceResets{}, begins{}, poolDeletes{}, fenceDeletes{};
static bool pending{}, signaled{}, failCreateFence{}, failReset{};
extern "C" {
VKAPI_ATTR VkResult VKAPI_CALL vkCreateCommandPool(VkDevice d,const VkCommandPoolCreateInfo* i,const VkAllocationCallbacks*,VkCommandPool* out){
  assert(d==device&&i->queueFamilyIndex==2&&i->flags==VK_COMMAND_POOL_CREATE_TRANSIENT_BIT);
  ++pools; *out=pool; return VK_SUCCESS;
}
VKAPI_ATTR VkResult VKAPI_CALL vkAllocateCommandBuffers(VkDevice d,const VkCommandBufferAllocateInfo* a,VkCommandBuffer* out){
  assert(d==device&&a->commandPool==pool&&a->commandBufferCount==1);
  ++buffers; *out=cmd; return VK_SUCCESS;
}
VKAPI_ATTR VkResult VKAPI_CALL vkCreateFence(VkDevice d,const VkFenceCreateInfo* i,const VkAllocationCallbacks*,VkFence* out){
  assert(d==device&&i->flags==0);
  ++fences; *out=failCreateFence? reinterpret_cast<VkFence>(99):fence;
  return failCreateFence?VK_ERROR_OUT_OF_HOST_MEMORY:VK_SUCCESS;
}
VKAPI_ATTR VkResult VKAPI_CALL vkResetCommandPool(VkDevice d,VkCommandPool p,VkCommandPoolResetFlags f){
  assert(d==device&&p==pool&&f==0&&!pending); ++poolResets;
  return failReset?VK_ERROR_DEVICE_LOST:VK_SUCCESS;
}
VKAPI_ATTR VkResult VKAPI_CALL vkResetFences(VkDevice d,uint32_t n,const VkFence* f){
  assert(d==device&&n==1&&*f==fence&&!pending&&signaled);
  ++fenceResets; signaled=false; return VK_SUCCESS;
}
VKAPI_ATTR VkResult VKAPI_CALL vkBeginCommandBuffer(VkCommandBuffer c,const VkCommandBufferBeginInfo* i){
  assert(c==cmd&&i->flags==VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT&&!pending&&!signaled);
  ++begins; return VK_SUCCESS;
}
VKAPI_ATTR void VKAPI_CALL vkDestroyFence(VkDevice d,VkFence f,const VkAllocationCallbacks*){
  assert(d==device&&f==fence&&!pending); ++fenceDeletes;
}
VKAPI_ATTR void VKAPI_CALL vkDestroyCommandPool(VkDevice d,VkCommandPool p,const VkAllocationCallbacks*){
  assert(d==device&&p==pool&&!pending); ++poolDeletes;
}
}
int main() {
  VkCommandBuffer c{}; VkFence f{};
  using End = FieldCommands::Completion;
  {
    FieldCommands owner(device,2);
    std::thread outsider([&]{ assert(owner.begin(device,2,c,f)==VK_ERROR_INITIALIZATION_FAILED); });
    outsider.join();
    assert(!pools && owner.begin(device,3,c,f)==VK_ERROR_INITIALIZATION_FAILED);
    assert(owner.begin(device,2,c,f)==VK_SUCCESS && c==cmd && f==fence);
    // A second borrow remains prohibited while the original owner is in flight.
    pending=true;
    assert(owner.begin(device,2,c,f)==VK_ERROR_INITIALIZATION_FAILED && !poolResets && !fenceResets);
    pending=false; signaled=true;
    owner.retire(End::fenceObserved);
    assert(owner.begin(device,2,c,f)==VK_SUCCESS && poolResets==1 && fenceResets==1);
    // Mid-record / rejected submission must reset pool but not reset the fence.
    owner.retire(End::noSubmit);
    assert(owner.begin(device,2,c,f)==VK_SUCCESS && poolResets==2 && fenceResets==1);
    owner.retire(End::deviceLost);
    assert(owner.begin(device,2,c,f)==VK_ERROR_INITIALIZATION_FAILED);
    assert(pools==1&&buffers==1&&fences==1&&begins==3);
  }
  assert(poolDeletes==1&&fenceDeletes==1);
  {
    FieldCommands owner(device,2);
    failCreateFence=true;
    assert(owner.begin(device,2,c,f)==VK_ERROR_OUT_OF_HOST_MEMORY);
    assert(owner.begin(device,2,c,f)==VK_ERROR_INITIALIZATION_FAILED);
    failCreateFence=false;
  }
  assert(poolDeletes==2&&fenceDeletes==1);
  {
    FieldCommands owner(device,2);
    assert(owner.begin(device,2,c,f)==VK_SUCCESS);
    owner.retire(End::noSubmit);
    failReset=true;
    assert(owner.begin(device,2,c,f)==VK_ERROR_DEVICE_LOST);
    assert(owner.begin(device,2,c,f)==VK_ERROR_INITIALIZATION_FAILED);
  }
  assert(poolDeletes==3&&fenceDeletes==2);
  std::puts("EIDOLITH_FIELD_COMMAND_REUSE_MOCK_PASS: one allocation chain, pending/wrong owner rejected, exact fence reset, aborted recording, device loss, partial failure");
}
