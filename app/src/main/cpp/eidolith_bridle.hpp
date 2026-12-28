// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_velvetdeep.hpp"
#include <algorithm>
#include <cstdint>
#include <cstdlib>

namespace eidolith::lumen::bridle {
// Cels fold on their horizontal centre into two 96x32 windows between
// Arsenal crops. Keep a two-pixel guard even around transparent texels.
constexpr unsigned xs[]={
    912,1012,1112,1212, 814,914,1014, 1260,1360,1460,1560,1660,
    520,620, 970,1070,1170,1270,1370,1470,1570,1670,
    520,620,720, 1137,1237,1337,1437,1537,1637, 970
};
constexpr unsigned top(unsigned i) noexcept {
    return i<4?2:i<12?134:i<22?213:298;
}
constexpr bool clear(unsigned i) noexcept {
    using namespace velvetdeep;
    const auto x=xs[i],y=top(i);
    if(x<arsenal::origin+2 || x+98>arsenal::origin+arsenal::shelf || y<2 || y+34>habitat::top ||
       !(x+98<=x0 || x>=x0+stride*5+w+2 || y+34<=y0 || y>=y0+strip+2) ||
       !(x+98<=lightX || x>=lightX+lightWidth+2 || y+34<=lightY || y>=lightY+strip+2))
        return false;
    for(unsigned j=0;j<i;j++)if(top(j)==y && x+100>xs[j] && xs[j]+100>x)return false;
    for(unsigned row=y-2;row<y+34;++row) {
        const unsigned lo=row*arsenal::shelf+x-arsenal::origin-2;
        unsigned l=0,r=sizeof(arsenal::ink)/sizeof(arsenal::ink[0]);
        while(l<r) {
            const unsigned m=(l+r)/2;
            if((arsenal::ink[m]>>12)<lo)l=m+1;else r=m;
        }
        if(l<sizeof(arsenal::ink)/sizeof(arsenal::ink[0]) &&
           (arsenal::ink[l]>>12)<lo+100)return false;
    }
    return true;
}
// Separate evaluation budgets for Clang's constexpr interpreter.
template<unsigned I> struct Checked:Checked<I-1> { static_assert(clear(I),"Bridle window occupied"); };
template<> struct Checked<0> { static_assert(clear(0),"Bridle window occupied"); };
static_assert(sizeof(Checked<31>)>0);

namespace detail {
// x positions in the saddle frame. Track planted hooves backwards in
// the canter, fold the other pair at fetlock and knee. Height from the
// hoof plane is positive. A single white hoof is the leading forefoot.
struct Hoof { int x,lift; };
struct Key {
    int seat,headX,headY,ear,tail;
    Hoof hind,fore,farHind,farFore;
};
constexpr Key keys[]={
    // Breathe, lift the chin, blink and shake out the tail.
    {21,28,-13, 0, 1, {-20,0},{ 17,0},{-10,0},{ 10,0}},
    {22,29,-14,-1,-1, {-20,0},{ 17,0},{-10,0},{ 10,0}},
    {22,28,-15,-2,-3, {-20,0},{ 17,0},{-10,0},{ 10,0}},
    {21,27,-14, 1, 0, {-20,0},{ 17,0},{-10,0},{ 10,0}},
    // Right lead. Hind contact, diagonal support, fore catch, push and flight.
    {20,29,-12, 0, 1, {-10,2},{  6,6},{-17,0},{ 16,3}},
    {21,30,-13,-1,-2, {-13,0},{ 15,8},{-23,0},{ 22,0}},
    {22,30,-14,-2,-3, {-19,0},{ 25,5},{-28,3},{ 16,0}},
    {23,31,-15,-3,-4, {-25,1},{ 30,3},{-30,6},{ 10,0}},
    {22,32,-14,-1,-2, {-29,4},{ 25,0},{-23,9},{  5,2}},
    {21,32,-12, 0,-1, {-23,8},{ 19,0},{-13,7},{  8,7}},
    {20,31,-11, 1, 1, {-15,8},{ 13,0},{ -7,2},{ 12,8}},
    {19,30,-11, 1, 2, { -8,5},{  7,1},{-11,0},{ 18,5}},
    // Gather both forefeet, extend and brace.
    {22,26,-16,-2, 2, {-27,1},{ 12,9},{-19,3},{  6,7}},
    {23,31,-14,-3,-3, {-23,6},{ 23,8},{-14,9},{ 13,7}},
    {21,33,-11,-1,-4, {-14,9},{ 30,2},{ -6,5},{ 21,1}},
    {17,31,-10, 1,-3, {-18,0},{ 22,0},{ -8,0},{ 14,0}},
};
constexpr unsigned ink=0x17152f, navy=0x26294a, shade=0x274354, ocean=0x286576,
    hide=0x448589, jade=0x53b6a9, frost=0x93f9dd, ice=0xe4ffef,
    leather=0x512643, red=0x8a4550, poppy=0xd36c57, copper=0xb17251,
    gold=0xffcd77, pale=0xfff4d7, white=0xffffed, plum=0x562f59;

template<unsigned Width> struct Cel {
    uint8_t* page;
    unsigned frame;
    Key k;
    void dot(int x,int y,unsigned c,unsigned a=255) const noexcept {
        x+=42; y+=64-k.seat;
        if(unsigned(x)>=96 || unsigned(y)>=64)return;
        const unsigned i=frame+(y>=32?16:0);
        auto p=page+4*((top(i)+unsigned(y)%32)*Width+xs[i]+unsigned(x));
        p[0]=uint8_t(c>>16); p[1]=uint8_t(c>>8); p[2]=uint8_t(c); p[3]=uint8_t(a);
    }
    void span(int x,int y,int n,unsigned c) const noexcept {
        for(int i=0;i<n;i++)dot(x+i,y,c);
    }
    void oval(int x,int y,int rx,int ry,unsigned c) const noexcept {
        for(int j=-ry;j<=ry;j++)for(int i=-rx;i<=rx;i++)
            if(i*i*ry*ry+j*j*rx*rx<=rx*rx*ry*ry)dot(x+i,y+j,c);
    }
    // Symmetric endpoints keep the small knees and bit from drifting.
    void line(int x,int y,int a,int b,unsigned c,int radius=0) const noexcept {
        const int n=std::max({1,std::abs(a-x),std::abs(b-y)});
        for(int i=0;i<=n;i++) {
            const int u=x+(a-x)*i/n,v=y+(b-y)*i/n;
            if(radius==0)dot(u,v,c);else oval(u,v,radius,radius,c);
        }
    }
    void ring(int x,int y,unsigned c) const noexcept {
        oval(x,y,3,3,ink); oval(x,y,2,2,c); dot(x,y,leather);
        dot(x-1,y-1,white); dot(x+1,y+1,copper);
    }
    void shine(int x,int y,int r,unsigned hue) const noexcept {
        for(int i=-r;i<=r;i++)for(int j=-r;j<=r;j++) {
            const int a=r*r-i*i-j*j;
            if(a>0)dot(x+i,y+j,hue,unsigned(92*a*a/(r*r*r*r)));
        }
    }
    void leg(Hoof foot,bool fore,bool near) const noexcept {
        // Hind legs draw through stifle and backward hock. Forelegs
        // first fold forward at the carpus, then tuck their hooves in.
        const int hip=(fore?13:-14)+(near?0:fore?-3:2);
        const int sole=k.seat-1-foot.lift;
        const int ankle=foot.x-(fore?1:2);
        const int knee=(hip+ankle)/2+(fore?1+foot.lift/2:-2-foot.lift/3);
        const int bend=(sole+5)/2;
        const int stifle=hip+(ankle-hip)/4+(fore?-1:3);
        const int heel=sole-2;
        const unsigned base=near?ocean:shade,lit=near?jade:hide;
        for(int edge=1;edge>=0;edge--) {
            const unsigned c=edge?ink:base;
            line(hip,4,stifle,8,c,3+edge);
            line(stifle,8,knee,bend,c,2+edge);
            line(knee,bend,ankle,heel,c,1+edge);
        }
        line(stifle+1,6,knee+1,bend,near?hide:shade,1);
        line(knee,bend,ankle,heel,lit);
        line(knee+1,bend,ankle+1,heel,near?frost:jade);
        dot(knee+1,bend,near?frost:hide);
        // Gold fetlock band and a cloven hoof with a pale leading toe.
        span(ankle-1,heel-1,3,near?gold:copper);
        span(ankle-2,heel,5,ink);
        span(foot.x-3,sole-1,6,ink);
        span(foot.x-2,sole,6,ink);
        span(foot.x-2,sole-1,4,near?jade:ocean);
        span(foot.x,sole,2,near?frost:jade);
        if(near && fore)dot(foot.x+2,sole-1,white);
    }
    void tail() const noexcept {
        const int carry=k.tail;
        for(int x=0;x<=20;x++) {
            const int r=1+std::min(x/2,(20-x)/3);
            const int y=2+carry*x/10-x*(21-x)/29;
            for(int j=-r;j<=r;j++)
                dot(-19-x,y+j,std::abs(j)==r?ink:j>1?frost:j==1?jade:j<0?ocean:hide);
            if(x>4 && x<16)dot(-19-x,y-r+1,ice);
            if(x>10 && x<19)dot(-19-x,y+r+1,x%3==0?frost:ocean);
        }
        const int end=2+carry*2;
        line(-37,end-1,-40,end+1,frost);
        dot(-40,end+2,gold);
    }
    void coat() const noexcept {
        // Dark belly, a hooked haunch, and shorter dapples along the spine.
        oval(-15,4,8,8,ink);
        oval(13,4,9,8,ink);
        oval(0,5,21,7,ink);
        for(int x=-21;x<=20;x++) {
            const int shoulder=std::min(std::abs(x+15),std::abs(x-13));
            const int start= -2+shoulder/5+(shoulder>4 && std::abs(x)>14?(shoulder-4):0);
            const int end=10-(shoulder>3?(shoulder-3)/3:0);
            for(int y=start;y<=end;y++) {
                const int t=y-start;
                unsigned c=t==0?jade:t<4?hide:t<7?ocean:shade;
                if(y>=end-1)c=navy;
                if(x< -18 || x>17)c=t<4?ocean:shade;
                dot(x,y,c);
            }
        }
        line(-19,0,-16,-2,jade,1); line(-16,-2,-11,-1,jade,1);
        span(-17,-3,3,frost); span(-20,-1,3,frost);
        span(-21,1,2,jade); span(-21,2,1,jade);
        for(int j=0;j<6;j++) {
            const int x=-18+j%3*3+j/3;
            const int y=1+j/3*3-j%2;
            span(x,y,2,j%3==0?gold:frost);
            dot(x,y+1,hide);
        }
        line(-20,5,-17,8,ocean);
        line(-18,7,-16,8,hide);
        line(-14,9,-12,8,jade);
        line(10,8,14,10,jade);
        line(14,10,18,8,jade);
        span(15,8,2,frost);
    }
    void neck() const noexcept {
        const int x=k.headX,y=k.headY;
        // The mane follows the throat as the forequarters rise.
        for(int edge=1;edge>=0;--edge) {
            line(14,3,19,-3,edge?ink:hide,6+edge);
            line(19,-3,x-1,y+1,edge?ink:ocean,5+edge);
        }
        line(15,-1,x-2,y,hide,3);
        line(13,-1,x-4,y,jade,1);
        line(15,1,x-4,y+2,ocean,1);
        for(int n=0;n<5;n++) {
            const int u=15+(x-18)*n/5;
            const int v=-5+(y+2)*n/5;
            line(u,v,u-4,v+1,ink,1);
            line(u,v,u-4,v+1,n%2==0?jade:frost);
            dot(u-3,v+2,shade);
        }
        line(20,5,x+3,y+3,shade,1);
        for(int n=0;n<5;n++) {
            const int u=20+(x-19)*n/5;
            const int v=3+(y+2)*n/5;
            line(u,v,u+3,v+1,ink,1);
            line(u,v,u+3,v+1,n%2==0?ice:frost);
        }
        // Broad hunting collar with rivets, tassels and teardrop clasp.
        line(12,-4,19,6,ink,2);
        line(12,-4,19,6,red,1);
        line(13,-5,20,5,gold);
        dot(13,-2,pale); dot(16,2,pale);
        ring(19,5,gold);
        line(20,7,22,10,poppy); dot(22,11,gold);
        dot(19,6,ice);
    }
    void saddle() const noexcept {
        for(int x=-11;x<=9;x++) {
            const int d=std::abs(x+1);
            const int y=d<6?0:-1-(d-6)/2;
            const int edge=11-d/3;
            for(int j=y;j<=edge;j++) {
                unsigned c=red;
                if(j==y || j==edge || d==10)c=ink;
                else if(j==y+1)c=gold;
                else if(j==edge-1 || d==9)c=copper;
                else if(j==edge-2)c=gold;
                else if(j<4)c=leather;
                else if((j+2*x+24)%4==0)c=poppy;
                dot(x,j,c);
            }
        }
        // Rear roll, clasped saddlebag, leather stirrup and brass tread.
        line(-12,-1,-7,-1,ink,2);
        span(-13,-2,7,poppy); span(-13,-1,7,leather);
        for(int i:{-12,-8})line(i,-2,i,0,gold);
        for(int j=0;j<7;j++) {
            const int x=-13+(j==6?1:0);
            span(x,j+3,j==6?6:8,ink);
            if(j>0 && j<6)span(x+1,j+3,6,j<=2?red:leather);
        }
        span(-12,4,6,copper);
        span(-10,5,2,gold); dot(-10,6,pale);
        line(3,1,4,9,ink,1); line(3,2,4,9,copper);
        for(int i:{-1,1})line(4+i,7,4+i*3,11,gold);
        span(1,11,7,ink); span(2,10,5,gold); dot(4,10,pale);
    }
    void antlers() const noexcept {
        const int x=k.headX,y=k.headY;
        auto beam=[&](int u,int v,int a,int b,bool near) {
            line(x+u,y+v,x+a,y+b,ink,1);
            line(x+u,y+v,x+a,y+b,near?gold:jade);
            dot(x+a,y+b,near?pale:frost);
        };
        // A distant green rack. The closer gold rack sweeps back
        // without cutting into the rider's face or glove.
        beam(2,-2,7,-8,false);
        beam(7,-8,9,-14,false);
        beam(9,-14,8,-18,false);
        beam(8,-11,13,-14,false);
        beam(13,-14,14,-17,false);
        beam(6,-7,12,-8,false);
        beam(12,-8,15,-11,false);
        beam(-1,-3,-4,-8,true);
        beam(-4,-8,-10,-12,true);
        beam(-10,-12,-13,-17,true);
        beam(-9,-11,-10,-17,true);
        beam(-10,-17,-9,-20,true);
        beam(-5,-9,-5,-16,true);
        beam(-5,-16,-7,-18,true);
        beam(-5,-15,-2,-19,true);
        beam(-3,-7,0,-11,true);
        dot(x-13,y-18,ice); dot(x+14,y-18,pale);
        span(x-7,y-9,3,copper);
        // Golden signet between the tines.
        for(int j=-4;j<=4;++j) {
            const int r=(5-std::abs(j))/2;
            span(x+3-r,y-16+j,2*r+1,gold);
            if(r>0)span(x+4-r,y-16+j,r*2-1,j<0?white:frost);
        }
        dot(x+3,y-22,white); dot(x,y-16,ice); dot(x+6,y-16,ice);
    }
    void face() const noexcept {
        const int x=k.headX,y=k.headY;
        // Far ear and forehead, a long, tapered nose and a white chin.
        line(x+2,y-2,x+5,y-6,ink,1);
        line(x+2,y-2,x+5,y-6,hide);
        oval(x+1,y,8,6,ink);
        line(x+4,y,x+10,y+4,ink,4);
        oval(x+1,y,7,5,hide);
        line(x+4,y,x+10,y+4,jade,3);
        line(x-2,y+3,x+4,y+4,ocean,1);
        line(x+5,y+5,x+10,y+7,frost);
        line(x+10,y+7,x+13,y+6,pale);
        line(x+7,y+5,x+11,y+6,shade);
        oval(x+12,y+4,3,2,ink);
        span(x+12,y+3,2,shade);
        dot(x+13,y+3,frost);
        // A flicking near ear. Inside it a warm rose wash.
        const int earX=x-10+std::max(0,-k.ear);
        const int earY=y-5+k.ear;
        line(x-3,y-2,earX,earY,ink,2);
        line(x-3,y-2,earX,earY,jade,1);
        line(x-3,y-1,earX,earY,red);
        dot(earX-1,earY-1,frost);
        // Bridle, noseband and luminous almond eye.
        line(x-3,y-4,x+2,y+5,leather,1);
        line(x-3,y-4,x+2,y+5,poppy);
        line(x+9,y+1,x+6,y+6,leather,1);
        line(x+9,y+1,x+6,y+6,gold);
        line(x-1,y-4,x+6,y-3,gold,1);
        line(x-1,y-5,x+5,y-4,pale);
        ring(x-1,y-3,gold); dot(x-1,y-3,frost);
        line(x+1,y-1,x+6,y,ink,1);
        if(frame!=2) {
            span(x+2,y-1,3,white); span(x+3,y,2,frost);
            dot(x+4,y-1,gold); dot(x+5,y+1,ice);
        } else span(x+3,y-1,3,jade);
        span(x+2,y+2,2,pale); dot(x+5,y+3,gold);
        dot(x+4,y-3,ice);
    }
    void reins() const noexcept {
        const int x=k.headX+5,y=k.headY+5;
        // The near and far reins join at exactly (+9,-7), where the
        // visible glove closes. Only the loose length changes in flight.
        for(int edge=1;edge>=0;--edge)for(int i=0;i<2;++i) {
            int a=9,b=-7;
            for(int j=1;j<=24;j++) {
                const int u=9+(x-9)*j/24;
                const int v=-7+(y+7)*j/24+j*(24-j)/(i==0?21:45);
                if(edge)line(a,b,u,v,ink,1);
                else line(a,b,u,v,i==0?copper:gold);
                a=u; b=v;
            }
        }
        ring(x,y,gold);
        span(8,-7,3,pale);
    }
    void paint() const noexcept {
        shine(k.headX+3,k.headY-16,8,gold);
        shine(k.headX-8,k.headY-16,6,frost);
        leg(k.farHind,false,false); leg(k.farFore,true,false);
        tail();
        leg(k.hind,false,true); leg(k.fore,true,true);
        coat(); neck(); saddle();
        antlers(); face(); reins();
    }
};
} // namespace detail

// One-time write during the existing combined Foundry scene upload.
template<unsigned Width,unsigned Height>
inline void upload(uint8_t* destination) noexcept {
    static_assert(Width>=1792 && Height>=512);
    for(unsigned i=0;i<16;i++)
        detail::Cel<Width>{destination,i,detail::keys[i]}.paint();
}
} // namespace eidolith::lumen::bridle
