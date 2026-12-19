// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_atlas_crop.hpp"
#include <array>

namespace eidolith::ahb::pair_bridge {
inline constexpr std::uint32_t width=24,height=12;
inline constexpr std::size_t rgbaBytes=width*height*4;
using Packet=std::array<std::uint32_t,atlas_crop::Header+atlas_crop::WordsPerChunk>;
using Pixel=std::array<std::uint8_t,4>;
inline constexpr Pixel palette[2][3]={
    {{224,40,90,255},{16,96,40,128},{0,0,0,0}},
    {{64,218,32,255},{96,24,72,128},{0,0,0,0}}
};
constexpr Packet packet(unsigned frame) {
    Packet p{}; if(frame>=2) return p;
    p[0]=width;p[1]=height;p[2]=1;p[5]=192;p[6]=192;p[7]=frame;
    for(std::size_t i=8;i<p.size();++i) p[i]=atlas_crop::Air;
    return p;
}
inline void fillBank(std::array<std::uint32_t,atlas_crop::AtlasWords>& out) {
    out.fill(0);
    for(unsigned f=0;f<2;++f) for(unsigned y=0;y<height;++y) for(unsigned x=0;x<width;++x) {
        const auto px=palette[f][(x/4+(y/3)*2+f)%3];
        out[y*384+x+24*f]=std::uint32_t{px[0]} | (std::uint32_t{px[1]}<<8) |
            (std::uint32_t{px[2]}<<16) | (std::uint32_t{px[3]}<<24);
    }
}
// Independently fixed reference layout; no GPU output, bank reads, or shader code.
constexpr std::array<std::uint8_t,rgbaBytes> oracle(unsigned f) {
    constexpr unsigned labels[2][4][6]={
        {{0,1,2,0,1,2},{2,0,1,2,0,1},{1,2,0,1,2,0},{0,1,2,0,1,2}},
        {{1,2,0,1,2,0},{0,1,2,0,1,2},{2,0,1,2,0,1},{1,2,0,1,2,0}}
    };
    std::array<std::uint8_t,rgbaBytes> out{};if(f>=2) return out;
    for(unsigned gy=0;gy<4;++gy) for(unsigned gx=0;gx<6;++gx)
        for(unsigned dy=0;dy<3;++dy) for(unsigned dx=0;dx<4;++dx) {
            const auto px=palette[f][labels[f][gy][gx]];
            const auto index=((gy*3+dy)*width+(gx*4+dx))*4;
            for(unsigned c=0;c<4;++c) out[index+c]=px[c];
        }
    return out;
}
}
