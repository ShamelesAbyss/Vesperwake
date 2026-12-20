// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
namespace eidolith::lumen {
// One CPU-only background descriptor in the normal pending-frame buffer.
// Emit solid gradient instances directly into mapped memory, behind live tiles.
// No pointer into Java survives submit. No additional pipeline or texture.
constexpr unsigned kTrailCommand=7;
constexpr unsigned kTrailAllowance=448;
template<class Q> unsigned drawRuin(const Q& q,Q* dst,unsigned room,float width,float height) noexcept {
    const float v[]={q.x0,q.y0,q.x1,q.y1,q.u0,q.v0,q.u1,q.v1,
        q.tr,q.tg,q.tb,q.ta,q.br,q.bg,q.bb,q.ba};
    for(float a:v) if(!std::isfinite(a)||std::abs(a)>20000000) return 0;
    if(q.x1<1||q.x1>2048||q.u0<1||q.u0>3||q.y1<0||q.y1>=240)return 0;
    const int kind=int(q.u0),flags=int(q.v1);
    const float u=q.x1,phase=q.y1/240.f, t=phase*6.2831853f;
    const bool lit=flags&1, intact=flags&2, active=q.y1>=104&&q.y1<192;
    unsigned used=0;
    const unsigned cap=std::min(room,kTrailAllowance);
    auto box=[&](float l,float top,float r,float b,unsigned c,unsigned end=0u) {
        if(used>=cap || r<=0||b<=0||l>=width||top>=height||r<=l||b<=top)return;
        if(!end)end=c;
        auto ch=[](unsigned a,int n){return float((a>>n)&255)/255.f;};
        dst[used++]={l,top,r,b,0,0,0,0,ch(c,16),ch(c,8),ch(c,0),ch(c,24),
            ch(end,16),ch(end,8),ch(end,0),ch(end,24),0u};
    };
    auto rect=[&](float x,float y,float w,float h,unsigned c,unsigned d=0u){
        box(q.x0+x*u,q.y0+y*u,q.x0+(x+w)*u,q.y0+(y+h)*u,c,d);
    };
    const unsigned dark=0xff201c36,rock=0xff483455,edge=0xff956766,
        brass=0xffffc477,blue=0xff82efdf,glow=kind==1?brass:blue;
    // Distant shelf, two drifting banks of illuminated vapour, parallax trees.
    const float horizon=std::min(height*.62f,q.y0-1.2f*u);
    if(horizon>0){
        const unsigned haze=kind==1?0x84e69186:kind==2?0x8246aaae:0x827398d4;
        box(0,horizon-6*u,width,horizon+u,0x012e285a,haze);
        box(0,horizon+u,width,horizon+6*u,haze,0x013a2756);
        for(int j=0;j<2;++j){
            const float stride=width/16.f;
            const float a=q.ba*(j?0.125f:0.0625f);
            for(int i=-1;i<=17;++i){
                float h=std::sin((i+std::floor(a))*1.9634954f+j);
                float x=(i-(a-std::floor(a)))*stride;
                float y=horizon+u*(j-1.4f+h*.84f);
                unsigned c=j?0x36363a5b:0x274d4c76;
                box(x,y,x+stride+1,horizon+u*5,c,0x013e2855);
                if(kind!=3){
                    box(x,y-.72f*u,x+u*.19f,y+.4f*u,c);
                    box(x-.23f*u,y-.46f*u,x+.42f*u,y+.05f*u,c);
                }
            }
        }
        for(int i=0;i<11;++i){
            float x=width*(.5f+.55f*std::sin(i*2.36f))+u*std::sin(i+t);
            float y=horizon-u*(2.4f+.45f*(i%6));
            box(x,y,x+u*(1+i%4),y+.09f*u,0x55ffe3c0);
        }
    }
    if(q.x0< -13*u||q.x0>width+13*u)return used;
    auto orb=[&](float x,float y,unsigned color){
        for(int i=4;i>=1;--i) {
            float r=.14f*i;
            rect(x-r,y-r,2*r,2*r,0x0ffffcaf);
        }
        rect(x-.17f,y-.1f,.34f,.2f,color);rect(x-.08f,y-.2f,.16f,.4f,color);
        rect(x-.05f,y-.05f,.1f,.1f,0xffffffff);
    };
    auto pier=[&](float x,float foot,int stones){
        for(int i=1;i<=stones;++i){
            float y=foot-i*.48f;
            rect(x-.36f,y,.72f,.5f,dark);
            rect(x-.3f,y+.05f,.55f,.38f,rock,0xff352943);
            rect(x-.31f,y+.05f,.1f,.32f,edge);
            if(i%2)rect(x+.14f,y+.15f,.15f,.15f,0xff567069);
        }
        const float y=foot-stones*.48f;
        rect(x-.51f,y-.27f,1.02f,.34f,dark);
        rect(x-.49f,y-.27f,.98f,.09f,brass);
    };
    auto pennant=[&](float x,float y){
        for(int i=0;i<11;++i){
            float h=.6f-i*.037f;
            float a=y+.13f*std::sin(i*.62f-3*t);
            rect(x+i*.16f,a,.17f,h,0xffba545b,0xff6e3349);
            rect(x+i*.16f,a,.17f,.065f,brass);
        }
    };
    // Ground datums are relative to the planned foundation. Its silhouette
    // breaks when the corresponding support is removed.
    if(kind==1){
        pier(-1,q.v0+1,intact?10:3);pier(1.2f,0,intact?7:2);
        if(intact){
            float y=q.v0-4.8f;
            rect(-1.2f,y-2,.18f,2,dark);pennant(-1,y-1.9f);
            for(int i=0;i<9;++i){
                float x=-1+i*.28f,top=y-.2f-.1f*float(std::min(i,8-i));
                rect(x-.15f,top,.32f,.45f,rock);rect(x-.15f,top,.32f,.09f,edge);
            }
            rect(-.04f,y-.1f,.09f,1.34f,brass);
            float sx=.12f*std::sin(t*4);
            rect(-.37f+sx,y+.78f,.74f,.67f,dark);
            rect(-.53f+sx,y+1.36f,1.06f,.19f,lit?brass:edge);
            if(lit)orb(sx,y+1.68f,brass);
        }
        if(lit)for(int i=0;i<18;++i){
            float p=std::fmod(phase*2+i*.142f,1.f);
            rect(std::sin(t+i)*.72f,-p*7,.055f,.45f,0x1bffe7a0,0xa6fff4ca);
        }
        // A fork-tailed kite banks down over the bell. Fold the nearer wing.
        float bank=std::clamp((q.y1-74.f)/30.f,0.f,1.f)*std::clamp((222.f-q.y1)/30.f,0.f,1.f);
        float x=(1-bank)*3.8f*std::sin(t)+bank*(1.8f+.22f*std::sin(4*t));
        float y=bank*(-2.4f+.15f*std::sin(6*t))+(1-bank)*(-6.5f-1.2f*std::cos(t));
        for(int side:{-1,1})for(int i=0;i<7;++i){
            float a=i*.17f;
            rect(x+side*a-.11f,y-a*(.46f+.39f*std::sin(5*t)),.24f,.47f-a*.28f,dark);
            rect(x+side*a-.11f,y-a*(.46f+.39f*std::sin(5*t)),.24f,.07f,brass);
        }
        rect(x-.2f,y-.02f,.4f,.57f,rock);rect(x+.12f,y,.22f,.09f,brass);
    }else if(kind==2){
        float floor=q.v0;
        pier(-1.2f,0,6);pier(1.2f,0,4);
        for(int i=0;i<5;++i) {
            rect(-1.45f+i*.33f,-3.1f-i*.22f,.41f,.64f,rock);
            rect(-1.45f+i*.33f,-3.1f-i*.22f,.41f,.08f,edge);
        }
        orb(0,-2.22f,blue);
        for(int i=0;i<3;++i)rect(-.29f+.11f*i,-1.86f+i*.16f,.58f-.22f*i,.09f,blue);
        rect(-3,q.u1,6,floor-q.u1,0xff16203c,0xff372341);
        for(int i=0;i<10;++i)rect(-2.6f+i*.54f,floor-(1+i%4)*.42f,.42f,2,0xff233050);
        for(int i=0;i<int(floor);++i){
            rect(-.38f,float(i),.07f,.66f,0xffad8862);
            rect(-.38f,float(i),.33f,.085f,0xffe9b681);
        }
        for(int i=0;i<9;++i) {
            float x=-1.8f+i*.45f;
            rect(x,floor-.22f*(i%4+1),.18f,1.1f,0xff86cec5,0xff395581);
        }
        float y=floor-1.9f+.16f*std::sin(4*t),x=active?.6f:std::sin(t);
        for(int side:{-1,1}){
            float span=.4f+.2f*std::sin(8*t);
            rect(x+side*span*.62f-.21f,y-.32f,.42f,.39f,0xffabd6ff,0xff7771cb);
            rect(x+side*span*.45f-.12f,y+.09f,.24f,.27f,blue);
        }
        orb(x,y,active?brass:blue);
    }else{
        const float sea=q.u1;
        pier(-1,q.v0+1,intact?11:3);pier(1.7f,0,5);
        if(intact){
            float y=q.v0-4.8f;
            rect(-1.7f,y-.8f,1.4f,.74f,dark);
            rect(-1.43f,y-.7f,.86f,.51f,lit?brass:rock);
            for(int i=0;i<5;++i)rect(-1.99f+i*.16f,y-.83f-i*.14f,2.f-.32f*i,.17f,0xff24616b);
            if(lit)orb(-1,y-.5f,brass);
        }
        for(int i=0;i<14;++i){
            const float depth=float((int(v[8+i/2])>>(8*(i%2)))&255);
            if(depth==0)continue;
            const float x=i-6.5f;
            rect(x,sea,1.01f,depth,0x7755ccd6,0xae122e5c);
            rect(x,sea+.09f*std::sin(3*t+i),1.01f,.1f,0xffa8f8ed);
            for(int j=0;j<3;++j)rect(x+.24f+.2f*std::sin(i+j+t*2),sea+.32f+j*.59f,.38f,.04f,0x7287f0c6);
        }
        float rise=std::clamp((q.y1-72.f)/32.f,0.f,1.f)*std::clamp((224.f-q.y1)/32.f,0.f,1.f);
        float x=.9f*rise+(1-rise)*2.7f*std::sin(t),y=sea+1.1f-.71f*rise+.18f*std::cos(t*4);
        for(int i=-7;i<=7;++i){
            float d=std::abs(i)*.14f;
            rect(x+i*.15f,y+.33f*d*std::sin(t*4),.16f,.5f-.38f*d,0xff132444,0xff70bbc2);
        }
        orb(x,y+.12f,blue);
    }
    if(active&&!lit)orb(.75f,-1.45f,glow);
    return used;
}

// Deep Country (Continental v2) underground biome backdrops.
// backgroundId: 1 = Flooded Clay Vault, 2 = Unstable Sand Arch, 3 = Deep Crystal Shale Cavern.
// Uses the existing mapped gradient-quad emitter; zero new pipelines or textures.
template<class Q> unsigned drawDeepBackdrop(unsigned backgroundId,Q* dst,unsigned room,
                                            float width,float height,float camX,float phase) noexcept {
    if(backgroundId<1||backgroundId>3||width<=0||height<=0||room==0) return 0;
    unsigned used=0;
    const unsigned cap=std::min(room,kTrailAllowance);
    auto box=[&](float l,float top,float r,float b,unsigned c,unsigned end=0u) {
        if(used>=cap||r<=0||b<=0||l>=width||top>=height||r<=l||b<=top)return;
        if(!end)end=c;
        auto ch=[](unsigned a,int n){return float((a>>n)&255)/255.f;};
        dst[used++]={l,top,r,b,0,0,0,0,ch(c,16),ch(c,8),ch(c,0),ch(c,24),
            ch(end,16),ch(end,8),ch(end,0),ch(end,24),0u};
    };
    const float t=phase*6.2831853f;
    if(backgroundId==1){
        // Flooded Clay Vault: deep slate-teal water reflection & terracotta clay arches.
        box(0,0,width,height,0xff182636,0xff2b3344);
        const float stride=std::max(64.f,width/7.f);
        const float off=std::fmod(camX*0.2f,stride);
        for(int i=-1;i<=8;++i){
            const float x=i*stride-off;
            box(x,height*0.18f,x+stride*0.18f,height,0xff593d37,0xff2d2530);
            box(x+stride*0.16f,height*0.18f,x+stride*0.84f,height*0.30f,0xff493536,0x22232c3a);
        }
        const float ripple=std::sin(t)*height*0.01f;
        box(0,height*0.72f+ripple,width,height,0x553b8fa3,0xcc152b3b);
    }else if(backgroundId==2){
        // Unstable Sand Arch: warm sandstone gallery ribs & drifting silt haze.
        box(0,0,width,height,0xff2d222c,0xff5b4232);
        const float stride=std::max(56.f,width/8.f);
        const float off=std::fmod(camX*0.25f,stride);
        for(int i=-1;i<=9;++i){
            const float x=i*stride-off;
            const float h=height*(0.12f+0.06f*std::abs(std::sin(float(i)*1.3f)));
            box(x,h,x+stride*0.15f,height,0xff8e6b4a,0xff422d2a);
            box(x,0,x+stride,h+height*0.08f,0xaa6f513b,0x004a332a);
        }
        box(0,height*0.58f,width,height,0x00c99e68,0x44c99e68);
    }else{
        // Deep Crystal Shale Cavern: indigo shale walls with luminous crystalline ribs.
        box(0,0,width,height,0xff0f1024,0xff211938);
        const float stride=std::max(52.f,width/9.f);
        const float off=std::fmod(camX*0.16f,stride);
        for(int i=-1;i<=10;++i){
            const float x=i*stride-off;
            const float spireH=height*(0.24f+0.14f*std::abs(std::cos(float(i)*1.9f)));
            const unsigned glow=(i%2==0)?0x886ce6db:0x77b788ff;
            box(x+stride*0.35f,height-spireH,x+stride*0.52f,height,glow,0xff1b1a33);
            box(x+stride*0.39f,height-spireH*1.12f,x+stride*0.48f,height-spireH,0xddcffaf5,glow);
        }
    }
    return used;
}
}
