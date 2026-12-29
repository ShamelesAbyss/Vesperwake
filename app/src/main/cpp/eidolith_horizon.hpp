// SPDX-License-Identifier: Apache-2.0
#pragma once

#include "eidolith_summits.hpp"
#include "eidolith_underways.hpp"
#include "eidolith_loomwood.hpp"
#include <algorithm>
#include <cmath>
#include <cstdint>

namespace eidolith::lumen::horizon {
using Ink=std::uint32_t;
using summits::grain;
using summits::Drift;
inline Ink tone(Ink ink,unsigned alpha) noexcept {return (ink&0xffffffu)|(alpha<<24);}

struct SkyPaint {Ink distant,bank,lee,rim,glow;};
template<class S> SkyPaint colors(S& s) noexcept {
    const bool warm=s.region==2 || s.region==5;
    const bool ice=s.region==1 || s.region==4;
    const bool sea=s.region==7 || s.region==8;
    return {
        s.wet(s.lit(0x8b464679,warm ? 0x97ad5472 : ice ? 0xb27c8cc4 : 0x93936f97),0xaa46557f),
        s.wet(s.lit(0xd22c2c5b,warm ? 0xba8d4a65 : sea ? 0xb63f778d : 0xba43547c),0xc0424869),
        s.wet(s.lit(0xe2202146,warm ? 0xdf633356 : 0xdf292f56),0xdf292744),
        s.wet(s.lit(0xc58473b4,warm ? 0xe9ffb56c : ice ? 0xdce1f8fc : 0xd99cafce),0xb78684a6),
        s.wet(s.lit(0xffffce76,ice ? 0xffbefffc : 0xffffdfa7),0xf2ffbe87)};
}

// Brush a distant row of broken ridgelines. The signed column is tied to
// the center of the camera and shared by all surface climates at a seam.
template<class S> void range(S& s,SkyPaint a,float d) noexcept {
    const float step=std::max(s.w/144,d*.19f);
    const Drift band(.046*s.eye,s.w,step);
    const float high=s.base-(s.region==5?6.5f:7.6f)*d;
    const float foot=s.base-4.2f*d;
    const Ink fade=tone(a.distant,0);
    s.group([&] {
        unsigned key=0;
        for(int i=0;i<=144;i++) {
            const unsigned col=unsigned(band.first+i);
            const auto j=col&31u;
            if(!i || !j)key=grain((col>>5)^s.seed^0xad53u);
            const float pivot=10.f+(key%13);
            const float tilt=(j+.5f-pivot)/(j<pivot ? pivot : 32.f-pivot);
            const float flank=1-std::abs(tilt);
            const float cut=(key>>((j*3)%28))&7u;
            const float shoulder=std::max(0.f,1.f-std::abs(tilt+(((key>>3)&1)?.54f:-.41f))*4.f);
            const float rise=flank*(2.1f+.21f*((key>>6)%17))+.072f*cut+.89f*shoulder;
            const float left=band.edge(i,step), right=band.edge(i+1,step);
            const float y=high-rise*d;
            s.wash(left,y,right,foot,a.distant,fade);
            if(rise>1.64f && tilt<.32f) {
                const float run=(.18f+.35f*flank+.055f*cut)*d;
                s.wash(left,y,right,y+run,tone(tilt<=0 ? a.rim : a.bank,103),fade);
            }
        }
    });
}

// Rising bank on the lee side. A cluster is drawn as an entire silhouette
// with one unequal limb or shoulder and a crown specific to that climate.
template<class S> void thickets(S& s,SkyPaint a,float d) noexcept {
    const float step=std::max(s.w/29,d*.95f);
    const Drift line(.16*s.eye,s.w,step);
    for(int i=-1;i<=31;++i) {
        const float x=line.edge(i,step);
        if(x+step*1.4f<=0 || x-step>=s.w)continue;
        const unsigned key=grain(unsigned(line.first+i)^s.seed^0x2783u);
        const float y=s.base-(4.45f+.11f*(key%11))*d;
        const float size=d*(1.26f+.145f*((key>>16)%23));
        const float top=y-size;
        const Ink shadow=tone(a.bank,139),mist=tone(a.bank,0);
        s.group([&] {
            s.wash(x,y,x+step,s.base-1.6f*d,a.bank,mist);
            if(s.region==5 || s.region==18) {
                for(int j=0;j<6;++j) {
                    const float wear=.037f*((key>>(j+6))&3u);
                    const float wide=step*(.35f+wear+.006f*j*j);
                    const float l=x+.5f*step-wide;
                    const float hi=top+.16666667f*size*j;
                    const float low=top+.16666667f*size*(j+1);
                    s.bar(l,hi,x+.5f*step+wide,low,shadow);
                    s.bar(l,hi,l+wide*.34f,low,tone(a.rim,j==0 ? 131 : 57));
                }
            } else if(s.region==2 || s.region==0) {
                const float sway=.045f*std::sin(2*s.t+float(key%17));
                const float cx=x+step*(.4f+sway);
                s.bar(cx-.08f*d,top,cx+.08f*d,y,shadow);
                for(int j=0;j<4;++j) {
                    const float spread=step*(.47f+.15f*j);
                    const float h=top+.15f*d*j;
                    s.bar(cx-spread,h,cx+spread,h+.15f*d,j==0 ? tone(a.rim,94) : shadow);
                    s.bar(cx+.35f*step,h-.14f*d,cx+.77f*step,h,shadow);
                }
            } else {
                const float cx=x+.5f*step;
                s.wash(cx-.09f*d,top,cx+.11f*d,y,a.bank,a.lee);
                const float sway=.17f*std::sin(2*s.t+float(key%11));
                for(int j=0;j<6;++j) {
                    const float h=top+size*j*.122f;
                    const float wing=step*(.12f+.099f*j);
                    const float turn=wing*sway;
                    s.wash(cx-wing+turn,h,cx+wing+turn,h+size*.34f,shadow,a.bank);
                    if(j<4)s.bar(cx-wing+turn,h,cx+turn,h+d*.088f,tone(a.rim,93));
                }
            }
        });
    }
}

template<class S> void palace(S& s,SkyPaint a,float x,float foot,float d,unsigned key) noexcept {
    const Ink shade=tone(a.lee,223),edge=tone(a.rim,178);
    const float roof=foot-3.82f*d;
    const float unit=d*.125f;
    // Drum with three lighted bays. The shades are separate from the
    // windows so neither the crescent nor the real terrain is repainted.
    s.bar(x-1.48f*d,roof,x+1.48f*d,foot,shade);
    s.bar(x-1.49f*d,roof,x-1.21f*d,foot,edge);
    for(int j=-1;j<2;j++) {
        const float cx=x+j*.78f*d;
        s.bar(cx-.23f*d,roof+.67f*d,cx+.23f*d,roof+2.38f*d,a.bank);
        s.bar(cx-.12f*d,roof+.55f*d,cx+.11f*d,roof+.72f*d,shade);
        s.wash(cx-.12f*d,roof+.72f*d,cx+.12f*d,roof+2.18f*d,a.glow,tone(a.glow,77));
        s.bar(cx-.2f*d,roof+1.6f*d,cx+.2f*d,roof+1.69f*d,shade);
    }
    for(int j=0;j<3;++j) {
        const float y=roof+d*(j==0?0.f:j==1?2.66f:3.1f);
        s.bar(x-1.7f*d,y,x+1.7f*d,y+unit*2,a.bank);
        s.bar(x-1.7f*d,y,x+1.68f*d,y+unit*.68f,edge);
    }
    // Scalloped observatory roof. The late tier adds a turning armillary.
    constexpr int widths[]={3,5,8,10,11,12,13,13,13,13,12,12};
    const float point=roof-12*unit;
    for(int j=0;j<12;++j) {
        const float y=point+j*unit;
        const float r=widths[j]*unit;
        s.bar(x-r,y,x+r,y+unit,shade);
        s.bar(x-r,y,x-r*.31f,y+unit,a.bank);
        s.bar(x-r,y,x-r+unit,y+unit,j<5?a.glow:edge);
        s.bar(x+r*.51f,y,x+r*.58f,y+unit,edge);
    }
    s.bar(x-unit*.7f,point-d,x+unit*.7f,point,a.glow);
    s.bar(x-unit*2,point-.63f*d,x+unit*2,point-.49f*d,edge);
    if(s.quality>=4) {
        const float tilt=.32f*std::sin(s.t*2);
        for(int j=-22;j<=22;++j) {
            const float k=j/23.f;
            const float dx=k*d*2.64f;
            const float dy=std::sqrt(1-k*k)*d*.39f;
            const float y=point+dx*tilt;
            s.bar(x+dx,y+dy,x+dx+d*.12f,y+dy+unit*.72f,a.glow);
            if(j<-11 || j>11)s.bar(x+dx,y-dy,x+dx+d*.12f,y-dy+unit*.62f,edge);
        }
        const float angle=s.t*2+float(key%13);
        const float dx=d*2.64f*std::cos(angle);
        const float y=point+dx*tilt+d*.39f*std::sin(angle);
        s.bar(x+dx-.32f*d,y-unit,x+dx+.32f*d,y+unit,a.glow);
        s.bar(x+dx-unit,y-.32f*d,x+dx+unit,y+.32f*d,a.glow);
    }
    for(int side : {-1,1}) {
        const float spire=x+side*2.18f*d;
        const float top=roof+(.79f+.24f*((key>>(6+side))&3u))*d;
        s.bar(spire-.42f*d,top,spire+.42f*d,foot,shade);
        s.bar(spire-.27f*d,top+.22f*d,spire+.19f*d,top+.84f*d,a.glow);
        s.bar(spire-unit*.4f,top,spire+unit*.4f,foot,shade);
        for(int j=0;j<8;j++) {
            const float w=(8-j)*unit*.59f;
            const float y=top-j*unit;
            s.bar(spire-w,y,spire+w,y+unit,shade);
            s.bar(spire-w,y,spire-w+unit*.6f,y+unit,edge);
        }
        s.bar(spire-unit*.4f,top-d*1.98f,spire+unit*.4f,top-d*.83f,a.rim);
        const float wind=std::sin(s.t*4+float(side))*.16f;
        for(int j=0;j<6;++j) {
            const float y=top-d*(1.91f+wind*j*.19f);
            s.bar(spire+j*unit,y,spire+(j+1)*unit,y+(.43f-.04f*j)*d,j==0 ? a.glow : 0xdcdf7783);
        }
    }
}

// Near a weathered span the deck stops short of a missing keystone. The
// broken side leaves open sky all the way to the actual distant foothills.
template<class S,class Pier> void aqueduct(S& s,SkyPaint a,float d,Pier pier) noexcept {
    const float span=std::max(s.w/7.2f,d*6.65f);
    const Drift road(.015*s.eye+double(s.seed%85)/85.,s.w,span);
    const float deck=s.base-7.25f*d;
    const Ink shade=tone(a.lee,194),base=tone(a.bank,0);
    const auto arch=[&](int j) {
        const float t=std::abs(j-9.5f)/10;
        return deck+(.69f+2.74f*t*t*t)*d;
    };
    // The middle ten stones share their profile across every intact arch.
    // Consecutive columns can share fill and trim only when both visible
    // edges snap to exactly the same pixel. No support overlaps this run.
    int first=20; // No joint is shared below the highest tier.
    if(s.quality>=4) {
        first=9;
        const float crown=arch(first);
        while(first>5) {
            const float next=arch(first-1);
            if(std::floor(crown)!=std::floor(next) ||
               std::floor(crown+.24f*d)!=std::floor(next+.24f*d))break;
            --first;
        }
    }
    for(int i=0;i<=8;++i) {
        const unsigned k=unsigned(road.first+i);
        const float left=road.edge(i,span);
        // A gate can still overhang the viewport when its anchor and
        // the following arch have just gone off the right-hand edge.
        if(((k+s.seed)&3u)==2 && left+3*d>0 && left-3*d<s.w)
            s.group([&] {pier(left,deck,k);});
        if(left>=s.w)continue;
        const unsigned key=grain(k^s.seed);
        const bool broken=((k+s.seed)&3u)==0;
        s.group([&] {
            for(int j=0;j<20;) {
                if(broken && j==5)j=15;
                const int end=j==first ? 20-first : j+1;
                const float l=left+j*(span/20),r=left+end*(span/20);
                const float wear=broken ? .13f*((key>>j)&3u) : 0.f;
                const float y=arch(j);
                const float top=deck+wear*d;
                s.bar(l,top,r,y,a.bank);
                if(broken)s.bar(l,top,r,top+.12f*d,a.rim);
                s.bar(l,y,r,y+.24f*d,shade);
                if(j<2 || j>=18)s.wash(l,y,r,s.base-1.36f*d,shade,base);
                for(int m=j|1;m<end;m+=2) {
                    const float post=left+m*(span/20);
                    s.bar(post,top-.18f*d,post+.17f*d,top,a.bank);
                }
                if(s.quality>=4 && broken)
                    s.bar(l,top+.44f*d,r,top+.55f*d,shade);
                j=end;
            }
            // The unbroken rim crosses twenty equal cells. Its lower edge
            // clears the arch trim, so one continuous inlay keeps coverage.
            if(!broken) {
                const float end=left+20*(span/20);
                s.bar(left,deck,end,deck+.12f*d,a.rim);
                // Two continuous runs on intact stone. They stop above
                // the arch spring and never cross the open middle span.
                if(s.quality>=4) {
                    const float top=deck+.44f*d,bottom=deck+.55f*d;
                    s.bar(left,top,left+5*(span/20),bottom,shade);
                    s.bar(left+15*(span/20),top,end,bottom,shade);
                }
            }
            if(s.quality>=4 && key%3!=1) {
                const float x=left+span*.12f;
                const float bend=.2f*std::sin(4*s.t+float(k&7u));
                for(int j=0;j<8;++j) {
                    const float l=x+j*.095f*d;
                    const float low=deck+(1.62f-.20f*((key>>j)&3u))*d;
                    s.bar(l,deck,l+.095f*d,low+bend*d,j==0 || j==7 ? a.rim : 0xaeda6253);
                }
            }
        });
    }
}

template<class S> void windmill(S& s,SkyPaint a,float x,float floor,float d,unsigned key) noexcept {
    const float y=floor-3.83f*d;
    const float unit=.13f*d;
    for(int j=0;j<14;++j) {
        const float w=(6.f+.42f*j)*unit;
        const float at=y+j*.28f*d;
        s.bar(x-w,at,x+w,at+.28f*d,a.lee);
        s.bar(x-w,at,x-w*.34f,at+.28f*d,a.bank);
        if(j==3 || j==11)s.bar(x-w-unit,at,x+w+unit,at+unit,a.rim);
    }
    for(int j=0;j<8;++j) {
        const float w=(9-j)*unit;
        const float at=y-j*unit;
        s.bar(x-w,at,x+w,at+unit,a.lee);
        s.bar(x-w,at,x-w+unit,at+unit,a.rim);
    }
    for(int side : {-1,1}) {
        const float l=x+side*.67f*d;
        s.wash(l-unit,y+d*1.87f,l+unit,y+d*2.57f,a.glow,a.rim);
    }
    // Some mills have a torn sail. Reef all four cloths toward their
    // spars in a squall without changing the clock period or the still pose.
    const float phase=s.t+float(key%13)*.17f+.04f*s.storm*std::sin(s.t*4);
    const float sheet=1-.49f*s.storm;
    const auto linen=s.wet(s.lit(0xcdbfbedd,0xe4ffcd8c),0xde8b94b1);
    const auto band=s.wet(0xf4c55146,0xf59d4558);
    const float bend=std::sin(phase),lean=std::cos(phase);
    for(int i=0;i<4;i++) {
        const float dx=i%2 ? bend : lean;
        const float dy=i%2 ? -lean : bend;
        const float sign=i<2?1.f:-1.f;
        const bool frayed=(key&2u) && unsigned(i)==((key>>3)&3u);
        for(int j=0;j<20;++j) {
            const float l=x+sign*dx*unit*j;
            const float h=y+sign*dy*unit*j;
            s.bar(l-unit*.6f,h-unit*.6f,l+unit*.6f,h+unit*.6f,a.lee);
            if(j<=6)continue;
            // A bare spar and two strips of hanging fabric.
            const int strips=frayed && j>=13 ? (j==14 || j==16 ? 2 : 1) :
                             (j==7 || j==19 ? 3 : 4);
            for(int k=1;k<=strips;++k) {
                const float width=(1+(k-1)*sheet)*unit;
                const float sx=l-sign*dy*width,sy=h+sign*dx*width;
                const Ink ink=k==1 ? a.glow : (j==10 || j==17 ? band : k==4 ? a.rim : linen);
                s.bar(sx-unit*.7f,sy-unit*.7f,sx+unit*.7f,sy+unit*.7f,ink);
            }
        }
    }
    s.bar(x-unit*2,y-unit*2,x+unit*2,y+unit*2,a.lee);
    s.bar(x-unit,y-unit,x+unit,y+unit,a.glow);
}

template<class S> void belfry(S& s,SkyPaint a,float x,float deck,float d,bool coast) noexcept {
    const float y=deck-5.3f*d;
    const float unit=.13f*d;
    const auto stone=coast ? a.rim : a.bank;
    for(int j=0;j<14;++j) {
        const float w=(5.f+.44f*j)*unit;
        const float line=deck-(14-j)*.25f*d;
        s.bar(x-w,line,x+w,line+.25f*d,a.lee);
        s.bar(x-w,line,x+.07f*d,line+.25f*d,coast && j%5<2?0xdd994862:stone);
        if(!coast && j%6==1)s.bar(x-w,line,x+w,line+unit,a.rim);
    }
    for(int side : {-1,1}) {
        const float at=x+side*.89f*d;
        s.bar(at-unit,y,at+unit,y+2*d,a.lee);
        s.bar(at-unit,y,at,y+2*d,a.rim);
    }
    for(int j=0;j<16;++j) {
        const float cap=(coast?12.f-j*.73f:12.f/(1.f+j*.285f))*unit;
        const float top=y-j*unit;
        s.bar(x-cap,top,x+cap,top+unit,a.lee);
        s.bar(x-cap,top,x-cap*.51f,top+unit,stone);
    }
    s.bar(x-1.35f*d,y,x+1.35f*d,y+unit,a.rim);
    s.bar(x-1.28f*d,y+1.62f*d,x+1.28f*d,y+1.8f*d,a.lee);
    s.bar(x-unit*.56f,y-2.85f*d,x+unit*.56f,y-1.6f*d,a.glow);
    if(coast) {
        s.wash(x-.63f*d,y+unit,x+.63f*d,y+1.6f*d,a.glow,a.rim);
        const float beam=std::sin(2*s.t);
        for(int j=0;j<30;++j) {
            const float mid=x+beam*(j+1)*d*.37f;
            s.bar(mid-.21f*d,y+(.64f-.031f*j)*d,mid+.21f*d,y+(1.04f+.031f*j)*d,tone(a.glow,44-j));
        }
    } else {
        const float swing=.086f*std::sin(s.t*3);
        s.bar(x-unit*.6f,y,x+unit*.6f,y+.48f*d,a.lee);
        for(int j=0;j<7;++j) {
            const float mid=x+j*unit*swing;
            const float at=y+.34f*d+j*unit;
            const float w=unit*(2.1f+.044f*j*j);
            s.bar(mid-w,at,mid+w,at+unit,j==6?a.glow:a.rim);
            s.bar(mid-w,at,mid-w*.47f,at+unit,a.glow);
        }
        s.bar(x-unit,y+1.29f*d,x+unit,y+1.41f*d,a.glow);
    }
}

// These distant trades have no gameplay coordinates, discovery emblems
// or invented occupants. Work in eighths of a skyline tile, positive up
// from the terrace. One atomic group includes the supporting terrain.
template<class S> struct Rooftops {
    S& s;
    SkyPaint a;
    float x,deck,p;
    unsigned key;

    void block(float left,float foot,float width,float height,Ink ink) const noexcept {
        s.bar(x+left*p,deck-(foot+height)*p,x+(left+width)*p,deck-foot*p,ink);
    }
    void bay(float mid,float foot,float r,float height) const noexcept {
        const auto lamp=s.lit(a.glow,tone(a.glow,177));
        block(mid-r-1,foot-1,r*2+2,height+2,a.lee);
        s.wash(x+(mid-r)*p,deck-(foot+height)*p,x+(mid+r)*p,deck-foot*p,lamp,a.rim);
        if(r>1.5f)block(mid-.5f,foot,1,height,a.lee);
    }
    void pennant(float mid,float foot,Ink dye) const noexcept {
        block(mid-.5f,foot,1,9,a.rim);
        const float gust=(.65f+s.storm)*std::sin(4*s.t+float(key%11));
        for(int i=0;i<7;++i) {
            const float y=foot+4+gust*i/6+.8f*std::sin(s.t*3+i);
            block(mid+i,y+i*.25f,1,4-i*.33f,i==0?a.glow:dye);
        }
    }
    // The lower walking surface carries the lanterns. The upper rope
    // sags a little further between the two end posts.
    void rope(float left,float right,float start,float end,Ink lamp) const noexcept {
        for(int i=0;i<24;++i) {
            const float t=(i+.5f)/24.f;
            const float curve=4*t*(1-t);
            const float y=start+t*(end-start)-5*curve;
            const float l=left+(right-left)*(i/24.f);
            const float width=left+(right-left)*((i+1)/24.f)-l;
            block(l,y,width,1.7f,a.lee);
            block(l,y+6-curve,width,1,a.rim);
            if(i%4==0)block(l,y,1,6,a.bank);
            if(s.quality>=4 && i%8==4) {
                const float swing=.85f*std::sin(3*s.t+i);
                block(l,y-3,1,4,a.lee);
                block(l+swing-1,y-5,2,3,lamp);
            }
        }
    }
    // Rain chains. The bead swells under a hooked spout, falls with a
    // little drift and bursts against the sill. No free-standing rain
    // particles, clocks or extra layers. All coordinates are roof-local.
    void spout(float edge,float top,float sill,int side) const noexcept {
        if(s.storm<=0)return;
        const float cycle=s.t*(12*.15915494f)+float((key>>5)%17)*.061f+side*.23f+edge*.037f;
        const float t=cycle-std::floor(cycle);
        const float fall=std::clamp((t-.22f)*1.63f,0.f,1.f);
        const float splash=std::max(0.f,(t-.834f)*6);
        const auto water=s.lit(0xff92bbef,0xffa1e5ed);
        const auto ink=tone(water,unsigned(s.storm*222));
        const float x=edge+side*.5f;
        const float bottom=top-2-(top-sill-2)*fall*fall;
        block(edge-2,top,4,1,ink);
        block(x-1,top-1,2,1,ink);
        block(edge-.5f,sill,1,top-sill-1,tone(water,unsigned(s.storm*65)));
        block(edge-2,sill-1,4,1,ink);
        if(splash>0) {
            for(int j : {-1,1})block(edge-.5f+j*splash*2,sill+6*splash*(1-splash),
                                    1,1,tone(water,unsigned(210*s.storm*(1-splash))));
        } else {
            block(x-.6f-side*.5f*fall,bottom,1.2f,1+2*fall,
                  tone(water,unsigned(s.storm*241*std::min(1.f,6*t))));
        }
    }
    void reedHouse(float cx,float height,float r) const noexcept {
        const Ink thatch=s.wet(s.lit(0xdd9f6b69,0xe1db9359),0xe6856c77);
        for(int j=-1;j<=1;++j) {
            const float left=cx+j*(r-2);
            block(left-1,0,2,height,a.lee);
            block(left-1,1,1,height-1,a.bank);
        }
        block(cx-r-2,height-2,r*2+4,2,a.rim);
        block(cx-r,height,r*2,10,a.lee);
        for(int j=-1;j<=1;++j)bay(cx+4*j,height+2,1,6);
        for(int i=0;i<9;++i) {
            const float side=r+2-(r-2)*i/8;
            const float y=height+9+i;
            block(cx-side,y,2*side,1,a.bank);
            block(cx-side,y,side*.8f,1,i==0?a.glow:thatch);
            block(cx+side-1,y,1,1,a.rim);
        }
        for(int j=-1;j<=1;j+=2)block(cx+j*3-1,height+17,2,3,a.rim);
        if(s.quality>=4)for(int j=-7;j<=7;j+=2)
            block(cx+j,height+8-((key>>(j+7))&1u),1,2,thatch);
        for(int side : {-1,1})spout(cx+side*(r+1),height+9,height,side);
    }
    void fen(bool mill) const noexcept {
        const float loft=19.f+((key>>5)&3u);
        if(!mill) {
            rope(-16,16,loft,loft+7,0xfffdaf5e);
            reedHouse(-13,loft,8);
            reedHouse(14,loft+7,7);
            return;
        }
        reedHouse(7,loft,12);
        block(-20,loft-2,22,3,a.lee);
        block(-18,0,2,loft,a.bank);
        block(-9,0,2,loft,a.lee);
        // The spokes are cut through. Rain catches the descending buckets.
        const float mid=loft-3;
        const Ink wood=s.wet(a.bank,0xff668391);
        for(int j=-11;j<=11;++j) {
            const float r=std::sqrt(132.25f-j*j);
            for(float sign : {-1.f,1.f})
                block(-13+j,mid+sign*r-1.6f,1,3.2f,j<0?a.rim:a.lee);
        }
        for(int j=0;j<8;++j) {
            const float angle=s.t+j*.78539816f;
            const float dx=std::cos(angle),dy=std::sin(angle);
            for(int i=1;i<=11;++i)block(-14+dx*i,mid+dy*i-1,2,2,wood);
            block(-15+dx*12,mid+dy*12-1,4,2,dy<0?a.rim:a.glow);
        }
        block(-15,mid-2,5,5,a.lee);
        block(-14,mid-1,2,2,a.glow);
    }
    void granary() const noexcept {
        // Wheat barn with a cross-braced gable and a wind vane.
        // Two banded silos stand in the lee.
        for(int j=0;j<2;++j) {
            const float cx=7.f+10*j;
            const float height=39.f-14*j+((key>>(3*j))&7u);
            block(cx-5,0,10,height,a.lee);
            block(cx-5,0,4,height,a.bank);
            for(int i=5;i<height;i+=7)block(cx-5,i,10,1,a.rim);
            for(int i=0;i<6;i++) {
                const int r=7-i;
                block(cx-r,height+i,r*2,1,a.lee);
                block(cx-r,height+i,r,1,i<2?a.bank:a.rim);
            }
            bay(cx,height-6,1,4);
        }
        block(-20,0,23,21,a.lee);
        block(-20,18,23,2,a.rim);
        block(-11,18,3,16,a.bank);
        for(int i=0;i<14;++i) {
            const float y=20.f+i;
            block(-23+i,y,28-2*i,1,a.lee);
            block(-23+i,y,3,1,a.rim);
            block(2-i,y,2,1,a.bank);
            if(i<9)for(int side : {-1,1})block(-10+side*i,19+i,2,2,a.bank);
        }
        for(int j=-1;j<=1;++j)bay(-9+6*j,10,1.5f,5);
        bay(-9,23,2,5);
        // Barn doors close over the loft light as rain sets in.
        for(int side : {-1,1}) {
            const float w=2+2*s.storm;
            const float edge=side<0 ? -13.f : -5-w;
            block(edge,22,w,7,s.wet(0xff93515a,0xff8a515d));
            block(edge,23,w,1,a.rim);
            block(edge,27,w,1,a.rim);
            block(edge+(side<0?w-1:0),24,1,3,a.lee);
        }
        pennant(-9,33,0xffd56746);
    }
    void canopy(float cx,float floor) const noexcept {
        // A living bole pierces both the balcony and the crooked hip roof.
        const Ink moss=s.wet(0xe270a58f,0xe05a909a);
        block(cx-3,0,6,floor+31,a.lee);
        block(cx-3,0,1,floor+30,a.rim);
        for(int i=0;i<4;++i) {
            const float w=12.f-i*2.6f+((key>>(i+(cx<0?6:10)))&1u);
            const float y=floor+15+5*i;
            block(cx-w,y,w*2,4,a.lee);
            block(cx-w+2,y+4,w*2-4,2,moss);
        }
        for(float side : {-1.f,1.f})for(int i=0;i<8;++i) {
            block(cx-1+side*(2+i),floor-10+i,2,3,a.bank);
            block(cx-1+side*(2+i),floor+11+i,2,3,a.bank);
        }
        block(cx-11,floor-2,22,2,a.lee);
        block(cx-11,floor,22,1,a.rim);
        block(cx-7,floor+1,14,9,a.bank);
        bay(cx,floor+2,2,6);
        for(int j=0;j<4;++j) {
            block(cx-10+2*j,floor+9+j*2,20-4*j,2,j==0?moss:a.lee);
            block(cx-10+2*j,floor+9+j*2,2,2,a.rim);
        }
        for(int j : {-9,9}) {
            block(cx+j,floor+5,1,4,a.lee);
            block(cx+j-1,floor+4,2,2,a.glow);
        }
        // Hanging pine moss shelters the upper gallery. Rain weighs the
        // tips down while gusts carry the lower tiers away from the trunk.
        const float gust=std::sin(3*s.t+float(key%13)+cx*.2f);
        const auto tips=s.wet(s.lit(0xd667b3a7,0xe895d9ab),0xd398ccdb);
        const auto vine=s.wet(0xd349887d,0xee3d6579);
        for(int side : {-1,1})for(int j=0;j<3;++j) {
            const auto knot=key>>(j*4+(side<0?2:4)+(cx<0?12:0));
            const float branch=cx+side*(11.f-2*j+(knot&1u));
            const float y=floor+18+5*j;
            const float lean=gust*(.4f+s.storm)+.95f*s.storm;
            const float low=y-4-((knot>>1)&3u)-s.storm*2;
            block(branch-2,y,4,1,tips);
            block(branch-1,y-4,2,4,vine);
            block(branch-.5f+lean*.4f,low,1.25f,y-3-low,vine);
            block(branch-1+lean*.5f,low-1,2,1,tips);
        }
    }
    void cloudpine(bool chapel) const noexcept {
        const float high=22.f+((key>>4)&3u);
        rope(-17,17,high-7,high,a.glow);
        canopy(17,high);
        if(chapel)belfry(s,a,x-12*p,deck,p*6.6f,false);
        else canopy(-16,high-7);
    }

    void prism() const noexcept {
        // Vitrial. Two open tuning forks hold a slow-turning cut stone.
        const Ink glass=s.wet(0xcd81e7f1,0xcf7a9ece);
        for(int j=0;j<4;++j) {
            block(-21+j*2,j*3,42-4*j,3,a.lee);
            block(-21+j*2,j*3+2,42-4*j,1,a.rim);
        }
        for(int side : {-1,1}) {
            for(int j=0;j<18;++j) {
                const int cx=side*(11+j*(18-j)/12);
                const int w=j<12?4:3-(j-12)/2;
                block(cx-w,12+j*2,2*w,2,a.lee);
                block(cx-w,12+j*2,w,2,glass);
                block(cx-w,12+j*2,1,2,a.glow);
                if(j==6 || j==12)block(cx-w-2,12+2*j,2*w+4,1,a.rim);
            }
        }
        const float phase=(key%23)+s.t*2;
        const float hover=30+2*std::sin(phase);
        const float facet=std::sin(phase*1.5f);
        for(int i=-12;i<=12;++i) {
            const float radius=1+(12-std::abs(i))*.65f;
            const float split=radius*(.85f+.62f*facet);
            block(-radius,hover+i,radius*2,1,i<1?a.bank:glass);
            block(-radius,hover+i,split,1,i<1?glass:a.glow);
        }
        if(s.quality>=4)for(int j=0;j<4;++j) {
            const float orbit=phase+j*1.57079633f;
            block(24*std::cos(orbit)-1,hover+16*std::sin(orbit),2,2,a.glow);
        }
    }
    void cloister(float cx,float base,int floors,Ink snow) const noexcept {
        for(int j=0;j<floors;++j) {
            const float y=base+j*13;
            const float half=11.f-2*j;
            block(cx-half,y,2*half,12,a.lee);
            block(cx-half,y,2,11,a.bank);
            for(int i=-1;i<=1;++i)bay(cx+4*i,y+2,1,5);
            block(cx-half-3,y+8,2*half+6,2,a.bank);
            for(int i=0;i<4;++i) {
                const float w=half+3.f-2*i;
                block(cx-w,y+10+i,2*w,1,snow);
                block(cx+.5f*w,y+10+i,.5f*w,1,a.rim);
            }
            for(int i : {-1,1}) {
                const float eave=cx+i*(half+3);
                block(eave-1,y+9,2,3,snow);
                if(s.quality>=4)block(eave,y+4+i,1,6-i,a.rim);
                // Wind-packed cornices over the high gallery. The
                // icicle never descends into the next row of windows.
                if(s.storm>0) {
                    const float mass=s.storm*(1.5f+((key>>(j*2+i+2))&1u));
                    block(eave-2,y+10,4,mass,snow);
                    block(eave-1,y+9-mass,2,mass,snow);
                    block(eave-.5f,y+9-3*mass,1,2*mass,snow);
                }
            }
        }
        const float apex=base+floors*13;
        for(int i=0;i<6;++i)block(cx-6+i,apex+i,12-2*i,1,i<4?a.bank:snow);
        block(cx-.5f,apex+5,1,5,a.glow);
    }
    void rimepeak(bool pass) const noexcept {
        // The gallery sits well above the foreground glaciers. On a
        // lower pass its covered bridge joins two shorter sanctuaries.
        const Ink snow=s.wet(s.lit(0xff9cc5ed,0xffe5faff),0xffa8bbc8);
        block(-20,0,40,7,a.lee);
        block(-21,7,42,2,snow);
        if(pass) {
            block(-18,8,36,12,a.bank);
            block(-18,19,36,2,snow);
            for(int j=-2;j<=2;++j)bay(j*5.f,12,1,5);
            cloister(-15,20,2,snow);
            cloister(15,20,1,snow);
        } else {
            const float high=9.f+((key>>6)&3u);
            block(-19,8,38,high,a.bank);
            for(int j=-2;j<=2;++j)bay(j*6.f,10,1,6);
            cloister(0,8+high,3,snow);
        }
        const int wisps=s.quality>=4?6:3;
        const float flue=pass?4.f:16.f;
        block(flue,15,3,9,a.lee);
        block(flue-1,23,5,1,snow);
        for(int j=0;j<wisps;++j) {
            const float time=s.t*.318309886f+float(j)/wisps;
            const float rise=time-std::floor(time);
            const float w=2+rise*3;
            const float left=flue+rise*(2+5*s.storm)+std::sin(s.t*3+rise*4);
            block(left,24+rise*17,w,2,tone(snow,unsigned(rise*(1-rise)*310)));
        }
    }
    // A shallow gust lifts grit off the sunward parapet. Keep the dust
    // inside the three-tile overhang of this pier, even at the far edge.
    void dust(float left,float y) const noexcept {
        if(s.storm>=1)return;
        const auto clay=s.lit(0xffe49d89,0xffffcb7b);
        const int grains=s.quality>=4?12:7;
        for(int i=0;i<grains;++i) {
            const float cycle=s.t*(5*.15915494f)+i*.381966f+float(key%37)*.028f;
            const float t=cycle-std::floor(cycle);
            const float rise=4*t*(1-t);
            const float h=rise*(2+((key>>(2*i))&7u));
            const float spread=2+((key>>(i+9))&3u);
            const float x=left+t*22;
            const auto alpha=unsigned(190*(1-s.storm)*rise);
            block(x,y+h,spread,1,tone(clay,alpha));
            if(i%3==0)block(x-2,y+h-1,spread*2,2,tone(clay,alpha/3));
        }
    }
    void sunscar(bool stairs) const noexcept {
        const auto ochre=s.wet(s.lit(0xdf994c60,0xe4ca6752),0xd5905c68);
        const auto rim=s.wet(a.rim,0xdddea06e);
        if(stairs) {
            // A terraced wayhouse above two intact aqueduct spans.
            for(int i=0;i<6;++i) {
                const int w=22-3*i;
                block(-w,i*4,2*w,4,a.lee);
                block(-w,i*4,w,4,ochre);
                block(-w,i*4+3,2*w,1,rim);
                block(-3,4*i,6,3,a.bank);
                block(-2,4*i+1,4,1,rim);
            }
            for(int i=0;i<3;++i)block(-6+5*i,24,2,9,a.lee);
            block(-9,33,18,3,ochre);
            block(-10,36,20,1,rim);
            pennant(0,37,0xdfb73b58);
        } else {
            // Pylon gate with a split lintel and a suspended sun disc.
            block(-19,26,38,4,a.lee);
            for(int j : {-1,1}) {
                const int cx=j*13;
                for(int i=0;i<8;++i) {
                    const int r=9-i/2;
                    block(cx-r,4*i,2*r,4,a.lee);
                    block(cx-r,4*i,r,4,ochre);
                    if(i%3==1)block(cx-r,4*i,2*r,1,rim);
                }
                block(cx-8,32,16,3,a.bank);
                block(cx-9,35,18,1,rim);
                block(cx-1,12,2,9,a.glow);
                if(((key>>(3+j))&1u)==0)pennant(cx,36,0xffea9354);
            }
            block(-.5f,22,1,4,rim);
            for(int j=-3;j<=3;++j) {
                const int w=4-std::abs(j)/2;
                block(-w,19+j,2*w,1,j<0?rim:a.glow);
            }
        }
        dust(stairs ? -6.f : -8.f,37);
    }
    void dreadtide(bool wreck) const noexcept {
        // A stripped hulk in the trench, or a sea gate with its bronze
        // teeth held apart. The arch never paints over the open channel.
        const auto signal=s.wet(0xeaa5fbdd,0xe598d9ef);
        const auto pitch=s.lit(0xe2191938,0xe42b244a);
        if(wreck) {
            for(int i=0;i<10;++i) {
                const int w=13+i;
                block(-w,2*i,2*w,2,pitch);
                if(i%3==0)block(-w,2*i,w,1,a.rim);
            }
            for(int side : {-1,1}) {
                const int mast=side*10,cap=side<0?72:55;
                block(mast-1,20,2,cap-20,pitch);
                block(mast-9,cap-6,18,2,a.bank);
                block(mast-9,cap-5,18,1,a.rim);
                for(int j=0;j<15;++j) {
                    const float l=mast-7.f+j;
                    const float rags=5+((key>>(j+(side<0?0:6)))&7u);
                    const float pull=(1+s.storm)*std::sin(s.t*4+.25f*j);
                    if(rags>5)block(l,cap-6-rags+pull,1,rags-pull,tone(a.rim,185));
                    const float rise=(cap-26)/15.f;
                    block(mast+side*(j*.68f),cap-6-(j+1)*rise,1.4f,rise,pitch);
                }
                block(mast-4,cap-27,1,18,pitch);
                for(int j=0;j<6;++j)block(mast-4,cap-11-j*3,3,1,a.bank);
                bay(mast,12,2,5);
                if(side<0)pennant(mast,cap-1,0xe5809dc1);
            }
            return;
        }
        for(int side : {-1,1}) {
            for(int i=0;i<31;++i) {
                const int cx=side*(i<19?16:16-(i-18)*(i-18)/10);
                const int r=i<19?5:4;
                block(cx-r,2*i,2*r,2,pitch);
                block(cx-r,2*i,2,2,a.bank);
                if(i<28)block(cx-side*r,2*i,1,2,a.rim);
            }
            const int tower=side*16;
            block(tower-3,40,6,22,pitch);
            for(int i=0;i<6;++i)block(tower-3+i*.5f,62+i,6-i,1,a.bank);
            bay(tower,52,1,7);
            block(tower-4,60,8,1,signal);
        }
        for(int i=-3;i<=3;++i) {
            const float mid=i*3.f;
            const float n=std::abs(i)*.75f;
            block(mid,50-n,1,10-std::abs(i),a.bank);
            block(mid-1,48-n,3,3,i==0?a.glow:signal);
        }
        block(-3,58,6,7,a.lee);
        block(-1,60,2,4,signal);
    }
    void aurora(bool haven) const noexcept {
        if(!haven) {
            belfry(s,a,x,deck,p*8,true);
            return;
        }
        // A signal basket hangs from the rope joining two salt piers.
        // Its vertical motion follows the supplied storm.
        const auto teal=s.wet(0xff6ddacf,0xff9ec6df);
        for(int side : {-1,1}) {
            const int mid=side*16;
            block(mid-4,0,8,39,a.lee);
            block(mid-3,0,3,39,a.bank);
            block(mid-6,37,12,3,a.rim);
            block(mid-5,40,10,9,a.lee);
            bay(mid,41,3,7);
            for(int i=0;i<7;++i) {
                const int w=8-i;
                block(mid-w,49+i,w*2,1,a.lee);
                block(mid-w,49+i,w,1,teal);
            }
            pennant(mid,56,teal);
            spout(mid+side*6.f,49,40,side);
        }
        rope(-16,16,38,38,teal);
        const float buoy=23+(1+2*s.storm)*std::sin(4*s.t);
        block(-.5f,buoy,1,34-buoy,a.lee);
        block(-3,buoy,6,5,a.lee);
        block(-2,buoy+1,4,3,a.glow);
        block(-1,buoy-2,2,2,teal);
    }

    void draw(bool alternate) const noexcept {
        switch(s.region) {
            case 0: fen(!alternate);break;
            case 1:
                if(alternate)prism();else palace(s,a,x,deck,p*8,key);
                break;
            case 2:
                if(alternate)granary();else windmill(s,a,x,deck,p*8,key);
                break;
            case 3: cloudpine(alternate);break;
            case 4: rimepeak(alternate);break;
            case 5: sunscar(alternate);break;
            case 7: dreadtide(alternate);break;
            case 8: aurora(alternate);break;
        }
    }
};

template<class S> void landmarks(S& s,SkyPaint a,float d) noexcept {
    if(s.region==5) {
        aqueduct(s,a,d,[&](float x,float deck,unsigned pier) {
            Rooftops<S>{s,a,x,deck,d*.125f,grain(pier^s.seed)}
                .draw((((pier>>2)^(s.seed>>5))&1u)!=0);
        });
        return;
    }
    if(s.region>=16)return;
    const bool mill=s.region==2,forest=s.region==3 || s.region==0;
    const bool coast=s.region==7 || s.region==8;
    const float period=std::max(s.w*(mill?.96f:forest?1.11f:.84f),d*23.1f);
    const double offset=mill?.11:forest?-.33:coast?.31:.065;
    const Drift site(.0039*s.eye+double(s.seed%85)/85.+offset,s.w,period);
    for(int i=0;i<=2;i++) {
        const auto key=grain(unsigned(site.first+i)^s.seed);
        const float x=site.edge(i,period);
        const float radius=5.8f*d;
        const float reach=coast?11.4f*d:radius;
        if(x+reach<0 || x-reach>=s.w)continue;
        const float deck=s.base-(mill?5.7f:forest?6.44f:coast?3.42f:7.25f)*d;
        s.group([&] {
            const float step=radius/24;
            const bool falls=s.quality>=4 && !mill && !coast;
            for(int j=-24;j<24;j++) {
                const float left=x+j*step;
                // The central terrace is flat from -11 through +11. Split
                // after each spillway, leaving the next facade in front of
                // the falling light in the original painter order.
                if(j==-11)j=falls?1:11;
                else if(j==2)j=11;
                const float slope=std::max(0, std::abs(j)-11)*.075f;
                const float top=deck+d*slope*(2.94f+.27f*((key>>(unsigned(j)&15))&3u));
                const float right=x+(j+1)*step;
                s.wash(left,top,right,s.base-d,tone(a.lee,225),tone(a.bank,0));
                s.bar(left,top,right,top+.11f*d,a.rim);
                if(falls && j%10==1) {
                    const float l=x+j*step;
                    // A trickle pierced by thin bands of falling light.
                    for(int k=0;k<6;k++) {
                        const float at=l+k*.085f*d;
                        const float low=top+d*(3.7f+.06f*((key>>k)&7u));
                        const float cycle=s.t*.47746483f+k*.254f;
                        const float y=top+d*2.6f*(cycle-std::floor(cycle));
                        s.wash(at,top,at+.086f*d,low,tone(a.rim,155),tone(a.rim,0));
                        s.wash(at,y,at+.086f*d,y+d*.54f,tone(a.glow,151),tone(a.glow,0));
                    }
                }
            }
            const bool alternate=((unsigned(site.first+i)^s.seed)&1u)==0;
            Rooftops<S>{s,a,x,deck,d*.125f,key}.draw(alternate);
        });
    }
}

// Fine strips of high cloud catch the same prevailing light on either
// side of a seam. Reduced motion simply holds the supplied phase.
template<class S> void ribbons(S& s,SkyPaint a,float d) noexcept {
    const float stride=std::max(s.w/4.7f,d*7.4f);
    const Drift clouds(.007*s.eye+.214*std::sin(s.t),s.w,stride);
    for(int i=-1;i<7;i++) {
        const auto key=grain(unsigned(clouds.first+i)^s.seed^0x5112u);
        const float x=clouds.edge(i,stride);
        const float y=s.base-d*(11.9f+.25f*(key%15));
        const float step=stride*.039f;
        s.group([&] {
            for(int j=0;j<27;j++) {
                const float l=x+j*step;
                const float r=x+(j+1)*step;
                const float taper=1.f-std::abs(j-13)/14.f;
                const float top=y-d*taper*(.76f+.15f*((key>>(j%22))&3u));
                s.wash(l,top,r,y,tone(a.rim,47),tone(a.rim,13));
            }
            // Only the crown varies. The two lower runs have identical
            // vertical profiles and disjoint, contiguous snapped edges.
            const float end=x+17*step;
            s.bar(x,y,end,y+.083f*d,tone(a.glow,82));
            s.wash(x+5*step,y+.2f*d,end,y+.7f*d,tone(a.glow,36),tone(a.glow,0));
        });
    }
}

template<class S> void beyond(S& s) noexcept {
    const auto a=colors(s);
    const float d=std::min(s.u,s.base/16.f);
    if(d<1)return;
    if(s.quality>=4)ribbons(s,a,d);
    range(s,a,d);
    if(s.quality>=3)landmarks(s,a,d);
    if(s.quality>=2)thickets(s,a,d);
}

// Diffuse motes in the local climate pigment. Dust, spray, ash and ice
// use the same authoritative clock as the original weather animation.
template<class S> void particles(S& s,float top,float depth,Ink ink,bool falling) noexcept {
    const float step=std::max(s.w/18,s.u*1.42f);
    const Drift bins(.17*s.eye,s.w,step);
    const unsigned amount=1u<<(s.quality-1);
    const float d=std::max(1.f,s.u*.05f);
    for(int i=-1;i<=19;++i) {
        const float left=bins.edge(i,step);
        for(unsigned j=0;j<amount;++j) {
            const auto key=grain(unsigned(bins.first+i)*293u^s.seed^(j*11621u));
            const float cycle=(key%523)/523.f+s.t*.15915494f*(falling?3:1);
            const float phase=cycle-std::floor(cycle);
            const float x=left+step*((key>>9)%167/167.f+.19f*std::sin(2*s.t+float(key&31)));
            const float y=top+depth*(falling ? phase : 1-phase);
            const float glow=4*phase*(1-phase);
            const auto alpha=unsigned(glow*(69+((key>>12)&63u)));
            const float size=d*(1.f+.2f*(key%4));
            if(alpha<5)continue;
            s.group([&] {
                if(s.quality>=3 && (key&3u)==0)
                    s.bar(x-size,y-size,x+size*2,y+size*2,tone(ink,alpha/4));
                s.bar(x,y,x+size,y+size*(falling?1.84f:1.f),tone(ink,alpha));
            });
        }
    }
}

// High ceiling details only. These are on the distant parallax plane, with
// no knowledge of which playable cells hold ores or undiscovered chambers.
template<class S> void overhang(S& s,underways::Light a,float x,float roof,
                                float d,unsigned key) noexcept {
    const float y=roof+d*(3.03f+.29f*((key>>5)%7));
    const float cycle=s.t*.318309886f+float(key%49)*.021f;
    const float glow=.5f+.5f*std::sin(s.t*2+float(key&31u));
    const auto gleam=tone(a.spark,139+unsigned(glow*56));
    const auto rim=tone(a.border,165);
    const auto dark=tone(a.shadow,183);
    const float unit=.096f*d;
    const bool lava=s.region>=14;
    const bool root=s.region==9 || s.region==10;
    const float cable=unit*(root?1.5f:lava?3.f:.61f);
    s.wash(x-cable,roof,x+cable,y,rim,lava ? gleam : dark);
    if(!lava && s.region!=12)for(int j=0;j<7;++j) {
        const float at=roof+(y-roof)*(j/7.f);
        if(root) {
            const float leaf=x+((j&1)?-1.f:1.f)*.21f*d;
            s.bar(leaf-unit,at,leaf+unit,at+3*unit,rim);
            s.bar(leaf-unit,at,leaf+unit,at+unit,gleam);
        } else s.bar(x-unit,at,x+unit,at+unit,dark);
    }
    for(int j=3;j>=1;--j) {
        const float r=4*unit*j;
        const float mid=y+unit*3;
        s.bar(x-r,mid-r,x+r,mid+r,tone(a.spark,8+unsigned(glow*10)));
    }
    if(root) {
        // Upside-down cup fungus, or a cluster of hanging seedpods.
        const bool cap=s.region==10;
        for(int j=0;j<6;++j) {
            const float at=y+j*unit;
            const float w=(cap ? 2.5f+j : 6.f-std::abs(2-j))*unit;
            s.bar(x-w,at,x+w,at+unit,cap && j==5 ? gleam : dark);
            s.bar(x-w,at,x-w+2*unit,at+unit,rim);
        }
        for(int j=-2;j<=2;++j) {
            const float xx=x+j*unit*2.4f;
            const float low=y+(8+((key>>(j+2))&3u))*unit;
            s.wash(xx-unit*.65f,y+6*unit,xx+unit*.65f,low,gleam,dark);
        }
    } else if(s.region==11 || s.region==13) {
        // A steady slate pendant vs a caged brass lamp.
        const bool brass=s.region==13;
        const float w=unit*(brass?5:2);
        s.bar(x-w,y,x+w,y+9*unit,dark);
        s.wash(x-w+unit,y+unit,x+w-unit,y+unit*8,gleam,rim);
        if(brass) {
            s.bar(x-unit*.7f,y,x+unit*.7f,y+unit*9,dark);
            for(int j=0;j<3;++j) {
                const float at=y+4*unit*j;
                s.bar(x-w-unit,at,x+w+unit,at+unit,rim);
            }
            s.bar(x-unit,y+9*unit,x+unit,y+11*unit,gleam);
        }
    } else if(!lava) {
        // Faceted violet cluster with one long, polished face.
        for(int k : {-1,1,0}) {
            const float xx=x+k*4*unit;
            const int n=k==0?14:9;
            for(int j=0;j<n;j++) {
                const float w=unit*(.7f+.54f*std::min(j,n-j));
                const float at=y+(j-2)*unit;
                s.bar(xx-w,at,xx+w,at+unit,dark);
                s.bar(xx-w,at,xx,at+unit,j>n-4?gleam:rim);
            }
        }
    } else {
        s.wash(x-unit,y-8*unit,x+unit,y+unit,gleam,rim);
        s.wash(x-3*unit,y,x+3*unit,y+7*unit,gleam,tone(a.border,0));
    }
    if(s.quality<4)return;
    // Offset the phases to avoid synchronised ribbons or abrupt wrap.
    for(int j=0;j<(root ? 12 : 4);++j) {
        const float u=cycle+j*.271f;
        const float phase=u-std::floor(u);
        const unsigned alpha=unsigned(phase*(1-phase)*497.f);
        const float xx=x+unit*(root?9:2)*std::sin(s.t*2+j*1.86f+key%17);
        const float at=y+d*(1.18f+phase*2.54f);
        s.bar(xx,at,xx+unit,at+unit*(root ? .83f : lava ? 4.f : 1.8f),tone(a.spark,alpha));
    }
}

template<class S> void grotto(S& s,float cameraY) noexcept {
    const auto a=underways::ink[s.region-9];
    const float d=std::min(s.u,s.w*.047f);
    const float dy=d*std::sin(cameraY*.09817477f);
    const float step=std::max(s.w/15,2.84f*d);
    const Drift line(.081*s.eye,s.w,step);
    for(int i=-1;i<=16;++i) {
        const unsigned key=grain(unsigned(line.first+i)^s.seed^0x7321u^(s.region*15671u));
        const float x=line.edge(i,step);
        if(x+step<0 || x-step>=s.w)continue;
        const float roof=(.12f+(key%10)*.013f)*s.h-dy;
        s.group([&] {
            // Jagged cold rock, suspended points with a luminous return.
            const int n=s.quality>=2 ? 2+int((key>>18)&1) : 1;
            for(int k=0;k<n;k++) {
                const float mid=x+float(k)*step*(.21f+.025f*(key%5));
                const float length=d*(1.6f+((key>>(5*k))&7u)*.21f);
                const float wide=(.26f+.03f*((key>>k)&7u))*d;
                s.wash(mid-wide,0,mid+wide,roof,tone(a.shadow,27),tone(a.stone,185));
                for(int j=0;j<7;++j) {
                    const float y=roof+length*j/7.f;
                    const float rx=wide*(1.f-j/7.f);
                    s.bar(mid-rx,y,mid+rx,roof+length*(j+1)/7.f,tone(a.stone,168));
                    s.bar(mid-rx,y,mid-rx*.55f,roof+length*(j+1)/7.f,
                          tone(j>4 ? a.spark : a.border,168));
                }
                s.wash(mid-.18f*d,roof+length,mid+.18f*d,roof+length+d*.74f,
                       tone(a.spark,57),tone(a.spark,0));
            }
        });
        if(s.quality<3 || !(key&1u))continue;
        s.group([&] {
            overhang(s,a,x,roof,d,key);
        });
    }
    particles(s,s.h*.25f,s.h*.6f,a.spark,s.region==11);
    if(s.region==9 || s.region==10)loomwood::draw(s,d,dy);
}

template<class S> void nearby(S& s,float cameraY) noexcept {
    if(s.region>=9 && s.region<=15) {
        grotto(s,cameraY);
        return;
    }
    const auto a=colors(s);
    const float d=s.u;
    const bool coast=s.region==7 || s.region==8;
    const bool upper=s.region==19 || s.region==20;
    const float base=coast ? std::clamp(s.base-d*2.45f,.1f*s.h,.77f*s.h) : s.base;
    particles(s,base*.31f,base*.68f,a.glow,s.region==4 || s.region==19);
    if(!coast && !upper && s.quality<4)return;
    const float step=std::max(s.w/36,d*.64f);
    const Drift trail(.21*s.eye,s.w,step);
    for(int i=-1;i<=37;i++) {
        const unsigned key=grain(unsigned(trail.first+i)^s.seed^137u);
        const float x=trail.edge(i,step);
        const float phase=float(key%29)+s.t*2;
        const float swell=std::sin(phase);
        if(coast) {
            s.group([&] {
                for(unsigned j=0;j<2*s.quality;j++) {
                    const float y=base+d*(.25f+j*.5f+.12f*swell+.06f*((key>>(j*3))&7u));
                    const float l=x+step*(j%2?.26f:.04f)*swell;
                    const float size=std::max(1.f,d*.052f);
                    const float length=step*(.3f+.04f*((key>>j)&7u));
                    s.bar(l,y,l+length,y+size,tone(a.glow,96-8*j));
                    s.bar(l+length*.16f,y+size,l+length*.7f,y+size*2,tone(a.bank,87));
                }
            });
        } else if(upper) {
            const float y=s.h*(.32f+.018f*(key%31));
            s.group([&] {
                const float radius=d*(.17f+((key>>8)&7u)*.04f);
                const float offset=swell*radius;
                for(unsigned j=0;j<s.quality*2;j++) {
                    const float at=x+d*j*.15f;
                    s.bar(at,y+offset,at+d*.13f,y+offset+radius,tone(a.rim,105-12*j));
                }
            });
        } else {
            // A soft, very low bank of wind-blown leaves, grains or snow
            // in front of the panorama but behind the real surface.
            const float y=base-d*(1.8f+.12f*(key%27)+.28f*swell);
            const float mid=x+d*.74f*std::cos(phase);
            const float size=std::max(1.f,d*.079f);
            s.group([&] {
                s.bar(mid,y,mid+size*2,y+size,tone(a.glow,163));
                s.bar(mid-size,y+swell*size,mid,y+swell*size+size,tone(a.rim,161));
            });
        }
    }
}
} // namespace eidolith::lumen::horizon
