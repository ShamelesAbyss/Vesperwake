// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>

namespace eidolith::lumen::summits {
using Ink=std::uint32_t;
inline unsigned grain(unsigned n) noexcept {
    n^=n>>16; n*=0x7feb352du; n^=n>>15; n*=0x846ca68bu;
    return n^(n>>16);
}

// Sparse lines of wind in the high cold. The flakes use the game clock
// and drift in world space. Frozen presentation stops both components.
template<class S> void peaks(S& s) noexcept {
    s.moon();
    s.wind();
    const float w=s.w,d=s.u;
    const float stride=std::max(w*.31f,d*9.1f);
    const float shift=s.eye*.10f*d/stride+float(s.seed%101)/101;
    const int start=int(std::floor(shift));
    const bool night=s.day<.36f;
    for(int i=0;i<5;i++){
        const unsigned key=grain(unsigned(start+i)^s.seed);
        const float x=(start+i-shift)*stride;
        const float scale=(7.8f+(key%13)*.48f)*d;
        const float top=s.base-scale;
        if(x+stride<0 || x-stride>s.w) continue;
        const float tilt=(key&1 ? -.24f:.24f)*stride;
        for(int j=0;j<25;j++){
            const float f=(j+.5f)/25;
            const float center=x+tilt*(1-f);
            const float y=top+j*scale/25;
            const float tooth=float((key>>(j%16))&3u)*d*.11f;
            const float span=stride*(.048f+f*.99f)+tooth;
            const float ridge=center+stride*f*.18f-tooth;
            const Ink shadow=night?0xff212853:0xff435981;
            const Ink ice=night?0xff446798:0xff6994b3;
            s.bar(center-span,y,ridge,y+scale/25,ice);
            s.bar(ridge,y,center+span,y+scale/25,shadow);
            if(j<12){
                const float a=std::min(1.f,j*.110f);
                const Ink snow=night?0xff90c4df:0xffddf5fb;
                s.bar(center-span,y,ridge-span*a,y+scale/25,snow);
                s.bar(ridge-span*(1-a)*.28f,y,ridge,y+scale/25,snow);
                if(j<6) s.bar(ridge,y,center+span,y+scale/25,0xffa6ccdf);
            }
        }
    }
    s.wash(0,s.base-4.82f*d,s.w,s.base,0x009fe6ec,0xbea1dbe1);
    s.wash(0,s.base,s.w,s.h,0xff3b5073,0xff1a1f40);
    for(unsigned i=0;i<66;++i){
        const unsigned key=grain(s.seed+i*787u);
        const float dx=(key%1039)*.00096246f+s.t*.15915494f-s.eye*.29f*d/w;
        const float x=(dx-std::floor(dx))*w;
        const float fall=((key>>12)%1009)*.00099108f+s.t*.31830989f;
        const float y=(fall-std::floor(fall))*s.base;
        const float p=std::max(1.f,d*(.047f+(key%4)*.025f));
        s.bar(x,y,x+p*1.3f,y+p,0xb4d9fffc);
    }
}

template<class S> void mesa(S& s) noexcept {
    s.moon();
    const float w=s.w,d=s.u;
    const float stride=std::max(w*.42f,11.5f*d);
    const float shift=s.eye*.18f*d/stride+float(s.seed%101)/101;
    const int start=int(std::floor(shift));
    for(int i=0;i<4;i++){
        const unsigned key=grain(unsigned(start+i)^s.seed);
        const float x=(start+i-shift)*stride;
        const float mass=(4.8f+(key%12)*.46f)*d;
        const float crown=s.base-mass;
        for(int j=0;j<14;j++){
            const float y=crown+j*mass/14;
            const float wear=((key>>j)&3u)*.25f*d;
            const float span=stride*(.17f+.0016f*j*j)+wear;
            const float l=x-span, r=x+span;
            s.bar(l,y,r,y+mass/14,j%3==0?0xff91445b:0xffad5354);
            s.bar(l,y,x-.49f*span,y+mass/14,j%3==0?0xffbc6353:0xffdc875a);
            s.bar(x+span*.61f,y,r,y+mass/14,0xff773b58);
            if(j==0 || j==4 || j==7)
                s.bar(l-d*.29f,y,r+d*.29f,y+d*.16f,0xffedb26b);
        }
        if(key%3==0)continue;
        const float spur=x+stride*.39f;
        s.wash(spur-d*.49f,crown+d,spur+d*.48f,s.base,0xff984452,0xff612f57);
        s.bar(spur-d*.77f,crown+d,spur+d*.78f,crown+1.28f*d,0xfff9b76e);
    }
    for(unsigned j=0;j<2;j++) {
        const float step=std::max(s.w/62,d*.53f);
        const float travel=s.eye*(.25f+.14f*j)*d/step;
        const int first=int(std::floor(travel));
        for(int i=0;i<64;i++){
            const float x=(first+i-travel)*step;
            const float phase=(first+i)*.132f+float(s.seed%71)+j*2;
            const float top=s.base-d*(3.17f-1.59f*j+1.13f*std::sin(phase));
            const float next=(first+i+1-travel)*step;
            s.wash(x,top,next,s.base+d*1.3f,j?0xffa44f53:0xffda825b,j?0xff582e50:0xff883f55);
            s.bar(x,top,next,top+.097f*d,j?0xffe78c53:0xffffd792);
        }
    }
    s.wash(0,s.base+d*1.3f,s.w,s.h,0xff582e50,0xff271b38);
    for(unsigned i=0;i<26;i++) {
        const unsigned key=grain(i^s.seed);
        const float travel=(key%157)*.00636943f+s.t*.31830989f-s.eye*.21f*d/s.w;
        const float x=(travel-std::floor(travel))*s.w;
        const float y=s.base-(.48f+(key%23)*.19f)*d;
        s.bar(x,y,x+d*(.24f+.091f*(key%6)),y+std::max(1.f,d*.051f),0xaaffdd84);
    }
}

template<class S> void floating(S& s,bool garden,float cameraY) noexcept {
    s.moon();
    s.wind();
    const float d=s.u;
    const float stride=std::max(s.w*.41f,15.f*d);
    const float shift=s.eye*.17f*d/stride+float(s.seed%67)/67;
    const int start=int(std::floor(shift));
    for(int i=0;i<4;i++){
        const unsigned key=grain(unsigned(start+i)^s.seed);
        const float x=(start+i-shift)*stride;
        const float drift=.36f*std::sin(s.t*2+float(key%23));
        const float y=s.h*(.39f+.041f*(key%9))+d*(drift-std::sin(cameraY*.09817477f));
        const float l=d*(.64f+(key%6)*.083f);
        for(int j=0;j<13;j++) {
            const float top=y+j*.36f*l;
            const float wide=(6.f-j*.409f)*l;
            const float summit=x+l*j*(key&1 ? .097f:-.097f);
            const float cut=summit+wide*(.09f+.16f*((key>>j)&3u));
            s.bar(summit-wide,top,cut,top+.36f*l,garden?0xff274c5d:0xff4e497c);
            s.bar(cut,top,summit+wide,top+.36f*l,garden?0xff193047:0xff38325e);
            if(j%3==1)s.bar(summit-wide,top,cut,top+.12f*l,garden?0xff5d8c77:0xff8783b9);
        }
        s.bar(x-6.2f*l,y-.31f*l,x+6.2f*l,y,garden?0xff89d791:0xffffc9a2);
        if(garden) {
            // Root tangles, broken curtains of rain and suspended mist.
            for(int j=-4;j<=4;j++){
                const unsigned tree=grain(key+unsigned(j));
                const float xx=x+(j*1.37f+.09f*(tree%5))*l;
                if((tree%4)!=0 || j==0) {
                    const float height=(1.8f+((tree>>4)&7u)*.49f)*l;
                    const float sway=std::sin(s.t*4+float(tree%17))*.15f*l;
                    const float flip=tree&1 ? 1.f:-1.f;
                    s.bar(xx-.15f*l,y-height,xx+.15f*l,y,0xff2d4c55);
                    for(int tier=0;tier<3;tier++){
                        const float ax=xx+sway+flip*l*(tier-1)*.41f;
                        const float ay=y-height-l*(tier-1)*.62f;
                        const float radius=l*(1.06f-.22f*tier);
                        s.bar(ax-radius,ay,ax+radius,ay+.49f*l,0xff24545b);
                        s.bar(ax-radius*.81f,ay-.35f*l,ax+radius*.91f,ay+.11f*l,0xff36756e);
                        s.bar(ax-radius*.52f,ay-.54f*l,ax+radius*.57f,ay-.34f*l,
                              tier==2?0xffdbf29c:0xff88d49d);
                    }
                }
                const float height=(2+((tree>>7)&7u)*.43f)*l;
                if((key>>(j+4))&1u) {
                    const float drop=s.t*.63661977f+j*.17f;
                    const float dy=y+(drop-std::floor(drop))*height*1.3f;
                    s.wash(xx-.24f*l,y,xx+.09f*l,y+height*2.1f,0xca78edeb,0x00309baf);
                    s.wash(xx-.17f*l,dy,xx-.04f*l,dy+1.41f*l,0xbbfaffed,0x007ad5cc);
                } else s.wash(xx-.16f*l,y,xx+.08f*l,y+height,0xff7cce82,0xff366758);
            }
        } else {
            // Zephyr's sailstones have angled cloth and a streamer at each spar.
            for(int j=-1;j<=1;j++){
                const float mast=x+3.44f*j*l;
                const float top=y-l*(j==0 ? 6+((key>>11)&3u) : 3+((key>>(7+j))&3u));
                if(j!=0 && ((key>>(j+6))&3u)==0) {
                    // A furled spar trails a short streamer above the prow.
                    s.bar(mast-.1f*l,y-l*2.6f,mast+.12f*l,y,0xff44324f);
                    s.bar(mast-.91f*l,y-l*2.6f,mast+.12f*l,y-l*1.93f,0xffe98372);
                    continue;
                }
                s.bar(mast-.12f*l,top,mast+.12f*l,y,0xff44324f);
                const float gust=std::sin(s.t*5+j)*.38f;
                for(int k=0;k<11;k++){
                    const float a=top+(y-top)*k/13;
                    const float width=l*(.09f+k*(.17f+gust*.09f));
                    const Ink canvas=(key&1u)?0xffffcf85:0xffec9367;
                    s.bar(mast,a,mast+width,a+(y-top)/13,k==7||k==8?0xffb44166:canvas);
                    s.bar(mast+width,a,mast+width+.13f*l,a+(y-top)/13,0xffffe6c1);
                    if(k>8)s.bar(mast,a,mast+width*.41f,a+(y-top)/13,0xff9b5a6f);
                }
                s.bar(mast-1.38f*l,top,mast,top+.46f*l,0xffdc6378);
                s.bar(mast-2.09f*l,top+gust*l,mast-1.3f*l,top+(.46f+gust)*l,0xffffbe84);
            }
        }
    }
    s.wash(0,s.h*.78f,s.w,s.h,0x004a638b,garden?0x9977fff9:0xb7ffc4b2);
}

template<class S> void storm(S& s) noexcept {
    const float d=s.u;
    // Localized forks behind the live terrain. No full-screen strobe.
    for(int layer=0;layer<2;layer++) {
        const float step=std::max(s.w/82,d*.51f);
        const float drift=s.eye*(layer?.23f:.1f)*d/step;
        const int first=int(std::floor(drift));
        for(int i=0;i<84;i++) {
            const int k=first+i;
            const float x=(k-drift)*step;
            const float phase=k*.137f+float(s.seed%73)+layer*3;
            const float cloud=std::sin(phase+s.t)*.063f+std::sin(phase*2.79f-s.t*2)*.037f;
            const float floor=s.h*(layer?.34f-cloud:.68f+cloud);
            if(layer) {
                s.wash(x,0,x+step,floor,0xff1e193b,0xff514478);
                s.bar(x,floor,x+step,floor+d*.11f,0xff8d73b5);
            } else {
                s.wash(x,floor,x+step,s.h,0xff574878,0xff231d3c);
                s.bar(x,floor,x+step,floor+d*.16f,0xffca93d8);
            }
        }
    }
    const float stride=std::max(s.w*.4f,12.f*d);
    const float shift=s.eye*.14f*d/stride;
    const int first=int(std::floor(shift));
    for(int i=0;i<4;i++) {
        const unsigned key=grain(unsigned(first+i)^s.seed);
        const float x=(first+i-shift)*stride;
        const float top=s.h*(.22f+.016f*(key%6));
        const float dy=s.h*.013f;
        const float sign=key&1u ? -1.f:1.f;
        const bool flare=std::sin(s.t*5+float(key%7))>.87f;
        const Ink light=flare?0xffd7faff:0x65a4e3ec;
        float previous=x;
        for(int j=0;j<34;j++) {
            const float xx=x+sign*d*(.084f*j+std::sin(j*.61f+float(key%17))*1.01f+((key>>(j%16))&3u)*.18f);
            const float y=top+j*dy;
            s.bar(std::min(xx,previous)-d*.06f,y,std::max(xx,previous)+d*.06f,y+dy,light);
            if(flare)s.bar(xx-d*.42f,y,xx+d*.42f,y+dy,0x2996e5ff);
            if(j==11 || j==21)for(int k=0;k<8;k++){
                const float a=xx+sign*(j==11?1.f:-1.f)*.34f*d*k;
                s.bar(a-.19f*d,y+dy*k,a+.19f*d,y+dy*(k+1),light);
            }
            previous=xx;
        }
    }
    s.wind();
}

template<class S> void frontier(S& s,float cameraY) noexcept {
    const float x=s.w*.63f;
    const float y=s.h*(.32f-.044f*std::sin(cameraY*.09817477f));
    const float radius=std::min({s.w*.17f,s.h*.176f,s.u*7.1f});
    auto ring=[&](bool near) {
        for(int i=0;i<64;i++) {
            const float f=(i-31.5f)/32;
            const float curve=std::sqrt(1-f*f)*(near?.38f:-.38f);
            const float yy=y+radius*(curve-f*.45f);
            const float left=x+radius*(2.06f*f-.034f);
            const float right=left+radius*.072f;
            s.bar(left,yy,right,yy+.078f*radius,near?0xffdfada7:0xff71578e);
            if(i>4 && i<60 && i%3)
                s.bar(left,yy+.105f*radius,right,yy+.15f*radius,near?0x89ade1ec:0x867e649d);
        }
    };
    ring(false);
    for(int i=0;i<48;i++) {
        const float f=(i-23.5f)/24;
        const float r=radius*std::sqrt(1-f*f);
        const float top=y+radius*(i-24)/24;
        const float edge=x+r*(.075f-.83f*std::sqrt(1-f*f)+.21f*f);
        const Ink ink=i%9<2?0xff908bcb:i<27?0xff7268b6:0xff565897;
        s.bar(x-r,top,edge,top+radius/24,0xffc0e7f3);
        s.bar(edge,top,x+r,top+radius/24,ink);
        s.bar(x+r*.49f,top,x+r,top+radius/24,0x89342358);
    }
    ring(true);
    for(int side=-1;side<=1;side+=2){
        const float tip=x+side*2.04f*radius;
        const float mid=y-side*.44f*radius;
        s.bar(tip-.04f*radius,mid-.074f*radius,tip+.04f*radius,mid+.105f*radius,0xffc197a1);
    }
    for(unsigned i=0;i<26;i++){
        const auto key=grain(s.seed^i);
        const float f=(key%613)/613.f+s.t*.15915494f-s.eye*.2f*s.u/s.w;
        const float xx=(f-std::floor(f))*s.w;
        const float yy=s.h*(.51f+.019f*((key>>9)%24))+s.u*std::cos(s.t*3+i)*.43f;
        const float d=(.15f+key%9*.08f)*s.u;
        s.bar(xx-d,yy,xx+d,yy+d*.82f,0xff413361);
        s.bar(xx-d*.65f,yy-d*.31f,xx+d*.58f,yy,0xff8677b7);
        s.bar(xx-d*.71f,yy+d*.82f,xx+d*.45f,yy+d*1.19f,0xff241d48);
        if(key%4==0) s.wash(xx-d*.39f,yy-d*.93f,xx,yy,0xffa8e3ec,0xff6365a7);
    }
    s.wash(0,s.h*.68f,s.w,s.h,0x001c183a,0xff19142f);
}

} // namespace eidolith::lumen::summits
