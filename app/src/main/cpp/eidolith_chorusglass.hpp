// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "eidolith_echohover.hpp"

namespace eidolith::lumen::chorusglass {
// Left, top, width and height. Kotlin reads the same windows from the
// existing scene header, above the habitat row and clear of prior cuts.
struct Cut { int l,t,w,h; };
constexpr Cut cuts[]={
    {1518,332,64,64}, {1718,60,64,36},
    {514,2,24,64}, {570,2,24,64}, {655,2,24,64}, {743,53,24,64},
    {1624,2,24,48}, {1702,2,24,48},
    {826,2,24,24}, {854,2,24,24}, {882,2,24,24}, {1310,2,24,24}
};
constexpr unsigned count=sizeof(cuts)/sizeof(cuts[0]);
constexpr bool vacant(unsigned i) noexcept {
    const auto a=cuts[i];
    auto apart=[=](int x,int y,int w,int h) constexpr {
        return a.l+a.w+2<=x || a.t+a.h+2<=y || a.l>=x+w+2 || a.t>=y+h+2;
    };
    if(a.l<int(arsenal::origin)+2 || a.l+a.w+2>int(arsenal::origin+arsenal::shelf) ||
       a.t<2 || a.t+a.h+2>int(habitat::top) ||
       !apart(velvetdeep::x0,velvetdeep::y0,5*velvetdeep::stride+velvetdeep::w,velvetdeep::strip) ||
       !apart(velvetdeep::lightX,velvetdeep::lightY,velvetdeep::lightWidth,velvetdeep::strip))return false;
    for(unsigned k=0;k<i;k++)if(!apart(cuts[k].l,cuts[k].t,cuts[k].w,cuts[k].h))return false;
    for(unsigned k=0;k<32;k++)if(!apart(bridle::xs[k],bridle::top(k),96,32))return false;
    for(unsigned k=0;k<16;k++)if(!apart(echohover::left(k),echohover::top(k),48,32))return false;
    constexpr unsigned n=sizeof(arsenal::ink)/sizeof(arsenal::ink[0]);
    for(int row=a.t-2;row<a.t+a.h+2;row++) {
        const unsigned address=row*arsenal::shelf+a.l-arsenal::origin-2;
        unsigned l=0,r=n;
        while(l<r) {
            const unsigned m=(l+r)/2;
            if((arsenal::ink[m]>>12)<address)l=m+1;else r=m;
        }
        if(l<n && (arsenal::ink[l]>>12)<address+a.w+4)return false;
    }
    return true;
}
template<unsigned I> struct Check:Check<I-1> { static_assert(vacant(I),"Chorusglass overlaps earlier art"); };
template<> struct Check<0> { static_assert(vacant(0),"Chorusglass rose occupied"); };
static_assert(sizeof(Check<count-1>)>0);

namespace detail {
using velvetdeep::detail::grain;
using velvetdeep::detail::mix;
constexpr unsigned soot=0x100f28, dusk=0x231940, plum=0x512c6d, mauve=0x955baa, orchid=0xdc8dfa,
    lilac=0xf5bcff, glass=0xe6fff6, pearl=0x90ffef, aqua=0x43d8d7, jade=0x198ca4,
    sea=0x235574, indigo=0x383b70, brass=0xc98366, honey=0xffcf81, sun=0xfff9ca;

template<unsigned Width> struct Pane {
    uint8_t* data;
    Cut a;
    void dot(int x,int y,unsigned rgb,unsigned alpha=255) const noexcept {
        if(x<0 || y<0 || x>=a.w || y>=a.h)return;
        auto* p=data+4*((a.t+y)*Width+a.l+x);
        p[0]=uint8_t(rgb>>16);p[1]=uint8_t(rgb>>8);p[2]=uint8_t(rgb);p[3]=uint8_t(alpha);
    }
    void bar(int x,int y,int w,unsigned c) const noexcept {
        for(int i=0;i<w;i++)dot(x+i,y,c);
    }
    void stud(int x,int y,unsigned c) const noexcept {
        for(int j=-2;j<=2;j++)for(int i=-2;i<=2;i++) {
            const int d=std::abs(i)+std::abs(j);
            if(d<=2)dot(x+i,y+j,d==2?soot:d==1?c:sun);
        }
    }

    // Twelve stained leaves with leaded mullions. A fracture runs across
    // the rim at four o'clock and opens the lower-right panes to the cave.
    void rose() const noexcept {
        constexpr int rays[][2]={{256,0},{222,128},{128,222},{0,256},{-128,222},{-222,128},
            {-256,0},{-222,-128},{-128,-222},{0,-256},{128,-222},{222,-128}};
        for(int y=0;y<64;y++)for(int x=0;x<64;x++) {
            const int dx=2*x-63,dy=2*y-63;
            const int r=dx*dx+dy*dy;
            if(r>3930)continue;
            int along=-40000,cross=0,key=0;
            for(int i=0;i<12;i++) {
                const int u=dx*rays[i][0]+dy*rays[i][1];
                if(u>along){along=u;key=i;cross=dx*rays[i][1]-dy*rays[i][0];}
            }
            const int v=(std::abs(cross)+128)/256;
            const int u=(along+128)/256;
            const int chip=int(grain(x/3,y/3)%7);
            if(dx>4 && dy>1 && r>810 && dy<dx*2+chip && dy>dx/2-chip &&
               (r>2450 || v<chip+5))continue;
            const bool cold=(key%3)==0 || (key%3==1 && cross<0);
            unsigned color=soot;
            if(r>3610)color=r>3810?soot:dy<0?mauve:plum;
            else if(r>3180)color=v<=1?sun:v<=4?brass:indigo;
            else if(r>2860)color=r>3030?soot:dy<0?honey:brass;
            else if(r>2550)color=v<=2?brass:soot;
            else if(r>222) {
                const int offset=u-34;
                const int d=offset*offset+v*v*7;
                if(d<270) {
                    const unsigned light=cold?pearl:lilac;
                    const unsigned dark=cold?sea:plum;
                    color=mix(dark,light,48+chip*9+(cross>0?83:15)+(offset>0?32:0));
                    if(v<=1)color=offset<5?sun:honey;
                    else if(d>170 && cross>0)color=cold?glass:lilac;
                } else if(d<394)color=d<340?soot:cross<0?brass:indigo;
                else if(v*4<=u-5)color=mix(dusk,cold?jade:mauve,95+chip*14);
            } else {
                const int k=std::abs(dx)+std::abs(dy);
                color=r>170?honey:k>13?soot:k>=10?brass:k<=4?glass:dx>0?aqua:pearl;
            }
            dot(x,y,color);
        }
        for(int i=0;i<12;i++)if(i!=1 && i!=2)
            stud(32+rays[i][0]*28/256,32+rays[i][1]*28/256,i%2?aqua:orchid);
        stud(44,43,pearl);
        dot(49,48,honey);
        dot(45,53,orchid);
    }
    // A half-arch with three descending ribs, dressed keystones and
    // tiny pendants. Its opposite half uses the same cut in reflection.
    void vault() const noexcept {
        for(int y=0;y<36;y++)for(int x=0;x<64;x++) {
            const int l=63-x;
            const int t=2+(l*15+l*l/2)/100;
            const int d=y-t;
            if(d< -2 || d>14)continue;
            unsigned c=dusk;
            if(d==-1 || d==12)c=mauve;
            else if(d==1 || d==9)c=brass;
            else if(d==2 || d==11)c=honey;
            else if(d>=3 && d<=7)c=l%9==0?soot:d<=4?indigo:plum;
            else if(d==13)c=sea;
            if(l>=30 && l<35 && d<5 && (x+y)%4)c=soot;
            dot(x,y,c);
        }
        for(int i=0;i<5;i++) {
            const int l=5+11*i,x=63-l,y=7+(l*15+l*l/2)/100;
            stud(x,y,i%2?aqua:orchid);
            const int end=std::min(33,y+10+3*(i%3));
            for(int j=y+9;j<end;j++)dot(x,j,j%3?brass:honey);
            if(end>y+9)stud(x,end,pearl);
        }
    }
    void shard(int at,int root,int height,int radius,int lean,bool cold,bool up=false) const noexcept {
        const unsigned dark=cold?sea:plum, mid=cold?jade:mauve;
        const unsigned gleam=cold?aqua:orchid, tip=cold?pearl:lilac;
        for(int j=0;j<height;j++) {
            const int x=at+j*lean/height,y=root+(up?-j:j);
            const int r=std::min(radius,(height-1-j)*(radius+1)*4/height);
            const int seam=(j-height/2)*radius/height;
            for(int i=-r;i<=r;i++) {
                unsigned c=i<seam?gleam:dark;
                if(i==seam)c=tip;
                else if(i==-r)c=mid;
                else if(i==r)c=dusk;
                else if(i==r-1)c=mid;
                if(j>height*3/4+i)c=i<0?tip:gleam;
                if(j>height*7/8 && i==0)c=glass;
                if(j<height/2)c=mix(dusk,c,32+j*430/height);
                if(j+i==height/2 || j+i==height/2+2)c=mix(c,glass,82);
                dot(x+i,y,c);
            }
        }
    }
    void cluster(bool cold,bool shortCut) const noexcept {
        const int h=a.h;
        shard(4,0,h*2/3,3,-3,!cold);
        shard(19,0,h*4/5,4,3,cold);
        shard(cold?11:14,0,h,6,cold?4:-6,cold);
        shard(17,0,h*3/5,3,0,!cold);
        shard(7,0,h/2,3,2,cold);
        shard(1,0,h/3,2,0,!cold);
        if(shortCut)return;
        for(int i=0;i<12;i++)dot(3,42+i,i%3?brass:sun);
        stud(3,55,cold?honey:lilac);
    }
    void pillar() const noexcept {
        for(int y=0;y<64;y++) {
            const int w=std::min(11,6+std::max(0,7-std::min(y,63-y)));
            bar(12-w,y,2*w,soot);
            for(int i=1-w;i<w-1;i++) {
                const int x=12+i;
                const bool bevel=i==-4 || i==3;
                const unsigned c=bevel?mauve:i==0?jade:i==-1?aqua:i<0?indigo:dusk;
                dot(x,y,y<9 || y>56?(y%5==1?brass:y%5==2?honey:plum):c);
            }
            if(y==14 || y==46)bar(5,y,14,brass);
        }
        for(int j:{9,16,46,55})stud(12,j,j%2?orchid:pearl);
        shard(5,63,23,3,-3,true,true);
        shard(17,63,28,3,5,false,true);
        shard(9,63,14,2,1,false,true);
    }
    void lancet() const noexcept {
        for(int x=0;x<24;x++) {
            const int u=std::abs(x*2-23);
            const int t=u/3+u*u/34;
            for(int y=t;y<64;y++) {
                const int d=std::min(y-t,11-u/2);
                unsigned c=d<1?soot:d<2?mauve:d<3?indigo:d<5?soot:
                    u<=1?indigo:mix(sea,dusk,(y-5)*6);
                if(d>=5 && y<20)c=mix(c,jade,98);
                if(d>=5 && (y==19 || y==44 || y==58))c=indigo;
                if(y>46 && d>=3)c=mix(c,soot,(y-46)*12);
                dot(x,y,c);
            }
        }
        for(int i=0;i<3;i++)stud(12,7+6*i,i==1?honey:orchid);
    }
    void mark(int i) const noexcept {
        if(i==8) {
            shard(5,23,13,3,-3,false,true);
            shard(10,23,24,4,4,true,true);
            shard(18,23,19,3,4,false,true);
            shard(15,23,9,3,-3,false,true);
        } else if(i==9) {
            // A hanging bracket points towards an unoccupied lamp seat.
            for(int y=0;y<10;y++)dot(12,y,y%3==1?sun:brass);
            for(int x=-10;x<=10;x++) {
                const int y=20-std::abs(x);
                dot(12+x,y-1,soot);
                dot(12+x,y,honey);
                dot(12+x,y+1,brass);
                if(std::abs(x)>6)dot(12+x,y+3,pearl);
            }
            stud(12,12,aqua);
        } else if(i==10) {
            for(int y=0;y<24;y++)for(int x=0;x<24;x++) {
                const int dx=std::abs(x-12),dy=std::abs(y-12);
                if(dx+dy<=3 || (dy==0 && dx<9) || dx==0)
                    dot(x,y,dx+dy<3?glass:pearl,dx+dy<4?255:255-(dx+dy)*18);
            }
        } else {
            for(int y=0;y<24;y++)for(int x=0;x<24;x++) {
                const int dx=2*x-23,dy=2*y-23;
                const int w=std::max(0,540-dx*dx-dy*dy);
                if(w)dot(x,y,0xffffff,w*w*255/(540*540));
            }
        }
    }
};
} // namespace detail

template<unsigned Width,unsigned Height>
inline void upload(uint8_t* destination) noexcept {
    static_assert(Width>=1792 && Height>=512);
    for(unsigned i=0;i<count;i++) {
        const detail::Pane<Width> p{destination,cuts[i]};
        switch(i) {
        case 0:p.rose();break;
        case 1:p.vault();break;
        case 2:case 3:case 6:case 7:p.cluster(i%2==0,i>=6);break;
        case 4:p.pillar();break;
        case 5:p.lancet();break;
        default:p.mark(int(i));break;
        }
    }
}
} // namespace eidolith::lumen::chorusglass
