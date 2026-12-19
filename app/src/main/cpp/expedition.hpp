// SPDX-License-Identifier: Apache-2.0
#pragma once
// Include after the owner EWS1 decoder (both backends declare eidolith::ews).
#include <array>
#include <cstdint>
#include <cstring>

namespace eidolith::expedition {
// First texture row changes per frame. The rest contains both original RGBA8
// Prisma assets including their gutters, in row-major order, then zero padding.
using Row = std::array<std::uint32_t,512>;
constexpr int rows=468;
constexpr int grid=32, columns=25, cells=columns*17;

inline bool prepare(const std::uint8_t* packet,std::size_t bytes,ews::Revision wanted,
                    const std::uint8_t* extra,std::size_t length,Row& out) noexcept {
    ews::Frame f;
    if(!ews::decode(packet,bytes,wanted,f) || !extra || length!=56+4*(14+cells) ||
       std::memcmp(packet,extra,56)!=0) return false;
    const auto magic=ews::u32(extra+56);
    const bool living=magic==0x32505845;
    if(!living && magic!=0x31505845) return false;
    Row next{};
    for(int i=0;i<14;++i) next[i]=ews::u32(extra+56+i*4);
    int pitch=ews::i32(extra+60),ox=ews::i32(extra+64),oy=ews::i32(extra+68);
    if(pitch<8 || pitch>24 || ox>0 || oy>0 || ox<=-pitch || oy<=-pitch ||
       next[6]>=24 || next[7]>7 || next[8]>4 || next[9]>100) return false;
    for(int i=4;i<=5;++i) {
        auto pos=ews::i32(extra+56+i*4);
        if(pos < -1000100 || pos > 1000100) return false;
    }
    for(int i=10;i<14;++i) if(next[i]>8192) return false;
    const auto& s=f.scene;
    next[14]=f.width; next[15]=f.height;
    next[16]=s.actor.x+s.actor.w/2; next[17]=s.actor.y+s.actor.h;
    next[18]=s.actorVisible; next[19]=s.aimX; next[20]=s.aimY; next[21]=s.aimVisible;
    next[22]=s.hp; next[23]=s.maxHp;
    if(living) {
        // EXP2 packs depth, biome and light into 16 bits. Expand to the existing
        // GPU row format only after validating every field, including padding.
        for(int i=0;i<cells;++i) {
            const auto* p=extra+112+2*i;
            auto v=std::uint32_t(p[0]) | (std::uint32_t(p[1])<<8);
            if((v>>9)>8) return false;
            next[grid+i]=v<<8;
        }
        auto env=ews::u32(extra+964),count=ews::u32(extra+968);
        if(extra[962] || extra[963] || env>4095 || count>10) return false;
        next[0]=0x31505845; // canonical upload row, independent of wire encoding
        next[24]=count;
        next[25]=env|4096u;
        for(unsigned i=0;i<count;++i) {
            auto a=ews::u32(extra+972+4*i);
            if(a>>26 || (a&511)>320 || ((a>>9)&511)>256 ||
               ((a>>21)&3)==3 || (!(a&0x40000) && (a&0x3900000))) return false;
            next[457+i]=a;
            const int feet=int((a>>9)&511)-64;
            // One occupancy mask per eight scanlines. Skip all unrelated actors.
            for(int y=0;y<16;++y) {
                if(y*8<feet && y*8+7>=feet-2*pitch) next[467+y]|=1u<<i;
            }
        }
        for(std::size_t i=972+4*count;i<length;i+=4)
            if(ews::u32(extra+i)) return false;
    } else for(int i=0;i<cells;++i) {
        auto v=ews::u32(extra+112+i*4);
        // Only depth, biome and light. All material IDs come from EWS1.
        if((v&0xffe000ffu) || (v>>17)>8) return false;
        next[grid+i]=v;
    }
    for(std::size_t i=0;i<f.count;++i) {
        const auto& tile=f.items[i];
        int x=tile.x-ox,y=tile.y-oy;
        if(tile.w!=pitch || x<0 || y<0 || x%pitch || y%pitch ||
           x/pitch>=columns || y/pitch>=17) return false;
        next[grid+x/pitch+columns*(y/pitch)] |=
            std::uint32_t(tile.id/48+1) | (std::uint32_t(tile.id)<<24);
    }
    out=next;
    return true;
}
}
