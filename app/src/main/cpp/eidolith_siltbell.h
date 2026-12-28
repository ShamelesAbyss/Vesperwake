// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <cmath>

namespace eidolith::lumen::siltbell {
// SIL1. A weathered copper nautilus above the clay plug. Its long
// siphon points to the wash. Only Rust's liquid cell fills the pan.
inline constexpr unsigned kBudget=144, kGlow=16;
template<class Q>
unsigned draw(Q* dst,unsigned room,float width,float height,float x,float y,float u,
              int stage,int side,int level,unsigned phase,bool reduced,bool front=false) noexcept {
    const unsigned limit=front?kGlow:kBudget;
    if(!dst || room<limit || stage<0 || stage>5 || phase>=240 || (side!=-1 && side!=1) ||
       level<0 || level>1000 || (stage<4 && level!=0) || (stage==5)!=(level==1000) ||
       !(width>0 && width<=65536 && height>0 && height<=65536 && u>=1 && u<=2048 &&
         x> -3*u && x<width+3*u && y> -2*u && y<height+3*u))return 0;
    const float p=u/16.f;
    unsigned n=0;
    const int t=reduced?36:int(phase);
    const int beat=std::abs(30-t%60);
    auto bar=[&](int l,int b,int w,int h,unsigned c,int a=255,unsigned low=0){
        if(n>=limit || h<1 || w<1)return;
        auto f=[](unsigned v,int s){return float((v>>s)&255)/255.f;};
        if(!low)low=c;
        if(side<0)l=-l-w;
        dst[n++]={x+l*p,y-(b+h)*p,x+(l+w)*p,y-b*p,
            0,0,0,0,f(c,16),f(c,8),f(c,0),a/255.f,
            f(low,16),f(low,8),f(low,0),a/255.f,0u};
    };
    constexpr unsigned ink=0x160f29, bark=0x422440, copper=0xb4654b, amber=0xffba63;
    constexpr unsigned blue=0x23c3d5, jade=0x349094, sea=0x143453, milk=0xf3fff4;
    const bool open=stage>=4;
    const unsigned wick=open?0x85ffdf:stage==3?amber:0xd1a6ff;
    if(front) {
        // Cast the current across the lip, never cover the terrain with
        // painted liquid. The thin line follows a genuine filled cell.
        if(open) {
            if(level) {
                const int h=(16*level+999)/1000;
                bar(9,h-17,14,1,blue,200);
                bar(10+(t/8)%5,h-17,5,1,milk);
                bar(18,h-17,2,1,wick);
            }
            for(int i=0;i<3;++i) {
                const int rise=(t+i*17)%45;
                bar(11+i*4+rise%3,1+rise/3,1,1,i==0?amber:milk,245-rise*4);
            }
        } else {
            const int target=stage==3?0:16;
            const int b=(stage==1 || stage==2)?-16:0;
            // A gold open cup for lining, ivory chisel marks for digging.
            const unsigned key=stage==2?amber:milk;
            bar(target-6,b-2,12,1,wick,185);
            for(int d:{-1,1}) {
                bar(target+d*5,b-4,1,3,key);
                bar(target+(d==1?3:-5),b-5,3,1,key);
            }
            const int tip=b+beat/10;
            if(stage==2) {
                bar(target-4,tip-12,8,6,ink,220);
                bar(target-3,tip-11,6,4,amber,255,copper);
                bar(target-2,tip-7,4,1,milk);
                bar(target-3,tip-10,1,3,amber);
                bar(target+1,tip-11,2,1,bark);
            } else {
                bar(target-1,tip,2,2,wick);
                bar(target-2,tip+1,4,2,milk);
                bar(target-4,tip+3,8,1,wick);
            }
        }
        bar(2,19,5,5,wick,50+beat*2);
        bar(3,20,3,3,wick);
        bar(4,21,1,1,milk);
        const int drop=stage==0?10-(t%30)*3/30:9-(t%30)*9/30;
        bar(15,drop,2,2,wick,205);
        bar(15,drop,1,1,milk);
        return n;
    }

    // The pediment carries a pair of turned feet. Patina collects in
    // the low flutes and under the lip of the copper shell.
    const int glint=beat/9;
    bar(-7,0,14,3,ink);bar(-5,2,11,4,ink);bar(-4,6,8,6,ink);
    bar(-6,1,12,1,jade);bar(-4,3,9,2,copper);bar(-3,5,6,6,jade,255,sea);
    bar(-1,5,2,6,amber,245,copper);bar(-5,8,11,2,bark);
    bar(-4,9,10,1,amber);bar(3,4,2,1,amber);
    bar(5,3,6,2,ink);bar(9,4,4,3,jade);bar(11,6,2,2,blue);
    bar(7,4,3,1,jade);bar(6,2,3,1,sea);
    // A small fan of reed heads rises from behind the spout.
    for(int i=0;i<3;++i) {
        const int px=14+3*i;
        const int h=i==1?30:i==0?26:21;
        bar(px,14,1,h-14,jade,230,sea);
        bar(px-1,h-2,3,4,sea);
        bar(px-1,h,2,3,jade);
        bar(px,h+2,1,1,wick,145+beat*3);
        bar(px-4,14,4,1,sea);
    }
    // Scalloped whorl. Raised ribs catch the moving glint in sequence.
    bar(-9,19,24,7,ink);bar(-8,16,22,13,ink);bar(-6,14,18,17,ink);
    bar(-4,12,14,21,ink);bar(-1,11,9,23,ink);
    bar(-8,20,22,5,bark);bar(-7,17,20,11,copper,255,bark);
    bar(-5,15,16,15,copper,255,sea);bar(-3,13,12,19,copper,255,bark);
    bar(-1,12,8,21,copper,255,sea);
    bar(-7,22,3,5,amber,255,copper);bar(-5,27,4,2,amber);
    bar(-3,29,11,2,amber);bar(0,31,6,2,amber);
    bar(8,27,2,4,copper);bar(10,25,2,3,amber);
    bar(-6,21,3,1,bark);bar(-5,24,3,1,bark);
    bar(-4,26,2,1,bark);bar(-2,25,2,1,bark);
    bar(-2,28,1,2,copper);bar(-1,27,1,2,bark);
    bar(2,27,1,5,copper);bar(6,27,1,4,copper);
    bar(9,26,2,1,bark);bar(11,23,2,1,bark);
    bar(-6,26,1,2,glint==0?milk:amber);bar(-4,28,2,1,glint==0?milk:amber);
    bar(0,31,2,1,glint==1?milk:amber);bar(4,31,2,1,glint==2?milk:amber);
    bar(8,29,1,2,glint==3?milk:amber);
    bar(-6,18,3,1,jade);bar(-4,15,4,2,jade);bar(-1,14,5,1,blue);
    bar(4,13,5,2,jade);bar(9,15,3,3,blue);bar(12,18,1,5,jade);
    // The spiral tightens around the pearl, leaving an unlit seam
    // between bright turns so it reads even under the water tint.
    bar(-3,19,14,6,ink);bar(-2,17,12,10,ink);bar(0,16,8,12,ink);
    bar(-2,20,2,4,jade);bar(-1,18,3,2,jade);bar(1,17,6,1,blue);
    bar(7,17,2,2,jade);bar(9,19,1,5,jade);bar(8,23,1,2,amber);
    bar(6,25,2,1,copper);bar(1,25,5,2,amber,255,copper);
    bar(0,23,2,2,amber);bar(1,21,1,2,copper);
    bar(3,20,3,3,wick);bar(4,21,1,1,milk);
    // A curved spout aimed at the excavator's cup.
    bar(8,10,4,4,ink);bar(11,12,5,4,ink);
    bar(14,10,5,6,ink);bar(12,14,5,1,amber);
    bar(10,12,4,2,copper);bar(13,13,5,1,copper);
    bar(14,11,4,2,jade);bar(15,10,2,1,wick);bar(11,13,2,1,amber);
    if(open) {
        bar(14,0,3,10,blue,145,sea);
        for(int i=0;i<3;++i)bar(14+i,(t/3+4*i)%8,1,2,milk,170);
    }
    for(int i=0;i<3;++i) {
        const int px=-8+7*i;
        const int h=32+(t/4+7*i)%12;
        bar(px,h,2,2,blue,110);bar(px,h+1,1,1,milk,185);
    }
    return n;
}
}
