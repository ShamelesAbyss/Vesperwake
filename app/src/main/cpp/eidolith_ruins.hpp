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
constexpr unsigned kDeepAllowance=208; // Within the 400 reserved TRL1 quads.
template<class Q> unsigned drawDeepBackdrop(unsigned backgroundId,Q* dst,unsigned room,
        float width,float height,float camX,float camY,float unit,float roof=0,float phase=0,float opacity=1) noexcept;
template<class Q> unsigned drawRuin(const Q& q,Q* dst,unsigned room,float width,float height) noexcept {
    const float v[]={q.x0,q.y0,q.x1,q.y1,q.u0,q.v0,q.u1,q.v1,
        q.tr,q.tg,q.tb,q.ta,q.br,q.bg,q.bb,q.ba};
    for(float a:v) if(!std::isfinite(a)||std::abs(a)>20000000) return 0;
    if(q.x1<1||q.x1>2048||q.u0<1||q.u0>6||q.y1<0||q.y1>=240||std::floor(q.u0)!=q.u0)return 0;
    // WaterRoad.horizon tags a validated TRL1 region, never the packed
    // coastal depth bytes (which share slots 25 and 26 on the surface).
    // Reuse the single background descriptor and its existing allowance.
    if(q.u0>=4) {
        if(q.ba!=1.f||q.v0<0.f||q.v0>1.f)return 0;
        return drawDeepBackdrop(unsigned(q.u0)-3,dst,room,width,height,q.x0,q.y0,q.x1,
                                q.v0*height,q.y1/240.f,1.f-q.bg);
    }
    const int kind=int(q.u0),flags=int(q.v1);
    const float u=q.x1,phase=q.y1/240.f, t=phase*6.2831853f;
    const bool lit=flags&1, intact=flags&2;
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
        brass=0xffffc477,blue=0xff82efdf;
    // The panorama already contains the mountain silhouettes and distant
    // wood. Glaze them with low mist. A second skyline hides their contour.
    const float horizon=std::min(height*.62f,q.y0-1.2f*u);
    if(horizon>0){
        const unsigned haze=kind==1?0x39f2b692:kind==2?0x3446aaae:0x337398d4;
        box(0,horizon-3*u,width,horizon+.25f*u,0x002e285a,haze);
        box(0,horizon+.25f*u,width,horizon+2*u,haze,0x003a2756);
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
    if(kind==1 && (flags&4)) {
        // Sky bell. The two load-bearing legs sit on the three cells
        // accepted by Rust. The orrery visibly stops if a pier is cut.
        pier(-1,0,intact?5:2);
        pier(1,0,intact?5:1);
        if(!intact)return used;
        // WaterRoad.horizon copies TRL1[20..26] into floats 8..14. Only
        // the upper bell owns a shelf number in word 24. Older poses and
        // unrecognised tags retain the original round instrument.
        const int shelf=q.br>=1.f && q.br<=5.f && std::floor(q.br)==q.br?int(q.br):0;
        const bool summit=shelf==5;
        const bool turning=lit && !summit;
        const unsigned moon=0xffb4cdff, silver=0xffede9ff;
        const float turn=turning?t:0.f;
        rect(-1.33f,-2.88f,2.66f,.29f,dark);
        rect(-1.24f,-2.84f,2.48f,.06f,moon);
        for(int side:{-1,1}) {
            for(int i=0;i<8;++i) {
                float x=side*(1.27f-.066f*i);
                float y=-3.1f-i*.27f;
                rect(x-.13f,y,.26f,.29f,rock,dark);
                rect(x-.09f,y,.075f,.25f,moon);
            }
            rect(side*.81f-.04f,-6,.08f,1.3f,moon);
        }
        const float ox=0,oy=-5.35f;
        if(!shelf) {
            for(int i=0;i<40;++i) {
                float a=i*.15707963f;
                float x=ox+1.4f*std::cos(a), y=oy+1.4f*std::sin(a);
                rect(x-.13f,y-.13f,.26f,.26f,dark);
                rect(x-.07f,y-.07f,.14f,.14f,i%5?moon:brass);
            }
        } else {
            // Ten architectural pixels to a tile, measured from the axle.
            // Keep the steering lane below the dial open. The two sides
            // spend at most 30 strokes and the four cast quarters use 56.
            constexpr unsigned jade=0xff438c82, bud=0xffff94b1, sky=0xff62c8eb,
                violet=0xff855ac5, gold=0xffce784c;
            const unsigned gem=turning?blue:brass;
            auto cut=[&](int x,int y,int w,int h,unsigned c,unsigned end=0u) {
                rect(x*.10f,oy-(y+h)*.10f,w*.10f,h*.10f,c,end);
            };
            for(int s:{-1,1}) {
                auto flank=[&](int x,int y,int w,int h,unsigned c,unsigned end=0u) {
                    cut(s<0?-x-w:x,y,w,h,c,end);
                };
                switch(shelf) {
                    case 1: // Cloudgardens. Flowering vines cup the dial.
                        flank(13,-8,5,18,jade,dark);
                        for(int i=0;i<3;++i) {
                            int a=15+i*3,b=-8+5*i;
                            flank(a,b,5,3,jade,dark);
                            flank(a+2,b+2,5,3,blue,jade);
                            flank(a+5,b+4,3,2,0xffbfef87,jade);
                        }
                        flank(14,8,3,6,jade);
                        flank(12,13,7,3,bud,gold);
                        flank(14,12,3,6,silver,bud);
                        flank(14,14,3,2,gem);
                        flank(13,-10,3,3,bud,jade);
                        break;
                    case 2: // Zephyr Isles. Lift feathers with bronze shafts.
                        for(int i=0;i<4;++i) {
                            int h=7-4*i,w=16-2*i;
                            flank(12,h,w,4,rock,dark);
                            flank(13,h+1,w-1,3,i%2?moon:silver,sky);
                            flank(12+w,h+2,4,3,silver,sky);
                        }
                        flank(13,-7,3,13,brass,gold);
                        flank(12,0,5,4,rock,dark);
                        flank(13,1,3,2,gem);
                        break;
                    case 3: // Empyrean Cities. A pair of arcaded observatories.
                        flank(12,-9,12,3,brass,rock);
                        flank(14,-6,8,19,0xff9e6170,dark);
                        flank(14,-6,2,19,gold,rock);
                        flank(13,12,10,3,silver,gold);
                        flank(15,15,6,3,brass,gold);
                        flank(17,18,2,5,silver,gold);
                        for(int i=0;i<3;++i) {
                            flank(16,-5+i*6,4,5,dark);
                            flank(17,-5+i*6,2,4,gem,gold);
                            flank(16,-6+i*6,4,1,brass);
                        }
                        break;
                    case 4: // Thunderwreath. Forks of cobalt between iron teeth.
                        flank(14,-8,5,17,violet,dark);
                        for(int i=0;i<4;++i) {
                            int x=17+2*i;
                            flank(x,5+3*i,4,6,rock,dark);
                            flank(x,7+3*i,2,4,moon,violet);
                            flank(16+2*i,-4-2*i,4,4,violet,dark);
                        }
                        flank(15,0,10,2,silver,sky);
                        flank(22,1,5,2,sky,violet);
                        break;
                    default: // Astral Frontier. The still seal of the summit.
                        flank(11,-1,18,2,silver,brass);
                        flank(13,-3,7,6,brass,violet);
                        flank(24,-2,3,4,silver);
                        for(int i=0;i<4;++i) {
                            flank(10+2*i,8+2*i,3,4,moon,violet);
                            flank(10+2*i,-11-2*i,3,4,violet,moon);
                        }
                        flank(17,15,5,1,silver);
                        flank(19,13,1,5,brass);
                        flank(18,-15,3,1,silver);
                        flank(19,-16,1,3,brass);
                        break;
                }
            }
            struct Course { int x,y,w,h; };
            // A hand-stepped arch, with two wider shoulders on the city
            // tiers. Omit coincidence at the horizontal and vertical axes.
            constexpr Course arc[]={{0,14,5,1},{5,13,2,1},{7,12,2,1},{9,10,2,2},
                                    {11,8,2,2},{13,5,1,3},{14,0,1,5}};
            constexpr Course keystone[]={{0,14,8,1},{8,13,2,1},{10,12,2,1},{12,10,1,2},
                                         {13,8,1,2},{14,4,1,4},{14,0,1,4}};
            const auto* courses=shelf==3 || shelf==5?keystone:arc;
            const unsigned rim=shelf==1?0xffb4e797:shelf==2?sky:shelf==3?brass:shelf==4?0xffbd9eff:silver;
            for(int pass:{0,1})for(int i=0;i<7;++i) {
                auto p=courses[i];
                int pad=1-pass;
                for(int s:{-1,1})for(int j:{-1,1}) {
                    cut((s<0?-p.x-p.w:p.x)-pad,(j<0?-p.y-p.h:p.y)-pad,p.w+2*pad,p.h+2*pad,
                        !pass?dark:i==3?gem:rim);
                }
            }
        }
        if(!summit)for(int i=0;i<28;++i) {
            float a=turn+i*.22439948f;
            float x=std::cos(a)*1.24f, y=std::sin(a)*.43f;
            rect(x-.075f,oy+y-.32f*x-.06f,.15f,.12f,i==0?brass:0xff8277bd);
        }
        if(summit) {
            for(int s:{-1,1})for(int j:{-1,1})for(int i=0;i<8;++i) {
                float x=s*(.15f+.12f*i),y=j*(.99f-.12f*i);
                rect(x-.095f,oy+y-.095f,.19f,.19f,i%2?brass:silver);
            }
            rect(-.09f,oy-2.25f,.18f,3.6f,silver,brass);
            rect(-.69f,oy-.08f,1.38f,.16f,brass);
            orb(0,oy,silver);
        } else {
            orb(0,oy,lit?blue:edge);
            float satellite=turn+.9f;
            orb(1.4f*std::cos(satellite),oy+1.4f*std::sin(satellite),lit?brass:moon);
        }
        rect(-.05f,-4,.10f,.79f,brass);
        rect(-.28f,-3.52f,.56f,.32f,rock,turning?brass:moon);
        rect(-.35f,-3.21f,.7f,.14f,turning?silver:edge);
        if(turning)for(int i=0;i<12;++i){
            float p=std::fmod(phase*2+i/12.f,1.f);
            rect(std::sin(turn+i)*.55f,-p*7,.065f,.37f,0x0084edff,0xcab0f9ff);
        }
    }else if(kind==1){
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
            // Gilded crown and three flared courses around the wind bell.
            for(int i=0;i<3;++i){
                float r=.13f+.09f*i;
                rect(-r+sx,y+.49f+i*.1f,2*r,.11f,dark);
                rect(-r+sx,y+.49f+i*.1f,.065f,.11f,brass);
            }
            rect(-.37f+sx,y+.78f,.74f,.67f,dark);
            rect(-.29f+sx,y+.8f,.14f,.52f,0xffd19969,0xff614055);
            rect(-.4f+sx,y+1.22f,.8f,.08f,edge);
            rect(-.53f+sx,y+1.36f,1.06f,.19f,lit?brass:edge);
            if(lit)orb(sx,y+1.68f,brass);
            if(flags&8){
                // A second bell above the ridge. Point along its flight.
                const float direction=q.tg>0.f?1.f:-1.f;
                for(int i=0;i<5;++i){
                    float d=.12f*i;
                    rect(direction*(.62f-d)-.05f,y-1.5f+d,.14f,.13f,blue);
                    rect(direction*(.62f-d)-.05f,y-1.5f-d,.14f,.13f,blue);
                }
            }
        }
        if(lit)for(int i=0;i<18;++i){
            float p=std::fmod(phase*2+i*.142f,1.f);
            rect(std::sin(t+i)*.72f,-p*7,.055f,.45f,0x1bffe7a0,0xa6fff4ca);
        }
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
        // Surveyor's sounding rings inset into the bore. A broken arc, not
        // an item or interactive emitter, marks the excavated gallery mouth.
        for(int side:{-1,1})for(int i=0;i<5;++i){
            float x=side*(1.18f-.13f*i);
            float y=floor-1.1f-i*.31f;
            rect(x-.13f,y,.3f,.38f,i%2?0xff40516f:0xff483f62);
            rect(x-.12f,y,.25f,.055f,i==2?blue:edge);
        }
        for(int i=0;i<std::min(int(floor),int(cap))&&used<cap;++i){
            rect(-.38f,float(i),.07f,.66f,0xffad8862);
            rect(-.38f,float(i),.33f,.085f,0xffe9b681);
        }
        for(int i=0;i<9;++i) {
            float x=-1.8f+i*.45f;
            rect(x,floor-.22f*(i%4+1),.18f,1.1f,0xff86cec5,0xff395581);
        }
    }else{
        const float sea=q.u1;
        pier(-1,q.v0+1,intact?11:3);pier(1.7f,0,5);
        if(intact){
            // Offshore lantern. The keeper's cage rises from the real
            // western pier, clear of the centre where the diver stands.
            const float y=q.v0-4.8f;
            constexpr unsigned verdigris=0xff36767b;
            rect(-1.68f,y-.35f,1.36f,.65f,dark);
            rect(-1.83f,y+.01f,1.66f,.16f,verdigris,dark);
            rect(-1.89f,y-.09f,1.78f,.1f,brass,edge);
            rect(-1.72f,y-1.09f,1.44f,1.f,dark);
            rect(-1.52f,y-.99f,1.04f,.8f,lit?blue:verdigris,lit?verdigris:dark);
            for(int side:{-1,1}){
                rect(-1.05f+side*.62f,y-1.02f,.1f,.9f,brass,edge);
                rect(-1.07f+side*.79f,y-1.59f,.14f,.52f,verdigris,dark);
                rect(-1.08f+side*.79f,y-1.62f,.16f,.13f,brass);
            }
            for(int i=0;i<5;++i){
                const float x=-1.98f+i*.16f, top=y-1.2f-i*.14f;
                rect(x,top,1.96f-.32f*i,.18f,verdigris,0xff193950);
                rect(x,top,.19f,.09f,i%2?edge:brass);
            }
            rect(-1.06f,y-2.1f,.12f,.36f,dark);
            rect(-1.16f,y-2.16f,.32f,.17f,brass,edge);
            if(lit){
                const float lens=-1.f+.29f*std::cos(t);
                orb(lens,y-.59f,brass);
                rect(lens-.045f,y-.97f,.09f,.76f,0xffffffff,0x87ffffbf);
            }
        }
        for(int i=0;i<14;++i){
            const float depth=float((int(v[8+i/2])>>(8*(i%2)))&255);
            if(depth==0)continue;
            const float x=i-6.5f;
            rect(x,sea,1.01f,depth,0x7755ccd6,0xae122e5c);
            rect(x,sea+.09f*std::sin(3*t+i),1.01f,.1f,0xffa8f8ed);
            for(int j=0;j<3&&.36f+j*.59f<=depth;++j)
                rect(x+.24f+.2f*std::sin(i+j+t*2),sea+.32f+j*.59f,.38f,.04f,0x7287f0c6);
        }
    }

    return used;
}

