// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <cmath>
#include <initializer_list>

namespace eidolith::lumen::hollow_sun {
// One WLD1 attachment fits the existing wildlife allocation, including
// both moths and the two ground cues. Coordinates rise from the crystal.
inline constexpr unsigned kBudget=224, kGlow=16;
template<class Q>
unsigned draw(Q* dst,unsigned room,float width,float height,float x,float y,float u,
              int stage,int side,unsigned phase,bool reduced,bool foreground=false) noexcept {
    const unsigned limit=foreground?kGlow:kBudget;
    if(!dst || room<limit || stage<0 || stage>2 || phase>=240 ||
       (stage==0?side!=0:(side!=-1 && side!=1)) ||
       !(width>0 && width<=65536 && height>0 && height<=65536 && u>=1 && u<=2048 &&
         x> -5*u && x<width+5*u && y>0 && y<height+10*u))return 0;
    const int t=reduced?30:int(phase);
    const int tide=std::abs(60-t%120);
    const float p=u/12.f;
    unsigned n=0;
    auto bar=[&](int l,int bottom,int w,int h,unsigned c,int a=255,unsigned low=0){
        if(n>=limit)return;
        auto f=[](unsigned b,int s){return float((b>>s)&255)/255.f;};
        if(!low)low=c;
        dst[n++]={x+l*p,y-(bottom+h)*p,x+(l+w)*p,y-bottom*p,
            0,0,0,0,f(c,16),f(c,8),f(c,0),a/255.f,
            f(low,16),f(low,8),f(low,0),a/255.f,0u};
    };
    const bool lit=stage!=0;
    constexpr unsigned night=0x100f24,ink=0x1b1737,iron=0x292448;
    const unsigned fog=lit?0x387486:0x344166;
    const unsigned jade=lit?0x57e0c3:0x478097;
    const unsigned mint=lit?0xc0fff0:0x81afbd;
    const unsigned copper=lit?0xbe5c40:0x594669;
    const unsigned gold=lit?0xffb849:0x817296;
    const unsigned glow=lit?0xffeb96:0xa291ad;
    const unsigned seed=lit?0xffffdf:0xa6cee5;
    auto arrow=[&](){
        if(stage==2) {
            const int b=2+t%24/8;
            const int l=12*side;
            bar(l-5,0,10,1,gold);
            for(int j=0;j<4;++j){
                bar(l-j-1,b+j,2,1,seed);
                bar(l+j,b+j,2,1,seed);
            }
            bar(l-1,b+5,2,foreground?7-b:5,gold);
        }
    };
    if(foreground) {
        if(!lit)return 0;
        // Keep the city behind terrain. Only the guaranteed dry shaft
        // and (when armed) the empty tile above the cut pierce the haze.
        bar(-4,0,8,44,jade,48,iron);
        bar(-1,0,2,44,mint,192,jade);
        bar(-4,0,8,1,mint);
        bar(-5,63,10,2,jade);
        bar(-2,60,4,8,mint);
        bar(-1,58,2,12,seed);
        arrow();
        return n;
    }
    // Terraced backlight behind a half-submerged city. The stepped
    // penumbra fades into natural bedrock beyond the side towers.
    for(int j=0;j<6;++j) {
        bar(-60+5*j,0,120-10*j,80+6*j,fog,20,night);
        bar(-47+5*j,25+3*j,94-10*j,59+2*j,lit?0xff802e:0x536692,lit?10+tide/12:7,iron);
    }
    for(int s:{-1,1}) {
        auto wing=[&](int l,int b,int w,int h,unsigned c,int a=255,unsigned low=0){
            bar(s<0?-l-w:l,b,w,h,c,a,low);
        };
        for(int j=0;j<3;++j) {
            const int l=12+j*15;
            const int h=17+((j*7+s*3+19)%13);
            wing(l,0,9,h,iron,205,night);
            wing(l+2,h,5,4,iron,188);
            wing(l+4,h+4,1,6,jade,66);
            wing(l+3,h-7,2,4,gold,138);
        }
        // Broken aqueduct. Tall ribs end in inward facing bird heads.
        wing(15,18,42,4,ink);
        wing(15,21,42,1,fog);
        wing(43,0,10,s<0?53:43,ink,255,night);
        wing(45,0,2,s<0?50:40,fog,150,night);
        wing(44,24,1,12,jade,160);
        wing(34,0,6,63,iron,255,night);
        wing(33,42,2,22,copper);
        wing(35,26,1,32,fog,190);
        wing(31,54,11,4,night);
        wing(32,57,9,1,gold);
        wing(32,58,7,11,iron);
        wing(30,65,6,6,copper);
        wing(26,65,8,3,gold);
        wing(30,68,2,2,seed);
        wing(34,69,3,8,iron);
        wing(35,76,1,7,gold);
        // Suspended water clocks. Alternate brass and verdigris.
        wing(23,32,1,30,ink);
        wing(22,30,3,4,copper);
        wing(23,27,1,5,glow);
        wing(18,26,1,17,fog);
        wing(17,26,3,2,gold);
        wing(11,0,5,22,ink,255,night);
        wing(9,14,9,2,copper);
        wing(12,17,1,4,glow);
    }
    // A ring with stepped voussoirs. Light cuts through the gap between
    // the two wheels, and three counterweights orbit the hollow centre.
    for(int s:{-1,1}) {
        for(int j=0;j<8;++j) {
            constexpr int extent[]={28,27,26,24,22,19,15,10};
            const int w=extent[j],b=64+(s<0?-4*(j+1):4*j);
            bar(-w,b,2*w,4,night);
            bar(-w+1,b,2*w-2,4,s==1?glow:copper);
            bar(-w+3,b,2*w-6,4,iron);
            if(j<7)bar(-w+4,b,2*w-8,4,lit?0x6c3542:0x222445,255,lit?0x4d2540:ink);
        }
    }
    for(int s:{-1,1}) {
        const int z=s<0?-1:0;
        bar(s*26-2,60,4,8,night);
        bar(s*26-1,62,2,4,mint);
        bar(s*5+z,95,1,18,iron);
        bar(s*5-1,100,2,6,copper);
        bar(s*5-1,105,2,2,gold);
    }
    bar(-1,91,2,27,gold,245,copper);
    bar(-3,99,6,6,ink);
    bar(-2,100,4,4,jade);
    bar(-1,98,2,8,mint);
    // Long shaft landing on the actual floor lens.
    bar(-5,0,10,43,jade,lit?44:14,iron);
    bar(-2,0,4,52,mint,lit?100:42,jade);
    bar(-1,0,2,43,seed,lit?220:70,jade);
    for(int j=0;j<3;++j) {
        const int b=6+j*8,w=3+j*2;
        bar(-w,b,w*2,2,copper);
        bar(-w+1,b+1,w*2-2,1,glow);
    }
    bar(-4,0,8,1,mint);
    // The captive sun. A lit umbra moves six pixels off the axle.
    auto sphere=[&](int cx,int cy,int r,unsigned c,int a,unsigned low) {
        bar(cx-r,cy-r/2,2*r,r,c,a,low);
        bar(cx-r+2,cy-r+4,2*r-4,2*r-8,c,a,low);
        bar(cx-r/2,cy-r,r,2*r,c,a,low);
        bar(cx-r+4,cy-r+2,2*r-8,2*r-4,c,a,low);
    };
    sphere(0,64,19,gold,lit?26+tide/4:11,copper);
    sphere(0,64,15,glow,255,copper);
    sphere(lit?-side*(5+tide/20):0,65,13,ink,255,night);
    bar(-5,63,10,2,jade);
    bar(-2,60,4,8,mint);
    bar(-1,58,2,12,seed);
    for(int j=0;j<3;++j) {
        const float a=float(t+j*80)*.026179939f;
        const int l=int(std::round(21*std::cos(a)));
        const int b=64+int(std::round(21*std::sin(a)));
        bar(l-2,b-2,4,4,ink);
        bar(l-1,b-1,2,2,jade);
        bar(l,b,1,2,seed);
    }
    // Two pale blind moths ride the downward stream in counterpoint.
    for(int s:{-1,1}) {
        const int beat=(t+(s==1?9:0))%30;
        const int b=28+std::abs((t+(s==1?60:0))%120-60)/6;
        const int l=s*(8+tide/10);
        bar(l,b-2,1,4,mint);
        for(int a:{-1,1}){
            bar(l+2*a-1,b,3,beat<14?3:1,jade);
            bar(l+3*a,b+(beat<14?2:0),1,2,seed);
        }
    }
    if(lit){
        // Paid lamp on the opposite side from the strike.
        bar(-24*side-1,12,2,10,jade,153);
        bar(-24*side-2,21,4,1,mint);
        arrow();
    }
    return n;
}
}
