// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <cmath>

namespace eidolith::lumen::whalefall {
// WHL1 marks ten open columns in the old seabed. The skull faces out
// over the mineral cell. The lamp is two cells toward the tail.
inline constexpr unsigned kBudget=224, kGlow=16;
template<class Q>
unsigned draw(Q* dst,unsigned room,float width,float height,float x,float y,float u,
              int stage,int side,unsigned phase,bool reduced,bool foreground=false) noexcept {
    const unsigned limit=foreground?kGlow:kBudget;
    if(!dst || room<limit || stage<0 || stage>2 || phase>=240 || (side!=-1 && side!=1) ||
       !(width>0 && width<=65536 && height>0 && height<=65536 && u>=1 && u<=2048 &&
         x> -7*u && x<width+7*u && y>0 && y<height+10*u))return 0;
    const float p=u/12.f;
    const bool lit=stage>0;
    const int t=reduced?60:int(phase);
    const int glow=std::abs(60-t%120);
    unsigned n=0;
    auto bar=[&](int l,int b,int w,int h,unsigned c,int alpha=255,unsigned low=0){
        if(n>=limit)return;
        auto f=[](unsigned a,int s){return float((a>>s)&255)/255.f;};
        if(!low)low=c;
        if(side<0)l=-l-w;
        dst[n++]={x+l*p,y-(b+h)*p,x+(l+w)*p,y-b*p,
            0,0,0,0,f(c,16),f(c,8),f(c,0),alpha/255.f,
            f(low,16),f(low,8),f(low,0),alpha/255.f,0u};
    };
    constexpr unsigned ink=0x17132f, deep=0x12182c;
    const unsigned shadow=lit?0x643e64:0x302949, clay=lit?0xb97368:0x51476a;
    const unsigned bone=lit?0xffbf79:0x857997, rim=lit?0xffebae:0xb3a6bd;
    const unsigned reef=lit?0x398c92:0x324663, wave=lit?0x55ffd7:0x698fb1;
    const unsigned pearl=lit?0xebffea:0x96b2c3;
    if(foreground) {
        if(!lit)return 0;
        // Only the socket, tear and cut point cross the haze.
        bar(-4,51,8,8,wave,45+glow);
        bar(-2,53,4,4,wave);
        bar(-1,53,2,4,pearl);
        const int drop=46-(t%60)*33/60;
        bar(-1,drop,2,6,wave,132,reef);
        bar(-1,drop,2,2,pearl);
        bar(-5,0,10,1,wave,180);
        if(stage==2) {
            for(int i=0;i<3;++i) {
                bar(-5+i,6-i,3,2,bone);
                bar(2-i,6-i,3,2,bone);
            }
            bar(-1,9+glow/26,2,4,rim);
            bar(-1,3,2,2,pearl);
        }
        return n;
    }
    // Through a rent in the rock, a submerged nave with cold hanging
    // lights. Deeper towers recede behind the ribs and jaw.
    for(int j=0;j<5;++j)
        bar(-41+6*j,2,118-12*j,88+5*j,reef,22,deep);
    for(int i=0;i<7;++i) {
        const int a=i*17-38,h=20+(i*19+8)%35;
        bar(a,0,10,h,shadow,143,deep);
        bar(a+2,h,6,6,shadow,129);
        bar(a+4,h+6,2,10,clay,112);
        bar(a+4,h-8,2,5,wave,97);
    }
    for(int i=0;i<5;++i) {
        const int a=-36+24*i,b=79+(i*7)%16;
        bar(a,b,2,119-b,ink,142);
        bar(a-1,b-4,4,5,reef,177);
        bar(a,b-5,2,4,wave,126+glow);
    }
    // Paired mineral fans at the tail. The broken tip has a bite
    // missing from its upper edge.
    bar(58,76,7,10,shadow);
    for(int i=0;i<5;++i) {
        bar(57-4*i,83+3*i,7,7-i,clay,255,shadow);
        bar(58-4*i,89+2*i,6,1,bone);
        bar(63+2*i,81+4*i,6-i,6,clay,255,shadow);
        bar(67+2*i,83+4*i,1,5,rim);
    }
    // Nine scalloped vertebrae. Ribs pitch forward, narrow, then
    // rise to meet the bifurcated tail.
    constexpr int back[]={61,65,67,66,64,63,66,70,76};
    constexpr int rib[]={27,34,37,35,30,22,13,0,0};
    for(int i=8;i>=0;--i) {
        const int a=10+6*i,b=back[i],h=rib[i];
        bar(a,b-4,8,7,clay,255,shadow);
        bar(a,b+2,6,2,bone);
        bar(a+2,b+4,2,3+(8-i)/2,rim,212);
        if(!h)continue;
        bar(a-1,b-h+5,4,h-7,clay,255,shadow);
        bar(a-1,b-h+8,1,h-10,rim);
        bar(a,b-h+3,3,4,bone,200,clay);
        bar(a+2,b-h+1,3,3,clay);
        bar(a+4,b-h,2,2,wave,154);
    }
    // Long beak, deep socket and a lower jaw full of baleen teeth.
    bar(-13,40,25,26,shadow,255,ink);
    bar(-19,45,34,14,clay,255,shadow);
    bar(-28,44,20,7,bone,255,shadow);
    bar(-37,42,14,5,bone,255,clay);
    bar(-40,42,6,2,rim);
    bar(-15,54,28,10,bone,255,clay);
    bar(-10,61,19,7,bone,255,clay);
    bar(-6,67,10,2,rim);
    bar(-13,63,8,2,rim);
    bar(-17,59,6,2,rim);
    bar(-19,53,3,5,bone);
    bar(-24,51,7,2,rim);
    bar(-29,47,6,2,ink);
    bar(-14,49,6,5,shadow);
    bar(-18,48,8,2,shadow);
    bar(-4,48,9,14,ink);
    bar(-7,51,14,8,ink);
    bar(-5,60,11,1,rim);
    bar(4,49,3,3,reef);
    bar(-3,52,6,6,reef);
    bar(-2,53,4,4,wave);
    bar(-1,53,2,4,pearl);
    for(int i=0;i<7;++i) {
        const int h=std::min(9,2+i*2);
        bar(-34+3*i,42-h+i/2,1,h,bone,225,clay);
    }
    bar(-36,37,6,2,rim);
    bar(-31,34,6,3,bone);
    bar(-26,32,18,3,bone,255,clay);
    bar(-11,33,7,4,clay);
    bar(-7,35,5,5,bone,255,shadow);
    bar(-4,39,6,4,clay);
    // A fossil flipper beneath the socket and a rake of cold vents.
    for(int i=0;i<5;++i) {
        bar(5+3*i,40-4*i,5,6,bone,255,shadow);
        bar(7+3*i,44-4*i,3,1,rim);
    }
    for(int i=0;i<5;++i) {
        const int a=-37+25*i,h=7+(i*13)%13+i;
        bar(a-2,0,7,h,reef,195,ink);
        bar(a,h,2,5,wave,160);
        bar(a-3,h+3,7,1,pearl,200);
    }
    // Tiny lamp eaters filter the plankton. Their shoal turns from
    // the tail toward the paid lamp, with a three-pixel fin flicker.
    for(int j=0;j<5;++j) {
        const int beat=(t+43*j)%240;
        const int drift=std::abs(120-beat)/15;
        const int a=(lit?21:-38)+j*10+drift;
        const int b=(lit?12:82)+(j*11)%17+std::abs(15-beat%30)/6;
        bar(a,b,5,2,reef);
        bar(a,b+1,4,1,wave);
        bar(a,b,1,1,pearl);
        bar(a+5,b+(beat%30<15?1:-1),2,2,bone);
    }
    return n;
}
} // namespace eidolith::lumen::whalefall
