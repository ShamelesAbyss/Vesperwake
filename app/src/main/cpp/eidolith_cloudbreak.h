// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <algorithm>
#include <cmath>
#include <iterator>

namespace eidolith::lumen::cloudbreak {
inline constexpr unsigned kBudget=64;

namespace detail {
// Brush marks in sixteenths of a tile, measured up from the foot.
// The fine second strand falls away from the main current.
struct Cut { int x,up,w,h,alpha; };
inline constexpr Cut plume[]={
    {-3,0,1,2,46},{-3,4,1,2,69},{-2,6,1,2,88},{-1,8,1,2,118},
    {0,10,1,2,148},{1,12,1,3,166},{0,15,1,2,130},{-1,17,1,1,81},
    {1,6,1,1,41},{2,7,1,2,64},{3,9,1,2,79},{4,11,1,4,56}};
// Keep the lip readable even when the lower strokes are between gusts.
inline constexpr Cut curl[]={
    {-4,45,1,2,43},{-4,49,1,4,75},{-3,53,1,3,104},{-2,56,1,2,124},
    {-1,58,1,1,135},{0,59,1,1,155},{1,60,1,1,166},{2,61,3,1,168},
    {5,60,1,1,147},{6,59,1,1,125},{7,56,1,3,103},{6,55,1,1,89},
    {4,54,2,1,72},{3,55,1,1,54},
    {-6,54,1,3,43},{-5,57,1,2,61},{-4,59,1,1,82},{-3,60,2,1,64},{-1,61,1,1,40}};
inline constexpr int phases[]={19,77,145,196};
static_assert(2*std::size(plume)+std::size(curl)+5*std::size(phases)<=kBudget);
} // namespace detail

// One Rust-projected cliff current. x,y are its screen-space foot and
// side points towards the high shoulder. No terrain probes or particle state.
template<class Q>
unsigned draw(Q* dst,unsigned room,float width,float height,float x,float y,float tile,
              int side,unsigned tick,bool reducedMotion,bool riding) noexcept {
    if(!dst || room<kBudget || (side!=1 && side!=-1) ||
       !(width>0 && width<=65536 && height>0 && height<=65536 && tile>=1 && tile<=2048 &&
         x>-tile && x<width+tile && y>0 && y<height+4*tile))return 0;
    const float u=tile/16;
    const int t=reducedMotion?0:int(tick%240);
    unsigned n=0;
    auto mark=[&](int l,int up,int breadth,int rise,unsigned ink,int alpha) {
        if(alpha<=0)return;
        if(side<0)l=-l-breadth;
        const float a=std::min(255,alpha)/255.f;
        const float r=((ink>>16)&255)/255.f,g=((ink>>8)&255)/255.f,b=(ink&255)/255.f;
        dst[n++]={x+l*u,y-(up+rise)*u,x+(l+breadth)*u,y-up*u,0,0,0,0,r,g,b,a,r,g,b,a,0u};
    };
    const auto thread=[&](int l,int up,const detail::Cut& stroke,int light) {
        const unsigned tint=stroke.alpha<110?0x68f0da:riding?0xe2fffa:0xb0fff0;
        mark(l,up,stroke.w,stroke.h,tint,light*(riding?5:4)/4);
    };
    // Stagger two counterturns. Fade each mark before it re-enters
    // at the foot, leaving a clear interval between the two wakes.
    for(int i=0;i<2;++i) {
        const int base=t*2/5+24*i;
        for(const auto& p:detail::plume) {
            const int up=(base+p.up)%48;
            const int fade=std::min({up,48-up,5});
            thread(i?2-p.x:-2+p.x,up,p,p.alpha*fade/5);
        }
    }
    // A glint travels all the way around the lip before the next pulse.
    int j=0;
    for(const auto& p:detail::curl) {
        const int distance=std::abs(t%80-4*j++);
        const int light=std::max(0,22-std::min(distance,80-distance));
        thread(p.x,p.up,p,p.alpha+light*2);
    }

    // Four maple keys roll from edge-on to a broad gold vane and back.
    // The dark nut stays below the sail as the outer tip changes sides.
    int i=0;
    for(int phase:detail::phases) {
        const int age=(2*t+phase)%240;
        const int up=age/4;
        const float wave=std::sin((age+phase)*.052359878f);
        const int lane=(i++%2?5:-6)+int(std::round(2*wave));
        const int spin=((t+phase)/5)%8;
        const int dir=spin<4?1:-1;
        const int reach=std::min(spin%4,4-spin%4);
        // Keep the entire vane in the one open column. Only the last
        // tile of the rise spills out over the high shoulder.
        const int cx=std::clamp(lane,-8+(dir<0?reach:0),7-(dir>0?reach:0))
                     +std::max(0,up-47)/2;
        const int a=std::min({age,240-age,21})*(riding?255:205)/21;
        mark(cx,up,1,1,0xb35b32,a);
        mark(cx,up+1,1,2,0xffac42,a);
        if(reach)mark(cx+dir,up+2,1,2,0xffcc62,a);
        if(reach==2)mark(cx+2*dir,up+2,1,2,0xffe68f,a);
        mark(cx+reach*dir,up+3+(reach>0),1,1,0xfff5b8,a);
    }
    return n;
}
} // namespace eidolith::lumen::cloudbreak
