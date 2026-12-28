// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <cmath>
#include <initializer_list>

namespace eidolith::lumen::chandelier {
inline constexpr unsigned kBudget=224; // All three guide sparks and the widest fin pose must fit.

// Accept only the six CHN1 ray directions. Only Rust knows which
// faces are visible and whether the current pick can work them.
constexpr bool accepts(int stage,int variant,int mineral,int dx,int dy) noexcept {
    if(variant<0 || variant>3 || stage<0 || stage>2)return false;
    if(stage!=2)return mineral==0 && dx==0 && dy==0;
    if(mineral<1 || mineral>3 || dx< -4 || dx>4 || dy< -1 || dy>6)return false;
    if(dx==0)return dy==-1 || dy>=3;
    return dy==2 || (dy==1 && (dx< -1 || dx>1));
}

// Pale staghorns surround a rose of mineral glass. Each arm grows on its
// own side of the entrance. The centre hangs into the clear third row.
template<class Rect>
inline void glassreef(const Rect& rect,bool lit,int t) noexcept {
    constexpr unsigned ink=0x16122c;
    const unsigned bone=lit?0xffead4:0xa3b5d7,pearl=lit?0xfffee7:0xc8ecf5;
    const unsigned rose=lit?0xfa957d:0x817bb1,heel=lit?0xb44c62:0x4c517d;
    const unsigned deep=lit?0x5b234c:0x322853,aqua=lit?0x48fbd7:0x538ccc;
    const unsigned sea=lit?0x13778b:0x273763,gold=lit?0xffbf42:0x7692d9;
    const int pulse=std::abs(60-t%120);
    // Ribbed root and a luminous pool behind the glass.
    // Scalloped edge, a one-cell penumbra at either side of the pendant.
    rect(-19,17,38,9,aqua,lit?7:3);
    rect(-16,12,32,19,aqua,lit?9:4);
    rect(-13,8,26,27,rose,lit?10:4);
    rect(-10,6,20,31,rose,lit?11:5);
    rect(-7,5,14,34,gold,lit?10+pulse/6:5);
    rect(-4,4,8,36,gold,lit?9+pulse/7:5);
    rect(-9,0,18,3,ink);
    rect(-6,0,12,6,deep,255,heel);
    rect(-4,1,8,9,heel,255,bone);
    rect(-2,3,4,8,deep);
    rect(-1,0,2,9,aqua,255,pearl);
    for(int side:{-1,1}) {
        auto branch=[&](int u,int v,int w,int h,unsigned c,unsigned end=0) {
            rect(side>0?u:-u-w,v,w,h,c,255,end);
        };
        const int offset=side>0?0:3;
        // The first tine kinks outward, then returns in a long hollow spur.
        branch(5,1,8,4,deep);
        branch(10,3,6,6,heel);
        branch(13,7,6,7,heel);
        branch(16,11,5,7,heel);
        branch(18,16,4,9+offset,deep);
        branch(6,1,5,2,rose);
        branch(10,3,4,3,bone);
        branch(13,5,3,4,rose);
        branch(15,8,3,5,bone);
        branch(17,12,3,5,rose);
        branch(19,16,2,7+offset,bone,rose);
        branch(20,22+offset,2,5,rose,bone);
        branch(21,26+offset,1,3,pearl);
        branch(12,2,2,2,pearl);
        branch(16,7,1,3,pearl);
        // A separate antler follows the underside of the ceiling.
        branch(15,6,7,3,heel);
        branch(20,4,4,4,rose);
        branch(22,2,6,3,bone);
        branch(26,0,3,3,pearl);
        branch(24,1,2,2,rose);
        branch(10,0,3,1,heel);
        branch(16,6,5,1,bone);
        branch(23,4,3,6,heel);
        branch(23,5,1,4,bone);
        branch(25,8,3,3,rose);
        branch(27,9,2,6,bone,pearl);
        branch(20,14,5,4,heel);
        branch(23,12,2,4,bone);
        branch(20,14,3,1,pearl);
        branch(23,17,3,4,rose);
        branch(25,19,2,5,bone);
        branch(26,23,1,3,pearl);
        branch(24,17,1,2,pearl);
        branch(19,18+offset,1,1,heel);
        branch(19,21+offset,2,1,pearl);
        // A chain of nacre ends in a teardrop of trapped light.
        const int tip=33-offset;
        branch(16,16,2,6,heel,rose);
        branch(15,21,2,3,bone);
        branch(15,24,1,tip-23,gold);
        branch(13,tip-2,5,4,deep);
        branch(14,tip-2,3,6,sea,aqua);
        branch(14,tip-1,1,3,pearl);
        branch(15,tip+4,1,2,pearl);
        branch(8,4,1,7,heel);
        branch(7,9,3,3,rose);
        branch(8,10,1,3,pearl);
    }
    // Stepped diamond. Dark ribs between neighbouring facets are deliberate.
    for(int i=0;i<6;++i) {
        const int r=2+2*i,h=27-4*i;
        rect(-r,9+i*2,2*r,h,ink);
    }
    for(int side:{-1,1}) {
        for(int i=0;i<5;++i) {
            const int dx=side<0?-3-2*i:1+2*i;
            const int y=11+2*i;
            rect(dx,y,2,21-y,i<2?rose:sea,255,i<2?gold:aqua);
            rect(dx,23,2,22-y,i<2?sea:heel,255,i<2?aqua:rose);
            rect(dx,y,2,1,side>0?gold:pearl);
        }
        rect(side<0?-9:6,21,3,2,aqua);
        rect(side<0?-9:8,21,1,1,pearl);
        rect(side<0?-5:4,14,1,3,deep);
        rect(side<0?-5:4,27,1,3,deep);
        rect(side<0?-4:3,28,1,1,pearl);
    }
    rect(-1,10,2,25,deep);
    rect(-1,11,2,6,pearl,255,gold);
    rect(-1,28,2,6,rose,255,pearl);
    rect(-3,17,6,11,ink);
    rect(-5,19,10,7,ink);
    rect(-4,21,8,3,rose);
    rect(-3,20,6,5,gold);
    rect(-2,18,4,9,gold,255,rose);
    rect(-2,20,4,4,deep);
    rect(-1,20,2,4,pearl);
    rect(-1,21,2,2,aqua);
    rect(-6,19,12,6,gold,lit?pulse/2:4);
    rect(-3,16,6,12,gold,lit?pulse/2:4);
    rect(-1,35,2,3,gold);
    rect(0,38,1,3,pearl);
    // Tiny air pockets rising inside the outer spurs and up the bore.
    for(int i=0;i<7;++i) {
        const int age=(t+31*i)%80;
        const int k=i<4?(i<2?-25:25):(i==4?-7:i==5?7:3);
        const int y=(i<4?38:54)-age/5;
        const int x=k+((age/20+i)%3-1);
        const int alpha=std::min({age,80-age,15})*(lit?16:8);
        rect(x,y,1,1,aqua,alpha);
        if(i%2)rect(x+1,y-1,1,1,pearl,alpha);
    }
}

template<class Rect>
inline void fruitingBells(const Rect& rect,bool lit,int t,int variant,int center,bool tuned) noexcept {
    constexpr unsigned ink=0x15132f,stem=0x44365c,white=0xfffcd6;
    const unsigned vein=lit?0x40bbe3:0x7960a8,root=lit?0x4b5e98:0x433467;
    const unsigned glow=lit?0x28ffda:0x9885fb,edge=lit?0xd8ffff:0xb5a4ec;
    const unsigned honey=lit?0xffcf70:0xe495c3,flame=lit?0xfffcc0:0xffc0cb;
    const unsigned shade=lit?0x125487:0x493571,cap=lit?0x139ebb:0x765598;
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
        if(tuned)continue; // spend the small tendrils on the three lost veins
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

    if(tuned)return;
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
}

// Three cut sockets on the opposite wall. The brass lips light in
// sequence. Each pulse follows two dry rows and ends at the iron seam.
// Spend 27 cuts in place of 16 tendrils and 12 falling droplets.
template<class Rect>
inline void overtones(const Rect& rect,int dx,int interval,int t) noexcept {
    const int side=interval>0?1:-1;
    const int face=20*dx,root=face+20*interval;
    for(int i=0;i<3;++i) {
        const int x=root+(i==2?20*side:0),y=i?50:30;
        const int age=(t+240-i*40)%120;
        const int pulse=std::max(0,18-std::min(age,120-age));
        rect(x-8,y-5,16,11,0xff803a,22+5*pulse);
        rect(x-6,y-2,12,6,0x55243c);
        rect(x-4,y+3,8,3,0x923a3c,255,0xffb855);
        rect(x-5,y,10,3,0xff974c,255,0xa13f42);
        rect(x-6,y-2,12,2,0xffce76,255,0xff8a53);
        rect(x-2,y-4-pulse/4,4,3,0xffffcd,143+6*pulse);
        // A lower spark first rises through the mouth. The pulse
        // bends up to meet the ore without crossing the floor.
        const int d=std::min(100,age);
        const int px=x+(face-x)*d/100;
        const int py=y+(30-y)*d/100-6*d*(100-d)/2500;
        rect(px-3,py-3,6,6,0xff985a,49);
        rect(px-1,py-1,2,2,0xfff2a4);
    }
    rect(face-7,23,14,2,0xffad69);
    rect(face-7,25,2,4,0xffefb2);
    rect(face+5,25,2,4,0xffefb2);
}

// Grid in twentieths of a tile. Only the middle column below the first
// two rows is clear. CHN1 chooses the site, lamp, mineral and phase.
template<class Q>
unsigned draw(Q* dst,unsigned room,float width,float height,float x,float y,float tile,
              int stage,int variant,int mineral,int dx,int dy,unsigned tick,bool still,int interval=0) noexcept {
    if(interval && ((interval!=8 && interval!=-8) || stage!=2 || variant==3 ||
       mineral!=3 || dy!=1 || (interval>0)==(dx>0)))return 0;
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
    constexpr unsigned ink=0x15132f,white=0xfffcd6;
    const int pulse=std::abs(30-t%60);
    constexpr int centers[]={24,27,22,32};
    const int center=centers[variant];
    if(variant==3)glassreef(rect,lit,t);
    else fruitingBells(rect,lit,t,variant,center,interval!=0);
    if(interval)overtones(rect,dx,interval,t);

    // Both creatures share their quarter-turn and the same
    // three sparks on the actual bearing to the worked face.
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
    auto turnRect=[&](int a,int b,int w,int h,unsigned c,int opacity=255) {
        if(turn==1)rect(mx-b-h,my+a,h,w,c,opacity);
        else if(turn==2)rect(mx-a-w,my-b-h,w,h,c,opacity);
        else if(turn==3)rect(mx+b,my-a-w,h,w,c,opacity);
        else rect(mx+a,my+b,w,h,c,opacity);
    };
    const bool folded=!lit || (!still && (flutter==3 || flutter==4));
    const bool half=!still && (flutter==2 || flutter==5);
    if(variant==3) {
        // A young glass ray schools under the rose. Its long tail streams
        // away from the guide sparks as the shoulder fins curl together.
        const unsigned fin=lit?0xeb676c:0x6973b1;
        const unsigned crest=lit?0xffc95e:0x99c9df;
        const int wave=still?0:(t/10)%6;
        const int bend=wave==0 || wave==3?0:wave<3?1:-1;
        turnRect(-8,-2,16,5,accent,(lit?8:4)+pulse/6);
        turnRect(-5,-4,10,9,accent,(lit?10:4)+pulse/6);
        turnRect(-3,-6,6,12,accent,lit?12:4);
        turnRect(-1,2,2,4,ink);
        turnRect(0,2,1,3,crest);
        turnRect(bend,4,1,2,fin);
        turnRect(2*bend,5,1,2,accent);
        for(int s:{-1,1}) {
            auto finRun=[&](int u,int v,int w,int h,unsigned c) {
                turnRect(s>0?u:-u-w,v,w,h,c);
            };
            if(folded) {
                finRun(1,-2,3,5,ink);
                finRun(1,-2,2,4,fin);
                finRun(2,1,2,4,crest);
                finRun(3,3,1,2,accent);
            } else {
                const int span=half?6:8;
                finRun(1,-2,3,6,ink);
                finRun(3,-1,span-4,4,ink);
                finRun(span-2,-2,2,3,ink);
                finRun(1,-1,3,4,fin);
                finRun(3,0,span-4,2,crest);
                finRun(span-2,-1,2,1,accent);
                finRun(span-1,-3,1,2,white);
                finRun(2,-2,2,1,accent);
                finRun(2,0,1,1,white);
                finRun(1,3,2,1,accent);
                finRun(4,-1,1,1,accent);
                finRun(span-3,1,1,1,fin);
            }
            finRun(1,-4,1,3,crest);
            finRun(2,-5,1,2,white);
            finRun(1,-2,2,2,accent);
            finRun(2,-2,1,1,ink);
            finRun(1,1,1,1,ink);
        }
        turnRect(-1,-3,2,7,ink);
        turnRect(-1,-3,2,2,white);
        turnRect(-1,0,2,2,crest);
        turnRect(0,2,1,1,accent);
        return n;
    }
    const unsigned vein=lit?0x40bbe3:0x7960a8,root=lit?0x4b5e98:0x433467;
    const unsigned glow=lit?0x28ffda:0x9885fb,edge=lit?0xd8ffff:0xb5a4ec;
    const unsigned honey=lit?0xffcf70:0xe495c3,flame=lit?0xfffcc0:0xffc0cb;
    turnRect(-5,-4,10,9,accent,(lit?14:5)+pulse/3);
    for(int s:{-1,1}) {
        auto wing=[&](int u,int v,int w,int h,unsigned c) {
            turnRect(s==1?u:-u-w,v,w,h,c);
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
    turnRect(-1,-3,2,7,ink);
    turnRect(-1,-3,2,2,white);
    turnRect(-1,0,2,2,honey);
    turnRect(0,3,1,2,accent);
    return n;
}
} // namespace eidolith::lumen::chandelier
