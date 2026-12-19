// SPDX-License-Identifier: Apache-2.0
#include "eidolith_atlas_region_admission.hpp"
#include <cstdlib>
#include <cstdio>
using namespace eidolith::atlas_crop;
void require(bool b) { if(!b) std::abort(); }
constexpr auto fixture(std::uint32_t id) {
    std::array<std::uint32_t,Header+WordsPerChunk> p{};
    p[0]=96;p[1]=64;p[2]=1;p[5]=96;p[6]=64;
    for(std::size_t i=7;i<p.size();++i) p[i]=Air;
    p[7]=id;
    return p;
}
int main() {
    RegionAdmission gate;
    RegionKey key{1,1,1,1,{16,32,112,96}};
    auto hidden=fixture(100),revealed=fixture(148);
    const RegionImage image{96,64,1,true,true,true,true,true};
    auto offer=[&]{return gate.offer(key,hidden.data(),hidden.size());};
    auto complete=[&](RegionTicket ticket,RegionKey now,const auto& current,bool eligible=true,bool producer=true,RegionImage actual={96,64,1,true,true,true,true,true}){
        return gate.complete(ticket,eligible,now,current.data(),current.size(),actual,producer);
    };
    auto first=offer();
    require(first.serial&&!offer().serial);
    require(!complete(first,key,revealed));
    auto second=offer();
    require(second.serial!=first.serial&&!complete(first,key,hidden));
    require(complete(second,key,hidden));
    require(gate.canDraw(second,true,key,hidden.data(),hidden.size()));
    require(!gate.canDraw(second,true,key,revealed.data(),revealed.size()));
    auto changed=key; ++changed.viewport;
    require(!gate.canDraw(second,true,changed,hidden.data(),hidden.size()));
    auto late=offer();
    gate.revoke();
    require(!offer().serial&&!gate.complete(late,true,key,hidden.data(),0,image,true));
    auto reopened=offer();
    changed=key; ++changed.scope;
    require(!complete(reopened,changed,hidden));
    RegionAdmission other; const auto otherTicket=other.offer(changed,hidden.data(),hidden.size());
    require(otherTicket.serial==first.serial&&otherTicket.scope!=first.scope);
    require(!other.complete(first,true,changed,hidden.data(),hidden.size(),image,true));
    require(other.complete(otherTicket,true,changed,hidden.data(),hidden.size(),image,true));
    require(!complete(offer(),key,hidden,false));
    require(!complete(offer(),key,hidden,true,false));
    auto wrong=image; wrong.premultiplied=false;
    require(!complete(offer(),key,hidden,true,true,wrong));
    wrong=image; --wrong.width;
    require(!complete(offer(),key,hidden,true,true,wrong));
    changed=key; --changed.destination.r;
    require(!gate.offer(changed,hidden.data(),hidden.size()).serial);
    require(retirementEvidence(true,false)==ReuseEvidence::incomplete);
    require(retirementEvidence(false,true)==ReuseEvidence::incomplete);
    require(retirementEvidence(true,true)==ReuseEvidence::producerAndCompositor);
    require(sourceIndex(hidden.data(),0,0)!=sourceIndex(revealed.data(),0,0));
    require(sourceIndex(hidden.data(),95,63)==-1);
    std::puts("EIDOLITH_ATLAS_REGION_ADMISSION_PASS");
}
