// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <iterator>

namespace eidolith::lumen::swoop {
inline constexpr unsigned kBudget=80;

namespace detail {
// A swept flight feather curves past the leading boot. The outer copper
// edge tapers to a single moonlit pixel at the end of the cut.
struct Cut { int x,up,w,h; };
inline constexpr Cut edge[]={
    {-4,30,3,1},{-1,29,3,1},{2,28,2,1},{4,27,2,1},{6,26,2,1},
    {8,25,2,1},{9,24,3,1},{10,23,3,1},{11,22,3,1},{12,20,3,2},
    {13,18,3,2},{14,15,3,3},{14,11,3,4},{13,8,3,3},{12,6,3,2},
    {11,4,3,2},{10,3,3,1},{9,2,3,1},{8,1,3,1},{7,0,2,1},
    {5,-1,3,1},{3,-2,3,1},{1,-3,2,1}};
constexpr unsigned quill=7;
static_assert(std::size(edge)+20+9+3*quill+6<=kBudget);
static_assert(2*(4+8+2*quill+9)+3<=kBudget);
} // namespace detail

// The projected foot stays fixed inside each pose. Rust owns contact and
// restarts phase at zero on impact. A still cut and still landing are
// distinct even with the animation clock stopped.
template<class Q>
unsigned draw(Q* dst,unsigned room,float width,float height,float px,float py,float u,
              unsigned phase,int facing,bool impact,bool animate) noexcept {
    if(!dst || room<kBudget || phase>17 || (facing!=1 && facing!=-1) ||
       !(width>0 && width<=65536 && height>0 && height<=65536 && u>=1 && u<=2048 &&
         px>-2*u && px<width+2*u && py>-u && py<height+3*u))return 0;
    constexpr unsigned copper=0xff7c3f,honey=0xffbf50,cream=0xfff5bc,
                       teal=0x56e3dc,moon=0xdcfff8;
    const int t=animate?int(phase):impact?5:9;
    const float pitch=u/16;
    unsigned n=0;
    auto mark=[&](int x,int up,int wide,int tall,unsigned ink,int alpha) {
        if(facing<0)x=-x-wide;
        const float a=alpha/255.f,r=((ink>>16)&255)/255.f,g=((ink>>8)&255)/255.f,b=(ink&255)/255.f;
        dst[n++]={px+x*pitch,py-(up+tall)*pitch,px+(x+wide)*pitch,py-up*pitch,
                  0,0,0,0,r,g,b,a,r,g,b,a,0u};
    };
    auto feather=[&](int x,int up,int dir,bool cool,int alpha) {
        auto vane=[&](int dx,int dy,int span,int rise,unsigned ink) {
            mark(x+(dir<0?-dx-span:dx),up+dy,span,rise,ink,alpha);
        };
        vane(0,0,1,2,cool?teal:copper);
        vane(1,2,2,1,cool?teal:copper);
        vane(1,3,3,1,cool?moon:honey);
        vane(2,4,2,1,cool?moon:cream);
        vane(4,4,1,1,cool?teal:copper);
        vane(3,5,2,1,cool?teal:honey);
        vane(5,6,1,1,cool?moon:cream);
    };
    if(!impact) {
        // Open at the shoulder, follow through at the feet. The narrow
        // reflected slash stops short of the tip of the primary.
        const int last=std::min(int(std::size(detail::edge)),9+2*t);
        const int drop=std::max(0,6-t);
        for(int i=std::max(0,t-9);i<last;++i) {
            const auto& p=detail::edge[i];
            const int a=std::min(255,95+12*i);
            const int up=p.up+drop;
            mark(p.x,up,p.w,p.h,i<10?teal:moon,a);
            if(i<20)mark(p.x+p.w,up,1,p.h,i<15?copper:honey,a*4/5);
            if(i>=10 && i<19)
                mark(p.x-4,up+2,1,p.h,i<15?honey:teal,a/2);
        }
        feather(7,23-t/2,-1,false,221);
        feather(1,18-t/2,-1,true,144);
        feather(18,15-t/2,1,false,194);
        for(int i=0;i<3;++i) {
            const int x=8+6*i,y=31-5*i-t;
            mark(x,y,1,3,i==1?cream:moon,181);
            mark(x-1,y+1,3,1,i==1?honey:teal,141);
        }
        return n;
    }

    // Two sprays share a ground plane. The leading talon throws the
    // longer fan. The swept feathers arc up, turn and fall through it.
    const int a=std::min(255,24*(18-t));
    const int lift=(t+2)*(18-t);
    if(t<6) {
        mark(-2,0,4,3,cream,a);
        mark(-1,3,2,7-t,moon,a);
        mark(-4,2,8,1,honey,a);
    }
    for(int dir:{-1,1}) {
        auto ray=[&](int offset,int up,int span,int rise,unsigned ink,int alpha) {
            mark(dir<0?-offset-span:offset,up,span,rise,ink,alpha);
        };
        const int lead=dir>0?3:0;
        const int run=6+t+lead;
        ray(0,0,run,1,honey,a);
        ray(1,1,run/2,1,cream,a);
        ray(run+1,0,3,1,teal,a/2);
        ray(run+5,1,1,1,honey,a*2/3);
        for(int i=0;i<8;++i) {
            const int x=1+i*(run+4)/10;
            const int h=2+i*(11+lead)/10;
            ray(x,h,1+(7-i)/3,2,i<3?cream:i<6?copper:honey,a*(9-i)/10);
        }
        feather(dir*(run-1),2+lift*(9+lead)/100,dir,true,a);
        feather(dir*(run/2+1),5+lift*(16-lead)/100,t<11?dir:-dir,false,a*4/5);
        for(int i=0;i<3;++i) {
            const int x=3+(i+1)*(t+3)/3+lead;
            const int y=3+lift*(23-6*i)/100+(dir>0?i:0);
            ray(x,y,1,3,i==1?moon:cream,a);
            ray(x-1,y+1,3,1,i==1?teal:honey,a*3/4);
            ray(x+3,y-2,1,1,copper,a);
        }
    }
    return n;
}
} // namespace eidolith::lumen::swoop
