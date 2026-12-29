// SPDX-License-Identifier: Apache-2.0
#pragma once

#include "eidolith_summits.hpp"

namespace eidolith::lumen::blight_sky {
// BW plus four bits of appearance and four of coverage. Only the local
// WLD1 station authorises this. Neither world seed nor weather selects a side.
constexpr unsigned prefix=0x425700u;
inline unsigned read(float word) noexcept {
    if(!(word>=float(prefix+16) && word<=float(prefix+255)))return 0;
    const auto tag=unsigned(word);
    if(float(tag)!=word || ((tag&8u) && !(tag&4u)))return 0;
    return tag-prefix;
}
using Ink=std::uint32_t;
struct Lacquer {Ink shade,face,lip,lamp;};

template<class S> struct Ruin {
    S& s;
    float x,y,p;
    unsigned key;
    Lacquer dusk,amber;
    void stone(float left,float base,float right,float top,Ink tint) const noexcept {
        s.bar(x+left*p,y-top*p,x+right*p,y-base*p,tint);
    }
    void light(float left,float base,float right,float top,Ink low,Ink high) const noexcept {
        s.wash(x+left*p,y-top*p,x+right*p,y-base*p,high,low);
    }
    // A broken observatory. The split lens hovers between the ruins of
    // both halves. A spire's original foot remains buried in its socket.
    void spindle(float at,float height,float wave) const noexcept {
        const float z=height+wave;
        stone(at-4,0,at+4,height-6,dusk.shade);
        stone(at-3.7f,0,at-1.4f,height-6,dusk.face);
        stone(at-4.5f,height-7,at+4.5f,height-6,dusk.lip);
        stone(at+1,z-4,at+3,z-1,dusk.lamp);
        stone(at-3,z,at+3,z+10,dusk.shade);
        for(int i=0;i<4;++i){
            const float w=3.75f-i;
            stone(at-w,z+10+3*i,at+w,z+13+3*i,dusk.face);
        }
        light(at-1,z+2,at+1,z+9,dusk.face,dusk.lamp);
        if(s.quality>=2) {
            stone(at+1,z+3,at+2,z+8,dusk.lip);
            stone(at-5,z,at+5,z+1,dusk.lip);
            stone(at-4,z+10,at-2,z+13,dusk.lamp);
            light(at-3,3,at-2,height-10,dusk.face,dusk.lip);
        }
    }
    // Rot grows through a sunken dome. Sap shines along the live roots
    // down to the lintel and the amber fruit hangs from the last branches.
    void hive(float at,float height,float wave) const noexcept {
        stone(at-7,0,at+7,height,amber.shade);
        stone(at-7,0,at-3,height,amber.face);
        stone(at-9,height-3,at+9,height,amber.lip);
        for(int j=0;j<6;++j){
            const float w=8-j*j*.24f;
            const float z=height+j*2;
            stone(at-w,z,at+w,z+2,amber.face);
            if(s.quality>=2)stone(at-w,z,at-w+2,z+2,amber.lip);
        }
        stone(at-1,height+12,at+1,height+16,amber.lamp);
        for(float dir:{-1.f,1.f}) {
            const float mid=at+dir*3.5f;
            light(mid-1,5,mid+1,height-5,amber.face,amber.lamp);
        }
        for(int j=0;j<7;++j) {
            const float mid=at+4.f*std::sin(j*.85f+wave*.18f);
            const float z=(height-1)*j/7;
            stone(mid-2,z,mid+1,z+height/7+1,amber.face);
            if(s.quality>=2 && j%2)stone(mid-2,z,mid-1,z+height/7+1,amber.lip);
        }
        if(s.quality>=3)for(float dir:{-1.f,1.f}){
            const float mid=at+dir*8;
            const float z=height-9-dir*wave;
            stone(mid-.45f,z,mid+.45f,height-3,amber.shade);
            stone(mid-1,z-2,mid+1,z,amber.lamp);
        }
    }
    void draw(unsigned word,float phase) const noexcept {
        const bool rot=word&1u,both=word&2u,shelter=word&4u,restored=word&8u;
        const auto own=rot?amber:dusk;
        const float wave=1.47f*std::sin(s.t+phase);
        const float age=float((key>>4)&3u);
        if(s.quality>=2) {
            // Small, quiet reflected light. No screen-space flare.
            const auto color=own.lamp&0xffffffu;
            const auto glow=color|((shelter?24u:49u)<<24);
            light(-17,18,17,47,glow,color);
            light(-17,0,17,18,color,glow);
        }
        if(s.region>=9) {
            // The gallery rests on a high rib. Let it vanish into the
            // existing talus rather than drawing an invented walkable floor.
            const float drop=std::max(0.f,(s.h*.84f-y)/p);
            for(int j=-2;j<=2;++j) {
                const float l=j*6.f;
                const float depth=drop*(1.f-.19f*std::abs(j));
                light(l-3,-depth,l+3,0,own.shade&0xffffffu,own.shade);
                if(s.quality>=2)light(l-3,-depth*.7f,l-2,0,own.face&0xffffffu,own.face);
            }
        } else light(-20,-13,20,0,own.shade&0xffffffu,own.shade);
        stone(-18,0,18,3,own.face);
        stone(-12,3,12,16,own.shade);
        stone(-6,0,6,20,own.shade);
        // In Convergence a single step may change the side holding
        // the gate. Keep both towers planted; the seal and light change.
        if(!rot || both)spindle(-10,26.f+age,wave);
        else if(s.quality>=2)hive(-11,15+age,-wave);
        if(rot || both)hive(10,28.f+age,wave);
        else spindle(11,17+age,-wave);
        if(both) {
            // Opposed broken ribs meet over the current side's gate.
            for(int j=0;j<6;++j) {
                const float at=j*1.85f;
                const float z=22+(4-j*.38f)*j;
                stone(-12+at,z,-9+at,z+4,dusk.lip);
                stone(9-at,z,12-at,z+4,amber.lip);
            }
            stone(-2,31,2,34,own.lamp);
        } else if(rot) {
            for(int j=0;j<5;++j) {
                const float step=1.09f*j;
                stone(-12+step,19+j*3,5-step,22+j*3,amber.face);
                stone(-12+step,21+j*3,-9+step,22+j*3,amber.lip);
            }
        } else {
            // Broken prisms of an octagonal lens drift as one.
            if(s.quality>=2){
                stone(-5,20,-3,25,dusk.face);
                stone(3,20,5,23,dusk.lip);
            }
            const float z=32+wave;
            for(int j=0;j<8;++j) {
                if(j==3 || j==6)continue;
                const float a=j*.78539816f+s.t;
                const float u=6.f*std::cos(a),v=z+6.f*std::sin(a);
                stone(u-1,v-1,u+1,v+1,dusk.lip);
            }
            stone(-1,z-2,1,z+2,dusk.lamp);
        }
        stone(-5,17,5,19,own.lip);
        if(shelter) {
            const Ink silk=restored?0xedfff5bc:0xc7edc491;
            for(float side:{-1.f,1.f}) {
                const float u=side*4;
                stone(u-1,8,u+1,16,silk);
                if(restored)stone(u-2,12,u+2,13,silk);
            }
            if(restored)light(-3,0,3,15,0x12ffe698,0xe5fff1bc);
        } else light(-1.5f,4,1.5f,15,own.face,own.lamp);
    }
};

template<class S> void draw(S& s,unsigned tag) noexcept {
    if(!tag || !s.quality)return;
    const bool cave=s.region>=9;
    // Use the coastal datum limits on both sides of a surface crossing.
    // A steep bank otherwise shifts one copy of the gate vertically.
    const float base=cave?s.h:std::clamp(s.base,s.h*.14f,s.h*.85f);
    const float d=std::min({s.u,s.w*.054f,base/16.f});
    if(d<2)return;
    // Adjacent skies are painted together during a reversal. The same
    // station must occupy the same signed plot in both commands, even
    // when the neighboring skyline uses a different landmark cadence.
    // Two sites at most, including the outermost clipped edge. The
    // largest restored amber district fits in 96 strokes even in a cave.
    const float step=s.w*(cave?.86f:.91f);
    const summits::Drift plots(.0039*double(s.eye)+(s.seed%85)/85.+.505,s.w,step);
    const float low=cave?s.h*.61f:base-d*6.7f;
    const float opacity=s.opacity;
    // Only this atmospheric layer fades in with the confirmed local contact.
    // The caller's sky opacity still applies during a biome reversal.
    s.opacity*=float(tag>>4)/15.f;
    for(int i=0;i<=2;++i) {
        const auto key=summits::grain(unsigned(plots.first+i)^s.seed^0x6372u);
        const float x=plots.edge(i,step);
        const float p=d*(.136f+.007f*(key%5));
        if(x+20*p<=0 || x-20*p>=s.w)continue;
        const float phase=float(key%53);
        const float pulse=.5f+.5f*std::sin(s.t*2+phase);
        const auto bright=unsigned(177.f+pulse*62.f)<<24;
        const Lacquer dusk{s.lit(0xc628193b,0xce3b235e),s.lit(0xcb553881,0xcc72569b),
                           s.wet(0xd9b888ff,0xcda575e4),bright|0xf4caffu};
        const Lacquer amber{s.lit(0xc6362538,0xcc60374a),s.lit(0xd077483c,0xc897553c),
                            s.wet(0xe7e59634,0xcdd68e44),bright|0xffe092u};
        s.group([&] {Ruin<S>{s,x,low,p,key,dusk,amber}.draw(tag,phase);});
    }
    s.opacity=opacity;
}
} // namespace eidolith::lumen::blight_sky
