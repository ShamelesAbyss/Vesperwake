// SPDX-License-Identifier: Apache-2.0
#pragma once

#include "eidolith_summits.hpp"
#include <algorithm>
#include <cmath>
#include <cstdint>

// Cave panorama only. These are the distant silk houses, never a target,
// a resource, a marker for a hidden chamber or a second terrain query.
namespace eidolith::lumen::loomwood {
using Color=std::uint32_t;
struct Dye {Color night,wood,bark,hem,wing,light,heart;};
constexpr Dye amber{0x251735,0x552845,0xad6156,0xef994e,0x449491,0xffdf81,0xfff3bc};
constexpr Dye orchid{0x201a3e,0x482555,0xae5990,0xfb93b1,0x7969c8,0x7ef5dd,0xe4ffdd};
inline Color tint(Color rgb,unsigned a) noexcept {return rgb|(a<<24);}

// Brush a bent bole supporting narrow fans of bracket fungus. The scars
// and the shelf gills pick up the reflected light from the warp above.
template<class S> void bole(S& s,Dye a,unsigned k,float x,float y,float p,bool far) noexcept {
    const float lean=(k&1u)?p:-p;
    const float r=p*(3+((k>>2)&3u));
    const float top=y-8*p;
    const float toe=.92f*s.h;
    const unsigned ink=far?109:176;
    for(int i=0;i<4;++i) {
        const float l=x+lean*(i-2)*(i-2)*.44f;
        const float w=r*(.7f+.11f*i);
        const float t=top+(toe-top)*i*.25f;
        const float b=top+(toe-top)*(i+1)*.25f;
        s.wash(l-w,t,l+w,b,tint(a.night,ink),tint(a.night,i==3?0:ink));
        s.wash(l-w,t,l-.36f*w,b,tint(a.bark,ink/2),tint(a.wood,i==3?0:ink/2));
    }
    const int shelves=far||s.quality>=3 ? 3:2;
    for(int i=0;i<shelves;++i) {
        const float cy=top+p*(2+i*7+(k>>(8+2*i)&3u));
        const float w=p*(i==0?14:i==1?9:6);
        const float cx=x+lean*(i==0?2:i==1?-6:5);
        s.wash(cx-w*.6f,cy-4*p,cx+w*.6f,cy,tint(a.bark,ink),tint(a.wood,ink));
        s.bar(cx-w,cy-2*p,cx+w,cy+p,tint(a.night,ink));
        s.wash(cx-.87f*w,cy+p,cx+.87f*w,cy+4*p,tint(a.hem,ink),tint(a.hem,0));
        s.bar(cx-w,cy,cx-w*.23f,cy+p,tint(a.light,ink));
        if(s.quality>=3)for(int j=-2;j<=2;++j) {
            const float u=cx+j*w*.34f;
            s.wash(u,cy+p,u+p,cy+p*(8-std::abs(j)*2),tint(a.light,ink),tint(a.bark,0));
        }
    }
}

// A hanging wing case. Coordinates below are in local silk stitches.
// The broad shoulders fold over the lower pair, with a punctured eyespot
// on each wing. Only the fold breathes. The silk stays tied at the crown.
template<class S> void spindle(S& s,Dye a,unsigned k,float x,float y,float p) noexcept {
    const float beat=std::sin(s.t*3+float(k%31));
    const float soft=.5f+.5f*beat;
    const float pulse=std::sin(s.t*2+float(k%13));
    const float crown=y-11*p;
    const Color rim=tint(a.hem,209), light=tint(a.light,211);
    const Color deep=tint(a.night,231),shine=tint(a.heart,237);
    // Parallel lengths disappear into the dark ceiling. Moving knots of
    // gold travel along these threads, not with the camera or frame time.
    for(int i=-2;i<=2;++i) {
        const float cx=x+i*p*3;
        const float w=i==0?p:std::max(.5f,.42f*p);
        const float root=crown+std::abs(i)*3*p;
        s.wash(cx-w,0,cx+w,root,tint(a.bark,8),i==0?light:rim);
        const float phase=float((k>>(i+3))%37)/37+s.t*.318309886f;
        const float q=phase-std::floor(phase);
        s.wash(cx-w,q*root-6*p,cx+w,q*root,tint(a.light,0),tint(a.light,unsigned(780*q*(1-q))));
    }
    // Two short washes form a faceted nimbus under the suspended silk.
    for(int j=0;j<2;++j) {
        const float glow=(j?11:19)*p;
        const auto hue=tint(a.hem,unsigned(28+14*soft));
        s.wash(x-glow,y-glow,x+glow,y,tint(a.hem,0),hue);
        s.wash(x-glow,y,x+glow,y+glow,hue,tint(a.light,0));
    }
    s.wash(x-6*p,crown-2*p,x+6*p,crown+p,rim,deep);
    s.bar(x-p,crown-4*p,x+p,crown,light);
    for(int side:{-1,1}) {
        const float scale=p*(.81f+.035f*((k>>8)&3u)+soft*.13f);
        auto band=[&](float l,float t,float r,float b,Color hi,Color low) {
            const float u=x+side*l*scale,v=x+side*r*scale;
            s.wash(std::min(u,v),y+t*p,std::max(u,v),y+b*p,hi,low);
        };
        const float arc=beat*(s.region==9?.85f:1.32f);
        // Heartwood has long swept pinions. Sporewood hangs in round,
        // layered scallops with a pair of long luminous tails.
        const bool longWing=s.region==9;
        for(int j=0;j<5;++j) {
            constexpr int fan[][5]={{6,11,15,18,20},{7,13,16,17,18}};
            constexpr int pitch[][5]={{-5,-8,-11,-14,-16},{-6,-10,-11,-10,-8}};
            constexpr int tip[][5]={{8,7,5,2,-5},{10,7,3,0,-3}};
            const float l=2+j*3;
            const float r=fan[longWing?0:1][j];
            const float top=pitch[longWing?0:1][j]+arc*j*.25f-j*.28f*((k>>3)&3u);
            const float toe=tip[longWing?0:1][j]+arc*j*.25f;
            band(l,top,r,toe,deep,tint(a.wood,227));
            band(l,top,r,top+1.2f,j==4?light:rim,rim);
            band(l,top+1.2f,r,toe-1,tint(a.wing,j==2?225:169),tint(a.night,136));
            if(s.quality>=2)band(l,top+1,r-1,top+4,tint(a.light,116),tint(a.wing,0));
        }
        band(8,-6,14,-2,deep,deep);
        band(9,-7,13,-1,deep,deep);
        band(9,-5,13,-2,light,tint(a.wing,151));
        band(10,-5,12,-3,shine,light);
        band(5,4,11,8,tint(a.bark,194),rim);
        band(7,8,10,11,tint(a.wood,226),rim);
        const float tail=(longWing?14:18)+side*pulse*2+float((k>>16)&3u);
        band(8,11,9,tail,light,tint(a.hem,89));
        band(7.5f,tail,9.5f,tail+2,light,tint(a.hem,86));
        if(s.quality>=3)for(int j=0;j<3;++j) {
            band(5+2*j,2-j*2,6+2*j,4-j*2,tint(a.hem,217),tint(a.bark,125));
            band(5+j,6+j,6+j,7+j,shine,rim);
        }
    }
    // Woven casing narrows to a warm heart and a free hanging tassel.
    for(int j=-3;j<=3;++j) {
        const float w=p*(6-std::abs(j));
        const float at=y+p*(3*j-1);
        s.bar(x-w,at,x+w,at+3*p,deep);
        s.wash(x-w+p,at,x+w-p,at+3*p,j<0?rim:light,tint(a.bark,132));
        s.bar(x-w,at,x-w+p,at+2*p,j%2?rim:shine);
    }
    s.wash(x-2*p,y-4*p,x+2*p,y+6*p,tint(a.wood,227),light);
    s.bar(x-p,y-2*p,x+p,y+3*p,shine);
    s.wash(x-p,y+11*p,x+p,y+19*p,light,tint(a.hem,0));
    s.bar(x-p,crown,x+p,crown+p*2,shine);
}

template<class S> void bridge(S& s,Dye a,unsigned k,float x,float y,float step,float p) noexcept {
    // One slack warp spans adjacent looms. Scallops and the moth on the
    // underside share the same world column, including before x=0.
    const float sling=p*float(5+(k&7u));
    const int n=s.quality>=3 ? 36 : 18;
    for(int j=0;j<n;++j) {
        const float phase=float(j)/n,end=float(j+1)/n;
        const float a0=y+sling*4*phase*(1-phase),a1=y+sling*4*end*(1-end);
        const float at=std::min(a0,a1),toe=std::max(a0,a1);
        const float l=x+step*j/n,r=x+step*(j+1)/n;
        s.wash(l,at,r,toe+std::max(1.f,p*.59f),tint(a.hem,127),tint(a.wood,75));
        if(s.quality>=3) {
            const float b=at+p*4+.41f*(at-y);
            s.wash(l,b,r,b+p+toe-at,tint(a.light,117),tint(a.hem,37));
            if(j%3==1)s.wash(l,b,l+p,b+p*(2+((k>>(j&31))&7u)),tint(a.light,177),tint(a.light,0));
        }
    }
    for(int j=0;j<(s.quality==4?3:1);++j) {
        const float t=s.t*2+float(k%27)+j*2.37f;
        const float cx=x+step*(.39f+.14f*j+.137f*std::sin(t));
        const float cy=y+sling*2+p*(11+4*j+3*std::sin(t*3));
        const float wing=p*(1.37f+.74f*std::sin(7*t));
        for(int side:{-1,1}) {
            const float u=cx+side*wing;
            s.wash(u-.53f*wing,cy-1.1f*p,u+.53f*wing,cy+p,tint(a.heart,247),tint(a.light,104));
            const float v=cx+side*1.84f*wing;
            s.wash(v-.48f*wing,cy-2.52f*p,v+.48f*wing,cy,tint(a.light,178),tint(a.wing,76));
        }
        s.bar(cx-p*.5f,cy,cx+p*.5f,cy+1.78f*p,tint(a.heart,238));
    }
}

template<class S> void draw(S& s,float d,float dy) noexcept {
    if(!s.quality || (s.region!=9 && s.region!=10) || d<3)return;
    const Dye a=s.region==9?amber:orchid;
    const float p=std::max(1.f,std::min(d*.179f,s.w/142));
    const float step=std::max(s.w*.323f,d*10.7f);
    const float arch=.212f*s.h-dy*.76f;
    const summits::Drift line(.023*s.eye,s.w,step);
    auto key=[&](int i){return summits::grain(unsigned(line.first+i)^s.seed^0xc47a3b1du);};
    auto pin=[&](int i){return line.edge(i,step)+step*(.016f*((key(i)>>18)%13)-.096f);};
    // Tall fungal groves drifting behind the silk, then the near boles,
    // cross threads and suspended cocoons. Protect each complete motif.
    if(s.quality>=3) {
        const float gap=std::max(s.w/9,d*4.8f);
        const summits::Drift far(.028*s.eye,s.w,gap);
        for(int j=-1;j<=10;++j) {
            const unsigned k=summits::grain(unsigned(far.first+j)^s.seed^0x93891u);
            const float x=far.edge(j,gap);
            if(x+12*p<0 || x-12*p>s.w)continue;
            const float y=(.53f+.013f*(k%19))*s.h-dy*.62f;
            s.group([&]{bole(s,a,k,x,y,p*.61f,true);});
        }
    }
    for(int i=-1;i<=4;++i) {
        const unsigned k=key(i);
        const float x=pin(i),end=pin(i+1);
        const float trunk=x+(end-x)*(.43f+.016f*(k%13));
        const float y=(.41f+.015f*((k>>3)%13))*s.h-dy*.76f;
        if(trunk+19*p>0 && trunk-19*p<s.w)
            s.group([&]{bole(s,a,k,trunk,y,p,false);});
        if(end>0 && x<s.w)
            s.group([&]{bridge(s,a,k,x,arch,end-x,p);});
    }
    for(int i=0;i<=5;++i) {
        const float x=pin(i);
        if(x+21*p<0 || x-21*p>=s.w)continue;
        const unsigned k=key(i);
        const float y=(.362f+.014f*((k>>13)%13))*s.h-dy*.76f;
        const float stitch=p*(.8f+.04f*(k%6));
        s.group([&]{spindle(s,a,k,x,y,stitch);});
    }
}
} // namespace eidolith::lumen::loomwood
