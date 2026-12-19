// SPDX-License-Identifier: Apache-2.0
#include "eidolith_ahb_atlas_copy_plan.hpp"
#include <array>
using namespace eidolith::ahb::atlas_copy;
constexpr bool verify() {
    constexpr std::array<std::uint32_t,3> packet{137,73,0};
    constexpr auto bytes=137u*73u*4u, bank=552960u;
    Target t{{11,2,7,0},1,137,73,3,Prior::FreshVulkanExport,true,true,true};
    const auto first=plan(t,{},packet.data(),packet.size(),bytes,bank);
    if(!first.ready||first.acquireForeign||first.width!=137||first.height!=73||
       first.groupsX!=18||first.groupsY!=10||first.outputBytes!=bytes) return false;
    t.previous.publication=1;t.nextPublication=2;t.prior=Prior::ForeignPublished;
    if(plan(t,{},packet.data(),packet.size(),bytes,bank).ready) return false;
    auto wrong=t.previous;wrong.imageToken++;
    if(plan(t,{wrong,true},packet.data(),packet.size(),bytes,bank).ready) return false;
    const ReleaseEvidence ok{t.previous,true};
    if(!plan(t,ok,packet.data(),packet.size(),bytes,bank).acquireForeign) return false;
    if(plan(t,ok,packet.data(),packet.size()-1,bytes,bank).ready||
       plan(t,ok,packet.data(),packet.size(),bytes+4,bank).ready||
       plan(t,ok,packet.data(),packet.size(),bytes,bank-4).ready) return false;
    t.premultipliedUnscaledRegion=false;
    return !plan(t,ok,packet.data(),packet.size(),bytes,bank).ready;
}
static_assert(verify(),"unverified compositor release or inexact extent must be rejected");
