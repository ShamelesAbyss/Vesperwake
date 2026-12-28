// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <cmath>
#include <initializer_list>

namespace eidolith::lumen::chandelier {
inline constexpr unsigned kBudget=224; // Root 41, bells 129, spores 12, guide 3, moth 31.

// Accept only the six CHN1 ray directions. Only Rust knows which
// faces are visible and whether the current pick can work them.
constexpr bool accepts(int stage,int variant,int mineral,int dx,int dy) noexcept {
    if(variant<0 || variant>2 || stage<0 || stage>2)return false;
    if(stage!=2)return mineral==0 && dx==0 && dy==0;
    if(mineral<1 || mineral>3 || dx< -4 || dx>4 || dy< -1 || dy>6)return false;
    if(dx==0)return dy==-1 || dy>=3;
    return dy==2 || (dy==1 && (dx< -1 || dx>1));
}

// Grid in twentieths of a tile. Only the middle column below the first
// two rows is clear. CHN1 chooses the site, lamp, mineral and phase.
template<class Q>
unsigned draw(Q* dst,unsigned room,float width,float height,float x,float y,float tile,
              int stage,int variant,int mineral,int dx,int dy,unsigned tick,bool still) noexcept {
    if(!dst || room<kBudget || !accepts(stage,variant,mineral,dx,dy) ||
       !(width>0 && width<=65536 && height>0 && height<=65536 && tile>=1 && tile<=2048 &&
         x> -tile*1.5f && x<width+1.5f*tile && y<height && y+3*tile>0))return 0;
    const bool lit=stage!=0;
    const int t=still?0:int(tick%240);
    const float pitch=tile/20.f;
    unsigned n=0;
    auto rect=[&](int l,int top,int w,int h,unsigned c,int a=255,unsigned low=0) {
        if(n>=kBudget || a<=0)return;
        if(!low)low=c;
        const auto ch=[](unsigned k,int s) { return ((k>>s)&255)/255.f; };
        dst[n++]={x+l*pitch,y+top*pitch,x+(l+w)*pitch,y+(top+h)*pitch,
            0,0,0,0,ch(c,16),ch(c,8),ch(c,0),a/255.f,
            ch(low,16),ch(low,8),ch(low,0),a/255.f,0u};
    };
    constexpr unsigned ink=0x15132f,stem=0x44365c,white=0xfffcd6;
    const unsigned vein=lit?0x40bbe3:0x7960a8,root=lit?0x4b5e98:0x433467;
    const unsigned glow=lit?0x28ffda:0x9885fb,edge=lit?0xd8ffff:0xb5a4ec;
    const unsigned honey=lit?0xffcf70:0xe495c3,flame=lit?0xfffcc0:0xffc0cb;
    const unsigned shade=lit?0x125487:0x493571,cap=lit?0x139ebb:0x765598;
    const int pulse=std::abs(30-t%60);
    const int center=variant==0?24:variant==1?27:22;

    // The root holds fast at the middle of the stone. The two upper
    // runners fork into thinner filaments with a bud at the outer end.
    rect(-5,0,10,3,ink);
    rect(-3,0,6,center-6,stem,255,shade);
    rect(-2,0,2,center-6,vein,255,root);
    for(int side:{-1,1}) {
        auto arm=[&](int u,int v,int w,int h,unsigned c) {
            rect(side>0?u:-u-w,v,w,h,c);
        };
        arm(2,1,5,3,root);
        arm(5,3,5,3,stem);
        arm(8,5,6,2,root);
        arm(13,6,5,3,stem);
        arm(3,1,3,1,vein);
        arm(6,3,3,1,vein);
        arm(9,5,5,1,vein);
        arm(14,6,3,1,vein);
        arm(17,6,5,2,root);
        arm(21,4,3,3,stem);
        arm(23,4,3,1,vein);
        const int tip=variant==1?10+2*side:variant==2?7:9;
        arm(25,4,1,tip-3,root);
        arm(24,tip,3,3,shade);
        arm(25,tip+1,1,3,edge);
        arm(26,tip-1,2,1,root);
        arm(27,tip-3,1,2,vein);
        const int drop=variant==1?12:variant==2?9:10+side;
        arm(8,7,1,drop-6,vein);
        arm(7,drop,3,2,shade);
        arm(8,drop+1,1,2,honey);
    }

    // A scalloped cap, folded gills and three pendant fruiting tips.
    // The sides have unequal growth. The central bell casts a long spill.
    auto bell=[&](int cx,int lip,int r,bool big,int side) {
        const int high=big?9:6;
        const int stemTop=big?3:7;
        const int tail=big?9:6;
        const int crown=lip-high;
        const int shimmer=std::abs(30-(t+30+side*19)%60);
        // Step down the spill and overlap it with amber light from the drop.
        rect(cx-r-4,lip-1,2*r+8,4,glow,lit?8:4);
        rect(cx-r-3,lip-3,2*r+6,8,glow,lit?10:4);
        rect(cx-r-2,lip-5,2*r+4,12,glow,lit?11:5);
        rect(cx-r,lip-6,2*r,tail+9,glow,lit?13:5);
        rect(cx-5,lip+tail-2,10,4,honey,lit?18:8);
        rect(cx-4,lip+tail-4,8,8,honey,(lit?17:6)+shimmer/3);
        rect(cx-1,stemTop,3,crown-stemTop+2,stem);
        rect(cx,stemTop,1,crown-stemTop+2,vein);
        rect(cx-r/2,crown,2*(r/2),high,ink);
        rect(cx-r+2,crown+2,2*r-4,high,ink);
        rect(cx-r,lip-2,2*r,4,ink);
        rect(cx-r+1,lip-3,2*r-2,4,shade);
        rect(cx-r+2,crown+3,2*r-4,high-3,cap,255,shade);
        rect(cx-r+4,crown+1,2*r-8,high-3,vein,255,cap);
        rect(cx-2,crown,4,2,vein);
        rect(cx-r+3,crown+3,2,2,glow);
        rect(cx-r+5,crown+2,2,1,edge);
        rect(cx+1,crown+3,2,2,root);
        rect(cx+1,crown+3,1,1,edge);
        rect(cx+r-3,lip-2,1,1,honey);
        rect(cx-r+3,lip-2,2,1,root);
        rect(cx+2,crown+1,1,1,glow);
        rect(cx-r,lip-1,2*r,1,glow);
        rect(cx-r+1,lip,2*r-2,2,edge,255,vein);
        rect(cx-r+3,lip+2,2*r-6,2,root,255,shade);
        rect(cx-2,lip+2,4,2,glow);
        for(int s:{-1,1}) {
            const int d=cx+s*(r-3);
            const int len=tail-3+(s==side);
            rect(d,lip+1,1,len,vein);
            rect(d-1,lip+len,3,2,cap);
            rect(d,lip+len,1,3,edge);
            rect(cx+s*(r-1),lip-1,1,2,white);
            rect(cx+s*3,lip+1,1,2,ink);
        }
        rect(cx-1,lip+3,2,tail-2,shade);
        rect(cx,lip+3,1,tail-2,honey);
        rect(cx-3,lip+tail-2,6,5,honey,35+shimmer);
        rect(cx-2,lip+tail-1,4,3,honey);
        rect(cx-1,lip+tail-3,2,6,flame,255,honey);
        rect(cx-1,lip+tail-1,1,2,white);
        rect(cx,lip+tail+2,1,2,edge);
    };
    const int west=variant==0?15:variant==1?20:16;
    const int east=variant==0?21:variant==1?15:17;
    bell(-17,west,variant==2?8:7,false,-1);
    bell(17,east,variant==0?8:7,false,1);
    bell(0,center,variant==2?8:variant==1?9:10,true,0);

    // Offsets repeat exactly after the 240-tick native animation cycle.
    // Each droplet fades away inside its own open column.
    for(int i=0;i<9;++i) {
        const int arm=i%3-1;
        const int age=(t+29*i+variant*11)%80;
        const int from=arm?(arm<0?west:east)+7:center+11;
        const int left=17*arm+(i/3-1)*5+((age/20+i)%3-1);
        const int down=from+age*((arm?39:59)-from)/80;
        const int light=std::min({age,80-age,15})*(lit?16:10);
        rect(left,down,1,1,i%2?edge:flame,light);
        if(i%3==1)rect(left,down-2,1,2,glow,light/3);
    }

    // The moth stays near the last glass drop. Its quarter-turn and
    // three sparks read the actual bearing from its thorax to the ore.
    constexpr unsigned ore[]={0xeecbff,0xc8cfff,0xff9554,0x90faff};
    const unsigned accent=ore[mineral];
    const int bob=std::abs(t%80-40)/14-1;
    const int flutter=(t/3+variant*2)%8;
    const int mx=stage==2?(dx>0)-(dx<0):0,my=lit?50+bob:center+18;
    const int vx=stage==2?20*dx-mx:0,vy=stage==2?20*dy+10-my:-1;
    const int axis=std::max(std::abs(vx),std::abs(vy));
    const int turn=std::abs(vx)>std::abs(vy)?(vx>0?1:3):(vy>0?2:0);
    if(stage==2) {
        for(int i=0;i<3;++i) {
            const int d=6+i;
            const int a=255-std::abs(10-(t+30-4*i)%20)*15;
            rect(mx+vx*d/axis,my+vy*d/axis,1,1,accent,a);
        }
    }
    auto moth=[&](int a,int b,int w,int h,unsigned c,int opacity=255) {
        if(turn==1)rect(mx-b-h,my+a,h,w,c,opacity);
        else if(turn==2)rect(mx-a-w,my-b-h,w,h,c,opacity);
        else if(turn==3)rect(mx+b,my-a-w,h,w,c,opacity);
        else rect(mx+a,my+b,w,h,c,opacity);
    };
    const bool folded=!lit || (!still && (flutter==3 || flutter==4));
    const bool half=!still && (flutter==2 || flutter==5);
    moth(-5,-4,10,9,accent,(lit?14:5)+pulse/3);
    for(int s:{-1,1}) {
        auto wing=[&](int u,int v,int w,int h,unsigned c) {
            moth(s==1?u:-u-w,v,w,h,c);
        };
        if(folded) {
            wing(1,-3,2,7,ink);
            wing(1,-3,1,6,vein);
            wing(2,-2,1,4,accent);
            wing(1,3,1,2,edge);
        } else {
            const int span=half?5:7;
            wing(1,-4,span-1,5,ink);
            wing(span-2,-5,3,4,root);
            wing(1,-3,span-1,3,vein);
            wing(2,-4,span-2,2,accent);
            wing(span-2,-5,2,1,white);
            wing(span-1,-3,1,1,ink);
            wing(2,-2,1,1,white);
            wing(1,1,span-2,2,root);
            wing(1,1,span-3,1,glow);
            wing(span-3,2,2,2,accent);
            wing(span-2,4,1,2,edge);
        }
        wing(1,-4,1,2,honey);
        wing(2,-5,1,1,flame);
    }
    moth(-1,-3,2,7,ink);
    moth(-1,-3,2,2,white);
    moth(-1,0,2,2,honey);
    moth(0,3,1,2,accent);
    return n;
}
} // namespace eidolith::lumen::chandelier
