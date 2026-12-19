// SPDX-License-Identifier: Apache-2.0
#include "eidolith_atlas_crop.hpp"
#include <array>
using namespace eidolith::atlas_crop;
using Packet=std::array<std::uint32_t,71>;
constexpr Packet sample(std::uint32_t id) {
    Packet p{};
    p[0]=40; p[1]=5; p[2]=1;
    p[3]=static_cast<std::uint32_t>(-24); p[4]=static_cast<std::uint32_t>(-24);
    p[5]=168; p[6]=168;
    for(std::size_t n=7;n<p.size();++n) p[n]=Air;
    p[7+9]=id;
    return p;
}
constexpr std::uint32_t mockAtlas(int index) {
    if(index<0)return 0;
    const int x=index%384,y=index/384,id=(y/24)*16+x/24;
    if(id==144)return 0xff00ffffu;
    return ((x^y)&1)==0?0xff000000u:0xffffffffu;
}
constexpr bool check() {
    const auto hidden=sample(96),stone=sample(96),revealed=sample(144);
    if(!valid(hidden.data(),hidden.size())||!valid(revealed.data(),revealed.size())) return false;
    // Already resolved IDs are authoritative: the shader never sees the raw ore.
    if(sourceIndex(hidden.data(),0,0)!=sourceIndex(stone.data(),0,0)) return false;
    if(mockAtlas(sourceIndex(hidden.data(),0,0))!=0xff000000u) return false;
    if(mockAtlas(sourceIndex(hidden.data(),1,0))!=0xffffffffu) return false;
    if(mockAtlas(sourceIndex(hidden.data(),0,1))!=0xffffffffu) return false;
    if(mockAtlas(sourceIndex(revealed.data(),0,0))!=0xff00ffffu) return false;
    if(mockAtlas(sourceIndex(hidden.data(),24,0))!=0u) return false;
    auto bad=hidden;bad[7+9]=240;
    if(valid(bad.data(),bad.size())) return false;
    bad=hidden;bad[3]=0x80000000u;
    if(valid(bad.data(),bad.size())) return false;
    return !valid(hidden.data(),hidden.size()-1);
}
static_assert(check(),"canonical checker, pre-resolved ore, AIR or clipping regression");
