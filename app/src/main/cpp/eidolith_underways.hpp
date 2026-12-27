// SPDX-License-Identifier: Apache-2.0
#pragma once

#include "eidolith_cellars.hpp"
#include <algorithm>
#include <cmath>
#include <cstdint>

namespace eidolith::lumen::underways {

inline unsigned mix(unsigned k) noexcept {
    k^=k>>16; k*=0x7feb352du; k^=k>>15; k*=0x846ca68bu;
    return k^(k>>16);
}
using Color=std::uint32_t;
struct Light { Color high, core, foot, shadow, stone, border, spark; };
// TRL1 order. Cave air and the depth wash will dim these colors again.
constexpr Light ink[]={
    {0xff161626,0xff726244,0xff21152c,0xff302033,0xff613935,0xffad7560,0xffffd879}, // heartwood
    {0xff170f31,0xff78518e,0xff19132f,0xff332447,0xff694865,0xffe18eaa,0xffa7ffcd}, // spores
    {0xff10142d,0xff346682,0xff0d1531,0xff161f3c,0xff283c5c,0xff5f97a9,0xff8fe4ea}, // slate
    {0xff160f32,0xff6456a5,0xff182035,0xff302458,0xff584b9a,0xff889bec,0xff9fffe9}, // crystal
    {0xff20132a,0xff836455,0xff201428,0xff372638,0xff594151,0xffb47b4b,0xffffc474}, // brass
    {0xff1a101f,0xff713546,0xff381728,0xff241b32,0xff422640,0xffac4745,0xffff9145}, // crust
    {0xff211027,0xffb5432b,0xff391223,0xff32142b,0xff62243a,0xffea5944,0xffffb647}  // kiln
};

template<class S> void root(S& s,Light a,float x,float floor,float d,unsigned key) noexcept {
    const float tilt=(key&1)?1.f:-1.f;
    const float base=s.h/18;
    for(int branch=-1;branch<=1;branch+=2) {
        const float depth=floor*(branch<0?.72f:.49f);
        for(int i=0;i<14;i++){
            const float bend=i/13.f;
            const float center=x+tilt*d*std::sin(bend*4)+branch*(d*.32f+3.42f*d*bend*bend);
            const float top=i*depth/14;
            const float r=d*(1.17f-.69f*bend);
            s.bar(center-r,top,center+r,top+depth/14+base*.18f,a.shadow);
            s.bar(center-r,top,center-r+d*.21f,top+depth/14+base*.18f,a.stone);
        }
        // The suspended pods swing a little while their anchors stay put.
        const float peg=x+branch*d*(1.31f+(key%4)*.39f);
        const float y=depth+std::sin(s.t*3+float(key%19))*d*.13f;
        s.bar(peg-d*.08f,0,peg+d*.08f,y,a.stone);
        s.wash(peg-d*.73f,y-d*.41f,peg+d*.73f,y+d*.86f,0x00ffc06a,0x37ffab3c);
        s.wash(peg-d*.42f,y,peg+d*.42f,y+d*.96f,a.border,a.spark);
        s.bar(peg-d*.26f,y-d*.18f,peg+d*.26f,y+d*1.16f,a.spark);
    }
}

template<class S> void cap(S& s,Light a,float x,float y,float d,unsigned key) noexcept {
    const float crown=y-d*(4.7f+.72f*(key%8));
    const float lean=(key&1 ? -1.f:1.f)*.31f*d;
    s.wash(x-.55f*d,crown,x+.55f*d,y,a.stone,a.shadow);
    s.wash(x-.55f*d,crown,x-.31f*d,y,a.spark,a.stone);
    for(int i=0;i<8;i++){
        const float r=d*std::sqrt(64.f-(7.5f-i)*(7.5f-i))*.46f;
        const float top=crown+(i-8)*d*.29f;
        const float shift=lean*(8-i)*.39f;
        s.bar(x+shift-r,top,x+shift+r,top+.29f*d,i<3?a.border:a.shadow);
        s.bar(x+shift-r,top,x+shift-r*.72f,top+.29f*d,i<3?a.spark:a.stone);
    }
    s.bar(x-3.89f*d,crown,x+3.87f*d,crown+.28f*d,a.border);
    for(int i=-5;i<=5;i++){
        const float xx=x+.63f*d*i;
        const float h=(1.5f-.21f*std::abs(i))*d;
        s.wash(xx-.18f*d,crown,xx+.18f*d,crown+h,a.spark,a.stone);
        if((key>>(i+5))&1u) {
            s.bar(xx-.12f*d,crown-.81f*d,xx+.1f*d,crown-.61f*d,a.border);
            const float t=s.t*.477464829f+.31f*float(i+5);
            const float drop=crown+h+d*(t-std::floor(t));
            s.bar(xx-.06f*d,drop,xx+.06f*d,drop+.15f*d,a.spark);
        }
    }
}

template<class S> void arch(S& s,Light a,float x,float y,float d,unsigned key,bool brass) noexcept {
    const float sill=y-(4.6f+.57f*(key%7))*d;
    const float radius=d*(3.5f+.26f*(key%6));
    const float wide=d*.81f;
    const float broken=key%3==0 ? d*2.4f : 0;
    for(int side=-1;side<=1;side+=2) {
        const float l=x+side*radius;
        const float top=sill+(side==1 ? broken : 0);
        s.wash(l-wide,top,l+wide,y,a.stone,a.shadow);
        s.bar(l-wide,top,l-.6f*d,y,a.border);
        for(int i=0;i<4;++i){
            const float band=top+i*d;
            s.bar(l-wide*1.1f,band,l+wide*1.1f,band+d*.17f,a.shadow);
        }
        if(side==1 && broken>0) continue;
        for(int i=0;i<9;i++){
            const float u=1.f-(i+.5f)/9;
            const float r=std::sqrt(1.f-u*u)*radius;
            const float left=x+side*r;
            const float high=sill-(9-i)*radius/9;
            s.bar(left-wide,high,left+wide,high+radius/9+1,a.stone);
            s.bar(left-wide,high,left-wide+d*.16f,high+radius/9+1,a.border);
        }
    }
    if(!broken){
        s.bar(x-1.2f*d,sill-radius,x+1.2f*d,sill-radius+.53f*d,a.stone);
        s.bar(x-.4f*d,sill-radius-.4f*d,x+.4f*d,sill-radius+.81f*d,a.border);
        s.bar(x-.12f*d,sill-radius-.1f*d,x+.12f*d,sill-radius+.59f*d,a.spark);
    }
    if(!brass){
        for(int i=-3;i<=3;i++) {
            const float column=x+i*.84f*d;
            const float y0=sill+d*(2-.7f*std::abs(i));
            s.wash(column-d*.25f,y0,column+d*.26f,y0+5*d,0x78255679,0x00265776);
            const float fall=s.t*.63661977f+.31f*(i+3);
            const float top=y0+d*(fall-std::floor(fall))*2;
            s.wash(column,top,column+d*.09f,top+.61f*d,a.border,0x0036b0c7);
        }
        return;
    }
    // An incomplete astronomical dial with a slow passing shaft of light.
    const float cy=sill+d*.39f;
    const float p=radius*.5f;
    for(int i=0;i<22;i++){
        const float angle=i*.2617994f+float(key%11);
        const float xx=x+p*std::cos(angle), yy=cy+p*std::sin(angle);
        const float size=i%3==0?.26f*d:.15f*d;
        s.bar(xx-size,yy-size,xx+size,yy+size,i%3==0?a.spark:a.border);
    }
    const float needle=s.t*2+float(key%17);
    for(int i=0;i<9;i++){
        const float xx=x+p*std::cos(needle)*i/9, yy=cy+p*std::sin(needle)*i/9;
        s.bar(xx-d*.12f,yy-d*.12f,xx+d*.12f,yy+d*.12f,a.spark);
    }
}

template<class S> void geode(S& s,Light a,float x,float y,float d,unsigned key) noexcept {
    for(int j=-1;j<=1;j++) {
        const float length=(j?3.9f:7.5f)*d+((key>>((j+1)*4))%8)*.65f*d;
        for(int i=0;i<11;i++) {
            const float span=d*(i<4?.23f+i*.24f:.96f);
            const float xx=x+j*d*(3.88f-i*.28f);
            const float yy=y-length+i*length/11;
            const float ridge=xx+span*((key&1?.5f:.23f)-.097f*i);
            s.bar(xx-span,yy,ridge,yy+length/11,i==1?a.spark:a.border);
            s.bar(ridge,yy,xx+span,yy+length/11,i<4?a.stone:a.shadow);
            if(i<5 || i==9) s.bar(xx-span,yy,xx-span+.13f*d,yy+length/11,a.spark);
        }
        const float shaft=x+j*d*3.88f;
        const float halo=(.39f+.15f*std::sin(s.t*5+float(key%13)+j))*d;
        s.bar(shaft-halo,y-length-d*.05f,shaft+halo,y-length+d*.1f,a.spark);
        s.bar(shaft-.06f*d,y-length-halo,shaft+.06f*d,y-length+halo,a.spark);
    }
}

// Suspended glass pots between the Infernum keeps. They turn up in
// the same gap on the return trip. Only flowing glass and kiln light
// use the field clock, never the chains, walls or silhouettes.
template<class S>
void glassworks(S& s,Light a,float d,float stride,float travel,float vertical) noexcept {
    const int first=int(std::floor(travel));
    // At most three pots intersect the viewport: 2.434 strides across,
    // plus <=.432 for both halos and .076 of anchor jitter. Check the
    // neighboring spans too so scrolling never pops a clipped pot.
    for(int i=-1;i<=3;++i) {
        const unsigned key=mix(s.seed^unsigned(first+i)^0x7cc81u);
        const float x=(first+i-travel+.47f+.019f*(key%5))*stride;
        const float radius=(1.41f+.14f*((key>>4)%5))*d;
        if(x+radius*1.5f<=0 || x-radius*1.5f>=s.w) continue;
        const float rim=s.h*(.315f+.022f*((key>>5)%11))-vertical;
        const float foot=rim+1.15f*radius;
        const float phase=s.t*.63661977f+(key%419)/419.f;
        const float q=phase-std::floor(phase);
        const float flare=.5f+.5f*std::sin(s.t*4+float(key%31));
        for(int k=0;k<3;++k) {
            const float halo=radius*(1.32f+.18f*flare-.36f*k);
            s.wash(x-halo,rim-1.53f*radius,x+halo,rim,0x00ff8736,0x24ff8736);
            s.wash(x-halo,rim,x+halo,foot+1.26f*radius,0x24ff8736,0x00ff8736);
        }
        for(int side=-1;side<=1;side+=2) {
            const float pin=x+side*radius*.83f;
            s.wash(pin-.07f*d,0,pin+.08f*d,rim,a.shadow,a.stone);
            for(int j=1;j<=3;++j) {
                const float band=rim-radius*j*.45f;
                s.bar(pin-.11f*d,band,pin+.11f*d,band+.16f*d,a.shadow);
            }
            s.bar(pin-.14f*d,rim-.18f*radius,pin+.14f*d,rim,a.border);
        }
        for(int j=0;j<5;++j) {
            const float half=radius*(1.f-.042f*j*j);
            const float y=rim+radius*j*.23f;
            s.bar(x-half,y,x+half,y+.23f*radius,a.shadow);
            s.bar(x-half,y,x-half+.23f*radius,y+.23f*radius,j==4?a.border:a.stone);
        }
        for(int j=-1;j<=1;++j) {
            const float vent=x+.37f*j*radius;
            const float height=radius*(j==0 ? .74f : .45f);
            s.wash(vent-.059f*radius,rim,vent+.059f*radius,rim+height,a.border,a.shadow);
        }
        s.bar(x-1.12f*radius,rim-.17f*d,x+1.12f*radius,rim,a.border);
        s.bar(x-.77f*radius,rim-.15f*d,x+.77f*radius,rim,a.spark);
        s.bar(x-.39f*radius,foot,x+.39f*radius,foot+.13f*d,a.border);
        const float run=std::max(d*2.75f,s.h*.86f-foot);
        if(key&1u) {
            s.wash(x-d*.18f,foot,x+d*.19f,foot+run,a.border,0x00ff7536);
            s.wash(x-d*.08f,foot,x+d*.07f,foot+run,a.spark,0x00ff9132);
        }
        const float drop=foot+run*q*q;
        s.wash(x-.093f*d,drop,x+.093f*d,drop+d*(.19f+q*.45f),a.spark,0x1aff7536);
    }
}

template<class S> void furnace(S& s,Light a,float x,float y,float d,unsigned key,bool kiln) noexcept {
    for(int j=-4;j<=4;j++) {
        const unsigned column=(key>>(j+4))&7u;
        const float xx=x+j*1.06f*d;
        const float top=y-(2.5f+.68f*column)*d;
        s.wash(xx,top,xx+1.05f*d,y,a.stone,a.shadow);
        s.bar(xx,top,xx+1.05f*d,top+.21f*d,a.border);
        s.wash(xx+.87f*d,top,xx+1.05f*d,y,a.shadow,a.border);
        if(column<=3) s.wash(xx+.06f*d,top,xx+.19f*d,y,a.spark,0x00f57b35);
    }
    if(!kiln)return;
    if(key%3==1) {
        // Some of the keep is broken. A narrow spill of molten glass
        // replaces the full gate between the outlying bastions.
        for(int j=0;j<8;j++) {
            const float xx=x+(j-4)*.36f*d;
            const float drop=y-(9.72f-j*.48f)*d;
            s.bar(xx,drop,xx+.36f*d,y,a.shadow);
            s.wash(xx+.08f*d,drop,xx+.18f*d,y,a.spark,a.border);
            const float fall=s.t*.63661977f+.093f*j;
            const float v=fall-std::floor(fall);
            const float top=drop+(y-drop-d)*v*v;
            s.wash(xx+.04f*d,top,xx+.22f*d,top+d,0x00ff8933,a.spark);
        }
        return;
    }
    const float crown=y-(11.2f+.43f*(key%5))*d;
    for(int side=-1;side<=1;side+=2) {
        const float xx=x+side*2.27f*d;
        const bool ruin=key%3==2 && side==((key&1u)?1:-1);
        const float rim=crown+(ruin ? 3.45f*d : 0.f);
        s.wash(xx-.84f*d,rim,xx+.84f*d,y,a.stone,a.shadow);
        for(int k=-1;k<=1;k++) {
            const float top=rim-(ruin ? .57f+.29f*k : k==0?2.f:1.f)*d;
            const float xx0=xx+k*.55f*d;
            s.bar(xx0-d*.19f,top,xx0+d*.19f,rim,a.shadow);
            if(!ruin) s.wash(xx0-d*.09f,rim+.61f*d,xx0+d*.09f,crown+4.1f*d,a.spark,a.border);
        }
    }
    s.bar(x-2.7f*d,crown+4.07f*d,x+2.7f*d,y,a.shadow);
    for(int k=-4;k<=4;k++){
        const float xx=x+k*.46f*d;
        const float top=crown+d*(5.15f+.49f*std::abs(k));
        s.wash(xx-.14f*d,top,xx+.14f*d,y,a.border,a.spark);
    }
}

template<class S> void draw(S& s,unsigned style,float cameraY) noexcept {
    const auto a=ink[style-9];
    const float d=std::min(s.u,s.w*.047f);
    const float vertical=std::sin(cameraY*.09817477f)*d;
    const float glow=s.h*.52f-vertical;
    s.wash(0,0,s.w,glow,a.high,a.core);
    s.wash(0,glow,s.w,s.h,a.core,a.foot);
    // Two receding curtains of rock. Ceiling teeth and talus are different
    // profiles, so neither the reflected light nor the caves mirror the sky.
    const float step=std::max(s.w/68,d*.56f);
    const float shift=s.eye*.11f*d/step;
    const int start=int(std::floor(shift));
    for(int i=0;i<70;i++) {
        const int column=start+i;
        const unsigned key=mix(unsigned(column)^s.seed);
        const float phase=column*.14f+float(s.seed%17);
        const float x=(column-shift)*step;
        const float roof=(.13f+.084f*std::sin(phase))*s.h+d*(key%13)*.16f-vertical;
        const float bank=(.81f+.14f*std::sin(phase*.73f))*s.h-d*((key>>7)%7)*.23f-vertical;
        s.wash(x,0,x+step,roof,a.high,a.shadow);
        s.wash(x,bank,x+step,s.h,a.stone,a.shadow);
        if(key%7==0) s.bar(x,roof-d*.11f,x+step,roof,a.border);
    }
    // The city lies behind the near bed, great arches and real cave air.
    // The legacy 800-quad path retains its exact command stream.
    if(s.quality)cellars::draw(s,a,d,vertical);
    const float rib=std::max(s.w/16,2.1f*d);
    const float slide=s.eye*.18f*d/rib;
    const int spine=int(std::floor(slide));
    for(int i=0;i<=16;i++) {
        const unsigned key=mix(unsigned(spine+i)^s.seed^7774u);
        const float x=(spine+i-slide)*rib;
        const float depth=s.h*(.11f+.019f*(key%17))-vertical;
        const float wide=rib*(.22f+.073f*((key>>8)%9));
        const float peg=x+wide*.2f;
        s.wash(peg,0,peg+wide*.47f,depth,a.shadow,a.stone);
        s.wash(peg+.08f*d,0,peg+wide*.17f,depth,a.high,a.border);
        if(key%3==0) {
            s.bar(peg,depth,peg+wide*.29f,depth+d*.49f,a.stone);
            s.wash(peg,depth+d*.49f,peg+.09f*d,depth+d*(2+key%4),a.border,0x006abec9);
        }
        const float bed=s.h*(.66f+.021f*((key>>7)%11))-vertical;
        s.wash(x,bed,x+rib,s.h,a.shadow,a.foot);
        s.bar(x,bed,x+.69f*rib,bed+d*.13f,a.stone);
    }
    const float stride=std::max(s.w*.411f,13.7f*d);
    const float travel=s.eye*.23f*d/stride+float(s.seed%103)/103;
    const int first=int(std::floor(travel));
    if(style==15)glassworks(s,a,d,stride,travel,vertical);
    for(int i=0;i<=3;i++){
        const unsigned key=mix(s.seed^unsigned(first+i)^17761u);
        const float x=(first+i-travel+.11f-.04f*(key%6))*stride;
        if(x+stride*.46f<0 || x-stride*.46f>s.w) continue;
        const float y=s.h*(.72f+(key%8)*.025f)-vertical;
        // Keep every pedestal attached to the talus, even with the
        // rear bank in a trough or the camera at its vertical extreme.
        if(style!=9) {
            const float span=style==13 || style==11 ? 5.9f*d : 5.4f*d;
            s.wash(x-span,y,x+span,s.h,a.shadow,a.foot);
            s.bar(x-span,y,x+span,y+.16f*d,a.stone);
            for(int side=-1;side<=1;side+=2) {
                const float bank=x+side*span;
                for(int stepper=0;stepper<4;stepper++) {
                    const float xx=bank+side*d*(.15f+stepper*.34f);
                    s.wash(xx-.24f*d,y+d*(stepper+.5f),xx+.24f*d,s.h,a.shadow,a.foot);
                }
            }
            for(int j=-4;j<=4;j++) {
                const float xx=x+span*j*.21f;
                const float height=((key>>(j+4))%6)*d*.15f;
                s.bar(xx,y-height,xx+span*.13f,y,a.shadow);
            }
        }
        switch(style){
            case 9: root(s,a,x,y,d,key); break;
            case 10:
                cap(s,a,x,y,d*(.78f+.07f*((key>>12)%6)),key>>2);
                cap(s,a,x+(key%2?-3.f:3.f)*d,y,.57f*d,key>>9);
                break;
            case 11: case 13: arch(s,a,x,y,d,key,style==13); break;
            case 12: geode(s,a,x,y,d,key); break;
            default: furnace(s,a,x,y,d,key,style==15); break;
        }
    }
    s.wash(0,s.h*.69f,s.w,s.h,0x00191929,a.foot);
    for(unsigned i=0;i<48;i++){
        const unsigned key=mix(s.seed^i);
        const float phase=(key%821)/821.f+s.t*.15915494f*(style>=14?4:1);
        const float q=phase-std::floor(phase);
        const float cx=float((key>>8)%1001)/1001.f-s.eye*.32f*d/s.w;
        const float x=s.w*(cx-std::floor(cx))+d*.59f*std::sin(s.t*5+i);
        const float y=s.h*(style==11?q:1-q);
        const float size=std::max(1.f,d*(.05f+key%3*.021f));
        s.bar(x,y,x+size,y+(style==11?4:1)*size,a.spark);
    }
}

} // namespace eidolith::lumen::underways
