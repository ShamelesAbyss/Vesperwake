// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <algorithm>
#include <cstdlib>
#include <iterator>

namespace eidolith::lumen::kilnwing {
inline constexpr unsigned kBudget=64;

namespace detail {
constexpr unsigned ink=0x361e39,red=0xb43d3a,copper=0xff7836,gold=0xffcd66,
                   blue=0x3884bc,ice=0x71dcff,frost=0xe4ffff;
struct Cut { int x,up,w,h; unsigned color; };

// Profile facing the wall, in sixteenths of the open tile. The copper
// pinion and the shorter ice pinion trail the same folded keel.
constexpr Cut bird[]={
    {-4,-2,3,3,red},{-5,-3,2,3,copper},{-6,-4,2,2,gold},{-7,-6,1,3,frost},
    {-1,-2,1,3,blue},{-2,-4,1,2,ice},
    {-3,0,5,4,ink},{-2,1,5,3,blue},{-1,2,5,2,ice},{0,3,5,2,frost},
    {2,4,3,4,ink},{1,7,2,2,copper},{2,6,4,2,gold},{3,5,2,2,copper},
    {4,6,1,1,ink},{5,5,2,1,gold},{2,4,2,2,frost},{4,4,2,1,red}};
constexpr Cut vent[]={
    {-8,0,16,1,ink},{-7,1,14,1,red},{-6,1,12,1,copper},
    {-5,2,10,1,gold},{-3,2,6,1,frost},{-7,1,1,2,gold},{6,1,1,2,gold},
    {-4,3,1,3,blue},{-3,5,1,3,ice},{-2,7,2,2,ice},{0,8,3,1,frost},
    {3,7,1,1,frost},{4,5,1,2,ice},{2,4,2,1,ice},{1,5,1,1,blue}};
constexpr int lanes[]={-7,0,-4,2,-6,1,-2,-5};
} // namespace detail

// The Rust-projected top of a Lumen block is the foot. No native terrain
// probes, timers or persistent particles, even during a ride.
template<class Q>
unsigned draw(Q* dst,unsigned room,float width,float height,float x,float y,float tile,
              int side,unsigned tick,bool reducedMotion,bool rising) noexcept {
    using namespace detail;
    if(!dst || room<kBudget || (side!=1 && side!=-1) ||
       !(width>0 && width<=65536 && height>0 && height<=65536 && tile>=1 && tile<=2048 &&
         x>-tile/2 && x<width+tile/2 && y>0 && y<height+4*tile))return 0;
    const float pitch=tile/16;
    const int t=reducedMotion?0:int(tick%240);
    unsigned n=0;
    auto mark=[&](Cut p,int lift,int alpha) {
        if(side<0)p.x=-p.x-p.w;
        const float r=((p.color>>16)&255)/255.f,g=((p.color>>8)&255)/255.f;
        const float b=(p.color&255)/255.f,a=alpha/255.f;
        dst[n++]={x+p.x*pitch,y-(lift+p.up+p.h)*pitch,x+(p.x+p.w)*pitch,y-(lift+p.up)*pitch,
                  0,0,0,0,r,g,b,a,r,g,b,a,0u};
    };

    // Two uninterrupted cycles. Slip toward the wall, fade out before
    // wrapping, and leave a gap between the spark and its cooling tail.
    int phase=0;
    for(int lane:lanes) {
        const int age=(t+phase)%120;
        const int up=age/2+3,drift=lane+age/24;
        const int light=std::min({age,120-age,16})*(rising?255:177)/16;
        const bool warm=phase%30==0;
        phase+=15;
        if(!light)continue;
        mark({drift,up,1,1,warm?gold:frost},0,light);
        mark({drift-1,up-3,1,2,warm?copper:ice},0,light/2);
    }

    // A hammered lip with an ice inlay. The spiral brightens as it opens.
    const int pulse=std::abs(t%40-20);
    for(const auto& p:vent)
        mark(p,0,p.up<3?255:(rising?185:105)+3*pulse);

    // Keep the shoulder pinned to the chest. The outer edge unfolds
    // twice as far as the inner crease. Still poses retain the lift.
    const int s=rising?2+(pulse+5)/10:(25-pulse)/10;
    const int h=s/2;
    const int lift=(rising?48:38)+(std::abs(t%80-40)+5)/10;
    const Cut wing[]={
        {-2,1,3,4,copper},{-4,1+h,3,3+h,copper},{-5,2+h,3,3,copper},
        {-6,3+s,3,2,copper},{-7,4+s,2,2,copper},{-8,5+s,2,2,gold},{-8,7+s,1,1,frost},
        {-7,1+s,2,2,red},{-6,1+h,3,2,red},{-5,h,3,2,red},{-4,1,3,2,red},
        {-6,4+s,2,1,gold},{-4,3+h,2,2,gold},{-2,2+h/2,2,1+h/2,gold},{0,3,1,1,frost}};
    static_assert(std::size(vent)+2*std::size(lanes)+std::size(bird)+std::size(wing)<=kBudget);
    for(const auto& p:bird)mark(p,lift,255);
    for(const auto& p:wing)mark(p,lift,255);
    return n;
}
} // namespace eidolith::lumen::kilnwing
