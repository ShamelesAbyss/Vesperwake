// SPDX-License-Identifier: Apache-2.0
#include "../app/src/main/cpp/eidolith_expedition_stamp.hpp"
#include <array>
#include <cassert>
#include <cstdlib>
#include <limits>

namespace S=eidolith::expedition_stamp;
using Row=std::array<std::uint32_t,S::rowWords>;
Row fixture() {
    Row row{};row[14]=192;row[15]=128;row[32]=0xa1402301u;row[457]=0x123456u;return row;
}

int main() {
    auto baseline=fixture(),current=baseline;
    assert(!S::tag(current.data(),current.size(),1,0) && current==baseline);
    assert(!S::tag(current.data(),current.size(),-1,1) && current==baseline);
    current[14]=7;assert(!S::tag(current.data(),current.size(),1,1));current=baseline;
    current[31]=1;assert(!S::tag(current.data(),current.size(),1,1));current=baseline;
    assert(S::tag(current.data(),current.size(),1,1));
    assert(!S::tag(current.data(),current.size(),1,2));
    assert(S::matches(current.data(),current.size(),1,1)&&!S::matches(current.data(),current.size(),1,2));
    assert(!S::matches(current.data(),current.size(),2,1)&&!S::matches(current.data(),511,1,1));
    for(std::size_t i=0;i<current.size();++i)if(i<S::firstWord||i>=S::markerEnd)assert(current[i]==baseline[i]);
    assert(S::rgba(current.data(),0)==0xff010105u && S::rgba(current.data(),4)==0xff010105u);
    for(unsigned bit=0;bit<63;++bit) {
        auto a=baseline,b=baseline,c=baseline;
        const auto next=2+(std::int64_t{1}<<bit);
        assert(S::tag(a.data(),a.size(),1,1));
        assert(S::tag(b.data(),b.size(),1,next));
        assert(S::tag(c.data(),c.size(),next,1));
        unsigned serialDistance=0,generationDistance=0;
        for(std::size_t i=0;i<S::pixels;++i) {
            const auto x=S::rgba(a.data(),i),y=S::rgba(b.data(),i),z=S::rgba(c.data(),i);
            assert((x>>24)==255&&(y>>24)==255&&(z>>24)==255);
            for(unsigned shift=0;shift<24;shift+=8) {
                const auto dist=[shift](std::uint32_t l,std::uint32_t r) {
                    return std::abs(int((l>>shift)&255u)-int((r>>shift)&255u));
                };
                if(dist(x,y)>=4)++serialDistance;
                if(dist(x,z)>=4)++generationDistance;
            }
        }
        assert(serialDistance&&generationDistance);
    }
    auto top=baseline;
    const auto max=std::numeric_limits<std::int64_t>::max();
    assert(S::tag(top.data(),top.size(),max,max)&&S::matches(top.data(),top.size(),max,max));
    assert(top[27]==0x7fffffffu&&top[29]==0x7fffffffu); // unused signed bits canonical zero
}