// Deep Country (Continental v2) underground biome backdrops.
// backgroundId: 1 = Flooded Clay Vault, 2 = Unstable Sand Arch, 3 = Deep Crystal Shale Cavern.
// Behind the original tile pass and its deep-air attenuation. This is
// distant rock only. The gameplay layer owns every pool, loose cap and vein.
template<class Q> unsigned drawDeepBackdrop(unsigned backgroundId,Q* dst,unsigned room,
                                            float width,float height,float camX,float camY,float unit,float roof,float phase,float opacity) noexcept {
    if(!(opacity>0.f && opacity<=1.f)||backgroundId<1||backgroundId>3||!dst||!room||
       !(width>0&&width<=65536&&height>0&&height<=65536&&unit>=1&&unit<=2048)||
       !(std::abs(camX)<=256&&std::abs(camY)<=256)||
       !(roof>=0 && roof<height && phase>=0 && phase<1))return 0;
    // The surface is still visible from a shaft. Project the vault only
    // below the local lip, leaving the panorama, stars and tree line intact.
    const float screenHeight=height;
    height-=roof;
    unsigned used=0;
    const unsigned cap=std::min(room,kDeepAllowance);
    auto box=[&](float l,float top,float r,float b,unsigned c,unsigned end=0u) {
        if(used>=cap||r<=0||b<=0||l>=width||top>=height||r<=l||b<=top)return;
        if(!end)end=c;
        auto ch=[](unsigned a,int n){return float((a>>n)&255)/255.f;};
        dst[used++]={l,roof+top,r,roof+b,0,0,0,0,ch(c,16),ch(c,8),ch(c,0),ch(c,24)*opacity,
            ch(end,16),ch(end,8),ch(end,0),ch(end,24)*opacity,0u};
    };
    const bool clay=backgroundId==1, sand=backgroundId==2;
    box(0,0,width,height,clay?0xff272231:sand?0xff372635:0xff100f23,
                         clay?0xff266176:sand?0xff76523b:0xff443261);
    // A cool rim grades to warm reflected light in sand galleries.
    const float light=std::min(1.f,roof/screenHeight*4);
    if(light>0.f) box(0,0,width,height*.42f,
        (unsigned(118.f*light)<<24)|(sand?0x00ffd9ae:0x009af3e6),0x005e4c83);
    // World-locked parallax. A span is 32 world tiles, contracted in
    // projection. Eight spans repeat exactly across the signed camera wrap.
    const float span=std::max(width/8.f,unit*(clay?6.f:sand?8.f:5.f));
    const float cx=camX/32.f;
    const float lift=.05f*std::sin(camY*(6.2831853f/256.f));
    const int first=int(std::floor(cx));
    constexpr float cuts[]={.19f,.65f,.48f,.93f,.14f,.35f,.76f,.27f};
    // Weirglass. A distant row of sluices behind the foreground clay.
    // The two old waterworks repeat at the same signed camera wrap as
    // the rock, but drift by only half a screen over a 128-tile span.
    // 2 base + 2 water + 3 * 20 distant + 9 * 16 near = 208 max.
    // Admit the whole distant layer or leave the small-buffer path alone.
    const bool weirs=clay && cap>=kDeepAllowance;
    if(weirs) {
        constexpr float water=.85f;
        const float run=std::max(width*.5f,15.f*unit);
        const float eye=camX/128.f;
        const int left=int(std::floor(eye));
        box(0,.12f*height,width,height*water,0x00212543,0x9456b4b3);
        box(0,water*height,width,height,0x997ec4c2,0xd51c1b38);
        for(int i=-1;i<=1;++i) {
            const float x=width*.5f+(i-(eye-left))*run;
            if(x>=width||x+run<=0)continue;
            const bool broken=(unsigned(left+i)&1u)!=0;
            const float sill=(broken?.51f:.39f)+lift*.37f;
            const float chute=broken?.39f:.71f;
            auto wall=[&](float l,float t,float r,float b,unsigned c,unsigned e=0u){
                box(x+l*run,t*height,x+r*run,b*height,c,e);
            };
            // Iron oxide coping. The cracked gate stands lower, with the
            // water spilling over its inner lip instead of its far end.
            wall(0,sill,1,sill+.047f,0xcf815879,0xf022213e);
            wall(.014f,sill,.984f,sill+.004f,0x9ae7b599);
            wall(.028f,sill+.045f,.143f,water,0xe820203d,0xab32495b);
            wall(.038f,sill+.062f,.055f,water,0x91706b86,0x314e9a9e);
            wall(.054f,water,.128f,.992f,0xb9234356,0x00293b52);
            for(int j=0;j<4;++j) {
                const float y=sill+.045f+j*.031f;
                const float r=.33f-j*.051f;
                wall(.12f,y,r,y+.032f,0xdb2c2848);
                wall(1.f-r+.072f,y,1.f,y+.032f,0xba292746);
            }
            // An unbroken curtain with travelling glints and a reflected
            // pool. No bright beacon colour or foreground water outline.
            const float f=phase+(broken?.28f:.74f);
            const float turn=f-std::floor(f);
            const float drift=.5f-.5f*std::cos(turn*6.2831853f);
            const float ray=sill+.019f+(water-sill-.086f)*turn;
            wall(chute-.098f,sill,chute+.102f,water,0x0823b9b4,0x556cece2);
            wall(chute-.032f,sill,chute+.043f,water,0xc374bcca,0x9775d6cf);
            wall(chute-.019f,sill,chute-.008f,water,0xd594e2dd,0x247bafda);
            wall(chute+.026f,ray,chute+.035f,ray+.064f,
                 (unsigned(drift*174.f)<<24)|0x00befff8);
            wall(chute-.065f,water-.075f,chute+.08f,water,0x0087f0de,0xb099e5dc);
            wall(chute-.088f-.034f*drift,water,chute+.095f+.034f*drift,water+.007f,0xb4adf2e2);
            wall(chute-.03f,water+.007f,chute+.041f,.995f,0xb487e9de,0x005aa8bc);
        }
    }
    for(int i=-5;i<=4 && used+8<=cap;++i){
        const unsigned k=unsigned(first+i)&7u;
        const float x=width*.5f+(i-(cx-first))*span;
        if(x>=width||x+span<=0)continue;
        const float h=cuts[k], w=cuts[(k+3)&7];
        auto face=[&](float l,float top,float r,float bottom,unsigned c,unsigned d=0u){
            box(x+l*span,top*height,x+r*span,bottom*height,c,d);
        };
        // Different phase offsets repeat only across the camera wrap.
        // No animation time accumulates here. Reduced motion supplies zero.
        const float t=phase+h-std::floor(phase+h);
        const float pulse=.5f+.5f*std::sin(6.2831853f*t);
        if(clay){
            // Scalloped clay overhangs, iron bands and cool reflected light.
            const float y=.12f+.27f*h+lift;
            face(0,0,1,y,0xff301f31,0xff744449);
            face(.08f,y-.04f,.91f,y,0xffac6855,0xff794344);
            face(.11f,y,.79f,y+.06f,0xff774547,0xff522f3a);
            face(.18f,y+.06f,.55f,y+.14f,0xff663d3e,0xff44313b);
            face(.25f,y+.14f,.33f+.15f*w,1,0xff422e39,0xff395060);
            face(.25f,y+.14f,.29f,.82f,0x4077514d,0xb561c8c3);
            face(.11f,.87f-.1f*w,.91f,1,0x003c6b71,0xdd253849);
            face(.41f,.8f-.1f*w,.73f,.81f-.1f*w,0x665cacab);
            // Suspended droplets and a brief reflected ripple.
            for(int j=0;j<(weirs?3:4);++j){
                float a=.55f+.074f*j, toe=y+.073f+(.05f+.012f*j)*w;
                face(a,y+.012f,a+.024f,toe,0x876a4b42,0xbf37313a);
                face(a,toe,a+.017f,toe+.009f,0xb5a6eddd);
            }
            const float drop=y+.15f+t*t*(.69f-y);
            face(.626f,drop,.642f,drop+.013f,0x20e1ffff,0xcc8ae3e1);
            face(.60f-.18f*t,.85f,.67f+.18f*t,.855f,
                 (unsigned((1.f-t)*135)<<24)|0x00b6fff2);
        }else if(sand){
            // Wind-scoured buttresses with horizontal bedding, no implied
            // pile of collectible foreground sand.
            const float y=.11f+.14f*h+lift, b=.23f+.29f*w;
            face(0,0,1,y,0xff533541,0xff926044);
            face(.11f,y,.9f,y+.07f,0xff895741,0xff694035);
            face(.14f,y+.07f,.66f,y+.16f,0xffac8054,0xff694435);
            face(.21f,y+.16f,b,1,0xff906142,0xff3a2936);
            face(.17f,y+.23f,b+.03f,y+.26f,0xffbe8650,0xff5f413b);
            face(.22f,y+.27f,b,.87f,0x1367453d,0x996d4538);
            face(.1f,.85f-.16f*h,.6f,1,0xff543736,0xff402b34);
            face(.07f,.89f-.16f*h,.7f,.92f-.16f*h,0xff82593b);
            // Broken contour lines recede into each arch. A thin curtain
            // of dust falls down the lee side, distinct from solid sand.
            for(int j=0;j<5;++j){
                const float a=.72f-j*.076f, lip=y+.02f*j;
                face(a,lip,a+.094f,lip+.073f,0x9a8f5345,0xcc462f42);
                face(.02f+.04f*j,lip-.026f,.54f-j*.036f,lip-.020f,0x80e0ab68);
            }
            const float dust=b+.034f;
            face(dust,y+.25f,dust+.012f,y+.64f,0xaae8a463,0x00673c46);
            face(dust-.045f,y+.25f,dust+.10f,y+.58f,0x3cdc894d,0x00b36655);
            for(int j=0;j<3;++j){
                const float grain=t+.31f*j;
                const float g=y+.26f+.28f*(grain-std::floor(grain));
                const float a=dust+.031f*j;
                face(a,g,a+.014f,g+.005f,0xadeec980);
            }
        }else{
            // Jagged shale, split planes and interrupted mineral glints.
            const float y=.68f-.44f*h+lift;
            const unsigned light=k%3==1?0xaa87b4d2:0x998576b6;
            face(.08f,y+.19f,.74f,1,0xff4c4472,0xff211c37);
            face(.23f,y+.09f,.66f,1,0xff463960,0xff26203d);
            face(.34f,y,.53f,1,0xff685489,0xff23213d);
            face(.34f,y,.39f,y+.32f,light,0x00537698);
            face(.24f,y+.09f,.34f,y+.106f,light);
            face(.65f,.86f-.31f*w,.89f,1,0xff3b395c,0xff211c36);
            face(.72f,.81f-.31f*w,.86f,.86f-.31f*w,light,0xff3b395c);
            face(.05f,0,.68f,.12f+.14f*w,0xff332547,0x00232039);
            // Split-tip crystal clusters. Never use the warm Lumen beacon.
            for(int j=0;j<3;++j){
                const float a=.45f+j*.063f, z=y+.029f*j;
                face(a,z-.06f,a+.046f,y+.40f,0x9c8787b7,0x00453e7b);
                face(a+.014f,z-.083f,a+.042f,z-.06f,0xba98aacf,0xff6663a1);
                face(a,z-.06f,a+.009f,z+.18f,0xcaaadbec,0x00314963);
            }
            face(.31f,y+.064f,.56f,y+.069f,(unsigned(100*pulse)<<24)|0x00c3fafc);
        }
    }
    return used;
}
}
