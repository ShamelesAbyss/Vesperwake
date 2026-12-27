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

// Keep the integral band and its sub-pixel offset separate. A camera
// reversing across x=0, or visiting a distant negative column, must see
// precisely the same grains on both sides of every shared edge.
struct Drift {
    int first;
    double offset;
    // Width can change mid-pan on a foldable. Anchor a real-valued
    // column to the player, changing only the projection around it.
    Drift(double center,float width,float step) noexcept :
        first(int(std::floor(center-.5*width/step))),
        offset((double(first)-center)+.5*width/step) {}
    float edge(int i,float step) const noexcept {return float(i+offset)*step;}
};

// Both regions see the same distant divide at a seam. Fade its
// pigment to zero where even the lowest valley covers the view, so
// the hidden part costs no fill and a crossfade reveals no hard edge.
template<class S> void divide(S& s,float valley,Ink rim,Ink foot) noexcept {
    const float step=std::max(s.w/62,s.u*.48f);
    const float low=s.base-valley*s.u;
    const Drift x(.09*s.eye+31,s.w,step);
    for(int i=0;i<63;++i) {
        const unsigned k=unsigned(x.first+i);
        const auto a=grain((k>>3)^s.seed),b=grain(((k+8u)>>3)^s.seed);
        const float h=(a&15u)*(8-(k&7u))+(b&15u)*(k&7u);
        const float top=s.base-s.u*(5.1f+h*.035f+float((a>>(k&7u))&3u)*.17f);
        s.wash(x.edge(i,step),top,x.edge(i+1,step),low,rim,foot);
    }
}

