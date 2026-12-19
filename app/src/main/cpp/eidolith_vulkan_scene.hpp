// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_vulkan_ews1.hpp"
#include "eidolith_atlas_crop.hpp"

namespace eidolith::vulkan_scene {
constexpr std::size_t overlays=9, stride=5, capacity=3+68*16+1+overlays*stride;
constexpr std::size_t maxWireBytes=68+12+16*272+28+12;
struct GpuPacket { std::array<uint32_t,capacity> words{}; std::size_t count=0; };
inline bool encode(const uint8_t* raw,std::size_t bytes,ews::Revision revision,GpuPacket& result) noexcept {
    ews::Frame f{};
    if(!ews::decode(raw,bytes,revision,f)) return false;
    const auto numTiles=f.count;
    if(!ews::compose(f)||f.count<numTiles||f.count-numTiles>overlays) return false;
    GpuPacket p{};
    const auto terrainBytes=ews::u32(raw+56);
    const auto terrainWords=terrainBytes/4;
    for(std::size_t i=0;i<terrainWords;++i) p.words[i]=ews::u32(raw+68+i*4);
    if(!atlas_crop::valid(p.words.data(),terrainWords)) return false;
    p.words[terrainWords]=static_cast<uint32_t>(f.count-numTiles);
    p.count=terrainWords+1;
    for(std::size_t i=numTiles;i<f.count;++i) {
        const auto k=f.items[i];
        if(k.id!=-2) return false;
        p.words[p.count++]=static_cast<uint32_t>(k.x);
        p.words[p.count++]=static_cast<uint32_t>(k.y);
        p.words[p.count++]=static_cast<uint32_t>(k.x+k.w);
        p.words[p.count++]=static_cast<uint32_t>(k.y+k.h);
        p.words[p.count++]=0xff000000u|uint32_t(k.r)|(uint32_t(k.g)<<8)|(uint32_t(k.b)<<16);
    }
    result=p;
    return true;
}
inline bool valid(const uint32_t* p,std::size_t n) noexcept {
    if(!p||n<4||n>capacity||p[2]>16) return false;
    const auto end=std::size_t(3)+68*p[2];
    if(end>=n||!atlas_crop::valid(p,end)||p[end]>overlays||n!=end+1+p[end]*stride) return false;
    for(std::size_t i=end+1;i<n;i+=stride)
        if(p[i]>=p[i+2]||p[i+1]>=p[i+3]||p[i+2]>p[0]||p[i+3]>p[1]||(p[i+4]>>24)!=255) return false;
    return true;
}
}
