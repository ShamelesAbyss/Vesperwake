// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_bridle.hpp"
#include <algorithm>
#include <cstdint>
#include <cstdlib>

namespace eidolith::lumen::echohover {
// Small intact cuts between the Arsenal and Bridle silhouettes. The
// native and Kotlin coverage tests inspect both texels and crop bounds.
constexpr unsigned left(unsigned i) noexcept {
    return i<8?748+54*i:i<13?524+56*(i-8):808+54*(i-13);
}
constexpr unsigned top(unsigned i) noexcept { return i<8?385:i<13?153:209; }
constexpr bool freeCut(unsigned i) noexcept {
    const unsigned x=left(i),y=top(i);
    auto separate=[=](unsigned l,unsigned t,unsigned w,unsigned h) constexpr {
        return x+50<=l || y+34<=t || x>=l+w+2 || y>=t+h+2;
    };
    if(x<arsenal::origin+2 || x+50>arsenal::origin+arsenal::shelf ||
       y<2 || y+34>habitat::top ||
       !separate(velvetdeep::x0,velvetdeep::y0,5*velvetdeep::stride+velvetdeep::w,velvetdeep::strip) ||
       !separate(velvetdeep::lightX,velvetdeep::lightY,velvetdeep::lightWidth,velvetdeep::strip))
        return false;
    for(unsigned j=0;j<32;j++)if(!separate(bridle::xs[j],bridle::top(j),96,32))return false;
    for(unsigned j=0;j<i;j++)if(!separate(left(j),top(j),48,32))return false;
    // Ink is sorted by the linear shelf address. Include the gutters.
    for(unsigned row=y-2;row<y+34;row++) {
        const unsigned lo=row*arsenal::shelf+x-arsenal::origin-2;
        constexpr unsigned n=sizeof(arsenal::ink)/sizeof(arsenal::ink[0]);
        unsigned l=0,r=n;
        while(l<r) {
            const unsigned m=(l+r)/2;
            if((arsenal::ink[m]>>12)<lo)l=m+1;else r=m;
        }
        if(l<n && (arsenal::ink[l]>>12)<lo+52)return false;
    }
    return true;
}
template<unsigned I> struct Checked:Checked<I-1> { static_assert(freeCut(I),"Echohover window occupied"); };
template<> struct Checked<0> { static_assert(freeCut(0),"Echohover window occupied"); };
static_assert(sizeof(Checked<15>)>0);

namespace detail {
constexpr unsigned dusk=0x17132f, mane=0x362051, wine=0x66366f, fur=0x835086,
    plum=0x492760, lip=0xb75788, pink=0xef96ab, blush=0xffc9bb, amber=0xffc778,
    blue=0x766795, pearl=0xcccae0, milk=0xfff1db, snow=0xfffcf2, frost=0x8effeb,
    moon=0x3de5d4, lake=0x278c9e;

// Wing reads from the shoulder out. The free digits spread as the
// wrist lifts, fold in on the return, then extend for the downstroke.
struct Beat {
    int spread, wrist, tip, palm, waist, faceX, faceY;
};
constexpr Beat beats[]={
    {10, 6, 4,12, 9,24,19},{11, 6, 3,12, 9,25,19},
    {12, 5, 3,12, 9,26,19},{16, 6, 4,11, 9,26,19},
    {20, 6, 2,12,10,27,19},{22, 5, 3,15,10,29,20},
    {19, 9, 4,19,12,30,21},{20,14,10,23,16,29,20},
    {18, 6, 1,17,19,28,17},{21, 4, 2,16,19,28,16},
    {23, 7, 8,19,18,28,16},{23,11,16,24,17,27,17},
    {21,14,24,27,16,27,18},{18,15,27,28,16,28,18},
    {15,14,23,26,17,29,18},{15, 9, 8,21,19,28,18},
};

template<unsigned Width> struct Bat {
    uint8_t* page;
    unsigned frame;
    Beat k;
    void dot(int x,int y,unsigned c,unsigned a=255) const noexcept {
        if(unsigned(x)>=48 || unsigned(y)>=32)return;
        auto* p=page+4*((top(frame)+unsigned(y))*Width+left(frame)+unsigned(x));
        p[0]=uint8_t(c>>16); p[1]=uint8_t(c>>8); p[2]=uint8_t(c); p[3]=uint8_t(a);
    }
    void row(int x,int y,int n,unsigned c) const noexcept {
        for(int i=0;i<n;i++)dot(x+i,y,c);
    }
    void line(int x,int y,int u,int v,unsigned c) const noexcept {
        const int d=std::max({std::abs(x-u),std::abs(y-v),1});
        for(int i=0;i<=d;i++)dot((x*(d-i)+u*i+d/2)/d,(y*(d-i)+v*i+d/2)/d,c);
    }
    void velvet(int x,int y,int rx,int ry) const noexcept {
        for(int j=-ry;j<=ry;j++)for(int i=-rx;i<=rx;i++) {
            const int d=i*i*ry*ry+j*j*rx*rx,area=rx*rx*ry*ry;
            if(d>area)continue;
            dot(x+i,y+j,d*4>=area*3?dusk:j>0?mane:(i+j)%4==0?fur:plum);
        }
    }
    void wing(int dir) const noexcept {
        const int cx=dir<0?23:24;
        const int half=k.spread;
        const int apex=half*4/9;
        const int end=k.tip+(dir>0 && frame>=4?1:0);
        const int arc=k.wrist+(dir<0?1:0);
        // Three scalloped webs. Alpha is specified only for membrane and
        // rim light. The thumb, raised spar and pearl tips are opaque.
        for(int j=1;j<=half;j++) {
            const int x=cx+dir*j;
            const int fore=j<=apex?k.waist+(arc-k.waist)*j/apex:
                arc+(end-arc)*(j-apex)/(half-apex);
            const int spread=j*3;
            const int notch=spread%half;
            const int arcCut=notch*(half-notch)*14/(half*half);
            const int rear=j<=half*2/3?k.palm+2-arcCut:
                k.palm+1+(end-k.palm-1)*(spread-2*half)/half-arcCut;
            const int low=std::max(fore,std::min(30,rear));
            for(int y=fore;y<=low;y++) {
                const int q=(y-fore)*8/std::max(1,low-fore);
                if(y==fore || y==low)dot(x,y,dusk);
                else if(y==fore+1)dot(x,y,snow);
                else if(y==fore+2)dot(x,y,j%4==0?milk:pearl);
                else if(y==fore+3)dot(x,y,blue);
                else if(y==low-1)dot(x,y,pink);
                else dot(x,y,q>5?lip:q<3?wine:pink,q>5?201:177);
            }
        }
        const int joint=cx+apex*dir;
        line(cx+dir,k.waist,joint,arc,milk);
        // The outer spar follows the same rounded edge as the web.
        for(int j=apex;j<=half;j++) {
            const int v=arc+(end-arc)*(j-apex)/(half-apex);
            dot(cx+dir*j,v,j%5==0?pearl:milk);
        }
        line(joint,arc-1,cx+(apex+1)*dir,arc-3,snow);
        dot(joint,arc-1,amber);
        for(int i=1;i<=2;i++) {
            const int x=cx+dir*(half*i/3);
            line(joint,arc+2,x,k.palm+1,i==1?blue:lip);
            line(joint+dir,arc+2,x+dir,k.palm,blush);
            dot(x,k.palm+2,snow);
        }
        dot(cx+half*dir,end,snow);
        dot(cx+(half-1)*dir,end+1,blush);
    }
    void paws() const noexcept {
        const int v=frame<=3?0:frame==4?2:5;
        for(int s:{-1,1}) {
            const int x=s<0?21:26;
            line(x,v+1,x-s,8,dusk);
            line(x+s,v+1,x,8,fur);
            row(x-1,v,3,amber);
            dot(x+s,v+1,milk);
            dot(x-s,v+1,lip);
        }
    }
    void fold(int dir) const noexcept {
        const int x=dir<0?23:24;
        // A short ivory ridge curls around the far side of the coat.
        for(int y=4;y<=21;y++) {
            const int n=y-4;
            const int rim=3+n*(19-n)*(k.spread-3)/90;
            const int toe=std::max(1,rim-5);
            for(int j=toe;j<=rim;j++) {
                const int d=rim-j;
                if(d==0)dot(x+dir*j,y,dusk);
                else if(d==1)dot(x+dir*j,y,milk);
                else if(d==2)dot(x+dir*j,y,pearl);
                else dot(x+dir*j,y,d==3?lip:pink,192);
            }
        }
        line(x+dir*3,4,x+dir*6,6,snow);
    }
    void face() const noexcept {
        const int x=k.faceX,y=k.faceY;
        const int d=frame<5?-1:1;
        const bool call=frame>=10 && frame<=12;
        const bool shut=frame==0 || frame==5;
        // Face-right in the scene, pitched toward the chamber seam.
        // Local vertical sign also turns the ears when hanging.
        for(int s:{-1,1}) {
            if(frame==5) {
                // The ears flatten for one drawing as the head rolls.
                for(int i=0;i<=7;i++) {
                    const int a=x+s*(4+i);
                    const int v=y-1-i/3;
                    const int n=3-i/2;
                    line(a,v-n,a,v+n,dusk);
                    if(n>0)line(a,v-n+1,a,v+n-1,pearl);
                    if(n>1)line(a,v-n+2,a,v+n-2,pink);
                }
                continue;
            }
            const int earX=x+s*5;
            for(int j=0;j<9;j++) {
                const int u=earX+s*(8-j)/3;
                const int v=y+d*(j-11);
                const int w=std::min(3,(j+1)/2);
                row(u-w,v,2*w+1,dusk);
                if(w>0)row(u-w+1,v,2*w-1,milk);
                if(w>1)row(u-w+2,v,2*w-3,j<6?pink:wine);
                if(w>=2)dot(u-s,v,lip);
            }
            dot(earX+s*2,y-10*d,blush);
        }
        // The white bib breaks up the coat without screening a wall.
        for(int j=-6;j<=6;j++) {
            const int v=y+d*(7-std::abs(j)/2);
            dot(x+j-1,v+d,dusk);
            dot(x+j-1,v,pearl);
            dot(x+j-1,v-d,milk);
        }
        for(int j=-6;j<=6;j++) {
            const int radius=7-(j*j+3)/7;
            const int v=y+d*j;
            row(x-radius,v,radius*2+1,dusk);
            row(x-radius+1,v,radius*2-1,j>2?plum:j< -2?wine:mane);
            if(j<=-3)row(x+1-radius,v,radius-1,fur);
        }
        row(x-2,y-5*d,4,pearl);
        row(x-1,y-4*d,3,milk);
        dot(x+1,y-3*d,moon);
        for(int s:{-1,1}) {
            const int u=x+1+s*3;
            row(u-2,y-d,4,dusk);
            row(u-2,y,4,dusk);
            row(u-2,y+d,4,dusk);
            dot(u-s,y-2*d,pink);
            if(shut)row(u-1,y,2,lake);
            else {
                row(u-1,y-d,2,moon);
                row(u-1,y,2,frost);
                row(u-1,y+d,2,lake);
                dot(u,y-d,snow);
                dot(u-1,y+d,moon);
            }
            dot(x+s*5,y+d*2,lip);
        }
        row(x,y+d,3,blush); dot(x+1,y+d*2,pink);
        dot(x,y+d*3,milk); dot(x+2,y+d*3,milk);
        if(call) {
            row(x,y+d*3,3,dusk);
            row(x,y+d*4,3,moon);
            dot(x+1,y+d*3,0xdcffff);
            dot(x+1,y+d*5,frost);
            dot(x+1,y+d*6,snow);
            if(frame==11) {
                row(x,y+7,3,moon);
                dot(x+1,y+8,0xdcffff);
            }
        }
        dot(x-1,y+d*7,amber);
        dot(x-1,y+d*6,snow);
    }
    void paint() const noexcept {
        if(frame<=5)paws();
        if(frame<4) {
            velvet(23,12,7,10);
            fold(-1); fold(1);
        } else {
            wing(-1); wing(1);
            if(frame>=6) {
                // A tiny forked tail and folded feet trail the near wing.
                line(21,k.waist,15,k.waist+5,dusk);
                line(22,k.waist,15,k.waist+4,pearl);
                dot(16,k.waist+6,pink);
                row(20,k.waist+5,3,amber);
                row(23,k.waist+6,2,amber);
            }
            velvet(23,k.waist,7,6);
            row(18,k.waist-2,4,fur);
            dot(17,k.waist,pearl);
        }
        face();
    }
};
} // namespace detail

template<unsigned Width,unsigned Height>
inline void upload(uint8_t* destination) noexcept {
    static_assert(Width>=1792 && Height>=512);
    for(unsigned i=0;i<16;i++)detail::Bat<Width>{destination,i,detail::beats[i]}.paint();
}
} // namespace eidolith::lumen::echohover