// Four interlocking glacial ridges cut from a shared valley floor.
// The lee face is indigo. Fingers of snow descend along a steeper fault
// than the outer rock, with a narrow return of reflected blue below.
template<class S> void peaks(S& s) noexcept {
    s.moon();
    s.wind();
    const float w=s.w,d=s.u;
    divide(s,3.96f,s.wet(s.lit(0xae393966,0xb97a8fac),0xb349597d),0x0078c8d9);
    constexpr unsigned char skyline[][32]={
        {0,1,2,4,5,4,6,7,9,12,13,14,17,18,20,19,17,15,14,10,9,10,9,6,5,3,4,5,4,3,2,1},
        {0,2,4,3,4,7,9,12,14,13,12,8,7,8,10,11,14,15,18,19,20,17,13,11,9,7,5,4,4,2,2,1},
        {0,2,3,5,7,11,14,15,18,20,18,16,15,16,13,12,10,11,9,7,5,6,8,9,8,6,4,3,3,2,1,1},
        {0,1,4,5,7,10,9,10,12,13,13,15,16,18,18,16,17,16,16,19,20,17,16,12,10,11,10,8,5,3,1,1}
    };
    constexpr int crest[]={14,20,9,20};
    const Ink ice=s.wet(s.lit(0xff354374,0xff6389ab),0xff41597a);
    const Ink blue=s.wet(s.lit(0xff252952,0xff425581),0xff2f415e);
    const Ink foot=s.wet(s.lit(0xff464479,0xff7097b4),0xff5e7492);
    const Ink snow=s.wet(s.lit(0xff89c2de,0xffeefbff),0xffa3bfd2);
    const Ink shelf=s.wet(s.lit(0xff5976ab,0xffa6d9f0),0xff7192b5);
    // Upper bound 791 records with moon, wind, 63 far columns, 3*133
    // ice strokes, 2 washes, 69+52 foothill strokes, 66 flakes and vapor.
    const float step=std::max(w/132,d*.245f);
    const Drift drift(.39*s.eye+64+(s.seed&31u),w,step);
    unsigned key=0;
    for(int i=0;i<133;++i) {
        const unsigned col=unsigned(drift.first+i);
        if(i==0 || (col&31u)==0)key=grain((col>>5)^s.seed);
        const int style=key&3u;
        const bool flip=(key&4u)!=0;
        const int j=int(col&31u)^(flip?31:0);
        const float scale=d*(.27f+float((key>>4)&15u)*.012f);
        const float rise=skyline[style][j]*scale;
        const float top=s.base-3.96f*d-rise;
        const float x=drift.edge(i,step),right=drift.edge(i+1,step);
        const int edge=flip?crest[style]-j:j-crest[style];
        const bool face=edge<0;
        const bool shoulder=(style==1 && j<12) || (style==3 && j<16);
        const bool lit=shoulder ? (j<(style==1?8:14))!=flip : face;
        s.wash(x,top,right,s.base,lit?ice:blue,foot);
        if (rise<2.65f*d)continue;
        const float tooth=float((key>>(j&15))&3u)*.12f*d;
        const float length=(rise-2.65f*d)*(lit?.64f:.34f)+tooth;
        const float split=std::max(0.f,1.f-std::abs(edge+2)*.21f);
        const float iceLine=top+length+split*1.68f*d;
        s.wash(x,top,right,iceLine,lit?snow:shelf,lit?shelf:ice);
        if (std::abs(edge)<7 || tooth>.30f*d) {
            const float cleft=iceLine+.21f*d+tooth;
            s.wash(x,cleft,right,cleft+length*.46f+tooth,lit?shelf:ice,lit?ice:blue);
        }
    }
    s.wash(0,s.base-6.2f*d,s.w,s.base,0x009fe6ec,s.wet(0xe088c7df,0xe09db5c4));
    // The closer foothills scroll faster and cut the hanging mist.
    const Ink flank=s.wet(s.lit(0xff2a315e,0xff577193),0xff3f5877);
    const float chip=std::max(s.w/68,d*.58f);
    const Drift slide(.46*s.eye+26,w,chip);
    for(int i=0;i<69;++i) {
        const unsigned k=unsigned(slide.first+i);
        const auto a=grain((k>>3)^s.seed^113u),b=grain(((k+8u)>>3)^s.seed^113u);
        const float wave=(a&7u)*(8-(k&7u))+(b&7u)*(k&7u);
        const float y=s.base-d*(.62f+wave*.062f+((a>>(k&7u))&3u)*.078f);
        const float x=slide.edge(i,chip),right=slide.edge(i+1,chip);
        s.wash(x,y,right,s.base,(a&7u)<(b&7u) ? flank : blue,0xff3b5073);
        if((k&3u)!=1) s.bar(x,y,right,y+(.055f+((a>>(k&7u))&3u)*.041f)*d,shelf);
    }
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

// View through a wind-carved lintel. Each row describes the outside
// edges of the rock, plus the actual air between the piers. No sky-color
// cutouts: the far ridge, moon and other climate can show through it.
template<class S> void mesa(S& s) noexcept {
    s.moon();
    const float w=s.w,d=s.u;
    const Ink stone=s.wet(s.lit(0xff61395e,0xffb95749),0xff764859);
    const Ink edge=s.wet(s.lit(0xff945061,0xffed9056),0xff996166);
    const Ink rim=s.wet(s.lit(0xffcf806a,0xffffcd78),0xffbd8881);
    const Ink shadow=s.wet(s.lit(0xff332544,0xff793655),0xff493154);
    const Ink dark=s.wet(s.lit(0xff221d38,0xff522644),0xff342748);
    const Ink fault=s.wet(s.lit(0xff452443,0xff99384a),0xff5e3750);
    const Ink rust=s.wet(s.lit(0xff7f3f5c,0xffcd684b),0xff885769);
    divide(s,2.1f,s.wet(s.lit(0x8f4e2c5c,0x97ae5164),0x9f505080),0x00b75d54);
    constexpr unsigned char arch[][4]={
        {7,0,0,14},{6,0,0,16},{6,0,0,22},{5,0,0,32},
        {6,0,0,38},{5,0,0,41},{5,19,26,40},{6,16,30,41},
        {5,14,33,42},{4,14,34,41},{4,12,35,42},{3,12,36,44},
        {3,11,36,43},{2,12,36,44},{2,13,35,45},{1,14,35,45},
        {1,15,34,46},{0,17,32,47},{0,19,30,47},{0,21,27,48}
    };
    // Even with three full formations of 112 strokes each the moon,
    // far hills, dust, dunes and vapor together keep the view below 800.
    const float stride=std::max(w*.48f,11.5f*d);
    const Drift shift(.012*s.eye+1+double(s.seed%101)/101.,w,stride);
    for(int i=0;i<4;++i) {
        const auto id=unsigned(shift.first+i);
        const unsigned key=grain(id^s.seed);
        const float x=shift.edge(i,stride);
        // A formation is always wholly out of view before its cell
        // leaves the iteration span, including on very narrow screens.
        // At most 2.084 strides visible plus .52 * .875 on either
        // side. Four centers span three strides, so at most three draw.
        const float span=stride*(.70f+(key%8)*.025f);
        if(x+span*.52f<0 || x-span*.52f>=w)continue;
        const bool bridge=((id+s.seed)&1u)==0;
        const float mass=((bridge?9.f:7.3f)+(key%13)*.26f)*d;
        const float crown=s.base-mass;
        const float dy=mass/20.f;
        if(bridge) {
            const bool reverse=(key&32u)!=0;
            for(int j=0;j<20;j++) {
                const auto& line=arch[j];
                const float y=crown+j*dy, bottom=crown+(j+1)*dy;
                const auto cut=[&](int side) {
                    const float position=reverse?48-line[3-side]:line[side];
                    return x+(position-24.f)*(span/48.f);
                };
                const float l=cut(0),r=cut(3);
                const float ledge=span*(.046f+.013f*float((key>>(j%16))&3u));
                const bool shelf=j==0 || j==3 || j==6 || j==12;
                const Ink face=shelf ? edge : j==4 || j==8 ? fault : stone;
                const Ink inside=j==6 || j==7 ? dark : shadow;
                if(j<6) {
                    const float split=l+(r-l)*(.19f+.05f*(j%3));
                    s.bar(l,y,split,bottom,shelf?rim:edge);
                    s.wash(split,y,r-ledge,bottom,shelf ? rim : stone,face);
                    s.bar(r-ledge,y,r,bottom,shadow);
                    if (shelf) s.bar(l,y,r,y+.14f*d,rim);
                    if (j>=2) {
                        const float seam=l+(r-l)*.64f;
                        s.bar(seam,y,seam+.12f*ledge,bottom,j==5 ? shadow : fault);
                        s.bar(seam-.42f*ledge,y+.64f*dy,seam,bottom,stone);
                    }
                } else {
                    const float a=cut(1),b=cut(2);
                    const float ridge=std::min(l+ledge,a);
                    s.bar(l,y,ridge,bottom,shelf?rim:edge);
                    const float seam=std::max(ridge,a-.55f*ledge);
                    s.wash(ridge,y,seam,bottom,face,j==6 ? shadow : stone);
                    s.bar(seam,y,a,bottom,dark);
                    s.wash(b,y,b+.35f*ledge,bottom,j<9 ? shadow : rust,inside);
                    s.bar(b+.35f*ledge,y,r-ledge,bottom,inside);
                    s.bar(r-ledge,y,r,bottom,dark);
                }
            }
        } else {
            // One tall butte and a smaller detached chimney. The top
            // shelf juts beyond the softer rock directly underneath.
            const bool west=(key&16u)!=0;
            for(int k=0;k<2;++k) {
                const int layers=k?11:16;
                const float height=k ? mass*(.54f+.04f*(key%7)) : mass;
                const float center=x+span*((west!=bool(k))?-.23f:.23f);
                const float top=s.base-height;
                const int saddle=3+int((key>>4)&3u);
                for(int j=0;j<layers;++j) {
                    const float t=float(j)/layers;
                    const float y=top+height*t, bottom=top+height*((j+1.f)/layers);
                    const float wear=.008f*((key>>j)&3u);
                    const float spread=span*((k?.032f:.113f)+wear+.14f*t*t+(j<2?.021f:0.f));
                    const float lean=(west?-1.f:1.f)*.028f*span*t;
                    const float left=center-spread+lean,right=center+spread+lean;
                    const float split=center+spread*(.032f*((key>>j)&7u)-.31f);
                    const bool shelf=j==0 || j==saddle || j==9;
                    const bool cleft=j==2 || j==saddle+1;
                    const float seam=right-.30f*spread;
                    s.wash(left,y,split,bottom,j==0 ? rim : cleft ? rust : edge,
                           cleft ? stone : shelf ? rust : edge);
                    s.wash(split,y,seam,bottom,shelf ? rust : stone,cleft ? shadow : stone);
                    s.bar(seam,y,right,bottom,cleft ? dark : shadow);
                    if(shelf) s.bar(left,y,seam,y+.12f*d,rim);
                    // Broken erosion channels under the cap rock.
                    if(!k && j>=2 && j<9) {
                        const float chink=split+.17f*spread+span*wear;
                        s.bar(chink,y,chink+.16f*spread,cleft ? y+.08f*d : bottom,fault);
                        if (!shelf && wear>.009f)
                            s.bar(left,y+.14f*d,left+.30f*spread,y+.22f*d,cleft ? fault : rim);
                    }
                }
            }
        }
    }
    s.wash(0,s.base-5.6f*d,s.w,s.base,0x00e68c54,s.wet(0xb3e08758,0xa28f7382));
    for(unsigned j=0;j<2;j++) {
        const float step=std::max(s.w/62,d*.53f);
        const Drift travel((.47+.26*j)*s.eye+30,w,step);
        for(int i=0;i<63;i++){
            const float x=travel.edge(i,step);
            const unsigned k=unsigned(travel.first+i);
            const float f=(k&31u)/32.f;
            const unsigned key=grain((k>>5)^s.seed^(j*129u));
            const float peak=.31f+.025f*(key%15);
            const float ramp=f<peak?f/peak:(1.f-f)/(1.f-peak);
            const float ripple=ramp*ramp*(3.f-2.f*ramp);
            const float top=s.base-d*(2.1f-1.73f*j+(.8f+.11f*((key>>8)%15))*ripple);
            const float next=travel.edge(i+1,step);
            s.wash(x,top,next,s.base+d*1.3f,j?stone:edge,j?dark:shadow);
            if(!j || ramp>.59f)s.bar(x,top,next,top+.112f*d,j?edge:rim);
        }
    }
    s.wash(0,s.base+d*1.3f,s.w,s.h,dark,0xff271b38);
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
