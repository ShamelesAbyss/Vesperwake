// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_ahb_atlas_copy_vk.hpp"
#include "../app/src/main/cpp/eidolith_ahb_rect_export_vk.hpp"
#include <cassert>
#include <cstdint>
#include <array>
using namespace eidolith::ahb::atlas_copy;
namespace {
template<class H> H id(std::uintptr_t n) { return reinterpret_cast<H>(n); }
VkCommandBuffer cmd{};
VkBuffer out{},dst{};
VkImage image{};
bool mixed=false;
unsigned calls=0;
void crop(const VkBufferImageCopy* c) {
    assert(c && c->bufferOffset==0 && c->bufferRowLength==0 && c->bufferImageHeight==0);
    assert(c->imageExtent.width==137 && c->imageExtent.height==73 && c->imageExtent.depth==1);
    assert(c->imageSubresource.aspectMask==VK_IMAGE_ASPECT_COLOR_BIT && c->imageSubresource.layerCount==1);
}
}
VKAPI_ATTR void VKAPI_CALL vkCmdPipelineBarrier(VkCommandBuffer c,VkPipelineStageFlags src,VkPipelineStageFlags dest,
    VkDependencyFlags, uint32_t,const VkMemoryBarrier*,uint32_t nb,const VkBufferMemoryBarrier* b,
    uint32_t ni,const VkImageMemoryBarrier* i) {
    assert(c==cmd);
    switch(++calls) {
    case 1: assert(nb==0 && ni==1 && i->image==image && i->oldLayout==VK_IMAGE_LAYOUT_UNDEFINED &&
        i->newLayout==VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL); break;
    case 5: assert(ni==0 && nb==1 && b->buffer==out &&
        src==VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT && dest==VK_PIPELINE_STAGE_TRANSFER_BIT); break;
    case 7: if(!mixed) {
            assert(ni==1 && nb==0 && i->oldLayout==VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL &&
                i->newLayout==VK_IMAGE_LAYOUT_GENERAL && i->dstQueueFamilyIndex==VK_QUEUE_FAMILY_FOREIGN_EXT);
        } else {
            assert(ni==1 && nb==0 && i->image==image && i->oldLayout==VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL &&
                i->newLayout==VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL && i->srcAccessMask==VK_ACCESS_TRANSFER_WRITE_BIT &&
                i->dstAccessMask==VK_ACCESS_TRANSFER_READ_BIT && i->srcQueueFamilyIndex==VK_QUEUE_FAMILY_IGNORED &&
                src==VK_PIPELINE_STAGE_TRANSFER_BIT && dest==VK_PIPELINE_STAGE_TRANSFER_BIT);
        }
        break;
    case 9: assert(mixed && nb==1 && ni==0 && b->buffer==dst && b->size==137*73*4 &&
        b->srcAccessMask==VK_ACCESS_TRANSFER_WRITE_BIT && b->dstAccessMask==VK_ACCESS_HOST_READ_BIT &&
        src==VK_PIPELINE_STAGE_TRANSFER_BIT && dest==VK_PIPELINE_STAGE_HOST_BIT); break;
    case 10: assert(mixed && ni==1 && nb==0 && i->image==image && i->oldLayout==VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL &&
        i->newLayout==VK_IMAGE_LAYOUT_GENERAL && i->srcQueueFamilyIndex==2 &&
        i->dstQueueFamilyIndex==VK_QUEUE_FAMILY_FOREIGN_EXT && i->srcAccessMask==(VK_ACCESS_TRANSFER_WRITE_BIT|VK_ACCESS_TRANSFER_READ_BIT)); break;
    default: assert(false);
    }
}
VKAPI_ATTR void VKAPI_CALL vkCmdBindPipeline(VkCommandBuffer c,VkPipelineBindPoint bind,VkPipeline) {
    assert(c==cmd && bind==VK_PIPELINE_BIND_POINT_COMPUTE && ++calls==2);
}
VKAPI_ATTR void VKAPI_CALL vkCmdBindDescriptorSets(VkCommandBuffer c,VkPipelineBindPoint,VkPipelineLayout,uint32_t,
    uint32_t,const VkDescriptorSet*,uint32_t,const uint32_t*) {
    assert(c==cmd && ++calls==3);
}
VKAPI_ATTR void VKAPI_CALL vkCmdDispatch(VkCommandBuffer c,uint32_t x,uint32_t y,uint32_t z) {
    assert(c==cmd && x==18 && y==10 && z==1 && ++calls==4);
}
VKAPI_ATTR void VKAPI_CALL vkCmdCopyBufferToImage(VkCommandBuffer c,VkBuffer b,VkImage i,VkImageLayout l,
    uint32_t n,const VkBufferImageCopy* p) {
    assert(c==cmd && b==out && i==image && l==VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL && n==1 && ++calls==6); crop(p);
}
VKAPI_ATTR void VKAPI_CALL vkCmdCopyImageToBuffer(VkCommandBuffer c,VkImage i,VkImageLayout l,VkBuffer b,
    uint32_t n,const VkBufferImageCopy* p) {
    assert(mixed && c==cmd && i==image && b==dst && l==VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL && n==1 && ++calls==8);crop(p);
}
int main() {
    cmd=id<VkCommandBuffer>(1);out=id<VkBuffer>(2);dst=id<VkBuffer>(3);image=id<VkImage>(4);
    static_assert(eidolith::ahb::rect::usage(true,true)==(VK_IMAGE_USAGE_TRANSFER_SRC_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT|
        VK_IMAGE_USAGE_SAMPLED_BIT|VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT));
    static_assert(!(eidolith::ahb::rect::usage(false)&VK_IMAGE_USAGE_TRANSFER_SRC_BIT));
    const Commands c{cmd,id<VkPipeline>(5),id<VkPipelineLayout>(6),id<VkDescriptorSet>(7),out,image};
    constexpr Target t{{10,11,1,0},4,137,73,2,Prior::FreshVulkanExport,true,true,true};
    constexpr ReleaseEvidence r{};
    constexpr std::array<std::uint32_t,3> p{137,73,0};
    constexpr std::size_t b=137*73*4,a=552960;
    assert(!record(c,t,r,p.data(),p.size(),b,a,out,b) && calls==0);
    assert(!record(c,t,r,p.data(),p.size(),b,a,dst,b-1) && calls==0);
    assert(!record(c,t,r,p.data(),p.size(),b,a,{},b) && calls==0);
    assert(record(c,t,r,p.data(),p.size(),b,a) && calls==7);
    calls=0;mixed=true;
    assert(record(c,t,r,p.data(),p.size(),b,a,dst,b) && calls==10);
}
