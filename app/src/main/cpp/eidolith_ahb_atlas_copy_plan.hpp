// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_atlas_crop.hpp"
#include <cstddef>
#include <cstdint>

namespace eidolith::ahb::atlas_copy {
enum class Prior { Unknown, FreshVulkanExport, ForeignPublished };
struct Key {
    std::uint64_t generation,artEpoch,imageToken,publication;
    constexpr bool same(Key y) const {
        return generation==y.generation&&artEpoch==y.artEpoch&&imageToken==y.imageToken&&publication==y.publication;
    }
};
struct ReleaseEvidence {
    Key released;
    bool ownerVerifiedCompositorFence; // Native owner provides verified result; no fd or callback here.
};
struct Target {
    Key previous; // publication=0 iff never published; all other members always required.
    std::uint64_t nextPublication;
    std::uint32_t width,height;
    std::uint32_t queueFamily;
    Prior prior;
    bool negotiatedRgba8TransferDestination;
    bool premultipliedUnscaledRegion;
    bool ownerVerifiedStagingGpuIdle;
};
struct Plan {
    bool ready{},acquireForeign{};
    std::uint32_t width{},height{},groupsX{},groupsY{};
    std::size_t outputBytes{};
};
constexpr Plan plan(Target t,ReleaseEvidence release,const std::uint32_t* packet,std::size_t words,
                    std::size_t outputBytes,std::size_t atlasBytes) {
    if(!t.previous.generation||!t.previous.artEpoch||!t.previous.imageToken||
       t.nextPublication<=t.previous.publication||t.queueFamily>=0xfffffffdu||
       !t.negotiatedRgba8TransferDestination||!t.premultipliedUnscaledRegion||!t.ownerVerifiedStagingGpuIdle||
       !atlas_crop::valid(packet,words)||packet[0]!=t.width||packet[1]!=t.height||
       outputBytes!=std::size_t{t.width}*t.height*4||atlasBytes!=atlas_crop::AtlasWords*4u) return {};
    if(t.prior==Prior::FreshVulkanExport&&t.previous.publication==0)
        return {true,false,t.width,t.height,(t.width+7)/8,(t.height+7)/8,outputBytes};
    if(t.prior==Prior::ForeignPublished&&t.previous.publication!=0&&
       release.ownerVerifiedCompositorFence&&release.released.same(t.previous))
        return {true,true,t.width,t.height,(t.width+7)/8,(t.height+7)/8,outputBytes};
    return {};
}
}
