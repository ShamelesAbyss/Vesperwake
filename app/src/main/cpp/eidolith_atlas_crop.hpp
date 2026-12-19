// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <cstddef>
#include <cstdint>

namespace eidolith::atlas_crop {
inline constexpr std::uint32_t Air=0xffffffffu;
inline constexpr std::size_t Header=3, WordsPerChunk=68, MaxChunks=16;
inline constexpr std::uint32_t MaxWidth=192, MaxHeight=128, AtlasWords=138240;
constexpr std::int64_t signedWord(std::uint32_t x) {
    return x<=0x7fffffffu ? x : static_cast<std::int64_t>(x)-0x100000000LL;
}
struct Rect {
    std::int64_t l,t,r,b;
    constexpr bool valid() const { return l>=-32768 && t>=-32768 && r<=32768 && b<=32768 && l<r && t<b; }
    constexpr bool overlaps(Rect k) const { return l<k.r && k.l<r && t<k.b && k.t<b; }
    constexpr bool has(std::int64_t x,std::int64_t y) const { return l<=x && x<r && t<=y && y<b; }
};
constexpr Rect rect(const std::uint32_t* q) {
    return {signedWord(q[0]),signedWord(q[1]),signedWord(q[2]),signedWord(q[3])};
}
constexpr bool valid(const std::uint32_t* p,std::size_t size) {
    if (!p || size<Header || !p[0] || p[0]>MaxWidth || !p[1] || p[1]>MaxHeight ||
        p[2]>MaxChunks || size!=Header+WordsPerChunk*p[2]) return false;
    const Rect view{0,0,p[0],p[1]};
    for(std::size_t i=0;i<p[2];++i) {
        const auto* q=p+Header+i*WordsPerChunk;
        const auto r=rect(q);
        if(!r.valid()||!r.overlaps(view)) return false;
        for(std::size_t j=0;j<i;++j) if(r.overlaps(rect(p+Header+j*WordsPerChunk))) return false;
        for(std::size_t j=4;j<WordsPerChunk;++j) if(q[j]>=240u&&q[j]!=Air) return false;
    }
    return true;
}
// Caller has already validated() and owns a frozen packet. -1: transparent/no sample.
constexpr int sourceIndex(const std::uint32_t* p,std::uint32_t x,std::uint32_t y) {
    if(x>=p[0]||y>=p[1]) return -1;
    for(std::size_t i=0;i<p[2];++i) {
        const auto* q=p+Header+i*WordsPerChunk;
        const auto r=rect(q);
        if(!r.has(x,y)) continue;
        const auto sx=((2*(x-r.l)+1)*192)/(2*(r.r-r.l));
        const auto sy=((2*(y-r.t)+1)*192)/(2*(r.b-r.t));
        const auto id=q[4+(sy/24)*8+sx/24];
        if(id==Air) return -1;
        return static_cast<int>((id/16*24+sy%24)*384+id%16*24+sx%24);
    }
    return -1;
}
}
